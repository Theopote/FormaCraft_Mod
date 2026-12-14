package com.formacraft.common.patch.history;

import com.formacraft.common.world.BlockSnapshot;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.StairShape;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * J-02: Undo/Redo ReplaySnapshotMatcher must match neighbor-updated connection/shape states
 * for stairs, fences, walls, and panes while keeping facing/waterlogging/NBT strictly exact.
 */
class ReplaySnapshotMatcherTest {

    @BeforeAll
    static void init() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void matchesConnectingStairsFenceWallAndPane() {
        var stairA = BlockSnapshot.of(Blocks.OAK_STAIRS.getDefaultState()
                .with(Properties.HORIZONTAL_FACING, Direction.NORTH)
                .with(Properties.STAIR_SHAPE, StairShape.STRAIGHT), null);
        var stairB = BlockSnapshot.of(Blocks.OAK_STAIRS.getDefaultState()
                .with(Properties.HORIZONTAL_FACING, Direction.NORTH)
                .with(Properties.STAIR_SHAPE, StairShape.INNER_LEFT), null);
        var stairWrongFacing = BlockSnapshot.of(Blocks.OAK_STAIRS.getDefaultState()
                .with(Properties.HORIZONTAL_FACING, Direction.SOUTH)
                .with(Properties.STAIR_SHAPE, StairShape.STRAIGHT), null);

        assertTrue(ReplaySnapshotMatcher.matches(stairA, stairB),
                "Stair shape rewrite by neighbor update must match");
        assertFalse(ReplaySnapshotMatcher.matches(stairA, stairWrongFacing),
                "Stair facing mismatch must NOT match");

        var fenceA = BlockSnapshot.of(Blocks.OAK_FENCE.getDefaultState()
                .with(Properties.NORTH, false), null);
        var fenceB = BlockSnapshot.of(Blocks.OAK_FENCE.getDefaultState()
                .with(Properties.NORTH, true).with(Properties.EAST, true), null);
        assertTrue(ReplaySnapshotMatcher.matches(fenceA, fenceB),
                "Fence cardinal connection rewrite must match");

        var wallA = BlockSnapshot.of(Blocks.COBBLESTONE_WALL.getDefaultState()
                .with(Properties.UP, true), null);
        var wallB = BlockSnapshot.of(Blocks.COBBLESTONE_WALL.getDefaultState()
                .with(Properties.UP, false), null);
        assertTrue(ReplaySnapshotMatcher.matches(wallA, wallB),
                "Wall connection/up rewrite must match");

        var paneDry = BlockSnapshot.of(Blocks.GLASS_PANE.getDefaultState()
                .with(Properties.WATERLOGGED, false), null);
        var paneWet = BlockSnapshot.of(Blocks.GLASS_PANE.getDefaultState()
                .with(Properties.WATERLOGGED, true), null);
        assertFalse(ReplaySnapshotMatcher.matches(paneDry, paneWet),
                "Waterlogging mismatch must NOT match");
    }
}
