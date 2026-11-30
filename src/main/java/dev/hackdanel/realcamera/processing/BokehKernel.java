package dev.hackdanel.realcamera.processing;

/**
 * The shape and brightness profile of one out-of-focus point: the image of the aperture. Shared by the layered blur
 * ({@link LensBlur}, every pixel) and the bokeh highlights ({@code ImagePipeline.drawBokeh}, bright points), so a lamp
 * and the leaf next to it blur into the same disc.
 */
final class BokehKernel {
    private BokehKernel() {}

    /**
     * @param blades     aperture blade count (polygon corners)
     * @param round      a circle instead of a polygon (rounded blades, or wide open where the blades are retracted)
     * @param style      ImageParams.BOKEH_*
     * @param stopsDown  stops below the lens's widest aperture (lens character fades stopping down)
     * @param spherical  spherical aberration, already faded by stopping down (+: soft discs behind the focus plane,
     *                   bright-rimmed ones in front of it)
     * @param apodization 0..1: discs fade softly to their edge
     * @param obstruction 0..0.6: dark centre of a mirror lens's discs, fraction of the radius
     * @param dust       0..1 lens wear: dark specks inside the discs, stronger onion rings ({@link #dust})
     * @param dustSeed   where the specks lie
     * @param squeeze    anamorphic squeeze (1 = spherical): the discs are this much narrower than tall (issue #22)
     */
    record Shape(int blades, boolean round, int style, double stopsDown, double spherical, double apodization,
                 double obstruction, double dust, int dustSeed, double squeeze) {
        Shape(int blades, boolean round, int style, double stopsDown, double spherical, double apodization,
              double obstruction, double dust, int dustSeed) {
            this(blades, round, style, stopsDown, spherical, apodization, obstruction, dust, dustSeed, 1);
        }

        Shape(int blades, boolean round, int style, double stopsDown) {
            this(blades, round, style, stopsDown, 0, 0, 0);
        }

        Shape(int blades, boolean round, int style, double stopsDown, double spherical, double apodization,
              double obstruction) {
            this(blades, round, style, stopsDown, spherical, apodization, obstruction, 0, 0);
        }

        static Shape of(ImageParams p) {
            return of(p.lens(), ImagePipeline.stopsDown(p));
        }

        static Shape of(ImageParams.Lens l, double down) {
            ImageParams.Character c = l.character();
            return new Shape(Math.max(5, l.blades()), l.rounded() || down < 0.17, l.bokeh(), down,
                    c.spherical() * Math.max(0, 1 - down / 2), c.apodization() * Math.max(0.4, 1 - down / 3),
                    c.obstruction(), c.dust(), c.dustSeed(), Math.max(1, c.squeeze()));
        }
    }

    /** Distance from the centre to the disc edge in direction theta (radius r). */
    static double edge(Shape s, double theta, double r) {
        return s.round() ? r : ImagePipeline.polygonRadius(theta, s.blades(), r);
    }

    /**
     * Relative brightness at e (0 centre .. 1 edge) of the disc. {@code near}: the point lies in front of the focus
     * plane (spherical aberration draws the two sides differently).
     */
    static float profile(Shape s, double e, boolean near) {
        if (s.obstruction() > 0 && e < s.obstruction()) {
            return 0; // the secondary mirror's shadow
        }
        double v = switch (s.style()) {
            // soap bubble: a bright thin outline with a dim centre
            case ImageParams.BOKEH_BUBBLE -> 0.3 + 2.6 * Math.pow(e, 7);
            // onion rings from aspherical elements
            case ImageParams.BOKEH_BUSY -> (0.8 + 0.4 * e) * (1 + 0.3 * (1 + s.dust()) * Math.sin(e * 22));
            default -> 0.8 + 0.4 * e;
        };
        if (s.spherical() != 0) {
            // under-corrected: light piles up at the rim of the discs in front of the focus and in the middle of
            // those behind it
            double k = (near ? -1 : 1) * s.spherical() * 0.7;
            v *= Math.max(0.05, 1 + k * (0.6 - 1.2 * e));
        }
        if (s.apodization() > 0) {
            // the filter darkens towards the rim of the aperture: a gaussian-like disc instead of a bright edge
            double a = s.apodization();
            v = (v + (1 - v) * a) * ((1 - a) + a * Math.exp(-2.5 * e * e));
        }
        return (float) Math.max(0, v);
    }

    /** Below this wear the glass is clean. */
    static final double DUST_MIN = 0.05;

    /**
     * Issue #20: how much of the light at (px, py) of a disc (aperture coordinates, -1..1, y down, already turned for
     * a point in front of the focus plane) the dust on the glass lets through. A worn lens has 2..12 soft dark specks
     * at fixed places in the aperture, so every disc of the frame shows the same pattern. Also in dof_bokeh.glsl.
     */
    static float dust(Shape s, double px, double py) {
        double amount = s.dust();
        if (amount < DUST_MIN) return 1;
        int n = 2 + (int) Math.round(amount * 10);
        double depthK = Math.min(1, amount * 1.5);
        double v = 1;
        for (int i = 0; i < n; i++) {
            double a = unit(s.dustSeed(), i * 4) * 2 * Math.PI, rad = 0.8 * Math.sqrt(unit(s.dustSeed(), i * 4 + 1));
            double cx = rad * Math.cos(a), cy = rad * Math.sin(a);
            double size = 0.05 + 0.07 * unit(s.dustSeed(), i * 4 + 2);
            double depth = (0.35 + 0.5 * unit(s.dustSeed(), i * 4 + 3)) * depthK;
            double dx = px - cx, dy = py - cy;
            v *= 1 - depth * Math.exp(-(dx * dx + dy * dy) / (size * size));
        }
        return (float) v;
    }

    /** 0..1 from the hash, as rcUnit in the shader (24 bits, exact in a float). */
    static double unit(int seed, int i) {
        return (pcg(seed * 31 + i) >>> 8) / 16777216.0;
    }

    /** PCG hash (32-bit, unsigned arithmetic wraps the same in Java ints and GLSL uints). */
    static int pcg(int v) {
        int state = v * 747796405 + -1403630843; // 2891336453u
        int word = ((state >>> ((state >>> 28) + 4)) ^ state) * 277803737;
        return (word >>> 22) ^ word;
    }

    /** A discrete kernel: offsets and normalised weights. */
    record Kernel(int[] dx, int[] dy, float[] w, int reach) {}

    /**
     * The disc of radius r pixels as gather taps: out(x) = sum w * in(x - offset). In front of the focus plane the
     * aperture's image is inverted (the rays cross before the sensor), so a polygon points the other way.
     */
    static Kernel kernel(Shape s, double r, boolean near) {
        return kernel(s, r, near, 0, 0, 0);
    }

    /**
     * The disc at {@code dist} (0 centre .. 1 corner of the frame) whose direction to the frame centre is (ux, uy):
     * the lens barrel clips it into a cat's eye, and a swirl lens squeezes it along the radius, both fading within two
     * stops (as {@code ImagePipeline.drawBokeh} does for the bright points).
     */
    static Kernel kernel(Shape s, double r, boolean near, double dist, double ux, double uy) {
        double barrel = Math.max(0, 1 - s.stopsDown() / 2);
        double clipShift = r * 1.2 * dist * barrel;
        double squeeze = s.style() == ImageParams.BOKEH_SWIRL ? 1 - 0.7 * Math.min(1, dist * 1.2) * barrel : 1;
        int reach = (int) Math.ceil(r + 0.5);
        int n = (2 * reach + 1) * (2 * reach + 1);
        int[] dx = new int[n], dy = new int[n];
        float[] w = new float[n];
        int k = 0;
        double sum = 0;
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                // scatter offset o = (x, y); a near point's disc is rotated by 180°; an anamorphic disc is an upright
                // oval, as narrow as the squeeze
                double ox = (near ? -x : x) * s.squeeze(), oy = near ? -y : y;
                double rr = Math.hypot(ox, oy);
                double edge = edge(s, Math.atan2(oy, ox), r);
                if (squeeze < 1) {
                    double rad = -(x * ux + y * uy), tan = x * uy - y * ux;
                    rr = Math.hypot(rad / squeeze, tan);
                    edge = r;
                }
                double cover = Math.min(1, Math.max(0, edge + 0.5 - rr)); // anti-aliased rim
                if (clipShift > 0) {
                    // cat's eye: also inside a circle shifted towards the frame centre
                    double cx = x - ux * clipShift, cy = y - uy * clipShift;
                    cover = Math.min(cover, Math.max(0, r * 1.05 + 0.5 - Math.hypot(cx, cy)));
                }
                if (cover <= 0) continue;
                float wt = (float) (cover * profile(s, Math.min(1, rr / Math.max(0.5, edge)), near)
                        * dust(s, ox / Math.max(0.5, r), oy / Math.max(0.5, r)));
                if (wt <= 0) continue;
                dx[k] = x;
                dy[k] = y;
                w[k] = wt;
                sum += wt;
                k++;
            }
        }
        float inv = (float) (1 / Math.max(1e-9, sum));
        for (int i = 0; i < k; i++) w[i] *= inv;
        return new Kernel(java.util.Arrays.copyOf(dx, k), java.util.Arrays.copyOf(dy, k), java.util.Arrays.copyOf(w, k), reach);
    }
}
