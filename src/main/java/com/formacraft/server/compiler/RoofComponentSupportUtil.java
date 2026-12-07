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
 * Shared physical attachment, support ownership, 6-neighbor contact area, and instance-integrity
 * validator (Phase 02.4.3-C.4.1 Task 1 / Phase 02.4.3-D.0 Task 0.2).
 *
 * <p>Explicitly separates four orthogonal checks:
 * <ol>
 *   <li><b>External Attachment</b>: positive 6-neighbor {@code VoxelShape} face contact ({@code > CONTACT_EPS})
 *       via top support, side attachment, or under-eave hanging.</li>
 *   <li><b>Support Ownership</b>: verifies the external support block belongs to the current roof,
 *       current host, or explicitly authorized participating sibling/shared structure — never an
 *       unrelated building or another roof's decorative component.</li>
 *   <li><b>Internal Connectivity</b>: checks both anchored reachability AND intrinsic internal component
 *       count of the unit itself.</li>
 *   <li><b>Instance Integrity</b>: detects duplicate-position conflicting BlockStates, occupancy
 *       overwrites, protected-void intrusions, and unregistered/empty shapes before any voxel commits.</li>
 * </ol>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofComponentSupportUtil {
    public static final double CONTACT_EPS = 1e-4;

    public record VoxelCandidate(int x, int y, int z, String blockState) {}

    /**
     * Explicit ownership boundary for external support lookups (Task 0.2).
     * When {@code allowedOwnerIds} is non-empty, occupancy blocks from unrelated roofs/masses
     * or foreign decorative writers ({@code ROOF_RIDGE_COMPONENT} / {@code ROOF_TOPOLOGY_COMPONENT})
     * are rejected as false support.
     */
    public record SupportOwnershipScope(
            String roofId,
            String hostId,
            Set<String> allowedOwnerIds
    ) {
        public static final SupportOwnershipScope UNRESTRICTED = new SupportOwnershipScope(null, null, Set.of());

        public SupportOwnershipScope {
            allowedOwnerIds = allowedOwnerIds == null ? Set.of() : Set.copyOf(allowedOwnerIds);
        }

        public boolean isRestricted() {
            return (roofId != null && !roofId.isBlank())
                    || (hostId != null && !hostId.isBlank())
                    || !allowedOwnerIds.isEmpty();
        }

        public boolean allows(PatchOccupancyIndex.PlaceRecord rec) {
            if (rec == null) return false;
            String wt = rec.writerType() == null ? "" : rec.writerType();
            String ownerId = rec.owner() == null ? null : ComponentPlanTypes.paramIdentity(rec.owner());
            String ownerHost = (rec.owner() == null || rec.owner().params() == null)
                    ? null : stringParam(rec.owner().params(), "host_id");
            // Never allow decorative ridge/topology components from a DIFFERENT roof to serve as physical support!
            if (RoofRidgeComponentExecutor.WRITER_TYPE.equals(wt) || RoofTopologyComponentExecutor.WRITER_TYPE.equals(wt)) {
                if (roofId == null || roofId.isBlank()) return false;
                if (ownerId != null && (ownerId.equalsIgnoreCase(roofId)
                        || ownerId.equalsIgnoreCase(roofId + "#ridge")
                        || ownerId.equalsIgnoreCase(roofId + "#topo_comp"))) {
                    return true;
                }
                return false;
            }
            if (!isRestricted()) return true;
            if (ownerId != null && !ownerId.isBlank()) {
                if (roofId != null && ownerId.equalsIgnoreCase(roofId)) return true;
                if (hostId != null && !hostId.isBlank() && ownerId.equalsIgnoreCase(hostId)) return true;
                for (String a : allowedOwnerIds) {
                    if (a != null && ownerId.equalsIgnoreCase(a)) return true;
                }
            }
            if (ownerHost != null && !ownerHost.isBlank() && hostId != null && !hostId.isBlank()
                    && ownerHost.equalsIgnoreCase(hostId)) {
                // Phase D.1 Task 0.2: Allow same-host structural elements (walls/floors/columns/mass),
                // NEVER a different sibling ROOF unless explicitly authorized in allowedOwnerIds (composite peer).
                if (wt.startsWith("ROOF")) {
                    return false;
                }
                return true;
            }
            return false;
        }

        private static String stringParam(Map<String, Object> params, String key) {
            Object v = params.get(key);
            return v == null ? null : String.valueOf(v).trim();
        }
    }

    public record PhysicalValidationResult(
            String failureReason,
            String attachmentMode,
            double maxExternalContactArea,
            int anchoredVoxelCount,
            int intrinsicComponentCount,
            boolean ownershipVerified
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

    public static PhysicalValidationResult validatePhysicalUnit(
            List<VoxelCandidate> unit,
            Map<Long, BlockState> roofStateByKey,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            boolean failOnSelfOverlap
    ) {
        return validatePhysicalUnit(unit, roofStateByKey, occupancy, voids, placed, placedStateByKey,
                failOnSelfOverlap, SupportOwnershipScope.UNRESTRICTED);
    }

    public static PhysicalValidationResult validatePhysicalUnit(
            List<VoxelCandidate> unit,
            Map<Long, BlockState> roofStateByKey,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            boolean failOnSelfOverlap,
            SupportOwnershipScope ownershipScope
    ) {
        if (unit == null || unit.isEmpty()) {
            return new PhysicalValidationResult("empty_unit", "NONE", 0.0, 0, 0, false);
        }
        SupportOwnershipScope scope = ownershipScope == null ? SupportOwnershipScope.UNRESTRICTED : ownershipScope;

        Map<Long, VoxelCandidate> unitByKey = new LinkedHashMap<>();
        Map<Long, BlockState> unitStateByKey = new LinkedHashMap<>();
        Map<Long, List<Box>> unitBoxesByKey = new LinkedHashMap<>();
        boolean anyNew = false;

        for (VoxelCandidate cv : unit) {
            if (!MassBooleanComposition.inPackRange3(cv.x(), cv.y(), cv.z())) {
                return new PhysicalValidationResult("out_of_pack_bounds", "NONE", 0.0, 0, 0, false);
            }
            long key = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            VoxelCandidate existingInUnit = unitByKey.get(key);
            if (existingInUnit != null) {
                if (!Objects.equals(existingInUnit.blockState(), cv.blockState())) {
                    return new PhysicalValidationResult("duplicate_position_state_conflict", "NONE", 0.0, 0, 0, false);
                }
                continue;
            }
            if (placed.containsKey(key)) {
                if (failOnSelfOverlap) {
                    return new PhysicalValidationResult("overlap_existing_component", "NONE", 0.0, 0, 0, false);
                }
                continue;
            }
            anyNew = true;
            BlockPos pos = new BlockPos(cv.x(), cv.y(), cv.z());
            if (occupancy != null && occupancy.placeAt(pos) != null) {
                return new PhysicalValidationResult("blocked_by_occupied_structure", "NONE", 0.0, 0, 0, false);
            }
            if (voids != null && voids.isProtected(cv.x(), cv.y(), cv.z())) {
                return new PhysicalValidationResult("blocked_by_protected_void", "NONE", 0.0, 0, 0, false);
            }
            if (!RoofRidgeComponentContract.isRegisteredBlockState(cv.blockState())) {
                return new PhysicalValidationResult("invalid_block_state:" + cv.blockState(), "NONE", 0.0, 0, 0, false);
            }
            BlockPatch probe = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(probe);
            if (st == null) {
                return new PhysicalValidationResult("invalid_block_state:" + cv.blockState(), "NONE", 0.0, 0, 0, false);
            }
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) {
                return new PhysicalValidationResult("empty_outline_shape:" + cv.blockState(), "NONE", 0.0, 0, 0, false);
            }
            unitByKey.put(key, cv);
            unitStateByKey.put(key, st);
            unitBoxesByKey.put(key, shape.getBoundingBoxes());
        }

        if (!anyNew) {
            return new PhysicalValidationResult("already_placed", "NONE", 0.0, 0, 0, true);
        }

        // 1. External Attachment + Support Ownership verification.
        Set<Long> anchored = new LinkedHashSet<>();
        double maxExternalContact = 0.0;
        String primaryMode = "NONE";
        boolean sawHalfBlockGapBelow = false;
        boolean sawForeignSupportOnly = false;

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
                if (unitByKey.containsKey(nKey)) continue;

                ExternalLookup ext = lookupExternalState(nx, ny, nz, nKey, roofStateByKey, occupancy, placedStateByKey, scope);
                if (ext.foreignRejected()) {
                    sawForeignSupportOnly = true;
                    continue;
                }
                if (ext.state() == null) continue;
                List<Box> extBoxes = ext.state().getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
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

        int intrinsicComponents = countIntrinsicComponents(unitByKey, unitBoxesByKey);
        if (anchored.isEmpty()) {
            String reason = sawForeignSupportOnly
                    ? "foreign_support_owner_rejected"
                    : (sawHalfBlockGapBelow ? "half_block_unsupported_top" : "unsupported_floating_unit");
            return new PhysicalValidationResult(reason, "NONE", 0.0, 0, intrinsicComponents, !sawForeignSupportOnly);
        }

        // 2. Reachability from externally-anchored voxels via positive-area internal face contact.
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
                return new PhysicalValidationResult(
                        "internal_discontinuity_air_gap", primaryMode, maxExternalContact,
                        anchored.size(), intrinsicComponents, true);
            }
        }

        return new PhysicalValidationResult(null, primaryMode, maxExternalContact,
                anchored.size(), intrinsicComponents, true);
    }

    /** Counts intrinsic connected components of the unit itself (independent of external anchors). */
    private static int countIntrinsicComponents(
            Map<Long, VoxelCandidate> unitByKey,
            Map<Long, List<Box>> unitBoxesByKey
    ) {
        Set<Long> seen = new HashSet<>();
        int comps = 0;
        for (long startKey : unitByKey.keySet()) {
            if (!seen.add(startKey)) continue;
            comps++;
            ArrayDeque<Long> q = new ArrayDeque<>();
            q.add(startKey);
            while (!q.isEmpty()) {
                long k = q.poll();
                VoxelCandidate cur = unitByKey.get(k);
                List<Box> curBoxes = unitBoxesByKey.get(k);
                for (Direction dir : Direction.values()) {
                    int nx = cur.x() + dir.getOffsetX();
                    int ny = cur.y() + dir.getOffsetY();
                    int nz = cur.z() + dir.getOffsetZ();
                    if (!MassBooleanComposition.inPackRange3(nx, ny, nz)) continue;
                    long nk = MassBooleanComposition.pack3(nx, ny, nz);
                    if (!unitByKey.containsKey(nk) || seen.contains(nk)) continue;
                    if (faceContactArea(curBoxes, unitBoxesByKey.get(nk), dir) > CONTACT_EPS) {
                        seen.add(nk);
                        q.add(nk);
                    }
                }
            }
        }
        return comps;
    }

    private record ExternalLookup(BlockState state, boolean foreignRejected) {}

    private static ExternalLookup lookupExternalState(
            int x, int y, int z, long key,
            Map<Long, BlockState> roofStateByKey,
            PatchOccupancyIndex occupancy,
            Map<Long, BlockState> placedStateByKey,
            SupportOwnershipScope scope
    ) {
        if (placedStateByKey != null) {
            BlockState st = placedStateByKey.get(key);
            if (st != null) return new ExternalLookup(st, false);
        }
        if (roofStateByKey != null) {
            BlockState st = roofStateByKey.get(key);
            if (st != null) return new ExternalLookup(st, false);
        }
        if (occupancy != null) {
            var occ = occupancy.placeAt(new BlockPos(x, y, z));
            if (occ != null && occ.targetBlock() != null && !occ.targetBlock().isBlank()) {
                if (!scope.allows(occ)) {
                    return new ExternalLookup(null, true);
                }
                BlockState st = BlockPatchTargetResolver.resolve(
                        new BlockPatch(BlockPatch.PLACE, x, y, z, occ.targetBlock()));
                if (st != null && !st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) {
                    return new ExternalLookup(st, false);
                }
            }
        }
        return new ExternalLookup(null, false);
    }
}
