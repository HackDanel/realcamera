package dev.hackdanel.realcamera.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * Times the stages of one shot, from the capture to the upload: {@link #mark} closes the stage that ran since the
 * previous mark, {@link #summary} puts them in one log line. With {@link #PROFILE} the used heap is sampled at every
 * mark too (the peak includes garbage not yet collected, and the game's own memory). A shot is handed from the
 * render thread to the worker, never used by both at once.
 */
public final class StageTimer {
    /** {@code -Drealcamera.profile=true}: log every shot's stages at info level, with memory. */
    public static final boolean PROFILE = Boolean.getBoolean("realcamera.profile");

    /** One stage: its name, how long it took and the used heap right after it (0 = not sampled). */
    public record Stage(String name, long nanos, long heapBytes) {}

    private final LongSupplier clock, heap;
    private final List<Stage> stages = new ArrayList<>();
    private final long start;
    private long last;

    public StageTimer() {
        this(System::nanoTime, PROFILE ? StageTimer::usedHeap : () -> 0);
    }

    StageTimer(LongSupplier clock, LongSupplier heap) {
        this.clock = clock;
        this.heap = heap;
        start = last = clock.getAsLong();
    }

    public void mark(String name) {
        long now = clock.getAsLong();
        stages.add(new Stage(name, now - last, heap.getAsLong()));
        last = now;
    }

    public List<Stage> stages() {
        return List.copyOf(stages);
    }

    /** "total 812 ms, peak heap 1450 MB | render 40 ms [900 MB], ..." (memory only when it was sampled). */
    public String summary() {
        long peak = 0;
        for (Stage s : stages) peak = Math.max(peak, s.heapBytes());
        StringBuilder out = new StringBuilder("total ").append(ms(last - start));
        if (peak > 0) out.append(", peak heap ").append(mb(peak));
        String sep = " | ";
        for (Stage s : stages) {
            out.append(sep).append(s.name()).append(' ').append(ms(s.nanos()));
            if (s.heapBytes() > 0) out.append(" [").append(mb(s.heapBytes())).append(']');
            sep = ", ";
        }
        return out.toString();
    }

    private static String ms(long nanos) {
        double ms = nanos / 1e6;
        return String.format(Locale.ROOT, ms < 10 ? "%.1f ms" : "%.0f ms", ms);
    }

    private static String mb(long bytes) {
        return (bytes >> 20) + " MB";
    }

    private static long usedHeap() {
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }
}
