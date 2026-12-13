package dev.hackdanel.realcamera.gameplay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DarkroomTest {
    @Test
    void changingBagProtectsOnlyWhenHeldWithTheCamera() {
        assertTrue(Darkroom.changingBagCoversFilm(true, false, false, true));
        assertTrue(Darkroom.changingBagCoversFilm(false, true, true, false));
        assertFalse(Darkroom.changingBagCoversFilm(true, true, false, false));
        assertFalse(Darkroom.changingBagCoversFilm(false, false, true, true));
        assertFalse(Darkroom.changingBagCoversFilm(true, false, true, false));
    }
}
