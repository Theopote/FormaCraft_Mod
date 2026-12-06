package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.ComponentFootprintMask;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.RoofTypeCatalog;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/** Checks actual occupied slope/eave cells and real Minecraft VoxelShape contact (B.3 + B.3.1). */
final class RoofSurfaceContinuityAudit {
    record AuditFinding(CapabilityGap gap, String reason, BlockPos column, BlockPos neighbor) {}

    static Optional<CapabilityGap> inspect(SemanticComponent semantic, List<BlockPatch> patches,
                                           BlockPos offset, Set<BlockPos> occluded) {
        return inspect(semantic, patches, patches, offset, occluded);
    }

    static Optional<CapabilityGap> inspect(SemanticComponent semantic, List<BlockPatch> slopePatches,
                                           List<BlockPatch> eavePatches,
                                           BlockPos offset, Set<BlockPos> occluded) {
        var findings = inspectAll(semantic, slopePatches, eavePatches, offset, occluded);
        return findings.isEmpty() ? Optional.empty() : Optional.of(findings.getFirst().gap());
    }

    /**
     * Collect ALL continuity findings across core footprint and roof-owned eaves so a single
     * soft-ignored composed-seam warning never hides a distant real break on the same roof (Task 6).
     */
    static List<AuditFinding> inspectAll(SemanticComponent semantic, List<BlockPatch> slopePatches,
                                         List<BlockPatch> eavePatches,
                                         BlockPos offset, Set<BlockPos> occluded) {
        var c = semantic.source();
        if (c == null || c.params() == null || c.dimensions() == null || c.relativePosition() == null) return List.of();
        String type = RoofTypeCatalog.extractExplicitType(c, c.params())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .orElse("");
        var kind = RoofTypeCatalog.parseExplicit(type).orElse(null);
        if (kind == null || kind == RoofTypeKind.FLAT || !isContinuityAudited(kind)) return List.of();
        if (com.formacraft.common.generation.component.util.RoofGeometryContract.doubleEave(
                com.formacraft.common.generation.component.util.RoofGeometryContract.effectiveParameters(c.params(), c.features()))
                && !kind.isProfiledGable() && kind != RoofTypeKind.BELLCAST_HIP) {
            return List.of();
        }
        List<AuditFinding> findings = new ArrayList<>();
        int width = c.dimensions().width(), depth = c.dimensions().depth();
        boolean coverage = requiresFullColumnCoverage(kind);
        var mask = ComponentFootprintMask.from(semantic, c.params(), width, depth);
        int base = c.relativePosition().y() + offset.getY();
        var columns = columnsFrom(slopePatches, base);
        Object cid = c.params().get("component_id");

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!mask.contains(x, z)) continue;
                var pos = new BlockPos(c.relativePosition().x() + offset.getX() + x, 0, c.relativePosition().z() + offset.getZ() + z);
                if (occluded.contains(pos)) continue;
                var ys = columns.get(pos);
                if (ys == null || ys.isEmpty()) {
                    if (coverage) findings.add(new AuditFinding(makeGap(cid, "missing_column", pos), "missing_column", pos, pos));
                    continue;
                }
                for (int[] delta : new int[][]{{1, 0}, {0, 1}}) {
                    if (!mask.contains(x + delta[0], z + delta[1])) continue;
                    var next = pos.add(delta[0], 0, delta[1]);
                    if (occluded.contains(next)) continue;
                    var other = columns.get(next);
                    if (other == null || other.isEmpty()) {
                        if (coverage) findings.add(new AuditFinding(makeGap(cid, "missing_column", next), "missing_column", next, pos));
                        continue;
                    }
                    if (!slopeRowsTouch(ys, other)) {
                        findings.add(new AuditFinding(makeGap(cid, "disconnected_slope_rows", pos), "disconnected_slope_rows", pos, next));
                    }
                }
            }
        }
        // Task 6: overhang / eave columns outside the core footprint (roof-owned voxels only).
        if (!kind.isDome() && kind != RoofTypeKind.ONION_DOME) {
            var eaveColumns = columnsFrom(eavePatches == null ? slopePatches : eavePatches, base);
            for (var entry : eaveColumns.entrySet()) {
                BlockPos col = entry.getKey();
                if (occluded.contains(col)) continue;
                for (int[] delta : new int[][]{{1, 0}, {0, 1}}) {
                    BlockPos next = col.add(delta[0], 0, delta[1]);
                    if (occluded.contains(next)) continue;
                    Set<Integer> other = eaveColumns.get(next);
                    if (other == null || other.isEmpty()) continue;
                    if (!slopeRowsTouch(entry.getValue(), other)) {
                        findings.add(new AuditFinding(makeGap(cid, "disconnected_eave_rows", col), "disconnected_eave_rows", col, next));
                    }
                }
            }
        }
        return findings;
    }

    /** Verify physical connection between {@code col} and {@code neighbor} in the final composed occupancy (Task 6). */
    static boolean composedColumnConnected(List<BlockPatch> finalResult, BlockPos col, BlockPos neighbor, int baseY) {
        if (finalResult == null || col == null || neighbor == null) return false;
        Set<Integer> ysA = new HashSet<>();
        Set<Integer> ysB = new HashSet<>();
        for (BlockPatch p : finalResult) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p) || p.dy() < baseY) continue;
            if (p.dx() == col.getX() && p.dz() == col.getZ()) ysA.add(p.dy());
            else if (p.dx() == neighbor.getX() && p.dz() == neighbor.getZ()) ysB.add(p.dy());
        }
        return !ysA.isEmpty() && !ysB.isEmpty() && slopeRowsTouch(ysA, ysB);
    }

    private static Map<BlockPos, Set<Integer>> columnsFrom(List<BlockPatch> patches, int baseY) {
        var columns = new HashMap<BlockPos, Set<Integer>>();
        if (patches == null) return columns;
        for (var p : patches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p) || p.dy() < baseY) continue;
            columns.computeIfAbsent(new BlockPos(p.dx(), 0, p.dz()), k -> new HashSet<>()).add(p.dy());
        }
        return columns;
    }

    /**
     * Multi-tier Minecraft BlockState / VoxelShape audit separating:
     * 1. BlockPos occupancy & 6-neighbor components
     * 2. Valid registered BlockStates
     * 3. Non-empty OutlineShape vs CollisionShape
     * 4. Positive-area shared face contact vs edge-only contact (Task 4 / Task 9).
     */
    public record VoxelShapeReport(
            int totalOccupied,
            int validBlockStates,
            int fullBlocks,
            int stairsBlocks,
            int bottomSlabs,
            int topSlabs,
            int emptyShapes,
            int emptyCollisionShapes,
            int adjacentPairs,
            int positiveAreaFaceContacts,
            int edgeOnlyContacts,
            int sixNeighborComponents
    ) {}

    public static VoxelShapeReport inspectVoxelShapes(List<BlockPatch> roofPatches) {
        int total = 0, valid = 0, full = 0, stairs = 0, bottomSlab = 0, topSlab = 0;
        int emptyOutline = 0, emptyCollision = 0;
        var stateByPos = new HashMap<BlockPos, BlockState>();
        for (var p : roofPatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            var pos = new BlockPos(p.dx(), p.dy(), p.dz());
            if (stateByPos.containsKey(pos)) continue;
            total++;
            var state = BlockPatchTargetResolver.resolve(p);
            if (state == null) {
                stateByPos.put(pos, null);
                continue;
            }
            valid++;
            stateByPos.put(pos, state);
            var outline = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            var collision = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (collision.isEmpty()) emptyCollision++;
            if (outline.isEmpty()) {
                emptyOutline++;
                continue;
            }
            var box = outline.getBoundingBox();
            if (state.getBlock() instanceof net.minecraft.block.StairsBlock) {
                stairs++;
            } else if (state.getBlock() instanceof net.minecraft.block.SlabBlock) {
                if (box.maxY <= 0.501) bottomSlab++;
                else if (box.minY >= 0.499) topSlab++;
                else full++;
            } else if (box.minY <= 0.001 && box.maxY >= 0.999) {
                full++;
            }
        }

        // Real VoxelShape face-contact analysis across all 6-neighbor adjacent pairs.
        int adjacentPairs = 0, positiveContacts = 0, edgeOnly = 0;
        Direction[] positiveDirs = {Direction.EAST, Direction.UP, Direction.SOUTH};
        for (var entry : stateByPos.entrySet()) {
            BlockPos posA = entry.getKey();
            BlockState stateA = entry.getValue();
            if (stateA == null) continue;
            List<Box> boxesA = stateA.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
            for (Direction dir : positiveDirs) {
                BlockPos posB = posA.offset(dir);
                BlockState stateB = stateByPos.get(posB);
                if (stateB == null) continue;
                adjacentPairs++;
                List<Box> boxesB = stateB.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
                if (sharedFaceArea(boxesA, boxesB, dir) > 1e-4) {
                    positiveContacts++;
                } else {
                    edgeOnly++;
                }
            }
        }

        int components = 0;
        var remaining = new HashSet<>(stateByPos.keySet());
        while (!remaining.isEmpty()) {
            components++;
            var q = new ArrayDeque<BlockPos>();
            var start = remaining.iterator().next();
            q.add(start);
            remaining.remove(start);
            while (!q.isEmpty()) {
                var cur = q.remove();
                for (var dir : Direction.values()) {
                    var nb = cur.offset(dir);
                    if (remaining.remove(nb)) q.add(nb);
                }
            }
        }
        return new VoxelShapeReport(total, valid, full, stairs, bottomSlab, topSlab,
                emptyOutline, emptyCollision, adjacentPairs, positiveContacts, edgeOnly, components);
    }

    /** Compute total 2D overlap area between VoxelShape box lists on the shared face in direction {@code dir}. */
    static double sharedFaceArea(List<Box> boxesA, List<Box> boxesB, Direction dir) {
        double area = 0.0;
        double eps = 1e-4;
        for (Box a : boxesA) {
            for (Box b : boxesB) {
                switch (dir) {
                    case EAST -> {
                        if (a.maxX >= 1.0 - eps && b.minX <= eps) {
                            double dy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                            double dz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                            area += dy * dz;
                        }
                    }
                    case SOUTH -> {
                        if (a.maxZ >= 1.0 - eps && b.minZ <= eps) {
                            double dx = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                            double dy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                            area += dx * dy;
                        }
                    }
                    case UP -> {
                        if (a.maxY >= 1.0 - eps && b.minY <= eps) {
                            double dx = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                            double dz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                            area += dx * dz;
                        }
                    }
                    default -> {}
                }
            }
        }
        return area;
    }

    /** True when any occupied Y in {@code a} is within 1 of any Y in {@code b}. */
    private static boolean slopeRowsTouch(Set<Integer> a, Set<Integer> b) {
        for (int ya : a) {
            for (int yb : b) {
                if (Math.abs(ya - yb) <= 1) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Types that enter this final surface continuity pass. */
    private static boolean isContinuityAudited(RoofTypeKind kind) {
        return kind == RoofTypeKind.GABLE
                || kind == RoofTypeKind.DOUBLE_GABLE
                || kind == RoofTypeKind.SHED
                || kind == RoofTypeKind.SAWTOOTH
                || kind.isProfiledGable()
                || kind == RoofTypeKind.BELLCAST_HIP
                || kind == RoofTypeKind.HIP
                || kind == RoofTypeKind.PYRAMID
                || kind == RoofTypeKind.MANSARD
                || kind == RoofTypeKind.GAMBREL
                || kind.isDome()
                || kind == RoofTypeKind.ONION_DOME;
    }

    /**
     * Full footprint column occupancy. Domes stay continuity-only so intentional oculus /
     * drum openings are not forced closed by this pass. PYRAMID added in B.3.1 (Task 6).
     */
    private static boolean requiresFullColumnCoverage(RoofTypeKind kind) {
        return kind == RoofTypeKind.SHED
                || kind == RoofTypeKind.SAWTOOTH
                || kind.isProfiledGable()
                || kind == RoofTypeKind.BELLCAST_HIP
                || kind == RoofTypeKind.HIP
                || kind == RoofTypeKind.PYRAMID
                || kind == RoofTypeKind.MANSARD
                || kind == RoofTypeKind.GAMBREL;
    }

    private static CapabilityGap makeGap(Object id, String reason, BlockPos pos) {
        return new CapabilityGap("E_ROOF_SURFACE_DISCONNECTED",
                "屋顶坡面不连续：id=" + id + " reason=" + reason + " column=" + pos.toShortString(),
                "components[]", List.of("补齐坡面竖向接缝，保持屋顶列之间实体连接"));
    }
}
