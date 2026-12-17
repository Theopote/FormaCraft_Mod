package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.quality.BuildQualityIssue;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChineseHallAuditTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos ORIGIN=new BlockPos(-33,71,28);
    private static final Map<String,Object> PARAMS=Map.of("anchorMode","corner","width",25,"depth",15,
            "baysX",5,"baySpansX","3,5,8,5,3","includeSubEaves",false,"roofRise",9,"roofType","wu_dian");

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
        for(int x:new int[]{3,8,16,21}) for(int z:new int[]{4,7,11}) tops.put(ORIGIN.add(x,3,z),6);
        var layout=new HallGeometryAudit.Layout(ORIGIN,Direction.SOUTH,0,2,new int[]{0,3,8,16,21,24},
                new int[]{0,4,7,11,14},true,true,tops,Blocks.IRON_BARS.getDefaultState(),18);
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
