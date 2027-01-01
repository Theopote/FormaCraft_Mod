package com.formacraft.server.generation.typology.builder;

import com.formacraft.server.generation.typology.builder.CourtyardCirculation.Point;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardCirculationTest {
    @Test void upperLandingMarkerRequiresEvidenceAndRestoredAccess() {
        var routes = new CourtyardCirculation(7,1);
        var start = new Point(-3,0,0);
        var gap = new Point(0,2,0);
        var goal = new Point(3,2,0);
        routes.destination("正房",goal,goal);
        routes.write(start,false,true,0,0);
        routes.write(new Point(-2,1,0),false,true,1,0);
        routes.write(new Point(-1,2,0),false,true,1,0);
        for (int x=1;x<=3;x++) routes.write(new Point(x,2,0),false,true,0,0);
        assertTrue(routes.inspect(start,p->"").markers().isEmpty(),"do not propose a bridge over open air");
        routes.write(gap,false,true,0,0);
        assertEquals(1,routes.inspect(start,p->"").paved());
        routes.write(gap,true,false,0,0);
        assertEquals(gap,routes.inspect(start,p->"").markers().getFirst().position());
        routes.write(new Point(1,2,0),true,false,0,0);
        assertTrue(routes.inspect(start,p->"").markers().isEmpty(),"one repair cannot close two gaps");
    }

    @Test void sharedBlockageProducesOneRelativeMarkerAndClearsOnRecheck() {
        var routes=new CourtyardCirculation(7,1);
        var start=new Point(-3,0,0);
        routes.destination("过厅",new Point(1,0,0),new Point(2,0,0));
        routes.destination("正房",new Point(2,0,0),new Point(3,0,0));
        var layout=routes.layout();
        for(boolean obstructed:new boolean[]{true,false}) {
            var check=layout.fresh();
            for(int x=-3;x<=3;x++) check.write(new Point(x,0,0),false,true,0,0);
            var beam=new Point(0,2,0);
            check.write(beam,false,true,0,0);
            if(!obstructed) check.write(beam,true,false,0,0);
            var result=check.inspect(start,p->"");
            assertEquals(obstructed?0:2,result.paved());
            assertEquals(obstructed?1:0,result.markers().size());
            if(obstructed) {
                assertEquals(beam,result.markers().getFirst().position());
                assertEquals(java.util.List.of("过厅","正房"),result.markers().getFirst().rooms());
            }
        }
    }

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

    @Test void onlyVerifiedSingleCellChangesGetLocations() {
        var routes=new CourtyardCirculation(7,1);
        var start=new Point(-3,0,0);
        var goal=new Point(3,0,0);
        routes.destination("正房",goal,goal);
        for(int x=-3;x<=3;x++) routes.write(new Point(x,0,0),false,true,0,0);
        var beam=new Point(-1,2,0);
        routes.write(beam,false,true,0,0);
        var summary=routes.summary(start);
        assertTrue(summary.contains("正房 (-1,2,0) 头部净空不足"),summary);
        assertEquals(summary,routes.summary(start));
        assertTrue(routes.summary(start,p->{
            assertEquals(beam,p);
            return "minecraft:oak_log";
        }).contains("当前方块 minecraft:oak_log"));
        routes.write(new Point(1,1,0),false,true,0,0);
        assertFalse(routes.summary(start).contains("单点试算"));
        routes.write(beam,true,false,0,0);
        assertTrue(routes.summary(start).contains("(1,1,0) 脚部受阻"));
        routes.write(new Point(1,1,0),true,false,0,0);
        routes.write(new Point(2,0,0),true,false,0,0);
        assertTrue(routes.summary(start).contains("(2,0,0) 落脚面缺失"));
    }

    @Test void stairHintUsesWorldDirectionAndDoesNotModifyTheRoute() {
        var routes=new CourtyardCirculation(5,1);
        var start=new Point(-2,0,0);
        var goal=new Point(0,1,0);
        routes.destination("左厢",goal,goal);
        routes.write(start,false,true,0,0);
        routes.write(goal,false,true,0,0);
        routes.write(new Point(-1,1,0),false,true,-1,0);
        var message=routes.summary(start);
        assertTrue(message.contains("(-1,1,0) 踏步朝向不通，核对上行方向东"),message);
        assertEquals(message,routes.summary(start));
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

    @Test void crossingAStairNeedsHeadroomAboveTheLowerApproachInBothDirections() {
        for(int level:new int[]{0,1}) for(boolean uphill:new boolean[]{true,false}) {
            var routes=new CourtyardCirculation(5,1);
            var low=new Point(-1,level,0);
            var high=new Point(0,level+1,0);
            var start=uphill?low:high;
            var end=uphill?high:low;
            routes.destination("正房",end,end);
            routes.write(low,false,true,level,0);
            routes.write(high,false,true,1,0);
            var beam=low.move(0,3,0);
            routes.write(beam,false,false,0,0);
            var check=routes.inspect(start,p->"");
            assertEquals(0,check.paved());
            assertEquals(java.util.List.of("正房"),check.blocked());
            assertEquals(beam,check.markers().getFirst().position());
            routes.write(beam,true,false,0,0);
            assertEquals(1,routes.inspect(start,p->"").paved());
        }
    }
}
