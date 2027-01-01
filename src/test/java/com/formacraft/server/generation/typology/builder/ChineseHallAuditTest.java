package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.preview.HallFeedback;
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

    @Test void threeWideEntranceUsesEveryClearLaneAcrossRotatedCourts() {
        for (var side : List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)) {
            boolean eastWest = side.getAxis()==Direction.Axis.X;
            var params = Map.<String,Object>of("width",eastWest?96:56,"depth",eastWest?56:96,
                    "courtyardCount",3,"includeGallery",true,"paveCourtyard",true,"facing",side.asString());
            var plan = CourtyardCompoundBuilder.generate(params,ORIGIN,null,null);
            var cells = new ArrayList<>(plan.getBlocks());
            var centre = ORIGIN.offset(side,side.getDirection()==Direction.AxisDirection.POSITIVE?46:47).up();
            var across = side.rotateYClockwise();
            cells.add(new PlannedBlock(centre,Blocks.STONE.getDefaultState()));
            for (int sign : new int[]{-1,1}) {
                var edge = centre.offset(across,sign);
                cells.add(new PlannedBlock(edge,Blocks.STONE.getDefaultState()));
                var feedback = HallGeometryAudit.preview(cells);
                assertTrue(feedback.summary().contains("已铺通 10/10"),side+" "+feedback.summary());
                cells.add(new PlannedBlock(edge,Blocks.AIR.getDefaultState()));
            }
            for (int sign : new int[]{-1,1})
                cells.add(new PlannedBlock(centre.offset(across,sign).up(),Blocks.STONE.getDefaultState()));
            assertTrue(HallGeometryAudit.preview(cells).summary().contains("受阻 10"),side.toString());
        }
    }

    @Test void intactCourtyardMatrixKeepsRoutesAndFrameAcrossRotations() {
        var failures=new ArrayList<String>();
        for(boolean gallery:List.of(true,false))
        for(int count=1;count<=3;count++) {
            int width=count==1?49:56, depth=count==1?64:96;
            for(String form:List.of("ying_shan","xuan_shan","wu_dian","xie_shan","mixed")) {
                String reference=null;
                for(String facing:List.of("north","east","south","west")) {
                    boolean swap=facing.equals("east") || facing.equals("west");
                    var room=new HashMap<String,Object>(Map.of("roofType",form.equals("mixed")?"ying_shan":form,"roofOverhang",count==3?1:2,
                            "bracket_stair_block","minecraft:oak_stairs"));
                    if(form.equals("wu_dian") || form.equals("xie_shan")) room.put("roofCornerLift",2);
                    var rooms=new HashMap<String,Object>();
                    rooms.put("main_hall",Map.of("plinthHeight",2));
                    if(form.equals("mixed")) {
                        rooms.put("main_hall",Map.of("plinthHeight",2,"roofType","wu_dian","roofCornerLift",2));
                        rooms.put("left_wing",Map.of("roofType","xuan_shan","plinthHeight",1));
                        rooms.put("right_wing",Map.of("roofType","xie_shan","roofCornerLift",1));
                    }
                    String key=count+" "+form+" "+facing+" gallery="+gallery;
                    var params=Map.<String,Object>of("width",swap?depth:width,"depth",swap?width:depth,
                            "courtyardCount",count,"includeGallery",gallery,"facing",facing,"roomDefaults",room,
                            "rooms",rooms);
                    long start=System.nanoTime();
                    var plan=CourtyardCompoundBuilder.generate(params,ORIGIN,null,null);
                    long built=System.nanoTime();
                    var feedback=HallGeometryAudit.preview(plan.getBlocks());
                    long checked=System.nanoTime();
                    var review=HallRepairReview.prepare(plan.getBlocks()).orElseThrow();
                    long end=System.nanoTime();
                    if(Boolean.getBoolean("formacraft.benchmark")) System.out.printf(Locale.ROOT,"CourtBench %s %d %.2f %.2f %.2f%n",key,plan.getBlocks().size(),
                            (built-start)/1e6,(checked-built)/1e6,(end-checked)/1e6);
                    if(form.equals("mixed")) {
                        var original=new HashMap<BlockPos,BlockState>();
                        plan.getBlocks().forEach(c->original.put(c.getPos(),c.getTargetState()));
                        var repeat=new HashMap<BlockPos,BlockState>();
                        CourtyardCompoundBuilder.generate(params,ORIGIN,null,null).getBlocks()
                                .forEach(c->repeat.put(c.getPos(),c.getTargetState()));
                        assertTrue(original.equals(repeat),key+" repeat");
                        var anchor=plan.getBlocks().stream().filter(c->c.getSource()!=null
                                && c.getSource().previewData() instanceof CourtyardPreview.Reference).findFirst().orElseThrow();
                        var court=((CourtyardPreview.Reference)anchor.getSource().previewData()).at(anchor.getPos());
                        var ridge=court.coverage().originals().keySet().stream()
                                .filter(p->court.coverage().part(p)==CourtyardPreview.Part.MAIN)
                                .max(Comparator.comparingInt(BlockPos::getY)).orElseThrow();
                        var pos=court.origin().add(ridge);
                        var cells=new ArrayList<>(plan.getBlocks());
                        cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
                        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->
                                n.text().contains("正脊缺口") && n.points().equals(List.of(pos))),key);
                        var trial=HallRepairReview.prepare(cells).orElseThrow().trials().getFirst();
                        assertEquals("HALL_ROOF",trial.code(),key);
                        assertEquals(1,trial.changed(),key);
                        var restored=HallRepairReview.candidate(new GeneratedStructure(null,ORIGIN,"",cells),trial).orElseThrow();
                        var result=new HashMap<BlockPos,BlockState>();
                        restored.getBlocks().forEach(c->result.put(c.getPos(),c.getTargetState()));
                        assertTrue(original.equals(result),key+" repair");
                    }
                    if(reference==null) reference=feedback.summary();
                    int destinations=1+3*count;
                    if(!feedback.summary().contains("已铺通 "+destinations+"/"+destinations)
                            || !feedback.notes().isEmpty() || !feedback.summary().equals(reference)
                            || !review.before().issues().isEmpty() || !review.trials().isEmpty())
                        failures.add(key+" "+feedback.summary()+" "+feedback.notes());
                }
            }
        }
        assertTrue(failures.isEmpty(),()->failures.size()+" cases: "+String.join("\n",failures));
    }

    @Test void previewSharesLimitedSlotsAcrossStructuresAfterPrioritizingFaults() {
        var busy=new ArrayList<HallFeedback.Note>();
        var advice=new HallFeedback.Note(false,"ordinary",List.of());
        busy.add(advice);
        for(int i=0;i<HallFeedback.MAX_NOTES;i++)
            busy.add(new HallFeedback.Note(true,"first "+i,List.of(ORIGIN.up(i))));
        var later=new HallFeedback.Note(true,"second",List.of(ORIGIN.east()));
        var last=new HallFeedback.Note(true,"third",List.of(ORIGIN.south()));
        var notes=HallGeometryAudit.previewNotes(List.of(busy,List.of(),List.of(later),List.of(last)));
        assertEquals(HallFeedback.MAX_NOTES,notes.size());
        assertEquals(List.of(busy.get(1),later,last,busy.get(2)),notes.subList(0,4));
        assertTrue(notes.stream().allMatch(HallFeedback.Note::priority));
        assertEquals(List.of(later,advice),HallGeometryAudit.previewNotes(List.of(List.of(advice),List.of(later))));
    }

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

    @Test void cornerBeamChecksBothAxesWithoutCountingTheJointTwice() {
        var corner=BlockPos.ORIGIN.up(ChineseCourtyardGalleryGenerator.BEAM_Y);
        var beam=CourtyardPreview.Part.BEAM;
        var coverage=new CourtyardPreview.Coverage(Map.of(corner,CourtyardPreview.Part.SUPPORT,
                corner.east(),beam,corner.south(),beam));
        var lower=Blocks.OAK_SLAB.getDefaultState();
        var upper=lower.with(net.minecraft.state.property.Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP);
        var joint=ORIGIN.add(corner);
        var cells=new ArrayList<>(List.of(new PlannedBlock(joint,lower),
                new PlannedBlock(joint.east(),upper),new PlannedBlock(joint.south(),upper)));
        var notes=new ArrayList<com.formacraft.common.preview.HallFeedback.Note>();
        coverage.check(cells,ORIGIN,notes,1);
        assertEquals(1,notes.size());
        assertEquals(Set.of(joint,joint.east(),joint.south()),new HashSet<>(notes.getFirst().points()));
        cells.add(new PlannedBlock(joint,Blocks.OAK_LOG.getDefaultState()));
        assertEquals("",coverage.check(cells,ORIGIN,null,1));
        cells.add(new PlannedBlock(joint.east(),Blocks.TORCH.getDefaultState()));
        String result=coverage.check(cells,ORIGIN,null,1);
        assertTrue(result.contains("无碰撞体"));
        assertFalse(result.contains("侧面未接触"));
    }

    @Test void raisedGalleryChecksOnlyBuiltBeamsAfterShift() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",49,"depth",64,"includeGallery",true,
                "roomDefaults",Map.of("plinthHeight",2),
                "gallery",Map.of("beam_block","minecraft:birch_log","pillar_block","minecraft:acacia_log")),
                ORIGIN,null,null);
        var cells=new ArrayList<>(com.formacraft.server.preview.PreviewStructureShifter
                .shift(plan,7,3,-11).getBlocks());
        var grid=new HashMap<BlockPos,BlockState>();
        cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
        var pos=grid.keySet().stream().filter(p->grid.get(p).isOf(Blocks.BIRCH_LOG)
                && grid.get(p.down()).isAir()).findFirst().orElseThrow();
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊横梁")));
        cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊横梁缺口")
                && n.points().equals(List.of(pos))));
        cells.add(new PlannedBlock(pos,grid.get(pos)));
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("回廊横梁")));
    }

    @Test void intactEavesRespectRoofFormAndOptionalBrackets() {
        for(String form:List.of("xuan_shan","wu_dian","xie_shan","ying_shan")) {
            var options=new HashMap<String,Object>(Map.of("roofType",form,"roofOverhang",2));
            if(!form.equals("ying_shan")) options.put("bracket_stair_block","minecraft:oak_stairs");
            if(form.equals("wu_dian")) options.put("roofCornerLift",2);
            var plan=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",64,"roomDefaults",options,
                    "includeGallery",true),ORIGIN,null,null);
            var notes=HallGeometryAudit.preview(plan.getBlocks()).notes();
            assertFalse(notes.stream().anyMatch(n->n.text().contains("檐下")),form+" "+notes);
        }
    }

    @Test void projectingBracketsRequireSideAndUpperContactAfterShift() {
        for(String facing:List.of("north","east","south","west")) {
            var plan=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",64,"facing",facing,
                    "roomDefaults",Map.of("roofType","xie_shan","roofOverhang",3,"roofCornerLift",2,
                            "bracket_stair_block","minecraft:oak_stairs","beam_block","minecraft:birch_log")),
                    ORIGIN,null,null);
            var cells=new ArrayList<>(com.formacraft.server.preview.PreviewStructureShifter
                    .shift(plan,9,3,-5).getBlocks());
            var grid=new HashMap<BlockPos,BlockState>();
            cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
            var face=net.minecraft.state.property.Properties.HORIZONTAL_FACING;
            var tip=grid.keySet().stream().filter(p->grid.get(p).isOf(Blocks.OAK_STAIRS))
                    .filter(p->grid.getOrDefault(p.offset(grid.get(p).get(face)),Blocks.AIR.getDefaultState())
                            .isOf(Blocks.BIRCH_LOG)).findFirst().orElseThrow();
            var arm=tip.offset(grid.get(tip).get(face));
            assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("檐下支承")),facing);
            cells.add(new PlannedBlock(arm,Blocks.AIR.getDefaultState()));
            assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("檐下支承缺口")
                    && n.points().contains(arm)),facing);
            cells.add(new PlannedBlock(arm,grid.get(arm)));
            cells.add(new PlannedBlock(tip,Blocks.OAK_SLAB.getDefaultState()));
            assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("檐下支承上下")
                    && n.points().contains(tip)),facing);
            cells.add(new PlannedBlock(arm,Blocks.OAK_SLAB.getDefaultState().with(
                    net.minecraft.state.property.Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP)));
            assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("檐下支承侧面")
                    && n.points().contains(arm)),facing);
        }
    }

    @Test void upperSlabUnderFlushPostCannotAnchorAFrame() {
        var zero=BlockPos.ORIGIN;
        var coverage=new CourtyardPreview.Coverage(Map.of(zero,CourtyardPreview.Part.POST,
                zero.up(),CourtyardPreview.Part.POST,zero.up(2),CourtyardPreview.Part.EAVE_RING));
        var wood=Blocks.OAK_LOG.getDefaultState();
        var upper=Blocks.STONE_SLAB.getDefaultState().with(net.minecraft.state.property.Properties.SLAB_TYPE,
                net.minecraft.block.enums.SlabType.TOP);
        var cells=new ArrayList<>(List.of(new PlannedBlock(ORIGIN,upper),
                new PlannedBlock(ORIGIN.up(),wood),new PlannedBlock(ORIGIN.up(2),wood)));
        String text=coverage.check(cells,ORIGIN,null,1);
        assertTrue(text.contains("柱脚未接触院坪基准面"),text);
        assertTrue(text.contains("未连到柱脚"),text);
        cells.add(new PlannedBlock(ORIGIN,Blocks.STONE.getDefaultState()));
        assertEquals("",coverage.check(cells,ORIGIN,null,1));
    }

    @Test void raisedFoundationsDistinguishInteriorVoidsFromLostFootings() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",96,"depth",56,"courtyardCount",2,
                "includeGallery",true,"facing","east","rooms",Map.of("main_hall",Map.of(
                "plinthHeight",2,"pillar_block","minecraft:acacia_log","foundation_block","minecraft:gold_block"))),
                ORIGIN,null,null);
        var cells=new ArrayList<>(com.formacraft.server.preview.PreviewStructureShifter
                .shift(plan,7,3,-11).getBlocks());
        var grid=new HashMap<BlockPos,BlockState>();
        cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
        int grade=ORIGIN.getY()+3;
        var feet=grid.keySet().stream().filter(p->p.getY()==grade+3 && grid.get(p).isOf(Blocks.ACACIA_LOG))
                .map(p->p.down(3)).toList();
        assertTrue(feet.size()>=4);
        var inside=grid.keySet().stream().filter(p->p.getY()==grade+1 &&
                List.of(p,p.north(),p.south(),p.east(),p.west()).stream().allMatch(q->
                        grid.getOrDefault(q,Blocks.AIR.getDefaultState()).isOf(Blocks.GOLD_BLOCK))).findFirst().orElseThrow();
        cells.add(new PlannedBlock(inside,Blocks.AIR.getDefaultState()));
        var notes=HallGeometryAudit.preview(cells).notes();
        assertTrue(notes.stream().anyMatch(n->n.text().contains("台基内部缺口") && n.points().equals(List.of(inside))),notes.toString());
        assertFalse(notes.stream().anyMatch(n->n.text().contains("未连到柱脚")));
        cells.add(new PlannedBlock(inside,grid.get(inside)));
        for(var p:feet) cells.add(new PlannedBlock(p,Blocks.AIR.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("未连到柱脚")));
        for(var p:feet) cells.add(new PlannedBlock(p,Blocks.STONE_SLAB.getDefaultState()));
        var damaged=HallGeometryAudit.preview(cells).notes();
        assertTrue(damaged.stream().anyMatch(n->n.text().contains("柱下基础未填满")));
        assertTrue(damaged.stream().anyMatch(n->n.text().contains("未连到柱脚")));
        for(var p:feet) cells.add(new PlannedBlock(p,grid.get(p)));
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->
                n.text().contains("柱下基础") || n.text().contains("台基内部") || n.text().contains("未连到柱脚")));
    }

    @Test void raisedRoomCannotBorrowSupportFromRoofOrNeighbouringCourts() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",96,"depth",56,"courtyardCount",2,
                "includeGallery",true,"facing","east","roomDefaults",Map.of("bracket_stair_block","minecraft:oak_stairs"),
                "rooms",Map.of("main_hall",Map.of("plinthHeight",2,"pillar_block","minecraft:acacia_log"))),
                ORIGIN,null,null);
        var cells=new ArrayList<>(com.formacraft.server.preview.PreviewStructureShifter
                .shift(plan,7,3,-11).getBlocks());
        var grid=new HashMap<BlockPos,BlockState>();
        cells.forEach(c->grid.put(c.getPos(),c.getTargetState()));
        var feet=grid.keySet().stream().filter(p->p.getY()==ORIGIN.getY()+6
                && grid.get(p).isOf(Blocks.ACACIA_LOG)).toList();
        assertTrue(feet.size()>=4);
        var label="未连到柱脚";
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains(label)));
        var single=feet.getFirst();
        cells.add(new PlannedBlock(single,Blocks.OAK_SLAB.getDefaultState()));
        var partial=HallGeometryAudit.preview(cells).notes();
        assertTrue(partial.stream().anyMatch(n->n.text().contains("房屋柱身上下未接触")
                && n.points().equals(List.of(single))));
        assertFalse(partial.stream().anyMatch(n->n.text().contains(label)));
        for(var foot:feet) cells.add(new PlannedBlock(foot,Blocks.AIR.getDefaultState()));
        var notes=HallGeometryAudit.preview(cells).notes();
        assertTrue(notes.stream().anyMatch(n->n.priority() && n.text().contains(label) && !n.points().isEmpty()),notes.toString());
        for(var foot:feet) cells.add(new PlannedBlock(foot,Blocks.OAK_SLAB.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains(label)));
        for(var foot:feet) cells.add(new PlannedBlock(foot,grid.get(foot)));
        assertFalse(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains(label)));
    }

    @Test void courtyardTrialsRestoreOnlyTheirOriginalGroupAndKeepOtherDamageVisible() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",56,"depth",64,"includeGallery",true,
                "roomDefaults",Map.of("bracket_stair_block","minecraft:oak_stairs","roofOverhang",2),
                "rooms",Map.of("main_hall",Map.of("plinthHeight",2))),ORIGIN,null,null);
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(plan,-7,4,11);
        var cells=new ArrayList<>(shifted.getBlocks());
        var anchor=cells.stream().filter(c->c.getSource()!=null &&
                c.getSource().previewData() instanceof CourtyardPreview.Reference).findFirst().orElseThrow();
        var court=((CourtyardPreview.Reference)anchor.getSource().previewData()).at(anchor.getPos());
        var expected=new HashMap<BlockPos,BlockState>();
        var footing=court.coverage().originals().keySet().stream().filter(p->p.getY()==0
                && court.coverage().part(p)==CourtyardPreview.Part.FOOTING).findFirst().orElseThrow();
        var post=court.origin().add(footing.up(2));
        for(var part:List.of(CourtyardPreview.Part.FOOTING,CourtyardPreview.Part.EAVE,
                CourtyardPreview.Part.BEAM,CourtyardPreview.Part.MAIN,CourtyardPreview.Part.POST)) {
            var offset=court.coverage().originals().keySet().stream().filter(p->court.coverage().part(p)==part)
                    .filter(p->part!=CourtyardPreview.Part.FOOTING || p.equals(footing))
                    .filter(p->part!=CourtyardPreview.Part.POST || p.equals(footing.up(2)))
                    .filter(p->part!=CourtyardPreview.Part.EAVE || court.coverage().originals().get(p).isOf(Blocks.OAK_STAIRS))
                    .findFirst().orElseThrow();
            var pos=court.origin().add(offset);
            expected.put(pos,court.coverage().originals().get(offset));
            cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
        }
        var damaged=new GeneratedStructure(null,shifted.getOrigin(),"",cells);
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(3,review.trials().size(),review.toString());
        for(var trial:review.trials()) {
            boolean frame=trial.code().equals("HALL_FRAME");
            assertEquals(frame?1:0,trial.remaining());
            assertTrue(trial.edits().stream().noneMatch(edit->edit.getPos().equals(post)));
            var candidate=HallRepairReview.candidate(damaged,trial).orElseThrow();
            var after=HallRepairReview.prepare(candidate.getBlocks()).orElseThrow();
            assertEquals(frame?3:2,after.before().issues().size());
            if(trial.code().equals("HALL_FLOOR")) {
                var unlocked=after.trials().stream().filter(t->t.code().equals("HALL_FRAME")).findFirst().orElseThrow();
                assertEquals(0,unlocked.remaining());
                assertTrue(unlocked.edits().stream().anyMatch(edit->edit.getPos().equals(post)
                        && edit.getTargetState().equals(expected.get(post))));
            }
            for(var edit:trial.edits()) assertEquals(expected.remove(edit.getPos()),edit.getTargetState());
        }
        assertEquals(Set.of(post),expected.keySet());
    }

    @Test void courtyardTrialCannotSealTheOnlyEntrance() {
        var routes=new CourtyardCirculation(7,1);
        var room=new CourtyardCirculation.Point(2,0,0);
        routes.destination("正房",room,room);
        var cells=new ArrayList<PlannedBlock>();
        for(int x=-3;x<=3;x++) cells.add(new PlannedBlock(ORIGIN.add(x,0,0),Blocks.STONE.getDefaultState()));
        cells.add(new PlannedBlock(ORIGIN.up(),Blocks.OAK_LOG.getDefaultState()));
        var coverage=new CourtyardPreview.Coverage(Map.of(BlockPos.ORIGIN.up(),CourtyardPreview.Part.POST),cells,ORIGIN);
        CourtyardPreview.attach(routes,cells,ORIGIN,new BlockPos(-3,0,0),coverage);
        cells.add(new PlannedBlock(ORIGIN.up(),Blocks.AIR.getDefaultState()));
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(1,review.before().issues().size());
        assertTrue(review.trials().isEmpty());
    }

    @Test void diagonalEaveNeedsItsElbowBeforeTheTipAndRoof() {
        var targets=new LinkedHashMap<BlockPos,CourtyardPreview.Part>();
        var wood=Blocks.OAK_LOG.getDefaultState();
        var seat=BlockPos.ORIGIN.up();
        var elbow=seat.east();
        var tip=elbow.south();
        targets.put(BlockPos.ORIGIN,CourtyardPreview.Part.POST);
        targets.put(seat,CourtyardPreview.Part.EAVE_RING);
        targets.put(tip,CourtyardPreview.Part.EAVE);
        targets.put(elbow,CourtyardPreview.Part.EAVE);
        targets.put(tip.up(),CourtyardPreview.Part.CORNER);
        var cells=new ArrayList<PlannedBlock>();
        targets.keySet().forEach(p->cells.add(new PlannedBlock(ORIGIN.add(p),wood)));
        var coverage=new CourtyardPreview.Coverage(targets,cells,ORIGIN);
        var current=new HashMap<BlockPos,PlannedBlock>();
        cells.forEach(c->current.put(c.getPos(),c));
        current.remove(ORIGIN.add(elbow));
        assertTrue(coverage.repairOrder(ORIGIN,current,Set.of(tip.up())).isEmpty());
        current.put(ORIGIN.add(elbow),new PlannedBlock(ORIGIN.add(elbow),Blocks.AIR.getDefaultState()));
        assertEquals(List.of(elbow,tip),coverage.repairOrder(ORIGIN,current,
                new LinkedHashSet<>(List.of(tip,elbow))));
        current.put(ORIGIN.add(elbow),new PlannedBlock(ORIGIN.add(elbow),wood));
        assertEquals(List.of(tip.up()),coverage.repairOrder(ORIGIN,current,Set.of(tip.up())));
    }

    @Test void brokenSpanCannotBorrowSupportFromItsTilesAndRepairsOutward() {
        var routes=new CourtyardCirculation(96,15);
        var targets=new LinkedHashMap<BlockPos,CourtyardPreview.Part>();
        var cells=new ArrayList<PlannedBlock>();
        var wood=Blocks.OAK_LOG.getDefaultState();
        var air=Blocks.AIR.getDefaultState();
        for(int y=0;y<=4;y++) {
            var post=new BlockPos(0,y,0);
            targets.put(post,CourtyardPreview.Part.SUPPORT);
            cells.add(new PlannedBlock(ORIGIN.add(post),wood));
        }
        // Reverse the authored order, including a turn after the first four beam cells.
        var span=new ArrayList<BlockPos>();
        for(int i=1;i<=36;i++) span.add(new BlockPos(Math.max(0,i-4),4,Math.min(i,4)));
        for(var p:span.reversed()) {
            targets.put(p,CourtyardPreview.Part.BEAM);
            cells.add(new PlannedBlock(ORIGIN.add(p),wood));
            targets.put(p.up(),CourtyardPreview.Part.TILE);
            cells.add(new PlannedBlock(ORIGIN.add(p.up()),Blocks.BRICKS.getDefaultState()));
        }
        var coverage=new CourtyardPreview.Coverage(targets,cells,ORIGIN);
        CourtyardPreview.attach(routes,cells,ORIGIN,new BlockPos(-3,0,0),coverage);
        cells.add(new PlannedBlock(ORIGIN,air));
        for(var p:span) cells.add(new PlannedBlock(ORIGIN.add(p),air));
        var first=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(List.of("HALL_FLOOR"),first.trials().stream().map(HallRepairReview.Trial::code).toList());
        cells.add(new PlannedBlock(ORIGIN,wood));
        var trial=HallRepairReview.prepare(cells).orElseThrow().trials().getFirst();
        assertEquals(span.subList(0,32),trial.edits().stream().map(e->e.getPos().subtract(ORIGIN)).toList());
        cells.addAll(trial.edits());
        var tail=HallRepairReview.prepare(cells).orElseThrow().trials().getFirst();
        assertEquals(4,tail.changed());
        cells.addAll(tail.edits());
        cells.add(new PlannedBlock(ORIGIN,air));
        cells.add(new PlannedBlock(ORIGIN.add(span.getLast().up()),air));
        assertTrue(HallGeometryAudit.preview(cells).notes().stream().anyMatch(n->n.text().contains("未连到柱脚")));
        assertEquals(List.of("HALL_FLOOR"),HallRepairReview.prepare(cells).orElseThrow().trials()
                .stream().map(HallRepairReview.Trial::code).toList());
    }

    @Test void galleryStackRepairsFoundationBeforePostAndRoof() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("pillar_block","minecraft:acacia_log")),ORIGIN,null,null);
        var cells=new ArrayList<>(plan.getBlocks());
        var base=cells.stream().filter(c->c.getTargetState().isOf(Blocks.ACACIA_LOG))
                .map(PlannedBlock::getPos).min(Comparator.comparingInt(BlockPos::getY)).orElseThrow().down();
        for(int y:new int[]{5,4,2,0}) cells.add(new PlannedBlock(base.up(y),Blocks.AIR.getDefaultState()));
        var preview=new GeneratedStructure(null,ORIGIN,"",cells);
        for(String code:List.of("HALL_FLOOR","HALL_FRAME","HALL_ROOF")) {
            var review=HallRepairReview.prepare(preview.getBlocks()).orElseThrow();
            assertEquals(List.of(code),review.trials().stream().map(HallRepairReview.Trial::code).toList());
            var trial=review.trials().getFirst();
            if(code.equals("HALL_FRAME"))
                assertEquals(List.of(base.up(2),base.up(4)),trial.edits().stream().map(PlannedBlock::getPos).toList());
            preview=HallRepairReview.candidate(preview,trial).orElseThrow();
        }
        assertTrue(HallRepairReview.prepare(preview.getBlocks()).orElseThrow().before().issues().isEmpty());
    }

    @Test void galleryRepairIsBoundedAndRejectsCombinedCourts() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("roof_block","minecraft:bricks")),ORIGIN,null,null);
        var cells=new ArrayList<>(plan.getBlocks());
        var targets=cells.stream().filter(c->c.getTargetState().isOf(Blocks.BRICKS))
                .map(PlannedBlock::getPos).distinct().limit(100).toList();
        targets.forEach(pos->cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState())));
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(32,review.trials().getFirst().changed());
        assertTrue(review.before().issues().getFirst().positions().size()<=8);
        assertTrue(review.trials().getFirst().remaining()>0);
        cells.addAll(com.formacraft.server.preview.PreviewStructureShifter.shift(plan,100,0,0).getBlocks());
        assertTrue(HallRepairReview.prepare(cells).isEmpty());
    }

    @Test void galleryRepairUsesOnlyExplicitAirAndRechecksShiftedEdits() {
        var plan=CourtyardCompoundBuilder.generate(Map.of("width",48,"depth",64,"includeGallery",true,
                "gallery",Map.of("roof_block","minecraft:bricks")),ORIGIN,null,null);
        var shifted=com.formacraft.server.preview.PreviewStructureShifter.shift(plan,8,3,-6);
        var cells=new ArrayList<>(shifted.getBlocks());
        var ref=cells.stream().filter(c->c.getSource()!=null &&
                c.getSource().previewData() instanceof CourtyardPreview.Reference).findFirst().orElseThrow();
        var court=((CourtyardPreview.Reference)ref.getSource().previewData()).at(ref.getPos());
        var offsets=court.coverage().originals().keySet().stream().filter(p->
                court.coverage().part(p)==CourtyardPreview.Part.TILE || court.coverage().part(p)==CourtyardPreview.Part.RIDGE)
                .collect(java.util.stream.Collectors.toSet());
        var ridge=offsets.stream().filter(p->offsets.contains(p.down())).findFirst().orElseThrow();
        var pos=court.origin().add(ridge);
        var missingSeat=new ArrayList<>(cells);
        missingSeat.removeIf(c->c.getPos().equals(pos.down()));
        missingSeat.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
        assertTrue(HallRepairReview.prepare(missingSeat).orElseThrow().trials().isEmpty());
        var clipped=court.origin().add(offsets.stream().filter(p->!p.equals(ridge.down())
                && court.coverage().part(p)==CourtyardPreview.Part.TILE).findFirst().orElseThrow());
        var protectedPos=court.origin().add(offsets.stream().filter(p->!p.equals(ridge) &&
                !p.equals(ridge.down()) && !court.origin().add(p).equals(clipped)).findFirst().orElseThrow());
        cells.removeIf(c->c.getPos().equals(clipped));
        cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
        cells.add(new PlannedBlock(protectedPos,Blocks.GOLD_BLOCK.getDefaultState()));
        var damaged=new GeneratedStructure(null,shifted.getOrigin(),"",cells);
        var review=HallRepairReview.prepare(cells).orElseThrow();
        assertTrue(review.courtyard());
        assertEquals(1,review.trials().size());
        var trial=review.trials().getFirst();
        assertEquals(1,trial.remaining());
        assertEquals(1,trial.changed());
        assertEquals(pos,trial.first());
        assertTrue(review.summary("HALL_ROOF").contains("2 → 1"));
        assertTrue(review.summary("NONE").contains("保持原方案"));
        var repaired=HallRepairReview.candidate(damaged,trial).orElseThrow();
        var grid=new HashMap<BlockPos,BlockState>();
        repaired.getBlocks().forEach(c->grid.put(c.getPos(),c.getTargetState()));
        assertEquals(court.coverage().originals().get(ridge),grid.get(pos));
        assertFalse(grid.containsKey(clipped));
        assertTrue(grid.get(protectedPos).isOf(Blocks.GOLD_BLOCK));
        assertTrue(HallRepairReview.candidate(repaired,trial).isEmpty());
        assertEquals(1,HallRepairReview.prepare(damaged.getBlocks()).orElseThrow().trials().size());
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

    @Test void courtyardRouteFollowsFlushSurfacesAndDirectedStairs() {
        var routes = new CourtyardCirculation(7,1);
        routes.destination("正房",new CourtyardCirculation.Point(2,1,0),new CourtyardCirculation.Point(3,1,0));
        var cells = new ArrayList<PlannedBlock>();
        for (int x=-3;x<=3;x++)
            cells.add(new PlannedBlock(ORIGIN.add(x,x<0?0:1,0),Blocks.STONE.getDefaultState()));
        var stair = Blocks.OAK_STAIRS.getDefaultState().with(
                net.minecraft.state.property.Properties.HORIZONTAL_FACING,Direction.EAST);
        cells.add(new PlannedBlock(ORIGIN.up(),stair));
        CourtyardPreview.attach(routes,cells,ORIGIN,new BlockPos(-3,0,0));
        assertTrue(HallGeometryAudit.preview(cells).notes().isEmpty());
        var lower = Blocks.STONE_SLAB.getDefaultState();
        var upper = lower.with(net.minecraft.state.property.Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP);
        for (var pos : List.of(ORIGIN.west(),ORIGIN.east().up())) {
            cells.add(new PlannedBlock(pos,lower));
            var feedback = HallGeometryAudit.preview(cells);
            assertTrue(feedback.summary().contains("受阻 1"));
            assertEquals(List.of(pos),feedback.notes().getFirst().points());
            cells.add(new PlannedBlock(pos,Blocks.AIR.getDefaultState()));
            assertEquals(List.of(pos),HallGeometryAudit.preview(cells).notes().getFirst().points());
            cells.add(new PlannedBlock(pos,upper));
            assertTrue(HallGeometryAudit.preview(cells).notes().isEmpty(),"flush slab at "+pos);
        }
        for (var invalid : List.of(upper,stair.rotate(net.minecraft.util.BlockRotation.CLOCKWISE_180))) {
            cells.add(new PlannedBlock(ORIGIN.up(),invalid));
            assertTrue(HallGeometryAudit.preview(cells).summary().contains("受阻 1"));
        }
        cells.add(new PlannedBlock(ORIGIN.up(),stair));
        cells.add(new PlannedBlock(ORIGIN.west().up(3),Blocks.OAK_LOG.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).summary().contains("受阻 1"));
        cells.add(new PlannedBlock(ORIGIN.west().up(3),Blocks.AIR.getDefaultState()));
        assertTrue(HallGeometryAudit.preview(cells).notes().isEmpty());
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

    @Test void unevenEvenBayFacadeKeepsDoorAndColumnLinesClear() {
        for (boolean entrance : List.of(true,false)) {
            var params = new HashMap<>(PARAMS);
            params.put("baysX",4);
            params.put("baySpansX","3,9,6,6");
            params.put("includeEntrance",entrance);
            params.put("window_mullion_block","minecraft:birch_planks");
            params.put("facing","WEST");
            var cells = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks();
            var l = cells.stream().filter(c -> c.getSource()!=null)
                    .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                    .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow().layout();
            var states = new HashMap<BlockPos,BlockState>();
            for (var cell : cells) states.put(cell.getPos(),cell.getTargetState());
            var front = l.zs()[l.zs().length-1];
            for (int x = 0; x <= 24; x++) {
                var state = states.getOrDefault(l.at(x,l.floor()+3,front),Blocks.AIR.getDefaultState());
                if (Set.of(0,3,12,18,24).contains(x)) {
                    assertFalse(state.isAir() || state.isOf(Blocks.IRON_BARS) || state.isOf(Blocks.BIRCH_PLANKS));
                } else if (entrance && x>12 && x<18) {
                    assertTrue(state.isAir(),"blocked entry at " + x);
                } else {
                    assertTrue(state.isOf(Set.of(6,9,15,21).contains(x) ? Blocks.BIRCH_PLANKS : Blocks.IRON_BARS),
                            "incorrect facade cell at " + x);
                }
            }
        }
    }

    @Test void frontBoardRemainsContinuousWithoutAnOverlappingTransom() {
        for (var option : List.of("noTransom","includeEntrance","includeWindows","taller")) {
            var params = new HashMap<>(PARAMS);
            boolean taller = option.equals("taller");
            params.put("hallHeight",taller ? 8 : 7);
            params.put("doubleEaves",true);
            params.put("roofOverhang",1);
            params.put("facing","SOUTH");
            params.put("fascia_block","minecraft:birch_planks");
            if (!option.equals("noTransom")) params.put("transom_block","minecraft:iron_bars");
            if (option.startsWith("include")) params.put(option,false);
            var states = new HashMap<BlockPos,BlockState>();
            for (var cell : TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks())
                states.put(cell.getPos(),cell.getTargetState());
            for (int x=9;x<16;x++) {
                var pos = ORIGIN.add(x,taller ? 8 : 7,15);
                assertTrue(states.getOrDefault(pos,Blocks.AIR.getDefaultState()).isOf(Blocks.BIRCH_PLANKS),
                        "missing front board: " + option + " at " + pos);
            }
        }
    }

    @Test void loweredDoubleEaveFasciaLeavesAuthoredTransomVisible() {
        for (String facing : List.of("SOUTH","EAST")) {
            var params = new HashMap<>(PARAMS);
            params.put("hallHeight",7);
            params.put("doubleEaves",true);
            params.put("roofOverhang",1);
            params.put("facing",facing);
            params.put("fascia_block","minecraft:birch_planks");
            params.put("transom_block","minecraft:iron_bars");
            var cells = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks();
            var l = cells.stream().filter(c -> c.getSource()!=null)
                    .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                    .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow().layout();
            var states = new HashMap<BlockPos,BlockState>();
            for (var cell : cells) states.put(cell.getPos(),cell.getTargetState());
            int y = l.floor()+5;
            int z = l.zs()[l.zs().length-1];
            for (int x=9;x<16;x++) {
                assertTrue(states.get(l.at(x,y,z)).isOf(Blocks.IRON_BARS));
                assertTrue(states.getOrDefault(l.at(x,y,z+1),Blocks.AIR.getDefaultState()).isAir(),
                        "blocked transom at " + l.at(x,y,z+1));
                assertFalse(states.getOrDefault(l.at(x,y-1,z+1),Blocks.AIR.getDefaultState()).isAir());
            }
            assertTrue(states.get(l.at(7,y,z+1)).isOf(Blocks.BIRCH_PLANKS));
        }
    }

    @Test void latticeConnectionsFollowBothWallsAfterRotation() {
        for (var facing : List.of("SOUTH","WEST","NORTH","EAST")) {
            for (var material : List.of("minecraft:iron_bars","minecraft:oak_fence","minecraft:glass_pane")) {
                var params = new HashMap<>(PARAMS);
                params.put("facing",facing);
                params.put("window_block",material);
                var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks());
                var layout = cells.stream().filter(c -> c.getSource()!=null)
                        .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                        .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow().layout();
                assertTrue(HallGeometryAudit.inspect(cells,layout).issues().isEmpty(),facing + material);
                var rear = layout.at(1,layout.floor()+3,0);
                var side = layout.at(0,layout.floor()+3,1);
                for (var pos : List.of(rear,side)) {
                    var state = cells.stream().filter(c -> c.getPos().equals(pos)).reduce((a,b)->b)
                            .orElseThrow().getTargetState();
                    cells.add(new PlannedBlock(pos,state.rotate(net.minecraft.util.BlockRotation.CLOCKWISE_90)));
                }
                var trial = HallRepairReview.prepare(cells).orElseThrow().trials().stream()
                        .filter(t -> t.code().equals("HALL_WINDOW")).findFirst().orElseThrow();
                assertEquals(2,trial.changed());
                assertEquals(0,trial.remaining());
            }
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

    @Test void partialBlocksCannotReplaceInteriorPostOrItsBase() {
        var intact = TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks();
        for (int y : new int[]{2,3,4,6}) {
            var cells = new ArrayList<>(intact);
            var pos = ORIGIN.add(8,y,7);
            cells.add(new PlannedBlock(pos,Blocks.OAK_SLAB.getDefaultState()));
            var before = List.copyOf(cells);
            var review = HallRepairReview.prepare(cells).orElseThrow();
            String code = y == 2 ? "HALL_FLOOR" : "HALL_SUPPORT";
            assertTrue(review.before().issues().stream().anyMatch(issue -> issue.code().equals(code)
                    && issue.positions().contains(new BuildQualityIssue.Position(pos.getX(),pos.getY(),pos.getZ()))),
                    "unreported break at " + pos);
            assertEquals(before,cells);
        }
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

    @Test void finishedCeilingAndCaissonPreserveTheCentralPassage() {
        for (int height : new int[]{5,7,12}) for (var facing : List.of("NORTH","EAST")) {
            var params = new HashMap<>(PARAMS);
            params.put("baysZ",3);
            params.put("hallHeight",height);
            params.put("facing",facing);
            params.put("includeCeiling",true);
            params.put("includeCaisson",height>5);
            params.put("ceiling_block","minecraft:birch_planks");
            params.put("caisson_block","minecraft:gold_block");
            var cells = TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks();
            var l = cells.stream().filter(c -> c.getSource()!=null)
                    .map(c -> c.getSource().previewData()).filter(HallGeometryAudit.Reference.class::isInstance)
                    .map(HallGeometryAudit.Reference.class::cast).findFirst().orElseThrow().layout();
            var states = new HashMap<BlockPos,BlockState>();
            for (var cell : cells) states.put(cell.getPos(),cell.getTargetState());
            var audit = HallGeometryAudit.inspect(cells,l);
            assertEquals(audit.clear(),audit.reachable());
            int level = l.floor()+Math.max(4,height-3);
            for (int z=1;z<=14;z++) for (int h=1;h<=3;h++) {
                var pos = l.at(12,l.floor()+h,z);
                if (height==5 && h==3 && (z==l.zs()[1] || z==l.zs()[2])) {
                    assertTrue(l.frameCells().containsKey(pos.subtract(l.origin())));
                    continue;
                }
                assertTrue(states.getOrDefault(pos,Blocks.AIR.getDefaultState()).isAir(),"blocked at "+pos);
            }
            if (height==5) {
                assertTrue(states.get(l.at(12,level,7)).isOf(Blocks.BIRCH_PLANKS));
            } else {
                assertTrue(states.getOrDefault(l.at(12,level,7),Blocks.AIR.getDefaultState()).isAir());
                assertTrue(states.get(l.at(12,level,6)).isOf(Blocks.GOLD_BLOCK));
                assertTrue(states.get(l.at(12,level+1,7)).isOf(Blocks.BIRCH_PLANKS));
            }
        }
    }

    @Test void levelRouteRequiresFlushFloorAcrossGateAndAisle() {
        var cells = new ArrayList<>(TailiangTimberHallBuilder.generate(PARAMS,ORIGIN,null,null).getBlocks());
        var lower = Blocks.OAK_SLAB.getDefaultState();
        var upper = lower.with(net.minecraft.state.property.Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP);
        for (int x=9;x<=15;x++) cells.add(new PlannedBlock(ORIGIN.add(x,2,14),lower));
        var original = List.copyOf(cells);
        var review = HallRepairReview.prepare(cells).orElseThrow();
        assertEquals(0,review.before().reachable());
        var trial = review.trials().stream().filter(t -> t.code().equals("HALL_FLOOR")).findFirst().orElseThrow();
        assertEquals(7,trial.changed());
        assertEquals(287,trial.reachable());
        assertEquals(original,cells);
        for (int x=9;x<=15;x++) cells.add(new PlannedBlock(ORIGIN.add(x,2,14),upper));
        var centre = ORIGIN.add(12,2,7);
        for (var broken : List.of(lower,Blocks.OAK_FENCE.getDefaultState(),Blocks.IRON_BARS.getDefaultState())) {
            cells.add(new PlannedBlock(centre,broken));
            var result = HallRepairReview.prepare(cells).orElseThrow().before();
            assertEquals(286,result.clear());
            assertEquals(286,result.reachable());
        }
        cells.add(new PlannedBlock(centre,upper));
        var restored = HallRepairReview.prepare(cells).orElseThrow().before();
        assertEquals(287,restored.reachable());
        assertTrue(restored.issues().isEmpty());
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
            var tile = pos.up();
            var lower = Blocks.OAK_SLAB.getDefaultState();
            var upper = lower.with(net.minecraft.state.property.Properties.SLAB_TYPE, net.minecraft.block.enums.SlabType.TOP);
            var capital = l.origin().add(l.singleEave().columnSeats().get(0));
            var headTile = l.roofCells().keySet().stream().map(l.origin()::add)
                    .filter(p -> p.getX()==capital.getX() && p.getZ()==capital.getZ())
                    .min(java.util.Comparator.comparingInt(BlockPos::getY)).orElseThrow();
            for (var location : List.of(tile, headTile)) {
                cells.add(new PlannedBlock(location,upper));
                var gap = HallGeometryAudit.inspect(cells,l).issues().stream()
                        .filter(i -> i.code().equals("HALL_BEARING")).findFirst().orElseThrow();
                assertTrue(gap.positions().contains(new BuildQualityIssue.Position(
                        location.getX(),location.getY(),location.getZ())));
                for (var supported : List.of(lower, Blocks.OAK_STAIRS.getDefaultState())) {
                    cells.add(new PlannedBlock(location,supported));
                    assertTrue(HallGeometryAudit.inspect(cells,l).issues().stream()
                            .noneMatch(i -> i.code().equals("HALL_BEARING")));
                }
            }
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
