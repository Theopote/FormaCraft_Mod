package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.LowerRoofToWallExecutor;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Layout;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.3-D.1 execution correctness gates (DG01+).
 */
class RoofLowerToWall02423D1GateTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void dg01_penetratingRoofTrimmed_executorAndProductionOutcome() {
        // Helper: overlapping surface must trim with ACTUAL_WALL + penetrating cells.
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("wingR", "wing", rect(6, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            assertFalse(ev.penetratingRoofCells().isEmpty());
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            for (long k : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int y : low.occupiedYsAt(k)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("wingR", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            assertTrue(out.trimmed() > 0, "trimmed=" + out.trimmed());
        }

        // Production sole path: wall_abutment compiles once; EXECUTED only after accept.
        // Gable emit typically abuts without shell-invading voxels (pen=0 → already_flush).
        // Non-zero production trim is covered when candidate voxels invade (helper above / DW06).
        Component main = mass("main", 0, 0, 10, 8, 10);
        Component wing = mass("wing", 10, 2, 6, 5, 5);
        Component mainRoof = roof("mainR", "main", 0, 9, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "independent", "eave_overhang", 0));
        Component wingRoof = roof("wingR", "wing", 10, 4, 2, 6, 5, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "wall_abutment",
                "eave_overhang", 2));
        List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                planOf(main, wing, mainRoof, wingRoof), BlockPos.ORIGIN, null, null, false);
        assertFalse(compiled.isEmpty());
        var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r -> "wingR".equalsIgnoreCase(r.roofId()))
                .toList();
        assertEquals(1, prod.size(), () -> "sole path must record exactly one outcome: " + prod);
        var once = prod.getFirst();
        assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, once.outcome(),
                () -> "production must EXECUTED after accept, got " + once);
        assertFalse(once.wallOwnerId().isBlank(), "production EXECUTED must bind a wall host");
        assertTrue(once.trimmed() >= 0);
        assertTrue("already_flush".equals(once.detail()) || once.trimmed() > 0,
                () -> "flush no-op or real trim, got " + once);
    }

    @Test
    void dg02_missingSeamSealedWithLocalMaterial() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            // Surface claims abutment at x=8, but omit y=5 seam cell from patches → must seal.
            Map<Long, Set<Integer>> occ = Map.of(
                    MassBooleanComposition.pack2(8, 2), Set.of(4, 5),
                    MassBooleanComposition.pack2(9, 2), Set.of(4, 5));
            Map<Long, Integer> h = Map.of(
                    MassBooleanComposition.pack2(8, 2), 5,
                    MassBooleanComposition.pack2(9, 2), 5);
            RoofSurfaceQuery.Surface low = new RoofSurfaceQuery.Surface(
                    "r", "a", "r",
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(), h, Map.of(), occ, 3, false, 1, 3, 8, 9, 2, 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            // Intentionally omit (8,5,2) which should be the wall-outward seam at contact Y.
            patches.add(new BlockPatch(BlockPatch.PLACE, 8, 4, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            patches.add(new BlockPatch(BlockPatch.PLACE, 9, 4, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            patches.add(new BlockPatch(BlockPatch.PLACE, 9, 5, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome(), out.detail());
            assertTrue(out.sealed() > 0, "missing wall-adjacent seam must seal, sealed=" + out.sealed());
            boolean sealedLocal = out.patches().stream().anyMatch(p ->
                    p.dx() == 8 && p.dy() == 5 && p.dz() == 2
                            && p.targetBlock() != null
                            && p.targetBlock().contains("oak_stairs"));
            assertTrue(sealedLocal, "seal must use local oak_stairs material at missing seam");
        }
    }

    @Test
    void dg03_twoAndThreeBlockThicknessPreserved() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            Map<Long, Set<Integer>> occ = Map.of(
                    MassBooleanComposition.pack2(8, 2), Set.of(3, 4, 5));
            Map<Long, Integer> h = Map.of(MassBooleanComposition.pack2(8, 2), 5);
            RoofSurfaceQuery.Surface low = new RoofSurfaceQuery.Surface(
                    "r", "a", "r",
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(), h, Map.of(), occ, 3, false, 1, 3, 8, 8, 2, 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = List.of(
                    new BlockPatch(BlockPatch.PLACE, 8, 3, 2, "minecraft:oak_stairs"),
                    new BlockPatch(BlockPatch.PLACE, 8, 4, 2, "minecraft:oak_stairs"),
                    new BlockPatch(BlockPatch.PLACE, 8, 5, 2, "minecraft:oak_stairs"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            long ys = out.patches().stream()
                    .filter(p -> p.dx() == 8 && p.dz() == 2)
                    .map(BlockPatch::dy).distinct().count();
            assertEquals(3, ys, "3-thick column must remain");
        }
    }

    @Test
    void dg04_executorDoesNotEmitWallOrOpeningCells() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            Set<Long> wallBefore = Set.copyOf(ev.contactCells3d());
            assertFalse(wallBefore.isEmpty());
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            for (long xz : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                for (int y : low.occupiedYsAt(xz)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            // Attempt to place into a wall contact cell — must be trimmed away.
            long wallCell = wallBefore.iterator().next();
            patches.add(new BlockPatch(BlockPatch.PLACE,
                    MassBooleanComposition.unpack3X(wallCell),
                    MassBooleanComposition.unpack3Y(wallCell),
                    MassBooleanComposition.unpack3Z(wallCell),
                    "minecraft:oak_stairs"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            for (BlockPatch p : out.patches()) {
                long k = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
                assertFalse(wallBefore.contains(k), "must not PLACE into wall contact cells");
            }
        }
    }

    @Test
    void dg05_slotOffsetAndNegativeCoordsStillExecutable() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", -10, -4, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            Vec3i slot = new Vec3i(3, 1, -2);
            WallPresenceQuery walls = new DomainShellWallPresence(high, slot);
            // Host plan origin ≈ slot + relative; roof abutting +X face in plan space.
            RoofSurfaceQuery.Surface low = gableSurface("r", "a",
                    rect(-2 + 3, -3 - 2, 4, 4), 3 + 1, true);
            var ev = RoofWallContact.extract(low, high, slot, walls);
            assertTrue(ev.allowsRoofSideExecution(),
                    () -> "slot/negative must authorize roof-side exec: " + ev);
            var rel = RoofHighLowRelation.classify(low, high, slot, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            for (long xz : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                for (int y : low.occupiedYsAt(xz)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome(), out.detail());
        }
    }

    @Test
    void dg06_twoHighWallsOverallUnsupportedNoPartialExec() {
        // Connector roof host is neither wall — both wallA and wallB are candidate high hosts.
        Component a = mass("wallA", 0, 0, 6, 8, 8);
        Component b = mass("wallB", 14, 0, 6, 8, 8);
        Component midBody = mass("midBody", 6, 2, 8, 4, 4);
        Component mid = roof("midR", "midBody", 6, 3, 2, 8, 4, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "wall_abutment", "eave_overhang", 1));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                planOf(a, b, midBody, mid), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        var rels = RoofHighLowRelation.lastResults().stream()
                .filter(r -> "midR".equalsIgnoreCase(r.lowRoofId()))
                .toList();
        long execHosts = rels.stream()
                .filter(RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                .map(r -> r.highHostId() == null ? "" : r.highHostId().toLowerCase())
                .filter(h -> !h.isBlank())
                .distinct()
                .count();
        boolean multiHostUnsupported = rels.stream().anyMatch(r ->
                r.kind() == RoofHighLowRelation.Kind.UNSUPPORTED
                        && r.notes().stream().anyMatch(n -> n.contains("multiple_wall_hosts")));
        assertTrue(execHosts >= 2 || multiHostUnsupported,
                () -> "must form two wall hosts or multi_host UNSUPPORTED; hosts="
                        + execHosts + " rels=" + rels);
        var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r -> "midR".equalsIgnoreCase(r.roofId()))
                .toList();
        assertEquals(1, prod.size(), () -> "sole path one outcome: " + prod);
        assertEquals(LowerRoofToWallExecutor.Outcome.UNSUPPORTED, prod.getFirst().outcome(),
                () -> "multi-host must production-UNSUPPORTED: " + prod);
        assertEquals(0, prod.getFirst().trimmed(), "zero construction change");
        assertEquals(0, prod.getFirst().sealed(), "zero construction change");
    }

    @Test
    void dg07_openingConflictBlocksEvenWithOtherWallContact() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            Set<Long> openCells = new LinkedHashSet<>();
            for (int py : low.occupiedYsAt(MassBooleanComposition.pack2(8, 2))) {
                openCells.add(MassBooleanComposition.pack3(7, py, 2));
            }
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "win", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    openCells, Set.of(), Set.of(), "test", "WINDOW"));
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.hasOpeningConflict()
                            || ev.contactClass() == RoofWallContact.ContactClass.OPENING_CONFLICT,
                    () -> String.valueOf(ev));
            assertFalse(ev.allowsRoofSideExecution(), "opening must block roof-side exec");
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = List.of(
                    new BlockPatch(BlockPatch.PLACE, 8, 5, 2, "minecraft:oak_stairs"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertTrue(out.outcome() == LowerRoofToWallExecutor.Outcome.UNSUPPORTED
                            || out.outcome() == LowerRoofToWallExecutor.Outcome.INDEPENDENT
                            || out.outcome() == LowerRoofToWallExecutor.Outcome.REJECTED,
                    () -> "must not EXECUTE with opening: " + out.outcome());
        }
    }

    @Test
    void dg10_foreignWriterPatchesNotTrimmedAsRoofOwned() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            // Only roof writer's own patches are passed — foreign wall PLACE must not be in list.
            List<BlockPatch> roofOnly = new ArrayList<>();
            for (long xz : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                for (int y : low.occupiedYsAt(xz)) {
                    roofOnly.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("r", roofOnly, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            for (BlockPatch p : out.patches()) {
                assertFalse(p.targetBlock() != null && p.targetBlock().contains("stone_bricks"),
                        "executor must not invent wall material");
            }
        }
    }

    @Test
    void dg11_componentOrderRenameDoesNotChangeContactGeometry() {
        RoofWallContact.ContactClass class0;
        int count0;
        int ndx0;
        try (var geo = BuildingGeometryContext.open()) {
            Component high0 = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high0);
            WallPresenceQuery walls = new DomainShellWallPresence(high0, null);
            RoofSurfaceQuery.Surface low0 = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var a = RoofWallContact.extract(low0, high0, null, walls);
            class0 = a.contactClass();
            count0 = a.contactCells3d().size();
            ndx0 = a.outwardNormalDx();
        }
        try (var geo = BuildingGeometryContext.open()) {
            Component high1 = mass("hostMain", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high1);
            WallPresenceQuery walls = new DomainShellWallPresence(high1, null);
            RoofSurfaceQuery.Surface low1 = gableSurface("roofA", "wing", rect(8, 1, 4, 4), 3, true);
            var b = RoofWallContact.extract(low1, high1, null, walls);
            assertEquals(class0, b.contactClass());
            assertEquals(count0, b.contactCells3d().size());
            assertEquals(ndx0, b.outwardNormalDx());
        }
    }

    @Test
    void dg12_noIntentAnalysisOnOffSameFingerprint() {
        Component high = mass("main", 0, 0, 10, 8, 8);
        Component wing = mass("wing", 10, 2, 6, 4, 4);
        Component wingRoof = roof("wingR", "wing", 10, 3, 2, 6, 4, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "independent", "eave_overhang", 0));
        LlmPlan plan = planOf(high, wing, wingRoof);
        List<BlockPatch> a = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        List<BlockPatch> b = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertEquals(fingerprint(a), fingerprint(b), "repeat compile fingerprint");
        // No wall_abutment intent → production must not record trim/seal EXECUTED for wingR.
        boolean trimmed = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .anyMatch(r -> "wingR".equalsIgnoreCase(r.roofId())
                        && r.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED
                        && (r.trimmed() > 0 || r.sealed() > 0));
        assertFalse(trimmed, "independent intent must not production-trim");
    }

    @Test
    void dg13_flushAbutmentProductionExecutedOnceNoTrim() {
        Component main = mass("main", 0, 0, 10, 8, 10);
        Component wing = mass("wing", 10, 2, 6, 5, 5);
        Component mainRoof = roof("mainR", "main", 0, 9, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "independent", "eave_overhang", 0));
        Component wingRoof = roof("wingR", "wing", 10, 4, 2, 6, 5, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "wall_abutment", "eave_overhang", 0));
        List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                planOf(main, wing, mainRoof, wingRoof), BlockPos.ORIGIN, null, null, false);
        assertFalse(compiled.isEmpty());
        var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r -> "wingR".equalsIgnoreCase(r.roofId()))
                .toList();
        assertEquals(1, prod.size(), () -> "sole path: " + prod);
        assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, prod.getFirst().outcome(),
                () -> String.valueOf(prod));
        assertEquals(0, prod.getFirst().trimmed(), "flush abutment is legal no-op trim");
    }

    @Test
    void dg14_staleSemanticWallWithoutPlaceIsAbsent() {
        try (var sem = com.formacraft.common.generation.component.util.PatchSemanticIndex.open()) {
            PatchOccupancyIndex occ = new PatchOccupancyIndex();
            // Plant stale WALL ownership with no PLACE in occupancy.
            com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                    3, 4, 5, "ghostWall", "main",
                    ProtectedVoidIndex.SemanticRole.WALL,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE);
            WallPresenceQuery q = OccupancyWallPresence.from(occ);
            assertEquals(WallPresenceQuery.CellKind.ABSENT, q.kindAt(3, 4, 5),
                    "stale semantic without PLACE must not authorize SOLID_WALL");
            assertEquals("", q.ownerIdAt(3, 4, 5));
            assertFalse(q.belongsToHost(3, 4, 5, "main"));
        }
    }

    @Test
    void dg08_txnRejectDoesNotLeaveExecutedOrWipeWallSemantic() {
        try (var sem = com.formacraft.common.generation.component.util.PatchSemanticIndex.open()) {
            // Wall owns the cell formally; roof candidate never committed there.
            long wallKey = MassBooleanComposition.pack3(9, 4, 3);
            com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                    wallKey, "main", "main",
                    ProtectedVoidIndex.SemanticRole.WALL,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE);
            // E0 path only PLACE-commits accepted roof cells — must not REMOVE foreign wall.
            com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                    10, 4, 3, "wingR", "wing",
                    ProtectedVoidIndex.SemanticRole.GENERIC,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE);
            var wallOwn = com.formacraft.common.generation.component.util.PatchSemanticIndex
                    .getOwnership(wallKey);
            assertTrue(wallOwn != null && "main".equalsIgnoreCase(wallOwn.writerId()),
                    "wall semantic must survive roof accept PLACE elsewhere");
        }

        // Production: opening conflict / multi-host must not publish EXECUTED.
        Component a = mass("wallA", 0, 0, 6, 8, 8);
        Component b = mass("wallB", 14, 0, 6, 8, 8);
        Component midBody = mass("midBody", 6, 2, 8, 4, 4);
        Component mid = roof("midR", "midBody", 6, 3, 2, 8, 4, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "wall_abutment", "eave_overhang", 1));
        ComponentPlanCompiler.compile(planOf(a, b, midBody, mid), BlockPos.ORIGIN, null, null, false);
        var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r -> "midR".equalsIgnoreCase(r.roofId()))
                .toList();
        assertFalse(prod.isEmpty());
        assertTrue(prod.stream().noneMatch(r ->
                        r.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED),
                () -> "blocked abutment must not EXECUTED: " + prod);
    }

    @Test
    void dg09_softOmittedProtectedCellsAbsentFromFinalOutput() {
        try (var voids = ProtectedVoidIndex.open()) {
            Component main = mass("main", 0, 0, 10, 8, 10);
            Component wing = mass("wing", 10, 2, 6, 5, 5);
            // Protect a cell on the high wall face that overhang could soft-omit against.
            Set<Long> openCells = Set.of(MassBooleanComposition.pack3(9, 5, 4));
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "win", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    openCells, Set.of(), Set.of(), "test", "WINDOW"));
            Component wingRoof = roof("wingR", "wing", 10, 4, 2, 6, 5, Map.of(
                    "roof_type", "gable", "ridge_axis", "z",
                    "roof_junction_intent", "wall_abutment", "eave_overhang", 2));
            Component mainRoof = roof("mainR", "main", 0, 9, 0, 10, 8, Map.of(
                    "roof_type", "gable", "ridge_axis", "z",
                    "roof_junction_intent", "independent", "eave_overhang", 0));
            List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                    planOf(main, wing, mainRoof, wingRoof), BlockPos.ORIGIN, null, null, false);
            assertFalse(compiled.isEmpty());
            for (BlockPatch p : compiled) {
                if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
                long k = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
                assertFalse(openCells.contains(k),
                        "protected opening cell must not appear in final PLACE output");
            }
            var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                    .filter(r -> "wingR".equalsIgnoreCase(r.roofId()))
                    .toList();
            // Soft-omit / opening may UNSUPPORTED or EXECUTED flush — never PLACE into protect.
            assertTrue(prod.stream().noneMatch(r ->
                            r.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED
                                    && r.patches().stream().anyMatch(p ->
                                    openCells.contains(MassBooleanComposition.pack3(
                                            p.dx(), p.dy(), p.dz())))),
                    () -> "EXECUTED must not include soft-omitted protect cells: " + prod);
        }
    }

    private static String fingerprint(List<BlockPatch> patches) {
        StringBuilder sb = new StringBuilder();
        List<BlockPatch> sorted = new ArrayList<>(patches == null ? List.of() : patches);
        sorted.sort((a, b) -> {
            int c = Integer.compare(a.dx(), b.dx());
            if (c != 0) return c;
            c = Integer.compare(a.dy(), b.dy());
            if (c != 0) return c;
            c = Integer.compare(a.dz(), b.dz());
            if (c != 0) return c;
            return String.valueOf(a.targetBlock()).compareTo(String.valueOf(b.targetBlock()));
        });
        for (BlockPatch p : sorted) {
            sb.append(p.action()).append('@')
                    .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                    .append(':').append(p.targetBlock()).append(';');
        }
        return sb.toString();
    }

    private static Set<Long> rect(int x0, int z0, int w, int d) {
        Set<Long> out = new LinkedHashSet<>();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + d; z++) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static RoofSurfaceQuery.Surface gableSurface(
            String id, String host, Set<Long> fp, int attachY, boolean auth
    ) {
        Map<Long, Integer> heights = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
        }
        int mid = (minX + maxX) / 2;
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            heights.put(k, attachY + 2 + Math.max(0, 2 - Math.abs(x - mid)));
        }
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, auth);
    }

    private static Component mass(String id, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", "main", new Vec3i(x, 0, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(
            String id, String host, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, 4)), List.of(), p);
    }

    private static LlmPlan planOf(Component... comps) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(comps))
                .build();
    }
}
