package com.formacraft.server.terrain;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.llm.dto.GlobalConstraints.Facing;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** Rotate geometry, directional states, landing site and relative circulation together. */
public record StreetRotation(BlockPos pivot, BlockRotation turn, Facing target) {
    private static final List<Facing> COMPASS=List.of(Facing.NORTH,Facing.EAST,Facing.SOUTH,Facing.WEST);

    public static StreetRotation toward(BlockPos pivot, Facing source, String side) {
        int index=List.of("北","东","南","西").indexOf(side);
        if(index<0 || source==null) return null;
        int delta=Math.floorMod(index-COMPASS.indexOf(source),4);
        return new StreetRotation(pivot,switch(delta) {
            case 1 -> BlockRotation.CLOCKWISE_90;
            case 2 -> BlockRotation.CLOCKWISE_180;
            case 3 -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        },COMPASS.get(index));
    }

    private BlockPos world(BlockPos pos) {
        return pos.subtract(pivot).rotate(turn).add(pivot);
    }

    public Bounds bounds(Bounds box) {
        var a=world(new BlockPos(box.minX(),box.minY(),box.minZ()));
        var b=world(new BlockPos(box.maxX(),box.maxY(),box.maxZ()));
        return new Bounds(Math.min(a.getX(),b.getX()),a.getY(),Math.min(a.getZ(),b.getZ()),
                Math.max(a.getX(),b.getX()),b.getY(),Math.max(a.getZ(),b.getZ()));
    }

    public PlannedBlock cell(PlannedBlock cell) {
        return new PlannedBlock(world(cell.getPos()),cell.getTargetState().rotate(turn),cell.getSource());
    }

    private Set<BlockPos> relative(Set<BlockPos> cells) {
        Set<BlockPos> result=new LinkedHashSet<>();
        for(var p:cells) result.add(p.rotate(turn));
        return result;
    }

    public Flight flight(Flight flight) {
        return new Flight(relative(flight.occupied()),relative(flight.clearance()));
    }
}
