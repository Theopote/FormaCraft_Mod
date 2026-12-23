package com.formacraft.server.terrain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SiteWindowIndexTest {
    @Test void compareAll625LargeWindowsWithCellScan() {
        Integer[][] grid=new Integer[88][88];
        for(int z=0;z<88;z++) for(int x=0;x<88;x++)
            grid[z][x]=(x/5+z/7)%9-4;
        long start=System.nanoTime();
        var index=SiteWindowIndex.create(grid);
        assertNotNull(index);
        int[][] result=new int[625][4];
        for(int z=0;z<=24;z++) for(int x=0;x<=24;x++) {
            var profile=index.profile(x,z,64,64,-3);
            int dy=profile.elevation(32);
            var work=profile.earthwork(dy);
            result[z*25+x]=new int[]{dy,work.cut(),work.fill(),index.breaks(x,z,64,64)};
        }
        long indexed=System.nanoTime()-start;
        start=System.nanoTime();
        for(int z=0;z<=24;z++) for(int x=0;x<=24;x++) {
            var profile=new FoundationProfile();
            for(int r=z;r<z+64;r++) for(int c=x;c<x+64;c++)
                profile.add(grid[r][c]-3,false);
            int dy=profile.elevation(32),cut=0,fill=0,breaks=0;
            for(int r=z;r<z+64;r++) for(int c=x;c<x+64;c++) {
                int gap=dy+3-grid[r][c];
                if(gap>0) fill+=gap; else cut-=gap;
                breaks+=SitePlacement.breakCost(grid,c,r,c>x,r>z);
            }
            assertArrayEquals(new int[]{dy,cut,fill,breaks},result[z*25+x]);
        }
        System.out.println("625 windows indexed_ns="+indexed+" reference_ns="+(System.nanoTime()-start));
    }

    @Test void skipsUnknownNeighborsAndHasBoundedMemory() {
        var index=SiteWindowIndex.create(new Integer[][]{{null,10},{-10,2}});
        assertNotNull(index);
        assertEquals(0,index.breaks(1,1,1,1));
        assertEquals(2,index.breaks(0,1,2,1));
        assertEquals(2,index.breaks(1,0,1,2));
        Integer[][] many=new Integer[1][SiteWindowIndex.MAX_LEVELS+1];
        for(int i=0;i<many[0].length;i++) many[0][i]=i;
        assertNull(SiteWindowIndex.create(many));
    }
}
