package com.formacraft.server.compiler;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.llm.parser.LlmPlanParser;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.terrain.TerrainStrategySampler;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FiveLiveBuildCasesRegressionTest {

    @Test
    void hostedAndOpsOnlyAssembliesPreserveMainBuildingMass() {
        List<Component> input = List.of(
                new Component("MASS_MAIN", null, new Vec3i(0, 0, 0), new Dimensions(30, 16, 14),
                        List.of(), Map.of("component_id", "romanesque_nave", "building_id", "romanesque_church")),
                new Component("ROOF", null, new Vec3i(0, 14, 0), new Dimensions(30, 16, 5),
                        List.of(), Map.of("component_id", "nave_roof", "host_id", "romanesque_nave", "roof_type", "dome")),
                new Component("ASSEMBLY", null, new Vec3i(30, 0, 8), new Dimensions(16, 16, 18),
                        List.of(), Map.of("component_id", "apse_shell", "host_id", "romanesque_nave",
                                "assembly", Map.of("ops", List.of(Map.of("op", "REVOLVE_SURFACE")))))
        );
        var promoted = AssemblyPlanPromoter.promoteNestedAssembly(input);
        assertTrue(promoted.assemblyPrimarySlots().isEmpty());
        assertEquals(3, promoted.components().size());
        assertTrue(promoted.components().stream().anyMatch(c -> "MASS_MAIN".equals(c.componentType())));
        assertTrue(promoted.components().stream().anyMatch(c -> "ROOF".equals(c.componentType())));
    }

    @Test
    void towerTopHostedOnAssemblyKeepsElevation() {
        LlmPlan plan = new LlmPlan(
                LlmPlan.Mode.build, "crimson_steel_truss_tower", new Vec3i(0, 64, 0),
                null, null,
                List.of(
                        new Component("MASS_MAIN", null, new Vec3i(0, 0, 0), new Dimensions(18, 18, 8),
                                List.of(), Map.of("component_id", "base_building", "anchor_mode", "center")),
                        new Component("ASSEMBLY", null, new Vec3i(0, 0, 0), new Dimensions(18, 18, 45),
                                List.of(), Map.of("component_id", "truss_tower", "host_id", "base_building",
                                        "assembly", Map.of("ops", List.of()))),
                        new Component("TOWER_TOP", null, new Vec3i(0, 38, 0), new Dimensions(2, 2, 7),
                                List.of(), Map.of("component_id", "spire_top", "host_id", "truss_tower"))
                ),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null
        );
        LlmPlan repaired = FloatingTowerSnapRepair.apply(plan);
        Component spire = repaired.components().stream()
                .filter(c -> "TOWER_TOP".equals(c.componentType())).findFirst().orElseThrow();
        assertEquals(38, spire.relativePosition().y());
    }

    @Test
    void stackedTierBodyPrefixRecognizedAsSingleBuildingEntity() {
        assertEquals("tier_body", DesignOmitBindingResolver.stackedFamilyKey("tier_body_1"));
        assertEquals("tier_body", DesignOmitBindingResolver.stackedFamilyKey("tier_body_5"));
        assertEquals("pagoda", DesignOmitBindingResolver.stackedFamilyKey("pagoda_tier_3"));
    }

    @Test
    void replayFiveLiveCasesWhenPresent() throws Exception {
        Path dir = Path.of("C:/Users/OOPS/.gemini/antigravity/brain/49fc9f67-1ad0-4a5d-983c-f20449e69f88/scratch/replayed_plans");
        if (!Files.isDirectory(dir)) return;
        MinecraftRegistryTestBootstrap.initialize();
        StringBuilder failures = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            Path f = dir.resolve("case_" + i + ".json");
            if (!Files.exists(f)) continue;
            String json = Files.readString(f);
            LlmPlan plan = LlmPlanParser.parse(json);
            String prompt = plan.planMeta() == null ? "" : String.valueOf(plan.planMeta().getOrDefault("request_intent_text", ""));
            FormaRequest req = new FormaRequest();
            req.setUserMessage(prompt);
            LlmPlan injected = RequestIntentInjector.ensure(plan, req);
            injected = HostIdRemapRepair.apply(injected);
            if (injected.hasCapabilityGap()) {
                failures.append("Case ").append(i).append(" injector gap: ").append(injected.capabilityGap()).append('\n');
                continue;
            }
            AssemblyCompileDiagnostics.clear();
            net.minecraft.server.world.ServerWorld dummyWorld = allocateDummyServerWorld();
            var comp = ComponentPlanCompiler.compileWithCirculation(
                    injected, new BlockPos(1419, 64, -1624), dummyWorld, new TerrainStrategySampler(), false);
            var gap = AssemblyCompileDiagnostics.get();
            int count = comp == null || comp.patches() == null ? 0 : comp.patches().size();
            System.out.println("REPLAY_CASE_" + i + ": patches=" + count + " gap=" + gap);
            if (gap != null || count == 0) {
                failures.append("Case ").append(i).append(" compile failed: patches=").append(count).append(" gap=").append(gap).append('\n');
            }
        }
        assertEquals("", failures.toString(), failures.toString());
    }

    private static net.minecraft.server.world.ServerWorld allocateDummyServerWorld() throws Exception {
        var f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) f.get(null);
        return (net.minecraft.server.world.ServerWorld) unsafe.allocateInstance(net.minecraft.server.world.ServerWorld.class);
    }
}
