package app.limitlesssight.poc;

/** Accumulates one 4-second lens check (frame rate, detail, light, roll and tilt) and judges whether it is complete. */
final class LensCheck {
    static final long DURATION_MS = 4000;
    static final int SAMPLE_W = 160, SAMPLE_H = 90;
    private static final long SAMPLE_EVERY_MS = 250;

    private long started, firstFrame, lastFrame, lastSample;
    private int frames, snapshots, poseSamples;
    private double sharpness, brightness, maxRoll, pitchSum;

    boolean running() {
        return started != 0;
    }

    void begin(long nowMs) {
        started = nowMs;
        frames = snapshots = poseSamples = 0;
        lastSample = firstFrame = lastFrame = 0;
        sharpness = brightness = maxRoll = pitchSum = 0;
    }

    /** Stops without a result; returns whether a check was running. */
    boolean cancel() {
        boolean was = started != 0;
        started = 0;
        return was;
    }

    long elapsed(long nowMs) {
        return nowMs - started;
    }

    void frame(long nowMs) {
        if (started == 0) return;
        if (frames++ == 0) firstFrame = nowMs;
        lastFrame = nowMs;
    }

    boolean sampleDue(long nowMs) {
        if (started == 0 || nowMs - lastSample < SAMPLE_EVERY_MS) return false;
        lastSample = nowMs;
        return true;
    }

    /** Adds one downscaled preview frame (ARGB pixels, SAMPLE_W by SAMPLE_H). */
    void addImage(int[] pixels) {
        double light = 0, edge = 0;
        int count = 0;
        // Use the centre patch so preview letterboxing does not inflate edge measurements.
        for (int y = SAMPLE_H / 4; y < SAMPLE_H * 3 / 4; y++) {
            for (int x = SAMPLE_W / 4; x < SAMPLE_W * 3 / 4; x++) {
                int p = y * SAMPLE_W + x;
                int value = luma(pixels[p]);
                light += value;
                edge += Math.abs(value - luma(pixels[p + 1])) + Math.abs(value - luma(pixels[p + SAMPLE_W]));
                count++;
            }
        }
        brightness += light / count;
        sharpness += edge / (2 * count);
        snapshots++;
    }

    /** Adds a phone pose; readings with the phone lying flat (little gravity on x and y) are ignored. */
    void pose(float rollDeg, float pitchDeg, boolean upright) {
        if (started == 0 || !upright) return;
        poseSamples++;
        maxRoll = Math.max(maxRoll, rollDeg);
        pitchSum += pitchDeg;
    }

    boolean complete(boolean landscape) {
        return snapshots >= 4 && poseSamples >= 5 && frames >= 2 && firstFrame <= lastFrame
                && lastFrame - firstFrame >= DURATION_MS - 500 && landscape;
    }

    /** Ends the check; returns the result, or null when it was incomplete. */
    LensResult finish(boolean landscape) {
        boolean ok = complete(landscape);
        started = 0;
        if (!ok) return null;
        return new LensResult((frames - 1) * 1000d / (lastFrame - firstFrame), sharpness / snapshots,
                brightness / snapshots, maxRoll, pitchSum / poseSamples);
    }

    String counts() {
        return "frames=" + frames + " samples=" + snapshots + " pose_samples=" + poseSamples;
    }

    private static int luma(int p) {
        return (77 * ((p >> 16) & 0xFF) + 150 * ((p >> 8) & 0xFF) + 29 * (p & 0xFF)) >> 8;
    }
}
