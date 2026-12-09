package edu.yu.parallel;

import edu.yu.parallel.cookbook.Dump;
import edu.yu.parallel.cookbook.Entry;
import edu.yu.parallel.cookbook.Index;
import edu.yu.parallel.cookbook.PageService;
import edu.yu.parallel.cookbook.PdfPages;
import edu.yu.parallel.cookbook.Recipe;
import edu.yu.parallel.cookbook.Recipes;
import edu.yu.parallel.cookbook.ServiceException;
import edu.yu.parallel.cookbook.Similarity;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HW3: the sequential pipeline over the cookbook library (given code; do not change it). It is
 * correct, it is the baseline your speedups are measured against, and it shows how the library
 * fits together. Implement {@link Parallel}.
 *
 * <p>Steps: ingest (render every page of every PDF and send it to the page service), assemble
 * whole recipes and number them, build the index (one sorted list of entries), dump it, find
 * near-duplicates.
 *
 * <p>Run (from the {@code assignment-3} folder, after {@code mvn package}):
 * {@code java -cp target/recipe-db-1.0.jar edu.yu.parallel.Sequential [--rate R] [--time-scale S] [--dump FILE] PDF...}.
 * At time scale 1 it takes about 7 minutes.
 */
public class Sequential {

    public static void main(String[] args) throws Exception {
        double timeScale = 1.0;
        int rate = 40;
        Path dumpFile = null;
        List<Path> pdfs = new ArrayList<>();
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--time-scale" -> timeScale = Double.parseDouble(args[++a]);
                case "--rate" -> rate = Integer.parseInt(args[++a]);
                case "--dump" -> dumpFile = Path.of(args[++a]);
                default -> pdfs.add(Path.of(args[a]));
            }
        }
        long t0 = System.nanoTime();

        // 1. Ingest: render each page, send it to the service, retry transient failures.
        List<Recipe> fromPages = new ArrayList<>();
        int pages = 0, retries = 0, limited = 0, unknown = 0;
        long renderNanos = 0;
        PageService service = PageService.getInstance(rate, timeScale);  // requests per second, 40 by default
        for (Path pdf : pdfs) {
            try (PdfPages doc = PdfPages.open(pdf)) {
                for (int page = 1; page <= doc.pageCount(); page++) {
                    long r0 = System.nanoTime();
                    BufferedImage image = doc.render(page);
                    renderNanos += System.nanoTime() - r0;
                    pages++;
                    while (true) {
                        try {
                            fromPages.addAll(Recipes.parse(service.parsePage(image)));
                            break;
                        } catch (ServiceException.Transient e) {
                            retries++;
                        } catch (ServiceException.RateLimited e) {
                            limited++;
                            Thread.sleep(e.retryAfterMillis());
                        } catch (ServiceException.UnknownPage e) {
                            unknown++;
                            System.out.printf("    %s page %d: not recognized%n", doc.name(), page);
                            break;
                        }
                    }
                }
            }
        }
        long t1 = lap("ingest", t0, pdfs.size() + " PDFs, " + pages + " pages (rendering " + ms(renderNanos) + "), "
                + fromPages.size() + " recipe objects, " + retries + " retries, " + limited + " rate-limited, " + unknown + " unknown");

        // 2. Assemble: whole recipes as they are; parts of multi-page recipes grouped by id and joined.
        List<Recipe> whole = new ArrayList<>();
        Map<String, List<Recipe>> parts = new LinkedHashMap<>();
        for (Recipe r : fromPages) {
            if (r.isWhole()) whole.add(r);
            else parts.computeIfAbsent(r.id(), k -> new ArrayList<>()).add(r);
        }
        for (List<Recipe> chain : parts.values()) whole.add(Recipes.join(chain));
        List<Recipe> recipes = Recipes.number(whole);  // recipe number = position in this list
        long t2 = lap("assemble", t1, recipes.size() + " recipes (" + parts.size() + " joined from parts)");

        // 3. Index: every recipe's entries, then one sort.
        List<Entry> index = new ArrayList<>();
        for (int i = 0; i < recipes.size(); i++) index.addAll(Index.entries(i, recipes.get(i)));
        long t3a = System.nanoTime();
        Collections.sort(index);
        long t3 = lap("index", t2, index.size() + " entries; computing " + ms(t3a - t2) + ", sorting " + ms(System.nanoTime() - t3a));

        // 4. Dump: the canonical form graders compare.
        String hash = Dump.sha256(recipes, index);
        if (dumpFile != null) Dump.write(dumpFile, recipes, index);
        long t4 = lap("dump", t3, "sha256 " + hash.substring(0, 16) + "...");

        // 5. Near-duplicates: all pairs i < j of canonical texts.
        List<String> texts = new ArrayList<>();
        for (Recipe r : recipes) texts.add(Similarity.canonicalText(r));
        List<int[]> dups = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++)
            for (int j = i + 1; j < texts.size(); j++)
                if (Similarity.isDuplicate(texts.get(i), texts.get(j))) dups.add(new int[] {i, j});
        long t5 = lap("duplicates", t4, dups.size() + " pairs");
        for (int[] d : dups) System.out.printf("    %s ~ %s%n", recipes.get(d[0]).id(), recipes.get(d[1]).id());

        System.out.printf("total %s%n", ms(System.nanoTime() - t0));
    }

    static long lap(String phase, long since, String what) {
        long now = System.nanoTime();
        System.out.printf("%-11s %9s  %s%n", phase, ms(now - since), what);
        return now;
    }

    static String ms(long nanos) {
        return String.format("%.1f ms", nanos / 1e6);
    }
}
