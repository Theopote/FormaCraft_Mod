package com.formacraft.server.compiler;

import com.formacraft.common.skeleton.rect.RectEnclosurePlan;
import com.formacraft.server.skeleton.rect.RectEnclosureInterpreter;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import static org.junit.jupiter.api.Assertions.*;

class EnclosureGateClearanceTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void copingKeepsTheGateOpenAndTheHeaderContinuous() {
        var stone=Blocks.STONE.getDefaultState();
        var cap=Blocks.BRICKS.getDefaultState();
        var band=Blocks.GRANITE.getDefaultState();
        var origin=new BlockPos(19,70,-12);
        for (var side:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST})
            for (int h:new int[]{2,3,4,6}) for (int thickness:new int[]{1,2})
                for (int width:new int[]{0,1,3}) for (boolean arcade:new boolean[]{false,true})
                    for (int overhang:new int[]{0,1}) for (int layers:new int[]{1,2,3}) {
                        var plan=new RectEnclosurePlan(20,21,h,thickness,side,width);
                        var generator=new RectEnclosureInterpreter(stone,cap,band,layers,overhang,stone,arcade);
                        var cells=new HashMap<BlockPos,BlockState>();
                        var writes=generator.interpret(plan,origin,null);
                        for (var block:writes)
                            cells.put(block.getPos(),block.getTargetState());
                        for(int x:new int[]{-10,9}) for(int z:new int[]{-10,10}) {
                            var corner=origin.add(x,0,z);
                            assertEquals(1L,writes.stream().filter(b->b.getPos().equals(corner)).count());
                            assertEquals(stone,cells.get(corner));
                            for(int projection=0;projection<=overhang;projection++) {
                                var top=corner.add(Integer.signum(x)*projection,h,Integer.signum(z)*projection);
                                assertEquals(cap,cells.get(top));
                                for(int row=1;row<Math.min(h,layers);row++)
                                    assertEquals(band,cells.get(top.up(-row)));
                            }
                        }
                        var gate=origin.offset(side,side==Direction.EAST?9:10);
                        int clear=width==0?0:Math.max(2,Math.min(h-1,arcade?4:2));
                        for (int i=0;i<thickness;i++) {
                            var base=gate.offset(side.getOpposite(),i);
                            for (int y=1;y<=h;y++)
                                assertEquals(y<=clear,cells.get(base.up(y)).isAir());
                        }
                        var edge=gate.offset(side,overhang);
                        for(int row=0;row<layers && h-row>clear;row++) {
                            var finish=row==0?cap:band;
                            assertEquals(finish,cells.get(gate.up(h-row)));
                            assertEquals(finish,cells.get(edge.up(h-row)));
                        }
                        if (overhang>0) for (int y=1;y<=clear;y++)
                            assertFalse(cells.containsKey(edge.up(y)));
                        var offAxis=edge.offset(side.rotateYClockwise(),3);
                        assertEquals(cap,cells.get(offAxis.up(h)));
                        if (layers>=2) assertEquals(band,cells.get(offAxis.up(h-1)));
                    }
    }
}
