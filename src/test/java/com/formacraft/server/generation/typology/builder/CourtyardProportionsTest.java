package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardProportionsTest {
    @Test void dimensionsUseRoomAxesAndSharedGatesCountOnce() {
        for(boolean facesX:new boolean[]{true,false}) {
            var p=new CourtyardProportions();
            p.begin(16,17,90);
            p.room("入口门楼",false,facesX,facesX?7:13,facesX?13:7,9,6,0);
            p.room("左厢",false,!facesX,facesX?15:7,facesX?7:15,11,6,0);
            p.room("过厅门楼",false,facesX,9,9,10,6,0);
            p.begin(16,15,100);
            p.room("右厢",false,!facesX,10,10,11,6,0);
            p.room("正房",true,facesX,17,17,14,7,0);
            assertEquals(11,p.highestSecondary());
            String text=p.summary(14);
            assertTrue(text.contains("第1进 院心宽深比=0.94，布局缩放=90%，入口门楼13×7/9，左厢15×7/11"));
            assertTrue(text.contains("第2进 院心宽深比=1.07，布局缩放=100%"));
            assertTrue(text.contains("最高附属建筑=第1进·左厢、第2进·右厢"));
            assertTrue(text.contains("脊高差=3格"));
            assertEquals(text.indexOf("过厅门楼"),text.lastIndexOf("过厅门楼"));
        }
    }

    @Test void tallerGateRemainsVisibleWhenMainRoofWasAuthoredLower() {
        var p=new CourtyardProportions();
        p.begin(15,12,100);
        p.room("左厢",false,false,9,7,10,6,0);
        p.room("入口门楼",false,false,11,7,14,6,0);
        p.room("正房",true,false,17,11,12,7,0);
        assertEquals(14,p.highestSecondary());
        assertTrue(p.summary(12).contains("最高附属建筑=第1进·入口门楼；正房相对最高附属建筑的脊高差=-2格"));
    }

    @Test void reviewUsesUnroundedHeightsAndRoomDepth() {
        var p=new CourtyardProportions();
        p.begin(6,7,100);
        p.opening(6,7,6.5,7,false);
        p.room("左厢",false,true,11,17,12,6,0);
        p.room("右厢",false,true,12,17,12,6,0);
        p.begin(5,4,100);
        p.opening(5,4,5,5,true);
        var text=p.summary(13);
        assertTrue(text.contains("第1进净宽6格"));
        assertTrue(text.contains("第2进净深4格，小于前后廊檐"));
        assertTrue(text.contains("第1进左厢举高6格"));
        assertFalse(text.contains("右厢举高"));
        assertFalse(text.contains("第1进净深"));
        assertFalse(text.contains("第2进净宽"));
    }

    @Test void raisingTheFloorDoesNotHideSteepRoofsOrChangeOpeningMeasurements() {
        var p=new CourtyardProportions();
        p.begin(17,15,100);
        p.room("左厢",false,true,11,17,12,6,0);
        p.room("右厢",false,true,11,17,14,8,2);
        var first=p.summary(16);
        assertTrue(first.contains("左厢举高6格，屋身高6格，台基高0格"));
        assertTrue(first.contains("右厢举高6格，屋身高6格，台基高2格"));
        assertFalse(first.contains("院心变化"));
        p.begin(15,19,95);
        p.begin(18,16,100);
        assertTrue(p.summary(16).contains("第1→2进 净宽-2格，净深+4格；第2→3进 净宽+3格，净深-3格"));
    }
}
