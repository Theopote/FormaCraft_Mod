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

    private Map<String,Object> mixedHomes() {
        return new HashMap<>(Map.of("units",3,"unitWidth",9,"depth",11,"interiorLayout","family",
                "bedroomsByUnit",List.of(1,2,1),"endWindows",true,"frontGarden",true));
    }

    @Test void mixedFrontageKeepsPartyWallsAndWalkwaysClear() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = mixedHomes();
            options.put("facing",front.name());
            var grid = compileLocal(options,front,27,14);
            for (int x : new int[]{0,26}) {
                assertTrue(grid.get(new BlockPos(x,9,3)).contains("glass"));
                assertTrue(grid.get(new BlockPos(x,1,11)).contains("azalea_leaves"));
            }
            for (int x=0;x<27;x++) {
                assertTrue(grid.containsKey(new BlockPos(x,0,14)));
                assertFalse(grid.containsKey(new BlockPos(x,1,14)));
            }
            assertFalse(grid.get(new BlockPos(0,5,3)).contains("glass"));
            for (int x : new int[]{9,18}) for (int z=0;z<=10;z++) {
                assertFalse(grid.get(new BlockPos(x,9,z)).contains("glass"));
            }
            for (int left : new int[]{0,9,18}) {
                assertEquals(left!=9,grid.get(new BlockPos(left+3,9,10)).contains("glass"));
                assertEquals(left==9 ? 4 : 2,grid.entrySet().stream().filter(e -> e.getKey().getX()>=left
                        && e.getKey().getX()<left+9 && e.getValue().contains("white_bed")).count());
                assertTrue(grid.get(new BlockPos(left+1,1,13)).contains("azalea_leaves"));
                for (int x=left+3;x<=left+4;x++) for (int run=1;run<=4;run++) {
                    var pos = new BlockPos(x,4-run,10+run);
                    assertTrue(grid.containsKey(pos));
                    assertFalse(grid.containsKey(pos.up()));
                    assertFalse(grid.containsKey(pos.up(2)));
                }
            }
        }
    }

    @Test void mixedHomesRejectAmbiguousOrImpossibleCounts() {
        var options = mixedHomes();
        for (var counts : List.of(List.of(1,2),List.of(1,3,1),List.of(1,1.5,1))) {
            options.put("bedroomsByUnit",counts);
            assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                    () -> route(row(27,15,14,options))).code());
        }
        options.put("bedroomsByUnit",List.of(1,2,1));
        options.put("bedrooms",1);
        assertThrows(TypologyGenerationException.class,() -> route(row(27,15,14,options)));
        var defaults = new HashMap<>(mixedHomes());
        defaults.remove("endWindows");
        defaults.remove("frontGarden");
        var patches = route(row(27,15,14,defaults));
        assertFalse(patches.stream().anyMatch(p -> p.dx()==0 && (p.dz()>10 || p.targetBlock().contains("glass"))));
    }

    private Map<BlockPos,String> compileLocal(Map<String,Object> options, net.minecraft.util.math.Direction front,
                                               int width, int height) {
        var side = front.rotateYCounterclockwise();
        boolean swap = front.getOffsetX()!=0;
        int rear = (int)options.getOrDefault("rearYardDepth",0);
        int length = 11 + (int)options.getOrDefault("frontSetback",4) + rear;
        if ((int)options.getOrDefault("rowCount",1)==2)
            length = 2*length + (int)options.getOrDefault("promenadeWidth",7);
        int w = swap ? length : width, d = swap ? width : length;
        var c = row(w,d,height,options);
        var patches = ComponentPlanCompiler.compile(OfficeBlockPlanTest.plan(new Vec3i(0,0,0),c),
                BlockPos.ORIGIN,null,null,false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        var grid = new HashMap<BlockPos,String>();
        for (var p : patches) {
            assertTrue(p.dx()>=0 && p.dx()<w && p.dz()>=0 && p.dz()<d && p.dy()>=0 && p.dy()<height,p::toString);
            int x = p.dx()*side.getOffsetX()+p.dz()*side.getOffsetZ();
            int z = p.dx()*front.getOffsetX()+p.dz()*front.getOffsetZ();
            if (side.getOffsetX()+side.getOffsetZ()<0) x+=width-1;
            if (front.getOffsetX()+front.getOffsetZ()<0) z+=length-1;
            z-=rear;
            if (!BlockPatch.REMOVE.equals(p.action())) grid.put(new BlockPos(x,p.dy(),z),p.targetBlock());
        }
        return grid;
    }

    private Map<String,Object> steppedHomes() {
        var options = mixedHomes();
        options.remove("unitWidth");
        options.put("unitWidths",List.of(9,13,11));
        options.put("floorsByUnit",List.of(1,3,2));
        options.put("bedroomsByUnit",List.of(1,3,2));
        return options;
    }

    @Test void staggeredHomesSealBothHeightTransitions() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = steppedHomes();
            options.put("facing",front.name());
            var grid = compileLocal(options,front,33,18);
            for (int x : new int[]{9,22}) for (int z=0;z<=10;z++) for (int y=3;y<=17;y++) {
                var pos = new BlockPos(x,y,z);
                assertTrue(grid.containsKey(pos),pos::toString);
                assertFalse(grid.get(pos).contains("glass"),pos::toString);
            }
            int[] centers = {4,15,27}, roofs = {8,16,12};
            for (int i=0;i<3;i++) {
                int x=centers[i], roof=roofs[i];
                assertTrue(grid.containsKey(new BlockPos(x,roof,5)));
                assertTrue(grid.containsKey(new BlockPos(x,roof+1,10)));
                assertFalse(grid.containsKey(new BlockPos(x,roof+1,5)));
                for (int lane=x-1;lane<=x;lane++) {
                    assertFalse(grid.containsKey(new BlockPos(lane,4,10)));
                    assertTrue(grid.get(new BlockPos(lane,3,11)).contains("stairs"));
                }
            }
            assertEquals(12,grid.values().stream().filter(v -> v.contains("white_bed")).count());
        }
        for (var p : route(row(33,15,18,steppedHomes()))) {
            if (p.dx()<9) assertTrue(p.dy()<10,p::toString);
            if (p.dx()>22) assertTrue(p.dy()<14,p::toString);
        }
    }

    @Test void steppedHomesValidateEveryUnitAndTotalEnvelope() {
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(32,15,18,steppedHomes()))).code());
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,15,17,steppedHomes()))).code());
        for (var widths : List.of(List.of(9,11),List.of(9,12,11),List.of(9,7,11))) {
            var options = steppedHomes();
            options.put("unitWidths",widths);
            assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                    () -> route(row(33,15,18,options))).code());
        }
        var options = steppedHomes();
        options.put("floorsByUnit",List.of(1,2,2));
        assertThrows(TypologyGenerationException.class,() -> route(row(33,15,18,options)));
        options.put("floorsByUnit",List.of(1,3.5,2));
        assertThrows(TypologyGenerationException.class,() -> route(row(33,15,18,options)));
    }

    @Test void privateYardsAndExtendedWalksRotateWithSteppedHomes() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = steppedHomes();
            options.put("facing",front.name());
            options.put("rearYardDepth",7);
            options.put("frontSetback",8);
            var grid = compileLocal(options,front,33,18);
            for (int x : new int[]{0,9,22,32}) for (int z=-7;z<0;z++) {
                assertTrue(grid.get(new BlockPos(x,2,z)).contains("white_concrete"));
            }
            for (int x=0;x<33;x++) {
                assertTrue(grid.get(new BlockPos(x,2,-7)).contains("white_concrete"));
                assertTrue(grid.containsKey(new BlockPos(x,0,18)));
                assertFalse(grid.containsKey(new BlockPos(x,1,18)));
            }
            for (int x : new int[]{4,15,27}) {
                for (int y=4;y<=5;y++) {
                    var door = grid.get(new BlockPos(x,y,0));
                    assertTrue(door.contains("oak_door") && door.contains("facing="+front.getOpposite().asString()),door);
                    assertTrue(door.contains(y==4 ? "half=lower" : "half=upper"),door);
                    assertFalse(grid.containsKey(new BlockPos(x,y,1)));
                }
                for (int run=1;run<=6;run++) {
                    int level = new int[]{0,3,3,2,1,0,0}[run];
                    var floor = new BlockPos(x,level,-run);
                    for (int y=0;y<=level;y++) assertTrue(grid.containsKey(new BlockPos(x,y,-run)));
                    if (run>=2 && run<=4) {
                        var step = grid.get(floor);
                        assertTrue(step.contains("stairs") && step.contains("facing="+front.asString()),step);
                    }
                    for (int y=1;y<=3;y++) assertFalse(grid.containsKey(floor.up(y)),floor::toString);
                }
                for (int lane=x-1;lane<=x;lane++) for (int z=14;z<=18;z++) {
                    assertTrue(grid.containsKey(new BlockPos(lane,0,z)));
                    assertFalse(grid.containsKey(new BlockPos(lane,1,z)));
                    assertFalse(grid.containsKey(new BlockPos(lane,2,z)));
                }
                assertTrue(grid.get(new BlockPos(x-2,1,17)).contains("azalea_leaves"));
            }
        }
    }

    @Test void yardEnvelopeAndOptInAreEnforced() {
        var options = steppedHomes();
        options.put("rearYardDepth",6);
        assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,21,18,options))).code());
        options.put("rearYardDepth",7);
        options.put("frontSetback",8);
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,25,18,options))).code());
        options.put("frontGarden",false);
        var patches = route(row(33,26,18,options));
        assertFalse(patches.stream().anyMatch(p -> p.dz()>=22 && p.dx()==0));
        assertTrue(patches.stream().anyMatch(p -> p.dz()==25 && p.dx()==4 && p.dy()==0));
        assertFalse(route(row(33,15,18,steppedHomes())).stream().anyMatch(p -> p.targetBlock().contains("oak_door")));
    }

    @Test void oppositeRowsConnectEveryEntranceToBothEndsOfThePromenade() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = steppedHomes();
            options.put("facing",front.name());
            options.put("rowCount",2);
            options.put("rearYardDepth",7);
            options.put("frontSetback",8);
            var grid = compileLocal(options,front,33,18);
            assertEquals(24,grid.values().stream().filter(v -> v.contains("white_bed")).count());
            for (int x=0;x<33;x++) {
                for (int z=21;z<=23;z++) assertWalk(grid,new BlockPos(x,0,z));
                for (int z : new int[]{-7,51}) assertTrue(grid.get(new BlockPos(x,2,z)).contains("white_concrete"));
            }
            for (int x : new int[]{4,15,27}) {
                for (int lane=x-1;lane<=x;lane++) {
                    for (int z=15;z<=21;z++) {
                        assertWalk(grid,new BlockPos(lane,0,z));
                        assertWalk(grid,new BlockPos(32-lane,0,44-z));
                    }
                    assertTrue(grid.get(new BlockPos(lane,3,11)).contains("facing="+front.getOpposite().asString()));
                    assertTrue(grid.get(new BlockPos(32-lane,3,33)).contains("facing="+front.asString()));
                }
                assertTrue(grid.get(new BlockPos(32-x,4,44)).contains("facing="+front.asString()));
            }
            assertTrue(grid.get(new BlockPos(0,0,19)).contains("grass_block"));
            assertTrue(grid.get(new BlockPos(32,0,25)).contains("grass_block"));
        }
    }

    private static void assertWalk(Map<BlockPos,String> grid, BlockPos pos) {
        assertTrue(grid.getOrDefault(pos,"").contains("smooth_stone"),pos::toString);
        assertFalse(grid.containsKey(pos.up()),pos::toString);
        assertFalse(grid.containsKey(pos.up(2)),pos::toString);
    }

    @Test void pairedRowsRespectStreetAndSiteWidth() {
        var options = steppedHomes();
        options.put("rowCount",2);
        options.put("promenadeWidth",5);
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,34,18,options))).code());
        assertFalse(route(row(33,35,18,options)).isEmpty());
        options.put("promenadeWidth",6);
        assertEquals("E_ROWHOUSE_PARAM",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,36,18,options))).code());
        options.put("rowCount",3);
        options.put("promenadeWidth",7);
        assertThrows(TypologyGenerationException.class,() -> route(row(33,59,18,options)));
    }

    @Test void promenadeReachesBothSiteEdgesAcrossUnequalMargins() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = steppedHomes();
            options.put("rowCount",2);
            options.put("facing",front.name());
            var grid = compileLocal(options,front,40,18);
            for (int x=0;x<40;x++) for (int z=17;z<=19;z++) {
                assertWalk(grid,new BlockPos(x,0,z));
            }
            for (int x : new int[]{0,39}) {
                assertFalse(grid.containsKey(new BlockPos(x,0,16)));
                assertFalse(grid.containsKey(new BlockPos(x,0,20)));
            }
        }
    }

    private Map<String,Object> unequalRows() {
        var options = steppedHomes();
        options.put("rowCount",2);
        options.put("secondRow",Map.of("units",2,"unitWidths",List.of(9,13),
                "floorsByUnit",List.of(4,1),"bedroomsByUnit",List.of(4,1)));
        return options;
    }

    @Test void independentRowsCenterAndConnectTheirOwnEntrances() {
        for (var front : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var options = unequalRows();
            options.put("facing",front.name());
            var grid = compileLocal(options,front,33,22);
            assertEquals(22,grid.values().stream().filter(v -> v.contains("white_bed")).count());
            // The 22-block second row occupies x=5..26, in reverse household order.
            for (int x=0;x<33;x++) {
                assertEquals(x>=5 && x<=26,grid.containsKey(new BlockPos(x,0,36)));
                assertWalk(grid,new BlockPos(x,0,18));
            }
            assertTrue(grid.containsKey(new BlockPos(22,21,36)));
            assertFalse(grid.containsKey(new BlockPos(11,10,36)));
            for (int x : new int[]{4,15,27}) for (int lane=x-1;lane<=x;lane++) {
                for (int z=15;z<=17;z++) assertWalk(grid,new BlockPos(lane,0,z));
            }
            for (int x : new int[]{11,22}) for (int lane=x;lane<=x+1;lane++) {
                assertTrue(grid.get(new BlockPos(lane,3,25)).contains("facing="+front.asString()));
                for (int z=19;z<=21;z++) assertWalk(grid,new BlockPos(lane,0,z));
            }
            // No ghost entrance from the first row's mirrored center.
            assertTrue(grid.get(new BlockPos(17,0,21)).contains("grass_block"));
        }
    }

    @Test void secondRowCanSetTheSiteEnvelope() {
        var options = unequalRows();
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(33,37,21,options))).code());
        options.put("secondRow",Map.of("units",4,"unitWidth",11,"floors",1));
        assertEquals("E_ROWHOUSE_SIZE",assertThrows(TypologyGenerationException.class,
                () -> route(row(43,37,18,options))).code());
        var grid = compileLocal(options,net.minecraft.util.math.Direction.SOUTH,44,18);
        for (int x : new int[]{9,20,32}) assertWalk(grid,new BlockPos(x,0,15));
        for (int x : new int[]{5,16,27,38}) assertWalk(grid,new BlockPos(x,0,21));
        assertEquals(20,grid.values().stream().filter(v -> v.contains("white_bed")).count());
    }

    @Test void secondRowRejectsInvalidOverrides() {
        var options = unequalRows();
        for (Object invalid : List.of("mirror",Map.of(),Map.of("units",2.5),Map.of("unitWidth",10),
                Map.of("depth",13),Map.of("units",2,"unitWidths",List.of(9)),
                Map.of("floors",1,"bedrooms",2))) {
            options.put("secondRow",invalid);
            assertEquals("E_ROWHOUSE_LAYOUT",assertThrows(TypologyGenerationException.class,
                    () -> route(row(44,37,22,options))).code());
        }
        options.put("rowCount",1);
        options.put("secondRow",Map.of("units",2));
        assertThrows(TypologyGenerationException.class,() -> route(row(44,37,22,options)));
    }
}
