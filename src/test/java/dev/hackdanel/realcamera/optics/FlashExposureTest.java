package dev.hackdanel.realcamera.optics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FlashExposureTest {
    private static FlashExposure.Setup setup(double d, double seconds, double sync, boolean hss, double ev) {
        return new FlashExposure.Setup(36, 100, 4, d, seconds, sync, hss, 0, 0, ev);
    }

    @Test
    void ttlExposesTheSubjectRight() {
        // GN 36 at f/4 reaches 9 m at full power: at 3 m TTL fires 1/9
        var r = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4));
        assertEquals(1 / 9.0, r.power(), 1e-6);
        assertEquals(1, r.at1m() / 9, 1e-6, "correct exposure at the subject");
        assertEquals(12, r.emittedGn(), 1e-6);
        assertEquals(1, r.top());
    }

    @Test
    void farSubjectGetsFullPowerAndIsUnderexposed() {
        var r = FlashExposure.solve(setup(18, 1 / 125.0, 1 / 200.0, false, 4));
        assertEquals(1, r.power());
        assertEquals(0.25, r.at1m() / (18 * 18), 1e-6, "twice the reach: two stops under");
    }

    @Test
    void closeSubjectStopsAtMinimumPower() {
        var r = FlashExposure.solve(new FlashExposure.Setup(60, 400, 1.4, 0.5, 1 / 60.0, 1 / 200.0, false, 0, 0, 4));
        assertEquals(FlashExposure.MIN_POWER, r.power());
        assertTrue(r.at1m() / 0.25 > 1, "overexposed at the minimum power");
    }

    @Test
    void isoAndFiltersScaleTheReach() {
        var base = FlashExposure.solve(setup(12, 1 / 125.0, 1 / 200.0, false, 4));
        var iso = FlashExposure.solve(new FlashExposure.Setup(36, 400, 4, 12, 1 / 125.0, 1 / 200.0, false, 0, 0, 4));
        var nd = FlashExposure.solve(new FlashExposure.Setup(36, 100, 4, 12, 1 / 125.0, 1 / 200.0, false, 1, 0, 4));
        assertEquals(1, base.power());
        assertTrue(iso.power() < 1 && Math.abs(iso.at1m() / 144 - 1) < 1e-6, "ISO 400 doubles the reach");
        assertEquals(base.at1m() / 2, nd.at1m(), 1e-9, "one stop of filter costs one stop of flash");
    }

    private static FlashExposure.Preflash wall(double d, double refl, int n, int sky) {
        double[] dist = new double[n + sky], r = new double[n + sky], cos = new double[n + sky], w = new double[n + sky];
        for (int i = 0; i < n; i++) {
            dist[i] = d;
            r[i] = refl;
            cos[i] = 1;
            w[i] = 1;
        }
        return new FlashExposure.Preflash(dist, r, cos, w);
    }

    @Test
    void preflashOfAnAverageWallMatchesTheDistance() {
        var byDistance = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4));
        var byPreflash = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4), wall(3, 1, 10, 0));
        assertEquals(byDistance.power(), byPreflash.power(), 1e-9);
    }

    @Test
    void preflashReadsReflectanceLikeARealMeter() {
        var white = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4), wall(3, 2, 10, 0));
        var dark = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4), wall(3, 0.5, 10, 0));
        assertEquals(4, dark.power() / white.power(), 1e-9, "a white wall gets two stops less than a dark one");
    }

    @Test
    void skyReturnsNothingAndFarBackgroundRaisesThePower() {
        var sky = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4), wall(3, 1, 0, 10));
        var byDistance = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4));
        assertEquals(byDistance.power(), sky.power(), 1e-9, "only sky: back to the focus distance");
        double[] dist = {3, 3, 30, 30}, r = {1, 1, 1, 1}, cos = {1, 1, 1, 1}, w = {1, 1, 1, 1};
        var mixed = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, 4),
                new FlashExposure.Preflash(dist, r, cos, w));
        assertTrue(mixed.power() > byDistance.power() * 1.9, "the far half barely returns light: TTL fires more");
    }

    @Test
    void highSpeedSyncCostsLight() {
        assertEquals(1, FlashExposure.hssEfficiency(1 / 250.0, 1 / 250.0, true));
        assertEquals(FlashExposure.HSS_ENTRY / 2, FlashExposure.hssEfficiency(1 / 500.0, 1 / 250.0, true), 1e-9);
        assertEquals(1, FlashExposure.hssEfficiency(1 / 2000.0, 0, true), "leaf shutter: no HSS needed");
        assertEquals(1, FlashExposure.hssEfficiency(1 / 2000.0, 1 / 250.0, false));
    }

    @Test
    void curtainShadesAboveSyncWithoutHss() {
        assertEquals(0.5, FlashExposure.curtainTop(1 / 500.0, 1 / 250.0, false), 1e-9);
        assertEquals(1, FlashExposure.curtainTop(1 / 500.0, 1 / 250.0, true));
        assertEquals(1, FlashExposure.curtainTop(1 / 4000.0, 0, false), "leaf shutter");
        assertEquals(1, FlashExposure.curtainTop(1 / 125.0, 1 / 250.0, false));
    }

    @Test
    void fillShareChangesGradually() {
        assertEquals(1, FlashExposure.fillShare(5));
        assertEquals(0.5, FlashExposure.fillShare(14));
        assertEquals(Math.pow(2, -0.5), FlashExposure.fillShare(10), 1e-9, "half a stop where the old switch was");
        double prev = 1;
        for (double ev = 8; ev <= 12; ev += 0.25) {
            double s = FlashExposure.fillShare(ev);
            assertTrue(s <= prev && prev - s < 0.1, "no step at EV " + ev);
            prev = s;
        }
    }

    @Test
    void autoFiresBelowTheHandheldSpeed() {
        double limit = Optics.handheldLimit(50, 0); // 1/50
        assertTrue(FlashExposure.autoFires(1 / 30.0, limit));
        assertFalse(FlashExposure.autoFires(1 / 60.0, limit));
        assertFalse(FlashExposure.autoFires(1 / 50.0, limit));
        assertFalse(FlashExposure.autoFires(1 / 30.0, Optics.handheldLimit(50, 3)), "stabiliser holds 1/30");
    }
}
