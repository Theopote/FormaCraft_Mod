package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Deterministic roof–roof spatial facts (Phase 02.4.2.1 Task D).
 * <p>
 * Horizontal projection relations and vertical surface relations are recorded
 * independently — never collapsed into a single exclusive enum.
 * Example: {@link Horizontal#PROJECTED_OVERLAP} + {@link Vertical#VERTICAL_SEPARATION}.
 * Classification: GEOMETRY. Does not decide junction design intent.
 */
public final class RoofSpatialRelation {
    private RoofSpatialRelation() {}

    /** HARD_CONSTRAINT — refuse pathological pair scans. */
    public static final int MAX_FOOTPRINT_CELLS = 250_000;
    public static final int MAX_PAIR_QUERIES = 10_000;

    public static final class Stats {
        public int queries;
        public int pairCandidates;
        public int broadPhaseRejects;
        public int narrowPhaseCells;
        public long elapsedNanos;

        public void reset() {
            queries = 0;
            pairCandidates = 0;
            broadPhaseRejects = 0;
            narrowPhaseCells = 0;
            elapsedNanos = 0L;
        }
    }

    private static final ThreadLocal<Stats> STATS = ThreadLocal.withInitial(Stats::new);

    public static Stats stats() {
        return STATS.get();
    }

    public enum Horizontal {
        DISJOINT,
        EDGE_TOUCH,
        CORNER_TOUCH,
        PROJECTED_OVERLAP,
        CONTAINMENT,
        COINCIDENT
    }

    public enum Vertical {
        /** Same attachment band / interlocking heights possible. */
        LEVEL_ALIGNED,
        VERTICAL_SEPARATION,
        /** Discrete surface samples indicate intersecting slope heights. */
        SURFACE_INTERSECTION,
        UNKNOWN
    }

    /**
     * @param overlapCore      intersection of core footprints
     * @param overlapEave      intersection of eave footprints (may exceed core)
     * @param contactEdge      face-adjacent cells of A that touch B (core)
     * @param contactCorner    corner-adjacent only cells of A
     * @param heightDeltaMin   min (heightA - heightB) on overlap; 0 when unknown
     * @param heightDeltaMax   max (heightA - heightB) on overlap
     * @param junctionCandidates XZ cells that may host ridge/valley work later
     */
    public record Query(
            Horizontal horizontal,
            Vertical vertical,
            Set<Long> overlapCore,
            Set<Long> overlapEave,
            Set<Long> contactEdge,
            Set<Long> contactCorner,
            int attachmentDeltaY,
            int heightDeltaMin,
            int heightDeltaMax,
            Set<Long> junctionCandidates,
            boolean eaveOnlyOverlap
    ) {
        public Query {
            horizontal = horizontal == null ? Horizontal.DISJOINT : horizontal;
            vertical = vertical == null ? Vertical.UNKNOWN : vertical;
            overlapCore = overlapCore == null ? Set.of() : Set.copyOf(overlapCore);
            overlapEave = overlapEave == null ? Set.of() : Set.copyOf(overlapEave);
            contactEdge = contactEdge == null ? Set.of() : Set.copyOf(contactEdge);
            contactCorner = contactCorner == null ? Set.of() : Set.copyOf(contactCorner);
            junctionCandidates = junctionCandidates == null ? Set.of() : Set.copyOf(junctionCandidates);
        }

        /** Swap A/B: horizontal containment reverses; height deltas negate. */
        public Query swapped() {
            Horizontal h = horizontal;
            if (h == Horizontal.CONTAINMENT) {
                // Still containment of the other; caller interprets direction via ids.
                h = Horizontal.CONTAINMENT;
            }
            return new Query(
                    h,
                    vertical,
                    overlapCore,
                    overlapEave,
                    contactEdge,
                    contactCorner,
                    -attachmentDeltaY,
                    -heightDeltaMax,
                    -heightDeltaMin,
                    junctionCandidates,
                    eaveOnlyOverlap
            );
        }
    }

    public static Query classify(RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b) {
        long t0 = System.nanoTime();
        Stats st = stats();
        st.queries++;
        st.pairCandidates++;
        try {
            return classifyTimed(a, b, st);
        } finally {
            st.elapsedNanos += System.nanoTime() - t0;
        }
    }

    private static Query classifyTimed(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, Stats st
    ) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return disjoint();
        }
        if (!a.aabbTouches(b) && !eaveAabbTouches(a, b)) {
            st.broadPhaseRejects++;
            return disjoint();
        }

        Set<Long> coreA = a.footprintMask();
        Set<Long> coreB = b.footprintMask();
        if (coreA.size() > MAX_FOOTPRINT_CELLS || coreB.size() > MAX_FOOTPRINT_CELLS) {
            return disjoint();
        }
        Set<Long> eaveA = a.eaveFootprint().isEmpty() ? coreA : a.eaveFootprint();
        Set<Long> eaveB = b.eaveFootprint().isEmpty() ? coreB : b.eaveFootprint();

        Set<Long> overlapCore = intersect(coreA, coreB);
        Set<Long> overlapEave = intersect(eaveA, eaveB);
        st.narrowPhaseCells += Math.min(coreA.size(), coreB.size());
        boolean eaveOnly = overlapCore.isEmpty() && !overlapEave.isEmpty();

        Horizontal horizontal;
        Set<Long> edge = Set.of();
        Set<Long> corner = Set.of();
        if (overlapCore.equals(coreA) && overlapCore.equals(coreB) && !overlapCore.isEmpty()) {
            horizontal = Horizontal.COINCIDENT;
        } else if (!overlapCore.isEmpty()
                && (coreA.containsAll(coreB) || coreB.containsAll(coreA))) {
            horizontal = Horizontal.CONTAINMENT;
        } else if (!overlapCore.isEmpty() || eaveOnly) {
            horizontal = Horizontal.PROJECTED_OVERLAP;
        } else {
            Contact c = contact(coreA, coreB);
            edge = c.edge;
            corner = c.corner;
            if (!edge.isEmpty()) horizontal = Horizontal.EDGE_TOUCH;
            else if (!corner.isEmpty()) horizontal = Horizontal.CORNER_TOUCH;
            else if (!overlapEave.isEmpty()) {
                horizontal = Horizontal.PROJECTED_OVERLAP;
                eaveOnly = true;
            } else {
                return disjoint();
            }
        }

        int attachDelta = a.attachmentY() - b.attachmentY();
        Vertical vertical = Vertical.UNKNOWN;
        int hMin = 0;
        int hMax = 0;
        Set<Long> junction = new LinkedHashSet<>();

        if (!a.surfaceHeightByXz().isEmpty() && !b.surfaceHeightByXz().isEmpty()
                && !overlapEave.isEmpty()) {
            boolean anyIntersect = false;
            boolean anySep = false;
            hMin = Integer.MAX_VALUE;
            hMax = Integer.MIN_VALUE;
            for (long xz : overlapEave) {
                Integer ha = a.heightAt(xz);
                Integer hb = b.heightAt(xz);
                if (ha == null || hb == null) continue;
                int d = ha - hb;
                hMin = Math.min(hMin, d);
                hMax = Math.max(hMax, d);
                if (ha.equals(hb) || Math.abs(d) <= 1) {
                    anyIntersect = true;
                    junction.add(xz);
                } else {
                    anySep = true;
                }
            }
            if (hMin == Integer.MAX_VALUE) {
                hMin = 0;
                hMax = 0;
                vertical = classifyByAttachment(attachDelta);
            } else if (anyIntersect) {
                vertical = Vertical.SURFACE_INTERSECTION;
            } else if (anySep) {
                vertical = Vertical.VERTICAL_SEPARATION;
            } else {
                vertical = classifyByAttachment(attachDelta);
            }
        } else {
            vertical = classifyByAttachment(attachDelta);
            if (horizontal == Horizontal.PROJECTED_OVERLAP
                    || horizontal == Horizontal.CONTAINMENT
                    || horizontal == Horizontal.COINCIDENT) {
                junction.addAll(overlapCore.isEmpty() ? overlapEave : overlapCore);
            } else if (horizontal == Horizontal.EDGE_TOUCH) {
                junction.addAll(edge);
            }
        }

        return new Query(
                horizontal,
                vertical,
                overlapCore,
                overlapEave,
                edge,
                corner,
                attachDelta,
                hMin,
                hMax,
                junction,
                eaveOnly
        );
    }

    /** Classify all pairs (i&lt;j) — order-independent facts. */
    public static List<Query> classifyAll(List<RoofSurfaceQuery.Surface> surfaces) {
        List<Query> out = new ArrayList<>();
        if (surfaces == null) return out;
        int pairs = 0;
        for (int i = 0; i < surfaces.size(); i++) {
            for (int j = i + 1; j < surfaces.size(); j++) {
                if (++pairs > MAX_PAIR_QUERIES) return out;
                out.add(classify(surfaces.get(i), surfaces.get(j)));
            }
        }
        return out;
    }

    private static Vertical classifyByAttachment(int attachDelta) {
        if (Math.abs(attachDelta) <= 1) return Vertical.LEVEL_ALIGNED;
        return Vertical.VERTICAL_SEPARATION;
    }

    private static Query disjoint() {
        return new Query(
                Horizontal.DISJOINT, Vertical.UNKNOWN,
                Set.of(), Set.of(), Set.of(), Set.of(),
                0, 0, 0, Set.of(), false);
    }

    private static boolean eaveAabbTouches(RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b) {
        return a.aabbTouches(b);
    }

    private static Set<Long> intersect(Set<Long> a, Set<Long> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        Set<Long> small = a.size() <= b.size() ? a : b;
        Set<Long> large = a.size() <= b.size() ? b : a;
        for (long k : small) {
            if (large.contains(k)) out.add(k);
        }
        return out;
    }

    private record Contact(Set<Long> edge, Set<Long> corner) {}

    private static Contact contact(Set<Long> a, Set<Long> b) {
        LinkedHashSet<Long> edge = new LinkedHashSet<>();
        LinkedHashSet<Long> corner = new LinkedHashSet<>();
        for (long k : a) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            boolean face = contains(b, x + 1, z) || contains(b, x - 1, z)
                    || contains(b, x, z + 1) || contains(b, x, z - 1);
            if (face) {
                edge.add(k);
                continue;
            }
            boolean corn = contains(b, x + 1, z + 1) || contains(b, x + 1, z - 1)
                    || contains(b, x - 1, z + 1) || contains(b, x - 1, z - 1);
            if (corn) corner.add(k);
        }
        return new Contact(edge, corner);
    }

    private static boolean contains(Set<Long> set, int x, int z) {
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        return set.contains(MassBooleanComposition.pack2(x, z));
    }
}
