package dev.hackdanel.realcamera.optics;

/**
 * The timing and stepping of the camera's automatic series (plan 5.3, taken out of the client's Viewfinder): a focus
 * shift series (focus bracketing) and an exposure bracket share the pace of continuous-high drive and the buffer.
 * Pure Java.
 */
public final class SeriesPlan {
    private SeriesPlan() {}

    /**
     * Next focus distance of a focus shift series: steps are even in dioptres; step width {@code step} moves the focus
     * by step / 5 of the hyperfocal distance's inverse (5: half the depth of field, frames overlapping by half).
     *
     * @return the next distance (m), or a value &le; 0 when the series has reached infinity
     */
    public static double nextFocusM(double focusM, int step, double hyperfocalM) {
        double inv = 1 / Math.max(0.05, focusM) - step * 0.2 / hyperfocalM;
        return inv <= 1e-3 ? -1 : Math.min(1000, 1 / inv);
    }

    /**
     * Seconds to the next frame of a series: as fast as continuous-high drive (at most 6 frames/s), no faster than the
     * last exposure lasted, and waiting for the card once the buffer is full.
     *
     * @param fps        the body's burst rate with the shutter in use
     * @param exposureS  length of the frame just taken (0 for short ones)
     * @param bufferFill frames waiting in the buffer
     * @param bufferCap  frames the buffer holds
     * @param writeRate  frames per second the card takes
     */
    public static double waitS(double fps, double exposureS, double bufferFill, double bufferCap, double writeRate) {
        double cap = Math.max(1, bufferCap);
        double pace = 1 / Math.max(0.5, Math.min(6, fps));
        double card = bufferFill >= cap ? (bufferFill - cap + 1) / Math.max(1e-3, writeRate) : 0;
        return Math.max(Math.max(pace, Math.max(0, exposureS)), card);
    }
}
