package com.formacraft.common.generation.component.util;

/**
 * Read-only plan-space wall presence for dual-validation of wall contact (02.4.2.3-D1).
 * <p>
 * Implemented by server adapters over {@code PatchOccupancyIndex} /
 * {@link PatchSemanticIndex}. Common geometry must not invent solid walls from
 * domain shell alone when this query is inactive.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
@FunctionalInterface
public interface WallPresenceQuery {

    enum CellKind {
        /** Confirmed solid vertical wall PLACE owned as WALL (or solid mass shell). */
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
