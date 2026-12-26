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
                new int[]{0,4,7,10,14},true,true,false,tops,Blocks.IRON_BARS.getDefaultState(),null,1,18,Map.of());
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
}
