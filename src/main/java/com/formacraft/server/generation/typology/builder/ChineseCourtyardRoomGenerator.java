package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.generation.structure.ChineseHallRoofGenerator;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

/** Compact courtyard rooms, not a reconstruction of historic official timber construction. */
public final class ChineseCourtyardRoomGenerator {
    private ChineseCourtyardRoomGenerator() {}

    public record Options(String roofType,int rise,int overhang,int curve,int lift,
                          BlockState wall,BlockState roof,BlockState floor,BlockState foundation,
                          BlockState pillar,BlockState beam,BlockState window,int plinthHeight,BlockState stair,
                          BlockState pillarBase,BlockState frame,BlockState threshold,
                          BlockState plinthEdge,BlockState apron,int facadeBays,
                          BlockState panel,BlockState bracket,BlockState trim,BlockState ridge,
                          boolean includeGableTrim,boolean includeBargeboards) {
        int resolvedRise(int depth) {
            return rise==0 ? Math.clamp((depth-1)/2,3,8) : rise;
        }

        int ridgeY(int depth,int beamY) {
            return plinthHeight+beamY+1+resolvedRise(depth);
        }

        Options withMainRidgeAbove(int depth,int secondaryY,int beamY) {
            if(rise!=0 || ridgeY(depth,beamY)>secondaryY) return this;
            int adjusted=Math.min(8,secondaryY+1-plinthHeight-beamY-1);
            return new Options(roofType,adjusted,overhang,curve,lift,wall,roof,floor,foundation,
                    pillar,beam,window,plinthHeight,stair,pillarBase,frame,threshold,plinthEdge,apron,
                    facadeBays,panel,bracket,trim,ridge,includeGableTrim,includeBargeboards);
        }
    }

    public static Options options(Map<String,Object> params,BlockState wall,BlockState roof,
                                  BlockState floor,BlockState foundation) {
        Set<String> allowed=Set.of("includeGableTrim","includeBargeboards","trim_block","ridge_block","facadeBays","panel_block","bracket_stair_block","pillar_base_block","door_frame_block","threshold_block",
                "plinth_edge_block","apron_block","plinthHeight","stair_block","roofType","roofRise","roofOverhang","roofCurve","roofCornerLift",
                "wall_block","roof_block","floor_block","foundation_block","pillar_block","beam_block","window_block");
        for(String key:params.keySet()) if(!allowed.contains(key))
            throw new IllegalArgumentException("不支持的院落分房参数："+key);
        String form=ChineseHallRoofGenerator.normalize(String.valueOf(params.getOrDefault("roofType","ying_shan")));
        int rise=integer(params,"roofRise",0,3,18);
        int e=integer(params,"roofOverhang",1,0,3),curve=integer(params,"roofCurve",0,0,100),lift=integer(params,"roofCornerLift",0,0,3);
        if(lift>0 && (e==0||form.equals("ying_shan")||form.equals("xuan_shan")))
            throw new IllegalArgumentException("院落翘角需要有出檐的歇山或庑殿屋顶");
        BlockState stair=material(params,"stair_block",Blocks.STONE_BRICK_STAIRS.getDefaultState());
        if (!(stair.getBlock() instanceof net.minecraft.block.StairsBlock))
            throw new IllegalArgumentException("stair_block 必须为楼梯方块");
        int bays=integer(params,"facadeBays",0,1,5);
        if (bays!=0 && bays%2==0) throw new IllegalArgumentException("facadeBays 仅支持 1、3 或 5");
        var bracket=material(params,"bracket_stair_block",null);
        if (bracket!=null && !(bracket.getBlock() instanceof net.minecraft.block.StairsBlock))
            throw new IllegalArgumentException("bracket_stair_block 必须为楼梯方块");
        BlockState roomFloor=fullBlock(params,"floor_block",floor,"room.");
        BlockState roomFoundation=fullBlock(params,"foundation_block",foundation,"room.");
        return new Options(form,rise,e,curve,lift,material(params,"wall_block",wall),material(params,"roof_block",roof),
                roomFloor,roomFoundation,
                material(params,"pillar_block",Blocks.DARK_OAK_LOG.getDefaultState()),
                material(params,"beam_block",Blocks.DARK_OAK_LOG.getDefaultState()),
                material(params,"window_block",Blocks.OAK_FENCE.getDefaultState()),integer(params,"plinthHeight",0,0,2),stair,
                solidDetail(params,"pillar_base_block",null),solidDetail(params,"door_frame_block",null),
                solidDetail(params,"threshold_block",roomFloor),solidDetail(params,"plinth_edge_block",null),
                solidDetail(params,"apron_block",null),bays,
                solidDetail(params,"panel_block",null),bracket,
                solidDetail(params,"trim_block",Blocks.DARK_OAK_PLANKS.getDefaultState()),
                solidDetail(params,"ridge_block",null),
                detailEnabled(params,"includeGableTrim"),detailEnabled(params,"includeBargeboards"));
    }

    private static boolean detailEnabled(Map<String,Object> params,String key) {
        if (params.getOrDefault(key,false) instanceof Boolean enabled) return enabled;
        throw new IllegalArgumentException(key+" 必须为布尔值");
    }

    // Paths, thresholds and the two stair lanes all use integer top elevations.
    static BlockState fullBlock(Map<String,Object> params,String key,BlockState fallback,String scope) {
        BlockState state=material(params,key,fallback);
        if (!net.minecraft.block.Block.isShapeFullCube(state.getCollisionShape(
                net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN)))
            throw new IllegalArgumentException("E_MATERIAL_INVALID: "+scope+key+"="+Registries.BLOCK.getId(state.getBlock())
                    +" 需要完整碰撞体方块");
        return state;
    }

    private static BlockState solidDetail(Map<String,Object> params,String key,BlockState fallback) {
        if (!params.containsKey(key)) return fallback;
        return fullBlock(params,key,fallback,"room.");
    }

    private static int integer(Map<String,Object> params,String key,int fallback,int min,int max) {
        if(!params.containsKey(key)) return fallback;
        try {
            double value=Double.parseDouble(String.valueOf(params.get(key)));
            if(!Double.isFinite(value)||value!=Math.rint(value)||value<min||value>max) throw new NumberFormatException();
            return (int)value;
        } catch(NumberFormatException ex) { throw new IllegalArgumentException("院落参数 "+key+" 必须为 "+min+"–"+max+" 的整数"); }
    }

    public static BlockState material(Map<String,Object> params,String key,BlockState fallback) {
        if(!params.containsKey(key)) return fallback;
        Identifier id=Identifier.tryParse(String.valueOf(params.get(key)));
        if(id==null||!Registries.BLOCK.containsId(id)) throw new IllegalArgumentException("E_MATERIAL_INVALID: "+key+"="+params.get(key));
        BlockState state=Registries.BLOCK.get(id).getDefaultState();
        if(state.isAir()||!state.getFluidState().isEmpty()) throw new IllegalArgumentException("E_MATERIAL_INVALID: "+key+"="+id);
        return state;
    }

    /** Width/depth are the world-axis rectangle, including its shared ground floor. */
    public static List<PlannedBlock> generate(int width, int depth, Direction facing, boolean gate,
                                            BlockPos corner, BlockState wall, BlockState roof,
                                            BlockState floor, BlockState foundation) {
        return generate(width,depth,facing,gate,corner,options(Map.of(),wall,roof,floor,foundation));
    }

    public static List<PlannedBlock> generate(int width,int depth,Direction facing,boolean gate,BlockPos corner,Options options) {
        return generateRoom(width,depth,facing,gate,corner,options,5,null);
    }

    public static List<PlannedBlock> generate(int width,int depth,Direction facing,String role,BlockPos corner,Options options) {
        return generate(width,depth,facing,role,corner,options,6);
    }

    static List<PlannedBlock> generate(int width,int depth,Direction facing,String role,BlockPos corner,
                                       Options options,int mainBeamY) {
        return generate(width,depth,facing,role,corner,options,mainBeamY,null);
    }

    static List<PlannedBlock> generate(int width,int depth,Direction facing,String role,BlockPos corner,
                                       Options options,int mainBeamY,java.util.function.BiConsumer<BlockPos,CourtyardPreview.Part> roofTarget) {
        return generateRoom(width,depth,facing,"gate_house".equals(role),corner,options,
                "main_hall".equals(role)?mainBeamY:5,roofTarget);
    }

    private static List<PlannedBlock> generateRoom(int width,int depth,Direction facing,boolean gate,BlockPos corner,
                                                    Options options,int beamY,java.util.function.BiConsumer<BlockPos,CourtyardPreview.Part> roofTarget) {
        int roofY = beamY + 1;
        BlockState wall=options.wall(),roof=options.roof(),floor=options.floor(),foundation=options.foundation();
        if (width < 7 || depth < 7) throw new IllegalArgumentException("院落木构单体宽深至少为7格");
        boolean swapped = facing.getAxis() == Direction.Axis.X;
        int w = swapped ? depth : width, d = swapped ? width : depth;
        int[] axes = HallBayGrid.courtyardFacadeAxes(w,beamY>=6,options.facadeBays());
        BlockState wood = options.pillar();
        BlockState beamX = options.beam().contains(Properties.AXIS)?options.beam().with(Properties.AXIS, Direction.Axis.X):options.beam();
        BlockState beamZ = options.beam().contains(Properties.AXIS)?options.beam().with(Properties.AXIS, Direction.Axis.Z):options.beam();
        var local = new ArrayList<PlannedBlock>();
        // Clear only this body's interior and roof cavity; never a neighboring room's envelope.
        int rise = options.resolvedRise(d);
        for (int x=0;x<w;x++) for (int z=0;z<d;z++) {
            add(local,x,0,z,(x==0||x==w-1||z==0||z==d-1)?foundation:floor);
            for (int y=1;y<=roofY+rise;y++) add(local,x,y,z,Blocks.AIR.getDefaultState());
            if (x==0||x==w-1||z==0||z==d-1)
                for (int y=1;y<beamY;y++) add(local,x,y,z,wall);
        }
        int postStart=local.size();
        // Matching front and rear axes; long side columns and beams share those walls.
        for (int x:axes) for (int z:new int[]{0,d-1})
            addColumn(local,x,z,beamY-1,wood,options.pillarBase());
        int[] sidePosts=HallBayGrid.courtyardSidePosts(d);
        // Corner posts already belong to the front and rear grids.
        for (int i=1;i<sidePosts.length-1;i++) for (int x:new int[]{0,w-1})
            addColumn(local,x,sidePosts[i],beamY-1,wood,options.pillarBase());
        int ringStart=local.size();
        addBeamRing(local,w,d,beamY,beamX,beamZ);
        int ringEnd=local.size();
        BlockState lattice = options.window();
        boolean framed=options.frame()!=null;
        BlockState bar=framed?options.frame():options.beam();
        if(bar.contains(Properties.AXIS)) bar=bar.with(Properties.AXIS,Direction.Axis.Y);
        int doorEnd=(facing==Direction.NORTH||facing==Direction.EAST)?w-w/2:w/2;
        for (int bay=0;bay<axes.length-1;bay++) {
            int left=axes[bay], right=axes[bay+1];
            boolean central=bay==(axes.length-1)/2;
            for (int z:new int[]{0,d-1}) {
                boolean opening=central && (gate || z==d-1);
                for(int x=left+1;x<right;x++) {
                    if(!HallBayGrid.courtyardInfill(x,left,right,doorEnd,opening,framed)) continue;
                    if (options.panel()!=null) add(local,x,1,z,options.panel());
                    boolean divider=HallBayGrid.courtyardWindowBar(x,left,right,doorEnd,opening,framed);
                    for(int y=2;y<=3;y++) add(local,x,y,z,divider?bar:lattice);
                }
                // A transom over the main entrance ties the lintel to the bay posts.
                // Leave the upper corners to the brackets, which are placed last.
                if (opening && !gate && beamY>=6) {
                    for (int x=left+1;x<right;x++) {
                        add(local,x,4,z,beamX);
                        boolean jamb=right-left>6 && (x==doorEnd-2 || x==doorEnd+1);
                        boolean divider=HallBayGrid.courtyardWindowBar(x,left,right,doorEnd,true,framed);
                        add(local,x,5,z,jamb || divider?bar:lattice);
                    }
                }
                if (options.bracket()!=null && right-left>=3) {
                    // A two-cell door can be off centre by half a block. Keep or omit both braces.
                    int margin = beamY-1==4 && options.frame()!=null ? 1 : 0;
                    if (opening && (left+1>=doorEnd-1-margin || right-1<=doorEnd+margin)) continue;
                    addBracePair(local,options.bracket(),left,right,z,beamY-1,true);
                }
            }
        }
        if (options.bracket()!=null) {
            for (int x:new int[]{0,w-1}) {
                for(int i=1;i<sidePosts.length;i++)
                    addBracePair(local,options.bracket(),sidePosts[i-1],sidePosts[i],x,beamY-1,false);
            }
        }
        // Mirror around the actual wall span (d-1), including even depths.
        int inset = Math.round((d-1)*0.25f);
        for (int z:new int[]{inset,d-1-inset}) for (int x:new int[]{0,w-1}) {
            if (options.panel()!=null) add(local,x,1,z,options.panel());
            for (int y=2;y<=3;y++) add(local,x,y,z,lattice);
        }
        // Two-cell opening also supports even-sized rooms and the shared compound axial path.
        for (int x=doorEnd-1;x<=doorEnd;x++) {
            int start=gate?0:d-1;
            for (int z=start;z<d;z++) {
                add(local,x,0,z,(z==0||z==d-1)?options.threshold():floor);
                for (int y=1;y<=3;y++) add(local,x,y,z,Blocks.AIR.getDefaultState());
                if (z==0||z==d-1) add(local,x,4,z,beamX);
            }
        }
        // The two jambs take precedence over small-bay lattice infill.
        if(options.frame()!=null) for(int z : gate ? new int[]{0,d-1} : new int[]{d-1}) {
            for(int x : new int[]{doorEnd-2,doorEnd+1})
                addColumn(local,x,z,4,options.frame(),options.pillarBase());
        }
        // Use the same facade-oriented roof and gable samples as timber halls.
        var roofBlocks = new ArrayList<PlannedBlock>();
        boolean gabled=options.roofType().equals("xuan_shan") || options.roofType().equals("xie_shan");
        List<BlockPos> boards=gabled && options.includeBargeboards() ? new ArrayList<>() : null;
        var ridges=roofTarget==null?null:new java.util.HashMap<BlockPos,ChineseHallRoofGenerator.Ridge>();
        ChineseHallRoofGenerator.hall(roofBlocks,w,d,roofY,options.roofType(),rise,
                new ChineseHallRoofGenerator.Shape(options.overhang(),options.curve(),options.lift()),roof,roof,wall,
                gabled && options.includeGableTrim()?options.trim():null,boards,options.ridge(),ridges);
        int roofStart=local.size();
        local.addAll(roofBlocks);
        if (options.bracket()!=null && options.overhang()>0) {
            int e=options.overhang();
            var edge=new CourtyardWingEdge(w,d,e);
            for (var block:roofBlocks) {
                if (block.getTargetState().isAir()) continue;
                var p=block.getPos();
                edge.sample(p.getX(),p.getY(),p.getZ());
            }
            if(options.lift()>0 && (options.roofType().equals("wu_dian") || options.roofType().equals("xie_shan"))) {
                var joint=beamX.contains(Properties.AXIS)?beamX.with(Properties.AXIS,Direction.Axis.Y):beamX;
                edge.corners(beamY,(x,y,z,axis)->add(local,x,y,z,
                        axis==Direction.Axis.X?beamX:axis==Direction.Axis.Z?beamZ:joint));
            }
            for (int side=0;side<2;side++) {
                for (int x:axes)
                    supportEave(local,new BlockPos(x,beamY,side==0?0:d-1),
                            side==0?Direction.NORTH:Direction.SOUTH,edge.end(side,x),options,beamZ,false);
                if (options.roofType().equals("ying_shan")) continue;
                boolean suspended=options.roofType().equals("xuan_shan");
                // Suspended gables also carry purlins above the two side windows.
                int[] stations=!suspended ? sidePosts : d%2==0
                        ? new int[]{0,inset,sidePosts[1],sidePosts[2],d-1-inset,d-1}
                        : new int[]{0,inset,sidePosts[1],d-1-inset,d-1};
                for (int z:stations)
                    supportEave(local,new BlockPos(side==0?0:w-1,beamY,z),
                            side==0?Direction.WEST:Direction.EAST,edge.side(side,z),options,beamX,suspended);
            }
        }
        int supportEnd=local.size();
        if (boards!=null && !boards.isEmpty()) {
            var occupied=new java.util.HashSet<BlockPos>();
            for (var block:local) if (!block.getTargetState().isAir()) occupied.add(block.getPos());
            // Classify only exposed steps so a hidden board cannot turn the grain below it.
            var visible=new java.util.LinkedHashSet<BlockPos>();
            for (var pos:boards) if (occupied.add(pos)) visible.add(pos);
            for (var pos:visible) {
                var state=options.trim();
                if (state.contains(Properties.AXIS))
                    state=state.with(Properties.AXIS,visible.contains(pos.up())?Direction.Axis.Y:Direction.Axis.Z);
                local.add(new PlannedBlock(pos,state));
            }
        }
        int height=options.plinthHeight();
        if (gate && height!=0) throw new IllegalArgumentException("贯通门楼须与院路齐平");
        var out = new ArrayList<PlannedBlock>(local.size()+width*depth*height);
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) for(int z=0;z<depth;z++) {
            var pos=corner.add(x,y,z);
            out.add(new PlannedBlock(pos,foundation));
            if(roofTarget!=null) roofTarget.accept(pos,CourtyardPreview.Part.PLINTH);
        }
        BlockRotation rotation=switch(facing) {
            case NORTH -> BlockRotation.CLOCKWISE_180;
            case EAST -> BlockRotation.COUNTERCLOCKWISE_90;
            case WEST -> BlockRotation.CLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
        for (int i=0;i<local.size();i++) {
            var block=local.get(i);
            var p=block.getPos(); int x=p.getX(), z=p.getZ();
            BlockPos world=switch(facing) {
                case NORTH -> corner.add(w-1-x,p.getY(),d-1-z);
                case EAST -> corner.add(z,p.getY(),w-1-x);
                case WEST -> corner.add(d-1-z,p.getY(),x);
                default -> corner.add(x,p.getY(),z);
            };
            if(roofTarget!=null && i>=roofStart && i<roofStart+roofBlocks.size() && !block.getTargetState().isAir())
                roofTarget.accept(world.up(height),switch(ridges.get(p)) {
                    case MAIN -> CourtyardPreview.Part.MAIN;
                    case DESCENDING -> CourtyardPreview.Part.DESCENDING;
                    case CORNER -> CourtyardPreview.Part.CORNER;
                    case null -> CourtyardPreview.Part.ROOM;
                });
            if(roofTarget!=null) {
                if(i>=postStart && i<ringStart && p.getY()==1) {
                    // Only the stack directly under a post anchors its load path.
                    for(int y=0;y<height;y++)
                        roofTarget.accept(world.down().up(y),CourtyardPreview.Part.FOOTING);
                    for(int y=0;y<beamY;y++)
                        roofTarget.accept(world.up(height-1+y),CourtyardPreview.Part.POST);
                }
                if(i>=ringStart && i<ringEnd)
                    roofTarget.accept(world.up(height),CourtyardPreview.Part.EAVE_RING);
                else if(i>=roofStart+roofBlocks.size() && i<supportEnd)
                    roofTarget.accept(world.up(height),CourtyardPreview.Part.EAVE);
            }
            out.add(new PlannedBlock(world.up(height),block.getTargetState().rotate(rotation)));
        }
        return out;
    }

    // The corner joint sits over a vertical post and receives beams from both axes.
    private static void addBeamRing(List<PlannedBlock> blocks,int width,int depth,int y,
                                    BlockState across,BlockState along) {
        var corner=across.contains(Properties.AXIS)?across.with(Properties.AXIS,Direction.Axis.Y):across;
        for(int x=0;x<width;x++) {
            var state=x==0 || x==width-1 ? corner : across;
            add(blocks,x,y,0,state);
            add(blocks,x,y,depth-1,state);
        }
        for(int z=1;z<depth-1;z++) {
            add(blocks,0,y,z,along);
            add(blocks,width-1,y,z,along);
        }
    }

    private static void supportEave(List<PlannedBlock> blocks,BlockPos post,Direction out,int bottom,
                                    Options options,BlockState beam,boolean suspended) {
        if (bottom<=post.getY()) return;
        int e=options.overhang();
        // A suspended gable carries horizontal purlins immediately below the slope.
        if (suspended) {
            var root=post.up(bottom-1-post.getY());
            for (int i=1;i<=e;i++) blocks.add(new PlannedBlock(root.offset(out,i),beam));
            return;
        }
        for (int i=1;i<e;i++) blocks.add(new PlannedBlock(post.offset(out,i),beam));
        var tip=post.offset(out,e);
        var brace=options.bracket().with(Properties.BLOCK_HALF,net.minecraft.block.enums.BlockHalf.TOP)
                .with(Properties.HORIZONTAL_FACING,out.getOpposite());
        blocks.add(new PlannedBlock(tip,brace));
        for (int y=post.getY()+1;y<bottom;y++)
            blocks.add(new PlannedBlock(tip.up(y-post.getY()),options.pillar()));
    }

    private static void addBracePair(List<PlannedBlock> blocks,BlockState stair,int low,int high,
                                     int fixed,int y,boolean alongX) {
        if (high-low<3) return;
        var top=stair.with(Properties.BLOCK_HALF,net.minecraft.block.enums.BlockHalf.TOP);
        if (alongX) {
            add(blocks,low+1,y,fixed,top.with(Properties.HORIZONTAL_FACING,Direction.WEST));
            add(blocks,high-1,y,fixed,top.with(Properties.HORIZONTAL_FACING,Direction.EAST));
        } else {
            add(blocks,fixed,y,low+1,top.with(Properties.HORIZONTAL_FACING,Direction.NORTH));
            add(blocks,fixed,y,high-1,top.with(Properties.HORIZONTAL_FACING,Direction.SOUTH));
        }
    }

    private static void addColumn(List<PlannedBlock> blocks,int x,int z,int top,BlockState wood,BlockState base) {
        if(base!=null) add(blocks,x,0,z,base);
        for(int y=1;y<=top;y++) add(blocks,x,y,z,wood);
    }

    private static void add(List<PlannedBlock> blocks,int x,int y,int z,BlockState state) {
        blocks.add(new PlannedBlock(new BlockPos(x,y,z),state));
    }
}
