package com.formacraft.server.generation.typology.builder;

import java.util.List;

/** Local bearing lines. The doorway can change just one side of the porch. */
final class HallBracketLayout {
    private HallBracketLayout() {}

    static int[] porchAxis(List<int[]> columns,boolean across,int fixed) {
        return columns.stream().filter(c->c[across?1:0]==fixed)
                .mapToInt(c->c[across?0:1]).distinct().sorted().toArray();
    }

    // A one-cell shoulder on either side must leave daylight between adjacent sets.
    // Exclude the two corners: their diagonal arms own those seats.
    static java.util.Set<Integer> crossArmCentres(int[] axis) {
        var lines=new java.util.ArrayList<Integer>();
        for (int i=1;i<axis.length;i++)
            for (int local:bayArmOffsets(axis[i]-axis[i-1])) lines.add(axis[i-1]+local);
        lines.add(axis[axis.length-1]);
        var centres=new java.util.HashSet<Integer>();
        for (int i=1;i+1<lines.size();i++) {
            int x=lines.get(i);
            if (x-lines.get(i-1)>=4 && lines.get(i+1)-x>=4) centres.add(x);
        }
        return centres;
    }

    /** Offsets from the left post, including that post but excluding the next bay's post. */
    static int[] bayArmOffsets(int span) {
        if (span<4) return new int[]{0};
        if (span<=8) return span%2==0 ? new int[]{0,span/2} : new int[]{0,span/2,span/2+1};
        // Keep adjacent bearing lines at most four cells apart. An odd span
        // needs an odd number of intervals to avoid rounding the centre off axis.
        int intervals=Math.ceilDiv(span,4);
        if (span%2!=0 && intervals%2==0) intervals++;
        // Round once per pair: independently rounding half-cell ties shifts one side.
        int[] offsets=new int[intervals];
        for (int i=1;i<=intervals/2;i++) {
            int distance=Math.round((float)span*i/intervals);
            offsets[i]=distance;
            offsets[intervals-i]=span-distance;
        }
        return offsets;
    }
}
