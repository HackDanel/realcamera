package dev.hackdanel.realcamera.processing;

/**
 * Exposure fusion (Mertens, Kautz, Van Reeth 2007), issue #24: an exposure bracket of one scene merged into a single
 * picture with detail both in the sky of the darkest frame and the shadows of the brightest. Every frame gets a weight
 * per pixel (local contrast x colour saturation x how close it is to mid-grey), and the frames are blended level by
 * level of a Laplacian pyramid with the weights' Gaussian pyramid, so the seams between frames vanish. No radiance map
 * and no tone curve are needed: the result is an ordinary picture. Frames are added one at a time (memory for one
 * pyramid of sums, not for every frame), the weights normalised at the end, per level. Pure Java, no game classes.
 */
public final class ExposureFusion {
    private static final double SIGMA = 0.2;
    private static final float EPS = 1e-6f;

    private final int w, h, levels;
    private final int[] lw, lh;
    /** Per level: sum of weight x Laplacian (3 channels) and sum of weights. */
    private final float[][] num, den;
    private int frames;

    public ExposureFusion(int w, int h) {
        this.w = w;
        this.h = h;
        int n = 1;
        int mw = w, mh = h;
        while (n < 8 && Math.min(mw, mh) >= 16) {
            mw = (mw + 1) / 2;
            mh = (mh + 1) / 2;
            n++;
        }
        levels = n;
        lw = new int[n];
        lh = new int[n];
        num = new float[n][];
        den = new float[n][];
        for (int i = 0, cw = w, ch = h; i < n; i++, cw = (cw + 1) / 2, ch = (ch + 1) / 2) {
            lw[i] = cw;
            lh[i] = ch;
            num[i] = new float[cw * ch * 3];
            den[i] = new float[cw * ch];
        }
    }

    /** Pyramid depth (levels including the full-size one). */
    int levels() {
        return levels;
    }

    /** One frame of the bracket, linear RGB (3 floats per pixel, rows top-down), aligned with the others. */
    public void add(float[] linear) {
        // the weights and the blend work on the picture as seen (display gamma), as in the paper
        float[] img = new float[w * h * 3];
        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            for (int i = y * w * 3, end = i + w * 3; i < end; i++) {
                img[i] = (float) Math.pow(Math.max(0, Math.min(1, linear[i])), 1 / 2.2);
            }
        });
        float[] weight = weights(img, w, h);
        float[][] gw = gaussian(weight, 1);
        float[][] lap = laplacian(img);
        for (int l = 0; l < levels; l++) {
            float[] n = num[l], d = den[l], g = gw[l], p = lap[l];
            int cw = lw[l];
            java.util.stream.IntStream.range(0, lh[l]).parallel().forEach(y -> {
                for (int x = y * cw, end = x + cw; x < end; x++) {
                    float wt = g[x];
                    d[x] += wt;
                    n[x * 3] += wt * p[x * 3];
                    n[x * 3 + 1] += wt * p[x * 3 + 1];
                    n[x * 3 + 2] += wt * p[x * 3 + 2];
                }
            });
        }
        frames++;
    }

    /** The fused picture, linear RGB. */
    public float[] result() {
        if (frames == 0) return new float[w * h * 3];
        float[] acc = null;
        for (int l = levels - 1; l >= 0; l--) {
            float[] n = num[l], d = den[l];
            int cw = lw[l], ch = lh[l];
            float[] level = new float[cw * ch * 3];
            for (int i = 0; i < cw * ch; i++) {
                float k = 1 / Math.max(EPS, d[i]);
                level[i * 3] = n[i * 3] * k;
                level[i * 3 + 1] = n[i * 3 + 1] * k;
                level[i * 3 + 2] = n[i * 3 + 2] * k;
            }
            if (acc != null) {
                float[] up = upsample(acc, lw[l + 1], lh[l + 1], cw, ch, 3);
                for (int i = 0; i < level.length; i++) level[i] += up[i];
            }
            acc = level;
        }
        float[] out = acc;
        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            for (int i = y * w * 3, end = i + w * 3; i < end; i++) {
                out[i] = (float) Math.pow(Math.max(0, Math.min(1, out[i])), 2.2);
            }
        });
        return out;
    }

    /**
     * Mertens weight per pixel of a gamma-encoded frame: contrast (absolute Laplacian of the grey), saturation (standard
     * deviation of R, G, B) and well-exposedness (a Gaussian around 0.5 per channel).
     */
    static float[] weights(float[] img, int w, int h) {
        float[] grey = new float[w * h];
        for (int i = 0; i < w * h; i++) grey[i] = (img[i * 3] + img[i * 3 + 1] + img[i * 3 + 2]) / 3;
        float[] wt = new float[w * h];
        double twoSigma2 = 2 * SIGMA * SIGMA;
        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float c = grey[i];
                float lap = 4 * c - grey[y * w + Math.max(0, x - 1)] - grey[y * w + Math.min(w - 1, x + 1)]
                        - grey[Math.max(0, y - 1) * w + x] - grey[Math.min(h - 1, y + 1) * w + x];
                float r = img[i * 3], g = img[i * 3 + 1], b = img[i * 3 + 2];
                float mu = (r + g + b) / 3;
                float sat = (float) Math.sqrt(((r - mu) * (r - mu) + (g - mu) * (g - mu) + (b - mu) * (b - mu)) / 3);
                double exp = Math.exp(-(r - 0.5) * (r - 0.5) / twoSigma2) * Math.exp(-(g - 0.5) * (g - 0.5) / twoSigma2)
                        * Math.exp(-(b - 0.5) * (b - 0.5) / twoSigma2);
                // a small floor on contrast and saturation: a flat grey area still takes the best-exposed frame
                wt[i] = (float) ((Math.abs(lap) + 0.01) * (sat + 0.01) * exp) + EPS;
            }
        });
        return wt;
    }

    private float[][] gaussian(float[] img, int ch) {
        float[][] g = new float[levels][];
        g[0] = img;
        for (int l = 1; l < levels; l++) g[l] = downsample(g[l - 1], lw[l - 1], lh[l - 1], lw[l], lh[l], ch);
        return g;
    }

    private float[][] laplacian(float[] img) {
        float[][] g = gaussian(img, 3);
        float[][] lap = new float[levels][];
        for (int l = 0; l < levels - 1; l++) {
            float[] up = upsample(g[l + 1], lw[l + 1], lh[l + 1], lw[l], lh[l], 3);
            float[] d = g[l];
            for (int i = 0; i < d.length; i++) up[i] = d[i] - up[i];
            lap[l] = up;
        }
        lap[levels - 1] = g[levels - 1];
        return lap;
    }

    /** Blur with the binomial 1-4-6-4-1 filter, then every second pixel. */
    static float[] downsample(float[] src, int sw, int sh, int dw, int dh, int ch) {
        float[] tmp = new float[dw * sh * ch];
        java.util.stream.IntStream.range(0, sh).parallel().forEach(y -> {
            for (int x = 0; x < dw; x++) {
                int cx = 2 * x;
                for (int c = 0; c < ch; c++) {
                    float s = 6 * src[(y * sw + cx) * ch + c]
                            + 4 * (src[(y * sw + Math.max(0, cx - 1)) * ch + c] + src[(y * sw + Math.min(sw - 1, cx + 1)) * ch + c])
                            + src[(y * sw + Math.max(0, cx - 2)) * ch + c] + src[(y * sw + Math.min(sw - 1, cx + 2)) * ch + c];
                    tmp[(y * dw + x) * ch + c] = s / 16;
                }
            }
        });
        float[] out = new float[dw * dh * ch];
        java.util.stream.IntStream.range(0, dh).parallel().forEach(y -> {
            int cy = 2 * y;
            for (int x = 0; x < dw; x++) {
                for (int c = 0; c < ch; c++) {
                    float s = 6 * tmp[(Math.min(sh - 1, cy) * dw + x) * ch + c]
                            + 4 * (tmp[(Math.max(0, cy - 1) * dw + x) * ch + c] + tmp[(Math.min(sh - 1, cy + 1) * dw + x) * ch + c])
                            + tmp[(Math.max(0, cy - 2) * dw + x) * ch + c] + tmp[(Math.min(sh - 1, cy + 2) * dw + x) * ch + c];
                    out[(y * dw + x) * ch + c] = s / 16;
                }
            }
        });
        return out;
    }

    /** Bilinear upsampling to the next level's size (pixel centres of the half-size image at 2x + 0.5). */
    static float[] upsample(float[] src, int sw, int sh, int dw, int dh, int ch) {
        float[] out = new float[dw * dh * ch];
        java.util.stream.IntStream.range(0, dh).parallel().forEach(y -> {
            double sy = Math.max(0, Math.min(sh - 1, (y + 0.5) / 2 - 0.5));
            int y0 = (int) sy, y1 = Math.min(sh - 1, y0 + 1);
            float fy = (float) (sy - y0);
            for (int x = 0; x < dw; x++) {
                double sx = Math.max(0, Math.min(sw - 1, (x + 0.5) / 2 - 0.5));
                int x0 = (int) sx, x1 = Math.min(sw - 1, x0 + 1);
                float fx = (float) (sx - x0);
                for (int c = 0; c < ch; c++) {
                    float a = src[(y0 * sw + x0) * ch + c], b = src[(y0 * sw + x1) * ch + c];
                    float d = src[(y1 * sw + x0) * ch + c], e = src[(y1 * sw + x1) * ch + c];
                    out[(y * dw + x) * ch + c] = (a + (b - a) * fx) * (1 - fy) + (d + (e - d) * fx) * fy;
                }
            }
        });
        return out;
    }
}
