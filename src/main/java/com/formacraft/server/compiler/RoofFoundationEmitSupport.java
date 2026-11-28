package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofExposedSurface;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
import com.formacraft.common.generation.component.util.RoofHostBinding;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.generation.component.util.RoofVoxelQuality;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Phase 02.4.1 — production wiring for roof foundation APIs (Task C–G).
 * Keeps roof emit on the existing ROOF component path without a parallel generator.
 */
final class RoofFoundationEmitSupport {
    private RoofFoundationEmitSupport() {}

    /**
     * Apply foundation checks and OPEN_TO_SKY omit before roof patches commit.
     * Hard gaps are limited to host mismatch and foundation-type irregular footprints
     * when a usable top region exists; traditional / deferred types stay soft.
     */
    static Optional<CapabilityGap> prepareAndClip(Component roof, List<BlockPatch> shiftedPatches) {
        if (roof == null || shiftedPatches == null) return Optional.empty();
        String host = RoofHostBinding.hostIdOf(roof);
        if (host.isEmpty()) return Optional.empty();

        ProtectedVoidIndex.Snapshot voids = ProtectedVoidIndex.isActive()
                ? ProtectedVoidIndex.snapshot()
                : ProtectedVoidIndex.Snapshot.empty();

        RoofExposedSurface.Extraction tops = RoofExposedSurface.extract(host);
        // Domain may be absent for legacy / non-CSG hosts — soft skip hard gates.
        if (!tops.ok()) {
            FormacraftMod.LOGGER.debug(
                    "RoofFoundationEmitSupport: skip hard foundation gate host={} status={}",
                    host, tops.domainStatus());
            return Optional.empty();
        }

        RoofExposedSurface.Region primary = pickPrimary(tops.regions());
        if (primary != null) {
            Optional<CapabilityGap> hostGap = RoofHostBinding.foreignHostGap(roof, primary.hostId());
            if (hostGap.isPresent()) return hostGap;
        }

        var resolved = RoofGeometryContract.resolve(roof, primary);
        if (resolved.isPresent()) {
            RoofTypeKind type = resolved.get().type();
            if (RoofGeometryContract.FOUNDATION_TYPES.contains(type) && primary != null) {
                boolean rect = RoofGeometryContract.isRectilinear(primary.cells());
                Optional<CapabilityGap> fp = RoofGeometryContract.unsupportedFootprintGap(type, rect);
                if (fp.isPresent()) return fp;
            }
        }

        if (primary != null && !voids.isEmpty()) {
            Set<Long> omit = RoofHostBinding.omitRoofCells(primary, voids);
            if (!omit.isEmpty()) {
                int before = shiftedPatches.size();
                shiftedPatches.removeIf(p -> {
                    if (p == null || !BlockPatch.PLACE.equals(p.action())) return false;
                    if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) return false;
                    long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
                    return omit.contains(key);
                });
                if (before != shiftedPatches.size()) {
                    AssemblyCompileDiagnostics.addSoftWarning("ROOF_OPEN_TO_SKY_CLIPPED",
                            "屋顶已避让 OPEN_TO_SKY / 天井开口，跳过 "
                                    + (before - shiftedPatches.size()) + " 条操作",
                            roof.componentType(), ComponentPlanTypes.paramIdentity(roof));
                }
            }
        }
        return Optional.empty();
    }

    static void logVoxelQuality(Component roof, List<BlockPatch> shiftedPatches) {
        if (roof == null || shiftedPatches == null || shiftedPatches.isEmpty()) return;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        boolean any = false;
        for (BlockPatch p : shiftedPatches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            any = true;
            minX = Math.min(minX, p.dx());
            maxX = Math.max(maxX, p.dx());
            minZ = Math.min(minZ, p.dz());
            maxZ = Math.max(maxZ, p.dz());
        }
        if (!any) return;
        RoofVoxelQuality.Report report = RoofVoxelQuality.inspect(shiftedPatches, minX, maxX, minZ, maxZ);
        FormacraftMod.LOGGER.debug(
                "RoofFoundationEmitSupport: id={} places={} floating={} holes={} sym={}",
                ComponentPlanTypes.paramIdentity(roof),
                report.placeCount(), report.floatingCells(), report.holeSuspects(), report.symmetricXz());
    }

    private static RoofExposedSurface.Region pickPrimary(List<RoofExposedSurface.Region> regions) {
        if (regions == null || regions.isEmpty()) return null;
        RoofExposedSurface.Region best = regions.getFirst();
        for (RoofExposedSurface.Region r : regions) {
            if (r.elevationY() > best.elevationY()
                    || (r.elevationY() == best.elevationY() && r.cellCount() > best.cellCount())) {
                best = r;
            }
        }
        return best;
    }
}
