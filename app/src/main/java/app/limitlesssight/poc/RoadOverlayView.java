package app.limitlesssight.poc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;
import java.util.Arrays;

final class RoadOverlayView extends View {
    private static final int W = 160, H = 90;
    private static final int MAX_NOISE_GAP = 4, MAX_BAD_ROWS = 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path road = new Path();
    private final Path corridor = new Path();
    private final Path chevron = new Path();
    private final boolean[] candidate = new boolean[W * H];
    private final boolean[] connected = new boolean[W * H];
    private final int[] queue = new int[W * H];
    private final int[] left = new int[H];
    private final int[] right = new int[H];
    private final int[] corridorLeft = new int[H];
    private final int[] corridorRight = new int[H];
    private float confidence;
    private boolean roadVisible;
    private int confidentFrames, uncertainFrames;
    private boolean modelDriven;
    private boolean navActive, offRouteNow;
    private float relDeg = Float.NaN, headingDeg = Float.NaN, speed, turnMeters;
    private int turnKind;
    private String instruction = "";
    private float[] mini = new float[0];
    private final Path arrow = new Path();

    void setGuidance(boolean active, float relative, float heading, int turn, double meters, String text,
            float speedKmh, boolean offRoute, float[] route) {
        navActive = active;
        relDeg = relative;
        headingDeg = heading;
        turnKind = turn;
        turnMeters = (float) meters;
        instruction = text;
        speed = speedKmh;
        offRouteNow = offRoute;
        mini = route;
        invalidate();
    }

    private float bend() {
        return navActive && !Float.isNaN(relDeg) ? Math.max(-1f, Math.min(1f, relDeg / 50f)) : 0f;
    }

    private void drawHud(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float cx = getWidth() / 2f, cy = 54 * density, r = 34 * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99000000);
        canvas.drawCircle(cx, cy, r, paint);
        if (navActive) {
            float rotation = Float.isNaN(relDeg) ? 0 : relDeg;
            canvas.save();
            canvas.rotate(rotation, cx, cy);
            arrow.reset();
            arrow.moveTo(cx, cy - r * .75f);
            arrow.lineTo(cx + r * .5f, cy + r * .5f);
            arrow.lineTo(cx, cy + r * .2f);
            arrow.lineTo(cx - r * .5f, cy + r * .5f);
            arrow.close();
            paint.setColor(Float.isNaN(relDeg) ? 0xFFAAAAAA : 0xFF4CE08A);
            canvas.drawPath(arrow, paint);
            canvas.restore();
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(15 * density);
            paint.setColor(Color.WHITE);
            paint.setShadowLayer(4, 0, 0, Color.BLACK);
            String line = offRouteNow ? "Off route - rerouting" : instruction;
            canvas.drawText(line, cx, cy + r + 20 * density, paint);
            paint.clearShadowLayer();
            paint.setTextAlign(Paint.Align.LEFT);
        }
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTextSize(30 * density);
        paint.setColor(Color.WHITE);
        paint.setShadowLayer(5, 0, 0, Color.BLACK);
        canvas.drawText(String.format(java.util.Locale.US, "%.0f", speed), getWidth() - 18 * density, 40 * density, paint);
        paint.setTextSize(12 * density);
        canvas.drawText("km/h", getWidth() - 18 * density, 58 * density, paint);
        paint.clearShadowLayer();
        paint.setTextAlign(Paint.Align.LEFT);

        if (navActive && mini.length >= 4) {
            float mr = 62 * density, mx = getWidth() - mr - 14 * density, my = getHeight() - mr - 14 * density;
            float scale = mr / 60f;
            double theta = Float.isNaN(headingDeg) ? 0 : Math.toRadians(headingDeg);
            paint.setColor(0x99000000);
            canvas.drawCircle(mx, my, mr, paint);
            canvas.save();
            Path clip = new Path();
            clip.addCircle(mx, my, mr, Path.Direction.CW);
            canvas.clipPath(clip);
            Path line = new Path();
            for (int i = 0; i + 1 < mini.length; i += 2) {
                // Heading-up: rotate east/north by the camera heading so ahead is up.
                double e = mini[i], n = mini[i + 1];
                float x = (float) (e * Math.cos(theta) - n * Math.sin(theta));
                float y = (float) (e * Math.sin(theta) + n * Math.cos(theta));
                float px = mx + x * scale, py = my - y * scale;
                if (i == 0) line.moveTo(px, py); else line.lineTo(px, py);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4 * density);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xFF4CE08A);
            canvas.drawPath(line, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
            arrow.reset();
            arrow.moveTo(mx, my - 9 * density);
            arrow.lineTo(mx + 6 * density, my + 7 * density);
            arrow.lineTo(mx, my + 3 * density);
            arrow.lineTo(mx - 6 * density, my + 7 * density);
            arrow.close();
            paint.setColor(Color.WHITE);
            canvas.drawPath(arrow, paint);
        }
    }

    RoadOverlayView(Context context) {
        super(context);
        setContentDescription("Experimental live road-region overlay with a conservative simulated ego-road corridor.");
    }

    float confidence() {
        return confidence;
    }

    boolean roadVisible() {
        return roadVisible;
    }

    void clear() {
        confidence = 0;
        roadVisible = false;
        confidentFrames = uncertainFrames = 0;
        invalidate();
    }

    void updateModel(byte[] mask, int maskWidth, int maskHeight) {
        modelDriven = true;
        Arrays.fill(candidate, false);
        Arrays.fill(connected, false);
        Arrays.fill(left, W);
        Arrays.fill(right, -1);
        for (int y = H / 3; y < H; y++) {
            int sourceY = y * maskHeight / H;
            for (int x = 0; x < W; x++) {
                int sourceX = x * maskWidth / W;
                candidate[y * W + x] = mask[sourceY * maskWidth + sourceX] != 0;
            }
        }
        connectAndMeasure();
    }

    void update(int[] pixels) {
        modelDriven = false;
        int seedR = 0, seedG = 0, seedB = 0, seedCount = 0;
        for (int y = H * 3 / 4; y < H - 2; y++) {
            for (int x = W * 2 / 5; x < W * 3 / 5; x++) {
                int color = pixels[y * W + x];
                int light = luma(color);
                if (light < 18 || light > 245) continue;
                seedR += Color.red(color);
                seedG += Color.green(color);
                seedB += Color.blue(color);
                seedCount++;
            }
        }
        if (seedCount < 12) {
            clear();
            return;
        }
        seedR /= seedCount;
        seedG /= seedCount;
        seedB /= seedCount;
        int seedLight = (77 * seedR + 150 * seedG + 29 * seedB) >> 8;

        Arrays.fill(candidate, false);
        Arrays.fill(connected, false);
        Arrays.fill(left, W);
        Arrays.fill(right, -1);
        for (int y = H / 3; y < H; y++) {
            int tolerance = 72 + (H - y) / 2;
            for (int x = 0; x < W; x++) {
                int color = pixels[y * W + x];
                int light = luma(color);
                if (light < 16 || light > 246) continue;
                int distance = Math.abs(Color.red(color) - seedR)
                        + Math.abs(Color.green(color) - seedG)
                        + Math.abs(Color.blue(color) - seedB);
                candidate[y * W + x] = distance <= tolerance && Math.abs(light - seedLight) <= 54;
            }
        }

        connectAndMeasure();
    }

    private void connectAndMeasure() {
        int head = 0, tail = 0;
        for (int y = H - 8; y < H; y++) {
            for (int x = W / 3; x < W * 2 / 3; x++) {
                int index = y * W + x;
                if (candidate[index] && !connected[index]) {
                    connected[index] = true;
                    queue[tail++] = index;
                }
            }
        }
        while (head < tail) {
            int index = queue[head++];
            int x = index % W, y = index / W;
            if (x > 0) tail = add(index - 1, tail);
            if (x + 1 < W) tail = add(index + 1, tail);
            if (y > H / 3) tail = add(index - W, tail);
            if (y + 1 < H) tail = add(index + W, tail);
        }

        int area = 0, rows = 0;
        for (int y = H / 3; y < H; y++) {
            for (int x = 0; x < W; x++) {
                if (!connected[y * W + x]) continue;
                left[y] = Math.min(left[y], x);
                right[y] = Math.max(right[y], x);
                area++;
            }
            if (right[y] - left[y] >= 5) rows++;
        }
        road.rewind();
        corridor.rewind();
        boolean continuous = true, started = false;
        int badRows = 0;
        for (int y = H - 1; y >= H / 3; y--) {
            int runs = 0, lastEnd = -100;
            for (int x = left[y]; x <= right[y];) {
                if (!connected[y * W + x]) {
                    x++;
                    continue;
                }
                int start = x++;
                while (x <= right[y] && connected[y * W + x]) x++;
                road.addRect(start, y, x, y + 1, Path.Direction.CW);
                // Gaps of a few cells are mask noise, not a median or fork.
                if (start - lastEnd > MAX_NOISE_GAP) runs++;
                lastEnd = x;
            }
            corridorLeft[y] = W;
            corridorRight[y] = -1;
            if (!started) {
                // Objects at the bottom edge (bonnet, mount) can hide the nearest road rows.
                if (runs == 0) continue;
                started = true;
            }
            if (!continuous) continue;
            if (runs != 1) {
                // Without route intent, do not choose a branch or resume beyond a sustained split.
                if (++badRows > MAX_BAD_ROWS) continuous = false;
                continue;
            }
            badRows = 0;
            float detectedCenter = (left[y] + right[y]) * .5f;
            float center = Math.max(left[y], Math.min(right[y],
                    detectedCenter * .75f + (W - 1) * .5f * .25f));
            int halfWidth = Math.max(3, Math.round((right[y] - left[y] + 1) * .28f));
            corridorLeft[y] = Math.max(left[y], Math.round(center) - halfWidth);
            corridorRight[y] = Math.min(right[y], Math.round(center) + halfWidth);
            corridor.addRect(corridorLeft[y], y, corridorRight[y] + 1, y + 1, Path.Direction.CW);
        }
        // Keep guidance strictly inside detected road cells, including tolerated noise gaps.
        if (!corridor.isEmpty()) corridor.op(road, Path.Op.INTERSECT);
        float areaRatio = area / (float) (W * H * 2 / 3);
        float rowRatio = rows / (float) (H * 2 / 3);
        confidence = Math.min(1f, areaRatio * 2.4f) * Math.min(1f, rowRatio * 1.35f);
        boolean reachesBottom = right[H - 5] >= left[H - 5];
        if (confidence >= .28f && reachesBottom) {
            confidentFrames++;
            uncertainFrames = 0;
            if (confidentFrames >= 2) roadVisible = true;
        } else if (confidence < .16f || !reachesBottom) {
            uncertainFrames++;
            confidentFrames = 0;
            if (uncertainFrames >= 3) roadVisible = false;
        }
        invalidate();
    }

    private int add(int index, int tail) {
        if (!candidate[index] || connected[index]) return tail;
        connected[index] = true;
        queue[tail] = index;
        return tail + 1;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
        paint.setColor(0xFFFFCF78);
        canvas.drawText(modelDriven ? "LIVE FFNET ROAD ML · EGO CORRIDOR CANDIDATE"
                : "LIVE VISION POC · EGO CORRIDOR CANDIDATE", 18, 28, paint);
        drawHud(canvas);
        if (!roadVisible) {
            paint.setColor(Color.WHITE);
            canvas.drawText("Road region uncertain — overlay hidden", 18, 56, paint);
            return;
        }

        float sx = getWidth() / (float) W, sy = getHeight() / (float) H;
        canvas.save();
        canvas.scale(sx, sy);
        paint.setAntiAlias(false);
        paint.setColor(0x356DF4EC);
        canvas.drawPath(road, paint);
        paint.setColor(0x4058A6FF);
        canvas.drawPath(corridor, paint);
        paint.setAntiAlias(true);
        canvas.clipPath(corridor);
        canvas.scale(1f / sx, 1f / sy);

        float phase = ((SystemClock.elapsedRealtime() % 1200) / 1200f);
        float bend = bend();
        for (int i = 0; i < 5; i++) {
            int y = Math.min(H - 6, Math.max(H / 3, H - 13 - Math.round((i + phase) * 10)));
            if (corridorRight[y] < corridorLeft[y]) continue;
            float far = (H - 13 - y) / 50f;
            float width = corridorRight[y] - corridorLeft[y];
            // Further chevrons shift more toward the route direction, forming a curve; they stay inside the corridor.
            float x = (corridorLeft[y] + corridorRight[y]) * .5f * sx + bend * width * .38f * Math.min(1f, far * 1.6f) * sx;
            x = Math.max(corridorLeft[y] * sx, Math.min((corridorRight[y] + 1) * sx, x));
            float radius = Math.max(7, width * sx * .16f);
            canvas.save();
            canvas.rotate(bend * 50f * (.4f + Math.min(.6f, far)), x, y * sy);
            drawChevron(canvas, x, y * sy, radius);
            canvas.restore();
        }
        canvas.restore();
        if (!corridor.isEmpty()) postInvalidateDelayed(33);
    }

    private void drawChevron(Canvas canvas, float x, float y, float radius) {
        chevron.reset();
        chevron.moveTo(x - radius, y + radius * .45f);
        chevron.lineTo(x, y - radius);
        chevron.lineTo(x + radius, y + radius * .45f);
        chevron.lineTo(x + radius, y + radius * .8f);
        chevron.lineTo(x, y - radius * .2f);
        chevron.lineTo(x - radius, y + radius * .8f);
        chevron.close();
        paint.setColor(navActive ? 0xD94CE08A : 0xD96DF4EC);
        canvas.drawPath(chevron, paint);
    }

    private static int luma(int color) {
        return (77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color)) >> 8;
    }
}
