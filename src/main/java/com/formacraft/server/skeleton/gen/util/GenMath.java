package com.formacraft.server.skeleton.gen.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * 生成器数学工具类
 */
public final class GenMath {
    public static final int DEFAULT_MAX_POINTS = 65536;
    public static final int MAX_HARD_POINTS = 1_000_000;

    private GenMath() {}

    public static void addBounded(List<BlockPatch> patches, BlockPatch patch, int maxOps, String generatorName) {
        if (patches.size() >= maxOps) {
            throw new IllegalArgumentException(
                    "E_SKELETON_BUDGET: " + generatorName + " exceeds maxOps=" + maxOps);
        }
        patches.add(patch);
    }

    /**
     * 3D 直线离散（Bresenham 简化版：按步长插值）
     */
    public static List<BlockPos> line(BlockPos a, BlockPos b) {
        return line(a, b, DEFAULT_MAX_POINTS);
    }

    public static List<BlockPos> line(BlockPos a, BlockPos b, int maxPoints) {
        int cap = Math.max(1, Math.min(MAX_HARD_POINTS, maxPoints));
        long dx = (long) b.getX() - a.getX();
        long dy = (long) b.getY() - a.getY();
        long dz = (long) b.getZ() - a.getZ();

        long steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        steps = Math.max(steps, 1L);
        if (steps + 1L > cap) {
            throw new IllegalArgumentException(
                    "E_SKELETON_BUDGET: line requires " + (steps + 1L) + " ops, exceeding budget " + cap);
        }

        int stepCount = (int) steps;
        List<BlockPos> out = new ArrayList<>(stepCount + 1);
        for (int i = 0; i <= stepCount; i++) {
            double t = i / (double) stepCount;
            int x = a.getX() + (int) Math.round(dx * t);
            int y = a.getY() + (int) Math.round(dy * t);
            int z = a.getZ() + (int) Math.round(dz * t);
            out.add(new BlockPos(x, y, z));
        }
        return out;
    }

    /**
     * 2D 圆环离散（在 XZ 平面）
     */
    public static List<BlockPos> circleXZ(BlockPos center, int radius) {
        return circleXZ(center, radius, DEFAULT_MAX_POINTS);
    }

    public static List<BlockPos> circleXZ(BlockPos center, int radius, int maxPoints) {
        int cap = Math.max(1, Math.min(MAX_HARD_POINTS, maxPoints));
        int cx = center.getX();
        int cy = center.getY();
        int cz = center.getZ();
        long r = Math.max(1L, radius);

        // 简化：按角度采样
        long samplesL = Math.max(24L, r * 12L);
        if (samplesL > cap) {
            throw new IllegalArgumentException(
                    "E_SKELETON_BUDGET: circleXZ requires " + samplesL + " ops, exceeding budget " + cap);
        }
        int samples = (int) samplesL;
        List<BlockPos> out = new ArrayList<>(samples);
        for (int i = 0; i < samples; i++) {
            double ang = (Math.PI * 2.0) * (i / (double) samples);
            int x = cx + (int) Math.round(Math.cos(ang) * r);
            int z = cz + (int) Math.round(Math.sin(ang) * r);
            out.add(new BlockPos(x, cy, z));
        }
        return out;
    }
}

