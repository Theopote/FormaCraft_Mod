package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Continuous + discrete roof surface intersection evidence (Phase 02.4.2.2-B).
 * <p>
 * Does not carve valleys or merge heights with max/min. Classification: GEOMETRY.
 */
public final class RoofSurfaceIntersection {
    private RoofSurfaceIntersection() {}

    public enum Kind {
        NONE,
        SURFACE_TOUCH,
        SURFACE_INTERSECTION,
        COINCIDENT_SURFACE,
        VERTICAL_SEPARATION,
        UNKNOWN
    }

    /**
     * @param overlapCells           horizontal overlap examined
     * @param discreteTouchCells     columns where thickness intervals touch
     * @param discreteIntersectCells columns where thickness intervals overlap interior
     * @param coplanarCells          columns with near-equal surface heights
     * @param crossingEdges          adjacent-sample sign-change crossings (between cells)
     * @param segments               connected crossing/touch segments (pack2 seeds)
     * @param heightDeltaMin         min (hA-hB) on overlap with both heights
     * @param heightDeltaMax         max (hA-hB)
     * @param kind                   aggregate vertical fact
     */
    public record Evidence(
            Set<Long> overlapCells,
            Set<Long> discreteTouchCells,
            Set<Long> discreteIntersectCells,
            Set<Long> coplanarCells,
            List<Crossing> crossingEdges,
            List<Set<Long>> segments,
            int heightDeltaMin,
            int heightDeltaMax,
            Kind kind
    ) {
        public Evidence {
            overlapCells = overlapCells == null ? Set.of() : Set.copyOf(overlapCells);
            discreteTouchCells = discreteTouchCells == null ? Set.of() : Set.copyOf(discreteTouchCells);
            discreteIntersectCells = discreteIntersectCells == null
                    ? Set.of() : Set.copyOf(discreteIntersectCells);
            coplanarCells = coplanarCells == null ? Set.of() : Set.copyOf(coplanarCells);
            crossingEdges = crossingEdges == null ? List.of() : List.copyOf(crossingEdges);
            segments = segments == null ? List.of() : List.copyOf(segments);
            kind = kind == null ? Kind.UNKNOWN : kind;
        }

        public boolean isEmpty() {
            return discreteTouchCells.isEmpty()
                    && discreteIntersectCells.isEmpty()
                    && coplanarCells.isEmpty()
                    && crossingEdges.isEmpty();
        }
    }

    /** Crossing between two adjacent Plan-space samples. */
    public record Crossing(long cellA, long cellB, int deltaA, int deltaB) {}

    public static Evidence analyze(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> overlapCells
    ) {
        if (a == null || b == null || overlapCells == null || overlapCells.isEmpty()) {
            return new Evidence(Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN);
        }
        if (!a.hasHeights() || !b.hasHeights()) {
            return new Evidence(overlapCells, Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN);
        }

        LinkedHashSet<Long> touch = new LinkedHashSet<>();
        LinkedHashSet<Long> intersect = new LinkedHashSet<>();
        LinkedHashSet<Long> coplanar = new LinkedHashSet<>();
        int hMin = Integer.MAX_VALUE;
        int hMax = Integer.MIN_VALUE;
        int sampled = 0;

        for (long xz : overlapCells) {
            Integer ha = a.heightAt(xz);
            Integer hb = b.heightAt(xz);
            if (ha == null || hb == null) continue;
            sampled++;
            int d = ha - hb;
            hMin = Math.min(hMin, d);
            hMax = Math.max(hMax, d);
            if (Math.abs(d) == 0) {
                coplanar.add(xz);
            }
            Interval ia = intervalAt(a, xz);
            Interval ib = intervalAt(b, xz);
            if (ia == null || ib == null) continue;
            int rel = intervalRelation(ia, ib);
            if (rel == 0) touch.add(xz);
            else if (rel > 0) intersect.add(xz);
        }

        List<Crossing> crossings = findSignChangeCrossings(a, b, overlapCells);
        LinkedHashSet<Long> seed = new LinkedHashSet<>();
        seed.addAll(touch);
        seed.addAll(intersect);
        seed.addAll(coplanar);
        for (Crossing c : crossings) {
            seed.add(c.cellA());
            seed.add(c.cellB());
        }
        List<Set<Long>> segments = connectedComponents(seed);

        if (sampled == 0) {
            return new Evidence(overlapCells, Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN);
        }
        if (hMin == Integer.MAX_VALUE) {
            hMin = 0;
            hMax = 0;
        }

        Kind kind;
        // Opposite-sign height deltas anywhere on the overlap imply a continuous crossing
        // (including when the zero band lands on a sample and adjacent-edge detection misses).
        if (!intersect.isEmpty() || !crossings.isEmpty() || (hMin < 0 && hMax > 0)) {
            kind = Kind.SURFACE_INTERSECTION;
        } else if (!coplanar.isEmpty() && coplanar.size() == sampled) {
            // Exact equal heights across the whole overlap — coincident even if
            // interval relation also labels the shared plane as "touch".
            kind = Kind.COINCIDENT_SURFACE;
        } else if (!touch.isEmpty() || !coplanar.isEmpty()) {
            kind = Kind.SURFACE_TOUCH;
        } else if (hMin > 0 && hMax < 0) {
            // Should be unreachable without crossings; keep safe fallback.
            kind = Kind.SURFACE_INTERSECTION;
        } else if (hMin > 1 || hMax < -1) {
            kind = Kind.VERTICAL_SEPARATION;
        } else {
            // |Δh|≤1 on some columns without sign change → contact band.
            kind = Kind.SURFACE_TOUCH;
        }

        if (RoofSurfaceRegistry.isActive()) {
            RoofSurfaceRegistry.stats().intersectionSegments += segments.size();
        }

        return new Evidence(
                overlapCells, touch, intersect, coplanar, crossings, segments,
                hMin, hMax, kind);
    }

    private record Interval(int min, int max) {}

    private static Interval intervalAt(RoofSurfaceQuery.Surface s, long xz) {
        Integer max = s.heightAt(xz);
        if (max == null) return null;
        Integer min = s.minYAt(xz);
        int lo;
        if (min != null) {
            lo = min;
        } else {
            lo = max - Math.max(0, s.thickness() - 1);
        }
        if (lo > max) lo = max;
        return new Interval(lo, max);
    }

    /** @return -1 separated, 0 touch, +1 interior overlap */
    private static int intervalRelation(Interval a, Interval b) {
        if (a.max < b.min - 1 || b.max < a.min - 1) return -1;
        if (a.max == b.min - 1 || b.max == a.min - 1 || a.max == b.min || b.max == a.min) {
            // Adjacent or shared boundary face → touch
            if (a.max < b.min || b.max < a.min) return 0;
            // Shared single plane
            if (a.min == a.max && b.min == b.max && a.min == b.min) return 0;
            if ((a.max == b.min && a.min < a.max) || (b.max == a.min && b.min < b.max)) return 0;
        }
        // Interior overlap
        int lo = Math.max(a.min, b.min);
        int hi = Math.min(a.max, b.max);
        if (lo < hi) return 1;
        if (lo == hi) return 0;
        return -1;
    }

    /**
     * Adjacent samples whose height delta changes sign (or crosses through zero band)
     * imply a continuous crossing between grid cells — even when neither cell has |d|≤1.
     */
    static List<Crossing> findSignChangeCrossings(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> overlapCells
    ) {
        List<Crossing> out = new ArrayList<>();
        if (overlapCells == null || overlapCells.isEmpty()) return out;
        // Check +X and +Z neighbors only (each edge once).
        for (long k : overlapCells) {
            Integer da = deltaAt(a, b, k);
            if (da == null) continue;
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            tryCrossing(out, a, b, overlapCells, k, da, x + 1, z);
            tryCrossing(out, a, b, overlapCells, k, da, x, z + 1);
        }
        return out;
    }

    private static void tryCrossing(
            List<Crossing> out,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> overlap,
            long cellA,
            int deltaA,
            int nx,
            int nz
    ) {
        if (!MassBooleanComposition.inPackRange2(nx, nz)) return;
        long cellB = MassBooleanComposition.pack2(nx, nz);
        if (!overlap.contains(cellB)) return;
        Integer deltaB = deltaAt(a, b, cellB);
        if (deltaB == null) return;
        if (crossesBetween(deltaA, deltaB)) {
            out.add(new Crossing(cellA, cellB, deltaA, deltaB));
        }
    }

    /**
     * True when adjacent height deltas have opposite signs — the continuous design
     * surface crosses between samples (including +2/−2 and +1/−1).
     * Zero on either side is coplanar at a sample and handled as discrete touch.
     */
    public static boolean crossesBetween(int d0, int d1) {
        return (long) d0 * (long) d1 < 0;
    }

    private static Integer deltaAt(RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, long xz) {
        Integer ha = a.heightAt(xz);
        Integer hb = b.heightAt(xz);
        if (ha == null || hb == null) return null;
        return ha - hb;
    }

    private static List<Set<Long>> connectedComponents(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return List.of();
        LinkedHashSet<Long> remaining = new LinkedHashSet<>(cells);
        List<Set<Long>> out = new ArrayList<>();
        while (!remaining.isEmpty()) {
            long start = remaining.iterator().next();
            LinkedHashSet<Long> comp = new LinkedHashSet<>();
            ArrayList<Long> q = new ArrayList<>();
            q.add(start);
            remaining.remove(start);
            while (!q.isEmpty()) {
                long c = q.remove(q.size() - 1);
                comp.add(c);
                int x = MassBooleanComposition.unpackX(c);
                int z = MassBooleanComposition.unpackZ(c);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = x + d[0];
                    int nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long n = MassBooleanComposition.pack2(nx, nz);
                    if (remaining.remove(n)) q.add(n);
                }
            }
            out.add(Set.copyOf(comp));
        }
        return out;
    }
}
