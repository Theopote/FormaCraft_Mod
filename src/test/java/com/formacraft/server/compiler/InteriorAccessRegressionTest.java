package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.PlannedOccupancy;
import com.formacraft.common.generation.component.util.WalkabilityGraph;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class InteriorAccessRegressionTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    @AfterEach void reset() { AssemblyCompileDiagnostics.clear(); }

    private static BlockPatch cell(int x, int y, int z, String state) {
        return new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:" + state);
    }

    @Test void gardenFloorAndDoubleSlabsUseFullHeight() {
        for (boolean registry : List.of(false, true)) {
            for (String block : List.of("grass_block", "snow_block", "stone_slab[type=double]"))
                assertEquals(PlannedOccupancy.CollisionProfile.FULL,
                        PlannedOccupancy.classify("minecraft:" + block, registry), block);
        }
    }

    @Test void officeStairCannotClimbUnderLowBeam() {
        var size = new Dimensions(7, 5, 9);
        var base = new Vec3i(0, 0, 0);
        var host = new Component("MASS_MAIN", "office", base, size, List.of(),
                Map.of("anchor_mode", "min_corner", "component_id", "tower"));
        var stair = new Component("STAIR_SYSTEM", "office", base, size, List.of(),
                Map.of("compiler_connected_stair_chain", true, "host_id", "tower",
                        "from", Map.of("x",1,"y",0,"z",2), "to", Map.of("x",5,"y",4,"z",2)));
        var parts = List.of(host, stair);
        var cells = new ArrayList<BlockPatch>();
        for (int i=0; i<=4; i++) cells.add(cell(i+1, i, 2, "stone"));
        assertTrue(StairChainCompiler.validateConnectivity(parts,cells,Map.of()));
        cells.add(cell(1,3,2,"stone"));
        assertFalse(StairChainCompiler.validateConnectivity(parts,cells,Map.of()));
        AssemblyCompileDiagnostics.clear();
        cells.add(new BlockPatch(BlockPatch.REMOVE,1,3,2,"minecraft:air"));
        assertTrue(StairChainCompiler.validateConnectivity(parts,cells,Map.of()));
        cells.add(cell(3,5,2,"stone"));
        assertFalse(StairChainCompiler.validateConnectivity(parts,cells,Map.of()));
    }

    @Test void museumPortalNeedsRealSupportOnBothSides() {
        var portal = new Component("ENTRANCE", "gallery", new Vec3i(0,1,0), new Dimensions(4,1,3),
                List.of(), Map.of("compiler_internal_portal",true,"door_width",2,"facing","SOUTH"));
        var cells = new ArrayList<BlockPatch>();
        for(int x=1;x<=2;x++) for(int z=-1;z<=0;z++) cells.add(cell(x,0,z,"stone"));
        assertTrue(DeclaredInteriorOpeningCompiler.validate(List.of(portal),cells,Map.of()));
        for (String block : List.of("oak_fence","water","oak_door","torch")) {
            cells.add(cell(1,0,-1,block));
            assertFalse(DeclaredInteriorOpeningCompiler.validate(List.of(portal),cells,Map.of()),block);
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test void storefrontRequiresBothLandingsAndRespectsSlotAndFinalWrites() {
        var offset = new Vec3i(-17, 4, 15);
        for (boolean alongX : List.of(true, false)) {
            var entry = new Component("ENTRANCE", "shop", new Vec3i(0,1,0),
                    new Dimensions(alongX ? 2 : 1, alongX ? 1 : 2, 3), List.of(), Map.of("component_id","shopDoor"));
            var cells = new ArrayList<BlockPatch>();
            for (int i=0;i<2;i++) for (int d=-1;d<=1;d++)
                cells.add(cell(-17+(alongX ? i : d),4,15+(alongX ? d : i),"grass_block"));
            assertEquals(EntranceAccessAudit.Status.OPEN,
                    EntranceAccessAudit.inspect(entry,offset,PlannedOccupancy.fromPatches(cells,true)).status());
            for (int i=0;i<2;i++)
                cells.add(cell(-17+(alongX ? i : 1),6,15+(alongX ? 1 : i),"stone"));
            var blocked = PlannedOccupancy.fromPatches(cells,true);
            assertEquals(EntranceAccessAudit.Status.BLOCKED, EntranceAccessAudit.inspect(entry,offset,blocked).status());
            EntranceAccessAudit.report(List.of(entry), Map.of("shop",new Slot("shop",offset,null,null,null,null)), blocked);
            var warning = AssemblyCompileDiagnostics.softWarnings().getFirst();
            assertEquals("ENTRANCE_CROSSING_BLOCKED", warning.code());
            assertEquals("shopDoor", warning.componentId());
            AssemblyCompileDiagnostics.clear();
            cells.add(new BlockPatch(BlockPatch.REMOVE,alongX ? -17 : -16,6,alongX ? 16 : 15,"minecraft:air"));
            assertEquals(EntranceAccessAudit.Status.OPEN,
                    EntranceAccessAudit.inspect(entry,offset,PlannedOccupancy.fromPatches(cells,true)).status());
            assertEquals(EntranceAccessAudit.Status.UNKNOWN,
                    EntranceAccessAudit.inspect(entry,offset,PlannedOccupancy.fromPatches(List.of())).status());
        }
    }

    @Test void closedDoorIsNotSupportAndOpenDoorDoesNotFillPassage() {
        for (boolean registry : List.of(false, true)) {
            assertEquals(PlannedOccupancy.CollisionProfile.CLOSED_DOOR,
                    PlannedOccupancy.classify("minecraft:oak_door[open=false]",registry));
            var open = PlannedOccupancy.classify("minecraft:oak_door[open=true]",registry);
            assertFalse(open.blocksBody());
            assertFalse(open.isSupport());
        }
    }

    @Test void twoStoreyShopFromThresholdToUpperSalesFloor() {
        var occ = compileBuilding(false, false);
        route(occ, new Vec3i(7,0,12), new Vec3i(9,5,6));
    }

    @Test void cornerOfficeBothStreetDoorsReachUpperOffice() {
        var occ = compileBuilding(true, false);
        route(occ, new Vec3i(14,0,6), new Vec3i(7,0,12));
        route(occ, new Vec3i(14,0,6), new Vec3i(9,5,6));
    }

    @Test void museumLobbyReachesBothGroundGalleryAndUpperGallery() {
        var occ = compileBuilding(false, true);
        route(occ, new Vec3i(7,0,12), new Vec3i(20,0,6));
        route(occ, new Vec3i(20,0,6), new Vec3i(9,5,6));
    }

    private static void route(PlannedOccupancy occ, Vec3i from, Vec3i to) {
        assertEquals(WalkabilityGraph.ReachResult.REACHABLE, WalkabilityGraph.search(occ,from,to,128,null),
                () -> "route " + from + " to " + to);
    }

    private static PlannedOccupancy compileBuilding(boolean corner, boolean gallery) {
        var size = new Dimensions(15, 13, 11);
        var zero = new Vec3i(0,0,0);
        var mass = new Component("MASS_MAIN","shop",zero,size,List.of(),
                Map.of("component_id","store","anchor_mode","min_corner","floor_count",2,
                        "floor_height",5,"wall_thickness",1,"floor_thickness",1));
        var door = new Component("ENTRANCE","shop",new Vec3i(6,1,12),new Dimensions(3,1,3),List.of(),
                Map.of("component_id","street","host_id","store","door_width",3,"facing","SOUTH","anchor_mode","min_corner"));
        var stair = new Component("STAIR_SYSTEM","shop",zero,size,List.of(),
                Map.of("host_id","store","component_id","sales_stair","width",3,"anchor_mode","min_corner",
                        "from",Map.of("x",3,"y",0,"z",9),"to",Map.of("x",3,"y",5,"z",3),
                        "landing_length",1,"support",false));
        var windows = new Component("FACADE_WINDOWS","shop",zero,size,List.of(),
                Map.of("component_id","display","host_id","store","anchor_mode","min_corner",
                        "window_ratio",0.3,"floor_count",2,"floor_height",5));
        var roof = new Component("ROOF","shop",new Vec3i(0,10,0),new Dimensions(15,13,1),List.of(),
                Map.of("component_id","cap","host_id","store","anchor_mode","min_corner","roof_type","flat"));
        var parts = new ArrayList<>(List.of(mass,windows,door,stair,roof));
        if (corner) {
            parts.add(new Component("ENTRANCE","shop",new Vec3i(14,1,5),new Dimensions(1,3,3),List.of(),
                    Map.of("component_id","side","host_id","store","door_width",3,"facing","EAST","anchor_mode","min_corner")));
        }
        if (gallery) {
            var params = new HashMap<>(mass.params());
            params.put("internal_openings",List.of(Map.of("side","EAST","width",3,"height",3)));
            parts.set(0,new Component("MASS_MAIN","shop",zero,size,List.of(),params));
            parts.add(new Component("MASS_SECONDARY","shop",new Vec3i(15,0,0),new Dimensions(11,13,6),List.of(),
                    Map.of("component_id","gallery","anchor_mode","min_corner","floor_count",1,"floor_height",5)));
            parts.add(new Component("ROOF","shop",new Vec3i(15,5,0),new Dimensions(11,13,1),List.of(),
                    Map.of("component_id","wing_cap","host_id","gallery","anchor_mode","min_corner","roof_type","flat")));
        }
        var plan = LlmPlanTestFixtures.builder().mode(LlmPlan.Mode.build).anchor(zero).styleProfile("DEFAULT")
                .layout(new Layout(null,false,List.of(new Slot("shop",zero,GlobalConstraints.Facing.SOUTH,null,null,null))))
                .components(parts).build();
        var writes = ComponentPlanCompiler.compile(plan,net.minecraft.util.math.BlockPos.ORIGIN,null,null,false);
        assertFalse(writes.isEmpty(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        return PlannedOccupancy.fromPatches(writes,true);
    }

    @Test void hostedBalconyChecksFinalDeckAndDoesNotCountItsOwnRailing() {
        var part = new Component("BALCONY","shop",new Vec3i(0,5,0),new Dimensions(5,3,2),
                List.of(),Map.of("component_id","deck","host_id","shopWall","anchor_mode","center"));
        var slots = Map.of("shop",new Slot("shop",new Vec3i(-12,0,10),null,null,null,null));
        var cells = new ArrayList<BlockPatch>();
        for (int x=-14;x<=-10;x++) for (int z=9;z<=11;z++) {
            cells.add(cell(x,5,z,"oak_planks"));
            if (z==11 || x==-14 || x==-10) cells.add(cell(x,6,z,"oak_fence"));
        }
        for (var support : List.of(cell(-12,5,8,"stone"),cell(-10,4,11,"oak_fence"),cell(-14,7,11,"oak_fence"))) {
            cells.add(support);
            BalconyContactAudit.report(List.of(part),slots,PlannedOccupancy.fromPatches(cells,true));
            assertTrue(AssemblyCompileDiagnostics.softWarnings().isEmpty());
            cells.add(new BlockPatch(BlockPatch.REMOVE,support.dx(),support.dy(),support.dz(),"minecraft:air"));
            BalconyContactAudit.report(List.of(part),slots,PlannedOccupancy.fromPatches(cells,true));
            var warning = AssemblyCompileDiagnostics.softWarnings().getFirst();
            assertEquals("BALCONY_NO_PLAN_CONTACT",warning.code());
            assertEquals("deck",warning.componentId());
            AssemblyCompileDiagnostics.clear();
        }
    }

    @Test void canopyContactUsesTopPlaneAfterSlotShiftAndLastWrite() {
        var part = new Component("ENTRANCE_CANOPY","shop",new Vec3i(0,1,0),new Dimensions(3,2,4),
                List.of(),Map.of("component_id","awning","host_id","shopWall"));
        var slots = Map.of("shop",new Slot("shop",new Vec3i(-12,2,10),null,null,null,null));
        var cells = new ArrayList<BlockPatch>();
        for (int x=-12;x<=-10;x++) for (int z=10;z<=11;z++) cells.add(cell(x,6,z,"oak_planks"));
        for (var support : List.of(cell(-11,6,9,"stone"),cell(-10,5,11,"oak_fence"),cell(-12,7,11,"oak_fence"))) {
            cells.add(support);
            BalconyContactAudit.report(List.of(part),slots,PlannedOccupancy.fromPatches(cells,true));
            assertTrue(AssemblyCompileDiagnostics.softWarnings().isEmpty());
            cells.add(new BlockPatch(BlockPatch.REMOVE,support.dx(),support.dy(),support.dz(),"minecraft:air"));
            BalconyContactAudit.report(List.of(part),slots,PlannedOccupancy.fromPatches(cells,true));
            var warning = AssemblyCompileDiagnostics.softWarnings().getFirst();
            assertEquals("CANOPY_NO_PLAN_CONTACT",warning.code());
            assertEquals("awning",warning.componentId());
            AssemblyCompileDiagnostics.clear();
        }
    }
}
