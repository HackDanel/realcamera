package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** What kind of camera a body is (plan M5: a typo in a body JSON fails the datapack load). */
public enum BodyType implements StringRepresentable {
    MIRRORLESS("mirrorless"), DSLR("dslr"), RANGEFINDER("rangefinder"), MEDIUM_FORMAT("medium_format"),
    FIXED_LENS("fixed_lens"), FILM_SLR("film_slr"), FILM_RANGEFINDER("film_rangefinder"),
    FILM_COMPACT("film_compact"), FILM_MEDIUM_FORMAT("film_medium_format");

    public static final Codec<BodyType> CODEC = StringRepresentable.fromEnum(BodyType::values);

    private final String id;

    BodyType(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }
}
