package com.formacraft.common.generation.component.util;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Candidate geometry for later valley / ridge solvers (Phase 02.4.2.1 Task F).
 * <p>
 * Does <strong>not</strong> carve valleys, delete surfaces, or take max/min height
 * as a general intersection algorithm. Classification: GEOMETRY preparation only.
 */
public final class RoofJunctionCandidates {
    private RoofJunctionCandidates() {}

    /**
     * @param overlapCore           precise horizontal core overlap
     * @param overlapEave           eave overlap (may include eaves-only)
     * @param contactBoundary       edge/corner contact cells from A
     * @param openingMustKeep       sky openings that must remain clear
     * @param hostMustNotInvade     host core footprint that junction work must not fill
     * @param valleyBandCandidates  cells where slopes may meet (from relation)
     * @param attachmentDeltaY      A.attach - B.attach
     * @param heightDeltaMin        min heightA-heightB on overlap (0 if unknown)
     * @param heightDeltaMax        max heightA-heightB on overlap
     */
    public record Region(
            String roofIdA,
            String roofIdB,
            Set<Long> overlapCore,
            Set<Long> overlapEave,
            Set<Long> contactBoundary,
            Set<Long> openingMustKeep,
            Set<Long> hostMustNotInvade,
            Set<Long> valleyBandCandidates,
            int attachmentDeltaY,
            int heightDeltaMin,
            int heightDeltaMax,
            RoofSpatialRelation.Horizontal horizontal,
            RoofSpatialRelation.Vertical vertical
    ) {
        public Region {
            roofIdA = roofIdA == null ? "" : roofIdA.trim();
            roofIdB = roofIdB == null ? "" : roofIdB.trim();
            overlapCore = overlapCore == null ? Set.of() : Set.copyOf(overlapCore);
            overlapEave = overlapEave == null ? Set.of() : Set.copyOf(overlapEave);
            contactBoundary = contactBoundary == null ? Set.of() : Set.copyOf(contactBoundary);
            openingMustKeep = openingMustKeep == null ? Set.of() : Set.copyOf(openingMustKeep);
            hostMustNotInvade = hostMustNotInvade == null ? Set.of() : Set.copyOf(hostMustNotInvade);
            valleyBandCandidates = valleyBandCandidates == null ? Set.of() : Set.copyOf(valleyBandCandidates);
            horizontal = horizontal == null ? RoofSpatialRelation.Horizontal.DISJOINT : horizontal;
            vertical = vertical == null ? RoofSpatialRelation.Vertical.UNKNOWN : vertical;
        }

        public boolean isEmpty() {
            return overlapCore.isEmpty() && overlapEave.isEmpty() && contactBoundary.isEmpty();
        }
    }

    public static Region from(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            RoofSpatialRelation.Query relation
    ) {
        if (a == null || b == null || relation == null) {
            return new Region("", "", Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                    0, 0, 0,
                    RoofSpatialRelation.Horizontal.DISJOINT,
                    RoofSpatialRelation.Vertical.UNKNOWN);
        }
        LinkedHashSet<Long> contact = new LinkedHashSet<>();
        contact.addAll(relation.contactEdge());
        contact.addAll(relation.contactCorner());

        LinkedHashSet<Long> openings = new LinkedHashSet<>();
        openings.addAll(a.openingProjection());
        openings.addAll(b.openingProjection());

        // Host cores that junction carving must not invade (use core footprints as proxy).
        LinkedHashSet<Long> hostKeep = new LinkedHashSet<>();
        hostKeep.addAll(a.footprintMask());
        hostKeep.addAll(b.footprintMask());
        hostKeep.removeAll(relation.overlapCore());

        return new Region(
                a.roofId(),
                b.roofId(),
                relation.overlapCore(),
                relation.overlapEave(),
                contact,
                openings,
                hostKeep,
                relation.junctionCandidates(),
                relation.attachmentDeltaY(),
                relation.heightDeltaMin(),
                relation.heightDeltaMax(),
                relation.horizontal(),
                relation.vertical()
        );
    }
}
