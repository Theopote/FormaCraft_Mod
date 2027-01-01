package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import com.formacraft.server.init.TypologySystemInitializer;
import com.formacraft.server.generation.typology.TypologyGenerationRouter;
import com.formacraft.common.typology.TypologyGenerationException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class OfficeBlockPlanTest {
    @BeforeAll static void initialize() {
        MinecraftRegistryTestBootstrap.initialize();
        TypologySystemInitializer.initialize();
    }

    private Component office(Map<String, Object> overrides) {
        var params = new HashMap<>(overrides);
        params.put("typology_id", "office_block");
        return new Component("STRUCTURE", "main", new Vec3i(3, 0, 2),
                new Dimensions(17, 17, 19), List.of(), params);
    }

    @Test void compilesWithOffsetAndRoofAccess() {
        var c = new Component("STRUCTURE", "main", new Vec3i(0,0,0), new Dimensions(17,17,19),
                List.of(), Map.of("anchor_mode", "min_corner", "typology_id", "office_block", "roof_service", true, "facing", "EAST"));
        var patches = ComponentPlanCompiler.compile(plan(new Vec3i(5,1,-1), c),
                new BlockPos(100, 64, -100), null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertEquals(2, patches.stream().filter(p -> p.targetBlock().contains("iron_trapdoor")).count());
        assertEquals(5, patches.stream().mapToInt(BlockPatch::dx).min().orElseThrow());
        assertEquals(-1, patches.stream().mapToInt(BlockPatch::dz).min().orElseThrow());
        assertEquals(19, patches.stream().mapToInt(BlockPatch::dy).max().orElseThrow());
        assertTrue(patches.stream().anyMatch(p -> p.dx() == 21 && p.targetBlock().contains("_door[")));
    }

    private List<BlockPatch> route(Map<String, Object> params) {
        var slot = new Slot("main", new Vec3i(0,0,0),null,null,null,null);
        return TypologyGenerationRouter.tryGenerate(new SemanticComponent("STRUCTURE",slot,office(params)), null);
    }

    @Test void defaultRoofAndInvalidRequests() {
        var plain = route(Map.of());
        assertFalse(plain.isEmpty());
        assertEquals(-5, plain.stream().mapToInt(BlockPatch::dx).min().orElseThrow());
        assertEquals(-6, plain.stream().mapToInt(BlockPatch::dz).min().orElseThrow());
        assertTrue(plain.stream().noneMatch(p -> p.targetBlock().contains("iron_trapdoor")));
        assertThrows(TypologyGenerationException.class, () -> route(Map.of("width", 16)));
        assertThrows(TypologyGenerationException.class, () -> route(Map.of("roofService", true, "hasStairs", false)));
    }

    static LlmPlan plan(Vec3i slot,Component... cs) {
        return LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                // Keep an explicit plan-origin slot so the legacy single-primary
                // recenter policy does not erase the placement being tested.
                .layout(new Layout(null,false,List.of(new Slot("origin",new Vec3i(0,0,0),null,null,null,null),
                        new Slot("main",slot,null,null,null,null))))
                .components(List.of(cs)).build();
    }
}
