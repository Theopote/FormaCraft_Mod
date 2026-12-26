package com.formacraft.server.generation.typology.builder;

/** Walk the body perimeter once, retaining a timber seat at each column axis. */
final class HallArchitrave {
    private HallArchitrave() {}

    enum Part { SEAT, BAND, SHOULDER, CENTRE }

    enum Grain { ACROSS, DEPTH, VERTICAL }

    interface Writer { void place(int x,int z,Part part,Grain grain); }

    static Part part(int[] axes,int coordinate) {
        int index=java.util.Arrays.binarySearch(axes,coordinate);
        if (index>=0) return Part.SEAT;
        int right=-index-1;
        int first=axes[right-1]+1, last=axes[right]-1;
        int width=last-first+1;
        int edge=Math.min(coordinate-first,last-coordinate);
        // GEOMETRY: reserve a centre even when a whole motif cannot fit.
        if (width>=3 && edge==0) return Part.BAND;
        if (width>=5 && edge<Math.max(2,(width+2)/4)) return Part.SHOULDER;
        return Part.CENTRE;
    }

    static void emit(int[] xs,int[] zs,Writer writer) {
        int farX=xs[xs.length-1], farZ=zs[zs.length-1];
        for (int x=0;x<=farX;x++) {
            Part span=part(xs,x);
            writer.place(x,0,span,span==Part.SEAT?Grain.VERTICAL:Grain.ACROSS);
            writer.place(x,farZ,span,span==Part.SEAT?Grain.VERTICAL:Grain.ACROSS);
        }
        for (int z=1;z<farZ;z++) {
            Part span=part(zs,z);
            writer.place(0,z,span,span==Part.SEAT?Grain.VERTICAL:Grain.DEPTH);
            writer.place(farX,z,span,span==Part.SEAT?Grain.VERTICAL:Grain.DEPTH);
        }
    }
}
