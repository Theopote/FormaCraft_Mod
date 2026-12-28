package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.preview.HallFeedback;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import java.util.List;

/** Carry the route layout and structural targets through conversion. Recheck final writes on the server. */
final class CourtyardPreview {
    private CourtyardPreview() {}

    record Reference(CourtyardCirculation.Layout layout,BlockPos offset,BlockPos start,Coverage coverage)
            implements GeometrySource.PreviewData {
        Instance at(BlockPos anchor) {
            return new Instance(layout,anchor.subtract(offset),start,coverage);
        }
    }

    record Instance(CourtyardCirculation.Layout layout,BlockPos origin,BlockPos start,Coverage coverage) {}

    static String attach(CourtyardCirculation routes,List<PlannedBlock> blocks,BlockPos origin,BlockPos start) {
        return attach(routes,blocks,origin,start,new Coverage(java.util.Map.of()));
    }

    static String attach(CourtyardCirculation routes,List<PlannedBlock> blocks,BlockPos origin,BlockPos start,
                         Coverage coverage) {
        var result=inspect(routes,blocks,origin,start,true);
        var layout=routes.layout();
        var anchors=new CourtyardAnchors(layout.width(),layout.depth());
        var visited=new java.util.HashSet<BlockPos>();
        for(int i=blocks.size()-1;i>=0;i--) {
            var cell=blocks.get(i);
            if(!visited.add(cell.getPos()) || cell.getTargetState().isAir()) continue;
            var old=cell.getSource();
            if(old!=null && old.previewData()!=null) continue;
            var pos=cell.getPos();
            anchors.consider(i,pos.getX()-origin.getX(),pos.getY()-origin.getY(),pos.getZ()-origin.getZ());
        }
        for(int i:anchors.selected()) {
            var cell=blocks.get(i);
            var old=cell.getSource();
            var ref=new Reference(layout,cell.getPos().subtract(origin),start,coverage);
            var source=old==null ? new GeometrySource(null,null,null,null,null,"COURTYARD_PREVIEW",ref)
                    : new GeometrySource(old.componentPath(),old.slotId(),old.node(),old.instance(),old.path(),old.producer(),ref);
            blocks.set(i,new PlannedBlock(cell.getPos(),cell.getTargetState(),source));
        }
        return result.summary()+coverage.check(blocks,origin,null,0);
    }

    static CourtyardCirculation.Inspection review(List<PlannedBlock> blocks,Instance ref,
                                                  List<HallFeedback.Note> notes,int index) {
        BlockPos origin=ref.origin();
        var result=inspect(ref.layout().fresh(),blocks,origin,ref.start(),false);
        var unresolved=new java.util.LinkedHashSet<>(result.blocked());
        for(var marker:result.markers()) {
            var p=marker.position();
            String rooms=marker.rooms().getFirst()+(marker.rooms().size()>1?"等"+marker.rooms().size()+"处":"");
            notes.add(new HallFeedback.Note(true,"院落"+index+" · "+rooms+" · "+marker.advice(),
                    List.of(origin.add(p.x(),p.y(),p.z()))));
            unresolved.removeAll(marker.rooms());
        }
        if(!unresolved.isEmpty()) notes.add(new HallFeedback.Note(true,
                "院落"+index+" · 未定位单一障碍："+String.join("、",unresolved),List.of()));
        ref.coverage().check(blocks,origin,notes,index);
        return result;
    }

    enum Part {
        SUPPORT("回廊支承"), TILE("回廊屋面"), RIDGE("回廊屋脊"),
        MAIN("房屋正脊"), DESCENDING("房屋垂脊"), CORNER("房屋戗脊"), ROOM("房屋屋面或山面");
        final String label;
        Part(String label) { this.label=label; }
    }

    // Shared by all preview anchors. Identity avoids hashing every roof cell per anchor.
    static final class Coverage {
        private final java.util.Map<BlockPos,Part> expected;
        Coverage(java.util.Map<BlockPos,Part> targets) {
            expected=new java.util.LinkedHashMap<>(targets);
        }

        String check(List<PlannedBlock> blocks,BlockPos origin,List<HallFeedback.Note> notes,int index) {
            if(expected.isEmpty()) return "";
            var present=new java.util.HashMap<BlockPos,BlockState>();
            for(var cell:blocks) {
                if(cell==null) continue;
                var pos=cell.getPos().subtract(origin);
                if(!expected.containsKey(pos)) continue;
                if(cell.getTargetState().isAir()) present.remove(pos);
                else present.put(pos,cell.getTargetState());
            }
            var gaps=new java.util.EnumMap<Part,java.util.List<BlockPos>>(Part.class);
            var invalid=new java.util.EnumMap<Part,java.util.List<BlockPos>>(Part.class);
            var shapes=new java.util.HashMap<BlockState,Boolean>();
            var boxes=new java.util.HashMap<BlockState,List<Box>>();
            var broken=new java.util.LinkedHashSet<BlockPos>();
            var thin=new java.util.LinkedHashSet<BlockPos>();
            expected.forEach((pos,part)->{
                var state=present.get(pos);
                if(state==null) gaps.computeIfAbsent(part,k->new java.util.ArrayList<>()).add(origin.add(pos));
                else if(!shapes.computeIfAbsent(state,HallGeometryAudit::hasStructureShape))
                    invalid.computeIfAbsent(part,k->new java.util.ArrayList<>()).add(origin.add(pos));
                else if(part==Part.SUPPORT && expected.get(pos.up())==Part.SUPPORT) {
                    var above=present.get(pos.up());
                    if(above==null || !shapes.computeIfAbsent(above,HallGeometryAudit::hasStructureShape)) return;
                    var lower=boxes.computeIfAbsent(state,Coverage::boxes);
                    var upper=boxes.computeIfAbsent(above,Coverage::boxes);
                    checkJoint(origin.add(pos),lower,upper,broken,thin);
                }
            });
            thin.removeAll(broken);
            return contactNote(broken,"上下未接触",true,notes,index)
                    +contactNote(thin,"接触面较窄，请复核",false,notes,index)
                    +describe(gaps,"缺口",notes,index)+describe(invalid,"位置无碰撞体",notes,index);
        }

        private static List<Box> boxes(BlockState state) {
            return state.getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN).getBoundingBoxes();
        }

        // Check the shared horizontal plane, not the bounding box of the whole stair.
        private static void checkJoint(BlockPos base,List<Box> lower,List<Box> upper,
                                       java.util.Set<BlockPos> broken,java.util.Set<BlockPos> thin) {
            double x0=1,z0=1,x1=0,z1=0;
            boolean reachesTop=false;
            for(var a:lower) {
                if(a.maxY<1 || a.minY>=1) continue;
                reachesTop=true;
                for(var b:upper) {
                    if(b.minY>0 || b.maxY<=0) continue;
                    double left=Math.max(a.minX,b.minX),right=Math.min(a.maxX,b.maxX);
                    double near=Math.max(a.minZ,b.minZ),far=Math.min(a.maxZ,b.maxZ);
                    if(left>=right || near>=far) continue;
                    x0=Math.min(x0,left);
                    x1=Math.max(x1,right);
                    z0=Math.min(z0,near);
                    z1=Math.max(z1,far);
                }
            }
            if(x1<=x0 || z1<=z0) {
                broken.add(reachesTop?base.up():base);
            } else if(x1-x0<=0.25 && z1-z0<=0.25) {
                // Point to the narrow member, once even when both ends are narrow.
                boolean narrowBelow=lower.stream().filter(b->b.maxY>=1 && b.minY<1)
                        .allMatch(b->b.maxX-b.minX<=0.25 && b.maxZ-b.minZ<=0.25);
                thin.add(narrowBelow?base:base.up());
            }
        }

        private static String contactNote(java.util.Set<BlockPos> points,String label,boolean priority,
                                          List<HallFeedback.Note> notes,int index) {
            if(points.isEmpty()) return "";
            String text="回廊支承"+label+" "+points.size()+" 格";
            if(notes!=null) notes.add(new HallFeedback.Note(priority,"院落"+index+" · "+text,
                    points.stream().limit(HallFeedback.MAX_POINTS).toList()));
            return "；"+text;
        }

        private static String describe(java.util.Map<Part,List<BlockPos>> issues,String label,
                                       List<HallFeedback.Note> notes,int index) {
            var summary=new StringBuilder();
            issues.forEach((part,points)->{
                String text=part.label+label+" "+points.size()+" 格";
                summary.append("；").append(text);
                if(notes!=null) notes.add(new HallFeedback.Note(true,"院落"+index+" · "+text,
                        points.stream().limit(HallFeedback.MAX_POINTS).toList()));
            });
            return summary.toString();
        }
    }

    private static CourtyardCirculation.Inspection inspect(CourtyardCirculation routes,List<PlannedBlock> blocks,
                                       BlockPos origin,BlockPos start,boolean describe) {
        var solidFloors=new java.util.HashMap<BlockState,Boolean>();
        for(var cell:blocks) {
            if(cell==null) continue;
            BlockPos pos=cell.getPos();
            int y=pos.getY()-origin.getY();
            if(y<0 || y>4) continue;
            var p=new CourtyardCirculation.Point(pos.getX()-origin.getX(),y,pos.getZ()-origin.getZ());
            if(!routes.inBounds(p.x(),p.z())) continue;
            BlockState state=cell.getTargetState();
            if(state.getBlock() instanceof net.minecraft.block.StairsBlock
                    && state.get(net.minecraft.state.property.Properties.BLOCK_HALF)==net.minecraft.block.enums.BlockHalf.BOTTOM) {
                var uphill=state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING);
                routes.write(p,false,true,uphill.getOffsetX(),uphill.getOffsetZ());
            } else {
                boolean floor=y<=2 && !state.isAir() && solidFloors.computeIfAbsent(state,
                        st->net.minecraft.block.Block.isShapeFullCube(st.getCollisionShape(
                                net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN)));
                routes.write(p,state.isAir(),floor,0,0);
            }
        }
        return routes.inspect(new CourtyardCirculation.Point(start.getX(),0,start.getZ()),point->{
            if(!describe) return "";
            // Resolve only verified locations, respecting later cuts and replacements.
            BlockPos target=origin.add(point.x(),point.y(),point.z());
            var it=blocks.listIterator(blocks.size());
            while(it.hasPrevious()) {
                var cell=it.previous();
                if(cell.getPos().equals(target))
                    return net.minecraft.registry.Registries.BLOCK.getId(cell.getTargetState().getBlock()).toString();
            }
            return "";
        });
    }

}
