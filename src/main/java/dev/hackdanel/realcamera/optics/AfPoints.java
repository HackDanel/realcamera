package dev.hackdanel.realcamera.optics;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/**
 * The AF points of a dedicated phase-detect sensor (DSLR and compact bodies with an optical finder): the camera
 * measures only there. Rows go from the top, each centred; the widest row spans |u| <= u, the outer rows lie at
 * |v| = v (frame coordinates, -1..1, y up). The finder draws the same points the AF uses.
 */
public record AfPoints(List<Integer> rows, float u, float v) {
    /** For an optical-finder body that does not name its own layout. */
    public static final AfPoints DEFAULT = new AfPoints(List.of(9, 9, 9, 9, 9), 0.48f, 0.28f);
    /** Half size of the area one point sees, in frame coordinates. */
    public static final double REACH_U = 0.03, REACH_V = 0.04;
    /** Part of the point area used by the zone AF area (central cluster). */
    private static final double ZONE_U = 0.5, ZONE_V = 0.72;

    public record Point(double u, double v) {}

    public List<Point> all() {
        int widest = 1;
        for (int n : rows) widest = Math.max(widest, n);
        double pitch = widest > 1 ? 2.0 * u / (widest - 1) : 0;
        List<Point> out = new ArrayList<>();
        for (int r = 0; r < rows.size(); r++) {
            double pv = rows.size() > 1 ? v - 2.0 * v * r / (rows.size() - 1) : 0;
            int n = rows.get(r);
            for (int i = 0; i < n; i++) {
                out.add(new Point((i - (n - 1) / 2.0) * pitch, pv));
            }
        }
        return out;
    }

    /** The central cluster the zone area works with. */
    public List<Point> zone() {
        return all().stream().filter(p -> Math.abs(p.u) <= u * ZONE_U + 1e-6 && Math.abs(p.v) <= v * ZONE_V + 1e-6)
                .toList();
    }

    public Point nearest(double atU, double atV) {
        return closest(all(), atU, atV);
    }

    private static Point closest(List<Point> points, double atU, double atV) {
        Point best = null;
        double bestDist = Double.MAX_VALUE;
        for (Point p : points) {
            double d = Math.hypot(p.u - atU, p.v - atV);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    /**
     * Of the given points, the one lying on a box (a recognised subject) that is closest to where the camera wants
     * to focus on it; null when no point sees the box.
     */
    @Nullable
    public static Point on(List<Point> points, double x0, double y0, double x1, double y1, double aimU, double aimV) {
        return closest(points.stream().filter(p -> p.u >= x0 - REACH_U && p.u <= x1 + REACH_U
                && p.v >= y0 - REACH_V && p.v <= y1 + REACH_V).toList(), aimU, aimV);
    }

    /**
     * The point selected after pressing an arrow ({@code du}, {@code dv}: -1, 0 or 1, one of them 0): the nearest one
     * in that direction, preferring the same row or column; the same point at the edge.
     */
    public Point step(double fromU, double fromV, int du, int dv) {
        Point from = nearest(fromU, fromV), best = from;
        double bestScore = Double.MAX_VALUE;
        for (Point p : all()) {
            double along = (p.u - from.u) * du + (p.v - from.v) * dv;
            if (along <= 1e-6) continue;
            double across = Math.abs((p.u - from.u) * dv) + Math.abs((p.v - from.v) * du);
            double score = along + 3 * across;
            if (score < bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }
}
