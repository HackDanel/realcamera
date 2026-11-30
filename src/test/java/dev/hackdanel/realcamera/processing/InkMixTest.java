package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InkMixTest {
    @Test
    void missingColourRemovesItFromMixedColours() {
        assertEquals(0xFFFFFF00, InkMix.apply(0xFFFF0000,
                false, true, false, false)); // red ink is magenta + yellow
        assertEquals(0xFFFF00FF, InkMix.apply(0xFFFF0000,
                false, false, true, false)); // without yellow red becomes magenta
        assertEquals(0xFFFF0000, InkMix.apply(0xFFFF0000,
                true, false, false, false)); // red does not use cyan
    }

    @Test
    void missingBlackUsesLighterNeutralCmy() {
        int gray = InkMix.apply(0xFF808080, false, false, false, true);
        assertEquals((gray >> 16) & 0xFF, (gray >> 8) & 0xFF);
        assertEquals((gray >> 8) & 0xFF, gray & 0xFF);
        assertTrue(((gray >> 16) & 0xFF) > 128);

        int black = InkMix.apply(0xFF000000, false, false, false, true);
        assertEquals((black >> 16) & 0xFF, (black >> 8) & 0xFF);
        assertEquals((black >> 8) & 0xFF, black & 0xFF);
        assertTrue((black & 0xFF) > 0);
    }

    @Test
    void fullInkKeepsTheOriginalColour() {
        assertEquals(0xFF3579BD, InkMix.apply(0xFF3579BD, false, false, false, false));
        assertEquals(0xFFFFFFFF, InkMix.apply(0xFFFFFFFF, true, true, true, true));
    }
}
