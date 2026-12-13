package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Plan stage 8 profiling: develops a 100 MP-class frame (3840×2560) with depth of field, bokeh highlights, motion,
 * lens geometry, flare and noise, and prints how long each variant takes. Fails only if something is absurdly slow.
 * Slow, so it runs only on request: {@code ./gradlew test -Prealcamera.benchmark=true}.
 */
@EnabledIfSystemProperty(named = "realcamera.benchmark", matches = "true")
class PipelineBenchmarkTest {
    private static final int W = 3840, H = 2560;

    private static int[] scene() {
        return scene(W, H);
    }

    private static int[] scene(int W, int H) {
        SplittableRandom r = new SplittableRandom(7);
        int[] rgb = new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int v = 60 + ((x / 64 + y / 64) & 1) * 80 + r.nextInt(20);
                rgb[y * W + x] = (v << 16) | ((v - 10) << 8) | (v - 20);
            }
        }
        for (int i = 0; i < 400; i++) { // small bright lights
            int x = r.nextInt(W), y = r.nextInt(H / 2);
            rgb[y * W + x] = 0xFFFFFF;
        }
        return rgb;
    }

    private static float[] depth() {
        return depth(W, H);
    }

    private static float[] depth(int W, int H) {
        float[] d = new float[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                d[y * W + x] = x > W / 3 && x < 2 * W / 3 && y > H / 3 ? 3f : 40f;
            }
        }
        return d;
    }

    private static long time(String label, int[] rgb, float[] depth, ImageParams p) {
        long t0 = System.nanoTime();
        ImagePipeline.developLinear(ImagePipeline.toLinear(rgb), depth, null, W, H, p);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.printf("[bench] %-28s %6d ms%n", label, ms);
        return ms;
    }

    private static void stage(String label, Runnable r) {
        long t0 = System.nanoTime();
        r.run();
        System.out.printf("[bench]   %-26s %6d ms%n", label, (System.nanoTime() - t0) / 1_000_000);
    }

    /**
     * Issue #37: the pipeline's own memory, apart from the game's, by frame size up to the largest sensors (4:3
     * medium format 3840 × 2880, 6 × 6 film 3840 × 3840). Peak used heap sampled every 2 ms above what was in use
     * before (garbage not yet collected included), also in "frames" of 3 floats per pixel.
     */
    @Test
    void memoryBySize() throws Exception {
        ImageParams p = ImageParams.neutral().withFocus(85, 1.8, 3).withNoise(8, 1, 1)
                .withLens(new ImageParams.Lens(1.2, 1.8, 1.05, -0.03, 2, 1, 9, true, 0.5))
                .withMotion(new ImageParams.Motion(3, 1, 0)).withSun(new ImageParams.Sun(0.4, 0.5, 1));
        Runtime rt = Runtime.getRuntime();
        for (int[] size : new int[][] {{2560, 1704}, {3840, 2560}, {3840, 2880}, {3840, 3840}}) {
            int w = size[0], h = size[1];
            int[] rgb = scene(w, h);
            float[] depth = depth(w, h);
            System.gc();
            long before = rt.totalMemory() - rt.freeMemory();
            long[] peak = {before};
            var stop = new java.util.concurrent.atomic.AtomicBoolean();
            Thread sampler = new Thread(() -> {
                while (!stop.get()) {
                    peak[0] = Math.max(peak[0], rt.totalMemory() - rt.freeMemory());
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
            sampler.start();
            long t0 = System.nanoTime();
            ImagePipeline.developLinear(ImagePipeline.toLinear(rgb), depth, null, w, h, p);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            stop.set(true);
            sampler.join();
            double frameMb = w * (double) h * 3 * 4 / 1e6, peakMb = (peak[0] - before) / 1e6;
            System.out.printf("[bench] memory %dx%d: %6d ms, frame %5.0f MB, peak above start %6.0f MB (%.1f frames)%n",
                    w, h, ms, frameMb, peakMb, peakMb / frameMb);
        }
    }

    @Test
    void developFourK() {
        int[] rgb = scene();
        float[] depth = depth();
        ImageParams base = ImageParams.neutral().withFocus(85, 1.8, 3).withNoise(8, 1, 1)
                .withLens(new ImageParams.Lens(1.2, 1.8, 1.05, -0.03, 2, 1, 9, true, 0.5))
                .withMotion(new ImageParams.Motion(3, 1, 0)).withSun(new ImageParams.Sun(0.4, 0.5, 1));
        time("warm-up", rgb, depth, base);
        long dof = time("85/1.8 portrait", rgb, depth, base);
        long swirl = time("Helios swirl", rgb, depth, base.withLens(base.lens().withBokeh(ImageParams.BOKEH_SWIRL)));
        long fisheye = time("fisheye", rgb, null, base.withLens(base.lens().withProjection(
                dev.hackdanel.realcamera.optics.Optics.PROJ_EQUISOLID, Math.toRadians(70))));
        long sharp = time("f/8 landscape, no depth", rgb, null, base.withFocus(24, 8, 1e9));
        // per stage (the portrait settings)
        float[] img = ImagePipeline.toLinear(rgb);
        stage("toLinear", () -> ImagePipeline.toLinear(rgb));
        stage("depthOfField", () -> ImagePipeline.depthOfField(img.clone(), depth, W, H, base));
        stage("swirl", () -> ImagePipeline.swirl(img.clone(), ImagePipeline.blurRadius(depth, W, base.focus(), 64), W, H));
        stage("motionBlur", () -> ImagePipeline.motionBlur(img, W, H, 3, 1));
        stage("lensGeometry", () -> ImagePipeline.lensGeometry(img, W, H, base.lens()));
        stage("lens (vignette+sharp)", () -> ImagePipeline.lens(img.clone(), W, H, base));
        stage("wear", () -> ImagePipeline.wear(img.clone(), W, H, base));
        stage("flare", () -> ImagePipeline.flare(img.clone(), W, H, base));
        stage("noise", () -> ImagePipeline.noise(img.clone(), W, H, base));
        stage("finish", () -> ImagePipeline.finish(img.clone(), base));
        stage("toSrgb", () -> ImagePipeline.toSrgb(img));
        // the whole portrait as a shot goes through it, stage by stage
        StageTimer timer = new StageTimer(System::nanoTime, () -> {
            Runtime r = Runtime.getRuntime();
            return r.totalMemory() - r.freeMemory();
        });
        ImagePipeline.developSensor(ImagePipeline.toLinear(rgb), depth, null, W, H, base, timer);
        System.out.println("[bench] " + timer.summary());
        assertTrue(dof + swirl + fisheye + sharp < 120_000, "far too slow");
    }
}
