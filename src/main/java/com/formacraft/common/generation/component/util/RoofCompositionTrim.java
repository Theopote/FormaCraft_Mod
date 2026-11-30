package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Trim overlapping roof slope cells for multi-gable composition (Phase 02.4.2.2-C.1 Task F).
 * Classification: GEOMETRY. Preserves winner thickness; never blanket-deletes a column.
 */
public final class RoofCompositionTrim {
    private RoofCompositionTrim() {}

    public enum Topology { L, T, CROSS, UNKNOWN }

    /**
     * Cull internal crossing slope cells under the other retained envelope.
     * For proven equal-eave ortho gable×gable only, apply local upper-envelope on the overlap band.
     */
    public static List<BlockPatch> trimPair(
            List<BlockPatch> patchesA,
            List<BlockPatch> patchesB,
            RoofSurfaceQuery.Surface surfaceA,
            RoofSurfaceQuery.Surface surfaceB,
            Set<Long> overlapBand,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        if (patchesA == null) patchesA = List.of();
        if (patchesB == null) patchesB = List.of();
        if (overlapBand == null || overlapBand.isEmpty()) {
            List<BlockPatch> both = new ArrayList<>(patchesA.size() + patchesB.size());
            both.addAll(patchesA);
            both.addAll(patchesB);
            return both;
        }

        Map<BlockPos, BlockPatch> foldedA = RoofSurfaceQuery.foldPatches(patchesA);
        Map<BlockPos, BlockPatch> foldedB = RoofSurfaceQuery.foldPatches(patchesB);
        Set<Long> band = Set.copyOf(overlapBand);

        if (equalEaveOrthoGable && (topology == Topology.L || topology == Topology.T
                || topology == Topology.CROSS)) {
            cullLoserUnderWinner(foldedA, foldedB, surfaceA, surfaceB, band);
        } else {
            cullPiercing(foldedA, surfaceB, band);
            cullPiercing(foldedB, surfaceA, band);
        }

        List<BlockPatch> out = new ArrayList<>(foldedA.size() + foldedB.size());
        out.addAll(foldedA.values());
        out.addAll(foldedB.values());
        return out;
    }

    /**
     * Role-aware group trim: precompute per-XZ cull of loser slope cells only, single pass.
     * Keeps winner thickness; does not delete wall/fill/support outside roof roles when roles known.
     */
    public static List<BlockPatch> trimGroupRoleAware(
            List<List<BlockPatch>> patchLists,
            List<String> writerIds,
            Map<String, Set<BlockPos>> roofRolesByWriter,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<Set<Long>> pairOverlapBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        if (patchLists == null || patchLists.isEmpty()) return List.of();

        // Tag each folded cell with writer index.
        record Owned(BlockPatch patch, int writer) {}
        Map<BlockPos, Owned> merged = new LinkedHashMap<>();
        for (int i = 0; i < patchLists.size(); i++) {
            List<BlockPatch> list = patchLists.get(i);
            if (list == null) continue;
            for (var e : RoofSurfaceQuery.foldPatches(list).entrySet()) {
                merged.put(e.getKey(), new Owned(e.getValue(), i));
            }
        }
        if (!equalEaveOrthoGable || surfaces == null || surfaces.size() < 2) {
            List<BlockPatch> out = new ArrayList<>(merged.size());
            for (Owned o : merged.values()) out.add(o.patch);
            return out;
        }

        Set<Long> unionBand = new HashSet<>();
        if (pairOverlapBands != null) {
            for (Set<Long> b : pairOverlapBands) {
                if (b != null) unionBand.addAll(b);
            }
        }
        if (unionBand.isEmpty()) {
            for (int i = 0; i < surfaces.size(); i++) {
                for (int j = i + 1; j < surfaces.size(); j++) {
                    var a = surfaces.get(i);
                    var b = surfaces.get(j);
                    if (a == null || b == null) continue;
                    for (long k : a.surfaceHeightByXz().keySet()) {
                        if (b.surfaceHeightByXz().containsKey(k)) unionBand.add(k);
                    }
                }
            }
        }

        // Per XZ: winner surface index + winner height + winner min Y (thickness band).
        Map<Long, int[]> cullPlan = new HashMap<>(); // xz -> {winnerIdx, winnerMaxY, winnerMinY}
        for (long xz : unionBand) {
            int bestY = Integer.MIN_VALUE;
            int bestIdx = -1;
            for (int i = 0; i < surfaces.size(); i++) {
                RoofSurfaceQuery.Surface s = surfaces.get(i);
                if (s == null) continue;
                Integer h = s.heightAt(xz);
                if (h != null && h >= bestY) {
                    bestY = h;
                    bestIdx = i;
                }
            }
            if (bestIdx < 0) continue;
            RoofSurfaceQuery.Surface win = surfaces.get(bestIdx);
            Integer minY = win.minYAt(xz);
            int bandFloor = minY != null ? minY : bestY - Math.max(0, win.thickness() - 1);
            cullPlan.put(xz, new int[]{bestIdx, bestY, bandFloor});
        }

        // Single O(P) pass.
        List<BlockPatch> out = new ArrayList<>(merged.size());
        for (var e : merged.entrySet()) {
            BlockPos pos = e.getKey();
            Owned owned = e.getValue();
            if (!MassBooleanComposition.inPackRange2(pos.getX(), pos.getZ())) {
                out.add(owned.patch);
                continue;
            }
            long xz = MassBooleanComposition.pack2(pos.getX(), pos.getZ());
            int[] plan = cullPlan.get(xz);
            if (plan == null) {
                out.add(owned.patch);
                continue;
            }
            int winnerIdx = plan[0];
            int winnerMax = plan[1];
            int winnerMin = plan[2];

            // Winner keeps full thickness band.
            if (owned.writer == winnerIdx) {
                out.add(owned.patch);
                continue;
            }

            // Non-roof-role cells of losers (gable fill / support) kept when roles known.
            String wid = writerIds != null && owned.writer < writerIds.size()
                    ? writerIds.get(owned.writer) : null;
            Set<BlockPos> roles = wid == null || roofRolesByWriter == null
                    ? null : roofRolesByWriter.get(wid);
            if (roles != null && !roles.isEmpty() && !roles.contains(pos)) {
                out.add(owned.patch);
                continue;
            }

            // Cull loser slope cells at or below winner envelope (piercing / buried).
            if (pos.getY() <= winnerMax && pos.getY() >= winnerMin - 2) {
                // Buried under or coplanar-piercing winner surface → drop.
                if (pos.getY() < winnerMax) continue;
                // At exact winnerMax: drop duplicate loser surface cell.
                continue;
            }
            out.add(owned.patch);
        }
        return out;
    }

    /** Legacy entry — delegates to role-unaware path for compat. */
    public static List<BlockPatch> trimGroup(
            List<List<BlockPatch>> patchLists,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<Set<Long>> pairOverlapBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        return trimGroupRoleAware(patchLists, List.of(), Map.of(), surfaces,
                pairOverlapBands, topology, equalEaveOrthoGable);
    }

    /**
     * Keep winner thickness; remove only loser cells that pierce under winner max
     * without deleting winner's own thickness band.
     */
    private static void cullLoserUnderWinner(
            Map<BlockPos, BlockPatch> a,
            Map<BlockPos, BlockPatch> b,
            RoofSurfaceQuery.Surface sa,
            RoofSurfaceQuery.Surface sb,
            Set<Long> band
    ) {
        Map<Long, Integer> winner = new HashMap<>();
        Map<Long, Boolean> aWins = new HashMap<>();
        for (long xz : band) {
            Integer ha = sa == null ? null : sa.heightAt(xz);
            Integer hb = sb == null ? null : sb.heightAt(xz);
            if (ha == null && hb == null) continue;
            if (ha == null) {
                winner.put(xz, hb);
                aWins.put(xz, false);
            } else if (hb == null || ha >= hb) {
                winner.put(xz, ha);
                aWins.put(xz, true);
            } else {
                winner.put(xz, hb);
                aWins.put(xz, false);
            }
        }
        a.entrySet().removeIf(e -> shouldCullLoser(e.getKey(), winner, aWins, true, sa));
        b.entrySet().removeIf(e -> shouldCullLoser(e.getKey(), winner, aWins, false, sb));
    }

    private static boolean shouldCullLoser(
            BlockPos p,
            Map<Long, Integer> winner,
            Map<Long, Boolean> aWins,
            boolean isA,
            RoofSurfaceQuery.Surface self
    ) {
        if (!MassBooleanComposition.inPackRange2(p.getX(), p.getZ())) return false;
        long xz = MassBooleanComposition.pack2(p.getX(), p.getZ());
        Integer w = winner.get(xz);
        if (w == null) return false;
        boolean thisWins = Boolean.TRUE.equals(aWins.get(xz)) == isA;
        if (thisWins) return false; // keep winner thickness
        return p.getY() <= w;
    }

    private static void cullPiercing(
            Map<BlockPos, BlockPatch> patches,
            RoofSurfaceQuery.Surface other,
            Set<Long> band
    ) {
        if (other == null || !other.hasHeights()) return;
        patches.entrySet().removeIf(e -> {
            BlockPos p = e.getKey();
            if (!MassBooleanComposition.inPackRange2(p.getX(), p.getZ())) return false;
            long xz = MassBooleanComposition.pack2(p.getX(), p.getZ());
            if (!band.contains(xz)) return false;
            Integer oh = other.heightAt(xz);
            return oh != null && p.getY() < oh;
        });
    }

    public static List<BlockPatch> filterRoofOnly(List<BlockPatch> patches, Set<BlockPos> roofCells) {
        if (patches == null) return List.of();
        if (roofCells == null || roofCells.isEmpty()) return List.copyOf(patches);
        List<BlockPatch> out = new ArrayList<>();
        for (BlockPatch p : patches) {
            if (p == null) continue;
            BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
            if (roofCells.contains(key) || BlockPatch.REMOVE.equalsIgnoreCase(p.action())) {
                out.add(p);
            }
        }
        return out;
    }
}
