package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
        /**
         * True slope intersection only ({@link RoofSpatialRelation.Vertical#SURFACE_INTERSECTION}).
         * Never granted from SURFACE_TOUCH / COINCIDENT alone.
         */
        DIFFERENT_EAVE_INTERSECTION,
        /** Local surface contact without crossing — not a trim grant. */
        SURFACE_TOUCH,
        /** Local coplanar overlap — dedupe/independent, not slope trim. */
        COINCIDENT_SURFACE,
        /** Horizontal eave/edge contact without surface crossing. */
        EAVE_CONTACT,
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

        /**
         * Slope-trim candidacy requires true SURFACE_INTERSECTION fact — not Kind alone,
         * and never SURFACE_TOUCH / COINCIDENT / EAVE_CONTACT.
         */
        public boolean suggestsDifferentEaveSlopeTrim() {
            return kind == Kind.DIFFERENT_EAVE_INTERSECTION
                    && roofRoofVertical == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION;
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

    /**
     * Roof↔roof fact only — does not extract wall contact (E/F/G Task5).
     */
    public static Result classifyRoofToRoofOnly(
            RoofSurfaceQuery.Surface lowRoof,
            RoofSurfaceQuery.Surface highRoof,
            RoofSpatialRelation.Query roofRoofRelationOrNull
    ) {
        return classify(lowRoof, null, null, highRoof, roofRoofRelationOrNull,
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

        // Independent roof↔roof fact (never early-returns before wall analysis) — E3 Task3.
        // Strict: INTERSECTION / TOUCH / COINCIDENT / EAVE_CONTACT / SEPARATION stay distinct.
        // attachmentY ≠ actual eave/ridge height — both recorded; attach Δ alone never proves eave Δ.
        RoofSpatialRelation.Vertical rrV = RoofSpatialRelation.Vertical.UNKNOWN;
        Kind roofRoofKind = null;
        String highRoofId = highRoofOrNull == null ? "" : highRoofOrNull.roofId();
        if (highRoofOrNull != null && roofRoofRelationOrNull != null) {
            rrV = roofRoofRelationOrNull.vertical();
            int dAttach = Math.abs(lowRoof.attachmentY() - highRoofOrNull.attachmentY());
            int lowEave = actualEaveHeight(lowRoof);
            int highEave = actualEaveHeight(highRoofOrNull);
            int lowRidge = actualRidgeHeight(lowRoof);
            int highRidge = actualRidgeHeight(highRoofOrNull);
            int dEave = Math.abs(lowEave - highEave);
            notes.add("attachY=" + lowRoof.attachmentY() + "/" + highRoofOrNull.attachmentY()
                    + " eaveY=" + lowEave + "/" + highEave
                    + " ridgeY=" + lowRidge + "/" + highRidge);
            if (rrV == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION) {
                // DIFFERENT_EAVE only when actual eave elevations differ — never attachY alone,
                // and never same-eave surface intersection.
                if (dEave >= 1) {
                    roofRoofKind = Kind.DIFFERENT_EAVE_INTERSECTION;
                    notes.add("roof_roof=SURFACE_INTERSECTION eaveΔ=" + dEave
                            + " attachΔ=" + dAttach);
                } else {
                    notes.add("surface_intersection_same_eave attachΔ=" + dAttach
                            + " (not DIFFERENT_EAVE)");
                    // Leave roofRoofKind null — equal-eave composition may still handle.
                }
            } else if (rrV == RoofSpatialRelation.Vertical.SURFACE_TOUCH) {
                roofRoofKind = Kind.SURFACE_TOUCH;
                notes.add("roof_roof=SURFACE_TOUCH (no slope-trim grant)");
            } else if (rrV == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
                roofRoofKind = Kind.COINCIDENT_SURFACE;
                notes.add("roof_roof=COINCIDENT_SURFACE (dedupe/independent)");
            } else if (rrV == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
                roofRoofKind = Kind.VERTICAL_SEPARATION;
                notes.add("roof_roof=VERTICAL_SEPARATION");
            } else if (isEaveContactOnly(roofRoofRelationOrNull)) {
                roofRoofKind = Kind.EAVE_CONTACT;
                notes.add("roof_roof=EAVE_CONTACT");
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

        // Merge: wall abutment wins over mere roof-roof facts (both can coexist).
        Kind finalKind;
        if (wallKind == Kind.LOWER_ROOF_TO_HIGH_WALL || wallKind == Kind.ROOF_TO_TOWER_WALL) {
            finalKind = wallKind;
        } else if (wallKind == Kind.OPENING_CONFLICT) {
            finalKind = Kind.OPENING_CONFLICT;
        } else if (roofRoofKind == Kind.DIFFERENT_EAVE_INTERSECTION
                || roofRoofKind == Kind.SURFACE_TOUCH
                || roofRoofKind == Kind.COINCIDENT_SURFACE
                || roofRoofKind == Kind.EAVE_CONTACT
                || roofRoofKind == Kind.VERTICAL_SEPARATION) {
            finalKind = roofRoofKind;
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

    /**
     * Actual eave ≈ min height on eave-footprint perimeter (preferred), else eave footprint,
     * else surface min. Falls back to attachmentY when heights missing. Not attachmentY itself.
     */
    public static int actualEaveHeight(RoofSurfaceQuery.Surface s) {
        if (s == null) return 0;
        if (!s.hasHeights()) return s.attachmentY();
        Set<Long> eave = s.eaveFootprint();
        if (eave == null || eave.isEmpty()) eave = s.footprintMask();
        int min = minHeightOn(s, perimeterOf(eave));
        if (min == Integer.MAX_VALUE) min = minHeightOn(s, eave);
        if (min == Integer.MAX_VALUE) {
            for (int h : s.surfaceHeightByXz().values()) {
                if (h < min) min = h;
            }
        }
        return min == Integer.MAX_VALUE ? s.attachmentY() : min;
    }

    /** Actual ridge ≈ max surface height; falls back to attachmentY + designRise. */
    public static int actualRidgeHeight(RoofSurfaceQuery.Surface s) {
        if (s == null) return 0;
        if (!s.hasHeights()) return s.attachmentY() + Math.max(0, s.designRise());
        int max = Integer.MIN_VALUE;
        for (int h : s.surfaceHeightByXz().values()) {
            if (h > max) max = h;
        }
        return max == Integer.MIN_VALUE
                ? s.attachmentY() + Math.max(0, s.designRise()) : max;
    }

    /** True when actual eave elevations match within {@code tol} (default 0 = exact). */
    public static boolean equalActualEave(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, int tol
    ) {
        if (a == null || b == null) return false;
        return Math.abs(actualEaveHeight(a) - actualEaveHeight(b)) <= Math.max(0, tol);
    }

    private static int minHeightOn(RoofSurfaceQuery.Surface s, Set<Long> cells) {
        int min = Integer.MAX_VALUE;
        if (s == null || cells == null) return min;
        for (long k : cells) {
            Integer h = s.heightAt(k);
            if (h != null && h < min) min = h;
        }
        return min;
    }

    private static Set<Long> perimeterOf(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            boolean edge = false;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (!MassBooleanComposition.inPackRange2(x + d[0], z + d[1])
                        || !cells.contains(MassBooleanComposition.pack2(x + d[0], z + d[1]))) {
                    edge = true;
                    break;
                }
            }
            if (edge) out.add(k);
        }
        return out.isEmpty() ? Set.copyOf(cells) : out;
    }

    private static boolean isEaveContactOnly(RoofSpatialRelation.Query rr) {
        if (rr == null) return false;
        if (rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                || rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                || rr.vertical() == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE
                || rr.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
            return false;
        }
        var h = rr.horizontal();
        return h == RoofSpatialRelation.Horizontal.EDGE_TOUCH
                || h == RoofSpatialRelation.Horizontal.CORNER_TOUCH
                || rr.eaveOnlyOverlap();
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
