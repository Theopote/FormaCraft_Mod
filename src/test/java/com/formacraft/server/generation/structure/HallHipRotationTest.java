package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HallHipRotationTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void turningTheHipRidgeAlsoTurnsItsShoulders() {
        var tile=Blocks.STONE.getDefaultState();
        var ridge=Blocks.BRICKS.getDefaultState();
        for(int[] size:List.of(new int[]{19,9},new int[]{20,10},new int[]{14,9},new int[]{11,10},
                                new int[]{7,7},new int[]{8,8},new int[]{19,19},new int[]{20,20}))
            for(int e=0;e<=3;e++) for(int lift=0;lift<=(e==0?0:3);lift++)
                for(int rise:new int[]{3,8,18}) for(int curve:new int[]{0,50,100}) {
                    var shape=new ChineseHallRoofGenerator.Shape(e,curve,lift);
                    int w=size[0],d=size[1];
                    if(w==d) assertTrue(ChineseHallRoofGenerator.hallRidgeEnds("wu_dian",w,d,e,rise).isEmpty());
                    var wide=roof(w,d,rise,shape,tile,ridge);
                    var deep=roof(d,w,rise,shape,tile,ridge);
                    assertEquals(wide.size(),deep.size());
                    for(var cell:wide.entrySet()) {
                        var p=cell.getKey();
                        assertEquals(cell.getValue(),deep.get(new BlockPos(d-1-p.getZ(),p.getY(),p.getX())));
                    }
                }
    }

    private static Map<BlockPos,BlockState> roof(int w,int d,int rise,ChineseHallRoofGenerator.Shape shape,
                                                BlockState tile,BlockState ridge) {
        var blocks=new ArrayList<PlannedBlock>();
        ChineseHallRoofGenerator.hall(blocks,w,d,0,"wu_dian",rise,shape,tile,tile,tile,null,null,ridge);
        var result=new HashMap<BlockPos,BlockState>();
        for(var b:blocks) assertNull(result.put(b.getPos(),b.getTargetState()));
        var pending=new HashSet<BlockPos>();
        result.forEach((p,state)->{ if(state.equals(ridge)) pending.add(p); });
        var queue=new ArrayDeque<BlockPos>();
        var first=pending.iterator().next();
        pending.remove(first);
        queue.add(first);
        while(!queue.isEmpty()) {
            var p=queue.remove();
            int x=p.getX(),y=p.getY(),z=p.getZ();
            for(int sign:new int[]{-1,1}) {
                for(var next:List.of(new BlockPos(x+sign,y,z),new BlockPos(x,y+sign,z),new BlockPos(x,y,z+sign)))
                    if(pending.remove(next)) queue.add(next);
            }
        }
        assertEquals(0,pending.size());
        return result;
    }
}
