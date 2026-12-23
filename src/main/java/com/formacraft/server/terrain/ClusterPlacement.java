package com.formacraft.server.terrain;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.LlmPlanTerrainBounds;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.server.terrain.BuildingLandingPlanner.Site;
import net.minecraft.util.math.BlockPos;

import java.util.*;
import static com.formacraft.server.terrain.SitePlacement.rect;

/** Move a compound as one plan. Only the landing groups may differ in height. */
public final class ClusterPlacement {
    private ClusterPlacement() {}
    private record Floor(int x,int z,int y,int group) {}
    private record Run(int x,int z,int length) {}
    private record Option(int dx,int dz,long roughness,int distance) {}
    public record Result(SitePlacement.Choice choice,int shells,int groups,int gap,int approaches) {}

    /** Do not tear a continuous deck or elevated link across independently landed shells. */
    public static boolean splitsLink(List<PlannedBlock> original,List<Site> sites,
                                     BuildingLandingPlanner.Result landing) {
        var shifts=landing.siteShifts();
        if(new HashSet<>(shifts.values()).size()<2) return false;
        var solids=new HashSet<BlockPos>();
        for(var cell:original) {
            if(cell.getTargetState().isAir()) solids.remove(cell.getPos());
            else solids.add(cell.getPos());
        }
        var columns=new HashMap<Long,Integer>();
        for(var p:solids) {
            long key=BlockPos.asLong(p.getX(),0,p.getZ());
            int dy=columns.computeIfAbsent(key,k->shifts.get(BuildingLandingPlanner.nearestSite(p,sites)));
            for(var next:List.of(p.east(),p.south())) {
                if(!solids.contains(next)) continue;
                long other=BlockPos.asLong(next.getX(),0,next.getZ());
                if(dy!=columns.computeIfAbsent(other,k->shifts.get(BuildingLandingPlanner.nearestSite(next,sites))))
                    return true;
            }
        }
        return false;
    }

    public static Result choose(FormaRequest req,List<Site> sites,List<PlannedBlock> blocks) {
        if(sites.size()<2 || sites.size()>32) return null;
        Bounds box=LlmPlanTerrainBounds.computePlannedBlockBounds(blocks);
        var grid=SitePlacement.grid(req,box);
        if(grid==null) return null;
        var g=req.getSiteContext().inner();
        int[] ids=BuildingLandingPlanner.landingGroups(sites);
        int gap=Integer.MAX_VALUE;
        Set<Integer> floors=new HashSet<>();
        long area=0;
        for(int i=0;i<sites.size();i++) {
            var b=sites.get(i).body();
            area+=(long)b.expand(4).width()*b.expand(4).depth();
            if(area>16384) return null;
            floors.add(b.minY());
            for(int j=0;j<i;j++) if(ids[i]!=ids[j])
                gap=Math.min(gap,BuildingLandingPlanner.horizontalGap(b,sites.get(j).body())-1);
        }

        // Include explicit air edits and overhangs in the exclusion mask, not empty space between wings.
        int width=box.width();
        BitSet mask=new BitSet(width*box.depth());
        Set<BlockPos> solid=new HashSet<>();
        for(var cell:blocks) {
            var p=cell.getPos();
            mask.set((p.getZ()-box.minZ())*width+p.getX()-box.minX());
            if(floors.contains(p.getY())) {
                if(cell.getTargetState().isAir()) solid.remove(p); else solid.add(p);
            }
        }
        var runs=new ArrayList<Run>();
        for(int i=mask.nextSetBit(0);i>=0;) {
            int end=Math.min(mask.nextClearBit(i),(i/width+1)*width);
            runs.add(new Run(box.minX()+i%width-grid.ox(),box.minZ()+i/width-grid.oz(),end-i));
            i=mask.nextSetBit(end);
        }
        var groups=new LinkedHashMap<Integer,List<Floor>>();
        for(int i=0;i<sites.size();i++) {
            var b=sites.get(i).body();
            var base=groups.computeIfAbsent(ids[i],k->new ArrayList<>());
            for(int x=b.minX();x<=b.maxX();x++) for(int z=b.minZ();z<=b.maxZ();z++)
                if(solid.remove(new BlockPos(x,b.minY(),z)))
                    base.add(new Floor(x-grid.ox(),z-grid.oz(),b.minY(),ids[i]));
        }
        if(groups.values().stream().anyMatch(List::isEmpty)) return null;
        // Precompute actual floor adjacency once, excluding open courtyards.
        var adjacency=new HashMap<Floor,Integer>();
        for(var base:groups.values()) {
            var occupied=new HashSet<>(base);
            for(var f:base) {
                int west=occupied.contains(new Floor(f.x-1,f.z,f.y,f.group))?1:0;
                int north=occupied.contains(new Floor(f.x,f.z-1,f.y,f.group))?2:0;
                adjacency.put(f,west|north);
            }
        }
        var limits=grid.limits();
        var min=limits.selectionMin!=null ? limits.selectionMin : limits.brushMin;
        var max=limits.selectionMax!=null ? limits.selectionMax : limits.brushMax;
        int[] lower=new int[sites.size()],upper=new int[sites.size()];
        Arrays.fill(lower,Integer.MIN_VALUE);
        Arrays.fill(upper,Integer.MAX_VALUE);
        if(min!=null) for(int i=0;i<sites.size();i++) {
            var b=sites.get(i).body();
            lower[ids[i]]=Math.max(lower[ids[i]],min.getY()-b.minY());
            upper[ids[i]]=Math.min(upper[ids[i]],max.getY()-b.maxY());
        }
        // Complete, single-level rectangles admit exact constant-time variance queries.
        // Keep per-cell extrema for height-constrained sites and irregular floors.
        Bounds[] rectangles=new Bounds[sites.size()];
        if(min==null) for(var base:groups.values()) {
            var first=base.getFirst();
            var b=sites.get(first.group).body();
            if(base.size()==(long)b.width()*b.depth() && base.stream().allMatch(f ->
                    f.y==b.minY() && f.x+grid.ox()>=b.minX() && f.x+grid.ox()<=b.maxX()
                    && f.z+grid.oz()>=b.minZ() && f.z+grid.oz()<=b.maxZ()))
                rectangles[first.group]=b;
        }
        var intent=com.formacraft.common.model.request.SiteIntent.from(req);
        var options=new ArrayList<Option>();
        int x0=box.minX()-grid.ox(),z0=box.minZ()-grid.oz();
        for(int dz=-12;dz<=12;dz++) {
            next: for(int dx=-12;dx<=12;dx++) {
                if(x0+dx<0 || z0+dz<0 || x0+dx+width>grid.cols() || z0+dz+box.depth()>grid.rows()) continue;
                for(var run:runs)
                    if(rect(grid.blocked(),run.x+dx,run.z+dz,run.length,1)!=0) continue next;
                long roughness=0;
                for(var base:groups.values()) {
                    var boxFloor=rectangles[base.getFirst().group];
                    if(boxFloor!=null) {
                        int x=boxFloor.minX()-grid.ox()+dx,z=boxFloor.minZ()-grid.oz()+dz;
                        int w=boxFloor.width(),h=boxFloor.depth();
                        long total=rect(grid.sum(),x,z,w,h);
                        // Adding a constant elevation offset cancels from the variance.
                        roughness+=rect(grid.square(),x,z,w,h)-total*total/base.size();
                        continue;
                    }
                    long sum=0,square=0;
                    int lo=Integer.MAX_VALUE,hi=Integer.MIN_VALUE;
                    for(var f:base) {
                        int y=grid.oy()+g.groundRelY()[f.z+dz][f.x+dx]-f.y;
                        sum+=y;
                        square+=(long)y*y;
                        lo=Math.min(lo,y);
                        hi=Math.max(hi,y);
                    }
                    int id=base.getFirst().group;
                    if(hi<lower[id] || lo>upper[id]) continue next;
                    roughness+=square-sum*sum/base.size();
                }
                var option=new Option(dx,dz,roughness,Math.abs(dx)+Math.abs(dz));
                options.add(option);
            }
        }
        options.sort(Comparator.comparingLong(Option::roughness).thenComparingInt(Option::distance));
        Result best=null;
        long score=Long.MAX_VALUE;
        int rectangularArea=0;
        for(var b:rectangles) if(b!=null) rectangularArea+=b.width()*b.depth();
        int detailed=0;
        SiteWindowIndex index=null;
        candidates: for(var option:options) {
            if(SitePlacement.lowerBound(option.roughness,option.distance,intent.lightTouch())>=score) continue candidates;
            if(option.roughness!=0 && ++detailed==8 && rectangularArea>=256 && options.size()>=16)
                index=SiteWindowIndex.create(g.groundRelY());
            int[] shifts=new int[sites.size()];
            int cut=0,fill=0,approaches=0,breaks=0,viewCost=intent.waterfront()?48:0;
            for(var base:groups.values()) {
                int group=base.getFirst().group;
                var rectangle=rectangles[group];
                if(rectangle!=null) {
                    int x=rectangle.minX()-grid.ox()+option.dx,z=rectangle.minZ()-grid.oz()+option.dz;
                    int w=rectangle.width(),h=rectangle.depth(),offset=grid.oy()-rectangle.minY();
                    // Zero total means each group's nonnegative variance is zero.
                    if(option.roughness==0) {
                        shifts[group]=offset+g.groundRelY()[z][x];
                        continue;
                    }
                    if(index!=null) {
                        var indexed=index.profile(x,z,w,h,offset);
                        int shift=indexed.elevation(32);
                        if(!indexed.withinLimits(shift,32,96)) continue candidates;
                        shifts[group]=shift;
                        var work=indexed.earthwork(shift);
                        cut+=work.cut();
                        fill+=work.fill();
                        if(breaks<12) breaks+=index.breaks(x,z,w,h);
                        continue;
                    }
                }
                var profile=new FoundationProfile();
                for(var f:base) profile.add(grid.oy()+g.groundRelY()[f.z+option.dz][f.x+option.dx]-f.y,false);
                int dy=profile.elevation(32);
                shifts[base.getFirst().group]=dy;
                for(var f:base) {
                    if(breaks<12) {
                        int maskBits=adjacency.get(f);
                        breaks+=SitePlacement.breakCost(g.groundRelY(),f.x+option.dx,f.z+option.dz,
                                (maskBits&1)!=0,(maskBits&2)!=0);
                    }
                    int delta=f.y+dy-grid.oy()-g.groundRelY()[f.z+option.dz][f.x+option.dx];
                    if(delta>96 || delta< -32) continue candidates;
                    if(delta>0) fill+=delta; else cut-=delta;
                }
            }
            for(int i=0;i<sites.size();i++) {
                var site=sites.get(i);
                var b=site.body();
                int y=b.minY()+shifts[ids[i]];
                if(min!=null && (y<min.getY() || b.maxY()+shifts[ids[i]]>max.getY())) continue candidates;
                if(viewCost>0) viewCost=Math.min(viewCost,
                        SitePlacement.view(g,grid,b,box,option.dx,option.dz,y).penalty());
                if(site.facing()==null) continue;
                int vx=switch(site.facing()) {case EAST->1;case WEST->-1;default->0;};
                int vz=switch(site.facing()) {case SOUTH->1;case NORTH->-1;default->0;};
                int x=(vx==0 ? b.minX()+b.width()/2 : vx>0 ? b.maxX() : b.minX());
                int z=(vz==0 ? b.minZ()+b.depth()/2 : vz>0 ? b.maxZ() : b.minZ());
                for(int step=1;step<=3;step++) {
                    x+=vx; z+=vz;
                    int c=x+option.dx-grid.ox(),r=z+option.dz-grid.oz();
                    if(c<0 || r<0 || c>=grid.cols() || r>=grid.rows() || grid.excluded()[r][c]) break;
                    if(x>=box.minX() && x<=box.maxX() && z>=box.minZ() && z<=box.maxZ()
                            && mask.get((z-box.minZ())*width+x-box.minX())) break;
                    int level=grid.oy()+g.groundRelY()[r][c];
                    char kind=g.surfaceClass()[r].charAt(c);
                    if(kind=='~' || Math.abs(level-y)>1) break;
                    if(kind=='R' || step==3) { approaches++; break; }
                    y=level;
                }
            }
            long cost=(intent.lightTouch()?3L:1L)*(2L*cut+fill)+2L*option.distance+6L*(sites.size()-approaches)+Math.min(12,breaks)+viewCost;
            if(cost>=score) continue;
            score=cost;
            var choice=new SitePlacement.Choice(option.dx,option.dz,sites.getFirst().body().minY()+shifts[ids[0]],
                    cut,fill,"分栋",options.size(),0,"",-1);
            best=new Result(choice,sites.size(),groups.size(),gap==Integer.MAX_VALUE ? -1 : gap,approaches);
        }
        return best;
    }
}
