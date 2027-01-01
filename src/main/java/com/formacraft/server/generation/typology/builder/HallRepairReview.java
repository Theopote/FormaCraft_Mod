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
    public record Review(HallGeometryAudit.Result before,BlockPos origin,List<Trial> trials,boolean courtyard) {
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
            if(before.issues().isEmpty()) return courtyard?"院落已记录的构件未发现可补的空位。":"当前厅堂未发现几何异常，无需修复。";
            if(courtyard && trials.isEmpty()) return "暂无可安全补回的院落构件。请核对下方支承、裁剪范围与通道净空。原预览未修改。";
            if(trials.isEmpty()) return "未找到能通过复查的局部修复方案。"+before.issues().getFirst().message()+"。原预览未修改。";
            if("NONE".equals(selected)) return "AI 建议保持原方案。"+before.issues().getFirst().message()+"。原预览未修改。";
            var match=trials.stream().filter(t->t.code().equals(selected)).findFirst();
            var t=match.orElse(trials.getFirst());
            String source=match.isPresent()?"AI 建议":"AI 未返回有效建议，本地试算";
            int count=counts(before).get(t.code());
            String access=before.reachable()<0?"":"，入口可达 "+before.reachable()+" → "+t.reachable()+" 格";
            String followUp=courtyard && (before.issues().size()>1 || t.remaining()>0)
                    ?"采纳后可再次诊断剩余缺口。":"";
            return source+"："+t.action()+"，共 "+t.changed()+" 格，示例位置 "+t.first().toShortString()
                    +"。试算后该项异常 "+count+" → "+t.remaining()+access+"。未改动预览或世界。"+followUp;
        }
    }

    public static Optional<Review> prepare(List<PlannedBlock> blocks) {
        HallGeometryAudit.Scene scene=null;
        CourtyardPreview.Instance court=null;
        for(var block:blocks) {
            if(block==null || block.getSource()==null) continue;
            var data=block.getSource().previewData();
            if(data instanceof CourtyardPreview.Reference anchor) {
                var instance=anchor.at(block.getPos());
                if(scene!=null || (court!=null && !court.equals(instance))) return Optional.empty();
                court=instance;
                continue;
            }
            if(!(data instanceof HallGeometryAudit.Reference ref)) continue;
            if(court!=null) return Optional.empty();
            if(scene!=null) return Optional.empty();
            scene=HallGeometryAudit.scene(blocks,block,ref);
        }
        if(court!=null) return courtyardReview(blocks,court);
        if(scene==null) return Optional.empty();
        var before=HallGeometryAudit.inspect(scene.cells(),scene.layout());
        var trials=new ArrayList<Trial>();
        for(var issue:before.issues()) {
            if(!ACTIONS.containsKey(issue.code())) continue;
            var trial=simulate(scene,before,issue);
            if(trial!=null) trials.add(trial);
        }
        return Optional.of(new Review(before,scene.layout().origin(),List.copyOf(trials),false));
    }

    private enum Repair {
        BASE("HALL_FLOOR","补回台基和柱下基础"),
        FRAME("HALL_FRAME","补回柱身、梁架及檐下支承"),
        ROOF("HALL_ROOF","补回房屋及回廊屋面、脊线和山面");

        final String code,action;
        Repair(String code,String action) { this.code=code; this.action=action; }

        static Repair at(CourtyardPreview.Part part,int y) {
            return switch(part) {
                case FOOTING,PLINTH -> BASE;
                case SUPPORT -> y==0?BASE:y==ChineseCourtyardGalleryGenerator.ROOF_Y?ROOF:FRAME;
                case POST,BEAM,EAVE,EAVE_RING -> FRAME;
                case TILE,RIDGE,MAIN,DESCENDING,CORNER,ROOM -> ROOF;
            };
        }
    }

    private record Safety(Map<String,Integer> access,List<Set<BlockPos>> faults) {
        static Safety inspect(CourtyardPreview.Instance court,List<PlannedBlock> blocks) {
            var faults=new ArrayList<Set<BlockPos>>();
            court.coverage().check(blocks,court.origin(),null,0,faults);
            return new Safety(CourtyardPreview.accessLevels(court,blocks),faults);
        }

        boolean preserves(Safety before) {
            if(!access.keySet().equals(before.access.keySet()) || faults.size()!=before.faults.size()) return false;
            for(var name:access.keySet()) if(access.get(name)<before.access.get(name)) return false;
            for(int i=0;i<faults.size();i++) if(!before.faults.get(i).containsAll(faults.get(i))) return false;
            return true;
        }
    }

    private static Optional<Review> courtyardReview(List<PlannedBlock> blocks,CourtyardPreview.Instance court) {
        var originals=court.coverage().originals();
        if(originals.isEmpty()) return Optional.empty();
        var current=new LinkedHashMap<BlockPos,PlannedBlock>();
        for(var cell:blocks) if(cell!=null) current.put(cell.getPos(),cell);
        var gaps=new EnumMap<Repair,List<BlockPos>>(Repair.class);
        for(var offset:originals.keySet()) {
            var pos=court.origin().add(offset);
            var cell=current.get(pos);
            if(cell!=null && !cell.getTargetState().isAir()) continue;
            var kind=Repair.at(court.coverage().part(offset),offset.getY());
            gaps.computeIfAbsent(kind,k->new ArrayList<>()).add(pos);
        }
        var issues=new ArrayList<BuildQualityIssue>();
        gaps.forEach((kind,points)->issues.add(new BuildQualityIssue(
                com.formacraft.server.build.quality.BuildQualitySeverity.WARNING,kind.code,
                "院落缺口，请核对是否需要"+kind.action,"courtyard_final",points.size(),
                points.stream().limit(BuildQualityIssue.MAX_SAMPLES)
                        .map(p->new BuildQualityIssue.Position(p.getX(),p.getY(),p.getZ())).toList())));
        int missing=gaps.values().stream().mapToInt(List::size).sum();
        var before=new HallGeometryAudit.Result(originals.size()-missing,0,-1,issues);
        var trials=new ArrayList<Trial>();
        Safety baseline=null;
        for(var group:gaps.entrySet()) {
            var edits=new ArrayList<PlannedBlock>();
            var staged=new LinkedHashSet<BlockPos>();
            group.getValue().sort(Comparator.comparingInt(BlockPos::getY));
            for(var pos:group.getValue()) {
                var old=current.get(pos);
                if(old==null) continue; // clipped, no authorization to insert
                var offset=pos.subtract(court.origin());
                if(!court.coverage().supportedForRepair(offset,court.origin(),current,staged)) continue;
                staged.add(offset);
            }
            if(staged.isEmpty()) continue;
            for(var offset:court.coverage().repairOrder(court.origin(),current,staged)) {
                var pos=court.origin().add(offset);
                edits.add(new PlannedBlock(pos,originals.get(offset),current.get(pos).getSource()));
                if(edits.size()==LIMIT) break;
            }
            if(edits.isEmpty()) continue;
            if(baseline==null) baseline=Safety.inspect(court,blocks);
            var candidate=new ArrayList<>(blocks);
            candidate.addAll(edits);
            if(!Safety.inspect(court,candidate).preserves(baseline)) continue;
            var kind=group.getKey();
            trials.add(new Trial(kind.code,kind.action,edits.size(),group.getValue().size()-edits.size(),
                    -1,edits.getFirst().getPos(),edits));
        }
        return Optional.of(new Review(before,court.origin(),List.copyOf(trials),true));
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
        if(rechecked==null || current.courtyard()!=rechecked.courtyard() || !improves(current.before(),rechecked.before(),trial.code())) return Optional.empty();
        String desc=original.getDescription();
        int split=desc.indexOf("；成品检查：");
        if(split>=0) desc=desc.substring(0,split);
        return Optional.of(new com.formacraft.common.build.GeneratedStructure(original.getOwner(),original.getOrigin(),
                desc+"；局部修复："+trial.action()+(current.courtyard()?"，该类剩余缺口 "+trial.remaining()+" 格":rechecked.before().summary()),finalCells)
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
