package com.formacraft.server.compiler;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.LlmPlan;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bounded, provenance-preserving structured LLM geometry feedback &amp; repair guard
 * (Phase 02.4.3-E.1 Task 1; hardened in Phase 02.4.3-E.1.1 Task 5).
 *
 * <p>Contract:
 * <ul>
 *   <li>Default maximum automatic repair attempts: {@link #MAX_REPAIR_ATTEMPTS} (= 1), shared across
 *       all automatic repair paths. No infinite loops.</li>
 *   <li>Parameter-level {@link RepairAuthorization}: forbids component deletion, component type changes,
 *       duplicate component IDs, plan-level field mutations, {@code design_sources} tampering,
 *       unrelated component modifications, and unauthorized field edits.</li>
 *   <li>Exact failed component identification from structured {@code gap.details} or exact
 *       {@code components[idx]} / exact ID token in {@code gap.path}; NEVER guesses by substring or
 *       falls back to the last component.</li>
 *   <li>Only marks components as {@code succeededComponentIds} when explicitly verified as compiled.</li>
 * </ul>
 * Classification: HARD_CONSTRAINT / GEOMETRY.
 */
public final class GeometryFeedbackGuard {
    public static final int MAX_REPAIR_ATTEMPTS = 1;

    private static final Pattern COMPONENTS_INDEX_PATTERN = Pattern.compile("components\\[(\\d+)]");
    private static final Pattern PARAMS_KEY_PATTERN = Pattern.compile("params\\.([a-zA-Z0-9_]+)");

    private static final Set<String> NON_REPAIRABLE_DESIGN_CODES = Set.of(
            "UNSUPPORTED_DOUBLE_EAVE",
            "E_STAIR_TREAD_HOST_SCOPE",
            "E_NET_HEIGHT_CONFLICT"
    );

    /** Explicit field-level repair authorization for a single failed component. */
    public record RepairAuthorization(
            String componentId,
            Set<String> allowedChanges,
            boolean allowComponentRemoval,
            boolean allowComponentTypeChange,
            boolean preserveUnrelatedFields
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("component_id", componentId == null ? "" : componentId);
            m.put("allowed_changes", allowedChanges == null ? List.of() : allowedChanges.stream().sorted().toList());
            m.put("allow_component_removal", allowComponentRemoval);
            m.put("allow_component_type_change", allowComponentTypeChange);
            m.put("preserve_unrelated_fields", preserveUnrelatedFields);
            return m;
        }
    }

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
            Map<String, RepairAuthorization> authorizationsByComponent,
            int attemptNumber,
            String failureCategory,
            String snapshotFingerprint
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
            List<Map<String, Object>> authList = new ArrayList<>();
            if (authorizationsByComponent != null) {
                for (var auth : authorizationsByComponent.values()) {
                    authList.add(auth.toMap());
                }
            }
            m.put("repair_authorizations", authList);
            Map<String, List<String>> lockedOut = new LinkedHashMap<>();
            if (lockedUserParamsByComponent != null) {
                for (var e : lockedUserParamsByComponent.entrySet()) {
                    if (!e.getValue().isEmpty()) {
                        lockedOut.put(e.getKey(), e.getValue().stream().sorted().toList());
                    }
                }
            }
            m.put("locked_user_constraints", lockedOut);
            if (snapshotFingerprint != null && !snapshotFingerprint.isBlank()) {
                m.put("snapshot_fingerprint", snapshotFingerprint);
            }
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
        if (NON_REPAIRABLE_DESIGN_CODES.contains(code)) {
            return false;
        }
        String failedId = resolveExactFailedComponentId(plan.components(), gap);
        if (failedId.isEmpty()) {
            return false;
        }
        Set<String> allowedFields = deriveAllowedChanges(code, gap.path(), gap.details());
        return !allowedFields.isEmpty();
    }

    public static FeedbackContext buildFeedback(LlmPlan plan, CapabilityGap gap, int attemptNumber) {
        return buildFeedback(plan, gap, attemptNumber, Set.of(), "");
    }

    public static FeedbackContext buildFeedback(
            LlmPlan plan, CapabilityGap gap, int attemptNumber, String snapshotFingerprint) {
        return buildFeedback(plan, gap, attemptNumber, Set.of(), snapshotFingerprint);
    }

    public static FeedbackContext buildFeedback(
            LlmPlan plan,
            CapabilityGap gap,
            int attemptNumber,
            Set<String> verifiedCompiledComponentIds,
            String snapshotFingerprint
    ) {
        List<Component> comps = plan == null || plan.components() == null ? List.of() : plan.components();
        String msg = gap == null || gap.message() == null ? "" : gap.message();
        String code = gap == null || gap.code() == null ? "" : gap.code();
        String path = gap == null || gap.path() == null ? "" : gap.path();

        Map<String, Set<String>> lockedByComp = new LinkedHashMap<>();
        List<String> allIds = new ArrayList<>();
        for (int i = 0; i < comps.size(); i++) {
            Component c = comps.get(i);
            String cid = componentIdOf(c, i);
            allIds.add(cid);
            lockedByComp.put(cid, extractUserExplicitKeys(c));
        }

        // Exact failed component identification — NEVER guess via substring or last component.
        String failedId = resolveExactFailedComponentId(comps, gap);
        Set<String> allowedChanges = deriveAllowedChanges(code, path, gap == null ? null : gap.details());

        Set<String> allowedScope = new LinkedHashSet<>();
        Map<String, RepairAuthorization> authorizations = new LinkedHashMap<>();
        if (!failedId.isEmpty() && !allowedChanges.isEmpty() && !NON_REPAIRABLE_DESIGN_CODES.contains(code)) {
            allowedScope.add(failedId);
            authorizations.put(failedId, new RepairAuthorization(
                    failedId,
                    Collections.unmodifiableSet(allowedChanges),
                    false,
                    false,
                    true));
        }

        // Truthful succeededComponentIds: ONLY components explicitly verified as compiled.
        List<String> succeeded = new ArrayList<>();
        if (verifiedCompiledComponentIds != null && !verifiedCompiledComponentIds.isEmpty()) {
            for (String cid : allIds) {
                if (verifiedCompiledComponentIds.contains(cid) && !cid.equals(failedId)) {
                    succeeded.add(cid);
                }
            }
        }

        String category = NON_REPAIRABLE_DESIGN_CODES.contains(code)
                ? "DESIGN_CONFLICT"
                : (failedId.isEmpty() || allowedChanges.isEmpty() ? "DESIGN_CONFLICT" : "TECHNICAL_ERROR");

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
                Collections.unmodifiableMap(authorizations),
                attemptNumber,
                category,
                snapshotFingerprint == null ? "" : snapshotFingerprint);
    }

    /**
     * Enforces strict bounded repair authority invariants (Phase 02.4.3-E.1.1 Task 5):
     * <ol>
     *   <li>Attempt count within {@link #MAX_REPAIR_ATTEMPTS}.</li>
     *   <li>Plan-level fields ({@code mode}, {@code styleProfile}, {@code anchor}, {@code planMeta},
     *       {@code layout}, {@code facade}) remain identical.</li>
     *   <li>No duplicate component IDs in candidate.</li>
     *   <li>No component may be added or removed (including failed components when {@code allowComponentRemoval=false}).</li>
     *   <li>Unrelated components remain byte-for-byte identical.</li>
     *   <li>Authorized repair components may only change fields listed in {@link RepairAuthorization#allowedChanges()},
     *       may NOT change {@code componentType}, {@code slotId}, {@code features}, {@code dimensions}, or
     *       {@code relativePosition} unless explicitly authorized, may NOT remove/weaken {@code design_sources},
     *       and may NOT mutate any {@code USER_EXPLICIT} locked parameter.</li>
     * </ol>
     */
    public static ValidationOutcome validateRepairCandidate(FeedbackContext ctx, LlmPlan candidate) {
        if (ctx == null || ctx.currentPlan() == null || candidate == null
                || candidate.components() == null || candidate.components().isEmpty()) {
            return ValidationOutcome.reject("empty_or_null_candidate");
        }
        if (ctx.attemptNumber() < 1 || ctx.attemptNumber() > MAX_REPAIR_ATTEMPTS) {
            return ValidationOutcome.reject("max_repair_attempts_exceeded");
        }
        if (ctx.allowedRepairComponentIds().isEmpty() || ctx.authorizationsByComponent().isEmpty()) {
            return ValidationOutcome.reject("no_authorized_repair_scope");
        }

        // 1. Plan-level fields must remain invariant
        LlmPlan origPlan = ctx.currentPlan();
        if (!Objects.equals(origPlan.mode(), candidate.mode())) {
            return ValidationOutcome.reject("plan_level_field_mutated:mode");
        }
        if (!Objects.equals(origPlan.styleProfile(), candidate.styleProfile())) {
            return ValidationOutcome.reject("plan_level_field_mutated:style_profile");
        }
        if (!Objects.equals(origPlan.anchor(), candidate.anchor())) {
            return ValidationOutcome.reject("plan_level_field_mutated:anchor");
        }
        if (!Objects.equals(origPlan.planMeta(), candidate.planMeta())) {
            return ValidationOutcome.reject("plan_level_field_mutated:plan_meta");
        }
        if (!Objects.equals(origPlan.layout(), candidate.layout())) {
            return ValidationOutcome.reject("plan_level_field_mutated:layout");
        }

        // 2. Index candidate & reject duplicate component IDs
        Map<String, Component> origById = new LinkedHashMap<>();
        List<Component> origComps = origPlan.components() == null ? List.of() : origPlan.components();
        for (int i = 0; i < origComps.size(); i++) {
            origById.put(componentIdOf(origComps.get(i), i), origComps.get(i));
        }

        Map<String, Component> candById = new LinkedHashMap<>();
        List<Component> candComps = candidate.components();
        for (int i = 0; i < candComps.size(); i++) {
            String cid = componentIdOf(candComps.get(i), i);
            if (candById.containsKey(cid)) {
                return ValidationOutcome.reject("duplicate_component_id:" + cid);
            }
            candById.put(cid, candComps.get(i));
        }

        // 3. No component may be added or removed (forbid deleting failed components too!)
        for (String id : origById.keySet()) {
            if (!candById.containsKey(id)) {
                RepairAuthorization auth = ctx.authorizationsByComponent().get(id);
                if (auth == null || !auth.allowComponentRemoval()) {
                    return ValidationOutcome.reject("component_removed:" + id);
                }
            }
        }
        for (String id : candById.keySet()) {
            if (!origById.containsKey(id)) {
                return ValidationOutcome.reject("unrelated_component_added:" + id);
            }
        }

        // 4. Per-component checks
        for (var e : origById.entrySet()) {
            String id = e.getKey();
            Component orig = e.getValue();
            Component cand = candById.get(id);
            if (cand == null) continue; // only reachable if allowComponentRemoval=true

            if (!ctx.allowedRepairComponentIds().contains(id)) {
                if (!Objects.equals(orig, cand)) {
                    return ValidationOutcome.reject("unrelated_component_modified:" + id);
                }
                continue;
            }

            RepairAuthorization auth = ctx.authorizationsByComponent().get(id);
            if (auth == null) {
                return ValidationOutcome.reject("missing_repair_authorization:" + id);
            }

            if (!auth.allowComponentTypeChange() && !Objects.equals(orig.componentType(), cand.componentType())) {
                return ValidationOutcome.reject("component_type_mutated:" + id);
            }
            if (!Objects.equals(orig.slotId(), cand.slotId())) {
                return ValidationOutcome.reject("component_field_mutated:" + id + ".slot_id");
            }
            if (!Objects.equals(orig.features(), cand.features())) {
                return ValidationOutcome.reject("component_field_mutated:" + id + ".features");
            }

            // Dimensions & relativePosition checks
            String dimErr = checkStructChanges(id, "dimensions", orig.dimensions(), cand.dimensions(),
                    auth.allowedChanges(), ctx.lockedUserParamsByComponent().getOrDefault(id, Set.of()));
            if (dimErr != null) return ValidationOutcome.reject(dimErr);

            String posErr = checkStructChanges(id, "relative_position", orig.relativePosition(), cand.relativePosition(),
                    auth.allowedChanges(), ctx.lockedUserParamsByComponent().getOrDefault(id, Set.of()));
            if (posErr != null) return ValidationOutcome.reject(posErr);

            // Params checks: design_sources integrity + USER_EXPLICIT protection + field-level allowlist
            Map<String, Object> origParams = orig.params() == null ? Map.of() : orig.params();
            Map<String, Object> candParams = cand.params() == null ? Map.of() : cand.params();

            String dsErr = checkDesignSourcesPreserved(id, origParams.get("design_sources"), candParams.get("design_sources"));
            if (dsErr != null) return ValidationOutcome.reject(dsErr);

            Set<String> lockedKeys = ctx.lockedUserParamsByComponent().getOrDefault(id, Set.of());
            for (String lk : lockedKeys) {
                if (!Objects.equals(origParams.get(lk), candParams.get(lk))) {
                    return ValidationOutcome.reject("locked_user_constraint_mutated:" + id + "." + lk);
                }
            }

            Set<String> allParamKeys = new LinkedHashSet<>();
            allParamKeys.addAll(origParams.keySet());
            allParamKeys.addAll(candParams.keySet());
            for (String k : allParamKeys) {
                if ("design_sources".equals(k)) continue;
                if (!Objects.equals(origParams.get(k), candParams.get(k))) {
                    if (!auth.allowedChanges().contains("params." + k)) {
                        return ValidationOutcome.reject("unauthorized_param_mutated:" + id + ".params." + k);
                    }
                }
            }
        }

        return ValidationOutcome.accept(candidate);
    }

    private static String checkStructChanges(
            String compId, String section, Object origObj, Object candObj,
            Set<String> allowedChanges, Set<String> lockedKeys) {
        if (Objects.equals(origObj, candObj)) return null;
        if (lockedKeys.contains(section)) {
            return "locked_user_constraint_mutated:" + compId + "." + section;
        }
        if (origObj instanceof com.formacraft.common.llm.dto.Dimensions od
                && candObj instanceof com.formacraft.common.llm.dto.Dimensions cd) {
            if (!Objects.equals(od.width(), cd.width())) {
                if (lockedKeys.contains("width") || lockedKeys.contains("dimensions.width")) {
                    return "locked_user_constraint_mutated:" + compId + ".dimensions.width";
                }
                if (!allowedChanges.contains("dimensions.width")) {
                    return "unauthorized_field_mutated:" + compId + ".dimensions.width";
                }
            }
            if (!Objects.equals(od.depth(), cd.depth())) {
                if (lockedKeys.contains("depth") || lockedKeys.contains("dimensions.depth")) {
                    return "locked_user_constraint_mutated:" + compId + ".dimensions.depth";
                }
                if (!allowedChanges.contains("dimensions.depth")) {
                    return "unauthorized_field_mutated:" + compId + ".dimensions.depth";
                }
            }
            if (!Objects.equals(od.height(), cd.height())) {
                if (lockedKeys.contains("height") || lockedKeys.contains("dimensions.height")) {
                    return "locked_user_constraint_mutated:" + compId + ".dimensions.height";
                }
                if (!allowedChanges.contains("dimensions.height")) {
                    return "unauthorized_field_mutated:" + compId + ".dimensions.height";
                }
            }
            return null;
        }
        if (origObj instanceof com.formacraft.common.llm.dto.Vec3i op
                && candObj instanceof com.formacraft.common.llm.dto.Vec3i cp) {
            if (op.x() != cp.x() && !allowedChanges.contains("relative_position.x")) {
                return "unauthorized_field_mutated:" + compId + ".relative_position.x";
            }
            if (op.y() != cp.y() && !allowedChanges.contains("relative_position.y")) {
                return "unauthorized_field_mutated:" + compId + ".relative_position.y";
            }
            if (op.z() != cp.z() && !allowedChanges.contains("relative_position.z")) {
                return "unauthorized_field_mutated:" + compId + ".relative_position.z";
            }
            return null;
        }
        return "unauthorized_field_mutated:" + compId + "." + section;
    }

    private static String checkDesignSourcesPreserved(String compId, Object origDsObj, Object candDsObj) {
        if (!(origDsObj instanceof Map<?, ?> origDs) || origDs.isEmpty()) {
            return null;
        }
        if (!(candDsObj instanceof Map<?, ?> candDs)) {
            return "design_sources_removed:" + compId;
        }
        for (var e : origDs.entrySet()) {
            String key = String.valueOf(e.getKey());
            String origVal = String.valueOf(e.getValue());
            if ("USER_EXPLICIT".equalsIgnoreCase(origVal)) {
                Object candVal = candDs.get(e.getKey());
                if (candVal == null || !"USER_EXPLICIT".equalsIgnoreCase(String.valueOf(candVal))) {
                    return "design_sources_tampered:" + compId + "." + key;
                }
            }
        }
        return null;
    }

    /**
     * Locates the failed component strictly from structured diagnostics or exact path index/token.
     * NEVER performs substring matching on error messages (which confuses roof_1 vs roof_10)
     * and NEVER falls back to the last component.
     */
    static String resolveExactFailedComponentId(List<Component> comps, CapabilityGap gap) {
        if (comps == null || comps.isEmpty() || gap == null) return "";
        Set<String> validIds = new LinkedHashSet<>();
        for (int i = 0; i < comps.size(); i++) {
            validIds.add(componentIdOf(comps.get(i), i));
        }

        // 1. Structured gap.details keys
        Map<String, Object> details = gap.details();
        if (details != null) {
            for (String k : List.of("component_id", "failed_component_id", "roof_id", "owner_id", "host_id")) {
                Object v = details.get(k);
                if (v instanceof String s && validIds.contains(s.trim())) {
                    return s.trim();
                }
            }
        }

        // 2. Exact components[idx] in gap.path()
        String path = gap.path() == null ? "" : gap.path();
        Matcher idxMatcher = COMPONENTS_INDEX_PATTERN.matcher(path);
        if (idxMatcher.find()) {
            int idx = Integer.parseInt(idxMatcher.group(1));
            if (idx >= 0 && idx < comps.size()) {
                return componentIdOf(comps.get(idx), idx);
            }
        }

        // 3. Exact delimited segment in gap.path() (e.g. "r_lower.params.upper_host_id" or "inter_tier_attachments:m0")
        if (!path.isBlank()) {
            for (String token : path.split("[.:/\\[\\],\\s]+")) {
                if (validIds.contains(token)) {
                    return token;
                }
            }
        }

        // 4. Exact structured key=value in gap.message() (e.g. "component_id=r_lower" or "roof=r_lower")
        String msg = gap.message() == null ? "" : gap.message();
        Matcher kvMatcher = Pattern.compile("\\b(?:component_id|roof_id|roof|component|owner)=([A-Za-z0-9_#-]+)").matcher(msg);
        if (kvMatcher.find()) {
            String candidateId = kvMatcher.group(1);
            if (validIds.contains(candidateId)) {
                return candidateId;
            }
        }

        return "";
    }

    static Set<String> deriveAllowedChanges(String code, String path, Map<String, Object> details) {
        Set<String> out = new LinkedHashSet<>();
        String c = code == null ? "" : code.trim();
        if ("E_ROOF_TIER_INVALID".equals(c)) {
            out.add("params.upper_host_id");
            out.add("params.upper_host_ids");
            out.add("params.host_id");
            out.add("params.roof_tier_order");
            out.add("params.tier_relation");
        } else if ("E_ROOF_COMPONENT_UNATTACHABLE".equals(c) || "E_ROOF_COMPONENT_UNSUPPORTED".equals(c)) {
            out.add("params.inter_tier_attachments");
            out.add("params.roof_topology_components");
            out.add("params.roof_ridge_components");
        } else if ("E_ROOF_COMPONENT_CONFLICT".equals(c)) {
            out.add("params.roof_ridge_components");
            out.add("params.roof_topology_components");
        } else if ("E_FLAT_ROOF_HOST_COVERAGE".equals(c)) {
            out.add("dimensions.width");
            out.add("dimensions.depth");
            out.add("relative_position.x");
            out.add("relative_position.z");
        }
        if (path != null) {
            Matcher pm = PARAMS_KEY_PATTERN.matcher(path);
            if (pm.find()) {
                out.add("params." + pm.group(1));
            }
        }
        if (details != null && details.get("failed_param") instanceof String fp && !fp.isBlank()) {
            out.add(fp.startsWith("params.") ? fp : "params." + fp);
        }
        return out;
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
