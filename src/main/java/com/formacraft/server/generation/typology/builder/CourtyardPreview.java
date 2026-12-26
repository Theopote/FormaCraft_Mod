package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.GeometrySource;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.preview.HallFeedback;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import java.util.List;

/** Carry only the route layout through conversion. Recheck final writes on the server. */
final class CourtyardPreview {
    private CourtyardPreview() {}

    record Reference(CourtyardCirculation.Layout layout,BlockPos offset,BlockPos start)
            implements GeometrySource.PreviewData {
        Instance at(BlockPos anchor) {
            return new Instance(layout,anchor.subtract(offset),start);
        }
    }

    record Instance(CourtyardCirculation.Layout layout,BlockPos origin,BlockPos start) {}

    static String attach(CourtyardCirculation routes,List<PlannedBlock> blocks,BlockPos origin,BlockPos start) {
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
            var ref=new Reference(layout,cell.getPos().subtract(origin),start);
            var source=old==null ? new GeometrySource(null,null,null,null,null,"COURTYARD_PREVIEW",ref)
                    : new GeometrySource(old.componentPath(),old.slotId(),old.node(),old.instance(),old.path(),old.producer(),ref);
            blocks.set(i,new PlannedBlock(cell.getPos(),cell.getTargetState(),source));
        }
        return result.summary();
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
        return result;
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
