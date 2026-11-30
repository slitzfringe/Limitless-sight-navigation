package app.limitlesssight.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class LensCheckTest {
    private static int[] flat(int gray) {
        int[] pixels = new int[LensCheck.SAMPLE_W * LensCheck.SAMPLE_H];
        Arrays.fill(pixels, 0xFF000000 | gray << 16 | gray << 8 | gray);
        return pixels;
    }

    private static void run(LensCheck check, int frames, long stepMs, int poses) {
        check.begin(1000);
        for (int i = 0; i < frames; i++) {
            long now = 1000 + i * stepMs;
            check.frame(now);
            if (check.sampleDue(now)) check.addImage(flat(100));
        }
        for (int i = 0; i < poses; i++) check.pose(2f, -5f, true);
    }

    @Test public void fullCheckProducesMetrics() {
        LensCheck check = new LensCheck();
        run(check, 121, 33, 10);
        LensResult result = check.finish(true);
        assertNotNull(result);
        assertEquals(30.3, result.fps, 0.5);
        assertEquals(100, result.brightness, 1);
        assertEquals(0, result.sharpness, 0.01);
        assertEquals(2, result.roll, 0.01);
        assertEquals(-5, result.pitch, 0.01);
        assertFalse(check.running());
    }

    @Test public void incompleteChecksAreRejected() {
        LensCheck shortRun = new LensCheck();
        run(shortRun, 30, 33, 10);
        assertNull(shortRun.finish(true));
        LensCheck noPose = new LensCheck();
        run(noPose, 121, 33, 2);
        assertNull(noPose.finish(true));
        LensCheck portrait = new LensCheck();
        run(portrait, 121, 33, 10);
        assertNull(portrait.finish(false));
    }

    @Test public void flatPhoneReadingsAreIgnoredAndCancelReportsState() {
        LensCheck check = new LensCheck();
        check.begin(1000);
        for (int i = 0; i < 20; i++) check.pose(0f, 0f, false);
        assertTrue(check.counts().contains("pose_samples=0"));
        assertTrue(check.cancel());
        assertFalse(check.cancel());
    }
}
