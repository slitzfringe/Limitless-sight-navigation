package app.limitlesssight.poc;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.util.Log;
import com.qualcomm.qti.QnnDelegate;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.GpuDelegate;
import org.tensorflow.lite.nnapi.NnApiDelegate;

final class FfnetRoadSegmenter implements AutoCloseable {
    interface Listener {
        void result(byte[] roadMask, int width, int height, long latencyMs, long prepMs, long inferMs, long postMs);
        void failed(String reason);
    }

    private static final int INPUT_W = 1024, INPUT_H = 512;
    private static final int OUTPUT_W = 256, OUTPUT_H = 128, CLASSES = 19;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final int sampleWidth, sampleHeight;
    private final int[] pixels;
    private final ByteBuffer input = ByteBuffer.allocateDirect(INPUT_W * INPUT_H * 3)
            .order(ByteOrder.nativeOrder());
    private final ByteBuffer output = ByteBuffer.allocateDirect(OUTPUT_W * OUTPUT_H * CLASSES)
            .order(ByteOrder.nativeOrder());
    private final byte[] roadMask = new byte[OUTPUT_W * OUTPUT_H];
    private final byte[] inputBytes = new byte[INPUT_W * INPUT_H * 3];
    private final byte[] outputBytes = new byte[OUTPUT_W * OUTPUT_H * CLASSES];
    private final Interpreter interpreter;
    private final Listener listener;
    private final AutoCloseable accelerator;
    private final String backend;

    FfnetRoadSegmenter(Context context, int sampleWidth, int sampleHeight, int threads, String requested,
                       Listener listener) throws IOException {
        this.sampleWidth = sampleWidth;
        this.sampleHeight = sampleHeight;
        this.listener = listener;
        pixels = new int[sampleWidth * sampleHeight];
        MappedByteBuffer model = mapAsset(context, "models/ffnet_78s_lowres/ffnet_78s_lowres.tflite");
        Interpreter loaded = null;
        AutoCloseable handle = null;
        String selectedBackend = "CPU";
        String[] candidates = "auto".equals(requested) ? new String[] {"qnn", "gpu"}
                : "cpu".equals(requested) ? new String[0] : new String[] {requested};
        for (String candidate : candidates) {
            try {
                Interpreter.Options options = new Interpreter.Options();
                options.setNumThreads(threads);
                if ("gpu".equals(candidate)) {
                    GpuDelegate gpu = new GpuDelegate(new GpuDelegate.Options()
                            .setPrecisionLossAllowed(true)
                            .setInferencePreference(GpuDelegate.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED));
                    handle = gpu;
                    options.addDelegate(gpu);
                } else if ("qnn".equals(candidate)) {
                    String libDir = context.getApplicationInfo().nativeLibraryDir;
                    Os.setenv("ADSP_LIBRARY_PATH", libDir + ";/system/lib/rfsa/adsp;/vendor/lib/rfsa/adsp;/dsp", true);
                    QnnDelegate.Options qnn = new QnnDelegate.Options();
                    qnn.setBackendType(QnnDelegate.Options.BackendType.HTP_BACKEND);
                    qnn.setSkelLibraryDir(libDir);
                    qnn.setHtpPerformanceMode(QnnDelegate.Options.HtpPerformanceMode.HTP_PERFORMANCE_BURST);
                    qnn.setHtpPrecision(QnnDelegate.Options.HtpPrecision.HTP_PRECISION_QUANTIZED);
                    QnnDelegate delegate = new QnnDelegate(qnn);
                    handle = delegate;
                    options.addDelegate(delegate);
                } else {
                    NnApiDelegate nnapi = new NnApiDelegate();
                    handle = nnapi;
                    options.addDelegate(nnapi);
                }
                loaded = new Interpreter(model, options);
                selectedBackend = "gpu".equals(candidate) ? "GPU" : "qnn".equals(candidate) ? "QNN-HTP" : "NNAPI";
                break;
            } catch (Exception | Error error) {
                Log.w("LimitlessSight", "accelerator_failed backend=" + candidate + " " + error);
                closeQuietly(handle);
                handle = null;
                loaded = null;
            }
        }
        if (loaded == null) {
            Interpreter.Options options = new Interpreter.Options();
            options.setNumThreads(threads);
            loaded = new Interpreter(model, options);
        }
        accelerator = handle;
        interpreter = loaded;
        backend = selectedBackend;
        int[] inputShape = interpreter.getInputTensor(0).shape();
        int[] outputShape = interpreter.getOutputTensor(0).shape();
        if (!shape(inputShape, 1, INPUT_H, INPUT_W, 3)
                || !shape(outputShape, 1, OUTPUT_H, OUTPUT_W, CLASSES)
                || interpreter.getInputTensor(0).dataType() != DataType.UINT8
                || interpreter.getOutputTensor(0).dataType() != DataType.UINT8) {
            interpreter.close();
            throw new IOException("Unexpected FFNet tensor shapes");
        }

    }

    String backend() {
        return backend;
    }

    boolean idle() {
        return !busy.get();
    }

    boolean submit(Bitmap bitmap) {
        if (!busy.compareAndSet(false, true)) return false;
        bitmap.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight);
        worker.execute(this::run);
        return true;
    }

    private void run() {
        try {
            long started = System.nanoTime();
            for (int y = 0; y < INPUT_H; y++) {
                int row = (y * sampleHeight / INPUT_H) * sampleWidth;
                int out = y * INPUT_W * 3;
                for (int x = 0; x < INPUT_W; x++) {
                    int color = pixels[row + x * sampleWidth / INPUT_W];
                    inputBytes[out++] = (byte) (color >> 16);
                    inputBytes[out++] = (byte) (color >> 8);
                    inputBytes[out++] = (byte) color;
                }
            }
            input.rewind();
            input.put(inputBytes);
            long prepared = System.nanoTime();
            output.rewind();
            interpreter.run(input, output);
            long inferred = System.nanoTime();
            output.rewind();
            output.get(outputBytes);
            for (int i = 0, offset = 0; i < roadMask.length; i++, offset += CLASSES) {
                int bestClass = 0;
                int best = outputBytes[offset] & 0xFF;
                for (int c = 1; c < CLASSES; c++) {
                    int value = outputBytes[offset + c] & 0xFF;
                    if (value > best) {
                        best = value;
                        bestClass = c;
                    }
                }
                roadMask[i] = (byte) (bestClass == 0 ? 1 : 0);
            }
            long finished = System.nanoTime();
            long latencyMs = (finished - started) / 1_000_000;
            long prepMs = (prepared - started) / 1_000_000;
            long inferMs = (inferred - prepared) / 1_000_000;
            long postMs = (finished - inferred) / 1_000_000;
            byte[] result = roadMask.clone();
            main.post(() -> listener.result(result, OUTPUT_W, OUTPUT_H, latencyMs, prepMs, inferMs, postMs));
        } catch (RuntimeException error) {
            main.post(() -> listener.failed(error.getClass().getSimpleName()));
        } finally {
            busy.set(false);
        }
    }

    private static MappedByteBuffer mapAsset(Context context, String path) throws IOException {
        try (AssetFileDescriptor descriptor = context.getAssets().openFd(path);
             FileInputStream stream = new FileInputStream(descriptor.getFileDescriptor());
             FileChannel channel = stream.getChannel()) {
            return channel.map(FileChannel.MapMode.READ_ONLY, descriptor.getStartOffset(), descriptor.getDeclaredLength());
        }
    }

    private static boolean shape(int[] actual, int... expected) {
        if (actual.length != expected.length) return false;
        for (int i = 0; i < actual.length; i++) {
            if (actual[i] != expected[i]) return false;
        }
        return true;
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception ignored) {
        }
    }

    @Override public void close() {
        worker.shutdownNow();
        interpreter.close();
        closeQuietly(accelerator);
    }
}
