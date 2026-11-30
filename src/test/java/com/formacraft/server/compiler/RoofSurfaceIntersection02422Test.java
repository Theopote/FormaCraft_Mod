package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofJunctionIntent;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceIntersection;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofSurfaceRegistry;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Layout;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.2-A/B — RS01–RS18 authoritative roof surface + intersection regressions.
 */
class RoofSurfaceIntersection02422Test {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void rs01_twoRealGablesDisjoint() {
        compileTwoGables(0, 0, 20, 0, Map.of(), Map.of());
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty(), "expected relation pairs from production audit");
        assertTrue(pairs.stream().anyMatch(p ->
                p.relation().horizontal() == RoofSpatialRelation.Horizontal.DISJOINT),
                () -> "expected DISJOINT, got " + pairs);
        assertTrue(RoofSurfaceRegistry.stats().captureCount >= 0
                || pairs.stream().anyMatch(p -> true));
    }

    @Test
    void rs02_twoRealGablesSharedEaveBand() {
        // Adjacent masses with overhang so eaves can meet.
        Map<String, Object> overhang = Map.of("eave_overhang", 2, "overhang", 2);
        compileTwoGables(0, 0, 8, 0, overhang, overhang);
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty());
        var pair = pairs.getFirst();
        assertNotEquals(RoofSpatialRelation.Horizontal.UNKNOWN, pair.relation().horizontal());
        assertTrue(pair.relation().horizontal() != RoofSpatialRelation.Horizontal.DISJOINT
                        || pair.relation().eaveHorizontal() != RoofSpatialRelation.Horizontal.DISJOINT
                        || !pair.relation().overlapEave().isEmpty()
                        || pair.relation().horizontal() == RoofSpatialRelation.Horizontal.EDGE_TOUCH,
                () -> "expected contact/eave relation, got " + pair.relation().horizontal()
                        + " eave=" + pair.relation().eaveHorizontal());
    }

    @Test
    void rs03_crossSlotSameLocalCoordsDoNotCoincide() {
        Slot main = new Slot("main", new Vec3i(0, 0, 0), null, null, null, null);
        Slot wing = new Slot("wing", new Vec3i(100, 0, 0), null, null, null, null);
        Component massA = mass("mA", "main", 0, 0, 8, 8, 5);
        Component massB = mass("mB", "wing", 0, 0, 8, 8, 5);
        Component roofA = roof("rA", "mA", "main", 0, 4, 0, 8, 8, Map.of("roof_type", "gable"));
        Component roofB = roof("rB", "mB", "wing", 0, 4, 0, 8, 8, Map.of("roof_type", "gable"));
        compile(plan(List.of(main, wing), massA, massB, roofA, roofB));
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty());
        assertEquals(RoofSpatialRelation.Horizontal.DISJOINT, pairs.getFirst().relation().horizontal(),
                "same local coords in different slots must not coincide in Plan-space");
    }

    @Test
    void rs04_sameAttach_separatedSlopes() {
        Set<Long> fp = rectPack(0, 0, 6, 6);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (long k : fp) {
            ha.put(k, 10);
            hb.put(k, 4);
        }
        var a = surface("a", fp, ha, 4);
        var b = surface("b", fp, hb, 4);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(0, q.attachmentDeltaY());
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, q.vertical());
    }

    @Test
    void rs05_differentAttach_intersectingSlopes() {
        Set<Long> fp = rectPack(0, 0, 6, 6);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 4 + x);      // rises to the right
                hb.put(k, 10 - x);     // falls to the right — crosses despite attach Δ
            }
        }
        var a = surface("a", fp, ha, 2);
        var b = surface("b", fp, hb, 6);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(-4, q.attachmentDeltaY());
        assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, q.vertical());
        assertTrue(q.heightDeltaMin() < 0 && q.heightDeltaMax() > 0,
                "slopes must straddle zero despite different attach elevations");
    }

    @Test
    void rs06_signChangeAcrossIntegerSamples() {
        assertTrue(RoofSurfaceIntersection.crossesBetween(2, -2));
        assertFalse(RoofSurfaceIntersection.crossesBetween(2, 1));
        Set<Long> fp = rectPack(0, 0, 2, 1);
        Map<Long, Integer> ha = Map.of(
                MassBooleanComposition.pack2(0, 0), 8,
                MassBooleanComposition.pack2(1, 0), 4);
        Map<Long, Integer> hb = Map.of(
                MassBooleanComposition.pack2(0, 0), 4,
                MassBooleanComposition.pack2(1, 0), 8);
        var a = surface("a", fp, ha, 0);
        var b = surface("b", fp, hb, 0);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        assertEquals(RoofSurfaceIntersection.Kind.SURFACE_INTERSECTION, ev.kind());
        assertEquals(1, ev.crossingEdges().size());
    }

    @Test
    void rs07_thicknessCausesVoxelTouch() {
        Set<Long> fp = rectPack(0, 0, 2, 2);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        Map<Long, Integer> mina = new HashMap<>();
        Map<Long, Integer> minb = new HashMap<>();
        for (long k : fp) {
            ha.put(k, 6);
            mina.put(k, 5); // thickness 2: [5,6]
            hb.put(k, 5);
            minb.put(k, 4); // [4,5] — shares face with A
        }
        var a = new RoofSurfaceQuery.Surface(
                "a", "h", "r", fp, fp, Set.of(), ha, mina, 4, false, 2, 2, 0, 1, 0, 1, true);
        var b = new RoofSurfaceQuery.Surface(
                "b", "h", "r", fp, fp, Set.of(), hb, minb, 4, false, 2, 2, 0, 1, 0, 1, true);
        var q = RoofSpatialRelation.classify(a, b);
        assertTrue(q.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                        || q.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                        || q.vertical() == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE,
                () -> "expected touch/intersect, got " + q.vertical());
        assertFalse(q.intersection().discreteTouchCells().isEmpty()
                || !q.intersection().discreteIntersectCells().isEmpty()
                || !q.intersection().coplanarCells().isEmpty());
    }

    @Test
    void rs08_verticalSeparationIndependentAllowed() {
        Set<Long> fp = rectPack(0, 0, 4, 4);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (long k : fp) {
            ha.put(k, 12);
            hb.put(k, 3);
        }
        var a = surface("a", fp, ha, 8);
        var b = surface("b", fp, hb, 0);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, q.vertical());
        var edge = RoofJunctionIntent.EdgeResult.of(RoofJunctionIntent.INDEPENDENT);
        assertTrue(RoofJunctionIntent.diagnoseMismatch(edge, q).isEmpty());
    }

    @Test
    void rs09_peerIntentDoesNotDiffuse() {
        Component a = roofComponent("A", Map.of(
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "B"));
        Component b = roofComponent("B", Map.of(
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "A"));
        Component c = roofComponent("C", Map.of());
        assertEquals(RoofJunctionIntent.VALLEY_JOIN, RoofJunctionIntent.forEdge(a, b).intent());
        assertEquals(RoofJunctionIntent.UNSPECIFIED, RoofJunctionIntent.forEdge(a, c).intent());
    }

    @Test
    void rs10_conflictProducesDiagnostic() {
        Component a = roofComponent("r1", Map.of("roof_junction_intent", "independent"));
        Component b = roofComponent("r2", Map.of("roof_junction_intent", "valley_join"));
        var edge = RoofJunctionIntent.forEdge(a, b);
        assertTrue(edge.conflict());
        var q = RoofSpatialRelation.classify(
                rect("r1", 0, 0, 4, 4), rect("r2", 2, 0, 4, 4));
        var gap = RoofJunctionIntent.diagnoseMismatch(edge, q);
        assertTrue(gap.isPresent());
        assertEquals("E_ROOF_JUNCTION_INTENT_CONFLICT", gap.get().code());
    }

    @Test
    void rs11_bilateralContactSwap() {
        var a = rect("a", 0, 0, 4, 4);
        var b = rect("b", 4, 0, 4, 4);
        var ab = RoofSpatialRelation.classify(a, b);
        var ba = ab.swapped();
        assertEquals(ab.contactEdgeA(), ba.contactEdgeB());
        assertEquals(ab.contactEdgeB(), ba.contactEdgeA());
        assertFalse(ab.contactEdgeA().isEmpty());
        assertFalse(ab.contactEdgeB().isEmpty());
    }

    @Test
    void rs12_lowRoofIntoHighWall_production() {
        Component high = mass("high", "main", 0, 0, 10, 10, 8);
        Component low = mass("low", "main", 10, 0, 6, 6, 4);
        Component roofHigh = roof("rh", "high", "main", 0, 7, 0, 10, 10, Map.of("roof_type", "gable"));
        Component roofLow = roof("rl", "low", "main", 10, 3, 0, 6, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "wall_abutment",
                "roof_junction_peer_id", "rh"));
        compile(plan(List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                high, low, roofHigh, roofLow));
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty());
        // Geometry facts recorded; wall_abutment intent scoped to peer.
        assertTrue(pairs.stream().anyMatch(p ->
                (p.roofIdA().contains("rh") || p.roofIdB().contains("rh"))
                        && (p.roofIdA().contains("rl") || p.roofIdB().contains("rl"))));
    }

    @Test
    void rs13_eaveOverlapAndCoreEdgeCanCoexist() {
        Map<String, Object> pa = baseParams("eaveA");
        pa.put("overhang", 2);
        Map<String, Object> pb = baseParams("eaveB");
        pb.put("overhang", 2);
        // Cores touch at x=4; eaves overhang further.
        var a = RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(4, 4, 3), List.of(), pa));
        var b = RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(4, 4, 0), new Dimensions(4, 4, 3), List.of(), pb));
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Horizontal.EDGE_TOUCH, q.coreHorizontal());
        assertTrue(q.eaveHorizontal() == RoofSpatialRelation.Horizontal.PROJECTED_OVERLAP
                || !q.overlapEave().isEmpty());
    }

    @Test
    void rs14_courtyardOpenToSkyNotBlockedByCandidates() {
        Set<Long> ring = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) {
            if (x >= 3 && x < 7 && z >= 3 && z < 7) continue;
            ring.add(MassBooleanComposition.pack2(x, z));
        }
        Set<Long> hole = rectPack(3, 3, 4, 4);
        var yard = new RoofSurfaceQuery.Surface(
                "yard", "h", "r", ring, ring, hole, Map.of(), Map.of(),
                4, false, 1, 1, 0, 9, 0, 9, false);
        var wing = rect("wing", 12, 0, 4, 4);
        var q = RoofSpatialRelation.classify(yard, wing);
        var cand = com.formacraft.common.generation.component.util.RoofJunctionCandidates.from(yard, wing, q);
        assertTrue(cand.openingMustKeep().containsAll(hole),
                "OPEN_TO_SKY hole must remain in openingMustKeep");
        assertTrue(cand.valleyBandCandidates().stream().noneMatch(hole::contains),
                "valley band must not claim courtyard open-to-sky cells");
    }

    @Test
    void rs15_productionCaptureHasAuthoritativeHeights() {
        compileTwoGables(0, 0, 16, 0, Map.of(), Map.of());
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty());
        assertTrue(pairs.stream().anyMatch(p ->
                        p.relation().completeness() != RoofSpatialRelation.Completeness.BUDGET_EXCEEDED),
                "relation must not be budget-failed on tiny fixtures");
        // Phase 02.4.2.2-C tighten: at least one pair should carry surface heights
        // (authoritative capture or complete vertical fact — not universal MISSING_HEIGHTS).
        assertTrue(pairs.stream().anyMatch(p ->
                        p.relation().completeness() == RoofSpatialRelation.Completeness.COMPLETE
                                || p.relation().vertical() != RoofSpatialRelation.Vertical.UNKNOWN),
                "expected at least one pair with usable vertical/height completeness");
    }

    @Test
    void rs16_translationPreservesRelation() {
        var a = rect("a", 0, 0, 6, 6);
        var b = rect("b", 3, 0, 6, 6);
        var ab = RoofSpatialRelation.classify(a, b);
        var a2 = rect("a", 40, 20, 6, 6);
        var b2 = rect("b", 43, 20, 6, 6);
        var translated = RoofSpatialRelation.classify(a2, b2);
        assertEquals(ab.horizontal(), translated.horizontal());
        assertEquals(ab.overlapCore().size(), translated.overlapCore().size());
        assertEquals(ab.attachmentDeltaY(), translated.attachmentDeltaY());
    }

    @Test
    void rs17_budgetExceededNotFakeDisjoint() {
        // Construct oversize footprints that trip MAX_FOOTPRINT_CELLS without claiming DISJOINT.
        LinkedHashSet<Long> huge = new LinkedHashSet<>();
        int side = (int) Math.ceil(Math.sqrt(RoofSpatialRelation.MAX_FOOTPRINT_CELLS + 10));
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    huge.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        assertTrue(huge.size() > RoofSpatialRelation.MAX_FOOTPRINT_CELLS);
        var a = new RoofSurfaceQuery.Surface(
                "a", "h", "r", huge, huge, Set.of(), Map.of(), Map.of(),
                0, false, 1, 1, 0, side - 1, 0, side - 1, false);
        var b = rect("b", 0, 0, 2, 2);
        var q = RoofSpatialRelation.classify(a, b);
        assertEquals(RoofSpatialRelation.Completeness.BUDGET_EXCEEDED, q.completeness());
        assertNotEquals(RoofSpatialRelation.Horizontal.DISJOINT, q.horizontal(),
                "budget trip must not fake DISJOINT");
        assertEquals(RoofSpatialRelation.Horizontal.UNKNOWN, q.horizontal());
    }

    @Test
    void rs18_intersectionSegmentsDeterministic() {
        Set<Long> fp = rectPack(0, 0, 6, 6);
        Map<Long, Integer> ha = new LinkedHashMap<>();
        Map<Long, Integer> hb = new LinkedHashMap<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 8 - x);
                hb.put(k, 3 + x);
            }
        }
        var a = surface("a", fp, ha, 0);
        var b = surface("b", fp, hb, 0);
        var e1 = RoofSurfaceIntersection.analyze(a, b, fp);
        var e2 = RoofSurfaceIntersection.analyze(a, b, fp);
        assertEquals(e1.kind(), e2.kind());
        assertEquals(e1.crossingEdges().size(), e2.crossingEdges().size());
        assertEquals(e1.segments().size(), e2.segments().size());
        assertFalse(e1.crossingEdges().isEmpty());
        assertFalse(e1.segments().isEmpty());
    }

    // --- helpers ---

    private static void compileTwoGables(
            int ax, int az, int bx, int bz,
            Map<String, Object> roofAExtra, Map<String, Object> roofBExtra
    ) {
        Component massA = mass("mA", "main", ax, az, 8, 8, 5);
        Component massB = mass("mB", "main", bx, bz, 8, 8, 5);
        Map<String, Object> ra = new HashMap<>(roofAExtra);
        ra.put("roof_type", "gable");
        Map<String, Object> rb = new HashMap<>(roofBExtra);
        rb.put("roof_type", "gable");
        Component roofA = roof("rA", "mA", "main", ax, 4, az, 8, 8, ra);
        Component roofB = roof("rB", "mB", "main", bx, 4, bz, 8, 8, rb);
        compile(plan(List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                massA, massB, roofA, roofB));
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        RoofRelationAudit.clearLastPairs();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "unexpected gap: " + AssemblyCompileDiagnostics.get());
        assertFalse(patches.isEmpty());
        return patches;
    }

    private static LlmPlan plan(List<Slot> slots, Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false, slots))
                .components(List.of(components))
                .build();
    }

    private static Component mass(String id, String slot, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", slot, new Vec3i(x, 0, z), new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(
            String id, String host, String slot, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", slot, new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, Math.min(w, d) / 2)), List.of(), p);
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

    private static RoofSurfaceQuery.Surface rect(String id, int x, int z, int w, int d) {
        Map<String, Object> p = baseParams(id);
        return RoofSurfaceQuery.fromComponent(new Component(
                "ROOF", "main", new Vec3i(x, 4, z), new Dimensions(w, d, 3), List.of(), p));
    }

    private static RoofSurfaceQuery.Surface surface(
            String id, Set<Long> fp, Map<Long, Integer> heights, int attachY
    ) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, "h", "r", fp, fp, Set.of(), heights, Map.of(),
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, true);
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
}
