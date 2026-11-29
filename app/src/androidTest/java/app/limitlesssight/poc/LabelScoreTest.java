package app.limitlesssight.poc;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Scores the live model against hand-labelled frames (road IoU, precision, recall, leakage).
 * Needs files/labeling/images/NAME.jpg and files/labeling/labels/NAME.png (512x256, white = road) on the phone.
 * Run: adb shell am instrument -w -e class app.limitlesssight.poc.LabelScoreTest app.limitlesssight.poc.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4.class)
public class LabelScoreTest {
    private static final int MW = 256, MH = 128, LW = 512, LH = 256;

    @Test public void scoreAgainstLabels() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File base = new File(context.getExternalFilesDir("labeling"), "");
        File[] labels = new File(base, "labels").listFiles((dir, name) -> name.endsWith(".png"));
        Assume.assumeTrue(labels != null && labels.length > 0);
        Arrays.sort(labels);

        final AtomicReference<byte[]> latest = new AtomicReference<>();
        final AtomicReference<CountDownLatch> gate = new AtomicReference<>();
        FfnetRoadSegmenter segmenter = new FfnetRoadSegmenter(context, 1024, 512, 4, "auto", new FfnetRoadSegmenter.Listener() {
            @Override public void result(byte[] roadMask, int width, int height, long latencyMs, long prepMs, long inferMs, long postMs) {
                latest.set(roadMask);
                gate.get().countDown();
            }
            @Override public void failed(String reason) {
                gate.get().countDown();
            }
        });
        File out = new File(context.getExternalFilesDir("scores"), "");
        Assert.assertTrue(out.mkdirs() || out.isDirectory());
        long tp = 0, fp = 0, fn = 0;
        double iouSum = 0;
        try (PrintWriter csv = new PrintWriter(new File(out, "scores.csv"), "UTF-8")) {
            csv.println("frame,iou,precision,recall,label_road_fraction");
            for (File label : labels) {
                String name = label.getName().replace(".png", "");
                Bitmap frame = BitmapFactory.decodeFile(new File(base, "images/" + name + ".jpg").getPath());
                Bitmap truth = BitmapFactory.decodeFile(label.getPath());
                Assert.assertNotNull(name, frame);
                Assert.assertNotNull(name, truth);
                gate.set(new CountDownLatch(1));
                segmenter.submit(frame);
                Assert.assertTrue(gate.get().await(10, TimeUnit.SECONDS));
                byte[] mask = latest.get();
                long ftp = 0, ffp = 0, ffn = 0, labelRoad = 0;
                for (int y = 0; y < MH; y++) {
                    for (int x = 0; x < MW; x++) {
                        boolean road = (truth.getPixel(x * LW / MW, y * LH / MH) & 0xFF) > 127;
                        boolean predicted = mask[y * MW + x] != 0;
                        if (road) labelRoad++;
                        if (road && predicted) ftp++;
                        else if (!road && predicted) ffp++;
                        else if (road) ffn++;
                    }
                }
                double union = ftp + ffp + ffn;
                double iou = union == 0 ? 1 : ftp / union;
                csv.println(String.format(Locale.US, "%s,%.3f,%.3f,%.3f,%.3f", name, iou,
                        ftp + ffp == 0 ? 1 : ftp / (double) (ftp + ffp), ftp + ffn == 0 ? 1 : ftp / (double) (ftp + ffn),
                        labelRoad / (double) (MW * MH)));
                iouSum += iou;
                tp += ftp;
                fp += ffp;
                fn += ffn;
                frame.recycle();
                truth.recycle();
            }
        }
        segmenter.close();
        try (PrintWriter summary = new PrintWriter(new File(out, "summary.txt"), "UTF-8")) {
            summary.println(String.format(Locale.US, "frames=%d mean_iou=%.3f pooled_iou=%.3f precision=%.3f recall=%.3f leakage_of_predicted=%.3f",
                    labels.length, iouSum / labels.length, tp / (double) (tp + fp + fn), tp / (double) (tp + fp), tp / (double) (tp + fn),
                    fp / (double) (tp + fp)));
        }
    }
}
