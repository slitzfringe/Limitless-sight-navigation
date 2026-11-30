package app.limitlesssight.poc;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity implements SensorEventListener, TextureView.SurfaceTextureListener {
    private static final int CAMERA_REQUEST = 7, LOCATION_REQUEST = 8;
    private static final long SAMPLE_MS = 4000;
    private static final int SAMPLE_W = 160, SAMPLE_H = 90;
    private static final int MODEL_SAMPLE_W = 1024, MODEL_SAMPLE_H = 512;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Result> results = new LinkedHashMap<>();
    private final int[] pixels = new int[SAMPLE_W * SAMPLE_H];
    private final List<CameraPreview.Lens> lenses = new ArrayList<>();
    private Diagnostics diagnostics;
    private SensorManager sensors;
    private CameraManager manager;
    private CameraPreview camera;
    private TextureView texture;
    private ReplayView replay;
    private RoadOverlayView roadOverlay;
    private FfnetRoadSegmenter segmenter;
    private Spinner selector;
    private TextView status, report;
    private Button measure, rotate, live, record, mode, scenario, confidence;
    private ClipRecorder recorder;
    private NavEngine nav;
    private EditText destination;
    private Button navigate, navMode;
    private boolean pendingNavigate;
    private final float[] rotation = new float[9], remapped = new float[9];
    private TextView gpsChip, liveChip;
    private final Runnable guidanceTick = new Runnable() {
        @Override public void run() {
            pushGuidance();
            updateChips();
            main.postDelayed(this, 200);
        }
    };
    private boolean askedLocation;
    private Bitmap sample, modelSample, fullSample;
    private Canvas modelCanvas;
    private final Rect cropSource = new Rect(), cropTarget = new Rect();
    private int overlayW, overlayH;
    private boolean resumed, previewReady, demo, discoveryDone, liveVision, lastRoadVisible;
    private int selected, frames;
    private float roll = Float.NaN, pitch = Float.NaN;
    private long started, lastSample, lastVision, lastModelLog, firstFrame, lastFrame;
    private long lastCaptureMs, statStart, statFrames, statCapture, statPrep, statInfer, statPost, statUpdate;
    private int snapshots, poseSamples;
    private double meanSharpness, meanBrightness, maxRoll, pitchSum;
    private final Runnable finish = this::finishCheck;
    private final Runnable previewTimeout = () -> {
        camera.stop();
        previewFailure("No preview frames within 6 seconds");
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        diagnostics = new Diagnostics(this);
        recorder = new ClipRecorder(this);
        nav = new NavEngine(this, new NavEngine.Listener() {
            @Override public void message(String text) {
                status.setText(text);
                diagnostics.event("nav " + text);
            }
            @Override public void changed() {
                navigate.setText(nav.active() ? "Stop navigation" : "Navigate");
                Ui.style(navigate, nav.active() ? Ui.Kind.DANGER : Ui.Kind.PRIMARY);
            }
        });
        diagnostics.event("launch model=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT);
        sensors = getSystemService(SensorManager.class);
        manager = getSystemService(CameraManager.class);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.backdrop());
        getWindow().setStatusBarColor(0xFF0B1220);
        getWindow().setNavigationBarColor(0xFF0B1220);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets edges = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        // Status chips float over the top black bar of the preview instead of using a header row.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        gpsChip = new TextView(this);
        liveChip = new TextView(this);
        header.addView(gpsChip);
        LinearLayout.LayoutParams chipGap = new LinearLayout.LayoutParams(-2, -2);
        chipGap.setMarginStart(dp(6));
        header.addView(liveChip, chipGap);
        updateChips();

        // Upright camera preview with overlays in a rounded frame; the model feed is the same default-orientation frame.
        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        Ui.clipRounded(stage, Ui.R_CONTAINER);
        LinearLayout.LayoutParams stageParams = new LinearLayout.LayoutParams(-1, 0, 1);
        stageParams.setMargins(dp(10), dp(6), dp(10), 0);
        root.addView(stage, stageParams);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(Color.BLACK);
        stage.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        headerParams.setMargins(0, dp(8), dp(8), 0);
        stage.addView(header, headerParams);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(10), dp(8), dp(10), dp(8));
        root.addView(column, new LinearLayout.LayoutParams(-1, -2));
        TextView banner = Ui.label(new TextView(this), 11, Ui.WARNING_TEXT, true);
        banner.setText("On-foot test only. Never use while riding or driving.");
        banner.setBackground(Ui.glass(this, Ui.R_ELEMENT, 0x60, 0x38, Ui.WARNING));
        banner.setPadding(dp(12), dp(6), dp(12), dp(6));
        column.addView(banner, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(this, Ui.R_CONTAINER, 0x2A, 0x10, 0xFFFFFF));
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        card.setMinimumHeight(dp(64));
        cardParams.topMargin = dp(8);
        column.addView(card, cardParams);
        status = Ui.label(new TextView(this), 14, Ui.TEXT, true);
        status.setMaxLines(3);
        card.addView(status);
        report = Ui.label(new TextView(this), 12, Ui.TEXT_SECONDARY, false);
        report.setMaxLines(2);
        report.setPadding(0, dp(3), 0, 0);
        card.addView(report);
        LinearLayout pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hostParams = new LinearLayout.LayoutParams(-1, dp(160));
        hostParams.topMargin = dp(6);
        column.addView(pageHost, hostParams);
        LinearLayout setupPage = page(pageHost), livePage = page(pageHost), navPage = page(pageHost), simPage = page(pageHost);
        // Floating capsule tab bar (Astryx TabBar pattern).
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackground(Ui.capsule(this));
        tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(52));
        barParams.topMargin = dp(8);
        column.addView(tabBar, barParams);
        LinearLayout[] pages = {setupPage, livePage, navPage, simPage};
        String[] titles = {"Setup", "Live", "Navigate", "Simulate"};
        Button[] tabs = new Button[pages.length];
        for (int i = 0; i < pages.length; i++) {
            final int index = i;
            tabs[i] = new Button(this);
            tabs[i].setText(titles[i]);
            Ui.styleTab(tabs[i], false);
            tabs[i].setOnClickListener(v -> {
                for (int j = 0; j < pages.length; j++) {
                    pages[j].setVisibility(j == index ? View.VISIBLE : View.GONE);
                    Ui.styleTab(tabs[j], j == index);
                }
            });
            tabBar.addView(tabs[i], new LinearLayout.LayoutParams(0, -1, 1));
        }
        selector = new Spinner(this);
        Ui.styleSpinner(selector);
        setupPage.addView(selector, new LinearLayout.LayoutParams(-1, dp(44)));
        selector.setContentDescription("Rear camera");
        measure = button(setupPage, "Run 4-second lens check", this::checkOrRequest);
        rotate = button(setupPage, "Rotate preview 90°", () -> {
            if (lenses.isEmpty()) return;
            int offset = camera.rotateClockwise(lenses.get(selected));
            status.setText("Preview rotation adjusted by " + offset + "°. Use the setting that keeps the horizon level.");
            diagnostics.event("preview_rotation lens=" + lenses.get(selected).key() + " offset_deg=" + offset);
        });
        live = button(livePage, "Start live road detection", this::toggleLiveVision);
        record = button(livePage, "Record clip", this::toggleRecording);
        destination = new EditText(this);
        destination.setHint("Destination (e.g. Krishnarajapura Metro Station)");
        destination.setSingleLine(true);
        Ui.styleInput(destination);
        destination.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        destination.setOnEditorActionListener((v, action, event) -> {
            startNavigation();
            return true;
        });
        navPage.addView(destination, new LinearLayout.LayoutParams(-1, -2));
        navigate = button(navPage, "Navigate", this::startNavigation);
        navMode = button(navPage, "Mode: Walk", () -> {
            nav.cycleMode();
            navMode.setText("Mode: " + nav.mode());
        });
        mode = button(simPage, "Open simulated route", this::toggleMode);
        scenario = button(simPage, "Next manoeuvre", () -> {
            replay.next();
            logReplay();
        });
        confidence = button(simPage, "Simulate low confidence", () -> {
            replay.toggleConfidence();
            confidence.setText(replay.lowConfidence() ? "Restore confidence" : "Simulate low confidence");
            logReplay();
        });
        scenario.setVisibility(View.GONE);
        confidence.setVisibility(View.GONE);
        tabs[0].performClick();

        texture = new TextureView(this);
        texture.setSurfaceTextureListener(this);
        screen.addView(texture, new FrameLayout.LayoutParams(-1, -1));
        roadOverlay = new RoadOverlayView(this);
        roadOverlay.setEnhanced(true);
        roadOverlay.setVisibility(View.GONE);
        screen.addView(roadOverlay, new FrameLayout.LayoutParams(-1, -1));
        replay = new ReplayView(this);
        replay.setVisibility(View.GONE);
        screen.addView(replay, new FrameLayout.LayoutParams(-1, -1));
        int defaultRotation = 0;
        camera = new CameraPreview(manager, texture, defaultRotation);
        diagnostics.event("preview_rotation_default offset_deg=" + defaultRotation);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        roll = pitch = Float.NaN;
        Sensor gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravity != null) sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_UI);
        Sensor rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (rotationSensor != null) sensors.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
        nav.startLocation();
        main.post(guidanceTick);
        if (demo) replay.setRunning(true);
        else openIfPossible();
        updateControls();
        diagnostics.event("foreground");
    }

    @Override protected void onPause() {
        if (recorder.active()) stopRecording();
        resumed = false;
        sensors.unregisterListener(this);
        nav.stopLocation();
        main.removeCallbacks(guidanceTick);
        closePreview("background");
        replay.setRunning(false);
        diagnostics.event("background");
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (sample != null) sample.recycle();
        if (modelSample != null) modelSample.recycle();
        if (fullSample != null) fullSample.recycle();
        if (segmenter != null) segmenter.close();
        recorder.close();
        nav.close();
        super.onDestroy();
    }

    private void alignOverlay(int width, int height) {
        if (width == overlayW && height == overlayH) return;
        overlayW = width;
        overlayH = height;
        roadOverlay.setLayoutParams(new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
    }

    private boolean permitted() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void openIfPossible() {
        if (!resumed || demo) return;
        if (!permitted()) {
            status.setText("Allow camera access to test lenses. The simulation does not need it.");
            return;
        }
        if (!discoveryDone) {
            try {
                lenses.addAll(CameraPreview.enumerate(manager, diagnostics));
            } catch (CameraAccessException error) {
                previewFailure("Camera discovery failed: " + error.getReason());
                return;
            }
            discoveryDone = true;
            ArrayAdapter<String> options = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item) {
                @Override public View getView(int position, View convert, android.view.ViewGroup parent) {
                    return themed(super.getView(position, convert, parent));
                }
                @Override public View getDropDownView(int position, View convert, android.view.ViewGroup parent) {
                    return themed(super.getDropDownView(position, convert, parent));
                }
                private View themed(View row) {
                    TextView label = (TextView) row;
                    label.setTextColor(Ui.TEXT);
                    label.setTextSize(14);
                    label.setPadding(dp(12), dp(10), dp(12), dp(10));
                    return row;
                }
            };
            options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            for (int i = 0; i < lenses.size(); i++) {
                CameraPreview.Lens lens = lenses.get(i);
                String type = lens.zoomRatio < 0.99f ? String.format(Locale.US, "%.1f× ultra-wide", lens.zoomRatio)
                        : Double.isFinite(lens.fov) && lens.fov >= 90 ? "ultra-wide"
                        : Double.isFinite(lens.fov) && lens.fov >= 60 ? "main"
                        : "telephoto";
                options.add("Camera " + (i + 1) + " • " + type
                        + (lens.physicalId == null ? " · logical" : " · physical")
                        + (Double.isFinite(lens.fov) ? String.format(Locale.US, " · ~%.0f°", lens.fov) : ""));
            }
            double widestPhysicalFov = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < lenses.size(); i++) {
                CameraPreview.Lens lens = lenses.get(i);
                if (lens.physicalId != null && Double.isFinite(lens.fov) && lens.fov > widestPhysicalFov) {
                    widestPhysicalFov = lens.fov;
                    selected = i;
                }
            }
            selector.setAdapter(options);
            selector.setSelection(selected, false);
            selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (position == selected) return;
                    selected = position;
                    showResults();
                    openIfPossible();
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
        if (lenses.isEmpty()) {
            previewFailure("Android reported no compatible rear-camera preview streams");
            return;
        }
        if (!texture.isAvailable()) return;
        closePreview("opening");
        CameraPreview.Lens lens = lenses.get(selected);
        status.setText("Opening Camera " + (selected + 1) + "…");
        diagnostics.event("preview_open lens=" + lens.key());
        main.postDelayed(previewTimeout, 6000);
        camera.start(lens, new CameraPreview.Listener() {
            @Override public void ready() {
                diagnostics.event("preview_configured lens=" + lens.key());
                awaitingFrame = true;
            }
            @Override public void failed(String reason) { previewFailure(reason); }
        });
        updateControls();
        showResults();
    }

    private boolean awaitingFrame;

    private void previewFailure(String reason) {
        awaitingFrame = previewReady = false;
        main.removeCallbacks(previewTimeout);
        cancelCheck(reason);
        status.setText(reason + ". Retry or select another camera.");
        diagnostics.event("preview_error reason=" + reason);
        updateControls();
    }

    private void closePreview(String reason) {
        awaitingFrame = previewReady = false;
        main.removeCallbacks(previewTimeout);
        cancelCheck(reason);
        camera.stop();
    }

    private void toggleLiveVision() {
        if (!liveVision && segmenter == null) {
            try {
                    segmenter = new FfnetRoadSegmenter(this, MODEL_SAMPLE_W, MODEL_SAMPLE_H,
                            getIntent().getIntExtra("threads", 4), getIntent().hasExtra("backend") ? getIntent().getStringExtra("backend") : "auto",
                        new FfnetRoadSegmenter.Listener() {
                            @Override public void result(byte[] roadMask, int width, int height,                             long latencyMs,
                                                                              long prepMs, long inferMs, long postMs) {
                                if (!liveVision) return;
                                                            long renderStart = System.nanoTime();
                                roadOverlay.updateModel(roadMask, width, height);
                                long now = SystemClock.elapsedRealtime();
                                                            statFrames++;
                                                            statCapture += lastCaptureMs;
                                                            statPrep += prepMs;
                                                            statInfer += inferMs;
                                                            statPost += postMs;
                                                            statUpdate += (System.nanoTime() - renderStart) / 1_000_000;
                                                            if (statStart == 0) statStart = now;
                                                            if (roadOverlay.roadVisible() != lastRoadVisible || now - lastModelLog >= 5000) {
                                    lastRoadVisible = roadOverlay.roadVisible();
                                    lastModelLog = now;
                                                                double seconds = Math.max(0.001, (now - statStart) / 1000d);
                                    diagnostics.event(String.format(Locale.US,
                                                                        "ffnet_result fps=%.2f avg_ms capture=%d prep=%d infer=%d post=%d update=%d road_visible=%s confidence=%.2f",
                                                                        statFrames / seconds, statCapture / statFrames, statPrep / statFrames,
                                                                        statInfer / statFrames, statPost / statFrames, statUpdate / statFrames,
                                                                        lastRoadVisible, roadOverlay.confidence()));
                                                                statFrames = statCapture = statPrep = statInfer = statPost = statUpdate = 0;
                                                                statStart = now;
                                }
                            }
                            @Override public void failed(String reason) {
                                diagnostics.event("ffnet_error reason=" + reason);
                                liveVision = false;
                                roadOverlay.clear();
                                roadOverlay.setVisibility(View.GONE);
                                status.setText("FFNet inference failed: " + reason);
                                report.setText("Live road overlay disabled. No heuristic fallback was substituted.");
                                updateControls();
                            }
                        });
                diagnostics.event("ffnet_loaded model=FFNet-78S-LowRes precision=W8A8 runtime=LiteRT-1.4.2 backend="
                        + segmenter.backend());
            } catch (Exception error) {
                status.setText("Cannot load FFNet model: " + error.getClass().getSimpleName());
                report.setText("Live road overlay remains disabled.");
                diagnostics.event("ffnet_load_error reason=" + error.getClass().getSimpleName());
                return;
            }
        }
        liveVision = !liveVision;
        lastVision = 0;
        roadOverlay.clear();
        roadOverlay.setVisibility(liveVision ? View.VISIBLE : View.GONE);
        live.setText(liveVision ? "Stop live road detection" : "Start live road detection");
        status.setText(liveVision
                ? "Live FFNet road segmentation. Straight chevrons are simulated, not route navigation."
                : "Live road detection stopped.");
        report.setText(liveVision
                ? "FFNet-78S LowRes Cityscapes model. POC evaluation only; it must not be used while driving."
                : "");
        diagnostics.event("live_vision enabled=" + liveVision + (lenses.isEmpty() ? "" : " lens=" + lenses.get(selected).key()));
        updateControls();
    }

    private void checkOrRequest() {
        if (!permitted()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
        } else if (!previewReady) {
            if (lenses.isEmpty()) discoveryDone = false;
            openIfPossible();
        } else {
            if (sample == null) sample = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888);
            started = SystemClock.elapsedRealtime();
            frames = snapshots = poseSamples = 0;
            lastSample = firstFrame = lastFrame = 0;
            meanSharpness = meanBrightness = maxRoll = pitchSum = 0;
            status.setText("Measuring… keep the phone still and point at a detailed scene.");
            diagnostics.event("lens_check_start lens=" + lenses.get(selected).key());
            main.postDelayed(finish, SAMPLE_MS);
            updateControls();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == LOCATION_REQUEST) {
            diagnostics.event("location_permission granted=" + (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED));
            nav.startLocation();
            if (pendingNavigate) {
                pendingNavigate = false;
                startNavigation();
            } else {
                beginRecording();
            }
            return;
        }
        if (code != CAMERA_REQUEST) return;
        diagnostics.event("camera_permission granted=" + permitted());
        openIfPossible();
        updateControls();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        openIfPossible();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        if (!lenses.isEmpty()) camera.transform(lenses.get(selected));
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        closePreview("surface_destroyed");
        updateControls();
        return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {
        if (awaitingFrame) {
            awaitingFrame = false;
            main.removeCallbacks(previewTimeout);
            previewReady = true;
            status.setText("Live preview. Frame the same scene for each lens check.");
            diagnostics.event("preview_first_frame lens=" + lenses.get(selected).key());
            updateControls();
        }
        long now = SystemClock.elapsedRealtime();
        boolean inferBusy = liveVision && segmenter != null && !segmenter.idle();
        boolean wantInfer = liveVision && segmenter != null && !inferBusy;
        boolean wantRecord = !inferBusy && recorder.due(now);
        if (wantInfer || wantRecord) {
            if (modelSample == null) {
                modelSample = Bitmap.createBitmap(MODEL_SAMPLE_W, MODEL_SAMPLE_H, Bitmap.Config.ARGB_8888);
                modelCanvas = new Canvas(modelSample);
            }
            float cw = camera.contentWidth(), ch = camera.contentHeight();
            int viewW = texture.getWidth(), viewH = texture.getHeight();
            if (cw > 0 && ch > 0 && viewW > 0 && viewH > 0) {
                alignOverlay(Math.round(cw), Math.round(ch));
                // Sample only the visible camera frame so letterbox bars never reach the model.
                int fullW = Math.max(MODEL_SAMPLE_W, Math.round(MODEL_SAMPLE_W * viewW / cw));
                int fullH = Math.max(MODEL_SAMPLE_H, Math.round(MODEL_SAMPLE_H * viewH / ch));
                if (fullSample == null || fullSample.getWidth() != fullW || fullSample.getHeight() != fullH) {
                    fullSample = Bitmap.createBitmap(fullW, fullH, Bitmap.Config.ARGB_8888);
                }
                long captureStart = System.nanoTime();
                if (texture.getBitmap(fullSample) != null) {
                    int left = Math.round((fullW - fullW * cw / viewW) / 2f);
                    int top = Math.round((fullH - fullH * ch / viewH) / 2f);
                    cropSource.set(left, top, fullW - left, fullH - top);
                    cropTarget.set(0, 0, MODEL_SAMPLE_W, MODEL_SAMPLE_H);
                    modelCanvas.drawBitmap(fullSample, cropSource, cropTarget, null);
                    lastCaptureMs = (System.nanoTime() - captureStart) / 1_000_000;
                    if (wantRecord) recorder.offer(modelSample, now);
                    if (wantInfer) segmenter.submit(modelSample);
                }
            }
        }
        if (started == 0) return;
        if (frames++ == 0) firstFrame = now;
        lastFrame = now;
        if (now - lastSample < 250) return;
        lastSample = now;
        if (texture.getBitmap(sample) == null) return;
        sample.getPixels(pixels, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H);
        double brightness = 0, edge = 0;
        int count = 0;
        // Use the center patch so preview letterboxing does not inflate edge measurements.
        for (int y = SAMPLE_H / 4; y < SAMPLE_H * 3 / 4; y++) {
            for (int x = SAMPLE_W / 4; x < SAMPLE_W * 3 / 4; x++) {
                int p = y * SAMPLE_W + x;
                int light = luma(pixels[p]);
                brightness += light;
                edge += Math.abs(light - luma(pixels[p + 1])) + Math.abs(light - luma(pixels[p + SAMPLE_W]));
                count++;
            }
        }
        meanBrightness += brightness / count;
        meanSharpness += edge / (2 * count);
        snapshots++;
    }

    private static int luma(int p) {
        return (77 * Color.red(p) + 150 * Color.green(p) + 29 * Color.blue(p)) >> 8;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotation, event.values);
            // Heading of the rear camera axis (-Z) in world coordinates, valid in any holding orientation.
            double east = -rotation[2], north = -rotation[5], up = -rotation[8];
            if (Math.hypot(east, north) > Math.abs(up) * .3) {
                nav.setHeading((float) ((Math.toDegrees(Math.atan2(east, north)) + 360) % 360));
            }
            return;
        }
        float x = event.values[0], y = event.values[1], z = event.values[2];
        roll = (float) Math.toDegrees(Math.atan2(Math.abs(y), Math.abs(x)));
        pitch = (float) Math.toDegrees(Math.atan2(z, Math.hypot(x, y)));
        if (started != 0 && Math.hypot(x, y) >= 3) {
            poseSamples++;
            maxRoll = Math.max(maxRoll, roll);
            pitchSum += pitch;
        }
    }
    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void finishCheck() {
        long elapsed = SystemClock.elapsedRealtime() - started;
        started = 0;
        CameraPreview.Lens lens = lenses.get(selected);
        boolean valid = snapshots >= 4 && poseSamples >= 5 && frames >= 2 &&
                firstFrame <= lastFrame && lastFrame - firstFrame >= SAMPLE_MS - 500 &&
                getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (!valid) {
            results.remove(lens.key());
            status.setText("Incomplete measurement. Keep the rear preview running and hold the phone upright in landscape.");
            diagnostics.event("lens_check_incomplete lens=" + lens.key() + " frames=" + frames
                    + " samples=" + snapshots + " pose_samples=" + poseSamples + " elapsed_ms=" + elapsed);
        } else {
            Result result = new Result((frames - 1) * 1000d / (lastFrame - firstFrame),
                    meanSharpness / snapshots, meanBrightness / snapshots, maxRoll, pitchSum / poseSamples);
            results.put(lens.key(), result);
            status.setText(result.eligible() ? "Lens check recorded. Test another camera to compare."
                    : "Lens check recorded with warnings. Level the phone, improve the light or try another lens.");
            diagnostics.event("lens_check_complete lens=" + lens.key() + " " + result.metrics()
                    + " frames=" + frames + " samples=" + snapshots + " pose_samples=" + poseSamples
                    + " elapsed_ms=" + elapsed + " eligible=" + result.eligible());
        }
        showResults();
        updateControls();
    }

    private void cancelCheck(String reason) {
        main.removeCallbacks(finish);
        if (started != 0) {
            started = 0;
            diagnostics.event("lens_check_cancelled reason=" + reason);
        }
    }

    private void showResults() {
        if (demo || lenses.isEmpty()) return;
        StringBuilder text = new StringBuilder();
        Result best = null;
        int bestIndex = -1;
        for (int i = 0; i < lenses.size(); i++) {
            Result result = results.get(lenses.get(i).key());
            if (result == null) continue;
            text.append(String.format(Locale.US, "Camera %d: %.1f FPS · detail %.1f%n"
                    + "Light %.0f/255 · roll %.1f° · tilt %+.1f°%n",
                    i + 1, result.fps, result.sharpness, result.brightness, result.roll, result.pitch));
            if (result.eligible() && (best == null || result.sharpness > best.sharpness)) {
                best = result;
                bestIndex = i;
            }
        }
        if (bestIndex >= 0) text.append(results.size() > 1 ? "Best tested detail: Camera " : "Eligible so far: Camera ")
                .append(bestIndex + 1).append("\n");
        text.append("Bench metrics only; no road or mount calibration.");
        if (!diagnostics.available) text.append("\nLocal log unavailable; USB logcat only.");
        report.setText(text);
    }

    private void toggleMode() {
        demo = !demo;
        if (demo && liveVision) toggleLiveVision();
        if (demo) closePreview("simulation");
        texture.setVisibility(demo ? View.INVISIBLE : View.VISIBLE);
        replay.setVisibility(demo ? View.VISIBLE : View.GONE);
        replay.setRunning(demo && resumed);
        mode.setText(demo ? "Back to camera" : "Open simulated route");
        scenario.setVisibility(demo ? View.VISIBLE : View.GONE);
        confidence.setVisibility(demo ? View.VISIBLE : View.GONE);
        if (demo) {
            status.setText("Synthetic road, manoeuvre and speed. No camera, GPS or maps used.");
            report.setText("Try each manoeuvre, then inject low confidence to hide the road chevrons.");
            logReplay();
        } else {
            diagnostics.event("simulation_exit");
            report.setText("");
            openIfPossible();
        }
        updateControls();
    }

    private void logReplay() {
        diagnostics.event("simulation scenario=" + replay.scenario() + " road_overlay=" + !replay.lowConfidence());
    }

    private void startNavigation() {
        if (nav.active()) {
            nav.cancel();
            status.setText("Navigation stopped.");
            return;
        }
        String query = destination.getText().toString().trim();
        if (query.isEmpty()) {
            status.setText("Type a destination first.");
            return;
        }
        if (!nav.hasPermission()) {
            pendingNavigate = true;
            askedLocation = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_REQUEST);
            return;
        }
        ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(destination.getWindowToken(), 0);
        if (!liveVision && previewReady && !lenses.isEmpty()) toggleLiveVision();
        nav.navigateTo(query);
    }

    private void pushGuidance() {
        // Gravity z is positive when the screen faces the sky, so the rear camera then looks down.
        roadOverlay.setPitch(-pitch);
        float rel = nav.relativeBearing();
        roadOverlay.setGuidance(nav.active() && !nav.arrived(), rel, nav.heading(), nav.nextTurn(),
                nav.distanceToNextManeuver(), nav.instruction(), nav.speedKmh(),
                nav.active() && nav.offRouteMeters() > 35, nav.minimap(60));
    }

    private void toggleRecording() {
        if (recorder.active()) {
            stopRecording();
            return;
        }
        boolean located = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!located && !askedLocation) {
            askedLocation = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_REQUEST);
        } else {
            beginRecording();
        }
    }

    private void beginRecording() {
        if (!previewReady || lenses.isEmpty() || recorder.active()) return;
        java.io.File dir = recorder.start(lenses.get(selected).key(),
                segmenter != null ? segmenter.backend() : "none", SystemClock.elapsedRealtime());
        if (dir == null) {
            status.setText("Cannot create the clip folder.");
            return;
        }
        status.setText("Recording about 2 frames per second. Keep the phone still. Tap Stop when done.");
        diagnostics.event("record_start dir=" + dir.getName());
        updateControls();
        main.post(recordTick);
    }

    private void stopRecording() {
        int count = recorder.frames();
        recorder.stop(SystemClock.elapsedRealtime(), () -> main.post(() -> {
            status.setText("Saved " + count + " frames and a note. Folder: Android/data/" + getPackageName() + "/files/clips/");
            report.setText("Edit note.txt in the clip folder to say what the scene shows.");
        }));
        main.removeCallbacks(recordTick);
        diagnostics.event("record_stop frames=" + count);
        updateControls();
    }

    private final Runnable recordTick = new Runnable() {
        @Override public void run() {
            if (!recorder.active()) return;
            record.setText("Stop recording (" + recorder.frames() + " frames)");
            main.postDelayed(this, 500);
        }
    };

    private void updateControls() {
        record.setVisibility(demo ? View.GONE : View.VISIBLE);
        record.setEnabled(previewReady && started == 0 && !lenses.isEmpty());
        if (!recorder.active()) record.setText("Record clip");
        selector.setVisibility(demo || lenses.isEmpty() ? View.GONE : View.VISIBLE);
        selector.setEnabled(started == 0);
        measure.setVisibility(demo ? View.GONE : View.VISIBLE);
        measure.setEnabled(resumed && started == 0);
        measure.setText(!permitted() ? "Enable camera" : previewReady ? "Run 4-second lens check" : "Retry preview");
        rotate.setVisibility(demo ? View.GONE : View.VISIBLE);
        rotate.setEnabled(previewReady && started == 0);
        live.setVisibility(demo ? View.GONE : View.VISIBLE);
        live.setEnabled(previewReady && started == 0);
        Ui.style(live, liveVision ? Ui.Kind.DANGER : Ui.Kind.PRIMARY);
        Ui.style(record, recorder.active() ? Ui.Kind.DANGER : Ui.Kind.SECONDARY);
        Ui.style(measure, Ui.Kind.PRIMARY);
        if (nav != null) Ui.style(navigate, nav.active() ? Ui.Kind.DANGER : Ui.Kind.PRIMARY);
        updateChips();
    }

    private void updateChips() {
        if (gpsChip == null || liveChip == null) return;
        boolean fix = nav != null && nav.hasFix();
        gpsChip.setText(fix ? String.format(Locale.US, "GPS ±%.0f m", nav.accuracy()) : "No GPS");
        if (fix) Ui.styleChip(gpsChip, Ui.SUCCESS_MUTED, Ui.SUCCESS, Ui.SUCCESS_TEXT);
        else Ui.styleChip(gpsChip, Ui.WARNING_MUTED, Ui.WARNING, Ui.WARNING_TEXT);
        liveChip.setText(liveVision ? "Live" : "Idle");
        if (liveVision) Ui.styleChip(liveChip, Ui.SUCCESS_MUTED, Ui.SUCCESS, Ui.SUCCESS_TEXT);
        else Ui.styleChip(liveChip, Ui.RAISED, Ui.TEXT_SECONDARY, Ui.TEXT_SECONDARY);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(LinearLayout parent, String value, int size) {
        TextView text = new TextView(this);
        text.setTextColor(Color.WHITE);
        text.setTextSize(size);
        text.setText(value);
        text.setPadding(0, dp(4), 0, dp(4));
        parent.addView(text);
        return text;
    }

    private LinearLayout page(LinearLayout host) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_VERTICAL);
        host.addView(page, new LinearLayout.LayoutParams(-1, -1));
        return page;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        Ui.style(button, Ui.Kind.SECONDARY);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(44));
        params.topMargin = dp(4);
        params.bottomMargin = dp(4);
        parent.addView(button, params);
        return button;
    }

    private static final class Result {
        final double fps, sharpness, brightness, roll, pitch;
        Result(double fps, double sharpness, double brightness, double roll, double pitch) {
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
}
