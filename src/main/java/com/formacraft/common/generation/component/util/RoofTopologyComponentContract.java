package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Generic topology-bound architectural component contract (Phase 02.4.3-C.4, Tasks 1–5).
 *
 * <p>Opt-in only via {@code roof_topology_components} on {@code ROOF} components (or explicit
 * {@code "none"} opt-out). Supports:
 * <ul>
 *   <li>{@code gable_infill}: real roof-boundary + slope-surface region fill (skipping host walls &amp; openings).</li>
 *   <li>{@code eave_trim} / {@code edge_sweep}: generic profile sweep along outer/inner eaves, gable edges, or ridges.</li>
 *   <li>{@code component_array}: arc-length spaced atomic instances along topology edges (generic or AssetLibrary).</li>
 *   <li>{@code library_instance}: AssetLibrary prefab placement on vertices or edges with rotation &amp; mirroring.</li>
 * </ul>
 * Zero cultural keyword triggers and zero silent defaults.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofTopologyComponentContract {
    public static final String PARAM_KEY = "roof_topology_components";
    public static final int MAX_SPECS = 16;

    public enum Kind {
        GABLE_INFILL,
        EAVE_TRIM,
        EDGE_SWEEP,
        COMPONENT_ARRAY,
        LIBRARY_INSTANCE
    }

    public enum AttachmentDomain {
        FACE,
        EDGE,
        VERTEX
    }

    public enum SweepProfile {
        RECTANGULAR,
        STEPPED,
        SLAB_CAP
    }

    public enum EndpointPolicy {
        INCLUDE,
        EXCLUDE,
        ENDS_ONLY
    }

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "kind", "attachment_domain", "target_ids", "target_edge_kinds",
            "material", "profile", "width", "height", "spacing", "endpoint_policy",
            "vertical_offset", "outward_offset", "mirror_x", "rotation_steps",
            "asset_id", "material_overrides", "strict_attachment"
    );

    public record Spec(
            Kind kind,
            AttachmentDomain attachmentDomain,
            List<String> targetIds,
            List<String> targetEdgeKinds,
            String material,
            SweepProfile profile,
            int width,
            int height,
            double spacing,
            EndpointPolicy endpointPolicy,
            int verticalOffset,
            int outwardOffset,
            boolean mirrorX,
            int rotationSteps,
            String assetId,
            Map<String, String> materialOverrides,
            boolean strictAttachment
    ) {
        public Spec {
            targetIds = targetIds == null ? List.of() : List.copyOf(targetIds);
            targetEdgeKinds = targetEdgeKinds == null ? List.of() : List.copyOf(targetEdgeKinds);
            materialOverrides = materialOverrides == null ? Map.of() : Map.copyOf(materialOverrides);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind.name().toLowerCase(Locale.ROOT));
            m.put("attachment_domain", attachmentDomain.name().toLowerCase(Locale.ROOT));
            if (!targetIds.isEmpty()) m.put("target_ids", targetIds);
            if (!targetEdgeKinds.isEmpty()) m.put("target_edge_kinds", targetEdgeKinds);
            if (material != null && !material.isBlank()) m.put("material", material);
            m.put("profile", profile.name().toLowerCase(Locale.ROOT));
            m.put("width", width);
            m.put("height", height);
            m.put("spacing", spacing);
            m.put("endpoint_policy", endpointPolicy.name().toLowerCase(Locale.ROOT));
            m.put("vertical_offset", verticalOffset);
            m.put("outward_offset", outwardOffset);
            m.put("mirror_x", mirrorX);
            m.put("rotation_steps", rotationSteps);
            if (assetId != null && !assetId.isBlank()) m.put("asset_id", assetId);
            if (!materialOverrides.isEmpty()) m.put("material_overrides", materialOverrides);
            m.put("strict_attachment", strictAttachment);
            return m;
        }
    }

    private RoofTopologyComponentContract() {}

    public static List<Spec> parse(Map<String, Object> params, String fallbackMaterial) {
        if (params == null || !params.containsKey(PARAM_KEY)) return List.of();
        Object raw = params.get(PARAM_KEY);
        if (raw == null) return List.of();
        if (raw instanceof String s) {
            if ("none".equalsIgnoreCase(s.trim()) || s.trim().isEmpty()) return List.of();
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a JSON array of component specs or 'none'");
        }
        if (!(raw instanceof List<?> list)) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a JSON array of component specs or 'none'");
        }
        if (list.size() > MAX_SPECS) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "exceeds maximum of " + MAX_SPECS + " specs");
        }
        List<Spec> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String path = PARAM_KEY + "[" + i + "]";
            if (!(list.get(i) instanceof Map<?, ?> rawMap)) {
                throw RoofGeometryContract.invalid(path, "must be a JSON object");
            }
            Map<String, Object> map = new LinkedHashMap<>();
            for (var e : rawMap.entrySet()) {
                String k = String.valueOf(e.getKey()).trim();
                if (!ALLOWED_KEYS.contains(k)) {
                    throw RoofGeometryContract.invalid(path + "." + k, "unknown roof_topology_components key");
                }
                map.put(k, e.getValue());
            }
            out.add(parseOne(map, path, fallbackMaterial));
        }
        return List.copyOf(out);
    }

    private static Spec parseOne(Map<String, Object> m, String path, String fallbackMaterial) {
        Kind kind = parseKind(m.get("kind"), path + ".kind");
        AttachmentDomain domain = m.containsKey("attachment_domain")
                ? parseDomain(m.get("attachment_domain"), path + ".attachment_domain")
                : defaultDomainFor(kind);
        List<String> targetIds = parseStringList(m.get("target_ids"), path + ".target_ids");
        List<String> targetEdgeKinds = parseEdgeKinds(m.get("target_edge_kinds"), path + ".target_edge_kinds");

        String assetId = m.containsKey("asset_id") && m.get("asset_id") != null
                ? String.valueOf(m.get("asset_id")).trim() : null;
        if (kind == Kind.LIBRARY_INSTANCE && (assetId == null || assetId.isEmpty())) {
            throw RoofGeometryContract.invalid(path + ".asset_id", "library_instance requires a non-empty asset_id");
        }

        String material = null;
        if (m.containsKey("material") && m.get("material") != null) {
            material = String.valueOf(m.get("material")).trim();
            if (material.isEmpty() || !RoofRidgeComponentContract.isRegisteredBlockState(material)) {
                throw RoofGeometryContract.invalid(path + ".material",
                        "unregistered or invalid Minecraft BlockState: " + material);
            }
        } else if (assetId == null || assetId.isEmpty()) {
            material = fallbackMaterial;
            if (material == null || material.isBlank()) {
                throw RoofGeometryContract.invalid(path + ".material", "material is required when asset_id is absent");
            }
        }

        SweepProfile profile = m.containsKey("profile")
                ? parseProfile(m.get("profile"), path + ".profile")
                : SweepProfile.RECTANGULAR;
        int width = parseIntInRange(m.get("width"), 1, 1, 3, path + ".width");
        int height = parseIntInRange(m.get("height"), 1, 1, 6, path + ".height");
        double spacing = parseDoubleInRange(m.get("spacing"), 3.0, 1.0, 32.0, path + ".spacing");
        EndpointPolicy endpointPolicy = m.containsKey("endpoint_policy")
                ? parseEndpointPolicy(m.get("endpoint_policy"), path + ".endpoint_policy")
                : EndpointPolicy.INCLUDE;
        int verticalOffset = parseIntInRange(m.get("vertical_offset"), 0, -4, 4, path + ".vertical_offset");
        int outwardOffset = parseIntInRange(m.get("outward_offset"), 0, -2, 2, path + ".outward_offset");
        boolean mirrorX = parseBool(m.get("mirror_x"), false, path + ".mirror_x");
        int rotationSteps = parseIntInRange(m.get("rotation_steps"), 0, 0, 3, path + ".rotation_steps");
        boolean strict = parseBool(m.get("strict_attachment"), true, path + ".strict_attachment");

        Map<String, String> overrides = new LinkedHashMap<>();
        if (m.containsKey("material_overrides") && m.get("material_overrides") != null) {
            if (!(m.get("material_overrides") instanceof Map<?, ?> om)) {
                throw RoofGeometryContract.invalid(path + ".material_overrides", "must be a JSON object");
            }
            for (var oe : om.entrySet()) {
                String k = String.valueOf(oe.getKey()).trim();
                String v = oe.getValue() == null ? "" : String.valueOf(oe.getValue()).trim();
                if (v.isEmpty() || !RoofRidgeComponentContract.isRegisteredBlockState(v)) {
                    throw RoofGeometryContract.invalid(path + ".material_overrides." + k,
                            "unregistered Minecraft BlockState: " + v);
                }
                overrides.put(k, v);
            }
        }

        return new Spec(kind, domain, targetIds, targetEdgeKinds, material, profile, width, height,
                spacing, endpointPolicy, verticalOffset, outwardOffset, mirrorX, rotationSteps,
                assetId, overrides, strict);
    }

    private static AttachmentDomain defaultDomainFor(Kind kind) {
        return switch (kind) {
            case GABLE_INFILL -> AttachmentDomain.FACE;
            case EAVE_TRIM, EDGE_SWEEP, COMPONENT_ARRAY -> AttachmentDomain.EDGE;
            case LIBRARY_INSTANCE -> AttachmentDomain.VERTEX;
        };
    }

    private static Kind parseKind(Object raw, String path) {
        if (raw == null) throw RoofGeometryContract.invalid(path, "kind is required");
        try {
            return Kind.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw RoofGeometryContract.invalid(path, "unsupported kind: " + raw);
        }
    }

    private static AttachmentDomain parseDomain(Object raw, String path) {
        try {
            return AttachmentDomain.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw RoofGeometryContract.invalid(path, "unsupported attachment_domain: " + raw);
        }
    }

    private static SweepProfile parseProfile(Object raw, String path) {
        try {
            return SweepProfile.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw RoofGeometryContract.invalid(path, "unsupported profile: " + raw);
        }
    }

    private static EndpointPolicy parseEndpointPolicy(Object raw, String path) {
        try {
            return EndpointPolicy.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw RoofGeometryContract.invalid(path, "unsupported endpoint_policy: " + raw);
        }
    }

    private static List<String> parseStringList(Object raw, String path) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) throw RoofGeometryContract.invalid(path, "must be a JSON array of strings");
        List<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            String s = item == null ? "" : String.valueOf(item).trim();
            if (s.isEmpty()) throw RoofGeometryContract.invalid(path, "must not contain blank strings");
            out.add(s);
        }
        return List.copyOf(out);
    }

    private static List<String> parseEdgeKinds(Object raw, String path) {
        List<String> rawList = parseStringList(raw, path);
        List<String> out = new ArrayList<>(rawList.size());
        for (String s : rawList) {
            String u = s.toUpperCase(Locale.ROOT);
            try {
                RoofTopology.EdgeKind.valueOf(u);
                out.add(u);
            } catch (IllegalArgumentException e) {
                throw RoofGeometryContract.invalid(path, "unknown EdgeKind: " + s);
            }
        }
        return List.copyOf(out);
    }

    private static int parseIntInRange(Object raw, int def, int min, int max, String path) {
        if (raw == null) return def;
        if (!(raw instanceof Number n)) throw RoofGeometryContract.invalid(path, "must be an integer");
        double d = n.doubleValue();
        if (!Double.isFinite(d) || Math.floor(d) != d || d < min || d > max) {
            throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
        }
        return (int) d;
    }

    private static double parseDoubleInRange(Object raw, double def, double min, double max, String path) {
        if (raw == null) return def;
        if (!(raw instanceof Number n)) throw RoofGeometryContract.invalid(path, "must be a number");
        double d = n.doubleValue();
        if (!Double.isFinite(d) || d < min || d > max) {
            throw RoofGeometryContract.invalid(path, "must be in [" + min + ", " + max + "]");
        }
        return d;
    }

    private static boolean parseBool(Object raw, boolean def, String path) {
        if (raw == null) return def;
        if (raw instanceof Boolean b) return b;
        throw RoofGeometryContract.invalid(path, "must be a boolean");
    }
}
