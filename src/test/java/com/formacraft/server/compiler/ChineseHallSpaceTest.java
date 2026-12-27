package com.formacraft.server.compiler;

import com.formacraft.server.generation.typology.builder.TailiangTimberHallBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChineseHallSpaceTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos ORIGIN = new BlockPos(80,64,-120);
    private static BlockPos at(Direction facing,int x,int y,int z) {
        return switch(facing) {
            case NORTH -> ORIGIN.add(-x,y,-z);
            case EAST -> ORIGIN.add(z,y,-x);
            case WEST -> ORIGIN.add(-z,y,x);
            default -> ORIGIN.add(x,y,z);
        };
    }
    private static Map<BlockPos,BlockState> generate(Map<String,Object> params) {
        var states=new HashMap<BlockPos,BlockState>();
        TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getBlocks()
                .forEach(b->states.put(b.getPos(),b.getTargetState()));
        return states;
    }
    @Test void finishedElevationCountsSlabEndsAndMeasuresBeyondThePorch() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"hallHeight",7,
                    "platformHeight",2,"roofType","xie_shan","roofRise",8,"roofOverhang",3,
                    "includeSubEaves",true,"subEavesDepth",2,"facing",facing.name()));
            p.put("doubleEaves",false);
            var plain=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
            assertTrue(plain.contains("成品总高（台基底起）18格"),plain);
            assertTrue(plain.contains("台基含铺地:地面至檐口:屋顶含脊饰=3:6:9"),plain);
            assertTrue(plain.contains("屋面挑出最外柱线（前后/两侧）=1/1格"),plain);
            assertTrue(plain.contains("斗拱最大挑出最外柱线（前后/两侧）=1/1格"),plain);
            p.put("includeBrackets",false);
            assertFalse(TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription().contains("斗拱最大挑出"));
            p.put("includeBrackets",true);
            assertFalse(plain.contains("请核对立面比例"));
            p.put("includeRaisedRidge",true);
            var raised=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
            assertTrue(raised.contains("成品总高（台基底起）18.5格"),raised);
            assertTrue(raised.contains("台基含铺地:地面至檐口:屋顶含脊饰=3:6:9.5"),raised);
            assertTrue(raised.contains("檐口基准至最高点9.5格"),raised);
            assertTrue(raised.contains("请核对立面比例"),raised);
            p.put("includeRidgeCaps",true);
            var capped=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
            assertTrue(capped.contains("成品总高（台基底起）19格"),capped);
            assertTrue(capped.contains("台基含铺地:地面至檐口:屋顶含脊饰=3:6:10"),capped);
            p.put("roofType","none");
            var open=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
            assertFalse(open.contains("成品分段"));
            assertFalse(open.contains("升高"));
            assertFalse(open.contains("出檐"));
            assertFalse(open.contains("屋面挑出最外柱线"));
            assertFalse(open.contains("檐口基准至最高点"));
        }
    }

    @Test void proportionFeedbackUsesActualSpansAndKeepsExplicitDimensions() {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,"baySpansX","5,14,5",
                "platformHeight",2,"hallHeight",7,"roofType","xie_shan","roofOverhang",1,
                "roofRise",12,"anchorMode","corner"));
        p.put("includeSubEaves",false);
        var single=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null);
        assertTrue(single.getDescription().contains("台基/梁下柱身/最大开间=2/5/14"));
        assertTrue(single.getDescription().contains("台基:屋身:屋顶举高=2:7:12"));
        assertTrue(single.getDescription().contains("屋面举高/水平进深=12/8"));
        assertTrue(single.getDescription().contains("请核对立面比例"));
        assertTrue(generate(p).get(ORIGIN.add(12,21,7)).isOf(Blocks.DEEPSLATE_TILES));
        p.put("doubleEaves",true);
        var two=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
        assertTrue(two.contains("下檐举高/水平进深=4/3，层间高差=2格，上檐举高/水平进深=6/5"),two);
        assertTrue(generate(p).get(ORIGIN.add(12,21,7)).isOf(Blocks.DEEPSLATE_TILES));
        p.put("roofType","none");
        var open=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null).getDescription();
        assertFalse(open.contains("举高/水平进深"));
        assertFalse(open.contains("请核对立面比例"));
    }

    @Test void compactHallEnvelopeAccountsForMinimumSpanBeforeGeneration() {
        var env=TailiangTimberHallBuilder.envelope(Map.of("width",15,"depth",11,"baysX",9,"baysZ",5));
        assertEquals(29,env.width());
        assertEquals(17,env.depth());
    }

    @Test void doubleEaveEnvelopeNeverAddsAPorch() {
        for(var p:List.of(Map.<String,Object>of("doubleEaves",true),Map.<String,Object>of("eave_tiers",2),
                Map.<String,Object>of("roof_type","double_eave_xie_shan")))
            assertEquals(0,TailiangTimberHallBuilder.envelope(p).subDepth());
    }

    @Test void finishedPlatformsAndEntrancesMatchEnvelopeAtMultipleScales() {
        for(int[] dims:List.of(new int[]{15,11,7,4},new int[]{25,15,5,3},new int[]{35,25,9,5}))
            for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST))
                for(boolean two:List.of(false,true)) {
                    var p=new HashMap<String,Object>(Map.of("width",dims[0],"depth",dims[1],"baysX",dims[2],
                            "baysZ",dims[3],"facing",facing.name(),"doubleEaves",two,"hallHeight",5,
                            "platformHeight",4,"roofOverhang",3,"includePorchRailings",true));
                    p.put("includeRafters",true);
                    p.put("includeFlyingRafters",true);
                    p.put("includeRidgeCaps",true);
                    p.put("includeBargeboards",true);
                    var env=TailiangTimberHallBuilder.envelope(p);
                    var states=generate(p);
                    int halfW=env.outerWidth()/2,halfD=env.outerDepth()/2;
                    for(int x=-halfW-1;x<=halfW+1;x++) for(int z=-halfD-1;z<=halfD;z++) {
                        var base=states.get(at(facing,x,0,z));
                        assertEquals(Math.abs(x)<=halfW && Math.abs(z)<=halfD,base!=null&&!base.isAir());
                    }
                    int[] axis=TailiangTimberHallBuilder.bayAxis(env.width(),dims[2]);
                    for(int x=axis[dims[2]/2]+1;x<axis[dims[2]/2+1];x++)
                        for(int z=env.depth()/2;z<=halfD;z++) for(int y=5;y<=7;y++)
                            assertTrue(states.get(at(facing,x-env.width()/2,y,z)).isAir(),"clear gate and porch");
                }
    }

    @Test void squareHipHasNoPairedCapsAndZeroOverhangAddsNoRafters() {
        for(int size:new int[]{24,25}) {
            var p=new HashMap<String,Object>(Map.of("width",size,"depth",size,"roofType","wu_dian",
                    "includeSubEaves",false,"roofOverhang",0));
            var off=generate(p);
            p.put("includeFlyingRafters",true);
            p.put("includeRafters",true);
            p.put("includeRidgeCaps",true);
            assertEquals(off,generate(p));
        }
    }

    @Test void oneBlockProjectionKeepsFlyingTipsAboveTheContinuousFascia() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int height:new int[]{5,6,7,9}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType","xie_shan",
                        "doubleEaves",true,"hallHeight",height,"facing",facing.name(),"roofOverhang",1,
                        "anchorMode","corner","includeBrackets",false,"roofRise",8));
                var off=generate(p);
                p.put("includeFlyingRafters",true);
                var on=generate(p);
                int fascia=height==5?6:height;
                for (int x=0;x<25;x++) for (int z:new int[]{-1,15})
                    assertFalse(on.get(at(facing,x,fascia,z)).isAir());
                for (int z=0;z<15;z++) for (int x:new int[]{-1,25})
                    assertFalse(on.get(at(facing,x,fascia,z)).isAir());
                for (int y=3;y<=5;y++) assertTrue(on.get(at(facing,12,y,15)).isAir());
                var tip=at(facing,12,height+1,15);
                if (height==5) assertEquals(off.get(tip),on.get(tip));
                else {
                    assertTrue(off.get(tip).isAir());
                    assertTrue(on.get(tip).isOf(Blocks.DARK_OAK_SLAB));
                    assertEquals(net.minecraft.block.enums.SlabType.TOP,on.get(tip).get(Properties.SLAB_TYPE));
                    assertFalse(on.get(tip.up()).isAir());
                }
            }
    }

    @Test void shortProjectionFlyingTipsOnlyUseVacantSeatsBetweenBrackets() {
        for (String form:List.of("wu_dian","xie_shan")) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"doubleEaves",true,
                    "roofRise",8,"roofOverhang",1,"anchorMode","corner","includeBrackets",true));
            var off=generate(p);
            p.put("includeFlyingRafters",true);
            var on=generate(p);
            for (var cell:off.entrySet()) if (!cell.getValue().isAir())
                assertEquals(cell.getValue(),on.get(cell.getKey()));
            int free=0;
            for (int x=0;x<=24;x+=2) for (int z:new int[]{-1,15}) {
                var tip=ORIGIN.add(x,8,z);
                if (!off.get(tip).isAir()) continue;
                assertTrue(on.get(tip).isOf(Blocks.DARK_OAK_SLAB));
                assertFalse(on.get(tip.up()).isAir());
                free++;
            }
            assertTrue(free>0 && free<26);
        }
    }

    @Test void tightEaveGapReportsSkippedUpperTipsWithoutReplacingLowerTiles() {
        for (String form:List.of("wu_dian","xie_shan")) for (int rise:new int[]{4,8}) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"doubleEaves",true,
                    "roofRise",rise,"roofCornerLift",3,"roofOverhang",1,"anchorMode","corner","includeBrackets",false));
            var off=generate(p);
            p.put("includeFlyingRafters",true);
            var result=TailiangTimberHallBuilder.generate(p,ORIGIN,null,null);
            var on=new HashMap<BlockPos,BlockState>();
            result.getBlocks().forEach(cell->on.put(cell.getPos(),cell.getTargetState()));
            for (var cell:off.entrySet()) if (!cell.getValue().isAir())
                assertEquals(cell.getValue(),on.get(cell.getKey()));
            String desc=result.getDescription();
            assertTrue(desc.contains("下檐落位40/40格"),desc);
            assertTrue(desc.contains("上下瓦面最小净距"+(rise==4?0:1)+"格"),desc);
            if (rise==4) {
                assertTrue(desc.contains("上檐落位4/28格"),desc);
                assertTrue(desc.contains("下层瓦面占用24格"),desc);
            }
            assertEquals(rise==4,desc.contains("上檐椽位受限"),desc);
            assertTrue(desc.contains("计入已落位椽子后最小净距"+(rise==4?"0":"0.5")+"格"),desc);
            assertFalse(desc.contains("请核对檐间留空"),desc);
            p.put("flying_rafter_block","minecraft:oak_planks");
            var fullHall = TailiangTimberHallBuilder.generate(p,ORIGIN,null,null);
            String full = fullHall.getDescription();
            assertTrue(full.contains("计入已落位椽子后最小净距0格"),full);
            var actual = new HashMap<BlockPos,BlockState>();
            fullHall.getBlocks().forEach(c -> actual.put(c.getPos(),c.getTargetState()));
            long contacts = actual.entrySet().stream().filter(e -> e.getValue().isOf(Blocks.OAK_PLANKS)
                    && off.get(e.getKey()).isAir()
                    && actual.get(e.getKey().down()).isOf(Blocks.DEEPSLATE_TILES)).count();
            if (rise==4) assertEquals(4,contacts);
            assertTrue(full.contains("上檐椽与下檐瓦面贴合"+contacts+"处，请核对檐间留空"),full);
            if (rise==4) assertTrue(desc.contains("下檐实际起翘1格，上檐实际起翘2格"),desc);
            var seat=ORIGIN.add(12,rise==4?10:12,2);
            if (rise==4) assertTrue(on.get(seat).isOf(Blocks.DEEPSLATE_TILES));
            else assertTrue(on.get(seat).isOf(Blocks.DARK_OAK_SLAB));
        }
    }

    @Test void upperAndLowerTipsUseSeparateUndersidesAndRespectRoofOmission() {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType","wu_dian","doubleEaves",true,
                "roofRise",14,"roofOverhang",3,"anchorMode","corner","includeBrackets",false));
        var off=generate(p);
        p.put("includeFlyingRafters",true);
        var on=generate(p);
        for(var e:off.entrySet()) if(!e.getValue().isAir()) assertEquals(e.getValue(),on.get(e.getKey()));
        for(int z:new int[]{-3,0}) {
            int count=0;
            for(int y=8;y<23;y++) {
                var pos=ORIGIN.add(12,y,z);
                if(on.get(pos).isOf(Blocks.DARK_OAK_SLAB) && off.get(pos).isAir()) {
                    assertFalse(off.get(pos.up()).isAir());
                    count++;
                }
            }
            assertEquals(1,count,"tier at "+z);
        }
        p.put("roofType","none");
        p.put("includeFlyingRafters",false);
        var plain=generate(p);
        p.put("includeFlyingRafters",true);
        p.put("includeRafters",true);
        p.put("includeRidgeCaps",true);
        assertTrue(plain.equals(generate(p)));
    }

    @Test void eaveFinishesRespectRotationAndKeepTheFasciaAtTheInnerSeat() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType","xie_shan",
                    "anchorMode","corner","facing",facing.name(),"includeSubEaves",false,"roofOverhang",3,
                    "includeBrackets",false,"includeRafters",true,"includeFlyingRafters",true));
            p.put("rafter_block","minecraft:oak_log");
            p.put("flying_rafter_block","minecraft:birch_slab");
            p.put("fascia_block","minecraft:bricks");
            var result=generate(p);
            var beam=result.get(at(facing,12,8,16));
            assertTrue(beam.isOf(Blocks.OAK_LOG));
            assertEquals(facing.getAxis(),beam.get(Properties.AXIS));
            var tip=result.get(at(facing,12,8,17));
            assertTrue(tip.isOf(Blocks.BIRCH_SLAB));
            assertEquals(net.minecraft.block.enums.SlabType.TOP,tip.get(Properties.SLAB_TYPE));
            assertTrue(result.get(at(facing,12,8,15)).isOf(Blocks.BRICKS));
            p.put("rafter_block","minecraft:oak_planks");
            assertTrue(generate(p).get(at(facing,12,8,16)).isOf(Blocks.OAK_PLANKS));
            p.put("flying_rafter_block","minecraft:oak_fence");
            assertThrows(IllegalArgumentException.class,()->generate(p));
            p.put("includeFlyingRafters",false);
            assertTrue(generate(p).get(at(facing,12,8,17)).isOf(Blocks.OAK_PLANKS));
        }
    }

    @Test void rafterRunsFollowRoofAndRotateWithoutOverwritingStructure() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType","xie_shan",
                    "anchorMode","corner","facing",facing.name(),"includeSubEaves",false,"roofOverhang",3,
                    "includeBrackets",false,"includeBargeboards",true,"roofCornerLift",2));
            var off=generate(p);
            p.put("includeRafters",true);
            p.put("includeFlyingRafters",true);
            var on=generate(p);
            for(var e:off.entrySet()) if(!e.getValue().isAir()) assertEquals(e.getValue(),on.get(e.getKey()));
            for(int x:new int[]{10,12,14}) {
                var beam=on.get(at(facing,x,8,16));
                assertTrue(beam.isOf(Blocks.DARK_OAK_LOG));
                assertEquals(facing.getAxis(),beam.get(Properties.AXIS));
                var tip=on.get(at(facing,x,8,17));
                assertTrue(tip.isOf(Blocks.DARK_OAK_SLAB));
                assertEquals(net.minecraft.block.enums.SlabType.TOP,tip.get(Properties.SLAB_TYPE));
            }
            assertTrue(on.get(at(facing,11,8,17)).isAir());
        }
    }

    @Test void deepHipCapsFollowActualRidgeInAllOrientations() {
        for (boolean two:List.of(false,true))
            for (var facing:List.of(Direction.SOUTH,Direction.WEST,Direction.NORTH,Direction.EAST)) {
                var p=new HashMap<String,Object>(Map.of("width",15,"depth",25,"baysX",3,"roofType","wu_dian",
                        "includeSubEaves",false,"facing",facing.name(),"roofOverhang",3,"roofRise",10,
                        "doubleEaves",two,"roofCornerLift",2));
                var off=generate(p);
                p.put("includeRidgeCaps",true);
                var on=generate(p);
                var expected=Set.of(at(facing,0,20,-5),at(facing,0,20,5));
                var changed=new HashSet<BlockPos>();
                on.forEach((pos,state)->{
                    if(!state.equals(off.get(pos))) changed.add(pos);
                });
                assertEquals(expected,changed,facing+" double="+two);
                for(var pos:expected) {
                    assertTrue(on.get(pos).isOf(Blocks.DEEPSLATE_TILE_SLAB));
                    assertTrue(on.get(pos.down()).isOf(Blocks.DEEPSLATE_TILES));
                }
                for(int z=-5;z<=5;z++)
                    assertTrue(on.get(at(facing,0,19,z)).isOf(Blocks.DEEPSLATE_TILES));
            }
    }

    @Test void individualRidgeCapsRestOnTilesAsLowerSlabs() {
        var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner",
                "roofType","xuan_shan","roofRise",8,"roofOverhang",1,"includeSubEaves",false,
                "includeRidgeCaps",true,"roof_slab_block","minecraft:brick_slab"));
        for(int x:new int[]{-1,25}) {
            var cap=ORIGIN.add(x,18,7);
            assertFalse(states.get(cap.down()).isAir());
            assertTrue(states.get(cap).isOf(Blocks.BRICK_SLAB));
            assertEquals(net.minecraft.block.enums.SlabType.BOTTOM,states.get(cap).get(Properties.SLAB_TYPE));
        }
    }

    @Test void timberGrainFollowsTheFacadeAndDepthWhileSeatsRemainVertical() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                    "facing",facing.name(),"trim_block","minecraft:oak_log","includeBrackets",false,
                    "roofType","none","includeSubEaves",false,"pillar_block","minecraft:bricks"));
            var across=facing.getAxis()==Direction.Axis.X?Direction.Axis.Z:Direction.Axis.X;
            for(boolean painted:List.of(false,true)) {
                params.put("includeBeamPainting",painted);
                params.put("beam_paint_block","minecraft:birch_log");
                var states=generate(params);
                var beam=states.get(at(facing,1,8,0));
                assertTrue(beam.isOf(painted?Blocks.BIRCH_LOG:Blocks.OAK_LOG));
                assertEquals(across,beam.get(Properties.AXIS));
                assertEquals(facing.getAxis(),states.get(at(facing,0,8,1)).get(Properties.AXIS));
                assertEquals(Direction.Axis.Y,states.get(at(facing,3,8,0)).get(Properties.AXIS));
                assertEquals(across,states.get(at(facing,1,4,0)).get(Properties.AXIS));
                assertEquals(facing.getAxis(),states.get(at(facing,0,4,1)).get(Properties.AXIS));
                assertEquals(facing.getAxis(),states.get(at(facing,3,6,1)).get(Properties.AXIS));
            }
        }
    }

    @Test void independentSlopeFinishAndUphillStairsFollowTheRotatedEaves() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                    "facing",facing.name(),"roofType","xuan_shan","includeSubEaves",false,
                    "roofOverhang",1,"roofRise",8,"roof_block","minecraft:bricks",
                    "roof_stairs_block","minecraft:quartz_block"));
            var solid=generate(p);
            assertTrue(solid.get(at(facing,12,17,7)).isOf(Blocks.BRICKS));
            p.put("roof_stairs_block","minecraft:quartz_stairs");
            var stepped=generate(p);
            for(int z:new int[]{-1,15}) {
                var pos=at(facing,12,9,z);
                assertTrue(solid.get(pos).isOf(Blocks.QUARTZ_BLOCK));
                var stair=stepped.get(pos);
                assertTrue(stair.isOf(Blocks.QUARTZ_STAIRS));
                assertEquals(z<0?facing:facing.getOpposite(),stair.get(Properties.HORIZONTAL_FACING));
                assertEquals(net.minecraft.block.enums.BlockHalf.BOTTOM,stair.get(Properties.BLOCK_HALF));
                assertEquals(net.minecraft.block.enums.StairShape.STRAIGHT,stair.get(Properties.STAIR_SHAPE));
            }
        }
    }

    @Test void raisedRidgeFollowsUpperTierAndReservesOnlyEnabledCaps() {
        for (boolean two:List.of(false,true)) for (boolean caps:List.of(false,true)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType","xie_shan",
                    "includeSubEaves",false,"anchorMode","corner","roofOverhang",2,"roofRise",10,
                    "doubleEaves",two,"ridge_block","minecraft:bricks","ridge_slab_block","minecraft:brick_slab"));
            var plain=generate(p);
            p.put("includeRaisedRidge",true);
            p.put("includeRidgeCaps",caps);
            var result=generate(p);
            int end=two?5:2;
            for (int x=end;x<=24-end;x++) {
                var pos=ORIGIN.add(x,20,7);
                assertTrue(plain.getOrDefault(pos,Blocks.AIR.getDefaultState()).isAir());
                assertTrue(result.get(pos.down()).isOf(Blocks.BRICKS));
                boolean cap=caps && (x==end || x==24-end);
                assertTrue(result.get(pos).isOf(cap?Blocks.DEEPSLATE_TILE_SLAB:Blocks.BRICK_SLAB));
                assertEquals(cap?net.minecraft.block.enums.SlabType.DOUBLE:net.minecraft.block.enums.SlabType.BOTTOM,
                        result.get(pos).get(Properties.SLAB_TYPE));
            }
        }
    }

    @Test void ridgeCapsRespectActualVergeAndUpperTierInset() {
        for(boolean two:List.of(false,true)) for(String form:List.of("wu_dian","xie_shan","xuan_shan","ying_shan")) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"includeSubEaves",false,
                    "anchorMode","corner","roofOverhang",2,"roofRise",10,"doubleEaves",two));
            var off=generate(p);
            p.put("includeRidgeCaps",true);
            var on=generate(p);
            int inset=two?3:0;
            int end=switch(form) {
                case "wu_dian" -> 7;
                case "xie_shan" -> inset+2;
                case "xuan_shan" -> inset-2;
                default -> inset;
            };
            var expected=Set.of(ORIGIN.add(end,20,7),ORIGIN.add(24-end,20,7));
            var changed=new HashSet<BlockPos>();
            for(var e:on.entrySet()) if(!e.getValue().equals(off.get(e.getKey()))) {
                changed.add(e.getKey());
                assertTrue(e.getValue().isOf(Blocks.DEEPSLATE_TILE_SLAB));
                assertTrue(off.get(e.getKey().down()).isOf(Blocks.DEEPSLATE_TILES));
            }
            assertEquals(expected,changed,form+" double="+two);
        }
    }

    @Test void prefixedDoubleEavesMatchExplicitTierGeometry() {
        var expected=generate(Map.of("roofType","xie_shan","doubleEaves",true));
        for(String key:List.of("roofType","roof_type")) for(String value:List.of("重檐歇山","double_eave_xie_shan"))
            assertTrue(expected.equals(generate(Map.of(key,value))),key+" "+value);
    }

    @Test void bargeboardsOccupyFreeSpaceOutsideGablesWithoutReplacingTiles() {
        for(String form:List.of("xuan_shan","xie_shan")) for(boolean two:List.of(false,true)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"includeSubEaves",false,
                    "anchorMode","corner","roofOverhang",2,"roofRise",12,"doubleEaves",two));
            var off=generate(p);
            p.put("includeBargeboards",true);
            var on=generate(p);
            int left=0,right=0;
            int edge=(two?3:0)+(form.equals("xuan_shan")?-2:1);
            for(var e:on.entrySet()) if(!e.getValue().equals(off.get(e.getKey()))) {
                assertTrue(off.get(e.getKey()).isAir());
                assertTrue(e.getValue().isOf(Blocks.DARK_OAK_PLANKS));
                int x=e.getKey().getX()-ORIGIN.getX();
                if(x==edge) left++;
                else if(x==24-edge) right++;
                else fail("outside verge");
            }
            assertTrue(left>0,form+" double="+two);
            assertEquals(left,right);
        }
    }

    @Test void authoredSpansDriveColumnsOpeningAndPorchRailsAcrossRotations() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",5,"baySpansX","3,5,8,5,3",
                    "anchorMode","corner","facing",facing.name(),"includeSubEaves",true,"includePorchRailings",true));
            var states=generate(p);
            for(int x:new int[]{3,6,11,19,24,27})
                assertTrue(states.get(at(facing,x,5,17)).isOf(Blocks.DARK_OAK_LOG));
            for(int x=12;x<=18;x++) {
                for(int z=17;z<=20;z++) assertTrue(states.get(at(facing,x,3,z)).isAir());
                assertTrue(states.get(at(facing,x,2,21)).isOf(Blocks.STONE_BRICK_STAIRS));
            }
            assertTrue(states.get(at(facing,1,3,20)).isOf(Blocks.DARK_OAK_FENCE));
            assertTrue(states.get(at(facing,0,3,20)).isOf(Blocks.DARK_OAK_LOG));
            p.put("includeEntrance",false);
            assertTrue(generate(p).get(at(facing,14,3,20)).isOf(Blocks.DARK_OAK_FENCE));
        }
    }

    @Test void invalidSpansNeverSilentlyMoveOuterColumns() {
        for(String spans:List.of("3,5,8,5","3,5,9,5,3","2,6,8,5,3","3,a,8,5,3"))
            assertThrows(IllegalArgumentException.class,()->generate(Map.of("width",25,"baysX",5,"baySpansX",spans)));
    }

    @Test void gableTrimOnlyReplacesWallInContinuousRunsEndingAtRoof() {
        for(String form:List.of("xuan_shan","xie_shan","wu_dian")) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"includeSubEaves",false));
            var off=generate(p);
            p.put("includeGableTrim",true);
            var on=generate(p);
            int changes=0;
            for(var e:on.entrySet()) if(!e.getValue().equals(off.get(e.getKey()))) {
                assertTrue(off.get(e.getKey()).isOf(Blocks.RED_TERRACOTTA));
                assertTrue(e.getValue().isOf(Blocks.DARK_OAK_PLANKS));
                var top=e.getKey();
                while (on.get(top.up()).isOf(Blocks.DARK_OAK_PLANKS)
                        && off.get(top.up()).isOf(Blocks.RED_TERRACOTTA)) top=top.up();
                var above=on.get(top.up());
                assertTrue(above.isOf(Blocks.DEEPSLATE_TILES)||above.isOf(Blocks.DEEPSLATE_BRICK_STAIRS));
                assertEquals(off.get(top.up()),above);
                changes++;
            }
            assertEquals(!form.equals("wu_dian"),changes>0);
        }
    }

    @Test void porchPostsFrameTheEntireStairRunWithoutAdjacentDuplicateColumns() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int h:new int[]{1,4}) for (boolean rails:new boolean[]{true,false}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",5,"baySpansX","3,5,8,5,3",
                        "anchorMode","corner","facing",facing.name(),"includeSubEaves",true,"subEavesDepth",3,
                        "includePorchRailings",rails,"platformHeight",h));
                p.put("bayWidth",rails?3:2);
                var states=generate(p);
                for (int x:new int[]{11,19}) {
                    for (int y=h+1;y<=h+4;y++)
                        assertTrue(states.get(at(facing,x,y,20)).isOf(Blocks.DARK_OAK_LOG),"post x="+x+" y="+y);
                    assertTrue(states.get(at(facing,x==11?10:20,h+2,20)).isAir());
                }
                for (int x=12;x<=18;x++) {
                    for (int z=17;z<=20;z++) for (int y=h+1;y<=h+3;y++)
                        assertTrue(states.get(at(facing,x,y,z)).isAir());
                    for (int i=0;i<=h;i++)
                        assertTrue(states.get(at(facing,x,h-i,21+i)).isOf(Blocks.STONE_BRICK_STAIRS));
                }
                p.put("includeEntrance",false);
                var closed=generate(p);
                for (int x:new int[]{11,19}) assertTrue(closed.get(at(facing,x,h+2,20)).isAir());
                assertTrue(closed.get(at(facing,rails?15:14,h+2,20)).isOf(Blocks.DARK_OAK_LOG));
            }
    }

    @Test void evenWidthEntranceKeepsBothEdgesThroughPorchAndStepsCanBeDisabled() {
        var p=new HashMap<String,Object>(Map.of("width",21,"depth",15,"baysX",4,"anchorMode","corner",
                "includeSubEaves",true,"subEavesDepth",3,"foundation_block","minecraft:quartz_block"));
        var states=generate(p);
        // Axes 10 and 15, plus three cells of porch on each side.
        for(int x=13;x<=18;x++) {
            boolean inside=x>13 && x<18;
            for(int z=21;z<=23;z++) {
                var tread=states.get(at(Direction.SOUTH,x,23-z,z));
                assertEquals(inside,tread!=null && tread.isOf(Blocks.QUARTZ_STAIRS));
            }
            if(inside) for(int z=17;z<=20;z++)
                assertTrue(states.get(at(Direction.SOUTH,x,3,z)).isAir());
        }
        p.put("includeEntranceSteps",false);
        var off=generate(p);
        for(int y=0;y<=2;y++) assertTrue(off.get(at(Direction.SOUTH,14,y,21)).isAir());
    }

    @Test void outerStairClearanceStopsAtDoorEdgesAndRespectsOptOuts() {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"platformHeight",4,
                "baysX",5,"baySpansX","3,5,8,5,3","anchorMode","corner","includeSubEaves",true,
                "includePorchRailings",true,"subEavesDepth",3));
        var states=generate(p);
        for(int x=12;x<=18;x++) {
            assertTrue(states.get(ORIGIN.add(x,0,25)).isOf(Blocks.STONE_BRICK_STAIRS));
            for(int y=1;y<=2;y++) assertTrue(states.get(ORIGIN.add(x,y,25)).isAir());
            assertNull(states.get(ORIGIN.add(x,3,25)));
        }
        for(int x:new int[]{11,19}) assertNull(states.get(ORIGIN.add(x,1,25)));
        for(String option:List.of("includeEntrance","includeEntranceSteps")) {
            p.put(option,false);
            assertNull(generate(p).get(ORIGIN.add(15,1,25)));
            p.remove(option);
        }
    }

    @Test void architravePartsFollowEachUnequalBayAndKeepFallbackColour() {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",19,"baysX",3,"baysZ",3,
                "baySpansX","5,12,7","anchorMode","corner","includeSubEaves",false,
                "includeBeamPainting",true,"beam_paint_block","minecraft:blue_terracotta"));
        var base=generate(p);
        p.put("beam_band_block","minecraft:gold_block");
        p.put("beam_shoulder_block","minecraft:bricks");
        var partial=generate(p);
        p.put("beam_centre_block","minecraft:emerald_block");
        var result=generate(p);
        for (int z:new int[]{0,18}) {
            for (int x:new int[]{0,5,17,24})
                assertEquals(base.get(ORIGIN.add(x,8,z)),result.get(ORIGIN.add(x,8,z)));
            for (int x:new int[]{1,4,6,16,18,23})
                assertTrue(result.get(ORIGIN.add(x,8,z)).isOf(Blocks.GOLD_BLOCK));
            for (int x:new int[]{7,8,14,15,19,22})
                assertTrue(result.get(ORIGIN.add(x,8,z)).isOf(Blocks.BRICKS));
            for (int x:new int[]{2,3,9,10,11,12,13,20,21}) {
                assertTrue(partial.get(ORIGIN.add(x,8,z)).isOf(Blocks.BLUE_TERRACOTTA));
                assertTrue(result.get(ORIGIN.add(x,8,z)).isOf(Blocks.EMERALD_BLOCK));
            }
        }
    }

    @Test void inheritedArchitravePaintMustHaveFullCollision() {
        var p=new HashMap<String,Object>(Map.of("includeBeamPainting",true,
                "includeBrackets",false,"paint_block","minecraft:oak_slab"));
        assertThrows(IllegalArgumentException.class,()->generate(p));
        p.put("beam_paint_block","minecraft:blue_terracotta");
        assertTrue(generate(p).containsValue(Blocks.BLUE_TERRACOTTA.getDefaultState()));
    }

    @Test void architraveColourChangesOnlyTheSpacesBetweenColumnHeads() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",19,"baysX",3,"baysZ",3,
                    "baySpansX","5,12,7","anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",false,"beam_paint_block","minecraft:blue_terracotta"));
            var before=generate(p);
            p.put("includeBeamPainting",true);
            var after=generate(p);
            assertEquals(before.keySet(),after.keySet());
            var expected=new HashMap<>(before);
            for (int x=1;x<24;x++) if (x!=5 && x!=17) for (int z:new int[]{0,18})
                expected.put(at(facing,x,8,z),Blocks.BLUE_TERRACOTTA.getDefaultState());
            for (int z=1;z<18;z++) if (z!=6 && z!=12) for (int x:new int[]{0,24})
                expected.put(at(facing,x,8,z),Blocks.BLUE_TERRACOTTA.getDefaultState());
            assertEquals(expected,after);
            p.put("includePainting",false);
            var off=generate(p);
            p.put("includeBeamPainting",false);
            assertEquals(off,generate(p));
        }
    }

    @Test void caissonKeepsTheCentreOpenAndHonoursCeilingOptOut() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",19,"baysX",3,"baysZ",3,
                    "anchorMode","corner","facing",facing.name(),"includeSubEaves",false,
                    "caisson_block","minecraft:gold_block","ceiling_block","minecraft:birch_planks"));
            p.put("includeCaisson",true);
            var result=generate(p);
            assertTrue(result.getOrDefault(at(facing,12,6,9),Blocks.AIR.getDefaultState()).isAir());
            assertTrue(result.get(at(facing,11,6,9)).isOf(Blocks.GOLD_BLOCK));
            for (int x=11;x<=13;x++) for (int z=8;z<=10;z++)
                assertTrue(result.get(at(facing,x,7,z)).isOf(Blocks.BIRCH_PLANKS));
            p.put("includeCeiling",false);
            assertThrows(IllegalArgumentException.class,()->generate(p));
            p.put("includeCaisson",false);
            var disabled=generate(p);
            p.remove("includeCaisson");
            assertEquals(disabled,generate(p));
        }
    }

    @Test void ceilingPreservesFramingAndAisleTracksUnequalBays() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            for (int height:new int[]{5,7,12}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,
                        "baySpansX","5,12,7","anchorMode","corner","facing",facing.name(),
                        "hallHeight",height,"includeSubEaves",false,"ceiling_block","minecraft:birch_planks"));
                var before=generate(p);
                p.put("includeCeiling",true);
                p.put("aisle_block","minecraft:andesite");
                var after=generate(p);
                int level=2+Math.max(4,height-Math.min(3,height-3));
                int panels=0;
                for (int x=1;x<24;x++) for (int z=1;z<14;z++) {
                    var pos=at(facing,x,level,z);
                    if (before.getOrDefault(pos,Blocks.AIR.getDefaultState()).isAir()) {
                        assertTrue(after.get(pos).isOf(Blocks.BIRCH_PLANKS));
                        panels++;
                    } else assertEquals(before.get(pos),after.get(pos));
                    var floor=at(facing,x,2,z);
                    if (x>=6 && x<=16) assertTrue(after.get(floor).isOf(Blocks.ANDESITE));
                    else assertEquals(before.get(floor),after.get(floor));
                }
                assertTrue(panels>0);
                p.put("includeEntrance",false);
                var closed=generate(p);
                p.remove("aisle_block");
                assertEquals(generate(p),closed);
            }
        }
    }

    @Test void foldedScreensStayBesideTheOpeningAndRespectTheStairPosts() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                    "facing",facing.name(),"includeSubEaves",false,"includeFoldedScreens",true,
                    "threshold_block","minecraft:andesite","door_panel_block","minecraft:birch_planks",
                    "door_lintel_block","minecraft:bricks","transom_block","minecraft:glass"));
            var on=generate(p);
            for (int x=11;x<=13;x++) {
                assertTrue(on.get(at(facing,x,2,14)).isOf(Blocks.ANDESITE));
                assertTrue(on.get(at(facing,x,6,14)).isOf(Blocks.BRICKS));
                assertTrue(on.get(at(facing,x,7,14)).isOf(Blocks.GLASS));
                for(int y=3;y<=5;y++) for(int z=14;z<=15;z++) assertTrue(on.get(at(facing,x,y,z)).isAir());
            }
            for(int x:new int[]{10,14}) {
                assertTrue(on.get(at(facing,x,3,15)).isOf(Blocks.BIRCH_PLANKS));
                assertTrue(on.get(at(facing,x,4,15)).isOf(Blocks.IRON_BARS));
                assertTrue(on.get(at(facing,x,4,14)).isOf(Blocks.DARK_OAK_LOG));
            }
            p.put("includeStairRailings",true);
            p.put("stair_post_block","minecraft:polished_andesite");
            var rails=generate(p);
            assertTrue(rails.get(at(facing,10,4,15)).isOf(Blocks.POLISHED_ANDESITE));
            p.put("includeEntrance",false);
            var closed=generate(p);
            for(var key:List.of("threshold_block","door_panel_block","door_lintel_block","transom_block","includeFoldedScreens"))
                p.remove(key);
            assertEquals(closed,generate(p));
        }
    }

    @Test void dividedWindowsRespectGridDoorAndWindowOptOut() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,"baySpansX","7,10,7",
                    "baysZ",2,"facing",facing.name(),"anchorMode","corner","includeSubEaves",false,
                    "window_mullion_block","minecraft:oak_log","window_panel_block","minecraft:birch_planks"));
            var hall=TailiangTimberHallBuilder.generateWithAudit(p,ORIGIN,null,null);
            assertTrue(hall.audit().issues().stream().noneMatch(issue->issue.code().equals("HALL_WINDOW")));
            var cells=generate(p);
            for (int x:new int[]{2,5,10,14,19,22}) {
                assertTrue(cells.get(at(facing,x,5,0)).isOf(Blocks.OAK_LOG));
                assertTrue(cells.get(at(facing,x,3,0)).isOf(Blocks.BIRCH_PLANKS));
            }
            for (int x:new int[]{0,24}) for (int z:new int[]{2,5,9,12})
                assertTrue(cells.get(at(facing,x,5,z)).isOf(Blocks.OAK_LOG));
            assertTrue(cells.get(at(facing,1,5,0)).isOf(Blocks.IRON_BARS));
            for (int x=8;x<17;x++) for (int y=3;y<=5;y++)
                assertTrue(cells.get(at(facing,x,y,14)).isAir());
            p.put("includeWindows",false);
            var closed=generate(p);
            p.remove("window_panel_block");
            p.remove("window_mullion_block");
            assertEquals(closed,generate(p));
        }
    }

    @Test void porchRailsFollowColumnsAndLeaveTheLandingOpen() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"bayWidth",4,"anchorMode","corner",
                    "facing",facing.name(),"subEavesDepth",3,"includePorchRailings",true,"includePorchPosts",true,
                    "porch_rail_block","minecraft:bricks","porch_post_block","minecraft:andesite"));
            p.put("baysX",7);
            p.put("baysZ",4);
            p.put("includeStairRailings",true);
            var on=generate(p);
            for (int z:new int[]{0,20}) {
                assertTrue(on.get(at(facing,0,3,z)).isOf(Blocks.DARK_OAK_LOG));
                assertTrue(on.get(at(facing,1,3,z)).isOf(Blocks.BRICKS));
                for (int x:new int[]{2,28}) for (int y:new int[]{3,4})
                    assertTrue(on.get(at(facing,x,y,z)).isOf(Blocks.ANDESITE));
            }
            for (int x=14;x<=16;x++) for (int y=3;y<=5;y++)
                assertTrue(on.get(at(facing,x,y,20)).isAir());
            p.put("includePorchPosts",false);
            assertTrue(generate(p).get(at(facing,2,3,0)).isOf(Blocks.BRICKS));
            p.put("includePorchRailings",false);
            assertTrue(generate(p).get(at(facing,2,3,0)).isAir());
        }
    }

    @Test void stairRailsKeepTheFullPassageAndExtendOnlyTheTwoSideStrips() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int h:new int[]{1,2,4}) for (boolean porch:new boolean[]{false,true}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                        "facing",facing.name(),"includeSubEaves",porch,"platformHeight",h,
                        "includePorchRailings",true,"subEavesDepth",3,"stair_rail_block","minecraft:bricks",
                        "stair_post_block","minecraft:polished_andesite"));
                var plain=generate(p);
                p.put("includeStairRailings",true);
                var built=TailiangTimberHallBuilder.generateWithAudit(p,ORIGIN,null,null);
                assertTrue(built.audit().issues().isEmpty(),built.audit().issues().toString());
                var cells=new HashMap<BlockPos,BlockState>();
                built.structure().getBlocks().forEach(cell->cells.put(cell.getPos(),cell.getTargetState()));
                int shift=porch?3:0;
                for (int i=0;i<=h;i++) {
                    int z=15+2*shift+i;
                    for (int x=11+shift;x<=13+shift;x++) for (int y=0;y<=h+2;y++)
                        assertEquals(plain.get(at(facing,x,y,z)),cells.get(at(facing,x,y,z)));
                    for (int x:new int[]{10+shift,14+shift}) {
                        var seat=at(facing,x,h-i,z);
                        boolean end=i==0 || i==h;
                        for (int y=0;y<=h-i;y++) assertFalse(cells.get(at(facing,x,y,z)).isAir());
                        assertTrue(cells.get(seat.up()).isOf(end?Blocks.POLISHED_ANDESITE:Blocks.BRICKS));
                        if (end) assertTrue(cells.get(seat.up(2)).isOf(Blocks.POLISHED_ANDESITE));
                    }
                }
                p.put("includeEntranceSteps",false);
                var disabled=generate(p);
                p.put("includeStairRailings",false);
                assertEquals(disabled,generate(p));
            }
    }

    @Test void terraceCoursesAndStairSidesStayInsideTheOriginalEnvelope() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (int h:new int[]{1,2,4}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                        "facing",facing.name(),"includeSubEaves",false,"platformHeight",h,
                        "foundation_block","minecraft:andesite","floor_block","minecraft:oak_planks"));
                var plain=generate(p);
                p.put("plinth_base_block","minecraft:polished_andesite");
                p.put("plinth_body_block","minecraft:calcite");
                p.put("plinth_edge_block","minecraft:smooth_stone");
                p.put("stair_block","minecraft:quartz_stairs");
                p.put("stair_side_block","minecraft:bricks");
                var cells=generate(p);
                assertEquals(plain.keySet(),cells.keySet());
                for (int x=0;x<25;x++) for(int z=0;z<15;z++) {
                    boolean rim=x==0 || z==0 || x==24 || z==14;
                    assertTrue(cells.get(at(facing,x,0,z)).isOf(rim?Blocks.POLISHED_ANDESITE:Blocks.ANDESITE));
                    assertTrue(cells.get(at(facing,x,h,z)).isOf(rim?Blocks.SMOOTH_STONE:Blocks.OAK_PLANKS));
                    for(int y=1;y<h;y++) assertTrue(cells.get(at(facing,x,y,z)).isOf(rim?Blocks.CALCITE:Blocks.ANDESITE));
                }
                for (int i=0;i<=h;i++) for(int x=11;x<=13;x++) {
                    var step=at(facing,x,h-i,15+i);
                    assertTrue(cells.get(step).isOf(Blocks.QUARTZ_STAIRS));
                    assertEquals(facing.getOpposite(),cells.get(step).get(Properties.HORIZONTAL_FACING));
                    for(int y=0;y<h-i;y++)
                        assertTrue(cells.get(at(facing,x,y,15+i)).isOf(x==12?Blocks.ANDESITE:Blocks.BRICKS));
                }
            }
        assertThrows(IllegalArgumentException.class,()->generate(Map.of("stair_block","minecraft:stone")));
        for (String key:List.of("plinth_base_block","plinth_body_block","plinth_edge_block","stair_side_block"))
            assertThrows(IllegalArgumentException.class,()->generate(Map.of(key,"minecraft:stone_slab")));
        assertDoesNotThrow(()->generate(Map.of("includeEntranceSteps",false,"stair_block","minecraft:stone")));
    }

    @Test void stepsFollowDoorAndRestOnFoundationAtEveryPlatformHeight() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.WEST,Direction.EAST))
            for(int h=1;h<=4;h++) {
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                        "includeSubEaves",false,"platformHeight",h,"foundation_block","minecraft:andesite"));
                for(int tier=0;tier<=h;tier++) for(int x=11;x<=13;x++) {
                    var stair=states.get(at(facing,x,h-tier,15+tier));
                    assertNotNull(stair);
                    assertTrue(stair.isOf(Blocks.ANDESITE_STAIRS));
                    for(int head=1;head<=2;head++) {
                        var clear=states.get(at(facing,x,h-tier+head,15+tier));
                        assertNotNull(clear,"clearance must be explicitly planned even past the eave margin");
                        assertTrue(clear.isAir());
                    }
                    assertEquals(facing.getOpposite(),stair.get(Properties.HORIZONTAL_FACING));
                    for(int y=0;y<h-tier;y++)
                        assertTrue(states.get(at(facing,x,y,15+tier)).isOf(Blocks.ANDESITE));
                }
            }
    }

    @Test void tallerLatticeFollowsWallAxesAndKeepsTheDoorHeader() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.WEST,Direction.EAST))
            for(int height:new int[]{5,7,8,11,12}) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                        "facing",facing.name(),"includeSubEaves",false,"hallHeight",height));
                if(height==12) p.put("window_block","minecraft:glass_pane");
                var states=generate(p);
                int head=height<8?6:height<12?7:8;
                for(boolean front:List.of(true,false)) {
                    int x=front?1:0,z=front?0:1;
                    boolean eastWest=front==(facing.getAxis()==Direction.Axis.Z);
                    assertTrue(states.get(at(facing,x,3,z)).isOf(Blocks.RED_TERRACOTTA));
                    assertTrue(states.get(at(facing,x,4,z)).isOf(Blocks.DARK_OAK_PLANKS));
                    for(int y=5;y<head;y++) {
                        var pane=states.get(at(facing,x,y,z));
                        assertTrue(pane.isOf(height==12?Blocks.GLASS_PANE:Blocks.IRON_BARS));
                        assertEquals(eastWest,pane.get(Properties.EAST));
                        assertEquals(eastWest,pane.get(Properties.WEST));
                        assertEquals(!eastWest,pane.get(Properties.NORTH));
                        assertEquals(!eastWest,pane.get(Properties.SOUTH));
                    }
                    assertTrue(states.get(at(facing,x,head,z)).isOf(Blocks.DARK_OAK_PLANKS));
                }
                for(int y=3;y<=5;y++) assertTrue(states.get(at(facing,12,y,14)).isAir());
                assertTrue(states.get(at(facing,12,6,14)).isOf(Blocks.DARK_OAK_PLANKS));
                if(height>=8) {
                    assertTrue(states.get(at(facing,1,head,-1)).isOf(Blocks.DARK_OAK_SLAB));
                    assertTrue(states.get(at(facing,12,6,15)).isOf(Blocks.DARK_OAK_SLAB));
                }
            }
    }

    @Test void projectedLintelSurvivesWindowOptOutAndLowHallKeepsBeam() {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                "includeSubEaves",false,"includeWindows",false,"includeBrackets",false));
        assertTrue(generate(p).get(at(Direction.SOUTH,12,6,15)).isOf(Blocks.DARK_OAK_SLAB));
        p.put("includeWindows",true);
        p.put("hallHeight",5);
        assertTrue(generate(p).get(at(Direction.SOUTH,1,6,-1)).isOf(Blocks.DARK_OAK_PLANKS));
    }

    @Test void secondStepCrossArmsRequireProjectionAndEnabledBrackets() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",17,"baysX",3,
                    "baySpansX","8,8,8","anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",false,"roofOverhang",2,"roofType","wu_dian","hallHeight",7));
            var plain=generate(p);
            p.put("includeCrossArms",true);
            var on=generate(p);
            for (int z:new int[]{-2,18}) for (int x:new int[]{11,13}) {
                var pos=at(facing,x,8,z);
                assertTrue(plain.getOrDefault(pos,Blocks.AIR.getDefaultState()).isAir());
                assertTrue(on.get(pos).isOf(Blocks.DARK_OAK_PLANKS));
            }
            p.put("includeBrackets",false);
            var off=generate(p);
            p.put("includeCrossArms",false);
            assertEquals(off,generate(p));
            p.put("includeBrackets",true);
            p.put("roofOverhang",1);
            var shortRoof=generate(p);
            p.put("includeCrossArms",true);
            assertEquals(shortRoof,generate(p));
        }
    }

    @Test void projectingRoofUsesActualPorchOpeningForInfillArms() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,
                    "baySpansX","5,12,7","anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",true,"subEavesDepth",2,"roofOverhang",3,"roofType","wu_dian"));
            p.put("doubleEaves",false);
            p.put("hallHeight",7);
            var on=generate(p);
            p.put("includeBrackets",false);
            var off=generate(p);
            // The moved entrance posts sit at 7 and 19, independent of the rear porch grid.
            for (int x=8;x<19;x++) {
                var pos=at(facing,x,8,19);
                if (x==11 || x==15) {
                    assertTrue(on.get(pos).isOf(Blocks.SPRUCE_STAIRS));
                    assertTrue(off.getOrDefault(pos,Blocks.AIR.getDefaultState()).isAir());
                } else assertEquals(off.get(pos),on.get(pos));
            }
            p.put("includeBrackets",true);
            p.put("roofOverhang",2);
            var flush=generate(p);
            for (int x:new int[]{11,15})
                assertTrue(flush.getOrDefault(at(facing,x,8,19),Blocks.AIR.getDefaultState()).isAir());
        }
    }

    @Test void broadBayArmsFollowAuthoredSpansAndPreserveDoorAndRoof() {
        for (var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for (int span:new int[]{9,12,13,14,18,28}) {
                int left=3, right=span+left, width=right+4+span%2;
                var p=new HashMap<String,Object>(Map.of("width",width,"depth",15,"baysX",3,
                        "baySpansX","3,"+span+","+(3+span%2),"anchorMode","corner","facing",facing.name(),
                        "includeSubEaves",false,"includeFacadeDetails",false,"roofOverhang",2,"hallHeight",5));
                var on=generate(p);
                p.put("includeBrackets",false);
                var off=generate(p);
                for (int sign:new int[]{-1,1}) {
                    int z=sign<0?-1:15;
                    int last=left;
                    for (int x=left+1;x<right;x++) {
                        var arm=on.get(at(facing,x,6,z));
                        var mirror=on.get(at(facing,left+right-x,6,z));
                        assertEquals(arm,mirror,"span="+span+" x="+x+" facing="+facing);
                        if (arm.isOf(Blocks.SPRUCE_STAIRS)) {
                            assertTrue(x-last>=2 && x-last<=4);
                            last=x;
                            assertEquals(sign>0?facing:facing.getOpposite(),arm.get(Properties.HORIZONTAL_FACING));
                            assertFalse(on.get(at(facing,x,6,z+sign)).isAir());
                            assertTrue(off.get(at(facing,x,6,z)).isAir());
                        }
                        for (int y=3;y<=5;y++) assertEquals(off.get(at(facing,x,y,z)),on.get(at(facing,x,y,z)));
                        assertEquals(off.get(at(facing,x,7,z)),on.get(at(facing,x,7,z)));
                    }
                    assertTrue(right-last>=2 && right-last<=4);
                }
            }
    }

    @Test void wideBaysCarryCentredInfillWithoutDroppingIntoTheEntrance() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,"hallHeight",5,
                    "anchorMode","corner","facing",facing.name(),"includeSubEaves",false,
                    "includeFacadeDetails",false,"includePainting",false,"roofOverhang",2));
            var on=generate(params);
            for(int x:new int[]{4,12,20}) {
                var arm=on.get(at(facing,x,6,15));
                assertTrue(arm.isOf(Blocks.SPRUCE_STAIRS));
                assertEquals(facing,arm.get(Properties.HORIZONTAL_FACING));
                assertFalse(on.get(at(facing,x,6,16)).isAir());
            }
            for(int y=3;y<=5;y++) assertTrue(on.get(at(facing,12,y,15)).isAir());
            params.put("includeBrackets",false);
            assertTrue(generate(params).get(at(facing,12,6,15)).isAir());
        }
    }

    @Test void projectingHipCornersAreSupportedFromPorchColumns() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(String form:List.of("wu_dian","xie_shan")) {
                var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                        "includeSubEaves",true,"subEavesDepth",2,"roofOverhang",3,"roofCornerLift",3,
                        "roofType",form,"facing",facing.name(),"includeBrackets",false));
                var off=generate(p);
                p.put("includeBrackets",true);
                var on=generate(p);
                p.put("includePainting",false);
                var plain=generate(p);
                for(int x:new int[]{-1,29}) for(int z:new int[]{-1,19}) {
                    int bottom=9;
                    while(bottom<13 && off.get(at(facing,x,bottom,z)).isAir()) bottom++;
                    assertTrue(bottom<=12);
                    assertEquals(off.get(at(facing,x,bottom,z)),on.get(at(facing,x,bottom,z)));
                    for(int y=8;y<bottom;y++) {
                        var pos=at(facing,x,y,z);
                        assertTrue(off.get(pos).isAir());
                        assertTrue(plain.get(pos).isOf(Blocks.DARK_OAK_PLANKS));
                        assertTrue(on.get(pos).isOf(y==bottom-1?Blocks.GREEN_TERRACOTTA:Blocks.DARK_OAK_PLANKS));
                    }
                    // Both face-neighbours lead back to the outer corner column.
                    int cx=x<0?0:28, cz=z<0?0:18;
                    for(int u:new int[]{x,cx}) for(int v:new int[]{z,cz})
                        assertFalse(on.get(at(facing,u,8,v)).isAir());
                }
            }
    }

    @Test void risingCornerArmsStepUpAndStayConnectedToTheColumnHead() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (String form:List.of("wu_dian","xie_shan")) for (int lift:new int[]{0,1,3})
            for (int rise:new int[]{4,6,12}) {
                var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                        "includeSubEaves",false,"roofOverhang",3,"roofCornerLift",lift,"roofType",form,
                        "facing",facing.name(),"includeBrackets",false,"roofRise",rise));
                params.put("doubleEaves",rise!=6);
                var off=generate(params);
                params.put("includeBrackets",true);
                var on=generate(params);
                for (int sx:new int[]{-1,1}) for (int sz:new int[]{-1,1}) {
                    int x=sx<0?0:24, z=sz<0?0:14;
                    int previousTop=8, previousBase=8;
                    for (int[] step:new int[][]{{1,1},{1,2},{2,2},{2,3},{3,3}}) {
                        var a=at(facing,x+sx*step[0],8,z+sz*step[1]);
                        var b=at(facing,x+sx*step[1],8,z+sz*step[0]);
                        // The fascia now turns at y=8. Identify the roof from the first tile course.
                        int bottom=9;
                        while (bottom<=15 && off.get(a.up(bottom-8)).isAir()) bottom++;
                        assertTrue(bottom<=15);
                        assertTrue(off.get(a.up(bottom-8)).isOf(Blocks.DEEPSLATE_TILES)
                                || off.get(a.up(bottom-8)).getBlock() instanceof net.minecraft.block.StairsBlock);
                        int base=8;
                        while (base<bottom && on.get(a.up(base-8)).isAir()) base++;
                        assertTrue(base<bottom && base<=previousTop && previousBase<bottom);
                        for (int y=8;y<bottom;y++) {
                            assertEquals(on.get(a.up(y-8)),on.get(b.up(y-8)));
                            assertEquals(y<base,on.get(a.up(y-8)).isAir());
                        }
                        assertEquals(off.get(a.up(bottom-8)),on.get(a.up(bottom-8)));
                        previousTop=bottom-1;
                        previousBase=base;
                    }
                    if (lift==3 && rise>=6) assertTrue(previousBase>8);
                    if (rise==4) assertTrue(previousBase<=9);
                    if (lift==0) assertEquals(8,previousBase);
                }
            }
    }

    @Test void cornerArmsReachLiftedTipsWithoutChangingRoofTiles() {
        var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                "includeSubEaves",false,"roofOverhang",3,"roofCornerLift",3,"roofType","wu_dian"));
        var on=generate(params);
        params.put("includeBrackets",false);
        var off=generate(params);
        for(int x:new int[]{-3,27}) for(int z:new int[]{-3,17}) {
            int bottom=9;
            while(off.get(ORIGIN.add(x,bottom,z)).isAir()) bottom++;
            assertTrue(on.get(ORIGIN.add(x,bottom-1,z)).isOf(Blocks.GREEN_TERRACOTTA));
            assertEquals(off.get(ORIGIN.add(x,bottom,z)),on.get(ORIGIN.add(x,bottom,z)));
        }
    }

    @Test void disabledWindowsIgnoreInactiveLatticeWithoutSuppressingEntrance() {
        var params=new HashMap<String,Object>(Map.of("includeWindows",false,"includeFoldedScreens",true));
        var baseline=generate(params);
        params.put("window_block","minecraft:air");
        assertEquals(baseline,generate(params));
        params.put("includeWindows",true);
        assertThrows(IllegalArgumentException.class,()->generate(params));
    }

    @Test void inactiveHallMaterialsCannotAbortGeneration() {
        for (String alias:List.of("roof_type","roofType")) {
            var params=new HashMap<String,Object>(Map.of(alias,"none","includeBeamPainting",false));
            var baseline=generate(params);
            for (String key:List.of("roof_block","roof_stairs_block","roof_slab_block","bracket_block","paint_block"))
                params.put(key,"minecraft:air");
            assertEquals(baseline,generate(params));
        }
        for (String key:List.of("roof_block","roof_stairs_block","roof_slab_block","bracket_block","paint_block"))
            assertThrows(IllegalArgumentException.class,()->generate(Map.of("roofType","wu_dian",key,"minecraft:air")));
        assertThrows(IllegalArgumentException.class,()->generate(Map.of("roofType","none",
                "includeBeamPainting",true,"paint_block","minecraft:air")));
    }

    @Test void beamPaintingCanUseItsOwnMaterialWithoutBrackets() {
        var params=new HashMap<String,Object>(Map.of("roofType","xie_shan","includeBrackets",false,
                "includeBeamPainting",true,"beam_paint_block","minecraft:blue_concrete"));
        var baseline=generate(params);
        assertTrue(baseline.values().stream().anyMatch(state->state.isOf(Blocks.BLUE_CONCRETE)));
        params.put("bracket_block","minecraft:air");
        params.put("paint_block","minecraft:air");
        assertEquals(baseline,generate(params));
        params.put("includePainting",false);
        params.put("beam_paint_block","minecraft:air");
        assertTrue(generate(params).values().stream().noneMatch(state->state.isOf(Blocks.BLUE_CONCRETE)));
    }

    @Test void roofOmissionDoesNotCreatePhantomPorchBearingSurfaces() {
        var params=new HashMap<String,Object>(Map.of("roof_type","none","includeSubEaves",true,
                "includeEntranceSteps",false,"includeFacadeDetails",false));
        var on=generate(params);
        params.put("includeBrackets",false);
        assertTrue(on.equals(generate(params)),"without eaves there are no supported arms");
    }

    @Test void mirroredDepthGridAlignsSideWindowsAndInnerPostsAcrossRotations() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                    "baysX",7,"baysZ",4,"includeSubEaves",false,"includeInteriorColumns",true,
                    "includeWindows",true,"window_block","minecraft:glass"));
            for(int z:new int[]{4,10}) for(int x:new int[]{0,3,21,24})
                assertTrue(states.get(at(facing,x,4,z)).isOf(Blocks.DARK_OAK_LOG));
            for(int z:new int[]{3,11}) for(int x:new int[]{0,24})
                assertTrue(states.get(at(facing,x,5,z)).isOf(Blocks.GLASS));
        }
    }

    @Test void sideGablesFollowBayAxisAcrossEntranceRotations() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(String form:List.of("xuan_shan","xie_shan","wu_dian")) {
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                        "includeSubEaves",false,"roofType",form,"roofRise",8));
                for(int x=7;x<=17;x++)
                    assertTrue(states.get(at(facing,x,17,7)).isOf(Blocks.DEEPSLATE_TILES), form+" ridge along facade");
                assertTrue(states.get(at(facing,12,14,14)).isAir(), "front entrance stays below eave");
                if(!form.equals("wu_dian")) {
                    int end=form.equals("xuan_shan")?0:2;
                    assertTrue(states.get(at(facing,end,13,7)).isOf(Blocks.RED_TERRACOTTA));
                }
            }
    }

    @Test void projectingUpperEavesLeaveSpaceAndTheBearingRingClosesTheJoint() {
        for(String form:List.of("wu_dian","xie_shan","xuan_shan","ying_shan"))
            for(int rise:new int[]{5,8,12}) for(int e:new int[]{1,3}) {
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","roofType",form,
                        "doubleEaves",true,"roofRise",rise,"roofOverhang",e,"includeBrackets",false,
                        "includeTimberFrame",false,"includeInteriorColumns",false));
                for(int sign:new int[]{1,-1}) {
                    int ring=sign==1?3:11;
                    int edge=ring-e*sign;
                    int upper=9+rise;
                    while(upper>9 && states.get(ORIGIN.add(12,upper,edge)).isAir()) upper--;
                    assertTrue(upper>=12 && upper<=9+rise-2,form+" upper eave");
                    assertTrue(states.get(ORIGIN.add(12,upper-1,edge)).isAir(),form+" shadow line");
                    int skirtTop=upper-2;
                    assertTrue(states.get(ORIGIN.add(12,skirtTop,ring-sign)).isOf(Blocks.DEEPSLATE_TILES));
                    for(int y=skirtTop;y<=upper;y++)
                        assertFalse(states.get(ORIGIN.add(12,y,ring)).isAir(),form+" bearing ring");
                }
                assertTrue(states.get(ORIGIN.add(12,9+rise,7)).isOf(Blocks.DEEPSLATE_TILES));
            }
    }

    @Test void shallowDoubleEavesReserveSlopeForBothTiersWithoutRaisingTheRidge() {
        for (String form:List.of("wu_dian","xie_shan","xuan_shan","ying_shan"))
            for (int rise:new int[]{3,4}) for (int e:new int[]{0,1,3}) {
                int lift=e>0 && (form.equals("wu_dian") || form.equals("xie_shan")) ? 3 : 0;
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","roofType",form,
                        "doubleEaves",true,"roofRise",rise,"roofOverhang",e,"roofCornerLift",lift,
                        "includeBrackets",false,"includeTimberFrame",false));
                String context=form+" rise="+rise+" projection="+e;
                for(int side:new int[]{1,-1}) {
                    int edge=side==1?0:14;
                    assertFalse(states.get(ORIGIN.add(12,9,edge-side*e)).isAir(),context);
                    assertTrue(states.get(ORIGIN.add(12,10,edge+side*2)).isOf(Blocks.DEEPSLATE_TILES),context);
                    assertFalse(states.get(ORIGIN.add(12,11,edge+side*(3-e))).isAir(),context);
                }
                assertTrue(states.get(ORIGIN.add(12,9+rise,7)).isOf(Blocks.DEEPSLATE_TILES),context);
                assertTrue(states.get(ORIGIN.add(12,10+rise,7)).isAir(),context);
                assertTrue(states.get(ORIGIN.add(12,10,7)).isAir(),context);
            }
    }

    @Test void doubleEavesHaveOnePeakAndAnOpenCentre() {
        for(String form:List.of("wu_dian","xie_shan","xuan_shan")) for(int rise:new int[]{3,6,11}) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","roofType",form,
                    "doubleEave",true,"roofRise",rise,"roofOverhang",1));
            assertTrue(states.get(ORIGIN.add(12,9+rise,7)).isOf(Blocks.DEEPSLATE_TILES),form+" peak");
            assertTrue(states.get(ORIGIN.add(12,10+rise,7)).isAir(),form+" total rise");
            assertTrue(states.get(ORIGIN.add(12,9+Math.max(1,rise/2),7)).isAir(),form+" no buried lower ridge");
        }
    }

    @Test void softDefaultsDoNotRequestUnsupportedLift() {
        for(String form:List.of("xuan_shan","xie_shan","wu_dian"))
            assertDoesNotThrow(()->generate(Map.of("roofType",form,"doubleEave",true,"roofOverhang",0)));
        assertThrows(IllegalArgumentException.class,()->generate(Map.of("roofType","xuan_shan","roofCornerLift",1)));
    }

    @Test void thinRoofCoversEveryColumnAndKeepsInteriorEmptyWithClosedGables() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",false));
            for(int x=-1;x<=25;x++) for(int z=-1;z<=15;z++) {
                int dx=Math.min(x+1,25-x),dz=Math.min(z+1,15-z);
                int top=9+(dx<3?Math.min(dx,dz):dz);
                assertFalse(states.get(at(facing,x,top,z)).isAir(),"roof covers full footprint");
            }
            for(int y=10;y<16;y++)
                assertTrue(states.get(at(facing,12,y,7)).isAir(),"roof volume remains empty");
            for(int x:new int[]{2,22}) for(int y=12;y<16;y++)
                assertTrue(states.get(at(facing,x,y,7)).isOf(Blocks.RED_TERRACOTTA),"upper gables closed with wall material");
        }
    }
    @Test void expandedCurvedRoofRotatesAroundUnchangedAnchor() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",false,"roofOverhang",3,"roofCurve",100,"roofCornerLift",3));
            for(int x:new int[]{-3,27}) for(int z:new int[]{-3,17})
                assertTrue(states.get(at(facing,x,12,z)).isOf(Blocks.DEEPSLATE_TILES));
            assertTrue(states.get(at(facing,12,10,7)).isAir());
            assertFalse(states.get(at(facing,12,2,7)).isAir());
        }
    }
    @Test void subEavesCoverCornersAndMeetMainRoofAtCommonElevation() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(int offset:new int[]{2,3,5}) {
                int outerW=25+2*offset,outerD=15+2*offset;
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                        "includeSubEaves",true,"subEavesDepth",offset,"includeBrackets",false));
                for(int x=0;x<outerW;x++) for(int z=0;z<outerD;z++) {
                    if(x>=offset&&x<offset+25&&z>=offset&&z<offset+15) continue;
                    assertFalse(states.get(at(facing,x,9,z)).isAir(),"continuous annular roof includes corners and column line");
                }
                for(int y=3;y<=4;y++) for(int z=offset+14;z<outerD;z++)
                    assertTrue(states.get(at(facing,offset+12,y,z)).isAir(),"porch entrance remains clear");
            }
    }
    @Test void bracketsStayUnderRoofAndConnectToColumnsAcrossRoofVariants() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(String form:List.of("ying_shan","xuan_shan","xie_shan","wu_dian"))
                for(boolean sub:List.of(false,true)) for(int e:new int[]{0,3}) {
                    var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                            "facing",facing.name(),"roofType",form,"includeSubEaves",sub,"roofOverhang",e,
                            "roofCurve",100,"includeBrackets",false));
                    if(e>0&&(form.equals("xie_shan")||form.equals("wu_dian"))) params.put("roofCornerLift",3);
                    var off=generate(params);
                    params.put("includeBrackets",true);
                    var on=generate(params);
                    var additions=new HashSet<BlockPos>();
                    for(var entry:on.entrySet()) {
                        var pos=entry.getKey();
                        if(entry.getValue().equals(off.get(pos))) continue;
                        additions.add(pos);
                        int y=pos.getY();
                        boolean roofAbove=false;
                        for(int roofY=y+1;roofY<=ORIGIN.getY()+35;roofY++) {
                            var state=off.get(new BlockPos(pos.getX(),roofY,pos.getZ()));
                            if(state!=null&&(state.isOf(Blocks.DEEPSLATE_TILES)||state.isOf(Blocks.DEEPSLATE_BRICK_STAIRS)
                                    ||state.isOf(Blocks.DEEPSLATE_TILE_SLAB))) {roofAbove=true;break;}
                        }
                        assertTrue(roofAbove,"every bracket change is below an existing roof");
                    }
                    for(var entry:off.entrySet()) if(entry.getKey().getY()>=ORIGIN.getY()+9&&
                            (entry.getValue().isOf(Blocks.DEEPSLATE_TILES)||entry.getValue().isOf(Blocks.DEEPSLATE_BRICK_STAIRS)
                                    ||entry.getValue().isOf(Blocks.DEEPSLATE_TILE_SLAB)))
                        assertEquals(entry.getValue(),on.get(entry.getKey()),"brackets cannot replace roof surface");
                    var reached=new HashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();
                    for(var pos:additions) for(var direction:Direction.values()) {
                        var neighbor=pos.offset(direction);var state=off.get(neighbor);
                        if(state!=null&&!state.isAir()&&!additions.contains(neighbor)) {
                            if(reached.add(pos)) queue.add(pos);
                        }
                    }
                    while(!queue.isEmpty()) {
                        var pos=queue.removeFirst();
                        for(var direction:Direction.values()) {
                            var next=pos.offset(direction);
                            if(additions.contains(next)&&reached.add(next)) queue.add(next);
                        }
                    }
                    assertEquals(additions.size(),reached.size(),"no isolated bracket blocks");
                }
    }
    @Test void explicitMaterialsAndIndependentPaintToggleReachFinalBlocks() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"anchorMode","corner",
                    "facing",facing.name(),"includeSubEaves",true));
            params.putAll(Map.of("wall_block","minecraft:white_concrete","floor_block","minecraft:oak_planks",
                    "pillar_block","minecraft:oak_log","roof_block","minecraft:bricks",
                    "paint_block","minecraft:blue_terracotta","foundation_block","minecraft:stone"));
            var painted=generate(params);
            assertTrue(painted.get(at(facing,15,2,10)).isOf(Blocks.OAK_PLANKS));
            assertTrue(painted.get(at(facing,15,0,10)).isOf(Blocks.STONE));
            assertTrue(painted.get(at(facing,3,5,3)).isOf(Blocks.OAK_LOG));
            assertTrue(painted.get(at(facing,4,3,3)).isOf(Blocks.WHITE_CONCRETE));
            assertTrue(painted.values().stream().anyMatch(s->s.isOf(Blocks.BLUE_TERRACOTTA)));
            assertFalse(painted.entrySet().stream().anyMatch(e->e.getKey().getY()>=ORIGIN.getY()+9&&
                    (e.getValue().isOf(Blocks.DEEPSLATE_TILES)||e.getValue().isOf(Blocks.DEEPSLATE_BRICK_STAIRS)
                            ||e.getValue().isOf(Blocks.DEEPSLATE_TILE_SLAB))),"roof family follows explicit primary material");
            params.put("includePainting",false);
            var plain=generate(params);
            assertFalse(plain.values().stream().anyMatch(s->s.isOf(Blocks.BLUE_TERRACOTTA)));
            assertTrue(plain.values().stream().anyMatch(s->s.isOf(Blocks.SPRUCE_STAIRS)),"paint opt-out retains brackets");
            for(var entry:painted.entrySet()) if(entry.getValue().isOf(Blocks.BRICKS))
                assertEquals(entry.getValue(),plain.get(entry.getKey()),"paint opt-out keeps roof");
        }
    }
    @Test void incompleteStructuralMaterialsReportTheRequestedSlotAndBlock() {
        for(String key:List.of("foundation_block","floor_block","pillar_block","trim_block"))
            for(String id:List.of("minecraft:oak_stairs","minecraft:oak_slab","minecraft:glass_pane",
                    "minecraft:iron_bars","minecraft:oak_trapdoor","minecraft:torch")) {
                var error=assertThrows(IllegalArgumentException.class,()->generate(Map.of(key,id)));
                assertTrue(error.getMessage().contains("E_MATERIAL_INVALID: "+key+"="+id),error.getMessage());
            }
    }

    @Test void paletteDecorationCannotReplaceAFullBeamOrOverrideAnExplicitFinish() {
        var params=new HashMap<String,Object>(Map.of("paletteId","PALETTE_STONE_FORTRESS_A","width",25,
                "depth",15,"anchorMode","corner","includeSubEaves",false,"includeBrackets",false,
                "roofType","none","wall_block","minecraft:glass_pane"));
        var hall=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
        assertTrue(hall.getDescription().contains("梁枋选材"));
        assertTrue(hall.getDescription().contains("墙材minecraft:glass_pane"));
        var beam=generate(params).get(ORIGIN.add(1,8,0));
        assertTrue(beam.isOf(Blocks.STONE_BRICKS)||beam.isOf(Blocks.POLISHED_DEEPSLATE));
        params.put("trim_block","minecraft:glass");
        assertTrue(generate(params).get(ORIGIN.add(1,8,0)).isOf(Blocks.GLASS));
        params.put("trim_block","minecraft:iron_bars");
        assertThrows(IllegalArgumentException.class,()->generate(params));
    }

    @Test void explicitInvalidMaterialFailsInsteadOfFallbackOrAir() {
        for(String id:List.of("minecraft:unknown_block","minecraft:air","minecraft:water","not a block",""))
            assertThrows(IllegalArgumentException.class,()->generate(Map.of("wall_block",id)));
    }
    @Test void buildingSpecMaterialsReachNativeHallAndExtraWins() {
        var spec=new com.formacraft.common.model.build.BuildingSpec();
        var materials=new com.formacraft.common.model.build.Materials();
        materials.setWall("minecraft:white_concrete");materials.setFoundation("minecraft:stone_bricks");
        spec.setMaterials(materials);
        var params=com.formacraft.common.typology.TypologyParamResolver.fromBuildingSpec(spec,"tailiang_timber_hall");
        assertEquals("minecraft:white_concrete",params.get("wall_block"));
        assertEquals("minecraft:stone_bricks",params.get("foundation_block"));
        assertTrue(TailiangTimberHallBuilder.fromBuildingSpec(spec,ORIGIN,null).getBlocks().stream()
                .anyMatch(b->b.getTargetState().isOf(Blocks.WHITE_CONCRETE)));
        spec.setExtra(Map.of("wall_block","minecraft:bricks"));
        assertEquals("minecraft:bricks",com.formacraft.common.typology.TypologyParamResolver
                .fromBuildingSpec(spec,"tailiang_timber_hall").get("wall_block"));
    }
    @Test void sharedAcceptanceCasesHaveHonestFeedbackAndCompleteCenteredPlatforms() throws Exception {
        try(var stream=getClass().getResourceAsStream("/chinese_hall_acceptance_cases.json")) {
            assertNotNull(stream);
            var cases=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream,
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
            for(var item:cases) for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
                var testCase=item.getAsJsonObject();
                Map<String,Object> params=new com.google.gson.Gson().fromJson(testCase.get("params"),
                        new com.google.gson.reflect.TypeToken<Map<String,Object>>(){}.getType());
                params.put("facing",facing.name());
                var structure=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null);
                assertEquals(ORIGIN,structure.getOrigin());
                var states=new HashMap<BlockPos,BlockState>();
                structure.getBlocks().forEach(b->states.put(b.getPos(),b.getTargetState()));
                var envelope=TailiangTimberHallBuilder.envelope(params);
                for(int x=0;x<envelope.outerWidth();x++) for(int z=0;z<envelope.outerDepth();z++)
                    assertFalse(states.get(at(facing,x-envelope.outerWidth()/2,2,z-envelope.outerDepth()/2)).isAir());
                String feedback=structure.getDescription();
                assertTrue(feedback.contains("锚点center"));
                assertTrue(feedback.contains("入口"+facing.name()));
                assertTrue(feedback.contains("屋顶"+params.get("roofType")));
                assertTrue(feedback.contains("曲率"+((Number)params.get("roofCurve")).intValue()));
                assertTrue(feedback.contains("屋面=minecraft:bricks"));
                boolean paint=testCase.get("expected_paint").getAsBoolean();
                assertTrue(feedback.contains("彩画"+paint));
                boolean actualPaint=states.values().stream().anyMatch(s->s.isOf(Blocks.BLUE_TERRACOTTA)||s.isOf(Blocks.GREEN_TERRACOTTA));
                assertEquals(paint,actualPaint);
            }
        }
    }
    @Test void feedbackReportsClampedActualValuesRatherThanRawRequests() {
        var generated=TailiangTimberHallBuilder.generate(Map.of("width",24,"roofRise",99,"roofCurve",120),ORIGIN,null,null);
        assertTrue(generated.getDescription().contains("主体25×"));
        assertTrue(generated.getDescription().contains("升高18格"));
        assertTrue(generated.getDescription().contains("曲率100"));
    }
    @Test void bayCountsCoverExactSpanAndRejectImpossibleCounts() {
        var axis=TailiangTimberHallBuilder.bayAxis(25,7);
        assertEquals(8,axis.length); assertEquals(0,axis[0]);assertEquals(24,axis[7]);
        for(int i=1;i<axis.length;i++) assertTrue(axis[i]-axis[i-1]>=2);
        assertThrows(IllegalArgumentException.class,()->TailiangTimberHallBuilder.bayAxis(15,9));
    }
    @Test void sevenBayHallExpandsWidthInsteadOfClampingToSix() {
        // Legacy width=21 + minBaySpan=3 capped at six bays; 面阔七间 must expand the span.
        var env = TailiangTimberHallBuilder.envelope(Map.of("baysX", 7, "baysZ", 4));
        assertTrue(env.width() >= 22, "width=" + env.width());
        var states = generate(Map.of("baysX", 7, "baysZ", 4, "depth", 15,
                "anchorMode", "corner", "includeSubEaves", false));
        var xs = TailiangTimberHallBuilder.bayAxis(env.width(), 7);
        assertEquals(8, xs.length);
        assertEquals(0, xs[0]);
        assertEquals(env.width() - 1, xs[7]);
        int columns = 0;
        for (int x : xs) {
            if (states.get(at(Direction.SOUTH, x, 5, 0)).isOf(Blocks.DARK_OAK_LOG)) columns++;
        }
        assertEquals(8, columns, "面阔七间 must keep seven bays / eight columns");
    }
    @Test void wallsAndWindowsPreserveColumnsAndEntranceCrossesPorchAcrossFacings() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(boolean sub:List.of(false,true)) {
                int offset=sub?3:0,outerW=25+2*offset,outerD=15+2*offset;
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                        "includeSubEaves",sub));
                for(int x=0;x<outerW;x++) for(int z=0;z<outerD;z++)
                    assertFalse(states.get(at(facing,x,2,z)).isAir(),"complete platform floor");
                var xs=TailiangTimberHallBuilder.bayAxis(25,7);
                var zs=TailiangTimberHallBuilder.bayAxis(15,4);
                for(int x:xs) for(int z:new int[]{0,14})
                    assertTrue(states.get(at(facing,offset+x,5,offset+z)).isOf(Blocks.DARK_OAK_LOG),"window cannot replace column");
                for(int z:zs) for(int x:new int[]{0,24})
                    assertTrue(states.get(at(facing,offset+x,5,offset+z)).isOf(Blocks.DARK_OAK_LOG));
                for(int x=0;x<25;x++) assertFalse(states.get(at(facing,offset+x,3,offset)).isAir(),"first and last bays enclosed");
                for(int x=0;x<25;x++) for(int z:new int[]{0,14})
                    assertTrue(states.get(at(facing,offset+x,8,offset+z)).isOf(Blocks.DARK_OAK_PLANKS),"continuous connecting beam");
                int doorMin=offset+xs[3]+1,doorMax=offset+xs[4]-1;
                for(int x=doorMin;x<=doorMax;x++) for(int z=offset+14;z<outerD;z++) for(int y=3;y<=4;y++)
                    assertTrue(states.get(at(facing,x,y,z)).isAir(),"door and porch have two clear blocks");
                assertTrue(states.values().stream().noneMatch(s->s.isOf(Blocks.OAK_DOOR)),"no invalid single door half");
                var stair=states.get(at(facing,(doorMin+doorMax)/2,2,outerD));
                assertEquals(facing.getOpposite(),stair.get(Properties.HORIZONTAL_FACING));
                assertTrue(states.keySet().stream().anyMatch(p->p.getY()==73
                        && (states.get(p).isOf(Blocks.DEEPSLATE_TILES)||states.get(p).isOf(Blocks.DEEPSLATE_BRICK_STAIRS))),
                        "roof starts on the beam elevation, without applying height twice");
            }
    }
    @Test void windowAndEntranceOptOutsKeepSolidEnclosure() {
        var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","includeSubEaves",false,
                "includeWindows",false,"includeEntrance",false));
        assertTrue(states.values().stream().noneMatch(s->s.isOf(Blocks.IRON_BARS)));
        for(int x=0;x<25;x++) for(int z:new int[]{0,14}) for(int y=3;y<=5;y++)
            assertFalse(states.get(at(Direction.SOUTH,x,y,z)).isAir());
    }

    @Test void interiorColumnsAlignAndAllWalkableInteriorCellsRemainConnected() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST))
            for(int height:List.of(5,7,12)) {
                var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                        "hallHeight",height,"includeSubEaves",false));
                var xs=TailiangTimberHallBuilder.bayAxis(25,7);
                var zs=TailiangTimberHallBuilder.bayAxis(15,4);
                for(int xi=1;xi<xs.length-1;xi++) for(int zi=1;zi<zs.length-1;zi++)
                    assertTrue(states.get(at(facing,xs[xi],3,zs[zi])).isOf(Blocks.DARK_OAK_LOG));
                var reachable=new HashSet<BlockPos>(); var queue=new ArrayDeque<BlockPos>();
                var start=new BlockPos(12,0,14);reachable.add(start);queue.add(start);
                while(!queue.isEmpty()) {
                    var p=queue.removeFirst();
                    for(int[] delta:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
                        var next=p.add(delta[0],0,delta[1]);
                        int x=next.getX(),z=next.getZ();
                        if(x<1||x>23||z<1||z>14||reachable.contains(next)) continue;
                        if(states.get(at(facing,x,3,z)).isAir() && states.get(at(facing,x,4,z)).isAir()) {
                            assertFalse(states.get(at(facing,x,2,z)).isAir());
                            reachable.add(next);queue.add(next);
                        }
                    }
                }
                for(int x=1;x<24;x++) for(int z=1;z<14;z++)
                    if(states.get(at(facing,x,3,z)).isAir()&&states.get(at(facing,x,4,z)).isAir())
                        assertTrue(reachable.contains(new BlockPos(x,0,z)),"all usable spaces connect to entrance");
                assertTrue(states.get(at(facing,0,5,1)).isOf(Blocks.IRON_BARS),"longitudinal beam cannot replace side window");
            }
    }

    @Test void frameLevelsHaveSupportedProgressivelyShorterBeamsAndRespectRotation() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                    "includeSubEaves",false,"frameLevels",3));
            var horizontal=facing.getAxis();
            int x=TailiangTimberHallBuilder.bayAxis(25,7)[2];
            for(int level=0;level<3;level++) {
                int start=level*2,end=14-level*2,y=6+level;
                for(int z=start+1;z<end;z++) {
                    var beam=states.get(at(facing,x,y,z));
                    assertTrue(beam.isOf(Blocks.DARK_OAK_LOG));
                    boolean supportsNextTier=level<2&&(z==(level+1)*2||z==14-(level+1)*2);
                    assertEquals(supportsNextTier?Direction.Axis.Y:horizontal,beam.get(Properties.AXIS));
                }
                if(level>0) for(int z:new int[]{start,end})
                    assertFalse(states.get(at(facing,x,y-1,z)).isAir(),"upper beam ends contact lower beam");
            }
        }
    }

    @Test void fourFrameLevelsStayInsideCompactDoubleEaveWalls() {
        var options=new HashMap<String,Object>(Map.of("width",15,"depth",11,"baysX",3,"baysZ",2,
                "anchorMode","corner","doubleEave",true,"frameLevels",4,"includeFacadeDetails",false));
        var framed=generate(options);
        options.put("includeTimberFrame",false);
        var bare=generate(options);
        for(int x=0;x<15;x++) for(int z:new int[]{0,10}) for(int y=5;y<=8;y++) {
            var p=ORIGIN.add(x,y,z);
            assertEquals(bare.get(p),framed.get(p),"frame must leave facade intact at "+p);
        }
    }

    @Test void singleBayKeepsEndFramesWithoutInventingInteriorColumns() {
        var states=generate(Map.of("width",15,"depth",11,"baysX",1,"baysZ",1,"anchorMode","corner",
                "includeSubEaves",false,"frameLevels",3,"includeInteriorColumns",false));
        for(int x:new int[]{1,13}) {
            assertTrue(states.get(ORIGIN.add(x,3,5)).isAir());
            for(int y=6;y<=8;y++) assertTrue(states.get(ORIGIN.add(x,y,5)).isOf(Blocks.DARK_OAK_LOG));
        }
    }

    @Test void offCentreAndSingleMiddleFramesKeepBothHalvesOfTheUpperRingSupported() {
        for (var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for (String spans:List.of("5,7,12","5,5,14","14,5,5"))
                for (int levels:new int[]{1,4}) {
                    var params=Map.<String,Object>of("width",25,"depth",25,"baysX",3,
                            "baySpansX",spans,"frameLevels",levels,"doubleEaves",true,
                            "roofType","xie_shan","roofRise",12,"anchorMode","corner","facing",facing.name());
                    var states=generate(params);
                    int direct=switch(spans) {
                        case "5,5,14" -> 10;
                        case "14,5,5" -> 14;
                        default -> 12;
                    };
                    for (int z:new int[]{6,18}) {
                        for (int x:new int[]{6,direct,18}) {
                            boolean bearing=x==direct || (x==6?direct>=12:direct<=12);
                            var foot=states.get(at(facing,x,9,z));
                            if (bearing) {
                                assertTrue(foot.isOf(Blocks.DARK_OAK_LOG),spans+" x="+x);
                                assertEquals(Direction.Axis.Y,foot.get(Properties.AXIS));
                                for (int y=8;y<=13;y++) assertFalse(states.get(at(facing,x,y,z)).isAir());
                            } else assertTrue(foot.isAir(),spans+" redundant post at "+x);
                            if (x!=direct) assertTrue(states.get(at(facing,x,3,z)).isAir());
                        }
                    }
                }
    }

    @Test void wideCentralBayTransfersUpperRingLoadsWithoutAddingFloorColumns() {
        for(var facing:List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST))
            for(int levels:new int[]{1,3,4}) {
                var params=new HashMap<String,Object>(Map.of("width",25,"depth",25,"baysX",3,
                        "baySpansX","5,14,5","frameLevels",levels,"doubleEaves",true,
                        "roofType","wu_dian","roofRise",12,"anchorMode","corner","facing",facing.name()));
                var states=generate(params);
                Direction.Axis axis=facing.getAxis()==Direction.Axis.X?Direction.Axis.Z:Direction.Axis.X;
                for(int z:new int[]{6,18}) {
                    for(int x=1;x<24;x++) {
                        var beam=states.get(at(facing,x,8,z));
                        assertTrue(beam.isOf(Blocks.DARK_OAK_LOG));
                        assertEquals(axis,beam.get(Properties.AXIS));
                    }
                    for(int x:new int[]{6,18}) {
                        assertTrue(states.get(at(facing,x,3,z)).isAir());
                        for(int y=9;y<14;y++) {
                            var post=states.get(at(facing,x,y,z));
                            assertTrue(post.isOf(Blocks.DARK_OAK_LOG));
                            assertEquals(Direction.Axis.Y,post.get(Properties.AXIS));
                        }
                        assertTrue(states.get(at(facing,x,14,z)).isOf(Blocks.DARK_OAK_PLANKS));
                    }
                }
                params.put("includeTimberFrame",false);
                var off=generate(params);
                assertTrue(off.get(at(facing,6,9,6)).isAir());
            }
    }

    @Test void upperRingConnectsFrameToRoofAcrossRotations() {
        for(var facing:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST)) {
            var states=generate(Map.of("width",25,"depth",15,"anchorMode","corner","facing",facing.name(),
                    "doubleEave",true,"roofType","xie_shan","roofRise",12,"roofOverhang",2,"frameLevels",3));
            for(int x:new int[]{7,17}) for(int z:new int[]{3,11}) {
                for(int y=8;y<=14;y++) assertFalse(states.get(at(facing,x,y,z)).isAir(),"beam to upper ring");
                assertEquals(Direction.Axis.Y,states.get(at(facing,x,9,z)).get(Properties.AXIS));
            }
        }
    }

    @Test void interiorAndFrameOptOutsAreIndependentAndExcessiveLevelsAreRejected() {
        var columnsOnly=generate(Map.of("width",25,"depth",15,"anchorMode","corner","includeSubEaves",false,
                "includeTimberFrame",false));
        assertTrue(columnsOnly.get(at(Direction.SOUTH,3,3,4)).isOf(Blocks.DARK_OAK_LOG));
        assertTrue(columnsOnly.get(at(Direction.SOUTH,1,6,4)).isAir());
        var frameOnly=generate(Map.of("width",25,"depth",15,"anchorMode","corner","includeSubEaves",false,
                "includeInteriorColumns",false));
        assertTrue(frameOnly.get(at(Direction.SOUTH,3,3,4)).isAir());
        assertFalse(frameOnly.get(at(Direction.SOUTH,1,6,4)).isAir());
        assertThrows(IllegalArgumentException.class,()->generate(Map.of("width",25,"depth",15,
                "hallHeight",5,"frameLevels",4)));
    }

    @Test void doubleEaveRidgeFinishReachesLowerCornersWithoutPaintingTheInnerSkirtEdge() {
        for (var form : List.of("wu_dian","xie_shan","xuan_shan")) {
            for (var face : List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
                var params = new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,
                        "doubleEaves",true,"roofOverhang",2,"roofRise",12,"anchorMode","corner","facing",face.name()));
                var plain = generate(params);
                params.put("ridge_block","minecraft:bricks");
                var finished = generate(params);
                for (int sx : new int[]{-1,1}) for (int sz : new int[]{-1,1}) {
                    int startX = sx>0 ? -2 : 26, startZ = sz>0 ? -2 : 16;
                    for (int i=0;i<=4;i++) {
                        var foot = at(face,startX+sx*i,9,startZ+sz*i);
                        boolean ridge = false;
                        for (int h=0;h<=12;h++) {
                            var pos = foot.up(h);
                            if (finished.getOrDefault(pos,Blocks.AIR.getDefaultState()).isOf(Blocks.BRICKS)) {
                                assertTrue(plain.get(pos).isOf(Blocks.DEEPSLATE_TILES));
                                ridge=true;
                            }
                        }
                        assertTrue(ridge,form+" "+face+" missing hip at "+foot);
                    }
                }
                // The highest lower course is an open ring, not a second main ridge.
                var edge = at(face,12,9,2);
                boolean foundSkirt = false;
                for (int h=0; h<=12; h++) {
                    var state = plain.get(edge.up(h));
                    if (state!=null && state.isOf(Blocks.DEEPSLATE_TILES)) {
                        assertEquals(state,finished.get(edge.up(h)));
                        foundSkirt = true;
                        break;
                    }
                }
                assertTrue(foundSkirt);
                for (var cell : finished.entrySet()) {
                    if (!cell.getValue().equals(plain.get(cell.getKey()))) {
                        assertTrue(cell.getValue().isOf(Blocks.BRICKS));
                        assertFalse(plain.get(cell.getKey()).isAir());
                    }
                }
            }
        }
    }

    @Test void hipFasciaTurnsAtAllCornersEvenWithoutBracketArms() {
        for (var form : List.of("wu_dian","xie_shan")) for (boolean two : List.of(false,true)) {
            var params=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,
                    "doubleEaves",two,"includeSubEaves",false,"roofOverhang",1,"includeBrackets",false,
                    "anchorMode","corner","fascia_block","minecraft:bricks"));
            var states=generate(params);
            int y=two?7:8;
            for (int x : new int[]{-1,25}) for (int z : new int[]{-1,15}) {
                var corner=ORIGIN.add(x,y,z);
                assertTrue(states.get(corner.add(x<0?1:-1,0,0)).isOf(Blocks.BRICKS));
                assertTrue(states.get(corner.add(0,0,z<0?1:-1)).isOf(Blocks.BRICKS));
                assertTrue(states.get(corner).isOf(Blocks.BRICKS),form+" corner "+corner);
            }
        }
    }

    @Test void timberBargeboardsAndGableEdgesFollowTheSlopeAfterRotation() {
        for (String form : List.of("xie_shan","xuan_shan")) {
            for (Direction face : List.of(Direction.SOUTH,Direction.WEST,Direction.NORTH,Direction.EAST)) {
                var params = new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,
                        "anchorMode","corner","roofOverhang",2,"roofRise",15,"roofCurve",65,
                        "includeSubEaves",false,"trim_block","minecraft:oak_log","facing",face.name()));
                var plain = generate(params);
                params.put("includeGableTrim",true);
                params.put("includeBargeboards",true);
                var finished = generate(params);
                var changed = new HashSet<BlockPos>();
                for (var cell : finished.entrySet()) {
                    if (!cell.getValue().equals(plain.get(cell.getKey()))) changed.add(cell.getKey());
                }
                int boards=0,edges=0,risers=0;
                for (var pos : changed) {
                    BlockState state = finished.get(pos);
                    assertTrue(state.isOf(Blocks.OAK_LOG));
                    if (changed.contains(pos.up())) {
                        assertEquals(Direction.Axis.Y,state.get(Properties.AXIS));
                        risers++;
                    } else {
                        assertEquals(face.getAxis(),state.get(Properties.AXIS),form+" "+face+" "+pos);
                        if (plain.get(pos).isAir()) boards++;
                        else edges++;
                    }
                }
                assertTrue(boards>0 && edges>0 && risers>0);
            }
        }
    }

    @Test void tierProportionsUseRealGableEdgesAndStayLocalAcrossRotations() {
        for (String form : List.of("wu_dian","xie_shan","xuan_shan","ying_shan")) {
            for (String facing : List.of("NORTH","EAST","SOUTH","WEST")) {
                var params = new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",3,
                        "baySpansX","5,14,5","doubleEaves",true,"roofType",form,"roofOverhang",2,
                        "roofRise",10,"facing",facing,"includeRaisedRidge",true));
                String desc=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getDescription();
                boolean flush=form.equals("ying_shan");
                assertTrue(desc.contains("瓦面面阔×进深（下檐/上檐）=29×19/"+(flush?"19":"23")+"×13格"),desc);
                assertTrue(desc.contains("瓦边内收（前后/两侧）=3/"+(flush?5:3)+"格"),desc);
                assertTrue(desc.contains("台基/梁下柱身/最大开间=2/5/14"),desc);
                assertTrue(desc.contains("重檐成品分段（下檐口至上檐口/上檐口至脊顶）=5/6.5格"),desc);
                assertFalse(desc.contains("计入已落位椽子后"));
                params.put("roofOverhang",0);
                desc=TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getDescription();
                assertTrue(desc.contains("瓦面面阔×进深（下檐/上檐）=25×15/19×9格"),desc);
                assertFalse(desc.contains("最小净距"),desc);
                params.put("doubleEaves",false);
                assertFalse(TailiangTimberHallBuilder.generate(params,ORIGIN,null,null).getDescription()
                        .contains("瓦边内收"));
            }
        }
    }
}
