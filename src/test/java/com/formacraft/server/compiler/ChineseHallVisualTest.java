package com.formacraft.server.compiler;

import com.formacraft.server.generation.typology.builder.TailiangTimberHallBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Finished voxels in local coordinates, including late overwrites and carving. */
class ChineseHallVisualTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    private static Map<BlockPos,BlockState> model(String form,boolean two,int rise,int lift,int e) {
        var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"baysX",5,"baySpansX","3,5,8,5,3",
                "anchorMode","corner","includeSubEaves",false,"roofType",form,"roofRise",rise,
                "doubleEaves",two,"roofOverhang",e));
        p.put("roofCornerLift",lift);
        p.put("roofCurve",55);
        p.put("includeBargeboards",true);
        p.put("includeRafters",true);
        p.put("includeFlyingRafters",true);
        return finished(p);
    }

    private static Map<BlockPos,BlockState> finished(Map<String,Object> p) {
        var cells=new HashMap<BlockPos,BlockState>();
        for(var cell:TailiangTimberHallBuilder.generate(p,BlockPos.ORIGIN,null,null).getBlocks()) {
            if(cell.getTargetState().isAir()) cells.remove(cell.getPos());
            else cells.put(cell.getPos(),cell.getTargetState());
        }
        return cells;
    }

    private static Set<BlockPos> reachable(Set<BlockPos> available,BlockPos start,boolean horizontal) {
        var seen=new HashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();
        assertTrue(available.contains(start),"missing start "+start);
        queue.add(start);
        seen.add(start);
        while(!queue.isEmpty()) {
            var pos=queue.remove();
            for(var direction:net.minecraft.util.math.Direction.values()) {
                if(horizontal && direction.getOffsetY()!=0) continue;
                var next=pos.offset(direction);
                if(available.contains(next) && seen.add(next)) queue.add(next);
            }
        }
        return seen;
    }

    @Test void structureConnectsToPlatformAndEveryClearFloorCellIsReachable() {
        for(String form:List.of("xuan_shan","xie_shan","wu_dian")) for(boolean two:List.of(false,true)) {
            var cells=model(form,two,9,form.equals("xuan_shan")?0:2,3);
            var connected=reachable(cells.keySet(),BlockPos.ORIGIN,false);
            assertEquals(cells.size(),connected.size(),form+" double="+two);
            var clear=new HashSet<BlockPos>();
            for(int x=1;x<24;x++) for(int z=1;z<=13;z++) {
                var feet=new BlockPos(x,3,z);
                assertTrue(cells.containsKey(feet.down()));
                if(!cells.containsKey(feet) && !cells.containsKey(feet.up())) clear.add(feet);
            }
            assertEquals(23*13-4*3,clear.size(),"only the twelve interior columns may consume floor area");
            var gate=new BlockPos(12,3,14);
            assertFalse(cells.containsKey(gate) || cells.containsKey(gate.up()));
            clear.add(gate);
            var walk=reachable(clear,gate,true);
            assertEquals(clear.size(),walk.size(),form+" double="+two);
            for(int x:new int[]{1,5,12,19,23}) for(int z:new int[]{2,6,9,12})
                assertTrue(walk.contains(new BlockPos(x,3,z)),"unreachable bay");
        }
    }

    @Test void compactPorchPreservesHeadroomAndRooflessColumnHeights() {
        for(boolean frame:List.of(false,true)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"hallHeight",5,"frameLevels",2,
                    "includeSubEaves",true,"subEavesDepth",2,"includeInteriorColumns",true,
                    "includeTimberFrame",frame,"anchorMode","corner","roofType","none"));
            var open=finished(p);
            if(!frame) {
                assertTrue(open.get(new BlockPos(5,6,6)).isOf(Blocks.DARK_OAK_PLANKS));
                assertFalse(open.containsKey(new BlockPos(5,7,6)));
            }
            p.put("roofType","wu_dian");
            var cells=finished(p);
            var clear=new HashSet<BlockPos>();
            for(int x=3;x<=25;x++) for(int z=3;z<=15;z++) {
                var feet=new BlockPos(x,3,z);
                if(!cells.containsKey(feet) && !cells.containsKey(feet.up())) clear.add(feet);
            }
            assertEquals(23*13-6*3,clear.size());
            for(int z=16;z<=18;z++) {
                var feet=new BlockPos(14,3,z);
                for(int h=0;h<3;h++) assertFalse(cells.containsKey(feet.up(h)));
                clear.add(feet);
            }
            assertEquals(clear.size(),reachable(clear,new BlockPos(14,3,18),true).size());
        }
    }

    @Test void unframedInteriorColumnsMeetTheLocalUnderside() throws Exception {
        String export=System.getProperty("formacraft.supportSections");
        var sections=new ArrayList<String>();
        for(String form:List.of("wu_dian","xie_shan","xuan_shan","ying_shan")) for(boolean two:List.of(false,true)) {
            var p=new HashMap<String,Object>(Map.of("width",25,"depth",15,"roofType",form,"doubleEaves",two,
                    "includeTimberFrame",false,"includeInteriorColumns",false,"includeSubEaves",false,
                    "anchorMode","corner","roofRise",10));
            var bare=finished(p);
            p.put("includeInteriorColumns",true);
            var columns=finished(p);
            if(export!=null && form.equals("wu_dian")) {
                var frameParams=new HashMap<>(p);
                frameParams.put("includeTimberFrame",true);
                var framed=finished(frameParams);
                for(var model:List.of(columns,framed)) for(var e:model.entrySet()) {
                    var pos=e.getKey();
                    if(pos.getX()==7)
                        sections.add((two?2:1)+" "+(model==columns?0:1)+" "+pos.getY()+" "+pos.getZ()+" "+
                                Registries.BLOCK.getId(e.getValue().getBlock()).getPath()+" "+e.getValue());
                }
            }
            for(int x:TailiangTimberHallBuilder.bayAxis(25,7)) for(int z:TailiangTimberHallBuilder.bayAxis(15,4)) {
                if(x==0 || x==24 || z==0 || z==14) continue;
                int y=9;
                while(y<=19 && !bare.containsKey(new BlockPos(x,y,z))) y++;
                assertTrue(y<=19);
                var roof=new BlockPos(x,y,z);
                assertEquals(bare.get(roof),columns.get(roof));
                assertEquals(Blocks.DARK_OAK_PLANKS.getDefaultState(),columns.get(roof.down()),form+" "+roof);
                for(int h=3;h<y-1;h++)
                    assertTrue(columns.get(new BlockPos(x,h,z)).isOf(Blocks.DARK_OAK_LOG));
            }
        }
        if(export!=null) {
            Collections.sort(sections);
            Files.write(Path.of(export),sections);
        }
    }

    @Test void raisedCornersStayInsideDeclaredSilhouette() {
        for(String form:List.of("wu_dian","xie_shan")) for(boolean two:List.of(true,false))
            for(int rise:new int[]{3,4,8}) for(int e:new int[]{1,3}) {
                var cells=model(form,two,rise,3,e);
                int peak=cells.keySet().stream().mapToInt(BlockPos::getY).max().orElseThrow();
                assertEquals(9+rise,peak,form+" double="+two+" rise="+rise+" projection="+e);
            }
    }

    @Test void compareElevationsAndSections() throws Exception {
        var output=System.getProperty("formacraft.hallAtlas");
        var rows=new ArrayList<String>();
        for(String form:List.of("xuan_shan","xie_shan","wu_dian")) for(boolean two:List.of(false,true)) {
            var cells=model(form,two,9,form.equals("xuan_shan")?0:2,3);
            int[][] top=new int[31][21];
            for(var entry:cells.entrySet()) {
                var pos=entry.getKey();
                int x=pos.getX(),y=pos.getY(),z=pos.getZ();
                top[x+3][z+3]=Math.max(top[x+3][z+3],y);
                if(output!=null) rows.add(form+" "+(two?2:1)+" "+x+" "+y+" "+z+" "+
                        Registries.BLOCK.getId(entry.getValue().getBlock()).getPath()+" "+entry.getValue());
            }
            for(int x=0;x<31;x++) for(int z=0;z<21;z++) {
                assertTrue(top[x][z]>=9,"missing roof coverage");
                assertEquals(top[x][z],top[30-x][z],"asymmetric roof across facade");
                assertEquals(top[x][z],top[x][20-z],"asymmetric roof across depth");
            }
            var columns=new ArrayList<Integer>();
            for(int x=0;x<25;x++) if(cells.getOrDefault(new BlockPos(x,5,14),Blocks.AIR.getDefaultState())
                    .isOf(Blocks.DARK_OAK_LOG)) columns.add(x);
            assertEquals(List.of(0,3,8,16,21,24),columns);
            for(int x=9;x<=15;x++) for(int z=7;z<=15;z++) for(int y=3;y<=5;y++)
                assertFalse(cells.containsKey(new BlockPos(x,y,z)),"blocked central approach");
        }
        if(output!=null) {
            Collections.sort(rows);
            Files.write(Path.of(output),rows);
        }
    }
}
