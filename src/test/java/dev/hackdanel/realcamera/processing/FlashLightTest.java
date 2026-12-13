package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FlashLightTest {
    /** Camera at the origin looking along +z, right +x, up +y, 90° x ~67° field. */
    private static final VoxelLight.View VIEW = new VoxelLight.View(0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 1, 1, 0.66);
    private static final double[] AXIS = {0, 0, 1};

    @Test
    void wallFacingTheCameraGetsInverseSquare() {
        int w = 41, h = 27;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 3f); // a wall 3 m ahead
        float[] e = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 9, null);
        int centre = 13 * w + 20;
        assertEquals(1, e[centre], 0.01, "1/d² on the axis");
        // towards the edge: farther, at a slant and off the beam
        assertTrue(e[13 * w + 1] < e[centre] * 0.5, "edge " + e[13 * w + 1]);
    }

    @Test
    void grazingFloorGetsLessThanAWallAtTheSameDistance() {
        int w = 41, h = 27;
        // flash 1.5 m above a floor; a pixel low in the frame sees the floor at a slant
        double[] pos = {0, 0, 0};
        float[] floor = new float[w * h], wall = new float[w * h];
        for (int y = 0; y < h; y++) {
            double v = 1 - (y + 0.5) * 2 / h;
            for (int x = 0; x < w; x++) {
                // floor at y = -1.5: depth along z where the ray hits it
                floor[y * w + x] = v < 0 ? (float) (1.5 / (-v * 0.66)) : 9_999f;
                wall[y * w + x] = floor[y * w + x];
            }
        }
        float[] onFloor = FlashLight.perPixel(floor, w, h, VIEW, pos, AXIS, 9, null);
        int i = 24 * w + 20; // low in the frame
        double d = floor[i];
        double facing = 9 / (d * d + 2.25); // what a surface facing the flash would get there (on the axis cone ~1)
        assertTrue(onFloor[i] < facing * 0.75, "grazing light " + onFloor[i] + " vs facing " + facing);
        assertTrue(onFloor[i] > 0, "but still lit");
        assertEquals(0, onFloor[2 * w + 20], "sky");
    }

    @Test
    void shadowCutsTheLight() {
        int w = 10, h = 10;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 2f);
        float[] shadow = new float[w * h];
        java.util.Arrays.fill(shadow, 1);
        for (int i = 0; i < w * h; i += 2) shadow[i] = 0;
        float[] e = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 4, shadow);
        assertEquals(0, e[44]);
        assertTrue(e[45] > 0.5);
    }

    @Test
    void roomBounceFillsTheShadowsWithinTheRoom() {
        int w = 10, h = 10;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 2f);
        depth[0] = 40f; // beyond the room
        float[] shadow = new float[w * h];
        java.util.Arrays.fill(shadow, 1);
        shadow[44] = 0;
        float[] e = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 4, shadow, 35, 0.05);
        assertEquals(0.2, e[44], 1e-6, "the shadow gets the room's light");
        float[] direct = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 4, shadow, 35, 0);
        assertEquals(direct[45] + 0.2, e[45], 1e-5, "added to the direct light");
        assertEquals(direct[0], e[0], 1e-6, "nothing comes back from 40 m");
    }

    @Test
    void zoomedHeadNarrowsTheBeam() {
        int w = 41, h = 27;
        float[] depth = new float[w * h];
        java.util.Arrays.fill(depth, 3f);
        float[] wide = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 9, null, 24, 0);
        float[] tele = FlashLight.perPixel(depth, w, h, VIEW, new double[]{0, 0, 0}, AXIS, 9, null, 105, 0);
        int centre = 13 * w + 20, side = 13 * w + 8; // about 30° off the axis
        assertEquals(wide[centre], tele[centre], 1e-6);
        assertTrue(tele[side] < wide[side] * 0.2, "105 mm beam misses 30° " + tele[side] + " vs " + wide[side]);
    }

    @Test
    void flashSitsAboveTheLens() {
        double[] p = FlashLight.position(VIEW, 0.1);
        assertEquals(0.1, p[1], 1e-9);
        assertEquals(0, p[0], 1e-9);
    }
}
