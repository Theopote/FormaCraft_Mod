package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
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
import com.formacraft.common.llm.dto.Slot;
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
 * Phase 02.4.2.1 Task A — bind region + contract before RoofGenerator;
 * flat roofs skip pose inject but still receive shared opening omit.
 */
final class RoofFoundationEmitSupport {
    private RoofFoundationEmitSupport() {}

    private static final ThreadLocal<Map<String, RoofExposedSurface.Extraction>> HOST_TOPS =
            ThreadLocal.withInitial(HashMap::new);

    static void clearHostCache() {
        HOST_TOPS.get().clear();
        HOST_TOPS.remove();
    }

    /** Compile-scoped HOST_TOPS — always clear in {@code finally}. */
    static Scope openHostTops() {
        clearHostCache();
        return new Scope();
    }

    static final class Scope implements AutoCloseable {
        @Override
        public void close() {
            clearHostCache();
        }
    }

    static BindResult bindBeforeGenerate(
            SemanticComponent semantic, List<Component> allComponents, Map<String, Slot> slotMap
    ) {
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
        // Cross-slot host bind is not silently transformed (P0-04 / Task B).
        if (slotMap != null && hostComponent != null) {
            String roofSlot = ComponentFootprintUtil.authoredSlotId(roof);
            String hostSlot = ComponentFootprintUtil.authoredSlotId(hostComponent);
            if (roofSlot != null && hostSlot != null
                    && !roofSlot.isBlank() && !hostSlot.isBlank()
                    && !roofSlot.equals(hostSlot)) {
                // Phase 02.4.2.2-C: hard skip bind — no shared-slot transform across slots.
                // Authored pose emit still proceeds; composition refuses cross-slot groups.
                AssemblyCompileDiagnostics.addSoftWarning(
                        "E_ROOF_CROSS_SLOT_UNSUPPORTED",
                        "roof slot=" + roofSlot + " host slot=" + hostSlot
                                + " — cross-slot host bind skipped; no shared-slot transform",
                        roof.componentType(),
                        ComponentPlanTypes.paramIdentity(roof));
                return BindResult.skip();
            }
        }
        Vec3i hostMin = RoofCoordinateContract.hostOrigin(host, hostComponent);
        Vec3i planOrigin = RoofCoordinateContract.planOrigin(host, hostComponent, slotMap);

        // Flat: keep FlatRoofAttachmentRepair pose authority — openings only.
        String roofType = ComponentPlanTypes.getParamString(roof.params(), "roof_type", "roofType");
        boolean flat = roofType != null && "flat".equalsIgnoreCase(roofType.trim());
        if (flat) {
            return openingsOnly(roof, host, hostMin, planOrigin, semantic);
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

        Optional<RoofExposedSurface.Region> bound = bindRegion(roof, tops.regions(), hostMin);
        if (bound.isEmpty()) {
            // Explicit id miss stays a hard gap; otherwise skip inject and let RoofGenerator
            // keep the authored pose (pavilion decks / distant spires) — do not hard-fail
            // every elevation/projection miss as region ambiguity.
            String explicit = ComponentPlanTypes.getParamString(
                    roof.params(), "roof_region_id", "region_id", "roofRegionId");
            if (explicit != null && !explicit.isBlank()) {
                return BindResult.gap(new CapabilityGap(
                        "E_ROOF_REGION_AMBIGUOUS",
                        "could not uniquely bind ROOF to a top region on host=" + host,
                        "components[].params.roof_region_id",
                        List.of("Set roof_region_id or align roof pose/elevation to one region")
                ));
            }
            AssemblyCompileDiagnostics.addSoftWarning(
                    "ROOF_REGION_UNBOUND",
                    "ROOF unbound on host=" + host + "; emitting at authored pose without region inject",
                    roof.componentType(),
                    ComponentPlanTypes.paramIdentity(roof));
            return BindResult.skip();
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
        if (fp.isPresent()) {
            // COMPOSITE_REQUIRED is a capability inventory fact (junction solvers in 02.4.2+).
            // Hard-failing live plans that previously emitted via RoofGenerator is worse than
            // degrading to IRREGULAR mask inject — GEOMETRY execution, not a style substitute.
            if ("E_ROOF_COMPOSITE_REQUIRED".equals(fp.get().code())) {
                AssemblyCompileDiagnostics.addSoftWarning(
                        "ROOF_COMPOSITE_MASKED",
                        fp.get().message() + " — emitting with footprint mask until junction solvers",
                        roof.componentType(),
                        ComponentPlanTypes.paramIdentity(roof));
            } else {
                return BindResult.gap(fp.get());
            }
        }

        MassBooleanComposition.CsgResult domain = domainOf(host);
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        Set<Long> omitHost = RoofHostBinding.omitRoofCells(roof, region, voids, planOrigin, domain);

        Component injected = injectParams(roof, region, resolved.get(), omitHost, hostMin);
        // A3: VALID_EMPTY after clip → skip emit (never rectangular fallback / fake coverage).
        String maskStatus = ComponentPlanTypes.getParamString(
                injected.params(), "roof_region_mask_status");
        if (maskStatus != null && "VALID_EMPTY".equalsIgnoreCase(maskStatus.trim())) {
            AssemblyCompileDiagnostics.addSoftWarning(
                    "E_ROOF_REGION_EMPTY",
                    "roof " + ComponentPlanTypes.paramIdentity(roof)
                            + " clipped region mask is empty — skip generate",
                    roof.componentType(),
                    ComponentPlanTypes.paramIdentity(roof));
            return BindResult.skip();
        }
        // Generator emits at relativePosition + local — clip/quality use that emit frame
        // (slot-local / plan-without-world), NOT AABB-local roof_opening_mask.
        Set<Long> omitEmit = RoofCoordinateContract.translatePack2(
                omitHost, hostMin.x(), hostMin.z());
        Set<Long> supportEmit = RoofCoordinateContract.translatePack2(
                region.cells(), hostMin.x(), hostMin.z());
        // Expected coverage = clipped roof-local mask in emit frame (not full host region).
        Set<Long> expectedEmit = expectedCoverageFromInjected(injected, omitEmit);
        if (expectedEmit.isEmpty() && injected.params() != null
                && injected.params().containsKey("roof_region_mask")) {
            // Nonempty status path with empty cells after open omit — skip.
            return BindResult.skip();
        }
        if (expectedEmit.isEmpty()) {
            expectedEmit = new LinkedHashSet<>(supportEmit);
            expectedEmit.removeAll(omitEmit);
        }
        // Attachment plane Y in emit frame (RoofGenerator uses rp.y() as eave base).
        int supportYEmit = hostMin.y() + region.attachBaseY();
        SemanticComponent next = new SemanticComponent(
                semantic.componentType(),
                semantic.slot(),
                injected,
                semantic.styleProfile(),
                semantic.styleAttributes(),
                semantic.genome()
        );
        return BindResult.bound(next, region, omitEmit, expectedEmit, supportEmit, supportYEmit)
                .withProtection(RoofHostBinding.protection(roof,voids,planOrigin)
                        .translated(hostMin.x(),hostMin.y(),hostMin.z()));
    }

    /** Emit-frame expected XZ from injected roof_region_mask (roof-local → plan). */
    private static Set<Long> expectedCoverageFromInjected(Component injected, Set<Long> omitEmit) {
        if (injected == null || injected.params() == null) return Set.of();
        Object raw = injected.params().get("roof_region_mask");
        if (!(raw instanceof java.util.Collection<?> col) || col.isEmpty()) return Set.of();
        Vec3i rp = injected.relativePosition();
        int ox = rp == null ? 0 : rp.x();
        int oz = rp == null ? 0 : rp.z();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (Object o : col) {
            if (!(o instanceof Number n)) continue;
            long local = n.longValue();
            int lx = MassBooleanComposition.unpackX(local);
            int lz = MassBooleanComposition.unpackZ(local);
            int ex = ox + lx;
            int ez = oz + lz;
            if (!MassBooleanComposition.inPackRange2(ex, ez)) continue;
            out.add(MassBooleanComposition.pack2(ex, ez));
        }
        if (omitEmit != null && !omitEmit.isEmpty()) {
            out.removeAll(omitEmit);
        }
        return out;
    }

    /**
     * Flat roof: shared opening omit without pose/mask rewrite.
     * Region ambiguity must not skip explicit OPEN_TO_SKY constraints.
     */
    private static BindResult openingsOnly(
            Component roof,
            String host,
            Vec3i hostMin,
            Vec3i planOrigin,
            SemanticComponent semantic
    ) {
        RoofExposedSurface.Extraction tops = HOST_TOPS.get().computeIfAbsent(host, RoofExposedSurface::extract);
        MassBooleanComposition.CsgResult domain = domainOf(host);
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();

        if (!tops.ok() || tops.regions().isEmpty()) {
            Set<Long> voidOmitHost = voidOpenSkyOmit(roof, host, voids, planOrigin, null);
            if (voids.isEmpty()) return BindResult.skip();
            Set<Long> omitEmit = RoofCoordinateContract.translatePack2(
                    voidOmitHost, hostMin.x(), hostMin.z());
            return BindResult.bound(semantic, null, omitEmit, Set.of(), Set.of(), Integer.MIN_VALUE)
                    .withProtection(RoofHostBinding.protection(roof,voids,planOrigin)
                            .translated(hostMin.x(),hostMin.y(),hostMin.z()));
        }

        Optional<RoofExposedSurface.Region> bound = bindRegion(roof, tops.regions(), hostMin);
        if (bound.isPresent()) {
            RoofExposedSurface.Region region = bound.get();
            Set<Long> omitHost = RoofHostBinding.omitRoofCells(
                    roof, region, voids, planOrigin, domain);
            Set<Long> omitEmit = RoofCoordinateContract.translatePack2(
                    omitHost, hostMin.x(), hostMin.z());
            Set<Long> supportEmit = RoofCoordinateContract.translatePack2(
                    region.cells(), hostMin.x(), hostMin.z());
            int supportY = hostMin.y() + region.attachBaseY();
            return BindResult.bound(semantic, region, omitEmit, Set.of(), supportEmit, supportY)
                    .withProtection(RoofHostBinding.protection(roof,voids,planOrigin)
                            .translated(hostMin.x(),hostMin.y(),hostMin.z()));
        }

        String explicit = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId");
        if (explicit != null && !explicit.isBlank()) {
            return BindResult.gap(new CapabilityGap("E_ROOF_REGION_AMBIGUOUS",
                    "could not bind explicit flat roof region=" + explicit,
                    "components[].params.roof_region_id", List.of("Use a matching region, pose and elevation")));
        }
        // Unbound flat roofs receive explicit protection only, never a union of
        // geometric holes belonging to unrelated regions/elevations.
        Set<Long> omitHost = voidOpenSkyOmit(roof, host, voids, planOrigin, tops.regions());
        if (voids.isEmpty()) return BindResult.skip();
        Set<Long> omitEmit = RoofCoordinateContract.translatePack2(
                omitHost, hostMin.x(), hostMin.z());
        return BindResult.bound(semantic, null, omitEmit, Set.of(), Set.of(), Integer.MIN_VALUE)
                    .withProtection(RoofHostBinding.protection(roof,voids,planOrigin)
                            .translated(hostMin.x(),hostMin.y(),hostMin.z()));
    }

    /** Open-sky voids for host even when region bind is ambiguous. */
    private static Set<Long> voidOpenSkyOmit(
            Component roof,
            String host,
            ProtectedVoidIndex.Snapshot voids,
            Vec3i planOrigin,
            List<RoofExposedSurface.Region> regions
    ) {
        Vec3i hostMin = RoofCoordinateContract.hostOrigin(host, null);
        int baseY = roof.relativePosition() == null ? 0 : roof.relativePosition().y();
        return RoofHostBinding.protection(roof,voids,planOrigin).skyAtElevation(baseY-hostMin.y());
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

    static void clipProtection(List<BlockPatch> patches, RoofHostBinding.Protection protection) {
        patches.removeIf(p -> p != null && BlockPatch.PLACE.equals(p.action())
                && protection.denies(p.dx(),p.dy(),p.dz()));
    }

    /** Check actual XYZ overhang candidates against the existing foreign host domains.
     * A failed domain/budget is a gap, never evidence of empty space. No write grants. */
    static Optional<CapabilityGap> constrainActualEaves(Component roof, RoofExposedSurface.Region region,
            List<BlockPatch> patches, List<Component> foreign, Map<String,Slot> slots) {
        if (region == null || patches.isEmpty()) return Optional.empty();
        var hostOrigin = RoofCoordinateContract.planOrigin(region.hostId(),null,slots);
        // planOrigin needs the actual host component to resolve its Slot.
        var cached = com.formacraft.common.generation.component.util.CourtyardRoofAudit.getCache(region.hostId());
        if (cached != null && cached.domain() != null) hostOrigin = cached.domain().planOrigin();
        Set<Long> cover = RoofCoordinateContract.translatePack2(region.cells(),hostOrigin.x(),hostOrigin.z());
        record Foreign(MassBooleanComposition.CsgResult domain, Vec3i origin) {}
        List<Foreign> domains = new ArrayList<>();
        for (var mass : foreign) {
            var domain = com.formacraft.common.generation.component.util.SpatialDomainQuery.resolveDomain(mass);
            if (domain == null) return Optional.of(new CapabilityGap("E_ROOF_EAVE_EVIDENCE_INCOMPLETE",
                    "foreign host domain unavailable: " + ComponentPlanTypes.paramIdentity(mass),
                    "components[].host_id",List.of("Repair the foreign host domain before eave construction")));
            domains.add(new Foreign(domain, com.formacraft.common.generation.component.util.SpatialDomainQuery
                    .originPlan(mass,RoofCoordinateContract.slotAnchor(mass,slots))));
        }
        long budget = (long)patches.size()*Math.max(1,domains.size());
        if (budget > 2_000_000L) return Optional.of(new CapabilityGap("E_ROOF_EAVE_BUDGET",
                "actual XYZ eave checks exceed budget: " + budget,"components[]",
                List.of("Reduce roof candidates or foreign host count")));
        patches.removeIf(p -> {
            if (!BlockPatch.PLACE.equals(p.action()) || cover.contains(MassBooleanComposition.pack2(p.dx(),p.dz()))) return false;
            for (var f : domains) if (f.domain().contains(p.dx()-f.origin().x(),p.dy()-f.origin().y(),p.dz()-f.origin().z())) return true;
            return false;
        });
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
            // Raised spires / finials sit well above the host top: support-plane flood
            // finds no seeds and would false-fail the whole authored volume.
            int minY = Integer.MAX_VALUE;
            for (BlockPatch p : shiftedPatches) {
                if (p != null && BlockPatch.PLACE.equals(p.action())) {
                    minY = Math.min(minY, p.dy());
                }
            }
            boolean raisedAboveSupport = supportY != Integer.MIN_VALUE
                    && minY != Integer.MAX_VALUE
                    && minY > supportY + 1;
            if (raisedAboveSupport) {
                AssemblyCompileDiagnostics.addSoftWarning(
                        "ROOF_RAISED_ABOVE_SUPPORT",
                        "roof eave y=" + minY + " above host support y=" + supportY
                                + " — skipped floating hard-fail",
                        roof.componentType(),
                        ComponentPlanTypes.paramIdentity(roof));
            } else {
                return Optional.of(new CapabilityGap(
                        "E_ROOF_FLOATING",
                        "roof has " + report.detachedClusters() + " detached cluster(s)",
                        "components[]",
                        List.of("Ensure roof attaches to host top / support interface")
                ));
            }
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
    @Deprecated
    static Optional<CapabilityGap> prepareAndClip(Component roof, List<BlockPatch> shiftedPatches) {
        if (roof == null || shiftedPatches == null) return Optional.empty();
        String host = RoofHostBinding.hostIdOf(roof);
        if (host.isEmpty()) return Optional.empty();
        Vec3i hostMin = RoofCoordinateContract.hostOrigin(host, null);
        Vec3i planOrigin = RoofCoordinateContract.planOrigin(hostMin, new Vec3i(0, 0, 0));
        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();
        RoofExposedSurface.Extraction tops = RoofExposedSurface.extract(host);
        if (!tops.ok() || tops.regions().isEmpty()) return Optional.empty();
        Optional<RoofExposedSurface.Region> region = bindRegion(roof, tops.regions(), hostMin);
        if (region.isEmpty()) return Optional.empty();
        Set<Long> omitHost = RoofHostBinding.omitRoofCells(
                roof, region.get(), voids, planOrigin, domainOf(host));
        Set<Long> omitEmit = RoofCoordinateContract.translatePack2(
                omitHost, hostMin.x(), hostMin.z());
        clipOpenSky(roof, shiftedPatches, omitEmit);
        return Optional.empty();
    }

    static void logVoxelQuality(Component roof, List<BlockPatch> shiftedPatches) {
        validateQuality(roof, shiftedPatches, null);
    }

    /**
     * Bind requires identity + elevation + projection support.
     * Unique region alone is insufficient when pose/elevation miss.
     * Same-elevation multi-region under one roof AABB unions into a composite
     * seating surface (column tops / fragmented decks) — GEOMETRY, not largest-pick.
     */
    static Optional<RoofExposedSurface.Region> bindRegion(
            Component roof, List<RoofExposedSurface.Region> regions, Vec3i hostMinCorner
    ) {
        if (regions == null || regions.isEmpty()) return Optional.empty();
        Vec3i rp = roof.relativePosition();
        Vec3i local = RoofCoordinateContract.hostLocalOfRoofPose(
                rp == null ? new Vec3i(0, 0, 0) : rp, hostMinCorner);
        int w = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().width());
        int d = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().depth());
        boolean havePose = rp != null;

        String explicit = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId");
        if (explicit != null && !explicit.isBlank()) {
            for (RoofExposedSurface.Region r : regions) {
                if (!explicit.equals(r.regionId())) continue;
                // Explicit id still requires elevation + projection when pose is authored.
                if (havePose) {
                    if (!RoofCoordinateContract.elevationMatches(local.y(), r)) return Optional.empty();
                    if (!RoofCoordinateContract.projectionOverlapsRegion(local.x(), local.z(), w, d, r)) {
                        return Optional.empty();
                    }
                }
                return Optional.of(r);
            }
            return Optional.empty();
        }

        List<RoofExposedSurface.Region> yMatch = new ArrayList<>();
        for (RoofExposedSurface.Region r : regions) {
            if (RoofCoordinateContract.elevationMatches(local.y(), r)) yMatch.add(r);
        }
        List<RoofExposedSurface.Region> candidates =
                new ArrayList<>(yMatch.isEmpty() ? List.of() : yMatch);
        if (candidates.isEmpty()) {
            // No elevation match — refuse unique-region fallback for disjoint roofs.
            return Optional.empty();
        }
        if (havePose && roof.dimensions() != null) {
            List<RoofExposedSurface.Region> proj = new ArrayList<>();
            for (RoofExposedSurface.Region r : candidates) {
                if (RoofCoordinateContract.projectionOverlapsRegion(local.x(), local.z(), w, d, r)) {
                    proj.add(r);
                }
            }
            if (proj.size() == 1) return Optional.of(proj.getFirst());
            if (proj.isEmpty()) return Optional.empty();
            candidates = proj;
        }
        if (candidates.size() == 1) return Optional.of(candidates.getFirst());
        return unionSameElevation(candidates);
    }

    /**
     * Merge same-elevation projected regions into one seating surface.
     * Refuses when elevations differ (true ambiguity across storeys).
     */
    private static Optional<RoofExposedSurface.Region> unionSameElevation(
            List<RoofExposedSurface.Region> candidates
    ) {
        if (candidates == null || candidates.isEmpty()) return Optional.empty();
        int elev = candidates.getFirst().elevationY();
        for (RoofExposedSurface.Region r : candidates) {
            if (r.elevationY() != elev) return Optional.empty();
        }
        LinkedHashSet<Long> cells = new LinkedHashSet<>();
        LinkedHashSet<Long> boundary = new LinkedHashSet<>();
        LinkedHashSet<Long> holes = new LinkedHashSet<>();
        LinkedHashSet<String> openings = new LinkedHashSet<>();
        String host = candidates.getFirst().hostId();
        for (RoofExposedSurface.Region r : candidates) {
            cells.addAll(r.cells());
            boundary.addAll(r.outerBoundary());
            holes.addAll(r.innerHoles());
            openings.addAll(r.protectedOpeningSpaceIds());
        }
        String id = RoofExposedSurface.stableRegionId(host, elev, cells, 0) + "#union"
                + candidates.size();
        return Optional.of(new RoofExposedSurface.Region(
                host, elev, cells, boundary, holes,
                RoofExposedSurface.DesignUse.UNASSIGNED, openings, id));
    }

    private static Component injectParams(
            Component roof,
            RoofExposedSurface.Region region,
            RoofGeometryContract.Resolved resolved,
            Set<Long> omitHostLocal,
            Vec3i hostMinCorner
    ) {
        Map<String, Object> params = new HashMap<>();
        if (roof.params() != null) params.putAll(roof.params());
        params = RoofGeometryContract.effectiveParameters(params,roof.features());
        boolean explicitRegion = ComponentPlanTypes.getParamString(
                roof.params(), "roof_region_id", "region_id", "roofRegionId") != null;
        RoofGeometryContract.OutlineClass outline = RoofGeometryContract.classifyOutline(region.cells());
        boolean injectMask = explicitRegion || outline == RoofGeometryContract.OutlineClass.IRREGULAR;

        params.put("roof_region_id", resolved.roofRegionId());
        params.put("host_id", resolved.hostId());
        if (!params.containsKey("roof_thickness")) {
            com.formacraft.common.generation.design.DesignProvenance.putWithSource(null,params,"roof_thickness",
                    resolved.thickness(),com.formacraft.common.generation.design.DesignParamSource.TECHNICAL_DEFAULT);
        }
        if (!params.containsKey("overhang") && !params.containsKey("eave_overhang")) {
            params.put("overhang", resolved.eaveOverhang());
        }
        if(!params.containsKey("ridge_axis") && RoofGeometryContract.parameterSupport(resolved.type(),"ridge_axis")
                != RoofGeometryContract.ParameterSupport.NOT_APPLICABLE) {
            com.formacraft.common.generation.design.DesignProvenance.putWithSource(null,params,"ridge_axis",
                    resolved.ridgeAlongDepth()?"z":"x",com.formacraft.common.generation.design.DesignParamSource.TECHNICAL_DEFAULT);
        }
        RoofGeometryContract.supplyMissingHeight(params,resolved.rise());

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
        Vec3i local = RoofCoordinateContract.hostLocalOfRoofPose(
                rp == null ? new Vec3i(0, 0, 0) : rp, hostMinCorner);
        int originX = rp == null ? 0 : rp.x();
        int originZ = rp == null ? 0 : rp.z();
        int seatY = rp == null ? resolved.baseElevationY() : rp.y();
        if (!params.containsKey("roof_base_y") && !params.containsKey("roofBaseY") && !params.containsKey("base_y")) {
            params.put("roof_base_y", seatY);
        }

        Dimensions dims = roof.dimensions();
        int width = dims == null ? 1 : Math.max(1, dims.width());
        int depth = dims == null ? 1 : Math.max(1, dims.depth());
        int roofLocalOx = local.x();
        int roofLocalOz = local.z();
        if (injectMask) {
            int regionW = Math.max(1, maxX - minX + 1);
            int regionD = Math.max(1, maxZ - minZ + 1);
            // When authored pose fails to cover AND sits outside the region, seat to region AABB.
            // Never expand a smaller authored rectangle to fill the host — that collapses
            // distinct CROSS/L/T arms into one host AABB (Level-2 capability freeze).
            boolean covers = RoofCoordinateContract.roofPoseCoversRegionAabb(
                    local.x(), local.z(), width, depth, minX, maxX, minZ, maxZ);
            boolean authoredFitsInside = local.x() >= minX && local.z() >= minZ
                    && local.x() + width - 1 <= maxX && local.z() + depth - 1 <= maxZ;
            if (!covers && !authoredFitsInside) {
                Vec3i seatedPlan = RoofCoordinateContract.planOfHostLocal(
                        minX, local.y(), minZ, hostMinCorner);
                originX = seatedPlan.x();
                originZ = seatedPlan.z();
                roofLocalOx = minX;
                roofLocalOz = minZ;
                width = regionW;
                depth = regionD;
                dims = new Dimensions(regionW, regionD,
                        dims == null ? resolved.rise() : Math.max(1, dims.height()));
            } else {
                dims = new Dimensions(width, depth,
                        dims == null ? resolved.rise() : Math.max(1, dims.height()));
            }
            // Roof-local mask clipped to finalized authored/seated AABB — never a larger
            // host rectangle that breaks isRectangularGable / topology gates.
            int finalW = Math.max(1, dims.width());
            int finalD = Math.max(1, dims.depth());
            List<Long> roofLocalMask = new ArrayList<>();
            for (long k : region.cells()) {
                int hx = MassBooleanComposition.unpackX(k);
                int hz = MassBooleanComposition.unpackZ(k);
                int rx = hx - roofLocalOx;
                int rz = hz - roofLocalOz;
                if (rx < 0 || rz < 0 || rx >= finalW || rz >= finalD) continue;
                if (MassBooleanComposition.inPackRange2(rx, rz)) {
                    roofLocalMask.add(MassBooleanComposition.pack2(rx, rz));
                }
            }
            // A3: distinguish ABSENT / VALID_NONEMPTY / VALID_EMPTY.
            // Never omit empty mask (that falls back to full rectangle) and never refill.
            if (roofLocalMask.isEmpty()) {
                params.put("roof_region_mask", List.of());
                params.put("roof_region_mask_status", "VALID_EMPTY");
            } else {
                params.put("roof_region_mask", roofLocalMask);
                params.put("roof_region_mask_status", "VALID_NONEMPTY");
            }
        } else if (dims == null) {
            dims = new Dimensions(1, 1, Math.max(1, resolved.rise()));
        }

        // Opening mask is Roof-local (same frame as generator patches / region_mask).
        Set<Long> omit = omitHostLocal == null ? Set.of() : omitHostLocal;
        Set<Long> roofLocalOpen = RoofCoordinateContract.hostLocalToRoofLocal(
                omit, roofLocalOx, roofLocalOz);
        if (!roofLocalOpen.isEmpty()) {
            params.put("roof_opening_mask", new ArrayList<>(roofLocalOpen));
        }

        Vec3i seated = new Vec3i(originX, seatY, originZ);
        return new Component(roof.componentType(), roof.slotId(), seated, dims, roof.features(), params);
    }

    static final class BindResult {
        final boolean skip;
        final SemanticComponent semantic;
        final RoofExposedSurface.Region region;
        /** Emit-frame pack2 omit (matches RoofGenerator patches before slot shift). */
        final Set<Long> omitPack2;
        /** Emit-frame expected coverage (openings already removed). */
        final Set<Long> localExpectedMask;
        /** Emit-frame host support XZ for quality; empty when unknown. */
        final Set<Long> hostSupportPack2;
        final int supportY;
        final CapabilityGap gap;
        RoofHostBinding.Protection protection = RoofHostBinding.Protection.empty();

        BindResult withProtection(RoofHostBinding.Protection value) {
            protection = value;
            return this;
        }

        private BindResult(
                boolean skip,
                SemanticComponent semantic,
                RoofExposedSurface.Region region,
                Set<Long> omitPack2,
                Set<Long> localExpectedMask,
                Set<Long> hostSupportPack2,
                int supportY,
                CapabilityGap gap
        ) {
            this.skip = skip;
            this.semantic = semantic;
            this.region = region;
            this.omitPack2 = omitPack2 == null ? Set.of() : Set.copyOf(omitPack2);
            this.localExpectedMask = localExpectedMask == null ? Set.of() : Set.copyOf(localExpectedMask);
            this.hostSupportPack2 = hostSupportPack2 == null ? Set.of() : Set.copyOf(hostSupportPack2);
            this.supportY = supportY;
            this.gap = gap;
        }

        static BindResult skip() {
            return new BindResult(true, null, null, Set.of(), Set.of(), Set.of(), Integer.MIN_VALUE, null);
        }

        static BindResult gap(CapabilityGap g) {
            return new BindResult(false, null, null, Set.of(), Set.of(), Set.of(), Integer.MIN_VALUE, g);
        }

        static BindResult bound(
                SemanticComponent s,
                RoofExposedSurface.Region r,
                Set<Long> omitRoofLocal,
                Set<Long> localMask,
                Set<Long> hostSupport,
                int supportY
        ) {
            return new BindResult(false, s, r, omitRoofLocal, localMask, hostSupport, supportY, null);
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

        Set<Long> hostSupportPack2() {
            return hostSupportPack2;
        }

        int supportY() {
            return supportY;
        }

        CapabilityGap gap() {
            return gap;
        }
    }
}
