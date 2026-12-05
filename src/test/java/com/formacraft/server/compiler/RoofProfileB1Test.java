package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

class RoofProfileB1Test {
    static final List<List<Double>> FOLDS=List.of(List.of(0.,0.),List.of(.25,.1),List.of(.5,.3),List.of(.75,.62),List.of(1.,1.));
    static Map<String,Object> curve(String mode) {return switch(mode) {
        case "power"->Map.of("roof_slope_profile","power","roof_profile_exponent",2.4);
        case "piecewise_linear"->Map.of("roof_slope_profile","piecewise_linear","roof_profile_knots",FOLDS);
        case "plateau"->Map.of("roof_slope_profile","piecewise_linear","roof_profile_knots",List.of(List.of(0.,0.),List.of(.25,0.),List.of(.5,.5),List.of(.75,.5),List.of(1.,1.)));
        default->Map.of("roof_slope_profile",mode);
    };}
    @BeforeAll static void boot(){MinecraftRegistryTestBootstrap.initialize();}
    @BeforeEach void setup(){AssemblyCompileDiagnostics.clear();RoofCompositionAudit.clear();RoofCompositionAudit.setCaptureFinalState(true);}
    @AfterEach void release(){RoofCompositionAudit.setCaptureFinalState(false);}
    @Test void inferredTypeMustPrecedePitchHeightSolving() {
        var aliasHost=body(9,13,Map.of("roof_type","flat","roofType","shed","overhang",0,
                "design_sources",Map.of("roof_type","TECHNICAL_DEFAULT","roofType","USER_EXPLICIT")));
        var aliasPlan=LlmPlanTestFixtures.builder().mode(LlmPlan.Mode.build).allowCompilerSatellites(true).components(List.of(aliasHost)).build();
        var aliasRoof=ComponentSatelliteInference.makeRoofComponent(aliasPlan,aliasHost,"main");
        assertEquals("shed",aliasRoof.params().get("roof_type"));
        assertTrue(aliasRoof.dimensions().height()>1,"a discarded technical flat type must not force the authored SHED into a one-layer height");
        assertFalse(compile(aliasPlan).isEmpty());
        for(boolean stepped:List.of(false,true)) {
        var base=body(stepped?21:9,stepped?27:13,Map.of("roof_pitch_degrees",45,"overhang",0,"shed_rise_direction","east","setback_ratio",.08));base.params().remove("roof_type");
        var m=stepped?new Component(base.componentType(),base.slotId(),base.relativePosition(),new Dimensions(21,27,13),List.of("stepped_facade"),base.params()):base;
        var p=LlmPlanTestFixtures.builder().mode(LlmPlan.Mode.build).allowCompilerSatellites(true).components(List.of(m))
                .proportionHints(Map.of("chinese_roof_contract",Map.of("requirements",List.of(Map.of("property","roof_type","value","shed"))))).build();
        var inferred=ComponentSatelliteInference.makeRoofComponent(p,m,"main");assertNotNull(inferred);
        assertEquals("shed",inferred.params().get("roof_type"));
        assertEquals(inferred.dimensions().width(),inferred.dimensions().height(),"SHED full run=width-1, after actual top-layer domain resolution");
        if(stepped)assertTrue(inferred.dimensions().width()<21,"the authored setback must actually reach the inferred roof frame");
        var result=compile(p);assertFalse(result.isEmpty());
        var actual=finalRoof(result,String.valueOf(inferred.params().get("component_id")));
        assertFalse(actual.isEmpty(),"require a production roof, not just successful mass compilation");
        assertEquals(inferred.relativePosition().y()+inferred.dimensions().height()-1,actual.stream().mapToInt(BlockPatch::dy).max().orElseThrow());
        }
    }
    @Test void mathematicalProfilesPreserveKnotsAndRejectInvalidInput() {
        for(String mode:List.of("linear","power","piecewise_linear","curved","thai","gothic")) {
            var f=RoofProfile.parse(RoofGeometryContract.parameters(curve(mode)));assertNotNull(f);
            assertEquals(0,f.evaluate(0));assertEquals(1,f.evaluate(1));double last=0;
            for(int i=0;i<=1000;i++){double v=f.evaluate(i/1000.);assertTrue(v>=last&&v<=1);last=v;}
            assertThrows(IllegalArgumentException.class,()->f.evaluate(Double.NaN));
        }
        var f=RoofProfile.parse(RoofGeometryContract.parameters(curve("piecewise_linear")));
        for(var point:FOLDS)assertEquals(point.get(1),f.evaluate(point.get(0)));
        assertThrows(UnsupportedOperationException.class,()->f.knots().clear());
        for(Object bad:List.of(-1,0,33,Double.NaN,Double.POSITIVE_INFINITY,"2",true))
            assertThrows(RoofGeometryContract.ParameterFault.class,()->RoofGeometryContract.parameters(Map.of("roof_slope_profile","power","roof_profile_exponent",bad)));
    }
    @Test void productionProfilesMatchSampledHeightsAndRetainGeometry() throws Exception {
        Map<String,Map<Long,Integer>> fields=new HashMap<>();
        for(String mode:List.of("linear","power","piecewise_linear")) {
            var p=new HashMap<String,Object>(curve(mode));p.put("roof_height",10);p.put("ridge_axis","z");
            var r=designed("gable",33,15,p,List.of());var result=compile(plan(new Vec3i(0,0,0),body(33,15,Map.of()),r));var h=tops(result);fields.put(mode,h);
            var f=RoofProfile.parse(RoofGeometryContract.parameters(p));
            var continuous=new ArrayList<Map<String,Double>>();
            for(int i=0;i<=100;i++)continuous.add(Map.of("progress",i/100.,"normalizedHeight",f.evaluate(i/100.)));
            var sampled=new ArrayList<Map<String,Number>>();
            for(int x=0;x<33;x++)assertEquals(4+RoofProfile.quantize(f.evaluate(Math.min(x,32-x)/16.)*9),h.get(MassBooleanComposition.pack2(x,7)));
            for(int x=0;x<33;x++)sampled.add(Map.of("x",x,"z",7,"continuousY",4+f.evaluate(Math.min(x,32-x)/16.)*9,
                    "quantizedY",4+RoofProfile.quantize(f.evaluate(Math.min(x,32-x)/16.)*9),"finalRoofY",h.get(MassBooleanComposition.pack2(x,7))));
            CompositeRoofEvidence.write("PR01_"+mode,result,Map.of("continuousProfile",continuous,"sampledFieldAndFinalOccupancy",sampled,
                    "frame","plan","baseY",4,"heightSpan",10,"halfRun",16,"definition",p));
        }
        assertNotEquals(fields.get("linear"),fields.get("power"));assertNotEquals(fields.get("linear"),fields.get("piecewise_linear"));
    }
    @Test void crossGableRestoresNonlinearConsumptionAtBothRidgeHeights() {
        for(int w:List.of(18,19))for(String axis:List.of("x","z"))for(int secondary:List.of(5,8))for(String mode:List.of("linear","curved","gothic","power","piecewise_linear","plateau")) {
            var p=new HashMap<String,Object>(curve(mode));p.putAll(Map.of("roof_height",8,"ridge_axis",axis,"cross_gable_secondary_height",secondary));
            var r=designed("cross_gable",w,17,p,List.of());var result=compile(plan(new Vec3i(0,0,0),body(w,17,Map.of()),r));
            assertEquals(11,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            var heights=tops(result);int mx=(w-1)/2,mz=8;
            for(int x=0;x<w;x++)for(int z=0;z<17;z++)assertTrue(heights.containsKey(MassBooleanComposition.pack2(x,z)),"complete cross-gable projection");
            assertEquals(4+secondary-1,heights.get(MassBooleanComposition.pack2(axis.equals("z")?0:mx,axis.equals("z")?mz:0)),"secondary ridge retains independent height");
            for(var e:heights.entrySet()) {
                int x=MassBooleanComposition.unpackX(e.getKey()),z=MassBooleanComposition.unpackZ(e.getKey());
                assertEquals(e.getValue(),heights.get(MassBooleanComposition.pack2(w-1-x,z)),"height mirror X");
                assertEquals(e.getValue(),heights.get(MassBooleanComposition.pack2(x,16-z)),"height mirror Z");
            }
            assertConnected(result);
            if(w==19&&axis.equals("z")&&secondary==5&&mode.equals("piecewise_linear"))CompositeRoofEvidence.write("PR04_cross_unequal",result);
            var moved=compile(plan(new Vec3i(23,7,-11),body(w,17,Map.of()),r));
            assertEquals(normalize(finalRoof(result,"roof"),0,0,0),normalize(finalRoof(moved,"roof"),23,7,-11));
        }
    }
    static void assertConnected(List<BlockPatch> result) {
        var remaining=new HashSet<BlockPos>();for(var p:finalRoof(result,"roof")) {
            assertNotNull(com.formacraft.common.patch.BlockPatchTargetResolver.resolve(p));
            if(GeneratedSurfaceCapture.occupied(p))remaining.add(new BlockPos(p.dx(),p.dy(),p.dz()));
        }
        var q=new ArrayDeque<BlockPos>();q.add(remaining.iterator().next());remaining.remove(q.peek());
        while(!q.isEmpty()){var p=q.remove();for(var direction:net.minecraft.util.math.Direction.values()){var n=p.offset(direction);if(remaining.remove(n))q.add(n);}}
        assertTrue(remaining.isEmpty(),"complete final roof must remain six-neighbor connected");
    }
    @Test void integratedProfilesCoverNativeFormsAndKeepFinalStatesUnderTranslation() {
        for(String type:List.of("gable","yingshan","xuanshan","hip","xieshan","pyramid"))for(int w:List.of(20,21))for(String mode:List.of("power","piecewise_linear")) {
            var p=new HashMap<String,Object>(curve(mode));p.putAll(Map.of("roof_height",7,"overhang",1));
            var r=designed(type,w,15,p,List.of());var result=compile(plan(new Vec3i(0,0,0),body(w,15,Map.of()),r));
            var h=tops(result);assertEquals(10,h.values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            for(int x=0;x<w;x++)for(int z=0;z<15;z++)assertTrue(h.containsKey(MassBooleanComposition.pack2(x,z)));
            assertConnected(result);
            for(var patch:finalRoof(result,"roof"))assertNotNull(com.formacraft.common.patch.BlockPatchTargetResolver.resolve(patch));
            if(w==21&&mode.equals("piecewise_linear")&&type.equals("xieshan"))CompositeRoofEvidence.write("PR05_xieshan_faces",result);
            if(w==21&&mode.equals("piecewise_linear")&&type.equals("pyramid")) {
                var apex=RoofCompositionAudit.lastFinalState().surfaces().stream().filter(s->s.roofId().equals("roof")).findFirst().orElseThrow().apex();
                assertNotNull(apex);assertEquals(10.,apex.planX());assertEquals(10,apex.designedPeakY());
                CompositeRoofEvidence.write("PR06_pyramid_platform",result);
            }
            var shifted=compile(plan(new Vec3i(23,7,-11),body(w,15,Map.of()),r));
            assertEquals(normalize(finalRoof(result,"roof"),0,0,0),normalize(finalRoof(shifted,"roof"),23,7,-11));
        }
        var shape=Map.<String,Object>of("plan_type","l_shape","l_cut",6,"l_corner","NE");
        var p=new HashMap<String,Object>(curve("piecewise_linear"));p.putAll(shape);p.putAll(Map.of("roof_height",7,"overhang",1));
        var lRoof=designed("hip",23,16,p,List.of());
        var result=compile(plan(new Vec3i(0,0,0),body(23,16,shape),lRoof));
        assertConnected(result);CompositeRoofEvidence.write("PR03_asymmetric_lhip",result);
        var mask=ResolvedFootprint.resolve(lRoof,23,16);var lh=tops(result);
        for(int x=0;x<23;x++)for(int z=0;z<16;z++)if(mask.contains(x,z))assertTrue(lh.containsKey(MassBooleanComposition.pack2(x,z)));
        var moved=compile(plan(new Vec3i(23,7,-11),body(23,16,shape),lRoof));
        assertEquals(normalize(finalRoof(result,"roof"),0,0,0),normalize(finalRoof(moved,"roof"),23,7,-11));
    }
    @Test void flatSegmentsAndLowResolutionDoNotInventExtraHeight() {
        var plateau=List.of(List.of(0.,0.),List.of(.25,0.),List.of(.5,.5),List.of(.75,.5),List.of(1.,1.));
        for(int height:List.of(2,10)) {
            var p=Map.<String,Object>of("roof_slope_profile","piecewise_linear","roof_profile_knots",plateau,"roof_height",height,"ridge_axis","z");
            var result=compile(plan(new Vec3i(0,0,0),body(65,15,Map.of()),designed("gable",65,15,p,List.of())));
            assertEquals(4+height-1,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            assertConnected(result);CompositeRoofEvidence.write(height==2?"PR07_low_wide":"PR02_segmented_juzhe",result);
        }
    }
    @Test void courtyardProfileUsesLocalRunAndRetainsOpenSky() {
        for(String mode:List.of("power","piecewise_linear")) {
            var m=mass(true);var r=roof("hip",1);r.params().putAll(curve(mode));
            var result=compile(plan(new Vec3i(0,0,0),m,r));var h=tops(result);
            assertEquals(7,h.values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            var cache=CourtyardRoofAudit.getCache("mass");assertNotNull(cache);
            for(var patch:finalRoof(result,"roof"))assertFalse(cache.domain().openToSkyCells().contains(MassBooleanComposition.pack2(patch.dx(),patch.dz())));
            assertConnected(result);if(mode.equals("piecewise_linear"))CompositeRoofEvidence.write("PR08_courtyard_local",result);
        }
    }
    @Test void invalidNewFieldsRemainStructuredThroughGenerationHubAndResolve() {
        var invalid=designed("gable",20,15,Map.of("roof_slope_profile","piecewise_linear","roof_profile_knots",List.of(List.of(0,0),List.of(.5,Double.NaN),List.of(1,1))),List.of());
        var semantic=new com.formacraft.common.compiler.semantic.SemanticComponent("ROOF",null,invalid,null,null,null);
        var routed=com.formacraft.server.generation.GenerationHub.generateComponentResult(semantic,null,BlockPos.ORIGIN);
        assertFalse(routed.commitAllowed());var gap=routed.diagnostics().getFirst().capabilityGap();assertNotNull(gap);
        assertEquals("E_ROOF_GEOMETRY_INVALID",gap.code());assertEquals("components[].params.roof_profile_knots[1][1]",gap.path());
        assertEquals("roof",gap.details().get("component_id"));assertEquals("mass",gap.details().get("host_id"));
        assertThrows(RoofGeometryContract.ParameterFault.class,()->RoofGeometryContract.resolve(invalid,null));
        for(String type:List.of("juanpeng","saltbox","bellcast","shed")) {
            var r=designed(type,20,15,curve("power"),List.of());rejected(body(20,15,Map.of()),r,"E_ROOF_PARAMETER_UNSUPPORTED");
        }
    }
    @Test void invalidKnotsAndConflictingParametersNeverBecomeSuccessfulPatches() {
        var cases=new ArrayList<Object>();cases.add(null);cases.add(List.of());cases.add(List.of(List.of(0,0)));
        cases.add(List.of(List.of(0,0),List.of(1,.8)));cases.add(List.of(List.of(.1,0),List.of(1,1)));
        cases.add(List.of(List.of(0,0),List.of(.5,.5),List.of(.5,.6),List.of(1,1)));
        cases.add(List.of(List.of(0,0),List.of(.7,.5),List.of(.6,.8),List.of(1,1)));
        cases.add(List.of(List.of(0,0),List.of(.4,.6),List.of(.7,.5),List.of(1,1)));
        cases.add(List.of(List.of(0,0),List.of(.5,"bad"),List.of(1,1)));
        var overBudget=new ArrayList<List<Double>>();for(int i=0;i<=64;i++)overBudget.add(List.of(i/64.,i/64.));cases.add(overBudget);
        for(Object points:cases) {
            var p=new HashMap<String,Object>();p.put("roof_slope_profile","piecewise_linear");p.put("roof_profile_knots",points);
            rejected(body(20,15,Map.of()),designed("gable",20,15,p,List.of()),"E_ROOF_GEOMETRY_INVALID");
        }
        rejected(body(20,15,Map.of()),designed("gable",20,15,Map.of("roof_slope_profile","linear","roof_profile_exponent",2),List.of()),"E_ROOF_GEOMETRY_CONFLICT");
    }
    @Test void explicitProfilesOutrankCultureHintsAndLowerSourceAliases() {
        var p=new HashMap<String,Object>(curve("piecewise_linear"));p.putAll(Map.of("roof_height",7,"overhang",0,"roofProfileKnots","ignored stale default",
                "design_sources",Map.of("roof_profile_knots","USER_EXPLICIT","roofProfileKnots","TECHNICAL_DEFAULT")));
        var r=designed("gable",33,15,p,List.of());var base=tops(compile(plan(new Vec3i(0,0,0),body(33,15,Map.of()),r)));
        for(String hint:List.of("Chinese flying eaves","Thai steep roof","Gothic","no decorative flying eaves","不采用重檐","unseen_cloud_ribbon_style")) {
            var variant=new Component(r.componentType(),r.slotId(),r.relativePosition(),r.dimensions(),List.of(hint),r.params());
            assertEquals(base,tops(compile(plan(new Vec3i(0,0,0),body(33,15,Map.of()),variant))));
        }
        assertEquals("ignored stale default",r.params().get("roofProfileKnots"));
    }
    @Test void coupledProfileInheritanceRetiresStaleTechnicalCompanionsButPreservesUserLocks() {
        // Host has TECHNICAL_DEFAULT power + exponent=1.7; local roof switches to AI_PLANNED linear.
        var hostDefault = Map.<String, Object>of(
                "roof_slope_profile", "power", "roof_profile_exponent", 1.7,
                "design_sources", Map.of("roof_slope_profile", "TECHNICAL_DEFAULT", "roof_profile_exponent", "TECHNICAL_DEFAULT"));
        var localLinear = Map.<String, Object>of(
                "roof_slope_profile", "linear",
                "design_sources", Map.of("roof_slope_profile", "AI_PLANNED"));
        var mergedLinear = RoofGeometryContract.mergeParameters(hostDefault, localLinear);
        assertEquals("linear", mergedLinear.get("roof_slope_profile"));
        assertFalse(mergedLinear.containsKey("roof_profile_exponent"));

        // Local roof switches to AI_PLANNED piecewise_linear + knots; inherited exponent retired.
        var localPiecewise = Map.<String, Object>of(
                "roof_slope_profile", "piecewise_linear", "roof_profile_knots", FOLDS,
                "design_sources", Map.of("roof_slope_profile", "AI_PLANNED", "roof_profile_knots", "AI_PLANNED"));
        var mergedPiecewise = RoofGeometryContract.mergeParameters(hostDefault, localPiecewise);
        assertEquals("piecewise_linear", mergedPiecewise.get("roof_slope_profile"));
        assertFalse(mergedPiecewise.containsKey("roof_profile_exponent"));
        assertEquals(FOLDS, mergedPiecewise.get("roof_profile_knots"));

        // Host has USER_EXPLICIT power + exponent=1.7; local USER_EXPLICIT linear MUST NOT silently delete user-locked exponent.
        var hostUserLocked = Map.<String, Object>of(
                "roof_slope_profile", "power", "roof_profile_exponent", 1.7,
                "design_sources", Map.of("roof_slope_profile", "USER_EXPLICIT", "roof_profile_exponent", "USER_EXPLICIT"));
        var localUserLinear = Map.<String, Object>of(
                "roof_slope_profile", "linear",
                "design_sources", Map.of("roof_slope_profile", "USER_EXPLICIT"));
        var fault = assertThrows(RoofGeometryContract.ParameterFault.class,
                () -> RoofGeometryContract.mergeParameters(hostUserLocked, localUserLinear));
        assertEquals("E_ROOF_GEOMETRY_CONFLICT", fault.gap().code());
        assertEquals("components[].params.roof_profile_exponent", fault.gap().path());

        // Full host-inheritance compile path: host default power 1.7 + local linear roof compiles cleanly.
        var inheritedHost = body(21, 15, Map.of(
                "roof_slope_profile", "power", "roof_profile_exponent", 1.7,
                "design_sources", Map.of("roof_slope_profile", "TECHNICAL_DEFAULT", "roof_profile_exponent", "TECHNICAL_DEFAULT")));
        var childRoof = designed("gable", 21, 15, Map.of(
                "roof_slope_profile", "linear", "roof_height", 7,
                "design_sources", Map.of("roof_slope_profile", "AI_PLANNED", "roof_height", "AI_PLANNED")), List.of());
        assertFalse(compile(plan(new Vec3i(0, 0, 0), inheritedHost, childRoof)).isEmpty());
    }
}
