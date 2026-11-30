package app.limitlesssight.poc;

import android.app.Activity;
import android.view.TextureView;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Connects the HUD tab to the overlay: HUD mode, manual calibration and automatic alignment. */
final class HudController implements DisplayControls.Host {
    private final Activity activity;
    private final ViewCalibration calibration;
    private final RoadOverlayView overlay;
    private final TextureView texture;
    private final TextView status;
    private final Diagnostics diagnostics;
    private final BooleanSupplier liveVision;
    private DisplayControls controls;

    HudController(Activity activity, ViewCalibration calibration, RoadOverlayView overlay, TextureView texture,
            TextView status, Diagnostics diagnostics, BooleanSupplier liveVision) {
        this.activity = activity;
        this.calibration = calibration;
        this.overlay = overlay;
        this.texture = texture;
        this.status = status;
        this.diagnostics = diagnostics;
        this.liveVision = liveVision;
        calibration.load(activity);
        overlay.setCalibration(calibration);
    }

    void attach(DisplayControls value) {
        controls = value;
    }

    @Override public void hudChanged(boolean on) {
        overlay.setHud(on);
        texture.setAlpha(on ? 0f : 1f);
        status.setText(on ? "HUD mode: camera picture hidden, only guidance is drawn."
                : "HUD mode off: camera picture shown.");
    }

    @Override public void calibrationChanged(boolean commit) {
        overlay.invalidate();
        if (commit) calibration.save(activity);
    }

    @Override public void autoAlignRequested() {
        if (!liveVision.getAsBoolean()) {
            status.setText("Start live road detection first, then face a straight road.");
            return;
        }
        controls.setAligning(true);
        status.setText("Measuring the road's vanishing point. Hold still, facing straight down the road.");
        overlay.startAutoAlign((ok, shift) -> activity.runOnUiThread(() -> {
            controls.setAligning(false);
            if (!ok) {
                status.setText("Could not find a straight road to align on. Try again on a straighter, clearer road.");
                return;
            }
            calibration.set(shift, calibration.shiftY, calibration.rollDeg, calibration.zoom);
            calibration.save(activity);
            controls.syncFromCalibration();
            overlay.invalidate();
            status.setText(String.format(Locale.US, "Aligned: shifted %.0f%% sideways.", shift * 100));
            diagnostics.event(String.format(Locale.US, "auto_align shift=%.3f", shift));
        }));
    }

    @Override public void resetRequested() {
        overlay.cancelAutoAlign();
        controls.setAligning(false);
        calibration.reset();
        calibration.save(activity);
        controls.syncFromCalibration();
        overlay.invalidate();
    }
}
