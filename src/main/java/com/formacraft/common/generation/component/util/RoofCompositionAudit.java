package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compile-scoped audit of roof composition flush outcomes (Phase 02.4.2.2-C.1 / 02.4.2.3-A).
 * Classification: GEOMETRY diagnostics — not a design authority.
 */
public final class RoofCompositionAudit {
    private RoofCompositionAudit() {}

    /** Optional immutable terminal evidence. Never feeds routing or write authorization. */
    public record FinalState(Map<Long, PatchSemanticIndex.Ownership> ownership,
            Map<Long,String> states, Map<Long,String> writerTypes, String executedInput,
            Map<String,Set<Long>> roofOpenings,
            ProtectedVoidIndex.Snapshot protection, List<RoofSurfaceQuery.Surface> surfaces) {
        public FinalState {
            ownership = Map.copyOf(ownership); states = Map.copyOf(states); writerTypes = Map.copyOf(writerTypes);
            var copy = new HashMap<String,Set<Long>>();
            roofOpenings.forEach((id,cells) -> copy.put(id,Set.copyOf(cells)));
            roofOpenings = Map.copyOf(copy); surfaces = List.copyOf(surfaces);
        }
    }
    private static final ThreadLocal<Boolean> CAPTURE_FINAL = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<FinalState> FINAL_STATE = new ThreadLocal<>();
    public record ClipStage(String writerId, String hostId, String regionId, String stage,
            int proposedPlaces, int retainedPlaces, List<Long> removedPlanCells) {}
    /**
     * Diagnostic execution envelope separating continuous design metrics, actual pre-clip BlockPos
     * and VoxelShape physical top-surface bounds, and final post-clip occupancy (C.0 Task 0.5).
     * Diagnostic only — NEVER a design authority or input to Phase C topology extraction.
     */
    public record ExecutionEnvelope(
            String roofId,
            int baseY,
            int baseRoofHeight,
            double designedRidgeY,
            double designedApexY,
            double continuousMaxY,
            int preClipBlockMaxY,
            double preClipPhysicalTopMaxY,
            int finalOccupiedMinY,
            int finalOccupiedMaxY
    ) {
        /** Compat accessor for pre-clip integer BlockPos max Y. */
        public int preClipVoxelMaxY() { return preClipBlockMaxY; }

        public ExecutionEnvelope withFinalOccupancy(int minY, int maxY) {
            return new ExecutionEnvelope(roofId, baseY, baseRoofHeight, designedRidgeY, designedApexY,
                    continuousMaxY, preClipBlockMaxY, preClipPhysicalTopMaxY, minY, maxY);
        }
    }
    private static final ThreadLocal<Map<String, ExecutionEnvelope>> EXECUTION_ENVELOPES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    public static void recordExecutionEnvelope(String roofId, int baseRoofHeight, double continuousMaxY, int preClipBlockMaxY) {
        recordExecutionEnvelope(roofId, 0, baseRoofHeight, baseRoofHeight - 1, baseRoofHeight - 1,
                continuousMaxY, preClipBlockMaxY, preClipBlockMaxY + 1.0);
    }
    public static void recordExecutionEnvelope(
            String roofId, int baseY, int baseRoofHeight, double designedRidgeY, double designedApexY,
            double continuousMaxY, int preClipBlockMaxY, double preClipPhysicalTopMaxY) {
        if (roofId == null || roofId.isBlank()) return;
        EXECUTION_ENVELOPES.get().put(roofId, new ExecutionEnvelope(
                roofId, baseY, baseRoofHeight, designedRidgeY, designedApexY,
                continuousMaxY, preClipBlockMaxY, preClipPhysicalTopMaxY,
                Integer.MAX_VALUE, Integer.MIN_VALUE));
    }
    public static void updateFinalEnvelopeOccupancy(String roofId, int minY, int maxY) {
        if (roofId == null || roofId.isBlank()) return;
        ExecutionEnvelope cur = EXECUTION_ENVELOPES.get().get(roofId);
        if (cur != null) {
            EXECUTION_ENVELOPES.get().put(roofId, cur.withFinalOccupancy(minY, maxY));
        }
    }
    public static ExecutionEnvelope lastExecutionEnvelope(String roofId) {
        return roofId == null ? null : EXECUTION_ENVELOPES.get().get(roofId);
    }
    private static final ThreadLocal<List<ClipStage>> CLIP_STAGES = ThreadLocal.withInitial(ArrayList::new);
    public static List<ClipStage> lastClipStages() { return List.copyOf(CLIP_STAGES.get()); }
    public static void recordClip(String writer, String host, String region, String stage,
            List<com.formacraft.common.patch.BlockPatch> before, List<com.formacraft.common.patch.BlockPatch> after) {
        if (!capturesFinalState()) return;
        Set<Long> proposed = new HashSet<>(), retained = new HashSet<>();
        for (var p:before) if (GeneratedSurfaceCapture.occupied(p)) proposed.add(MassBooleanComposition.pack3(p.dx(),p.dy(),p.dz()));
        for (var p:after) if (GeneratedSurfaceCapture.occupied(p)) retained.add(MassBooleanComposition.pack3(p.dx(),p.dy(),p.dz()));
        int count=proposed.size(); proposed.removeAll(retained);
        CLIP_STAGES.get().add(new ClipStage(writer,host,region,stage,count,retained.size(),proposed.stream().sorted().toList()));
    }
    public static void setCaptureFinalState(boolean enabled) {
        CAPTURE_FINAL.set(enabled); FINAL_STATE.remove();
    }
    public static boolean capturesFinalState() { return CAPTURE_FINAL.get(); }
    public static void publishFinalState(FinalState state) {
        if (capturesFinalState()) FINAL_STATE.set(state);
    }
    public static FinalState lastFinalState() { return FINAL_STATE.get(); }

    public record FlushRecord(
            String groupId,
            RoofCompositionPlanner.Outcome outcome,
            RoofCompositionTrim.Topology topology,
            RoofCompositionTrim.Topology authoredTopology,
            RoofCompositionTrim.Topology resolvedTopology,
            RoofCompositionTrim.Topology executedTopology,
            List<String> roofIds,
            int patchCount,
            String detail
    ) {
        public FlushRecord {
            outcome = outcome == null ? RoofCompositionPlanner.Outcome.REJECTED : outcome;
            topology = topology == null ? RoofCompositionTrim.Topology.UNKNOWN : topology;
            authoredTopology = authoredTopology == null ? topology : authoredTopology;
            resolvedTopology = resolvedTopology == null ? topology : resolvedTopology;
            executedTopology = executedTopology == null ? topology : executedTopology;
            roofIds = roofIds == null ? List.of() : List.copyOf(roofIds);
            detail = detail == null ? "" : detail;
        }

        /** Compat ctor — topology used for authored/resolved/executed. */
        public FlushRecord(
                String groupId,
                RoofCompositionPlanner.Outcome outcome,
                RoofCompositionTrim.Topology topology,
                List<String> roofIds,
                int patchCount,
                String detail
        ) {
            this(groupId, outcome, topology, topology, topology, topology, roofIds, patchCount, detail);
        }
    }

    /**
     * Execution strategy + trim stats for composed flushes (Phase 02.4.2.4-A Task0).
     * Classification: GEOMETRY diagnostics — not design authority.
     */
    public record StrategyRecord(
            String groupId,
            String strategy,
            int eaveHeightA,
            int eaveHeightB,
            int trimCountA,
            int trimCountB,
            int seamCount3d,
            List<String> roofIds,
            String detail
    ) {
        public StrategyRecord {
            groupId = groupId == null ? "" : groupId;
            strategy = strategy == null ? "" : strategy;
            roofIds = roofIds == null ? List.of() : List.copyOf(roofIds);
            detail = detail == null ? "" : detail;
        }

        public boolean differentEaveLocal() {
            return "DIFFERENT_EAVE_LOCAL".equalsIgnoreCase(strategy);
        }

        public int trimCount() {
            return Math.max(0, trimCountA) + Math.max(0, trimCountB);
        }
    }

    private static final ThreadLocal<List<FlushRecord>> LAST = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<List<StrategyRecord>> STRATEGIES =
            ThreadLocal.withInitial(ArrayList::new);
    /** Per composed roof: seam XZ bands for spatially scoped quality soft-omit (Task A5). */
    private static final ThreadLocal<Map<String, Set<Long>>> SEAM_XZ =
            ThreadLocal.withInitial(HashMap::new);
    /**
     * Accepted composed PLACE cells by writer id (pack3 → blockstate).
     * Survives for FG09 ownership checks without material blacklists (A6).
     */
    private static final ThreadLocal<Map<String, Map<Long, String>>> ACCEPTED_BY_WRITER =
            ThreadLocal.withInitial(HashMap::new);
    /**
     * C.1/C.2 derived topology per roof id:
     * - UNBOUND_TOPOLOGIES: stage-1 design topology emitted by RoofGenerator (component-local emit space).
     * - TOPOLOGIES: stage-2 final-bound topology populated by ComponentPlanCompiler after host clipping & arbitration.
     * - TOPOLOGY_STATUSES: explicit extraction/gating status (never silently swallowed).
     */
    private static final ThreadLocal<Map<String, RoofTopology.RoofTopologyNetwork>> UNBOUND_TOPOLOGIES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    private static final ThreadLocal<Map<String, RoofTopology.RoofTopologyNetwork>> TOPOLOGIES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    private static final ThreadLocal<Map<String, RoofTopology.TopologyStatus>> TOPOLOGY_STATUSES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    /** Phase 02.4.3-C.3.1 Task 1: authoritative continuous ResolvedRoofSurface recorded during RoofGenerator solving. */
    private static final ThreadLocal<Map<String, ResolvedRoofSurface>> RESOLVED_SURFACES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    /** Phase 02.4.3-C.3.1 Task 2: last production multi-roof group intersection result (diagnostic). */
    private static final ThreadLocal<CompositeRoofIntersectionSolver.GroupIntersectionResult> LAST_GROUP_INTERSECTION =
            new ThreadLocal<>();
    /** Phase 02.4.3-D.0 Tasks 3–6: per-tier vertical envelopes and host-penetration audit. */
    private static final ThreadLocal<Map<String, MultiTierRoofContract.TierEnvelope>> TIER_ENVELOPES =
            ThreadLocal.withInitial(java.util.LinkedHashMap::new);

    public static void clear() {
        FINAL_STATE.remove();
        EXECUTION_ENVELOPES.get().clear();
        CLIP_STAGES.get().clear();
        LAST.get().clear();
        STRATEGIES.get().clear();
        SEAM_XZ.get().clear();
        ACCEPTED_BY_WRITER.get().clear();
        UNBOUND_TOPOLOGIES.get().clear();
        TOPOLOGIES.get().clear();
        TOPOLOGY_STATUSES.get().clear();
        RESOLVED_SURFACES.get().clear();
        LAST_GROUP_INTERSECTION.remove();
        TIER_ENVELOPES.get().clear();
    }

    public static void recordTierEnvelope(MultiTierRoofContract.TierEnvelope envelope) {
        if (envelope == null || envelope.roofId() == null || envelope.roofId().isBlank()) return;
        TIER_ENVELOPES.get().put(envelope.roofId(), envelope);
    }

    public static MultiTierRoofContract.TierEnvelope lastTierEnvelope(String roofId) {
        return roofId == null ? null : TIER_ENVELOPES.get().get(roofId);
    }

    public static Map<String, MultiTierRoofContract.TierEnvelope> lastTierEnvelopes() {
        return Map.copyOf(TIER_ENVELOPES.get());
    }

    public static void recordGroupIntersection(CompositeRoofIntersectionSolver.GroupIntersectionResult result) {
        LAST_GROUP_INTERSECTION.set(result);
    }

    public static CompositeRoofIntersectionSolver.GroupIntersectionResult lastGroupIntersection() {
        return LAST_GROUP_INTERSECTION.get();
    }

    /** Phase 02.4.3-C.3.1 Task 1: record authoritative ResolvedRoofSurface from RoofGenerator (emit space). */
    public static void recordResolvedSurface(ResolvedRoofSurface surface) {
        if (surface == null || surface.roofId() == null || surface.roofId().isBlank()) return;
        RESOLVED_SURFACES.get().put(surface.roofId(), surface);
    }

    public static ResolvedRoofSurface lastResolvedSurface(String roofId) {
        return roofId == null ? null : RESOLVED_SURFACES.get().get(roofId);
    }

    /** Stage 1 (C.2 Task 0.1): record unbound design topology from RoofGenerator. */
    public static void recordUnboundTopology(RoofTopology.RoofTopologyNetwork network) {
        if (network == null || network.roofId() == null || network.roofId().isBlank()) return;
        UNBOUND_TOPOLOGIES.get().put(network.roofId(), network);
        TOPOLOGY_STATUSES.get().put(network.roofId(), RoofTopology.TopologyStatus.EXTRACTED);
    }

    public static RoofTopology.RoofTopologyNetwork lastUnboundTopology(String roofId) {
        return roofId == null ? null : UNBOUND_TOPOLOGIES.get().get(roofId);
    }

    public static void recordTopologyStatus(String roofId, RoofTopology.TopologyStatus status) {
        if (roofId == null || roofId.isBlank() || status == null) return;
        TOPOLOGY_STATUSES.get().put(roofId, status);
    }

    public static RoofTopology.TopologyStatus lastTopologyStatus(String roofId) {
        return roofId == null ? null : TOPOLOGY_STATUSES.get().get(roofId);
    }

    /** Stage 2 (C.2 Task 0.1): record final-bound topology after host clip + occupancy arbitration. */
    public static void recordTopology(RoofTopology.RoofTopologyNetwork network) {
        if (network == null || network.roofId() == null || network.roofId().isBlank()) return;
        TOPOLOGIES.get().put(network.roofId(), network);
        TOPOLOGY_STATUSES.get().put(network.roofId(), RoofTopology.TopologyStatus.BOUND_FINAL);
    }

    public static RoofTopology.RoofTopologyNetwork lastTopology(String roofId) {
        return roofId == null ? null : TOPOLOGIES.get().get(roofId);
    }

    public static Map<String, RoofTopology.RoofTopologyNetwork> lastTopologies() {
        return Map.copyOf(TOPOLOGIES.get());
    }

    /** True when two roof IDs participated in the same composed flush group (C.2 Task 0.5). */
    public static boolean areComposedSiblings(String roofA, String roofB) {
        if (roofA == null || roofB == null || roofA.isBlank() || roofB.isBlank()) return false;
        if (roofA.equalsIgnoreCase(roofB)) return true;
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() != RoofCompositionPlanner.Outcome.COMPOSED) continue;
            boolean hasA = false, hasB = false;
            for (String id : r.roofIds()) {
                if (roofA.equalsIgnoreCase(id)) hasA = true;
                if (roofB.equalsIgnoreCase(id)) hasB = true;
            }
            if (hasA && hasB) return true;
        }
        return false;
    }

    public static void record(FlushRecord record) {
        if (record == null) return;
        LAST.get().add(record);
    }

    public static void recordStrategy(StrategyRecord record) {
        if (record == null) return;
        STRATEGIES.get().add(record);
    }

    public static List<StrategyRecord> lastStrategies() {
        return List.copyOf(STRATEGIES.get());
    }

    public static boolean anyDifferentEaveLocal() {
        for (StrategyRecord r : STRATEGIES.get()) {
            if (r != null && r.differentEaveLocal()) return true;
        }
        return false;
    }

    /** Record accepted occupancy PLACE cells for a composed writer (A6). */
    public static void recordAcceptedOwnership(String writerId, long pack3, String blockState) {
        if (writerId == null || writerId.isBlank()) return;
        if (!MassBooleanComposition.inPackRange3(
                MassBooleanComposition.unpack3X(pack3),
                MassBooleanComposition.unpack3Y(pack3),
                MassBooleanComposition.unpack3Z(pack3))) {
            return;
        }
        ACCEPTED_BY_WRITER.get()
                .computeIfAbsent(writerId, k -> new HashMap<>())
                .put(pack3, blockState == null ? "" : blockState);
    }

    public static Map<String, Map<Long, String>> lastAcceptedByWriter() {
        Map<String, Map<Long, String>> src = ACCEPTED_BY_WRITER.get();
        Map<String, Map<Long, String>> out = new HashMap<>();
        for (var e : src.entrySet()) {
            out.put(e.getKey(), Map.copyOf(e.getValue()));
        }
        return Map.copyOf(out);
    }

    /** Register seam XZ for a composed roof member (pack2 keys). */
    public static void recordSeamBand(String roofId, Set<Long> xzBand) {
        if (roofId == null || roofId.isBlank() || xzBand == null || xzBand.isEmpty()) return;
        SEAM_XZ.get().computeIfAbsent(roofId, k -> new HashSet<>()).addAll(xzBand);
    }

    public static List<FlushRecord> lastRecords() {
        return List.copyOf(LAST.get());
    }

    public static boolean anyComposed() {
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED) return true;
        }
        return false;
    }

    /** True when {@code roofId} is a member of a COMPOSED flush record. */
    public static boolean isComposedRoof(String roofId) {
        if (roofId == null || roofId.isBlank()) return false;
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() != RoofCompositionPlanner.Outcome.COMPOSED) continue;
            for (String id : r.roofIds()) {
                if (id != null && id.equalsIgnoreCase(roofId)) return true;
            }
        }
        return false;
    }

    /**
     * True when (x,z) lies on/near a recorded composed seam band for this roof.
     * Soft quality omit must use this — not whole-roof membership alone.
     */
    public static boolean isNearComposedSeam(String roofId, int x, int z, int dilate) {
        if (roofId == null || roofId.isBlank()) return false;
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        Set<Long> band = lookupSeam(roofId);
        if (band == null || band.isEmpty()) return false;
        int d = Math.max(0, dilate);
        for (int dx = -d; dx <= d; dx++) {
            for (int dz = -d; dz <= d; dz++) {
                int xx = x + dx;
                int zz = z + dz;
                if (!MassBooleanComposition.inPackRange2(xx, zz)) continue;
                if (band.contains(MassBooleanComposition.pack2(xx, zz))) return true;
            }
        }
        return false;
    }

    private static Set<Long> lookupSeam(String roofId) {
        Map<String, Set<Long>> map = SEAM_XZ.get();
        Set<Long> band = map.get(roofId);
        if (band != null) return band;
        for (var e : map.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(roofId)) return e.getValue();
        }
        return null;
    }

    public static boolean anyComposed(RoofCompositionTrim.Topology topology) {
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() != RoofCompositionPlanner.Outcome.COMPOSED) continue;
            if (r.executedTopology() == topology || r.topology() == topology) {
                return true;
            }
        }
        return false;
    }

    public static boolean anyExecuted(RoofCompositionTrim.Topology topology) {
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED
                    && r.executedTopology() == topology) {
                return true;
            }
        }
        return false;
    }
}
