package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Generic topology-bound roof ridge component executor (Phase 02.4.3-C.2 / C.2.1 / C.3).
 *
 * <p>Phase 02.4.3-C.3 Task 0 &amp; Task 6 guarantees:
 * <ul>
 *   <li><b>Candidate physical shape validation (Task 0.1)</b>: resolves every candidate
 *       {@link BlockState}, verifies non-empty {@code OutlineShape}, and computes actual
 *       horizontal contact area between each candidate's bottom face and the roof support /
 *       lower layer top face (rejects top-slab floating at {@code dy=0}, multi-layer bottom-slab
 *       air gaps, invalid block IDs/properties, and zero-area narrow misses).</li>
 *   <li><b>Continuous 3D ridge connectivity (Task 0.2)</b>: bridges vertical steps up to equal
 *       {@code curBaseY} for positive-area face / same-Y diagonal contact, and exposes
 *       {@link #inspectConnectivity(List)} over component voxels only (never via roof blocks).</li>
 *   <li><b>Actual support contact area (Task 0.3)</b>: distinguishes {@code expectedSupportCells},
 *       roof {@code supportArea}, and actual candidate-to-support {@code contactArea}.</li>
 *   <li><b>Profile/width/symmetry fidelity (Task 0.5)</b>: atomic cross-section slices for wide
 *       crests, 1×2 mixed odd/even apex support, atomic stepped-terminal inward step, and exact
 *       newly-committed {@code placedCount} reporting.</li>
 *   <li><b>Unified composite topology binding (Task 6)</b>: consumes single-layer rectangular AND
 *       composite ({@code XIESHAN}, {@code CROSS_GABLE}, {@code L-HIP}, courtyard) topologies via
 *       role defaults or explicit {@code target_edges} / {@code target_edge_kinds}.</li>
 * </ul>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofRidgeComponentExecutor {
    public static final String WRITER_TYPE = "ROOF_RIDGE_COMPONENT";
    private static final double EPS = 1e-4;
    private static final double MIN_POINT_CONTACT_AREA = 0.25 - 1e-4;

    private static final ThreadLocal<Map<String, ExecutionResult>> LAST_RESULTS =
            ThreadLocal.withInitial(LinkedHashMap::new);

    public record RoleTrace(
            String role,
            String status,
            int placedCount,
            int omittedCount,
            String reason,
            List<Map<String, Object>> supportCells,
            List<Map<String, Object>> voxels
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", role);
            m.put("status", status);
            m.put("placedCount", placedCount);
            m.put("omittedCount", omittedCount);
            if (reason != null && !reason.isEmpty()) m.put("reason", reason);
            m.put("supportCells", supportCells);
            m.put("voxels", voxels);
            return m;
        }
    }

    public record ConnectivityReport(
            int voxelCount,
            int connectedComponents,
            int physicalConnectedComponents,
            int visualConnectedComponents,
            int faceConnectedEdges,
            int diagonalSameYEdges
    ) {
        /** Compat 4-arg constructor. */
        public ConnectivityReport(int voxelCount, int connectedComponents, int faceConnectedEdges, int diagonalSameYEdges) {
            this(voxelCount, connectedComponents, connectedComponents, connectedComponents, faceConnectedEdges, diagonalSameYEdges);
        }

        public boolean isSingleConnectedNetwork() {
            return voxelCount <= 1 || visualConnectedComponents == 1;
        }

        public boolean isSinglePhysicalNetwork() {
            return voxelCount <= 1 || physicalConnectedComponents == 1;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("voxelCount", voxelCount);
            m.put("connectedComponents", connectedComponents);
            m.put("physicalConnectedComponents", physicalConnectedComponents);
            m.put("visualConnectedComponents", visualConnectedComponents);
            m.put("faceConnectedEdges", faceConnectedEdges);
            m.put("diagonalSameYEdges", diagonalSameYEdges);
            return m;
        }
    }

    public record ExecutionResult(
            List<BlockPatch> patches,
            List<String> softWarnings,
            CapabilityGap failureGap,
            List<RoleTrace> roleTraces
    ) {
        public static final ExecutionResult EMPTY = new ExecutionResult(List.of(), List.of(), null, List.of());
        public ExecutionResult(List<BlockPatch> patches, List<String> softWarnings, CapabilityGap failureGap) {
            this(patches, softWarnings, failureGap, List.of());
        }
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
            m.put("connectivity", inspectConnectivity(patches).toMap());
            m.put("roles", roleTraces.stream().map(RoleTrace::toMap).toList());
            return m;
        }
    }

    private RoofRidgeComponentExecutor() {}

    public static void clearAudit() {
        LAST_RESULTS.get().clear();
    }

    public static ExecutionResult lastExecution(String roofId) {
        if (roofId == null) return null;
        return LAST_RESULTS.get().get(roofId);
    }

    /**
     * Task 0.2: Real Minecraft VoxelShape connectivity audit over placed ridge component voxels ONLY
     * (never bridges via roof blocks or unrelated decor). Two component voxels are connected iff:
     * <ul>
     *   <li>6-neighbor adjacent with positive {@code sharedFaceArea > 1e-4}, OR</li>
     *   <li>same-Y diagonal ({@code |dx|==1 && |dz|==1 && dy==0}, 45° hip ridge) with overlapping Y interval.</li>
     * </ul>
     */
    public static ConnectivityReport inspectConnectivity(List<BlockPatch> ridgePatches) {
        if (ridgePatches == null || ridgePatches.isEmpty()) {
            return new ConnectivityReport(0, 0, 0, 0);
        }
        Map<BlockPos, List<Box>> boxesByPos = new LinkedHashMap<>();
        Map<BlockPos, BlockState> stateByPos = new HashMap<>();
        for (BlockPatch p : GeneratedSurfaceCapture.finalCells(ridgePatches, Integer.MIN_VALUE).values()) {
            BlockState st = BlockPatchTargetResolver.resolve(p);
            if (st == null) continue;
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) continue;
            BlockPos bp = new BlockPos(p.dx(), p.dy(), p.dz());
            boxesByPos.put(bp, shape.getBoundingBoxes());
            stateByPos.put(bp, st);
        }
        if (boxesByPos.isEmpty()) return new ConnectivityReport(0, 0, 0, 0);

        Map<BlockPos, List<BlockPos>> physicalAdj = new HashMap<>();
        Map<BlockPos, List<BlockPos>> visualAdj = new HashMap<>();
        for (BlockPos p : boxesByPos.keySet()) {
            physicalAdj.put(p, new ArrayList<>());
            visualAdj.put(p, new ArrayList<>());
        }
        int faceEdges = 0, diagEdges = 0;

        for (var e : boxesByPos.entrySet()) {
            BlockPos p = e.getKey();
            List<Box> boxesA = e.getValue();
            BlockState stA = stateByPos.get(p);
            // 6-neighbor positive-area face contacts (strict physical adjacency).
            for (Direction dir : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.UP}) {
                BlockPos nb = p.offset(dir);
                List<Box> boxesB = boxesByPos.get(nb);
                if (boxesB == null) continue;
                double area = dir == Direction.UP
                        ? verticalContactArea(boxesA, p.getY(), boxesB, nb.getY())
                        : RoofSurfaceVoxelizer.sharedFaceArea(boxesA, boxesB, dir);
                if (area > EPS) {
                    physicalAdj.get(p).add(nb);
                    physicalAdj.get(nb).add(p);
                    visualAdj.get(p).add(nb);
                    visualAdj.get(nb).add(p);
                    faceEdges++;
                } else if (dir != Direction.UP && autoConnectsHorizontally(stA, stateByPos.get(nb))) {
                    // Wall/fence/pane blocks auto-connect horizontally in-world even when EmptyBlockView
                    // returns unconnected center posts; count in visualAdj while keeping physicalAdj strict.
                    visualAdj.get(p).add(nb);
                    visualAdj.get(nb).add(p);
                }
            }
            // Same-Y diagonal hip step (visual adjacency only — separated from strict physical face connectivity).
            for (int dz : new int[]{-1, 1}) {
                BlockPos nb = p.add(1, 0, dz);
                List<Box> boxesB = boxesByPos.get(nb);
                if (boxesB == null) continue;
                if (touchesDiagonalCorner(boxesA, boxesB, dz)) {
                    visualAdj.get(p).add(nb);
                    visualAdj.get(nb).add(p);
                    diagEdges++;
                }
            }
        }

        int physicalComps = countConnectedComponents(boxesByPos.keySet(), physicalAdj);
        int visualComps = countConnectedComponents(boxesByPos.keySet(), visualAdj);
        return new ConnectivityReport(boxesByPos.size(), visualComps, physicalComps, visualComps, faceEdges, diagEdges);
    }

    private static boolean autoConnectsHorizontally(BlockState a, BlockState b) {
        if (a == null || b == null) return false;
        net.minecraft.block.Block ba = a.getBlock();
        net.minecraft.block.Block bb = b.getBlock();
        return (ba instanceof net.minecraft.block.WallBlock && bb instanceof net.minecraft.block.WallBlock)
                || (ba instanceof net.minecraft.block.FenceBlock && bb instanceof net.minecraft.block.FenceBlock)
                || (ba instanceof net.minecraft.block.PaneBlock && bb instanceof net.minecraft.block.PaneBlock);
    }

    private static int countConnectedComponents(Set<BlockPos> nodes, Map<BlockPos, List<BlockPos>> adj) {
        Set<BlockPos> visited = new HashSet<>();
        int comps = 0;
        for (BlockPos start : nodes) {
            if (!visited.add(start)) continue;
            comps++;
            Deque<BlockPos> q = new ArrayDeque<>();
            q.add(start);
            while (!q.isEmpty()) {
                BlockPos cur = q.poll();
                for (BlockPos next : adj.getOrDefault(cur, List.of())) {
                    if (visited.add(next)) q.add(next);
                }
            }
        }
        return comps;
    }

    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids
    ) {
        return execute(roof, boundTopology, roofSurfacePatches, occludedColumns, occupancy, protectedVoids,
                Set.of(), RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
    }

    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
            List<BlockPatch> roofSurfacePatches,
            Set<BlockPos> occludedColumns,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot protectedVoids,
            Set<String> suppressedEdgeIds,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope
    ) {
        Set<String> suppressed = suppressedEdgeIds == null ? Set.of() : suppressedEdgeIds;
        RoofComponentSupportUtil.SupportOwnershipScope scope = ownershipScope == null
                ? RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED : ownershipScope;
        if (roof == null || roof.params() == null) return ExecutionResult.EMPTY;
        String roofId = ComponentPlanTypes.paramIdentity(roof);
        String fallbackMat = RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(roof.params());
        if (fallbackMat != null && !fallbackMat.contains("[")) {
            String full = MaterialBlockFamily.fullBlock(fallbackMat);
            if (full != null) fallbackMat = full;
        }
        List<RoofRidgeComponentContract.Spec> specs;
        try {
            specs = RoofRidgeComponentContract.parse(roof.params(), fallbackMat);
        } catch (RoofGeometryContract.ParameterFault fault) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), fault.gap(roof), List.of());
            recordAudit(roofId, res);
            return res;
        }
        if (specs.isEmpty()) return ExecutionResult.EMPTY;

        if (boundTopology == null) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), new CapabilityGap(
                    "E_ROOF_COMPONENT_UNSUPPORTED",
                    "roof_ridge_components requires a supported roof topology; roof=" + roofId,
                    "components[].params.roof_ridge_components",
                    List.of("Use a supported GABLE/HIP/PYRAMID/XIESHAN/CROSS_GABLE/L-HIP/COURTYARD roof or omit roof_ridge_components")),
                    List.of());
            recordAudit(roofId, res);
            return res;
        }

        Map<Long, SupportSurface> supportByXz = indexSurface(roofSurfacePatches, occludedColumns);
        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        Map<Long, BlockState> placedStateByKey = new HashMap<>();
        Map<Long, String> placedRoleByKey = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        List<RoleTrace> traces = new ArrayList<>();

        // Deterministic priority order: APEX_FINIAL > RIDGE_TERMINAL > RIDGE_CREST > HIP_RIDGE.
        List<RoofRidgeComponentContract.Spec> ordered = new ArrayList<>(specs);
        ordered.sort(Comparator.comparingInt(s -> rolePriority(s.role())));

        boolean penetratedLowerTier = roof != null && roof.params() != null
                && ((roof.params().get("upper_host_id") != null && !String.valueOf(roof.params().get("upper_host_id")).isBlank())
                    || (roof.params().get("upper_host_ids") instanceof java.util.Collection<?> c && !c.isEmpty())
                    || "penetrated_by_upper_host".equalsIgnoreCase(String.valueOf(roof.params().get("roof_tier_relation")))
                    || "composite".equalsIgnoreCase(String.valueOf(roof.params().get("roof_tier_relation"))));
        boolean allowHalfBlockOmit = penetratedLowerTier
                || (roof != null && roof.params() != null
                    && com.formacraft.common.generation.component.util.RoofCornerLift.parse(roof.params()).isActive());
        for (RoofRidgeComponentContract.Spec spec : ordered) {
            RoleOutcome outcome = switch (spec.role()) {
                case APEX_FINIAL -> executeApexFinial(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, allowHalfBlockOmit, scope, placed, placedStateByKey, placedRoleByKey, warnings);
                case RIDGE_TERMINAL -> executeRidgeTerminals(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, suppressed, penetratedLowerTier, allowHalfBlockOmit, scope, placed, placedStateByKey, placedRoleByKey, warnings);
                case RIDGE_CREST -> executeLinearEdges(roofId, spec, boundTopology, RoofTopology.EdgeKind.MAIN_RIDGE, supportByXz, occupancy, protectedVoids, suppressed, allowHalfBlockOmit, penetratedLowerTier, scope, placed, placedStateByKey, placedRoleByKey, warnings);
                case HIP_RIDGE -> executeLinearEdges(roofId, spec, boundTopology, RoofTopology.EdgeKind.HIP_RIDGE, supportByXz, occupancy, protectedVoids, suppressed, allowHalfBlockOmit, penetratedLowerTier, scope, placed, placedStateByKey, placedRoleByKey, warnings);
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

    private static void recordAudit(String roofId, ExecutionResult res) {
        if (roofId != null) {
            LAST_RESULTS.get().put(roofId, res);
        }
    }

    private static int rolePriority(RoofRidgeComponentContract.Role role) {
        return switch (role) {
            case APEX_FINIAL -> 0;
            case RIDGE_TERMINAL -> 1;
            case RIDGE_CREST -> 2;
            case HIP_RIDGE -> 3;
        };
    }

    private record TargetEdgeSelection(List<RoofTopology.RoofEdge> edges, List<String> missingExplicitIds) {}

    /**
     * Task 6 (C.3.1): Select target edges with clear semantics:
     * - Both {@code target_edges} and {@code target_edge_kinds} specified -> intersection (AND).
     * - Explicit {@code target_edges} IDs that do not exist in {@code topo.edges()} are reported in
     *   {@code missingExplicitIds} so callers fail transparently rather than silently ignoring them.
     */
    private static TargetEdgeSelection selectTargetEdges(
            RoofTopology.RoofTopologyNetwork topo,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.EdgeKind defaultKind,
            Set<String> suppressedEdgeIds
    ) {
        Set<String> suppressed = suppressedEdgeIds == null ? Set.of() : suppressedEdgeIds;
        boolean hasIds = !spec.targetEdges().isEmpty();
        boolean hasKinds = !spec.targetEdgeKinds().isEmpty();
        if (hasIds || hasKinds) {
            Set<String> allIds = new HashSet<>();
            for (RoofTopology.RoofEdge e : topo.edges()) {
                allIds.add(e.id());
                allIds.add(e.effectiveSourceEdgeId());
            }
            List<String> missing = new ArrayList<>();
            Set<String> idFilter = new LinkedHashSet<>();
            for (String reqId : spec.targetEdges()) {
                idFilter.add(reqId);
                if (!allIds.contains(reqId)) missing.add(reqId);
            }
            Set<String> kindFilter = new HashSet<>();
            for (String k : spec.targetEdgeKinds()) kindFilter.add(k.trim().toUpperCase(Locale.ROOT));
            List<RoofTopology.RoofEdge> selected = new ArrayList<>();
            for (RoofTopology.RoofEdge e : topo.edges()) {
                if (suppressed.contains(e.id())) continue;
                boolean idOk = !hasIds || idFilter.contains(e.id()) || idFilter.contains(e.effectiveSourceEdgeId());
                boolean kindOk = !hasKinds || kindFilter.contains(e.kind().name());
                if (idOk && kindOk) selected.add(e);
            }
            return new TargetEdgeSelection(selected, missing);
        }
        List<RoofTopology.RoofEdge> defaults = new ArrayList<>();
        for (RoofTopology.RoofEdge e : topo.edgesOfKind(defaultKind)) {
            if (!suppressed.contains(e.id())) defaults.add(e);
        }
        return new TargetEdgeSelection(defaults, List.of());
    }

    // ── Unified Linear Edge Executor (RIDGE_CREST & HIP_RIDGE) ────────────────────────────────────

    private static RoleOutcome executeLinearEdges(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            RoofTopology.EdgeKind defaultKind,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Set<String> suppressedEdgeIds,
            boolean allowHalfBlockOmit,
            boolean penetratedLowerTier,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        TargetEdgeSelection selection = selectTargetEdges(topo, spec, defaultKind, suppressedEdgeIds);
        if (!selection.missingExplicitIds().isEmpty()) {
            String reason = "missing_target_edges:" + String.join(",", selection.missingExplicitIds());
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, String.join(",", selection.missingExplicitIds()), reason),
                        new RoleTrace(roleId, "FAILED", 0, selection.missingExplicitIds().size(), reason, List.of(), List.of()));
            }
            warnings.add("roof " + roofId + " unknown target_edges for " + roleId + ": " + selection.missingExplicitIds());
        }
        List<RoofTopology.RoofEdge> edges = selection.edges();
        if (edges.isEmpty() || (defaultKind == RoofTopology.EdgeKind.MAIN_RIDGE && spec.targetEdges().isEmpty()
                && spec.targetEdgeKinds().isEmpty() && topo.degenerateApex())) {
            String reason = !selection.missingExplicitIds().isEmpty()
                    ? "missing_target_edges"
                    : (defaultKind == RoofTopology.EdgeKind.MAIN_RIDGE ? "no_main_ridge_degenerate_apex" : "no_matching_edges");
            warnings.add("roof " + roofId + " has no target edges for " + roleId + " (" + reason + "); skipped");
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 0, reason, List.of(), List.of()));
        }

        List<Map<String, Object>> supportEvidence = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        int placedCount = 0;
        int omittedCount = 0;
        String lastOmitReason = "";
        boolean isArray = spec.placementMode() == RoofRidgeComponentContract.PlacementMode.ARRAY;
        boolean expandWidthAllowed = spec.role() == RoofRidgeComponentContract.Role.RIDGE_CREST;

        for (RoofTopology.RoofEdge edge : edges) {
            var samples = RoofRidgeCurveSampler.sample(edge, spec.placementMode(), spec.spacing());
            Map<Integer, BlockPos> prevColByLane = new HashMap<>();
            Map<Integer, Integer> prevBaseYByLane = new HashMap<>();
            Map<Integer, List<BlockPatch>> edgeCommittedByLane = new LinkedHashMap<>();
            int edgeOmitted = 0;

            for (var sample : samples) {
                List<BlockPos> baseCols = sample.footprintColumns();
                WidthResolution widthRes = expandWidthAllowed
                        ? resolveLinearWidth(roofId, roleId, baseCols, sample.tangent(), spec)
                        : new WidthResolution(baseCols, null);
                if (widthRes.gap() != null) {
                    return new RoleOutcome(widthRes.gap(), new RoleTrace(roleId, "FAILED", placedCount, omittedCount,
                            widthRes.gap().code(), supportEvidence, voxelEvidence));
                }
                List<BlockPos> targetCols = widthRes.columns();
                boolean expanded = targetCols.size() > baseCols.size();

                if (isArray) {
                    List<CandidateVoxel> candidates = new ArrayList<>();
                    List<Map<String, Object>> unitSupports = new ArrayList<>();
                    String failReason = buildSliceCandidates(
                            spec, sample, baseCols, targetCols, expanded, supportByXz,
                            placed, placedRoleByKey, null, null, candidates, unitSupports);
                    if (failReason != null) {
                        if ("yielded_to_higher_priority".equals(failReason)) continue;
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), failReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, failReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = failReason;
                        warnings.add("omitted " + roleId + " array instance on " + edge.id() + ": " + failReason);
                        continue;
                    }
                    String blockReason = validateUnit(candidates, roleId, supportByXz, occupancy, voids, ownershipScope,
                            placed, placedStateByKey, placedRoleByKey, false);
                    if (blockReason != null) {
                        boolean softSteepCornerGap = allowHalfBlockOmit && "candidate_vertical_air_gap".equals(blockReason);
                        boolean softPenetratedOccupancy = (penetratedLowerTier || !spec.strictAttachmentAuthored())
                                && "blocked_by_occupancy".equals(blockReason);
                        if (spec.strictAttachment() && !softSteepCornerGap && !softPenetratedOccupancy) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), blockReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = blockReason;
                        warnings.add("omitted " + roleId + " array instance on " + edge.id() + ": " + blockReason);
                        continue;
                    }
                    supportEvidence.addAll(unitSupports);
                    placedCount += commitUnit(candidates, roleId, placed, placedStateByKey, placedRoleByKey, voxelEvidence);
                } else {
                    // CONTINUOUS mode: atomic cross-section slice (preserves symmetry for width=2/3 in non-strict mode, Task 0.5).
                    List<CandidateVoxel> sliceCandidates = new ArrayList<>();
                    List<Map<String, Object>> sliceSupports = new ArrayList<>();
                    Map<Integer, BlockPos> nextCols = new HashMap<>();
                    Map<Integer, Integer> nextBaseYs = new HashMap<>();
                    String sliceFail = null;
                    boolean allAlreadyPresent = true;

                    for (int lane = 0; lane < targetCols.size(); lane++) {
                        BlockPos col = targetCols.get(lane);
                        boolean isBase = baseCols.contains(col);
                        double lx = isBase ? clamp01(sample.continuousPoint().x() - col.getX() + 0.5) : 0.5;
                        double lz = isBase ? clamp01(sample.continuousPoint().z() - col.getZ() + 0.5) : 0.5;
                        SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                        if (sup == null) {
                            sliceFail = "missing_or_occluded_support";
                            break;
                        }
                        if (!sup.canSeatBlockAtLocal(lx, lz)) {
                            sliceFail = "half_block_unsupported_top";
                            break;
                        }
                        int baseY = sup.seatY();
                        nextCols.put(lane, col);
                        nextBaseYs.put(lane, baseY);
                        BlockPos prevCol = prevColByLane.get(lane);
                        Integer prevBaseY = prevBaseYByLane.get(lane);
                        if ((prevCol == null || Math.abs(prevCol.getX() - col.getX()) > 1 || Math.abs(prevCol.getZ() - col.getZ()) > 1)
                                && !prevColByLane.isEmpty()) {
                            // Diagonal samples can fluctuate in column count; always pair with an adjacent prior column.
                            prevCol = null;
                            prevBaseY = null;
                            for (var pe : prevColByLane.entrySet()) {
                                BlockPos cand = pe.getValue();
                                if (Math.abs(cand.getX() - col.getX()) <= 1 && Math.abs(cand.getZ() - col.getZ()) <= 1) {
                                    prevCol = cand;
                                    prevBaseY = prevBaseYByLane.get(pe.getKey());
                                    break;
                                }
                            }
                        }
                        if (isOwnedByHigherPriority(col.getX(), baseY, col.getZ(), roleId, placed, placedRoleByKey)) {
                            if (prevCol != null && prevBaseY != null && !prevCol.equals(col) && baseY > prevBaseY) {
                                addVerticalBridgeCandidates(sliceCandidates, prevCol, prevBaseY, col, baseY, spec);
                                allAlreadyPresent = false;
                            }
                            continue;
                        }
                        if (placed.containsKey(MassBooleanComposition.pack3(col.getX(), baseY, col.getZ()))) {
                            if (prevCol != null && prevBaseY != null && !prevCol.equals(col) && Math.abs(baseY - prevBaseY) >= 1) {
                                addVerticalBridgeCandidates(sliceCandidates, prevCol, prevBaseY, col, baseY, spec);
                                allAlreadyPresent = false;
                            }
                            continue;
                        }
                        allAlreadyPresent = false;
                        sliceSupports.add(supportCellMap(sup));
                        int colHeight = steppedColumnHeight(spec, isBase, expanded);
                        for (int dy = 0; dy < colHeight; dy++) {
                            String block = blockForLayer(spec, dy, colHeight, null, expanded);
                            sliceCandidates.add(new CandidateVoxel(col.getX(), baseY + dy, col.getZ(), block));
                        }
                        // Task 0.2: Bridge vertical step (including |dy| >= 1!) up to curBaseY for real positive-area contact.
                        if (prevCol != null && prevBaseY != null && !prevCol.equals(col) && Math.abs(baseY - prevBaseY) >= 1) {
                            addVerticalBridgeCandidates(sliceCandidates, prevCol, prevBaseY, col, baseY, spec);
                        }
                    }

                    if (sliceFail != null) {
                        boolean softHalfBlock = (allowHalfBlockOmit || !spec.strictAttachmentAuthored())
                                && "half_block_unsupported_top".equals(sliceFail);
                        boolean softPenetrated = (penetratedLowerTier || allowHalfBlockOmit) && "missing_or_occluded_support".equals(sliceFail);
                        if (spec.strictAttachment() && !softHalfBlock && !softPenetrated) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), sliceFail),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, sliceFail, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        edgeOmitted++;
                        lastOmitReason = sliceFail;
                        warnings.add("omitted " + roleId + " slice on " + edge.id() + ": " + sliceFail);
                        prevColByLane.clear();
                        prevBaseYByLane.clear();
                        continue;
                    }
                    if (allAlreadyPresent || sliceCandidates.isEmpty()) {
                        prevColByLane.clear();
                        prevColByLane.putAll(nextCols);
                        prevBaseYByLane.clear();
                        prevBaseYByLane.putAll(nextBaseYs);
                        continue;
                    }
                    String blockReason = validateUnit(sliceCandidates, roleId, supportByXz, occupancy, voids, ownershipScope,
                            placed, placedStateByKey, placedRoleByKey, false);
                    if (blockReason != null) {
                        boolean softSteepCornerGap = allowHalfBlockOmit && "candidate_vertical_air_gap".equals(blockReason);
                        boolean softPenetratedOccupancy = (penetratedLowerTier || !spec.strictAttachmentAuthored())
                                && "blocked_by_occupancy".equals(blockReason);
                        if (spec.strictAttachment() && !softSteepCornerGap && !softPenetratedOccupancy) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), blockReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        edgeOmitted++;
                        lastOmitReason = blockReason;
                        warnings.add("omitted " + roleId + " slice on " + edge.id() + ": " + blockReason);
                        prevColByLane.clear();
                        prevBaseYByLane.clear();
                        continue;
                    }
                    supportEvidence.addAll(sliceSupports);
                    placedCount += commitUnit(sliceCandidates, roleId, placed, placedStateByKey, placedRoleByKey, voxelEvidence);
                    if (spec.width() == 1) {
                        // Single-width edge (all hip_ridge and width=1 ridge_crest): collect ALL placed
                        // slice & vertical-bridge voxels for this edge together as one connected network.
                        List<BlockPatch> lane0 = edgeCommittedByLane.computeIfAbsent(0, k -> new ArrayList<>());
                        for (CandidateVoxel cv : sliceCandidates) {
                            BlockPatch bp = placed.get(MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z()));
                            if (bp != null) lane0.add(bp);
                        }
                    } else {
                        for (int lane = 0; lane < targetCols.size(); lane++) {
                            BlockPos lc = targetCols.get(lane);
                            BlockPos prevLc = prevColByLane.get(lane);
                            for (CandidateVoxel cv : sliceCandidates) {
                                boolean onLane = (cv.x() == lc.getX() && cv.z() == lc.getZ())
                                        || (prevLc != null && cv.x() == prevLc.getX() && cv.z() == prevLc.getZ());
                                if (onLane) {
                                    BlockPatch bp = placed.get(MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z()));
                                    if (bp != null) {
                                        edgeCommittedByLane.computeIfAbsent(lane, k -> new ArrayList<>()).add(bp);
                                    }
                                }
                            }
                        }
                    }
                    prevColByLane.clear();
                    prevColByLane.putAll(nextCols);
                    prevBaseYByLane.clear();
                    prevBaseYByLane.putAll(nextBaseYs);
                }
            }
            // Task 0.7 (C.4): Per-edge / per-lane continuous connectivity enforcement
            // (for wide/stepped crests where outer lanes sit 1 block lower on the pitched slopes,
            // each parallel lane must remain a single connected strip).
            if (!isArray && edgeOmitted == 0) {
                for (var laneEntry : edgeCommittedByLane.entrySet()) {
                    List<BlockPatch> lanePatches = laneEntry.getValue();
                    if (lanePatches.size() < 2) continue;
                    ConnectivityReport edgeConn = inspectConnectivity(lanePatches);
                    if (!edgeConn.isSingleConnectedNetwork()) {
                        String reason = "discontinuous_edge_component:" + edge.id()
                                + ":lane" + laneEntry.getKey()
                                + "(visual=" + edgeConn.visualConnectedComponents()
                                + ",physical=" + edgeConn.physicalConnectedComponents() + ")";
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), reason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, reason, supportEvidence, voxelEvidence));
                        }
                        warnings.add("edge " + edge.id() + " connectivity warning: " + reason);
                    }
                }
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new RoleOutcome(null, new RoleTrace(roleId, status, placedCount, omittedCount, lastOmitReason, supportEvidence, voxelEvidence));
    }

    // ── Ridge Terminals ───────────────────────────────────────────────────────────────────────────

    private static RoleOutcome executeRidgeTerminals(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Set<String> suppressedEdgeIds,
            boolean penetratedLowerTier,
            boolean allowHalfBlockOmit,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        TargetEdgeSelection selection = selectTargetEdges(topo, spec, RoofTopology.EdgeKind.MAIN_RIDGE, suppressedEdgeIds);
        if (!selection.missingExplicitIds().isEmpty()) {
            String reason = "missing_target_edges:" + String.join(",", selection.missingExplicitIds());
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, String.join(",", selection.missingExplicitIds()), reason),
                        new RoleTrace(roleId, "FAILED", 0, selection.missingExplicitIds().size(), reason, List.of(), List.of()));
            }
            warnings.add("roof " + roofId + " unknown target_edges for " + roleId + ": " + selection.missingExplicitIds());
        }
        List<RoofTopology.RoofEdge> mainRidges = selection.edges();
        boolean ridgeSuppressed = penetratedLowerTier || (suppressedEdgeIds != null && !suppressedEdgeIds.isEmpty());
        if (mainRidges.isEmpty() || (spec.targetEdges().isEmpty() && topo.degenerateApex())) {
            if (spec.strictAttachment() && !ridgeSuppressed && spec.strictAttachmentAuthored()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, "main_ridge", "no_main_ridge_terminals"),
                        new RoleTrace(roleId, "FAILED", 0, 1, "no_main_ridge_terminals", List.of(), List.of()));
            }
            warnings.add("roof " + roofId + " has no MAIN_RIDGE terminals; skipped ridge_terminal");
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 1, "no_main_ridge_terminals", List.of(), List.of()));
        }
        Map<String, RoofTopology.RoofVertex> vertexById = new HashMap<>();
        for (var v : topo.vertices()) vertexById.put(v.id(), v);

        // Task 6 (C.3.1): Count vertex degree across selected main ridges so closed rings (degree >= 2
        // everywhere) and interior multi-way JUNCTIONs are NEVER mistaken for open ridge terminals.
        Map<String, Integer> ridgeDegree = new HashMap<>();
        for (var edge : mainRidges) {
            if (edge.startVertexId() != null) ridgeDegree.merge(edge.startVertexId(), 1, Integer::sum);
            if (edge.endVertexId() != null) ridgeDegree.merge(edge.endVertexId(), 1, Integer::sum);
        }

        Set<String> terminalIds = new LinkedHashSet<>();
        for (var edge : mainRidges) {
            for (String vid : new String[]{edge.startVertexId(), edge.endVertexId()}) {
                if (vid == null) continue;
                RoofTopology.RoofVertex v = vertexById.get(vid);
                if (v == null) continue;
                // Phase D.2 Task 0.2: Never auto-place ridge terminals on buried penetration-truncated ends!
                if (vid.startsWith("pen_trunc_")) continue;
                boolean explicitTerminalKind = v.kind() == RoofTopology.VertexKind.RIDGE_END
                        || v.kind() == RoofTopology.VertexKind.TRUNCATED_END;
                boolean openDegreeOneEnd = ridgeDegree.getOrDefault(vid, 0) == 1;
                if (explicitTerminalKind || openDegreeOneEnd) {
                    terminalIds.add(vid);
                }
            }
        }
        if (terminalIds.isEmpty()) {
            String reason = "no_open_ridge_terminals_closed_or_junction_only";
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, "main_ridge", reason),
                        new RoleTrace(roleId, "FAILED", 0, 1, reason, List.of(), List.of()));
            }
            warnings.add("roof " + roofId + " has no open ridge terminals (closed ring or junctions only); skipped");
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 1, reason, List.of(), List.of()));
        }

        List<Map<String, Object>> supportEvidence = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        int placedCount = 0;
        int omittedCount = 0;
        String lastOmitReason = "";

        for (String vid : terminalIds) {
            RoofTopology.RoofVertex v = vertexById.get(vid);
            if (v == null) continue;
            if (!v.binding().isAttachable() || !v.binding().isFullSupport() || v.binding().supportCells().isEmpty()) {
                String reason = !v.binding().isAttachable()
                        ? v.binding().status().name()
                        : "partial_support_" + v.binding().supportCells().size() + "_of_" + v.binding().expectedSupportCells();
                if (spec.strictAttachment()) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, vid, reason),
                            new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, reason, supportEvidence, voxelEvidence));
                }
                omittedCount++;
                lastOmitReason = reason;
                warnings.add("skipped unattachable ridge_terminal " + vid + " reason=" + reason);
                continue;
            }

            List<BlockPos> baseCols = v.binding().supportCells();
            WidthResolution widthRes = resolveLinearWidth(roofId, roleId, baseCols, v.tangent(), spec);
            if (widthRes.gap() != null) {
                return new RoleOutcome(widthRes.gap(), new RoleTrace(roleId, "FAILED", placedCount, omittedCount,
                        widthRes.gap().code(), supportEvidence, voxelEvidence));
            }
            List<BlockPos> targetCols = widthRes.columns();
            String facing = cardinalFromTangent(v.tangent());
            int terminalH = (spec.endStyle() == RoofRidgeComponentContract.EndStyle.UPTURNED)
                    ? Math.max(spec.height(), 2)
                    : spec.height();

            List<CandidateVoxel> candidates = new ArrayList<>();
            List<Map<String, Object>> unitSupports = new ArrayList<>();
            String supportFail = null;

            for (BlockPos col : targetCols) {
                boolean isBase = baseCols.contains(col);
                double lx = isBase ? clamp01(v.designPosition().x() - col.getX() + 0.5) : 0.5;
                double lz = isBase ? clamp01(v.designPosition().z() - col.getZ() + 0.5) : 0.5;
                SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                if (sup == null) {
                    supportFail = "missing_or_occluded_support";
                    break;
                }
                if (!sup.canSeatBlockAtLocal(lx, lz)) {
                    supportFail = "half_block_unsupported_top";
                    break;
                }
                unitSupports.add(supportCellMap(sup));
                int baseY = sup.seatY();
                int colHeight = steppedColumnHeight(spec, isBase, targetCols.size() > baseCols.size());
                if (spec.endStyle() == RoofRidgeComponentContract.EndStyle.UPTURNED && isBase) {
                    colHeight = Math.max(colHeight, terminalH);
                }
                for (int dy = 0; dy < colHeight; dy++) {
                    String block = blockForLayer(spec, dy, colHeight, facing, targetCols.size() > baseCols.size());
                    candidates.add(new CandidateVoxel(col.getX(), baseY + dy, col.getZ(), block));
                }
            }

            // Task 0.5: end_style=STEPPED inward step is part of the atomic terminal unit (never silently dropped!).
            if (supportFail == null && spec.endStyle() == RoofRidgeComponentContract.EndStyle.STEPPED) {
                int inDx = -cardinalStepX(v.tangent());
                int inDz = -cardinalStepZ(v.tangent());
                for (BlockPos baseCol : baseCols) {
                    BlockPos inwardCol = baseCol.add(inDx, 0, inDz);
                    SupportSurface inSup = supportByXz.get(MassBooleanComposition.pack2(inwardCol.getX(), inwardCol.getZ()));
                    if (inSup == null || !inSup.canSeatBlockAtLocal(0.5, 0.5)) {
                        supportFail = "stepped_terminal_inward_unsupported";
                        break;
                    }
                    int inBaseY = inSup.seatY();
                    if (terminalH >= 2) {
                        for (int dy = 0; dy < terminalH - 1; dy++) {
                            String block = blockForLayer(spec, dy, terminalH - 1, facing, false);
                            candidates.add(new CandidateVoxel(inwardCol.getX(), inBaseY + dy, inwardCol.getZ(), block));
                        }
                    } else {
                        String stepBlock = steppedCapBlock(spec.material());
                        candidates.add(new CandidateVoxel(inwardCol.getX(), inBaseY, inwardCol.getZ(), stepBlock));
                    }
                    unitSupports.add(supportCellMap(inSup));
                }
            }

            if (supportFail != null) {
                boolean softHalfBlock = (allowHalfBlockOmit || !spec.strictAttachmentAuthored())
                        && "half_block_unsupported_top".equals(supportFail);
                if (spec.strictAttachment() && !softHalfBlock) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, vid, supportFail),
                            new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, supportFail, supportEvidence, voxelEvidence));
                }
                omittedCount++;
                lastOmitReason = supportFail;
                warnings.add("skipped ridge_terminal " + vid + " reason=" + supportFail);
                continue;
            }

            String blockReason = validateUnit(candidates, roleId, supportByXz, occupancy, voids, ownershipScope,
                    placed, placedStateByKey, placedRoleByKey, true);
            if (blockReason != null) {
                if (spec.strictAttachment()) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, vid, blockReason),
                            new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                }
                omittedCount++;
                lastOmitReason = blockReason;
                warnings.add("omitted ridge_terminal " + vid + " reason=" + blockReason);
                continue;
            }
            supportEvidence.addAll(unitSupports);
            placedCount += commitUnit(candidates, roleId, placed, placedStateByKey, placedRoleByKey, voxelEvidence);
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new RoleOutcome(null, new RoleTrace(roleId, status, placedCount, omittedCount, lastOmitReason, supportEvidence, voxelEvidence));
    }

    // ── Apex Finial ───────────────────────────────────────────────────────────────────────────────

    private static RoleOutcome executeApexFinial(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            boolean allowHalfBlockOmit,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        var apexOpt = topo.centralApex();
        if (apexOpt.isEmpty()) {
            String reason = "no_central_apex_for_roof_type_" + topo.roofType();
            if (spec.strictAttachment()) {
                return new RoleOutcome(new CapabilityGap(
                        "E_ROOF_COMPONENT_UNATTACHABLE",
                        "apex_finial requested on roof " + roofId + " which has no central APEX vertex (type=" + topo.roofType() + ")",
                        "components[].params.roof_ridge_components",
                        List.of("Use apex_finial on PYRAMID or square HIP roofs with a central APEX, or set strict_attachment=false")),
                        new RoleTrace(roleId, "FAILED", 0, 1, reason, List.of(), List.of()));
            }
            warnings.add("omitted apex_finial on roof " + roofId + ": " + reason);
            return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, reason, List.of(), List.of()));
        }

        RoofTopology.RoofVertex apex = apexOpt.get();
        if (!apex.binding().isAttachable() || !apex.binding().isFullSupport() || apex.binding().supportCells().isEmpty()) {
            String reason = !apex.binding().isAttachable()
                    ? apex.binding().status().name()
                    : "partial_support_" + apex.binding().supportCells().size() + "_of_" + apex.binding().expectedSupportCells();
            if (spec.strictAttachment() && spec.strictAttachmentAuthored()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, apex.id(), reason),
                        new RoleTrace(roleId, "FAILED", 0, 1, reason, List.of(), List.of()));
            }
            warnings.add("omitted apex_finial on roof " + roofId + ": " + reason);
            return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, reason, List.of(), List.of()));
        }

        List<BlockPos> baseCells = apex.binding().supportCells();
        WidthResolution widthRes = resolveApexWidth(roofId, roleId, baseCells, spec);
        if (widthRes.gap() != null) {
            return new RoleOutcome(widthRes.gap(), new RoleTrace(roleId, "FAILED", 0, 1,
                    widthRes.gap().code(), List.of(), List.of()));
        }
        List<BlockPos> targetCells = widthRes.columns();
        boolean expanded3x3 = targetCells.size() > baseCells.size();

        List<CandidateVoxel> candidates = new ArrayList<>();
        List<Map<String, Object>> supportEvidence = new ArrayList<>();
        for (BlockPos cell : targetCells) {
            boolean isCenter = baseCells.contains(cell);
            double lx = isCenter ? clamp01(apex.designPosition().x() - cell.getX() + 0.5) : 0.5;
            double lz = isCenter ? clamp01(apex.designPosition().z() - cell.getZ() + 0.5) : 0.5;
            SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(cell.getX(), cell.getZ()));
            if (sup == null) {
                String reason = "missing_or_occluded_support";
                if (spec.strictAttachment()) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, apex.id(), reason),
                            new RoleTrace(roleId, "FAILED", 0, 1, reason, supportEvidence, List.of()));
                }
                warnings.add("omitted apex_finial on roof " + roofId + ": " + reason);
                return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, reason, supportEvidence, List.of()));
            }
            if (!sup.canSeatBlockAtLocal(lx, lz)) {
                String reason = "half_block_unsupported_top";
                if (spec.strictAttachment() && !allowHalfBlockOmit && spec.strictAttachmentAuthored()) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, apex.id(), reason),
                            new RoleTrace(roleId, "FAILED", 0, 1, reason, supportEvidence, List.of()));
                }
                warnings.add("omitted apex_finial on roof " + roofId + ": " + reason);
                return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, reason, supportEvidence, List.of()));
            }
            supportEvidence.add(supportCellMap(sup));
            int baseY = sup.seatY();
            int cellHeight = steppedColumnHeight(spec, isCenter, expanded3x3);
            for (int dy = 0; dy < cellHeight; dy++) {
                String block = blockForLayer(spec, dy, cellHeight, null, expanded3x3);
                candidates.add(new CandidateVoxel(cell.getX(), baseY + dy, cell.getZ(), block));
            }
        }

        String blockReason = validateUnit(candidates, roleId, supportByXz, occupancy, voids, ownershipScope,
                placed, placedStateByKey, placedRoleByKey, true);
        if (blockReason != null) {
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, apex.id(), blockReason),
                        new RoleTrace(roleId, "FAILED", 0, 1, blockReason, supportEvidence, List.of()));
            }
            warnings.add("omitted apex_finial on roof " + roofId + ": " + blockReason);
            return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, blockReason, supportEvidence, List.of()));
        }

        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        int committed = commitUnit(candidates, roleId, placed, placedStateByKey, placedRoleByKey, voxelEvidence);
        return new RoleOutcome(null, new RoleTrace(roleId, "PLACED", committed, 0, "", supportEvidence, voxelEvidence));
    }

    // ── Shared Atomic Pipeline, Physical Shape Validation & Geometry Helpers ──────────────────────

    private static String buildSliceCandidates(
            RoofRidgeComponentContract.Spec spec,
            RoofRidgeCurveSampler.CurveSample sample,
            List<BlockPos> baseCols,
            List<BlockPos> targetCols,
            boolean expanded,
            Map<Long, SupportSurface> supportByXz,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            BlockPos prevCol,
            Integer prevBaseY,
            List<CandidateVoxel> outCandidates,
            List<Map<String, Object>> outSupports
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        for (BlockPos col : targetCols) {
            boolean isBase = baseCols.contains(col);
            double lx = isBase ? clamp01(sample.continuousPoint().x() - col.getX() + 0.5) : 0.5;
            double lz = isBase ? clamp01(sample.continuousPoint().z() - col.getZ() + 0.5) : 0.5;
            SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
            if (sup == null) return "missing_or_occluded_support";
            if (!sup.canSeatBlockAtLocal(lx, lz)) return "half_block_unsupported_top";
            int baseY = sup.seatY();
            if (isOwnedByHigherPriority(col.getX(), baseY, col.getZ(), roleId, placed, placedRoleByKey)) {
                return "yielded_to_higher_priority";
            }
            outSupports.add(supportCellMap(sup));
            int colHeight = steppedColumnHeight(spec, isBase, expanded);
            for (int dy = 0; dy < colHeight; dy++) {
                String block = blockForLayer(spec, dy, colHeight, null, expanded);
                outCandidates.add(new CandidateVoxel(col.getX(), baseY + dy, col.getZ(), block));
            }
        }
        return null;
    }

    /**
     * Task 0.2: Bridges vertical steps ({@code |curBaseY - prevBaseY| >= 1}) in continuous ridges
     * up to {@code endY = maxBaseY} so consecutive columns achieve real positive-area vertical face
     * contact (for orthogonal steps) or same-Y diagonal contact (for 45° hip ridges), without ever
     * overwriting roof blocks.
     */
    private static void addVerticalBridgeCandidates(
            List<CandidateVoxel> candidates,
            BlockPos prevCol, int prevBaseY,
            BlockPos curCol, int curBaseY,
            RoofRidgeComponentContract.Spec spec
    ) {
        String bridgeBlock = blockForLayer(spec, 0, Math.max(2, spec.height()), null, false);
        if (curBaseY > prevBaseY) {
            int startY = prevBaseY + spec.height();
            for (int y = startY; y <= curBaseY; y++) {
                candidates.add(new CandidateVoxel(prevCol.getX(), y, prevCol.getZ(), bridgeBlock));
            }
        } else if (prevBaseY > curBaseY) {
            int startY = curBaseY + spec.height();
            for (int y = startY; y <= prevBaseY; y++) {
                candidates.add(new CandidateVoxel(curCol.getX(), y, curCol.getZ(), bridgeBlock));
            }
        }
    }

    /**
     * Task 0.1 &amp; 0.3: Validates EVERY voxel of an atomic unit BEFORE any voxel is committed:
     * <ol>
     *   <li>Bounds, deduplication, higher-priority role ownership, ProtectedVoidIndex, PatchOccupancyIndex.</li>
     *   <li>Real Minecraft {@link BlockState} &amp; non-empty {@code OutlineShape} resolution.</li>
     *   <li>Real bottom-to-top horizontal intersection contact area against either a lower voxel in
     *       the unit / already-placed ridge, or the roof {@link SupportSurface} below (rejects top-slab
     *       floating at {@code dy=0}, multi-layer bottom-slab air gaps, and zero-area narrow misses).</li>
     * </ol>
     */
    private static String validateUnit(
            List<CandidateVoxel> candidates,
            String roleId,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            RoofComponentSupportUtil.SupportOwnershipScope ownershipScope,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            Map<Long, String> placedRoleByKey,
            boolean isPointRole
    ) {
        if (candidates.isEmpty()) return "empty_candidate_unit";
        Map<Long, BlockState> unitStates = new LinkedHashMap<>();
        List<CandidateVoxel> uniqueCandidates = new ArrayList<>(candidates.size());

        for (CandidateVoxel c : candidates) {
            if (!MassBooleanComposition.inPackRange3(c.x(), c.y(), c.z())) {
                return "out_of_pack_bounds";
            }
            long key = MassBooleanComposition.pack3(c.x(), c.y(), c.z());
            if (unitStates.containsKey(key)) continue;
            if (placed.containsKey(key)) {
                if (roleId.equals(placedRoleByKey.get(key))) continue;
                return "occupied_by_higher_priority_role";
            }
            if (voids != null && voids.isProtected(c.x(), c.y(), c.z())) {
                return "blocked_by_protected_void";
            }
            if (occupancy != null && occupancy.placeAt(new BlockPos(c.x(), c.y(), c.z())) != null) {
                return "blocked_by_occupancy";
            }
            // Task 0.1: Strict Minecraft registry ID + property + OutlineShape validation.
            if (!RoofRidgeComponentContract.isRegisteredBlockState(c.blockState())) {
                return "invalid_block_state:" + c.blockState();
            }
            BlockState st = BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, c.x(), c.y(), c.z(), c.blockState()));
            if (st == null) {
                return "invalid_block_state:" + c.blockState();
            }
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) {
                return "empty_outline_shape:" + c.blockState();
            }
            unitStates.put(key, st);
            uniqueCandidates.add(c);
        }

        // Verify physical vertical contact for every candidate in ascending Y order.
        uniqueCandidates.sort(Comparator.comparingInt(CandidateVoxel::y));
        double minContact = isPointRole ? MIN_POINT_CONTACT_AREA : EPS;
        for (CandidateVoxel c : uniqueCandidates) {
            long key = MassBooleanComposition.pack3(c.x(), c.y(), c.z());
            BlockState curState = unitStates.get(key);
            List<Box> curBoxes = curState.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();

            long belowKey = MassBooleanComposition.pack3(c.x(), c.y() - 1, c.z());
            BlockState belowState = unitStates.get(belowKey);
            if (belowState == null) belowState = placedStateByKey.get(belowKey);
            boolean supportedByRoof = false;
            if (belowState == null) {
                SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(c.x(), c.z()));
                if (sup != null && sup.blockPos().getY() == c.y() - 1) {
                    if (occupancy != null && ownershipScope != null && ownershipScope.isRestricted()) {
                        var rec = occupancy.placeAt(new BlockPos(c.x(), c.y() - 1, c.z()));
                        if (rec != null && !ownershipScope.allows(rec)) {
                            return "foreign_support_owner";
                        }
                    }
                    belowState = sup.state();
                    supportedByRoof = true;
                }
            }
            if (belowState == null) {
                return "unsupported_floating_candidate";
            }
            List<Box> belowBoxes = belowState.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
            double contactArea = verticalContactArea(belowBoxes, c.y() - 1, curBoxes, c.y());
            if (contactArea <= minContact) {
                return supportedByRoof
                        ? "candidate_bottom_floating_or_insufficient_contact"
                        : "candidate_vertical_air_gap";
            }
        }
        return null;
    }

    /** Computes actual 2D horizontal contact area between {@code lowerBoxes} top face and {@code upperBoxes} bottom face. */
    public static double verticalContactArea(List<Box> lowerBoxes, int lowerY, List<Box> upperBoxes, int upperY) {
        double total = 0.0;
        for (Box lb : lowerBoxes) {
            double topY = lowerY + lb.maxY;
            for (Box ub : upperBoxes) {
                double botY = upperY + ub.minY;
                if (Math.abs(topY - botY) > EPS) continue;
                double ox = Math.max(0.0, Math.min(lb.maxX, ub.maxX) - Math.max(lb.minX, ub.minX));
                double oz = Math.max(0.0, Math.min(lb.maxZ, ub.maxZ) - Math.max(lb.minZ, ub.minZ));
                total += ox * oz;
            }
        }
        return Math.min(1.0, total);
    }

    // The neighbor is always east and either north or south. Both shapes must reach
    // the same vertical edge, with positive overlap. This never counts as a face.
    private static boolean touchesDiagonalCorner(List<Box> boxesA, List<Box> boxesB, int dz) {
        for (Box a : boxesA) {
            if (a.maxX < 1 - EPS || (dz > 0 ? a.maxZ < 1 - EPS : a.minZ > EPS)) continue;
            for (Box b : boxesB) {
                if (b.minX > EPS || (dz > 0 ? b.minZ > EPS : b.maxZ < 1 - EPS)) continue;
                if (Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY) > EPS) return true;
            }
        }
        return false;
    }

    private static int commitUnit(
            List<CandidateVoxel> candidates,
            String roleId,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedStateByKey,
            Map<Long, String> placedRoleByKey,
            List<Map<String, Object>> voxelEvidence
    ) {
        int newlyCommitted = 0;
        for (CandidateVoxel c : candidates) {
            long key = MassBooleanComposition.pack3(c.x(), c.y(), c.z());
            if (placed.containsKey(key)) continue;
            BlockPatch patch = new BlockPatch(BlockPatch.PLACE, c.x(), c.y(), c.z(), c.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(patch);
            placed.put(key, patch);
            if (st != null) placedStateByKey.put(key, st);
            placedRoleByKey.put(key, roleId);
            newlyCommitted++;
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("x", c.x());
            vm.put("y", c.y());
            vm.put("z", c.z());
            vm.put("block", c.blockState());
            voxelEvidence.add(vm);
        }
        return newlyCommitted;
    }

    private static boolean isOwnedByHigherPriority(
            int x, int y, int z, String currentRole,
            Map<Long, BlockPatch> placed, Map<Long, String> placedRoleByKey
    ) {
        if (!MassBooleanComposition.inPackRange3(x, y, z)) return false;
        long key = MassBooleanComposition.pack3(x, y, z);
        if (!placed.containsKey(key)) return false;
        String owner = placedRoleByKey.get(key);
        return owner != null && !owner.equals(currentRole);
    }

    private static WidthResolution resolveLinearWidth(
            String roofId, String roleId, List<BlockPos> baseCols,
            RoofTopology.Vec3d tangent, RoofRidgeComponentContract.Spec spec
    ) {
        if (baseCols.isEmpty() || !spec.widthAuthored()) return new WidthResolution(baseCols, null);
        int w = spec.width();
        int baseCount = baseCols.size();
        if (baseCount == 1) {
            if (w == 1) return new WidthResolution(baseCols, null);
            if (w == 3) {
                boolean alongZ = Math.abs(tangent.z()) >= Math.abs(tangent.x());
                BlockPos c = baseCols.get(0);
                List<BlockPos> expanded = List.of(
                        alongZ ? c.add(-1, 0, 0) : c.add(0, 0, -1),
                        c,
                        alongZ ? c.add(1, 0, 0) : c.add(0, 0, 1));
                return new WidthResolution(expanded, null);
            }
            return new WidthResolution(List.of(), new CapabilityGap(
                    "E_ROOF_PARAMETER_UNSUPPORTED",
                    "Explicit width=" + w + " on " + roleId + " (roof=" + roofId
                            + ") cannot be centered symmetrically on an odd-span centerline (use width=1 or width=3)",
                    "components[].params.roof_ridge_components[].width",
                    List.of("Use width=1 or width=3 on odd-span roofs, or omit width")));
        }
        if (baseCount == 2) {
            if (w == 2) return new WidthResolution(baseCols, null);
            return new WidthResolution(List.of(), new CapabilityGap(
                    "E_ROOF_PARAMETER_UNSUPPORTED",
                    "Explicit width=" + w + " on " + roleId + " (roof=" + roofId
                            + ") cannot be centered symmetrically on an even-span half-integer centerline (use width=2 or omit width)",
                    "components[].params.roof_ridge_components[].width",
                    List.of("Use width=2 on even-span roofs, or omit width")));
        }
        return new WidthResolution(baseCols, null);
    }

    /** Task 0.5: Supports odd 1×1, even 2×2, AND mixed odd×even 1×2 / 2×1 apex plateaus! */
    private static WidthResolution resolveApexWidth(
            String roofId, String roleId, List<BlockPos> baseCells, RoofRidgeComponentContract.Spec spec
    ) {
        if (baseCells.isEmpty() || !spec.widthAuthored()) return new WidthResolution(baseCells, null);
        int w = spec.width();
        if (baseCells.size() == 1) {
            if (w == 1) return new WidthResolution(baseCells, null);
            if (w == 3) {
                BlockPos c = baseCells.get(0);
                List<BlockPos> cells = new ArrayList<>(9);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        cells.add(c.add(dx, 0, dz));
                    }
                }
                return new WidthResolution(List.copyOf(cells), null);
            }
            return new WidthResolution(List.of(), new CapabilityGap(
                    "E_ROOF_PARAMETER_UNSUPPORTED",
                    "Explicit width=" + w + " on " + roleId + " (roof=" + roofId
                            + ") cannot be centered symmetrically on an odd-span 1x1 apex (use width=1 or width=3)",
                    "components[].params.roof_ridge_components[].width",
                    List.of("Use width=1 or width=3 on odd-span apex, or omit width")));
        }
        if (baseCells.size() == 2) {
            // Mixed odd x even rectangular pyramid plateau (1x2 or 2x1): only width=2 or omitted width fits symmetrically.
            if (w == 2) return new WidthResolution(baseCells, null);
            return new WidthResolution(List.of(), new CapabilityGap(
                    "E_ROOF_PARAMETER_UNSUPPORTED",
                    "Explicit width=" + w + " on " + roleId + " (roof=" + roofId
                            + ") cannot be centered symmetrically on a mixed odd/even 1x2 apex plateau (use width=2 or omit width)",
                    "components[].params.roof_ridge_components[].width",
                    List.of("Use width=2 or omit width on mixed odd/even apex")));
        }
        if (baseCells.size() == 4) {
            if (w == 2) return new WidthResolution(baseCells, null);
            return new WidthResolution(List.of(), new CapabilityGap(
                    "E_ROOF_PARAMETER_UNSUPPORTED",
                    "Explicit width=" + w + " on " + roleId + " (roof=" + roofId
                            + ") cannot be centered symmetrically on an even-span 2x2 apex (use width=2 or omit width)",
                    "components[].params.roof_ridge_components[].width",
                    List.of("Use width=2 on even-span apex, or omit width")));
        }
        return new WidthResolution(baseCells, null);
    }

    private static int steppedColumnHeight(RoofRidgeComponentContract.Spec spec, boolean isCenter, boolean hasOuterShoulder) {
        if (spec.profile() == RoofRidgeComponentContract.Profile.STEPPED && hasOuterShoulder && !isCenter) {
            return 1;
        }
        return spec.height();
    }

    private static String blockForLayer(
            RoofRidgeComponentContract.Spec spec, int dy, int totalHeight, String facing, boolean hasSteppedShoulder
    ) {
        boolean isTop = (dy == totalHeight - 1);
        String raw = (isTop && spec.capMaterial() != null) ? spec.capMaterial() : spec.material();
        if (raw.contains("[")) {
            return raw;
        }
        if (spec.profile() == RoofRidgeComponentContract.Profile.WALL_CREST) {
            if (!(isTop && spec.capMaterial() != null)) {
                String wall = RoofRidgeComponentContract.resolveRegisteredWallVariant(raw);
                if (wall != null) return wall;
            }
        }
        if (isTop && spec.profile() == RoofRidgeComponentContract.Profile.SLAB_CAP && !raw.contains("_slab")) {
            String slab = RoofRidgeComponentContract.resolveRegisteredSlabVariant(raw);
            if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        }
        if (isTop && spec.profile() == RoofRidgeComponentContract.Profile.STEPPED
                && !hasSteppedShoulder && spec.capMaterial() == null && totalHeight >= 2) {
            return steppedCapBlock(raw);
        }
        if (facing != null && raw.contains("_stairs")) {
            return BlockStateStringUtil.withProperty(
                    BlockStateStringUtil.withFacing(raw, facing), "half", "bottom");
        }
        return raw;
    }

    private static String steppedCapBlock(String raw) {
        if (raw.contains("[")) return raw;
        String slab = RoofRidgeComponentContract.resolveRegisteredSlabVariant(raw);
        if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        String wall = RoofRidgeComponentContract.resolveRegisteredWallVariant(raw);
        if (wall != null) return wall;
        return raw;
    }

    private static String cardinalFromTangent(RoofTopology.Vec3d t) {
        if (t == null) return "north";
        if (Math.abs(t.x()) >= Math.abs(t.z())) {
            return t.x() >= 0 ? "east" : "west";
        }
        return t.z() >= 0 ? "south" : "north";
    }

    private static int cardinalStepX(RoofTopology.Vec3d t) {
        if (t == null || Math.abs(t.x()) < Math.abs(t.z())) return 0;
        return t.x() >= 0 ? 1 : -1;
    }

    private static int cardinalStepZ(RoofTopology.Vec3d t) {
        if (t == null || Math.abs(t.x()) >= Math.abs(t.z())) return 0;
        return t.z() >= 0 ? 1 : -1;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static CapabilityGap unattachableGap(String roofId, String role, String anchorId, String reason) {
        return new CapabilityGap(
                "E_ROOF_COMPONENT_UNATTACHABLE",
                "Cannot attach " + role + " at " + anchorId + " on roof " + roofId + " (" + reason + ")",
                "components[].params.roof_ridge_components",
                List.of("Ensure the roof anchor has a flush full-height top surface and valid candidate contact, or set strict_attachment=false"));
    }

    private static Map<String, Object> supportCellMap(SupportSurface sup) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("x", sup.blockPos().getX());
        m.put("y", sup.blockPos().getY());
        m.put("z", sup.blockPos().getZ());
        m.put("topY", sup.maxY());
        return m;
    }

    private record CandidateVoxel(int x, int y, int z, String blockState) {}
    private record WidthResolution(List<BlockPos> columns, CapabilityGap gap) {}
    private record RoleOutcome(CapabilityGap gap, RoleTrace trace) {}

    private record SupportSurface(BlockPos blockPos, BlockState state, double maxY) {
        boolean canSeatBlockAtLocal(double lx, double lz) {
            double topY = RoofTopologyExtractor.localVoxelShapeTopY(state, blockPos.getY(), lx, lz);
            if (!Double.isFinite(topY)) return false;
            return Math.abs(topY - (blockPos.getY() + 1.0)) <= EPS;
        }

        int seatY() {
            return blockPos.getY() + 1;
        }
    }

    private static Map<Long, SupportSurface> indexSurface(List<BlockPatch> surfacePatches, Set<BlockPos> occluded) {
        Map<Long, SupportSurface> map = new HashMap<>();
        if (surfacePatches == null) return map;
        Set<BlockPos> occ = occluded == null ? Set.of() : occluded;
        for (BlockPatch p : GeneratedSurfaceCapture.finalCells(surfacePatches, Integer.MIN_VALUE).values()) {
            if (occ.contains(new BlockPos(p.dx(), 0, p.dz()))) continue;
            BlockState st = BlockPatchTargetResolver.resolve(p);
            if (st == null) continue;
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) continue;
            double topY = p.dy() + shape.getBoundingBox().maxY;
            long k = MassBooleanComposition.pack2(p.dx(), p.dz());
            SupportSurface cur = map.get(k);
            if (cur == null || topY > cur.maxY()) {
                map.put(k, new SupportSurface(new BlockPos(p.dx(), p.dy(), p.dz()), st, topY));
            }
        }
        return map;
    }
}
