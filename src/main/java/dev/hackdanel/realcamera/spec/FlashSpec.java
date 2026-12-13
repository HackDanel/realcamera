package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

/**
 * Hot-shoe flash. gn: guide number at ISO 100 in metres (distance x f-number for a correct exposure at
 * full power) with the head at its longest zoom, as makers give it; recycleS: seconds to recharge after a full-power
 * pop; hss: high-speed sync above the body's sync speed; capacity: full-power pops per battery set; zoomMinMm/zoomMaxMm:
 * the head's zoom range (35 mm equivalent), it follows the lens within it ({@code FlashExposure.gnAtZoom}).
 */
public record FlashSpec(String name, float gn, float recycleS, boolean hss, int capacity, ResourceLocation model,
                        float zoomMinMm, float zoomMaxMm) {
    public static final Codec<FlashSpec> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(FlashSpec::name),
            Codec.FLOAT.fieldOf("gn").forGetter(FlashSpec::gn),
            Codec.FLOAT.optionalFieldOf("recycle_s", 2f).forGetter(FlashSpec::recycleS),
            Codec.BOOL.optionalFieldOf("hss", true).forGetter(FlashSpec::hss),
            Codec.INT.optionalFieldOf("capacity", 300).forGetter(FlashSpec::capacity),
            ResourceLocation.CODEC.fieldOf("model").forGetter(FlashSpec::model),
            Codec.FLOAT.optionalFieldOf("zoom_min_mm", 24f).forGetter(FlashSpec::zoomMinMm),
            Codec.FLOAT.optionalFieldOf("zoom_max_mm", 105f).forGetter(FlashSpec::zoomMaxMm)
    ).apply(i, FlashSpec::new));
}
