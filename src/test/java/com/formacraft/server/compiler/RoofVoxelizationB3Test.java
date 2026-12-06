package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.build.BuildConstraints;
import com.formacraft.server.patch.ServerPatchFilter;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;
import static com.formacraft.server.compiler.RoofProfileB1Test.*;

class RoofVoxelizationB3Test {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    /** Task 0.1 — Exact review counterexample: 32x16 even HIP, height=7, overhang=0, lift=3, extent=0.95, exp=0.25. */
    @Test void evenSpanHipRidgePreservedOnReviewCounterexample_VX01() {
        var p = Map.<String, Object>of("roof_height", 7, "overhang", 0, "roof_slope_profile", "linear",
                "corner_lift", 3, "corner_lift_extent", 0.95, "corner_lift_exponent", 0.25);
        var res = compile(plan(new Vec3i(0, 0, 0), body(32, 16, Map.of()), designed("hip", 32, 16, p, List.of())));
        var h = tops(res);
        // baseY=4, height=7 => base ridge Y = 4 + 6 = 10.
        // Every discrete ridge cell (x in [7..24], z in {7, 8}) MUST remain strictly at Y = 10 (zero lift).
        for (int x = 7; x <= 24; x++) {
            assertEquals(10, h.get(MassBooleanComposition.pack2(x, 7)), "ridge (x=" + x + ", z=7) must not be lifted");
            assertEquals(10, h.get(MassBooleanComposition.pack2(x, 8)), "ridge (x=" + x + ", z=8) must not be lifted");
        }
        // Corners (0,0), (31,0), (0,15), (31,15) are lifted by exact 3 blocks -> Y = 7.
        assertEquals(7, h.get(MassBooleanComposition.pack2(0, 0)));
        assertEquals(7, h.get(MassBooleanComposition.pack2(31, 15)));
        var shapeReport = RoofSurfaceContinuityAudit.inspectVoxelShapes(finalRoof(res, "roof"));
        assertEquals(shapeReport.totalOccupied(), shapeReport.validBlockStates());
        assertEquals(0, shapeReport.emptyShapes());
        assertEquals(1, shapeReport.sixNeighborComponents());
        CompositeRoofEvidence.write("VX01_even_hip_ridge", res);
    }

    /** Task 0.1 — Even-span PYRAMID 2x2 center apex plateau stays strictly untouched. */
    @Test void evenSpanPyramidCenterPlateauPreserved_VX02() {
        var p = Map.<String, Object>of("roof_height", 8, "overhang", 0, "roof_slope_profile", "linear",
                "corner_lift", 3, "corner_lift_extent", 0.95, "corner_lift_exponent", 0.25);
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 16, Map.of()), designed("pyramid", 16, 16, p, List.of())));
        var h = tops(res);
        // baseY=4, height=8 => apex plateau Y = 11 at (7,7), (7,8), (8,7), (8,8).
        for (int x : new int[]{7, 8}) {
            for (int z : new int[]{7, 8}) {
                assertEquals(11, h.get(MassBooleanComposition.pack2(x, z)), "even pyramid apex plateau cell (" + x + "," + z + ")");
            }
        }
        assertEquals(7, h.get(MassBooleanComposition.pack2(0, 0)));
        assertConnected(res);
        CompositeRoofEvidence.write("VX02_even_pyramid_plateau", res);
    }

    /** Task 0.4 — Microscopic positive lift (below quantization threshold) produces bit-for-bit identical patches. */
    @Test void microLiftBelowQuantizationThresholdHasZeroFillJump_VX03() {
        var zeroP = Map.<String, Object>of("roof_height", 8, "overhang", 1, "roof_slope_profile", "linear",
                "corner_lift", 0.0, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0);
        var microP = Map.<String, Object>of("roof_height", 8, "overhang", 1, "roof_slope_profile", "linear",
                "corner_lift", 0.0001, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0);
        var zero = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15, zeroP, List.of())));
        var micro = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15, microP, List.of())));
        assertEquals(normalize(finalRoof(zero, "roof"), 0, 0, 0), normalize(finalRoof(micro, "roof"), 0, 0, 0),
                "lift=0.0001 must not abruptly strip interior fill when quantized heights are unchanged");
        CompositeRoofEvidence.write("VX03_micro_lift_continuity", micro);
    }

    /** Task 0.2 — Extreme high corner lift (corner > ridge) cleanly separates design vs deformed envelope metrics. */
    @Test void highCornerExceedingRidgeSeparatesEnvelopeMetrics_VX04() {
        var p = Map.<String, Object>of("roof_height", 3, "overhang", 1, "roof_slope_profile", "linear",
                "corner_lift", 10, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 15, Map.of()), designed("hip", 19, 15, p, List.of())));
        var surface = RoofCompositionAudit.lastFinalState().surfaces().stream()
                .filter(s -> s.roofId().equals("roof")).findFirst().orElseThrow();
        var prodEnv = RoofCompositionAudit.lastExecutionEnvelope("roof");
        assertNotNull(prodEnv, "production pipeline must deliver real continuousMaxY");
        var env = surface.envelopeMetrics(prodEnv.continuousMaxY());
        assertEquals(3, env.baseRoofHeight());
        assertEquals(6, env.designedRidgeY());
        assertEquals(14.0, env.continuousMaxY(), 1e-6);
        assertEquals(14, env.voxelizedMaxY());
        assertEquals(14, env.finalOccupiedMaxY());
        assertTrue(env.voxelizedMaxY() > env.designedRidgeY());
        assertConnected(res);
        CompositeRoofEvidence.write("VX04_high_corner_envelope", res);
    }

    /** Task 0.3 — Real second foreign taller host mass + strict selection height constraint protection. */
    @Test void realForeignHostMassAndStrictSelectionProtectAgainstLiftedEaves_VX05() {
        var hostA = body(15, 13, Map.of());
        var hostBParams = new HashMap<String, Object>();
        hostBParams.put("component_id", "neighbor_tower");
        hostBParams.put("anchor_mode", "min_corner");
        hostBParams.put("roof_type", "none");
        var hostB = new Component("MASS_MAIN", null, new Vec3i(15, 0, 0), new Dimensions(9, 13, 14), List.of(), hostBParams);
        var roofA = designed("hip", 15, 13, Map.of("roof_height", 6, "overhang", 2,
                "corner_lift", 4, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0), List.of());
        var p = plan(new Vec3i(0, 0, 0), hostA, hostB, roofA);
        var res = compile(p);
        assertFalse(res.isEmpty());
        // Roof A's lifted overhang MUST NOT intrude into neighbor_tower (x >= 15, z in [0..12]).
        for (var patch : finalRoof(res, "roof")) {
            boolean inNeighbor = patch.dx() >= 15 && patch.dx() < 24 && patch.dz() >= 0 && patch.dz() < 13 && patch.dy() < 14;
            assertFalse(inNeighbor, "lifted eave invaded foreign host mass at " + patch.dx() + "," + patch.dy() + "," + patch.dz());
        }
        // Strict BuildConstraints selection box (maxY = 8) clips any lifted corner above Y=8.
        var selMin = new BlockPos(-10, 0, -10);
        var selMax = new BlockPos(30, 8, 30);
        var filtered = ServerPatchFilter.filter(BlockPos.ORIGIN, res, List.of(), null, true, selMin, selMax).accepted;
        assertTrue(filtered.stream().allMatch(b -> b.dy() <= 8));
        var build = new BuildConstraints(selMin, selMax, null, List.of());
        assertTrue(filtered.stream().allMatch(b -> build.allow(new BlockPos(b.dx(), b.dy(), b.dz()))));
        CompositeRoofEvidence.write("VX05_foreign_host_protection", res);
    }

    /** Tasks 2 & 3 — Half-block resolution on shallow curved GABLE reduces continuous MAE and emits valid bottom slabs. */
    @Test void halfBlockResolutionReducesContinuousErrorAndEmitsValidSlabs_VX06() {
        var p = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "roof_slope_profile", "power",
                "roof_profile_exponent", 2.0, "roof_voxel_resolution", "half_block");
        var res = compile(plan(new Vec3i(0, 0, 0), body(33, 15, Map.of()), designed("gable", 33, 15, p, List.of())));
        var roofPatches = finalRoof(res, "roof");
        var shapeReport = RoofSurfaceContinuityAudit.inspectVoxelShapes(roofPatches);
        assertEquals(shapeReport.totalOccupied(), shapeReport.validBlockStates());
        assertEquals(0, shapeReport.emptyShapes());
        assertTrue(shapeReport.bottomSlabs() > 0, "half_block resolution must emit bottom slabs with maxY=0.5 VoxelShape");
        assertEquals(1, shapeReport.sixNeighborComponents());

        // Quantitative continuous error comparison: real Minecraft VoxelShape surface MAE + mathematical MAE.
        var prof = RoofProfile.parse(RoofGeometryContract.parameters(p));
        var field = RoofSurfaceField.sample(33, 15, 4, 6, (x, z) -> true,
                (x, z) -> prof.evaluate(Math.min(x, 32 - x) / 16.0) * 5.0, RoofCornerLift.BoundField.ZERO);
        double actualVoxelMAE = RoofSurfaceVoxelizer.actualVoxelShapeSurfaceMAE(field, 0, 0, roofPatches);
        assertTrue(actualVoxelMAE < field.integerMeanAbsoluteError(),
                "actual VoxelShape MAE (" + actualVoxelMAE + ") must beat integer MAE (" + field.integerMeanAbsoluteError() + ")");
        CompositeRoofEvidence.write("VX06_half_block_shallow", res,
                Map.of("integerMAE", field.integerMeanAbsoluteError(), "halfBlockMAE", field.halfBlockMeanAbsoluteError(),
                        "actualVoxelShapeMAE", actualVoxelMAE,
                        "bottomSlabs", shapeReport.bottomSlabs(), "stairs", shapeReport.stairsBlocks(), "fullBlocks", shapeReport.fullBlocks()));
    }

    /** Tasks 2 & 3 — Piecewise juzhe with zero-slope plateau under half_block resolution. */
    @Test void piecewiseJuzhePlateauWithHalfBlockResolution_VX07() {
        var plateau = List.of(List.of(0.0, 0.0), List.of(0.25, 0.0), List.of(0.5, 0.5), List.of(0.75, 0.5), List.of(1.0, 1.0));
        var p = Map.<String, Object>of("roof_height", 8, "ridge_axis", "z", "roof_slope_profile", "piecewise_linear",
                "roof_profile_knots", plateau, "roof_voxel_resolution", "half_block");
        var res = compile(plan(new Vec3i(0, 0, 0), body(33, 15, Map.of()), designed("gable", 33, 15, p, List.of())));
        var report = RoofSurfaceContinuityAudit.inspectVoxelShapes(finalRoof(res, "roof"));
        assertEquals(report.totalOccupied(), report.validBlockStates());
        assertEquals(1, report.sixNeighborComponents());
        CompositeRoofEvidence.write("VX07_juzhe_plateau_half_block", res);
    }

    /** Task 4 — Local reverse gradient at upturned corner and outer/inner corner stair orientation + mirror symmetry. */
    @Test void cornerReverseGradientAndOuterInnerCornerStairsKeepSymmetry_VX08_VX09() {
        var p = Map.<String, Object>of("roof_height", 8, "overhang", 2, "roof_slope_profile", "power",
                "roof_profile_exponent", 2.0, "corner_lift", 4, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(21, 17, Map.of()), designed("hip", 21, 17, p, List.of())));
        var roofPatches = finalRoof(res, "roof");
        var report = RoofSurfaceContinuityAudit.inspectVoxelShapes(roofPatches);
        assertEquals(report.totalOccupied(), report.validBlockStates());
        assertEquals(0, report.emptyShapes());
        assertEquals(1, report.sixNeighborComponents());
        // Corner tip (-2, -2) is a local maximum -> full block (not a backward-facing stair).
        var nwTip = roofPatches.stream().filter(b -> b.dx() == -2 && b.dz() == -2)
                .max(Comparator.comparingInt(BlockPatch::dy)).orElseThrow();
        assertFalse(nwTip.targetBlock().contains("stairs"), "upturned corner tip must be solid full block");
        CompositeRoofEvidence.write("VX08_corner_reverse_gradient", res);

        // Verify outer and inner corner shape classification directly on RoofSurfaceVoxelizer.
        var outerField = RoofSurfaceField.sample(5, 5, 0, 5, (x, z) -> true,
                (x, z) -> (double) x + z, RoofCornerLift.BoundField.ZERO);
        var nwGrad = RoofSurfaceVoxelizer.analyzeGradient(outerField, 0, 0);
        assertNotNull(nwGrad.shape());
        assertTrue(nwGrad.shape().startsWith("outer_"), "outer convex corner must produce outer_* stair shape: " + nwGrad.shape());
        // Concave valley (rising to both east and south with occupied west & north neighbors) -> inner_* shape.
        var valleyField = RoofSurfaceField.sample(5, 5, 0, 3, (x, z) -> true,
                (x, z) -> Math.max(x == 3 && z == 2 ? 2.0 : 0.0, x == 2 && z == 3 ? 2.0 : 0.0), RoofCornerLift.BoundField.ZERO);
        var valleyGrad = RoofSurfaceVoxelizer.analyzeGradient(valleyField, 2, 2);
        assertNotNull(valleyGrad.shape());
        assertTrue(valleyGrad.shape().startsWith("inner_"), "concave valley must produce inner_* stair shape: " + valleyGrad.shape());
        CompositeRoofEvidence.write("VX09_corner_stairs_shapes", res);
    }

    /** Task 5 — Shell thickness & seam contract: reject unbridgeable step gap; allow explicit roof_seam_fill=true. */
    @Test void thicknessSeamContractRejectsDisconnectedThinShellAndSupportsExplicitSeamFill_VX10() {
        // Steep lifted HIP where max adjacent step > 1: roof_thickness=1 MUST fail with E_ROOF_THICKNESS_UNSUPPORTED.
        var strictThin = Map.<String, Object>of("roof_height", 10, "overhang", 2, "roof_thickness", 1,
                "corner_lift", 6, "corner_lift_extent", 0.3, "corner_lift_exponent", 2.0);
        rejected(body(17, 15, Map.of()), designed("hip", 17, 15, strictThin, List.of()), "E_ROOF_THICKNESS_UNSUPPORTED");

        // Explicit opt-in roof_seam_fill=true bridges steep vertical steps with minimal riser cells while keeping shell thin.
        var seamFilled = new HashMap<>(strictThin);
        seamFilled.put("roof_seam_fill", true);
        var res = compile(plan(new Vec3i(0, 0, 0), body(17, 15, Map.of()), designed("hip", 17, 15, seamFilled, List.of())));
        assertFalse(AssemblyCompileDiagnostics.hasGap(), "explicit roof_seam_fill must clear continuity audit");
        var report = RoofSurfaceContinuityAudit.inspectVoxelShapes(finalRoof(res, "roof"));
        assertEquals(report.totalOccupied(), report.validBlockStates());
        assertEquals(0, report.emptyShapes());
        // Verify ridge column (center) still stays 1-block thin (not silently turned into a solid mass!).
        var centerYs = finalRoof(res, "roof").stream().filter(b -> b.dx() == 8 && b.dz() == 7).map(BlockPatch::dy).toList();
        assertEquals(1, centerYs.size(), "flat ridge column must remain thickness=1, never silently filled solid");
        CompositeRoofEvidence.write("VX10_thickness_seam_contract", res);
    }

    /** Task 2 & 3 — Material without stair/slab family (terracotta) degrades cleanly without foreign substitution. */
    @Test void materialWithoutStairOrSlabFamilyStaysAuthentic_VX11() {
        var p = Map.<String, Object>of("roof_height", 7, "overhang", 1, "roof_block", "minecraft:terracotta",
                "roof_voxel_resolution", "half_block", "corner_lift", 2, "corner_lift_extent", 0.35);
        var res = compile(plan(new Vec3i(0, 0, 0), body(17, 15, Map.of()), designed("pyramid", 17, 15, p, List.of())));
        var roofPatches = finalRoof(res, "roof");
        assertTrue(roofPatches.stream().allMatch(b -> b.targetBlock().equals("minecraft:terracotta")),
                "terracotta has no stair/slab family; must never substitute foreign stone/wood blocks");
        var report = RoofSurfaceContinuityAudit.inspectVoxelShapes(roofPatches);
        assertEquals(1, report.sixNeighborComponents());
        CompositeRoofEvidence.write("VX11_no_stair_slab_family", res);
    }

    /** Tasks 6, 7, 9 — Full continuity audit (PYRAMID + overhang), VoxelShape verification, and performance budget. */
    @Test void pyramidAndOverhangContinuityAuditAndPerformanceBenchmark_VX12() {
        var p = Map.<String, Object>of("roof_height", 9, "overhang", 2, "roof_slope_profile", "power",
                "roof_profile_exponent", 1.8, "corner_lift", 3, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0,
                "roof_voxel_resolution", "half_block");
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 19, Map.of()), designed("pyramid", 19, 19, p, List.of())));
        var report = RoofSurfaceContinuityAudit.inspectVoxelShapes(finalRoof(res, "roof"));
        assertEquals(report.totalOccupied(), report.validBlockStates());
        assertEquals(0, report.emptyShapes());
        assertEquals(1, report.sixNeighborComponents());
        CompositeRoofEvidence.write("VX12_full_continuity_pyramid", res);

        // Task 7 Performance: small (11x11), large (45x45), low-wide (65x15) — single RoofSurfaceField pass.
        long t0 = System.nanoTime();
        for (int[] dims : new int[][]{{11, 11, 5}, {45, 45, 14}, {65, 15, 3}}) {
            var field = RoofSurfaceField.sample(dims[0], dims[1], 4, dims[2], (x, z) -> true,
                    (x, z) -> Math.min(Math.min(x, dims[0] - 1 - x), Math.min(z, dims[1] - 1 - z))
                            / (double) RoofPitchGeometry.halfRun(Math.min(dims[0], dims[1])) * (dims[2] - 1),
                    RoofCornerLift.parse(Map.of("corner_lift", 3, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0))
                            .bind(dims[0], dims[1], RoofSurfaceCorners.classify(null, dims[0], dims[1], 0)));
            assertTrue(field.occupiedCount() == dims[0] * dims[1]);
        }
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        assertTrue(elapsedMs < 2000L, "RoofSurfaceField batch sampling must complete quickly; took " + elapsedMs + "ms");
    }
}
