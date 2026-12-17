package com.formacraft.server.terrain;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.llm.dto.GlobalConstraints.TerrainStrategy;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.server.build.BuildConstraintContext;
import com.formacraft.server.terrain.BuildingLandingPlanner.*;
import net.minecraft.block.*;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.*;

/** Explicit two-wing split level. All connector edits are made in the proposed plan only. */
public final class SplitLevelPlanner {
    private SplitLevelPlanner() {}
    public static boolean requested(FormaRequest req) {
        var text=req.getUserMessage();
        if(text==null || text.isBlank()) text=req.getRequestText();
        return text!=null && text.stripLeading().startsWith("【山地错层】")
                && (req.getPromptMode()==null || req.getPromptMode().isBlank() || "BUILD".equalsIgnoreCase(req.getPromptMode()));
    }

    public static boolean surveyed(FormaRequest req,List<Site> sites) {
        var site=req.getSiteContext();
        if(site==null || site.inner().coverage()<0.8 || site.inner().step()!=1) return false;
        var grid=site.inner();
        for(var unit:sites) {
            var b=unit.body();
            int x0=b.minX()-site.origin()[0],x1=b.maxX()-site.origin()[0];
            int z0=b.minZ()-site.origin()[2],z1=b.maxZ()-site.origin()[2];
            if(x0<grid.minX() || z0<grid.minZ() || x1>grid.maxX() || z1>grid.maxZ()) return false;
            for(int z=z0;z<=z1;z++) for(int x=x0;x<=x1;x++) {
                char kind=grid.surfaceClass()[z-grid.minZ()].charAt(x-grid.minX());
                if(kind!='.' && kind!='T') return false;
            }
        }
        return true;
    }

    public record Plan(Result landing,Map<BlockPos,BlockState> required) {
        public boolean intact(List<PlannedBlock> blocks) {
            var actual=new HashMap<BlockPos,BlockState>();
            for(var cell:blocks) if(required.containsKey(cell.getPos())) actual.put(cell.getPos(),cell.getTargetState());
            return !required.isEmpty() && actual.equals(required);
        }
    }

    private static Plan fail(String reason) {
        return new Plan(new Result(List.of(),0,"山地错层："+reason,0,0),Map.of());
    }

    private static boolean inside(Bounds b,BlockPos p) {
        return p.getX()>=b.minX() && p.getX()<=b.maxX() && p.getZ()>=b.minZ() && p.getZ()<=b.maxZ();
    }

    private static Direction contact(Bounds a,Bounds b) {
        if(a.maxX()+1==b.minX()) return Direction.EAST;
        if(b.maxX()+1==a.minX()) return Direction.WEST;
        if(a.maxZ()+1==b.minZ()) return Direction.SOUTH;
        if(b.maxZ()+1==a.minZ()) return Direction.NORTH;
        return null;
    }

    public static Plan prepare(List<PlannedBlock> cells,List<Site> sites,Ground ground,TerrainSupportPolicy policy) {
        if(sites.size()!=2 || policy.access() || !policy.clearAboveFoundation())
            return fail("需要两个贴邻体量，且允许清场、不同时生成室外接地路线。");
        var a=sites.getFirst(); var b=sites.getLast();
        var direction=contact(a.body(),b.body());
        if(direction==null || a.body().minY()!=b.body().minY()) return fail("两翼应同基准、共边且不重叠。");
        boolean eastWest=direction.getOffsetX()!=0;
        int start=Math.max(eastWest?a.body().minZ():a.body().minX(),eastWest?b.body().minZ():b.body().minX())+1;
        int end=Math.min(eastWest?a.body().maxZ():a.body().maxX(),eastWest?b.body().maxZ():b.body().maxX())-1;
        if(end<start) return fail("共边长度至少需要三格。");
        var left=new ArrayList<PlannedBlock>();
        var right=new ArrayList<PlannedBlock>();
        for(var cell:cells) {
            if(inside(a.body(),cell.getPos())) left.add(cell);
            else if(inside(b.body(),cell.getPos())) right.add(cell);
            else return fail("存在跨出体量的构件，请采用无挑檐的独立屋顶。");
        }
        var fill=policy.material()==null?Blocks.COBBLESTONE.getDefaultState():policy.material();
        var first=BuildingLandingPlanner.prepareRigid(left,List.of(a),ground,TerrainStrategy.ADAPTIVE,false,fill,false,policy);
        if(first.problem()!=null) return fail(first.problem());
        var second=BuildingLandingPlanner.prepareRigid(right,List.of(b),ground,TerrainStrategy.ADAPTIVE,false,fill,false,policy);
        if(second.problem()!=null) return fail(second.problem());
        int rise=Math.abs(first.dy()-second.dy());
        if(rise<1 || rise>4) return fail("两翼自然落差为 "+rise+" 格，当前支持 1 至 4 格。");
        var low=first.dy()<second.dy()?a.body():b.body();
        var high=first.dy()<second.dy()?b.body():a.body();
        if(first.dy()>second.dy()) direction=direction.getOpposite();
        int floor=low.minY()+Math.min(first.dy(),second.dy());
        if(low.maxY()-low.minY()<rise+3 || high.maxY()-high.minY()<3)
            return fail("楼梯上方净高不足，请提高低侧屋顶。");
        var blocks=new LinkedHashMap<BlockPos,PlannedBlock>();
        first.blocks().forEach(cell->blocks.put(cell.getPos(),cell));
        second.blocks().forEach(cell->blocks.put(cell.getPos(),cell));
        for(int n=0;n<=end-start;n++) {
            int along=start+(end-start)/2+(n%2==0?-n/2:(n+1)/2);
            var wall=new BlockPos(eastWest?(direction==Direction.EAST?low.maxX():low.minX()):along,
                    floor,eastWest?along:(direction==Direction.SOUTH?low.maxZ():low.minZ()));
            var required=connector(blocks,wall,direction,rise,low,high);
            if(required==null) continue;
            required.forEach((p,state)->{
                if(blocks.get(p).getTargetState()!=state)
                    blocks.put(p,new PlannedBlock(p,state,GeometrySource.generated("split_level")));
            });
            var result=new Result(List.copyOf(blocks.values()),0,null,first.supports()+second.supports(),rise,
                    Map.of(a,first.dy(),b,second.dy()),0);
            return new Plan(result,Map.copyOf(required));
        }
        return fail("共墙处缺少连续楼板、平台或楼梯净空，未改动原建筑。");
    }

    private static Map<BlockPos,BlockState> connector(Map<BlockPos,PlannedBlock> blocks,BlockPos wall,
                                                      Direction up,int rise,Bounds low,Bounds high) {
        var required=new HashMap<BlockPos,BlockState>();
        for(int k=-rise;k<=2;k++) {
            var base=wall.offset(up,k).up(k>0?rise:0);
            if(!inside(k>0?high:low,base)) return null;
            boolean seam=k==0 || k==1;
            int height=k<=0?rise+k:0;
            for(int y=0;y<=height+2;y++) {
                var p=base.up(y);
                var cell=blocks.get(p);
                if(cell==null || !BuildConstraintContext.allow(p)) return null;
                var state=cell.getTargetState();
                boolean solid=state.isOpaqueFullCube() && !TerrainFit.isProtectedFromTerrainOverwrite(state)
                        && state.getFluidState().isEmpty();
                if(y==0 && !solid) return null;
                if(y>0 && !state.isAir() && !(seam && solid)) return null;
                if(y==0) required.put(p,state);
                else if(y>height) required.put(p,Blocks.AIR.getDefaultState());
                else if(y==height) required.put(p,Blocks.STONE_BRICK_STAIRS.getDefaultState()
                        .with(Properties.HORIZONTAL_FACING,up));
                else required.put(p,Blocks.STONE_BRICKS.getDefaultState());
            }
        }
        return required;
    }
}
