package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Issue #24: an exposure bracket fused into one picture keeps the sky of the dark frame and the shadows of the bright. */
class ExposureFusionTest {
    private static final int W = 128, H = 96;

    /** A scene in real light: a bright sky band on top (4.0), a dark ground (0.02) with texture, at an exposure. */
    private static float[] frame(double exposure) {
        float[] img = new float[W * H * 3];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                boolean sky = y < H / 3;
                double base = sky ? 4.0 * (1 + 0.3 * Math.sin(x * 0.4)) : 0.02 * (1 + 0.5 * ((x / 4 + y / 4) & 1));
                double v = Math.min(1, base * exposure);
                int i = (y * W + x) * 3;
                img[i] = (float) v;
                img[i + 1] = (float) (v * 0.9);
                img[i + 2] = (float) (v * (sky ? 1.0 : 0.7));
            }
        }
        return img;
    }

    private static double contrast(float[] img, int y0, int y1) {
        double min = 1, max = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = 8; x < W - 8; x++) {
                double g = img[(y * W + x) * 3 + 1];
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        return max - min;
    }

    @Test
    void fusedFrameHasDetailInSkyAndShadows() {
        float[] dark = frame(0.12), mid = frame(1), bright = frame(12);
        ExposureFusion f = new ExposureFusion(W, H);
        assertTrue(f.levels() >= 3);
        f.add(dark);
        f.add(mid);
        f.add(bright);
        float[] out = f.result();
        // the mid frame: sky clipped flat, ground nearly black
        assertTrue(contrast(mid, 4, H / 3 - 4) < 0.01, "mid sky is clipped");
        double skyDetail = contrast(out, 4, H / 3 - 4), groundDetail = contrast(out, H / 3 + 6, H - 4);
        assertTrue(skyDetail > 0.05, "sky detail from the dark frame: " + skyDetail);
        assertTrue(groundDetail > contrast(mid, H / 3 + 6, H - 4) * 2, "ground detail from the bright frame: " + groundDetail);
        for (float v : out) assertTrue(v >= 0 && v <= 1 && !Float.isNaN(v));
    }

    @Test
    void oneFrameComesBackUnchanged() {
        float[] mid = frame(1);
        ExposureFusion f = new ExposureFusion(W, H);
        f.add(mid);
        float[] out = f.result();
        double err = 0;
        for (int i = 0; i < out.length; i++) err = Math.max(err, Math.abs(Math.pow(out[i], 1 / 2.2) - Math.pow(mid[i], 1 / 2.2)));
        assertTrue(err < 0.02, "a single frame is reconstructed from its own pyramid: " + err);
    }
}
