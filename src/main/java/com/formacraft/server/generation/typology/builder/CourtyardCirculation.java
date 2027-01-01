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
    private final List<Point> sideEntries;
    private final Set<Point> solids=new HashSet<>(), clearedGround=new HashSet<>();
    // Distinguish a removed landing from open air alongside a raised walkway.
    private final Set<Point> removedLandings=new HashSet<>();
    private final Map<Point,Surface> floors=new HashMap<>();
    private final Map<String,List<Point>> destinations=new LinkedHashMap<>();

    CourtyardCirculation(int width,int depth) {
        this(width,depth,List.of());
    }

    CourtyardCirculation(int width,int depth,List<Point> sideEntries) {
        this.sideEntries=List.copyOf(sideEntries);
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
        if(!air && supports) {
            removedLandings.remove(p);
            floors.put(p,uphillX==0 && uphillZ==0?FLAT:new Surface(uphillX,uphillZ));
        } else {
            var prior=floors.remove(p);
            if(p.y>0 && FLAT.equals(prior)) removedLandings.add(p);
        }
    }

    record Marker(Point position,String advice,List<String> rooms) {}
    record Inspection(String summary,int paved,int total,List<String> blocked,List<Marker> markers) {}
    record Layout(int width,int depth,List<Point> sideEntries,Map<String,List<Point>> targets) {
        CourtyardCirculation fresh() {
            var routes=new CourtyardCirculation(width,depth,sideEntries);
            routes.destinations.putAll(targets);
            return routes;
        }
    }

    Layout layout() {
        return new Layout(width,depth,sideEntries,Collections.unmodifiableMap(new LinkedHashMap<>(destinations)));
    }

    private enum Fault { FLOOR, FOOT, HEAD, STAIR }
    private record Trial(Point pos,Fault fault,Surface slope) {
        String advice() {
            return switch(fault) {
                case FLOOR -> "落脚面缺失或不完整，核对铺地";
                case FOOT -> "脚部受阻，核对门槛与栏杆";
                case HEAD -> "头部净空不足，核对过梁与廊顶";
                case STAIR -> "踏步朝向不通，核对上行方向"+(slope.dx>0?"东":slope.dx<0?"西":slope.dz>0?"南":"北");
            };
        }
        String hint() {
            return "("+pos.x+","+pos.y+","+pos.z+") "+advice();
        }
    }

    boolean inBounds(int x,int z) {
        return x>=-width/2 && x<width-width/2 && z>=-depth/2 && z<depth-depth/2;
    }

    private boolean inBounds(Point p) {
        return inBounds(p.x,p.z) && p.y>=0 && p.y<=2;
    }

    private Surface surface(Point p,Trial trial) {
        if(trial!=null && trial.pos.equals(p)) return trial.slope;
        return floors.get(p);
    }

    private boolean occupied(Point p,Trial trial) {
        if(trial!=null && trial.pos.equals(p)) return trial.slope!=null;
        return solids.contains(p);
    }

    private boolean canStand(Point p,boolean allowGround,Trial trial,Set<Trial> candidates) {
        if(!inBounds(p)) return false;
        boolean site=allowGround && p.y==0 && !occupied(p,trial) && !clearedGround.contains(p);
        boolean supported=site || surface(p,trial)!=null;
        if(!supported && (candidates==null || (p.y!=0 && !occupied(p,trial)
                && !removedLandings.contains(p)))) return false;
        var foot=p.move(0,1,0);
        var head=p.move(0,2,0);
        boolean low=occupied(foot,trial),high=occupied(head,trial);
        if(candidates!=null && candidates.size()<MAX_TRIALS) {
            if(!supported && !low && !high) candidates.add(new Trial(p,Fault.FLOOR,FLAT));
            if(supported && low!=high) candidates.add(new Trial(low?foot:head,low?Fault.FOOT:Fault.HEAD,null));
        }
        return supported && !low && !high;
    }

    private static final int MAX_TRIALS=16;

    private Set<Point> flood(Point start,boolean allowGround,Trial trial,Set<Trial> candidates) {
        Set<Point> seen=new HashSet<>();
        var queue=new ArrayDeque<Point>();
        // Each lane inside the actual gate is an independent entrance, not a bypass
        // around the checks for floor support and head clearance.
        if(canStand(start,allowGround,trial,candidates)) {
            queue.add(start);
            seen.add(start);
        }
        for(var lane:sideEntries)
            if(canStand(lane,allowGround,trial,candidates) && seen.add(lane)) queue.add(lane);
        while(!queue.isEmpty()) {
            Point p=queue.remove();
            for(int[] step:MOVES) for(int dy=-1;dy<=1;dy++) {
                Point next=p.move(step[0],dy,step[1]);
                if(seen.contains(next) || !inBounds(next)) continue;
                // Do not spend the trial budget on a high ledge with no connecting stair.
                if(dy!=0) {
                    Surface upper=surface(dy>0?next:p,trial);
                    if(upper==null || upper.equals(FLAT)) continue;
                }
                if(!canStand(next,allowGround,trial,candidates)) continue;
                if(dy!=0) {
                    Point upper=dy>0?next:p;
                    Surface high=surface(upper,trial);
                    int dx=dy*step[0],dz=dy*step[1];
                    if(high.dx!=dx || high.dz!=dz) {
                        if(candidates!=null && candidates.size()<MAX_TRIALS && !high.equals(FLAT))
                            candidates.add(new Trial(upper,Fault.STAIR,new Surface(dx,dz)));
                        continue;
                    }
                    // While stepping up, the player still overlaps the lower cell.
                    // Check the same swept space when descending.
                    Point lower=dy>0?p:next;
                    Point overhead=lower.move(0,3,0);
                    if(occupied(overhead,trial)) {
                        if(candidates!=null && candidates.size()<MAX_TRIALS)
                            candidates.add(new Trial(overhead,Fault.HEAD,null));
                        continue;
                    }
                }
                seen.add(next);
                queue.add(next);
            }
        }
        return seen;
    }

    private String diagnose(Point start,List<String> blocked,Set<Trial> candidates,List<Marker> markers,
                            java.util.function.Function<Point,String> material) {
        if(blocked.isEmpty()) return "";
        var remaining=new LinkedHashSet<>(blocked);
        List<String> notes=new ArrayList<>();
        for(var trial:candidates) {
            var reachable=flood(start,true,trial,null);
            var restored=remaining.stream().filter(name->destinations.get(name).stream()
                    .anyMatch(reachable::contains)).toList();
            if(restored.isEmpty()) continue;
            markers.add(new Marker(trial.pos,trial.advice(),restored));
            String id=material.apply(trial.pos);
            notes.add(String.join("、",restored)+" "+trial.hint()+(id.isBlank()?"":"（当前方块 "+id+"）"));
            remaining.removeAll(restored);
            if(remaining.isEmpty()) break;
        }
        return notes.isEmpty()?"":"；单点试算（假设现场地面可用，院落底面中心相对坐标 X,Y,Z）："+String.join("；",notes);
    }

    String summary(Point start) { return summary(start,p->""); }

    String summary(Point start,java.util.function.Function<Point,String> material) {
        return inspect(start,material).summary();
    }

    // Retain each destination's status: equal totals can hide a newly blocked room.
    Map<String,Integer> accessLevels(Point start) {
        var paved=flood(start,false,null,null);
        var possible=flood(start,true,null,null);
        var levels=new LinkedHashMap<String,Integer>();
        destinations.forEach((name,points)->levels.put(name,
                points.stream().anyMatch(paved::contains)?2:points.stream().anyMatch(possible::contains)?1:0));
        return levels;
    }

    Inspection inspect(Point start,java.util.function.Function<Point,String> material) {
        var markers=new ArrayList<Marker>();
        var paved=flood(start,false,null,null);
        var candidates=new LinkedHashSet<Trial>();
        Set<Point> possible=null;
        List<String> site=new ArrayList<>(), blocked=new ArrayList<>();
        for(var entry:destinations.entrySet()) {
            if(entry.getValue().stream().anyMatch(paved::contains)) continue;
            if(possible==null) possible=flood(start,true,null,candidates);
            if(entry.getValue().stream().anyMatch(possible::contains)) site.add(entry.getKey());
            else blocked.add(entry.getKey());
        }
        int total=destinations.size();
        int reached=total-site.size()-blocked.size();
        String summary=" 大门内侧起已铺通 "+reached+"/"+total
                +(site.isEmpty()?"":"；需现场地面连通："+String.join("、",site))
                +(blocked.isEmpty()?"":"；路线受阻："+String.join("、",blocked))+diagnose(start,blocked,candidates,markers,material);
        return new Inspection(summary,reached,total,List.copyOf(blocked),List.copyOf(markers));
    }
}
