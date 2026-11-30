package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Deterministic roof–roof spatial facts (Phase 02.4.2.1 / 02.4.2.2-A/B).
 * <p>
 * Horizontal projection relations and vertical surface relations are recorded
 * independently — never collapsed into a single exclusive enum.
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
        public int budgetExceeded;
        public long elapsedNanos;

        public void reset() {
            queries = 0;
            pairCandidates = 0;
            broadPhaseRejects = 0;
            narrowPhaseCells = 0;
            budgetExceeded = 0;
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
        COINCIDENT,
        /** Incomplete — do not treat as geometric DISJOINT. */
        UNKNOWN
    }

    public enum Vertical {
        VERTICAL_SEPARATION,
        SURFACE_TOUCH,
        SURFACE_INTERSECTION,
        COINCIDENT_SURFACE,
        UNKNOWN,
        /**
         * @deprecated Attachment-band heuristic only — not a surface fact.
         * Retained for binary compat; classify no longer emits this from attach ΔY alone.
         */
        @Deprecated
        LEVEL_ALIGNED
    }

    public enum ContainmentDirection {
        NONE,
        A_CONTAINS_B,
        B_CONTAINS_A
    }

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        MISSING_HEIGHTS
    }

    /**
     * @param horizontal           legacy aggregate (core preferred, else eave)
     * @param coreHorizontal       core-footprint relation
     * @param eaveHorizontal       eave-footprint relation
     * @param vertical             surface vertical fact (not attach ΔY)
     * @param containment          who contains whom when CONTAINMENT
     * @param overlapCore          intersection of core footprints
     * @param overlapEave          intersection of eave footprints
     * @param contactEdgeA         face-adjacent cells of A that touch B (core)
     * @param contactCornerA       corner-adjacent only cells of A
     * @param contactEdgeB         face-adjacent cells of B that touch A
     * @param contactCornerB       corner-adjacent only cells of B
     * @param attachmentDeltaY     A.attach − B.attach (independent attribute)
     * @param heightDeltaMin       min (heightA − heightB) on overlap; 0 when unknown
     * @param heightDeltaMax       max (heightA − heightB) on overlap
     * @param junctionCandidates   XZ cells that may host ridge/valley work later
     * @param eaveOnlyOverlap      true when eave overlaps but cores do not
     * @param intersection         continuous/discrete evidence (may be empty)
     * @param completeness         budget / height completeness
     */
    public record Query(
            Horizontal horizontal,
            Horizontal coreHorizontal,
            Horizontal eaveHorizontal,
            Vertical vertical,
            ContainmentDirection containment,
            Set<Long> overlapCore,
            Set<Long> overlapEave,
            Set<Long> contactEdgeA,
            Set<Long> contactCornerA,
            Set<Long> contactEdgeB,
            Set<Long> contactCornerB,
            int attachmentDeltaY,
            int heightDeltaMin,
            int heightDeltaMax,
            Set<Long> junctionCandidates,
            boolean eaveOnlyOverlap,
            RoofSurfaceIntersection.Evidence intersection,
            Completeness completeness
    ) {
        public Query {
            horizontal = horizontal == null ? Horizontal.DISJOINT : horizontal;
            coreHorizontal = coreHorizontal == null ? Horizontal.DISJOINT : coreHorizontal;
            eaveHorizontal = eaveHorizontal == null ? Horizontal.DISJOINT : eaveHorizontal;
            vertical = vertical == null ? Vertical.UNKNOWN : vertical;
            containment = containment == null ? ContainmentDirection.NONE : containment;
            overlapCore = overlapCore == null ? Set.of() : Set.copyOf(overlapCore);
            overlapEave = overlapEave == null ? Set.of() : Set.copyOf(overlapEave);
            contactEdgeA = contactEdgeA == null ? Set.of() : Set.copyOf(contactEdgeA);
            contactCornerA = contactCornerA == null ? Set.of() : Set.copyOf(contactCornerA);
            contactEdgeB = contactEdgeB == null ? Set.of() : Set.copyOf(contactEdgeB);
            contactCornerB = contactCornerB == null ? Set.of() : Set.copyOf(contactCornerB);
            junctionCandidates = junctionCandidates == null ? Set.of() : Set.copyOf(junctionCandidates);
            intersection = intersection == null
                    ? new RoofSurfaceIntersection.Evidence(
                    Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), 0, 0,
                    RoofSurfaceIntersection.Kind.UNKNOWN)
                    : intersection;
            completeness = completeness == null ? Completeness.COMPLETE : completeness;
        }

        /** Legacy alias — A-side edge contact. */
        public Set<Long> contactEdge() {
            return contactEdgeA;
        }

        /** Legacy alias — A-side corner contact. */
        public Set<Long> contactCorner() {
            return contactCornerA;
        }

        /** Swap A/B: containment reverses; height deltas negate; contacts swap. */
        public Query swapped() {
            ContainmentDirection c = switch (containment) {
                case A_CONTAINS_B -> ContainmentDirection.B_CONTAINS_A;
                case B_CONTAINS_A -> ContainmentDirection.A_CONTAINS_B;
                default -> ContainmentDirection.NONE;
            };
            return new Query(
                    horizontal,
                    coreHorizontal,
                    eaveHorizontal,
                    vertical,
                    c,
                    overlapCore,
                    overlapEave,
                    contactEdgeB,
                    contactCornerB,
                    contactEdgeA,
                    contactCornerA,
                    -attachmentDeltaY,
                    -heightDeltaMax,
                    -heightDeltaMin,
                    junctionCandidates,
                    eaveOnlyOverlap,
                    intersection == null ? null : intersection.swapped(),
                    completeness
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
            return disjoint(Completeness.COMPLETE);
        }
        if (!a.aabbTouches(b)) {
            st.broadPhaseRejects++;
            return disjoint(Completeness.COMPLETE);
        }

        Set<Long> coreA = a.footprintMask();
        Set<Long> coreB = b.footprintMask();
        if (coreA.size() > MAX_FOOTPRINT_CELLS || coreB.size() > MAX_FOOTPRINT_CELLS) {
            st.budgetExceeded++;
            return incomplete(Completeness.BUDGET_EXCEEDED, a.attachmentY() - b.attachmentY());
        }
        Set<Long> eaveA = a.eaveFootprint().isEmpty() ? coreA : a.eaveFootprint();
        Set<Long> eaveB = b.eaveFootprint().isEmpty() ? coreB : b.eaveFootprint();

        Set<Long> overlapCore = intersect(coreA, coreB);
        Set<Long> overlapEave = intersect(eaveA, eaveB);
        st.narrowPhaseCells += Math.min(coreA.size(), coreB.size());
        boolean eaveOnly = overlapCore.isEmpty() && !overlapEave.isEmpty();

        ContainmentDirection containment = ContainmentDirection.NONE;
        Horizontal coreH;
        Set<Long> edgeA = Set.of();
        Set<Long> cornerA = Set.of();
        Set<Long> edgeB = Set.of();
        Set<Long> cornerB = Set.of();

        if (overlapCore.equals(coreA) && overlapCore.equals(coreB) && !overlapCore.isEmpty()) {
            coreH = Horizontal.COINCIDENT;
        } else if (!overlapCore.isEmpty() && coreA.containsAll(coreB)) {
            coreH = Horizontal.CONTAINMENT;
            containment = ContainmentDirection.A_CONTAINS_B;
        } else if (!overlapCore.isEmpty() && coreB.containsAll(coreA)) {
            coreH = Horizontal.CONTAINMENT;
            containment = ContainmentDirection.B_CONTAINS_A;
        } else if (!overlapCore.isEmpty()) {
            coreH = Horizontal.PROJECTED_OVERLAP;
        } else {
            Contact ca = contact(coreA, coreB);
            Contact cb = contact(coreB, coreA);
            edgeA = ca.edge;
            cornerA = ca.corner;
            edgeB = cb.edge;
            cornerB = cb.corner;
            if (!edgeA.isEmpty() || !edgeB.isEmpty()) coreH = Horizontal.EDGE_TOUCH;
            else if (!cornerA.isEmpty() || !cornerB.isEmpty()) coreH = Horizontal.CORNER_TOUCH;
            else coreH = Horizontal.DISJOINT;
        }

        Horizontal eaveH;
        if (overlapEave.equals(eaveA) && overlapEave.equals(eaveB) && !overlapEave.isEmpty()) {
            eaveH = Horizontal.COINCIDENT;
        } else if (!overlapEave.isEmpty()
                && (eaveA.containsAll(eaveB) || eaveB.containsAll(eaveA))) {
            eaveH = Horizontal.CONTAINMENT;
        } else if (!overlapEave.isEmpty()) {
            eaveH = Horizontal.PROJECTED_OVERLAP;
        } else if (coreH == Horizontal.EDGE_TOUCH || coreH == Horizontal.CORNER_TOUCH) {
            eaveH = coreH;
        } else {
            eaveH = Horizontal.DISJOINT;
        }

        // Aggregate horizontal: prefer non-disjoint core; eave overlap does not erase core edge.
        Horizontal horizontal;
        if (coreH != Horizontal.DISJOINT) {
            horizontal = coreH;
        } else if (eaveH == Horizontal.PROJECTED_OVERLAP
                || eaveH == Horizontal.CONTAINMENT
                || eaveH == Horizontal.COINCIDENT) {
            horizontal = Horizontal.PROJECTED_OVERLAP;
            eaveOnly = true;
        } else {
            return disjoint(Completeness.COMPLETE);
        }

        int attachDelta = a.attachmentY() - b.attachmentY();
        Set<Long> analyzeCells = !overlapEave.isEmpty() ? overlapEave
                : (!overlapCore.isEmpty() ? overlapCore : edgeA);

        Completeness completeness = Completeness.COMPLETE;
        Vertical vertical = Vertical.UNKNOWN;
        int hMin = 0;
        int hMax = 0;
        RoofSurfaceIntersection.Evidence evidence = new RoofSurfaceIntersection.Evidence(
                Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), 0, 0,
                RoofSurfaceIntersection.Kind.UNKNOWN);
        Set<Long> junction = new LinkedHashSet<>();

        if (a.hasHeights() && b.hasHeights() && !analyzeCells.isEmpty()) {
            evidence = RoofSurfaceIntersection.analyze(a, b, analyzeCells);
            hMin = evidence.heightDeltaMin();
            hMax = evidence.heightDeltaMax();
            vertical = switch (evidence.kind()) {
                case SURFACE_INTERSECTION -> Vertical.SURFACE_INTERSECTION;
                case SURFACE_TOUCH -> Vertical.SURFACE_TOUCH;
                case COINCIDENT_SURFACE -> Vertical.COINCIDENT_SURFACE;
                case VERTICAL_SEPARATION -> Vertical.VERTICAL_SEPARATION;
                default -> Vertical.UNKNOWN;
            };
            junction.addAll(evidence.discreteIntersectCells());
            junction.addAll(evidence.discreteTouchCells());
            junction.addAll(evidence.coplanarCells());
            for (var cross : evidence.crossingEdges()) {
                junction.add(cross.cellA());
                junction.add(cross.cellB());
            }
            if (evidence.kind() == RoofSurfaceIntersection.Kind.UNKNOWN) {
                completeness = Completeness.MISSING_HEIGHTS;
            }
        } else {
            // Missing heights: never claim VERTICAL_SEPARATION from attach ΔY alone (P0-02).
            vertical = Vertical.UNKNOWN;
            completeness = Completeness.MISSING_HEIGHTS;
            if (horizontal == Horizontal.PROJECTED_OVERLAP
                    || horizontal == Horizontal.CONTAINMENT
                    || horizontal == Horizontal.COINCIDENT) {
                junction.addAll(overlapCore.isEmpty() ? overlapEave : overlapCore);
            } else if (horizontal == Horizontal.EDGE_TOUCH) {
                junction.addAll(edgeA);
            }
        }

        return new Query(
                horizontal,
                coreH,
                eaveH,
                vertical,
                containment,
                overlapCore,
                overlapEave,
                edgeA,
                cornerA,
                edgeB,
                cornerB,
                attachDelta,
                hMin,
                hMax,
                junction,
                eaveOnly,
                evidence,
                completeness
        );
    }

    /** Classify all pairs (i&lt;j) — order-independent facts. Stops with budget flag. */
    public static List<Query> classifyAll(List<RoofSurfaceQuery.Surface> surfaces) {
        List<Query> out = new ArrayList<>();
        if (surfaces == null) return out;
        int pairs = 0;
        for (int i = 0; i < surfaces.size(); i++) {
            for (int j = i + 1; j < surfaces.size(); j++) {
                if (++pairs > MAX_PAIR_QUERIES) {
                    stats().budgetExceeded++;
                    out.add(incomplete(Completeness.BUDGET_EXCEEDED, 0));
                    return out;
                }
                out.add(classify(surfaces.get(i), surfaces.get(j)));
            }
        }
        return out;
    }

    private static Query disjoint(Completeness completeness) {
        return new Query(
                Horizontal.DISJOINT, Horizontal.DISJOINT, Horizontal.DISJOINT,
                Vertical.UNKNOWN, ContainmentDirection.NONE,
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                0, 0, 0, Set.of(), false,
                new RoofSurfaceIntersection.Evidence(
                        Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), 0, 0,
                        RoofSurfaceIntersection.Kind.UNKNOWN),
                completeness);
    }

    private static Query incomplete(Completeness completeness, int attachDelta) {
        return new Query(
                Horizontal.UNKNOWN, Horizontal.UNKNOWN, Horizontal.UNKNOWN,
                Vertical.UNKNOWN, ContainmentDirection.NONE,
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                attachDelta, 0, 0, Set.of(), false,
                new RoofSurfaceIntersection.Evidence(
                        Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), 0, 0,
                        RoofSurfaceIntersection.Kind.UNKNOWN),
                completeness);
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
