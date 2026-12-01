package dev.hackdanel.realcamera.processing;

/**
 * The game draws shade, rooms and the light of a torch on a flat curve: a surface one block under an overhang looks
 * barely darker than one in the sun, while for a camera it is 2-3 stops darker. The photo is brightened as a whole
 * against a reference light (the frame's average); this map then puts every part of the picture at its real light
 * relative to that reference: 2^(EV here - reference EV), divided by how much brighter or darker the game already drew
 * it (its light curve here vs the reference's). Sky cells (no surface) keep 1. Pure Java, no game classes.
 */
public final class ShadeMap {
    /** Darkest and brightest correction: 6 stops down (a cave beside a sunlit field), 2 stops up. */
    public static final float MIN = 1 / 64f, MAX = 4f;

    private ShadeMap() {}

    /**
     * Correction for one cell.
     *
     * @param cellEv       scene EV of the light at the cell (NaN for the sky)
     * @param cellGameLight how brightly the game lit the cell (its light curve, 0..1)
     */
    public static float factor(float cellEv, float cellGameLight, double refEv, double refGameLight) {
        if (Float.isNaN(cellEv)) return 1f;
        double f = Math.pow(2, cellEv - refEv) * Math.max(0.01, refGameLight) / Math.max(0.01, cellGameLight);
        return (float) Math.max(MIN, Math.min(MAX, f));
    }

    /**
     * Scene EV of a point from its sky and block light levels (0..15, may be interpolated): daylight dimmed by the
     * sky falloff (about -2.6 EV one block under an overhang, nothing without sky light), the light of torches and
     * lamps, and the ambient light of the dimension. {@code SceneMeter.pointEv} and the shader's {@code levelStops}
     * use this formula.
     */
    public static double levelEv(double sky, double block, double daylightEv, double ambientEv) {
        sky = Math.max(0, Math.min(15, sky));
        double b = Math.max(0, Math.min(15, block)) / 15.0;
        double falloff = sky <= 0 ? -40 : -2.6 * Math.pow(15 - sky, 0.85);
        double lum = Math.pow(2, daylightEv + falloff) + 128 * b * b * b + Math.pow(2, ambientEv) + Math.pow(2, -10);
        return Math.log(lum) / Math.log(2);
    }

    /** How brightly the game draws a point with these light levels (its light map curve, 0..1). */
    public static double levelGameLight(double sky, double block, double skyDarken) {
        double f = Math.max(Math.max(0, Math.min(15, sky)) * skyDarken, Math.max(0, Math.min(15, block))) / 15.0;
        return 0.05 + 0.95 * f / (4 - 3 * f);
    }

    /**
     * Colour of the game's light map at these light levels (as {@code LightTexture} builds it in 1.21: block light
     * warm, sky light blended from (darken, darken, 1) with 35% white, so moonlight is blue; the brightness option
     * lifts it through 1 - (1 - x)^4; 4% grey), in linear light and divided by its luminance: the hue the game gave a
     * surface's texture, without its brightness. The flash reads the surface colour as the picture over this, or a
     * white shirt under the moon took the moon's blue into the flash light. Fills {@code out} (r, g, b).
     *
     * @param gamma the brightness option (0 moody .. 1 bright)
     */
    public static void levelGameColour(double sky, double block, double skyDarken, double gamma, double[] out) {
        double skyF = Math.max(0, Math.min(15, sky)) / 15.0, blockF = Math.max(0, Math.min(15, block)) / 15.0;
        double s = skyF / (4 - 3 * skyF) * (skyDarken * 0.95 + 0.05);
        double b = blockF / (4 - 3 * blockF) * 1.5;
        double[] c = {b, b * ((b * 0.6 + 0.4) * 0.6 + 0.4), b * (b * b * 0.6 + 0.4)};
        double[] skyC = {skyDarken + (1 - skyDarken) * 0.35, skyDarken + (1 - skyDarken) * 0.35, 1};
        double lift = Math.max(0, Math.min(1, gamma));
        double lum = 0;
        for (int i = 0; i < 3; i++) {
            double v = c[i] + skyC[i] * s;
            v = v * 0.96 + 0.75 * 0.04;
            v = Math.max(0, Math.min(1, v));
            v += (1 - Math.pow(1 - v, 4) - v) * lift;
            v = Math.max(0, Math.min(1, v * 0.96 + 0.75 * 0.04));
            out[i] = Math.pow(v, 2.2); // the light map multiplies the texture before the sRGB output
        }
        lum = 0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2];
        for (int i = 0; i < 3; i++) out[i] = lum > 1e-6 ? out[i] / lum : 1;
    }

    /** Corrections of a grid of cells (EV and light curve per cell). */
    public static float[] factors(float[] ev, float[] gameLight, double refEv, double refGameLight) {
        float[] out = new float[ev.length];
        for (int i = 0; i < ev.length; i++) out[i] = factor(ev[i], gameLight[i], refEv, refGameLight);
        return out;
    }

    /** Encodes a correction into 0..255 (log scale, for an 8-bit texture). */
    public static int encode(float f) {
        double e = (Math.log(Math.max(MIN, Math.min(MAX, f))) / Math.log(2) + 6) / 8;
        return (int) Math.round(Math.max(0, Math.min(1, e)) * 255);
    }
}
