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
public final class RoofSurfaceContinuityAudit {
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

    static List<AuditFinding> inspectAll(SemanticComponent semantic, List<BlockPatch> slopePatches,
                                         List<BlockPatch> eavePatches,
                                         BlockPos offset, Set<BlockPos> occluded) {
        return inspectAll(semantic, slopePatches, eavePatches, offset, occluded, null);
    }

    /**
     * Collect ALL continuity findings across the actual expected roof domain
     * {@code D_expected = D_roof - D_authorized_exclusions} and roof-owned eaves (B.3.1 Task 6 + C.0 Task 0.4).
     * When {@code expectedColumnsPlan} is provided (from RoofFoundationEmitSupport), only columns
     * inside {@code expectedColumnsPlan} are required; legitimate L-cutouts / courtyard openings
     * outside {@code expectedColumnsPlan} are excluded while true interior holes always hard-fail.
     */
    static List<AuditFinding> inspectAll(SemanticComponent semantic, List<BlockPatch> slopePatches,
                                         List<BlockPatch> eavePatches,
                                         BlockPos offset, Set<BlockPos> occluded,
                                         Set<Long> expectedColumnsPlan) {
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
                var pos = new BlockPos(c.relativePosition().x() + offset.getX() + x, 0, c.relativePosition().z() + offset.getZ() + z);
                if (!inExpectedDomain(mask, expectedColumnsPlan, x, z, pos)) continue;
                if (occluded.contains(pos)) continue;
                var ys = columns.get(pos);
                if (ys == null || ys.isEmpty()) {
                    if (coverage) findings.add(new AuditFinding(makeGap(cid, "missing_column", pos), "missing_column", pos, pos));
                    continue;
                }
                for (int[] delta : new int[][]{{1, 0}, {0, 1}}) {
                    var next = pos.add(delta[0], 0, delta[1]);
                    if (!inExpectedDomain(mask, expectedColumnsPlan, x + delta[0], z + delta[1], next)) continue;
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
        // Task 6 (B.3.1 + C.2.1): overhang / eave columns outside the core footprint (roof-owned voxels only).
        if (!kind.isDome() && kind != RoofTypeKind.ONION_DOME) {
            var eaveColumns = columnsFrom(eavePatches == null ? slopePatches : eavePatches, base);
            // C.2.1 Task 6: Expected outer eave coverage check for rectangular GABLE/HIP/PYRAMID with explicit overhang.
            int explicitOverhang = com.formacraft.common.generation.component.util.ComponentParamParsers
                    .intParam(c.params(), com.formacraft.common.generation.component.util.ComponentParamParsers.keysFor("overhang"));
            if (explicitOverhang > 0 && expectedColumnsPlan == null && isFullMask(mask, width, depth)
                    && (kind == RoofTypeKind.GABLE || kind == RoofTypeKind.HIP || kind == RoofTypeKind.PYRAMID)) {
                int rx = c.relativePosition().x() + offset.getX();
                int rz = c.relativePosition().z() + offset.getZ();
                for (int x = -explicitOverhang; x < width + explicitOverhang; x++) {
                    for (int z = -explicitOverhang; z < depth + explicitOverhang; z++) {
                        if (x >= 0 && x < width && z >= 0 && z < depth) continue;
                        BlockPos eavePos = new BlockPos(rx + x, 0, rz + z);
                        if (occluded.contains(eavePos)) continue;
                        Set<Integer> ys = eaveColumns.get(eavePos);
                        if (ys == null || ys.isEmpty()) {
                            findings.add(new AuditFinding(makeGap(cid, "missing_eave_column", eavePos),
                                    "missing_eave_column", eavePos, eavePos));
                        }
                    }
                }
            }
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

    private static boolean isFullMask(ComponentFootprintMask mask, int width, int depth) {
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!mask.contains(x, z)) return false;
            }
        }
        return true;
    }

    private static boolean inExpectedDomain(ComponentFootprintMask mask, Set<Long> expectedColumnsPlan,
                                            int localX, int localZ, BlockPos worldXz) {
        if (!mask.contains(localX, localZ)) return false;
        if (expectedColumnsPlan != null) {
            return expectedColumnsPlan.contains(
                    com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(worldXz.getX(), worldXz.getZ()));
        }
        return true;
    }

    /**
     * Verify physical connection between {@code col} and {@code neighbor} in the final composed occupancy (C.0 Task 0.3).
     * Requires verified PatchOccupancyIndex ownership (rejects missing ownership, decor, entrance, postprocess,
     * and non-participating foreign host blocks) and checks real Minecraft VoxelShape contact when at equal Y.
     */
    static boolean composedColumnConnected(List<BlockPatch> finalResult, BlockPos col, BlockPos neighbor, int baseY,
                                           PatchOccupancyIndex auditOccupancy, String roofIdentity, String roofHost) {
        if (finalResult == null || col == null || neighbor == null || auditOccupancy == null) return false;
        int dx = neighbor.getX() - col.getX();
        int dz = neighbor.getZ() - col.getZ();
        Direction dir = dx == 1 ? Direction.EAST : dx == -1 ? Direction.WEST
                : dz == 1 ? Direction.SOUTH : dz == -1 ? Direction.NORTH : null;
        if (dir == null) return false;

        Map<Integer, BlockState> statesA = new HashMap<>();
        Map<Integer, BlockState> statesB = new HashMap<>();
        for (BlockPatch p : finalResult) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p) || p.dy() < baseY) continue;
            boolean isA = p.dx() == col.getX() && p.dz() == col.getZ();
            boolean isB = p.dx() == neighbor.getX() && p.dz() == neighbor.getZ();
            if (!isA && !isB) continue;
            var rec = auditOccupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
            if (!isAuthorizedComposedParticipant(rec, roofIdentity, roofHost)) continue;
            BlockState st = BlockPatchTargetResolver.resolve(p);
            if (st == null || st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) continue;
            if (isA) statesA.put(p.dy(), st);
            else statesB.put(p.dy(), st);
        }
        if (statesA.isEmpty() || statesB.isEmpty()) return false;
        for (var eA : statesA.entrySet()) {
            int yA = eA.getKey();
            List<Box> boxesA = eA.getValue().getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
            for (var eB : statesB.entrySet()) {
                int yB = eB.getKey();
                if (yA == yB) {
                    List<Box> boxesB = eB.getValue().getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
                    Direction positiveDir = (dir == Direction.WEST) ? Direction.EAST
                            : (dir == Direction.NORTH) ? Direction.SOUTH : dir;
                    double area = (dir == Direction.WEST || dir == Direction.NORTH)
                            ? sharedFaceArea(boxesB, boxesA, positiveDir)
                            : sharedFaceArea(boxesA, boxesB, positiveDir);
                    if (area > 1e-4) return true;
                }
                // C.2.1 Task 6: Do NOT pass diagonal diff-Y (|yA - yB| == 1) blocks as face-connected;
                // two diagonally offset blocks share at most a 1D edge with zero face area. A true
                // composed seam bridge must provide an equal-Y authorized voxel with positive sharedFaceArea.
            }
        }
        return false;
    }

    private static boolean isAuthorizedComposedParticipant(
            PatchOccupancyIndex.PlaceRecord rec, String roofIdentity, String roofHost) {
        if (rec == null || rec.owner() == null) return false;
        String writer = rec.writerType() == null ? "" : rec.writerType().toUpperCase(Locale.ROOT);
        if (writer.contains("DECOR") || writer.contains("ENTRANCE") || writer.contains("POSTPROCESS")
                || writer.contains("FURNITURE") || writer.contains("CHIMNEY") || writer.contains("WINDOW")
                || writer.equals("ROOF_RIDGE_COMPONENT")
                || writer.equals("ROOF_TOPOLOGY_COMPONENT")) {
            return false;
        }
        var ownerParams = rec.owner().params();
        String ownerId = ownerParams == null ? null : ComponentPlanTypes.getParamString(ownerParams, "component_id");
        String ownerHost = ownerParams == null ? null : ComponentPlanTypes.getParamString(ownerParams, "host_id");
        if (writer.startsWith("ROOF")) {
            // C.2 Task 0.5: sibling ROOF must be this roof, same host, or a verified composed sibling group member.
            if (roofIdentity != null && roofIdentity.equalsIgnoreCase(ownerId)) return true;
            if (roofHost != null && (roofHost.equalsIgnoreCase(ownerId) || roofHost.equalsIgnoreCase(ownerHost))) return true;
            return com.formacraft.common.generation.component.util.RoofCompositionAudit
                    .areComposedSiblings(roofIdentity, ownerId);
        }
        if (ownerParams == null) return false;
        return (roofHost != null && (roofHost.equals(ownerId) || roofHost.equals(ownerHost)))
                || (roofIdentity != null && roofIdentity.equals(ownerId));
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
     * 4. Positive-area shared face contact vs edge/point-only contact vs fully separated pairs,
     *    and physical face-connected components (B.3.1 Task 4 + C.0 Task 0.2).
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
            int separatedAdjacentPairs,
            int sixNeighborComponents,
            int physicalFaceComponents
    ) {}

    public static VoxelShapeReport inspectVoxelShapes(List<BlockPatch> roofPatches) {
        int total = 0, valid = 0, full = 0, stairs = 0, bottomSlab = 0, topSlab = 0;
        int emptyOutline = 0, emptyCollision = 0;
        var stateByPos = new HashMap<BlockPos, BlockState>();
        var boxesByPos = new HashMap<BlockPos, List<Box>>();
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
                boxesByPos.put(pos, List.of());
                continue;
            }
            boxesByPos.put(pos, outline.getBoundingBoxes());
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
        int adjacentPairs = 0, positiveContacts = 0, edgeOnly = 0, separated = 0;
        var faceAdj = new HashMap<BlockPos, List<BlockPos>>();
        Direction[] positiveDirs = {Direction.EAST, Direction.UP, Direction.SOUTH};
        for (var entry : stateByPos.entrySet()) {
            BlockPos posA = entry.getKey();
            List<Box> boxesA = boxesByPos.get(posA);
            if (boxesA == null) continue;
            for (Direction dir : positiveDirs) {
                BlockPos posB = posA.offset(dir);
                List<Box> boxesB = boxesByPos.get(posB);
                if (boxesB == null) continue;
                adjacentPairs++;
                if (sharedFaceArea(boxesA, boxesB, dir) > 1e-4) {
                    positiveContacts++;
                    faceAdj.computeIfAbsent(posA, k -> new ArrayList<>()).add(posB);
                    faceAdj.computeIfAbsent(posB, k -> new ArrayList<>()).add(posA);
                } else if (touchesEdgeOrPoint(boxesA, boxesB, dir)) {
                    edgeOnly++;
                } else {
                    separated++;
                }
            }
        }

        int sixComponents = 0;
        var remaining = new HashSet<>(stateByPos.keySet());
        while (!remaining.isEmpty()) {
            sixComponents++;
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

        int physicalComponents = 0;
        var remainingPhys = new HashSet<>(stateByPos.keySet());
        while (!remainingPhys.isEmpty()) {
            physicalComponents++;
            var q = new ArrayDeque<BlockPos>();
            var start = remainingPhys.iterator().next();
            q.add(start);
            remainingPhys.remove(start);
            while (!q.isEmpty()) {
                var cur = q.remove();
                for (var nb : faceAdj.getOrDefault(cur, List.of())) {
                    if (remainingPhys.remove(nb)) q.add(nb);
                }
            }
        }
        return new VoxelShapeReport(total, valid, full, stairs, bottomSlab, topSlab,
                emptyOutline, emptyCollision, adjacentPairs, positiveContacts, edgeOnly, separated,
                sixComponents, physicalComponents);
    }

    /** True when two adjacent shapes share at least a boundary edge or point (zero area) in direction {@code dir}. */
    static boolean touchesEdgeOrPoint(List<Box> boxesA, List<Box> boxesB, Direction dir) {
        double eps = 1e-4;
        for (Box a : boxesA) {
            for (Box b : boxesB) {
                switch (dir) {
                    case EAST -> {
                        if (a.maxX >= 1.0 - eps && b.minX <= eps
                                && Math.max(a.minY, b.minY) <= Math.min(a.maxY, b.maxY) + eps
                                && Math.max(a.minZ, b.minZ) <= Math.min(a.maxZ, b.maxZ) + eps) return true;
                    }
                    case SOUTH -> {
                        if (a.maxZ >= 1.0 - eps && b.minZ <= eps
                                && Math.max(a.minX, b.minX) <= Math.min(a.maxX, b.maxX) + eps
                                && Math.max(a.minY, b.minY) <= Math.min(a.maxY, b.maxY) + eps) return true;
                    }
                    case UP -> {
                        if (a.maxY >= 1.0 - eps && b.minY <= eps
                                && Math.max(a.minX, b.minX) <= Math.min(a.maxX, b.maxX) + eps
                                && Math.max(a.minZ, b.minZ) <= Math.min(a.maxZ, b.maxZ) + eps) return true;
                    }
                    default -> {}
                }
            }
        }
        return false;
    }

    /** Compute total 2D overlap area between VoxelShape box lists on the shared face in direction {@code dir}. */
    public static double sharedFaceArea(List<Box> boxesA, List<Box> boxesB, Direction dir) {
        return com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.sharedFaceArea(boxesA, boxesB, dir);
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
