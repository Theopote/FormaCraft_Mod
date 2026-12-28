package com.formacraft.server.generation.typology.builder;

/** Both entrance lanes use the same world-axis offsets after room rotation. */
final class CourtyardStairLayout {
    private CourtyardStairLayout() {}

    record Cell(int lane,int run,int level) {
        // Runs 1 and 2 are level. From run 3 outward the next inward cell is higher.
        int clearanceTop() { return level+(run>=3?3:2); }
        boolean needsClearance(int y) { return y>level && y<=clearanceTop(); }
    }

    static void visit(int height,java.util.function.Consumer<Cell> visitor) {
        if(height==0) return;
        for(int lane=-1;lane<=0;lane++) for(int run=1;run<=height+2;run++)
            visitor.accept(new Cell(lane,run,Math.min(height,height+2-run)));
    }
}
