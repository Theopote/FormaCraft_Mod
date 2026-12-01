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
 * place exterior seal in missing design-abutment cells. Never modifies high wall / openings.
 * Kind alone does not grant writes — requires
 * {@link RoofWallContact.Evidence#allowsRoofSideExecution()}.
 * <p>
 * {@link Outcome#EXECUTED} from {@link #execute} means a <em>proposed</em> candidate only.
 * Production must record EXECUTED only after occupancy accept + formal commit.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class LowerRoofToWallExecutor {
    private LowerRoofToWallExecutor() {}

    public static final int MAX_EXEC_CELLS = 20_000;

    /** Compile-scoped production outcomes — formal commit success only. */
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
        /** Formal occupancy accept + commit succeeded (production) or proposed candidate (helper). */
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

        /** Production EXECUTED after accept — patches are accepted cells only. */
        public static Result executedAccepted(
                String roofId, String wallOwnerId, List<BlockPatch> accepted,
                int trimmed, int sealed, String detail
        ) {
            return new Result(Outcome.EXECUTED, roofId, wallOwnerId, accepted, trimmed, sealed, detail);
        }
    }

    /**
     * Propose roof-side trim + conservative exterior seal using confirmed wall evidence.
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
        // 3D local material index — facing/half/slab fidelity; no global first-PLACE fallback.
        Map<Long, String> materialByCell = new LinkedHashMap<>();
        int trimmed = 0;
        for (BlockPatch p : lowRoofPatches == null ? List.<BlockPatch>of() : lowRoofPatches) {
            if (p == null) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            if (penetrate.contains(key) || interior.contains(key) || wallCells.contains(key)
                    || openings.contains(key)) {
                trimmed++;
                continue;
            }
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            kept.put(pos, p);
            if (BlockPatch.PLACE.equals(p.action()) && p.targetBlock() != null) {
                materialByCell.put(key, p.targetBlock());
            }
            if (kept.size() > MAX_EXEC_CELLS) {
                return Result.unsupported(roofWriterId, "exec_cell_budget");
            }
        }

        // Conservative seam: design abutment cells (exteriorAdjacent / roofAdj) missing after trim.
        // wallContact+outwardNormal alone is not enough when contact was never established for that Y.
        Set<Long> missingSeam = new LinkedHashSet<>();
        for (long exterior : evidence.exteriorAdjacentCells()) {
            if (penetrate.contains(exterior) || interior.contains(exterior)
                    || wallCells.contains(exterior) || openings.contains(exterior)) {
                continue;
            }
            int x = MassBooleanComposition.unpack3X(exterior);
            int y = MassBooleanComposition.unpack3Y(exterior);
            int z = MassBooleanComposition.unpack3Z(exterior);
            if (!MassBooleanComposition.inPackRange3(x, y, z)) continue;
            if (kept.containsKey(new BlockPos(x, y, z))) continue;
            missingSeam.add(exterior);
        }
        // After trim of invading cells that doubled as abutment, restore wall+outward only when
        // that cell was part of design exteriorAdjacent (already covered) or fragment roofAdj.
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
                // Only seal when this cell was a known roofAdj in the fragment (design abutment).
                if (!f.roofAdjacentCells3d().contains(seam)
                        && !evidence.exteriorAdjacentCells().contains(seam)) {
                    continue;
                }
                if (penetrate.contains(seam) || interior.contains(seam)
                        || wallCells.contains(seam) || openings.contains(seam)) {
                    continue;
                }
                if (kept.containsKey(new BlockPos(sx, wy, sz))) continue;
                missingSeam.add(seam);
            }
        }

        int sealed = 0;
        int skippedNoMat = 0;
        for (long seam : missingSeam) {
            int x = MassBooleanComposition.unpack3X(seam);
            int y = MassBooleanComposition.unpack3Y(seam);
            int z = MassBooleanComposition.unpack3Z(seam);
            BlockPos pos = new BlockPos(x, y, z);
            if (kept.containsKey(pos)) continue;
            String mat = nearestMaterial3d(materialByCell, x, y, z);
            if (mat == null) {
                skippedNoMat++;
                continue;
            }
            kept.put(pos, new BlockPatch(BlockPatch.PLACE, x, y, z, mat));
            sealed++;
            if (kept.size() > MAX_EXEC_CELLS) {
                return Result.unsupported(roofWriterId, "exec_cell_budget_seal");
            }
        }

        if (!missingSeam.isEmpty() && sealed == 0 && skippedNoMat > 0 && trimmed == 0) {
            // Cannot invent BlockState — freeze seam rather than global fallback EXECUTED.
            return Result.unsupported(roofWriterId, "seam_material_unknown skipped=" + skippedNoMat);
        }

        String detail;
        if (trimmed == 0 && sealed == 0) {
            detail = skippedNoMat > 0 ? "already_flush_seam_skipped=" + skippedNoMat : "already_flush";
        } else if (sealed > 0) {
            detail = "roof_side_trim_seal";
        } else {
            detail = skippedNoMat > 0 ? "roof_side_trim_seam_skipped=" + skippedNoMat : "roof_side_trim";
        }
        return new Result(Outcome.EXECUTED, roofWriterId, evidence.wallOwnerId(),
                new ArrayList<>(kept.values()), trimmed, sealed, detail);
    }

    /**
     * Prefer exact 3D cell, then same XZ ±1 Y, then 4-neighbor at same Y.
     * No global first-material fallback.
     */
    private static String nearestMaterial3d(Map<Long, String> byCell, int x, int y, int z) {
        if (byCell == null || byCell.isEmpty()) return null;
        String m = byCell.get(MassBooleanComposition.pack3(x, y, z));
        if (m != null) return m;
        m = byCell.get(MassBooleanComposition.pack3(x, y - 1, z));
        if (m != null) return m;
        m = byCell.get(MassBooleanComposition.pack3(x, y + 1, z));
        if (m != null) return m;
        int[][] n4 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n4) {
            m = byCell.get(MassBooleanComposition.pack3(x + d[0], y, z + d[1]));
            if (m != null) return m;
        }
        for (int[] d : n4) {
            m = byCell.get(MassBooleanComposition.pack3(x + d[0], y - 1, z + d[1]));
            if (m != null) return m;
            m = byCell.get(MassBooleanComposition.pack3(x + d[0], y + 1, z + d[1]));
            if (m != null) return m;
        }
        return null;
    }
}
