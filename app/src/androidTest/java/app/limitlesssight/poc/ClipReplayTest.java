package app.limitlesssight.poc;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Replays recorded clips through the real model and overlay and reports stability metrics.
 * Run: adb shell am instrument -w -e class app.limitlesssight.poc.ClipReplayTest -e clip 20261129_175510 ...
 * Output goes to the app's external files "replay" folder. No labels are needed; this measures flicker and gaps.
 */
@RunWith(AndroidJUnit4.class)
public class ClipReplayTest {
    private static final int W = 1024, H = 512;

    @Test public void replayClip() throws Exception {
        String clip = InstrumentationRegistry.getArguments().getString("clip");
        Assume.assumeNotNull(clip);
        String step = InstrumentationRegistry.getArguments().getString("every", "1");
        int every = Math.max(1, Integer.parseInt(step));
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File clipDir = new File(context.getExternalFilesDir("clips"), clip);
        File[] frames = clipDir.listFiles((dir, name) -> name.startsWith("frame_") && name.endsWith(".jpg"));
        Assume.assumeNotNull((Object) frames);
        Arrays.sort(frames);
        File out = new File(context.getExternalFilesDir("replay"), clip + ("1".equals(InstrumentationRegistry.getArguments().getString("enhanced", "0")) ? "_enh" : "_raw"));
        assertTrue(out.mkdirs() || out.isDirectory());

        final AtomicReference<byte[]> latest = new AtomicReference<>();
        final AtomicReference<CountDownLatch> gate = new AtomicReference<>();
        FfnetRoadSegmenter segmenter = new FfnetRoadSegmenter(context, W, H, 4, "auto", new FfnetRoadSegmenter.Listener() {
            @Override public void result(byte[] roadMask, int width, int height, long latencyMs, long prepMs, long inferMs, long postMs) {
                latest.set(roadMask);
                gate.get().countDown();
            }
            @Override public void failed(String reason) {
                gate.get().countDown();
            }
        });
        boolean enhanced = "1".equals(InstrumentationRegistry.getArguments().getString("enhanced", "0"));
        RoadOverlayView overlay = new RoadOverlayView(context);
        overlay.setEnhanced(enhanced);
        overlay.layout(0, 0, 640, 320);

        List<String> rows = new ArrayList<>();
        List<Integer> churnOrder = new ArrayList<>(), hiddenFrames = new ArrayList<>();
        List<Float> churns = new ArrayList<>(), vps = new ArrayList<>();
        byte[] previous = null;
        int visible = 0, processed = 0, longestHidden = 0, hiddenRun = 0, transitions = 0;
        boolean lastVisible = false;
        double fractionSum = 0;
        long start = System.nanoTime();
        PrintWriter csv = new PrintWriter(new File(out, "metrics.csv"), "UTF-8");
        csv.println("frame,road_fraction,churn,road_visible,confidence,vanishing_x");
        for (int i = 0; i < frames.length; i += every) {
            Bitmap frame = BitmapFactory.decodeFile(frames[i].getPath());
            if (frame == null) continue;
            gate.set(new CountDownLatch(1));
            segmenter.submit(frame);
            assertTrue("Model timed out on " + frames[i].getName(), gate.get().await(10, TimeUnit.SECONDS));
            byte[] mask = latest.get();
            assertNotNull(mask);
            overlay.updateModel(mask, 256, 128);
            int road = 0, changed = 0;
            for (int k = 0; k < mask.length; k++) {
                if (mask[k] != 0) road++;
                if (previous != null && previous[k] != mask[k]) changed++;
            }
            float fraction = road / (float) mask.length;
            float churn = overlay.churn(); // grid churn after smoothing, comparable between modes
            boolean now = overlay.roadVisible();
            if (now) visible++;
            if (now != lastVisible && processed > 0) transitions++;
            hiddenRun = now ? 0 : hiddenRun + 1;
            longestHidden = Math.max(longestHidden, hiddenRun);
            lastVisible = now;
            if (!now) hiddenFrames.add(i);
            churnOrder.add(i);
            churns.add(churn);
            fractionSum += fraction;
            float vx = overlay.vanishingX();
            if (!Float.isNaN(vx)) vps.add(vx);
            csv.println(String.format(Locale.US, "%d,%.4f,%.4f,%d,%.3f,%.1f", i + 1, fraction, churn, now ? 1 : 0, overlay.confidence(), vx));
            previous = mask.clone();
            processed++;
            frame.recycle();
        }
        csv.close();
        double seconds = (System.nanoTime() - start) / 1e9;
        segmenter.close();

        List<Float> sorted = new ArrayList<>(churns);
        java.util.Collections.sort(sorted);
        float p95 = sorted.isEmpty() ? 0 : sorted.get(Math.min(sorted.size() - 1, (int) (sorted.size() * 0.95f)));
        float median = sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2);
        try (PrintWriter summary = new PrintWriter(new File(out, "summary.txt"), "UTF-8")) {
            summary.println(String.format(Locale.US, "clip=%s enhanced=%b frames=%d replay_fps=%.1f", clip, enhanced, processed, processed / seconds));
            summary.println(String.format(Locale.US, "road_visible=%.1f%% mean_road_fraction=%.3f", 100.0 * visible / processed, fractionSum / processed));
            summary.println(String.format(Locale.US, "churn_median=%.4f churn_p95=%.4f visible_transitions=%d longest_hidden_run=%d",
                    median, p95, transitions, longestHidden));
            java.util.Collections.sort(vps);
            if (vps.size() >= 5) {
                summary.println(String.format(Locale.US, "vanishing_x frames=%d median=%.1f p10=%.1f p90=%.1f (grid centre is 80)",
                        vps.size(), vps.get(vps.size() / 2), vps.get(vps.size() / 10), vps.get(vps.size() * 9 / 10)));
            } else {
                summary.println("vanishing_x frames=" + vps.size() + " (too few to judge)");
            }
        }

        // Save overlays for the most unstable and for hidden frames so they can be inspected or labelled.
        List<Integer> worst = new ArrayList<>(churnOrder);
        worst.sort((a, b) -> Float.compare(churns.get(churnOrder.indexOf(b)), churns.get(churnOrder.indexOf(a))));
        saveOverlays(context, frames, out, worst.subList(0, Math.min(8, worst.size())), "churn");
        saveOverlays(context, frames, out, hiddenFrames.subList(0, Math.min(8, hiddenFrames.size())), "hidden");
        List<Integer> look = new ArrayList<>();
        for (int i = 1; i <= 8; i++) look.add(frames.length * i / 9);
        saveOverlays(context, frames, out, look, "look");
    }

    private void saveOverlays(android.content.Context context, File[] frames, File out, List<Integer> indexes, String tag)
            throws Exception {
        // Re-run the model on the selected frames so the saved image shows the mask that caused the flag.
        final AtomicReference<byte[]> latest = new AtomicReference<>();
        final AtomicReference<CountDownLatch> gate = new AtomicReference<>();
        FfnetRoadSegmenter segmenter = new FfnetRoadSegmenter(context, W, H, 4, "auto", new FfnetRoadSegmenter.Listener() {
            @Override public void result(byte[] roadMask, int width, int height, long latencyMs, long prepMs, long inferMs, long postMs) {
                latest.set(roadMask);
                gate.get().countDown();
            }
            @Override public void failed(String reason) {
                gate.get().countDown();
            }
        });
        for (int index : indexes) {
            Bitmap frame = BitmapFactory.decodeFile(frames[index].getPath());
            gate.set(new CountDownLatch(1));
            segmenter.submit(frame);
            if (!gate.get().await(10, TimeUnit.SECONDS)) continue;
            byte[] mask = latest.get();
            Bitmap composite = frame.copy(Bitmap.Config.ARGB_8888, true);
            Canvas canvas = new Canvas(composite);
            if (tag.equals("look")) {
                // The real overlay as the app draws it (smoothing, lane lean, ground chevrons), with a left turn 40 m ahead.
                RoadOverlayView look = new RoadOverlayView(context);
                look.setEnhanced(true);
                look.setGuidance(true, 15f, 0f, -1, 40.0, "Turn left in 40 m", 4f, false, new float[0]);
                look.layout(0, 0, W, H);
                look.updateModel(mask, 256, 128);
                look.updateModel(mask, 256, 128);
                look.draw(canvas);
                try (FileOutputStream stream = new FileOutputStream(new File(out, tag + "_" + frames[index].getName()))) {
                    composite.compress(Bitmap.CompressFormat.JPEG, 88, stream);
                }
                frame.recycle();
                composite.recycle();
                continue;
            }
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColor(Color.argb(110, 80, 160, 255));
            float sx = W / 256f, sy = H / 128f;
            for (int y = 0; y < 128; y++) {
                for (int x = 0; x < 256; x++) {
                    if (mask[y * 256 + x] != 0) canvas.drawRect(x * sx, y * sy, (x + 1) * sx, (y + 1) * sy, paint);
                }
            }
            try (FileOutputStream stream = new FileOutputStream(new File(out, tag + "_" + frames[index].getName()))) {
                composite.compress(Bitmap.CompressFormat.JPEG, 85, stream);
            }
            frame.recycle();
            composite.recycle();
        }
        segmenter.close();
    }

    private static void assertTrue(String message, boolean condition) {
        org.junit.Assert.assertTrue(message, condition);
    }

    private static void assertTrue(boolean condition) {
        org.junit.Assert.assertTrue(condition);
    }

    private static void assertNotNull(Object value) {
        org.junit.Assert.assertNotNull(value);
    }
}
