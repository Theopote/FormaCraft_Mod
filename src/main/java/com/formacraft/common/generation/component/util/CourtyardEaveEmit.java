package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Courtyard eave candidate emit / roof constrain (Phase 02.4.2.4-C.1).
 * <p>
 * Prefer constraining or extending patches already produced by the roof generator
 * (real writer, material, BlockState, elevation). Standalone {@link #emit} remains
 * for geometry probes / audit counts — not a second design authority.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class CourtyardEaveEmit {
    private CourtyardEaveEmit() {}

    public record Candidate(
            String writerId,
            List<BlockPatch> patches,
            Set<Long> probeCells,
            String detail
    ) {
        public Candidate {
            writerId = writerId == null ? "" : writerId;
            patches = patches == null ? List.of() : List.copyOf(patches);
            probeCells = probeCells == null ? Set.of() : Set.copyOf(probeCells);
            detail = detail == null ? "" : detail;
        }
    }

    public record ExecutionResult(
            List<BlockPatch> accepted,
            boolean rolledBack,
            String detail
    ) {
        public ExecutionResult {
            accepted = accepted == null ? List.of() : List.copyOf(accepted);
            detail = detail == null ? "" : detail;
        }
    }

    /**
     * Build eave overhang patches at {@code eaveY} using {@code blockState}.
     * Evidence / probe helper — production path should prefer
     * {@link #constrainExistingRoof} / {@link #extendFromExistingRoof}.
     */
    public static Candidate emit(
            String writerId,
            CourtyardEaveCapability.Report capability,
            int eaveY,
            String blockState,
            int thickness
    ) {
        if (capability == null) {
            return new Candidate(writerId, List.of(), Set.of(), "null_capability");
        }
        if (capability.anyDenied()
                && capability.allowedOuterProbes().isEmpty()
                && capability.allowedInnerProbes().isEmpty()) {
            return new Candidate(writerId, List.of(), Set.of(), "denied_or_empty");
        }
        String block = blockState == null || blockState.isBlank()
                ? "minecraft:oak_slab" : blockState;
        int thick = Math.max(1, thickness);
        LinkedHashSet<Long> probes = new LinkedHashSet<>();
        probes.addAll(capability.allowedOuterProbes());
        probes.addAll(capability.allowedInnerProbes());
        List<BlockPatch> patches = new ArrayList<>();
        for (long xz : probes) {
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            for (int dy = 0; dy < thick; dy++) {
                int y = eaveY - dy;
                if (!MassBooleanComposition.inPackRange3(x, y, z)) continue;
                patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
        }
        return new Candidate(writerId, patches, probes,
                "eave_patches=" + patches.size() + ";probes=" + probes.size());
    }

    /**
     * Clip roof patches that invade per-band OPEN_TO_SKY cores (D0.1).
     * Uses the CoverBand matching the patch Y / region — never unionCover.removeAll
     * across elevations (low platforms must not cancel upper sky protection).
     * Honors capability hard denies (D0.2). Does not call ungated extend.
     */
    public static List<BlockPatch> constrainExistingRoof(
            List<BlockPatch> roofPatches,
            CourtyardEaveCapability.Report capability,
            CourtyardRoofDomain.Analysis domain
    ) {
        return constrainExistingRoof(roofPatches, capability, domain, "", Integer.MIN_VALUE);
    }

    public static List<BlockPatch> constrainExistingRoof(
            List<BlockPatch> roofPatches,
            CourtyardEaveCapability.Report capability,
            CourtyardRoofDomain.Analysis domain,
            String regionId,
            int preferredElevationY
    ) {
        if (roofPatches == null || roofPatches.isEmpty()) return List.of();
        if (domain == null || domain.bands() == null || domain.bands().isEmpty()) {
            return List.copyOf(roofPatches);
        }

        boolean hardDeny = capability != null && capability.hardConstructionDeny();
        boolean denyAutoCap = capability != null && capability.findings().stream()
                .anyMatch(f -> f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP);
        boolean incomplete = capability != null && capability.findings().stream()
                .anyMatch(f -> f.verdict() == CourtyardEaveCapability.Verdict.INCOMPLETE_EVIDENCE
                        || f.verdict() == CourtyardEaveCapability.Verdict.DENY_POLICY_CONFLICT);

        // D.2 Task9: precompute per-band sky∖cover once (not per patch).
        Map<CourtyardRoofDomain.CoverBand, Set<Long>> skyByBand = new java.util.IdentityHashMap<>();
        for (CourtyardRoofDomain.CoverBand band : domain.bands()) {
            if (band == null) continue;
            LinkedHashSet<Long> skyHoles = new LinkedHashSet<>(band.openToSkyCells());
            skyHoles.removeAll(band.coverableCells());
            skyByBand.put(band, skyHoles);
        }

        ArrayList<BlockPatch> out = new ArrayList<>(roofPatches.size());
        for (BlockPatch p : roofPatches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) {
                if (p != null) out.add(p);
                continue;
            }
            if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) {
                out.add(p);
                continue;
            }
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            CourtyardRoofDomain.CoverBand band = matchBand(
                    domain, regionId, preferredElevationY, p.dy(), xz);
            if (band == null) {
                out.add(p);
                continue;
            }
            Set<Long> skyHoles = skyByBand.getOrDefault(band, Set.of());
            if (skyHoles.contains(xz)) {
                continue; // never seal protected sky at this elevation
            }
            if ((denyAutoCap || incomplete || hardDeny)
                    && band.courtyardCells().contains(xz)
                    && !band.coverableCells().contains(xz)) {
                continue; // hard deny also strips belt invasions
            }
            out.add(p);
        }
        return List.copyOf(out);
    }

    static CourtyardRoofDomain.CoverBand matchBand(
            CourtyardRoofDomain.Analysis domain,
            String regionId,
            int preferredElevationY,
            int patchY,
            long xz
    ) {
        if (domain == null || domain.bands() == null) return null;
        String rid = regionId == null ? "" : regionId;
        CourtyardRoofDomain.CoverBand byRegion = null;
        CourtyardRoofDomain.CoverBand byElev = null;
        CourtyardRoofDomain.CoverBand byNearY = null;
        CourtyardRoofDomain.CoverBand bySkyXz = null;
        int nearDist = Integer.MAX_VALUE;
        for (CourtyardRoofDomain.CoverBand b : domain.bands()) {
            if (b == null) continue;
            if (!rid.isEmpty() && rid.equals(b.regionId())) {
                byRegion = b;
            }
            if (preferredElevationY != Integer.MIN_VALUE
                    && b.elevationY() == preferredElevationY) {
                byElev = b;
            }
            boolean ownsXz = b.coverableCells().contains(xz)
                    || b.openToSkyCells().contains(xz)
                    || b.courtyardCells().contains(xz);
            if (!ownsXz) continue;
            int d = Math.abs(b.elevationY() - patchY);
            if (d < nearDist) {
                nearDist = d;
                byNearY = b;
            }
            // OPEN_TO_SKY ownership is absolute — never drop the clip because Y drifted.
            if (b.openToSkyCells().contains(xz)) {
                bySkyXz = b;
            }
        }
        // Prefer region + elevation agreement; do not let a last-matched same-Y band win.
        if (byRegion != null) {
            if (preferredElevationY != Integer.MIN_VALUE
                    && byRegion.elevationY() != preferredElevationY
                    && byElev != null) {
                return byElev;
            }
            return byRegion;
        }
        if (byElev != null) return byElev;
        if (byNearY != null && nearDist <= 2) return byNearY;
        // OPEN_TO_SKY ownership may cross small Y drift; never use byAnyXz across elevations
        // for non-sky cells (D.2 Task4 — no cross-band construction clip).
        if (bySkyXz != null) return bySkyXz;
        return null;
    }

    /**
     * Extend existing roof patches into capability-allowed probe cells, copying the nearest
     * roof BlockState and Y from the solid edge — reuses roof design authority.
     */
    public static Candidate extendFromExistingRoof(
            String roofWriterId,
            List<BlockPatch> existingRoof,
            CourtyardEaveCapability.Report capability
    ) {
        if (capability == null || existingRoof == null || existingRoof.isEmpty()) {
            return new Candidate(roofWriterId, List.of(), Set.of(), "missing_roof_or_capability");
        }
        if (capability.anyDenied()
                && capability.allowedOuterProbes().isEmpty()
                && capability.allowedInnerProbes().isEmpty()) {
            return new Candidate(roofWriterId, List.of(), Set.of(), "denied");
        }
        // Index existing PLACE by XZ → representative patch (max Y = eave line).
        Map<Long, BlockPatch> byXz = new LinkedHashMap<>();
        for (BlockPatch p : existingRoof) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            BlockPatch prev = byXz.get(xz);
            if (prev == null || p.dy() > prev.dy()) {
                byXz.put(xz, p);
            }
        }
        if (byXz.isEmpty()) {
            return new Candidate(roofWriterId, List.of(), Set.of(), "empty_roof_places");
        }
        LinkedHashSet<Long> probes = new LinkedHashSet<>();
        probes.addAll(capability.allowedOuterProbes());
        probes.addAll(capability.allowedInnerProbes());
        List<BlockPatch> extra = new ArrayList<>();
        for (long xz : probes) {
            if (byXz.containsKey(xz)) continue; // already emitted by roof generator
            BlockPatch donor = nearestRoof(byXz, xz);
            if (donor == null) continue;
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            if (!MassBooleanComposition.inPackRange3(x, donor.dy(), z)) continue;
            extra.add(new BlockPatch(BlockPatch.PLACE, x, donor.dy(), z, donor.targetBlock()));
        }
        return new Candidate(roofWriterId, extra, probes,
                "extended=" + extra.size() + ";probes=" + probes.size());
    }

    /**
     * @deprecated Unit-test helper only. Production must use PatchOccupancyIndex batch simulation.
     */
    @Deprecated
    public static List<BlockPatch> simulateAccept(
            List<BlockPatch> candidates,
            Map<Long, String> occupiedByWriter,
            String writerId
    ) {
        if (candidates == null || candidates.isEmpty()) return List.of();
        Map<Long, String> occ = occupiedByWriter == null
                ? Map.of() : new LinkedHashMap<>(occupiedByWriter);
        String writer = writerId == null ? "" : writerId;
        List<BlockPatch> accepted = new ArrayList<>();
        for (BlockPatch p : candidates) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) {
                return List.of();
            }
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            String owner = occ.get(key);
            if (owner != null && !owner.equalsIgnoreCase(writer)) {
                return List.of();
            }
            occ.put(key, writer);
            accepted.add(p);
        }
        return List.copyOf(accepted);
    }

    /** Hard OPEN_TO_SKY core — never shrink by probe allows (D0.3). */
    static Set<Long> remainingOpenCore(
            CourtyardRoofDomain.Analysis domain,
            CourtyardEaveCapability.Report capability
    ) {
        LinkedHashSet<Long> sky = new LinkedHashSet<>();
        if (capability != null && !capability.protectedSkyCore().isEmpty()) {
            sky.addAll(capability.protectedSkyCore());
            return sky;
        }
        if (domain == null) return sky;
        if (domain.bands() != null) {
            for (CourtyardRoofDomain.CoverBand b : domain.bands()) {
                if (b != null) sky.addAll(b.openToSkyCells());
            }
        }
        if (sky.isEmpty()) sky.addAll(domain.openToSkyCells());
        return sky;
    }

    private static BlockPatch nearestRoof(Map<Long, BlockPatch> byXz, long target) {
        int tx = MassBooleanComposition.unpackX(target);
        int tz = MassBooleanComposition.unpackZ(target);
        BlockPatch best = null;
        int bestDist = Integer.MAX_VALUE;
        for (var e : byXz.entrySet()) {
            int x = MassBooleanComposition.unpackX(e.getKey());
            int z = MassBooleanComposition.unpackZ(e.getKey());
            int d = Math.abs(x - tx) + Math.abs(z - tz);
            if (d < bestDist) {
                bestDist = d;
                best = e.getValue();
            }
        }
        return best;
    }
}
