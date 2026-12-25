package com.formacraft.server.generation.structure;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallWingSweepTest {
    @Test void allInwardStepsRetainTheEaveProfileAndDropAtMostOneCourse() {
        for (int span=3;span<=5;span++) for (int lift=0;lift<=3;lift++) {
            var grid=HallWingSweep.sample(span,lift);
            int previous=lift;
            for (int x=0;x<span;x++) {
                double t=1.0-(double)x/span;
                int edge=Math.max(previous-1,(int)Math.round(lift*(t*t*(3-2*t))));
                assertEquals(edge,grid[x][0]);
                previous=edge;
                for (int z=0;z<span;z++) {
                    assertEquals(grid[x][z],grid[z][x]);
                    for (int[] step:new int[][]{{0,1},{1,0},{1,1}}) {
                        int i=x+step[0],j=z+step[1];
                        int next=i<span && j<span ? grid[i][j] : 0;
                        int drop=grid[x][z]-next;
                        assertTrue(drop==0 || drop==1);
                    }
                }
            }
        }
    }
}
