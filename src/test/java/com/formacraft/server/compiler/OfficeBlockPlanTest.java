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

    private Component district(int width, Map<String,Object> options) {
        var params = new HashMap<>(options);
        params.put("typology_id", "office_district");
        params.put("anchor_mode", "min_corner");
        params.put("rows", 1);
        params.put("cols", 2);
        return new Component("STRUCTURE", "main", new Vec3i(0,0,0), new Dimensions(width,36,27), List.of(), params);
    }

    @Test void districtCompilesWithRoadsAndSteppedRoofs() {
        var c = district(56, Map.of("roadLamps", true, "skyline", "stepped", "roof_service", true,
                "publicSpace", "plaza"));
        var patches = ComponentPlanCompiler.compile(plan(new Vec3i(-7,2,5), c),
                new BlockPos(70,64,-90), null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        var hatches = patches.stream().filter(p -> p.targetBlock().contains("iron_trapdoor"))
                .map(BlockPatch::dy).sorted().toList();
        // The service casing sits one block above its two hatches.
        assertEquals(List.of(23,23,27,27), hatches);
        assertEquals(28, patches.stream().mapToInt(BlockPatch::dy).max().orElseThrow());
        var grid = new HashMap<BlockPos, BlockPatch>();
        for (var p : patches) grid.put(new BlockPos(p.dx(), p.dy(), p.dz()), p);
        var entries = grid.entrySet().stream().filter(e -> e.getKey().getY() == 3
                && e.getValue().targetBlock().contains("_door[")).toList();
        assertEquals(2, entries.size());
        for (var entry : entries) {
            for (int step = 1; step <= 3; step++) for (int x = -1; x <= 1; x++) {
                var floor = entry.getKey().add(x, -1, step);
                assertTrue(grid.containsKey(floor) && !BlockPatch.REMOVE.equals(grid.get(floor).action()), floor::toString);
                for (int y = 1; y <= 2; y++) {
                    var above = grid.get(floor.up(y));
                    assertTrue(above == null || BlockPatch.REMOVE.equals(above.action()), floor::toString);
                }
            }
        }
        for (var p : patches) {
            assertTrue(p.dx() >= -7 && p.dx() < 49 && p.dz() >= 5 && p.dz() < 41
                    && p.dy() >= 2 && p.dy() < 29, p::toString);
        }
    }

    private List<BlockPatch> gridRoute(int width, Map<String,Object> params) {
        var slot = new Slot("main", new Vec3i(0,0,0),null,null,null,null);
        return TypologyGenerationRouter.tryGenerate(new SemanticComponent("STRUCTURE",slot,district(width,params)), null);
    }

    @Test void oddDistrictSpacingFitsExactEnvelope() {
        var patches = gridRoute(32, Map.of("includeRoads", false, "spacing", 21));
        assertEquals(0, patches.stream().mapToInt(BlockPatch::dx).min().orElseThrow());
        assertEquals(31, patches.stream().mapToInt(BlockPatch::dx).max().orElseThrow());
        assertEquals("E_DISTRICT_PARAM", assertThrows(TypologyGenerationException.class,
                () -> gridRoute(56, Map.of("spacing", 21.5))).code());
    }

    @Test void districtRejectsOverflowAndUnsupportedRequests() {
        assertFalse(gridRoute(31, Map.of("includeRoads", false)).isEmpty());
        assertEquals("E_DISTRICT_SIZE", assertThrows(TypologyGenerationException.class,
                () -> gridRoute(31, Map.of())).code());
        assertEquals("E_DISTRICT_LAYOUT", assertThrows(TypologyGenerationException.class,
                () -> gridRoute(56, Map.of("layoutMode", "cluster"))).code());
        assertEquals("E_DISTRICT_ROOF_ACCESS", assertThrows(TypologyGenerationException.class,
                () -> gridRoute(56, Map.of("roofService", true, "hasStairs", false))).code());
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
