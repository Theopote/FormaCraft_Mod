package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.impl.RoofGenerator;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RoofSurfaceContinuityAuditTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void steepGableHasJoinedRowsAndRemovingRisersIsRejected() {
        var roof = new Component("ROOF","chapel",new Vec3i(0,12,0),new Dimensions(23,11,8),List.of(),
                Map.of("roof_type","gable","roof_height",8,"overhang",1,"roof_block","minecraft:dark_oak_planks"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        var tops = new HashMap<BlockPos,BlockPatch>();
        for (var p : patches) {
            var col = new BlockPos(p.dx(),0,p.dz()); var old=tops.get(col);
            if (old==null || old.dy()<p.dy()) tops.put(col,p);
        }
        var gap = RoofSurfaceContinuityAudit.inspect(semantic,new ArrayList<>(tops.values()),BlockPos.ORIGIN,Set.of());
        assertEquals("E_ROOF_SURFACE_DISCONNECTED",gap.orElseThrow().code());
    }

    @Test void northLightRoofHonorsAxisCountAndGlazingAndMissingColumnFails() {
        var roof = new Component("ROOF","factory",new Vec3i(0,10,0),new Dimensions(24,12,4),List.of(),
                Map.of("roof_type","sawtooth","roof_block","minecraft:deepslate_tiles",
                        "sawtooth_axis","x","sawtooth_count",4,"glazing_block","minecraft:gray_stained_glass"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        for (int bay=0;bay<4;bay++) {
            final int x=bay*6;
            assertTrue(patches.stream().anyMatch(p -> p.dx()==x && p.dz()==5 && p.dy()==13
                    && "minecraft:gray_stained_glass".equals(p.targetBlock())));
        }
        assertFalse(patches.stream().anyMatch(p -> "minecraft:glass".equals(p.targetBlock())));
        var damaged=patches.stream().filter(p -> p.dx()!=8 || p.dz()!=5).toList();
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,damaged,BlockPos.ORIGIN,Set.of()).isPresent());
    }

    @Test void authoredCourtyardHoleRemainsOpenWhileOccupiedSlopeCellsAreChecked() {
        var roof = new Component("ROOF","court",new Vec3i(0,10,0),new Dimensions(19,15,5),List.of(),
                Map.of("roof_type","gable","plan_type","courtyard","courtyard_ratio",0.3,
                        "roof_block","minecraft:dark_oak_planks"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertFalse(patches.stream().anyMatch(p -> p.dx()==9 && p.dz()==7));
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
    }

    @Test void camelCaseRoofTypeAliasEntersSameContinuityPath() {
        var roof = new Component("ROOF","chapel",new Vec3i(0,12,0),new Dimensions(23,11,8),List.of(),
                Map.of("roofType","gable","roof_height",8,"overhang",1,"roof_block","minecraft:dark_oak_planks"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        var tops = new HashMap<BlockPos,BlockPatch>();
        for (var p : patches) {
            var col = new BlockPos(p.dx(),0,p.dz()); var old=tops.get(col);
            if (old==null || old.dy()<p.dy()) tops.put(col,p);
        }
        var gap = RoofSurfaceContinuityAudit.inspect(semantic,new ArrayList<>(tops.values()),BlockPos.ORIGIN,Set.of());
        assertEquals("E_ROOF_SURFACE_DISCONNECTED",gap.orElseThrow().code(),
                "roofType=gable must audit continuity like roof_type=gable");
    }

    @Test void hipRoofMissingColumnFailsCoverage() {
        var roof = new Component("ROOF","hall",new Vec3i(0,10,0),new Dimensions(12,10,5),List.of(),
                Map.of("roof_type","hip","overhang",0,"roof_block","minecraft:dark_oak_planks"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        var damaged = patches.stream().filter(p -> !(p.dx()==5 && p.dz()==5)).toList();
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,damaged,BlockPos.ORIGIN,Set.of()).isPresent(),
                "hip footprint columns must be covered");
        var removed = new ArrayList<>(patches);
        for (var p : patches) if (p.dx()==5 && p.dz()==5)
            removed.add(new BlockPatch(BlockPatch.REMOVE,5,p.dy(),5,"minecraft:air"));
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,removed,BlockPos.ORIGIN,Set.of()).isPresent());
    }

    @Test void mansardRoofMissingColumnFailsCoverage() {
        var roof = new Component("ROOF","villa",new Vec3i(0,10,0),new Dimensions(14,12,6),List.of(),
                Map.of("roof_type","mansard","overhang",0,"roof_block","minecraft:dark_oak_planks"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var patches = new RoofGenerator().generate(semantic);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        var damaged = patches.stream().filter(p -> !(p.dx()==6 && p.dz()==6)).toList();
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,damaged,BlockPos.ORIGIN,Set.of()).isPresent(),
                "mansard footprint columns must be covered");
    }

    @Test void domeRoofNeighborDiscontinuityIsRejected() {
        var roof = new Component("ROOF","rotunda",new Vec3i(0,10,0),new Dimensions(11,11,6),List.of(),
                Map.of("roof_type","dome","roof_block","minecraft:smooth_quartz"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,new RoofGenerator().generate(semantic),
                BlockPos.ORIGIN,Set.of()).isEmpty());
        // Two adjacent footprint columns with no shared Y and a jump > 1 — no joining surface.
        var broken = List.of(
                new BlockPatch(BlockPatch.PLACE, 5, 12, 5, "minecraft:smooth_quartz"),
                new BlockPatch(BlockPatch.PLACE, 6, 20, 5, "minecraft:smooth_quartz"));
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,broken,BlockPos.ORIGIN,Set.of()).isPresent(),
                "dome slope columns must stay vertically joined");
    }

    @Test void roofContinuityUsesFinalRemoveState() {
        var roof = new Component("ROOF","hall",new Vec3i(0,8,0),new Dimensions(7,11,5),List.of(),
                Map.of("roof_type","gable","roof_block","minecraft:oak_stairs"));
        var semantic = new SemanticComponent("ROOF",null,roof);
        var generated = new ArrayList<>(new RoofGenerator().generate(semantic));
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic, generated, BlockPos.ORIGIN, Set.of()).isEmpty());
        BlockPatch surface = generated.stream()
                .filter(p -> p.dx() == 3 && p.dz() == 5 && GeneratedSurfaceCapture.occupied(p))
                .findFirst().orElseThrow();
        generated.add(new BlockPatch(BlockPatch.REMOVE, surface.dx(), surface.dy(), surface.dz(), "minecraft:air"));
        // Last-write REMOVE must drop the cell — compiler collapses before audit; audit itself
        // also last-writes, so a trailing REMOVE clears the earlier PLACE at the same coordinate.
        Map<BlockPos, BlockPatch> finals = new LinkedHashMap<>();
        for (var p : generated) finals.put(new BlockPos(p.dx(), p.dy(), p.dz()), p);
        var collapsed = finals.values().stream().filter(GeneratedSurfaceCapture::occupied).toList();
        assertEquals(RoofSurfaceContinuityAudit.inspect(semantic,collapsed,BlockPos.ORIGIN,Set.of()),
                RoofSurfaceContinuityAudit.inspect(semantic,generated,BlockPos.ORIGIN,Set.of()));
        assertTrue(collapsed.stream().noneMatch(p ->
                p.dx() == surface.dx() && p.dy() == surface.dy() && p.dz() == surface.dz()));
    }

    private SemanticComponent tiered(String type, int hang, String plan) {
        var params = new HashMap<String,Object>();
        params.put("component_id","tiered");
        params.put("roof_type",type);
        params.put("material","stone_brick_stairs");
        params.put("roof_height",8);
        if (hang>=0) params.put("overhang",hang);
        if (!plan.isEmpty()) params.put("plan_type",plan);
        return new SemanticComponent("ROOF",null,new Component("ROOF","hall",
                new Vec3i(-7,6,13),new Dimensions(20,16,8),List.of("重檐"),params),"ASIAN");
    }

    @Test void undamagedDoubleEavesRespectFootprintsAndStyleOverhangs() {
        for (var type : List.of("hip","xieshan","gable","xuanshan"))
            for (int hang : new int[]{-1,0,2}) {
                var semantic=tiered(type,hang,"");
                var patches=new RoofGenerator().generate(semantic);
                var gap=RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of());
                assertTrue(gap.isEmpty(),type+" "+hang+" "+gap);
            }
        for (var plan : List.of("l_shape","courtyard")) {
            var semantic=tiered("gable",0,plan);
            var patches=new RoofGenerator().generate(semantic);
            var gap=RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of());
            assertTrue(gap.isEmpty(),plan+" "+gap);
        }
    }

    @Test void doubleEavesCatchPenetrationLostSeatAndMissingUpperColumns() {
        for (var type : List.of("hip","xieshan","gable","xuanshan")) {
            var semantic=tiered(type,0,"");
            var intact=new RoofGenerator().generate(semantic);
            for (var reason : List.of("missing_mid_eave","buried_lower_roof","missing_upper_column","lower_tier_overrun")) {
                var broken=new ArrayList<>(intact);
                int x=3, z=21;
                switch (reason) {
                    case "missing_mid_eave" -> {
                        x=-3;
                        broken.removeIf(p -> p.dx()==-3 && p.dz()==21 && p.dy()==9);
                    }
                    case "buried_lower_roof" -> broken.add(new BlockPatch(BlockPatch.PLACE,x,8,z,"minecraft:stone"));
                    case "missing_upper_column" -> broken.removeIf(p -> p.dx()==3 && p.dz()==21);
                    case "lower_tier_overrun" -> {
                        x=-6;
                        broken.add(new BlockPatch(BlockPatch.PLACE,x,10,z,"minecraft:stone"));
                    }
                }
                var pos=new BlockPos(x,0,z);
                var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,broken,broken,BlockPos.ORIGIN,Set.of());
                assertTrue(findings.stream().anyMatch(f -> f.reason().equals(reason) && f.column().equals(pos)),
                        type+" "+reason+" "+findings.stream().limit(2).toList());
                assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,broken,BlockPos.ORIGIN,Set.of(pos)).isEmpty());
            }
        }
    }

    @Test void translatedDoubleEaveChecksOnlyAuthorizedRoofColumns() {
        var semantic=tiered("hip",0,"");
        var offset=new BlockPos(-35,18,42);
        var patches=new RoofGenerator().generate(semantic).stream().map(p ->
                new BlockPatch(p.action(),p.dx()-35,p.dy()+18,p.dz()+42,p.targetBlock())).toList();
        var lip=new BlockPos(-39,0,63);
        var seat=lip.east();
        var damaged=patches.stream().filter(p -> !(p.dz()==63 &&
                (p.dx()==lip.getX() && p.dy()==26 || p.dx()==seat.getX() && p.dy()==28))).toList();
        var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,patches,damaged,offset,Set.of());
        assertTrue(findings.stream().anyMatch(f -> f.column().equals(lip)
                && f.reason().equals("disconnected_lower_riser")),findings.toString());
        assertTrue(findings.stream().anyMatch(f -> f.column().equals(seat)
                && f.reason().equals("unsupported_upper_rim")),findings.toString());
        var allowed=Set.of(com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(-40,63));
        assertTrue(RoofSurfaceContinuityAudit.inspectAll(semantic,patches,damaged,offset,Set.of(),allowed).isEmpty());
    }

    @Test void doubleEaveRejectsDetachedUpperCourseAndExcessHeight() {
        var semantic=tiered("hip",0,"");
        var intact=new RoofGenerator().generate(semantic);
        for (int y : new int[]{13,15}) {
            var damaged=new ArrayList<>(intact);
            damaged.add(new BlockPatch(BlockPatch.PLACE,-3,y,21,"minecraft:stone"));
            var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,damaged,damaged,BlockPos.ORIGIN,Set.of());
            String expected=y==13 ? "disconnected_upper_riser" : "upper_tier_overrun";
            assertTrue(findings.stream().anyMatch(f -> f.reason().equals(expected)),findings.toString());
        }
    }

    @Test void flattenedUpperTierRequiresAnUnclippedDomain() {
        var semantic=tiered("hip",0,"");
        var flat=new RoofGenerator().generate(semantic).stream().map(p ->
                new BlockPatch(p.action(),p.dx(),Math.min(10,p.dy()),p.dz(),p.targetBlock())).toList();
        var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,flat,flat,BlockPos.ORIGIN,Set.of());
        assertEquals(List.of("flat_upper_tier"),findings.stream().map(f -> f.reason()).toList());
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,flat,BlockPos.ORIGIN,
                Set.of(new BlockPos(3,0,21))).isEmpty());
    }

    @Test void sharedFacesAreSymmetricAndExcludeEdges() {
        var full=List.of(new Box(0,0,0,1,1,1));
        var bottom=List.of(new Box(0,0,0,1,0.5,1));
        var top=List.of(new Box(0,0.5,0,1,1,1));
        for (var dir : Direction.values()) {
            assertEquals(1.0,RoofSurfaceContinuityAudit.sharedFaceArea(full,full,dir),dir.name());
            assertEquals(RoofSurfaceContinuityAudit.sharedFaceArea(top,full,dir),
                    RoofSurfaceContinuityAudit.sharedFaceArea(full,top,dir.getOpposite()));
        }
        assertEquals(0,RoofSurfaceContinuityAudit.sharedFaceArea(top,bottom,Direction.EAST));
        assertTrue(RoofSurfaceContinuityAudit.touchesEdgeOrPoint(bottom,top,Direction.WEST));
        assertEquals(0,RoofSurfaceContinuityAudit.sharedFaceArea(bottom,top,Direction.UP));
    }

    @Test void doubleEaveSeatsNeedPositiveVerticalContact() {
        var semantic=tiered("hip",0,"");
        var patches=new ArrayList<>(new RoofGenerator().generate(semantic));
        var column=new BlockPos(-3,0,21);
        patches.add(new BlockPatch(BlockPatch.PLACE,-3,9,21,"minecraft:stone_brick_slab[type=bottom]"));
        var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,patches,patches,BlockPos.ORIGIN,Set.of());
        assertTrue(findings.stream().anyMatch(f -> f.column().equals(column)
                && f.reason().equals("detached_upper_seat")),findings.toString());
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of(column)).isEmpty());
        patches.add(new BlockPatch(BlockPatch.PLACE,-3,9,21,"minecraft:stone_brick_slab[type=top]"));
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of()).isEmpty());
        patches.add(new BlockPatch(BlockPatch.REMOVE,-3,9,21,"minecraft:air"));
        assertTrue(RoofSurfaceContinuityAudit.inspectAll(semantic,patches,patches,BlockPos.ORIGIN,Set.of())
                .stream().anyMatch(f -> f.reason().equals("missing_mid_eave")));
    }

    @Test void reversedLipStairsLoseTheirBearingFaceOnEverySide() {
        var semantic=tiered("xieshan",0,"");
        for (var dir : Direction.Type.HORIZONTAL) {
            var center=new BlockPos(3,9,21);
            var lip=center.offset(dir,switch(dir) {
                case EAST -> 6;
                case WEST -> 7;
                case NORTH -> 5;
                default -> 4;
            });
            var patches=new ArrayList<>(new RoofGenerator().generate(semantic));
            patches.add(new BlockPatch(BlockPatch.PLACE,lip.getX(),9,lip.getZ(),
                    "minecraft:stone_brick_stairs[facing="+dir.asString()+",half=bottom]"));
            var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,patches,patches,BlockPos.ORIGIN,Set.of());
            assertTrue(findings.stream().anyMatch(f -> f.reason().equals("detached_eave_lip")),dir+" "+findings);
            var excluded=new BlockPos(lip.getX(),0,lip.getZ());
            assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,patches,BlockPos.ORIGIN,Set.of(excluded)).isEmpty());
        }
    }

    @Test void upperRidgeCannotRestOnTheLowerHalfOfABackingCell() {
        var semantic=tiered("hip",0,"");
        var patches=new ArrayList<>(new RoofGenerator().generate(semantic));
        var ridge=new BlockPos(3,13,21);
        for (int y=12;y<=13;y++) {
            int level=y;
            assertTrue(patches.stream().anyMatch(p -> p.dx()==3 && p.dy()==level && p.dz()==21
                    && GeneratedSurfaceCapture.occupied(p)));
        }
        var missing = new ArrayList<>(patches);
        missing.add(new BlockPatch(BlockPatch.REMOVE,3,12,21,"minecraft:air"));
        var hole = RoofSurfaceContinuityAudit.inspectAll(semantic,missing,missing,BlockPos.ORIGIN,Set.of());
        assertTrue(hole.stream().anyMatch(f -> f.reason().equals("detached_upper_slope")
                && f.column().equals(ridge.withY(0))),hole.toString());
        assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,missing,BlockPos.ORIGIN,
                Set.of(ridge.withY(0))).isEmpty());
        patches.add(new BlockPatch(BlockPatch.REPLACE,3,12,21,"minecraft:stone_brick_slab[type=bottom]"));
        var findings=RoofSurfaceContinuityAudit.inspectAll(semantic,patches,patches,BlockPos.ORIGIN,Set.of());
        assertTrue(findings.stream().anyMatch(f -> f.reason().equals("detached_roof_course")
                && f.column().equals(ridge.withY(0))),findings.toString());
    }

    @Test void voxelContactReportUsesOnlyFinalStates() {
        var patches=new ArrayList<BlockPatch>();
        patches.add(new BlockPatch(BlockPatch.PLACE,0,0,0,"minecraft:stone"));
        patches.add(new BlockPatch(BlockPatch.PLACE,0,1,0,"minecraft:stone"));
        patches.add(new BlockPatch(BlockPatch.REPLACE,0,0,0,"minecraft:stone_slab[type=bottom]"));
        var report=RoofSurfaceContinuityAudit.inspectVoxelShapes(patches);
        assertEquals(2,report.totalOccupied());
        assertEquals(1,report.separatedAdjacentPairs());
        assertEquals(2,report.physicalFaceComponents());
        patches.add(new BlockPatch(BlockPatch.REPLACE,0,0,0,"minecraft:stone_slab[type=top]"));
        report=RoofSurfaceContinuityAudit.inspectVoxelShapes(patches);
        assertEquals(1,report.positiveAreaFaceContacts());
        assertEquals(1,report.physicalFaceComponents());
        patches.add(new BlockPatch(BlockPatch.REMOVE,0,1,0,"minecraft:air"));
        report=RoofSurfaceContinuityAudit.inspectVoxelShapes(patches);
        assertEquals(1,report.totalOccupied());
        assertEquals(0,report.adjacentPairs());
    }

    private SemanticComponent singlePitch(String type, int hang) {
        var c = new Component("ROOF","hall",new Vec3i(-8,6,10),new Dimensions(17,13,6),List.of(),
                Map.of("roof_type",type,"roof_height",6,"overhang",hang,"material","stone_brick_stairs"));
        return new SemanticComponent("ROOF",null,c);
    }

    @Test void equalHeightOpposingSlabsCannotUseBackingAsSurfaceContact() {
        var semantic = singlePitch("gable", 0);
        var patches = new ArrayList<>(new RoofGenerator().generate(semantic));
        int y = patches.stream().mapToInt(BlockPatch::dy).max().orElseThrow() + 1;
        for (int x = 0; x <= 1; x++) {
            patches.add(new BlockPatch(BlockPatch.PLACE, x, y - 1, 16, "minecraft:oak_planks"));
            patches.add(new BlockPatch(BlockPatch.PLACE, x, y, 16,
                    x == 0 ? "minecraft:oak_slab[type=bottom]" : "minecraft:oak_slab[type=top]"));
        }
        var findings = RoofSurfaceContinuityAudit.inspectAll(semantic, patches, patches, BlockPos.ORIGIN, Set.of());
        assertTrue(findings.stream().anyMatch(f -> "detached_slope_face".equals(f.reason())
                && f.column().equals(new BlockPos(0, 0, 16)) && f.neighbor().equals(new BlockPos(1, 0, 16))
                && f.contactY() == y));
    }

    @Test void singleSlopeChecksMissingRoofOwnedColumns() {
        for (var type : List.of("gable","xuanshan","xieshan","hip","cross_gable")) {
            var semantic = singlePitch(type,1);
            var intact = new RoofGenerator().generate(semantic);
            var gap = RoofSurfaceContinuityAudit.inspect(semantic,intact,BlockPos.ORIGIN,Set.of());
            assertTrue(gap.isEmpty(),type+" "+gap);
            var missing = new BlockPos(0,0,16);
            var damaged = intact.stream().filter(p -> p.dx()!=0 || p.dz()!=16).toList();
            var findings = RoofSurfaceContinuityAudit.inspectAll(semantic,damaged,damaged,BlockPos.ORIGIN,Set.of());
            assertTrue(findings.stream().anyMatch(f -> f.column().equals(missing)
                    && f.reason().equals("missing_column")),type);
            assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,damaged,BlockPos.ORIGIN,Set.of(missing)).isEmpty());
        }
    }

    @Test void singleSlopeDetectsLostBackingEvenWhenAdjacentHeightsDifferByOne() {
        for (var type : List.of("cross_gable","xuanshan","xieshan","gable","hip")) {
            var semantic = singlePitch(type,0);
            var intact = new RoofGenerator().generate(semantic);
            var tops = new TreeMap<BlockPos,Integer>();
            for (var p : intact) if (GeneratedSurfaceCapture.occupied(p))
                tops.merge(new BlockPos(p.dx(),0,p.dz()),p.dy(),Math::max);
            var low = tops.keySet().stream().filter(p -> Math.abs(p.getX())<7 && Math.abs(p.getZ()-16)<5
                    && tops.get(p.south())==tops.get(p)+1).findFirst().orElseThrow();
            var high = low.south();
            var gap = high.up(tops.get(low));
            var damaged = new ArrayList<>(intact);
            damaged.add(new BlockPatch(BlockPatch.REMOVE,gap.getX(),gap.getY(),gap.getZ(),"minecraft:air"));
            var findings = RoofSurfaceContinuityAudit.inspectAll(semantic,damaged,damaged,BlockPos.ORIGIN,Set.of());
            assertTrue(findings.stream().anyMatch(f -> f.reason().equals("detached_slope_face")
                    && (f.column().equals(high) || f.neighbor().equals(high))),type+" "+gap+" "+findings);
            assertTrue(RoofSurfaceContinuityAudit.inspect(semantic,damaged,BlockPos.ORIGIN,Set.of(high)).isEmpty());
        }
    }
}
