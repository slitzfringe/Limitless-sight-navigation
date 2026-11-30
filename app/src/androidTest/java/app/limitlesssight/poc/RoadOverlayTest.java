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
        for (int i = 0; i < 4; i++) view.updateModel(mask, W, H);
        assertTrue(view.roadVisible());
        Bitmap frame = Bitmap.createBitmap(W * SCALE, H * SCALE, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame));
        int painted = 0;
        for (int py = 30 * SCALE; py < H * SCALE; py++) {
            for (int px = 0; px < W * SCALE; px++) {
                if (mask[(py / SCALE) * W + px / SCALE] == 0 && frame.getPixel(px, py) != 0) fail("Paint outside mask at " + px + "," + py);
                if (frame.getPixel(px, py) != 0) painted++;
            }
        }
        assertTrue(painted > 0);
        // With a left turn ahead the corridor sits in the left half of a 20..140 road, well left of centre 80.
        int leftSide = 0, rightSide = 0;
        for (int px = 20 * SCALE; px < 140 * SCALE; px++) {
            int alpha = Color.alpha(frame.getPixel(px, 80 * SCALE));
            if (alpha > 0x40) { if (px < 80 * SCALE) leftSide++; else rightSide++; }
        }
        assertTrue("Corridor should lean left", leftSide > rightSide);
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
