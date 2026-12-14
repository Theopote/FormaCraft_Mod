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
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
        assertFalse(blocks.isEmpty());
        assertTrue(blocks.stream().noneMatch(b -> b.getTargetState().isAir()),
                "Unknown block ID must fall back to default material instead of silently emitting AIR");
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
    void d2_12_valueParserRejectsNaNAndInfinityInDoubleAndClamp() {
        assertEquals(1.5, AssemblyValueParser.d(Double.NaN, 1.5));
        assertEquals(2.0, AssemblyValueParser.d("NaN", 2.0));
        assertEquals(3.0, AssemblyValueParser.d(Double.POSITIVE_INFINITY, 3.0));
        assertEquals(1.0, AssemblyValueParser.clamp(Double.NaN, 1.0, 10.0));
        assertEquals(1.0, AssemblyValueParser.clamp(Double.POSITIVE_INFINITY, 1.0, 10.0));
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
        var blocks = new MetaAssemblyEngine().executeGeometry(AssemblySpec.of(null, null, List.of(op)), plainCtx());
        assertTrue(blocks.isEmpty(), "Unknown facade face must be a consistent no-op");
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
}
