package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofExposedSurface;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
import com.formacraft.common.generation.component.util.RoofHostBinding;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.generation.component.util.RoofVoxelQuality;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Phase 02.4.1 Foundation Hardening — bind region + contract <em>before</em> RoofGenerator,
 * then XZ-projection sky clip + quality after emit.
 */
final class RoofFoundationEmitSupport {
    private RoofFoundationEmitSupport() {}

    private static final ThreadLocal<Map<String, RoofExposedSurface.Extraction>> HOST_TOPS =
            ThreadLocal.withInitial(HashMap::new);

    static void clearHostCache() {
        HOST_TOPS.get().clear();
    }

    /**
     * Resolve host tops, bind region, inject authoritative params onto the ROOF component.
     * Returns a new SemanticComponent when binding succeeds; empty Optional with gap set by caller.
     */
    static BindResult bindBeforeGenerate(SemanticComponent semantic, List<Component> allComponents) {
        if (semantic == null || semantic.source() == null) return BindResult.skip();
        Component roof = semantic.source();
        if (!ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(roof.componentType()))) {
            return BindResult.skip();
        }
        // DesignUse terraces / open-to-sky tops must not auto-pitch.
        String designUse = ComponentPlanTypes.getParamString(roof.params(), "design_use", "designUse");
        if (designUse != null) {
            String u = designUse.trim().toUpperCase(Locale.ROOT);
            if ("TERRACE".equals(u) || "PODIUM_PLATFORM".equals(u) || "OPEN_TO_SKY".equals(u)) {
                return BindResult.gap(new CapabilityGap(
                        "E_ROOF_DESIGN_USE",
                        "design_use=" + u + " must not receive a pitched ROOF component",
                        "components[].params.design_use",
                        List.of("Omit ROOF for terraces / open-to-sky tops")
                ));
            }
        }

        // Flat roofs stay on FlatRoofAttachmentRepair / CoverageValidator / RepairGuard.
        // Whole-host TopCells bind+inject rewrites pose/mask and breaks multi-part hosts
        // (ziggurat / tower → E_FLAT_ROOF_HOST_COVERAGE). Pitched foundation types still bind.
        String roofType = ComponentPlanTypes.getParamString(roof.params(), "roof_type", "roofType");
        if (roofType != null && "flat".equalsIgnoreCase(roofType.trim())) {
            return BindResult.skip();
        }

        String host = RoofHostBinding.hostIdOf(roof);
        if (host.isEmpty()) {
            // Satellite roof without host — leave legacy RoofGenerator path.
            return BindResult.skip();
        }

        RoofExposedSurface.Extraction tops = HOST_TOPS.get().computeIfAbsent(host, RoofExposedSurface::extract);
        if (!tops.ok()) {
            if (tops.domainStatus() == BuildingGeometryContext.DomainStatus.NONE
                    || "E_ROOF_HOST_MISSING".equals(tops.errorCode())) {
                // Domain not frozen yet / missing — soft skip so legacy dims still work.
                FormacraftMod.LOGGER.debug("RoofFoundationEmitSupport: no domain for host={}", host);
                return BindResult.skip();
            }
            return BindResult.gap(new CapabilityGap(
                    tops.errorCode().isEmpty() ? "E_ROOF_DOMAIN_FAILED" : tops.errorCode(),
                    "roof host domain unavailable: " + host,
                    "components[].params.host_id",
                    List.of("Ensure MASS_MAIN host is compiled into BuildingGeometryContext")
            ));
        }
        if (tops.regions().isEmpty()) {
            return BindResult.gap(new CapabilityGap(
                    "E_ROOF_NO_TOP_REGION",
                    "host " + host + " has no exposed top region",
                    "components[].params.host_id",
                    List.of("Do not emit orphan roofs over empty domains")
            ));
        }

        Optional<RoofExposedSurface.Region> bound = bindRegion(roof, tops.regions());
        if (bound.isEmpty()) {
            return BindResult.gap(new CapabilityGap(
                    "E_ROOF_REGION_AMBIGUOUS",
                    "could not uniquely bind ROOF to a top region on host=" + host,
                    "components[].params.roof_region_id",
                    List.of("Set roof_region_id or align roof pose/elevation to one region")
            ));
        }
        RoofExposedSurface.Region region = bound.get();
        Optional<CapabilityGap> hostGap = RoofHostBinding.foreignHostGap(roof, region.hostId());
        if (hostGap.isPresent()) return BindResult.gap(hostGap.get());

        if (region.designUse() == RoofExposedSurface.DesignUse.TERRACE
                || region.designUse() == RoofExposedSurface.DesignUse.PODIUM_PLATFORM
                || region.designUse() == RoofExposedSurface.DesignUse.OPEN_TO_SKY) {
            return BindResult.gap(new CapabilityGap(
                    "E_ROOF_DESIGN_USE",
                    "region " + region.regionId() + " designUse=" + region.designUse()
                            + " must not auto-receive pitched roof",
                    "components[].params.roof_region_id",
                    List.of("Bind ROOF only to MAIN_ROOF / WING_ROOF / ANNEX_ROOF / UNASSIGNED")
            ));
        }

        var resolved = RoofGeometryContract.resolve(roof, region);
        if (resolved.isEmpty()) {
            return BindResult.skip(); // no explicit roof_type — leave generator defaults
        }
        RoofGeometryContract.OutlineClass outline =
                RoofGeometryContract.classifyOutline(region.cells());
        Optional<CapabilityGap> fp = RoofGeometryContract.unsupportedFootprintGap(
                resolved.get().type(), outline);
        if (fp.isPresent()) return BindResult.gap(fp.get());

        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        Set<Long> omitPack2 = RoofHostBinding.omitRoofCells(roof, region, voids);

        Component injected = injectParams(roof, region, resolved.get(), omitPack2);
        @SuppressWarnings("unchecked")
        Set<Long> localMask = new LinkedHashSet<>();
        Object rawMask = injected.params().get("roof_region_mask");
        if (rawMask instanceof java.util.Collection<?> col) {
            for (Object o : col) if (o instanceof Number n) localMask.add(n.longValue());
        }
        Set<Long> localOmit = new LinkedHashSet<>();
        Object rawOpen = injected.params().get("roof_opening_mask");
        if (rawOpen instanceof java.util.Collection<?> col) {
            for (Object o : col) if (o instanceof Number n) localOmit.add(n.longValue());
        }
        SemanticComponent next = new SemanticComponent(
                semantic.componentType(),
                semantic.slot(),
                injected,
                semantic.styleProfile(),
                semantic.styleAttributes(),
                semantic.genome()
        );
        return BindResult.bound(next, region, localOmit, localMask);
    }

    static Optional<CapabilityGap> clipOpenSky(
            Component roof, List<BlockPatch> shiftedPatches, Set<Long> omitPack2
    ) {
        if (roof == null || shiftedPatches == null || omitPack2 == null || omitPack2.isEmpty()) {
            return Optional.empty();
        }
        int before = shiftedPatches.size();
        shiftedPatches.removeIf(p -> {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) return false;
            return RoofHostBinding.omitRoofPlace(roof, p.dx(), p.dy(), p.dz(), omitPack2);
        });
        if (before != shiftedPatches.size()) {
            AssemblyCompileDiagnostics.addSoftWarning("ROOF_OPEN_TO_SKY_CLIPPED",
                    "屋顶已避让 OPEN_TO_SKY 投影，跳过 " + (before - shiftedPatches.size()) + " 条操作",
                    roof.componentType(), ComponentPlanTypes.paramIdentity(roof));
        }
        return Optional.empty();
    }

    static Optional<CapabilityGap> validateQuality(
            Component roof, List<BlockPatch> shiftedPatches, Set<Long> expectedPack2
    ) {
        if (roof == null || shiftedPatches == null || shiftedPatches.isEmpty()) return Optional.empty();
        String type = ComponentPlanTypes.getParamString(roof.params(), "roof_type", "roofType");
        RoofVoxelQuality.Report report = RoofVoxelQuality.inspectRoof(
                shiftedPatches, expectedPack2, type);
        if (report.detachedClusters() > 0
                && report.floatingCells() > Math.max(2, report.placeCount() / 2)) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_FLOATING",
                    "roof has " + report.detachedClusters() + " detached cluster(s)",
                    "components[]",
                    List.of("Ensure roof attaches to host top / support interface")
            ));
        }
        if (report.coverageHoles() > 0 && expectedPack2 != null && !expectedPack2.isEmpty()) {
            AssemblyCompileDiagnostics.addSoftWarning("ROOF_COVERAGE_HOLES",
                    "屋面覆盖缺口约 " + report.coverageHoles() + " 格",
                    roof.componentType(), ComponentPlanTypes.paramIdentity(roof));
        }
        FormacraftMod.LOGGER.debug(
                "RoofFoundationEmitSupport: id={} places={} detached={} holes={} symX={} symZ={}",
                ComponentPlanTypes.paramIdentity(roof),
                report.placeCount(), report.detachedClusters(), report.coverageHoles(),
                report.symmetricX(), report.symmetricZ());
        return Optional.empty();
    }

    /** @deprecated use bindBeforeGenerate + clipOpenSky */
    static Optional<CapabilityGap> prepareAndClip(Component roof, List<BlockPatch> shiftedPatches) {
        if (roof == null || shiftedPatches == null) return Optional.empty();
        String host = RoofHostBinding.hostIdOf(roof);
        if (host.isEmpty()) return Optional.empty();
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        RoofExposedSurface.Extraction tops = RoofExposedSurface.extract(host);
        if (!tops.ok() || tops.regions().isEmpty()) return Optional.empty();
        Optional<RoofExposedSurface.Region> region = bindRegion(roof, tops.regions());
        if (region.isEmpty()) return Optional.empty();
        Set<Long> omit = RoofHostBinding.omitRoofCells(roof, region.get(), voids);
        clipOpenSky(roof, shiftedPatches, omit);
        return Optional.empty();
    }

    static void logVoxelQuality(Component roof, List<BlockPatch> shiftedPatches) {
        validateQuality(roof, shiftedPatches, null);
    }

    static Optional<RoofExposedSurface.Region> bindRegion(
            Component roof, List<RoofExposedSurface.Region> regions
    ) {
        if (regions == null || regions.isEmpty()) return Optional.empty();
        String explicit = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId");
        if (explicit != null && !explicit.isBlank()) {
            for (RoofExposedSurface.Region r : regions) {
                if (explicit.equals(r.regionId())) return Optional.of(r);
            }
            return Optional.empty();
        }
        // Pose / elevation / projection match.
        Vec3i rp = roof.relativePosition();
        int roofY = rp == null ? Integer.MIN_VALUE : rp.y();
        List<RoofExposedSurface.Region> yMatch = new ArrayList<>();
        for (RoofExposedSurface.Region r : regions) {
            if (roofY == r.elevationY() || roofY == r.attachBaseY()) yMatch.add(r);
        }
        List<RoofExposedSurface.Region> candidates = yMatch.isEmpty() ? regions : yMatch;
        if (rp != null && roof.dimensions() != null) {
            int w = Math.max(1, roof.dimensions().width());
            int d = Math.max(1, roof.dimensions().depth());
            List<RoofExposedSurface.Region> proj = new ArrayList<>();
            for (RoofExposedSurface.Region r : candidates) {
                if (projectionOverlaps(rp.x(), rp.z(), w, d, r)) proj.add(r);
            }
            if (proj.size() == 1) return Optional.of(proj.getFirst());
            if (proj.size() > 1) candidates = proj;
        }
        if (candidates.size() == 1) return Optional.of(candidates.getFirst());
        // Deterministic: prefer UNASSIGNED/MAIN over TERRACE, then higher elevation, then larger.
        candidates.sort((a, b) -> {
            int ua = useRank(a.designUse());
            int ub = useRank(b.designUse());
            if (ua != ub) return Integer.compare(ua, ub);
            if (a.elevationY() != b.elevationY()) return Integer.compare(b.elevationY(), a.elevationY());
            return Integer.compare(b.cellCount(), a.cellCount());
        });
        // Ambiguous same-rank same-elevation → gap unless unique after filter.
        if (candidates.size() >= 2
                && candidates.get(0).elevationY() == candidates.get(1).elevationY()
                && useRank(candidates.get(0).designUse()) == useRank(candidates.get(1).designUse())
                && candidates.get(0).cellCount() == candidates.get(1).cellCount()) {
            return Optional.empty();
        }
        return Optional.of(candidates.getFirst());
    }

    private static int useRank(RoofExposedSurface.DesignUse u) {
        if (u == null) return 0;
        return switch (u) {
            case MAIN_ROOF -> 0;
            case WING_ROOF, ANNEX_ROOF, UNASSIGNED -> 1;
            case TERRACE, PODIUM_PLATFORM, OPEN_TO_SKY -> 9;
        };
    }

    private static boolean projectionOverlaps(
            int ox, int oz, int w, int d, RoofExposedSurface.Region r
    ) {
        for (long k : r.cells()) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x >= ox && x < ox + w && z >= oz && z < oz + d) return true;
        }
        return false;
    }

    private static Component injectParams(
            Component roof,
            RoofExposedSurface.Region region,
            RoofGeometryContract.Resolved resolved,
            Set<Long> omitPack2
    ) {
        Map<String, Object> params = new HashMap<>();
        if (roof.params() != null) params.putAll(roof.params());
        // Authored region binding only — do not treat the id we are about to write as "explicit".
        boolean explicitRegion = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId") != null;
        // Region cells are host-local; rewriting XZ to region min would drop mass relative offset.
        // Inject an occupancy mask only for true IRREGULAR outlines (or an authored region id).
        // L_SHAPE must keep ResolvedFootprint.PlanPattern.L_SHAPE so RoofGenerator's L-hip
        // valley path (isLShapedHipFootprint) still fires — fromExplicitMask would wipe pattern.
        RoofGeometryContract.OutlineClass outline = RoofGeometryContract.classifyOutline(region.cells());
        boolean injectMask = explicitRegion || outline == RoofGeometryContract.OutlineClass.IRREGULAR;

        params.put("roof_region_id", resolved.roofRegionId());
        params.put("host_id", resolved.hostId());
        params.put("roof_thickness", resolved.thickness());
        if (!params.containsKey("overhang") && !params.containsKey("eave_overhang")) {
            params.put("overhang", resolved.eaveOverhang());
        }
        params.put("ridge_axis", resolved.ridgeAlongDepth() ? "z" : "x");

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : region.cells()) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        Vec3i rp = roof.relativePosition();
        int originX = rp == null ? 0 : rp.x();
        int originZ = rp == null ? 0 : rp.z();
        if (minX == Integer.MAX_VALUE) {
            minX = 0;
            maxX = 0;
            minZ = 0;
            maxZ = 0;
        }

        // Opening / region masks are host-local; roofGenerator local = host-local when roof XZ
        // matches host origin (satellite realign). Keep realigned roof XZ.
        // Do NOT clobber Y with region.attachBaseY(): that value is host-domain local, while
        // FlatRoofAttachmentRepair already wrote slot-adjusted Y (stacked towers / multi-slot).
        int seatY = rp == null ? resolved.baseElevationY() : rp.y();
        if (!params.containsKey("roof_base_y") && !params.containsKey("roofBaseY") && !params.containsKey("base_y")) {
            params.put("roof_base_y", seatY);
        }
        List<Long> openings = new ArrayList<>();
        Set<Long> omit = omitPack2 == null ? Set.of() : omitPack2;
        for (long k : omit) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (MassBooleanComposition.inPackRange2(x, z)) {
                openings.add(MassBooleanComposition.pack2(x, z));
            }
        }
        for (long k : resolved.openingMask()) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (MassBooleanComposition.inPackRange2(x, z)) {
                openings.add(MassBooleanComposition.pack2(x, z));
            }
        }
        if (!openings.isEmpty()) {
            params.put("roof_opening_mask", new ArrayList<>(new LinkedHashSet<>(openings)));
        }

        Dimensions dims = roof.dimensions();
        if (injectMask) {
            int width = Math.max(1, maxX - minX + 1);
            int depth = Math.max(1, maxZ - minZ + 1);
            List<Long> mask = new ArrayList<>(region.cells().size());
            for (long k : region.cells()) {
                int x = MassBooleanComposition.unpackX(k) - minX;
                int z = MassBooleanComposition.unpackZ(k) - minZ;
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    mask.add(MassBooleanComposition.pack2(x, z));
                }
            }
            params.put("roof_region_mask", mask);
            // Shift realigned origin by region min within host-local frame.
            originX = originX + minX;
            originZ = originZ + minZ;
            dims = new Dimensions(width, depth,
                    dims == null ? resolved.rise() : Math.max(1, dims.height()));
        } else if (dims == null) {
            dims = new Dimensions(1, 1, Math.max(1, resolved.rise()));
        }
        Vec3i seated = new Vec3i(originX, seatY, originZ);
        return new Component(roof.componentType(), roof.slotId(), seated, dims, roof.features(), params);
    }

    static final class BindResult {
        final boolean skip;
        final SemanticComponent semantic;
        final RoofExposedSurface.Region region;
        final Set<Long> omitPack2;
        final Set<Long> localExpectedMask;
        final CapabilityGap gap;

        private BindResult(
                boolean skip,
                SemanticComponent semantic,
                RoofExposedSurface.Region region,
                Set<Long> omitPack2,
                Set<Long> localExpectedMask,
                CapabilityGap gap
        ) {
            this.skip = skip;
            this.semantic = semantic;
            this.region = region;
            this.omitPack2 = omitPack2 == null ? Set.of() : Set.copyOf(omitPack2);
            this.localExpectedMask = localExpectedMask == null ? Set.of() : Set.copyOf(localExpectedMask);
            this.gap = gap;
        }

        static BindResult skip() {
            return new BindResult(true, null, null, Set.of(), Set.of(), null);
        }

        static BindResult gap(CapabilityGap g) {
            return new BindResult(false, null, null, Set.of(), Set.of(), g);
        }

        static BindResult bound(
                SemanticComponent s, RoofExposedSurface.Region r, Set<Long> omit, Set<Long> localMask
        ) {
            return new BindResult(false, s, r, omit, localMask, null);
        }

        boolean hasGap() {
            return gap != null;
        }

        boolean bound() {
            return semantic != null && gap == null && !skip;
        }

        SemanticComponent semantic() {
            return semantic;
        }

        RoofExposedSurface.Region region() {
            return region;
        }

        Set<Long> omitPack2() {
            return omitPack2;
        }

        Set<Long> localExpectedMask() {
            return localExpectedMask;
        }

        CapabilityGap gap() {
            return gap;
        }
    }
}
