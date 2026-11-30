package dev.hackdanel.realcamera.optics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class AfPointsTest {
    private static final AfPoints DIAMOND = new AfPoints(List.of(1, 3, 3, 3, 1), 0.48f, 0.3f);

    @Test
    void layoutHasTheNamedNumberOfPointsInsideItsCoverage() {
        assertEquals(11, DIAMOND.all().size());
        assertTrue(DIAMOND.all().stream().allMatch(p -> Math.abs(p.u()) <= 0.4801 && Math.abs(p.v()) <= 0.3001));
        assertEquals(List.of(new AfPoints.Point(0, 0)), new AfPoints(List.of(1), 0, 0).all());
    }

    @Test
    void selectedPointSnapsAndStepsAlongArrows() {
        AfPoints.Point centre = DIAMOND.nearest(0.05, 0.02);
        assertEquals(0, centre.u(), 1e-6);
        assertEquals(0, centre.v(), 1e-6);
        AfPoints.Point right = DIAMOND.step(0, 0, 1, 0);
        assertEquals(0.48, right.u(), 1e-6);
        assertEquals(0, right.v(), 1e-6);
        assertEquals(right, DIAMOND.step(right.u(), right.v(), 1, 0), "stays at the edge");
        assertEquals(0.15, DIAMOND.step(0, 0, 0, 1).v(), 1e-6);
    }

    @Test
    void onlyPointsOnTheSubjectSeeIt() {
        // a subject right of the AF area
        assertNull(AfPoints.on(DIAMOND.all(), 0.6, -0.5, 0.9, 0.5, 0.75, 0.3));
        // one reaching into it: the point on it nearest to the face
        AfPoints.Point p = AfPoints.on(DIAMOND.all(), 0.4, -0.5, 0.9, 0.5, 0.65, 0.14);
        assertNotNull(p);
        assertEquals(0.48, p.u(), 1e-6);
        assertEquals(0.15, p.v(), 1e-6);
    }

    @Test
    void zoneIsACentralCluster() {
        List<AfPoints.Point> zone = AfPoints.DEFAULT.zone();
        assertTrue(zone.size() > 1 && zone.size() < AfPoints.DEFAULT.all().size());
        assertTrue(zone.stream().allMatch(q -> Math.abs(q.u()) < 0.25));
    }
}
