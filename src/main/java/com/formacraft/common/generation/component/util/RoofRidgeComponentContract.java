package com.formacraft.common.generation.component.util;

import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;

import java.util.*;

/**
 * Explicit opt-in parameter contract & capability matrix for generic topology-bound roof ridge
 * components (Phase 02.4.3-C.2 / C.2.1 / C.3 Task 0.4–0.5 & Task 6).
 *
 * <p>Canonical schema shared 1-to-1 with Python {@code roof_profile.py}:
 * <ul>
 *   <li>Top-level value is a JSON array of spec objects (max {@value #MAX_SPECS}), or explicit opt-out
 *       ({@code null}, {@code false}, {@code "none"}, {@code "off"}, {@code "false"}, {@code ""}).</li>
 *   <li>Canonical enum values only (no drifting aliases):
 *       {@code role} ∈ {ridge_crest, hip_ridge, ridge_terminal, apex_finial};
 *       {@code profile} ∈ {rectangular, stepped, slab_cap, wall_crest};
 *       {@code placement_mode} ∈ {continuous, array};
 *       {@code end_style} ∈ {flat, upturned, stepped}.</li>
 *   <li>{@code spacing} ∈ [{@value #MIN_SPACING}, {@value #MAX_SPACING}] (requires {@code array}).</li>
 *   <li>No silent degradation: {@code slab_cap} and {@code wall_crest} verify actual registered
 *       Minecraft block variants and reject locked {@code [...]} BlockState conflicts.</li>
 * </ul>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofRidgeComponentContract {
    public static final String PARAM_KEY = "roof_ridge_components";
    public static final String PARAM_ALIAS = "roofRidgeComponents";
    public static final int MAX_SPECS = 8;
    public static final int MAX_HEIGHT = 8;
    public static final int MAX_WIDTH = 3;
    public static final double MIN_SPACING = 1.0;
    public static final double MAX_SPACING = 32.0;

    private static final Set<String> ALLOWED_SPEC_KEYS = Set.of(
            "role", "material", "cap_material", "capMaterial",
            "profile", "placement_mode", "placementMode",
            "height", "width", "spacing",
            "end_style", "endStyle",
            "strict_attachment", "strictAttachment",
            "target_edges", "targetEdges",
            "target_edge_kinds", "targetEdgeKinds"
    );

    public enum Role {
        RIDGE_CREST,
        HIP_RIDGE,
        RIDGE_TERMINAL,
        APEX_FINIAL;

        public boolean isLinear() { return this == RIDGE_CREST || this == HIP_RIDGE; }

        public static Role parse(Object raw) {
            if (!(raw instanceof String s) || s.isBlank()) {
                throw RoofGeometryContract.invalid(PARAM_KEY + ".role", "ridge component role must be a non-blank string");
            }
            return switch (s.trim().toLowerCase(Locale.ROOT)) {
                case "ridge_crest" -> RIDGE_CREST;
                case "hip_ridge" -> HIP_RIDGE;
                case "ridge_terminal" -> RIDGE_TERMINAL;
                case "apex_finial" -> APEX_FINIAL;
                default -> throw RoofGeometryContract.invalid(PARAM_KEY + ".role",
                        "unsupported roof ridge component role '" + s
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
            return switch (s) {
                case "rectangular" -> RECTANGULAR;
                case "stepped" -> STEPPED;
                case "slab_cap" -> SLAB_CAP;
                case "wall_crest" -> WALL_CREST;
                default -> throw RoofGeometryContract.invalid(PARAM_KEY + ".profile",
                        "unsupported profile '" + s + "'; supported: rectangular, stepped, slab_cap, wall_crest");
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
            if ("continuous".equals(s)) return CONTINUOUS;
            if ("array".equals(s)) return ARRAY;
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
            return switch (s) {
                case "flat" -> FLAT;
                case "upturned" -> UPTURNED;
                case "stepped" -> STEPPED;
                default -> throw RoofGeometryContract.invalid(PARAM_KEY + ".end_style",
                        "must be 'flat', 'upturned', or 'stepped', got '" + s + "'");
            };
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
            boolean strictAttachment,
            boolean strictAttachmentAuthored,
            List<String> targetEdges,
            List<String> targetEdgeKinds
    ) {
        public Spec {
            targetEdges = targetEdges == null ? List.of() : List.copyOf(targetEdges);
            targetEdgeKinds = targetEdgeKinds == null ? List.of() : List.copyOf(targetEdgeKinds);
        }

        public Spec(Role role, String material, String capMaterial, Profile profile,
                    PlacementMode placementMode, int height, int width, boolean widthAuthored,
                    double spacing, EndStyle endStyle, boolean strictAttachment,
                    List<String> targetEdges, List<String> targetEdgeKinds) {
            this(role, material, capMaterial, profile, placementMode, height, width,
                    widthAuthored, spacing, endStyle, strictAttachment, true, targetEdges, targetEdgeKinds);
        }

        public Spec(Role role, String material, String capMaterial, Profile profile,
                    PlacementMode placementMode, int height, int width, boolean widthAuthored,
                    double spacing, EndStyle endStyle, boolean strictAttachment) {
            this(role, material, capMaterial, profile, placementMode, height, width,
                    widthAuthored, spacing, endStyle, strictAttachment, true, List.of(), List.of());
        }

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
            if (!targetEdges.isEmpty()) m.put("targetEdges", targetEdges);
            if (!targetEdgeKinds.isEmpty()) m.put("targetEdgeKinds", targetEdgeKinds);
            return m;
        }
    }

    private RoofRidgeComponentContract() {}

    /** Explicit role × parameter support matrix (C.2.1 Task 3 / C.3 Task 0.4). */
    public static Map<String, Map<String, String>> capabilityMatrix() {
        Map<String, Map<String, String>> m = new LinkedHashMap<>();
        m.put("ridge_crest", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "SUPPORTED(continuous|array)", "spacing", "CONDITIONAL(array, 1..32)",
                "height", "SUPPORTED(1..8)", "width", "CONDITIONAL(exact parity match)",
                "end_style", "UNSUPPORTED", "strict_attachment", "SUPPORTED"));
        m.put("hip_ridge", Map.of(
                "material", "SUPPORTED", "cap_material", "SUPPORTED",
                "profile", "SUPPORTED(rectangular|stepped|slab_cap|wall_crest)",
                "placement_mode", "SUPPORTED(continuous|array)", "spacing", "CONDITIONAL(array, 1..32)",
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
     * Returns empty list when omitted or explicitly disabled ({@code null} / {@code false} / {@code "none"} / {@code []}).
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
                    "must be a JSON array of component specs or 'none'/false");
        }
        if (raw instanceof String s) {
            String trimmed = s.trim().toLowerCase(Locale.ROOT);
            if (trimmed.isEmpty() || "none".equals(trimmed) || "false".equals(trimmed) || "off".equals(trimmed)) {
                return List.of();
            }
            throw RoofGeometryContract.invalid(PARAM_KEY,
                    "string value must be 'none'/'false', got '" + s + "'");
        }
        if (!(raw instanceof List<?> list)) {
            throw RoofGeometryContract.invalid(PARAM_KEY,
                    "must be a JSON array of component specs or 'none'/false (Map objects are not accepted)");
        }
        if (list.size() > MAX_SPECS) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "at most " + MAX_SPECS + " entries allowed");
        }
        String defaultMat = normalizeBlock(fallbackRoofMaterial, "minecraft:stone_bricks");
        List<Spec> out = new ArrayList<>(list.size());
        Set<Role> seenRoles = EnumSet.noneOf(Role.class);
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw RoofGeometryContract.invalid(PARAM_KEY, "each entry must be an object with 'role'");
            }
            Spec spec = parseEntry(map, defaultMat);
            if (!seenRoles.add(spec.role())) {
                throw RoofGeometryContract.conflict(PARAM_KEY + ".role",
                        "duplicate role '" + spec.role().name().toLowerCase(Locale.ROOT) + "' in roof_ridge_components");
            }
            out.add(spec);
        }
        return List.copyOf(out);
    }

    private static Spec parseEntry(Map<?, ?> map, String defaultMat) {
        for (Object kObj : map.keySet()) {
            String k = String.valueOf(kObj);
            if (!ALLOWED_SPEC_KEYS.contains(k)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + "." + k, "unknown roof_ridge_components key '" + k + "'");
            }
        }
        Role role = Role.parse(map.get("role"));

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
        double spacing = parseDoubleInRange(map.get("spacing"), 2.0, MIN_SPACING, MAX_SPACING, PARAM_KEY + ".spacing");
        Object endStyleRaw = aliasValue(map, "end_style", "endStyle");
        EndStyle endStyle = EndStyle.parse(endStyleRaw);
        Object strictRaw = aliasValue(map, "strict_attachment", "strictAttachment");
        boolean strict = parseStrictBool(strictRaw, true, PARAM_KEY + ".strict_attachment");
        List<String> targetEdges = parseStringList(aliasValue(map, "target_edges", "targetEdges"), PARAM_KEY + ".target_edges");
        List<String> targetEdgeKinds = parseStringList(aliasValue(map, "target_edge_kinds", "targetEdgeKinds"), PARAM_KEY + ".target_edge_kinds");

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

        // C.3 Task 0.5: Locked BlockState vs profile conflict & real Minecraft registry verification (no silent fallback!).
        boolean lockedMaterial = material.contains("[");
        String matBaseLower = (lockedMaterial ? material.substring(0, material.indexOf('[')) : material).toLowerCase(Locale.ROOT);
        if (profile == Profile.WALL_CREST) {
            if (lockedMaterial && !matBaseLower.endsWith("_wall")) {
                throw RoofGeometryContract.conflict(PARAM_KEY + ".profile",
                        "locked BlockState '" + material + "' conflicts with profile=wall_crest");
            }
            if (!matBaseLower.endsWith("_wall")) {
                String wallVariant = resolveRegisteredWallVariant(material);
                if (wallVariant == null) {
                    throw RoofGeometryContract.unsupported(PARAM_KEY + ".profile",
                            RoofGeometryContract.ParameterSupport.CONDITIONAL,
                            "profile=wall_crest requires a registered *_wall block or material family with a registered wall variant; got " + material);
                }
                material = wallVariant;
            }
        }
        if (profile == Profile.SLAB_CAP && capMaterial == null) {
            if (lockedMaterial && !matBaseLower.endsWith("_slab")) {
                throw RoofGeometryContract.conflict(PARAM_KEY + ".profile",
                        "locked BlockState '" + material + "' conflicts with profile=slab_cap");
            }
            if (!matBaseLower.endsWith("_slab")) {
                String slabVariant = resolveRegisteredSlabVariant(material);
                if (slabVariant == null) {
                    throw RoofGeometryContract.unsupported(PARAM_KEY + ".profile",
                            RoofGeometryContract.ParameterSupport.CONDITIONAL,
                            "profile=slab_cap requires a registered *_slab variant (or explicit cap_material); got " + material);
                }
            }
        }
        return new Spec(role, material, capMaterial, profile, mode, height, width, widthAuthored,
                spacing, endStyle, strict, strictRaw != null, targetEdges, targetEdgeKinds);
    }

    /** Resolve a wall variant AND verify it actually exists in the Minecraft block registry (C.3 Task 0.5). */
    public static String resolveRegisteredWallVariant(String material) {
        String candidate = resolveWallVariant(material);
        if (candidate == null) return null;
        return isRegisteredBlockState(candidate) ? candidate : null;
    }

    /** Resolve a slab variant AND verify it actually exists in the Minecraft block registry (C.3 Task 0.5). */
    public static String resolveRegisteredSlabVariant(String material) {
        if (material == null) return null;
        String base = material.contains("[") ? material.substring(0, material.indexOf('[')) : material;
        if (base.toLowerCase(Locale.ROOT).endsWith("_slab")) {
            return isRegisteredBlockState(material) ? material : null;
        }
        String slab = MaterialBlockFamily.slab(base);
        if (slab == null) {
            slab = switch (base.toLowerCase(Locale.ROOT)) {
                case "minecraft:copper_block", "copper_block" -> "minecraft:cut_copper_slab";
                case "minecraft:exposed_copper", "exposed_copper" -> "minecraft:exposed_cut_copper_slab";
                case "minecraft:weathered_copper", "weathered_copper" -> "minecraft:weathered_cut_copper_slab";
                case "minecraft:oxidized_copper", "oxidized_copper" -> "minecraft:oxidized_cut_copper_slab";
                default -> null;
            };
        }
        if (slab == null) return null;
        return isRegisteredBlockState(slab) ? slab : null;
    }

    /** Verify a BlockState string resolves cleanly in the live Minecraft registry (valid ID + valid properties). */
    public static boolean isRegisteredBlockState(String blockState) {
        if (blockState == null || blockState.isBlank()) return false;
        try {
            String trimmed = blockState.trim();
            int bracket = trimmed.indexOf('[');
            String baseId = bracket >= 0 ? trimmed.substring(0, bracket) : trimmed;
            if (!baseId.contains(":")) baseId = "minecraft:" + baseId;
            net.minecraft.util.Identifier id = net.minecraft.util.Identifier.tryParse(baseId);
            if (id == null || !net.minecraft.registry.Registries.BLOCK.containsId(id)) {
                return false;
            }
            var block = net.minecraft.registry.Registries.BLOCK.get(id);
            if (bracket >= 0) {
                if (!trimmed.endsWith("]")) return false;
                String propsStr = trimmed.substring(bracket + 1, trimmed.length() - 1).trim();
                if (!propsStr.isEmpty()) {
                    var sm = block.getStateManager();
                    for (String pair : propsStr.split(",")) {
                        String[] kv = pair.split("=", 2);
                        if (kv.length != 2) return false;
                        var prop = sm.getProperty(kv[0].trim());
                        if (prop == null || prop.parse(kv[1].trim()).isEmpty()) return false;
                    }
                }
            }
            return BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, 0, 0, 0, trimmed)) != null;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** Candidate wall block variant lookup for WALL_CREST profile. */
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
        boolean hasS = map.containsKey(snake) && map.get(snake) != null;
        boolean hasC = map.containsKey(camel) && map.get(camel) != null;
        if (hasS && hasC) {
            Object vs = map.get(snake);
            Object vc = map.get(camel);
            boolean eq;
            if (vs instanceof String ss && vc instanceof String sc) {
                eq = ss.trim().equalsIgnoreCase(sc.trim());
            } else {
                eq = vs.getClass().equals(vc.getClass()) && Objects.equals(vs, vc);
            }
            if (!eq) {
                throw RoofGeometryContract.conflict(PARAM_KEY + "." + snake,
                        "conflicting aliases '" + snake + "' and '" + camel + "'");
            }
        }
        return hasS ? map.get(snake) : (hasC ? map.get(camel) : null);
    }

    private static List<String> parseStringList(Object raw, String path) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) {
            throw RoofGeometryContract.invalid(path, "must be a JSON array of non-blank strings");
        }
        List<String> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (!(o instanceof String s) || s.isBlank()) {
                throw RoofGeometryContract.invalid(path, "each entry must be a non-blank string");
            }
            out.add(s.trim());
        }
        return List.copyOf(out);
    }

    private static String requireNonBlankBlock(Object raw, String path) {
        if (!(raw instanceof String s) || s.isBlank()) {
            throw RoofGeometryContract.invalid(path, "must be a non-blank Minecraft block id string");
        }
        String trimmed = s.trim();
        return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
    }

    private static String normalizeBlock(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String t = raw.trim();
        return t.contains(":") ? t : "minecraft:" + t;
    }

    private static int parseIntInRange(Object raw, int def, int min, int max, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean) throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
        if (raw instanceof Number n) {
            double d = n.doubleValue();
            if (!Double.isFinite(d) || d != Math.rint(d) || d < min || d > max) {
                throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
            }
            return (int) d;
        }
        throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
    }

    private static double parseDoubleInRange(Object raw, double def, double min, double max, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean) throw RoofGeometryContract.invalid(path, "must be a finite number in [" + min + ", " + max + "]");
        if (raw instanceof Number n) {
            double v = n.doubleValue();
            if (!Double.isFinite(v) || v < min || v > max) {
                throw RoofGeometryContract.invalid(path, "must be in [" + min + ", " + max + "]");
            }
            return v;
        }
        throw RoofGeometryContract.invalid(path, "must be a finite number in [" + min + ", " + max + "]");
    }

    private static boolean parseStrictBool(Object raw, boolean def, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean b) return b;
        throw RoofGeometryContract.invalid(path, "must be a boolean (true or false)");
    }
}
