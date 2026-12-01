package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only high/low + wall-contact audit (Phase 02.4.2.3-D / E3).
 * <p>
 * Roof-to-roof and roof-to-wall candidate scans are independent: wall analysis may
 * filter by host mass height, but roof↔roof must not. Cheap AABB prefilter runs
 * before budget consumption and expensive classify. Classification: GEOMETRY.
 */
public final class RoofHighLowAudit {
    private RoofHighLowAudit() {}

    public static final int MAX_PAIR_ANALYSES = 64;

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
        WallPresenceQuery presence = wallPresence == null ? WallPresenceQuery.inactive() : wallPresence;
        Map<String, Slot> slots = slotMap == null ? Map.of() : slotMap;
        AnalyzeBudget budget = new AnalyzeBudget(0);

        for (RoofSurfaceQuery.Surface roof : roofs) {
            if (roof == null || !roof.authoritative()) continue;
            List<RoofHighLowRelation.Result> forRoof = new ArrayList<>();
            forRoof.addAll(analyzeRoofToRoof(roof, roofs, masses, slots, presence, budget));
            if (budget.exhausted) {
                for (var result : forRoof) RoofHighLowRelation.record(result);
                return;
            }
            forRoof.addAll(analyzeRoofToWall(roof, masses, roofs, slots, presence, budget));
            for (var result : forRoof) {
                RoofHighLowRelation.record(result);
            }
            if (budget.exhausted) return;

            long execHosts = forRoof.stream()
                    .filter(RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                    .map(r -> r.highHostId() == null ? "" : r.highHostId().toLowerCase(Locale.ROOT))
                    .filter(h -> !h.isBlank())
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
     * Includes both roof↔roof and roof↔wall facts.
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
        Map<String, Slot> slots = slotMap == null ? Map.of() : slotMap;
        WallPresenceQuery presence = wallPresence == null ? WallPresenceQuery.inactive() : wallPresence;
        List<RoofHighLowRelation.Result> out = new ArrayList<>();
        out.addAll(analyzeRoofToRoof(roof, roofs, masses, slots, presence, budget));
        if (!budget.exhausted) {
            out.addAll(analyzeRoofToWall(roof, masses, roofs, slots, presence, budget));
        }
        return out;
    }

    /**
     * Roof↔roof only — same-host different eave, high-ridge/low-mass, multi high roofs.
     * Not filtered by host mass topY ≤ attachmentY.
     */
    static List<RoofHighLowRelation.Result> analyzeRoofToRoof(
            RoofSurfaceQuery.Surface roof,
            List<RoofSurfaceQuery.Surface> allRoofs,
            List<Component> masses,
            Map<String, Slot> slots,
            WallPresenceQuery presence,
            AnalyzeBudget budget
    ) {
        List<RoofHighLowRelation.Result> out = new ArrayList<>();
        if (roof == null || allRoofs == null) return out;
        Map<String, Component> massById = indexMasses(masses);
        for (RoofSurfaceQuery.Surface other : allRoofs) {
            if (other == null || other == roof) continue;
            if (!other.authoritative()) continue;
            String otherId = other.roofId();
            if (otherId == null || otherId.isBlank()) continue;
            if (otherId.equalsIgnoreCase(roof.roofId())) continue;
            // Cheap AABB / adjacency prefilter before budget + classify.
            if (!cheapFootprintPrefilter(roof, other)) continue;
            if (++budget.pairs > MAX_PAIR_ANALYSES) {
                out.add(budgetExceeded(roof.roofId(), other.hostId(), otherId));
                budget.exhausted = true;
                return out;
            }
            RoofSpatialRelation.Query rr = RoofSpatialRelation.classify(roof, other);
            if (!spatiallyRelevantRoofPair(roof, other, rr)) continue;
            Component host = massById.get(normalize(other.hostId()));
            if (host == null) {
                // Still record roof↔roof fact with empty host when mass missing.
                out.add(RoofHighLowRelation.classify(
                        roof, null, null, other, rr, presence));
            } else {
                Vec3i slotAnchor = RoofCoordinateContract.slotAnchor(host, slots);
                out.add(RoofHighLowRelation.classify(
                        roof, host, slotAnchor, other, rr, presence));
            }
        }
        return out;
    }

    /**
     * Roof↔wall only — host mass top must exceed roof attachmentY.
     * Wall evidence computed once per host (not per high roof).
     */
    static List<RoofHighLowRelation.Result> analyzeRoofToWall(
            RoofSurfaceQuery.Surface roof,
            List<Component> masses,
            List<RoofSurfaceQuery.Surface> allRoofs,
            Map<String, Slot> slots,
            WallPresenceQuery presence,
            AnalyzeBudget budget
    ) {
        List<RoofHighLowRelation.Result> out = new ArrayList<>();
        if (roof == null || masses == null || masses.isEmpty()) return out;
        Set<String> wallHostsDone = new HashSet<>();
        for (Component high : masses) {
            if (high == null) continue;
            String highId = idOf(high);
            if (highId.isBlank()) continue;
            if (highId.equalsIgnoreCase(roof.hostId())) continue;

            Vec3i slotAnchor = RoofCoordinateContract.slotAnchor(high, slots);
            int highTop = topYPlan(high, slots);
            if (highTop <= roof.attachmentY()) continue;

            String hostKey = highId.toLowerCase(Locale.ROOT);
            if (wallHostsDone.contains(hostKey)) continue;
            wallHostsDone.add(hostKey);

            if (++budget.pairs > MAX_PAIR_ANALYSES) {
                out.add(budgetExceeded(roof.roofId(), highId, ""));
                budget.exhausted = true;
                return out;
            }

            // One wall classify per host. Attach highest roof for context only —
            // wall contact does not depend on repeating per high-roof pair.
            RoofSurfaceQuery.Surface highRoof = null;
            List<RoofSurfaceQuery.Surface> onHost = roofsOnHost(allRoofs, highId);
            if (!onHost.isEmpty()) {
                highRoof = onHost.getFirst();
                for (RoofSurfaceQuery.Surface s : onHost) {
                    if (s != null && s.attachmentY() > highRoof.attachmentY()) highRoof = s;
                }
            }
            RoofSpatialRelation.Query rr = null;
            if (highRoof != null && cheapFootprintPrefilter(roof, highRoof)) {
                rr = RoofSpatialRelation.classify(roof, highRoof);
            }
            out.add(RoofHighLowRelation.classify(
                    roof, high, slotAnchor, highRoof, rr, presence));
        }
        return out;
    }

    /**
     * Keep pairs with projection/edge evidence or clear vertical facts.
     * attachmentY alone never proves different-eave slope intersection (E2/E3).
     */
    static boolean spatiallyRelevantRoofPair(
            RoofSurfaceQuery.Surface low,
            RoofSurfaceQuery.Surface highRoof,
            RoofSpatialRelation.Query rr
    ) {
        if (low == null || highRoof == null) return false;
        if (rr == null) return true;
        var v = rr.vertical();
        if (v == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                || v == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                || v == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE
                || v == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
            return true;
        }
        var h = rr.horizontal();
        if (h == RoofSpatialRelation.Horizontal.EDGE_TOUCH
                || h == RoofSpatialRelation.Horizontal.CORNER_TOUCH
                || h == RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP
                || h == RoofSpatialRelation.Horizontal.CONTAINMENT
                || h == RoofSpatialRelation.Horizontal.COINCIDENT) {
            return true;
        }
        return footprintsMayOverlap(low, highRoof);
    }

    static boolean cheapFootprintPrefilter(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b
    ) {
        if (a == null || b == null) return false;
        if (a.aabbTouches(b)) return true;
        return footprintsMayOverlap(a, b);
    }

    private static boolean footprintsMayOverlap(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b
    ) {
        if (a == null || b == null) return false;
        return a.maxX() >= b.minX() && b.maxX() >= a.minX()
                && a.maxZ() >= b.minZ() && b.maxZ() >= a.minZ();
    }

    private static RoofHighLowRelation.Result budgetExceeded(
            String lowId, String highHostId, String highRoofId
    ) {
        return new RoofHighLowRelation.Result(
                RoofHighLowRelation.Kind.UNSUPPORTED,
                lowId, highHostId, highRoofId,
                RoofWallContact.Evidence.empty(),
                RoofSpatialRelation.Vertical.UNKNOWN,
                false,
                RoofHighLowRelation.Completeness.BUDGET_EXCEEDED,
                List.of("pair_budget_exceeded"));
    }

    private static Map<String, Component> indexMasses(List<Component> masses) {
        java.util.LinkedHashMap<String, Component> out = new java.util.LinkedHashMap<>();
        if (masses == null) return out;
        for (Component c : masses) {
            String id = normalize(idOf(c));
            if (!id.isBlank()) out.put(id, c);
        }
        return out;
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

    static final class AnalyzeBudget {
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

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
