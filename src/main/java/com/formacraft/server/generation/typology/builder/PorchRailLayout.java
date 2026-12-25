package com.formacraft.server.generation.typology.builder;

import java.util.List;
import java.util.TreeSet;

/** Local rail cells between the actual outer columns, after doorway alignment. */
final class PorchRailLayout {
    private PorchRailLayout() {}

    interface Writer {
        void place(int x, int z, boolean across, boolean post);
    }

    static void emit(List<int[]> columns, int width, int depth, int doorMin, int doorMax,
                     boolean open, boolean posts, Writer writer) {
        for (boolean across : new boolean[]{true,false}) {
            int length=across?width:depth;
            for (int fixed : new int[]{0,(across?depth:width)-1}) {
                var axes=new TreeSet<Integer>();
                for (int[] column:columns)
                    if (column[across?1:0]==fixed) axes.add(column[across?0:1]);
                int start=axes.first();
                for (int end:axes.tailSet(start,false)) {
                    int middle=(start+end)/2;
                    // Resolve half-cell ties towards the nearer corner on both sides.
                    if ((start+end)%2!=0 && start+end>length-1) middle++;
                    for (int i=start+1;i<end;i++) {
                        if (open && across && fixed==depth-1 && i>=doorMin && i<=doorMax) continue;
                        writer.place(across?i:fixed,across?fixed:i,across,posts && end-start>=4 && i==middle);
                    }
                    start=end;
                }
            }
        }
    }
}
