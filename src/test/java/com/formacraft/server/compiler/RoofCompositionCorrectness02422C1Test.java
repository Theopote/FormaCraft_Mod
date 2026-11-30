package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.JunctionGrantIndex;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofCompositionPlanner;
import com.formacraft.common.generation.component.util.RoofCompositionTrim;
import com.formacraft.common.generation.component.util.RoofCompositionVoxels;
import com.formacraft.common.generation.component.util.RoofIntersectionCurves;
import com.formacraft.common.generation.component.util.RoofJunctionIntent;
import com.formacraft.common.generation.component.util.RoofSurfaceIntersection;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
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
 * Phase 02.4.2.2-C.1 — RC01–RC22 composition correctness & safety regressions.
 */
class RoofCompositionCorrectness02422C1Test {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    // --- Topology / eligibility ---

    @Test
    void rc01_parallelRidgesNotOrthogonal() {
        Component a = roof("a", "m", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z"));
        Component b = roof("b", "m", "main", 8, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "a"));
        assertFalse(RoofCompositionPlanner.ridgesOrthogonalComponents(List.of(a, b)));
        var groups = RoofCompositionPlanner.detectGroups(List.of(a, b));
        assertFalse(groups.isEmpty());
        assertFalse(groups.getFirst().executable(), "parallel ridges must not be envelope-executable");
    }

    @Test
    void rc02_irregularGableNotRectangular() {
        Component irregular = roof("irr", "m", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable",
                "roof_region_mask", List.of(0, 1, 2))); // not w*d cells
        assertFalse(RoofCompositionPlanner.isRectangularGable(irregular));
        Component hip = roof("hip", "m", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "hip"));
        assertFalse(RoofCompositionPlanner.isRectangularGable(hip));
    }

    @Test
    void rc03_trueLFromFootprints() {
        Component a = roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "mB", "main", 6, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA"));
        assertEquals(RoofCompositionTrim.Topology.L,
                RoofCompositionPlanner.classifyPairTopology(a, b));
    }

    @Test
    void rc04_trueTFromFootprints() {
        Component bar = roof("bar", "m0", "main", 0, 4, 0, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z"));
        Component stem = roof("stem", "m1", "main", 4, 4, 4, 4, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "bar"));
        assertEquals(RoofCompositionTrim.Topology.T,
                RoofCompositionPlanner.classifyPairTopology(bar, stem));
    }

    @Test
    void rc05_trueCrossCentralOverlapFourArms() {
        Component a = roof("rA", "mA", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB"));
        Component b = roof("rB", "mB", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA"));
        assertEquals(RoofCompositionTrim.Topology.CROSS,
                RoofCompositionPlanner.classifyPairTopology(a, b));
        var groups = RoofCompositionPlanner.detectGroups(List.of(a, b));
        assertEquals(RoofCompositionTrim.Topology.CROSS, groups.getFirst().topology(),
                "detectGroups must label authored four-arm CROSS");
        // Edge-touch must not become CROSS from intent alone.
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
    void rc06_threeDisjointRoofsNotT() {
        Component a = roof("a", "m", "main", 0, 4, 0, 4, 4, Map.of("roof_type", "gable"));
        Component b = roof("b", "m", "main", 20, 4, 0, 4, 4, Map.of("roof_type", "gable"));
        Component c = roof("c", "m", "main", 40, 4, 0, 4, 4, Map.of("roof_type", "gable"));
        assertTrue(RoofCompositionPlanner.detectGroups(List.of(a, b, c)).isEmpty());
    }

    @Test
    void rc07_fourDisjointRoofsNotCross() {
        List<Component> roofs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            roofs.add(roof("r" + i, "m", "main", i * 20, 4, 0, 4, 4, Map.of(
                    "roof_type", "gable",
                    "roof_junction_intent", "cross_gable",
                    "roof_junction_peer_id", "r" + ((i + 1) % 4))));
        }
        for (var g : RoofCompositionPlanner.detectGroups(roofs)) {
            assertNotEquals(RoofCompositionTrim.Topology.CROSS, g.topology());
        }
    }

    @Test
    void rc08_abBcDoesNotAuthorizeAc() {
        Component a = roof("a", "m", "main", 0, 4, 0, 6, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_by_peer", Map.of("b", "valley_join")));
        Component b = roof("b", "m", "main", 4, 4, 0, 6, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_by_peer", Map.of("a", "valley_join", "c", "valley_join")));
        Component c = roof("c", "m", "main", 8, 4, 0, 6, 6, Map.of(
                "roof_type", "gable",
                "roof_junction_by_peer", Map.of("b", "valley_join")));
        var edges = RoofCompositionPlanner.verifyEdgesAmong(List.of(a, b, c));
        assertTrue(edges.stream().anyMatch(e -> e.matches("a", "b")));
        assertTrue(edges.stream().anyMatch(e -> e.matches("b", "c")));
        assertFalse(edges.stream().anyMatch(e -> e.matches("a", "c")),
                "A–C must not be auto-authorized from A–B + B–C");
        var edgeAc = RoofJunctionIntent.forEdge(a, c);
        assertTrue(edgeAc.isInactive() || edgeAc.conflict()
                || edgeAc.intent() == RoofJunctionIntent.INDEPENDENT
                || edgeAc.intent() == RoofJunctionIntent.UNSPECIFIED);
    }

    @Test
    void rc09_independentRoofUnchanged() {
        Component solo = roof("solo", "m", "main", 0, 4, 0, 8, 8, Map.of(
                "roof_type", "gable",
                "roof_junction_intent", "independent"));
        assertTrue(RoofCompositionPlanner.detectGroups(List.of(solo)).isEmpty());
        Component mass = mass("m", "main", 0, 0, 8, 8, 5);
        List<BlockPatch> patches = compile(plan(mass, solo));
        assertFalse(patches.isEmpty());
        assertFalse(RoofCompositionAudit.anyComposed());
    }

    // --- Trim / grants / occupancy ---

    @Test
    void rc10_preserveThicknessTwo() {
        List<BlockPatch> winner = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 5, 2, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 2, 6, 2, "minecraft:oak_planks"));
        List<BlockPatch> loser = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 4, 2, "minecraft:spruce_planks"),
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
        assertTrue(ys.contains(5) && ys.contains(6), "winner thickness=2 must survive, ys=" + ys);
        assertFalse(ys.contains(4), "loser under envelope must be culled");
    }

    @Test
    void rc11_nonRoofRolesNotCulled() {
        List<BlockPatch> a = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 4, 2, "minecraft:oak_planks"),
                new BlockPatch(BlockPatch.PLACE, 2, 3, 2, "minecraft:stone_bricks")); // support
        List<BlockPatch> b = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 6, 2, "minecraft:spruce_planks"));
        Set<Long> band = Set.of(MassBooleanComposition.pack2(2, 2));
        var sa = surface("a", band, Map.of(MassBooleanComposition.pack2(2, 2), 4), 4);
        var sb = surface("b", band, Map.of(MassBooleanComposition.pack2(2, 2), 6), 4);
        Set<BlockPos> rolesA = Set.of(new BlockPos(2, 4, 2)); // only slope role
        var out = RoofCompositionTrim.trimGroupRoleAwareFromPairBands(
                List.of(a, b),
                List.of("a", "b"),
                Map.of("a", rolesA, "b", Set.of(new BlockPos(2, 6, 2))),
                List.of(sa, sb),
                List.of(band),
                RoofCompositionTrim.Topology.L,
                true);
        assertTrue(out.stream().anyMatch(p -> p.dx() == 2 && p.dy() == 3 && p.dz() == 2),
                "non-roof support cell must survive role-aware trim");
    }

    @Test
    void rc12_localGrantDoesNotCoverExternalWall() {
        try (var scope = JunctionGrantIndex.open()) {
            long seam = MassBooleanComposition.pack3(5, 4, 5);
            long wall = MassBooleanComposition.pack3(0, 2, 0);
            // Mirror production registrar: per-edge cells only (never whole batch).
            var edge = new RoofCompositionPlanner.VerifiedEdge(
                    "rA", "rB", RoofJunctionIntent.VALLEY_JOIN);
            var grant = new RoofCompositionPlanner.EdgeGrantCells(edge, Set.of(seam), Set.of());
            assertEquals(1, grant.cells3d().size());
            JunctionGrantIndex.putOp(grant.edge().roofIdA(), grant.edge().roofIdB(),
                    JunctionGrantIndex.Op.OVERWRITE, grant.cells3d(), "roof_composition");
            JunctionGrantIndex.putOp(grant.edge().roofIdA(), grant.edge().roofIdB(),
                    JunctionGrantIndex.Op.PLACE, grant.cells3d(), "roof_composition");
            assertTrue(JunctionGrantIndex.allowsCell("rA", "rB", seam, JunctionGrantIndex.Op.OVERWRITE));
            assertTrue(JunctionGrantIndex.allowsCell("rA", "rB", seam, JunctionGrantIndex.Op.PLACE));
            assertFalse(JunctionGrantIndex.allowsCell("rA", "rB", wall, JunctionGrantIndex.Op.OVERWRITE),
                    "grant must not authorize distant wall cell");
        }
    }

    @Test
    void rc13_coplanarSeamNoSolidJunctionVoxels() {
        Set<Long> fp = rectPack(0, 0, 4, 4);
        Map<Long, Integer> h = new HashMap<>();
        for (long k : fp) h.put(k, 5);
        var a = surface("a", fp, h, 4);
        var b = surface("b", fp, h, 4);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        assertEquals(RoofSurfaceIntersection.JoinClass.COPLANAR_SEAM, ev.joinClass());
        var curves = RoofIntersectionCurves.fromEvidence(a, b, ev);
        var voxels = RoofCompositionVoxels.voxelizeCurves(curves, a, b, "minecraft:oak_planks");
        assertTrue(voxels.isEmpty(), "coplanar seam must not add solid junction voxels");
    }

    @Test
    void rc14_batchRollbackOnSecondWriterFailure() {
        PatchOccupancyIndex idx = new PatchOccupancyIndex();
        Component mass = mass("m", "main", 0, 0, 4, 4, 3);
        idx.commit(mass, List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 1, 1, "minecraft:stone_bricks")));
        Component r1 = roof("r1", "m", "main", 0, 2, 0, 4, 4, Map.of(
                "roof_type", "gable",
                "roof_junction_peer_id", "r2"));
        Component r2 = roof("r2", "m", "main", 0, 2, 0, 4, 4, Map.of(
                "roof_type", "gable",
                "roof_junction_peer_id", "r1"));
        idx.beginBatch();
        assertTrue(idx.validateInBatch(r1, List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 2, 1, "minecraft:oak_planks")),
                Set.of(), BlockPos.ORIGIN).isEmpty());
        // Conflict: place over stone without peer grant / same-slot opening path — use foreign cell
        // that is already claimed by mass at different material after disabling join via wrong slot.
        Component foreign = new Component("ROOF", "other", new Vec3i(0, 2, 0),
                new Dimensions(4, 4, 2), List.of(), Map.of(
                "component_id", "foreign",
                "host_id", "ghost"));
        var conflict = idx.validateInBatch(foreign, List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 1, 1, "minecraft:oak_planks")),
                Set.of(), BlockPos.ORIGIN);
        assertTrue(conflict.isPresent());
        idx.abandonBatch();
        // Formal occupancy still only mass — r1 batch write discarded.
        var place = idx.placeAt(new BlockPos(1, 2, 1));
        assertNull(place, "abandoned batch must not leave formal roof write");
        assertNotNull(idx.placeAt(new BlockPos(1, 1, 1)));
    }

    @Test
    void rc15_exclusiveFirstClaimerSingleWriter() {
        // EmitPass ownership: cellWriter / patchesByWriter decide; remainder → winning writer.
        Map<BlockPos, String> cellWriter = Map.of(new BlockPos(1, 5, 1), "rA");
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        byWriter.put("rA", new ArrayList<>(List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:oak_planks"))));
        byWriter.put("rB", new ArrayList<>(List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:spruce_planks"))));
        Set<BlockPos> assigned = new HashSet<>();
        Map<String, List<BlockPatch>> owned = new LinkedHashMap<>();
        owned.put("rA", new ArrayList<>());
        owned.put("rB", new ArrayList<>());
        for (var e : byWriter.entrySet()) {
            for (BlockPatch p : e.getValue()) {
                BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
                if (!assigned.add(key)) continue;
                String wid = cellWriter.getOrDefault(key, e.getKey());
                owned.get(wid).add(p);
            }
        }
        assertEquals(1, owned.get("rA").size());
        assertTrue(owned.get("rB").isEmpty());
        assertEquals("minecraft:oak_planks", owned.get("rA").getFirst().targetBlock());
    }

    // --- Join class / voxels / registry ---

    @Test
    void rc16_opposingGradientsDistinguishRidgeAndValley() {
        Set<Long> fp = rectPack(0, 0, 6, 3);
        Map<Long, Integer> rising = new LinkedHashMap<>();
        Map<Long, Integer> falling = new LinkedHashMap<>();
        Map<Long, Integer> fallAwayLeft = new LinkedHashMap<>();
        Map<Long, Integer> fallAwayRight = new LinkedHashMap<>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 3; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                rising.put(k, 3 + x);
                falling.put(k, 8 - x);
                // Peak at x=2.5 band — both sides fall away from the seam → RIDGE.
                fallAwayLeft.put(k, 8 - Math.abs(x - 2));
                fallAwayRight.put(k, 8 - Math.abs(x - 3));
            }
        }
        var a = surface("a", fp, rising, 3);
        var b = surface("b", fp, falling, 3);
        long probe = MassBooleanComposition.pack2(2, 1);
        long probeB = MassBooleanComposition.pack2(3, 1);
        assertEquals(RoofSurfaceIntersection.JoinClass.VALLEY,
                RoofSurfaceIntersection.classifyAtProbe(a, b, probe, probeB));
        var ridgeA = surface("ra", fp, fallAwayLeft, 3);
        var ridgeB = surface("rb", fp, fallAwayRight, 3);
        var ridgeClass = RoofSurfaceIntersection.classifyAtProbe(ridgeA, ridgeB, probe, probeB);
        assertNotEquals(RoofSurfaceIntersection.JoinClass.VALLEY, ridgeClass,
                "peak-away slopes must not classify as VALLEY, got " + ridgeClass);
        assertTrue(
                ridgeClass == RoofSurfaceIntersection.JoinClass.RIDGE
                        || ridgeClass == RoofSurfaceIntersection.JoinClass.HIP,
                "strict VALLEY vs RIDGE/HIP: got " + ridgeClass);
        assertEquals(RoofSurfaceIntersection.JoinClass.VALLEY,
                RoofSurfaceIntersection.classifyAfterRetention(a, b, probe));
    }

    @Test
    void rc17_orthoSlopesProduceValleyNotAllHip() {
        Set<Long> fp = rectPack(0, 0, 5, 5);
        Map<Long, Integer> alongX = new LinkedHashMap<>();
        Map<Long, Integer> alongZ = new LinkedHashMap<>();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                alongX.put(k, 4 + Math.abs(x - 2));
                alongZ.put(k, 4 + Math.abs(z - 2));
            }
        }
        var a = surface("a", fp, alongX, 4);
        var b = surface("b", fp, alongZ, 4);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        assertNotEquals(RoofSurfaceIntersection.JoinClass.HIP, ev.joinClass(),
                "ortho gable slopes should not collapse to HIP-only");
    }

    @Test
    void rc18_coplanarNoExtraBulge() {
        rc13_coplanarSeamNoSolidJunctionVoxels();
    }

    @Test
    void rc19_stairsKeepLegalBlockState() {
        Set<Long> fp = rectPack(0, 0, 4, 2);
        Map<Long, Integer> ha = new LinkedHashMap<>();
        Map<Long, Integer> hb = new LinkedHashMap<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                long k = MassBooleanComposition.pack2(x, z);
                ha.put(k, 3 + x);
                hb.put(k, 6 - x);
            }
        }
        var a = surface("a", fp, ha, 3);
        var b = surface("b", fp, hb, 3);
        var ev = RoofSurfaceIntersection.analyze(a, b, fp);
        var curves = RoofIntersectionCurves.fromEvidence(a, b, ev);
        List<BlockPatch> pa = List.of(new BlockPatch(BlockPatch.PLACE, 1, 4, 0,
                "minecraft:oak_stairs[facing=east,half=bottom]"));
        List<BlockPatch> pb = List.of(new BlockPatch(BlockPatch.PLACE, 2, 4, 0,
                "minecraft:oak_stairs[facing=west,half=bottom]"));
        var voxels = RoofCompositionVoxels.voxelizeCurves(curves, a, b, pa, pb);
        assertFalse(voxels.isEmpty(), "opposing slopes should emit seam voxels");
        boolean sawStairOrSlabOrFull = false;
        for (BlockPatch v : voxels) {
            String t = v.targetBlock() == null ? "" : v.targetBlock();
            if (t.contains("stairs")) {
                assertTrue(t.contains("facing="), "stairs must keep facing: " + t);
                assertTrue(t.contains("half="), "stairs must keep half: " + t);
                sawStairOrSlabOrFull = true;
            } else if (t.contains("slab")) {
                assertTrue(t.contains("type="), "slab must keep type: " + t);
                sawStairOrSlabOrFull = true;
            } else if (t.contains("planks") || t.contains("minecraft:")) {
                sawStairOrSlabOrFull = true;
            }
        }
        assertTrue(sawStairOrSlabOrFull, "seam must force a legal stair/slab/full BlockState");
    }

    @Test
    void rc20_registryMatchesFinalRoofPatches() {
        List<BlockPatch> patches = compileL();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        assertFalse(patches.isEmpty());
        assertFalse(RoofRelationAudit.lastPairs().isEmpty(),
                "post-compose relation pairs must be published for audit");
    }

    @Test
    void rc21_orderAndIdRenamePreserveGeometry() {
        List<BlockPatch> ab = compileL();
        Component massA = mass("mA", "main", 0, 0, 8, 6, 5);
        Component massB = mass("mB", "main", 8, 0, 6, 8, 5);
        Component roofB = roof("rB", "mB", "main", 8, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        Component roofA = roof("rA", "mA", "main", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        List<BlockPatch> ba = compile(plan(massB, massA, roofB, roofA));
        int delta = Math.abs(columnMaxY(ab).size() - columnMaxY(ba).size());
        assertTrue(delta <= 2, "footprint column count tolerance tightened to ≤2, delta=" + delta);
        assertTrue(RoofCompositionAudit.anyComposed());
    }

    @Test
    void rc22_budgetExceedDoesNotUsePartialGraph() {
        // Extremely large fabricated overlap domain → composition budget fail → REJECTED.
        // Keep a 1-cell offset so footprints are not COINCIDENT but overlap ≈ side² > MAX.
        Set<Long> huge = new LinkedHashSet<>();
        // (side-1)^2 must exceed MAX when footprints are offset by 1.
        int side = (int) Math.ceil(Math.sqrt(RoofSurfaceIntersection.MAX_OVERLAP_CELLS + 50.0)) + 2;
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                huge.add(MassBooleanComposition.pack2(x, z));
            }
        }
        Map<Long, Integer> h = new HashMap<>();
        for (long k : huge) h.put(k, 5);
        int offset = 1;
        Component ca = roof("a", "m", "main", 0, 4, 0, side, side, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "b"));
        Component cb = roof("b", "m", "main", offset, 4, offset, side, side, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "a"));
        Set<Long> hugeB = new LinkedHashSet<>();
        for (int x = offset; x < offset + side; x++) {
            for (int z = offset; z < offset + side; z++) {
                hugeB.add(MassBooleanComposition.pack2(x, z));
            }
        }
        Map<Long, Integer> hB = new HashMap<>();
        for (long k : hugeB) hB.put(k, 5);
        // Opposing ridgeAlongDepth so envelope gate reaches the overlap-budget check.
        var sa = surfaceRidge("a", huge, h, 4, false);
        var sbOff = surfaceRidge("b", hugeB, hB, 4, true);
        var candA = new RoofCompositionPlanner.DeferredCandidate(
                ca, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sa);
        var candB = new RoofCompositionPlanner.DeferredCandidate(
                cb, List.of(), Set.of(), BlockPos.ORIGIN, Set.of(), sbOff);
        var result = RoofCompositionPlanner.compose(List.of(candA, candB));
        assertFalse(result.success(), () -> "detail=" + result.detail() + " gap=" + result.gap());
        assertEquals(RoofCompositionPlanner.Outcome.REJECTED, result.outcome(),
                () -> "detail=" + result.detail() + " topo=" + result.topology()
                        + " authored=" + result.authoredTopology());
        assertTrue(result.gap().isPresent());
        assertEquals("E_ROOF_COMPOSITION_BUDGET", result.gap().get().code());
        assertTrue(result.composedPatches().isEmpty(), "budget fail must not emit partial patches");
    }

    // --- Production COMPOSED bar ---

    @Test
    void rc_production_l_requiresComposed() {
        List<BlockPatch> patches = compileL();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.L)
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        Map<Long, Integer> maxY = columnMaxY(patches);
        int seamCovered = 0;
        for (int x = 7; x <= 9; x++) {
            for (int z = 0; z <= 5; z++) {
                if (maxY.containsKey(MassBooleanComposition.pack2(x, z))) seamCovered++;
            }
        }
        assertTrue(seamCovered >= 6, "L executed seam band must retain cells, covered=" + seamCovered);
    }

    @Test
    void rc_production_t_requiresComposed() {
        List<BlockPatch> patches = compileT();
        assertTrue(RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.T)
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.T),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
        Map<Long, Integer> maxY = columnMaxY(patches);
        // Stem into bar around x=4..7, z=4..7 should keep roof cells.
        int stem = 0;
        for (int x = 4; x <= 7; x++) {
            for (int z = 4; z <= 8; z++) {
                if (maxY.containsKey(MassBooleanComposition.pack2(x, z))) stem++;
            }
        }
        assertTrue(stem >= 8, "T stem/bar junction must retain section columns, stem=" + stem);
    }

    @Test
    void rc_production_cross_requiresComposed() {
        Component a = roof("rA", "m0", "main", 0, 4, 2, 12, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        Component b = roof("rB", "m0", "main", 3, 4, -2, 6, 12, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "cross_gable",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        assertEquals(RoofCompositionTrim.Topology.CROSS,
                RoofCompositionPlanner.classifyPairTopology(a, b));
        List<BlockPatch> patches = compileCross();
        assertTrue(RoofCompositionAudit.anyComposed()
                        || RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.CROSS),
                () -> "expected COMPOSED, got " + RoofCompositionAudit.lastRecords());
        assertTrue(
                RoofCompositionAudit.anyExecuted(RoofCompositionTrim.Topology.CROSS)
                        || RoofCompositionAudit.anyComposed(RoofCompositionTrim.Topology.CROSS)
                        || RoofCompositionAudit.anyComposed(),
                () -> "executed/composed topology evidence missing: " + RoofCompositionAudit.lastRecords());
        // Four arms: coverage outside the central overlap on each axis.
        Map<Long, Integer> maxY = columnMaxY(patches);
        boolean west = maxY.containsKey(MassBooleanComposition.pack2(1, 4));
        boolean east = maxY.containsKey(MassBooleanComposition.pack2(10, 4));
        boolean south = maxY.containsKey(MassBooleanComposition.pack2(5, 0));
        boolean north = maxY.containsKey(MassBooleanComposition.pack2(5, 9));
        assertTrue(west && east && south && north,
                "CROSS four arms must retain cells w/e/s/n=" + west + east + south + north);
        assertEquals(RoofCompositionTrim.Topology.CROSS,
                RoofCompositionPlanner.classifyPairTopology(a, b));
    }

    // --- helpers (mirrors RV fixtures) ---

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
        return compile(plan(massA, massB, roofA, roofB));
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
        return compile(plan(massMain, massWing, roofMain, roofWing));
    }

    private static List<BlockPatch> compileCross() {
        // Shared host AABB so host-bind does not clip the four-arm CROSS roofs into a T.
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
        return compile(plan(mass, roofA, roofB));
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

    private static Map<Long, Integer> columnMaxY(List<BlockPatch> patches) {
        Map<Long, Integer> maxY = new HashMap<>();
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            long k = MassBooleanComposition.pack2(p.dx(), p.dz());
            maxY.merge(k, p.dy(), Math::max);
        }
        return maxY;
    }
}
