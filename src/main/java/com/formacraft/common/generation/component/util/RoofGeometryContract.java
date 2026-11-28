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
        int baseY = region != null ? region.elevationY()
                : ComponentParamParsers.intParam(params, 0, "roof_base_y", "roofBaseY", "base_y");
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
        Set<Long> openings = Set.of();
        if (region != null && !region.protectedOpeningSpaceIds().isEmpty()) {
            openings = !region.innerHoles().isEmpty()
                    ? Set.copyOf(region.innerHoles())
                    : Set.copyOf(region.cells());
        }
        String support = ComponentParamParsers.stringOrNull(params, "support_interface", "support");
        String regionId = ComponentParamParsers.stringOrNull(params, "roof_region_id", "region_id");
        if (regionId == null || regionId.isBlank()) {
            regionId = host + "#y" + baseY;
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

    /** Gap when a foundation type cannot execute on a non-rectilinear footprint. */
    public static Optional<CapabilityGap> unsupportedFootprintGap(
            RoofTypeKind type, boolean rectilinear
    ) {
        if (!FOUNDATION_TYPES.contains(type)) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_TYPE_UNSUPPORTED",
                    "roof type " + type + " is outside Phase 02.4.1 foundation set",
                    "components[].params.roof_type",
                    List.of("Use flat|shed|gable|hip|pyramid|gambrel", "Or wait for Phase 02.4.3+")
            ));
        }
        if (rectilinear || type == RoofTypeKind.FLAT) return Optional.empty();
        return Optional.of(new CapabilityGap(
                "E_ROOF_FOOTPRINT_UNSUPPORTED",
                "roof type " + type + " requires rectilinear top region; irregular footprint is a capability gap",
                "components[].params.roof_type|host footprint",
                List.of("Use flat roof on irregular tops", "Or simplify host mass to a rectangle")
        ));
    }

    public static boolean isRectilinear(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return true;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int y = MassBooleanComposition.unpack3Y(cells.iterator().next());
        for (long k : cells) {
            int x = MassBooleanComposition.unpack3X(k);
            int z = MassBooleanComposition.unpack3Z(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        int expect = (maxX - minX + 1) * (maxZ - minZ + 1);
        if (cells.size() != expect) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!cells.contains(MassBooleanComposition.pack3(x, y, z))) return false;
            }
        }
        return true;
    }

    private static boolean resolveRidgeAlongDepth(Map<String, Object> params, int width, int depth) {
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
