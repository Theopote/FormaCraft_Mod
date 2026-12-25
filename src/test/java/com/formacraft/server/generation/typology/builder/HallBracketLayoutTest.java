package com.formacraft.server.generation.typology.builder;

import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallBracketLayoutTest {
    @Test void crossArmsRespectCornersAndNeighbouringBays() {
        assertEquals(Set.of(4,8,12),HallBracketLayout.crossArmCentres(new int[]{0,8,16}));
        assertEquals(Set.of(4,15),HallBracketLayout.crossArmCentres(new int[]{0,8,11,19}));
        assertTrue(HallBracketLayout.crossArmCentres(new int[]{0,3,6,9}).isEmpty());
    }

    @Test void porchAxesIgnoreOppositePostsAndPreserveSymmetricBearingLines() {
        for (boolean across:new boolean[]{true,false}) for (int fixed:new int[]{0,18})
            for (int left=2;left<=8;left++) for (int span=2;span<=34;span++) {
                var posts=new ArrayList<int[]>();
                for (int x:new int[]{left+span,0,left,left+span+4,left})
                    posts.add(across?new int[]{x,fixed}:new int[]{fixed,x});
                posts.add(across?new int[]{left+1,18-fixed}:new int[]{18-fixed,left+1});
                int[] axis=HallBracketLayout.porchAxis(posts,across,fixed);
                assertArrayEquals(new int[]{0,left,left+span,left+span+4},axis);
                var lines=new TreeSet<Integer>();
                int last=0;
                for (int x:HallBracketLayout.bayArmOffsets(axis[2]-axis[1])) {
                    assertTrue(x>=last && x<span && x-last<=4);
                    assertTrue(lines.add(x));
                    last=x;
                }
                assertTrue(span-last<=4);
                lines.add(span);
                for (int x:lines) assertTrue(lines.contains(span-x));
                if (span==12) assertEquals(Set.of(0,4,8,12),lines);
            }
    }
}
