package edu.yu.parallel;

import java.nio.file.Path;
import org.apache.commons.lang3.NotImplementedException;

/**
 * HW4 part B: your report, doing what {@link Sequential} does, with streams. Sequential is
 * correct and is the baseline your speedup is measured against; do not change it.
 *
 * <p>Steps: read the hand-off file, assemble whole recipes and number them, resolve every name
 * through the redirects, compute the report with streams and collectors, find near-duplicates with
 * a parallel stream.
 *
 * <p>Make it as fast as you can. The output (report hash and duplicate pairs) must be the same as
 * Sequential's, in Sequential's format, ending with the peak memory line ({@link
 * edu.yu.parallel.cookbook.Memory#peakLine}). See the assignment's rules for what you may and may not use.
 *
 * <p>Run (from the {@code recipe-report} folder, after {@code mvn package}):
 * {@code java -cp target/recipe-report-1.0.jar edu.yu.parallel.Parallel --in HANDOFF [--report FILE]}.
 */
public class Parallel {

    public static void main(String[] args) throws Exception {
        Path in = null, reportFile = null;
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--in" -> in = Path.of(args[++a]);
                case "--report" -> reportFile = Path.of(args[++a]);
                default -> throw new IllegalArgumentException("unknown argument " + args[a]);
            }
        }
        if (in == null) throw new IllegalArgumentException("--in HANDOFF is required");

        throw new NotImplementedException("Parallel is not implemented yet");
    }
}
