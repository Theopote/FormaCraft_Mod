package com.formacraft.server.generation.typology.builder;

/** Interior cells only. Coordinates share the hall body's unrotated column grid. */
final class HallInteriorLayout {
    private HallInteriorLayout() {}

    interface Writer { void place(int x,int y,int z); }

    static int ceilingLevel(int floor,int frameBase) {
        // Never introduce a panel into the three courses above the floor.
        return Math.max(floor+4,frameBase);
    }

    interface Occupied { boolean at(int x,int y,int z); }

    record Caisson(int left,int right,int front,int back) {
        boolean contains(int x,int z) {
            return x>=left && x<=right && z>=front && z<=back;
        }
        boolean rim(int x,int z) {
            return x==left || x==right || z==front || z==back;
        }
    }

    // One cell of trim around the central cell(s). Keep both axes centred on even spans.
    static Caisson caisson(int left,int right,int z0,int depth,int level,int roof,Occupied occupied) {
        if (level+1>=roof) throw new IllegalArgumentException("藻井上方净空不足，请提高堂高或调整梁架层数。");
        var box=new Caisson((left+right)/2-1,(left+right+1)/2+1,
                z0+(depth-1)/2-1,z0+depth/2+1);
        if (box.left<left || box.right>right || box.front<=z0 || box.back>=z0+depth-1)
            throw new IllegalArgumentException("藻井超出明间净宽或室内进深。");
        for (int x=box.left;x<=box.right;x++) for (int z=box.front;z<=box.back;z++)
            if (occupied.at(x,level,z) || occupied.at(x,level+1,z))
                throw new IllegalArgumentException("明间中央藻井与已有构件冲突，请调整柱网或取消藻井。");
        return box;
    }

    static void emit(int x0,int z0,int width,int depth,int left,int right,int floor,int frameBase,
                     Writer aisle, Writer ceiling) {
        int level=ceilingLevel(floor,frameBase);
        for (int z=z0+1;z<z0+depth-1;z++) {
            if (aisle!=null) for (int x=left;x<=right;x++) aisle.place(x,floor,z);
            if (ceiling!=null) for (int x=x0+1;x<x0+width-1;x++) ceiling.place(x,level,z);
        }
    }
}
