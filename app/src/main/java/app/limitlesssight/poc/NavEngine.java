package app.limitlesssight.poc;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Live GPS, destination search (Nominatim), routing (OSM-based OSRM) and route progress. No API keys. */
final class NavEngine {
    interface Listener {
        void message(String text);
        void changed();
    }

    static final String[] MODES = {"Walk", "Bike", "Drive"};
    private static final String[] ENDPOINTS = {"routed-foot", "routed-bike", "routed-car"};
    private static final double LOOKAHEAD_M = 15, OFF_ROUTE_M = 25;
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final String SEARCH_URL = BuildConfig.SEARCH_URL;
    private static final String ROUTE_URL = BuildConfig.ROUTE_URL;
    private static final String ROADS_URL = BuildConfig.ROADS_URL;
    // Second public server tried when the first is busy or answers with a web page instead of data.
    private static final String ROADS_FALLBACK_URL = "https://overpass.openstreetmap.fr/api/interpreter?data=";
    private static final String[] ALLOWED_HOSTS = {
            android.net.Uri.parse(SEARCH_URL).getHost(), android.net.Uri.parse(ROUTE_URL).getHost(),
            android.net.Uri.parse(ROADS_URL).getHost(), android.net.Uri.parse(ROADS_FALLBACK_URL).getHost()};
    private static final long REROUTE_COOLDOWN_MS = 4000;
    private static final int OFF_ROUTE_FIXES = 2;
    private static final int ROUTE_READ_MS = 12_000, ROADS_READ_MS = 45_000;
    private static final double ROADS_RADIUS_M = 300, ROADS_REFRESH_M = 110;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    // Nearby-road lookups can be slow, so they must never queue in front of a reroute.
    private final ExecutorService roadsIo = Executors.newSingleThreadExecutor();
    private volatile double[][][] roads = new double[0][][];
    private volatile double roadsLat = Double.NaN, roadsLon = Double.NaN;
    private volatile boolean roadsLoading;
    private long lastRoadsMs;
    private final Listener listener;
    private final LocationListener locations = new LocationListener() {
        @Override public void onLocationChanged(Location fix) {
            accept(fix);
        }
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
    };

    private Location location;
    private long lastGpsMs, lastFixTime;
    private double[] lat = new double[0], lon = new double[0], cumulative = new double[0];
    private final List<Step> steps = new ArrayList<>();
    private volatile double destLat, destLon;
    private int mode;
    private int nearest;
    private double along, offRoute;
    private int offFixes;
    private boolean routing, active, arrived;
    private long lastRerouteMs;
    private float heading = Float.NaN, rawHeading = Float.NaN, compassOffset;
    private int compassSamples;

    private static final class Step {
        final String type, modifier, name;
        final double at;
        Step(String type, String modifier, String name, double at) {
            this.type = type;
            this.modifier = modifier;
            this.name = name;
            this.at = at;
        }
    }

    NavEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    boolean hasPermission() {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    void startLocation() {
        if (!hasPermission()) return;
        LocationManager manager = context.getSystemService(LocationManager.class);
        try {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locations, Looper.getMainLooper());
            }
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000, 0, locations, Looper.getMainLooper());
            }
            for (String provider : manager.getProviders(true)) {
                Location last = manager.getLastKnownLocation(provider);
                if (last != null && (location == null || last.getTime() > location.getTime())) location = last;
            }
        } catch (SecurityException ignored) {
        }
    }

    void stopLocation() {
        context.getSystemService(LocationManager.class).removeUpdates(locations);
    }

    void close() {
        stopLocation();
        io.shutdown();
        roadsIo.shutdown();
    }

    /** Raw compass heading of the camera axis; the learned GPS-course correction is applied on read. */
    void setHeading(float degrees) {
        rawHeading = degrees;
        heading = Float.isNaN(degrees) ? Float.NaN : RouteMath.normalize(degrees + compassOffset);
    }

    float heading() {
        return heading;
    }

    /** Learns the compass error while walking: GPS course is truth when the camera looks roughly along it. */
    private void learnCompass(Location fix) {
        if (!fix.hasBearing() || fix.getSpeed() < 1.2f || Float.isNaN(rawHeading)) return;
        float updated = RouteMath.learnCompassOffset(compassOffset, fix.getBearing(), rawHeading, compassSamples == 0);
        if (!Float.isNaN(updated)) {
            compassOffset = updated;
            compassSamples++;
            heading = RouteMath.normalize(rawHeading + compassOffset);
        }
    }

    int cycleMode() {
        mode = (mode + 1) % MODES.length;
        return mode;
    }

    String mode() {
        return MODES[mode];
    }

    boolean active() {
        return active;
    }

    boolean arrived() {
        return arrived;
    }

    boolean hasFix() {
        return location != null && System.currentTimeMillis() - location.getTime() < 30_000;
    }

    float accuracy() {
        return location == null ? Float.NaN : location.getAccuracy();
    }

    /** Speed in km/h from GPS; zero when the fix is stale. */
    float speedKmh() {
        if (location == null || !location.hasSpeed() || System.currentTimeMillis() - location.getTime() > 3000) return 0;
        return location.getSpeed() * 3.6f;
    }

    void cancel() {
        active = arrived = false;
        lat = lon = cumulative = new double[0];
        steps.clear();
        listener.changed();
    }

    void navigateTo(String rawQuery) {
        final String query = RouteMath.sanitizeQuery(rawQuery);
        if (query == null) {
            listener.message("Type a destination first.");
            return;
        }
        if (location == null) {
            listener.message("Waiting for a GPS fix. Go near a window or outside and try again.");
            return;
        }
        double fromLat = location.getLatitude(), fromLon = location.getLongitude();
        listener.message("Searching...");
        io.execute(() -> {
            try {
                String url = SEARCH_URL + URLEncoder.encode(query, "UTF-8")
                        + String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f", fromLon - .3, fromLat + .3, fromLon + .3, fromLat - .3);
                JSONArray found = new JSONArray(get(url));
                if (found.length() == 0) {
                    post("No place found. Try a more specific name.");
                    return;
                }
                JSONObject hit = found.getJSONObject(0);
                double hitLat = hit.getDouble("lat"), hitLon = hit.getDouble("lon");
                if (!RouteMath.validCoordinate(hitLat, hitLon)) {
                    post("Search returned an invalid place.");
                    return;
                }
                destLat = hitLat;
                destLon = hitLon;
                fetchRoute(fromLat, fromLon);
            } catch (Exception error) {
                post("Search failed: " + error.getClass().getSimpleName() + ". Check the internet connection.");
            }
        });
    }

    private void fetchRoute(double fromLat, double fromLon) {
        try {
            String url = String.format(Locale.US, ROUTE_URL, ENDPOINTS[mode], fromLon, fromLat, destLon, destLat);
            JSONObject route = new JSONObject(get(url)).getJSONArray("routes").getJSONObject(0);
            JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");
            if (coords.length() < 2 || coords.length() > RouteMath.MAX_ROUTE_POINTS) {
                throw new IllegalStateException("route size");
            }
            double[] newLat = new double[coords.length()], newLon = new double[coords.length()];
            for (int i = 0; i < coords.length(); i++) {
                newLon[i] = coords.getJSONArray(i).getDouble(0);
                newLat[i] = coords.getJSONArray(i).getDouble(1);
                if (!RouteMath.validCoordinate(newLat[i], newLon[i])) throw new IllegalStateException("route point");
            }
            double[] cum = RouteMath.cumulative(newLat, newLon);
            List<Step> built = new ArrayList<>();
            double total = 0;
            JSONArray legSteps = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
            for (int i = 0; i < legSteps.length(); i++) {
                JSONObject step = legSteps.getJSONObject(i);
                JSONObject maneuver = step.getJSONObject("maneuver");
                built.add(new Step(maneuver.optString("type"), maneuver.optString("modifier"), step.optString("name"), total));
                total += step.optDouble("distance");
            }
            double length = cum[cum.length - 1];
            main.post(() -> {
                lat = newLat;
                lon = newLon;
                cumulative = cum;
                steps.clear();
                steps.addAll(built);
                nearest = 0;
                lastFixTime = 0;
                along = 0;
                offFixes = 0;
                active = true;
                arrived = false;
                routing = false;
                listener.message(String.format(Locale.US, "Route ready: %s, %.0f m. Hold the phone sideways, pointing ahead.",
                        MODES[mode], length));
                listener.changed();
            });
        } catch (Exception error) {
            main.post(() -> routing = false);
            post("Routing failed: " + error.getClass().getSimpleName() + ". Check the internet connection.");
        }
    }

    private void accept(Location fix) {
        long now = System.currentTimeMillis();
        boolean gps = LocationManager.GPS_PROVIDER.equals(fix.getProvider());
        // A recent GPS fix beats a coarse network fix.
        if (!gps && now - lastGpsMs < 5000) return;
        if (gps) lastGpsMs = now;
        location = fix;
        if (active && !arrived) progress();
        listener.changed();
    }

    private void progress() {
        int from = Math.max(0, nearest - 3), to = Math.min(lat.length - 2, nearest + 40);
        boolean wide = offRoute > OFF_ROUTE_M;
        if (wide) {
            from = 0;
            to = lat.length - 2;
        }
        long fixTime = location.getTime();
        double seconds = lastFixTime == 0 ? 1 : Math.max(0.5, (fixTime - lastFixTime) / 1000.0);
        lastFixTime = fixTime;
        float speed = location.hasSpeed() ? location.getSpeed() : 0f;
        float course = location.hasBearing() ? location.getBearing() : Float.NaN;
        learnCompass(location);
        RouteMath.Projection fix = RouteMath.projectDirected(lat, lon, cumulative, location.getLatitude(), location.getLongitude(),
                from, to, course, speed);
        double target = wide ? fix.along : RouteMath.limitAdvance(along, fix.along, seconds, speed);
        nearest = fix.segment;
        if (target < fix.along) {
            // A jumpy fix: advance only as far as walking or driving allows.
            nearest = Math.max(0, Math.min(lat.length - 2, nearest));
            while (nearest > 0 && cumulative[nearest] > target) nearest--;
        }
        along = Math.max(along, target);
        offRoute = fix.meters;
        double remaining = cumulative[cumulative.length - 1] - along;
        if (remaining < 8) {
            arrived = true;
            listener.message("You have arrived.");
            return;
        }
        long now = System.currentTimeMillis();
        double accuracy = location.hasAccuracy() ? location.getAccuracy() : 20;
        float courseDiff = Float.isNaN(course) ? 0f
                : RouteMath.relativeBearing(RouteMath.bearing(lat[fix.segment], lon[fix.segment], lat[fix.segment + 1],
                        lon[fix.segment + 1]), course);
        offFixes = RouteMath.offRouteEvidence(fix.meters, accuracy, speed, courseDiff) ? offFixes + 1 : 0;
        if (offFixes >= OFF_ROUTE_FIXES && !routing && now - lastRerouteMs > REROUTE_COOLDOWN_MS) {
            routing = true;
            lastRerouteMs = now;
            listener.message("Off route. Finding a new route...");
            double fromLat = location.getLatitude(), fromLon = location.getLongitude();
            io.execute(() -> fetchRoute(fromLat, fromLon));
        }
        refreshRoadsIfNeeded();
    }

    /** True once enough consecutive fixes say the user has left the route. */
    boolean offRouteNow() {
        return active && offFixes >= OFF_ROUTE_FIXES;
    }

    double remainingMeters() {
        return active && cumulative.length > 0 ? Math.max(0, cumulative[cumulative.length - 1] - along) : 0;
    }

    double offRouteMeters() {
        return offRoute;
    }

    /** Bearing in degrees from the user to a point a short distance ahead on the route. */
    float routeBearing() {
        if (!active || location == null || lat.length < 2) return Float.NaN;
        double target = Math.min(cumulative[cumulative.length - 1], along + LOOKAHEAD_M);
        int i = nearest;
        while (i < lat.length - 2 && cumulative[i + 1] < target) i++;
        double span = cumulative[i + 1] - cumulative[i];
        double t = span <= 0 ? 1 : Math.max(0, Math.min(1, (target - cumulative[i]) / span));
        double tLat = lat[i] + t * (lat[i + 1] - lat[i]), tLon = lon[i] + t * (lon[i + 1] - lon[i]);
        return RouteMath.bearing(location.getLatitude(), location.getLongitude(), tLat, tLon);
    }

    /** Signed angle in degrees (right positive) between the camera heading and the route ahead; NaN when unknown. */
    float relativeBearing() {
        float route = routeBearing();
        if (Float.isNaN(route) || Float.isNaN(heading)) return Float.NaN;
        return RouteMath.relativeBearing(route, heading);
    }

    String instruction() {
        if (!active) return "";
        if (arrived) return "Arrived";
        for (Step step : steps) {
            if (step.at > along + 3) {
                int meters = (int) Math.round(step.at - along);
                return maneuverText(step) + " in " + meters + " m";
            }
        }
        return "Continue";
    }

    /** Next maneuver direction for the top pointer: -1 left, 0 straight, 1 right, 2 u-turn; NaN if none. */
    int nextTurn() {
        for (Step step : steps) {
            if (step.at > along + 3) {
                String m = step.modifier;
                if (m.equals("uturn")) return 2;
                if (m.contains("left")) return -1;
                if (m.contains("right")) return 1;
                return 0;
            }
        }
        return 0;
    }

    double distanceToNextManeuver() {
        for (Step step : steps) {
            if (step.at > along + 3) return step.at - along;
        }
        return remainingMeters();
    }

    /** Route ahead as east/north meters relative to the user, for the minimap (resampled so long segments still show). */
    float[] minimap(double radiusMeters) {
        if (!active || location == null || lat.length < 2) return new float[0];
        double[][] part = RouteMath.slice(lat, lon, cumulative, along - 20, along + radiusMeters * 1.7);
        double[][] dense = RouteMath.resample(part[0], part[1], 8);
        return toEastNorth(dense[0], dense[1]);
    }

    private float[] toEastNorth(double[] pLat, double[] pLon) {
        double cosLat = Math.cos(Math.toRadians(location.getLatitude()));
        float[] out = new float[pLat.length * 2];
        for (int i = 0; i < pLat.length; i++) {
            out[2 * i] = (float) ((pLon[i] - location.getLongitude()) * cosLat * 111_320);
            out[2 * i + 1] = (float) ((pLat[i] - location.getLatitude()) * 111_320);
        }
        return out;
    }

    /**
     * Other roads around the user as east/north meters, polylines separated by a NaN pair. Only points inside the
     * minimap are kept, so the drawing work stays small.
     */
    float[] nearbyRoads(double radiusMeters) {
        double[][][] snapshot = roads;
        if (location == null || snapshot.length == 0) return new float[0];
        double limit = radiusMeters * 1.5;
        List<Float> out = new ArrayList<>();
        for (double[][] way : snapshot) {
            float[] pts = toEastNorth(way[0], way[1]);
            boolean open = false;
            for (int i = 0; i + 1 < pts.length; i += 2) {
                if (Math.hypot(pts[i], pts[i + 1]) <= limit) {
                    out.add(pts[i]);
                    out.add(pts[i + 1]);
                    open = true;
                } else if (open) {
                    out.add(Float.NaN);
                    out.add(Float.NaN);
                    open = false;
                }
            }
            if (open) {
                out.add(Float.NaN);
                out.add(Float.NaN);
            }
        }
        float[] result = new float[out.size()];
        for (int i = 0; i < result.length; i++) result[i] = out.get(i);
        return result;
    }

    private void refreshRoadsIfNeeded() {
        if (location == null || roadsLoading) return;
        long now = System.currentTimeMillis();
        double lat0 = location.getLatitude(), lon0 = location.getLongitude();
        boolean moved = Double.isNaN(roadsLat) || RouteMath.distance(roadsLat, roadsLon, lat0, lon0) > ROADS_REFRESH_M;
        if (!moved || now - lastRoadsMs < 6000) return;
        roadsLoading = true;
        lastRoadsMs = now;
        roadsIo.execute(() -> {
            try {
                String query = String.format(Locale.US,
                        "[out:json][timeout:25];way(around:%.0f,%.6f,%.6f)[highway]"
                                + "[highway!~\"^(footway|path|steps|cycleway|pedestrian|corridor|track|bridleway)$\"];out geom 300;",
                        ROADS_RADIUS_M, lat0, lon0);
                String encoded = URLEncoder.encode(query, "UTF-8");
                JSONArray elements = null;
                for (String base : new String[]{ROADS_URL, ROADS_FALLBACK_URL}) {
                    try {
                        elements = new JSONObject(get(base + encoded, ROADS_READ_MS)).getJSONArray("elements");
                        break;
                    } catch (Exception busy) {
                        // Try the next server.
                    }
                }
                if (elements == null) return;
                List<double[][]> ways = new ArrayList<>();
                for (int i = 0; i < elements.length() && ways.size() < 250; i++) {
                    JSONArray geometry = elements.getJSONObject(i).optJSONArray("geometry");
                    if (geometry == null || geometry.length() < 2 || geometry.length() > 2000) continue;
                    double[] wLat = new double[geometry.length()], wLon = new double[geometry.length()];
                    boolean valid = true;
                    for (int k = 0; k < wLat.length && valid; k++) {
                        wLat[k] = geometry.getJSONObject(k).getDouble("lat");
                        wLon[k] = geometry.getJSONObject(k).getDouble("lon");
                        valid = RouteMath.validCoordinate(wLat[k], wLon[k]);
                    }
                    if (valid) ways.add(RouteMath.resample(wLat, wLon, 12));
                }
                roads = ways.toArray(new double[0][][]);
                roadsLat = lat0;
                roadsLon = lon0;
            } catch (Exception ignored) {
                // The minimap simply keeps its previous roads; the route line is unaffected.
            } finally {
                roadsLoading = false;
            }
        });
    }

    private static String maneuverText(Step step) {
        switch (step.type) {
            case "arrive": return "Arrive";
            case "depart": return "Start";
            default:
        }
        String m = step.modifier;
        if (m.equals("uturn")) return "U-turn";
        if (m.equals("left") || m.equals("right")) return "Turn " + m;
        if (m.equals("slight left") || m.equals("slight right")) return "Bear " + m.substring(7);
        if (m.equals("sharp left") || m.equals("sharp right")) return "Sharp " + m.substring(6);
        return "Continue straight";
    }

    private void post(String message) {
        main.post(() -> listener.message(message));
    }

    private static String get(String address) throws Exception {
        return get(address, ROUTE_READ_MS);
    }

    private static String get(String address, int readTimeoutMs) throws Exception {
        if (!RouteMath.isAllowedUrl(address, ALLOWED_HOSTS)) throw new SecurityException("host not allowed");
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(readTimeoutMs);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "LimitlessSightPOC/0.1 (bench test)");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new java.io.IOException("HTTP " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    if (out.size() + read > MAX_RESPONSE_BYTES) throw new java.io.IOException("response too large");
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
