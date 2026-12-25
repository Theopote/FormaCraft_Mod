package com.formacraft.server.generation.typology.builder;

/** Local mullion positions. Each bay is mirrored independently around its own centre. */
final class HallWindowGrid {
    private HallWindowGrid() {}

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
