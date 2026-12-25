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
        for (int lane:new int[]{-2,1}) {
            var road=new BlockPos(lane,0,6);
            var wall=new BlockPos(0,0,-6);
            var details=new CourtyardEntranceDetails(List.of(new PlannedBlock(wall,stone)),
                    List.of(new PlannedBlock(road,stone)));
            details.steps(new BlockPos(0,0,4),Direction.SOUTH,room);
            details.perimeter(BlockPos.ORIGIN,part,Direction.SOUTH,room);
            var cells=details.result();
            assertTrue(cells.stream().noneMatch(b->b.getPos().equals(wall)));
            assertTrue(cells.stream().anyMatch(b->b.getPos().equals(wall.east()) && b.getTargetState().isOf(Blocks.GRANITE)));
            for (int side:new int[]{-2,1})
                assertFalse(cells.stream().anyMatch(b->b.getPos().equals(new BlockPos(side,2,5))));
        }
    }
}
