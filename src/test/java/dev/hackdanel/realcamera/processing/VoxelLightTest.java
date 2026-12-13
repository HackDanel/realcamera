package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class VoxelLightTest {
    private static final int S = 96, SY = 40;
    private static final double DAY = 15, AMBIENT = -6;

    /** Solid ground below y = 10, open air above: sky 15 west of x = 48, sky 12 (shade) east of it. */
    private static VoxelLight.Volume ground(int ox) {
        short[] cells = new short[S * SY * S];
        for (int y = 0; y < SY; y++) {
            for (int z = 0; z < S; z++) {
                for (int x = 0; x < S; x++) {
                    boolean air = y >= 10;
                    int sky = !air ? 0 : x + ox < 48 ? 15 : 12;
                    cells[(y * S + z) * S + x] = VoxelLight.Volume.cell(sky, 0, air);
                }
            }
        }
        return new VoxelLight.Volume(cells, S, SY, S, ox, 0, 0);
    }

    /** Camera 10 blocks above the ground at (48, 20, 48), looking straight down, 60° square frame. */
    private static VoxelLight.View down() {
        double t = Math.tan(Math.toRadians(30));
        return new VoxelLight.View(48, 20, 48, 0, -1, 0, 1, 0, 0, 0, 0, -1, 0, -1, 0, t, t);
    }

    private static float sunFactor(double refEv, double refGame) {
        return ShadeMap.factor((float) ShadeMap.levelEv(15, 0, DAY, AMBIENT), (float) ShadeMap.levelGameLight(15, 0, 1),
                refEv, refGame);
    }

    @Test
    void levelFormulasMatchTheMeter() {
        // SceneMeter.pointEv before it moved here: daylight + sky falloff, torches as b^3 * 2^7, ambient, floor
        for (int sky = 0; sky <= 15; sky++) {
            for (int block = 0; block <= 15; block += 5) {
                double b = block / 15.0;
                double fall = sky <= 0 ? -40 : -2.6 * Math.pow(15 - sky, 0.85);
                double lum = Math.pow(2, 12 + fall) + 128 * b * b * b + Math.pow(2, -6) + Math.pow(2, -10);
                assertEquals(Math.log(lum) / Math.log(2), ShadeMap.levelEv(sky, block, 12, -6), 1e-9);
                float f = Math.max(sky * 0.7f, block) / 15f;
                assertEquals(0.05 + 0.95 * f / (4 - 3 * f), ShadeMap.levelGameLight(sky, block, 0.7), 1e-6);
            }
        }
    }

    @Test
    void shadeEdgeIsSharpPerPixel() {
        int w = 64, h = 64;
        float[] depth = new float[w * h];
        Arrays.fill(depth, 10f);
        float[] shade = new float[w * h];
        Arrays.fill(shade, 1f);
        float[] light = new float[w * h];
        Arrays.fill(light, 0.5f);
        double refEv = ShadeMap.levelEv(15, 0, DAY, AMBIENT), refGame = ShadeMap.levelGameLight(15, 0, 1);
        var vl = new VoxelLight(ground(0), new VoxelLight.Model(DAY, AMBIENT, 1), down());
        int lit = vl.shade(depth, w, h, refEv, refGame, shade, light);
        assertEquals(w * h, lit);
        float shadeFactor = ShadeMap.factor((float) ShadeMap.levelEv(12, 0, DAY, AMBIENT),
                (float) ShadeMap.levelGameLight(12, 0, 1), refEv, refGame);
        assertTrue(shadeFactor < 0.2f);
        double t = Math.tan(Math.toRadians(30)) * 10; // half the frame on the ground, blocks
        int y = h / 2;
        for (int x = 0; x < w; x++) {
            double wx = 48 + ((x + 0.5) * 2 / w - 1) * t;
            float f = shade[y * w + x];
            if (wx < 47.4) assertEquals(sunFactor(refEv, refGame), f, 1e-4, "sun at x " + wx);
            if (wx > 48.6) assertEquals(shadeFactor, f, 1e-4, "shade at x " + wx);
        }
        assertEquals(ShadeMap.levelGameLight(15, 0, 1), light[y * w + 2], 1e-6);
    }

    @Test
    void skyAndPointsOutsideTheBoxKeepTheGrid() {
        int w = 16, h = 16;
        float[] depth = new float[w * h];
        Arrays.fill(depth, 10f);
        depth[0] = 10_000; // sky
        float[] shade = new float[w * h];
        Arrays.fill(shade, 0.7f);
        // the box lies 200 blocks east: nothing in the frame is inside it
        var vl = new VoxelLight(ground(200), new VoxelLight.Model(DAY, AMBIENT, 1), down());
        assertEquals(0, vl.shade(depth, w, h, 15, 1, shade, null));
        for (float f : shade) assertEquals(0.7f, f);
    }

    @Test
    void wallFacingTheCameraReadsTheAirInFrontOfIt() {
        // a wall at z = 40 (solid voxels z < 40), camera at z = 48 looking north (-z): the air in front of the wall
        // (z >= 40) is lit by blocks (a torch, block 14), the voxels inside the wall are dark
        short[] cells = new short[S * SY * S];
        for (int y = 0; y < SY; y++) {
            for (int z = 0; z < S; z++) {
                for (int x = 0; x < S; x++) {
                    boolean air = z >= 40;
                    cells[(y * S + z) * S + x] = VoxelLight.Volume.cell(0, air ? 14 : 0, air);
                }
            }
        }
        var vol = new VoxelLight.Volume(cells, S, SY, S, 0, 0, 0);
        double t = Math.tan(Math.toRadians(20));
        var view = new VoxelLight.View(48, 20, 48, 0, 0, -1, 1, 0, 0, 0, 1, 0, 0, 0, -1, t, t);
        var vl = new VoxelLight(vol, new VoxelLight.Model(DAY, AMBIENT, 1), view);
        int w = 8, h = 8;
        float[] depth = new float[w * h];
        Arrays.fill(depth, 8f);
        float[] shade = new float[w * h];
        Arrays.fill(shade, 1f);
        double refEv = ShadeMap.levelEv(0, 14, DAY, AMBIENT), refGame = ShadeMap.levelGameLight(0, 14, 1);
        assertEquals(w * h, vl.shade(depth, w, h, refEv, refGame, shade, null));
        for (float f : shade) assertEquals(1f, f, 1e-4);
    }

    @Test
    void blockNormalSnapsFacesButKeepsCrossedPlants() {
        double[] floor = {0.2, 0.9, -0.25};
        VoxelLight.View.blockNormal(floor);
        assertArrayEquals(new double[]{0, 1, 0}, floor, 1e-12);
        double[] wall = {0.15, 0.1, -0.95}; // a wall a little off because of noise
        VoxelLight.View.blockNormal(wall);
        assertArrayEquals(new double[]{0, 0, -1}, wall, 1e-12);
        double[] blade = {0.69, 0.1, 0.72}; // a grass blade at 45°: stays diagonal, horizontal, unit
        VoxelLight.View.blockNormal(blade);
        assertEquals(0, blade[1]);
        assertEquals(1, Math.hypot(blade[0], blade[2]), 1e-12);
        assertTrue(blade[0] > 0.6 && blade[2] > 0.6);
        double[] other = {0.72, 0.05, 0.69}; // the same blade a pixel further: no flip to another axis
        VoxelLight.View.blockNormal(other);
        assertEquals(blade[0], other[0], 0.05);
        assertEquals(blade[2], other[2], 0.05);
    }
}
