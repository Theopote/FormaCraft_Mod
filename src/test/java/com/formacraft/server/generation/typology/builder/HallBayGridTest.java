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

    @Test void courtyardSidePostsMirrorWithoutBlockingEitherWindow() {
        for(int depth=7;depth<=96;depth++) {
            int[] posts=HallBayGrid.courtyardSidePosts(depth);
            int window=Math.round((depth-1)*0.25f);
            assertEquals(depth%2==0?4:3,posts.length);
            assertEquals(0,posts[0]);
            assertTrue(posts[1]>window && posts[1]>=3);
            for(int i=0;i<posts.length;i++) {
                assertEquals(depth-1,posts[i]+posts[posts.length-1-i]);
                if(i>0) assertTrue(posts[i]>posts[i-1]);
            }
        }
    }

    @Test void courtyardDoorsKeepPairedInfillAcrossWidthsAndRotations() {
        for(int bays:new int[]{1,3,5}) {
            int minimum=bays==1?7:bays==3?8:13;
            for(int width=minimum;width<=96;width++) {
                int[] posts=HallBayGrid.courtyardFacadeAxes(width,true,bays);
                int mid=bays/2, left=posts[mid], right=posts[mid+1];
                assertEquals(bays+1,posts.length);
                for(int i=0;i<mid;i++) {
                    assertEquals(width-1,posts[i]+posts[bays-i]);
                    assertTrue(posts[i+1]-posts[i]<=posts[i+2]-posts[i+1]);
                }
                for(int end:new int[]{width/2,width-width/2}) for(boolean frame:new boolean[]{false,true}) {
                    assertTrue(left<end-1 && end<right);
                    int count=0;
                    for(int x=left+1;x<right;x++) {
                        if(!HallBayGrid.courtyardInfill(x,left,right,end,true,frame)) continue;
                        assertTrue(HallBayGrid.courtyardInfill(2*end-1-x,left,right,end,true,frame));
                        assertTrue(x<end-1 || x>end);
                        if(frame) assertTrue(x<end-2 || x>end+1);
                        count++;
                    }
                    int free=right-left-3-(frame?2:0);
                    assertEquals(2*(Math.max(0,free)/2),count);
                }
            }
        }
    }

    @Test void broadWindowGroupsStayMirroredWithoutSingleCellSlivers() {
        for(int cells=1;cells<=94;cells++) {
            int run=0;
            for(int x=0;x<=cells;x++) {
                boolean bar=HallBayGrid.windowBar(x,cells);
                assertEquals(bar,HallBayGrid.windowBar(cells-1-x,cells));
                if(cells<=5) assertFalse(bar);
                if(x<cells && !bar) {
                    run++;
                    continue;
                }
                if(run>0) assertTrue(run<=5 && (cells==1 || run>=2),"cells="+cells+" run="+run);
                run=0;
            }
            assertFalse(HallBayGrid.windowBar(0,cells));
        }
        for(int width=7;width<=96;width++) for(boolean frame:new boolean[]{false,true}) {
            int end=width/2;
            for(int x=1;x<width-1;x++) {
                if(!HallBayGrid.courtyardWindowBar(x,0,width-1,end,true,frame)) continue;
                assertTrue(HallBayGrid.courtyardInfill(x,0,width-1,end,true,frame));
                assertTrue(HallBayGrid.courtyardWindowBar(2*end-1-x,0,width-1,end,true,frame));
            }
        }
    }
}
