package com.formacraft.server.network;

import com.formacraft.common.generation.routing.GenerationAuthority;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.compiler.ComponentPlanCompiler;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class OffThreadPlanCompileGuardTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    private static LlmPlan simpleMassPlan() {
        return LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.build)
                .anchor(new Vec3i(0, 64, 0))
                .styleProfile("DEFAULT")
                .layout(new Layout(null, false, List.of(
                        new Slot("main", new Vec3i(0, 0, 0), GlobalConstraints.Facing.SOUTH, "RESIDENTIAL", null, null))))
                .components(List.of(new Component(
                        "MASS_MAIN", "main", new Vec3i(0, 0, 0),
                        new Dimensions(6, 4, 6), List.of(), Map.of())))
                .build();
    }

    @Test
    void simpleMassPlanAllowsNullWorldCompile() {
        assertTrue(OffThreadPlanCompileGuard.allowsNullWorldCompile(simpleMassPlan()));
        assertFalse(OffThreadPlanCompileGuard.requiresLiveWorld(simpleMassPlan()));
    }

    @Test
    void assemblyAuthorityRequiresLiveWorld() {
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.build)
                .anchor(new Vec3i(0, 64, 0))
                .planMeta(Map.of(GenerationAuthority.META_KEY, "ASSEMBLY"))
                .components(List.of(new Component(
                        "ASSEMBLY", "main", new Vec3i(0, 0, 0),
                        new Dimensions(4, 4, 4), List.of(),
                        Map.of("assembly", Map.of("preset", "box")))))
                .build();
        assertTrue(OffThreadPlanCompileGuard.requiresLiveWorld(plan));
        assertFalse(OffThreadPlanCompileGuard.allowsNullWorldCompile(plan));
    }

    @Test
    void libraryFeatureRequiresLiveWorld() {
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.build)
                .anchor(new Vec3i(0, 64, 0))
                .components(List.of(new Component(
                        "DECOR_DETAIL", "main", new Vec3i(0, 0, 0),
                        new Dimensions(2, 2, 1),
                        List.of("component_request:{\"category\":\"DOOR\"}"),
                        Map.of())))
                .build();
        assertTrue(OffThreadPlanCompileGuard.requiresLiveWorld(plan));
    }

    @Test
    void typologyFeatureRequiresLiveWorld() {
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.build)
                .anchor(new Vec3i(0, 64, 0))
                .components(List.of(new Component(
                        "STRUCTURE", "main", new Vec3i(0, 0, 0),
                        new Dimensions(8, 8, 8),
                        List.of("typology:courtyard_compound"),
                        Map.of())))
                .build();
        assertTrue(OffThreadPlanCompileGuard.requiresLiveWorld(plan));
    }

    @Test
    void nullWorldCompileOfSafePlanIsDeterministicAndNonEmpty() {
        LlmPlan plan = simpleMassPlan();
        assertTrue(OffThreadPlanCompileGuard.allowsNullWorldCompile(plan));
        BlockPos origin = new BlockPos(10, 64, 20);
        var a = ComponentPlanCompiler.compileWithCirculation(plan, origin, null, null, false);
        var gapA = AssemblyCompileDiagnostics.get();
        var b = ComponentPlanCompiler.compileWithCirculation(plan, origin, null, null, false);
        var gapB = AssemblyCompileDiagnostics.get();
        assertNull(gapA);
        assertNull(gapB);
        assertFalse(a.patches().isEmpty());
        assertEquals(signature(a.patches()), signature(b.patches()),
                "null-world compile of a safe plan must be deterministic");
        // Guard contract: world-dependent plans must not use this path; for safe MASS plans
        // null-world output is the accepted offline baseline (no live ServerWorld in unit tests).
        assertTrue(canOffThreadForBuild(plan));
    }

    @Test
    void concurrentNullWorldCompilesDoNotCorruptSharedDiagnostics() throws Exception {
        LlmPlan plan = simpleMassPlan();
        BlockPos origin = new BlockPos(0, 64, 0);
        int workers = 8;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(workers);
        var errors = new java.util.concurrent.ConcurrentLinkedQueue<String>();
        var latch = new java.util.concurrent.CountDownLatch(workers);
        for (int i = 0; i < workers; i++) {
            final int seed = i;
            pool.execute(() -> {
                try {
                    var compilation = ComponentPlanCompiler.compileWithCirculation(
                            plan, origin.add(seed, 0, 0), null, null, false);
                    if (compilation == null || compilation.patches() == null || compilation.patches().isEmpty()) {
                        errors.add("empty patches worker=" + seed);
                    }
                } catch (Throwable t) {
                    errors.add("worker=" + seed + " " + t);
                } finally {
                    latch.countDown();
                }
            });
        }
        assertTrue(latch.await(30, java.util.concurrent.TimeUnit.SECONDS));
        pool.shutdownNow();
        assertTrue(errors.isEmpty(), () -> String.join("; ", errors));
    }

    @Test
    void compiledBuildArtifactMatchesOriginExplicitly() {
        LlmPlan plan = simpleMassPlan();
        BlockPos origin = new BlockPos(4, 70, 8);
        var compilation = ComponentPlanCompiler.compileWithCirculation(plan, origin, null, null, false);
        assertNull(AssemblyCompileDiagnostics.get());
        var artifact = new LlmPlanPreviewBuilder.CompiledBuildArtifact(
                compilation, null, List.of(), origin);
        assertTrue(artifact.matchesOrigin(origin));
        assertFalse(artifact.matchesOrigin(origin.up()));
        assertFalse(artifact.compilation().patches().isEmpty());
    }

    @Test
    void canOffThreadRejectsPatchAndWorldBoundPlans() {
        LlmPlan mass = simpleMassPlan();
        assertTrue(LlmPlanPreviewBuilder.canOffThreadComponentCompile(mass, buildReq()));

        LlmPlan patch = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.patch)
                .components(mass.components())
                .build();
        assertFalse(LlmPlanPreviewBuilder.canOffThreadComponentCompile(patch, buildReq()));

        LlmPlan assembly = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .mode(LlmPlan.Mode.build)
                .planMeta(Map.of(GenerationAuthority.META_KEY, "ASSEMBLY"))
                .components(List.of(new Component(
                        "ASSEMBLY", "main", new Vec3i(0, 0, 0),
                        new Dimensions(4, 4, 4), List.of(), Map.of("graph", Map.of()))))
                .build();
        assertFalse(LlmPlanPreviewBuilder.canOffThreadComponentCompile(assembly, buildReq()));
    }

    private static boolean canOffThreadForBuild(LlmPlan plan) {
        return LlmPlanPreviewBuilder.canOffThreadComponentCompile(plan, buildReq());
    }

    private static com.formacraft.common.model.request.FormaRequest buildReq() {
        var req = new com.formacraft.common.model.request.FormaRequest();
        req.setPromptMode("BUILD");
        return req;
    }

    @Test
    void formatSoftWarningsSummaryDeduplicatesAndCapsPlayerNotice() {
        assertEquals("", LlmPlanPreviewBuilder.formatSoftWarningsSummary(List.of()));
        var softs = List.of(
                new com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning("UNKNOWN_BLOCK_FALLBACK", "未知方块 foo 回退为 stone", null, null),
                new com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning("UNKNOWN_BLOCK_FALLBACK", "未知方块 foo 回退为 stone", null, null),
                new com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning("POLYGON_POINT_SKIPPED", "跳过无效点", null, null),
                new com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning("FACADE_OPENING_SKIPPED", "开窗参数非法已跳过", null, null),
                new com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning("DECOR_CLIPPED", "装饰越界已裁剪", null, null)
        );
        String summary = LlmPlanPreviewBuilder.formatSoftWarningsSummary(softs);
        assertTrue(summary.contains("共 4 项"), "Expected deduplicated count 4, got: " + summary);
        assertTrue(summary.contains("[UNKNOWN_BLOCK_FALLBACK]"));
        assertTrue(summary.contains("其余 1 项见日志"));
    }

    @Test
    void d7_01_and_d7_07_clampFarAnchorAndRejectUnknownAirTerrainFill() {
        com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
        try {
            BlockPos origin = new BlockPos(0, 64, 0);
            BlockPos nearby = new BlockPos(20, 64, 20);
            BlockPos farAway = new BlockPos(500, 64, 500);
            assertEquals(nearby, LlmPlanPreviewBuilder.clampPlanOriginToReach(origin, nearby));
            assertEquals(origin, LlmPlanPreviewBuilder.clampPlanOriginToReach(origin, farAway));
            assertTrue(com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings().stream()
                    .anyMatch(w -> "ANCHOR_DISTANCE_CLAMPED".equals(w.code())));

            var unknownFill = LlmPlanPreviewBuilder.resolveTerrainFillMaterial("minecraft:nonexistent_block_xyz");
            assertFalse(unknownFill.isAir(), "Unknown terrain fill must never resolve to AIR");
            var airFill = LlmPlanPreviewBuilder.resolveTerrainFillMaterial("minecraft:air");
            assertFalse(airFill.isAir(), "Air terrain fill must fall back to solid cobblestone");
            assertTrue(com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings().stream()
                    .anyMatch(w -> "TERRAIN_FILL_MATERIAL_FALLBACK".equals(w.code())));
        } finally {
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
        }
    }

    private static Set<String> signature(List<BlockPatch> patches) {
        return patches.stream()
                .filter(Objects::nonNull)
                .map(p -> p.action() + "@" + p.dx() + "," + p.dy() + "," + p.dz() + ":" + p.targetBlock())
                .collect(Collectors.toSet());
    }

    @Test void patchOriginRejectsRemoteTargetsWithoutRelocatingThem() {
        BlockPos edge = new BlockPos(96,0,0);
        org.junit.jupiter.api.Assertions.assertEquals(edge,LlmPlanPreviewBuilder.checkedPatchOrigin(BlockPos.ORIGIN,edge));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> LlmPlanPreviewBuilder.checkedPatchOrigin(BlockPos.ORIGIN,edge.up()));
    }
}
