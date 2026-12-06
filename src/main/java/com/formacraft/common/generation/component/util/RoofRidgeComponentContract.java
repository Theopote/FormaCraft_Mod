package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Explicit opt-in parameter contract for generic topology-bound roof ridge components (Phase 02.4.3-C.2, Task 1).
 *
 * <p>NEVER triggered by cultural style keywords. Without explicit {@code roof_ridge_components}
 * authorization from the user or AI, {@link #parse(Map, String)} returns an empty list and
 * historical roofs remain 100% bit-for-bit unchanged.
 * Classification: GEOMETRY / HARD_CONSTRAINT (user/AI own design; Java executes topology binding).
 */
public final class RoofRidgeComponentContract {
    public static final String PARAM_KEY = "roof_ridge_components";
    public static final int MAX_HEIGHT = 8;
    public static final int MAX_WIDTH = 3;

    public enum Role {
        RIDGE_CREST,
        HIP_RIDGE,
        RIDGE_TERMINAL,
        APEX_FINIAL;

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
            String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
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
            String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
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
            String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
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
            m.put("spacing", spacing);
            m.put("endStyle", endStyle.name().toLowerCase(Locale.ROOT));
            m.put("strictAttachment", strictAttachment);
            return m;
        }
    }

    private RoofRidgeComponentContract() {}

    /**
     * Parse explicit {@code roof_ridge_components} from roof params.
     * Returns empty list when omitted or explicitly disabled ({@code false} / {@code "none"} / empty).
     */
    public static List<Spec> parse(Map<String, Object> params, String fallbackRoofMaterial) {
        if (params == null) return List.of();
        Object raw = params.get(PARAM_KEY);
        if (raw == null) raw = params.get("roofRidgeComponents");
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
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    throw RoofGeometryContract.invalid(PARAM_KEY, "each entry must be an object with 'role'");
                }
                out.add(parseEntry(map, null, defaultMat));
            }
        } else if (raw instanceof Map<?, ?> map) {
            if (map.containsKey("role")) {
                out.add(parseEntry(map, null, defaultMat));
            } else {
                for (var e : map.entrySet()) {
                    String roleKey = String.valueOf(e.getKey());
                    Object val = e.getValue();
                    if (Boolean.FALSE.equals(val) || val == null) continue;
                    if (val instanceof Map<?, ?> sub) {
                        out.add(parseEntry(sub, roleKey, defaultMat));
                    } else if (Boolean.TRUE.equals(val)) {
                        out.add(parseEntry(Map.of(), roleKey, defaultMat));
                    } else {
                        throw RoofGeometryContract.invalid(PARAM_KEY + "." + roleKey,
                                "must be an object spec or boolean");
                    }
                }
            }
        } else {
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a list/map of component specs or 'none'");
        }
        return List.copyOf(out);
    }

    private static Spec parseEntry(Map<?, ?> map, String impliedRole, String defaultMat) {
        Object roleObj = map.get("role");
        String roleStr = roleObj != null ? String.valueOf(roleObj) : impliedRole;
        Role role = Role.parse(roleStr);
        String material = map.get("material") != null
                ? normalizeBlock(String.valueOf(map.get("material")), defaultMat)
                : defaultMat;
        String capMaterial = map.get("cap_material") != null
                ? normalizeBlock(String.valueOf(map.get("cap_material")), material)
                : (map.get("capMaterial") != null ? normalizeBlock(String.valueOf(map.get("capMaterial")), material) : null);
        Profile profile = Profile.parse(map.get("profile"));
        PlacementMode mode = PlacementMode.parse(
                map.containsKey("placement_mode") ? map.get("placement_mode") : map.get("placementMode"));
        int height = parseIntInRange(map.get("height"), 1, 1, MAX_HEIGHT, PARAM_KEY + ".height");
        int width = parseIntInRange(map.get("width"), 1, 1, MAX_WIDTH, PARAM_KEY + ".width");
        double spacing = parseDoubleMin(map.get("spacing"), 2.0, 1.0, PARAM_KEY + ".spacing");
        EndStyle endStyle = EndStyle.parse(
                map.containsKey("end_style") ? map.get("end_style") : map.get("endStyle"));
        boolean strict = !Boolean.FALSE.equals(
                map.containsKey("strict_attachment") ? map.get("strict_attachment") : map.get("strictAttachment"));
        return new Spec(role, material, capMaterial, profile, mode, height, width, spacing, endStyle, strict);
    }

    private static int parseIntInRange(Object raw, int def, int min, int max, String path) {
        if (raw == null) return def;
        if (!(raw instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() != Math.rint(n.doubleValue())) {
            throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
        }
        int v = n.intValue();
        if (v < min || v > max) {
            throw RoofGeometryContract.invalid(path, "must be in [" + min + ", " + max + "], got " + v);
        }
        return v;
    }

    private static double parseDoubleMin(Object raw, double def, double min, String path) {
        if (raw == null) return def;
        if (!(raw instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < min) {
            throw RoofGeometryContract.invalid(path, "must be a finite number >= " + min);
        }
        return n.doubleValue();
    }

    private static String normalizeBlock(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String t = raw.trim();
        return t.contains(":") ? t : "minecraft:" + t;
    }
}
