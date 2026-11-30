package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.CapabilityGap;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Roof connection design intent (Phase 02.4.2.1 / 02.4.2.2-A/B Task D).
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

        /**
         * Inactive for geometry-driven join work — UNSPECIFIED only.
         * Conflicts and INDEPENDENT remain diagnosable (P0-05).
         */
        public boolean isInactive() {
            return !conflict && (intent == null || intent == UNSPECIFIED);
        }
    }

    public static ParseResult parseTokenStrict(Object raw) {
        if (raw == null) return ParseResult.ok(UNSPECIFIED);
        String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.isEmpty()) return ParseResult.ok(UNSPECIFIED);
        return switch (s) {
            case "independent", "none", "separate", "disjoint" -> ParseResult.ok(INDEPENDENT);
            case "shared_eave", "sharedeave", "common_eave" -> ParseResult.ok(SHARED_EAVE);
            case "merged_roof", "merged", "merge" -> ParseResult.ok(MERGED_ROOF);
            case "valley_join", "valley", "hip_valley" -> ParseResult.ok(VALLEY_JOIN);
            case "cross_gable", "crossgable" -> ParseResult.ok(CROSS_GABLE);
            case "wall_abutment", "abutment", "wall_join" -> ParseResult.ok(WALL_ABUTMENT);
            case "stepped_attachment", "stepped", "step_attach" -> ParseResult.ok(STEPPED_ATTACHMENT);
            case "courtyard_ring", "courtyard", "ring" -> ParseResult.ok(COURTYARD_RING);
            case "unspecified", "unset", "default" -> ParseResult.ok(UNSPECIFIED);
            default -> ParseResult.invalid(s);
        };
    }

    public record ParseResult(RoofJunctionIntent intent, boolean invalid, String token) {
        static ParseResult ok(RoofJunctionIntent i) {
            return new ParseResult(i, false, null);
        }

        static ParseResult invalid(String token) {
            return new ParseResult(UNSPECIFIED, true, token);
        }
    }

    public static RoofJunctionIntent parseToken(Object raw) {
        return parseTokenStrict(raw).intent();
    }

    /**
     * Resolve pair edge from authored params (no geometry auto-intent).
     * Priority: by_peer map → peer_id-scoped top intent → unscoped top intent → UNSPECIFIED.
     */
    public static EdgeResult forEdge(Component a, Component b) {
        if (a == null || b == null) return EdgeResult.unspecified();
        String aId = idOf(a);
        String bId = idOf(b);
        if (aId.isEmpty() || bId.isEmpty()) return EdgeResult.unspecified();
        if (aId.equalsIgnoreCase(bId)) {
            return EdgeResult.conflict("roof junction self-peer: " + aId);
        }

        Optional<EdgeResult> peerDiag = diagnosePeerParams(a, aId);
        if (peerDiag.isPresent()) return peerDiag.get();
        peerDiag = diagnosePeerParams(b, bId);
        if (peerDiag.isPresent()) return peerDiag.get();

        ParseResult aMap = fromByPeerStrict(a, bId);
        ParseResult bMap = fromByPeerStrict(b, aId);
        if (aMap.invalid()) {
            return EdgeResult.conflict("invalid roof_junction_by_peer token for " + aId + ": " + aMap.token());
        }
        if (bMap.invalid()) {
            return EdgeResult.conflict("invalid roof_junction_by_peer token for " + bId + ": " + bMap.token());
        }

        ParseResult aTop = intentTowardPeer(a, bId);
        ParseResult bTop = intentTowardPeer(b, aId);
        if (aTop.invalid()) {
            return EdgeResult.conflict("invalid roof_junction_intent for " + aId + ": " + aTop.token());
        }
        if (bTop.invalid()) {
            return EdgeResult.conflict("invalid roof_junction_intent for " + bId + ": " + bTop.token());
        }

        RoofJunctionIntent aIntent = aMap.intent() != UNSPECIFIED ? aMap.intent() : aTop.intent();
        RoofJunctionIntent bIntent = bMap.intent() != UNSPECIFIED ? bMap.intent() : bTop.intent();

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
     * Conflicts are checked before inactivity (P0-05).
     */
    public static Optional<CapabilityGap> diagnoseMismatch(
            EdgeResult edge, RoofSpatialRelation.Query relation
    ) {
        if (edge == null || relation == null) return Optional.empty();
        if (edge.conflict()) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_JUNCTION_INTENT_CONFLICT",
                    edge.conflictDetail() == null ? "conflicting roof junction intents" : edge.conflictDetail(),
                    "components[].params." + PARAM_INTENT,
                    List.of("Align roof_junction_intent / roof_junction_by_peer on both roofs")
            ));
        }
        if (edge.intent() == null || edge.intent() == UNSPECIFIED) return Optional.empty();

        RoofJunctionIntent intent = edge.intent();
        RoofSpatialRelation.Horizontal h = relation.horizontal();
        RoofSpatialRelation.Vertical v = relation.vertical();
        return switch (intent) {
            case VALLEY_JOIN, MERGED_ROOF, CROSS_GABLE -> {
                if (h == RoofSpatialRelation.Horizontal.DISJOINT
                        || h == RoofSpatialRelation.Horizontal.CORNER_TOUCH
                        || h == RoofSpatialRelation.Horizontal.UNKNOWN) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            intent + " requires projected overlap or edge contact; got " + h,
                            "components[].params." + PARAM_INTENT,
                            List.of("Move roofs to overlap/touch or change junction intent")
                    ));
                }
                if (v == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION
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
                if (h == RoofSpatialRelation.Horizontal.DISJOINT
                        || h == RoofSpatialRelation.Horizontal.UNKNOWN) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            intent + " requires contact or overlap; got " + h,
                            "components[].params." + PARAM_INTENT,
                            List.of("Bring roofs into contact or choose independent")
                    ));
                }
                yield Optional.empty();
            }
            case SHARED_EAVE -> {
                if (!relation.eaveOnlyOverlap()
                        && relation.eaveHorizontal() != RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP
                        && relation.eaveHorizontal() != RoofSpatialRelation.Horizontal.EDGE_TOUCH
                        && h == RoofSpatialRelation.Horizontal.DISJOINT) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            "shared_eave requires eave contact/overlap; got " + h,
                            "components[].params." + PARAM_INTENT,
                            List.of("Extend eaves to meet or change junction intent")
                    ));
                }
                yield Optional.empty();
            }
            case COURTYARD_RING -> {
                if (h == RoofSpatialRelation.Horizontal.DISJOINT
                        && relation.coreHorizontal() == RoofSpatialRelation.Horizontal.DISJOINT) {
                    yield Optional.of(new CapabilityGap(
                            "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                            "courtyard_ring requires related roof footprints",
                            "components[].params." + PARAM_INTENT,
                            List.of("Arrange courtyard-ring roofs around a shared void")
                    ));
                }
                yield Optional.empty();
            }
            case INDEPENDENT -> {
                // Projection overlap is legal when surfaces are vertically separated.
                if (v == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
                    yield Optional.empty();
                }
                if (h == RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP
                        || h == RoofSpatialRelation.Horizontal.COINCIDENT
                        || h == RoofSpatialRelation.Horizontal.CONTAINMENT) {
                    // Missing heights: do not hard-fail independent (UNKNOWN vertical).
                    if (v == RoofSpatialRelation.Vertical.UNKNOWN
                            && relation.completeness()
                            == RoofSpatialRelation.Completeness.MISSING_HEIGHTS) {
                        yield Optional.empty();
                    }
                    if (v == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                            || v == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                            || v == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
                        yield Optional.of(new CapabilityGap(
                                "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                                "independent roofs still meet in surface space (" + v + ")",
                                "components[].params." + PARAM_INTENT,
                                List.of("Separate footprints or choose a join intent")
                        ));
                    }
                    // Overlap with non-separated vertical claim
                    if (v != RoofSpatialRelation.Vertical.UNKNOWN) {
                        yield Optional.of(new CapabilityGap(
                                "E_ROOF_JUNCTION_GEOMETRY_MISMATCH",
                                "independent roofs still project-overlap",
                                "components[].params." + PARAM_INTENT,
                                List.of("Separate footprints or choose a join intent")
                        ));
                    }
                }
                yield Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    private static boolean connects(RoofJunctionIntent i) {
        return i != null && i != UNSPECIFIED && i != INDEPENDENT;
    }

    private static ParseResult fromByPeerStrict(Component c, String peerId) {
        if (c == null || c.params() == null || peerId == null) return ParseResult.ok(UNSPECIFIED);
        Object raw = c.params().get(PARAM_BY_PEER);
        if (!(raw instanceof Map<?, ?> map)) return ParseResult.ok(UNSPECIFIED);
        Object v = map.get(peerId);
        if (v == null) {
            for (var e : map.entrySet()) {
                if (peerId.equalsIgnoreCase(String.valueOf(e.getKey()))) {
                    v = e.getValue();
                    break;
                }
            }
        }
        if (v == null) return ParseResult.ok(UNSPECIFIED);
        return parseTokenStrict(v);
    }

    /**
     * Top-level intent applies to all neighbors unless {@link #PARAM_PEER} scopes it.
     * When peer_id is set and does not match this edge, returns UNSPECIFIED (no diffusion).
     */
    private static ParseResult intentTowardPeer(Component c, String peerId) {
        if (c == null || c.params() == null) return ParseResult.ok(UNSPECIFIED);
        Object raw = c.params().get(PARAM_INTENT);
        if (raw == null) return ParseResult.ok(UNSPECIFIED);
        ParseResult parsed = parseTokenStrict(raw);
        if (parsed.invalid() || parsed.intent() == UNSPECIFIED) return parsed;
        Set<String> peers = junctionPeersOnly(c);
        if (peers.isEmpty()) {
            // Unscoped top-level intent applies to all neighbors.
            return parsed;
        }
        if (!peers.contains(peerId)) {
            return ParseResult.ok(UNSPECIFIED);
        }
        return parsed;
    }

    public static Set<String> junctionPeersOnly(Component c) {
        Set<String> out = new LinkedHashSet<>();
        if (c == null || c.params() == null) return out;
        addPeer(out, c.params().get(PARAM_PEER));
        return out;
    }

    private static Optional<EdgeResult> diagnosePeerParams(Component c, String selfId) {
        if (c == null || c.params() == null) return Optional.empty();
        Set<String> peers = junctionPeersOnly(c);
        if (peers.contains(selfId)) {
            return Optional.of(EdgeResult.conflict(
                    "roof_junction_peer_id self-reference on " + selfId));
        }
        Object byPeer = c.params().get(PARAM_BY_PEER);
        if (byPeer instanceof Map<?, ?> map) {
            for (var e : map.entrySet()) {
                String key = String.valueOf(e.getKey()).trim();
                if (key.equalsIgnoreCase(selfId)) {
                    return Optional.of(EdgeResult.conflict(
                            "roof_junction_by_peer self-key on " + selfId));
                }
                ParseResult pr = parseTokenStrict(e.getValue());
                if (pr.invalid()) {
                    return Optional.of(EdgeResult.conflict(
                            "invalid roof_junction_by_peer[" + key + "]=" + pr.token()));
                }
            }
        }
        return Optional.empty();
    }

    private static void addPeer(Set<String> out, Object raw) {
        if (raw == null) return;
        if (raw instanceof Collection<?> col) {
            for (Object o : col) addPeer(out, o);
            return;
        }
        String s = String.valueOf(raw).trim();
        if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) out.add(s);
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
