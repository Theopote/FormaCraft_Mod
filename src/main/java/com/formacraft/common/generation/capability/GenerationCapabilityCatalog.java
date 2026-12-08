package com.formacraft.common.generation.capability;

import com.formacraft.common.generation.component.ComponentGeneratorRegistry;
import com.formacraft.common.generation.component.util.RoofTypeCatalog;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.typology.StructuralTypologyRegistry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Machine-readable generation capability snapshot derived from live registries.
 * Python stage-B precheck and LLM planning must consume this contract — do not
 * hand-maintain a divergent prompt-only table.
 */
public final class GenerationCapabilityCatalog {

    public static final String SCHEMA = "formacraft.generation_capability.v1";
    public static final int VERSION = 1;

    /** Bodies that may own hosted satellites (mirrors building_contract owners). */
    public static final List<String> HOSTABLE_COMPONENT_TYPES = List.of(
            "MASS_MAIN", "TOWER", "MASS_WING", "SIDE_WING", "MASS_ANCILLARY", "MASS_SECONDARY",
            "TERRACE", "COURTYARD", "COURTYARD_SPACE", "GATE", "GATE_STRUCTURE",
            "STRUCTURE", "MODULE", "FOUNDATION", "PLAZA", "PAVING", "PATH", "ROAD", "KEEP",
            "WALL"
    );

    /** Satellites that require a resolvable host_id. */
    public static final List<String> HOSTED_COMPONENT_TYPES = List.of(
            "ROOF", "ROOF_STRUCTURE", "FOUNDATION", "FACADE_WINDOWS", "FACADE", "ENTRANCE",
            "ENTRANCE_CANOPY", "CROWN", "CUPOLA", "DOME", "MASS_SECONDARY", "DECOR_DETAIL",
            "BALCONY", "TERRACE", "STRUCTURE", "ASSEMBLY"
    );

    /**
     * Planner tokens → executable roof_type. Keep in sync with {@link RoofTypeCatalog}
     * aliases; unknown tokens are rejected unless mapped here.
     *
     * <p>Uses an insertion-ordered map so the generated catalog asset is byte-reproducible.
     */
    public static final Map<String, String> ROOF_ALIASES = buildRoofAliases();

    private static Map<String, String> buildRoofAliases() {
        Map<String, String> aliases = new LinkedHashMap<>();
        aliases.put("irimoya", "xieshan");
        aliases.put("iri_moya", "xieshan");
        aliases.put("iri-moya", "xieshan");
        aliases.put("入母屋", "xieshan");
        aliases.put("入母屋造", "xieshan");
        aliases.put("hip_and_gable", "xieshan");
        aliases.put("hip-gable", "xieshan");
        aliases.put("hip_gable", "xieshan");
        aliases.put("歇山", "xieshan");
        aliases.put("庑殿", "hip");
        aliases.put("wu_dian", "hip");
        aliases.put("wudian", "hip");
        aliases.put("四坡", "hip");
        aliases.put("悬山", "xuanshan");
        aliases.put("硬山", "yingshan");
        aliases.put("双坡", "double_gable");
        aliases.put("gabled", "gable");
        aliases.put("hipped", "hip");
        aliases.put("pyramidal", "pyramid");
        aliases.put("conical", "cone");
        aliases.put("domed", "dome");
        return java.util.Collections.unmodifiableMap(aliases);
    }

    private GenerationCapabilityCatalog() {}

    /** Build a JSON-serializable catalog from live Java registries. */
    public static Map<String, Object> build() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", SCHEMA);
        root.put("version", VERSION);
        root.put("component_types", componentTypes());
        root.put("hostable_component_types", new ArrayList<>(HOSTABLE_COMPONENT_TYPES));
        root.put("hosted_component_types", new ArrayList<>(HOSTED_COMPONENT_TYPES));
        root.put("roof", roofSection());
        root.put("typologies", typologyIds());
        root.put("building_classes", buildingClasses());
        root.put("architectural_capabilities", architecturalCapabilities());
        return root;
    }

    /**
     * Phase 02.4.3-E.1 Task 0.3: Machine-readable architectural capability surface derived from
     * live Java contracts (honest SUPPORTED / PARTIAL / UNSUPPORTED status + diagnostic codes).
     */
    public static List<Map<String, Object>> architecturalCapabilities() {
        List<Map<String, Object>> caps = new ArrayList<>();
        caps.add(capEntry("mass_csg", "MASS_MAIN",
                List.of("plan_type", "masses", "replace_envelope", "hollow", "wall_block", "floor_block", "protected_spaces"),
                List.of("RECT", "L_SHAPE", "COURTYARD", "CSG_UNION", "CSG_SUBTRACT"),
                List.of("unhosted_overlapping_peer_masses_without_intentional_interlock", "unsupported_gravity_blocks"),
                "SUPPORTED", List.of("E_MASS_FOOTPRINT_CONFLICT", "E_NET_HEIGHT_CONFLICT")));
        caps.add(capEntry("multi_tier_roof", "ROOF",
                List.of("roof_type", "roof_tier_id", "roof_tier_order", "roof_tier_relation", "upper_host_id", "upper_host_ids",
                        "roof_slope_profile", "roof_corner_lift", "roof_voxel_resolution", "roof_ridge_components", "roof_topology_components"),
                List.of("INDEPENDENT_TIERS", "STACKED_TIERS", "PENETRATED_BY_UPPER_HOST", "COMPOSITE_INTERSECTION"),
                List.of("legacy_double_eave", "non_structural_upper_host", "vertically_overlapping_stacked_tiers"),
                "SUPPORTED", List.of("E_ROOF_TIER_INVALID", "E_ROOF_GEOMETRY_CONFLICT", "E_ROOF_INTERSECTION_INCOMPLETE", "E_ROOF_COMPONENT_UNSUPPORTED")));
        caps.add(capEntry("inter_tier_attachments", "MASS_MAIN",
                List.of("inter_tier_attachments[colonnade|beam_ring|junction_molding|terrace_railing|wall_cornice|under_eave_array]"),
                List.of("COLUMN_GRID", "BEAM_SPAN", "ROOF_HOST_JUNCTION", "TERRACE_EDGE", "HOST_WALL_BAND", "UNDER_EAVE"),
                List.of("foreign_building_support", "disallowed_per_kind_keys", "disallowed_asset_facing_or_mirror"),
                "SUPPORTED", List.of("E_ROOF_GEOMETRY_INVALID", "E_ROOF_COMPONENT_UNATTACHABLE", "E_ROOF_COMPONENT_UNSUPPORTED")));
        caps.add(capEntry("facade_openings", "FACADE_WINDOWS",
                List.of("window_block", "rhythm", "window_style", "no_windows", "arch_top"),
                List.of("HOST_EXTERIOR_WALLS"),
                List.of("roof_cell_punches"),
                "SUPPORTED", List.of("E_FLAT_ROOF_COVERAGE")));
        caps.add(capEntry("circulation_stairs", "STAIR_SYSTEM",
                List.of("stair_block", "floor_block", "support_block", "direction", "flights"),
                List.of("INTERIOR_VERTICAL_CIRCULATION"),
                List.of("unregistered_explicit_stair_tread"),
                "SUPPORTED", List.of("E_STAIR_COMPONENT_INVALID")));
        caps.add(capEntry("player_asset_snapshot", "INTER_TIER_ATTACHMENT",
                List.of("asset_id", "material_overrides", "rotation_steps", "mirror_x"),
                List.of("BUILTIN_ASSET_LIBRARY", "PLAYER_COMPONENT_SNAPSHOT"),
                List.of("unknown_or_non_executable_asset_id", "disallowed_allowed_facing"),
                "SUPPORTED", List.of("E_ROOF_COMPONENT_UNSUPPORTED")));
        caps.add(capEntry("multi_turn_partial_edit", "PATCH",
                List.of("mode=patch", "patch.blocks", "incremental_components"),
                List.of("BLOCK_PATCH", "INCREMENTAL_COMPONENT"),
                List.of("conversational_arbitrary_component_diff_deferred_to_e3"),
                "PARTIAL", List.of("E_EMPTY_COMPILE")));
        caps.add(capEntry("legacy_double_eave", "ROOF",
                List.of("roof_type=double_eave"),
                List.of(),
                List.of("single_generator_double_eave_frozen_use_independent_multi_tier_roofs"),
                "UNSUPPORTED", List.of("UNSUPPORTED_DOUBLE_EAVE")));
        return List.copyOf(caps);
    }

    private static Map<String, Object> capEntry(
            String id, String componentType, List<String> params, List<String> domains,
            List<String> unsupported, String status, List<String> codes
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("capability_id", id);
        m.put("component_type", componentType);
        m.put("parameters", params);
        m.put("supported_domains", domains);
        m.put("unsupported_combinations", unsupported);
        m.put("support_status", status);
        m.put("diagnostic_codes", codes);
        return m;
    }

    /**
     * Serialize {@link #build()} to a JSON document.
     *
     * <p>The Python backend consumes the exact same file, so the checked-in asset is
     * generated from this method instead of being hand-maintained.
     */
    public static String toJson() {
        return JsonUtil.get().toJson(build());
    }

    /** Write {@link #toJson()} to {@code path} as UTF-8. */
    public static void writeToPath(java.nio.file.Path path) throws java.io.IOException {
        java.nio.file.Path parent = path.getParent();
        if (parent != null) {
            java.nio.file.Files.createDirectories(parent);
        }
        java.nio.file.Files.writeString(path, toJson() + "\n",
                java.nio.charset.StandardCharsets.UTF_8);
    }

    public static String normalizeRoofType(String raw) {
        if (raw == null || raw.isBlank()) {
            return raw;
        }
        String token = raw.trim().toLowerCase(Locale.ROOT);
        String aliased = ROOF_ALIASES.getOrDefault(token, ROOF_ALIASES.getOrDefault(raw.trim(), token));
        if (RoofTypeCatalog.isExecutableExplicit(aliased)) {
            return aliased;
        }
        // Preserve original when neither alias nor executable — caller decides reject/repair.
        return token;
    }

    public static boolean isExecutableRoofType(String raw) {
        if (raw == null || raw.isBlank() || "none".equalsIgnoreCase(raw.trim())) {
            return true;
        }
        String normalized = normalizeRoofType(raw);
        return RoofTypeCatalog.isExecutableExplicit(normalized);
    }

    public static boolean isHostable(String componentType) {
        if (componentType == null || componentType.isBlank()) {
            return false;
        }
        return HOSTABLE_COMPONENT_TYPES.contains(componentType.trim().toUpperCase(Locale.ROOT));
    }

    public static boolean isHosted(String componentType) {
        if (componentType == null || componentType.isBlank()) {
            return false;
        }
        return HOSTED_COMPONENT_TYPES.contains(componentType.trim().toUpperCase(Locale.ROOT));
    }

    private static Map<String, Object> componentTypes() {
        Map<String, Object> out = new LinkedHashMap<>();
        Set<String> registered = new TreeSet<>(ComponentGeneratorRegistry.registeredTypes());
        // STRUCTURE is typology-routed rather than a ComponentGenerator.
        registered.add("STRUCTURE");
        registered.add("MODULE");
        for (String type : registered) {
            Map<String, Object> entry = new LinkedHashMap<>();
            boolean hasGenerator = ComponentGeneratorRegistry.hasGenerator(type);
            if ("STRUCTURE".equals(type) || "MODULE".equals(type)) {
                entry.put("implementation_status", "typology_routed");
            } else if ("ASSEMBLY".equals(type)) {
                entry.put("implementation_status", "fbd_or_empty");
            } else if (hasGenerator) {
                entry.put("implementation_status", "supported");
            } else {
                entry.put("implementation_status", "unsupported");
            }
            entry.put("can_host", isHostable(type));
            entry.put("hosted", isHosted(type));
            if ("STRUCTURE".equals(type)) {
                Map<String, Object> planning = new LinkedHashMap<>();
                planning.put("requires",
                        "typology_id / typology:* feature, OR parametric structure_type "
                                + "(colonnade/truss/spiral/...); empty typology STRUCTURE is invalid");
                planning.put("routes", List.of("native_typology", "parametric_structure_type"));
                entry.put("planning_contract", planning);
            } else if ("MODULE".equals(type)) {
                Map<String, Object> planning = new LinkedHashMap<>();
                planning.put("requires",
                        "explicit non-migrated preset landmark_module / landmark:* only");
                entry.put("planning_contract", planning);
            } else if ("ASSEMBLY".equals(type)) {
                Map<String, Object> planning = new LinkedHashMap<>();
                planning.put("requires",
                        "FBD/assembly program params; otherwise generator returns empty geometry");
                entry.put("planning_contract", planning);
            }
            if ("ROOF".equals(type) || "ROOF_STRUCTURE".equals(type)) {
                entry.put("supported_types_ref", "roof.supported_tokens");
            }
            if ("GATE".equals(type) || "GATE_STRUCTURE".equals(type)) {
                entry.put("output_contract", List.of("through_passage", "wide_shallow_preferred"));
                entry.put("fallback_policy", "accept_mass_with_passage_axis");
            }
            out.put(type, entry);
        }
        return out;
    }

    private static Map<String, Object> roofSection() {
        Map<String, Object> roof = new LinkedHashMap<>();
        List<String> supported = new ArrayList<>(new TreeSet<>(RoofTypeCatalog.SUPPORTED_TOKENS));
        roof.put("supported_tokens", supported);
        Map<String, String> aliases = new LinkedHashMap<>(ROOF_ALIASES);
        roof.put("aliases", aliases);
        roof.put("fallback_policy", "map_alias_then_reject_unknown");
        return roof;
    }

    private static List<String> typologyIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (StructuralTypologyRegistry.TypologyDef def : StructuralTypologyRegistry.listTypologies()) {
            if (def != null && def.id() != null && !def.id().isBlank()) {
                ids.add(def.id());
            }
        }
        return new ArrayList<>(ids);
    }

    private static Map<String, Object> buildingClasses() {
        Map<String, Object> classes = new LinkedHashMap<>();
        classes.put("tower_like", ordered(
                "preferred_components", List.of("STRUCTURE"),
                "preferred_typologies", List.of("dense_eaves_pagoda", "tibetan_stupa"),
                "composition", "single"));
        classes.put("gate", ordered(
                "preferred_components", List.of("GATE", "GATE_STRUCTURE", "STRUCTURE"),
                "accept_mass_proportions", true,
                "composition", "single"));
        classes.put("temple", ordered(
                "preferred_components", List.of("MASS_MAIN", "ROOF"),
                "composition_default", "single",
                "composition_compound_triggers", List.of("建筑群", "院落", "厢房", "配殿", "三进", "两进")));
        classes.put("garden", ordered(
                "preferred_components", List.of("COURTYARD", "PATH", "MASS_MAIN"),
                "composition", "compound"));
        classes.put("generic", ordered(
                "preferred_components", List.of("MASS_MAIN", "ROOF", "ENTRANCE", "FACADE_WINDOWS"),
                "composition", "single"));
        return classes;
    }

    /**
     * Insertion-ordered map. {@link Map#of} randomizes iteration order per JVM run,
     * which would make the generated catalog asset non-reproducible.
     */
    private static Map<String, Object> ordered(Object... keyValuePairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            out.put(String.valueOf(keyValuePairs[i]), keyValuePairs[i + 1]);
        }
        return out;
    }
}
