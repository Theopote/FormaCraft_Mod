package com.formacraft.server.generation.structure;

import com.formacraft.common.facade.rhythm.RepeatingPattern;
import com.formacraft.common.facade.rhythm.RepeatingPatternDefaults;
import com.formacraft.common.facade.rhythm.RepeatingPatternParser;
import com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.style.StyleGenome;
import com.formacraft.common.style.profile.StyleProfile;

import java.util.HashMap;
import java.util.Map;

/**
 * Builds rhythm planner params for {@link HouseGenerator} from BuildingSpec / profile / genome.
 */
public final class HouseRhythmParams {

    private HouseRhythmParams() {}

    public static Map<String, Object> build(BuildingSpec spec, StyleProfile profile, StyleGenome genome) {
        return build(spec, profile, genome, 0);
    }

    private static Map<String, Object> build(BuildingSpec spec, StyleProfile profile, StyleGenome genome, int span) {
        Map<String, Object> params = new HashMap<>();
        if (spec != null && spec.getExtra() != null) {
            copyIfPresent(spec.getExtra(), params, "repeating_pattern", "repeatingPattern");
            copyIfPresent(spec.getExtra(), params, "rhythm_preset", "rhythmPreset", "facade_rhythm_preset");
            copyIfPresent(spec.getExtra(), params, "rhythm");
            copyIfPresent(spec.getExtra(), params, "facade_profile", "facadeProfile", "facade");
        }
        if (profile != null && profile.details() != null) {
            if (!params.containsKey("facade_profile") && profile.details().facadeProfile != null) {
                params.put("facade_profile", profile.details().facadeProfile.trim());
            }
        }
        if (!params.containsKey("rhythm")) {
            String rhythm = rhythmFromSpecGenome(spec);
            if (rhythm != null) {
                params.put("rhythm", rhythm);
            }
        }
        if (RepeatingPatternParser.parse(params) == null && !ComponentFacadeRhythmPlanner.hasPresetHint(params)) {
            java.util.Map<String, Object> hintLike = new java.util.HashMap<>();
            if (spec != null && spec.getExtra() != null) {
                Object typology = spec.getExtra().get("typology");
                if (typology != null) {
                    hintLike.put("typology", typology);
                }
            }
            if (profile != null && profile.id() != null) {
                hintLike.putIfAbsent("typology", profile.id());
            }
            RepeatingPattern suggested = RepeatingPatternDefaults.suggestFromHints(hintLike, null);
            if (suggested == null) {
                // Leave the plan inactive so both axes use the requested window spacing.
                // A zero ratio disables windows separately and keeps the default timber grid.
                if (spec != null && spec.getStyleOptions() != null
                        && spec.getStyleOptions().hasWindowRatio()
                        && spec.getStyleOptions().getWindowRatio() > 0) return params;
                if (span >= 6) params.put("center_default_bays", true);
                suggested = RepeatingPattern.classicalPilasterBay();
            }
            params.put("repeating_pattern", RepeatingPatternParser.toParamsMap(suggested));
        }
        return params;
    }

    public static ComponentFacadeRhythmPlanner.RhythmPlan resolveWidthPlan(
            BuildingSpec spec, StyleProfile profile, StyleGenome genome, int width) {
        return resolveAxis(spec, profile, genome, width);
    }

    public static ComponentFacadeRhythmPlanner.RhythmPlan resolveDepthPlan(
            BuildingSpec spec, StyleProfile profile, StyleGenome genome, int depth) {
        return resolveAxis(spec, profile, genome, depth);
    }

    private static ComponentFacadeRhythmPlanner.RhythmPlan resolveAxis(
            BuildingSpec spec, StyleProfile profile, StyleGenome genome, int span) {
        var params = build(spec, profile, genome, span);
        var plan = ComponentFacadeRhythmPlanner.resolve(null, params, span);
        if (!params.containsKey("center_default_bays") || !plan.active()) return plan;

        // Mirror the leading half of the default bay, absorbing any remainder at the center.
        var windows = (java.util.BitSet) plan.windowAxes().clone();
        var posts = (java.util.BitSet) plan.pilasterAxes().clone();
        var entrance = (java.util.BitSet) plan.entranceBayWindowAxes().clone();
        windows.clear(1);
        entrance.clear(1);
        posts.set(1);
        for (int i = 1; i < span / 2; i++) {
            int opposite = span - 1 - i;
            windows.set(opposite, windows.get(i));
            posts.set(opposite, posts.get(i));
            entrance.set(opposite, entrance.get(i));
        }
        if (windows.isEmpty()) {
            int first = (span - 1) / 2;
            int end = span / 2 + 1;
            windows.set(first, end);
            posts.clear(first, end);
            entrance.set(first, end);
        }
        return new ComponentFacadeRhythmPlanner.RhythmPlan(span, windows, posts, entrance, plan.presetId());
    }

    private static String rhythmFromSpecGenome(BuildingSpec spec) {
        if (spec == null || spec.getExtra() == null) {
            return null;
        }
        Object genomeRaw = spec.getExtra().get("genome");
        if (!(genomeRaw instanceof Map<?, ?> genomeMap)) {
            return null;
        }
        Object formRaw = genomeMap.get("form");
        if (!(formRaw instanceof Map<?, ?> formMap)) {
            return null;
        }
        Object rhythm = formMap.get("rhythm");
        if (rhythm == null) {
            return null;
        }
        String s = String.valueOf(rhythm).trim();
        return s.isEmpty() ? null : s;
    }

    private static void copyIfPresent(Map<String, Object> src, Map<String, Object> dst, String... keys) {
        Object v = first(src, keys);
        if (v != null) {
            dst.put(keys[0], v);
        }
    }

    private static Object first(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            Object v = map.get(key);
            if (v != null) {
                return v;
            }
        }
        return null;
    }
}
