package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.JunctionGrantIndex;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofCompositionPlanner;
import com.formacraft.common.generation.component.util.RoofCompositionTrim;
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
 * Phase 02.4.2.2 Final Execution Gate — FG01–FG12.
 */
class RoofCompositionFinalGate02422Test {

    @org.junit.jupiter.api.AfterAll static void releaseEvidence() {
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(false);
    }

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(true);
    }

    @Test
    void fg01_edgeGrantBoundsDoNotCoverForeignWall() {
        try (var scope = JunctionGrantIndex.open()) {
            long seam = MassBooleanComposition.pack3(5, 5, 5);
            long wall = MassBooleanComposition.pack3(0, 1, 0);
            var edge = new RoofCompositionPlanner.VerifiedEdge(
                    "rA", "rB",
                    com.formacraft.common.generation.component.util.RoofJunctionIntent.VALLEY_JOIN);
            // Production registrar — seam-only cells, never whole-roof union.
            ComponentEmitPass.registerRoofCompositionGrants(List.of(
                    new RoofCompositionPlanner.EdgeGrantCells(edge, Set.of(seam),
                            Set.of(MassBooleanComposition.pack2(5, 5)))));
            assertTrue(JunctionGrantIndex.allowsCell("rA", "rB", seam, JunctionGrantIndex.Op.OVERWRITE));
            assertFalse(JunctionGrantIndex.allowsCell("rA", "rB", wall, JunctionGrantIndex.Op.OVERWRITE),
                    "peer cell outside seam grant cannot overwrite");
            assertFalse(JunctionGrantIndex.allowsCell("rA", "rC", seam, JunctionGrantIndex.Op.OVERWRITE),
                    "A–B grant must not authorize A–C");
        }
    }

    @Test
    void fg02_grantTxnRestoreOnAbandon() {
        try (var scope = JunctionGrantIndex.open()) {
            long pre = MassBooleanComposition.pack3(1, 1, 1);
            JunctionGrantIndex.putOp("x", "y", JunctionGrantIndex.Op.PLACE, Set.of(pre), "pre");
            var snap = JunctionGrantIndex.snapshot();
            long tmp = MassBooleanComposition.pack3(9, 9, 9);
            JunctionGrantIndex.putOp("rA", "rB", JunctionGrantIndex.Op.OVERWRITE, Set.of(tmp), "compose");
            assertTrue(JunctionGrantIndex.allowsCell("rA", "rB", tmp, JunctionGrantIndex.Op.OVERWRITE));
            JunctionGrantIndex.restore(snap);
            assertFalse(JunctionGrantIndex.allowsCell("rA", "rB", tmp, JunctionGrantIndex.Op.OVERWRITE),
                    "failed composition grants must be revoked");
            assertTrue(JunctionGrantIndex.allowsCell("x", "y", pre, JunctionGrantIndex.Op.PLACE),
                    "pre-existing grants must survive restore");
        }
    }

    @Test
    void fg03_peerCannotBypassAllowsCell() {
        PatchOccupancyIndex idx = new PatchOccupancyIndex();
        Component mass = mass("m", "main", 0, 0, 6, 6, 4);
        idx.commit(mass, List.of(new BlockPatch(BlockPatch.PLACE, 2, 2, 2, "minecraft:stone_bricks")));
        Component r1 = roof("r1", "m", "main", 0, 3, 0, 6, 6, Map.of(
                "roof_type", "gable", "roof_junction_peer_id", "r2"));
        Component r2 = roof("r2", "m", "main", 0, 3, 0, 6, 6, Map.of(
                "roof_type", "gable", "roof_junction_peer_id", "r1"));
        idx.commit(r1, List.of(new BlockPatch(BlockPatch.PLACE, 2, 3, 2, "minecraft:oak_planks")));
        try (var grants = JunctionGrantIndex.open()) {
            // Peers alone — no cell grant — must not overwrite.
            var conflict = idx.validate(r2, List.of(
                    new BlockPatch(BlockPatch.PLACE, 2, 3, 2, "minecraft:spruce_planks")));
            assertTrue(conflict.isPresent(), "peer roof must not bypass JunctionGrantIndex");
        }
    }

    @Test
    void fg04_abBcDoesNotCullUnauthorizedAc() {
        // Shared-projection defense: C occupies the A–B band XZ but is not an A–B edge member.
        List<BlockPatch> a = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 4, 5, 0, "minecraft:oak_planks"));
        List<BlockPatch> b = List.of(
                new BlockPatch(BlockPatch.PLACE, 4, 6, 0, "minecraft:spruce_planks"),
                new BlockPatch(BlockPatch.PLACE, 8, 6, 0, "minecraft:spruce_planks"));
        List<BlockPatch> c = List.of(
                new BlockPatch(BlockPatch.PLACE, 8, 4, 0, "minecraft:birch_planks"),
                // Same XZ as A–B band — must NOT be culled by A–B winner B.
                new BlockPatch(BlockPatch.PLACE, 4, 4, 0, "minecraft:birch_planks"));
        Set<Long> bandAb = Set.of(MassBooleanComposition.pack2(4, 0));
        Set<Long> bandBc = Set.of(MassBooleanComposition.pack2(8, 0));
        var sa = surface("a", Set.of(MassBooleanComposition.pack2(0, 0), MassBooleanComposition.pack2(4, 0)),
                Map.of(MassBooleanComposition.pack2(0, 0), 5, MassBooleanComposition.pack2(4, 0), 5), 4);
        var sb = surface("b", Set.of(MassBooleanComposition.pack2(4, 0), MassBooleanComposition.pack2(8, 0)),
                Map.of(MassBooleanComposition.pack2(4, 0), 6, MassBooleanComposition.pack2(8, 0), 6), 4);
        var sc = surface("c", Set.of(MassBooleanComposition.pack2(8, 0), MassBooleanComposition.pack2(4, 0)),
                Map.of(MassBooleanComposition.pack2(8, 0), 4, MassBooleanComposition.pack2(4, 0), 4), 4);
        var out = RoofCompositionTrim.trimGroupRoleAware(
                List.of(a, b, c),
                List.of("a", "b", "c"),
                Map.of(),
                List.of(sa, sb, sc),
                List.of(
                        new RoofCompositionTrim.EdgeBand("a", "b", bandAb),
                        new RoofCompositionTrim.EdgeBand("b", "c", bandBc)),
                RoofCompositionTrim.Topology.T,
                true);
        assertTrue(out.patches().stream().anyMatch(p -> p.dx() == 4 && p.dy() == 4 && p.dz() == 0),
                "shared-projection A–C cell must survive A–B edge-bound cull");
    }

    @Test
    void fg05_winnerDuplicateCoordsSurviveTrim() {
        List<BlockPatch> winner = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 5, 2, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 2, 6, 2, "minecraft:oak_planks"));
        List<BlockPatch> loser = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 5, 2, "minecraft:spruce_planks"));
        Set<Long> band = Set.of(MassBooleanComposition.pack2(2, 2));
        var sw = surface("w", band, Map.of(MassBooleanComposition.pack2(2, 2), 6), 4);
        var sl = surface("l", band, Map.of(MassBooleanComposition.pack2(2, 2), 5), 4);
        var out = RoofCompositionTrim.trimPair(winner, loser, sw, sl, band,
                RoofCompositionTrim.Topology.L, true);
        Set<Integer> ys = new HashSet<>();
        for (BlockPatch p : out) {
            if (p.dx() == 2 && p.dz() == 2) ys.add(p.dy());
        }
        assertTrue(ys.contains(5) && ys.contains(6), "winner duplicate Y band must survive");
    }

    @Test
    void fg06_thicknessTwoAndThreePreserved() {
        for (int thick : List.of(2, 3)) {
            List<BlockPatch> winner = new ArrayList<>();
            for (int y = 0; y < thick; y++) {
                winner.add(new BlockPatch(BlockPatch.PLACE, 1, 4 + y, 1, "minecraft:oak_planks"));
            }
            List<BlockPatch> loser = List.of(
                    new BlockPatch(BlockPatch.PLACE, 1, 3, 1, "minecraft:spruce_planks"));
            Set<Long> band = Set.of(MassBooleanComposition.pack2(1, 1));
            int maxY = 3 + thick;
            var sw = surfaceThick("w", band, Map.of(MassBooleanComposition.pack2(1, 1), maxY), 3, thick);
            var sl = surface("l", band, Map.of(MassBooleanComposition.pack2(1, 1), 3), 3);
            var out = RoofCompositionTrim.trimPair(winner, loser, sw, sl, band,
                    RoofCompositionTrim.Topology.L, true);
            for (int y = 0; y < thick; y++) {
                int yy = 4 + y;
                assertTrue(out.stream().anyMatch(p -> p.dx() == 1 && p.dy() == yy && p.dz() == 1),
                        "thickness=" + thick + " missing y=" + yy);
            }
        }
    }

    @Test
    void fg07_valleyNotClassifiedAsRidge() {
        Set<Long> fp = rectPack(0, 0, 6, 3);
        Map<Long, Integer> rising = new LinkedHashMap<>();
        Map<Long, Integer> falling = new LinkedHashMap<>();
        Map<Long, Integer> peakL = new LinkedHashMap<>();
        Map<Long, Integer> peakR = new LinkedHashMap<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 3; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                rising.put(k, 3 + x);
                falling.put(k, 8 - x);
                peakL.put(k, 8 - Math.abs(x - 2));
                peakR.put(k, 8 - Math.abs(x - 3));
            }
        }
        long probe = MassBooleanComposition.pack2(2, 1);
        long probeB = MassBooleanComposition.pack2(3, 1);
        assertEquals(RoofSurfaceIntersection.JoinClass.VALLEY,
                RoofSurfaceIntersection.classifyAtProbe(
                        surface("a", fp, rising, 3), surface("b", fp, falling, 3), probe, probeB));
        var ridge = RoofSurfaceIntersection.classifyAtProbe(
                surface("ra", fp, peakL, 3), surface("rb", fp, peakR, 3), probe, probeB);
        assertNotEquals(RoofSurfaceIntersection.JoinClass.VALLEY, ridge);
        assertTrue(ridge == RoofSurfaceIntersection.JoinClass.RIDGE
                        || ridge == RoofSurfaceIntersection.JoinClass.HIP,
                "peak-away must not be VALLEY, got " + ridge);
    }

    @Test
    void fg08_openToSkySurvivesSeamPath() {
        try (var voids = ProtectedVoidIndex.open()) {
            long sky = MassBooleanComposition.pack3(3, 6, 3);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "sky", "m", ProtectedVoidIndex.Kind.ATRIUM, ProtectedVoidIndex.Policy.PROTECT,
                    Set.of(sky), Set.of(), Set.of(), "test", "OPEN_TO_SKY"));
            assertTrue(ProtectedVoidIndex.deniesWriter(
                    sky, "rA", "m", ProtectedVoidIndex.SemanticRole.GENERIC,
                    ProtectedVoidIndex.WriteOp.PLACE));
            // Seam/composition PLACE path must soft-omit OPEN_TO_SKY (never fill).
            PatchOccupancyIndex idx = new PatchOccupancyIndex();
            Component roof = roof("rA", "m", "main", 0, 4, 0, 6, 6, Map.of("roof_type", "gable"));
            idx.beginBatch();
            assertTrue(idx.validateInBatch(roof, List.of(
                    new BlockPatch(BlockPatch.PLACE, 3, 6, 3, "minecraft:oak_planks")),
                    Set.of(), BlockPos.ORIGIN).isEmpty());
            idx.commitBatch();
            assertNull(idx.placeAt(new BlockPos(3, 6, 3)),
                    "OPEN_TO_SKY cell must remain empty after soft-omit");
        }
    }

    @Test
    void fg09_occupancyResultRegistryWriterConsistent() {
        List<BlockPatch> patches = compileL();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.L)
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        var composed = RoofCompositionAudit.lastRecords().stream()
                .filter(r -> r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED)
                .findFirst();
        assertTrue(composed.isPresent(), () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        assertTrue(composed.get().patchCount() > 0,
                "COMPOSED flush must report accepted occupancy writers");
        assertEquals(2, composed.get().roofIds().size(),
                "Level-2 L pair must record exactly two writers");
        // A6: exact ownership — accepted writer cells must appear in result with same BlockState.
        Map<String, Map<Long, String>> accepted = RoofCompositionAudit.lastAcceptedByWriter();
        assertFalse(accepted.isEmpty(), "accepted writer ownership must be recorded");
        Map<Long, String> resultPlace = new HashMap<>();
        for (BlockPatch p : patches) {
            if (p == null || p.action() != BlockPatch.PLACE) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            resultPlace.put(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()),
                    p.targetBlock() == null ? "" : p.targetBlock());
        }
        int matched = 0;
        int expected = 0;
        for (String writerId : composed.get().roofIds()) {
            Map<Long, String> cells = accepted.get(writerId);
            if (cells == null) {
                // case-insensitive writer lookup
                for (var e : accepted.entrySet()) {
                    if (e.getKey() != null && e.getKey().equalsIgnoreCase(writerId)) {
                        cells = e.getValue();
                        break;
                    }
                }
            }
            assertNotNull(cells, "missing accepted ownership for writer " + writerId);
            for (var e : cells.entrySet()) {
                expected++;
                String got = resultPlace.get(e.getKey());
                assertNotNull(got, "accepted cell missing from result: " + e.getKey()
                        + " writer=" + writerId);
                assertEquals(e.getValue(), got,
                        "BlockState mismatch at accepted ownership cell writer=" + writerId);
                matched++;
            }
        }
        assertEquals(expected, matched, "every accepted ownership cell must match result exactly");
        assertTrue(expected > 0, "accepted PLACE ownership must be non-empty");
        assertTrue(expected <= composed.get().patchCount(),
                "PLACE ownership=" + expected + " exceeds composed patchCount="
                        + composed.get().patchCount());
        assertEquals(composed.get().executedTopology(), RoofCompositionTrim.Topology.L,
                "FG09 executed topology must stay L");
    }

    @Test
    void fg10_auditIsolationAcrossCompiles() {
        compileL();
        assertTrue(RoofCompositionAudit.anyComposed());
        // No manual clear — compile entry must isolate (FG10 must not mask via clear).
        Component soloMass = mass("m", "main", 0, 0, 8, 8, 5);
        Component solo = roof("solo", "m", "main", 0, 4, 0, 8, 8, Map.of(
                "roof_type", "gable", "roof_junction_intent", "independent"));
        compile(plan(soloMass, solo));
        assertFalse(RoofCompositionAudit.anyComposed(),
                "independent roof compile must not inherit prior COMPOSED audit");
    }

    @Test
    void fg11_budgetExceedNotComposed() {
        int side = (int) Math.ceil(Math.sqrt(RoofSurfaceIntersection.MAX_OVERLAP_CELLS + 50.0)) + 2;
        Set<Long> huge = rectPack(0, 0, side, side);
        Set<Long> hugeB = rectPack(1, 1, side, side);
        Map<Long, Integer> h = new HashMap<>();
        for (long k : huge) h.put(k, 5);
        Map<Long, Integer> hB = new HashMap<>();
        for (long k : hugeB) hB.put(k, 5);
        Component ca = roof("a", "m", "main", 0, 4, 0, side, side, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "b"));
        Component cb = roof("b", "m", "main", 1, 4, 1, side, side, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "a"));
        var sa = surfaceRidge("a", huge, h, 4, false);
        var sb = surfaceRidge("b", hugeB, hB, 4, true);
        var result = RoofCompositionPlanner.compose(List.of(
                new RoofCompositionPlanner.DeferredCandidate(
                        ca, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sa),
                new RoofCompositionPlanner.DeferredCandidate(
                        cb, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sb)));
        assertNotEquals(RoofCompositionPlanner.Outcome.COMPOSED, result.outcome());
        assertEquals(RoofCompositionPlanner.Outcome.REJECTED, result.outcome());
        assertTrue(result.composedPatches().isEmpty());
    }

    @Test
    void fg12_unequalEaveAndParallelRidgesNotComposed() {
        Component a = roof("a", "m", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "b"));
        Component bParallel = roof("b", "m", "main", 6, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "a"));
        assertFalse(RoofCompositionPlanner.ridgesOrthogonalComponents(List.of(a, bParallel)));
        Set<Long> fpA = rectPack(0, 0, 8, 6);
        Set<Long> fpB = rectPack(6, 0, 6, 8);
        Map<Long, Integer> hA = new HashMap<>();
        Map<Long, Integer> hB = new HashMap<>();
        for (long k : fpA) hA.put(k, 5);
        for (long k : fpB) hB.put(k, 5);
        var sa = surfaceRidge("a", fpA, hA, 4, false);
        var sbLow = surfaceRidge("b", fpB, hB, 8, true); // unequal eave
        var unequal = RoofCompositionPlanner.compose(List.of(
                new RoofCompositionPlanner.DeferredCandidate(
                        a, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sa),
                new RoofCompositionPlanner.DeferredCandidate(
                        bParallel, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sbLow)));
        assertNotEquals(RoofCompositionPlanner.Outcome.COMPOSED, unequal.outcome());
    }

    // --- Samples A/B/C (Level-2 freeze acceptance) ---

    @Test
    void sampleA_equalEaveL_composedTopologyAndSeam() {
        List<BlockPatch> beforeSolo = compile(plan(
                mass("mA", "main", 0, 0, 8, 6, 5),
                roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                        "roof_type", "gable", "ridge_axis", "z", "eave_overhang", 1))));
        Map<Long, Integer> beforeCols = roofColumnMaxY(beforeSolo, 4);
        List<BlockPatch> patches = compileL();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.L)
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        Map<Long, Integer> after = roofColumnMaxY(patches, 4);
        int seamCovered = 0;
        for (int x = 7; x <= 9; x++) {
            for (int z = 0; z <= 5; z++) {
                if (after.containsKey(MassBooleanComposition.pack2(x, z))) seamCovered++;
            }
        }
        assertTrue(seamCovered >= 6, "Sample A L roof-owned seam band covered=" + seamCovered);
        assertTrue(after.size() != beforeCols.size() || after.values().stream().mapToInt(i -> i).sum()
                        != beforeCols.values().stream().mapToInt(i -> i).sum(),
                "before/after roof-owned cull diff expected for composed L vs solo");
    }

    @Test
    void sampleB_equalEaveT_composedStemColumns() {
        List<BlockPatch> patches = compileT();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.T)
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.T),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        Map<Long, Integer> maxY = roofColumnMaxY(patches, 4);
        int stem = 0;
        for (int x = 4; x <= 7; x++) {
            for (int z = 4; z <= 8; z++) {
                if (maxY.containsKey(MassBooleanComposition.pack2(x, z))) stem++;
            }
        }
        assertTrue(stem >= 8, "Sample B T roof-owned stem/bar columns stem=" + stem);
    }

    @Test
    void sampleC_symmetricCross_fourArms() {
        List<BlockPatch> patches = compileCross();
        assertTrue(RoofCompositionAudit.anyComposed()
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.CROSS),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        assertTrue(RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.CROSS)
                        || RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.CROSS),
                () -> "Sample C executedTopology CROSS required: " + RoofCompositionAudit.lastRecords());
        // Roof-owned only (y>=4, non-mass wall) — host 12x12 must not satisfy arm asserts alone.
        Map<Long, Integer> maxY = roofColumnMaxY(patches, 4);
        boolean west = maxY.containsKey(MassBooleanComposition.pack2(1, 4));
        boolean east = maxY.containsKey(MassBooleanComposition.pack2(10, 4));
        boolean south = maxY.containsKey(MassBooleanComposition.pack2(5, 0));
        boolean north = maxY.containsKey(MassBooleanComposition.pack2(5, 9));
        assertTrue(west && east && south && north,
                "Sample C roof-owned four arms w/e/s/n=" + west + east + south + north);
    }

    @Test
    void a4_auditIsolationOnNullPlanAndEarlyFail() {
        RoofCompositionAudit.record(new RoofCompositionAudit.FlushRecord(
                "stale", RoofCompositionPlanner.Outcome.COMPOSED, RoofCompositionTrim.Topology.L,
                List.of("x"), 1, "stale"));
        assertTrue(RoofCompositionAudit.anyComposed());
        ComponentPlanCompiler.compile(null, BlockPos.ORIGIN, null, null, false);
        assertFalse(RoofCompositionAudit.anyComposed(),
                "null plan must clear composition audit at outermost entry");
    }

    @Test
    void negative_threeRoofSharedProjectionUnsupported() {
        Component a = roof("a", "m", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "b"));
        Component b = roof("b", "m", "main", 4, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_by_peer", Map.of("a", "valley_join", "c", "valley_join")));
        Component c = roof("c", "m", "main", 8, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join", "roof_junction_peer_id", "b"));
        Set<Long> fp = rectPack(0, 0, 16, 6);
        Map<Long, Integer> h = new HashMap<>();
        for (long k : fp) h.put(k, 5);
        var s = surface("x", fp, h, 4);
        var result = RoofCompositionPlanner.compose(List.of(
                new RoofCompositionPlanner.DeferredCandidate(
                        a, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), s),
                new RoofCompositionPlanner.DeferredCandidate(
                        b, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), s),
                new RoofCompositionPlanner.DeferredCandidate(
                        c, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), s)));
        assertEquals(RoofCompositionPlanner.Outcome.UNSUPPORTED, result.outcome(),
                () -> "3+ roofs must not COMPOSED: " + result.detail());
        assertTrue(result.detail().toLowerCase().contains("pair")
                        || result.detail().toLowerCase().contains("level-2"),
                () -> result.detail());
        var groups = RoofCompositionPlanner.detectGroups(List.of(
                mass("m", "main", 0, 0, 16, 6, 5), a, b, c));
        for (var g : groups) {
            if (g.roofIds().size() > 2) {
                assertFalse(g.executable(), "3+ cluster must be non-executable");
            }
        }
    }

    @Test
    void negative_independentBadRoofNotSoftOmittedBySiblingComposed() {
        assertFalse(RoofCompositionAudit.isComposedRoof("foreign_solo"),
                "roof outside COMPOSED flush must not soft-omit");
        RoofCompositionAudit.clear();
        RoofCompositionAudit.record(new RoofCompositionAudit.FlushRecord(
                "g0", RoofCompositionPlanner.Outcome.COMPOSED, RoofCompositionTrim.Topology.L,
                List.of("rA", "rB"), 10, "composed"));
        assertTrue(RoofCompositionAudit.isComposedRoof("rA"));
        assertFalse(RoofCompositionAudit.isComposedRoof("foreign_solo"));
    }

    // --- helpers ---

    private static Map<Long, Integer> columnMaxY(List<BlockPatch> patches) {
        Map<Long, Integer> maxY = new HashMap<>();
        for (BlockPatch p : patches) {
            if (p == null || p.action() != BlockPatch.PLACE) continue;
            if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            maxY.merge(xz, p.dy(), Math::max);
        }
        return maxY;
    }

    /** Roof-owned columns: PLACE at/above attachY, excluding mass wall blocks (Task A6). */
    private static Map<Long, Integer> roofColumnMaxY(List<BlockPatch> patches, int attachY) {
        Map<Long, Integer> maxY = new HashMap<>();
        for (BlockPatch p : patches) {
            if (!isRoofOwnedPlace(p) || p.dy() < attachY) continue;
            if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            maxY.merge(xz, p.dy(), Math::max);
        }
        return maxY;
    }

    private static boolean isRoofOwnedPlace(BlockPatch p) {
        if (p == null || p.action() != BlockPatch.PLACE) return false;
        String b = p.targetBlock() == null ? "" : p.targetBlock().toLowerCase();
        // Exclude mass wall / glazing; keep stairs/slabs/planks and other roof skins.
        return !(b.contains("stone_bricks") || b.contains("cobblestone") || b.contains("glass"));
    }

    private static List<BlockPatch> compileL() {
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
        return CompositeRoofEvidence.write("FR02_L", compile(plan(massA, massB, roofA, roofB)));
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
        return CompositeRoofEvidence.write("FR02_T", compile(plan(massMain, massWing, roofMain, roofWing)));
    }

    private static List<BlockPatch> compileCross() {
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
        return CompositeRoofEvidence.write("FR02_CROSS", compile(plan(mass, roofA, roofB)));
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        // Do not clear RoofCompositionAudit here — compile entry owns isolation (FG10).
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "unexpected gap: " + AssemblyCompileDiagnostics.get());
        assertFalse(patches.isEmpty());
        return patches;
    }

    private static LlmPlan plan(Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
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
        return surfaceRidge(id, fp, heights, attachY, false);
    }

    private static RoofSurfaceQuery.Surface surfaceThick(
            String id, Set<Long> fp, Map<Long, Integer> heights, int attachY, int thickness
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
                attachY, false, thickness, 3, minX, maxX, minZ, maxZ, true);
    }

    private static RoofSurfaceQuery.Surface surfaceRidge(
            String id, Set<Long> fp, Map<Long, Integer> heights, int attachY, boolean ridgeAlongDepth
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
                attachY, ridgeAlongDepth, 1, 3, minX, maxX, minZ, maxZ, true);
    }

    private static Set<Long> rectPack(int x0, int z0, int w, int d) {
        Set<Long> out = new LinkedHashSet<>();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + d; z++) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }
}
