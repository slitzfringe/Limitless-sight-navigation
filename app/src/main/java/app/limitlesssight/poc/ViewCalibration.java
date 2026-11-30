package app.limitlesssight.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;

/** Static registration of the overlay to a see-through display: shift, roll and zoom about the view centre. */
final class ViewCalibration {
    static final float MAX_SHIFT = .5f, MAX_ROLL = 30f, MIN_ZOOM = .5f, MAX_ZOOM = 2f;
    private static final String PREFS = "calibration";
    float shiftX, shiftY, rollDeg, zoom = 1f;

    void set(float x, float y, float roll, float zoomFactor) {
        shiftX = clamp(x, -MAX_SHIFT, MAX_SHIFT);
        shiftY = clamp(y, -MAX_SHIFT, MAX_SHIFT);
        rollDeg = clamp(roll, -MAX_ROLL, MAX_ROLL);
        zoom = clamp(zoomFactor, MIN_ZOOM, MAX_ZOOM);
    }

    void reset() {
        set(0, 0, 0, 1);
    }

    boolean isIdentity() {
        return shiftX == 0 && shiftY == 0 && rollDeg == 0 && zoom == 1f;
    }

    void apply(Canvas canvas, int width, int height) {
        canvas.translate(shiftX * width, shiftY * height);
        canvas.rotate(rollDeg, width / 2f, height / 2f);
        canvas.scale(zoom, zoom, width / 2f, height / 2f);
    }

    void load(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        set(p.getFloat("x", 0), p.getFloat("y", 0), p.getFloat("roll", 0), p.getFloat("zoom", 1));
    }

    void save(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putFloat("x", shiftX).putFloat("y", shiftY).putFloat("roll", rollDeg).putFloat("zoom", zoom).apply();
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
