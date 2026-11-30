package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Unified roof surface query view for spatial relations (Phase 02.4.2.1 / 02.4.2.2-A).
 * <p>
 * Extends existing ROOF component + {@link RoofExposedSurface.Region} facts —
 * does not invent a parallel RoofSpec authority. Classification: GEOMETRY.
 * <p>
 * Prefer {@link #fromEmittedPatches} (Plan-space, real RoofGenerator output) over
 * {@link #fromComponent} (parameter derivation with empty heights).
 */
public final class RoofSurfaceQuery {
    private RoofSurfaceQuery() {}

    /** HARD_CONSTRAINT — refuse pathological mask allocation. */
    public static final int MAX_MASK_CELLS = 250_000;
    public static final int MAX_EXPAND_WORK = 2_000_000;

    /**
     * @param footprintMask      core plan footprint (Plan-space pack2)
     * @param eaveFootprint      footprint expanded by eave overhang (Plan-space pack2)
     * @param openingProjection  protected / open-to-sky XZ (Plan-space pack2)
     * @param surfaceHeightByXz  discrete column max Y (Plan pack2 → height); empty if unknown
     * @param surfaceMinYByXz    discrete column min PLACE Y (thickness floor); empty if unknown
     * @param attachmentY        host attach plane Y in Plan frame
     * @param ridgeAlongDepth    ridge parallel to depth (Z) when true
     * @param thickness          roof thickness in blocks
     * @param designRise         continuous design rise (may exceed discrete voxel height)
     * @param authoritative      true when captured from real emit patches
     */
    public record Surface(
            String roofId,
            String hostId,
            String regionId,
            Set<Long> footprintMask,
            Set<Long> eaveFootprint,
            Set<Long> openingProjection,
            Map<Long, Integer> surfaceHeightByXz,
            Map<Long, Integer> surfaceMinYByXz,
            int attachmentY,
            boolean ridgeAlongDepth,
            int thickness,
            int designRise,
            int minX,
            int maxX,
            int minZ,
            int maxZ,
            boolean authoritative
    ) {
        public Surface {
            roofId = roofId == null ? "" : roofId.trim();
            hostId = hostId == null ? "" : hostId.trim();
            regionId = regionId == null ? "" : regionId.trim();
            footprintMask = footprintMask == null ? Set.of() : Set.copyOf(footprintMask);
            eaveFootprint = eaveFootprint == null ? Set.of() : Set.copyOf(eaveFootprint);
            openingProjection = openingProjection == null ? Set.of() : Set.copyOf(openingProjection);
            surfaceHeightByXz = surfaceHeightByXz == null ? Map.of() : Map.copyOf(surfaceHeightByXz);
            surfaceMinYByXz = surfaceMinYByXz == null ? Map.of() : Map.copyOf(surfaceMinYByXz);
        }

        /** Compat constructor — empty min-Y map, non-authoritative. */
        public Surface(
                String roofId,
                String hostId,
                String regionId,
                Set<Long> footprintMask,
                Set<Long> eaveFootprint,
                Set<Long> openingProjection,
                Map<Long, Integer> surfaceHeightByXz,
                int attachmentY,
                boolean ridgeAlongDepth,
                int thickness,
                int designRise,
                int minX,
                int maxX,
                int minZ,
                int maxZ
        ) {
            this(roofId, hostId, regionId, footprintMask, eaveFootprint, openingProjection,
                    surfaceHeightByXz, Map.of(), attachmentY, ridgeAlongDepth, thickness, designRise,
                    minX, maxX, minZ, maxZ, false);
        }

        public boolean isEmpty() {
            return footprintMask.isEmpty() && eaveFootprint.isEmpty() && surfaceHeightByXz.isEmpty();
        }

        public boolean hasHeights() {
            return !surfaceHeightByXz.isEmpty();
        }

        /**
         * AABB broad-phase in Plan-space XZ, including face/corner adjacency
         * (half-open footprints that share an edge still pass).
         */
        public boolean aabbTouches(Surface other) {
            if (other == null || isEmpty() || other.isEmpty()) return false;
            return minX <= other.maxX + 1 && maxX + 1 >= other.minX
                    && minZ <= other.maxZ + 1 && maxZ + 1 >= other.minZ;
        }

        public Integer heightAt(long pack2) {
            return surfaceHeightByXz.get(pack2);
        }

        public Integer minYAt(long pack2) {
            return surfaceMinYByXz.get(pack2);
        }
    }

    /**
     * Build a surface from an authored ROOF component pose (emit-frame before slot shift).
     * Uses dimensions + optional {@code roof_region_mask} / {@code roof_opening_mask}.
     * Heights remain empty — prefer {@link #fromEmittedPatches} in production.
     */
    public static Surface fromComponent(Component roof) {
        if (roof == null || roof.relativePosition() == null || roof.dimensions() == null) {
            return empty("", "", "");
        }
        String id = param(roof, "component_id", "componentId");
        String host = param(roof, "host_id", "hostId");
        String region = param(roof, "roof_region_id", "region_id");
        Vec3i rp = roof.relativePosition();
        Dimensions d = roof.dimensions();
        int w = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        int overhang = Math.max(0, intParam(roof, 0, "eave_overhang", "overhang", "eaveOverhang"));
        int thickness = Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int rise = Math.max(1, d.height());
        boolean alongDepth = ridgeAlongDepth(roof.params(), w, depth);

        Set<Long> core = explicitMask(roof, "roof_region_mask");
        if (core.isEmpty()) {
            core = rectPack2(rp.x(), rp.z(), w, depth);
        } else {
            core = RoofCoordinateContract.translatePack2(core, rp.x(), rp.z());
        }
        if (core == null) {
            return budgetExceededSurface(id, host, region);
        }
        Set<Long> openings = explicitMask(roof, "roof_opening_mask");
        if (!openings.isEmpty()) {
            openings = RoofCoordinateContract.translatePack2(openings, rp.x(), rp.z());
        }
        Set<Long> eave = expandOverhang(core, overhang);
        if (eave == null) {
            return budgetExceededSurface(id, host, region);
        }
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        return new Surface(
                id, host, region, core, eave, openings, Map.of(), Map.of(),
                rp.y(), alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3], false);
    }

    /**
     * Authoritative Plan-space surface from real RoofGenerator (post-trim) patches.
     * Does not re-derive slope heights — reads occupied PLACE columns.
     *
     * @param planSpacePatches patches already shifted by slot anchor (Plan frame)
     * @param corePlan         bound/expected core footprint in Plan pack2 (optional)
     * @param openingPlan      openings already clipped, Plan pack2
     * @param attachmentYPlan  attach elevation in Plan Y
     */
    public static Surface fromEmittedPatches(
            Component roof,
            List<BlockPatch> planSpacePatches,
            Set<Long> corePlan,
            Set<Long> openingPlan,
            int attachmentYPlan
    ) {
        long t0 = System.nanoTime();
        try {
            return fromEmittedPatchesTimed(roof, planSpacePatches, corePlan, openingPlan, attachmentYPlan);
        } finally {
            if (RoofSurfaceRegistry.isActive()) {
                RoofSurfaceRegistry.stats().captureNanos += System.nanoTime() - t0;
            }
        }
    }

    private static Surface fromEmittedPatchesTimed(
            Component roof,
            List<BlockPatch> planSpacePatches,
            Set<Long> corePlan,
            Set<Long> openingPlan,
            int attachmentYPlan
    ) {
        String id = roof == null ? "" : param(roof, "component_id", "componentId");
        String host = roof == null ? "" : param(roof, "host_id", "hostId");
        String region = roof == null ? "" : param(roof, "roof_region_id", "region_id");
        int overhang = roof == null ? 0 : Math.max(0, intParam(roof, 0, "eave_overhang", "overhang", "eaveOverhang"));
        int thickness = roof == null ? 1 : Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int w = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().width());
        int depth = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().depth());
        int rise = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        if (roof != null && roof.params() != null) {
            try {
                rise = Math.max(rise, RoofPitchGeometry.resolveRise(w, depth, rise, roof.params()));
            } catch (RuntimeException ignored) {
                // keep dimension height
            }
        }
        boolean alongDepth = roof != null && ridgeAlongDepth(roof.params(), w, depth);

        Map<Long, Integer> maxY = new LinkedHashMap<>();
        Map<Long, Integer> minY = new LinkedHashMap<>();
        LinkedHashSet<Long> occupiedXz = new LinkedHashSet<>();
        if (planSpacePatches != null) {
            for (BlockPatch patch : planSpacePatches) {
                if (!GeneratedSurfaceCapture.occupied(patch)) continue;
                if (!MassBooleanComposition.inPackRange2(patch.dx(), patch.dz())) continue;
                long xz = MassBooleanComposition.pack2(patch.dx(), patch.dz());
                occupiedXz.add(xz);
                maxY.merge(xz, patch.dy(), Math::max);
                minY.merge(xz, patch.dy(), Math::min);
            }
        }

        Set<Long> core;
        if (corePlan != null && !corePlan.isEmpty()) {
            core = Set.copyOf(corePlan);
        } else if (!occupiedXz.isEmpty()) {
            core = Set.copyOf(occupiedXz);
        } else if (roof != null) {
            Surface fallback = fromComponent(roof);
            return new Surface(
                    fallback.roofId(), fallback.hostId(), fallback.regionId(),
                    fallback.footprintMask(), fallback.eaveFootprint(), fallback.openingProjection(),
                    Map.of(), Map.of(),
                    attachmentYPlan != Integer.MIN_VALUE ? attachmentYPlan : fallback.attachmentY(),
                    fallback.ridgeAlongDepth(), fallback.thickness(), fallback.designRise(),
                    fallback.minX(), fallback.maxX(), fallback.minZ(), fallback.maxZ(),
                    false);
        } else {
            return empty(id, host, region);
        }

        Set<Long> eave = expandOverhang(core, overhang);
        if (eave == null) {
            return budgetExceededSurface(id, host, region);
        }
        // Actual eaves include any occupied columns beyond core (trimmed overhang residual).
        if (!occupiedXz.isEmpty()) {
            LinkedHashSet<Long> merged = new LinkedHashSet<>(eave);
            merged.addAll(occupiedXz);
            eave = merged;
        }
        Set<Long> openings = openingPlan == null ? Set.of() : Set.copyOf(openingPlan);
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        int attach = attachmentYPlan == Integer.MIN_VALUE
                ? (roof != null && roof.relativePosition() != null ? roof.relativePosition().y() : 0)
                : attachmentYPlan;
        return new Surface(
                id, host, region, core, eave, openings,
                maxY, minY,
                attach, alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3],
                !maxY.isEmpty());
    }

    /**
     * Build from a bound top region (host-local cells) + emit-frame host origin.
     */
    public static Surface fromRegion(
            Component roof,
            RoofExposedSurface.Region region,
            Vec3i hostMinCorner,
            Set<Long> openingHostLocal
    ) {
        if (region == null) return fromComponent(roof);
        Vec3i hostMin = hostMinCorner == null ? new Vec3i(0, 0, 0) : hostMinCorner;
        Set<Long> core = RoofCoordinateContract.translatePack2(
                region.cells(), hostMin.x(), hostMin.z());
        Set<Long> openings = RoofCoordinateContract.translatePack2(
                openingHostLocal == null ? Set.of() : openingHostLocal,
                hostMin.x(), hostMin.z());
        int overhang = roof == null ? 0 : Math.max(0, intParam(roof, 0, "eave_overhang", "overhang"));
        int thickness = roof == null ? 1 : Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int rise = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        boolean alongDepth = roof != null && ridgeAlongDepth(
                roof.params(),
                roof.dimensions() == null ? 1 : roof.dimensions().width(),
                roof.dimensions() == null ? 1 : roof.dimensions().depth());
        Set<Long> eave = expandOverhang(core, overhang);
        if (eave == null) {
            String id = roof == null ? "" : param(roof, "component_id", "componentId");
            return budgetExceededSurface(id, region.hostId(), region.regionId());
        }
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        String id = roof == null ? "" : param(roof, "component_id", "componentId");
        return new Surface(
                id,
                region.hostId(),
                region.regionId(),
                core,
                eave,
                openings,
                Map.of(),
                Map.of(),
                hostMin.y() + region.attachBaseY(),
                alongDepth,
                thickness,
                rise,
                b[0], b[1], b[2], b[3],
                false);
    }

    public static Surface empty(String roofId, String hostId, String regionId) {
        return new Surface(roofId, hostId, regionId, Set.of(), Set.of(), Set.of(), Map.of(), Map.of(),
                0, false, 1, 1, 0, -1, 0, -1, false);
    }

    /** Marker surface when mask work exceeds budget — callers treat as incomplete. */
    public static Surface budgetExceededSurface(String roofId, String hostId, String regionId) {
        return new Surface(roofId, hostId, regionId, Set.of(), Set.of(), Set.of(), Map.of(), Map.of(),
                0, false, 1, 1, 0, -1, 0, -1, false);
    }

    /**
     * @return null when area exceeds {@link #MAX_MASK_CELLS}
     */
    static Set<Long> rectPack2(int ox, int oz, int w, int d) {
        long area = (long) Math.max(0, w) * (long) Math.max(0, d);
        if (area > MAX_MASK_CELLS) return null;
        LinkedHashSet<Long> out = new LinkedHashSet<>((int) Math.min(area, Integer.MAX_VALUE));
        for (int x = ox; x < ox + w; x++) {
            for (int z = oz; z < oz + d; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    out.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        return out;
    }

    /**
     * @return null when expand work exceeds {@link #MAX_EXPAND_WORK}
     */
    static Set<Long> expandOverhang(Set<Long> core, int overhang) {
        if (core == null || core.isEmpty() || overhang <= 0) {
            return core == null ? Set.of() : Set.copyOf(core);
        }
        long work = (long) core.size() * (2L * overhang + 1) * (2L * overhang + 1);
        if (work > MAX_EXPAND_WORK || core.size() > MAX_MASK_CELLS) return null;
        LinkedHashSet<Long> out = new LinkedHashSet<>(core);
        for (long k : core) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int dx = -overhang; dx <= overhang; dx++) {
                for (int dz = -overhang; dz <= overhang; dz++) {
                    int nx = x + dx;
                    int nz = z + dz;
                    if (MassBooleanComposition.inPackRange2(nx, nz)) {
                        out.add(MassBooleanComposition.pack2(nx, nz));
                    }
                }
            }
        }
        if (out.size() > MAX_MASK_CELLS) return null;
        return out;
    }

    private static int[] aabbOf(Set<Long> cells) {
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
        if (minX == Integer.MAX_VALUE) return new int[]{0, -1, 0, -1};
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static Set<Long> explicitMask(Component roof, String key) {
        if (roof == null || roof.params() == null) return Set.of();
        Object raw = roof.params().get(key);
        if (!(raw instanceof java.util.Collection<?> col) || col.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (Object o : col) {
            if (o instanceof Number n) out.add(n.longValue());
        }
        return out;
    }

    private static boolean ridgeAlongDepth(Map<String, Object> params, int width, int depth) {
        if (params == null) return depth >= width;
        Object raw = params.get("ridge_axis");
        if (raw == null) raw = params.get("ridgeAxis");
        if (raw != null) {
            String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
            if ("z".equals(s) || "depth".equals(s) || "long".equals(s) && depth >= width) return true;
            if ("x".equals(s) || "width".equals(s)) return false;
            if ("long".equals(s)) return depth >= width;
            if ("short".equals(s)) return depth < width;
        }
        return depth >= width;
    }

    private static String param(Component c, String... keys) {
        if (c == null || c.params() == null) return "";
        for (String k : keys) {
            Object v = c.params().get(k);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v).trim();
        }
        return "";
    }

    private static int intParam(Component c, int fallback, String... keys) {
        if (c == null || c.params() == null) return fallback;
        for (String k : keys) {
            Object v = c.params().get(k);
            if (v instanceof Number n) return n.intValue();
            if (v != null) {
                try {
                    return Integer.parseInt(String.valueOf(v).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return fallback;
    }
}
