package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;

class CompositeRoofBFinalTest {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void capture() {
        com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); CourtyardRoofAudit.setEnabled(true); }

    @Test void finiteVolumeAndUpwardChannelNeverProjectDown() {
        for (String policy : List.of("OPEN_TO_SKY","COVERED_ATRIUM")) try (var scope=ProtectedVoidIndex.open()) {
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("upper","mass",ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT,Set.of(MassBooleanComposition.pack3(4,12,4),
                    MassBooleanComposition.pack3(4,20,4)),Set.of(),Set.of(),"",policy));
            var protection=RoofHostBinding.protection(roof("flat",1),ProtectedVoidIndex.snapshot(),new Vec3i(0,0,0));
            assertFalse(protection.denies(4,4,4));
            assertTrue(protection.denies(4,12,4));
            assertEquals(policy.equals("OPEN_TO_SKY"),protection.denies(4,25,4));
            assertFalse(protection.denies(5,12,4));
        }
    }

    @Test void actualDiagonalEavesUseXYZAndBudgetFailsClosed() {
        CourtyardRoofAudit.clear();
        var region=new RoofExposedSurface.Region("mass",4,Set.of(MassBooleanComposition.pack2(3,3)),
                Set.of(),Set.of(),RoofExposedSurface.DesignUse.UNASSIGNED,Set.of(),"bound");
        var foreign=mass(false);foreign.params().put("component_id","foreign");
        foreign=new Component("MASS_MAIN","main",new Vec3i(4,10,4),new Dimensions(3,3,3),List.of(),foreign.params());
        var lower=new BlockPatch(BlockPatch.PLACE,4,4,4,"minecraft:stone");
        var colliding=new BlockPatch(BlockPatch.PLACE,4,10,4,"minecraft:stone");
        var candidates=new ArrayList<>(List.of(lower,colliding));
        assertTrue(RoofFoundationEmitSupport.constrainActualEaves(roof("hip",1),region,candidates,List.of(foreign),Map.of()).isEmpty());
        assertEquals(List.of(lower),candidates,"same XZ below foreign host is legal; diagonal actual collision is removed");
        var tooMany=Collections.nCopies(2_000_001,lower);
        var gap=RoofFoundationEmitSupport.constrainActualEaves(roof("hip",1),region,tooMany,List.of(foreign),Map.of());
        assertEquals("E_ROOF_EAVE_BUDGET",gap.orElseThrow().code());
    }

    @Test void productionRoofBelowUpperProtectedSkyStaysIntact() {
        var mass=mass(false);
        mass.params().put("protected_spaces",List.of(Map.of("id","upper","kind","ATRIUM",
                "policy","PROTECT","sky_policy","OPEN_TO_SKY","coord_space","host_local",
                "box",Map.of("x",4,"y",12,"z",4,"w",2,"h",9,"d",2))));
        var roof=roof("flat",1); roof.params().put("roof_height",1);
        var result=compile(plan(new Vec3i(0,0,0),mass,roof));
        assertTrue(finalRoof(result,"roof").stream().anyMatch(p -> p.dx()==4 && p.dy()==4 && p.dz()==4));
    }

    @Test void unboundExplicitOpeningUsesBothRealCoverageValidators() {
        var roof=roof("flat",0); var pos=new BlockPos(4,4,4);
        Map<String,Set<BlockPos>> openings=new HashMap<>();
        ComponentEmitPass.applyCourtyardEaveGate(roof,new ArrayList<>(),BlockPos.ORIGIN,null,
                Set.of(MassBooleanComposition.pack2(4,4)),Integer.MIN_VALUE,new HashSet<>(),openings);
        var coverage=new HashSet<BlockPos>();
        var patches=new ArrayList<BlockPatch>();
        for(int x=0;x<16;x++) for(int z=0;z<16;z++) {
            var p=new BlockPos(x,4,z); coverage.add(p);
            if(!p.equals(pos)) patches.add(new BlockPatch(BlockPatch.PLACE,x,4,z,"minecraft:stone"));
        }
        var r=new FlatRoofCoverageValidator.Roof("roof",coverage,coverage,"mass","mass");
        assertTrue(FlatRoofCoverageValidator.check(List.of(r),patches,Set.of(),openings).isEmpty());
        var body=new com.formacraft.common.compiler.semantic.SemanticComponent("MASS_MAIN",null,mass(false));
        assertTrue(FlatRoofCoverageValidator.checkHost(body,List.of(r),BlockPos.ORIGIN,patches,Set.of(),openings).isEmpty());
        assertTrue(FlatRoofCoverageValidator.check(List.of(new FlatRoofCoverageValidator.Roof(
                "other",coverage,coverage,"mass","mass")),patches,Set.of(),openings).isPresent());
        patches.removeIf(p -> p.dx()==3 && p.dz()==3);
        assertTrue(FlatRoofCoverageValidator.check(List.of(r),patches,Set.of(),openings).isPresent());
    }

    @Test void finalOwnerCannotBeInferredFromEqualHistoricalState() {
        var a=roof("flat",0);a.params().put("component_id","A");
        var b=roof("flat",0);b.params().put("component_id","B"); b.params().put("allow_patch_overwrite",true);
        var p=new BlockPatch(BlockPatch.PLACE,2,4,2,"minecraft:stone");
        var idx=new PatchOccupancyIndex();idx.commit(a,List.of(p));idx.commit(b,List.of(p));
        var key=MassBooleanComposition.pack3(2,4,2);
        var owner=idx.toOwnershipMap().get(key);
        RoofCompositionAudit.recordAcceptedOwnership("stale",key,p.targetBlock());
        RoofCompositionAudit.publishFinalState(new RoofCompositionAudit.FinalState(idx.toOwnershipMap(),
                Map.of(key,p.targetBlock()),Map.of(key,"ROOF"),"{}",Map.of(),
                ProtectedVoidIndex.Snapshot.empty(),List.of()));
        CompositeRoofEvidence.write("FB_owner_same_state",List.of(p));
        assertNotEquals("stale",owner.writerId());
    }

    @Test void translationAndAuditAreIndependentVariables() {
        var baseline=compile(plan(new Vec3i(0,0,0),mass(true),roof("hip",1)));
        for(boolean audit : List.of(true,false)) for(Vec3i shift : List.of(new Vec3i(0,0,0),new Vec3i(30,9,-40),new Vec3i(-30,-7,40))) {
            CourtyardRoofAudit.setEnabled(audit);
            var moved=compile(plan(shift,mass(true),roof("hip",1)));
            assertEquals(normalize(finalRoof(baseline,"roof"),0,0,0),normalize(finalRoof(moved,"roof"),shift.x(),shift.y(),shift.z()));
        }
    }

    @Test void fb01CourtyardWithLowerWing() {
        var courtyard=mass(true);
        courtyard=new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(16,16,9),List.of(),courtyard.params());
        var mainRoof=roof("hip",1);
        mainRoof=new Component("ROOF","main",new Vec3i(0,8,0),mainRoof.dimensions(),List.of(),mainRoof.params());
        var wing=mass(false); wing.params().put("component_id","wing");
        wing=new Component("MASS_MAIN","main",new Vec3i(16,0,4),new Dimensions(8,8,5),List.of(),wing.params());
        var low=roof("gable",1);low.params().put("component_id","wingRoof");low.params().put("host_id","wing");
        low.params().put("roof_junction_intent","wall_abutment");
        low=new Component("ROOF","main",new Vec3i(16,4,4),new Dimensions(8,8,4),List.of(),low.params());
        var result=compile(plan(new Vec3i(0,0,0),courtyard,wing,mainRoof,low));
        CompositeRoofEvidence.write("FB01_courtyard_lower_wing",result);
        assertFalse(finalRoof(result,"roof").isEmpty()); assertFalse(finalRoof(result,"wingRoof").isEmpty());
        assertTrue(LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .anyMatch(o -> o.roofId().equals("wingRoof") && o.outcome().name().equals("EXECUTED")
                        && o.patches().stream().anyMatch(GeneratedSurfaceCapture::occupied)),"FB01 must execute the real wall attachment");
    }

    @Test void fb02SameHostDifferentLevelsAndOverhangs() { stepped(false); }
    @Test void fb03SetbackAndRealSkywell() { stepped(true); }

    @Test void authoredThicknessKeepsSurfaceHeightAndBoundsInteriorFill() {
        var legacyRoof=roof("hip",1);legacyRoof.params().put("roof_height",3);
        var legacy=compile(plan(new Vec3i(0,0,0),mass(true),legacyRoof));
        var technical=roof("hip",1);technical.params().put("roof_height",3);
        technical.params().put("roof_thickness",1);
        var sources=new HashMap<String,Object>();sources.putAll((Map<String,Object>)technical.params().get("design_sources"));
        sources.put("roof_thickness","TECHNICAL_DEFAULT");technical.params().put("design_sources",sources);
        assertEquals(normalize(legacy,0,0,0),normalize(compile(plan(new Vec3i(0,0,0),mass(true),technical)),0,0,0));
        for(int thickness : List.of(1,2,3)) {
            var roof=roof("hip",1);roof.params().put("roof_thickness",thickness);
            roof.params().put("roof_height",3);
            var result=compile(plan(new Vec3i(0,0,0),mass(true),roof));
            var cells=finalRoof(result,"roof");
            Map<Long,List<Integer>> columns=new HashMap<>();
            for(var p:cells) columns.computeIfAbsent(MassBooleanComposition.pack2(p.dx(),p.dz()),k->new ArrayList<>()).add(p.dy());
            assertFalse(columns.isEmpty());
            for(var ys:columns.values()) {
                assertEquals(thickness,ys.size());
                assertEquals(thickness-1,Collections.max(ys)-Collections.min(ys));
            }
            assertEquals(6,cells.stream().mapToInt(BlockPatch::dy).max().orElseThrow());
            if(thickness==1) assertTrue(cells.size()<finalRoof(legacy,"roof").size());
            CompositeRoofEvidence.write("FB04_thickness_"+thickness,result);
        }
    }

    @Test void invalidOrUnsupportedThicknessIsAnExplicitGap() {
        for(String type:List.of("hip","dome")) {
            var roof=roof(type,1);roof.params().put("roof_thickness",type.equals("hip")?0:1);
            var result=ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),mass(false),roof),BlockPos.ORIGIN,null,null,false);
            assertTrue(result.isEmpty());
            assertEquals(type.equals("hip")?"E_ROOF_GEOMETRY_INVALID":"E_ROOF_THICKNESS_UNSUPPORTED",
                    com.formacraft.server.assembly.AssemblyCompileDiagnostics.get().code());
        }
    }

    @Test void gableClosureRemainsSeparateFromAuthoredShell() {
        var roof=roof("gable",1);roof.params().put("roof_height",3);roof.params().put("roof_thickness",2);
        var result=compile(plan(new Vec3i(0,0,0),mass(false),roof));
        var cells=finalRoof(result,"roof");
        var middle=cells.stream().filter(p->p.dx()==7 && p.dz()==7).toList();
        assertEquals(2,middle.size(),"interior shell must retain its authored two layers");
        assertEquals(6,middle.stream().mapToInt(BlockPatch::dy).max().orElseThrow());
        Map<Long,Long> columns=new HashMap<>();
        for(var p:cells) columns.merge(MassBooleanComposition.pack2(p.dx(),p.dz()),1L,Long::sum);
        assertTrue(columns.values().stream().anyMatch(n->n>2),"independent gable-end closure must remain");
        CompositeRoofEvidence.write("FB05_gable_shell_and_closure",result);
    }

    private void stepped(boolean sky) {
        var mass=mass(false);
        mass.params().put("masses",new ArrayList<>(List.of(
                Map.of("operation","add","offset",Map.of("x",0,"y",0,"z",0),"dimensions",Map.of("width",20,"depth",20,"height",5)),
                Map.of("operation","add","offset",Map.of("x",4,"y",5,"z",4),"dimensions",Map.of("width",12,"depth",12,"height",5)))));
        if(sky) {
            @SuppressWarnings("unchecked") var parts=(List<Object>)mass.params().get("masses");
            parts.add(Map.of("operation","subtract","offset",Map.of("x",8,"y",0,"z",8),"dimensions",Map.of("width",4,"depth",4,"height",10)));
            mass.params().put("protected_spaces",List.of(Map.of("id","skywell","kind","ATRIUM","policy","PROTECT",
                    "sky_policy","OPEN_TO_SKY","coord_space","host_local","box",Map.of("x",8,"y",1,"z",8,"w",4,"h",20,"d",4))));
        }
        mass=new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(20,20,10),List.of(),mass.params());
        var low=roof("flat",1);low.params().put("host_part_id","mass#mass_1");low.params().put("roof_height",1);
        low=new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(20,20,1),List.of(),low.params());
        var high=roof("hip",2);high.params().put("component_id","upper");high.params().put("host_part_id","mass#mass_2");
        high=new Component("ROOF","main",new Vec3i(4,9,4),new Dimensions(12,12,4),List.of(),high.params());
        var result=compile(plan(new Vec3i(0,0,0),mass,low,high));
        CompositeRoofEvidence.write(sky?"FB03_setback_skywell":"FB02_same_host_levels",result);
        assertFalse(finalRoof(result,"roof").isEmpty());assertFalse(finalRoof(result,"upper").isEmpty());
        assertEquals(4,finalRoof(result,"roof").stream().mapToInt(BlockPatch::dy).min().orElseThrow());
        assertEquals(9,finalRoof(result,"upper").stream().mapToInt(BlockPatch::dy).min().orElseThrow());
        for(String id:List.of("roof","upper")) {
            var cells=finalRoof(result,id);
            int min=id.equals("roof")?-1:2, max=id.equals("roof")?20:17;
            assertEquals(min,cells.stream().mapToInt(BlockPatch::dx).min().orElseThrow());
            assertEquals(max,cells.stream().mapToInt(BlockPatch::dx).max().orElseThrow());
            assertEquals(min,cells.stream().mapToInt(BlockPatch::dz).min().orElseThrow());
            assertEquals(max,cells.stream().mapToInt(BlockPatch::dz).max().orElseThrow());
        }
        if(sky) for(var p:result) if(GeneratedSurfaceCapture.occupied(p))
            assertFalse(p.dx()>=8 && p.dx()<12 && p.dz()>=8 && p.dz()<12 && p.dy()>=1);
    }
}
