package com.formacraft.common.generation.component.util;

import com.formacraft.common.palette.component.MaterialBlockFamily;

import java.util.*;

/**
 * Explicit opt-in parameter contract & capability matrix for generic topology-bound roof ridge
 * components (Phase 02.4.3-C.2 + C.2.1 Task 3).
 *
 * <p>NEVER triggered by cultural style keywords. Without explicit {@code roof_ridge_components}
 * authorization from the user or AI, {@link #parse(Map, String)} returns an empty list and
 * historical roofs remain 100% bit-for-bit unchanged.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofRidgeComponentContract {
    public static final String PARAM_KEY = "roof_ridge_components";
    public static final String PARAM_ALIAS = "roofRidgeComponents";
    public static final int MAX_HEIGHT = 8;
    public static final int MAX_WIDTH = 3;
    public static final double MAX_SPACING = 64.0;

    private static final Set<String> ALLOWED_SPEC_KEYS = Set.of(
            "role", "material", "cap_material", "capMaterial",
            "profile", "placement_mode", "placementMode",
            "height", "width", "spacing",
            "end_style", "endStyle",
            "strict_attachment", "strictAttachment"
    );

    public enum Role {
        RIDGE_CREST,
        HIP_RIDGE,
        RIDGE_TERMINAL,
        APEX_FINIAL;

        public boolean isLinear() { return this == RIDGE_CREST || this == HIP_RIDGE; }

        public static Role parse(String raw) {
            if (raw == null || raw.isBlank()) {
                throw RoofGeometryContract.invalid(PARAM_KEY, "ridge component role must not be blank");
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "ridge_crest", "main_ridge", "crest" -> RIDGE_CREST;
                case "hip_ridge", "hip" -> HIP_RIDGE;
                case "ridge_terminal", "terminal", "ridge_end" -> RIDGE_TERMINAL;
                case "apex_finial", "finial", "apex" -> APEX_FINIAL;
                default -> throw RoofGeometryContract.invalid(PARAM_KEY,
                        "unsupported roof ridge component role '" + raw
                                + "'; supported: ridge_crest, hip_ridge, ridge_terminal, apex_finial");
            };
        }
    }

    public enum Profile {
        RECTANGULAR,
        STEPPED,
        SLAB_CAP,
        WALL_CREST;

        public static Profile parse(Object raw) {
            if (raw == null) return RECTANGULAR;
            if (!(raw instanceof String str)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + ".profile", "must be a string");
            }
            String s = str.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty()) return RECTANGULAR;
            return switch (s) {
                case "rectangular", "solid", "box" -> RECTANGULAR;
                case "stepped", "tiered" -> STEPPED;
                case "slab_cap", "slab" -> SLAB_CAP;
                case "wall_crest", "wall" -> WALL_CREST;
                default -> throw RoofGeometryContract.invalid(PARAM_KEY + ".profile",
                        "unsupported profile '" + s + "'");
            };
        }
    }

    public enum PlacementMode {
        CONTINUOUS,
        ARRAY;

        public static PlacementMode parse(Object raw) {
            if (raw == null) return CONTINUOUS;
            if (!(raw instanceof String str)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + ".placement_mode", "must be 'continuous' or 'array'");
            }
            String s = str.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty() || "continuous".equals(s) || "sweep".equals(s)) return CONTINUOUS;
            if ("array".equals(s) || "discrete".equals(s)) return ARRAY;
            throw RoofGeometryContract.invalid(PARAM_KEY + ".placement_mode",
                    "must be 'continuous' or 'array', got '" + s + "'");
        }
    }

    public enum EndStyle {
        FLAT,
        UPTURNED,
        STEPPED;

        public static EndStyle parse(Object raw) {
            if (raw == null) return FLAT;
            if (!(raw instanceof String str)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + ".end_style", "must be 'flat', 'upturned', or 'stepped'");
            }
            String s = str.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty() || "flat".equals(s)) return FLAT;
            if ("upturned".equals(s) || "curved".equals(s)) return UPTURNED;
            if ("stepped".equals(s)) return STEPPED;
            throw RoofGeometryContract.invalid(PARAM_KEY + ".end_style",
                    "must be 'flat', 'upturned', or 'stepped', got '" + s + "'");
        }
    }

    /** Immutable per-role component specification authored by user or AI. */
    public record Spec(
            Role role,
            String material,
            String capMaterial,
            Profile profile,
            PlacementMode placementMode,
            int height,
            int width,
            boolean widthAuthored,
            double spacing,
            EndStyle endStyle,
            boolean strictAttachment
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", role.name().toLowerCase(Locale.ROOT));
            m.put("material", material);
            if (capMaterial != null) m.put("capMaterial", capMaterial);
            m.put("profile", profile.name().toLowerCase(Locale.ROOT));
            m.put("placementMode", placementMode.name().toLowerCase(Locale.ROOT));
            m.put("height", height);
            m.put("width", width);
            m.put("widthAuthored", widthAuthored);
            m.put("spacing", spacing);
            m.put("endStyle", endStyle.name().toLowerCase(Locale.ROOT));
            m.put("strictAttachment", strictAttachment);
            return m;
        }
    }

    private RoofRidgeComponentContract() {}

    /** Explicit role × parameter support matrix (C.2.1 Task 3). */
    public static Map<String, Map<String, String>> capabilityMatrix() {
        Map<String, Map<String, String>> m = new LinkedHashMap<>();
        m.put("ridge_crest", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "SUPPORTED(continuous|array)", "spacing", "CONDITIONAL(array)",
                "height", "SUPPORTED(1..8)", "width", "CONDITIONAL(exact parity match)",
                "end_style", "UNSUPPORTED", "strict_attachment", "SUPPORTED"));
        m.put("hip_ridge", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "SUPPORTED(continuous|array)", "spacing", "CONDITIONAL(array)",
                "height", "SUPPORTED(1..8)", "width", "CONDITIONAL(width=1 only)",
                "end_style", "UNSUPPORTED", "strict_attachment", "SUPPORTED"));
        m.put("ridge_terminal", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "UNSUPPORTED(point role)", "spacing", "UNSUPPORTED",
                "height", "SUPPORTED(1..8)", "width", "CONDITIONAL(exact parity match)",
                "end_style", "SUPPORTED(flat|upturned|stepped)", "strict_attachment", "SUPPORTED"));
        m.put("apex_finial", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "UNSUPPORTED(point role)", "spacing", "UNSUPPORTED",
                "height", "SUPPORTED(1..8)", "width", "CONDITIONAL(exact parity match)",
                "end_style", "UNSUPPORTED", "strict_attachment", "SUPPORTED"));
        return m;
    }

    /**
     * Parse & strictly validate explicit {@code roof_ridge_components} from roof params.
     * Returns empty list when omitted or explicitly disabled ({@code false} / {@code "none"} / empty).
     */
    public static List<Spec> parse(Map<String, Object> params, String fallbackRoofMaterial) {
        if (params == null) return List.of();
        boolean hasSnake = params.containsKey(PARAM_KEY);
        boolean hasCamel = params.containsKey(PARAM_ALIAS);
        if (!hasSnake && !hasCamel) return List.of();
        if (hasSnake && hasCamel && !Objects.equals(params.get(PARAM_KEY), params.get(PARAM_ALIAS))) {
            throw RoofGeometryContract.conflict(PARAM_KEY, "conflicting roof_ridge_components and roofRidgeComponents aliases");
        }
        Object raw = hasSnake ? params.get(PARAM_KEY) : params.get(PARAM_ALIAS);
        if (raw == null) return List.of();
        if (raw instanceof Boolean b) {
            if (!b) return List.of();
            throw RoofGeometryContract.invalid(PARAM_KEY,
                    "must be a list/map of explicit component specs or 'none'/false");
        }
        if (raw instanceof String s) {
            String trimmed = s.trim().toLowerCase(Locale.ROOT);
            if (trimmed.isEmpty() || "none".equals(trimmed) || "false".equals(trimmed) || "off".equals(trimmed)) {
                return List.of();
            }
            throw RoofGeometryContract.invalid(PARAM_KEY,
                    "string value must be 'none'/'false', got '" + s + "'");
        }
        String defaultMat = normalizeBlock(fallbackRoofMaterial, "minecraft:stone_bricks");
        List<Spec> out = new ArrayList<>();
        Set<Role> seenRoles = EnumSet.noneOf(Role.class);
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    throw RoofGeometryContract.invalid(PARAM_KEY, "each entry must be an object with 'role'");
                }
                Spec spec = parseEntry(map, null, defaultMat);
                if (!seenRoles.add(spec.role())) {
                    throw RoofGeometryContract.conflict(PARAM_KEY,
                            "duplicate role '" + spec.role().name().toLowerCase(Locale.ROOT) + "' in roof_ridge_components");
                }
                out.add(spec);
            }
        } else if (raw instanceof Map<?, ?> map) {
            if (map.containsKey("role")) {
                out.add(parseEntry(map, null, defaultMat));
            } else {
                for (var e : map.entrySet()) {
                    String roleKey = String.valueOf(e.getKey());
                    Object val = e.getValue();
                    if (Boolean.FALSE.equals(val) || val == null) continue;
                    Spec spec;
                    if (val instanceof Map<?, ?> sub) {
                        spec = parseEntry(sub, roleKey, defaultMat);
                    } else if (Boolean.TRUE.equals(val)) {
                        spec = parseEntry(Map.of(), roleKey, defaultMat);
                    } else {
                        throw RoofGeometryContract.invalid(PARAM_KEY + "." + roleKey,
                                "must be an object spec or boolean");
                    }
                    if (!seenRoles.add(spec.role())) {
                        throw RoofGeometryContract.conflict(PARAM_KEY,
                                "duplicate role '" + spec.role().name().toLowerCase(Locale.ROOT) + "' in roof_ridge_components");
                    }
                    out.add(spec);
                }
            }
        } else {
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a list/map of component specs or 'none'");
        }
        return List.copyOf(out);
    }

    private static Spec parseEntry(Map<?, ?> map, String impliedRole, String defaultMat) {
        // Task 3: reject unknown nested keys and conflicting snake/camel aliases.
        for (Object kObj : map.keySet()) {
            String k = String.valueOf(kObj);
            if (!ALLOWED_SPEC_KEYS.contains(k)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + "." + k, "unknown roof_ridge_components key '" + k + "'");
            }
        }
        Object roleObj = map.get("role");
        String roleStr = roleObj != null ? String.valueOf(roleObj) : impliedRole;
        Role role = Role.parse(roleStr);

        String material;
        if (map.containsKey("material")) {
            material = requireNonBlankBlock(map.get("material"), PARAM_KEY + ".material");
        } else {
            material = defaultMat;
        }
        Object capRaw = aliasValue(map, "cap_material", "capMaterial");
        String capMaterial = capRaw != null ? requireNonBlankBlock(capRaw, PARAM_KEY + ".cap_material") : null;

        Profile profile = Profile.parse(map.get("profile"));
        Object modeRaw = aliasValue(map, "placement_mode", "placementMode");
        PlacementMode mode = PlacementMode.parse(modeRaw);
        int height = parseIntInRange(map.get("height"), 1, 1, MAX_HEIGHT, PARAM_KEY + ".height");
        boolean widthAuthored = map.containsKey("width") && map.get("width") != null;
        int width = parseIntInRange(map.get("width"), 1, 1, MAX_WIDTH, PARAM_KEY + ".width");
        boolean spacingAuthored = map.containsKey("spacing") && map.get("spacing") != null;
        double spacing = parseDoubleInRange(map.get("spacing"), 2.0, 1.0, MAX_SPACING, PARAM_KEY + ".spacing");
        Object endStyleRaw = aliasValue(map, "end_style", "endStyle");
        EndStyle endStyle = EndStyle.parse(endStyleRaw);
        Object strictRaw = aliasValue(map, "strict_attachment", "strictAttachment");
        boolean strict = parseStrictBool(strictRaw, true, PARAM_KEY + ".strict_attachment");

        // Task 3: role × parameter capability enforcement (never silently ignore unsupported combinations).
        if (!role.isLinear() && modeRaw != null && mode == PlacementMode.ARRAY) {
            throw RoofGeometryContract.unsupported(PARAM_KEY + ".placement_mode",
                    RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "placement_mode=array is only supported for linear roles (ridge_crest, hip_ridge)");
        }
        if (spacingAuthored && mode != PlacementMode.ARRAY) {
            throw RoofGeometryContract.conflict(PARAM_KEY + ".spacing",
                    "spacing requires placement_mode=array");
        }
        if (role == Role.HIP_RIDGE && widthAuthored && width > 1) {
            throw RoofGeometryContract.unsupported(PARAM_KEY + ".width",
                    RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "hip_ridge currently supports width=1 only");
        }
        if (endStyleRaw != null && role != Role.RIDGE_TERMINAL) {
            throw RoofGeometryContract.unsupported(PARAM_KEY + ".end_style",
                    RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "end_style is only supported for ridge_terminal");
        }
        if (profile == Profile.STEPPED && height < 2) {
            throw RoofGeometryContract.unsupported(PARAM_KEY + ".profile",
                    RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "profile=stepped requires height >= 2 so upper layers step inward");
        }
        if (profile == Profile.WALL_CREST && !material.toLowerCase(Locale.ROOT).contains("_wall")) {
            String wallVariant = resolveWallVariant(material);
            if (wallVariant == null) {
                throw RoofGeometryContract.unsupported(PARAM_KEY + ".profile",
                        RoofGeometryContract.ParameterSupport.CONDITIONAL,
                        "profile=wall_crest requires a *_wall block or a material family with a wall variant; got " + material);
            }
            material = wallVariant;
        }
        return new Spec(role, material, capMaterial, profile, mode, height, width, widthAuthored, spacing, endStyle, strict);
    }

    /** Resolve a wall block variant for WALL_CREST profile (Task 3 / Task 4). */
    public static String resolveWallVariant(String material) {
        if (material == null) return null;
        String lower = material.toLowerCase(Locale.ROOT);
        if (lower.contains("_wall")) return material;
        String base = lower.contains("[") ? lower.substring(0, lower.indexOf('[')) : lower;
        String full = MaterialBlockFamily.fullBlock(base);
        String candidate = full != null ? full : base;
        if (candidate.endsWith("_bricks")) {
            return candidate.substring(0, candidate.length() - 1) + "_wall";
        }
        if (candidate.equals("minecraft:cobblestone") || candidate.equals("minecraft:mossy_cobblestone")
                || candidate.equals("minecraft:andesite") || candidate.equals("minecraft:diorite")
                || candidate.equals("minecraft:granite") || candidate.equals("minecraft:sandstone")
                || candidate.equals("minecraft:red_sandstone") || candidate.equals("minecraft:prismarine")
                || candidate.equals("minecraft:blackstone") || candidate.equals("minecraft:polished_blackstone")
                || candidate.equals("minecraft:cobbled_deepslate") || candidate.equals("minecraft:polished_deepslate")
                || candidate.equals("minecraft:deepslate_tiles") || candidate.equals("minecraft:tuff")
                || candidate.equals("minecraft:polished_tuff")) {
            return candidate.endsWith("_tiles")
                    ? candidate.substring(0, candidate.length() - 1) + "_wall"
                    : candidate + "_wall";
        }
        return null;
    }

    private static Object aliasValue(Map<?, ?> map, String snake, String camel) {
        boolean hasS = map.containsKey(snake);
        boolean hasC = map.containsKey(camel);
        if (hasS && hasC && !Objects.equals(map.get(snake), map.get(camel))) {
            throw RoofGeometryContract.conflict(PARAM_KEY + "." + snake,
                    "conflicting aliases '" + snake + "' and '" + camel + "'");
        }
        return hasS ? map.get(snake) : map.get(camel);
    }

    private static String requireNonBlankBlock(Object raw, String path) {
        if (!(raw instanceof String s) || s.isBlank()) {
            throw RoofGeometryContract.invalid(path, "must be a non-blank Minecraft block id string");
        }
        return normalizeBlock(s, null);
    }

    private static boolean parseStrictBool(Object raw, boolean def, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean b) return b;
        throw RoofGeometryContract.invalid(path, "must be a JSON boolean (true or false)");
    }

    /** Overflow-safe integer range check BEFORE int cast (C.2.1 Task 3). */
    private static int parseIntInRange(Object raw, int def, int min, int max, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean || !(raw instanceof Number n)) {
            throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
        }
        double d = n.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < min || d > max) {
            throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "], got " + raw);
        }
        return (int) d;
    }

    private static double parseDoubleInRange(Object raw, double def, double min, double max, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean || !(raw instanceof Number n)) {
            throw RoofGeometryContract.invalid(path, "must be a finite number in [" + min + ", " + max + "]");
        }
        double d = n.doubleValue();
        if (!Double.isFinite(d) || d < min || d > max) {
            throw RoofGeometryContract.invalid(path, "must be a finite number in [" + min + ", " + max + "]");
        }
        return d;
    }

    private static String normalizeBlock(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String t = raw.trim();
        return t.contains(":") ? t : "minecraft:" + t;
    }
}
