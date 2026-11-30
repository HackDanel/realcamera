package dev.hackdanel.realcamera.processing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StageTimerTest {
    @Test
    void summaryListsStagesWithPeakMemory() {
        long[] now = {0}, heap = {0};
        StageTimer t = new StageTimer(() -> now[0], () -> heap[0]);
        now[0] = 40_000_000;
        heap[0] = 900L << 20;
        t.mark("render");
        now[0] = 42_500_000;
        heap[0] = 700L << 20;
        t.mark("read colour");
        assertEquals("total 43 ms, peak heap 900 MB | render 40 ms [900 MB], read colour 2.5 ms [700 MB]", t.summary());
    }

    @Test
    void summaryWithoutMemory() {
        long[] now = {0};
        StageTimer t = new StageTimer(() -> now[0], () -> 0);
        now[0] = 5_000_000;
        t.mark("render");
        assertEquals("total 5.0 ms | render 5.0 ms", t.summary());
    }
}
