package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Continuous + discrete roof surface intersection evidence (Phase 02.4.2.2-B/C).
 * <p>
 * Intersections come from adjacent-sample sign changes inside 4-connected valid
 * overlap domains, or same-Y discrete shared voxels — never global
 * {@code hMin < 0 && hMax > 0}. Classification: GEOMETRY.
 */
public final class RoofSurfaceIntersection {
    private RoofSurfaceIntersection() {}

    public static final int MAX_OVERLAP_CELLS = 80_000;
    public static final int MAX_EDGE_SAMPLES = 200_000;

    public enum Kind {
        NONE,
        SURFACE_TOUCH,
        SURFACE_INTERSECTION,
        COINCIDENT_SURFACE,
        VERTICAL_SEPARATION,
        UNKNOWN
    }

    /** Slope-based join class (P0-04) — independent of Kind aggregate. */
    public enum JoinClass {
        VALLEY,
        RIDGE,
        HIP,
        COPLANAR_SEAM,
        TOUCH_ONLY,
        INVALID_OR_UNKNOWN
    }

    /**
     * @param overlapCells           horizontal overlap examined
     * @param discreteTouchCells     columns where thickness intervals touch
     * @param discreteIntersectCells columns where thickness intervals overlap interior / same-Y
     * @param coplanarCells          columns with near-equal surface heights
     * @param crossingEdges          adjacent-sample sign-change crossings (between cells)
     * @param segments               connected crossing/touch segments (pack2 seeds)
     * @param heightDeltaMin         min (hA-hB) on overlap with both heights
     * @param heightDeltaMax         max (hA-hB)
     * @param kind                   aggregate vertical fact
     * @param joinClass              slope-derived join class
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
            Kind kind,
            JoinClass joinClass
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
            joinClass = joinClass == null ? JoinClass.INVALID_OR_UNKNOWN : joinClass;
        }

        /** Compat constructor without joinClass. */
        public Evidence(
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
            this(overlapCells, discreteTouchCells, discreteIntersectCells, coplanarCells,
                    crossingEdges, segments, heightDeltaMin, heightDeltaMax, kind,
                    JoinClass.INVALID_OR_UNKNOWN);
        }

        public boolean isEmpty() {
            return discreteTouchCells.isEmpty()
                    && discreteIntersectCells.isEmpty()
                    && coplanarCells.isEmpty()
                    && crossingEdges.isEmpty();
        }

        public boolean intersects() {
            return !discreteIntersectCells.isEmpty() || !crossingEdges.isEmpty()
                    || kind == Kind.SURFACE_INTERSECTION;
        }

        /** Negate height deltas / reverse crossings for Query.swapped(). */
        public Evidence swapped() {
            List<Crossing> rev = new ArrayList<>(crossingEdges.size());
            for (Crossing c : crossingEdges) {
                rev.add(new Crossing(c.cellB(), c.cellA(), -c.deltaB(), -c.deltaA()));
            }
            return new Evidence(
                    overlapCells,
                    discreteTouchCells,
                    discreteIntersectCells,
                    coplanarCells,
                    rev,
                    segments,
                    -heightDeltaMax,
                    -heightDeltaMin,
                    kind,
                    joinClass);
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
                    0, 0, Kind.UNKNOWN, JoinClass.INVALID_OR_UNKNOWN);
        }
        if (overlapCells.size() > MAX_OVERLAP_CELLS) {
            return new Evidence(overlapCells, Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN, JoinClass.INVALID_OR_UNKNOWN);
        }
        if (!a.hasHeights() || !b.hasHeights()) {
            return new Evidence(overlapCells, Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN, JoinClass.INVALID_OR_UNKNOWN);
        }

        LinkedHashSet<Long> valid = new LinkedHashSet<>();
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
            valid.add(xz);
            sampled++;
            int d = ha - hb;
            hMin = Math.min(hMin, d);
            hMax = Math.max(hMax, d);
            if (Math.abs(d) == 0) {
                coplanar.add(xz);
            }

            // Prefer sparse occupied Y sets (P0-01/02): same-Y shared voxel = INTERSECT.
            Set<Integer> ya = a.occupiedYsAt(xz);
            Set<Integer> yb = b.occupiedYsAt(xz);
            if (!ya.isEmpty() && !yb.isEmpty()) {
                boolean shared = false;
                for (int y : ya) {
                    if (yb.contains(y)) {
                        shared = true;
                        break;
                    }
                }
                if (shared) {
                    intersect.add(xz);
                    continue;
                }
                // Face-adjacent thickness without shared Y → touch
                int aMin = ya.stream().mapToInt(Integer::intValue).min().orElse(ha);
                int aMax = ya.stream().mapToInt(Integer::intValue).max().orElse(ha);
                int bMin = yb.stream().mapToInt(Integer::intValue).min().orElse(hb);
                int bMax = yb.stream().mapToInt(Integer::intValue).max().orElse(hb);
                if (aMax == bMin - 1 || bMax == aMin - 1) {
                    touch.add(xz);
                }
                continue;
            }

            Interval ia = intervalAt(a, xz);
            Interval ib = intervalAt(b, xz);
            if (ia == null || ib == null) continue;
            int rel = intervalRelation(ia, ib);
            if (rel == 0) touch.add(xz);
            else if (rel > 0) intersect.add(xz);
        }

        // Crossings only inside 4-connected valid domains (P0-03) — no global hMin/hMax rule
        // across disconnected domains. Within a connected component, opposite-sign deltas
        // (including zero-band samples that break adjacent-edge detection) still count.
        List<Crossing> crossings = findSignChangeCrossingsInDomains(a, b, valid);
        if (crossings.size() > MAX_EDGE_SAMPLES) {
            crossings = crossings.subList(0, MAX_EDGE_SAMPLES);
        }
        boolean componentStraddle = false;
        for (Set<Long> component : connectedComponents(valid)) {
            int cMin = Integer.MAX_VALUE;
            int cMax = Integer.MIN_VALUE;
            for (long k : component) {
                Integer d = deltaAt(a, b, k);
                if (d == null) continue;
                cMin = Math.min(cMin, d);
                cMax = Math.max(cMax, d);
            }
            if (cMin < Integer.MAX_VALUE && cMin < 0 && cMax > 0) {
                componentStraddle = true;
                break;
            }
        }

        LinkedHashSet<Long> seed = new LinkedHashSet<>();
        seed.addAll(touch);
        seed.addAll(intersect);
        seed.addAll(coplanar);
        for (Crossing c : crossings) {
            seed.add(c.cellA());
            seed.add(c.cellB());
        }
        if (componentStraddle) {
            // Seed zero-band / near-zero cells so segments stay connected across the join.
            for (long k : valid) {
                Integer d = deltaAt(a, b, k);
                if (d != null && Math.abs(d) <= 1) seed.add(k);
            }
        }
        List<Set<Long>> segments = connectedComponents(seed);

        if (sampled == 0) {
            return new Evidence(overlapCells, Set.of(), Set.of(), Set.of(), List.of(), List.of(),
                    0, 0, Kind.UNKNOWN, JoinClass.INVALID_OR_UNKNOWN);
        }
        if (hMin == Integer.MAX_VALUE) {
            hMin = 0;
            hMax = 0;
        }

        Kind kind;
        // P0-03: global hMin/hMax across disconnected domains is NOT enough;
        // require crossings, discrete intersect, or per-component sign straddle.
        if (!intersect.isEmpty() || !crossings.isEmpty() || componentStraddle) {
            kind = Kind.SURFACE_INTERSECTION;
        } else if (!coplanar.isEmpty() && coplanar.size() == sampled) {
            kind = Kind.COINCIDENT_SURFACE;
        } else if (!touch.isEmpty() || !coplanar.isEmpty()) {
            kind = Kind.SURFACE_TOUCH;
        } else if (hMin > 1 || hMax < -1) {
            kind = Kind.VERTICAL_SEPARATION;
        } else {
            kind = Kind.SURFACE_TOUCH;
        }

        JoinClass join = classifyJoin(a, b, valid, intersect, coplanar, crossings, kind);

        if (RoofSurfaceRegistry.isActive()) {
            RoofSurfaceRegistry.stats().intersectionSegments += segments.size();
        }

        return new Evidence(
                overlapCells, touch, intersect, coplanar, crossings, segments,
                hMin, hMax, kind, join);
    }

    /**
     * Slope-based join class (P0-04): valley vs ridge vs hip vs coplanar —
     * not intersect⇒valley / coincident⇒ridge.
     */
    static JoinClass classifyJoin(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> valid,
            Set<Long> discreteIntersect,
            Set<Long> coplanar,
            List<Crossing> crossings,
            Kind kind
    ) {
        if (kind == Kind.COINCIDENT_SURFACE) {
            return JoinClass.COPLANAR_SEAM;
        }
        if (kind == Kind.VERTICAL_SEPARATION || kind == Kind.NONE) {
            return JoinClass.TOUCH_ONLY;
        }
        if (kind == Kind.SURFACE_TOUCH
                && crossings.isEmpty()
                && discreteIntersect.isEmpty()) {
            return JoinClass.TOUCH_ONLY;
        }

        long probe;
        long probeB = -1;
        if (!crossings.isEmpty()) {
            probe = crossings.get(0).cellA();
            probeB = crossings.get(0).cellB();
        } else if (!discreteIntersect.isEmpty()) {
            probe = discreteIntersect.iterator().next();
        } else if (coplanar != null && !coplanar.isEmpty()) {
            probe = coplanar.iterator().next();
        } else if (valid != null && !valid.isEmpty()) {
            probe = valid.iterator().next();
        } else {
            return JoinClass.INVALID_OR_UNKNOWN;
        }
        return classifyAtProbe(a, b, probe, probeB);
    }

    /**
     * Valley vs ridge from how each slope drops relative to the intersection curve.
     * Final Gate: do not use n=(gA-gB) which makes the RIDGE branch unreachable.
     * Both sides rise away from the curve → VALLEY; both fall away → RIDGE; mixed → HIP.
     */
    public static JoinClass classifyAtProbe(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, long probe, long probeB
    ) {
        double[] ga = gradient(a, probe);
        double[] gb = gradient(b, probe);
        if (ga == null || gb == null) {
            return JoinClass.INVALID_OR_UNKNOWN;
        }
        double magA = Math.hypot(ga[0], ga[1]);
        double magB = Math.hypot(gb[0], gb[1]);
        if (magA < 1e-6 && magB < 1e-6) {
            return JoinClass.COPLANAR_SEAM;
        }
        if (magA < 1e-6 || magB < 1e-6) {
            return JoinClass.HIP;
        }
        // Curve tangent from crossing edge when available; else from gradient cross.
        double tx;
        double tz;
        if (probeB >= 0) {
            int x0 = MassBooleanComposition.unpackX(probe);
            int z0 = MassBooleanComposition.unpackZ(probe);
            int x1 = MassBooleanComposition.unpackX(probeB);
            int z1 = MassBooleanComposition.unpackZ(probeB);
            tx = x1 - x0;
            tz = z1 - z0;
        } else {
            // Perpendicular to average gradient as a stand-in tangent.
            tx = -(ga[1] + gb[1]);
            tz = ga[0] + gb[0];
        }
        double tMag = Math.hypot(tx, tz);
        // Opposing collinear gradients make average-tangent degenerate — use perpendicular to ga.
        if (tMag < 1e-6) {
            tx = -ga[1];
            tz = ga[0];
            tMag = Math.hypot(tx, tz);
            if (tMag < 1e-6) return JoinClass.HIP;
        }
        tx /= tMag;
        tz /= tMag;
        // Horizontal normal to the curve (left of tangent).
        double nx = -tz;
        double nz = tx;
        // Drop toward curve: projection of -gradient onto n (positive = falls toward +n side).
        // Rise away from curve on both sides of a valley when each slope falls toward the seam.
        double fallA = -(ga[0] * nx + ga[1] * nz);
        double fallB = -(gb[0] * nx + gb[1] * nz);
        // Sample neighbor heights on both sides of the tangent to see if height increases away.
        int px = MassBooleanComposition.unpackX(probe);
        int pz = MassBooleanComposition.unpackZ(probe);
        long plus = MassBooleanComposition.pack2(px + (int) Math.round(nx), pz + (int) Math.round(nz));
        long minus = MassBooleanComposition.pack2(px - (int) Math.round(nx), pz - (int) Math.round(nz));
        Integer ha = a.heightAt(probe);
        Integer hb = b.heightAt(probe);
        Integer aPlus = a.heightAt(plus);
        Integer aMinus = a.heightAt(minus);
        Integer bPlus = b.heightAt(plus);
        Integer bMinus = b.heightAt(minus);
        boolean aRisesAway = risesAway(ha, aPlus, aMinus);
        boolean bRisesAway = risesAway(hb, bPlus, bMinus);
        boolean aFallsAway = fallsAway(ha, aPlus, aMinus);
        boolean bFallsAway = fallsAway(hb, bPlus, bMinus);
        if (aRisesAway && bRisesAway) return JoinClass.VALLEY;
        if (aFallsAway && bFallsAway) return JoinClass.RIDGE;
        // Gradient-only: opposing slopes (dot < 0) facing a shared seam → VALLEY; aligned → RIDGE.
        double dot = ga[0] * gb[0] + ga[1] * gb[1];
        if (magA > 0.05 && magB > 0.05) {
            if (dot < -0.05) return JoinClass.VALLEY;
            if (dot > 0.05 && aFallsAway && bFallsAway) return JoinClass.RIDGE;
        }
        if (fallA * fallB < 0 && Math.abs(fallA) > 0.05 && Math.abs(fallB) > 0.05) {
            return JoinClass.VALLEY;
        }
        if (ha != null && hb != null && Math.abs(ha - hb) <= 1 && magA > 0.05 && magB > 0.05) {
            if (dot < -0.05) return JoinClass.VALLEY;
            if (dot > 0.05) return JoinClass.RIDGE;
        }
        return JoinClass.HIP;
    }

    /** Post-retention: upper envelope (max height) at seam → VALLEY; peak retained → RIDGE. */
    public static JoinClass classifyAfterRetention(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, long probe
    ) {
        if (a == null || b == null) return JoinClass.INVALID_OR_UNKNOWN;
        Integer ha = a.heightAt(probe);
        Integer hb = b.heightAt(probe);
        if (ha == null && hb == null) return JoinClass.INVALID_OR_UNKNOWN;
        if (ha == null || hb == null) return JoinClass.HIP;
        if (Math.abs(ha - hb) <= 1) {
            // Coplanar-ish retained seam: use gradient rise-away test.
            return classifyAtProbe(a, b, probe, -1);
        }
        // Upper envelope retention keeps max(ha,hb) → classic valley fill under eaves.
        // When both slopes fall away from a retained peak, ridge.
        // No tautology fallback (ha>=hb || hb>=ha is always true for ints).
        JoinClass base = classifyAtProbe(a, b, probe, -1);
        if (base == JoinClass.RIDGE || base == JoinClass.VALLEY || base == JoinClass.COPLANAR_SEAM) {
            return base;
        }
        return JoinClass.INVALID_OR_UNKNOWN;
    }

    private static boolean risesAway(Integer h0, Integer plus, Integer minus) {
        if (h0 == null) return false;
        boolean upPlus = plus != null && plus > h0;
        boolean upMinus = minus != null && minus > h0;
        return upPlus || upMinus;
    }

    private static boolean fallsAway(Integer h0, Integer plus, Integer minus) {
        if (h0 == null) return false;
        boolean downPlus = plus != null && plus < h0;
        boolean downMinus = minus != null && minus < h0;
        return downPlus || downMinus;
    }

    private static double[] gradient(RoofSurfaceQuery.Surface s, long pack2) {
        Integer h = s.heightAt(pack2);
        if (h == null) return null;
        int x = MassBooleanComposition.unpackX(pack2);
        int z = MassBooleanComposition.unpackZ(pack2);
        double gx = 0;
        double gz = 0;
        int nx = 0;
        int nz = 0;
        Integer hx1 = heightAt(s, x + 1, z);
        Integer hx0 = heightAt(s, x - 1, z);
        if (hx1 != null) { gx += hx1 - h; nx++; }
        if (hx0 != null) { gx += h - hx0; nx++; }
        Integer hz1 = heightAt(s, x, z + 1);
        Integer hz0 = heightAt(s, x, z - 1);
        if (hz1 != null) { gz += hz1 - h; nz++; }
        if (hz0 != null) { gz += h - hz0; nz++; }
        if (nx == 0 && nz == 0) return new double[]{0, 0};
        return new double[]{nx == 0 ? 0 : gx / nx, nz == 0 ? 0 : gz / nz};
    }

    private static Integer heightAt(RoofSurfaceQuery.Surface s, int x, int z) {
        if (!MassBooleanComposition.inPackRange2(x, z)) return null;
        return s.heightAt(MassBooleanComposition.pack2(x, z));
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
            if (a.max < b.min || b.max < a.min) return 0;
            if (a.min == a.max && b.min == b.max && a.min == b.min) return 0;
            if ((a.max == b.min && a.min < a.max) || (b.max == a.min && b.min < b.max)) return 0;
        }
        int lo = Math.max(a.min, b.min);
        int hi = Math.min(a.max, b.max);
        if (lo < hi) return 1;
        if (lo == hi) return 0;
        return -1;
    }

    /**
     * Sign-change crossings only within each 4-connected component of valid height samples.
     */
    static List<Crossing> findSignChangeCrossingsInDomains(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> valid
    ) {
        List<Crossing> out = new ArrayList<>();
        if (valid == null || valid.isEmpty()) return out;
        for (Set<Long> component : connectedComponents(valid)) {
            for (long k : component) {
                Integer da = deltaAt(a, b, k);
                if (da == null) continue;
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                tryCrossing(out, a, b, component, k, da, x + 1, z);
                tryCrossing(out, a, b, component, k, da, x, z + 1);
                if (out.size() > MAX_EDGE_SAMPLES) return out;
            }
        }
        return out;
    }

    /** @deprecated Prefer {@link #findSignChangeCrossingsInDomains}; kept for tests. */
    static List<Crossing> findSignChangeCrossings(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> overlapCells
    ) {
        LinkedHashSet<Long> valid = new LinkedHashSet<>();
        if (overlapCells != null) {
            for (long k : overlapCells) {
                if (deltaAt(a, b, k) != null) valid.add(k);
            }
        }
        return findSignChangeCrossingsInDomains(a, b, valid);
    }

    private static void tryCrossing(
            List<Crossing> out,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> domain,
            long cellA,
            int deltaA,
            int nx,
            int nz
    ) {
        if (!MassBooleanComposition.inPackRange2(nx, nz)) return;
        long cellB = MassBooleanComposition.pack2(nx, nz);
        if (!domain.contains(cellB)) return;
        Integer deltaB = deltaAt(a, b, cellB);
        if (deltaB == null) return;
        if (crossesBetween(deltaA, deltaB)) {
            out.add(new Crossing(cellA, cellB, deltaA, deltaB));
        }
    }

    /**
     * True when adjacent height deltas have opposite signs — the continuous design
     * surface crosses between samples (including +2/−2 and +1/−1).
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
