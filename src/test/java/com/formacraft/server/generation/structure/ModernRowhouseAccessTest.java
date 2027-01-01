package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.BuildingSpec;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ModernRowhouseAccessTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos START=new BlockPos(-22,63,37);

    @Test void eachHomeHasClearAccessAndSeparateFloors() {
        for(var front:Direction.Type.HORIZONTAL) for(int h=3;h<=6;h++)
            for(int depth:new int[]{7,9,11}) for(int floors=1;floors<=4;floors++) for(int width:new int[]{5,7}) {
                var spec=new BuildingSpec();
                spec.setExtra(Map.of("units",3,"unitWidth",width,"depth",depth,"floors",floors,"floorHeight",h,
                        "layout",Map.of("entranceFacing",front.name())));
                var grid=new HashMap<BlockPos,BlockState>();
                new ModernBauhausRowhouseGenerator().generate(spec,START,null).getBlocks()
                        .forEach(c->grid.put(c.getPos(),c.getTargetState()));
                for(int i=0;i<3;i++) {
                    var door=START.offset(front.rotateYCounterclockwise(),width*i+width/2).offset(front,depth-1).up(3);
                    for(int lane=0;lane<2;lane++) {
                        var entry=door.offset(front.rotateYClockwise(),lane);
                        clear(grid,entry,2);
                        assertFalse(grid.get(entry.up(h)).isAir(),"lintel must close at slab level");
                        for(int run=1;run<=3;run++) {
                            var step=entry.offset(front,run).down(run-1);
                            tread(grid,step,front);
                            clear(grid,step,run==1?2:3);
                        }
                        var apron=entry.offset(front,4).down(3);
                        assertFalse(grid.get(apron).isAir());
                        clear(grid,apron,3);
                    }
                    var back=door.offset(front.getOpposite(),depth-1);
                    var side=back.offset(front.rotateYCounterclockwise());
                    if(i>0) {
                        var partition=back.offset(front.rotateYClockwise(),width/2);
                        for(int z=0;z<depth;z++) for(int y=1;y<=floors*h;y++)
                            assertFalse(grid.get(partition.offset(front,z).up(y)).isAir());
                    }
                    for(int level=0;level<floors;level++) {
                        for(int z=1;z<depth-1;z++) {
                            var aisle=back.offset(front,z).up(level*h);
                            assertFalse(grid.get(aisle).isAir());
                            clear(grid,aisle,2);
                            if(z==depth/2) assertTrue(grid.get(aisle.up(h)).getLuminance()>0);
                        }
                        if(level==floors-1) break;
                        var base=side.up(level*h);
                        if(h>=4 && depth>=h+4) {
                            clear(grid,base.offset(front,h+2),3);
                            for(int j=1;j<=h;j++) {
                                var step=base.offset(front,h+2-j).up(j);
                                tread(grid,step,front);
                                clear(grid,step,j==h?2:3);
                            }
                            clear(grid,base.offset(front).up(h),2);
                        } else {
                            for(int j=1;j<=h;j++) {
                                var rung=base.offset(front,2).up(j);
                                assertTrue(grid.get(rung).isOf(Blocks.LADDER));
                                assertEquals(front,grid.get(rung).get(Properties.HORIZONTAL_FACING));
                                assertFalse(grid.get(rung.offset(front.getOpposite())).isAir());
                            }
                        }
                    }
                }
            }
    }

    private static void clear(Map<BlockPos,BlockState> grid,BlockPos pos,int height) {
        for(int dy=1;dy<=height;dy++) assertTrue(grid.get(pos.up(dy)).isAir(),pos.toString());
    }

    private static void tread(Map<BlockPos,BlockState> grid,BlockPos pos,Direction front) {
        assertInstanceOf(net.minecraft.block.StairsBlock.class,grid.get(pos).getBlock(),pos.toString());
        assertEquals(front.getOpposite(),grid.get(pos).get(Properties.HORIZONTAL_FACING));
    }

    @Test void familyRoomsKeepAislesLandingsAndBedPairsAcrossRotations() {
        for (var front : Direction.Type.HORIZONTAL) for (int floors : new int[]{1,2,4})
                for (int h : new int[]{3,4,6}) {
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("units",2,"unitWidth",9,"depth",9,"floors",floors,"floorHeight",h,
                    "interiorLayout","family","layout",Map.of("entranceFacing",front.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new ModernBauhausRowhouseGenerator().generate(spec,START,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var right = front.rotateYCounterclockwise();
            for (int unit=0; unit<2; unit++) for (int level=0; level<floors; level++) {
                var base = START.offset(right,unit*9).up(3+level*h);
                for (int z=1; z<=7; z++) clear(grid,base.offset(right,4).offset(front,z),2);
                var door = base.offset(right,3).offset(front,2).up();
                for (var pos : new BlockPos[]{door,door.up()}) {
                    assertTrue(grid.get(pos).isOf(Blocks.BIRCH_DOOR));
                    assertEquals(right.getOpposite(),grid.get(pos).get(Properties.HORIZONTAL_FACING));
                }
                clear(grid,door.down().offset(right.getOpposite()),2);
                if (level==0) {
                    for (int z=5; z<=7; z++) clear(grid,base.offset(right,2).offset(front,z),2);
                    clear(grid,base.offset(right,3).offset(front,7),2);
                }
                if (level>0 || floors==1) {
                    var foot = base.offset(right,level>0 ? 1 : 6).offset(front,2).up();
                    var head = foot.offset(front.getOpposite());
                    assertTrue(grid.get(foot).isOf(Blocks.WHITE_BED));
                    assertTrue(grid.get(head).isOf(Blocks.WHITE_BED));
                    assertEquals(front.getOpposite(),grid.get(foot).get(Properties.HORIZONTAL_FACING));
                    assertNotEquals(grid.get(foot).get(Properties.BED_PART),grid.get(head).get(Properties.BED_PART));
                }
                if (level+1<floors) {
                    var lane = base.offset(right,5);
                    if (h==4) {
                        clear(grid,lane.offset(front,6),3);
                        clear(grid,lane.offset(front).up(h),2);
                    } else assertTrue(grid.get(lane.offset(front,2).up()).isOf(Blocks.LADDER));
                }
            }
        }
    }

    @Test void splitRoomsOpenIndependentlyAndLeaveBothLandingsClear() {
        for (var front : Direction.Type.HORIZONTAL) for (int width : new int[]{9,11,15})
                for (int depth : new int[]{11,13,19}) {
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("units",2,"unitWidth",width,"depth",depth,"floors",2,"floorHeight",4,
                    "interiorLayout","family","bedrooms",2,"layout",Map.of("entranceFacing",front.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new ModernBauhausRowhouseGenerator().generate(spec,START,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var right = front.rotateYCounterclockwise();
            for (int unit=0;unit<2;unit++) {
                var left = START.offset(right,unit*width).up(3);
                var aisle = left.offset(right,width/2);
                int mid = depth/2;
                for (int z=1;z<depth-1;z++) {
                    clear(grid,aisle.offset(front,z),2);
                    clear(grid,aisle.up(4).offset(front,z),2);
                }
                for (int z : new int[]{mid/2,depth-1-mid/2}) {
                    var doorway = aisle.up(4).offset(front,z).offset(right.getOpposite());
                    assertTrue(grid.get(doorway.up()).isOf(Blocks.BIRCH_DOOR));
                    clear(grid,doorway.offset(right.getOpposite()),2);
                }
                for (int x=1;x<width/2;x++)
                    assertTrue(grid.get(left.up(5).offset(right,x).offset(front,mid)).isOf(Blocks.WHITE_CONCRETE));
                var head = left.up(5).offset(right).offset(front,depth-2);
                assertTrue(grid.get(head).isOf(Blocks.WHITE_BED));
                assertEquals(front,grid.get(head).get(Properties.HORIZONTAL_FACING));
                assertTrue(grid.get(head.offset(front.getOpposite())).isOf(Blocks.WHITE_BED));
                clear(grid,aisle.offset(right).offset(front,6),3);
                clear(grid,aisle.offset(right).offset(front).up(4),2);
                if (width>=11 && depth>=13) {
                    var table = aisle.offset(right,3).offset(front,depth-6);
                    assertTrue(grid.get(table.up()).isOf(Blocks.OAK_PLANKS));
                    clear(grid,table.offset(right.getOpposite()),2);
                }
            }
        }
    }

    @Test void roomWindowsAndCanopiesFollowTheRotatedPlan() {
        for (var front : Direction.Type.HORIZONTAL) for (int height : new int[]{3,4})
                for (int depth : new int[]{11,13}) {
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("units",2,"unitWidth",9,"depth",depth,"floors",3,"floorHeight",height,
                    "interiorLayout","family","bedrooms",3,"layout",Map.of("entranceFacing",front.name())));
            var grid = new HashMap<BlockPos,BlockState>();
            new ModernBauhausRowhouseGenerator().generate(spec,START,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var right = front.rotateYCounterclockwise();
            for (int unit=0;unit<2;unit++) {
                var rear = START.offset(right,unit*9).up(5);
                var face = rear.offset(front,depth-1);
                var pane = grid.get(face.offset(right,6));
                assertTrue(pane.getBlock() instanceof net.minecraft.block.PaneBlock,pane::toString);
                boolean alongX = right.getAxis()==Direction.Axis.X;
                assertTrue(pane.get(alongX ? Properties.EAST : Properties.SOUTH));
                assertTrue(pane.get(alongX ? Properties.WEST : Properties.NORTH));
                assertNotEquals(pane.getBlock(),grid.get(rear.offset(right)).getBlock());
                if (height==4) {
                    assertTrue(grid.get(rear.offset(right).up()).isOf(pane.getBlock()));
                    assertTrue(grid.get(face.offset(right,6).up()).isOf(pane.getBlock()));
                }
                assertEquals(height==4,grid.get(rear.offset(right,5)).isOf(pane.getBlock()));
                assertTrue(grid.get(rear.offset(right,5).up(2*height)).isOf(pane.getBlock()));
                assertFalse(grid.get(rear.offset(right,3).up(height)).isOf(pane.getBlock()));
                assertFalse(grid.get(face.offset(right,3).up(height)).isOf(pane.getBlock()));
                assertTrue(grid.get(face.offset(right,3).up(2*height)).isOf(pane.getBlock()));
                var canopy = face.offset(right,4).offset(front).up(height-2);
                assertFalse(grid.get(canopy).isAir());
                assertEquals(depth==11,grid.get(canopy.offset(front)).isAir());
                clear(grid,face.offset(right,4).offset(front,2).down(3),3);
            }
        }
    }
}
