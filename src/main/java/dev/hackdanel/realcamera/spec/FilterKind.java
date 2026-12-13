package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** What a screw-in filter does (plan M5: a typo in a filter JSON fails the datapack load). */
public enum FilterKind implements StringRepresentable {
    ND("nd"), CPL("cpl"), UV("uv"),
    /** Per-channel colour filter (also 80A/85 conversion filters). */
    COLOR("color"),
    /** Diffusion (Black Mist). */
    MIST("mist"),
    /** Graduated ND: darker towards the top. */
    GND("gnd"),
    /** Star cross: rays from point-like lights. */
    STAR("star");

    public static final Codec<FilterKind> CODEC = StringRepresentable.fromEnum(FilterKind::values);

    private final String id;

    FilterKind(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }
}
