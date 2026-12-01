package dev.hackdanel.realcamera.processing;

import java.util.stream.IntStream;

/**
 * The photo's light correction ({@link ShadeMap}) per pixel from the world's light levels, as the electronic finder
 * does it in {@code realcamera_evf.fsh} ({@code volumeStops}): every pixel's depth gives its point in the world, its
 * normal comes from the neighbouring pixels (snapped to the nearest axis: blocks are boxes), and the sky and block
 * light of the air half a block in front of the surface is interpolated between voxel centres over the open voxels
 * only. The ray grid the photo used before was 192 cells wide: it left soft blotches wherever the light changes within
 * a few blocks (the shade under a tree, the edge of a torch's light), and the flash read the surface colour from it.
 * Farther than the snapshot of voxels reaches, the grid stays (blended over the last blocks). Pure Java.
 */
public final class VoxelLight {
    /**
     * Light levels of a box of voxels: {@code cells[(y * sz + z) * sx + x]} = sky | block << 4 | open << 8, where open
     * means not a full opaque cube (such a block holds no light of its own and is left out of the interpolation).
     * {@code ox, oy, oz}: the box's minimum corner in block coordinates.
     */
    public record Volume(short[] cells, int sx, int sy, int sz, int ox, int oy, int oz) {
        public static short cell(int sky, int block, boolean open) {
            return (short) (sky & 15 | (block & 15) << 4 | (open ? 1 << 8 : 0));
        }
    }

    /** What turns light levels into EV and the game's light curve: daylight and ambient EV, the sky's darkening. */
    public record Model(double daylightEv, double ambientEv, double skyDarken, double gamma) {
        /** With the default brightness option (0.5). */
        public Model(double daylightEv, double ambientEv, double skyDarken) {
            this(daylightEv, ambientEv, skyDarken, 0.5);
        }

        /** The light map's colour at full sky light and no block light: what lights the frame beyond the box. */
        public double[] skyColour() {
            double[] c = new double[3];
            ShadeMap.levelGameColour(15, 0, skyDarken, gamma, c);
            return c;
        }
    }

    /**
     * The frame's projection (as {@code CameraRays.point}): camera position, its forward/right/up axes, the axis depth
     * is measured along, and the half-angle tangents. Pixel (u, v) in -1..1 (v up) at depth d lies at
     * origin + dir * d / (dir . axis), dir = forward + right * u * tanH + up * v * tanV.
     */
    public record View(double ox, double oy, double oz, double fx, double fy, double fz, double rx, double ry, double rz,
                       double ux, double uy, double uz, double ax, double ay, double az, double tanH, double tanV) {
        /** World point of pixel (u, v) at {@code depth} along the view axis. */
        public void point(double u, double v, double depth, double[] out) {
            double dx = fx + rx * u * tanH + ux * v * tanV;
            double dy = fy + ry * u * tanH + uy * v * tanV;
            double dz = fz + rz * u * tanH + uz * v * tanV;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double s = depth / Math.max(1e-3, (dx * ax + dy * ay + dz * az) / len) / len;
            out[0] = ox + dx * s;
            out[1] = oy + dy * s;
            out[2] = oz + dz * s;
        }

        /**
         * Normal of the surface at pixel (x, y), whose world point {@code p} is already known: from the neighbouring
         * pixels on the same surface, turned towards the camera, then made blocky ({@link #blockNormal}). Without a
         * usable neighbour it faces the camera. {@code q, r}: scratch arrays of 3.
         */
        public void surfaceNormal(float[] depth, int w, int h, int x, int y, double[] p, double[] q, double[] r,
                                  double[] n) {
            int i = y * w + x;
            float d0 = depth[i];
            double u = (x + 0.5) * 2 / w - 1, v = 1 - (y + 0.5) * 2 / h;
            // tangents towards the neighbour on the same surface (the nearer depth), each way
            double tx0 = 0, tx1 = 0, tx2 = 0, ty0 = 0, ty1 = 0, ty2 = 0;
            int hx = neighbour(depth, i, d0, x > 0 ? i - 1 : -1, x + 1 < w ? i + 1 : -1);
            if (hx >= 0) {
                int sgn = hx > i ? 1 : -1;
                point(u + sgn * 2.0 / w, v, depth[hx], q);
                tx0 = (q[0] - p[0]) * sgn;
                tx1 = (q[1] - p[1]) * sgn;
                tx2 = (q[2] - p[2]) * sgn;
            }
            int hy = neighbour(depth, i, d0, y > 0 ? i - w : -1, y + 1 < h ? i + w : -1);
            if (hy >= 0) {
                int sgn = hy > i ? 1 : -1; // down the picture
                point(u, v - sgn * 2.0 / h, depth[hy], r);
                ty0 = (r[0] - p[0]) * sgn;
                ty1 = (r[1] - p[1]) * sgn;
                ty2 = (r[2] - p[2]) * sgn;
            }
            double nx = tx1 * ty2 - tx2 * ty1, ny = tx2 * ty0 - tx0 * ty2, nz = tx0 * ty1 - tx1 * ty0;
            double cx = p[0] - ox, cy = p[1] - oy, cz = p[2] - oz;
            if (nx * nx + ny * ny + nz * nz < 1e-18) {
                nx = -cx;
                ny = -cy;
                nz = -cz;
            } else if (nx * cx + ny * cy + nz * cz > 0) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            n[0] = nx;
            n[1] = ny;
            n[2] = nz;
            blockNormal(n);
        }

        /** Below this, a horizontal normal's smaller component is noise: the face is snapped (sin 22.5°). */
        static final double DIAGONAL = 0.38;

        /**
         * Turns a measured normal into a Minecraft one: floors and ceilings (up or down the dominant direction) and
         * walls within 22.5° of an axis snap to it (block faces; the depth of a grazing face is noisy, and an unsnapped
         * normal sent the light lookup into the ground: black specks); a vertical face clearly between two axes
         * keeps its horizontal direction: grass, ferns and flowers are crossed planes at 45°, and snapping them flipped
         * between the two axes from pixel to pixel (hatched blades, and a flash at the wrong angle left whole blades
         * black). In place; the result is a unit vector. The finder's shader ({@code realcamera_evf.fsh}) does the
         * same.
         */
        public static void blockNormal(double[] n) {
            double bx = Math.abs(n[0]), by = Math.abs(n[1]), bz = Math.abs(n[2]);
            if (by >= bx && by >= bz) {
                n[0] = 0;
                n[2] = 0;
                n[1] = n[1] >= 0 ? 1 : -1;
                return;
            }
            double hl = Math.sqrt(n[0] * n[0] + n[2] * n[2]);
            double hx = n[0] / hl, hz = n[2] / hl;
            n[1] = 0;
            if (Math.min(Math.abs(hx), Math.abs(hz)) < DIAGONAL) {
                n[0] = Math.abs(hx) > Math.abs(hz) ? Math.signum(hx) : 0;
                n[2] = Math.abs(hx) > Math.abs(hz) ? 0 : Math.signum(hz);
            } else {
                n[0] = hx;
                n[2] = hz;
            }
        }
    }

    /** Table steps per light level. */
    private static final int STEPS = 16;
    /** Depth from this on is the sky. */
    private static final float SKY = 9_999;

    private final Volume vol;
    private final Model model;
    private final View view;

    public Model model() {
        return model;
    }

    public VoxelLight(Volume vol, Model model, View view) {
        this.vol = vol;
        this.model = model;
        this.view = view;
    }

    /**
     * Light levels of the air in front of a surface point (world coordinates) with a unit normal: fills
     * {@code out[0]} sky, {@code out[1]} block (interpolated, 0..15) and returns how far inside the box it is (1 well
     * within, fading to 0 over its last 4 blocks; 0 outside or with only solid voxels around).
     */
    public double sample(double wx, double wy, double wz, double nx, double ny, double nz, double[] out) {
        double sx = wx - vol.ox() + nx * 0.5 - 0.5, sy = wy - vol.oy() + ny * 0.5 - 0.5, sz = wz - vol.oz() + nz * 0.5 - 0.5;
        double flx = Math.floor(sx), fly = Math.floor(sy), flz = Math.floor(sz);
        int bx = (int) flx, by = (int) fly, bz = (int) flz;
        int w = vol.sx(), h = vol.sy(), d = vol.sz();
        if (bx < 0 || by < 0 || bz < 0 || bx + 1 >= w || by + 1 >= h || bz + 1 >= d) return 0;
        double fx = sx - flx, fy = sy - fly, fz = sz - flz;
        short[] cells = vol.cells();
        double sky = 0, block = 0, ws = 0;
        for (int i = 0; i < 8; i++) {
            int ix = i & 1, iy = (i >> 1) & 1, iz = (i >> 2) & 1;
            int c = cells[((by + iy) * d + bz + iz) * w + bx + ix];
            if ((c & 256) == 0) continue;
            double wt = (ix == 1 ? fx : 1 - fx) * (iy == 1 ? fy : 1 - fy) * (iz == 1 ? fz : 1 - fz);
            sky += (c & 15) * wt;
            block += (c >> 4 & 15) * wt;
            ws += wt;
        }
        if (ws < 1e-3) return 0;
        out[0] = sky / ws;
        out[1] = block / ws;
        int edge = Math.min(Math.min(Math.min(bx, w - 2 - bx), Math.min(by, h - 2 - by)), Math.min(bz, d - 2 - bz));
        double t = Math.max(0, Math.min(1, edge / 4.0));
        return t * t * (3 - 2 * t);
    }

    /**
     * Puts the per-pixel correction into {@code shade} (holding the ray grid's, upsampled) and the per-pixel light curve
     * into {@code light} (the grid's, may be null), blended with the grid's over the edge of the box: in stops for the
     * correction, as the shader does. Sky pixels keep the grid's.
     *
     * @param depth surface depth per pixel (metres along the view axis; sky {@code >= 9999}, unknown {@code < 0})
     * @return the number of pixels lit from the voxels
     */
    public int shade(float[] depth, int w, int h, double refEv, double refGameLight, float[] shade, float[] light) {
        return shade(depth, w, h, refEv, refGameLight, shade, light, null);
    }

    /**
     * As above; {@code colour} (3 per pixel, may be null) also gets the hue of the game's light map at each pixel
     * ({@link ShadeMap#levelGameColour}), blended over the edge of the box with what it held.
     */
    public int shade(float[] depth, int w, int h, double refEv, double refGameLight, float[] shade, float[] light,
                     float[] colour) {
        // the correction and light curve over a grid of light levels (1/16 of a level), interpolated per pixel: the
        // formulas (powers and logarithms) per pixel took over a second for a 4-megapixel frame
        int n1 = 15 * STEPS + 1;
        float[] facT = new float[n1 * n1], gameT = new float[n1 * n1];
        for (int a = 0; a < n1; a++) {
            for (int b = 0; b < n1; b++) {
                double sky = (double) a / STEPS, block = (double) b / STEPS;
                double game = ShadeMap.levelGameLight(sky, block, model.skyDarken());
                gameT[a * n1 + b] = (float) game;
                facT[a * n1 + b] = ShadeMap.factor((float) ShadeMap.levelEv(sky, block, model.daylightEv(), model.ambientEv()),
                        (float) game, refEv, refGameLight);
            }
        }
        // the light map's hue per whole level, interpolated per pixel
        float[][] colT = new float[3][16 * 16];
        if (colour != null) {
            double[] c = new double[3];
            for (int a = 0; a < 16; a++) {
                for (int b = 0; b < 16; b++) {
                    ShadeMap.levelGameColour(a, b, model.skyDarken(), model.gamma(), c);
                    for (int ch = 0; ch < 3; ch++) colT[ch][a * 16 + b] = (float) c[ch];
                }
            }
        }
        return IntStream.range(0, h).parallel().map(y -> {
            double[] p = new double[3], q = new double[3], r = new double[3], lv = new double[2];
            double[] nrm = new double[3];
            double v = 1 - (y + 0.5) * 2 / h;
            int n = 0;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float d0 = depth[i];
                if (!(d0 > 0) || d0 >= SKY) continue;
                double u = (x + 0.5) * 2 / w - 1;
                view.point(u, v, d0, p);
                view.surfaceNormal(depth, w, h, x, y, p, q, r, nrm);
                double inside = sample(p[0], p[1], p[2], nrm[0], nrm[1], nrm[2], lv);
                if (inside <= 0) continue;
                double ta = Math.min(15 * STEPS - 1e-6, lv[0] * STEPS), tb = Math.min(15 * STEPS - 1e-6, lv[1] * STEPS);
                int a0 = (int) ta, b0 = (int) tb, k = a0 * n1 + b0;
                double fa = ta - a0, fb = tb - b0;
                float f = (float) lerp2(facT, k, n1, fa, fb);
                double game = lerp2(gameT, k, n1, fa, fb);
                shade[i] = inside >= 1 ? f : (float) (Math.pow(f, inside) * Math.pow(Math.max(1e-6f, shade[i]), 1 - inside));
                if (light != null) light[i] = (float) (game * inside + light[i] * (1 - inside));
                if (colour != null) {
                    double ca = Math.min(15 - 1e-6, lv[0]), cb = Math.min(15 - 1e-6, lv[1]);
                    int ia = (int) ca, ib = (int) cb, kc = ia * 16 + ib;
                    for (int ch = 0; ch < 3; ch++) {
                        double cv = lerp2(colT[ch], kc, 16, ca - ia, cb - ib);
                        colour[i * 3 + ch] = (float) (cv * inside + colour[i * 3 + ch] * (1 - inside));
                    }
                }
                n++;
            }
            return n;
        }).sum();
    }

    private static double lerp2(float[] t, int k, int n1, double fa, double fb) {
        return (t[k] * (1 - fb) + t[k + 1] * fb) * (1 - fa) + (t[k + n1] * (1 - fb) + t[k + n1 + 1] * fb) * fa;
    }

    /** Of two neighbours (-1 = none), the one on the same surface as the pixel: the nearer depth, not the sky. */
    static int neighbour(float[] depth, int i, float d0, int a, int b) {
        boolean okA = a >= 0 && depth[a] > 0 && depth[a] < SKY, okB = b >= 0 && depth[b] > 0 && depth[b] < SKY;
        if (okA && okB) return Math.abs(depth[a] - d0) <= Math.abs(depth[b] - d0) ? a : b;
        return okA ? a : okB ? b : -1;
    }
}
