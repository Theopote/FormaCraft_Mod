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
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",25,"roofType","wu_dian",
                "includeSubEaves",false,"roofOverhang",0));
        var off=generate(p);
        p.put("includeFlyingRafters",true);
        p.put("includeRafters",true);
        p.put("includeRidgeCaps",true);
        assertTrue(off.equals(generate(p)));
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

    @Test void gableTrimOnlyReplacesWallImmediatelyBelowRoof() {
        for(String form:List.of("xuan_shan","xie_shan","wu_dian")) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"includeSubEaves",false));
            var off=generate(p);
            p.put("includeGableTrim",true);
            var on=generate(p);
            int changes=0;
            for(var e:on.entrySet()) if(!e.getValue().equals(off.get(e.getKey()))) {
                assertTrue(off.get(e.getKey()).isOf(Blocks.RED_TERRACOTTA));
                assertTrue(e.getValue().isOf(Blocks.DARK_OAK_PLANKS));
                var above=on.get(e.getKey().up());
                assertTrue(above.isOf(Blocks.DEEPSLATE_TILES)||above.isOf(Blocks.DEEPSLATE_BRICK_STAIRS));
                changes++;
            }
            assertEquals(!form.equals("wu_dian"),changes>0);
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

    @Test void roofOmissionDoesNotCreatePhantomPorchBearingSurfaces() {
        var params=new HashMap<String,Object>(Map.of("roof_type","none","includeSubEaves",true,
                "includeEntranceSteps",false,"includeFacadeDetails",false));
        var on=generate(params);
        params.put("includeBrackets",false);
        assertTrue(on.equals(generate(params)),"without eaves there are no supported arms");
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
}
