package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofJunctionCandidates;
import com.formacraft.common.generation.component.util.RoofJunctionIntent;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.1 Task G — RJ01–RJ16 roof spatial relation facts.
 */
class RoofSpatialRelation02421Test {

    @Test
    void rj01_fullyDisjoint() {
        var a = rect("a", 0, 0, 0, 4, 4, 3);
        var b = rect("b", 20, 0, 20, 4, 4, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.DISJOINT, q.horizontal());
        assertTrue(q.overlapCore().isEmpty());
        assertTrue(q.contactEdge().isEmpty());
    }

    @Test
    void rj02_edgeTouch() {
        var a = rect("a", 0, 0, 0, 4, 4, 3);
        var b = rect("b", 4, 0, 0, 4, 4, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.EDGE_TOUCH, q.horizontal());
        assertFalse(q.contactEdge().isEmpty());
        assertTrue(q.overlapCore().isEmpty());
    }

    @Test
    void rj03_cornerTouch() {
        var a = rect("a", 0, 0, 0, 4, 4, 3);
        var b = rect("b", 4, 0, 4, 4, 4, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.CORNER_TOUCH, q.horizontal());
        assertFalse(q.contactCorner().isEmpty());
        assertTrue(q.contactEdge().isEmpty());
    }

    @Test
    void rj04_partialOverlap() {
        var a = rect("a", 0, 0, 0, 6, 6, 3);
        var b = rect("b", 3, 0, 3, 6, 6, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP, q.horizontal());
        assertEquals(9, q.overlapCore().size());
    }

    @Test
    void rj05_lShapeComposition() {
        Set<Long> l = new LinkedHashSet<>();
        for (int x = 0; x < 8; x++) for (int z = 0; z < 4; z++) l.add(MassBooleanComposition.pack2(x, z));
        for (int x = 0; x < 4; x++) for (int z = 4; z < 8; z++) l.add(MassBooleanComposition.pack2(x, z));
        var wing = rect("wing", 4, 0, 4, 4, 4, 3);
        var main = surface("main", "h", l, l, Set.of(), 0, false);
        var q = RoofSpatialRelation.classify(main, wing);
        assertNotEquals(RoofSpatialRelation.Horizontal.DISJOINT, q.horizontal());
        assertTrue(!q.overlapCore().isEmpty() || !q.contactEdge().isEmpty() || !q.overlapEave().isEmpty());
    }

    @Test
    void rj06_tJunction() {
        var bar = rect("bar", 0, 0, 0, 12, 4, 3);
        var stem = rect("stem", 4, 0, 4, 4, 6, 3);
        var q = RoofSpatialRelation.classify(bar, stem);
        assertEquals(RoofSpatialRelation.Horizontal.EDGE_TOUCH, q.horizontal());
        assertFalse(q.contactEdge().isEmpty());
    }

    @Test
    void rj07_crossComposition() {
        var h = rect("h", 0, 0, 3, 12, 4, 3);
        var v = rect("v", 4, 0, 0, 4, 12, 3);
        var q = RoofSpatialRelation.classify(h, v);
        assertEquals(RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP, q.horizontal());
        assertEquals(16, q.overlapCore().size());
    }

    @Test
    void rj08_sameProjection_differentElevation() {
        var low = rect("low", 0, 0, 0, 6, 6, 3);
        var high = rect("high", 0, 8, 0, 6, 6, 3);
        var q = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Horizontal.COINCIDENT, q.horizontal());
        // Missing heights: attach ΔY is retained but must not claim VERTICAL_SEPARATION (P0-02).
        assertEquals(RoofSpatialRelation.Vertical.UNKNOWN, q.vertical());
        assertEquals(-8, q.attachmentDeltaY());
        assertEquals(RoofSpatialRelation.Completeness.MISSING_HEIGHTS, q.completeness());
    }

    @Test
    void rj09_lowRoofIntoHighWall() {
        var main = rect("main", 0, 4, 0, 10, 10, 4);
        var annex = rect("annex", 10, 0, 2, 6, 6, 3);
        var q = RoofSpatialRelation.classify(main, annex);
        assertEquals(RoofSpatialRelation.Horizontal.EDGE_TOUCH, q.horizontal());
        assertEquals(RoofSpatialRelation.Vertical.UNKNOWN, q.vertical());
        var intent = RoofJunctionIntent.EdgeResult.of(RoofJunctionIntent.WALL_ABUTMENT);
        assertTrue(RoofJunctionIntent.diagnoseMismatch(intent, q).isEmpty());
        // Overlapping cores with separated surface heights → valley_join mismatches.
        Set<Long> fp = rectPack(0, 0, 6, 6);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (long k : fp) {
            ha.put(k, 12);
            hb.put(k, 4);
        }
        var high = new RoofSurfaceQuery.Surface(
                "high", "h", "r", fp, fp, Set.of(), ha, Map.of(),
                8, false, 1, 3, 0, 5, 0, 5, true);
        var low = new RoofSurfaceQuery.Surface(
                "low", "h", "r", fp, fp, Set.of(), hb, Map.of(),
                0, false, 1, 3, 0, 5, 0, 5, true);
        var qSep = RoofSpatialRelation.classify(high, low);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, qSep.vertical());
        var valley = RoofJunctionIntent.EdgeResult.of(RoofJunctionIntent.VALLEY_JOIN);
        assertTrue(RoofJunctionIntent.diagnoseMismatch(valley, qSep).isPresent());
        assertFalse(q.contactEdge().isEmpty());
    }

    @Test
    void rj10_smallContainedInLarge() {
        var large = rect("large", 0, 0, 0, 12, 12, 4);
        var small = rect("small", 3, 0, 3, 4, 4, 3);
        var q = RoofSpatialRelation.classify(large, small);
        assertEquals(RoofSpatialRelation.Horizontal.CONTAINMENT, q.horizontal());
        assertEquals(16, q.overlapCore().size());
    }

    @Test
    void rj11_eaveOnlyOverlap() {
        Map<String, Object> pa = baseParams("eaveA");
        pa.put("overhang", 2);
        Map<String, Object> pb = baseParams("eaveB");
        pb.put("overhang", 2);
        var a = RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(4, 4, 3), List.of(), pa));
        var b = RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(5, 4, 0), new Dimensions(4, 4, 3), List.of(), pb));
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP, q.horizontal());
        assertTrue(q.eaveOnlyOverlap());
        assertTrue(q.overlapCore().isEmpty());
        assertFalse(q.overlapEave().isEmpty());
    }

    @Test
    void rj12_surfaceIntersection() {
        Set<Long> fp = rectPack(0, 0, 4, 4);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        // Crossing slopes: +2 then -2 across adjacent samples (P0-03).
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 8 - x);
                hb.put(k, 5 + x);
            }
        }
        var a = new RoofSurfaceQuery.Surface("a", "h", "r", fp, fp, Set.of(), ha, 4, false, 1, 3, 0, 3, 0, 3);
        var b = new RoofSurfaceQuery.Surface("b", "h", "r", fp, fp, Set.of(), hb, 4, false, 1, 3, 0, 3, 0, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, q.vertical());
        assertFalse(q.junctionCandidates().isEmpty());
        assertFalse(q.intersection().crossingEdges().isEmpty());
    }

    @Test
    void rj12b_coplanarSurface_notForcedIntersection() {
        Set<Long> fp = rectPack(0, 0, 4, 4);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (long k : fp) {
            ha.put(k, 5);
            hb.put(k, 5);
        }
        var a = new RoofSurfaceQuery.Surface("a", "h", "r", fp, fp, Set.of(), ha, 4, false, 1, 3, 0, 3, 0, 3);
        var b = new RoofSurfaceQuery.Surface("b", "h", "r", fp, fp, Set.of(), hb, 4, false, 1, 3, 0, 3, 0, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Vertical.COINCIDENT_SURFACE, q.vertical());
    }

    @Test
    void intentConflict_diagnoseNotSwallowed() {
        Component a = roofComponent("r1", Map.of("roof_junction_intent", "independent"));
        Component b = roofComponent("r2", Map.of("roof_junction_intent", "valley_join"));
        var edge = RoofJunctionIntent.forEdge(a, b);
        assertTrue(edge.conflict());
        var rel = RoofSpatialRelation.classify(rect("r1", 0, 0, 0, 4, 4, 3), rect("r2", 2, 0, 0, 4, 4, 3));
        assertTrue(RoofJunctionIntent.diagnoseMismatch(edge, rel).isPresent());
        assertEquals("E_ROOF_JUNCTION_INTENT_CONFLICT",
                RoofJunctionIntent.diagnoseMismatch(edge, rel).get().code());
    }

    @Test
    void peerIntent_doesNotDiffuseToThirdRoof() {
        Component a = roofComponent("A", Map.of(
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "B"));
        Component b = roofComponent("B", Map.of(
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "A"));
        Component c = roofComponent("C", Map.of());
        var ab = RoofJunctionIntent.forEdge(a, b);
        var ac = RoofJunctionIntent.forEdge(a, c);
        assertEquals(RoofJunctionIntent.VALLEY_JOIN, ab.intent());
        assertFalse(ab.conflict());
        assertEquals(RoofJunctionIntent.UNSPECIFIED, ac.intent());
    }

    @Test
    void swapped_bilateralContactsReverse() {
        var a = rect("a", 0, 0, 0, 4, 4, 3);
        var b = rect("b", 4, 0, 0, 4, 4, 3);
        var ab = RoofSpatialRelation.classify(a, b);
        var swapped = ab.swapped();
        assertEquals(ab.contactEdgeA(), swapped.contactEdgeB());
        assertEquals(ab.contactEdgeB(), swapped.contactEdgeA());
        assertFalse(ab.contactEdgeA().isEmpty());
        assertFalse(ab.contactEdgeB().isEmpty());
    }

    @Test
    void rj13_courtyardOpeningPreserved() {
        Set<Long> ring = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) {
            if (x >= 3 && x < 7 && z >= 3 && z < 7) continue;
            ring.add(MassBooleanComposition.pack2(x, z));
        }
        Set<Long> hole = new LinkedHashSet<>();
        for (int x = 3; x < 7; x++) for (int z = 3; z < 7; z++) {
            hole.add(MassBooleanComposition.pack2(x, z));
        }
        var courtyard = surface("yard", "h", ring, ring, hole, 4, false);
        var wing = rect("wing", 12, 4, 0, 4, 4, 3);
        var q = RoofSpatialRelation.classify(courtyard, wing);
        assertEquals(RoofSpatialRelation.Horizontal.DISJOINT, q.horizontal());
        var cand = RoofJunctionCandidates.from(courtyard, wing, q);
        assertTrue(cand.openingMustKeep().containsAll(hole));
    }

    @Test
    void rj14_negativeCoordsAndNonzeroOrigin() {
        var a = rect("a", -8, 2, -8, 4, 4, 3);
        var b = rect("b", -4, 2, -8, 4, 4, 3);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.EDGE_TOUCH, q.horizontal());
        assertFalse(q.contactEdge().isEmpty());
    }

    @Test
    void rj15_swapAndTranslateSymmetric() {
        var a = rect("a", 0, 0, 0, 6, 6, 3);
        var b = rect("b", 3, 1, 3, 6, 6, 3);
        var ab = RoofSpatialRelation.classify(a, b);
        var ba = RoofSpatialRelation.classify(b, a);
        assertEquals(ab.horizontal(), ba.horizontal());
        assertEquals(ab.overlapCore(), ba.overlapCore());
        assertEquals(-ab.attachmentDeltaY(), ba.attachmentDeltaY());

        var a2 = rect("a", 10, 0, 10, 6, 6, 3);
        var b2 = rect("b", 13, 1, 13, 6, 6, 3);
        var translated = RoofSpatialRelation.classify(a2, b2);
        assertEquals(ab.horizontal(), translated.horizontal());
        assertEquals(ab.overlapCore().size(), translated.overlapCore().size());
        assertEquals(ab.attachmentDeltaY(), translated.attachmentDeltaY());
    }

    @Test
    void rj16_threeRoofRelationSet() {
        var a = rect("a", 0, 0, 0, 6, 6, 3);
        var b = rect("b", 8, 0, 0, 6, 6, 3);
        var c = rect("c", 3, 0, 8, 6, 6, 3);
        var all = RoofSpatialRelation.classifyAll(List.of(a, b, c));
        assertEquals(3, all.size());
        assertTrue(all.stream().anyMatch(q -> q.horizontal() == RoofSpatialRelation.Horizontal.DISJOINT));
        // Relation query must not mutate surfaces.
        assertEquals(36, a.footprintMask().size());
        assertEquals(36, b.footprintMask().size());
    }

    @Test
    void junctionIntent_independentVsValley_conflicts() {
        Component a = roofComponent("r1", Map.of(
                "roof_junction_intent", "independent"));
        Component b = roofComponent("r2", Map.of(
                "roof_junction_intent", "valley_join"));
        var edge = RoofJunctionIntent.forEdge(a, b);
        assertTrue(edge.conflict());
    }

    private static RoofSurfaceQuery.Surface rect(
            String id, int x, int y, int z, int w, int d, int h
    ) {
        Map<String, Object> p = baseParams(id);
        return RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, h), List.of(), p));
    }

    private static RoofSurfaceQuery.Surface withHeights(
            RoofSurfaceQuery.Surface base, Map<Long, Integer> heights
    ) {
        return new RoofSurfaceQuery.Surface(
                base.roofId(), base.hostId(), base.regionId(),
                base.footprintMask(), base.eaveFootprint(), base.openingProjection(),
                heights, Map.of(),
                base.attachmentY(), base.ridgeAlongDepth(), base.thickness(), base.designRise(),
                base.minX(), base.maxX(), base.minZ(), base.maxZ(),
                true);
    }

    private static Component roofComponent(String id, Map<String, Object> extra) {
        Map<String, Object> p = baseParams(id);
        p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(0, 4, 0),
                new Dimensions(6, 6, 3), List.of(), p);
    }

    private static Map<String, Object> baseParams(String id) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", "host");
        p.put("roof_type", "gable");
        p.put("anchor_mode", "min_corner");
        return p;
    }

    private static Set<Long> rectPack(int ox, int oz, int w, int d) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (int x = ox; x < ox + w; x++) {
            for (int z = oz; z < oz + d; z++) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static RoofSurfaceQuery.Surface surface(
            String id, String host, Set<Long> core, Set<Long> eave, Set<Long> openings,
            int attachY, boolean alongDepth
    ) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : eave) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, id + "#r", core, eave, openings, Map.of(),
                attachY, alongDepth, 1, 3, minX, maxX, minZ, maxZ);
    }
}
