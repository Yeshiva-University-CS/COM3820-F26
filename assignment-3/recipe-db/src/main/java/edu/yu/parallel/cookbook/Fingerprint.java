package edu.yu.parallel.cookbook;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Perceptual page fingerprint, used by {@link PageService} to recognize a rendered page whatever
 * the renderer or resolution. Internal to the service.
 *
 * <p>The image becomes grayscale (transparent counts as white) and is reduced by area averaging
 * to 32 x 32 cells. To compare, each cell becomes its darkness above the page's lightest cell and
 * the vector is scaled to length 32; distance is the mean absolute difference per cell. Lookup
 * takes the nearest page within {@link #MATCH_DISTANCE}: an 8 x 8 pass picks 8 candidates and the
 * full vector decides. Same method as the course's Python reference service.
 */
final class Fingerprint {
    static final int SIZE = 32, COARSE = 8, CANDIDATES = 8;
    static final double MATCH_DISTANCE = 0.12;

    private Fingerprint() { }

    /** SIZE*SIZE cells of mean gray (0 black .. 255 white). */
    static int[] of(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        double[] gray = new double[w * h];
        if (img.getType() == BufferedImage.TYPE_BYTE_GRAY) {
            byte[] px = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
            for (int i = 0; i < w * h; i++) gray[i] = px[i] & 0xff;
        } else {
            int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
            boolean alpha = img.getColorModel().hasAlpha();
            for (int i = 0; i < w * h; i++) {
                int p = argb[i], a = alpha ? p >>> 24 : 255;
                int r = over((p >> 16) & 0xff, a), g = over((p >> 8) & 0xff, a), b = over(p & 0xff, a);
                gray[i] = (r * 19595 + g * 38470 + b * 7471 + 0x8000) >> 16;
            }
        }
        // Area average onto SIZE x SIZE cells, with fractional pixel coverage at cell edges.
        int[] cells = new int[SIZE * SIZE];
        double sx = (double) w / SIZE, sy = (double) h / SIZE;
        for (int cy = 0; cy < SIZE; cy++) {
            double y0 = cy * sy, y1 = y0 + sy;
            for (int cx = 0; cx < SIZE; cx++) {
                double x0 = cx * sx, x1 = x0 + sx, sum = 0, area = 0;
                for (int y = (int) y0; y < Math.min(h, Math.ceil(y1)); y++) {
                    double fy = Math.min(y + 1, y1) - Math.max(y, y0);
                    for (int x = (int) x0; x < Math.min(w, Math.ceil(x1)); x++) {
                        double f = fy * (Math.min(x + 1, x1) - Math.max(x, x0));
                        sum += f * gray[y * w + x];
                        area += f;
                    }
                }
                cells[cy * SIZE + cx] = (int) Math.round(sum / area);
            }
        }
        return cells;
    }

    private static int over(int c, int a) {  // composite on white
        return (c * a + 255 * (255 - a) + 127) / 255;
    }

    static double[] normalized(double[] cells, int size) {
        double lo = Double.MAX_VALUE;
        double[] dark = new double[cells.length];
        for (int i = 0; i < cells.length; i++) lo = Math.min(lo, dark[i] = 255 - cells[i]);
        double norm = 0;
        for (int i = 0; i < dark.length; i++) {
            dark[i] -= lo;
            norm += dark[i] * dark[i];
        }
        norm = Math.sqrt(norm);
        if (norm > 0) for (int i = 0; i < dark.length; i++) dark[i] = dark[i] * size / norm;
        return dark;
    }

    static double[] coarse(int[] cells) {
        int f = SIZE / COARSE;
        double[] out = new double[COARSE * COARSE];
        for (int r = 0; r < COARSE; r++)
            for (int c = 0; c < COARSE; c++) {
                double s = 0;
                for (int i = 0; i < f; i++) for (int j = 0; j < f; j++) s += cells[(r * f + i) * SIZE + c * f + j];
                out[r * COARSE + c] = s / (f * f);
            }
        return out;
    }

    static double distance(double[] u, double[] v) {
        double s = 0;
        for (int i = 0; i < u.length; i++) s += Math.abs(u[i] - v[i]);
        return s / u.length;
    }

    static double[] asDouble(int[] cells) {
        double[] d = new double[cells.length];
        for (int i = 0; i < cells.length; i++) d[i] = cells[i];
        return d;
    }

    /** Nearest-page lookup over the pages' fingerprints. Immutable after construction. */
    static final class Lookup {
        private final List<double[]> fine = new ArrayList<>(), coarse = new ArrayList<>();

        Lookup(List<int[]> fingerprints) {
            for (int[] fp : fingerprints) {
                fine.add(normalized(asDouble(fp), SIZE));
                coarse.add(normalized(Fingerprint.coarse(fp), COARSE));
            }
        }

        /** Index of the nearest page, or -1 if none is within MATCH_DISTANCE. */
        int nearest(int[] fp) {
            double[] c = normalized(Fingerprint.coarse(fp), COARSE), f = normalized(asDouble(fp), SIZE);
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < coarse.size(); i++) order.add(i);
            double[] dc = new double[coarse.size()];
            for (int i = 0; i < dc.length; i++) dc[i] = distance(c, coarse.get(i));
            order.sort(Comparator.comparingDouble(i -> dc[i]));
            int best = -1;
            double bestD = Double.MAX_VALUE;
            for (int i : order.subList(0, Math.min(CANDIDATES, order.size()))) {
                double d = distance(f, fine.get(i));
                if (d < bestD || (d == bestD && i < best)) {
                    bestD = d;
                    best = i;
                }
            }
            return bestD <= MATCH_DISTANCE ? best : -1;
        }
    }
}
