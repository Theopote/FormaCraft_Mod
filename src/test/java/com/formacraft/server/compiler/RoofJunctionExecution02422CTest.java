package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofCompositionPlanner;
import com.formacraft.common.generation.component.util.RoofCompositionTrim;
import com.formacraft.common.generation.component.util.RoofIntersectionCurves;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.2-C — RV01–RV22 ridge/valley voxel execution regressions.
 */
class RoofJunctionExecution02422CTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    // --- Evidence gate ---

    @Test
    void rv01_foldPlaceRemoveLastWriteWins() {
        List<BlockPatch> patches = List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.REMOVE, 1, 5, 1, "minecraft:air"),
                new BlockPatch(BlockPatch.PLACE, 1, 6, 1, "minecraft:oak_stairs"));
        Map<BlockPos, BlockPatch> folded = RoofSurfaceQuery.foldPatches(patches);
        assertFalse(folded.containsKey(new BlockPos(1, 5, 1)));
        assertTrue(folded.containsKey(new BlockPos(1, 6, 1)));
    }

    @Test
    void rv02_sparseOccupiedYsNotSolidThickness() {
        Component roof = roof("r", "m", "main", 0, 4, 0, 4, 4, Map.of("roof_type", "gable"));
        List<BlockPatch> patches = List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 4, 1, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 1, 7, 1, "minecraft:oak_planks")); // gap at 5,6
        Set<Long> core = rectPack(0, 0, 4, 4);
        var surface = RoofSurfaceQuery.fromEmittedPatches(roof, patches, core, Set.of(), 4);
        long xz = MassBooleanComposition.pack2(1, 1);
        Set<Integer> ys = surface.occupiedYsAt(xz);
        assertEquals(Set.of(4, 7), ys);
        assertFalse(ys.contains(5));
        assertFalse(ys.contains(6));
    }

    @Test
    void rv03_acceptedEaveExcludesTheoreticalOverhang() {
        Component roof = roof("r", "m", "main", 0, 4, 0, 4, 4,
                Map.of("roof_type", "gable", "eave_overhang", 3));
        List<BlockPatch> patches = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:oak_planks"));
        var surface = RoofSurfaceQuery.fromEmittedPatches(
                roof, patches, rectPack(0, 0, 4, 4), Set.of(), 4);
        assertEquals(2, surface.eaveFootprint().size(),
                "accepted eave must be occupied XZ only, not expandOverhang(3)");
        assertFalse(surface.eaveFootprint().contains(MassBooleanComposition.pack2(-3, -3)));
    }

    @Test
    void rv04_sameYSharedVoxelIsIntersect() {
        Set<Long> fp = rectPack(0, 0, 2, 2);
        Map<Long, Integer> h = new HashMap<>();
        Map<Long, Set<Integer>> occ = new LinkedHashMap<>();
        for (long k : fp) {
            h.put(k, 6);
            occ.put(k, Set.of(5, 6));
        }
        var a = surfaceSparse("a", fp, h, occ, 4);
        var b = surfaceSparse("b", fp, h, occ, 4);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        assertFalse(ev.discreteIntersectCells().isEmpty());
        assertEquals(RoofSurfaceIntersection.Kind.SURFACE_INTERSECTION, ev.kind());
    }

    @Test
    void rv05_noGlobalHMinHMaxIntersection() {
        // Separated domains with opposite-sign deltas overall but no adjacent sign change
        // inside a connected overlap — must NOT claim intersection from global hMin/hMax alone.
        Set<Long> left = Set.of(MassBooleanComposition.pack2(0, 0));
        Set<Long> right = Set.of(MassBooleanComposition.pack2(5, 0));
        Set<Long> both = new LinkedHashSet<>();
        both.addAll(left);
        both.addAll(right);
        Map<Long, Integer> ha = Map.of(
                MassBooleanComposition.pack2(0, 0), 10,
                MassBooleanComposition.pack2(5, 0), 2);
        Map<Long, Integer> hb = Map.of(
                MassBooleanComposition.pack2(0, 0), 2,
                MassBooleanComposition.pack2(5, 0), 10);
        var a = surface("a", both, ha, 0);
        var b = surface("b", both, hb, 0);
        var ev = RoofSurfaceIntersection.analyze(a, b, both);
        assertTrue(ev.crossingEdges().isEmpty(),
                "disconnected samples must not invent crossings via global sign span");
        assertNotEquals(RoofSurfaceIntersection.Kind.SURFACE_INTERSECTION, ev.kind());
    }

    @Test
    void rv06_slopeBasedValleyNotIntersectImpliesValley() {
        Set<Long> fp = rectPack(0, 0, 6, 6);
        Map<Long, Integer> ha = new LinkedHashMap<>();
        Map<Long, Integer> hb = new LinkedHashMap<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 4 + x);   // rises +X
                hb.put(k, 10 - x);  // falls +X → facing → valley
            }
        }
        var a = surface("a", fp, ha, 0);
        var b = surface("b", fp, hb, 0);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        assertEquals(RoofSurfaceIntersection.Kind.SURFACE_INTERSECTION, ev.kind());
        assertEquals(RoofSurfaceIntersection.JoinClass.VALLEY, ev.joinClass());
        assertTrue(!ev.crossingEdges().isEmpty() || !ev.segments().isEmpty()
                        || !ev.coplanarCells().isEmpty(),
                "valley join must leave curve/segment evidence");
    }

    @Test
    void rv07_evidenceSwappedNegatesDeltas() {
        Set<Long> fp = rectPack(0, 0, 3, 3);
        Map<Long, Integer> ha = new HashMap<>();
        Map<Long, Integer> hb = new HashMap<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 5 + x);
                hb.put(k, 7 - x);
            }
        }
        var a = surface("a", fp, ha, 0);
        var b = surface("b", fp, hb, 0);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        var sw = ev.swapped();
        assertEquals(-ev.heightDeltaMax(), sw.heightDeltaMin());
        assertEquals(-ev.heightDeltaMin(), sw.heightDeltaMax());
        if (!ev.crossingEdges().isEmpty()) {
            assertEquals(ev.crossingEdges().getFirst().cellA(), sw.crossingEdges().getFirst().cellB());
        }
    }

    @Test
    void rv08_missingHeightsRefuseComposition() {
        var candA = new RoofCompositionPlanner.DeferredCandidate(
                roof("a", "m", "main", 0, 4, 0, 6, 6, Map.of("roof_type", "gable")),
                List.of(), Set.of(), BlockPos.ORIGIN, Set.of(),
                RoofSurfaceQuery.empty("a", "m", "r"));
        var candB = new RoofCompositionPlanner.DeferredCandidate(
                roof("b", "m", "main", 4, 4, 0, 6, 6, Map.of(
                        "roof_type", "gable",
                        "roof_junction_intent", "valley_join",
                        "roof_junction_peer_id", "a")),
                List.of(), Set.of(), BlockPos.ORIGIN, Set.of(),
                RoofSurfaceQuery.empty("b", "m", "r"));
        var result = RoofCompositionPlanner.compose(List.of(candA, candB));
        assertFalse(result.success());
        assertTrue(result.gap().isPresent());
        assertEquals("E_ROOF_COMPOSITION_MISSING_HEIGHTS", result.gap().get().code());
    }

    // --- Planner / topology ---

    @Test
    void rv09_detectLGroupFromValleyIntent() {
        Component a = roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "mB", "main", 6, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA"));
        var groups = RoofCompositionPlanner.detectGroups(List.of(a, b));
        assertEquals(1, groups.size());
        assertTrue(groups.getFirst().executable());
        assertEquals(RoofCompositionTrim.Topology.L, groups.getFirst().topology());
    }

    @Test
    void rv10_detectTGroupThreeRoofs() {
        Component main = roof("mainR", "m0", "main", 0, 4, 0, 12, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_by_peer", Map.of("wingR", "valley_join", "wing2", "valley_join")));
        Component wing = roof("wingR", "m1", "main", 4, 4, 4, 4, 8, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "mainR"));
        Component wing2 = roof("wing2", "m2", "main", 4, 4, -6, 4, 8, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "mainR"));
        var groups = RoofCompositionPlanner.detectGroups(List.of(main, wing, wing2));
        assertFalse(groups.isEmpty());
        assertEquals(RoofCompositionTrim.Topology.T, groups.getFirst().topology());
    }

    @Test
    void rv11_detectCrossFromGeometryNotIntentAlone() {
        // True CROSS: central overlap with four arms (geometry), not CROSS_GABLE label alone.
        Component a = roof("rA", "mA", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "mB", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA"));
        var groups = RoofCompositionPlanner.detectGroups(List.of(a, b));
        assertEquals(RoofCompositionTrim.Topology.CROSS, groups.getFirst().topology());
        // Edge-touch T must NOT become CROSS just because intent says cross_gable.
        Component tA = roof("tA", "mA", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "tB"));
        Component tB = roof("tB", "mB", "main", 3, 4, -4, 6, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "tA"));
        assertNotEquals(RoofCompositionTrim.Topology.CROSS,
                RoofCompositionPlanner.classifyPairTopology(tA, tB));
    }

    @Test
    void rv12_crossSlotGroupNotExecutable() {
        Component a = roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "mB", "wing", 0, 4, 0, 6, 8, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA"));
        var groups = RoofCompositionPlanner.detectGroups(List.of(a, b));
        assertFalse(groups.isEmpty());
        assertFalse(groups.getFirst().executable());
    }

    // --- Curves / trim / voxels ---

    @Test
    void rv13_intersectionCurvesConnected() {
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
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        var curves = RoofIntersectionCurves.fromEvidence(a, b, ev);
        assertFalse(curves.isEmpty());
        assertFalse(curves.segments().isEmpty());
        assertTrue(curves.segments().stream().anyMatch(s -> !s.points().isEmpty()
                || !s.discreteCells().isEmpty()));
    }

    @Test
    void rv14_trimUpperEnvelopeOnOverlapBandOnly() {
        List<BlockPatch> a = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 4, 2, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 2, 5, 2, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 9, 4, 9, "minecraft:oak_planks")); // outside band
        List<BlockPatch> b = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 6, 2, "minecraft:spruce_planks"));
        Set<Long> band = Set.of(MassBooleanComposition.pack2(2, 2));
        var sa = surface("a", band, Map.of(MassBooleanComposition.pack2(2, 2), 5), 4);
        var sb = surface("b", band, Map.of(MassBooleanComposition.pack2(2, 2), 6), 4);
        var out = RoofCompositionTrim.trimPair(a, b, sa, sb, band,
                RoofCompositionTrim.Topology.L, true);
        Set<BlockPos> positions = new HashSet<>();
        for (BlockPatch p : out) positions.add(new BlockPos(p.dx(), p.dy(), p.dz()));
        assertTrue(positions.contains(new BlockPos(2, 6, 2)));
        assertFalse(positions.contains(new BlockPos(2, 4, 2)));
        assertTrue(positions.contains(new BlockPos(9, 4, 9)), "outside band must survive");
    }

    @Test
    void rv15_valleyVoxelizationPlacesSolidJoin() {
        Set<Long> fp = rectPack(0, 0, 4, 4);
        Map<Long, Integer> ha = new LinkedHashMap<>();
        Map<Long, Integer> hb = new LinkedHashMap<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 3 + x);
                hb.put(k, 6 - x);
            }
        }
        var a = surface("a", fp, ha, 0);
        var b = surface("b", fp, hb, 0);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        var curves = RoofIntersectionCurves.fromEvidence(a, b, ev);
        var voxels = com.formacraft.common.generation.component.util.RoofCompositionVoxels
                .voxelizeCurves(curves, a, b, "minecraft:oak_planks");
        assertFalse(voxels.isEmpty());
    }

    // --- Production L/T/CROSS compiles ---

    @Test
    void rv16_lJunctionProductionCompile() {
        List<BlockPatch> patches = compileL();
        assertFalse(patches.isEmpty());
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.L),
                () -> "expected COMPOSED L, got " + RoofCompositionAudit.lastRecords());
        // Registry must have captured both roofs during compile scope; pairs recorded.
        var pairs = RoofRelationAudit.lastPairs();
        assertFalse(pairs.isEmpty(), "expected relation pairs after L compile");
    }

    @Test
    void rv17_lJunctionNoHollowAtOverlapBand() {
        List<BlockPatch> patches = compileL();
        Map<Long, Integer> maxY = columnMaxY(patches);
        // Seam band around edge-touch x=8 should retain roof cells (overhang joins).
        int covered = 0;
        for (int x = 7; x <= 9; x++) {
            for (int z = 0; z <= 5; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                if (maxY.containsKey(k)) covered++;
            }
        }
        assertTrue(covered >= 6, "L seam band should retain roof cells, covered=" + covered);
    }

    @Test
    void rv18_tJunctionProductionCompile() {
        List<BlockPatch> patches = compileT();
        assertFalse(patches.isEmpty());
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.T),
                () -> "expected COMPOSED T, got " + RoofCompositionAudit.lastRecords());
    }

    @Test
    void rv19_crossJunctionProductionCompile() {
        List<BlockPatch> patches = compileCross();
        assertFalse(patches.isEmpty());
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertTrue(RoofCompositionAudit.anyComposed(),
                () -> "expected COMPOSED, got " + RoofCompositionAudit.lastRecords());
        Component a = roof("rA", "m0", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "m0", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA"));
        assertEquals(RoofCompositionTrim.Topology.CROSS,
                RoofCompositionPlanner.classifyPairTopology(a, b));
    }

    @Test
    void rv20_crossOrderIndependence() {
        List<BlockPatch> ab = compileCross();
        Component mass = mass("m0", "main", 0, -2, 12, 12, 5);
        Component roofB = roof("rB", "m0", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        Component roofA = roof("rA", "m0", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        List<BlockPatch> ba = compile(plan(
                List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                mass, roofB, roofA));
        assertEquals(columnMaxY(ab).size(), columnMaxY(ba).size(), 4,
                "CROSS composition should be order-independent within small tolerance");
    }

    @Test
    void rv21_atomicCommitNoHalfTrimOnMissingPeer() {
        // Single roof with peer intent but no peer present — should not gap; emit alone.
        Component massA = mass("mA", "main", 0, 0, 8, 8, 5);
        Component roofA = roof("rA", "mA", "main", 0, 4, 0, 8, 8, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "missing"));
        List<BlockPatch> patches = compile(plan(
                List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                massA, roofA));
        assertFalse(patches.isEmpty());
        assertFalse(AssemblyCompileDiagnostics.hasGap());
    }

    @Test
    void rv22_pairFactsScopedWithRegistry() {
        RoofSurfaceRegistry.clearPairFacts();
        try (var scope = RoofSurfaceRegistry.open()) {
            RoofSurfaceRegistry.setPairFacts(List.of("probe"));
            assertEquals(1, RoofSurfaceRegistry.pairFacts().size());
        }
        // Published snapshot survives scope close for post-compile audit; clear removes it.
        assertEquals(List.of("probe"), RoofSurfaceRegistry.pairFacts());
        RoofSurfaceRegistry.clearPairFacts();
        assertTrue(RoofSurfaceRegistry.pairFacts().isEmpty());
    }

    // --- helpers ---

    private static List<BlockPatch> compileL() {
        // Edge-touching masses (no footprint overlap) — roofs meet at the L corner.
        Component massA = mass("mA", "main", 0, 0, 8, 6, 5);
        Component massB = mass("mB", "main", 8, 0, 6, 8, 5);
        Component roofA = roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        Component roofB = roof("rB", "mB", "main", 8, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        return compile(plan(
                List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                massA, massB, roofA, roofB));
    }

    private static List<BlockPatch> compileT() {
        Component massMain = mass("m0", "main", 0, 0, 12, 6, 5);
        Component massWing = mass("m1", "main", 4, 6, 4, 8, 5);
        Component roofMain = roof("mainR", "m0", "main", 0, 4, 0, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "wingR",
                "eave_overhang", 1));
        Component roofWing = roof("wingR", "m1", "main", 4, 4, 6, 4, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "mainR",
                "eave_overhang", 1));
        return compile(plan(
                List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                massMain, massWing, roofMain, roofWing));
    }

    private static List<BlockPatch> compileCross() {
        // Shared host AABB so host-bind does not clip four-arm CROSS roofs into a T.
        Component mass = mass("m0", "main", 0, -2, 12, 12, 5);
        Component roofA = roof("rA", "m0", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        Component roofB = roof("rB", "m0", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        return compile(plan(
                List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null)),
                mass, roofA, roofB));
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        RoofRelationAudit.clearLastPairs();
        RoofCompositionAudit.clear();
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

    private static RoofSurfaceQuery.Surface surfaceSparse(
            String id, Set<Long> fp, Map<Long, Integer> heights,
            Map<Long, Set<Integer>> occupied, int attachY
    ) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        Map<Long, Integer> minY = new HashMap<>();
        for (var e : occupied.entrySet()) {
            minY.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).min().orElse(0));
        }
        return new RoofSurfaceQuery.Surface(
                id, "h", "r", fp, fp, fp, Set.of(), heights, minY, occupied,
                attachY, false, 2, 3, minX, maxX, minZ, maxZ, true);
    }

    private static Map<Long, Integer> columnMaxY(List<BlockPatch> patches) {
        Map<Long, Integer> maxY = new HashMap<>();
        for (BlockPatch p : patches) {
            if (!com.formacraft.common.generation.component.util.GeneratedSurfaceCapture.occupied(p)) {
                continue;
            }
            if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) continue;
            long k = MassBooleanComposition.pack2(p.dx(), p.dz());
            maxY.merge(k, p.dy(), Math::max);
        }
        return maxY;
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
