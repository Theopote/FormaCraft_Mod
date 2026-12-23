package com.formacraft.server.terrain;

import java.util.TreeMap;

/** Measurements are restricted to occupied floor cells. Offsets refer to one rigid building. */
final class FoundationProfile {
    private final TreeMap<Integer,Integer> counts = new TreeMap<>();
    private int waterFloor = Integer.MIN_VALUE;

    void add(int offset, boolean water) {
        counts.merge(offset,1,Integer::sum);
        if (water) waterFloor = Math.max(waterFloor,offset);
    }

    void addDry(int offset, int count) {
        if (count > 0) counts.merge(offset,count,Integer::sum);
    }

    record Earthwork(int cut,int fill) {}

    Earthwork earthwork(int landing) {
        int cut=0,fill=0;
        for (var entry:counts.entrySet()) {
            int gap=landing-entry.getKey();
            if (gap>0) fill+=gap*entry.getValue();
            else cut-=gap*entry.getValue();
        }
        return new Earthwork(cut,fill);
    }

    boolean withinLimits(int landing,int maxCut,int maxFill) {
        return landing-counts.firstKey()<=maxFill && counts.lastKey()-landing<=maxCut;
    }

    boolean empty() { return counts.isEmpty(); }

    int elevation(int maxCut) {
        // Ignore infeasible candidates. Tall outliers cannot make the search unbounded.
        int high = counts.lastKey();
        int low = Math.max(Math.max(counts.firstKey(),waterFloor), high-maxCut);
        int best = low;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int candidate=low; candidate<=high; candidate++) {
            double cost = Math.abs(candidate)*.01;
            for (var entry:counts.entrySet()) {
                double gap = candidate-entry.getKey();
                double unit = gap<0 ? gap*gap*1.2 : gap<=3 ? gap*.6 : 2+gap*.25;
                cost += unit*entry.getValue();
            }
            if (cost<bestCost) {
                bestCost=cost;
                best=candidate;
            }
        }
        return best;
    }

    /** Keep the original two-block inset, with support for short spans and long trailing edges. */
    static boolean supportAxis(int offset, int span) {
        if (offset<0 || offset>=span) return false;
        if (span<=4) return offset==0 || offset==span-1;
        return offset%6==2 || offset==span-1 && (offset-2)%6>=3;
    }

    static boolean continuous(int gap, boolean water, boolean terrace, boolean stilt) {
        return !water && !stilt && gap <= (terrace ? 4 : 2);
    }
}
