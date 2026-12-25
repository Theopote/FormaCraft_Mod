package com.formacraft.server.generation.structure;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallRoofProfileTest {
    @Test void moderateCurveAvoidsTheExtraRiserAtTheCrest() {
        assertArrayEquals(new int[]{0,0,1,2,3,4,5,6,7},HallRoofProfile.sample(8,7,35));
    }

    @Test void shallowSkirtsAndStraightPitchesKeepTheirEndpoints() {
        assertArrayEquals(new int[]{0,0,0,0},HallRoofProfile.sample(3,0,35));
        assertArrayEquals(new int[]{0,0,0,0,1},HallRoofProfile.sample(4,1,35));
        assertArrayEquals(new int[]{0,0,1,2,3},HallRoofProfile.sample(4,3,0));
    }

    @Test void curvedSlopesNeverRoundFurtherFromTheDesignOrWidenTheCrest() {
        for (int run=1;run<=32;run++) for (int rise=1;rise<=18;rise++)
            for (int curve=1;curve<=100;curve++) {
                int[] h=HallRoofProfile.sample(run,rise,curve);
                assertEquals(0,h[0]);
                assertEquals(rise,h[run]);
                for (int d=1;d<run;d++) {
                    double exact=rise*Math.pow(d/(double)run,1+curve/100.0);
                    assertTrue(h[d]>=h[d-1] && h[d]<rise);
                    assertTrue(Math.abs(h[d]-exact)<=exact-Math.floor(exact)+1e-9);
                }
            }
    }
}
