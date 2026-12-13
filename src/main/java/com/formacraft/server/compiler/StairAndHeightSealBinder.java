package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.typology.UserConstraintContract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Package-private stair-tread and height-seal binding helpers carved from RequestIntentInjector.
 */
final class StairAndHeightSealBinder {
    private StairAndHeightSealBinder() {}

    record StairSealTarget(int componentIndex, Integer opIndex, String blockId) {}

    record StairTreadBindResult(
            List<StairSealTarget> targets,
            List<Map<String, Object>> diagnostics,
            boolean capabilityGap
    ) {
        StairTreadBindResult {
            targets = targets == null ? List.of() : List.copyOf(targets);
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    record StairTargetRef(int componentIndex, Integer opIndex) {}

    static StairTreadBindResult resolveStairTreadBindings(
            LlmPlan plan,
            List<com.formacraft.common.typology.UserConstraintContract.StairTreadBinding> bindings,
            boolean authorizeFromText
    ) {
        if (!authorizeFromText || bindings == null || bindings.isEmpty()) {
            return new StairTreadBindResult(List.of(), List.of(), false);
        }
        LinkedHashSet<String> materials = new LinkedHashSet<>();
        for (var b : bindings) {
            if (b != null && b.blockId() != null && !b.blockId().isBlank()) {
                materials.add(b.blockId().trim());
            }
        }
        List<Map<String, Object>> diags = new ArrayList<>();
        if (materials.size() != 1) {
            Map<String, Object> detail = new HashMap<>();
            detail.put("code", "E_STAIR_TREAD_MATERIAL_CONFLICT");
            detail.put("materials", List.copyOf(materials));
            detail.put("message", "conflicting explicit stair tread materials in the request");
            diags.add(detail);
            return new StairTreadBindResult(List.of(), diags, true);
        }
        String blockId = materials.getFirst();
        List<StairTargetRef> targets = collectStairTargets(plan);
        if (targets.isEmpty()) {
            Map<String, Object> detail = new HashMap<>();
            detail.put("code", "E_STAIR_TREAD_TARGET_MISSING");
            detail.put("blockId", blockId);
            detail.put("message", "explicit stair tread material has no stair component or STAIR_SYSTEM op");
            diags.add(detail);
            return new StairTreadBindResult(List.of(), diags, true);
        }
        if (targets.size() != 1) {
            Map<String, Object> detail = new HashMap<>();
            detail.put("code", "E_STAIR_TREAD_TARGET_AMBIGUOUS");
            detail.put("blockId", blockId);
            detail.put("targetCount", targets.size());
            detail.put("message", "explicit stair tread material cannot uniquely bind a stair target");
            diags.add(detail);
            return new StairTreadBindResult(List.of(), diags, true);
        }
        StairTargetRef only = targets.getFirst();
        return new StairTreadBindResult(
                List.of(new StairSealTarget(only.componentIndex(), only.opIndex(), blockId)),
                List.of(),
                false);
    }

    static List<StairTargetRef> collectStairTargets(LlmPlan plan) {
        List<StairTargetRef> out = new ArrayList<>();
        if (plan == null || plan.components() == null) return out;
        List<Component> comps = plan.components();
        for (int i = 0; i < comps.size(); i++) {
            Component c = comps.get(i);
            if (c == null) continue;
            if (com.formacraft.common.palette.dynamic.StairComponentIdentity.isStairComponent(c)) {
                out.add(new StairTargetRef(i, null));
                continue;
            }
            if (c.componentType() == null
                    || !"ASSEMBLY".equalsIgnoreCase(c.componentType().trim())
                    || c.params() == null) {
                continue;
            }
            Object assembly = c.params().get("assembly");
            if (!(assembly instanceof Map<?, ?> asm)) continue;
            Object opsObj = asm.get("ops");
            if (!(opsObj instanceof List<?> ops)) continue;
            for (int oi = 0; oi < ops.size(); oi++) {
                Object op = ops.get(oi);
                if (!(op instanceof Map<?, ?> om)) continue;
                String kind = Objects.toString(om.get("op"), Objects.toString(om.get("type"), ""))
                        .trim().toUpperCase(Locale.ROOT);
                if ("STAIR_SYSTEM".equals(kind) || "STAIRS_SYSTEM".equals(kind) || "STAIRCASE".equals(kind)) {
                    out.add(new StairTargetRef(i, oi));
                }
            }
        }
        return out;
    }

    static LlmPlan applyStairTreadSeals(
            LlmPlan plan, StairTreadBindResult stairResult, boolean authorizeFromText) {
        if (!authorizeFromText || plan == null || stairResult == null || stairResult.targets().isEmpty()) {
            return plan;
        }
        List<Component> comps = plan.components();
        if (comps == null || comps.isEmpty()) return plan;
        List<Component> out = new ArrayList<>(comps);
        boolean changed = false;
        for (StairSealTarget target : stairResult.targets()) {
            if (target == null || target.blockId() == null || target.blockId().isBlank()) continue;
            int ci = target.componentIndex();
            if (ci < 0 || ci >= out.size()) continue;
            Component c = out.get(ci);
            if (c == null) continue;
            Map<String, Object> params = c.params() == null
                    ? new HashMap<>()
                    : new HashMap<>(c.params());
            if (target.opIndex() == null) {
                com.formacraft.common.typology.UserConstraintContract
                        .applyVerifiedStairTread(params, target.blockId());
                out.set(ci, new Component(
                        c.componentType(), c.slotId(), c.relativePosition(),
                        c.dimensions(), c.features(), params));
                changed = true;
                continue;
            }
            Object assemblyObj = params.get("assembly");
            if (!(assemblyObj instanceof Map<?, ?> asmRaw)) continue;
            Map<String, Object> assembly = deepCopyMap(asmRaw);
            Object opsObj = assembly.get("ops");
            if (!(opsObj instanceof List<?> opsRaw)) continue;
            List<Object> ops = new ArrayList<>(opsRaw.size());
            for (Object op : opsRaw) {
                if (op instanceof Map<?, ?> om) ops.add(deepCopyMap(om));
                else ops.add(op);
            }
            int oi = target.opIndex();
            if (oi < 0 || oi >= ops.size() || !(ops.get(oi) instanceof Map<?, ?>)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> op = (Map<String, Object>) ops.get(oi);
            com.formacraft.common.typology.UserConstraintContract
                    .applyVerifiedStairTread(op, target.blockId());
            ops.set(oi, op);
            assembly.put("ops", ops);
            params.put("assembly", assembly);
            out.set(ci, new Component(
                    c.componentType(), c.slotId(), c.relativePosition(),
                    c.dimensions(), c.features(), params));
            changed = true;
        }
        return changed ? PlanComponentRewrite.withComponents(plan, out) : plan;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> deepCopyMap(Map<?, ?> raw) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            if (e.getKey() == null) continue;
            Object v = e.getValue();
            if (v instanceof Map<?, ?> nested) {
                copy.put(String.valueOf(e.getKey()), deepCopyMap(nested));
            } else if (v instanceof List<?> list) {
                List<Object> copied = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item instanceof Map<?, ?> nm) copied.add(deepCopyMap(nm));
                    else copied.add(item);
                }
                copy.put(String.valueOf(e.getKey()), copied);
            } else {
                copy.put(String.valueOf(e.getKey()), v);
            }
        }
        return copy;
    }
    record HeightBindResult(
            Map<String, Integer> byMassId,
            List<StackedHeightEnvelopeAllocator.StackedHeightEnvelope> envelopes,
            List<Map<String, Object>> diagnostics,
            boolean capabilityGap
    ) {
        HeightBindResult(Map<String, Integer> byMassId,
                                 List<Map<String, Object>> diagnostics,
                                 boolean capabilityGap) {
            this(byMassId, List.of(), diagnostics, capabilityGap);
        }
    }

    /**
     * Map mass ids to player height values by unique role/ordinal host.
     * Stacked storeys receive an envelope binding, not per-tier height copies.
     * Classification: HARD_CONSTRAINT — no area/order guess for unmatched pavilion cues.
     */
    static HeightBindResult resolveHeightBindings(
            List<Component> hosts,
            String primary,
            boolean multi,
            List<com.formacraft.common.typology.UserConstraintContract.HeightBinding> bindings
    ) {
        return resolveHeightBindings(hosts, primary, multi, bindings, List.of());
    }

    static HeightBindResult resolveHeightBindings(
            List<Component> hosts,
            String primary,
            boolean multi,
            List<com.formacraft.common.typology.UserConstraintContract.HeightBinding> bindings,
            List<Component> allComponents
    ) {
        Map<String, Integer> out = new HashMap<>();
        List<StackedHeightEnvelopeAllocator.StackedHeightEnvelope> envelopes = new ArrayList<>();
        Map<String, Integer> envelopeHeightByFamily = new HashMap<>();
        Map<String, String> envelopeModeByFamily = new HashMap<>();
        Map<String, Boolean> envelopeModeExplicitByFamily = new HashMap<>();
        List<Map<String, Object>> diagnostics = new ArrayList<>();
        boolean gap = false;
        if (bindings == null || bindings.isEmpty()) {
            return new HeightBindResult(out, envelopes, diagnostics, false);
        }
        if (hosts == null || hosts.isEmpty()) {
            for (var b : bindings) {
                if (b == null || b.blocks() <= 0) continue;
                gap = true;
                Map<String, Object> detail = new HashMap<>();
                detail.put("code", "E_DESIGN_HOST_MISSING");
                detail.put("blocks", b.blocks());
                detail.put("roleHint", b.roleHint() == null ? "" : b.roleHint());
                detail.put("message", "explicit height cue with no design-constraint host");
                diagnostics.add(detail);
            }
            return new HeightBindResult(out, envelopes, diagnostics, gap);
        }
        for (var b : bindings) {
            if (b == null || b.blocks() <= 0) continue;
            // Never stretch a podium / lower tier of a multi-component stacked building (e.g. Tokyo Tower
            // base_mass + TOWER_BASE/MID/TOP, or 5-story pagoda tier_1..5 + roofs) whose combined vertical
            // envelope already satisfies the requested total height.
            if (isSingleBuildingEnvelopeHeightAlreadySatisfied(b, hosts, allComponents)) {
                continue;
            }
            String hint = b.roleHint();
            String mode = b.envelopeMode() == null ? "shaft" : b.envelopeMode();
            boolean modeExplicit = b.modeExplicit();
            String target = null;
            if (hint == null || hint.isBlank()) {
                // Unscoped: one building entity (incl. stacked storeys) only.
                if (!multi || hosts.size() == 1) {
                    List<String> stackedIds = DesignOmitBindingResolver.stackedFamilyMassIds(hosts);
                    if (stackedIds.size() > 1) {
                        if (isSingleBuildingEnvelopeHeightAlreadySatisfied(b, hosts, allComponents)) {
                            continue;
                        }
                        if (!StackedHeightEnvelopeAllocator.registerStackedEnvelope(
                                envelopes, envelopeHeightByFamily, envelopeModeByFamily,
                                envelopeModeExplicitByFamily,
                                diagnostics, stackedIds, b.blocks(), mode, modeExplicit)) {
                            gap = true;
                        }
                        continue;
                    }
                    target = primary;
                    if (target == null || !BuildingHostResolver.isKnownDesignHostId(hosts, target)) {
                        target = BuildingHostResolver.massId(hosts.getFirst());
                    }
                } else {
                    if (isPlinthHeightAlreadySatisfied(b, allComponents)
                            || isSingleBuildingEnvelopeHeightAlreadySatisfied(b, hosts, allComponents)) {
                        continue;
                    }
                    gap = true;
                    diagnostics.add(Map.of(
                            "code", "E_HEIGHT_HOST_UNSCOPED",
                            "blocks", b.blocks(),
                            "message", "multi-mass height cue without role/ordinal scope"));
                    continue;
                }
            } else if (hint.startsWith("building_")) {
                target = DesignOmitBindingResolver.resolveOrdinalOmitHost(hosts, primary, hint);
            } else {
                // namedKeys first (wing≠pavilion); clause text keeps 西厢房 side-local.
                List<String> namedHits = DesignOmitBindingResolver.resolveNamedOrRoleHostIds(
                        hosts, hint, b.namedKeys(), b.sourceText());
                if (namedHits.isEmpty()) {
                    if (isSingleBuildingEnvelopeHeightAlreadySatisfied(b, hosts, allComponents)) {
                        continue;
                    }
                    gap = true;
                    diagnostics.add(Map.of(
                            "code", "E_HEIGHT_HOST_TIE",
                            "blocks", b.blocks(),
                            "roleHint", hint == null ? "" : hint,
                            "message", "height host role score is not unique or missing"));
                    continue;
                }
                if (DesignOmitBindingResolver.isStackedFamilyIds(namedHits)) {
                    for (String id : namedHits) {
                        if (!BuildingHostResolver.isKnownDesignHostId(hosts, id)) {
                            gap = true;
                            Map<String, Object> detail = new HashMap<>();
                            detail.put("code", "E_HEIGHT_HOST_MISSING");
                            detail.put("blocks", b.blocks());
                            detail.put("roleHint", hint == null ? "" : hint);
                            detail.put("target", id);
                            detail.put("message", "height target is not a design-constraint host");
                            diagnostics.add(detail);
                        }
                    }
                    if (!gap) {
                        if (!StackedHeightEnvelopeAllocator.registerStackedEnvelope(
                                envelopes, envelopeHeightByFamily, envelopeModeByFamily,
                                envelopeModeExplicitByFamily,
                                diagnostics, List.copyOf(namedHits), b.blocks(), mode, modeExplicit)) {
                            gap = true;
                        }
                    }
                    continue;
                }
                for (String id : namedHits) {
                    if (!BuildingHostResolver.isKnownDesignHostId(hosts, id)) {
                        gap = true;
                        Map<String, Object> detail = new HashMap<>();
                        detail.put("code", "E_HEIGHT_HOST_MISSING");
                        detail.put("blocks", b.blocks());
                        detail.put("roleHint", hint == null ? "" : hint);
                        detail.put("target", id);
                        detail.put("message", "height target is not a design-constraint host");
                        diagnostics.add(detail);
                        continue;
                    }
                    Integer prior = out.get(id);
                    if (prior != null && prior != b.blocks()) {
                        gap = true;
                        diagnostics.add(Map.of(
                                "code", "E_HEIGHT_HOST_CONFLICT",
                                "target", id,
                                "blocks", b.blocks(),
                                "priorBlocks", prior,
                                "message", "conflicting height cues for the same host"));
                        continue;
                    }
                    out.put(id, b.blocks());
                }
                continue;
            }
            if (target == null || !BuildingHostResolver.isKnownDesignHostId(hosts, target)) {
                gap = true;
                Map<String, Object> detail = getStringObjectMap(b, target, hint);
                diagnostics.add(detail);
                continue;
            }
            Integer prior = out.get(target);
            if (prior != null && prior != b.blocks()) {
                gap = true;
                diagnostics.add(Map.of(
                        "code", "E_HEIGHT_HOST_CONFLICT",
                        "target", target,
                        "blocks", b.blocks(),
                        "priorBlocks", prior,
                        "message", "conflicting height cues for the same host"));
                continue;
            }
            out.put(target, b.blocks());
        }
        return new HeightBindResult(out, List.copyOf(envelopes), diagnostics, gap);
    }

    /**
     * When the height clause explicitly describes a plinth/foundation (台基/基座/底座/plinth/podium)
     * and the plan already has a FOUNDATION component or PRIMITIVE/BASE plinth matching that height,
     * do not force it onto a MASS_MAIN/MASS_SECONDARY building host.
     */
    private static boolean isPlinthHeightAlreadySatisfied(
            UserConstraintContract.HeightBinding binding,
            List<Component> allComponents
    ) {
        if (binding == null || allComponents == null || allComponents.isEmpty()) return false;
        String src = binding.sourceText() == null ? "" : binding.sourceText().toLowerCase(Locale.ROOT);
        boolean plinthClause = src.contains("台基") || src.contains("基座") || src.contains("底座")
                || src.contains("plinth") || src.contains("podium") || src.contains("foundation");
        int targetH = binding.blocks();
        int plinthMinY = Integer.MAX_VALUE;
        int plinthMaxTop = Integer.MIN_VALUE;
        boolean massSitsAtTarget = false;
        for (Component c : allComponents) {
            if (c == null || c.dimensions() == null || c.componentType() == null) continue;
            String type = c.componentType().trim().toUpperCase(Locale.ROOT);
            if ("FOUNDATION".equals(type) && Math.abs(c.dimensions().height() - targetH) <= 1 && plinthClause) {
                return true;
            }
            if (("MASS_MAIN".equals(type) || "MASS_SECONDARY".equals(type)) && c.relativePosition() != null
                    && Math.abs(c.relativePosition().y() - targetH) <= 1) {
                massSitsAtTarget = true;
            }
            if (("PRIMITIVE".equals(type) || "BASE".equals(type) || "FOUNDATION".equals(type)
                    || "MASS_MAIN".equals(type) || "MASS_SECONDARY".equals(type))
                    && c.relativePosition() != null) {
                String cid = BuildingHostResolver.massId(c);
                String lowerId = cid == null ? "" : cid.toLowerCase(Locale.ROOT);
                boolean isPlinthPart = "FOUNDATION".equals(type) || "BASE".equals(type)
                        || lowerId.contains("platform") || lowerId.contains("plinth")
                        || lowerId.contains("podium") || lowerId.contains("base")
                        || ("MASS_SECONDARY".equals(type) && c.relativePosition().y() <= 0
                            && Math.abs(c.relativePosition().y() + Math.max(1, c.dimensions().height()) - targetH) <= 1);
                if (isPlinthPart) {
                    int y = c.relativePosition().y();
                    int top = y + Math.max(1, c.dimensions().height());
                    plinthMinY = Math.min(plinthMinY, y);
                    plinthMaxTop = Math.max(plinthMaxTop, top);
                }
            }
        }
        if (plinthClause && plinthMinY != Integer.MAX_VALUE && plinthMaxTop > plinthMinY
                && Math.abs((plinthMaxTop - plinthMinY) - targetH) <= 1) {
            return true;
        }
        return massSitsAtTarget && plinthMinY <= 0 && plinthMaxTop != Integer.MIN_VALUE
                && Math.abs(plinthMaxTop - targetH) <= 1;
    }

    /**
     * When all design hosts belong to one multi-mass building (either shared non-blank building_id
     * OR spatially connected masses in the same slot, e.g. cathedral nave + twin west towers) and
     * the building's total vertical span already matches the player's overall height cue within ±1
     * block, honor the AI's multi-mass proportioning instead of rejecting as unscoped or overwriting
     * the nave height.
     */
    private static boolean isSingleBuildingEnvelopeHeightAlreadySatisfied(
            UserConstraintContract.HeightBinding binding,
            List<Component> hosts,
            List<Component> allComponents
    ) {
        if (binding == null || hosts == null || hosts.isEmpty() || allComponents == null || allComponents.isEmpty()) {
            return false;
        }
        String sharedBuildingId = null;
        boolean allShareBuildingId = true;
        String sharedSlot = hosts.getFirst() == null ? null : hosts.getFirst().slotId();
        boolean allShareSlot = true;
        for (Component h : hosts) {
            if (h == null) return false;
            if (!Objects.equals(sharedSlot, h.slotId())) {
                allShareSlot = false;
            }
            Object raw = h.params() == null ? null : h.params().get("building_id");
            String bid = raw == null ? "" : String.valueOf(raw).trim();
            if (bid.isEmpty() || "null".equalsIgnoreCase(bid)) {
                allShareBuildingId = false;
            } else if (sharedBuildingId == null) {
                sharedBuildingId = bid;
            } else if (!sharedBuildingId.equals(bid)) {
                allShareBuildingId = false;
            }
        }
        Set<String> hostIds = new HashSet<>();
        for (Component h : hosts) {
            String hid = BuildingHostResolver.massId(h);
            if (hid != null && !hid.isBlank()) hostIds.add(hid);
        }
        if (allShareBuildingId && sharedBuildingId != null) {
            int minY = Integer.MAX_VALUE;
            int maxTop = Integer.MIN_VALUE;
            int stackedSuperParts = 0;
            for (Component c : allComponents) {
                if (c == null || c.relativePosition() == null || c.dimensions() == null) continue;
                Object raw = c.params() == null ? null : c.params().get("building_id");
                Object hidRaw = c.params() == null ? null
                        : (c.params().get("host_id") != null ? c.params().get("host_id") : c.params().get("hostId"));
                boolean sameBid = raw != null && sharedBuildingId.equals(String.valueOf(raw).trim());
                boolean hostedOnHost = hidRaw != null && hostIds.contains(String.valueOf(hidRaw).trim());
                if (!sameBid && !hostedOnHost) continue;
                String ct = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
                boolean structuralUpper = "MASS_SECONDARY".equals(ct) || "TOWER".equals(ct)
                        || "TOWER_BASE".equals(ct) || "TOWER_MID".equals(ct) || "TOWER_TOP".equals(ct)
                        || "ASSEMBLY".equals(ct) || "CROWN".equals(ct) || "ROOF".equals(ct)
                        || "TERRACE".equals(ct) || "PRIMITIVE".equals(ct);
                if (structuralUpper) stackedSuperParts++;
                int y = c.relativePosition().y();
                int top = y + Math.max(1, c.dimensions().height());
                minY = Math.min(minY, y);
                maxTop = Math.max(maxTop, top);
            }
            int span = maxTop - minY;
            int minAcceptable = stackedSuperParts >= 2
                    ? Math.min(binding.blocks() - 1, Math.max(binding.blocks() - 6, (int) Math.round(binding.blocks() * 0.80)))
                    : binding.blocks() - 1;
            if (stackedSuperParts >= 1 && minY != Integer.MAX_VALUE && maxTop > minY
                    && span >= minAcceptable && span <= binding.blocks() + 8) {
                return true;
            }
        }
        if (!allShareSlot || !hostsAreSpatiallyConnected(hosts)) {
            return false;
        }
        int minY = Integer.MAX_VALUE;
        int maxTop = Integer.MIN_VALUE;
        int stackedSuperParts = 0;
        for (Component c : allComponents) {
            if (c == null || c.relativePosition() == null || c.dimensions() == null) continue;
            if (!Objects.equals(sharedSlot, c.slotId())) continue;
            String ct = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
            if ("MASS_SECONDARY".equals(ct) || "TOWER".equals(ct)
                    || "TOWER_BASE".equals(ct) || "TOWER_MID".equals(ct) || "TOWER_TOP".equals(ct)
                    || "ASSEMBLY".equals(ct) || "CROWN".equals(ct) || "ROOF".equals(ct)) {
                stackedSuperParts++;
            }
            int y = c.relativePosition().y();
            int top = y + Math.max(1, c.dimensions().height());
            minY = Math.min(minY, y);
            maxTop = Math.max(maxTop, top);
        }
        if (stackedSuperParts < 1 || minY == Integer.MAX_VALUE || maxTop <= minY) return false;
        int span = maxTop - minY;
        return span >= binding.blocks() - 1 && span <= binding.blocks() + 8;
    }

    private static boolean hostsAreSpatiallyConnected(List<Component> hosts) {
        if (hosts == null || hosts.size() <= 1) return true;
        int n = hosts.size();
        var bounds = new ArrayList<com.formacraft.common.generation.component.util.ComponentFootprintUtil.Bounds>(n);
        for (Component h : hosts) {
            var b = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(h);
            if (b == null) return false;
            bounds.add(b);
        }
        boolean[] visited = new boolean[n];
        java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
        visited[0] = true;
        q.add(0);
        int seen = 1;
        while (!q.isEmpty()) {
            int cur = q.poll();
            var a = bounds.get(cur);
            for (int j = 0; j < n; j++) {
                if (visited[j]) continue;
                var b = bounds.get(j);
                boolean nearX = a.minX() - 1 <= b.maxX() && b.minX() - 1 <= a.maxX();
                boolean nearZ = a.minZ() - 1 <= b.maxZ() && b.minZ() - 1 <= a.maxZ();
                if (nearX && nearZ) {
                    visited[j] = true;
                    q.add(j);
                    seen++;
                }
            }
        }
        return seen == n;
    }

    static @NotNull Map<String, Object> getStringObjectMap(UserConstraintContract.HeightBinding b, String target, String hint) {
        Map<String, Object> detail = new HashMap<>();
        detail.put("code", target == null ? "E_HEIGHT_HOST_TIE" : "E_HEIGHT_HOST_MISSING");
        detail.put("blocks", b.blocks());
        detail.put("roleHint", hint == null ? "" : hint);
        if (target != null) detail.put("target", target);
        detail.put("message", target == null
                ? "height host role score is not unique or missing"
                : "height target is not a design-constraint host");
        return detail;
    }

    /**
     * Identity-only role score. Never includes {@code componentType} (MASS_MAIN contains "main").
     * Classification: HARD_CONSTRAINT host matching — no DESIGN_OVERRIDE from type enums.
     */
    static int heightRoleScore(Component host, String roleHint) {
        if (roleHint == null || roleHint.isBlank() || host == null) return 0;
        StringBuilder sb = new StringBuilder();
        if (BuildingHostResolver.massId(host) != null) sb.append(BuildingHostResolver.massId(host)).append(' ');
        if (host.slotId() != null) sb.append(host.slotId()).append(' ');
        if (host.params() != null) {
            for (String k : List.of(
                    "component_id", "building_id", "requirement_scope",
                    "building_role", "buildingRole", "role", "part")) {
                Object v = host.params().get(k);
                if (v != null) sb.append(v).append(' ');
            }
        }
        if (host.features() != null) {
            for (String f : host.features()) {
                if (f != null) sb.append(f).append(' ');
            }
        }
        String lower = sb.toString().toLowerCase(Locale.ROOT);
        // Pavilion must not score wing hosts; wing has its own identity.
        boolean pavilionLike = lower.contains("pavilion") || lower.contains("亭")
                || lower.contains("廊");
        boolean wingLike = lower.contains("wing") || lower.contains("厢");
        boolean towerLike = lower.contains("tower") || lower.contains("塔")
                || lower.contains("pagoda");
        return switch (roleHint) {
            case "pavilion" -> pavilionLike ? 3 : 0;
            case "wing" -> wingLike ? 3 : 0;
            case "hall" -> {
                if (lower.contains("main_hall") || lower.contains("townhall")
                        || lower.contains("hall") || lower.contains("殿")
                        || lower.contains("正房") || lower.contains("主殿")
                        || lower.contains("正殿") || lower.contains("大殿")
                        || lower.contains("主楼") || lower.contains("主厅")) {
                    yield 3;
                }
                // Weak identity only (never componentType): house_main / *_main without pavilion/tower cues.
                if (!pavilionLike && !wingLike && !towerLike
                        && (lower.contains("_main") || lower.contains("house"))) {
                    yield 2;
                }
                yield 0;
            }
            case "tower" -> towerLike ? 3 : 0;
            default -> 0;
        };
    }
}
