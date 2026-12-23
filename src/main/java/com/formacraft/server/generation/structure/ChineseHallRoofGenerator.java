package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.BlockRotation;
import java.util.Locale;

/** Parametric voxel surfaces; curve and corner lifting are visual approximations. */
public final class ChineseHallRoofGenerator {
    private ChineseHallRoofGenerator() {}

    public record Shape(int overhang, int curve, int cornerLift) {
        public Shape {
            if (overhang < 0 || overhang > 3 || curve < 0 || curve > 100 || cornerLift < 0 || cornerLift > 3)
                throw new IllegalArgumentException("中式屋面参数超出支持范围");
        }
    }

    public static String normalize(String form) {
        return switch (form.trim().toLowerCase(Locale.ROOT)) {
            case "ying_shan", "yingshan", "硬山" -> "ying_shan";
            case "xuan_shan", "xuanshan", "悬山" -> "xuan_shan";
            case "xie_shan", "xieshan", "歇山" -> "xie_shan";
            case "wu_dian", "wudian", "庑殿" -> "wu_dian";
            default -> throw new IllegalArgumentException("不支持的中式屋顶形式：" + form);
        };
    }

    public static void generate(List<PlannedBlock> blocks, int width, int depth, int baseY,
                                String form, int rise, BlockState tile, BlockState stairs, BlockState wall) {
        generate(blocks,width,depth,baseY,form,rise,new Shape(1,0,0),tile,stairs,wall);
    }

    private static int elevation(int distance, int run, int rise, int curve) {
        return (int)Math.floor(rise * Math.pow(distance / (double)run, 1 + curve / 100.0) + 1e-9);
    }

    public static void generate(List<PlannedBlock> blocks, int width, int depth, int baseY,
                                String form, int rise, Shape shape, BlockState tile, BlockState stairs, BlockState wall) {
        surface(blocks,width,depth,baseY,form,rise,shape,tile,stairs,wall,0,null,null,null);
    }

    /** Hall X is the facade span. The low-level gable sampler runs its ridge along Z. */
    public static void hall(List<PlannedBlock> blocks,int width,int depth,int baseY,String form,int rise,
                            Shape shape,BlockState tile,BlockState stairs,BlockState wall) {
        hall(blocks,width,depth,baseY,form,rise,shape,tile,stairs,wall,null);
    }

    public static void hall(List<PlannedBlock> blocks,int width,int depth,int baseY,String form,int rise,
                            Shape shape,BlockState tile,BlockState stairs,BlockState wall,BlockState gableTrim) {
        hall(blocks,width,depth,baseY,form,rise,shape,tile,stairs,wall,gableTrim,null);
    }

    public static void hall(List<PlannedBlock> blocks,int width,int depth,int baseY,String form,int rise,
                            Shape shape,BlockState tile,BlockState stairs,BlockState wall,BlockState gableTrim,
                            List<BlockPos> boards) {
        hall(blocks,width,depth,baseY,form,rise,shape,tile,stairs,wall,gableTrim,boards,null);
    }

    public static void hall(List<PlannedBlock> blocks,int width,int depth,int baseY,String form,int rise,
                            Shape shape,BlockState tile,BlockState stairs,BlockState wall,BlockState gableTrim,
                            List<BlockPos> boards,BlockState ridge) {
        var local=new ArrayList<PlannedBlock>();
        List<BlockPos> localBoards = boards==null ? null : new ArrayList<>();
        surface(local,depth,width,baseY,form,rise,shape,tile,stairs,wall,0,gableTrim,localBoards,ridge);
        if (boards!=null) for (BlockPos p:localBoards)
            boards.add(new BlockPos(width-1-p.getZ(),p.getY(),p.getX()));
        for(var cell:local) {
            var p=cell.getPos();
            blocks.add(new PlannedBlock(new BlockPos(width-1-p.getZ(),p.getY(),p.getX()),
                    cell.getTargetState().rotate(BlockRotation.CLOCKWISE_90)));
        }
    }

    /** Four-sided skirt ending one cell outside the upper storey, with no hidden apex. */
    public static void skirt(List<PlannedBlock> blocks,int width,int depth,int baseY,int inset,int rise,
                             Shape shape,BlockState tile,BlockState stairs) {
        if(inset<2 || inset*2>=Math.min(width,depth) || rise<0)
            throw new IllegalArgumentException("重檐收分或下檐高度无效");
        surface(blocks,width,depth,baseY,"wu_dian",rise,shape,tile,stairs,tile,inset,null,null,null);
    }

    private static int hipRun(int e, int length, int run) {
        // Preserve at least five ridge cells and two upper-slope steps on compact halls.
        // Work in body coordinates so adding eaves never moves the gable plane.
        int halfDepth=run-e;
        int inset=Math.clamp(Math.min((length-5)/2,halfDepth-2),1,2);
        return Math.min(Math.min(e+inset, (length-1)/2+e), Math.max(1,run-1));
    }

    /** End positions in the local coordinates of the actual roof tier.
     * Only a four-sided hip can turn its ridge onto the depth axis.
     * An odd square hip terminates at a single apex, without paired caps. */
    public static List<BlockPos> hallRidgeEnds(String form,int width,int depth,int e,int y) {
        String type=normalize(form);
        boolean alongDepth=type.equals("wu_dian") && depth>width;
        int start=hallRidgeStart(type,width,depth,e);
        int last=(alongDepth ? depth : width)-1-start;
        if(start>=last) return List.of();
        return alongDepth
                ? List.of(new BlockPos(width/2,y,start),new BlockPos(width/2,y,last))
                : List.of(new BlockPos(start,y,depth/2),new BlockPos(last,y,depth/2));
    }

    /** Distance from the end of the ridge axis, before height rounding. */
    public static int hallRidgeStart(String form,int width,int depth,int e) {
        return switch (normalize(form)) {
            case "xuan_shan" -> -e;
            case "xie_shan" -> hipRun(e,width,(depth-1)/2+e)-e;
            case "wu_dian" -> (Math.min(width,depth)-1)/2;
            default -> 0;
        };
    }

    private static void surface(List<PlannedBlock> blocks,int width,int depth,int baseY,String form,int rise,
                                Shape shape,BlockState tile,BlockState stairs,BlockState wall,int inset,BlockState gableTrim,List<BlockPos> boards,BlockState ridge) {
        form = normalize(form);
        boolean fourSides = form.equals("wu_dian") || form.equals("xie_shan");
        if (shape.cornerLift() > 0 && (!fourSides || shape.overhang() == 0))
            throw new IllegalArgumentException("翘角需要歇山或庑殿屋顶，且 roofOverhang 至少为 1");
        int e = shape.overhang(), xMin = -e, xMax = width - 1 + e;
        int zMin = form.equals("ying_shan") ? 0 : -e;
        int zMax = form.equals("ying_shan") ? depth - 1 : depth - 1 + e;
        int run = (width - 1) / 2 + e;
        if (form.equals("wu_dian")) run = Math.min(run, (depth - 1) / 2 + e);
        if(inset>0) run=inset+e-1;
        if(run<=0) throw new IllegalArgumentException("屋面坡长不足");
        // Use the same setback as the ridge-end ornaments.
        int hip = hipRun(e,depth,run);
        // A shallow upper tier has only its own rise available for the corner sweep.
        int lift = Math.min(shape.cornerLift(),rise);
        int span = fourSides ? Math.min(e+2, Math.min((xMax-xMin)/2, (zMax-zMin)/2)) : 0;
        double[] taper = new double[span];
        for (int i=0;i<span;i++) {
            double t = 1.0 - (double)i/span;
            taper[i] = t*t*(3-2*t);
        }
        // Rounding the smooth curve independently can skip a whole course
        // (span 4, lift 3). Keep the authored tip and limit inward loss on both axes.
        int[][] sweep = new int[span][span];
        for (int i=0;i<span;i++) for (int k=0;k<span;k++) {
            int value=(int)Math.round(lift*taper[i]*taper[k]);
            if (i>0) value=Math.max(value,sweep[i-1][k]-1);
            if (k>0) value=Math.max(value,sweep[i][k-1]-1);
            sweep[i][k]=value;
        }
        int[][] heights = new int[xMax-xMin+1][zMax-zMin+1];
        for (int x=xMin;x<=xMax;x++) for (int z=zMin;z<=zMax;z++) {
            int dx=Math.min(x-xMin,xMax-x),dz=Math.min(z+e,depth-1+e-z);
            int distance=dx;
            if (form.equals("wu_dian") || form.equals("xie_shan") && dz<hip) distance=Math.min(dx,dz);
            int h=elevation(Math.min(distance,run),run,rise,shape.curve());
            if (dx<span && dz<span)
                h+=sweep[dx][dz];
            heights[x-xMin][z-zMin]=Math.min(h,rise);
        }
        for (int x=xMin;x<=xMax;x++) for (int z=zMin;z<=zMax;z++) {
            int dx=Math.min(x-xMin,xMax-x),dz=Math.min(z+e,depth-1+e-z);
            if(inset>0 && Math.min(dx,dz)>run) continue;
            int xi=x-xMin,zi=z-zMin,h=heights[xi][zi],bottom=h;
            if(xi>0) bottom=Math.min(bottom,heights[xi-1][zi]);
            if(xi+1<heights.length) bottom=Math.min(bottom,heights[xi+1][zi]);
            boolean gableEdge=form.equals("xie_shan")&&dz==hip;
            if(zi>0&&(!gableEdge||Math.min(z-1+e,depth+e-z)>=hip))
                bottom=Math.min(bottom,heights[xi][zi-1]);
            if(zi+1<heights[0].length&&(!gableEdge||Math.min(z+1+e,depth-2+e-z)>=hip))
                bottom=Math.min(bottom,heights[xi][zi+1]);
            boolean endSlope=form.equals("wu_dian") || form.equals("xie_shan") && dz<hip;
            Direction facing=endSlope&&dz<dx
                    ? (z<depth/2?Direction.SOUTH:Direction.NORTH)
                    : (x<width/2?Direction.EAST:Direction.WEST);
            boolean lifted=dx<span && dz<span && sweep[dx][dz]>0;
            // Full tiles join the main ridge, gable verges and diagonal hips.
            // The shoulder cell belongs to both slopes at the xieshan junction.
            boolean diagonal=endSlope && (dx==dz || dx==dz+1);
            boolean verge=gableEdge && dx>=hip-1 || form.equals("xuan_shan") && dz==0;
            BlockState surface=h==rise||lifted||diagonal||verge?tile
                    : stairs.contains(Properties.HORIZONTAL_FACING)?stairs.with(Properties.HORIZONTAL_FACING,facing):tile;
            // Use plan distances, not rounded elevations: raised corners can reach ridge height.
            // Carry the finish down each riser to join steep steps by faces.
            boolean crest=form.equals("wu_dian") ? Math.min(dx,dz)==run
                    : dx==run && (!form.equals("xie_shan") || dz>=hip);
            boolean ridgeCell=ridge!=null && (crest || diagonal || verge);
            for(int y=bottom;y<=h;y++)
                blocks.add(new PlannedBlock(new BlockPos(x,baseY+y,z),ridgeCell?ridge:(y==h?surface:tile)));
            // Suspended gables carry the board under the outermost tile. On a hip-and-gable
            // roof move one cell out from the wall, stopping above the lower hip surface.
            if (boards!=null && (gableEdge || form.equals("xuan_shan") && e>0 && dz==0)) {
                int out = gableEdge ? (z<depth/2 ? -1 : 1) : 0;
                int floor = gableEdge ? heights[xi][zi+out]+1 : 0;
                int towardEave = x<width/2 ? -1 : 1;
                int previous = xi+2*towardEave;
                int start = bottom-1;
                if (previous>=0 && previous<heights.length)
                    start = Math.min(start,heights[previous][zi]-1);
                for (int y=Math.max(floor,start);y<bottom;y++)
                    boards.add(new BlockPos(x,baseY+y,z+out));
            }
            boolean gable=form.equals("xie_shan")?dz==hip:!form.equals("wu_dian")&&(z==0||z==depth-1);
            int wallBase=form.equals("xie_shan")?elevation(hip-1,run,rise,shape.curve()):0;
            boolean edged = gableTrim!=null && (gableEdge || form.equals("xuan_shan"));
            if(gable&&x>=0&&x<width)
                for(int y=wallBase;y<bottom;y++)
                    blocks.add(new PlannedBlock(new BlockPos(x,baseY+y,z),edged && y==bottom-1 ? gableTrim : wall));
        }
    }
}
