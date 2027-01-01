package com.formacraft.common.style;

import com.formacraft.FormacraftMod;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.model.build.BuildingStyle;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * StyleGenomeRegistry：从 resources 加载风格基因配置（json），并按 BuildingStyle 提供默认映射。
 */
public final class StyleGenomeRegistry {
    private StyleGenomeRegistry() {}

    private static final Map<String, StyleGenome> CACHE = new ConcurrentHashMap<>();

    public static StyleGenome forCatalogProfile(String id, BuildingStyle fallback) {
        String genome = id == null ? null : Manifest.GENOMES.get(id.trim().toLowerCase(java.util.Locale.ROOT));
        return genome == null ? forStyle(fallback) : load(genome);
    }

    private static final class Manifest {
        static final Map<String, String> GENOMES = read();

        private static Map<String, String> read() {
            var ids = new java.util.HashMap<String, String>();
            try (var in = UserStylePacks.open("/assets/formacraft/style_profiles/style_pack_manifest_v1.json")) {
                if (in == null) return Map.of();
                var root = com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (var row : root.getAsJsonObject().getAsJsonArray("styles")) {
                    var entry = row.getAsJsonObject();
                    if (!entry.has("style_id") || !entry.has("genome_id")) continue;
                    String genome = entry.get("genome_id").getAsString().trim();
                    if (genome.matches("[a-zA-Z0-9_-]+")) {
                        ids.put(entry.get("style_id").getAsString().trim().toLowerCase(java.util.Locale.ROOT), genome);
                    }
                }
            } catch (java.io.IOException | RuntimeException ex) {
                FormacraftMod.LOGGER.warn("Cannot read style pack manifest", ex);
            }
            return Map.copyOf(ids);
        }
    }

    public static StyleGenome forStyle(BuildingStyle style) {
        if (style == null) return load("default");
        return switch (style) {
            case ASIAN -> load("mingqing_official");
            case MEDIEVAL -> load("medieval_stone");
            case MODERN -> load("modern_minimal");
            case FUTURISTIC -> load("futuristic_clean");
            case RUSTIC -> load("rustic_wood");
            case DEFAULT -> load("default");
        };
    }

    public static StyleGenome load(String id) {
        if (id == null || id.isBlank()) id = "default";
        final String key = id.trim();
        return CACHE.computeIfAbsent(key, StyleGenomeRegistry::loadFromResources);
    }

    private static StyleGenome loadFromResources(String id) {
        String path = "/assets/formacraft/style_genomes/" + id + ".json";
        try (InputStream in = UserStylePacks.open(path)) {
            if (in == null) {
                FormacraftMod.LOGGER.warn("StyleGenome not found on classpath: {}", path);
                StyleGenome g = new StyleGenome();
                g.id = id;
                g.name = id;
                return g;
            }
            StyleGenome g = JsonUtil.get().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), StyleGenome.class);
            if (g != null) {
                if (g.id == null || g.id.isBlank()) g.id = id;
                return g;
            }
        } catch (Throwable t) {
            FormacraftMod.LOGGER.warn("Failed to load StyleGenome: {}", path, t);
        }
        StyleGenome g = new StyleGenome();
        g.id = id;
        g.name = id;
        return g;
    }
}


