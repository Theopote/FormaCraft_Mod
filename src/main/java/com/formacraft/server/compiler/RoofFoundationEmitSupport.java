package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofCoordinateContract;
import com.formacraft.common.generation.component.util.RoofExposedSurface;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
import com.formacraft.common.generation.component.util.RoofHostBinding;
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
 * Phase 02.4.1 Final Gate — bind region + contract before RoofGenerator;
 * flat roofs skip pose inject but still receive shared opening omit.
 */
final class RoofFoundationEmitSupport {
    private RoofFoundationEmitSupport() {}

    private static final ThreadLocal<Map<String, RoofExposedSurface.Extraction>> HOST_TOPS =
            ThreadLocal.withInitial(HashMap::new);

    static void clearHostCache() {
        HOST_TOPS.get().clear();
    }

    static BindResult bindBeforeGenerate(SemanticComponent semantic, List<Component> allComponents) {
        if (semantic == null || semantic.source() == null) return BindResult.skip();
        Component roof = semantic.source();
        if (!ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(roof.componentType()))) {
            return BindResult.skip();
        }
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

        String host = RoofHostBinding.hostIdOf(roof);
        if (host.isEmpty()) {
            return BindResult.skip();
        }
        Component hostComponent = findHost(host, allComponents);
        Vec3i hostOrigin = RoofCoordinateContract.hostOrigin(host, hostComponent);

        // Flat: keep FlatRoofAttachmentRepair pose authority — openings only.
        String roofType = ComponentPlanTypes.getParamString(roof.params(), "roof_type", "roofType");
        boolean flat = roofType != null && "flat".equalsIgnoreCase(roofType.trim());
        if (flat) {
            return openingsOnly(roof, host, hostOrigin, semantic);
        }

        RoofExposedSurface.Extraction tops = HOST_TOPS.get().computeIfAbsent(host, RoofExposedSurface::extract);
        if (!tops.ok()) {
            if (tops.domainStatus() == BuildingGeometryContext.DomainStatus.NONE
                    || "E_ROOF_HOST_MISSING".equals(tops.errorCode())) {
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

        Optional<RoofExposedSurface.Region> bound = bindRegion(roof, tops.regions(), hostOrigin);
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

        // Production consumes DesignUse — terrace / open tops must not auto-pitch.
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
            return BindResult.skip();
        }
        RoofGeometryContract.OutlineClass outline =
                RoofGeometryContract.classifyOutline(region.cells());
        Optional<CapabilityGap> fp = RoofGeometryContract.unsupportedFootprintGap(
                resolved.get().type(), outline);
        if (fp.isPresent()) return BindResult.gap(fp.get());

        MassBooleanComposition.CsgResult domain = domainOf(host);
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        Set<Long> omitPack2 = RoofHostBinding.omitRoofCells(roof, region, voids, hostOrigin, domain);

        Component injected = injectParams(roof, region, resolved.get(), omitPack2, hostOrigin);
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

    /** Flat roof: shared opening omit without pose/mask rewrite. */
    private static BindResult openingsOnly(
            Component roof, String host, Vec3i hostOrigin, SemanticComponent semantic
    ) {
        RoofExposedSurface.Extraction tops = HOST_TOPS.get().computeIfAbsent(host, RoofExposedSurface::extract);
        if (!tops.ok() || tops.regions().isEmpty()) {
            return BindResult.skip();
        }
        Optional<RoofExposedSurface.Region> bound = bindRegion(roof, tops.regions(), hostOrigin);
        if (bound.isEmpty()) {
            // Flat attachment path remains authoritative when region is ambiguous.
            return BindResult.skip();
        }
        RoofExposedSurface.Region region = bound.get();
        MassBooleanComposition.CsgResult domain = domainOf(host);
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        Set<Long> omitPack2 = RoofHostBinding.omitRoofCells(roof, region, voids, hostOrigin, domain);
        if (omitPack2.isEmpty()) {
            return BindResult.skip();
        }
        // Bound with original semantic — omit only; no inject.
        return BindResult.bound(semantic, region, omitPack2, Set.of());
    }

    private static MassBooleanComposition.CsgResult domainOf(String host) {
        BuildingGeometryContext.Entry e = BuildingGeometryContext.get(host);
        return e == null ? null : e.domain();
    }

    private static Component findHost(String hostId, List<Component> all) {
        if (all == null || hostId == null) return null;
        for (Component c : all) {
            if (c == null || c.params() == null) continue;
            Object id = c.params().get("component_id");
            if (id != null && hostId.equals(String.valueOf(id).trim())) return c;
        }
        return null;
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
        return validateQuality(roof, shiftedPatches, expectedPack2, null, Integer.MIN_VALUE);
    }

    static Optional<CapabilityGap> validateQuality(
            Component roof,
            List<BlockPatch> shiftedPatches,
            Set<Long> expectedPack2,
            Set<Long> hostSupportPack2,
            int supportY
    ) {
        if (roof == null || shiftedPatches == null || shiftedPatches.isEmpty()) return Optional.empty();
        String type = ComponentPlanTypes.getParamString(roof.params(), "roof_type", "roofType");
        RoofVoxelQuality.Report report = RoofVoxelQuality.inspectRoof(
                shiftedPatches, expectedPack2, type, hostSupportPack2, supportY);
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
        Vec3i origin = RoofCoordinateContract.hostOrigin(host, null);
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        RoofExposedSurface.Extraction tops = RoofExposedSurface.extract(host);
        if (!tops.ok() || tops.regions().isEmpty()) return Optional.empty();
        Optional<RoofExposedSurface.Region> region = bindRegion(roof, tops.regions(), origin);
        if (region.isEmpty()) return Optional.empty();
        Set<Long> omit = RoofHostBinding.omitRoofCells(
                roof, region.get(), voids, origin, domainOf(host));
        clipOpenSky(roof, shiftedPatches, omit);
        return Optional.empty();
    }

    static void logVoxelQuality(Component roof, List<BlockPatch> shiftedPatches) {
        validateQuality(roof, shiftedPatches, null);
    }

    static Optional<RoofExposedSurface.Region> bindRegion(
            Component roof, List<RoofExposedSurface.Region> regions
    ) {
        return bindRegion(roof, regions, new Vec3i(0, 0, 0));
    }

    static Optional<RoofExposedSurface.Region> bindRegion(
            Component roof, List<RoofExposedSurface.Region> regions, Vec3i hostOrigin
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
        Vec3i rp = roof.relativePosition();
        Vec3i local = RoofCoordinateContract.hostLocalOfPlan(
                rp == null ? new Vec3i(0, 0, 0) : rp, hostOrigin);
        int roofY = local.y();
        List<RoofExposedSurface.Region> yMatch = new ArrayList<>();
        for (RoofExposedSurface.Region r : regions) {
            if (roofY == r.elevationY() || roofY == r.attachBaseY()) yMatch.add(r);
        }
        List<RoofExposedSurface.Region> candidates =
                new ArrayList<>(yMatch.isEmpty() ? regions : yMatch);
        if (rp != null && roof.dimensions() != null) {
            int w = Math.max(1, roof.dimensions().width());
            int d = Math.max(1, roof.dimensions().depth());
            List<RoofExposedSurface.Region> proj = new ArrayList<>();
            for (RoofExposedSurface.Region r : candidates) {
                if (projectionOverlaps(local.x(), local.z(), w, d, r)) proj.add(r);
            }
            if (proj.size() == 1) return Optional.of(proj.getFirst());
            if (proj.size() > 1) candidates = proj;
            if (proj.isEmpty() && !yMatch.isEmpty()) {
                // Y matched but XZ missed — ambiguous, do not fall back to largest.
                return Optional.empty();
            }
        }
        if (candidates.size() == 1) return Optional.of(candidates.getFirst());
        // No unique match — gap (do not auto-pick tallest/largest).
        return Optional.empty();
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
            Set<Long> omitPack2,
            Vec3i hostOrigin
    ) {
        Map<String, Object> params = new HashMap<>();
        if (roof.params() != null) params.putAll(roof.params());
        boolean explicitRegion = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId") != null;
        RoofGeometryContract.OutlineClass outline = RoofGeometryContract.classifyOutline(region.cells());
        boolean injectMask = explicitRegion || outline == RoofGeometryContract.OutlineClass.IRREGULAR;

        params.put("roof_region_id", resolved.roofRegionId());
        params.put("host_id", resolved.hostId());
        params.put("roof_thickness", resolved.thickness());
        if (!params.containsKey("overhang") && !params.containsKey("eave_overhang")) {
            params.put("overhang", resolved.eaveOverhang());
        }
        params.put("ridge_axis", resolved.ridgeAlongDepth() ? "z" : "x");
        if (!params.containsKey("roof_height") && !params.containsKey("rise") && resolved.rise() > 0) {
            params.put("roof_height", resolved.rise());
        }

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : region.cells()) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        if (minX == Integer.MAX_VALUE) {
            minX = 0;
            maxX = 0;
            minZ = 0;
            maxZ = 0;
        }

        Vec3i rp = roof.relativePosition();
        Vec3i local = RoofCoordinateContract.hostLocalOfPlan(
                rp == null ? new Vec3i(0, 0, 0) : rp, hostOrigin);
        int originX = rp == null ? 0 : rp.x();
        int originZ = rp == null ? 0 : rp.z();
        int seatY = rp == null ? resolved.baseElevationY() : rp.y();
        if (!params.containsKey("roof_base_y") && !params.containsKey("roofBaseY") && !params.containsKey("base_y")) {
            params.put("roof_base_y", seatY);
        }

        // Opening mask = RoofHostBinding omit only (host-local pack2).
        List<Long> openings = new ArrayList<>();
        Set<Long> omit = omitPack2 == null ? Set.of() : omitPack2;
        for (long k : omit) {
            if (MassBooleanComposition.inPackRange2(
                    MassBooleanComposition.unpackX(k), MassBooleanComposition.unpackZ(k))) {
                openings.add(k);
            }
        }
        if (!openings.isEmpty()) {
            params.put("roof_opening_mask", new ArrayList<>(new LinkedHashSet<>(openings)));
        }

        Dimensions dims = roof.dimensions();
        int width = dims == null ? 1 : Math.max(1, dims.width());
        int depth = dims == null ? 1 : Math.max(1, dims.depth());
        if (injectMask) {
            int regionW = Math.max(1, maxX - minX + 1);
            int regionD = Math.max(1, maxZ - minZ + 1);
            List<Long> mask = new ArrayList<>(region.cells().size());
            for (long k : region.cells()) {
                int x = MassBooleanComposition.unpackX(k) - minX;
                int z = MassBooleanComposition.unpackZ(k) - minZ;
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    mask.add(MassBooleanComposition.pack2(x, z));
                }
            }
            params.put("roof_region_mask", mask);
            // Only seat to region min when roof pose does not already cover the AABB
            // (avoids double-adding min after satellite realign).
            boolean covers = RoofCoordinateContract.roofPoseCoversRegionAabb(
                    local.x(), local.z(), width, depth, minX, maxX, minZ, maxZ);
            if (!covers) {
                Vec3i seatedPlan = RoofCoordinateContract.planOfHostLocal(
                        minX, local.y(), minZ, hostOrigin);
                originX = seatedPlan.x();
                originZ = seatedPlan.z();
            }
            dims = new Dimensions(regionW, regionD,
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
