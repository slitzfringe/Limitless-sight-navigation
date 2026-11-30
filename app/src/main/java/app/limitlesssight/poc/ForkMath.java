package app.limitlesssight.poc;

import java.util.Arrays;

/** Pure geometry helpers for choosing a road branch and estimating the road's vanishing point. */
final class ForkMath {
    static final int MIN_RUN_CELLS = 6;
    private static final float HALF_FOV_TAN = (float) Math.tan(Math.toRadians(40));

    private ForkMath() {}

    /** Grid column that a route bearing (degrees, right positive, relative to the camera) points at. */
    static float targetColumn(float relativeDeg, int gridWidth) {
        float t = (float) Math.tan(Math.toRadians(Math.max(-70f, Math.min(70f, relativeDeg)))) / HALF_FOV_TAN;
        return Math.max(0f, Math.min(gridWidth - 1f, gridWidth / 2f + t * gridWidth / 2f));
    }

    /**
     * Picks the road run (ascending lo/hi column pairs) that the route points at: the one containing
     * or nearest to targetX. Runs narrower than MIN_RUN_CELLS are noise. Ties go left (left-hand traffic).
     * Returns -1 when no run qualifies.
     */
    static int chooseRun(int[] lo, int[] hi, int count, float targetX) {
        int best = -1;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            if (hi[i] - lo[i] + 1 < MIN_RUN_CELLS) continue;
            float distance = targetX < lo[i] ? lo[i] - targetX : targetX > hi[i] ? targetX - hi[i] : 0f;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    /**
     * Vanishing point {x, y} (grid cells) of the road edges from rows with a single run, by fitting a
     * straight line to each edge; null when the rows do not converge plausibly.
     */
    static float[] vanishingPoint(int[] left, int[] right, boolean[] single, int fromRow, int toRow) {
        int n = 0;
        double sy = 0, syy = 0, sl = 0, syl = 0, sr = 0, syr = 0;
        for (int y = fromRow; y <= toRow; y++) {
            if (!single[y] || right[y] - left[y] < 8) continue;
            n++;
            sy += y;
            syy += (double) y * y;
            sl += left[y];
            syl += (double) y * left[y];
            sr += right[y];
            syr += (double) y * right[y];
        }
        if (n < 12) return null;
        double denominator = n * syy - sy * sy;
        if (denominator < 1e-6) return null;
        double bl = (n * syl - sy * sl) / denominator, al = (sl - bl * sy) / n;
        double br = (n * syr - sy * sr) / denominator, ar = (sr - br * sy) / n;
        // The left edge must run left and the right edge right as rows get nearer.
        if (br - bl < 0.3 || bl > 0.2 || br < -0.2) return null;
        double y = (al - ar) / (br - bl);
        double x = al + bl * y;
        if (y < -toRow || y > toRow * 0.8 || x < -50 || x > 210) return null;
        return new float[]{(float) x, (float) y};
    }

    static float median(float[] values, int count) {
        float[] copy = Arrays.copyOf(values, count);
        Arrays.sort(copy);
        return copy[count / 2];
    }
}
