package app.limitlesssight.poc;

/** Pure geometry and input checks used by {@link NavEngine}; no Android dependencies so they run in JVM tests. */
final class RouteMath {
    static final int MAX_QUERY_LENGTH = 120;
    static final int MAX_ROUTE_POINTS = 20_000;
    private static final double EARTH_RADIUS_M = 6_371_000, METERS_PER_DEGREE = 111_320;

    private RouteMath() {}

    /** Closest point on the polyline segment range [from, to] to the user. */
    static final class Projection {
        final int segment;
        final double meters, along;

        Projection(int segment, double meters, double along) {
            this.segment = segment;
            this.meters = meters;
            this.along = along;
        }
    }

    static double distance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_M * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Initial bearing in degrees clockwise from north, 0 inclusive to 360 exclusive. */
    static float bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2), x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (float) ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360);
    }

    /** Signed angle from heading to target in the range -180 to 180, right positive. */
    static float relativeBearing(float target, float heading) {
        return ((target - heading) % 360f + 540f) % 360f - 180f;
    }

    static float normalize(float degrees) {
        return (degrees % 360f + 360f) % 360f;
    }

    /**
     * New compass correction from one GPS course sample, or NaN when the sample is rejected.
     * Samples where the corrected camera heading is more than 50 degrees from the course are
     * treated as the user looking aside, unless this is the first sample (nothing learned yet).
     */
    static float learnCompassOffset(float offset, float course, float rawHeading, boolean first) {
        float error = relativeBearing(course, normalize(rawHeading + offset));
        if (!first && Math.abs(error) > COMPASS_GLANCE_DEG) return Float.NaN;
        return first ? error + offset : offset + COMPASS_GAIN * error;
    }

    static final float COMPASS_GLANCE_DEG = 50, COMPASS_GAIN = 0.2f;

    static double[] cumulative(double[] lat, double[] lon) {
        double[] cumulative = new double[lat.length];
        for (int i = 1; i < lat.length; i++) {
            cumulative[i] = cumulative[i - 1] + distance(lat[i - 1], lon[i - 1], lat[i], lon[i]);
        }
        return cumulative;
    }

    static boolean validCoordinate(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }

    static Projection project(double[] lat, double[] lon, double[] cumulative, double pLat, double pLon, int from, int to) {
        double cosLat = Math.cos(Math.toRadians(pLat));
        double bestMeters = Double.MAX_VALUE, bestAlong = 0;
        int best = Math.max(0, from);
        int last = Math.min(lat.length - 2, to);
        for (int i = Math.max(0, from); i <= last; i++) {
            double ax = (lon[i] - pLon) * cosLat, ay = lat[i] - pLat;
            double bx = (lon[i + 1] - pLon) * cosLat, by = lat[i + 1] - pLat;
            double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
            double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
            double meters = Math.hypot(ax + t * dx, ay + t * dy) * METERS_PER_DEGREE;
            if (meters < bestMeters) {
                bestMeters = meters;
                best = i;
                bestAlong = cumulative[i] + t * (cumulative[i + 1] - cumulative[i]);
            }
        }
        return new Projection(best, bestMeters, bestAlong);
    }

    /**
     * Like {@link #project} but, when the user is moving, prefers route segments that point the way they travel.
     * This keeps progress on the right branch at hairpins, flyovers and parallel roads. A segment against the
     * course of travel costs {@link #WRONG_WAY_PENALTY_M} extra metres.
     */
    static Projection projectDirected(double[] lat, double[] lon, double[] cumulative, double pLat, double pLon,
            int from, int to, float courseDeg, float speedMps) {
        if (Float.isNaN(courseDeg) || speedMps < MIN_COURSE_SPEED_MPS) {
            return project(lat, lon, cumulative, pLat, pLon, from, to);
        }
        double cosLat = Math.cos(Math.toRadians(pLat));
        double bestCost = Double.MAX_VALUE, bestMeters = 0, bestAlong = 0;
        int best = Math.max(0, from);
        int last = Math.min(lat.length - 2, to);
        for (int i = Math.max(0, from); i <= last; i++) {
            Projection p = project(lat, lon, cumulative, pLat, pLon, i, i);
            float segment = bearing(lat[i], lon[i], lat[i + 1], lon[i + 1]);
            double cost = p.meters + (Math.abs(relativeBearing(segment, courseDeg)) > 100 ? WRONG_WAY_PENALTY_M : 0);
            if (cost < bestCost) {
                bestCost = cost;
                best = i;
                bestMeters = p.meters;
                bestAlong = p.along;
            }
        }
        return new Projection(best, bestMeters, bestAlong);
    }

    /** Point at a distance along the polyline (clamped to its ends) as {lat, lon}. */
    static double[] pointAt(double[] lat, double[] lon, double[] cumulative, double dist) {
        int last = lat.length - 1;
        if (dist <= 0) return new double[]{lat[0], lon[0]};
        if (dist >= cumulative[last]) return new double[]{lat[last], lon[last]};
        int i = 0;
        while (i < last - 1 && cumulative[i + 1] < dist) i++;
        double span = cumulative[i + 1] - cumulative[i];
        double t = span <= 0 ? 0 : (dist - cumulative[i]) / span;
        return new double[]{lat[i] + t * (lat[i + 1] - lat[i]), lon[i] + t * (lon[i + 1] - lon[i])};
    }

    /** The part of the route between two distances along it, as {lats, lons}; always at least two points. */
    static double[][] slice(double[] lat, double[] lon, double[] cumulative, double fromAlong, double toAlong) {
        double total = cumulative[cumulative.length - 1];
        double from = Math.max(0, Math.min(fromAlong, total)), to = Math.max(from, Math.min(toAlong, total));
        java.util.ArrayList<double[]> points = new java.util.ArrayList<>();
        points.add(pointAt(lat, lon, cumulative, from));
        for (int i = 0; i < lat.length; i++) {
            if (cumulative[i] > from && cumulative[i] < to) points.add(new double[]{lat[i], lon[i]});
        }
        points.add(pointAt(lat, lon, cumulative, to));
        double[][] out = new double[2][points.size()];
        for (int i = 0; i < points.size(); i++) {
            out[0][i] = points.get(i)[0];
            out[1][i] = points.get(i)[1];
        }
        return out;
    }

    /** Adds points so no two neighbours are further apart than maxStep metres; long segments cannot vanish from a small map. */
    static double[][] resample(double[] lat, double[] lon, double maxStep) {
        java.util.ArrayList<double[]> points = new java.util.ArrayList<>();
        for (int i = 0; i < lat.length; i++) {
            if (i > 0) {
                int pieces = (int) Math.ceil(distance(lat[i - 1], lon[i - 1], lat[i], lon[i]) / maxStep);
                for (int k = 1; k < pieces; k++) {
                    double t = k / (double) pieces;
                    points.add(new double[]{lat[i - 1] + t * (lat[i] - lat[i - 1]), lon[i - 1] + t * (lon[i] - lon[i - 1])});
                }
            }
            points.add(new double[]{lat[i], lon[i]});
        }
        double[][] out = new double[2][points.size()];
        for (int i = 0; i < points.size(); i++) {
            out[0][i] = points.get(i)[0];
            out[1][i] = points.get(i)[1];
        }
        return out;
    }

    /**
     * One fix is evidence of being off the route when it is further away than GPS noise explains, or when the user
     * is moving fast enough for the course to be reliable, is clearly heading away from the route direction and is
     * already more than the GPS error from it.
     */
    static boolean offRouteEvidence(double meters, double accuracyM, float speedMps, float courseDiffDeg) {
        double noise = Math.max(8, Math.min(accuracyM, 40));
        if (meters > Math.max(OFF_ROUTE_MIN_M, 1.3 * noise)) return true;
        return speedMps >= 2.5f && Math.abs(courseDiffDeg) > 70 && meters > noise;
    }

    static final double OFF_ROUTE_MIN_M = 18;

    /** Limits how far progress along the route may advance between two fixes; a bad fix cannot teleport the user. */
    static double limitAdvance(double previousAlong, double newAlong, double seconds, float speedMps) {
        double allowed = Math.max(speedMps, MIN_ALLOWED_SPEED_MPS) * Math.max(seconds, 0.5) * 2 + ADVANCE_SLACK_M;
        return Math.min(newAlong, previousAlong + allowed);
    }

    static final double WRONG_WAY_PENALTY_M = 25, ADVANCE_SLACK_M = 15, MIN_ALLOWED_SPEED_MPS = 3;
    static final float MIN_COURSE_SPEED_MPS = 1.0f;

    /**
     * Cleans a typed destination: trims, collapses whitespace, drops control characters and limits length.
     * Returns null when nothing usable is left.
     */
    static String sanitizeQuery(String raw) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < raw.length() && out.length() < MAX_QUERY_LENGTH; i++) {
            char c = raw.charAt(i);
            if (Character.isISOControl(c)) continue;
            if (Character.isWhitespace(c)) {
                space = out.length() > 0;
                continue;
            }
            if (space) {
                out.append(' ');
                space = false;
                if (out.length() >= MAX_QUERY_LENGTH) break;
            }
            out.append(c);
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** True only for https URLs on one of the allowed hosts, with no embedded credentials. */
    static boolean isAllowedUrl(String url, String... hosts) {
        try {
            java.net.URI uri = new java.net.URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getHost() == null) return false;
            for (String host : hosts) {
                if (host.equalsIgnoreCase(uri.getHost())) return true;
            }
            return false;
        } catch (java.net.URISyntaxException error) {
            return false;
        }
    }
}
