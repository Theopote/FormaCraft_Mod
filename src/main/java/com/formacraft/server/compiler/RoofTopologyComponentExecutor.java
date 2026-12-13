package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.AssetBlockTransform;
import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.asset.AssetDefinition;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Generic topology-bound architectural component executor (Phase 02.4.3-C.4 / C.4.1, Tasks 1–6).
 *
 * <p>Implements three composable execution primitives over validated {@link RoofTopology.RoofTopologyNetwork}
 * and authoritative {@link ResolvedRoofSurface}, sharing physical attachment validation
 * ({@link RoofComponentSupportUtil}) and unified asset transforms ({@link AssetBlockTransform}):
 * <ol>
 *   <li><b>Region Fill ({@code gable_infill})</b>: consumes retained topology + occluded columns +
 *       protected voids; preserves untargeted gable ends and horse-head walls.</li>
 *   <li><b>Profile Sweep ({@code eave_trim} / {@code edge_sweep})</b>: local-tangent + domain-probe
 *       outward normals, vertical step bridging between consecutive slices, and per-edge connectivity
 *       verification.</li>
 *   <li><b>Component Placement ({@code component_array} &amp; {@code library_instance})</b>: supports
 *       both {@code vertex} and {@code edge} attachment domains, {@code stepped}/{@code slab_cap}
 *       profiles, native Minecraft {@code BlockRotation}/{@code BlockMirror} transforms, real 6-neighbor
 *       physical attachment validation, and separate {@code instanceCount} vs {@code voxelCount} metrics.</li>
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
            int instanceCount,
            int voxelCount,
            int omittedCount,
            String reason,
            List<String> targetIds,
            List<Map<String, Object>> voxels
    ) {
        /** Backwards-compatible accessor returning placed voxel count. */
        public int placedCount() { return voxelCount; }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("status", status);
            m.put("instanceCount", instanceCount);
            m.put("voxelCount", voxelCount);
            m.put("placedCount", voxelCount);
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
            m.put("voxelCount", patches.size());
            m.put("instanceCount", traces.stream().mapToInt(ComponentTrace::instanceCount).sum());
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

    public record CandidateVoxel(int x, int y, int z, String blockState) {}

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
        return execute(roof, boundTopology, planSurface, roofSurfacePatches, occludedColumns,
                occupancy, protectedVoids, Set.of());
    }

    /**
     * Executes topology-bound components for {@code roof}. {@code suppressedEdgeIds} allows the
     * compiler's shared-edge design-authority arbitrator (Task 7) to skip shared edges that another
     * participating roof is already executing (without hiding the edge from geometry queries).
     */
    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            ResolvedRoofSurface planSurface,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids,
            Set<String> suppressedEdgeIds
    ) {
        return execute(roof, boundTopology, planSurface, roofSurfacePatches, occludedColumns,
                occupancy, protectedVoids, suppressedEdgeIds,
                ComponentLibrarySnapshot.fromBuiltinAssetLibrary(),
                RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
    }

    /**
     * Phase 02.4.3-D.0 Tasks 0.1–0.4 &amp; Task 1: Executes topology-bound components using an
     * immutable executable {@link ComponentLibrarySnapshot} (never re-querying mutable global
     * {@code AssetLibrary}) and explicit {@link RoofComponentSupportUtil.SupportOwnershipScope}.
     */
    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            ResolvedRoofSurface planSurface,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids,
            Set<String> suppressedEdgeIds,
            ComponentLibrarySnapshot librarySnapshot,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope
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

        // Task 1: Build real physical roof surface lookup & column elevation bounds (never ignores roofSurfacePatches/occludedColumns).
        Map<Long, BlockState> roofStateByKey = RoofComponentSupportUtil.buildRoofStateMap(roofSurfacePatches, occludedColumns);
        Map<Long, int[]> roofYBoundsByXz = buildRoofColumnYBounds(roofSurfacePatches, occludedColumns);

        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        Map<Long, BlockState> placedStateByKey = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        List<ComponentTrace> traces = new ArrayList<>();
        Set<String> suppressed = suppressedEdgeIds == null ? Set.of() : suppressedEdgeIds;
        ComponentLibrarySnapshot snapshot = librarySnapshot != null
                ? librarySnapshot : ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        RoofComponentSupportUtil.SupportOwnershipScope scope = ownershipScope != null
                ? ownershipScope
                : new RoofComponentSupportUtil.SupportOwnershipScope(roofId, planSurface.hostId(), Set.of());

        for (RoofTopologyComponentContract.Spec spec : specs) {
            ExecOutcome outcome = switch (spec.kind()) {
                case GABLE_INFILL -> executeGableInfill(roofId, spec, boundTopology, planSurface,
                        roofYBoundsByXz, occludedColumns, occupancy, protectedVoids, placed, placedStateByKey, warnings);
                case EAVE_TRIM, EDGE_SWEEP -> executeEdgeSweep(roofId, spec, boundTopology, planSurface,
                        roofStateByKey, roofYBoundsByXz, occludedColumns, occupancy, protectedVoids,
                        suppressed, scope, placed, placedStateByKey, warnings);
                case COMPONENT_ARRAY -> executeComponentArray(roofId, spec, boundTopology, planSurface,
                        roofStateByKey, roofYBoundsByXz, occludedColumns, occupancy, protectedVoids,
                        suppressed, snapshot, scope, placed, placedStateByKey, warnings);
                case LIBRARY_INSTANCE -> executeLibraryInstance(roofId, spec, boundTopology, planSurface,
                        roofStateByKey, roofYBoundsByXz, occludedColumns, occupancy, protectedVoids,
                        suppressed, snapshot, scope, placed, placedStateByKey, warnings);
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

    // ── Task 4: Gable Infill (Real Retained Topology + Occluded Columns + Strict target_ids) ─────

    private static ExecOutcome executeGableInfill(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            Map<Long, int[]> roofYBoundsByXz,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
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
                        new ComponentTrace(kindId, "FAILED", 0, 0, 1, reason, List.of(), List.of()));
            }
            warnings.add("skipped gable_infill on " + roofId + ": " + reason);
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, 1, reason, List.of(), List.of()));
        }

        int baseX = surface.baseX();
        int baseY = surface.baseY();
        int baseZ = surface.baseZ();
        int width = surface.width();
        int depth = surface.depth();
        boolean alongDepth = surface.alongDepth();

        int inset = isXieshan
                ? Math.max(1, RoofPitchGeometry.xieshanEndRun(alongDepth ? depth : width))
                : Math.min(surface.overhang(), Math.max(0, (alongDepth ? depth : width) / 2 - 1));
        int minAcross = isXieshan ? 1 : surface.overhang();
        int maxAcross = (alongDepth ? width : depth) - 1 - minAcross;
        if (maxAcross < minAcross) {
            String reason = "degenerate_gable_span";
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, roofId, reason),
                        new ComponentTrace(kindId, "FAILED", 0, 0, 1, reason, List.of(), List.of()));
            }
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, 1, reason, List.of(), List.of()));
        }

        int[] endPlanes = new int[]{
                (alongDepth ? baseZ : baseX) + inset,
                (alongDepth ? (baseZ + depth - 1) : (baseX + width - 1)) - inset
        };
        List<String> validTargetLabels = isXieshan
                ? List.of("gable_start", "gable_end")
                : (alongDepth ? List.of("gable_north", "gable_south") : List.of("gable_west", "gable_east"));

        // Task 4: Validate explicit target_ids (fail in strict mode, warn in non-strict mode).
        List<String> unknownTargets = new ArrayList<>();
        if (!spec.targetIds().isEmpty()) {
            for (String tid : spec.targetIds()) {
                if (!validTargetLabels.contains(tid.toLowerCase(Locale.ROOT))) {
                    unknownTargets.add(tid);
                }
            }
            if (!unknownTargets.isEmpty()) {
                String reason = "invalid_gable_target_ids:" + String.join(",", unknownTargets);
                if (spec.strictAttachment()) {
                    return new ExecOutcome(unattachableGap(roofId, kindId, String.join(",", unknownTargets), reason),
                            new ComponentTrace(kindId, "FAILED", 0, 0, unknownTargets.size(), reason, List.of(), List.of()));
                }
                warnings.add("unknown gable_infill target_ids on " + roofId + ": " + unknownTargets);
            }
        }

        // Check retained GABLE_EDGE topology so completely occluded gable ends in composite roofs are not filled.
        List<RoofTopology.RoofEdge> retainedGableEdges = topo.edgesOfKind(RoofTopology.EdgeKind.GABLE_EDGE);

        int placedVoxels = 0;
        int placedInstances = 0;
        int omittedCount = 0;
        List<String> usedLabels = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        String mat = spec.material();
        Set<String> requestedLower = new LinkedHashSet<>();
        for (String tid : spec.targetIds()) requestedLower.add(tid.toLowerCase(Locale.ROOT));

        for (int endIdx = 0; endIdx < endPlanes.length; endIdx++) {
            String endName = validTargetLabels.get(endIdx);
            if (!requestedLower.isEmpty() && !requestedLower.contains(endName)) continue;
            usedLabels.add(endName);
            int planeCoord = endPlanes[endIdx];
            int planeVoxels = 0;
            int planeOccludedCols = 0;
            int planeTotalCols = 0;

            for (int a = minAcross; a <= maxAcross; a++) {
                int wx = alongDepth ? (baseX + a) : planeCoord;
                int wz = alongDepth ? planeCoord : (baseZ + a);
                if (!surface.contains(wx, wz)) continue;
                planeTotalCols++;
                if (occludedColumns != null && occludedColumns.contains(new BlockPos(wx, 0, wz))) {
                    planeOccludedCols++;
                    omittedCount++;
                    continue;
                }
                // Prefer actual retained roof shell top Y in this column if available; fall back to continuous surface.
                int[] colBounds = roofYBoundsByXz.get(MassBooleanComposition.pack2(wx, wz));
                int topY;
                if (colBounds != null) {
                    topY = colBounds[1] - 1;
                } else {
                    // If the entire roof shell was occluded/carved in this column on a composite roof, skip it.
                    if (!retainedGableEdges.isEmpty() && !roofYBoundsByXz.isEmpty()) {
                        planeOccludedCols++;
                        omittedCount++;
                        continue;
                    }
                    topY = (int) Math.floor(surface.evaluateHeight(wx, wz)) - 1;
                }
                if (topY < baseY) continue;

                for (int y = baseY; y <= topY; y++) {
                    BlockPos pos = new BlockPos(wx, y, wz);
                    long key = MassBooleanComposition.pack3(wx, y, wz);
                    if (placed.containsKey(key)) continue;
                    if (occupancy != null && occupancy.placeAt(pos) != null) continue;
                    if (voids != null && voids.isProtected(wx, y, wz)) {
                        omittedCount++;
                        continue;
                    }
                    BlockPatch patch = new BlockPatch(BlockPatch.PLACE, wx, y, wz, mat);
                    BlockState st = BlockPatchTargetResolver.resolve(patch);
                    if (st == null || st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty()) {
                        if (spec.strictAttachment()) {
                            return new ExecOutcome(unattachableGap(roofId, kindId, endName, "unresolvable_block:" + mat),
                                    new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                            "unresolvable_block", usedLabels, voxelEvidence));
                        }
                        omittedCount++;
                        continue;
                    }
                    placed.put(key, patch);
                    placedStateByKey.put(key, st);
                    voxelEvidence.add(voxelMap(wx, y, wz, mat));
                    placedVoxels++;
                    planeVoxels++;
                }
            }
            if (planeVoxels > 0) {
                placedInstances++;
            } else if (planeTotalCols > 0 && planeOccludedCols == planeTotalCols) {
                String reason = "gable_region_occluded:" + endName;
                if (spec.strictAttachment()) {
                    return new ExecOutcome(unattachableGap(roofId, kindId, endName, reason),
                            new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                    reason, usedLabels, voxelEvidence));
                }
                warnings.add("gable_infill " + endName + " on " + roofId + " fully occluded by composite roof");
            }
        }
        String status = placedVoxels > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedInstances, placedVoxels, omittedCount, "", usedLabels, voxelEvidence));
    }

    // ── Tasks 1, 2, 3: Eave Trim & Edge Sweep (Tangent Normals + Physical Support + Step Bridging) ─

    private static ExecOutcome executeEdgeSweep(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            Map<Long, BlockState> roofStateByKey,
            Map<Long, int[]> roofYBoundsByXz,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Set<String> suppressedEdgeIds,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        List<RoofTopology.EdgeKind> defaultKinds = spec.kind() == RoofTopologyComponentContract.Kind.EAVE_TRIM
                ? List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.INNER_EAVE)
                : List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.GABLE_EDGE);
        EdgeSelection sel = selectEdges(topo, spec, defaultKinds, suppressedEdgeIds);
        if (!sel.missingIds().isEmpty()) {
            String reason = "missing_target_ids:" + String.join(",", sel.missingIds());
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, String.join(",", sel.missingIds()), reason),
                        new ComponentTrace(kindId, "FAILED", 0, 0, sel.missingIds().size(), reason, List.of(), List.of()));
            }
            warnings.add("unknown target_ids for " + kindId + ": " + sel.missingIds());
        }
        if (sel.edges().isEmpty()) {
            warnings.add("no matching edges for " + kindId + " on roof " + roofId);
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, 0, "no_matching_edges", List.of(), List.of()));
        }

        int placedVoxels = 0;
        int placedEdges = 0;
        int omittedCount = 0;
        String lastReason = "";
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        Set<Long> specCreatedKeys = new LinkedHashSet<>();

        for (RoofTopology.RoofEdge edge : sel.edges()) {
            usedIds.add(edge.id());
            var samples = RoofRidgeCurveSampler.sample(edge, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0);
            // Task 0.1 + D.1 Task 0.5: Track ALL columns from previous sample and split retained voxels into
            // contiguous segments, recording ONLY keys newly created by THIS segment (createdKeys) alongside
            // per-lane keys so rollback NEVER deletes shared corners owned by prior edges or specs AND rolls
            // back all lanes of a multi-width segment atomically!
            record SweepSegment(Map<Integer, List<Long>> laneKeys, List<Long> createdKeys) {}
            Map<Integer, List<int[]>> prevColsByLane = new HashMap<>(); // lane -> list of [x, baseY, z, colH]
            List<SweepSegment> retainedSegments = new ArrayList<>();
            Map<Integer, List<Long>> currentSegmentByLane = new LinkedHashMap<>();
            List<Long> currentSegmentCreated = new ArrayList<>();
            int edgeVoxels = 0;
            int edgeOmitted = 0;

            for (var sample : samples) {
                RoofTopology.Point3d pt = sample.continuousPoint();
                int[] outDir = resolveEdgeOutwardUnitStep(edge, pt, sample.tangent(), surface);
                List<BlockPos> sampleCols = sample.footprintColumns().isEmpty()
                        ? List.of(new BlockPos((int) Math.round(pt.x()), 0, (int) Math.round(pt.z())))
                        : sample.footprintColumns();
                Map<Integer, List<int[]>> curSampleColsByLane = new HashMap<>();

                for (BlockPos col : sampleCols) {
                    int rx = col.getX();
                    int rz = col.getZ();
                    if (isSampleClippedOrOccluded(edge, sample, rx, rz, occludedColumns)) {
                        String reason = "clipped_or_occluded_edge_sample";
                        if (spec.strictAttachment()) {
                            return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), reason),
                                    new ComponentTrace(kindId, "FAILED", placedEdges, placedVoxels, omittedCount + 1, reason, usedIds, voxelEvidence));
                        }
                        omittedCount++;
                        edgeOmitted++;
                        lastReason = reason;
                        if (!currentSegmentByLane.isEmpty()) {
                            retainedSegments.add(new SweepSegment(currentSegmentByLane, currentSegmentCreated));
                            currentSegmentByLane = new LinkedHashMap<>();
                            currentSegmentCreated = new ArrayList<>();
                        }
                        prevColsByLane.clear();
                        continue;
                    }

                    int baseBx = rx + outDir[0] * spec.outwardOffset();
                    int baseBz = rz + outDir[1] * spec.outwardOffset();
                    int baseBy = resolveAnchoredY(rx, rz, pt.y(), spec.verticalOffset(), roofYBoundsByXz, occupancy);

                    List<RoofComponentSupportUtil.VoxelCandidate> slice = new ArrayList<>();
                    Map<Integer, int[]> curBaseByLane = new HashMap<>();
                    for (int w = 0; w < spec.width(); w++) {
                        int wx = baseBx + outDir[0] * w;
                        int wz = baseBz + outDir[1] * w;
                        int colH = (spec.profile() == RoofTopologyComponentContract.SweepProfile.STEPPED && w > 0)
                                ? Math.max(1, spec.height() - w) : spec.height();
                        int[] curEntry = new int[]{wx, baseBy, wz, colH};
                        curBaseByLane.put(w, curEntry);
                        curSampleColsByLane.computeIfAbsent(w, k -> new ArrayList<>()).add(curEntry);
                        for (int dy = 0; dy < colH; dy++) {
                            String blk = resolveSweepBlock(spec, dy, colH);
                            slice.add(new RoofComponentSupportUtil.VoxelCandidate(wx, baseBy + dy, wz, blk));
                        }
                        // Task 0.1: Search ALL columns from the previous sample (and earlier columns in this
                        // sample) for an adjacent neighbor (|dx|<=1, |dz|<=1) so diagonal valleys always bridge!
                        int[] prev = findNearestAdjacentPrev(prevColsByLane.get(w), curSampleColsByLane.get(w), wx, wz);
                        if (prev != null && (prev[0] != wx || prev[2] != wz)
                                && Math.abs(baseBy - prev[1]) >= 1) {
                            addSweepVerticalBridge(slice, prev[0], prev[1], prev[2], prev[3], wx, baseBy, wz, colH, spec);
                        }
                    }

                    var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                            slice, roofStateByKey, occupancy, voids, placed, placedStateByKey, false, ownershipScope);
                    if (!phys.valid()) {
                        if ("already_placed".equals(phys.failureReason())) {
                            continue;
                        }
                        boolean softBlockedEaveTrim = spec.kind() == RoofTopologyComponentContract.Kind.EAVE_TRIM
                                && "blocked_by_occupied_structure".equals(phys.failureReason());
                        if (spec.strictAttachment() && !softBlockedEaveTrim) {
                            return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), phys.failureReason()),
                                    new ComponentTrace(kindId, "FAILED", placedEdges, placedVoxels, omittedCount + 1,
                                            phys.failureReason(), usedIds, voxelEvidence));
                        }
                        omittedCount++;
                        edgeOmitted++;
                        lastReason = phys.failureReason();
                        if (!currentSegmentByLane.isEmpty()) {
                            retainedSegments.add(new SweepSegment(currentSegmentByLane, currentSegmentCreated));
                            currentSegmentByLane = new LinkedHashMap<>();
                            currentSegmentCreated = new ArrayList<>();
                        }
                        prevColsByLane.clear();
                        continue;
                    }
                    // Record which keys are newly created (not pre-existing in placed) BEFORE committing.
                    List<Long> sliceNewlyCreated = new ArrayList<>(slice.size());
                    for (var cv : slice) {
                        long k = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
                        if (!placed.containsKey(k)) {
                            sliceNewlyCreated.add(k);
                        }
                    }
                    int committed = commitPhysicalUnit(slice, placed, placedStateByKey, voxelEvidence);
                    for (long k : sliceNewlyCreated) {
                        if (placed.containsKey(k)) {
                            currentSegmentCreated.add(k);
                            specCreatedKeys.add(k);
                        }
                    }
                    placedVoxels += committed;
                    edgeVoxels += committed;

                    if (spec.width() == 1) {
                        List<Long> lane0 = currentSegmentByLane.computeIfAbsent(0, k -> new ArrayList<>());
                        for (var cv : slice) {
                            lane0.add(MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z()));
                        }
                    } else {
                        for (var laneEntry : curBaseByLane.entrySet()) {
                            int lane = laneEntry.getKey();
                            int[] cur = laneEntry.getValue();
                            for (var cv : slice) {
                                if (cv.x() == cur[0] && cv.z() == cur[2]) {
                                    currentSegmentByLane.computeIfAbsent(lane, k -> new ArrayList<>())
                                            .add(MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z()));
                                }
                            }
                        }
                    }
                }
                if (!curSampleColsByLane.isEmpty()) {
                    prevColsByLane.clear();
                    prevColsByLane.putAll(curSampleColsByLane);
                }
            }
            if (!currentSegmentByLane.isEmpty()) {
                retainedSegments.add(new SweepSegment(currentSegmentByLane, currentSegmentCreated));
            }

            // Task 0.1 + D.1 Task 0.5 + D.2 Task 0.7: Validate EVERY retained segment; on failure, roll back ONLY
            // createdKeys atomically across all lanes, and re-verify remaining segments until fixed point so no
            // later segment can remain dangling on a rolled-back earlier segment!
            boolean rolledBackAny = false;
            Set<Integer> rolledBackSegIndices = new HashSet<>();
            boolean changed = true;
            while (changed) {
                changed = false;
                for (int sIdx = 0; sIdx < retainedSegments.size(); sIdx++) {
                    if (rolledBackSegIndices.contains(sIdx)) continue;
                    var seg = retainedSegments.get(sIdx);
                    String segFailReason = null;
                    boolean segIsolated = false;
                    for (var laneEntry : seg.laneKeys().entrySet()) {
                        List<Long> keys = laneEntry.getValue();
                        List<BlockPatch> lanePatches = new ArrayList<>(keys.size());
                        for (long k : keys) {
                            BlockPatch bp = placed.get(k);
                            if (bp != null) lanePatches.add(bp);
                        }
                        boolean isolatedDebris = edgeOmitted > 0 && samples.size() >= 3 && lanePatches.size() == 1;
                        if (isolatedDebris && !spec.strictAttachment()) {
                            segIsolated = true;
                            segFailReason = "omitted_isolated_fragment:" + edge.id();
                            break;
                        }
                        if (lanePatches.size() < 2) continue;
                        var conn = RoofRidgeComponentExecutor.inspectConnectivity(lanePatches);
                        if (!conn.isSingleConnectedNetwork()) {
                            segFailReason = "discontinuous_sweep:" + edge.id() + ":lane" + laneEntry.getKey()
                                    + "(visual=" + conn.visualConnectedComponents()
                                    + ",physical=" + conn.physicalConnectedComponents() + ")";
                            break;
                        }
                    }
                    // Task 0.7: If an earlier rollback occurred, re-check that this segment still has valid
                    // external physical support (not relying solely on rolled-back voxels).
                    if (segFailReason == null && rolledBackAny && !seg.createdKeys().isEmpty()) {
                        List<RoofComponentSupportUtil.VoxelCandidate> recheck = new ArrayList<>(seg.createdKeys().size());
                        for (long k : seg.createdKeys()) {
                            BlockPatch bp = placed.get(k);
                            if (bp != null) {
                                recheck.add(new RoofComponentSupportUtil.VoxelCandidate(bp.dx(), bp.dy(), bp.dz(), bp.targetBlock()));
                            }
                        }
                        if (!recheck.isEmpty()) {
                            Map<Long, BlockPatch> withoutSeg = new HashMap<>(placed);
                            Map<Long, BlockState> withoutSegStates = new HashMap<>(placedStateByKey);
                            for (long k : seg.createdKeys()) {
                                withoutSeg.remove(k);
                                withoutSegStates.remove(k);
                            }
                            var rePhys = RoofComponentSupportUtil.validatePhysicalUnit(
                                    recheck, roofStateByKey, occupancy, voids, withoutSeg, withoutSegStates, false, ownershipScope);
                            if (!rePhys.valid()) {
                                segFailReason = "lost_support_after_rollback:" + rePhys.failureReason();
                            }
                        }
                    }
                    if (segFailReason != null) {
                        if (spec.strictAttachment() && !segIsolated) {
                            return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), segFailReason),
                                    new ComponentTrace(kindId, "FAILED", placedEdges, placedVoxels, omittedCount + 1,
                                            segFailReason, usedIds, voxelEvidence));
                        }
                        rolledBackSegIndices.add(sIdx);
                        for (long k : seg.createdKeys()) {
                            if (placed.remove(k) != null) {
                                placedStateByKey.remove(k);
                                specCreatedKeys.remove(k);
                                placedVoxels--;
                                edgeVoxels--;
                                omittedCount++;
                                rolledBackAny = true;
                                changed = true;
                            }
                        }
                        if (!segIsolated) {
                            warnings.add("rolled back discontinuous sweep segment on " + edge.id() + ": " + segFailReason);
                        }
                        lastReason = segFailReason;
                    }
                }
            }
            if (edgeVoxels > 0) placedEdges++;
            if (rolledBackAny) {
                voxelEvidence.clear();
                for (long k : specCreatedKeys) {
                    BlockPatch bp = placed.get(k);
                    if (bp != null) voxelEvidence.add(voxelMap(bp.dx(), bp.dy(), bp.dz(), bp.targetBlock()));
                }
            }
        }
        String status = placedVoxels > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedEdges, placedVoxels, omittedCount, lastReason, usedIds, voxelEvidence));
    }

    private static int[] findNearestAdjacentPrev(List<int[]> prevCols, List<int[]> curCols, int wx, int wz) {
        int[] best = null;
        int bestDist = Integer.MAX_VALUE;
        if (prevCols != null) {
            for (int[] c : prevCols) {
                int dx = Math.abs(c[0] - wx), dz = Math.abs(c[2] - wz);
                if (dx <= 1 && dz <= 1 && (dx + dz) > 0 && (dx + dz) < bestDist) {
                    bestDist = dx + dz;
                    best = c;
                }
            }
        }
        if (best != null) return best;
        if (curCols != null) {
            for (int[] c : curCols) {
                int dx = Math.abs(c[0] - wx), dz = Math.abs(c[2] - wz);
                if (dx <= 1 && dz <= 1 && (dx + dz) > 0 && (dx + dz) < bestDist) {
                    bestDist = dx + dz;
                    best = c;
                }
            }
        }
        return best;
    }

    private static void addSweepVerticalBridge(
            List<RoofComponentSupportUtil.VoxelCandidate> slice,
            int prevX, int prevBaseY, int prevZ, int prevH,
            int curX, int curBaseY, int curZ, int curH,
            RoofTopologyComponentContract.Spec spec
    ) {
        String bridgeBlk = resolveSweepBlock(spec, 0, Math.max(2, spec.height()));
        if (curBaseY > prevBaseY) {
            int startY = prevBaseY + prevH;
            for (int y = startY; y <= curBaseY; y++) {
                slice.add(new RoofComponentSupportUtil.VoxelCandidate(prevX, y, prevZ, bridgeBlk));
            }
        } else if (prevBaseY > curBaseY) {
            int startY = curBaseY + curH;
            for (int y = startY; y <= prevBaseY; y++) {
                slice.add(new RoofComponentSupportUtil.VoxelCandidate(curX, y, curZ, bridgeBlk));
            }
        }
    }

    // ── Tasks 1, 2, 5, 6: Generic Component Array (Arc-Length Spaced Instances) ──────────────────

    private static ExecOutcome executeComponentArray(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            Map<Long, BlockState> roofStateByKey,
            Map<Long, int[]> roofYBoundsByXz,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Set<String> suppressedEdgeIds,
            ComponentLibrarySnapshot snapshot,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        EdgeSelection sel = selectEdges(topo, spec, List.of(RoofTopology.EdgeKind.EAVE, RoofTopology.EdgeKind.INNER_EAVE), suppressedEdgeIds);
        if (!sel.missingIds().isEmpty()) {
            String reason = "missing_target_ids:" + String.join(",", sel.missingIds());
            if (spec.strictAttachment()) {
                return new ExecOutcome(unattachableGap(roofId, kindId, String.join(",", sel.missingIds()), reason),
                        new ComponentTrace(kindId, "FAILED", 0, 0, sel.missingIds().size(), reason, List.of(), List.of()));
            }
            warnings.add("unknown target_ids for " + kindId + ": " + sel.missingIds());
        }
        if (sel.edges().isEmpty()) {
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, 0, "no_matching_edges", List.of(), List.of()));
        }

        // Task 1 (D.0): Read ONLY frozen ExecutableAsset from immutable snapshot (never mutable AssetLibrary.getAsset).
        ComponentLibrarySnapshot.ExecutableAsset execAsset = null;
        if (spec.assetId() != null && !spec.assetId().isBlank()) {
            execAsset = snapshot.findExecutable(spec.assetId()).orElse(null);
            if (execAsset == null) {
                return new ExecOutcome(new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Unknown or non-executable snapshot asset_id '" + spec.assetId() + "' on roof " + roofId,
                        "components[].params.roof_topology_components",
                        List.of("Use an executable asset_id from ComponentLibrarySnapshot or omit asset_id")),
                        new ComponentTrace(kindId, "FAILED", 0, 0, 1, "unknown_asset_id:" + spec.assetId(), List.of(), List.of()));
            }
            ExecOutcome capFail = validateAssetTransformCapabilities(roofId, kindId, spec, execAsset);
            if (capFail != null) return capFail;
        }

        int placedInstances = 0;
        int placedVoxels = 0;
        int omittedCount = 0;
        String lastReason = "";
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();

        for (RoofTopology.RoofEdge edge : sel.edges()) {
            usedIds.add(edge.id());
            var rawSamples = RoofRidgeCurveSampler.sample(edge, RoofRidgeComponentContract.PlacementMode.ARRAY, spec.spacing());
            List<RoofRidgeCurveSampler.CurveSample> filtered = applyEndpointPolicy(rawSamples, spec.endpointPolicy());
            for (var sample : filtered) {
                RoofTopology.Point3d pt = sample.continuousPoint();
                int rx = (int) Math.round(pt.x());
                int rz = (int) Math.round(pt.z());
                if (isSampleClippedOrOccluded(edge, sample, rx, rz, occludedColumns)) {
                    String reason = "clipped_or_occluded_edge_sample";
                    if (spec.strictAttachment()) {
                        return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), reason),
                                new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1, reason, usedIds, voxelEvidence));
                    }
                    omittedCount++;
                    lastReason = reason;
                    continue;
                }

                int[] outDir = resolveEdgeOutwardUnitStep(edge, pt, sample.tangent(), surface);
                Direction facing = rotateCardinal(directionFromStep(outDir[0], outDir[1]), spec.rotationSteps());
                // Phase D.2 Task 0.6 / Phase E.0 Task 0.6: Check FINAL computed asset facing against exact allowedFacings & supportsRotation!
                if (execAsset != null && !execAsset.isFacingAllowed(facing)) {
                    return new ExecOutcome(new CapabilityGap(
                            "E_ROOF_COMPONENT_UNSUPPORTED",
                            "Asset '" + spec.assetId() + "' on roof " + roofId
                                    + " does not allow final facing=" + facing
                                    + (execAsset.allowedFacings().isEmpty() ? " (supportsRotation=false)" : " (allowed=" + execAsset.allowedFacings() + ")"),
                            "components[].params.roof_topology_components",
                            List.of("Target only allowed facings or use an asset with supportsRotation=true")),
                            new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                    "asset_final_rotation_unsupported:" + facing, usedIds, voxelEvidence));
                }
                int anchorY = resolveAnchoredY(rx, rz, pt.y(), spec.verticalOffset(), roofYBoundsByXz, occupancy);
                BlockPos anchor = new BlockPos(
                        rx + outDir[0] * spec.outwardOffset(),
                        anchorY,
                        rz + outDir[1] * spec.outwardOffset());

                List<RoofComponentSupportUtil.VoxelCandidate> unit = execAsset != null
                        ? toPhysicalCandidates(buildExecutableAssetCandidates(execAsset, anchor, facing, spec.mirrorX(), spec.material(), spec.materialOverrides()))
                        : buildGenericUnitCandidates(anchor, outDir, spec);
                var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                        unit, roofStateByKey, occupancy, voids, placed, placedStateByKey, true, ownershipScope);
                if (!phys.valid()) {
                    if (spec.strictAttachment()) {
                        return new ExecOutcome(unattachableGap(roofId, kindId, edge.id(), phys.failureReason()),
                                new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                        phys.failureReason(), usedIds, voxelEvidence));
                    }
                    omittedCount++;
                    lastReason = phys.failureReason();
                    warnings.add("omitted atomic array instance on " + edge.id() + ": " + phys.failureReason());
                    continue;
                }
                placedVoxels += commitPhysicalUnit(unit, placed, placedStateByKey, voxelEvidence);
                placedInstances++;
            }
        }
        String status = placedVoxels > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedInstances, placedVoxels, omittedCount, lastReason, usedIds, voxelEvidence));
    }

    // ── Tasks 1, 5, 6: Library Instance (Vertex AND Edge Attachment Domains) ─────────────────────

    private static ExecOutcome executeLibraryInstance(
            String roofId,
            RoofTopologyComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedRoofSurface surface,
            Map<Long, BlockState> roofStateByKey,
            Map<Long, int[]> roofYBoundsByXz,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Set<String> suppressedEdgeIds,
            ComponentLibrarySnapshot snapshot,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        ComponentLibrarySnapshot.ExecutableAsset execAsset = snapshot.findExecutable(spec.assetId()).orElse(null);
        if (execAsset == null) {
            return new ExecOutcome(new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "Unknown or non-executable snapshot asset_id '" + spec.assetId() + "' on roof " + roofId,
                    "components[].params.roof_topology_components",
                    List.of("Use an executable asset_id from ComponentLibrarySnapshot such as chinese_dougong_small or chinese_eave_detail")),
                    new ComponentTrace(kindId, "FAILED", 0, 0, 1, "unknown_asset_id:" + spec.assetId(), List.of(), List.of()));
        }
        ExecOutcome capFail = validateAssetTransformCapabilities(roofId, kindId, spec, execAsset);
        if (capFail != null) return capFail;

        // Task 5: Actually execute attachment_domain="edge" on library_instance!
        if (spec.attachmentDomain() == RoofTopologyComponentContract.AttachmentDomain.EDGE) {
            return executeComponentArray(roofId, spec, topo, surface, roofStateByKey, roofYBoundsByXz,
                    occludedColumns, occupancy, voids, suppressedEdgeIds, snapshot, ownershipScope, placed, placedStateByKey, warnings);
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
                                new ComponentTrace(kindId, "FAILED", 0, 0, 1, "missing_target_vertex", List.of(), List.of()));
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
            return new ExecOutcome(null, new ComponentTrace(kindId, "SKIPPED", 0, 0, 0, "no_target_vertices", List.of(), List.of()));
        }

        int placedInstances = 0;
        int placedVoxels = 0;
        int omittedCount = 0;
        String lastReason = "";
        List<String> usedIds = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();

        for (RoofTopology.RoofVertex v : targets) {
            usedIds.add(v.id());
            RoofTopology.Point3d pt = v.designPosition();
            int rx = (int) Math.round(pt.x());
            int rz = (int) Math.round(pt.z());
            if ((v.binding() != null && (v.binding().status() == RoofTopology.SurfaceBindingStatus.CLIPPED_OUT
                    || v.binding().status() == RoofTopology.SurfaceBindingStatus.OCCLUDED_BY_HOST))
                    || (occludedColumns != null && occludedColumns.contains(new BlockPos(rx, 0, rz)))) {
                String reason = "clipped_or_occluded_vertex:" + v.id();
                if (spec.strictAttachment()) {
                    return new ExecOutcome(unattachableGap(roofId, kindId, v.id(), reason),
                            new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1, reason, usedIds, voxelEvidence));
                }
                omittedCount++;
                lastReason = reason;
                continue;
            }

            int[] outDir = resolveOutwardUnitStep(pt, v.tangent(), surface);
            Direction facing = rotateCardinal(directionFromStep(outDir[0], outDir[1]), spec.rotationSteps());
            // Phase D.2 Task 0.6: Check FINAL computed asset facing against supportsRotation!
            if (!execAsset.metadata().supportsRotation() && facing != Direction.NORTH) {
                return new ExecOutcome(new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Asset '" + spec.assetId() + "' on roof " + roofId
                                + " has supportsRotation=false but vertex '" + v.id()
                                + "' requires final facing=" + facing,
                        "components[].params.roof_topology_components",
                        List.of("Target only north-facing anchors or use an asset with supportsRotation=true")),
                        new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                "asset_final_rotation_unsupported:" + facing, usedIds, voxelEvidence));
            }
            int anchorY = resolveAnchoredY(rx, rz, pt.y(), spec.verticalOffset(), roofYBoundsByXz, occupancy);
            BlockPos anchor = new BlockPos(
                    rx + outDir[0] * spec.outwardOffset(),
                    anchorY,
                    rz + outDir[1] * spec.outwardOffset());
            List<RoofComponentSupportUtil.VoxelCandidate> unit = toPhysicalCandidates(buildExecutableAssetCandidates(
                    execAsset, anchor, facing, spec.mirrorX(), spec.material(), spec.materialOverrides()));
            var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                    unit, roofStateByKey, occupancy, voids, placed, placedStateByKey, true, ownershipScope);
            if (!phys.valid()) {
                if (spec.strictAttachment()) {
                    return new ExecOutcome(unattachableGap(roofId, kindId, v.id(), phys.failureReason()),
                            new ComponentTrace(kindId, "FAILED", placedInstances, placedVoxels, omittedCount + 1,
                                    phys.failureReason(), usedIds, voxelEvidence));
                }
                omittedCount++;
                lastReason = phys.failureReason();
                continue;
            }
            placedVoxels += commitPhysicalUnit(unit, placed, placedStateByKey, voxelEvidence);
            placedInstances++;
        }
        String status = placedVoxels > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new ExecOutcome(null, new ComponentTrace(kindId, status, placedInstances, placedVoxels, omittedCount, lastReason, usedIds, voxelEvidence));
    }

    // ── Task 6: Unified AssetLibrary Transform (delegates to AssetBlockTransform) ────────────────

    public static List<CandidateVoxel> buildExecutableAssetCandidates(
            ComponentLibrarySnapshot.ExecutableAsset asset,
            BlockPos anchor,
            Direction facing,
            boolean mirrorX,
            String primaryMaterial,
            Map<String, String> overrides
    ) {
        int[] offset = AssetBlockTransform.computeAnchorOffset(asset.anchor(), asset.sizeArray());
        Direction relFacing = asset.relativeFacingFor(facing);
        List<CandidateVoxel> out = new ArrayList<>(asset.blocks().size());
        for (ComponentLibrarySnapshot.FrozenBlock b : asset.blocks()) {
            int dx = b.pos().get(0) - offset[0];
            int dy = b.pos().get(1) - offset[1];
            int dz = b.pos().get(2) - offset[2];
            int[] transformed = AssetBlockTransform.transformOffset(dx, dy, dz, relFacing, mirrorX);
            String baseBlock = resolveAssetBlockType(b.type(), primaryMaterial, overrides);
            String stateStr = AssetBlockTransform.applyAndTransformStateString(baseBlock, b.state(), relFacing, mirrorX, false);
            out.add(new CandidateVoxel(anchor.getX() + transformed[0], anchor.getY() + transformed[1], anchor.getZ() + transformed[2], stateStr));
        }
        return out;
    }

    public static List<CandidateVoxel> buildAssetCandidates(
            AssetDefinition asset,
            BlockPos anchor,
            Direction facing,
            boolean mirrorX,
            String primaryMaterial,
            Map<String, String> overrides
    ) {
        int[] offset = AssetBlockTransform.computeAnchorOffset(asset.anchor, asset.size);
        List<CandidateVoxel> out = new ArrayList<>(asset.blocks.size());
        for (AssetDefinition.AssetBlock b : asset.blocks) {
            int dx = b.pos[0] - offset[0];
            int dy = b.pos[1] - offset[1];
            int dz = b.pos[2] - offset[2];
            int[] transformed = AssetBlockTransform.transformOffset(dx, dy, dz, facing, mirrorX);
            String baseBlock = resolveAssetBlockType(b.type, primaryMaterial, overrides);
            String stateStr = AssetBlockTransform.applyAndTransformStateString(baseBlock, b.state, facing, mirrorX);
            out.add(new CandidateVoxel(anchor.getX() + transformed[0], anchor.getY() + transformed[1], anchor.getZ() + transformed[2], stateStr));
        }
        return out;
    }

    private static List<RoofComponentSupportUtil.VoxelCandidate> toPhysicalCandidates(List<CandidateVoxel> list) {
        List<RoofComponentSupportUtil.VoxelCandidate> out = new ArrayList<>(list.size());
        for (CandidateVoxel cv : list) {
            out.add(new RoofComponentSupportUtil.VoxelCandidate(cv.x(), cv.y(), cv.z(), cv.blockState()));
        }
        return out;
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

    private static List<RoofComponentSupportUtil.VoxelCandidate> buildGenericUnitCandidates(
            BlockPos anchor, int[] outDir, RoofTopologyComponentContract.Spec spec
    ) {
        List<RoofComponentSupportUtil.VoxelCandidate> unit = new ArrayList<>();
        for (int w = 0; w < spec.width(); w++) {
            int wx = anchor.getX() + outDir[0] * w;
            int wz = anchor.getZ() + outDir[1] * w;
            // Task 5: Execute profile=STEPPED cleanly on generic component_array too!
            int colH = (spec.profile() == RoofTopologyComponentContract.SweepProfile.STEPPED && w > 0)
                    ? Math.max(1, spec.height() - w) : spec.height();
            for (int dy = 0; dy < colH; dy++) {
                unit.add(new RoofComponentSupportUtil.VoxelCandidate(wx, anchor.getY() + dy, wz, resolveSweepBlock(spec, dy, colH)));
            }
        }
        return unit;
    }

    private static String resolveSweepBlock(RoofTopologyComponentContract.Spec spec, int dy, int colH) {
        String mat = spec.material();
        if (spec.profile() == RoofTopologyComponentContract.SweepProfile.SLAB_CAP && dy == colH - 1 && !mat.contains("[")) {
            String slab = RoofRidgeComponentContract.resolveRegisteredSlabVariant(mat);
            if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        }
        return mat;
    }

    private static int commitPhysicalUnit(
            List<RoofComponentSupportUtil.VoxelCandidate> unit,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            List<Map<String, Object>> voxelEvidence
    ) {
        int added = 0;
        for (var cv : unit) {
            long key = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (placed.containsKey(key)) continue;
            BlockPatch patch = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(patch);
            placed.put(key, patch);
            if (st != null) placedStateByKey.put(key, st);
            voxelEvidence.add(voxelMap(cv.x(), cv.y(), cv.z(), cv.blockState()));
            added++;
        }
        return added;
    }

    // ── Task 2: True Local-Tangent + Domain-Probe Outward Normal ─────────────────────────────────

    /**
     * Resolves the horizontal outward unit step from the local curve tangent and real
     * {@link ResolvedRoofSurface#contains(double, double)} domain probing.
     *
     * <p>Never relies on AABB-center vectors: works accurately on non-square rectangles (e.g. 12×30),
     * all 4 L-HIP cutout orientations + concave corners, off-center courtyards (INNER_EAVE points into
     * the courtyard opening), and curved/corner-lifted eaves.
     */
    /**
     * Task 0.3 (D.0): Canonical shared-edge local frame — for shared {@code intersection_} edges,
     * derives the normal from a canonical world-sorted start→end direction so swapping roof IDs or
     * {@code components[]} order produces the exact same outward direction regardless of which roof executes.
     */
    private static int[] resolveEdgeOutwardUnitStep(
            RoofTopology.RoofEdge edge,
            RoofTopology.Point3d pt,
            RoofTopology.Vec3d tan,
            ResolvedRoofSurface surface
    ) {
        if (edge != null && edge.id() != null && edge.id().startsWith("intersection_")
                && edge.continuousCurve().size() >= 2) {
            RoofTopology.Point3d a = edge.continuousCurve().getFirst();
            RoofTopology.Point3d b = edge.continuousCurve().getLast();
            boolean flip = (a.x() > b.x() + 1e-6) || (Math.abs(a.x() - b.x()) <= 1e-6 && a.z() > b.z() + 1e-6);
            double dx = flip ? (a.x() - b.x()) : (b.x() - a.x());
            double dz = flip ? (a.z() - b.z()) : (b.z() - a.z());
            double len = Math.hypot(dx, dz);
            if (len > 1e-6) {
                return discretizeCardinal(-dz / len, dx / len);
            }
        }
        return resolveOutwardUnitStep(pt, tan, surface);
    }

    public static int[] resolveOutwardUnitStep(
            RoofTopology.Point3d pt,
            RoofTopology.Vec3d tan,
            ResolvedRoofSurface surface
    ) {
        double tx = tan == null ? 0.0 : tan.x();
        double tz = tan == null ? 0.0 : tan.z();
        double tLen = Math.hypot(tx, tz);
        if (tLen > 1e-6 && surface != null) {
            double ux = tx / tLen;
            double uz = tz / tLen;
            // Two horizontal normals perpendicular to the tangent:
            double n1x = -uz, n1z = ux;
            double n2x = uz, n2z = -ux;
            for (double alongShift : new double[]{0.0, -1.0, 1.0, -0.5, 0.5}) {
                double bx = pt.x() + ux * alongShift;
                double bz = pt.z() + uz * alongShift;
                if (alongShift != 0.0 && !surface.contains(bx, bz)) continue;
                for (double probe : new double[]{0.55, 1.05, 1.55}) {
                    boolean in1 = surface.contains(bx + n1x * probe, bz + n1z * probe);
                    boolean in2 = surface.contains(bx + n2x * probe, bz + n2z * probe);
                    if (!in1 && in2) return discretizeCardinal(n1x, n1z);
                    if (!in2 && in1) return discretizeCardinal(n2x, n2z);
                }
            }
        }
        // Corner vertex / zero-tangent fallback: probe the 4 cardinal directions directly against domain.
        if (surface != null) {
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : dirs) {
                boolean outEmpty = !surface.contains(pt.x() + d[0] * 0.65, pt.z() + d[1] * 0.65);
                boolean inSolid = surface.contains(pt.x() - d[0] * 0.65, pt.z() - d[1] * 0.65);
                if (outEmpty && inSolid) return d;
            }
            for (int[] d : dirs) {
                if (!surface.contains(pt.x() + d[0] * 0.65, pt.z() + d[1] * 0.65)) return d;
            }
        }
        if (tLen > 1e-6) return discretizeCardinal(-tz / tLen, tx / tLen);
        return new int[]{0, -1};
    }

    private static int[] discretizeCardinal(double nx, double nz) {
        if (Math.abs(nx) >= Math.abs(nz)) {
            return new int[]{nx >= 0 ? 1 : -1, 0};
        }
        return new int[]{0, nz >= 0 ? 1 : -1};
    }

    // ── Helpers: Roof Column Bounds, Clipped Checks, Edge Selection ──────────────────────────────

    private static Map<Long, int[]> buildRoofColumnYBounds(
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns
    ) {
        Map<Long, int[]> bounds = new HashMap<>();
        if (roofSurfacePatches == null) return bounds;
        for (BlockPatch p : roofSurfacePatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            if (occludedColumns != null && occludedColumns.contains(new BlockPos(p.dx(), 0, p.dz()))) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            int[] cur = bounds.get(xz);
            if (cur == null) {
                bounds.put(xz, new int[]{p.dy(), p.dy()});
            } else {
                cur[0] = Math.min(cur[0], p.dy());
                cur[1] = Math.max(cur[1], p.dy());
            }
        }
        return bounds;
    }

    private static int resolveAnchoredY(
            int rx, int rz, double contY, int verticalOffset,
            Map<Long, int[]> roofYBoundsByXz,
            PatchOccupancyIndex occupancy
    ) {
        int[] bounds = roofYBoundsByXz.get(MassBooleanComposition.pack2(rx, rz));
        if (bounds != null) {
            if (verticalOffset > 0) return bounds[1] + verticalOffset;
            if (verticalOffset < 0) return bounds[0] + verticalOffset;
            return bounds[1];
        }
        if (occupancy != null) {
            int approxY = (int) Math.round(contY);
            int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (int y = approxY - 2; y <= approxY + 2; y++) {
                if (occupancy.placeAt(new BlockPos(rx, y, rz)) != null) {
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
            if (minY <= maxY) {
                if (verticalOffset > 0) return maxY + verticalOffset;
                if (verticalOffset < 0) return minY + verticalOffset;
                return maxY;
            }
        }
        return (int) Math.round(contY) + verticalOffset;
    }

    private static boolean isSampleClippedOrOccluded(
            RoofTopology.RoofEdge edge,
            RoofRidgeCurveSampler.CurveSample sample,
            int rx, int rz,
            Set<BlockPos> occludedColumns
    ) {
        // Solved visible shared intersection edges sit on the seam between two roofs where one
        // roof's individual column may be occluded by its peer; physical contact is verified against occupancy.
        if (edge.id() != null && edge.id().startsWith("intersection_")) {
            return false;
        }
        if (occludedColumns != null && occludedColumns.contains(new BlockPos(rx, 0, rz))) {
            return true;
        }
        List<RoofTopology.SurfaceBinding> bindings = edge.sampleBindings();
        if (bindings != null && !bindings.isEmpty() && !edge.continuousCurve().isEmpty()) {
            // Find nearest curve vertex to check its SurfaceBinding status.
            int bestIdx = 0;
            double bestD2 = Double.POSITIVE_INFINITY;
            RoofTopology.Point3d pt = sample.continuousPoint();
            List<RoofTopology.Point3d> curve = edge.continuousCurve();
            for (int i = 0; i < curve.size() && i < bindings.size(); i++) {
                RoofTopology.Point3d cp = curve.get(i);
                double dx = cp.x() - pt.x(), dz = cp.z() - pt.z();
                double d2 = dx * dx + dz * dz;
                if (d2 < bestD2) { bestD2 = d2; bestIdx = i; }
            }
            if (bestD2 <= 0.6) {
                var st = bindings.get(bestIdx).status();
                if (st == RoofTopology.SurfaceBindingStatus.CLIPPED_OUT
                        || st == RoofTopology.SurfaceBindingStatus.OCCLUDED_BY_HOST) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ExecOutcome validateAssetTransformCapabilities(
            String roofId,
            String kindId,
            RoofTopologyComponentContract.Spec spec,
            ComponentLibrarySnapshot.ExecutableAsset execAsset
    ) {
        if (spec.rotationSteps() != 0 && !execAsset.metadata().supportsRotation()) {
            return new ExecOutcome(new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "Asset '" + spec.assetId() + "' on roof " + roofId + " does not support rotation (rotation_steps=" + spec.rotationSteps() + ")",
                    "components[].params.roof_topology_components",
                    List.of("Set rotation_steps=0 or choose an asset with supportsRotation=true")),
                    new ComponentTrace(kindId, "FAILED", 0, 0, 1, "asset_rotation_unsupported:" + spec.assetId(), List.of(), List.of()));
        }
        if (spec.mirrorX() && !execAsset.metadata().supportsMirror()) {
            return new ExecOutcome(new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "Asset '" + spec.assetId() + "' on roof " + roofId + " does not support mirror_x=true",
                    "components[].params.roof_topology_components",
                    List.of("Set mirror_x=false or choose an asset with supportsMirror=true")),
                    new ComponentTrace(kindId, "FAILED", 0, 0, 1, "asset_mirror_unsupported:" + spec.assetId(), List.of(), List.of()));
        }
        return null;
    }

    private record EdgeSelection(List<RoofTopology.RoofEdge> edges, List<String> missingIds) {}

    private static EdgeSelection selectEdges(
            RoofTopology.RoofTopologyNetwork topo,
            RoofTopologyComponentContract.Spec spec,
            List<RoofTopology.EdgeKind> defaultKinds,
            Set<String> suppressedEdgeIds
    ) {
        boolean hasIds = !spec.targetIds().isEmpty();
        boolean hasKinds = !spec.targetEdgeKinds().isEmpty();
        if (hasIds || hasKinds) {
            Set<String> allIds = new HashSet<>();
            for (var e : topo.edges()) {
                allIds.add(e.id());
                allIds.add(e.effectiveSourceEdgeId());
            }
            List<String> missing = new ArrayList<>();
            Set<String> idSet = new LinkedHashSet<>(spec.targetIds());
            for (String id : idSet) if (!allIds.contains(id)) missing.add(id);
            Set<String> kindSet = new HashSet<>(spec.targetEdgeKinds());
            List<RoofTopology.RoofEdge> out = new ArrayList<>();
            for (var e : topo.edges()) {
                if (suppressedEdgeIds.contains(e.id())) continue;
                boolean idOk = !hasIds || idSet.contains(e.id()) || idSet.contains(e.effectiveSourceEdgeId());
                boolean kindOk = !hasKinds || kindSet.contains(e.kind().name());
                if (idOk && kindOk) out.add(e);
            }
            return new EdgeSelection(out, missing);
        }
        Set<RoofTopology.EdgeKind> defSet = new HashSet<>(defaultKinds);
        List<RoofTopology.RoofEdge> out = new ArrayList<>();
        for (var e : topo.edges()) {
            if (suppressedEdgeIds.contains(e.id())) continue;
            if (defSet.contains(e.kind())) out.add(e);
        }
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
                List.of("Ensure the target topology region/edge has real physical support, clear space, and valid material, or set strict_attachment=false"));
    }

    private static void recordAudit(String roofId, ExecutionResult res) {
        if (roofId != null) LAST_RESULTS.get().put(roofId, res);
    }
}
