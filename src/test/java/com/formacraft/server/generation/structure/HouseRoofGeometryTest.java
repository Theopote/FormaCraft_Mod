package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.server.build.BuildConstraintContext;
import com.formacraft.common.style.StyleGenomeRegistry;
import com.formacraft.common.style.profile.GenomeStyleProfile;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import net.minecraft.block.*;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseRoofGeometryTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos BASE = new BlockPos(-18, 62, 31);

    private Map<BlockPos,BlockState> roof(int w,int d,Direction front,String type,String axis) {
        var spec = new BuildingSpec();
        spec.setExtra(Map.of("ridgeAxis",axis));
        var changes = new ArrayList<PlannedBlock>();
        HouseRoofGenerator.generateRoof(changes, BASE, w, d, 8, type,
                Blocks.BRICKS.getDefaultState(), Blocks.BRICK_STAIRS.getDefaultState(),
                Blocks.BRICK_SLAB.getDefaultState(), Blocks.OAK_PLANKS.getDefaultState(),
                BuildingStyle.DEFAULT, null, front, spec, null, Blocks.WHITE_CONCRETE.getDefaultState());
        var grid = new HashMap<BlockPos,BlockState>();
        changes.forEach(c -> grid.put(c.getPos().subtract(BASE), c.getTargetState()));
        return grid;
    }

    @Test void flatSlabTrimHasContinuousBackingAndHalfHeightCap() {
        for (boolean raised : new boolean[]{false,true}) {
            var profile = raised ? com.formacraft.common.style.profile.StyleProfileRegistry.load(
                    "Modern_International",BuildingStyle.MODERN) : null;
            var writes = new ArrayList<PlannedBlock>();
            HouseRoofGenerator.generateRoof(writes,BASE,15,11,8,"flat",
                    Blocks.BRICKS.getDefaultState(),Blocks.BRICK_STAIRS.getDefaultState(),
                    Blocks.BRICK_SLAB.getDefaultState(),Blocks.STONE_SLAB.getDefaultState(),
                    BuildingStyle.MODERN,profile,Direction.SOUTH,new BuildingSpec(),null,Blocks.WHITE_CONCRETE.getDefaultState());
            var grid = new HashMap<BlockPos,BlockState>();
            writes.forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            int cap = raised ? 10 : 9;
            for (int x=-1;x<=15;x++) for (int z=-1;z<=11;z++) {
                if (x!=-1 && x!=15 && z!=-1 && z!=11) continue;
                for (int y=7;y<=cap;y++) {
                    var tile = grid.get(new BlockPos(x,y,z));
                    assertTrue(tile.isOf(y==7 ? Blocks.BRICK_SLAB : Blocks.STONE_SLAB));
                    assertEquals(y==7 ? net.minecraft.block.enums.SlabType.TOP
                            : y==cap ? net.minecraft.block.enums.SlabType.BOTTOM : net.minecraft.block.enums.SlabType.DOUBLE,
                            tile.get(Properties.SLAB_TYPE));
                }
            }
        }
    }

    @Test void profileParapetOnlyExtendsFlatRoofEdges() {
        var profile = com.formacraft.common.style.profile.StyleProfileRegistry.load(
                "Modern_International",BuildingStyle.MODERN);
        assertEquals("parapet",profile.details().eavesProfile);
        for (var type : List.of("gable","hipped","xie_shan","pyramid","spire","flat")) {
            var writes = new ArrayList<PlannedBlock>();
            HouseRoofGenerator.generateRoof(writes,BASE,15,11,8,type,
                    Blocks.BRICKS.getDefaultState(),Blocks.BRICK_STAIRS.getDefaultState(),
                    Blocks.BRICK_SLAB.getDefaultState(),Blocks.OAK_PLANKS.getDefaultState(),
                    BuildingStyle.MODERN,profile,Direction.SOUTH,new BuildingSpec(),null,Blocks.WHITE_CONCRETE.getDefaultState());
            var grid = new HashMap<BlockPos,BlockState>();
            writes.forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            for (int x : new int[]{-1,15}) for (int z : new int[]{-1,11}) {
                var corner = new BlockPos(x,10,z);
                assertEquals(type.equals("flat"),grid.getOrDefault(corner,Blocks.AIR.getDefaultState())
                        .isOf(Blocks.OAK_PLANKS),type);
            }
        }
    }

    @Test void gablesCloseAndMeetAcrossBothAxes() {
        for (int w : new int[]{6,9,16,25,32}) for (int d : new int[]{7,9,16,27})
            for (var front : Direction.Type.HORIZONTAL) for (var axis : List.of("auto","X","Z")) {
                var grid = roof(w,d,front,"gable",axis);
                boolean alongX = axis.equals("X") || axis.equals("auto") &&
                        (w>d || w==d && front.getAxis()==Direction.Axis.X);
                int span = alongX ? d : w, length = alongX ? w : d;
                int previous = 0;
                for (int i=0;i<span;i++) {
                    int inset = Math.min(i,span-1-i);
                    boolean ridge = inset==(span-1)/2;
                    for (int j=-1;j<=length;j++) {
                        var base = new BlockPos(alongX ? j : i,8,alongX ? i : j);
                        int y=8;
                        while (y>=0 && !grid.containsKey(base.up(y))) y--;
                        assertTrue(y>=0,base::toString);
                        assertEquals(ridge,grid.get(base.up(y)).isOf(Blocks.BRICK_SLAB));
                        if (ridge) {
                            assertTrue(grid.get(base.up(y-1)).isOf(Blocks.BRICKS));
                            y--;
                        }
                        if (j==-1) {
                            assertTrue(Math.abs(previous-y)<=1);
                            previous=y;
                        }
                        assertEquals(previous,y);
                        if (j==0 || j==length-1) for (int k=0;k<y;k++)
                            assertTrue(grid.get(base.up(k)).isOf(Blocks.WHITE_CONCRETE));
                        var state = grid.get(base.up(y));
                        if (state.getBlock() instanceof StairsBlock) {
                            Direction uphill = alongX ? Direction.SOUTH : Direction.EAST;
                            assertEquals(i<span/2 ? uphill : uphill.getOpposite(),state.get(Properties.HORIZONTAL_FACING));
                        }
                    }
                }
            }
    }

    @Test void hipRidgesAndSpireCapsHaveSupport() {
        for (int w : new int[]{6,11,20,33}) for (int d : new int[]{6,10,17,30})
            for (var type : List.of("hipped","spires")) {
                var grid = roof(w,d,Direction.NORTH,type,"auto");
                for (int x=0;x<w;x++) for (int z=0;z<d;z++) {
                    var p = new BlockPos(x,8,z);
                    int top = 12;
                    while (top>=0 && !grid.containsKey(p.up(top))) top--;
                    assertTrue(top>=0,p::toString);
                    if (type.equals("hipped")) {
                        int inset = Math.min(Math.min(x,w-1-x),Math.min(z,d-1-z));
                        assertEquals(inset==(Math.min(w,d)-1)/2,grid.get(p.up(top)).isOf(Blocks.BRICK_SLAB));
                    }
                    if (grid.get(p.up(top)).isOf(Blocks.BRICK_SLAB))
                        assertNotNull(grid.get(p.up(top-1)));
                }
            }
    }

    @Test void completeHouseKeepsWallMaterialAndOneCellOverhang() {
        for (String axis : List.of("X","Z")) {
            var spec = new BuildingSpec();
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(24,17));
            spec.setHeight(8);
            spec.setFloors(2);
            spec.setFeatures(new com.formacraft.common.model.build.Features());
            spec.getStyleOptions().setRoofType("gable");
            var materials = new com.formacraft.common.model.build.Materials();
            materials.setWall("minecraft:white_concrete");
            materials.setRoof("minecraft:bricks");
            spec.setMaterials(materials);
            spec.setExtra(Map.of("anchorMode","corner","ridgeAxis",axis));
            var grid = new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            boolean alongX = axis.equals("X");
            int length = alongX ? 24 : 17;
            for (int end : new int[]{0,length-1}) {
                var base = new BlockPos(alongX ? end : 11,8,alongX ? 8 : end);
                var side = alongX ? Direction.EAST : Direction.SOUTH;
                if (end==0) side = side.getOpposite();
                for (int i=0;i<6;i++) assertTrue(grid.get(base.up(i)).isOf(Blocks.WHITE_CONCRETE));
                var edge = base.up(7).offset(side);
                assertFalse(grid.get(edge).isAir());
                assertTrue(grid.getOrDefault(edge.offset(side),Blocks.AIR.getDefaultState()).isAir());
            }
        }
    }

    @Test void xieShanRidgeIsSupportedAndStopsAtGables() {
        for (int w=6;w<=18;w++) for (int d : new int[]{7,12,21}) {
            var grid = roof(w,d,Direction.NORTH,"xie_shan","Z");
            for (int z=0;z<d;z++) for (int x=(w-1)/2;x<=w/2;x++) {
                var top = new BlockPos(x,17,z);
                while (top.getY()>8 && !grid.containsKey(top)) top=top.down();
                String context = w+"x"+d+" "+top;
                int run = (w-1)/2;
                int setback = Math.min(Math.max(1,run/2),(d-2)/2);
                boolean ridge = Math.min(z,d-1-z)>=setback;
                assertEquals(ridge,grid.get(top).isOf(Blocks.BRICK_SLAB),context);
                if (ridge) {
                    assertEquals(9+Math.min(7,run),top.getY(),context);
                    assertTrue(grid.get(top.down()).isOf(Blocks.BRICKS),context);
                } else {
                    assertTrue(grid.get(top).isOf(Blocks.BRICK_STAIRS) || grid.get(top).isOf(Blocks.BRICKS),context);
                }
            }
        }
    }

    @Test void xieShanFollowsLongAxisAndExplicitOverrides() {
        for (int[] size : List.of(new int[]{21,10},new int[]{10,21},new int[]{17,17},new int[]{36,29})) {
            int w=size[0], d=size[1];
            for (var front : Direction.Type.HORIZONTAL) {
                String axis = w>d || (w==d && front.getAxis()==Direction.Axis.X) ? "X" : "Z";
                var auto = roof(w,d,front,"xie_shan","");
                assertEquals(roof(w,d,front,"xie_shan",axis),auto);
                assertNotEquals(roof(w,d,front,"xie_shan",axis.equals("X") ? "Z" : "X").keySet(),
                        auto.keySet(),w+"x"+d+" "+front);
            }
        }
    }

    @Test void xieShanEndsHaveInwardSlopesAndClosedGables() {
        for (String axis : List.of("X","Z")) {
            boolean alongX=axis.equals("X");
            int length=21, span=13;
            var grid=roof(alongX?length:span,alongX?span:length,Direction.NORTH,"xie_shan",axis);
            for (int end : new int[]{0,length-1}) {
                var edge=new BlockPos(alongX?end:span/2,8,alongX?span/2:end);
                var inward=alongX ? Direction.EAST : Direction.SOUTH;
                if (end!=0) inward=inward.getOpposite();
                assertInstanceOf(StairsBlock.class,grid.get(edge).getBlock());
                assertEquals(inward,grid.get(edge).get(Properties.HORIZONTAL_FACING));
                assertFalse(grid.containsKey(edge.up()));
                int first=0;
                while (first<length/2 && !grid.containsKey(edge.offset(inward,first).up(7))) first++;
                assertTrue(first>0 && first<length/2);
                var gable=edge.offset(inward,first);
                assertTrue(grid.get(gable.up(7)).isOf(Blocks.BRICK_SLAB));
                assertTrue(grid.get(gable.up(6)).isOf(Blocks.BRICKS));
                assertTrue(grid.get(gable.up(5)).isOf(Blocks.WHITE_CONCRETE));
                for (int y=0;y<6;y++) assertNotNull(grid.get(gable.up(y)));
            }
        }
    }

    @Test void flyingCornersJoinBothEaveRings() {
        var profile = new GenomeStyleProfile(StyleGenomeRegistry.forStyle(BuildingStyle.ASIAN),BuildingStyle.ASIAN);
        for (String type : List.of("hipped","xie_shan")) {
            int w=20, d=13;
            var changes = new ArrayList<PlannedBlock>();
            HouseRoofGenerator.generateRoof(changes,BASE,w,d,8,type,
                    Blocks.BRICKS.getDefaultState(),Blocks.BRICK_STAIRS.getDefaultState(),
                    Blocks.BRICK_SLAB.getDefaultState(),Blocks.OAK_PLANKS.getDefaultState(),
                    BuildingStyle.ASIAN,profile,Direction.NORTH,new BuildingSpec(),null,Blocks.WHITE_CONCRETE.getDefaultState());
            var grid = new HashMap<BlockPos,BlockState>();
            changes.forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            for (int r=1;r<=2;r++) {
                for (int x=-r;x<w+r;x++) for (int z : new int[]{-r,d-1+r})
                    assertNotNull(grid.get(new BlockPos(x,7,z)));
                for (int z=-r;z<d+r;z++) for (int x : new int[]{-r,w-1+r})
                    assertNotNull(grid.get(new BlockPos(x,7,z)));
            }
            for (int sx : new int[]{-1,1}) for (int sz : new int[]{-1,1}) {
                var corner = new BlockPos(sx<0 ? -1 : w,8,sz<0 ? -1 : d);
                var tip = corner.add(2*sx,3,2*sz);
                assertTrue(grid.get(corner.up()).isOf(Blocks.BRICKS));
                var firstRidge = corner.add(-sx,2,-sz);
                assertTrue(grid.get(firstRidge).isOf(Blocks.BRICK_SLAB));
                assertTrue(grid.get(firstRidge.down()).isOf(Blocks.BRICKS));
                assertTrue(grid.get(tip).isOf(Blocks.BRICK_SLAB));
                var connected = new HashSet<BlockPos>();
                var queue = new ArrayDeque<BlockPos>();
                queue.add(corner);
                while (!queue.isEmpty()) {
                    var pos=queue.remove();
                    if (!connected.add(pos)) continue;
                    for (var dir : Direction.values()) {
                        var next=pos.offset(dir);
                        if (next.getY()>=8 && grid.containsKey(next) && !grid.get(next).isAir()
                                && !connected.contains(next)) queue.add(next);
                    }
                }
                assertTrue(connected.contains(tip),type+" "+tip);
            }
        }
    }

    @Test void traditionalRidgeCapsFollowSlopeIntersections() {
        for (String type : List.of("hipped", "xie_shan")) for (boolean alongX : new boolean[]{true,false}) {
            int width=alongX ? 19 : 13, depth=alongX ? 13 : 19;
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("ridgeAxis",alongX ? "X" : "Z"));
            var changes = new ArrayList<PlannedBlock>();
            HouseRoofGenerator.generateRoof(changes,BASE,width,depth,8,type,
                    Blocks.BRICKS.getDefaultState(),Blocks.BRICK_STAIRS.getDefaultState(),
                    Blocks.BRICK_SLAB.getDefaultState(),Blocks.OAK_PLANKS.getDefaultState(),
                    BuildingStyle.ASIAN,null,Direction.NORTH,spec,null,Blocks.WHITE_CONCRETE.getDefaultState());
            var grid = new HashMap<BlockPos,BlockState>();
            changes.forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            for (int i=0;i<15;i++) for (int j=0;j<21;j++) {
                int side=Math.min(i,14-i), end=Math.min(j,20-j);
                int join=type.equals("hipped") ? 7 : 3;
                boolean cap = side==7 && end>=join || end==Math.min(side,join);
                var pos=new BlockPos((alongX ? j : i)-1,8,(alongX ? i : j)-1);
                int y=9;
                while (y>0 && !grid.containsKey(pos.up(y))) y--;
                assertEquals(cap,grid.get(pos.up(y)).isOf(Blocks.BRICK_SLAB),type+" "+pos);
                if (cap) assertTrue(grid.get(pos.up(y-1)).isOf(Blocks.BRICKS),type+" "+pos);
            }
        }
    }

    @Test void eaveBracketsRespectTimberPostsAndCorners() {
        var spec = new BuildingSpec();
        spec.setStyle(BuildingStyle.ASIAN);
        spec.setFootprint(new com.formacraft.common.model.build.Footprint(16,13));
        spec.setHeight(10);
        spec.setFloors(1);
        spec.setFeatures(new com.formacraft.common.model.build.Features());
        spec.setExtra(Map.of("anchorMode","corner"));
        spec.getStyleOptions().setWallPattern("timber_frame");
        var genome=StyleGenomeRegistry.forStyle(spec.getStyle());
        var profile=com.formacraft.common.style.profile.StyleProfileRegistry.resolve(spec);
        var materials=HouseMaterialResolver.resolveMaterials(null,spec,spec.getStyle(),genome,profile);
        var grid=new HashMap<BlockPos,BlockState>();
        new HouseGenerator().generate(spec,BASE,null).getBlocks()
                .forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
        for (var face : Direction.Type.HORIZONTAL) {
            boolean ns = face.getAxis()==Direction.Axis.Z;
            int span = ns ? 16 : 13;
            var axis = ns ? Direction.EAST : Direction.SOUTH;
            var start = new BlockPos(face==Direction.EAST ? 15 : 0,8,face==Direction.SOUTH ? 12 : 0);
            int posts=0, painted=0;
            for (int i=0;i<span;i++) {
                var wall = start.offset(axis,i);
                var bracket = grid.get(wall.offset(face));
                if (grid.get(wall).equals(materials.pillar())) {
                    posts++;
                    assertEquals(materials.roofTrim(),bracket,face+" "+i);
                }
                if (bracket!=null && bracket.isOf(ns ? Blocks.GREEN_TERRACOTTA : Blocks.BLUE_TERRACOTTA))
                    painted++;
            }
            assertTrue(posts>2,face.name());
            assertTrue(painted>0,face.name());
        }
    }

    @Test void traditionalEaveBeamIsNotReplacedByDripSlabs() {
        for (String type : List.of("hipped","xie_shan")) {
            var changes = new ArrayList<PlannedBlock>();
            HouseRoofGenerator.generateRoof(changes,BASE,16,13,10,type,
                    Blocks.BRICKS.getDefaultState(),Blocks.BRICK_STAIRS.getDefaultState(),
                    Blocks.BRICK_SLAB.getDefaultState(),Blocks.OAK_LOG.getDefaultState(),
                    BuildingStyle.ASIAN,null,Direction.NORTH,new BuildingSpec(),null,Blocks.WHITE_CONCRETE.getDefaultState());
            var grid = new HashMap<BlockPos,BlockState>();
            changes.forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            for (var face : Direction.Type.HORIZONTAL) {
                boolean ns = face.getAxis()==Direction.Axis.Z;
                var axis = ns ? Direction.EAST : Direction.SOUTH;
                var start = new BlockPos(face==Direction.EAST ? 15 : 0,9,face==Direction.SOUTH ? 12 : 0);
                for (int i=0;i<(ns ? 16 : 13);i++) {
                    var p=start.offset(axis,i).offset(face);
                    assertTrue(grid.get(p).isOf(Blocks.OAK_LOG),type+" "+p);
                    assertEquals(axis.getAxis(),grid.get(p).get(Properties.AXIS));
                    assertTrue(grid.get(p.offset(face)).isOf(Blocks.BRICK_SLAB));
                    assertFalse(grid.get(p.up()).isAir());
                }
            }
        }
    }

    @Test void tieBeamsFollowOpposingPostsWithoutBlockingLowRooms() {
        for (boolean alongX : new boolean[]{true,false}) for (int height : new int[]{6,10}) {
            var spec=new BuildingSpec();
            spec.setStyle(BuildingStyle.ASIAN);
            spec.setFootprint(new com.formacraft.common.model.build.Footprint(17,17));
            spec.setHeight(height);
            spec.setFloors(2);
            spec.setFeatures(new com.formacraft.common.model.build.Features());
            spec.setExtra(Map.of("anchorMode","corner","ridgeAxis",alongX ? "X" : "Z"));
            spec.getStyleOptions().setRoofType("xie_shan");
            spec.getStyleOptions().setWallPattern("timber_frame");
            var grid=new HashMap<BlockPos,BlockState>();
            new HouseGenerator().generate(spec,BASE,null).getBlocks()
                    .forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
            var run=alongX ? Direction.SOUTH : Direction.EAST;
            var axis=alongX ? Direction.EAST : Direction.SOUTH;
            int beams=0;
            for (int i=1;i<16;i++) {
                var post=new BlockPos(0,height-2,0).offset(axis,i);
                boolean pair=grid.get(post).isOf(Blocks.DARK_OAK_LOG)
                        && grid.get(post.offset(run,16)).isOf(Blocks.DARK_OAK_LOG);
                for (int j=1;j<16;j++) {
                    var pos=post.up().offset(run,j);
                    var state=grid.getOrDefault(pos,Blocks.AIR.getDefaultState());
                    if (height==6) assertFalse(state.isOf(Blocks.DARK_OAK_LOG),pos.toString());
                    else if (pair) {
                        assertTrue(state.isOf(Blocks.DARK_OAK_LOG),pos.toString());
                        assertEquals(run.getAxis(),state.get(Properties.AXIS));
                    }
                }
                if (pair) beams++;
            }
            if (height==10) assertTrue(beams>0);
        }
    }

    @Test void interruptedTieBeamsAreSkippedAsWholeSpans() {
        var spec = new BuildingSpec();
        spec.setStyle(BuildingStyle.ASIAN);
        spec.setFootprint(new com.formacraft.common.model.build.Footprint(17,17));
        spec.setHeight(10);
        spec.setFloors(1);
        spec.setFeatures(new com.formacraft.common.model.build.Features());
        spec.setExtra(Map.of("anchorMode","corner","ridgeAxis","X","layout",Map.of("courtyard",true)));
        spec.getStyleOptions().setRoofType("xie_shan");
        spec.getStyleOptions().setWallPattern("timber_frame");
        var request = new FormaRequest();
        var obstacle = BASE.add(1,9,8);
        request.setProtectedZones(List.of(new ProtectedZone(obstacle,obstacle)));
        var house = BuildConstraintContext.withRequest(request,
                () -> new HouseGenerator().generate(spec,BASE,null));
        var grid = new HashMap<BlockPos,BlockState>();
        house.getBlocks().forEach(c -> grid.put(c.getPos().subtract(BASE),c.getTargetState()));
        for (int j=1;j<16;j++) {
            for (int x : new int[]{1,5,6,10,11}) {
                assertFalse(grid.getOrDefault(new BlockPos(x,9,j),Blocks.AIR.getDefaultState())
                        .isOf(Blocks.DARK_OAK_LOG),"x="+x+" z="+j);
            }
            assertTrue(grid.get(new BlockPos(15,9,j)).isOf(Blocks.DARK_OAK_LOG));
        }
    }

    private Map<BlockPos,BlockState> framedRoof(String type, boolean alongX, int span, FormaRequest request) {
        return framedRoof(type, alongX, span, request, false);
    }

    private Map<BlockPos,BlockState> framedRoof(String type, boolean alongX, int span,
                                                FormaRequest request, boolean courtyard) {
        var spec = new BuildingSpec();
        spec.setStyle(BuildingStyle.ASIAN);
        spec.setFootprint(new com.formacraft.common.model.build.Footprint(alongX?27:span,alongX?span:27));
        spec.setHeight(10);
        spec.setFloors(1);
        spec.setFeatures(new com.formacraft.common.model.build.Features());
        spec.setExtra(Map.of("anchorMode","corner","ridgeAxis",alongX?"X":"Z",
                "layout",Map.of("courtyard",courtyard)));
        spec.getStyleOptions().setWallPattern("timber_frame");
        spec.getStyleOptions().setRoofType(type);
        var grid = new HashMap<BlockPos,BlockState>();
        var house=BuildConstraintContext.withRequest(request, () -> new HouseGenerator().generate(spec,BASE,null));
        house.getBlocks().forEach(c -> {
            var p=c.getPos().subtract(BASE);
            grid.put(alongX?p:new BlockPos(p.getZ(),p.getY(),p.getX()),c.getTargetState());
        });
        return grid;
    }

    @Test void upperFramesCarryPurlinsOnBothAxes() {
        for (String type : List.of("hipped","xie_shan")) for (boolean alongX : new boolean[]{true,false})
            for (int span : new int[]{14,15}) {
                var grid=framedRoof(type,alongX,span,null);
                var longitudinal=alongX ? Direction.Axis.X : Direction.Axis.Z;
                var cross=alongX ? Direction.Axis.Z : Direction.Axis.X;
                var lines=new HashSet<Integer>();
                int frames=0;
                for (var entry : grid.entrySet()) {
                    var p=entry.getKey();
                    var state=entry.getValue();
                    if (p.getY()<10 || !state.isOf(Blocks.DARK_OAK_LOG)) continue;
                    var axis=state.get(Properties.AXIS);
                    if (axis==longitudinal) {
                        lines.add(p.getZ());
                        assertFalse(grid.getOrDefault(p.up(),Blocks.AIR.getDefaultState()).isAir(),p.toString());
                        for (int dx : new int[]{-1,1}) {
                            var neighbor=grid.get(p.add(dx,0,0));
                            if (!state.equals(neighbor)) assertTrue(grid.get(p.down()).isOf(Blocks.DARK_OAK_LOG));
                        }
                    } else if (axis==cross) {
                        frames++;
                        assertEquals(cross,grid.get(new BlockPos(p.getX(),9,p.getZ())).get(Properties.AXIS));
                    } else {
                        assertTrue(grid.get(p.down()).isOf(Blocks.DARK_OAK_LOG));
                    }
                }
                assertEquals(span%2==0 ? 4 : 3, lines.size(),type+" "+span);
                assertTrue(lines.contains((span-1)/2) && lines.contains(span/2));
                assertTrue(frames>0);
            }
    }

    @Test void upperFrameBreaksAtProtectedCellsAndOpenCourtyards() {
        var ridge = new BlockPos(13,14,7);
        var original = framedRoof("hipped",true,15,null);
        assertEquals(Direction.Axis.X,original.get(ridge).get(Properties.AXIS));
        var request = new FormaRequest();
        var obstacle = BASE.add(ridge);
        request.setProtectedZones(List.of(new ProtectedZone(obstacle,obstacle)));
        var split = framedRoof("hipped",true,15,request);
        assertTrue(split.getOrDefault(ridge,Blocks.AIR.getDefaultState()).isAir());
        for (int x : new int[]{12,14})
            assertFalse(split.getOrDefault(new BlockPos(x,14,7),Blocks.AIR.getDefaultState()).isOf(Blocks.DARK_OAK_LOG));
        for (int x : new int[]{10,16})
            assertTrue(split.get(new BlockPos(x,14,7)).isOf(Blocks.DARK_OAK_LOG));
        for (var entry : original.entrySet()) {
            if (entry.getKey().getY() >= 15) assertEquals(entry.getValue(),split.get(entry.getKey()));
        }

        var open = framedRoof("xie_shan",true,15,null,true);
        for (int y=10;y<=18;y++) assertTrue(open.get(new BlockPos(13,y,7)).isAir());
        var small = framedRoof("hipped",true,7,null);
        assertFalse(small.entrySet().stream().anyMatch(e -> e.getKey().getY()>=10
                && e.getValue().isOf(Blocks.DARK_OAK_LOG)));
    }
}
