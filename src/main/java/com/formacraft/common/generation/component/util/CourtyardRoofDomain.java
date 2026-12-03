package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Courtyard / inner-void roof domain analysis (Phase 02.4.2.4-C).
 * <p>
 * Coverable domain comes from {@link RoofExposedSurface} exposed tops — never the XZ
 * projection union of all mass storeys. Coordinates are plan-space via
 * {@link SpatialDomainQuery#originPlan} / {@link RoofCoordinateContract}.
 * Classification: GEOMETRY. Does not authorize courtyard roof writes.
 */
public final class CourtyardRoofDomain {
    private CourtyardRoofDomain() {}

    public static final int MAX_COVER_CELLS = 80_000;
    public static final int MAX_SCAN_CELLS = 250_000;
    public static final int MAX_AABB_FLOOD = 80_000;

    public enum VoidKind {
        COURTYARD,
        ATRIUM,
        SKYLIGHT,
        STAIRWELL,
        CSG_VOID,
        EXTERIOR_RECESS,
        UNKNOWN
    }

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        EMPTY_MASK,
        MISSING_DOMAIN,
        INCOMPLETE
    }

    public record VoidRegion(
            VoidKind kind,
            Set<Long> cells,
            boolean enclosed,
            boolean openToExterior,
            String skyPolicy,
            String spaceId
    ) {
        public VoidRegion {
            kind = kind == null ? VoidKind.UNKNOWN : kind;
            cells = cells == null ? Set.of() : Set.copyOf(cells);
            skyPolicy = skyPolicy == null ? "" : skyPolicy;
            spaceId = spaceId == null ? "" : spaceId;
        }
    }

    /**
     * Per-elevation geometry authority. Courtyard / recess / sky / covered sets belong to
     * this band only — never merge across elevations then delete.
     */
    public record CoverBand(
            int elevationY,
            Set<Long> coverableCells,
            Set<Long> outerBoundary,
            int componentCount,
            String regionId,
            Set<Long> courtyardCells,
            Set<Long> recessCells,
            Set<Long> openToSkyCells,
            Set<Long> coveredCells,
            Set<Long> policyConflictCells
    ) {
        public CoverBand {
            coverableCells = coverableCells == null ? Set.of() : Set.copyOf(coverableCells);
            outerBoundary = outerBoundary == null ? Set.of() : Set.copyOf(outerBoundary);
            regionId = regionId == null ? "" : regionId;
            courtyardCells = courtyardCells == null ? Set.of() : Set.copyOf(courtyardCells);
            recessCells = recessCells == null ? Set.of() : Set.copyOf(recessCells);
            openToSkyCells = openToSkyCells == null ? Set.of() : Set.copyOf(openToSkyCells);
            coveredCells = coveredCells == null ? Set.of() : Set.copyOf(coveredCells);
            policyConflictCells = policyConflictCells == null
                    ? Set.of() : Set.copyOf(policyConflictCells);
        }

        /** Compat without region void sets. */
        public CoverBand(
                int elevationY, Set<Long> coverableCells, Set<Long> outerBoundary,
                int componentCount, String regionId
        ) {
            this(elevationY, coverableCells, outerBoundary, componentCount, regionId,
                    Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        }

        /** Compat without region id. */
        public CoverBand(
                int elevationY, Set<Long> coverableCells, Set<Long> outerBoundary, int componentCount
        ) {
            this(elevationY, coverableCells, outerBoundary, componentCount, "");
        }

        public boolean hasPolicyConflict() {
            return !policyConflictCells.isEmpty();
        }
    }

    public record Analysis(
            String hostId,
            Completeness completeness,
            Set<Long> unionCoverable,
            Set<Long> exteriorBoundary,
            List<VoidRegion> voids,
            List<CoverBand> bands,
            Set<Long> openToSkyCells,
            Set<Long> enclosedCourtyardCells,
            Set<Long> exteriorRecessCells,
            Vec3i planOrigin,
            String detail
    ) {
        public Analysis {
            hostId = hostId == null ? "" : hostId;
            completeness = completeness == null ? Completeness.INCOMPLETE : completeness;
            unionCoverable = unionCoverable == null ? Set.of() : Set.copyOf(unionCoverable);
            exteriorBoundary = exteriorBoundary == null ? Set.of() : Set.copyOf(exteriorBoundary);
            voids = voids == null ? List.of() : List.copyOf(voids);
            bands = bands == null ? List.of() : List.copyOf(bands);
            openToSkyCells = openToSkyCells == null ? Set.of() : Set.copyOf(openToSkyCells);
            enclosedCourtyardCells = enclosedCourtyardCells == null
                    ? Set.of() : Set.copyOf(enclosedCourtyardCells);
            exteriorRecessCells = exteriorRecessCells == null
                    ? Set.of() : Set.copyOf(exteriorRecessCells);
            planOrigin = planOrigin == null ? new Vec3i(0, 0, 0) : planOrigin;
            detail = detail == null ? "" : detail;
        }

        /** Compat without planOrigin. */
        public Analysis(
                String hostId,
                Completeness completeness,
                Set<Long> unionCoverable,
                Set<Long> exteriorBoundary,
                List<VoidRegion> voids,
                List<CoverBand> bands,
                Set<Long> openToSkyCells,
                Set<Long> enclosedCourtyardCells,
                Set<Long> exteriorRecessCells,
                String detail
        ) {
            this(hostId, completeness, unionCoverable, exteriorBoundary, voids, bands,
                    openToSkyCells, enclosedCourtyardCells, exteriorRecessCells,
                    new Vec3i(0, 0, 0), detail);
        }

        public boolean ok() {
            return completeness == Completeness.COMPLETE;
        }
    }

    public static Analysis analyze(Component mass, ProtectedVoidIndex.Snapshot voids) {
        return analyze(mass, voids, Map.of());
    }

    public static Analysis analyze(
            Component mass,
            ProtectedVoidIndex.Snapshot voids,
            Map<String, Slot> slotMap
    ) {
        if (mass == null) {
            return empty("", Completeness.MISSING_DOMAIN, "null_mass");
        }
        String hostId = idOf(mass);
        Vec3i origin = SpatialDomainQuery.originPlan(mass,
                RoofCoordinateContract.slotAnchor(mass, slotMap));
        MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(mass);
        if (domain == null) {
            return empty(hostId, Completeness.MISSING_DOMAIN, "missing_domain", origin);
        }
        if (domain.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "empty_domain", origin);
        }
        return analyzeDomain(hostId, mass, domain, voids, origin);
    }

    /**
     * Analyze from an explicit coverable XZ mask (plan-space pack2).
     * Empty mask must not expand to AABB.
     */
    public static Analysis analyzeMask(
            String hostId,
            Set<Long> coverablePack2,
            ProtectedVoidIndex.Snapshot voids
    ) {
        return analyzeMask(hostId, coverablePack2, voids, new Vec3i(0, 0, 0), "");
    }

    public static Analysis analyzeMask(
            String hostId,
            Set<Long> coverablePack2,
            ProtectedVoidIndex.Snapshot voids,
            Vec3i planOrigin,
            String regionId
    ) {
        Set<Long> cover = coverablePack2 == null ? Set.of() : Set.copyOf(coverablePack2);
        if (cover.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "empty_mask_no_aabb_fallback", planOrigin);
        }
        if (cover.size() > MAX_COVER_CELLS) {
            return empty(hostId, Completeness.BUDGET_EXCEEDED, "cover_budget", planOrigin);
        }
        CoverBand band = new CoverBand(0, cover, boundaryOf(cover),
                connectedComponents(cover).size(), regionId);
        return analyzeCover(hostId, cover, voids, List.of(band), Set.of(),
                planOrigin == null ? new Vec3i(0, 0, 0) : planOrigin, hostId);
    }

    private static Analysis analyzeDomain(
            String hostId,
            Component mass,
            MassBooleanComposition.CsgResult domain,
            ProtectedVoidIndex.Snapshot voids,
            Vec3i planOrigin
    ) {
        // C0: exposed tops only — never all-storey XZ union.
        RoofExposedSurface.Extraction exposed = RoofExposedSurface.extract(hostId, domain,
                voids == null ? ProtectedVoidIndex.Snapshot.empty() : voids);
        if (!exposed.ok() && exposed.regions().isEmpty()) {
            Completeness c = exposed.domainStatus() == BuildingGeometryContext.DomainStatus.VALID_EMPTY
                    ? Completeness.EMPTY_MASK : Completeness.INCOMPLETE;
            return empty(hostId, c, "exposed_empty:" + exposed.errorCode(), planOrigin);
        }

        LinkedHashSet<Long> unionPlan = new LinkedHashSet<>();
        List<CoverBand> geometricBands = new ArrayList<>();
        int scanWork = 0;
        for (RoofExposedSurface.Region region : exposed.regions()) {
            if (region == null || region.cells().isEmpty()) continue;
            scanWork += region.cells().size();
            if (scanWork > MAX_SCAN_CELLS) {
                return empty(hostId, Completeness.BUDGET_EXCEEDED, "scan_budget", planOrigin);
            }
            Set<Long> planCells = toPlanPack2(region.cells(), planOrigin);
            if (unionPlan.size() + planCells.size() > MAX_COVER_CELLS
                    && !unionPlan.containsAll(planCells)) {
                LinkedHashSet<Long> probe = new LinkedHashSet<>(unionPlan);
                probe.addAll(planCells);
                if (probe.size() > MAX_COVER_CELLS) {
                    return empty(hostId, Completeness.BUDGET_EXCEEDED, "cover_budget", planOrigin);
                }
            }
            unionPlan.addAll(planCells);
            int elevPlan = planOrigin.y() + region.elevationY();
            // C.1: voids/recess stay on this elevation — never merge then removeAll.
            FloodResult bandHoles = enclosedInteriorHolesBudgeted(planCells);
            if (bandHoles.budgetExceeded()) {
                return empty(hostId, Completeness.BUDGET_EXCEEDED, "hole_scan_budget", planOrigin);
            }
            FloodResult bandRecess = exteriorRecessCellsBudgeted(planCells);
            if (bandRecess.budgetExceeded()) {
                return empty(hostId, Completeness.BUDGET_EXCEEDED, "recess_scan_budget", planOrigin);
            }
            LinkedHashSet<Long> yard = new LinkedHashSet<>(bandHoles.cells());
            yard.removeAll(bandRecess.cells());
            if (!region.innerHoles().isEmpty()) {
                yard.addAll(toPlanPack2(region.innerHoles(), planOrigin));
                yard.removeAll(bandRecess.cells());
            }
            geometricBands.add(new CoverBand(
                    elevPlan,
                    planCells,
                    boundaryOf(planCells),
                    1,
                    region.regionId(),
                    yard,
                    bandRecess.cells(),
                    Set.of(),
                    Set.of(),
                    Set.of()));
        }
        if (unionPlan.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "no_exposed_regions", planOrigin);
        }

        LinkedHashSet<Long> csgVoidXz = new LinkedHashSet<>();
        for (var v : domain.carveVoids()) {
            if (v == null) continue;
            Vec3i plan = RoofCoordinateContract.planOfHostLocal(v.x(), v.y(), v.z(), planOrigin);
            if (!MassBooleanComposition.inPackRange2(plan.x(), plan.z())) continue;
            csgVoidXz.add(MassBooleanComposition.pack2(plan.x(), plan.z()));
        }
        return finalizeBands(hostId, unionPlan, voids, geometricBands, csgVoidXz, planOrigin, hostId);
    }

    private static Analysis analyzeCover(
            String hostId,
            Set<Long> cover,
            ProtectedVoidIndex.Snapshot voids,
            List<CoverBand> bands,
            Set<Long> csgVoidXz,
            Vec3i planOrigin,
            String hostFilter
    ) {
        FloodResult enclosedFlood = enclosedInteriorHolesBudgeted(cover);
        if (enclosedFlood.budgetExceeded()) {
            return empty(hostId, Completeness.BUDGET_EXCEEDED, "hole_scan_budget", planOrigin);
        }
        FloodResult recessFlood = exteriorRecessCellsBudgeted(cover);
        if (recessFlood.budgetExceeded()) {
            return empty(hostId, Completeness.BUDGET_EXCEEDED, "recess_scan_budget", planOrigin);
        }
        LinkedHashSet<Long> yard = new LinkedHashSet<>(enclosedFlood.cells());
        yard.removeAll(recessFlood.cells());
        CoverBand seed = bands != null && !bands.isEmpty()
                ? bands.get(0)
                : new CoverBand(0, cover, boundaryOf(cover), connectedComponents(cover).size(), "");
        CoverBand geometric = new CoverBand(
                seed.elevationY(),
                cover,
                boundaryOf(cover),
                connectedComponents(cover).size(),
                seed.regionId(),
                yard,
                recessFlood.cells(),
                Set.of(),
                Set.of(),
                Set.of());
        return finalizeBands(hostId, cover, voids, List.of(geometric), csgVoidXz, planOrigin, hostFilter);
    }

    /**
     * Apply void policy per CoverBand. Global XZ unions are statistics only.
     * OPEN_TO_SKY is never cancelled by COVERED via traversal order; explicit
     * OPEN+COVERED on the same cell at this elevation is a policy conflict.
     */
    private static Analysis finalizeBands(
            String hostId,
            Set<Long> unionCover,
            ProtectedVoidIndex.Snapshot voids,
            List<CoverBand> geometricBands,
            Set<Long> csgVoidXz,
            Vec3i planOrigin,
            String hostFilter
    ) {
        Map<String, ProtectedVoidIndex.Space> spaces = filterHostSpaces(voids, hostFilter);
        List<CoverBand> outBands = new ArrayList<>();
        List<VoidRegion> allVoids = new ArrayList<>();
        LinkedHashSet<Long> unionYard = new LinkedHashSet<>();
        LinkedHashSet<Long> unionRecess = new LinkedHashSet<>();
        LinkedHashSet<Long> unionSky = new LinkedHashSet<>();
        LinkedHashSet<Long> unionConflict = new LinkedHashSet<>();

        // Stepped / ziggurat setbacks look like inner holes on lower terraces but are
        // occupied by higher cover — not OPEN_TO_SKY courtyards (aligns with isTrueSkyHole).
        List<CoverBand> bandsForPolicy = scrubSetbackHoles(geometricBands);

        for (CoverBand band : bandsForPolicy) {
            if (band == null || band.coverableCells().isEmpty()) continue;
            BandPolicy pol = applyBandPolicy(band, spaces);
            outBands.add(pol.band());
            allVoids.addAll(pol.voids());
            unionYard.addAll(pol.band().courtyardCells());
            unionRecess.addAll(pol.band().recessCells());
            unionSky.addAll(pol.band().openToSkyCells());
            unionConflict.addAll(pol.band().policyConflictCells());
        }

        if (!csgVoidXz.isEmpty()) {
            LinkedHashSet<Long> remaining = new LinkedHashSet<>(csgVoidXz);
            remaining.removeAll(unionYard);
            remaining.removeAll(unionRecess);
            for (Set<Long> c : connectedComponents(remaining)) {
                if (c.isEmpty()) continue;
                allVoids.add(new VoidRegion(VoidKind.CSG_VOID, c, false, false, "", ""));
            }
        }

        Set<Long> cover = unionCover == null ? Set.of() : unionCover;
        Set<Long> exteriorBoundary = boundaryOf(cover);
        if (outBands.isEmpty()) {
            outBands.add(new CoverBand(0, cover, exteriorBoundary,
                    connectedComponents(cover).size(), "",
                    unionYard, unionRecess, unionSky, Set.of(), unionConflict));
        }

        return new Analysis(
                hostId,
                Completeness.COMPLETE,
                cover,
                exteriorBoundary,
                allVoids,
                outBands,
                unionSky,
                unionYard,
                unionRecess,
                planOrigin,
                "ok;cover=" + cover.size()
                        + ";courtyard=" + unionYard.size()
                        + ";recess=" + unionRecess.size()
                        + ";openToSky=" + unionSky.size()
                        + ";bands=" + outBands.size()
                        + ";voids=" + allVoids.size()
                        + ";policyConflict=" + unionConflict.size());
    }

    private record BandPolicy(CoverBand band, List<VoidRegion> voids) {}

    /**
     * Remove courtyard hole cells that are coverable on a strictly higher band.
     * GEOMETRY: terrace setbacks ≠ sky openings; keeps true through-courtyards intact.
     */
    public static List<CoverBand> scrubSetbackHoles(List<CoverBand> bands) {
        if (bands == null || bands.isEmpty()) return bands == null ? List.of() : bands;
        ArrayList<CoverBand> out = new ArrayList<>(bands.size());
        for (CoverBand band : bands) {
            if (band == null) continue;
            Set<Long> yard = band.courtyardCells();
            if (yard.isEmpty()) {
                out.add(band);
                continue;
            }
            LinkedHashSet<Long> scrubbed = new LinkedHashSet<>(yard);
            for (CoverBand higher : bands) {
                if (higher == null || higher.elevationY() <= band.elevationY()) continue;
                scrubbed.removeAll(higher.coverableCells());
            }
            if (scrubbed.size() == yard.size()) {
                out.add(band);
            } else {
                out.add(new CoverBand(
                        band.elevationY(),
                        band.coverableCells(),
                        band.outerBoundary(),
                        band.componentCount(),
                        band.regionId(),
                        scrubbed,
                        band.recessCells(),
                        band.openToSkyCells(),
                        band.coveredCells(),
                        band.policyConflictCells()));
            }
        }
        return List.copyOf(out);
    }

    private static BandPolicy applyBandPolicy(
            CoverBand geometric, Map<String, ProtectedVoidIndex.Space> spaces
    ) {
        Set<Long> cover = geometric.coverableCells();
        LinkedHashSet<Long> yard = new LinkedHashSet<>(geometric.courtyardCells());
        LinkedHashSet<Long> recess = new LinkedHashSet<>(geometric.recessCells());
        LinkedHashSet<Long> openToSky = new LinkedHashSet<>();
        LinkedHashSet<Long> covered = new LinkedHashSet<>();
        LinkedHashSet<Long> conflict = new LinkedHashSet<>();
        LinkedHashSet<Long> claimedOpen = new LinkedHashSet<>();
        LinkedHashSet<Long> claimedCovered = new LinkedHashSet<>();
        List<VoidRegion> regions = new ArrayList<>();
        int elev = geometric.elevationY();

        for (var e : spaces.entrySet()) {
            ProtectedVoidIndex.Space sp = e.getValue();
            if (sp == null || sp.planCells().isEmpty()) continue;
            VoidKind kind = mapKind(sp);
            String sky = normalizeSkyPolicy(sp.skyPolicy(), kind);
            LinkedHashSet<Long> xz = new LinkedHashSet<>();
            for (long key : sp.planCells()) {
                int y = MassBooleanComposition.unpack3Y(key);
                if ((isOpenToSkyPolicy(sky) && elev >= y)
                        || (!isOpenToSkyPolicy(sky) && (elev == y || elev == y + 1)))
                    xz.add(MassBooleanComposition.pack2(MassBooleanComposition.unpack3X(key),MassBooleanComposition.unpack3Z(key)));
            }
            if (xz.isEmpty()) continue;
            LinkedHashSet<Long> relevant = new LinkedHashSet<>();
            for (long k : xz) {
                if (cover.contains(k) || yard.contains(k) || recess.contains(k)
                        || adjacentTo(cover, MassBooleanComposition.unpackX(k),
                        MassBooleanComposition.unpackZ(k))) {
                    relevant.add(k);
                }
            }
            if (relevant.isEmpty()) continue;

            boolean enclosedVoid = overlaps(yard, relevant);
            boolean openExt = overlaps(recess, relevant);
            regions.add(new VoidRegion(kind, relevant, enclosedVoid && !openExt, openExt, sky, sp.id()));

            if (isOpenToSkyPolicy(sky)) {
                claimedOpen.addAll(relevant);
            }
            if (isCoveredPolicy(sky)) {
                claimedCovered.addAll(relevant);
            }
        }

        // Deterministic conflict: OPEN ∩ COVERED at this elevation → keep OPEN, flag conflict.
        for (long k : claimedOpen) {
            if (claimedCovered.contains(k)) {
                conflict.add(k);
            }
            openToSky.add(k);
        }
        for (long k : claimedCovered) {
            if (claimedOpen.contains(k)) continue; // OPEN wins; do not silently cancel
            covered.add(k);
            yard.remove(k);
        }

        LinkedHashSet<Long> claimedByPolicy = new LinkedHashSet<>();
        claimedByPolicy.addAll(claimedOpen);
        claimedByPolicy.addAll(claimedCovered);

        // D0: geometric holes → rim (allowed eave belt adjacency) + core OPEN_TO_SKY.
        // Explicit ProtectedVoid OPEN_TO_SKY remains hard core (already in openToSky).
        // Do not auto-shrink explicit OPEN; only unclaimed geometric remainder is split.
        for (Set<Long> holeComp : connectedComponents(yard)) {
            LinkedHashSet<Long> remaining = new LinkedHashSet<>(holeComp);
            remaining.removeAll(claimedByPolicy);
            if (remaining.isEmpty()) continue;
            LinkedHashSet<Long> rim = new LinkedHashSet<>();
            LinkedHashSet<Long> core = new LinkedHashSet<>();
            for (long k : remaining) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                if (adjacentTo(cover, x, z)) rim.add(k);
                else core.add(k);
            }
            if (core.isEmpty() && !rim.isEmpty()) {
                // Tiny hole = all rim: keep hard OPEN so narrow yards cannot auto-cap.
                regions.add(new VoidRegion(
                        VoidKind.COURTYARD, remaining, true, false, "OPEN_TO_SKY", ""));
                openToSky.addAll(remaining);
            } else {
                if (!core.isEmpty()) {
                    regions.add(new VoidRegion(
                            VoidKind.COURTYARD, core, true, false, "OPEN_TO_SKY", ""));
                    openToSky.addAll(core);
                }
                if (!rim.isEmpty()) {
                    regions.add(new VoidRegion(
                            VoidKind.COURTYARD, rim, true, false, "", "geom_eave_belt"));
                    // Rim stays in courtyardForBoundary but not openToSky → eave belt.
                }
            }
        }
        LinkedHashSet<Long> recessOut = new LinkedHashSet<>();
        for (Set<Long> recComp : connectedComponents(recess)) {
            LinkedHashSet<Long> remaining = new LinkedHashSet<>(recComp);
            remaining.removeAll(claimedByPolicy);
            if (remaining.isEmpty()) continue;
            recessOut.addAll(remaining);
            regions.add(new VoidRegion(
                    VoidKind.EXTERIOR_RECESS, remaining, false, true, "", ""));
        }

        LinkedHashSet<Long> courtyardForBoundary = new LinkedHashSet<>(yard);
        courtyardForBoundary.removeAll(covered);

        CoverBand enriched = new CoverBand(
                geometric.elevationY(),
                cover,
                geometric.outerBoundary().isEmpty() ? boundaryOf(cover) : geometric.outerBoundary(),
                geometric.componentCount(),
                geometric.regionId(),
                courtyardForBoundary,
                recessOut,
                openToSky,
                covered,
                conflict);
        return new BandPolicy(enriched, regions);
    }

    /**
     * True when space pack3 Y-range relates to this roof band elevation.
     * A roof band covers voids whose volume reaches this level or sits immediately below.
     * Unrelated elevations must not pollute the current band.
     */
    static boolean spaceIntersectsElevation(Set<Long> planCells, int elevationY) {
        if (planCells == null || planCells.isEmpty()) return false;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        boolean any = false;
        for (long k : planCells) {
            int y = MassBooleanComposition.unpack3Y(k);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            any = true;
        }
        if (!any) return false;
        return elevationY >= minY && elevationY <= maxY + 1;
    }

    private record FloodResult(Set<Long> cells, boolean budgetExceeded) {
        static FloodResult ok(Set<Long> cells) {
            return new FloodResult(cells == null ? Set.of() : Set.copyOf(cells), false);
        }

        static FloodResult budget() {
            return new FloodResult(Set.of(), true);
        }
    }

    /** Missing cells inside AABB that are exterior-reachable — U/L recesses, not courtyards. */
    public static Set<Long> exteriorRecessCells(Set<Long> cover) {
        return exteriorRecessCellsBudgeted(cover).cells();
    }

    static FloodResult exteriorRecessCellsBudgeted(Set<Long> cover) {
        if (cover == null || cover.isEmpty()) return FloodResult.ok(Set.of());
        int[] b = aabb(cover);
        if (b == null) return FloodResult.ok(Set.of());
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        long area = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
        if (area > MAX_AABB_FLOOD) return FloodResult.budget();

        Set<Long> outside = new HashSet<>();
        ArrayList<Long> queue = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            seed(minX, maxX, minZ, maxZ, x, minZ, cover, outside, queue);
            seed(minX, maxX, minZ, maxZ, x, maxZ, cover, outside, queue);
        }
        for (int z = minZ; z <= maxZ; z++) {
            seed(minX, maxX, minZ, maxZ, minX, z, cover, outside, queue);
            seed(minX, maxX, minZ, maxZ, maxX, z, cover, outside, queue);
        }
        while (!queue.isEmpty()) {
            long k = queue.remove(queue.size() - 1);
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                long nk = MassBooleanComposition.pack2(nx, nz);
                if (cover.contains(nk) || !outside.add(nk)) continue;
                queue.add(nk);
            }
        }
        LinkedHashSet<Long> recess = new LinkedHashSet<>();
        for (long k : outside) {
            if (cover.contains(k)) continue;
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
            if (adjacentTo(cover, x, z)) recess.add(k);
        }
        for (long k : outside) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x > minX && x < maxX && z > minZ && z < maxZ) {
                recess.add(k);
            }
        }
        return FloodResult.ok(recess);
    }

    static FloodResult enclosedInteriorHolesBudgeted(Set<Long> cover) {
        if (cover == null || cover.isEmpty()) return FloodResult.ok(Set.of());
        int[] b = aabb(cover);
        if (b == null) return FloodResult.ok(Set.of());
        long area = (long) (b[1] - b[0] + 1) * (b[3] - b[2] + 1);
        if (area > 1_000_000L) return FloodResult.budget();
        if (area > MAX_AABB_FLOOD && area > cover.size() * 4L) {
            // Large sparse AABB — still allow RoofExposedSurface helper but flag if huge.
            if (area > MAX_SCAN_CELLS) return FloodResult.budget();
        }
        return FloodResult.ok(RoofExposedSurface.enclosedInteriorHoles(cover));
    }

    public static Set<Long> boundaryOf(Set<Long> cells) {
        LinkedHashSet<Long> edge = new LinkedHashSet<>();
        if (cells == null) return edge;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                if (!MassBooleanComposition.inPackRange2(nx, nz)
                        || !cells.contains(MassBooleanComposition.pack2(nx, nz))) {
                    edge.add(k);
                    break;
                }
            }
        }
        return edge;
    }

    public static List<Set<Long>> connectedComponents(Set<Long> cells) {
        List<Set<Long>> out = new ArrayList<>();
        if (cells == null || cells.isEmpty()) return out;
        HashSet<Long> remaining = new HashSet<>(cells);
        while (!remaining.isEmpty()) {
            long seed = remaining.iterator().next();
            LinkedHashSet<Long> comp = new LinkedHashSet<>();
            ArrayList<Long> q = new ArrayList<>();
            remaining.remove(seed);
            q.add(seed);
            comp.add(seed);
            while (!q.isEmpty()) {
                long k = q.remove(q.size() - 1);
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int[] d : DIRS) {
                    int nx = x + d[0], nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long nk = MassBooleanComposition.pack2(nx, nz);
                    if (!remaining.remove(nk)) continue;
                    comp.add(nk);
                    q.add(nk);
                }
            }
            out.add(comp);
        }
        return out;
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    static Set<Long> toPlanPack2(Set<Long> localPack2, Vec3i planOrigin) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        Vec3i o = planOrigin == null ? new Vec3i(0, 0, 0) : planOrigin;
        for (long k : localPack2) {
            int x = MassBooleanComposition.unpackX(k) + o.x();
            int z = MassBooleanComposition.unpackZ(k) + o.z();
            if (MassBooleanComposition.inPackRange2(x, z)) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static boolean adjacentTo(Set<Long> cells, int x, int z) {
        for (int[] d : DIRS) {
            int nx = x + d[0], nz = z + d[1];
            if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
            if (cells.contains(MassBooleanComposition.pack2(nx, nz))) return true;
        }
        return false;
    }

    private static void seed(
            int minX, int maxX, int minZ, int maxZ, int x, int z,
            Set<Long> cover, Set<Long> outside, ArrayList<Long> queue
    ) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return;
        if (!MassBooleanComposition.inPackRange2(x, z)) return;
        long k = MassBooleanComposition.pack2(x, z);
        if (cover.contains(k) || !outside.add(k)) return;
        queue.add(k);
    }

    private static int[] aabb(Set<Long> cells) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        if (minX == Integer.MAX_VALUE) return null;
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static Map<String, ProtectedVoidIndex.Space> filterHostSpaces(
            ProtectedVoidIndex.Snapshot snap, String hostId
    ) {
        LinkedHashMap<String, ProtectedVoidIndex.Space> out = new LinkedHashMap<>();
        if (snap == null || snap.spaces() == null) return out;
        String host = hostId == null ? "" : hostId.trim();
        for (var e : snap.spaces().entrySet()) {
            ProtectedVoidIndex.Space s = e.getValue();
            if (s == null || s.id() == null || s.id().isBlank()) continue;
            if (!host.isEmpty() && s.hostId() != null && !s.hostId().isBlank()
                    && !s.hostId().equalsIgnoreCase(host)) {
                continue; // C1: do not overlay unrelated host voids
            }
            out.put(s.id(), s);
        }
        return out;
    }

    private static LinkedHashSet<Long> projectPack3ToPack2(Set<Long> planCells) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (long k : planCells) {
            int x = MassBooleanComposition.unpack3X(k);
            int z = MassBooleanComposition.unpack3Z(k);
            if (MassBooleanComposition.inPackRange2(x, z)) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static VoidKind mapKind(ProtectedVoidIndex.Space sp) {
        if (sp == null || sp.kind() == null) return VoidKind.UNKNOWN;
        return switch (sp.kind()) {
            case COURTYARD -> VoidKind.COURTYARD;
            case ATRIUM -> VoidKind.ATRIUM;
            case STAIRWELL -> VoidKind.STAIRWELL;
            case PASSAGE, PILOTIS, DOUBLE_HEIGHT, GENERIC_PROTECTED_VOID -> VoidKind.UNKNOWN;
        };
    }

    private static String normalizeSkyPolicy(String raw, VoidKind kind) {
        String sky = raw == null ? "" : raw.trim();
        if (!sky.isEmpty()) return sky.toUpperCase(Locale.ROOT);
        if (kind == VoidKind.COURTYARD) return "OPEN_TO_SKY";
        return "";
    }

    private static boolean isOpenToSkyPolicy(String sky) {
        if (sky == null || sky.isBlank()) return false;
        String s = sky.toUpperCase(Locale.ROOT);
        return s.equals("OPEN_TO_SKY") || s.equals("OPEN");
    }

    private static boolean isCoveredPolicy(String sky) {
        if (sky == null || sky.isBlank()) return false;
        String s = sky.toUpperCase(Locale.ROOT);
        return s.contains("COVERED") || s.equals("CLOSED") || s.equals("ROOFED");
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

    private static Analysis empty(String hostId, Completeness c, String detail) {
        return empty(hostId, c, detail, new Vec3i(0, 0, 0));
    }

    private static Analysis empty(String hostId, Completeness c, String detail, Vec3i origin) {
        return new Analysis(hostId, c, Set.of(), Set.of(), List.of(), List.of(),
                Set.of(), Set.of(), Set.of(), origin, detail);
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
