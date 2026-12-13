package dev.hackdanel.realcamera.processing;

/**
 * CMYK print simulation for a printer with empty cartridges. The image is converted through a simple
 * subtractive CMYK model; an unavailable channel cannot put ink on the page. If black is unavailable,
 * its density is approximated with the remaining colour inks, which makes shadows lighter and tinted.
 */
public final class InkMix {
    private static final double K_TO_CMY = 0.85;

    private InkMix() {}

    public static int apply(int rgb, boolean noCyan, boolean noMagenta, boolean noYellow, boolean noBlack) {
        double r = ((rgb >> 16) & 0xFF) / 255.0;
        double g = ((rgb >> 8) & 0xFF) / 255.0;
        double b = (rgb & 0xFF) / 255.0;
        double k = 1 - Math.max(r, Math.max(g, b));
        double d = 1 - k + 1e-9;
        double c = (1 - r - k) / d;
        double m = (1 - g - k) / d;
        double y = (1 - b - k) / d;

        if (noCyan) c = 0;
        if (noMagenta) m = 0;
        if (noYellow) y = 0;
        if (noBlack && k > 0) {
            double transfer = k * K_TO_CMY;
            int available = (noCyan ? 0 : 1) + (noMagenta ? 0 : 1) + (noYellow ? 0 : 1);
            if (available > 0) {
                if (!noCyan) c += (1 - c) * transfer;
                if (!noMagenta) m += (1 - m) * transfer;
                if (!noYellow) y += (1 - y) * transfer;
            }
            k = 0;
        }

        int outR = channel((1 - c) * (1 - k));
        int outG = channel((1 - m) * (1 - k));
        int outB = channel((1 - y) * (1 - k));
        return (rgb & 0xFF000000) | outR << 16 | outG << 8 | outB;
    }

    private static int channel(double value) {
        return (int) Math.round(Math.max(0, Math.min(1, value)) * 255);
    }
}
