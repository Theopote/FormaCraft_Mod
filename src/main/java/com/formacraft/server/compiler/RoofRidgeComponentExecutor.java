package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Generic topology-bound roof ridge component executor (Phase 02.4.3-C.2, Tasks 3–7).
 *
 * <p>Executes explicit user/AI-authored {@code roof_ridge_components} ({@code ridge_crest},
 * {@code hip_ridge}, {@code ridge_terminal}, {@code apex_finial}) strictly from the Stage-2
 * final-bound {@link RoofTopology.RoofTopologyNetwork} and actual retained roof-surface patches.
 * Never alters roof shells, never triggers on cultural style keywords, and enforces
 * {@link PatchOccupancyIndex} + {@link ProtectedVoidIndex} protection on every emitted patch.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofRidgeComponentExecutor {
    public static final String WRITER_TYPE = "ROOF_RIDGE_COMPONENT";

    public record ExecutionResult(
            List<BlockPatch> patches,
            List<String> softWarnings,
            CapabilityGap failureGap
    ) {
        public static final ExecutionResult EMPTY = new ExecutionResult(List.of(), List.of(), null);
        public boolean failed() { return failureGap != null; }
    }

    private RoofRidgeComponentExecutor() {}

    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids
    ) {
        if (roof == null || roof.params() == null) return ExecutionResult.EMPTY;
        String fallbackMat = RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(roof.params());
        if (fallbackMat != null) {
            String full = MaterialBlockFamily.fullBlock(fallbackMat);
            if (full != null) fallbackMat = full;
        }
        List<RoofRidgeComponentContract.Spec> specs;
        try {
            specs = RoofRidgeComponentContract.parse(roof.params(), fallbackMat);
        } catch (RoofGeometryContract.ParameterFault fault) {
            return new ExecutionResult(List.of(), List.of(), fault.gap(roof));
        }
        if (specs.isEmpty()) return ExecutionResult.EMPTY;

        String roofId = ComponentPlanTypes.paramIdentity(roof);
        if (boundTopology == null) {
            return new ExecutionResult(List.of(), List.of(), new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "roof_ridge_components requires a supported single-layer rectangular GABLE/HIP/PYRAMID topology; roof=" + roofId,
                    "components[].params.roof_ridge_components",
                    List.of("Use single-layer rectangular GABLE/HIP/PYRAMID or omit roof_ridge_components")));
        }

        Map<Long, SupportSurface> supportByXz = indexSurface(roofSurfacePatches, occludedColumns);
        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();

        // Deterministic priority order: APEX_FINIAL > RIDGE_TERMINAL > RIDGE_CREST > HIP_RIDGE.
        // Higher-priority roles win at shared junctions with zero duplicate voxels (Task 4).
        List<RoofRidgeComponentContract.Spec> ordered = new ArrayList<>(specs);
        ordered.sort(Comparator.comparingInt(s -> rolePriority(s.role())));

        for (RoofRidgeComponentContract.Spec spec : ordered) {
            CapabilityGap gap = switch (spec.role()) {
                case APEX_FINIAL -> executeApexFinial(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed);
                case RIDGE_TERMINAL -> executeRidgeTerminals(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, warnings);
                case RIDGE_CREST -> executeMainRidgeCrest(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, warnings);
                case HIP_RIDGE -> executeHipRidges(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed);
            };
            if (gap != null) {
                return new ExecutionResult(List.of(), warnings, gap);
            }
        }
        return new ExecutionResult(List.copyOf(placed.values()), List.copyOf(warnings), null);
    }

    private static int rolePriority(RoofRidgeComponentContract.Role role) {
        return switch (role) {
            case APEX_FINIAL -> 0;
            case RIDGE_TERMINAL -> 1;
            case RIDGE_CREST -> 2;
            case HIP_RIDGE -> 3;
        };
    }

    /** Task 3: Main Ridge Crest along MAIN_RIDGE edges (skips degenerate square HIP gracefully). */
    private static CapabilityGap executeMainRidgeCrest(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        List<RoofTopology.RoofEdge> mainRidges = topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        if (mainRidges.isEmpty() || topo.degenerateApex()) {
            warnings.add("roof " + roofId + " has no MAIN_RIDGE (degenerate APEX); skipped ridge_crest");
            return null;
        }
        for (RoofTopology.RoofEdge edge : mainRidges) {
            var samples = RoofRidgeCurveSampler.sample(edge, spec.placementMode(), spec.spacing());
            for (var sample : samples) {
                List<BlockPos> targetCols = expandWidth(sample.footprintColumns(), sample.tangent(), spec.width());
                for (BlockPos col : targetCols) {
                    SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                    if (sup == null) continue;
                    int baseY = sup.blockPos().getY() + 1;
                    for (int dy = 0; dy < spec.height(); dy++) {
                        String block = blockForLayer(spec, dy, spec.height(), null);
                        tryPlace(col.getX(), baseY + dy, col.getZ(), block, occupancy, voids, placed);
                    }
                }
            }
        }
        return null;
    }

    /** Task 4: Hip Ridge components along continuous 3D HIP_RIDGE curves (linear, curved, corner-lifted). */
    private static CapabilityGap executeHipRidges(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed
    ) {
        List<RoofTopology.RoofEdge> hips = topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE);
        for (RoofTopology.RoofEdge edge : hips) {
            var samples = RoofRidgeCurveSampler.sample(edge, spec.placementMode(), spec.spacing());
            for (var sample : samples) {
                for (BlockPos col : sample.footprintColumns()) {
                    SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                    if (sup == null) continue;
                    int baseY = sup.blockPos().getY() + 1;
                    for (int dy = 0; dy < spec.height(); dy++) {
                        String block = blockForLayer(spec, dy, spec.height(), null);
                        tryPlace(col.getX(), baseY + dy, col.getZ(), block, occupancy, voids, placed);
                    }
                }
            }
        }
        return null;
    }

    /** Task 5: Ridge Terminals strictly on MAIN_RIDGE start/end vertices oriented by local tangent. */
    private static CapabilityGap executeRidgeTerminals(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        List<RoofTopology.RoofEdge> mainRidges = topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        if (mainRidges.isEmpty() || topo.degenerateApex()) {
            warnings.add("roof " + roofId + " has no MAIN_RIDGE terminals; skipped ridge_terminal");
            return null;
        }
        Map<String, RoofTopology.RoofVertex> vertexById = new HashMap<>();
        for (var v : topo.vertices()) vertexById.put(v.id(), v);

        Set<String> terminalIds = new LinkedHashSet<>();
        for (var edge : mainRidges) {
            if (edge.startVertexId() != null) terminalIds.add(edge.startVertexId());
            if (edge.endVertexId() != null) terminalIds.add(edge.endVertexId());
        }

        for (String vid : terminalIds) {
            RoofTopology.RoofVertex v = vertexById.get(vid);
            if (v == null) continue;
            if (!v.binding().isAttachable() || v.binding().supportCells().isEmpty()) {
                if (spec.strictAttachment()) {
                    return unattachableGap(roofId, "ridge_terminal", vid, v.binding().status().name());
                }
                warnings.add("skipped unattachable ridge_terminal " + vid + " status=" + v.binding().status());
                continue;
            }
            String facing = cardinalFromTangent(v.tangent());
            int placedCount = 0;
            for (BlockPos supCell : v.binding().supportCells()) {
                SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(supCell.getX(), supCell.getZ()));
                if (sup == null) continue;
                int baseY = sup.blockPos().getY() + 1;
                int terminalH = Math.max(spec.height(), spec.endStyle() == RoofRidgeComponentContract.EndStyle.UPTURNED ? 2 : 1);
                for (int dy = 0; dy < terminalH; dy++) {
                    String block = blockForLayer(spec, dy, terminalH, facing);
                    if (tryPlace(supCell.getX(), baseY + dy, supCell.getZ(), block, occupancy, voids, placed)) {
                        placedCount++;
                    }
                }
            }
            if (placedCount == 0 && spec.strictAttachment()) {
                return unattachableGap(roofId, "ridge_terminal", vid, "blocked_by_occupancy_or_void");
            }
        }
        return null;
    }

    /** Task 6: Apex Finial strictly bound to centralApex() & complete supportCells (1 cell odd, 2x2 even). */
    private static CapabilityGap executeApexFinial(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed
    ) {
        var apexOpt = topo.centralApex();
        if (apexOpt.isEmpty()) {
            return new CapabilityGap(
                    "E_ROOF_COMPONENT_UNATTACHABLE",
                    "apex_finial requested on roof " + roofId + " which has no central APEX vertex (type=" + topo.roofType() + ")",
                    "components[].params.roof_ridge_components",
                    List.of("Use apex_finial on PYRAMID or square HIP roofs with a central APEX"));
        }
        RoofTopology.RoofVertex apex = apexOpt.get();
        if (!apex.binding().isAttachable() || apex.binding().supportCells().isEmpty()) {
            return unattachableGap(roofId, "apex_finial", apex.id(), apex.binding().status().name());
        }
        List<BlockPos> supportCells = apex.binding().supportCells();
        int placedCount = 0;
        for (BlockPos supCell : supportCells) {
            SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(supCell.getX(), supCell.getZ()));
            if (sup == null) continue;
            int baseY = sup.blockPos().getY() + 1;
            for (int dy = 0; dy < spec.height(); dy++) {
                // On even-span 2x2 plateau with STEPPED profile and height >= 2, full 2x2 base + symmetric upper cap.
                String block = blockForLayer(spec, dy, spec.height(), null);
                if (tryPlace(supCell.getX(), baseY + dy, supCell.getZ(), block, occupancy, voids, placed)) {
                    placedCount++;
                }
            }
        }
        if (placedCount == 0) {
            return unattachableGap(roofId, "apex_finial", apex.id(), "blocked_by_occupancy_or_protected_void");
        }
        return null;
    }

    private static boolean tryPlace(
            int x, int y, int z,
            String blockState,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed
    ) {
        if (!MassBooleanComposition.inPackRange3(x, y, z)) return false;
        long key = MassBooleanComposition.pack3(x, y, z);
        if (placed.containsKey(key)) return false; // higher-priority role already owns this voxel
        if (voids != null && voids.isProtected(x, y, z)) return false;
        if (occupancy != null && occupancy.placeAt(new BlockPos(x, y, z)) != null) return false;
        placed.put(key, new BlockPatch(BlockPatch.PLACE, x, y, z, blockState));
        return true;
    }

    private static String blockForLayer(
            RoofRidgeComponentContract.Spec spec, int dy, int totalHeight, String facing) {
        boolean isTop = (dy == totalHeight - 1);
        String base = (isTop && spec.capMaterial() != null) ? spec.capMaterial() : spec.material();
        if (isTop && spec.profile() == RoofRidgeComponentContract.Profile.SLAB_CAP && !base.contains("_slab")) {
            String slab = MaterialBlockFamily.slab(base);
            if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        }
        if (spec.profile() == RoofRidgeComponentContract.Profile.WALL_CREST && !base.contains("_wall")) {
            String full = MaterialBlockFamily.fullBlock(base);
            if (full != null) base = full;
        }
        if (facing != null && base.contains("_stairs") && !base.contains("[")) {
            return BlockStateStringUtil.withProperty(
                    BlockStateStringUtil.withFacing(base, facing), "half", "bottom");
        }
        return base;
    }

    private static List<BlockPos> expandWidth(List<BlockPos> cols, RoofTopology.Vec3d tangent, int width) {
        if (width <= 1 || cols.isEmpty()) return cols;
        int radius = (width - 1) / 2;
        boolean alongZ = Math.abs(tangent.z()) >= Math.abs(tangent.x());
        LinkedHashSet<BlockPos> expanded = new LinkedHashSet<>(cols);
        for (BlockPos c : cols) {
            for (int d = -radius; d <= radius; d++) {
                if (d == 0) continue;
                expanded.add(alongZ ? c.add(d, 0, 0) : c.add(0, 0, d));
            }
        }
        return List.copyOf(expanded);
    }

    private static String cardinalFromTangent(RoofTopology.Vec3d t) {
        if (t == null) return "north";
        if (Math.abs(t.x()) >= Math.abs(t.z())) {
            return t.x() >= 0 ? "east" : "west";
        }
        return t.z() >= 0 ? "south" : "north";
    }

    private static CapabilityGap unattachableGap(String roofId, String role, String vertexId, String reason) {
        return new CapabilityGap(
                "E_ROOF_COMPONENT_UNATTACHABLE",
                "Cannot attach " + role + " at vertex " + vertexId + " on roof " + roofId + " (" + reason + ")",
                "components[].params.roof_ridge_components",
                List.of("Ensure the roof anchor is unoccluded and unclipped, or set strict_attachment=false"));
    }

    private record SupportSurface(BlockPos blockPos, double topY) {}

    private static Map<Long, SupportSurface> indexSurface(List<BlockPatch> surfacePatches, Set<BlockPos> occluded) {
        Map<Long, SupportSurface> map = new HashMap<>();
        if (surfacePatches == null) return map;
        Set<BlockPos> occ = occluded == null ? Set.of() : occluded;
        for (BlockPatch p : surfacePatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            if (occ.contains(new BlockPos(p.dx(), 0, p.dz()))) continue;
            var st = BlockPatchTargetResolver.resolve(p);
            if (st == null) continue;
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) continue;
            double topY = p.dy() + shape.getBoundingBox().maxY;
            long k = MassBooleanComposition.pack2(p.dx(), p.dz());
            SupportSurface cur = map.get(k);
            if (cur == null || topY > cur.topY()) {
                map.put(k, new SupportSurface(new BlockPos(p.dx(), p.dy(), p.dz()), topY));
            }
        }
        return map;
    }
}
