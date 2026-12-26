package com.formacraft.server.generation.typology.builder;

import net.minecraft.util.math.Direction;

/** Trace the underside between the two existing bracket tips at each raised corner. */
final class CourtyardWingEdge {
    interface Visitor { void place(int x,int y,int z,Direction.Axis axis); }

    private final int width,depth,e;
    private final int[][] ends,sides;

    CourtyardWingEdge(int width,int depth,int overhang) {
        this.width=width;
        this.depth=depth;
        e=overhang;
        ends=new int[2][width+2*e];
        sides=new int[2][depth+2*e];
    }

    void sample(int x,int y,int z) {
        if((z==-e || z==depth-1+e) && x>=-e && x<width+e)
            record(ends[z<0?0:1],x+e,y);
        if((x==-e || x==width-1+e) && z>=-e && z<depth+e)
            record(sides[x<0?0:1],z+e,y);
    }

    private static void record(int[] row,int index,int y) {
        if(row[index]==0 || y<row[index]) row[index]=y;
    }

    int end(int side,int x) { return ends[side][x+e]; }
    int side(int side,int z) { return sides[side][z+e]; }

    void corners(int beamY,Visitor visitor) {
        for(int a=0;a<2;a++) for(int b=0;b<2;b++) {
            int dx=a==0?-1:1, dz=b==0?-1:1;
            int x0=a==0?0:width-1, z0=b==0?0:depth-1;
            int x=x0+dx*e, z=z0+dz*e;
            int[] bottom=new int[2*e+1];
            boolean complete=true;
            for(int i=0;i<=e;i++) {
                bottom[i]=end(b,x0+dx*i);
                bottom[2*e-i]=side(a,z0+dz*i);
                if(bottom[i]<=beamY || bottom[2*e-i]<=beamY) complete=false;
            }
            if(!complete) continue;
            // Exclude the two bracket tips. Drop each joint to meet both neighbours.
            for(int i=1;i<2*e;i++) {
                int px=i<e?x0+dx*i:x;
                int pz=i>e?z0+dz*(2*e-i):z;
                int low=Math.min(bottom[i],Math.min(bottom[i-1],bottom[i+1]))-1;
                for(int y=low;y<bottom[i];y++) {
                    var axis=y<bottom[i]-1 || i==e ? Direction.Axis.Y
                            : i<e ? Direction.Axis.X : Direction.Axis.Z;
                    visitor.place(px,y,pz,axis);
                }
            }
        }
    }
}
