package com.formacraft.server.generation.typology.builder;

import java.util.Arrays;

/** Keep one diagnostic carrier per occupied third of the footprint on each axis. */
final class CourtyardAnchors {
    private final int width,depth;
    private final int[] indices=new int[9];
    private final long[] distances=new long[9];

    CourtyardAnchors(int width,int depth) {
        this.width=width;
        this.depth=depth;
        Arrays.fill(indices,-1);
        Arrays.fill(distances,Long.MAX_VALUE);
    }

    void consider(int index,int x,int y,int z) {
        int u=x+width/2,v=z+depth/2;
        if(u<0 || u>=width || v<0 || v>=depth || y<0) return;
        int col=3*u/width,row=3*v/depth;
        int sector=row*3+col;
        // Alternate floor and wall targets so a horizontal crop can retain a reference.
        int targetY=sector%2==0?0:3;
        long dx=x-(col-1)*width/3, dz=z-(row-1)*depth/3, dy=(long)y-targetY;
        long distance=dx*dx+dz*dz+dy*dy;
        if(distance<distances[sector]) {
            distances[sector]=distance;
            indices[sector]=index;
        }
    }

    int[] selected() {
        return Arrays.stream(indices).filter(i->i>=0).sorted().toArray();
    }
}
