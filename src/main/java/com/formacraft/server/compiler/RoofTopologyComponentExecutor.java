package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.asset.AssetDefinition;
import com.formacraft.server.asset.AssetLibrary;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Generic topology-bound architectural component executor (Phase 02.4.3-C.4, Tasks 1–5).
 *
 * <p>Implements three composable execution primitives over validated {@link RoofTopology.RoofTopologyNetwork}
 * and authoritative {@link ResolvedRoofSurface}:
 * <ol>
 *   <li><b>Region Fill ({@code gable_infill})</b>: real roof-slope + gable-boundary fill skipping
 *       host walls and protected openings (Task 2).</li>
 *   <li><b>Profile Sweep ({@code eave_trim} / {@code edge_sweep})</b>: deduplicated sweep along
 *       outer/inner eaves, gable edges, curved/corner-lifted edges, and closed courtyard rings (Task 3).</li>
 *   <li><b>Component Placement ({@code component_array} &amp; {@code library_instance})</b>: arc-length
 *       array and vertex/edge placement reusing {@link AssetLibrary} prefabs with rotation, mirroring,
 *       anchor alignment, and atomic per-instance collision/void validation (Tasks 4 &amp; 5).</li>
 * </ol>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofTopologyComponentExecutor {
    public static final String WRITER_TYPE = "ROOF_TOPOLOGY_COMPONENT";

    private static final ThreadLocal<Map<String, ExecutionResult>> LAST_RESULTS =
            ThreadLocal.withInitial(LinkedHashMap::new);

    public record ComponentTrace(
            String kind,
            String status,
            int placedCount,
            int omittedCount,
            String reason,
            List<String> targetIds,
            List<Map<String, Object>> voxels
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("status", status);
            m.put("placedCount", placedCount);
            m.put("omittedCount", omittedCount);
            if (reason != null && !reason.isEmpty()) m.put("reason", reason);
            m.put("targetIds", targetIds);
            m.put("voxels", voxels);
            return m;
        }
    }

    public record ExecutionResult(
            List<BlockPatch> patches,
            List<String> softWarnings,
            CapabilityGap failureGap,
            List<ComponentTrace> traces
    ) {
        public static final ExecutionResult EMPTY = new ExecutionResult(List.of(), List.of(), null, List.of());
        public boolean failed() { return failureGap != null; }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("writerType", WRITER_TYPE);
            m.put("placedCount", patches.size());
            m.put("failed", failed());
            if (failureGap != null) {
                m.put("failureCode", failureGap.code());
                m.put("failureMessage", failureGap.message());
            }
            m.put("softWarnings", softWarnings);
            m.put("connectivity", RoofRidgeComponentExecutor.inspectConnectivity(patches).toMap());
            m.put("components", traces.stream().map(ComponentTrace::toMap).toList());
            return m;
        }
    }

    private record CandidateVoxel(int x, int y, int z, String blockState) {}

    private RoofTopologyComponentExecutor() {}

    public static void clearAudit() {
        LAST_RESULTS.get().clear();
    }

    public static ExecutionResult lastExecution(String roofId) {
        return roofId == null ? null : LAST_RESULTS.get().get(roofId);
    }

    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            ResolvedRoofSurface planSurface,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids
    ) {
        if (roof == null || roof.params() == null) return ExecutionResult.EMPTY;
        String roofId = ComponentPlanTypes.paramIdentity(roof);
        String fallbackMat = RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(roof.params());
        if (fallbackMat != null && !fallbackMat.contains("[")) {
            String full = MaterialBlockFamily.fullBlock(fallbackMat);
            if (full != null) fallbackMat = full;
        }

        List<RoofTopologyComponentContract.Spec> specs;
        try {
            specs = RoofTopologyComponentContract.parse(roof.params(), fallbackMat);
        } catch (RoofGeometryContract.ParameterFault fault) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), fault.gap(roof), List.of());
            recordAudit(roofId, res);
            return res;
        }
        if (specs.isEmpty()) return ExecutionResult.EMPTY;

        if (boundTopology == null || planSurface == null) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "roof_topology_components requires a supported roof topology & surface; roof=" + roofId,
                    "components[].params.roof_topology_components",
                    List.of("Use a supported GABLE/HIP/PYRAMID/XIESHAN/CROSS_GABLE/L-HIP/COURTYARD roof or omit roof_topology_components")),
                    List.of());
            recordAudit(roofId, res);
            return res;
        }

        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        List<ComponentTrace> traces = new ArrayList<>();

        for (RoofTopologyComponentContract.Spec spec : specs) {
            ExecOutcome outcome = switch (spec.kind()) {
                case GABLE_INFILL -> executeGableInfill(roofId, spec, boundTopology, planSurface, occupancy, protectedVoids, placed, warnings);
                case EAVE_TRIM, EDGE_SWEEP -> executeEdgeSweep(roofId, spec, boundTopology, planSurface, occupancy, protectedVoids, placed, warnings);
                case COMPONENT_ARRAY -> executeComponentArray(roofId, spec, boundTopology, planSurface, occupancy, protectedVoids, placed, warnings);
                case LIBRARY_INSTANCE -> executeLibraryInstance(roofId, spec, boundTopology, planSurface, occupancy, protectedVoids, placed, warnings);
            };
            if (outcome.trace() != null) traces.add(outcome.trace());
            if (outcome.gap() != null) {
                ExecutionResult res = new ExecutionResult(List.of(), List.copyOf(warnings), outcome.gap(), List.copyOf(traces));
                recordAudit(roofId, res);
                return res;
            }
        }

        ExecutionResult res = new ExecutionResult(List.copyOf(placed.values()), List.copyOf(warnings), null, List.copyOf(traces));
        recordAudit(roofId, res);
        return res;
    }

    private record ExecOutcome(CapabilityGap gap, ComponentTrace trace) {}

    // ── Task 2: Gable Infill (Region Fill from real surface + boundaries) ─────────────────────────

    private static ExecOutcome executeGableInfill(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        RoofTypeKind rt = surface.roofType();
        boolean isGable = rt == RoofTypeKind.GABLE || rt == RoofTypeKind.DOUBLE_GABLE || rt == RoofTypeKind.XUANSHAN;
        boolean isXieshan = rt == RoofTypeKind.XIESHAN;
        if (!isGable && !isXieshan) {
            String reason = "no_gable_region_for_roof_type_" + rt;
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, roofId, reason),
                        new ComponentTrace(kindId, "FAILED", 0, 1, reason, List.of(), List.of()));
            }
            warnings.add("skipped gable_infill on " + roofId + ": " + reason);
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 1, reason, List.of(), List.of()));
        }

        int baseX = surface.baseX();
        int baseY = surface.baseY();
        int baseZ = surface.baseZ();
        int width = surface.width();
        int depth = surface.depth();
        boolean alongDepth = surface.alongDepth();

        // Compute actual gable end planes (inset by overhang for GABLE, or by xieshanEndRun for XIESHAN).
        int inset = isXieshan
                ? Math.max(1, RoofPitchGeometry.xieshanEndRun(alongDepth ? depth : width))
                : Math.min(surface.overhang(), Math.max(0, (alongDepth ? depth : width) / 2 - 1));
        int minAcross = isXieshan ? 1 : surface.overhang();
        int maxAcross = (alongDepth ? width : depth) - 1 - minAcross;
        if (maxAcross < minAcross) {
            String reason = "degenerate_gable_span";
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, roofId, reason),
                        new ComponentTrace(kindId, "FAILED", 0, 1, reason, List.of(), List.of()));
            }
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 1, reason, List.of(), List.of()));
        }

        int[] endPlanes = new int[]{
                (alongDepth ? baseZ : baseX) + inset,
                (alongDepth ? (baseZ + depth - 1) : (baseX + width - 1)) - inset
        };
        List<String> targetLabels = isXieshan ? List.of("gable_start", "gable_end")
                : (alongDepth ? List.of("gable_north", "gable_south") : List.of("gable_west", "gable_east"));

        int placedCount = 0;
        int omittedCount = 0;
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        String mat = spec.material();

        for (int endIdx = 0; endIdx < endPlanes.length; endIdx++) {
            String endName = targetLabels.get(endIdx);
            if (!spec.targetIds().isEmpty() && !spec.targetIds().contains(endName)) continue;
            int planeCoord = endPlanes[endIdx];
            for (int a = minAcross; a <= maxAcross; a++) {
                int wx = alongDepth ? (baseX + a) : planeCoord;
                int wz = alongDepth ? planeCoord : (baseZ + a);
                if (!surface.contains(wx, wz)) continue;
                double surfY = surface.evaluateHeight(wx, wz);
                int topY = (int) Math.floor(surfY) - 1;
                if (topY < baseY) continue;
                for (int y = baseY; y <= topY; y++) {
                    BlockPos pos = new BlockPos(wx, y, wz);
                    long key = MassBooleanComposition.pack3(wx, y, wz);
                    if (placed.containsKey(key)) continue;
                    // Never overwrite existing host wall/roof or intrude into protected openings/voids!
                    if (occupancy != null && occupancy.placeAt(pos) != null) continue;
                    if (voids != null && voids.isProtected(wx, y, wz)) {
                        omittedCount++;
                        continue;
                    }
                    BlockPatch patch = new BlockPatch(BlockPatch.PLACE, wx, y, wz, mat);
                    if (BlockPatchTargetResolver.resolve(patch) == null) {
                        if (spec.strictAttachment()) {
                            return new ExecOutcome(unattachableGap(roofId, kindId, endName, "unresolvable_block:" + mat),
                                    new ComponentTrace(kindId, "FAILED", placedCount, omittedCount + 1, "unresolvable_block", targetLabels, voxelEvidence));
                        }
                        omittedCount++;
                        continue;
                    }
                    placed.put(key, patch);
                    voxelEvidence.add(voxelMap(wx, y, wz, mat));
                    placedCount++;
                }
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedCount, omittedCount, "", targetLabels, voxelEvidence));
    }

    // ── Task 3: Eave Trim & Edge Sweep (Profile Sweep) ────────────────────────────────────────────

    private static ExecOutcome executeEdgeSweep(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        List<RoofTopology.EdgeKind> defaultKinds = spec.kind() == RoofTopologyComponentContract.Kind.EAVE_TRIM
                ? List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.INNER_EAVE)
                : List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.GABLE_EDGE);
        EdgeSelection sel = selectEdges(topo, spec, defaultKinds);
        if (!sel.missingIds().isEmpty()) {
            String reason = "missing_target_ids:" + String.join(",", sel.missingIds());
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, String.join(",", sel.missingIds()), reason),
                        new ComponentTrace(kindId, "FAILED", 0, sel.missingIds().size(), reason, List.of(), List.of()));
            }
            warnings.add("unknown target_ids for " + kindId + ": " + sel.missingIds());
        }
        if (sel.edges().isEmpty()) {
            warnings.add("no matching edges for " + kindId + " on roof " + roofId);
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, "no_matching_edges", List.of(), List.of()));
        }

        int placedCount = 0;
        int omittedCount = 0;
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        double centerX = 0.5 * (surface.minX() + surface.maxX());
        double centerZ = 0.5 * (surface.minZ() + surface.maxZ());

        for (RoofTopology.RoofEdge edge : sel.edges()) {
            usedIds.add(edge.id());
            var samples = RoofRidgeCurveSampler.sample(edge, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0);
            for (var sample : samples) {
                RoofTopology.Point3d pt = sample.continuousPoint();
                int[] outDir = outwardUnitStep(pt, sample.tangent(), centerX, centerZ, edge.kind() == RoofTopology.EdgeKind.INNER_EAVE);
                int baseBx = (int) Math.round(pt.x()) + outDir[0] * spec.outwardOffset();
                int baseBz = (int) Math.round(pt.z()) + outDir[1] * spec.outwardOffset();
                int baseBy = (int) Math.round(pt.y()) + spec.verticalOffset();

                List<CandidateVoxel> slice = new ArrayList<>();
                for (int w = 0; w < spec.width(); w++) {
                    int wx = baseBx + outDir[0] * w;
                    int wz = baseBz + outDir[1] * w;
                    int colH = (spec.profile() == RoofTopologyComponentContract.SweepProfile.STEPPED && w > 0)
                            ? Math.max(1, spec.height() - w) : spec.height();
                    for (int dy = 0; dy < colH; dy++) {
                        String blk = resolveSweepBlock(spec, dy, colH);
                        slice.add(new CandidateVoxel(wx, baseBy + dy, wz, blk));
                    }
                }
                String fail = validateAtomicUnit(slice, roofId, surface.hostId(), occupancy, voids, placed, false);
                if (fail != null) {
                    if ("already_placed".equals(fail)) continue;
                    if (spec.strictAttachment()) {
                        return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), fail),
                                new ComponentTrace(kindId, "FAILED", placedCount, omittedCount + 1, fail, usedIds, voxelEvidence));
                    }
                    omittedCount++;
                    continue;
                }
                placedCount += commitAtomicUnit(slice, placed, voxelEvidence);
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedCount, omittedCount, "", usedIds, voxelEvidence));
    }

    // ── Task 4: Generic Component Array (Arc-Length Spaced Instances) ─────────────────────────────

    private static ExecOutcome executeComponentArray(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        EdgeSelection sel = selectEdges(topo, spec, List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.INNER_EAVE));
        if (!sel.missingIds().isEmpty()) {
            String reason = "missing_target_ids:" + String.join(",", sel.missingIds());
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, String.join(",", sel.missingIds()), reason),
                        new ComponentTrace(kindId, "FAILED", 0, sel.missingIds().size(), reason, List.of(), List.of()));
            }
        }
        if (sel.edges().isEmpty()) {
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, "no_matching_edges", List.of(), List.of()));
        }

        AssetDefinition asset = null;
        if (spec.assetId() != null && !spec.assetId().isBlank()) {
            AssetLibrary.loadAssets();
            asset = AssetLibrary.getAsset(spec.assetId());
            if (asset == null) {
                return new ExecOutcome(new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Unknown AssetLibrary asset_id '" + spec.assetId() + "' on roof " + roofId,
                        "components[].params.roof_topology_components",
                        List.of("Use an existing AssetLibrary asset_id or omit asset_id")),
                        new ComponentTrace(kindId, "FAILED", 0, 1, "unknown_asset_id:" + spec.assetId(), List.of(), List.of()));
            }
        }

        int placedCount = 0;
        int omittedCount = 0;
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        double centerX = 0.5 * (surface.minX() + surface.maxX());
        double centerZ = 0.5 * (surface.minZ() + surface.maxZ());

        for (RoofTopology.RoofEdge edge : sel.edges()) {
            usedIds.add(edge.id());
            var rawSamples = RoofRidgeCurveSampler.sample(edge, RoofRidgeComponentContract.PlacementMode.ARRAY, spec.spacing());
            List<RoofRidgeCurveSampler.CurveSample> filtered = applyEndpointPolicy(rawSamples, spec.endpointPolicy());
            for (var sample : filtered) {
                RoofTopology.Point3d pt = sample.continuousPoint();
                int[] outDir = outwardUnitStep(pt, sample.tangent(), centerX, centerZ, edge.kind() == RoofTopology.EdgeKind.INNER_EAVE);
                Direction facing = rotateCardinal(directionFromStep(outDir[0], outDir[1]), spec.rotationSteps());
                BlockPos anchor = new BlockPos(
                        (int) Math.round(pt.x()) + outDir[0] * spec.outwardOffset(),
                        (int) Math.round(pt.y()) + spec.verticalOffset(),
                        (int) Math.round(pt.z()) + outDir[1] * spec.outwardOffset());

                List<CandidateVoxel> unit = asset != null
                        ? buildAssetCandidates(asset, anchor, facing, spec.mirrorX(), spec.material(), spec.materialOverrides())
                        : buildGenericUnitCandidates(anchor, outDir, spec);
                String fail = validateAtomicUnit(unit, roofId, surface.hostId(), occupancy, voids, placed, true);
                if (fail != null) {
                    if (spec.strictAttachment()) {
                        return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), fail),
                                new ComponentTrace(kindId, "FAILED", placedCount, omittedCount + 1, fail, usedIds, voxelEvidence));
                    }
                    omittedCount++;
                    warnings.add("omitted atomic array instance on " + edge.id() + ": " + fail);
                    continue;
                }
                placedCount += commitAtomicUnit(unit, placed, voxelEvidence);
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedCount, omittedCount, "", usedIds, voxelEvidence));
    }

    // ── Task 5: Library Instance (AssetLibrary Prefab Placement on Vertices/Edges) ────────────────

    private static ExecOutcome executeLibraryInstance(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        AssetLibrary.loadAssets();
        AssetDefinition asset = AssetLibrary.getAsset(spec.assetId());
        if (asset == null) {
            return new ExecOutcome(new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "Unknown AssetLibrary asset_id '" + spec.assetId() + "' on roof " + roofId,
                    "components[].params.roof_topology_components",
                    List.of("Use an existing AssetLibrary asset_id such as chinese_dougong_small or chinese_eave_detail")),
                    new ComponentTrace(kindId, "FAILED", 0, 1, "unknown_asset_id:" + spec.assetId(), List.of(), List.of()));
        }

        List<RoofTopology.RoofVertex> targets = new ArrayList<>();
        if (!spec.targetIds().isEmpty()) {
            Map<String, RoofTopology.RoofVertex> byId = new LinkedHashMap<>();
            for (var v : topo.vertices()) byId.put(v.id(), v);
            for (String tid : spec.targetIds()) {
                RoofTopology.RoofVertex v = byId.get(tid);
                if (v == null) {
                    if (spec.strictAttachment()) {
                        return new ExecOutcome(unattachableGap(roofId, kindId, tid, "missing_target_vertex:" + tid),
                                new ComponentTrace(kindId, "FAILED", 0, 1, "missing_target_vertex", List.of(), List.of()));
                    }
                    warnings.add("unknown vertex target_id '" + tid + "' for library_instance");
                } else {
                    targets.add(v);
                }
            }
        } else {
            for (var v : topo.vertices()) {
                if (v.kind() == RoofTopology.VertexKind.RIDGE_END
                        || v.kind() == RoofTopology.VertexKind.APEX
                        || v.kind() == RoofTopology.VertexKind.EAVE_CORNER) {
                    targets.add(v);
                }
            }
        }
        if (targets.isEmpty()) {
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, "no_target_vertices", List.of(), List.of()));
        }

        int placedCount = 0;
        int omittedCount = 0;
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        double centerX = 0.5 * (surface.minX() + surface.maxX());
        double centerZ = 0.5 * (surface.minZ() + surface.maxZ());

        for (RoofTopology.RoofVertex v : targets) {
            usedIds.add(v.id());
            RoofTopology.Point3d pt = v.designPosition();
            int[] outDir = outwardUnitStep(pt, v.tangent(), centerX, centerZ, false);
            Direction facing = rotateCardinal(directionFromStep(outDir[0], outDir[1]), spec.rotationSteps());
            BlockPos anchor = new BlockPos(
                    (int) Math.round(pt.x()) + outDir[0] * spec.outwardOffset(),
                    (int) Math.round(pt.y()) + spec.verticalOffset(),
                    (int) Math.round(pt.z()) + outDir[1] * spec.outwardOffset());
            List<CandidateVoxel> unit = buildAssetCandidates(
                    asset, anchor, facing, spec.mirrorX(), spec.material(), spec.materialOverrides());
            String fail = validateAtomicUnit(unit, roofId, surface.hostId(), occupancy, voids, placed, true);
            if (fail != null) {
                if (spec.strictAttachment()) {
                    return new ExecOutcome(unattachableGap(roofId, kindId, v.id(), fail),
                            new ComponentTrace(kindId, "FAILED", placedCount, omittedCount + 1, fail, usedIds, voxelEvidence));
                }
                omittedCount++;
                continue;
            }
            placedCount += commitAtomicUnit(unit, placed, voxelEvidence);
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedCount, omittedCount, "", usedIds, voxelEvidence));
    }

    // ── Shared AssetLibrary Transform, Candidate Validation & Commit Helpers ──────────────────────

    /**
     * World-independent AssetLibrary prefab resolver supporting anchor alignment, mirror_x,
     * horizontal cardinal rotation, material variable overrides, and full BlockState property preservation.
     */
    public static List<CandidateVoxel> buildAssetCandidates(
            AssetDefinition asset,
            BlockPos anchor,
            Direction facing,
            boolean mirrorX,
            String primaryMaterial,
            Map<String, String> overrides
    ) {
        int[] offset = computeAnchorOffset(asset.anchor, asset.size);
        List<CandidateVoxel> out = new ArrayList<>(asset.blocks.size());
        for (AssetDefinition.AssetBlock b : asset.blocks) {
            int dx = b.pos[0] - offset[0];
            int dy = b.pos[1] - offset[1];
            int dz = b.pos[2] - offset[2];
            if (mirrorX) dx = -dx;
            int[] rot = rotateHorizontal(dx, dy, dz, facing);
            String baseBlock = resolveAssetBlockType(b.type, primaryMaterial, overrides);
            String stateStr = applyStateProperties(baseBlock, b.state, facing, mirrorX);
            out.add(new CandidateVoxel(anchor.getX() + rot[0], anchor.getY() + rot[1], anchor.getZ() + rot[2], stateStr));
        }
        return out;
    }

    private static int[] computeAnchorOffset(String anchor, int[] size) {
        int w = (size != null && size.length >= 1) ? size[0] : 1;
        int h = (size != null && size.length >= 2) ? size[1] : 1;
        int d = (size != null && size.length >= 3) ? size[2] : 1;
        if ("TOP_CENTER".equalsIgnoreCase(anchor)) return new int[]{w / 2, Math.max(0, h - 1), d / 2};
        if ("ORIGIN".equalsIgnoreCase(anchor)) return new int[]{0, 0, 0};
        return new int[]{w / 2, 0, d / 2}; // BOTTOM_CENTER default
    }

    private static int[] rotateHorizontal(int dx, int dy, int dz, Direction facing) {
        return switch (facing) {
            case SOUTH -> new int[]{-dx, dy, -dz};
            case EAST -> new int[]{-dz, dy, dx};
            case WEST -> new int[]{dz, dy, -dx};
            default -> new int[]{dx, dy, dz};
        };
    }

    private static String resolveAssetBlockType(String type, String primaryMaterial, Map<String, String> overrides) {
        if (type == null || type.isBlank()) return primaryMaterial != null ? primaryMaterial : "minecraft:oak_planks";
        if (overrides != null && overrides.containsKey(type)) return overrides.get(type);
        if (type.startsWith("$")) {
            String low = type.toLowerCase(Locale.ROOT);
            if (primaryMaterial != null && !primaryMaterial.isBlank()) {
                if (low.contains("stairs")) {
                    String st = MaterialBlockFamily.stairs(primaryMaterial);
                    if (st != null) return st;
                } else if (low.contains("slab")) {
                    String sl = MaterialBlockFamily.slab(primaryMaterial);
                    if (sl != null) return sl;
                }
                return primaryMaterial;
            }
            if (low.contains("stairs")) return "minecraft:oak_stairs";
            if (low.contains("slab")) return "minecraft:oak_slab";
            if (low.contains("log")) return "minecraft:oak_log";
            return "minecraft:oak_planks";
        }
        return type;
    }

    private static String applyStateProperties(String baseBlock, Map<String, Object> state, Direction facing, boolean mirrorX) {
        if (state == null || state.isEmpty() || baseBlock.contains("[")) return baseBlock;
        String current = baseBlock;
        for (var e : state.entrySet()) {
            String key = e.getKey();
            String val = String.valueOf(e.getValue()).trim().toLowerCase(Locale.ROOT);
            if ("facing".equals(key)) {
                Direction d = parseDir(val);
                if (d != null) {
                    if (mirrorX && (d == Direction.EAST || d == Direction.WEST)) d = d.getOpposite();
                    d = rotateDir(d, facing);
                    val = d.asString();
                }
            } else if ("axis".equals(key) && ("x".equals(val) || "z".equals(val))
                    && (facing == Direction.EAST || facing == Direction.WEST)) {
                val = "x".equals(val) ? "z" : "x";
            }
            String candidate = BlockStateStringUtil.withProperty(current, key, val);
            if (RoofRidgeComponentContract.isRegisteredBlockState(candidate)) {
                current = candidate;
            }
        }
        return current;
    }

    private static List<CandidateVoxel> buildGenericUnitCandidates(
            BlockPos anchor, int[] outDir, RoofTopologyComponentContract.Spec spec
    ) {
        List<CandidateVoxel> unit = new ArrayList<>();
        for (int w = 0; w < spec.width(); w++) {
            int wx = anchor.getX() + outDir[0] * w;
            int wz = anchor.getZ() + outDir[1] * w;
            for (int dy = 0; dy < spec.height(); dy++) {
                unit.add(new CandidateVoxel(wx, anchor.getY() + dy, wz, resolveSweepBlock(spec, dy, spec.height())));
            }
        }
        return unit;
    }

    private static String resolveSweepBlock(RoofTopologyComponentContract.Spec spec, int dy, int colH) {
        String mat = spec.material();
        if (spec.profile() == RoofTopologyComponentContract.SweepProfile.SLAB_CAP && dy == colH - 1 && !mat.contains("[")) {
            String slab = MaterialBlockFamily.slab(mat);
            if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        }
        return mat;
    }

    private static String validateAtomicUnit(
            List<CandidateVoxel> unit,
            String roofId,
            String hostId,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            boolean failOnSelfOverlap
    ) {
        if (unit.isEmpty()) return "empty_unit";
        boolean anyNew = false;
        for (CandidateVoxel cv : unit) {
            BlockPos pos = new BlockPos(cv.x(), cv.y(), cv.z());
            long key = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (placed.containsKey(key)) {
                if (failOnSelfOverlap) return "overlap_existing_component";
                continue;
            }
            anyNew = true;
            if (occupancy != null && occupancy.placeAt(pos) != null) {
                return "blocked_by_occupied_structure";
            }
            if (voids != null && voids.isProtected(cv.x(), cv.y(), cv.z())) {
                return "blocked_by_protected_void";
            }
            BlockPatch probe = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(probe);
            if (st == null || st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) {
                return "invalid_or_empty_blockstate:" + cv.blockState();
            }
        }
        return anyNew ? null : "already_placed";
    }

    private static int commitAtomicUnit(
            List<CandidateVoxel> unit,
            Map<Long, BlockPatch> placed,
            List<Map<String, Object>> voxelEvidence
    ) {
        int added = 0;
        for (CandidateVoxel cv : unit) {
            long key = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (placed.containsKey(key)) continue;
            placed.put(key, new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState()));
            voxelEvidence.add(voxelMap(cv.x(), cv.y(), cv.z(), cv.blockState()));
            added++;
        }
        return added;
    }

    private record EdgeSelection(List<RoofTopology.RoofEdge> edges, List<String> missingIds) {}

    private static EdgeSelection selectEdges(
            RoofTopology.RoofTopologyNetwork topo,
            RoofTopologyComponentContract.Spec spec,
            List<RoofTopology.EdgeKind> defaultKinds
    ) {
        boolean hasIds = !spec.targetIds().isEmpty();
        boolean hasKinds = !spec.targetEdgeKinds().isEmpty();
        if (hasIds || hasKinds) {
            Set<String> allIds = new HashSet<>();
            for (var e : topo.edges()) allIds.add(e.id());
            List<String> missing = new ArrayList<>();
            Set<String> idSet = new LinkedHashSet<>(spec.targetIds());
            for (String id : idSet) if (!allIds.contains(id)) missing.add(id);
            Set<String> kindSet = new HashSet<>(spec.targetEdgeKinds());
            List<RoofTopology.RoofEdge> out = new ArrayList<>();
            for (var e : topo.edges()) {
                boolean idOk = !hasIds || idSet.contains(e.id());
                boolean kindOk = !hasKinds || kindSet.contains(e.kind().name());
                if (idOk && kindOk) out.add(e);
            }
            return new EdgeSelection(out, missing);
        }
        Set<RoofTopology.EdgeKind> defSet = new HashSet<>(defaultKinds);
        List<RoofTopology.RoofEdge> out = new ArrayList<>();
        for (var e : topo.edges()) if (defSet.contains(e.kind())) out.add(e);
        return new EdgeSelection(out, List.of());
    }

    private static List<RoofRidgeCurveSampler.CurveSample> applyEndpointPolicy(
            List<RoofRidgeCurveSampler.CurveSample> samples,
            RoofTopologyComponentContract.EndpointPolicy policy
    ) {
        if (samples.isEmpty()) return List.of();
        return switch (policy) {
            case INCLUDE -> samples;
            case EXCLUDE -> samples.size() <= 2 ? List.of() : samples.subList(1, samples.size() - 1);
            case ENDS_ONLY -> samples.size() == 1 ? samples : List.of(samples.getFirst(), samples.getLast());
        };
    }

    private static int[] outwardUnitStep(RoofTopology.Point3d pt, RoofTopology.Vec3d tan, double cx, double cz, boolean flipInward) {
        double dx = pt.x() - cx;
        double dz = pt.z() - cz;
        if (flipInward) { dx = -dx; dz = -dz; }
        if (Math.abs(dx) >= Math.abs(dz)) {
            return new int[]{dx >= 0 ? 1 : -1, 0};
        }
        return new int[]{0, dz >= 0 ? 1 : -1};
    }

    private static Direction directionFromStep(int dx, int dz) {
        if (dx > 0) return Direction.EAST;
        if (dx < 0) return Direction.WEST;
        if (dz > 0) return Direction.SOUTH;
        return Direction.NORTH;
    }

    private static Direction rotateCardinal(Direction d, int steps) {
        Direction cur = d;
        for (int i = 0; i < (steps & 3); i++) cur = cur.rotateYClockwise();
        return cur;
    }

    private static Direction parseDir(String s) {
        return switch (s) {
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "east" -> Direction.EAST;
            case "west" -> Direction.WEST;
            default -> null;
        };
    }

    private static Direction rotateDir(Direction d, Direction facing) {
        int steps = switch (facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        return rotateCardinal(d, steps);
    }

    private static Map<String, Object> voxelMap(int x, int y, int z, String block) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("x", x);
        m.put("y", y);
        m.put("z", z);
        m.put("block", block);
        return m;
    }

    private static CapabilityGap unattachableGap(String roofId, String kindId, String target, String reason) {
        return new CapabilityGap(
                "E_ROOF_COMPONENT_UNATTACHABLE",
                "Cannot attach " + kindId + " at " + target + " on roof " + roofId + " (" + reason + ")",
                "components[].params.roof_topology_components",
                List.of("Ensure the target topology region/edge has clear space and valid material, or set strict_attachment=false"));
    }

    private static void recordAudit(String roofId, ExecutionResult res) {
        if (roofId != null) LAST_RESULTS.get().put(roofId, res);
    }
}
