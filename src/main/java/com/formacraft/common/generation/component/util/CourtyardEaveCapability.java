package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Inner/outer eave capability gate (Phase 02.4.2.4-C Task C4).
 * <p>
 * Outer eaves must not invade foreign host solids. Inner eaves must not violate
 * OPEN_TO_SKY protected cores. Narrow courtyards must not auto-cap across the full
 * overhang candidate union. Incomplete analysis never returns ALLOW.
 * Classification: HARD_CONSTRAINT / GEOMETRY.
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
        DENY_OUT_OF_PACK,
        INCOMPLETE_EVIDENCE
    }

    public record Finding(
            Verdict verdict,
            long edgePack2,
            int probeDx,
            int probeDz,
            int overhang,
            String detail
    ) {
        public Finding {
            verdict = verdict == null ? Verdict.INCOMPLETE_EVIDENCE : verdict;
            detail = detail == null ? "" : detail;
        }

        public Finding(Verdict verdict, long edgePack2, int probeDx, int probeDz, String detail) {
            this(verdict, edgePack2, probeDx, probeDz, 1, detail);
        }
    }

    public record Report(
            List<Finding> findings,
            Set<Long> allowedOuterProbes,
            Set<Long> allowedInnerProbes,
            boolean anyDenied,
            String detail
    ) {
        public Report {
            findings = findings == null ? List.of() : List.copyOf(findings);
            allowedOuterProbes = allowedOuterProbes == null ? Set.of() : Set.copyOf(allowedOuterProbes);
            allowedInnerProbes = allowedInnerProbes == null ? Set.of() : Set.copyOf(allowedInnerProbes);
            detail = detail == null ? "" : detail;
        }

        /** Compat without probe sets. */
        public Report(List<Finding> findings, boolean anyDenied, String detail) {
            this(findings, Set.of(), Set.of(), anyDenied, detail);
        }
    }

    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover
    ) {
        return evaluate(domain, boundary, foreignHostCover, 1);
    }

    /**
     * @param overhangCells design overhang distance in plan cells (≥1)
     */
    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover,
            int overhangCells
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

        int overhang = Math.max(1, overhangCells);
        Set<Long> sky = domain.openToSkyCells();
        Set<Long> cover = domain.unionCoverable();
        Set<Long> foreign = foreignHostCover == null ? Set.of() : foreignHostCover;
        Set<Long> yard = domain.enclosedCourtyardCells();
        List<Finding> out = new ArrayList<>();
        LinkedHashSet<Long> allowOuter = new LinkedHashSet<>();
        LinkedHashSet<Long> allowInner = new LinkedHashSet<>();
        LinkedHashSet<Long> allInnerCandidates = new LinkedHashSet<>();

        List<CourtyardRoofBoundary.DirectedEdge> directed = boundary.directedEdges();
        if (directed.isEmpty()) {
            // Fall back to EdgeCell view.
            for (var e : boundary.edges()) {
                evaluateEdge(e.pack2(), e.normalDx(), e.normalDz(), e.type(), overhang,
                        cover, sky, yard, foreign, out, allowOuter, allowInner, allInnerCandidates);
            }
        } else {
            for (var e : directed) {
                evaluateEdge(e.solidCell(), e.normalDx(), e.normalDz(), e.type(), overhang,
                        cover, sky, yard, foreign, out, allowOuter, allowInner, allInnerCandidates);
            }
        }

        // Narrow courtyard: if union of all inner overhang candidates would meet/cover yard
        // or reach opposite cover within overhang span, DENY_AUTO_CAP once.
        if (!allInnerCandidates.isEmpty() && !yard.isEmpty()) {
            boolean wouldCap = false;
            if (allInnerCandidates.containsAll(yard) || overlaps(allInnerCandidates, cover)) {
                wouldCap = true;
            } else {
                // Opposite-face meeting: any two candidates adjacent across remaining yard core.
                for (long k : allInnerCandidates) {
                    int x = MassBooleanComposition.unpackX(k);
                    int z = MassBooleanComposition.unpackZ(k);
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        long n = MassBooleanComposition.inPackRange2(x + d[0], z + d[1])
                                ? MassBooleanComposition.pack2(x + d[0], z + d[1]) : -1L;
                        if (n >= 0 && allInnerCandidates.contains(n) && yard.contains(n)) {
                            // two overhangs sandwich a yard cell of width 0 between them — ok
                        }
                        if (n >= 0 && cover.contains(n) && yard.contains(k)) {
                            wouldCap = true;
                        }
                    }
                }
            }
            // Distance-based: yard width along any axis ≤ 2*overhang → auto-cap risk.
            if (!wouldCap) {
                wouldCap = yardTooNarrowForOverhang(yard, cover, overhang);
            }
            if (wouldCap) {
                out.add(new Finding(Verdict.DENY_AUTO_CAP, -1L, 0, 0, overhang,
                        "narrow_courtyard_overhang_union"));
                allowInner.clear();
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
        return new Report(out, allowOuter, allowInner, denied,
                "findings=" + out.size()
                        + ";allowOuter=" + allowOuter.size()
                        + ";allowInner=" + allowInner.size());
    }

    private enum EdgeTypeLike { INNER, OUTER, PROTECTED, OTHER }

    private static EdgeTypeLike mapType(CourtyardRoofBoundary.EdgeType t) {
        if (t == null) return EdgeTypeLike.OTHER;
        return switch (t) {
            case INNER_EAVE -> EdgeTypeLike.INNER;
            case OUTER_EAVE, CONVEX_EDGE, CONCAVE_EDGE -> EdgeTypeLike.OUTER;
            case PROTECTED_OPENING_EDGE -> EdgeTypeLike.PROTECTED;
            default -> EdgeTypeLike.OTHER;
        };
    }

    private static void evaluateEdge(
            long solid,
            int ndx,
            int ndz,
            CourtyardRoofBoundary.EdgeType edgeType,
            int overhang,
            Set<Long> cover,
            Set<Long> sky,
            Set<Long> yard,
            Set<Long> foreign,
            List<Finding> out,
            Set<Long> allowOuter,
            Set<Long> allowInner,
            Set<Long> allInnerCandidates
    ) {
        EdgeTypeLike type = mapType(edgeType);

        if (type == EdgeTypeLike.PROTECTED || type == EdgeTypeLike.OTHER) {
            if (type == EdgeTypeLike.PROTECTED) {
                out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, solid, ndx, ndz, overhang,
                        "protected_opening"));
            }
            return;
        }

        for (int step = 1; step <= overhang; step++) {
            int px = MassBooleanComposition.unpackX(solid) + ndx * step;
            int pz = MassBooleanComposition.unpackZ(solid) + ndz * step;
            if (!MassBooleanComposition.inPackRange2(px, pz)) {
                out.add(new Finding(Verdict.DENY_OUT_OF_PACK, solid, ndx, ndz, overhang,
                        "out_of_pack step=" + step));
                return;
            }
            long probe = MassBooleanComposition.pack2(px, pz);
            if (type == EdgeTypeLike.INNER) {
                allInnerCandidates.add(probe);
                if (foreign.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_FOREIGN_HOST, solid, ndx, ndz, overhang,
                            "inner_foreign"));
                    return;
                }
                if (sky.contains(probe)) {
                    // Inner overhang into OPEN_TO_SKY core is denied — legal belt must be
                    // explicitly non-sky (e.g. uncovered courtyard rim without OPEN_TO_SKY).
                    out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, solid, ndx, ndz, overhang,
                            "inner_into_open_to_sky"));
                    return;
                }
                if (yard.contains(probe) && !sky.contains(probe)) {
                    allowInner.add(probe);
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, solid, ndx, ndz, overhang,
                            "inner_yard_belt"));
                } else if (!cover.contains(probe) && !sky.contains(probe)) {
                    allowInner.add(probe);
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, solid, ndx, ndz, overhang,
                            "inner_probe"));
                }
            } else {
                if (foreign.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_FOREIGN_HOST, solid, ndx, ndz, overhang,
                            "outer_foreign"));
                    return;
                }
                if (sky.contains(probe) || yard.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, solid, ndx, ndz, overhang,
                            "outer_into_courtyard_or_sky"));
                    return;
                }
                allowOuter.add(probe);
                out.add(new Finding(Verdict.ALLOW_OUTER_PROBE, solid, ndx, ndz, overhang,
                        "outer_probe"));
            }
        }
    }

    private static boolean yardTooNarrowForOverhang(Set<Long> yard, Set<Long> cover, int overhang) {
        if (yard.isEmpty()) return false;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : yard) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        return w <= 2 * overhang || d <= 2 * overhang;
    }

    private static boolean overlaps(Set<Long> a, Set<Long> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        Set<Long> smaller = a.size() <= b.size() ? a : b;
        Set<Long> larger = a.size() <= b.size() ? b : a;
        for (long k : smaller) {
            if (larger.contains(k)) return true;
        }
        return false;
    }
}
