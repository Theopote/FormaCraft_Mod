package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.impl.RoofGenerator;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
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
    record AuditFinding(CapabilityGap gap, String reason, BlockPos column, BlockPos neighbor, Integer contactY) {
        AuditFinding(CapabilityGap gap, String reason, BlockPos column, BlockPos neighbor) {
            this(gap, reason, column, neighbor, null);
        }
    }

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
        if (kind == null || kind == RoofTypeKind.FLAT) return List.of();
        if (kind == RoofTypeKind.HIP || kind == RoofTypeKind.GABLE || kind == RoofTypeKind.DOUBLE_GABLE
                || kind == RoofTypeKind.XIESHAN || kind == RoofTypeKind.XUANSHAN) {
            var params = RoofGeometryContract.effectiveParameters(c.params(), c.features());
            if (RoofGeometryContract.doubleEave(params)) {
                return inspectDoubleEave(semantic.withMergedParams(params), kind, params,
                        eavePatches == null ? slopePatches : eavePatches, offset, occluded, expectedColumnsPlan);
            }
        }
        if (!isContinuityAudited(kind)) return List.of();
        List<AuditFinding> findings = new ArrayList<>();
        int width = c.dimensions().width(), depth = c.dimensions().depth();
        boolean physical = checksPitchedFaces(kind);
        boolean coverage = physical || requiresFullColumnCoverage(kind);
        var mask = ComponentFootprintMask.from(semantic, c.params(), width, depth);
        int base = c.relativePosition().y() + offset.getY();
        var owned = eavePatches == null ? slopePatches : eavePatches;
        var cells = physical ? finalCells(owned,base) : Map.<BlockPos,BlockPatch>of();
        // A solved valley may transfer a complete column to another roof on the same host.
        // Use the compiler's authorized joins for coverage, and roof-owned cells for shape checks.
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
                    if (other == null || other.isEmpty()) continue; // checked once at its own column
                    if (!slopeRowsTouch(ys, other)) {
                        findings.add(new AuditFinding(makeGap(cid, "disconnected_slope_rows", pos), "disconnected_slope_rows", pos, next));
                    }
                }
            }
        }
        // Task 6 (B.3.1 + C.2.1): overhang / eave columns outside the core footprint (roof-owned voxels only).
        if (!kind.isDome() && kind != RoofTypeKind.ONION_DOME) {
            var eaveColumns = owned == slopePatches ? columns : columnsFrom(owned,base);
            var shapes = new HashMap<String,List<Box>>();
            // C.2.1 Task 6: Expected outer eave coverage check for rectangular GABLE/HIP/PYRAMID with explicit overhang.
            int explicitOverhang = com.formacraft.common.generation.component.util.ComponentParamParsers
                    .intParam(c.params(), com.formacraft.common.generation.component.util.ComponentParamParsers.keysFor("overhang"));
            if (explicitOverhang > 0 && expectedColumnsPlan == null && isFullMask(mask, width, depth)
                    && (physical || kind == RoofTypeKind.PYRAMID)) {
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
                int top = physical ? Collections.max(entry.getValue()) : base;
                if (physical) {
                    for (int y : entry.getValue()) {
                        if (y == top || !entry.getValue().contains(y+1)) continue;
                        if (!hasContact(cells,shapes,col.up(y),Direction.UP)) {
                            String reason = "detached_roof_course";
                            findings.add(new AuditFinding(makeGap(cid,reason,col),reason,col,col,y));
                            break;
                        }
                    }
                }
                for (var dir : List.of(Direction.EAST, Direction.SOUTH)) {
                    BlockPos next = col.offset(dir);
                    if (occluded.contains(next)) continue;
                    Set<Integer> other = eaveColumns.get(next);
                    if (other == null || other.isEmpty()) continue;
                    if (physical && slopeRowsTouch(entry.getValue(), other)) {
                        if (excluded(col,occluded,expectedColumnsPlan) || excluded(next,occluded,expectedColumnsPlan)) continue;
                        int y = Math.min(top, Collections.max(other));
                        if (!hasContact(cells,shapes,col.up(y),dir)) {
                            String reason = "detached_slope_face";
                            findings.add(new AuditFinding(makeGap(cid,reason,col),reason,col,next,y));
                        }
                        continue;
                    }
                    if (!slopeRowsTouch(entry.getValue(), other)) {
                        findings.add(new AuditFinding(makeGap(cid, "disconnected_eave_rows", col), "disconnected_eave_rows", col, next));
                    }
                }
            }
        }
        return findings;
    }

    private static boolean checksPitchedFaces(RoofTypeKind kind) {
        return switch (kind) {
            case GABLE, DOUBLE_GABLE, HIP, XIESHAN, XUANSHAN, CROSS_GABLE -> true;
            default -> false;
        };
    }

    private static boolean excluded(BlockPos column, Set<BlockPos> occluded, Set<Long> expected) {
        return occluded.contains(column) || (expected != null
                && !expected.contains(MassBooleanComposition.pack2(column.getX(),column.getZ())));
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
        return composedColumnConnected(finalResult,col,neighbor,baseY,auditOccupancy,roofIdentity,roofHost,null);
    }

    static boolean composedColumnConnected(List<BlockPatch> finalResult, BlockPos col, BlockPos neighbor, int baseY,
                                           PatchOccupancyIndex auditOccupancy, String roofIdentity, String roofHost,
                                           Integer contactY) {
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
            if (contactY != null && p.dy() != contactY) continue;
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

    static boolean isAuthorizedComposedParticipant(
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

    private static Map<BlockPos,BlockPatch> finalCells(List<BlockPatch> patches, int baseY) {
        var cells = new HashMap<BlockPos,BlockPatch>();
        if (patches == null) return cells;
        for (var p : patches) {
            if (p == null || p.dy() < baseY) continue;
            var pos = new BlockPos(p.dx(),p.dy(),p.dz());
            if (GeneratedSurfaceCapture.occupied(p)) cells.put(pos,p);
            else cells.remove(pos);
        }
        return cells;
    }

    private static Map<BlockPos, Set<Integer>> columnsFrom(Collection<BlockPatch> patches, int baseY) {
        var columns = new HashMap<BlockPos, Set<Integer>>();
        if (patches == null) return columns;
        for (var p : patches) {
            if (p == null || p.dy() < baseY) continue;
            var column = new BlockPos(p.dx(), 0, p.dz());
            if (GeneratedSurfaceCapture.occupied(p)) {
                columns.computeIfAbsent(column, k -> new HashSet<>()).add(p.dy());
            } else {
                var ys = columns.get(column);
                if (ys != null && ys.remove(p.dy()) && ys.isEmpty()) columns.remove(column);
            }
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
        for (var entry : finalCells(roofPatches,Integer.MIN_VALUE).entrySet()) {
            var p = entry.getValue();
            var pos = entry.getKey();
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
        if (dir.getDirection() == Direction.AxisDirection.NEGATIVE)
            return touchesEdgeOrPoint(boxesB, boxesA, dir.getOpposite());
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

    /** Check only roof-owned cells: a wall or secondary writer cannot replace an eave seat. */
    private static List<AuditFinding> inspectDoubleEave(SemanticComponent semantic, RoofTypeKind kind,
            Map<String,Object> params, List<BlockPatch> patches, BlockPos offset, Set<BlockPos> occluded,
            Set<Long> expected) {
        var c = semantic.source();
        var rp = ComponentFootprintUtil.resolveLegacyCornerOrigin(c);
        var layout = RoofGenerator.doubleEaveLayout(semantic,kind,params);
        int inset = layout.inset(), hang = layout.overhang();
        int base = rp.y()+offset.getY();
        int mid = base+layout.height()-layout.upperHeight()-1;
        var cid = params.get("component_id");
        if (inset<1 || mid<base || (long)layout.width()*layout.depth()>250_000L) {
            var pos = new BlockPos(rp.x()+offset.getX(),0,rp.z()+offset.getZ());
            return List.of(new AuditFinding(makeGap(cid,"invalid_eave_dimensions",pos),"invalid_eave_dimensions",pos,pos));
        }
        var mask = ComponentFootprintMask.from(semantic,params,c.dimensions().width(),c.dimensions().depth());
        var levels = RoofGenerator.skirtLevels(semantic,inset,base,mid);
        var cells = finalCells(patches,base);
        var columns = columnsFrom(cells.values(),base);
        var shapes = new HashMap<String,List<Box>>();
        var lip = new HashSet<BlockPos>();
        var seats = new ArrayList<BlockPos>();
        var upperTops = new LinkedHashMap<BlockPos,Integer>();
        var findings = new ArrayList<AuditFinding>();
        boolean completeUpper = mask.isFullyRectangular();
        boolean upperRises = false;
        for (int x=0;x<layout.width();x++) for (int z=0;z<layout.depth();z++) {
            var pos = new BlockPos(rp.x()+offset.getX()+x-hang,0,rp.z()+offset.getZ()+z-hang);
            int ring = Math.min(Math.min(x,layout.width()-1-x),Math.min(z,layout.depth()-1-z));
            if (occluded.contains(pos) || !mask.shouldPlaceRoof(x-hang,z-hang,hang)
                    || (expected!=null && !expected.contains(MassBooleanComposition.pack2(pos.getX(),pos.getZ())))) {
                if (ring>=inset) completeUpper = false;
                continue;
            }
            var ys = columns.getOrDefault(pos,Set.of());
            if (ring>=inset && !ys.isEmpty() && Collections.max(ys)>mid+1) upperRises = true;
            String reason = tierDefect(ys,ring,inset,levels,base,mid,base+layout.height()-1);
            if (reason == null && ys.size()>1) {
                int top = Collections.max(ys);
                for (int y : ys) {
                    if (y == top) continue;
                    var lower = pos.up(y);
                    if (!hasContact(cells,shapes,lower,Direction.UP)) {
                        reason = ring==inset && y==mid ? "detached_upper_seat" : "detached_roof_course";
                        break;
                    }
                }
            }
            if (reason!=null) {
                findings.add(new AuditFinding(makeGap(cid,reason,pos),reason,pos,pos));
                continue;
            }
            if (ring>=inset) upperTops.put(pos,Collections.max(ys));
            if (ring==inset-1) lip.add(pos);
            else if (ring==inset) seats.add(pos);
        }
        // The backing of each higher row must meet the lower row at its surface height.
        for (var entry : upperTops.entrySet()) {
            var low = entry.getKey();
            int y = entry.getValue();
            for (var dir : Direction.Type.HORIZONTAL) {
                var high = low.offset(dir);
                if (upperTops.getOrDefault(high,y)<=y || hasContact(cells,shapes,low.up(y),dir)) continue;
                String reason = "detached_upper_slope";
                findings.add(new AuditFinding(makeGap(cid,reason,high),reason,high,low));
            }
        }
        // Only test pairs in the retained domain. A clipped lip is not a broken joint.
        for (var seat : seats) for (var dir : Direction.Type.HORIZONTAL) {
            var edge = seat.offset(dir);
            if (!lip.contains(edge) || hasContact(cells,shapes,seat.up(mid),dir)) continue;
            String reason = "detached_eave_lip";
            findings.add(new AuditFinding(makeGap(cid,reason,edge),reason,edge,seat));
        }
        // A pitched upper tier needs at least one rise. Never infer its lost peak from a clipped fragment.
        if (completeUpper && !upperRises && findings.isEmpty()) {
            var center = new BlockPos(rp.x()+offset.getX()+c.dimensions().width()/2,0,
                    rp.z()+offset.getZ()+c.dimensions().depth()/2);
            findings.add(new AuditFinding(makeGap(cid,"flat_upper_tier",center),"flat_upper_tier",center,center));
        }
        return findings;
    }

    private static boolean hasContact(Map<BlockPos,BlockPatch> cells, Map<String,List<Box>> shapes,
                                      BlockPos pos, Direction direction) {
        var a = cells.get(pos);
        var b = cells.get(pos.offset(direction));
        if (a == null || b == null) return false;
        return sharedFaceArea(outline(a,shapes),outline(b,shapes),direction) > 1e-4;
    }

    private static List<Box> outline(BlockPatch patch, Map<String,List<Box>> cache) {
        return cache.computeIfAbsent(patch.targetBlock(), ignored -> {
            var state = BlockPatchTargetResolver.resolve(patch);
            return state == null ? List.of() : state.getOutlineShape(EmptyBlockView.INSTANCE,BlockPos.ORIGIN).getBoundingBoxes();
        });
    }

    private static String tierDefect(Set<Integer> ys, int ring, int inset, int[] levels, int base, int mid, int peak) {
        if (ring<inset && !ys.isEmpty() && Collections.max(ys)>mid) return "lower_tier_overrun";
        if (ring>inset && !ys.isEmpty() && Collections.min(ys)<=mid) return "buried_lower_roof";
        if ((ring==inset || ring==inset-1) && !ys.contains(mid)) return "missing_mid_eave";
        if (ring==inset && !ys.contains(mid+1)) return "unsupported_upper_rim";
        if (ring>inset && ys.isEmpty()) return "missing_upper_column";
        if (ring>=inset && Collections.max(ys)>peak) return "upper_tier_overrun";
        if (ring>=inset && Collections.max(ys)-Collections.min(ys)+1!=ys.size()) return "disconnected_upper_riser";
        if (ring<inset) {
            if (ys.isEmpty()) return "missing_lower_column";
            if (Collections.max(ys)!=levels[ring]) return "lower_tier_profile";
            int bottom = ring==0 ? base : levels[ring-1];
            for (int y=bottom;y<levels[ring];y++) if (!ys.contains(y)) return "disconnected_lower_riser";
        }
        return null;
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
        return checksPitchedFaces(kind)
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
        String hint = switch (reason) {
            case "detached_upper_seat" -> "检查腰檐承托半砖是否贴合上层檐边底面";
            case "detached_eave_lip" -> "检查腰檐楼梯朝向，高侧需与内圈承托有实际接触面";
            case "detached_slope_face", "detached_upper_slope" -> "补齐高坡或脊下背衬，使其与低侧屋面有实际接触面";
            case "detached_roof_course" -> "检查屋面上下层的半砖位置和楼梯形状，消除实体间隙";
            case "invalid_eave_dimensions" -> "检查重檐展开跨度和总高度是否足以容纳上下两层";
            case "buried_lower_roof", "lower_tier_overrun" -> "将下层屋面收止于腰檐，移除伸入上层的多余方块";
            case "unsupported_upper_rim", "missing_mid_eave" -> "补齐腰檐内侧承托和外侧挑口，使上层檐边贴合腰檐";
            case "lower_tier_profile", "upper_tier_overrun", "flat_upper_tier" -> "复核重檐分层高度、收进量和下檐坡度";
            case "missing_upper_column", "disconnected_upper_riser" -> "检查上层屋面缺口与竖向断层";
            default -> "补齐坡面竖向接缝，保持屋顶列之间实体连接";
        };
        return new CapabilityGap("E_ROOF_SURFACE_DISCONNECTED",
                "屋顶坡面不连续：id=" + id + " reason=" + reason + " column=" + pos.toShortString(),
                "components[]", List.of(hint));
    }
}
