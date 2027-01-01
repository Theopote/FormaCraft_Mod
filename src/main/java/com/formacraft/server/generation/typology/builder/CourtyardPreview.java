package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.preview.HallFeedback;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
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
        SUPPORT("回廊支承"), BEAM("回廊横梁"), TILE("回廊屋面"), RIDGE("回廊屋脊"),
        FOOTING("柱下基础"), PLINTH("台基内部"),
        POST("房屋柱身及柱脚"), EAVE("檐下支承"), EAVE_RING("檐下梁枋"),
        MAIN("房屋正脊"), DESCENDING("房屋垂脊"), CORNER("房屋戗脊"), ROOM("房屋屋面或山面");
        final String label;
        Part(String label) { this.label=label; }
    }

    // Shared by all preview anchors. Identity avoids hashing every roof cell per anchor.
    static final class Coverage {
        private final java.util.Map<BlockPos,Part> expected;
        private final java.util.Set<BlockPos> designedFrame;
        private final java.util.Map<BlockPos,BlockState> originals;

        Coverage(java.util.Map<BlockPos,Part> targets) {
            this(targets,List.of(),BlockPos.ORIGIN);
        }

        Coverage(java.util.Map<BlockPos,Part> targets,List<PlannedBlock> blocks,BlockPos origin) {
            // Record the final authored state, never a later preview replacement.
            var states=new java.util.LinkedHashMap<BlockPos,BlockState>();
            var shapes=new java.util.HashMap<BlockState,Boolean>();
            for(var cell:blocks) {
                var offset=cell.getPos().subtract(origin);
                if(!targets.containsKey(offset)) continue;
                var state=cell.getTargetState();
                if(state.isAir() || !shapes.computeIfAbsent(state,HallGeometryAudit::hasStructureShape))
                    states.remove(offset);
                else states.put(offset,state);
            }
            originals=java.util.Collections.unmodifiableMap(states);
            expected=new java.util.LinkedHashMap<>(targets);
            designedFrame=reachableFrame(null);
        }

        java.util.Map<BlockPos,BlockState> originals() { return originals; }
        Part part(BlockPos offset) { return expected.get(offset); }

        // Follow only designed seats. An open span does not require a new post.
        boolean supportedForRepair(BlockPos pos,BlockPos origin,java.util.Map<BlockPos,PlannedBlock> current,
                                   java.util.Set<BlockPos> staged) {
            var upper=originals.get(pos);
            while(pos.getY()>0) {
                var down=pos.down();
                var below=expected.get(down);
                if(below==null) break;
                boolean required=switch(expected.get(pos)) {
                    case SUPPORT -> below==Part.SUPPORT;
                    case FOOTING,PLINTH -> below==Part.FOOTING || below==Part.PLINTH;
                    case POST,EAVE_RING -> below==Part.POST || below==Part.FOOTING;
                    case EAVE,ROOM,MAIN,DESCENDING,CORNER -> below==Part.EAVE || below==Part.EAVE_RING;
                    case TILE -> below==Part.BEAM;
                    case RIDGE -> below==Part.TILE || below==Part.SUPPORT;
                    case BEAM -> false;
                };
                if(!required) break;
                var cell=current.get(origin.add(down));
                if(cell==null) return false;
                var lower=staged.contains(down)?originals.get(down):cell.getTargetState();
                if(lower.isAir() || !verticalContact(boxes(lower),boxes(upper))) return false;
                if((below==Part.FOOTING || below==Part.PLINTH) && !TailiangTimberHallBuilder.fullCell(lower))
                    return false;
                pos=down;
                upper=lower;
            }
            return pos.getY()!=0 || boxes(upper).stream().anyMatch(box->box.minY<=0 && box.maxY>0);
        }

        // Walk the proposed frame before cutting a batch. Discovery order keeps each
        // restored member attached to a seat or an earlier member, even around turns.
        List<BlockPos> repairOrder(BlockPos origin,java.util.Map<BlockPos,PlannedBlock> current,
                                   java.util.Set<BlockPos> staged) {
            var geometry=new java.util.HashMap<BlockPos,List<Box>>();
            var cache=new java.util.HashMap<BlockState,List<Box>>();
            for(var pos:designedFrame) {
                var cell=current.get(origin.add(pos));
                if(cell==null) continue;
                var state=staged.contains(pos)?originals.get(pos):cell.getTargetState();
                if(state.isAir()) continue;
                if(expected.get(pos)==Part.FOOTING && !TailiangTimberHallBuilder.fullCell(state)) continue;
                var shape=cache.computeIfAbsent(state,Coverage::boxes);
                if(shape.isEmpty() || (pos.getY()==0 && shape.stream().noneMatch(box->box.minY<=0 && box.maxY>0))) continue;
                geometry.put(pos,shape);
            }
            var reached=reachableFrame(geometry);
            var result=new java.util.ArrayList<BlockPos>();
            for(var pos:reached) if(staged.contains(pos)) result.add(pos);
            for(var pos:staged) {
                if(designedFrame.contains(pos)) continue;
                var below=pos.down();
                if(expected.get(pos)==Part.RIDGE && expected.get(below)==Part.TILE) below=below.down();
                if(designedFrame.contains(below) && !reached.contains(below)) continue;
                result.add(pos);
            }
            return result;
        }

        // Posts only transfer upward. Beams spread support sideways, never back from tiles.
        private java.util.Set<BlockPos> reachableFrame(java.util.Map<BlockPos,List<Box>> geometry) {
            var queue=new java.util.ArrayDeque<BlockPos>();
            var seen=new java.util.LinkedHashSet<BlockPos>();
            expected.forEach((pos,part)->{
                if((part==Part.POST || part==Part.FOOTING || part==Part.SUPPORT) && pos.getY()==0
                        && (geometry==null || geometry.containsKey(pos))) {
                    queue.add(pos);
                    seen.add(pos);
                }
            });
            while(!queue.isEmpty()) {
                var from=queue.remove();
                var part=expected.get(from);
                for(var dir:FRAME_DIRECTIONS) {
                    boolean up=dir==Direction.UP;
                    if((part==Part.POST || part==Part.FOOTING) && !up) continue;
                    var to=from.offset(dir);
                    if(seen.contains(to)) continue;
                    var next=expected.get(to);
                    if(part==Part.SUPPORT || part==Part.BEAM) {
                        if(up) {
                            if(part!=Part.SUPPORT || next!=Part.SUPPORT
                                    || to.getY()>ChineseCourtyardGalleryGenerator.BEAM_Y) continue;
                        } else if(!beamAt(from) || !beamAt(to)) continue;
                    } else if(part==Part.FOOTING) {
                        if(next!=Part.FOOTING && next!=Part.POST) continue;
                    } else if(part==Part.POST) {
                        if(next!=Part.POST && next!=Part.EAVE_RING) continue;
                    } else if(next!=Part.EAVE && !(part==Part.EAVE_RING && next==Part.EAVE_RING)) continue;
                    if(geometry!=null) {
                        var a=geometry.get(from);
                        var b=geometry.get(to);
                        if(b==null) continue;
                        if(up) {
                            if(!verticalContact(a,b)) continue;
                        } else {
                            boolean positive=dir.getOffsetX()+dir.getOffsetZ()>0;
                            if(!sideContact(positive?a:b,positive?b:a,dir.getOffsetX()!=0)) continue;
                        }
                    }
                    seen.add(to);
                    queue.add(to);
                }
            }
            return seen;
        }

        private static final Direction[] FRAME_DIRECTIONS={
                Direction.UP,Direction.EAST,
                Direction.WEST,Direction.NORTH,
                Direction.SOUTH};

        private static boolean verticalContact(List<Box> lower,List<Box> upper) {
            for(var a:lower) if(a.maxY>=1 && a.minY<1)
                for(var b:upper) if(b.minY<=0 && b.maxY>0
                        && Math.min(a.maxX,b.maxX)>Math.max(a.minX,b.minX)
                        && Math.min(a.maxZ,b.maxZ)>Math.max(a.minZ,b.minZ)) return true;
            return false;
        }

        String check(List<PlannedBlock> blocks,BlockPos origin,List<HallFeedback.Note> notes,int index) {
            return check(blocks,origin,notes,index,null);
        }

        String check(List<PlannedBlock> blocks,BlockPos origin,List<HallFeedback.Note> notes,int index,
                     List<java.util.Set<BlockPos>> faults) {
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
            var partial=new java.util.EnumMap<Part,java.util.List<BlockPos>>(Part.class);
            var full=new java.util.HashMap<BlockState,Boolean>();
            var shapes=new java.util.HashMap<BlockState,Boolean>();
            var boxes=new java.util.HashMap<BlockState,List<Box>>();
            var offGrade=new java.util.LinkedHashSet<BlockPos>();
            var postBroken=new java.util.LinkedHashSet<BlockPos>();
            var broken=new java.util.LinkedHashSet<BlockPos>();
            var thin=new java.util.LinkedHashSet<BlockPos>();
            var eaveBroken=new java.util.LinkedHashSet<BlockPos>();
            var eaveThin=new java.util.LinkedHashSet<BlockPos>();
            var eaveSeparated=new java.util.LinkedHashSet<BlockPos>();
            expected.forEach((pos,part)->{
                var state=present.get(pos);
                if(state==null) gaps.computeIfAbsent(part,k->new java.util.ArrayList<>()).add(origin.add(pos));
                else if(!shapes.computeIfAbsent(state,HallGeometryAudit::hasStructureShape))
                    invalid.computeIfAbsent(part,k->new java.util.ArrayList<>()).add(origin.add(pos));
                else if(part==Part.PLINTH || part==Part.FOOTING) {
                    if(!full.computeIfAbsent(state,TailiangTimberHallBuilder::fullCell))
                        partial.computeIfAbsent(part,k->new java.util.ArrayList<>()).add(origin.add(pos));
                }
                else if(part==Part.POST) {
                    // Grade is the authored courtyard plane, not a claim about terrain beneath it.
                    if(pos.getY()==0 && boxes.computeIfAbsent(state,Coverage::boxes).stream()
                            .noneMatch(box->box.minY<=0 && box.maxY>0)) offGrade.add(origin.add(pos));
                    var above=present.get(pos.up());
                    if(above!=null && shapes.computeIfAbsent(above,HallGeometryAudit::hasStructureShape)) {
                        var lower=boxes.computeIfAbsent(state,Coverage::boxes);
                        var upper=boxes.computeIfAbsent(above,Coverage::boxes);
                        if(!verticalContact(lower,upper))
                            postBroken.add(origin.add(lower.stream().anyMatch(box->box.maxY>=1)?pos.up():pos));
                    }
                }
                else if((part==Part.SUPPORT && expected.get(pos.up())==Part.SUPPORT)
                        || (part==Part.EAVE && eaveSeat(expected.get(pos.up())))) {
                    var above=present.get(pos.up());
                    if(above==null || !shapes.computeIfAbsent(above,HallGeometryAudit::hasStructureShape)) return;
                    var lower=boxes.computeIfAbsent(state,Coverage::boxes);
                    var upper=boxes.computeIfAbsent(above,Coverage::boxes);
                    if(part==Part.EAVE) checkJoint(origin.add(pos),lower,upper,eaveBroken,eaveThin);
                    else checkJoint(origin.add(pos),lower,upper,broken,thin);
                }
            });
            var separated=new java.util.LinkedHashSet<BlockPos>();
            expected.forEach((pos,part)->{
                boolean eave=part==Part.EAVE || part==Part.EAVE_RING;
                if(!eave && !beamAt(pos)) return;
                var state=present.get(pos);
                if(state==null || !Boolean.TRUE.equals(shapes.get(state))) return;
                var first=boxes.computeIfAbsent(state,Coverage::boxes);
                for(int axis=0;axis<2;axis++) {
                    boolean alongX=axis==0;
                    var next=alongX?pos.east():pos.south();
                    if(eave) {
                        var adjacent=expected.get(next);
                        if(adjacent!=Part.EAVE && adjacent!=Part.EAVE_RING) continue;
                    } else if(!beamAt(next)) continue;
                    var other=present.get(next);
                    if(other==null || !Boolean.TRUE.equals(shapes.get(other))) continue;
                    if(!sideContact(first,boxes.computeIfAbsent(other,Coverage::boxes),alongX)) {
                        var joints=eave?eaveSeparated:separated;
                        joints.add(origin.add(pos));
                        joints.add(origin.add(next));
                    }
                }
            });
            thin.removeAll(broken);
            eaveThin.removeAll(eaveBroken);
            var frame=new java.util.HashMap<BlockPos,List<Box>>();
            for(var pos:designedFrame) {
                var state=present.get(pos);
                if(pos.getY()==0 && offGrade.contains(origin.add(pos))) continue;
                if(expected.get(pos)==Part.FOOTING && !Boolean.TRUE.equals(full.get(state))) continue;
                if(state!=null && Boolean.TRUE.equals(shapes.get(state)))
                    frame.put(pos,boxes.computeIfAbsent(state,Coverage::boxes));
            }
            var reached=reachableFrame(frame);
            var detached=new java.util.LinkedHashSet<BlockPos>();
            expected.forEach((pos,part)->{
                if(part!=Part.POST && part!=Part.FOOTING && part!=Part.SUPPORT && frame.containsKey(pos) && !reached.contains(pos))
                    detached.add(origin.add(pos));
            });
            // Compare all locations before display sampling or truncation.
            if(faults!=null) {
                faults.addAll(List.of(detached,offGrade,postBroken,separated,broken,eaveSeparated,eaveBroken,thin,eaveThin));
                for(var category:List.of(gaps,partial,invalid)) {
                    var points=new java.util.HashSet<BlockPos>();
                    category.values().forEach(points::addAll);
                    faults.add(points);
                }
            }
            return contactNote(detached,"梁架或檐下支承未连到柱脚或基础，涉及",true,notes,index)
                    +contactNote(offGrade,"柱脚未接触院坪基准面",true,notes,index)
                    +contactNote(postBroken,"房屋柱身上下未接触",true,notes,index)
                    +contactNote(separated,"回廊横梁侧面未接触，涉及",true,notes,index)
                    +contactNote(broken,"回廊支承上下未接触",true,notes,index)
                    +contactNote(eaveSeparated,"檐下支承侧面未接触，涉及",true,notes,index)
                    +contactNote(eaveBroken,"檐下支承上下未接触",true,notes,index)
                    +contactNote(thin,"回廊支承接触面较窄，请复核",false,notes,index)
                    +contactNote(eaveThin,"檐下支承接触面较窄，请复核",false,notes,index)
                    +describe(gaps,"缺口",notes,index)+describe(partial,"未填满",notes,index)
                    +describe(invalid,"位置无碰撞体",notes,index);
        }

        private static boolean eaveSeat(Part part) {
            return part==Part.EAVE || part==Part.ROOM || part==Part.MAIN
                    || part==Part.DESCENDING || part==Part.CORNER;
        }

        private boolean beamAt(BlockPos pos) {
            var part=expected.get(pos);
            return part==Part.BEAM || (part==Part.SUPPORT && pos.getY()==ChineseCourtyardGalleryGenerator.BEAM_Y);
        }

        // Travel east or south once per joint. Edge-only overlap does not join two members.
        private static boolean sideContact(List<Box> first,List<Box> second,boolean alongX) {
            for(var a:first) {
                if((alongX?a.maxX:a.maxZ)<1) continue;
                for(var b:second) {
                    if((alongX?b.minX:b.minZ)>0) continue;
                    if(Math.min(a.maxY,b.maxY)<=Math.max(a.minY,b.minY)) continue;
                    if(alongX ? Math.min(a.maxZ,b.maxZ)>Math.max(a.minZ,b.minZ)
                              : Math.min(a.maxX,b.maxX)>Math.max(a.minX,b.minX)) return true;
                }
            }
            return false;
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
            String text=label+" "+points.size()+" 格";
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
        loadRoutes(routes,blocks,origin);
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

    static java.util.Map<String,Integer> accessLevels(Instance court,List<PlannedBlock> blocks) {
        var routes=court.layout().fresh();
        loadRoutes(routes,blocks,court.origin());
        return routes.accessLevels(new CourtyardCirculation.Point(court.start().getX(),0,court.start().getZ()));
    }

    private static void loadRoutes(CourtyardCirculation routes,List<PlannedBlock> blocks,BlockPos origin) {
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
                // Flat landings need a complete walking surface, not a full cube.
                // Only upright steps above may connect different elevations.
                boolean floor = y <= 2 && !state.isAir()
                        && solidFloors.computeIfAbsent(state,HallGeometryAudit::levelFloor);
                routes.write(p,state.isAir(),floor,0,0);
            }
        }
    }
}
