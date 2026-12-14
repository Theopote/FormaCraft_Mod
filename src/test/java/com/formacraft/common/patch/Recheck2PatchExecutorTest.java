package com.formacraft.common.patch;

import com.formacraft.common.world.BlockMutationAccess;
import com.formacraft.common.world.BlockSnapshot;
import com.formacraft.common.world.SnapshotWriteResult;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PaneBlock;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for recheck-2026-12-14-2.md:
 * - R2-02: Connecting-block patch (glass pane rewritten by neighbor update -> STATE_ONLY) verifies cleanly.
 * - R2-07: Integer.MIN_VALUE offset cannot bypass PatchExecutor offset bounds via Math.abs overflow.
 */
class Recheck2PatchExecutorTest {
    @BeforeAll
    static void bootstrap() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void connectingPaneReturningStateOnlyStillVerifies() {
        Map<BlockPos, BlockState> world = new HashMap<>();
        BlockMutationAccess access = new BlockMutationAccess() {
            @Override public boolean isInsideHeight(BlockPos pos) { return true; }
            @Override public boolean isChunkReady(BlockPos pos) { return true; }
            @Override public BlockState getState(BlockPos pos) {
                return world.getOrDefault(pos, Blocks.AIR.getDefaultState());
            }
            @Override public boolean setState(BlockPos pos, BlockState state) {
                world.put(pos, state);
                return true;
            }
            @Override public BlockSnapshot getSnapshot(BlockPos pos) { return BlockSnapshot.of(getState(pos)); }
            @Override public SnapshotWriteResult writeSnapshot(BlockPos pos, BlockSnapshot snapshot) {
                // Simulate Minecraft neighbor update turning north=true on a placed glass pane -> STATE_ONLY.
                BlockState placed = snapshot.state();
                if (placed.getBlock() instanceof PaneBlock) {
                    world.put(pos, placed.with(PaneBlock.NORTH, true));
                    return SnapshotWriteResult.STATE_ONLY;
                }
                world.put(pos, placed);
                return SnapshotWriteResult.FULL;
            }
        };

        BlockPatch pane = new BlockPatch(BlockPatch.PLACE, 1, 2, 1, "minecraft:glass_pane");
        PatchExecutor.ApplyResult result = PatchExecutor.applyToAccess(access, BlockPos.ORIGIN, List.of(pane));
        assertEquals(1, result.verified(), "Glass pane rewritten by neighbor connection must verify");
        assertEquals(0, result.failedWrites(), "Glass pane must not count as failed write");
    }

    @Test
    void integerMinValueOffsetIsRejected() {
        BlockMutationAccess access = new BlockMutationAccess() {
            @Override public boolean isInsideHeight(BlockPos pos) { return true; }
            @Override public boolean isChunkReady(BlockPos pos) { return true; }
            @Override public BlockState getState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
            @Override public boolean setState(BlockPos pos, BlockState state) { return false; }
            @Override public BlockSnapshot getSnapshot(BlockPos pos) { return BlockSnapshot.of(getState(pos)); }
            @Override public SnapshotWriteResult writeSnapshot(BlockPos pos, BlockSnapshot snapshot) {
                fail("MIN_VALUE offset must be rejected before writeSnapshot");
                return SnapshotWriteResult.ERROR;
            }
        };

        BlockPatch minDx = new BlockPatch(BlockPatch.PLACE, Integer.MIN_VALUE, 0, 0, "minecraft:stone");
        PatchExecutor.ApplyResult result = PatchExecutor.applyToAccess(access, BlockPos.ORIGIN, List.of(minDx));
        assertEquals(1, result.skippedIllegal());
        assertEquals(0, result.verified());
    }

    @Test
    void buildConfirmRangeMatches96BlockLimit() {
        assertTrue(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(
                new BlockPos(0, 64, 0), new BlockPos(96, 64, 0)));
        assertFalse(com.formacraft.server.build.BuildConfirmService.isWithinConfirmRange(
                new BlockPos(0, 64, 0), new BlockPos(97, 64, 0)));
    }
}
