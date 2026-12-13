package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/**
 * How a camera body shows its picture (plan M5: an enum, so a typo in a body JSON fails the datapack load with a clear
 * message instead of making the camera silently behave like another kind).
 */
public enum Finder implements StringRepresentable {
    /** Electronic viewfinder: the live picture with the photo's look. */
    EVF("evf"),
    /** Optical reflex finder: focuses and meters wide open, shows only what the eye sees. */
    OVF("ovf"),
    /** Optical with an electronic overlay (X100): shows the live picture like an EVF. */
    HYBRID("hybrid"),
    /** No finder, only the rear screen. */
    NONE("none"),
    /** Rangefinder: a wider window with frame lines, focus by the rangefinder patch. */
    RANGEFINDER("rangefinder");

    public static final Codec<Finder> CODEC = StringRepresentable.fromEnum(Finder::values);

    private final String id;

    Finder(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    /** The picture is shown on a screen (EVF, hybrid or rear screen). */
    public boolean electronic() {
        return this == EVF || this == HYBRID || this == NONE;
    }

    /** The lens is looked through wide open (reflex) or not at all (rangefinder): it focuses wide open. */
    public boolean focusesWideOpen() {
        return this == OVF || this == RANGEFINDER;
    }
}
