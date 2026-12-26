package com.formacraft.server.generation.typology.builder;

/** One independent roof tier, before bearing rings and ornaments are added. */
final class HallRoofCoverage {
    private final int width,depth,side,eave,inset;
    private final int[][] columns;

    HallRoofCoverage(int width,int depth,int overhang,boolean flushGable,int inset) {
        this.width=width;
        this.depth=depth;
        this.side=flushGable?0:overhang;
        this.eave=overhang;
        this.inset=inset;
        columns=new int[width+2*side][depth+2*eave];
    }

    private boolean opening(int x,int z) {
        return inset>0 && x>=inset && x<width-inset && z>=inset && z<depth-inset;
    }

    // A hall tier rises at most 18 courses. Keep the last write at each voxel.
    void write(int x,int y,int z,boolean solid) {
        if(y<0 || y>18 || x < -side || x>=width+side || z < -eave || z>=depth+eave) return;
        if(opening(x,z)) return;
        int bit=1<<y;
        if(solid) columns[x+side][z+eave]|=bit;
        else columns[x+side][z+eave]&=~bit;
    }

    record Result(int holes,int splits,int seams) {
        String warning(String tier) {
            return holes+splits+seams==0 ? "" :
                    "；"+tier+"屋面需复核（缺列"+holes+"，列内断层"+splits+"，相邻列未共面"+seams+"）";
        }
    }

    Result inspect() {
        int holes=0,splits=0,seams=0;
        for(int i=0;i<columns.length;i++) for(int j=0;j<columns[i].length;j++) {
            int x=i-side,z=j-eave;
            if(opening(x,z)) continue;
            int bits=columns[i][j];
            if(bits==0) { holes++; continue; }
            if(Integer.bitCount(bits & ~(bits<<1))>1) splits++;
            if(i>0 && separated(bits,columns[i-1][j])) seams++;
            if(j>0 && separated(bits,columns[i][j-1])) seams++;
        }
        return new Result(holes,splits,seams);
    }

    private static boolean separated(int a,int b) {
        return b!=0 && (a&b)==0;
    }
}
