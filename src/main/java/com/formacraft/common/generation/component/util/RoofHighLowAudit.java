package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only high/low + wall-contact audit (Phase 02.4.2.3-D).
 * <p>
 * Uses real Slot map + plan origins. Does not mutate patches. Classification: GEOMETRY.
 */
public final class RoofHighLowAudit {
    private RoofHighLowAudit() {}

    public static final int MAX_PAIR_ANALYSES = 64;

    public static void analyzeReadOnly(List<Component> components) {
        analyzeReadOnly(components, Map.of(), WallPresenceQuery.inactive());
    }

    public static void analyzeReadOnly(
            List<Component> components,
            Map<String, Slot> slotMap,
            WallPresenceQuery wallPresence
    ) {
        RoofHighLowRelation.clearAudit();
        if (components == null || components.isEmpty()) return;
        List<RoofSurfaceQuery.Surface> roofs = RoofSurfaceRegistry.all();
        if (roofs.isEmpty()) return;

        List<Component> masses = collectMassHosts(components);
        if (masses.isEmpty()) return;

        WallPresenceQuery presence = wallPresence == null ? WallPresenceQuery.inactive() : wallPresence;
        Map<String, Slot> slots = slotMap == null ? Map.of() : slotMap;
        int pairs = 0;

        for (RoofSurfaceQuery.Surface roof : roofs) {
            if (roof == null || !roof.authoritative()) continue;
            AnalyzeBudget budget = new AnalyzeBudget(pairs);
            List<RoofHighLowRelation.Result> forRoof = analyzeRoofAgainstMasses(
                    roof, masses, roofs, slots, presence, budget);
            pairs = budget.pairs;
            for (var result : forRoof) {
                RoofHighLowRelation.record(result);
            }
            if (budget.exhausted) return;

            // Multiple executable wall hosts → UNSUPPORTED (do not pick first) — D3.
            long execHosts = forRoof.stream()
                    .filter(RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                    .map(RoofHighLowRelation.Result::highHostId)
                    .distinct()
                    .count();
            if (execHosts > 1) {
                RoofHighLowRelation.record(new RoofHighLowRelation.Result(
                        RoofHighLowRelation.Kind.UNSUPPORTED,
                        roof.roofId(), "", "",
                        RoofWallContact.Evidence.empty(),
                        RoofSpatialRelation.Vertical.UNKNOWN,
                        false,
                        RoofHighLowRelation.Completeness.COMPLETE,
                        List.of("multiple_wall_hosts=" + execHosts)));
            }
        }
    }

    /**
     * Shared host scan for one low roof (pre-commit gate + read-only audit).
     * Does not mutate patches; does not record into lastResults unless caller does.
     */
    public static List<RoofHighLowRelation.Result> analyzeRoofAgainstMasses(
            RoofSurfaceQuery.Surface roof,
            List<Component> components,
            Map<String, Slot> slotMap,
            WallPresenceQuery wallPresence
    ) {
        if (roof == null) return List.of();
        List<Component> masses = collectMassHosts(components);
        List<RoofSurfaceQuery.Surface> roofs = RoofSurfaceRegistry.all();
        AnalyzeBudget budget = new AnalyzeBudget(0);
        return analyzeRoofAgainstMasses(
                roof, masses, roofs,
                slotMap == null ? Map.of() : slotMap,
                wallPresence == null ? WallPresenceQuery.inactive() : wallPresence,
                budget);
    }

    private static List<RoofHighLowRelation.Result> analyzeRoofAgainstMasses(
            RoofSurfaceQuery.Surface roof,
            List<Component> masses,
            List<RoofSurfaceQuery.Surface> allRoofs,
            Map<String, Slot> slots,
            WallPresenceQuery presence,
            AnalyzeBudget budget
    ) {
        List<RoofHighLowRelation.Result> forRoof = new ArrayList<>();
        if (roof == null || masses == null || masses.isEmpty()) return forRoof;
        for (Component high : masses) {
            if (high == null) continue;
            String highId = idOf(high);
            if (highId.isBlank()) continue;
            if (highId.equalsIgnoreCase(roof.hostId())) continue;

            Vec3i slotAnchor = RoofCoordinateContract.slotAnchor(high, slots);
            int highTop = topYPlan(high, slots);
            if (highTop <= roof.attachmentY()) continue;

            if (++budget.pairs > MAX_PAIR_ANALYSES) {
                forRoof.add(new RoofHighLowRelation.Result(
                        RoofHighLowRelation.Kind.UNSUPPORTED,
                        roof.roofId(), highId, "",
                        RoofWallContact.Evidence.empty(),
                        RoofSpatialRelation.Vertical.UNKNOWN,
                        false,
                        RoofHighLowRelation.Completeness.BUDGET_EXCEEDED,
                        List.of("pair_budget_exceeded")));
                budget.exhausted = true;
                return forRoof;
            }

            List<RoofSurfaceQuery.Surface> highRoofs = roofsOnHost(allRoofs, highId);
            RoofSpatialRelation.Query rr = null;
            RoofSurfaceQuery.Surface highRoof = null;
            if (!highRoofs.isEmpty()) {
                highRoof = highRoofs.getFirst();
                for (RoofSurfaceQuery.Surface s : highRoofs) {
                    if (s.attachmentY() > highRoof.attachmentY()) highRoof = s;
                }
                rr = RoofSpatialRelation.classify(roof, highRoof);
            }

            forRoof.add(RoofHighLowRelation.classify(
                    roof, high, slotAnchor, highRoof, rr, presence));
        }
        return forRoof;
    }

    private static List<Component> collectMassHosts(List<Component> components) {
        List<Component> masses = new ArrayList<>();
        if (components == null) return masses;
        for (Component c : components) {
            if (c == null) continue;
            String type = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
            if (type.contains("MASS") || type.contains("TOWER") || type.contains("BODY")) {
                masses.add(c);
            }
        }
        masses.sort(Comparator.comparing(RoofHighLowAudit::idOf, String.CASE_INSENSITIVE_ORDER));
        return masses;
    }

    private static final class AnalyzeBudget {
        int pairs;
        boolean exhausted;

        AnalyzeBudget(int pairs) {
            this.pairs = pairs;
        }
    }

    private static List<RoofSurfaceQuery.Surface> roofsOnHost(
            List<RoofSurfaceQuery.Surface> roofs, String hostId
    ) {
        List<RoofSurfaceQuery.Surface> out = new ArrayList<>();
        if (hostId == null || hostId.isBlank()) return out;
        for (RoofSurfaceQuery.Surface s : roofs) {
            if (s != null && hostId.equalsIgnoreCase(s.hostId())) out.add(s);
        }
        return out;
    }

    private static int topYPlan(Component mass, Map<String, Slot> slotMap) {
        if (mass == null) return Integer.MIN_VALUE;
        Vec3i origin = RoofCoordinateContract.planOrigin(
                idOf(mass), mass, slotMap);
        int h = mass.dimensions() == null ? 0 : Math.max(0, mass.dimensions().height());
        return origin.y() + h;
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
