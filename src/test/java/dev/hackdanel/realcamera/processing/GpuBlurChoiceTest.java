package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Plan M4: AUTO measures both paths once, then keeps one; the player's choice always wins. */
class GpuBlurChoiceTest {
    private static final int W = 8, H = 8;
    private final List<Boolean> saved = new ArrayList<>();
    private int gpuCalls;

    private GpuBlur.Job job() {
        return new GpuBlur.Job(new float[W * H * 3], new float[W * H], W, H, 4, new boolean[4], new boolean[4],
                6, true, 0, 0, 0, 0, 0);
    }

    private void backend(long sleepMs) {
        GpuBlur.setBackend(j -> {
            gpuCalls++;
            try {
                Thread.sleep(sleepMs);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            return new GpuBlur.Result(new float[W * H * 4], null, null, false);
        });
    }

    @AfterEach
    void reset() {
        GpuBlur.setBackend(null);
        GpuBlur.configure(GpuBlur.Mode.AUTO, null, null);
        GpuBlur.resetTimings();
    }

    @Test
    void autoMeasuresOnceAndKeepsTheFasterPath() {
        GpuBlur.resetTimings();
        GpuBlur.configure(GpuBlur.Mode.AUTO, null, saved::add);
        backend(1);
        assertNotNull(GpuBlur.tryLayers(job()), "first job tries the card");
        assertNull(GpuBlur.tryLayers(job()), "second job measures Java");
        GpuBlur.cpuTime(job(), 1000); // Java was very slow
        assertNotNull(GpuBlur.tryLayers(job()));
        assertEquals(List.of(true), saved, "decision kept once");
        GpuBlur.cpuTime(job(), 0.001); // a later fast Java job does not flip it within the session
        assertNotNull(GpuBlur.tryLayers(job()));
        assertEquals(1, saved.size());
    }

    @Test
    void learnedDecisionSkipsMeasuring() {
        GpuBlur.resetTimings();
        GpuBlur.configure(GpuBlur.Mode.AUTO, false, saved::add);
        backend(0);
        assertNull(GpuBlur.tryLayers(job()));
        assertEquals(0, gpuCalls);
        GpuBlur.configure(GpuBlur.Mode.AUTO, true, saved::add);
        assertNotNull(GpuBlur.tryLayers(job()));
        assertTrue(saved.isEmpty());
    }

    @Test
    void playerChoiceWins() {
        GpuBlur.resetTimings();
        backend(0);
        GpuBlur.configure(GpuBlur.Mode.CPU, true, saved::add);
        assertNull(GpuBlur.tryLayers(job()));
        GpuBlur.configure(GpuBlur.Mode.GPU, false, saved::add);
        assertNotNull(GpuBlur.tryLayers(job()));
        assertNotNull(GpuBlur.tryLayers(job()));
    }

    @Test
    void slowCardIsRememberedInAuto() {
        GpuBlur.resetTimings();
        GpuBlur.configure(GpuBlur.Mode.AUTO, null, saved::add);
        backend(0);
        GpuBlur.disableGpu();
        assertEquals(List.of(false), saved);
        assertNull(GpuBlur.tryLayers(job()));
        // picking the card still reaches it
        GpuBlur.configure(GpuBlur.Mode.GPU, false, saved::add);
        assertNotNull(GpuBlur.tryLayers(job()));
    }
}
