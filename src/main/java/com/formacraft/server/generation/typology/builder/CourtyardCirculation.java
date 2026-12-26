package com.formacraft.server.generation.typology.builder;

import java.util.*;

/** Bounded, read-only walking graph on the courtyard ground and its two plinth courses. */
final class CourtyardCirculation {
    record Point(int x,int y,int z) {
        Point move(int dx,int dy,int dz) { return new Point(x+dx,y+dy,z+dz); }
    }
    record Surface(int dx,int dz) {}
    private static final Surface FLAT=new Surface(0,0);
    private static final int[][] MOVES={{1,0},{-1,0},{0,1},{0,-1}};
    private final int width,depth;
    private final Set<Point> solids=new HashSet<>(), clearedGround=new HashSet<>();
    private final Map<Point,Surface> floors=new HashMap<>();
    private final Map<String,List<Point>> destinations=new LinkedHashMap<>();

    CourtyardCirculation(int width,int depth) {
        this.width=width;
        this.depth=depth;
    }

    void destination(String name,Point first,Point second) {
        destinations.put(name,List.of(first,second));
    }

    void write(Point p,boolean air,boolean supports,int uphillX,int uphillZ) {
        if(p.y<0 || p.y>4) return;
        if(air) solids.remove(p);
        else solids.add(p);
        if(p.y==0) {
            if(air) clearedGround.add(p);
            else clearedGround.remove(p);
        }
        if(p.y>2) return;
        if(!air && supports) floors.put(p,uphillX==0 && uphillZ==0?FLAT:new Surface(uphillX,uphillZ));
        else floors.remove(p);
    }

    private boolean canStand(Point p,boolean allowGround) {
        if(p.x < -width/2 || p.x>=width-width/2 || p.z < -depth/2 || p.z>=depth-depth/2
                || p.y<0 || p.y>2) return false;
        boolean site=allowGround && p.y==0 && !solids.contains(p) && !clearedGround.contains(p);
        return (site || floors.containsKey(p)) && !solids.contains(p.move(0,1,0))
                && !solids.contains(p.move(0,2,0));
    }

    private Set<Point> flood(Point start,boolean allowGround) {
        Set<Point> seen=new HashSet<>();
        if(!canStand(start,allowGround)) return seen;
        var queue=new ArrayDeque<Point>();
        queue.add(start);
        seen.add(start);
        while(!queue.isEmpty()) {
            Point p=queue.remove();
            for(int[] step:MOVES) for(int dy=-1;dy<=1;dy++) {
                Point next=p.move(step[0],dy,step[1]);
                if(seen.contains(next) || !canStand(next,allowGround)) continue;
                if(dy!=0) {
                    // Only use the low face of a stair. No jumping onto ledges or diagonal cuts.
                    Surface high=floors.get(dy>0?next:p);
                    if(high.dx!=dy*step[0] || high.dz!=dy*step[1]) continue;
                }
                seen.add(next);
                queue.add(next);
            }
        }
        return seen;
    }

    String summary(Point start) {
        var paved=flood(start,false);
        Set<Point> possible=null;
        List<String> site=new ArrayList<>(), blocked=new ArrayList<>();
        for(var entry:destinations.entrySet()) {
            if(entry.getValue().stream().anyMatch(paved::contains)) continue;
            if(possible==null) possible=flood(start,true);
            if(entry.getValue().stream().anyMatch(possible::contains)) site.add(entry.getKey());
            else blocked.add(entry.getKey());
        }
        int total=destinations.size();
        return " 大门内侧起已铺通 "+(total-site.size()-blocked.size())+"/"+total
                +(site.isEmpty()?"":"；需现场地面连通："+String.join("、",site))
                +(blocked.isEmpty()?"":"；路线受阻："+String.join("、",blocked));
    }
}
