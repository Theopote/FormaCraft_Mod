package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallElevationTest {
    @Test void finishedHeightsCountFloorAndRidgeExactlyOnce() {
        assertEquals("3:6:9.5",HallElevation.profile(2,9,37).split());
        for(int floor=1;floor<=4;floor++) for(int hall=5;hall<=12;hall++)
            for(int rise=3;rise<=18;rise++) for(int ornament=0;ornament<=2;ornament++) {
                int eave=floor+hall;
                int total=HallElevation.top(eave+rise,false)+ornament;
                var profile=HallElevation.profile(floor,eave,total);
                assertEquals(2*(floor+1),profile.plinth());
                assertEquals(2*(hall-1),profile.body());
                assertEquals(2*(rise+1)+ornament,profile.roof());
                assertEquals(total,profile.plinth()+profile.body()+profile.roof());
            }
    }
}
