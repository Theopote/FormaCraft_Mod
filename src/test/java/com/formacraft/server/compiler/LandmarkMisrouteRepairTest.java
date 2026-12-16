package com.formacraft.server.compiler;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LandmarkMisrouteRepairTest {

    @AfterEach
    void releaseDiagnostics() {
        // withCapabilityGap publishes to the compiler thread as well as the returned plan.
        AssemblyCompileDiagnostics.clear();
    }

    @Test
    void assemblyEiffelWithAuthoredHeightEmitsGapAndKeepsDimensions() {
        Map<String, Object> ringParams = new HashMap<>();
        ringParams.put("component_id", "office_ring");
        ringParams.put("fbd_program", Map.of("kind", "ring"));
        Component ring = new Component(
                "ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                new Dimensions(40, 40, 100), List.of("eiffel", "埃菲尔"),
                ringParams);
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .planMeta(Map.of("request_intent_text", "建造一座100格高的埃菲尔铁塔"))
                .components(List.of(ring))
                .build();

        LlmPlan out = LandmarkMisrouteRepair.apply(plan);
        assertTrue(out.hasCapabilityGap());
        assertEquals("E_LANDMARK_ROUTE_UNSUPPORTED", out.capabilityGap().code());
        assertEquals(1, out.components().size());
        assertEquals("ASSEMBLY", out.components().getFirst().componentType());
        assertEquals(100, out.components().getFirst().dimensions().height());
        assertEquals(40, out.components().getFirst().dimensions().width());
    }

    @Test
    void alreadyRoutedEiffelStructureUnchanged() {
        Component structure = new Component(
                "STRUCTURE", "landmark", new Vec3i(0, 0, 0),
                new Dimensions(27, 27, 60), List.of("landmark:eiffel_tower"),
                Map.of("module_id", "eiffel_tower", "component_id", "eiffel"));
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .planMeta(Map.of("request_intent_text", "埃菲尔铁塔"))
                .components(List.of(structure))
                .build();
        assertSame(plan, LandmarkMisrouteRepair.apply(plan));
    }

    @Test
    void moduleTextWithMisroutedAssemblyStillGaps() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "office_ring");
        params.put("fbd_program", Map.of("kind", "ring"));
        Component ring = new Component(
                "ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                new Dimensions(40, 40, 100), List.of(),
                params);
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .planMeta(Map.of("request_intent_text", "module:eiffel_tower 埃菲尔铁塔"))
                .distinguishingFeatures(List.of("eiffel"))
                .components(List.of(ring))
                .build();
        LlmPlan out = LandmarkMisrouteRepair.apply(plan);
        assertTrue(out.hasCapabilityGap(),
                "module: text without STRUCTURE executor must not skip misroute gap");
        assertEquals(100, out.components().getFirst().dimensions().height());
    }

    @Test
    void landmarkFeatureTagOnAssemblyDoesNotCountAsRouted() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "office_ring");
        params.put("fbd_program", Map.of("kind", "ring"));
        Component ring = new Component(
                "ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                new Dimensions(40, 40, 100), List.of("landmark:eiffel_tower"),
                params);
        LlmPlan plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                .planMeta(Map.of("request_intent_text", "建造埃菲尔铁塔"))
                .components(List.of(ring))
                .build();
        LlmPlan out = LandmarkMisrouteRepair.apply(plan);
        assertTrue(out.hasCapabilityGap(),
                "landmark: feature tag is semantic only — not a STRUCTURE executor");
        assertEquals("ASSEMBLY", out.components().getFirst().componentType());
    }

    @Test
    void authoredCompositionsAreNotOfficeRings() {
        for (String text : List.of("Eiffel tower", "do not use preset:eiffel_tower",
                "preset:eiffel_tower_extra", "Eiffel-inspired cloud loom", "preset:eiffel_tower")) {
            for (Map<String, Object> params : List.<Map<String, Object>>of(
                    Map.of("component_id", "spring_lattice", "assembly", Map.of("ops", List.of())),
                    Map.of("component_id", "legs", "fbd_program", Map.of("kind", "lattice")),
                    Map.of("component_id", "viewing_ring"))) {
                Component authored = new Component("ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                        new Dimensions(41, 37, 113), List.of(), params);
                LlmPlan plan = LlmPlanTestFixtures.builder().planMeta(Map.of("request_intent_text", text))
                        .components(List.of(authored)).build();
                assertSame(plan, LandmarkMisrouteRepair.apply(plan), text + " " + params);
            }
        }
    }

    @Test
    void requestTextCannotBypassOfficeRingDiagnostic() {
        for (String text : List.of("preset:eiffel_tower", "never use preset:eiffel_tower",
                "preset:eiffel_tower_extra", "typology:eiffel_tower")) {
            Component ring = new Component("ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                    new Dimensions(40, 40, 100), List.of("eiffel"), Map.of("component_id", "office_ring"));
            LlmPlan plan = LlmPlanTestFixtures.builder().planMeta(Map.of("request_intent_text", text))
                    .components(List.of(ring)).build();
            LlmPlan out = LandmarkMisrouteRepair.apply(plan);
            assertEquals("E_LANDMARK_ROUTE_UNSUPPORTED", out.capabilityGap().code(), text);
            assertEquals(plan.components(), out.components());
        }
    }

    @Test
    void earlierCapabilityGapHasPriority() {
        var gap = new CapabilityGap(
                "E_ORIGINAL", "Earlier failure", "test", List.of());
        Component ring = new Component("ASSEMBLY", "landmark", new Vec3i(0, 0, 0),
                new Dimensions(40, 40, 100), List.of("eiffel"), Map.of("component_id", "office_ring"));
        LlmPlan plan = LlmPlanTestFixtures.builder().components(List.of(ring)).capabilityGap(gap).build();
        assertSame(plan, LandmarkMisrouteRepair.apply(plan));
    }
}
