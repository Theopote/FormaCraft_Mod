package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardProportionsTest {
    @Test void dimensionsUseRoomAxesAndSharedGatesCountOnce() {
        for(boolean facesX:new boolean[]{true,false}) {
            var p=new CourtyardProportions();
            p.begin(16,17,90);
            p.room("入口门楼",false,facesX,facesX?7:13,facesX?13:7,9);
            p.room("左厢",false,!facesX,facesX?15:7,facesX?7:15,11);
            p.room("过厅门楼",false,facesX,9,9,10);
            p.begin(16,15,100);
            p.room("右厢",false,!facesX,10,10,11);
            p.room("正房",true,facesX,17,17,14);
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
        p.room("左厢",false,false,9,7,10);
        p.room("入口门楼",false,false,11,7,14);
        p.room("正房",true,false,17,11,12);
        assertEquals(14,p.highestSecondary());
        assertTrue(p.summary(12).contains("最高附属建筑=第1进·入口门楼；正房相对最高附属建筑的脊高差=-2格"));
    }
}
