package com.formacraft.server.skeleton.gen;

import com.formacraft.common.skeleton.ExecutableSkeletonPlan;
import com.formacraft.common.skeleton.SkeletonParamParsers;

import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.skeleton.gen.util.GenMath;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * PERIMETER_LOOP 生成器
 * 生成轮廓闭环骨架
 */
public class PerimeterLoopGenerator implements ISkeletonGenerator {
    @Override
    public List<BlockPatch> generate(GenerationContext ctx, ExecutableSkeletonPlan plan) {
        // params:
        // - points: [ {dx,dy,dz}, ... ] 轮廓点（必须闭合）
        // - block: string
        String block = plan.get("block", "minecraft:blue_concrete");

        Object ptsObj = plan.params.get("points");
        if (!(ptsObj instanceof List<?> pts) || pts.size() < 3) return List.of();

        List<BlockPos> abs = new ArrayList<>();
        for (Object o : pts) {
            if (!(o instanceof Map<?, ?> m)) continue;
            int dx = SkeletonParamParsers.intValue(m.get("dx"), 0);
            int dy = SkeletonParamParsers.intValue(m.get("dy"), 0);
            int dz = SkeletonParamParsers.intValue(m.get("dz"), 0);
            abs.add(ctx.origin.add(dx, dy, dz));
        }
        if (abs.size() < 3) return List.of();

        // 确保闭合：如果最后一个点不等于第一个点，添加第一个点
        if (!abs.getLast().equals(abs.getFirst())) {
            abs.add(abs.getFirst());
        }

        List<BlockPatch> patches = new ArrayList<>();
        for (int i = 0; i < abs.size() - 1; i++) {
            int remaining = ctx.maxOps - patches.size();
            if (remaining <= 0) {
                throw new IllegalArgumentException("E_SKELETON_BUDGET: PERIMETER_LOOP exceeds maxOps=" + ctx.maxOps);
            }
            for (BlockPos p : GenMath.line(abs.get(i), abs.get(i + 1), remaining)) {
                BlockPos relative = p.subtract(ctx.origin);
                GenMath.addBounded(patches, new BlockPatch(BlockPatch.PLACE, relative.getX(), relative.getY(), relative.getZ(), block),
                        ctx.maxOps, "PERIMETER_LOOP");
            }
        }
        return patches;
    }

}

