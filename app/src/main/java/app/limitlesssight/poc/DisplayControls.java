package app.limitlesssight.poc;

import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

/** "Display" tab: black-background HUD mode and registration controls for a see-through display. */
final class DisplayControls {
    interface Host {
        void hudChanged(boolean on);
        void calibrationChanged(boolean commit);
        void autoAlignRequested();
        void resetRequested();
    }

    private static final int STEPS = 200;

    private final Context context;
    private final ViewCalibration calibration;
    private final ScrollView root;
    private final SeekBar[] bars = new SeekBar[4];
    private final TextView[] labels = new TextView[4];
    private final String[] names = {"Shift left/right", "Shift up/down", "Tilt", "Zoom"};
    private final String[] units = {"%", "%", "°", "%"};
    private final float[] min = {-ViewCalibration.MAX_SHIFT, -ViewCalibration.MAX_SHIFT, -ViewCalibration.MAX_ROLL, ViewCalibration.MIN_ZOOM};
    private final float[] max = {ViewCalibration.MAX_SHIFT, ViewCalibration.MAX_SHIFT, ViewCalibration.MAX_ROLL, ViewCalibration.MAX_ZOOM};
    private Button hudButton, alignButton;
    private boolean hud;

    DisplayControls(Context context, ViewCalibration calibration, Host host) {
        this.context = context;
        this.calibration = calibration;
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        hudButton = button(column, "HUD mode: off", () -> {
            hud = !hud;
            hudButton.setText("HUD mode: " + (hud ? "on" : "off"));
            Ui.style(hudButton, hud ? Ui.Kind.PRIMARY : Ui.Kind.SECONDARY);
            host.hudChanged(hud);
        });
        TextView hint = Ui.label(new TextView(context), 11, Ui.TEXT_SECONDARY, false);
        hint.setText("HUD hides the camera picture and tint. Face a straight road, tap Auto-align, then fine-tune with the sliders.");
        column.addView(hint);
        alignButton = button(column, "Auto-align to the road", host::autoAlignRequested);
        for (int i = 0; i < bars.length; i++) {
            labels[i] = Ui.label(new TextView(context), 12, Ui.TEXT, false);
            column.addView(labels[i]);
            bars[i] = new SeekBar(context);
            bars[i].setMax(STEPS);
            column.addView(bars[i], new LinearLayout.LayoutParams(-1, Ui.dp(context, 32)));
            bars[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    calibration.set(value(0), value(1), value(2), value(3));
                    refreshLabels();
                    host.calibrationChanged(false);
                }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {
                    host.calibrationChanged(true);
                }
            });
        }
        button(column, "Reset alignment", host::resetRequested);
        root = new ScrollView(context);
        root.addView(column);
        syncFromCalibration();
    }

    ScrollView view() {
        return root;
    }

    void setAligning(boolean on) {
        alignButton.setText(on ? "Measuring… face a straight road" : "Auto-align to the road");
    }

    /** Moves the sliders to the current calibration values. */
    void syncFromCalibration() {
        float[] current = {calibration.shiftX, calibration.shiftY, calibration.rollDeg, calibration.zoom};
        for (int i = 0; i < bars.length; i++) {
            bars[i].setProgress(Math.round((current[i] - min[i]) / (max[i] - min[i]) * STEPS));
        }
        refreshLabels();
    }

    private float value(int i) {
        return min[i] + (max[i] - min[i]) * bars[i].getProgress() / STEPS;
    }

    private void refreshLabels() {
        float[] current = {calibration.shiftX * 100, calibration.shiftY * 100, calibration.rollDeg, calibration.zoom * 100};
        for (int i = 0; i < labels.length; i++) {
            labels[i].setText(String.format(Locale.US, "%s: %.0f%s", names[i], current[i], units[i]));
        }
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(context);
        button.setText(label);
        Ui.style(button, Ui.Kind.SECONDARY);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.dp(context, 44));
        params.topMargin = Ui.dp(context, 4);
        params.bottomMargin = Ui.dp(context, 4);
        parent.addView(button, params);
        return button;
    }
}
