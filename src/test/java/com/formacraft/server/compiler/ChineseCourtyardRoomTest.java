package com.formacraft.server.compiler;

import com.formacraft.server.generation.typology.builder.ChineseCourtyardRoomGenerator;
import com.formacraft.server.generation.typology.builder.CourtyardCompoundBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChineseCourtyardRoomTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos ANCHOR=new BlockPos(80,64,-120);
    private static boolean air(Map<BlockPos,BlockState> states,BlockPos p) {
        return states.get(p)==null||states.get(p).isAir();
    }
    private static boolean walkable(Map<BlockPos,BlockState> states,BlockPos floor) {
        return states.get(floor)!=null&&!states.get(floor).isAir()&&air(states,floor.up())&&air(states,floor.up(2));
    }

    @Test void finalCompoundConnectsCenterToAllFourNativeRoomsWithoutRemovingTheirWalls() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(int[] size:List.of(new int[]{32,32},new int[]{36,44},new int[]{45,61})) {
                var generated=CourtyardCompoundBuilder.generate(Map.of("width",size[0],"depth",size[1],
                        "facing",facing.name(),"includePaths",true),ANCHOR,null,null);
                assertEquals(ANCHOR,generated.getOrigin());
                assertTrue(generated.getDescription().contains("专用木构"));
                var states=new HashMap<BlockPos,BlockState>();
                generated.getBlocks().forEach(b->states.put(b.getPos(),b.getTargetState()));
                assertTrue(walkable(states,ANCHOR));
                var reached=new HashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();
                reached.add(ANCHOR);queue.add(ANCHOR);
                while(!queue.isEmpty()) {
                    var p=queue.remove();
                    for(var direction:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
                        var next=p.offset(direction);
                        if(walkable(states,next)&&reached.add(next)) queue.add(next);
                    }
                }
                var layout=CourtyardCompoundBuilder.resolveLayout(size[0],size[1],facing,3);
                for(var part:layout.parts()) {
                    var corner=ANCHOR.add(part.corner());
                    assertTrue(reached.contains(corner.add(part.width()/2,0,part.depth()/2)),
                            "center to room interior: "+facing+" "+part.role());
                    for(int x=0;x<part.width();x++) for(int z=0;z<part.depth();z++)
                    {
                        assertFalse(states.get(corner.add(x,0,z)).isAir(),"complete shared-level room floor");
                        if(x==0||x==part.width()-1||z==0||z==part.depth()-1)
                            assertFalse(air(states,corner.add(x,4,z)),"continuous walls/lintels above the openings");
                    }
                    for(int x:new int[]{0,part.width()-1}) for(int z:new int[]{0,part.depth()-1})
                        for(int y=1;y<=5;y++) assertTrue(states.get(corner.add(x,y,z)).isOf(Blocks.DARK_OAK_LOG),
                                "four corner columns survive compound merging");
                    assertTrue(air(states,corner.add(part.width()/2,7,part.depth()/2)),"roof cavity remains hollow");
                }
            }
    }

    @Test void dedicatedGateHasTwoWideThreeHighPassageAndHardGablesAcrossFacingsAndEvenSizes() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(int[] size:List.of(new int[]{7,7},new int[]{10,8},new int[]{15,11})) {
                int width=size[0],depth=size[1];
                var states=new HashMap<BlockPos,BlockState>();
                ChineseCourtyardRoomGenerator.generate(width,depth,facing,true,ANCHOR,
                        Blocks.WHITE_CONCRETE.getDefaultState(),Blocks.BRICKS.getDefaultState(),
                        Blocks.OAK_PLANKS.getDefaultState(),Blocks.STONE_BRICKS.getDefaultState())
                        .forEach(b->states.put(b.getPos(),b.getTargetState()));
                boolean alongZ=facing.getAxis()==Direction.Axis.Z;
                int cross=alongZ?width:depth,run=alongZ?depth:width;
                for(int axis=cross/2-1;axis<=cross/2;axis++) for(int r=0;r<run;r++) {
                    var p=ANCHOR.add(alongZ?axis:r,0,alongZ?r:axis);
                    for(int y=1;y<=3;y++) assertTrue(air(states,p.up(y)),"through passage");
                    assertFalse(states.get(p).isAir());
                }
                // Hard-gable end faces stop at the body's facade-width endpoints.
                for(var e:states.entrySet()) if(e.getValue().isOf(Blocks.BRICKS)) {
                    var p=e.getKey().subtract(ANCHOR);
                    assertTrue(alongZ?p.getX()>=0&&p.getX()<width:p.getZ()>=0&&p.getZ()<depth);
                }
                var center=ANCHOR.add(width/2,7,depth/2);
                assertTrue(air(states,center));
            }
    }

    @Test void unsupportedRoomPartitionIsRejectedBeforePartialGeneration() {
        assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.generate(
                Map.of("width",36,"depth",44,"layout",Map.of("plan","front_back")),ANCHOR,null,null));
    }

    @Test void pavedCourtyardAndIndependentRoomRoofsMaterialsSurviveFinalMerging() {
        var roles=List.of("main_hall","left_wing","right_wing","gate_house");
        var forms=List.of("wu_dian","xie_shan","ying_shan","xuan_shan");
        var tiles=List.of(Blocks.BRICKS,Blocks.PRISMARINE,Blocks.QUARTZ_BLOCK,Blocks.OBSIDIAN);
        Map<String,Object> rooms=new HashMap<>();
        for(int i=0;i<4;i++) rooms.put(roles.get(i),Map.of("roofType",forms.get(i),"roof_block",
                net.minecraft.registry.Registries.BLOCK.getId(tiles.get(i)).toString(),"roofRise",8,
                "roofCornerLift",i<2?1:0));
        var defaults=Map.of("roofOverhang",2,"roofCurve",40,"wall_block","minecraft:white_concrete",
                "pillar_block","minecraft:acacia_log","beam_block","minecraft:birch_log",
                "window_block","minecraft:glass","floor_block","minecraft:birch_planks");
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=new HashMap<BlockPos,BlockState>();
            CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"facing",facing.name(),
                    "paveCourtyard",true,"roomDefaults",defaults,"rooms",rooms),ANCHOR,null,null)
                    .getBlocks().forEach(b->states.put(b.getPos(),b.getTargetState()));
            for(int x=-23;x<=22;x++) for(int z=-31;z<=30;z++)
                assertFalse(air(states,ANCHOR.add(x,0,z)),"entire enclosed ground is paved");
            var layout=CourtyardCompoundBuilder.resolveLayout(48,64,facing,3,2);
            for(int i=0;i<4;i++) {
                var part=layout.parts().get(i);var corner=ANCHOR.add(part.corner());
                assertTrue(states.get(corner.up()).isOf(Blocks.ACACIA_LOG));
                int beamY = part.role().equals("main_hall") ? 6 : 5;
                assertTrue(states.get(corner.up(beamY-1)).isOf(Blocks.ACACIA_LOG));
                assertTrue(states.get(corner.up(beamY)).isOf(Blocks.BIRCH_LOG));
                assertTrue(states.get(corner.add(part.width()/2,0,part.depth()/2)).isOf(Blocks.BIRCH_PLANKS));
                assertTrue(air(states,corner.add(part.width()/2,7,part.depth()/2)));
                final var tile=tiles.get(i);
                var roof=states.entrySet().stream().filter(e->e.getValue().isOf(tile)).toList();
                assertFalse(roof.isEmpty(),"each roof material is generated");
                for(var entry:roof) {
                    var p=entry.getKey().subtract(ANCHOR);
                    assertTrue(p.getX()>=part.minX()-2&&p.getX()<=part.maxX()+2
                            &&p.getZ()>=part.minZ()-2&&p.getZ()<=part.maxZ()+2,"role-specific roof envelope");
                }
            }
            // Extra roof margin cannot touch the enclosure or another roof envelope.
            for(int i=0;i<4;i++) for(int j=0;j<i;j++) {
                var a=layout.parts().get(i);var b=layout.parts().get(j);
                assertTrue(a.maxX()+2<b.minX()-2||b.maxX()+2<a.minX()-2
                        ||a.maxZ()+2<b.minZ()-2||b.maxZ()+2<a.minZ()-2);
            }
        }
    }

    @Test void invalidMaterialsUnknownRoomsAndConflictingRoofShapesAreRejected() {
        for(String material:List.of("minecraft:stone_brick","minecraft:air","minecraft:water")) {
            assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.generate(
                    Map.of("roomDefaults",Map.of("wall_block",material)),ANCHOR,null,null));
        }
        assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.generate(
                Map.of("rooms",Map.of("missing_room",Map.of())),ANCHOR,null,null));
        for(var params:List.of(Map.of("roofCornerLift",1),Map.of("roofOverhang",4),Map.of("roofRise",2),
                Map.of("roofCurve",10.5),Map.of("unknown",true)))
            assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.generate(
                    Map.of("roomDefaults",params),ANCHOR,null,null));
        var spec=new com.formacraft.common.model.build.BuildingSpec();
        var materials=new com.formacraft.common.model.build.Materials();materials.setWall("minecraft:stone_brick");
        spec.setMaterials(materials);
        assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.generate(Map.of(),ANCHOR,null,spec));
    }

    private static Map<BlockPos,BlockState> facade(int width,Direction front,Map<String,Object> params) {
        return facade(width,9,front,params);
    }

    private static Map<BlockPos,BlockState> facade(int width,int depth,Direction front,Map<String,Object> params) {
        var stone=Blocks.STONE.getDefaultState();
        var options=ChineseCourtyardRoomGenerator.options(params,stone,stone,stone,stone);
        var cells=new HashMap<BlockPos,BlockState>();
        boolean alongX=front.getAxis()==Direction.Axis.X;
        ChineseCourtyardRoomGenerator.generate(alongX?depth:width,alongX?width:depth,front,"main_hall",ANCHOR,options)
                .forEach(b->cells.put(b.getPos(),b.getTargetState()));
        return cells;
    }

    @Test void centralDoorNeverCutsAColumnAndRearGridMatchesAfterRotation() {
        for(int width:new int[]{7,8,9,10,11,12,13,18,19,20,25})
            for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                var cells=facade(width,front,Map.of("pillar_block","minecraft:acacia_log"));
                boolean alongX=front.getAxis()==Direction.Axis.X;
                var across=alongX?Direction.SOUTH:Direction.EAST;
                var start=ANCHOR.add(front==Direction.EAST?8:0,0,front==Direction.SOUTH?8:0);
                int posts=0;
                for(int x=0;x<width;x++) {
                    var p=start.offset(across,x);
                    var rear=p.offset(front,-8);
                    boolean column=cells.get(rear.up()).isOf(Blocks.ACACIA_LOG);
                    if(column) posts++;
                    for(int y=1;y<=5;y++) assertEquals(column,cells.get(p.up(y)).isOf(Blocks.ACACIA_LOG));
                    if(x==width/2-1 || x==width/2)
                        for(int y=1;y<=3;y++) assertTrue(air(cells,p.up(y)));
                }
                assertEquals(width==7?2:width>=19?6:4,posts);
            }
    }

    @Test void mainTransomAndMirroredGableWindowsFollowRotations() {
        var stone=Blocks.STONE.getDefaultState();
        var options=ChineseCourtyardRoomGenerator.options(Map.of("window_block","minecraft:glass",
                "panel_block","minecraft:birch_planks","bracket_stair_block","minecraft:oak_stairs"),
                stone,stone,stone,stone);
        for (int depth:new int[]{7,8,9,10,11,12})
            for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                var cells=new HashMap<BlockPos,BlockState>();
                boolean x=front.getAxis()==Direction.Axis.X;
                var across=x?Direction.SOUTH:Direction.EAST;
                ChineseCourtyardRoomGenerator.generate(x?depth:19,x?19:depth,front,"main_hall",ANCHOR,options)
                        .forEach(b->cells.put(b.getPos(),b.getTargetState()));
                var start=ANCHOR.add(front==Direction.EAST?depth-1:0,0,front==Direction.SOUTH?depth-1:0);
                for (int i:new int[]{8,9}) {
                    var door=start.offset(across,i);
                    for (int y=1;y<=3;y++) assertTrue(air(cells,door.up(y)));
                    assertTrue(cells.get(door.up(4)).isOf(Blocks.DARK_OAK_LOG));
                    assertTrue(cells.get(door.up(5)).isOf(Blocks.GLASS));
                    assertTrue(cells.get(door.up(6)).isOf(Blocks.DARK_OAK_LOG));
                }
                for (int side:new int[]{0,18}) {
                    var corner=start.offset(across,side);
                    int windows=0;
                    for (int i=1;i<depth-1;i++) {
                        var p=corner.offset(front,-i);
                        if (!cells.get(p.up(2)).isOf(Blocks.GLASS)) continue;
                        windows++;
                        assertTrue(cells.get(p.up()).isOf(Blocks.BIRCH_PLANKS));
                        assertTrue(cells.get(corner.offset(front,i-depth+1).up(2)).isOf(Blocks.GLASS));
                    }
                    assertEquals(2,windows);
                }
            }
    }

    @Test void beamRingHasOneSolidPerCellAndVerticalCornerJoints() {
        var stone=Blocks.STONE.getDefaultState();
        var options=ChineseCourtyardRoomGenerator.options(Map.of("beam_block","minecraft:birch_log",
                "pillar_block","minecraft:acacia_log","roofOverhang",0),stone,stone,stone,stone);
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(int depth:new int[]{9,10}) {
                boolean x=front.getAxis()==Direction.Axis.X;
                int w=x?depth:19,d=x?19:depth;
                var ring=new HashMap<BlockPos,BlockState>();
                for(var block:ChineseCourtyardRoomGenerator.generate(w,d,front,"main_hall",ANCHOR,options)) {
                    var p=block.getPos().subtract(ANCHOR);
                    if(p.getY()!=6 || block.getTargetState().isAir()) continue;
                    assertNull(ring.put(p,block.getTargetState()),p.toString());
                }
                assertEquals(2*(w+d)-4,ring.size());
                ring.forEach((p,state)->{
                    boolean endX=p.getX()==0 || p.getX()==w-1;
                    boolean endZ=p.getZ()==0 || p.getZ()==d-1;
                    assertTrue(endX || endZ);
                    assertTrue(state.isOf(Blocks.BIRCH_LOG));
                    assertEquals(endX && endZ ? Direction.Axis.Y : endX ? Direction.Axis.Z : Direction.Axis.X,
                            state.get(net.minecraft.state.property.Properties.AXIS));
                });
            }
    }

    @Test void pairedBracesMeetPostsAndBeamsOnAllFourWalls() {
        for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var cells=facade(19,front,Map.of("roofOverhang",0,"bracket_stair_block","minecraft:oak_stairs",
                    "pillar_block","minecraft:acacia_log","beam_block","minecraft:birch_log"));
            int braces=0;
            for (var cell:cells.entrySet()) {
                var state=cell.getValue();
                if (!state.isOf(Blocks.OAK_STAIRS)) continue;
                var p=cell.getKey();
                var toward=state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING);
                assertTrue(cells.get(p.offset(toward)).isOf(Blocks.ACACIA_LOG));
                assertTrue(cells.get(p.up()).isOf(Blocks.BIRCH_LOG));
                assertEquals(toward.getAxis(),cells.get(p.up()).get(net.minecraft.state.property.Properties.AXIS));
                braces++;
            }
            assertEquals(28,braces); // Five bays on each facade, two on each gable.
        }
    }

    @Test void eaveBracesTrackTheRoofAndColumnGridAcrossRotations() {
        for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int e:new int[]{1,2,3}) for (String form:List.of("ying_shan","xuan_shan","wu_dian","xie_shan")) {
                int lift=form.equals("wu_dian")||form.equals("xie_shan")?3:0;
                var cells=facade(19,front,Map.of("roofType",form,"roofCornerLift",lift,"roofOverhang",e,
                        "bracket_stair_block","minecraft:oak_stairs","beam_block","minecraft:birch_log",
                        "roof_block","minecraft:bricks"));
                var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
                var start=ANCHOR.add(front==Direction.EAST?8:0,6,front==Direction.SOUTH?8:0);
                for (var out:List.of(front,front.getOpposite())) for (int x:new int[]{0,3,6,12,15,18}) {
                    var post=start.offset(across,x).offset(front,out==front?0:-8);
                    for (int i=1;i<e;i++) assertTrue(cells.get(post.offset(out,i)).isOf(Blocks.BIRCH_LOG));
                    var tip=post.offset(out,e);
                    assertTrue(cells.get(tip).isOf(Blocks.OAK_STAIRS));
                    assertEquals(out.getOpposite(),cells.get(tip).get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
                    var contact=tip.up();
                    while (cells.get(contact)!=null && cells.get(contact).isOf(Blocks.DARK_OAK_LOG)) contact=contact.up();
                    assertTrue(cells.get(contact)!=null && cells.get(contact).isOf(Blocks.BRICKS),form+" "+contact);
                }
            }
    }

    @Test void evenSideWallsMirrorPostsBracesAndHipSupports() {
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(int depth:new int[]{8,10,12}) for(String form:List.of("wu_dian","xie_shan")) {
                var cells=facade(19,depth,front,Map.of("roofType",form,"roofOverhang",2,
                        "pillar_block","minecraft:acacia_log","bracket_stair_block","minecraft:oak_stairs",
                        "window_block","minecraft:glass"));
                var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
                var start=ANCHOR.add(front==Direction.EAST?depth-1:0,0,front==Direction.SOUTH?depth-1:0);
                for(var out:List.of(across,across.getOpposite())) {
                    var end=start.offset(across,out==across?18:0);
                    for(int row:new int[]{depth/2-1,depth/2}) {
                        var post=end.offset(front,-row);
                        assertTrue(cells.get(post.up(2)).isOf(Blocks.ACACIA_LOG));
                        assertTrue(cells.get(post.up(6).offset(out,2)).isOf(Blocks.OAK_STAIRS));
                    }
                    for(int row:new int[]{depth/2-2,depth/2+1})
                        assertTrue(cells.get(end.offset(front,-row).up(5)).isOf(Blocks.OAK_STAIRS));
                }
            }
    }

    @Test void sideSupportsRespectGableFormAndMeetTilesAfterRotation() {
        for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int e:new int[]{1,2,3}) for (String form:List.of("ying_shan","xuan_shan","wu_dian","xie_shan")) {
                boolean hip=form.equals("wu_dian")||form.equals("xie_shan");
                var cells=facade(19,front,Map.of("roofType",form,"roofCornerLift",hip?3:0,"roofOverhang",e,
                        "bracket_stair_block","minecraft:oak_stairs","beam_block","minecraft:birch_log",
                        "roof_block","minecraft:bricks"));
                var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
                var start=ANCHOR.add(front==Direction.EAST?8:0,6,front==Direction.SOUTH?8:0);
                for (var out:List.of(across,across.getOpposite())) for (int z:new int[]{0,2,4,6,8}) {
                    var root=start.offset(across,out==across?18:0).offset(front,-z);
                    var tip=root.offset(out,e);
                    if (form.equals("ying_shan")) {
                        for (int y=0;y<7;y++) assertTrue(air(cells,tip.up(y)));
                        continue;
                    }
                    if (hip && (z==2 || z==6)) continue;
                    int y=1;
                    while (y<7 && !cells.getOrDefault(tip.up(y),Blocks.AIR.getDefaultState()).isOf(Blocks.BRICKS)) y++;
                    assertTrue(y<7,form+" "+tip);
                    if (hip) {
                        assertTrue(cells.get(tip).isOf(Blocks.OAK_STAIRS));
                        assertEquals(out.getOpposite(),cells.get(tip).get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
                        for (int i=1;i<y;i++) assertTrue(cells.get(tip.up(i)).isOf(Blocks.DARK_OAK_LOG));
                    } else {
                        assertFalse(air(cells,root.up(y-1)));
                        for (int i=1;i<=e;i++) {
                            var beam=cells.get(root.up(y-1).offset(out,i));
                            assertTrue(beam.isOf(Blocks.BIRCH_LOG));
                            assertEquals(out.getAxis(),beam.get(net.minecraft.state.property.Properties.AXIS));
                        }
                    }
                }
            }
    }

    @Test void evenSuspendedGablesCarryBothRidgeRowsSymmetrically() {
        var stone=Blocks.STONE.getDefaultState();
        var options=ChineseCourtyardRoomGenerator.options(Map.of("roofType","xuan_shan","roofOverhang",2,
                "beam_block","minecraft:birch_log","bracket_stair_block","minecraft:oak_stairs"),stone,stone,stone,stone);
        for (int depth:new int[]{8,10,12}) {
            var cells=new HashMap<BlockPos,BlockState>();
            ChineseCourtyardRoomGenerator.generate(19,depth,Direction.SOUTH,"main_hall",ANCHOR,options)
                    .forEach(b->cells.put(b.getPos(),b.getTargetState()));
            for (int x:new int[]{-2,20}) {
                int count=0;
                for (int z=0;z<depth;z++) for (int y=6;y<=14;y++) {
                    var beam=cells.get(ANCHOR.add(x,y,z));
                    if (beam==null || !beam.isOf(Blocks.BIRCH_LOG)) continue;
                    count++;
                    assertEquals(beam,cells.get(ANCHOR.add(x,y,depth-1-z)));
                    assertTrue(cells.get(ANCHOR.add(x,y+1,z)).isOf(Blocks.STONE));
                }
                assertEquals(6,count);
            }
        }
    }

    @Test void bargeboardGrainFollowsVisibleStepsAndRoomRotation() {
        for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (String form:List.of("xuan_shan","xie_shan")) {
                var params=new HashMap<String,Object>(Map.of("roofType",form,"roofOverhang",2,
                        "roofRise",12,"roofCurve",65,"trim_block","minecraft:oak_log"));
                var base=facade(19,11,front,params);
                params.put("includeBargeboards",true);
                var detailed=facade(19,11,front,params);
                var boards=new java.util.HashSet<BlockPos>();
                detailed.forEach((pos,state)->{
                    if (!state.equals(base.get(pos))) {
                        assertTrue(air(base,pos));
                        assertTrue(state.isOf(Blocks.OAK_LOG));
                        boards.add(pos);
                    }
                });
                assertFalse(boards.isEmpty(),form);
                for (var pos:boards)
                    assertEquals(boards.contains(pos.up())?Direction.Axis.Y:front.getAxis(),
                            detailed.get(pos).get(net.minecraft.state.property.Properties.AXIS),form+" "+front+" "+pos);
            }
    }

    @Test void gableDetailsFillOnlyFreeEdgesAndPreservePurlins() {
        for (var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (String form:List.of("xuan_shan","xie_shan","ying_shan","wu_dian")) {
                var params=new HashMap<String,Object>(Map.of("roofType",form,"roofOverhang",2,"roofRise",7,
                        "roof_block","minecraft:bricks","trim_block","minecraft:birch_planks",
                        "beam_block","minecraft:acacia_log","bracket_stair_block","minecraft:oak_stairs"));
                var base=facade(19,front,params);
                params.put("includeGableTrim",true);
                var trimmed=facade(19,front,params);
                params.put("includeBargeboards",true);
                var detailed=facade(19,front,params);
                if (form.equals("ying_shan") || form.equals("wu_dian")) {
                    assertEquals(base,detailed);
                    continue;
                }
                assertTrue(trimmed.values().stream().anyMatch(state->state.isOf(Blocks.BIRCH_PLANKS)),form);
                int boards=0;
                for (var cell:detailed.entrySet()) {
                    var pos=cell.getKey();
                    if (cell.getValue().equals(trimmed.get(pos))) continue;
                    assertTrue(air(trimmed,pos));
                    assertTrue(cell.getValue().isOf(Blocks.BIRCH_PLANKS));
                    boards++;
                }
                assertTrue(boards>0,form+" "+front);
                for (var cell:base.entrySet()) if (cell.getValue().isOf(Blocks.BRICKS)
                        || cell.getValue().isOf(Blocks.ACACIA_LOG) || cell.getValue().isOf(Blocks.OAK_STAIRS))
                    assertEquals(cell.getValue(),detailed.get(cell.getKey()));
            }
        assertThrows(IllegalArgumentException.class,()->facade(19,Direction.SOUTH,Map.of("includeBargeboards","false")));
    }

    @Test void evenXieshanRidgeRowsAndAllFourHipsRotateTogether() {
        for (int depth:new int[]{8,10,14}) for (int e:new int[]{1,3}) {
            int width=18, inset=depth==8?1:2;
            var params=Map.<String,Object>of("roofType","xie_shan","roofOverhang",e,
                    "roofRise",12,"roofCurve",100,"roofCornerLift",3,"ridge_block","minecraft:gold_block",
                    "includeBargeboards",true,"includeGableTrim",true,"bracket_stair_block","minecraft:oak_stairs");
            Set<BlockPos> reference=null;
            for (var front:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
                var ridge=new HashSet<BlockPos>();
                boolean swap=front.getAxis()==Direction.Axis.X;
                facade(width,depth,front,params).forEach((pos,state)->{
                    if (!state.isOf(Blocks.GOLD_BLOCK)) return;
                    var p=pos.subtract(ANCHOR);
                    ridge.add(swap ? new BlockPos(p.getZ(),p.getY(),p.getX()) : p);
                });
                if (reference==null) reference=Set.copyOf(ridge);
                else assertEquals(reference,ridge,front.toString());
                for (int x=inset;x<width-inset;x++)
                    for (int z:new int[]{depth/2-1,depth/2}) assertTrue(ridge.contains(new BlockPos(x,19,z)));
                for (int x:new int[]{-e,width-1+e}) for (int z:new int[]{-e,depth-1+e})
                    assertTrue(ridge.contains(new BlockPos(x,10,z)));
                assertRidgeConnected(ridge,new BlockPos(inset,19,depth/2),front+" depth="+depth+" e="+e);
            }
        }
    }

    private static void assertRidgeConnected(Set<BlockPos> ridge,BlockPos start,String context) {
        var remaining=new HashSet<>(ridge);
        var queue=new ArrayDeque<BlockPos>();
        queue.add(start);
        while (!queue.isEmpty()) {
            var pos=queue.remove();
            if (remaining.remove(pos)) for (var dir:Direction.values()) queue.add(pos.offset(dir));
        }
        assertTrue(remaining.isEmpty(),context);
    }

    @Test void xieshanRidgeFinishConnectsAllCornersWithoutChangingTheShell() {
        for (int width:new int[]{7,8,19,20}) for (int e=0;e<=3;e++)
            for (int rise:new int[]{3,12}) for (int curve:new int[]{0,100}) {
                var params=new HashMap<String,Object>(Map.of("roofType","xie_shan","roofOverhang",e,
                        "roofRise",rise,"roofCurve",curve,"roofCornerLift",e==0?0:3,"roof_block","minecraft:bricks"));
                var original=facade(width,Direction.SOUTH,params);
                params.put("ridge_block","minecraft:gold_block");
                var cells=facade(width,Direction.SOUTH,params);
                assertEquals(original.keySet(),cells.keySet());
                var ridge=new HashSet<BlockPos>();
                cells.forEach((p,state)->{
                    if (state.isOf(Blocks.GOLD_BLOCK)) {
                        assertTrue(original.get(p).isOf(Blocks.BRICKS));
                        ridge.add(p);
                    } else assertEquals(original.get(p),state);
                });
                int inset=width<9?1:2;
                for (int x=inset;x<width-inset;x++) assertTrue(ridge.contains(ANCHOR.add(x,7+rise,4)));
                for (int x:new int[]{-e,width-1+e}) for (int z:new int[]{-e,8+e})
                    assertTrue(ridge.contains(ANCHOR.add(x,7+(e==0?0:3),z)));
                assertRidgeConnected(ridge,ANCHOR.add(inset,7+rise,4),params+" width="+width);
            }
        assertThrows(IllegalArgumentException.class,()->facade(19,Direction.SOUTH,Map.of("ridge_block","minecraft:oak_stairs")));
    }

    @Test void narrowEntranceOmitsBothBracesWhenOnlyOneFits() {
        var cells=facade(9,Direction.SOUTH,Map.of("bracket_stair_block","minecraft:oak_stairs"));
        for (int x=3;x<=5;x++) assertFalse(cells.get(ANCHOR.add(x,5,8)).isOf(Blocks.OAK_STAIRS));
    }

    @Test void wideDoorLightsAlignWithTransomAndKeepThePanelBelow() {
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var cells=facade(20,front,Map.of("facadeBays",1,"window_block","minecraft:glass",
                    "door_frame_block","minecraft:acacia_log","panel_block","minecraft:birch_planks"));
            var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
            var start=ANCHOR.add(front==Direction.EAST?8:0,0,front==Direction.SOUTH?8:0);
            for(int x:new int[]{4,15}) {
                var p=start.offset(across,x);
                assertTrue(cells.get(p.up()).isOf(Blocks.BIRCH_PLANKS));
                for(int y:new int[]{2,3,5}) assertTrue(cells.get(p.up(y)).isOf(Blocks.ACACIA_LOG));
                for(int side:new int[]{-1,1}) assertTrue(cells.get(p.offset(across,side).up(2)).isOf(Blocks.GLASS));
            }
            for(int x:new int[]{9,10}) {
                var p=start.offset(across,x);
                for(int y=1;y<=3;y++) assertTrue(air(cells,p.up(y)));
                assertTrue(cells.get(p.up(5)).isOf(Blocks.GLASS));
            }
        }
    }

    @Test void fiveBayPanelsAndInvertedBracketsStayBelowTheBeam() {
        var cells=facade(19,Direction.SOUTH,Map.of("facadeBays",5,"panel_block","minecraft:birch_planks",
                "window_block","minecraft:glass","bracket_stair_block","minecraft:oak_stairs"));
        var row=ANCHOR.add(0,0,8);
        for(int x:new int[]{0,3,6,12,15,18}) assertTrue(cells.get(row.add(x,3,0)).isOf(Blocks.DARK_OAK_LOG));
        for(int x:new int[]{1,2,4,5,7,10,13,14,16,17}) {
            assertTrue(cells.get(row.add(x,1,0)).isOf(Blocks.BIRCH_PLANKS));
            assertTrue(cells.get(row.add(x,2,0)).isOf(Blocks.GLASS));
        }
        assertTrue(cells.get(row.add(11,2,0)).isOf(Blocks.STONE));
        var framed=facade(19,Direction.SOUTH,Map.of("facadeBays",5,"door_frame_block","minecraft:acacia_log",
                "window_block","minecraft:glass"));
        for(int x:new int[]{7,10}) assertTrue(framed.get(row.add(x,2,0)).isOf(Blocks.ACACIA_LOG));
        assertTrue(framed.get(row.add(11,2,0)).isOf(Blocks.STONE));
        for(int x:new int[]{1,2}) {
            var brace=cells.get(row.add(x,5,0));
            assertTrue(brace.isOf(Blocks.OAK_STAIRS));
            assertEquals(net.minecraft.block.enums.BlockHalf.TOP,brace.get(net.minecraft.state.property.Properties.BLOCK_HALF));
            assertEquals(x==1?Direction.WEST:Direction.EAST,brace.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
            assertTrue(cells.get(row.add(x,6,0)).isOf(Blocks.DARK_OAK_LOG));
        }
        assertThrows(IllegalArgumentException.class,()->facade(12,Direction.SOUTH,Map.of("facadeBays",5)));
        assertThrows(IllegalArgumentException.class,()->facade(19,Direction.SOUTH,Map.of("facadeBays",4)));
        assertThrows(IllegalArgumentException.class,()->facade(19,Direction.SOUTH,Map.of("bracket_stair_block","minecraft:stone")));
    }
}
