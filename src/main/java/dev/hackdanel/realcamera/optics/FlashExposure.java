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
     * @param meteredEv   ambient EV the camera metered (bright light: fill flash)
     */
    public record Setup(double gn, double iso, double fNumber, double subjectM, double seconds, double syncS,
                        boolean hss, double lightLossEv, double compEv, double meteredEv) {
    }

    /**
     * @param at1m      exposure the flash makes at 1 m (falls off with 1/d²)
     * @param power     share of full power fired (1/128..1)
     * @param emittedGn guide number really given (what other players see)
     * @param top       share of the frame, from the top, the flash lights (the rest is shaded by the curtain)
     */
    public record Result(double at1m, double power, double emittedGn, double top) {
        public static final Result NONE = new Result(0, 0, 0, 1);
    }

    /** TTL: the pre-flash is metered through the lens and the power raised until the subject is exposed right. */
    public static Result solve(Setup s) {
        double gnIso = s.gn() * Math.sqrt(s.iso() / 100);
        double d = Math.max(0.5, s.subjectM());
        double efficiency = Math.pow(2, -s.lightLossEv()) * hssEfficiency(s.seconds(), s.syncS(), s.hss());
        double full = Math.pow(gnIso / (s.fNumber() * d), 2) * efficiency; // at the subject at full power
        double target = Math.pow(2, s.compEv()) * fillShare(s.meteredEv());
        double power = Math.max(MIN_POWER, Math.min(1, target / full));
        double at1m = power * Math.pow(gnIso / s.fNumber(), 2) * efficiency;
        return new Result(at1m, power, s.gn() * Math.sqrt(power), curtainTop(s.seconds(), s.syncS(), s.hss()));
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
     * Balanced fill flash: in bright light the flash only opens the shadows, so TTL aims a stop lower; in the dark it
     * is the main light. The change is gradual from EV 9 to EV 11 (the old switch sat at EV 10).
     */
    public static double fillShare(double meteredEv) {
        double t = Math.max(0, Math.min(1, (meteredEv - 9) / 2));
        return Math.pow(2, -t);
    }

    /**
     * Light share of a flash at an angle from its axis (cosine): a flash head covers about the angle of a normal lens,
     * full inside ~30°, gone by ~60°, plus a little spill.
     */
    public static double cone(double cos) {
        double c = Math.max(0, Math.min(1, (cos - 0.5) / 0.35));
        return 0.04 + 0.96 * c * c * (3 - 2 * c);
    }

    /**
     * AUTO flash fires when the ambient exposure would be slower than the hand can hold ({@link
     * Optics#handheldLimit}), not at a fixed light level.
     */
    public static boolean autoFires(double programSeconds, double handheldLimitS) {
        return programSeconds > handheldLimitS * 1.0001;
    }
}
