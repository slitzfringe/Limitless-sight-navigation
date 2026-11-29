package app.limitlesssight.poc;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Writes the current model's road mask for chosen frames as 256x128 PNGs (white = road) so labelling can start
 * from the model output instead of a blank image.
 * Run: adb shell am instrument -w -e class app.limitlesssight.poc.ExportMasksTest -e clip CLIP -e frames 1,40,80 ...
 */
@RunWith(AndroidJUnit4.class)
public class ExportMasksTest {
    @Test public void exportMasks() throws Exception {
        String clip = InstrumentationRegistry.getArguments().getString("clip");
        String list = InstrumentationRegistry.getArguments().getString("frames");
        Assume.assumeTrue(clip != null && list != null);
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File out = new File(context.getExternalFilesDir("premasks"), clip);
        Assert.assertTrue(out.mkdirs() || out.isDirectory());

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
        for (String token : list.split(",")) {
            String name = String.format(java.util.Locale.US, "frame_%04d", Integer.parseInt(token.trim()));
            Bitmap frame = BitmapFactory.decodeFile(new File(context.getExternalFilesDir("clips"), clip + "/" + name + ".jpg").getPath());
            Assert.assertNotNull(name, frame);
            gate.set(new CountDownLatch(1));
            segmenter.submit(frame);
            Assert.assertTrue(gate.get().await(10, TimeUnit.SECONDS));
            byte[] mask = latest.get();
            Bitmap png = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < 128; y++) {
                for (int x = 0; x < 256; x++) png.setPixel(x, y, mask[y * 256 + x] != 0 ? Color.WHITE : Color.BLACK);
            }
            try (FileOutputStream stream = new FileOutputStream(new File(out, name + ".png"))) {
                png.compress(Bitmap.CompressFormat.PNG, 100, stream);
            }
            frame.recycle();
            png.recycle();
        }
        segmenter.close();
    }
}
