package com.formacraft.server.terrain;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.model.request.SiteMode;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.server.build.BuildConstraintContext;
import java.util.*;

/** Opt-in horizontal search on server samples only. Coordinates in the result are world coordinates. */
public final class SitePlacement {
    private SitePlacement() {}
    public record Choice(int dx, int dz, int y, int cut, int fill, String access, int count,
                         int roadDistance, String waterSide, int clearance) {}
    private record Candidate(int x, int z, int distance, long variance) {}

    public static boolean rotationRequested(FormaRequest req) { return SiteMode.of(req)==SiteMode.STREET; }
    public static boolean requested(FormaRequest req) { return SiteMode.of(req)!=SiteMode.NORMAL; }

    static long rect(long[][] a,int x,int z,int w,int h) {
        return a[z+h][x+w]-a[z][x+w]-a[z+h][x]+a[z][x];
    }

    record Grid(int ox,int oy,int oz,int rows,int cols,boolean[][] excluded,
                long[][] blocked,long[][] sum,long[][] square,com.formacraft.server.build.BuildConstraints limits) {}

    static Grid grid(FormaRequest req, Bounds box) {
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
        var excluded=new boolean[rows][cols];
        var blocked=new long[rows+1][cols+1];
        var sum=new long[rows+1][cols+1];
        var square=new long[rows+1][cols+1];
        var limits=BuildConstraintContext.withRequest(req,BuildConstraintContext::current);
        var min=limits.selectionMin!=null ? limits.selectionMin : limits.brushMin;
        var max=limits.selectionMax!=null ? limits.selectionMax : limits.brushMax;
        for (int z=0;z<rows;z++) for(int x=0;x<cols;x++) {
            int wx=ox+x,wz=oz+z;
            boolean valid=".R~".indexOf(g.surfaceClass()[z].charAt(x))>=0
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
            excluded[z][x]=!valid;
            valid=valid && g.surfaceClass()[z].charAt(x)=='.';
            long y=valid ? g.groundRelY()[z][x] : 0;
            blocked[z+1][x+1]=blocked[z+1][x]+blocked[z][x+1]-blocked[z][x]+(valid?0:1);
            sum[z+1][x+1]=sum[z+1][x]+sum[z][x+1]-sum[z][x]+y;
            square[z+1][x+1]=square[z+1][x]+square[z][x+1]-square[z][x]+y*y;
        }
        return new Grid(ox,oy,oz,rows,cols,excluded,blocked,sum,square,limits);
    }

    // For any integer landing height, squared L1 earthwork dominates the sum
    // of squared deviations from the mean (also when each group rounds up).
    // Cut weighting and approach penalties can only increase the final cost.
    static long lowerBound(long squaredDeviation,int distance,boolean lightTouch) {
        return (lightTouch?3L:1L)*(long)Math.sqrt(squaredDeviation)+2L*distance;
    }

    // Nonnegative costs keep the earthwork lower bound valid. Only compare
    // neighbours that belong to the same rigid floor, never across a split.
    static int breakCost(Integer[][] heights,int x,int z,boolean left,boolean north) {
        int y=heights[z][x];
        return (left && Math.abs(y-heights[z][x-1])>=2 ? 2 : 0)
                +(north && Math.abs(y-heights[z-1][x])>=2 ? 2 : 0);
    }

    record View(int penalty,String side,int distance,boolean visible) {}

    // Same visibility test as the planning summary, now at the candidate's
    // estimated floor. Only outward faces on the compound envelope qualify.
    static View view(com.formacraft.common.model.request.SiteContext.Grid g, Grid grid,
                     Bounds b,Bounds envelope,int dx,int dz,int floor) {
        View best=new View(48,"",0,false);
        for(int face=0;face<4;face++) {
            int vx=face==1?1:face==3?-1:0, vz=face==0?-1:face==2?1:0;
            int x=(vx>0?b.maxX():b.minX()), z=(vz>0?b.maxZ():b.minZ());
            if(vx!=0 && x!=(vx>0?envelope.maxX():envelope.minX())
                    || vz!=0 && z!=(vz>0?envelope.maxZ():envelope.minZ())) continue;
            x+=dx-grid.ox; z+=dz-grid.oz;
            int span=vx==0?b.width():b.depth();
            int first=0,second=0,visibleRun=0;
            for(int k=0;k<span;k++) {
                int shore=0;
                boolean visible=false;
                double horizon=Double.NEGATIVE_INFINITY;
                for(int n=1;n<=12;n++) {
                    int c=x+(vx==0?k:n*vx), r=z+(vz==0?k:n*vz);
                    if(c<0 || r<0 || c>=grid.cols || r>=grid.rows || grid.excluded[r][c]
                            || g.obstacleTopRelY().containsKey(r*grid.cols+c)) break;
                    int rise=grid.oy+g.groundRelY()[r][c]-floor-2;
                    boolean water=g.surfaceClass()[r].charAt(c)=='~';
                    if(!water && shore>0) break;
                    if(water) {
                        if(shore==0) shore=n;
                        if(rise<=0 && (double)rise/n>horizon) {
                            visible=true;
                            break;
                        }
                    }
                    if(rise>=0) break;
                    horizon=Math.max(horizon,rise/(n+0.5));
                }
                visibleRun=visible?visibleRun+1:0;
                if(first>0 && second>0 && shore>0) {
                    // Score the nearest bank separately from the line of sight.
                    // A hidden stream must not pull a building onto the last dry cell.
                    int distance=Math.min(first,Math.min(second,shore));
                    int penalty=4*Math.abs(distance-3)+(visibleRun>=3?0:6);
                    if(penalty<best.penalty)
                        best=new View(penalty,List.of("北","东","南","西").get(face),distance,visibleRun>=3);
                }
                first=second;
                second=shore;
            }
        }
        return best;
    }

    public static Choice choose(FormaRequest req, Bounds box, int floor) {
        var grid=grid(req,box);
        if(grid==null) return null;
        var site=req.getSiteContext();
        var g=site.inner();
        int w=box.width(),h=box.depth(),rows=grid.rows,cols=grid.cols,ox=grid.ox,oy=grid.oy,oz=grid.oz;
        var blocked=grid.blocked;
        var excluded=grid.excluded;
        var limits=grid.limits;
        var min=limits.selectionMin!=null ? limits.selectionMin : limits.brushMin;
        var max=limits.selectionMax!=null ? limits.selectionMax : limits.brushMax;
        var sum=grid.sum;
        var square=grid.square;
        var intent=com.formacraft.common.model.request.SiteIntent.from(req);
        var order=Comparator.comparingLong(Candidate::variance).thenComparingInt(Candidate::distance)
                .thenComparingInt(Candidate::x).thenComparingInt(Candidate::z);
        var candidates=new ArrayList<Candidate>();
        int count=0;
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
            count++;
            candidates.add(c);
        }
        candidates.sort(order);
        Choice best=null;
        long score=Long.MAX_VALUE;
        SiteWindowIndex index=null;
        int detailed=0;
        for(var c:candidates) {
            if(lowerBound(c.variance/(w*h),c.distance,intent.lightTouch())>=score) continue;
            int dy,cut=0,fill=0,breaks=0;
            if (c.variance==0) {
                dy=oy+g.groundRelY()[c.z][c.x]-floor;
            } else {
                // Avoid indexing when pruning leaves only a few windows.
                if (++detailed==8 && w*h>=256 && candidates.size()>=16)
                    index=SiteWindowIndex.create(g.groundRelY());
                FoundationProfile profile;
                if (index!=null) {
                    profile=index.profile(c.x,c.z,w,h,oy-floor);
                    breaks=index.breaks(c.x,c.z,w,h);
                } else {
                    profile=new FoundationProfile();
                    for(int z=c.z;z<c.z+h;z++) for(int x=c.x;x<c.x+w;x++) {
                        profile.add(oy+g.groundRelY()[z][x]-floor,false);
                        if(breaks<12) breaks+=breakCost(g.groundRelY(),x,z,x>c.x,z>c.z);
                    }
                }
                dy=profile.elevation(32);
                var work=profile.earthwork(dy);
                cut=work.cut();
                fill=work.fill();
            }
            int y=floor+dy;
            if(min!=null && (box.minY()+dy<min.getY() || box.maxY()+dy>max.getY())) continue;
            long cost=(intent.lightTouch()?3L:1L)*(2L*cut+fill)+2L*c.distance+Math.min(12,breaks);
            if(cost>=score) continue;
            var view=intent.waterfront()?view(g,grid,box,box,ox+c.x-box.minX(),oz+c.z-box.minZ(),y):null;
            if(view!=null) cost+=view.penalty;
            if(cost>=score) continue;
            int cx=c.x+w/2,cz=c.z+h/2,bestAccess=Integer.MAX_VALUE;
            String access="未确定";
            int road=0, water=13, clearance=Integer.MAX_VALUE;
            String shore="未见";
            for(var b:site.structures()) {
                int left=g.minX()+c.x, north=g.minZ()+c.z;
                int gapX=Math.max(0,Math.max(b[0]-left-w,left-b[3]-1));
                int gapZ=Math.max(0,Math.max(b[2]-north-h,north-b[5]-1));
                clearance=Math.min(clearance,Math.max(gapX,gapZ));
            }
            for(int[] edge:new int[][]{{cx,c.z-1,0,-1},{c.x+w,cz,1,0},{cx,c.z+h,0,1},{c.x-1,cz,-1,0}}) {
                int previous=y,steps=0,effort=0,street=0;
                String side=edge[2]==1 ? "东" : edge[2]==-1 ? "西" : edge[3]==1 ? "南" : "北";
                for(int i=0;i<12;i++) {
                    int x=edge[0]+i*edge[2],z=edge[1]+i*edge[3];
                    if(x<0||z<0||x>=cols||z>=rows||excluded[z][x]) break;
                    char kind=g.surfaceClass()[z].charAt(x);
                    if(kind=='~') {
                        if(i+1<water) {water=i+1;shore=side+" "+water+" 格";}
                        break;
                    }
                    int level=oy+g.groundRelY()[z][x];
                    int rise=Math.abs(level-previous);
                    if(rise>1) break;
                    if(kind=='R') {
                        if(streetStrip(g,excluded,x,z,edge[3],edge[2])) street=i+1;
                        break;
                    }
                    if(i<3) { steps++; effort+=rise; }
                    previous=level;
                }
                int rank=street>0 ? street-20 : 4*(3-steps)+effort;
                if((steps>0 || street>0) && rank<bestAccess) {
                    bestAccess=rank;
                    access=side;
                    road=street;
                }
            }
            if(rotationRequested(req)) cost+=road==0?24:Math.abs(road-3);
            if(cost>=score) continue;
            score=cost;
            if(view!=null && view.distance>0) shore=view.side+" "+view.distance+" 格"+(view.visible?"（估计可见）":"（视线未确认）");
            best=new Choice(ox+c.x-box.minX(),oz+c.z-box.minZ(),y,cut,fill,access,count,road,shore,
                    clearance==Integer.MAX_VALUE ? -1 : clearance);
        }
        return best;
    }

    private static boolean streetStrip(com.formacraft.common.model.request.SiteContext.Grid g,
                                       boolean[][] excluded,int x,int z,int dx,int dz) {
        for(int k=-2;k<=2;k++) {
            int i=z+k*dz,j=x+k*dx;
            if(i<0 || j<0 || i>=excluded.length || j>=excluded[i].length || excluded[i][j]
                    || g.surfaceClass()[i].charAt(j)!='R'
                    || Math.abs(g.groundRelY()[i][j]-g.groundRelY()[z][x])>1) return false;
        }
        // Demand an observed far edge. A broad paved plaza is not a street.
        for(int k=1;k<=7;k++) {
            int i=z+k*dx,j=x+k*dz;
            if(i<0 || j<0 || i>=excluded.length || j>=excluded[i].length) return false;
            char code=g.surfaceClass()[i].charAt(j);
            if(code!='R') return code!='?' && code!='-';
        }
        return false;
    }
}
