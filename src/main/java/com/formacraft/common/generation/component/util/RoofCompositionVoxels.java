package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Valley / ridge voxelization for composed gable junctions (Phase 02.4.2.2-C Task F).
 * Mirrors solid-join ideas from {@code RoofGenerator.generateCrossGableRoof} without a
 * parallel generator. Classification: GEOMETRY.
 */
public final class RoofCompositionVoxels {
    private RoofCompositionVoxels() {}

    /**
     * Place solid join voxels along curve cells at rounded approx Y (or max of pair heights).
     */
    public static List<BlockPatch> voxelizeCurves(
            RoofIntersectionCurves.CurveSet curves,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            String fullBlock
    ) {
        if (curves == null || curves.isEmpty() || fullBlock == null || fullBlock.isBlank()) {
            return List.of();
        }
        Map<Long, BlockPatch> byXz = new LinkedHashMap<>();
        for (var seg : curves.segments()) {
            if (seg.label() != RoofIntersectionCurves.Label.VALLEY
                    && seg.label() != RoofIntersectionCurves.Label.RIDGE
                    && seg.label() != RoofIntersectionCurves.Label.HIP
                    && seg.label() != RoofIntersectionCurves.Label.COPLANAR_SEAM) {
                continue;
            }
            for (var pt : seg.points()) {
                int x = (int) Math.floor(pt.x());
                int z = (int) Math.floor(pt.z());
                if (!MassBooleanComposition.inPackRange2(x, z)) continue;
                long xz = MassBooleanComposition.pack2(x, z);
                int y = (int) Math.round(pt.y());
                Integer ha = a == null ? null : a.heightAt(xz);
                Integer hb = b == null ? null : b.heightAt(xz);
                if (ha != null && hb != null) {
                    y = Math.max(ha, hb);
                } else if (ha != null) {
                    y = ha;
                } else if (hb != null) {
                    y = hb;
                }
                byXz.put(xz, new BlockPatch(BlockPatch.PLACE, x, y, z, fullBlock));
            }
            for (long xz : seg.discreteCells()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                Integer ha = a == null ? null : a.heightAt(xz);
                Integer hb = b == null ? null : b.heightAt(xz);
                if (ha == null && hb == null) continue;
                int y = ha == null ? hb : (hb == null ? ha : Math.max(ha, hb));
                byXz.put(xz, new BlockPatch(BlockPatch.PLACE, x, y, z, fullBlock));
            }
        }
        return new ArrayList<>(byXz.values());
    }

    /** Infer a roof fill block from existing patches (first non-air PLACE). */
    public static String inferFillBlock(List<BlockPatch> patches) {
        if (patches == null) return "minecraft:oak_planks";
        for (BlockPatch p : patches) {
            if (!GeneratedSurfaceCapture.occupied(p)) continue;
            String t = p.targetBlock();
            if (t == null) continue;
            int bracket = t.indexOf('[');
            String id = (bracket < 0 ? t : t.substring(0, bracket)).trim();
            if (!id.isEmpty()) return id;
        }
        return "minecraft:oak_planks";
    }
}
