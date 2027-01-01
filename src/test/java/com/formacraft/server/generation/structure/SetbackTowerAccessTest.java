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
