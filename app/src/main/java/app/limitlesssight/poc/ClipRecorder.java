package app.limitlesssight.poc;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Saves the exact model-input frames of a clip plus a short place-and-time note. Private app storage only. */
final class ClipRecorder {
    private static final long INTERVAL_MS = 500, TRACK_INTERVAL_MS = 2000;
    private final Context context;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private File dir;
    private Bitmap copy;
    private long startMs, lastMs, lastTrackMs;
    private int saved;
    private String lens = "", backend = "";
    private Location location;
    private Date startDate;

    ClipRecorder(Context context) {
        this.context = context.getApplicationContext();
    }

    boolean active() {
        return dir != null;
    }

    int frames() {
        return saved;
    }

    File start(String lens, String backend, long nowMs) {
        File base = context.getExternalFilesDir("clips");
        if (base == null) base = new File(context.getFilesDir(), "clips");
        startDate = new Date();
        dir = new File(base, new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(startDate));
        if (!dir.mkdirs()) {
            dir = null;
            return null;
        }
        this.lens = lens;
        this.backend = backend;
        startMs = nowMs;
        lastMs = 0;
        lastTrackMs = nowMs - TRACK_INTERVAL_MS;
        saved = 0;
        location = lastKnown();
        return dir;
    }

    boolean due(long nowMs) {
        return dir != null && !busy.get() && nowMs - lastMs >= INTERVAL_MS;
    }

    void offer(Bitmap frame, long nowMs) {
        if (!due(nowMs)) return;
        lastMs = nowMs;
        if (copy == null || copy.getWidth() != frame.getWidth() || copy.getHeight() != frame.getHeight()) {
            copy = Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
        }
        new android.graphics.Canvas(copy).drawBitmap(frame, 0, 0, null);
        File target = new File(dir, String.format(Locale.US, "frame_%04d.jpg", ++saved));
        final int frameNumber = saved;
        // Walking clips span many streets, so keep a GPS track alongside the frames (one fix every 2 s).
        final String trackLine;
        if (nowMs - lastTrackMs >= TRACK_INTERVAL_MS) {
            lastTrackMs = nowMs;
            Location fix = lastKnown();
            trackLine = fix == null ? null : String.format(Locale.US, "%d,%d,%.6f,%.6f,%.0f,%.1f%n",
                    (nowMs - startMs) / 1000, frameNumber, fix.getLatitude(), fix.getLongitude(),
                    fix.getAccuracy(), fix.hasSpeed() ? fix.getSpeed() : 0f);
        } else {
            trackLine = null;
        }
        final File clip = dir;
        busy.set(true);
        io.execute(() -> {
            try (FileOutputStream out = new FileOutputStream(target)) {
                copy.compress(Bitmap.CompressFormat.JPEG, 92, out);
            } catch (IOException ignored) {
            } finally {
                busy.set(false);
            }
            if (trackLine != null) appendTrack(clip, trackLine);
        });
    }

    private static void appendTrack(File clip, String line) {
        File track = new File(clip, "track.csv");
        boolean fresh = !track.exists();
        try (FileOutputStream out = new FileOutputStream(track, true)) {
            if (fresh) out.write("elapsed_s,frame,lat,lon,accuracy_m,speed_mps\n".getBytes(StandardCharsets.UTF_8));
            out.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    /** Writes note.txt with time and place; returns immediately and finishes on the I/O thread. */
    void stop(long nowMs, Runnable done) {
        File clip = dir;
        dir = null;
        if (clip == null) return;
        Location fix = location != null ? location : lastKnown();
        long seconds = (nowMs - startMs) / 1000;
        int count = saved;
        Date began = startDate;
        String lensKey = lens, backendName = backend;
        io.execute(() -> {
            String place = "unknown (location permission off or no fix)";
            if (fix != null) {
                place = String.format(Locale.US, "%.5f, %.5f", fix.getLatitude(), fix.getLongitude());
                try {
                    if (Geocoder.isPresent()) {
                        List<Address> found = new Geocoder(context, Locale.getDefault())
                                .getFromLocation(fix.getLatitude(), fix.getLongitude(), 1);
                        if (found != null && !found.isEmpty() && found.get(0).getMaxAddressLineIndex() >= 0) {
                            place += " - " + found.get(0).getAddressLine(0);
                        }
                    }
                } catch (IOException | RuntimeException ignored) {
                }
            }
            String note = "Time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(began) + "\n"
                    + "Place: " + place + "\n"
                    + "Length: " + seconds + " s, " + count + " frames (about 2 per second)\n"
                    + "Camera: " + lensKey + "\n"
                    + "Backend: " + backendName + "\n"
                    + "Frames: 1024x512, exactly what the model sees\n"
                    + "Track: track.csv has a GPS fix every 2 s (elapsed_s, frame, lat, lon, accuracy, speed)\n"
                    + "What is in the clip (fill in): \n";
            try (FileOutputStream out = new FileOutputStream(new File(clip, "note.txt"))) {
                out.write(note.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
            if (done != null) done.run();
        });
    }

    void close() {
        io.shutdown();
    }

    private Location lastKnown() {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager manager = context.getSystemService(LocationManager.class);
        Location best = null;
        try {
            for (String provider : manager.getProviders(true)) {
                Location candidate = manager.getLastKnownLocation(provider);
                if (candidate != null && (best == null || candidate.getTime() > best.getTime())) best = candidate;
            }
        } catch (SecurityException ignored) {
        }
        return best;
    }
}
