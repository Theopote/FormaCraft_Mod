package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

class RoofVoxelFidelityB31Test {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    /** Task 1 — Minimal counterexample: baseY=4, monotonic rise 0, 0.5, 1.0, 1.5, 2.0 => physical tops 5.0, 5.5, 6.0, 6.5, 7.0. */
    @Test void halfBlockPhysicalTopSurfaceIsStrictlyMonotonic_Task1() {
        double[] rises = {0.0, 0.5, 1.0, 1.5, 2.0};
        var field = RoofSurfaceField.sample(5, 1, 4, 3, (x, z) -> true,
                (x, z) -> rises[x], RoofCornerLift.BoundField.ZERO);
        var family = RoofSurfaceVoxelizer.MaterialFamily.resolve(
                "minecraft:oak_planks", "minecraft:oak_planks",
                RoofSurfaceVoxelizer.FormAuthority.FAMILY_FLEXIBLE, null);
        double[] expectedTops = {5.0, 5.5, 6.0, 6.5, 7.0};
        double prevTop = -1.0;
        for (int x = 0; x < 5; x++) {
            var dec = RoofSurfaceVoxelizer.decide(field, x, 0, family, RoofSurfaceVoxelizer.Resolution.HALF_BLOCK);
            var patch = new BlockPatch(BlockPatch.PLACE, x, 4 + dec.rise(), 0, dec.blockState());
            var state = BlockPatchTargetResolver.resolve(patch);
            assertNotNull(state);
            double actualTop = patch.dy() + state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBox().maxY;
            assertEquals(expectedTops[x], actualTop, 1e-6, "column x=" + x + " block=" + dec.blockState());
            assertTrue(actualTop >= prevTop, "physical top surface must never drop on a monotonic roof");
            prevTop = actualTop;
        }

        // Production shallow curved GABLE: real Minecraft VoxelShape MAE of half_block strictly beats integer!
        var intParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z",
                "roof_slope_profile", "power", "roof_profile_exponent", 2.0, "roof_voxel_resolution", "integer");
        var halfParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z",
                "roof_slope_profile", "power", "roof_profile_exponent", 2.0, "roof_voxel_resolution", "half_block");
        var intRes = compile(plan(new Vec3i(0, 0, 0), body(33, 15, Map.of()), designed("gable", 33, 15, intParams, List.of())));
        var halfRes = compile(plan(new Vec3i(0, 0, 0), body(33, 15, Map.of()), designed("gable", 33, 15, halfParams, List.of())));
        var prof = RoofProfile.parse(RoofGeometryContract.parameters(halfParams));
        var prodField = RoofSurfaceField.sample(33, 15, 4, 6, (x, z) -> true,
                (x, z) -> prof.evaluate(Math.min(x, 32 - x) / 16.0) * 5.0, RoofCornerLift.BoundField.ZERO);
        double intVoxelMAE = RoofSurfaceVoxelizer.actualVoxelShapeSurfaceMAE(prodField, 0, 0, finalRoof(intRes, "roof"));
        double halfVoxelMAE = RoofSurfaceVoxelizer.actualVoxelShapeSurfaceMAE(prodField, 0, 0, finalRoof(halfRes, "roof"));
        assertTrue(halfVoxelMAE < intVoxelMAE,
                "actual VoxelShape MAE of half_block (" + halfVoxelMAE + ") must beat integer (" + intVoxelMAE + ")");
    }

    /** Task 2 — Non-rectangular HIP/PYRAMID (L-shape, courtyard, hexagon) reject half_block with E_ROOF_PARAMETER_UNSUPPORTED. */
    @Test void unsupportedDomainsRejectHalfBlockInsteadOfSilentIntegerFallback_Task2() {
        var lShape = Map.<String, Object>of("plan_type", "l_shape", "l_cut", 6, "l_corner", "NE");
        var lParams = new HashMap<String, Object>(lShape);
        lParams.putAll(Map.of("roof_height", 7, "overhang", 1, "roof_voxel_resolution", "half_block"));
        rejected(body(21, 16, lShape), designed("hip", 21, 16, lParams, List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        var courtRoof = roof("hip", 1);
        courtRoof.params().put("roof_voxel_resolution", "half_block");
        rejected(mass(true), courtRoof, "E_ROOF_PARAMETER_UNSUPPORTED");

        var hexParams = Map.<String, Object>of("plan_type", "hexagon", "roof_height", 7, "overhang", 1,
                "roof_voxel_resolution", "half_block");
        rejected(body(15, 15, Map.of("plan_type", "hexagon")), designed("pyramid", 15, 15, hexParams, List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        // Even non-authored (TECHNICAL_DEFAULT) half_block on unsupported domain is rejected.
        var techDefault = new HashMap<String, Object>(hexParams);
        techDefault.put("design_sources", Map.of("roof_voxel_resolution", "TECHNICAL_DEFAULT"));
        rejected(body(15, 15, Map.of("plan_type", "hexagon")), designed("pyramid", 15, 15, techDefault, List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");
    }

    /** Task 3 — Explicit block form authority preserves explicit stairs, slab, USER_EXPLICIT full block, and locked BlockState. */
    @Test void explicitMaterialAndBlockFormAuthorityIsPreserved_Task3() {
        // 1. Explicit slab stays slab (never rewritten to oak_planks).
        var slabParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z",
                "roof_block", "minecraft:oak_slab", "roof_voxel_resolution", "half_block");
        var slabRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, slabParams, List.of())));
        var slabPatches = finalRoof(slabRes, "roof");
        assertTrue(slabPatches.stream().anyMatch(b -> b.targetBlock().startsWith("minecraft:oak_slab[")),
                "explicit oak_slab must emit oak_slab states");

        // 2. USER_EXPLICIT full block stays full block in integer mode (never converted to stairs or slabs).
        var fullParams = Map.<String, Object>of("roof_height", 6, "overhang", 1,
                "roof_block", "minecraft:oak_planks", "roof_voxel_resolution", "integer",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT"));
        var fullRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("hip", 15, 11, fullParams, List.of())));
        var fullPatches = finalRoof(fullRes, "roof");
        var distinctFull = fullPatches.stream().map(BlockPatch::targetBlock).distinct().toList();
        assertTrue(fullPatches.stream().noneMatch(b -> b.targetBlock().contains("stairs") || b.targetBlock().contains("slab")),
                "USER_EXPLICIT oak_planks must never be converted to stairs/slabs; actual=" + distinctFull);
        assertTrue(fullPatches.stream().anyMatch(b -> b.targetBlock().equals("minecraft:oak_planks")),
                "USER_EXPLICIT oak_planks must be emitted; actual=" + distinctFull);

        // 3. Locked BlockState with [...] properties preserved verbatim in integer mode.
        var lockedParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z",
                "roof_block", "minecraft:oak_stairs[facing=north,half=top]", "roof_voxel_resolution", "integer");
        var lockedRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, lockedParams, List.of())));
        var lockedPatches = finalRoof(lockedRes, "roof");
        assertTrue(lockedPatches.stream().anyMatch(b -> b.targetBlock().equals("minecraft:oak_stairs[facing=north,half=top]")),
                "locked BlockState properties must be preserved verbatim");
    }

    /** Task 4 — Real VoxelShape face-contact audit distinguishes edge-only contact from positive-area face contact. */
    @Test void voxelShapeContactDistinguishesEdgeOnlyFromPositiveAreaFaceContact_Task4() {
        // Counterexample: top slab [0.5, 1.0] next to bottom slab [0.0, 0.5] at same Y -> 0 overlap area!
        var edgeOnlyPatches = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=top]"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:oak_slab[type=bottom]")
        );
        var edgeReport = RoofSurfaceContinuityAudit.inspectVoxelShapes(edgeOnlyPatches);
        assertEquals(1, edgeReport.adjacentPairs());
        assertEquals(0, edgeReport.positiveAreaFaceContacts(), "top slab next to bottom slab has zero positive face area");
        assertEquals(1, edgeReport.edgeOnlyContacts());
        assertEquals(0, edgeReport.emptyCollisionShapes());

        // Positive case: bottom slab next to bottom slab -> 0.5 overlap area!
        var solidContactPatches = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:oak_slab[type=bottom]"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:oak_slab[type=bottom]")
        );
        var contactReport = RoofSurfaceContinuityAudit.inspectVoxelShapes(solidContactPatches);
        assertEquals(1, contactReport.adjacentPairs());
        assertEquals(1, contactReport.positiveAreaFaceContacts());
        assertEquals(0, contactReport.edgeOnlyContacts());
    }

    /** Task 5 — roof_seam_fill participates in DESIGN_PARAMETERS provenance arbitration and structured fault propagation. */
    @Test void roofSeamFillParticipatesInDesignAuthorityAndStructuredFaults_Task5() {
        assertTrue(RoofGeometryContract.DESIGN_PARAMETERS.contains("roof_seam_fill"));
        assertEquals(RoofGeometryContract.ParameterSupport.CONDITIONAL,
                RoofGeometryContract.parameterSupport(RoofTypeKind.HIP, "roof_seam_fill"));
        assertEquals(RoofGeometryContract.ParameterSupport.UNSUPPORTED,
                RoofGeometryContract.parameterSupport(RoofTypeKind.CONE, "roof_seam_fill"));

        // Host USER_EXPLICIT roof_seam_fill=false MUST NOT be overridden by local TECHNICAL_DEFAULT true.
        var host = Map.<String, Object>of("roof_seam_fill", false,
                "design_sources", Map.of("roof_seam_fill", "USER_EXPLICIT"));
        var local = Map.<String, Object>of("roof_seam_fill", true,
                "design_sources", Map.of("roof_seam_fill", "TECHNICAL_DEFAULT"));
        var merged = RoofGeometryContract.mergeParameters(host, local);
        assertEquals(false, merged.get("roof_seam_fill"));

        // Structured ParameterFault propagates through GenerationHub with component_id & host_id.
        var thinRoof = designed("hip", 17, 15, Map.of("roof_height", 10, "overhang", 2, "roof_thickness", 1,
                "corner_lift", 6, "corner_lift_extent", 0.3, "corner_lift_exponent", 2.0), List.of());
        var routed = com.formacraft.server.generation.GenerationHub.generateComponentResult(
                new SemanticComponent("ROOF", null, thinRoof, null, null, null), null, BlockPos.ORIGIN);
        assertFalse(routed.commitAllowed());
        var gap = routed.diagnostics().getFirst().capabilityGap();
        assertNotNull(gap);
        assertEquals("E_ROOF_THICKNESS_UNSUPPORTED", gap.code());
        assertEquals("roof", gap.details().get("component_id"));
        assertEquals("mass", gap.details().get("host_id"));
    }

    /** Task 6 — inspectAll collects every break (never hides distant breaks) and requires PYRAMID core coverage. */
    @Test void continuityAuditCollectsAllBreaksAndChecksPyramidCoreCoverage_Task6() {
        var pyr = designed("pyramid", 5, 5, Map.of("roof_height", 4), List.of());
        var sem = new SemanticComponent("ROOF", null, pyr, null, null, null);
        // Missing center column (2, 2) + disconnected column (0, 0) at y=10 vs neighbor (1, 0) at y=4.
        List<BlockPatch> broken = new ArrayList<>();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                if (x == 2 && z == 2) continue; // missing PYRAMID core column
                int y = (x == 0 && z == 0) ? 10 : 4; // disconnected break
                broken.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_planks"));
            }
        }
        var findings = RoofSurfaceContinuityAudit.inspectAll(sem, broken, broken, BlockPos.ORIGIN, Set.of());
        assertTrue(findings.stream().anyMatch(f -> "missing_column".equals(f.reason())),
                "PYRAMID missing core column must be detected");
        assertTrue(findings.stream().anyMatch(f -> "disconnected_slope_rows".equals(f.reason())),
                "distant disconnected slope break must ALSO be reported alongside other findings");

        // Composed bridge verification (C.0 Task 0.3): requires verified PatchOccupancyIndex ownership + VoxelShape contact.
        var occ = new PatchOccupancyIndex();
        occ.commit(sem.source(), broken);
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(
                broken, new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), 4, occ, "roof", "mass"));
        var bridged = new ArrayList<>(broken);
        var bridgePatches = new ArrayList<BlockPatch>();
        // C.2.1 Task 6: true face-connected bridge from (0,10,0) down to (1,4,0) requires y=4..9 so (0,4,0) shares a face with (1,4,0).
        for (int y = 4; y <= 9; y++) {
            var bp = new BlockPatch(BlockPatch.PLACE, 0, y, 0, "minecraft:oak_planks");
            bridged.add(bp);
            bridgePatches.add(bp);
        }
        occ.commit(sem.source(), bridgePatches);
        assertTrue(RoofSurfaceContinuityAudit.composedColumnConnected(
                bridged, new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), 4, occ, "roof", "mass"));
        assertTrue(RoofSurfaceContinuityAudit.composedColumnConnected(
                bridged, new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), 4, occ, "roof", "mass", 4));
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(
                bridged, new BlockPos(0, 0, 0), new BlockPos(1, 0, 0), 4, occ, "roof", "mass", 5));
    }

    /** Task 7 — Production RoofCompositionAudit.lastExecutionEnvelope delivers real continuousMaxY from RoofSurfaceField. */
    @Test void productionPipelineDeliversRealExecutionEnvelopeFacts_Task7() {
        var p = Map.<String, Object>of("roof_height", 3, "overhang", 1, "roof_slope_profile", "linear",
                "corner_lift", 10, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 15, Map.of()), designed("hip", 19, 15, p, List.of())));
        assertFalse(res.isEmpty());
        var prodEnvelope = RoofCompositionAudit.lastExecutionEnvelope("roof");
        assertNotNull(prodEnvelope, "production execution must record real RoofSurfaceField envelope facts");
        assertEquals(3, prodEnvelope.baseRoofHeight());
        assertEquals(14.0, prodEnvelope.continuousMaxY(), 1e-6);
        assertEquals(14, prodEnvelope.preClipVoxelMaxY());
        var surface = RoofCompositionAudit.lastFinalState().surfaces().stream()
                .filter(s -> s.roofId().equals("roof")).findFirst().orElseThrow();
        var metrics = surface.envelopeMetrics(prodEnvelope.continuousMaxY());
        assertEquals(6, metrics.designedRidgeY());
        assertEquals(14, metrics.finalOccupiedMaxY());
    }
}
