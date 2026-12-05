package app.limitlesssight.poc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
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
    private float[] mini = new float[0], nearby = new float[0];
    private final Path arrow = new Path();
    // Enhanced mode: temporal smoothing, left-lane lean with route intent and ground-plane chevrons.
    private static final float VFOV_DEG = 75f, CAMERA_HEIGHT_M = 1.4f;
    private boolean enhanced, hasHistory;
    private float pitchDeg, churn;
    private final float[] score = new float[W * H];
    private final boolean[] previousOn = new boolean[W * H];
    private final float[] smoothCenter = new float[H];
    private final boolean[] smoothValid = new boolean[H];
    // Branch choice at forks and see-through (HUD) display registration.
    private static final int MAX_RUNS = 8, ALIGN_SAMPLES = 20, ALIGN_MAX_UPDATES = 150;
    private final int[] runLo = new int[MAX_RUNS], runHi = new int[MAX_RUNS];
    private final boolean[] rowSingle = new boolean[H];
    private boolean hud, aligning;
    private ViewCalibration calibration = new ViewCalibration();
    private final float[] alignX = new float[ALIGN_SAMPLES];
    private int alignCount, alignUpdates;
    private AlignListener alignListener;

    interface AlignListener {
        void done(boolean ok, float shiftX);
    }

    /** Black-background mode for see-through displays: no road tint, no model chip, calibrated placement. */
    void setHud(boolean on) {
        hud = on;
        invalidate();
    }

    void setCalibration(ViewCalibration value) {
        calibration = value;
        invalidate();
    }

    /** Measures where the road's vanishing point sits and reports the sideways shift that centres it. */
    void startAutoAlign(AlignListener listener) {
        alignListener = listener;
        alignCount = alignUpdates = 0;
        aligning = true;
    }

    void cancelAutoAlign() {
        aligning = false;
    }

    /** Grid column of the road's vanishing point from the last model update, or NaN when the road edges do not converge. */
    float vanishingX() {
        float[] vp = ForkMath.vanishingPoint(left, right, rowSingle, H * 9 / 20, H - 8);
        return vp == null ? Float.NaN : vp[0];
    }

    private void collectAlignSample() {
        if (++alignUpdates > ALIGN_MAX_UPDATES) {
            aligning = false;
            alignListener.done(false, 0f);
            return;
        }
        if (!roadVisible) return;
        float[] vp = ForkMath.vanishingPoint(left, right, rowSingle, H * 9 / 20, H - 8);
        if (vp == null) return;
        alignX[alignCount++] = vp[0];
        if (alignCount < ALIGN_SAMPLES) return;
        aligning = false;
        alignListener.done(true, (W / 2f - ForkMath.median(alignX, alignCount)) / W);
    }
    /** Turns on frame smoothing, left-lane lean with route intent and perspective chevrons. */
    void setEnhanced(boolean on) {
        enhanced = on;
        hasHistory = false;
        Arrays.fill(smoothValid, false);
    }

    /** Camera pitch in degrees, positive when the camera looks above the horizon. */
    void setPitch(float degrees) {
        if (!Float.isNaN(degrees)) pitchDeg += .15f * (Math.max(-40f, Math.min(40f, degrees)) - pitchDeg);
    }

    /** Corridor extent on a grid row as {left, right}, or null when the row has none (used by tests). */
    int[] corridorSpan(int row) {
        return corridorRight[row] < corridorLeft[row] ? null : new int[]{corridorLeft[row], corridorRight[row]};
    }

    /** Share of the road grid cells (lower two thirds) that changed on the last model update. */
    float churn() {
        return churn;
    }

    private void settle() {
        int changed = 0, total = 0;
        for (int y = H / 3; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                boolean raw = candidate[i], on = raw;
                if (enhanced) {
                    float s = hasHistory ? .5f * score[i] + .5f * (raw ? 1f : 0f) : (raw ? 1f : 0f);
                    score[i] = s;
                    on = hasHistory ? (previousOn[i] ? s >= .35f : s >= .65f) : raw;
                }
                if (hasHistory && on != previousOn[i]) changed++;
                total++;
                previousOn[i] = on;
                candidate[i] = on;
            }
        }
        churn = hasHistory ? changed / (float) total : 0f;
        hasHistory = true;
    }

    /** Where the corridor sits across the road, as a share of road width from the left edge (left-hand traffic). */
    private float laneFraction() {
        float base = .40f;
        if (!navActive) return base;
        if (turnKind == -1 && turnMeters < 80f) {
            float t = Math.max(0f, Math.min(1f, (80f - turnMeters) / 60f));
            return base + (.28f - base) * t;
        }
        if ((turnKind == 1 || turnKind == 2) && turnMeters < 60f) {
            float t = Math.max(0f, Math.min(1f, (60f - turnMeters) / 40f));
            return base + (.5f - base) * t;
        }
        return base;
    }

    private float rowAtDistance(float meters) {
        float yHorizon = H * (.5f + pitchDeg / VFOV_DEG);
        return yHorizon + (float) Math.toDegrees(Math.atan2(CAMERA_HEIGHT_M, meters)) / VFOV_DEG * H;
    }

    private void drawGroundChevrons(Canvas canvas, float sx, float sy, float phase, float bend) {
        for (int k = 0; k < 9; k++) {
            float d = 2f + (k + phase) * 3f;
            if (d > 28f) break;
            float yNear = rowAtDistance(d), yFar = rowAtDistance(d + 1.8f), yNearEdge = rowAtDistance(d - .9f);
            int rowNear = Math.max(H / 3, Math.min(H - 1, Math.round(yNear)));
            int rowFar = Math.max(H / 3, Math.min(H - 1, Math.round(yFar)));
            if (rowNear <= rowFar || corridorRight[rowNear] < corridorLeft[rowNear] || corridorRight[rowFar] < corridorLeft[rowFar]) continue;
            float shift = bend * Math.min(1f, d / 25f) * .38f;
            float widthNear = (corridorRight[rowNear] - corridorLeft[rowNear] + 1) * .55f;
            float widthFar = (corridorRight[rowFar] - corridorLeft[rowFar] + 1) * .55f;
            float cNear = (corridorLeft[rowNear] + corridorRight[rowNear] + 1) * .5f + shift * (corridorRight[rowNear] - corridorLeft[rowNear]);
            float cFar = (corridorLeft[rowFar] + corridorRight[rowFar] + 1) * .5f + shift * (corridorRight[rowFar] - corridorLeft[rowFar]);
            chevron.reset();
            chevron.moveTo((cNear - widthNear / 2) * sx, yNear * sy);
            chevron.lineTo(cFar * sx, yFar * sy);
            chevron.lineTo((cNear + widthNear / 2) * sx, yNear * sy);
            chevron.lineTo((cNear + widthNear / 2) * sx, yNearEdge * sy);
            chevron.lineTo(cFar * sx, (yFar + (yNearEdge - yNear)) * sy);
            chevron.lineTo((cNear - widthNear / 2) * sx, yNearEdge * sy);
            chevron.close();
            int alpha = Math.round(224 * (1f - .6f * d / 28f));
            paint.setColor((navActive ? 0x0064AF4C : 0x00F1F1F1) | (alpha << 24));
            canvas.drawPath(chevron, paint);
        }
    }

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

    /** Other roads for the minimap as east/north metre pairs; a NaN pair ends a polyline. */
    void setNearbyRoads(float[] points) {
        nearby = points;
    }

    /** Distance in metres ahead of the camera at which a grid row meets flat ground; large near the horizon. */
    private float distanceAtRow(int row) {
        float yHorizon = H * (.5f + pitchDeg / VFOV_DEG);
        float angle = (row + .5f - yHorizon) / H * VFOV_DEG;
        return angle < .5f ? 999f : Math.min(999f, CAMERA_HEIGHT_M / (float) Math.tan(Math.toRadians(angle)));
    }

    /**
     * Where the corridor sits in a row. Approaching a left or right turn, rows beyond the turn point slide to that
     * side of the road, so at a T junction or crossroad only the road being turned into receives guidance.
     */
    private float laneFractionAt(int row) {
        float base = laneFraction();
        if (!navActive || (turnKind != -1 && turnKind != 1) || turnMeters > TURN_PREVIEW_M) return base;
        float t = Math.max(0f, Math.min(1f, (distanceAtRow(row) - (turnMeters - 2f)) / 8f));
        float target = turnKind == 1 ? .84f : .16f;
        return base + (target - base) * t;
    }

    private static final float TURN_PREVIEW_M = 45f, TURN_GUIDE_BEYOND_M = 12f;

    private final RectF box = new RectF();

    /** Astryx-style capsule chip; returns its width. Align: 0 left of x, 1 centered on x, 2 right of x. */
    private float chip(Canvas canvas, String text, float x, float y, int align, int bg, int fg, int dot, float size) {
        float d = getResources().getDisplayMetrics().density;
        paint.setTextSize(size * d);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float padX = 10 * d, height = size * d + 12 * d, dotSpace = dot != 0 ? 14 * d : 0;
        float width = paint.measureText(text) + padX * 2 + dotSpace;
        float left = align == 0 ? x : align == 1 ? x - width / 2 : x - width;
        box.set(left, y, left + width, y + height);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(bg);
        canvas.drawRoundRect(box, height / 2, height / 2, paint);
        if (dot != 0) {
            paint.setColor(dot);
            canvas.drawCircle(left + padX + 3.5f * d, y + height / 2, 3.5f * d, paint);
        }
        paint.setColor(fg);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(text, left + padX + dotSpace, y + height / 2 + size * d * .35f, paint);
        return width;
    }

    private void drawHud(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float margin = 10 * d;
        paint.setShadowLayer(0, 0, 0, 0);
        if (!hud) chip(canvas, modelDriven ? "FFNet \u00b7 NPU" : "Vision POC", margin, margin, 0, 0xC0111111, 0xFFE2E2E2, 0xFF6D9CFE, 11);
        chip(canvas, String.format(java.util.Locale.US, "%.0f km/h", speed), getWidth() - margin, margin, 2,
                0xC0111111, 0xFFFFFFFF, 0, 13);

        if (navActive) {
            float cx = getWidth() / 2f, top = margin + 30 * d;
            String line = offRouteNow ? "Off route \u00b7 rerouting" : instruction;
            paint.setTextSize(13 * d);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            float width = paint.measureText(line) + 50 * d + 14 * d, height = 38 * d;
            box.set(cx - width / 2, top, cx + width / 2, top + height);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xD01B1B1B);
            canvas.drawRoundRect(box, height / 2, height / 2, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, d));
            paint.setColor(0xFF303030);
            canvas.drawRoundRect(box, height / 2, height / 2, paint);
            paint.setStyle(Paint.Style.FILL);
            float ax = box.left + 24 * d, ay = box.centerY(), r = 15 * d;
            paint.setColor(0xFF474747);
            canvas.drawCircle(ax, ay, r + 3 * d, paint);
            canvas.save();
            canvas.rotate(Float.isNaN(relDeg) ? 0 : relDeg, ax, ay);
            arrow.reset();
            arrow.moveTo(ax, ay - r);
            arrow.lineTo(ax + r * .68f, ay + r * .7f);
            arrow.lineTo(ax, ay + r * .28f);
            arrow.lineTo(ax - r * .68f, ay + r * .7f);
            arrow.close();
            paint.setColor(Float.isNaN(relDeg) ? 0xFF9E9E9E : 0xFF64AF4C);
            canvas.drawPath(arrow, paint);
            canvas.restore();
            paint.setColor(offRouteNow ? 0xFFFFAEA7 : 0xFFFFFFFF);
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(line, ax + r + 14 * d, ay + 5 * d, paint);
        }

        if (!roadVisible) {
            chip(canvas, "Road uncertain \u00b7 overlay hidden", margin, getHeight() - margin - 28 * d, 0,
                    0xE0453A1C, 0xFFE3C36C, 0xFFFFCE2F, 11);
        }

        if (navActive && mini.length >= 4) {
            float mr = 48 * d, mx = getWidth() - mr - margin, my = getHeight() - mr - margin;
            float scale = mr / 60f;
            double theta = Float.isNaN(headingDeg) ? 0 : Math.toRadians(headingDeg);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xD01B1B1B);
            canvas.drawCircle(mx, my, mr, paint);
            canvas.save();
            Path clip = new Path();
            clip.addCircle(mx, my, mr, Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 1.6f * d));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0x66B8C4D6);
            Path others = new Path();
            boolean pen = false;
            for (int i = 0; i + 1 < nearby.length; i += 2) {
                if (Float.isNaN(nearby[i])) {
                    pen = false;
                    continue;
                }
                double e = nearby[i], n = nearby[i + 1];
                float x = (float) (e * Math.cos(theta) - n * Math.sin(theta));
                float y = (float) (e * Math.sin(theta) + n * Math.cos(theta));
                if (pen) others.lineTo(mx + x * scale, my - y * scale);
                else others.moveTo(mx + x * scale, my - y * scale);
                pen = true;
            }
            canvas.drawPath(others, paint);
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
            paint.setStrokeWidth(4 * d);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF64AF4C);
            canvas.drawPath(line, paint);
            canvas.restore();
            paint.setStrokeWidth(Math.max(1, d));
            paint.setColor(0xFF525252);
            canvas.drawCircle(mx, my, mr, paint);
            paint.setStyle(Paint.Style.FILL);
            arrow.reset();
            arrow.moveTo(mx, my - 9 * d);
            arrow.lineTo(mx + 6 * d, my + 7 * d);
            arrow.lineTo(mx, my + 3 * d);
            arrow.lineTo(mx - 6 * d, my + 7 * d);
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
        hasHistory = false;
        Arrays.fill(smoothValid, false);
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
        settle();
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
        int badRows = 0, nearRows = 0, nearHalf = 0;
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
                if (start - lastEnd > MAX_NOISE_GAP) {
                    runs++;
                    if (runs <= MAX_RUNS) runLo[runs - 1] = start;
                }
                if (runs >= 1 && runs <= MAX_RUNS) runHi[runs - 1] = x - 1;
                lastEnd = x;
            }
            rowSingle[y] = runs == 1;
            corridorLeft[y] = W;
            corridorRight[y] = -1;
            if (!started) {
                // Objects at the bottom edge (bonnet, mount) can hide the nearest road rows.
                if (runs == 0) continue;
                started = true;
            }
            if (!continuous) continue;
            if (enhanced && navActive && (turnKind == -1 || turnKind == 1) && turnMeters <= TURN_PREVIEW_M
                    && distanceAtRow(y) > turnMeters + TURN_GUIDE_BEYOND_M) {
                // Guidance ends shortly after the turn point; the straight road beyond a junction gets none.
                continuous = false;
                continue;
            }
            int lo = left[y], hi = right[y];
            boolean fork = false;
            if (runs > 1 && enhanced && navActive && !Float.isNaN(relDeg)) {
                // At a fork follow the branch the route points at, instead of stopping the corridor.
                int pick = ForkMath.chooseRun(runLo, runHi, Math.min(runs, MAX_RUNS), ForkMath.targetColumn(relDeg, W));
                if (pick >= 0) {
                    lo = runLo[pick];
                    hi = runHi[pick];
                    fork = true;
                }
            }
            if (runs != 1 && !fork) {
                // Without route intent, do not choose a branch or resume beyond a sustained split.
                if (++badRows > MAX_BAD_ROWS) continuous = false;
                continue;
            }
            badRows = 0;
            float center;
            if (enhanced) {
                center = lo + laneFractionAt(y) * (hi - lo);
                if (smoothValid[y]) center = smoothCenter[y] + .35f * (center - smoothCenter[y]);
                smoothCenter[y] = center;
                smoothValid[y] = true;
                center = Math.max(lo, Math.min(hi, center));
            } else {
                float detectedCenter = (lo + hi) * .5f;
                center = Math.max(lo, Math.min(hi, detectedCenter * .75f + (W - 1) * .5f * .25f));
            }
            int halfWidth = Math.max(3, Math.round((hi - lo + 1) * .28f));
            if (enhanced) {
                // Far rows never get wider than the nearest rows: a junction opening must not widen the guidance.
                if (nearRows < 6) {
                    nearHalf = Math.max(nearHalf, halfWidth);
                    nearRows++;
                } else {
                    halfWidth = Math.min(halfWidth, nearHalf);
                }
            }
            corridorLeft[y] = Math.max(lo, Math.round(center) - halfWidth);
            corridorRight[y] = Math.min(hi, Math.round(center) + halfWidth);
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
        if (aligning) collectAlignSample();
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
        drawHud(canvas);
        if (!roadVisible) return;

        int outer = canvas.save();
        if (hud) calibration.apply(canvas, getWidth(), getHeight());
        float sx = getWidth() / (float) W, sy = getHeight() / (float) H;
        canvas.save();
        canvas.scale(sx, sy);
        paint.setAntiAlias(false);
        if (!hud) {
            paint.setColor(0x306D9CFE);
            canvas.drawPath(road, paint);
            paint.setColor(0x486D9CFE);
            canvas.drawPath(corridor, paint);
        }
        paint.setAntiAlias(true);
        canvas.clipPath(corridor);
        canvas.scale(1f / sx, 1f / sy);

        float phase = ((SystemClock.elapsedRealtime() % 1200) / 1200f);
        float bend = bend();
        if (enhanced) {
            drawGroundChevrons(canvas, sx, sy, phase, bend);
            canvas.restoreToCount(outer);
            if (!corridor.isEmpty()) postInvalidateDelayed(33);
            return;
        }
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
        canvas.restoreToCount(outer);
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
        paint.setColor(navActive ? 0xE064AF4C : 0xE0F1F1F1);
        canvas.drawPath(chevron, paint);
    }

    private static int luma(int color) {
        return (77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color)) >> 8;
    }
}
