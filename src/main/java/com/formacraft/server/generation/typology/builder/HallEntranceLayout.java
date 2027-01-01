package com.formacraft.server.generation.typology.builder;

/** Coordinates relative to the finished floor and the front wall of the hall. */
final class HallEntranceLayout {
    static final int TRANSOM_Y = 5;
    enum Part { THRESHOLD, LINTEL, TRANSOM, PANEL, LATTICE }
    interface Writer { void place(Part part,int x,int y,int z); }

    private HallEntranceLayout() {}

    static void emit(int left,int right,int beam,boolean windows,boolean panels,
                     boolean stairPostsAtWall,Writer writer) {
        for (int x=left;x<=right;x++) {
            writer.place(Part.THRESHOLD,x,0,0);
            if (beam>4) writer.place(Part.LINTEL,x,4,0);
            if (windows && beam>TRANSOM_Y) writer.place(Part.TRANSOM,x,TRANSOM_Y,0);
        }
        // Fold against the posts outside the walking strip. Keep the arm below the beam free.
        if (!panels || stairPostsAtWall) return;
        for (int x:new int[]{left-1,right+1}) {
            writer.place(Part.PANEL,x,1,1);
            for (int y=2;y<=3 && y<beam-1;y++) writer.place(Part.LATTICE,x,y,1);
        }
    }
}
