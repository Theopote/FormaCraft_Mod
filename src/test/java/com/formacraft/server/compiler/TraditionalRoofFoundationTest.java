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

class TraditionalRoofFoundationTest {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void capture() { AssemblyCompileDiagnostics.clear(); RoofCompositionAudit.clear(); RoofCompositionAudit.setCaptureFinalState(true); }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @Test void skyChecksActualOccupancyAndPerSpaceExceptionsForEveryWriter() {
        for (String writer : List.of("upperMass","ridgeDecoration","POSTPROCESS:DETAIL","foreignHost"))
            for (boolean allowed : List.of(false,true)) try(var scope=ProtectedVoidIndex.open()) {
                ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("sky","mass",ProtectedVoidIndex.Kind.ATRIUM,
                        ProtectedVoidIndex.Policy.PROTECT,Set.of(MassBooleanComposition.pack3(4,12,4)),Set.of(),
                        allowed?Set.of(writer):Set.of(),"","OPEN_TO_SKY"));
                long key=MassBooleanComposition.pack3(4,30,4);
                var own=new PatchSemanticIndex.Ownership(writer,"other",ProtectedVoidIndex.SemanticRole.GENERIC,ProtectedVoidIndex.WriteOp.PLACE);
                var patch=new BlockPatch(BlockPatch.PLACE,4,30,4,"minecraft:stone");
                var gap=FinalSpatialValidator.validate(List.of(patch),ProtectedVoidIndex.snapshot(),Map.of(key,own),Set.of(),Set.of());
                assertEquals(!allowed,gap.isPresent());
                if(!allowed) assertEquals("E_OPEN_SKY_CONFLICT",gap.orElseThrow().code());
                assertTrue(FinalSpatialValidator.validate(List.of(new BlockPatch(BlockPatch.PLACE,4,4,4,"minecraft:stone")),
                        ProtectedVoidIndex.snapshot()).isEmpty());
                assertTrue(FinalSpatialValidator.validate(List.of(patch,new BlockPatch(BlockPatch.REMOVE,4,30,4,"minecraft:air")),
                        ProtectedVoidIndex.snapshot()).isEmpty());
            }
    }
    @Test void finiteVolumeAndHostBoundRoleExceptionsStayDistinct() {
        try(var scope=ProtectedVoidIndex.open()) {
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("covered","mass",ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT,Set.of(MassBooleanComposition.pack3(4,12,4)),Set.of(),Set.of(),"","COVERED_ATRIUM"));
            assertTrue(FinalSpatialValidator.validate(List.of(new BlockPatch(BlockPatch.PLACE,4,30,4,"minecraft:stone")),ProtectedVoidIndex.snapshot()).isEmpty());
        }
        for(String host:List.of("mass","foreign")) try(var scope=ProtectedVoidIndex.open()) {
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("reserve","mass",ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.RESERVE,Set.of(MassBooleanComposition.pack3(4,12,4)),Set.of("COLUMN"),Set.of(),"","OPEN_TO_SKY"));
            long key=MassBooleanComposition.pack3(4,30,4);
            var own=new PatchSemanticIndex.Ownership("column",host,ProtectedVoidIndex.SemanticRole.COLUMN,ProtectedVoidIndex.WriteOp.PLACE);
            assertEquals(!host.equals("mass"),FinalSpatialValidator.validate(List.of(new BlockPatch(BlockPatch.PLACE,4,30,4,"minecraft:stone")),
                    ProtectedVoidIndex.snapshot(),Map.of(key,own),Set.of(),Set.of()).isPresent());
        }
    }
    @Test void fullCompilerRejectsForeignMassAboveFiniteProtectedVolume() {
        var body=mass(false);
        body.params().put("protected_spaces",List.of(Map.of("id","sky","kind","ATRIUM","policy","PROTECT",
                "sky_policy","OPEN_TO_SKY","coord_space","host_local","box",Map.of("x",7,"y",12,"z",7,"w",2,"h",3,"d",2))));
        var bridge=mass(false);bridge.params().put("component_id","foreign");bridge.params().put("floating",true);
        bridge=new Component("MASS_MAIN","main",new Vec3i(4,30,4),new Dimensions(2,2,3),List.of(),bridge.params());
        var result=ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),body,bridge),BlockPos.ORIGIN,null,null,false);
        assertTrue(result.isEmpty(),"the actual centered upper mass must be refused above the skywell");
        assertEquals("E_OPEN_SKY_CONFLICT",AssemblyCompileDiagnostics.get().code());
    }
    @Test void protectionTransformsRejectOverflowAndKeepExplicitExceptions() {
        var protection=new RoofHostBinding.Protection(Map.of(MassBooleanComposition.pack2(0,0),(1<<20)-1),Set.of());
        for(int dy:List.of(1,Integer.MAX_VALUE)) assertThrows(IllegalArgumentException.class,()->protection.translated(0,dy,0));
        var volume=new RoofHostBinding.Protection(Map.of(),Set.of(MassBooleanComposition.pack3(1,2,3)));
        assertThrows(IllegalArgumentException.class,()->volume.translated(Integer.MAX_VALUE,0,0));
        try(var scope=ProtectedVoidIndex.open()) {
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("sky","mass",ProtectedVoidIndex.Kind.ATRIUM,ProtectedVoidIndex.Policy.PROTECT,
                    Set.of(MassBooleanComposition.pack3(4,12,4)),Set.of(),Set.of("roof"),"","OPEN_TO_SKY"));
            var p=RoofHostBinding.protection(roof("flat",0),ProtectedVoidIndex.snapshot(),new Vec3i(0,0,0));
            assertFalse(p.denies(4,12,4));assertFalse(p.denies(4,30,4));
            assertThrows(IllegalArgumentException.class,()->RoofHostBinding.protection(roof("flat",0),ProtectedVoidIndex.snapshot(),new Vec3i(Integer.MIN_VALUE,0,0)));
        }
    }
    @Test void thicknessAliasKeepsAuthoredSourceAndTechnicalDefaultDoesNotOptIn() {
        for(String source:List.of("USER_EXPLICIT","AI_PLANNED","TECHNICAL_DEFAULT")) {
            var p=new HashMap<String,Object>(Map.of("thickness",2,"roof_thickness",1,"design_sources",Map.of("thickness",source,"roof_thickness","TECHNICAL_DEFAULT")));
            var fixed=RoofGeometryContract.canonicalThicknessParams(p);
            assertEquals(!source.equals("TECHNICAL_DEFAULT"),RoofGeometryContract.hasAuthoredThickness(fixed));
            if(!source.equals("TECHNICAL_DEFAULT")) {
                assertEquals(2,fixed.get("roof_thickness"));assertEquals(source,((Map<?,?>)fixed.get("design_sources")).get("roof_thickness"));
            }
            assertEquals(1,p.get("roof_thickness"),"format repair must not mutate the authored input map");
        }
        var r=roof("hip",1);r.params().put("roof_height",3);r.params().put("thickness",2);
        r.params().put("design_sources",Map.of("thickness","USER_EXPLICIT","roof_height","AI_PLANNED"));
        var rows=finalRoof(compile(plan(new Vec3i(0,0,0),mass(true),r)),"roof");
        Map<Long,Set<Integer>> columns=new HashMap<>();for(var p:rows) columns.computeIfAbsent(MassBooleanComposition.pack2(p.dx(),p.dz()),k->new HashSet<>()).add(p.dy());
        assertTrue(columns.values().stream().allMatch(ys->ys.size()==2));
    }
    @Test void flatAndMultilayerThicknessFailExplicitlyInsteadOfBeingIgnoredOrFlattened() {
        for(String type:List.of("flat","gable","xieshan")) {
            var r=roof(type,1);r.params().put("thickness",2);
            if(!type.equals("flat"))r.params().put("double_eave",true);
            var result=ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),mass(false),r),BlockPos.ORIGIN,null,null,false);
            assertTrue(result.isEmpty());assertEquals("E_ROOF_THICKNESS_UNSUPPORTED",AssemblyCompileDiagnostics.get().code());
        }
        var one=roof("flat",1);one.params().put("roof_thickness",1);
        assertEquals(4,finalRoof(compile(plan(new Vec3i(0,0,0),mass(false),one)),"roof").stream().mapToInt(BlockPatch::dy).max().orElseThrow());
    }
    @Test void traditionalProductionBaselines() {
        for(String type:List.of("yingshan","xuanshan","wudian","xieshan","pyramid","hexagon","juanpeng","double_eave")) {
            var body=mass(false);var r=roof(type,1);
            if(type.equals("pyramid"))r.params().put("roof_type","pyramid");
            if(type.equals("hexagon")) { body.params().put("shape","hexagon");r.params().put("shape","hexagon");r.params().put("roof_type","pyramid"); }
            if(type.equals("double_eave")) {r.params().put("roof_type","xieshan");r.params().put("double_eave",true);r.params().put("roof_height",6);}
            if(type.equals("juanpeng"))r.params().remove("roof_slope_profile");
            int w=type.equals("hexagon")?17:type.equals("xieshan")?20:16;
            int d=type.equals("hexagon")?15:type.equals("wudian")?20:16;
            body=new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(w,d,5),List.of(),body.params());
            r=new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(w,d,type.equals("double_eave")?6:4),List.of(),r.params());
            String id=switch(type){case "yingshan"->"TR01_yingshan";case "xuanshan"->"TR01_xuanshan";case "wudian"->"TR02_wudian";case "xieshan"->"TR03_xieshan";case "pyramid"->"TR04_pyramid";case "hexagon"->"TR05_hexagon";case "juanpeng"->"TR06_juanpeng";default->"TR07_double_eave";};
            var result=compile(plan(new Vec3i(0,0,0),body,r));
            var owned=finalRoof(result,"roof");assertFalse(owned.isEmpty(),type);
            assertEquals(type.equals("double_eave")?9:7,owned.stream().mapToInt(BlockPatch::dy).max().orElseThrow(),type+" authored peak");
            Map<Long,Integer> tops=new HashMap<>();
            for(var p:owned) tops.merge(MassBooleanComposition.pack2(p.dx(),p.dz()),p.dy(),Math::max);
            int minX=owned.stream().mapToInt(BlockPatch::dx).min().orElseThrow(),maxX=owned.stream().mapToInt(BlockPatch::dx).max().orElseThrow();
            int minZ=owned.stream().mapToInt(BlockPatch::dz).min().orElseThrow(),maxZ=owned.stream().mapToInt(BlockPatch::dz).max().orElseThrow();
            for(var p:owned) {
                assertEquals(tops.get(MassBooleanComposition.pack2(p.dx(),p.dz())),tops.get(MassBooleanComposition.pack2(minX+maxX-p.dx(),p.dz())),type+" X symmetry");
                assertEquals(tops.get(MassBooleanComposition.pack2(p.dx(),p.dz())),tops.get(MassBooleanComposition.pack2(p.dx(),minZ+maxZ-p.dz())),type+" Z symmetry");
            }
            if(!type.equals("yingshan")) {
                assertEquals(-1,minX,type+" actual X overhang");assertEquals(w,maxX,type+" actual X extent");
                assertEquals(-1,minZ,type+" actual Z overhang");assertEquals(d,maxZ,type+" actual Z extent");
            }
            int peak=owned.stream().mapToInt(BlockPatch::dy).max().orElseThrow();
            Set<Long> ridge=new HashSet<>();for(var p:owned)if(p.dy()==peak)ridge.add(MassBooleanComposition.pack2(p.dx(),p.dz()));
            Set<Long> visited=new HashSet<>();Deque<Long> queue=new ArrayDeque<>();long first=ridge.iterator().next();queue.add(first);visited.add(first);
            while(!queue.isEmpty()) {
                long key=queue.removeFirst();int x=MassBooleanComposition.unpackX(key),z=MassBooleanComposition.unpackZ(key);
                for(int[] delta:List.of(new int[]{1,0},new int[]{-1,0},new int[]{0,1},new int[]{0,-1})) {
                    long next=MassBooleanComposition.pack2(x+delta[0],z+delta[1]);if(ridge.contains(next)&&visited.add(next))queue.addLast(next);
                }
            }
            assertEquals(ridge.size(),visited.size(),type+" highest occupied ridge/apex layer is connected");
            if(type.equals("yingshan")) assertTrue(minX==0&&maxX==15||minZ==0&&maxZ==15,"hard gable ends stay flush");
            if(type.equals("xuanshan")) { assertEquals(-1,minX);assertEquals(-1,minZ);assertEquals(16,maxX);assertEquals(16,maxZ); }
            CompositeRoofEvidence.write(id,result);
            assertTrue(owned.stream().allMatch(p->p.targetBlock()!=null&&!p.targetBlock().isBlank()));
            var moved=compile(plan(new Vec3i(30,9,-40),body,r));
            assertEquals(normalize(owned,0,0,0),normalize(finalRoof(moved,"roof"),30,9,-40),type);
        }
    }
    @Test void rectangularPyramidConvergesAtCenterForOddAndEvenSpans() {
        for(int w:List.of(18,19)) {
            int d=w-8;
            var body=mass(false);body=new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(w,d,5),List.of(),body.params());
            var r=roof("pyramid",0);r.params().put("roof_height",6);
            r=new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(w,d,6),List.of(),r.params());
            var result=compile(plan(new Vec3i(0,0,0),body,r));var cells=finalRoof(result,"roof");
            var apex=cells.stream().filter(p->p.dy()==9).toList();assertFalse(apex.isEmpty());
            assertTrue(apex.stream().allMatch(p->Math.abs(p.dx()-(w-1)/2.0)<=.5&&Math.abs(p.dz()-(d-1)/2.0)<=.5),"pyramid must not acquire HIP's elongated ridge");
            if(w==19)CompositeRoofEvidence.write("TR04_rectangular_pyramid",result);
        }
    }
    @Test void explicitZeroOverhangAndSmallXieshanPreserveDesignOrReportGap() {
        for(String type:List.of("xuanshan","xieshan","wudian")) {
            var r=roof(type,0);
            var result=compile(plan(new Vec3i(0,0,0),mass(false),r));
            assertTrue(finalRoof(result,"roof").stream().allMatch(p->p.dx()>=0&&p.dx()<16&&p.dz()>=0&&p.dz()<16),type);
        }
        var r=roof("xieshan",0);r.params().put("roof_height",1);
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),mass(false),r),BlockPos.ORIGIN,null,null,false).isEmpty());
        assertEquals("E_ROOF_GEOMETRY_INVALID",AssemblyCompileDiagnostics.get().code());
    }
    @Test void authoredXieshanAxisAndLongAxisAliasDriveActualRidge() {
        assertTrue(com.formacraft.common.generation.component.impl.RoofGenerator.resolveGableAlongDepth(Map.of("ridge_axis","long"),12,20));
        assertFalse(com.formacraft.common.generation.component.impl.RoofGenerator.resolveGableAlongDepth(Map.of("ridge_axis","long"),20,12));
        for(String axis:List.of("x","z")) {
            var body=mass(false);body=new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(20,16,5),List.of(),body.params());
            var r=roof("xieshan",0);r.params().put("ridge_axis",axis);
            r=new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(20,16,4),List.of(),r.params());
            var cells=finalRoof(compile(plan(new Vec3i(0,0,0),body,r)),"roof");
            var peaks=cells.stream().filter(p->p.dy()==7).toList();assertFalse(peaks.isEmpty());
            int sx=peaks.stream().mapToInt(BlockPatch::dx).max().orElseThrow()-peaks.stream().mapToInt(BlockPatch::dx).min().orElseThrow();
            int sz=peaks.stream().mapToInt(BlockPatch::dz).max().orElseThrow()-peaks.stream().mapToInt(BlockPatch::dz).min().orElseThrow();
            assertEquals(axis.equals("x"),sx>sz,"actual ridge follows authored axis");
        }
    }
    @Test void plannedPavilionOverhangWinsFlyingEaveHintsInFinalOccupancy() throws Exception {
        var plan=com.formacraft.common.llm.parser.LlmPlanParser.parse(java.nio.file.Files.readString(
                java.nio.file.Path.of("src/test/resources/phase2/samples/east_asian_pavilion/plan.json")));
        assertFalse(compile(plan).isEmpty());
        var state=RoofCompositionAudit.lastFinalState();
        var json=com.google.gson.JsonParser.parseString(state.executedInput()).getAsJsonObject();
        var gson=new com.google.gson.Gson();int checked=0;
        for(var raw:json.getAsJsonArray("components")) {
            var c=gson.fromJson(raw,Component.class);if(!c.componentType().startsWith("ROOF"))continue;
            var origin=com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveLegacyCornerOrigin(c);
            var slot=json.getAsJsonObject("slots").get(c.slotId());
            var anchor=slot==null?new Vec3i(0,0,0):gson.fromJson(slot,Slot.class).anchor();
            int overhang=ComponentParamParsers.intParam(c.params(),ComponentParamParsers.keysFor("overhang"));
            assertEquals(1,overhang);String writer=ComponentPlanTypes.paramIdentity(c);int cells=0;
            for(var e:state.ownership().entrySet()) {
                if(!writer.equals(e.getValue().writerId())||!state.writerTypes().getOrDefault(e.getKey(),"").startsWith("ROOF"))continue;
                int x=MassBooleanComposition.unpack3X(e.getKey()),z=MassBooleanComposition.unpack3Z(e.getKey());
                assertTrue(x>=origin.x()+anchor.x()-overhang&&x<origin.x()+anchor.x()+c.dimensions().width()+overhang,"style may not widen authored X eave");
                assertTrue(z>=origin.z()+anchor.z()-overhang&&z<origin.z()+anchor.z()+c.dimensions().depth()+overhang,"style may not widen authored Z eave");cells++;
            }
            assertTrue(cells>0);checked++;
        }
        assertEquals(2,checked);
    }
    @Test void retainedTowerMaskCompositionCompilesWithoutChangingRecordedPlan() throws Exception {
        var plan=com.formacraft.common.llm.dto.TransitionalSatellitePlans.ensureAllowIfAbsent(
                com.formacraft.common.llm.parser.LlmPlanParser.parse(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "python_backend/tests/fixtures/complex_build_retest/oct18_evening_4.normalized.json"))));
        assertTrue(compile(plan).size()>1000,"existing masked four-plane roof remains executable; no native polygon claim");
    }
    @Test void unknownCurveAndUnsupportedTierAreGapsAndExplicitSingleTierWins() {
        for(var addition:List.of(Map.of("roof_slope_profile","not_curved"),Map.of("eave_tiers",3),Map.of("corner_lift",2),Map.of("roof_curve",0.7))) {
            var r=roof("gable",0);r.params().putAll(addition);
            assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),mass(false),r),BlockPos.ORIGIN,null,null,false).isEmpty());
            assertEquals(addition.containsKey("corner_lift")||addition.containsKey("roof_curve")?"E_ROOF_PARAMETER_UNSUPPORTED":"E_ROOF_GEOMETRY_INVALID",AssemblyCompileDiagnostics.get().code());
        }
        var r=roof("gable",0);r.params().put("double_eave",false);
        var single=finalRoof(compile(plan(new Vec3i(0,0,0),mass(false),r)),"roof");
        var hinted=new Component("ROOF",r.slotId(),r.relativePosition(),r.dimensions(),List.of("double_eave"),r.params());
        assertEquals(normalize(single,0,0,0),normalize(finalRoof(compile(plan(new Vec3i(0,0,0),mass(false),hinted)),"roof"),0,0,0));
    }
}
