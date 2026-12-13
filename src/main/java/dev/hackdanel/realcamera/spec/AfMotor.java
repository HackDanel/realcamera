package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** A lens's focus drive (plan M5); {@code NONE}: manual focus only. */
public enum AfMotor implements StringRepresentable {
    NONE("none"), SLOW("slow"), STEPPING("stepping"), LINEAR("linear"), FAST("fast");

    public static final Codec<AfMotor> CODEC = StringRepresentable.fromEnum(AfMotor::values);

    private final String id;

    AfMotor(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }
}
