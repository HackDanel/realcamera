package dev.hackdanel.realcamera.client.dev;

import dev.hackdanel.realcamera.RealCamera;
import dev.hackdanel.realcamera.block.DisplayBlock;
import dev.hackdanel.realcamera.blockentity.ComputerBlockEntity;
import dev.hackdanel.realcamera.camera.CameraHelper;
import dev.hackdanel.realcamera.client.camera.Viewfinder;
import dev.hackdanel.realcamera.client.capture.PhotoCapture;
import dev.hackdanel.realcamera.client.editor.StackJob;
import dev.hackdanel.realcamera.client.photo.CardListings;
import dev.hackdanel.realcamera.client.screen.ComputerScreen;
import dev.hackdanel.realcamera.component.CameraParts;
import dev.hackdanel.realcamera.component.CameraSettings;
import dev.hackdanel.realcamera.item.RCStacks;
import dev.hackdanel.realcamera.optics.ExposureScales;
import dev.hackdanel.realcamera.photo.PhotoMeta;
import dev.hackdanel.realcamera.registry.RCBlocks;
import dev.hackdanel.realcamera.registry.RCComponents;
import dev.hackdanel.realcamera.registry.RCItems;
import dev.hackdanel.realcamera.registry.RCRegistries;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Depth-of-field check (-Drealcamera.autotest=dof): a low-angle shot across a grass meadow at f/1.8 with a cow in
 * focus, then focused on the grass close by. Look at the photos and realcamera_debug/depth*.jpg afterwards.
 */
@EventBusSubscriber(modid = RealCamera.MODID, value = Dist.CLIENT)
public final class DofAutotest {
    private static final String SCENARIO = System.getProperty("realcamera.autotest", "");
    private static final boolean ENABLED = "dof".equals(SCENARIO) || "ev".equals(SCENARIO);

    private record Step(String label, Runnable action, int delay, BooleanSupplier until, int timeout) {}

    private static final Deque<Step> steps = new ArrayDeque<>();
    private static boolean worldRequested, scripted;
    private static volatile String pendingScreenshot;
    private static int wait, polled;

    private DofAutotest() {}

    static void log(String msg, Object... args) {
        RealCamera.LOGGER.info("[autotest] " + msg, args);
    }

    private static void step(String label, Runnable r, int waitTicks) {
        steps.add(new Step(label, r, waitTicks, null, 0));
    }

    private static void until(String label, BooleanSupplier cond, int timeout) {
        steps.add(new Step(label, () -> {}, 0, cond, timeout));
    }

    private static void server(Consumer<ServerPlayer> action) {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        server.execute(() -> action.accept(server.getPlayerList().getPlayers().get(0)));
    }

    private static void cmd(ServerPlayer p, String command) {
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }

    private static volatile BlockPos nightBase;
    private static volatile String blurCompare;

    /** One synthetic frame developed with the GPU layers and with Java's, off the render thread (the GPU steps run on it). */
    private static void compareBlurPaths() {
        Thread t = new Thread(() -> {
            int w = 960, h = 640;
            float[] img = new float[w * h * 3], depth = new float[w * h];
            java.util.SplittableRandom r = new java.util.SplittableRandom(3);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    float v = 0.1f + 0.3f * (((x / 24) + (y / 24)) & 1) + 0.05f * (float) r.nextDouble();
                    img[i * 3] = v;
                    img[i * 3 + 1] = v * 0.9f;
                    img[i * 3 + 2] = v * 0.8f;
                    depth[i] = x > w / 3 && x < 2 * w / 3 && y > h / 3 ? 3f : y < h / 4 ? 1.2f : 30f;
                }
            }
            for (int k = 0; k < 60; k++) {
                int i = (r.nextInt(h) * w + r.nextInt(w)) * 3;
                img[i] = img[i + 1] = img[i + 2] = 20; // small bright lights
            }
            var p = dev.hackdanel.realcamera.processing.ImageParams.neutral().withFocus(85, 1.8, 3);
            dev.hackdanel.realcamera.processing.GpuBlur.configure(dev.hackdanel.realcamera.processing.GpuBlur.Mode.GPU, null, null);
            float[] gpu = dev.hackdanel.realcamera.processing.ImagePipeline.developLinear(img.clone(), depth.clone(), null, w, h, p);
            boolean onGpu = dev.hackdanel.realcamera.processing.GpuBlur.lastOnGpu();
            dev.hackdanel.realcamera.processing.GpuBlur.configure(dev.hackdanel.realcamera.processing.GpuBlur.Mode.CPU, null, null);
            float[] cpu = dev.hackdanel.realcamera.processing.ImagePipeline.developLinear(img.clone(), depth.clone(), null, w, h, p);
            dev.hackdanel.realcamera.config.ClientConfig.applyBlurDevice();
            double sum = 0, max = 0;
            for (int i = 0; i < gpu.length; i++) {
                double d = Math.abs(Math.min(1, gpu[i]) - Math.min(1, cpu[i]));
                sum += d;
                max = Math.max(max, d);
            }
            double mean = sum / gpu.length;
            blurCompare = !onGpu ? "INFO gpu vs cpu: the graphics card path did not run here"
                    : (mean < 0.01 ? "PASS" : "FAIL") + String.format(java.util.Locale.ROOT,
                    " gpu vs cpu depth of field: mean difference %.2e, max %.2e", mean, max);
        }, "autotest blur compare");
        t.setDaemon(true);
        t.start();
    }

    /** Wear put on the next cameras' lens (issue #20), and their exposure compensation (thirds). */
    private static volatile float lensDamage;
    private static volatile int evCompThirds;

    private static ItemStack camera(String lens, double fNumber, float focusM) {
        return camera("sony_a7iv", lens, null, fNumber, focusM);
    }

    private static ItemStack camera(String bodyKey, String lens, String adapter, double fNumber, float focusM) {
        Minecraft mc = Minecraft.getInstance();
        var regs = mc.level.registryAccess();
        var body = regs.lookupOrThrow(RCRegistries.CAMERA_BODY)
                .getOrThrow(ResourceKey.create(RCRegistries.CAMERA_BODY, RealCamera.id(bodyKey)));
        ItemStack cam = RCStacks.kit(regs, body).orElseThrow();
        ItemStack lensStack = RCStacks.lens(ResourceKey.create(RCRegistries.LENS, RealCamera.id(lens)));
        if (lensDamage > 0) lensStack.set(RCComponents.DAMAGE.get(), lensDamage);
        CameraParts parts = cam.get(RCComponents.CAMERA_PARTS.get()).with(CameraParts.SLOT_LENS, lensStack);
        if (adapter != null) {
            parts = parts.with(CameraParts.SLOT_ADAPTER,
                    RCStacks.adapter(ResourceKey.create(RCRegistries.MOUNT_ADAPTER, RealCamera.id(adapter))));
        }
        cam.set(RCComponents.CAMERA_PARTS.get(), parts);
        cam.set(RCComponents.CAMERA_SETTINGS.get(), CameraSettings.DEFAULT.withMode(CameraSettings.MODE_A)
                .withApertureIndex(ExposureScales.nearestAperture(fNumber)).withFocusMode(CameraSettings.FOCUS_MF)
                .withFocusDistance(focusM).withEvComp(evCompThirds));
        return cam;
    }

    /** Issue #23: whether the server's analysis of the newest photo carries a flag. */
    private static void analysisFlag(String label, String flag, boolean expected) {
        step("analysis " + label, () -> server(p -> {
            var newest = dev.hackdanel.realcamera.photo.PhotoStorage.index(p.server).all().stream()
                    .map(dev.hackdanel.realcamera.photo.PhotoIndex.Entry::meta)
                    .max(java.util.Comparator.comparingLong(PhotoMeta::createdMillis));
            var a = newest.flatMap(PhotoMeta::analysis);
            boolean has = a.map(x -> x.has(dev.hackdanel.realcamera.gameplay.PhotoConditions.flag(flag))).orElse(false);
            log((a.isPresent() && has == expected ? "PASS" : "FAIL") + " analysis {}: {} {} (flags {}, subjects {})", label,
                    flag, has, a.map(PhotoMeta.Analysis::flags).orElse(-1), a.map(PhotoMeta.Analysis::subjects).orElse(List.of()));
        }), 40);
    }

    private static void shoot(String label, String lens, double fNumber, float focusM) {
        shoot(label, "sony_a7iv", lens, null, fNumber, focusM);
    }

    private static void shoot(String label, String body, String lens, String adapter, double fNumber, float focusM) {
        step("give " + label, () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera(body, lens, adapter, fNumber, focusM);
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
        }, 10);
        step("raise " + label, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder " + label, Viewfinder::isActive, 60);
        step("settle " + label, () -> {}, 30);
        step("viewfinder screenshot " + label, () -> pendingScreenshot = "vf_" + label.replace(' ', '_'), 5);
        step("shoot " + label, Viewfinder::debugPressShutter, 5);
        until("started " + label, PhotoCapture::busy, 80);
        until("stored " + label, () -> !PhotoCapture.busy(), 1200);
        step("lower " + label, () -> {
            Minecraft.getInstance().options.keyUse.setDown(false);
            log("PASS shot {}", label);
        }, 40);
    }

    /** A photo with the camera already raised (the light volume of the finder is ready). */
    private static void photoHere(String label) {
        step("shoot " + label, Viewfinder::debugPressShutter, 5);
        until("started " + label, PhotoCapture::busy, 80);
        until("stored " + label, () -> !PhotoCapture.busy(), 1200);
        step("after " + label, () -> log("PASS shot {}", label), 10);
    }

    private static String f4(double v) {
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }

    /** Aim, log the contrast the AF sees, focus; {@code locks} null = only report. */
    private static void afCheck(String label, float pitch, Boolean locks) {
        step("aim " + label, () -> {
            var p = Minecraft.getInstance().player;
            p.setXRot(pitch);
            p.xRotO = pitch;
        }, 30);
        for (int i = 0; i < 3; i++) {
            step("contrast " + label, () -> log("contrast {} = {} (blocks 1/2/3/4: {} {} {} {})", label,
                    f4(dev.hackdanel.realcamera.client.hud.FrameSampler.contrastAt(0, 0, 0.06)),
                    f4(dev.hackdanel.realcamera.client.hud.FrameSampler.contrastAt(0, 0, 0.06, 1)),
                    f4(dev.hackdanel.realcamera.client.hud.FrameSampler.contrastAt(0, 0, 0.06, 2)),
                    f4(dev.hackdanel.realcamera.client.hud.FrameSampler.contrastAt(0, 0, 0.06, 3)),
                    f4(dev.hackdanel.realcamera.client.hud.FrameSampler.contrastAt(0, 0, 0.06, 4))), 5);
        }
        step("focus " + label, Viewfinder::debugPressShutter, 6);
        step("mid-focus screenshot " + label, () -> pendingScreenshot = "af_" + label, 2);
        until("af done " + label, () -> Viewfinder.afState() == Viewfinder.AF_LOCKED || Viewfinder.afState() == Viewfinder.AF_FAILED, 120);
        step("result " + label, () -> {
            boolean locked = Viewfinder.afState() == Viewfinder.AF_LOCKED;
            String what = locked ? "locked at " + Viewfinder.focusDistance() + " m" : "failed";
            if (locks == null) {
                log("INFO af {}: {}", label, what);
            } else {
                log(locked == locks ? "PASS af {}: {}" : "FAIL af {}: {}", label, what);
            }
        }, 2);
        until("stored " + label, () -> !PhotoCapture.busy(), 1200);
        step("after " + label, () -> {}, 20);
    }

    /** Merge the focus shift series on a computer ({@link StackJob}, the path behind its "Stack" button). */
    private static void stackSeries() {
        stackSeries(5, false);
    }

    /** The last {@code n} shots merged on a computer; {@code hdr}: as an exposure bracket (the "HDR" button). */
    private static void stackSeries(int n, boolean hdr) {
        String done = hdr ? "gui.realcamera.computer.hdr_merged" : "gui.realcamera.computer.stacked";
        step("computer", () -> server(p -> {
            computer = p.blockPosition().offset(2, 0, 1);
            p.serverLevel().setBlockAndUpdate(computer, RCBlocks.COMPUTER.get().defaultBlockState()
                    .setValue(DisplayBlock.FACING, Direction.WEST));
            var be = (ComputerBlockEntity) p.serverLevel().getBlockEntity(computer);
            ItemStack card = CameraHelper.parts(p.getInventory().getItem(0)).card().copy();
            card.get(RCComponents.CARD.get()).id().ifPresent(id -> stackCard = id);
            be.items().setStackInSlot(ComputerBlockEntity.SLOT_CARD_A, card);
            // the camera's card may need a reader the computer has not got built in
            be.items().setStackInSlot(ComputerBlockEntity.SLOT_READER, new ItemStack(RCItems.CFEXPRESS_READER.get()));
        }), 20);
        step("open computer", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 1;
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(computer), Direction.WEST, computer, false));
        }, 10);
        until("computer screen", () -> Minecraft.getInstance().screen instanceof ComputerScreen, 60);
        step("list card", () -> CardListings.refresh(stackCard), 20);
        until("series listed", () -> listing().size() >= n, 200);
        step("stack", () -> {
            List<PhotoMeta> all = listing();
            // the series is the last n shots on the card
            List<PhotoMeta> series = all.stream().sorted(Comparator.comparingLong(PhotoMeta::createdMillis))
                    .skip(Math.max(0, all.size() - n)).toList();
            if (hdr) log("bracket exposures {}", series.stream().map(m -> m.exif().shutter() + "s/" + m.exif().iso()).toList());
            stackBefore = all.size();
            stackSources = series.stream().map(PhotoMeta::id).toList();
            StackJob.start(series, computer, 0, hdr, key -> {
                stackStatus = key;
                log("stack status {}", key);
                if (done.equals(key)) CardListings.refresh(stackCard);
            });
        }, 5);
        until("stacked photo on the card", () -> listing().size() > stackBefore, 2400);
        step("stack check", () -> {
            var merged = listing().stream()
                    .filter(m -> m.editedFrom().filter(stackSources::contains).isPresent()).findFirst();
            boolean ok = listing().size() == stackBefore + 1 && merged.isPresent() && done.equals(stackStatus);
            log((ok ? "PASS " : "FAIL ") + (hdr ? "HDR merge" : "focus stack") + ": {} ({} -> {} photos)",
                    ok ? merged.get().id() : stackStatus, stackBefore, listing().size());
        }, 5);
        step("close computer", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.screen.onClose();
            mc.player.getInventory().selected = 0;
        }, 10);
        step("remove computer", () -> server(p -> {
            var be = (ComputerBlockEntity) p.serverLevel().getBlockEntity(computer);
            for (int i = 0; i < be.items().getSlots(); i++) be.items().setStackInSlot(i, ItemStack.EMPTY);
            p.serverLevel().removeBlock(computer, false);
        }), 10);
    }

    private static List<PhotoMeta> listing() {
        List<PhotoMeta> l = stackCard == null ? null : CardListings.get(stackCard);
        return l == null ? List.of() : l;
    }

    private static volatile BlockPos computer;
    private static volatile UUID stackCard;
    private static int stackBefore;
    private static List<UUID> stackSources = List.of();
    private static String stackStatus;

    /**
     * -Pautotest=ev (issue #28): one P-mode frame of the same scene every few ticks through dusk, logging the daylight
     * EV (compare the brightness of the exported photos) to see whether the exposure jumps anywhere.
     */
    private static void evSweep() {
        step("ev scene", () -> server(p -> {
            cmd(p, "weather clear");
            cmd(p, "fill ~-16 ~-1 ~-6 ~16 ~-1 ~40 minecraft:grass_block");
            cmd(p, "fill ~-16 ~ ~-6 ~16 ~12 ~40 minecraft:air");
            cmd(p, "fill ~-6 ~ ~12 ~-3 ~3 ~12 minecraft:white_wool");
            cmd(p, "fill ~-1 ~ ~12 ~1 ~3 ~12 minecraft:stone");
            cmd(p, "fill ~3 ~ ~12 ~6 ~3 ~12 minecraft:oak_planks");
            cmd(p, "tp @s ~ ~ ~ 0 10");
        }), 60);
        // 25 ticks are about 0.7 EV where the light falls fastest
        for (int t = 12600; t <= 13400; t += 25) {
            int tick = t;
            step("time " + tick, () -> server(p -> cmd(p, "time set " + tick)), 60);
            shoot("ev " + tick, "sony_fe_28_70_oss", 4, 12.0f);
            step("measure " + tick, () -> {
                var level = Minecraft.getInstance().level;
                log("EVSWEEP tick {} daylightEv {} skyDarken {}", tick,
                        f4(dev.hackdanel.realcamera.client.camera.SceneMeter.daylightEv(level, 1f)), f4(level.getSkyDarken(1f)));
            }, 2);
        }
        step("done", () -> Minecraft.getInstance().stop(), 40);
    }

    private static void script() {
        step("scene", () -> server(p -> {
            BlockPos o = p.blockPosition();
            cmd(p, "time set 6000");
            cmd(p, "weather clear");
            cmd(p, "fill ~-16 ~-3 ~-6 ~16 ~-1 ~40 minecraft:dirt");
            cmd(p, "fill ~-16 ~-1 ~-6 ~16 ~-1 ~40 minecraft:grass_block");
            cmd(p, "fill ~-16 ~ ~-6 ~16 ~20 ~40 minecraft:air");
            cmd(p, "fill ~-16 ~ ~-6 ~16 ~ ~40 minecraft:short_grass");
            for (int i = 0; i < 40; i++) {
                int x = (i * 7) % 29 - 14, z = (i * 13) % 40;
                String block = i % 5 == 0 ? "minecraft:poppy" : i % 5 == 1 ? "minecraft:dandelion" : "minecraft:tall_grass";
                cmd(p, String.format("setblock ~%d ~ ~%d %s", x, z, block));
            }
            cmd(p, "fill ~-1 ~ ~5 ~1 ~ ~7 minecraft:air");
            cmd(p, "summon minecraft:cow ~0.5 ~ ~6 {NoAI:1b,Rotation:[90f,0f]}");
            cmd(p, String.format("tp @s %d.5 %d %d.5 0 12", o.getX(), o.getY(), o.getZ()));
        }), 80);
        shoot("cow f1.8", "sony_fe_85_f18", 1.8, 6.0f);
        // focused on the cow's near side (the analysis measures the subject from its nearest face)
        shoot("cow portrait f1.8", "sony_fe_85_f18", 1.8, 5.65f);
        analysisFlag("cow portrait f1.8", "bokeh", true);
        shoot("near grass f1.8", "sony_fe_50_f18", 1.8, 2.5f);
        shoot("cow f8", "sony_fe_85_f18", 8, 6.0f);
        analysisFlag("cow f8", "bokeh", false);
        // an SLR's optical finder: wide open until the depth-of-field preview is held; the depth-of-field scale
        step("give ovf", () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera("nikon_d750", "nikon_afs_24_120_f4", null, 11, 6.0f);
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
        }, 10);
        step("raise ovf", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder ovf", Viewfinder::isActive, 60);
        step("settle ovf", Viewfinder::debugTouchFocusRing, 10);
        step("ovf open screenshot", () -> pendingScreenshot = "vf_ovf_open_scale", 10);
        step("dof preview", () -> dev.hackdanel.realcamera.client.RCKeys.DOF_PREVIEW.setDown(true), 20);
        step("ovf dof screenshot", () -> pendingScreenshot = "vf_ovf_dof", 10);
        step("lower ovf", () -> {
            dev.hackdanel.realcamera.client.RCKeys.DOF_PREVIEW.setDown(false);
            Minecraft.getInstance().options.keyUse.setDown(false);
            log("PASS ovf finder");
        }, 30);
        // focus shift series: five frames from 2 m outwards (2, 2.3, 2.7, 3.3, 4.3 m at f/2.8, step 10)
        step("give fs", () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera("sony_fe_50_f18", 2.8, 2.0f);
            s.set(RCComponents.CAMERA_SETTINGS.get(), s.get(RCComponents.CAMERA_SETTINGS.get()).withFocusShots(5).withFocusStep(10));
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
            mc.player.setXRot(18);
            mc.player.xRotO = 18;
        }, 10);
        step("raise fs", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder fs", Viewfinder::isActive, 60);
        step("settle fs", () -> {}, 30);
        step("shoot fs", Viewfinder::debugPressShutter, 120);
        until("stored fs", () -> !PhotoCapture.busy() && "FS 5".equals(Viewfinder.focusShiftLabel()), 1200);
        step("lower fs", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.keyUse.setDown(false);
            mc.player.setXRot(12);
            mc.player.xRotO = 12;
            log("PASS focus shift series");
        }, 40);
        stackSeries();
        step("stack advancement", () -> server(p -> {
            var holder = p.server.getAdvancements().get(dev.hackdanel.realcamera.RealCamera.id("focus_stack"));
            boolean done = holder != null && p.getAdvancements().getOrStartProgress(holder).isDone();
            log(done ? "PASS advancement: focus stack" : "FAIL no focus stack advancement");
        }), 20);
        // plan M4: the depth of field on the graphics card and in Java give the same picture
        step("gpu vs cpu", DofAutotest::compareBlurPaths, 5);
        until("gpu vs cpu done", () -> blurCompare != null, 1200);
        step("gpu vs cpu result", () -> log(blurCompare), 2);
        // issue #24: a three-frame exposure bracket two stops apart, merged on the computer
        step("give aeb", () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera("sony_fe_50_f18", 8, 6.0f);
            s.set(RCComponents.CAMERA_SETTINGS.get(), s.get(RCComponents.CAMERA_SETTINGS.get()).withAebShots(3).withAebStep(6));
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
            mc.player.setXRot(-5);
            mc.player.xRotO = -5;
        }, 10);
        step("raise aeb", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder aeb", Viewfinder::isActive, 60);
        step("settle aeb", () -> {}, 30);
        step("shoot aeb", Viewfinder::debugPressShutter, 60);
        until("stored aeb", () -> !PhotoCapture.busy() && "AEB 3".equals(Viewfinder.bracketLabel()), 1200);
        step("lower aeb", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.keyUse.setDown(false);
            mc.player.setXRot(12);
            mc.player.xRotO = 12;
            log("PASS exposure bracket");
        }, 40);
        stackSeries(3, true);
        // lens character: Helios swirl and soft background, STF apodisation
        shoot("helios f2", "sony_a7iv", "helios_44_2", "m42_to_e", 2, 6.0f);
        shoot("stf f2.8", "sony_fe_100_stf", 2.8, 6.0f);
        // autofocus: detail locks, a clear sky makes the lens hunt and give up
        // midday again: the merges above take long enough for the light to fall towards dusk
        step("wall", () -> server(p -> {
            cmd(p, "time set 6000");
            cmd(p, "fill ~-8 ~ ~14 ~8 ~8 ~14 minecraft:white_concrete");
        }), 40);
        step("give af", () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera("sony_fe_50_f18", 1.8, 1000f);
            s.set(RCComponents.CAMERA_SETTINGS.get(), s.get(RCComponents.CAMERA_SETTINGS.get())
                    .withFocusMode(CameraSettings.FOCUS_AFS).withAfArea(CameraSettings.AF_POINT).withAfX(0).withAfY(0));
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
        }, 10);
        step("raise af", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder af", Viewfinder::isActive, 60);
        afCheck("grass", 30, true);
        afCheck("wall", -4, false);
        step("stone wall", () -> server(p -> cmd(p, "fill ~-8 ~ ~14 ~8 ~8 ~14 minecraft:cobblestone")), 40);
        afCheck("stone", -4, true);
        afCheck("sky", -70, false);
        step("lower af", () -> Minecraft.getInstance().options.keyUse.setDown(false), 20);
        step("night", () -> server(p -> {
            cmd(p, "fill ~-8 ~ ~14 ~8 ~8 ~14 minecraft:air");
            cmd(p, "setblock ~2 ~ ~4 minecraft:torch");
            cmd(p, "setblock ~-2 ~ ~8 minecraft:torch");
            // lamps far behind the cow (bokeh discs) and one close to the lens (front bokeh)
            for (int i = 0; i < 7; i++) {
                cmd(p, String.format("setblock ~%d ~%d ~%d minecraft:glowstone", i * 2 - 6, 1 + i % 3, 18 + i * 3));
            }
            cmd(p, "setblock ~1 ~1 ~30 minecraft:sea_lantern");
            cmd(p, "setblock ~-1 ~2 ~34 minecraft:sea_lantern");
            cmd(p, "setblock ~0 ~1 ~40 minecraft:glowstone");
            cmd(p, "setblock ~1 ~ ~2 minecraft:lantern");
            // small flames far away for the mirror lens's ring bokeh
            for (int i = 0; i < 5; i++) {
                int x = i - 2, y = 1 + (i * 2) % 4, z = 64 + i * 3;
                cmd(p, String.format("fill ~%d ~-1 ~%d ~%d ~%d ~%d minecraft:stone", x, z, x, y - 1, z));
                cmd(p, String.format("setblock ~%d ~%d ~%d minecraft:torch", x, y, z));
            }
            cmd(p, "time set 18000");
        }), 60);
        step("level view", () -> {
            var pl = Minecraft.getInstance().player;
            pl.setXRot(6);
            pl.xRotO = 6;
        }, 10);
        shoot("night cow f1.8", "sony_fe_85_f18", 1.8, 6.0f);
        shoot("night f5.6", "sony_fe_85_f18", 5.6, 6.0f);
        shoot("night helios f2", "sony_a7iv", "helios_44_2", "m42_to_e", 2, 6.0f);
        shoot("night stf f2.8", "sony_fe_100_stf", 2.8, 6.0f);
        step("mirror view", () -> {
            var pl = Minecraft.getInstance().player;
            pl.setXRot(-1);
            pl.xRotO = -1;
        }, 10);
        shoot("night mirror f8", "nikon_z6iii", "nikon_reflex_500_f8", "nikon_ftz2", 8, 15.0f);
        // through water, stained glass and smoke (best with shaders off: a shader pack keeps its own depth)
        step("pond scene", () -> server(p -> {
            cmd(p, "time set 6000");
            cmd(p, "fill ~-8 ~ ~1 ~-4 ~1 ~7 minecraft:air");
            cmd(p, "fill ~-8 ~-4 ~1 ~-4 ~-4 ~7 minecraft:sand");
            for (int i = 0; i < 6; i++) {
                cmd(p, String.format("setblock ~%d ~-4 ~%d minecraft:%s", -8 + (i * 3) % 5, 1 + i, i % 2 == 0 ? "gold_block" : "lapis_block"));
            }
            cmd(p, "fill ~-8 ~-3 ~1 ~-4 ~-1 ~7 minecraft:water");
            cmd(p, "tp @s ~-6 ~ ~ 0 40");
        }), 60);
        // surface 2.7 m away along the view, the bottom 4.5 m further down: seen at 2.7 + 4.5 / 1.33 = 6.1 m
        shoot("pond f2.8", "sony_fe_50_f18", 2.8, 6.1f);
        step("glass scene", () -> server(p -> {
            cmd(p, "tp @s ~6 ~ ~ 0 8");
            cmd(p, "fill ~-3 ~ ~4 ~3 ~3 ~4 minecraft:light_blue_stained_glass");
        }), 40);
        step("glass view", () -> {
            var pl = Minecraft.getInstance().player;
            pl.setXRot(8);
            pl.xRotO = 8;
        }, 10);
        shoot("glass f1.8", "sony_fe_85_f18", 1.8, 6.0f);
        // campfire smoke right in front of the lens: billboards with their own depth, blurred into soft clouds
        step("smoke", () -> server(p -> cmd(p, "setblock ~0 ~ ~1 minecraft:campfire")), 100);
        shoot("smoke f1.8", "sony_fe_85_f18", 1.8, 6.0f);
        // rain (Fast/Fancy draw it without depth; LevelRendererWeatherMixin): the drops near the lens blur
        step("rain", () -> server(p -> {
            cmd(p, "setblock ~0 ~ ~1 minecraft:air");
            cmd(p, "fill ~-3 ~ ~4 ~3 ~3 ~4 minecraft:air");
            cmd(p, "fillbiome ~-16 ~-8 ~-16 ~16 ~8 ~16 minecraft:plains"); // the meadow is a savanna: no rain there
            cmd(p, "weather rain");
        }), 160);
        shoot("rain f1.8", "sony_fe_85_f18", 1.8, 6.0f);
        step("rain stop", () -> server(p -> cmd(p, "weather clear")), 5);
        // electronic finder at night without a pack: one torch, a roofed corner, a dark meadow. The light map must
        // follow the edges of the blocks (no soft blotches across them) and stay on the world while the camera pans.
        step("evf shade scene", () -> server(p -> {
            cmd(p, "fill ~-16 ~ ~-6 ~16 ~8 ~40 minecraft:air");
            // a raised bank with a torch on a post, a roofed corner beside it, the dark meadow all round
            cmd(p, "fill ~1 ~ ~6 ~7 ~1 ~12 minecraft:dirt");
            cmd(p, "fill ~1 ~2 ~6 ~7 ~2 ~12 minecraft:grass_block");
            cmd(p, "setblock ~3 ~3 ~7 minecraft:oak_fence");
            cmd(p, "setblock ~3 ~4 ~7 minecraft:torch");
            cmd(p, "fill ~-5 ~ ~9 ~-5 ~1 ~9 minecraft:oak_fence");
            cmd(p, "fill ~-1 ~ ~9 ~-1 ~1 ~9 minecraft:oak_fence");
            cmd(p, "fill ~-5 ~ ~13 ~-5 ~1 ~13 minecraft:oak_fence");
            cmd(p, "fill ~-1 ~ ~13 ~-1 ~1 ~13 minecraft:oak_fence");
            cmd(p, "fill ~-6 ~2 ~8 ~0 ~2 ~14 minecraft:spruce_slab");
            // a ceiling high above: no moonlight in the middle, only the torch
            cmd(p, "fill ~-16 ~12 ~-6 ~16 ~12 ~40 minecraft:stone");
            // the photographer on a pillar, looking down on it
            cmd(p, "fill ~ ~ ~ ~ ~4 ~ minecraft:stone");
            cmd(p, "tp @s ~ ~5 ~ 0 32");
            cmd(p, "time set 18000");
        }), 80);
        step("evf shade view", () -> {
            var pl = Minecraft.getInstance().player;
            pl.setYRot(0);
            pl.yRotO = 0;
            pl.setXRot(32);
            pl.xRotO = 32;
        }, 10);
        step("give evf", () -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStack s = camera("sony_fe_28_70_oss", 4, 6.0f);
            mc.player.getInventory().setItem(0, s);
            mc.gameMode.handleCreativeModeItemAdd(s, 36);
        }, 10);
        step("raise evf", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.player.getInventory().selected = 0;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        }, 15);
        until("viewfinder evf", Viewfinder::isActive, 60);
        step("settle evf", () -> {}, 40);
        step("evf shade screenshot", () -> pendingScreenshot = "vf_evf_shade", 10);
        // the photo shades per pixel from the same light volume (VoxelLight): it must look like the finder
        photoHere("evf shade");
        for (int i = 0; i < 12; i++) {
            step("pan evf", () -> {
                var pl = Minecraft.getInstance().player;
                pl.setYRot(pl.getYRot() + 2.5f);
                pl.yRotO = pl.getYRot();
            }, 1);
            if (i == 9) step("evf pan screenshot", () -> pendingScreenshot = "vf_evf_shade_pan", 1);
        }
        step("evf after pan", () -> {}, 20);
        step("evf panned screenshot", () -> pendingScreenshot = "vf_evf_shade_panned", 10);
        // the savanna's hills and acacias far away under the moon, the torch-lit bank in front
        step("evf far scene", () -> {
            server(p -> cmd(p, "fill ~-16 ~7 ~-6 ~16 ~7 ~40 minecraft:air"));
            var pl = Minecraft.getInstance().player;
            pl.setYRot(0);
            pl.yRotO = 0;
            pl.setXRot(10);
            pl.xRotO = 10;
        }, 80);
        step("evf far screenshot", () -> pendingScreenshot = "vf_evf_far", 10);
        photoHere("evf far");
        step("evf far side", () -> {
            var pl = Minecraft.getInstance().player;
            pl.setYRot(60);
            pl.yRotO = 60;
        }, 40);
        step("evf far side screenshot", () -> pendingScreenshot = "vf_evf_far_side", 10);
        step("lower evf", () -> {
            Minecraft.getInstance().options.keyUse.setDown(false);
            log("PASS evf shade");
        }, 20);
        // issue #23: lanterns far behind a near focus at night, then a pool seen from above
        step("night scene", () -> server(p -> {
            // a platform in the air: the terrain there may be sea, and water would run into a cleared pit
            cmd(p, "tp @s ~300 ~40 ~ 0 0");
            cmd(p, "fill ~-12 ~-6 ~-4 ~12 ~-2 ~32 minecraft:stone");
        }), 40);
        step("night build", () -> server(p -> {
            nightBase = p.blockPosition();
            cmd(p, "time set 18000");
            cmd(p, "fill ~-12 ~-1 ~-4 ~12 ~-1 ~32 minecraft:grass_block");
            cmd(p, "fill ~-12 ~ ~-4 ~12 ~10 ~32 minecraft:air");
            for (int i = 0; i < 7; i++) {
                cmd(p, String.format("setblock ~%d ~%d ~%d minecraft:lantern", -9 + i * 3, i % 3, 18 + (i * 5) % 9));
            }
            cmd(p, "setblock ~ ~ ~2 minecraft:oak_fence");
        }), 60);
        shoot("night lanterns", "sony_fe_85_f18", 1.8, 2.0f);
        analysisFlag("night lanterns", "night_bokeh", true);
        // issue #20: the same lanterns through a worn lens: dust specks inside the discs
        // (two stops under, so the discs are not clipped white: dust does not show in a blown highlight)
        step("worn lens", () -> {
            lensDamage = 0.9f;
            evCompThirds = -6;
        }, 1);
        shoot("night lanterns worn", "sony_fe_85_f18", 1.8, 2.0f);
        step("clean lens", () -> {
            lensDamage = 0;
            evCompThirds = 0;
        }, 1);
        // issue #22: an anamorphic lens: a 2:1 frame, upright oval discs, blue streaks
        shoot("night lanterns anamorphic", "sony_a6400", "sirui_50_f18_anamorphic_e", null, 1.8, 2.0f);
        step("pool", () -> server(p -> {
            // built from where the night scene stood (the player may have drifted since), and stood back on its edge
            BlockPos b = nightBase;
            cmd(p, "time set 6000");
            cmd(p, String.format("setblock %d %d %d minecraft:air", b.getX(), b.getY(), b.getZ() + 2)); // the fence
            cmd(p, String.format("fill %d %d %d %d %d %d minecraft:sand", b.getX() - 3, b.getY() - 4, b.getZ() + 2,
                    b.getX() + 3, b.getY() - 4, b.getZ() + 8));
            cmd(p, String.format("fill %d %d %d %d %d %d minecraft:water", b.getX() - 3, b.getY() - 3, b.getZ() + 2,
                    b.getX() + 3, b.getY() - 1, b.getZ() + 8));
            cmd(p, String.format("tp @s %d.5 %d %d.5 0 30", b.getX(), b.getY(), b.getZ()));
        }), 60);
        shoot("through water", "sony_fe_50_f18", 4, 3.0f);
        analysisFlag("through water", "through_water", true);
        step("done", () -> {
            log("done, stopping");
            Minecraft.getInstance().stop();
        }, 40);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        Minecraft mc = Minecraft.getInstance();
        if (!worldRequested && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            worldRequested = true;
            String name = "rc_dof_" + System.currentTimeMillis();
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel(name, new LevelSettings(name, GameType.CREATIVE, false,
                            Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(20261106L, false, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
            return;
        }
        if (mc.level == null || mc.player == null || (mc.screen != null && !scripted)) return;
        if (!scripted) {
            if (++polled < 200) return;
            scripted = true;
            polled = 0;
            if ("ev".equals(SCENARIO)) evSweep(); else script();
        }
        if (wait > 0) {
            wait--;
            return;
        }
        Step s = steps.peekFirst();
        if (s == null) return;
        if (s.until() != null) {
            boolean ok;
            try {
                ok = s.until().getAsBoolean();
            } catch (RuntimeException e) {
                ok = false;
            }
            if (ok) {
                steps.pollFirst();
                polled = 0;
            } else if (++polled > s.timeout()) {
                log("FAIL timeout waiting for {}", s.label());
                steps.pollFirst();
                polled = 0;
            }
            return;
        }
        steps.pollFirst();
        try {
            s.action().run();
        } catch (RuntimeException e) {
            log("FAIL step {} threw {}", s.label(), e.toString());
        }
        wait = s.delay();
    }

    @SubscribeEvent
    static void onFramePost(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        if (!ENABLED || pendingScreenshot == null) return;
        String name = pendingScreenshot;
        pendingScreenshot = null;
        Minecraft mc = Minecraft.getInstance();
        com.mojang.blaze3d.platform.NativeImage img = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());
        java.io.File dir = new java.io.File(mc.gameDirectory, "screenshots/autotest");
        var map = Viewfinder.shadeMap();
        if (name.startsWith("vf_evf") && map != null) {
            // the electronic finder's light map beside the screenshot: correction as grey (log, -6..+2 EV), 8x
            int s = 8;
            var m = new com.mojang.blaze3d.platform.NativeImage(map.width() * s, map.height() * s, false);
            for (int y = 0; y < map.height() * s; y++) {
                for (int x = 0; x < map.width() * s; x++) {
                    int e = dev.hackdanel.realcamera.processing.ShadeMap.encode(map.factors()[(y / s) * map.width() + x / s]);
                    m.setPixelRGBA(x, y, 0xFF000000 | e << 16 | e << 8 | e);
                }
            }
            net.minecraft.Util.ioPool().execute(() -> {
                try (m) {
                    dir.mkdirs();
                    m.writeToFile(new java.io.File(dir, name + "_map.png"));
                } catch (java.io.IOException e) {
                    RealCamera.LOGGER.error("map dump failed", e);
                }
            });
        }
        net.minecraft.Util.ioPool().execute(() -> {
            try (img) {
                dir.mkdirs();
                img.writeToFile(new java.io.File(dir, name + ".png"));
                log("screenshot {}", name);
            } catch (java.io.IOException e) {
                RealCamera.LOGGER.error("screenshot failed", e);
            }
        });
    }
}
