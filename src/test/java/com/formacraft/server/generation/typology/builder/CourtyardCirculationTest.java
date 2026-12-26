package com.formacraft.server.generation.typology.builder;

import com.formacraft.server.generation.typology.builder.CourtyardCirculation.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardCirculationTest {
    @Test void screenDetourAndLastWriteDistinguishUnpavedFromBlocked() {
        var routes=new CourtyardCirculation(7,7);
        var entry=new Point(0,0,3);
        routes.destination("正房",new Point(0,0,-2),new Point(-1,0,-2));
        for(int z=-2;z<=3;z++) routes.write(new Point(0,0,z),false,true,0,0);
        for(int x=-3;x<=2;x++) routes.write(new Point(x,1,0),false,true,0,0);
        assertTrue(routes.summary(entry).contains("需现场地面连通：正房"));
        for(int x=1;x<=3;x++) for(int z:new int[]{-1,1})
            routes.write(new Point(x,0,z),false,true,0,0);
        var bypass=new Point(3,0,0);
        routes.write(bypass,false,true,0,0);
        assertTrue(routes.summary(entry).contains("已铺通 1/1"));
        routes.write(bypass,true,false,0,0);
        assertTrue(routes.summary(entry).contains("路线受阻：正房"));
        routes.write(bypass,false,true,0,0);
        routes.write(bypass.move(0,2,0),false,true,0,0);
        assertTrue(routes.summary(entry).contains("路线受阻：正房"));
    }

    @Test void oneOpenLaneSufficesButDiagonalContactDoesNot() {
        var routes=new CourtyardCirculation(4,4);
        var start=new Point(0,0,1);
        var first=new Point(0,0,0);
        var second=new Point(-1,0,0);
        var wing=new Point(1,0,0);
        routes.destination("门楼",first,second);
        routes.destination("右厢",wing,wing.move(0,0,-1));
        for(int x=-2;x<2;x++) for(int z=-2;z<2;z++)
            routes.write(new Point(x,0,z),true,false,0,0);
        for(var p:new Point[]{start,first,second,wing}) routes.write(p,false,true,0,0);
        routes.write(first.move(0,1,0),false,true,0,0);
        assertTrue(routes.summary(start).contains("路线受阻：门楼、右厢"));
        routes.write(new Point(-1,0,1),false,true,0,0);
        assertTrue(routes.summary(start).contains("已铺通 1/2；路线受阻：右厢"));
        routes.write(first.move(0,1,0),true,false,0,0);
        assertTrue(routes.summary(start).contains("已铺通 2/2"));
    }

    @Test void bothStairLevelsRequireUphillOrientationAndClearance() {
        for(int[] dir:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
            int x=dir[0],z=dir[1];
            var routes=new CourtyardCirculation(9,9);
            var start=new Point(-2*x,0,-2*z);
            var low=new Point(-x,1,-z);
            var high=new Point(0,2,0);
            var goal=new Point(x,2,z);
            routes.destination("厢房",goal,goal.move(z,0,x));
            routes.write(start,false,true,0,0);
            routes.write(low,false,true,x,z);
            routes.write(high,false,true,x,z);
            routes.write(goal,false,true,0,0);
            assertTrue(routes.summary(start).contains("已铺通 1/1"));
            routes.write(high,false,true,-x,-z);
            assertFalse(routes.summary(start).contains("已铺通 1/1"));
            routes.write(high,false,true,x,z);
            routes.write(high.move(0,2,0),false,true,0,0);
            assertTrue(routes.summary(start).contains("路线受阻"));
        }
    }
}
