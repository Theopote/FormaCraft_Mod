package com.formacraft.server.compiler;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.generation.structure.ChineseHallRoofGenerator;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChineseRoofFormsTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private Map<BlockPos,BlockState> roof(String form,int width,int depth,int rise) {
        return roof(form,width,depth,rise,new ChineseHallRoofGenerator.Shape(1,0,0));
    }
    private Map<BlockPos,BlockState> roof(String form,int width,int depth,int rise,ChineseHallRoofGenerator.Shape shape) {
        var blocks=new ArrayList<PlannedBlock>();
        ChineseHallRoofGenerator.generate(blocks,width,depth,0,form,rise,shape,
                Blocks.DEEPSLATE_TILES.getDefaultState(),Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState(),
                Blocks.RED_TERRACOTTA.getDefaultState());
        var states=new HashMap<BlockPos,BlockState>();
        blocks.forEach(b->states.put(b.getPos(),b.getTargetState()));
        return states;
    }
    @Test void slopeResetsInvertedCornerStairsBeforeRotation() {
        var cells=new ArrayList<PlannedBlock>();
        var stairs=Blocks.QUARTZ_STAIRS.getDefaultState()
                .with(net.minecraft.state.property.Properties.BLOCK_HALF,net.minecraft.block.enums.BlockHalf.TOP)
                .with(net.minecraft.state.property.Properties.STAIR_SHAPE,net.minecraft.block.enums.StairShape.OUTER_LEFT);
        ChineseHallRoofGenerator.hall(cells,25,15,0,"xuan_shan",8,
                new ChineseHallRoofGenerator.Shape(1,0,0),Blocks.BRICKS.getDefaultState(),
                stairs,Blocks.STONE.getDefaultState());
        var eave=cells.stream().filter(cell->cell.getPos().equals(new BlockPos(12,0,-1)))
                .findFirst().orElseThrow().getTargetState();
        assertEquals(Blocks.QUARTZ_STAIRS.getDefaultState().with(
                net.minecraft.state.property.Properties.HORIZONTAL_FACING,net.minecraft.util.math.Direction.SOUTH),eave);
    }

    @Test void gableFinishesStayOutsideTilesAndFollowBothRidgeEnds() {
        var tile=Blocks.STONE.getDefaultState();
        var ridge=Blocks.BRICKS.getDefaultState();
        var trim=Blocks.BIRCH_PLANKS.getDefaultState();
        for(String form:List.of("xie_shan","xuan_shan"))
            for(int[] size:List.of(new int[]{7,8},new int[]{8,7},new int[]{19,10},new int[]{20,15}))
                for(int e=0;e<=3;e++) for(int rise:new int[]{3,8,18}) for(int curve:new int[]{0,100}) {
                    int w=size[0],d=size[1];
                    var shape=new ChineseHallRoofGenerator.Shape(e,curve,e>0 && form.equals("xie_shan")?3:0);
                    var blocks=new ArrayList<PlannedBlock>();
                    var boards=new ArrayList<BlockPos>();
                    ChineseHallRoofGenerator.hall(blocks,w,d,0,form,rise,shape,tile,tile,tile,trim,boards,ridge);
                    var cells=new HashMap<BlockPos,BlockState>();
                    for(var b:blocks) assertNull(cells.put(b.getPos(),b.getTargetState()));
                    var plain=new ArrayList<PlannedBlock>();
                    ChineseHallRoofGenerator.hall(plain,w,d,0,form,rise,shape,tile,tile,tile);
                    assertEquals(plain.size(),cells.size());
                    for(var block:plain) assertTrue(cells.containsKey(block.getPos()));
                    var ends=ChineseHallRoofGenerator.hallRidgeEnds(form,w,d,e,rise);
                    assertEquals(2,ends.size());
                    for(var end:ends) assertEquals(ridge,cells.get(end));
                    var unique=new HashSet<>(boards);
                    assertEquals(boards.size(),unique.size());
                    int start=ends.getFirst().getX();
                    for(var p:boards) {
                        assertFalse(cells.containsKey(p));
                        int edge=form.equals("xie_shan")?start-1:start;
                        assertTrue(p.getX()==edge || p.getX()==w-1-edge);
                        assertTrue(unique.contains(new BlockPos(w-1-p.getX(),p.getY(),p.getZ())));
                        assertTrue(unique.contains(new BlockPos(p.getX(),p.getY(),d-1-p.getZ())));
                    }
                    for(var entry:cells.entrySet()) {
                        var p=entry.getKey();
                        if(entry.getValue().equals(trim)) {
                            int edge=form.equals("xie_shan")?start:0;
                            assertTrue(p.getX()==edge || p.getX()==w-1-edge);
                            assertNotNull(cells.get(new BlockPos(p.getX(),p.getY()+1,p.getZ())));
                        }
                        assertEquals(entry.getValue(),cells.get(new BlockPos(w-1-p.getX(),p.getY(),p.getZ())));
                        assertEquals(entry.getValue(),cells.get(new BlockPos(p.getX(),p.getY(),d-1-p.getZ())));
                    }
                }
    }

    @Test void compactGablesKeepRidgeEndsOnTheActualRoofAcrossEaveWidths() {
        for (int width:new int[]{7,8,9,15}) for (int depth:new int[]{7,8,9,15})
            for (int e=0;e<=3;e++) {
                int inset=width<9 || depth<9 ? 1 : 2;
                int rise=(depth-1)/2+e;
                var map=roof("xie_shan",depth,width,rise,new ChineseHallRoofGenerator.Shape(e,0,0));
                var ends=ChineseHallRoofGenerator.hallRidgeEnds("xie_shan",width,depth,e,rise);
                assertEquals(List.of(new BlockPos(inset,rise,depth/2),
                        new BlockPos(width-1-inset,rise,depth/2)),ends);
                assertTrue(width-2*inset>=5);
                for (int z=-e;z<width+e;z++) {
                    var tile=map.get(new BlockPos(depth/2,rise,z));
                    if (z<inset || z>=width-inset) assertNull(tile);
                    else assertTrue(tile.isOf(Blocks.DEEPSLATE_TILES));
                }
                for (int z:new int[]{inset,width-1-inset}) {
                    var wall=new BlockPos(depth/2,rise-2,z);
                    assertTrue(map.get(wall).isOf(Blocks.RED_TERRACOTTA));
                    assertNull(map.get(wall.add(0,0,z==inset?-1:1)));
                }
            }
    }

    @Test void raisedWingsSupportTheGableWithoutBuriedWallOrBrokenRidges() {
        for (int width:new int[]{7,15}) for (int e=1;e<=3;e++) for (int curve:new int[]{0,100}) {
            var cells=new ArrayList<PlannedBlock>();
            ChineseHallRoofGenerator.hall(cells,width,7,0,"xie_shan",8,
                    new ChineseHallRoofGenerator.Shape(e,curve,3),Blocks.DEEPSLATE_TILES.getDefaultState(),
                    Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState(),Blocks.RED_TERRACOTTA.getDefaultState(),
                    null,null,Blocks.GOLD_BLOCK.getDefaultState());
            var heights=new HashMap<BlockPos,Integer>();
            var ridges=new HashSet<BlockPos>();
            for (var cell:cells) {
                var pos=cell.getPos();
                if (cell.getTargetState().isOf(Blocks.GOLD_BLOCK)) ridges.add(pos);
                if (!cell.getTargetState().isOf(Blocks.RED_TERRACOTTA))
                    heights.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::max);
            }
            for (var cell:cells) if (cell.getTargetState().isOf(Blocks.RED_TERRACOTTA)) {
                var pos=cell.getPos();
                int outside=pos.getX()+(pos.getX()<width/2?-1:1);
                assertTrue(pos.getY()>=heights.get(new BlockPos(outside,0,pos.getZ())));
            }
            var ends=ChineseHallRoofGenerator.hallRidgeEnds("xie_shan",width,7,e,8);
            assertTrue(ridges.containsAll(ends));
            for (int x:new int[]{-e,width-1+e}) for (int z:new int[]{-e,6+e})
                assertTrue(ridges.contains(new BlockPos(x,3,z)));
            var queue=new ArrayDeque<BlockPos>();
            queue.add(ends.get(0));
            ridges.remove(ends.get(0));
            while (!queue.isEmpty()) {
                var current=queue.remove();
                for (var direction:net.minecraft.util.math.Direction.values()) {
                    var next=current.offset(direction);
                    if (ridges.remove(next)) queue.add(next);
                }
            }
            assertTrue(ridges.isEmpty());
        }
    }

    @Test void wingSweepNeverSkipsACourseAlongEitherEave() {
        for(String form:List.of("wu_dian","xie_shan"))
            for(int e=1;e<=3;e++) for(int lift=1;lift<=3;lift++) for(int rise:new int[]{2,8}) {
                var shape=new ChineseHallRoofGenerator.Shape(e,55,lift);
                var map=roof(form,25,15,rise,shape);
                for(int sx:new int[]{1,-1}) for(int sz:new int[]{1,-1}) for(boolean alongX:new boolean[]{true,false}) {
                    int previous=Math.min(lift,rise);
                    for(int n=0;n<=e+2;n++) {
                        int x=(sx>0?-e:24+e)+(alongX?sx*n:0);
                        int z=(sz>0?-e:14+e)+(alongX?0:sz*n);
                        int y=rise;
                        while(y>=0 && !map.containsKey(new BlockPos(x,y,z))) y--;
                        assertTrue(y>=0 && y<=previous && previous-y<=1,form+" e="+e+" lift="+lift+" n="+n);
                        if(n==0) assertEquals(Math.min(lift,rise),y);
                        if(n==e+2) assertEquals(0,y);
                        if(y>0) assertTrue(map.get(new BlockPos(x,y,z)).isOf(Blocks.DEEPSLATE_TILES));
                        previous=y;
                    }
                }
            }
    }

    @Test void diagonalWingSweepKeepsEveryCourseOnShallowSlopes() {
        for (String form:List.of("wu_dian","xie_shan")) {
            var map=roof(form,25,15,3,new ChineseHallRoofGenerator.Shape(1,100,3));
            for (int sx:new int[]{1,-1}) for (int sz:new int[]{1,-1}) {
                for (int step=0;step<=3;step++) {
                    int x=(sx>0?-1:25)+sx*step;
                    int z=(sz>0?-1:15)+sz*step;
                    int top=3;
                    while (top>=0 && !map.containsKey(new BlockPos(x,top,z))) top--;
                    assertEquals(3-step,top,form+" diagonal step "+step);
                }
            }
        }
    }

    @Test void lowerSkirtRetainsEveryWingCourseWithoutFillingTheCentre() {
        var blocks=new ArrayList<PlannedBlock>();
        ChineseHallRoofGenerator.skirt(blocks,25,15,9,3,4,
                new ChineseHallRoofGenerator.Shape(2,35,3),Blocks.DEEPSLATE_TILES.getDefaultState(),
                Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState());
        var tops=new HashMap<BlockPos,Integer>();
        for(var b:blocks) {
            var p=b.getPos();
            tops.merge(new BlockPos(p.getX(),0,p.getZ()),p.getY(),Math::max);
        }
        assertFalse(tops.containsKey(new BlockPos(12,0,7)));
        int[] expected={3,3,2,1,0};
        for(int i=0;i<expected.length;i++)
            assertEquals(9+expected[i],tops.get(new BlockPos(-2+i,0,-2)));
    }

    @Test void deepEaveLiftTapersBeyondThreeCellsButKeepsTheRidge() {
        for(String form:List.of("wu_dian","xie_shan")) {
            var states=roof(form,25,15,8,new ChineseHallRoofGenerator.Shape(3,55,3));
            for(int x:new int[]{-3,27}) for(int sign:new int[]{1,-1}) {
                int end=sign==1?-3:17;
                int previous=3;
                for(int offset=0;offset<=5;offset++) {
                    int y=8;
                    while(y>0 && !states.containsKey(new BlockPos(x,y,end+sign*offset))) y--;
                    assertTrue(y<=previous && previous-y<=1);
                    if(offset==3) assertTrue(y>0,"deep eave needs a longer transition");
                    if(offset==5) assertEquals(0,y);
                    previous=y;
                }
            }
            assertTrue(states.get(new BlockPos(12,8,7)).isOf(Blocks.DEEPSLATE_TILES));
        }
    }

    @Test void hipAndVergeTilesMeetTheRidgeByFacesAcrossOverhangs() {
        for(int e=0;e<=3;e++) for(String form:List.of("xie_shan","wu_dian","xuan_shan")) {
            int run=7+e;
            var map=roof(form,15,25,run,new ChineseHallRoofGenerator.Shape(e,0,0));
            int hip=form.equals("wu_dian")?run:form.equals("xie_shan")?2+e:0;
            for(int z=hip-e;z<=24+e-hip;z++)
                assertTrue(map.get(new BlockPos(7,run,z)).isOf(Blocks.DEEPSLATE_TILES));
            for(int sx:new int[]{-1,1}) for(int sz:new int[]{-1,1}) {
                int x0=sx>0?-e:14+e, z0=sz>0?-e:24+e;
                for(int n=0;n<hip;n++) {
                    // The intermediate cell connects the diagonal step without
                    // relying on a stair's half-height collision or corner contact.
                    assertTrue(map.get(new BlockPos(x0+sx*n,n,z0+sz*n)).isOf(Blocks.DEEPSLATE_TILES));
                    assertTrue(map.get(new BlockPos(x0+sx*(n+1),n,z0+sz*n)).isOf(Blocks.DEEPSLATE_TILES));
                }
                for(int n=hip;n<=run;n++)
                    assertTrue(map.get(new BlockPos(x0+sx*n,n,z0+sz*hip)).isOf(Blocks.DEEPSLATE_TILES));
            }
        }
    }

    @Test void hallStairsFaceTheRidgeAndHangingEndsProjectBeyondSideWalls() {
        var cells=new ArrayList<PlannedBlock>();
        ChineseHallRoofGenerator.hall(cells,25,15,0,"xuan_shan",9,
                new ChineseHallRoofGenerator.Shape(2,0,0),Blocks.DEEPSLATE_TILES.getDefaultState(),
                Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState(),Blocks.RED_TERRACOTTA.getDefaultState());
        var map=new HashMap<BlockPos,BlockState>();
        cells.forEach(c->map.put(c.getPos(),c.getTargetState()));
        var facing=net.minecraft.state.property.Properties.HORIZONTAL_FACING;
        assertEquals(net.minecraft.util.math.Direction.SOUTH,map.get(new BlockPos(12,2,0)).get(facing));
        assertEquals(net.minecraft.util.math.Direction.NORTH,map.get(new BlockPos(12,2,14)).get(facing));
        for(int x:new int[]{-2,26}) {
            assertTrue(map.get(new BlockPos(x,9,7)).isOf(Blocks.DEEPSLATE_TILES));
            assertFalse(map.containsKey(new BlockPos(x,4,7)));
        }
    }

    @Test void formsHaveDifferentEndsAndWallClosures() {
        var hard=roof("ying_shan",25,15,13);
        var hanging=roof("xuan_shan",25,15,13);
        var combined=roof("xie_shan",25,15,13);
        var hip=roof("wu_dian",25,15,8);
        assertFalse(hard.keySet().stream().anyMatch(p->p.getZ()==-1));
        assertTrue(hanging.containsKey(new BlockPos(12,13,-1)));
        assertTrue(hard.get(new BlockPos(12,5,0)).isOf(Blocks.RED_TERRACOTTA));
        assertTrue(combined.get(new BlockPos(12,5,2)).isOf(Blocks.RED_TERRACOTTA));
        assertFalse(hip.values().stream().anyMatch(s->s.isOf(Blocks.RED_TERRACOTTA)));
        assertTrue(hip.containsKey(new BlockPos(12,0,-1)));
        assertFalse(combined.equals(hanging));
    }
    @Test void sizeAndRiseKeepContinuousThinSurfaceWithoutFixedHeightPlateau() {
        for(int width:new int[]{15,25,35}) for(int depth:new int[]{11,15,25})
            for(String form:List.of("ying_shan","xuan_shan","xie_shan","wu_dian")) {
                int run=form.equals("wu_dian")?Math.min((width+1)/2,(depth+1)/2):(width+1)/2;
                for(int rise:new int[]{3,run,18}) {
                    var states=roof(form,width,depth,rise);
                    int minZ=form.equals("ying_shan")?0:-1,maxZ=form.equals("ying_shan")?depth-1:depth;
                    for(int x=-1;x<=width;x++) for(int z=minZ;z<=maxZ;z++) {
                        int dx=Math.min(x+1,width-x),dz=Math.min(z+1,depth-z);
                        int dist=form.equals("wu_dian")||form.equals("xie_shan")&&dz<3?Math.min(dx,dz):dx;
                        int top=dist*rise/run;
                        assertNotNull(states.get(new BlockPos(x,top,z)),"every column has a roof surface");
                    }
                    assertTrue(states.containsKey(new BlockPos(width/2,rise,depth/2)));
                    assertFalse(states.containsKey(new BlockPos(width/2,0,depth/2)),"central roof cavity stays open");
                    if(rise==run&&!form.equals("wu_dian"))
                        assertFalse(states.containsKey(new BlockPos(width/2-1,rise,depth/2)),"default roof has a single ridge");
                    int thickness=Math.max(1,(rise+run-1)/run);
                    for(int x=-1;x<width;x++) {
                        int left=Math.min(x+1,width-x)*rise/run;
                        int right=Math.min(x+2,width-x-1)*rise/run;
                        assertTrue(Math.abs(left-right)<=thickness,"risers bridge adjacent surface steps");
                    }
                }
            }
    }
    @Test void unknownRoofDoesNotSilentlyBecomeAnotherForm() {
        assertEquals("ying_shan",ChineseHallRoofGenerator.normalize("硬山"));
        assertEquals("wu_dian",ChineseHallRoofGenerator.normalize("wudian"));
        assertDoesNotThrow(()->com.formacraft.server.generation.typology.builder.TailiangTimberHallBuilder.generate(
                com.formacraft.common.typology.TypologyParamResolver.merge("tailiang_timber_hall",null),
                new BlockPos(20,70,30),null,null));
        assertThrows(IllegalArgumentException.class,()->roof("unknown",25,15,13));
    }

    @Test void eavesAndCurveChangeGeometryAndCornersRemainConnected() {
        for(String form:List.of("ying_shan","xuan_shan","xie_shan","wu_dian"))
            for(int e=0;e<=3;e++) for(int curve:new int[]{0,100}) for(int lift:new int[]{0,3}) {
                boolean supported=lift==0||e>0&&(form.equals("xie_shan")||form.equals("wu_dian"));
                var shape=new ChineseHallRoofGenerator.Shape(e,curve,lift);
                if(!supported) {
                    assertThrows(IllegalArgumentException.class,()->roof(form,25,15,18,shape));
                    continue;
                }
                var states=roof(form,25,15,18,shape);
                assertEquals(-e,states.keySet().stream().mapToInt(BlockPos::getX).min().orElseThrow());
                assertEquals(24+e,states.keySet().stream().mapToInt(BlockPos::getX).max().orElseThrow());
                assertEquals(form.equals("ying_shan")?0:-e,
                        states.keySet().stream().mapToInt(BlockPos::getZ).min().orElseThrow());
                assertFalse(states.containsKey(new BlockPos(12,0,7)),"curve preserves central cavity");
                var visited=new HashSet<BlockPos>();
                var queue=new ArrayDeque<BlockPos>();
                BlockPos first=states.keySet().iterator().next();queue.add(first);visited.add(first);
                while(!queue.isEmpty()) {
                    var pos=queue.removeFirst();
                    for(var direction:net.minecraft.util.math.Direction.values()) {
                        var next=pos.offset(direction);
                        if(states.containsKey(next)&&visited.add(next)) queue.addLast(next);
                    }
                }
                assertEquals(states.size(),visited.size(),"surface, gables and lifted corners form one connected shell");
                if(lift>0) for(int x:new int[]{-e,24+e}) for(int z:new int[]{-e,14+e})
                    assertNotNull(states.get(new BlockPos(x,3,z)),"all corners lift by requested amount");
            }
        var straight=roof("xuan_shan",25,15,13,new ChineseHallRoofGenerator.Shape(1,0,0));
        var curved=roof("xuan_shan",25,15,13,new ChineseHallRoofGenerator.Shape(1,100,0));
        assertTrue(straight.containsKey(new BlockPos(3,4,7)));
        assertFalse(curved.containsKey(new BlockPos(3,4,7)),"curved lower slope is shallower");
        assertTrue(curved.containsKey(new BlockPos(12,13,7)),"curve keeps ridge height");
    }

    @Test void skirtHasFourSeparateFaceConnectedHipsAndNoFalseCrest() {
        for (int[] size : List.of(new int[]{25,15},new int[]{15,25},new int[]{15,15}))
            for (int e=0;e<=3;e++) for (int curve : new int[]{0,100}) for (int rise : new int[]{1,7}) {
                int w=size[0],d=size[1];
                var blocks=new ArrayList<PlannedBlock>();
                ChineseHallRoofGenerator.skirt(blocks,w,d,0,3,rise,
                        new ChineseHallRoofGenerator.Shape(e,curve,e==0?0:3),Blocks.DEEPSLATE_TILES.getDefaultState(),
                        Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState(),Blocks.BRICKS.getDefaultState());
                var ridges=new HashSet<BlockPos>();
                for (var block : blocks) if (block.getTargetState().isOf(Blocks.BRICKS)) ridges.add(block.getPos());
                for (int sx : new int[]{1,-1}) for (int sz : new int[]{1,-1}) {
                    var corner=new BlockPos(sx>0?-e:w-1+e,e==0?0:Math.min(rise,3),sz>0?-e:d-1+e);
                    var end=new BlockPos(sx>0?2:w-3,rise,sz>0?2:d-3);
                    assertTrue(ridges.remove(corner));
                    var queue=new ArrayDeque<BlockPos>();
                    queue.add(corner);
                    boolean reached=false;
                    while (!queue.isEmpty()) {
                        var pos=queue.remove();
                        reached |= pos.equals(end);
                        assertTrue(sx>0?pos.getX()<=2:pos.getX()>=w-3);
                        assertTrue(sz>0?pos.getZ()<=2:pos.getZ()>=d-3);
                        for (var dir : net.minecraft.util.math.Direction.values()) {
                            var next=pos.offset(dir);
                            if (ridges.remove(next)) queue.add(next);
                        }
                    }
                    assertTrue(reached);
                }
                assertTrue(ridges.isEmpty());
            }
    }

    @Test void gableTrimAndBargeboardStayFaceConnectedUpSteepCurvedSlopes() {
        for (String form : List.of("xuan_shan","xie_shan"))
            for (int depth : new int[]{7,11,14,19})
            for (int rise : new int[]{4,9,18})
            for (int curve : new int[]{0,35,100}) {
                var blocks = new ArrayList<PlannedBlock>();
                var boards = new ArrayList<BlockPos>();
                var trim = Blocks.BIRCH_PLANKS.getDefaultState();
                var shape = new ChineseHallRoofGenerator.Shape(2,curve,form.equals("xie_shan")?2:0);
                ChineseHallRoofGenerator.hall(blocks,25,depth,0,form,rise,shape,
                        Blocks.DEEPSLATE_TILES.getDefaultState(),Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState(),
                        Blocks.RED_TERRACOTTA.getDefaultState(),trim,boards,null);
                String sample = form+" depth="+depth+" rise="+rise+" curve="+curve;
                for (boolean left : List.of(true,false)) {
                    var band = new HashSet<BlockPos>();
                    for (var block : blocks)
                        if (trim.equals(block.getTargetState()) && (block.getPos().getX()<12)==left)
                            band.add(block.getPos());
                    assertContinuousBand(band,sample+" trim");
                    var board = new HashSet<BlockPos>();
                    for (var pos : boards) if ((pos.getX()<12)==left) board.add(pos);
                    assertContinuousBand(board,sample+" board");
                }
            }
    }

    private static void assertContinuousBand(Set<BlockPos> band,String sample) {
        if (band.isEmpty()) return; // A shallow gable may expose no wall above the lower hip.
        var queue = new ArrayDeque<BlockPos>();
        var start = band.iterator().next();
        queue.add(start);
        band.remove(start);
        while (!queue.isEmpty()) {
            var pos = queue.remove();
            for (var direction : net.minecraft.util.math.Direction.values()) {
                var next = pos.offset(direction);
                if (band.remove(next)) queue.add(next);
            }
        }
        assertTrue(band.isEmpty(), () -> sample+" disconnected at "+band.iterator().next());
    }
}
