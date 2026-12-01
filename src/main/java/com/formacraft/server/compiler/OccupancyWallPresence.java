package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.PatchSemanticIndex;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import net.minecraft.util.math.BlockPos;

/**
 * Server adapter: plan-space wall presence from occupancy + semantic ownership (02.4.2.3-D1).
 * Common geometry receives only this interface — never PatchOccupancyIndex directly.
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
    public CellKind kindAt(int planX, int planY, int planZ) {
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return CellKind.UNKNOWN;
        if (ProtectedVoidIndex.isProtected(planX, planY, planZ)) return CellKind.OPENING;

        long key = MassBooleanComposition.pack3(planX, planY, planZ);
        var ownership = PatchSemanticIndex.getOwnership(key);
        if (ownership != null) {
            var role = ownership.role();
            if (role == ProtectedVoidIndex.SemanticRole.WALL
                    || role == ProtectedVoidIndex.SemanticRole.COLUMN) {
                return CellKind.SOLID_WALL;
            }
            if (role == ProtectedVoidIndex.SemanticRole.FLOOR
                    || role == ProtectedVoidIndex.SemanticRole.FOUNDATION) {
                return CellKind.FLOOR_OR_CEILING;
            }
            if (role == ProtectedVoidIndex.SemanticRole.GENERIC
                    || role == ProtectedVoidIndex.SemanticRole.LANDSCAPE) {
                // Treat solid PLACE with mass writer as wall candidate when role generic.
                return CellKind.SOLID_WALL;
            }
        }

        var rec = occupancy.placeAt(new BlockPos(planX, planY, planZ));
        if (rec == null || rec.owner() == null) {
            return CellKind.ABSENT;
        }
        String type = rec.writerType() == null ? "" : rec.writerType().toUpperCase();
        if (type.contains("ROOF")) return CellKind.EXTERIOR;
        if (type.contains("FLOOR") || type.contains("SLAB")) return CellKind.FLOOR_OR_CEILING;
        if (type.contains("MASS") || type.contains("TOWER") || type.contains("WALL")
                || type.contains("BODY")) {
            return CellKind.SOLID_WALL;
        }
        // Any remaining solid PLACE in host occupancy counts as solid wall for abutment.
        return CellKind.SOLID_WALL;
    }
}
