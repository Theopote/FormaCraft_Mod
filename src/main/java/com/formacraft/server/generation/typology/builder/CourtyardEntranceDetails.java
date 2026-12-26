package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Entrance details are resolved after roads and galleries, in each court's ground plane. */
final class CourtyardEntranceDetails {
    private final List<PlannedBlock> blocks;
    private final Map<BlockPos,BlockState> occupied = new HashMap<>();

    CourtyardEntranceDetails(List<PlannedBlock> previous, List<PlannedBlock> source) {
        // The enclosure belongs to the first court, but its walls surround every
        // section. Read earlier writes without emitting those blocks a second time.
        blocks = new ArrayList<>(source);
        for (var block : previous) occupied.put(block.getPos(),block.getTargetState());
        for (var block : source) occupied.put(block.getPos(),block.getTargetState());
    }

    List<PlannedBlock> result() { return blocks; }

    private boolean free(BlockPos p) {
        var state = occupied.get(p);
        return state == null || state.isAir();
    }

    private void put(BlockPos p, BlockState state) {
        occupied.put(p,state);
        blocks.add(new PlannedBlock(p,state));
    }

    void steps(BlockPos door, Direction front, ChineseCourtyardRoomGenerator.Options room, BlockState courtyardFloor) {
        int height=room.plinthHeight();
        if (height==0) return;
        // Both door jambs rotate with the room, but the opening always spans world offsets -1 and 0.
        Direction across=front.getAxis()==Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        var stair=room.stair().with(Properties.HORIZONTAL_FACING,front.getOpposite());
        CourtyardStairLayout.visit(height,cell->{
            var p=door.offset(across,cell.lane()).offset(front,cell.run());
            int level=cell.level();
            for(int y=1;y<=cell.clearanceTop();y++) if(!free(p.up(y)))
                throw new IllegalArgumentException("台阶与回廊或相邻构件冲突，请降低台基或增大院落");
            // The last row is exposed paving. Keep any road or gallery already laid there.
            if(free(p)) put(p,level==0 ? courtyardFloor : room.foundation());
            for(int y=1;y<level;y++) put(p.up(y),room.foundation());
            if(level>0) put(p.up(level),cell.run()==1 ? room.floor() : stair);
            for(int y=level+1;y<=cell.clearanceTop();y++) if(!occupied.containsKey(p.up(y)))
                put(p.up(y),net.minecraft.block.Blocks.AIR.getDefaultState());
        });
    }

    /** Finish only unclaimed perimeter cells after both stairs and circulation have been placed. */
    void perimeter(BlockPos origin, CourtyardCompoundBuilder.Part part, Direction front,
                   ChineseCourtyardRoomGenerator.Options room) {
        int height=room.plinthHeight();
        boolean ledge=height>0 && room.plinthEdge()!=null;
        if(!ledge && room.apron()==null) return;
        if(ledge) {
            int x=part.minX()+part.width()/2, z=part.minZ()+part.depth()/2;
            var door=origin.add(front==Direction.EAST?part.maxX():front==Direction.WEST?part.minX():x,
                    0,front==Direction.SOUTH?part.maxZ():front==Direction.NORTH?part.minZ():z);
            stairEdges(door,front,room);
        }
        int radius=ledge && room.apron()!=null ? 2 : 1;
        for(int x=part.minX()-radius;x<=part.maxX()+radius;x++)
            for(int z=part.minZ()-radius;z<=part.maxZ()+radius;z++) {
                int distance=Math.max(Math.max(part.minX()-x,x-part.maxX()),Math.max(part.minZ()-z,z-part.maxZ()));
                if(distance<=0) continue;
                // Preserve the two-lane approach even when neither roads nor galleries were requested.
                int lane=front.getAxis()==Direction.Axis.Z ? x-part.minX()-part.width()/2 : z-part.minZ()-part.depth()/2;
                boolean entrance=switch(front) {
                    case NORTH -> z<part.minZ();
                    case SOUTH -> z>part.maxZ();
                    case EAST -> x>part.maxX();
                    default -> x<part.minX();
                };
                if(entrance && (lane==-1 || lane==0)) continue;
                // Only stairEdges may build the paired cheeks. If a road or gallery
                // blocked one side, the perimeter pass must not rebuild its mate.
                if(entrance && ledge && distance==1 && (lane==-2 || lane==1)) continue;
                var p=origin.add(x,0,z);
                if(!free(p) || !free(p.up()) || !free(p.up(2))) continue;
                if(ledge && distance==1) {
                    for(int y=0;y<height;y++) put(p.up(y),room.foundation());
                    put(p.up(height),room.plinthEdge());
                } else if(room.apron()!=null) put(p,room.apron());
            }
    }

    // Add both stepped cheeks or neither. An existing path or gallery always has priority.
    private void stairEdges(BlockPos door,Direction front,ChineseCourtyardRoomGenerator.Options room) {
        var across=front.getAxis()==Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        int h=room.plinthHeight();
        var edges=new ArrayList<BlockPos>();
        for(int run=1;run<=h+1;run++) for(int lane : new int[]{-2,1}) {
            var p=door.offset(across,lane).offset(front,run);
            for(int y=0;y<=h;y++) if(!free(p.up(y))) return;
            edges.add(p.up(Math.min(h,h+2-run)));
        }
        for(var top:edges) {
            for(int y=door.getY();y<top.getY();y++) put(top.withY(y),room.foundation());
            put(top,room.plinthEdge());
        }
    }

    void hangingGate(BlockPos door, Direction front, ChineseCourtyardRoomGenerator.Options gate) {
        var across = front.rotateYClockwise();
        var lintel = gate.beam();
        if (lintel.contains(Properties.AXIS)) lintel = lintel.with(Properties.AXIS,across.getAxis());
        // Project a lintel one cell from the existing header. Keep any crossing gallery beam.
        var face = door.offset(front);
        for (int i=-2;i<=2;i++) {
            var landing = face.offset(across,i);
            if (free(landing)) put(landing,gate.floor());
            var top = landing.up(4);
            if (free(top)) put(top,lintel);
            if (Math.abs(i)==2 && free(top.down())) put(top.down(),gate.pillar());
        }
    }

    int screen(BlockPos center, Direction front, BlockPos localGateDoor, int pathWidth, BlockState floor,
                BlockState foundation, BlockState wall, BlockState cap) {
        var across = front.rotateYClockwise();
        int distance = localGateDoor.getX()*front.getOffsetX()+localGateDoor.getZ()*front.getOffsetZ();
        // Leave a two-cell landing on the gate side and keep the court cross-axis open.
        // PathRoadInterpreter paves both endpoints of [-width/2, width/2].
        int firstClearRow=Math.max(1,pathWidth/2)+1;
        if(distance-3<firstClearRow)
            throw new IllegalArgumentException("影壁与门楼之间须留两格，且不能占用横向院路，请增大首进进深或关闭影壁");
        for (int offset=distance-3;offset>=firstClearRow;offset--) {
            var base = center.offset(front,offset);
            if (!fits(base,front,across)) continue;
            for (int run=-2;run<=2;run++) for (int i=-4;i<=4;i++) {
                var p = base.offset(front,run).offset(across,i);
                if (free(p)) put(p,floor);
                if (run==0 && Math.abs(i)<=2) {
                    put(p.up(),foundation);
                    for (int y=2;y<=3;y++) put(p.up(y),Math.abs(i)==2 ? foundation : wall);
                    put(p.up(4),cap);
                } else {
                    for (int y=1;y<=3;y++) if (!occupied.containsKey(p.up(y)))
                        put(p.up(y),net.minecraft.block.Blocks.AIR.getDefaultState());
                }
            }
            return distance-offset-1;
        }
        throw new IllegalArgumentException("首进无法容纳五格影壁及两侧各两格通道，请增大首进或关闭影壁");
    }

    private boolean fits(BlockPos base,Direction front,Direction across) {
        for (int run=-2;run<=2;run++) for (int i=-4;i<=4;i++) {
            var p = base.offset(front,run).offset(across,i);
            int clearance = run==0 && Math.abs(i)<=2 ? 5 : 3;
            for (int y=1;y<=clearance;y++) if (!free(p.up(y))) return false;
        }
        return true;
    }
}
