package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.ComponentFootprintMask;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.RoofTypeCatalog;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** Checks actual occupied slope cells, including irregular footprints and north-light roofs. */
final class RoofSurfaceContinuityAudit {
    static Optional<CapabilityGap> inspect(SemanticComponent semantic, List<BlockPatch> patches,
                                           BlockPos offset, Set<BlockPos> occluded) {
        return inspect(semantic, patches, patches, offset, occluded);
    }

    /**
     * @param slopePatches patches for in-footprint continuity (may include same-host physical joins)
     * @param eavePatches  roof-owned patches only for overhang audit — foreign ENTRANCE/DECOR
     *                     must not seed the eave graph ({@code disconnected_eave_rows} false positives)
     */
    static Optional<CapabilityGap> inspect(SemanticComponent semantic, List<BlockPatch> slopePatches,
                                           List<BlockPatch> eavePatches,
                                           BlockPos offset, Set<BlockPos> occluded) {
        var c = semantic.source();
        if (c == null || c.params() == null || c.dimensions() == null || c.relativePosition() == null) return Optional.empty();
        // Use RoofTypeCatalog so roof_type / roofType aliases share one audit path.
        String type = RoofTypeCatalog.extractExplicitType(c, c.params())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .orElse("");
        var kind = RoofTypeCatalog.parseExplicit(type).orElse(null);
        if (kind == null || kind == RoofTypeKind.FLAT || !isContinuityAudited(kind)) return Optional.empty();
        // Double-eave mid shelves intentionally break a single continuous slope column graph.
        if (com.formacraft.common.generation.component.util.RoofGeometryContract.doubleEave(
                com.formacraft.common.generation.component.util.RoofGeometryContract.effectiveParameters(c.params(),c.features()))
                && !kind.isProfiledGable() && kind != RoofTypeKind.BELLCAST_HIP) {
            return Optional.empty();
        }
        int width = c.dimensions().width(), depth = c.dimensions().depth();
        boolean coverage = requiresFullColumnCoverage(kind);
        var mask = ComponentFootprintMask.from(semantic,c.params(),width,depth);
        int base = c.relativePosition().y()+offset.getY();
        var columns = columnsFrom(slopePatches, base);
        for (int x=0;x<width;x++) for (int z=0;z<depth;z++) {
            if (!mask.contains(x,z)) continue;
            var pos = new BlockPos(c.relativePosition().x()+offset.getX()+x,0,c.relativePosition().z()+offset.getZ()+z);
            if (occluded.contains(pos)) continue;
            var ys = columns.get(pos);
            if (ys == null || ys.isEmpty()) {
                if (coverage) return gap(c.params().get("component_id"),"missing_column",pos);
                continue; // Gable core coverage and joined sections have their own shape audit.
            }
            for (int[] delta : new int[][]{{1,0},{0,1}}) {
                if (!mask.contains(x+delta[0],z+delta[1])) continue;
                var next = pos.add(delta[0],0,delta[1]);
                if (occluded.contains(next)) continue;
                var other = columns.get(next);
                if (other == null || other.isEmpty()) {
                    if (coverage) return gap(c.params().get("component_id"),"missing_column",next);
                    continue;
                }
                // Adjacent columns are continuous when any occupied Y differs by at most 1
                // (shared edge or one-block stair step). Comparing only column maxima falsely
                // rejects multi-layer slopes where lower rows still join the neighbor.
                if (!slopeRowsTouch(ys, other))
                    return gap(c.params().get("component_id"),"disconnected_slope_rows",pos);
            }
        }
        // Task 6: overhang / eave columns outside the core footprint.
        // Use roof-owned voxels only — courtyard compounds place doors/horsehead decor in
        // nearby XZ that must not invent false eave discontinuities (LoggedHuizhou).
        if (!kind.isDome() && kind != RoofTypeKind.ONION_DOME) {
            var eaveColumns = columnsFrom(eavePatches == null ? slopePatches : eavePatches, base);
            for (var entry : eaveColumns.entrySet()) {
                BlockPos col = entry.getKey();
                if (occluded.contains(col)) continue;
                for (int[] delta : new int[][]{{1,0},{0,1}}) {
                    BlockPos next = col.add(delta[0], 0, delta[1]);
                    if (occluded.contains(next)) continue;
                    Set<Integer> other = eaveColumns.get(next);
                    if (other == null || other.isEmpty()) continue;
                    if (!slopeRowsTouch(entry.getValue(), other)) {
                        return gap(c.params().get("component_id"), "disconnected_eave_rows", col);
                    }
                }
            }
        }
        return Optional.empty();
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

    /** Real Minecraft BlockState / VoxelShape audit for emitted roof patches (Task 6 / Task 9). */
    public record VoxelShapeReport(
            int totalOccupied,
            int validBlockStates,
            int fullBlocks,
            int stairsBlocks,
            int bottomSlabs,
            int topSlabs,
            int emptyShapes,
            int sixNeighborComponents
    ) {}

    public static VoxelShapeReport inspectVoxelShapes(List<BlockPatch> roofPatches) {
        int total = 0, valid = 0, full = 0, stairs = 0, bottomSlab = 0, topSlab = 0, empty = 0;
        var occupied = new HashSet<BlockPos>();
        for (var p : roofPatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            total++;
            occupied.add(new BlockPos(p.dx(), p.dy(), p.dz()));
            var state = com.formacraft.common.patch.BlockPatchTargetResolver.resolve(p);
            if (state == null) continue;
            valid++;
            var shape = state.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) {
                empty++;
                continue;
            }
            var box = shape.getBoundingBox();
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
        int components = 0;
        var remaining = new HashSet<>(occupied);
        while (!remaining.isEmpty()) {
            components++;
            var q = new ArrayDeque<BlockPos>();
            var start = remaining.iterator().next();
            q.add(start);
            remaining.remove(start);
            while (!q.isEmpty()) {
                var cur = q.remove();
                for (var dir : net.minecraft.util.math.Direction.values()) {
                    var nb = cur.offset(dir);
                    if (remaining.remove(nb)) q.add(nb);
                }
            }
        }
        return new VoxelShapeReport(total, valid, full, stairs, bottomSlab, topSlab, empty, components);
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
     * drum openings are not forced closed by this pass.
     */
    private static boolean requiresFullColumnCoverage(RoofTypeKind kind) {
        return kind == RoofTypeKind.SHED
                || kind == RoofTypeKind.SAWTOOTH
                || kind.isProfiledGable()
                || kind == RoofTypeKind.BELLCAST_HIP
                || kind == RoofTypeKind.HIP
                || kind == RoofTypeKind.MANSARD
                || kind == RoofTypeKind.GAMBREL;
    }

    private static Optional<CapabilityGap> gap(Object id,String reason,BlockPos pos) {
        return Optional.of(new CapabilityGap("E_ROOF_SURFACE_DISCONNECTED",
                "屋顶坡面不连续：id="+id+" reason="+reason+" column="+pos.toShortString(),
                "components[]",List.of("补齐坡面竖向接缝，保持屋顶列之间实体连接")));
    }
}
