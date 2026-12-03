package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.PatchSemanticIndex;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * End-of-compile spatial hard checks (Phase 02.4.1 Task A2/A3).
 * Reuses {@link ProtectedVoidIndex.Space#evaluate} with final writer identity —
 * no writer-free parallel permission dialect.
 */
final class FinalSpatialValidator {
    private FinalSpatialValidator() {}

    static Optional<CapabilityGap> validate(
            List<BlockPatch> patches,
            ProtectedVoidIndex.Snapshot voidSnapshot
    ) {
        return validate(patches, voidSnapshot, Map.of(), Set.of(), Set.of());
    }

    static Optional<CapabilityGap> validate(
            List<BlockPatch> patches,
            ProtectedVoidIndex.Snapshot voidSnapshot,
            Map<Long, ProtectedVoidIndex.SemanticRole> semanticSnapshot
    ) {
        // Compat: role-only map → Ownership without writer (evaluate may deny host-bound RESERVE).
        Map<Long, PatchSemanticIndex.Ownership> ownership = new HashMap<>();
        if (semanticSnapshot != null) {
            for (var e : semanticSnapshot.entrySet()) {
                ownership.put(e.getKey(), new PatchSemanticIndex.Ownership(
                        "legacy_semantic", "", e.getValue(), ProtectedVoidIndex.WriteOp.PLACE));
            }
        }
        return validate(patches, voidSnapshot, ownership, Set.of(), Set.of());
    }

    static Optional<CapabilityGap> validate(
            List<BlockPatch> patches,
            ProtectedVoidIndex.Snapshot voidSnapshot,
            Map<Long, PatchSemanticIndex.Ownership> ownershipSnapshot,
            Set<Long> requestedClearCells,
            Set<Long> authorizedClearCells
    ) {
        if (patches == null || patches.isEmpty()) {
            return Optional.empty();
        }
        Map<Long, PatchSemanticIndex.Ownership> ownership =
                ownershipSnapshot == null ? Map.of() : ownershipSnapshot;
        Set<Long> requested = requestedClearCells == null ? Set.of() : requestedClearCells;
        Set<Long> authorized = authorizedClearCells == null ? Set.of() : authorizedClearCells;

        // Hard CLEAR vs PROTECT conflict: requested but not authorized.
        for (long key : requested) {
            if (!authorized.contains(key)) {
                int x = MassBooleanComposition.unpack3X(key);
                int y = MassBooleanComposition.unpack3Y(key);
                int z = MassBooleanComposition.unpack3Z(key);
                return Optional.of(new CapabilityGap(
                        "E_PROTECTED_CLEAR_CONFLICT",
                        "CLEAR_AND_PROTECT requested at (" + x + "," + y + "," + z
                                + ") but overlapping protect policy denies CLEAR writer",
                        "plan_meta.protected_spaces",
                        List.of(
                                "Resolve CLEAR vs PROTECT overlap in protected_spaces",
                                "Or adjust overlapping space policies / allow lists"
                        )
                ));
            }
        }

        Map<Vec3i, String> occupied = indexOccupied(patches);
        Set<Long> emittedClears = emittedRemoveKeys(patches);

        if (voidSnapshot != null && !voidSnapshot.isEmpty()) {
            for (long key : voidSnapshot.cellIndex()) {
                int x = MassBooleanComposition.unpack3X(key);
                int y = MassBooleanComposition.unpack3Y(key);
                int z = MassBooleanComposition.unpack3Z(key);
                String block = occupied.get(new Vec3i(x, y, z));
                if (block != null && !isAir(block)) {
                    PatchSemanticIndex.Ownership own = ownership.get(key);
                    String writerId = own == null ? "unknown_final" : own.writerId();
                    String hostId = own == null ? null : (own.hostId().isEmpty() ? null : own.hostId());
                    ProtectedVoidIndex.SemanticRole role = own == null
                            ? ProtectedVoidIndex.SemanticRole.GENERIC : own.role();
                    if (deniesWithEvaluate(voidSnapshot, key, writerId, hostId, role,
                            ProtectedVoidIndex.WriteOp.PLACE)) {
                        return Optional.of(new CapabilityGap(
                                "E_PROTECTED_VOID_FILLED",
                                "protected void filled at plan (" + x + "," + y + "," + z
                                        + ") with " + block + " writer=" + writerId + " role=" + role,
                                "plan_meta.protected_spaces|components[].params.protected_spaces",
                                List.of(
                                        "Remove unauthorized fill from protected voids",
                                        "Or adjust allow_roles / allow_component_ids / policy"
                                )
                        ));
                    }
                }
            }
            // Authorized CLEAR cells must be empty and must have emitted REMOVE (A3).
            for (long key : authorized) {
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
                if (!emittedClears.contains(key)) {
                    return Optional.of(new CapabilityGap(
                            "E_PROTECTED_CLEAR_NOT_EMITTED",
                            "authorized CLEAR cell (" + x + "," + y + "," + z
                                    + ") has no REMOVE in patch stream",
                            "plan_meta.protected_spaces",
                            List.of("emitProtectedClearRemoves must emit REMOVE for authorized clears")
                    ));
                }
            }
            // OPEN_TO_SKY extends upward, using the same per-space policy and
            // actual final semantic owner as finite protection. No writer-type gate.
            Map<Long, Map<String, Integer>> skyColumns = new HashMap<>();
            for (var space : voidSnapshot.spaces().values()) {
                if (!com.formacraft.common.generation.component.util.RoofHostBinding.requiresOpenSky(
                        com.formacraft.common.generation.component.util.RoofHostBinding.skyPolicy(null, space))) continue;
                Set<Long> cells = space.planCells().isEmpty()
                        ? voidSnapshot.cellIndex().stream().filter(k -> voidSnapshot.cellToSpaceIds()
                                .getOrDefault(k,List.of()).contains(space.id())).collect(java.util.stream.Collectors.toSet())
                        : space.planCells();
                for (long cell : cells) skyColumns.computeIfAbsent(MassBooleanComposition.pack2(
                        MassBooleanComposition.unpack3X(cell),MassBooleanComposition.unpack3Z(cell)),k -> new HashMap<>())
                        .merge(space.id(),MassBooleanComposition.unpack3Y(cell),Math::min);
            }
            for (var cell : occupied.entrySet()) {
                var p = cell.getKey();
                if (isAir(cell.getValue())) continue;
                if (!MassBooleanComposition.inPackRange3(p.x(),p.y(),p.z()))
                    return Optional.of(new CapabilityGap("E_SPATIAL_COORDINATE_RANGE","final occupied coordinate outside protection range",
                            "components[]",List.of("Keep final geometry within supported coordinates")));
                var column = skyColumns.get(MassBooleanComposition.pack2(p.x(),p.z()));
                if (column == null) continue;
                var own = ownership.get(MassBooleanComposition.pack3(p.x(),p.y(),p.z()));
                for (var start : column.entrySet()) {
                    if (p.y() < start.getValue()) continue;
                    var space = voidSnapshot.spaces().get(start.getKey());
                    if (!space.evaluate(own == null ? "unknown_final" : own.writerId(),
                            own == null ? "" : own.hostId(),own == null ? ProtectedVoidIndex.SemanticRole.GENERIC : own.role(),
                            ProtectedVoidIndex.WriteOp.PLACE).denied()) continue;
                    return Optional.of(new CapabilityGap("E_OPEN_SKY_CONFLICT",
                            "final occupancy blocks OPEN_TO_SKY space="+space.id()+" at "+p+" writer="+(own == null ? "unknown_final" : own.writerId()),
                            "plan_meta.protected_spaces|components[].params.protected_spaces",
                            List.of("Keep the upward channel clear or explicitly authorize the spatial use")));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean deniesWithEvaluate(
            ProtectedVoidIndex.Snapshot snapshot,
            long planKey,
            String writerId,
            String hostId,
            ProtectedVoidIndex.SemanticRole role,
            ProtectedVoidIndex.WriteOp op
    ) {
        List<String> ids = snapshot.cellToSpaceIds().get(planKey);
        if (ids != null && !ids.isEmpty()) {
            for (String sid : ids) {
                ProtectedVoidIndex.Space s = snapshot.spaces().get(sid);
                if (s == null) continue;
                if (s.evaluate(writerId, hostId, role, op).denied()) return true;
            }
            return false;
        }
        for (ProtectedVoidIndex.Space s : snapshot.spaces().values()) {
            if (!s.planCells().contains(planKey)) continue;
            if (s.evaluate(writerId, hostId, role, op).denied()) return true;
        }
        return false;
    }

    private static Set<Long> emittedRemoveKeys(List<BlockPatch> patches) {
        Set<Long> out = new HashSet<>();
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.REMOVE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            out.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
        }
        return out;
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
