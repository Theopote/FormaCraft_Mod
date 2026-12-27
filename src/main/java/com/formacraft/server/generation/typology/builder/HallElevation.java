package com.formacraft.server.generation.typology.builder;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.SlabType;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;

/** Read-only measurements in the local hall frame, with the plinth underside at zero. */
final class HallElevation {
    private HallElevation() {}

    static int top(int course,boolean lowerSlab) {
        return 2*course+(lowerSlab?1:2);
    }

    static String blocks(int halves) {
        return halves/2+(halves%2==0 ? "" : ".5");
    }

    // Heights in half blocks. The floor course belongs to the finished plinth.
    record Profile(int plinth,int body,int roof) {
        String split() {
            return blocks(plinth)+":"+blocks(body)+":"+blocks(roof);
        }
    }

    static Profile profile(int floorCourse,int eaveCourse,int totalHalves) {
        int floorTop=top(floorCourse,false);
        int eaveBase=2*eaveCourse;
        return new Profile(floorTop,eaveBase-floorTop,totalHalves-eaveBase);
    }

    static int projection(int coordinate,int bodySize,int porch) {
        return Math.max(0,Math.max(-coordinate,coordinate-bodySize+1)-porch);
    }

    /** Both tiers use hall-local coordinates before rotation and exclude the bearing ring. */
    static final class Tiers {
        private final Bounds lower = new Bounds();
        private final Bounds upper = new Bounds();
        private final Map<BlockPos,Integer> lowerTops = new HashMap<>();
        private int tileGap = Integer.MAX_VALUE;
        private int finishedGap = Integer.MAX_VALUE;
        private int touchingRafters;

        void lowerTile(BlockPos pos, BlockState state) {
            if (state.isAir()) return;
            lower.include(pos);
            boolean bottom = state.contains(Properties.SLAB_TYPE) && state.get(Properties.SLAB_TYPE)==SlabType.BOTTOM;
            lowerTops.merge(new BlockPos(pos.getX(),0,pos.getZ()),top(pos.getY(),bottom),Math::max);
        }

        void upperTile(BlockPos pos, BlockState state) {
            if (state.isAir()) return;
            upper.include(pos);
            tileGap = Math.min(tileGap,gap(pos,state));
        }

        void placedRafter(BlockPos pos, BlockState state) {
            if (state.isAir()) return;
            int clearance = gap(pos,state);
            if (clearance == 0) touchingRafters++;
            finishedGap = Math.min(finishedGap,clearance);
        }

        private int gap(BlockPos pos, BlockState state) {
            Integer below = lowerTops.get(new BlockPos(pos.getX(),0,pos.getZ()));
            if (below==null) return Integer.MAX_VALUE;
            boolean topSlab = state.contains(Properties.SLAB_TYPE) && state.get(Properties.SLAB_TYPE)==SlabType.TOP;
            return 2*pos.getY()+(topSlab?1:0)-below;
        }

        String heightSplit(int lowerBase, int upperBase, int totalHalves) {
            return "；重檐成品分段（下檐口至上檐口/上檐口至脊顶）="+(upperBase-lowerBase)
                    +"/"+blocks(totalHalves-2*upperBase)+"格";
        }

        String summary() {
            if (lower.empty() || upper.empty()) return "";
            String text = "；瓦面面阔×进深（下檐/上檐）="+lower.span()+"/"+upper.span()+"格"
                    +"；瓦边内收（前后/两侧）="+(upper.minZ-lower.minZ)+"/"+(upper.minX-lower.minX)+"格";
            if (tileGap!=Integer.MAX_VALUE) text+="；上下瓦面最小净距"+blocks(tileGap)+"格（未计椽子）";
            if (finishedGap!=Integer.MAX_VALUE)
                text+="；计入已落位椽子后最小净距"+blocks(Math.min(tileGap,finishedGap))+"格";
            if (touchingRafters>0) text+="；上檐椽与下檐瓦面贴合"+touchingRafters+"处，请核对檐间留空";
            return text;
        }

        private static final class Bounds {
            int minX=Integer.MAX_VALUE,minZ=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,maxZ=Integer.MIN_VALUE;
            void include(BlockPos pos) {
                minX=Math.min(minX,pos.getX());
                minZ=Math.min(minZ,pos.getZ());
                maxX=Math.max(maxX,pos.getX());
                maxZ=Math.max(maxZ,pos.getZ());
            }
            boolean empty() { return minX>maxX; }
            String span() { return (maxX-minX+1)+"×"+(maxZ-minZ+1); }
        }
    }
}
