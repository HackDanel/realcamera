package dev.hackdanel.realcamera.optics;

/**
 * The camera's own flash: when AUTO fires it, how much light TTL asks for, what high-speed sync costs and how much of
 * the frame the second curtain leaves to the flash above the sync speed. Pure maths, no game classes.
 *
 * <p>Light is given as the exposure the flash makes at the subject relative to a correct exposure (1 = correct),
 * the same unit as {@code ImageParams.Extras.flashAt1m}.
 */
public final class FlashExposure {
    /** The lowest power a flash can be dialled down to. */
    public static final double MIN_POWER = 1 / 128.0;
    /** Entering high-speed sync costs about 1.7 EV (the flash pulses for the whole travel of the slit). */
    public static final double HSS_ENTRY = 0.3;

    private FlashExposure() {
    }

    /**
     * One flash exposure.
     *
     * @param gn          guide number at ISO 100 (metres)
     * @param iso         sensor sensitivity
     * @param fNumber     working aperture
     * @param subjectM    distance TTL exposes for (metres)
     * @param seconds     shutter time
     * @param syncS       fastest synchronised shutter time; 0 = leaf shutter, any speed syncs
     * @param hss         the flash can do high-speed sync
     * @param lightLossEv light lost in filters (the flash passes them like the ambient light)
     * @param compEv      flash exposure compensation
     * @param ambientEv   what the ambient light alone gives the metered area with this exposure, against a correct
     *                    exposure (0 = correct, -3 = three stops under): the flash only adds what is missing
     * @param zoomMm      focal length (35 mm equivalent) the head is zoomed to: the width of its beam
     */
    public record Setup(double gn, double iso, double fNumber, double subjectM, double seconds, double syncS,
                        boolean hss, double lightLossEv, double compEv, double ambientEv, double zoomMm) {
        /** A head zoomed to a 35 mm lens. */
        public Setup(double gn, double iso, double fNumber, double subjectM, double seconds, double syncS,
                     boolean hss, double lightLossEv, double compEv, double ambientEv) {
            this(gn, iso, fNumber, subjectM, seconds, syncS, hss, lightLossEv, compEv, ambientEv, 35);
        }
    }

    /**
     * @param at1m      exposure the flash makes at 1 m (falls off with 1/d²)
     * @param power     share of full power fired (1/128..1)
     * @param emittedGn guide number really given (what other players see)
     * @param top       share of the frame, from the top, the flash lights (the rest is shaded by the curtain)
     * @param share     share of the subject's light that comes from the flash (0..1; auto white balance follows it)
     * @param bounce    light the room sends back everywhere alike, as a share of {@code at1m} ({@link #bounce})
     */
    public record Result(double at1m, double power, double emittedGn, double top, double share, double bounce) {
        public static final Result NONE = new Result(0, 0, 0, 1, 0, 0);
    }

    /**
     * What the pre-flash sees, per metering cell: distance to the surface, its reflectance relative to an average scene
     * (1 = average, snow more, coal less; times the cosine of the light on a slanted surface), the cosine of its direction to the lens axis, and the metering weight (0 for
     * cells that see only sky: they return nothing).
     */
    public record Preflash(double[] distM, double[] reflectance, double[] cosAxis, double[] weight) {
        /**
         * Light the subject reflects back at full power (at 1 m: 1), or NaN if no cell counts. A plain average let the
         * far background, which hardly returns any of the flash, drag the reading down: TTL then fired up to four
         * stops too much and burnt the subject out. Like E-TTL II and i-TTL with the lens's distance information, each
         * cell counts by how close its return is to what a subject at the focus distance would send back (a cell two
         * stops off counts 1/16), and nothing counts brighter than four times that (a block right at the lens in a
         * corner). With nothing near the focus distance (focused at infinity) it is the plain average again.
         */
        double returned(double subjectM, double zoomMm) {
            double expected = 1 / Math.pow(Math.max(0.5, subjectM), 2);
            double sum = 0, ws = 0, plain = 0, plainW = 0;
            boolean near = false;
            for (int i = 0; i < weight.length; i++) {
                if (weight[i] <= 0) continue;
                double d = Math.max(0.5, distM[i]);
                double r = reflectance[i] * cone(cosAxis[i], zoomMm) / (d * d);
                plain += weight[i] * r;
                plainW += weight[i];
                if (!(r > 0) || !(expected > 0)) continue;
                double off = Math.abs(Math.log(r / expected)) / Math.log(2);
                near |= off <= 2;
                double g = weight[i] * Math.pow(2, -off * off);
                sum += g * Math.min(r, 4 * expected);
                ws += g;
            }
            if (plainW <= 0) return Double.NaN;
            return near && ws > 0 ? sum / ws : plain / plainW;
        }
    }

    /**
     * Light that comes back off a room, as a share of the flash's exposure at 1 m, the same on every surface: one
     * bounce in an "integrating sphere" of the room's size. The flash sends out I x Ω (Ω: its beam's solid angle), the
     * room of mean radius r (area 4πr²) reflects ρ of it, again and again: E = I Ω ρ / ((1 - ρ) 4π r²). Only the part
     * of the view that ends within 16 m counts as a room (outdoors nothing comes back). Grey Minecraft walls 3 m away
     * give about 1/200 of I (a subject 2 m away gets 1/4): shadows stay nearly black; a white room 2 m across fills
     * them by a third.
     *
     * @param distM       distance per cell of the whole frame (0 = sky or beyond the meter's reach)
     * @param reflectance reflectance per cell relative to the 0.3 of an average scene
     */
    public static double bounce(double[] distM, double[] reflectance, double zoomMm) {
        int cells = distM.length, near = 0;
        double r2 = 0, refl = 0;
        for (int i = 0; i < cells; i++) {
            if (!(distM[i] > 0) || distM[i] > ROOM_M) continue;
            double d = Math.max(0.5, distM[i]);
            r2 += d * d;
            refl += reflectance[i];
            near++;
        }
        if (near == 0) return 0;
        double enclosed = (double) near / cells;
        double rho = Math.max(0.05, Math.min(0.85, 0.3 * refl / near));
        return enclosed * beamSolidAngle(zoomMm) * rho / ((1 - rho) * 4 * Math.PI * (r2 / near));
    }

    /** How far a surface may be and still count as part of a room that bounces the flash back. */
    public static final double ROOM_M = 16;

    /** Solid angle of the beam, weighted by {@link #cone} (steradians). */
    public static double beamSolidAngle(double zoomMm) {
        double sum = 0;
        int n = 180;
        for (int k = 0; k < n; k++) {
            double a = (k + 0.5) * Math.PI / 2 / n;
            sum += cone(Math.cos(a), zoomMm) * Math.sin(a) * (Math.PI / 2 / n);
        }
        return 2 * Math.PI * sum;
    }

    /** TTL by the focus distance alone (no pre-flash reading). */
    public static Result solve(Setup s) {
        return solve(s, null);
    }

    /**
     * TTL: the pre-flash is metered through the lens and the power raised until the metered area reflects as much as
     * a correct exposure would (a reflected reading: a white wall comes out grey, as with a real camera). Without a
     * pre-flash reading the subject at the focus distance is exposed right.
     */
    public static Result solve(Setup s, Preflash pre) {
        double gnIso = s.gn() * Math.sqrt(s.iso() / 100);
        double efficiency = Math.pow(2, -s.lightLossEv()) * hssEfficiency(s.seconds(), s.syncS(), s.hss());
        double atOneM = Math.pow(gnIso / s.fNumber(), 2) * efficiency;
        double returned = pre == null ? Double.NaN : pre.returned(s.subjectM(), s.zoomMm());
        double bounce = pre == null ? 0 : bounce(pre.distM(), pre.reflectance(), s.zoomMm());
        double d = Math.max(0.5, s.subjectM());
        // at the subject at full power (the pre-flash comes back off the room too)
        double full = (Double.isNaN(returned) ? atOneM / (d * d) : atOneM * returned) + atOneM * bounce;
        double ambient = Math.pow(2, s.ambientEv());
        double target = Math.pow(2, s.compEv()) * balance(ambient);
        double power = Math.max(MIN_POWER, Math.min(1, target / full));
        double at1m = power * Math.pow(gnIso / s.fNumber(), 2) * efficiency;
        double given = power * full;
        return new Result(at1m, power, s.gn() * Math.sqrt(power), curtainTop(s.seconds(), s.syncS(), s.hss()),
                given / (given + ambient), bounce);
    }

    /**
     * High-speed sync: above the sync speed the flash pulses for the whole travel of the slit, so only the part
     * of the light that passes the slit counts: 1.7 EV to enter, then one stop per stop faster. 1 otherwise.
     */
    public static double hssEfficiency(double seconds, double syncS, boolean hss) {
        return syncS > 0 && hss && seconds < syncS ? HSS_ENTRY * seconds / syncS : 1;
    }

    /** Above the sync speed without HSS the second curtain already covers the rest of the frame when it fires. */
    public static double curtainTop(double seconds, double syncS, boolean hss) {
        return syncS > 0 && !hss && seconds < syncS ? Math.max(0, seconds / syncS) : 1;
    }

    /**
     * Balanced flash (i-TTL BL, E-TTL auto fill reduction): the subject is lit by the ambient light and the flash
     * together, so the flash gives only what the ambient leaves missing ({@code ambient} = the ambient exposure of the
     * subject, 1 = correct). Where the ambient alone is about right, the flash is a fill a stop under it: it opens the
     * shadows and the subject comes out about half a stop brighter, as with a real camera. In the dark it is the main
     * light. Before, the flash always aimed at a full exposure in the dark, on top of an ambient exposure the program
     * had already made correct with a slow shutter or a high ISO: a stop over.
     */
    public static double balance(double ambient) {
        double a = Math.max(0, ambient);
        return Math.max(1 - a, 0.5 * Math.min(1, a));
    }

    /** Half the diagonal of a 36 x 24 mm frame (mm): a head zoomed to f covers atan(21.63 / f) off its axis. */
    private static final double HALF_DIAGONAL_MM = 21.63;

    /** Light share at an angle from the axis (cosine) of a head zoomed to a 35 mm lens. */
    public static double cone(double cos) {
        return cone(cos, 35);
    }

    /**
     * Light share of a flash at an angle from its axis (cosine), with the head zoomed to {@code zoomMm} (35 mm
     * equivalent): full over most of that lens's frame, about a fifth of a stop down at its corners, gone at 1.9 times
     * the corner angle, plus a little spill. At 35 mm that is full to ~24°, gone by ~60°.
     */
    public static double cone(double cos, double zoomMm) {
        double corner = Math.atan(HALF_DIAGONAL_MM / Math.max(8, zoomMm));
        double a = Math.acos(Math.max(-1, Math.min(1, cos)));
        double c = Math.max(0, Math.min(1, (corner * 1.9 - a) / (corner * 1.15)));
        return 0.04 + 0.96 * c * c * (3 - 2 * c);
    }

    /**
     * Guide number of a zoom head at {@code zoomMm}: the narrower the beam, the farther it reaches. Makers give the
     * number at the longest zoom; their tables fall about as (zoom / longest)^0.3, within a quarter of a stop (Canon
     * 600EX/EL-5 class: 60 at 200 mm, 58 at 105, 42 at 50, 36 at 35, 28 at 24; Nikon SB-700: 39 at 120, 28 at 35).
     */
    public static double gnAtZoom(double gnAtLongest, double zoomMinMm, double zoomMaxMm, double zoomMm) {
        double z = headZoom(zoomMinMm, zoomMaxMm, zoomMm);
        return gnAtLongest * Math.pow(z / Math.max(1, zoomMaxMm), 0.3);
    }

    /** Where the head zooms for a lens (35 mm equivalent focal length): to the lens, within its range. */
    public static double headZoom(double zoomMinMm, double zoomMaxMm, double lensMm) {
        return Math.max(zoomMinMm, Math.min(zoomMaxMm, lensMm));
    }

    /**
     * AUTO flash fires when the ambient exposure would be slower than the hand can hold ({@link
     * Optics#handheldLimit}), not at a fixed light level.
     */
    public static boolean autoFires(double programSeconds, double handheldLimitS) {
        return programSeconds > handheldLimitS * 1.0001;
    }
}
