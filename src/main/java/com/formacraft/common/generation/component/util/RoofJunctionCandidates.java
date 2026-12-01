package com.formacraft.common.generation.component.util;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Candidate geometry for later valley / ridge solvers (Phase 02.4.2.1 / 02.4.2.2-A/B).
 * <p>
 * Does <strong>not</strong> carve valleys, delete surfaces, or take max/min height
 * as a general intersection algorithm. Classification: GEOMETRY preparation only.
 */
public final class RoofJunctionCandidates {
    private RoofJunctionCandidates() {}

    public enum PossibleJoin {
        NONE,
        VALLEY_CANDIDATE,
        RIDGE_CANDIDATE,
        SHARED_EAVE_CANDIDATE,
        WALL_ABUTMENT_CANDIDATE,
        UNKNOWN
    }

    /**
     * @param overlapCore            precise horizontal core overlap
     * @param overlapEave            eave overlap (may include eaves-only)
     * @param contactBoundaryA       edge/corner contact cells from A
     * @param contactBoundaryB       edge/corner contact cells from B
     * @param openingMustKeep        sky openings that must remain clear
     * @param hostMustNotInvade      host keep-out (3D domain projection when available)
     * @param valleyBandCandidates   cells where slopes may meet (from relation)
     * @param intersectionSegments   connected intersection/touch segments
     * @param coplanarRegions        coplanar surface columns
     * @param crossingCount          continuous sign-change crossings
     * @param attachmentDeltaY       A.attach - B.attach
     * @param heightDeltaMin         min heightA-heightB on overlap (0 if unknown)
     * @param heightDeltaMax         max heightA-heightB on overlap
     * @param possibleJoin           classification label only — not an execution order
     */
    public record Region(
            String roofIdA,
            String roofIdB,
            Set<Long> overlapCore,
            Set<Long> overlapEave,
            Set<Long> contactBoundaryA,
            Set<Long> contactBoundaryB,
            Set<Long> openingMustKeep,
            Set<Long> hostMustNotInvade,
            Set<Long> valleyBandCandidates,
            List<Set<Long>> intersectionSegments,
            Set<Long> coplanarRegions,
            int crossingCount,
            int attachmentDeltaY,
            int heightDeltaMin,
            int heightDeltaMax,
            RoofSpatialRelation.Horizontal horizontal,
            RoofSpatialRelation.Vertical vertical,
            PossibleJoin possibleJoin
    ) {
        public Region {
            roofIdA = roofIdA == null ? "" : roofIdA.trim();
            roofIdB = roofIdB == null ? "" : roofIdB.trim();
            overlapCore = overlapCore == null ? Set.of() : Set.copyOf(overlapCore);
            overlapEave = overlapEave == null ? Set.of() : Set.copyOf(overlapEave);
            contactBoundaryA = contactBoundaryA == null ? Set.of() : Set.copyOf(contactBoundaryA);
            contactBoundaryB = contactBoundaryB == null ? Set.of() : Set.copyOf(contactBoundaryB);
            openingMustKeep = openingMustKeep == null ? Set.of() : Set.copyOf(openingMustKeep);
            hostMustNotInvade = hostMustNotInvade == null ? Set.of() : Set.copyOf(hostMustNotInvade);
            valleyBandCandidates = valleyBandCandidates == null ? Set.of() : Set.copyOf(valleyBandCandidates);
            intersectionSegments = intersectionSegments == null ? List.of() : List.copyOf(intersectionSegments);
            coplanarRegions = coplanarRegions == null ? Set.of() : Set.copyOf(coplanarRegions);
            horizontal = horizontal == null ? RoofSpatialRelation.Horizontal.DISJOINT : horizontal;
            vertical = vertical == null ? RoofSpatialRelation.Vertical.UNKNOWN : vertical;
            possibleJoin = possibleJoin == null ? PossibleJoin.NONE : possibleJoin;
        }

        /** Legacy single contact boundary (A-side). */
        public Set<Long> contactBoundary() {
            return contactBoundaryA;
        }

        public boolean isEmpty() {
            return overlapCore.isEmpty() && overlapEave.isEmpty()
                    && contactBoundaryA.isEmpty() && contactBoundaryB.isEmpty();
        }
    }

    public static Region from(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            RoofSpatialRelation.Query relation
    ) {
        if (a == null || b == null || relation == null) {
            return empty();
        }
        LinkedHashSet<Long> contactA = new LinkedHashSet<>();
        contactA.addAll(relation.contactEdgeA());
        contactA.addAll(relation.contactCornerA());
        LinkedHashSet<Long> contactB = new LinkedHashSet<>();
        contactB.addAll(relation.contactEdgeB());
        contactB.addAll(relation.contactCornerB());

        LinkedHashSet<Long> openings = new LinkedHashSet<>();
        openings.addAll(a.openingProjection());
        openings.addAll(b.openingProjection());

        Set<Long> hostKeep = hostKeepOut(a, b, relation);

        RoofSurfaceIntersection.Evidence ev = relation.intersection();
        List<Set<Long>> segments = ev == null ? List.of() : ev.segments();
        Set<Long> coplanar = ev == null ? Set.of() : ev.coplanarCells();
        int crossings = ev == null || ev.crossingEdges() == null ? 0 : ev.crossingEdges().size();

        PossibleJoin join = classifyJoin(relation, ev);

        return new Region(
                a.roofId(),
                b.roofId(),
                relation.overlapCore(),
                relation.overlapEave(),
                contactA,
                contactB,
                openings,
                hostKeep,
                relation.junctionCandidates(),
                segments,
                coplanar,
                crossings,
                relation.attachmentDeltaY(),
                relation.heightDeltaMin(),
                relation.heightDeltaMax(),
                relation.horizontal(),
                relation.vertical(),
                join
        );
    }

    private static Region empty() {
        return new Region("", "", Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), List.of(), Set.of(), 0, 0, 0, 0,
                RoofSpatialRelation.Horizontal.DISJOINT,
                RoofSpatialRelation.Vertical.UNKNOWN,
                PossibleJoin.NONE);
    }

    /**
     * Prefer frozen host CSG domain XZ projection; fall back to core footprints
     * minus overlap only when domain is unavailable.
     */
    private static Set<Long> hostKeepOut(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            RoofSpatialRelation.Query relation
    ) {
        LinkedHashSet<Long> hostKeep = new LinkedHashSet<>();
        boolean fromDomain = false;
        fromDomain |= addHostDomainXz(hostKeep, a.hostId());
        fromDomain |= addHostDomainXz(hostKeep, b.hostId());
        if (fromDomain) {
            hostKeep.removeAll(relation.overlapCore());
            return hostKeep;
        }
        hostKeep.addAll(a.footprintMask());
        hostKeep.addAll(b.footprintMask());
        hostKeep.removeAll(relation.overlapCore());
        return hostKeep;
    }

    private static boolean addHostDomainXz(Set<Long> out, String hostId) {
        if (hostId == null || hostId.isBlank()) return false;
        BuildingGeometryContext.Entry entry = BuildingGeometryContext.get(hostId.trim());
        if (entry == null || entry.domain() == null || !entry.hasUsableDomain()) return false;
        var origin = entry.originMinCorner();
        int ox = origin == null ? 0 : origin.x();
        int oz = origin == null ? 0 : origin.z();
        // Domain voxels are host-local; project XZ via originMinCorner (slot-local host min).
        for (var v : entry.domain().voxels()) {
            if (v == null) continue;
            int px = v.x() + ox;
            int pz = v.z() + oz;
            if (MassBooleanComposition.inPackRange2(px, pz)) {
                out.add(MassBooleanComposition.pack2(px, pz));
            }
        }
        return true;
    }

    private static PossibleJoin classifyJoin(
            RoofSpatialRelation.Query relation,
            RoofSurfaceIntersection.Evidence ev
    ) {
        if (relation.completeness() == RoofSpatialRelation.Completeness.BUDGET_EXCEEDED) {
            return PossibleJoin.UNKNOWN;
        }
        // P0-04: prefer slope-derived JoinClass over intersect⇒valley / coincident⇒ridge.
        if (ev != null && ev.joinClass() != null) {
            PossibleJoin fromSlope = switch (ev.joinClass()) {
                case VALLEY -> PossibleJoin.VALLEY_CANDIDATE;
                case RIDGE -> PossibleJoin.RIDGE_CANDIDATE;
                case HIP -> PossibleJoin.SHARED_EAVE_CANDIDATE;
                case COPLANAR_SEAM -> PossibleJoin.RIDGE_CANDIDATE;
                case TOUCH_ONLY -> PossibleJoin.NONE;
                case INVALID_OR_UNKNOWN -> null;
            };
            if (fromSlope != null) return fromSlope;
        }
        if (relation.eaveOnlyOverlap()
                || relation.eaveHorizontal() == RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP) {
            if (relation.coreHorizontal() == RoofSpatialRelation.Horizontal.EDGE_TOUCH) {
                return PossibleJoin.SHARED_EAVE_CANDIDATE;
            }
            if (relation.coreHorizontal() == RoofSpatialRelation.Horizontal.DISJOINT) {
                return PossibleJoin.SHARED_EAVE_CANDIDATE;
            }
        }
        // EDGE_TOUCH + VERTICAL_SEPARATION is only a projection hint — not proof of a wall.
        // Real abutment is classified by RoofHighLowRelation / RoofWallContact (02.4.2.3-B/C).
        if (relation.horizontal() == RoofSpatialRelation.Horizontal.EDGE_TOUCH
                && relation.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
            return PossibleJoin.UNKNOWN;
        }
        if (relation.junctionCandidates().isEmpty()) return PossibleJoin.NONE;
        return PossibleJoin.UNKNOWN;
    }
}
