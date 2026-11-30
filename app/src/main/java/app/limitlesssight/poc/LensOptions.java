package app.limitlesssight.poc;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/** Labels and the themed dropdown for the rear-camera selector. */
final class LensOptions {
    private LensOptions() {}

    static String label(int index, CameraPreview.Lens lens) {
        String type = lens.zoomRatio < 0.99f ? String.format(Locale.US, "%.1f× ultra-wide", lens.zoomRatio)
                : Double.isFinite(lens.fov) && lens.fov >= 90 ? "ultra-wide"
                : Double.isFinite(lens.fov) && lens.fov >= 60 ? "main"
                : "telephoto";
        return "Camera " + (index + 1) + " • " + type
                + (lens.physicalId == null ? " · logical" : " · physical")
                + (Double.isFinite(lens.fov) ? String.format(Locale.US, " · ~%.0f°", lens.fov) : "");
    }

    /** Index of the physical lens with the widest field of view, or 0 when none reports one. */
    static int widestPhysical(List<CameraPreview.Lens> lenses) {
        int best = 0;
        double widest = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < lenses.size(); i++) {
            CameraPreview.Lens lens = lenses.get(i);
            if (lens.physicalId != null && Double.isFinite(lens.fov) && lens.fov > widest) {
                widest = lens.fov;
                best = i;
            }
        }
        return best;
    }

    static ArrayAdapter<String> adapter(Context context, List<CameraPreview.Lens> lenses) {
        final int pad = Ui.dp(context, 12), padY = Ui.dp(context, 10);
        ArrayAdapter<String> options = new ArrayAdapter<String>(context, android.R.layout.simple_spinner_item) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                return themed(super.getView(position, convert, parent));
            }
            @Override public View getDropDownView(int position, View convert, ViewGroup parent) {
                return themed(super.getDropDownView(position, convert, parent));
            }
            private View themed(View row) {
                TextView label = (TextView) row;
                label.setTextColor(Ui.TEXT);
                label.setTextSize(14);
                label.setPadding(pad, padY, pad, padY);
                return row;
            }
        };
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        for (int i = 0; i < lenses.size(); i++) options.add(label(i, lenses.get(i)));
        return options;
    }
}
