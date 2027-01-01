package com.formacraft.server.generation.structure;

import com.formacraft.server.generation.typology.builder.SetbackTowerBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SetbackTowerAccessTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos START=new BlockPos(-22,63,37);

    @Test void fourSidedTierTransitionsToLongAxisAndStopsBeforePartialStep() {
        // No floor plan: the minimum shell is nine cells. At storey 3 the
        // footprint changes 23x15 -> 17x9, then 17x9 -> 11x9 at storey 6.
        var params = Map.<String,Object>of("width",23,"depth",15,"floors",12,"height",48,
                "setbackEveryFloors",3,"setbackStep",3,"layout",Map.of("entranceFacing","SOUTH"));
        var grid = new HashMap<BlockPos,BlockState>();
        SetbackTowerBuilder.generate(params,START,null,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        for (int x=0;x<23;x++) for (int z=0;z<15;z++) {
            int dx=Math.min(x,22-x), dz=Math.min(z,14-z);
            var base=START.add(x,2,z);
            assertFalse(grid.get(base.up(12)).isAir());
            assertEquals(dx>=3 && dz>=3,!grid.get(base.up(24)).isAir());
            boolean crown=dx>=6 && dz>=3;
            assertEquals(crown,!grid.get(base.up(36)).isAir());
            assertEquals(crown,!grid.get(base.up(48)).isAir());
            assertEquals(crown && (dx==6 || dz==3),!grid.get(base.up(49)).isAir());
        }
    }

    @Test void narrowCoreKeepsLongAxisSetbacksAndClosedTerraces() {
        for (var front : Direction.Type.HORIZONTAL) for (boolean longX : new boolean[]{true,false}) {
            int width = longX ? 31 : 11, depth = longX ? 11 : 31;
            var params = Map.<String,Object>of("width",width,"depth",depth,"floors",9,"height",36,
                    "setbackEveryFloors",3,"setbackStep",4,"layout",Map.of("entranceFacing",front.name()),
                    "floor_plan_logic",Map.of("core_w",6,"core_d",6));
            var grid = new HashMap<BlockPos,BlockState>();
            SetbackTowerBuilder.generate(params,START,null,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var right = front.rotateYCounterclockwise();
            var along = longX ? right : front;
            var across = longX ? front : right;
            for (int tier=1;tier<=2;tier++) {
                int inset = tier*4;
                for (int end : new int[]{0,30}) for (int a=0;a<11;a++) {
                    var edge = START.offset(along,end).offset(across,a).up(2+tier*12);
                    int sign = end==0 ? 1 : -1;
                    for (int k=inset-4;k<inset;k++) {
                        var deck = edge.offset(along,sign*k);
                        assertFalse(grid.get(deck).isAir(),"missing terrace at "+deck);
                        assertTrue(grid.get(deck.up()).isAir(),"unretreated wall at "+deck);
                    }
                    var wall = edge.offset(along,sign*inset);
                    assertFalse(grid.get(wall.up()).isAir());
                    if (tier==2) assertFalse(grid.get(wall.up(13)).isAir(),"missing parapet");
                }
            }
            var center = START.offset(right,width/2).offset(front,depth/2).up(2);
            for (int f=0;f<8;f++) for (int j=0;j<4;j++) {
                var stair = center.offset(right,-1).offset(front,j-2).up((f+1)*4-j);
                assertInstanceOf(StairsBlock.class,grid.get(stair).getBlock());
                assertTrue(grid.get(stair.up(2)).isAir());
            }
        }
    }

    @Test void setbacksCloseDecksAndPreserveStoreys() {
        for (var front : Direction.Type.HORIZONTAL) for (int rise=4; rise<=6; rise++)
            for (int setback : new int[]{1,4}) for (boolean bsp : new boolean[]{false,true}) {
                var params = new HashMap<String,Object>();
                params.put("width",19);
                params.put("depth",17);
                params.put("floors",9);
                params.put("height",9*rise);
                params.put("setbackEveryFloors",3);
                params.put("setbackStep",setback);
                params.put("layout",Map.of("entranceFacing",front.name()));
                if (bsp) params.put("floor_plan_logic",Map.of("core_w",6,"core_d",6));
                var grid = new HashMap<BlockPos,BlockState>();
                var plan = SetbackTowerBuilder.generate(params,START,null,null);
                plan.getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
                var right = front.rotateYCounterclockwise();
                int inset = setback == 1 ? 2 : !bsp ? 4 : rise==6 ? 2 : 3;
                var center = START.offset(right,9).offset(front,8).up(2);
                for (int j=1; j<=2; j++) {
                    var step = center.offset(front,8+j).down(j-1);
                    assertInstanceOf(StairsBlock.class,grid.get(step).getBlock());
                    assertEquals(front.getOpposite(),grid.get(step).get(Properties.HORIZONTAL_FACING));
                    assertTrue(grid.get(step.up(2)).isAir());
                }
                for (int x=0; x<19; x++) for (int z=0; z<17; z++) {
                    var base = START.offset(right,x).offset(front,z).up(2);
                    int edge = Math.min(Math.min(x,18-x),Math.min(z,16-z));
                    boolean outside = edge < inset;
                    if (outside) {
                        int terrace = (setback == 1 && edge == 1 ? 6 : 3) * rise;
                        assertFalse(grid.get(base.up(terrace)).isAir());
                        for (int y=terrace+1; y<=9*rise+1; y++) assertTrue(grid.get(base.up(y)).isAir());
                    }
                    assertEquals(outside,grid.get(base.up(9*rise)).isAir());
                    if (edge == inset) {
                        var support = grid.get(base.up(9*rise));
                        assertTrue(support.isFullCube(net.minecraft.world.EmptyBlockView.INSTANCE,base));
                        assertFalse(grid.get(base.up(9*rise+1)).isAir());
                    }
                    assertTrue(grid.get(base.up(9*rise+2)).isAir());
                }
                if (bsp) for (int f=0; f<8; f++) for (int j=0; j<rise; j++) {
                    var step = center.offset(right,-1).offset(front,j-rise/2).up((f+1)*rise-j);
                    assertInstanceOf(StairsBlock.class,grid.get(step).getBlock());
                    assertEquals(front.getOpposite(),grid.get(step).get(Properties.HORIZONTAL_FACING));
                    assertTrue(grid.get(step.up()).isAir());
                    assertTrue(grid.get(step.up(2)).isAir());
                }
            }
    }
}
