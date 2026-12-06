package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

/**
 * Phase 02.4.3-C.2 Task 0 — Production Two-Stage Topology Binding & Continuity Closure tests.
 * Reads REAL production topology from ComponentPlanCompiler (never manual extract+bind).
 */
class RoofTopologyClosureC2Task0Test {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    /** Task 0.1 + 0.6: Real second taller host clips the roof; Stage 2 production binding reflects occlusion/clipping. */
    @Test void productionTwoStageBindingReflectsRealForeignHostClipping_Task01() {
        var mainMass = body(15, 11, Map.of());
        var mainRoof = designed("hip", 15, 11, Map.of("roof_height", 6, "overhang", 1), List.of());
        // Taller foreign host adjacent to mainMass (x in [15..22]), clipping mainRoof's east overhang (x=15).
        var neighbor = new Component("MASS_MAIN", "main", new Vec3i(15, 0, -1), new Dimensions(8, 13, 14),
                List.of(), Map.of("component_id", "neighbor_tower", "wall_block", "minecraft:cobblestone",
                "floor_block", "minecraft:oak_planks", "roof_type", "none", "suppress_windows", true,
                "suppress_doors", true, "compiler_suppressed_roof", true, "hollow", true, "anchor_mode", "min_corner"));
        var res = compile(plan(new Vec3i(0, 0, 0), mainMass, neighbor, mainRoof));
        assertFalse(res.isEmpty());

        var prodTopo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(prodTopo, "production pipeline must publish final-bound topology");
        assertEquals(RoofTopology.TopologyStatus.BOUND_FINAL, RoofCompositionAudit.lastTopologyStatus("roof"));

        var eaveNE = prodTopo.vertices().stream().filter(v -> "eave_ne".equals(v.id())).findFirst().orElseThrow();
        var eaveNW = prodTopo.vertices().stream().filter(v -> "eave_nw".equals(v.id())).findFirst().orElseThrow();
        assertTrue(eaveNW.binding().isAttachable(), "unoccluded west eave corner must be attachable");
        assertFalse(eaveNE.binding().isAttachable(),
                "east eave corner clipped/occluded by neighbor_tower must NOT be attachable in final production topology; actual=" + eaveNE.binding());
    }

    /** Task 0.1: Non-zero Slot anchor translates Stage 1 local topology into exact plan/world coordinates before Stage 2 bind. */
    @Test void productionBindingTranslatesNonZeroSlotOffsetIntoPlanSpace_Task01() {
        var res = compile(plan(new Vec3i(20, 5, -10), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0), List.of())));
        assertFalse(res.isEmpty());
        var prodTopo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(prodTopo);
        assertEquals(9, prodTopo.baseY(), "baseY(4) + slotOffsetY(5) = 9");
        var ridgeEnd = prodTopo.verticesOfKind(RoofTopology.VertexKind.RIDGE_END).getFirst();
        assertEquals(27.0, ridgeEnd.designPosition().x(), 1e-6, "center X(7) + slotOffsetX(20) = 27.0");
        assertEquals(-10.0, ridgeEnd.designPosition().z(), 1e-6, "start Z(0) + slotOffsetZ(-10) = -10.0");
        assertTrue(ridgeEnd.binding().isAttachable());
        assertEquals(27, ridgeEnd.binding().supportBlockPos().getX());
        assertEquals(-10, ridgeEnd.binding().supportBlockPos().getZ());
    }

    /** Task 0.2: Unified RoofPitchGeometry.halfRun contract matches production roof sampling on even-span roofs. */
    @Test void unifiedHalfRunContractMatchesProductionEvenSpanGable_Task02() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 12, Map.of()),
                designed("gable", 16, 12, Map.of("roof_height", 8, "ridge_axis", "z", "overhang", 0), List.of())));
        assertFalse(res.isEmpty());
        // Width=16 -> halfRun=7. At x=6, normalizedRunProgress=6/7 -> rise=6.0; at x=7, progress=1.0 -> rise=7.0!
        assertEquals(6.0 / 7.0, RoofTopologyExtractor.normalizedRunProgress(6.0, 16), 1e-6);
        assertEquals(1.0, RoofTopologyExtractor.normalizedRunProgress(7.0, 16), 1e-6);
        assertEquals(1.0, RoofTopologyExtractor.normalizedRunProgress(7.5, 16), 1e-6);
        var prodTopo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(prodTopo);
        assertEquals(11.0, prodTopo.designedPeakY(), 1e-6);
    }

    /** Task 0.3: Multi-cell 2x2 support region on even-span PYRAMID + local stairs lower/upper half top surface. */
    @Test void multiCellSupportRegionAndStairsLocalVoxelShapeTopY_Task03() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 16, Map.of()),
                designed("pyramid", 16, 16, Map.of("roof_height", 8, "overhang", 0), List.of())));
        assertFalse(res.isEmpty());
        var prodTopo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(prodTopo);
        var apex = prodTopo.centralApex().orElseThrow();
        assertTrue(apex.binding().isAttachable());
        assertEquals(4, apex.binding().supportCells().size(), "even 16x16 pyramid must retain ALL 4 cells of 2x2 center plateau");
        assertEquals(4.0, apex.binding().supportArea(), 1e-6);

        // Local VoxelShape height on oak_stairs[facing=east,half=bottom,shape=straight]:
        // West half (localX=0.25) is lower step (top=0.5); East half (localX=0.75) is upper step (top=1.0).
        var stairsState = BlockPatchTargetResolver.resolve(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight]"));
        assertNotNull(stairsState);
        assertEquals(4.5, RoofTopologyExtractor.localVoxelShapeTopY(stairsState, 4, 0.25, 0.5), 1e-4,
                "stairs lower half must report local top Y = 4.5, not whole-block maxY = 5.0");
        assertEquals(5.0, RoofTopologyExtractor.localVoxelShapeTopY(stairsState, 4, 0.75, 0.5), 1e-4,
                "stairs upper half must report local top Y = 5.0");
    }

    /** Task 0.4: Double-eave rectangular roofs are explicitly gated out of single-layer topology extraction. */
    @Test void doubleEaveRoofIsExplicitlyGatedOutOfSingleLayerTopology_Task04() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 8, "overhang", 1, "eave_tiers", 2), List.of("double_eave"))));
        assertFalse(res.isEmpty());
        assertNull(RoofCompositionAudit.lastTopology("roof"),
                "double-eave roof must NEVER produce a misleading single-layer topology");
        assertEquals(RoofTopology.TopologyStatus.UNSUPPORTED_DOUBLE_EAVE,
                RoofCompositionAudit.lastTopologyStatus("roof"));
    }

    /** Task 0.5: Equal-Y explicit bottom/top slab thin-shell zero-area gap rejected; composedColumnConnected rejects 1-block slab air gap & foreign roof. */
    @Test void equalYSlabThinShellGapAndComposedOwnershipAndAirGapRejected_Task05() {
        // 1. Explicit oak_slab + half_block + roof_thickness=1 + roof_seam_fill=false produces equal-Y bottom/top slab zero-area seam -> rejected!
        rejected(body(15, 11, Map.of()), designed("gable", 15, 11, Map.of(
                "roof_height", 5, "ridge_axis", "z", "roof_block", "minecraft:oak_slab",
                "roof_voxel_resolution", "half_block", "roof_thickness", 1, "roof_seam_fill", false), List.of()),
                "E_ROOF_THICKNESS_UNSUPPORTED");

        // 2. composedColumnConnected rejects bottom slab at Y=4 [4.0,4.5] next to top slab at Y=5 [5.5,6.0] (1-block vertical air gap!).
        var colA = new BlockPos(0, 0, 0);
        var colB = new BlockPos(1, 0, 0);
        var airGapPair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=bottom]"),
                new BlockPatch(BlockPatch.PLACE, 1, 5, 0, "minecraft:oak_slab[type=top]"));
        var roofA = new Component("ROOF", "s", new Vec3i(0, 4, 0), new Dimensions(5, 5, 3), List.of(), Map.of("component_id", "roof_a", "host_id", "host_a"));
        var occ = new PatchOccupancyIndex();
        occ.commit(roofA, airGapPair);
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(airGapPair, colA, colB, 4, occ, "roof_a", "host_a"),
                "bottom slab at Y=4 next to top slab at Y=5 has a 1-block vertical air gap and must fail");

        // 3. Unrelated foreign ROOF (not same host, not composed sibling) must NOT bridge composedColumnConnected!
        var foreignRoof = new Component("ROOF", "s", new Vec3i(1, 4, 0), new Dimensions(5, 5, 3), List.of(), Map.of("component_id", "unrelated_roof", "host_id", "unrelated_host"));
        var fullPair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:stone_bricks"));
        var foreignOcc = new PatchOccupancyIndex();
        foreignOcc.commit(roofA, List.of(fullPair.get(0)));
        foreignOcc.commit(foreignRoof, List.of(fullPair.get(1)));
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(fullPair, colA, colB, 4, foreignOcc, "roof_a", "host_a"),
                "unrelated foreign ROOF outside composed group must not bridge seam");
    }
}
