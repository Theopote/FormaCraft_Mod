package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.util.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;

class RoofParameterContractA1Test {
    @BeforeAll static void boot(){MinecraftRegistryTestBootstrap.initialize();}
    @BeforeEach void setup(){AssemblyCompileDiagnostics.clear();RoofCompositionAudit.clear();RoofCompositionAudit.setCaptureFinalState(true);}
    @AfterEach void release(){RoofCompositionAudit.setCaptureFinalState(false);}
    private static Component body(int w,int d) {var m=mass(false);return new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(w,d,5),List.of(),m.params());}
    private static Component designed(String type,int w,int d,Map<String,?> extra) {
        var r=roof(type,0);r.params().remove("roof_height");r.params().put("roof_block","minecraft:stone_bricks");r.params().putAll(extra);
        return new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(w,d,8),List.of(),r.params());
    }
    private static Map<Long,Integer> tops(List<BlockPatch> result) {
        Map<Long,Integer> m=new HashMap<>();for(var p:finalRoof(result,"roof"))if(GeneratedSurfaceCapture.occupied(p))m.merge(MassBooleanComposition.pack2(p.dx(),p.dz()),p.dy(),Math::max);return m;
    }
    private static int at(Map<Long,Integer> heights,int x,int z){return Objects.requireNonNull(heights.get(MassBooleanComposition.pack2(x,z)),x+","+z);}
    private static void gap(Component r,String code) {
        var raw=new com.google.gson.GsonBuilder().serializeSpecialFloatingPointValues().create().toJson(r);
        var result=ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),body(r.dimensions().width(),r.dimensions().depth()),r),BlockPos.ORIGIN,null,null,false);
        assertTrue(result.isEmpty(),code);assertNotNull(AssemblyCompileDiagnostics.get());
        assertEquals(code,AssemblyCompileDiagnostics.get().code(),()->String.valueOf(AssemblyCompileDiagnostics.get()));
        assertEquals(raw,new com.google.gson.GsonBuilder().serializeSpecialFloatingPointValues().create().toJson(r),"diagnosis must not rewrite the authored design");
    }
    /** Original captures remain unchanged: infeasible sampled roof dimensions fail closed. */
    static void assertCapturedRoofDimensionsRejected(LlmPlan plan) {
        assertTrue(plan.components().stream().filter(c->c.componentType()!=null&&c.componentType().startsWith("ROOF"))
                .map(RoofGeometryContract::parameterGap).flatMap(Optional::stream)
                .anyMatch(g->g.code().equals("E_ROOF_GEOMETRY_INVALID")&&g.path().equals("components[].dimensions")),
                "the immutable input itself must demonstrate the geometric defect");
        var gson=new com.google.gson.Gson();String raw=gson.toJson(plan);
        assertTrue(ComponentPlanCompiler.compile(plan,BlockPos.ORIGIN,null,null,false).isEmpty());
        assertNotNull(AssemblyCompileDiagnostics.get());assertEquals("E_ROOF_GEOMETRY_INVALID",AssemblyCompileDiagnostics.get().code());
        assertEquals("components[].dimensions",AssemblyCompileDiagnostics.get().path());assertEquals(raw,gson.toJson(plan));
    }
    @Test void actualPitchUsesRidgeDirectionAndOverhangAtBothAspectRatios() {
        for(int w:List.of(20,10))for(String axis:List.of("x","z"))for(int hang:List.of(0,2)) {
            int d=30-w;var r=designed("gable",w,d,Map.of("ridge_axis",axis,"roof_pitch_degrees",45,"overhang",hang));
            var result=compile(plan(new Vec3i(0,0,0),body(w,d),r));var heights=tops(result);
            boolean along=axis.equals("z");int last=(along?w:d)-1+hang;
            int sample=(along?d:w)/2;int eave=at(heights,along?-hang:sample,along?sample:-hang);
            int peak=heights.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
            int firstPeak=Integer.MAX_VALUE;
            for(int i=-hang;i<=last;i++)if(at(heights,along?i:sample,along?sample:i)==peak){firstPeak=i;break;}
            assertEquals(firstPeak+hang,peak-eave,"45 degree secant uses actual nearest peak and eave sample positions");
            assertEquals((along?w:d)+2*hang-1>>1,peak-eave);
            if(w==20&&axis.equals("z")&&hang==2)CompositeRoofEvidence.write("PC01_gable_pitch",result);
        }
        var matching=designed("gable",20,10,Map.of("ridge_axis","z","roof_pitch_degrees",45,"roof_height",10,"overhang",0));
        assertEquals(13,tops(compile(plan(new Vec3i(0,0,0),body(20,10),matching))).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        gap(designed("gable",20,10,Map.of("ridge_axis","z","roof_pitch_degrees",45,"roof_height",5,"overhang",0)),"E_ROOF_GEOMETRY_CONFLICT");
    }
    @Test void legacyOverhangFlagIsNotAnInvalidDistanceAndFalseRemainsZero() {
        for(boolean enabled:List.of(true,false)) {
            var r=designed("gable",20,10,Map.of("overhang",enabled,"roof_height",4));
            assertFalse(compile(plan(new Vec3i(0,0,0),body(20,10),r)).isEmpty());
            if(!enabled)assertEquals(0,RoofGeometryContract.parameters(r.params()).get("overhang"));
        }
    }
    @Test void sawtoothRidgesConsumeTheResolvedDirectionWithoutReplacingTheRoof() {
        for(String axis:List.of("x","z")) {
            var r=designed("sawtooth",20,10,Map.of("ridge_axis",axis,"roof_height",4));
            var h=tops(compile(plan(new Vec3i(0,0,0),body(20,10),r)));
            if(axis.equals("x"))for(int x=0;x<20;x++)assertEquals(at(h,0,3),at(h,x,3));
            else for(int z=0;z<10;z++)assertEquals(at(h,3,0),at(h,3,z));
            assertTrue(h.values().stream().distinct().count()>1,"sawtooth remains pitched");
        }
        var legacy=designed("sawtooth",10,20,Map.of("roof_height",4));
        var defaultHeights=tops(compile(plan(new Vec3i(0,0,0),body(10,20),legacy)));
        for(int x=0;x<10;x++)assertEquals(at(defaultHeights,0,3),at(defaultHeights,x,3),"missing ridge retains native sawtooth direction");
        gap(designed("sawtooth",20,10,Map.of("ridge_axis","z","sawtooth_axis","z")),"E_ROOF_GEOMETRY_CONFLICT");
    }
    @Test void shedPitchUsesFullDirectionalRun() {
        for(String dir:List.of("east","west","north","south")) {
            var r=designed("shed",20,10,Map.of("roof_pitch_degrees",45,"shed_rise_direction",dir,"overhang",1));
            var result=compile(plan(new Vec3i(0,0,0),body(20,10),r));var h=tops(result);
            int low=h.values().stream().mapToInt(Integer::intValue).min().orElseThrow(),high=h.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
            assertEquals(dir.equals("east")||dir.equals("west")?21:11,high-low);
            switch(dir){case "east"->assertEquals(high,at(h,20,5));case "west"->assertEquals(high,at(h,-1,5));case "south"->assertEquals(high,at(h,10,10));default->assertEquals(high,at(h,10,-1));}
            if(dir.equals("east"))CompositeRoofEvidence.write("PC02_shed_pitch",result);
        }
    }
    @Test void hipAndXieshanPitchUseTheirActualPrimaryRuns() {
        for(String type:List.of("hip","xieshan"))for(int hang:List.of(0,1)) {
            var r=designed(type,20,10,Map.of("roof_pitch_degrees",45,"ridge_axis",type.equals("hip")?"x":"z","overhang",hang));
            var result=compile(plan(new Vec3i(0,0,0),body(20,10),r));var h=tops(result);
            assertEquals((type.equals("hip")?10:20)+2*hang-1>>1,h.values().stream().mapToInt(Integer::intValue).max().orElseThrow()-4);
        }
    }
    @Test void doubleGableKeepsShortAxisAtBothLayersAndHardEndsFollowIt() {
        for(String type:List.of("gable","yingshan"))for(String axis:List.of("x","z")) {
            var r=designed(type,20,14,Map.of("ridge_axis",axis,"double_eave",true,"eave_tiers",2,"roof_height",8,"overhang",1));
            var result=compile(plan(new Vec3i(0,0,0),body(20,14),r));var cells=finalRoof(result,"roof");
            var peak=cells.stream().filter(p->p.dy()==11).toList();assertFalse(peak.isEmpty());
            int sx=peak.stream().mapToInt(BlockPatch::dx).max().orElseThrow()-peak.stream().mapToInt(BlockPatch::dx).min().orElseThrow();
            int sz=peak.stream().mapToInt(BlockPatch::dz).max().orElseThrow()-peak.stream().mapToInt(BlockPatch::dz).min().orElseThrow();
            assertEquals(axis.equals("x"),sx>sz,"resolved axis must survive every layer");
            var upperPeak=peak.stream().filter(p->p.dx()>=3&&p.dx()<=16&&p.dz()>=3&&p.dz()<=10).toList();
            assertFalse(upperPeak.isEmpty());
            int ux=upperPeak.stream().mapToInt(BlockPatch::dx).max().orElseThrow()-upperPeak.stream().mapToInt(BlockPatch::dx).min().orElseThrow();
            int uz=upperPeak.stream().mapToInt(BlockPatch::dz).max().orElseThrow()-upperPeak.stream().mapToInt(BlockPatch::dz).min().orElseThrow();
            assertEquals(axis.equals("x"),ux>uz,"upper tier must independently retain the design axis");
            if(type.equals("yingshan"))assertTrue(cells.stream().allMatch(p->axis.equals("x")?p.dx()>=0&&p.dx()<20:p.dz()>=0&&p.dz()<14));
            if(type.equals("gable")&&axis.equals("z"))CompositeRoofEvidence.write("PC03_double_gable_axis",result);
        }
    }
    @Test void saltboxDedicatedSlopeCannotReplaceAnIncompatibleAuthoredRidge() {
        for(String dir:List.of("east","west","north","south")) {
            String axis=dir.equals("east")||dir.equals("west")?"z":"x";
            var valid=designed("saltbox",20,14,Map.of("ridge_axis",axis,"saltbox_long_slope",dir,"roof_height",6));
            var h=tops(compile(plan(new Vec3i(0,0,0),body(20,14),valid)));
            if(axis.equals("x"))for(int x=0;x<20;x++)assertEquals(at(h,0,3),at(h,x,3));
            else for(int z=0;z<14;z++)assertEquals(at(h,3,0),at(h,3,z));
            valid.params().remove("ridge_axis");
            var inherited=compile(plan(new Vec3i(0,0,0),body(20,14),valid));
            assertEquals(h,tops(inherited),"derived ridge metadata must follow the dedicated slope direction");
            assertEquals(axis.equals("z"),RoofCompositionAudit.lastFinalState().surfaces().stream().filter(v->v.roofId().equals("roof")).findFirst().orElseThrow().ridgeAlongDepth());
            valid.params().put("ridge_axis",axis.equals("x")?"z":"x");gap(valid,"E_ROOF_GEOMETRY_CONFLICT");
        }
    }
    @Test void boolTierAndAliasConflictsAreDiagnosedBeforeEmission() {
        for(var fields:List.of(Map.of("double_eave",false,"eave_tiers",3),Map.of("double_eave",true,"eave_tiers",1),
                Map.of("double_eave",false,"eave_tiers",2),Map.of("double_eave",true,"doubleEave",false))) {
            var r=designed("gable",20,10,fields);
            gap(r,Integer.valueOf(3).equals(fields.get("eave_tiers"))?"E_ROOF_GEOMETRY_INVALID":"E_ROOF_GEOMETRY_CONFLICT");
        }
        gap(designed("gable",20,10,Map.of("ridge_axis","x","ridge_dir","z","design_sources",Map.of("ridge_axis","AI_PLANNED","ridge_dir","AI_PLANNED"))),"E_ROOF_GEOMETRY_CONFLICT");
    }
    @Test void aliasesAndSourcesResolveOnceWithoutMutatingInputs() {
        for(String alias:List.of("ridge_axis","ridgeAxis","ridge_direction","ridge_dir","gable_axis")) {
            var r=designed("gable",20,10,Map.of(alias,"z","roof_pitch_degrees",45));
            var result=compile(plan(new Vec3i(0,0,0),body(20,10),r));assertEquals(13,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        }
        var r=designed("gable",20,10,Map.of("ridge_axis","x","ridge_dir","z","roof_height",4,
                "design_sources",Map.of("ridge_axis","TECHNICAL_DEFAULT","ridge_dir","USER_EXPLICIT","roof_height","AI_PLANNED")));
        var result=compile(plan(new Vec3i(0,0,0),body(20,10),r));assertEquals("x",r.params().get("ridge_axis"));
        assertTrue(tops(result).size()>0);assertEquals("z",RoofGeometryContract.parameters(r.params()).get("ridge_axis"));
    }
    @Test void authoredValuesOutrankTechnicalDefaultsAcrossAliasesAndPitch() {
        var r=designed("gable",20,10,Map.of("ridge_axis","z","roof_height",2,"roof_pitch_degrees",45,
                "design_sources",Map.of("roof_height","TECHNICAL_DEFAULT","roof_pitch_degrees","AI_PLANNED")));
        assertEquals(13,tops(compile(plan(new Vec3i(0,0,0),body(20,10),r))).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        r.params().put("roof_height",4);r.params().put("design_sources",Map.of("roof_height","USER_EXPLICIT","roof_pitch_degrees","TECHNICAL_DEFAULT"));
        assertEquals(7,tops(compile(plan(new Vec3i(0,0,0),body(20,10),r))).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        r.params().put("ridgeAxis",null);r.params().put("design_sources",Map.of("ridge_axis","USER_EXPLICIT","ridgeAxis","TECHNICAL_DEFAULT","roof_pitch_degrees","TECHNICAL_DEFAULT"));
        assertEquals("z",RoofGeometryContract.parameters(r.params()).get("ridge_axis"));
    }
    @Test void invalidNumbersEnumsNullAndImpossibleDimensionsCannotBecomeFlat() {
        for(Object value:List.of(Double.NaN,Double.POSITIVE_INFINITY,2.5,1e50,"bad"))gap(designed("gable",20,10,Map.of("roof_height",value)),"E_ROOF_GEOMETRY_INVALID");
        for(Object value:List.of(Double.NaN,Double.NEGATIVE_INFINITY,89,0))gap(designed("gable",20,10,Map.of("roof_pitch_degrees",value)),"E_ROOF_GEOMETRY_INVALID");
        for(String key:List.of("roof_height","roof_pitch_degrees","ridge_axis","overhang","double_eave","eave_tiers","roof_slope_profile","roof_type")) {
            var r=designed("gable",20,10,Map.of());r.params().put(key,null);gap(r,"E_ROOF_GEOMETRY_INVALID");
        }
        gap(designed("gable",20,10,Map.of("ridge_axis","diagonal_unknown")),"E_ROOF_GEOMETRY_INVALID");
        gap(designed("gable",20,10,Map.of("overhang",Integer.MAX_VALUE)),"E_ROOF_GEOMETRY_INVALID");
        for(String kind:List.of("cone","dome","hemispherical_dome","pointed_dome")) {
            gap(designed(kind,10,10,Map.of("roof_height",1)),"E_ROOF_GEOMETRY_INVALID");
            gap(designed(kind,1,10,Map.of("roof_height",4)),"E_ROOF_GEOMETRY_INVALID");
        }
        for(String kind:List.of("juanpeng","saltbox","bellcast","butterfly"))
            gap(designed(kind,10,2,Map.of("roof_height",4,"ridge_axis","x")),"E_ROOF_GEOMETRY_INVALID");
        gap(designed("shed",1,10,Map.of("roof_height",4,"shed_rise_direction","east")),"E_ROOF_GEOMETRY_INVALID");
        gap(designed("gable",3,3,Map.of("roof_height",4,"double_eave",true)),"E_ROOF_GEOMETRY_INVALID");
        for(String kind:List.of("gable","hip","pyramid"))gap(designed(kind,10,10,Map.of("roof_height",1)),"E_ROOF_GEOMETRY_INVALID");
    }
    @Test void everyRoofKindRejectsUnknownProfilesAndSpecialtiesRejectUnimplementedWarps() throws Exception {
        Map<String,Object> matrix=new LinkedHashMap<>();
        for(var kind:RoofTypeKind.values()) {
            Map<String,String> row=new LinkedHashMap<>();for(String key:RoofGeometryContract.DESIGN_PARAMETERS)row.put(key,RoofGeometryContract.parameterSupport(kind,key).name());matrix.put(kind.name(),row);
            var r=designed(kind.name().toLowerCase(Locale.ROOT),20,20,Map.of("roof_slope_profile","future_wave"));gap(r,"E_ROOF_GEOMETRY_INVALID");
        }
        for(String kind:List.of("juanpeng","shed","saltbox","bellcast","barrel_vault","gambrel","mansard"))
            gap(designed(kind,20,20,Map.of("roof_slope_profile","curved")),"E_ROOF_PARAMETER_UNSUPPORTED");
        Path dir=Path.of("build/reports/roof-parameter-contract");Files.createDirectories(dir);Files.writeString(dir.resolve("capability-matrix.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(matrix));
    }
    @Test void apexMetadataIsNotTheHighestPlateauAndNeverAddsHeight() {
        for(int w:List.of(40,41))for(int height:List.of(2,6))for(String curve:List.of("linear","curved","gothic")) {
            var r=designed("pyramid",w,15,Map.of("roof_height",height,"roof_slope_profile",curve));
            var result=compile(plan(new Vec3i(0,0,0),body(w,15),r));var state=RoofCompositionAudit.lastFinalState();
            var surface=state.surfaces().stream().filter(s->s.roofId().equals("roof")).findFirst().orElseThrow();
            assertEquals(w*15,tops(result).size(),"voxelization must retain full roof projection coverage");
            Set<BlockPos> connected=new HashSet<>();
            for(var p:finalRoof(result,"roof"))if(GeneratedSurfaceCapture.occupied(p))connected.add(new BlockPos(p.dx(),p.dy(),p.dz()));
            Deque<BlockPos> frontier=new ArrayDeque<>();frontier.add(connected.iterator().next());connected.remove(frontier.peek());
            while(!frontier.isEmpty()) {var current=frontier.remove();for(var dir:net.minecraft.util.math.Direction.values()) {var next=current.offset(dir);if(connected.remove(next))frontier.add(next);}}
            assertTrue(connected.isEmpty(),"quantized roof stays connected without an extra spike");
            assertNotNull(surface.apex());assertEquals((w-1)/2.0,surface.apex().planX());assertEquals(7,surface.apex().planZ());
            assertEquals(w%2==1?1:2,surface.apex().centralCells().size());
            assertEquals(4+height-1,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            if(w==41&&height==6&&curve.equals("linear")) {
                assertTrue(finalRoof(result,"roof").stream().filter(p->p.dy()==9).count()>surface.apex().centralCells().size());
                CompositeRoofEvidence.write("PC04_pyramid_apex_plateau",result);
                compile(plan(new Vec3i(23,7,-11),body(w,15),r));
                var moved=RoofCompositionAudit.lastFinalState().surfaces().stream().filter(v->v.roofId().equals("roof")).findFirst().orElseThrow().apex();
                assertEquals(43,moved.planX());assertEquals(-4,moved.planZ());assertEquals(16,moved.designedPeakY());
                assertTrue(moved.centralCells().contains(MassBooleanComposition.pack3(43,16,-4)));
            }
        }
    }
    @Test void authoredShallowStairRoofIsNotRaisedToAJavaPitchDefault() {
        var r=designed("gable",12,10,Map.of("roof_height",3,"roof_block","minecraft:oak_stairs","prefer_stairs",true,"ridge_axis","x"));
        assertEquals(6,tops(compile(plan(new Vec3i(0,0,0),body(12,10),r))).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
    }
    @Test void modelRoofTypeAndHeightSurviveLegacyTowerProse() {
        var r=designed("gable",16,16,Map.of("roof_height",4,"overhang",0,"ridge_axis","z","roof_slope_profile","linear"));
        var source=plan(new Vec3i(0,0,0),body(16,16),r);
        var baseline=normalize(finalRoof(compile(source),"roof"),0,0,0);
        var hinted=LlmPlanTestFixtures.builder().allowCompilerSatellites(true).layout(source.layout()).components(source.components())
                .styleProfile("GOTHIC").distinguishingFeatures(List.of("clock tower with steep spire 尖顶")).build();
        assertEquals(baseline,normalize(finalRoof(compile(hinted),"roof"),0,0,0));
    }
    @Test void explicitGeometrySurvivesCultureAndNegatedFeatureHints() {
        var r=designed("hip",16,16,Map.of("roof_height",4,"overhang",0,"roof_slope_profile","linear"));
        var baseline=normalize(finalRoof(compile(plan(new Vec3i(0,0,0),body(16,16),r)),"roof"),0,0,0);
        var source=plan(new Vec3i(0,0,0),body(16,16),r);
        for(String style:List.of("CHINESE","THAI","GOTHIC","JAPANESE","MODERN","unknown_mixed_orbital")) {
            var varied=LlmPlanTestFixtures.builder().allowCompilerSatellites(true).layout(source.layout()).components(source.components()).styleProfile(style).build();
            assertEquals(baseline,normalize(finalRoof(compile(varied),"roof"),0,0,0),style);
        }
        for(String hint:List.of("no flying eaves","without flying_eaves","不要飞檐","no double eave","不要重檐")) {
            var changed=new Component("ROOF",r.slotId(),r.relativePosition(),r.dimensions(),List.of(hint),r.params());
            assertEquals(baseline,normalize(finalRoof(compile(plan(new Vec3i(0,0,0),body(16,16),changed)),"roof"),0,0,0));
        }
    }
}
