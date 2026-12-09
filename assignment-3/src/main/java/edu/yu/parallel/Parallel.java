package edu.yu.parallel;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.lang3.NotImplementedException;

/**
 * HW3: your parallel pipeline, doing what {@link Sequential} does. Sequential is correct and is the
 * baseline your speedups are measured against; do not change it.
 *
 * <p>Steps: ingest (render every page of every PDF and send it to the page service), assemble
 * whole recipes and number them, build the index (one sorted list of entries), dump it, find
 * near-duplicates.
 *
 * <p>Make it as fast as you can. The output (index hash and duplicate pairs) must be the same as
 * Sequential's. See the assignment's rules for what you may and may not use.
 *
 * <p>Run (from the {@code assignment-3} folder, after {@code mvn package}):
 * {@code java -cp target/recipe-db-1.0.jar edu.yu.parallel.Parallel [--rate R] [--time-scale S] [--dump FILE] PDF...}.
 * The time scale multiplies the page service's delays and its rate limit: 1 is the real setting
 * (a sequential run takes about 7 minutes), 0 removes delays and the limit. Develop at 0 or 0.1;
 * measure at 1.
 */
public class Parallel {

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

        throw new NotImplementedException("Parallel is not implemented yet");
    }
}
