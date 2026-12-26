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

    // Heights in half blocks. The floor course belongs to the finished plinth.
    record Profile(int plinth,int body,int roof) {
        String split() {
            return blocks(plinth)+":"+blocks(body)+":"+blocks(roof);
        }
    }

    static Profile profile(int floorCourse,int eaveCourse,int totalHalves) {
        int floorTop=top(floorCourse,false);
        int eaveBase=2*eaveCourse;
        return new Profile(floorTop,eaveBase-floorTop,totalHalves-eaveBase);
    }

    static int projection(int coordinate,int bodySize,int porch) {
        return Math.max(0,Math.max(-coordinate,coordinate-bodySize+1)-porch);
    }
}
