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
 * First-batch lower-roof → high-wall execution (Phase 02.4.2.3-D4/D5).
 * <p>
 * Only mutates the low roof writer's own candidate patches: trim penetrating cells,
 * place exterior seal adjacent to confirmed wall. Never modifies high wall / openings.
 * Kind alone does not grant writes — requires {@link RoofWallContact.Evidence#allowsRoofSideExecution()}.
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
        Set<Long> sealTargets = new LinkedHashSet<>();
        for (RoofWallContact.Fragment f : evidence.fragments()) {
            // Exterior seal: roof-side adjacent cells that are empty in input — fill if needed.
            for (long roofAdj : f.roofAdjacentCells3d()) {
                sealTargets.add(roofAdj);
            }
        }

        Map<BlockPos, BlockPatch> kept = new LinkedHashMap<>();
        int trimmed = 0;
        String sealBlock = null;
        for (BlockPatch p : lowRoofPatches == null ? List.<BlockPatch>of() : lowRoofPatches) {
            if (p == null) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            // Trim cells that invade wall / interior keep-out / marked penetrating.
            if (penetrate.contains(key) || interior.contains(key) || wallCells.contains(key)) {
                trimmed++;
                continue;
            }
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            kept.put(pos, p);
            if (BlockPatch.PLACE.equals(p.action()) && sealBlock == null && p.targetBlock() != null) {
                sealBlock = p.targetBlock();
            }
            if (kept.size() > MAX_EXEC_CELLS) {
                return Result.unsupported(roofWriterId, "exec_cell_budget");
            }
        }

        int sealed = 0;
        if (sealBlock != null) {
            for (long adj : sealTargets) {
                // Never re-place trimmed invasion / wall / keep-out cells (D.1 P0-01 / Task5).
                if (penetrate.contains(adj) || interior.contains(adj) || wallCells.contains(adj)) {
                    continue;
                }
                int x = MassBooleanComposition.unpack3X(adj);
                int y = MassBooleanComposition.unpack3Y(adj);
                int z = MassBooleanComposition.unpack3Z(adj);
                BlockPos pos = new BlockPos(x, y, z);
                if (kept.containsKey(pos)) continue;
                // Only seal in exterior air next to wall — never inside wall cells.
                long wallProbe = -1;
                for (RoofWallContact.Fragment f : evidence.fragments()) {
                    int wx = x - f.outwardNormalDx();
                    int wz = z - f.outwardNormalDz();
                    long wk = MassBooleanComposition.pack3(wx, y, wz);
                    if (f.wallContactCells3d().contains(wk) || wallCells.contains(wk)) {
                        wallProbe = wk;
                        break;
                    }
                }
                if (wallProbe < 0) continue;
                kept.put(pos, new BlockPatch(BlockPatch.PLACE, x, y, z, sealBlock));
                sealed++;
                if (kept.size() > MAX_EXEC_CELLS) {
                    return Result.unsupported(roofWriterId, "exec_cell_budget_seal");
                }
            }
        }

        if (trimmed == 0 && sealed == 0) {
            // Already flush — still EXECUTED with unchanged patches (valid no-op construction).
            return new Result(Outcome.EXECUTED, roofWriterId, evidence.wallOwnerId(),
                    new ArrayList<>(kept.values()), 0, 0, "already_flush");
        }
        return new Result(Outcome.EXECUTED, roofWriterId, evidence.wallOwnerId(),
                new ArrayList<>(kept.values()), trimmed, sealed, "roof_side_trim_seal");
    }
}
