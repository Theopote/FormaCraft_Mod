package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inner/outer eave capability gate (Phase 02.4.2.4-C / C.1).
 * <p>
 * Outer eaves must not invade foreign host solids at the same elevation.
 * Inner eaves generate full overhang candidates then check remaining open domain
 * {@code O_remaining = O_original \ E_candidate}. Adjacency to cover alone is never
 * auto-cap. Incomplete analysis never returns ALLOW.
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
        DENY_POLICY_CONFLICT,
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
     * @param overhangCells design overhang distance in plan cells (≥0; 0 emits no extra probes)
     */
    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover,
            int overhangCells
    ) {
        return evaluate(domain, boundary, foreignByElevation(foreignHostCover), overhangCells);
    }

    /**
     * Elevation-aware foreign cover: same XZ at a different Y is not a collision.
     */
    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Map<Integer, Set<Long>> foreignByElevation,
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

        // Policy conflicts at any band refuse eave construction.
        for (CourtyardRoofDomain.CoverBand band : domain.bands()) {
            if (band != null && band.hasPolicyConflict()) {
                return new Report(List.of(new Finding(
                        Verdict.DENY_POLICY_CONFLICT, -1L, 0, 0, overhangCells,
                        "open_vs_covered_conflict=" + band.policyConflictCells().size())),
                        true, "policy_conflict");
            }
        }

        int overhang = Math.max(0, overhangCells);
        Map<Integer, Set<Long>> foreign = foreignByElevation == null
                ? Map.of() : foreignByElevation;
        List<Finding> out = new ArrayList<>();
        LinkedHashSet<Long> allowOuter = new LinkedHashSet<>();
        LinkedHashSet<Long> allowInner = new LinkedHashSet<>();
        LinkedHashSet<Long> allInnerCandidates = new LinkedHashSet<>();

        if (overhang == 0) {
            return new Report(out, allowOuter, allowInner, false,
                    "overhang=0;no_extra_eave");
        }

        List<CourtyardRoofBoundary.DirectedEdge> directed = boundary.directedEdges();
        if (directed.isEmpty()) {
            Set<Long> cover = domain.unionCoverable();
            Set<Long> sky = domain.openToSkyCells();
            Set<Long> yard = domain.enclosedCourtyardCells();
            Set<Long> foreignFlat = flattenForeign(foreign);
            for (var e : boundary.edges()) {
                evaluateEdge(e.pack2(), e.normalDx(), e.normalDz(),
                        mapType(e.type()), overhang,
                        cover, sky, yard, foreignFlat, out,
                        allowOuter, allowInner, allInnerCandidates);
            }
        } else {
            for (var e : directed) {
                CourtyardRoofDomain.CoverBand band = bandFor(domain, e);
                Set<Long> cover = band != null ? band.coverableCells() : domain.unionCoverable();
                Set<Long> sky = band != null ? band.openToSkyCells() : domain.openToSkyCells();
                Set<Long> yard = band != null ? band.courtyardCells() : domain.enclosedCourtyardCells();
                Set<Long> foreignAtElev = foreignCoverAt(foreign, e.elevationY());
                evaluateEdge(e.solidCell(), e.normalDx(), e.normalDz(),
                        mapSpace(e.adjacentSpace(), e.type()), overhang,
                        cover, sky, yard, foreignAtElev, out,
                        allowOuter, allowInner, allInnerCandidates);
            }
        }

        // C.1 Task 3: remaining open = original \ candidates — never adjacency-to-cover.
        if (!allInnerCandidates.isEmpty()) {
            boolean wouldCap = false;
            for (CourtyardRoofDomain.CoverBand band : domain.bands()) {
                if (band == null) continue;
                Set<Long> yard = band.courtyardCells();
                Set<Long> sky = band.openToSkyCells();
                if (yard.isEmpty() && sky.isEmpty()) continue;
                for (Set<Long> yardComp : CourtyardRoofDomain.connectedComponents(yard)) {
                    LinkedHashSet<Long> remaining = new LinkedHashSet<>(yardComp);
                    remaining.removeAll(allInnerCandidates);
                    if (remaining.isEmpty()) {
                        wouldCap = true;
                        break;
                    }
                }
                if (wouldCap) break;
                if (!sky.isEmpty()) {
                    LinkedHashSet<Long> remainingSky = new LinkedHashSet<>(sky);
                    remainingSky.removeAll(allInnerCandidates);
                    if (remainingSky.isEmpty()) {
                        wouldCap = true;
                    }
                }
            }
            // Fallback when bands lack per-region yard (mask path).
            if (!wouldCap && domain.bands().isEmpty()) {
                Set<Long> yard = domain.enclosedCourtyardCells();
                LinkedHashSet<Long> remaining = new LinkedHashSet<>(yard);
                remaining.removeAll(allInnerCandidates);
                if (!yard.isEmpty() && remaining.isEmpty()) wouldCap = true;
            }
            if (wouldCap) {
                out.add(new Finding(Verdict.DENY_AUTO_CAP, -1L, 0, 0, overhang,
                        "remaining_open_empty_after_overhang"));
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
                        + ";allowInner=" + allowInner.size()
                        + ";overhang=" + overhang);
    }

    private enum EdgeTypeLike { INNER, OUTER, PROTECTED, OTHER }

    private static EdgeTypeLike mapType(CourtyardRoofBoundary.EdgeType t) {
        if (t == null) return EdgeTypeLike.OTHER;
        return switch (t) {
            case INNER_EAVE -> EdgeTypeLike.INNER;
            case OUTER_EAVE -> EdgeTypeLike.OUTER;
            case PROTECTED_OPENING_EDGE -> EdgeTypeLike.PROTECTED;
            case SHARED_ROOF_EDGE -> EdgeTypeLike.OTHER;
            case CONVEX_EDGE, CONCAVE_EDGE -> EdgeTypeLike.OUTER; // legacy only
        };
    }

    /** Prefer adjacentSpace so corners never rewrite INNER → OUTER. */
    private static EdgeTypeLike mapSpace(
            CourtyardRoofBoundary.AdjacentSpace space,
            CourtyardRoofBoundary.EdgeType type
    ) {
        if (space != null) {
            return switch (space) {
                case COURTYARD -> EdgeTypeLike.INNER;
                case OPEN_TO_SKY -> EdgeTypeLike.INNER;
                case COVERED_VOID -> EdgeTypeLike.PROTECTED;
                case SHARED_ROOF -> EdgeTypeLike.OTHER;
                case EXTERIOR_RECESS, EXTERIOR, UNKNOWN -> EdgeTypeLike.OUTER;
            };
        }
        return mapType(type);
    }

    private static void evaluateEdge(
            long solid,
            int ndx,
            int ndz,
            EdgeTypeLike type,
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

            // Continuous probe: stop at solid/cover — never skip obstacles.
            if (cover.contains(probe)) {
                break;
            }

            if (type == EdgeTypeLike.INNER) {
                allInnerCandidates.add(probe);
                if (foreign.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_FOREIGN_HOST, solid, ndx, ndz, overhang,
                            "inner_foreign"));
                    return;
                }
                // Rim probes may enter yard/open cells; remaining-open gate decides auto-cap.
                if (yard.contains(probe) || sky.contains(probe)
                        || (!cover.contains(probe) && !foreign.contains(probe))) {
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

    private static CourtyardRoofDomain.CoverBand bandFor(
            CourtyardRoofDomain.Analysis domain, CourtyardRoofBoundary.DirectedEdge e
    ) {
        if (domain == null || e == null || domain.bands() == null) return null;
        for (CourtyardRoofDomain.CoverBand b : domain.bands()) {
            if (b == null) continue;
            if (!e.regionId().isEmpty() && e.regionId().equals(b.regionId())) return b;
            if (b.elevationY() == e.elevationY() && b.coverableCells().contains(e.solidCell())) {
                return b;
            }
        }
        for (CourtyardRoofDomain.CoverBand b : domain.bands()) {
            if (b != null && b.coverableCells().contains(e.solidCell())) return b;
        }
        return domain.bands().isEmpty() ? null : domain.bands().get(0);
    }

    private static Map<Integer, Set<Long>> foreignByElevation(Set<Long> flat) {
        if (flat == null || flat.isEmpty()) return Map.of();
        // Sentinel MIN_VALUE = apply at every elevation (legacy flat XZ API).
        Map<Integer, Set<Long>> out = new HashMap<>();
        out.put(Integer.MIN_VALUE, Set.copyOf(flat));
        return out;
    }

    static Set<Long> foreignCoverAt(Map<Integer, Set<Long>> foreign, int elevationY) {
        if (foreign == null || foreign.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        Set<Long> exact = foreign.get(elevationY);
        if (exact != null) out.addAll(exact);
        Set<Long> any = foreign.get(Integer.MIN_VALUE);
        if (any != null) out.addAll(any);
        return out;
    }

    private static Set<Long> flattenForeign(Map<Integer, Set<Long>> foreign) {
        if (foreign == null || foreign.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (Set<Long> s : foreign.values()) {
            if (s != null) out.addAll(s);
        }
        return out;
    }

    /** Build elevation-keyed foreign cover from other hosts' CoverBands (C.1 / CG08). */
    public static Map<Integer, Set<Long>> foreignFromDomains(
            List<CourtyardRoofDomain.Analysis> others
    ) {
        Map<Integer, Set<Long>> out = new HashMap<>();
        if (others == null) return out;
        for (CourtyardRoofDomain.Analysis a : others) {
            if (a == null || a.bands() == null) continue;
            for (CourtyardRoofDomain.CoverBand b : a.bands()) {
                if (b == null || b.coverableCells().isEmpty()) continue;
                out.computeIfAbsent(b.elevationY(), k -> new LinkedHashSet<>())
                        .addAll(b.coverableCells());
            }
        }
        return out;
    }
}
