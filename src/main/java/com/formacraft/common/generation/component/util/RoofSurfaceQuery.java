package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Unified roof surface query view for spatial relations (Phase 02.4.2.1 Task C).
 * <p>
 * Extends existing ROOF component + {@link RoofExposedSurface.Region} facts —
 * does not invent a parallel RoofSpec authority. Classification: GEOMETRY.
 * <p>
 * Distinguishes continuous design slope hints from discrete Minecraft block heights.
 */
public final class RoofSurfaceQuery {
    private RoofSurfaceQuery() {}

    /**
     * @param footprintMask      core plan footprint (emit-frame pack2)
     * @param eaveFootprint      footprint expanded by eave overhang (emit-frame pack2)
     * @param openingProjection  protected / open-to-sky XZ (emit-frame pack2)
     * @param surfaceHeightByXz  discrete column max Y (emit-frame pack2 → height); empty if unknown
     * @param attachmentY        host attach plane Y in emit frame
     * @param ridgeAlongDepth    ridge parallel to depth (Z) when true
     * @param thickness          roof thickness in blocks
     * @param designRise         continuous design rise (may exceed discrete voxel height)
     */
    public record Surface(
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
        public Surface {
            roofId = roofId == null ? "" : roofId.trim();
            hostId = hostId == null ? "" : hostId.trim();
            regionId = regionId == null ? "" : regionId.trim();
            footprintMask = footprintMask == null ? Set.of() : Set.copyOf(footprintMask);
            eaveFootprint = eaveFootprint == null ? Set.of() : Set.copyOf(eaveFootprint);
            openingProjection = openingProjection == null ? Set.of() : Set.copyOf(openingProjection);
            surfaceHeightByXz = surfaceHeightByXz == null ? Map.of() : Map.copyOf(surfaceHeightByXz);
        }

        public boolean isEmpty() {
            return footprintMask.isEmpty() && eaveFootprint.isEmpty();
        }

        /**
         * AABB broad-phase in emit-frame XZ, including face/corner adjacency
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
    }

    /**
     * Build a surface from an authored ROOF component pose (emit-frame before slot shift).
     * Uses dimensions + optional {@code roof_region_mask} / {@code roof_opening_mask}.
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
            // Mask is AABB-local; translate to emit frame at relativePosition.
            core = RoofCoordinateContract.translatePack2(core, rp.x(), rp.z());
        }
        Set<Long> openings = explicitMask(roof, "roof_opening_mask");
        if (!openings.isEmpty()) {
            openings = RoofCoordinateContract.translatePack2(openings, rp.x(), rp.z());
        }
        Set<Long> eave = expandOverhang(core, overhang);
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        return new Surface(
                id, host, region, core, eave, openings, Map.of(),
                rp.y(), alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3]);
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
                hostMin.y() + region.attachBaseY(),
                alongDepth,
                thickness,
                rise,
                b[0], b[1], b[2], b[3]);
    }

    public static Surface empty(String roofId, String hostId, String regionId) {
        return new Surface(roofId, hostId, regionId, Set.of(), Set.of(), Set.of(), Map.of(),
                0, false, 1, 1, 0, -1, 0, -1);
    }

    private static Set<Long> rectPack2(int ox, int oz, int w, int d) {
        LinkedHashSet<Long> out = new LinkedHashSet<>(w * d);
        for (int x = ox; x < ox + w; x++) {
            for (int z = oz; z < oz + d; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    out.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        return out;
    }

    private static Set<Long> expandOverhang(Set<Long> core, int overhang) {
        if (core == null || core.isEmpty() || overhang <= 0) {
            return core == null ? Set.of() : Set.copyOf(core);
        }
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
