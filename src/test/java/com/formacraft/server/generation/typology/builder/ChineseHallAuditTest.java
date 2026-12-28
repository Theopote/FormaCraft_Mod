package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.quality.BuildQualityIssue;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import com.formacraft.server.preview.PreviewStorage;
import com.formacraft.server.build.quality.BuildQualityReport;
import com.formacraft.common.build.GeneratedStructure;
import static org.junit.jupiter.api.Assertions.*;

class ChineseHallAuditTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos ORIGIN=new BlockPos(-33,71,28);
    private static final Map<String,Object> PARAMS=Map.of("anchorMode","corner","width",25,"depth",15,
            "baysX",5,"baySpansX","3,5,8,5,3","includeSubEaves",false,"roofRise",9,"roofType","wu_dian");

    @Test void courtyardCarriersSurviveClippingAndDeduplicateBeforePreviewLimit() {
        var routes=new CourtyardCirculation(9,9);
        routes.destination("正房",new CourtyardCirculation.Point(3,0,0),new CourtyardCirculation.Point(4,0,0));
        var cells=new ArrayList<PlannedBlock>();
        for(int x=-4;x<=4;x++) for(int z=-4;z<=4;z++)
            cells.add(new PlannedBlock(ORIGIN.add(x,0,z),Blocks.STONE.getDefaultState()));
        CourtyardPreview.attach(routes,cells,ORIGIN,new BlockPos(-3,0,0));
        assertEquals(9,cells.stream().filter(c->c.getSource()!=null
                && c.getSource().previewData() instanceof CourtyardPreview.Reference).count());
        assertTrue(HallGeometryAudit.preview(cells).summary().startsWith("已查1座院落"));
        cells.removeIf(c->c.getPos().getZ()!=ORIGIN.getZ());
        var copies=new ArrayList<PlannedBlock>();
        for(int i=0;i<9;i++) {
            copies.addAll(com.formacraft.server.preview.PreviewStructureShifter.shift(
                    new GeneratedStructure(null,ORIGIN,"",cells),16*i,0,0).getBlocks());
            if(i==7) assertTrue(HallGeometryAudit.preview(copies).summary().startsWith("已查8座院落"));
        }
        assertTrue(HallGeometryAudit.preview(copies).summary().startsWith("仅前8座院落"));
    }

    @Test void courtyardRoofGapsFollowFinalWritesAcrossShiftedCourts() {
        var generated=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",96,"courtyardCount",2,
                "includeGallery",true,"gallery",Map.of("roof_block","minecraft:bricks","pillar_block","minecraft:acacia_log"),
                "roomDefaults",Map.of("roof_block","minecraft:prismarine_bricks","roofType","xie_shan")),ORIGIN,null,null);
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(generated,9,4,-13);
        var cells=new ArrayList<>(shifted.getBlocks());
        var grid=new HashMap<BlockPos,BlockState>();
        cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
        var ridge=grid.keySet().stream().filter(p->grid.get(p).isOf(Blocks.BRICKS)
                && grid.getOrDefault(p.down(),Blocks.AIR.getDefaultState()).isOf(Blocks.BRICKS)).findFirst().orElseThrow();
        var crest=grid.keySet().stream().filter(p->grid.get(p).isOf(Blocks.PRISMARINE_BRICKS))
                .max(Comparator.comparingInt(BlockPos::getY)).orElseThrow();
        var holes=Map.of("回廊屋脊",ridge,"回廊屋面",ridge.down(),"房屋正脊",crest);
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("缺口")));
        holes.values().forEach(pos->cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState())));
        var notes=HallGeometryAudit.preview(cells).notes();
        holes.forEach((label,pos)->assertTrue(notes.stream().anyMatch(n->n.text().contains(label)
                && n.points().equals(List.of(pos))),label+" "+notes));
        holes.values().forEach(pos->cells.add(new PlannedBlock(pos,grid.get(pos))));
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("缺口")));
    }

    @Test void roofBreaksDistinguishGableHipAndCornerRidges() {
        for(String form:List.of("wu_dian","xie_shan","xuan_shan")) {
            var generated=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",64,"facing","east",
                    "roomDefaults",Map.of("roofType",form,"roofOverhang",2,"ridge_block","minecraft:gold_block")),
                    ORIGIN,null,null);
            var cells=new ArrayList<>(generated.getBlocks());
            var grid=new HashMap<BlockPos,BlockState>();
            cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
            grid.forEach((pos,state)->{
                if(state.isOf(Blocks.GOLD_BLOCK)) cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
            });
            var notes=HallGeometryAudit.preview(cells).notes();
            assertTrue(notes.stream().anyMatch(n->n.text().contains("正脊缺口")),form);
            assertTrue(notes.stream().anyMatch(n->n.text().contains("垂脊缺口")),form);
            assertEquals(form.equals("xie_shan"),notes.stream().anyMatch(n->n.text().contains("戗脊缺口")),form);
            assertFalse(notes.stream().anyMatch(n->n.text().contains("房屋屋面")),form);
            for(var note:notes) if(note.text().contains("脊缺口"))
                for(var pos:note.points()) assertTrue(grid.get(pos).isOf(Blocks.GOLD_BLOCK));
        }
    }

    @Test void materialWarningsRespectFinalWritesAndShapedRoofTiles() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("pillar_block","minecraft:acacia_log"),
                "roomDefaults",Map.of("ridge_block","minecraft:gold_block")),ORIGIN,null,null);
        var cells=new ArrayList<>(plan.getBlocks());
        var post=cells.stream().filter(c->c.getTargetState().isOf(Blocks.ACACIA_LOG))
                .map(PlannedBlock::getPos).findFirst().orElseThrow();
        var ridge=cells.stream().filter(c->c.getTargetState().isOf(Blocks.GOLD_BLOCK))
                .map(PlannedBlock::getPos).findFirst().orElseThrow();
        cells.add(new PlannedBlock(post,Blocks.WATER.getDefaultState()));
        cells.add(new PlannedBlock(ridge,Blocks.TORCH.getDefaultState()));
        var notes=HallGeometryAudit.preview(cells).notes();
        for(var pos:List.of(post,ridge)) assertTrue(notes.stream().anyMatch(n->n.priority()
                && n.text().contains("无碰撞体") && n.points().equals(List.of(pos))),notes.toString());
        cells.add(new PlannedBlock(post,Blocks.OAK_LOG.getDefaultState()));
        for(var tile:List.of(Blocks.OAK_STAIRS,Blocks.OAK_SLAB)) {
            cells.add(new PlannedBlock(ridge,tile.getDefaultState()));
            assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("无碰撞体")));
        }
    }

    @Test void hallFrameDecorationsAreNotEmptyRepairSlots() {
        var params=new HashMap<>(PARAMS);
        params.put("includeBrackets",true);
        params.put("roofOverhang",3);
        params.put("frameLevels",3);
        params.put("facing","SOUTH");
        var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        var beam=ORIGIN.add(8,6,3);
        var arm=ORIGIN.add(8,7,-1);
        for(var pos:List.of(beam,arm)) cells.add(new PlannedBlock(pos,Blocks.TORCH.getDefaultState()));
        var note=HallGeometryAudit.preview(cells).notes().stream()
                .filter(n->n.text().contains("无碰撞体")).findFirst().orElseThrow();
        assertEquals(Set.of(beam,arm),new HashSet<>(note.points()));
        assertTrue(note.priority());
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertTrue(review.before().issues().stream().anyMatch(i->i.code().equals("HALL_MATERIAL")));
        assertTrue(review.trials().stream().flatMap(t->t.edits().stream())
                .noneMatch(edit->edit.getPos().equals(beam) || edit.getPos().equals(arm)));
    }

    @Test void stairContactRequiresAreaRatherThanAnEdge() {
        var support=CourtyardPreview.Part.SUPPORT;
        var coverage=new CourtyardPreview.Coverage(Map.of(BlockPos.ORIGIN,support,BlockPos.ORIGIN.up(),support));
        var facing=net.minecraft.state.property.Properties.HORIZONTAL_FACING;
        var lower=Blocks.OAK_STAIRS.getDefaultState().with(facing,Direction.EAST);
        var upper=lower.with(net.minecraft.state.property.Properties.BLOCK_HALF,net.minecraft.block.enums.BlockHalf.TOP);
        for(var direction:List.of(Direction.EAST,Direction.WEST,Direction.NORTH,Direction.SOUTH)) {
            var cells=List.of(new PlannedBlock(ORIGIN,lower),new PlannedBlock(ORIGIN.up(),upper.with(facing,direction)));
            assertEquals(direction==Direction.WEST,coverage.check(cells,ORIGIN,null,0).contains("上下未接触"),
                    direction.toString());
        }
    }

    @Test void galleryContactFollowsSlabHalfAndThinPostsAfterReplacement() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("pillar_block","minecraft:acacia_log")),ORIGIN,null,null);
        var cells=new ArrayList<>(plan.getBlocks());
        var pos=cells.stream().filter(c->c.getTargetState().isOf(Blocks.ACACIA_LOG))
                .map(PlannedBlock::getPos).min(Comparator.comparingInt(BlockPos::getY)).orElseThrow().up();
        var slab=Blocks.OAK_SLAB.getDefaultState();
        for(var state:List.of(slab,slab.with(net.minecraft.state.property.Properties.SLAB_TYPE,
                net.minecraft.block.enums.SlabType.TOP))) {
            cells.add(new PlannedBlock(pos,state));
            var notes=HallGeometryAudit.preview(cells).notes();
            assertTrue(notes.stream().anyMatch(n->n.priority() && n.text().contains("上下未接触")
                    && n.points().equals(List.of(pos))),notes.toString());
        }
        cells.add(new PlannedBlock(pos,Blocks.END_ROD.getDefaultState().with(
                net.minecraft.state.property.Properties.FACING,Direction.UP)));
        var thin=HallGeometryAudit.preview(cells).notes();
        assertTrue(thin.stream().anyMatch(n->!n.priority() && n.text().contains("接触面较窄")
                && n.points().equals(List.of(pos))),thin.toString());
        cells.add(new PlannedBlock(pos,Blocks.OAK_LOG.getDefaultState()));
        cells.add(new PlannedBlock(pos.up(3),slab));
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊支承")));
    }

    @Test void shiftedGalleryChecksEverySupportLevelAfterFinalWrites() {
        var generated=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",96,"courtyardCount",2,
                "includeGallery",true,"gallery",Map.of("pillar_block","minecraft:acacia_log")),ORIGIN,null,null);
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(generated,-11,6,13);
        var cells=new ArrayList<>(shifted.getBlocks());
        var base=cells.stream().filter(c->c.getTargetState().isOf(Blocks.ACACIA_LOG))
                .map(PlannedBlock::getPos).min(Comparator.comparingInt(BlockPos::getY)).orElseThrow().down();
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊支承")));
        for(int y=0;y<=5;y++) {
            var pos=base.up(y);
            cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
            var note=HallGeometryAudit.preview(cells).notes().stream()
                    .filter(n->n.text().contains("回廊支承")).findFirst().orElseThrow();
            assertEquals(List.of(pos),note.points());
            cells.add(new PlannedBlock(pos,Blocks.STONE.getDefaultState()));
        }
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊支承")));
    }

    @Test void courtyardMarkerFollowsPreviewShiftAndDisappearsWhenCleared() {
        var routes=new CourtyardCirculation(7,1);
        routes.destination("正房",new CourtyardCirculation.Point(2,0,0),new CourtyardCirculation.Point(3,0,0));
        var cells=new ArrayList<PlannedBlock>();
        for(int x=-3;x<=3;x++) cells.add(new PlannedBlock(ORIGIN.add(x,0,0),Blocks.STONE.getDefaultState()));
        CourtyardPreview.attach(routes,cells,ORIGIN,new BlockPos(-3,0,0));
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(
                new GeneratedStructure(null,ORIGIN,"",cells),-8,5,12);
        var preview=new ArrayList<>(shifted.getBlocks());
        var obstruction=ORIGIN.add(-9,7,12);
        preview.add(new PlannedBlock(obstruction,Blocks.OAK_LOG.getDefaultState()));
        var feedback=HallGeometryAudit.preview(preview);
        assertTrue(feedback.summary().contains("受阻 1"));
        assertTrue(feedback.notes().getFirst().priority());
        assertEquals(List.of(obstruction),feedback.notes().getFirst().points());
        preview.add(new PlannedBlock(obstruction,Blocks.AIR.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(preview).notes().isEmpty());
        assertTrue(HallGeometryAudit.preview(preview).summary().contains("已铺通 1/1"));
    }

    @Test void outlineTracksCarvedAndReclosedDoorway() {
        var hall=TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null);
        var cells=new ArrayList<>(hall.getBlocks());
        var door=ORIGIN.add(12,3,14);
        var outline=com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(cells);
        assertFalse(outline.stream().anyMatch(b->door.equals(b.pos)));
        cells.add(new PlannedBlock(door,Blocks.STONE.getDefaultState()));
        var closed=com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(cells);
        assertTrue(closed.stream().anyMatch(b->door.equals(b.pos)));
        assertTrue(HallGeometryAudit.preview(cells).notes().getFirst().points().contains(door));
    }

    @Test void coverageIgnoresIntentionalTierOpeningsAndFlushGables() {
        for(String form:List.of("wu_dian","xie_shan","xuan_shan","ying_shan"))
            for(boolean two:List.of(false,true)) {
                var params=new HashMap<>(PARAMS);
                params.put("roofType",form);
                params.put("doubleEaves",two);
                params.put("roofOverhang",3);
                params.put("roofCurve",100);
                params.put("roofCornerLift",form.equals("wu_dian")||form.equals("xie_shan")?3:0);
                var hall=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
                assertFalse(hall.getDescription().contains("屋面需复核"),hall.getDescription());
            }
    }

    @Test void missingSlopeTileIsDetectedAndRestoredAfterTranslationWithoutChangingTheRidge() {
        for(String form:List.of("wu_dian","xie_shan","xuan_shan")) {
            var params=new HashMap<>(PARAMS);
            params.put("roofType",form);
            var hall=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
            var moved=com.formacraft.server.preview.PreviewStructureShifter.shift(hall,-7,4,8);
            var origin=moved.getOrigin();
            var cells=new ArrayList<>(moved.getBlocks());
            var tile=cells.stream().filter(c->!c.getTargetState().isAir()
                    && c.getPos().getX()==origin.getX()+12 && c.getPos().getZ()==origin.getZ()+3)
                    .max(Comparator.comparingInt(c->c.getPos().getY())).orElseThrow();
            var pos=tile.getPos();
            assertTrue(pos.getY()>origin.getY()+9 && pos.getY()<origin.getY()+18);
            cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
            var review=HallRepairReview.prepare(cells).orElseThrow();
            assertTrue(review.before().issues().stream().noneMatch(i->i.code().equals("HALL_HEIGHT")));
            var trial=review.trials().stream().filter(t->t.code().equals("HALL_ROOF")).findFirst().orElseThrow();
            assertEquals(1,trial.changed());
            assertEquals(0,trial.remaining());
            assertEquals(pos,trial.first());
            assertEquals(tile.getTargetState(),trial.edits().getFirst().getTargetState());
            assertTrue(cells.getLast().getTargetState().isAir());
            cells.add(tile);
            assertTrue(HallGeometryAudit.preview(cells).notes().stream().noneMatch(n->n.points().contains(pos)));
        }
    }

    @Test void tallWindowAuditChecksUpperRowsAndExcludesDoorway() {
        var params=new HashMap<>(PARAMS);
        params.put("hallHeight",12);
        var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        assertTrue(HallGeometryAudit.preview(cells).notes().isEmpty());
        var rear=ORIGIN.add(2,6,0);
        var side=ORIGIN.add(24,7,2);
        for(var p:List.of(rear,side)) cells.add(new PlannedBlock(p,Blocks.STONE.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream()
                .anyMatch(note->Set.copyOf(note.points()).equals(Set.of(rear,side))));
        var trial=HallRepairReview.prepare(cells).orElseThrow().trials().stream()
                .filter(item->item.code().equals("HALL_WINDOW")).findFirst().orElseThrow();
        assertEquals(2,trial.changed());
        assertEquals(0,trial.remaining());
    }

    @Test void missingFloorCannotMaskBrokenColumnAndBeamSeat() {
        var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        for(int y:new int[]{2,4,6}) cells.add(new PlannedBlock(ORIGIN.add(8,y,7),Blocks.AIR.getDefaultState()));
        var original=List.copyOf(cells);
        var review=HallRepairReview.prepare(cells).orElseThrow();
        var support=review.trials().stream().filter(t->t.code().equals("HALL_SUPPORT")).findFirst().orElseThrow();
        assertEquals(2,support.changed());
        assertEquals(0,support.remaining());
        assertTrue(review.trials().stream().anyMatch(t->t.code().equals("HALL_FLOOR") && t.changed()==1));
        assertEquals(original,cells);
    }

    @Test void previewFlagsDamagedStairsAndBlockedHeadroomAtExactPositions() {
        var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        var missing=ORIGIN.add(9,0,17);
        var reversed=ORIGIN.add(10,1,16);
        var blocked=ORIGIN.add(11,2,17);
        cells.add(new PlannedBlock(missing,Blocks.AIR.getDefaultState()));
        cells.add(new PlannedBlock(reversed,Blocks.STONE_BRICK_STAIRS.getDefaultState()
                .with(net.minecraft.state.property.Properties.HORIZONTAL_FACING,Direction.SOUTH)));
        cells.add(new PlannedBlock(blocked,Blocks.STONE.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(note->note.priority()
                && Set.copyOf(note.points()).equals(Set.of(missing,reversed,blocked))));
    }

    @Test void stairTrialRestoresTreadsPostsAndClearanceWithoutWideningTheEntrance() {
        var params=new HashMap<>(PARAMS);
        params.put("includeStairRailings",true);
        params.put("stair_post_block","minecraft:polished_andesite");
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            params.put("facing",facing.name());
            var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
            var expected=new HashMap<BlockPos,BlockState>();
            for(var p:List.of(ORIGIN.add(9,0,17),ORIGIN.add(8,2,17),ORIGIN.add(16,2,16),
                    ORIGIN.add(10,1,16),ORIGIN.add(11,2,17))) {
                var pos=TailiangTimberHallBuilder.rotate(p,ORIGIN,facing);
                var state=cells.stream().filter(c->c.getPos().equals(pos)).reduce((a,b)->b).orElseThrow().getTargetState();
                expected.put(pos,state);
                cells.add(new PlannedBlock(pos,state.isAir()?Blocks.STONE.getDefaultState():Blocks.AIR.getDefaultState()));
            }
            var original=List.copyOf(cells);
            var trial=HallRepairReview.prepare(cells).orElseThrow().trials().stream()
                    .filter(t->t.code().equals("HALL_STEPS")).findFirst().orElseThrow();
            assertEquals(0,trial.remaining());
            assertEquals(5,trial.changed());
            for(var edit:trial.edits()) assertEquals(expected.remove(edit.getPos()),edit.getTargetState());
            assertTrue(expected.isEmpty());
            assertEquals(original,cells);
        }
    }

    @Test void previewRechecksConvertedCellsAndShiftsEvidenceWithTheHall() {
        var hall=TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null);
        var patches=com.formacraft.common.typology.TypologyPatchBridge.toBlockPatches(hall,ORIGIN);
        var target=ORIGIN.add(17,3,-9);
        var converted=com.formacraft.server.network.PlanPatchConverter.convert(patches,target);
        var cells=new ArrayList<>(converted.blocks());
        var healthy=HallGeometryAudit.preview(cells);
        assertTrue(healthy.summary().contains("287/287"),healthy.summary());
        assertTrue(healthy.notes().isEmpty(),healthy.toString());
        var blocked=target.add(12,3,14);
        cells.add(new PlannedBlock(blocked,Blocks.STONE.getDefaultState()));
        var bad=HallGeometryAudit.preview(cells);
        assertTrue(bad.notes().getFirst().priority());
        assertEquals(List.of(blocked),bad.notes().getFirst().points());
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(
                new com.formacraft.common.build.GeneratedStructure(null,target,"",cells),-8,5,12);
        var moved=HallGeometryAudit.preview(shifted.getBlocks());
        assertEquals(List.of(blocked.add(-8,5,12)),moved.notes().getFirst().points());
        assertEquals(com.formacraft.common.preview.HallFeedback.EMPTY,HallGeometryAudit.preview(List.of()));
    }

    @Test void boundedTrialRestoresWideGateWithoutMutatingThePreview() {
        var cells=new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        assertTrue(HallRepairReview.prepare(cells).orElseThrow().trials().isEmpty());
        for(int x=9;x<=15;x++) for(int y=3;y<=4;y++)
            cells.add(new PlannedBlock(ORIGIN.add(x,y,14),Blocks.STONE.getDefaultState()));
        var original=List.copyOf(cells);
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(0,review.before().reachable());
        var trial=review.trials().getFirst();
        assertEquals("HALL_GATE",trial.code());
        assertEquals(14,trial.changed());
        assertEquals(0,trial.remaining());
        assertEquals(287,trial.reachable());
        assertTrue(review.summary("HALL_GATE").contains("AI 建议"));
        assertTrue(review.summary("invented").contains("本地试算"));
        assertFalse(review.summary("NONE").contains("试算后"));
        assertFalse(review.diagnostic().toString().contains("-33"));
        assertEquals(original,cells);
        cells.addAll(original);
        assertTrue(HallRepairReview.prepare(cells).isEmpty());
    }

    @Test void shiftedPreviewUsesItsOriginalWindowAndPillarLocations() {
        var hall=TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null);
        var moved=com.formacraft.server.preview.PreviewStructureShifter.shift(hall,-7,4,8);
        var cells=new ArrayList<>(moved.getBlocks());
        var origin=moved.getOrigin();
        var window=origin.add(2,5,0);
        var support=origin.add(8,4,7);
        cells.add(new PlannedBlock(window,Blocks.STONE.getDefaultState()));
        cells.add(new PlannedBlock(support,Blocks.AIR.getDefaultState()));
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(2,review.trials().size());
        for(var t:review.trials()) {
            assertEquals(t.code().equals("HALL_WINDOW")?window:support,t.first());
            assertEquals(1,t.changed());
            assertEquals(0,t.remaining());
        }
    }

    @Test void guardRequiresStrictImprovementWithoutTradeoffs() {
        var issue=new BuildQualityIssue(com.formacraft.server.build.quality.BuildQualitySeverity.WARNING,
                "HALL_GATE","gate","hall_final",2,List.of());
        var other=new BuildQualityIssue(com.formacraft.server.build.quality.BuildQualitySeverity.WARNING,
                "HALL_WINDOW","window","hall_final",1,List.of());
        var before=new HallGeometryAudit.Result(300,30,20,List.of(issue));
        assertFalse(HallRepairReview.improves(before,before,"HALL_GATE"));
        assertFalse(HallRepairReview.improves(before,new HallGeometryAudit.Result(300,30,21,List.of(other)),"HALL_GATE"));
        assertFalse(HallRepairReview.improves(before,new HallGeometryAudit.Result(300,30,19,List.of()),"HALL_GATE"));
        assertTrue(HallRepairReview.improves(before,new HallGeometryAudit.Result(300,30,30,List.of()),"HALL_GATE"));
    }

    private GeneratedStructure blockedPreview() {
        var hall=TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null);
        var cells=new ArrayList<>(hall.getBlocks());
        cells.add(new PlannedBlock(ORIGIN.add(12,3,14),Blocks.STONE.getDefaultState()));
        return new GeneratedStructure(null,ORIGIN,"original",cells).withAssetLock("sample")
                .withSurfaceChecks(List.of(new GeneratedStructure.SurfaceCheck(2,3,4,5)));
    }

    @Test void comparisonCannotBuildAndAdoptionRequiresFreshTokenAndSecondConfirmation() {
        var id=UUID.randomUUID();
        var dim=net.minecraft.util.Identifier.ofVanilla("overworld");
        try {
            var original=blockedPreview();
            var old=PreviewStorage.storeStructureAtomic(id,dim,original,"bound-assets",true);
            var snapshot=PreviewStorage.captureSnapshotByUuid(id);
            var trial=HallRepairReview.prepare(original.getBlocks()).orElseThrow().trials().getFirst();
            var candidate=HallRepairReview.candidate(original,trial).orElseThrow();
            assertEquals("sample",candidate.getAssetLockId());
            assertEquals(original.getSurfaceChecks(),candidate.getSurfaceChecks());
            assertTrue(HallGeometryAudit.preview(candidate.getBlocks()).notes().isEmpty());
            var first=PreviewStorage.offerHallChoice(id,old.generation(),trial);
            var report=new BuildQualityReport();
            assertFalse(PreviewStorage.adoptHallChoice(id,first.token(),original,candidate,report));
            var next=PreviewStorage.toggleHallChoice(id,first.token());
            assertNull(PreviewStorage.toggleHallChoice(id,first.token()));
            assertNull(PreviewStorage.confirmAndConsumeAtomic(id,dim,snapshot));
            assertEquals(snapshot.digest(),PreviewStorage.captureSnapshotByUuid(id).digest());
            var rejected=new BuildQualityReport();
            rejected.add(com.formacraft.server.build.quality.BuildQualitySeverity.ERROR,"ERROR","reject");
            assertFalse(PreviewStorage.adoptHallChoice(id,next.token(),original,candidate,rejected));
            assertTrue(PreviewStorage.adoptHallChoice(id,next.token(),original,candidate,report));
            assertFalse(PreviewStorage.adoptHallChoice(id,next.token(),original,candidate,report));
            assertNull(PreviewStorage.confirmAndConsumeAtomic(id,dim,snapshot));
            var current=PreviewStorage.captureSnapshotByUuid(id);
            assertTrue(current.generation()>snapshot.generation());
            assertEquals("bound-assets",current.snapshotFingerprint());
            assertTrue(current.requireSnapshotIdentity());
            assertSame(candidate,PreviewStorage.confirmAndConsumeAtomic(id,dim,current));
        } finally { PreviewStorage.clear(id); }
    }

    @Test void discardKeepsOriginalAndReplacingPreviewInvalidatesPendingChoice() {
        var id=UUID.randomUUID();
        var dim=net.minecraft.util.Identifier.ofVanilla("overworld");
        try {
            var original=blockedPreview();
            var meta=PreviewStorage.storeStructureAtomic(id,dim,original,"",false);
            var trial=HallRepairReview.prepare(original.getBlocks()).orElseThrow().trials().getFirst();
            var choice=PreviewStorage.offerHallChoice(id,meta.generation(),trial);
            var toggled=PreviewStorage.toggleHallChoice(id,choice.token());
            var back=PreviewStorage.toggleHallChoice(id,toggled.token());
            assertFalse(back.repaired());
            assertFalse(PreviewStorage.dismissHallChoice(id,toggled.token()));
            assertTrue(PreviewStorage.dismissHallChoice(id,back.token()));
            assertEquals(meta.structureDigest(),PreviewStorage.captureSnapshotByUuid(id).digest());
            choice=PreviewStorage.offerHallChoice(id,meta.generation(),trial);
            PreviewStorage.storeStructureAtomic(id,dim,original,"",false);
            assertNull(PreviewStorage.toggleHallChoice(id,choice.token()));
            assertNull(PreviewStorage.offerHallChoice(id,meta.generation(),trial));
        } finally { PreviewStorage.clear(id); }
    }

    @Test void repairCannotReinsertFilteredCells() {
        var original=blockedPreview();
        var clipped=new ArrayList<>(original.getBlocks());
        clipped.removeIf(b->b.getPos().equals(ORIGIN.add(2,5,0)));
        var structure=new GeneratedStructure(null,ORIGIN,"clipped",clipped);
        var trial=HallRepairReview.prepare(clipped).orElseThrow().trials().stream()
                .filter(t->t.code().equals("HALL_WINDOW")).findFirst().orElseThrow();
        assertTrue(HallRepairReview.candidate(structure,trial).isEmpty());
    }

    @Test void healthyModelsReportPhysicalClearanceInEveryDirection() {
        for(var facing:List.of("NORTH","SOUTH","WEST","EAST")) for(boolean two:List.of(false,true)) {
            var p=new HashMap<>(PARAMS);
            p.put("facing",facing);
            p.put("doubleEaves",two);
            p.put("includeSubEaves",true);
            p.put("includeRidgeCaps",true);
            p.put("includeFlyingRafters",true);
            p.put("includeBargeboards",true);
            p.put("includeEntranceSteps",!two);
            p.put("anchorMode",two?"center":"corner");
            var generated=TailiangTimberHallBuilder.generateWithAudit(p,ORIGIN,null,null);
            var desc=generated.structure().getDescription();
            assertEquals(287,generated.audit().reachable());
            assertTrue(generated.audit().issues().isEmpty(),desc);
            assertTrue(desc.endsWith("室内净空287格，入口可达287格"),desc);
        }
    }

    @Test void omittedFeaturesDoNotProduceWarnings() {
        var p=new HashMap<>(PARAMS);
        p.put("roofType","none");
        p.put("includeEntrance",false);
        p.put("includeWindows",false);
        p.put("includeInteriorColumns",false);
        p.put("includeTimberFrame",false);
        var desc=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
        assertTrue(desc.endsWith("室内净空299格，入口可达未检查"),desc);
    }

    @Test void detectsFaultsAfterLastWriteWithoutChangingThePlan() {
        var blocks=new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        var tops=new HashMap<BlockPos,Integer>();
        for(int x:new int[]{3,8,16,21}) for(int z:new int[]{4,7,10}) tops.put(ORIGIN.add(x,3,z),6);
        var layout=new HallGeometryAudit.Layout(ORIGIN,Direction.SOUTH,0,2,new int[]{0,3,8,16,21,24},
                new int[]{0,4,7,10,14},true,true,false,tops,Blocks.IRON_BARS.getDefaultState(),null,1,18,Map.of(),Map.of(),null,null);
        var stone=Blocks.STONE.getDefaultState();
        var air=Blocks.AIR.getDefaultState();
        var gate=ORIGIN.add(12,3,14);
        blocks.add(new PlannedBlock(gate,stone));
        blocks.add(new PlannedBlock(gate,air));
        assertTrue(HallGeometryAudit.inspect(blocks,layout).issues().isEmpty());
        for(int x=9;x<=15;x++) for(int h=3;h<=4;h++)
            blocks.add(new PlannedBlock(ORIGIN.add(x,h,14),stone));
        blocks.add(new PlannedBlock(ORIGIN.add(8,4,7),air));
        blocks.add(new PlannedBlock(ORIGIN.add(2,5,0),stone));
        blocks.add(new PlannedBlock(ORIGIN.add(5,2,2),air));
        blocks.add(new PlannedBlock(ORIGIN.add(1,4,6),stone));
        blocks.add(new PlannedBlock(ORIGIN.add(12,24,6),stone));
        blocks.add(new PlannedBlock(ORIGIN.add(0,0,0),air));
        var copy=List.copyOf(blocks);
        var result=HallGeometryAudit.inspect(blocks,layout);
        assertEquals(copy,blocks);
        assertEquals(0,result.reachable());
        assertEquals(285,result.clear());
        var byCode=new HashMap<String,BuildQualityIssue>();
        result.issues().forEach(issue->byCode.put(issue.code(),issue));
        assertEquals(Set.of("HALL_GATE","HALL_WINDOW","HALL_FLOOR","HALL_OBSTRUCTION","HALL_HEIGHT",
                "HALL_DISCONNECTED","HALL_ACCESS","HALL_SUPPORT","HALL_FOOTPRINT"),byCode.keySet());
        assertEquals(14,byCode.get("HALL_GATE").affectedCount());
        assertEquals(8,byCode.get("HALL_GATE").positions().size());
        assertEquals(new BuildQualityIssue.Position(-25,75,35),byCode.get("HALL_SUPPORT").positions().getFirst());
    }

    @Test void lostFrameCellsAreLocatedAfterRotationAndShiftWithoutRebuildingTheHall() {
        for (var direction : List.of(Direction.SOUTH, Direction.NORTH, Direction.WEST, Direction.EAST)) {
            var params = new HashMap<>(PARAMS);
            params.put("facing",direction.name());
            params.put("frameLevels",3);
            var hall = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
            var moved = com.formacraft.server.preview.PreviewStructureShifter.shift(hall,-7,4,8);
            var cells = new ArrayList<>(moved.getBlocks());
            var pos = TailiangTimberHallBuilder.rotate(ORIGIN.add(8,6,3),ORIGIN,direction).add(-7,4,8);
            var beam = cells.stream().filter(c -> c.getPos().equals(pos)).reduce((a,b)->b).orElseThrow();
            assertTrue(beam.getTargetState().isOf(Blocks.DARK_OAK_LOG));
            cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
            var original = List.copyOf(cells);
            assertTrue(HallGeometryAudit.preview(cells).notes().stream()
                    .anyMatch(n -> n.priority() && n.points().contains(pos)));
            var trial = HallRepairReview.prepare(cells).orElseThrow().trials().stream()
                    .filter(t -> t.code().equals("HALL_FRAME")).findFirst().orElseThrow();
            assertEquals(1,trial.changed());
            assertEquals(0,trial.remaining());
            assertEquals(pos,trial.first());
            assertEquals(beam.getTargetState(),trial.edits().getFirst().getTargetState());
            assertEquals(original,cells);
            cells.add(beam);
            assertTrue(HallGeometryAudit.preview(cells).notes().stream().noneMatch(n -> n.points().contains(pos)));
        }
    }

    @Test void frameReviewRestoresColumnHeadArmShortPostAndPaintFromFinalStates() {
        var params = new HashMap<>(PARAMS);
        params.put("includeBrackets",true);
        params.put("includeBeamPainting",true);
        params.put("beam_paint_block","minecraft:birch_log");
        params.put("roofOverhang",3);
        params.put("frameLevels",3);
        params.put("facing","SOUTH");
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        var expected = new HashMap<BlockPos,BlockState>();
        for (var p : List.of(ORIGIN.add(8,8,0), ORIGIN.add(8,7,-1), ORIGIN.add(8,6,2),
                ORIGIN.add(1,8,0), ORIGIN.add(8,5,0))) {
            var state = cells.stream().filter(c -> p.equals(c.getPos())).reduce((a,b)->b).orElseThrow().getTargetState();
            assertFalse(state.isAir());
            expected.put(p,state);
            cells.add(new PlannedBlock(p,Blocks.AIR.getDefaultState()));
        }
        var review = HallRepairReview.prepare(cells).orElseThrow();
        var trial = review.trials().stream().filter(t -> t.code().equals("HALL_FRAME")).findFirst().orElseThrow();
        assertEquals(expected.size(),trial.changed());
        assertEquals(0,trial.remaining());
        for (var edit : trial.edits()) assertEquals(expected.get(edit.getPos()),edit.getTargetState());
    }

    @Test void clippedBeamIsReportedButCannotBeReinsertedByAdoption() {
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        var pos = ORIGIN.add(8,6,3);
        assertTrue(cells.removeIf(c -> c.getPos().equals(pos)));
        var clipped = new GeneratedStructure(null,ORIGIN,"clipped",cells);
        var trial = HallRepairReview.prepare(cells).orElseThrow().trials().stream()
                .filter(t -> t.code().equals("HALL_FRAME")).findFirst().orElseThrow();
        assertEquals(pos,trial.first());
        assertTrue(HallRepairReview.candidate(clipped,trial).isEmpty());
    }

    @Test void disabledBracketsDoNotGeneratePhantomRepairs() {
        var params = new HashMap<>(PARAMS);
        params.put("includeBrackets",false);
        params.put("includeTimberFrame",false);
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        cells.add(new PlannedBlock(ORIGIN.add(8,6,3),Blocks.AIR.getDefaultState()));
        cells.add(new PlannedBlock(ORIGIN.add(8,7,-1),Blocks.AIR.getDefaultState()));
        assertTrue(HallRepairReview.prepare(cells).orElseThrow().before().issues().stream()
                .noneMatch(i -> i.code().equals("HALL_FRAME")));
    }

    private static Map<String,Object> transferHall() {
        return new HashMap<>(Map.of("width",25,"depth",25,"baysX",3,"baySpansX","5,14,5",
                "frameLevels",3,"doubleEaves",true,"roofType","wu_dian","roofRise",12,
                "anchorMode","corner","facing","SOUTH"));
    }

    @Test void absentOriginalSeatCannotHideBehindAnIntactRoofOrMiddlePost() {
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(transferHall(),ORIGIN,null,null).getBlocks());
        var ref = cells.stream().filter(c -> c.getSource()!=null)
                .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow();
        var l = ref.layout();
        var frame = new HashMap<>(l.frameCells());
        // Simulate a generator that never emitted the left front crown post at all.
        for (int y=9;y<14;y++) {
            var pos = ORIGIN.add(6,y,6);
            assertNotNull(frame.remove(pos.subtract(ORIGIN)));
            cells.removeIf(c -> c.getPos().equals(pos));
            cells.add(new PlannedBlock(ORIGIN.add(12,y,6),Blocks.OAK_LOG.getDefaultState()));
        }
        var initial = new HallGeometryAudit.Layout(l.origin(),l.facing(),l.porch(),l.floor(),l.xs(),l.zs(),
                l.entrance(),l.steps(),l.stairRails(),l.columnTops(),l.window(),l.mullion(),l.windowRows(),
                l.peak(),l.roofCells(),frame,l.bearingRing(),l.singleEave());
        var issues = HallGeometryAudit.inspect(cells,initial).issues();
        assertTrue(issues.stream().noneMatch(i -> i.code().equals("HALL_FRAME")));
        var issue = issues.stream().filter(i -> i.code().equals("HALL_BEARING")).findFirst().orElseThrow();
        assertEquals(1,issue.affectedCount());
        assertEquals(List.of(new BuildQualityIssue.Position(-27,85,34)), issue.positions());
    }

    @Test void halfSlabDoesNotBridgeAFullPostAndCannotTriggerAnInventedRepair() {
        var params = transferHall();
        for (var facing : List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            params.put("facing",facing.name());
            var hall = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
            var moved = com.formacraft.server.preview.PreviewStructureShifter.shift(hall,-7,4,8);
            var cells = new ArrayList<>(moved.getBlocks());
            var pos = TailiangTimberHallBuilder.rotate(ORIGIN.add(6,11,6),ORIGIN,facing).add(-7,4,8);
            cells.add(new PlannedBlock(pos,Blocks.OAK_SLAB.getDefaultState()));
            var review = HallRepairReview.prepare(cells).orElseThrow();
            var issue = review.before().issues().stream().filter(i -> i.code().equals("HALL_BEARING"))
                    .findFirst().orElseThrow();
            assertEquals(1,issue.affectedCount());
            assertTrue(review.trials().stream().noneMatch(t -> t.code().equals("HALL_BEARING")));
            cells.add(new PlannedBlock(pos,Blocks.DARK_OAK_LOG.getDefaultState()));
            assertTrue(HallRepairReview.prepare(cells).orElseThrow().before().issues().stream()
                    .noneMatch(i -> i.code().equals("HALL_BEARING")));
        }
    }

    @Test void ringCheckHonorsFrameOptOutAndOneToFourTransferLevels() {
        var params = transferHall();
        for (int levels=1;levels<=4;levels++) {
            params.put("frameLevels",levels);
            params.put("includeInteriorColumns",false);
            var result = TailiangTimberHallBuilder.generateWithAudit(params,ORIGIN,null,null);
            assertTrue(result.audit().issues().stream().noneMatch(i -> i.code().equals("HALL_BEARING")),
                    result.audit().summary());
        }
        params.put("includeTimberFrame",false);
        assertTrue(TailiangTimberHallBuilder.generateWithAudit(params,ORIGIN,null,null).audit().issues()
                .stream().noneMatch(i -> i.code().equals("HALL_BEARING")));
    }

    @Test void intactUpperFrameCannotHangFromRoofWhenAllColumnFeetAreLost() {
        var params = transferHall();
        params.put("includeInteriorColumns",false);
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        // Retain infill walls and roof. Replace just the load-bearing column feet.
        var ref = cells.stream().filter(c -> c.getSource()!=null)
                .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow();
        var l = ref.layout();
        for (int x : l.xs()) for (int z : l.zs()) {
            if (x==0 || x==24 || z==0 || z==24)
                cells.add(new PlannedBlock(l.at(x,3,z),Blocks.OAK_SLAB.getDefaultState()));
        }
        var issue = HallGeometryAudit.inspect(cells,l).issues().stream()
                .filter(i -> i.code().equals("HALL_BEARING")).findFirst().orElseThrow();
        assertEquals(4,issue.affectedCount());
    }

    @Test void singleEaveBearingsFollowRoofFormProjectionAndFrameDepth() {
        for (var form : List.of("wu_dian","xie_shan","xuan_shan")) {
            for (int levels : new int[]{1,3,4}) for (boolean porch : List.of(false,true)) {
                var params = new HashMap<>(PARAMS);
                params.put("roofType",form);
                params.put("frameLevels",levels);
                params.put("includeSubEaves",porch);
                params.put("roofOverhang",levels==1 ? (form.equals("xuan_shan") ? 1 : 0) : 3);
                params.put("subEavesDepth",2);
                params.put("roofCornerLift",levels==1 || form.equals("xuan_shan") ? 0 : 2);
                params.put("includeBrackets",true);
                var result = TailiangTimberHallBuilder.generateWithAudit(params,ORIGIN,null,null);
                assertTrue(result.audit().issues().stream().noneMatch(i -> i.code().equals("HALL_BEARING")),
                        params+" "+result.audit().issues());
            }
        }
    }

    @Test void singleEaveCrownPostNeedsFullContactInAllDirections() {
        for (var facing : List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            for (var form : List.of("wu_dian","xie_shan","xuan_shan")) {
                var params = new HashMap<>(PARAMS);
                params.put("facing",facing.name());
                params.put("roofType",form);
                params.put("frameLevels",3);
                var original = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
                var cells = new ArrayList<>(com.formacraft.server.preview.PreviewStructureShifter
                        .shift(original,4,7,-2).getBlocks());
                var pos = TailiangTimberHallBuilder.rotate(ORIGIN.add(8,9,4),ORIGIN,facing).add(4,7,-2);
                var post = cells.stream().filter(c -> c.getPos().equals(pos)).reduce((a,b)->b).orElseThrow();
                assertTrue(post.getTargetState().isOf(Blocks.DARK_OAK_LOG));
                cells.add(new PlannedBlock(pos,Blocks.OAK_SLAB.getDefaultState()));
                var review = HallRepairReview.prepare(cells).orElseThrow();
                var issue = review.before().issues().stream().filter(i -> i.code().equals("HALL_BEARING"))
                        .findFirst().orElseThrow();
                assertEquals(List.of(new BuildQualityIssue.Position(pos.getX(),pos.getY(),pos.getZ())),issue.positions());
                cells.add(post);
                assertTrue(HallRepairReview.prepare(cells).orElseThrow().before().issues().stream()
                        .noneMatch(i -> i.code().equals("HALL_BEARING")));
            }
        }
    }

    @Test void liftedCornerSeatMustTouchTheActualUnderside() {
        for (String form : List.of("wu_dian","xie_shan")) for (boolean porch : List.of(false,true)) {
            var params = new HashMap<>(PARAMS);
            params.put("roofType",form);
            params.put("roofOverhang",3);
            params.put("roofCornerLift",2);
            params.put("includeBrackets",true);
            params.put("includeSubEaves",porch);
            params.put("subEavesDepth",2);
            var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
            var ref = cells.stream().filter(c -> c.getSource()!=null)
                    .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                    .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow();
            var l = ref.layout();
            var corner = l.at(-3,0,-3);
            int bottom = l.roofCells().keySet().stream().map(l.origin()::add)
                    .filter(p -> p.getX()==corner.getX() && p.getZ()==corner.getZ())
                    .mapToInt(BlockPos::getY).min().orElseThrow();
            var pos = corner.up(bottom-corner.getY()-1);
            cells.add(new PlannedBlock(pos,Blocks.OAK_SLAB.getDefaultState()));
            var issue = HallGeometryAudit.inspect(cells,l).issues().stream()
                    .filter(i -> i.code().equals("HALL_BEARING")).findFirst().orElseThrow();
            assertEquals(List.of(new BuildQualityIssue.Position(pos.getX(),pos.getY(),pos.getZ())),issue.positions());
        }
    }

    @Test void shiftedPorchPostCannotBorrowSupportFromTheAdjacentArchitrave() {
        var params = new HashMap<>(PARAMS);
        params.put("includeSubEaves",true);
        params.put("subEavesDepth",2);
        params.put("includeBrackets",true);
        params.put("facing","SOUTH");
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
        // The central bay starts at x=8, offset two cells from the porch corner.
        var post = ORIGIN.add(10,5,18);
        var state = cells.stream().filter(c -> c.getPos().equals(post)).reduce((a,b)->b).orElseThrow();
        assertTrue(state.getTargetState().isOf(Blocks.DARK_OAK_LOG));
        cells.add(new PlannedBlock(post,Blocks.OAK_SLAB.getDefaultState()));
        var issue = HallRepairReview.prepare(cells).orElseThrow().before().issues().stream()
                .filter(i -> i.code().equals("HALL_BEARING")).findFirst().orElseThrow();
        assertEquals(List.of(new BuildQualityIssue.Position(post.getX(),post.getY(),post.getZ())),issue.positions());
    }
}
