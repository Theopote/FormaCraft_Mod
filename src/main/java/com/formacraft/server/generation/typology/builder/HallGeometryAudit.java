package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.quality.BuildQualityIssue;
import com.formacraft.server.build.quality.BuildQualitySeverity;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;
import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.preview.HallFeedback;

/** Read-only checks on a bounded hall, before conversion to relative patches. */
public final class HallGeometryAudit {
    private HallGeometryAudit() {}

    /** Local geometry, independent of which crown posts the generator actually emitted. */
    record BearingRing(int inset, int beamY, int ringY) {}

    record SingleEave(int beamY, int seat, List<BlockPos> columnSeats, int cornerReach) {}

    record Layout(BlockPos origin, Direction facing, int porch, int floor, int[] xs, int[] zs,
                  boolean entrance, boolean steps, boolean stairRails, Map<BlockPos,Integer> columnTops, BlockState window, BlockState mullion, int windowRows, int peak, Map<BlockPos,BlockState> roofCells,
                  Map<BlockPos,BlockState> frameCells, BearingRing bearingRing, SingleEave singleEave) {
        BlockPos at(int x,int y,int z) {
            return TailiangTimberHallBuilder.rotate(origin.add(x+porch,y,z+porch),origin,facing);
        }
    }

    // Coordinates are already rotated. Relative offsets survive preview translations.
    static Map<BlockPos,BlockState> roofCells(List<PlannedBlock> writes,BlockPos origin) {
        if(writes.isEmpty()) return Map.of();
        var roof=new LinkedHashMap<BlockPos,BlockState>();
        for(var cell:writes) {
            var offset=cell.getPos().subtract(origin);
            if(cell.getTargetState().isAir()) roof.remove(offset);
            else roof.put(offset,cell.getTargetState());
        }
        return Collections.unmodifiableMap(roof);
    }

    /** Cell counts after the final write. A negative reachable count means no entrance was requested. */
    public record Result(int solid,int clear,int reachable,List<BuildQualityIssue> issues,int heightHalves) {
        public Result(int solid,int clear,int reachable,List<BuildQualityIssue> issues) {
            this(solid,clear,reachable,issues,0);
        }
        public Result { issues=List.copyOf(issues); }
        public String summary() {
            StringBuilder s=new StringBuilder("；成品检查：实体").append(solid).append("格，室内净空")
                    .append(clear).append("格，入口可达").append(reachable<0?"未检查":reachable+"格");
            for(var issue:issues) s.append("；").append(issue.message()).append("（")
                    .append(issue.affectedCount()).append(issue.code().equals("HALL_SUPPORT")?"根）":"处）");
            return s.toString();
        }
    }

    record Reference(Layout layout,BlockPos anchor,int overhang,Map<BlockPos,BlockState> expected) implements GeometrySource.PreviewData {}

    static void attach(List<PlannedBlock> blocks,Layout l,int overhang) {
        // A persistent column foot tracks translation through component and preview pipelines.
        BlockPos foot=l.at(0,l.floor+1,0);
        for(int i=blocks.size()-1;i>=0;i--) {
            var cell=blocks.get(i);
            if(!foot.equals(cell.getPos())) continue;
            if(!cell.getTargetState().isAir()) {
                var source=new GeometrySource(null,null,null,null,null,"HALL_PREVIEW",new Reference(l,foot,overhang,expected(blocks,l)));
                blocks.set(i,new PlannedBlock(foot,cell.getTargetState(),source));
            }
            break;
        }
    }

    private enum StairPart { TREAD, CLEARANCE, RAIL }

    private static void visitStairs(Layout l,java.util.function.BiConsumer<BlockPos,StairPart> visit) {
        if(!l.entrance || !l.steps) return;
        int mid=(l.xs.length-1)/2;
        int left=l.xs[mid], right=l.xs[mid+1];
        for(int tier=0;tier<=l.floor;tier++) {
            int z=l.zs[l.zs.length-1]+l.porch+1+tier;
            int y=l.floor-tier;
            for(int x=left+1;x<right;x++) {
                var tread=l.at(x,y,z);
                visit.accept(tread,StairPart.TREAD);
                for(int h=1;h<=2;h++) visit.accept(tread.up(h),StairPart.CLEARANCE);
            }
            if(l.stairRails) {
                int top=(tier==0 || tier==l.floor)?2:1;
                for(int h=0;h<=top;h++) {
                    visit.accept(l.at(left,y+h,z),StairPart.RAIL);
                    visit.accept(l.at(right,y+h,z),StairPart.RAIL);
                }
            }
        }
    }

    // Keep only generator states that can be restored by the read-only trial.
    private static Map<BlockPos,BlockState> expected(List<PlannedBlock> blocks,Layout l) {
        var result=new HashMap<BlockPos,BlockState>();
        var stairs=new HashMap<BlockPos,StairPart>();
        visitStairs(l,stairs::put);
        var upperWindows=new HashSet<BlockPos>();
        if(l.windowRows>1) visitWindows(l,(p,state)->{
            if(p.getY()>l.origin.getY()+l.floor+3) upperWindows.add(p);
        });
        for(var cell:blocks) {
            var p=cell.getPos();
            int y=p.getY()-l.origin.getY();
            // Only explicitly authored stair clearance may be restored to air.
            if(stairs.containsKey(p)) {
                if(cell.getTargetState().isAir() && stairs.get(p)!=StairPart.CLEARANCE) result.remove(p);
                else result.put(p,cell.getTargetState());
                continue;
            }
            if(y<l.floor) continue;
            if(y>l.floor+3 && !upperWindows.contains(p) && !l.columnTops.containsKey(p.down(y-l.floor-1))) continue;
            if(cell.getTargetState().isAir()) result.remove(p);
            else result.put(p,cell.getTargetState());
        }
        return Map.copyOf(result);
    }

    record Scene(Layout layout,List<PlannedBlock> cells,Reference ref,BlockPos shift) {}

    static Scene scene(List<PlannedBlock> blocks,PlannedBlock cell,Reference ref) {
        var l=ref.layout();
        BlockPos shift=cell.getPos().subtract(ref.anchor());
        var tops=new HashMap<BlockPos,Integer>();
        l.columnTops.forEach((p,h)->tops.put(p.add(shift),h));
        var moved=new Layout(l.origin.add(shift),l.facing,l.porch,l.floor,l.xs,l.zs,l.entrance,l.steps,l.stairRails,
                tops,l.window,l.mullion,l.windowRows,l.peak,l.roofCells,l.frameCells,l.bearingRing,l.singleEave);
        int margin=Math.max(l.porch,ref.overhang());
        var a=moved.at(-margin,0,-margin);
        var b=moved.at(l.xs[l.xs.length-1]+margin,0,l.zs[l.zs.length-1]+
                Math.max(margin,l.porch+(l.steps && l.entrance?l.floor+1:0)));
        int x0=Math.min(a.getX(),b.getX()), x1=Math.max(a.getX(),b.getX());
        int z0=Math.min(a.getZ(),b.getZ()), z1=Math.max(a.getZ(),b.getZ());
        var local=new ArrayList<PlannedBlock>();
        for(var block:blocks) {
            if(block==null) continue;
            BlockPos p=block.getPos();
            if(p.getX()>=x0 && p.getX()<=x1 && p.getZ()>=z0 && p.getZ()<=z1
                    && p.getY()>=a.getY() && p.getY()<=a.getY()+36) local.add(block);
        }
        return new Scene(moved,List.copyOf(local),ref,shift);
    }

    /** Recheck delivered cells, not the earlier generator summary. Limit work on compounds. */
    public static HallFeedback preview(List<PlannedBlock> blocks) {
        if(blocks==null || blocks.isEmpty()) return HallFeedback.EMPTY;
        var groups=new ArrayList<List<HallFeedback.Note>>();
        int halls=0, clear=0, reachable=0, checked=0;
        int courts=0,paved=0,total=0,blocked=0;
        var seenCourts=new HashSet<CourtyardPreview.Instance>();
        boolean limited=false;
        for(var cell:blocks) {
            if(cell==null || cell.getSource()==null) continue;
            var data=cell.getSource().previewData();
            if(!(data instanceof Reference) && !(data instanceof CourtyardPreview.Reference)) continue;
            var instance=data instanceof CourtyardPreview.Reference court?court.at(cell.getPos()):null;
            if(instance!=null && !seenCourts.add(instance)) continue;
            if(halls+courts==8) { limited=true; break; }
            var notes=new ArrayList<HallFeedback.Note>();
            groups.add(notes);
            if(instance!=null) {
                var result=CourtyardPreview.review(blocks,instance,notes,++courts);
                paved+=result.paved();
                total+=result.total();
                blocked+=result.blocked().size();
                continue;
            }
            var ref=(Reference)data;
            var scene=scene(blocks,cell,ref);
            var audit=inspect(scene.cells(),scene.layout());
            halls++;
            if(audit.reachable>=0) { checked++; clear+=audit.clear; reachable+=audit.reachable; }
            for(var issue:audit.issues) {
                boolean priority=switch(issue.code()) {
                    case "HALL_BEARING","HALL_MATERIAL","HALL_FRAME","HALL_ROOF","HALL_SUPPORT","HALL_GATE","HALL_STEPS","HALL_ACCESS","HALL_FLOOR","HALL_DISCONNECTED" -> true;
                    default -> false;
                };
                var points=issue.positions().stream().map(p->new BlockPos(p.x(),p.y(),p.z())).toList();
                notes.add(new HallFeedback.Note(priority,"厅堂"+halls+" · "+issue.message()+" ×"+issue.affectedCount(),points));
            }
        }
        if(halls+courts==0) return HallFeedback.EMPTY;
        int count=groups.stream().mapToInt(List::size).sum();
        String summary=halls==0?"":halls+"栋厅堂 · "+
                (checked==0?"未设入口":"可达 "+reachable+"/"+clear+" 格"+(checked<halls?"（有入口）":""));
        if(courts>0) {
            int site=total-paved-blocked;
            summary+=(halls==0?"":"；")+courts+"座院落 · 已铺通 "+paved+"/"+total
                    +(site==0?"":" · 依赖场地 "+site)+(blocked==0?"":" · 受阻 "+blocked);
        }
        summary=(limited?"仅前":"已查")+summary+
                (count==0?(courts==0?" · 未发现异常":""):" · "+count+"项提示");
        if(count>HallFeedback.MAX_NOTES) summary+="（显示前"+HallFeedback.MAX_NOTES+"项）";
        return new HallFeedback(summary,previewNotes(groups));
    }

    // Share the packet budget among structures within each priority tier.
    static List<HallFeedback.Note> previewNotes(List<List<HallFeedback.Note>> groups) {
        var selected=new ArrayList<HallFeedback.Note>();
        for(boolean priority:new boolean[]{true,false}) {
            var queues=groups.stream().map(group->group.stream()
                    .filter(note->note.priority()==priority).iterator()).toList();
            boolean more;
            do {
                more=false;
                for(var queue:queues) if(queue.hasNext()) {
                    selected.add(queue.next());
                    if(selected.size()==HallFeedback.MAX_NOTES) return selected;
                    more=true;
                }
            } while(more);
        }
        return selected;
    }

    private enum Problem {
        DISCONNECTED("孤立构件，请检查与台基的连接"),
        BEARING("屋面支点不连续，请检查短柱、梁架、斗拱与柱脚"),
        MATERIAL("结构位置无碰撞体，请核对梁柱、斗拱或屋面用材"),
        FRAME("梁架、檐柱或斗拱缺失，请检查柱头与檐下支承"),
        SUPPORT("内柱或柱头断开，请检查梁底与柱顶"),
        STEPS("入口踏步、栏杆缺失或方向异常，请检查台阶及其上方两格净空"),
        GATE("入口三格净空受阻，请检查门洞和副阶"),
        WINDOW("窗格缺失、材质不符或连接方向错误，请检查窗格与墙面对位"),
        FLOOR("地面缺失或顶面不齐，请检查铺地和门槛"),
        OBSTRUCTION("非柱位净高不足两格，请检查低梁和隔挡"),
        ACCESS("室内净空无法从入口到达，请检查通路"),
        FOOTPRINT("台基或踏步边界偏差，请核对开间和出入口"),
        ROOF("屋面构件缺失，请检查屋坡、山面与副檐"),
        HEIGHT("屋顶最高点与设定不符，请检查升高和脊饰");

        final String guidance;
        Problem(String guidance) { this.guidance=guidance; }
    }

    private static final Direction[] DIRECTIONS=Direction.values();
    private final Map<Problem,Set<BlockPos>> findings=new EnumMap<>(Problem.class);
    private void flag(Problem problem,BlockPos pos) {
        findings.computeIfAbsent(problem,k->new LinkedHashSet<>()).add(pos);
    }

    static Result inspect(List<PlannedBlock> blocks,Layout layout) {
        return new HallGeometryAudit().evaluate(blocks,layout);
    }

    private Result evaluate(List<PlannedBlock> blocks,Layout l) {
        // Clearing, opening cuts and finishing passes intentionally overwrite earlier operations.
        var cells=new LinkedHashMap<BlockPos,BlockState>();
        for(var block:blocks) {
            if(block.getTargetState().isAir()) cells.remove(block.getPos());
            else cells.put(block.getPos(),block.getTargetState());
        }
        int w=l.xs[l.xs.length-1], d=l.zs[l.zs.length-1], feet=l.floor+1;
        int mid=(l.xs.length-1)/2, left=l.xs[mid]+1, right=l.xs[mid+1]-1;
        var invalid=new LinkedHashSet<BlockPos>();
        for(var offset:l.roofCells.keySet()) {
            var pos=l.origin.add(offset);
            var state=cells.get(pos);
            if(state==null) flag(Problem.ROOF,pos);
            else if(!hasStructureShape(state)) invalid.add(pos);
        }
        for (var offset : l.frameCells.keySet()) {
            var pos = l.origin.add(offset);
            var state=cells.get(pos);
            if(state==null) flag(Problem.FRAME,pos);
            else if(!hasStructureShape(state)) invalid.add(pos);
        }
        invalid.forEach(pos->flag(Problem.MATERIAL,pos));
        if (l.bearingRing != null || l.singleEave != null) {
            int beamY = l.singleEave != null ? l.singleEave.beamY : l.bearingRing.beamY;
            var supported = supportedFrame(l,cells,beamY);
            if (l.singleEave != null) checkSingleEave(l,cells,supported,w,d);
            else checkRing(l,cells,supported,w,d);
        }
        // Compare the entire bottom layer, including the authored stair run.
        var expectedBase=new LinkedHashSet<BlockPos>();
        for(int x=-l.porch;x<=w+l.porch;x++) for(int z=-l.porch;z<=d+l.porch;z++)
            expectedBase.add(l.at(x,0,z));
        int flank=l.stairRails?1:0;
        if(l.entrance && l.steps) for(int x=left-flank;x<=right+flank;x++) for(int k=1;k<=feet;k++)
            expectedBase.add(l.at(x,0,d+l.porch+k));
        var anchors=new ArrayDeque<BlockPos>();
        BlockPos highest=null;
        int heightHalves=0;
        for(var cell:cells.entrySet()) {
            var pos=cell.getKey();
            if(pos.getY()==l.origin.getY()) {
                if(expectedBase.remove(pos)) anchors.add(pos);
                else flag(Problem.FOOTPRINT,pos);
            }
            if(highest==null || pos.getY()>=highest.getY()) {
                var state=cell.getValue();
                boolean half=state.contains(net.minecraft.state.property.Properties.SLAB_TYPE)
                        && state.get(net.minecraft.state.property.Properties.SLAB_TYPE)==net.minecraft.block.enums.SlabType.BOTTOM;
                heightHalves=Math.max(heightHalves,HallElevation.top(pos.getY()-l.origin.getY(),half));
                if(highest==null || pos.getY()>highest.getY()) highest=pos;
            }
        }
        for(var missing:expectedBase) flag(Problem.FOOTPRINT,missing);
        var detached=new LinkedHashSet<>(cells.keySet());
        flood(detached,anchors,false);
        for(var pos:detached) flag(Problem.DISCONNECTED,pos);
        if(l.peak>=0 && (highest==null || highest.getY()!=l.origin.getY()+l.peak))
            flag(Problem.HEIGHT,highest==null?l.origin:highest);

        var walk=new LinkedHashSet<BlockPos>();
        for(int x=1;x<w;x++) for(int z=1;z<d;z++) {
            var p=l.at(x,feet,z);
            boolean hasFloor=levelFloor(cells.get(p.down()));
            if(!hasFloor) flag(Problem.FLOOR,p.down());
            // A missing base must not hide a second break in the post or beam seat.
            if(l.columnTops.containsKey(p)) {
                if (hasFloor && !solid(cells.get(p.down()))) flag(Problem.FLOOR,p.down());
                for(int y=feet;y<=l.columnTops.get(p);y++) {
                    var q=l.at(x,y,z);
                    if(!solid(cells.get(q))) { flag(Problem.SUPPORT,q); break; }
                }
            } else if(cells.containsKey(p) || cells.containsKey(p.up()))
                flag(Problem.OBSTRUCTION,cells.containsKey(p)?p:p.up());
            else if(hasFloor) walk.add(p);
        }
        visitWindows(l,(p,expected)->{
            var actual=cells.get(p);
            if (!HallWindowGrid.matches(actual,expected)) flag(Problem.WINDOW,p);
        });
        int clear=walk.size(), reachable=-1;
        if(l.entrance) {
            visitStairs(l,(pos,part)->{
                var state=cells.get(pos);
                boolean wrong=switch(part) {
                    case CLEARANCE -> state!=null;
                    case RAIL -> state==null;
                    case TREAD -> state==null || !(state.getBlock() instanceof net.minecraft.block.StairsBlock)
                            || state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING)!=l.facing.getOpposite()
                            || state.get(net.minecraft.state.property.Properties.BLOCK_HALF)!=net.minecraft.block.enums.BlockHalf.BOTTOM;
                };
                if(wrong) flag(Problem.STEPS,pos);
            });
            var starts=new ArrayDeque<BlockPos>();
            var route=new HashSet<>(walk);
            for(int x=left;x<=right;x++) for(int z=d;z<=d+l.porch;z++) {
                var p=l.at(x,feet,z);
                for(int h=0;h<3;h++) if(cells.containsKey(p.up(h))) flag(Problem.GATE,p.up(h));
                if(!levelFloor(cells.get(p.down()))) flag(Problem.FLOOR,p.down());
                else if(!cells.containsKey(p) && !cells.containsKey(p.up())) {
                    route.add(p);
                    if(z==d+l.porch) starts.add(p);
                }
            }
            flood(route,starts,true);
            walk.retainAll(route);
            reachable=clear-walk.size();
            for(var p:walk) flag(Problem.ACCESS,p);
        }
        var issues=new ArrayList<BuildQualityIssue>();
        findings.forEach((problem,positions)->issues.add(new BuildQualityIssue(BuildQualitySeverity.WARNING,
                "HALL_"+problem.name(),problem.guidance,"hall_final",positions.size(),
                positions.stream().limit(BuildQualityIssue.MAX_SAMPLES)
                        .map(p->new BuildQualityIssue.Position(p.getX(),p.getY(),p.getZ())).toList())));
        return new Result(cells.size(),clear,reachable,issues,heightHalves);
    }

    private static void visitWindows(Layout l,java.util.function.BiConsumer<BlockPos,BlockState> visit) {
        if(l.window==null) return;
        int w=l.xs[l.xs.length-1], d=l.zs[l.zs.length-1], feet=l.floor+1;
        int mid=(l.xs.length-1)/2, left=l.xs[mid]+1, right=l.xs[mid+1]-1;
        boolean[] colX=new boolean[w+1], colZ=new boolean[d+1];
        for(int x:l.xs) colX[x]=true;
        for(int z:l.zs) colZ[z]=true;
        boolean across = l.facing == null || l.facing.getAxis() == Direction.Axis.Z;
        var frontWindow = HallWindowGrid.alongWall(l.window,across);
        var sideWindow = HallWindowGrid.alongWall(l.window,!across);
        var divX=HallWindowGrid.divisions(l.xs);
        var divZ=HallWindowGrid.divisions(l.zs);
        for(int row=0;row<l.windowRows;row++) {
            for(int x=1;x<w;x++) if(!colX[x]) {
                var expected=l.mullion!=null && divX[x]?l.mullion:frontWindow;
                visit.accept(l.at(x,feet+2+row,0),expected);
                if(!l.entrance || x<left || x>right) visit.accept(l.at(x,feet+2+row,d),expected);
            }
            for(int z=1;z<d;z++) if(!colZ[z]) {
                var expected=l.mullion!=null && divZ[z]?l.mullion:sideWindow;
                visit.accept(l.at(0,feet+2+row,z),expected);
                visit.accept(l.at(w,feet+2+row,z),expected);
            }
        }
    }

    // Trace upwards only. An intact roof or an adjacent wall must not suspend a broken frame.
    private static Set<BlockPos> supportedFrame(Layout l, Map<BlockPos,BlockState> cells, int beamY) {
        int floor = l.origin.getY() + l.floor;
        int beam = l.origin.getY() + beamY;
        var members = new HashSet<BlockPos>();
        for (var offset : l.frameCells.keySet()) {
            if (offset.getY() <= l.floor || (offset.getY() > beamY && l.singleEave == null)) continue;
            var pos = l.origin.add(offset);
            if (solid(cells.get(pos))) members.add(pos);
        }
        l.columnTops.forEach((foot,top) -> {
            for (var p = foot; p.getY() <= Math.min(beam,l.origin.getY()+top); p = p.up()) {
                if (solid(cells.get(p))) members.add(p);
            }
        });
        var supported = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        for (var p : members) {
            if (p.getY() == floor+1 && solid(cells.get(p.down()))) {
                queue.add(p);
                supported.add(p);
            }
        }
        while (!queue.isEmpty()) {
            var p = queue.remove();
            for (var dir : DIRECTIONS) {
                if (dir == Direction.DOWN) continue;
                var next = p.offset(dir);
                if (members.contains(next) && supported.add(next)) queue.add(next);
            }
        }
        return supported;
    }

    // Seats are full cubes. A shaped tile only needs a non-empty footprint on its lower face.
    private static boolean touchesSeat(BlockState tile) {
        if (tile == null || tile.isAir()) return false;
        var shape = tile.getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        return !shape.isEmpty() && shape.getMin(Direction.Axis.Y) <= 1.0e-6;
    }

    private void checkSingleEave(Layout l, Map<BlockPos,BlockState> cells, Set<BlockPos> supported,
                                 int lastX, int lastZ) {
        var eave = l.singleEave;
        // Use the actual underside, including raised corners, not a nominal slope equation.
        var bottoms = new HashMap<BlockPos,Integer>();
        for (var offset : l.roofCells.keySet()) {
            var pos = l.origin.add(offset);
            bottoms.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::min);
        }
        var seats = new LinkedHashSet<BlockPos>();
        if (eave.seat > 0) {
            int[] axes = l.xs.length == 2 ? new int[]{0,1,lastX-1,lastX} : l.xs;
            for (int i=1; i<axes.length-1; i++) {
                seats.add(l.at(axes[i],eave.beamY,eave.seat));
                seats.add(l.at(axes[i],eave.beamY,lastZ-eave.seat));
            }
        }
        // Porch posts may move to accommodate a wide entrance. Use the resolved column grid.
        for (var offset : eave.columnSeats) {
            var capital = l.origin.add(offset);
            seats.add(capital);
            for (var shaft=capital.down(); shaft.getY()>l.origin.getY()+l.floor; shaft=shaft.down()) {
                if (!solid(cells.get(shaft))) {
                    flag(Problem.BEARING,shaft);
                    break;
                }
            }
        }
        for (var seat : seats) {
            var bottom = bottoms.get(new BlockPos(seat.getX(),0,seat.getZ()));
            if (!supported.contains(seat) || bottom == null) {
                flag(Problem.BEARING,seat);
                continue;
            }
            var tile = new BlockPos(seat.getX(),bottom,seat.getZ());
            if (!touchesSeat(cells.get(tile))) flag(Problem.BEARING,tile);
            for (var p=seat.up(); p.getY()<bottom; p=p.up()) {
                if (!l.frameCells.containsKey(p.subtract(l.origin)) || !solid(cells.get(p))) {
                    flag(Problem.BEARING,p);
                    break;
                }
            }
        }
        // Corner arms rise in steps. A face-connected path may turn, but cannot descend
        // from tiles or borrow a neighbouring roof. The outer seat is below the actual tip.
        if (eave.cornerReach > 0) {
            int projection = l.porch + eave.cornerReach;
            for (int x : new int[]{-projection,lastX+projection}) {
                for (int z : new int[]{-projection,lastZ+projection}) {
                    var tip = l.at(x,0,z);
                    var bottom = bottoms.get(new BlockPos(tip.getX(),0,tip.getZ()));
                    var bearing = l.at(x,bottom == null ? eave.beamY : bottom-l.origin.getY()-1,z);
                    if (bottom == null || !supported.contains(bearing)) flag(Problem.BEARING,bearing);
                    else if (!touchesSeat(cells.get(bearing.up()))) flag(Problem.BEARING,bearing.up());
                }
            }
        }
    }

    private void checkRing(Layout l, Map<BlockPos,BlockState> cells, Set<BlockPos> supported,
                           int lastX, int lastZ) {
        var ring = l.bearingRing;
        // A central post is shared, so it cannot count as a separate seat on either side.
        for (int z : new int[]{ring.inset,lastZ-ring.inset}) {
            for (int edge : new int[]{ring.inset,lastX-ring.inset}) {
                int step = edge < lastX/2 ? 1 : -1;
                boolean found = false;
                for (int x=edge; step > 0 ? x < lastX/2 : x > lastX/2; x+=step) {
                    if (!supported.contains(l.at(x,ring.beamY,z))) continue;
                    int y = ring.beamY+1;
                    while (y <= ring.ringY) {
                        var pos = l.at(x,y,z);
                        // Wall infill and later decoration cannot stand in for a never-authored post.
                        if (y < ring.ringY && !l.frameCells.containsKey(pos.subtract(l.origin))) break;
                        if (!solid(cells.get(pos))) break;
                        y++;
                    }
                    if (y > ring.ringY) { found = true; break; }
                }
                if (!found) flag(Problem.BEARING,l.at(edge,ring.ringY,z));
            }
        }
    }

    // A coarse geometry check only. Shaped roof tiles and bracket stairs are legitimate.
    static boolean hasStructureShape(BlockState state) {
        return !state.getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN).isEmpty();
    }

    // The hall flood models a single finished floor elevation, not jump or step traversal.
    // A top slab can carry a level route, while structural column bases still require full cells.
    private static boolean levelFloor(BlockState state) {
        return state != null && state.isSideSolidFullSquare(
                net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN,Direction.UP);
    }

    private static boolean solid(BlockState state) {
        return state != null && !state.isAir() && TailiangTimberHallBuilder.fullCell(state);
    }

    private static void flood(Set<BlockPos> remaining,ArrayDeque<BlockPos> queue,boolean flat) {
        for(var start:queue) remaining.remove(start);
        while(!queue.isEmpty()) {
            var p=queue.remove();
            for(var dir:DIRECTIONS) {
                if(flat && dir.getOffsetY()!=0) continue;
                var next=p.offset(dir);
                if(remaining.remove(next)) queue.add(next);
            }
        }
    }
}
