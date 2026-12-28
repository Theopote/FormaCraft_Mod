package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.*;

/** An open timber ring with covered connectors, not a historic corridor reconstruction. */
public final class ChineseCourtyardGalleryGenerator {
    private ChineseCourtyardGalleryGenerator() {}
    static final int BEAM_Y=4, ROOF_Y=BEAM_Y+1, RIDGE_Y=ROOF_Y+1;
    public record Ring(int minX,int maxX,int minZ,int maxZ,int halfWidth) {}

    public static Ring resolve(List<CourtyardCompoundBuilder.Part> parts,int roofMargin,int clearWidth) {
        return resolve(parts,roofMargin,clearWidth,Map.of(),1,1);
    }

    static Ring resolve(List<CourtyardCompoundBuilder.Part> parts,int fallback,int clearWidth,
                        Map<String,CourtyardCompoundBuilder.RoofMargin> margins,int width,int depth) {
        if(clearWidth!=3&&clearWidth!=5) throw new IllegalArgumentException("回廊净宽支持3或5格");
        int half=(clearWidth+2)/2;
        int x0=Integer.MIN_VALUE,x1=Integer.MAX_VALUE,z0=Integer.MIN_VALUE,z1=Integer.MAX_VALUE;
        for(var p:parts) {
            // Each facade faces into the court, including both sides of a shared gate.
            var margin=margins.get(p.role());
            int roofMargin=margin==null?fallback:margin.front();
            // The room centers identify the four enclosure sides, independent of entrance rotation.
            int cx=(p.minX()+p.maxX())/2,cz=(p.minZ()+p.maxZ())/2;
            if(Math.abs(cx)>Math.abs(cz)) {
                if(cx<0) x0=Math.max(x0,p.maxX()+roofMargin+half+1);
                else x1=Math.min(x1,p.minX()-roofMargin-half-1);
            } else {
                if(cz<0) z0=Math.max(z0,p.maxZ()+roofMargin+half+1);
                else z1=Math.min(z1,p.minZ()-roofMargin-half-1);
            }
        }
        if(x0==Integer.MIN_VALUE||x1==Integer.MAX_VALUE||z0==Integer.MIN_VALUE||z1==Integer.MAX_VALUE
                || !clearCenter(x0+half,x1-half,width) || !clearCenter(z0+half,z1-half,depth))
            throw new IllegalArgumentException("院心空间不足以容纳实体回廊与露天庭院，请增大院落或缩小出檐/廊宽");
        return new Ring(x0,x1,z0,z1,half);
    }

    // An even enclosure spans [-n/2,n/2-1]. Its two central cells are -1 and 0.
    // Allow a three-cell opening centered on either, keeping both inside the opening.
    static boolean clearCenter(int lowEdge,int highEdge,int extent) {
        if(highEdge-lowEdge<4) return false;
        if((extent&1)==0) return lowEdge<=-2 && highEdge>=1;
        return lowEdge<=-2 && highEdge>=2;
    }

    public static List<PlannedBlock> generate(Ring ring,List<BlockPos> doors,List<CourtyardCompoundBuilder.Part> parts,
                                             BlockPos origin,int pathWidth,BlockState floor,BlockState pillar,
                                             BlockState beam,BlockState roof) {
        return generate(ring,doors,parts,origin,pathWidth,floor,pillar,beam,roof,p->{});
    }

    static List<PlannedBlock> generate(Ring ring,List<BlockPos> doors,List<CourtyardCompoundBuilder.Part> parts,
                                             BlockPos origin,int pathWidth,BlockState floor,BlockState pillar,
                                             BlockState beam,BlockState roof,java.util.function.Consumer<BlockPos> postBase) {
        Set<BlockPos> cells=new LinkedHashSet<>(),connectors=new HashSet<>(),centerline=new HashSet<>();
        int h=ring.halfWidth();
        for(int x=ring.minX()-h;x<=ring.maxX()+h;x++) for(int z=ring.minZ()-h;z<=ring.maxZ()+h;z++) {
            if(x>=ring.minX()+h+1&&x<=ring.maxX()-h-1&&z>=ring.minZ()+h+1&&z<=ring.maxZ()-h-1) continue;
            var cell=new BlockPos(x,0,z);
            cells.add(cell);
            // Stop both ridges at their shared corner, not at the outer eave.
            boolean side=(x==ring.minX()||x==ring.maxX()) && z>=ring.minZ() && z<=ring.maxZ();
            boolean front=(z==ring.minZ()||z==ring.maxZ()) && x>=ring.minX() && x<=ring.maxX();
            if(side||front) centerline.add(cell);
        }
        for(BlockPos door:doors) {
            int x=door.getX(),z=door.getZ();
            boolean horizontal=x<ring.minX()||x>ring.maxX();
            int end=horizontal?Math.max(ring.minX(),Math.min(ring.maxX(),x)):Math.max(ring.minZ(),Math.min(ring.maxZ(),z));
            int start=horizontal?x:z;
            for(int run=Math.min(start,end);run<=Math.max(start,end);run++) for(int cross=-h;cross<=h;cross++) {
                BlockPos p=horizontal?new BlockPos(run,0,z+cross):new BlockPos(x+cross,0,run);
                if(inRoom(p,parts)) continue;
                cells.add(p);connectors.add(p);
                if(cross==0) centerline.add(p);
            }
        }
        var out=new ArrayList<PlannedBlock>();
        var outerX=HallBayGrid.galleryPosts(ring.minX()-h,ring.maxX()+h);
        var outerZ=HallBayGrid.galleryPosts(ring.minZ()-h,ring.maxZ()+h);
        var innerX=HallBayGrid.galleryPosts(ring.minX()+h,ring.maxX()-h);
        var innerZ=HallBayGrid.galleryPosts(ring.minZ()+h,ring.maxZ()-h);
        int roadHalf=Math.max(1,pathWidth/2);
        for(BlockPos p:cells) {
            BlockPos placed=origin.add(p);
            out.add(new PlannedBlock(placed,floor));
            for(int y=1;y<=4;y++) out.add(new PlannedBlock(placed.up(y),Blocks.AIR.getDefaultState()));
            boolean edge=!cells.contains(p.north())||!cells.contains(p.south())||!cells.contains(p.east())||!cells.contains(p.west());
            // Space posts along each edge. A constant coordinate divisible by four
            // must never turn the whole run into a solid wall.
            int x=p.getX(), z=p.getZ();
            // Inner corners touch the open courtyard only diagonally.
            boolean innerSide=x==ring.minX()+h || x==ring.maxX()-h;
            boolean innerFront=z==ring.minZ()+h || z==ring.maxZ()-h;
            edge |= innerSide && innerFront;
            boolean column=edge && (
                    ((z==ring.minZ()-h || z==ring.maxZ()+h) && outerX.contains(x))
                    || ((x==ring.minX()-h || x==ring.maxX()+h) && outerZ.contains(z))
                    || (innerFront && innerX.contains(x))
                    || (innerSide && innerZ.contains(z)));
            // Preserve the extra shoulder across each approach. A row running parallel
            // to a road may sit on that shoulder, but never inside either travelled lane.
            int clearX=roadHalf+(innerSide?0:1);
            int clearZ=roadHalf+(innerFront?0:1);
            if(connectors.contains(p)||Math.abs(x)<=clearX||Math.abs(z)<=clearZ) column=false;
            if(column) {
                postBase.accept(placed);
                for(int y=1;y<BEAM_Y;y++) out.add(new PlannedBlock(placed.up(y),pillar));
            }
            // At a branch shoulder all four face neighbours have floor, but one
            // diagonal is open. Carry the ring beam through the turn without
            // turning this passage into a new post position.
            boolean shoulder=!edge && connectors.contains(p) && (
                    !cells.contains(p.north().east()) || !cells.contains(p.north().west())
                    || !cells.contains(p.south().east()) || !cells.contains(p.south().west()));
            if(edge || shoulder) {
                var state=beam;
                boolean alongX=shoulder ? z==ring.minZ()-h || z==ring.maxZ()+h
                        : !cells.contains(p.north()) || !cells.contains(p.south());
                if(state.contains(Properties.AXIS)) {
                    boolean outerCorner=(x==ring.minX()-h || x==ring.maxX()+h)
                            && (z==ring.minZ()-h || z==ring.maxZ()+h);
                    // As on the room frame, both beam runs meet a vertical post head.
                    boolean joint=column && (outerCorner || (innerSide && innerFront));
                    state=state.with(Properties.AXIS,joint?Direction.Axis.Y:alongX?Direction.Axis.X:Direction.Axis.Z);
                }
                out.add(new PlannedBlock(placed.up(BEAM_Y),state));
            }
            out.add(new PlannedBlock(placed.up(ROOF_Y),roof));
            if(centerline.contains(p)) out.add(new PlannedBlock(placed.up(RIDGE_Y),roof));
        }
        return out;
    }

    private static boolean inRoom(BlockPos p,List<CourtyardCompoundBuilder.Part> parts) {
        for(var part:parts) if(p.getX()>=part.minX()&&p.getX()<=part.maxX()&&p.getZ()>=part.minZ()&&p.getZ()<=part.maxZ()) return true;
        return false;
    }
}
