package dev.hackdanel.realcamera.processing;

import dev.hackdanel.realcamera.optics.FlashExposure;
import java.util.stream.IntStream;

/**
 * The camera's own flash per pixel, like other photographers' flashes but sharp: from where the flash sits (above
 * the lens), along its beam ({@link FlashExposure#cone}), falling off with the square of the real distance from the
 * flash and with the cosine between the light and the surface (normal from the depth of the neighbouring pixels).
 * Shadows come from a coarse grid of shadow rays, upsampled: they are soft anyway at that size. Pure Java.
 */
public final class FlashLight {
    /** Depth from this on is the sky. */
    private static final float SKY = 9_999;

    private FlashLight() {
    }

    /**
     * Exposure (relative to a correct one) the flash makes on each pixel.
     *
     * @param depth  metres along the view axis per pixel (sky {@code >= 9999}, unknown {@code <= 0})
     * @param pos    the flash's position (world)
     * @param axis   its beam axis (unit vector)
     * @param at1m   exposure it makes on a surface facing it 1 m away on the axis
     * @param shadow per pixel 1 lit, 0 in shadow; null = no shadows
     */
    public static float[] perPixel(float[] depth, int w, int h, VoxelLight.View view, double[] pos, double[] axis,
                                   double at1m, float[] shadow) {
        return perPixel(depth, w, h, view, pos, axis, at1m, shadow, 35, 0);
    }

    /**
     * As above, with the head zoomed to {@code zoomMm} (35 mm equivalent, the width of the beam) and {@code bounce}:
     * light the room sends back on every surface within {@link FlashExposure#ROOM_M}, shadows included, as a share of
     * {@code at1m} ({@link FlashExposure#bounce}).
     */
    public static float[] perPixel(float[] depth, int w, int h, VoxelLight.View view, double[] pos, double[] axis,
                                   double at1m, float[] shadow, double zoomMm, double bounce) {
        double fill = at1m * bounce;
        float[] out = new float[w * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            double[] p = new double[3], q = new double[3], r = new double[3];
            double[] n = new double[3];
            double v = 1 - (y + 0.5) * 2 / h;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float d0 = depth[i];
                if (!(d0 > 0) || d0 >= SKY) continue;
                double room = fill > 0 && d0 <= FlashExposure.ROOM_M ? fill : 0;
                if (shadow != null && shadow[i] <= 0) {
                    out[i] = (float) room;
                    continue;
                }
                view.point((x + 0.5) * 2 / w - 1, v, d0, p);
                double tx = p[0] - pos[0], ty = p[1] - pos[1], tz = p[2] - pos[2];
                double d = Math.max(0.3, Math.sqrt(tx * tx + ty * ty + tz * tz));
                double cone = FlashExposure.cone((tx * axis[0] + ty * axis[1] + tz * axis[2]) / d, zoomMm);
                view.surfaceNormal(depth, w, h, x, y, p, q, r, n);
                double lambert = Math.max(0, -(tx * n[0] + ty * n[1] + tz * n[2]) / d);
                double e = at1m * cone * lambert / (d * d);
                if (shadow != null) e *= Math.min(1, shadow[i]);
                out[i] = (float) (e + room);
            }
        });
        return out;
    }

    /**
     * The flash's position: {@code above} metres over the lens along the camera's up axis (a hot-shoe flash head sits
     * about 10 cm above the lens axis, a built-in one a little lower).
     */
    public static double[] position(VoxelLight.View view, double above) {
        return new double[]{view.ox() + view.ux() * above, view.oy() + view.uy() * above, view.oz() + view.uz() * above};
    }
}
