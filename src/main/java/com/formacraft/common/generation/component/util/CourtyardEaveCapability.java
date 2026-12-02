package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inner/outer eave capability gate (Phase 02.4.2.4-D.1 Task D0).
 * <p>
 * Distinguishes geometric courtyard, protected OPEN_TO_SKY core, and allowed eave belt.
 * Explicit OPEN_TO_SKY is never partially covered via remaining-open. Foreign collision
 * uses real 3D host solids when foreign masses are supplied.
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
            Set<Long> protectedSkyCore,
            Set<Long> allowedEaveBelt,
            boolean anyDenied,
            String detail
    ) {
        public Report {
            findings = findings == null ? List.of() : List.copyOf(findings);
            allowedOuterProbes = allowedOuterProbes == null ? Set.of() : Set.copyOf(allowedOuterProbes);
            allowedInnerProbes = allowedInnerProbes == null ? Set.of() : Set.copyOf(allowedInnerProbes);
            protectedSkyCore = protectedSkyCore == null ? Set.of() : Set.copyOf(protectedSkyCore);
            allowedEaveBelt = allowedEaveBelt == null ? Set.of() : Set.copyOf(allowedEaveBelt);
            detail = detail == null ? "" : detail;
        }

        /** Compat without sky/belt sets. */
        public Report(
                List<Finding> findings,
                Set<Long> allowedOuterProbes,
                Set<Long> allowedInnerProbes,
                boolean anyDenied,
                String detail
        ) {
            this(findings, allowedOuterProbes, allowedInnerProbes, Set.of(), Set.of(), anyDenied, detail);
        }

        public Report(List<Finding> findings, boolean anyDenied, String detail) {
            this(findings, Set.of(), Set.of(), Set.of(), Set.of(), anyDenied, detail);
        }

        public boolean hardConstructionDeny() {
            if (!anyDenied) return false;
            for (Finding f : findings) {
                Verdict v = f.verdict();
                if (v == Verdict.DENY_POLICY_CONFLICT
                        || v == Verdict.INCOMPLETE_EVIDENCE
                        || v == Verdict.DENY_AUTO_CAP
                        || v == Verdict.DENY_FOREIGN_HOST) {
                    return true;
                }
            }
            return false;
        }
    }

    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover
    ) {
        return evaluate(domain, boundary, foreignHostCover, 1);
    }

    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Set<Long> foreignHostCover,
            int overhangCells
    ) {
        return evaluate(domain, boundary, foreignByElevation(foreignHostCover),
                List.of(), Map.of(), overhangCells);
    }

    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Map<Integer, Set<Long>> foreignByElevation,
            int overhangCells
    ) {
        return evaluate(domain, boundary, foreignByElevation, List.of(), Map.of(), overhangCells);
    }

    /**
     * @param foreignHosts other host masses for true 3D solid collision (D0.4)
     */
    public static Report evaluate(
            CourtyardRoofDomain.Analysis domain,
            CourtyardRoofBoundary.Analysis boundary,
            Map<Integer, Set<Long>> foreignByElevation,
            List<Component> foreignHosts,
            Map<String, Slot> slotMap,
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
        List<Component> hosts = foreignHosts == null ? List.of() : foreignHosts;
        Map<String, Slot> slots = slotMap == null ? Map.of() : slotMap;

        LinkedHashSet<Long> skyCore = new LinkedHashSet<>();
        LinkedHashSet<Long> eaveBelt = new LinkedHashSet<>();
        for (CourtyardRoofDomain.CoverBand band : domain.bands()) {
            if (band == null) continue;
            skyCore.addAll(band.openToSkyCells());
            for (long k : band.courtyardCells()) {
                if (!band.openToSkyCells().contains(k)) eaveBelt.add(k);
            }
        }
        if (skyCore.isEmpty()) skyCore.addAll(domain.openToSkyCells());
        if (eaveBelt.isEmpty()) {
            for (long k : domain.enclosedCourtyardCells()) {
                if (!skyCore.contains(k)) eaveBelt.add(k);
            }
        }

        List<Finding> out = new ArrayList<>();
        LinkedHashSet<Long> allowOuter = new LinkedHashSet<>();
        LinkedHashSet<Long> allowInner = new LinkedHashSet<>();

        if (overhang == 0) {
            return new Report(out, allowOuter, allowInner, skyCore, eaveBelt, false,
                    "overhang=0;no_extra_eave");
        }

        // Per-band candidate bags — never mix elevations for auto-cap (D0.5).
        Map<Integer, LinkedHashSet<Long>> innerByElev = new HashMap<>();

        List<CourtyardRoofBoundary.DirectedEdge> directed = boundary.directedEdges();
        if (directed.isEmpty()) {
            Set<Long> cover = domain.unionCoverable();
            Set<Long> foreignFlat = flattenForeign(foreign);
            int elev = domain.bands().isEmpty() ? 0 : domain.bands().get(0).elevationY();
            LinkedHashSet<Long> bag = innerByElev.computeIfAbsent(elev, k -> new LinkedHashSet<>());
            for (var e : boundary.edges()) {
                evaluateEdge(e.pack2(), e.normalDx(), e.normalDz(), mapType(e.type()), overhang,
                        cover, skyCore, eaveBelt, foreignFlat, hosts, slots, elev,
                        out, allowOuter, allowInner, bag);
            }
        } else {
            for (var e : directed) {
                CourtyardRoofDomain.CoverBand band = bandFor(domain, e);
                Set<Long> cover = band != null ? band.coverableCells() : domain.unionCoverable();
                Set<Long> sky = band != null ? band.openToSkyCells() : skyCore;
                LinkedHashSet<Long> belt = new LinkedHashSet<>();
                if (band != null) {
                    for (long k : band.courtyardCells()) {
                        if (!sky.contains(k)) belt.add(k);
                    }
                } else {
                    belt.addAll(eaveBelt);
                }
                Set<Long> foreignAtElev = foreignCoverAt(foreign, e.elevationY());
                LinkedHashSet<Long> bag = innerByElev.computeIfAbsent(
                        e.elevationY(), k -> new LinkedHashSet<>());
                evaluateEdge(e.solidCell(), e.normalDx(), e.normalDz(),
                        mapSpace(e.adjacentSpace(), e.type()), overhang,
                        cover, sky, belt, foreignAtElev, hosts, slots, e.elevationY(),
                        out, allowOuter, allowInner, bag);
            }
        }

        // Auto-cap per elevation bag against that band's yard/sky only.
        boolean wouldCap = false;
        for (var be : innerByElev.entrySet()) {
            int elev = be.getKey();
            Set<Long> candidates = be.getValue();
            if (candidates.isEmpty()) continue;
            CourtyardRoofDomain.CoverBand band = bandAtElevation(domain, elev);
            Set<Long> yard = band != null ? band.courtyardCells() : domain.enclosedCourtyardCells();
            Set<Long> sky = band != null ? band.openToSkyCells() : domain.openToSkyCells();
            for (Set<Long> yardComp : CourtyardRoofDomain.connectedComponents(yard)) {
                LinkedHashSet<Long> remaining = new LinkedHashSet<>(yardComp);
                remaining.removeAll(candidates);
                if (!yardComp.isEmpty() && remaining.isEmpty()) {
                    wouldCap = true;
                    break;
                }
            }
            if (wouldCap) break;
            // Hard sky core must remain fully uncovered by candidates.
            if (!sky.isEmpty()) {
                for (long k : sky) {
                    if (candidates.contains(k)) {
                        wouldCap = true;
                        break;
                    }
                }
            }
            if (wouldCap) break;
        }
        if (wouldCap) {
            out.add(new Finding(Verdict.DENY_AUTO_CAP, -1L, 0, 0, overhang,
                    "remaining_open_or_sky_core_violated"));
            allowInner.clear();
        }

        boolean denied = false;
        for (Finding f : out) {
            if (f.verdict().name().startsWith("DENY")
                    || f.verdict() == Verdict.INCOMPLETE_EVIDENCE) {
                denied = true;
                break;
            }
        }
        return new Report(out, allowOuter, allowInner, skyCore, eaveBelt, denied,
                "findings=" + out.size()
                        + ";allowOuter=" + allowOuter.size()
                        + ";allowInner=" + allowInner.size()
                        + ";skyCore=" + skyCore.size()
                        + ";belt=" + eaveBelt.size()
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
            case CONVEX_EDGE, CONCAVE_EDGE -> EdgeTypeLike.OUTER;
        };
    }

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
            Set<Long> skyCore,
            Set<Long> eaveBelt,
            Set<Long> foreignXz,
            List<Component> foreignHosts,
            Map<String, Slot> slots,
            int elevationY,
            List<Finding> out,
            Set<Long> allowOuter,
            Set<Long> allowInner,
            Set<Long> bandInnerCandidates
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
            if (cover.contains(probe)) {
                break;
            }

            if (foreignSolidAt(foreignHosts, slots, px, elevationY, pz)
                    || foreignXz.contains(probe)) {
                out.add(new Finding(Verdict.DENY_FOREIGN_HOST, solid, ndx, ndz, overhang,
                        type == EdgeTypeLike.INNER ? "inner_foreign_3d" : "outer_foreign_3d"));
                return;
            }

            if (type == EdgeTypeLike.INNER) {
                bandInnerCandidates.add(probe);
                // D0.3: hard OPEN_TO_SKY core — never allow partial cover.
                if (skyCore.contains(probe)) {
                    out.add(new Finding(Verdict.DENY_OPEN_TO_SKY, solid, ndx, ndz, overhang,
                            "inner_into_protected_sky_core"));
                    return;
                }
                if (eaveBelt.contains(probe)) {
                    allowInner.add(probe);
                    out.add(new Finding(Verdict.ALLOW_INNER_PROBE, solid, ndx, ndz, overhang,
                            "inner_eave_belt"));
                }
            } else {
                if (skyCore.contains(probe) || eaveBelt.contains(probe)) {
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

    /** True when plan-space cell is solid/wall/floor of a foreign host at Y. */
    static boolean foreignSolidAt(
            List<Component> foreignHosts,
            Map<String, Slot> slots,
            int planX, int planY, int planZ
    ) {
        if (foreignHosts == null || foreignHosts.isEmpty()) return false;
        for (Component mass : foreignHosts) {
            if (mass == null) continue;
            Vec3i slot = RoofCoordinateContract.slotAnchor(mass, slots);
            SpatialDomainQuery.CellRole role = SpatialDomainQuery.classify(
                    mass, slot, planX, planY, planZ, Set.of());
            if (role == SpatialDomainQuery.CellRole.SOLID
                    || role == SpatialDomainQuery.CellRole.WALL_SHELL
                    || role == SpatialDomainQuery.CellRole.FLOOR) {
                return true;
            }
            // Fallback: raw domain occupancy (includes solid fill).
            MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(mass);
            if (domain == null) continue;
            Vec3i o = SpatialDomainQuery.originPlan(mass, slot);
            int lx = planX - o.x();
            int ly = planY - o.y();
            int lz = planZ - o.z();
            if (MassBooleanComposition.inPackRange3(lx, ly, lz) && domain.contains(lx, ly, lz)) {
                return true;
            }
        }
        return false;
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

    private static CourtyardRoofDomain.CoverBand bandAtElevation(
            CourtyardRoofDomain.Analysis domain, int elev
    ) {
        if (domain == null || domain.bands() == null) return null;
        for (CourtyardRoofDomain.CoverBand b : domain.bands()) {
            if (b != null && b.elevationY() == elev) return b;
        }
        return null;
    }

    private static Map<Integer, Set<Long>> foreignByElevation(Set<Long> flat) {
        if (flat == null || flat.isEmpty()) return Map.of();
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
