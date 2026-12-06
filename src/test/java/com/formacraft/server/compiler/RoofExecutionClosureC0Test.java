package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

/**
 * Phase 02.4.3-C.0 — Roof Execution Closure tests (Tasks 0.1–0.5).
 */
class RoofExecutionClosureC0Test {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    /** Extract the top surface block per (x, z) column, distinguishing surface cells from downward fill/seam cells. */
    private static Map<Long, BlockPatch> topSurfaceByXz(List<BlockPatch> patches) {
        Map<Long, BlockPatch> tops = new HashMap<>();
        for (BlockPatch p : patches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            long k = MassBooleanComposition.pack2(p.dx(), p.dz());
            BlockPatch cur = tops.get(k);
            if (cur == null || p.dy() > cur.dy()) tops.put(k, p);
        }
        return tops;
    }

    /** Task 0.1 — 100% of surface cells honor EXPLICIT_STAIRS, EXPLICIT_SLAB, EXPLICIT_FULL, LOCKED_BLOCKSTATE; conflicts with half_block fail explicitly. */
    @Test void explicitFormAuthorityEnforcedOnAllSurfaceCellsAndConflictsWithHalfBlock_Task01() {
        // 1. USER_EXPLICIT EXPLICIT_STAIRS on GABLE, HIP (with corner lift + unlifted zones), and PYRAMID:
        //    EVERY surface cell (including ridge, plateau, apex, unlifted slope) must stay minecraft:oak_stairs!
        var userRoofSrc = Map.of("roof_block", "USER_EXPLICIT");
        var stairsGable = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z",
                        "roof_block", "minecraft:oak_stairs", "design_sources", userRoofSrc), List.of())));
        var gableTops = topSurfaceByXz(finalRoof(stairsGable, "roof"));
        assertFalse(gableTops.isEmpty());
        assertTrue(gableTops.values().stream().allMatch(b -> b.targetBlock().startsWith("minecraft:oak_stairs[")),
                "ALL gable surface blocks must preserve EXPLICIT_STAIRS; bad=" + gableTops.values().stream()
                        .map(BlockPatch::targetBlock).filter(s -> !s.startsWith("minecraft:oak_stairs[")).distinct().toList());

        var stairsHip = compile(plan(new Vec3i(0, 0, 0), body(17, 13, Map.of()),
                designed("hip", 17, 13, Map.of("roof_height", 6, "overhang", 1,
                        "roof_block", "minecraft:oak_stairs", "design_sources", userRoofSrc,
                        "corner_lift", 2.0, "corner_lift_extent", 0.35), List.of())));
        var hipTops = topSurfaceByXz(finalRoof(stairsHip, "roof"));
        assertFalse(hipTops.isEmpty());
        assertTrue(hipTops.values().stream().allMatch(b -> b.targetBlock().startsWith("minecraft:oak_stairs[")),
                "ALL hip surface blocks (lifted + unlifted + ridge) must preserve EXPLICIT_STAIRS; bad=" + hipTops.values().stream()
                        .map(BlockPatch::targetBlock).filter(s -> !s.startsWith("minecraft:oak_stairs[")).distinct().toList());

        var stairsPyr = compile(plan(new Vec3i(0, 0, 0), body(13, 13, Map.of()),
                designed("pyramid", 13, 13, Map.of("roof_height", 6, "overhang", 1,
                        "roof_block", "minecraft:oak_stairs", "design_sources", userRoofSrc), List.of())));
        var pyrTops = topSurfaceByXz(finalRoof(stairsPyr, "roof"));
        assertFalse(pyrTops.isEmpty());
        assertTrue(pyrTops.values().stream().allMatch(b -> b.targetBlock().startsWith("minecraft:oak_stairs[")),
                "ALL pyramid surface blocks (including apex) must preserve EXPLICIT_STAIRS");

        // 2. EXPLICIT_SLAB on half_block HIP: ALL surface blocks remain minecraft:oak_slab[...].
        var slabHip = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 5, "overhang", 1, "roof_block", "minecraft:oak_slab",
                        "roof_voxel_resolution", "half_block"), List.of())));
        var slabTops = topSurfaceByXz(finalRoof(slabHip, "roof"));
        assertFalse(slabTops.isEmpty());
        assertTrue(slabTops.values().stream().allMatch(b -> b.targetBlock().startsWith("minecraft:oak_slab[")),
                "ALL surface blocks must remain explicit oak_slab");

        // 3. LOCKED_BLOCKSTATE on integer HIP: ALL surface blocks keep exact verbatim properties.
        String locked = "minecraft:oak_stairs[facing=north,half=top]";
        var lockedHip = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 5, "overhang", 1, "roof_block", locked), List.of())));
        var lockedTops = topSurfaceByXz(finalRoof(lockedHip, "roof"));
        assertFalse(lockedTops.isEmpty());
        assertTrue(lockedTops.values().stream().allMatch(b -> locked.equals(b.targetBlock())),
                "ALL surface blocks must preserve LOCKED_BLOCKSTATE verbatim");

        // 4. Form vs half_block conflicts MUST fail explicitly (never silently drop either!).
        rejected(body(15, 11, Map.of()), designed("hip", 15, 11, Map.of(
                "roof_height", 5, "overhang", 1, "roof_block", "minecraft:oak_planks",
                "roof_voxel_resolution", "half_block",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT")), List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        rejected(body(15, 11, Map.of()), designed("gable", 15, 11, Map.of(
                "roof_height", 5, "ridge_axis", "z", "roof_block", "minecraft:oak_stairs",
                "design_sources", userRoofSrc,
                "roof_voxel_resolution", "half_block"), List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        rejected(body(15, 11, Map.of()), designed("gable", 15, 11, Map.of(
                "roof_height", 5, "ridge_axis", "z", "roof_block", locked,
                "roof_voxel_resolution", "half_block"), List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");
    }

    /** Task 0.2 — Half-block + roof_thickness=1 + roof_seam_fill=false rejects zero-area physical seam; roof_seam_fill=true bridges cleanly; VoxelShape audit distinguishes contact types. */
    @Test void physicalHalfBlockThinShellSeamRejectedAndVoxelShapeAuditSeparatesContactTypes_Task02() {
        // Minimal counterexample: shallow half_block GABLE (max integer step == 1) with roof_thickness=1, roof_seam_fill=false.
        // Left full block at Y=4, right bottom slab at Y=5 -> integer step=1 <= thickness=1, yet sharedFaceArea == 0!
        var strictThinHalf = Map.<String, Object>of(
                "roof_height", 4, "ridge_axis", "z",
                "roof_voxel_resolution", "half_block",
                "roof_thickness", 1, "roof_seam_fill", false);
        rejected(body(17, 11, Map.of()), designed("gable", 17, 11, strictThinHalf, List.of()), "E_ROOF_THICKNESS_UNSUPPORTED");

        // Authorizing roof_seam_fill=true bridges the zero-area seam into a single physically face-connected shell.
        var bridgedThinHalf = Map.<String, Object>of(
                "roof_height", 4, "ridge_axis", "z",
                "roof_voxel_resolution", "half_block",
                "roof_thickness", 1, "roof_seam_fill", true);
        var bridgedRes = compile(plan(new Vec3i(0, 0, 0), body(17, 11, Map.of()),
                designed("gable", 17, 11, bridgedThinHalf, List.of())));
        var bridgedReport = RoofSurfaceContinuityAudit.inspectVoxelShapes(finalRoof(bridgedRes, "roof"));
        assertTrue(bridgedReport.positiveAreaFaceContacts() > 0);
        assertEquals(1, bridgedReport.physicalFaceComponents(),
                "bridged half_block roof must form 1 positive-area face-connected component");

        // Direct VoxelShapeReport distinction: positive-area vs edge-only vs completely separated.
        var edgeOnly = RoofSurfaceContinuityAudit.inspectVoxelShapes(List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=top]"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:oak_slab[type=bottom]")));
        assertEquals(0, edgeOnly.positiveAreaFaceContacts());
        assertEquals(1, edgeOnly.edgeOnlyContacts());
        assertEquals(0, edgeOnly.separatedAdjacentPairs());
        assertEquals(1, edgeOnly.sixNeighborComponents());
        assertEquals(2, edgeOnly.physicalFaceComponents());

        var separated = RoofSurfaceContinuityAudit.inspectVoxelShapes(List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=bottom]"),
                new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:oak_slab[type=top]")));
        assertEquals(0, separated.positiveAreaFaceContacts());
        assertEquals(0, separated.edgeOnlyContacts());
        assertEquals(1, separated.separatedAdjacentPairs());
        assertEquals(1, separated.sixNeighborComponents());
        assertEquals(2, separated.physicalFaceComponents());
    }

    /** Task 0.3 — composedColumnConnected requires authorized ownership (rejects null/decor/entrance) and real VoxelShape contact. */
    @Test void composedColumnConnectedRejectsMissingOwnershipDecorAndZeroAreaSlabs_Task03() {
        var colA = new BlockPos(0, 0, 0);
        var colB = new BlockPos(1, 0, 0);
        var fullPair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:stone_bricks"));

        // 1. Missing ownership index -> false.
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(fullPair, colA, colB, 4, null, "roof_a", "host_a"));

        // 2. Unrelated DECOR_DETAIL bridging block -> false.
        var decorOcc = new PatchOccupancyIndex();
        var roofComp = new Component("ROOF", "s", new Vec3i(0, 4, 0), new Dimensions(5, 3, 5), List.of(), Map.of("component_id", "roof_a", "host_id", "host_a"));
        var decorComp = new Component("DECOR_DETAIL", "s", new Vec3i(1, 4, 0), new Dimensions(1, 1, 1), List.of(), Map.of("component_id", "decor_1"));
        decorOcc.commit(roofComp, List.of(fullPair.get(0)));
        decorOcc.commit(decorComp, List.of(fullPair.get(1)));
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(fullPair, colA, colB, 4, decorOcc, "roof_a", "host_a"),
                "DECOR_DETAIL must never act as a composed roof continuity bridge");

        // 3. Authorized ROOF sibling blocks with zero-area top-slab vs bottom-slab at same Y -> false.
        var slabPair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=top]"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:oak_slab[type=bottom]"));
        var slabOcc = new PatchOccupancyIndex();
        var roofB = new Component("ROOF", "s", new Vec3i(1, 4, 0), new Dimensions(5, 3, 5), List.of(), Map.of("component_id", "roof_b", "host_id", "host_b"));
        slabOcc.commit(roofComp, List.of(slabPair.get(0)));
        slabOcc.commit(roofB, List.of(slabPair.get(1)));
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(slabPair, colA, colB, 4, slabOcc, "roof_a", "host_a"),
                "zero-area top/bottom slab pair at same Y must not pass composedColumnConnected");

        // 4. Authorized composed-sibling ROOF blocks with positive face contact -> true.
        RoofCompositionAudit.record(new RoofCompositionAudit.FlushRecord(
                "g_test", RoofCompositionPlanner.Outcome.COMPOSED,
                RoofCompositionTrim.Topology.L, List.of("roof_a", "roof_b"), 2, "test_composed"));
        var goodOcc = new PatchOccupancyIndex();
        goodOcc.commit(roofComp, List.of(fullPair.get(0)));
        goodOcc.commit(roofB, List.of(fullPair.get(1)));
        assertTrue(RoofSurfaceContinuityAudit.composedColumnConnected(fullPair, colA, colB, 4, goodOcc, "roof_a", "host_a"));
    }

    /** Task 0.4 — Expected domain D_expected = D_roof - D_authorized_exclusions passes legitimate cutouts while rejecting real interior/center/eave holes. */
    @Test void maskedRoofCoverageDistinguishesLegitimateCutoutFromRealHoles_Task04() {
        var hipComp = new Component("ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(9, 9, 5),
                List.of(), Map.of("component_id", "r_mask", "roof_type", "hip", "roof_height", 5));
        var hipSem = new SemanticComponent("ROOF", null, hipComp, null, null, null);

        // 1. L-shape legitimate cutout (NE 4x4 removed from D_expected): 0 findings!
        Set<Long> lExpected = new HashSet<>();
        List<BlockPatch> lPatches = new ArrayList<>();
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                if (x >= 5 && z < 4) continue; // legitimate L-cutout
                lExpected.add(MassBooleanComposition.pack2(x, z));
                lPatches.add(new BlockPatch(BlockPatch.PLACE, x, 4, z, "minecraft:stone_bricks"));
            }
        }
        assertTrue(RoofSurfaceContinuityAudit.inspectAll(hipSem, lPatches, lPatches, BlockPos.ORIGIN, Set.of(), lExpected).isEmpty(),
                "legitimate L-shape cutout outside D_expected must pass");

        // 2. Courtyard legitimate opening (3x3 center removed from D_expected): 0 findings!
        Set<Long> courtExpected = new HashSet<>();
        List<BlockPatch> courtPatches = new ArrayList<>();
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                if (x >= 3 && x <= 5 && z >= 3 && z <= 5) continue;
                courtExpected.add(MassBooleanComposition.pack2(x, z));
                courtPatches.add(new BlockPatch(BlockPatch.PLACE, x, 4, z, "minecraft:stone_bricks"));
            }
        }
        assertTrue(RoofSurfaceContinuityAudit.inspectAll(hipSem, courtPatches, courtPatches, BlockPos.ORIGIN, Set.of(), courtExpected).isEmpty(),
                "legitimate courtyard opening outside D_expected must pass");

        // 3. Legitimate host occlusion (column (2,2) in occluded): 0 findings!
        List<BlockPatch> occPatches = lPatches.stream().filter(p -> !(p.dx() == 2 && p.dz() == 2)).toList();
        assertTrue(RoofSurfaceContinuityAudit.inspectAll(hipSem, occPatches, occPatches, BlockPos.ORIGIN,
                Set.of(new BlockPos(2, 0, 2)), lExpected).isEmpty(),
                "legitimate host-occluded column must pass");

        // 4 & 5. Legitimate L-cutout + real interior missing column (2, 6) simultaneously -> MUST report missing_column at (2, 6)!
        List<BlockPatch> holePatches = lPatches.stream().filter(p -> !(p.dx() == 2 && p.dz() == 6)).toList();
        var holeFindings = RoofSurfaceContinuityAudit.inspectAll(hipSem, holePatches, holePatches, BlockPos.ORIGIN, Set.of(), lExpected);
        assertTrue(holeFindings.stream().anyMatch(f -> "missing_column".equals(f.reason())
                && f.column().getX() == 2 && f.column().getZ() == 6),
                "real interior missing column inside D_expected must hard-fail even alongside legitimate L-cutout");

        // 6. Full rectangular PYRAMID center missing -> hard missing_column!
        var pyrComp = new Component("ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(9, 9, 5),
                List.of(), Map.of("component_id", "r_pyr", "roof_type", "pyramid", "roof_height", 5));
        var pyrSem = new SemanticComponent("ROOF", null, pyrComp, null, null, null);
        Set<Long> fullExpected = new HashSet<>();
        List<BlockPatch> pyrPatches = new ArrayList<>();
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                fullExpected.add(MassBooleanComposition.pack2(x, z));
                if (x == 4 && z == 4) continue; // center missing!
                pyrPatches.add(new BlockPatch(BlockPatch.PLACE, x, 4, z, "minecraft:stone_bricks"));
            }
        }
        var pyrFindings = RoofSurfaceContinuityAudit.inspectAll(pyrSem, pyrPatches, pyrPatches, BlockPos.ORIGIN, Set.of(), fullExpected);
        assertTrue(pyrFindings.stream().anyMatch(f -> "missing_column".equals(f.reason())
                && f.column().getX() == 4 && f.column().getZ() == 4),
                "full rectangular PYRAMID missing center must hard-fail");

        // 7. Real outer eave disconnected column -> hard disconnected_eave_rows!
        List<BlockPatch> badEave = new ArrayList<>(lPatches);
        badEave.add(new BlockPatch(BlockPatch.PLACE, -1, 4, 2, "minecraft:stone_bricks"));
        badEave.add(new BlockPatch(BlockPatch.PLACE, -1, 7, 3, "minecraft:stone_bricks")); // 3-block vertical break on outer eave!
        var eaveFindings = RoofSurfaceContinuityAudit.inspectAll(hipSem, lPatches, badEave, BlockPos.ORIGIN, Set.of(), lExpected);
        assertTrue(eaveFindings.stream().anyMatch(f -> "disconnected_eave_rows".equals(f.reason())),
                "real outer eave vertical discontinuity must hard-fail");
    }

    /** Task 0.5 — ExecutionEnvelope tracks actual half-block BlockPos max Y, physical VoxelShape top max Y, and final occupancy bounds. */
    @Test void executionEnvelopeReflectsActualHalfBlockBlockPosAndPhysicalTop_Task05() {
        // Use power profile on half_block HIP where peak is at baseY + 4 (physical top 9.0),
        // and also verify a lifted half_block cell where continuous max ends near .5 (e.g. lift=2.5 -> bottom slab at baseY+3, physical top baseY+3.5).
        var params = Map.<String, Object>of(
                "roof_height", 3, "overhang", 1,
                "roof_voxel_resolution", "half_block",
                "corner_lift", 2.5, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 13, Map.of()), designed("hip", 13, 13, params, List.of())));
        var env = RoofCompositionAudit.lastExecutionEnvelope("roof");
        assertNotNull(env, "production ExecutionEnvelope must be recorded");
        assertEquals(4, env.baseY());
        assertEquals(3, env.baseRoofHeight());
        assertEquals(6.0, env.designedRidgeY(), 1e-6);
        assertEquals(6.5, env.continuousMaxY(), 1e-6, "baseY(4) + corner_lift(2.5) = 6.5");
        // For continuous rise R=2.5 -> m=round(5.0)=5 (odd: k=2) -> bottom slab at baseY+2+1 = 7, physical top = 7.5!
        assertEquals(7, env.preClipBlockMaxY(), "actual half-block bottom slab sits at BlockPos Y=7, not integer round(2.5)=7/floor");
        assertEquals(7.5, env.preClipPhysicalTopMaxY(), 1e-6, "actual physical top surface of bottom slab at Y=7 is 7.5");
        assertEquals(4, env.finalOccupiedMinY());
        assertEquals(7, env.finalOccupiedMaxY());
    }
}
