package com.formacraft.server.terrain;

import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.model.request.FormaRequest;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.List;
import com.formacraft.server.build.quality.BuildQualityGate;
import com.formacraft.server.build.quality.BuildQualityReport;
import com.formacraft.common.model.request.SiteContext;
import static org.junit.jupiter.api.Assertions.*;

class SiteSurveyTest {
    private static SiteContext heightSnapshot(int bed,int top) {
        var survey=new SiteSurvey(-10,64,3,"minecraft:overworld",new SiteSurvey.Bounds(-11,2,-10,3));
        while(!survey.done()) survey.advance((x,z)->x==-11
                ? new SiteSurvey.Column(62,'~',bed,null,null)
                : new SiteSurvey.Column(69,'#',null,top,null));
        return survey.finish(List.of());
    }

    @Test void sparseHeightsUseOriginAndAffectSnapshotIndependently() {
        var site=heightSnapshot(61,71);
        var grid=site.inner();
        assertEquals(-2,grid.groundRelY()[1][0]);
        assertEquals(-3,grid.waterBedRelY().get(2));
        assertEquals(5,grid.groundRelY()[1][1]);
        assertEquals(7,grid.obstacleTopRelY().get(3));
        assertNotEquals(site.snapshotHash(),heightSnapshot(60,71).snapshotHash());
        assertNotEquals(site.snapshotHash(),heightSnapshot(61,72).snapshotHash());
    }

    static FormaRequest fixture() {
        var req = new FormaRequest();
        req.setPlayerPos(new BlockPos(-21,64,7));
        req.setRequestText("house");
        req.setDimension("minecraft:overworld");
        req.setFixedBaseY(0);
        var survey = new SiteSurvey(-21,64,7,req.getDimension(),null);
        while (!survey.done()) survey.advance((x,z) -> x == -37 ? null :
                new SiteSurvey.Column(63, x == -21 ? '~' : '.', x == -21 ? 60 : null,null,"minecraft:plains"));
        req.setSiteContext(survey.finish(List.of()));
        return req;
    }

    @Test void relativeSamplesAndMissingColumns() {
        var req = fixture();
        var site = req.getSiteContext();
        assertEquals(-16,site.inner().minX());
        assertEquals(31/32.0,site.inner().coverage());
        assertNull(site.inner().groundRelY()[0][0]);
        assertEquals(-1,site.inner().groundRelY()[0][16]);
        assertEquals(-4,site.inner().waterBedRelY().get(16));
        assertEquals('-',site.outer().surfaceClass()[8].charAt(8));
        assertTrue(JsonUtil.toJson(req).contains("\"siteContext\""));
        assertEquals(site.snapshotHash(),fixture().getSiteContext().snapshotHash());
    }

    @Test void largeAndUnloaded() {
        var survey = new SiteSurvey(0,0,0,"test",new SiteSurvey.Bounds(-160,-160,160,160));
        assertThrows(IllegalStateException.class,()->survey.finish(List.of()));
        while (!survey.innerDone()) survey.advance((x,z)->null);
        var site = survey.finish(List.of());
        assertNull(site.outer());
        assertTrue(site.warnings().containsAll(List.of("INNER_DOWNSAMPLED","LOW_COVERAGE","OUTER_TIMEOUT")));
        assertTrue(site.inner().groundRelY().length*site.inner().surfaceClass()[0].length()<=16384);
        assertThrows(IllegalArgumentException.class,()->new SiteSurvey(0,0,0,"test",new SiteSurvey.Bounds(0,0,161,0)));
    }

    @Test void previewCopyPreservesServerOnlyChecks() throws NoSuchFieldException {
        var check = new com.formacraft.common.build.GeneratedStructure.SurfaceCheck(-1,2,64,3);
        var preview = new com.formacraft.common.build.GeneratedStructure(null,BlockPos.ORIGIN,"demo",List.of())
                .withSurfaceChecks(List.of(check)).withAssetLock("asset");
        var copy = com.formacraft.server.preview.PreviewStorage.copyStructure(preview);
        assertEquals(List.of(check),copy.getSurfaceChecks());
        assertTrue(java.lang.reflect.Modifier.isTransient(copy.getClass().getDeclaredField("surfaceChecks").getModifiers()));
    }

    @Test void impactUsesWorldYAndRelativeBounds() {
        var site=new SiteContext(1,new int[]{-20,64,10},"test",null,null,java.util.Map.of(),
                List.of(new int[]{-2,-1,-2,2,1,2}),"1",List.of());
        var impact=new SiteImpact();
        var edge=new BlockPos(-22,63,12);
        impact.record(site,edge,"terrain",true,false,false,false);
        impact.record(site,edge.down(),"landing",false,false,false,false);
        impact.record(site,edge.down(2),"terrain_clearance",false,false,true,false);
        impact.record(site,edge.down(3),"terrain",false,true,false,false);
        var empty=new BuildQualityReport();
        impact.report(empty);
        assertEquals(BuildQualityGate.Decision.ALLOW,BuildQualityGate.decide(empty,false));
        assertEquals("SITE_OVERLAP",empty.issues().getFirst().code());
        assertTrue(impact.summary(4).contains("清除 1，填筑 1，换铺 1，涉液 1，约束裁剪 4"));
        impact.record(site,edge.up(),null,false,false,false,false);
        var occupied=new BuildQualityReport();
        impact.report(occupied);
        assertEquals(BuildQualityGate.Decision.REQUIRE_FORCE,BuildQualityGate.decide(occupied,false));
        assertEquals(BuildQualityGate.Decision.ALLOW,BuildQualityGate.decide(occupied,true));
    }

    @Test void protectedAndChangedCellsCannotPass() {
        var impact=new SiteImpact();
        impact.observe(2);
        impact.observe(3);
        var report=new BuildQualityReport();
        impact.report(report);
        assertTrue(impact.unchanged(report.siteFingerprint()));
        var changed=new SiteImpact();
        changed.observe(3);
        changed.observe(2);
        assertFalse(changed.unchanged(report.siteFingerprint()));
        impact.record(null,BlockPos.ORIGIN,null,false,false,true,true);
        assertFalse(impact.unchanged(report.siteFingerprint()));
        impact.report(report);
        assertEquals(BuildQualityGate.Decision.DENY_FATAL,BuildQualityGate.decide(report,true));
    }

    @Test void foundationLimitsAndNarrowPierSpacing() {
        var profile=new FoundationProfile();
        for(int i=0;i<100;i++) profile.add(-10,false);
        profile.add(1,true);
        assertEquals(1,profile.elevation(32));
        assertTrue(FoundationProfile.continuous(4,false,true,false));
        assertFalse(FoundationProfile.continuous(4,false,false,false));
        assertFalse(FoundationProfile.continuous(1,true,true,false));
        assertFalse(FoundationProfile.continuous(1,false,true,true));
        for(int span=1;span<=128;span++) {
            int previous=-1;
            for(int i=0;i<span;i++) if(FoundationProfile.supportAxis(i,span)) {
                assertTrue(i-previous<=6);
                previous=i;
            }
            assertTrue(previous>=0 && span-1-previous<=2);
        }
    }

    @Test void ordinaryBodyOverwriteIsVisibleOutsideRegistry() {
        var impact=new SiteImpact();
        impact.record(null,BlockPos.ORIGIN,"wall",false,false,false,false);
        impact.record(null,BlockPos.ORIGIN.up(),"wall",true,false,false,false);
        assertTrue(impact.summary(0).contains("登记范围外非空气方块 1 格"));
        assertTrue(impact.safeToApply());
        impact.record(null,BlockPos.ORIGIN.down(),null,false,false,true,true);
        assertFalse(impact.safeToApply());
    }
}
