package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.generation.structure.ChineseHallRoofGenerator;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardWingEdgeTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void raisedEdgesReachBothBracketsWithoutCuttingTiles() {
        var tile=Blocks.STONE.getDefaultState();
        for(String form:List.of("wu_dian","xie_shan"))
            for(int[] size:List.of(new int[]{7,7},new int[]{19,10},new int[]{20,15},new int[]{12,19}))
                for(int e=1;e<=3;e++) for(int lift=1;lift<=3;lift++)
                    for(int rise:new int[]{3,8,18}) for(int curve:new int[]{0,50,100}) {
                        int w=size[0],d=size[1];
                        var roof=new ArrayList<PlannedBlock>();
                        ChineseHallRoofGenerator.hall(roof,w,d,7,form,rise,
                                new ChineseHallRoofGenerator.Shape(e,curve,lift),tile,tile,tile);
                        var edge=new CourtyardWingEdge(w,d,e);
                        var tiles=new HashSet<BlockPos>();
                        for(var block:roof) {
                            var p=block.getPos();
                            tiles.add(p);
                            edge.sample(p.getX(),p.getY(),p.getZ());
                        }
                        var cells=new HashSet<BlockPos>();
                        edge.corners(6,(x,y,z,axis)->{
                            var p=new BlockPos(x,y,z);
                            assertTrue(y>=6 && !tiles.contains(p) && cells.add(p));
                            assertTrue((x<0 || x>=w) && (z<0 || z>=d));
                        });
                        for(int dx:new int[]{-1,1}) for(int dz:new int[]{-1,1}) {
                            int x0=dx<0?0:w-1,z0=dz<0?0:d-1;
                            int previous=edge.end(dz<0?0:1,x0)-1;
                            for(int i=1;i<=2*e;i++) {
                                int x=x0+dx*Math.min(i,e),z=z0+dz*Math.min(2*e-i,e);
                                int top=(i<=e?edge.end(dz<0?0:1,x):edge.side(dx<0?0:1,z))-1;
                                assertTrue(tiles.contains(new BlockPos(x,top+1,z)));
                                if(i<2*e) {
                                    assertTrue(cells.contains(new BlockPos(x,top,z)));
                                    assertTrue(cells.contains(new BlockPos(x,Math.min(top,previous),z)));
                                }
                                if(i>1) assertTrue(cells.contains(new BlockPos(
                                        x0+dx*Math.min(i-1,e),Math.min(top,previous),z0+dz*Math.min(2*e-i+1,e))));
                                previous=top;
                            }
                        }
                    }
    }
}
