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
}
