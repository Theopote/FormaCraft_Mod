package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.*;
import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.*;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseFrontageTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    private static final BlockPos BASE = new BlockPos(-23,63,17);

    @Test void balconyAndPorchAccess() {
        for (var side : Direction.Type.HORIZONTAL) for (int w : new int[]{6,11,16})
            for (var plan : List.of("none","front_back","left_right","ring_corridor"))
                for (var style : List.of("double","arched")) check(side,w,plan,style,2,true);
    }

    @Test void balconyRequiresUpperFloorAndOptIn() {
        check(Direction.SOUTH,11,"none","double",1,true);
        check(Direction.NORTH,11,"none","double",2,false);
    }

    private void check(Direction side,int w,String plan,String style,int floors,boolean enabled) {
        int d = w+2;
        var spec = new BuildingSpec();
        spec.setFootprint(new Footprint(w,d));
        spec.setHeight(9);
        spec.setFloors(floors);
        spec.setStyle(BuildingStyle.MODERN);
        var flags = new Features();
        flags.setHasBalcony(enabled);
        spec.setFeatures(flags);
        spec.getStyleOptions().setDoorStyle(style);
        spec.setExtra(Map.of("anchorMode","corner","furnishing","MIXED",
                "layout",Map.of("plan",plan,"entranceFacing",side.name(),"courtyard",plan.equals("ring_corridor"))));
        var grid = new HashMap<BlockPos,BlockState>();
        new HouseGenerator().generate(spec,BASE,null).getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        boolean ns = side.getAxis()==Direction.Axis.Z;
        var axis = ns ? Direction.EAST : Direction.SOUTH;
        var door = BASE.add(ns ? w/2 : side==Direction.WEST ? 0 : w-1,0,
                !ns ? d/2 : side==Direction.NORTH ? 0 : d-1);
        String context = side+" "+w+" "+plan+" "+style;
        for (int i=-1;i<=0;i++) for (int y=1;y<=2;y++) {
            var p=door.offset(axis,i).up(y);
            assertInstanceOf(DoorBlock.class,grid.get(p).getBlock(),context);
            for (int j=1;j<=2;j++) assertTrue(grid.getOrDefault(p.offset(side,j),Blocks.AIR.getDefaultState()).isAir(),context);
        }
        var upper = new ArrayList<BlockPos>();
        for (int y=3;y<9;y++) if (grid.get(door.up(y)).getBlock() instanceof DoorBlock) upper.add(door.up(y));
        if (!enabled || floors==1) { assertTrue(upper.isEmpty()); return; }
        assertEquals(2,upper.size(),context);
        var deck = upper.getFirst().down();
        for (int y=1;y<=2;y++) {
            assertEquals(y==1 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER,
                    grid.get(deck.up(y)).get(Properties.DOUBLE_BLOCK_HALF));
            assertTrue(grid.get(deck.up(y).offset(side.getOpposite())).isAir(),context);
        }
        for (int i=-2;i<=2;i++) for (int j=1;j<=2;j++) {
            var p = deck.offset(axis,i).offset(side,j);
            assertFalse(grid.get(p).isAir());
            if (j==2 || Math.abs(i)==2) {
                var fence = grid.get(p.up());
                assertInstanceOf(FenceBlock.class,fence.getBlock());
                int links = 0;
                for (var prop : List.of(Properties.NORTH,Properties.SOUTH,Properties.WEST,Properties.EAST))
                    if (fence.get(prop)) links++;
                assertEquals(j==2 ? 2 : 1,links);
            }
            else assertTrue(grid.get(p.up()).isAir() && grid.get(p.up(2)).isAir());
        }
    }

    @Test void courtyardPathsRemainOpen() {
        for (int size : new int[]{9,14,19}) for (var front : Direction.Type.HORIZONTAL) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(size,size));
            spec.setHeight(10);
            spec.setFloors(2);
            spec.setFeatures(new Features());
            spec.setExtra(Map.of("anchorMode","corner","publicSpace","plaza","furnishing","MIXED",
                    "layout",Map.of("plan","ring_corridor","courtyard",true,"entranceFacing",front.name())));
            var court = HouseLayoutGenerator.resolveLayout(spec,size,size).courtyard();
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            int flowers=0;
            for (int x=court.x0();x<=court.x1();x++) for (int z=court.z0();z<=court.z1();z++) {
                var pos = BASE.add(x,0,z);
                assertFalse(grid.get(pos).isAir());
                if (x==size/2 || z==size/2) assertTrue(grid.get(pos.up()).isAir());
                if (grid.get(pos.up()).isOf(Blocks.AZURE_BLUET)) {
                    flowers++;
                    assertTrue(grid.get(pos).isOf(Blocks.MOSS_BLOCK));
                }
                for (int y=2;y<=10;y++) assertTrue(grid.get(pos.up(y)).isAir());
            }
            assertEquals(4,flowers);
        }
    }

    @Test void tallUpperRoomDoesNotRepeatWindowsAboveOccupiedFloors() {
        var spec = new BuildingSpec();
        spec.setFootprint(new Footprint(13,15));
        spec.setHeight(15);
        spec.setFloors(2);
        spec.setStyle(BuildingStyle.MODERN);
        spec.setFeatures(new Features());
        spec.getStyleOptions().setWindowRatio(0.9);
        spec.setExtra(Map.of("anchorMode","corner"));
        var grid = new HashMap<BlockPos,BlockState>();
        new HouseGenerator().generate(spec,BASE,null).getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        int rise = grid.entrySet().stream().filter(e -> e.getValue().isOf(Blocks.OAK_STAIRS))
                .mapToInt(e -> e.getKey().getY()-BASE.getY()).filter(y -> y<10).max().orElseThrow();
        int windows=0;
        for (int y=0;y<15;y++) for (int x=0;x<13;x++) for (int z=0;z<15;z++) {
            if (x!=0 && x!=12 && z!=0 && z!=14) continue;
            var state = grid.get(BASE.add(x,y,z));
            if (state.isOf(Blocks.GLASS_PANE) || state.isOf(Blocks.GLASS)) {
                windows++;
                assertTrue(y==1 || y==2 || y==rise+1 || y==rise+2);
            }
        }
        assertTrue(windows>0);
    }

    @Test void portalFramesSpanTheActualOpening() {
        for (var side : Direction.Type.HORIZONTAL)
            for (var profile : List.of("Modern_International", "Japanese_Traditional",
                    "Chinese_Imperial_Official", "Medieval_Castle"))
                for (var style : List.of("single", "double", "arched", "none")) {
                    var spec = new BuildingSpec();
                    spec.setFootprint(new Footprint(17,15));
                    spec.setHeight(11);
                    spec.setFloors(1);
                    spec.setFeatures(new Features());
                    spec.setStyle(BuildingStyle.MODERN);
                    spec.getStyleOptions().setDoorStyle(style);
                    spec.setExtra(new HashMap<>(Map.of("anchorMode","corner","styleProfileId",profile,
                            "lighting","none","layout",Map.of("entranceFacing",side.name()))));
                    var grid = new HashMap<BlockPos,BlockState>();
                    new HouseGenerator().generate(spec,BASE,null).getBlocks()
                            .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                    boolean ns = side.getAxis() == Direction.Axis.Z;
                    var axis = ns ? Direction.EAST : Direction.SOUTH;
                    var front = BASE.add(8,0,7).offset(side,ns ? 8 : 9);
                    String context = profile + " " + side + " " + style;
                    int top = profile.startsWith("Chinese") ? 5 : profile.startsWith("Japanese") ? 4 : 3;
                    int left = style.equals("single") ? -1 : -2;
                    var air = Blocks.AIR.getDefaultState();
                    if (style.equals("none")) {
                        assertTrue(grid.getOrDefault(front.up(top),air).isAir(),context);
                        continue;
                    }
                    for (int i = left; i <= 1; i++) {
                        var p = front.offset(axis,i);
                        assertFalse(grid.getOrDefault(p.up(top),air).isAir(),context + " beam " + i);
                        for (int y = 1; y <= 2; y++)
                            assertEquals(i > left && i < 1,grid.getOrDefault(p.up(y),air).isAir(),
                                    context + " post " + i + " y=" + y);
                    }
                }
    }

    @Test void gothicPortalLeavesUpperFacadeIntact() {
        for (var side : Direction.Type.HORIZONTAL) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(17,17));
            spec.setHeight(10);
            spec.setFloors(2);
            spec.setFeatures(new Features());
            spec.setStyle(BuildingStyle.MODERN);
            spec.setExtra(new HashMap<>(Map.of("anchorMode","corner","styleProfileId","Gothic_Cathedral",
                    "lighting","none","layout",Map.of("entranceFacing",side.name()))));
            var center = BASE.add(8,0,8).offset(side,8);
            var axis = side.getAxis()==Direction.Axis.Z ? Direction.EAST : Direction.SOUTH;
            var plain = new HashMap<BlockPos,BlockState>();
            var framed = new HashMap<BlockPos,BlockState>();
            spec.getStyleOptions().setDoorStyle("none");
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> plain.put(c.getPos(),c.getTargetState()));
            spec.getStyleOptions().setDoorStyle("double");
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> framed.put(c.getPos(),c.getTargetState()));
            for (int i = -2; i <= 1; i++) {
                var p = center.offset(axis,i);
                if (i == -1 || i == 0) assertInstanceOf(DoorBlock.class,framed.get(p.up()).getBlock());
                for (int y = 5; y <= 8; y++)
                    assertEquals(plain.get(p.up(y)),framed.get(p.up(y)),side + " " + i + " y=" + y);
            }
        }
    }

    @Test void plinthSurvivesWallWindowAndCornerPasses() {
        for (var side : Direction.Type.HORIZONTAL) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(16,13));
            spec.setHeight(11);
            spec.setFloors(2);
            spec.setStyle(BuildingStyle.DEFAULT);
            spec.setFeatures(new Features());
            spec.getStyleOptions().setDoorStyle("double");
            var materials = new Materials();
            materials.setFoundation("minecraft:gold_block");
            materials.setWall("minecraft:blue_concrete");
            materials.setWindow("minecraft:magenta_stained_glass");
            spec.setMaterials(materials);
            spec.setExtra(Map.of("anchorMode","corner","layout",Map.of("entranceFacing",side.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            int windows = 0;
            for (int x=0; x<16; x++) for (int z=0; z<13; z++) {
                if (x!=0 && x!=15 && z!=0 && z!=12) continue;
                var p = BASE.add(x,0,z);
                assertTrue(grid.get(p).isOf(Blocks.GOLD_BLOCK),side+" "+p+" "+grid.get(p));
                if (grid.get(p.up()).isOf(Blocks.MAGENTA_STAINED_GLASS)) windows++;
            }
            assertTrue(windows > 0);
        }
    }

    @Test void horizontalBandsFollowOccupiedFloorsAndTurnAtCorners() {
        for (int height : new int[]{6, 15}) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(13,15));
            spec.setHeight(height);
            spec.setFloors(2);
            spec.setStyle(BuildingStyle.MODERN);
            spec.setFeatures(new Features());
            spec.setExtra(Map.of("anchorMode","corner"));
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            for (int x=0; x<13; x++) for (int z=0; z<15; z++) {
                boolean edgeX = x==0 || x==12;
                boolean edgeZ = z==0 || z==14;
                if (!edgeX && !edgeZ) continue;
                var p = BASE.add(x,0,z);
                for (int y : new int[]{3,height-1})
                    assertTrue(grid.get(p.up(y)).isOf(Blocks.BLACK_CONCRETE),
                            p.up(y)+" "+grid.get(p.up(y)));
                if (edgeX && edgeZ) {
                    for (int y=1; y<height-1; y++) {
                        if (y==3) continue;
                        assertTrue(grid.get(p.up(y)).isOf(Blocks.QUARTZ_PILLAR),
                                p.up(y)+" "+grid.get(p.up(y)));
                    }
                }
            }
        }
    }

    @Test void balconySharesPorchSupportsAndKeepsEntranceLanterns() {
        for (var side : Direction.Type.HORIZONTAL)
            for (var style : List.of("single","double","arched")) {
                var spec = new BuildingSpec();
                spec.setFootprint(new Footprint(17,15));
                spec.setHeight(11);
                spec.setFloors(2);
                spec.setStyle(BuildingStyle.MODERN);
                var flags = new Features();
                flags.setHasBalcony(true);
                spec.setFeatures(flags);
                spec.getStyleOptions().setDoorStyle(style);
                spec.setExtra(new HashMap<>(Map.of("anchorMode","corner","styleProfileId","Modern_International",
                        "lighting","door","lightingType","lantern","layout",Map.of("entranceFacing",side.name()))));
                var grid = new HashMap<BlockPos,BlockState>();
                new HouseGenerator().generate(spec,BASE,null).getBlocks()
                        .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                boolean ns = side.getAxis()==Direction.Axis.Z;
                var axis = ns ? Direction.EAST : Direction.SOUTH;
                var porch = BASE.add(8,0,7).offset(side,ns ? 8 : 9);
                var air = Blocks.AIR.getDefaultState();
                int rise = 0;
                for (int y=3;y<10;y++)
                    if (grid.getOrDefault(porch.offset(side).up(y+1),air).getBlock() instanceof FenceBlock) rise=y;
                assertTrue(rise>=3,side+" "+style);
                for (int i=-2;i<=2;i++) {
                    var p = porch.offset(axis,i);
                    boolean post = i==1 || i==(style.equals("single") ? -1 : -2);
                    for (int y=1;y<rise;y++) {
                        boolean canopy = y==3 && (i==0 || (i==-1 && !style.equals("single")));
                        assertEquals(post || canopy,!grid.getOrDefault(p.up(y),air).isAir(),
                                side+" "+style+" "+i+" y="+y);
                    }
                }
                for (int i : new int[]{-3,3}) {
                    var p = porch.offset(axis,i);
                    assertInstanceOf(FenceBlock.class,grid.getOrDefault(p.up(),air).getBlock());
                    assertTrue(grid.getOrDefault(p.up(2),air).isOf(Blocks.LANTERN));
                }
            }
    }

    @Test void compactBalconiesKeepLanternsWithinFrontage() {
        for (int width : new int[]{6,7,8}) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(width,11));
            spec.setHeight(9);
            spec.setFloors(2);
            spec.setStyle(BuildingStyle.MODERN);
            var flags = new Features();
            flags.setHasBalcony(true);
            spec.setFeatures(flags);
            spec.getStyleOptions().setDoorStyle("double");
            spec.setExtra(Map.of("anchorMode","corner","lightingType","lantern"));
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            int lights = 0;
            for (int x=-1;x<=width;x++) {
                var p = BASE.add(x,2,-1);
                if (!grid.getOrDefault(p,Blocks.AIR.getDefaultState()).isOf(Blocks.LANTERN)) continue;
                assertTrue(x>=0 && x<width && Math.abs(x-width/2)>2);
                assertInstanceOf(FenceBlock.class,grid.get(p.down()).getBlock());
                lights++;
            }
            assertEquals(width==6 ? 1 : 2, lights, "width="+width);
            for (int dx : new int[]{-2,2}) {
                var post = BASE.add(width/2+dx,1,-1);
                assertTrue(grid.get(post).isOf(Blocks.QUARTZ_PILLAR));
                assertTrue(grid.get(post.up()).isOf(Blocks.QUARTZ_PILLAR));
            }
        }
    }

    @Test void balconyFitsFrontageAndRestoresLightingWhenBlocked() {
        for (var side : Direction.Type.HORIZONTAL) for (int radius : new int[]{3,2,0}) {
            checkBalconyProjection(side, radius, 2);
            if (radius < 3) checkBalconyProjection(side, radius, 1);
        }
    }

    private void checkBalconyProjection(Direction side, int radius, int row) {
        boolean ns = side.getAxis()==Direction.Axis.Z;
        var axis = ns ? Direction.EAST : Direction.SOUTH;
        var spec = new BuildingSpec();
        spec.setFootprint(new Footprint(ns ? 21 : 13, ns ? 13 : 21));
        spec.setHeight(10);
        spec.setFloors(2);
        spec.setStyle(BuildingStyle.MODERN);
        var flags = new Features();
        flags.setHasBalcony(true);
        spec.setFeatures(flags);
        spec.setExtra(Map.of("anchorMode","corner","lightingType","lantern",
                "layout",Map.of("entranceFacing",side.name())));
        var door = BASE.add(ns ? 10 : 6,0,ns ? 6 : 10).offset(side,6);
        var request = new FormaRequest();
        if (radius < 3) {
            var obstacle = door.offset(side,row).offset(axis,radius==2 ? 3 : 0).up(5);
            request.setProtectedZones(List.of(new ProtectedZone(obstacle,obstacle)));
        }
        var grid = new HashMap<BlockPos,BlockState>();
        var house = BuildConstraintContext.withRequest(request,
                () -> new HouseGenerator().generate(spec,BASE,null));
        if (radius < 3) {
            var zone = request.getProtectedZones().getFirst();
            assertFalse(house.getBlocks().stream().anyMatch(c -> zone.contains(c.getPos())),side.name());
        }
        house.getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        var air = Blocks.AIR.getDefaultState();
        String context = side+" radius="+radius;
        assertEquals(radius>0,grid.get(door.up(4)).getBlock() instanceof DoorBlock,context);
        for (int i=-3;i<=3;i++) {
            var outer = door.offset(side,2).offset(axis,i).up(3);
            boolean present = radius>0 && Math.abs(i)<=radius;
            assertEquals(present,!grid.getOrDefault(outer,air).isAir(),context);
            assertEquals(present,grid.getOrDefault(outer.up(),air).getBlock() instanceof FenceBlock,context);
        }
        int offset = radius==0 ? 2 : radius+1;
        for (int i : new int[]{-offset,offset})
            assertTrue(grid.getOrDefault(door.offset(side).offset(axis,i).up(2),air).isOf(Blocks.LANTERN),context);
    }

    @Test void lowBalconyCannotCutThroughEaves() {
        for (String roof : List.of("flat", "gable", "hipped", "xie_shan")) {
            checkEaveClearance(roof);
        }
    }

    private void checkEaveClearance(String roof) {
        for (var side : Direction.Type.HORIZONTAL) for (int height : new int[]{6,7}) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(13,13));
            spec.setHeight(height);
            spec.setFloors(2);
            spec.setStyle(BuildingStyle.MODERN);
            var flags = new Features();
            flags.setHasBalcony(true);
            spec.setFeatures(flags);
            spec.getStyleOptions().setRoofType(roof);
            spec.setExtra(Map.of("anchorMode","corner","layout",Map.of("entranceFacing",side.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var door = BASE.add(6,0,6).offset(side,6);
            var axis = side.rotateYClockwise();
            for (int i=-2;i<=2;i++) {
                var edge = door.offset(side).offset(axis,i).up(height-1);
                assertInstanceOf(SlabBlock.class,grid.get(edge).getBlock(),roof+" "+side+" height="+height);
            }
            assertEquals(height==7,grid.get(door.up(4)).getBlock() instanceof DoorBlock);
            assertEquals(height==7,grid.getOrDefault(door.offset(side,2).up(4),
                    Blocks.AIR.getDefaultState()).getBlock() instanceof FenceBlock);
        }
    }
}
