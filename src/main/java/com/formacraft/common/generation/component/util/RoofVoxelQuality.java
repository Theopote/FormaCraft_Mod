package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lightweight roof voxel quality checks (Phase 02.4.1 Task F).
 * Prefer Minecraft visual continuity over engineering simulation.
 */
public final class RoofVoxelQuality {
    private RoofVoxelQuality() {}

    public record Report(
            int placeCount,
            int floatingCells,
            int holeSuspects,
            boolean symmetricXz,
            Set<String> materialRolesSeen
    ) {}

    public static Report inspect(List<BlockPatch> roofPatches, int minX, int maxX, int minZ, int maxZ) {
        Map<Vec3i, String> places = new HashMap<>();
        Set<String> roles = new HashSet<>();
        if (roofPatches != null) {
            for (BlockPatch p : roofPatches) {
                if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
                places.put(new Vec3i(p.dx(), p.dy(), p.dz()), p.targetBlock());
                roles.add(classifyMaterial(p.targetBlock()));
            }
        }
        int floating = 0;
        for (Vec3i p : places.keySet()) {
            boolean support = places.containsKey(new Vec3i(p.x(), p.y() - 1, p.z()))
                    || places.containsKey(new Vec3i(p.x() - 1, p.y(), p.z()))
                    || places.containsKey(new Vec3i(p.x() + 1, p.y(), p.z()))
                    || places.containsKey(new Vec3i(p.x(), p.y(), p.z() - 1))
                    || places.containsKey(new Vec3i(p.x(), p.y(), p.z() + 1))
                    || places.containsKey(new Vec3i(p.x(), p.y() + 1, p.z()));
            // Single isolated cell with no 6-neigh roof peer counts as floating suspect.
            if (!support && places.size() > 1) floating++;
        }
        // Symmetry check about mid X within [minX,maxX] (inclusive plan bounds of roof AABB).
        boolean sym = true;
        if (maxX > minX) {
            for (Vec3i p : places.keySet()) {
                int mirrorX = minX + maxX - p.x();
                Vec3i m = new Vec3i(mirrorX, p.y(), p.z());
                if (!places.containsKey(m)) {
                    sym = false;
                    break;
                }
            }
        }
        int holes = 0;
        // Sparse XZ at each roof Y: empty interior of AABB counts as hole suspect.
        Map<Integer, Set<Long>> byY = new HashMap<>();
        for (Vec3i p : places.keySet()) {
            byY.computeIfAbsent(p.y(), k -> new HashSet<>())
                    .add(MassBooleanComposition.pack3(p.x(), p.y(), p.z()));
        }
        for (var e : byY.entrySet()) {
            int y = e.getKey();
            Set<Long> cells = e.getValue();
            int localMinX = Integer.MAX_VALUE, localMaxX = Integer.MIN_VALUE;
            int localMinZ = Integer.MAX_VALUE, localMaxZ = Integer.MIN_VALUE;
            for (long k : cells) {
                int x = MassBooleanComposition.unpack3X(k);
                int z = MassBooleanComposition.unpack3Z(k);
                localMinX = Math.min(localMinX, x);
                localMaxX = Math.max(localMaxX, x);
                localMinZ = Math.min(localMinZ, z);
                localMaxZ = Math.max(localMaxZ, z);
            }
            for (int x = localMinX; x <= localMaxX; x++) {
                for (int z = localMinZ; z <= localMaxZ; z++) {
                    if (!cells.contains(MassBooleanComposition.pack3(x, y, z))) {
                        // Count only if 4-neigh mostly roof (interior hole).
                        int n = 0;
                        if (cells.contains(MassBooleanComposition.pack3(x - 1, y, z))) n++;
                        if (cells.contains(MassBooleanComposition.pack3(x + 1, y, z))) n++;
                        if (cells.contains(MassBooleanComposition.pack3(x, y, z - 1))) n++;
                        if (cells.contains(MassBooleanComposition.pack3(x, y, z + 1))) n++;
                        if (n >= 3) holes++;
                    }
                }
            }
        }
        return new Report(places.size(), floating, holes, sym, roles);
    }

    private static String classifyMaterial(String block) {
        if (block == null) return "unknown";
        String s = block.toLowerCase(Locale.ROOT);
        if (s.contains("stair")) return "slope";
        if (s.contains("slab")) return "slab";
        if (s.contains("fence") || s.contains("wall")) return "eave";
        return "roof";
    }
}
