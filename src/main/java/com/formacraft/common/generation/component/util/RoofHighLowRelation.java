package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * High/low roof spatial relationship classification (Phase 02.4.2.3-B/D3).
 * <p>
 * Roof-to-roof and roof-to-wall are independent facts. VERTICAL_SEPARATION between
 * roofs must not suppress wall-contact analysis. Never authorizes construction.
 * Classification: GEOMETRY.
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
        UNSUPPORTED,
        INVALID_OR_UNKNOWN
    }

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        MISSING_WALL_DATA,
        MISSING_HEIGHTS
    }

    public record Result(
            Kind kind,
            String lowRoofId,
            String highHostId,
            String highRoofId,
            RoofWallContact.Evidence wallContact,
            RoofSpatialRelation.Vertical roofRoofVertical,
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
            roofRoofVertical = roofRoofVertical == null
                    ? RoofSpatialRelation.Vertical.UNKNOWN : roofRoofVertical;
            completeness = completeness == null ? Completeness.COMPLETE : completeness;
            notes = notes == null ? List.of() : List.copyOf(notes);
        }

        /** Never an automatic construction grant — Kind alone is not a write authority. */
        public boolean authorizesConstruction() {
            return false;
        }

        public boolean suggestsLowerRoofToWall() {
            return (kind == Kind.LOWER_ROOF_TO_HIGH_WALL || kind == Kind.ROOF_TO_TOWER_WALL)
                    && wallContact.allowsRoofSideExecution();
        }
    }

    public static Result classify(
            RoofSurfaceQuery.Surface lowRoof,
            Component highHost,
            Vec3i highHostSlot,
            RoofSurfaceQuery.Surface highRoofOrNull,
            RoofSpatialRelation.Query roofRoofRelationOrNull
    ) {
        return classify(lowRoof, highHost, highHostSlot, highRoofOrNull, roofRoofRelationOrNull,
                WallPresenceQuery.inactive());
    }

    public static Result classify(
            RoofSurfaceQuery.Surface lowRoof,
            Component highHost,
            Vec3i highHostSlot,
            RoofSurfaceQuery.Surface highRoofOrNull,
            RoofSpatialRelation.Query roofRoofRelationOrNull,
            WallPresenceQuery wallPresence
    ) {
        List<String> notes = new ArrayList<>();
        if (lowRoof == null) {
            return new Result(Kind.INVALID_OR_UNKNOWN, "", "", "",
                    RoofWallContact.Evidence.empty(), RoofSpatialRelation.Vertical.UNKNOWN,
                    false, Completeness.MISSING_HEIGHTS, List.of("missing_low_roof"));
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
                    RoofWallContact.Evidence.empty(), RoofSpatialRelation.Vertical.UNKNOWN,
                    false, Completeness.BUDGET_EXCEEDED, List.of("pair_budget_exceeded"));
        }

        // Independent roof↔roof fact (never early-returns before wall analysis) — D3 / P0-04.
        RoofSpatialRelation.Vertical rrV = RoofSpatialRelation.Vertical.UNKNOWN;
        Kind roofRoofKind = null;
        String highRoofId = highRoofOrNull == null ? "" : highRoofOrNull.roofId();
        if (highRoofOrNull != null && roofRoofRelationOrNull != null) {
            rrV = roofRoofRelationOrNull.vertical();
            if (rrV == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                    || rrV == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                    || rrV == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
                // Require real eave / attach ΔY — not any surface meet (D3).
                int dAttach = Math.abs(lowRoof.attachmentY() - highRoofOrNull.attachmentY());
                int dMin = Math.abs(roofRoofRelationOrNull.attachmentDeltaY());
                if (dAttach >= 1 || dMin >= 1) {
                    roofRoofKind = Kind.DIFFERENT_EAVE_INTERSECTION;
                    notes.add("roof_roof=" + rrV + " eaveΔ=" + dAttach);
                } else {
                    notes.add("surface_meet_same_eave=" + rrV);
                }
            } else if (rrV == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
                roofRoofKind = Kind.VERTICAL_SEPARATION;
                notes.add("roof_roof=VERTICAL_SEPARATION");
            }
        }

        // Independent roof↔wall fact.
        RoofWallContact.Evidence contact = RoofWallContact.extract(
                lowRoof, highHost, highHostSlot, wallPresence);

        Kind wallKind = null;
        Completeness comp = Completeness.COMPLETE;
        if (contact.completeness() == RoofWallContact.Completeness.BUDGET_EXCEEDED) {
            wallKind = Kind.INVALID_OR_UNKNOWN;
            comp = Completeness.BUDGET_EXCEEDED;
            notes.add("wall_budget_exceeded");
        } else if (contact.completeness() == RoofWallContact.Completeness.MISSING_WALL_DATA
                && contact.contactClass() != RoofWallContact.ContactClass.ACTUAL_WALL
                && contact.contactClass() != RoofWallContact.ContactClass.CANDIDATE_SHELL
                && contact.contactClass() != RoofWallContact.ContactClass.PROJECTION_ONLY
                && contact.contactClass() != RoofWallContact.ContactClass.NONE) {
            wallKind = Kind.INVALID_OR_UNKNOWN;
            comp = Completeness.MISSING_WALL_DATA;
            notes.add("no_authoritative_wall_domain");
        } else if (contact.hasOpeningConflict()) {
            wallKind = Kind.OPENING_CONFLICT;
            notes.add("opening_conflict_cells=" + contact.protectedOpenings().size());
        } else if (contact.hasActualContact() || contact.allowsRoofSideExecution()) {
            wallKind = isTowerHost(highHost) ? Kind.ROOF_TO_TOWER_WALL : Kind.LOWER_ROOF_TO_HIGH_WALL;
            notes.add("wall_contact_cells=" + contact.contactCells3d().size()
                    + " fragments=" + contact.fragments().size());
            if (contact.roofInvadesInterior()) {
                notes.add("penetrating_cells=" + contact.penetratingRoofCells().size());
            }
        } else if (contact.contactClass() == RoofWallContact.ContactClass.CANDIDATE_SHELL) {
            notes.add("candidate_shell_only");
            // Not a wallKind — leave null so roof-roof VERTICAL_SEPARATION can surface.
        } else if (contact.roofInvadesInterior()) {
            notes.add("roof_invades_without_confirmed_wall");
            // Invasion without confirmed exterior wall — not executable (D.1 Task1).
        } else if (contact.projectionTouchOnly()) {
            notes.add("projection_touch_without_wall");
        } else if (contact.contactClass() == RoofWallContact.ContactClass.CANTILEVER_TOUCH) {
            notes.add("cantilever_touch");
        }

        // Merge: wall abutment wins over mere roof-roof vertical separation (both can coexist).
        Kind finalKind;
        if (wallKind == Kind.LOWER_ROOF_TO_HIGH_WALL || wallKind == Kind.ROOF_TO_TOWER_WALL) {
            finalKind = wallKind;
        } else if (wallKind == Kind.OPENING_CONFLICT) {
            finalKind = Kind.OPENING_CONFLICT;
        } else if (roofRoofKind == Kind.DIFFERENT_EAVE_INTERSECTION) {
            finalKind = Kind.DIFFERENT_EAVE_INTERSECTION;
        } else if (roofRoofKind == Kind.VERTICAL_SEPARATION) {
            finalKind = Kind.VERTICAL_SEPARATION;
        } else if (wallKind == Kind.INVALID_OR_UNKNOWN) {
            finalKind = Kind.INVALID_OR_UNKNOWN;
        } else if (contact.projectionTouchOnly() || contact.roofInvadesInterior()) {
            finalKind = Kind.INDEPENDENT;
        } else {
            finalKind = Kind.INDEPENDENT;
            notes.add("no_wall_contact");
        }

        return new Result(finalKind, lowId, highHostId, highRoofId, contact, rrV,
                contact.projectionTouchOnly(), comp, notes);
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
