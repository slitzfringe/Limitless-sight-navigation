package app.limitlesssight.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ForkMathTest {
    @Test public void routeBearingMapsToGridColumn() {
        assertEquals(80f, ForkMath.targetColumn(0, 160), 0.5f);
        assertTrue(ForkMath.targetColumn(-30, 160) < 40);
        assertTrue(ForkMath.targetColumn(30, 160) > 120);
        assertEquals(0f, ForkMath.targetColumn(-85, 160), 0.01f);
    }

    @Test public void chooseRunFollowsTheRouteSideAndIgnoresNoise() {
        int[] lo = {10, 60, 100}, hi = {40, 63, 140};
        assertEquals(0, ForkMath.chooseRun(lo, hi, 3, 20));
        assertEquals(2, ForkMath.chooseRun(lo, hi, 3, 120));
        // The 4-cell run in the middle is noise even when the target is on it
        assertEquals(0, ForkMath.chooseRun(lo, hi, 3, 62));
        // Equidistant between two branches goes left (left-hand traffic)
        assertEquals(0, ForkMath.chooseRun(new int[]{10, 100}, new int[]{40, 130}, 2, 70));
        assertEquals(-1, ForkMath.chooseRun(new int[]{10}, new int[]{12}, 1, 11));
    }

    private static int[][] converging(float vx, float vy, float leftSlope, float rightSlope, int rows) {
        int[] left = new int[rows], right = new int[rows];
        for (int y = 0; y < rows; y++) {
            left[y] = Math.round(vx + (y - vy) * leftSlope);
            right[y] = Math.round(vx + (y - vy) * rightSlope);
        }
        return new int[][]{left, right};
    }

    @Test public void vanishingPointIsRecoveredFromConvergingEdges() {
        int[][] edges = converging(90, 30, -0.9f, 1.1f, 90);
        boolean[] single = new boolean[90];
        java.util.Arrays.fill(single, true);
        float[] vp = ForkMath.vanishingPoint(edges[0], edges[1], single, 40, 82);
        assertNotNull(vp);
        assertEquals(90f, vp[0], 1.5f);
        assertEquals(30f, vp[1], 2f);
    }

    @Test public void vanishingPointRejectsParallelEdgesAndFewRows() {
        int[][] parallel = converging(80, 30, 0f, 0f, 90);
        for (int y = 0; y < 90; y++) {
            parallel[0][y] = 40;
            parallel[1][y] = 120;
        }
        boolean[] single = new boolean[90];
        java.util.Arrays.fill(single, true);
        assertNull(ForkMath.vanishingPoint(parallel[0], parallel[1], single, 40, 82));
        java.util.Arrays.fill(single, false);
        int[][] edges = converging(90, 30, -0.9f, 1.1f, 90);
        assertNull(ForkMath.vanishingPoint(edges[0], edges[1], single, 40, 82));
    }
}
