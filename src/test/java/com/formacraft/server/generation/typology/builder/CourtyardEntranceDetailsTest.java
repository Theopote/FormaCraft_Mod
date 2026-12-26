package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardEntranceDetailsTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void perimeterMustNotRebuildASingleCheekWhenTheOtherIsBlocked() {
        var stone=Blocks.STONE.getDefaultState();
        var room=ChineseCourtyardRoomGenerator.options(Map.of("plinthHeight",2,
                "plinth_edge_block","minecraft:bricks","apron_block","minecraft:granite"),
                stone,stone,stone,stone);
        var part=new CourtyardCompoundBuilder.Part("main_hall",new BlockPos(-5,0,-4),11,9);
        for (int lane:new int[]{-2,1}) for(int y:new int[]{0,1}) {
            var obstruction=new BlockPos(lane,y,6); // paving or gallery post
            var wall=new BlockPos(0,0,-6);
            var details=new CourtyardEntranceDetails(List.of(new PlannedBlock(wall,stone)),
                    List.of(new PlannedBlock(obstruction,stone)));
            details.steps(new BlockPos(0,0,4),Direction.SOUTH,room,stone);
            details.perimeter(BlockPos.ORIGIN,part,Direction.SOUTH,room);
            var cells=details.result();
            assertEquals(1L,cells.stream().filter(b->b.getPos().equals(obstruction)).count());
            assertTrue(cells.stream().noneMatch(b->b.getPos().equals(wall)));
            assertTrue(cells.stream().anyMatch(b->b.getPos().equals(wall.east()) && b.getTargetState().isOf(Blocks.GRANITE)));
            for (int side:new int[]{-2,1})
                assertFalse(cells.stream().anyMatch(b->b.getPos().equals(new BlockPos(side,2,5))));
        }
    }

    @Test void stairFootUsesCourtyardPavingAndKeepsExistingFloor() {
        var foundation=Blocks.STONE.getDefaultState();
        var paving=Blocks.GRANITE.getDefaultState();
        var existing=Blocks.QUARTZ_BLOCK.getDefaultState();
        for(int height:new int[]{1,2}) {
            var room=ChineseCourtyardRoomGenerator.options(Map.of("plinthHeight",height),
                    foundation,foundation,Blocks.BIRCH_PLANKS.getDefaultState(),foundation);
            for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                var door=new BlockPos(9,64,-12);
                var across=front.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
                var foot=door.offset(front,height+2);
                var neighbor=foot.offset(across,-1);
                var details=new CourtyardEntranceDetails(List.of(),List.of(new PlannedBlock(neighbor,existing)));
                details.steps(door,front,room,paving);
                var states=new java.util.HashMap<BlockPos,net.minecraft.block.BlockState>();
                for(var block:details.result()) states.put(block.getPos(),block.getTargetState());
                assertEquals(paving,states.get(foot));
                assertEquals(existing,states.get(neighbor));
                assertEquals(foundation,states.get(foot.offset(front.getOpposite())));
                for(var p:List.of(foot,neighbor)) for(int y=1;y<=2;y++) assertTrue(states.get(p.up(y)).isAir());
            }
        }
    }

    @Test void screenKeepsTheCrossRoadClearAndBothBypassesOpen() {
        var stone=Blocks.STONE.getDefaultState();
        var center=new BlockPos(17,64,-11);
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var across=front.rotateYClockwise();
            for(int w=0;w<=7;w++) {
                int width=w;
                int edge=Math.max(1,width/2);
                var gate=BlockPos.ORIGIN.offset(front,edge+4);
                var details=new CourtyardEntranceDetails(List.of(),List.of());
                assertEquals(2,details.screen(center,front,gate,width,stone,stone,stone,stone));
                var states=new java.util.HashMap<BlockPos,net.minecraft.block.BlockState>();
                for(var block:details.result()) states.put(block.getPos(),block.getTargetState());
                var base=center.offset(front,edge+1);
                assertEquals(stone,states.get(base.up(4)));
                for(int lane=-4;lane<=4;lane++) {
                    assertTrue(states.get(center.offset(front,edge).offset(across,lane).up()).isAir());
                    if(Math.abs(lane)<3) continue;
                    var bypass=base.offset(across,lane);
                    assertEquals(stone,states.get(bypass));
                    for(int y=1;y<=3;y++) assertTrue(states.get(bypass.up(y)).isAir());
                }
                var tight=new CourtyardEntranceDetails(List.of(),List.of());
                assertThrows(IllegalArgumentException.class,()->tight.screen(center,front,
                        gate.offset(front.getOpposite()),width,stone,stone,stone,stone));
                assertTrue(tight.result().isEmpty());
            }
        }
    }

    @Test void hangingGateKeepsExistingGalleryBeamAndClearPassage() {
        var stone=Blocks.STONE.getDefaultState();
        var beam=Blocks.QUARTZ_BLOCK.getDefaultState();
        var gate=ChineseCourtyardRoomGenerator.options(Map.of("plinthHeight",0),stone,stone,stone,stone);
        var door=new BlockPos(9,64,-12);
        for(var front:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var face=door.offset(front);
            var across=front.rotateYClockwise();
            var existing=face.offset(across,-2).up(4);
            var details=new CourtyardEntranceDetails(List.of(new PlannedBlock(existing,beam)),List.of());
            details.hangingGate(door,front,gate);
            var states=new java.util.HashMap<BlockPos,net.minecraft.block.BlockState>();
            for(var block:details.result()) states.put(block.getPos(),block.getTargetState());
            assertFalse(states.containsKey(existing));
            for(int lane=-2;lane<=2;lane++) {
                var p=face.offset(across,lane);
                assertEquals(stone,states.get(p));
                if(lane!=-2) assertNotNull(states.get(p.up(4)));
                assertEquals(Math.abs(lane)==2,states.containsKey(p.up(3)));
                for(int y=1;y<=2;y++) assertFalse(states.containsKey(p.up(y)));
            }
        }
    }
}
