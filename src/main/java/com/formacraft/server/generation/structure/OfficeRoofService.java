package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Local origin is the turning landing beside the last interior stair. */
record OfficeRoofService(BlockPos landing, Direction run, Direction exit, int rise) {
    static boolean enabled(BuildingSpec spec) {
        return StructureSpecParsers.extraBool(spec,"roofService",
                StructureSpecParsers.extraBool(spec,"roof_service",false));
    }

    static final class Report {
        int requested, placed;
        String summary() {
            return requested==0 ? "" : " · 屋顶检修区 " + placed + "/" + requested + " 栋"
                    + (placed==requested ? "" : "（其余楼栋无可用楼梯或净空不足）");
        }
    }

    static boolean append(List<PlannedBlock> blocks, BlockPos origin, int halfW, int halfD,
                         int height, BlockState floor, BlockState roof) {
        int deck = (height-2)/4*4;
        var cells = new HashMap<BlockPos,BlockState>();
        for (var block : blocks) {
            var pos = block.getPos();
            if (pos.getY() >= origin.getY()+deck) cells.put(pos,block.getTargetState());
        }
        for (var block : blocks) {
            var top = block.getPos();
            var state = block.getTargetState();
            if (top.getY()!=origin.getY()+deck || !(state.getBlock() instanceof StairsBlock)
                    || cells.get(top)!=state) continue;
            var run = state.get(Properties.HORIZONTAL_FACING).getOpposite();
            for (var side : List.of(run.rotateYCounterclockwise(),run.rotateYClockwise())) {
                for (var exit : List.of(side,side.getOpposite())) {
                    var layout = new OfficeRoofService(top.offset(side),run,exit,height+1-deck);
                    if (!layout.fits(cells,origin,halfW,halfD,floor,roof)) continue;
                    layout.emit(blocks,HouseRoofGenerator.slabBearing(roof));
                    return true;
                }
            }
        }
        return false;
    }

    private BlockPos at(int i,int side,int y) {
        return landing.offset(run,i).offset(exit,side).up(y);
    }

    private boolean fits(Map<BlockPos,BlockState> cells,BlockPos origin,int halfW,int halfD,
                         BlockState floor,BlockState roof) {
        if (!HouseRoofGenerator.slabBearing(roof).isFullCube(EmptyBlockView.INSTANCE,origin)) return false;
        // Keep the entire footprint inside the parapet and off atrium openings.
        for (int i=-1;i<=rise+2;i++) for (int s=-1;s<=2;s++) {
            var pos = at(i,s,rise);
            if (Math.abs(pos.getX()-origin.getX())>=halfW || Math.abs(pos.getZ()-origin.getZ())>=halfD
                    || cells.get(pos)!=roof) return false;
            for (int y=1;y<=3;y++)
                if (!cells.getOrDefault(pos.up(y),Blocks.AIR.getDefaultState()).isAir()) return false;
        }
        // A partial top storey may have a floor course at +4. Preserve partitions and lights.
        for (int i=0;i<=rise;i++) {
            var base = cells.get(at(i,0,0));
            if (base==null || !base.isSideSolidFullSquare(EmptyBlockView.INSTANCE,BlockPos.ORIGIN,Direction.UP))
                return false;
            for (int y=1;y<rise;y++) {
                var state = cells.get(at(i,0,y));
                if (state!=null && !state.isAir() && !(y==4 && state==floor)) return false;
            }
        }
        return true;
    }

    private void emit(List<PlannedBlock> blocks,BlockState bearing) {
        var air = Blocks.AIR.getDefaultState();
        var stair = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING,run);
        var casing = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
        var door = Blocks.OAK_DOOR.getDefaultState().with(Properties.HORIZONTAL_FACING,exit);
        for (int i=-1;i<=rise+2;i++) for (int s=-1;s<=2;s++) {
            if (s!=0 || i<0 || i>rise) blocks.add(new PlannedBlock(at(i,s,rise),bearing));
            if (s==2) continue;
            blocks.add(new PlannedBlock(at(i,s,rise+3),casing));
            if (s==0 && i>=0 && i<=rise+1) continue;
            for (int h=1;h<=2;h++) {
                var state = s==1 && i==rise+1 ? door.with(Properties.DOUBLE_BLOCK_HALF,
                        h==1 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER) : casing;
                blocks.add(new PlannedBlock(at(i,s,rise+h),state));
            }
        }
        for (int i=0;i<=rise;i++) {
            if (rise>4 && i<4) blocks.add(new PlannedBlock(at(i,0,4),air));
            if (i<rise) blocks.add(new PlannedBlock(at(i,0,rise),air));
            if (i>1) blocks.add(new PlannedBlock(at(i,0,i-1),casing));
            if (i>0) blocks.add(new PlannedBlock(at(i,0,i),stair));
        }
        for (int i=0;i<=1;i++) {
            blocks.add(new PlannedBlock(at(i,2,rise+1),Blocks.IRON_BLOCK.getDefaultState()));
            blocks.add(new PlannedBlock(at(i,2,rise+2),Blocks.IRON_TRAPDOOR.getDefaultState()));
        }
    }
}
