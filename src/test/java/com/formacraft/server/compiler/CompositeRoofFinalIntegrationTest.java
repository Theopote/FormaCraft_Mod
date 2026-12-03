package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CompositeRoofFinalIntegrationTest {
    @org.junit.jupiter.api.AfterAll static void releaseEvidence() {
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(false);
    }

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize();
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(true); }

    @Test void ordinaryAndCourtyardRoofsReachAuthoredHeight() {
        for (String type : List.of("gable", "hip")) for (boolean yard : List.of(false, true)) {
            var mass = mass(yard);
            var roof = roof(type, 1);
            var patches = compile(plan(new Vec3i(0,0,0), mass, roof));
            CompositeRoofEvidence.write((yard ? "FR05_courtyard_" : "FR01_rect_") + type, patches);
            var owned = finalRoof(patches, "roof");
            assertFalse(owned.isEmpty());
            assertEquals(7, owned.stream().mapToInt(BlockPatch::dy).max().orElseThrow(),
                    "base=4 plus authored height-1=3");
            if (yard) {
                var cache = CourtyardRoofAudit.getCache("mass");
                assertNotNull(cache);
                for (var p : owned) {
                    long xz = MassBooleanComposition.pack2(p.dx(),p.dz());
                    assertFalse(cache.domain().openToSkyCells().contains(xz));
                }
                assertTrue(owned.stream().anyMatch(p -> p.dx()==2 && p.dz()==7 && p.dy()==7),
                        "five-cell west wing must reach the ridge height");
            }
        }
    }

    @Test void completeProductionTranslationAndAuditInvariance() {
        var baseline = compile(plan(new Vec3i(0,0,0), mass(true), roof("hip",1)));
        for (Vec3i slot : List.of(new Vec3i(30,9,40),new Vec3i(-30,-7,-40))) {
            // Both host-local placement and nonzero Slot participate in the transform.
            var mass = shifted(mass(true), new Vec3i(3,2,-5));
            var roof = shifted(roof("hip",1), new Vec3i(3,2,-5));
            CourtyardRoofAudit.setEnabled(false);
            List<BlockPatch> moved;
            try { moved = compile(plan(slot,mass,roof)); }
            finally { CourtyardRoofAudit.setEnabled(true); }
            assertEquals(normalize(finalRoof(baseline,"roof"),0,0,0),
                    normalize(finalRoof(moved,"roof"),slot.x()+3,slot.y()+2,slot.z()-5));
        }
    }

    @Test void roofOverhangAliasWinsOverHostDefault() {
        var mass = mass(true);
        mass.params().put("eave_overhang",3);
        var roof = roof("hip",1);
        var aligned = ComponentSatelliteAligner.alignRoofToMass(roof,mass,plan(new Vec3i(0,0,0),mass,roof));
        assertNotNull(aligned);
        assertEquals(1, ComponentParamParsers.intParam(aligned.params(),ComponentParamParsers.keysFor("overhang")));
        assertEquals(1, RoofGeometryContract.resolve(aligned,null).orElseThrow().eaveOverhang());
        var patches = compile(plan(new Vec3i(0,0,0),mass,roof));
        assertTrue(finalRoof(patches,"roof").stream().allMatch(p -> p.dx()>=-1 && p.dx()<=16 && p.dz()>=-1 && p.dz()<=16));
    }

    @Test void openingAuthorityIsPerRoofAndNeverFallsBackToHostSky() {
        var roof = roof("flat",1);
        var region = new RoofExposedSurface.Region("mass",4,Set.of(),Set.of(),Set.of(),
                RoofExposedSurface.DesignUse.UNASSIGNED,Set.of(),"bound");
        Map<String,Set<BlockPos>> authority = new HashMap<>();
        Set<BlockPos> global = new HashSet<>();
        long opening = MassBooleanComposition.pack2(5,6);
        ComponentEmitPass.applyCourtyardEaveGate(roof,new ArrayList<>(),new BlockPos(30,9,40),
                region,Set.of(opening),4,global,authority);
        var pos = new BlockPos(35,13,46);
        assertTrue(global.isEmpty());
        assertFalse(authority.containsKey("mass"));
        var a = new FlatRoofCoverageValidator.Roof("roof",Set.of(pos),Set.of(pos),"mass","mass");
        var b = new FlatRoofCoverageValidator.Roof("other",Set.of(pos),Set.of(pos),"mass","mass");
        assertTrue(FlatRoofCoverageValidator.check(List.of(a),List.of(),Set.of(),authority).isEmpty());
        assertTrue(FlatRoofCoverageValidator.check(List.of(b),List.of(),Set.of(),authority).isPresent());
    }

    @Test void steppedHistoricalProductionFixture() throws Exception {
        var json = Files.readString(Path.of("python_backend/tests/fixtures/complex_build_retest/oct19_crash_1.normalized.json"));
        var plan = TransitionalSatellitePlans.ensureAllowIfAbsent(com.formacraft.common.llm.parser.LlmPlanParser.parse(json));
        CompositeRoofEvidence.write("FR06_stepped",compile(plan));
    }

    @Test void explicitSkyProtectionSurvivesOverhangAtNonzeroCoordinates() {
        var mass = shifted(mass(true),new Vec3i(3,2,-5));
        mass.params().put("protected_spaces",List.of(Map.of("id","sky","kind","COURTYARD",
                "policy","PROTECT","sky_policy","OPEN_TO_SKY","coord_space","host_local",
                "box",Map.of("x",5,"y",1,"z",5,"w",6,"h",12,"d",6))));
        var roof = shifted(roof("hip",1),new Vec3i(3,2,-5));
        var patches = compile(plan(new Vec3i(30,9,40),mass,roof));
        var owned = finalRoof(patches,"roof");
        assertFalse(owned.isEmpty());
        for (var p:owned) {
            boolean inSky=p.dx()>=38 && p.dx()<44 && p.dz()>=40 && p.dz()<46
                    && p.dy()>=12 && p.dy()<24;
            assertFalse(inSky,"actual XYZ must avoid explicit sky including the rim");
        }
    }

    @Test void productionConflictReturnsNoPartialRoofAndNextCompileIsClean() {
        var mass=mass(true); var roof=roof("hip",1);
        var baseline=compile(plan(new Vec3i(0,0,0),mass,roof));
        var intruder=roof("hip",1);
        intruder.params().put("component_id","intruder");
        intruder.params().put("roof_block","minecraft:gold_block");
        var failed=ComponentPlanCompiler.compile(plan(new Vec3i(0,0,0),mass,roof,intruder),
                BlockPos.ORIGIN,null,null,false);
        assertTrue(failed.isEmpty(),"conflicting roof transaction cannot deliver a partial building");
        assertTrue(AssemblyCompileDiagnostics.hasGap());
        assertFalse(RoofSurfaceRegistry.isActive(),"failed compile must release its spatial scope");
        var recovered=compile(plan(new Vec3i(0,0,0),mass,roof));
        assertEquals(normalize(baseline,0,0,0),normalize(recovered,0,0,0));
    }

    static List<BlockPatch> compile(LlmPlan plan) {
        var patches = ComponentPlanCompiler.compile(plan,BlockPos.ORIGIN,null,null,false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),()->String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty());
        return patches;
    }
    static List<BlockPatch> finalRoof(List<BlockPatch> patches,String id) {
        Map<BlockPos,BlockPatch> folded = new HashMap<>();
        for (var p:patches) {
            var pos = new BlockPos(p.dx(),p.dy(),p.dz());
            if(BlockPatch.PLACE.equals(p.action())) folded.put(pos,p); else folded.remove(pos);
        }
        return folded.values().stream().filter(p -> p.source()!=null && id.equals(p.source().instance())
                && com.formacraft.server.edit.BuildingPartIndex.isRoofProvenance(p.source(),"")).toList();
    }
    static Set<String> normalize(List<BlockPatch> patches,int x,int y,int z) {
        Set<String> out=new TreeSet<>();
        for(var p:patches) out.add(p.action()+":"+(p.dx()-x)+","+(p.dy()-y)+","+(p.dz()-z)+":"+p.targetBlock());
        return out;
    }
    static Component shifted(Component c,Vec3i offset) {
        var p=c.relativePosition();
        return new Component(c.componentType(),c.slotId(),new Vec3i(p.x()+offset.x(),p.y()+offset.y(),p.z()+offset.z()),c.dimensions(),c.features(),c.params());
    }
    static Component mass(boolean yard) {
        Map<String,Object> p=new HashMap<>(Map.of("component_id","mass","anchor_mode","min_corner",
                "wall_block","minecraft:stone_bricks","floor_block","minecraft:oak_planks","hollow",true,
                "roof_type","none","window_style","none","entrance_type","none"));
        if(yard) { p.put("plan_pattern","courtyard"); p.put("courtyard_ratio",0.375); }
        return new Component("MASS_MAIN","main",new Vec3i(0,0,0),new Dimensions(16,16,5),List.of(),p);
    }
    static Component roof(String type,int overhang) {
        var params = new HashMap<String,Object>(Map.of("component_id","roof","host_id","mass","roof_type",type,
                        "roof_height",4,"roof_slope_profile","linear","roof_block","minecraft:spruce_stairs",
                        "overhang",overhang,"anchor_mode","min_corner"));
        params.put("design_sources",Map.of("roof_height","AI_PLANNED","roof_type","AI_PLANNED","overhang","AI_PLANNED"));
        return new Component("ROOF","main",new Vec3i(0,4,0),new Dimensions(16,16,4),List.of(),params);
    }
    static LlmPlan plan(Vec3i slot,Component... cs) {
        return LlmPlanTestFixtures.builder().allowCompilerSatellites(true)
                // Keep an explicit plan-origin slot so the legacy single-primary
                // recenter policy does not erase the placement being tested.
                .layout(new Layout(null,false,List.of(new Slot("origin",new Vec3i(0,0,0),null,null,null,null),
                        new Slot("main",slot,null,null,null,null))))
                .components(List.of(cs)).build();
    }
}
