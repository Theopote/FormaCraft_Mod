package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.PatchSemanticIndex;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import net.minecraft.util.math.BlockPos;

/**
 * Server adapter: plan-space wall presence from occupancy + semantic ownership (02.4.2.3-D.1).
 * <p>
 * Order: protected opening → real PLACE → host/writer → semantic role → cell kind.
 * Stale semantic WALL without PLACE never proves a wall (ABSENT).
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class OccupancyWallPresence implements WallPresenceQuery {
    private final PatchOccupancyIndex occupancy;
    private final boolean authoritative;

    private OccupancyWallPresence(PatchOccupancyIndex occupancy, boolean authoritative) {
        this.occupancy = occupancy;
        this.authoritative = authoritative;
    }

    public static WallPresenceQuery from(PatchOccupancyIndex occupancy) {
        if (occupancy == null) return WallPresenceQuery.inactive();
        return new OccupancyWallPresence(occupancy, true);
    }

    @Override
    public boolean isAuthoritative() {
        return authoritative;
    }

    @Override
    public String ownerIdAt(int planX, int planY, int planZ) {
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return "";
        // PLACE is authoritative for existence; stale semantic alone does not invent owners.
        var rec = occupancy.placeAt(new BlockPos(planX, planY, planZ));
        if (rec == null || rec.owner() == null) return "";
        if (rec.owner().params() != null) {
            Object host = rec.owner().params().get("host_id");
            if (host == null) host = rec.owner().params().get("hostId");
            if (host != null && !String.valueOf(host).isBlank()) {
                return String.valueOf(host).trim();
            }
            Object id = rec.owner().params().get("component_id");
            if (id == null) id = rec.owner().params().get("componentId");
            if (id != null && !String.valueOf(id).isBlank()) {
                return String.valueOf(id).trim();
            }
        }
        long key = MassBooleanComposition.pack3(planX, planY, planZ);
        var ownership = PatchSemanticIndex.getOwnership(key);
        if (ownership != null) {
            if (ownership.hostId() != null && !ownership.hostId().isBlank()) {
                return ownership.hostId().trim();
            }
            if (ownership.writerId() != null && !ownership.writerId().isBlank()) {
                return ownership.writerId().trim();
            }
        }
        return "";
    }

    @Override
    public CellKind kindAt(int planX, int planY, int planZ) {
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return CellKind.UNKNOWN;
        // 1) Protected openings beat solid wall claims.
        if (ProtectedVoidIndex.isProtected(planX, planY, planZ)) return CellKind.OPENING;

        // 2) Real PLACE required — stale semantic WALL without PLACE → ABSENT.
        var rec = occupancy.placeAt(new BlockPos(planX, planY, planZ));
        if (rec == null || rec.owner() == null) {
            return CellKind.ABSENT;
        }

        long key = MassBooleanComposition.pack3(planX, planY, planZ);
        var ownership = PatchSemanticIndex.getOwnership(key);
        if (ownership != null) {
            var role = ownership.role();
            if (role == ProtectedVoidIndex.SemanticRole.WALL
                    || role == ProtectedVoidIndex.SemanticRole.COLUMN) {
                return CellKind.SOLID_WALL;
            }
            if (role == ProtectedVoidIndex.SemanticRole.FLOOR
                    || role == ProtectedVoidIndex.SemanticRole.FOUNDATION
                    || role == ProtectedVoidIndex.SemanticRole.COURTYARD_FLOOR) {
                return CellKind.FLOOR_OR_CEILING;
            }
            if (role == ProtectedVoidIndex.SemanticRole.STAIR
                    || role == ProtectedVoidIndex.SemanticRole.RAILING) {
                return CellKind.EXTERIOR;
            }
            // GENERIC / LANDSCAPE: fall through to writer-type checks.
        }

        String type = rec.writerType() == null ? "" : rec.writerType().toUpperCase();
        if (type.contains("ROOF")) return CellKind.EXTERIOR;
        if (type.contains("FLOOR") || type.contains("SLAB") || type.contains("FOUNDATION")) {
            return CellKind.FLOOR_OR_CEILING;
        }
        if (type.contains("DOOR") || type.contains("WINDOW") || type.contains("OPENING")) {
            return CellKind.OPENING;
        }
        if (type.contains("MASS") || type.contains("TOWER") || type.contains("WALL")
                || type.contains("BODY")) {
            return CellKind.SOLID_WALL;
        }
        // Unknown writer type with PLACE — not a confirmed vertical wall.
        return CellKind.UNKNOWN;
    }
}
