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
        var r = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40));
        assertEquals(1 / 9.0, r.power(), 1e-6);
        assertEquals(1, r.at1m() / 9, 1e-6, "correct exposure at the subject");
        assertEquals(12, r.emittedGn(), 1e-6);
        assertEquals(1, r.top());
    }

    @Test
    void farSubjectGetsFullPowerAndIsUnderexposed() {
        var r = FlashExposure.solve(setup(18, 1 / 125.0, 1 / 200.0, false, -40));
        assertEquals(1, r.power());
        assertEquals(0.25, r.at1m() / (18 * 18), 1e-6, "twice the reach: two stops under");
    }

    @Test
    void closeSubjectStopsAtMinimumPower() {
        var r = FlashExposure.solve(new FlashExposure.Setup(60, 400, 1.4, 0.5, 1 / 60.0, 1 / 200.0, false, 0, 0, -40));
        assertEquals(FlashExposure.MIN_POWER, r.power());
        assertTrue(r.at1m() / 0.25 > 1, "overexposed at the minimum power");
    }

    @Test
    void isoAndFiltersScaleTheReach() {
        var base = FlashExposure.solve(setup(12, 1 / 125.0, 1 / 200.0, false, -40));
        var iso = FlashExposure.solve(new FlashExposure.Setup(36, 400, 4, 12, 1 / 125.0, 1 / 200.0, false, 0, 0, -40));
        var nd = FlashExposure.solve(new FlashExposure.Setup(36, 100, 4, 12, 1 / 125.0, 1 / 200.0, false, 1, 0, -40));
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
        var byDistance = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40));
        var byPreflash = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40), wall(3, 1, 10, 0));
        // the same, less what the room (the wall fills the view) sends back
        assertEquals(byDistance.power(), byPreflash.power(), byDistance.power() * 0.1);
        assertTrue(byPreflash.bounce() > 0 && byPreflash.power() < byDistance.power());
    }

    @Test
    void preflashReadsReflectanceLikeARealMeter() {
        var white = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40), wall(3, 2, 10, 0));
        var dark = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40), wall(3, 0.5, 10, 0));
        // and a white room sends a little more back
        assertEquals(4, dark.power() / white.power(), 0.4, "a white wall gets two stops less than a dark one");
    }

    @Test
    void skyReturnsNothingAndFarBackgroundBarelyMatters() {
        var sky = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40), wall(3, 1, 0, 10));
        var byDistance = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40));
        assertEquals(byDistance.power(), sky.power(), 1e-9, "only sky: back to the focus distance");
        // a subject at 3 m before a background at 30 m (a plain average fired twice the power: a stop over)
        double[] dist = {3, 3, 30, 30}, r = {1, 1, 1, 1}, cos = {1, 1, 1, 1}, w = {1, 1, 1, 1};
        var mixed = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40),
                new FlashExposure.Preflash(dist, r, cos, w));
        assertEquals(byDistance.power(), mixed.power(), byDistance.power() * 0.05, "the subject is exposed, not the average");
    }

    @Test
    void smallSubjectBeforeFarBackgroundIsNotBurntOut() {
        // 2 of 54 cells on a person at 5 m, the rest a hillside at 40 m
        int n = 54;
        double[] dist = new double[n], r = new double[n], cos = new double[n], w = new double[n];
        for (int i = 0; i < n; i++) {
            dist[i] = i < 2 ? 5 : 40;
            r[i] = 1;
            cos[i] = 1;
            w[i] = 1;
        }
        var byDistance = FlashExposure.solve(setup(5, 1 / 125.0, 1 / 200.0, false, -40));
        var pre = FlashExposure.solve(setup(5, 1 / 125.0, 1 / 200.0, false, -40), new FlashExposure.Preflash(dist, r, cos, w));
        double overEv = Math.log(pre.power() / byDistance.power()) / Math.log(2);
        assertTrue(Math.abs(overEv) < 0.3, "subject off by " + overEv + " EV");
    }

    @Test
    void blockAtTheLensDoesNotDarkenTheSubject() {
        double[] dist = {2, 2, 2, 2, 0.5}, r = {1, 1, 1, 1, 1}, cos = {1, 1, 1, 1, 0.8}, w = {1, 1, 1, 1, 1};
        var byDistance = FlashExposure.solve(setup(2, 1 / 125.0, 1 / 200.0, false, -40));
        var pre = FlashExposure.solve(setup(2, 1 / 125.0, 1 / 200.0, false, -40), new FlashExposure.Preflash(dist, r, cos, w));
        assertTrue(pre.power() > byDistance.power() * 0.8, "a near corner is capped, not averaged in");
    }

    @Test
    void focusedAtInfinityFallsBackToTheAverage() {
        double[] dist = {3, 3, 30, 30}, r = {1, 1, 1, 1}, cos = {1, 1, 1, 1}, w = {1, 1, 1, 1};
        var pre = FlashExposure.solve(setup(1e9, 1 / 125.0, 1 / 200.0, false, -40), new FlashExposure.Preflash(dist, r, cos, w));
        var at3 = FlashExposure.solve(setup(3, 1 / 125.0, 1 / 200.0, false, -40));
        assertTrue(pre.power() > at3.power() * 1.7, "no distance to go by: the average, like a camera without it");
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
    void flashAddsWhatTheAmbientLeavesMissing() {
        assertEquals(1, FlashExposure.balance(0), 1e-9, "dark: the flash is the main light");
        assertEquals(0.75, FlashExposure.balance(0.25), 1e-9, "two stops under: the flash gives the rest");
        assertEquals(0.5, FlashExposure.balance(1), 1e-9, "ambient right: a fill a stop under");
        assertEquals(0.5, FlashExposure.balance(4), 1e-9);
        double prev = 2;
        for (double a = 0; a <= 1.001; a += 0.05) {
            double t = FlashExposure.balance(a);
            assertTrue(t + a >= 0.99 && t + a <= 1.51, "subject total at ambient " + a + ": " + (t + a));
            assertTrue(Math.abs(t - prev) < 0.1 || prev == 2, "no step at " + a);
            prev = t;
        }
    }

    @Test
    void ambientExposureLowersTheFlash() {
        var dark = FlashExposure.solve(setup(3, 1 / 60.0, 1 / 200.0, false, -40));
        var lit = FlashExposure.solve(setup(3, 1 / 60.0, 1 / 200.0, false, 0));
        assertEquals(0.5, lit.power() / dark.power(), 1e-6, "the ambient is already right: fill");
        assertTrue(dark.share() > 0.99 && Math.abs(lit.share() - 1 / 3.0) < 1e-6, "flash share " + lit.share());
    }

    @Test
    void zoomHeadReachesFartherOnLongerLenses() {
        // Canon EL-5 class: GN 60 at 200 mm, about 36 at 35 mm and 28 at 24 mm
        assertEquals(60, FlashExposure.gnAtZoom(60, 24, 200, 200), 1e-9);
        assertEquals(36, FlashExposure.gnAtZoom(60, 24, 200, 35), 2);
        assertEquals(31, FlashExposure.gnAtZoom(60, 24, 200, 24), 3);
        assertEquals(FlashExposure.gnAtZoom(60, 24, 200, 24), FlashExposure.gnAtZoom(60, 24, 200, 14), 1e-9,
                "wider than the head: it stays at its widest");
        assertEquals(60, FlashExposure.gnAtZoom(60, 24, 200, 600), 1e-9);
    }

    @Test
    void beamCoversTheFrameOfItsZoom() {
        for (double z : new double[]{24, 35, 105}) {
            double corner = Math.atan(21.63 / z);
            assertEquals(1, FlashExposure.cone(1, z), 1e-9);
            double atCorner = FlashExposure.cone(Math.cos(corner), z);
            assertTrue(atCorner > 0.8 && atCorner < 1, z + " mm corner " + atCorner);
            assertEquals(0.04, FlashExposure.cone(Math.cos(Math.min(1.5, corner * 2)), z), 1e-6, "spill only");
        }
        assertTrue(FlashExposure.beamSolidAngle(24) > FlashExposure.beamSolidAngle(105) * 4);
    }

    @Test
    void roomBounceOnlyIndoors() {
        int n = 54;
        double[] room = new double[n], open = new double[n], white = new double[n], refl = new double[n];
        java.util.Arrays.fill(refl, 1);
        for (int i = 0; i < n; i++) {
            room[i] = 3;
            open[i] = i < 10 ? 3 : 0; // ground ahead, sky above
        }
        double grey = FlashExposure.bounce(room, refl, 35);
        assertTrue(grey > 0.002 && grey < 0.01, "grey room 3 m: about 1/200 of the flash at 1 m, " + grey);
        assertTrue(FlashExposure.bounce(open, refl, 35) < grey / 4, "outdoors almost nothing comes back");
        java.util.Arrays.fill(white, 2.8);
        assertTrue(FlashExposure.bounce(room, white, 35) > grey * 5, "a white room bounces much more");
        assertEquals(0, FlashExposure.bounce(new double[n], refl, 35), "only sky");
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
