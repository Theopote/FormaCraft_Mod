package com.formacraft.server.generation.typology.builder;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardStairLayoutTest {
    @Test void bothLanesDescendToGradeAndReserveOnlyNecessaryBeamCells() {
        for(int height=0;height<=2;height++) {
            var cells=new ArrayList<CourtyardStairLayout.Cell>();
            CourtyardStairLayout.visit(height,cells::add);
            int[] levels=switch(height) {
                case 2 -> new int[]{2,2,1,0};
                case 1 -> new int[]{1,1,0};
                default -> new int[]{};
            };
            assertEquals(2*levels.length,cells.size());
            for(int lane=-1;lane<=0;lane++) for(int i=0;i<levels.length;i++) {
                var cell=cells.get((lane+1)*levels.length+i);
                assertEquals(lane,cell.lane());
                assertEquals(i+1,cell.run());
                assertEquals(levels[i],cell.level());
                assertEquals(height==2 && i<3,cell.needsClearance(4));
                assertEquals(i>=2,cell.needsClearance(levels[i]+3));
                assertFalse(cell.needsClearance(5));
                assertTrue(cell.needsClearance(levels[i]+1));
                assertTrue(cell.needsClearance(levels[i]+2));
            }
        }
    }
}
