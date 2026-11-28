package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * End-of-compile spatial hard checks (Phase 02.3.5 Task G).
 * Fail closed with CapabilityGap — never deliver a partially wrong building.
 * Occupancy checks are policy- and role-aware (RESERVE may keep STAIR/COLUMN).
 */
final class FinalSpatialValidator {
    private FinalSpatialValidator() {}

    static Optional<CapabilityGap> validate(
            List<BlockPatch> patches,
            ProtectedVoidIndex.Snapshot voidSnapshot
    ) {
        return validate(patches, voidSnapshot, Map.of());
    }

    static Optional<CapabilityGap> validate(
            List<BlockPatch> patches,
            ProtectedVoidIndex.Snapshot voidSnapshot,
            Map<Long, ProtectedVoidIndex.SemanticRole> semanticSnapshot
    ) {
        if (patches == null || patches.isEmpty()) {
            return Optional.empty();
        }
        Map<Long, ProtectedVoidIndex.SemanticRole> semantics =
                semanticSnapshot == null ? Map.of() : semanticSnapshot;
        Map<Vec3i, String> occupied = indexOccupied(patches);
        if (voidSnapshot != null && !voidSnapshot.isEmpty()) {
            for (long key : voidSnapshot.cellIndex()) {
                int x = MassBooleanComposition.unpack3X(key);
                int y = MassBooleanComposition.unpack3Y(key);
                int z = MassBooleanComposition.unpack3Z(key);
                String block = occupied.get(new Vec3i(x, y, z));
                if (block != null && !isAir(block)) {
                    ProtectedVoidIndex.SemanticRole role = semantics.getOrDefault(
                            key, ProtectedVoidIndex.SemanticRole.GENERIC);
                    if (unauthorizedOccupancy(voidSnapshot, key, role)) {
                        return Optional.of(new CapabilityGap(
                                "E_PROTECTED_VOID_FILLED",
                                "protected void filled at plan (" + x + "," + y + "," + z
                                        + ") with " + block + " role=" + role,
                                "plan_meta.protected_spaces|components[].params.protected_spaces",
                                List.of(
                                        "Remove unauthorized fill from protected voids",
                                        "Or adjust allow_roles / policy for bound writers"
                                )
                        ));
                    }
                }
            }
            // CLEAR cells must be empty after final occupancy (REMOVE wins).
            for (long key : voidSnapshot.clearCells()) {
                int x = MassBooleanComposition.unpack3X(key);
                int y = MassBooleanComposition.unpack3Y(key);
                int z = MassBooleanComposition.unpack3Z(key);
                String block = occupied.get(new Vec3i(x, y, z));
                if (block != null && !isAir(block)) {
                    return Optional.of(new CapabilityGap(
                            "E_PROTECTED_CLEAR_NOT_EMPTY",
                            "CLEAR_AND_PROTECT cell still occupied at (" + x + "," + y + "," + z
                                    + ") with " + block,
                            "plan_meta.protected_spaces",
                            List.of("Ensure CLEAR REMOVE precedes fill", "Check postprocess overwrite")
                    ));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Writer-identity-free occupancy gate: PROTECT forbids any solid; SKIP_SLABS forbids floors;
     * RESERVE forbids roles outside allow_roles.
     */
    private static boolean unauthorizedOccupancy(
            ProtectedVoidIndex.Snapshot snapshot,
            long planKey,
            ProtectedVoidIndex.SemanticRole role
    ) {
        ProtectedVoidIndex.SemanticRole semantic =
                role == null ? ProtectedVoidIndex.SemanticRole.GENERIC : role;
        List<String> ids = snapshot.cellToSpaceIds().get(planKey);
        if (ids != null && !ids.isEmpty()) {
            for (String sid : ids) {
                ProtectedVoidIndex.Space s = snapshot.spaces().get(sid);
                if (s == null) continue;
                if (spaceDeniesOccupancy(s, semantic)) return true;
            }
            return false;
        }
        for (ProtectedVoidIndex.Space s : snapshot.spaces().values()) {
            if (!s.planCells().contains(planKey)) continue;
            if (spaceDeniesOccupancy(s, semantic)) return true;
        }
        return false;
    }

    private static boolean spaceDeniesOccupancy(
            ProtectedVoidIndex.Space space,
            ProtectedVoidIndex.SemanticRole semantic
    ) {
        return switch (space.policy()) {
            case PROTECT, CLEAR_AND_PROTECT -> true;
            case SKIP_SLABS -> semantic == ProtectedVoidIndex.SemanticRole.FLOOR
                    || semantic == ProtectedVoidIndex.SemanticRole.COURTYARD_FLOOR;
            case RESERVE -> !roleAllowedForReserve(space, semantic);
        };
    }

    private static boolean roleAllowedForReserve(
            ProtectedVoidIndex.Space space,
            ProtectedVoidIndex.SemanticRole semantic
    ) {
        Set<String> allow = space.allowRoles();
        if (allow == null || allow.isEmpty()) return false;
        if (allow.contains(semantic.name())) return true;
        if (semantic == ProtectedVoidIndex.SemanticRole.STAIR
                && (allow.contains("STAIR") || allow.contains("STAIR_SYSTEM"))) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.COLUMN && allow.contains("COLUMN")) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.RAILING
                && (allow.contains("RAIL") || allow.contains("RAILING"))) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.FOUNDATION && allow.contains("FOUNDATION")) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.LANDSCAPE && allow.contains("LANDSCAPE")) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.COURTYARD_FLOOR
                && (allow.contains("COURTYARD_FLOOR") || allow.contains("PATH"))) {
            return true;
        }
        // PILOTIS role alias used in fixtures / allow_roles.
        if (semantic == ProtectedVoidIndex.SemanticRole.FOUNDATION && allow.contains("PILOTIS")) {
            return true;
        }
        if (semantic == ProtectedVoidIndex.SemanticRole.COLUMN && allow.contains("PILOTIS")) {
            return true;
        }
        return false;
    }

    private static Map<Vec3i, String> indexOccupied(List<BlockPatch> patches) {
        Map<Vec3i, String> out = new HashMap<>();
        for (BlockPatch p : patches) {
            if (p == null) continue;
            Vec3i k = new Vec3i(p.dx(), p.dy(), p.dz());
            if (BlockPatch.REMOVE.equals(p.action())) {
                out.remove(k);
            } else if (BlockPatch.PLACE.equals(p.action())) {
                out.put(k, p.targetBlock() == null ? "" : p.targetBlock());
            }
        }
        return out;
    }

    private static boolean isAir(String block) {
        if (block == null || block.isBlank()) return true;
        String s = block.toLowerCase(Locale.ROOT);
        return s.equals("minecraft:air") || s.equals("air")
                || s.equals("minecraft:cave_air") || s.equals("minecraft:void_air")
                || s.endsWith(":air");
    }
}
