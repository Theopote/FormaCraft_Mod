package com.formacraft.server.generation.typology.builder;

import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import com.formacraft.common.style.profile.DetailPreferences;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.common.typology.TypologyParamResolver;
import com.formacraft.common.typology.TypologyParams;
import com.formacraft.common.typology.detail.ChineseTypologyDetailUtil;
import com.formacraft.server.generation.structure.ChineseHallRoofGenerator;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.server.material.PaletteResolver;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Parametric tailiang timber hall builder (typology: {@code tailiang_timber_hall}).
 */
public final class TailiangTimberHallBuilder {

    public static final String TYPOLOGY_ID = "tailiang_timber_hall";

    private TailiangTimberHallBuilder() {}

    /** Canonical foundation envelope, shared by generation and terrain placement. */
    public record Envelope(int width, int depth, int subDepth, int height) {
        public int outerWidth() { return width + 2 * subDepth; }
        public int outerDepth() { return depth + 2 * subDepth; }
    }

    /** Explicit overall dimensions win; bay counts subdivide the span between end columns. */
    public static int[] bayAxis(int cells, int bays) {
        if (cells - 1 < 2 * bays) throw new IllegalArgumentException(
                "木构尺寸 " + cells + " 格不足以布置 " + bays + " 个开间，请增大尺寸或减少开间数。");
        int[] axis = new int[bays + 1];
        for (int i=0;i<=bays;i++) axis[i]=(int)Math.round((cells-1)*i/(double)bays);
        return axis;
    }

    private static int[] facadeAxis(int width, int bays, String spans) {
        if (spans.isBlank()) return bayAxis(width,bays);
        String[] parts = spans.replace('，', ',').split(",", -1);
        if (parts.length != bays) throw new IllegalArgumentException("baySpansX 数量应为 " + bays);
        int[] axis = new int[bays+1];
        for (int i=0;i<bays;i++) {
            int span;
            try {
                span = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("baySpansX 第 " + (i+1) + " 间必须为整数", ex);
            }
            if (span<3 || span>=width) throw new IllegalArgumentException("baySpansX 每间至少 3 格且小于面阔");
            axis[i+1] = axis[i]+span;
        }
        if (axis[bays]!=width-1) throw new IllegalArgumentException("baySpansX 总和应为 " + (width-1));
        return axis;
    }

    public static Envelope envelope(Map<String, Object> params) {
        TypologyParams p = new TypologyParams(params);
        int bay = p.intVal("bayWidth", 3, 2, 4);
        int baysX = p.intVal("baysX", 7, 1, 9);
        int baysZ = p.intVal("baysZ", 4, 1, 5);
        // The outer footprint and the builder must agree even when an explicit size
        // cannot fit the requested bays. bayWidth is a preference for unspecified sizes.
        int width = p.intVal("width", baysX*Math.max(bay,3)+1, 15,35);
        int depth = p.intVal("depth", baysZ*Math.max(bay,3)+1, 11,25);
        boolean porch = !wantsDoubleEave(p) && p.boolVal("includeSubEaves",true);
        return new Envelope(
                clampOdd(Math.max(width,3*baysX+1),15,35),
                clampOdd(Math.max(depth,3*baysZ+1),11,25),
                porch ? p.intVal("subEavesDepth",3,2,5) : 0,
                p.intVal("platformHeight", 2, 1, 4) + p.intVal("hallHeight", 7, 5, 12) + 20);
    }

    public static GeneratedStructure fromBuildingSpec(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        return generate(TypologyParamResolver.fromBuildingSpec(spec, TYPOLOGY_ID), origin, world, spec);
    }

    public static GeneratedStructure generate(
            Map<String, Object> params,
            BlockPos origin,
            ServerWorld world,
            BuildingSpec specHint
    ) {
        return generateWithAudit(params,origin,world,specHint).structure();
    }

    public record AuditedHall(GeneratedStructure structure,HallGeometryAudit.Result audit) {}

    public static AuditedHall generateWithAudit(Map<String,Object> params,BlockPos origin,
                                                 ServerWorld world,BuildingSpec specHint) {
        TypologyParams p = new TypologyParams(params);
        List<PlannedBlock> blocks = new ArrayList<>(8000);

        BuildingStyle style = (specHint != null && specHint.getStyle() != null)
                ? specHint.getStyle() : BuildingStyle.ASIAN;
        StyleProfile profile = (specHint != null)
                ? StyleProfileRegistry.resolve(specHint)
                : StyleProfileRegistry.forStyle(style);
        DetailPreferences details = profile != null ? profile.details() : null;

        String paletteId = p.strVal("paletteId", null);
        if ((paletteId == null || paletteId.isBlank()) && details != null
                && details.paletteId != null && !details.paletteId.isBlank()) {
            paletteId = details.paletteId.trim();
        }

        Direction entrance = specHint != null
                ? StructureSpecParsers.resolveEntranceFacing(specHint, Direction.SOUTH)
                : facingFromParam(p.strVal("facing", "SOUTH"));

        Envelope envelope = envelope(params);
        int w = envelope.width();
        int d = envelope.depth();
        int baysX = p.intVal("baysX", 7, 1, 9);
        int baysZ = p.intVal("baysZ", 4, 1, 5);
        int bayWidth = p.intVal("bayWidth", 3, 2, 4);
        int platformH = p.intVal("platformHeight", 2, 1, 4);
        int bodyH = p.intVal("hallHeight", 7, 5, 12);
        boolean doubleEave = wantsDoubleEave(p);
        int subDepth = envelope.subDepth();
        boolean subEaves = subDepth>0;
        int outerW = envelope.outerWidth();
        int outerD = envelope.outerDepth();
        BlockPos anchor = origin;
        if (!"corner".equalsIgnoreCase(p.strVal("anchorMode", "center"))) {
            origin = rotate(origin.add(-outerW / 2, 0, -outerD / 2), origin, entrance);
        }
        final BlockPos placedOrigin = origin;
        int ox = subDepth;
        int oz = subDepth;
        int[] xAxis = facadeAxis(w, baysX, p.strVal("baySpansX", "")), zAxis = bayAxis(d, baysZ);
        var mainColumns = columnPositions(ox, oz, xAxis, zAxis);
        int doorBay = Math.min(baysX - 1, baysX / 2);
        int doorMin = ox + xAxis[doorBay] + 1, doorMax = ox + xAxis[doorBay + 1] - 1;
        var outerColumns = columnPositions(0, 0, bayAxis(outerW, Math.max(1, (outerW - 1) / bayWidth)),
                bayAxis(outerD, Math.max(1, (outerD - 1) / bayWidth)));
        if (p.boolVal("includeEntrance", true)) outerColumns.removeIf(col ->
                col[1] == outerD - 1 && col[0] >= doorMin && col[0] <= doorMax);

        BlockState stone = Blocks.STONE_BRICKS.getDefaultState();
        BlockState pillar = Blocks.DARK_OAK_LOG.getDefaultState();
        BlockState wall = Blocks.RED_TERRACOTTA.getDefaultState();
        BlockState trim = Blocks.DARK_OAK_PLANKS.getDefaultState();
        BlockState bracket = Blocks.SPRUCE_STAIRS.getDefaultState();
        BlockState paint = Blocks.GREEN_TERRACOTTA.getDefaultState();
        BlockState lattice = Blocks.IRON_BARS.getDefaultState();
        BlockState roofTile = Blocks.DEEPSLATE_TILES.getDefaultState();
        BlockState roofStairs = Blocks.DEEPSLATE_BRICK_STAIRS.getDefaultState();
        BlockState roofSlab = Blocks.DEEPSLATE_TILE_SLAB.getDefaultState();

        if (paletteId != null && !paletteId.isBlank()) {
            stone = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", origin, 0xF00001L, stone);
            pillar = PaletteResolver.pick(world, paletteId, "PILLAR", origin, 0xF00002L, pillar);
            wall = PaletteResolver.pick(world, paletteId, "WALL_BASE", origin, 0xF00003L, wall);
            trim = PaletteResolver.pick(world, paletteId, "DECOR_DETAIL", origin, 0xF00004L, trim);
            bracket = PaletteResolver.pick(world, paletteId, "ROOF_SLOPE", origin, 0xF00008L, bracket);
            roofTile = PaletteResolver.pick(world, paletteId, "ROOF_TILE", origin, 0xF00005L, roofTile);
            roofStairs = PaletteResolver.pick(world, paletteId, "ROOF_SLOPE", origin, 0xF00006L, roofStairs);
            roofSlab = PaletteResolver.pick(world, paletteId, "FLOOR_SLAB", origin, 0xF00007L, roofSlab);
        }

        stone = explicitMaterial(p,"foundation_block",stone);
        BlockState floor = explicitMaterial(p,"floor_block",stone);
        pillar = explicitMaterial(p,"pillar_block",pillar);
        wall = explicitMaterial(p,"wall_block",wall);
        trim = explicitMaterial(p,"trim_block",trim);
        bracket = explicitMaterial(p,"bracket_block",bracket);
        lattice = explicitMaterial(p,"window_block",lattice);
        paint = explicitMaterial(p,"paint_block",paint);
        if (!p.boolVal("includePainting",true)) paint = null;
        roofTile = explicitMaterial(p,"roof_block",roofTile);
        boolean explicitRoof = p.raw().containsKey("roof_block");
        roofStairs = explicitMaterial(p,"roof_stairs_block",explicitRoof?roofTile:roofStairs);
        roofSlab = explicitMaterial(p,"roof_slab_block",explicitRoof?roofTile:roofSlab);

        int clearH = envelope.height();
        int roofOverhang = p.intVal("roofOverhang", 1, 0, 3);
        int clearMargin = Math.max(2, roofOverhang);
        for (int x = -clearMargin; x < outerW + clearMargin; x++) {
            for (int z = -clearMargin; z < outerD + clearMargin; z++) {
                for (int y = 0; y <= clearH; y++) {
                    put(blocks, origin, entrance, x, y, z, Blocks.AIR.getDefaultState());
                }
            }
        }

        fillRect(blocks, origin, entrance, 0, 0, 0, outerW - 1, platformH - 1, outerD - 1, stone);
        fillRect(blocks, origin, entrance, 0, platformH, 0, outerW - 1, platformH, outerD - 1, floor);
        ringRect(blocks, origin, entrance, 0, platformH, 0, outerW - 1, platformH, outerD - 1, trim);

        int yCol0 = platformH + 1;
        int yCol1 = yCol0 + bodyH - 2;
        int yWallTop = yCol0 + bodyH - 1;
        int bodyTop = platformH + bodyH;
        // Short Minecraft footprints cannot absorb a full jin-column grid; keep classic large halls.
        boolean interiorColumns = p.raw().containsKey("includeInteriorColumns")
                ? p.boolVal("includeInteriorColumns", true)
                : (w >= 21 && d >= 13);
        boolean timberFrame = p.boolVal("includeTimberFrame", true);
        int frameLevels = p.intVal("frameLevels", Math.min(3, bodyH - 3), 1, 4);
        if (timberFrame && frameLevels > bodyH - 3) throw new IllegalArgumentException(
                "梁架层数 " + frameLevels + " 超出当前堂高可用空间，请增大 hallHeight 或减少 frameLevels。");
        int frameBase = timberFrame ? yCol1 - frameLevels + 1 : yCol1;

        boolean porchRails = subEaves && p.boolVal("includePorchRailings", false);
        if (porchRails) {
            // Set the rail course first. The outer columns replace it at their own axes.
            boolean open = p.boolVal("includeEntrance", true);
            BlockState fence = Blocks.DARK_OAK_FENCE.getDefaultState();
            BlockState across = fence.with(Properties.WEST,true).with(Properties.EAST,true);
            BlockState along = fence.with(Properties.NORTH,true).with(Properties.SOUTH,true);
            for (int x=1;x<outerW-1;x++) {
                put(blocks,origin,entrance,x,yCol0,0,across);
                if (open && x>=doorMin && x<=doorMax) continue;
                boolean end = open && (x==doorMin-1 || x==doorMax+1);
                put(blocks,origin,entrance,x,yCol0,outerD-1,end ? pillar : across);
            }
            for (int z=1;z<outerD-1;z++) {
                put(blocks,origin,entrance,0,yCol0,z,along);
                put(blocks,origin,entrance,outerW-1,yCol0,z,along);
            }
        }
        for (int[] col : mainColumns) placeColumn(blocks, origin, entrance, col[0], yCol0, col[1], yCol1, pillar, trim);
        if (subEaves) {
            for (int[] col : outerColumns) placeColumn(blocks,origin,entrance,col[0],yCol0,col[1],yCol1-1,pillar,trim);
            addSubEavesBeams(blocks, origin, entrance, ox, oz, ox + w - 1, oz + d - 1, outerW - 1, outerD - 1, yCol1, trim);
        }

        fillWallsBetweenColumns(blocks, origin, entrance, ox, oz, xAxis, zAxis, yCol0, yWallTop, wall);
        if (p.boolVal("includeWindows", true))
            addLatticeWindows(blocks, origin, entrance, ox, oz, xAxis, zAxis, yCol0, yWallTop, trim, lattice, p.boolVal("includeEntrance",true));
        if (p.boolVal("includeEntrance", true))
            carveMainEntrance(blocks, origin, entrance, ox, oz, xAxis, d, yCol0);
        ringRect(blocks, origin, entrance, ox, yCol1, oz, ox+w-1, yCol1, oz+d-1, trim);
        boolean facadeDetails = p.boolVal("includeFacadeDetails", true);
        if (facadeDetails) addFacadeDetails(blocks, origin, entrance, ox, oz, xAxis, zAxis,
                yCol0, yWallTop, trim, p.boolVal("includeWindows", true), p.boolVal("includeEntrance", true));

        // Plan roof_type/roofType=none skips Chinese hall roof surfaces (capability-supported omit).
        // Keep timber frame, walls, and sub-eave colonnade — those are not removable roof tiles.
        boolean omitRoof = com.formacraft.common.style.ExplicitDesignPolicy.none(
                p.raw(), "roof_type", "roofType");
        List<PlannedBlock> roofBlocks = new ArrayList<>();
        String roofForm = omitRoof ? null
                : ChineseHallRoofGenerator.normalize(firstRoofForm(p));
        BlockState gableTrim = p.boolVal("includeGableTrim",false)
                && ("xuan_shan".equals(roofForm) || "xie_shan".equals(roofForm)) ? trim : null;
        List<BlockPos> boards = p.boolVal("includeBargeboards",false)
                && ("xuan_shan".equals(roofForm) || "xie_shan".equals(roofForm)) ? new ArrayList<>() : null;
        int roofRun = roofForm != null && roofForm.equals("wu_dian")
                ? Math.min((w-1)/2,(d-1)/2)+roofOverhang : (d-1)/2+roofOverhang;
        int roofRise = p.intVal("roofRise", roofRun, 3, 18);
        boolean softRoof = doubleEave || p.boolVal("flying_eaves", false)
                || "飞檐".equals(p.strVal("features", ""));
        int roofCurve = p.intVal("roofCurve", softRoof ? 35 : 0, 0, 100);
        boolean canLift = roofOverhang>0 && ("wu_dian".equals(roofForm) || "xie_shan".equals(roofForm));
        int roofCornerLift = p.intVal("roofCornerLift", softRoof && canLift ? 1 : 0, 0, 3);
        ChineseHallRoofGenerator.Shape roofShape = omitRoof ? null
                : new ChineseHallRoofGenerator.Shape(roofOverhang, roofCurve, roofCornerLift);
        boolean rafters = !omitRoof && roofOverhang>0 && p.boolVal("includeRafters",false);
        boolean flying = !omitRoof && roofOverhang>0 && p.boolVal("includeFlyingRafters",false);
        boolean caps = !omitRoof && p.boolVal("includeRidgeCaps",false);
        var roofDetails = new ArrayList<PlannedBlock>();
        int upperInset = 0;
        int upperBaseY = bodyTop;

        if (omitRoof) {
            // No roof tile / hip surface emission.
        } else if (doubleEave) {
            upperInset = Math.max(2, Math.min(w, d) / 4);
            int upperW = Math.max(5, w - upperInset * 2);
            int upperD = Math.max(5, d - upperInset * 2);
            // Divide one authored rise between the two tiers, proportional to their runs.
            int lowerRun=upperInset+roofOverhang-1;
            int upperRun=(("wu_dian".equals(roofForm)?Math.min(upperW,upperD):upperD)-1)/2+roofOverhang;
            // Count the last skirt tile separately from the slope. Where the upper
            // eave projects, leave one course for its shadow line or flying rafters.
            int upperMinimum=Math.min(roofRise-1,Math.max(2,roofCornerLift));
            int transition=roofOverhang>0 && roofRise-upperMinimum>=3 ? 2 : 1;
            int slopeBudget=roofRise-transition;
            int lowerSlope=Math.clamp(Math.round((float)slopeBudget*lowerRun/(lowerRun+upperRun)),
                    Math.min(1,slopeBudget-upperMinimum),slopeBudget-upperMinimum);
            int upperRise=slopeBudget-lowerSlope;
            int skirtTop=bodyTop+lowerSlope;
            upperBaseY=skirtTop+transition;
            ChineseHallRoofGenerator.skirt(roofBlocks,w,d,bodyTop,upperInset,lowerSlope,roofShape,roofTile,roofStairs);
            if (rafters || flying)
                sampleRafters(roofDetails,roofBlocks,w,d,0,true,rafters,flying,roofOverhang,pillar,trim);
            var upperRoof=new ArrayList<PlannedBlock>();
            ChineseHallRoofGenerator.hall(upperRoof,upperW,upperD,upperBaseY,roofForm,upperRise,
                    roofShape,roofTile,roofStairs,wall,gableTrim,boards);
            if (rafters || flying)
                sampleRafters(roofDetails,upperRoof,upperW,upperD,upperInset,canLift,rafters,flying,roofOverhang,pillar,trim);
            var underside=new java.util.HashMap<BlockPos,Integer>();
            for(var cell:upperRoof) {
                var pos=cell.getPos().add(upperInset,0,upperInset);
                roofBlocks.add(new PlannedBlock(pos,cell.getTargetState()));
                underside.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::min);
            }
            // Close just the upper bearing ring, including under raised corners.
            for(int x=upperInset;x<w-upperInset;x++) for(int z=upperInset;z<d-upperInset;z++) {
                if(x!=upperInset && x!=w-upperInset-1 && z!=upperInset && z!=d-upperInset-1) continue;
                int bottom=underside.get(new BlockPos(x,0,z));
                for(int y=skirtTop;y<bottom;y++)
                    roofBlocks.add(new PlannedBlock(new BlockPos(x,y,z),trim));
            }
        } else {
            ChineseHallRoofGenerator.hall(
                    roofBlocks, w, d, bodyTop, roofForm, roofRise, roofShape, roofTile, roofStairs, wall, gableTrim, boards);
            if (rafters || flying)
                sampleRafters(roofDetails,roofBlocks,w,d,0,canLift,rafters,flying,roofOverhang,pillar,trim);
        }
        int rafterCandidates = roofDetails.size();
        if (caps) {
            for (BlockPos end : ChineseHallRoofGenerator.hallRidgeEnds(
                    roofForm,w-2*upperInset,d-2*upperInset,roofOverhang,bodyTop+roofRise+1))
                roofDetails.add(new PlannedBlock(end.add(upperInset,0,upperInset),roofSlab));
        }
        Map<BlockPos, Integer> roofBottom = new java.util.HashMap<>();
        for (PlannedBlock roofBlock : roofBlocks) {
            BlockPos pos = roofBlock.getPos();
            roofBottom.merge(new BlockPos(ox+pos.getX(),0,oz+pos.getZ()),pos.getY(),Math::min);
        }
        if (subEaves && !omitRoof) for (int x=0;x<outerW;x++) for (int z=0;z<outerD;z++)
            if (x<ox||x>=ox+w||z<oz||z>=oz+d)
                roofBottom.merge(new BlockPos(x,0,z),bodyTop,Math::min);
        if (!omitRoof && p.boolVal("includeBrackets", true)) {
            int reach = subEaves ? Math.min(roofOverhang, subDepth-1) : roofOverhang;
            addPuzuoAtColumns(blocks, origin, entrance, ox, oz, ox+w-1, oz+d-1,
                    mainColumns, yCol1, roofBottom, trim, bracket, paint);
            if (reach>0) {
                for (Direction side : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST)) {
                    boolean front = side.getAxis()==Direction.Axis.Z;
                    int[] axis = front ? xAxis : zAxis;
                    int x = side==Direction.EAST ? ox+w-1 : ox;
                    int z = side==Direction.SOUTH ? oz+d-1 : oz;
                    addBayArms(blocks, origin, entrance, x, z, axis, side, reach, yCol1,
                            roofBottom, trim, bracket, paint);
                }
                if (canLift) addCornerArms(blocks,origin,entrance,ox,oz,w,d,reach,yCol1,roofBottom,trim,paint);
            }
            if (subEaves) {
                addPuzuoAtColumns(blocks, origin, entrance, 0, 0, outerW-1, outerD-1,
                        outerColumns, yCol1, roofBottom, trim, bracket, paint);
                // The porch ring owns its own column line. Only continue beyond
                // it when the main hip actually projects past the outer columns.
                if (canLift && roofOverhang>subDepth)
                    addCornerArms(blocks,origin,entrance,0,0,outerW,outerD,
                            roofOverhang-subDepth,yCol1,roofBottom,trim,paint);
            }
        }
        if (subEaves) {
            if (!omitRoof) {
                int innerRoofY = bodyTop;
                ChineseTypologyDetailUtil.addSubEavesInnerRoof(
                        (pos, state) -> put(blocks, placedOrigin, entrance, pos.getX(), pos.getY(), pos.getZ(), state),
                        ox, oz, ox + w - 1, oz + d - 1,
                        0, 0, outerW - 1, outerD - 1,
                        innerRoofY, roofSlab, roofStairs
                );
            }
        }

        for (PlannedBlock pb : roofBlocks) {
            put(blocks, origin, entrance, ox + pb.getPos().getX(), pb.getPos().getY(), oz + pb.getPos().getZ(), pb.getTargetState());
        }

        // Frames stay below the roof plane; no roof blocks are carved or replaced here.
        var columnTops=new java.util.HashMap<BlockPos,Integer>();
        if (interiorColumns) {
            for (int xi=1;xi<xAxis.length-1;xi++) for (int zi=1;zi<zAxis.length-1;zi++) {
                int x=ox+xAxis[xi], z=oz+zAxis[zi];
                // Without beams the capital bears directly below the first roof or ring cell.
                // A roofless hall retains its original free-standing column height.
                int capitalY = timberFrame ? frameBase
                        : roofBottom.getOrDefault(new BlockPos(x,0,z),bodyTop)-1;
                BlockPos foot=rotate(origin.add(x,yCol0,z),origin,entrance);
                columnTops.put(foot,capitalY + (!timberFrame && !omitRoof ? 1 : 0));
                placeColumn(blocks,origin,entrance,x,yCol0,z,capitalY-1,pillar,trim);
            }
        }
        if (timberFrame) addInteriorFrame(blocks, origin, entrance, ox, oz, w, d, xAxis, zAxis,
                frameBase, frameLevels, pillar, trim, upperInset, roofBottom);

        // Decorative boards never alter the bearing surface or displace a bracket cap.
        int placedRafters=0, placedCaps=0;
        if (boards!=null || !roofDetails.isEmpty()) {
            var occupied = new java.util.HashSet<BlockPos>();
            for (PlannedBlock cell:blocks)
                if (!cell.getTargetState().isAir()) occupied.add(cell.getPos());
            if (boards!=null) for (BlockPos local:boards) {
                BlockPos pos = local.add(ox+upperInset,0,oz+upperInset);
                if (occupied.add(rotate(origin.add(pos),origin,entrance)))
                    put(blocks,origin,entrance,pos.getX(),pos.getY(),pos.getZ(),trim);
            }
            for (int i=0;i<roofDetails.size();i++) {
                PlannedBlock detail=roofDetails.get(i);
                BlockPos pos = detail.getPos().add(ox,0,oz);
                BlockPos worldPos = rotate(origin.add(pos),origin,entrance);
                boolean cap = i>=rafterCandidates;
                if (occupied.contains(cap ? worldPos.down() : worldPos.up()) && occupied.add(worldPos)) {
                    put(blocks,origin,entrance,pos.getX(),pos.getY(),pos.getZ(),detail.getTargetState());
                    if (cap) placedCaps++;
                    else placedRafters++;
                }
            }
        }

        if (p.boolVal("includeEntrance", true) && p.boolVal("includeEntranceSteps", true))
            addTerraceSteps(blocks, origin, entrance, doorMin, doorMax, outerD, platformH, clearMargin, stone);

        String ref = p.strVal("reference_landmark", "");
        String desc = String.format(
                "木构大殿 tailiang_timber_hall（主体%d×%d格，外台基%d×%d格；开间%d×%d，堂高%d格，台基高%d格，入口%s，锚点%s；"
                        +"屋顶%s，升高%d格，出檐%d格，曲率%d，翘角%d格；重檐%s，副檐%s，内柱%s，梁架%d层，斗拱%s，彩画%s；"
                        +"墙=%s，柱=%s，地面=%s，台基=%s，梁枋=%s，屋面=%s，坡面=%s，副檐材=%s，窗=%s，斗拱材=%s，彩画材=%s；参考=%s）",
                w,d,outerW,outerD,baysX,baysZ,bodyH,platformH,entrance.name(),
                "corner".equalsIgnoreCase(p.strVal("anchorMode","center"))?"corner":"center",
                roofForm,roofRise,roofOverhang,roofCurve,roofCornerLift,
                doubleEave,subEaves,interiorColumns,timberFrame?frameLevels:0,p.boolVal("includeBrackets",true),
                paint!=null&&p.boolVal("includeBrackets",true),
                materialId(wall),materialId(pillar),materialId(floor),materialId(stone),materialId(trim),
                materialId(roofTile),materialId(roofStairs),materialId(roofSlab),materialId(lattice),materialId(bracket),
                paint==null||!p.boolVal("includeBrackets",true)?"禁用":materialId(paint),ref.isBlank()?"-":ref
        );
        if(doubleEave && !omitRoof) desc+="；上檐内收"+upperInset+"格，檐口高差"+(upperBaseY-bodyTop)+"格";
        if (doubleEave && canLift && roofCornerLift>bodyTop+roofRise-upperBaseY)
            desc += "；上檐起翘受层高限制，实际为" + (bodyTop+roofRise-upperBaseY) + "格";
        desc += "；立面窗框/檐枋细化=" + facadeDetails;
        desc += "；面阔柱轴=" + java.util.Arrays.toString(xAxis) + "，副阶栏杆=" + porchRails + "，山面收边=" + (gableTrim!=null);
        if (rafters || flying) desc += "；椽子及飞椽实际新增" + placedRafters + "格（候选" + rafterCandidates + "格）";
        if (caps) desc += "；正脊端饰实际新增" + placedCaps + "格";
        var auditLayout=new HallGeometryAudit.Layout(origin,entrance,subDepth,
                platformH,xAxis,zAxis,p.boolVal("includeEntrance",true),p.boolVal("includeEntranceSteps",true),columnTops,
                p.boolVal("includeWindows",true)?lattice:null,
                omitRoof ? -1 : bodyTop+roofRise+(placedCaps>0?1:0));
        var audit=HallGeometryAudit.inspect(blocks,auditLayout);
        HallGeometryAudit.attach(blocks,auditLayout,roofOverhang);
        desc+=audit.summary();
        for (var issue:audit.issues())
            com.formacraft.FormacraftMod.LOGGER.warn("[ChineseHall] {} {} count={} positions={}",
                    issue.code(),issue.message(),issue.affectedCount(),issue.positions());
        com.formacraft.FormacraftMod.LOGGER.info("[ChineseHall] {}",desc);
        return new AuditedHall(new GeneratedStructure(null,anchor,desc,blocks),audit);
    }

    public static boolean wantsDoubleEave(TypologyParams p) {
        if (p.boolVal("double_eaves", false) || p.boolVal("double_eave", false)
                || p.boolVal("doubleEaves", false) || p.boolVal("doubleEave", false)) {
            return true;
        }
        if (p.intVal("eave_tiers", 1, 1, 4) >= 2 || p.intVal("eaveTiers", 1, 1, 4) >= 2) {
            return true;
        }
        String roof = p.strVal("roofType", "");
        if (roof.isBlank()) roof = p.strVal("roof_type", "");
        return roof.toLowerCase(java.util.Locale.ROOT).contains("重檐")
                || roof.toLowerCase(java.util.Locale.ROOT).contains("double_eave");
    }

    /**
     * Read roof form after {@link com.formacraft.common.typology.TypologyParamResolver} merge.
     * Resolver unifies roofType/roof_type by provenance and decomposes double_eave_*.
     */
    private static String firstRoofForm(TypologyParams p) {
        String camel = p.strVal("roofType", "");
        if (!camel.isBlank()) return stripDoubleEavePrefix(camel);
        String snake = p.strVal("roof_type", "");
        if (!snake.isBlank()) return stripDoubleEavePrefix(snake);
        return "xie_shan";
    }

    /** Defense in depth: never pass double_eave_* into ChineseHallRoofGenerator.normalize. */
    private static String stripDoubleEavePrefix(String form) {
        if (form == null) return "xie_shan";
        String lower = form.trim().toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("double_eave_")) {
            return lower.substring("double_eave_".length());
        }
        if (lower.startsWith("重檐")) {
            return lower.substring("重檐".length());
        }
        return form.trim();
    }

    private static void addSubEavesBeams(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                         int ix0, int iz0, int ix1, int iz1, int ox1, int oz1, int y, BlockState beam) {
        ringRect(blocks, origin, entrance, ix0 - 1, y, iz0 - 1, ix1 + 1, y, iz1 + 1, beam);
        ringRect(blocks, origin, entrance, 0, y, 0, ox1, y, oz1, beam);
    }

    private static BlockState explicitMaterial(TypologyParams params,String key,BlockState fallback) {
        if(!params.raw().containsKey(key)) return fallback;
        String value=params.strVal(key,"");
        net.minecraft.util.Identifier id=net.minecraft.util.Identifier.tryParse(value);
        if(id==null||!net.minecraft.registry.Registries.BLOCK.containsId(id))
            throw new IllegalArgumentException("E_MATERIAL_INVALID: "+key+"="+value);
        BlockState state=net.minecraft.registry.Registries.BLOCK.get(id).getDefaultState();
        if(state.isAir()||!state.getFluidState().isEmpty())
            throw new IllegalArgumentException("E_MATERIAL_INVALID: "+key+"="+value+" 必须为非空气、非流体方块");
        return state;
    }

    private static String materialId(BlockState state) {
        return net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).toString();
    }

    private static BlockState timberAxis(BlockState timber, Direction.Axis axis, BlockState fallback) {
        return timber.contains(Properties.AXIS) ? timber.with(Properties.AXIS, axis) : fallback;
    }

    private static void addInteriorFrame(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                          int x0, int z0, int w, int d, int[] xs, int[] zs, int baseY, int levels,
                                          BlockState timber, BlockState trim, int upperInset,
                                          Map<BlockPos,Integer> roofBottom) {
        BlockState crossBeam = timberAxis(timber, Direction.Axis.Z, trim);
        BlockState purlin = timberAxis(timber, Direction.Axis.X, trim);
        BlockState post = timberAxis(timber, Direction.Axis.Y, trim);
        // Tie the inner column rows together without crossing the side wall.
        for(int zi=1;zi<zs.length-1;zi++) for(int x=1;x<w-1;x++)
            put(blocks,origin,entrance,x0+x,baseY,z0+zs[zi],purlin);
        // In a single bay, bear the two end frames just inside the gables.
        // This adds no interior columns and leaves the door axis open.
        if(xs.length==2) {
            int endSeat=Math.max(1,upperInset);
            xs=new int[]{0,endSeat,w-1-endSeat,w-1};
        }
        int retreat=Math.min((d-3)/2,2*(levels-1));
        if(upperInset>0) retreat=Math.min(retreat,upperInset);
        for(int level=0;level<levels;level++) {
            int start=levels==1?0:Math.ceilDiv(level*retreat,levels-1);
            int end=d-1-start, y=baseY+level;
            // Transverse beams run across the depth at each interior facade grid line.
            for(int xi=1;xi<xs.length-1;xi++) {
                int x=x0+xs[xi];
                if(level>0) {
                    put(blocks,origin,entrance,x,y-1,z0+start,post);
                    put(blocks,origin,entrance,x,y-1,z0+end,post);
                }
                for(int z=Math.max(1,start);z<=Math.min(d-2,end);z++)
                    put(blocks,origin,entrance,x,y,z0+z,crossBeam);
            }
            if(level>0) for(int z:new int[]{start,end}) for(int x=1;x<w-1;x++)
                put(blocks,origin,entrance,x0+x,y,z0+z,purlin);
        }
        // The crown posts start on the top beam and stop below the actual
        // underside, including the bearing ring of a double-eaved hall.
        int seat=upperInset>0?upperInset:Math.max(1,retreat);
        int[] seats={seat,d-1-seat};
        boolean directBearing=false;
        for(int xi=1;xi<xs.length-1;xi++) {
            int x=xs[xi];
            if(x<upperInset || x>=w-upperInset) continue;
            directBearing=true;
            for(int z:seats)
                addBracketPost(blocks,origin,entrance,x0+x,z0+z,baseY+levels,roofBottom,post,null);
        }
        // A wide central bay can put every frame outside the upper ring.
        // Span between the side plates on the top course, retaining the authored
        // columns below. The last frame level may already carry these purlins.
        if(upperInset>0 && !directBearing) {
            for(int z:seats) {
                if(levels==1 || retreat!=seat) {
                    for(int x=1;x<w-1;x++)
                        put(blocks,origin,entrance,x0+x,baseY+levels-1,z0+z,purlin);
                }
                for(int x:new int[]{upperInset,w-1-upperInset})
                    addBracketPost(blocks,origin,entrance,x0+x,z0+z,baseY+levels,roofBottom,post,null);
            }
        }
    }

    private static List<int[]> columnPositions(int x0, int z0, int[] xs, int[] zs) {
        List<int[]> columns = new ArrayList<>();
        for (int x : xs) {
            columns.add(new int[]{x0+x,z0});
            columns.add(new int[]{x0+x,z0+zs[zs.length-1]});
        }
        for (int i=1;i<zs.length-1;i++) {
            columns.add(new int[]{x0,z0+zs[i]});
            columns.add(new int[]{x0+xs[xs.length-1],z0+zs[i]});
        }
        return columns;
    }

    private static BlockState trimSlab(BlockState trim) {
        BlockState moulding = trim;
        String id = materialId(trim);
        if (id.endsWith("_planks")) {
            var slabId = net.minecraft.util.Identifier.tryParse(id.replace("_planks", "_slab"));
            if (slabId != null && net.minecraft.registry.Registries.BLOCK.containsId(slabId))
                moulding = net.minecraft.registry.Registries.BLOCK.get(slabId).getDefaultState();
        }
        return moulding;
    }

    // Sample each tier independently. Restrict runs to the perpendicular slope, leaving
    // the diagonal corner to the existing hip and bracket assembly.
    private static void sampleRafters(List<PlannedBlock> roofDetails,List<PlannedBlock> roof,
                                      int width,int depth,int inset,boolean hip,boolean rafters,
                                      boolean flying,int e,BlockState pillar,BlockState trim) {
        Map<BlockPos,Integer> bottom = new java.util.HashMap<>();
        for (var cell:roof) {
            BlockPos pos = cell.getPos();
            bottom.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::min);
        }
        BlockState tip = trimSlab(trim);
        if (tip.contains(Properties.SLAB_TYPE))
            tip = tip.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP);
        for (Direction side:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            boolean front = side.getAxis()==Direction.Axis.Z;
            if (!front && !hip) continue;
            int length = front ? width : depth;
            BlockState beam = timberAxis(pillar,side.getAxis(),trim);
            for (int a=length/2%2;a<length;a+=2) for (int k=1;k<=e;k++) {
                boolean outer = k==e && flying;
                if (!outer && !rafters) continue;
                int x = front ? a : side==Direction.WEST ? -k : width-1+k;
                int z = front ? (side==Direction.NORTH ? -k : depth-1+k) : a;
                Integer y = bottom.get(new BlockPos(x,0,z));
                if (y!=null) roofDetails.add(new PlannedBlock(new BlockPos(x+inset,y-1,z+inset),outer?tip:beam));
            }
        }
    }

    /** Projected timber courses give each bay depth without moving its wall or blocking the doorway. */
    private static void addFacadeDetails(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                         int x0, int z0, int[] xs, int[] zs, int y0, int yTop,
                                         BlockState trim, boolean windows, boolean doorway) {
        BlockState moulding = trimSlab(trim);
        BlockState sill = moulding.contains(Properties.SLAB_TYPE)
                ? moulding.with(Properties.SLAB_TYPE, net.minecraft.block.enums.SlabType.TOP) : moulding;
        int x1 = x0 + xs[xs.length - 1], z1 = z0 + zs[zs.length - 1];
        for (int x = x0; x <= x1; x++) {
            put(blocks, origin, entrance, x, yTop - 1, z0 - 1, trim);
            put(blocks, origin, entrance, x, yTop - 1, z1 + 1, trim);
        }
        for (int z = z0; z <= z1; z++) {
            put(blocks, origin, entrance, x0 - 1, yTop - 1, z, trim);
            put(blocks, origin, entrance, x1 + 1, yTop - 1, z, trim);
        }
        int bottom = y0 + 1, top = windowHead(y0,yTop);
        // The continuous eave beam doubles as the header in a low hall.
        boolean separateHeader = top < yTop - 1;
        int entry = (xs.length - 1) / 2;
        if (doorway && y0+3 < yTop-1)
            for (int x=x0+xs[entry]+1;x<x0+xs[entry+1];x++)
                put(blocks, origin, entrance, x, y0+3, z1 + 1, moulding);
        if (!windows) return;
        for (int i = 0; i < xs.length - 1; i++) {
            for (int x = x0 + xs[i] + 1; x < x0 + xs[i + 1]; x++) {
                put(blocks, origin, entrance, x, bottom, z0 - 1, sill);
                if (separateHeader) put(blocks, origin, entrance, x, top, z0 - 1, moulding);
                // The entrance bay gets a lintel, never a sill across the walking path.
                if (doorway && i == entry) continue;
                put(blocks, origin, entrance, x, bottom, z1 + 1, sill);
                if (separateHeader) put(blocks, origin, entrance, x, top, z1 + 1, moulding);
            }
        }
        for (int i = 0; i < zs.length - 1; i++) {
            for (int z = z0 + zs[i] + 1; z < z0 + zs[i + 1]; z++) {
                for (int x : new int[]{x0 - 1, x1 + 1}) {
                    put(blocks, origin, entrance, x, bottom, z, sill);
                    if (separateHeader) put(blocks, origin, entrance, x, top, z, moulding);
                }
            }
        }
    }

    // Keep a solid sill course and scale the lattice from one to three rows.
    private static int windowHead(int y0,int yTop) {
        return Math.min(yTop-1,y0+2+(yTop-y0+1)/4);
    }

    private static BlockState latticeAlongWall(BlockState state,boolean across) {
        if (!(state.getBlock() instanceof net.minecraft.block.PaneBlock)
                && !(state.getBlock() instanceof net.minecraft.block.FenceBlock)) return state;
        // Local axes only. put() rotates both the position and the connections.
        return state.with(Properties.WEST,across).with(Properties.EAST,across)
                .with(Properties.NORTH,!across).with(Properties.SOUTH,!across);
    }

    private static void addLatticeWindows(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                          int x0, int z0, int[] xs, int[] zs, int y0, int yTop,
                                          BlockState frame, BlockState infill, boolean doorway) {
        int bottom=y0+1, top=windowHead(y0,yTop);
        BlockState across=latticeAlongWall(infill,true), along=latticeAlongWall(infill,false);
        int entry=doorway ? (xs.length-1)/2 : -1;
        for (int i=0;i<xs.length-1;i++) {
            int start=xs[i]+1, end=xs[i+1]-1;
            for(int x=start;x<=end;x++) for(int y=bottom;y<=top;y++) {
                BlockState state=y==bottom || y==top ? frame : across;
                put(blocks,origin,entrance,x0+x,y,z0,state);
                if(i!=entry) put(blocks,origin,entrance,x0+x,y,z0+zs[zs.length-1],state);
                else if(y==y0+3) put(blocks,origin,entrance,x0+x,y,z0+zs[zs.length-1],frame);
            }
        }
        for (int i=0;i<zs.length-1;i++) {
            int start=zs[i]+1,end=zs[i+1]-1;
            for(int z=start;z<=end;z++) for(int y=bottom;y<=top;y++) {
                BlockState state=y==bottom || y==top ? frame : along;
                put(blocks,origin,entrance,x0,y,z0+z,state);
                put(blocks,origin,entrance,x0+xs[xs.length-1],y,z0+z,state);
            }
        }
    }

    private static void carveMainEntrance(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                          int x0, int z0, int[] xs, int depth, int y0) {
        int bay=(xs.length-1)/2;
        for(int x=xs[bay]+1;x<xs[bay+1];x++) for(int y=y0;y<=y0+2;y++)
            put(blocks,origin,entrance,x0+x,y,z0+depth-1,Blocks.AIR.getDefaultState());
    }

    private static void addPuzuoAtColumns(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                          int x0, int z0, int x1, int z1, List<int[]> columns,
                                          int y, Map<BlockPos,Integer> roofBottom,
                                          BlockState timber, BlockState gong, BlockState paint) {
        for (int[] col : columns) {
            int x = col[0];
            int z = col[1];
            boolean corner = ChineseTypologyDetailUtil.isCornerColumn(x, z, x0, z0, x1, z1);
            Direction out = ChineseTypologyDetailUtil.outwardFromRectEdge(x, z, x0, z0, x1, z1);
            addBracketPost(blocks,origin,entrance,x,z,y,roofBottom,timber,null);
            List<Direction> arms = corner ? List.of(out,x==x0?Direction.WEST:Direction.EAST) : List.of(out);
            for (Direction arm : arms) {
                int ax=x+arm.getOffsetX(),az=z+arm.getOffsetZ();
                Integer bottom=roofBottom.get(new BlockPos(ax,0,az));
                if(bottom==null||bottom<=y) continue;
                // One horizontal arm touches the shaft; its cap ends strictly below the roof.
                put(blocks,origin,entrance,ax,y-1,az,withFacing(gong,arm));
                addBracketPost(blocks,origin,entrance,ax,az,y,roofBottom,timber,paint);
            }
        }
    }

    private static void addCornerArms(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                      int x0,int z0,int width,int depth,int reach,int y,
                                      Map<BlockPos,Integer> roofBottom,BlockState timber,BlockState paint) {
        for (int sx:new int[]{-1,1}) for (int sz:new int[]{-1,1}) {
            int x=sx<0 ? x0 : x0+width-1;
            int z=sz<0 ? z0 : z0+depth-1;
            for (int k=1;k<=reach;k++) {
                int ax=x+k*sx, az=z+k*sz;
                // Column arms already flank the first diagonal cell.
                if (k>1) {
                    addBracketPost(blocks,origin,entrance,ax-sx,az,y,roofBottom,timber,paint);
                    addBracketPost(blocks,origin,entrance,ax,az-sz,y,roofBottom,timber,paint);
                }
                addBracketPost(blocks,origin,entrance,ax,az,y,roofBottom,timber,paint);
            }
        }
    }

    private static void addBayArms(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                   int x, int z, int[] axis, Direction side, int reach, int y,
                                   Map<BlockPos,Integer> roofBottom, BlockState timber, BlockState gong, BlockState paint) {
        boolean front = side.getAxis()==Direction.Axis.Z;
        for (int i=0;i<axis.length;i++) {
            int span = i+1<axis.length ? axis[i+1]-axis[i] : 0;
            // Keep paired centre cells for odd spans. Column heads already carry the first step.
            for (int offset=axis[i];offset<=axis[i]+(span+1)/2;offset++) {
                boolean infill = offset!=axis[i];
                if (infill && (span<4 || offset<axis[i]+span/2)) continue;
                for (int k=infill?1:2;k<=reach;k++) {
                    int ax=x+(front?offset:0)+k*side.getOffsetX();
                    int az=z+(front?0:offset)+k*side.getOffsetZ();
                    Integer bottom=roofBottom.get(new BlockPos(ax,0,az));
                    if (bottom==null || bottom<=y) break;
                    if (k==1) put(blocks,origin,entrance,ax,y,az,withFacing(gong,side));
                    addBracketPost(blocks,origin,entrance,ax,az,k==1?y+1:y,roofBottom,timber,paint);
                }
            }
        }
    }

    private static void addBracketPost(List<PlannedBlock> blocks,BlockPos origin,Direction entrance,
                                       int x,int z,int y,Map<BlockPos,Integer> roofBottom,
                                       BlockState timber,BlockState paint) {
        Integer bottom=roofBottom.get(new BlockPos(x,0,z));
        if(bottom==null) return;
        for(int level=y;level<bottom;level++)
            put(blocks,origin,entrance,x,level,z,paint!=null&&level==bottom-1?paint:timber);
    }

    private static BlockState foundationStair(BlockState foundation) {
        String family = materialId(foundation).replaceFirst("_(planks|block)$", "");
        if (family.endsWith("_bricks") || family.endsWith("_tiles") || family.equals("minecraft:bricks"))
            family = family.substring(0, family.length()-1);
        var id = net.minecraft.util.Identifier.tryParse(family + "_stairs");
        var registry = net.minecraft.registry.Registries.BLOCK;
        if (id != null && registry.containsId(id) && registry.get(id) instanceof net.minecraft.block.StairsBlock)
            return registry.get(id).getDefaultState();
        return Blocks.STONE_BRICK_STAIRS.getDefaultState();
    }

    private static void addTerraceSteps(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                        int doorMin, int doorMax, int outerDepth, int platformH, int clearMargin, BlockState stone) {
        BlockState stair = withFacing(foundationStair(stone), Direction.NORTH);
        // The floor occupies platformH itself. The last tread must start at local y=0.
        for (int tier=0;tier<=platformH;tier++) {
            int z=outerDepth+tier, y=platformH-tier;
            for (int x=doorMin;x<=doorMax;x++) {
                for (int below=0;below<y;below++)
                    put(blocks, origin, entrance, x, below, z, stone);
                put(blocks, origin, entrance, x, y, z, stair);
                // The outer treads can extend beyond the hall's rectangular air pass.
                // Keep clearance inside the stair width and in the normal protected edit plan.
                if (tier>=clearMargin) for (int h=1;h<=2;h++)
                    put(blocks,origin,entrance,x,y+h,z,Blocks.AIR.getDefaultState());
            }
        }
    }

    private static void fillWallsBetweenColumns(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                                int x0, int z0, int[] xs, int[] zs,
                                                int y0, int yTop, BlockState wall) {
        for(int y=y0;y<=yTop;y++) {
            for(int i=0;i<xs.length-1;i++) for(int x=xs[i]+1;x<xs[i+1];x++) {
                put(blocks,origin,entrance,x0+x,y,z0,wall);
                put(blocks,origin,entrance,x0+x,y,z0+zs[zs.length-1],wall);
            }
            for(int i=0;i<zs.length-1;i++) for(int z=zs[i]+1;z<zs[i+1];z++) {
                put(blocks,origin,entrance,x0,y,z0+z,wall);
                put(blocks,origin,entrance,x0+xs[xs.length-1],y,z0+z,wall);
            }
        }
    }

    private static void placeColumn(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                    int x, int y0, int z, int y1,
                                    BlockState pillar, BlockState capital) {
        for (int y = y0; y <= y1; y++) {
            put(blocks, origin, entrance, x, y, z, pillar);
        }
        put(blocks, origin, entrance, x, y1 + 1, z, capital);
    }

    private static void fillRect(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                 int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    put(blocks, origin, entrance, x, y, z, s);
                }
            }
        }
    }

    private static void ringRect(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                 int x0, int y, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = x0; x <= x1; x++) {
            put(blocks, origin, entrance, x, y, z0, s);
            put(blocks, origin, entrance, x, y, z1, s);
        }
        for (int z = z0; z <= z1; z++) {
            put(blocks, origin, entrance, x0, y, z, s);
            put(blocks, origin, entrance, x1, y, z, s);
        }
    }

    private static void put(List<PlannedBlock> blocks, BlockPos origin, Direction entrance, int x, int y, int z, BlockState state) {
        if (entrance != null) state = state.rotate(switch (entrance) {
            case NORTH -> net.minecraft.util.BlockRotation.CLOCKWISE_180;
            case EAST -> net.minecraft.util.BlockRotation.COUNTERCLOCKWISE_90;
            case WEST -> net.minecraft.util.BlockRotation.CLOCKWISE_90;
            default -> net.minecraft.util.BlockRotation.NONE;
        });
        blocks.add(new PlannedBlock(rotate(origin.add(x, y, z), origin, entrance), state));
    }

    static BlockPos rotate(BlockPos local, BlockPos origin, Direction entrance) {
        int lx = local.getX() - origin.getX();
        int ly = local.getY() - origin.getY();
        int lz = local.getZ() - origin.getZ();
        if (entrance == null || entrance == Direction.SOUTH) {
            return origin.add(lx, ly, lz);
        }
        return switch (entrance) {
            case NORTH -> origin.add(-lx, ly, -lz);
            case EAST -> origin.add(lz, ly, -lx);
            case WEST -> origin.add(-lz, ly, lx);
            default -> origin.add(lx, ly, lz);
        };
    }

    private static BlockState withFacing(BlockState state, Direction facing) {
        if (state != null && state.contains(Properties.HORIZONTAL_FACING)) {
            return state.with(Properties.HORIZONTAL_FACING, facing);
        }
        return state;
    }

    private static Direction facingFromParam(String facing) {
        try {
            return Direction.valueOf(facing.trim().toUpperCase());
        } catch (Exception e) {
            return Direction.SOUTH;
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int clampOdd(int v, int min, int max) {
        v = clamp(v, min, max);
        if (v % 2 == 0) v += 1;
        return clamp(v, min, max);
    }
}
