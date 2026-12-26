package com.formacraft.server.generation.typology.builder;

import java.util.Arrays;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallArchitraveTest {
    @Test void perimeterKeepsEachSeatAndEachSpanInItsOwnDirection() {
        for(int[] xs:new int[][]{{0,24},{0,3,8,16,21,24},{0,3,9,14,24}}) {
            for(int bays=1;bays<=5;bays++) {
                int[] zs=HallBayGrid.bayAxis(17,bays);
                var seen=new HashSet<Integer>();
                HallArchitrave.emit(xs,zs,(x,z,part,grain)->{
                    assertTrue(seen.add(x*17+z));
                    boolean front=z==0 || z==16;
                    assertTrue(front || x==0 || x==24);
                    boolean seat=Arrays.binarySearch(xs,x)>=0 && Arrays.binarySearch(zs,z)>=0;
                    assertEquals(seat,part==HallArchitrave.Part.SEAT);
                    assertEquals(seat?HallArchitrave.Grain.VERTICAL:
                            front?HallArchitrave.Grain.ACROSS:HallArchitrave.Grain.DEPTH,grain);
                });
                assertEquals(80,seen.size());
            }
        }
    }
}
