package app.limitlesssight.poc;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.TextView;

/**
 * Design tokens and small view factories adapted from the Astryx "neutral" dark theme
 * (palette stops, radius scale, accent/muted roles). Plain drawables only, no extra dependencies.
 */
final class Ui {
    // Neutral dark ramp.
    static final int BODY = 0xFF111111, CARD = 0xFF1B1B1B, SURFACE = 0xFF262626, RAISED = 0xFF303030,
            BORDER = 0xFF303030, BORDER_STRONG = 0xFF525252;
    static final int TEXT = 0xFFFFFFFF, TEXT_SECONDARY = 0xFF9E9E9E, TEXT_DISABLED = 0xFF525252;
    static final int ACCENT = 0xFFF1F1F1, ON_ACCENT = 0xFF111111, ACCENT_MUTED = 0xFF474747;
    // Status roles (strong fill, pale-on-dark text, muted surface).
    static final int INFO = 0xFF6D9CFE, SUCCESS = 0xFF64AF4C, WARNING = 0xFFFFCE2F, ERROR = 0xFFFF705D;
    static final int WARNING_MUTED = 0xFF453A1C, WARNING_TEXT = 0xFFE3C36C;
    static final int ERROR_MUTED = 0xFF5B2B28, ERROR_TEXT = 0xFFFFAEA7;
    static final int SUCCESS_MUTED = 0xFF2B422B, SUCCESS_TEXT = 0xFFAAD4A9;
    // Radius scale in dp.
    static final int R_INNER = 6, R_ELEMENT = 10, R_CONTAINER = 12;

    enum Kind { PRIMARY, SECONDARY, DANGER }

    private Ui() {}

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable fill(Context context, int color, float radiusDp, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radiusDp));
        if (strokeColor != 0) shape.setStroke(Math.max(1, dp(context, 1)), strokeColor);
        return shape;
    }

    static GradientDrawable pill(Context context, int color, int strokeColor) {
        return fill(context, color, 999, strokeColor);
    }

    private static RippleDrawable ripple(int rippleColor, android.graphics.drawable.Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    /** Frosted-glass surface: light top-to-bottom sheen, translucent body and a hairline highlight border. */
    static GradientDrawable glass(Context context, float radiusDp, int topAlpha, int bottomAlpha, int tint) {
        int rgb = tint & 0x00FFFFFF;
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(topAlpha << 24) | rgb, (bottomAlpha << 24) | rgb});
        shape.setCornerRadius(dp(context, radiusDp));
        shape.setStroke(Math.max(1, dp(context, 1)), 0x40FFFFFF);
        return shape;
    }

    static GradientDrawable glass(Context context, float radiusDp) {
        return glass(context, radiusDp, 0x30, 0x12, 0xFFFFFF);
    }

    /** Deep blue-grey backdrop so the glass panels have something to catch. */
    static GradientDrawable backdrop() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF0B1220, 0xFF18233B, 0xFF0B1220});
    }

    static void clipRounded(View view, float radiusDp) {
        final float radius = dp(view.getContext(), radiusDp);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        view.setClipToOutline(true);
    }

    /** Astryx Button roles: primary = accent fill, secondary = raised surface, danger = pale error. */
    static void style(Button button, Kind kind) {
        Context context = button.getContext();
        int text;
        android.graphics.drawable.Drawable normal, disabled = glass(context, R_ELEMENT, 0x14, 0x08, 0xFFFFFF);
        switch (kind) {
            case PRIMARY:
                normal = glass(context, R_ELEMENT, 0xF2, 0xD0, 0xFFFFFF);
                text = ON_ACCENT;
                break;
            case DANGER:
                normal = glass(context, R_ELEMENT, 0x70, 0x48, 0xFF705D);
                text = ERROR_TEXT;
                break;
            default:
                normal = glass(context, R_ELEMENT, 0x30, 0x14, 0xFFFFFF);
                text = TEXT;
                break;
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        states.addState(new int[]{}, normal);
        button.setBackground(ripple(0x33FFFFFF, states));
        button.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{TEXT_DISABLED, text}));
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setMinHeight(0);
        button.setMinimumHeight(dp(context, 44));
        button.setPadding(dp(context, 16), 0, dp(context, 16), 0);
    }

    /** Segmented tab inside the floating capsule bar; selected uses the muted accent fill. */
    static void styleTab(Button tab, boolean selected) {
        Context context = tab.getContext();
        tab.setBackground(ripple(0x22FFFFFF, selected ? glass(context, 999, 0x55, 0x30, 0xFFFFFF) : pill(context, Color.TRANSPARENT, 0)));
        tab.setTextColor(selected ? TEXT : TEXT_SECONDARY);
        tab.setAllCaps(false);
        tab.setTextSize(13);
        tab.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
        tab.setStateListAnimator(null);
        tab.setElevation(0);
        tab.setMinHeight(0);
        tab.setMinimumHeight(0);
        tab.setPadding(0, 0, 0, 0);
    }

    /** Capsule background for the floating tab bar (translucent popover surface with a hairline border). */
    static GradientDrawable capsule(Context context) {
        return glass(context, 999, 0x2C, 0x12, 0xFFFFFF);
    }

    static void styleInput(android.widget.EditText input) {
        Context context = input.getContext();
        input.setBackground(glass(context, R_ELEMENT, 0x22, 0x0E, 0xFFFFFF));
        input.setTextColor(TEXT);
        input.setHintTextColor(TEXT_SECONDARY);
        input.setTextSize(14);
        input.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
    }

    static void styleSpinner(android.widget.Spinner spinner) {
        Context context = spinner.getContext();
        spinner.setBackground(glass(context, R_ELEMENT, 0x22, 0x0E, 0xFFFFFF));
        spinner.setPopupBackgroundDrawable(fill(context, 0xFF1E2A44, R_ELEMENT, 0x40FFFFFF));
        spinner.setPadding(dp(context, 8), 0, dp(context, 8), 0);
    }

    static TextView label(TextView text, int size, int color, boolean medium) {
        text.setTextSize(size);
        text.setTextColor(color);
        text.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return text;
    }

    /** Small status chip like Astryx Badge: pale surface with a status dot. */
    static void styleChip(TextView chip, int surface, int dot, int textColor) {
        Context context = chip.getContext();
        chip.setBackground(glass(context, 999, Math.min(0xA0, (surface >>> 24) == 0xFF ? 0x70 : surface >>> 24),
                0x38, surface));
        chip.setTextColor(textColor);
        chip.setTextSize(11);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(dot);
        int size = dp(context, 7);
        dotShape.setSize(size, size);
        chip.setCompoundDrawablesRelativeWithIntrinsicBounds(dotShape, null, null, null);
        chip.setCompoundDrawablePadding(dp(context, 6));
    }
}
