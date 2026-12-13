package dev.hackdanel.realcamera.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-only settings (realcamera-client.toml). */
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue AUTO_EXPORT = BUILDER
            .comment("Save every photo as a full-resolution JPEG with EXIF into screenshots/realcamera/")
            .define("autoExport", true);

    public static final ModConfigSpec.IntValue TEXTURE_CACHE_MB = BUILDER
            .comment("VRAM budget for photo textures shown in frames and in hand, in megabytes")
            .defineInRange("textureCacheMb", 256, 32, 4096);

    public static final ModConfigSpec.BooleanValue LIVE_DEPTH_OF_FIELD = BUILDER
            .comment("Blur the viewfinder like the photo will be: depth of field at the set aperture and focus, live")
            .define("liveDepthOfField", true);

    public static final ModConfigSpec.DoubleValue CAPTURE_SCALE = BUILDER
            .comment("Share of the sensor's resolution a photo is rendered at (lower = faster bursts, smaller files)")
            .defineInRange("captureScale", 1.0, 0.25, 1.0);

    public static final ModConfigSpec.BooleanValue CAPTURE_AT_WINDOW_SIZE = BUILDER
            .comment("Render photos at the window's size instead of the sensor's (no window resize: faster, but every",
                    "camera gives the window's resolution). Always on with a shader pack.")
            .define("captureAtWindowSize", false);

    public static final ModConfigSpec.IntValue RAY_GRID = BUILDER
            .comment("Width of the ray grid for depth, light and shadows per photo (fewer rays = shorter freeze at the shutter)")
            .defineInRange("rayGrid", 192, 96, 320);

    public static final ModConfigSpec.EnumValue<dev.hackdanel.realcamera.processing.GpuBlur.Mode> BLUR_DEVICE = BUILDER
            .comment("Where the photo's depth of field is computed: AUTO measures once and keeps the faster, GPU or CPU")
            .defineEnum("blurDevice", dev.hackdanel.realcamera.processing.GpuBlur.Mode.AUTO);

    public static final ModConfigSpec.ConfigValue<String> BLUR_DEVICE_LEARNED = BUILDER
            .comment("What AUTO decided (gpu/cpu); clear it to measure again")
            .define("blurDeviceLearned", "", o -> o instanceof String v && (v.isEmpty() || v.equals("gpu") || v.equals("cpu")));

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** Hands the depth-of-field device choice to {@link dev.hackdanel.realcamera.processing.GpuBlur}. */
    public static void applyBlurDevice() {
        String learned = BLUR_DEVICE_LEARNED.get();
        dev.hackdanel.realcamera.processing.GpuBlur.configure(BLUR_DEVICE.get(),
                learned.isEmpty() ? null : learned.equals("gpu"), gpu -> {
                    BLUR_DEVICE_LEARNED.set(gpu ? "gpu" : "cpu");
                    BLUR_DEVICE_LEARNED.save();
                });
    }

    private ClientConfig() {}
}
