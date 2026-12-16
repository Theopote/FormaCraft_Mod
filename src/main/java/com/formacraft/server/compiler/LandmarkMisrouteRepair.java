package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.LlmPlan;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Diagnose the known office-ring misroute without selecting a landmark executor.
 * Request tags and ASSEMBLY/FBD representation alone do not prove a mismatch.
 */
final class LandmarkMisrouteRepair {
    private LandmarkMisrouteRepair() {}

    static LlmPlan apply(LlmPlan plan) {
        if (plan == null || plan.hasCapabilityGap() || plan.components() == null || plan.components().isEmpty()) return plan;
        String landmark = detectLandmark(plan);
        if (landmark == null) return plan;
        if (alreadyLandmarkRouted(plan, landmark)) {
            return plan;
        }
        if (!hasOfficeRingAssembly(plan)) return plan;

        FormacraftMod.LOGGER.info(
                "LandmarkMisrouteRepair: refusing silent STRUCTURE rewrite for landmark={}", landmark);
        return PlanComponentRewrite.withCapabilityGap(plan, new CapabilityGap(
                "E_LANDMARK_ROUTE_UNSUPPORTED",
                "地标「" + landmark + "」方案含 office_ring 办公环构件，可能与地标意图不符。"
                        + "已保留原方案和尺寸，请核对构件用途后重新规划。",
                "LandmarkMisrouteRepair",
                List.of(
                        "Keep authored height/width on the open composition",
                        "Or opt in with module_id / typology: / preset: for " + landmark
                                + " and route to STRUCTURE",
                        "Re-plan landmark geometry without office/atrium rings")));
    }

    /** True only when a STRUCTURE executor already carries the landmark module_id. */
    private static boolean alreadyLandmarkRouted(LlmPlan plan, String landmark) {
        for (Component c : plan.components()) {
            if (c == null || c.params() == null) continue;
            if (!"STRUCTURE".equalsIgnoreCase(c.componentType())) continue;
            Object module = c.params().get("module_id");
            if (module != null && landmark.equalsIgnoreCase(String.valueOf(module))) {
                return true;
            }
        }
        return false;
    }

    // NONBINDING_HINT: diagnose only the known assembly signature. Generic
    // ring IDs, FBD programs and landmark labels are valid in open compositions.
    private static boolean hasOfficeRingAssembly(LlmPlan plan) {
        for (Component c : plan.components()) {
            if (c == null || c.params() == null || !"ASSEMBLY".equalsIgnoreCase(c.componentType())) continue;
            if ("office_ring".equalsIgnoreCase(String.valueOf(c.params().get("component_id")))) return true;
        }
        return false;
    }

    private static String detectLandmark(LlmPlan plan) {
        String blob = detectionBlob(plan);
        if (blob.contains("eiffel") || blob.contains("埃菲尔") || blob.contains("艾菲尔")) {
            return "eiffel_tower";
        }
        return null;
    }

    /** Request text + distinguishing features + component ids for landmark name detection. */
    private static String detectionBlob(LlmPlan plan) {
        StringBuilder sb = new StringBuilder(requestTextBlob(plan));
        if (plan.distinguishingFeatures() != null) {
            for (String f : plan.distinguishingFeatures()) {
                if (f != null) sb.append(f).append(' ');
            }
        }
        if (plan.playerFidelityNoticeZh() != null) {
            sb.append(plan.playerFidelityNoticeZh()).append(' ');
        }
        if (plan.components() != null) {
            for (Component c : plan.components()) {
                if (c == null) continue;
                if (c.features() != null) {
                    for (String f : c.features()) {
                        if (f != null) sb.append(f).append(' ');
                    }
                }
                if (c.params() != null) {
                    for (String key : List.of("component_id", "module_id", "landmark", "reference_landmark")) {
                        Object v = c.params().get(key);
                        if (v != null) sb.append(v).append(' ');
                    }
                }
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** Player/server request text only — not component params. */
    private static String requestTextBlob(LlmPlan plan) {
        StringBuilder sb = new StringBuilder();
        if (plan.planMeta() != null) {
            Object text = plan.planMeta().get("request_intent_text");
            if (text != null) sb.append(text).append(' ');
            Object ri = plan.planMeta().get("request_intent");
            if (ri instanceof Map<?, ?> map && map.get("original_text") != null) {
                sb.append(map.get("original_text")).append(' ');
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }
}
