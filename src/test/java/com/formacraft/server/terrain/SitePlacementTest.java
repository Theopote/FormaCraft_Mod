package com.formacraft.server.terrain;

import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.List;
import com.formacraft.common.model.request.SiteMode;
import com.formacraft.common.model.request.SiteIntent;
import static org.junit.jupiter.api.Assertions.*;

class SitePlacementTest {
    private static final Bounds BOX=new Bounds(-22,64,-22,-18,68,-18);
    private static final SiteSurvey.Column FLAT=new SiteSurvey.Column(64,'.',null,null,null);

    private static FormaRequest request(SiteSurvey.Reader reader,List<int[]> buildings) {
        var req=new FormaRequest();
        req.setPlayerPos(new BlockPos(-20,64,-20));
        req.setDimension("minecraft:overworld");
        req.setUserMessage("【自动选址】小屋");
        var survey=new SiteSurvey(-20,64,-20,req.getDimension(),null);
        while(!survey.done()) survey.advance(reader);
        req.setSiteContext(survey.finish(buildings));
        return req;
    }

    @Test void flatRetainsOriginalAndRequiresOptIn() {
        var req=request((x,z)->FLAT,List.of());
        assertTrue(SitePlacement.requested(req));
        var best=SitePlacement.choose(req,BOX,64);
        assertEquals(0,best.dx());
        assertEquals(0,best.dz());
        assertEquals(625,best.count());
        req.setUserMessage("不要自动选址");
        assertFalse(SitePlacement.requested(req));
        req.setUserMessage("【自动选址】小屋");
        req.setPromptMode("PATCH");
        assertFalse(SitePlacement.requested(req));
    }

    @Test void avoidsSteepCutAndSuggestsKnownEdge() {
        var req=request((x,z)->x < -20 ? new SiteSurvey.Column(71,'.',null,null,null) : FLAT,List.of());
        var best=SitePlacement.choose(req,BOX,64);
        assertEquals(2,best.dx());
        assertEquals(0,best.dz());
        assertEquals(0,best.cut()+best.fill());
        assertEquals("北",best.access());
    }

    @Test void excludesRegisteredAndProtectedColumns() {
        var req=request((x,z)->FLAT,List.of(new int[]{-2,0,-2,2,6,2}));
        req.setProtectedZones(List.of(new ProtectedZone(new BlockPos(-23,90,-4),new BlockPos(-36,80,-36))));
        var best=SitePlacement.choose(req,BOX,64);
        assertTrue(best.dx()>=0);
        assertEquals(5,Math.abs(best.dx())+Math.abs(best.dz()));
        req.setSelectionMin(new BlockPos(-18,70,-18));
        req.setSelectionMax(new BlockPos(-22,60,-22));
        assertNull(SitePlacement.choose(req,BOX,64));
    }

    @Test void rejectsMissingWetOrBlockedAndHonorsVerticalLimits() {
        for(char kind:new char[]{'?','~','L','#','!','T'}) {
            var req=request((x,z)->x!=-20 || z!=-20 ? FLAT :
                    kind=='?' ? null : new SiteSurvey.Column(64,kind,null,null,null),List.of());
            var best=SitePlacement.choose(req,BOX,64);
            assertEquals(3,Math.abs(best.dx())+Math.abs(best.dz()));
        }
        var req=request((x,z)->FLAT,List.of());
        req.setSelectionMin(new BlockPos(-30,60,-30));
        req.setSelectionMax(new BlockPos(-10,67,-10));
        assertNull(SitePlacement.choose(req,BOX,64));
    }

    @Test void noGuessesOnSparseDataOrLockedPlanes() {
        var req=request((x,z)->null,List.of());
        assertNull(SitePlacement.choose(req,BOX,64));
        req=request((x,z)->FLAT,List.of());
        req.setFixedBaseY(0);
        assertNull(SitePlacement.choose(req,BOX,64));
        req.setFixedBaseY(null);
        req.setPathNodes(List.of(BlockPos.ORIGIN,new BlockPos(1,0,0)));
        assertNull(SitePlacement.choose(req,BOX,64));
    }

    @Test void highPlateauCannotCrowdOutLowerBuildableGround() {
        var req=request((x,z)->x<-16 ? new SiteSurvey.Column(76,'.',null,null,null) : FLAT,List.of());
        req.setSelectionMin(new BlockPos(-36,60,-36));
        req.setSelectionMax(new BlockPos(-5,70,-5));
        var best=SitePlacement.choose(req,BOX,64);
        assertEquals(6,best.dx());
        assertEquals(64,best.y());
    }

    @Test void shortDryApproachIsPreferredOverBankEndingInWater() {
        var req=request((x,z)->z<=-24 ? new SiteSurvey.Column(64,'~',60,null,null) : FLAT,List.of());
        var best=SitePlacement.choose(req,BOX,64);
        assertEquals(0,best.dx());
        assertEquals(0,best.dz());
        assertEquals("东",best.access());
    }

    @Test void roadWinsOverShoreAndReportsRegisteredGap() {
        var req=request((x,z)->x==-14 ? new SiteSurvey.Column(64,'R',null,null,null) :
                x==-25 ? new SiteSurvey.Column(64,'~',61,null,null) : FLAT,List.of(new int[]{-2,0,7,2,8,9}));
        var best=SitePlacement.choose(req,BOX,64);
        assertEquals("东",best.access());
        assertEquals(4,best.roadDistance());
        assertEquals("西 3 格",best.waterSide());
        assertEquals(4,best.clearance());
        assertFalse(SitePlacement.rotationRequested(req));
        req.setUserMessage("【自动选址】【临街朝向】小屋");
        assertTrue(SitePlacement.rotationRequested(req));
    }

    @Test void ignoresWidePlazaAndRoadBehindObstacle() {
        var plaza=request((x,z)->x>=-14 ? new SiteSurvey.Column(64,'R',null,null,null) : FLAT,List.of());
        assertEquals(0,SitePlacement.choose(plaza,BOX,64).roadDistance());
        var blocked=request((x,z)->x==-14 ? new SiteSurvey.Column(64,'R',null,null,null) :
                x==-15 ? new SiteSurvey.Column(64,'#',null,null,null) : FLAT,List.of());
        assertEquals(0,SitePlacement.choose(blocked,BOX,64).roadDistance());
    }

    @Test void toolbarModesRoundTripAndDoNotOverrideManualRequests() {
        var req=new FormaRequest();
        for(var mode:com.formacraft.common.model.request.SiteMode.values()) {
            String text=mode.apply("住宅",true,false);
            req.setUserMessage(text);
            assertEquals(mode,com.formacraft.common.model.request.SiteMode.of(req));
            assertEquals("住宅",mode.apply("住宅",false,false));
            assertEquals("住宅",mode.apply("住宅",true,true));
            assertEquals("【自动选址】【临街朝向】住宅",mode.apply("【自动选址】【临街朝向】住宅",true,false));
        }
    }

    @Test void naturalIntentNeedsClearPermissionToMove() {
        for(String text:List.of("河岸住宅，面向道路","只修步道","不要自动选址","如何自动选址？",
                "自动选址，但位置不变","河边找一块平地，但不要移动建筑","帮我选址，还是原地建"))
            assertEquals(SiteMode.NORMAL,SiteIntent.read(text).mode(),text);
        var intent=SiteIntent.read("在河岸附近找一块比较平坦的地方，建三栋住宅，入口朝向道路，中间设置公共庭院，尽量不要破坏原有地形");
        assertEquals(SiteMode.STREET,intent.mode());
        assertTrue(intent.waterfront());
        assertTrue(intent.lightTouch());
        assertEquals(SiteMode.AUTO,SiteIntent.read("自动选址，但不要修步道").mode());
        assertEquals(SiteMode.AUTO,SiteIntent.read("自动选址，不要入口朝向道路").mode());
        assertEquals(SiteMode.WALK,SiteIntent.read("自动选址，用步道连接三栋住宅，不要庭院广场").mode());
        assertEquals(SiteMode.PLAZA,SiteIntent.read("自动选址，铺设人行步道，设置庭院广场").mode());
    }

    @Test void streetModeMovesToAnApproachablePavedStrip() {
        var req=request((x,z)->x==-14 && z>=-20 && z<=-16
                ?new SiteSurvey.Column(64,'R',null,null,null):FLAT,List.of());
        assertEquals(0,SitePlacement.choose(req,BOX,64).dz());
        req.setUserMessage("【自动选址】【临街朝向】住宅");
        var choice=SitePlacement.choose(req,BOX,64);
        assertEquals(2,choice.dz());
        assertEquals(0,choice.dx());
        assertEquals("东",choice.access());
        assertEquals(4,choice.roadDistance());
    }

    @Test void isolatedWaterCannotPullTheHouseAwayFromItsOrigin() {
        var req=request((x,z)->x==-12 && z==-20
                ?new SiteSurvey.Column(64,'~',61,null,null):FLAT,List.of());
        req.setUserMessage("【自动选址】滨水住宅");
        var choice=SitePlacement.choose(req,BOX,64);
        assertEquals(0,choice.dx());
        assertEquals(0,choice.dz());
    }

    @Test void viewRequiresThreeClearRaysAndNeverReplacesStreetAccess() {
        var req=request((x,z)->x==-14?new SiteSurvey.Column(64,'R',null,null,null):
                x==-25?new SiteSurvey.Column(64,'~',61,null,null):FLAT,List.of());
        req.setUserMessage("【自动选址】【临街朝向】滨水住宅");
        var choice=SitePlacement.choose(req,BOX,64);
        assertEquals("东",choice.access());
        assertTrue(choice.waterSide().startsWith("西 3 格"));
        var grid=SitePlacement.grid(req,BOX);
        assertEquals(0,SitePlacement.view(req.getSiteContext().inner(),grid,BOX,BOX,0,0,64).penalty());
        var blocked=request((x,z)->x==-25?new SiteSurvey.Column(64,'~',61,null,null):
                x==-24 && z==-20?new SiteSurvey.Column(66,'.',null,null,null):FLAT,List.of());
        assertFalse(SitePlacement.view(blocked.getSiteContext().inner(),SitePlacement.grid(blocked,BOX),
                BOX,BOX,0,0,64).visible());
    }

    @Test void hiddenShoreKeepsSetbackAndVisibleWaterWinsAtEqualDistance() {
        var req=request((x,z)->x==-12?new SiteSurvey.Column(63,'~',61,null,null):FLAT,List.of());
        req.setUserMessage("【自动选址】临水住宅");
        var choice=SitePlacement.choose(req,BOX,64);
        assertEquals(3,choice.dx());
        assertTrue(choice.waterSide().contains("视线未确认"));
        var both=request((x,z)->x==-12 || x==-28
                ?new SiteSurvey.Column(x==-12?63:64,'~',61,null,null):FLAT,List.of());
        both.setUserMessage("【自动选址】临水住宅");
        var better=SitePlacement.choose(both,BOX,64);
        assertEquals(-3,better.dx());
        assertTrue(better.waterSide().contains("估计可见"));
    }

    @Test void twoBlockPitChangesLocationButOneBlockDepressionDoesNot() {
        for(int depth:List.of(1,2)) {
            var req=request((x,z)->x==-20 && z==-20
                    ?new SiteSurvey.Column(64-depth,'.',null,null,null):FLAT,List.of());
            var choice=SitePlacement.choose(req,BOX,64);
            assertEquals(depth==1?0:3,Math.abs(choice.dx())+Math.abs(choice.dz()));
        }
    }

    @Test void riverPreferenceChangesRankingOnFlatLand() {
        var req=request((x,z)->x==-12 ? new SiteSurvey.Column(64,'~',60,null,null) : FLAT,List.of());
        assertEquals(0,SitePlacement.choose(req,BOX,64).dx());
        req.setUserMessage("【自动选址】靠近河岸建住宅");
        assertEquals(3,SitePlacement.choose(req,BOX,64).dx());
        req.setUserMessage("【自动选址】远离河岸");
        assertEquals(0,SitePlacement.choose(req,BOX,64).dx());
    }

    @Test void negativeClausesDoNotEnableMovementOrCancelOtherPreferences() {
        for(String text:List.of("关闭自动选址","禁用自动选址","自动选址但不要改变位置","帮我选址，不要挪动"))
            assertEquals(SiteMode.NORMAL,SiteIntent.read(text).mode(),text);
        var result=SiteIntent.read("自动选址靠近河岸但不要破坏地形");
        assertTrue(result.waterfront());
        assertTrue(result.lightTouch());
        assertEquals(SiteMode.AUTO,SiteIntent.read("自动选址，入口朝向道路，但不要旋转").mode());
        assertFalse(SiteIntent.read("自动选址，远离河岸，不要破坏地形").waterfront());
    }
}
