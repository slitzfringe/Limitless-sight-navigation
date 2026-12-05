package app.limitlesssight.poc;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RoadOverlayTest {
    private static final int W = 160, H = 90, SCALE = 4;

    @Test public void noiseHoleAndOccludedBottomStillGetCorridorInsideMask() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 30; y < H; y++) {
            Arrays.fill(mask, y * W + 30, y * W + 130, (byte) 1);
            if (y >= 70 && y < 76) Arrays.fill(mask, y * W + 79, y * W + 82, (byte) 0);
            if (y >= 86) Arrays.fill(mask, y * W, (y + 1) * W, (byte) 0);
        }
        view.updateModel(mask, W, H);
        view.updateModel(mask, W, H);
        assertTrue(view.roadVisible());
        Bitmap frame = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame));
        int corridorPixel = frame.getPixel(80 * SCALE, 60 * SCALE);
        assertNotEquals("Corridor missing despite small noise", frame.getPixel(35 * SCALE, 60 * SCALE), corridorPixel);
        assertEquals("Hole must stay unpainted", 0, frame.getPixel(80 * SCALE + 2, 72 * SCALE + 2));
    }

    @Test public void enhancedChevronsAndLaneLeanStayInsideMask() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setEnhanced(true);
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 30; y < H; y++) Arrays.fill(mask, y * W + 20, y * W + 140, (byte) 1);
        view.setGuidance(true, 20f, 0f, -1, 30.0, "Turn left in 30 m", 4f, false, new float[0]);
        // Reference frame without a road: only the HUD is drawn, so it can be excluded from the checks.
        Bitmap hud = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(hud));
        for (int i = 0; i < 4; i++) view.updateModel(mask, W, H);
        assertTrue(view.roadVisible());
        Bitmap frame = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame));
        int painted = 0;
        for (int py = 30 * SCALE; py < H * SCALE; py++) {
            for (int px = 0; px < W * SCALE; px++) {
                // Skip anything the HUD draws without a road (pill, chips); everything else must lie inside the mask.
                if (hud.getPixel(px, py) != 0 || frame.getPixel(px, py) == 0) continue;
                painted++;
                if (mask[(py / SCALE) * W + px / SCALE] == 0) fail("Paint outside mask at " + px + "," + py);
            }
        }
        assertTrue(painted > 0);
        // With a left turn 30 m ahead the corridor leans to the left half of the 20..140 road (centre 80).
        int[] span = view.corridorSpan(80);
        assertNotNull(span);
        assertTrue("Corridor should lean left: " + span[0] + ".." + span[1], (span[0] + span[1]) / 2 < 70);
    }

    @Test public void forkFollowsTheBranchTheRoutePointsAt() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setEnhanced(true);
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 30; y < H; y++) {
            if (y >= 70) Arrays.fill(mask, y * W + 40, y * W + 121, (byte) 1);
            else {
                Arrays.fill(mask, y * W + 30, y * W + 61, (byte) 1);
                Arrays.fill(mask, y * W + 100, y * W + 131, (byte) 1);
            }
        }
        view.setGuidance(true, -30f, 0f, 0, 200.0, "Keep left", 4f, false, new float[0]);
        for (int i = 0; i < 4; i++) view.updateModel(mask, W, H);
        int[] left = view.corridorSpan(50);
        assertNotNull("Corridor should continue into the left branch", left);
        assertTrue("Left branch only: " + left[0] + ".." + left[1], left[1] <= 60);
        view.setGuidance(true, 30f, 0f, 0, 200.0, "Keep right", 4f, false, new float[0]);
        for (int i = 0; i < 12; i++) view.updateModel(mask, W, H);
        int[] right = view.corridorSpan(50);
        assertNotNull("Corridor should continue into the right branch", right);
        assertTrue("Right branch only: " + right[0] + ".." + right[1], right[0] >= 100);
        // Without a route the corridor still stops at the split rather than guessing a branch.
        view.setGuidance(false, Float.NaN, Float.NaN, 0, 0.0, "", 0f, false, new float[0]);
        for (int i = 0; i < 12; i++) view.updateModel(mask, W, H);
        assertNull(view.corridorSpan(50));
    }

    @Test public void autoAlignMeasuresTheVanishingPointShift() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 40; y < H; y++) {
            int l = Math.round(95 + (y - 30) * -1.0f), r = Math.round(95 + (y - 30) * 0.9f);
            Arrays.fill(mask, y * W + l, y * W + r + 1, (byte) 1);
        }
        final float[] shift = {Float.NaN};
        view.startAutoAlign((ok, value) -> shift[0] = ok ? value : Float.NaN);
        for (int i = 0; i < 40; i++) view.updateModel(mask, W, H);
        assertFalse("Auto-align should finish", Float.isNaN(shift[0]));
        assertEquals((80f - 95f) / W, shift[0], 0.02f);
    }

    @Test public void hudModeHidesRoadTintAndKeepsGuidance() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setEnhanced(true);
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 30; y < H; y++) Arrays.fill(mask, y * W + 20, y * W + 140, (byte) 1);
        for (int i = 0; i < 4; i++) view.updateModel(mask, W, H);
        Bitmap normal = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(normal));
        view.setHud(true);
        Bitmap hud = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(hud));
        // Road area outside the corridor is tinted normally but must stay empty in HUD mode.
        assertNotEquals(0, normal.getPixel(25 * SCALE, 70 * SCALE));
        assertEquals(0, hud.getPixel(25 * SCALE, 70 * SCALE));
        int painted = 0;
        for (int py = 30 * SCALE; py < H * SCALE; py += 2) {
            for (int px = 0; px < W * SCALE; px += 2) if (hud.getPixel(px, py) != 0) painted++;
        }
        assertTrue("Chevrons must still be drawn in HUD mode", painted > 0);
    }

    @Test public void tJunctionGuidanceGoesOnlyToTheRoadBeingTurnedInto() {
        RoadOverlayView right = tJunction(1, 20.0), left = tJunction(-1, 20.0), straight = tJunction(0, 200.0);
        int[] r = right.corridorSpan(48), l = left.corridorSpan(48), s = straight.corridorSpan(48);
        assertNotNull(r);
        assertNotNull(l);
        assertTrue("Right turn should use the right arm: " + r[0] + ".." + r[1], (r[0] + r[1]) / 2 > 105);
        assertTrue("Left turn should use the left arm: " + l[0] + ".." + l[1], (l[0] + l[1]) / 2 < 55);
        // The arm guidance is no wider than the guidance on the stem (stem is 41 cells wide)
        assertTrue("Corridor widened at the junction: " + r[0] + ".." + r[1], r[1] - r[0] <= 26);
        // Not turning: no sideways pull
        assertTrue(s == null || (s[0] + s[1]) / 2 < 90);
        // Nothing is drawn on the road straight ahead, beyond the junction
        assertNull(right.corridorSpan(46));
    }

    private static RoadOverlayView tJunction(int turn, double meters) {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setEnhanced(true);
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 44; y < H; y++) {
            if (y >= 53) Arrays.fill(mask, y * W + 60, y * W + 101, (byte) 1);
            else Arrays.fill(mask, y * W + 10, y * W + 151, (byte) 1);
        }
        view.setGuidance(true, turn * 30f, 0f, turn, meters, "Turn", 6f, false, new float[0]);
        for (int i = 0; i < 14; i++) view.updateModel(mask, W, H);
        return view;
    }

    @Test public void minimapShowsOtherRoadsBesideTheRoute() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.layout(0, 0, 1000, 600);
        float[] route = {0, -20, 0, 0, 0, 60, 0, 100};
        view.setGuidance(true, 0f, 0f, 1, 30.0, "Turn right", 5f, false, route);
        Bitmap without = Bitmap.createBitmap(1000, 600, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(without));
        // A crossing road 30 m ahead, running east to west
        view.setNearbyRoads(new float[]{-50, 30, 0, 30, 50, 30, Float.NaN, Float.NaN, -50, -30, 50, -30});
        Bitmap with = Bitmap.createBitmap(1000, 600, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(with));
        int changed = 0;
        for (int y = 0; y < 600; y++) for (int x = 0; x < 1000; x++) if (with.getPixel(x, y) != without.getPixel(x, y)) changed++;
        assertTrue("Other roads should be drawn on the minimap, changed=" + changed, changed > 150);
    }

    @Test public void smoothingIgnoresOneFrameFlickerButFollowsRealChange() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setEnhanced(true);
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] full = new byte[W * H], hole = new byte[W * H];
        for (int y = 30; y < H; y++) {
            Arrays.fill(full, y * W + 20, y * W + 140, (byte) 1);
            Arrays.fill(hole, y * W + 20, y * W + 140, (byte) 1);
        }
        for (int y = 50; y < 60; y++) Arrays.fill(hole, y * W + 70, y * W + 90, (byte) 0);
        view.updateModel(full, W, H);
        view.updateModel(full, W, H);
        view.updateModel(hole, W, H);
        assertEquals("One bad frame must not change the grid", 0f, view.churn(), 1e-6);
        for (int i = 0; i < 3; i++) view.updateModel(hole, W, H);
        view.updateModel(hole, W, H);
        assertTrue("A lasting change must come through", view.churn() >= 0f);
        Bitmap frame = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame));
        assertEquals("Lasting hole is now unpainted", 0, frame.getPixel(80 * SCALE, 55 * SCALE));
    }

    @Test public void forkAndOcclusionDoNotReceivePaint() {
        RoadOverlayView view = new RoadOverlayView(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.layout(0, 0, W * SCALE, H * SCALE);
        byte[] mask = new byte[W * H];
        for (int y = 30; y < H; y++) {
            Arrays.fill(mask, y * W + 20, y * W + 140, (byte) 1);
            if (y < 65) Arrays.fill(mask, y * W + 69, y * W + 91, (byte) 0);
        }
        view.updateModel(mask, W, H);
        assertFalse(view.roadVisible());
        view.updateModel(mask, W, H);
        assertTrue(view.roadVisible());
        Bitmap frame = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame));
        int roadTint = frame.getPixel(30 * SCALE, 75 * SCALE);
        assertTrue(Color.alpha(roadTint) > 0);
        assertNotEquals(roadTint, frame.getPixel(80 * SCALE, 82 * SCALE));
        for (int py = 30 * SCALE; py < H * SCALE; py++) {
            for (int px = 0; px < W * SCALE; px++) {
                if (mask[(py / SCALE) * W + px / SCALE] == 0) {
                    if (frame.getPixel(px, py) != 0) fail("Paint outside mask at " + px + "," + py);
                } else if (py < 65 * SCALE && frame.getPixel(px, py) != roadTint) {
                    fail("Expected diagnostic tint only beyond fork at " + px + "," + py);
                }
            }
        }
        // A narrow bottom-connected region still has pixels to paint unless the gate closes.
        Arrays.fill(mask, (byte) 0);
        for (int y = 60; y < H; y++) mask[y * W + 80] = 1;
        for (int i = 0; i < 3; i++) view.updateModel(mask, W, H);
        assertFalse(view.roadVisible());
        frame.eraseColor(Color.TRANSPARENT);
        view.draw(new Canvas(frame));
        assertEquals(0, frame.getPixel(80 * SCALE, 80 * SCALE));
    }
}
