package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallInteriorLayoutTest {
    @Test void ceilingPreservesThreeClearCoursesAndFollowsHigherBeams() {
        for(int floor=1;floor<=4;floor++) for(int height=5;height<=12;height++)
            for(int levels=1;levels<=Math.min(4,height-3);levels++) {
                int base=floor+height-levels;
                int y=HallInteriorLayout.ceilingLevel(floor,base);
                assertTrue(y>=floor+4 && y<floor+height);
                if(base>=floor+4) assertEquals(base,y);
                HallInteriorLayout.emit(2,2,15,11,8,10,floor,base,null,
                        (x,panel,z)->assertEquals(y,panel));
            }
    }

    @Test void centreTracksTheBayAndRoomAcrossParityAndPorchOffsets() {
        for (int offset=0;offset<=4;offset++) for (int width=3;width<=24;width++)
            for (int depth=11;depth<=25;depth++) {
                var box=HallInteriorLayout.caisson(offset+1,offset+width,offset,depth,6,9,(x,y,z)->false);
                assertEquals(2*offset+width+1,box.left()+box.right());
                assertEquals(2*offset+depth-1,box.front()+box.back());
                assertEquals(2-width%2,box.right()-box.left()-1);
                assertEquals(2-depth%2,box.back()-box.front()-1);
            }
    }

    @Test void rejectsNarrowBaysLowRoofsAndOccupiedRimOrCap() {
        assertThrows(IllegalArgumentException.class,()->HallInteriorLayout.caisson(1,2,0,15,6,9,(x,y,z)->false));
        assertThrows(IllegalArgumentException.class,()->HallInteriorLayout.caisson(1,7,0,15,6,7,(x,y,z)->false));
        for (int level:new int[]{6,7}) for (int column:new int[]{3,4})
            assertThrows(IllegalArgumentException.class,()->HallInteriorLayout.caisson(1,7,0,15,6,9,
                    (x,y,z)->x==column && y==level && z==7));
    }
}
