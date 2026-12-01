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

        List<Component> masses = new ArrayList<>();
        for (Component c : components) {
            if (c == null) continue;
            String type = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
            if (type.contains("MASS") || type.contains("TOWER") || type.contains("BODY")) {
                masses.add(c);
            }
        }
        if (masses.isEmpty()) return;
        // Deterministic host order (by component_id) — no first-hit order dependence.
        masses.sort(Comparator.comparing(RoofHighLowAudit::idOf, String.CASE_INSENSITIVE_ORDER));

        WallPresenceQuery presence = wallPresence == null ? WallPresenceQuery.inactive() : wallPresence;
        Map<String, Slot> slots = slotMap == null ? Map.of() : slotMap;
        int pairs = 0;

        for (RoofSurfaceQuery.Surface roof : roofs) {
            if (roof == null || !roof.authoritative()) continue;
            List<RoofHighLowRelation.Result> forRoof = new ArrayList<>();
            for (Component high : masses) {
                if (high == null) continue;
                String highId = idOf(high);
                if (highId.isBlank()) continue;
                if (highId.equalsIgnoreCase(roof.hostId())) continue;

                Vec3i slotAnchor = RoofCoordinateContract.slotAnchor(high, slots);
                int highTop = topYPlan(high, slots);
                if (highTop <= roof.attachmentY()) continue;

                if (++pairs > MAX_PAIR_ANALYSES) {
                    RoofHighLowRelation.record(new RoofHighLowRelation.Result(
                            RoofHighLowRelation.Kind.UNSUPPORTED,
                            roof.roofId(), highId, "",
                            RoofWallContact.Evidence.empty(),
                            RoofSpatialRelation.Vertical.UNKNOWN,
                            false,
                            RoofHighLowRelation.Completeness.BUDGET_EXCEEDED,
                            List.of("pair_budget_exceeded")));
                    return;
                }

                // All roofs on high host — prefer highest attachment for eave facts.
                List<RoofSurfaceQuery.Surface> highRoofs = roofsOnHost(roofs, highId);
                RoofSpatialRelation.Query rr = null;
                RoofSurfaceQuery.Surface highRoof = null;
                if (!highRoofs.isEmpty()) {
                    highRoof = highRoofs.getFirst();
                    for (RoofSurfaceQuery.Surface s : highRoofs) {
                        if (s.attachmentY() > highRoof.attachmentY()) highRoof = s;
                    }
                    rr = RoofSpatialRelation.classify(roof, highRoof);
                }

                var result = RoofHighLowRelation.classify(
                        roof, high, slotAnchor, highRoof, rr, presence);
                forRoof.add(result);
                RoofHighLowRelation.record(result);
            }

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
