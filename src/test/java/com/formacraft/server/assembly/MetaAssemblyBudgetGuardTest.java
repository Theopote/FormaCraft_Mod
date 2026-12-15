package com.formacraft.server.assembly;

import com.formacraft.common.dsl.FbdException;
import com.formacraft.common.dsl.FbdLimits;
import com.formacraft.server.dsl.FbdExecutionBudget;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HARD_CONSTRAINT: plain ASSEMBLY (null caller budget) must still meter writes/samples
 * so oversized CLEAR_BOX / surface grids fail with FbdException instead of OOM.
 */
class MetaAssemblyBudgetGuardTest {
    @BeforeAll
    static void initialize() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    private static MetaAssemblyEngine.Context plainCtx() {
        return new MetaAssemblyEngine.Context(null, BlockPos.ORIGIN, Direction.SOUTH, null);
    }

    @Test
    void plainAssemblyClearBoxRejectsVolumeAboveDefaultWriteBudget() {
        var op = new HashMap<String, Object>();
        op.put("op", "CLEAR_BOX");
        op.put("x0", 0);
        op.put("y0", 0);
        op.put("z0", 0);
        op.put("x1", 499);
        op.put("y1", 99);
        op.put("z1", 499); // 500*100*500 = 25_000_000 >> 200_000
        var spec = AssemblySpec.of(null, null, List.of(op));
        var ex = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(spec, plainCtx()));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("candidate_writes", ex.diagnostic().get("layer"));
        assertTrue((Long) ex.diagnostic().get("actual") > FbdLimits.DEFAULT.writes());
    }

    @Test
    void bezierSurfaceRejectsJointGridAboveCapWithoutAllocating() {
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                points.add(Map.of("x", i * 4, "y", 0, "z", j * 4));
            }
        }
        var op = new HashMap<String, Object>();
        op.put("op", "BEZIER_SURFACE");
        op.put("points", points);
        op.put("uSamples", 512);
        op.put("vSamples", 512);
        op.put("thickness", 1);
        op.put("connectSamples", false);
        op.put("material", "minecraft:quartz_block");
        var spec = AssemblySpec.of(null, null, List.of(op));
        var ex = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(spec, plainCtx()));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("surface_grid", ex.diagnostic().get("layer"));
        assertEquals((long) MetaAssemblyEngine.MAX_SURFACE_GRID_CELLS, ex.diagnostic().get("limit"));
    }

    @Test
    void modestBezierSurfaceExecutesUnderDefaultBudget() {
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                points.add(Map.of("x", i * 3, "y", (i + j) % 2, "z", j * 3));
            }
        }
        var op = new HashMap<String, Object>();
        op.put("op", "BEZIER_SURFACE");
        op.put("points", points);
        op.put("uSamples", 8);
        op.put("vSamples", 8);
        op.put("thickness", 1);
        op.put("connectSamples", false);
        op.put("material", "minecraft:quartz_block");
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
        assertFalse(blocks.isEmpty());
        assertTrue(blocks.size() <= FbdLimits.DEFAULT.writes());
    }

    @Test
    void withWriteBudgetIsIdempotentWhenBudgetAlreadyPresent() {
        var budget = new FbdExecutionBudget(FbdLimits.DEFAULT);
        var ctx = new MetaAssemblyEngine.Context(null, BlockPos.ORIGIN, Direction.SOUTH, null, budget);
        assertSame(ctx, MetaAssemblyEngine.withWriteBudget(ctx));
        assertNotNull(MetaAssemblyEngine.withWriteBudget(plainCtx()).fbdBudget());
    }

    @Test
    void connectedBezierSurfaceDoesNotDuplicateWorldPositions() {
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                points.add(Map.of("x", i * 4, "y", 0, "z", j * 4));
            }
        }
        var op = new HashMap<String, Object>();
        op.put("op", "BEZIER_SURFACE");
        op.put("points", points);
        op.put("uSamples", 12);
        op.put("vSamples", 12);
        op.put("thickness", 3);
        op.put("connectSamples", true);
        op.put("material", "minecraft:quartz_block");
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
        assertFalse(blocks.isEmpty());
        long unique = blocks.stream().map(b -> b.getPos()).distinct().count();
        assertEquals(unique, blocks.size(), "connect+thickness must not re-append the same local voxel");
    }

    @Test
    void connectedRevolveSurfaceDoesNotDuplicateWorldPositions() {
        var op = new HashMap<String, Object>();
        op.put("op", "REVOLVE_SURFACE");
        op.put("profilePoints", List.of(
                Map.of("x", 4, "y", 0),
                Map.of("x", 6, "y", 4),
                Map.of("x", 4, "y", 8)));
        op.put("segments", 24);
        op.put("thickness", 3);
        op.put("connectSamples", true);
        op.put("material", "minecraft:quartz_block");
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
        assertFalse(blocks.isEmpty());
        long unique = blocks.stream().map(b -> b.getPos()).distinct().count();
        assertEquals(unique, blocks.size());
    }

    @Test
    void d2_01_unknownBlockIdFallsBackInsteadOfSilentlyEmittingAir() {
        var op = new HashMap<String, Object>();
        op.put("op", "REVOLVE_SURFACE");
        op.put("profilePoints", List.of(
                Map.of("x", 3, "y", 0),
                Map.of("x", 3, "y", 3)));
        op.put("segments", 8);
        op.put("thickness", 1);
        op.put("connectSamples", false);
        op.put("material", "minecraft:nonexistent_block_xyz");
        AssemblyCompileDiagnostics.clear();
        try {
            var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
            assertFalse(blocks.isEmpty());
            assertTrue(blocks.stream().noneMatch(b -> b.getTargetState().isAir()),
                    "Unknown block ID must fall back to default material instead of silently emitting AIR");
            assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                            .anyMatch(w -> "ASSEMBLY_UNKNOWN_BLOCK_FALLBACK".equals(w.code())),
                    "Unknown block fallback must emit ASSEMBLY_UNKNOWN_BLOCK_FALLBACK soft warning");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void d2_02_splineSweepCapsHugeWaypointsAndExtremeTaperRadii() {
        var op = new HashMap<String, Object>();
        op.put("op", "SPLINE_SWEEP");
        op.put("points", List.of(
                Map.of("x", 0, "y", 0, "z", 0),
                Map.of("x", 1_000_000, "y", 0, "z", 0)));
        op.put("samplesPerBlock", 40);
        op.put("r0", 99999);
        op.put("r1", 99999);
        op.put("material", "minecraft:quartz_block");
        // Must either throw FbdException (budget_exceeded) or finish bounded without OOM
        try {
            var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
            assertTrue(blocks.size() <= FbdLimits.DEFAULT.writes());
        } catch (FbdException ex) {
            assertEquals("budget_exceeded", ex.code);
        }
    }

    @Test
    void d2_02_splineSweepPolyNaNScaleDoesNotBypassAreaCheck() {
        var op = new HashMap<String, Object>();
        op.put("op", "SPLINE_SWEEP");
        op.put("points", List.of(
                Map.of("x", 0, "y", 0, "z", 0),
                Map.of("x", 4, "y", 0, "z", 0)));
        op.put("profile", "POLY");
        op.put("profilePoints", List.of(
                List.of(-1000, -1000),
                List.of(1000, -1000),
                List.of(1000, 1000),
                List.of(-1000, 1000)));
        op.put("scale0", Double.NaN);
        op.put("scale1", 1e9);
        op.put("material", "minecraft:quartz_block");
        assertDoesNotThrow(() -> new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx()));
    }

    @Test
    void d2_05_connectionRouterRejectsOverflowBoundsAndDoesNotPunchThroughAvoid() {
        // 1) Extreme pad / coordinates must not int-overflow area check or OOM
        var avoids = List.of(new AssemblyConnectionRouter.Rect2(-10, -10, 10, 10));
        var overflowResult = AssemblyConnectionRouter.routeAStar2D(
                new int[]{-1_000_000_000, 0, 0},
                new int[]{1_000_000_000, 0, 0},
                avoids,
                Integer.MAX_VALUE,
                Long.MAX_VALUE,
                Integer.MAX_VALUE,
                0, "AUTO", 0, 0, 0, null, null, 0, 0, "STEPS", Integer.MAX_VALUE);
        assertNull(overflowResult, "Overflow bounds must cleanly return null instead of bypassing area cap");

        // 2) Completely blocked avoidance zone must return empty instead of silently punching through
        var enclosingAvoid = List.of(new AssemblyConnectionRouter.Rect2(-5, -5, 5, 5));
        var blocked = AssemblyConnectionRouter.computeDetour(
                new int[]{0, 0, 0}, // inside avoid rect
                new int[]{10, 0, 0},
                enclosingAvoid,
                true, 2, 10000L, 4000, 0, "AUTO", 0, 0, 0, null, null, 0, 0, "STEPS", 0);
        assertTrue(blocked.isEmpty(), "Failed avoidance must return empty list instead of routing through avoid rect");
    }

    @Test
    void d2_12_valueParserRejectsNaNAndClampsInfinityToCorrectBounds() {
        assertEquals(1.5, AssemblyValueParser.d(Double.NaN, 1.5));
        assertEquals(2.0, AssemblyValueParser.d("NaN", 2.0));
        assertEquals(3.0, AssemblyValueParser.d(Double.POSITIVE_INFINITY, 3.0));
        assertEquals(1.0, AssemblyValueParser.clamp(Double.NaN, 1.0, 10.0));
        assertEquals(10.0, AssemblyValueParser.clamp(Double.POSITIVE_INFINITY, 1.0, 10.0));
        assertEquals(1.0, AssemblyValueParser.clamp(Double.NEGATIVE_INFINITY, 1.0, 10.0));
        assertEquals(5.0, AssemblyValueParser.clamp(5.0, 1.0, 10.0));
    }

    @Test
    void d2_07_surfaceOffsetRejectsOversizedGridBeforeAllocating() {
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                points.add(Map.of("x", i * 4, "y", 0, "z", j * 4));
            }
        }
        var op = new HashMap<String, Object>();
        op.put("op", "SURFACE_OFFSET");
        op.put("source", Map.of("kind", "BEZIER_SURFACE", "points", points));
        op.put("uSamples", 512);
        op.put("vSamples", 512);
        op.put("material", "minecraft:quartz_block");
        var ex = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx()));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("surface_grid", ex.diagnostic().get("layer"));
    }

    @Test
    void d2_09_facadeUnknownFaceIsConsistentlyNoOp() {
        var op = new HashMap<String, Object>();
        op.put("op", "OPENINGS");
        op.put("face", "DIAGONAL_UNKNOWN");
        op.put("x0", 0);
        op.put("y0", 0);
        op.put("z0", 0);
        op.put("x1", 8);
        op.put("y1", 8);
        op.put("z1", 8);
        AssemblyCompileDiagnostics.clear();
        try {
            var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
            assertTrue(blocks.isEmpty(), "Unknown facade face must be a consistent no-op");
            assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                            .anyMatch(w -> "ASSEMBLY_UNKNOWN_FACE".equals(w.code())),
                    "Unknown facade face must emit ASSEMBLY_UNKNOWN_FACE soft warning");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void r4_02_splineWithTooManyWaypointsFailsLoudInsteadOfTruncatingTail() {
        List<net.minecraft.util.math.Vec3d> pts = new ArrayList<>();
        for (int i = 0; i < 3000; i++) {
            pts.add(new net.minecraft.util.math.Vec3d(i, 0, 0));
        }
        var ex = assertThrows(FbdException.class,
                () -> AssemblyBezierOps.sampleBezierSpline(pts, 4));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("spline_samples", ex.diagnostic().get("layer"));
    }

    @Test
    void r4_03_connectionAvoidanceFailureEmitsSoftWarningInsteadOfSilentDrop() {
        AssemblyCompileDiagnostics.clear();
        try {
            List<Map<String, Object>> ops = new ArrayList<>();
            Map<String, Object> conn = new HashMap<>();
            conn.put("from", "a.center");
            conn.put("to", "b.center");
            conn.put("type", "PATH");
            conn.put("routing", "ASTAR");
            conn.put("avoid", List.of(Map.of("x0", -5, "z0", -5, "x1", 5, "z1", 5)));
            Map<String, Map<String, Object>> byId = Map.of(
                    "a", Map.of("id", "a"),
                    "b", Map.of("id", "b"));
            Map<String, int[]> originById = Map.of(
                    "a", new int[]{0, 0, 0}, // inside avoid rect -> impossible detour
                    "b", new int[]{10, 0, 0});
            Map<String, Map<String, int[]>> portsById = Map.of(
                    "a", Map.of("center", new int[]{0, 0, 0}),
                    "b", Map.of("center", new int[]{10, 0, 0}));
            AssemblyConnectionCompiler.emitConnection(ops, conn, byId, originById, portsById);
            assertTrue(ops.isEmpty(), "Failed avoidance must not emit segment punching through avoid rect");
            assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                            .anyMatch(w -> "ROUTING_AVOIDANCE_FAILED".equals(w.code())),
                    "Failed avoidance must record ROUTING_AVOIDANCE_FAILED soft warning");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void d2_13_packXYZUsesFull64BitsWithoutWastedGapCollision() {
        long origin = AssemblySeamMathOps.packXYZ(0, 0, 0);
        assertNotEquals(origin, AssemblySeamMathOps.packXYZ(0, 0, 1 << 21),
                "22-bit Z must not wrap/collide at 2^21");
        assertNotEquals(origin, AssemblySeamMathOps.packXYZ(0, 1 << 18, 0),
                "20-bit Y must not wrap/collide at 2^18");
        assertNotEquals(origin, AssemblySeamMathOps.packXYZ(1 << 21, 0, 0),
                "22-bit X must not wrap/collide at 2^21");
    }

    @Test
    void d3_01_extrudePolygonRejectsOversizedBboxAndWarnsOnBadPoints() {
        var hugePoly = new HashMap<String, Object>();
        hugePoly.put("op", "EXTRUDE_POLYGON");
        hugePoly.put("shape", "POLYGON");
        hugePoly.put("points", List.of(
                Map.of("x", 0, "z", 0),
                Map.of("x", 10_000, "z", 0),
                Map.of("x", 10_000, "z", 10_000)));
        hugePoly.put("material", "minecraft:stone_bricks");
        var ex = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(hugePoly)), plainCtx()));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("polygon_bbox", ex.diagnostic().get("layer"));

        AssemblyCompileDiagnostics.clear();
        try {
            var badPtPoly = new HashMap<String, Object>();
            badPtPoly.put("op", "EXTRUDE_POLYGON");
            badPtPoly.put("shape", "POLYGON");
            badPtPoly.put("points", List.of(
                    Map.of("x", 0, "z", 0),
                    Map.of("x", "not_a_number", "z", 0),
                    Map.of("x", 4, "z", 0),
                    Map.of("x", 2, "z", 4)));
            badPtPoly.put("h", 2);
            badPtPoly.put("material", "minecraft:stone_bricks");
            new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(badPtPoly)), plainCtx());
            assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                            .anyMatch(w -> "EXTRUDE_POLYGON_BAD_POINT".equals(w.code())),
                    "Malformed polygon points must emit EXTRUDE_POLYGON_BAD_POINT soft warning");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void d3_02_structuralOpsAndRasterizeLineEnforcePreAllocBudgets() {
        // 1) FRAME_GRID_3D rejects huge division grid before allocating xs/ys/zs
        var hugeGrid = new HashMap<String, Object>();
        hugeGrid.put("op", "FRAME_GRID_3D");
        hugeGrid.put("x0", 0);
        hugeGrid.put("y0", 0);
        hugeGrid.put("z0", 0);
        hugeGrid.put("x1", 10_000);
        hugeGrid.put("y1", 10_000);
        hugeGrid.put("z1", 10_000);
        hugeGrid.put("step", 1);
        hugeGrid.put("material", "minecraft:iron_bars");
        var gridEx = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(hugeGrid)), plainCtx()));
        assertEquals("budget_exceeded", gridEx.code);
        assertEquals("frame_grid", gridEx.diagnostic().get("layer"));

        // 2) rasterizeLine2D rejects huge span before allocating ArrayList
        var lineEx = assertThrows(FbdException.class,
                () -> AssemblyRasterOps.rasterizeLine2D(BlockPos.ORIGIN, new BlockPos(1_000_000, 0, 0), null, false, 0));
        assertEquals("budget_exceeded", lineEx.code);

        // 3) ARCH_RIB clamps explicit extreme samples/rise instead of spinning millions of iterations
        var rib = new HashMap<String, Object>();
        rib.put("op", "ARCH_RIB");
        rib.put("from", Map.of("x", 0, "y", 0, "z", 0));
        rib.put("to", Map.of("x", 10, "y", 0, "z", 0));
        rib.put("samples", 999_999);
        rib.put("rise", 999_999);
        rib.put("material", "minecraft:stone_bricks");
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(rib)), plainCtx());
        assertFalse(blocks.isEmpty());
        assertTrue(blocks.size() <= FbdLimits.DEFAULT.writes());
    }

    @Test
    void d3_09_normalizerRejectsExcessiveNestingDepthBeforeStackOverflow() {
        Map<String, Object> root = new HashMap<>();
        Map<String, Object> cur = root;
        for (int i = 0; i < 80; i++) {
            Map<String, Object> child = new HashMap<>();
            cur.put("nested", child);
            cur = child;
        }
        var ex = assertThrows(IllegalArgumentException.class,
                () -> com.formacraft.server.assembly.validation.AssemblySpecNormalizer.normalize(root));
        assertTrue(ex.getMessage().contains("E_ASSEMBLY_SPEC_DEPTH"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void d3_04_presetStringNumberStillClampedByParamSpecAndRejectsNaN() {
        Map<String, Object> input = new HashMap<>();
        input.put("preset", "gothic_shell_box");
        input.put("presetParams", Map.of("height", "999999", "width", "NaN"));
        var res = com.formacraft.server.assembly.preset.AssemblyPresetApplier.apply(input);
        assertNotNull(res.applied());
        Map<String, Object> root = (Map<String, Object>) res.applied();
        Map<String, Object> graph = (Map<String, Object>) root.get("graph");
        List<Map<String, Object>> comps = (List<Map<String, Object>>) graph.get("components");
        int h = ((Number) comps.getFirst().get("h")).intValue();
        assertTrue(h <= 128, "String numeric param must be clamped by ParamSpec, got h=" + h);
    }

    @Test
    @SuppressWarnings("unchecked")
    void d3_05_macroMissingPrimaryTargetWarnsInsteadOfMutatingFirstComponent() {
        Map<String, Object> first = new HashMap<>(Map.of("id", "MainHall", "type", "SHELL_BOX", "w", 10, "d", 10, "h", 10));
        Map<String, Object> graph = new HashMap<>();
        graph.put("components", new ArrayList<>(List.of(first)));
        Map<String, Object> macro = new HashMap<>();
        macro.put("primaryComponent", "NonExistentTower");
        macro.put("heightScale", 2.0);
        Map<String, Object> root = new HashMap<>();
        root.put("graph", graph);
        root.put("macro", macro);

        var res = com.formacraft.server.assembly.macro.AssemblyMacroApplier.apply(root);
        assertTrue(res.issues().stream().anyMatch(i -> "W_MACRO_PRIMARY_NOT_FOUND".equals(i.code())),
                "Missing explicit primaryComponent must emit W_MACRO_PRIMARY_NOT_FOUND");
        assertEquals(10, ((Number) first.get("h")).intValue(),
                "First component must NOT be silently mutated when explicit primaryComponent is missing");
    }

    @Test
    @SuppressWarnings("unchecked")
    void d3_06_subtractHolesInheritsPrimaryOffsetExactOddWidthAndActualCount() {
        Map<String, Object> primary = new HashMap<>(Map.of(
                "id", "Core", "type", "SHELL_BOX",
                "at", Map.of("x", 20, "y", 5, "z", 10),
                "w", 15, "d", 15, "h", 8));
        List<Object> comps = new ArrayList<>();
        comps.add(primary);
        Map<String, Object> graph = new HashMap<>();
        graph.put("components", comps);
        Map<String, Object> macro = new HashMap<>();
        macro.put("subtractHoles", List.of(
                Map.of("type", "RECTANGLE", "w", 3, "d", 5, "at", Map.of("x", 0, "z", 0)),
                Map.of("type", "UNSUPPORTED_CIRCLE", "w", 3, "d", 3) // skipped
        ));
        Map<String, Object> root = new HashMap<>();
        root.put("graph", graph);
        root.put("macro", macro);

        var res = com.formacraft.server.assembly.macro.AssemblyMacroApplier.apply(root);
        assertEquals(2, comps.size(), "Only 1 valid hole should be injected");
        Map<String, Object> hole = (Map<String, Object>) comps.get(1);
        assertEquals(Map.of("x", 20, "y", 5, "z", 10), hole.get("at"), "Hole must inherit primary 'at' offset");
        int x0 = ((Number) hole.get("x0")).intValue();
        int x1 = ((Number) hole.get("x1")).intValue();
        int z0 = ((Number) hole.get("z0")).intValue();
        int z1 = ((Number) hole.get("z1")).intValue();
        assertEquals(3, x1 - x0 + 1, "Odd width=3 must span exactly 3 blocks");
        assertEquals(5, z1 - z0 + 1, "Odd depth=5 must span exactly 5 blocks");
        assertTrue(res.issues().stream().anyMatch(i ->
                "W_MACRO_SUBTRACT_HOLES".equals(i.code()) && i.message().contains("injected 1 ")),
                "Warning must report actual injected count (1), not raw input size (2)");
    }

    @Test
    void d4_06_surfaceOffsetAxisInwardMatchesDdaDirection() {
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                points.add(Map.of("x", i * 3, "y", 10, "z", j * 3));
            }
        }
        var axisOp = new HashMap<String, Object>();
        axisOp.put("op", "SURFACE_OFFSET");
        axisOp.put("source", Map.of("kind", "BEZIER_SURFACE", "points", points));
        axisOp.put("uSamples", 4);
        axisOp.put("vSamples", 4);
        axisOp.put("mode", "IN");
        axisOp.put("normalMode", "AXIS");
        axisOp.put("offset", 2);
        axisOp.put("shellThickness", 1);
        axisOp.put("material", "minecraft:quartz_block");

        var ddaOp = new HashMap<>(axisOp);
        ddaOp.put("normalMode", "DDA");

        var axisBlocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(axisOp)), plainCtx());
        var ddaBlocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(ddaOp)), plainCtx());
        assertFalse(axisBlocks.isEmpty());
        assertFalse(ddaBlocks.isEmpty());
        int axisY = axisBlocks.getFirst().getPos().getY();
        int ddaY = ddaBlocks.getFirst().getPos().getY();
        assertEquals(ddaY, axisY,
                "AXIS inward offset must place blocks on the same side as DDA (expected y=" + ddaY + ", got " + axisY + ")");
    }

    @Test
    void r5_03_extrudePolygonRejectsExcessiveVertexCountBeforeScanning() {
        List<Map<String, Object>> manyPts = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            manyPts.add(Map.of("x", i % 5, "z", (i / 5) % 5));
        }
        var op = new HashMap<String, Object>();
        op.put("op", "EXTRUDE_POLYGON");
        op.put("shape", "POLYGON");
        op.put("points", manyPts);
        op.put("h", 4);
        op.put("material", "minecraft:stone_bricks");
        var ex = assertThrows(FbdException.class,
                () -> new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx()));
        assertEquals("budget_exceeded", ex.code);
        assertEquals("polygon_vertices", ex.diagnostic().get("layer"));
    }

    @Test
    void r5_02_routeSpanAndBspVolumeRejectOversizedInputsBeforeGeneration() {
        var routeEx = assertThrows(FbdException.class,
                () -> AssemblyRouteOps.assertRouteSpanWithinBudget(
                        new int[]{0, 0, 0}, new int[]{10_000, 0, 0}, "ops[].PATH_ROUTE"));
        assertEquals("budget_exceeded", routeEx.code);
        assertEquals("route_span", routeEx.diagnostic().get("layer"));

        var bspOp = new HashMap<String, Object>();
        bspOp.put("w", 129);
        bspOp.put("d", 129);
        bspOp.put("h", 255); // 129*129*255 = 4,243,455 > MAX_BSP_VOLUME (1,000,000)
        var bspEx = assertThrows(FbdException.class,
                () -> AssemblyInteriorOps.applyBspFloorPlan(new ArrayList<>(), plainCtx(), BlockPos.ORIGIN, bspOp,
                        new AssemblyInteriorOps.Adapter() {
                            @Override public net.minecraft.block.BlockState pick(MetaAssemblyEngine.Context ctx, Map<?, ?> op, String k, String s, long salt, net.minecraft.block.BlockState fb) { return fb; }
                            @Override public int i(Object v, int def) { return AssemblyValueParser.i(v, def); }
                            @Override public int clamp(int v, int min, int max) { return AssemblyValueParser.clamp(v, min, max); }
                        }));
        assertEquals("budget_exceeded", bspEx.code);
        assertEquals("bsp_volume", bspEx.diagnostic().get("layer"));
    }

    @Test
    void batch3_subtractHolesCapsCountAndSize_andVerticalProfileHandlesNaNScaleTop() {
        List<Object> holes = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            holes.add(new HashMap<>(Map.of("type", "RECTANGLE", "w", i == 0 ? 500 : 3, "d", 3)));
        }
        Map<String, Object> primary = new HashMap<>(Map.of("id", "Main", "type", "SHELL_BOX", "w", 20, "d", 20, "h", 10));
        Map<String, Object> spec = new HashMap<>();
        spec.put("graph", new HashMap<>(Map.of("components", new ArrayList<>(List.of(primary)))));
        spec.put("macro", new HashMap<>(Map.of("subtractHoles", holes)));

        var holeRes = com.formacraft.server.assembly.macro.AssemblyMacroApplier.apply(spec);
        assertTrue(holeRes.issues().stream().anyMatch(i -> "W_MACRO_SUBTRACT_HOLES_LIMIT".equals(i.code())));
        assertTrue(holeRes.issues().stream().anyMatch(i -> "W_MACRO_SUBTRACT_HOLE_CLAMPED".equals(i.code())));
        assertTrue(holeRes.issues().stream().anyMatch(i ->
                "W_MACRO_SUBTRACT_HOLES".equals(i.code()) && i.message().contains("injected 32 ")));

        Map<String, Object> vpPrimary = new HashMap<>(Map.of("id", "Tower", "type", "SHELL_BOX", "w", 10, "d", 10, "h", 12));
        List<Object> segs = List.of(
                new HashMap<>(Map.of("height", 6, "scaleTop", Double.NaN)),
                new HashMap<>(Map.of("height", 300, "scaleTop", "Infinity"))
        );
        Map<String, Object> vpSpec = new HashMap<>();
        vpSpec.put("graph", new HashMap<>(Map.of("components", new ArrayList<>(List.of(vpPrimary)))));
        vpSpec.put("macro", new HashMap<>(Map.of("verticalProfile", segs)));

        var vpRes = com.formacraft.server.assembly.macro.AssemblyMacroApplier.apply(vpSpec);
        assertTrue(vpRes.issues().stream().anyMatch(i -> "W_MACRO_VERTICAL_PROFILE_HEIGHT_CLAMPED".equals(i.code())));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> comps = (List<Map<String, Object>>)
                ((Map<String, Object>) ((Map<String, Object>) vpRes.applied()).get("graph")).get("components");
        assertEquals(2, comps.size());
        // NaN scaleTop must fall back to 1.0 (w=10), not collapse to 3.
        assertEquals(10, comps.get(1).get("w"));
        assertEquals(256, comps.get(1).get("h"));

        // R6-11: WALL_ROUTE volume cap (span * height * thickness)
        var wallEx = assertThrows(FbdException.class,
                () -> AssemblyRouteOps.assertWallRouteVolumeWithinBudget(
                        new int[]{0, 0, 0}, new int[]{512, 0, 0}, 120, 31, "ops[].WALL_ROUTE"));
        assertEquals("budget_exceeded", wallEx.code);
        assertEquals("wall_route_volume", wallEx.diagnostic().get("layer"));
    }

    @Test
    void d6_04_normalizerPreservesNegatedTerrainModesAndEmptyCommaFaces() {
        Map<String, Object> raw = new HashMap<>();
        raw.put("terrainAdaptation", new HashMap<>(Map.of("mode", "NOT_FLAT")));
        raw.put("faces", ",");
        var norm = com.formacraft.server.assembly.validation.AssemblySpecNormalizer.normalize(raw);
        @SuppressWarnings("unchecked")
        Map<String, Object> out = (Map<String, Object>) norm.normalized();
        @SuppressWarnings("unchecked")
        Map<String, Object> ta = (Map<String, Object>) out.get("terrainAdaptation");
        assertEquals("NOT_FLAT", ta.get("mode"), "NOT_FLAT must never invert to FLATTEN");
        assertEquals(",", out.get("faces"), "Comma-only faces must not silently expand to ALL");

        Map<String, Object> raw2 = new HashMap<>();
        raw2.put("terrainAdaptation", new HashMap<>(Map.of("mode", "CUT_AND_FILL")));
        var norm2 = com.formacraft.server.assembly.validation.AssemblySpecNormalizer.normalize(raw2);
        @SuppressWarnings("unchecked")
        Map<String, Object> ta2 = (Map<String, Object>) ((Map<String, Object>) norm2.normalized()).get("terrainAdaptation");
        assertEquals("FLATTEN", ta2.get("mode"));
    }
}
