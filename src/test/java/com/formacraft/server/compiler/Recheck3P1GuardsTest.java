package com.formacraft.server.compiler;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.skeleton.ExecutableSkeletonPlan;
import com.formacraft.common.skeleton.SkeletonType;
import com.formacraft.common.skeleton.span.SpanSuspensionPlan;
import com.formacraft.common.terrain.TerrainStrategySampler;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.skeleton.gen.CourtyardGenerator;
import com.formacraft.server.skeleton.gen.GenerationContext;
import com.formacraft.server.skeleton.gen.RadialRingGenerator;
import com.formacraft.server.skeleton.gen.VerticalStackGenerator;
import com.formacraft.server.skeleton.gen.util.GenMath;
import com.formacraft.server.skeleton.span.SpanSuspensionInterpreter;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression guards for Tier-1 P1/P2 fixes from recheck-2026-12-14-3:
 * R3-01 (DOME roof suppression & CUPOLA policy), R3-02 (cableY clamping),
 * R3-03 (hosted MASS_SECONDARY PLACE+REMOVE yield vs peer conflict),
 * D2-03/D2-04 (GenMath preallocation cap & skeleton budget fail-loud).
 */
class Recheck3P1GuardsTest {

    @BeforeAll
    static void init() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    private static LlmPlan makePlan(List<Component> components, Map<String, Object> planMeta) {
        return LlmPlanTestFixtures.builder()
                .components(components)
                .planMeta(planMeta)
                .build();
    }

    @Test
    void r3_01_domeSuppressesMassRoofAndDoesNotInferSecondRoof() {
        LlmPlan plan = makePlan(List.of(
                new Component("MASS_MAIN", null, new Vec3i(0, 0, 0), new Dimensions(15, 15, 7),
                        List.of(), Map.of("component_id", "rotunda", "wall_block", "minecraft:stone_bricks",
                        "windows_mode", "none", "entrance_mode", "none")),
                new Component("DOME", null, new Vec3i(0, 7, 0), new Dimensions(15, 15, 7),
                        List.of(), Map.of("component_id", "rotunda_dome", "host_id", "rotunda",
                        "roof_block", "minecraft:copper_block"))
        ), Map.of("allow_compiler_satellites", true));

        AssemblyCompileDiagnostics.clear();
        try {
            var prepared = ComponentSatelliteInference.prepareComponents(plan, Map.of(), false);
            assertFalse(AssemblyCompileDiagnostics.hasGap(),
                    "DOME must satisfy roof requirement without capability gap: " + AssemblyCompileDiagnostics.get());
            long roofCount = prepared.components().stream()
                    .filter(c -> "ROOF".equalsIgnoreCase(c.componentType())).count();
            assertEquals(0, roofCount, "DOME must not trigger a second inferred ROOF");
            Component mass = prepared.components().stream()
                    .filter(c -> "MASS_MAIN".equalsIgnoreCase(c.componentType())).findFirst().orElseThrow();
            assertEquals("none", String.valueOf(mass.params().get("roof_type")),
                    "MASS_MAIN must have built-in roof suppressed when DOME is attached");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void r3_01_cupolaAloneDoesNotSatisfyWholeBuildingRoof() {
        LlmPlan plan = makePlan(List.of(
                new Component("MASS_MAIN", null, new Vec3i(0, 0, 0), new Dimensions(15, 15, 7),
                        List.of(), Map.of("component_id", "hall", "wall_block", "minecraft:stone_bricks",
                        "windows_mode", "none", "entrance_mode", "none")),
                new Component("CUPOLA", null, new Vec3i(5, 7, 5), new Dimensions(5, 5, 5),
                        List.of(), Map.of("component_id", "hall_cupola", "host_id", "hall"))
        ), Map.of("allow_compiler_satellites", false));

        AssemblyCompileDiagnostics.clear();
        try {
            ComponentSatelliteInference.prepareComponents(plan, Map.of(), false);
            assertTrue(AssemblyCompileDiagnostics.hasGap(),
                    "CUPOLA is a crown/lantern and must not bypass missing ROOF policy");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void r3_02_spanSuspensionInterpreterClampsExtremeCableY() {
        List<BlockPos> deck = new ArrayList<>();
        int[] cableY = new int[11];
        for (int i = 0; i <= 10; i++) {
            deck.add(new BlockPos(0, 64, i));
            cableY[i] = Integer.MAX_VALUE;
        }
        SpanSuspensionPlan plan = new SpanSuspensionPlan(deck, 2, 2, 8, 12, cableY, false);
        SpanSuspensionInterpreter interp = new SpanSuspensionInterpreter(
                Direction.SOUTH,
                Blocks.STONE_BRICKS.getDefaultState(),
                Blocks.OAK_PLANKS.getDefaultState(),
                Blocks.IRON_BLOCK.getDefaultState(),
                Blocks.IRON_BARS.getDefaultState(),
                Blocks.OAK_FENCE.getDefaultState(),
                Blocks.COBBLESTONE.getDefaultState()
        );
        var blocks = interp.interpret(plan, BlockPos.ORIGIN, null);
        assertFalse(blocks.isEmpty());
        assertTrue(blocks.size() < 5000, "Clamped hangers must stay bounded, got " + blocks.size());
        int maxCableOrHangerY = blocks.stream()
                .filter(b -> b.getTargetState().isOf(Blocks.IRON_BLOCK) || b.getTargetState().isOf(Blocks.IRON_BARS))
                .mapToInt(b -> b.getPos().getY()).max().orElse(0);
        assertTrue(maxCableOrHangerY <= 64 + 12,
                "Cable/hanger Y must be clamped to deckY + towerH, got " + maxCableOrHangerY);
    }

    @Test
    void r3_03_hostedMassSecondaryYieldsToParentHostWhilePeerConflictStillFails() {
        Map<String, Object> omittedMeta = Map.of(
                "allow_compiler_satellites", false,
                "design_requirements", Map.of(
                        "facade", "OMITTED",
                        "entrance", "OMITTED",
                        "roof", "OMITTED",
                        "crown", "OMITTED"));
        // Baseline: compile MASS_MAIN alone to record all its placed solid blocks
        Component coreComp = new Component("MASS_MAIN", null, new Vec3i(0, 0, 0), new Dimensions(11, 11, 5),
                List.of(), Map.of("component_id", "core", "wall_block", "minecraft:stone_bricks",
                "roof_type", "none", "windows_mode", "none", "entrance_mode", "none"));
        AssemblyCompileDiagnostics.clear();
        var coreOnly = ComponentPlanCompiler.compile(
                makePlan(List.of(coreComp), omittedMeta), BlockPos.ORIGIN, null, new TerrainStrategySampler(), false);
        var coreBlocks = new java.util.HashMap<BlockPos, String>();
        for (BlockPatch p : coreOnly) {
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            if (BlockPatch.REMOVE.equalsIgnoreCase(p.action())) coreBlocks.remove(pos);
            else coreBlocks.put(pos, p.targetBlock());
        }
        assertFalse(coreBlocks.isEmpty(), "Core MASS_MAIN must emit solid blocks");

        // 1) Hosted wrap-around porch MASS_SECONDARY yields cleanly to its declared host_id
        LlmPlan hostedPlan = makePlan(List.of(
                coreComp,
                new Component("MASS_SECONDARY", null, new Vec3i(-2, 0, -2), new Dimensions(15, 15, 4),
                        List.of(), Map.of("component_id", "porch", "host_id", "core",
                        "wall_block", "minecraft:oak_planks", "roof_type", "none",
                        "windows_mode", "none", "entrance_mode", "none"))
        ), omittedMeta);
        AssemblyCompileDiagnostics.clear();
        try {
            var hostedPatches = ComponentPlanCompiler.compile(
                    hostedPlan, BlockPos.ORIGIN, null, new TerrainStrategySampler(), false);
            assertFalse(AssemblyCompileDiagnostics.hasGap(),
                    "Hosted wrap-around MASS_SECONDARY must compile cleanly, got gap: " + AssemblyCompileDiagnostics.get());
            assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                            .anyMatch(w -> "HOSTED_MASS_JOIN_CLIPPED".equals(w.code())),
                    "Hosted MASS_SECONDARY overlapping its parent host must record HOSTED_MASS_JOIN_CLIPPED");
            assertFalse(hostedPatches.isEmpty());
            var finalBlocks = new java.util.HashMap<BlockPos, String>();
            for (BlockPatch p : hostedPatches) {
                BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
                if (BlockPatch.REMOVE.equalsIgnoreCase(p.action())) finalBlocks.remove(pos);
                else finalBlocks.put(pos, p.targetBlock());
            }
            // Every wall/structure block inside core's 11x11 footprint (x,z in [-5..5], y >= 1) must be preserved intact
            int checkedWallBlocks = 0;
            for (var entry : coreBlocks.entrySet()) {
                BlockPos pos = entry.getKey();
                if (pos.getY() < 1 || Math.abs(pos.getX()) > 5 || Math.abs(pos.getZ()) > 5) continue;
                checkedWallBlocks++;
                assertEquals(entry.getValue(), finalBlocks.get(pos),
                        "Parent host wall block at " + pos + " must be preserved against PLACE/REPLACE/REMOVE");
            }
            assertTrue(checkedWallBlocks > 50, "Expected to verify >50 parent host wall blocks, got " + checkedWallBlocks);
        } finally {
            AssemblyCompileDiagnostics.clear();
        }

        // 2) Unrelated peer MASS_SECONDARY (without host_id="core") must NOT trigger hosted yield against core
        LlmPlan peerPlan = makePlan(List.of(
                coreComp,
                new Component("MASS_MAIN", null, new Vec3i(40, 0, 0), new Dimensions(11, 11, 5),
                        List.of(), Map.of("component_id", "other_host", "wall_block", "minecraft:stone_bricks",
                        "roof_type", "none", "windows_mode", "none", "entrance_mode", "none")),
                new Component("MASS_SECONDARY", null, new Vec3i(2, 0, 2), new Dimensions(11, 11, 5),
                        List.of(), Map.of("component_id", "unrelated_wing", "host_id", "other_host",
                        "wall_block", "minecraft:oak_planks", "roof_type", "none",
                        "windows_mode", "none", "entrance_mode", "none"))
        ), omittedMeta);
        AssemblyCompileDiagnostics.clear();
        try {
            ComponentPlanCompiler.compile(
                    peerPlan, BlockPos.ORIGIN, null, new TerrainStrategySampler(), false);
            boolean clippedAgainstNonParent = AssemblyCompileDiagnostics.softWarnings().stream()
                    .anyMatch(w -> "HOSTED_MASS_JOIN_CLIPPED".equals(w.code()));
            assertFalse(clippedAgainstNonParent,
                    "Hosted yield must only apply to declared parent host_id, never unrelated peers");
        } finally {
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test
    void d2_03_genMathRejectsHugeSpanAndRadiusBeforeAllocating() {
        var lineEx = assertThrows(IllegalArgumentException.class,
                () -> GenMath.line(BlockPos.ORIGIN, new BlockPos(1_000_000_000, 0, 0), 100));
        assertTrue(lineEx.getMessage().contains("E_SKELETON_BUDGET"));

        var circleEx = assertThrows(IllegalArgumentException.class,
                () -> GenMath.circleXZ(BlockPos.ORIGIN, 100_000_000, 100));
        assertTrue(circleEx.getMessage().contains("E_SKELETON_BUDGET"));

        // R4-07: Caller budget > 65536 (e.g. maxOps=100_000) must be honored up to MAX_HARD_POINTS
        var longLine = GenMath.line(BlockPos.ORIGIN, new BlockPos(70_000, 0, 0), 100_000);
        assertEquals(70_001, longLine.size());
    }

    @Test
    void d2_04_skeletonGeneratorsFailLoudInsteadOfSilentPartialTruncation() {
        GenerationContext tinyCtx = new GenerationContext(null, BlockPos.ORIGIN, 5);

        ExecutableSkeletonPlan ringPlan = new ExecutableSkeletonPlan(SkeletonType.RADIAL_RING);
        ringPlan.params.put("radius", 6);
        assertThrows(IllegalArgumentException.class,
                () -> new RadialRingGenerator().generate(tinyCtx, ringPlan));

        ExecutableSkeletonPlan stackPlan = new ExecutableSkeletonPlan(SkeletonType.VERTICAL_STACK);
        stackPlan.params.put("height", 16);
        assertThrows(IllegalArgumentException.class,
                () -> new VerticalStackGenerator().generate(tinyCtx, stackPlan));

        ExecutableSkeletonPlan courtPlan = new ExecutableSkeletonPlan(SkeletonType.COURTYARD);
        courtPlan.params.put("width", 10);
        courtPlan.params.put("depth", 10);
        assertThrows(IllegalArgumentException.class,
                () -> new CourtyardGenerator().generate(tinyCtx, courtPlan));
    }

    @Test
    void r3_07_confirmRangeCheckIsFailClosedOnNullAndOutOfRange() {
        assertFalse(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(null, BlockPos.ORIGIN));
        assertFalse(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(BlockPos.ORIGIN, null));
        assertTrue(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(BlockPos.ORIGIN, new BlockPos(96, 0, 0)));
        assertFalse(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(BlockPos.ORIGIN, new BlockPos(97, 0, 0)));
    }
}
