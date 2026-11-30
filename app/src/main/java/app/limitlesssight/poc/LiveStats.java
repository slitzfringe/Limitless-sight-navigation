package app.limitlesssight.poc;

import java.util.Locale;

/** Running averages of the live pipeline stages, flushed into one diagnostics line. */
final class LiveStats {
    private long start, frames, capture, prep, infer, post, update;

    void add(long nowMs, long captureMs, long prepMs, long inferMs, long postMs, long updateMs) {
        frames++;
        capture += captureMs;
        prep += prepMs;
        infer += inferMs;
        post += postMs;
        update += updateMs;
        if (start == 0) start = nowMs;
    }

    String flush(long nowMs, boolean roadVisible, float confidence) {
        double seconds = Math.max(0.001, (nowMs - start) / 1000d);
        long n = Math.max(1, frames);
        String line = String.format(Locale.US,
                "ffnet_result fps=%.2f avg_ms capture=%d prep=%d infer=%d post=%d update=%d road_visible=%s confidence=%.2f",
                frames / seconds, capture / n, prep / n, infer / n, post / n, update / n, roadVisible, confidence);
        frames = capture = prep = infer = post = update = 0;
        start = nowMs;
        return line;
    }
}
