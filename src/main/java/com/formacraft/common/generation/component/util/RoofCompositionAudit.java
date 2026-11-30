package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Compile-scoped audit of roof composition flush outcomes (Phase 02.4.2.2-C.1).
 * Classification: GEOMETRY diagnostics — not a design authority.
 */
public final class RoofCompositionAudit {
    private RoofCompositionAudit() {}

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

    private static final ThreadLocal<List<FlushRecord>> LAST = ThreadLocal.withInitial(ArrayList::new);

    public static void clear() {
        LAST.get().clear();
    }

    public static void record(FlushRecord record) {
        if (record == null) return;
        LAST.get().add(record);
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

    /** True when {@code roofId} is a member of a COMPOSED flush record (scoped soft-omit). */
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

    public static boolean anyComposed(RoofCompositionTrim.Topology topology) {
        for (FlushRecord r : LAST.get()) {
            if (r.outcome() != RoofCompositionPlanner.Outcome.COMPOSED) continue;
            // Prefer executed topology when geometry differs from authored bind.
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
