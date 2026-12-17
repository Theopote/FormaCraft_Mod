package com.formacraft.server.terrain;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.llm.dto.GlobalConstraints.Facing;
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

/** Explicit multi-wing split level. All connector edits are made in the proposed plan only. */
public final class SplitLevelPlanner {
    private SplitLevelPlanner() {}
    private static String message(FormaRequest req) {
        var text=req.getUserMessage();
        if(text==null || text.isBlank()) text=req.getRequestText();
        return text==null ? "" : text.stripLeading();
    }

    public static boolean requested(FormaRequest req) {
        var text=message(req);
        return (text.startsWith("【山地错层】") || text.startsWith("【自动选址】【山地错层】"))
                && (req.getPromptMode()==null || req.getPromptMode().isBlank() || "BUILD".equalsIgnoreCase(req.getPromptMode()));
    }

    public static boolean auto(FormaRequest req) {
        var text=message(req);
        return requested(req) && (text.startsWith("【山地错层】【自动选址】")
                || text.startsWith("【自动选址】【山地错层】"));
    }

    public record Placement(int dx,int dz,int cut,int fill,int attempts,Plan plan,
                            List<Site> sites,boolean rotated,String slope) {}
    private record Layout(List<Site> sites,StreetRotation rotation,SitePlacement.Grid grid) {}
    private record Offset(int dx,int dz,int cut,int fill,long cost,Layout layout) {}

    private static Site clockwise(Site site,StreetRotation rotation) {
        var facing=site.facing();
        return new Site(rotation.bounds(site.body()),facing==null ? null : switch(facing) {
            case NORTH -> Facing.EAST;
            case EAST -> Facing.SOUTH;
            case SOUTH -> Facing.WEST;
            case WEST -> Facing.NORTH;
        });
    }

    // Fit y = ax + bz + c to surveyed cells under the actual wings, excluding
    // courtyards and gaps. The gradient points uphill, perpendicular to contours.
    private static String slope(FormaRequest req,SitePlacement.Grid grid,List<Site> sites) {
        var heights=req.getSiteContext().inner().groundRelY();
        double n=0,x=0,z=0,y=0,xx=0,zz=0,xz=0,xy=0,zy=0;
        for(var site:sites) {
            var b=site.body();
            for(int r=b.minZ()-grid.oz();r<=b.maxZ()-grid.oz();r++)
                for(int c=b.minX()-grid.ox();c<=b.maxX()-grid.ox();c++) {
                    int h=heights[r][c];
                    n++; x+=c; z+=r; y+=h;
                    xx+=c*c; zz+=r*r; xz+=c*r; xy+=c*h; zy+=r*h;
                }
        }
        xx-=x*x/n; zz-=z*z/n; xz-=x*z/n; xy-=x*y/n; zy-=z*y/n;
        double det=xx*zz-xz*xz;
        if(det<=0) return "坡向不明";
        double a=(xy*zz-zy*xz)/det,b=(zy*xx-xy*xz)/det;
        double grade=Math.hypot(a,b);
        if(grade<0.005) return "整体坡向不明显";
        int dir=Math.floorMod((int)Math.round(Math.atan2(b,a)*4/Math.PI),8);
        String uphill=List.of("东","东南","南","西南","西","西北","北","东北").get(dir);
        String contour=List.of("南北","东北—西南","东西","西北—东南").get(dir%4);
        // Three samples per wing, ordered along the dominant uphill axis.
        boolean eastWest=Math.abs(a)>=Math.abs(b);
        int sign=(eastWest?a:b)>0?1:-1;
        var profiles=new StringJoiner(" / ");
        for(var unit:sites) {
            var box=unit.body();
            int left=box.minX()-grid.ox(),right=box.maxX()-grid.ox();
            int top=box.minZ()-grid.oz(),bottom=box.maxZ()-grid.oz();
            int cx=(left+right)/2,cz=(top+bottom)/2;
            int first=grid.oy()+(eastWest?heights[cz][left]:heights[top][cx]);
            int last=grid.oy()+(eastWest?heights[cz][right]:heights[bottom][cx]);
            profiles.add((sign>0?first:last)+"→"+(grid.oy()+heights[cz][cx])+"→"+(sign>0?last:first));
        }
        String axis=eastWest?(sign>0?"西→东":"东→西"):(sign>0?"北→南":"南→北");
        return "向"+uphill+"升高，拟合坡度 "+Math.round(grade*100)+"%，等高线约"+contour
                +"向。各体量地面 Y（"+axis+"，两端及中点）"+profiles;
    }

    // Rank full rectangular floors from the survey. Only live landing can validate
    // the actual floor mask, shared walls, stair flights and indoor routes.
    public static Placement choose(FormaRequest req,List<PlannedBlock> cells,List<Site> sites,
                                   Ground ground,TerrainSupportPolicy policy) {
        if(!auto(req) || sites.size()<2 || sites.size()>4 || cells.isEmpty()) return null;
        var box=com.formacraft.common.network.LlmPlanTerrainBounds.computePlannedBlockBounds(cells);
        var options=new ArrayList<Offset>();
        collect(req,box,sites,null,options);
        var text=message(req);
        if(text.startsWith("【山地错层】【自动选址】【顺坡转向】")
                || text.startsWith("【自动选址】【山地错层】【顺坡转向】")) {
            var rotation=new StreetRotation(box.centerAtY(box.minY()),net.minecraft.util.BlockRotation.CLOCKWISE_90,
                    Facing.EAST);
            collect(req,rotation.bounds(box),sites.stream().map(u->clockwise(u,rotation)).toList(),rotation,options);
        }
        options.sort(Comparator.comparingLong(Offset::cost).thenComparingInt(o->Math.abs(o.dx)+Math.abs(o.dz)));
        Placement fallback=null;
        int attempts=0;
        for(var o:options) {
            if(attempts>=12 || (long)attempts*cells.size()>=200000) break;
            attempts++;
            var grid=o.layout.grid;
            var rotation=o.layout.rotation;
            var moved=o.layout.sites.stream().map(unit->{
                var b=unit.body();
                return new Site(new Bounds(b.minX()+o.dx,b.minY(),b.minZ()+o.dz,
                        b.maxX()+o.dx,b.maxY(),b.maxZ()+o.dz),unit.facing());
            }).toList();
            var blocks=cells.stream().map(cell->rotation==null ? cell : rotation.cell(cell))
                    .map(cell->new PlannedBlock(cell.getPos().add(o.dx,0,o.dz),
                    cell.getTargetState(),cell.getSource())).toList();
            var plan=prepare(blocks,moved,ground,policy,req);
            if(plan.landing.problem()!=null || plan.landing.blocks().stream().anyMatch(c->!grid.limits().allow(c.getPos())))
                continue;
            var choice=new Placement(o.dx,o.dz,o.cut,o.fill,attempts,plan,moved,rotation!=null,slope(req,grid,moved));
            if(plan.landing.deferredAccess()==0) return choice;
            if(fallback==null) fallback=choice;
        }
        return fallback==null ? null : new Placement(fallback.dx,fallback.dz,fallback.cut,fallback.fill,
                attempts,fallback.plan,fallback.sites,fallback.rotated,fallback.slope);
    }

    private static void collect(FormaRequest req,Bounds box,List<Site> sites,StreetRotation rotation,List<Offset> options) {
        var grid=SitePlacement.grid(req,box);
        if(grid==null) return;
        var layout=new Layout(sites,rotation,grid);
        var g=req.getSiteContext().inner();
        var intent=com.formacraft.common.model.request.SiteIntent.from(req);
        for(int dz=-12;dz<=12;dz++) {
            candidate: for(int dx=-12;dx<=12;dx++) {
                int cut=0,fill=0,breaks=0,viewCost=intent.waterfront()?48:0,lo=Integer.MAX_VALUE,hi=Integer.MIN_VALUE;
                for(var unit:sites) {
                    var b=unit.body();
                    int x=b.minX()+dx-grid.ox(),z=b.minZ()+dz-grid.oz();
                    if(x<0 || z<0 || x+b.width()>grid.cols() || z+b.depth()>grid.rows()
                            || SitePlacement.rect(grid.blocked(),x,z,b.width(),b.depth())!=0) continue candidate;
                    var profile=new FoundationProfile();
                    for(int r=z;r<z+b.depth();r++) for(int c=x;c<x+b.width();c++)
                        profile.add(grid.oy()+g.groundRelY()[r][c]-b.minY(),false);
                    int y=b.minY()+profile.elevation(32);
                    if(viewCost>0) viewCost=Math.min(viewCost,SitePlacement.view(g,grid,b,box,dx,dz,y).penalty());
                    lo=Math.min(lo,y);
                    hi=Math.max(hi,y);
                    if(!grid.limits().allow(new BlockPos(b.minX()+dx,y,b.minZ()+dz))
                            || !grid.limits().allow(new BlockPos(b.maxX()+dx,y+b.maxY()-b.minY(),b.maxZ()+dz)))
                        continue candidate;
                    for(int r=z;r<z+b.depth();r++) for(int c=x;c<x+b.width();c++) {
                        if(breaks<12) breaks+=SitePlacement.breakCost(g.groundRelY(),c,r,c>x,r>z);
                        int gap=y-grid.oy()-g.groundRelY()[r][c];
                        if(gap>96 || gap< -32) continue candidate;
                        if(gap>0) fill+=gap; else cut-=gap;
                    }
                }
                if(hi==lo || hi-lo>4*(sites.size()-1)) continue;
                int distance=Math.abs(dx)+Math.abs(dz);
                options.add(new Offset(dx,dz,cut,fill,(intent.lightTouch()?3L:1L)*(2L*cut+fill)+2L*distance+Math.min(12,breaks)+viewCost,layout));
            }
        }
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

    public record Plan(Result landing,Map<BlockPos,BlockState> required,int outdoorSteps,String approachType,String platformLabel,Set<BlockPos> clearance) {
        Plan(Result landing,Map<BlockPos,BlockState> required) { this(landing,required,-1,"","",Set.of()); }
        public boolean intact(List<PlannedBlock> blocks) {
            var actual=new HashMap<BlockPos,BlockState>();
            for(var cell:blocks) {
                if(required.containsKey(cell.getPos()) || clearance.contains(cell.getPos()))
                    actual.put(cell.getPos(),cell.getTargetState());
            }
            for(var p:clearance) {
                var state=actual.remove(p);
                if(state!=null && !state.isAir()) return false;
            }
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
        return prepare(cells,sites,ground,policy,null);
    }

    public static Plan prepare(List<PlannedBlock> cells,List<Site> sites,Ground ground,TerrainSupportPolicy policy,
                               FormaRequest req) {
        boolean porch=req!=null && requested(req) && (message(req).contains("【入口平台】") || message(req).contains("【转折台阶】") || message(req).contains("【入口前庭】"));
        if(porch && policy.access()) policy=new TerrainSupportPolicy(policy.mode(),false,policy.material(),
                policy.cutMode(),policy.clearAboveFoundation(),policy.rim());
        if(sites.size()<2 || sites.size()>4 || policy.access() || !policy.clearAboveFoundation())
            return fail("需要 2–4 个贴邻体量，且允许清场、不同时生成室外接地路线。");
        var ordered=new ArrayList<>(sites);
        ordered.sort(Comparator.comparingInt((Site u)->u.body().minX()).thenComparingInt(u->u.body().minZ()));
        var parts=new LinkedHashMap<Site,List<PlannedBlock>>();
        long area=0;
        for(var unit:ordered) {
            var b=unit.body();
            area+=(long)b.expand(4).width()*b.expand(4).depth();
            if(area>16384 || b.minY()!=ordered.getFirst().body().minY())
                return fail("体量需同一初始标高，且总占地不能超过落地预算。");
            for(var existing:parts.keySet())
                if(BuildingLandingPlanner.horizontalGap(existing.body(),b)==0) return fail("体量水平范围重叠。");
            parts.put(unit,new ArrayList<>());
        }
        outer: for(var cell:cells) {
            for(var entry:parts.entrySet()) if(inside(entry.getKey().body(),cell.getPos())) {
                entry.getValue().add(cell);
                continue outer;
            }
            return fail("存在跨出体量的构件，请采用无挑檐的独立屋顶。");
        }
        var fill=policy.material()==null?Blocks.COBBLESTONE.getDefaultState():policy.material();
        var blocks=new LinkedHashMap<BlockPos,PlannedBlock>();
        var shifts=new LinkedHashMap<Site,Integer>();
        int supports=0,steps=0;
        for(var unit:ordered) {
            var landed=BuildingLandingPlanner.prepareRigid(parts.get(unit),List.of(unit),ground,
                    TerrainStrategy.ADAPTIVE,false,fill,false,policy,ordered);
            if(landed.problem()!=null) return fail(landed.problem());
            shifts.put(unit,landed.dy());
            supports+=landed.supports();
            for(var cell:landed.blocks()) {
                if(!inside(unit.body(),cell.getPos())) return fail("跨界支撑可能与相邻体量冲突。");
                blocks.put(cell.getPos(),cell);
            }
            if(blocks.size()>cells.size()+200000) return fail("基础工程量超出预算。");
        }
        var connected=new LinkedHashSet<Site>();
        connected.add(ordered.getFirst());
        var required=new HashMap<BlockPos,BlockState>();
        var platforms=new HashMap<Site,BlockPos>();
        while(connected.size()<ordered.size()) {
            Site added=null;
            search: for(var a:connected) for(var b:ordered) {
                if(connected.contains(b)) continue;
                var low=shifts.get(a)<=shifts.get(b)?a:b;
                var high=low==a?b:a;
                int rise=shifts.get(high)-shifts.get(low);
                if(rise>4 || rise==0 && sites.size()==2) continue;
                if(!join(low,high,rise,low.body().minY()+shifts.get(low),blocks,required,platforms)) continue;
                steps+=rise;
                added=b;
                break search;
            }
            if(added==null) return fail("无法连通全部体量。请检查共边、落差（每段最多 4 格）、平台和净空。");
            connected.add(added);
        }
        if(steps==0) return fail("地形没有形成高差，请使用普通建造。");
        Approach route=porch ? porch(req,ordered,platforms,blocks,required,ground,fill) : null;
        int outdoorSteps=route==null?-1:route.steps;
        required.forEach((p,state)->{
            if(blocks.get(p).getTargetState()!=state)
                blocks.put(p,new PlannedBlock(p,state,GeometrySource.generated("split_level")));
        });
        return new Plan(new Result(List.copyOf(blocks.values()),0,null,supports,steps,Map.copyOf(shifts),porch && outdoorSteps<0?1:0),
                Map.copyOf(required),outdoorSteps,route==null?"":route.type,route==null?"":route.deck.label,
                route==null?Set.of():Set.copyOf(route.clearance));
    }

    // One shared entrance for the connected wings. Stage each attempt locally:
    // an obstructed or unsurveyed run must never leave a partial platform.
    private enum Deck {
        PORCH(1,2,0,"入口平台 3×2"), FLAT(2,5,0,"平层前庭 5×5"), STEPPED(2,5,1,"阶梯前庭 5×5");
        final int radius,depth,drop;
        final String label;
        Deck(int radius,int depth,int drop,String label) {
            this.radius=radius; this.depth=depth; this.drop=drop; this.label=label;
        }
    }
    private record Approach(int steps,String type,Map<BlockPos,BlockState> edits,Set<BlockPos> clearance,Deck deck) {}

    private static Approach porch(FormaRequest req,List<Site> sites,Map<Site,BlockPos> platforms,
                             Map<BlockPos,PlannedBlock> blocks,Map<BlockPos,BlockState> required,
                             Ground ground,BlockState fill) {
        var grid=SitePlacement.grid(req,sites.getFirst().body());
        if(grid==null) return null;
        var sorted=new ArrayList<>(sites);
        sorted.sort(Comparator.comparingInt(u->platforms.get(u).getY()));
        int openings=0;
        for(var site:sorted) {
            var b=site.body();
            var faces=new LinkedHashSet<Direction>();
            if(site.facing()!=null) faces.add(Direction.valueOf(site.facing().name()));
            faces.addAll(List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST));
            for(var out:faces) {
                boolean alongX=out.getOffsetZ()!=0;
                int first=(alongX?b.minX():b.minZ())+1,last=(alongX?b.maxX():b.maxZ())-1;
                for(int v=first;v<=last;v++) {
                    var door=new BlockPos(alongX?v:out==Direction.EAST?b.maxX():b.minX(),
                            platforms.get(site).getY(),alongX?out==Direction.SOUTH?b.maxZ():b.minZ():v);
                    var link=new HashMap<BlockPos,BlockState>();
                    for(int h=0;h<=2;h++) {
                        var p=door.up(h);
                        var cell=blocks.get(p);
                        if(cell==null || required.containsKey(p) || !BuildConstraintContext.allow(p)) break;
                        var state=cell.getTargetState();
                        if(h==0 ? !state.isOpaqueFullCube() : !state.isAir() && !(state.getBlock() instanceof DoorBlock)) break;
                        link.put(p,state);
                    }
                    if(link.size()!=3) continue;
                    if(++openings>32) return null;
                    var route=approach(door,out,sites,grid,ground,fill,message(req));
                    if(route==null || !corridor(b,platforms.get(site),door.offset(out,-1),blocks,required,link)) continue;
                    route.edits.forEach((p,state)->blocks.put(p,new PlannedBlock(p,state,GeometrySource.generated("split_porch"))));
                    required.putAll(link);
                    required.putAll(route.edits);
                    return route;
                }
            }
        }
        return null;
    }

    private static Approach approach(BlockPos door,Direction out,List<Site> sites,SitePlacement.Grid grid,
                                     Ground ground,BlockState fill,String request) {
        boolean yard=request.contains("【入口前庭】");
        boolean turns=yard || request.contains("【转折台阶】");
        if(yard) {
            var flat=layout(door,out,sites,grid,ground,fill,turns,Deck.FLAT);
            var stepped=layout(door,out,sites,grid,ground,fill,turns,Deck.STEPPED);
            if(stepped!=null && (flat==null || stepped.edits.size()<flat.edits.size())) return stepped;
            if(flat!=null) return flat;
        }
        return layout(door,out,sites,grid,ground,fill,turns,Deck.PORCH);
    }

    private static Approach layout(BlockPos door,Direction out,List<Site> sites,SitePlacement.Grid grid,
                                   Ground ground,BlockState fill,boolean turns,Deck deck) {
        var platform=new LinkedHashMap<BlockPos,BlockState>();
        var clear=new HashSet<BlockPos>();
        for(int depth=1;depth<=deck.depth;depth++) for(int lateral=-deck.radius;lateral<=deck.radius;lateral++) {
            // Two flat rows on either side of the broad central stair.
            var p=door.offset(out,depth).offset(out.rotateYClockwise(),lateral).down(depth>3?deck.drop:0);
            var stair=deck.drop>0 && depth==3 ? out : null;
            if(column(p,stair,sites,grid,ground,platform,clear,fill)!=Column.BUILT) return null;
            // Avoid creating a large solid podium over a cliff.
            if(deck!=Deck.PORCH && platform.containsKey(p.down(3))) return null;
        }
        var edge=door.offset(out,deck.depth).down(deck.drop);
        var straight=flight(edge,out,deck.drop,"直跑",sites,grid,ground,platform,clear,fill,deck);
        if(straight!=null || !turns) return straight;

        // Keep the first flight straight. Each lateral trial gets a private
        // copy of the prefix, so rejected turns cannot leak into the preview.
        Approach best=null;
        for(int n=1;n+deck.drop<6;n++) {
            var tread=edge.offset(out,n).down(n-1);
            if(column(tread,out,sites,grid,ground,platform,clear,fill)!=Column.BUILT) break;
            var corner=tread.offset(out).down();
            var prefix=new LinkedHashMap<>(platform);
            var space=new HashSet<>(clear);
            if(column(corner,null,sites,grid,ground,prefix,space,fill)!=Column.BUILT) break;
            for(var side:List.of(out.rotateYCounterclockwise(),out.rotateYClockwise())) {
                var route=flight(corner,side,n+deck.drop,side==out.rotateYClockwise()?"右转":"左转",
                        sites,grid,ground,prefix,space,fill,deck);
                if(route!=null && route.steps>n+deck.drop && (best==null || route.edits.size()<best.edits.size())) best=route;
            }
        }
        if(best!=null) return best;
        // A blocked first tread can still be bypassed directly from the porch.
        for(var side:List.of(out.rotateYCounterclockwise(),out.rotateYClockwise())) {
            var route=flight(edge.offset(side,deck.radius),side,deck.drop,side==out.rotateYClockwise()?"平台右侧":"平台左侧",
                    sites,grid,ground,platform,clear,fill,deck);
            if(route!=null && (best==null || route.edits.size()<best.edits.size())) best=route;
        }
        return best;
    }

    private static Approach flight(BlockPos start,Direction down,int previous,String type,List<Site> sites,
                                   SitePlacement.Grid grid,Ground ground,Map<BlockPos,BlockState> prefix,
                                   Set<BlockPos> space,BlockState fill,Deck deck) {
        var edits=new LinkedHashMap<>(prefix);
        var clear=new HashSet<>(space);
        for(int i=0;i<=6-previous;i++) {
            var p=start.offset(down,i+1).down(i);
            var result=column(p,down,sites,grid,ground,edits,clear,fill);
            if(result==Column.BLOCKED) return null;
            if(result==Column.GROUND) return new Approach(previous+i,type,edits,clear,deck);
        }
        return null;
    }

    private enum Column { BLOCKED, GROUND, BUILT }

    private static Column column(BlockPos p,Direction down,List<Site> sites,SitePlacement.Grid grid,
                                 Ground ground,Map<BlockPos,BlockState> edits,Set<BlockPos> clear,BlockState fill) {
        int x=p.getX(),z=p.getZ(),c=x-grid.ox(),r=z-grid.oz();
        if(c<0 || r<0 || c>=grid.cols() || r>=grid.rows()
                || SitePlacement.rect(grid.blocked(),c,r,1,1)!=0) return Column.BLOCKED;
        for(var unit:sites) if(inside(unit.body(),p)) return Column.BLOCKED;
        int base=ground.surfaceY(x,z);
        if(base<=ground.bottomY() || ground.placementY(x,z)!=base
                || !ground.bearing(new BlockPos(x,base-1,z)) || base>p.getY()+1 || p.getY()-base>6) return Column.BLOCKED;
        for(int y=base;y<=p.getY()+2;y++) {
            var cell=new BlockPos(x,y,z);
            if(!grid.limits().allow(cell) || !ground.state(cell).isAir()) return Column.BLOCKED;
        }
        clear.add(p.up()); clear.add(p.up(2));
        if(base==p.getY()+1) return Column.GROUND;
        for(int y=base;y<p.getY();y++) edits.put(new BlockPos(x,y,z),fill);
        edits.put(p,down==null?Blocks.STONE_BRICKS.getDefaultState():
                Blocks.STONE_BRICK_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING,down.getOpposite()));
        return Column.BUILT;
    }

    private static boolean join(Site lower,Site upper,int rise,int floor,Map<BlockPos,PlannedBlock> blocks,
                                Map<BlockPos,BlockState> required,Map<Site,BlockPos> platforms) {
        var low=lower.body(); var high=upper.body();
        var direction=contact(low,high);
        if(direction==null || low.maxY()-low.minY()<rise+3 || high.maxY()-high.minY()<3) return false;
        boolean eastWest=direction.getOffsetX()!=0;
        int start=Math.max(eastWest?low.minZ():low.minX(),eastWest?high.minZ():high.minX())+1;
        int end=Math.min(eastWest?low.maxZ():low.maxX(),eastWest?high.maxZ():high.maxX())-1;
        for(int n=0;n<=Math.min(end-start,31);n++) {
            int along=start+(end-start)/2+(n%2==0?-n/2:(n+1)/2);
            var wall=new BlockPos(eastWest?(direction==Direction.EAST?low.maxX():low.minX()):along,
                    floor,eastWest?along:(direction==Direction.SOUTH?low.maxZ():low.minZ()));
            var link=connector(blocks,wall,direction,rise,low,high);
            if(link==null || link.entrySet().stream().anyMatch(e->required.containsKey(e.getKey())
                    && required.get(e.getKey())!=e.getValue())) continue;
            var bottom=wall.offset(direction,-Math.max(1,rise));
            var top=wall.offset(direction,2).up(rise);
            if(!corridor(low,platforms.get(lower),bottom,blocks,required,link)
                    || !corridor(high,platforms.get(upper),top,blocks,required,link)) continue;
            required.putAll(link);
            platforms.putIfAbsent(lower,bottom);
            platforms.putIfAbsent(upper,top);
            return true;
        }
        return false;
    }

    /** Reserve a real walkable route, never excavate interior partitions. */
    private static boolean corridor(Bounds b,BlockPos start,BlockPos goal,Map<BlockPos,PlannedBlock> blocks,
                                    Map<BlockPos,BlockState> required,Map<BlockPos,BlockState> link) {
        if(start==null) return true;
        var queue=new ArrayDeque<BlockPos>();
        var parent=new HashMap<BlockPos,BlockPos>();
        queue.add(start); parent.put(start,start);
        while(!queue.isEmpty() && parent.size()<=4096) {
            var p=queue.remove();
            if(p.equals(goal)) {
                for(var q=p;!q.equals(start);q=parent.get(q))
                    for(int y=0;y<=2;y++) link.putIfAbsent(q.up(y),required.getOrDefault(q.up(y),blocks.get(q.up(y)).getTargetState()));
                return true;
            }
            neighbor: for(var q:List.of(p.north(),p.south(),p.east(),p.west())) {
                if(parent.containsKey(q) || !inside(b,q)) continue;
                for(int y=0;y<=2;y++) {
                    var at=q.up(y);
                    if(!blocks.containsKey(at) || !BuildConstraintContext.allow(at)) continue neighbor;
                    var state=link.getOrDefault(at,required.getOrDefault(at,blocks.get(at).getTargetState()));
                    if(y==0 ? !state.isOpaqueFullCube() : !state.isAir()) continue neighbor;
                }
                parent.put(q,p);
                queue.add(q);
            }
        }
        return false;
    }

    private static Map<BlockPos,BlockState> connector(Map<BlockPos,PlannedBlock> blocks,BlockPos wall,
                                                      Direction up,int rise,Bounds low,Bounds high) {
        var required=new HashMap<BlockPos,BlockState>();
        for(int k=-Math.max(1,rise);k<=2;k++) {
            var base=wall.offset(up,k).up(k>0?rise:0);
            if(!inside(k>0?high:low,base)) return null;
            boolean seam=k==0 || k==1;
            int height=k<=0?Math.max(0,rise+k):0;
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
