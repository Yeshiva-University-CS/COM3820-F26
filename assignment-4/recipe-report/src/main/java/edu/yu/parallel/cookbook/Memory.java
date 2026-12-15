package edu.yu.parallel.cookbook;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.nio.file.Files;
import java.nio.file.Path;

/** The process's memory high-water mark (given code). */
public final class Memory {

    private Memory() { }

    /**
     * The most memory this process has used so far, in bytes. On Linux (the grading machine) it is
     * the process's peak resident set size ({@code VmHWM} in {@code /proc/self/status}), which
     * counts the whole JVM. Elsewhere it is the sum of the peaks of the JVM's memory pools (heap
     * and non-heap), which leaves out the JVM's own native memory and so is smaller.
     */
    public static long peakBytes() {
        Path status = Path.of("/proc/self/status");
        if (Files.isReadable(status)) {
            try {
                for (String line : Files.readAllLines(status)) {
                    if (line.startsWith("VmHWM:")) {
                        return Long.parseLong(line.replaceAll("[^0-9]", "")) * 1024;  // kB
                    }
                }
            } catch (IOException | NumberFormatException e) {
                // fall through to the JVM's own measure
            }
        }
        long sum = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            sum += pool.getPeakUsage().getUsed();
        }
        return sum;
    }

    /** The line {@code Sequential} prints last: {@code peak memory NN.N MB}. */
    public static String peakLine() {
        return String.format("peak memory %.1f MB", peakBytes() / 1e6);
    }
}
