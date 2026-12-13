package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.hackdanel.realcamera.optics.Optics;
import org.junit.jupiter.api.Test;

class LensCharacterTest {
    private static BokehKernel.Shape shape(double spherical, double apodization, double obstruction) {
        return new BokehKernel.Shape(9, true, ImageParams.BOKEH_SMOOTH, 0, spherical, apodization, obstruction);
    }

    @Test
    void underCorrectedLensIsSoftBehindAndNervousInFront() {
        BokehKernel.Shape s = shape(0.8, 0, 0);
        assertTrue(BokehKernel.profile(s, 0.05, false) > BokehKernel.profile(s, 0.95, false), "soft-edged behind");
        assertTrue(BokehKernel.profile(s, 0.95, true) > 1.5 * BokehKernel.profile(s, 0.05, true), "bright rim in front");
        // over-corrected: the other way round
        BokehKernel.Shape o = shape(-0.8, 0, 0);
        assertTrue(BokehKernel.profile(o, 0.95, false) > BokehKernel.profile(o, 0.05, false));
    }

    @Test
    void sphericalAberrationFadesStoppingDown() {
        var lens = new ImageParams.Lens(0, 2, 1, 0, 0, 1, 9, true, 0).withCharacter(new ImageParams.Character(0.8, 0, 0));
        assertEquals(0.8, BokehKernel.Shape.of(lens, 0).spherical(), 1e-9);
        assertEquals(0, BokehKernel.Shape.of(lens, 2).spherical(), 1e-9);
    }

    @Test
    void apodisedDiscsFadeToTheirEdge() {
        BokehKernel.Shape s = shape(0, 1, 0);
        float last = Float.MAX_VALUE;
        for (double e = 0; e <= 1; e += 0.1) {
            float v = BokehKernel.profile(s, e, false);
            assertTrue(v <= last + 1e-6, "falls at " + e);
            last = v;
        }
        assertTrue(BokehKernel.profile(s, 1, false) < 0.15 * BokehKernel.profile(s, 0, false));
    }

    @Test
    void mirrorLensDrawsRings() {
        int w = 96, h = 96, c = 48;
        float[] img = new float[w * h * 3];
        for (int y = c - 1; y <= c; y++) {
            for (int x = c - 1; x <= c; x++) {
                int j = (y * w + x) * 3;
                img[j] = img[j + 1] = img[j + 2] = 30f; // a bright lamp far behind the focus plane
            }
        }
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 1000f);
        var lens = new ImageParams.Lens(0, 8, 1, 0, 0, 1, 9, true, 0).withCharacter(new ImageParams.Character(0, 0, 0.4));
        ImageParams base = ImageParams.neutral();
        ImageParams p = new ImageParams(base.sensor(), new ImageParams.Focus(500, 8, 10, 9), lens, base.motion(),
                base.sun(), base.colour(), base.extras(), base.seed());
        float[] out = ImagePipeline.depthOfField(img, depth, w, h, p);
        float r = (float) (Optics.blurCircleMm(500, 8, 10, 1000) * w / 9 * 0.5);
        assertTrue(r > 10, "disc radius " + r);
        float centre = out[(c * w + c) * 3], ring = out[(c * w + c + (int) (r * 0.75)) * 3];
        assertTrue(ring > 3 * centre, "dark centre: centre " + centre + " ring " + ring);
    }

    @Test
    void axialColourRimsTheBokehDiscs() {
        // a lamp in front of the focus plane: red and blue blur more there, a purple rim around the green disc
        int w = 120, h = 120, c = 60;
        float[] img = new float[w * h * 3];
        int j0 = (c * w + c) * 3;
        img[j0] = img[j0 + 1] = img[j0 + 2] = 200f;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 1.2f);
        ImageParams base = ImageParams.neutral();
        var lens = new ImageParams.Lens(0, 1.8, 1, 0, 0, 1, 9, true, 0).withLoca(0.3);
        ImageParams p = new ImageParams(base.sensor(), new ImageParams.Focus(50, 1.8, 2, 3.6), lens, base.motion(),
                base.sun(), base.colour(), base.extras(), base.seed());
        float[] out = ImagePipeline.depthOfField(img, depth, w, h, p);
        float green = (float) (Optics.blurCircleMm(50, 1.8, 2, 1.2) * w / 3.6 * 0.5);
        int rim = (int) Math.ceil(green + 1.5);
        int j = (c * w + c + rim) * 3;
        assertTrue(out[j] > out[j + 1] * 2 && out[j + 2] > out[j + 1] * 2,
                "purple rim at " + rim + " px: " + out[j] + " " + out[j + 1] + " " + out[j + 2]);
    }

    @Test
    void fieldCurvatureFocusesTheCornersCloser() {
        assertEquals(3, Optics.curvedFocusM(50, 3, 0), 1e-9);
        double edge = Optics.curvedFocusM(50, 3, 0.1);
        assertTrue(edge < 3 && edge > 2, "edge focus " + edge);
        assertTrue(Optics.curvedFocusM(50, 1e6, 0.1) < 100, "infinity focus comes in at the edge");

        // a flat wall in focus: sharp in the middle, blurred at the corners of a curved-field lens
        int w = 200, h = 120;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 3f);
        var flat = new ImageParams.Focus(50, 2, 3, 36);
        var curved = flat.withFieldCurvature(0.15);
        float[] a = ImagePipeline.signedBlurRadius(depth, w, flat, w * 0.3f, 0);
        float[] b = ImagePipeline.signedBlurRadius(depth, w, curved, w * 0.3f, 0);
        int centre = (h / 2) * w + w / 2, corner = 0;
        assertEquals(0, a[corner], 1e-3, "flat field: corner sharp");
        assertTrue(Math.abs(b[centre]) < 0.05f, "curved: centre sharp " + b[centre]);
        // the image of the wall lies 0.15 mm in front of the corners' plane of best focus: a disc of 0.15 / N mm
        double expected = -0.15 / 2 * (w / 36.0) * 0.5;
        assertEquals(expected, b[corner], Math.abs(expected) * 0.15, "curved: the wall lies behind the corners' focus");
    }

    @Test
    void softFocusLensGlowsWideOpenOnly() {
        int w = 120, h = 80;
        int[] img = new int[w * h];
        for (int y = 30; y < 50; y++) for (int x = 50; x < 70; x++) img[y * w + x] = 0xFFFFFF;
        var lens = new ImageParams.Lens(0, 2.8, 1, 0, 0, 1, 6, true, 0).withCharacter(new ImageParams.Character(0, 0, 0, 1));
        ImageParams open = ImageParams.neutral().withLens(lens).withFocus(135, 2.8, 3);
        ImageParams stopped = ImageParams.neutral().withLens(lens).withFocus(135, 5.6, 3);
        int beside = 40 * w + 72;
        int glowOpen = ImagePipeline.develop(img.clone(), null, w, h, open)[beside] & 0xFF;
        int glowStopped = ImagePipeline.develop(img.clone(), null, w, h, stopped)[beside] & 0xFF;
        assertTrue(glowOpen > glowStopped + 5, "glow wide open " + glowOpen + " vs stopped down " + glowStopped);
    }

    @Test
    void stopDownFocusShiftMovesFocusBack() {
        // issue #21: a Helios-like 58 mm f/2 (spherical 0.6) focused wide open at 1.5 m, shot at f/2.8 and f/8
        assertEquals(0, Optics.stopDownFocusShiftMm(0.6, 58, 2, 2), 1e-12, "wide open: no shift");
        assertEquals(0, Optics.stopDownFocusShiftMm(0, 58, 2, 5.6), 1e-12, "a corrected lens does not shift");
        double at28 = Optics.curvedFocusM(58, 1.5, Optics.stopDownFocusShiftMm(0.6, 58, 2, 2.8));
        double at8 = Optics.curvedFocusM(58, 1.5, Optics.stopDownFocusShiftMm(0.6, 58, 2, 8));
        assertTrue(at28 > 1.5 && at8 > at28, "focus moves back as the aperture closes: " + at28 + ", " + at8);
        // a couple of centimetres at f/2.8, about what reviews measure on fast 50s at 1.5 m: less than the depth of field at f/8
        assertTrue(at28 - 1.5 > 0.005 && at28 - 1.5 < 0.06, "shift at f/2.8: " + (at28 - 1.5));
        double[] dof8 = Optics.depthOfFieldM(58, 8, 1.5, 0.03);
        assertTrue(at8 < dof8[1], "at f/8 the shift stays inside the depth of field");
    }

    @Test
    void wornLensShowsDustInsideTheDiscs() {
        // issue #20: clean glass passes everything; a worn lens has dark specks at fixed places of the aperture
        BokehKernel.Shape clean = new BokehKernel.Shape(9, true, ImageParams.BOKEH_SMOOTH, 0, 0, 0, 0, 0, 7);
        BokehKernel.Shape worn = new BokehKernel.Shape(9, true, ImageParams.BOKEH_SMOOTH, 0, 0, 0, 0, 0.8, 7);
        double minClean = 1, minWorn = 1, mean = 0;
        int n = 0;
        for (double y = -1; y <= 1; y += 0.02) {
            for (double x = -1; x <= 1; x += 0.02) {
                if (x * x + y * y > 1) continue;
                minClean = Math.min(minClean, BokehKernel.dust(clean, x, y));
                double d = BokehKernel.dust(worn, x, y);
                minWorn = Math.min(minWorn, d);
                mean += d;
                n++;
            }
        }
        assertEquals(1, minClean, 1e-9);
        assertTrue(minWorn < 0.6, "dark specks: " + minWorn);
        assertTrue(mean / n > 0.85, "but most of the disc stays clear: " + mean / n);
        assertEquals(BokehKernel.dust(worn, 0.3, -0.2), BokehKernel.dust(worn, 0.3, -0.2), 0, "the same pattern every time");
        // the kernel of a worn lens still sums to one, and is no longer symmetric
        BokehKernel.Kernel k = BokehKernel.kernel(worn, 12, false);
        double sum = 0;
        for (float w : k.w()) sum += w;
        assertEquals(1, sum, 1e-4);
        // PCG hash: the shader's rcPcg computes the same unsigned 32-bit value (reference from the PCG paper's constants)
        assertEquals(Integer.toUnsignedLong(BokehKernel.pcg(0)), pcgReference(0));
        assertEquals(Integer.toUnsignedLong(BokehKernel.pcg(123456)), pcgReference(123456));
    }

    private static long pcgReference(long v) {
        long m = 0xFFFFFFFFL;
        long state = (v * 747796405L + 2891336453L) & m;
        long word = (((state >>> ((state >>> 28) + 4)) ^ state) * 277803737L) & m;
        return ((word >>> 22) ^ word) & m;
    }
}
