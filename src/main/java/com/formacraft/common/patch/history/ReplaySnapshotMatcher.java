package com.formacraft.common.patch.history;

import com.formacraft.common.world.BlockSnapshot;
import net.minecraft.block.Block;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.state.property.Property;
import java.util.Objects;
import java.util.Set;

/**
 * Replay-only equivalence for neighbor-derived connection/shape properties on panes and stairs.
 * <p>
 * Per Phase 1 contract lock ({@code ConnectedBlockReplayContractTest}), fences and walls remain
 * strictly matched so neighbor edits next to fences/walls still surface as undo conflicts.
 * Facing, half, waterlogging, block type, and block-entity NBT remain strictly exact.
 */
final class ReplaySnapshotMatcher {
    private static final Set<String> PANE_CONN_PROPS = Set.of("north", "south", "east", "west");

    private ReplaySnapshotMatcher() {}

    static boolean matches(BlockSnapshot actual, BlockSnapshot expected) {
        if (actual == null || expected == null) return false;
        if (actual.equals(expected)) return true;
        if (!Objects.equals(actual.blockEntityNbt(), expected.blockEntityNbt())) return false;
        Block block = actual.state().getBlock();
        if (block != expected.state().getBlock()) return false;
        boolean stairs = block instanceof StairsBlock;
        boolean pane = block instanceof PaneBlock;
        if (!stairs && !pane) return false;
        for (Property<?> property : expected.state().getProperties()) {
            String name = property.getName();
            if (stairs && "shape".equals(name)) continue;
            if (pane && PANE_CONN_PROPS.contains(name)) continue;
            if (!actual.state().contains(property)) return false;
            if (!Objects.equals(actual.state().get(property), expected.state().get(property))) return false;
        }
        return true;
    }
}
