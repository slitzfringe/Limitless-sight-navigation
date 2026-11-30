package app.limitlesssight.poc;

import java.util.Locale;

/** Bench metrics from one 4-second lens check. */
final class LensResult {
    final double fps, sharpness, brightness, roll, pitch;

    LensResult(double fps, double sharpness, double brightness, double roll, double pitch) {
        this.fps = fps;
        this.sharpness = sharpness;
        this.brightness = brightness;
        this.roll = roll;
        this.pitch = pitch;
    }

    boolean eligible() {
        return fps >= 18 && brightness >= 28 && brightness <= 235 && roll <= 5 && Math.abs(pitch) <= 35;
    }

    String metrics() {
        return String.format(Locale.US, "fps=%.1f detail=%.2f brightness=%.1f roll_deg=%.1f tilt_deg=%.1f",
                fps, sharpness, brightness, roll, pitch);
    }
}
