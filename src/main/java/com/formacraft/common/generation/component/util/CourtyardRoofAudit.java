package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only courtyard domain / boundary audit (Phase 02.4.2.4-A/B Task D).
 * Does not authorize writes or expand JunctionGrantIndex.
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

    private static final ThreadLocal<List<Record>> LAST = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<Boolean> ENABLED = ThreadLocal.withInitial(() -> Boolean.TRUE);

    public static void clear() {
        LAST.get().clear();
    }

    public static void setEnabled(boolean enabled) {
        ENABLED.set(enabled);
    }

    public static boolean isEnabled() {
        return Boolean.TRUE.equals(ENABLED.get());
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
                else if (e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE
                        || e.type() == CourtyardRoofBoundary.EdgeType.CONVEX_EDGE
                        || e.type() == CourtyardRoofBoundary.EdgeType.CONCAVE_EDGE) {
                    outer++;
                }
            }
        }
        boolean denied = eaveReport != null && eaveReport.anyDenied();
        int findings = eaveReport == null ? 0 : eaveReport.findings().size();
        int elev = domain.bands().isEmpty() ? 0 : domain.bands().get(0).elevationY();
        // Evidence-only eave candidate build (C5) — does not commit patches here.
        int eavePatches = 0;
        if (eaveReport != null) {
            var cand = CourtyardEaveEmit.emit(
                    domain.hostId(), eaveReport, elev, "minecraft:oak_slab", 1);
            eavePatches = cand.patches().size();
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
                        + ";eaveCand=" + eavePatches
                        + ";rings=" + rings));
    }

    public static List<Record> lastRecords() {
        return List.copyOf(LAST.get());
    }
}
