package com.formacraft.server.generation.typology.builder;

import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.model.build.*;
import com.formacraft.common.skeleton.compound.CompoundPlan;
import com.formacraft.common.skeleton.compound.GeneratorBackedPlan;
import com.formacraft.common.skeleton.path.PolylinePathPlan;
import com.formacraft.common.skeleton.rect.RectEnclosurePlan;
import com.formacraft.common.skeleton.transform.BlockTransform;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.typology.TypologyParamResolver;
import com.formacraft.server.skeleton.compound.CompoundInterpreter;
import com.formacraft.server.skeleton.compound.PlanDispatcher;
import com.formacraft.server.skeleton.path.PathPlanner;
import com.formacraft.server.skeleton.path.PathRoadInterpreter;
import com.formacraft.server.skeleton.rect.RectEnclosureInterpreter;
import com.formacraft.server.terrain.TerrainPolicy;
import com.formacraft.server.terrain.TerrainPolicyResolver;
import com.formacraft.common.style.profile.BuildStrategy;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.common.style.profile.DetailPreferences;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parametric Chinese courtyard compound; historic official construction is not yet reconstructed.
 * COMPOUND 骨架：围墙围合 + 正房/厢房/门楼 GeneratorBackedPlan 组合。
 */
public final class CourtyardCompoundBuilder {

    public static final String TYPOLOGY_ID = "courtyard_compound";

    private static final FcaLog LOG = FcaLog.of("CourtyardCompoundBuilder");

    private CourtyardCompoundBuilder() {}

    public static GeneratedStructure fromBuildingSpec(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        return generate(TypologyParamResolver.fromBuildingSpec(spec, TYPOLOGY_ID), origin, world, spec);
    }

    public static GeneratedStructure generate(
            Map<String, Object> params,
            BlockPos origin,
            ServerWorld world,
            BuildingSpec specHint
    ) {
        BuildingSpec spec = specHint != null ? specHint : new BuildingSpec();
        LinkedHashMap<String, Object> merged = new LinkedHashMap<>();
        if (spec.getExtra() != null) {
            merged.putAll(spec.getExtra());
        }
        if (params != null) {
            merged.putAll(params);
        }
        spec.setExtra(merged);
        return generateFromSpec(spec, origin, world);
    }

    private static GeneratedStructure generateFromSpec(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        int[] dimensions = resolvedDimensions(spec);
        int w = dimensions[0], d = dimensions[1];

        Map<String, Object> extra = spec != null ? spec.getExtra() : null;
        boolean includePaths = getBool(extra, "includePaths", true);
        int pathWidth = clamp(getInt(extra, "pathWidth", 3), 1, 7);
        TerrainPolicy terrainPolicy = TerrainPolicyResolver.resolve(extra);

        Materials mats = (spec != null && spec.getMaterials() != null) ? spec.getMaterials() : new Materials();

        // overall palette (use spec materials as defaults)
        BlockState wallBlock = sharedMaterial(mats.getWall(), Blocks.RED_TERRACOTTA.getDefaultState());
        BlockState roofBlock = sharedMaterial(mats.getRoof(), Blocks.DEEPSLATE_TILES.getDefaultState());
        BlockState floorBlock = sharedSurface(mats.getFloor(),"floor", Blocks.POLISHED_ANDESITE.getDefaultState());
        BlockState foundationBlock = sharedSurface(mats.getFoundation(),"foundation", Blocks.STONE_BRICKS.getDefaultState());
        Map<String,Object> defaults=objectMap(extra==null?null:extra.get("roomDefaults"),"roomDefaults");
        Map<String,Object> rooms=objectMap(extra==null?null:extra.get("rooms"),"rooms");
        Set<String> roles=Set.of("main_hall","left_wing","right_wing","gate_house");
        for(String role:rooms.keySet()) if(!roles.contains(role)) throw new IllegalArgumentException("未知院落分房："+role);
        Map<String,ChineseCourtyardRoomGenerator.Options> roomOptions=new LinkedHashMap<>();
        Map<String,RoofMargin> margins=new LinkedHashMap<>();
        int roofMargin=0;
        for(String role:roles) {
            Map<String,Object> mergedRoom=new LinkedHashMap<>(defaults);
            if (role.equals("gate_house")) mergedRoom.remove("plinthHeight");
            mergedRoom.putAll(objectMap(rooms.get(role),"rooms."+role));
            var options=ChineseCourtyardRoomGenerator.options(mergedRoom,wallBlock,roofBlock,floorBlock,foundationBlock);
            roomOptions.put(role,options);
            var margin=RoofMargin.of(options.overhang(),"ying_shan".equals(options.roofType()),
                    options.apron()!=null || options.plinthEdge()!=null);
            margins.put(role,margin);
            roofMargin=Math.max(roofMargin,margin.front());
        }
        if (roomOptions.get("gate_house").plinthHeight()!=0)
            throw new IllegalArgumentException("贯通门楼须与院路齐平");
        boolean raised=roomOptions.values().stream().anyMatch(o->o.plinthHeight()>0);
        boolean finish=roomOptions.values().stream().anyMatch(o->o.apron()!=null || o.plinthEdge()!=null);
        boolean paved=getBool(extra,"paveCourtyard",false);

        // courtyard parameters
        int wallHeight = 3;
        int wallThickness = 1;
        int gateWidth = 3;
        Direction gateSide = resolveGateSide(spec);
        String layoutPlan = resolveLayoutPlan(spec);
        if ("front_back".equals(layoutPlan) || "left_right".equals(layoutPlan))
            throw new IllegalArgumentException("专用中式院落单体尚不支持室内前后/左右分隔，请移除 layout.plan 或使用单体方案。");

        boolean includeGallery=getBool(extra,"includeGallery","ring_corridor".equals(layoutPlan));
        Map<String,Object> gallery=objectMap(extra==null?null:extra.get("gallery"),"gallery");
        for(String key:gallery.keySet()) if(!Set.of("clearWidth","floor_block","pillar_block","beam_block","roof_block").contains(key))
            throw new IllegalArgumentException("不支持的回廊参数："+key);
        int galleryWidth=getInt(gallery,"clearWidth",3);
        Object count = extra==null ? 1 : extra.getOrDefault("courtyardCount",1);
        if (!(count instanceof Number n) || !(n.doubleValue() == 1 || n.doubleValue() == 2 || n.doubleValue() == 3))
            throw new IllegalArgumentException("courtyardCount 仅支持整数 1、2、3");
        int courts = n.intValue();
        boolean hangingGate = getBool(extra,"includeHangingGate",courts>1);
        boolean screen = getBool(extra,"includeScreenWall",false);
        int screenLanding=0;
        if(hangingGate && courts==1)
            throw new IllegalArgumentException("分院垂花门需要二进或三进院落");
        boolean alongX = gateSide.getAxis() == Direction.Axis.X;
        int length = alongX ? w : d;
        boolean reverse = gateSide == Direction.SOUTH || gateSide == Direction.EAST;
        List<PlannedBlock> blocks = new java.util.ArrayList<>();
        int components = 0, scale = 100;
        int mainY=0;
        var proportions=new CourtyardProportions();
        var entryCentre=insideGatePoint(gateSide,w,d);
        var sideEntries=new java.util.ArrayList<CourtyardCirculation.Point>();
        for(int offset=1;offset<=gateWidth/2;offset++) {
            for(int sign:new int[]{-1,1}) {
                var lane=entryCentre.offset(gateSide.rotateYClockwise(),sign*offset);
                sideEntries.add(new CourtyardCirculation.Point(lane.getX(),0,lane.getZ()));
            }
        }
        var routes=new CourtyardCirculation(w,d,sideEntries);
        var targets=new LinkedHashMap<BlockPos,CourtyardPreview.Part>();
        var designOrigin=origin;
        var openings=new java.util.ArrayList<String>();
        var axialRidges=new java.util.ArrayList<Integer>();
        var hallOptions = roomOptions.get("main_hall");
        int secondaryEave = 6 + Math.max(roomOptions.get("left_wing").plinthHeight(),
                                         roomOptions.get("right_wing").plinthHeight());
        // Keep authored roof elevations and lift the default timber frame before steepening the roof.
        int mainBeamY = hallOptions.rise()==0 ? Math.max(6,secondaryEave-hallOptions.plinthHeight()) : 6;
        int mainEave = hallOptions.plinthHeight()+mainBeamY+1;
        Part previousGate = null;
        int[] depths = resolveDepths(extra, courts, length, reverse, includeGallery);
        int consumed = 0;
        for (int index=0; index<courts; index++) {
            int size = depths[index];
            int boundary = reverse ? length-length/2-consumed-size : consumed-length/2;
            consumed += size;
            int offset = boundary + size/2;
            BlockPos center = alongX ? new BlockPos(offset,0,0) : new BlockPos(0,0,offset);
            boolean last = index == courts-1;
            int axis = reverse ? boundary : boundary+size-1;
            Layout layout=resolveSectionLayout(alongX?size:w,alongX?d:size,gateSide,pathWidth,roofMargin,
                    includeGallery?galleryWidth:0,previousGate==null?null:relative(previousGate,center),
                    last?null:axis-offset,margins);
            if (!last) {
                Part shared=layout.parts().get(0);
                previousGate=new Part(shared.role(),shared.corner().add(center),shared.width(),shared.depth());
                CourtyardPartition.append(blocks,origin,previousGate,gateSide,alongX?d:w,wallHeight,
                        foundationBlock,wallBlock,roofBlock);
            }
            scale = Math.min(scale,layout.scalePercent());
            int sectionWidth = alongX?size:w, sectionDepth = alongX?d:size;
            BlockPos sectionOrigin = origin.add(center);
            Part main = layout.parts().get(0), left = layout.parts().get(1);
            Part right = layout.parts().get(2), gate = layout.parts().get(3);
            var galleryRing=includeGallery?ChineseCourtyardGalleryGenerator.resolve(layout.parts(),roofMargin,galleryWidth,margins,sectionWidth,sectionDepth):null;
            // Measure the actual facing eaves. The setback may also include a ground-level apron.
            int openWidth,openDepth;
            if (galleryRing!=null) {
                int xGap=galleryRing.maxX()-galleryRing.minX()-2*galleryRing.halfWidth()-1;
                int zGap=galleryRing.maxZ()-galleryRing.minZ()-2*galleryRing.halfWidth()-1;
                openWidth=alongX?zGap:xGap;
                openDepth=alongX?xGap:zGap;
            } else {
                openWidth=between(left,right,!alongX)-roomOptions.get(left.role()).overhang()
                        -roomOptions.get(right.role()).overhang();
                openDepth=between(main,gate,alongX)-roomOptions.get(main.role()).overhang()
                        -roomOptions.get(gate.role()).overhang();
            }
            openings.add(openWidth+"×"+openDepth);
            proportions.begin(openWidth,openDepth,layout.scalePercent());
            double sideHeight=includeGallery?5:6+(roomOptions.get(left.role()).plinthHeight()
                    +roomOptions.get(right.role()).plinthHeight())/2.0;
            double axialHeight=includeGallery?5:(6+(last?mainEave:6))/2.0;
            proportions.opening(openWidth,openDepth,sideHeight,axialHeight,includeGallery);
            if(index==0) {
                int gateY=roomOptions.get(gate.role()).ridgeY(alongX?gate.width():gate.depth(),5);
                proportions.room("入口门楼",false,alongX,gate.width(),gate.depth(),gateY,6,0);
                axialRidges.add(gateY);
            }
            for(var wing:List.of(left,right)) {
                int depth=alongX?wing.depth():wing.width();
                int ridge=roomOptions.get(wing.role()).ridgeY(depth,5);
                int plinth=roomOptions.get(wing.role()).plinthHeight();
                proportions.room(wing==left?"左厢":"右厢",false,!alongX,wing.width(),wing.depth(),ridge,6+plinth,plinth);
            }
            int axialDepth=alongX?main.width():main.depth();
            if(last) {
                var adjusted=hallOptions.withMainRidgeAbove(axialDepth,proportions.highestSecondary(),mainBeamY);
                roomOptions.put("main_hall",adjusted);
                mainY=adjusted.ridgeY(axialDepth,mainBeamY);
            }
            int axialY=last?mainY:roomOptions.get(main.role()).ridgeY(axialDepth,5);
            axialRidges.add(axialY);
            proportions.room(last?"正房":"过厅门楼",last,alongX,main.width(),main.depth(),axialY,last?mainEave:6,last?hallOptions.plinthHeight():0);
            int mainW = main.width(), mainD = main.depth();
            int wingW = left.width(), wingD = left.depth();
            int gateW = gate.width(), gateD = gate.depth();
            BlockPos mainCorner = main.corner(), gateCorner = gate.corner();
            BlockPos leftCorner = left.corner(), rightCorner = right.corner();
            Direction inDir = gateSide.getOpposite();
            Direction leftSide = inDir.rotateYCounterclockwise();
            Direction rightSide = inDir.rotateYClockwise();

            // Internal room specifications; dispatched only to the dedicated courtyard generator.
            BuildingSpec mainHall = makeHallSpec(mainW, mainD, roofBlock, wallBlock, floorBlock, foundationBlock, last?"main_hall":"gate_house");
            BuildingSpec leftWing = makeHallSpec(wingW, wingD, roofBlock, wallBlock, floorBlock, foundationBlock, "left_wing");
            BuildingSpec rightWing = makeHallSpec(wingW, wingD, roofBlock, wallBlock, floorBlock, foundationBlock, "right_wing");
            BuildingSpec gateHouse = makeHallSpec(gateW, gateD, roofBlock, wallBlock, floorBlock, foundationBlock, "gate_house");

            // Propagate style genes + layout hints down to child specs (best-effort).
            // - Child doors face toward the courtyard center.
            // - For ring_corridor (compound circulation), we do NOT force child interior partitions.
            inheritGenesAndLayout(spec, mainHall, gateSide, layoutPlan);
            inheritGenesAndLayout(spec, gateHouse, gateSide.getOpposite(), layoutPlan);
            inheritGenesAndLayout(spec, leftWing, rightSide, layoutPlan);  // left wing sits on leftSide, door faces rightSide
            inheritGenesAndLayout(spec, rightWing, leftSide, layoutPlan); // right wing sits on rightSide, door faces leftSide

            // Keep targets relative to the compound so a common landing shift does not move them twice.
            String section="第"+(index+1)+"进·";
            if(index==0) routeTarget(routes,"入口门楼",center,gate,inDir,0,false);
            routeTarget(routes,section+"左厢",center,left,rightSide,roomOptions.get(left.role()).plinthHeight(),true);
            routeTarget(routes,section+"右厢",center,right,leftSide,roomOptions.get(right.role()).plinthHeight(),true);
            routeTarget(routes,section+(last?"正房":"过厅门楼"),center,main,last?gateSide:inDir,
                    roomOptions.get(main.role()).plinthHeight(),last);

            // enclosure plan
            // Style-driven wall expression (extra explicitly overrides)
            BuildingStyle style = (spec != null && spec.getStyle() != null) ? spec.getStyle() : BuildingStyle.ASIAN;
            StyleProfile profile = (spec != null) ? StyleProfileRegistry.resolve(spec) : StyleProfileRegistry.forStyle(style);
            DetailPreferences details = (profile != null) ? profile.details() : null;
            boolean battlements = false;
            int battlementSpacing = 2;
            boolean banner = false;
            String bannerColor = "red";
            if (extra != null) {
                if (extra.containsKey("wallBattlements")) battlements = getBool(extra, "wallBattlements", false);
                if (extra.containsKey("wallBattlementSpacing")) battlementSpacing = clamp(getInt(extra, "wallBattlementSpacing", battlementSpacing), 1, 6);
                if (extra.containsKey("wallBanner")) banner = getBool(extra, "wallBanner", false);
                if (extra.containsKey("wallBannerColor")) bannerColor = String.valueOf(extra.get("wallBannerColor")).trim().toLowerCase(java.util.Locale.ROOT);
            }
            // Defaults from style when not explicitly provided
            if (extra == null || !extra.containsKey("wallBattlements")) {
                if (details != null && details.eavesProfile != null) {
                    battlements = details.eavesProfile.toLowerCase(java.util.Locale.ROOT).contains("battlement");
                }
            }
            if (extra == null || !extra.containsKey("wallBanner")) {
                if (details != null && details.bannerEnabled != null) banner = details.bannerEnabled;
                else if (details != null && details.ornamentProfile != null) {
                    String op = details.ornamentProfile.toLowerCase(java.util.Locale.ROOT);
                    if (op.contains("banner")) banner = true;
                }
            }
            if ((extra == null || !extra.containsKey("wallBannerColor")) && banner && details != null && details.bannerColor != null && !details.bannerColor.isBlank()) {
                bannerColor = details.bannerColor.trim().toLowerCase(java.util.Locale.ROOT);
            }

            RectEnclosurePlan enclosure = new RectEnclosurePlan(w, d, wallHeight, wallThickness, gateSide, gateWidth,
                    battlements, battlementSpacing, banner, bannerColor);

            CompoundPlan compound = new CompoundPlan();
            if(index==0) compound.add(enclosure, BlockTransform.translate(-center.getX(),0,-center.getZ()));
            compound.add(new GeneratorBackedPlan(mainHall), BlockTransform.translate(mainCorner.getX(), 0, mainCorner.getZ()))
                    .add(new GeneratorBackedPlan(leftWing), BlockTransform.translate(leftCorner.getX(), 0, leftCorner.getZ()))
                    .add(new GeneratorBackedPlan(rightWing), BlockTransform.translate(rightCorner.getX(), 0, rightCorner.getZ()));
            if(index==0) compound.add(new GeneratorBackedPlan(gateHouse), BlockTransform.translate(gateCorner.getX(), 0, gateCorner.getZ()));

            BlockPos pathCenter = crossing(left,alongX);
            // simple courtyard paths (v1): gate -> center -> main hall; center -> wings
            if (includePaths) {
                // start just inside the gate opening
                BlockPos start = insideGatePoint(gateSide, sectionWidth, sectionDepth);

                // door points derived from child corners + entrance-facing directions
                BlockPos mainDoor = doorPoint(mainCorner, mainW, mainD, gateSide);
                BlockPos leftDoor = doorPoint(leftCorner, wingW, wingD, rightSide);
                BlockPos rightDoor = doorPoint(rightCorner, wingW, wingD, leftSide);

                // primary axial path
                compound.add(new PolylinePathPlan(List.of(start, pathCenter, mainDoor), pathWidth, false, false, 10), BlockTransform.identity());

                // cross paths to wings (orthogonal L to stay "courtyard-like")
                compound.add(new PolylinePathPlan(PathPlanner.orthogonalL(pathCenter, leftDoor), pathWidth, false, false, 10), BlockTransform.identity());
                compound.add(new PolylinePathPlan(PathPlanner.orthogonalL(pathCenter, rightDoor), pathWidth, false, false, 10), BlockTransform.identity());

            }

            // dispatcher wires child plan types to interpreters/generators
            PlanDispatcher dispatcher = (plan, o, wld) -> {
                if (plan instanceof GeneratorBackedPlan gbp) {
                    if (gbp.spec == null) return List.of();
                    var child = gbp.spec;
                    String role = String.valueOf(child.getExtra().get("courtyardPart"));
                    // Use the same placement as CompoundInterpreter, including shared gates.
                    var tx=compound.components.stream().filter(c->c.plan==plan)
                            .findFirst().orElseThrow().transform;
                    return ChineseCourtyardRoomGenerator.generate(child.getFootprint().getWidth(),
                            child.getFootprint().getDepth(), StructureSpecParsers.resolveEntranceFacing(child, Direction.SOUTH),
                            role,o,roomOptions.get(role),mainBeamY,
                            (pos,part)->targets.put(o.add(tx.apply(pos.subtract(o))).subtract(designOrigin),part));
                }
                if (plan instanceof RectEnclosurePlan rep) {
                    StyleProfile enclosureProfile = (spec != null) ? StyleProfileRegistry.resolve(spec) : StyleProfileRegistry.forStyle(BuildingStyle.ASIAN);
                    BlockState pillar = getStateOrDefault(wld, enclosureProfile != null && enclosureProfile.palette() != null ? enclosureProfile.palette().pillar : null, wallBlock);
                    boolean openArcade = enclosureProfile != null && enclosureProfile.resolve("GATE", Set.of("gate")) == BuildStrategy.OPEN_ARCADE;
                    BlockState cap = getStateOrDefault(wld,
                            enclosureProfile != null && enclosureProfile.palette() != null ? enclosureProfile.palette().cap : null,
                            Blocks.DARK_OAK_SLAB.getDefaultState());
                    BlockState cap2 = getStateOrDefault(wld,
                            enclosureProfile != null && enclosureProfile.palette() != null ? enclosureProfile.palette().trim : null,
                            wallBlock);
                    int capLayers = (enclosureProfile != null && enclosureProfile.rules() != null) ? enclosureProfile.rules().capLayers : 1;
                    int capOverhang = (enclosureProfile != null && enclosureProfile.rules() != null) ? enclosureProfile.rules().capOverhang : 0;
                    String paletteId = null;
                    if (spec != null && spec.getExtra() != null) {
                        Object pid = spec.getExtra().get("paletteId");
                        if (pid != null) paletteId = String.valueOf(pid).trim();
                    }
                    if ((paletteId == null || paletteId.isBlank()) && enclosureProfile != null && enclosureProfile.details() != null
                            && enclosureProfile.details().paletteId != null && !enclosureProfile.details().paletteId.isBlank()) {
                        paletteId = enclosureProfile.details().paletteId.trim();
                    }
                    return new RectEnclosureInterpreter(wallBlock, cap, cap2, capLayers, capOverhang, pillar, openArcade, paletteId).interpret(rep, o, wld);
                }
                if (plan instanceof PolylinePathPlan pp) {
                    // use floor as paving + stone brick border
                    BlockState border = Blocks.STONE_BRICKS.getDefaultState();
                    StyleProfile roadProfile = (spec != null) ? StyleProfileRegistry.resolve(spec) : StyleProfileRegistry.forStyle(BuildingStyle.ASIAN);
                    String paletteId = null;
                    if (spec != null && spec.getExtra() != null) {
                        Object pid = spec.getExtra().get("paletteId");
                        if (pid != null) paletteId = String.valueOf(pid).trim();
                    }
                    if ((paletteId == null || paletteId.isBlank()) && roadProfile != null && roadProfile.details() != null
                            && roadProfile.details().paletteId != null && !roadProfile.details().paletteId.isBlank()) {
                        paletteId = roadProfile.details().paletteId.trim();
                    }
                    var roadDetails = roadProfile != null ? roadProfile.details() : null;
                    String eavesProfile = roadDetails != null ? roadDetails.eavesProfile : null;
                    String ornamentProfile = roadDetails != null ? roadDetails.ornamentProfile : null;
                    boolean neon = eavesProfile != null && eavesProfile.toLowerCase(java.util.Locale.ROOT).contains("neon");
                    boolean cyber = ornamentProfile != null && (ornamentProfile.toLowerCase(java.util.Locale.ROOT).contains("cyber") || ornamentProfile.toLowerCase(java.util.Locale.ROOT).contains("sign"));
                    BlockState lamp = neon ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.LANTERN.getDefaultState();
                    BlockState post = cyber ? Blocks.IRON_BARS.getDefaultState() : Blocks.COBBLESTONE_WALL.getDefaultState();
                    boolean runsX=pp.points.getFirst().getX()!=pp.points.getLast().getX();
                    return new PathRoadInterpreter(floorBlock, border, true, paletteId, lamp, post, ornamentProfile, true, 2)
                            .interpret(pp,o,wld).stream().filter(block -> {
                                BlockPos local=block.getPos().subtract(o);
                                if(borderCrossesRoad(local,pathCenter,runsX,pp.width)) return false;
                                // Rooms own their thresholds and clear their own door lanes.
                                // A wider road must not carve jambs, plinths or a shared gate.
                                for(var part:layout.parts()) if(local.getX()>=part.minX()&&local.getX()<=part.maxX()
                                        &&local.getZ()>=part.minZ()&&local.getZ()<=part.maxZ()) return false;
                                return true;
                            }).toList();
                }
                return List.of();
            };

            List<PlannedBlock> sectionBlocks = new CompoundInterpreter(dispatcher, true).interpret(compound, sectionOrigin, world);
            if(includeGallery) {
                BlockState galleryFloor=ChineseCourtyardRoomGenerator.fullBlock(gallery,"floor_block",floorBlock,"gallery.");
                BlockState galleryPillar=ChineseCourtyardRoomGenerator.material(gallery,"pillar_block",Blocks.DARK_OAK_LOG.getDefaultState());
                BlockState galleryBeam=ChineseCourtyardRoomGenerator.material(gallery,"beam_block",Blocks.DARK_OAK_LOG.getDefaultState());
                BlockState galleryRoof=ChineseCourtyardRoomGenerator.material(gallery,"roof_block",roofBlock);
                var doors=List.of(doorPoint(mainCorner,mainW,mainD,gateSide),doorPoint(leftCorner,wingW,wingD,rightSide),
                        doorPoint(rightCorner,wingW,wingD,leftSide),doorPoint(gateCorner,gateW,gateD,inDir));
                // Reserve headroom over the landing, treads and uphill transitions.
                // Leave only the opening clear. The gallery roof and room header stay intact.
                var omitBeam = new java.util.HashSet<BlockPos>();
                for (int i=0;i<doors.size();i++) {
                    var part=layout.parts().get(i);
                    int height=roomOptions.get(part.role()).plinthHeight();
                    Direction front=switch(i) {
                        case 0 -> gateSide;
                        case 1 -> rightSide;
                        case 2 -> leftSide;
                        default -> inDir;
                    };
                    var door=sectionOrigin.add(doors.get(i));
                    Direction across=front.getAxis()==Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
                    int beamY=ChineseCourtyardGalleryGenerator.BEAM_Y;
                    CourtyardStairLayout.visit(height,cell->{
                        if(cell.needsClearance(beamY))
                            omitBeam.add(door.offset(across,cell.lane()).offset(front,cell.run()).up(beamY));
                    });
                }
                var galleryBlocks=ChineseCourtyardGalleryGenerator.generate(galleryRing,doors,layout.parts(),sectionOrigin,pathWidth,
                        galleryFloor,galleryPillar,galleryBeam,galleryRoof,p->{
                            var base=p.subtract(designOrigin);
                            for(int y=0;y<=ChineseCourtyardGalleryGenerator.BEAM_Y+1;y++)
                                targets.put(base.up(y),CourtyardPreview.Part.SUPPORT);
                        });
                // Keep room solids at the junction. Gallery paving still owns the floor.
                var occupied=new java.util.HashMap<BlockPos,BlockState>();
                // The preceding court owns the shared gate, including its projecting rear eave.
                // Replay earlier writes first so the gallery sees the actual junction.
                if (index>0) blocks.forEach(block->occupied.put(block.getPos(),block.getTargetState()));
                sectionBlocks.forEach(block->occupied.put(block.getPos(),block.getTargetState()));
                var mergedBlocks=new java.util.ArrayList<>(sectionBlocks);
                for(var block:galleryBlocks) {
                    if(omitBeam.contains(block.getPos()) && !block.getTargetState().isAir()) continue;
                    var previous=occupied.get(block.getPos());
                    if(previous!=null && !previous.isAir()
                            && (block.getTargetState().isAir() || block.getPos().getY()>sectionOrigin.getY())) continue;
                    int level=block.getPos().getY()-sectionOrigin.getY();
                    // Register only emitted beams, never the clearance writes or omitted door spans.
                    if(level==ChineseCourtyardGalleryGenerator.BEAM_Y && !block.getTargetState().isAir())
                        targets.putIfAbsent(block.getPos().subtract(designOrigin),CourtyardPreview.Part.BEAM);
                    if(level==ChineseCourtyardGalleryGenerator.ROOF_Y || level==ChineseCourtyardGalleryGenerator.RIDGE_Y)
                        targets.putIfAbsent(block.getPos().subtract(designOrigin),
                                level==ChineseCourtyardGalleryGenerator.ROOF_Y?CourtyardPreview.Part.TILE:CourtyardPreview.Part.RIDGE);
                    mergedBlocks.add(block);
                }
                sectionBlocks=mergedBlocks;
            }
            if (finish || raised || (!last && hangingGate) || (index==0 && screen)) {
                var entranceDetails = new CourtyardEntranceDetails(blocks,sectionBlocks);
                if (raised) {
                    if (last) entranceDetails.steps(sectionOrigin.add(doorPoint(mainCorner,mainW,mainD,gateSide)),
                            gateSide,roomOptions.get("main_hall"),floorBlock);
                    entranceDetails.steps(sectionOrigin.add(doorPoint(leftCorner,wingW,wingD,rightSide)),
                            rightSide,roomOptions.get("left_wing"),floorBlock);
                    entranceDetails.steps(sectionOrigin.add(doorPoint(rightCorner,wingW,wingD,leftSide)),
                            leftSide,roomOptions.get("right_wing"),floorBlock);
                }
                if (!last && hangingGate)
                    entranceDetails.hangingGate(sectionOrigin.add(doorPoint(mainCorner,mainW,mainD,gateSide)),
                            gateSide,roomOptions.get("gate_house"));
                if (index==0 && screen)
                    screenLanding=entranceDetails.screen(sectionOrigin,gateSide,doorPoint(gateCorner,gateW,gateD,inDir),
                            includePaths ? pathWidth : 0,floorBlock,foundationBlock,wallBlock,roofBlock);
                if (finish) {
                    if (last) entranceDetails.perimeter(sectionOrigin,main,gateSide,roomOptions.get("main_hall"));
                    entranceDetails.perimeter(sectionOrigin,left,rightSide,roomOptions.get("left_wing"));
                    entranceDetails.perimeter(sectionOrigin,right,leftSide,roomOptions.get("right_wing"));
                }
                sectionBlocks=entranceDetails.result();
            }
            blocks.addAll(sectionBlocks);
            components += compound.components.size();
        }
        if(paved) {
            var fullFloor=new java.util.ArrayList<PlannedBlock>();
            for(int x=-w/2+1;x<-w/2+w-1;x++) for(int z=-d/2+1;z<-d/2+d-1;z++)
                fullFloor.add(new PlannedBlock(origin.add(x,0,z),floorBlock));
            fullFloor.addAll(blocks);blocks=fullFloor;
        }
        if (world != null && !getBool(extra, "deferToPlanLanding", false)
                && (terrainPolicy == TerrainPolicy.ADAPTIVE || terrainPolicy == TerrainPolicy.FLATTEN_AREA)) {
            var landing = com.formacraft.server.terrain.BuildingLandingPlanner.prepare(blocks,
                    List.of(landingSite(spec, origin)), com.formacraft.server.terrain.BuildingLandingPlanner.ground(world),
                    terrainPolicy == TerrainPolicy.FLATTEN_AREA
                            ? com.formacraft.common.llm.dto.GlobalConstraints.TerrainStrategy.FLATTEN
                            : com.formacraft.common.llm.dto.GlobalConstraints.TerrainStrategy.ADAPTIVE,
                    false, foundationBlock);
            if (landing.problem() != null) throw new IllegalArgumentException(landing.problem());
            blocks = new java.util.ArrayList<>(landing.blocks());
            origin = origin.up(landing.dy());
        }

        String desc = String.format("中式院落 courtyard_compound（围合%d×%d格，入口%s，底面中心锚点；专用木构正房/厢房/贯通门楼，共用院坪；parts=%d, childScale=%d%%）",
                w, d, gateSide.name(), components, scale);
        desc+=" 各进进深="+java.util.Arrays.toString(depths);
        desc+=" 各进露天院心宽×深（"+(includeGallery?"廊顶内缘":"相对檐口")+"，格）="+openings
                +"；入口至正房中轴脊高（格）="+axialRidges;
        if (screen) desc+=" 门楼内侧至影壁净距 "+screenLanding+" 格，影壁两侧各留 2 格绕行，净高 3 格。";
        desc+=" 垂花门="+hangingGate+" 影壁="+screen+" 进数="+courts+" 全铺="+paved+" 实体回廊="+includeGallery+(includeGallery?" 净宽="+galleryWidth:"")+" 分房="+roomOptions;
        desc+=CourtyardPreview.attach(routes,blocks,origin,entryCentre,new CourtyardPreview.Coverage(targets,blocks,origin));
        int secondaryY=proportions.highestSecondary();
        desc+=proportions.summary(mainY);
        desc+=" 正房檐口基准高 "+mainEave+" 格，附属建筑最高檐口基准高 "+secondaryEave+" 格。";
        if(mainEave<=secondaryEave) desc+=" 正房檐口未高于附属建筑，请核对台基和指定屋高。";
        desc+=" 正房脊高 "+mainY+" 格，厢房及门楼最高脊高 "+secondaryY+" 格。";
        if(mainY<=secondaryY) desc+=" 正房未高于附属建筑，请核对屋高和台基设计。";
        com.formacraft.FormacraftMod.LOGGER.info("[ChineseCourtyard] {}",desc);
        if (scale < 100) com.formacraft.FormacraftMod.LOGGER.info("courtyard layout resized derived children: w={} d={} scale={} facing={}",
                w, d, scale, gateSide);
        return new GeneratedStructure(null, origin, desc, blocks);
    }

    private static int[] resolveDepths(Map<String,Object> extra, int courts, int length,
                                       boolean reverse, boolean gallery) {
        int[] sizes = new int[courts];
        if (extra != null && extra.containsKey("courtDepths")) {
            if (!(extra.get("courtDepths") instanceof List<?> values) || values.size() != courts)
                throw new IllegalArgumentException("courtDepths 必须按入口到后院逐进指定进深，数量与 courtyardCount 一致");
            long sum = 0;
            for (int i=0; i<courts; i++) {
                if (!(values.get(i) instanceof Number n) || n.doubleValue()!=n.intValue()
                        || n.intValue()<1 || n.intValue()>length)
                    throw new IllegalArgumentException("courtDepths 每进进深必须为范围内的正整数");
                sizes[i] = n.intValue();
                sum += sizes[i];
            }
            if (sum != length) throw new IllegalArgumentException("courtDepths 总和必须等于入口轴向长度 "+length);
        } else if (courts==3 && gallery) {
            int end = (length+2)/3+1;
            return new int[]{end, length-2*end, end};
        } else {
            // Keep rounding remainders on the same world side as the original partition.
            for (int i=0; i<courts; i++) {
                int slot = reverse ? courts-1-i : i;
                sizes[i] = (slot+1)*length/courts - slot*length/courts;
            }
        }
        return sizes;
    }

    private static int between(Part a, Part b, boolean alongX) {
        return alongX ? Math.max(a.minX(),b.minX())-Math.min(a.maxX(),b.maxX())-1
                : Math.max(a.minZ(),b.minZ())-Math.min(a.maxZ(),b.maxZ())-1;
    }

    private static Part relative(Part part,BlockPos center) {
        return new Part(part.role(),part.corner().subtract(center),part.width(),part.depth());
    }

    private static BuildingSpec makeHallSpec(int w, int d, BlockState roof, BlockState wall, BlockState floor, BlockState foundation, String role) {
        BuildingSpec s = new BuildingSpec();
        s.setType(BuildingType.HOUSE);
        s.setStyle(BuildingStyle.ASIAN);
        s.setFootprint(new Footprint(w, d));
        s.setHeight(10);
        s.setFloors(1);

        Materials m = new Materials();
        m.setRoof(stateId(roof));
        m.setWall(stateId(wall));
        m.setFloor(stateId(floor));
        m.setFoundation(stateId(foundation));
        m.setWindow("minecraft:glass_pane");
        s.setMaterials(m);

        // role hint for future refinements
        s.setNotes("mingqing_part:" + role);
        java.util.Map<String, Object> ex = new java.util.HashMap<>();
        ex.put("courtyardPart", role);
        ex.put("anchorMode", "corner");
        ex.put("terrainPolicy", "FOLLOW");
        s.setExtra(ex);
        return s;
    }

    /** Same entrance contract as child generators: layout, doorSide, then facing. */
    public static Direction resolveGateSide(BuildingSpec spec) {
        return StructureSpecParsers.resolveEntranceFacing(spec, Direction.SOUTH);
    }

    public record Part(String role, BlockPos corner, int width, int depth) {
        public int minX() { return corner.getX(); }
        public int minZ() { return corner.getZ(); }
        public int maxX() { return minX() + width - 1; }
        public int maxZ() { return minZ() + depth - 1; }
    }
    public record Layout(List<Part> parts, int scalePercent) {}

    /** Shrink derived child sizes, never the requested enclosure or the number of buildings. */
    public static Layout resolveLayout(int width, int depth, Direction facing, int pathWidth) {
        return resolveLayout(width,depth,facing,pathWidth,1);
    }

    public static Layout resolveLayout(int width,int depth,Direction facing,int pathWidth,int overhang) {
        return resolveLayout(width,depth,facing,pathWidth,overhang,0);
    }

    public static Layout resolveLayout(int width,int depth,Direction facing,int pathWidth,int overhang,int galleryWidth) {
        return resolveSectionLayout(width,depth,facing,pathWidth,overhang,galleryWidth,null,null);
    }

    static Layout resolveSectionLayout(int width,int depth,Direction facing,int pathWidth,int overhang,
                                       int galleryWidth,Part incoming,Integer partitionAxis) {
        return resolveSectionLayout(width,depth,facing,pathWidth,overhang,galleryWidth,incoming,partitionAxis,Map.of());
    }

    record RoofMargin(int front,int side) {
        static RoofMargin of(int eaves,boolean flushGable,boolean perimeter) {
            int trim=perimeter?1:0;
            return new RoofMargin(Math.max(trim,eaves),flushGable?trim:Math.max(trim,eaves));
        }

        Part envelope(Part room,boolean axisX) {
            boolean facesX=axisX!=room.role().endsWith("_wing");
            int dx=facesX?front:side, dz=facesX?side:front;
            return new Part(room.role(),new BlockPos(room.minX()-dx,0,room.minZ()-dz),
                    room.width()+2*dx,room.depth()+2*dz);
        }
    }

    static Layout resolveSectionLayout(int width,int depth,Direction facing,int pathWidth,int overhang,
                                       int galleryWidth,Part incoming,Integer partitionAxis,Map<String,RoofMargin> margins) {
        Direction gateSide = facing == null ? Direction.SOUTH : facing;
        Direction leftSide = gateSide.getOpposite().rotateYCounterclockwise();
        Direction rightSide = leftSide.getOpposite();
        if(overhang<0||overhang>3) throw new IllegalArgumentException("院落出檐范围为0–3格");
        int inset=Math.max(2,overhang+1);
        // Size the compound in its entrance frame. Wing facades run along the court axis.
        boolean eastWest = gateSide.getAxis() == Direction.Axis.X;
        int frontage = eastWest ? depth : width;
        int length = eastWest ? width : depth;
        for (int scale = 100; scale >= 0; scale -= 5) {
            double factor = scale / 100.0;
            int hallSpan = Math.max(9, (int)Math.round(frontage * .45 * factor));
            int hallDepth = Math.min(hallSpan, Math.max(7, (int)Math.round(length * .22 * factor)));
            int wingSpan = Math.min(hallSpan - 2, Math.max(7, (int)Math.round(length * .18 * factor)));
            int wingDepth = Math.min(wingSpan, Math.max(7, (int)Math.round(frontage * .22 * factor)));
            int gateSpan = Math.max(7, (int)Math.round(frontage * .28 * factor));
            int gateDepth = Math.min(gateSpan, Math.max(7, (int)Math.round(length * .16 * factor)));
            int mainW = eastWest ? hallDepth : hallSpan, mainD = eastWest ? hallSpan : hallDepth;
            int wingW = eastWest ? wingSpan : wingDepth, wingD = eastWest ? wingDepth : wingSpan;
            int gateW = eastWest ? gateDepth : gateSpan, gateD = eastWest ? gateSpan : gateDepth;
            // Resolve both shared houses before testing any envelope or gallery clearance.
            Part gate=incoming!=null ? incoming : new Part("gate_house",
                    placeCornerOnSide(gateSide,width,depth,inset,gateW,gateD),gateW,gateD);
            Part rear;
            if(partitionAxis==null) {
                rear=new Part("main_hall",placeCornerOnSide(gateSide.getOpposite(),width,depth,inset,mainW,mainD),
                        mainW,mainD);
            } else {
                int span=eastWest?gate.depth():gate.width();
                BlockPos corner=eastWest ? new BlockPos(partitionAxis-3,0,-span/2)
                        : new BlockPos(-span/2,0,partitionAxis-3);
                rear=new Part("gate_house",corner,eastWest?7:span,eastWest?span:7);
            }
            // Shared gates sit on opposite sides of the section boundary. Try the
            // other central row before shrinking an even, unroofed middle court.
            boolean alternate=incoming!=null && partitionAxis!=null && galleryWidth==0 && length%2==0;
            BlockPos left=placeCornerOnSide(leftSide,width,depth,inset,wingW,wingD);
            BlockPos right=placeCornerOnSide(rightSide,width,depth,inset,wingW,wingD);
            for(int shift=0;shift>=(alternate?-1:0);shift--) {
                BlockPos delta=eastWest?new BlockPos(shift,0,0):new BlockPos(0,0,shift);
                var parts=List.of(rear,new Part("left_wing",left.add(delta),wingW,wingD),
                        new Part("right_wing",right.add(delta),wingW,wingD),gate);
                if(!layoutFits(parts,width,depth,pathWidth,overhang,gateSide,incoming,partitionAxis!=null?rear:null,margins))
                    continue;
                if(galleryWidth!=0) {
                    try { ChineseCourtyardGalleryGenerator.resolve(parts,overhang,galleryWidth,margins,width,depth); }
                    catch(IllegalArgumentException ex) { continue; }
                }
                return new Layout(parts,scale);
            }
        }
        throw new IllegalArgumentException("院落 " + width + "×" + depth
                + " 格无法同时容纳正房、两侧厢房、门楼及通道"+(galleryWidth!=0?"和实体回廊":"")+"，请增大占地或改用单体建筑。");
    }

    // All three straight road arms meet here. Clip only the border row inside
    // the perpendicular pavement, independently of palette and placement order.
    static boolean borderCrossesRoad(BlockPos local,BlockPos center,boolean runsX,int width) {
        if(local.getY()!=0) return false;
        int dx=Math.abs(local.getX()-center.getX()), dz=Math.abs(local.getZ()-center.getZ());
        int half=width/2;
        return runsX ? dz==half+1 && dx<=half : dx==half+1 && dz<=half;
    }

    static BlockPos crossing(Part wing,boolean alongX) {
        return alongX ? new BlockPos(wing.minX()+wing.width()/2,0,0)
                : new BlockPos(0,0,wing.minZ()+wing.depth()/2);
    }

    private static boolean layoutFits(List<Part> parts, int width, int depth, int pathWidth,int e,
                                      Direction gateSide,Part incoming,Part outgoing,Map<String,RoofMargin> margins) {
        int x0=-width/2,z0=-depth/2,x1=x0+width-1,z1=z0+depth-1;
        int radius=Math.max(1,pathWidth/2)+1;
        BlockPos junction=crossing(parts.get(1),gateSide.getAxis()==Direction.Axis.X);
        int cx=junction.getX(),cz=junction.getZ();
        RoofMargin fallback=new RoofMargin(e,e);
        Part[] envelopes=new Part[parts.size()];
        for (int i=0;i<parts.size();i++) {
            Part room=parts.get(i);
            Part a=margins.getOrDefault(room.role(),fallback).envelope(room,gateSide.getAxis()==Direction.Axis.X);
            envelopes[i]=a;
            // Only the gate straddling this particular partition may cross that edge.
            Direction shared=room==incoming?gateSide:room==outgoing?gateSide.getOpposite():null;
            if((a.minX()<=x0 && shared!=Direction.WEST) || (a.maxX()>=x1 && shared!=Direction.EAST)
                    || (a.minZ()<=z0 && shared!=Direction.NORTH) || (a.maxZ()>=z1 && shared!=Direction.SOUTH))
                return false;
            if(a.minX()<=cx+radius && a.maxX()>=cx-radius && a.minZ()<=cz+radius && a.maxZ()>=cz-radius) return false;
            for(int j=0;j<i;j++) {
                Part b=envelopes[j];
                if(a.minX()<=b.maxX() && b.minX()<=a.maxX()
                        && a.minZ()<=b.maxZ() && b.minZ()<=a.maxZ()) return false;
            }
        }
        return true;
    }

    /** Whole compound stays at one elevation; only authored columns receive earthwork. */
    public static com.formacraft.server.terrain.BuildingLandingPlanner.Site landingSite(BuildingSpec spec, BlockPos origin) {
        int[] size = resolvedDimensions(spec);
        int minX = origin.getX() - size[0] / 2, minZ = origin.getZ() - size[1] / 2;
        return new com.formacraft.server.terrain.BuildingLandingPlanner.Site(
                new com.formacraft.common.network.LlmPlanTerrainBounds.Bounds(minX, origin.getY(), minZ,
                        minX + size[0] - 1, origin.getY() + 28, minZ + size[1] - 1),
                com.formacraft.common.llm.dto.GlobalConstraints.Facing.valueOf(resolveGateSide(spec).name()));
    }

    private static String resolveLayoutPlan(BuildingSpec spec) {
        try {
            if (spec != null && spec.getExtra() != null) {
                Object layoutObj = spec.getExtra().get("layout");
                if (layoutObj instanceof Map<?, ?> m) {
                    Object plan = m.get("plan");
                    if (plan == null) return "none";
                    String p = String.valueOf(plan).trim().toLowerCase(java.util.Locale.ROOT);
                    if (p.isEmpty()) return "none";
                    switch (p) {
                        case "none", "no", "false", "0", "off" -> {
                            return "none";
                        }
                        case "front_back", "frontback", "front-back", "front/back", "前后", "前后分区", "前后布局",
                             "前厅后室" -> {
                            return "front_back";
                        }
                        case "left_right", "leftright", "left-right", "left/right", "左右", "左右分区", "左右布局" -> {
                            return "left_right";
                        }
                        case "ring_corridor", "ring", "courtyard_corridor", "gallery", "cloister", "回廊", "环廊",
                             "环形走廊", "围绕中庭", "回字形", "回字布局", "回字走廊" -> {
                            return "ring_corridor";
                        }
                    }
                }
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        return "none";
    }

    private static void inheritGenesAndLayout(BuildingSpec parent, BuildingSpec child, Direction childEntranceFacing, String layoutPlan) {
        if (child == null) return;
        java.util.Map<String, Object> ex = new java.util.HashMap<>();
        if (child.getExtra() != null) ex.putAll(child.getExtra());

        // style genes
        if (parent != null && parent.getExtra() != null) {
            Object spid = parent.getExtra().get("styleProfileId");
            if (spid != null && !String.valueOf(spid).trim().isEmpty()) ex.put("styleProfileId", String.valueOf(spid).trim());
            Object pid = parent.getExtra().get("paletteId");
            if (pid != null && !String.valueOf(pid).trim().isEmpty()) ex.put("paletteId", String.valueOf(pid).trim());
        }

        // layout hint for child doors (HouseGenerator reads extra.layout.entranceFacing)
        java.util.Map<String, Object> layout = new java.util.HashMap<>();
        layout.put("entranceFacing", childEntranceFacing.asString().toUpperCase(java.util.Locale.ROOT));
        // Only propagate partition plans (front_back/left_right). ring_corridor is a compound circulation plan.
        if ("front_back".equals(layoutPlan) || "left_right".equals(layoutPlan)) {
            layout.put("plan", layoutPlan);
        }
        ex.put("layout", layout);

        child.setExtra(ex);
    }

    private static BlockPos placeCornerOnSide(Direction side, int width, int depth, int inset, int bw, int bd) {
        // Returns a relative corner inside the exact enclosure bounds.
        int halfW = width / 2, halfD = depth / 2;
        int x;
        int z;
        side = (side == null) ? Direction.SOUTH : side;
        switch (side) {
            case NORTH -> { x = -(bw / 2); z = -halfD + inset; }
            case SOUTH -> { x = -(bw / 2); z = depth - halfD - inset - bd; }
            case WEST -> { x = -halfW + inset; z = -(bd / 2); }
            case EAST -> { x = width - halfW - inset - bw; z = -(bd / 2); }
            default -> { x = -(bw / 2); z = depth - halfD - inset - bd; }
        }
        return new BlockPos(x, 0, z);
    }

    private static void routeTarget(CourtyardCirculation routes,String label,BlockPos center,Part room,
                                    Direction front,int height,boolean inside) {
        BlockPos p=center.add(doorPoint(room.corner(),room.width(),room.depth(),front));
        if(inside) p=p.offset(front.getOpposite());
        BlockPos other=front.getAxis()==Direction.Axis.X?p.north():p.west();
        routes.destination(label,new CourtyardCirculation.Point(p.getX(),height,p.getZ()),
                new CourtyardCirculation.Point(other.getX(),height,other.getZ()));
    }

    private static BlockPos insideGatePoint(Direction gateSide, int width, int depth) {
        // A point just inside the gate opening (relative to compound origin).
        int halfW = width / 2, halfD = depth / 2;
        gateSide = (gateSide == null) ? Direction.SOUTH : gateSide;
        return switch (gateSide) {
            case NORTH -> new BlockPos(0, 0, -halfD + 1);
            case SOUTH -> new BlockPos(0, 0, depth - halfD - 2);
            case WEST -> new BlockPos(-halfW + 1, 0, 0);
            case EAST -> new BlockPos(width - halfW - 2, 0, 0);
            default -> new BlockPos(0, 0, depth - halfD - 2);
        };
    }

    private static BlockPos doorPoint(BlockPos corner, int bw, int bd, Direction doorSide) {
        // Door point on the perimeter of a child building (relative to compound origin).
        int x0 = corner.getX();
        int z0 = corner.getZ();
        int cx = x0 + (bw / 2);
        int cz = z0 + (bd / 2);
        doorSide = (doorSide == null) ? Direction.SOUTH : doorSide;
        return switch (doorSide) {
            case NORTH -> new BlockPos(cx, 0, z0);
            case SOUTH -> new BlockPos(cx, 0, z0 + bd - 1);
            case WEST -> new BlockPos(x0, 0, cz);
            case EAST -> new BlockPos(x0 + bw - 1, 0, cz);
            default -> new BlockPos(cx, 0, z0 + bd - 1);
        };
    }

    private static BlockState getStateOrDefault(ServerWorld world, String id, BlockState def) {
        if (id == null || id.isBlank()) return def;
        try {
            var ident = net.minecraft.util.Identifier.tryParse(id);
            if (ident == null) return def;
            return net.minecraft.registry.Registries.BLOCK.get(ident).getDefaultState();
        } catch (Exception e) {
            return def;
        }
    }

    private static BlockState sharedSurface(String id,String key,BlockState fallback) {
        return ChineseCourtyardRoomGenerator.fullBlock(id==null?Map.of():Map.of(key,id),key,fallback,"materials.");
    }

    private static BlockState sharedMaterial(String id,BlockState fallback) {
        return id==null?fallback:ChineseCourtyardRoomGenerator.material(Map.of("material",id),"material",fallback);
    }

    private static Map<String,Object> objectMap(Object value,String name) {
        if(value==null) return Map.of();
        if(!(value instanceof Map<?,?> map)) throw new IllegalArgumentException(name+" 必须为参数对象");
        Map<String,Object> result=new LinkedHashMap<>();
        for(var e:map.entrySet()) {
            if(!(e.getKey() instanceof String key)) throw new IllegalArgumentException(name+" 的参数名必须为字符串");
            result.put(key,e.getValue());
        }
        return result;
    }

    private static String stateId(BlockState s) {
        // store block id without properties (v1)
        return net.minecraft.registry.Registries.BLOCK.getId(s.getBlock()).toString();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static int[] resolvedDimensions(BuildingSpec spec) {
        int width=spec!=null && spec.getFootprint()!=null?spec.getFootprint().getWidth():36;
        int depth=spec!=null && spec.getFootprint()!=null?spec.getFootprint().getDepth():44;
        Map<String,Object> extra=spec!=null?spec.getExtra():null;
        return new int[]{clamp(getInt(extra,"width",width),16,96),clamp(getInt(extra,"depth",depth),16,96)};
    }

    private static int getInt(Map<String, Object> extra, String key, int def) {
        return StructureSpecParsers.mapInt(extra, key, def);
    }

    private static boolean getBool(Map<String, Object> extra, String key, boolean def) {
        if (extra == null) return def;
        Object v = extra.get(key);
        if (v == null) return def;
        if (v instanceof Boolean b) return b;
        String s = String.valueOf(v).trim().toLowerCase();
        if (s.isEmpty()) return def;
        return s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on");
    }
}


