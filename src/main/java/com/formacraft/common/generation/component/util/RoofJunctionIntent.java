package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.CapabilityGap;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Roof connection design intent (Phase 02.4.2.1 Task E).
 * <p>
 * Spatial relations provide facts only — Java must not auto-decide valley from
 * projected overlap. Owner: USER_EXPLICIT / AI_PLANNED. No building-name keyword routing.
 */
public enum RoofJunctionIntent {
    UNSPECIFIED,
    INDEPENDENT,
    SHARED_EAVE,
    MERGED_ROOF,
    VALLEY_JOIN,
    CROSS_GABLE,
    WALL_ABUTMENT,
    STEPPED_ATTACHMENT,
    COURTYARD_RING;

    public static final String PARAM_INTENT = "roof_junction_intent";
    public static final String PARAM_PEER = "roof_junction_peer_id";
    public static final String PARAM_BY_PEER = "roof_junction_by_peer";

    public record EdgeResult(
            RoofJunctionIntent intent,
            boolean conflict,
            String conflictDetail
    ) {
        public static EdgeResult unspecified() {
            return new EdgeResult(UNSPECIFIED, false, null);
        }

        public static EdgeResult of(RoofJunctionIntent intent) {
            return new EdgeResult(intent == null ? UNSPECIFIED : intent, false, null);
        }

        public static EdgeResult conflict(String detail) {
            return new EdgeResult(UNSPECIFIED, true, detail);
        }

        public boolean isInactive() {
            return conflict || intent == null || intent == UNSPECIFIED || intent == INDEPENDENT;
        }
    }

    public static RoofJunctionIntent parseToken(Object raw) {
        if (raw == null) return UNSPECIFIED;
        String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.isEmpty()) return UNSPECIFIED;
        return switch (s) {
            case "independent", "none", "separate", "disjoint" -> INDEPENDENT;
            case "shared_eave", "sharedeave", "common_eave" -> SHARED_EAVE;
            case "merged_roof", "merged", "merge" -> MERGED_ROOF;
            case "valley_join", "valley", "hip_valley" -> VALLEY_JOIN;
            case "cross_gable", "crossgable" -> CROSS_GABLE;
            case "wall_abutment", "abutment", "wall_join" -> WALL_ABUTMENT;
            case "stepped_attachment", "stepped", "step_attach" -> STEPPED_ATTACHMENT;
            case "courtyard_ring", "courtyard", "ring" -> COURTYARD_RING;
            case "unspecified", "unset", "default" -> UNSPECIFIED;
            default -> UNSPECIFIED;
        };
    }

    /** Resolve pair edge from authored params (no geometry auto-intent). */
    public static EdgeResult forEdge(Component a, Component b) {
        if (a == null || b == null) return EdgeResult.unspecified();
        String aId = idOf(a);
        String bId = idOf(b);
        if (aId.isEmpty() || bId.isEmpty()) return EdgeResult.unspecified();

        RoofJunctionIntent aMap = fromByPeer(a, bId);
        RoofJunctionIntent bMap = fromByPeer(b, aId);
        RoofJunctionIntent aTop = parseToken(param(a, PARAM_INTENT));
        RoofJunctionIntent bTop = parseToken(param(b, PARAM_INTENT));

        RoofJunctionIntent aIntent = aMap != UNSPECIFIED ? aMap : aTop;
        RoofJunctionIntent bIntent = bMap != UNSPECIFIED ? bMap : bTop;

        if (aIntent == UNSPECIFIED && bIntent == UNSPECIFIED) return EdgeResult.unspecified();
        if (aIntent == INDEPENDENT && connects(bIntent)) {
            return EdgeResult.conflict("roof " + aId + " independent vs " + bId + " " + bIntent);
        }
        if (bIntent == INDEPENDENT && connects(aIntent)) {
            return EdgeResult.conflict("roof " + bId + " independent vs " + aId + " " + aIntent);
        }
        if (aIntent != UNSPECIFIED && bIntent != UNSPECIFIED && aIntent != bIntent
                && aIntent != INDEPENDENT && bIntent != INDEPENDENT) {
            return EdgeResult.conflict("conflicting roof junction intents "
                    + aIntent + " vs " + bIntent);
        }
        if (aIntent != UNSPECIFIED) return EdgeResult.of(aIntent);
        return EdgeResult.of(bIntent);
    }

    /**
     * Diagnose illegal intent vs spatial facts — does not rewrite intent.
     */
    public static Optional<CapabilityGap> diagnoseMismatch(
            EdgeResult edge, RoofSpatialRelation.Query relation
    ) {
        if (edge == null || edge.isInactive() || relation == null) return Optional.empty();
        if (edge.conflict()) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_JUNCTION_INTENT_CONFLICT",
                    edge.conflictDetail() == null ? "conflicting roof junction intents" : edge.conflictDetail(),
                    "components[].params." + PARAM_INTENT,
                    List.of("Align roof_junction_intent / roof_junction_by_peer on both roofs")
            ));
        }
        RoofJunctionIntent intent = edge.intent();
        RoofSpatialRelation.Horizontal h = relation.horizontal();
        return switch (intent) {
            case VALLEY_JOIN, MERGED_ROOF, CROSS_GABLE -> {
                if (h == RoofSpatialRelation.Horizontal.DISJOINT
                        || h == RoofSpatialRelation.Horizontal.CORNER_TOUCH) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            intent + " requires projected overlap or edge contact; got " + h,
                            "components[].params." + PARAM_INTENT,
                            List.of("Move roofs to overlap/touch or change junction intent")
                    ));
                }
                if (relation.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION
                        && intent == RoofJunctionIntent.VALLEY_JOIN) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            "valley_join with vertical separation — prefer wall_abutment / stepped_attachment",
                            "components[].params." + PARAM_INTENT,
                            List.of("Use wall_abutment or stepped_attachment when surfaces do not meet")
                    ));
                }
                yield Optional.empty();
            }
            case WALL_ABUTMENT, STEPPED_ATTACHMENT -> {
                if (h == RoofSpatialRelation.Horizontal.DISJOINT) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            intent + " requires contact or overlap; got DISJOINT",
                            "components[].params." + PARAM_INTENT,
                            List.of("Bring roofs into contact or choose independent")
                    ));
                }
                yield Optional.empty();
            }
            case INDEPENDENT -> {
                if (h == RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP
                        || h == RoofSpatialRelation.Horizontal.COINCIDENT
                        || h == RoofSpatialRelation.Horizontal.CONTAINMENT) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            "independent roofs still project-overlap",
                            "components[].params." + PARAM_INTENT,
                            List.of("Separate footprints or choose a join intent")
                    ));
                }
                yield Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    private static boolean connects(RoofJunctionIntent i) {
        return i != null && i != UNSPECIFIED && i != INDEPENDENT;
    }

    @SuppressWarnings("unchecked")
    private static RoofJunctionIntent fromByPeer(Component c, String peerId) {
        if (c == null || c.params() == null || peerId == null) return UNSPECIFIED;
        Object raw = c.params().get(PARAM_BY_PEER);
        if (!(raw instanceof Map<?, ?> map)) return UNSPECIFIED;
        Object v = map.get(peerId);
        if (v == null) {
            for (var e : map.entrySet()) {
                if (peerId.equalsIgnoreCase(String.valueOf(e.getKey()))) {
                    v = e.getValue();
                    break;
                }
            }
        }
        return parseToken(v);
    }

    private static String param(Component c, String key) {
        if (c == null || c.params() == null) return "";
        Object v = c.params().get(key);
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String idOf(Component c) {
        return param(c, "component_id").isEmpty() ? param(c, "componentId") : param(c, "component_id");
    }
}
