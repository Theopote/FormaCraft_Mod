package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * First-batch lower-roof → high-wall execution (Phase 02.4.2.3-D / D.1).
 * <p>
 * Only mutates the low roof writer's own candidate patches: trim penetrating cells,
 * place exterior seal in <em>missing</em> wall-adjacent exterior cells. Never modifies
 * high wall / openings. Kind alone does not grant writes — requires
 * {@link RoofWallContact.Evidence#allowsRoofSideExecution()}.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class LowerRoofToWallExecutor {
    private LowerRoofToWallExecutor() {}

    public static final int MAX_EXEC_CELLS = 20_000;

    /** Compile-scoped production outcomes (D.1 Task6/7) — not helper-only EXECUTED. */
    private static final ThreadLocal<List<Result>> PRODUCTION_OUTCOMES =
            ThreadLocal.withInitial(ArrayList::new);

    public static void clearProductionOutcomes() {
        PRODUCTION_OUTCOMES.get().clear();
    }

    public static void recordProduction(Result result) {
        if (result != null) PRODUCTION_OUTCOMES.get().add(result);
    }

    public static List<Result> lastProductionOutcomes() {
        return List.copyOf(PRODUCTION_OUTCOMES.get());
    }

    public enum Outcome {
        EXECUTED,
        INDEPENDENT,
        UNSUPPORTED,
        REJECTED
    }

    public record Result(
            Outcome outcome,
            String roofId,
            String wallOwnerId,
            List<BlockPatch> patches,
            int trimmed,
            int sealed,
            String detail
    ) {
        public Result {
            outcome = outcome == null ? Outcome.REJECTED : outcome;
            roofId = roofId == null ? "" : roofId.trim();
            wallOwnerId = wallOwnerId == null ? "" : wallOwnerId.trim();
            patches = patches == null ? List.of() : List.copyOf(patches);
            detail = detail == null ? "" : detail;
        }

        public static Result unsupported(String roofId, String detail) {
            return new Result(Outcome.UNSUPPORTED, roofId, "", List.of(), 0, 0, detail);
        }

        public static Result independent(String roofId, String detail) {
            return new Result(Outcome.INDEPENDENT, roofId, "", List.of(), 0, 0, detail);
        }

        public static Result rejected(String roofId, String detail) {
            return new Result(Outcome.REJECTED, roofId, "", List.of(), 0, 0, detail);
        }
    }

    /**
     * Apply roof-side trim + exterior seal to low-roof patches using confirmed wall evidence.
     *
     * @param lowRoofPatches owned PLACE/REMOVE candidates for the low roof writer only
     * @param evidence       dual-validated wall contact
     * @param relation       high/low relation (must suggest wall abutment; never auto-grant)
     */
    public static Result execute(
            String roofWriterId,
            List<BlockPatch> lowRoofPatches,
            RoofWallContact.Evidence evidence,
            RoofHighLowRelation.Result relation
    ) {
        if (roofWriterId == null || roofWriterId.isBlank()) {
            return Result.rejected("", "missing_roof_writer");
        }
        if (relation == null || !relation.suggestsLowerRoofToWall()) {
            if (relation != null && relation.kind() == RoofHighLowRelation.Kind.INDEPENDENT) {
                return Result.independent(roofWriterId, "no_wall_abutment");
            }
            if (relation != null && relation.kind() == RoofHighLowRelation.Kind.UNSUPPORTED) {
                return Result.unsupported(roofWriterId, "relation_unsupported");
            }
            return Result.independent(roofWriterId,
                    relation == null ? "null_relation" : "kind=" + relation.kind());
        }
        if (evidence == null || !evidence.allowsRoofSideExecution()) {
            return Result.unsupported(roofWriterId, "evidence_not_executable class="
                    + (evidence == null ? "null" : evidence.contactClass()
                    + " completeness=" + evidence.completeness()));
        }
        if (evidence.hasOpeningConflict()) {
            return Result.unsupported(roofWriterId, "opening_conflict");
        }
        if (evidence.fragments().isEmpty()) {
            return Result.unsupported(roofWriterId, "no_fragments");
        }

        Set<Long> penetrate = evidence.penetratingRoofCells();
        Set<Long> interior = evidence.interiorKeepOut();
        Set<Long> wallCells = evidence.contactCells3d();
        Set<Long> openings = evidence.protectedOpenings();

        Map<BlockPos, BlockPatch> kept = new LinkedHashMap<>();
        // Local material index for seal BlockState (facing/half/slab) — not first global PLACE.
        Map<Long, String> materialByXz = new LinkedHashMap<>();
        int trimmed = 0;
        for (BlockPatch p : lowRoofPatches == null ? List.<BlockPatch>of() : lowRoofPatches) {
            if (p == null) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            // Trim cells that invade wall / interior keep-out / marked penetrating.
            if (penetrate.contains(key) || interior.contains(key) || wallCells.contains(key)
                    || openings.contains(key)) {
                trimmed++;
                continue;
            }
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            kept.put(pos, p);
            if (BlockPatch.PLACE.equals(p.action()) && p.targetBlock() != null) {
                long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
                materialByXz.putIfAbsent(xz, p.targetBlock());
            }
            if (kept.size() > MAX_EXEC_CELLS) {
                return Result.unsupported(roofWriterId, "exec_cell_budget");
            }
        }

        // D.1 Task5: missing seam = wallContact + outwardNormal, absent from kept/input.
        // Do not treat already-present roofAdjacent as seal targets.
        Set<Long> missingSeam = new LinkedHashSet<>();
        for (RoofWallContact.Fragment f : evidence.fragments()) {
            int ndx = f.outwardNormalDx();
            int ndz = f.outwardNormalDz();
            if (ndx == 0 && ndz == 0) continue;
            for (long wallKey : f.wallContactCells3d()) {
                int wx = MassBooleanComposition.unpack3X(wallKey);
                int wy = MassBooleanComposition.unpack3Y(wallKey);
                int wz = MassBooleanComposition.unpack3Z(wallKey);
                int sx = wx + ndx;
                int sz = wz + ndz;
                if (!MassBooleanComposition.inPackRange3(sx, wy, sz)) continue;
                long seam = MassBooleanComposition.pack3(sx, wy, sz);
                if (penetrate.contains(seam) || interior.contains(seam)
                        || wallCells.contains(seam) || openings.contains(seam)) {
                    continue;
                }
                BlockPos seamPos = new BlockPos(sx, wy, sz);
                if (kept.containsKey(seamPos)) continue; // already present — not missing
                missingSeam.add(seam);
            }
        }

        int sealed = 0;
        String fallbackMat = materialByXz.isEmpty() ? null : materialByXz.values().iterator().next();
        for (long seam : missingSeam) {
            int x = MassBooleanComposition.unpack3X(seam);
            int y = MassBooleanComposition.unpack3Y(seam);
            int z = MassBooleanComposition.unpack3Z(seam);
            BlockPos pos = new BlockPos(x, y, z);
            if (kept.containsKey(pos)) continue;
            String mat = nearestMaterial(materialByXz, x, z, fallbackMat);
            if (mat == null) continue;
            kept.put(pos, new BlockPatch(BlockPatch.PLACE, x, y, z, mat));
            sealed++;
            if (kept.size() > MAX_EXEC_CELLS) {
                return Result.unsupported(roofWriterId, "exec_cell_budget_seal");
            }
        }

        if (trimmed == 0 && sealed == 0) {
            return new Result(Outcome.EXECUTED, roofWriterId, evidence.wallOwnerId(),
                    new ArrayList<>(kept.values()), 0, 0, "already_flush");
        }
        return new Result(Outcome.EXECUTED, roofWriterId, evidence.wallOwnerId(),
                new ArrayList<>(kept.values()), trimmed, sealed,
                sealed > 0 ? "roof_side_trim_seal" : "roof_side_trim");
    }

    /** Prefer same-column then 4-neighbor material for local BlockState fidelity. */
    private static String nearestMaterial(Map<Long, String> byXz, int x, int z, String fallback) {
        if (byXz == null || byXz.isEmpty()) return fallback;
        long self = MassBooleanComposition.pack2(x, z);
        String m = byXz.get(self);
        if (m != null) return m;
        int[][] n4 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n4) {
            m = byXz.get(MassBooleanComposition.pack2(x + d[0], z + d[1]));
            if (m != null) return m;
        }
        return fallback;
    }
}
