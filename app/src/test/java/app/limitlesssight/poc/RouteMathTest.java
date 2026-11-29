package app.limitlesssight.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RouteMathTest {
    private static final double DELTA = 0.5;

    @Test public void distanceMatchesKnownDegreeLength() {
        // One degree of latitude is about 111.2 km.
        assertEquals(111_195, RouteMath.distance(12, 77, 13, 77), 100);
        assertEquals(0, RouteMath.distance(12.9, 77.6, 12.9, 77.6), 1e-6);
    }

    @Test public void bearingCardinalDirections() {
        assertEquals(0, RouteMath.bearing(12, 77, 13, 77), DELTA);
        assertEquals(90, RouteMath.bearing(12, 77, 12, 78), DELTA);
        assertEquals(180, RouteMath.bearing(13, 77, 12, 77), DELTA);
        assertEquals(270, RouteMath.bearing(12, 78, 12, 77), DELTA);
    }

    @Test public void relativeBearingWrapsAroundNorth() {
        assertEquals(20, RouteMath.relativeBearing(10, 350), 1e-4);
        assertEquals(-20, RouteMath.relativeBearing(350, 10), 1e-4);
        assertEquals(-90, RouteMath.relativeBearing(0, 90), 1e-4);
        assertEquals(0, RouteMath.relativeBearing(123, 123), 1e-4);
        float opposite = Math.abs(RouteMath.relativeBearing(180, 0));
        assertEquals(180, opposite, 1e-4);
    }

    @Test public void projectionFindsNearestSegmentAndDistanceAlong() {
        // Straight north-south line, about 111 m per 0.001 degree.
        double[] lat = {12.000, 12.001, 12.002};
        double[] lon = {77.0, 77.0, 77.0};
        double[] cum = RouteMath.cumulative(lat, lon);
        // 20 m east of the second segment, halfway along it.
        RouteMath.Projection p = RouteMath.project(lat, lon, cum, 12.0015, 77.0 + 20 / 108_900.0, 0, 1);
        assertEquals(1, p.segment);
        assertEquals(20, p.meters, 1.5);
        assertEquals(cum[1] + (cum[2] - cum[1]) / 2, p.along, 1.5);
    }

    @Test public void projectionClampsBeforeStartAndAfterEnd() {
        double[] lat = {12.000, 12.001};
        double[] lon = {77.0, 77.0};
        double[] cum = RouteMath.cumulative(lat, lon);
        assertEquals(0, RouteMath.project(lat, lon, cum, 11.999, 77.0, 0, 0).along, 1e-6);
        assertEquals(cum[1], RouteMath.project(lat, lon, cum, 12.002, 77.0, 0, 0).along, 1e-6);
    }

    @Test public void coordinateValidation() {
        assertTrue(RouteMath.validCoordinate(12.97, 77.59));
        assertFalse(RouteMath.validCoordinate(91, 0));
        assertFalse(RouteMath.validCoordinate(0, -181));
        assertFalse(RouteMath.validCoordinate(Double.NaN, 0));
        assertFalse(RouteMath.validCoordinate(0, Double.POSITIVE_INFINITY));
    }

    @Test public void queryIsTrimmedCollapsedAndBounded() {
        assertEquals("KR Puram metro", RouteMath.sanitizeQuery("  KR\t Puram \n metro  "));
        assertEquals("ab", RouteMath.sanitizeQuery("a\u0000b"));
        assertNull(RouteMath.sanitizeQuery("   \n\t "));
        assertNull(RouteMath.sanitizeQuery(null));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 500; i++) longText.append('x');
        assertEquals(RouteMath.MAX_QUERY_LENGTH, RouteMath.sanitizeQuery(longText.toString()).length());
    }

    @Test public void onlyAllowedHttpsHostsPass() {
        String[] hosts = {"nominatim.openstreetmap.org", "routing.openstreetmap.de"};
        assertTrue(RouteMath.isAllowedUrl("https://nominatim.openstreetmap.org/search?q=x", hosts));
        assertFalse(RouteMath.isAllowedUrl("http://nominatim.openstreetmap.org/search", hosts));
        assertFalse(RouteMath.isAllowedUrl("https://evil.example.com/search", hosts));
        assertFalse(RouteMath.isAllowedUrl("https://nominatim.openstreetmap.org.evil.com/", hosts));
        assertFalse(RouteMath.isAllowedUrl("https://user:pw@nominatim.openstreetmap.org/", hosts));
        assertFalse(RouteMath.isAllowedUrl("not a url", hosts));
        assertFalse(RouteMath.isAllowedUrl("file:///etc/passwd", hosts));
    }
}
