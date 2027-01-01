package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.patch.ConnectedBlockStateResolver;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ModernOfficeCampusTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos START=new BlockPos(-22,63,37);

    @Test void slabRoofSupportsEveryParapetWithoutThickeningInterior() {
        var spec = new BuildingSpec();
        spec.setFootprint(new com.formacraft.common.model.build.Footprint(15,11));
        spec.setHeight(14);
        spec.setExtra(new HashMap<>(Map.of("styleProfileId","Modern_International")));
        var materials = new com.formacraft.common.model.build.Materials();
        materials.setRoof("minecraft:stone_slab");
        spec.setMaterials(materials);
        var grid = new HashMap<BlockPos,BlockState>();
        new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        for (int x=-7;x<=7;x++) for (int z=-5;z<=5;z++) {
            var pos = START.add(x,15,z);
            boolean edge = Math.abs(x)==7 || Math.abs(z)==5;
            if (edge) assertFalse(grid.getOrDefault(pos.up(),Blocks.AIR.getDefaultState()).isAir());
            assertTrue(grid.get(pos).isOf(Blocks.STONE_SLAB));
            assertEquals(edge ? net.minecraft.block.enums.SlabType.DOUBLE : net.minecraft.block.enums.SlabType.BOTTOM,
                    grid.get(pos).get(Properties.SLAB_TYPE),pos.toString());
        }
        spec.getExtra().put("layout",Map.of("courtyard",true,"courtyardRatio",0.4));
        grid.clear();
        new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++)
            assertTrue(grid.getOrDefault(START.add(x,15,z),Blocks.AIR.getDefaultState()).isAir());
        assertEquals(net.minecraft.block.enums.SlabType.DOUBLE,grid.get(START.add(7,15,0)).get(Properties.SLAB_TYPE));
    }

    private static void roofWalk(Map<BlockPos,BlockState> grid, BlockPos floor) {
        var air = Blocks.AIR.getDefaultState();
        assertFalse(grid.getOrDefault(floor,air).isAir(),floor.toString());
        assertTrue(grid.getOrDefault(floor.up(),air).isAir(),floor.toString());
        assertTrue(grid.getOrDefault(floor.up(2),air).isAir(),floor.toString());
    }

    @Test void officeGroupsRespectRoofServiceAndReportActualCounts() {
        for (boolean district : new boolean[]{false,true}) {
            StructureGenerator generator = district ? new OfficeDistrictGenerator() : new ModernOfficeCampusGenerator();
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("rows",1,"cols",2,"blockCount",2,"blockWidth",17,"blockDepth",17,
                    "blockHeight",18,"includeRoads",false,"skyline","stepped"));
            var request = new com.formacraft.common.model.request.FormaRequest();
            request.setRequestText("生成现代办公建筑群，增加屋顶检修通道");
            OfficeRoofServiceIntent.apply(generator,spec,request);
            var result = generator.generate(spec,START,null);
            assertTrue(result.getDescription().contains("屋顶检修区 2/2"),result.getDescription());
            var grid = new HashMap<BlockPos,BlockState>();
            result.getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            assertEquals(4,grid.values().stream().filter(s -> s.isOf(Blocks.IRON_TRAPDOOR)).count());
            spec.getExtra().remove("roofService");
            spec.getExtra().put("roof_service","off");
            OfficeRoofServiceIntent.apply(generator,spec,request);
            assertFalse(OfficeRoofService.enabled(spec));
            spec.getExtra().put("roof_service","on");
            spec.getExtra().put("blockWidth",9);
            spec.getExtra().put("blockDepth",9);
            spec.getExtra().put("blockHeight",17);
            var small = generator.generate(spec,START,null);
            assertTrue(small.getDescription().contains("屋顶检修区 0/2"),small.getDescription());
        }
    }

    @Test void roofServiceIntentKeepsNegationAndIgnoresUnrelatedRequests() {
        for (var text : java.util.List.of("不要屋顶检修区","屋顶检修梯取消","without rooftop service access")) {
            var spec = new BuildingSpec();
            var req = new com.formacraft.common.model.request.FormaRequest();
            req.setRequestText(text);
            OfficeRoofServiceIntent.apply(new OfficeBlockGenerator(),spec,req);
            assertEquals(false,spec.getExtra().get("roofService"));
        }
        var req = new com.formacraft.common.model.request.FormaRequest();
        req.setRequestText("办公楼带屋顶花园");
        var spec = new BuildingSpec();
        spec.setExtra(Map.of());
        OfficeRoofServiceIntent.apply(new OfficeBlockGenerator(),spec,req);
        assertTrue(spec.getExtra().isEmpty());
    }

    @Test void mixedOfficeReportCountsOnlyCompletedServiceAreas() {
        var report = new OfficeRoofService.Report();
        var generator = new OfficeBlockGenerator();
        for (int size : new int[]{17,9}) {
            var spec = new BuildingSpec();
            spec.setHeight(17);
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(size,size));
            var req = new com.formacraft.common.model.request.FormaRequest();
            req.setRequestText("不要连廊但要屋顶检修区");
            OfficeRoofServiceIntent.apply(generator,spec,req);
            var result = generator.generate(spec,START.east(size*4),null,report);
            assertEquals(size==17,result.getDescription().contains("通风机组"));
        }
        assertTrue(report.summary().contains("1/2"));
    }

    @Test void incompatibleRoofServiceLeavesOriginalBuildingIntact() {
        for (var mode : java.util.List.of("noStairs","small","atrium")) {
            var spec = new BuildingSpec();
            int size = mode.equals("small") ? 9 : 17;
            spec.setHeight(17);
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(size,size));
            var features = new com.formacraft.common.model.build.Features();
            features.setHasStairs(!mode.equals("noStairs"));
            spec.setFeatures(features);
            spec.setExtra(new HashMap<>(Map.of("layout",Map.of("courtyard",mode.equals("atrium"),
                    "courtyardRatio",0.8))));
            var generator = new OfficeBlockGenerator();
            var before = new HashMap<BlockPos,BlockState>();
            generator.generate(spec,START,null).getBlocks().forEach(c -> before.put(c.getPos(),c.getTargetState()));
            spec.getExtra().put("roofService",true);
            var plan = generator.generate(spec,START,null);
            assertTrue(plan.getDescription().contains("未布置屋顶检修区"),mode);
            var after = new HashMap<BlockPos,BlockState>();
            plan.getBlocks().forEach(c -> after.put(c.getPos(),c.getTargetState()));
            assertTrue(before.equals(after),mode);
        }
    }

    @Test void optionalRoofServiceConnectsAllTopStoreyHeights() {
        for (var front : Direction.Type.HORIZONTAL) for (int h=14;h<=17;h++) {
            var spec = new BuildingSpec();
            spec.setHeight(h);
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(17,17));
            spec.setExtra(Map.of("roofService",true,"layout",Map.of("entranceFacing",front.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            var plan = new OfficeBlockGenerator().generate(spec,START,null);
            plan.getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            assertTrue(plan.getDescription().contains("通风机组"),plan.getDescription());
            int rise = h+1-12;
            var side = front.rotateYCounterclockwise();
            var start = START.up(12).offset(side,-1).offset(front,-2);
            for (int j=0;j<=rise+1;j++) {
                var tread = start.offset(front,j).up(Math.min(j,rise));
                roofWalk(grid,tread);
                if (j>0 && j<=rise) {
                    assertEquals(front,grid.get(tread).get(Properties.HORIZONTAL_FACING));
                    assertFalse(grid.get(tread.down()).isAir());
                }
            }
            var door = start.up(rise+1).offset(front,rise+1).offset(side);
            assertTrue(grid.get(door).isOf(Blocks.OAK_DOOR));
            assertEquals(side,grid.get(door).get(Properties.HORIZONTAL_FACING));
            for (int j=2;j<=rise+1;j++)
                roofWalk(grid,start.up(rise).offset(front,j).offset(side,2));
            assertTrue(grid.get(start.up(rise+1).offset(side,2)).isOf(Blocks.IRON_BLOCK));
        }
    }

    @Test void curtainPanesFollowBothFacadeAxesBeforeConversion() {
        var spec = new BuildingSpec();
        spec.setFootprint(new com.formacraft.common.model.build.Footprint(15,11));
        spec.setHeight(14);
        spec.getStyleOptions().setWindowStyle("curtain");
        spec.getStyleOptions().setWindowRatio(1);
        var grid = new HashMap<BlockPos,BlockState>();
        new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        var sides = new java.util.HashSet<Direction>();
        grid.forEach((pos,state) -> {
            if (!state.isOf(Blocks.GLASS_PANE)) return;
            int x=pos.getX()-START.getX(), z=pos.getZ()-START.getZ();
            boolean alongX=Math.abs(z)==5;
            if (!alongX && Math.abs(x)!=7) return;
            assertFalse(alongX && Math.abs(x)==7, "corner post replaced by glass");
            sides.add(alongX ? (z>0 ? Direction.SOUTH : Direction.NORTH)
                    : (x>0 ? Direction.EAST : Direction.WEST));
            assertEquals(alongX,state.get(Properties.EAST));
            assertEquals(alongX,state.get(Properties.WEST));
            assertEquals(!alongX,state.get(Properties.SOUTH));
            assertEquals(!alongX,state.get(Properties.NORTH));
        });
        assertEquals(4,sides.size());
    }

    @Test void convertedBridgeEndsAndGlazingLeaveThePortalOpen() {
        var spec = new BuildingSpec();
        spec.setExtra(Map.of("count",2,"blockWidth",11,"blockDepth",9,"blockHeight",14,
                "spacing",18,"podiumY",2,"bridgeY",9,"layout",Map.of("entranceFacing","SOUTH")));
        spec.getStyleOptions().setWindowStyle("curtain");
        spec.getStyleOptions().setWindowRatio(1);
        var plan = new ModernOfficeCampusGenerator().generate(spec,START,null);
        var grid = new HashMap<BlockPos,BlockState>();
        ConnectedBlockStateResolver.apply(plan.getBlocks()).forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        for (int x=-4;x<=4;x++) {
            var deck = START.add(x,10,-9);
            walk(grid,deck);
            if (Math.abs(x)==4) continue;
            for (int side : new int[]{-1,1}) {
                var rail = grid.get(deck.up().add(0,0,side));
                assertTrue(rail.get(Properties.WEST) && rail.get(Properties.EAST));
                assertFalse(rail.get(Properties.NORTH) || rail.get(Properties.SOUTH));
            }
        }
        for (int x : new int[]{-4,4}) for (int side : new int[]{-1,1}) {
            var jamb = grid.get(START.add(x,12,-9+side));
            if (jamb.getBlock() instanceof net.minecraft.block.PaneBlock)
                assertFalse(jamb.get(side<0 ? Properties.SOUTH : Properties.NORTH));
        }
    }

    @Test void convertedPanesUseTheFacingSurfaceOfTheLastNeighbour() {
        var step = Blocks.OAK_STAIRS.getDefaultState();
        var writes = java.util.List.of(
                new PlannedBlock(START,Blocks.GLASS_PANE.getDefaultState()),
                new PlannedBlock(START.east(),Blocks.GLASS.getDefaultState()),
                new PlannedBlock(START.west(),Blocks.STONE.getDefaultState()),
                new PlannedBlock(START.west(),Blocks.STONE_SLAB.getDefaultState()),
                new PlannedBlock(START.north(),step.with(Properties.HORIZONTAL_FACING,Direction.SOUTH)),
                new PlannedBlock(START.south(),step.with(Properties.HORIZONTAL_FACING,Direction.SOUTH)));
        var pane = ConnectedBlockStateResolver.apply(writes).getFirst().getTargetState();
        assertTrue(pane.get(Properties.EAST));
        assertFalse(pane.get(Properties.WEST));
        assertTrue(pane.get(Properties.NORTH));
        assertFalse(pane.get(Properties.SOUTH));
    }

    @Test void bridgeRailMaterialsKeepTheirFinishAndOnlyConnectAlongTheSpan() {
        for (var material : java.util.List.of(Blocks.GLASS_PANE,Blocks.OAK_FENCE)) {
            var original = material.getDefaultState().with(Properties.WATERLOGGED,true);
            var eastWest = ConnectedBlockStateResolver.straightRun(original,true);
            var northSouth = ConnectedBlockStateResolver.straightRun(eastWest,false);
            assertTrue(eastWest.get(Properties.EAST) && eastWest.get(Properties.WEST));
            assertFalse(eastWest.get(Properties.NORTH) || eastWest.get(Properties.SOUTH));
            assertTrue(northSouth.get(Properties.NORTH) && northSouth.get(Properties.SOUTH));
            assertFalse(northSouth.get(Properties.EAST) || northSouth.get(Properties.WEST));
            assertTrue(northSouth.isOf(material) && northSouth.get(Properties.WATERLOGGED));
        }
        var solid = Blocks.SMOOTH_STONE.getDefaultState();
        assertSame(solid,ConnectedBlockStateResolver.straightRun(solid,true));
    }

    @Test void campusRoutesSurviveRotationAndTowerCount() {
        for (var front : Direction.Type.HORIZONTAL) for (int count=2; count<=6; count++)
            for (boolean bridges : new boolean[]{true,false}) {
                var spec = new BuildingSpec();
                spec.setExtra(Map.of("count",count,"blockWidth",11,"blockDepth",9,"blockHeight",14,
                        "spacing",18,"podiumY",2,"bridgeY",9,"bridges",bridges,
                        "layout",Map.of("entranceFacing",front.name())));
                var plan = new ModernOfficeCampusGenerator().generate(spec,START,null);
                var grid = new HashMap<BlockPos,BlockState>();
                plan.getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                var right = front.rotateYCounterclockwise();
                int[][] towers = {{-9,-9},{9,-9},{-9,9},{9,9},{-27,-9},{27,-9}};
                // The second row moves the approach eighteen cells farther forward.
                int podiumFront = (count >= 3 ? 9 : -9) + 4 + 6;
                for (int x=-10;x<=-8;x++) for (int run=1;run<=2;run++) {
                    var tread = START.offset(right,x).offset(front,podiumFront+run).up(3-run);
                    walk(grid,tread);
                    assertEquals(front.getOpposite(),grid.get(tread).get(Properties.HORIZONTAL_FACING));
                    assertFalse(grid.get(tread.down()).isAir());
                }
                for (int i=0; i<count; i++) {
                    var center = START.offset(right,towers[i][0]).offset(front,towers[i][1]).up(2);
                    for (int z=0; z<=5; z++) walk(grid,center.offset(front,z));
                    for (int h=4; h<=12; h+=4) {
                        walk(grid,center.up(h));
                        for (int j=0; j<4; j++) {
                            var step = center.offset(right,-2).offset(front,j-2).up(h-j);
                            assertInstanceOf(StairsBlock.class,grid.get(step).getBlock());
                            assertEquals(front.getOpposite(),grid.get(step).get(Properties.HORIZONTAL_FACING));
                            walk(grid,step);
                            if (j>0) assertTrue(grid.get(step.up(3)).isAir());
                        }
                    }
                }
                for (int[] link : new int[][]{{0,1},{0,2},{2,3},{4,0},{1,5}}) {
                    if (Math.max(link[0],link[1])>=count) continue;
                    int[] a=towers[link[0]], b=towers[link[1]];
                    boolean across = a[0]!=b[0];
                    int radius = across ? 5 : 4;
                    var dir = across ? right : front;
                    var from = START.offset(right,a[0]).offset(front,a[1]).up(10);
                    for (int k=radius; k<=18-radius; k++) {
                        var deck = from.offset(dir,k);
                        if (!bridges) {
                            if (k==9) assertTrue(grid.get(deck).isAir());
                            continue;
                        }
                        walk(grid,deck);
                        if (k>radius && k<18-radius) for (int sign : new int[]{-1,1}) {
                            var edge = deck.offset(dir.rotateYClockwise(),sign);
                            assertFalse(grid.get(edge).isAir());
                            var rail = grid.get(edge.up());
                            assertTrue(rail.isOf(Blocks.IRON_BARS));
                            boolean alongX = dir.getAxis() == Direction.Axis.X;
                            assertEquals(alongX,rail.get(Properties.EAST),edge.toString());
                            assertEquals(alongX,rail.get(Properties.WEST),edge.toString());
                            assertEquals(!alongX,rail.get(Properties.NORTH),edge.toString());
                            assertEquals(!alongX,rail.get(Properties.SOUTH),edge.toString());
                        }
                    }
                }
            }
    }

    @Test void crampedPairHasSupportedEntryAndBridgeAtHighestUsableFloor() {
        var spec = new BuildingSpec();
        spec.setExtra(Map.of("count",2,"blockWidth",13,"blockDepth",9,"blockHeight",14,
                "spacing",12,"podiumY",3,"bridgeY",18,"layout",Map.of("entranceFacing","SOUTH")));
        var grid = new HashMap<BlockPos,BlockState>();
        new ModernOfficeCampusGenerator().generate(spec,START,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        // Corrected odd spacing of 17 puts centers at -8 and +9.
        for (int x=-2; x<=3; x++) walk(grid,START.add(x,15,-8));
        for (int y=0; y<=3; y++) {
            assertFalse(grid.get(START.add(-8,y,0)).isAir());
            var step = START.add(-8,y,6-y);
            walk(grid,step);
            if (y>0) assertEquals(Direction.NORTH,grid.get(step).get(Properties.HORIZONTAL_FACING));
        }
        for (int z=-4; z<=2; z++) walk(grid,START.add(-8,3,z));
    }

    @Test void standaloneRespectsStairFlagAndClearance() {
        for (var front : Direction.Type.HORIZONTAL) for (boolean enabled : new boolean[]{true,false}) {
            var spec = new BuildingSpec();
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(9,11));
            spec.setHeight(17);
            var features = new com.formacraft.common.model.build.Features();
            features.setHasStairs(enabled);
            spec.setFeatures(features);
            spec.setExtra(Map.of("layout",Map.of("entranceFacing",front.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var axis = START.offset(front.rotateYClockwise(),2);
            for (int h=4; h<=12; h+=4) {
                assertFalse(grid.get(START.up(h)).isAir());
                for (int j=0; j<4; j++) {
                    var opening = axis.up(h).offset(front,j-2);
                    if (enabled) {
                        assertInstanceOf(StairsBlock.class,grid.get(opening.down(j)).getBlock());
                        if (j>0) assertTrue(grid.get(opening).isAir());
                    } else {
                        assertFalse(grid.get(opening).isAir());
                        assertFalse(grid.get(opening).getBlock() instanceof StairsBlock);
                    }
                }
            }
            assertFalse(grid.get(axis.up(16)).isAir());
        }
    }

    @Test void partitionsAndGalleryConnectEveryLanding() {
        for (var front : Direction.Type.HORIZONTAL)
            for (String plan : new String[]{"front_back","left_right","ring_corridor"})
                for (int width : new int[]{9,17}) for (double ratio : new double[]{0.25,0.8}) {
                    var spec = new BuildingSpec();
                    spec.setFootprint(new com.formacraft.common.model.build.Footprint(width,width+2));
                    spec.setHeight(14);
                    boolean ring = plan.equals("ring_corridor");
                    spec.setExtra(Map.of("layout",Map.of("entranceFacing",front.name(),"plan",plan,
                            "courtyard",ring,"courtyardRatio",ratio)));
                    var grid = new HashMap<BlockPos,BlockState>();
                    new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                            .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                    var run = plan.equals("front_back") ? front.rotateYCounterclockwise() : front;
                    var side = run == front ? front.rotateYClockwise() : front.getOpposite();
                    int r = width/2;
                    var axis = START.offset(side,side.getAxis()==Direction.Axis.X ? r-1 : r);
                    for (int h=0; h<=12; h+=4) {
                        var level = START.up(h);
                        var start = level.offset(front,front.getAxis()==Direction.Axis.X ? r-1 : r);
                        var seen = new java.util.HashSet<BlockPos>();
                        var queue = new java.util.ArrayDeque<BlockPos>();
                        queue.add(start);
                        while (!queue.isEmpty()) {
                            var pos = queue.remove();
                            if (!grid.containsKey(pos) || grid.get(pos).isAir()
                                    || grid.get(pos).getBlock() instanceof StairsBlock
                                    || grid.containsKey(pos.up()) && !grid.get(pos.up()).isAir()
                                    || grid.containsKey(pos.up(2)) && !grid.get(pos.up(2)).isAir()
                                    || !seen.add(pos)) continue;
                            for (var dir : Direction.Type.HORIZONTAL) queue.add(pos.offset(dir));
                        }
                        String context = plan+" "+front+" "+width+" "+ratio+" "+h;
                        assertTrue(seen.contains(start),context);
                        if (ring) assertFalse(grid.containsKey(level) && !grid.get(level).isAir());
                        if (h>0) assertTrue(seen.contains(axis.up(h).offset(run,-3)),context);
                        if (h<12) {
                            assertTrue(seen.contains(axis.up(h).offset(run,2)),context);
                            for (int j=0;j<4;j++) {
                                var step = axis.up(h+4-j).offset(run,j-2);
                                assertInstanceOf(StairsBlock.class,grid.get(step).getBlock());
                                for (int dy=1;dy<=2;dy++)
                                    assertTrue(!grid.containsKey(step.up(dy)) || grid.get(step.up(dy)).isAir(),context);
                            }
                        }
                        for (int x : new int[]{1-r,r-1}) for (int z : new int[]{-r,r})
                            assertTrue(seen.contains(level.add(x,0,z)),context);
                    }
                }
    }

    @Test void bspRoomsReachCore() {
        for (var front : Direction.Type.HORIZONTAL) for (int width : new int[]{11,19,25,35})
            for (int core : new int[]{4,6,10}) {
                checkBsp(front,width,core,"NONE");
            }
    }

    @Test void furnishedRoomsKeepWindowsAndRoutesClear() {
        for (var front : Direction.Type.HORIZONTAL)
            for (String use : new String[]{"OFFICE","MEETING","ARCHIVE"})
                checkBsp(front,35,6,use);
    }

    @Test void mixedOfficeRoomsStayAccessible() {
        for (var front : Direction.Type.HORIZONTAL) checkBsp(front,35,6,"MIXED");
    }

    private void checkBsp(Direction front, int width, int core, String use) {
                var spec = new BuildingSpec();
                spec.setFootprint(new com.formacraft.common.model.build.Footprint(width,23));
                spec.setHeight(14);
                spec.setExtra(Map.of("layout",Map.of("entranceFacing",front.name()),
                        "floor_plan_logic",Map.of("core_w",core,"core_d",core,"room_min_size",use.equals("MIXED") ? 5 : 3,
                                "partition_style","DENSE_GRID","corridor_width",1,"furnishing",use)));
                var grid = new HashMap<BlockPos,BlockState>();
                new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                        .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                var air = net.minecraft.block.Blocks.AIR.getDefaultState();
        String context = front+" "+width+" "+core+" "+use;
        if (use.equals("MIXED")) {
            assertTrue(grid.values().stream().anyMatch(v -> v.isOf(net.minecraft.block.Blocks.CARTOGRAPHY_TABLE)),context);
            assertTrue(grid.values().stream().anyMatch(v -> v.isOf(net.minecraft.block.Blocks.SMOOTH_STONE_SLAB)),context);
            assertFalse(grid.entrySet().stream().anyMatch(e -> e.getKey().getY() == START.getY()+1
                    && e.getValue().isOf(net.minecraft.block.Blocks.BOOKSHELF)),context);
        }
        var expected = switch (use) {
            case "OFFICE" -> net.minecraft.block.Blocks.CARTOGRAPHY_TABLE;
            case "MEETING" -> net.minecraft.block.Blocks.SMOOTH_STONE_SLAB;
            default -> net.minecraft.block.Blocks.BOOKSHELF;
        };
        if (!use.equals("NONE")) {
            assertTrue(grid.values().stream().anyMatch(state -> state.isOf(expected)),context);
            assertTrue(grid.getOrDefault(START.add(1-width/2,2,-10),air).isAir(),context);
            assertTrue(grid.entrySet().stream().anyMatch(e -> e.getValue().isOf(expected)
                    && grid.getOrDefault(e.getKey().up(2),air).isOf(net.minecraft.block.Blocks.SEA_LANTERN)),context);
            if (use.equals("MEETING")) {
                for (var e : grid.entrySet()) {
                    if (!e.getValue().isOf(expected)) continue;
                    int supports = 0;
                    for (var dir : Direction.Type.HORIZONTAL) {
                        var neighbor = grid.getOrDefault(e.getKey().offset(dir),air);
                        if (neighbor.isOf(expected) || neighbor.isOf(net.minecraft.block.Blocks.SMOOTH_STONE)) supports++;
                    }
                    assertEquals(2,supports,context);
                }
            }
            for (int i=4;i<(front.getAxis()==Direction.Axis.X ? width/2 : 11);i++)
                assertTrue(grid.getOrDefault(START.up().offset(front,i),air).isAir(),context);
        } else assertFalse(grid.values().stream().anyMatch(state -> state.isOf(expected)),context);
        for (int h=0; h<=12; h+=4) {
            var level = START.up(h);
            var free = new java.util.HashSet<BlockPos>();
            for (int x=1-width/2; x<width/2; x++) for (int z=-10; z<=10; z++) {
                var pos = level.add(x,0,z);
                if (!grid.get(pos).isAir() && !(grid.get(pos).getBlock() instanceof StairsBlock)
                        && grid.getOrDefault(pos.up(),air).isAir()
                        && grid.getOrDefault(pos.up(2),air).isAir()) free.add(pos);
            }
            assertTrue(free.contains(level),context);
            if (h==0) assertTrue(free.contains(level.offset(front,
                    front.getAxis()==Direction.Axis.X ? width/2-1 : 10)),context);
            if (h>0) assertTrue(free.contains(level.add(0,0,-2)),context);
            if (h<12) {
                assertTrue(free.contains(level.add(0,0,1)),context);
                for (int j=0; j<4; j++) {
                    var step = level.add(-1,4-j,j-2);
                    assertInstanceOf(StairsBlock.class,grid.get(step).getBlock());
                    assertEquals(Direction.NORTH,grid.get(step).get(Properties.HORIZONTAL_FACING));
                    walk(grid,step);
                }
            }
            var queue = new java.util.ArrayDeque<BlockPos>();
            queue.add(level);
            while (!queue.isEmpty()) {
                var pos = queue.remove();
                if (free.remove(pos)) for (var dir : Direction.Type.HORIZONTAL) queue.add(pos.offset(dir));
            }
            assertTrue(free.isEmpty(),() -> context+" "+free.stream().limit(3).toList());
        }
    }

    @Test void facadeFollowsPartitionsAndFloorLevels() {
        for (var front : Direction.Type.HORIZONTAL) for (var style : new String[]{"pane","curtain"})
            for (boolean windows : new boolean[]{false,true}) for (int height : new int[]{13,14}) {
                var spec = new BuildingSpec();
                spec.setFootprint(new com.formacraft.common.model.build.Footprint(25,19));
                spec.setHeight(height);
                var options = new com.formacraft.common.model.build.StyleOptions();
                options.setWindowStyle(style);
                spec.setStyleOptions(options);
                var features = new com.formacraft.common.model.build.Features();
                features.setHasWindows(windows);
                spec.setFeatures(features);
                var materials = new com.formacraft.common.model.build.Materials();
                materials.setWindow("minecraft:cyan_stained_glass");
                materials.setWall("minecraft:bricks");
                spec.setMaterials(materials);
                spec.setExtra(Map.of("layout",Map.of("entranceFacing",front.name()),
                        "floor_plan_logic",Map.of("partition_style","DENSE_GRID","room_min_size",3)));
                var grid = new HashMap<BlockPos,BlockState>();
                new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                        .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                int endpoints = 0;
                for (var side : Direction.Type.HORIZONTAL) {
                    boolean ns = side.getAxis()==Direction.Axis.Z;
                    int span = ns ? 12 : 9;
                    var middle = START.offset(side,ns ? 9 : 12);
                    for (int y=0; y<=height; y++) {
                        int count = 0;
                        for (int i=-span; i<=span; i++) {
                            var pos = middle.offset(side.rotateYClockwise(),i).up(y);
                            var state = grid.get(pos);
                            boolean glazed = state.isOf(net.minecraft.block.Blocks.CYAN_STAINED_GLASS);
                            if (glazed) count++;
                            if (y%4==0 || Math.abs(i)==span)
                                assertTrue(state.isOf(net.minecraft.block.Blocks.BRICKS),pos.toString());
                            if (y%4==2 && grid.getOrDefault(pos.offset(side.getOpposite()),
                                    net.minecraft.block.Blocks.AIR.getDefaultState()).isOf(net.minecraft.block.Blocks.BRICKS)) {
                                endpoints++;
                                assertFalse(glazed);
                                assertFalse(grid.get(pos.down()).isOf(net.minecraft.block.Blocks.CYAN_STAINED_GLASS));
                            }
                            if (side==front && Math.abs(i)==1 && y<=2)
                                assertTrue(state.isOf(net.minecraft.block.Blocks.BRICKS));
                        }
                        boolean band = y%4==2 || (style.equals("curtain") && y%4==1 && y<height);
                        assertEquals(windows && band,count>0,side+" "+y);
                    }
                }
                assertTrue(endpoints>0);
            }
    }

    @Test void campusTowersInheritWindowFlag() {
        var spec = new BuildingSpec();
        spec.setExtra(Map.of("count",2,"blockWidth",11,"blockDepth",9,"blockHeight",14,
                "spacing",18,"podiumY",1,"layout",Map.of("entranceFacing","SOUTH")));
        var features = new com.formacraft.common.model.build.Features();
        spec.setFeatures(features);
        for (boolean enabled : new boolean[]{true,false}) {
            features.setHasWindows(enabled);
            var grid = new HashMap<BlockPos,BlockState>();
            new ModernOfficeCampusGenerator().generate(spec,START,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            for (int x : new int[]{-9,9}) {
                var rear = START.add(x,3,-13);
                assertEquals(enabled,!grid.get(rear).equals(grid.get(rear.up(2))));
            }
        }
    }

    @Test void facadeRhythmTracksRatioAndStripedTrim() {
        for (int width : new int[]{9,13,19,25,31}) {
            int previous = -1;
            for (double ratio : new double[]{0,0.3,0.6,1}) {
                var spec = new BuildingSpec();
                spec.setFootprint(new com.formacraft.common.model.build.Footprint(width,11));
                spec.setHeight(14);
                var options = new com.formacraft.common.model.build.StyleOptions();
                options.setWindowRatio(ratio);
                options.setWallPattern("striped");
                spec.setStyleOptions(options);
                var materials = new com.formacraft.common.model.build.Materials();
                materials.setWindow("minecraft:cyan_stained_glass");
                materials.setWall("minecraft:bricks");
                materials.setFoundation("minecraft:basalt");
                materials.setFloor(width == 9 ? "minecraft:stone_slab" : "minecraft:smooth_stone");
                spec.setMaterials(materials);
                var grid = new HashMap<BlockPos,BlockState>();
                new OfficeBlockGenerator().generate(spec,START,null).getBlocks()
                        .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                int count = 0;
                var rear = START.north(5);
                for (int x=-width/2; x<=width/2; x++) {
                    var column = rear.east(x);
                    assertTrue(grid.get(column).isOf(net.minecraft.block.Blocks.BASALT));
                    for (int y : new int[]{4,12})
                        assertTrue(grid.get(column.up(y)).isOf(width == 9 ? net.minecraft.block.Blocks.BRICKS
                                : net.minecraft.block.Blocks.SMOOTH_STONE));
                    assertTrue(grid.get(column.up(8)).isOf(net.minecraft.block.Blocks.BRICKS));
                    var state = grid.get(column.up(6));
                    assertEquals(state,grid.get(rear.west(x).up(6)));
                    assertEquals(state,grid.get(column.up(10)));
                    if (state.isOf(net.minecraft.block.Blocks.CYAN_STAINED_GLASS)) count++;
                }
                assertTrue(count >= previous);
                if (ratio==0) assertEquals(0,count);
                else if (ratio==1) assertEquals(width-2,count);
                else assertTrue(count>0 && count<width-2);
                previous = count;
            }
        }
    }

    private static void walk(Map<BlockPos,BlockState> grid, BlockPos floor) {
        assertFalse(grid.get(floor).isAir(),floor.toString());
        assertTrue(grid.get(floor.up()).isAir(),floor.toString());
        assertTrue(grid.get(floor.up(2)).isAir(),floor.toString());
    }
}
