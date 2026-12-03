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
        Map<String, Object> params = canonicalThicknessParams(roof.params());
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
        // Opening authority lives in RoofHostBinding.omitRoofCells — do not re-copy innerHoles
        // here (COVERED_ATRIUM / setback holes would be re-omitted after being allowed).
        Set<Long> openings = Set.of();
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

    /** Presence is not author intent when the existing value is a technical default. */
    public static boolean hasAuthoredThickness(Map<String,Object> params) {
        params = canonicalThicknessParams(params);
        if (!params.containsKey("roof_thickness")) return false;
        Object sources=params.get("design_sources");
        Object raw=sources instanceof Map<?,?> m ? m.get("roof_thickness") : null;
        return com.formacraft.common.generation.design.DesignParamSource.parse(raw == null ? null : raw.toString())
                != com.formacraft.common.generation.design.DesignParamSource.TECHNICAL_DEFAULT;
    }

    /** FORMAT_REPAIR: keep the value and provenance of the selected spelling.
     * An authored alias beats a technical canonical default; authored canonical wins ties. */
    public static Map<String,Object> canonicalThicknessParams(Map<String,Object> params) {
        Map<String,Object> result = new java.util.HashMap<>();
        if (params == null) return result;
        result.putAll(params);
        Map<String,Object> sources = new java.util.HashMap<>();
        if (params.get("design_sources") instanceof Map<?,?> raw)
            raw.forEach((k,v) -> sources.put(String.valueOf(k),v));
        boolean canonicalDefault = "TECHNICAL_DEFAULT".equalsIgnoreCase(String.valueOf(sources.get("roof_thickness")));
        boolean aliasDefault = "TECHNICAL_DEFAULT".equalsIgnoreCase(String.valueOf(sources.get("thickness")));
        if (params.containsKey("thickness") && (!params.containsKey("roof_thickness") || (canonicalDefault && !aliasDefault))) {
            result.put("roof_thickness",params.get("thickness"));
            if (sources.containsKey("thickness")) sources.put("roof_thickness",sources.get("thickness"));
            else sources.remove("roof_thickness");
            result.put("design_sources",sources);
        }
        return result;
    }

    /**
     * Capability of a foundation type × outline pair.
     * <ul>
     *   <li>{@link FootprintCapability#NATIVE} — dedicated outline algorithm verified</li>
     *   <li>{@link FootprintCapability#MASKED} — rect algorithm + footprint mask is correct</li>
     *   <li>{@link FootprintCapability#COMPOSITE_REQUIRED} — needs multi-roof junction (02.4.2+)</li>
     *   <li>{@link FootprintCapability#UNSUPPORTED} — cannot execute correctly yet</li>
     * </ul>
     */
    public enum FootprintCapability {
        NATIVE,
        MASKED,
        COMPOSITE_REQUIRED,
        UNSUPPORTED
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
        FootprintCapability cap = footprintCapability(type, outline);
        if (cap == FootprintCapability.UNSUPPORTED) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_FOOTPRINT_UNSUPPORTED",
                    "roof type " + type + " × outline " + outline + " is unsupported",
                    "components[].params.roof_type",
                    List.of("Use a supported outline, enable COMPOSITE roof junction, or pick another roof_type")
            ));
        }
        if (cap == FootprintCapability.COMPOSITE_REQUIRED) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_COMPOSITE_REQUIRED",
                    "roof type " + type + " × outline " + outline
                            + " requires multi-roof composition (Phase 02.4.2+)",
                    "components[].params.roof_type",
                    List.of("Split into composable roof regions or wait for junction solvers")
            ));
        }
        return Optional.empty();
    }

    public static FootprintCapability footprintCapability(RoofTypeKind type, OutlineClass outline) {
        if (type == null) return FootprintCapability.UNSUPPORTED;
        OutlineClass o = outline == null ? OutlineClass.IRREGULAR : outline;
        // Specialty / traditional types keep existing generator paths (not foundation-gated).
        if (!FOUNDATION_TYPES.contains(type)
                && type != RoofTypeKind.CONE
                && type != RoofTypeKind.DOME) {
            return FootprintCapability.NATIVE;
        }
        // Dome / cone: existing SpecialtyRoofSurfaces paths — mask when non-rect.
        if (type == RoofTypeKind.DOME || type == RoofTypeKind.CONE) {
            if (o == OutlineClass.RECT || o == OutlineClass.HEXAGON) {
                return FootprintCapability.NATIVE;
            }
            return FootprintCapability.MASKED;
        }
        // Flat consumes any mask correctly.
        if (type == RoofTypeKind.FLAT) {
            return o == OutlineClass.RECT ? FootprintCapability.NATIVE : FootprintCapability.MASKED;
        }
        if (o == OutlineClass.RECT) return FootprintCapability.NATIVE;
        // Verified native irregular executors.
        if (o == OutlineClass.L_SHAPE
                && (type == RoofTypeKind.HIP || type == RoofTypeKind.MANSARD || type == RoofTypeKind.GABLE)) {
            return FootprintCapability.NATIVE;
        }
        if (o == OutlineClass.HEXAGON
                && (type == RoofTypeKind.PYRAMID || type == RoofTypeKind.HIP)) {
            return FootprintCapability.NATIVE;
        }
        // Courtyard / U: mask clip is executable (not NATIVE ridge/valley). Keep MASKED so
        // existing atrium/CSG hosts still compile; Phase 02.4.2 owns true ring composition.
        if (o == OutlineClass.COURTYARD || o == OutlineClass.U_SHAPE) {
            return FootprintCapability.MASKED;
        }
        if (o == OutlineClass.IRREGULAR) {
            // Shed/gable + mask remains executable; complex hip/pyramid on cross-like
            // irregular needs multi-roof composition (not a disguised template).
            if (type == RoofTypeKind.SHED || type == RoofTypeKind.GABLE) {
                return FootprintCapability.MASKED;
            }
            return FootprintCapability.COMPOSITE_REQUIRED;
        }
        // Remaining L × other foundation types: mask clip is acceptable.
        if (o == OutlineClass.L_SHAPE) return FootprintCapability.MASKED;
        return FootprintCapability.UNSUPPORTED;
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

    /** Outline class for type×footprint support matrix (classification only for U/COURTYARD). */
    public enum OutlineClass {
        RECT,
        L_SHAPE,
        U_SHAPE,
        COURTYARD,
        HEXAGON,
        IRREGULAR
    }

    public static OutlineClass classifyOutline(Set<Long> pack2Cells) {
        if (pack2Cells == null || pack2Cells.isEmpty()) return OutlineClass.RECT;
        if (isRectilinear(pack2Cells)) return OutlineClass.RECT;
        if (isExactLShape(pack2Cells)) return OutlineClass.L_SHAPE;
        if (isCourtyardRing(pack2Cells)) return OutlineClass.COURTYARD;
        if (isExactUShape(pack2Cells)) return OutlineClass.U_SHAPE;
        if (isExactHexagon(pack2Cells)) return OutlineClass.HEXAGON;
        return OutlineClass.IRREGULAR;
    }

    /** Map ResolvedFootprint shape/pattern when available — avoid CSG re-guess. */
    public static OutlineClass classifyFromFootprint(ResolvedFootprint fp) {
        if (fp == null) return OutlineClass.IRREGULAR;
        if (fp.shape() == ResolvedFootprint.FootprintShape.HEXAGON) return OutlineClass.HEXAGON;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.L_SHAPE) return OutlineClass.L_SHAPE;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.COURTYARD) return OutlineClass.COURTYARD;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.CROSS) return OutlineClass.IRREGULAR;
        if (fp.shape() == ResolvedFootprint.FootprintShape.RECTANGLE
                && fp.pattern() == ResolvedFootprint.PlanPattern.NONE
                && fp.explicitLocalMask() == null) {
            return OutlineClass.RECT;
        }
        if (fp.explicitLocalMask() != null) {
            return classifyOutline(fp.explicitLocalMask());
        }
        return OutlineClass.IRREGULAR;
    }

    /**
     * Exact L: AABB minus exactly one corner rectangle that shares two outer edges.
     * Courtyard / U / cross fail this test.
     */
    static boolean isExactLShape(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        long aabbArea = (long) w * d;
        if (aabbArea > 1_000_000L) return false;
        int missing = (int) aabbArea - cells.size();
        if (missing <= 0 || missing >= aabbArea / 2) return false;
        // Try each corner cut size (cw × cd) that equals missing count and leaves an L.
        int matches = 0;
        for (int cw = 1; cw < w; cw++) {
            if (missing % cw != 0) continue;
            int cd = missing / cw;
            if (cd <= 0 || cd >= d) continue;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, true, true)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, true, false)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, false, true)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, false, false)) matches++;
            if (matches > 1) return false;
        }
        return matches == 1;
    }

    private static boolean isCornerCut(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ,
            int cw, int cd, boolean west, boolean north
    ) {
        int x0 = west ? minX : maxX - cw + 1;
        int z0 = north ? minZ : maxZ - cd + 1;
        // Cut rectangle must be empty; remainder must equal cells.
        for (int x = x0; x < x0 + cw; x++) {
            for (int z = z0; z < z0 + cd; z++) {
                if (cells.contains(MassBooleanComposition.pack2(x, z))) return false;
            }
        }
        int expect = (maxX - minX + 1) * (maxZ - minZ + 1) - cw * cd;
        if (cells.size() != expect) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean inCut = x >= x0 && x < x0 + cw && z >= z0 && z < z0 + cd;
                boolean present = cells.contains(MassBooleanComposition.pack2(x, z));
                if (inCut == present) return false;
            }
        }
        return true;
    }

    /**
     * True courtyard: AABB contains at least one enclosed interior void unreachable
     * by exterior flood-fill. U-notches and crosses fail (open to outside).
     */
    static boolean isCourtyardRing(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null) return false;
        int w = b[1] - b[0] + 1;
        int d = b[3] - b[2] + 1;
        if (w < 3 || d < 3) return false;
        if (isExactLShape(cells)) return false;
        Set<Long> holes = RoofExposedSurface.enclosedInteriorHoles(cells);
        return !holes.isEmpty();
    }

    /** Edge-mid notch (U): missing cells touch exactly one outer edge, not a corner rectangle. */
    static boolean isExactUShape(Set<Long> cells) {
        if (isExactLShape(cells) || isCourtyardRing(cells)) return false;
        int[] b = aabb(cells);
        if (b == null) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        long aabbArea = (long) w * d;
        if (aabbArea > 1_000_000L) return false;
        int missing = (int) aabbArea - cells.size();
        if (missing <= 0 || missing >= aabbArea / 2) return false;
        // Four edge notches: north/south/west/east mid bands.
        return isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 0)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 1)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 2)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 3);
    }

    /** edge: 0=N 1=S 2=W 3=E */
    private static boolean isEdgeNotch(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ, int missing, int edge
    ) {
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        for (int span = 1; span < (edge < 2 ? w : d); span++) {
            if (missing % span != 0) continue;
            int depth = missing / span;
            if (depth <= 0 || depth >= (edge < 2 ? d : w)) continue;
            int startMax = (edge < 2 ? w : d) - span;
            for (int start = 1; start <= startMax - 1; start++) { // not flush to both corners → U
                if (matchesEdgeNotch(cells, minX, maxX, minZ, maxZ, edge, start, span, depth)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesEdgeNotch(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ,
            int edge, int start, int span, int depth
    ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean inNotch = switch (edge) {
                    case 0 -> z >= minZ && z < minZ + depth
                            && x >= minX + start && x < minX + start + span;
                    case 1 -> z <= maxZ && z > maxZ - depth
                            && x >= minX + start && x < minX + start + span;
                    case 2 -> x >= minX && x < minX + depth
                            && z >= minZ + start && z < minZ + start + span;
                    default -> x <= maxX && x > maxX - depth
                            && z >= minZ + start && z < minZ + start + span;
                };
                boolean present = cells.contains(MassBooleanComposition.pack2(x, z));
                if (inNotch == present) return false;
            }
        }
        return true;
    }

    /** Exact flat-top hex fill of AABB via {@link ResolvedFootprint#isInsideHexagon}. */
    static boolean isExactHexagon(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null || cells.size() < 7) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        if (Math.abs(w - d) > 1) return false;
        int expect = 0;
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean inside = ResolvedFootprint.isInsideHexagon(x, z, w, d, 0);
                boolean present = cells.contains(MassBooleanComposition.pack2(minX + x, minZ + z));
                if (inside != present) return false;
                if (inside) expect++;
            }
        }
        return expect == cells.size() && expect > 0;
    }

    private static int[] aabb(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return null;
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
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static boolean resolveRidgeAlongDepth(Map<String, Object> params, int width, int depth) {
        // Align with RoofGenerator.resolveGableAlongDepth keys (ridge_axis / ridgeAxis).
        String axis = ComponentParamParsers.stringOrNull(params, "ridge_axis", "ridgeAxis");
        if (axis != null) {
            String a = axis.trim().toLowerCase(Locale.ROOT);
            return switch (a) {
                case "x", "east_west", "east-west", "ew" -> false;
                case "z", "north_south", "north-south", "ns" -> true;
                // ridgeAlongDepth=true means ridge parallel to Z; long axis along Z when depth>=width.
                case "long", "long_side" -> depth >= width;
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
