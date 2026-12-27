package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.quality.BuildQualityIssue;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** One bounded rehearsal per issue family. No world access or replacement of the preview. */
public final class HallRepairReview {
    private HallRepairReview() {}
    private static final Map<String,String> ACTIONS=Map.of(
            "HALL_FRAME","补回原梁架、檐柱与斗拱缺失方块",
        "HALL_ROOF","补回原屋面缺失方块",
            "HALL_STEPS","恢复原入口踏步、栏杆与净空",
            "HALL_GATE","移除侵入原门洞的方块",
            "HALL_WINDOW","恢复原窗格",
            "HALL_SUPPORT","补回原柱身与柱头",
            "HALL_FLOOR","补回原铺地",
            "HALL_OBSTRUCTION","清除侵入原通行空间的方块");
    private static final int LIMIT=32;

    public record Trial(String code,String action,int changed,int remaining,int reachable,BlockPos first,List<PlannedBlock> edits) {
        public Trial { edits=List.copyOf(edits); }
    }
    public record Review(HallGeometryAudit.Result before,BlockPos origin,List<Trial> trials) {
        /** Only bounded relative evidence goes to the planner. Never serialize the scene. */
        public Map<String,Object> diagnostic() {
            var issues=before.issues().stream().map(i->Map.of("code",i.code(),"count",i.affectedCount(),
                    "guidance",i.message(),"offsets",i.positions().stream().map(p->List.of(
                            p.x()-origin.getX(),p.y()-origin.getY(),p.z()-origin.getZ())).toList())).toList();
            var choices=trials.stream().map(t->Map.of("code",t.code(),"action",t.action(),
                    "changed",t.changed(),"remaining",t.remaining(),"reachable",t.reachable())).toList();
            return Map.of("issues",issues,"clear",before.clear(),"reachable",before.reachable(),"choices",choices);
        }

        public String summary(String selected) {
            if(before.issues().isEmpty()) return "当前厅堂未发现几何异常，无需修复。";
            if(trials.isEmpty()) return "未找到能通过复查的局部修复方案。"+before.issues().getFirst().message()+"。原预览未修改。";
            if("NONE".equals(selected)) return "AI 建议保持原方案。"+before.issues().getFirst().message()+"。原预览未修改。";
            var match=trials.stream().filter(t->t.code().equals(selected)).findFirst();
            var t=match.orElse(trials.getFirst());
            String source=match.isPresent()?"AI 建议":"AI 未返回有效建议，本地试算";
            int count=counts(before).get(t.code());
            String access=before.reachable()<0?"":"，入口可达 "+before.reachable()+" → "+t.reachable()+" 格";
            return source+"："+t.action()+"，共 "+t.changed()+" 格，示例位置 "+t.first().toShortString()
                    +"。试算后该项异常 "+count+" → "+t.remaining()+access+"。未改动预览或世界。";
        }
    }

    public static Optional<Review> prepare(List<PlannedBlock> blocks) {
        HallGeometryAudit.Scene scene=null;
        for(var block:blocks) {
            if(block==null || block.getSource()==null ||
                    !(block.getSource().previewData() instanceof HallGeometryAudit.Reference ref)) continue;
            if(scene!=null) return Optional.empty();
            scene=HallGeometryAudit.scene(blocks,block,ref);
        }
        if(scene==null) return Optional.empty();
        var before=HallGeometryAudit.inspect(scene.cells(),scene.layout());
        var trials=new ArrayList<Trial>();
        for(var issue:before.issues()) {
            if(!ACTIONS.containsKey(issue.code())) continue;
            var trial=simulate(scene,before,issue);
            if(trial!=null) trials.add(trial);
        }
        return Optional.of(new Review(before,scene.layout().origin(),List.copyOf(trials)));
    }

    private static Trial simulate(HallGeometryAudit.Scene scene,HallGeometryAudit.Result before,BuildQualityIssue issue) {
        var copy=new ArrayList<>(scene.cells());
        var edits=new LinkedHashSet<BlockPos>();
        var after=before;
        // Evidence is sampled. Re-evaluate after each batch to handle wide gates without
        // granting the model arbitrary coordinates, materials or additional operations.
        for(int pass=0;pass<4;pass++) {
            var current=after.issues().stream().filter(i->i.code().equals(issue.code())).findFirst();
            if(current.isEmpty()) break;
            int previous=edits.size();
            for(var p:current.get().positions()) {
                var pos=new BlockPos(p.x(),p.y(),p.z());
                var target = switch (issue.code()) {
                    case "HALL_ROOF" -> scene.layout().roofCells().get(pos.subtract(scene.layout().origin()));
                    case "HALL_FRAME" -> scene.layout().frameCells().get(pos.subtract(scene.layout().origin()));
                    default -> scene.ref().expected().get(pos.subtract(scene.shift()));
                };
                boolean remove=issue.code().equals("HALL_GATE") || issue.code().equals("HALL_OBSTRUCTION");
                if(remove!=(target==null) || edits.size()>=LIMIT || !edits.add(pos)) continue;
                copy.add(new PlannedBlock(pos,remove?Blocks.AIR.getDefaultState():target));
            }
            if(previous==edits.size()) break;
            after=HallGeometryAudit.inspect(copy,scene.layout());
        }
        if(edits.isEmpty() || !improves(before,after,issue.code())) return null;
        return new Trial(issue.code(),ACTIONS.get(issue.code()),edits.size(),
                counts(after).getOrDefault(issue.code(),0),after.reachable(),edits.getFirst(),copy.subList(scene.cells().size(),copy.size()));
    }

    /** Rebuild the authorized edits from the live preview. Never accept block data from a client. */
    public static Optional<com.formacraft.common.build.GeneratedStructure> candidate(
            com.formacraft.common.build.GeneratedStructure original,Trial offered) {
        var current=prepare(original.getBlocks()).orElse(null);
        if(current==null) return Optional.empty();
        var trial=current.trials().stream().filter(t->t.code().equals(offered.code())).findFirst().orElse(null);
        if(trial==null || !changes(trial).equals(changes(offered))) return Optional.empty();
        var cells=new LinkedHashMap<BlockPos,PlannedBlock>();
        for(var cell:original.getBlocks()) cells.put(cell.getPos(),cell);
        for(var edit:trial.edits()) {
            var old=cells.get(edit.getPos());
            // Missing writes may have been clipped by a selection or protection filter.
            if(old==null || old.getTargetState().equals(edit.getTargetState())) return Optional.empty();
            cells.put(edit.getPos(),new PlannedBlock(edit.getPos(),edit.getTargetState(),old.getSource()));
        }
        var finalCells=List.copyOf(cells.values());
        var rechecked=prepare(finalCells).orElse(null);
        if(rechecked==null || !improves(current.before(),rechecked.before(),trial.code())) return Optional.empty();
        String desc=original.getDescription();
        int split=desc.indexOf("；成品检查：");
        if(split>=0) desc=desc.substring(0,split);
        return Optional.of(new com.formacraft.common.build.GeneratedStructure(original.getOwner(),original.getOrigin(),
                desc+"；局部修复："+trial.action()+rechecked.before().summary(),finalCells)
                .withAssetLock(original.getAssetLockId()).withSurfaceChecks(original.getSurfaceChecks()));
    }

    private static Map<BlockPos,net.minecraft.block.BlockState> changes(Trial t) {
        var map=new HashMap<BlockPos,net.minecraft.block.BlockState>();
        for(var cell:t.edits()) map.put(cell.getPos(),cell.getTargetState());
        return map;
    }

    static boolean improves(HallGeometryAudit.Result before,HallGeometryAudit.Result after,String target) {
        var old=counts(before);
        var now=counts(after);
        if(after.reachable()<before.reachable() || after.clear()<before.clear()
                || now.getOrDefault(target,0)>=old.getOrDefault(target,0)) return false;
        return now.entrySet().stream().allMatch(e->e.getValue()<=old.getOrDefault(e.getKey(),0));
    }

    private static Map<String,Integer> counts(HallGeometryAudit.Result result) {
        var map=new HashMap<String,Integer>();
        for(var issue:result.issues()) map.put(issue.code(),issue.affectedCount());
        return map;
    }
}
