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

    record Layout(BlockPos origin, Direction facing, int porch, int floor, int[] xs, int[] zs,
                  boolean entrance, boolean steps, boolean stairRails, Map<BlockPos,Integer> columnTops, BlockState window, BlockState mullion, int windowRows, int peak, Map<BlockPos,BlockState> roofCells) {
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
                tops,l.window,l.mullion,l.windowRows,l.peak,l.roofCells);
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
        var notes=new ArrayList<HallFeedback.Note>();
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
                    case "HALL_ROOF","HALL_SUPPORT","HALL_GATE","HALL_STEPS","HALL_ACCESS","HALL_FLOOR","HALL_DISCONNECTED" -> true;
                    default -> false;
                };
                var points=issue.positions().stream().map(p->new BlockPos(p.x(),p.y(),p.z())).toList();
                notes.add(new HallFeedback.Note(priority,"厅堂"+halls+" · "+issue.message()+" ×"+issue.affectedCount(),points));
            }
        }
        if(halls+courts==0) return HallFeedback.EMPTY;
        notes.sort(Comparator.comparing(HallFeedback.Note::priority).reversed());
        String summary=halls==0?"":halls+"栋厅堂 · "+
                (checked==0?"未设入口":"可达 "+reachable+"/"+clear+" 格"+(checked<halls?"（有入口）":""));
        if(courts>0) {
            int site=total-paved-blocked;
            summary+=(halls==0?"":"；")+courts+"座院落 · 已铺通 "+paved+"/"+total
                    +(site==0?"":" · 依赖场地 "+site)+(blocked==0?"":" · 受阻 "+blocked);
        }
        summary=(limited?"仅前":"已查")+summary+
                (notes.isEmpty()?(courts==0?" · 未发现异常":""):" · "+notes.size()+"项提示");
        if(notes.size()>HallFeedback.MAX_NOTES) summary+="（显示前"+HallFeedback.MAX_NOTES+"项）";
        return new HallFeedback(summary,notes.stream().limit(HallFeedback.MAX_NOTES).toList());
    }

    private enum Problem {
        DISCONNECTED("孤立构件，请检查与台基的连接"),
        SUPPORT("内柱或柱头断开，请检查梁底与柱顶"),
        STEPS("入口踏步、栏杆缺失或方向异常，请检查台阶及其上方两格净空"),
        GATE("入口三格净空受阻，请检查门洞和副阶"),
        WINDOW("窗格缺失或被覆盖，请检查窗材和梁枋"),
        FLOOR("室内地面缺失，请检查铺地"),
        OBSTRUCTION("非柱位净高不足两格，请检查低梁和隔挡"),
        ACCESS("室内净空无法从入口到达，请检查通路"),
        FOOTPRINT("台基或踏步边界偏差，请核对开间和出入口"),
        ROOF("屋面构件缺失，请检查屋坡、山面与副檐"),
        HEIGHT("屋顶最高点与设定不符，请检查升高和脊饰");

        final String guidance;
        Problem(String guidance) { this.guidance=guidance; }
    }

    private static final Direction[] DIRECTIONS=Direction.values();
    private final Map<Problem,List<BlockPos>> findings=new EnumMap<>(Problem.class);
    private void flag(Problem problem,BlockPos pos) {
        findings.computeIfAbsent(problem,k->new ArrayList<>()).add(pos);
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
        for(var offset:l.roofCells.keySet()) {
            var pos=l.origin.add(offset);
            if(!cells.containsKey(pos)) flag(Problem.ROOF,pos);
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
            boolean hasFloor=cells.containsKey(p.down());
            if(!hasFloor) flag(Problem.FLOOR,p.down());
            // A missing base must not hide a second break in the post or beam seat.
            if(l.columnTops.containsKey(p)) {
                for(int y=feet;y<=l.columnTops.get(p);y++) {
                    var q=l.at(x,y,z);
                    if(!cells.containsKey(q)) { flag(Problem.SUPPORT,q); break; }
                }
            } else if(cells.containsKey(p) || cells.containsKey(p.up()))
                flag(Problem.OBSTRUCTION,cells.containsKey(p)?p:p.up());
            else if(hasFloor) walk.add(p);
        }
        visitWindows(l,(p,expected)->{
            var actual=cells.get(p);
            if(actual==null || !actual.isOf(expected.getBlock())) flag(Problem.WINDOW,p);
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
                if(!cells.containsKey(p.down())) flag(Problem.FLOOR,p.down());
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
        var divX=HallWindowGrid.divisions(l.xs);
        var divZ=HallWindowGrid.divisions(l.zs);
        for(int row=0;row<l.windowRows;row++) {
            for(int x=1;x<w;x++) if(!colX[x]) {
                var expected=l.mullion!=null && divX[x]?l.mullion:l.window;
                visit.accept(l.at(x,feet+2+row,0),expected);
                if(!l.entrance || x<left || x>right) visit.accept(l.at(x,feet+2+row,d),expected);
            }
            for(int z=1;z<d;z++) if(!colZ[z]) {
                var expected=l.mullion!=null && divZ[z]?l.mullion:l.window;
                visit.accept(l.at(0,feet+2+row,z),expected);
                visit.accept(l.at(w,feet+2+row,z),expected);
            }
        }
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
