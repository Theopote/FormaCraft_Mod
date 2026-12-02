package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Courtyard domain / boundary audit + per-compile analysis cache (Phase 02.4.2.4-C.1).
 * Does not authorize writes or expand JunctionGrantIndex.
 * Audit enablement must not change construction results.
 */
public final class CourtyardRoofAudit {
    private CourtyardRoofAudit() {}

    public record Record(
            String hostId,
            CourtyardRoofDomain.Completeness domainCompleteness,
            CourtyardRoofDomain.Completeness boundaryCompleteness,
            int coverCells,
            int courtyardCells,
            int recessCells,
            int openToSkyCells,
            int innerEaveEdges,
            int outerEaveEdges,
            int segments,
            boolean analysisEnabled,
            boolean eaveCapabilityDenied,
            int eaveFindings,
            int eaveCandidatePatches,
            int directedRings,
            String detail
    ) {
        public Record {
            hostId = hostId == null ? "" : hostId;
            domainCompleteness = domainCompleteness == null
                    ? CourtyardRoofDomain.Completeness.INCOMPLETE : domainCompleteness;
            boundaryCompleteness = boundaryCompleteness == null
                    ? CourtyardRoofDomain.Completeness.INCOMPLETE : boundaryCompleteness;
            detail = detail == null ? "" : detail;
        }

        /** Compat without eave capability fields. */
        public Record(
                String hostId,
                CourtyardRoofDomain.Completeness domainCompleteness,
                CourtyardRoofDomain.Completeness boundaryCompleteness,
                int coverCells,
                int courtyardCells,
                int recessCells,
                int openToSkyCells,
                int innerEaveEdges,
                int outerEaveEdges,
                int segments,
                boolean analysisEnabled,
                String detail
        ) {
            this(hostId, domainCompleteness, boundaryCompleteness, coverCells, courtyardCells,
                    recessCells, openToSkyCells, innerEaveEdges, outerEaveEdges, segments,
                    analysisEnabled, false, 0, 0, 0, detail);
        }
    }

    /** Cached per-host analysis for one compile (O(n) reuse). */
    public record CachedHost(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            CourtyardEaveCapability.Report eaveReport
    ) {}

    private static final ThreadLocal<List<Record>> LAST = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<Boolean> ENABLED = ThreadLocal.withInitial(() -> Boolean.TRUE);
    private static final ThreadLocal<Map<String, CachedHost>> CACHE =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private static final ThreadLocal<List<BlockPatchRef>> EXECUTED =
            ThreadLocal.withInitial(ArrayList::new);

    /** Lightweight accepted eave evidence (production EXECUTED only). */
    public record BlockPatchRef(String writerId, int x, int y, int z, String blockState) {}

    public static void clear() {
        LAST.get().clear();
        CACHE.get().clear();
        EXECUTED.get().clear();
    }

    public static void setEnabled(boolean enabled) {
        ENABLED.set(enabled);
    }

    public static boolean isEnabled() {
        return Boolean.TRUE.equals(ENABLED.get());
    }

    public static void putCache(String hostId, CachedHost cached) {
        if (hostId == null || hostId.isBlank() || cached == null) return;
        CACHE.get().put(hostId, cached);
    }

    public static CachedHost getCache(String hostId) {
        if (hostId == null) return null;
        return CACHE.get().get(hostId);
    }

    public static Map<String, CachedHost> allCache() {
        return Map.copyOf(CACHE.get());
    }

    public static void recordExecuted(String writerId, int x, int y, int z, String blockState) {
        EXECUTED.get().add(new BlockPatchRef(writerId, x, y, z, blockState));
    }

    public static List<BlockPatchRef> lastExecuted() {
        return List.copyOf(EXECUTED.get());
    }

    public static void record(Record record) {
        if (record == null || !isEnabled()) return;
        LAST.get().add(record);
    }

    public static void recordAnalysis(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary
    ) {
        recordAnalysis(domain, boundary, null);
    }

    public static void recordAnalysis(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            CourtyardEaveCapability.Report eaveReport
    ) {
        if (domain != null) {
            putCache(domain.hostId(), new CachedHost(domain, boundary, eaveReport));
        }
        if (!isEnabled() || domain == null) return;
        int inner = 0;
        int outer = 0;
        int segs = 0;
        CourtyardRoofDomain.Completeness bComp = CourtyardRoofDomain.Completeness.INCOMPLETE;
        if (boundary != null) {
            bComp = boundary.completeness();
            segs = boundary.segments().size();
            for (var e : boundary.edges()) {
                if (e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE) inner++;
                else if (e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE) outer++;
            }
            if (boundary.directedEdges() != null) {
                for (var e : boundary.directedEdges()) {
                    if (e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE) {
                        // prefer directed counts when edges() lagged
                    }
                }
            }
        }
        boolean denied = eaveReport != null && eaveReport.anyDenied();
        int findings = eaveReport == null ? 0 : eaveReport.findings().size();
        // Probe counts only — not oak_slab production substitutes.
        int eavePatches = 0;
        if (eaveReport != null) {
            eavePatches = eaveReport.allowedOuterProbes().size()
                    + eaveReport.allowedInnerProbes().size();
        }
        int rings = boundary == null ? 0 : boundary.rings().size();
        record(new Record(
                domain.hostId(),
                domain.completeness(),
                bComp,
                domain.unionCoverable().size(),
                domain.enclosedCourtyardCells().size(),
                domain.exteriorRecessCells().size(),
                domain.openToSkyCells().size(),
                inner,
                outer,
                segs,
                true,
                denied,
                findings,
                eavePatches,
                rings,
                domain.detail() + "|" + (boundary == null ? "" : boundary.detail())
                        + (eaveReport == null ? "" : "|" + eaveReport.detail())
                        + ";eaveProbes=" + eavePatches
                        + ";rings=" + rings));
    }

    public static List<Record> lastRecords() {
        return List.copyOf(LAST.get());
    }
}
