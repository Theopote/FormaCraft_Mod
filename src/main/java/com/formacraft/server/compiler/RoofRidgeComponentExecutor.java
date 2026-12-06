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
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Generic topology-bound roof ridge component executor (Phase 02.4.3-C.2 / C.2.1).
 *
 * <p>Executes explicit user/AI-authored {@code roof_ridge_components} ({@code ridge_crest},
 * {@code hip_ridge}, {@code ridge_terminal}, {@code apex_finial}) strictly from the Stage-2
 * final-bound {@link RoofTopology.RoofTopologyNetwork} and actual retained roof-surface patches.
 *
 * <p>Phase 02.4.3-C.2.1 guarantees:
 * <ul>
 *   <li><b>Physical attachment fidelity (Task 1)</b>: checks actual local VoxelShape top surface
 *       via {@link RoofTopologyExtractor#localVoxelShapeTopY}; rejects 0.5-block floating gaps
 *       above bottom slabs or lower stair steps instead of blindly placing at {@code y + 1}.</li>
 *   <li><b>Atomic candidate → validate → commit (Task 2)</b>: all 4 roles validate every voxel of
 *       an instance before committing, eliminating partial/floating multi-layer fragments and
 *       unifying {@code strict_attachment} semantics.</li>
 *   <li><b>Exact width parity, profiles, end styles &amp; locked BlockStates (Tasks 3–4)</b>:
 *       enforces odd/even centerline parity, executes genuine {@code stepped} / {@code wall_crest}
 *       / {@code slab_cap} profiles and {@code flat} / {@code upturned} / {@code stepped} terminal
 *       end styles, and preserves locked {@code [...]} BlockStates verbatim.</li>
 *   <li><b>3D continuous ridge connectivity (Task 5)</b>: bridges vertical steps (&gt; 1 block)
 *       along steep curved or corner-lifted continuous ridges without overwriting roof blocks.</li>
 * </ul>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofRidgeComponentExecutor {
    public static final String WRITER_TYPE = "ROOF_RIDGE_COMPONENT";
    private static final double EPS = 1e-4;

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

    public static ExecutionResult execute(
            Component roof,
            RoofTopology.RoofTopologyNetwork boundTopology,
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
                    "roof_ridge_components requires a supported single-layer rectangular GABLE/HIP/PYRAMID topology; roof=" + roofId,
                    "components[].params.roof_ridge_components",
                    List.of("Use single-layer rectangular GABLE/HIP/PYRAMID or omit roof_ridge_components")),
                    List.of());
            recordAudit(roofId, res);
            return res;
        }

        Map<Long, SupportSurface> supportByXz = indexSurface(roofSurfacePatches, occludedColumns);
        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        Map<Long, String> placedRoleByKey = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        List<RoleTrace> traces = new ArrayList<>();

        // Deterministic priority order: APEX_FINIAL > RIDGE_TERMINAL > RIDGE_CREST > HIP_RIDGE.
        List<RoofRidgeComponentContract.Spec> ordered = new ArrayList<>(specs);
        ordered.sort(Comparator.comparingInt(s -> rolePriority(s.role())));

        for (RoofRidgeComponentContract.Spec spec : ordered) {
            RoleOutcome outcome = switch (spec.role()) {
                case APEX_FINIAL -> executeApexFinial(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, placedRoleByKey, warnings);
                case RIDGE_TERMINAL -> executeRidgeTerminals(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, placedRoleByKey, warnings);
                case RIDGE_CREST -> executeMainRidgeCrest(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, placedRoleByKey, warnings);
                case HIP_RIDGE -> executeHipRidges(roofId, spec, boundTopology, supportByXz, occupancy, protectedVoids, placed, placedRoleByKey, warnings);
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

    // ── Task 3: Main Ridge Crest ──────────────────────────────────────────────────────────────────

    private static RoleOutcome executeMainRidgeCrest(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        List<RoofTopology.RoofEdge> mainRidges = topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        if (mainRidges.isEmpty() || topo.degenerateApex()) {
            String msg = "roof " + roofId + " has no MAIN_RIDGE (degenerate APEX); skipped ridge_crest";
            warnings.add(msg);
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 0, "no_main_ridge_degenerate_apex", List.of(), List.of()));
        }

        List<Map<String, Object>> supportEvidence = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        int placedCount = 0;
        int omittedCount = 0;
        String lastOmitReason = "";

        for (RoofTopology.RoofEdge edge : mainRidges) {
            var samples = RoofRidgeCurveSampler.sample(edge, spec.placementMode(), spec.spacing());
            // Track previous placed column per transverse offset for continuous vertical step bridging (Task 5).
            Map<Integer, BlockPos> prevColByLane = new HashMap<>();
            Map<Integer, Integer> prevBaseYByLane = new HashMap<>();

            for (var sample : samples) {
                List<BlockPos> baseCols = sample.footprintColumns();
                WidthResolution widthRes = resolveLinearWidth(roofId, roleId, baseCols, sample.tangent(), spec);
                if (widthRes.gap() != null) {
                    return new RoleOutcome(widthRes.gap(), new RoleTrace(roleId, "FAILED", placedCount, omittedCount,
                            widthRes.gap().code(), supportEvidence, voxelEvidence));
                }
                List<BlockPos> targetCols = widthRes.columns();
                boolean isArray = spec.placementMode() == RoofRidgeComponentContract.PlacementMode.ARRAY;

                if (isArray) {
                    // Atomic per array instance: all targetCols x all layers must be valid.
                    List<CandidateVoxel> candidates = new ArrayList<>();
                    String failReason = buildLinearUnitCandidates(
                            spec, sample, baseCols, targetCols, supportByXz, placed, placedRoleByKey,
                            false, candidates, supportEvidence);
                    if (failReason != null) {
                        if ("yielded_to_higher_priority".equals(failReason)) continue;
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), failReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, failReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = failReason;
                        warnings.add("omitted ridge_crest array instance on " + edge.id() + ": " + failReason);
                        continue;
                    }
                    String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
                    if (blockReason != null) {
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), blockReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = blockReason;
                        warnings.add("omitted ridge_crest array instance on " + edge.id() + ": " + blockReason);
                        continue;
                    }
                    commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
                    placedCount += candidates.size();
                } else {
                    // CONTINUOUS mode: atomic per column lane + vertical step bridging.
                    for (int lane = 0; lane < targetCols.size(); lane++) {
                        BlockPos col = targetCols.get(lane);
                        boolean isBase = baseCols.contains(col);
                        boolean isCenter = isBase;
                        double lx = isBase ? clamp01(sample.continuousPoint().x() - col.getX() + 0.5) : 0.5;
                        double lz = isBase ? clamp01(sample.continuousPoint().z() - col.getZ() + 0.5) : 0.5;
                        SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                        if (sup == null) {
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), "missing_or_occluded_support"),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, "missing_or_occluded_support", supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = "missing_or_occluded_support";
                            warnings.add("omitted ridge_crest column " + col.toShortString() + ": missing_or_occluded_support");
                            prevColByLane.remove(lane);
                            prevBaseYByLane.remove(lane);
                            continue;
                        }
                        if (!sup.canSeatBlockAtLocal(lx, lz)) {
                            String reason = "half_block_unsupported_top";
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), reason),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, reason, supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = reason;
                            warnings.add("omitted ridge_crest column " + col.toShortString() + ": " + reason);
                            prevColByLane.remove(lane);
                            prevBaseYByLane.remove(lane);
                            continue;
                        }
                        int baseY = sup.seatY();
                        // Yield gracefully if a higher-priority role already owns the junction column.
                        if (isOwnedByHigherPriority(col.getX(), baseY, col.getZ(), roleId, placed, placedRoleByKey)) {
                            prevColByLane.put(lane, col);
                            prevBaseYByLane.put(lane, baseY);
                            continue;
                        }
                        // Deduplicate if same (x,z) already emitted by this role earlier on the edge.
                        if (placed.containsKey(MassBooleanComposition.pack3(col.getX(), baseY, col.getZ()))) {
                            continue;
                        }
                        List<CandidateVoxel> candidates = new ArrayList<>();
                        int colHeight = steppedColumnHeight(spec, isCenter, targetCols.size() > baseCols.size());
                        for (int dy = 0; dy < colHeight; dy++) {
                            String block = blockForLayer(spec, dy, colHeight, null, targetCols.size() > baseCols.size());
                            candidates.add(new CandidateVoxel(col.getX(), baseY + dy, col.getZ(), block));
                        }
                        // Task 5: Vertical step bridge if |baseY - prevBaseY| > 1.
                        BlockPos prevCol = prevColByLane.get(lane);
                        Integer prevBaseY = prevBaseYByLane.get(lane);
                        if (prevCol != null && prevBaseY != null && Math.abs(baseY - prevBaseY) > 1) {
                            addVerticalBridgeCandidates(candidates, prevCol, prevBaseY, col, baseY, spec);
                        }
                        String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
                        if (blockReason != null) {
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), blockReason),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = blockReason;
                            warnings.add("omitted ridge_crest column " + col.toShortString() + ": " + blockReason);
                            prevColByLane.remove(lane);
                            prevBaseYByLane.remove(lane);
                            continue;
                        }
                        supportEvidence.add(supportCellMap(sup));
                        commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
                        placedCount += candidates.size();
                        prevColByLane.put(lane, col);
                        prevBaseYByLane.put(lane, baseY);
                    }
                }
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new RoleOutcome(null, new RoleTrace(roleId, status, placedCount, omittedCount, lastOmitReason, supportEvidence, voxelEvidence));
    }

    // ── Task 4 & 5: Hip Ridges ────────────────────────────────────────────────────────────────────

    private static RoleOutcome executeHipRidges(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        List<RoofTopology.RoofEdge> hips = topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE);
        if (hips.isEmpty()) {
            String msg = "roof " + roofId + " has no HIP_RIDGE edges; skipped hip_ridge";
            warnings.add(msg);
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 0, "no_hip_ridge_edges", List.of(), List.of()));
        }

        List<Map<String, Object>> supportEvidence = new ArrayList<>();
        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        int placedCount = 0;
        int omittedCount = 0;
        String lastOmitReason = "";
        boolean isArray = spec.placementMode() == RoofRidgeComponentContract.PlacementMode.ARRAY;

        for (RoofTopology.RoofEdge edge : hips) {
            var samples = RoofRidgeCurveSampler.sample(edge, spec.placementMode(), spec.spacing());
            BlockPos prevCol = null;
            Integer prevBaseY = null;

            for (var sample : samples) {
                List<BlockPos> cols = sample.footprintColumns();
                if (isArray) {
                    List<CandidateVoxel> candidates = new ArrayList<>();
                    String failReason = buildLinearUnitCandidates(
                            spec, sample, cols, cols, supportByXz, placed, placedRoleByKey,
                            false, candidates, supportEvidence);
                    if (failReason != null) {
                        if ("yielded_to_higher_priority".equals(failReason)) continue;
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), failReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, failReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = failReason;
                        warnings.add("omitted hip_ridge array instance on " + edge.id() + ": " + failReason);
                        continue;
                    }
                    String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
                    if (blockReason != null) {
                        if (spec.strictAttachment()) {
                            return new RoleOutcome(unattachableGap(roofId, roleId, edge.id(), blockReason),
                                    new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                        }
                        omittedCount++;
                        lastOmitReason = blockReason;
                        warnings.add("omitted hip_ridge array instance on " + edge.id() + ": " + blockReason);
                        continue;
                    }
                    commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
                    placedCount += candidates.size();
                } else {
                    for (BlockPos col : cols) {
                        double lx = clamp01(sample.continuousPoint().x() - col.getX() + 0.5);
                        double lz = clamp01(sample.continuousPoint().z() - col.getZ() + 0.5);
                        SupportSurface sup = supportByXz.get(MassBooleanComposition.pack2(col.getX(), col.getZ()));
                        if (sup == null) {
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), "missing_or_occluded_support"),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, "missing_or_occluded_support", supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = "missing_or_occluded_support";
                            warnings.add("omitted hip_ridge column " + col.toShortString() + ": missing_or_occluded_support");
                            prevCol = null;
                            prevBaseY = null;
                            continue;
                        }
                        if (!sup.canSeatBlockAtLocal(lx, lz)) {
                            String reason = "half_block_unsupported_top";
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), reason),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, reason, supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = reason;
                            warnings.add("omitted hip_ridge column " + col.toShortString() + ": " + reason);
                            prevCol = null;
                            prevBaseY = null;
                            continue;
                        }
                        int baseY = sup.seatY();
                        if (isOwnedByHigherPriority(col.getX(), baseY, col.getZ(), roleId, placed, placedRoleByKey)) {
                            prevCol = col;
                            prevBaseY = baseY;
                            continue;
                        }
                        if (placed.containsKey(MassBooleanComposition.pack3(col.getX(), baseY, col.getZ()))) {
                            continue;
                        }
                        List<CandidateVoxel> candidates = new ArrayList<>();
                        for (int dy = 0; dy < spec.height(); dy++) {
                            String block = blockForLayer(spec, dy, spec.height(), null, false);
                            candidates.add(new CandidateVoxel(col.getX(), baseY + dy, col.getZ(), block));
                        }
                        // Task 5: Continuous 3D vertical step bridge when |baseY - prevBaseY| > 1.
                        if (prevCol != null && prevBaseY != null && Math.abs(baseY - prevBaseY) > 1) {
                            addVerticalBridgeCandidates(candidates, prevCol, prevBaseY, col, baseY, spec);
                        }
                        String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
                        if (blockReason != null) {
                            if (spec.strictAttachment()) {
                                return new RoleOutcome(unattachableGap(roofId, roleId, col.toShortString(), blockReason),
                                        new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, blockReason, supportEvidence, voxelEvidence));
                            }
                            omittedCount++;
                            lastOmitReason = blockReason;
                            warnings.add("omitted hip_ridge column " + col.toShortString() + ": " + blockReason);
                            prevCol = null;
                            prevBaseY = null;
                            continue;
                        }
                        supportEvidence.add(supportCellMap(sup));
                        commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
                        placedCount += candidates.size();
                        prevCol = col;
                        prevBaseY = baseY;
                    }
                }
            }
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new RoleOutcome(null, new RoleTrace(roleId, status, placedCount, omittedCount, lastOmitReason, supportEvidence, voxelEvidence));
    }

    // ── Task 2 & 3: Ridge Terminals ───────────────────────────────────────────────────────────────

    private static RoleOutcome executeRidgeTerminals(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            List<String> warnings
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        List<RoofTopology.RoofEdge> mainRidges = topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        if (mainRidges.isEmpty() || topo.degenerateApex()) {
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, "main_ridge", "no_main_ridge_terminals"),
                        new RoleTrace(roleId, "FAILED", 0, 1, "no_main_ridge_terminals", List.of(), List.of()));
            }
            warnings.add("roof " + roofId + " has no MAIN_RIDGE terminals; skipped ridge_terminal");
            return new RoleOutcome(null, new RoleTrace(roleId, "SKIPPED", 0, 1, "no_main_ridge_terminals", List.of(), List.of()));
        }
        Map<String, RoofTopology.RoofVertex> vertexById = new HashMap<>();
        for (var v : topo.vertices()) vertexById.put(v.id(), v);

        Set<String> terminalIds = new LinkedHashSet<>();
        for (var edge : mainRidges) {
            if (edge.startVertexId() != null) terminalIds.add(edge.startVertexId());
            if (edge.endVertexId() != null) terminalIds.add(edge.endVertexId());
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

            // Task 3: end_style=STEPPED adds a 1-block inward step along -outwardDir when supported.
            if (supportFail == null && spec.endStyle() == RoofRidgeComponentContract.EndStyle.STEPPED) {
                int inDx = -cardinalStepX(v.tangent());
                int inDz = -cardinalStepZ(v.tangent());
                for (BlockPos baseCol : baseCols) {
                    BlockPos inwardCol = baseCol.add(inDx, 0, inDz);
                    SupportSurface inSup = supportByXz.get(MassBooleanComposition.pack2(inwardCol.getX(), inwardCol.getZ()));
                    if (inSup != null && inSup.canSeatBlockAtLocal(0.5, 0.5)) {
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
            }

            if (supportFail != null) {
                if (spec.strictAttachment()) {
                    return new RoleOutcome(unattachableGap(roofId, roleId, vid, supportFail),
                            new RoleTrace(roleId, "FAILED", placedCount, omittedCount + 1, supportFail, supportEvidence, voxelEvidence));
                }
                omittedCount++;
                lastOmitReason = supportFail;
                warnings.add("skipped ridge_terminal " + vid + " reason=" + supportFail);
                continue;
            }

            // Atomic validation of ALL candidate voxels in this terminal before committing ANY.
            String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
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
            commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
            placedCount += candidates.size();
        }
        String status = placedCount > 0 ? "PLACED" : (omittedCount > 0 ? "OMITTED" : "SKIPPED");
        return new RoleOutcome(null, new RoleTrace(roleId, status, placedCount, omittedCount, lastOmitReason, supportEvidence, voxelEvidence));
    }

    // ── Task 2 & 3: Apex Finial ───────────────────────────────────────────────────────────────────

    private static RoleOutcome executeApexFinial(
            String roofId,
            RoofRidgeComponentContract.Spec spec,
            RoofTopology.RoofTopologyNetwork topo,
            Map<Long, SupportSurface> supportByXz,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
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
            if (spec.strictAttachment()) {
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
                if (spec.strictAttachment()) {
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

        // Atomic validation of EVERY layer & cell of the finial before committing ANY voxel.
        String blockReason = validateUnit(candidates, roleId, occupancy, voids, placed, placedRoleByKey);
        if (blockReason != null) {
            if (spec.strictAttachment()) {
                return new RoleOutcome(unattachableGap(roofId, roleId, apex.id(), blockReason),
                        new RoleTrace(roleId, "FAILED", 0, 1, blockReason, supportEvidence, List.of()));
            }
            warnings.add("omitted apex_finial on roof " + roofId + ": " + blockReason);
            return new RoleOutcome(null, new RoleTrace(roleId, "OMITTED", 0, 1, blockReason, supportEvidence, List.of()));
        }

        List<Map<String, Object>> voxelEvidence = new ArrayList<>();
        commitUnit(candidates, roleId, placed, placedRoleByKey, voxelEvidence);
        return new RoleOutcome(null, new RoleTrace(roleId, "PLACED", candidates.size(), 0, "", supportEvidence, voxelEvidence));
    }

    // ── Shared Atomic Pipeline & Geometry Helpers ─────────────────────────────────────────────────

    private static String buildLinearUnitCandidates(
            RoofRidgeComponentContract.Spec spec,
            RoofRidgeCurveSampler.CurveSample sample,
            List<BlockPos> baseCols,
            List<BlockPos> targetCols,
            Map<Long, SupportSurface> supportByXz,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            boolean allowPartialSkip,
            List<CandidateVoxel> outCandidates,
            List<Map<String, Object>> outSupports
    ) {
        String roleId = spec.role().name().toLowerCase(Locale.ROOT);
        boolean expanded = targetCols.size() > baseCols.size();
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
     * Task 5: When a continuous 3D ridge steps vertically by more than 1 block between consecutive
     * columns (e.g. steep curved slope or high corner lift), insert vertical bridge voxels in the
     * lower column so consecutive voxels maintain 3D connectivity (|dy| <= 1) without overwriting
     * any roof block.
     */
    private static void addVerticalBridgeCandidates(
            List<CandidateVoxel> candidates,
            BlockPos prevCol, int prevBaseY,
            BlockPos curCol, int curBaseY,
            RoofRidgeComponentContract.Spec spec
    ) {
        String bridgeBlock = blockForLayer(spec, 0, Math.max(2, spec.height()), null, false);
        if (curBaseY > prevBaseY + 1) {
            // Rising step: bridge upward in prevCol from prevBaseY + spec.height() up to curBaseY - 1.
            int startY = prevBaseY + spec.height();
            int endY = curBaseY - 1;
            for (int y = startY; y <= endY; y++) {
                candidates.add(new CandidateVoxel(prevCol.getX(), y, prevCol.getZ(), bridgeBlock));
            }
        } else if (prevBaseY > curBaseY + 1) {
            // Descending step: bridge upward in curCol from curBaseY + spec.height() up to prevBaseY - 1.
            int startY = curBaseY + spec.height();
            int endY = prevBaseY - 1;
            for (int y = startY; y <= endY; y++) {
                candidates.add(new CandidateVoxel(curCol.getX(), y, curCol.getZ(), bridgeBlock));
            }
        }
    }

    /** Validates EVERY voxel of an atomic unit BEFORE any voxel is committed. */
    private static String validateUnit(
            List<CandidateVoxel> candidates,
            String roleId,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey
    ) {
        if (candidates.isEmpty()) return "empty_candidate_unit";
        Set<Long> seenInUnit = new HashSet<>();
        for (CandidateVoxel c : candidates) {
            if (!MassBooleanComposition.inPackRange3(c.x(), c.y(), c.z())) {
                return "out_of_pack_bounds";
            }
            long key = MassBooleanComposition.pack3(c.x(), c.y(), c.z());
            if (!seenInUnit.add(key)) continue;
            if (placed.containsKey(key)) {
                // Converging edges of the SAME role (e.g. 4 hip ridges meeting at apex/junction) deduplicate cleanly.
                if (roleId.equals(placedRoleByKey.get(key))) continue;
                return "occupied_by_higher_priority_role";
            }
            if (voids != null && voids.isProtected(c.x(), c.y(), c.z())) {
                return "blocked_by_protected_void";
            }
            if (occupancy != null && occupancy.placeAt(new BlockPos(c.x(), c.y(), c.z())) != null) {
                return "blocked_by_occupancy";
            }
        }
        return null;
    }

    private static void commitUnit(
            List<CandidateVoxel> candidates,
            String roleId,
            Map<Long, BlockPatch> placed,
            Map<Long, String> placedRoleByKey,
            List<Map<String, Object>> voxelEvidence
    ) {
        for (CandidateVoxel c : candidates) {
            long key = MassBooleanComposition.pack3(c.x(), c.y(), c.z());
            if (placed.containsKey(key)) continue;
            BlockPatch patch = new BlockPatch(BlockPatch.PLACE, c.x(), c.y(), c.z(), c.blockState());
            placed.put(key, patch);
            placedRoleByKey.put(key, roleId);
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("x", c.x());
            vm.put("y", c.y());
            vm.put("z", c.z());
            vm.put("block", c.blockState());
            voxelEvidence.add(vm);
        }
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

    /**
     * Task 3: Exact odd/even width parity resolution for linear roles ({@code ridge_crest},
     * {@code ridge_terminal}).
     */
    private static WidthResolution resolveLinearWidth(
            String roofId, String roleId, List<BlockPos> baseCols,
            RoofTopology.Vec3d tangent, RoofRidgeComponentContract.Spec spec
    ) {
        if (baseCols.isEmpty()) return new WidthResolution(baseCols, null);
        if (!spec.widthAuthored()) return new WidthResolution(baseCols, null);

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

    /** Task 3: Exact odd/even width parity resolution for {@code apex_finial}. */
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

    /**
     * Task 4: For {@code STEPPED} profile with expanded footprint (width=3 on odd center),
     * outer columns only populate the base layer ({@code dy=0}) while center column(s) rise to
     * full {@code spec.height()}, creating true stepped narrowing.
     */
    private static int steppedColumnHeight(RoofRidgeComponentContract.Spec spec, boolean isCenter, boolean hasOuterShoulder) {
        if (spec.profile() == RoofRidgeComponentContract.Profile.STEPPED && hasOuterShoulder && !isCenter) {
            return 1;
        }
        return spec.height();
    }

    /**
     * Task 4: Resolves block state for a given vertical layer while strictly preserving locked
     * {@code [...]} BlockStates verbatim.
     */
    private static String blockForLayer(
            RoofRidgeComponentContract.Spec spec, int dy, int totalHeight, String facing, boolean hasSteppedShoulder
    ) {
        boolean isTop = (dy == totalHeight - 1);
        String raw = (isTop && spec.capMaterial() != null) ? spec.capMaterial() : spec.material();
        // Locked BlockState fidelity: NEVER rewrite properties or block ID when [...] is explicitly authored.
        if (raw.contains("[")) {
            return raw;
        }
        if (spec.profile() == RoofRidgeComponentContract.Profile.WALL_CREST) {
            if (!(isTop && spec.capMaterial() != null)) {
                String wall = RoofRidgeComponentContract.resolveWallVariant(raw);
                if (wall != null) return wall;
            }
        }
        if (isTop && spec.profile() == RoofRidgeComponentContract.Profile.SLAB_CAP && !raw.contains("_slab")) {
            String slab = MaterialBlockFamily.slab(raw);
            if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        }
        // On STEPPED profile without an outer width=3 shoulder, narrow/step the top layer via slab cap
        // (when capMaterial wasn't explicitly set) so STEPPED is geometrically distinct from RECTANGULAR.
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
        String slab = MaterialBlockFamily.slab(raw);
        if (slab != null) return BlockStateStringUtil.withProperty(slab, "type", "bottom");
        String wall = RoofRidgeComponentContract.resolveWallVariant(raw);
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
                List.of("Ensure the roof anchor has a flush full-height top surface and is unoccluded/unblocked, or set strict_attachment=false"));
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
        /**
         * Task 1: Verifies actual local VoxelShape top surface at sub-block (lx, lz) meets the
         * integer seating plane {@code blockPos.y + 1.0} with zero air gap. Rejects bottom slabs
         * (y + 0.5) and lower stair steps (y + 0.5).
         */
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
        for (BlockPatch p : surfacePatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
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
