package dev.hackdanel.realcamera.optics;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SeriesPlanTest {
    @Test
    void focusStepsAreEvenInDioptresAndEndAtInfinity() {
        double h = 20; // hyperfocal distance, m
        double a = SeriesPlan.nextFocusM(2, 5, h), b = SeriesPlan.nextFocusM(a, 5, h);
        assertEquals(1 / 2.0 - 1 / a, 1 / a - 1 / b, 1e-9, "equal steps in 1/distance");
        assertTrue(a > 2 && b > a);
        assertTrue(SeriesPlan.nextFocusM(19.9, 5, h) <= 0, "past the hyperfocal distance the series is done");
    }

    @Test
    void paceFollowsBurstExposureAndCard() {
        assertEquals(1 / 6.0, SeriesPlan.waitS(20, 0, 0, 10, 5), 1e-9, "capped at 6 frames/s");
        assertEquals(0.5, SeriesPlan.waitS(3, 0.5, 0, 10, 5), 1e-9, "never faster than the exposure");
        assertEquals(1.0, SeriesPlan.waitS(10, 0, 14, 10, 5), 1e-9, "full buffer: (14 - 10 + 1) frames at 5 per second");
    }
}
