package com.formacraft.server.generation.structure;

/** One course per horizontal step, from the eave to the ridge or skirt bearing. */
final class HallRoofProfile {
    private HallRoofProfile() {}

    static int[] sample(int run,int rise,int curve) {
        int[] heights=new int[run+1];
        if (rise==0) return heights;
        double exponent=1+curve/100.0;
        for (int d=1;d<run;d++) {
            double exact=rise*Math.pow(d/(double)run,exponent);
            // Retain straight roofs exactly. Nearest-course rounding reduces the
            // systematic low bias on curved slopes without widening the crest.
            int course=curve==0 ? (int)Math.floor(exact+1e-9) : (int)Math.round(exact);
            heights[d]=Math.min(course,rise-1);
        }
        heights[run]=rise;
        return heights;
    }
}
