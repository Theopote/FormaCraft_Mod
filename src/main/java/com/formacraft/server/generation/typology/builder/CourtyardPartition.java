package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.List;

/** The shared gate owns both side posts. The enclosure owns the two outside corners. */
final class CourtyardPartition {
    private CourtyardPartition() {}

    static void append(List<PlannedBlock> blocks, BlockPos origin, CourtyardCompoundBuilder.Part gate,
                       Direction entrance, int crossSpan, int height, BlockState foundation,
                       BlockState wall, BlockState coping) {
        boolean alongX=entrance.getAxis()==Direction.Axis.X;
        int axis=alongX?gate.minX()+gate.width()/2:gate.minZ()+gate.depth()/2;
        int low=alongX?gate.minZ():gate.minX();
        int high=alongX?gate.maxZ():gate.maxX();
        // Beams follow the partition. Stair backs point into the next court.
        if(coping.contains(Properties.AXIS))
            coping=coping.with(Properties.AXIS,alongX?Direction.Axis.Z:Direction.Axis.X);
        if(coping.contains(Properties.HORIZONTAL_FACING))
            coping=coping.with(Properties.HORIZONTAL_FACING,entrance.getOpposite());
        int start=-crossSpan/2;
        for(int c=start+1;c<start+crossSpan-1;c++) {
            if(c>=low && c<=high) continue;
            BlockPos foot=origin.add(alongX?axis:c,0,alongX?c:axis);
            blocks.add(new PlannedBlock(foot,foundation));
            for(int y=1;y<=height;y++) blocks.add(new PlannedBlock(foot.up(y),wall));
            blocks.add(new PlannedBlock(foot.up(height+1),coping));
        }
    }
}
