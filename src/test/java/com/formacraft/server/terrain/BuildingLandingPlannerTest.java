package com.formacraft.server.terrain;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.llm.dto.GlobalConstraints;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.function.IntBinaryOperator;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLandingPlannerTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static BuildingLandingPlanner.Ground ground(IntBinaryOperator height) {
        return new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) { return height.applyAsInt(x,z); }
            public BlockState state(BlockPos p) { return p.getY()<surfaceY(p.getX(),p.getZ())
                    ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState(); }
            public int bottomY() { return -64; }
        };
    }
    private static BuildingLandingPlanner.Site site(int x,int floor) {
        return new BuildingLandingPlanner.Site(new Bounds(x,floor,0,x+8,floor+5,6),GlobalConstraints.Facing.NORTH);
    }
    private static List<PlannedBlock> house(BuildingLandingPlanner.Site site,boolean doorway) {
        var b=site.body();
        List<PlannedBlock> out=new ArrayList<>();
        for(int x=b.minX();x<=b.maxX();x++) for(int z=b.minZ();z<=b.maxZ();z++) {
            out.add(new PlannedBlock(new BlockPos(x,b.minY(),z),Blocks.STONE_BRICKS.getDefaultState()));
            out.add(new PlannedBlock(new BlockPos(x,b.maxY(),z),Blocks.OAK_PLANKS.getDefaultState()));
            for(int y=b.minY()+1;y<b.maxY();y++) out.add(new PlannedBlock(new BlockPos(x,y,z),
                    x==b.minX()||x==b.maxX()||z==b.minZ()||z==b.maxZ()
                            ? Blocks.STONE_BRICKS.getDefaultState() : Blocks.AIR.getDefaultState()));
        }
        if(doorway) for(int y=b.minY()+1;y<=b.minY()+2;y++)
            out.add(new PlannedBlock(new BlockPos(b.minX()+4,y,b.minZ()),Blocks.AIR.getDefaultState()));
        return out;
    }
    private static BuildingLandingPlanner.Result prepare(List<PlannedBlock> blocks,List<BuildingLandingPlanner.Site> sites,
                                                          BuildingLandingPlanner.Ground ground) {
        return BuildingLandingPlanner.prepare(blocks,sites,ground,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState(),new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,true,null));
    }
    private static Map<BlockPos,BlockState> finalMap(List<PlannedBlock> blocks) {
        Map<BlockPos,BlockState> out=new HashMap<>();
        blocks.forEach(b->out.put(b.getPos(),b.getTargetState()));
        return out;
    }
    @Test void roofOverhangColumnsDoNotGrowFoundationCurtains() {
        var s=site(0,64); var input=house(s,false);
        for(int z=0;z<=6;z++) input.add(new PlannedBlock(new BlockPos(-1,69,z),Blocks.WHITE_CONCRETE.getDefaultState()));
        var result=prepare(input,List.of(s),ground((x,z)->x<0?67:64));
        assertNull(result.problem());
        assertTrue(result.blocks().stream().filter(p->p.getTargetState().isOf(Blocks.COBBLESTONE))
                .allMatch(p->p.getPos().getY()<64+result.dy()));
    }
    @Test void flatGroundAddsNoExtraSlabAndPreservesRooms() {
        var s=site(0,64); var result=prepare(house(s,true),List.of(s),ground((x,z)->64));
        assertNull(result.problem()); assertEquals(0,result.dy()); assertEquals(0,result.supports());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(4,65,3)).isAir());
        assertFalse(blocks.get(new BlockPos(4,64,3)).isAir());
        assertEquals(1,result.steps());
    }
    @Test void elevatedAnchorMovesTheWholeHouseIncludingAirToGround() {
        var s=site(0,85); var input=house(s,false);
        var result=prepare(input,List.of(s),ground((x,z)->64));
        assertNull(result.problem()); assertEquals(-21,result.dy());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(4,65,3)).isAir());
        assertTrue(blocks.get(new BlockPos(4,69,3)).isOf(Blocks.OAK_PLANKS));
    }
    @Test void gentleSlopeFillsToGroundAndCutsWithoutMovingIndividualColumns() {
        var s=site(0,64); var result=prepare(house(s,false),List.of(s),ground((x,z)->60+x));
        assertNull(result.problem()); assertTrue(result.dy()>=0 && result.dy()<=4);
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(2,62,2)).isOf(Blocks.COBBLESTONE));
        assertTrue(blocks.get(new BlockPos(7,65+result.dy(),3)).isAir());
        for(int x=0;x<=8;x++) assertTrue(blocks.get(new BlockPos(x,69+result.dy(),3)).isOf(Blocks.OAK_PLANKS));
    }
    private static TerrainSupportPolicy rimPolicy(String message) {
        var req=new com.formacraft.common.model.request.FormaRequest();
        req.setUserMessage(message);
        return TerrainSupportPolicy.fromRequest(req);
    }

    @Test void terraceRimIsOptInAndHonorsExplicitSupports() {
        assertTrue(rimPolicy("住宅，台地收边").rim());
        assertFalse(rimPolicy("住宅，不需要台地收边").rim());
        assertFalse(rimPolicy("采用垂直支撑柱，台地收边").rim());
        assertFalse(TerrainSupportPolicy.automatic().rim());
    }

    @Test void terraceRimClosesDryEdgesWithoutFillingInteriorOrCliffs() {
        var a=site(0,64);
        var terrain=ground((x,z)->x==0 && z==4?57:x<=1?58:64);
        var cells=house(a,false);
        var policy=rimPolicy("台地收边，支撑材料采用石砖");
        var result=BuildingLandingPlanner.prepare(cells,List.of(a),terrain,
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState(),policy);
        assertNull(result.problem());
        assertEquals(0,result.dy());
        var map=finalMap(result.blocks());
        for(int y=58;y<64;y++) assertTrue(map.get(new BlockPos(0,y,3)).isOf(Blocks.STONE_BRICKS));
        assertNull(map.get(new BlockPos(1,59,3)));
        assertNull(map.get(new BlockPos(0,59,4)));
        assertNull(finalMap(prepare(cells,List.of(a),terrain).blocks()).get(new BlockPos(0,59,3)));
    }

    @Test void terraceRimSkipsWaterAndAuthoredAirColumns() {
        var a=site(0,64);
        var cells=house(a,false);
        cells.add(new PlannedBlock(new BlockPos(0,61,4),Blocks.AIR.getDefaultState()));
        var terrain=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) { return x==0 ? 60 : 64; }
            public int placementY(int x,int z) { return x==0 && z==2 ? 64 : surfaceY(x,z); }
            public BlockState state(BlockPos p) {
                if(p.getY()<surfaceY(p.getX(),p.getZ())) return Blocks.STONE.getDefaultState();
                return p.getY()<placementY(p.getX(),p.getZ())
                        ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
            }
            public int bottomY() { return -64; }
        };
        var result=BuildingLandingPlanner.prepare(cells,List.of(a),terrain,
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState(),
                rimPolicy("台地收边"));
        assertNull(result.problem());
        var map=finalMap(result.blocks());
        for(int y=60;y<64;y++) {
            assertNull(map.get(new BlockPos(0,y,2)));
            assertTrue(map.get(new BlockPos(0,y,3)).isOf(Blocks.COBBLESTONE));
            var reserved=map.get(new BlockPos(0,y,4));
            assertTrue(reserved==null || reserved.isAir());
        }
    }

    @Test void splitTerraceDoesNotSealTheSharedWallBelowTheStairs() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,false); cells.addAll(house(b,false));
        var terrain=ground((x,z)->x==-9 || x==-1 ? 60 : x<0?64:66);
        var result=SplitLevelPlanner.prepare(cells,List.of(a,b),terrain,rimPolicy("台地收边"));
        assertNull(result.landing().problem());
        var map=finalMap(result.landing().blocks());
        assertTrue(map.get(new BlockPos(-9,60,3)).isOf(Blocks.COBBLESTONE));
        assertNull(map.get(new BlockPos(-1,60,3)));
        assertTrue(result.intact(result.landing().blocks()));
    }

    @Test void cliffUsesSparsePiersInsteadOfSolidRetainingWall() {
        var s=site(0,64); var result=prepare(house(s,false),List.of(s),ground((x,z)->x<4?54:64));
        assertNull(result.problem());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(2,54,2)).isOf(Blocks.COBBLESTONE));
        assertNull(blocks.get(new BlockPos(1,54,3)));
        assertTrue(result.supports()<4*7*10);
    }
    @Test void highCliffAnchorsDiagonalBracesIntoTheMountain() {
        var s=site(0,64); var input=house(s,false);
        var result=prepare(input,List.of(s),ground((x,z)->x<4?40:64));
        assertNull(result.problem());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(3,62,2)).isOf(Blocks.COBBLESTONE));
        assertTrue(blocks.get(new BlockPos(3,63,2)).isOf(Blocks.COBBLESTONE));
        assertNull(blocks.get(new BlockPos(2,40,2)),"brace avoids a full-height pillar");
    }
    @Test void veryHighCliffCanUseNearbyRockInsteadOfPillarsToTheValley() {
        var s=site(0,164);
        var result=prepare(house(s,false),List.of(s),ground((x,z)->x<4?-60:164));
        assertNull(result.problem());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(3,162,2)).isOf(Blocks.COBBLESTONE));
        assertNull(blocks.get(new BlockPos(2,0,2)));
    }
    @Test void explicitlyVerticalHighSupportsUseRequestedMaterialWithoutBraces() {
        var s=site(0,64);var land=ground((x,z)->x<4?40:64);
        var result=BuildingLandingPlanner.prepare(house(s,false),List.of(s),land,
                GlobalConstraints.TerrainStrategy.ADAPTIVE,true,Blocks.COBBLESTONE.getDefaultState(),
                new TerrainSupportPolicy(TerrainSupportPolicy.Mode.VERTICAL,false,Blocks.STONE_BRICKS.getDefaultState()));
        assertNull(result.problem());var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(2,40,2)).isOf(Blocks.STONE_BRICKS));
        assertNull(blocks.get(new BlockPos(3,62,2)),"explicit vertical support does not silently become diagonal");
        assertNull(blocks.get(new BlockPos(1,40,2)),"space between piers remains open");
    }
    @Test void explicitlyRequestedBraceWithoutRockAnchorReportsTheConflict() {
        var s=site(0,64);
        var result=BuildingLandingPlanner.prepare(house(s,false),List.of(s),ground((x,z)->0),
                GlobalConstraints.TerrainStrategy.ADAPTIVE,true,Blocks.COBBLESTONE.getDefaultState(),
                new TerrainSupportPolicy(TerrainSupportPolicy.Mode.DIAGONAL,false,null));
        assertNotNull(result.problem());assertTrue(result.problem().contains("斜撑"));
    }
    @Test void defaultPolicyDoesNotCreateAnUnrequestedEntranceRoute() {
        var s=site(0,64);
        var result=BuildingLandingPlanner.prepare(house(s,true),List.of(s),ground((x,z)->z<0?60:64),
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState());
        assertNull(result.problem());assertEquals(0,result.steps());assertEquals(0,result.deferredAccess());
        assertTrue(result.blocks().stream().noneMatch(p->p.getPos().getZ()<0));
    }
    @Test void deepRequestedAccessUsesPeriodicPiersInsteadOfAFilledWall() {
        var s=site(0,64);
        var request=new com.formacraft.common.model.request.FormaRequest("入口连接自然地面",BlockPos.ORIGIN,
                "NORTH","minecraft:overworld",null,new BlockPos(0,0,-40),new BlockPos(8,80,6));
        var result=com.formacraft.server.build.BuildConstraintContext.withRequest(request,
                ()->prepare(house(s,true),List.of(s),ground((x,z)->z<0?40:64)));
        assertNull(result.problem());assertTrue(result.steps()>20);
        var blocks=finalMap(result.blocks());
        assertNull(blocks.get(new BlockPos(4,40,-2)),"intermediate treads do not each get a full-height column");
        assertTrue(result.blocks().stream().filter(p->p.getPos().getZ()<0&&!p.getTargetState().isAir()).count()<150,
                "long access avoids the former solid retaining wall");
    }
    @Test void separateBuildingsDoNotClearOrPaveTheGap() {
        var a=site(0,64); var b=site(30,64);
        var input=new ArrayList<>(house(a,false));input.addAll(house(b,false));
        var result=prepare(input,List.of(a,b),ground((x,z)->x>10&&x<28?70:64));
        assertNull(result.problem());
        assertTrue(result.blocks().stream().noneMatch(p->p.getPos().getX()>10&&p.getPos().getX()<28));
    }
    @Test void detachedBuildingsChooseIndependentElevationsAndPreserveTheirRooms() {
        var a=site(0,64);var b=site(30,64);
        var input=new ArrayList<>(house(a,false));input.addAll(house(b,false));
        var result=prepare(input,List.of(a,b),ground((x,z)->x<15?64:84));
        assertNull(result.problem());assertEquals(0,result.displacement(new BlockPos(4,65,3)));
        assertEquals(20,result.displacement(new BlockPos(34,65,3)));
        var finalBlocks=finalMap(result.blocks());
        for(var block:input) assertEquals(block.getTargetState(),finalBlocks.get(
                block.getPos().up(result.displacement(block.getPos()))));
        assertTrue(result.blocks().stream().noneMatch(p->p.getPos().getX()>10&&p.getPos().getX()<28));
        assertEquals(0,result.supports(),"independent landing avoids a tall artificial base");
    }
    @Test void pathCorridorBetweenDistantHousesDoesNotForceSharedElevation() {
        var a=site(0,64);var b=site(30,64);
        var input=new ArrayList<>(house(a,false));input.addAll(house(b,false));
        for(int x=9;x<30;x++) input.add(new PlannedBlock(new BlockPos(x,64,3),Blocks.DIRT_PATH.getDefaultState()));
        var result=prepare(input,List.of(a,b),ground((x,z)->x<15?64:84));
        assertNull(result.problem());
        assertEquals(0,result.displacement(new BlockPos(4,65,3)));
        assertEquals(20,result.displacement(new BlockPos(34,65,3)));
        assertFalse(result.siteShifts().isEmpty(),"hillside village houses land independently");
    }
    @Test void connectedBuildingsRetainTheirRelativeElevation() {
        // Abutting footprints (gap≤1) stay rigid; long village paths between distant houses do not.
        var a=site(0,64);var b=site(9,64);
        var input=new ArrayList<>(house(a,false));input.addAll(house(b,false));
        for(int x=8;x<=9;x++) input.add(new PlannedBlock(new BlockPos(x,64,3),Blocks.STONE_BRICKS.getDefaultState()));
        var result=prepare(input,List.of(a,b),ground((x,z)->x<8?64:74));
        assertNull(result.problem());assertTrue(result.siteShifts().isEmpty());
        var finalBlocks=finalMap(result.blocks());
        for(var block:input) assertEquals(block.getTargetState(),finalBlocks.get(block.getPos().up(result.dy())));
    }
    private static BuildingLandingPlanner.Ground pond(boolean courtyard, BlockState liquid) {
        return new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) { return 63; }
            public int placementY(int x,int z) { return courtyard ? (x==4 && z==3 ? 68 : 63) : 64; }
            public int bottomY() { return -64; }
            public BlockState state(BlockPos p) {
                return p.getY()<63 ? Blocks.STONE.getDefaultState()
                        : p.getY()<placementY(p.getX(),p.getZ()) ? liquid : Blocks.AIR.getDefaultState();
            }
        };
    }

    @Test void shallowWaterKeepsChannelsBetweenSupports() {
        var s=site(-12,64);
        var result=BuildingLandingPlanner.prepare(house(s,false),List.of(s),pond(false,Blocks.WATER.getDefaultState()),
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState());
        assertNull(result.problem());
        assertEquals(0,result.dy());
        var map=finalMap(result.blocks());
        assertTrue(map.get(new BlockPos(-10,63,2)).isOf(Blocks.COBBLESTONE));
        assertNull(map.get(new BlockPos(-9,63,2)));
        assertTrue(result.supports()>0 && result.supports()<12);
    }

    @Test void emptyCourtyardPondDoesNotRaiseFloor() {
        var s=site(0,64);
        var input=house(s,false);
        input.removeIf(b->b.getPos().getX()==4 && b.getPos().getZ()==3);
        var result=BuildingLandingPlanner.prepare(input,List.of(s),pond(true,Blocks.WATER.getDefaultState()),
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState());
        assertNull(result.problem());
        assertEquals(-1,result.dy());
        assertFalse(result.blocks().stream().anyMatch(b->b.getPos().getX()==4 && b.getPos().getZ()==3));
    }

    @Test void moltenFoundationIsRejected() {
        var s=site(0,64);
        var result=prepare(house(s,false),List.of(s),pond(false,Blocks.LAVA.getDefaultState()));
        assertNotNull(result.problem());
    }

    @Test void riverKeepsFloorAboveWaterAndAnchorsPiersToBed() {
        var s=site(0,64);
        var water=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) {return z<0?64:60;}
            public int placementY(int x,int z) {return 64;}
            public int bottomY(){return -64;}
            public BlockState state(BlockPos p){return p.getY()<surfaceY(p.getX(),p.getZ())?Blocks.STONE.getDefaultState()
                    :p.getY()<64?Blocks.WATER.getDefaultState():Blocks.AIR.getDefaultState();}
        };
        var result=prepare(house(s,true),List.of(s),water);
        assertNull(result.problem());assertEquals(0,result.dy());
        assertTrue(finalMap(result.blocks()).get(new BlockPos(2,60,2)).isOf(Blocks.COBBLESTONE));
    }
    @Test void authoredWoodStiltsDropThroughWaterToLakebedWithoutCobble() {
        var water=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) {return 60;}
            public int placementY(int x,int z) {return 64;}
            public int bottomY(){return -64;}
            public BlockState state(BlockPos p){return p.getY()<60?Blocks.STONE.getDefaultState()
                    :p.getY()<64?Blocks.WATER.getDefaultState():Blocks.AIR.getDefaultState();}
        };
        // Four isolated oak posts under a deck at Y=64; posts currently stop at water surface.
        List<PlannedBlock> input=new ArrayList<>();
        for(int x=0;x<=6;x++) for(int z=0;z<=6;z++)
            input.add(new PlannedBlock(new BlockPos(x,64,z),Blocks.OAK_PLANKS.getDefaultState()));
        for(int[] c:new int[][]{{0,0},{0,6},{6,0},{6,6}})
            for(int y=64;y<=67;y++)
                input.add(new PlannedBlock(new BlockPos(c[0],y,c[1]),Blocks.OAK_LOG.getDefaultState()));
        // Short stilts hovering at waterline (Y=64 only as deck corner — add underwater gap by
        // treating post bottoms as Y=64; extendAuthoredSupports fills 60..63).
        var out=BuildingLandingPlanner.extendAuthoredSupportsToGround(input,water);
        var blocks=finalMap(out);
        for(int[] c:new int[][]{{0,0},{0,6},{6,0},{6,6}}) {
            assertTrue(blocks.get(new BlockPos(c[0],60,c[1])).isOf(Blocks.OAK_LOG),"post to lakebed at "+c[0]+","+c[1]);
            assertTrue(blocks.get(new BlockPos(c[0],63,c[1])).isOf(Blocks.OAK_LOG));
        }
        assertFalse(out.stream().anyMatch(p->p.getTargetState().isOf(Blocks.COBBLESTONE)));
        // Deck interior must stay open underfloor — no mass fill under planks at (3,3).
        assertNull(blocks.get(new BlockPos(3,60,3)));
    }
    @Test void entranceStepsDescendOneBlockAtATimeAndReachGround() {
        var s=site(0,64);var result=prepare(house(s,true),List.of(s),ground((x,z)->z<0?60:64));
        assertNull(result.problem());assertEquals(5,result.steps());
        var blocks=finalMap(result.blocks());
        var terrain=ground((x,z)->z<0?60:64);
        var queue=new ArrayDeque<BlockPos>(); var reached=new HashSet<BlockPos>();
        queue.add(new BlockPos(4,64,0));boolean connected=false;
        while(!queue.isEmpty()) {
            var p=queue.remove();if(!reached.add(p))continue;
            if(p.getZ()<0&&p.getY()==59){connected=true;break;}
            for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})for(int rise=-1;rise<=1;rise++) {
                var next=p.add(d[0],rise,d[1]);
                if(next.getY()<59||next.getY()>64||next.getX()<-3||next.getX()>12||next.getZ()<-10||next.getZ()>0)continue;
                if(!blocks.getOrDefault(next,terrain.state(next)).isAir()
                        &&blocks.getOrDefault(next.up(),terrain.state(next.up())).isAir()
                        &&blocks.getOrDefault(next.up(2),terrain.state(next.up(2))).isAir())queue.add(next);
            }
        }
        assertTrue(connected,"one-block steps and two-block headroom form a route to natural ground");
    }
    @Test void existingPorchIsCrossedBeforeStepsDescend() {
        var s=site(0,64);var input=new ArrayList<>(house(s,true));
        for(int z=-2;z<0;z++)for(int x=0;x<=8;x++)input.add(new PlannedBlock(new BlockPos(x,64,z),Blocks.STONE_BRICKS.getDefaultState()));
        var result=prepare(input,List.of(s),ground((x,z)->z<0?60:64));
        assertNull(result.problem());assertEquals(7,result.steps());
        assertTrue(finalMap(result.blocks()).get(new BlockPos(4,63,-3)).isOf(Blocks.COBBLESTONE));
    }
    @Test void preservePolicyLeavesThePlanUntouched() {
        var s=site(0,85);var input=house(s,true);
        var result=BuildingLandingPlanner.prepare(input,List.of(s),ground((x,z)->64),GlobalConstraints.TerrainStrategy.PRESERVE,
                false,Blocks.COBBLESTONE.getDefaultState());
        assertSame(input,result.blocks());assertEquals(0,result.dy());
    }
    @ParameterizedTest @ValueSource(ints={1,2,3,4})
    void latestMaterialLogsCompileWithRegisteredFloorBlocks(int id) throws Exception {
        try (var in=getClass().getResourceAsStream("/terrain_material_log_cases/case_"+id+".json")) {
            var plan=com.formacraft.common.llm.parser.LlmPlanParser.parseAndValidate(
                    new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            BlockPos origin=new BlockPos(plan.anchor().x(),plan.anchor().y(),plan.anchor().z());
            var input=com.formacraft.server.network.PlanPatchConverter.convert(
                    com.formacraft.server.compiler.ComponentPlanCompiler.compile(plan,origin,null,null,false),origin).blocks();
            assertFalse(input.isEmpty(),()->String.valueOf(com.formacraft.server.assembly.AssemblyCompileDiagnostics.get()));
            if (id<=2) {
                var site=BuildingLandingPlanner.sites(plan,origin).getFirst();
                int upperFloor=site.body().minY()+4;
                assertTrue(finalMap(input).entrySet().stream().anyMatch(e->e.getKey().getY()==upperFloor
                        && e.getValue().isOf(Blocks.SPRUCE_PLANKS)),"authored spruce upper floor must survive compilation");
            }
        }
    }
    @ParameterizedTest @ValueSource(ints={1,2,3,4,5,6})
    void actualLoggedPlansLandWithoutChangingCompiledGeometry(int id) throws Exception {
        try(var in=getClass().getResourceAsStream("/style_log_cases_round4/case_"+id+".json")) {
            var plan=com.formacraft.common.llm.parser.LlmPlanParser.parseAndValidate(
                    new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            var patches=com.formacraft.server.compiler.ComponentPlanCompiler.compile(plan,BlockPos.ORIGIN,null,null,false);
            var input=com.formacraft.server.network.PlanPatchConverter.convert(patches,BlockPos.ORIGIN).blocks();
            var sites=BuildingLandingPlanner.sites(plan,BlockPos.ORIGIN);
            assertFalse(sites.isEmpty());
            var result=prepare(input,sites,ground((x,z)->64));
            assertNull(result.problem(),result.problem());
            var finalBlocks=finalMap(result.blocks());
            for(var b:finalMap(input).entrySet()) assertEquals(b.getValue(),finalBlocks.get(b.getKey().up(result.displacement(b.getKey()))),
                    "authored solid / air must win over earthwork at "+b.getKey());
        }
    }
    @Test void entranceFacingEastUsesDepthAxisAndReachesGround() {
        var s=new BuildingLandingPlanner.Site(new Bounds(0,64,0,8,69,6),GlobalConstraints.Facing.EAST);
        var input=new ArrayList<>(house(s,false));
        input.add(new PlannedBlock(new BlockPos(8,65,3),Blocks.AIR.getDefaultState()));
        input.add(new PlannedBlock(new BlockPos(8,66,3),Blocks.AIR.getDefaultState()));
        var result=prepare(input,List.of(s),ground((x,z)->x>8?62:64));
        assertNull(result.problem());assertEquals(3,result.steps());
        assertTrue(finalMap(result.blocks()).get(new BlockPos(9,63,3)).isOf(Blocks.COBBLESTONE));
    }
    @Test void clippedAccessIsDeferredWithoutBlockingTheBuilding() {
        var s=site(0,64);var request=new com.formacraft.common.model.request.FormaRequest(
                "test",BlockPos.ORIGIN,"NORTH","minecraft:overworld",null,new BlockPos(0,60,0),new BlockPos(8,70,6));
        var result=com.formacraft.server.build.BuildConstraintContext.withRequest(request,
                ()->prepare(house(s,true),List.of(s),ground((x,z)->64)));
        assertNull(result.problem());assertEquals(1,result.deferredAccess());assertEquals(0,result.steps());
        assertEquals(finalMap(house(s,true)),finalMap(result.blocks()));
    }
    @Test void offshoreBuildingCanBeBuiltWithoutAPathToDryLand() {
        var s=site(0,64);var input=house(s,true);
        var water=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z){return 60;}
            public int placementY(int x,int z){return 64;}
            public int bottomY(){return -64;}
            public BlockState state(BlockPos p){return p.getY()<60?Blocks.STONE.getDefaultState()
                    :p.getY()<64?Blocks.WATER.getDefaultState():Blocks.AIR.getDefaultState();}
        };
        var result=prepare(input,List.of(s),water);
        assertNull(result.problem());assertEquals(1,result.deferredAccess());assertEquals(0,result.steps());
        var finalBlocks=finalMap(result.blocks());
        for(var block:finalMap(input).entrySet()) assertEquals(block.getValue(),finalBlocks.get(block.getKey()));
        assertTrue(result.blocks().stream().allMatch(p->p.getPos().getX()>=0&&p.getPos().getX()<=8
                &&p.getPos().getZ()>=0&&p.getPos().getZ()<=6),"no abandoned route is emitted into the water");
    }
    @Test void nativeGothicHallUsesLandingAndFillsEveryShallowGapAcrossFacings() {
        for(String facing:List.of("SOUTH","NORTH","EAST","WEST")) {
            var component=new com.formacraft.common.llm.dto.Component("STRUCTURE",null,
                    new com.formacraft.common.llm.dto.Vec3i(0,0,0),
                    new com.formacraft.common.llm.dto.Dimensions(35,45,40),
                    List.of("typology:gothic_cathedral_hall"),Map.of("facing",facing,"typology_id","gothic_cathedral_hall"));
            var plan=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder().allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build).components(List.of(component)).build();
            var origin=new BlockPos(10,64,20);
            var sites=BuildingLandingPlanner.sites(plan,origin);
            assertEquals(1,sites.size(),"native structure must not fall into the legacy terrain pad route");
            var generated=com.formacraft.server.generation.typology.builder.GothicCathedralHallBuilder.generate(
                    Map.of("width",35,"depth",45,"wallHeight",16,"planVariant","cruciform",
                            "facing",facing,"includeTowers",false,"includeButtresses",false),origin,null,null);
            var input=generated.getBlocks();
            var bounds=sites.getFirst().body();
            assertEquals(origin.getX(),(bounds.minX()+bounds.maxX())/2,"landing X center matches mouse anchor");
            assertEquals(origin.getZ(),(bounds.minZ()+bounds.maxZ())/2,"landing Z center matches mouse anchor");
            var terrain=ground((x,z)->((x+z)%7==0)?63:64);
            var result=BuildingLandingPlanner.prepare(input,sites,terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                    false,Blocks.COBBLESTONE.getDefaultState());
            assertNull(result.problem());
            var output=finalMap(result.blocks());
            for(var entry:finalMap(input).entrySet()) if(entry.getKey().getY()==64 && !entry.getValue().isAir()) {
                var bottom=entry.getKey().up(result.dy());
                for(int y=terrain.surfaceY(bottom.getX(),bottom.getZ());y<bottom.getY();y++)
                    assertFalse(output.get(new BlockPos(bottom.getX(),y,bottom.getZ())).isAir(),"no one-layer gap beneath native foundation");
            }
            assertTrue(bounds.width()==35 || bounds.width()==45);
        }
    }
    @Test void naturalSlopeStopsAtFiveBlocksAndFollowsBuildingHeight() {
        var s=site(0,64); var input=house(s,false);
        var terrain=ground((x,z)->x<0?74:64);
        var slope=BuildingLandingPlanner.prepare(input,List.of(s),terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState());
        assertNull(slope.problem());
        var slopeBlocks=finalMap(slope.blocks());
        assertTrue(slopeBlocks.get(new BlockPos(-1,64,3)).isAir(),"adjacent berm clears within building height");
        assertTrue(slopeBlocks.get(new BlockPos(-5,68,3)).isAir(),"slope reach includes the fifth block");
        assertFalse(slopeBlocks.containsKey(new BlockPos(-6,68,3)),"slope reach must not exceed five blocks");
        assertFalse(slopeBlocks.containsKey(new BlockPos(-1,70,3)),"height clear stops at the building envelope");
        var vertical=BuildingLandingPlanner.prepare(input,List.of(s),terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState(),new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,false,null,TerrainSupportPolicy.CutMode.VERTICAL));
        assertFalse(finalMap(vertical.blocks()).containsKey(new BlockPos(-1,64,3)),"explicit vertical cut preserves surrounding wall");
        var retaining=BuildingLandingPlanner.prepare(input,List.of(s),terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState(),new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,false,null,TerrainSupportPolicy.CutMode.RETAINING));
        assertTrue(finalMap(retaining.blocks()).get(new BlockPos(-1,64,3)).isOf(Blocks.COBBLESTONE));
        assertFalse(finalMap(retaining.blocks()).containsKey(new BlockPos(-1,70,3)),
                "retaining fill also follows building height");
    }
    @Test void foundationDeckClearsPlantsEvenWhenAboveFoundationClearIsDisabled() {
        var s=site(0,64); var input=house(s,false);
        BuildingLandingPlanner.Ground terrain=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z){return 64;}
            public int bottomY(){return -64;}
            public BlockState state(BlockPos p){
                if(p.getY()==65) return Blocks.SHORT_GRASS.getDefaultState();
                if(p.getY()==66) return Blocks.POPPY.getDefaultState();
                return p.getY()<64?Blocks.STONE.getDefaultState():Blocks.AIR.getDefaultState();
            }
        };
        var policy=new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,false,null,
                TerrainSupportPolicy.CutMode.SLOPE,false);
        var result=BuildingLandingPlanner.prepare(input,List.of(s),terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState(),policy);
        assertNull(result.problem());
        var blocks=finalMap(result.blocks());
        assertTrue(blocks.get(new BlockPos(4,65,3)).isAir(),"grass on the foundation deck must be cleared");
        assertTrue(blocks.get(new BlockPos(4,66,3)).isAir(),"flowers above the deck must be cleared");
    }
    @Test void explicitNoClearAboveFoundationSkipsTerrainCutsAboveFloor() {
        var s=site(0,64); var input=house(s,false);
        var terrain=ground((x,z)->x<0?74:70);
        var policy=new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,false,null,
                TerrainSupportPolicy.CutMode.SLOPE,false);
        var result=BuildingLandingPlanner.prepare(input,List.of(s),terrain,GlobalConstraints.TerrainStrategy.ADAPTIVE,
                false,Blocks.COBBLESTONE.getDefaultState(),policy);
        assertNull(result.problem());
        var blocks=finalMap(result.blocks());
        assertFalse(blocks.containsKey(new BlockPos(-1,64,3)),"no slope clear when user forbids above-foundation edits");
        assertTrue(result.blocks().stream().noneMatch(p ->
                        p.getSource()!=null && "landing".equals(p.getSource().producer())
                                && p.getTargetState().isAir() && p.getPos().getY()>=64),
                "landing must not emit above-foundation air clears");
    }
    @Test void patchPlansDoNotAcquireAutomaticLandingTranslations() {
        var component=new com.formacraft.common.llm.dto.Component("MASS_MAIN",null,
                new com.formacraft.common.llm.dto.Vec3i(0,0,0),new com.formacraft.common.llm.dto.Dimensions(9,7,6),null,null);
        var plan=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder().allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.patch)
                .components(List.of(component)).build();
        assertTrue(BuildingLandingPlanner.sites(plan,BlockPos.ORIGIN).isEmpty());
    }

    @Test void independentTowerAndHallGetSeparateLandingSites() {
        // Acceptance 7/8: MASS_MAIN + distant TOWER → two pads; attached tower excluded.
        var hall=new com.formacraft.common.llm.dto.Component("MASS_MAIN","hall",
                new com.formacraft.common.llm.dto.Vec3i(0,0,0),
                new com.formacraft.common.llm.dto.Dimensions(14,12,8),List.of(),
                Map.of("component_id","main_hall","anchor_mode","min_corner"));
        var tower=new com.formacraft.common.llm.dto.Component("TOWER","tower",
                new com.formacraft.common.llm.dto.Vec3i(40,0,0),
                new com.formacraft.common.llm.dto.Dimensions(6,6,16),List.of(),
                Map.of("component_id","clock_tower","anchor_mode","min_corner"));
        var attached=new com.formacraft.common.llm.dto.Component("TOWER","wing_tower",
                new com.formacraft.common.llm.dto.Vec3i(12,0,0),
                new com.formacraft.common.llm.dto.Dimensions(4,4,10),List.of(),
                Map.of("component_id","hall_turret","host_id","main_hall","anchor_mode","min_corner"));
        var plate=new com.formacraft.common.llm.dto.Component("MASS_SECONDARY","deck",
                new com.formacraft.common.llm.dto.Vec3i(0,0,14),
                new com.formacraft.common.llm.dto.Dimensions(6,4,1),List.of(),
                Map.of("component_id","front_deck","host_id","main_hall","extrude_mode","plate","anchor_mode","min_corner"));
        var plan=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build)
                .components(List.of(hall,tower,attached,plate)).build();
        var sites=BuildingLandingPlanner.sites(plan,BlockPos.ORIGIN);
        assertEquals(2,sites.size(),"hall + independent tower only");
        assertTrue(BuildingLandingPlanner.isIndependentLandingHost(hall));
        assertTrue(BuildingLandingPlanner.isIndependentLandingHost(tower));
        assertFalse(BuildingLandingPlanner.isIndependentLandingHost(attached));
        assertFalse(BuildingLandingPlanner.isIndependentLandingHost(plate));
        int hallMinX=sites.stream().mapToInt(s->s.body().minX()).min().orElseThrow();
        int towerMinX=sites.stream().mapToInt(s->s.body().minX()).max().orElseThrow();
        assertTrue(towerMinX-hallMinX>=30,"separated buildings keep distinct footprints");
        // Different terrain heights under each pad → independent dy, not one rigid shift.
        var hallSite=sites.stream().filter(s->s.body().minX()<20).findFirst().orElseThrow();
        var towerSite=sites.stream().filter(s->s.body().minX()>=20).findFirst().orElseThrow();
        List<PlannedBlock> input=new ArrayList<>();
        input.addAll(house(hallSite,false));
        input.addAll(house(towerSite,false));
        var terrain=ground((x,z)->x<20?60:70);
        var result=prepare(input,sites,terrain);
        assertNull(result.problem(),result.problem());
        assertNotEquals(result.displacement(new BlockPos(hallSite.body().minX()+1,hallSite.body().minY(),hallSite.body().minZ()+1)),
                result.displacement(new BlockPos(towerSite.body().minX()+1,towerSite.body().minY(),towerSite.body().minZ()+1)),
                "distant buildings must not share one rigid Y translation");
    }

    @Test void attachedTailiangTypologyDoesNotGetIndependentLandingSite() {
        var hall=new com.formacraft.common.llm.dto.Component("MASS_MAIN","hall",
                new com.formacraft.common.llm.dto.Vec3i(0,0,0),
                new com.formacraft.common.llm.dto.Dimensions(16,12,8),List.of(),
                Map.of("component_id","main_hall","anchor_mode","min_corner"));
        var attached=new com.formacraft.common.llm.dto.Component("STRUCTURE","hall_annex",
                new com.formacraft.common.llm.dto.Vec3i(18,2,0),
                new com.formacraft.common.llm.dto.Dimensions(15,11,10),
                List.of("typology:tailiang_timber_hall"),
                Map.of("component_id","annex_hall","host_id","main_hall","typology_id","tailiang_timber_hall",
                        "anchorMode","center","facing","SOUTH"));
        var independent=new com.formacraft.common.llm.dto.Component("STRUCTURE","side_hall",
                new com.formacraft.common.llm.dto.Vec3i(48,0,0),
                new com.formacraft.common.llm.dto.Dimensions(15,11,10),
                List.of("typology:tailiang_timber_hall"),
                Map.of("component_id","side_hall","typology_id","tailiang_timber_hall",
                        "anchorMode","center","facing","SOUTH","width",15,"depth",11));
        var plan=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build)
                .components(List.of(hall,attached,independent)).build();
        var sites=BuildingLandingPlanner.sites(plan,BlockPos.ORIGIN);
        assertEquals(2,sites.size(),"host + independent typology only; attached typology excluded");
    }

    @Test void stackedPagodaTiersShareOneLandingDisplacement() {
        List<com.formacraft.common.llm.dto.Component> tiers=new ArrayList<>();
        for(int i=1;i<=5;i++) {
            tiers.add(new com.formacraft.common.llm.dto.Component("MASS_MAIN","tier"+i,
                    new com.formacraft.common.llm.dto.Vec3i(0,(i-1)*4,0),
                    new com.formacraft.common.llm.dto.Dimensions(11-i,11-i,4),List.of(),
                    Map.of("component_id","pagoda_tier_"+i,"anchor_mode","min_corner")));
        }
        var plan=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build)
                .components(tiers).build();
        var sites=BuildingLandingPlanner.sites(plan,BlockPos.ORIGIN);
        assertTrue(sites.size()>=1);
        List<PlannedBlock> input=new ArrayList<>();
        for(var site:sites) input.addAll(house(site,false));
        // Sloped terrain under the shared XY footprint — storeys must keep relative heights.
        var terrain=ground((x,z)->64+(x+z)/8);
        var result=prepare(input,sites,terrain);
        assertNull(result.problem(),result.problem());
        int dy0=result.displacement(new BlockPos(sites.getFirst().body().minX()+1,
                sites.getFirst().body().minY(),sites.getFirst().body().minZ()+1));
        for(var site:sites) {
            assertEquals(dy0,result.displacement(new BlockPos(site.body().minX()+1,site.body().minY(),site.body().minZ()+1)),
                    "stacked pagoda storeys must share one landing dy");
        }
    }

    @Test void independentLandingHostOrderDoesNotChangeSiteCount() {
        var hall=new com.formacraft.common.llm.dto.Component("MASS_MAIN","hall",
                new com.formacraft.common.llm.dto.Vec3i(0,0,0),
                new com.formacraft.common.llm.dto.Dimensions(10,8,6),List.of(),
                Map.of("component_id","main_hall","anchor_mode","min_corner"));
        var tower=new com.formacraft.common.llm.dto.Component("TOWER","tower",
                new com.formacraft.common.llm.dto.Vec3i(24,0,0),
                new com.formacraft.common.llm.dto.Dimensions(5,5,12),List.of(),
                Map.of("component_id","bell_tower","anchor_mode","min_corner"));
        var forward=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build)
                .components(List.of(hall,tower)).build();
        var backward=com.formacraft.common.llm.dto.LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true).mode(com.formacraft.common.llm.dto.LlmPlan.Mode.build)
                .components(List.of(tower,hall)).build();
        assertEquals(BuildingLandingPlanner.sites(forward,BlockPos.ORIGIN).size(),
                BuildingLandingPlanner.sites(backward,BlockPos.ORIGIN).size());
    }
    @ParameterizedTest @ValueSource(ints={1,2,3,4,5,6})
    void latestTerrainLogsCanLandOnSlopeCliffAndRiver(int id) throws Exception {
        try(var in=getClass().getResourceAsStream("/terrain_log_cases/case_"+id+".json")) {
            var plan=com.formacraft.common.llm.parser.LlmPlanParser.parseAndValidate(
                    new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            BlockPos origin=new BlockPos(plan.anchor().x(),plan.anchor().y(),plan.anchor().z());
            var sites=BuildingLandingPlanner.sites(plan,origin);
            assertEquals(id==5?2:1,sites.size(),"floor plates cannot become sites");
            var input=com.formacraft.server.network.PlanPatchConverter.convert(
                    com.formacraft.server.compiler.ComponentPlanCompiler.compile(plan,origin,null,null,false),origin).blocks();
            assertFalse(input.isEmpty(),()->String.valueOf(com.formacraft.server.assembly.AssemblyCompileDiagnostics.get()));
            var b=sites.getFirst().body();int center=(b.minX()+b.maxX())/2,base=b.minY();
            if(id==1) {
                // Authored FOUNDATION may skirt outside the mass; the mass footprint itself must
                // still be a complete deck (no holes), not an automatic decorative ring alone.
                assertEquals((long)b.width()*b.depth(),finalMap(input).entrySet().stream()
                        .filter(e->e.getKey().getY()==base-1&&!e.getValue().isAir()
                                && e.getKey().getX()>=b.minX()&&e.getKey().getX()<=b.maxX()
                                && e.getKey().getZ()>=b.minZ()&&e.getKey().getZ()<=b.maxZ())
                        .count(),
                        "mass footprint foundation deck must be solid");
            }
            for(int terrain=0;terrain<3;terrain++) {
                final int scenario=terrain;
                BuildingLandingPlanner.Ground land=ground((x,z)->scenario==0?base+Math.floorDiv(x-center,3):x<center?base-30:base);
                if(terrain==2) land=new BuildingLandingPlanner.Ground() {
                    public int surfaceY(int x,int z){return x<center?base-6:base;}
                    public int placementY(int x,int z){return base;}
                    public int bottomY(){return -64;}
                    public BlockState state(BlockPos p){return p.getY()<surfaceY(p.getX(),p.getZ())?Blocks.STONE.getDefaultState()
                            :p.getY()<base&&p.getX()<center?Blocks.WATER.getDefaultState():Blocks.AIR.getDefaultState();}
                };
                var result=prepare(input,sites,land);
                assertNull(result.problem(),"case "+id+", scenario "+terrain+": "+result.problem());
                assertTrue(result.steps()>=sites.size(),"each real entrance must have an access route");
                var finalBlocks=finalMap(result.blocks());
                for(var e:finalMap(input).entrySet())
                    assertEquals(e.getValue(),finalBlocks.get(e.getKey().up(result.displacement(e.getKey()))));
            }
        }
    }

    @Test void streetTurnKeepsStairStateLandingAndClearanceAligned() {
        var pivot=new BlockPos(-20,64,11);
        var rotation=StreetRotation.toward(pivot,GlobalConstraints.Facing.NORTH,"东");
        var stairs=Blocks.OAK_STAIRS.getDefaultState().with(net.minecraft.state.property.Properties.HORIZONTAL_FACING,
                net.minecraft.util.math.Direction.NORTH);
        var cell=rotation.cell(new PlannedBlock(pivot.north(2),stairs));
        assertEquals(pivot.east(2),cell.getPos());
        assertEquals(net.minecraft.util.math.Direction.EAST,
                cell.getTargetState().get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
        var flight=new com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight(
                Set.of(BlockPos.ORIGIN.north(2)),Set.of(BlockPos.ORIGIN.north(2).up()));
        assertTrue(rotation.flight(flight).clearance().contains(BlockPos.ORIGIN.east(2).up()));
        assertEquals(new Bounds(-20,64,11,-18,68,15),rotation.bounds(new Bounds(-20,64,9,-16,68,11)));
    }

    private static com.formacraft.common.model.request.FormaRequest compoundRequest(SiteSurvey.Reader reader) {
        var req=new com.formacraft.common.model.request.FormaRequest();
        var survey=new SiteSurvey(0,64,0,"test",null);
        while(!survey.done()) survey.advance(reader);
        req.setSiteContext(survey.finish(List.of()));
        return req;
    }

    @Test void oneBlockOfFillBeatsMoreThanTwelveDistantFlatWindows() {
        var a=site(-13,64); var b=site(4,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        // Moving north one block avoids the ridge. Two blocks avoids the pit too,
        // but costs more than filling it. Both entrances have flat approaches.
        var req=compoundRequest((x,z)->new SiteSurvey.Column(
                z==6 ? 68 : z==5 && x==-9 ? 63 : 64,'.',null,null,null));
        var single=SitePlacement.choose(req,a.body(),64);
        var cluster=ClusterPlacement.choose(req,List.of(a,b),blocks);
        assertNotNull(cluster);
        for(var choice:List.of(single,cluster.choice())) {
            assertTrue(choice.count()>12);
            assertEquals(0,choice.dx());
            assertEquals(-1,choice.dz());
            assertEquals(0,choice.cut());
            assertEquals(1,choice.fill());
        }
        req.setRequestText("自动选址，尽量减少填挖");
        for(var choice:List.of(SitePlacement.choose(req,a.body(),64),
                ClusterPlacement.choose(req,List.of(a,b),blocks).choice())) {
            assertEquals(0,choice.dx());
            assertEquals(-2,choice.dz());
            assertEquals(0,choice.cut()+choice.fill());
        }
    }

    @Test void compoundAndSplitSearchUseOnlyExposedWaterfronts() {
        for(boolean split:List.of(false,true)) {
            var a=site(split?-9:-13,64); var b=site(split?0:4,64);
            var cells=house(a,false); cells.addAll(house(b,false));
            var req=compoundRequest((x,z)->z==12?new SiteSurvey.Column(63,'~',61,null,null)
                    :new SiteSurvey.Column(x<0?64:66,'.',null,null,null));
            req.setUserMessage((split?"【山地错层】":"")+"【自动选址】滨水住宅");
            if(split) {
                var choice=SplitLevelPlanner.choose(req,cells,List.of(a,b),
                        ground((x,z)->x<0?64:66),TerrainSupportPolicy.automatic());
                assertEquals(3,choice.dz());
                assertEquals(0,choice.dx());
                assertTrue(choice.plan().intact(choice.plan().landing().blocks()));
            } else {
                var choice=ClusterPlacement.choose(req,List.of(a,b),cells).choice();
                assertEquals(3,choice.dz());
                assertEquals(0,choice.dx());
            }
        }
    }

    @Test void compoundPreservesOpenWaterAndIndependentTerraces() {
        var a=site(-13,64); var b=site(4,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        var req=compoundRequest((x,z)->x==0 ? new SiteSurvey.Column(63,'~',60,null,null)
                :new SiteSurvey.Column(x<0?64:72,'.',null,null,null));
        var result=ClusterPlacement.choose(req,List.of(a,b),blocks);
        assertNotNull(result);
        assertEquals(2,result.groups());
        assertEquals(8,result.gap());
        assertEquals(0,result.choice().dx());
        assertEquals(0,result.choice().dz());
        assertEquals(0,result.choice().cut()+result.choice().fill());
        assertEquals(2,result.approaches());
        var landing=prepare(blocks,List.of(a,b),ground((x,z)->x<0?64:72));
        assertFalse(ClusterPlacement.splitsLink(blocks,List.of(a,b),landing));
        for(int x=-4;x<4;x++) blocks.add(new PlannedBlock(new BlockPos(x,66,3),Blocks.STONE.getDefaultState()));
        assertTrue(ClusterPlacement.splitsLink(blocks,List.of(a,b),landing));
        assertNull(ClusterPlacement.choose(req,List.of(a,b),blocks));
    }

    @Test void compoundProtectsGapsIncludingExplicitAirEdits() {
        var a=site(-13,64); var b=site(4,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(64,'.',null,null,null));
        req.setProtectedZones(List.of(new com.formacraft.common.model.constraint.ProtectedZone(
                new BlockPos(0,63,-16),new BlockPos(0,77,15))));
        assertNotNull(ClusterPlacement.choose(req,List.of(a,b),blocks));
        for(int x=-4;x<4;x++) blocks.add(new PlannedBlock(new BlockPos(x,66,3),Blocks.AIR.getDefaultState()));
        assertNull(ClusterPlacement.choose(req,List.of(a,b),blocks));
    }

    @Test void compoundMovesTogetherAndHonorsSelectionHeight() {
        var a=site(-13,64); var b=site(4,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(64,x==-13?'#':'.',null,null,null));
        var result=ClusterPlacement.choose(req,List.of(a,b),blocks);
        assertEquals(1,result.choice().dx());
        assertEquals(0,result.choice().dz());
        req.setSelectionMin(new BlockPos(-16,60,-16));
        req.setSelectionMax(new BlockPos(15,68,15));
        assertNull(ClusterPlacement.choose(req,List.of(a,b),blocks));
    }

    @Test void attachedShellsAreOneRigidGroupRegardlessOfOrder() {
        var a=site(-13,64); var b=site(-4,64); var c=site(5,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false)); blocks.addAll(house(c,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(64,'.',null,null,null));
        assertEquals(1,ClusterPlacement.choose(req,List.of(a,c,b),blocks).groups());
    }

    private static BuildingLandingPlanner.Result twoDoors(int rise,boolean second) {
        var blocks=new ArrayList<>(house(site(-13,64),true));
        blocks.addAll(house(site(4,64+rise),second));
        return new BuildingLandingPlanner.Result(blocks,0,null,0,0);
    }

    @Test void walkwayRequiresExplicitRequestAndAvoidsWaterAndProtectedCells() {
        var req=compoundRequest((x,z)->new SiteSurvey.Column(65,x==0 && z==-1?'~':'.',null,null,null));
        req.setUserMessage("【自动选址】两栋小屋");
        assertFalse(ClusterWalkways.requested(req));
        req.setUserMessage("【自动选址】【内部步道】两栋小屋");
        assertTrue(ClusterWalkways.requested(req));
        req.setProtectedZones(List.of(new com.formacraft.common.model.constraint.ProtectedZone(
                new BlockPos(0,64,-2),new BlockPos(0,66,15))));
        var plan=ClusterWalkways.plan(req,List.of(site(-13,64),site(4,64)),twoDoors(0,true),ground((x,z)->65));
        assertFalse(plan.edits().isEmpty(),plan.status());
        assertTrue(plan.edits().stream().anyMatch(c->c.getPos().getX()==0 && c.getPos().getZ()<=-3));
        assertTrue(plan.edits().stream().allMatch(c->c.getPos().getZ()<0 && c.getTargetState().isOf(Blocks.STONE_BRICKS)));
        assertEquals(plan.edits().size(),plan.edits().stream().map(PlannedBlock::getPos).distinct().count());
    }

    @Test void walkwayClimbsAndDescendsFacingUphill() {
        for(int rise:new int[]{1,-1}) {
            var req=compoundRequest((x,z)->new SiteSurvey.Column(x<0?65:65+rise,'.',null,null,null));
            var plan=ClusterWalkways.plan(req,List.of(site(-13,64),site(4,64+rise)),twoDoors(rise,true),
                    ground((x,z)->x<0?65:65+rise));
            var stairs=plan.edits().stream().filter(c->c.getTargetState().isOf(Blocks.STONE_BRICK_STAIRS)).toList();
            assertEquals(1,stairs.size(),plan.status());
            assertEquals(rise==1?net.minecraft.util.math.Direction.EAST:net.minecraft.util.math.Direction.WEST,
                    stairs.getFirst().getTargetState().get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
            assertEquals(new BlockPos(rise==1?-1:0,rise==1?65:64,-1),stairs.getFirst().getPos());
        }
    }

    @Test void walkwayFailsAsOneUnitAtMissingDoorBarrierOrChangedGround() {
        var units=List.of(site(-13,64),site(4,64));
        var flat=compoundRequest((x,z)->new SiteSurvey.Column(65,'.',null,null,null));
        assertTrue(ClusterWalkways.plan(flat,units,twoDoors(0,false),ground((x,z)->65)).edits().isEmpty());
        assertTrue(ClusterWalkways.plan(flat,units,twoDoors(0,true),ground((x,z)->66)).edits().isEmpty());
        for(char hazard:new char[]{'~','L','!','#','T','R','?'}) {
            var req=compoundRequest((x,z)->x==0 && hazard=='?' ? null :
                    new SiteSurvey.Column(65,x==0?hazard:'.',null,null,null));
            assertTrue(ClusterWalkways.plan(req,units,twoDoors(0,true),ground((x,z)->65)).edits().isEmpty());
        }
    }

    @Test void optionalPlazaWidensFlatRouteAndFallsBackInNarrowCorridor() {
        var units=List.of(site(-13,64),site(4,64));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(65,'.',null,null,null));
        req.setUserMessage("【自动选址】【内部步道】【庭院广场】");
        var plan=ClusterWalkways.plan(req,units,twoDoors(0,true),ground((x,z)->65));
        assertEquals(24,plan.edits().size(),plan.status());
        assertTrue(plan.status().contains("3×3"));
        var narrow=compoundRequest((x,z)->new SiteSurvey.Column(65,z==-1?'.':'#',null,null,null));
        narrow.setUserMessage(req.getUserMessage());
        var fallback=ClusterWalkways.plan(narrow,units,twoDoors(0,true),ground((x,z)->65));
        assertEquals(18,fallback.edits().size());
        assertTrue(fallback.status().contains("省略广场"));
    }

    @Test void threeEntrancesShareOnePavedNetwork() {
        var a=site(-14,64); var b=site(-4,64); var c=site(6,64);
        var blocks=new ArrayList<>(house(a,true));
        blocks.addAll(house(b,true)); blocks.addAll(house(c,true));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(65,'.',null,null,null));
        var plan=ClusterWalkways.plan(req,List.of(a,b,c),
                new BuildingLandingPlanner.Result(blocks,0,null,0,0),ground((x,z)->65));
        assertEquals(21,plan.edits().size(),plan.status());
    }

    @Test void indexedCompoundMatchesCellRankingWithSeparateFloorLevels() {
        var a=new BuildingLandingPlanner.Site(new Bounds(-26,61,-10,-7,66,9),GlobalConstraints.Facing.NORTH);
        var b=new BuildingLandingPlanner.Site(new Bounds(7,69,-10,26,74,9),GlobalConstraints.Facing.NORTH);
        var blocks=new ArrayList<>(house(a,false));
        blocks.addAll(house(b,false));
        for(int step:new int[]{0,1,3}) {
            var req=new com.formacraft.common.model.request.FormaRequest();
            var survey=new SiteSurvey(0,64,0,"test",new SiteSurvey.Bounds(-40,-32,39,31));
            while(!survey.done()) survey.advance((x,z)->new SiteSurvey.Column(
                    64+step*Math.floorMod(x/5+z/4,5),'.',null,null,null));
            req.setSiteContext(survey.finish(List.of()));
            var fast=ClusterPlacement.choose(req,List.of(a,b),blocks);
            assertNotNull(fast);
            assertEquals(625,fast.choice().count());
            req.setSelectionMin(new BlockPos(-40,-64,-32));
            req.setSelectionMax(new BlockPos(39,319,31));
            assertEquals(fast,ClusterPlacement.choose(req,List.of(a,b),blocks));
        }
    }

    @Test void completeFloorStatisticsMatchPerCellRanking() {
        var a=site(-13,61); var b=site(4,69);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        for(int seed=0;seed<6;seed++) {
            int phase=seed;
            var req=compoundRequest((x,z)->new SiteSurvey.Column(64+Math.floorDiv(x+z+phase,5),'.',null,null,null));
            var optimized=ClusterPlacement.choose(req,List.of(a,b),blocks);
            assertNotNull(optimized);
            // A nonbinding vertical selection deliberately exercises the exact per-cell fallback.
            req.setSelectionMin(new BlockPos(-16,-64,-16));
            req.setSelectionMax(new BlockPos(15,319,15));
            assertEquals(optimized,ClusterPlacement.choose(req,List.of(a,b),blocks));
        }
    }

    private static BuildingLandingPlanner.Result hillside(BuildingLandingPlanner.Ground terrain,
                                                           TerrainSupportPolicy.CutMode mode,boolean door) {
        var unit=site(0,64);
        return BuildingLandingPlanner.prepare(house(unit,door),List.of(unit),terrain,
                GlobalConstraints.TerrainStrategy.ADAPTIVE,false,Blocks.COBBLESTONE.getDefaultState(),
                new TerrainSupportPolicy(TerrainSupportPolicy.Mode.AUTO,false,null,mode));
    }

    @Test void steepSlopeUsesSetbackWallAndKeepsMountainBehind() {
        var hill=ground((x,z)->x<0?70:64);
        var contour=hillside(hill,TerrainSupportPolicy.CutMode.CONTOUR,false);
        var normal=hillside(hill,TerrainSupportPolicy.CutMode.SLOPE,false);
        assertNull(contour.problem());
        var map=finalMap(contour.blocks());
        assertTrue(map.get(new BlockPos(-1,64,3)).isAir());
        assertTrue(map.get(new BlockPos(-2,64,3)).isOf(Blocks.COBBLESTONE));
        assertFalse(map.containsKey(new BlockPos(-3,67,3)));
        assertEquals(6,map.entrySet().stream().filter(e->e.getKey().getX()<0 && e.getKey().getZ()==3
                && e.getValue().isAir()).count());
        assertEquals(20,finalMap(normal.blocks()).entrySet().stream().filter(e->e.getKey().getX()<0
                && e.getKey().getZ()==3 && e.getValue().isAir()).count());
    }

    @Test void retainingNeverClosesTheDoorAndLeavesThreshold() {
        var berm=ground((x,z)->z<0 && z>=-2?68:64);
        for(var mode:List.of(TerrainSupportPolicy.CutMode.RETAINING,TerrainSupportPolicy.CutMode.CONTOUR)) {
            var result=hillside(berm,mode,true);
            assertNull(result.problem());
            var map=finalMap(result.blocks());
            for(int z=-2;z<=-1;z++) {
                assertFalse(map.containsKey(new BlockPos(4,64,z)));
                for(int y=65;y<=67;y++) assertTrue(map.get(new BlockPos(4,y,z)).isAir());
            }
            int offset=mode==TerrainSupportPolicy.CutMode.RETAINING?-1:-2;
            assertTrue(map.get(new BlockPos(3,65,offset)).isOf(Blocks.COBBLESTONE));
        }
    }

    @Test void contourPreservesGentleSlopesAndAvoidsSubmergedBanks() {
        var low=ground((x,z)->x<0?66:64);
        assertEquals(finalMap(hillside(low,TerrainSupportPolicy.CutMode.SLOPE,false).blocks()),
                finalMap(hillside(low,TerrainSupportPolicy.CutMode.CONTOUR,false).blocks()));
        var wet=new BuildingLandingPlanner.Ground() {
            public int surfaceY(int x,int z) {return x<0?68:64;}
            public int placementY(int x,int z) {return x<0?70:64;}
            public int bottomY(){return -64;}
            public BlockState state(BlockPos p) {
                if(p.getY()<surfaceY(p.getX(),p.getZ())) return Blocks.STONE.getDefaultState();
                return p.getY()<placementY(p.getX(),p.getZ()) ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
            }
        };
        var result=hillside(wet,TerrainSupportPolicy.CutMode.CONTOUR,false);
        assertNull(result.problem());
        assertFalse(result.blocks().stream().anyMatch(cell->cell.getPos().getX()<0));
    }

    private static SplitLevelPlanner.Plan splitHouse(int rise,boolean swapped) {
        var a=site(-9,64);var b=site(0,64);
        var cells=house(a,false);cells.addAll(house(b,false));
        return SplitLevelPlanner.prepare(cells,swapped?List.of(b,a):List.of(a,b),
                ground((x,z)->x<0?64:64+rise),TerrainSupportPolicy.automatic());
    }

    @Test void splitLevelsJoinBothDirectionsAndGuardHeadroom() {
        for(int rise:new int[]{-2,-1,1,2}) for(boolean swapped:new boolean[]{false,true}) {
            var plan=splitHouse(rise,swapped);
            var result=plan.landing();
            assertNull(result.problem());
            assertTrue(plan.intact(result.blocks()));
            var map=finalMap(result.blocks());
            int top=64+Math.max(0,rise);
            var last=new BlockPos(rise>0?-1:0,top,3);
            assertTrue(map.get(last).isOf(Blocks.STONE_BRICK_STAIRS));
            assertEquals(rise>0?net.minecraft.util.math.Direction.EAST:net.minecraft.util.math.Direction.WEST,
                    map.get(last).get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
            assertTrue(map.get(last.up(2)).isAir());
            assertEquals(Math.abs(rise),result.steps());
            var changed=new ArrayList<>(result.blocks());
            changed.add(new PlannedBlock(last.up(),Blocks.STONE.getDefaultState()));
            assertFalse(plan.intact(changed));
        }
    }

    @Test void splitRejectsFlatExcessiveRiseOrLowRoof() {
        for(int rise:new int[]{0,3,5}) {
            var result=splitHouse(rise,false).landing();
            assertNotNull(result.problem());
            assertTrue(result.blocks().isEmpty());
        }
    }

    @Test void tallerWingsAllowThreeAndFourStepNorthSouthRuns() {
        var a=new BuildingLandingPlanner.Site(new Bounds(-4,64,-7,4,71,-1),GlobalConstraints.Facing.NORTH);
        var b=new BuildingLandingPlanner.Site(new Bounds(-4,64,0,4,71,6),GlobalConstraints.Facing.SOUTH);
        var cells=house(a,false); cells.addAll(house(b,false));
        for(int rise:new int[]{3,4,-3,-4}) {
            var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),ground((x,z)->z<0?64:64+rise),TerrainSupportPolicy.automatic());
            assertNull(plan.landing().problem());
            assertEquals(Math.abs(rise),plan.required().values().stream().filter(block->block.isOf(Blocks.STONE_BRICK_STAIRS)).count());
            assertTrue(plan.intact(plan.landing().blocks()));
        }
    }

    @Test void splitRequiresEveryFootprintColumnEvenWhenOverallCoverageIsHigh() {
        var units=List.of(site(-9,64),site(0,64));
        var req=compoundRequest((x,z)->x==0 && z==1?null:new SiteSurvey.Column(64,'.',null,null,null));
        assertFalse(SplitLevelPlanner.surveyed(req,units));
        assertTrue(SplitLevelPlanner.surveyed(compoundRequest((x,z)->new SiteSurvey.Column(64,'.',null,null,null)),units));
    }

    private SplitLevelPlanner.Plan forecourt(int lowerGround,boolean blockedEdge,boolean blockedFront) {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        IntBinaryOperator height=(x,z)->z<=-4?lowerGround:x<0?64:66;
        var req=compoundRequest((x,z)->new SiteSurvey.Column(height.applyAsInt(x,z),
                (blockedEdge && x==-3 && z==-5) || (blockedFront && z==-6)?'~':'.',null,null,null));
        req.setUserMessage("【山地错层】【入口前庭】两翼住宅");
        var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),ground(height),TerrainSupportPolicy.automatic(),req);
        assertNull(plan.landing().problem());
        assertTrue(plan.intact(plan.landing().blocks()));
        return plan;
    }

    @Test void levelForecourtPavesFiveByFiveAndLeavesNaturalEndpoint() {
        var plan=forecourt(64,false,false);
        assertEquals("平层前庭 5×5",plan.platformLabel());
        var map=finalMap(plan.landing().blocks());
        for(int x=-7;x<=-3;x++) for(int z=-5;z<0;z++)
            assertTrue(map.get(new BlockPos(x,64,z)).isOf(Blocks.STONE_BRICKS));
        assertEquals(1,plan.outdoorSteps());
        assertNull(map.get(new BlockPos(-5,63,-7)));
    }

    @Test void steppedForecourtCountsWideStairAsOneRiseAndChecksClearance() {
        var plan=forecourt(63,false,false);
        assertEquals("阶梯前庭 5×5",plan.platformLabel());
        assertEquals(2,plan.outdoorSteps());
        var map=finalMap(plan.landing().blocks());
        for(int x=-7;x<=-3;x++) {
            var stair=map.get(new BlockPos(x,64,-3));
            assertTrue(stair.isOf(Blocks.STONE_BRICK_STAIRS));
            assertEquals(net.minecraft.util.math.Direction.SOUTH,stair.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
            assertTrue(map.get(new BlockPos(x,63,-5)).isOf(Blocks.STONE_BRICKS));
        }
        var changed=new ArrayList<>(plan.landing().blocks());
        changed.add(new PlannedBlock(new BlockPos(-3,65,-5),Blocks.STONE.getDefaultState()));
        assertFalse(plan.intact(changed));
    }

    @Test void forecourtShrinksWithoutLeavingPartialPaving() {
        for(var plan:List.of(forecourt(64,true,false),forecourt(60,false,false))) {
            assertEquals("入口平台 3×2",plan.platformLabel());
            assertTrue(plan.landing().blocks().stream().noneMatch(c->c.getPos().getZ()<0 && c.getPos().getX()==-7));
        }
    }

    @Test void forecourtSideExitStartsOutsideFullWidth() {
        var plan=forecourt(63,false,true);
        assertEquals("阶梯前庭 5×5",plan.platformLabel());
        assertTrue(plan.approachType().startsWith("平台"));
        assertEquals(2,plan.outdoorSteps());
        var map=finalMap(plan.landing().blocks());
        int x=plan.approachType().contains("左")?-8:-2;
        assertTrue(map.get(new BlockPos(x,63,-5)).isOf(Blocks.STONE_BRICK_STAIRS));
    }

    @Test void bentApproachUsesAFlatCornerAndProtectsHeadroom() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        var terrain=ground((x,z)->z<0?61:x<0?64:66);
        for(int sign:List.of(-1,1)) {
            var req=compoundRequest((x,z)->new SiteSurvey.Column(z<0?61:x<0?64:66,
                    z==-5 || z==-4 && x==-5-sign ? '~':'.',null,null,null));
            req.setUserMessage("【山地错层】【转折台阶】住宅");
            var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),terrain,TerrainSupportPolicy.automatic(),req);
            assertNull(plan.landing().problem());
            assertEquals(sign<0?"左转":"右转",plan.approachType());
            assertEquals(4,plan.outdoorSteps());
            var map=finalMap(plan.landing().blocks());
            assertTrue(map.get(new BlockPos(-5,63,-4)).isOf(Blocks.STONE_BRICKS));
            var turn=map.get(new BlockPos(-5+sign,63,-4));
            assertTrue(turn.isOf(Blocks.STONE_BRICK_STAIRS));
            assertEquals(-sign,turn.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING).getOffsetX());
            assertNull(map.get(new BlockPos(-5-sign,63,-4)));
            assertTrue(plan.intact(plan.landing().blocks()));
            var changed=new ArrayList<>(plan.landing().blocks());
            changed.add(new PlannedBlock(new BlockPos(-5,65,-4),Blocks.STONE.getDefaultState()));
            assertFalse(plan.intact(changed));
        }
    }

    @Test void porchCanExitSidewaysButNeverOverSixSteps() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(x<0?64:66,z==-3?'~':'.',null,null,null));
        req.setUserMessage("【山地错层】【转折台阶】住宅");
        for(int drop:List.of(1,6,7)) {
            var terrain=ground((x,z)->z<0?65-drop:x<0?64:66);
            var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),terrain,TerrainSupportPolicy.automatic(),req);
            assertEquals(drop>6?-1:drop,plan.outdoorSteps());
            if(drop>6) assertTrue(plan.landing().blocks().stream().noneMatch(c->c.getPos().getZ()<0));
            else assertTrue(plan.approachType().startsWith("平台"));
        }
    }

    @Test void splitPorchConnectsIndoorLandingToDryTerrain() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(x<0?64:66,'.',null,null,null));
        var terrain=ground((x,z)->x<0?64:66);
        req.setUserMessage("【山地错层】【入口平台】入口连接地面");
        var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),terrain,TerrainSupportPolicy.fromRequest(req),req);
        assertNull(plan.landing().problem());
        assertEquals(1,plan.outdoorSteps());
        assertEquals(2,plan.landing().steps());
        assertTrue(plan.intact(plan.landing().blocks()));
        var map=finalMap(plan.landing().blocks());
        for(int x=-6;x<=-4;x++) for(int z=-2;z<0;z++)
            assertTrue(map.get(new BlockPos(x,64,z)).isOf(Blocks.STONE_BRICKS));
        var stair=map.get(new BlockPos(-5,64,-3));
        assertTrue(stair.isOf(Blocks.STONE_BRICK_STAIRS));
        assertEquals(net.minecraft.util.math.Direction.SOUTH,stair.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
        assertNull(map.get(new BlockPos(-5,63,-4)));
        var changed=new ArrayList<>(plan.landing().blocks());
        changed.removeIf(c->c.getPos().equals(new BlockPos(-5,64,-3)));
        assertFalse(plan.intact(changed));
    }

    @Test void splitSearchPrefersAnAccessibleEntranceOverABlockedOne() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(x<0?64:66,z==-4?'~':'.',null,null,null));
        req.setUserMessage("【山地错层】【自动选址】【入口平台】住宅");
        var choice=SplitLevelPlanner.choose(req,cells,List.of(a,b),ground((x,z)->x<0?64:66),
                TerrainSupportPolicy.automatic());
        assertNotNull(choice);
        assertEquals(1,choice.dz());
        assertTrue(choice.attempts()>1);
        assertEquals(1,choice.plan().outdoorSteps());
        assertEquals(0,choice.plan().landing().deferredAccess());
    }

    @Test void splitPorchDefersWithoutLeavingPartialBlocks() {
        var a=site(-9,64); var b=site(0,64);
        var cells=house(a,true); cells.addAll(house(b,false));
        var req=compoundRequest((x,z)->new SiteSurvey.Column(x<0?64:66,z==-4?'~':'.',null,null,null));
        req.setUserMessage("【山地错层】【入口平台】住宅");
        var plan=SplitLevelPlanner.prepare(cells,List.of(a,b),ground((x,z)->x<0?64:66),
                TerrainSupportPolicy.automatic(),req);
        assertNull(plan.landing().problem());
        assertEquals(1,plan.landing().deferredAccess());
        assertTrue(plan.landing().blocks().stream().noneMatch(c->c.getPos().getZ()<0));
        assertTrue(plan.intact(plan.landing().blocks()));
    }

    @Test void slopeRotationIsExplicitAndUsesRotatedWallsAndFloorKeys() {
        var units=List.of(site(-9,64),site(0,64));
        var cells=new ArrayList<>(house(units.getFirst(),false));
        cells.addAll(house(units.getLast(),false));
        var policy=TerrainSupportPolicy.automatic();
        var terrain=ground((x,z)->z<3?64:66);
        var req=compoundRequest((x,z)->new SiteSurvey.Column(z<3?64:66,'.',null,null,null));
        req.setUserMessage("【山地错层】【自动选址】住宅");
        assertNull(SplitLevelPlanner.choose(req,cells,units,terrain,policy));
        req.setUserMessage("【山地错层】【自动选址】【顺坡转向】住宅");
        var result=SplitLevelPlanner.choose(req,cells,units,terrain,policy);
        assertNotNull(result);
        assertTrue(result.rotated());
        assertEquals(0,result.cut()+result.fill());
        assertTrue(result.slope().contains("向南升高"));
        assertTrue(result.slope().contains("东西向"));
        assertTrue(result.slope().contains("64→64→64 / 66→66→66"));
        var landing=result.plan().landing();
        assertEquals(2,landing.steps());
        assertTrue(result.plan().intact(landing.blocks()));
        assertEquals(GlobalConstraints.Facing.EAST,result.sites().getFirst().facing());
        assertEquals(0,landing.siteShifts().get(result.sites().getFirst()));
        assertEquals(2,landing.siteShifts().get(result.sites().getLast()));
        for(var cell:landing.blocks()) if(cell.getTargetState().isOf(Blocks.STONE_BRICK_STAIRS))
            assertEquals(net.minecraft.util.math.Direction.SOUTH,
                    cell.getTargetState().get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
    }

    @Test void splitSearchMovesWholeChainOnlyOnExplicitRequest() {
        var a=site(-9,64); var b=site(0,64);
        var blocks=new ArrayList<>(house(a,false)); blocks.addAll(house(b,false));
        var units=List.of(a,b);
        var policy=TerrainSupportPolicy.automatic();
        var terrain=ground((x,z)->x<2?64:66);
        var req=compoundRequest((x,z)->new SiteSurvey.Column(x<2?64:66,'.',null,null,null));
        req.setUserMessage("【山地错层】两翼住宅");
        assertFalse(SplitLevelPlanner.auto(req));
        assertNull(SplitLevelPlanner.choose(req,blocks,units,terrain,policy));
        for(var prefix:List.of("【山地错层】【自动选址】","【自动选址】【山地错层】")) {
            req.setUserMessage(prefix+"两翼住宅");
            var choice=SplitLevelPlanner.choose(req,blocks,units,terrain,policy);
            assertNotNull(choice);
            assertFalse(choice.rotated());
            assertTrue(choice.slope().contains("向东升高"));
            assertEquals(2,choice.dx());
            assertEquals(0,choice.dz());
            assertEquals(0,choice.cut()+choice.fill());
            assertEquals(2,choice.plan().landing().steps());
            assertTrue(choice.plan().intact(choice.plan().landing().blocks()));
        }
        req.setUserMessage("【自动选址】【山地错层】【顺坡转向】住宅");
        var original=SplitLevelPlanner.choose(req,blocks,units,terrain,policy);
        assertFalse(original.rotated());
        assertTrue(original.slope().contains("南北向"));
        // The south edge has risen since survey. The cheapest offset now
        // lacks stair headroom, but its northern neighbour still works.
        var retry=SplitLevelPlanner.choose(req,blocks,units,
                ground((x,z)->x<2?64:z==6?74:66),policy);
        assertNotNull(retry);
        assertTrue(retry.attempts()>1);
        assertEquals(-1,retry.dz());
        assertTrue(retry.plan().intact(retry.plan().landing().blocks()));
        assertNull(SplitLevelPlanner.choose(req,blocks,units,ground((x,z)->64),policy));
        req.setFixedBaseY(64);
        assertNull(SplitLevelPlanner.choose(req,blocks,units,terrain,policy));
    }

    @Test void fourWingChainKeepsEqualLandingAndBothStairs() {
        var units=List.of(site(9,64),site(-18,64),site(0,64),site(-9,64));
        var cells=new ArrayList<PlannedBlock>();
        units.forEach(u->cells.addAll(house(u,false)));
        var plan=SplitLevelPlanner.prepare(cells,units,ground((x,z)->x< -9?62:x<9?64:65),
                TerrainSupportPolicy.automatic());
        assertNull(plan.landing().problem());
        assertEquals(3,plan.landing().steps());
        assertEquals(4,plan.landing().siteShifts().size());
        assertTrue(plan.intact(plan.landing().blocks()));
        assertTrue(plan.required().get(new BlockPos(-1,65,3)).isAir());
        var changed=new ArrayList<>(plan.landing().blocks());
        changed.add(new PlannedBlock(new BlockPos(4,65,3),Blocks.STONE.getDefaultState()));
        assertFalse(plan.intact(changed));
    }

    @Test void intermediatePartitionNeedsRealPassage() {
        var units=List.of(site(-9,64),site(0,64),site(9,64));
        var cells=new ArrayList<PlannedBlock>();
        units.forEach(u->cells.addAll(house(u,false)));
        for(int z=1;z<6;z++) cells.add(new PlannedBlock(new BlockPos(4,65,z),Blocks.STONE.getDefaultState()));
        var terrain=ground((x,z)->x<0?63:x<9?64:65);
        var blocked=SplitLevelPlanner.prepare(cells,units,terrain,TerrainSupportPolicy.automatic());
        assertNotNull(blocked.landing().problem());
        assertTrue(blocked.landing().blocks().isEmpty());
        cells.add(new PlannedBlock(new BlockPos(4,65,1),Blocks.AIR.getDefaultState()));
        var routed=SplitLevelPlanner.prepare(cells,units,terrain,TerrainSupportPolicy.automatic());
        assertNull(routed.landing().problem());
        assertTrue(routed.required().get(new BlockPos(4,65,1)).isAir());
    }

    @Test void splitRejectsSeparatedOrOverlappingWings() {
        for(int x:new int[]{8,10}) {
            var units=List.of(site(0,64),site(x,64),site(x+9,64));
            var cells=new ArrayList<PlannedBlock>();
            units.forEach(u->cells.addAll(house(u,false)));
            assertNotNull(SplitLevelPlanner.prepare(cells,units,ground((a,b)->64+a/9),
                    TerrainSupportPolicy.automatic()).landing().problem());
        }
    }
}
