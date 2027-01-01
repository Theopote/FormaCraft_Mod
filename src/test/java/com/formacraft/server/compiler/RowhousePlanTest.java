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

class RowhousePlanTest {
    @BeforeAll static void initialize() {
        MinecraftRegistryTestBootstrap.initialize();
        TypologySystemInitializer.initialize();
    }

    private Component row(int w, int d, int h, Map<String,Object> options) {
        var params = new HashMap<>(options);
        params.put("typology_id", "modern_bauhaus_rowhouse");
        params.put("anchor_mode", "min_corner");
        return new Component("STRUCTURE", "main", new Vec3i(0,0,0), new Dimensions(w,d,h), List.of(), params);
    }

    private List<BlockPatch> route(Component c) {
        var slot = new Slot("main", new Vec3i(0,0,0),null,null,null,null);
        return TypologyGenerationRouter.tryGenerate(new SemanticComponent("STRUCTURE",slot,c), null);
    }

    @Test void compilesDefaultHomesWithoutClearingFrontGardens() {
        var c = row(35,13,14,Map.of());
        var patches = ComponentPlanCompiler.compile(OfficeBlockPlanTest.plan(new Vec3i(-4,1,6), c),
                new BlockPos(150,70,-100), null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        var grid = new HashMap<BlockPos,BlockPatch>();
        for (var p : patches) {
            int x = p.dx()+4, z = p.dz()-6;
            assertTrue(x>=0 && x<35 && z>=0 && z<13 && p.dy()>=1 && p.dy()<=14, p::toString);
            if (z>=9) assertTrue(x%7==2 || x%7==3, p::toString);
            grid.put(new BlockPos(x,p.dy()-1,z),p);
        }
        // The empty template keeps its uninterrupted upper ribbon between party walls.
        for (int x=1; x<34; x++) {
            for (int z : new int[]{0,8}) {
                var state = grid.get(new BlockPos(x,9,z)).targetBlock();
                assertEquals(x%7!=0,state.contains("glass"),state);
            }
        }
        for (int x=3; x<35; x+=7) {
            for (int lane=x-1; lane<=x; lane++) {
                assertEquals(BlockPatch.REMOVE, grid.get(new BlockPos(lane,4,8)).action());
                for (int j=0; j<3; j++) {
                    var stair = new BlockPos(lane,3-j,9+j);
                    assertTrue(grid.get(stair).targetBlock().contains("stairs"));
                    assertEquals(BlockPatch.REMOVE,grid.get(stair.up(2)).action());
                }
            }
            assertTrue(grid.get(new BlockPos(x+1,7,2)).targetBlock().contains("stairs"));
        }
    }

    @Test void compactLaddersAndRotatedBounds() {
        for (String facing : List.of("NORTH","EAST","SOUTH","WEST")) {
            boolean swap = facing.equals("EAST") || facing.equals("WEST");
            int w = swap ? 11 : 10, d = swap ? 10 : 11;
            var options = Map.<String,Object>of("units",2,"unitWidth",5,"depth",7,"floorHeight",3,"facing",facing);
            var patches = route(row(w,d,12,options));
            assertEquals(6,patches.stream().filter(p -> p.targetBlock().contains("ladder")).count());
            for (var p : patches) {
                assertTrue(p.dx()>=0 && p.dx()<w && p.dz()>=0 && p.dz()<d && p.dy()>=0 && p.dy()<12,p::toString);
            }
            assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                    () -> route(row(w-1,d,12,options))).code());
        }
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(35,13,13,Map.of()))).code());
        assertEquals("E_ROWHOUSE_PARAM",assertThrows(TypologyGenerationException.class,
                () -> route(row(35,13,14,Map.of("floors",2.5)))).code());
        assertEquals("E_ROWHOUSE_PARAM",assertThrows(TypologyGenerationException.class,
                () -> route(row(35,13,14,Map.of("unitWidth",6)))).code());
    }

    @Test void familyLayoutCompilesAndRejectsNarrowHomes() {
        var c = row(18,13,14,Map.of("units",2,"unitWidth",9,"interiorLayout","family"));
        var patches = ComponentPlanCompiler.compile(OfficeBlockPlanTest.plan(new Vec3i(0,0,0),c),
                BlockPos.ORIGIN,null,null,false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        for (String block : List.of("cauldron","crafting_table","furnace")) {
            assertEquals(2,patches.stream().filter(p -> p.targetBlock().contains(block)).count(),block);
        }
        assertEquals(8,patches.stream().filter(p -> p.targetBlock().contains("birch_door")).count());
        assertEquals(4,patches.stream().filter(p -> p.targetBlock().contains("white_bed")).count());
        assertEquals("E_ROWHOUSE_LAYOUT", assertThrows(TypologyGenerationException.class,
                () -> route(row(35,13,14,Map.of("interiorLayout","family")))).code());
        assertTrue(route(row(18,13,14,Map.of("units",2,"unitWidth",9))).stream()
                .noneMatch(p -> p.targetBlock().contains("birch_door")));
    }

    @Test void threeBedroomsPerHomeSplitOnlyFirstUpperFloor() {
        var c = row(22,17,18,Map.of("units",2,"unitWidth",11,"depth",13,"floors",3,
                "interiorLayout","family","bedrooms",3));
        var patches = ComponentPlanCompiler.compile(OfficeBlockPlanTest.plan(new Vec3i(0,0,0),c),
                BlockPos.ORIGIN,null,null,false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        var grid = new HashMap<BlockPos,BlockPatch>();
        for (var p : patches) grid.put(new BlockPos(p.dx(),p.dy(),p.dz()),p);
        for (int left : new int[]{0,11}) {
            assertFalse(grid.get(new BlockPos(left+1,5,0)).targetBlock().contains("glass"));
            assertTrue(grid.get(new BlockPos(left+1,6,0)).targetBlock().contains("glass"));
            assertFalse(grid.get(new BlockPos(left+4,9,12)).targetBlock().contains("glass"));
            assertTrue(grid.get(new BlockPos(left+4,13,12)).targetBlock().contains("glass"));
            assertEquals(BlockPatch.PLACE,grid.get(new BlockPos(left+5,7,14)).action());
            assertFalse(grid.containsKey(new BlockPos(left+3,7,14)));
        }
        var beds = patches.stream().filter(p -> p.targetBlock().contains("white_bed")).toList();
        assertEquals(8,beds.stream().filter(p -> p.dy()==8).count());
        assertEquals(4,beds.stream().filter(p -> p.dy()==12).count());
        assertEquals(16,patches.stream().filter(p -> p.targetBlock().contains("birch_door")).count());
        assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                () -> route(row(18,13,14,Map.of("units",2,"unitWidth",9,"interiorLayout","family","bedrooms",2)))).code());
        assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                () -> route(row(35,13,14,Map.of("bedrooms",1)))).code());
    }
}
