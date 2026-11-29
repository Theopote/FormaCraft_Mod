package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.CapabilityGap;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Unified roof geometry execution contract (Phase 02.4.1 Task D).
 * Extends existing ROOF component params / {@link RoofTypeKind} — no parallel RoofSpec authority.
 * <p>
 * Provenance priority: HARD_CONSTRAINT → USER_EXPLICIT → AI_PLANNED → GEOMETRY_EXECUTION → STYLE_DEFAULT.
 */
public final class RoofGeometryContract {
    private RoofGeometryContract() {}

    /** Basic foundation types validated in 02.4.1 (not all {@link RoofTypeKind} values). */
    public static final Set<RoofTypeKind> FOUNDATION_TYPES = Set.of(
            RoofTypeKind.FLAT,
            RoofTypeKind.SHED,
            RoofTypeKind.GABLE,
            RoofTypeKind.HIP,
            RoofTypeKind.PYRAMID,
            RoofTypeKind.GAMBREL,
            RoofTypeKind.MANSARD
    );

    public record Resolved(
            RoofTypeKind type,
            String hostId,
            String roofRegionId,
            int baseElevationY,
            boolean ridgeAlongDepth,
            int rise,
            int eaveOverhang,
            int thickness,
            String roofMaterial,
            String ridgeMaterial,
            String eaveMaterial,
            Set<Long> openingMask,
            String supportInterface
    ) {}

    /**
     * Resolve execution params from an existing ROOF component without inventing style overrides
     * for explicit roof_type / dimensions.
     */
    public static Optional<Resolved> resolve(Component roof, RoofExposedSurface.Region region) {
        if (roof == null || roof.params() == null) return Optional.empty();
        Map<String, Object> params = roof.params();
        Optional<RoofTypeKind> typed = RoofTypeCatalog.parseExplicit(
                ComponentParamParsers.stringOrNull(params, "roof_type", "roofType"));
        if (typed.isEmpty()) return Optional.empty();
        RoofTypeKind kind = typed.get();
        String host = ComponentParamParsers.stringOrNull(params, "host_id", "hostId");
        if (host == null || host.isBlank()) {
            host = region == null ? "" : region.hostId();
        }
        // Explicit roof_base_y wins; else seat on host top solid (FlatRoof attachment plane).
        Integer explicitBase = ComponentParamParsers.intOrNull(params, "roof_base_y", "roofBaseY", "base_y");
        int baseY;
        if (explicitBase != null) {
            baseY = explicitBase;
        } else if (region != null) {
            baseY = region.attachBaseY();
        } else {
            baseY = 0;
        }
        int width = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().width());
        int depth = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().depth());
        int dimH = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        int rise;
        try {
            rise = kind == RoofTypeKind.FLAT ? Math.max(1, ComponentParamParsers.intParam(
                    params, 1, "roof_thickness", "thickness", "roof_height"))
                    : RoofPitchGeometry.resolveRise(width, depth, dimH, params);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        boolean alongDepth = resolveRidgeAlongDepth(params, width, depth);
        int overhang = Math.max(0, ComponentParamParsers.intParam(
                params, 0, "eave_overhang", "overhang", "eaveOverhang"));
        int thickness = Math.max(1, ComponentParamParsers.intParam(
                params, 1, "roof_thickness", "thickness"));
        String roofMat = ComponentParamParsers.stringOrNull(params, "roof_block", "roof", "material");
        String ridgeMat = ComponentParamParsers.stringOrNull(params, "ridge_block", "ridge_material");
        String eaveMat = ComponentParamParsers.stringOrNull(params, "eave_block", "eave_material");
        // openingMask = real openings only (inner holes / omit set), never the whole region.
        Set<Long> openings = region != null && !region.innerHoles().isEmpty()
                ? Set.copyOf(region.innerHoles())
                : Set.of();
        String support = ComponentParamParsers.stringOrNull(params, "support_interface", "support");
        String regionId = ComponentParamParsers.stringOrNull(params, "roof_region_id", "region_id");
        if (regionId == null || regionId.isBlank()) {
            regionId = region != null && !region.regionId().isEmpty()
                    ? region.regionId()
                    : host + "#y" + (region == null ? baseY : region.elevationY());
        }
        return Optional.of(new Resolved(
                kind, host, regionId, baseY, alongDepth, rise, overhang, thickness,
                roofMat == null ? "" : roofMat,
                ridgeMat == null ? "" : ridgeMat,
                eaveMat == null ? "" : eaveMat,
                openings,
                support == null ? "" : support
        ));
    }

    /**
     * Gap when type×outline is unsupported. Preserves existing L-hip / L-mansard / hex pyramid.
     * Traditional / specialty types outside the foundation set are not rejected here
     * (they keep their existing RoofGenerator paths).
     */
    public static Optional<CapabilityGap> unsupportedFootprintGap(
            RoofTypeKind type, boolean rectilinear
    ) {
        return unsupportedFootprintGap(type, rectilinear ? OutlineClass.RECT : OutlineClass.IRREGULAR);
    }

    public static Optional<CapabilityGap> unsupportedFootprintGap(
            RoofTypeKind type, OutlineClass outline
    ) {
        if (type == null) return Optional.empty();
        OutlineClass o = outline == null ? OutlineClass.IRREGULAR : outline;
        // Flat + any outline; L-shape uses existing RoofGenerator footprint-mask paths.
        if (type == RoofTypeKind.FLAT || o == OutlineClass.RECT || o == OutlineClass.L_SHAPE) {
            return Optional.empty();
        }
        if (o == OutlineClass.HEXAGON
                && (type == RoofTypeKind.PYRAMID || type == RoofTypeKind.CONE || type == RoofTypeKind.HIP
                || type == RoofTypeKind.DOME || type == RoofTypeKind.FLAT)) {
            return Optional.empty();
        }
        // Specialty / traditional types keep existing generator paths.
        if (!FOUNDATION_TYPES.contains(type)) return Optional.empty();
        // True irregular without a specialty path → capability gap (not silent reshape).
        return Optional.of(new CapabilityGap(
                "E_ROOF_FOOTPRINT_UNSUPPORTED",
                "roof type " + type + " does not support outline " + o,
                "components[].params.roof_type|host footprint",
                List.of("Use flat roof on irregular tops", "Or simplify host mass / use supported specialty path")
        ));
    }

    /** {@code cells} must be pack2 XZ keys (see {@link RoofExposedSurface} encoding). */
    public static boolean isRectilinear(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return true;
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
        int expect = (maxX - minX + 1) * (maxZ - minZ + 1);
        if (cells.size() != expect) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!cells.contains(MassBooleanComposition.pack2(x, z))) return false;
            }
        }
        return true;
    }

    /** Outline class for type×footprint support matrix. */
    public enum OutlineClass {
        RECT,
        L_SHAPE,
        HEXAGON,
        IRREGULAR
    }

    public static OutlineClass classifyOutline(Set<Long> pack2Cells) {
        if (pack2Cells == null || pack2Cells.isEmpty()) return OutlineClass.RECT;
        if (isRectilinear(pack2Cells)) return OutlineClass.RECT;
        if (looksLikeL(pack2Cells)) return OutlineClass.L_SHAPE;
        if (looksLikeRegularHex(pack2Cells)) return OutlineClass.HEXAGON;
        return OutlineClass.IRREGULAR;
    }

    private static boolean looksLikeL(Set<Long> cells) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        int aabb = (maxX - minX + 1) * (maxZ - minZ + 1);
        if (cells.size() >= aabb || cells.size() < aabb / 3) return false;
        // Missing corner rectangle → L-like (single missing AABB quadrant majority).
        int missing = aabb - cells.size();
        return missing > 0 && missing < aabb / 2;
    }

    private static boolean looksLikeRegularHex(Set<Long> cells) {
        // Coarse: near-circular occupancy with 6-ish extent equality; RoofGenerator hex path
        // already validates; matrix only needs to avoid false IRREGULAR rejects.
        if (cells.size() < 7) return false;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        if (Math.abs(w - d) > 1) return false;
        double fill = cells.size() / (double) (w * d);
        return fill > 0.55 && fill < 0.95;
    }

    private static boolean resolveRidgeAlongDepth(Map<String, Object> params, int width, int depth) {
        // Align with RoofGenerator.resolveGableAlongDepth keys (ridge_axis / ridgeAxis).
        String axis = ComponentParamParsers.stringOrNull(params, "ridge_axis", "ridgeAxis");
        if (axis != null) {
            String a = axis.trim().toLowerCase(Locale.ROOT);
            return switch (a) {
                case "x", "east_west", "east-west", "ew" -> false;
                case "z", "north_south", "north-south", "ns" -> true;
                case "long", "long_side" -> width >= depth;
                default -> depth >= width;
            };
        }
        String dir = ComponentParamParsers.stringOrNull(params, "ridge_direction", "ridge_dir", "gable_axis");
        if (dir != null) {
            String s = dir.toLowerCase(Locale.ROOT);
            if (s.contains("x") || s.contains("east") || s.contains("west") || s.contains("width")) {
                return false;
            }
            if (s.contains("z") || s.contains("north") || s.contains("south") || s.contains("depth")) {
                return true;
            }
        }
        return depth >= width;
    }
}
