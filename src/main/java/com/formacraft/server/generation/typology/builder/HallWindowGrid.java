package com.formacraft.server.generation.typology.builder;

import net.minecraft.block.BlockState;
import net.minecraft.state.property.Properties;

/** Local mullion positions. Each bay is mirrored independently around its own centre. */
final class HallWindowGrid {
    private HallWindowGrid() {}

    static BlockState alongWall(BlockState state,boolean across) {
        if (!(state.getBlock() instanceof net.minecraft.block.PaneBlock)
                && !(state.getBlock() instanceof net.minecraft.block.FenceBlock)) return state;
        return state.with(Properties.WEST,across).with(Properties.EAST,across)
                .with(Properties.NORTH,!across).with(Properties.SOUTH,!across);
    }

    static boolean matches(BlockState actual, BlockState expected) {
        if (actual == null || !actual.isOf(expected.getBlock())) return false;
        if (!(expected.getBlock() instanceof net.minecraft.block.PaneBlock)
                && !(expected.getBlock() instanceof net.minecraft.block.FenceBlock)) return true;
        // Ignore unrelated state (e.g. waterlogging), but require the planned wall plane.
        return actual.get(Properties.WEST).equals(expected.get(Properties.WEST))
                && actual.get(Properties.EAST).equals(expected.get(Properties.EAST))
                && actual.get(Properties.NORTH).equals(expected.get(Properties.NORTH))
                && actual.get(Properties.SOUTH).equals(expected.get(Properties.SOUTH));
    }

    static boolean[] divisions(int[] axes) {
        boolean[] result=new boolean[axes[axes.length-1]+1];
        for (int i=1;i<axes.length;i++) {
            int left=axes[i-1], right=axes[i], span=right-left;
            if (span<6) continue;
            int intervals=(span+3)/4;
            // An odd bay cannot have a single centred block.
            if (span%2!=0 && intervals%2==0) intervals++;
            for (int j=1;j<=intervals/2;j++) {
                int offset=Math.round((float)span*j/intervals);
                result[left+offset]=true;
                result[right-offset]=true;
            }
        }
        return result;
    }
}
