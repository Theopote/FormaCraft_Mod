package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofRidgeComponentContract;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Shared physical attachment, 6-neighbor contact area, and multi-layer internal continuity validator
 * used by {@link RoofTopologyComponentExecutor} and aligned with {@link RoofRidgeComponentExecutor}
 * (Phase 02.4.3-C.4.1, Task 1).
 *
 * <p>Validates every atomic unit against real Minecraft {@code VoxelShape} / {@code OutlineShape}
 * bounding boxes before any voxel is committed:
 * <ul>
 *   <li>No occupancy overwrite, no {@link ProtectedVoidIndex} intrusion, no unregistered/empty shapes.</li>
 *   <li>At least one voxel in the unit must have positive physical face contact ({@code > CONTACT_EPS})
 *       against the existing roof/structure/committed component via top support, horizontal side
 *       attachment, or under-eave hanging.</li>
 *   <li>Every voxel in a multi-voxel unit must be reachable from the externally-anchored voxel(s) via
 *       positive-area 6-neighbor internal face contacts (rejects stacked bottom-slab air gaps,
 *       floating top-slabs at {@code dy=0}, and disconnected sub-parts).</li>
 * </ul>
 * Never mutates the roof surface to hide an attachment failure.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofComponentSupportUtil {
    public static final double CONTACT_EPS = 1e-4;

    public record VoxelCandidate(int x, int y, int z, String blockState) {}

    public record PhysicalValidationResult(
            String failureReason,
            String attachmentMode,
            double maxExternalContactArea,
            int anchoredVoxelCount
    ) {
        public boolean valid() { return failureReason == null; }
    }

    private RoofComponentSupportUtil() {}

    /**
     * Builds an immutable lookup map of final roof surface patches keyed by packed 3D coordinate
     * (excluding columns occluded by another roof or host).
     */
    public static Map<Long, BlockState> buildRoofStateMap(
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns
    ) {
        Map<Long, BlockState> out = new LinkedHashMap<>();
        if (roofSurfacePatches == null) return out;
        for (BlockPatch p : roofSurfacePatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            if (occludedColumns != null && occludedColumns.contains(new BlockPos(p.dx(), 0, p.dz()))) continue;
            BlockState st = BlockPatchTargetResolver.resolve(p);
            if (st == null || st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) continue;
            out.put(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()), st);
        }
        return out;
    }

    /**
     * Computes actual 2D contact area between two adjacent voxels in direction {@code dirFromAToB}
     * (i.e. {@code posB == posA.offset(dirFromAToB)}).
     */
    public static double faceContactArea(List<Box> boxesA, List<Box> boxesB, Direction dirFromAToB) {
        if (boxesA.isEmpty() || boxesB.isEmpty() || dirFromAToB == null) return 0.0;
        double total = 0.0;
        for (Box a : boxesA) {
            for (Box b : boxesB) {
                switch (dirFromAToB) {
                    case UP -> {
                        if (Math.abs(a.maxY - (1.0 + b.minY)) > CONTACT_EPS) continue;
                        double ox = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                        double oz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                        total += ox * oz;
                    }
                    case DOWN -> {
                        if (Math.abs((1.0 + a.minY) - b.maxY) > CONTACT_EPS) continue;
                        double ox = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                        double oz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                        total += ox * oz;
                    }
                    case EAST -> {
                        if (Math.abs(a.maxX - (1.0 + b.minX)) > CONTACT_EPS) continue;
                        double oy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                        double oz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                        total += oy * oz;
                    }
                    case WEST -> {
                        if (Math.abs((1.0 + a.minX) - b.maxX) > CONTACT_EPS) continue;
                        double oy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                        double oz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                        total += oy * oz;
                    }
                    case SOUTH -> {
                        if (Math.abs(a.maxZ - (1.0 + b.minZ)) > CONTACT_EPS) continue;
                        double ox = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                        double oy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                        total += ox * oy;
                    }
                    case NORTH -> {
                        if (Math.abs((1.0 + a.minZ) - b.maxZ) > CONTACT_EPS) continue;
                        double ox = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                        double oy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                        total += ox * oy;
                    }
                }
            }
        }
        return Math.min(1.0, total);
    }

    /**
     * Validates an atomic component unit for occupancy, protected voids, valid registered Minecraft
     * shapes, real external physical attachment (top support, side attachment, or under-eave hanging),
     * and multi-voxel internal continuity.
     */
    public static PhysicalValidationResult validatePhysicalUnit(
            List<VoxelCandidate> unit,
            Map<Long, BlockState> roofStateByKey,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            boolean failOnSelfOverlap
    ) {
        if (unit == null || unit.isEmpty()) {
            return new PhysicalValidationResult("empty_unit", "NONE", 0.0, 0);
        }

        Map<Long, VoxelCandidate> unitByKey = new LinkedHashMap<>();
        Map<Long, BlockState> unitStateByKey = new LinkedHashMap<>();
        Map<Long, List<Box>> unitBoxesByKey = new LinkedHashMap<>();
        boolean anyNew = false;

        for (VoxelCandidate cv : unit) {
            if (!MassBooleanComposition.inPackRange3(cv.x(), cv.y(), cv.z())) {
                return new PhysicalValidationResult("out_of_pack_bounds", "NONE", 0.0, 0);
            }
            long key = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (unitByKey.containsKey(key)) continue;
            if (placed.containsKey(key)) {
                if (failOnSelfOverlap) {
                    return new PhysicalValidationResult("overlap_existing_component", "NONE", 0.0, 0);
                }
                continue;
            }
            anyNew = true;
            BlockPos pos = new BlockPos(cv.x(), cv.y(), cv.z());
            if (occupancy != null && occupancy.placeAt(pos) != null) {
                return new PhysicalValidationResult("blocked_by_occupied_structure", "NONE", 0.0, 0);
            }
            if (voids != null && voids.isProtected(cv.x(), cv.y(), cv.z())) {
                return new PhysicalValidationResult("blocked_by_protected_void", "NONE", 0.0, 0);
            }
            if (!RoofRidgeComponentContract.isRegisteredBlockState(cv.blockState())) {
                return new PhysicalValidationResult("invalid_block_state:" + cv.blockState(), "NONE", 0.0, 0);
            }
            BlockPatch probe = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(probe);
            if (st == null) {
                return new PhysicalValidationResult("invalid_block_state:" + cv.blockState(), "NONE", 0.0, 0);
            }
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) {
                return new PhysicalValidationResult("empty_outline_shape:" + cv.blockState(), "NONE", 0.0, 0);
            }
            unitByKey.put(key, cv);
            unitStateByKey.put(key, st);
            unitBoxesByKey.put(key, shape.getBoundingBoxes());
        }

        if (!anyNew) {
            return new PhysicalValidationResult("already_placed", "NONE", 0.0, 0);
        }

        // 1. Identify all voxels in the unit that have real positive-area physical contact with
        //    existing roof surface, existing host structure (occupancy), or already-committed voxels.
        Set<Long> anchored = new LinkedHashSet<>();
        double maxExternalContact = 0.0;
        String primaryMode = "NONE";
        boolean sawHalfBlockGapBelow = false;

        for (var entry : unitByKey.entrySet()) {
            long key = entry.getKey();
            VoxelCandidate cv = entry.getValue();
            List<Box> curBoxes = unitBoxesByKey.get(key);
            for (Direction dir : Direction.values()) {
                int nx = cv.x() + dir.getOffsetX();
                int ny = cv.y() + dir.getOffsetY();
                int nz = cv.z() + dir.getOffsetZ();
                if (!MassBooleanComposition.inPackRange3(nx, ny, nz)) continue;
                long nKey = MassBooleanComposition.pack3(nx, ny, nz);
                if (unitByKey.containsKey(nKey)) continue; // internal neighbor checked in step 2

                BlockState extState = lookupExternalState(nx, ny, nz, nKey, roofStateByKey, occupancy, placedStateByKey);
                if (extState == null) continue;
                List<Box> extBoxes = extState.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
                double area = faceContactArea(curBoxes, extBoxes, dir);
                if (area > CONTACT_EPS) {
                    anchored.add(key);
                    if (area > maxExternalContact) {
                        maxExternalContact = area;
                        primaryMode = switch (dir) {
                            case DOWN -> "TOP_SUPPORT";
                            case UP -> "UNDER_EAVE_HANG";
                            default -> "SIDE_ATTACH";
                        };
                    }
                } else if (dir == Direction.DOWN) {
                    sawHalfBlockGapBelow = true;
                }
            }
        }

        if (anchored.isEmpty()) {
            String reason = sawHalfBlockGapBelow
                    ? "half_block_unsupported_top"
                    : "unsupported_floating_unit";
            return new PhysicalValidationResult(reason, "NONE", 0.0, 0);
        }

        // 2. BFS internal continuity: every voxel in the unit must be reachable from the anchored
        //    set via positive-area 6-neighbor physical face contact (rejects stacked bottom-slab air gaps).
        if (anchored.size() < unitByKey.size()) {
            Set<Long> visited = new HashSet<>(anchored);
            ArrayDeque<Long> queue = new ArrayDeque<>(anchored);
            while (!queue.isEmpty()) {
                long curKey = queue.poll();
                VoxelCandidate cur = unitByKey.get(curKey);
                List<Box> curBoxes = unitBoxesByKey.get(curKey);
                for (Direction dir : Direction.values()) {
                    int nx = cur.x() + dir.getOffsetX();
                    int ny = cur.y() + dir.getOffsetY();
                    int nz = cur.z() + dir.getOffsetZ();
                    if (!MassBooleanComposition.inPackRange3(nx, ny, nz)) continue;
                    long nKey = MassBooleanComposition.pack3(nx, ny, nz);
                    if (!unitByKey.containsKey(nKey) || visited.contains(nKey)) continue;
                    double area = faceContactArea(curBoxes, unitBoxesByKey.get(nKey), dir);
                    if (area > CONTACT_EPS) {
                        visited.add(nKey);
                        queue.add(nKey);
                    }
                }
            }
            if (visited.size() < unitByKey.size()) {
                return new PhysicalValidationResult("internal_discontinuity_air_gap", primaryMode, maxExternalContact, anchored.size());
            }
        }

        return new PhysicalValidationResult(null, primaryMode, maxExternalContact, anchored.size());
    }

    private static BlockState lookupExternalState(
            int x, int y, int z, long key,
            Map<Long, BlockState> roofStateByKey,
            PatchOccupancyIndex occupancy,
            Map<Long, BlockState> placedStateByKey
    ) {
        if (placedStateByKey != null) {
            BlockState st = placedStateByKey.get(key);
            if (st != null) return st;
        }
        if (roofStateByKey != null) {
            BlockState st = roofStateByKey.get(key);
            if (st != null) return st;
        }
        if (occupancy != null) {
            var occ = occupancy.placeAt(new BlockPos(x, y, z));
            if (occ != null && occ.targetBlock() != null && !occ.targetBlock().isBlank()) {
                BlockState st = BlockPatchTargetResolver.resolve(
                        new BlockPatch(BlockPatch.PLACE, x, y, z, occ.targetBlock()));
                if (st != null && !st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) {
                    return st;
                }
            }
        }
        return null;
    }
}
