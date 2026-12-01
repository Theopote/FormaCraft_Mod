package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * High/low roof spatial relationship classification (Phase 02.4.2.3-B).
 * <p>
 * Read-only geometry facts. Does <strong>not</strong> authorize trim, wall cut, or
 * COMPOSED grants. Classification: GEOMETRY.
 */
public final class RoofHighLowRelation {
    private RoofHighLowRelation() {}

    public enum Kind {
        LOWER_ROOF_TO_HIGH_WALL,
        DIFFERENT_EAVE_INTERSECTION,
        ROOF_TO_TOWER_WALL,
        VERTICAL_SEPARATION,
        INDEPENDENT,
        OPENING_CONFLICT,
        INVALID_OR_UNKNOWN
    }

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        MISSING_WALL_DATA,
        MISSING_HEIGHTS
    }

    /**
     * @param kind               relation label (not an execution order)
     * @param lowRoofId          lower attachment / surface roof
     * @param highHostId         higher host mass / tower id
     * @param highRoofId         optional higher roof id when slope-intersect
     * @param wallContact        actual wall contact evidence (may be empty)
     * @param projectionOnly     true when only XZ projection evidence exists
     * @param completeness       data completeness
     * @param notes              diagnostic notes
     */
    public record Result(
            Kind kind,
            String lowRoofId,
            String highHostId,
            String highRoofId,
            RoofWallContact.Evidence wallContact,
            boolean projectionOnly,
            Completeness completeness,
            List<String> notes
    ) {
        public Result {
            kind = kind == null ? Kind.INVALID_OR_UNKNOWN : kind;
            lowRoofId = lowRoofId == null ? "" : lowRoofId.trim();
            highHostId = highHostId == null ? "" : highHostId.trim();
            highRoofId = highRoofId == null ? "" : highRoofId.trim();
            wallContact = wallContact == null ? RoofWallContact.Evidence.empty() : wallContact;
            completeness = completeness == null ? Completeness.COMPLETE : completeness;
            notes = notes == null ? List.of() : List.copyOf(notes);
        }

        /** Never an automatic construction grant. */
        public boolean authorizesConstruction() {
            return false;
        }
    }

    /**
     * Classify a lower roof against a higher host wall / optional higher roof.
     * Prefer real wall-contact evidence over EDGE_TOUCH + attach ΔY alone.
     */
    public static Result classify(
            RoofSurfaceQuery.Surface lowRoof,
            Component highHost,
            Vec3i highHostSlot,
            RoofSurfaceQuery.Surface highRoofOrNull,
            RoofSpatialRelation.Query roofRoofRelationOrNull
    ) {
        List<String> notes = new ArrayList<>();
        if (lowRoof == null) {
            return new Result(Kind.INVALID_OR_UNKNOWN, "", "", "",
                    RoofWallContact.Evidence.empty(), false,
                    Completeness.MISSING_HEIGHTS, List.of("missing_low_roof"));
        }
        String lowId = lowRoof.roofId();
        String highHostId = idOf(highHost);
        if (highHostId.isBlank() && highHost != null) {
            highHostId = safeType(highHost.componentType());
        }

        if (roofRoofRelationOrNull != null
                && roofRoofRelationOrNull.completeness() == RoofSpatialRelation.Completeness.BUDGET_EXCEEDED) {
            return new Result(Kind.INVALID_OR_UNKNOWN, lowId, highHostId,
                    highRoofOrNull == null ? "" : highRoofOrNull.roofId(),
                    RoofWallContact.Evidence.empty(), false,
                    Completeness.BUDGET_EXCEEDED, List.of("pair_budget_exceeded"));
        }

        // Different-eave slope intersection (roof↔roof) — not wall abutment.
        if (highRoofOrNull != null && roofRoofRelationOrNull != null) {
            var v = roofRoofRelationOrNull.vertical();
            if (v == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                    || v == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                    || v == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
                notes.add("surface_relation=" + v);
                return new Result(Kind.DIFFERENT_EAVE_INTERSECTION, lowId, highHostId,
                        highRoofOrNull.roofId(), RoofWallContact.Evidence.empty(), false,
                        Completeness.COMPLETE, notes);
            }
            if (v == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
                notes.add("roofs_vertically_separated h=" + roofRoofRelationOrNull.horizontal());
                return new Result(Kind.VERTICAL_SEPARATION, lowId, highHostId,
                        highRoofOrNull.roofId(), RoofWallContact.Evidence.empty(), false,
                        Completeness.COMPLETE, notes);
            }
        }

        RoofWallContact.Evidence contact = RoofWallContact.extract(
                lowRoof, highHost, highHostSlot);
        if (contact.completeness() == RoofWallContact.Completeness.BUDGET_EXCEEDED) {
            return new Result(Kind.INVALID_OR_UNKNOWN, lowId, highHostId, "",
                    contact, false, Completeness.BUDGET_EXCEEDED, List.of("wall_budget_exceeded"));
        }
        if (contact.completeness() == RoofWallContact.Completeness.MISSING_WALL_DATA) {
            notes.add("no_authoritative_wall_domain");
            return new Result(Kind.INVALID_OR_UNKNOWN, lowId, highHostId, "",
                    contact, true, Completeness.MISSING_WALL_DATA, notes);
        }
        if (contact.hasOpeningConflict()) {
            notes.add("opening_conflict_cells=" + contact.protectedOpenings().size());
            return new Result(Kind.OPENING_CONFLICT, lowId, highHostId, "",
                    contact, false, Completeness.COMPLETE, notes);
        }
        if (contact.hasActualContact()) {
            Kind kind = isTowerHost(highHost) ? Kind.ROOF_TO_TOWER_WALL : Kind.LOWER_ROOF_TO_HIGH_WALL;
            notes.add("contact_cells=" + contact.contactCells3d().size());
            return new Result(kind, lowId, highHostId, "",
                    contact, false, Completeness.COMPLETE, notes);
        }
        if (contact.projectionTouchOnly()) {
            notes.add("projection_touch_without_wall");
            return new Result(Kind.INDEPENDENT, lowId, highHostId, "",
                    contact, true, Completeness.COMPLETE, notes);
        }
        if (contact.roofInvadesInterior()) {
            notes.add("roof_invades_interior");
            return new Result(Kind.INVALID_OR_UNKNOWN, lowId, highHostId, "",
                    contact, false, Completeness.COMPLETE, notes);
        }
        notes.add("no_wall_contact");
        return new Result(Kind.INDEPENDENT, lowId, highHostId, "",
                contact, false, Completeness.COMPLETE, notes);
    }

    private static boolean isTowerHost(Component host) {
        if (host == null) return false;
        String type = safeType(host.componentType());
        if (type.contains("TOWER")) return true;
        String role = param(host, "mass_role", "role", "component_role");
        return role != null && role.toUpperCase(Locale.ROOT).contains("TOWER");
    }

    private static String safeType(String t) {
        return t == null ? "" : t.trim().toUpperCase(Locale.ROOT);
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }

    private static String param(Component c, String... keys) {
        if (c == null || c.params() == null || keys == null) return null;
        for (String k : keys) {
            Object v = c.params().get(k);
            if (v != null) {
                String s = String.valueOf(v).trim();
                if (!s.isEmpty()) return s;
            }
        }
        return null;
    }

    /** Compile-scoped audit store (read-only). */
    private static final ThreadLocal<List<Result>> AUDIT = ThreadLocal.withInitial(ArrayList::new);

    public static void clearAudit() {
        AUDIT.get().clear();
    }

    public static void record(Result r) {
        if (r != null) AUDIT.get().add(r);
    }

    public static List<Result> lastResults() {
        return List.copyOf(AUDIT.get());
    }

    public static boolean anyKind(Kind kind) {
        for (Result r : AUDIT.get()) {
            if (r.kind() == kind) return true;
        }
        return false;
    }
}
