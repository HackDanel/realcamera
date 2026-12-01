package dev.hackdanel.realcamera.spec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.hackdanel.realcamera.optics.AfPoints;
import dev.hackdanel.realcamera.registry.RCRegistries;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/** Everything that defines a camera body model. Loaded from data/<ns>/realcamera/camera_body/*.json. */
public record CameraBodySpec(
        Info info,
        ResourceKey<MountSpec> mount,
        SensorSpec sensor,
        Finder viewfinder,
        Shutter shutter,
        Af af,
        float ibisStops,
        ResourceKey<BatteryTypeSpec> batteryType,
        float batteryDrain,
        List<String> cardForms,
        int weatherSealing,
        List<ResourceKey<ColorProfileSpec>> colorProfiles,
        Flash flash,
        ResourceLocation model,
        Optional<Film> film,
        Optional<ResourceKey<LensSpec>> fixedLens
) {
    /** Compact cameras with a built-in lens (X100VI, Q3, T2): the lens is part of the body and cannot be removed. */
    public boolean hasFixedLens() {
        return fixedLens.isPresent();
    }

    /**
     * Film body: format ("135" or "120"), whether the shutter is mechanical (works without a battery; then the
     * battery only powers the light meter), the exposure modes the body has ("auto", "p", "a", "s", "m") and its
     * light meter: "battery" (needs charge), "selenium" (no battery, Zenit-E) or "none" (Hasselblad 500C/M).
     * isoDial: how the film speed gets to the meter: "manual" (an ASA/ISO dial the photographer sets; starts at
     * the box speed of the loaded film and stays where it was set when the roll changes), "dx_override" (reads the
     * DX code, can be overridden: EOS-1V), "dx" (DX code only, locked: Contax T2) or "none" (no meter, nothing to
     * set: Hasselblad 500C/M).
     */
    public record Film(String format, boolean mechanical, List<String> modes, String meter, String isoDial) {
        public static final String DIAL_MANUAL = "manual", DIAL_DX_OVERRIDE = "dx_override", DIAL_DX = "dx", DIAL_NONE = "none";
        public static final List<String> ALL_MODES = List.of("auto", "p", "a", "s", "m");
        public static final Codec<Film> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("format", "135").forGetter(Film::format),
                Codec.BOOL.optionalFieldOf("mechanical", false).forGetter(Film::mechanical),
                Codec.STRING.listOf().optionalFieldOf("modes", ALL_MODES).forGetter(Film::modes),
                Codec.STRING.optionalFieldOf("meter", "battery").forGetter(Film::meter),
                Codec.STRING.optionalFieldOf("iso_dial", DIAL_MANUAL).forGetter(Film::isoDial)
        ).apply(i, Film::new));

        /** The photographer can change the rated speed (manual dial or DX override). */
        public boolean isoAdjustable() {
            return DIAL_MANUAL.equals(isoDial) || DIAL_DX_OVERRIDE.equals(isoDial);
        }
    }

    private static final String[] MODE_NAMES = {"auto", "p", "a", "s", "m"};

    /** Exposure modes this body offers (CameraSettings.MODE_* values, in order). Digital bodies have them all. */
    public List<Integer> exposureModes() {
        List<Integer> out = new java.util.ArrayList<>();
        for (int m = 0; m < MODE_NAMES.length; m++) {
            if (film.isEmpty() || film.get().modes().contains(MODE_NAMES[m])) out.add(m);
        }
        return out.isEmpty() ? List.of(MODE_NAMES.length - 1) : out;
    }

    /** The mode to use when {@code mode} is not available on this body: the next one that is. */
    public int coerceMode(int mode) {
        List<Integer> modes = exposureModes();
        if (modes.contains(mode)) return mode;
        for (int m : modes) if (m > mode) return m;
        return modes.get(0);
    }

    /** Light meter kind: digital bodies always meter through the sensor. */
    public String meter() {
        return film.map(Film::meter).orElse("sensor");
    }

    /**
     * Shutter types (CameraSettings.SHUTTER_MECH, _EFCS, _ELECTRONIC) this body can use. DSLRs and film bodies
     * have no electronic shutter for stills here; EFCS needs a focal-plane shutter with the efcs flag; R8/R50
     * style bodies have no fully mechanical mode.
     */
    public List<Integer> shutterTypes() {
        List<Integer> out = new java.util.ArrayList<>();
        Shutter sh = shutter;
        if (sh.hasMechanical() && sh.fullMech()) out.add(0);
        if (sh.hasMechanical() && sh.efcs() && !sh.leaf()) out.add(1);
        boolean electronic = !isFilm() && info.type() != BodyType.DSLR && sh.elecMin() > 0;
        if (electronic || out.isEmpty()) out.add(2);
        return out;
    }

    public int coerceShutterType(int type) {
        List<Integer> types = shutterTypes();
        if (types.contains(type)) return type;
        for (int t : types) if (t > type) return t;
        return types.get(0);
    }

    /** Storage built into the body (Hasselblad X2D's SSD): the card slot is filled by the body and locked. */
    public boolean internalStorage() {
        return !cardForms.isEmpty() && cardForms.stream().allMatch(f -> f.startsWith("internal"));
    }

    public boolean isFilm() {
        return film.isPresent();
    }

    /** Built-in flash guide number (0 = none) and the fastest shutter speed a flash syncs at (s). */
    public record Flash(float builtInGn, float sync) {
        public static final Codec<Flash> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.optionalFieldOf("built_in_gn", 0f).forGetter(Flash::builtInGn),
                Codec.FLOAT.optionalFieldOf("sync", 1 / 250f).forGetter(Flash::sync)
        ).apply(i, Flash::new));
        public static final Flash DEFAULT = new Flash(0, 1 / 250f);
    }

    /** Identity: brand, EXIF Make/Model written into exported JPEGs, tier and body type. */
    public record Info(String brand, String exifMake, String exifModel, String tier, BodyType type) {
        public static final Codec<Info> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("brand").forGetter(Info::brand),
                Codec.STRING.fieldOf("exif_make").forGetter(Info::exifMake),
                Codec.STRING.fieldOf("exif_model").forGetter(Info::exifModel),
                Codec.STRING.fieldOf("tier").forGetter(Info::tier),
                BodyType.CODEC.fieldOf("type").forGetter(Info::type)
        ).apply(i, Info::new));
    }

    /**
     * Shutter: fastest mechanical / electronic speed and slowest timed speed (s), rated life, sound set,
     * sensor read-out time of the electronic shutter (rolling-shutter skew), burst rates and buffer depth.
     * mechMin = 0 means the body has no mechanical shutter (Z8/Z9).
     */
    public record Shutter(float mechMin, float elecMin, float max, int ratedLife, String sound, float readoutMs,
                          float burstMech, float burstElec, int bufferShots, boolean efcs, boolean leaf,
                          boolean fullMech) {
        public static final Codec<Shutter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("mech_min").forGetter(Shutter::mechMin),
                Codec.FLOAT.fieldOf("elec_min").forGetter(Shutter::elecMin),
                Codec.FLOAT.optionalFieldOf("max", 30f).forGetter(Shutter::max),
                Codec.INT.fieldOf("rated_life").forGetter(Shutter::ratedLife),
                Codec.STRING.optionalFieldOf("sound", "mirrorless").forGetter(Shutter::sound),
                Codec.FLOAT.optionalFieldOf("readout_ms", 30f).forGetter(Shutter::readoutMs),
                Codec.FLOAT.optionalFieldOf("burst_mech", 5f).forGetter(Shutter::burstMech),
                Codec.FLOAT.optionalFieldOf("burst_elec", 5f).forGetter(Shutter::burstElec),
                Codec.INT.optionalFieldOf("buffer_shots", 30).forGetter(Shutter::bufferShots),
                Codec.BOOL.optionalFieldOf("efcs", true).forGetter(Shutter::efcs),
                Codec.BOOL.optionalFieldOf("leaf", false).forGetter(Shutter::leaf),
                Codec.BOOL.optionalFieldOf("full_mech", true).forGetter(Shutter::fullMech)
        ).apply(i, Shutter::new));

        public boolean hasMechanical() {
            return mechMin > 0;
        }

        /**
         * Fastest flash sync with the electronic shutter (s), or 0 if a flash cannot fire with it: only sensors
         * read out fast enough (stacked, ≤ 8 ms) expose the whole frame at once for the flash pulse.
         */
        public float electronicFlashSync() {
            if (readoutMs <= 0 || readoutMs > 8) return 0;
            return Math.max(readoutMs * 1.2f / 1000f, 1 / 250f);
        }
    }

    private static final Codec<AfPoints> AF_POINTS = RecordCodecBuilder.<AfPoints>create(i -> i.group(
            Codec.INT.listOf().fieldOf("rows").forGetter(AfPoints::rows),
            Codec.FLOAT.fieldOf("u").forGetter(AfPoints::u),
            Codec.FLOAT.fieldOf("v").forGetter(AfPoints::v)
    ).apply(i, AfPoints::new)).validate((AfPoints p) ->
            // an empty layout would leave the viewfinder without a selectable point
            !p.rows().isEmpty() && p.rows().stream().allMatch(n -> n > 0)
                    && p.u() >= 0 && p.u() <= 1 && p.v() >= 0 && p.v() <= 1
                    ? com.mojang.serialization.DataResult.success(p)
                    : com.mojang.serialization.DataResult.error(() -> "AF points need at least one row, each with at least "
                            + "one point, and u/v within 0..1: " + p));

    /**
     * Autofocus: speed multiplier, lowest scene EV it still locks at, subject detection class, AF point layout
     * (optical-finder bodies only).
     */
    public record Af(float speed, float lowLightEv, String subjectDetect, Optional<AfPoints> points) {
        public static final Codec<Af> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.optionalFieldOf("speed", 1f).forGetter(Af::speed),
                Codec.FLOAT.optionalFieldOf("low_light_ev", -3f).forGetter(Af::lowLightEv),
                Codec.STRING.optionalFieldOf("subject_detect", "none").forGetter(Af::subjectDetect),
                AF_POINTS.optionalFieldOf("points").forGetter(Af::points)
        ).apply(i, Af::new));
    }

    /** The AF points of an optical-finder body that has AF; null when the camera focuses on the sensor. */
    @Nullable
    public AfPoints afPoints() {
        return viewfinder == Finder.OVF && af.speed() > 0 ? af.points().orElse(AfPoints.DEFAULT) : null;
    }

    public static final Codec<CameraBodySpec> CODEC = RecordCodecBuilder.create(i -> i.group(
            Info.CODEC.fieldOf("info").forGetter(CameraBodySpec::info),
            ResourceKey.codec(RCRegistries.MOUNT).fieldOf("mount").forGetter(CameraBodySpec::mount),
            SensorSpec.CODEC.fieldOf("sensor").forGetter(CameraBodySpec::sensor),
            Finder.CODEC.fieldOf("viewfinder").forGetter(CameraBodySpec::viewfinder),
            Shutter.CODEC.fieldOf("shutter").forGetter(CameraBodySpec::shutter),
            Af.CODEC.fieldOf("af").forGetter(CameraBodySpec::af),
            Codec.FLOAT.optionalFieldOf("ibis_stops", 0f).forGetter(CameraBodySpec::ibisStops),
            ResourceKey.codec(RCRegistries.BATTERY_TYPE).fieldOf("battery_type").forGetter(CameraBodySpec::batteryType),
            Codec.FLOAT.optionalFieldOf("battery_drain", 1f).forGetter(CameraBodySpec::batteryDrain),
            Codec.STRING.listOf().optionalFieldOf("card_forms", List.of()).forGetter(CameraBodySpec::cardForms),
            Codec.INT.optionalFieldOf("weather_sealing", 0).forGetter(CameraBodySpec::weatherSealing),
            ResourceKey.codec(RCRegistries.COLOR_PROFILE).listOf().fieldOf("color_profiles").forGetter(CameraBodySpec::colorProfiles),
            Flash.CODEC.optionalFieldOf("flash", Flash.DEFAULT).forGetter(CameraBodySpec::flash),
            ResourceLocation.CODEC.fieldOf("model").forGetter(CameraBodySpec::model),
            Film.CODEC.optionalFieldOf("film").forGetter(CameraBodySpec::film),
            ResourceKey.codec(RCRegistries.LENS).optionalFieldOf("fixed_lens").forGetter(CameraBodySpec::fixedLens)
    ).apply(i, CameraBodySpec::new));
}
