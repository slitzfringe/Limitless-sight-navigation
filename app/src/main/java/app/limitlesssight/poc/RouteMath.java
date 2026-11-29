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
