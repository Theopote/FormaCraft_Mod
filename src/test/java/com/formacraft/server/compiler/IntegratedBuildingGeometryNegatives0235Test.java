package com.formacraft.server.compiler;

import com.formacraft.common.generation.CompileCapabilityDiagnostics;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.3.5 Final Closeout — negative / fail-closed fixtures (not positive G samples).
 */
class IntegratedBuildingGeometryNegatives0235Test {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @BeforeEach
    @AfterEach
    void clearDiag() {
        AssemblyCompileDiagnostics.clear();
        CompileCapabilityDiagnostics.clear();
    }

    private static Component mass(String id, Map<String, Object> extra, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("hollow", true);
        if (extra != null) p.putAll(extra);
        return new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(w, d, h), List.of(), p);
    }

    @Test
    void illegalCsgOpDoesNotEmitRectangle() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("masses", List.of(
                Map.of("operation", "xor_not_a_real_op", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 8, "depth", 8, "height", 6))
        ));
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(mass("bad_csg", extra, 8, 8, 6)))
                .build();
        try {
            List<BlockPatch> patches = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
            assertTrue(patches.isEmpty() || AssemblyCompileDiagnostics.hasGap(),
                    "illegal CSG must not deliver a solid rectangle building");
            if (AssemblyCompileDiagnostics.hasGap()) {
                String code = AssemblyCompileDiagnostics.get().code();
                assertTrue(code.contains("CSG") || code.contains("MASS") || code.contains("UNSUPPORTED")
                                || code.contains("INVALID"),
                        () -> "expected CSG gap, got " + code);
            }
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage() != null && ex.getMessage().contains("CSG"),
                    () -> "expected CSG failure, got " + ex.getMessage());
        }
    }

    @Test
    void overBudgetProtectedBoxRejectedBeforeVoxelize() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "huge",
                "host_id", "host",
                "kind", "ATRIUM",
                "policy", "PROTECT",
                "box", Map.of("x", 0, "y", 0, "z", 0, "w", 400, "h", 400, "d", 400),
                "coord_space", "host_local"
        )));
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(mass("host", Map.of(), 8, 8, 6)))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertTrue(patches.isEmpty());
        assertTrue(AssemblyCompileDiagnostics.hasGap());
        assertEquals("E_PROTECTED_SPACE_BUDGET", AssemblyCompileDiagnostics.get().code());
    }

    @Test
    void invalidPolicyReturnsDiagnostic() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "badpol",
                "host_id", "host",
                "kind", "ATRIUM",
                "policy", "YEET_EVERYTHING",
                "box", Map.of("x", 1, "y", 1, "z", 1, "w", 2, "h", 2, "d", 2),
                "coord_space", "host_local"
        )));
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(mass("host", Map.of(), 8, 8, 6)))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertTrue(patches.isEmpty());
        assertTrue(AssemblyCompileDiagnostics.hasGap());
        assertEquals("E_PROTECTED_SPACE_POLICY_INVALID", AssemblyCompileDiagnostics.get().code());
    }

    @Test
    void failedCsgCachedAsFailedNotFootprint() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("masses", List.of(
                Map.of("operation", "not_a_valid_boolean", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 6, "depth", 6, "height", 4))
        ));
        Component c = mass("fail_csg", extra, 6, 6, 4);
        try (var scope = BuildingGeometryContext.open()) {
            try {
                BuildingGeometryContext.putMass(c);
            } catch (IllegalArgumentException ignored) {
                // compose may throw before cache — still verify no footprint domain cached
            }
            var entry = BuildingGeometryContext.get("fail_csg");
            if (entry != null) {
                assertTrue(entry.isFailedCsg() || entry.domain() == null,
                        "CSG failure must not cache footprint stand-in");
                if (entry.isFailedCsg()) {
                    assertNull(entry.domain());
                }
            } else {
                // putMass returned early without caching a fake domain — also correct
                assertNull(BuildingGeometryContext.get("fail_csg"));
            }
        }
    }

    @Test
    void clearConflictWithProtectOverlap() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(
                Map.of(
                        "id", "keep",
                        "host_id", "host",
                        "kind", "ATRIUM",
                        "policy", "PROTECT",
                        "box", Map.of("x", 2, "y", 1, "z", 2, "w", 3, "h", 3, "d", 3),
                        "coord_space", "host_local"
                ),
                Map.of(
                        "id", "clear",
                        "host_id", "host",
                        "kind", "ATRIUM",
                        "policy", "CLEAR_AND_PROTECT",
                        "box", Map.of("x", 2, "y", 1, "z", 2, "w", 3, "h", 3, "d", 3),
                        "coord_space", "host_local"
                )
        ));
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(mass("host", Map.of("hollow", true), 10, 10, 8)))
                .build();
        // Overlap: CLEAR cells intersecting PROTECT must not be authorized for clear writer.
        // Compile may still succeed (void protect) but CLEAR REMOVEs for overlap must be empty.
        List<BlockPatch> patches = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        if (!AssemblyCompileDiagnostics.hasGap()) {
            long removes = patches.stream().filter(p -> BlockPatch.REMOVE.equals(p.action())
                    && p.dx() >= 2 && p.dx() < 5 && p.dy() >= 1 && p.dy() < 4
                    && p.dz() >= 2 && p.dz() < 5).count();
            assertEquals(0, removes, "PROTECT overlap must block CLEAR REMOVE");
        }
    }
}
