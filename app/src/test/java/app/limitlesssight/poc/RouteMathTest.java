package app.limitlesssight.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RouteMathTest {
    private static final double DELTA = 0.5;

    @Test public void compassOffsetIsLearnedAndGlancesAreIgnored() {
        float first = RouteMath.learnCompassOffset(0, 90, 60, true);
        assertEquals(30f, first, 0.01f);
        // Looking 80 degrees aside is rejected
        assertTrue(Float.isNaN(RouteMath.learnCompassOffset(first, 90, 140, false)));
        // A small disagreement nudges the offset slowly, across the 0/360 wrap
        float next = RouteMath.learnCompassOffset(30f, 5, 340, false);
        assertEquals(30f + 0.2f * -5f, next, 0.01f);
    }

    @Test public void longSegmentsAreSlicedAndResampledSoTheMinimapKeepsPoints() {
        // One 1.1 km straight segment: the old vertex-only minimap had a single point near the user
        double[] lat = {12.0, 12.01}, lon = {77.0, 77.0};
        double[] cum = RouteMath.cumulative(lat, lon);
        double[][] ahead = RouteMath.slice(lat, lon, cum, 500, 620);
        double[][] dense = RouteMath.resample(ahead[0], ahead[1], 10);
        assertTrue("points=" + dense[0].length, dense[0].length >= 12);
        assertEquals(RouteMath.distance(dense[0][0], dense[1][0], dense[0][dense[0].length - 1], dense[1][dense[0].length - 1]), 120, 1.5);
        for (int i = 1; i < dense[0].length; i++) {
            assertTrue(RouteMath.distance(dense[0][i - 1], dense[1][i - 1], dense[0][i], dense[1][i]) <= 10.5);
        }
        double[] end = RouteMath.pointAt(lat, lon, cum, 99_999);
        assertEquals(12.01, end[0], 1e-9);
    }

    @Test public void offRouteIsDetectedQuicklyForVehiclesButNotFromGpsNoise() {
        // Noisy fix 17 m away with 15 m accuracy while on course: not off route
        assertFalse(RouteMath.offRouteEvidence(17, 15, 8f, 10f));
        // Good fix 20 m away: off route
        assertTrue(RouteMath.offRouteEvidence(20, 5, 8f, 10f));
        // Driving away from the route direction after a missed turn, only 12 m away with good GPS
        assertTrue(RouteMath.offRouteEvidence(12, 5, 8f, 110f));
        // Same heading change at walking pace is ignored (course is unreliable when slow)
        assertFalse(RouteMath.offRouteEvidence(12, 5, 1f, 110f));
        // Poor accuracy never causes a reroute on a small distance
        assertFalse(RouteMath.offRouteEvidence(25, 40, 8f, 120f));
    }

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

    @Test public void directedProjectionPicksTheBranchYouTravelOn() {
        // A hairpin: north along lon 77.0, then south along lon 77.00005 (about 5 m apart).
        double[] lat = {12.000, 12.001, 12.002, 12.001, 12.000};
        double[] lon = {77.0, 77.0, 77.0, 77.00005, 77.00005};
        double[] cum = RouteMath.cumulative(lat, lon);
        // Standing on the outbound leg but heading south: the return leg is the right match.
        RouteMath.Projection south = RouteMath.projectDirected(lat, lon, cum, 12.0005, 77.0, 0, 3, 180f, 3f);
        assertEquals(3, south.segment);
        // Heading north on the same spot: stay on the outbound leg.
        assertEquals(0, RouteMath.projectDirected(lat, lon, cum, 12.0005, 77.0, 0, 3, 0f, 3f).segment);
        // Too slow to trust the course: nearest segment wins.
        assertEquals(0, RouteMath.projectDirected(lat, lon, cum, 12.0005, 77.0, 0, 3, 180f, 0.2f).segment);
    }

    @Test public void advanceIsLimitedByTravelSpeed() {
        // Walking at 1.4 m/s for 1 s may advance about 2*3*1 + 15 = 21 m at most.
        assertEquals(121, RouteMath.limitAdvance(100, 500, 1, 1.4f), 1e-6);
        assertEquals(105, RouteMath.limitAdvance(100, 105, 1, 1.4f), 1e-6);
        // Backwards fixes are not clamped here; the caller keeps progress monotonic.
        assertEquals(90, RouteMath.limitAdvance(100, 90, 1, 1.4f), 1e-6);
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
