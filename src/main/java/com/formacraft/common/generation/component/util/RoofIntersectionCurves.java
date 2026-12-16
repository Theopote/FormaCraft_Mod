package com.formacraft.common.generation.component.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Connected intersection curves from surface evidence (Phase 02.4.2.2-C Task D).
 * Classification: GEOMETRY.
 */
public final class RoofIntersectionCurves {
    private RoofIntersectionCurves() {}

    public enum Label {
        VALLEY,
        RIDGE,
        HIP,
        COPLANAR_SEAM,
        TOUCH_ONLY,
        INVALID_OR_UNKNOWN
    }

    public record Point(double x, double y, double z, long cellA, long cellB) {}

    public record Segment(
            Label label,
            List<Point> points,
            Set<Long> discreteCells,
            double[] slopeA,
            double[] slopeB
    ) {
        public Segment {
            points = points == null ? List.of() : List.copyOf(points);
            discreteCells = discreteCells == null ? Set.of() : Set.copyOf(discreteCells);
            slopeA = slopeA == null ? new double[]{0, 0} : slopeA.clone();
            slopeB = slopeB == null ? new double[]{0, 0} : slopeB.clone();
            label = label == null ? Label.INVALID_OR_UNKNOWN : label;
        }

        public boolean isEmpty() {
            return points.isEmpty() && discreteCells.isEmpty();
        }
    }

    public record CurveSet(List<Segment> segments, RoofSurfaceIntersection.JoinClass joinClass) {
        public CurveSet {
            segments = segments == null ? List.of() : List.copyOf(segments);
            joinClass = joinClass == null
                    ? RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN : joinClass;
        }

        public boolean isEmpty() {
            return segments.isEmpty() || segments.stream().allMatch(Segment::isEmpty);
        }
    }

    public static CurveSet fromEvidence(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            RoofSurfaceIntersection.Evidence evidence
    ) {
        if (evidence == null || a == null || b == null) {
            return new CurveSet(List.of(), RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN);
        }
        List<Segment> out = new ArrayList<>();
        List<Set<Long>> comps = evidence.segments();
        if (comps.isEmpty() && (!evidence.crossingEdges().isEmpty()
                || !evidence.discreteIntersectCells().isEmpty()
                || !evidence.coplanarCells().isEmpty())) {
            LinkedHashSet<Long> seed = new LinkedHashSet<>();
            seed.addAll(evidence.discreteIntersectCells());
            seed.addAll(evidence.coplanarCells());
            for (var c : evidence.crossingEdges()) {
                seed.add(c.cellA());
                seed.add(c.cellB());
            }
            comps = List.of(Set.copyOf(seed));
        }
        RoofSurfaceIntersection.JoinClass aggregate = evidence.joinClass();
        // Each crossing has two adjacent seed cells in the same component.
        // Index once instead of scanning every crossing for every roof island.
        Map<Long, List<RoofSurfaceIntersection.Crossing>> byStart = new HashMap<>();
        for (var edge : evidence.crossingEdges()) {
            byStart.computeIfAbsent(edge.cellA(), ignored -> new ArrayList<>()).add(edge);
        }
        for (Set<Long> cells : comps) {
            List<Point> points = new ArrayList<>();
            List<RoofSurfaceIntersection.Crossing> localCross = new ArrayList<>();
            for (long cell : cells) {
                var edges = byStart.get(cell);
                if (edges != null) localCross.addAll(edges);
            }
            localCross.sort(java.util.Comparator.comparingLong(RoofSurfaceIntersection.Crossing::cellA)
                    .thenComparingLong(RoofSurfaceIntersection.Crossing::cellB));
            for (var cross : localCross) {
                Integer ha = a.heightAt(cross.cellA());
                Integer hb = b.heightAt(cross.cellA());
                int x0 = MassBooleanComposition.unpackX(cross.cellA());
                int z0 = MassBooleanComposition.unpackZ(cross.cellA());
                int x1 = MassBooleanComposition.unpackX(cross.cellB());
                int z1 = MassBooleanComposition.unpackZ(cross.cellB());
                double t = Math.abs(cross.deltaA())
                        / (double) (Math.abs(cross.deltaA()) + Math.abs(cross.deltaB()));
                double y = 0;
                if (ha != null && hb != null) {
                    Integer ha2 = a.heightAt(cross.cellB());
                    Integer hb2 = b.heightAt(cross.cellB());
                    double ya = ha + t * ((ha2 == null ? ha : ha2) - ha);
                    double yb = hb + t * ((hb2 == null ? hb : hb2) - hb);
                    y = 0.5 * (ya + yb);
                }
                // Both samples are at column centers. Voxelization floors world coordinates.
                points.add(new Point(x0 + 0.5 + t * (x1 - x0), y, z0 + 0.5 + t * (z1 - z0),
                        cross.cellA(), cross.cellB()));
            }
            if (points.isEmpty()) {
                // 4-adjacent polyline order (not Long::compare alone).
                for (long k : orderByAdjacency(cells)) {
                    Integer ha = a.heightAt(k);
                    Integer hb = b.heightAt(k);
                    if (ha == null || hb == null) continue;
                    int x = MassBooleanComposition.unpackX(k);
                    int z = MassBooleanComposition.unpackZ(k);
                    points.add(new Point(x + 0.5, 0.5 * (ha + hb), z + 0.5, k, k));
                }
            }
            long probe = points.isEmpty() ? 0L : points.getFirst().cellA();
            long probeB = -1;
            if (!localCross.isEmpty()) {
                probe = localCross.getFirst().cellA();
                probeB = localCross.getFirst().cellB();
            }
            // Per-segment join class (not whole-pair first probe).
            RoofSurfaceIntersection.JoinClass segJoin =
                    RoofSurfaceIntersection.classifyAtProbe(a, b, probe, probeB);
            Label label = toLabel(segJoin);
            double[] ga = gradient(a, probe);
            double[] gb = gradient(b, probe);
            LinkedHashSet<Long> disc = new LinkedHashSet<>();
            for (long k : cells) {
                if (evidence.discreteIntersectCells().contains(k)
                        || evidence.coplanarCells().contains(k)
                        || evidence.discreteTouchCells().contains(k)) {
                    disc.add(k);
                }
            }
            out.add(new Segment(label, points, disc, ga, gb));
            if (segJoin == RoofSurfaceIntersection.JoinClass.VALLEY
                    || segJoin == RoofSurfaceIntersection.JoinClass.RIDGE) {
                aggregate = segJoin;
            }
        }
        return new CurveSet(out, aggregate);
    }

    /**
     * Relabel segments after slope retention (Final Gate Task 3).
     * Upper-envelope retention → VALLEY; peak retention → RIDGE.
     */
    public static CurveSet relabelAfterRetention(
            CurveSet prior,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> edgeBand
    ) {
        if (prior == null || prior.isEmpty()) {
            return new CurveSet(List.of(), RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN);
        }
        List<Segment> out = new ArrayList<>();
        RoofSurfaceIntersection.JoinClass aggregate = RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN;
        for (Segment seg : prior.segments()) {
            if (seg.label() == Label.COPLANAR_SEAM || seg.label() == Label.TOUCH_ONLY) {
                out.add(seg);
                continue;
            }
            long probe = !seg.discreteCells().isEmpty()
                    ? seg.discreteCells().iterator().next()
                    : (edgeBand != null && !edgeBand.isEmpty() ? edgeBand.iterator().next() : 0L);
            if (!seg.points().isEmpty()) {
                var pt = seg.points().get(seg.points().size() / 2);
                probe = pt.cellA();
            }
            // A1: never revive prior segment labels as COMPOSED success evidence.
            var jc = RoofSurfaceIntersection.classifyAfterRetention(a, b, probe);
            Label label = toLabel(jc);
            out.add(new Segment(label, seg.points(), seg.discreteCells(), seg.slopeA(), seg.slopeB()));
            if (jc == RoofSurfaceIntersection.JoinClass.VALLEY
                    || jc == RoofSurfaceIntersection.JoinClass.RIDGE
                    || jc == RoofSurfaceIntersection.JoinClass.HIP) {
                aggregate = jc;
            } else if (aggregate == RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN) {
                aggregate = jc;
            }
        }
        return new CurveSet(out, aggregate);
    }

    /** Walk 4-adjacent cells into a stable polyline order from an endpoint. */
    static List<Long> orderByAdjacency(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return List.of();
        Map<Long, List<Long>> adj = new HashMap<>();
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            List<Long> list = new ArrayList<>(4);
            addNeighbor(cells, list, x + 1, z);
            addNeighbor(cells, list, x - 1, z);
            addNeighbor(cells, list, x, z + 1);
            addNeighbor(cells, list, x, z - 1);
            adj.put(k, list);
        }
        // Packed keys sort by x, then z. Do not let hash iteration choose a
        // different midpoint for the post-retention classification probe.
        long start = adj.entrySet().stream().filter(e -> e.getValue().size() <= 1)
                .mapToLong(Map.Entry::getKey).min().orElseGet(() -> cells.stream()
                        .mapToLong(Long::longValue).min().orElseThrow());
        List<Long> ordered = new ArrayList<>();
        HashSet<Long> seen = new HashSet<>();
        ArrayDeque<Long> q = new ArrayDeque<>();
        q.add(start);
        seen.add(start);
        while (!q.isEmpty()) {
            long cur = q.removeFirst();
            ordered.add(cur);
            for (long n : adj.getOrDefault(cur, List.of())) {
                if (seen.add(n)) q.addLast(n);
            }
        }
        for (long k : cells) {
            if (seen.add(k)) ordered.add(k);
        }
        return ordered;
    }

    private static void addNeighbor(Set<Long> cells, List<Long> neighbors, int x, int z) {
        if (!MassBooleanComposition.inPackRange2(x, z)) return;
        long key = MassBooleanComposition.pack2(x, z);
        if (cells.contains(key)) neighbors.add(key);
    }

    private static Label toLabel(RoofSurfaceIntersection.JoinClass jc) {
        if (jc == null) return Label.INVALID_OR_UNKNOWN;
        return switch (jc) {
            case VALLEY -> Label.VALLEY;
            case RIDGE -> Label.RIDGE;
            case HIP -> Label.HIP;
            case COPLANAR_SEAM -> Label.COPLANAR_SEAM;
            case TOUCH_ONLY -> Label.TOUCH_ONLY;
            case INVALID_OR_UNKNOWN -> Label.INVALID_OR_UNKNOWN;
        };
    }

    private static RoofSurfaceIntersection.JoinClass fromLabel(Label label) {
        if (label == null) return RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN;
        return switch (label) {
            case VALLEY -> RoofSurfaceIntersection.JoinClass.VALLEY;
            case RIDGE -> RoofSurfaceIntersection.JoinClass.RIDGE;
            case HIP -> RoofSurfaceIntersection.JoinClass.HIP;
            case COPLANAR_SEAM -> RoofSurfaceIntersection.JoinClass.COPLANAR_SEAM;
            case TOUCH_ONLY -> RoofSurfaceIntersection.JoinClass.TOUCH_ONLY;
            case INVALID_OR_UNKNOWN -> RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN;
        };
    }

    private static double[] gradient(RoofSurfaceQuery.Surface s, long pack2) {
        Integer h = s.heightAt(pack2);
        if (h == null) return new double[]{0, 0};
        int x = MassBooleanComposition.unpackX(pack2);
        int z = MassBooleanComposition.unpackZ(pack2);
        double gx = 0, gz = 0;
        int nx = 0, nz = 0;
        Integer hx1 = height(s, x + 1, z);
        Integer hx0 = height(s, x - 1, z);
        if (hx1 != null) { gx += hx1 - h; nx++; }
        if (hx0 != null) { gx += h - hx0; nx++; }
        Integer hz1 = height(s, x, z + 1);
        Integer hz0 = height(s, x, z - 1);
        if (hz1 != null) { gz += hz1 - h; nz++; }
        if (hz0 != null) { gz += h - hz0; nz++; }
        return new double[]{nx == 0 ? 0 : gx / nx, nz == 0 ? 0 : gz / nz};
    }

    private static Integer height(RoofSurfaceQuery.Surface s, int x, int z) {
        if (!MassBooleanComposition.inPackRange2(x, z)) return null;
        return s.heightAt(MassBooleanComposition.pack2(x, z));
    }
}
