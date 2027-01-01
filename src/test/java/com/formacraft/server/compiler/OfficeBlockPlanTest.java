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

    private Component campus(int width, int height, boolean stairs) {
        return new Component("STRUCTURE", "main", new Vec3i(0,0,0), new Dimensions(width,45,height),
                List.of(), Map.of("anchor_mode", "min_corner", "typology_id", "modern_office_campus",
                        "blockCount", 2, "roofService", true, "hasStairs", stairs, "facing", "EAST"));
    }

    @Test void campusIncludesRotatedApproachAndContainsEveryWrite() {
        var patches = ComponentPlanCompiler.compile(plan(new Vec3i(2,1,-3), campus(28,20,true)),
                new BlockPos(100,64,-100), null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertEquals(4, patches.stream().filter(p -> p.targetBlock().contains("iron_trapdoor")).count());
        for (var p : patches) {
            assertTrue(p.dx() >= 2 && p.dx() < 30 && p.dz() >= -3 && p.dz() < 42
                    && p.dy() >= 1 && p.dy() < 21, p::toString);
        }
    }

    @Test void defaultCampusFitsAllFourOrientations() {
        var slot = new Slot("main", new Vec3i(0,0,0),null,null,null,null);
        for (String facing : List.of("NORTH", "SOUTH", "EAST", "WEST")) {
            boolean swap = facing.equals("EAST") || facing.equals("WEST");
            int width = swap ? 46 : 45, depth = swap ? 45 : 46;
            var c = new Component("STRUCTURE", "main", new Vec3i(0,0,0), new Dimensions(width,depth,32),
                    List.of(), Map.of("anchor_mode", "min_corner", "typology_id", "modern_office_campus",
                            "roof_service", true, "facing", facing));
            var patches = TypologyGenerationRouter.tryGenerate(new SemanticComponent("STRUCTURE",slot,c), null);
            assertEquals(8, patches.stream().filter(p -> p.targetBlock().contains("iron_trapdoor")).count(), facing);
            for (var p : patches) {
                assertTrue(p.dx() >= 0 && p.dx() < width && p.dz() >= 0 && p.dz() < depth
                        && p.dy() >= 0 && p.dy() < 32, p::toString);
            }
        }
    }

    @Test void rejectsCampusOverflowAndUnreachableRoofs() {
        var slot = new Slot("main", new Vec3i(0,0,0),null,null,null,null);
        for (var c : List.of(campus(27,20,true), campus(28,19,true), campus(28,20,false))) {
            var error = assertThrows(TypologyGenerationException.class, () ->
                    TypologyGenerationRouter.tryGenerate(new SemanticComponent("STRUCTURE",slot,c), null));
            assertEquals(c.params().get("hasStairs").equals(false) ? "E_CAMPUS_ROOF_ACCESS" : "E_CAMPUS_SIZE",
                    error.code());
        }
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
