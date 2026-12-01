package com.formacraft.common.generation.component.util;

/**
 * Read-only plan-space wall presence for dual-validation of wall contact (02.4.2.3-D1 / D.1).
 * <p>
 * Implemented by server adapters over occupancy / {@link PatchSemanticIndex}.
 * Common geometry must not invent solid walls from domain shell alone when inactive.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public interface WallPresenceQuery {

    enum CellKind {
        /** Confirmed solid vertical wall PLACE with wall/column/mass-shell semantics. */
        SOLID_WALL,
        OPENING,
        INTERIOR,
        EXTERIOR,
        FLOOR_OR_CEILING,
        /** Occupancy active but cell empty / non-wall. */
        ABSENT,
        UNKNOWN
    }

    CellKind kindAt(int planX, int planY, int planZ);

    /** When false, WALL_SHELL candidates must not become ACTUAL_WALL. */
    default boolean isAuthoritative() {
        return true;
    }

    /**
     * Plan-space owner / writer host id for the cell, or empty when unknown.
     * D.1 Task3: ACTUAL_WALL must belong to the analyzed high host when known.
     */
    default String ownerIdAt(int planX, int planY, int planZ) {
        return "";
    }

    /** True when the cell is owned by {@code hostId} (case-insensitive), or owner unknown. */
    default boolean belongsToHost(int planX, int planY, int planZ, String hostId) {
        if (hostId == null || hostId.isBlank()) return true;
        String owner = ownerIdAt(planX, planY, planZ);
        if (owner == null || owner.isBlank()) return false;
        return owner.equalsIgnoreCase(hostId.trim());
    }

    static WallPresenceQuery inactive() {
        return new WallPresenceQuery() {
            @Override
            public CellKind kindAt(int planX, int planY, int planZ) {
                return CellKind.UNKNOWN;
            }

            @Override
            public boolean isAuthoritative() {
                return false;
            }
        };
    }
}
