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

class RoofSurfaceEntryB0Test {
    @BeforeAll static void boot(){MinecraftRegistryTestBootstrap.initialize();}
    @BeforeEach void setup(){AssemblyCompileDiagnostics.clear();RoofCompositionAudit.clear();RoofCompositionAudit.setCaptureFinalState(true);}
    @AfterEach void release(){RoofCompositionAudit.setCaptureFinalState(false);}
    static Component body(int w,int d,Map<String,?> extra) {
        var p=new HashMap<String,Object>(mass(false).params());p.putAll(extra);
        return new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(w,d,5),List.of(),p);
    }
    static Component designed(String type,int w,int d,Map<String,?> extra,List<String> features) {
        var p=new HashMap<String,Object>(roof(type,0).params());p.remove("roof_height");
        p.put("roof_block","minecraft:stone_bricks");p.putAll(extra);
        return new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(w,d,8),features,p);
    }
    static Map<Long,Integer> tops(List<BlockPatch> result) {
        Map<Long,Integer> h=new HashMap<>();for(var p:finalRoof(result,"roof"))if(GeneratedSurfaceCapture.occupied(p))
            h.merge(MassBooleanComposition.pack2(p.dx(),p.dz()),p.dy(),Math::max);return h;
    }
    static CapabilityGap rejected(Component mass,Component roof,String code) {
        var input=plan(new Vec3i(0,0,0),mass,roof);var gson=new com.google.gson.Gson();String raw=gson.toJson(input);
        assertTrue(ComponentPlanCompiler.compile(input,BlockPos.ORIGIN,null,null,false).isEmpty());
        var gap=AssemblyCompileDiagnostics.get();assertNotNull(gap);assertEquals(code,gap.code(),()->gap.toString());
        assertEquals(raw,gson.toJson(input));return gap;
    }
    @Test void scalarPitchUsesActualDomainNotPresenceOfShapeFields() {
        var full=new ArrayList<Long>();for(int x=0;x<20;x++)for(int z=0;z<10;z++)full.add(MassBooleanComposition.pack2(x,z));
        for(var fields:List.of(Map.of("plan_pattern","none"),Map.of("roof_region_mask",full),Map.of("shape","rectangle"))) {
            var p=new HashMap<String,Object>(fields);p.put("roof_pitch_degrees",45);p.put("ridge_axis","z");
            var result=compile(plan(new Vec3i(0,0,0),body(20,10,Map.of()),designed("gable",20,10,p,List.of())));
            assertEquals(13,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        }
        for(var fields:List.of(Map.of("shape","octagon"),Map.of("shape","circle"),Map.of("shape","rounded_rect","corner_radius",4),
                Map.of("plan_type","l-shape","l_cut",6),Map.of("plan_type","ring","courtyard_ratio",0.4),Map.of("footprint_pattern","corner","l_cut",6))) {
            var p=new HashMap<String,Object>(fields);p.put("roof_pitch_degrees",45);
            var gap=rejected(body(20,20,fields),designed("gable",20,20,p,List.of()),"E_ROOF_PARAMETER_UNSUPPORTED");
            assertEquals("components[].params.roof_pitch_degrees",gap.path());assertEquals("roof",gap.details().get("component_id"));
            assertFalse(((Map<?,?>)gap.details().get("original_parameters")).containsKey("roof_region_mask"),"retain pre-bind design params, not injected runtime masks");
        }
        full.remove(0);
        rejected(body(20,10,Map.of()),designed("gable",20,10,Map.of("roof_region_mask",full,"roof_pitch_degrees",45),List.of()),"E_ROOF_PARAMETER_UNSUPPORTED");
    }
    @Test void lHipProfilesExecuteThroughProductionWithFullCoverageAndTranslation() {
        for(int w:List.of(21,22))for(int hang:List.of(0,1,2)) {
            Map<String,Object> shape=Map.of("plan_type","l_shape","l_cut",6,"l_corner","NE");
            Map<String,Map<Long,Integer>> profiles=new HashMap<>();
            for(String profile:List.of("linear","curved","gothic")) {
                var p=new HashMap<String,Object>(shape);p.putAll(Map.of("roof_height",6,"roof_slope_profile",profile,"overhang",hang));
                var r=designed("hip",w,16,p,List.of());
                var result=compile(plan(new Vec3i(0,0,0),body(w,16,shape),r));var h=tops(result);profiles.put(profile,h);
                assertEquals(9,h.values().stream().mapToInt(Integer::intValue).max().orElseThrow());
                var mask=ResolvedFootprint.resolve(r,w,16);
                assertEquals(6,mask.patternSize(),"verify the authored asymmetric L cut reaches the native footprint resolver");
                for(int x=0;x<w;x++)for(int z=0;z<16;z++)if(mask.contains(x,z))assertTrue(h.containsKey(MassBooleanComposition.pack2(x,z)),x+","+z);
                Set<BlockPos> voxels=new HashSet<>();
                for(var patch:finalRoof(result,"roof")) {
                    assertTrue(patch.targetBlock().startsWith("minecraft:stone_brick"),patch.targetBlock());
                    if(GeneratedSurfaceCapture.occupied(patch))voxels.add(new BlockPos(patch.dx(),patch.dy(),patch.dz()));
                }
                Set<BlockPos> remaining=new HashSet<>(voxels);var queue=new ArrayDeque<BlockPos>();queue.add(remaining.iterator().next());remaining.remove(queue.peek());
                while(!queue.isEmpty()){var q=queue.remove();for(var dir:net.minecraft.util.math.Direction.values()){var n=q.offset(dir);if(remaining.remove(n))queue.add(n);}}
                assertTrue(remaining.isEmpty(),"L valley and slope skins must form one six-neighbor connected surface");
                if(w==22&&hang==1&&profile.equals("curved"))CompositeRoofEvidence.write("BG01_lhip_curved",result);
                var shifted=compile(plan(new Vec3i(23,7,-11),body(w,16,shape),r));
                var translated=tops(shifted);for(var e:h.entrySet())assertEquals(e.getValue()+7,translated.get(MassBooleanComposition.pack2(MassBooleanComposition.unpackX(e.getKey())+23,MassBooleanComposition.unpackZ(e.getKey())-11)));
                assertEquals(normalize(finalRoof(result,"roof"),0,0,0),normalize(finalRoof(shifted,"roof"),23,7,-11),"translation preserves every final BlockState, not only elevations");
            }
            assertNotEquals(profiles.get("linear"),profiles.get("curved"));assertNotEquals(profiles.get("linear"),profiles.get("gothic"));
        }
    }
    @Test void effectiveLegacyLayersAreResolvedBeforePitchAndThickness() {
        rejected(body(20,14,Map.of()),designed("gable",20,14,Map.of("roof_pitch_degrees",45),List.of("double_eave")),"E_ROOF_PARAMETER_UNSUPPORTED");
        rejected(body(20,14,Map.of()),designed("gable",20,14,Map.of("roof_thickness",2,"roof_height",8),List.of("double_eave")),"E_ROOF_THICKNESS_UNSUPPORTED");
        for(var fields:List.of(Map.of("double_eave",false),Map.of("eave_tiers",1))) {
            var p=new HashMap<String,Object>(fields);p.put("roof_pitch_degrees",45);p.put("ridge_axis","z");
            var result=compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),designed("gable",20,14,p,List.of("double_eave"))));
            assertEquals(13,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
            if(fields.containsKey("double_eave"))CompositeRoofEvidence.write("BG02_explicit_single_layer",result);
        }
        var legacy=designed("gable",20,14,Map.of("roof_height",8),List.of("double_eave"));
        var explicit=designed("gable",20,14,Map.of("roof_height",8,"eave_tiers",2),List.of());
        assertEquals(tops(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),explicit))),tops(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),legacy))));
    }
    @Test void crossFieldDefaultsYieldAndConflictingDesignsRemainErrors() {
        for(String source:List.of("USER_EXPLICIT","AI_PLANNED")) {
            var r=designed("gable",20,14,Map.of("double_eave",false,"eave_tiers",2,"roof_pitch_degrees",45,
                    "design_sources",Map.of("double_eave",source,"eave_tiers","TECHNICAL_DEFAULT")),List.of());
            assertFalse(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),r)).isEmpty());
            rejected(body(20,14,Map.of()),designed("gable",20,14,Map.of("double_eave",false,"eave_tiers",2,
                    "design_sources",Map.of("double_eave",source,"eave_tiers",source)),List.of()),"E_ROOF_GEOMETRY_CONFLICT");
        }
        var synonym=designed("hip",20,14,Map.of("roofType","庑殿","roof_height",6),List.of());
        var result=compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),synonym));CompositeRoofEvidence.write("BG03_roof_type_synonyms",result);
        for(var pair:List.of(List.of("gable","gabled"),List.of("硬山","yingshan"),List.of("xieshan","irimoya"),List.of("double_gable","双坡")))
            assertFalse(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),designed(pair.get(0),20,14,Map.of("roofType",pair.get(1),"roof_height",6),List.of()))).isEmpty());
        rejected(body(20,14,Map.of()),designed("gable",20,14,Map.of("roofType","yingshan","roof_height",6),List.of()),"E_ROOF_GEOMETRY_CONFLICT");
    }
    @Test void inheritedSourcesCannotBeDefeatedByLocalTechnicalDefaults() {
        var anonymous=new Component("MASS_MAIN",null,new Vec3i(0,0,0),new Dimensions(9,9,8),List.of("hollow"),
                Map.of("anchor_mode","min_corner","hollow",true,"wall_block","minecraft:stone_bricks","suppress_windows",true,"suppress_doors",true));
        assertFalse(compile(LlmPlanTestFixtures.builder().allowCompilerSatellites(true).components(List.of(anonymous)).build()).isEmpty(),"an anonymous inferred roof must not inherit internal synthetic none as design");
        var host=body(20,14,Map.of("roof_type","hip","roof_height",6,"overhang",0,"design_sources",Map.of("roof_type","USER_EXPLICIT","roof_height","USER_EXPLICIT","overhang","USER_EXPLICIT")));
        var r=designed("gable",20,14,Map.of("roof_height",3,"overhang",0,"design_sources",Map.of("roof_type","TECHNICAL_DEFAULT","roof_height","TECHNICAL_DEFAULT","overhang","TECHNICAL_DEFAULT")),List.of());
        var authored=plan(new Vec3i(0,0,0),host,r);
        var aligned=ComponentSatelliteAligner.alignRoofToMass(r,host,authored);
        assertNotNull(aligned);assertEquals("hip",aligned.params().get("roof_type"));assertEquals(6,aligned.params().get("roof_height"));
        var result=compile(authored);assertEquals(9,tops(result).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        CompositeRoofEvidence.write("BG04_inherited_authority",result);
        var local=designed("gable",20,14,Map.of("roof_height",5,"design_sources",Map.of("roof_type","USER_EXPLICIT","roof_height","USER_EXPLICIT")),List.of());
        var specialized=ComponentSatelliteAligner.alignRoofToMass(local,host,plan(new Vec3i(0,0,0),host,local));
        assertEquals("gable",specialized.params().get("roof_type"));assertEquals(5,specialized.params().get("roof_height"));
    }
    @Test void authoredHeightDisablesAnInapplicableTechnicalPitchCompanion() {
        var r=designed("juanpeng",20,14,Map.of("roof_height",6,"roof_pitch_degrees",45,
                "design_sources",Map.of("roof_height","USER_EXPLICIT","roof_pitch_degrees","TECHNICAL_DEFAULT")),List.of());
        assertEquals(9,tops(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),r))).values().stream().mapToInt(Integer::intValue).max().orElseThrow());
    }
    @Test void structuredParametersDominateLegacyProseWithoutNewLanguageRules() {
        var fields=Map.<String,Object>of("double_eave",false,"roof_slope_profile","linear","overhang",0,"roof_height",6,"ridge_axis","z");
        var expected=tops(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),designed("gable",20,14,fields,List.of()))));
        for(String feature:List.of("no decorative flying eaves","not a double eave roof","不采用重檐","无需飞檐","不需要飞檐","double_eave","flying_eaves","unknown_mixed_culture"))
            assertEquals(expected,tops(compile(plan(new Vec3i(0,0,0),body(20,14,Map.of()),designed("gable",20,14,fields,List.of(feature))))),feature);
    }
    @Test void diagnosticsRetainIdentityOriginalSourcesAndSpecificPathsAcrossJson() throws Exception {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        for(var fields:List.of(Map.of("roof_height",1),Map.of("roof_height",4,"roof_pitch_degrees",45,"ridge_axis","z"),Map.of("corner_lift",2))) {
            var r=designed("gable",20,14,fields,List.of());r.params().put("design_sources",Map.of("roof_type","USER_EXPLICIT"));
            var input=plan(new Vec3i(0,0,0),body(20,14,Map.of()),r);
            assertTrue(ComponentPlanCompiler.compile(input,BlockPos.ORIGIN,null,null,false).isEmpty());
            var gap=AssemblyCompileDiagnostics.get();assertNotNull(gap);assertTrue(gap.code().startsWith("E_ROOF_"));
            var restored=mapper.readValue(mapper.writeValueAsString(gap),CapabilityGap.class);
            assertEquals(gap.code(),restored.code());assertEquals(gap.path(),restored.path());
            assertEquals("roof",restored.details().get("component_id"));assertEquals("mass",restored.details().get("host_id"));
            assertNotNull(restored.details().get("original_parameters"));assertNotNull(restored.details().get("design_sources"));
            assertNotNull(restored.details().get("parameter_support"));assertFalse(restored.suggestions().isEmpty());
            assertFalse(FlatRoofRepairGuard.canRequest(input,restored),"existing flat-roof automatic loop does not handle these errors; do not claim an online repair");
        }
    }
}
