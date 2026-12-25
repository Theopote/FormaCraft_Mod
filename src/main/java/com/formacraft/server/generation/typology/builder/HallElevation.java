package com.formacraft.server.generation.typology.builder;

/** Read-only measurements in the local hall frame, with the plinth underside at zero. */
final class HallElevation {
    private HallElevation() {}

    static int top(int course,boolean lowerSlab) {
        return 2*course+(lowerSlab?1:2);
    }

    static String blocks(int halves) {
        return halves/2+(halves%2==0 ? "" : ".5");
    }

    static int projection(int coordinate,int bodySize,int porch) {
        return Math.max(0,Math.max(-coordinate,coordinate-bodySize+1)-porch);
    }
}
