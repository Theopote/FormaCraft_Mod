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
 * Trim overlapping roof slope cells for multi-gable composition
 * (Phase 02.4.2.2-C.1 / Final Gate Task 2).
 * Classification: GEOMETRY. Edge-aware; preserves winner thickness; no pre-merge LWW.
 */
public final class RoofCompositionTrim {
    private RoofCompositionTrim() {}

    public enum Topology { L, T, CROSS, UNKNOWN, CONTAINMENT, COINCIDENT }

    /** Authorized overlap band for one verified edge — never unioned across foreign peers. */
    public record EdgeBand(String roofIdA, String roofIdB, Set<Long> xzBand) {
        public EdgeBand {
            roofIdA = roofIdA == null ? "" : roofIdA.trim();
            roofIdB = roofIdB == null ? "" : roofIdB.trim();
            xzBand = xzBand == null ? Set.of() : Set.copyOf(xzBand);
        }

        public boolean involves(String id) {
            if (id == null || id.isBlank()) return false;
            return roofIdA.equalsIgnoreCase(id) || roofIdB.equalsIgnoreCase(id);
        }

        public boolean matches(String a, String b) {
            if (a == null || b == null) return false;
            return (roofIdA.equalsIgnoreCase(a) && roofIdB.equalsIgnoreCase(b))
                    || (roofIdA.equalsIgnoreCase(b) && roofIdB.equalsIgnoreCase(a));
        }
    }

    public record TrimResult(
            List<BlockPatch> patches,
            Map<String, List<BlockPatch>> patchesByWriter,
            Map<BlockPos, String> cellWriter
    ) {
        public TrimResult {
            patches = patches == null ? List.of() : List.copyOf(patches);
            if (patchesByWriter == null) {
                patchesByWriter = Map.of();
            } else {
                LinkedHashMap<String, List<BlockPatch>> copy = new LinkedHashMap<>();
                for (var e : patchesByWriter.entrySet()) {
                    copy.put(e.getKey(), List.copyOf(e.getValue() == null ? List.of() : e.getValue()));
                }
                patchesByWriter = Map.copyOf(copy);
            }
            cellWriter = cellWriter == null ? Map.of() : Map.copyOf(cellWriter);
        }
    }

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
        TrimResult r = trimGroupRoleAware(
                List.of(patchesA == null ? List.of() : patchesA,
                        patchesB == null ? List.of() : patchesB),
                List.of("a", "b"),
                Map.of(),
                List.of(surfaceA, surfaceB),
                List.of(new EdgeBand("a", "b", overlapBand == null ? Set.of() : overlapBand)),
                topology,
                equalEaveOrthoGable);
        return r.patches();
    }

    /**
     * Edge-aware role trim: keep per-writer maps until after winner decision; single O(P) cull.
     */
    public static TrimResult trimGroupRoleAware(
            List<List<BlockPatch>> patchLists,
            List<String> writerIds,
            Map<String, Set<BlockPos>> roofRolesByWriter,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<EdgeBand> edgeBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        if (patchLists == null || patchLists.isEmpty()) {
            return new TrimResult(List.of(), Map.of(), Map.of());
        }
        int n = patchLists.size();
        List<Map<BlockPos, BlockPatch>> folded = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            List<BlockPatch> list = patchLists.get(i);
            folded.add(RoofSurfaceQuery.foldPatches(list == null ? List.of() : list));
        }

        if (!equalEaveOrthoGable || surfaces == null || surfaces.size() < 2
                || edgeBands == null || edgeBands.isEmpty()) {
            return flattenKeepAll(folded, writerIds);
        }

        Map<String, Integer> indexById = new LinkedHashMap<>();
        for (int i = 0; i < writerIds.size(); i++) {
            String id = writerIds.get(i);
            if (id != null && !id.isBlank()) indexById.put(id, i);
        }

        // Per-edge cull plans: keyed by edge index then xz. A writer not on an edge
        // is never culled by that edge's winner (no global xz→winner map).
        List<Map<Long, int[]>> cullByEdge = new ArrayList<>(edgeBands.size());
        List<int[]> edgeWriters = new ArrayList<>(edgeBands.size()); // {ia, ib}
        for (EdgeBand band : edgeBands) {
            Map<Long, int[]> edgePlan = new HashMap<>();
            Integer ia = null;
            Integer ib = null;
            if (band != null) {
                ia = indexById.get(band.roofIdA());
                ib = indexById.get(band.roofIdB());
                if (ia == null || ib == null) {
                    for (var e : indexById.entrySet()) {
                        if (ia == null && e.getKey().equalsIgnoreCase(band.roofIdA())) ia = e.getValue();
                        if (ib == null && e.getKey().equalsIgnoreCase(band.roofIdB())) ib = e.getValue();
                    }
                }
            }
            edgeWriters.add(new int[]{
                    ia == null ? -1 : ia,
                    ib == null ? -1 : ib
            });
            if (band == null || band.xzBand().isEmpty() || ia == null || ib == null) {
                cullByEdge.add(edgePlan);
                continue;
            }
            RoofSurfaceQuery.Surface sa = surfaces.get(ia);
            RoofSurfaceQuery.Surface sb = surfaces.get(ib);
            if (sa == null || sb == null) {
                cullByEdge.add(edgePlan);
                continue;
            }
            for (long xz : band.xzBand()) {
                Integer ha = sa.heightAt(xz);
                Integer hb = sb.heightAt(xz);
                if (ha == null && hb == null) continue;
                int bestY;
                int bestIdx;
                if (ha == null) {
                    bestY = hb;
                    bestIdx = ib;
                } else if (hb == null) {
                    bestY = ha;
                    bestIdx = ia;
                } else if (ha >= hb) {
                    bestY = ha;
                    bestIdx = ia;
                } else {
                    bestY = hb;
                    bestIdx = ib;
                }
                RoofSurfaceQuery.Surface win = surfaces.get(bestIdx);
                Integer minY = win.minYAt(xz);
                int bandFloor = minY != null ? minY : bestY - Math.max(0, win.thickness() - 1);
                edgePlan.put(xz, new int[]{bestIdx, bestY, bandFloor});
            }
            cullByEdge.add(edgePlan);
        }

        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>();
        List<BlockPatch> out = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            String wid = writerIds != null && i < writerIds.size() ? writerIds.get(i) : ("w" + i);
            Set<BlockPos> roles = roofRolesByWriter == null ? null : roofRolesByWriter.get(wid);
            for (var e : folded.get(i).entrySet()) {
                BlockPos pos = e.getKey();
                BlockPatch patch = e.getValue();
                if (!MassBooleanComposition.inPackRange2(pos.getX(), pos.getZ())) {
                    accept(out, byWriter, cellWriter, wid, pos, patch);
                    continue;
                }
                long xz = MassBooleanComposition.pack2(pos.getX(), pos.getZ());
                boolean culled = false;
                for (int ei = 0; ei < cullByEdge.size(); ei++) {
                    int[] pair = edgeWriters.get(ei);
                    if (pair[0] != i && pair[1] != i) continue; // not a member of this edge
                    int[] plan = cullByEdge.get(ei).get(xz);
                    if (plan == null) continue;
                    int winnerIdx = plan[0];
                    int winnerMax = plan[1];
                    if (i == winnerIdx) continue;
                    // Non-roof-role cells of losers kept when roles known.
                    if (roles != null && !roles.isEmpty() && !roles.contains(pos)) continue;
                    if (pos.getY() <= winnerMax) {
                        culled = true;
                        break;
                    }
                }
                if (culled) continue;
                accept(out, byWriter, cellWriter, wid, pos, patch);
            }
        }
        return new TrimResult(out, byWriter, cellWriter);
    }

    /**
     * Legacy entry — converts bare pair-overlap bands to EdgeBands (writerIds order).
     * Named distinctly because List&lt;EdgeBand&gt; and List&lt;Set&lt;Long&gt;&gt; erase identically.
     */
    public static List<BlockPatch> trimGroupRoleAwareFromPairBands(
            List<List<BlockPatch>> patchLists,
            List<String> writerIds,
            Map<String, Set<BlockPos>> roofRolesByWriter,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<Set<Long>> pairOverlapBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        List<EdgeBand> bands = new ArrayList<>();
        if (pairOverlapBands != null && writerIds != null) {
            int k = 0;
            for (int i = 0; i < writerIds.size(); i++) {
                for (int j = i + 1; j < writerIds.size(); j++) {
                    Set<Long> band = k < pairOverlapBands.size() ? pairOverlapBands.get(k) : Set.of();
                    bands.add(new EdgeBand(writerIds.get(i), writerIds.get(j), band));
                    k++;
                }
            }
        }
        return trimGroupRoleAware(patchLists, writerIds, roofRolesByWriter, surfaces,
                bands, topology, equalEaveOrthoGable).patches();
    }

    public static List<BlockPatch> trimGroup(
            List<List<BlockPatch>> patchLists,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<Set<Long>> pairOverlapBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        return trimGroupRoleAwareFromPairBands(patchLists, List.of(), Map.of(), surfaces,
                pairOverlapBands, topology, equalEaveOrthoGable);
    }

    private static TrimResult flattenKeepAll(
            List<Map<BlockPos, BlockPatch>> folded, List<String> writerIds
    ) {
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>();
        List<BlockPatch> out = new ArrayList<>();
        for (int i = 0; i < folded.size(); i++) {
            String wid = writerIds != null && i < writerIds.size() ? writerIds.get(i) : ("w" + i);
            for (var e : folded.get(i).entrySet()) {
                // Prefer first writer when merge-only (no envelope) — stable ownership.
                if (cellWriter.containsKey(e.getKey())) continue;
                accept(out, byWriter, cellWriter, wid, e.getKey(), e.getValue());
            }
        }
        return new TrimResult(out, byWriter, cellWriter);
    }

    private static void accept(
            List<BlockPatch> out,
            Map<String, List<BlockPatch>> byWriter,
            Map<BlockPos, String> cellWriter,
            String wid,
            BlockPos pos,
            BlockPatch patch
    ) {
        String existing = cellWriter.get(pos);
        if (existing != null && !existing.equals(wid)) {
            // Conflict after cull: keep existing winner ownership.
            return;
        }
        cellWriter.put(pos, wid);
        out.add(patch);
        byWriter.computeIfAbsent(wid, k -> new ArrayList<>()).add(patch);
    }

    /**
     * Keep winner thickness; remove only loser cells that pierce under winner max
     * without deleting winner's own thickness band.
     */
    static void cullLoserUnderWinner(
            Map<BlockPos, BlockPatch> foldedA,
            Map<BlockPos, BlockPatch> foldedB,
            RoofSurfaceQuery.Surface surfaceA,
            RoofSurfaceQuery.Surface surfaceB,
            Set<Long> band
    ) {
        for (long xz : band) {
            Integer ha = surfaceA == null ? null : surfaceA.heightAt(xz);
            Integer hb = surfaceB == null ? null : surfaceB.heightAt(xz);
            if (ha == null && hb == null) continue;
            boolean aWins = hb == null || (ha != null && ha >= hb);
            int winnerMax = aWins ? ha : hb;
            Map<BlockPos, BlockPatch> loser = aWins ? foldedB : foldedA;
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            loser.entrySet().removeIf(e -> {
                BlockPos p = e.getKey();
                return p.getX() == x && p.getZ() == z && p.getY() <= winnerMax;
            });
        }
    }

    static void cullPiercing(
            Map<BlockPos, BlockPatch> folded,
            RoofSurfaceQuery.Surface other,
            Set<Long> band
    ) {
        if (folded == null || other == null || band == null) return;
        folded.entrySet().removeIf(e -> {
            BlockPos p = e.getKey();
            if (!MassBooleanComposition.inPackRange2(p.getX(), p.getZ())) return false;
            long xz = MassBooleanComposition.pack2(p.getX(), p.getZ());
            if (!band.contains(xz)) return false;
            Integer h = other.heightAt(xz);
            return h != null && p.getY() < h;
        });
    }
}
