package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardPartitionTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void rotatedCopingStopsAtActualGatePostsAndOuterWalls() {
        var origin=new BlockPos(31,64,-23);
        var wall=Blocks.STONE.getDefaultState();
        var base=Blocks.GRANITE.getDefaultState();
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST))
            for(int cross:new int[]{40,41}) for(int span:new int[]{9,10}) {
                boolean x=front.getAxis()==Direction.Axis.X;
                int axis=-8, low=1-span/2;
                var corner=x?new BlockPos(axis-3,0,low):new BlockPos(low,0,axis-3);
                var gate=new CourtyardCompoundBuilder.Part("gate_house",corner,x?7:span,x?span:7);
                for(var cap:List.of(Blocks.OAK_LOG.getDefaultState(),Blocks.STONE_BRICK_STAIRS.getDefaultState(),wall)) {
                    var writes=new ArrayList<PlannedBlock>();
                    CourtyardPartition.append(writes,origin,gate,front,cross,3,base,wall,cap);
                    var cells=new HashMap<BlockPos,BlockState>();
                    for(var block:writes) assertNull(cells.put(block.getPos(),block.getTargetState()));
                    assertEquals((cross-span-2)*5,cells.size());
                    for(int c=-cross/2+1;c<cross-cross/2-1;c++) {
                        if(c>=low && c<low+span) continue;
                        var foot=origin.add(x?axis:c,0,x?c:axis);
                        assertEquals(base,cells.get(foot));
                        for(int y=1;y<=3;y++) assertEquals(wall,cells.get(foot.up(y)));
                        var top=cells.get(foot.up(4));
                        if(cap.contains(Properties.AXIS))
                            assertEquals(x?Direction.Axis.Z:Direction.Axis.X,top.get(Properties.AXIS));
                        else if(cap.contains(Properties.HORIZONTAL_FACING))
                            assertEquals(front.getOpposite(),top.get(Properties.HORIZONTAL_FACING));
                        else assertEquals(cap,top);
                    }
                }
            }
    }
}
