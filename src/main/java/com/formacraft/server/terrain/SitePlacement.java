package com.formacraft.server.terrain;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.server.build.BuildConstraintContext;
import java.util.*;

/** Opt-in horizontal search on server samples only. Coordinates in the result are world coordinates. */
public final class SitePlacement {
    private SitePlacement() {}
    public record Choice(int dx, int dz, int y, int cut, int fill, String access, int count) {}
    private record Candidate(int x, int z, int distance, long variance) {}

    public static boolean requested(FormaRequest req) {
        String text=req.getUserMessage();
        if (text==null || text.isBlank()) text=req.getRequestText();
        return text!=null && text.stripLeading().startsWith("【自动选址】")
                && (req.getPromptMode()==null || req.getPromptMode().isBlank() || "BUILD".equalsIgnoreCase(req.getPromptMode()));
    }

    private static long rect(long[][] a,int x,int z,int w,int h) {
        return a[z+h][x+w]-a[z][x+w]-a[z+h][x]+a[z][x];
    }

    public static Choice choose(FormaRequest req, Bounds box, int floor) {
        var site=req.getSiteContext();
        if (site==null || box==null || site.inner().step()!=1 || site.inner().coverage()<.8
                || req.getFixedBaseY()!=null || req.getOutline()!=null
                || req.getPathNodes()!=null && !req.getPathNodes().isEmpty()
                || req.getSymmetryAxisA()!=null || req.getSymmetryAxisB()!=null
                || site.warnings().contains("STRUCTURES_TRUNCATED")) return null;
        var g=site.inner();
        int w=box.width(), h=box.depth(), rows=g.surfaceClass().length, cols=g.surfaceClass()[0].length();
        if (w>cols || h>rows) return null;
        int ox=site.origin()[0]+g.minX(), oz=site.origin()[2]+g.minZ(), oy=site.origin()[1];
        var blocked=new long[rows+1][cols+1];
        var sum=new long[rows+1][cols+1];
        var square=new long[rows+1][cols+1];
        var limits=BuildConstraintContext.withRequest(req,BuildConstraintContext::current);
        var min=limits.selectionMin!=null ? limits.selectionMin : limits.brushMin;
        var max=limits.selectionMax!=null ? limits.selectionMax : limits.brushMax;
        for (int z=0;z<rows;z++) for(int x=0;x<cols;x++) {
            int wx=ox+x,wz=oz+z;
            boolean valid=g.surfaceClass()[z].charAt(x)=='.'
                    && (min==null || wx>=min.getX() && wz>=min.getZ() && wx<=max.getX() && wz<=max.getZ());
            if (valid) for (var b:site.structures()) {
                int rx=x+g.minX(),rz=z+g.minZ();
                if (rx>=b[0] && rx<=b[3] && rz>=b[2] && rz<=b[5]) { valid=false; break; }
            }
            if (valid) for (var zone:limits.protectedZones) {
                if (zone==null || zone.min()==null || zone.max()==null) continue;
                var a=zone.min(); var b=zone.max();
                if (wx>=Math.min(a.getX(),b.getX()) && wx<=Math.max(a.getX(),b.getX())
                        && wz>=Math.min(a.getZ(),b.getZ()) && wz<=Math.max(a.getZ(),b.getZ())) { valid=false; break; }
            }
            long y=valid ? g.groundRelY()[z][x] : 0;
            blocked[z+1][x+1]=blocked[z+1][x]+blocked[z][x+1]-blocked[z][x]+(valid?0:1);
            sum[z+1][x+1]=sum[z+1][x]+sum[z][x+1]-sum[z][x]+y;
            square[z+1][x+1]=square[z+1][x]+square[z][x+1]-square[z][x]+y*y;
        }
        var order=Comparator.comparingLong(Candidate::variance).thenComparingInt(Candidate::distance)
                .thenComparingInt(Candidate::x).thenComparingInt(Candidate::z);
        var shortlist=new TreeSet<>(order);
        int count=0;
        Candidate original=null;
        for(int z=0;z<=rows-h;z++) for(int x=0;x<=cols-w;x++) {
            int dx=ox+x-box.minX(),dz=oz+z-box.minZ();
            if (Math.abs(dx)>12 || Math.abs(dz)>12 || rect(blocked,x,z,w,h)!=0) continue;
            long total=rect(sum,x,z,w,h);
            long variance=rect(square,x,z,w,h)*w*h-total*total;
            // Flat windows have a known landing height. Exclude impossible heights before ranking.
            if(variance==0 && min!=null) {
                int dy=oy+g.groundRelY()[z][x]-floor;
                if(box.minY()+dy<min.getY() || box.maxY()+dy>max.getY()) continue;
            }
            var c=new Candidate(x,z,Math.abs(dx)+Math.abs(dz),variance);
            if(c.distance==0) original=c;
            count++;
            shortlist.add(c);
            if(shortlist.size()>12) shortlist.pollLast();
        }
        if(original!=null) shortlist.add(original);
        Choice best=null;
        long score=Long.MAX_VALUE;
        for(var c:shortlist) {
            var profile=new FoundationProfile();
            for(int z=c.z;z<c.z+h;z++) for(int x=c.x;x<c.x+w;x++)
                profile.add(oy+g.groundRelY()[z][x]-floor,false);
            int dy=profile.elevation(32), y=floor+dy;
            if(min!=null && (box.minY()+dy<min.getY() || box.maxY()+dy>max.getY())) continue;
            int cut=0,fill=0;
            for(int z=c.z;z<c.z+h;z++) for(int x=c.x;x<c.x+w;x++) {
                int gap=y-oy-g.groundRelY()[z][x];
                if(gap>0) fill+=gap; else cut-=gap;
            }
            long cost=2L*cut+fill+2L*c.distance;
            if(cost>=score) continue;
            score=cost;
            int cx=c.x+w/2,cz=c.z+h/2,bestAccess=Integer.MAX_VALUE;
            String access="未确定";
            // Evaluate a short dry approach, not just one point directly outside the wall.
            for(int[] edge:new int[][]{{cx,c.z-1,0,-1},{c.x+w,cz,1,0},{cx,c.z+h,0,1},{c.x-1,cz,-1,0}}) {
                int previous=y,steps=0,effort=0;
                for(int i=0;i<3;i++) {
                    int x=edge[0]+i*edge[2],z=edge[1]+i*edge[3];
                    if(x<0||z<0||x>=cols||z>=rows||rect(blocked,x,z,1,1)!=0) break;
                    int level=oy+g.groundRelY()[z][x];
                    int rise=Math.abs(level-previous);
                    if(rise>1) break;
                    steps++;
                    effort+=rise;
                    previous=level;
                }
                int rank=4*(3-steps)+effort;
                if(steps>0 && rank<bestAccess) {
                    bestAccess=rank;
                    access=edge[2]==1 ? "东" : edge[2]==-1 ? "西" : edge[3]==1 ? "南" : "北";
                }
            }
            best=new Choice(ox+c.x-box.minX(),oz+c.z-box.minZ(),y,cut,fill,access,count);
        }
        return best;
    }
}
