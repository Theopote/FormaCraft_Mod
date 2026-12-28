package com.formacraft.server.compiler;

import com.formacraft.server.generation.typology.builder.CourtyardCompoundBuilder;
import com.formacraft.server.generation.typology.builder.ChineseCourtyardGalleryGenerator;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChineseCourtyardGalleryTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos ORIGIN=new BlockPos(80,64,-120);
    private static Map<BlockPos,BlockState> states(Map<String,Object> params) {
        var result=new HashMap<BlockPos,BlockState>();
        CourtyardCompoundBuilder.generate(params,ORIGIN,null,null).getBlocks()
                .forEach(b->result.put(b.getPos(),b.getTargetState()));
        return result;
    }
    private static boolean air(Map<BlockPos,BlockState> states,BlockPos p) { return states.get(p)==null||states.get(p).isAir(); }
    private static boolean walkable(Map<BlockPos,BlockState> states,BlockPos p) {
        return !air(states,p)&&air(states,p.up())&&air(states,p.up(2));
    }

    @Test void branchShouldersJoinBothBeamsWithoutBlockingTheWalkway() {
        for (int h:new int[]{2,3}) {
            var ring=new ChineseCourtyardGalleryGenerator.Ring(-9,9,-8,8,h);
            var doors=List.of(new BlockPos(-16,0,1),new BlockPos(16,0,-1),
                    new BlockPos(1,0,-15),new BlockPos(-1,0,15));
            var grid=new HashMap<BlockPos,BlockState>();
            ChineseCourtyardGalleryGenerator.generate(ring,doors,List.of(),ORIGIN,3,
                    Blocks.STONE.getDefaultState(),Blocks.ACACIA_LOG.getDefaultState(),
                    Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState())
                    .forEach(b->grid.put(b.getPos(),b.getTargetState()));
            for (int side:new int[]{-1,1}) for (int lane:new int[]{-1,1}) {
                var front=ORIGIN.add(-side+lane*h,0,side*(8+h));
                var flank=ORIGIN.add(side*(9+h),0,-side+lane*h);
                for (var pos:List.of(front,flank)) {
                    assertTrue(walkable(grid,pos));
                    assertTrue(air(grid,pos.up(3)));
                    assertTrue(grid.get(pos.up(5)).isOf(Blocks.BRICKS));
                    var beam=grid.get(pos.up(4));
                    assertTrue(beam.isOf(Blocks.BIRCH_LOG));
                    var axis=pos.equals(front)?Direction.Axis.X:Direction.Axis.Z;
                    assertEquals(axis,beam.get(net.minecraft.state.property.Properties.AXIS));
                    assertTrue(grid.get(pos.up(4).add(pos.equals(front)?lane:0,0,pos.equals(front)?0:lane)).isOf(Blocks.BIRCH_LOG));
                    assertTrue(grid.get(pos.up(4).add(pos.equals(front)?0:side,0,pos.equals(front)?side:0))
                            .isOf(Blocks.BIRCH_LOG));
                }
            }
        }
    }

    @Test void galleryCornerJointsReceiveBothBeamRunsAbovePosts() {
        var axis=net.minecraft.state.property.Properties.AXIS;
        for(int h:new int[]{2,3}) {
            var ring=new ChineseCourtyardGalleryGenerator.Ring(-12,12,-10,10,h);
            var grid=new HashMap<BlockPos,BlockState>();
            ChineseCourtyardGalleryGenerator.generate(ring,List.of(),List.of(),ORIGIN,3,
                    Blocks.STONE.getDefaultState(),Blocks.ACACIA_LOG.getDefaultState(),
                    Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState())
                    .forEach(b->grid.put(b.getPos(),b.getTargetState()));
            for(int x:new int[]{-1,1}) for(int z:new int[]{-1,1}) for(int offset:new int[]{-h,h}) {
                var joint=ORIGIN.add(x*(12+offset),4,z*(10+offset));
                assertTrue(grid.get(joint.down()).isOf(Blocks.ACACIA_LOG));
                assertEquals(Direction.Axis.Y,grid.get(joint).get(axis),joint.toString());
                assertEquals(Direction.Axis.X,grid.get(joint.add(-x,0,0)).get(axis));
                assertEquals(Direction.Axis.Z,grid.get(joint.add(0,0,-z)).get(axis));
                assertTrue(grid.get(joint.up()).isOf(Blocks.BRICKS));
            }
        }
    }

    @Test void galleryRidgeClosesAtCornersAndBranchesOnlyAtDoorAxes() {
        for(int half:new int[]{2,3}) {
            var ring=new ChineseCourtyardGalleryGenerator.Ring(-9,9,-7,7,half);
            var doors=List.of(new BlockPos(-15,0,1),new BlockPos(15,0,-1),
                    new BlockPos(2,0,-13),new BlockPos(-2,0,13));
            var blocks=ChineseCourtyardGalleryGenerator.generate(ring,doors,List.of(),ORIGIN,3,
                    Blocks.STONE.getDefaultState(),Blocks.OAK_LOG.getDefaultState(),
                    Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState());
            var ridge=new HashSet<BlockPos>();
            for(var cell:blocks) if(cell.getPos().getY()==ORIGIN.getY()+6)
                assertTrue(ridge.add(cell.getPos().subtract(ORIGIN)),"duplicate ridge cell");
            var expected=new HashSet<BlockPos>();
            for(int sign:new int[]{-1,1}) {
                for(int x=-9;x<=9;x++) expected.add(new BlockPos(x,6,sign*7));
                for(int z=-7;z<=7;z++) expected.add(new BlockPos(sign*9,6,z));
                for(int i=1;i<=6;i++) {
                    expected.add(new BlockPos(sign*(9+i),6,-sign));
                    expected.add(new BlockPos(-sign*2,6,sign*(7+i)));
                }
            }
            assertEquals(expected,ridge);
        }
    }

    @Test void roofedRingAndFourConnectionsRemainTraversableWithoutOverwritingRooms() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(boolean paths:List.of(false,true)) {
                var params=new HashMap<String,Object>(Map.of("width",48,"depth",64,"facing",facing.name(),
                        "includePaths",paths,"roomDefaults",Map.of("roofOverhang",2)));
                params.put("layout",Map.of("plan","ring_corridor"));
                params.put("gallery",Map.of("roof_block","minecraft:bricks","pillar_block","minecraft:acacia_log",
                        "beam_block","minecraft:birch_log"));
                var with=states(params);
                var layout=CourtyardCompoundBuilder.resolveLayout(48,64,facing,3,2,3);
                var ring=ChineseCourtyardGalleryGenerator.resolve(layout.parts(),2,3);
                // Every prior wall, window, roof or beam survives; only outside floor materials may change.
                for(var part:layout.parts()) {
                    int cx=(part.minX()+part.maxX())/2,cz=(part.minZ()+part.maxZ())/2;
                    Direction entrance=Math.abs(cx)>Math.abs(cz)?(cx<0?Direction.EAST:Direction.WEST)
                            :(cz<0?Direction.SOUTH:Direction.NORTH);
                    var options=com.formacraft.server.generation.typology.builder.ChineseCourtyardRoomGenerator.options(
                            Map.of("roofOverhang",2),Blocks.STONE.getDefaultState(),Blocks.OAK_PLANKS.getDefaultState(),
                            Blocks.OAK_PLANKS.getDefaultState(),Blocks.STONE.getDefaultState());
                    var expected=new HashMap<BlockPos,BlockState>();
                    com.formacraft.server.generation.typology.builder.ChineseCourtyardRoomGenerator.generate(
                            part.width(),part.depth(),entrance,part.role(),ORIGIN.add(part.corner()),options)
                            .forEach(b->expected.put(b.getPos(),b.getTargetState()));
                    for(var e:expected.entrySet()) if(e.getKey().getY()>ORIGIN.getY()&&!e.getValue().isAir())
                        assertEquals(e.getValue(),with.get(e.getKey()),"gallery must preserve authored room solids");
                }
                for(int x=ring.minX()-2;x<=ring.maxX()+2;x++) for(int z=ring.minZ()-2;z<=ring.maxZ()+2;z++) {
                    if(x>ring.minX()+2&&x<ring.maxX()-2&&z>ring.minZ()+2&&z<ring.maxZ()-2) continue;
                    var p=ORIGIN.add(x,0,z);
                    assertFalse(air(with,p),"continuous gallery floor");
                    assertTrue(with.get(p.up(5)).isOf(Blocks.BRICKS),"continuous thin roof including corners");
                }
                for(int x=ring.minX();x<=ring.maxX();x++) for(int z:new int[]{ring.minZ(),ring.maxZ()})
                    assertTrue(with.get(ORIGIN.add(x,6,z)).isOf(Blocks.BRICKS));
                for(int z=ring.minZ();z<=ring.maxZ();z++) for(int x:new int[]{ring.minX(),ring.maxX()})
                    assertTrue(with.get(ORIGIN.add(x,6,z)).isOf(Blocks.BRICKS));
                assertTrue(air(with,ORIGIN.up(5)),"courtyard center stays open to sky");
                for(int x=ring.minX();x<=ring.maxX();x++) for(int z:new int[]{ring.minZ(),ring.maxZ()})
                    for(int y=1;y<=3;y++) assertTrue(air(with,ORIGIN.add(x,y,z)),"three-high ring route");
                for(int z=ring.minZ();z<=ring.maxZ();z++) for(int x:new int[]{ring.minX(),ring.maxX()})
                    for(int y=1;y<=3;y++) assertTrue(air(with,ORIGIN.add(x,y,z)),"three-high ring route");
                assertTrue(with.values().stream().anyMatch(s->s.isOf(Blocks.ACACIA_LOG)),"actual gallery columns");
                assertTrue(with.values().stream().anyMatch(s->s.isOf(Blocks.BIRCH_LOG)),"actual continuous gallery edge beams");
                var start=ORIGIN.add(ring.minX(),0,ring.minZ());
                assertTrue(walkable(with,start));
                var visited=new HashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();visited.add(start);queue.add(start);
                while(!queue.isEmpty()) {
                    var p=queue.remove();
                    for(var direction:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                        var next=p.offset(direction);
                        if(walkable(with,next)&&visited.add(next)) queue.add(next);
                    }
                }
                for(int x:new int[]{ring.minX(),ring.maxX()}) for(int z:new int[]{ring.minZ(),ring.maxZ()})
                    assertTrue(visited.contains(ORIGIN.add(x,0,z)),"all ring corners connected");
                for(var part:layout.parts()) assertTrue(visited.contains(ORIGIN.add(part.corner()).add(part.width()/2,0,part.depth()/2)),
                        "covered route reaches "+part.role()+" "+facing);
            }
    }

    @Test void explicitDisableKeepsOriginalCompoundAndWideGalleryKeepsOpenCourtyard() {
        var params=new HashMap<String,Object>(Map.of("width",64,"depth",64,"includePaths",false));
        var without=states(params);
        params.put("layout",Map.of("plan","ring_corridor"));params.put("includeGallery",false);
        assertEquals(without,states(params));
        params.put("includeGallery",true);params.put("gallery",Map.of("clearWidth",5));
        var with=states(params);
        assertTrue(air(with,ORIGIN.up(5)));
        var ring=ChineseCourtyardGalleryGenerator.resolve(CourtyardCompoundBuilder.resolveLayout(64,64,Direction.SOUTH,3,1,5).parts(),1,5);
        for(int delta=-2;delta<=2;delta++) {
            var p=ORIGIN.add(ring.minX()+delta,0,0);
            assertTrue(walkable(with,p),"five-cell usable gallery width at connector");
        }
    }

    @Test void insufficientSpaceAndInvalidGalleryParametersAreExplicitlyRejected() {
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",32,"depth",32,"includeGallery",true,
                "roomDefaults",Map.of("roofOverhang",3),"gallery",Map.of("clearWidth",5))));
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("clearWidth",4))));
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("roof_block","minecraft:air"))));
        assertThrows(IllegalArgumentException.class,()->states(Map.of("gallery",Map.of("unsupported",true))));
    }

    @Test void raisedWingDoesNotOvertakeAutomaticMainRoofAcrossRotations() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var layout=CourtyardCompoundBuilder.resolveLayout(48,48,facing,3,1,0);
            for(int authored:new int[]{0,3}) {
                var plan=states(Map.of("width",48,"depth",48,"facing",facing.name(),
                        "rooms",Map.of("left_wing",Map.of("plinthHeight",2),
                                "main_hall",authored==0?Map.of("beam_block","minecraft:acacia_log"):Map.of("roofRise",authored,"beam_block","minecraft:acacia_log"))));
                for(var part:layout.parts()) {
                    int top=plan.entrySet().stream().filter(e->!e.getValue().isAir())
                            .map(e->e.getKey().subtract(ORIGIN))
                            .filter(q->q.getX()>=part.minX() && q.getX()<=part.maxX()
                                    && q.getZ()>=part.minZ() && q.getZ()<=part.maxZ())
                            .mapToInt(BlockPos::getY).max().orElseThrow();
                    int expected=switch(part.role()) {
                        case "main_hall" -> authored==0?14:10;
                        case "left_wing" -> 12;
                        case "right_wing" -> 10;
                        default -> 9;
                    };
                    assertEquals(expected,top,part.role()+" "+facing);
                    if (part.role().equals("main_hall")) {
                        int beam = plan.entrySet().stream().filter(e->e.getValue().isOf(Blocks.ACACIA_LOG))
                                .mapToInt(e->e.getKey().getY()-ORIGIN.getY()).max().orElseThrow();
                        assertEquals(authored==0?8:6,beam);
                    }
                }
            }
        }
    }

    @Test void galleryKeepsRoomTilesAcrossUnequalCourtsAndSharedGate() {
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            boolean x=front.getAxis()==Direction.Axis.X;
            var params=new HashMap<String,Object>(Map.of("width",x?96:56,"depth",x?56:96,
                    "facing",front.name(),"courtyardCount",2,"courtDepths",List.of(46,50),
                    "roomDefaults",Map.of("roof_block","minecraft:prismarine_bricks","roofOverhang",2),
                    "rooms",Map.of("main_hall",Map.of("roofOverhang",3),"left_wing",Map.of("roofOverhang",1)),
                    "gallery",Map.of("roof_block","minecraft:bricks"),"includeGallery",false));
            var rooms=states(params);
            params.put("includeGallery",true);
            var covered=states(params);
            int tiles=0;
            for(var entry:rooms.entrySet()) if(entry.getValue().isOf(Blocks.PRISMARINE_BRICKS)) {
                assertEquals(entry.getValue(),covered.get(entry.getKey()),front+" "+entry.getKey());
                tiles++;
            }
            assertTrue(tiles>0);
            assertTrue(covered.values().stream().anyMatch(state->state.isOf(Blocks.BRICKS)));
        }
    }

    @Test void measuredCourtSequenceTracksFacingRoofsAndGalleryEdges() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (boolean gallery:List.of(false,true)) {
                boolean x=facing.getAxis()==Direction.Axis.X;
                var params=Map.<String,Object>of("width",x?96:56,"depth",x?56:96,"facing",facing.name(),
                        "courtyardCount",2,"includeGallery",gallery,"rooms",Map.of(
                                "main_hall",Map.of("roofOverhang",3),"left_wing",Map.of("roofOverhang",0)));
                var desc=CourtyardCompoundBuilder.generate(params,ORIGIN,null,null).getDescription();
                String sequence=gallery?"[19×20, 19×16]":"[29×30, 29×26]";
                assertTrue(desc.contains(sequence),desc);
                assertTrue(desc.contains("第1→2进 净宽不变，净深-4格"),desc);
                assertTrue(desc.contains("第1进 院心宽深比="+(gallery?"0.95":"0.97")),desc);
                assertTrue(desc.contains("第2进 院心宽深比="+(gallery?"1.19":"1.12")),desc);
                assertEquals(1,desc.split("，过厅门楼",-1).length-1,desc);
                assertTrue(desc.contains("中轴脊高（格）=[9, 9, 12]"),desc);
            }
    }

    @Test void rotatingCourtPreservesFacadeHierarchyAndGalleryScale() {
        for (int[] size : List.of(new int[]{48,64}, new int[]{64,48}, new int[]{48,144}, new int[]{61,55})) {
            var reference = CourtyardCompoundBuilder.resolveLayout(size[0],size[1],Direction.SOUTH,3,2,3);
            for (var facing : List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                boolean swap = facing.getAxis()==Direction.Axis.X;
                var plan = CourtyardCompoundBuilder.resolveLayout(size[swap?1:0],size[swap?0:1],facing,3,2,3);
                assertEquals(reference.scalePercent(),plan.scalePercent());
                for (int i=0;i<4;i++) {
                    var expected=reference.parts().get(i);
                    var actual=plan.parts().get(i);
                    assertEquals(expected.role(),actual.role());
                    assertEquals(expected.width(),swap?actual.depth():actual.width());
                    assertEquals(expected.depth(),swap?actual.width():actual.depth());
                }
            }
            var parts=reference.parts();
            assertTrue(parts.get(0).width() >= parts.get(1).depth()+2);
            assertTrue(parts.get(0).width() > parts.get(3).width());
            assertTrue(parts.get(0).width() >= parts.get(0).depth());
            assertTrue(parts.get(1).depth() >= parts.get(1).width());
        }
    }

    @Test void pairedPostsKeepTheDoorApproachClearOnHalfCellTies() {
        var ring=new ChineseCourtyardGalleryGenerator.Ring(-5,5,-9,9,2);
        var posts=new HashSet<BlockPos>();
        ChineseCourtyardGalleryGenerator.generate(ring,List.of(new BlockPos(0,0,14)),List.of(),ORIGIN,3,
                Blocks.STONE.getDefaultState(),Blocks.ACACIA_LOG.getDefaultState(),
                Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState())
                .forEach(b->{
                    if(b.getTargetState().isOf(Blocks.ACACIA_LOG) && b.getPos().getY()==ORIGIN.getY()+1)
                        posts.add(b.getPos().subtract(ORIGIN));
                });
        for(int x=-7;x<=7;x++) for(int z:new int[]{-11,11})
            assertEquals(Math.abs(x)==7 || Math.abs(x)==3,posts.contains(new BlockPos(x,1,z)));
    }

    @Test void inactiveGalleryMaterialsCannotAbortTheCompound() {
        var p=new HashMap<String,Object>(Map.of("width",48,"depth",64,"includeGallery",false));
        var plain=states(p);
        p.put("gallery",Map.of("roof_block","minecraft:air","beam_block","minecraft:unknown_block"));
        assertEquals(plain,states(p));
        p.put("includeGallery",true);
        assertThrows(IllegalArgumentException.class,()->states(p));
    }

    @Test void postsNeverFillAnEntireEdgeOnFourBlockGrid() {
        for(int h : List.of(2,3)) {
            var ring=new ChineseCourtyardGalleryGenerator.Ring(-16+h,16-h,-20+h,20-h,h);
            var posts=new HashSet<BlockPos>();
            ChineseCourtyardGalleryGenerator.generate(ring,List.of(),List.of(),ORIGIN,3,
                    Blocks.STONE.getDefaultState(),Blocks.ACACIA_LOG.getDefaultState(),
                    Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState())
                    .forEach(b->{
                        if(b.getTargetState().isOf(Blocks.ACACIA_LOG) && b.getPos().getY()==ORIGIN.getY()+1)
                            posts.add(b.getPos().subtract(ORIGIN));
                    });
            for(int sign : List.of(-1,1)) {
                assertTrue(posts.contains(new BlockPos(sign*16,1,20)));
                assertTrue(posts.contains(new BlockPos(sign*16,1,8)));
                assertTrue(posts.contains(new BlockPos(8,1,sign*20)));
            }
            for(var p : posts) {
                assertFalse(posts.contains(p.east()),"adjacent X posts at "+p);
                assertFalse(posts.contains(p.south()),"adjacent Z posts at "+p);
                assertTrue(Math.abs(p.getX())>2 && Math.abs(p.getZ())>2);
            }
        }
    }

    @Test void widePathsRespectRoomThresholdsPlinthsAndJambs() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var params=new HashMap<String,Object>(Map.of("width",64,"depth",64,"pathWidth",7,
                    "facing",facing.name(),"includePaths",false,"includeGallery",false,
                    "roomDefaults",Map.of("door_frame_block","minecraft:acacia_log",
                            "threshold_block","minecraft:quartz_block"),
                    "rooms",Map.of("main_hall",Map.of("plinthHeight",2))));
            var before=states(params);
            params.put("includePaths",true);
            var after=states(params);
            assertTrue(walkable(after,ORIGIN));
            var layout=CourtyardCompoundBuilder.resolveLayout(64,64,facing,7,1,0);
            for(var part:layout.parts()) {
                for(int x=part.minX();x<=part.maxX();x++) for(int z=part.minZ();z<=part.maxZ();z++)
                    for(int y=0;y<=3;y++) {
                        var pos=ORIGIN.add(x,y,z);
                        assertEquals(before.get(pos),after.get(pos),part.role()+" "+facing+" "+pos);
                    }
            }
        }
    }

    @Test void partitionCopingReachesGatePostsAndMeetsTheOuterWallBelow() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            boolean x=facing.getAxis()==Direction.Axis.X;
            var grid=states(Map.of("width",x?96:48,"depth",x?48:96,"courtyardCount",2,
                    "facing",facing.name(),"includeGallery",true,"includePaths",true));
            var middle=ORIGIN.offset(facing,facing==Direction.SOUTH||facing==Direction.EAST?0:1);
            var across=x?Direction.SOUTH:Direction.EAST;
            var gate=CourtyardCompoundBuilder.resolveLayout(48,48,facing,3,1,3).parts().get(3);
            int span=x?gate.depth():gate.width();
            for (int sign:new int[]{-1,1}) {
                int post=sign<0?-span/2:span-span/2-1;
                int end=sign<0?-24:23;
                for (int i=post;i!=end;i+=sign) {
                    var p=middle.offset(across,i);
                    for (int y=1;y<=4;y++) assertFalse(air(grid,p.up(y)),facing+" gap at "+p+" y="+y);
                }
                assertFalse(air(grid,middle.offset(across,end).up(3)));
            }
            for (int run=-3;run<=3;run++) for (int lane:new int[]{-1,0})
                assertTrue(walkable(grid,middle.offset(facing,run).offset(across,lane)));
        }
    }

    @Test void sharedGateKeepsBothJambsWhenRoadsCrossThePartition() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            boolean x=facing.getAxis()==Direction.Axis.X;
            var plan=states(Map.of("width",x?96:48,"depth",x?48:96,"courtyardCount",2,
                    "facing",facing.name(),"includePaths",true,"pathWidth",5,
                    "rooms",Map.of("gate_house",Map.of("door_frame_block","minecraft:acacia_log"))));
            int axis=facing==Direction.SOUTH||facing==Direction.EAST?0:1;
            var across=x?Direction.SOUTH:Direction.EAST;
            for(int side:new int[]{-3,3}) {
                var door=ORIGIN.offset(facing,axis+side);
                for(int lane:new int[]{-1,0}) assertTrue(walkable(plan,door.offset(across,lane)));
                for(int jamb:new int[]{-2,1}) for(int y=1;y<=3;y++)
                    assertTrue(plan.get(door.offset(across,jamb).up(y)).isOf(Blocks.ACACIA_LOG));
            }
        }
    }

    @Test void authoredCourtDepthsFollowEntranceAndKeepPassageOpen() {
        for (var facing : List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            boolean x = facing.getAxis()==Direction.Axis.X;
            var plan = states(Map.of("width",x?88:48,"depth",x?48:88,"facing",facing.name(),
                    "includeGallery",true,"courtyardCount",2,"courtDepths",List.of(40,48),"includePaths",true));
            int front = facing==Direction.SOUTH || facing==Direction.EAST ? 43 : 44;
            var gate = ORIGIN.offset(facing,front-39);
            var wall = gate.offset(facing.rotateYClockwise(),14);
            assertFalse(air(plan,wall.up(3)));
            for (int i=1;i<84;i++) assertTrue(walkable(plan,ORIGIN.offset(facing,front-i)),facing+" "+i);
        }
        for (var invalid : List.of(List.of(88),List.of(40,47),List.of(40.5,47.5),List.of(0,88),List.of(5,83)))
            assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",88,
                    "courtyardCount",2,"courtDepths",invalid)));
    }

    @Test void successiveCourtsShareOneThroughGateAndKeepRearHallAccessible() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(int count:List.of(2,3)) for(boolean gallery:List.of(false,true)) {
                boolean x=facing.getAxis()==Direction.Axis.X;
                int length=count==2?85:96;
                var plan=states(Map.of("width",x?length:48,"depth",x?48:length,"facing",facing.name(),
                        "includeGallery",gallery,"courtyardCount",count,"includePaths",true));
                int front=facing==Direction.SOUTH||facing==Direction.EAST?length-length/2-1:length/2;
                int partitions=0;
                for(int i=1;i<length-4;i++) {
                    var p=ORIGIN.offset(facing,front-i);
                    assertTrue(walkable(plan,p),facing+" count="+count+" gallery="+gallery+" step="+i);
                    var side=p.offset(facing.rotateYClockwise(),14);
                    if(!air(plan,side.up(2)) && !air(plan,side.up(3)) && !air(plan,side.up(4))
                            && air(plan,p.up(3)) && !air(plan,p.offset(facing,3).up(4))
                            && !air(plan,p.offset(facing,-3).up(4))) partitions++;
                }
                assertTrue(partitions>=count-1);
            }
    }

    @Test void rejectsUnsupportedCountsAndInsufficientGround() {
        for(Object invalid:List.of(0,4,2.5,"two"))
            assertThrows(IllegalArgumentException.class,()->states(Map.of("courtyardCount",invalid)));
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",48,"courtyardCount",3)));
    }

    @Test void screenInterruptsTheSightlineButBothDetoursRejoinTheHangingGateRoute() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (boolean gallery:List.of(false,true)) {
                boolean x=facing.getAxis()==Direction.Axis.X;
                var params=Map.<String,Object>of("width",x?96:48,"depth",x?48:96,"facing",facing.name(),
                        "includeGallery",gallery,"courtyardCount",2,"includePaths",true,
                        "includeScreenWall",true,"includeHangingGate",true);
                var generated=CourtyardCompoundBuilder.generate(params,ORIGIN,null,null);
                assertTrue(generated.getDescription().contains("已铺通 7/7"),generated.getDescription());
                assertTrue(generated.getDescription().contains("门楼内侧至影壁净距"));
                var grid=new HashMap<BlockPos,BlockState>();
                generated.getBlocks().forEach(b->grid.put(b.getPos(),b.getTargetState()));
                int front=facing==Direction.SOUTH||facing==Direction.EAST?47:48;
                BlockPos screen=null;
                for (int i=1;i<92;i++) {
                    var p=ORIGIN.offset(facing,front-i);
                    if (walkable(grid,p)) continue;
                    assertNull(screen,"only the screen may interrupt the axis");
                    assertFalse(air(grid,p.up(2)));
                    screen=p;
                }
                assertNotNull(screen);
                var across=facing.rotateYClockwise();
                for (int sign:new int[]{-1,1}) {
                    for (int k=0;k<=3;k++) for (int run:new int[]{-1,1})
                        assertTrue(walkable(grid,screen.offset(facing,run).offset(across,sign*k)));
                    assertTrue(walkable(grid,screen.offset(across,sign*3)));
                }
            }
    }

    @Test void screenHasTwoPavedBypassesAndHangingPostsStayOutsideTheOpening() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (boolean gallery:List.of(false,true)) {
                boolean x=facing.getAxis()==Direction.Axis.X;
                var params=new HashMap<String,Object>(Map.of("width",x?96:48,"depth",x?48:96,
                        "courtyardCount",2,"facing",facing.name(),"includeGallery",gallery,
                        "rooms",Map.of("gate_house",Map.of("pillar_block","minecraft:acacia_log"))));
                var across=facing.rotateYClockwise();
                int axis=(facing==Direction.SOUTH||facing==Direction.EAST)?0:1;
                var face=ORIGIN.offset(facing,axis+4);
                var original=states(params);
                for(int sign:List.of(-1,1)) {
                    var post=face.offset(across,sign*2);
                    assertTrue(original.get(post.up(3)).isOf(Blocks.ACACIA_LOG));
                    assertTrue(walkable(original,post));
                    assertFalse(air(original,post.up(4)));
                }
                assertTrue(air(original,face.up(3)));
                params.put("includeHangingGate",false);
                params.put("includeScreenWall",true);
                var with=states(params);
                assertTrue(air(with,face.offset(across,2).up(3)));
                BlockPos screen=null;
                for(int i=26;i<=36;i++) {
                    var p=ORIGIN.offset(facing,i);
                    if (!air(with,p.up(2)) && air(original,p.up(2))) {
                        assertNull(screen);
                        screen=p;
                    }
                }
                assertNotNull(screen,"screen in front court "+facing);
                for(int i=-2;i<=2;i++) for(int y=1;y<=4;y++)
                    assertFalse(air(with,screen.offset(across,i).up(y)));
                for(int sign:List.of(-1,1)) {
                    for(int run=-2;run<=2;run++) for(int lane=3;lane<=4;lane++)
                        assertTrue(walkable(with,screen.offset(across,sign*lane).offset(facing,run)));
                    for(int side=-4;side<=4;side++)
                        assertTrue(walkable(with,screen.offset(facing,sign*2).offset(across,side)));
                }
            }
    }

    @Test void rejectsHangingGateWithoutAPartition() {
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,"includeHangingGate",true)));
    }

    @Test void raisedHallAndWingsKeepBothDoorLanesClear() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(boolean gallery:List.of(false,true)) {
                var plan=states(Map.of("width",49,"depth",64,"facing",facing.name(),"includeGallery",gallery,
                        "roomDefaults",Map.of("plinthHeight",1,"floor_block","minecraft:birch_planks","stair_block","minecraft:andesite_stairs"),
                        "rooms",Map.of("main_hall",Map.of("plinthHeight",2,"threshold_block","minecraft:quartz_block"),"right_wing",Map.of("plinthHeight",0))));
                var layout=CourtyardCompoundBuilder.resolveLayout(49,64,facing,3,1,gallery?3:0);
                for(var part:layout.parts()) {
                    int height=switch(part.role()) {
                        case "main_hall" -> 2;
                        case "left_wing" -> 1;
                        default -> 0;
                    };
                    int x=part.minX()+part.width()/2,z=part.minZ()+part.depth()/2;
                    Direction front=x==0 ? (z<0?Direction.SOUTH:Direction.NORTH) : (x<0?Direction.EAST:Direction.WEST);
                    var door=ORIGIN.add(x==0?0:x<0?part.maxX():part.minX(),0,z==0?0:z<0?part.maxZ():part.minZ());
                    var across=x==0?Direction.EAST:Direction.SOUTH;
                    for(int lane=-1;lane<=0;lane++) {
                        var axis=door.offset(across,lane);
                        assertTrue(walkable(plan,axis.up(height)),part.role()+" "+facing);
                        assertTrue(plan.get(axis.up(height)).isOf(part.role().equals("main_hall")
                                ?Blocks.QUARTZ_BLOCK:Blocks.BIRCH_PLANKS));
                        if(height==0) continue;
                        assertTrue(plan.get(axis.offset(front).up(height)).isOf(Blocks.BIRCH_PLANKS));
                        assertTrue(walkable(plan,axis.offset(front).up(height)));
                        if(gallery) assertFalse(air(plan,axis.offset(front).up(5)),"roof above landing");
                        for(int step=0;step<height;step++) {
                            var top=axis.offset(front,step+2).up(height-step);
                            // The lower approach must stay open while the player climbs this tread.
                            assertTrue(air(plan,top.offset(front).up(2)),
                                    part.role()+" "+facing+" lane="+lane+" step="+step);
                            assertTrue(walkable(plan,top));
                            assertTrue(plan.get(top).isOf(Blocks.ANDESITE_STAIRS));
                            assertEquals(front.getOpposite(),plan.get(top).get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
                            for(int y=1;y<=height-step;y++) assertFalse(air(plan,top.down(y)));
                        }
                        assertTrue(walkable(plan,axis.offset(front,height+2)));
                    }
                }
            }
    }

    @Test void rejectsUnsupportedPlatformsAndNonStairMaterials() {
        for(var invalid:List.of(Map.of("plinthHeight",3),Map.of("plinthHeight",0.5),Map.of("stair_block","minecraft:stone")))
            assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,"roomDefaults",invalid)));
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,
                "rooms",Map.of("gate_house",Map.of("plinthHeight",1)))));
    }

    @Test void rearCourtApronDoesNotRepaintTheEnclosureOrPartitionFootings() {
        for (var front:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            boolean x=front.getAxis()==Direction.Axis.X;
            int w=x?96:48, d=x?48:96;
            int partition=(front==Direction.SOUTH || front==Direction.EAST)?0:-1;
            var params=new HashMap<String,Object>(Map.of("width",w,"depth",d,"facing",front.name(),
                    "courtyardCount",2,"includeGallery",true,"paveCourtyard",true));
            var room=new HashMap<String,Object>(Map.of("plinthHeight",2,"plinth_edge_block","minecraft:bricks"));
            params.put("rooms",Map.of("main_hall",room));
            var before=states(params);
            room.put("apron_block","minecraft:granite");
            var after=states(params);
            int changed=0;
            for (int i=-w/2;i<w/2;i++) for (int j=-d/2;j<d/2;j++) {
                var pos=ORIGIN.add(i,0,j);
                if (i==-w/2 || i==w/2-1 || j==-d/2 || j==d/2-1 || (x?i:j)==partition)
                    assertEquals(before.get(pos),after.get(pos),pos.toString());
                if (!Objects.equals(before.get(pos),after.get(pos))) {
                    assertTrue(after.get(pos).isOf(Blocks.GRANITE));
                    changed++;
                }
            }
            assertTrue(changed>0,"free apron cells should still be finished");
        }
    }

    @Test void perimeterTrimFollowsRotatedHallAndRespectsCirculation() {
        var trim=Map.of("plinthHeight",2,"pillar_base_block","minecraft:polished_andesite",
                "door_frame_block","minecraft:acacia_log","threshold_block","minecraft:birch_planks",
                "plinth_edge_block","minecraft:bricks","apron_block","minecraft:granite");
        for(var front:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(boolean gallery:List.of(false,true)) {
                var plan=states(Map.of("width",64,"depth",64,"facing",front.name(),"includeGallery",gallery,
                        "includePaths",gallery,"gallery",Map.of("floor_block","minecraft:quartz_block"),
                        "rooms",Map.of("main_hall",trim)));
                var hall=CourtyardCompoundBuilder.resolveLayout(64,64,front,3,1,gallery?3:0).parts().get(0);
                var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
                var door=ORIGIN.add(front==Direction.EAST?hall.maxX():front==Direction.WEST?hall.minX():0,
                        0,front==Direction.SOUTH?hall.maxZ():front==Direction.NORTH?hall.minZ():0);
                for(int lane:new int[]{-1,0}) {
                    var sill=door.offset(across,lane).up(2);
                    assertTrue(plan.get(sill).isOf(Blocks.BIRCH_PLANKS));
                    assertTrue(walkable(plan,sill));
                    assertTrue(walkable(plan,sill.offset(front)));
                    assertTrue(plan.get(sill.offset(front,2)).isOf(Blocks.STONE_BRICK_STAIRS));
                }
                for(int lane:new int[]{-2,1}) {
                    var jamb=door.offset(across,lane).up(2);
                    assertTrue(plan.get(jamb).isOf(Blocks.POLISHED_ANDESITE));
                    assertTrue(plan.get(jamb.up()).isOf(Blocks.ACACIA_LOG));
                    if(gallery) assertTrue(walkable(plan,jamb.down(2).offset(front,2)));
                    else {
                        assertTrue(plan.get(jamb.offset(front,2)).isOf(Blocks.BRICKS));
                        assertTrue(plan.get(jamb.offset(front,3).down()).isOf(Blocks.BRICKS));
                    }
                }
                var side=door.offset(across,7);
                assertTrue(plan.get(side.offset(front).up(2)).isOf(Blocks.BRICKS));
                assertTrue(plan.get(side.offset(front,2)).isOf(gallery ? Blocks.QUARTZ_BLOCK : Blocks.GRANITE));
                var flank=ORIGIN.add(hall.maxX(),0,hall.maxZ()).offset(front.getAxis()==Direction.Axis.X ?
                        Direction.SOUTH : Direction.EAST,2);
                assertTrue(plan.get(flank).isOf(Blocks.GRANITE));
            }
    }

    @Test void partialFloorAndFoundationCannotChangeLandingHeight() {
        for(String id:List.of("minecraft:oak_slab","minecraft:oak_fence","minecraft:oak_stairs")) {
            for(String key:List.of("floor_block","foundation_block")) {
                var error=assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,
                        "rooms",Map.of("left_wing",Map.of("plinthHeight",2,key,id)))));
                assertTrue(error.getMessage().contains(key+"="+id),error.getMessage());
            }
            var error=assertThrows(IllegalArgumentException.class,()->states(Map.of("width",48,"depth",64,
                    "includeGallery",true,"gallery",Map.of("floor_block",id))));
            assertTrue(error.getMessage().contains("gallery.floor_block="+id),error.getMessage());
        }
    }

    @Test void partialBlocksCannotObstructThreshold() {
        assertThrows(IllegalArgumentException.class,()->states(Map.of("width",64,"depth",64,
                "roomDefaults",Map.of("threshold_block","minecraft:oak_fence"))));
    }

    @Test void narrowCourtKeepsInnerSupportsOutsideTheActualRoad() {
        for (var face : List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)) {
            boolean eastWest=face.getAxis()==Direction.Axis.X;
            int width=eastWest?53:33, depth=eastWest?33:53;
            var layout=CourtyardCompoundBuilder.resolveLayout(width,depth,face,3,1,3);
            var ring=ChineseCourtyardGalleryGenerator.resolve(layout.parts(),1,3);
            var result=states(Map.of("width",width,"depth",depth,"facing",face.name(),"includeGallery",true,
                    "pathWidth",3,"gallery",Map.of("clearWidth",3,"pillar_block","minecraft:acacia_log")));
            int lo=(eastWest?ring.minX():ring.minZ())+2;
            int hi=(eastWest?ring.maxX():ring.maxZ())-2;
            assertEquals(-2,(eastWest?ring.minZ():ring.minX())+2);
            for (int across : new int[]{-2,2}) {
                int posts=0;
                for (int run=lo;run<=hi;run++) {
                    var foot=eastWest?ORIGIN.add(run,0,across):ORIGIN.add(across,0,run);
                    if (!air(result,foot.up()) && result.get(foot.up()).isOf(Blocks.ACACIA_LOG)) {
                        posts++;
                        assertTrue(Math.abs(run)>1);
                        for (int y=2;y<=3;y++) assertTrue(result.get(foot.up(y)).isOf(Blocks.ACACIA_LOG));
                        assertFalse(air(result,foot.up(4)));
                    }
                }
                assertTrue(posts>=2,face+" missing inner row "+across);
            }
            for (int i=-1;i<=1;i++) for (int run=lo-2;run<=hi+2;run++)
                assertTrue(walkable(result,eastWest?ORIGIN.add(run,0,i):ORIGIN.add(i,0,run)));
        }
    }

    @Test void compactRingRestoresCornersButNeverPostsInAWiderCrossing() {
        for (int half : new int[]{2,3}) {
            int span=2*half;
            var ring=new ChineseCourtyardGalleryGenerator.Ring(-span,span,-span,span,half);
            for (int path : new int[]{2*half-1,2*half+1}) {
                var posts=new HashSet<BlockPos>();
                ChineseCourtyardGalleryGenerator.generate(ring,List.of(),List.of(),ORIGIN,path,
                        Blocks.STONE.getDefaultState(),Blocks.ACACIA_LOG.getDefaultState(),
                        Blocks.BIRCH_LOG.getDefaultState(),Blocks.BRICKS.getDefaultState())
                        .forEach(b->{
                            if(b.getTargetState().isOf(Blocks.ACACIA_LOG) && b.getPos().getY()==ORIGIN.getY()+1)
                                posts.add(b.getPos().subtract(ORIGIN));
                        });
                for(int x:new int[]{-half,half}) for(int z:new int[]{-half,half})
                    assertEquals(path/2<half,posts.contains(new BlockPos(x,1,z)));
                for (var post:posts) {
                    assertTrue(Math.abs(post.getX())>path/2 && Math.abs(post.getZ())>path/2);
                    assertFalse(posts.contains(post.east()) || posts.contains(post.south()));
                }
            }
        }
    }
}
