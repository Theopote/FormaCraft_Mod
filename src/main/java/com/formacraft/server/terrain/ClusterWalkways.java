package com.formacraft.server.terrain;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.model.request.SiteMode;
import com.formacraft.server.build.BuildConstraintContext;
import com.formacraft.server.terrain.BuildingLandingPlanner.*;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.*;

/** One bounded shortest-path tree. Only complete routes enter the normal preview pipeline. */
public final class ClusterWalkways {
    private static final Direction[] DIRS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final int MAX_PATH=512;
    private static final GeometrySource SOURCE=GeometrySource.generated("cluster_walkway");
    public record Plan(List<PlannedBlock> edits,String status) {}
    private record Node(int id,int cost) {}
    private static Plan skip(String why) {return new Plan(List.of(),"内部步道未生成："+why+"。");}

    public static boolean requested(FormaRequest req) {
        var mode=SiteMode.of(req);
        return mode==SiteMode.WALK || mode==SiteMode.PLAZA;
    }

    private final int w,h,ox,oz;
    private final BlockPos[] surface;
    private final int[] parent,cost;
    private final Direction[] from;
    private final PriorityQueue<Node> queue=new PriorityQueue<>(Comparator.comparingInt(Node::cost).thenComparingInt(Node::id));

    private ClusterWalkways(FormaRequest req, List<Site> sites, List<PlannedBlock> blocks) {
        var site=req.getSiteContext();
        var g=site.inner();
        w=g.surfaceClass()[0].length(); h=g.surfaceClass().length;
        ox=site.origin()[0]+g.minX(); oz=site.origin()[2]+g.minZ();
        surface=new BlockPos[w*h]; parent=new int[w*h]; cost=new int[w*h]; from=new Direction[w*h];
        Arrays.fill(parent,-1); Arrays.fill(cost,Integer.MAX_VALUE);
        var limits=BuildConstraintContext.withRequest(req,BuildConstraintContext::current);
        for(int i=0;i<surface.length;i++) {
            int x=i%w,z=i/w;
            if(g.surfaceClass()[z].charAt(x)!='.') continue;
            var p=new BlockPos(ox+x,site.origin()[1]+g.groundRelY()[z][x]-1,oz+z);
            if(!limits.allow(p) || !limits.allow(p.up()) || !limits.allow(p.up(2))) continue;
            boolean reserved=false;
            for(var b:site.structures()) {
                if(x+g.minX()>=b[0] && x+g.minX()<=b[3] && z+g.minZ()>=b[2] && z+g.minZ()<=b[5]) {
                    reserved=true; break;
                }
            }
            if(!reserved) surface[i]=p;
        }
        for(var unit:sites) {
            var b=unit.body();
            for(int x=Math.max(ox,b.minX());x<=Math.min(ox+w-1,b.maxX());x++)
                for(int z=Math.max(oz,b.minZ());z<=Math.min(oz+h-1,b.maxZ());z++)
                    surface[(z-oz)*w+x-ox]=null;
        }
        for(var cell:blocks) {
            var p=cell.getPos();
            int i=index(p.getX(),p.getZ());
            if(i>=0 && surface[i]!=null && p.getY()>=surface[i].getY() && p.getY()<=surface[i].getY()+3)
                surface[i]=null;
        }
    }

    private int index(int x,int z) {
        x-=ox; z-=oz;
        return x<0 || x>=w || z<0 || z>=h ? -1 : z*w+x;
    }

    private int door(Site site,int shift,Map<BlockPos,BlockState> cells) {
        var b=site.body();
        var order=new LinkedHashSet<Direction>();
        if(site.facing()!=null) order.add(Direction.valueOf(site.facing().name()));
        Collections.addAll(order,DIRS);
        for(var dir:order) {
            boolean alongX=dir.getOffsetZ()!=0;
            int length=alongX?b.width():b.depth();
            int best=-1,score=Integer.MAX_VALUE;
            for(int k=1;k<length-1;k++) {
                int x=alongX ? b.minX()+k : dir==Direction.EAST?b.maxX():b.minX();
                int z=!alongX ? b.minZ()+k : dir==Direction.SOUTH?b.maxZ():b.minZ();
                var base=new BlockPos(x,b.minY()+shift,z);
                var floor=cells.get(base);
                if(floor==null || floor.isAir() ||
                        !BuildingLandingPlanner.isEntranceOpening(cells.get(base.up()),cells.get(base.up(2)))) continue;
                var outside=base.offset(dir);
                int i=index(outside.getX(),outside.getZ());
                int distance=Math.abs(2*k-length+1);
                if(i>=0 && outside.equals(surface[i]) && distance<score) {best=i;score=distance;}
            }
            if(best>=0) return best;
        }
        return -1;
    }

    private int next(int i,Direction dir) {
        var p=surface[i];
        int j=index(p.getX()+dir.getOffsetX(),p.getZ()+dir.getOffsetZ());
        return j<0 || surface[j]==null ? -1 : j;
    }

    private void relax(int a,int b,Direction d,int length) {
        int candidate=cost[a]+length;
        if(candidate<cost[b] && candidate<=MAX_PATH*3) {
            cost[b]=candidate; parent[b]=a; from[b]=d;
            queue.add(new Node(b,candidate));
        }
    }

    private void search(LinkedHashSet<Integer> doors) {
        int start=doors.getFirst();
        var remaining=new HashSet<>(doors);
        cost[start]=0;
        queue.add(new Node(start,0));
        while(!queue.isEmpty()) {
            var node=queue.remove();
            int a=node.id;
            if(node.cost!=cost[a]) continue;
            // A settled door has its final least-cost predecessor chain.
            if(remaining.remove(a) && remaining.isEmpty()) break;
            for(var d:DIRS) {
                int b=next(a,d);
                if(b<0) continue;
                int delta=surface[b].getY()-surface[a].getY();
                if(delta==0) relax(a,b,d,1);
                // Straight stair flights need a flat landing at the lower end. Never turn mid-flight.
                if(delta!=0 && delta!=-1) continue;
                int step=delta==0?1:-1;
                for(int n=1;n<=12;n++) {
                    int c=next(b,d);
                    if(c<0) break;
                    int rise=surface[c].getY()-surface[b].getY();
                    if(step<0 && rise==0) {relax(a,c,d,3*n+1);break;}
                    if(rise!=step) break;
                    if(step>0) relax(a,c,d,3*n+1);
                    b=c;
                }
            }
        }
    }

    public static Plan plan(FormaRequest req,List<Site> sites,Result landing,Ground ground) {
        var site=req.getSiteContext();
        if(site==null || site.inner().step()!=1 || site.inner().coverage()<.8 || sites.size()<2 || sites.size()>32)
            return skip("需要逐格采样的建筑群");
        var graph=new ClusterWalkways(req,sites,landing.blocks());
        var cells=new HashMap<BlockPos,BlockState>();
        for(var cell:landing.blocks()) cells.put(cell.getPos(),cell.getTargetState());
        var doors=new LinkedHashSet<Integer>();
        for(var unit:sites) {
            int id=graph.door(unit,landing.siteShifts().getOrDefault(unit,landing.dy()),cells);
            if(id<0) return skip("部分建筑未找到与地面齐平的可用入口");
            doors.add(id);
        }
        graph.search(doors);
        return graph.materialize(doors,ground,SiteMode.of(req)==SiteMode.PLAZA);
    }

    private boolean clear(int i,boolean stair,Ground ground) {
        var p=surface[i];
        if(!ground.bearing(p) || TerrainFit.isProtectedFromTerrainOverwrite(ground.state(p))
                || ground.placementY(p.getX(),p.getZ())!=p.getY()+1) return false;
        for(int y=1;y<=(stair?3:2);y++) if(!ground.state(p.up(y)).isAir()) return false;
        return true;
    }

    // A plaza can widen an existing flat segment, but never cut a second route or grade a slope.
    private boolean plaza(Set<Integer> doors,Set<Integer> paving,Set<Integer> stairs,Ground ground) {
        int best=-1,score=Integer.MAX_VALUE;
        candidate: for(int i:paving) {
            int x=i%w,z=i/w;
            if(x==0 || z==0 || x==w-1 || z==h-1) continue;
            int extra=0;
            for(int dz=-1;dz<=1;dz++) for(int dx=-1;dx<=1;dx++) {
                int j=i+dz*w+dx;
                if(surface[j]==null || stairs.contains(j) || surface[j].getY()!=surface[i].getY()) continue candidate;
                if(!paving.contains(j)) extra++;
            }
            if(paving.size()+stairs.size()+extra>MAX_PATH) continue;
            int distance=0;
            for(int door:doors) distance=Math.max(distance,Math.abs(door%w-x)+Math.abs(door/w-z));
            if(distance<score) {best=i;score=distance;}
        }
        if(best<0) return false;
        for(int dz=-1;dz<=1;dz++) for(int dx=-1;dx<=1;dx++)
            if(!clear(best+dz*w+dx,false,ground)) return false;
        for(int dz=-1;dz<=1;dz++) for(int dx=-1;dx<=1;dx++) paving.add(best+dz*w+dx);
        return true;
    }

    private Plan materialize(Set<Integer> doors,Ground ground,boolean wantPlaza) {
        var paving=new LinkedHashSet<Integer>();
        var stairs=new HashMap<Integer,Direction>();
        for(int end:doors) {
            if(cost[end]==Integer.MAX_VALUE) return skip("入口之间无可用陆路");
            int b=end;
            paving.add(b);
            while(parent[b]>=0) {
                int a=parent[b];
                var dir=from[b];
                var uphill=surface[b].getY()>surface[a].getY()?dir:dir.getOpposite();
                for(int i=next(a,dir);i!=b;i=next(i,dir)) {
                    if(paving.contains(i) || (stairs.putIfAbsent(i,uphill)!=null && stairs.get(i)!=uphill))
                        return skip("楼梯与其他步道相交");
                }
                paving.add(a);
                b=a;
            }
        }
        if(!Collections.disjoint(paving,stairs.keySet())) return skip("楼梯缺少独立平台");
        if(paving.size()+stairs.size()>MAX_PATH) return skip("超过 512 格步道预算");
        String plazaStatus=wantPlaza ? (plaza(doors,paving,stairs.keySet(),ground)
                ? "已含 3×3 庭院广场。" : "没有合适的平地，保留步道，省略广场。") : "";
        var edits=new ArrayList<PlannedBlock>();
        for(int i=0;i<surface.length;i++) {
            boolean stair=stairs.containsKey(i);
            if(!stair && !paving.contains(i)) continue;
            var p=surface[i];
            if(!clear(i,stair,ground)) return skip("路面条件变化、承载或净空不足");
            var state=stair ? Blocks.STONE_BRICK_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING,stairs.get(i))
                    : Blocks.STONE_BRICKS.getDefaultState();
            edits.add(new PlannedBlock(stair?p.up():p,state,SOURCE));
        }
        return new Plan(List.copyOf(edits),"内部步道连接 "+doors.size()+" 处入口，铺装 "+paving.size()+" 格，楼梯 "+stairs.size()+" 格。"+plazaStatus);
    }
}
