package com.formacraft.common.patch.history;

import com.formacraft.common.world.BlockSnapshot;
import net.minecraft.block.Block;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBlock;
import net.minecraft.state.property.Property;
import java.util.Objects;
import java.util.Set;

/**
 * J-02: Replay-only equivalence for neighbor-derived connection/shape properties on
 * stairs, fences, panes, and walls (aligned with PatchExecutor.matchesTargetState).
 * Facing, half, waterlogging, block type, and block-entity NBT remain strictly exact.
 */
final class ReplaySnapshotMatcher {
    private static final Set<String> CONNECTED_PROPS = Set.of("north", "south", "east", "west", "up");

    private ReplaySnapshotMatcher() {}

    static boolean matches(BlockSnapshot actual, BlockSnapshot expected) {
        if (actual == null || expected == null) return false;
        if (actual.equals(expected)) return true;
        if (!Objects.equals(actual.blockEntityNbt(), expected.blockEntityNbt())) return false;
        Block block = actual.state().getBlock();
        if (block != expected.state().getBlock()) return false;
        boolean stairs = block instanceof StairsBlock;
        boolean connected = block instanceof FenceBlock || block instanceof PaneBlock || block instanceof WallBlock;
        if (!stairs && !connected) return false;
        for (Property<?> property : expected.state().getProperties()) {
            String name = property.getName();
            if (stairs && "shape".equals(name)) continue;
            if (connected && CONNECTED_PROPS.contains(name)) continue;
            if (!actual.state().contains(property)) return false;
            if (!Objects.equals(actual.state().get(property), expected.state().get(property))) return false;
        }
        return true;
    }
}
