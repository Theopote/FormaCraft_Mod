package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallBayGridTest {
    @Test void galleryPostsMirrorAcrossBothEdgesWithoutMovingTheEndpoints() {
        assertEquals(java.util.Set.of(-7,-3,0,3,7),HallBayGrid.galleryPosts(-7,7));
        for(int span=3;span<=160;span++) for(int start:new int[]{-83,-7,0,21}) {
            var posts=HallBayGrid.galleryPosts(start,start+span);
            assertTrue(posts.contains(start) && posts.contains(start+span));
            assertEquals(Math.max(1,Math.round(span/4f))+1,posts.size());
            for(int x:posts) {
                assertFalse(posts.contains(x+1));
                if(span%2==0) assertTrue(posts.contains(2*start+span-x));
            }
        }
    }

    @Test void pairedTiesKeepColumnsAndMullionsMirrored() {
        assertArrayEquals(new int[]{0,4,7,10,14},HallBayGrid.bayAxis(15,4));
        for(int cells=3;cells<=45;cells+=2) for(int bays=1;bays<=(cells-1)/2;bays++) {
            int[] axis=HallBayGrid.bayAxis(cells,bays);
            assertEquals(0,axis[0]);
            for(int i=1;i<=bays;i++) {
                assertEquals(cells-1,axis[i]+axis[bays-i]);
                int gap=axis[i]-axis[i-1];
                assertTrue(gap>=(cells-1)/bays && gap<=Math.ceilDiv(cells-1,bays));
            }
            var divisions=HallWindowGrid.divisions(axis);
            for(int x=0;x<cells;x++) assertEquals(divisions[x],divisions[cells-1-x]);
        }
    }

    @Test void explicitAsymmetryAndCentreTieArePreserved() {
        assertArrayEquals(new int[]{0,3,8,14},HallBayGrid.facadeAxis(15,3,"3,5,6"));
        assertArrayEquals(new int[]{0,4,7,10,14},HallBayGrid.facadeAxis(15,4,""));
        assertArrayEquals(new int[]{0,5,9},HallBayGrid.bayAxis(10,2));
        assertThrows(IllegalArgumentException.class,()->HallBayGrid.bayAxis(15,0));
        assertThrows(IllegalArgumentException.class,()->HallBayGrid.facadeAxis(15,3,"3,5,5"));
    }
}
