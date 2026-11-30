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
 * Trim overlapping roof slope cells for multi-gable composition (Phase 02.4.2.2-C Task E).
 * Classification: GEOMETRY. No blanket max/min merge outside the overlap band.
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
            applyUpperEnvelope(foldedA, foldedB, surfaceA, surfaceB, band);
        } else {
            cullPiercing(foldedA, surfaceB, band);
            cullPiercing(foldedB, surfaceA, band);
        }

        List<BlockPatch> out = new ArrayList<>(foldedA.size() + foldedB.size());
        out.addAll(foldedA.values());
        out.addAll(foldedB.values());
        return out;
    }

    /** Multi-roof order-independent merge: pairwise upper-envelope on union of pair overlap bands. */
    public static List<BlockPatch> trimGroup(
            List<List<BlockPatch>> patchLists,
            List<RoofSurfaceQuery.Surface> surfaces,
            List<Set<Long>> pairOverlapBands,
            Topology topology,
            boolean equalEaveOrthoGable
    ) {
        if (patchLists == null || patchLists.isEmpty()) return List.of();
        Map<BlockPos, BlockPatch> merged = new LinkedHashMap<>();
        for (List<BlockPatch> list : patchLists) {
            if (list == null) continue;
            for (var e : RoofSurfaceQuery.foldPatches(list).entrySet()) {
                merged.put(e.getKey(), e.getValue());
            }
        }
        if (!equalEaveOrthoGable || surfaces == null || surfaces.size() < 2) {
            return new ArrayList<>(merged.values());
        }
        Set<Long> unionBand = new HashSet<>();
        if (pairOverlapBands != null) {
            for (Set<Long> b : pairOverlapBands) {
                if (b != null) unionBand.addAll(b);
            }
        }
        if (unionBand.isEmpty()) {
            // Derive from surface height key intersections.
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
        // Upper envelope across all surfaces on the band.
        for (long xz : unionBand) {
            int bestY = Integer.MIN_VALUE;
            for (var s : surfaces) {
                if (s == null) continue;
                Integer h = s.heightAt(xz);
                if (h != null) bestY = Math.max(bestY, h);
            }
            if (bestY == Integer.MIN_VALUE) continue;
            final int keepY = bestY;
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            // Drop cells in band columns below the upper envelope (keep envelope + above solid join).
            merged.entrySet().removeIf(e -> {
                BlockPos p = e.getKey();
                if (p.getX() != x || p.getZ() != z) return false;
                return p.getY() < keepY;
            });
        }
        return new ArrayList<>(merged.values());
    }

    private static void applyUpperEnvelope(
            Map<BlockPos, BlockPatch> a,
            Map<BlockPos, BlockPatch> b,
            RoofSurfaceQuery.Surface sa,
            RoofSurfaceQuery.Surface sb,
            Set<Long> band
    ) {
        for (long xz : band) {
            Integer ha = sa == null ? null : sa.heightAt(xz);
            Integer hb = sb == null ? null : sb.heightAt(xz);
            if (ha == null && hb == null) continue;
            int best = ha == null ? hb : (hb == null ? ha : Math.max(ha, hb));
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            a.entrySet().removeIf(e -> e.getKey().getX() == x && e.getKey().getZ() == z
                    && e.getKey().getY() < best);
            b.entrySet().removeIf(e -> e.getKey().getX() == x && e.getKey().getZ() == z
                    && e.getKey().getY() < best);
        }
    }

    /** Remove A cells that sit strictly under B's retained surface in the overlap band. */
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

    /** Never delete host wall / floor / posts / OPEN_TO_SKY — filter by provenance role if stamped. */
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
