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
        return HallBayGrid.bayAxis(cells,bays);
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
        int[] xAxis = HallBayGrid.facadeAxis(w, baysX, p.strVal("baySpansX", "")), zAxis = bayAxis(d, baysZ);
        var mainColumns = columnPositions(ox, oz, xAxis, zAxis);
        int doorBay = Math.min(baysX - 1, baysX / 2);
        int doorMin = ox + xAxis[doorBay] + 1, doorMax = ox + xAxis[doorBay + 1] - 1;
        var outerColumns = columnPositions(0, 0, bayAxis(outerW, Math.max(1, (outerW - 1) / bayWidth)),
                bayAxis(outerD, Math.max(1, (outerD - 1) / bayWidth)));
        if (subEaves && p.boolVal("includeEntrance", true)) {
            // Carry both stair edges up to the porch beam. Replace neighbouring
            // grid posts as well, so a one-cell shift never makes a double post.
            int left=doorMin-1, right=doorMax+1;
            outerColumns.removeIf(col -> col[1]==outerD-1 && col[0]>=left-1 && col[0]<=right+1);
            outerColumns.add(new int[]{left,outerD-1});
            outerColumns.add(new int[]{right,outerD-1});
        }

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

        stone = structuralMaterial(p,"foundation_block",stone);
        BlockState floor = structuralMaterial(p,"floor_block",stone);
        BlockState plinthBase = solidDetailMaterial(p,"plinth_base_block",stone);
        BlockState plinthBody = solidDetailMaterial(p,"plinth_body_block",stone);
        pillar = along(structuralMaterial(p,"pillar_block",pillar),Direction.Axis.Y);
        wall = explicitMaterial(p,"wall_block",wall);
        // DECOR_DETAIL may be a pane or a trapdoor. This slot also carries beams and capitals.
        String frameNote="";
        if (!p.raw().containsKey("trim_block") && !fullCell(trim)) {
            BlockState frame=PaletteResolver.pick(world,paletteId,"FRAME",origin,0xF00004L,pillar);
            BlockState replacement=fullCell(frame)?frame:pillar;
            frameNote="；梁枋选材："+materialId(trim)+"不能填满梁位，采用"+materialId(replacement);
            trim=replacement;
        }
        trim = structuralMaterial(p,"trim_block",trim);
        BlockState coping = solidDetailMaterial(p,"plinth_edge_block",trim);
        boolean omitRoof = com.formacraft.common.style.ExplicitDesignPolicy.none(
                p.raw(), "roof_type", "roofType");
        boolean bracketsEnabled = !omitRoof && p.boolVal("includeBrackets",true);
        if (bracketsEnabled) bracket = explicitMaterial(p,"bracket_block",bracket);
        boolean windows=p.boolVal("includeWindows",true);
        if (windows) lattice = explicitMaterial(p,"window_block",lattice);
        boolean beamPainting = p.boolVal("includeBeamPainting",false);
        if (!p.boolVal("includePainting",true) || (!bracketsEnabled && !beamPainting)) paint = null;
        else if (bracketsEnabled || !p.raw().containsKey("beam_paint_block"))
            paint = explicitMaterial(p,"paint_block",paint);
        if (!omitRoof) {
            roofTile = explicitMaterial(p,"roof_block",roofTile);
            boolean explicitRoof = p.raw().containsKey("roof_block");
            roofStairs = explicitMaterial(p,"roof_stairs_block",explicitRoof?roofTile:roofStairs);
            roofSlab = explicitMaterial(p,"roof_slab_block",explicitRoof?roofTile:roofSlab);
            // Seat porch slabs and individual ridge caps on the course below.
            if (roofSlab.contains(Properties.SLAB_TYPE))
                roofSlab=roofSlab.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.BOTTOM);
        }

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
        if (plinthBody!=stone)
            for (int level=1;level<platformH;level++)
                ringRect(blocks,origin,entrance,0,0,outerW-1,outerD-1,level,plinthBody,plinthBody);
        if (plinthBase!=stone)
            ringRect(blocks,origin,entrance,0,0,outerW-1,outerD-1,0,plinthBase,plinthBase);
        ringRect(blocks,origin,entrance,0,0,outerW-1,outerD-1,platformH,coping,coping);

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

        boolean stairRails = p.boolVal("includeEntrance",true) && p.boolVal("includeEntranceSteps",true)
                && p.boolVal("includeStairRailings",false);
        boolean porchRails = subEaves && p.boolVal("includePorchRailings", false);
        if (porchRails) {
            boolean posts=p.boolVal("includePorchPosts",false);
            BlockState rail=explicitMaterial(p,"porch_rail_block",Blocks.DARK_OAK_FENCE.getDefaultState());
            boolean fence=rail.getBlock() instanceof net.minecraft.block.FenceBlock;
            if (!fence) rail=solidDetailMaterial(p,"porch_rail_block",rail);
            BlockState across=fence?rail.with(Properties.WEST,true).with(Properties.EAST,true):rail;
            BlockState along=fence?rail.with(Properties.NORTH,true).with(Properties.SOUTH,true):rail;
            BlockState post=posts?solidDetailMaterial(p,"porch_post_block",pillar):null;
            PorchRailLayout.emit(outerColumns,outerW,outerD,doorMin,doorMax,p.boolVal("includeEntrance",true),posts,
                    (x,z,horizontal,isPost)->{
                        put(blocks,placedOrigin,entrance,x,yCol0,z,isPost?post:(horizontal?across:along));
                        if (isPost) put(blocks,placedOrigin,entrance,x,yCol0+1,z,post);
                    });
        }
        int columnStart = blocks.size();
        for (int[] col : mainColumns) placeColumn(blocks, origin, entrance, col[0], yCol0, col[1], yCol1, pillar, trim);
        if (subEaves) {
            for (int[] col : outerColumns) placeColumn(blocks,origin,entrance,col[0],yCol0,col[1],yCol1-1,pillar,trim);
            addSubEavesBeams(blocks, origin, entrance, ox, oz, ox + w - 1, oz + d - 1, outerW - 1, outerD - 1, yCol1, trim);
        }

        int columnEnd = blocks.size();
        fillWallsBetweenColumns(blocks, origin, entrance, ox, oz, xAxis, zAxis, yCol0, yWallTop, wall);
        BlockState mullion=windows?solidDetailMaterial(p,"window_mullion_block",null):null;
        BlockState panel=windows?solidDetailMaterial(p,"window_panel_block",null):null;
        if (windows)
            addLatticeWindows(blocks, origin, entrance, ox, oz, xAxis, zAxis, yCol0, yWallTop,
                    trim, lattice, mullion, panel, p.boolVal("includeEntrance",true));
        if (p.boolVal("includeEntrance", true))
            carveMainEntrance(blocks, origin, entrance, ox, oz, xAxis, d, yCol0);
        // GEOMETRY: only infill spans receive colour. Keep all column seats in timber.
        BlockState beamPaint=paint!=null && beamPainting
                ? solidDetailMaterial(p,p.raw().containsKey("beam_paint_block") ? "beam_paint_block" : "paint_block",paint)
                : null;
        BlockState seat=trim;
        BlockState centre=beamPaint==null?trim:solidDetailMaterial(p,"beam_centre_block",beamPaint);
        BlockState shoulder=beamPaint==null?trim:solidDetailMaterial(p,"beam_shoulder_block",beamPaint);
        BlockState band=beamPaint==null?trim:solidDetailMaterial(p,"beam_band_block",beamPaint);
        int architraveStart = blocks.size();
        HallArchitrave.emit(xAxis,zAxis,(x,z,part,grain)->{
            BlockState state=switch (part) {
                case SEAT -> seat;
                case CENTRE -> centre;
                case SHOULDER -> shoulder;
                case BAND -> band;
            };
            var axis=switch(grain) {
                case ACROSS -> Direction.Axis.X;
                case DEPTH -> Direction.Axis.Z;
                case VERTICAL -> Direction.Axis.Y;
            };
            put(blocks,placedOrigin,entrance,ox+x,yCol1,oz+z,along(state,axis));
        });
        int architraveEnd = blocks.size();
        // Plan roof_type/roofType=none skips Chinese hall roof surfaces (capability-supported omit).
        // Keep timber frame, walls, and sub-eave colonnade — those are not removable roof tiles.
        String roofForm = omitRoof ? null
                : ChineseHallRoofGenerator.normalize(firstRoofForm(p));
        boolean wrapFascia = !omitRoof && roofOverhang>0
                && (doubleEave || "wu_dian".equals(roofForm) || "xie_shan".equals(roofForm));
        boolean facadeDetails = p.boolVal("includeFacadeDetails", true);
        // Leave the one-block projection's top course for rafters, independent of
        // the detail switches. Never lower the fascia into the three-cell doorway.
        int fasciaY=yWallTop-1;
        if (doubleEave && !omitRoof && roofOverhang==1 && fasciaY-1>=yCol0+3
                && fasciaY-1>=windowHead(yCol0,yWallTop)) fasciaY--;
        boolean doorway = p.boolVal("includeEntrance",true);
        BlockState transom = doorway && windows ? explicitMaterial(p,"transom_block",null) : null;
        boolean transomAtFascia = transom != null && yCol1 > platformH + HallEntranceLayout.TRANSOM_Y
                && fasciaY == platformH + HallEntranceLayout.TRANSOM_Y;
        if (facadeDetails) addFacadeDetails(blocks, origin, entrance, ox, oz, xAxis, zAxis,
                yCol0, yWallTop, fasciaY, wrapFascia, trim, solidDetailMaterial(p,"fascia_block",trim), windows, doorway, transomAtFascia);

        if (doorway) {
            BlockState threshold=solidDetailMaterial(p,"threshold_block",null);
            BlockState lintel=solidDetailMaterial(p,"door_lintel_block",null);
            boolean folded=facadeDetails && p.boolVal("includeFoldedScreens",false);
            BlockState skirt=folded?solidDetailMaterial(p,"door_panel_block",trim):null;
            BlockState screen=folded && windows?HallWindowGrid.alongWall(lattice,true):skirt;
            if (threshold!=null || lintel!=null || transom!=null || folded) {
                int wallZ=oz+d-1;
                HallEntranceLayout.emit(doorMin,doorMax,yCol1-platformH,windows,folded,
                        stairRails && !subEaves,(part,x,y,z)->{
                    BlockState state=switch (part) {
                        case THRESHOLD -> threshold;
                        case LINTEL -> lintel==null?null:along(lintel,Direction.Axis.X);
                        case TRANSOM -> transom==null?null:HallWindowGrid.alongWall(transom,true);
                        case PANEL -> skirt;
                        case LATTICE -> screen;
                    };
                    if (state!=null) put(blocks,placedOrigin,entrance,x,platformH+y,wallZ+z,state);
                });
            }
        }

        List<PlannedBlock> roofBlocks = new ArrayList<>();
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
        boolean raisedRidge=!omitRoof && p.boolVal("includeRaisedRidge",false);
        BlockState ridge=omitRoof ? null : solidDetailMaterial(p,"ridge_block",null);
        BlockState rafterMaterial=rafters ? solidDetailMaterial(p,"rafter_block",null) : null;
        BlockState beamSource=rafterMaterial==null ? pillar : rafterMaterial;
        BlockState beamFallback=rafterMaterial==null ? trim : rafterMaterial;
        BlockState tip=flying ? explicitMaterial(p,"flying_rafter_block",trimSlab(trim)) : null;
        if (tip!=null && tip.contains(Properties.SLAB_TYPE))
            tip=tip.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP);
        else if (flying && p.raw().containsKey("flying_rafter_block"))
            tip=requireSolidDetail("flying_rafter_block",tip);
        var roofDetails = new ArrayList<PlannedBlock>();
        int upperInset = 0;
        int upperBaseY = bodyTop;
        HallGeometryAudit.BearingRing bearingRing = null;
        int lowerCandidates=0, lowerLift=0, upperLift=0, blockedBySkirt=0;
        var tiers = doubleEave && !omitRoof ? new HallElevation.Tiers() : null;
        String roofProfile="";
        String coverageWarning="";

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
            // Even the minimum rise must cover a rising skirt, one transition and an upper slope.
            // Limit the requested corner lift to the remaining upper rise, never flatten the skirt.
            int upperMinimum=Math.min(roofRise-2,Math.max(2,roofCornerLift));
            int transition=roofOverhang>0 && roofRise-upperMinimum>=3 ? 2 : 1;
            int slopeBudget=roofRise-transition;
            int lowerSlope=Math.clamp(Math.round((float)slopeBudget*lowerRun/(lowerRun+upperRun)),
                    1,slopeBudget-upperMinimum);
            int upperRise=slopeBudget-lowerSlope;
            roofProfile="；下檐举高/水平进深="+lowerSlope+"/"+lowerRun+"，层间高差="+transition
                    +"格，上檐举高/水平进深="+upperRise+"/"+upperRun;
            lowerLift=Math.min(roofCornerLift,lowerSlope);
            upperLift=Math.min(roofCornerLift,upperRise);
            int skirtTop=bodyTop+lowerSlope;
            if (timberFrame) bearingRing = new HallGeometryAudit.BearingRing(upperInset,yCol1,skirtTop);
            upperBaseY=skirtTop+transition;
            ChineseHallRoofGenerator.skirt(roofBlocks,w,d,bodyTop,upperInset,lowerSlope,roofShape,roofTile,roofStairs,ridge);
            if (rafters || flying)
                sampleRafters(roofDetails,roofBlocks,w,d,0,true,rafters,tip,roofOverhang,beamSource,beamFallback);
            lowerCandidates=roofDetails.size();
            int skirtCells=roofBlocks.size();
            for (var tile : roofBlocks) tiers.lowerTile(tile.getPos(),tile.getTargetState());
            var upperRoof=new ArrayList<PlannedBlock>();
            ChineseHallRoofGenerator.hall(upperRoof,upperW,upperD,upperBaseY,roofForm,upperRise,
                    roofShape,roofTile,roofStairs,wall,gableTrim,boards,ridge);
            if (rafters || flying)
                sampleRafters(roofDetails,upperRoof,upperW,upperD,upperInset,canLift,rafters,tip,roofOverhang,beamSource,beamFallback);
            coverageWarning=checkRoofTier(roofBlocks,w,d,bodyTop,roofOverhang,false,upperInset,"下檐")
                    +checkRoofTier(upperRoof,upperW,upperD,upperBaseY,roofOverhang,"ying_shan".equals(roofForm),0,"上檐");
            var underside=new java.util.HashMap<BlockPos,Integer>();
            for(var cell:upperRoof) {
                var pos=cell.getPos().add(upperInset,0,upperInset);
                tiers.upperTile(pos,cell.getTargetState());
                roofBlocks.add(new PlannedBlock(pos,cell.getTargetState()));
                underside.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::min);
            }
            // Placement requires a vacant voxel, even when a slab leaves half a cell of air.
            if (roofDetails.size()>lowerCandidates) {
                var skirtPositions=new java.util.HashSet<BlockPos>();
                for (int i=0;i<skirtCells;i++) skirtPositions.add(roofBlocks.get(i).getPos());
                for (int i=lowerCandidates;i<roofDetails.size();i++)
                    if (skirtPositions.contains(roofDetails.get(i).getPos())) blockedBySkirt++;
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
                    roofBlocks, w, d, bodyTop, roofForm, roofRise, roofShape, roofTile, roofStairs, wall, gableTrim, boards,ridge);
            coverageWarning=checkRoofTier(roofBlocks,w,d,bodyTop,roofOverhang,"ying_shan".equals(roofForm),0,"单檐");
            if (rafters || flying)
                sampleRafters(roofDetails,roofBlocks,w,d,0,canLift,rafters,tip,roofOverhang,beamSource,beamFallback);
        }
        int rafterCandidates = roofDetails.size();
        var ends=caps || raisedRidge ? ChineseHallRoofGenerator.hallRidgeEnds(
                roofForm,w-2*upperInset,d-2*upperInset,roofOverhang,bodyTop+roofRise+1) : List.<BlockPos>of();
        if (raisedRidge && !ends.isEmpty()) {
            BlockState course=explicitMaterial(p,"ridge_slab_block",roofSlab);
            if (!course.contains(Properties.SLAB_TYPE))
                throw new IllegalArgumentException("E_MATERIAL_INVALID: 加高正脊需要指定半砖 ridge_slab_block");
            course=course.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.BOTTOM);
            for (var pos:ChineseHallRoofGenerator.hallRidgeCourse(ends,caps))
                roofDetails.add(new PlannedBlock(pos.add(upperInset,0,upperInset),course));
        }
        int capStart=roofDetails.size();
        if (caps) {
            BlockState endState=raisedRidge && roofSlab.contains(Properties.SLAB_TYPE)
                    ? roofSlab.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.DOUBLE) : roofSlab;
            for (var end:ends) roofDetails.add(new PlannedBlock(end.add(upperInset,0,upperInset),endState));
        }
        Map<BlockPos, Integer> roofBottom = new java.util.HashMap<>();
        int frontProjection=0,sideProjection=0;
        for (PlannedBlock roofBlock : roofBlocks) {
            BlockPos pos = roofBlock.getPos();
            frontProjection=Math.max(frontProjection,HallElevation.projection(pos.getZ(),d,subDepth));
            sideProjection=Math.max(sideProjection,HallElevation.projection(pos.getX(),w,subDepth));
            roofBottom.merge(new BlockPos(ox+pos.getX(),0,oz+pos.getZ()),pos.getY(),Math::min);
        }
        if (subEaves && !omitRoof) for (int x=0;x<outerW;x++) for (int z=0;z<outerD;z++)
            if (x<ox||x>=ox+w||z<oz||z>=oz+d)
                roofBottom.merge(new BlockPos(x,0,z),bodyTop,Math::min);
        boolean crossArms=p.boolVal("includeCrossArms",false);
        int crossArmPairs=0;
        int bracketStart=blocks.size();
        int frontArm=0,sideArm=0;
        if (bracketsEnabled) {
            int reach = subEaves ? Math.min(roofOverhang, subDepth-1) : roofOverhang;
            addPuzuoAtColumns(blocks, origin, entrance, ox, oz, ox+w-1, oz+d-1,
                    mainColumns, yCol1, roofBottom, trim, bracket, paint);
            if (reach>0) {
                for (Direction side : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST)) {
                    boolean front = side.getAxis()==Direction.Axis.Z;
                    int[] axis = front ? xAxis : zAxis;
                    int x = side==Direction.EAST ? ox+w-1 : ox;
                    int z = side==Direction.SOUTH ? oz+d-1 : oz;
                    crossArmPairs+=addBayArms(blocks, origin, entrance, x, z, axis, side, reach, yCol1,
                            roofBottom, trim, bracket, paint,crossArms);
                }
                if (canLift) addCornerArms(blocks,origin,entrance,ox,oz,w,d,reach,yCol1,roofBottom,trim,paint);
            }
            if (subEaves) {
                addPuzuoAtColumns(blocks, origin, entrance, 0, 0, outerW-1, outerD-1,
                        outerColumns, yCol1, roofBottom, trim, bracket, paint);
                // GEOMETRY: the entrance may move porch posts independently of the main grid.
                int outerReach=roofOverhang-subDepth;
                if (outerReach>0) {
                    for (Direction side : List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
                        boolean across=side.getAxis()==Direction.Axis.Z;
                        int x=side==Direction.EAST ? outerW-1 : 0;
                        int z=side==Direction.SOUTH ? outerD-1 : 0;
                        int[] axis=HallBracketLayout.porchAxis(outerColumns,across,across?z:x);
                        crossArmPairs+=addBayArms(blocks,origin,entrance,x,z,axis,side,outerReach,yCol1,
                                roofBottom,trim,bracket,paint,crossArms);
                    }
                    if (canLift) addCornerArms(blocks,origin,entrance,0,0,outerW,outerD,
                            outerReach,yCol1,roofBottom,trim,paint);
                }
            }
        }
        // Only the bracket pass contributes to this measurement. Undo the plan
        // rotation so the axes still refer to the facade and gable respectively.
        Direction inverse=entrance!=null && entrance.getAxis()==Direction.Axis.X ? entrance.getOpposite() : entrance;
        for (int i=bracketStart;i<blocks.size();i++) {
            var local=rotate(blocks.get(i).getPos(),origin,inverse);
            frontArm=Math.max(frontArm,HallElevation.projection(local.getZ()-origin.getZ(),outerD,0));
            sideArm=Math.max(sideArm,HallElevation.projection(local.getX()-origin.getX(),outerW,0));
        }
        int roofStart=blocks.size();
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

        var roofCells=HallGeometryAudit.roofCells(blocks.subList(roofStart,blocks.size()),origin);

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
        int frameStart = blocks.size();
        if (timberFrame) addInteriorFrame(blocks, origin, entrance, ox, oz, w, d, xAxis, zAxis,
                frameBase, frameLevels, pillar, trim, upperInset, roofBottom);

        // Keep only structural writes. A later preview shift changes the origin, not these offsets.
        var frameCells = new java.util.LinkedHashMap<BlockPos,BlockState>();
        recordFrameCells(frameCells,blocks.subList(columnStart,columnEnd),origin,roofCells,columnTops,yCol0);
        recordFrameCells(frameCells,blocks.subList(architraveStart,architraveEnd),origin,roofCells,columnTops,yCol0);
        recordFrameCells(frameCells,blocks.subList(bracketStart,roofStart),origin,roofCells,columnTops,yCol0);
        recordFrameCells(frameCells,blocks.subList(frameStart,blocks.size()),origin,roofCells,columnTops,yCol0);

        boolean caisson=p.boolVal("includeCaisson",false);
        boolean ceiling=!omitRoof && p.boolVal("includeCeiling",caisson);
        if (caisson && !ceiling) throw new IllegalArgumentException("藻井需要屋顶和天花，请检查显式关闭项。");
        BlockState rim=caisson ? solidDetailMaterial(p,"caisson_block",trim) : null;
        BlockState panels=ceiling ? solidDetailMaterial(p,"ceiling_block",trim) : null;
        BlockState aisle=p.boolVal("includeEntrance",true) ? solidDetailMaterial(p,"aisle_block",null) : null;
        int ceilingY=HallInteriorLayout.ceilingLevel(platformH,frameBase);
        if (ceiling || aisle!=null) {
            var occupiedAtCeiling=new java.util.HashSet<BlockPos>();
            if (ceiling) for (var cell:blocks) {
                var pos=cell.getPos();
                int dy=pos.getY()-origin.getY()-ceilingY;
                if (dy!=0 && !(caisson && dy==1)) continue;
                if (cell.getTargetState().isAir()) occupiedAtCeiling.remove(pos);
                else occupiedAtCeiling.add(pos);
            }
            var well=caisson ? HallInteriorLayout.caisson(doorMin,doorMax,oz,d,ceilingY,bodyTop,
                    (x,y,z)->occupiedAtCeiling.contains(rotate(placedOrigin.add(x,y,z),placedOrigin,entrance))) : null;
            HallInteriorLayout.emit(ox,oz,w,d,doorMin,doorMax,platformH,frameBase,
                    aisle==null?null:(x,y,z)->put(blocks,placedOrigin,entrance,x,y,z,aisle),
                    !ceiling?null:(x,y,z)->{
                        var pos=rotate(placedOrigin.add(x,y,z),placedOrigin,entrance);
                        if (occupiedAtCeiling.contains(pos)) return;
                        if (well!=null && well.contains(x,z)) {
                            // Extend the cap over the rim so its perimeter has face support.
                            put(blocks,placedOrigin,entrance,x,y+1,z,panels);
                            if (well.rim(x,z)) put(blocks,placedOrigin,entrance,x,y,z,rim);
                        } else put(blocks,placedOrigin,entrance,x,y,z,panels);
                    });
        }

        // Decorative boards never alter the bearing surface or displace a bracket cap.
        int placedRafters=0, placedLower=0, placedCaps=0, placedCourse=0;
        if (boards!=null || !roofDetails.isEmpty()) {
            var occupied = new java.util.HashSet<BlockPos>();
            // Respect the final write, including openings carved after a solid fill.
            for (PlannedBlock cell:blocks) {
                if (cell.getTargetState().isAir()) occupied.remove(cell.getPos());
                else occupied.add(cell.getPos());
            }
            if (boards!=null) {
                var visible = new java.util.LinkedHashSet<BlockPos>();
                for (BlockPos local:boards) {
                    BlockPos pos = local.add(ox+upperInset,0,oz+upperInset);
                    if (occupied.add(rotate(origin.add(pos),origin,entrance))) visible.add(pos);
                }
                for (var pos : visible) {
                    var axis = visible.contains(pos.up()) ? Direction.Axis.Y : Direction.Axis.Z;
                    put(blocks,origin,entrance,pos.getX(),pos.getY(),pos.getZ(),along(trim,axis));
                }
            }
            for (int i=0;i<roofDetails.size();i++) {
                PlannedBlock detail=roofDetails.get(i);
                BlockPos pos = detail.getPos().add(ox,0,oz);
                BlockPos worldPos = rotate(origin.add(pos),origin,entrance);
                boolean aboveRoof = i>=rafterCandidates;
                if (occupied.contains(aboveRoof ? worldPos.down() : worldPos.up()) && occupied.add(worldPos)) {
                    put(blocks,origin,entrance,pos.getX(),pos.getY(),pos.getZ(),detail.getTargetState());
                    if (i>=capStart) placedCaps++;
                    else if (aboveRoof) placedCourse++;
                    else {
                        placedRafters++;
                        if (i<lowerCandidates) placedLower++;
                        else if (tiers!=null) tiers.placedRafter(detail.getPos(),detail.getTargetState());
                    }
                }
            }
        }

        if (p.boolVal("includeEntrance", true) && p.boolVal("includeEntranceSteps", true))
            addTerraceSteps(blocks, origin, entrance, doorMin, doorMax, outerD, platformH, clearMargin, stone, p, stairRails);

        String ref = p.strVal("reference_landmark", "");
        String roofSummary=omitRoof ? "屋顶禁用" : String.format(
                "屋顶%s，升高%d格，出檐%d格，曲率%d，翘角%d格；重檐%s，副檐%s",
                roofForm,roofRise,roofOverhang,roofCurve,roofCornerLift,doubleEave,subEaves);
        String desc = String.format(
                "木构大殿 tailiang_timber_hall（主体%d×%d格，外台基%d×%d格；开间%d×%d，堂高%d格，台基高%d格，入口%s，锚点%s；"
                        +"%s，内柱%s，梁架%d层，斗拱%s，彩画%s；"
                        +"墙=%s，柱=%s，地面=%s，台基=%s，梁枋=%s，屋面=%s，坡面=%s，副檐材=%s，窗=%s，斗拱材=%s，斗拱彩画材=%s；参考=%s）",
                w,d,outerW,outerD,baysX,baysZ,bodyH,platformH,entrance.name(),
                "corner".equalsIgnoreCase(p.strVal("anchorMode","center"))?"corner":"center",
                roofSummary,interiorColumns,timberFrame?frameLevels:0,bracketsEnabled,
                paint!=null&&bracketsEnabled,
                materialId(wall),materialId(pillar),materialId(floor),materialId(stone),materialId(trim),
                omitRoof?"禁用":materialId(roofTile),omitRoof?"禁用":materialId(roofStairs),omitRoof?"禁用":materialId(roofSlab),windows?materialId(lattice):"禁用",!bracketsEnabled?"禁用":materialId(bracket),
                paint==null||!bracketsEnabled?"禁用":materialId(paint),ref.isBlank()?"-":ref
        );
        desc+=frameNote;
        if (!fullCell(wall)) desc+="；墙材"+materialId(wall)+"未填满整格，请核对墙面与山墙封闭效果";
        // Report the executed grid without treating aesthetic proportions as build errors.
        int widestBay=0;
        for (int i=1;i<xAxis.length;i++) widestBay=Math.max(widestBay,xAxis[i]-xAxis[i-1]);
        int shaft=yCol1-yCol0;
        desc+="；台基/梁下柱身/最大开间="+platformH+"/"+shaft+"/"+widestBay;
        if (!omitRoof) {
            desc+="；设计参数（格）台基:屋身:屋顶举高="+platformH+":"+bodyH+":"+roofRise;
            desc+=doubleEave?roofProfile:"；屋面举高/水平进深="+roofRise+"/"+roofRun;
            if (roofRise>platformH+bodyH) desc+="；屋顶举高超过台基与屋身之和，请核对立面比例";
        }
        if(doubleEave && !omitRoof) desc+="；上檐承托圈内收"+upperInset+"格，檐口高差"+(upperBaseY-bodyTop)+"格";
        if (!omitRoof && doubleEave && canLift && roofCornerLift>bodyTop+roofRise-upperBaseY)
            desc += "；上檐起翘受层高限制，实际为" + (bodyTop+roofRise-upperBaseY) + "格";
        desc += "；立面窗框/檐枋细化=" + facadeDetails;
        desc += "；面阔柱轴=" + java.util.Arrays.toString(xAxis) + "，副阶栏杆=" + porchRails + "，山面收边=" + (gableTrim!=null);
        if (rafters || flying) desc += "；椽子及飞椽实际新增" + placedRafters + "格（候选" + rafterCandidates + "格）";
        if (doubleEave && !omitRoof) {
            if (canLift) desc+="；下檐实际起翘"+lowerLift+"格，上檐实际起翘"+upperLift+"格";
            desc+=tiers.summary();
            if (rafters || flying) {
                int placedUpper=placedRafters-placedLower;
                int upperCandidates=rafterCandidates-lowerCandidates;
                desc+="；椽子及飞椽下檐落位"+placedLower+"/"+lowerCandidates+"格，上檐落位"+placedUpper+"/"+upperCandidates+"格";
                if (blockedBySkirt>0)
                    desc+="；上檐椽位受限，下层瓦面占用"+blockedBySkirt+"格，可增加总举高";
            }
        }
        if (crossArms) desc+=crossArmPairs>0 ? "；二跳横拱"+crossArmPairs+"对"
                : "；未生成横拱，请检查斗拱开关、二跳出檐及两侧支承间距";
        if (beamPaint!=null) {
            desc+="；额枋彩画="+materialId(beamPaint);
            if (p.raw().containsKey("beam_shoulder_block") || p.raw().containsKey("beam_band_block"))
                desc+="（按柱间净宽分段，少于5格省略找头，少于3格仅留枋心）";
        }
        if (ceiling) desc+="；天花底距台面"+(ceilingY-platformH-1)+"格，保留原梁柱";
        if (caisson) desc+="；明间中央藻井上凹1格";
        if (aisle!=null) desc+="；明间铺地宽"+(doorMax-doorMin+1)+"格";
        if (stairRails) desc+="；踏道净宽"+(doorMax-doorMin+1)+"格，两侧栏板各占1格";
        if (raisedRidge) desc+=ends.isEmpty() ? "；单峰屋顶无水平正脊" : "；加高正脊实际新增"+placedCourse+"格";
        if (caps) desc += "；正脊端饰实际新增" + placedCaps + "格";
        // Preserve the delivered finish at shared joints, including rotated timber grain.
        // Deliberate cuts in the original generation must never become repair targets.
        for (var cell : blocks) {
            var offset = cell.getPos().subtract(origin);
            if (frameCells.containsKey(offset)) frameCells.put(offset, cell.getTargetState());
        }
        frameCells.values().removeIf(BlockState::isAir);
        var columnSeats = new ArrayList<BlockPos>();
        if (!doubleEave && bracketsEnabled) {
            for (var columns : subEaves ? List.of(mainColumns,outerColumns) : List.of(mainColumns)) {
                for (var col : columns) {
                    columnSeats.add(rotate(origin.add(col[0],yCol1,col[1]),origin,entrance).subtract(origin));
                }
            }
        }
        var singleEave = !omitRoof && !doubleEave && (timberFrame || bracketsEnabled)
                ? new HallGeometryAudit.SingleEave(yCol1, timberFrame ? Math.max(1,frameRetreat(d,frameLevels,0)) : 0,
                        List.copyOf(columnSeats), bracketsEnabled && canLift ? Math.max(0,roofOverhang-subDepth) : 0)
                : null;
        var auditLayout=new HallGeometryAudit.Layout(origin,entrance,subDepth,
                platformH,xAxis,zAxis,p.boolVal("includeEntrance",true),p.boolVal("includeEntranceSteps",true),stairRails,columnTops,
                windows?lattice:null,mullion,windowHead(yCol0,yWallTop)-yCol0-2,
                omitRoof ? -1 : bodyTop+roofRise+(placedCaps+placedCourse>0?1:0),roofCells,java.util.Collections.unmodifiableMap(frameCells),bearingRing,singleEave);
        var audit=HallGeometryAudit.inspect(blocks,auditLayout);
        HallGeometryAudit.attach(blocks,auditLayout,roofOverhang);
        // NONBINDING_HINT: measure the finished silhouette without altering authored dimensions.
        desc+="；成品总高（台基底起）"+HallElevation.blocks(audit.heightHalves())+"格";
        if (!omitRoof) {
            var elevation=HallElevation.profile(platformH,bodyTop,audit.heightHalves());
            int roofHeight=elevation.roof();
            if (tiers!=null) desc+=tiers.heightSplit(bodyTop,upperBaseY,audit.heightHalves());
            desc+="；成品分段（格）台基含铺地:地面至檐口:屋顶含脊饰="+elevation.split();
            desc+="；檐口基准至最高点"+HallElevation.blocks(roofHeight)+"格（含瓦及脊饰）";
            desc+="；屋面挑出最外柱线（前后/两侧）="+frontProjection+"/"+sideProjection+"格";
            if (bracketsEnabled)
                desc+="；斗拱最大挑出最外柱线（前后/两侧）="+frontArm+"/"+sideArm+"格";
            if (roofRise<=bodyTop && roofHeight>2*bodyTop)
                desc+="；计入瓦及脊饰后屋顶高度超过台基与屋身之和，请核对立面比例";
        }
        desc+=coverageWarning+audit.summary();
        for (var issue:audit.issues())
            com.formacraft.FormacraftMod.LOGGER.warn("[ChineseHall] {} {} count={} positions={}",
                    issue.code(),issue.message(),issue.affectedCount(),issue.positions());
        com.formacraft.FormacraftMod.LOGGER.info("[ChineseHall] {}",desc);
        return new AuditedHall(new GeneratedStructure(null,anchor,desc,blocks),audit);
    }

    private static String checkRoofTier(List<PlannedBlock> cells,int width,int depth,int baseY,
                                        int overhang,boolean flushGable,int inset,String tier) {
        var coverage=new HallRoofCoverage(width,depth,overhang,flushGable,inset);
        for(var cell:cells) {
            var pos=cell.getPos();
            coverage.write(pos.getX(),pos.getY()-baseY,pos.getZ(),!cell.getTargetState().isAir());
        }
        return coverage.inspect().warning(tier);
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
        var across=along(beam,Direction.Axis.X);
        var depth=along(beam,Direction.Axis.Z);
        ringRect(blocks,origin,entrance,ix0-1,iz0-1,ix1+1,iz1+1,y,across,depth);
        ringRect(blocks,origin,entrance,0,0,ox1,oz1,y,across,depth);
    }

    private static void ringRect(List<PlannedBlock> blocks,BlockPos origin,Direction entrance,
                                 int x0,int z0,int x1,int z1,int y,BlockState across,BlockState depth) {
        for(int x=x0;x<=x1;x++) {
            put(blocks,origin,entrance,x,y,z0,across);
            put(blocks,origin,entrance,x,y,z1,across);
        }
        for(int z=z0+1;z<z1;z++) {
            put(blocks,origin,entrance,x0,y,z,depth);
            put(blocks,origin,entrance,x1,y,z,depth);
        }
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
        return along(timber.contains(Properties.AXIS)?timber:fallback,axis);
    }

    // Set local grain before put() rotates both the cell and its state.
    private static BlockState along(BlockState state,Direction.Axis axis) {
        return state.contains(Properties.AXIS)?state.with(Properties.AXIS,axis):state;
    }

    private static void recordFrameCells(Map<BlockPos,BlockState> target, List<PlannedBlock> writes,
                                         BlockPos origin, Map<BlockPos,BlockState> roof,
                                         Map<BlockPos,Integer> columns, int footY) {
        for (var cell : writes) {
            BlockPos offset = cell.getPos().subtract(origin);
            if (roof.containsKey(offset)) continue;
            // The column audit already owns the shared capital, including its repair.
            var foot = cell.getPos().down(offset.getY() - footY);
            if (columns.getOrDefault(foot, -1) >= offset.getY()) continue;
            if (cell.getTargetState().isAir()) target.remove(offset);
            else target.put(offset, cell.getTargetState());
        }
    }

    private static int frameRetreat(int depth, int levels, int upperInset) {
        int retreat = Math.min((depth-3)/2,2*(levels-1));
        return upperInset > 0 ? Math.min(retreat,upperInset) : retreat;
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
        int retreat=frameRetreat(d,levels,upperInset);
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
        boolean leftBearing=false, rightBearing=false;
        for(int xi=1;xi<xs.length-1;xi++) {
            int x=xs[xi];
            if(x<upperInset || x>=w-upperInset) continue;
            if (x<w/2) leftBearing=true;
            if (x>w/2) rightBearing=true;
            for(int z:seats)
                addBracketPost(blocks,origin,entrance,x0+x,z0+z,baseY+levels,roofBottom,post,null);
        }
        // A centre post alone cannot brace either half of the upper ring. Keep
        // authored frames and bridge only when one or both sides lack a seat.
        if(upperInset>0 && (!leftBearing || !rightBearing)) {
            for(int z:seats) {
                if(levels==1 || retreat!=seat) {
                    for(int x=1;x<w-1;x++)
                        put(blocks,origin,entrance,x0+x,baseY+levels-1,z0+z,purlin);
                }
                if (!leftBearing)
                    addBracketPost(blocks,origin,entrance,x0+upperInset,z0+z,baseY+levels,roofBottom,post,null);
                if (!rightBearing)
                    addBracketPost(blocks,origin,entrance,x0+w-1-upperInset,z0+z,baseY+levels,roofBottom,post,null);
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
                                      BlockState tip,int e,BlockState pillar,BlockState trim) {
        Map<BlockPos,Integer> bottom = new java.util.HashMap<>();
        for (var cell:roof) {
            BlockPos pos = cell.getPos();
            bottom.merge(new BlockPos(pos.getX(),0,pos.getZ()),pos.getY(),Math::min);
        }
        for (Direction side:List.of(Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST)) {
            boolean front = side.getAxis()==Direction.Axis.Z;
            if (!front && !hip) continue;
            int length = front ? width : depth;
            BlockState beam = timberAxis(pillar,side.getAxis(),trim);
            for (int a=length/2%2;a<length;a+=2) for (int k=1;k<=e;k++) {
                boolean outer = k==e && tip!=null;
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
                                         int x0, int z0, int[] xs, int[] zs, int y0, int yTop, int fasciaY, boolean wrapFascia,
                                         BlockState trim, BlockState fascia, boolean windows, boolean doorway,
                                         boolean transomAtFascia) {
        BlockState moulding = trimSlab(trim);
        BlockState sill = moulding.contains(Properties.SLAB_TYPE)
                ? moulding.with(Properties.SLAB_TYPE, net.minecraft.block.enums.SlabType.TOP) : moulding;
        int x1 = x0 + xs[xs.length - 1], z1 = z0 + zs[zs.length - 1];
        // Turn the front and rear boards into the side boards. Bracket arms are seated later.
        int entry = (xs.length - 1) / 2;
        int turn = wrapFascia ? 1 : 0;
        for (int x = x0-turn; x <= x1+turn; x++) {
            put(blocks, origin, entrance, x, fasciaY, z0 - 1, along(fascia,Direction.Axis.X));
            // The short double eave can lower the front board into the transom sightline.
            // Keep both jambs, the lintel below and the structural beam above.
            if (!transomAtFascia || x <= x0+xs[entry] || x >= x0+xs[entry+1])
                put(blocks, origin, entrance, x, fasciaY, z1 + 1, along(fascia,Direction.Axis.X));
        }
        for (int z = z0; z <= z1; z++) {
            put(blocks, origin, entrance, x0 - 1, fasciaY, z, along(fascia,Direction.Axis.Z));
            put(blocks, origin, entrance, x1 + 1, fasciaY, z, along(fascia,Direction.Axis.Z));
        }
        int bottom = y0 + 1, top = windowHead(y0,yTop);
        // The continuous eave beam doubles as the header in a low hall.
        boolean separateHeader = top < fasciaY;
        if (doorway && y0+3 < fasciaY)
            for (int x=x0+xs[entry]+1;x<x0+xs[entry+1];x++)
                put(blocks, origin, entrance, x, y0+3, z1 + 1, along(moulding,Direction.Axis.X));
        if (!windows) return;
        for (int i = 0; i < xs.length - 1; i++) {
            for (int x = x0 + xs[i] + 1; x < x0 + xs[i + 1]; x++) {
                put(blocks, origin, entrance, x, bottom, z0 - 1, along(sill,Direction.Axis.X));
                if (separateHeader) put(blocks, origin, entrance, x, top, z0 - 1, along(moulding,Direction.Axis.X));
                // The entrance bay gets a lintel, never a sill across the walking path.
                if (doorway && i == entry) continue;
                put(blocks, origin, entrance, x, bottom, z1 + 1, along(sill,Direction.Axis.X));
                if (separateHeader) put(blocks, origin, entrance, x, top, z1 + 1, along(moulding,Direction.Axis.X));
            }
        }
        for (int i = 0; i < zs.length - 1; i++) {
            for (int z = z0 + zs[i] + 1; z < z0 + zs[i + 1]; z++) {
                for (int x : new int[]{x0 - 1, x1 + 1}) {
                    put(blocks, origin, entrance, x, bottom, z, along(sill,Direction.Axis.Z));
                    if (separateHeader) put(blocks, origin, entrance, x, top, z, along(moulding,Direction.Axis.Z));
                }
            }
        }
    }

    // Keep a solid sill course and scale the lattice from one to three rows.
    private static int windowHead(int y0,int yTop) {
        return Math.min(yTop-1,y0+2+(yTop-y0+1)/4);
    }

    private static void addLatticeWindows(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                          int x0, int z0, int[] xs, int[] zs, int y0, int yTop,
                                          BlockState frame, BlockState infill, BlockState mullion, BlockState panel, boolean doorway) {
        var divX=HallWindowGrid.divisions(xs);
        var divZ=HallWindowGrid.divisions(zs);
        int bottom=y0+1, top=windowHead(y0,yTop);
        BlockState across=HallWindowGrid.alongWall(infill,true), along=HallWindowGrid.alongWall(infill,false);
        BlockState frontFrame=along(frame,Direction.Axis.X), sideFrame=along(frame,Direction.Axis.Z);
        int entry=doorway ? (xs.length-1)/2 : -1;
        for (int i=0;i<xs.length-1;i++) {
            int start=xs[i]+1, end=xs[i+1]-1;
            for(int x=start;x<=end;x++) for(int y=panel==null?bottom:y0;y<=top;y++) {
                BlockState state=y==y0 ? panel : y==bottom || y==top ? frontFrame :
                        mullion!=null && divX[x] ? mullion : across;
                put(blocks,origin,entrance,x0+x,y,z0,state);
                if(i!=entry) put(blocks,origin,entrance,x0+x,y,z0+zs[zs.length-1],state);
                else if(y==y0+3) put(blocks,origin,entrance,x0+x,y,z0+zs[zs.length-1],frontFrame);
            }
        }
        for (int i=0;i<zs.length-1;i++) {
            int start=zs[i]+1,end=zs[i+1]-1;
            for(int z=start;z<=end;z++) for(int y=panel==null?bottom:y0;y<=top;y++) {
                BlockState state=y==y0 ? panel : y==bottom || y==top ? sideFrame :
                        mullion!=null && divZ[z] ? mullion : along;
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
            // Alternating diagonal seats and paired shoulders make a face-connected
            // path. Limit each step by both neighbours, even on a low, curved skirt.
            int[] caps=new int[2*reach-1];
            for (int i=0;i<caps.length;i++) {
                int k=1+i/2, j=1+(i+1)/2;
                int first=roofBottom.getOrDefault(new BlockPos(x+k*sx,0,z+j*sz),y);
                int second=roofBottom.getOrDefault(new BlockPos(x+j*sx,0,z+k*sz),y);
                caps[i]=Math.min(first,second)-1;
            }
            for (int i=0;i<caps.length;i++) {
                int k=1+i/2, j=1+(i+1)/2;
                int base=Math.min(y+i/2,caps[i]);
                if (i>0) base=Math.min(base,caps[i-1]);
                if (i+1<caps.length) base=Math.min(base,caps[i+1]);
                if (base<y) break;
                addBracketPost(blocks,origin,entrance,x+k*sx,z+j*sz,base,roofBottom,timber,paint);
                if (k!=j) addBracketPost(blocks,origin,entrance,x+j*sx,z+k*sz,base,roofBottom,timber,paint);
            }
        }
    }

    private static int addBayArms(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                   int x, int z, int[] axis, Direction side, int reach, int y,
                                   Map<BlockPos,Integer> roofBottom, BlockState timber, BlockState gong, BlockState paint,
                                   boolean crossArms) {
        boolean front = side.getAxis()==Direction.Axis.Z;
        var centres=crossArms && reach>=2 ? HallBracketLayout.crossArmCentres(axis) : java.util.Set.<Integer>of();
        int pairs=0;
        for (int i=0;i<axis.length;i++) {
            int span = i+1<axis.length ? axis[i+1]-axis[i] : 0;
            // Column heads already carry the first step.
            for (int local:HallBracketLayout.bayArmOffsets(span)) {
                int offset=axis[i]+local;
                boolean infill = local!=0;
                for (int k=infill?1:2;k<=reach;k++) {
                    int ax=x+(front?offset:0)+k*side.getOffsetX();
                    int az=z+(front?0:offset)+k*side.getOffsetZ();
                    Integer bottom=roofBottom.get(new BlockPos(ax,0,az));
                    if (bottom==null || bottom<=y) break;
                    if (k==1) put(blocks,origin,entrance,ax,y,az,withFacing(gong,side));
                    addBracketPost(blocks,origin,entrance,ax,az,k==1?y+1:y,roofBottom,timber,paint);
                    if (k==2 && centres.contains(offset)) {
                        int dx=front?1:0, dz=front?0:1;
                        if (roofBottom.getOrDefault(new BlockPos(ax-dx,0,az-dz),y)<=y
                                || roofBottom.getOrDefault(new BlockPos(ax+dx,0,az+dz),y)<=y) continue;
                        var cross=timberAxis(timber,front?Direction.Axis.X:Direction.Axis.Z,timber);
                        put(blocks,origin,entrance,ax-dx,y,az-dz,cross);
                        put(blocks,origin,entrance,ax+dx,y,az+dz,cross);
                        pairs++;
                    }
                }
            }
        }
        return pairs;
    }

    private static void addBracketPost(List<PlannedBlock> blocks,BlockPos origin,Direction entrance,
                                       int x,int z,int y,Map<BlockPos,Integer> roofBottom,
                                       BlockState timber,BlockState paint) {
        Integer bottom=roofBottom.get(new BlockPos(x,0,z));
        if(bottom==null) return;
        for(int level=y;level<bottom;level++)
            put(blocks,origin,entrance,x,level,z,paint!=null&&level==bottom-1?paint:timber);
    }

    private static BlockState solidDetailMaterial(TypologyParams p,String key,BlockState fallback) {
        if (!p.raw().containsKey(key)) return fallback;
        return requireSolidDetail(key,explicitMaterial(p,key,fallback));
    }

    static boolean fullCell(BlockState state) {
        return state.getFluidState().isEmpty() && net.minecraft.block.Block.isShapeFullCube(
                state.getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN));
    }

    private static BlockState structuralMaterial(TypologyParams p,String key,BlockState fallback) {
        return requireSolidDetail(key,explicitMaterial(p,key,fallback));
    }

    private static BlockState requireSolidDetail(String key,BlockState state) {
        if (!fullCell(state))
            throw new IllegalArgumentException("E_MATERIAL_INVALID: "+key+"="+materialId(state)+" 需要完整碰撞体方块");
        return state;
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
                                        int doorMin, int doorMax, int outerDepth, int platformH, int clearMargin, BlockState stone, TypologyParams p, boolean stairRails) {
        BlockState tread=explicitMaterial(p,"stair_block",foundationStair(stone));
        if (!(tread.getBlock() instanceof net.minecraft.block.StairsBlock))
            throw new IllegalArgumentException("E_MATERIAL_INVALID: stair_block 需要楼梯方块");
        BlockState stair = withFacing(tread, Direction.NORTH);
        BlockState side=solidDetailMaterial(p,"stair_side_block",stone);
        // Use solid stepped panels so adjacent tiers share a face even on a one-block rise.
        BlockState rail=stairRails ? solidDetailMaterial(p,"stair_rail_block",side) : null;
        BlockState post=stairRails ? solidDetailMaterial(p,"stair_post_block",rail) : null;
        // The floor occupies platformH itself. The last tread must start at local y=0.
        for (int tier=0;tier<=platformH;tier++) {
            int z=outerDepth+tier, y=platformH-tier;
            if (stairRails) {
                boolean end=tier==0 || tier==platformH;
                for (int x:new int[]{doorMin-1,doorMax+1}) {
                    for (int below=0;below<y;below++) put(blocks,origin,entrance,x,below,z,side);
                    for (int level=y;level<=y+1;level++)
                        put(blocks,origin,entrance,x,level,z,end?post:rail);
                    if (end) put(blocks,origin,entrance,x,y+2,z,post);
                }
            }
            for (int x=doorMin;x<=doorMax;x++) {
                for (int below=0;below<y;below++)
                    put(blocks, origin, entrance, x, below, z, x==doorMin || x==doorMax ? side : stone);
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
