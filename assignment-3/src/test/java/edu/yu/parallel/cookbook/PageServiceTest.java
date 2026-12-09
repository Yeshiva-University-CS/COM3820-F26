package edu.yu.parallel.cookbook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Page service and renderer tests on made-up pages (no cookbook data). */
class PageServiceTest {

    /** A made-up page: a few dark blocks whose layout depends on k. */
    static BufferedImage page(int k, int width) {
        int height = width * 11 / 8;
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.BLACK);
        java.util.Random rnd = new java.util.Random(k);
        for (int b = 0; b < 6; b++)
            g.fillRect((int) (rnd.nextDouble() * 0.75 * width), (int) (rnd.nextDouble() * 0.75 * height), width / 5, height / 9);
        g.dispose();
        return img;
    }

    /** A bundle of 4 pages: page k has latency[k], failures[k] and one recipe titled "Recipe k". */
    static InputStream bundle(double[] latency, int[] failures) {
        JSONArray pages = new JSONArray();
        for (int k = 0; k < latency.length; k++) {
            int[] fp = Fingerprint.of(page(k, 400));
            byte[] b = new byte[fp.length];
            for (int i = 0; i < fp.length; i++) b[i] = (byte) fp[i];
            JSONArray recipes = new JSONArray().put(new JSONObject().put("title", "Recipe " + k));
            pages.put(new JSONObject().put("pdf", "test").put("page", k + 1).put("fingerprint", HexFormat.of().formatHex(b))
                    .put("latency", latency[k]).put("failures", failures[k]).put("recipes", recipes));
        }
        String json = new JSONObject().put("format", 1).put("fingerprint_size", Fingerprint.SIZE).put("pages", pages).toString();
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    static String title(String json) {
        return new JSONArray(json).getJSONObject(0).getString("title");
    }

    @Test
    void recognizesPagesAtAnyResolutionAndFormat() throws Exception {
        { PageService s = new PageService(bundle(new double[4], new int[4]), 4, 0);
            for (int k = 0; k < 4; k++) {
                assertEquals("Recipe " + k, title(s.parsePage(page(k, 850))));
                assertEquals("Recipe " + k, title(s.parsePage(page(k, 612))));
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                ImageIO.write(page(k, 1275), "png", png);
                assertEquals("Recipe " + k, title(s.parsePage(png.toByteArray())));
            }
        }
    }

    @Test
    void rejectsUnknownImages() throws Exception {
        { PageService s = new PageService(bundle(new double[4], new int[4]), 4, 0);
            assertThrows(ServiceException.UnknownPage.class, () -> s.parsePage(page(99, 600)));
            BufferedImage blank = new BufferedImage(600, 800, BufferedImage.TYPE_INT_RGB);
            assertThrows(ServiceException.UnknownPage.class, () -> s.parsePage(blank));
            assertThrows(ServiceException.UnknownPage.class, () -> s.parsePage(new byte[] {1, 2, 3}));
        }
    }

    @Test
    void transientFailuresThenSuccess() throws Exception {
        { PageService s = new PageService(bundle(new double[4], new int[] {0, 2, 0, 0}), 4, 0);
            assertThrows(ServiceException.Transient.class, () -> s.parsePage(page(1, 600)));
            assertThrows(ServiceException.Transient.class, () -> s.parsePage(page(1, 600)));
            assertEquals("Recipe 1", title(s.parsePage(page(1, 600))));
            assertEquals("Recipe 0", title(s.parsePage(page(0, 600))));
        }
    }

    @Test
    void rateLimitRejectsWithRetryAfter() throws Exception {
        // 5 requests per second, bucket of 5, no page delay (time scale 1 so the limit applies).
        PageService s = new PageService(bundle(new double[4], new int[4]), 5, 1.0);
        for (int k = 0; k < 5; k++) assertEquals("Recipe " + (k % 4), title(s.parsePage(page(k % 4, 600))));
        ServiceException.RateLimited e = assertThrows(ServiceException.RateLimited.class, () -> s.parsePage(page(0, 600)));
        assertTrue(e.retryAfterMillis() > 100 && e.retryAfterMillis() <= 200, "retry after " + e.retryAfterMillis());
        Thread.sleep(e.retryAfterMillis());
        assertEquals("Recipe 0", title(s.parsePage(page(0, 600))));
        assertThrows(ServiceException.RateLimited.class, () -> s.parsePage(page(0, 600)));
    }

    @Test
    void rateIsInServiceSeconds() throws Exception {
        // At time scale 0.1 a limit of 2 per second refills in 50 ms of real time; at 0 there is no limit.
        PageService s = new PageService(bundle(new double[4], new int[4]), 2, 0.1);
        s.parsePage(page(0, 600));
        s.parsePage(page(1, 600));
        ServiceException.RateLimited e = assertThrows(ServiceException.RateLimited.class, () -> s.parsePage(page(2, 600)));
        assertTrue(e.retryAfterMillis() <= 50, "retry after " + e.retryAfterMillis());
        PageService free = new PageService(bundle(new double[4], new int[4]), 1, 0);
        for (int k = 0; k < 50; k++) free.parsePage(page(k % 4, 600));
    }

    @Test
    void noLimitOnCallsInProgress() throws Exception {
        // 8 calls of 0.4 s each, within the rate: they overlap, so all finish in well under 8 x 0.4 s.
        PageService s = new PageService(bundle(new double[] {0.4, 0.4, 0.4, 0.4}, new int[4]), 100, 1.0);
        ExecutorService ex = Executors.newFixedThreadPool(8);
        long t0 = System.nanoTime();
        List<Future<String>> fs = new java.util.ArrayList<>();
        for (int k = 0; k < 8; k++) {
            int p = k % 4;
            fs.add(ex.submit(() -> s.parsePage(page(p, 600))));
        }
        for (int k = 0; k < 8; k++) assertEquals("Recipe " + (k % 4), title(fs.get(k).get()));
        assertTrue(System.nanoTime() - t0 < 1_500_000_000L, "calls did not overlap");
        ex.shutdown();
    }

    @Test
    void bundledServiceIsASingleton() {
        PageService s = PageService.getInstance(4, 0);
        assertTrue(s == PageService.getInstance(4, 0));
        assertEquals(4.0, s.requestsPerSecond());
        assertThrows(IllegalStateException.class, () -> PageService.getInstance(8, 0));
        assertThrows(IllegalArgumentException.class, () -> new PageService(bundle(new double[4], new int[4]), 0, 1));
        assertThrows(IllegalStateException.class, () -> PageService.getInstance(4, 1));
    }

    @Test
    void bundleIsEncryptedAndRoundTrips() throws Exception {
        byte[] json = bundle(new double[4], new int[4]).readAllBytes();
        byte[] enc = Bundle.encode(json);
        assertTrue(!new String(enc, StandardCharsets.ISO_8859_1).contains("Recipe 0"));
        assertEquals(new String(json, StandardCharsets.UTF_8), new String(Bundle.decode(enc), StandardCharsets.UTF_8));
        enc[enc.length - 1] ^= 1;
        assertThrows(IllegalStateException.class, () -> Bundle.decode(enc));
        assertThrows(IllegalStateException.class, () -> Bundle.decode(json));
        try (InputStream in = PageService.class.getResourceAsStream("pages.bin")) {
            String raw = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(!raw.contains("ingredients") && !raw.contains("recipes"));
        }
        assertEquals(null, PageService.class.getResource("pages.json"));
    }

    @Test
    void pdfPagesRendersAndGuardsItsThread(@TempDir Path dir) throws Exception {
        Path pdf = dir.resolve("two.pdf");
        try (PDDocument d = new PDDocument()) {
            d.addPage(new PDPage());
            d.addPage(new PDPage());
            d.save(pdf.toFile());
        }
        try (PdfPages p = PdfPages.open(pdf)) {
            assertEquals("two", p.name());
            assertEquals(2, p.pageCount());
            BufferedImage img = p.render(1);
            assertEquals(BufferedImage.TYPE_BYTE_GRAY, img.getType());
            assertTrue(Math.abs(8.5 * PdfPages.DPI - img.getWidth()) <= 1, "width " + img.getWidth());
            assertThrows(IllegalArgumentException.class, () -> p.render(3));
            ExecutorService ex = Executors.newSingleThreadExecutor();
            Exception e = assertThrows(Exception.class, () -> ex.submit(() -> p.render(1)).get());
            assertTrue(e.getCause() instanceof IllegalStateException, e.toString());
            ex.shutdown();
        }
    }
}
