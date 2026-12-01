package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Read-only high/low + wall-contact audit integration (Phase 02.4.2.3-D).
 * <p>
 * Does not modify patches, grants, or occupancy. Classification: GEOMETRY diagnostics.
 */
public final class RoofHighLowAudit {
    private RoofHighLowAudit() {}

    /**
     * Analyse registered roof surfaces against mass hosts. Results go to
     * {@link RoofHighLowRelation#lastResults()} only.
     */
    public static void analyzeReadOnly(List<Component> components) {
        RoofHighLowRelation.clearAudit();
        if (components == null || components.isEmpty()) return;
        if (!RoofSurfaceRegistry.isActive() && RoofSurfaceRegistry.size() == 0) {
            // Surfaces may still be readable after scope if published; try all().
        }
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

        // Pair roofs by attachment height for optional DIFFERENT_EAVE_INTERSECTION.
        for (RoofSurfaceQuery.Surface roof : roofs) {
            if (roof == null || !roof.authoritative()) continue;
            Component host = findMass(masses, roof.hostId());
            // Prefer a taller neighboring mass that is not this roof's own host.
            for (Component high : masses) {
                if (high == null) continue;
                String highId = idOf(high);
                if (highId.isBlank()) continue;
                if (highId.equalsIgnoreCase(roof.hostId())) continue;
                int highTop = topY(high);
                if (highTop <= roof.attachmentY()) continue;

                RoofSurfaceQuery.Surface highRoof = findRoofOnHost(roofs, highId);
                RoofSpatialRelation.Query rr = null;
                if (highRoof != null) {
                    rr = RoofSpatialRelation.classify(roof, highRoof);
                }
                var result = RoofHighLowRelation.classify(roof, high, null, highRoof, rr);
                RoofHighLowRelation.record(result);
                // One primary high host per low roof is enough for audit volume control.
                if (result.kind() == RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL
                        || result.kind() == RoofHighLowRelation.Kind.ROOF_TO_TOWER_WALL
                        || result.kind() == RoofHighLowRelation.Kind.OPENING_CONFLICT
                        || result.kind() == RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION) {
                    break;
                }
            }
            // Also probe own host when roof sits below host top (annex against main wall
            // of same building via taller sibling already covered; own-host wing abut).
            if (host != null) {
                int hostTop = topY(host);
                if (hostTop > roof.attachmentY() + 1) {
                    var own = RoofHighLowRelation.classify(roof, host, null, null, null);
                    if (own.kind() != RoofHighLowRelation.Kind.INDEPENDENT
                            && own.kind() != RoofHighLowRelation.Kind.INVALID_OR_UNKNOWN) {
                        RoofHighLowRelation.record(own);
                    }
                }
            }
        }
    }

    private static Component findMass(List<Component> masses, String hostId) {
        if (hostId == null || hostId.isBlank()) return null;
        for (Component m : masses) {
            if (hostId.equalsIgnoreCase(idOf(m))) return m;
        }
        return null;
    }

    private static RoofSurfaceQuery.Surface findRoofOnHost(
            List<RoofSurfaceQuery.Surface> roofs, String hostId
    ) {
        if (hostId == null || hostId.isBlank()) return null;
        for (RoofSurfaceQuery.Surface s : roofs) {
            if (s != null && hostId.equalsIgnoreCase(s.hostId())) return s;
        }
        return null;
    }

    private static int topY(Component mass) {
        if (mass == null) return Integer.MIN_VALUE;
        int y0 = mass.relativePosition() == null ? 0 : mass.relativePosition().y();
        int h = mass.dimensions() == null ? 0 : Math.max(0, mass.dimensions().height());
        return y0 + h;
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
