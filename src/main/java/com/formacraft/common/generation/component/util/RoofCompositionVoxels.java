package com.formacraft.common.generation.component.util;

import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.component.transform.BlockStateStringUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Valley / ridge voxelization for composed gable junctions (Phase 02.4.2.2-C.1 Task G).
 * Classification: GEOMETRY. Preserves BlockState; does not strip facing/half.
 */
public final class RoofCompositionVoxels {
    private RoofCompositionVoxels() {}

    public static List<BlockPatch> voxelizeCurves(
            RoofIntersectionCurves.CurveSet curves,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            List<BlockPatch> patchesA,
            List<BlockPatch> patchesB
    ) {
        String baseA = inferBaseBlock(patchesA);
        String baseB = inferBaseBlock(patchesB);
        String full = preferFullBlock(baseA, baseB);
        return voxelizeCurves(curves, a, b, full, baseA, baseB);
    }

    /** Compat: single fill string (may include BlockState). */
    public static List<BlockPatch> voxelizeCurves(
            RoofIntersectionCurves.CurveSet curves,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            String fillBlock
    ) {
        return voxelizeCurves(curves, a, b, fillBlock, fillBlock, fillBlock);
    }

    private static List<BlockPatch> voxelizeCurves(
            RoofIntersectionCurves.CurveSet curves,
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            String fullBlock,
            String materialA,
            String materialB
    ) {
        if (curves == null || curves.isEmpty()) return List.of();
        String full = MaterialBlockFamily.fullBlock(
                fullBlock == null || fullBlock.isBlank() ? "minecraft:oak_planks" : fullBlock);
        if (full == null || full.isBlank()) full = "minecraft:oak_planks";
        String stairs = MaterialBlockFamily.stairs(full);
        String slab = MaterialBlockFamily.slab(full);
        String lowerSlab = slab == null ? full : BlockStateStringUtil.withProperty(slab, "type", "bottom");

        Map<Long, BlockPatch> byXz = new LinkedHashMap<>();
        for (var seg : curves.segments()) {
            if (seg.label() == RoofIntersectionCurves.Label.COPLANAR_SEAM
                    || seg.label() == RoofIntersectionCurves.Label.TOUCH_ONLY
                    || seg.label() == RoofIntersectionCurves.Label.INVALID_OR_UNKNOWN) {
                continue; // coplanar must not auto-add solid seams
            }
            if (seg.label() != RoofIntersectionCurves.Label.VALLEY
                    && seg.label() != RoofIntersectionCurves.Label.RIDGE
                    && seg.label() != RoofIntersectionCurves.Label.HIP) {
                continue;
            }
            boolean valley = seg.label() == RoofIntersectionCurves.Label.VALLEY
                    || seg.label() == RoofIntersectionCurves.Label.HIP;
            for (var pt : seg.points()) {
                int x = (int) Math.floor(pt.x());
                int z = (int) Math.floor(pt.z());
                if (!MassBooleanComposition.inPackRange2(x, z)) continue;
                long xz = MassBooleanComposition.pack2(x, z);
                int y = resolveY(pt.y(), a, b, xz);
                String block = junctionBlock(full, lowerSlab, stairs, valley, seg.slopeA(), seg.slopeB());
                byXz.put(xz, new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
            for (long xz : seg.discreteCells()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                Integer ha = a == null ? null : a.heightAt(xz);
                Integer hb = b == null ? null : b.heightAt(xz);
                if (ha == null && hb == null) continue;
                int y = ha == null ? hb : (hb == null ? ha : Math.max(ha, hb));
                String block = valley ? full : full; // solid join at discrete valley/ridge
                byXz.put(xz, new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
        }
        return new ArrayList<>(byXz.values());
    }

    private static int resolveY(double approxY, RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, long xz) {
        Integer ha = a == null ? null : a.heightAt(xz);
        Integer hb = b == null ? null : b.heightAt(xz);
        if (ha != null && hb != null) return Math.max(ha, hb);
        if (ha != null) return ha;
        if (hb != null) return hb;
        return (int) Math.round(approxY);
    }

    /**
     * Valley uses solid full block (cross-gable solid-join idea). Ridge may use stairs
     * facing downhill along the average slope when stairs family exists.
     */
    private static String junctionBlock(
            String full, String lowerSlab, String stairs,
            boolean valley, double[] slopeA, double[] slopeB
    ) {
        if (valley || stairs == null || stairs.isBlank()) {
            return full;
        }
        double gx = 0.5 * ((slopeA == null ? 0 : slopeA[0]) + (slopeB == null ? 0 : slopeB[0]));
        double gz = 0.5 * ((slopeA == null ? 0 : slopeA[1]) + (slopeB == null ? 0 : slopeB[1]));
        if (Math.hypot(gx, gz) < 1e-6) return full;
        String facing;
        if (Math.abs(gx) >= Math.abs(gz)) {
            facing = gx >= 0 ? "east" : "west";
        } else {
            facing = gz >= 0 ? "south" : "north";
        }
        return BlockStateStringUtil.withProperty(
                BlockStateStringUtil.withProperty(stairs, "facing", facing),
                "half", "bottom");
    }

    /** Prefer a full-block id from either roof; keep BlockState if already a full cube. */
    public static String inferBaseBlock(List<BlockPatch> patches) {
        if (patches == null) return "minecraft:oak_planks";
        for (BlockPatch p : patches) {
            if (!GeneratedSurfaceCapture.occupied(p)) continue;
            String t = p.targetBlock();
            if (t == null || t.isBlank()) continue;
            return t.trim();
        }
        return "minecraft:oak_planks";
    }

    public static String inferFillBlock(List<BlockPatch> patches) {
        String raw = inferBaseBlock(patches);
        String full = MaterialBlockFamily.fullBlock(raw);
        return full == null || full.isBlank() ? stripState(raw) : full;
    }

    private static String preferFullBlock(String a, String b) {
        String fa = MaterialBlockFamily.fullBlock(a);
        if (fa != null && !fa.isBlank()) return fa;
        String fb = MaterialBlockFamily.fullBlock(b);
        if (fb != null && !fb.isBlank()) return fb;
        return stripState(a != null ? a : "minecraft:oak_planks");
    }

    private static String stripState(String t) {
        if (t == null) return "minecraft:oak_planks";
        int bracket = t.indexOf('[');
        String id = (bracket < 0 ? t : t.substring(0, bracket)).trim();
        return id.isEmpty() ? "minecraft:oak_planks" : id;
    }
}
