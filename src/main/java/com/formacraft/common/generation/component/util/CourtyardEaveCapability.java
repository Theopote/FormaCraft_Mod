package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Inner/outer eave capability gate (Phase 02.4.2.4-A/B Task C).
 * <p>
 * Evidence-only for this batch: does not execute eave overhang writes.
 * Outer eaves must not invade foreign host solids; inner eaves must not violate OPEN_TO_SKY.
 * Narrow courtyards must not auto-cap. Classification: HARD_CONSTRAINT / GEOMETRY.
 */
public final class CourtyardEaveCapability {
    private CourtyardEaveCapability() {}

    public enum Verdict {
        ALLOW_OUTER_PROBE,
        ALLOW_INNER_PROBE,
        DENY_FOREIGN_HOST,
        DENY_OPEN_TO_SKY,
        DENY_AUTO_CAP,
        DENY_MUTATE_MASS,
        INCOMPLETE_EVIDENCE
    }

    public record Finding(
            Verdict verdict,
            long edgePack2,
            int probeDx,
            int probeDz,
            String detail
    ) {
        public Finding {
            verdict = verdict == null ? Verdict.INCOMPLETE_EVIDENCE : verdict;
            detail = detail == null ? "" : detail;
        }
    }

    public record Report(
            List<Finding> findings,
            boolean anyDenied,
            String detail
    ) {
        public Report {
            findings = findings == null ? List.of() : List.copyOf(findings);
            detail = detail == null ? "" : detail;
        }
    }

    /**
     * Probe one-cell eave extensions from extracted edges. Never mutates mass or courtyard size.
     */
    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover
    ) {
        if (domain == null || boundary == null) {
            return new Report(List.of(new Finding(
                    Verdict.INCOMPLETE_EVIDENCE, -1L, 0, 0, "missing_analysis")), true, "incomplete");
        }
        if (domain.completeness() != CourtyardRoofDomain.Completeness.COMPLETE
                || boundary.completeness() != CourtyardRoofDomain.Completeness.COMPLETE) {
            return new Report(List.of(new Finding(
                    Verdict.INCOMPLETE_EVIDENCE, -1L, 0, 0, "incomplete_domain_or_boundary")),
                    true, "incomplete");
        }

        Set<Long> sky = domain.openToSkyCells();
        Set<Long> cover = domain.unionCoverable();
        Set<Long> foreign = foreignHostCover == null ? Set.of() : foreignHostCover;
        List<Finding> out = new ArrayList<>();

        // Narrow courtyard auto-cap detection: if both facing INNER_EAVE probes meet, deny.
        for (var e : boundary.edges()) {
            if (e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE) {
                int px = MassBooleanComposition.unpackX(e.pack2()) + e.normalDx();
                int pz = MassBooleanComposition.unpackZ(e.pack2()) + e.normalDz();
                if (!MassBooleanComposition.inPackRange2(px, pz)) {
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, e.pack2(),
                            e.normalDx(), e.normalDz(), "inner_out_of_pack"));
                    continue;
                }
                long probe = MassBooleanComposition.pack2(px, pz);
                Set<Long> yard = domain.enclosedCourtyardCells();
                if (sky.contains(probe) || yard.contains(probe)) {
                    // Distance through open yard to opposite cover; ≤2 ⇒ both eaves would meet.
                    int cx = px;
                    int cz = pz;
                    int dist = 0;
                    while (dist < 8
                            && MassBooleanComposition.inPackRange2(cx, cz)
                            && (yard.contains(MassBooleanComposition.pack2(cx, cz))
                            || sky.contains(MassBooleanComposition.pack2(cx, cz)))) {
                        cx += e.normalDx();
                        cz += e.normalDz();
                        dist++;
                    }
                    if (MassBooleanComposition.inPackRange2(cx, cz)
                            && cover.contains(MassBooleanComposition.pack2(cx, cz))
                            && dist <= 2) {
                        out.add(new Finding(Verdict.DENY_AUTO_CAP, e.pack2(),
                                e.normalDx(), e.normalDz(),
                                "narrow_courtyard_would_cap dist=" + dist));
                        continue;
                    }
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, e.pack2(),
                            e.normalDx(), e.normalDz(), "inner_open_kept"));
                } else {
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, e.pack2(),
                            e.normalDx(), e.normalDz(), "inner_probe"));
                }
            } else if (e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE
                    || e.type() == CourtyardRoofBoundary.EdgeType.CONVEX_EDGE
                    || e.type() == CourtyardRoofBoundary.EdgeType.CONCAVE_EDGE) {
                int px = MassBooleanComposition.unpackX(e.pack2()) + e.normalDx();
                int pz = MassBooleanComposition.unpackZ(e.pack2()) + e.normalDz();
                if (!MassBooleanComposition.inPackRange2(px, pz)) {
                    out.add(new Finding(Verdict.ALLOW_OUTER_PROBE, e.pack2(),
                            e.normalDx(), e.normalDz(), "outer_out_of_pack"));
                    continue;
                }
                long probe = MassBooleanComposition.pack2(px, pz);
                if (foreign.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_FOREIGN_HOST, e.pack2(),
                            e.normalDx(), e.normalDz(), "foreign_host"));
                } else if (sky.contains(probe) || domain.enclosedCourtyardCells().contains(probe)) {
                    // Outer eave must not swing into protected courtyard.
                    out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, e.pack2(),
                            e.normalDx(), e.normalDz(), "outer_into_open_sky"));
                } else {
                    out.add(new Finding(Verdict.ALLOW_OUTER_PROBE, e.pack2(),
                            e.normalDx(), e.normalDz(), "outer_probe"));
                }
            } else if (e.type() == CourtyardRoofBoundary.EdgeType.PROTECTED_OPENING_EDGE) {
                out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, e.pack2(),
                        e.normalDx(), e.normalDz(), "protected_opening"));
            }
        }

        boolean denied = false;
        for (Finding f : out) {
            if (f.verdict().name().startsWith("DENY")
                    || f.verdict() == Verdict.INCOMPLETE_EVIDENCE) {
                denied = true;
                break;
            }
        }
        return new Report(out, denied, "findings=" + out.size());
    }
}
