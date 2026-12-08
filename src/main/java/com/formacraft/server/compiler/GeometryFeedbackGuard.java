package com.formacraft.server.compiler;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.LlmPlan;

import java.util.*;

/**
 * Bounded, provenance-preserving structured LLM geometry feedback &amp; repair guard
 * (Phase 02.4.3-E.1 Task 1).
 *
 * <p>Contract:
 * <ul>
 *   <li>Default maximum automatic repair attempts: {@link #MAX_REPAIR_ATTEMPTS} (= 1). No infinite loops.</li>
 *   <li>Builds structured feedback payload carrying current plan, failed component ID, failed parameter path,
 *       diagnostic code/message, succeeded components, {@code USER_EXPLICIT} locked parameters, and
 *       explicit {@code allowedRepairComponentIds}.</li>
 *   <li>Distinguishes technical reference/geometry errors ({@code TECHNICAL_ERROR}) from user-intent
 *       conflicts ({@code DESIGN_CONFLICT}).</li>
 *   <li>Rejects any repair candidate that mutates {@code USER_EXPLICIT} locked parameters or modifies
 *       unrelated components outside {@code allowedRepairComponentIds}.</li>
 * </ul>
 * Classification: HARD_CONSTRAINT / GEOMETRY.
 */
public final class GeometryFeedbackGuard {
    public static final int MAX_REPAIR_ATTEMPTS = 1;

    private static final Set<String> NON_REPAIRABLE_DESIGN_CODES = Set.of(
            "UNSUPPORTED_DOUBLE_EAVE",
            "E_STAIR_TREAD_HOST_SCOPE"
    );

    public record FeedbackContext(
            LlmPlan currentPlan,
            String failedComponentId,
            String failedParamPath,
            String diagnosticCode,
            String diagnosticMessage,
            List<String> suggestions,
            List<String> succeededComponentIds,
            Map<String, Set<String>> lockedUserParamsByComponent,
            Set<String> allowedRepairComponentIds,
            int attemptNumber,
            String failureCategory
    ) {
        public Map<String, Object> toPromptPayload() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attempt_number", attemptNumber);
            m.put("max_repair_attempts", MAX_REPAIR_ATTEMPTS);
            m.put("failure_category", failureCategory);
            m.put("diagnostic_code", diagnosticCode);
            m.put("diagnostic_message", diagnosticMessage);
            m.put("failed_component_id", failedComponentId == null ? "" : failedComponentId);
            m.put("failed_param_path", failedParamPath == null ? "" : failedParamPath);
            m.put("suggestions", suggestions == null ? List.of() : suggestions);
            m.put("succeeded_components", succeededComponentIds == null ? List.of() : succeededComponentIds);
            m.put("allowed_repair_scope", allowedRepairComponentIds == null ? List.of() : List.copyOf(allowedRepairComponentIds));
            Map<String, List<String>> lockedOut = new LinkedHashMap<>();
            if (lockedUserParamsByComponent != null) {
                for (var e : lockedUserParamsByComponent.entrySet()) {
                    if (!e.getValue().isEmpty()) {
                        lockedOut.put(e.getKey(), e.getValue().stream().sorted().toList());
                    }
                }
            }
            m.put("locked_user_constraints", lockedOut);
            return m;
        }
    }

    public record ValidationOutcome(
            boolean accepted,
            LlmPlan plan,
            String rejectionReason
    ) {
        public static ValidationOutcome accept(LlmPlan plan) {
            return new ValidationOutcome(true, plan, "");
        }

        public static ValidationOutcome reject(String reason) {
            return new ValidationOutcome(false, null, reason == null ? "rejected" : reason);
        }
    }

    private GeometryFeedbackGuard() {}

    public static boolean canRequestRepair(LlmPlan plan, CapabilityGap gap, int attemptNumber) {
        if (plan == null || gap == null || plan.components() == null || plan.components().isEmpty()) {
            return false;
        }
        if (attemptNumber < 1 || attemptNumber > MAX_REPAIR_ATTEMPTS) {
            return false;
        }
        String code = gap.code() == null ? "" : gap.code();
        return !NON_REPAIRABLE_DESIGN_CODES.contains(code);
    }

    public static FeedbackContext buildFeedback(LlmPlan plan, CapabilityGap gap, int attemptNumber) {
        List<Component> comps = plan == null || plan.components() == null ? List.of() : plan.components();
        String msg = gap == null || gap.message() == null ? "" : gap.message();
        String code = gap == null || gap.code() == null ? "" : gap.code();
        String path = gap == null || gap.path() == null ? "" : gap.path();

        String failedId = "";
        Map<String, Set<String>> lockedByComp = new LinkedHashMap<>();
        List<String> allIds = new ArrayList<>();
        for (int i = 0; i < comps.size(); i++) {
            Component c = comps.get(i);
            String cid = componentIdOf(c, i);
            allIds.add(cid);
            lockedByComp.put(cid, extractUserExplicitKeys(c));
            if (failedId.isEmpty() && !cid.isEmpty() && msg.contains(cid)) {
                failedId = cid;
            }
        }
        if (failedId.isEmpty() && !allIds.isEmpty()) {
            failedId = allIds.get(allIds.size() - 1);
        }

        Set<String> allowedScope = new LinkedHashSet<>();
        if (!failedId.isEmpty()) allowedScope.add(failedId);
        List<String> succeeded = new ArrayList<>();
        for (String cid : allIds) {
            if (!allowedScope.contains(cid)) succeeded.add(cid);
        }

        String category = NON_REPAIRABLE_DESIGN_CODES.contains(code) || "E_NET_HEIGHT_CONFLICT".equals(code)
                ? "DESIGN_CONFLICT" : "TECHNICAL_ERROR";

        return new FeedbackContext(
                plan,
                failedId,
                path,
                code,
                msg,
                gap == null || gap.suggestions() == null ? List.of() : List.copyOf(gap.suggestions()),
                List.copyOf(succeeded),
                Collections.unmodifiableMap(lockedByComp),
                Collections.unmodifiableSet(allowedScope),
                attemptNumber,
                category);
    }

    /**
     * Enforces bounded repair invariants:
     * <ol>
     *   <li>Attempt count within {@link #MAX_REPAIR_ATTEMPTS}.</li>
     *   <li>No unrelated component outside {@code allowedRepairComponentIds} may be added, removed, or modified.</li>
     *   <li>No {@code USER_EXPLICIT} locked parameter may be altered or dropped on ANY component.</li>
     * </ol>
     */
    public static ValidationOutcome validateRepairCandidate(FeedbackContext ctx, LlmPlan candidate) {
        if (ctx == null || candidate == null || candidate.components() == null || candidate.components().isEmpty()) {
            return ValidationOutcome.reject("empty_or_null_candidate");
        }
        if (ctx.attemptNumber() > MAX_REPAIR_ATTEMPTS) {
            return ValidationOutcome.reject("max_repair_attempts_exceeded");
        }
        Map<String, Component> origById = indexById(ctx.currentPlan().components());
        Map<String, Component> candById = indexById(candidate.components());

        // 1. No unrelated component may be added or removed
        for (String id : origById.keySet()) {
            if (!candById.containsKey(id) && !ctx.allowedRepairComponentIds().contains(id)) {
                return ValidationOutcome.reject("unrelated_component_removed:" + id);
            }
        }
        for (String id : candById.keySet()) {
            if (!origById.containsKey(id) && !ctx.allowedRepairComponentIds().contains(id)) {
                return ValidationOutcome.reject("unrelated_component_added:" + id);
            }
        }

        // 2. Unrelated components must remain byte-for-byte identical
        for (var e : origById.entrySet()) {
            String id = e.getKey();
            Component orig = e.getValue();
            Component cand = candById.get(id);
            if (cand == null) continue;
            if (!ctx.allowedRepairComponentIds().contains(id)) {
                if (!Objects.equals(orig, cand)) {
                    return ValidationOutcome.reject("unrelated_component_modified:" + id);
                }
            }
            // 3. USER_EXPLICIT locked params must be preserved verbatim on ALL components (including failed!)
            Set<String> lockedKeys = ctx.lockedUserParamsByComponent().getOrDefault(id, Set.of());
            Map<String, Object> origParams = orig.params() == null ? Map.of() : orig.params();
            Map<String, Object> candParams = cand.params() == null ? Map.of() : cand.params();
            for (String lk : lockedKeys) {
                Object origVal = origParams.get(lk);
                Object candVal = candParams.get(lk);
                if (!Objects.equals(origVal, candVal)) {
                    return ValidationOutcome.reject("locked_user_constraint_mutated:" + id + "." + lk);
                }
            }
        }

        return ValidationOutcome.accept(candidate);
    }

    private static Map<String, Component> indexById(List<Component> comps) {
        Map<String, Component> m = new LinkedHashMap<>();
        if (comps == null) return m;
        for (int i = 0; i < comps.size(); i++) {
            m.put(componentIdOf(comps.get(i), i), comps.get(i));
        }
        return m;
    }

    private static String componentIdOf(Component c, int idx) {
        if (c != null && c.params() != null) {
            Object id = c.params().get("component_id");
            if (id instanceof String s && !s.isBlank()) return s.trim();
        }
        return (c == null ? "comp" : c.componentType()) + "#" + idx;
    }

    private static Set<String> extractUserExplicitKeys(Component c) {
        Set<String> out = new LinkedHashSet<>();
        if (c == null || c.params() == null) return out;
        Object ds = c.params().get("design_sources");
        if (ds instanceof Map<?, ?> dsMap) {
            for (var e : dsMap.entrySet()) {
                if ("USER_EXPLICIT".equalsIgnoreCase(String.valueOf(e.getValue()))) {
                    out.add(String.valueOf(e.getKey()));
                }
            }
        }
        return out;
    }
}
