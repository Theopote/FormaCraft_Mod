package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardAnchorsTest {
    @Test void footprintCoverageSurvivesLosingAnyOneRowOrColumn() {
        for(int width=16;width<=96;width++) for(int depth:new int[]{16,33,64,95,96}) {
            var anchors=new CourtyardAnchors(width,depth);
            for(int u=0;u<width;u++) for(int v=0;v<depth;v++) {
                int index=u*depth+v;
                for(int y:new int[]{0,3})
                    anchors.consider(index*4+y,u-width/2,y,v-depth/2);
            }
            var selected=anchors.selected();
            assertEquals(9,selected.length);
            var sectors=new java.util.HashSet<Integer>();
            for(int index:selected) {
                int u=index/4/depth,v=index/4%depth;
                int sector=(3*v/depth)*3+3*u/width;
                assertTrue(sectors.add(sector));
                assertEquals(sector%2==0?0:3,index%4);
            }
        }
    }

    @Test void sparseFootprintSkipsEarthworksAndExternalCells() {
        var anchors=new CourtyardAnchors(7,1);
        anchors.consider(0,-4,0,0);
        anchors.consider(1,4,0,0);
        anchors.consider(2,0,-1,0);
        assertEquals(0,anchors.selected().length);
        for(int x=-3;x<=3;x++) anchors.consider(x+3,x,0,0);
        assertArrayEquals(new int[]{1,3,5},anchors.selected());
    }
}
