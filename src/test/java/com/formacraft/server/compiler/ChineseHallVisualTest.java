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
        var cells=new HashMap<BlockPos,BlockState>();
        for(var cell:TailiangTimberHallBuilder.generate(p,BlockPos.ORIGIN,null,null).getBlocks()) {
            if(cell.getTargetState().isAir()) cells.remove(cell.getPos());
            else cells.put(cell.getPos(),cell.getTargetState());
        }
        return cells;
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
