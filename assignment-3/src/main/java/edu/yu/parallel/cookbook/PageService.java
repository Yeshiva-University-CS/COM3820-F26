package edu.yu.parallel.cookbook;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import javax.imageio.ImageIO;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Mock page service (given code): returns the recipes on a rendered cookbook page, slowly. It
 * stands in for a vision model on a GPU server.
 *
 * <ul>
 *   <li>Latency per page, from the recorded model time times {@code timeScale}.</li>
 *   <li>A rate limit, as hosted model APIs have: at most {@code requestsPerSecond} calls start
 *       per second, with bursts of up to one second's worth (a token bucket, full at the start).
 *       A call over the limit throws {@link ServiceException.RateLimited} at once, without
 *       running, and says how long to wait; it never waits by itself. Seconds here are service
 *       seconds: with {@code timeScale} 0.5 the limit allows twice as many calls per real
 *       second, and with 0 there is no limit. Every call admitted uses up one request,
 *       whatever its result (including {@link ServiceException.Transient} and
 *       {@link ServiceException.UnknownPage}). There is no limit on
 *       calls in progress at once.</li>
 *   <li>A fixed set of pages fails on its first attempt or two with
 *       {@link ServiceException.Transient}, after half the page's delay; a later call for the same
 *       page succeeds.</li>
 *   <li>Pages are identified by their image, at any resolution of 72 dpi or more, gray or color:
 *       an image of anything else throws {@link ServiceException.UnknownPage}.</li>
 *   <li>A singleton: {@link #getInstance} creates the one service in the JVM on its first call
 *       and returns that same service afterwards. It lives until the JVM exits; attempts are
 *       counted from its creation.</li>
 * </ul>
 *
 * {@link #parsePage} is safe to call from many threads at once.
 *
 * <p>The page data ships inside the library, encrypted ({@code pages.bin}). A submission gets
 * every recipe by calling {@link #parsePage} on a rendered page; reading, decoding or copying the
 * page data any other way is not allowed.
 */
public final class PageService {
    private static final double FAIL_FRACTION = 0.5;
    private static PageService instance;  // guarded by PageService.class

    private final double requestsPerSecond;
    private final double timeScale;
    private final List<String> json = new ArrayList<>();
    private final double[] latency;
    private final int[] failures;
    private final Fingerprint.Lookup lookup;
    private final double burst;          // bucket capacity, in requests
    private final double refillPerNano;  // requests per real nanosecond; 0 with no limit
    private double tokens;               // guarded by this
    private long refilledAt;             // guarded by this
    private final AtomicIntegerArray attempts;

    /**
     * The service over the cookbook (the bundled, encrypted page data). The first call creates it;
     * later calls return the same service and must pass the same settings.
     *
     * @param requestsPerSecond the rate limit, in calls per service second (more than 0)
     * @param timeScale         multiplies the recorded delays and the length of a service
     *                          second (0: no delay and no limit, 1: realistic)
     * @throws IllegalStateException the service exists with other settings
     */
    public static synchronized PageService getInstance(double requestsPerSecond, double timeScale) {
        if (instance == null)
            instance = new PageService(new ByteArrayInputStream(Bundle.decode(readResource())), requestsPerSecond, timeScale);
        else if (instance.requestsPerSecond != requestsPerSecond || instance.timeScale != timeScale)
            throw new IllegalStateException("the PageService already exists with requestsPerSecond "
                    + instance.requestsPerSecond + " and timeScale " + instance.timeScale);
        return instance;
    }

    private static byte[] readResource() {
        try (InputStream in = PageService.class.getResourceAsStream(Bundle.RESOURCE)) {
            if (in == null) throw new IllegalStateException(Bundle.RESOURCE + " not found on the classpath");
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + Bundle.RESOURCE, e);
        }
    }

    /** The service over a plain JSON bundle in the same format (for tests). */
    PageService(InputStream bundle, double requestsPerSecond, double timeScale) {
        if (!(requestsPerSecond > 0) || Double.isInfinite(requestsPerSecond))
            throw new IllegalArgumentException("requestsPerSecond must be positive");
        if (timeScale < 0) throw new IllegalArgumentException("timeScale must not be negative");
        if (bundle == null) throw new IllegalStateException("no bundle");
        this.requestsPerSecond = requestsPerSecond;
        this.timeScale = timeScale;
        JSONObject data;
        try (InputStream in = bundle) {
            data = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the bundle", e);
        }
        if (data.getInt("format") != 1 || data.getInt("fingerprint_size") != Fingerprint.SIZE)
            throw new IllegalStateException("unsupported bundle format");
        JSONArray pages = data.getJSONArray("pages");
        int n = pages.length();
        latency = new double[n];
        failures = new int[n];
        List<int[]> fps = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            JSONObject p = pages.getJSONObject(i);
            json.add(p.getJSONArray("recipes").toString());
            latency[i] = p.getDouble("latency");
            failures[i] = p.getInt("failures");
            String hex = p.getString("fingerprint");
            int[] fp = new int[hex.length() / 2];
            for (int k = 0; k < fp.length; k++) fp[k] = Integer.parseInt(hex, 2 * k, 2 * k + 2, 16);
            fps.add(fp);
        }
        lookup = new Fingerprint.Lookup(fps);
        burst = Math.max(1.0, requestsPerSecond);
        refillPerNano = timeScale == 0 ? 0 : requestsPerSecond / (timeScale * 1e9);
        tokens = burst;
        refilledAt = System.nanoTime();
        attempts = new AtomicIntegerArray(n);
    }

    /** The recipes on the page in the image (PNG, JPEG or another format ImageIO reads), as a JSON list. */
    public String parsePage(byte[] image) throws ServiceException, InterruptedException {
        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(image));
        } catch (IOException e) {
            img = null;
        }
        if (img == null) throw new ServiceException.UnknownPage("not a readable image");
        return parsePage(img);
    }

    /**
     * The recipes on the page in the image, as a JSON list of recipe objects (possibly empty);
     * parse it with {@link Recipes#parse}.
     *
     * @throws ServiceException.RateLimited the call is over the rate limit and did not run
     * @throws ServiceException.Transient   this attempt failed; try the page again
     * @throws ServiceException.UnknownPage the image is not a cookbook page
     */
    public String parsePage(BufferedImage image) throws ServiceException, InterruptedException {
        admit();
        int i = lookup.nearest(Fingerprint.of(image));
        if (i < 0) throw new ServiceException.UnknownPage("the image matches no cookbook page");
        int attempt = attempts.incrementAndGet(i);
        long delay = (long) (latency[i] * timeScale * 1e9);
        if (attempt <= failures[i]) {
            TimeUnit.NANOSECONDS.sleep((long) (delay * FAIL_FRACTION));
            throw new ServiceException.Transient("page failed on attempt " + attempt + "; try again");
        }
        TimeUnit.NANOSECONDS.sleep(delay);
        return json.get(i);
    }

    /** Takes one request from the bucket, or throws RateLimited. */
    private synchronized void admit() throws ServiceException.RateLimited {
        if (refillPerNano == 0) return;  // timeScale 0: no limit
        long now = System.nanoTime();
        tokens = Math.min(burst, tokens + (now - refilledAt) * refillPerNano);
        refilledAt = now;
        if (tokens >= 1) {
            tokens -= 1;
            return;
        }
        long wait = Math.max(1, (long) Math.ceil((1 - tokens) / refillPerNano / 1e6));
        throw new ServiceException.RateLimited("over the limit of " + requestsPerSecond
                + " requests per second; retry after " + wait + " ms", wait);
    }

    /** The rate limit, in calls per service second. */
    public double requestsPerSecond() {
        return requestsPerSecond;
    }
}
