package com.formacraft.common.generation.component.impl;

import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.ComponentFootprintMask;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.ResolvedFootprint;
import com.formacraft.common.generation.component.util.StyleRoofGeometry;
import com.formacraft.common.generation.component.util.RoofTypeCatalog;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.generation.component.util.RoofPitchGeometry;
import com.formacraft.common.generation.component.util.ComponentRoofSpecialtyDecorator;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.palette.component.Palette;
import com.formacraft.common.palette.component.PaletteLibrary;
import com.formacraft.common.palette.dynamic.DynamicPaletteResolver;
import com.formacraft.common.semantic.SemanticPart;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RoofGenerator（屋顶生成器）
 * <p>
 * 生成屋顶结构（斜屋顶、平屋顶等）
 */
public class RoofGenerator implements ComponentGenerator {

    private enum DomeProfile { LEGACY, HEMISPHERE, POINTED }

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        if(semantic==null||semantic.source()==null||com.formacraft.common.style.ExplicitDesignPolicy.roofDisabled(semantic.source()))return List.of();
        try(var profile=StyleRoofGeometry.openProfile(semantic)) {return generateResolved(semantic);}
    }
    private List<BlockPatch> generateResolved(SemanticComponent semantic) {
        if (com.formacraft.common.style.ExplicitDesignPolicy.roofDisabled(semantic.source())) return List.of();
        List<BlockPatch> out = new ArrayList<>();

        Component c = semantic.source();
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveLegacyCornerOrigin(c);
        Map<String, Object> params = com.formacraft.common.generation.component.util.RoofGeometryContract
                .effectiveParameters(c.params(), c.features());
        semantic = semantic.withMergedParams(params);
        c = semantic.source();

        int coreWidth = Math.max(1, d.width());
        int coreDepth = Math.max(1, d.depth());
        ComponentFootprintMask footprint = ComponentFootprintMask.from(semantic, params, coreWidth, coreDepth);
        // A rectangular upturned-eave roof (HIP/PYRAMID + corner_lift) sitting on a circular host
        // drum keeps a rectangular roof domain unless the roof itself explicitly authored shape=circle.
        if (Boolean.TRUE.equals(params.get("circular_host_rectangular_eave"))
                && com.formacraft.common.generation.component.util.RoofCornerLift.parse(params).isActive()
                && !footprint.isFullyRectangular()) {
            footprint = ComponentFootprintMask.from(null, java.util.Map.of("shape", "rectangle"), coreWidth, coreDepth);
        }

        int width = coreWidth;
        int depth = coreDepth;
        int height;

        String styleProfile = getStyleProfile(semantic);
        Palette palette = PaletteLibrary.forStyle(styleProfile);

        RoofTypeKind roofType = resolveRoofType(c, semantic, params);
        // roof_curve belongs to the separate explicit hall executor, not this
        // component's profile contract. Never pretend that its curve ran.
        for(String key:List.of("roof_curve","roofCurve"))
            if(params.containsKey(key)) throw new IllegalArgumentException(
                    "E_ROOF_GEOMETRY_INVALID: component roof does not implement "+key+"; use supported roof_slope_profile or replan");
        com.formacraft.common.generation.component.util.RoofCornerLift cornerLift =
                com.formacraft.common.generation.component.util.RoofCornerLift.parse(params);
        com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution voxelResolution =
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.parse(params);
        com.formacraft.common.generation.component.util.RoofGeometryContract.validateParameters(roofType,params,coreWidth,coreDepth);
        com.formacraft.common.generation.component.util.RoofGeometryContract.validateSurfaceParameters(roofType,params,footprint);
        int domeDrumHeight = roofType.isDome()
                ? domeDetailInteger(params, "dome_drum_height", Integer.MAX_VALUE) : 0;
        Direction saltboxLongSlope = roofType == RoofTypeKind.SALTBOX
                ? roofCardinalDirection(params, "saltbox_long_slope") : null;
        double saltboxRidgeFraction = roofType == RoofTypeKind.SALTBOX ? saltboxRidgeFraction(params) : 1.0 / 3;
        // Prefer explicit roof_height / roof_pitch_degrees over span/3 technical default (cap 8).
            height = com.formacraft.common.generation.component.util.RoofPitchGeometry.resolveRise(
                    roofType, width, depth, d.height(), params);
        boolean alongDepthHint = saltboxLongSlope == null ? resolveGableAlongDepth(params, width, depth)
                : saltboxLongSlope.getAxis() == Direction.Axis.X;
        boolean authoredMansardFold = roofType == RoofTypeKind.MANSARD
                && getParamString(params, "mansard_break_run", "mansard_break_rise") != null;
        if (!authoredMansardFold && domeDrumHeight == 0) {
            height = normalizeStairRoofRise(height, width, depth, roofType, params, alongDepthHint);
        }

        boolean authoredOverhang = java.util.Arrays.stream(ComponentParamParsers.keysFor("overhang"))
                .anyMatch(params::containsKey);
        int overhang = resolveOverhang(semantic, roofType, params, styleProfile);
        int baseX = rp.x();
        int baseZ = rp.z();
        int appliedOverhang = overhang;
        if (overhang > 0) {
            baseX = rp.x() - overhang;
            baseZ = rp.z() - overhang;
            width = com.formacraft.common.generation.component.util.RoofPitchGeometry.expandedSpan(coreWidth,overhang);
            depth = com.formacraft.common.generation.component.util.RoofPitchGeometry.expandedSpan(coreDepth,overhang);
        }

        int liftCeiling = (int) Math.ceil(cornerLift.lift());
        if ((long)width*depth > 250_000L || (long)width*depth*Math.max(1, height + liftCeiling) > 2_000_000L)
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: roof exceeds surface/work budget");

        var dimensionParams=new java.util.HashMap<>(params);dimensionParams.put("overhang",appliedOverhang);
        com.formacraft.common.generation.component.util.RoofGeometryContract.validateDimensions(roofType,dimensionParams,coreWidth,coreDepth,height);
        com.formacraft.common.generation.component.util.RoofCornerLift.BoundField cornerField =
                com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO;
        if (cornerLift.isActive()) {
            com.formacraft.common.generation.component.util.RoofSurfaceCorners surfaceCorners =
                    com.formacraft.common.generation.component.util.RoofSurfaceCorners.classify(footprint, width, depth, appliedOverhang);
            if (!surfaceCorners.isSimpleRectangle()) {
                com.formacraft.common.generation.component.util.RoofGeometryContract.validateSurfaceParameters(roofType, dimensionParams, footprint);
            }
            cornerField = cornerLift.bind(width, depth, surfaceCorners);
        }

        int mansardSpan = isLShapedHipFootprint(footprint) ? 2 * lHipMaxRun(width, depth, footprint) + 1 : 0;
        if (roofType == RoofTypeKind.MANSARD && mansardSpan > 0 && mansardSpan < 5)
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: L-shaped mansard needs room for both slope segments");
        var mansardProfile = roofType == RoofTypeKind.MANSARD
                ? ComponentRoofSpecialtyDecorator.resolveMansardProfile(
                        mansardSpan > 0 ? mansardSpan : width, mansardSpan > 0 ? mansardSpan : depth, height, params) : null;
        boolean profiledGable = roofType.isProfiledGable();
        boolean doubleEave = com.formacraft.common.generation.component.util.RoofGeometryContract.doubleEave(params);
        if (doubleEave && roofType != RoofTypeKind.XIESHAN && roofType != RoofTypeKind.XUANSHAN
                && roofType != RoofTypeKind.GABLE && roofType != RoofTypeKind.DOUBLE_GABLE && roofType != RoofTypeKind.HIP)
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: double_eave unsupported for authored roof type "+roofType);
        if (doubleEave && (roofType == RoofTypeKind.XIESHAN || roofType == RoofTypeKind.XUANSHAN || roofType == RoofTypeKind.GABLE
                || roofType == RoofTypeKind.DOUBLE_GABLE || roofType == RoofTypeKind.HIP)) {
            generateDoubleEaveRoof(out, semantic, roofType, baseX, rp.y(), baseZ, width, depth, height, palette,
                    footprint, appliedOverhang, alongDepthHint);
        } else {
            switch (roofType) {
                case GAMBREL, BARREL_VAULT, ONION_DOME, STEEP_THATCH -> out.addAll(
                        com.formacraft.common.generation.component.util.SpecialtyRoofSurfaces.generate(
                                roofType, baseX, rp.y(), baseZ, width, depth, height,
                                resolveFullRoofBlock(semantic, palette), footprint, appliedOverhang, params));
                case JUANPENG, JUANPENG_YINGSHAN, JUANPENG_XUANSHAN, SALTBOX, BUTTERFLY, BELLCAST ->
                    generateProfiledGable(out, roofType, baseX, rp.y(), baseZ,
                        width, depth, height, resolveFullRoofBlock(semantic, palette), footprint, appliedOverhang,
                        alongDepthHint, saltboxLongSlope, saltboxRidgeFraction, params);
                case SHED -> generateShedRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height,
                        palette, footprint, appliedOverhang, params);
                case SAWTOOTH -> generateSawtoothRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height,
                        palette, footprint, appliedOverhang);
                case GABLE, DOUBLE_GABLE, XUANSHAN -> {
                    if (voxelResolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK) {
                        generateHalfBlockGableRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                                footprint, appliedOverhang, alongDepthHint);
                    } else {
                        generateGableRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                                footprint, appliedOverhang, alongDepthHint);
                    }
                }
                case CROSS_GABLE -> generateCrossGableRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height,
                        resolveFullRoofBlock(semantic, palette), footprint, appliedOverhang, alongDepthHint);
                case BELLCAST_HIP -> generateBellcastHip(out, semantic, baseX, rp.y(), baseZ, width, depth, height,
                        palette, footprint, appliedOverhang, params);
                case HIP -> generateHipRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                        footprint, appliedOverhang, cornerField, voxelResolution);
                case XIESHAN -> generateXieshanRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                        footprint, appliedOverhang);
                case PYRAMID -> generatePyramidRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                        footprint, appliedOverhang, cornerField, voxelResolution);
                case CONE -> generateConeRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette, false,
                        footprint, appliedOverhang, 0);
                case DOME, HEMISPHERICAL_DOME, POINTED_DOME ->
                    generateConeRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette, true,
                        footprint, appliedOverhang, domeDrumHeight);
                case MANSARD -> generateMansardRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                        footprint, appliedOverhang, mansardProfile);
                default -> generateFlatRoof(out, semantic, baseX, rp.y(), baseZ, width, depth, height, palette,
                        footprint, appliedOverhang);
            }
        }

        boolean hasAuthoredThickness = com.formacraft.common.generation.component.util.RoofGeometryContract.hasAuthoredThickness(params);
        // Specialty hollow shells keep authored full blocks — slope-riser fill is for pitched skins.
        // Do not seal risers before explicit roof_thickness only to delete them immediately after.
        if (!hasAuthoredThickness && !doubleEave && roofType != RoofTypeKind.FLAT && roofType != RoofTypeKind.SAWTOOTH
                && roofType != RoofTypeKind.ONION_DOME && roofType != RoofTypeKind.BARREL_VAULT
                && roofType != RoofTypeKind.STEEP_THATCH) {
            sealSlopeRisers(out, null, 0, voxelResolution ==
                    com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK);
        }
        // Only an authored thickness opts into a bounded vertical shell. Technical
        // defaults retain legacy fill; gable closures are emitted separately below.
        if (hasAuthoredThickness) {
            if (doubleEave || (roofType != RoofTypeKind.GABLE && roofType != RoofTypeKind.HIP && roofType != RoofTypeKind.FLAT))
                throw new IllegalArgumentException("E_ROOF_THICKNESS_UNSUPPORTED: explicit shell requires single-layer GABLE/HIP or a one-cell FLAT plate");
            Object raw = params.get("roof_thickness");
            int thickness = getThickness(raw, roofType);
            var tops = new java.util.TreeMap<Long,BlockPatch>();
            for (var p : out) if (GeneratedSurfaceCapture.occupied(p)) {
                long key = com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(p.dx(),p.dz());
                var prior = tops.get(key);
                if (prior == null || p.dy() > prior.dy()) tops.put(key,p);
            }
            // Task 5 + C.0 Task 0.2 + C.2 Task 0.5 thickness/seam contract:
            // Check integer step AND actual Minecraft VoxelShape face contact (both diff-Y and equal-Y bottom/top slab pairs).
            int maxStep = 0;
            boolean halfBlockZeroAreaGap = false;
            boolean isHalfBlockMode = voxelResolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK;
            for (var p : tops.values()) {
                for (int[] dxy : new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
                    var nb = tops.get(com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(p.dx()+dxy[0], p.dz()+dxy[1]));
                    if (nb != null) {
                        int step = Math.abs(p.dy() - nb.dy());
                        maxStep = Math.max(maxStep, step);
                        if (isHalfBlockMode) {
                            if (p.dy() > nb.dy() && (p.dy() - (thickness - 1)) > nb.dy()) {
                                halfBlockZeroAreaGap = true;
                            } else if (p.dy() == nb.dy() && thickness == 1 && (dxy[0] > 0 || dxy[1] > 0)) {
                                var stA = com.formacraft.common.patch.BlockPatchTargetResolver.resolve(p);
                                var stB = com.formacraft.common.patch.BlockPatchTargetResolver.resolve(nb);
                                if (stA != null && stB != null) {
                                    var boxesA = stA.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, net.minecraft.util.math.BlockPos.ORIGIN).getBoundingBoxes();
                                    var boxesB = stB.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, net.minecraft.util.math.BlockPos.ORIGIN).getBoundingBoxes();
                                    Direction dir = dxy[0] > 0 ? Direction.EAST : Direction.SOUTH;
                                    if (com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.sharedFaceArea(boxesA, boxesB, dir) <= 1e-4) {
                                        halfBlockZeroAreaGap = true;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            boolean allowSeamFill = Boolean.TRUE.equals(params.get("roof_seam_fill"));
            if ((maxStep > thickness || halfBlockZeroAreaGap) && !allowSeamFill) {
                String detail = halfBlockZeroAreaGap && maxStep <= thickness
                        ? "explicit roof_thickness=" + thickness
                                + " with roof_voxel_resolution=half_block leaves zero-area physical seam gap between adjacent surface blocks"
                                + "; increase roof_thickness to >= 2 or set roof_seam_fill=true"
                        : "explicit roof_thickness=" + thickness
                                + " cannot bridge adjacent slope step of " + maxStep
                                + " blocks without vertical seam gaps; increase roof_thickness to >= " + maxStep
                                + " or set roof_seam_fill=true";
                throw com.formacraft.common.generation.component.util.RoofGeometryContract.thicknessUnsupported(detail);
            }
            if ((long)tops.size()*thickness > 200_000)
                throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: roof thickness exceeds voxel budget");
            out.clear();
            for (var p : tops.values()) {
                String fill = slopeFillBlock(p.targetBlock());
                int lowestLayer = p.dy() - (thickness - 1);
                BlockPatch emittedTop = p;
                if (allowSeamFill && (maxStep > thickness || halfBlockZeroAreaGap)) {
                    int minNeighborY = p.dy();
                    boolean equalYZeroAreaNeighbor = false;
                    var stA = (isHalfBlockMode && p.targetBlock() != null && p.targetBlock().contains("_slab")
                            && p.targetBlock().contains("type=top"))
                            ? com.formacraft.common.patch.BlockPatchTargetResolver.resolve(p) : null;
                    var boxesA = stA == null ? null : stA.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, net.minecraft.util.math.BlockPos.ORIGIN).getBoundingBoxes();
                    for (int[] dxy : new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
                        var nb = tops.get(com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(p.dx()+dxy[0], p.dz()+dxy[1]));
                        if (nb != null) {
                            minNeighborY = Math.min(minNeighborY, nb.dy());
                            if (boxesA != null && nb.dy() == p.dy()) {
                                var stB = com.formacraft.common.patch.BlockPatchTargetResolver.resolve(nb);
                                if (stB != null) {
                                    var boxesB = stB.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, net.minecraft.util.math.BlockPos.ORIGIN).getBoundingBoxes();
                                    Direction dir = dxy[0] > 0 ? Direction.EAST : dxy[0] < 0 ? Direction.WEST
                                            : dxy[1] > 0 ? Direction.SOUTH : Direction.NORTH;
                                    double area = (dir == Direction.WEST || dir == Direction.NORTH)
                                            ? com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.sharedFaceArea(
                                                    boxesB, boxesA, dir == Direction.WEST ? Direction.EAST : Direction.SOUTH)
                                            : com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.sharedFaceArea(
                                                    boxesA, boxesB, dir);
                                    if (area <= 1e-4) equalYZeroAreaNeighbor = true;
                                }
                            }
                        }
                    }
                    // C.2.1 Task 6: Equal-Y top/bottom slab zero-area seam with roof_seam_fill=true ->
                    // upgrade top slab to type=double so top surface stays at Y+1.0 while [Y, Y+0.5]
                    // closes the air gap with 0.5 positive shared face area against the adjacent bottom slab.
                    if (equalYZeroAreaNeighbor) {
                        String doubled = com.formacraft.common.component.transform.BlockStateStringUtil
                                .withProperty(p.targetBlock(), "type", "double");
                        emittedTop = new BlockPatch(p.action(), p.dx(), p.dy(), p.dz(), doubled);
                    }
                    // Bridge gaps where step exceeds thickness or where half_block leaves a zero-area seam.
                    if (p.dy() - minNeighborY > thickness || (halfBlockZeroAreaGap && p.dy() > minNeighborY)) {
                        lowestLayer = Math.min(lowestLayer, minNeighborY);
                    }
                }
                for (int y = lowestLayer; y < p.dy(); y++) {
                    out.add(new BlockPatch(BlockPatch.PLACE, p.dx(), y, p.dz(), fill));
                }
                out.add(emittedTop);
            }
        }
        List<BlockPatch> roofShell = List.copyOf(out);
        // Dormers are a mansard specialty — never stamp three floating dormers onto every pitched roof.
        boolean wantsDormers = mansardProfile != null
                && ComponentRoofSpecialtyDecorator.shouldApplyDormers(null, params, c);
        Integer mansardDormerCount = wantsDormers
                ? ComponentRoofSpecialtyDecorator.mansardDormerCount(params) : null;
        if (wantsDormers && mansardDormerCount == null && isLShapedHipFootprint(footprint)) {
            mansardDormerCount = ComponentRoofSpecialtyDecorator.fittedAutomaticDormerCount(
                    roofShell, baseX, rp.y(), baseZ, width, depth, mansardProfile, params);
        }
        if (wantsDormers && (Math.max(width, depth) >= 7 || mansardDormerCount != null)) {
            String trim = getBlockForPart(semantic, palette, SemanticPart.WALL_ACCENT);
            String glass = "minecraft:glass_pane";
            String roofBlock = getBlockForPart(semantic, palette, SemanticPart.ROOF);
            ComponentRoofSpecialtyDecorator.emitDormers(
                    out, roofShell, baseX, rp.y(), baseZ, width, depth, mansardProfile,
                    mansardDormerCount, params, trim, glass, roofBlock);
        }

        boolean emphasizeEaves = hasRoofFeature(c, semantic, "dougong", "flying_eaves", "flying eaves", "飞檐", "斗拱", "重檐")
                || (roofType == RoofTypeKind.HIP && appliedOverhang > 0 && isAsianStyleProfile(styleProfile));
        if (emphasizeEaves && roofType != RoofTypeKind.FLAT && (!authoredOverhang || appliedOverhang > 0)
                && !com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(null, params)) {
            int eaveOutset = hasRoofFeature(c, semantic, "dougong", "斗拱") ? 2 : 1;
            int eaveY = rp.y() > 0 ? rp.y() - 1 : rp.y();
            addEaveLayer(out, semantic, baseX, eaveY, baseZ, width, depth, palette, eaveOutset, footprint, appliedOverhang);
        }

        // Exact explicitly selected form, never a building-name/style router.
        boolean hardGable = roofType == RoofTypeKind.GABLE && RoofTypeCatalog.extractExplicitType(c,params)
                .map(t -> java.util.Set.of("yingshan","ying_shan","ying-shan","hard_gable","hard gable","硬山")
                        .contains(t.trim().toLowerCase(java.util.Locale.ROOT))).orElse(false);
        if (roofType == RoofTypeKind.JUANPENG_YINGSHAN || hardGable) {
            // Clip the roof and its trim at the gable walls, keeping the side eaves.
            int endStart = alongDepthHint ? rp.z() : rp.x();
            int endLimit = endStart + (alongDepthHint ? coreDepth : coreWidth);
            out.removeIf(patch -> {
                int along = alongDepthHint ? patch.dz() : patch.dx();
                return along < endStart || along >= endLimit;
            });
        }
        if (authoredOverhang) out.removeIf(p -> p.dx()<rp.x()-appliedOverhang || p.dx()>=rp.x()+coreWidth+appliedOverhang
                || p.dz()<rp.z()-appliedOverhang || p.dz()>=rp.z()+coreDepth+appliedOverhang);
        // Record only final occupancy: dormer / specialty REMOVE carves must not leave
        // earlier PLACE cells as required ROOF surfaces (E_SURFACE_GENERATION_INCOMPLETE).
        if (GeneratedSurfaceCapture.isCapturing()) {
            var finalAt = new java.util.HashMap<net.minecraft.util.math.BlockPos, BlockPatch>();
            for (var patch : out) {
                if (patch != null)
                    finalAt.put(new net.minecraft.util.math.BlockPos(patch.dx(), patch.dy(), patch.dz()), patch);
            }
            for (var patch : finalAt.values()) {
                if (GeneratedSurfaceCapture.occupied(patch))
                    GeneratedSurfaceCapture.record(patch.dx(), patch.dy(), patch.dz(),
                            GeneratedSurfaceCapture.Role.ROOF);
            }
        }
        if (!doubleEave && (profiledGable || roofType == RoofTypeKind.GABLE || roofType == RoofTypeKind.DOUBLE_GABLE || roofType == RoofTypeKind.XUANSHAN
                || roofType == RoofTypeKind.GAMBREL || roofType == RoofTypeKind.BARREL_VAULT || roofType == RoofTypeKind.STEEP_THATCH)
                && !"false".equalsIgnoreCase(getParamString(params, "gable_walls"))) {
            // Consume the same ridge direction as the roof slopes (Hardening Task E).
            // Phase 02.4.3-C.4.1 Task 4: suppress default sealRoofWalls ONLY on gable end(s) explicitly
            // targeted by gable_infill, preserving untargeted gable ends and horse_head_walls.
            boolean ridgeAlongDepth = alongDepthHint;
            Set<String> explicitGableTargets = explicitGableInfillTargets(params);
            boolean skipStart = explicitGableTargets.contains("*")
                    || explicitGableTargets.contains(ridgeAlongDepth ? "gable_north" : "gable_west");
            boolean skipEnd = explicitGableTargets.contains("*")
                    || explicitGableTargets.contains(ridgeAlongDepth ? "gable_south" : "gable_east");
            if (!skipStart || !skipEnd) {
                sealRoofWalls(out, roofShell, semantic, footprint, rp, coreWidth, coreDepth, palette,
                        ridgeAlongDepth, roofType == RoofTypeKind.BUTTERFLY || roofType == RoofTypeKind.CROSS_GABLE,
                        skipStart, skipEnd);
            }
            if (getParamBoolean(params, "horse_head_walls", "horseHeadWalls")
                    && !com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(null, params))
                emitHorseHeadWalls(out, roofShell, semantic, footprint, rp, coreWidth, coreDepth, palette, ridgeAlongDepth);
        }
        // C.2 Task 0.1 / 0.4: Stage 1 — extract UNBOUND design topology only (gated against double-eave/irregular).
        // Stage 2 final surface binding runs in ComponentPlanCompiler after host clip, composed flush & arbitration.
        recordDerivedTopology(semantic, roofType, doubleEave, baseX, rp.y(), baseZ, width, depth, height,
                alongDepthHint, cornerField, footprint, appliedOverhang);
        return out;
    }

    private static int getThickness(Object raw, RoofTypeKind roofType) {
        double value;
        try { value = Double.parseDouble(String.valueOf(raw)); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: roof_thickness must be integral",e); }
        if (!Double.isFinite(value) || value < 1 || value != Math.rint(value) || value > 64)
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: roof_thickness must be an integer in 1..64");
        int thickness = (int)value;
        if (roofType == RoofTypeKind.FLAT && thickness != 1)
            throw new IllegalArgumentException("E_ROOF_THICKNESS_UNSUPPORTED: multi-cell FLAT plate needs an interior-clearance contract");
        return thickness;
    }

    /**
     * Phase 02.4.3-C.2 Task 0.1 / 0.4 Stage 1 hook: extract UNBOUND design topology for
     * supported single-layer rectangular GABLE/HIP/PYRAMID roofs. Never binds against raw
     * pre-clip patches; explicitly records unsupported status for double-eave/non-rectangular roofs.
     */
    /**
     * Returns the set of gable end target IDs explicitly delegated to {@code gable_infill}
     * (or {@code "*"} when an untargeted {@code gable_infill} covers all gable ends).
     */
    private static Set<String> explicitGableInfillTargets(Map<String, Object> params) {
        if (params == null) return Set.of();
        Object raw = params.containsKey("roof_topology_components")
                ? params.get("roof_topology_components")
                : params.get("roofTopologyComponents");
        if (!(raw instanceof List<?> list)) return Set.of();
        Set<String> targets = new java.util.LinkedHashSet<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m && "gable_infill".equalsIgnoreCase(String.valueOf(m.get("kind")).trim())) {
                Object tidRaw = m.get("target_ids");
                if (tidRaw instanceof List<?> tidList && !tidList.isEmpty()) {
                    for (Object t : tidList) {
                        if (t != null) targets.add(String.valueOf(t).trim().toLowerCase(java.util.Locale.ROOT));
                    }
                } else {
                    targets.add("*");
                }
            }
        }
        return targets;
    }

    private static void recordDerivedTopology(
            SemanticComponent semantic,
            RoofTypeKind roofType,
            boolean doubleEave,
            int baseX, int baseY, int baseZ,
            int width, int depth, int height,
            boolean ridgeAlongDepth,
            com.formacraft.common.generation.component.util.RoofCornerLift.BoundField cornerField,
            ComponentFootprintMask footprint,
            int overhang) {
        Map<String, Object> rawParams = semantic != null && semantic.source() != null
                ? semantic.source().params() : null;
        if (rawParams == null || rawParams.get("component_id") == null) return;
        String roofId = String.valueOf(rawParams.get("component_id")).trim();
        if (roofId.isEmpty()) return;
        if (doubleEave) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                    roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.UNSUPPORTED_DOUBLE_EAVE);
            return;
        }
        String hostId = com.formacraft.common.generation.component.util.ComponentParamParsers
                .stringOrNull(rawParams, "host_id", "hostId");
        if (hostId == null) hostId = "";
        // Phase 02.4.3-C.3 Tasks 3–5: composite topology extraction (XIESHAN, CROSS_GABLE, L-HIP, COURTYARD).
        if (width >= 3 && depth >= 3 && height >= 2) {
            try {
                var profile = com.formacraft.common.generation.component.util.RoofProfile.parse(
                        com.formacraft.common.generation.component.util.RoofGeometryContract.parameters(rawParams));
                int secH = roofType == RoofTypeKind.CROSS_GABLE ? crossGableSecondaryHeight(rawParams, height) : height;
                var compositeOpt = com.formacraft.common.generation.component.util.CompositeRoofTopologyExtractor.extractUnbound(
                        roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height,
                        overhang, ridgeAlongDepth, secH, profile, footprint, false);
                if (compositeOpt.isPresent()) {
                    var surface = com.formacraft.common.generation.component.util.ResolvedRoofSurface.fromRoof(
                            roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height,
                            overhang, ridgeAlongDepth, secH, profile,
                            cornerField != null ? cornerField
                                    : com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO,
                            footprint);
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordResolvedSurface(surface);
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordUnboundTopology(compositeOpt.get());
                    return;
                }
            } catch (IllegalArgumentException | IllegalStateException e) {
                com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                        roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.EXTRACTION_FAILED);
                return;
            }
        }
        if (roofType != RoofTypeKind.GABLE && roofType != RoofTypeKind.DOUBLE_GABLE
                && roofType != RoofTypeKind.XUANSHAN && roofType != RoofTypeKind.HIP
                && roofType != RoofTypeKind.PYRAMID) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                    roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.UNSUPPORTED_ROOF_TYPE);
            return;
        }
        if (width < 2 || depth < 2 || height < 1) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                    roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.EXTRACTION_FAILED);
            return;
        }
        if (footprint != null) {
            var corners = com.formacraft.common.generation.component.util.RoofSurfaceCorners
                    .classify(footprint, width, depth, overhang);
            if (!corners.isSimpleRectangle()) {
                com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                        roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.UNSUPPORTED_NON_RECTANGULAR);
                return;
            }
        }
        try {
            var profile = com.formacraft.common.generation.component.util.RoofProfile.parse(
                    com.formacraft.common.generation.component.util.RoofGeometryContract.parameters(rawParams));
            var effectiveCorner = cornerField != null ? cornerField
                    : com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO;
            var unbound = com.formacraft.common.generation.component.util.RoofTopologyExtractor.extract(
                    roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height,
                    ridgeAlongDepth, profile, effectiveCorner);
            var surface = com.formacraft.common.generation.component.util.ResolvedRoofSurface.fromRoof(
                    roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height,
                    overhang, ridgeAlongDepth, height, profile, effectiveCorner, footprint);
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordResolvedSurface(surface);
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordUnboundTopology(unbound);
        } catch (IllegalArgumentException | IllegalStateException e) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopologyStatus(
                    roofId, com.formacraft.common.generation.component.util.RoofTopology.TopologyStatus.EXTRACTION_FAILED);
        }
    }

    /**
     * Fill under stair surfaces with full blocks so shallow quantized slopes do not show grooves.
     * Top cell stays as authored (usually stairs); risers use the solid family block.
     */
    private static void sealSlopeRisers(List<BlockPatch> out,
            com.formacraft.common.generation.component.util.RoofLayerFrame upper, int upperBaseY, boolean halfBlock) {
        var tops = new java.util.HashMap<net.minecraft.util.math.BlockPos, BlockPatch>();
        var bottoms = new java.util.HashMap<net.minecraft.util.math.BlockPos, Integer>();
        for (var p : out) if (GeneratedSurfaceCapture.occupied(p)) {
            var key = new net.minecraft.util.math.BlockPos(p.dx(), 0, p.dz());
            if (upper != null) bottoms.merge(key,p.dy(),Math::min);
            var old = tops.get(key);
            if (old == null || p.dy() > old.dy()) tops.put(key, p);
        }
        var additions = new ArrayList<BlockPatch>();
        var replacements = new java.util.IdentityHashMap<BlockPatch, BlockPatch>();
        for (var entry : tops.entrySet()) {
            var top = entry.getValue();
            int bottom = top.dy();
            boolean touchesLowerSlab = false;
            for (var neighbor : List.of(entry.getKey().east(), entry.getKey().west(), entry.getKey().north(), entry.getKey().south())) {
                var lower = tops.get(neighbor);
                if (lower == null) continue;
                bottom = Math.min(bottom, lower.dy());
                if (halfBlock && lower.dy() == top.dy() && lower.targetBlock().contains("_slab[type=bottom"))
                    touchesLowerSlab = true;
            }
            // Fill the underside of a raised slab only where its lower half is needed for contact.
            if (halfBlock && top.targetBlock().contains("_slab[type=top")
                    && (touchesLowerSlab || bottom < top.dy())) {
                String doubled = com.formacraft.common.component.transform.BlockStateStringUtil
                        .withProperty(top.targetBlock(), "type", "double");
                replacements.put(top, new BlockPatch(top.action(), top.dx(), top.dy(), top.dz(), doubled));
            }
            int stop = top.dy();
            if (upper != null) {
                // Preserve existing backing. Gable ends sit directly on the waist shelf.
                stop = bottoms.get(entry.getKey());
                int x = top.dx()-upper.worldBaseX(), z = top.dz()-upper.worldBaseZ();
                if (x==0 || z==0 || x==upper.width()-1 || z==upper.depth()-1) bottom = upperBaseY;
            }
            String fill = slopeFillBlock(top.targetBlock());
            for (int y = bottom; y < stop; y++)
                additions.add(new BlockPatch(BlockPatch.PLACE, top.dx(), y, top.dz(), fill));
        }
        if (!replacements.isEmpty()) out.replaceAll(p -> replacements.getOrDefault(p, p));
        out.addAll(additions);
    }

    static String slopeFillBlock(String surface) {
        if (surface == null || surface.isBlank()) return "minecraft:oak_planks";
        String full = com.formacraft.common.palette.component.MaterialBlockFamily.fullBlock(surface);
        if (full != null) return full;
        String base = surface.split("\\[", 2)[0].toLowerCase(java.util.Locale.ROOT);
        if (base.endsWith("_stairs") || base.endsWith("_slab")) {
            return base.replace("_stairs", "_planks").replace("_slab", "_planks");
        }
        return surface.contains(":") ? base : "minecraft:" + base;
    }

    /**
     * Stair-only roofs look right near 45°. Shallower authored rises leave multi-cell flats
     * (e.g. 3 stairs at one Y) and groove artifacts — bump toward half-span rise unless an
     * explicit shallow pitch was requested.
     * <p>
     * Public so inferred {@code ROOF} {@link Dimensions#height()} (via
     * {@code ComponentSatelliteInference.makeRoofComponent}) can mirror the same bump before
     * sealing building-mode envelopes — otherwise BlockPatch Y exceeds plan budget.
     * Classification: GEOMETRY (envelope fidelity), not aesthetic redesign.
     */
    public static int normalizeStairRoofRise(int height, int width, int depth, RoofTypeKind roofType,
                                      Map<String, Object> params, boolean alongDepth) {
        if (com.formacraft.common.generation.component.util.RoofGeometryContract.authored(params,"roof_height")
                || com.formacraft.common.generation.component.util.RoofGeometryContract.authored(params,"roof_pitch_degrees")) return height;
        // Material-driven slope preferences cannot override authored architectural
        // height/pitch. Keep historical promotion only for unlocked defaults.
        if (com.formacraft.common.generation.design.DesignParameterRegistry
                .isDesignLocked(null, params, "roof_height")
                || com.formacraft.common.generation.design.DesignParameterRegistry
                .isDesignLocked(null, params, "roof_pitch_degrees")) {
            return Math.max(1, height);
        }
        // GEOMETRY: multi-tier / penetrated roofs (e.g. stacked pagoda eaves) have bounded
        // vertical clearance to the tier above and must preserve their authored rise.
        if (params != null && (params.containsKey("upper_host_id")
                || params.containsKey("upper_host_ids")
                || params.containsKey("roof_tier_order")
                || params.containsKey("roof_tier_relation")
                || Boolean.TRUE.equals(params.get("intermediate_eave_tier")))) {
            return Math.max(1, height);
        }
        int across = switch (roofType) {
            case HIP, XIESHAN, PYRAMID, CONE, DOME, HEMISPHERICAL_DOME, POINTED_DOME -> Math.min(width, depth);
            // Full-block roof profiles and flats keep their resolved rise.
            case FLAT, SAWTOOTH, SHED, BARREL_VAULT, GAMBREL, ONION_DOME, STEEP_THATCH,
                    JUANPENG, JUANPENG_YINGSHAN, JUANPENG_XUANSHAN, SALTBOX, BUTTERFLY, CROSS_GABLE, BELLCAST, BELLCAST_HIP -> 0;
            default -> alongDepth ? width : depth;
        };
        if (across <= 0) return Math.max(1, height);
        int half = RoofPitchGeometry.halfRun(across);
        int rise = Math.max(1, height) - 1;
        boolean stairs = wantsStairSurface(params);
        if (hasExplicitShallowPitch(params, half) && !stairs) {
            return Math.max(2, height);
        }
        // Stair roofs: promote near-45° so we do not get 3-wide flat stair terraces / grooves.
        // Pure stair surfaces only look right near 45°; shallower angles need full-block fill
        // under stairs (emitSlopeColumn / sealSlopeRisers) AND enough rise to avoid plateaus.
        if (stairs && rise < half * 0.65) {
            return Math.max(height, half + 1);
        }
        // Any pitched roof with almost no rise fails ridge audit and looks flat.
        if (rise < Math.max(2, half / 3)) {
            int bumped = stairs ? half + 1 : Math.max(4, half / 2 + 1);
            return Math.max(height, Math.min(bumped, half + 1));
        }
        // Non-stair shallow pitches (e.g. roof_height=3 on a 12+ span) quantize to a
        // multi-cell ridge plateau that RoofShapeAudit reads as no_ridge_rise when
        // sampling is noisy — bump at least to half/2+1 so the ridge is distinct.
        if (!stairs && rise < half * 0.45 && half >= 4) {
            return Math.max(height, Math.min(half / 2 + 1, half + 1));
        }
        return Math.max(2, height);
    }

    static boolean wantsStairSurface(Map<String, Object> params) {
        if (params == null) return false;
        if (getParamBoolean(params, "prefer_stairs", "preferStairs", "stair_roof")) return true;
        String roof = getParamString(params, "roof_block", "roof_material", "material");
        return roof != null && roof.toLowerCase(java.util.Locale.ROOT).contains("stairs");
    }

    static boolean hasExplicitShallowPitch(Map<String, Object> params, int halfSpan) {
        if (params == null) return false;
        Object pitch = params.get("roof_pitch_degrees");
        if (pitch == null) pitch = params.get("pitch_degrees");
        if (pitch instanceof Number n) {
            return n.doubleValue() > 0 && n.doubleValue() < 40.0;
        }
        // Explicit roof_height that is intentionally shallow and not stairs-forced by pitch.
        return com.formacraft.common.generation.component.util.RoofPitchGeometry.hasExplicitRiseIntent(params)
                && !getParamBoolean(params, "prefer_stairs", "preferStairs", "stair_roof");
    }

    /** Place solid fill under a stair/slab surface cell (shallow slopes). */
    private static void emitSlopeColumn(List<BlockPatch> out, int x, int baseY, int z, int rise,
                                        String surfaceBlock, boolean fillUnder) {
        if (fillUnder && rise > 0) {
            String fill = slopeFillBlock(surfaceBlock);
            for (int y = 0; y < rise; y++) {
                out.add(new BlockPatch(BlockPatch.PLACE, x, baseY + y, z, fill));
            }
        }
        out.add(new BlockPatch(BlockPatch.PLACE, x, baseY + rise, z, surfaceBlock));
    }

    /** Close the two gable ends, or all footprint boundaries for roofs needing a perimeter closure. */
    private void sealRoofWalls(List<BlockPatch> out, List<BlockPatch> roofShell, SemanticComponent semantic,
                                      ComponentFootprintMask footprint, Vec3i origin, int width, int depth, Palette palette,
                                      boolean ridgeAlongDepth, boolean closePerimeter) {
        sealRoofWalls(out, roofShell, semantic, footprint, origin, width, depth, palette,
                ridgeAlongDepth, closePerimeter, false, false);
    }

    private void sealRoofWalls(List<BlockPatch> out, List<BlockPatch> roofShell, SemanticComponent semantic,
                                      ComponentFootprintMask footprint, Vec3i origin, int width, int depth, Palette palette,
                                      boolean ridgeAlongDepth, boolean closePerimeter,
                                      boolean skipStartEnd, boolean skipFarEnd) {
        if (!closePerimeter && !footprint.isFullyRectangular()) {
            com.formacraft.FormacraftMod.LOGGER.warn(
                    "[RoofGableSeal] skipped irregular footprint width={} depth={} component={}",
                    width, depth,
                    semantic.source() != null && semantic.source().params() != null
                            ? semantic.source().params().get("component_id") : "?");
            return; // Irregular bodies need their own boundary model.
        }
        var roofHeights = new java.util.HashMap<net.minecraft.util.math.BlockPos, Integer>();
        for (var patch : roofShell) if (GeneratedSurfaceCapture.occupied(patch)) {
            var column = new net.minecraft.util.math.BlockPos(patch.dx(), 0, patch.dz());
            roofHeights.merge(column, patch.dy(), Math::max);
        }
        String block = getParamString(semantic.source().params(), "wall_block");
        if (block == null) block = getBlockForPart(semantic, palette, SemanticPart.WALL);
        else if (!block.contains(":")) block = "minecraft:" + block;
        int span = ridgeAlongDepth ? width : depth;
        int length = ridgeAlongDepth ? depth : width;
        for (int along = 0; along < length; along++) {
            if (!closePerimeter && along != 0 && along != length - 1) continue;
            if (!closePerimeter && along == 0 && skipStartEnd) continue;
            if (!closePerimeter && along == length - 1 && skipFarEnd) continue;
            for (int across = 0; across < span; across++) {
                int localX = ridgeAlongDepth ? across : along;
                int localZ = ridgeAlongDepth ? along : across;
                if (closePerimeter && (!footprint.contains(localX, localZ)
                        || (footprint.contains(localX - 1, localZ) && footprint.contains(localX + 1, localZ)
                        && footprint.contains(localX, localZ - 1) && footprint.contains(localX, localZ + 1)))) continue;
                int x = origin.x() + localX;
                int z = origin.z() + localZ;
                Integer roofY = roofHeights.get(new net.minecraft.util.math.BlockPos(x, 0, z));
                if (roofY == null) continue;
                for (int y = origin.y(); y < roofY; y++) {
                    out.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
                    GeneratedSurfaceCapture.record(x, y, z, GeneratedSurfaceCapture.Role.WALL);
                }
            }
        }
    }

    /** Stepped fire walls remain on the body end planes and leave the attic hollow. */
    private void emitHorseHeadWalls(List<BlockPatch> out, List<BlockPatch> roofShell, SemanticComponent semantic,
                                    ComponentFootprintMask footprint, Vec3i origin, int width, int depth, Palette palette,
                                    boolean alongDepth) {
        if (Math.min(width, depth) < 5) return;
        for (int x=0;x<width;x++) for(int z=0;z<depth;z++) if(!footprint.contains(x,z)) return;
        var heights=new java.util.HashMap<net.minecraft.util.math.BlockPos,Integer>();
        for(var p:roofShell) if(GeneratedSurfaceCapture.occupied(p))
            heights.merge(new net.minecraft.util.math.BlockPos(p.dx(),0,p.dz()),p.dy(),Math::max);
        String wall=getParamString(semantic.source().params(),"wall_block");
        if(wall==null) wall=getBlockForPart(semantic,palette,SemanticPart.WALL);
        else if(!wall.contains(":")) wall="minecraft:"+wall;
        String cap=resolveFullRoofBlock(semantic,palette);
        int span=alongDepth?width:depth, length=alongDepth?depth:width;
        for(int end:new int[]{0,length-1}) for(int across=0;across<span;across++) {
            int x=origin.x()+(alongDepth?across:end), z=origin.z()+(alongDepth?end:across);
            Integer y=heights.get(new net.minecraft.util.math.BlockPos(x,0,z));
            if(y==null) continue;
            // Cap must sit on/above the roof shell so ridge slabs do not outrank the tile coping.
            int stepped=origin.y()+((y-origin.y()+1)/2)*2+1;
            int top=Math.max(y, stepped);
            for(int level=origin.y();level<=top;level++) {
                out.add(new BlockPatch(BlockPatch.PLACE,x,level,z,level==top?cap:wall));
                GeneratedSurfaceCapture.record(x,level,z,GeneratedSurfaceCapture.Role.WALL);
            }
        }
    }

    private static boolean allowsRoofCell(ComponentFootprintMask footprint, int overhang, int localX, int localZ) {
        return allowsRoofCell(footprint, overhang, localX, localZ, 0, 0);
    }

    private static boolean allowsRoofCell(ComponentFootprintMask footprint, int overhang, int localX, int localZ,
                                          int fpOffsetX, int fpOffsetZ) {
        return footprint == null || footprint.shouldPlaceRoof(localX + fpOffsetX, localZ + fpOffsetZ, overhang);
    }

    private void generateShedRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                  int width, int depth, int height, Palette palette,
                                  ComponentFootprintMask footprint, int overhang) {
        generateShedRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, null);
    }

    private void generateShedRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                  int width, int depth, int height, Palette palette,
                                  ComponentFootprintMask footprint, int overhang, Map<String, Object> params) {
        Direction riseDir = null;
        for (String key : new String[]{"shed_rise_direction", "shed_direction", "rise_direction", "shed_rise"}) {
            if (getParamString(params, key) != null) {
                riseDir = roofCardinalDirection(params, key);
                break;
            }
        }
        boolean acrossX=RoofPitchGeometry.shedAcrossWidth(width,depth,params);
        boolean mirrored=riseDir==Direction.WEST||riseDir==Direction.NORTH;
        int span = acrossX ? width : depth;
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
            if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) continue;
            int axis = acrossX ? x : z;
            if (mirrored) axis = span - 1 - axis;
            int rise = axis * Math.max(0, height - 1) / RoofPitchGeometry.fullRun(span);
            out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + rise, baseZ + z,
                    getBlockForPart(semantic, palette, SemanticPart.ROOF)));
        }
    }

    private void generateSawtoothRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                      int width, int depth, int height, Palette palette,
                                      ComponentFootprintMask footprint, int overhang) {
        var params = semantic.source().params();
        Direction glazingFacing = roofCardinalDirection(params, "sawtooth_glazing_facing");
        boolean acrossX = glazingFacing != null ? glazingFacing.getAxis() == Direction.Axis.X
                : getParamString(params,"sawtooth_axis") != null ? "x".equalsIgnoreCase(getParamString(params,"sawtooth_axis"))
                : params != null && params.containsKey("ridge_axis") && resolveGableAlongDepth(params,width,depth);
        boolean mirrored = glazingFacing == Direction.NORTH || glazingFacing == Direction.WEST;
        int span = acrossX ? width : depth;
        int count = ComponentParamParsers.intParam(params, 0, "sawtooth_count");
        int bay = Math.max(3, Math.min(span, ComponentParamParsers.intParam(params, 5,
                "sawtooth_bay_depth", "bay_depth")));
        count = Math.max(1, Math.min(span / 2, count > 0 ? count : (span + bay - 1) / bay));
        String glass = getParamString(params, "glazing_block");
        if (glass == null) glass = "minecraft:glass";
        else if (!glass.contains(":")) glass = "minecraft:" + glass;
        // Factory sawtooth decks are authored full cubes (roof_block), not stair skins.
        String roof = resolveFullRoofBlock(semantic, palette);
        String wall = getBlockForPart(semantic, palette, SemanticPart.WALL);
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
            if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) continue;
            int axis = acrossX ? x : z;
            // Glazing sits at each bay's low start, exposed toward the rising slope.
            if (mirrored) axis = span - 1 - axis;
            int index = Math.min(count-1, axis * count / span);
            int start = (index * span + count - 1) / count;
            int end = ((index + 1) * span + count - 1) / count - 1;
            int rise = (axis-start) * Math.max(1, height-1) / Math.max(1,end-start);
            out.add(new BlockPatch(BlockPatch.PLACE, baseX+x, baseY+rise, baseZ+z, roof));
            // Close the rising step as well as the vertical north-light return.
            int previous = (axis-start-1) * Math.max(1,height-1) / Math.max(1,end-start);
            if (axis > start) for (int y=Math.max(0,previous);y<rise;y++)
                out.add(new BlockPatch(BlockPatch.PLACE,baseX+x,baseY+y,baseZ+z, roof));
            if (axis == start || axis == span - 1) {
                for (int y = rise+1; y < height; y++)
                    out.add(new BlockPatch(BlockPatch.PLACE, baseX+x, baseY+y, baseZ+z, glass));
            }
            // Seal the two gable-end profiles above the supporting wall.
            if (acrossX ? (z == overhang || z == depth-overhang-1) : (x == overhang || x == width-overhang-1))
                for (int y=0;y<rise;y++)
                    out.add(new BlockPatch(BlockPatch.PLACE,baseX+x,baseY+y,baseZ+z, wall));
        }
    }

    private void generateGableRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                   int width, int depth, int height, Palette palette,
                                   ComponentFootprintMask footprint, int overhang, boolean alongDepth) {
        generateGableRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, 0, 0,
                alongDepth);
    }

    private void generateGableRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                   int width, int depth, int height, Palette palette,
                                   ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ) {
        generateGableRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang,
                fpOffsetX, fpOffsetZ, resolveGableAlongDepth(semantic.source().params(),width,depth));
    }

    private void generateGableRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                   int width, int depth, int height, Palette palette,
                                   ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ,
                                   boolean alongDepth) {
        if (width < 2 || depth < 2 || (alongDepth?width:depth)<3 || height < 2) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: generateGableRoof has no executable pitched surface");
        }
        // Rectangular courtyard: inner+outer slopes share the annular height field (D2/D3).
        if (generateCourtyardAnnularRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette,
                footprint, overhang, fpOffsetX, fpOffsetZ)) {
            return;
        }
        int across = alongDepth ? width : depth;
        int maxSpan = RoofPitchGeometry.halfRun(across);
        Map<String, Object> rawParams = semantic.source() != null ? semantic.source().params() : null;
        var formAuthority = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.detectAuthority(rawParams);
        boolean fillUnder = wantsStairSurface(rawParams)
                || (height - 1) < maxSpan * 0.9;
        if (formAuthority != com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.FormAuthority.FAMILY_FLEXIBLE) {
            var field = com.formacraft.common.generation.component.util.RoofSurfaceField.sample(
                    width, depth, baseY, height,
                    (cx, cz) -> allowsRoofCell(footprint, overhang, cx - overhang, cz - overhang, fpOffsetX, fpOffsetZ),
                    (cx, cz) -> {
                        int axis = alongDepth ? cx : cz;
                        int ed = Math.min(axis, across - 1 - axis);
                        return com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                semantic, ed / (double) maxSpan) * (height - 1);
                    },
                    com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO);
            var family = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.resolve(
                    getBlockForPart(semantic, palette, SemanticPart.ROOF),
                    getBlockForPart(semantic, palette, SemanticPart.ROOF_SURFACE),
                    formAuthority,
                    com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(rawParams));
            int preClipBlockMaxY = baseY;
            double preClipPhysicalTopMaxY = baseY + 1.0;
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    if (!field.isOccupied(x, z)) continue;
                    var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                            field, x, z, family,
                            com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.INTEGER);
                    int cellY = baseY + dec.rise();
                    preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                    preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                            cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                    int axis = alongDepth ? x : z;
                    int edgeDistance = Math.min(axis, across - 1 - axis);
                    emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(),
                            fillUnder && edgeDistance < maxSpan);
                }
            }
            if (rawParams != null && rawParams.get("component_id") != null) {
                com.formacraft.common.generation.component.util.RoofCompositionAudit.recordExecutionEnvelope(
                        String.valueOf(rawParams.get("component_id")), baseY, height,
                        baseY + height - 1.0, baseY + height - 1.0,
                        field.continuousMaxY(), preClipBlockMaxY, preClipPhysicalTopMaxY);
            }
            return;
        }
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, fpOffsetX, fpOffsetZ)) {
                    continue;
                }
                int axis = alongDepth ? x : z;
                int edgeDistance = Math.min(axis, across - 1 - axis);
                int rise = com.formacraft.common.generation.component.util.RoofProfile.quantize(com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                        semantic, edgeDistance / (double) maxSpan) * (height - 1));
                int inwardRise = edgeDistance < maxSpan
                        ? com.formacraft.common.generation.component.util.RoofProfile.quantize(com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                semantic, (edgeDistance + 1) / (double) maxSpan) * (height - 1))
                        : rise;
                SemanticPart part = (edgeDistance >= maxSpan) ? SemanticPart.ROOF_SURFACE : SemanticPart.ROOF;
                String block = getBlockForPart(semantic, palette, part);
                if (part == SemanticPart.ROOF) {
                    if (block != null && block.contains("_stairs") && inwardRise <= rise) {
                        // Avoid corrugated stair grooves when 2+ consecutive rows share the same Y.
                        block = slopeFillBlock(block);
                    } else {
                        // Minecraft stairs facing = higher half. Point toward the ridge (inward).
                        block = withStairsFacing(block, gableRidgeFacing(alongDepth, x, z, width, depth));
                    }
                }
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, rise, block, fillUnder && part == SemanticPart.ROOF);
            }
        }
    }

    /**
     * Phase 02.4.2.4-D.1: rectangular courtyard pitched roof via one annular height field.
     * Outer eaves, inner eaves, ridge and corners are outputs of the same rise function.
     * Returns false when the footprint is not a supported rectangular courtyard.
     */
    private boolean generateCourtyardAnnularRoof(
            List<BlockPatch> out, SemanticComponent semantic,
            int baseX, int baseY, int baseZ, int width, int depth, int height, Palette palette,
            ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ
    ) {
        var courtyard = com.formacraft.common.generation.component.util.CourtyardRectangularRoofGeometry
                .detect(footprint);
        if (courtyard.isEmpty()) return false;
        var spec = courtyard.get();
        int globalMaxRun = Math.max(1, spec.maxRun());
        boolean fillUnder = wantsStairSurface(semantic.source() != null ? semantic.source().params() : null)
                || (height - 1) < globalMaxRun * 0.9;
        String fullBlock = resolveFullRoofBlock(semantic, palette);
        java.util.function.IntBinaryOperator heightAt = (fx, fz) -> {
            int run = com.formacraft.common.generation.component.util
                    .CourtyardRectangularRoofGeometry.annularRun(spec, fx, fz);
            if (run <= 0) return 0;
            int cap = Math.max(1, com.formacraft.common.generation.component.util
                    .CourtyardRectangularRoofGeometry.localRunCap(spec, fx, fz));
            return com.formacraft.common.generation.component.util.RoofProfile.quantize(StyleRoofGeometry.profile(semantic, run / (double) cap) * (height - 1));
        };
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int fx = x - overhang + fpOffsetX;
                int fz = z - overhang + fpOffsetZ;
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, fpOffsetX, fpOffsetZ)) {
                    continue;
                }
                int edgeDistance;
                int localCap = globalMaxRun;
                var role = com.formacraft.common.generation.component.util
                        .CourtyardRectangularRoofGeometry.SurfaceRole.EAVE;
                if (fx < 0 || fz < 0 || fx >= spec.width() || fz >= spec.depth()
                        || !footprint.contains(fx, fz)) {
                    // Outer / inner overhang eave belt — rise 0 (D4).
                    edgeDistance = 0;
                } else {
                    edgeDistance = Math.max(0, com.formacraft.common.generation.component.util
                            .CourtyardRectangularRoofGeometry.annularRun(spec, fx, fz));
                    localCap = Math.max(1, com.formacraft.common.generation.component.util
                            .CourtyardRectangularRoofGeometry.localRunCap(spec, fx, fz));
                    role = com.formacraft.common.generation.component.util
                            .CourtyardRectangularRoofGeometry.surfaceRole(spec, fx, fz, heightAt);
                }
                // Normalize by local wing capacity so unequal wings still reach ridge (D.2 Task2).
                int rise = heightAt.applyAsInt(fx, fz);
                boolean ridgeOrHip = role
                        == com.formacraft.common.generation.component.util
                        .CourtyardRectangularRoofGeometry.SurfaceRole.RIDGE
                        || role == com.formacraft.common.generation.component.util
                        .CourtyardRectangularRoofGeometry.SurfaceRole.HIP_CORNER;
                SemanticPart part = ridgeOrHip || edgeDistance >= localCap
                        ? SemanticPart.ROOF_SURFACE : SemanticPart.ROOF;
                String block;
                if (ridgeOrHip) {
                    // Hip / local ridge: solid BlockState — never leave default stair facing (P0-02).
                    block = fullBlock;
                } else {
                    block = getBlockForPart(semantic, palette, part);
                    if (part == SemanticPart.ROOF) {
                        String facing = com.formacraft.common.generation.component.util
                                .CourtyardRectangularRoofGeometry.uphillFacing(spec, fx, fz, heightAt);
                        if (!facing.isEmpty()) {
                            block = withStairsFacing(block, facing);
                        } else {
                            block = fullBlock;
                        }
                    }
                }
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, rise, block,
                        fillUnder && part == SemanticPart.ROOF && !ridgeOrHip);
            }
        }
        return true;
    }

    private static void generateCrossGableRoof(List<BlockPatch> out, SemanticComponent semantic,
                                               int baseX, int baseY, int baseZ, int width, int depth, int height,
                                               String fullBlock, ComponentFootprintMask footprint, int overhang,
                                               boolean mainRidgeAlongDepth) {
        int runX = Math.max(1, (width - 1) / 2);
        int runZ = Math.max(1, (depth - 1) / 2);
        int secondaryHeight = crossGableSecondaryHeight(semantic.source().params(), height);
        boolean equalRidges = secondaryHeight == height;
        int maxRiseX = (mainRidgeAlongDepth ? height : secondaryHeight) - 1;
        int maxRiseZ = (mainRidgeAlongDepth ? secondaryHeight : height) - 1;
        int valleyBuffer = Math.max(runX, runZ);
        double[] risesX = sampleRoofProfile(semantic, runX, maxRiseX);
        double[] risesZ = sampleRoofProfile(semantic, runZ, maxRiseZ);
        String stairs = MaterialBlockFamily.stairs(fullBlock);
        String slab = MaterialBlockFamily.slab(fullBlock);
        String lowerSlab = slab == null ? fullBlock : BlockStateStringUtil.withProperty(slab, "type", "bottom");
        for (int x = 0; x < width; x++) {
            int distanceX = Math.min(x, width - 1 - x);
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) continue;
                int distanceZ = Math.min(z, depth - 1 - z);
                long normalizedRunDifference = (long) distanceX * runZ - (long) distanceZ * runX;
                double riseX = risesX[distanceX];
                double riseZ = risesZ[distanceZ];
                boolean slopeX = equalRidges ? normalizedRunDifference >= 0 : riseX >= riseZ;
                boolean valley = equalRidges ? Math.abs(normalizedRunDifference) <= valleyBuffer
                        : crossGableValley(risesX, distanceX, risesZ, distanceZ, slopeX);
                int distance = slopeX ? distanceX : distanceZ;
                double[] profile = slopeX ? risesX : risesZ;
                double rise = slopeX ? riseX : riseZ;
                int blockRise = com.formacraft.common.generation.component.util.RoofProfile.quantize(rise);
                String surface = fullBlock;
                int maxRise = slopeX ? maxRiseX : maxRiseZ;
                if (blockRise < maxRise && !valley) {
                    String facing = slopeX ? (x < width / 2 ? "east" : "west")
                            : (z < depth / 2 ? "south" : "north");
                    surface = slopeSurface(fullBlock, lowerSlab, stairs, rise, profile[distance + 1], facing);
                }
                out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + blockRise, baseZ + z, surface));
            }
        }
    }

    private static boolean crossGableValley(double[] risesX, int x, double[] risesZ, int z, boolean slopeX) {
        // Keep both sides of a face transition solid, including ties between cells.
        if (slopeX) {
            return risesX[Math.max(0, x - 1)] <= risesZ[z]
                    || risesX[x] <= risesZ[Math.min(risesZ.length - 1, z + 1)];
        }
        return risesZ[Math.max(0, z - 1)] <= risesX[x]
                || risesZ[z] <= risesX[Math.min(risesX.length - 1, x + 1)];
    }

    private static int crossGableSecondaryHeight(Map<String, Object> params, int mainHeight) {
        String raw = getParamString(params, "cross_gable_secondary_height");
        if (raw == null) return mainHeight;
        String error = "E_ROOF_GEOMETRY_INVALID: cross_gable_secondary_height must be a whole number "
                + "from 2 through the main roof height";
        try {
            double height = Double.parseDouble(raw);
            if (height >= 2 && height <= mainHeight && height == Math.rint(height)) return (int) height;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(error, e);
        }
        throw new IllegalArgumentException(error);
    }

    private static double[] sampleRoofProfile(SemanticComponent semantic, int run, int maxRise) {
        double[] rises = new double[run + 1];
        for (int distance = 0; distance <= run; distance++) {
            rises[distance] = StyleRoofGeometry.profile(semantic, distance / (double) run) * maxRise;
        }
        return rises;
    }

    private static void generateProfiledGable(List<BlockPatch> out, RoofTypeKind kind, int baseX, int baseY,
                                              int baseZ, int width, int depth, int height, String fullBlock,
                                              ComponentFootprintMask footprint, int overhang, boolean alongDepth,
                                              Direction saltboxLongSlope, double saltboxRidgeFraction, Map<String, Object> params) {
        BellcastProfile bellcast = kind == RoofTypeKind.BELLCAST ? BellcastProfile.resolve(params) : null;
        int span = alongDepth ? width : depth;
        int length = alongDepth ? depth : width;
        int last = span - 1;
        int maxRise = height - 1;
        // Measure from the short eave. Keep unequal runs whenever the span allows it.
        int saltboxRidge = Math.clamp((int) Math.round(last * saltboxRidgeFraction), 1, Math.max(1, (last - 1) / 2));
        int ridgeStart = kind == RoofTypeKind.SALTBOX ? saltboxRidge : last / 2;
        boolean mirrored = saltboxLongSlope == Direction.WEST || saltboxLongSlope == Direction.NORTH;
        String stairs = MaterialBlockFamily.stairs(fullBlock);
        String slab = MaterialBlockFamily.slab(fullBlock);
        String lowerSlab = slab == null ? fullBlock : BlockStateStringUtil.withProperty(slab, "type", "bottom");
        for (int across = 0; across < span; across++) {
            double rise = profiledGableRise(across, last, ridgeStart, kind, maxRise, bellcast);
            int blockRise = com.formacraft.common.generation.component.util.RoofProfile.quantize(rise);
            String surface = fullBlock;
            boolean butterfly = kind == RoofTypeKind.BUTTERFLY;
            boolean valley = butterfly && Math.min(across, last - across) == ridgeStart;
            if (span >= 3 && blockRise < maxRise && !valley) {
                int towardPeak = across < ridgeStart ? 1 : -1;
                if (butterfly) towardPeak = -towardPeak;
                double nextRise = profiledGableRise(across + towardPeak, last, ridgeStart, kind, maxRise, bellcast);
                boolean towardPositive = mirrored ? towardPeak < 0 : towardPeak > 0;
                String facing = alongDepth
                        ? (towardPositive ? "east" : "west")
                        : (towardPositive ? "south" : "north");
                surface = slopeSurface(fullBlock, lowerSlab, stairs, rise, nextRise, facing);
            }
            int y = baseY + blockRise;
            int column = mirrored ? last - across : across;
            for (int along = 0; along < length; along++) {
                int x = alongDepth ? column : along;
                int z = alongDepth ? along : column;
                if (allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) {
                    out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, y, baseZ + z, surface));
                }
            }
        }
    }

    private static Direction roofCardinalDirection(Map<String, Object> params, String key) {
        String raw = getParamString(params, key);
        if (raw == null) return null;
        return switch (raw.toLowerCase(java.util.Locale.ROOT)) {
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "east" -> Direction.EAST;
            case "west" -> Direction.WEST;
            default -> throw new IllegalArgumentException(
                    "E_ROOF_GEOMETRY_INVALID: " + key + " must be north, south, east or west");
        };
    }

    private static void generateBellcastHip(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                             int width, int depth, int height, Palette palette,
                                             ComponentFootprintMask footprint, int overhang, Map<String, Object> params) {
        BellcastProfile profile = BellcastProfile.resolve(params);
        if (isLShapedHipFootprint(footprint)) {
            int maxRun = lHipMaxRun(width, depth, footprint);
            generateLShapedHip(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang,
                    distance -> profile.fractionAt(distance / (double) maxRun) * (height - 1));
            return;
        }
        String fullBlock = resolveFullRoofBlock(semantic, palette);
        int run = (Math.min(width, depth) - 1) / 2;
        int maxRise = height - 1;
        String stairs = MaterialBlockFamily.stairs(fullBlock);
        String slab = MaterialBlockFamily.slab(fullBlock);
        String lowerSlab = slab == null ? fullBlock : BlockStateStringUtil.withProperty(slab, "type", "bottom");
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
            if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) continue;
            int fromX = Math.min(x, width - 1 - x);
            int fromZ = Math.min(z, depth - 1 - z);
            int distance = Math.min(fromX, fromZ);
            double rise = run == 0 ? 0 : profile.fractionAt(distance / (double) run) * maxRise;
            int blockRise = com.formacraft.common.generation.component.util.RoofProfile.quantize(rise);
            String surface = fullBlock;
            // Equal distances are hip junctions. Keep those and the ridge solid.
            if (distance < run && blockRise < maxRise && fromX != fromZ) {
                double nextRise = profile.fractionAt((distance + 1) / (double) run) * maxRise;
                String facing = fromX < fromZ ? (x < width / 2 ? "east" : "west")
                        : (z < depth / 2 ? "south" : "north");
                surface = slopeSurface(fullBlock, lowerSlab, stairs, rise, nextRise, facing);
            }
            out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + blockRise, baseZ + z, surface));
        }
    }

    private record BellcastProfile(double run, double rise) {
        double fractionAt(double u) {
            return u <= run ? u * rise / run : rise + (u - run) * (1 - rise) / (1 - run);
        }

        static BellcastProfile resolve(Map<String, Object> params) {
            double run = fraction(params, "bellcast_break_run_fraction", 0.25);
            double rise = fraction(params, "bellcast_break_rise_fraction", 0.1);
            if (rise >= run) throw new IllegalArgumentException(
                    "E_ROOF_GEOMETRY_INVALID: bellcast_break_rise_fraction must be less than bellcast_break_run_fraction");
            return new BellcastProfile(run, rise);
        }

        private static double fraction(Map<String, Object> params, String key, double fallback) {
            String raw = getParamString(params, key);
            if (raw == null) return fallback;
            try {
                double value = Double.parseDouble(raw);
                if (value > 0 && value < 1) return value;
            } catch (NumberFormatException ignored) { }
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: " + key
                    + " must be a number between 0 and 1 (exclusive)");
        }
    }

    private static double saltboxRidgeFraction(Map<String, Object> params) {
        String raw = getParamString(params, "saltbox_ridge_fraction");
        if (raw == null) return 1.0 / 3;
        String error = "E_ROOF_GEOMETRY_INVALID: saltbox_ridge_fraction must be a number between 0 and 0.5 (exclusive)";
        try {
            double fraction = Double.parseDouble(raw);
            if (fraction > 0 && fraction < 0.5) return fraction;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(error, e);
        }
        throw new IllegalArgumentException(error);
    }

    private static String slopeSurface(String fullBlock, String lowerSlab, String stairs,
                                       double rise, double nextRise, String facing) {
        double slope = nextRise - rise;
        long step = Math.round(nextRise) - Math.round(rise);
        // Lower slabs and upright stairs share a solid lower half at equal elevations.
        if (slope < 0.75 || step == 0) return lowerSlab;
        if (slope < 1.5 && step == 1 && stairs != null) return withStairsFacing(stairs, facing, "straight");
        return fullBlock;
    }

    private static double profiledGableRise(int across, int last, int ridgeStart, RoofTypeKind kind, int maxRise, BellcastProfile bellcast) {
        if (last < 2) throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: profiled roof has no sampled crest run");
        double fraction = switch (kind) {
            case JUANPENG, JUANPENG_YINGSHAN, JUANPENG_XUANSHAN ->
                    Math.sin(Math.PI / 2 * Math.min(across, last - across) / ridgeStart);
            case SALTBOX -> across <= ridgeStart ? across / (double) ridgeStart
                    : (last - across) / (double) (last - ridgeStart);
            case BELLCAST -> bellcast.fractionAt(Math.min(across, last - across) / (double) ridgeStart);
            case BUTTERFLY -> 1 - Math.min(across, last - across) / (double) ridgeStart;
            default -> throw new IllegalArgumentException("Unsupported gable profile: " + kind);
        };
        return fraction * maxRise;
    }

    /** ridge_axis x ⇒ slopes face N/S (ridge along width); z ⇒ slopes face E/W. */
    public static boolean resolveGableAlongDepth(Map<String, Object> params, int width, int depth) {
        return com.formacraft.common.generation.component.util.RoofGeometryContract.ridgeAlongDepth(params,width,depth);
    }

    private void generateHalfBlockGableRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                            int width, int depth, int height, Palette palette,
                                            ComponentFootprintMask footprint, int overhang, boolean ridgeAlongDepth) {
        int across = ridgeAlongDepth ? width : depth;
        int halfSpan = RoofPitchGeometry.halfRun(across);
        var field = com.formacraft.common.generation.component.util.RoofSurfaceField.sample(
                width, depth, baseY, height,
                (x, z) -> allowsRoofCell(footprint, overhang, x - overhang, z - overhang),
                (x, z) -> {
                    int pos = ridgeAlongDepth ? x : z;
                    int ed = Math.min(pos, across - 1 - pos);
                    return StyleRoofGeometry.profile(semantic, ed / (double) halfSpan) * (height - 1);
                },
                com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO);
        Map<String, Object> rawParams = semantic.source() != null ? semantic.source().params() : null;
        var family = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.resolve(
                getBlockForPart(semantic, palette, SemanticPart.ROOF),
                getBlockForPart(semantic, palette, SemanticPart.ROOF_SURFACE),
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.detectAuthority(rawParams),
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(rawParams));
        com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.validateFormAndResolution(
                family, com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK);
        int preClipBlockMaxY = baseY;
        double preClipPhysicalTopMaxY = baseY + 1.0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!field.isOccupied(x, z)) continue;
                var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                        field, x, z, family,
                        com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK);
                int cellY = baseY + dec.rise();
                preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                        cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(), false);
            }
        }
        if (rawParams != null && rawParams.get("component_id") != null) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordExecutionEnvelope(
                    String.valueOf(rawParams.get("component_id")), baseY, height,
                    baseY + height - 1.0, baseY + height - 1.0,
                    field.continuousMaxY(), preClipBlockMaxY, preClipPhysicalTopMaxY);
        }
    }

    private void generateHipRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                 int width, int depth, int height, Palette palette,
                                 ComponentFootprintMask footprint, int overhang) {
        generateHipRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang,
                com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO,
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.INTEGER);
    }

    private void generateHipRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                 int width, int depth, int height, Palette palette,
                                 ComponentFootprintMask footprint, int overhang,
                                 com.formacraft.common.generation.component.util.RoofCornerLift.BoundField cornerField,
                                 com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution resolution) {
        if (isLShapedHipFootprint(footprint)) {
            if (resolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK) {
                throw com.formacraft.common.generation.component.util.RoofGeometryContract.unsupported(
                        "roof_voxel_resolution",
                        com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterSupport.CONDITIONAL,
                        "half_block resolution is not supported on L-shaped HIP roofs");
            }
            generateLShapedHip(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, null);
            return;
        }
        if (resolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK
                && footprint != null && !footprint.isFullyRectangular()) {
            throw com.formacraft.common.generation.component.util.RoofGeometryContract.unsupported(
                    "roof_voxel_resolution",
                    com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "half_block resolution is not supported on non-rectangular/courtyard HIP roofs");
        }
        if (generateCourtyardAnnularRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette,
                footprint, overhang, 0, 0)) {
            return;
        }
        generateHipRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, 0, 0, cornerField, resolution);
    }

    private static boolean isLShapedHipFootprint(ComponentFootprintMask footprint) {
        ResolvedFootprint plan = footprint == null ? null : footprint.footprint();
        return plan != null && plan.shape() == ResolvedFootprint.FootprintShape.RECTANGLE
                && plan.pattern() == ResolvedFootprint.PlanPattern.L_SHAPE && plan.patternSize() > 0
                && Math.min(plan.width(), plan.depth()) > 1;
    }

    private static int lHipMaxRun(int width, int depth, ComponentFootprintMask footprint) {
        return com.formacraft.common.generation.component.util.ResolvedRoofSurface.lHipMaxRun(width, depth, footprint);
    }

    private static void generateLShapedHip(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY,
                                          int baseZ, int width, int depth, int height, Palette palette,
                                          ComponentFootprintMask footprint, int overhang, java.util.function.IntToDoubleFunction authoredRise) {
        var plan = footprint.footprint();
        // Both the inner and outer eaves shift by the same overhang, so the
        // missing corner keeps its dimensions in expanded roof coordinates.
        int cut = Math.min(plan.patternSize(), Math.min(plan.width(), plan.depth()) - 1);
        String corner = plan.lCorner() == null ? "NE" : plan.lCorner();
        boolean cutOnEast = corner.endsWith("E");
        boolean cutOnSouth = corner.startsWith("S");
        int maxRun = lHipMaxRun(width, depth, footprint);
        String fullBlock = resolveFullRoofBlock(semantic, palette);
        String stairs = MaterialBlockFamily.stairs(fullBlock);
        String slab = MaterialBlockFamily.slab(fullBlock);
        String lowerSlab = slab == null ? fullBlock : BlockStateStringUtil.withProperty(slab, "type", "bottom");
        double[] rises;
        if (authoredRise == null) {
            rises = sampleRoofProfile(semantic, maxRun, height - 1);
        } else {
            rises = new double[maxRun + 1];
            for (int distance = 0; distance <= maxRun; distance++)
                rises[distance] = authoredRise.applyAsDouble(distance);
        }
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) continue;
                int fromCornerX = cutOnEast ? width - 1 - x : x;
                int fromCornerZ = cutOnSouth ? depth - 1 - z : z;
                int run = Math.clamp(lHipRun(fromCornerX, fromCornerZ, width, depth, cut), 0, maxRun);
                int rise = com.formacraft.common.generation.component.util.RoofProfile.quantize(rises[run]);
                String surface = fullBlock;
                if (run < maxRun && rise < height - 1) {
                    Direction uphill = null;
                    for (Direction direction : Direction.Type.HORIZONTAL) {
                        int nx = fromCornerX + (cutOnEast ? -direction.getOffsetX() : direction.getOffsetX());
                        int nz = fromCornerZ + (cutOnSouth ? -direction.getOffsetZ() : direction.getOffsetZ());
                        if (lHipRun(nx, nz, width, depth, cut) <= run) continue;
                        if (uphill != null) {
                            // Two rising neighbors meet at the valley, which needs a solid join.
                            uphill = null;
                            break;
                        }
                        uphill = direction;
                    }
                    if (uphill != null) {
                        surface = slopeSurface(fullBlock, lowerSlab, stairs, rises[run], rises[run + 1], uphill.asString());
                    }
                }
                out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + rise, baseZ + z, surface));
            }
        }
    }

    private static int lHipRun(int x, int z, int width, int depth, int cut) {
        return com.formacraft.common.generation.component.util.ResolvedRoofSurface.lHipRun(x, z, width, depth, cut);
    }

    private void generateHipRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                 int width, int depth, int height, Palette palette,
                                 ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ) {
        generateHipRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang,
                fpOffsetX, fpOffsetZ, com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO,
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.INTEGER);
    }

    private void generateHipRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                 int width, int depth, int height, Palette palette,
                                 ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ,
                                 com.formacraft.common.generation.component.util.RoofCornerLift.BoundField cornerField,
                                 com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution resolution) {
        if (width < 3 || depth < 3 || height < 2) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: generateHipRoof has no executable pitched surface");
        }
        if (generateCourtyardAnnularRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette,
                footprint, overhang, fpOffsetX, fpOffsetZ)) {
            return;
        }
        int maxSpan = RoofPitchGeometry.halfRun(Math.min(width,depth));
        boolean fillUnder = wantsStairSurface(semantic.source() != null ? semantic.source().params() : null)
                || (height - 1) < maxSpan * 0.9;
        boolean hasLift = cornerField != null && cornerField.isActive();
        boolean halfBlock = resolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK;
        Map<String, Object> rawParams = semantic.source() != null ? semantic.source().params() : null;
        var formAuthority = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.detectAuthority(rawParams);
        boolean strictAuthority = formAuthority != com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.FormAuthority.FAMILY_FLEXIBLE;
        com.formacraft.common.generation.component.util.RoofSurfaceField field = null;
        com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily family = null;
        if (hasLift || halfBlock || strictAuthority) {
            field = com.formacraft.common.generation.component.util.RoofSurfaceField.sample(
                    width, depth, baseY, height,
                    (cx, cz) -> allowsRoofCell(footprint, overhang, cx - overhang, cz - overhang, fpOffsetX, fpOffsetZ),
                    (cx, cz) -> {
                        int ed = Math.min(Math.min(cx, width - 1 - cx), Math.min(cz, depth - 1 - cz));
                        return com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                semantic, ed / (double) maxSpan) * (height - 1);
                    },
                    cornerField);
            family = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.resolve(
                    getBlockForPart(semantic, palette, SemanticPart.ROOF),
                    getBlockForPart(semantic, palette, SemanticPart.ROOF_SURFACE),
                    formAuthority,
                    com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(rawParams));
            com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.validateFormAndResolution(family, resolution);
        }
        int preClipBlockMaxY = baseY;
        double preClipPhysicalTopMaxY = baseY + 1.0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, fpOffsetX, fpOffsetZ)) {
                    continue;
                }
                if (halfBlock) {
                    var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                            field, x, z, family, resolution);
                    int cellY = baseY + dec.rise();
                    preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                    preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                            cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                    emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(), false);
                    continue;
                }
                if (strictAuthority || (hasLift && field.touchesLiftedZone(x, z))) {
                    var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                            field, x, z, family, resolution);
                    int cellY = baseY + dec.rise();
                    preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                    preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                            cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                    boolean colFill = !dec.suppressDownwardFill() && fillUnder && !dec.surfaceRole().equals("peak_or_tip");
                    emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(), colFill);
                    continue;
                }
                int edgeDistance = Math.min(Math.min(x, width - 1 - x), Math.min(z, depth - 1 - z));
                int rise = com.formacraft.common.generation.component.util.RoofProfile.quantize(
                        com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                semantic, edgeDistance / (double) maxSpan) * (height - 1));
                int inwardRise = edgeDistance < maxSpan
                        ? com.formacraft.common.generation.component.util.RoofProfile.quantize(
                                com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                        semantic, (edgeDistance + 1) / (double) maxSpan) * (height - 1))
                        : rise;
                SemanticPart part = (edgeDistance >= maxSpan) ? SemanticPart.ROOF_SURFACE : SemanticPart.ROOF;
                String block = getBlockForPart(semantic, palette, part);
                if (part == SemanticPart.ROOF) {
                    if (block != null && block.contains("_stairs") && inwardRise <= rise) {
                        // Avoid corrugated stair grooves when 2+ consecutive rows share the same Y.
                        block = slopeFillBlock(block);
                    } else {
                        // Higher half toward ridge (inward), opposite of eave outward.
                        String facing = inwardFacingFromEdges(x, z, width, depth);
                        String shape = isPerimeterCorner(x, z, width, depth)
                                ? cornerOuterShape(x, z, width, depth, facing) : null;
                        block = withStairsFacing(block, facing, shape);
                    }
                }
                int cellY = baseY + rise;
                preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                        cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(block));
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, rise, block, fillUnder && part == SemanticPart.ROOF);
            }
        }
        if (field != null && rawParams != null && rawParams.get("component_id") != null) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordExecutionEnvelope(
                    String.valueOf(rawParams.get("component_id")), baseY, height,
                    baseY + height - 1.0, baseY + height - 1.0,
                    field.continuousMaxY(), preClipBlockMaxY, preClipPhysicalTopMaxY);
        }
    }

    private void generateXieshanRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                     int width, int depth, int height, Palette palette,
                                     ComponentFootprintMask footprint, int overhang) {
        generateXieshanRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, 0, 0);
    }

    private void generateXieshanRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                     int width, int depth, int height, Palette palette,
                                     ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ) {
        if (width < 3 || depth < 3 || height < 2) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: XIESHAN requires both spans and rise >= 2");
        }
        boolean ridgeAlongDepth = resolveGableAlongDepth(semantic.source().params(),width,depth);
        int across = ridgeAlongDepth ? width : depth;
        int spanAcross = RoofPitchGeometry.halfRun(across);
        int ridgeInset = RoofPitchGeometry.xieshanEndRun(ridgeAlongDepth?depth:width);
        int maxRise = height - 1;

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, fpOffsetX, fpOffsetZ)) {
                    continue;
                }
                int axis = ridgeAlongDepth ? x : z;
                int edgeDistance = Math.min(axis, across - 1 - axis);
                int distAcross = Math.max(0, spanAcross - edgeDistance);
                int riseAcross = com.formacraft.common.generation.component.util.RoofProfile.quantize(com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                        semantic, 1.0 - distAcross / (double) spanAcross) * maxRise);
                if (riseAcross < 0) continue;

                int distAlong = ridgeAlongDepth ? Math.min(z, depth - 1 - z) : Math.min(x, width - 1 - x);
                int riseAlong;
                if (distAlong >= ridgeInset) {
                    riseAlong = maxRise;
                } else {
                    riseAlong = com.formacraft.common.generation.component.util.RoofProfile.quantize(com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                            semantic, distAlong / (double) ridgeInset) * maxRise);
                }

                int rise = Math.min(riseAcross, riseAlong);
                if (rise < 0) continue;
                SemanticPart part = (rise >= maxRise && distAcross == 0 && distAlong >= ridgeInset)
                        ? SemanticPart.ROOF_SURFACE
                        : SemanticPart.ROOF;
                String block = getBlockForPart(semantic, palette, part);
                if (part == SemanticPart.ROOF) {
                    // Higher half toward ridge: mid-span like gable; hip ends use inward nearest-edge.
                    String facing = isPerimeterCorner(x, z, width, depth) || distAlong < ridgeInset
                            ? inwardFacingFromEdges(x, z, width, depth)
                            : gableRidgeFacing(ridgeAlongDepth, x, z, width, depth);
                    String shape = isPerimeterCorner(x, z, width, depth)
                            ? cornerOuterShape(x, z, width, depth, facing) : null;
                    block = withStairsFacing(block, facing, shape);
                }
                boolean fillUnder = wantsStairSurface(semantic.source() != null ? semantic.source().params() : null)
                        || maxRise < spanAcross * 0.9;
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, rise, block, fillUnder && part == SemanticPart.ROOF);
            }
        }
    }

    private static int resolveOverhang(SemanticComponent semantic, RoofTypeKind roofType,
                                       Map<String,Object> params, String styleProfile) {
        Component c = semantic.source();
        int overhang = ComponentParamParsers.intParam(params, ComponentParamParsers.keysFor("overhang"));
        if (overhang < 0) throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: overhang must not be negative");
        boolean authoredOverhang = java.util.Arrays.stream(ComponentParamParsers.keysFor("overhang"))
                .anyMatch(params::containsKey);
        if (!params.containsKey("roof_pitch_degrees") && !authoredOverhang && (roofType == RoofTypeKind.XUANSHAN || roofType == RoofTypeKind.JUANPENG_XUANSHAN) && overhang <= 0) {
            overhang = 2;
        } else if (!params.containsKey("roof_pitch_degrees") && !authoredOverhang && roofType == RoofTypeKind.XIESHAN && overhang <= 0) {
            overhang = 1;
        } else if (!params.containsKey("roof_pitch_degrees") && !authoredOverhang && roofType == RoofTypeKind.HIP && overhang <= 0
                && (isAsianStyleProfile(styleProfile) || hasRoofFeature(c, semantic, "flying_eaves", "flying eaves", "飞檐", "重檐"))) {
            // East-asian hip roofs read incomplete without a one-block eave strip.
            overhang = 1;
        }
        if (!params.containsKey("roof_pitch_degrees") && !authoredOverhang && hasRoofFeature(c, semantic, "flying_eaves", "flying eaves", "飞檐")) {
            int minOverhang = (roofType == RoofTypeKind.XIESHAN || roofType == RoofTypeKind.XUANSHAN) ? 3 : 2;
            overhang = Math.max(overhang, minOverhang);
        }
        return overhang;
    }

    public record DoubleEaveLayout(int width, int depth, int height, int overhang) {
        public int upperHeight() { return Math.max(2, height / 2); }
        public int inset() {
            int span = Math.min(width, depth);
            return Math.min(Math.max(2, span / 4), (span - 3) / 2);
        }
    }

    /** Resolve the same style defaults and material-driven rise used in generation. */
    public static DoubleEaveLayout doubleEaveLayout(SemanticComponent semantic, RoofTypeKind kind,
                                                     Map<String,Object> params) {
        semantic = semantic.withMergedParams(params);
        var d = semantic.source().dimensions();
        int hang = resolveOverhang(semantic,kind,params,getStyleProfile(semantic));
        int rise = RoofPitchGeometry.resolveRise(kind,d.width(),d.depth(),d.height(),params);
        rise = normalizeStairRoofRise(rise,d.width(),d.depth(),kind,params,
                resolveGableAlongDepth(params,d.width(),d.depth()));
        return new DoubleEaveLayout(RoofPitchGeometry.expandedSpan(d.width(),hang),
                RoofPitchGeometry.expandedSpan(d.depth(),hang),rise,hang);
    }

    public static int[] skirtLevels(SemanticComponent semantic, int inset, int baseY, int midY) {
        int[] levels = new int[inset+1];
        for (int i=0;i<inset-1;i++) {
            double fraction = StyleRoofGeometry.profile(semantic, (double)i / (inset-1));
            levels[i] = baseY + com.formacraft.common.generation.component.util.RoofProfile.quantize(fraction*(midY-baseY));
        }
        levels[inset-1] = levels[inset] = midY;
        return levels;
    }

    private void generateDoubleEaveRoof(List<BlockPatch> out, SemanticComponent semantic, RoofTypeKind roofType, int baseX, int baseY,
                                        int baseZ, int width, int depth, int height, Palette palette,
                                        ComponentFootprintMask footprint, int overhang, boolean ridgeAlongDepth) {
        var layout = new DoubleEaveLayout(width,depth,height,overhang);
        int upperHeight = layout.upperHeight();
        int upperInset = layout.inset();
        int upperWidth = width - upperInset * 2;
        int upperDepth = depth - upperInset * 2;
        var lower = com.formacraft.common.generation.component.util.RoofLayerFrame.of(baseX, baseZ, width, depth, overhang);
        var upper = com.formacraft.common.generation.component.util.RoofLayerFrame.inset(lower, upperInset, upperWidth, upperDepth);
        int upperBaseY = baseY + height - upperHeight;
        emitLowerSkirt(out, semantic, palette, footprint, lower, upperInset, baseY, upperBaseY-1);
        int upperStart = out.size();
        switch (roofType) {
            case XIESHAN -> {
                generateXieshanRoof(out, semantic, upper.worldBaseX(), upperBaseY, upper.worldBaseZ(),
                        upper.width(), upper.depth(), upperHeight, palette, footprint, overhang,
                        upper.originOffsetX(), upper.originOffsetZ());
            }
            case XUANSHAN, GABLE, DOUBLE_GABLE -> {
                generateGableRoof(out, semantic, upper.worldBaseX(), upperBaseY, upper.worldBaseZ(),
                        upper.width(), upper.depth(), upperHeight, palette, footprint, overhang,
                        upper.originOffsetX(), upper.originOffsetZ(), ridgeAlongDepth);
            }
            case HIP -> {
                generateHipRoof(out, semantic, upper.worldBaseX(), upperBaseY, upper.worldBaseZ(),
                        upper.width(), upper.depth(), upperHeight, palette, footprint, overhang,
                        upper.originOffsetX(), upper.originOffsetZ());
            }
            default -> throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: unsupported double eave " + roofType);
        }

        // Seal only the upper tier: using the lower skirt as a neighbor would fill the waist.
        sealSlopeRisers(out.subList(upperStart,out.size()),upper,upperBaseY,false);
    }

    /** Four-sided lower skirt, ending in the outward lip and the upper-tier seat. */
    private void emitLowerSkirt(List<BlockPatch> out, SemanticComponent semantic, Palette palette,
                                ComponentFootprintMask footprint,
                                com.formacraft.common.generation.component.util.RoofLayerFrame lower,
                                int inset, int baseY, int midY) {
        String slope = getBlockForPart(semantic, palette, SemanticPart.ROOF);
        String seat = getBlockForPart(semantic, palette, SemanticPart.ROOF_SURFACE);
        if (seat.contains("_slab")) seat = BlockStateStringUtil.withProperty(seat,"type","top");
        int width=lower.width(), depth=lower.depth();
        String backing = slopeFillBlock(slope);
        int[] levels = skirtLevels(semantic, inset, baseY, midY);
        for (int x=0;x<width;x++) for (int z=0;z<depth;z++) {
            int ring = Math.min(Math.min(x,width-1-x), Math.min(z,depth-1-z));
            if (ring>inset || !allowsRoofCell(footprint,lower.overhang(),lower.footprintLocalX(x),lower.footprintLocalZ(z))) continue;
            int wx=lower.worldBaseX()+x, wz=lower.worldBaseZ()+z;
            int bottom=ring==0 ? baseY : levels[ring-1];
            for (int y=bottom;y<levels[ring];y++)
                out.add(new BlockPatch(BlockPatch.PLACE,wx,y,wz,backing));
            String surface=seat;
            if (ring<inset) {
                int lx=x-ring, lz=z-ring, w=width-2*ring, d=depth-2*ring;
                String facing=inwardFacingFromEdges(lx,lz,w,d);
                String shape=isPerimeterCorner(lx,lz,w,d) ? cornerOuterShape(lx,lz,w,d,facing) : null;
                surface=withStairsFacing(slope,facing,shape);
            }
            out.add(new BlockPatch(BlockPatch.PLACE,wx,levels[ring],wz,surface));
        }
    }

    /**
     * Stairs block id with horizontal facing. Merges into existing properties
     * (keeps {@code half}/{@code shape}/{@code waterlogged}) via {@link BlockStateStringUtil#withFacing}.
     */
    static String withStairsFacing(String blockId, String facing) {
        return withStairsFacing(blockId, facing, null);
    }

    static String withStairsFacing(String blockId, String facing, String shape) {
        if (blockId == null || facing == null || facing.isBlank()) return blockId;
        String lower = blockId.toLowerCase(java.util.Locale.ROOT);
        if (!lower.contains("stairs")) return blockId;
        String base = blockId.contains(":") ? blockId.trim() : "minecraft:" + blockId.trim();
        String out = com.formacraft.common.component.transform.BlockStateStringUtil.withFacing(base, facing);
        if (shape != null && !shape.isBlank()) {
            out = com.formacraft.common.component.transform.BlockStateStringUtil.withProperty(out, "shape", shape);
        }
        return out;
    }

    /** Cardinal facing toward the nearest roof edge (outward / downslope). */
    static String outwardFacingFromEdges(int x, int z, int width, int depth) {
        int dW = x;
        int dE = Math.max(0, width - 1 - x);
        int dN = z;
        int dS = Math.max(0, depth - 1 - z);
        int min = Math.min(Math.min(dW, dE), Math.min(dN, dS));
        boolean ns = dN == min || dS == min;
        boolean ew = dW == min || dE == min;
        // 45° hip corners: prefer E/W so miter pairs are not all forced north/south.
        if (ns && ew) {
            if (dW == min) return "west";
            if (dE == min) return "east";
        }
        if (dN == min) return "north";
        if (dS == min) return "south";
        if (dW == min) return "west";
        return "east";
    }

    /** Stair facing toward the ridge (Minecraft higher-half direction). */
    static String inwardFacingFromEdges(int x, int z, int width, int depth) {
        return oppositeFacing(outwardFacingFromEdges(x, z, width, depth));
    }

    static String oppositeFacing(String facing) {
        if (facing == null) return null;
        return switch (facing.toLowerCase(java.util.Locale.ROOT)) {
            case "north" -> "south";
            case "south" -> "north";
            case "east" -> "west";
            case "west" -> "east";
            default -> facing;
        };
    }

    static boolean isPerimeterCorner(int x, int z, int width, int depth) {
        boolean xEdge = x == 0 || x == width - 1;
        boolean zEdge = z == 0 || z == depth - 1;
        return xEdge && zEdge && width >= 2 && depth >= 2;
    }

    /**
     * Outer miter shape for hip/xieshan corner stairs (Minecraft outer_left / outer_right).
     * Facing is the higher-half axis (toward ridge / inward).
     */
    static String cornerOuterShape(int x, int z, int width, int depth, String facing) {
        if (facing == null || !isPerimeterCorner(x, z, width, depth)) return null;
        boolean north = z == 0;
        boolean south = z == depth - 1;
        boolean west = x == 0;
        boolean east = x == width - 1;
        // Mirror of the outward-facing table: inward facing swaps left/right.
        return switch (facing.toLowerCase(java.util.Locale.ROOT)) {
            case "west" -> north ? "outer_left" : "outer_right";
            case "east" -> north ? "outer_right" : "outer_left";
            case "north" -> west ? "outer_right" : "outer_left";
            case "south" -> west ? "outer_left" : "outer_right";
            default -> null;
        };
    }

    static String gableOutwardFacing(boolean alongDepth, int x, int z, int width, int depth) {
        if (alongDepth) {
            int mid = Math.max(0, (width - 1) / 2);
            return x <= mid ? "west" : "east";
        }
        int mid = Math.max(0, (depth - 1) / 2);
        return z <= mid ? "north" : "south";
    }

    /** Higher half toward the ridge for gable/xuanshan pitches. */
    static String gableRidgeFacing(boolean alongDepth, int x, int z, int width, int depth) {
        return oppositeFacing(gableOutwardFacing(alongDepth, x, z, width, depth));
    }

    private void generatePyramidRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                     int width, int depth, int height, Palette palette,
                                     ComponentFootprintMask footprint, int overhang) {
        generatePyramidRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang,
                com.formacraft.common.generation.component.util.RoofCornerLift.BoundField.ZERO,
                com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.INTEGER);
    }

    private void generatePyramidRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                     int width, int depth, int height, Palette palette,
                                     ComponentFootprintMask footprint, int overhang,
                                     com.formacraft.common.generation.component.util.RoofCornerLift.BoundField cornerField,
                                     com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution resolution) {
        if (footprint != null && footprint.footprint() != null
                && footprint.footprint().shape()
                == com.formacraft.common.generation.component.util.ResolvedFootprint.FootprintShape.HEXAGON) {
            if (resolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK) {
                throw com.formacraft.common.generation.component.util.RoofGeometryContract.unsupported(
                        "roof_voxel_resolution",
                        com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterSupport.CONDITIONAL,
                        "half_block resolution is not supported on hexagonal PYRAMID roofs");
            }
            generateHexagonPyramidRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette,
                    footprint, overhang);
            return;
        }
        // Other footprint masks retain four-plane MASKED execution, not a claim
        // of native eight-facet or arbitrary-polygon roof geometry.
        if (width < 3 || depth < 3 || height < 2)
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: pyramid needs two runs and an apex");
        // Four planes converge at the actual center for unequal spans as well;
        // HIP's equal-distance field instead produces a long ridge on rectangles.
        boolean fillUnder = wantsStairSurface(semantic.source().params())
                || height-1 < Math.max(1,(Math.min(width,depth)-1)/2)*.9;
        boolean hasLift = cornerField != null && cornerField.isActive();
        boolean halfBlock = resolution == com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.Resolution.HALF_BLOCK;
        Map<String, Object> rawParams = semantic.source() != null ? semantic.source().params() : null;
        var formAuthority = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.detectAuthority(rawParams);
        boolean strictAuthority = formAuthority != com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.FormAuthority.FAMILY_FLEXIBLE;
        double halfW = RoofPitchGeometry.halfRun(width);
        double halfD = RoofPitchGeometry.halfRun(depth);
        com.formacraft.common.generation.component.util.RoofSurfaceField field = null;
        com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily family = null;
        if (hasLift || halfBlock || strictAuthority) {
            field = com.formacraft.common.generation.component.util.RoofSurfaceField.sample(
                    width, depth, baseY, height,
                    (cx, cz) -> allowsRoofCell(footprint, overhang, cx - overhang, cz - overhang, 0, 0),
                    (cx, cz) -> {
                        double tx = Math.min(cx, width - 1 - cx) / halfW;
                        double tz = Math.min(cz, depth - 1 - cz) / halfD;
                        return com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                                semantic, Math.min(tx, tz)) * (height - 1);
                    },
                    cornerField);
            family = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.resolve(
                    getBlockForPart(semantic, palette, SemanticPart.ROOF),
                    getBlockForPart(semantic, palette, SemanticPart.ROOF_SURFACE),
                    formAuthority,
                    com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily.rawAuthoredRoofBlock(rawParams));
            com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.validateFormAndResolution(family, resolution);
        }
        int preClipBlockMaxY = baseY;
        double preClipPhysicalTopMaxY = baseY + 1.0;
        for(int x=0;x<width;x++) for(int z=0;z<depth;z++) {
            if (!allowsRoofCell(footprint,overhang,x-overhang,z-overhang,0,0)) continue;
            if (halfBlock) {
                var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                        field, x, z, family, resolution);
                int cellY = baseY + dec.rise();
                preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                        cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(), false);
                continue;
            }
            if (strictAuthority || (hasLift && field.touchesLiftedZone(x, z))) {
                var dec = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.decide(
                        field, x, z, family, resolution);
                int cellY = baseY + dec.rise();
                preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
                preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                        cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(dec.blockState()));
                boolean colFill = !dec.suppressDownwardFill() && fillUnder && !dec.surfaceRole().equals("peak_or_tip");
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, dec.rise(), dec.blockState(), colFill);
                continue;
            }
            double tx=Math.min(x,width-1-x)/halfW;
            double tz=Math.min(z,depth-1-z)/halfD;
            int rise=com.formacraft.common.generation.component.util.RoofProfile.quantize(
                    com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                            semantic, Math.min(tx, tz)) * (height - 1));
            boolean topBand=rise==height-1;
            String block=getBlockForPart(semantic,palette,topBand?SemanticPart.ROOF_SURFACE:SemanticPart.ROOF);
            if(!topBand) {
                String facing=tx<tz?(x<width/2?"east":"west"):(z<depth/2?"south":"north");
                block=withStairsFacing(block,facing,isPerimeterCorner(x,z,width,depth)?cornerOuterShape(x,z,width,depth,facing):null);
            }
            int cellY = baseY + rise;
            preClipBlockMaxY = Math.max(preClipBlockMaxY, cellY);
            preClipPhysicalTopMaxY = Math.max(preClipPhysicalTopMaxY,
                    cellY + com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.physicalTopOffset(block));
            emitSlopeColumn(out,baseX+x,baseY,baseZ+z,rise,block,fillUnder && !topBand);
        }
        if (field != null && rawParams != null && rawParams.get("component_id") != null) {
            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordExecutionEnvelope(
                    String.valueOf(rawParams.get("component_id")), baseY, height,
                    baseY + height - 1.0, baseY + height - 1.0,
                    field.continuousMaxY(), preClipBlockMaxY, preClipPhysicalTopMaxY);
        }
    }

    /**
     * Six-slope 攒尖: rise follows inward normal distance to the hexagon perimeter
     * (not AABB Chebyshev), so six facets converge at the center apex.
     */
    private void generateHexagonPyramidRoof(List<BlockPatch> out, SemanticComponent semantic,
                                            int baseX, int baseY, int baseZ,
                                            int width, int depth, int height, Palette palette,
                                            ComponentFootprintMask footprint, int overhang) {
        if (width < 3 || depth < 3 || height < 2) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: hexagonal pyramid has no executable pitched surface");
        }
        boolean fillUnder = wantsStairSurface(semantic.source() != null ? semantic.source().params() : null)
                || height >= 3;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, 0, 0)) {
                    continue;
                }
                // Six facets: distance to hex perimeter (not AABB Chebyshev).
                double apex = com.formacraft.common.generation.component.util.ResolvedFootprint
                        .hexagonApexFactor(x, z, width, depth);
                int rise = com.formacraft.common.generation.component.util.RoofProfile.quantize(com.formacraft.common.generation.component.util.StyleRoofGeometry.profile(
                        semantic, apex) * (height - 1));
                boolean nearApex = apex >= 0.85;
                SemanticPart part = nearApex ? SemanticPart.ROOF_SURFACE : SemanticPart.ROOF;
                String block = getBlockForPart(semantic, palette, part);
                if (part == SemanticPart.ROOF) {
                    String facing = hexagonInwardFacing(x, z, width, depth);
                    block = withStairsFacing(block, facing);
                }
                emitSlopeColumn(out, baseX + x, baseY, baseZ + z, rise, block, fillUnder && part == SemanticPart.ROOF);
            }
        }
    }

    /** Stair facing toward the hexagon center (higher half), using dominant axis. */
    static String hexagonInwardFacing(int x, int z, int width, int depth) {
        double cx = (width - 1) / 2.0;
        double cz = (depth - 1) / 2.0;
        double dx = cx - x;
        double dz = cz - z;
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? "east" : "west";
        }
        return dz >= 0 ? "south" : "north";
    }

    private void generateConeRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                  int width, int depth, int height,
                                  Palette palette, boolean dome,
                                  ComponentFootprintMask footprint, int overhang, int drumHeight) {
        var params = semantic.source().params();
        DomeProfile domeProfile = dome ? resolveDomeProfile(semantic.source(), params) : DomeProfile.LEGACY;
        int openingRadius = dome ? domeDetailInteger(params, "dome_oculus_radius", Integer.MAX_VALUE) : 0;
        String openingGlass = dome ? domeOculusGlass(params, openingRadius) : null;
        String openingError = "E_ROOF_GEOMETRY_INVALID: dome_oculus_radius must leave a complete roof rim";
        if (drumHeight > 0 && (Math.min(width, depth) < 3 || drumHeight > height - 2)) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: dome_drum_height requires a footprint "
                    + "of at least 3x3 and must leave at least two layers for the dome cap");
        }
        if (width < 2 || depth < 2 || height < 2) {
            if (openingRadius > 0) throw new IllegalArgumentException(openingError);
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: cone/dome has no executable cap");
        }
        int capRise = height - drumHeight - 1;
        int[][] capColumns = drumHeight > 0 || openingRadius > 0 ? new int[width][depth] : null;
        double openingRadiusSquared = (double) openingRadius * openingRadius;
        int ribCount = dome ? domeDetailInteger(params, "dome_rib_count", 32) : 0;
        double ribSpacing = ribCount > 0 ? 2 * Math.PI / ribCount : 0;
        String ribBlock = null;
        if (ribCount > 0) {
            String ribMaterial = getParamString(params, "dome_rib_block");
            if (ribMaterial == null) ribMaterial = getBlockForPart(semantic, palette, SemanticPart.WALL_ACCENT);
            ribBlock = slopeFillBlock(ribMaterial);
        }
        double cx = (width - 1) / 2.0;
        double cz = (depth - 1) / 2.0;
        double radius = Math.max(1.0, Math.min(width, depth) / 2.0);
        String authoredType = getParamString(semantic.source().params(), "roof_type", "roofType");
        boolean faceted = dome && authoredType != null && java.util.Set.of("polyhedral_dome","faceted_dome","polygonal_dome")
                .contains(authoredType.toLowerCase(java.util.Locale.ROOT));
        int facets = Math.max(4,Math.min(32,ComponentParamParsers.intParam(semantic.source().params(),8,"segments","dome_segments")));
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) {
                    continue;
                }
                double dx = x - cx;
                double dz = z - cz;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (faceted) {
                    double plane = 0;
                    for (int face=0;face<facets;face++) {
                        double angle=2*Math.PI*face/facets;
                        plane=Math.max(plane,dx*Math.cos(angle)+dz*Math.sin(angle));
                    }
                    dist=plane/Math.cos(Math.PI/facets);
                }
                if (dist > radius + 0.25) {
                    continue;
                }
                double t = Math.max(0.0, 1.0 - (dist / radius));
                double normalizedRadius = Math.clamp(dist / radius, 0.0, 1.0);
                double curve = t;
                if (dome) {
                    curve = switch (domeProfile) {
                        case LEGACY -> Math.sqrt(t);
                        case HEMISPHERE -> Math.sqrt(Math.max(0, 1 - normalizedRadius * normalizedRadius));
                        // Two circular arcs meet with a finite slope at the apex.
                        case POINTED -> Math.sqrt((1 - normalizedRadius) * (2 + normalizedRadius) / 2);
                    };
                }
                int rise = (int) Math.round(curve * capRise);
                // Record the original cap footprint so the oculus never becomes an inner drum wall.
                if (capColumns != null) capColumns[x][z] = rise + 1;
                boolean opening = openingRadius > 0 && dx * dx + dz * dz <= openingRadiusSquared;
                if (opening && openingGlass == null) continue;
                SemanticPart part = (dist <= 0.5) ? SemanticPart.ROOF_SURFACE : SemanticPart.ROOF;
                String block;
                if (opening) {
                    block = openingGlass;
                } else {
                    block = ribBlock != null && part != SemanticPart.ROOF_SURFACE && intersectsDomeRib(dx, dz, ribSpacing)
                            ? ribBlock : getBlockForPart(semantic, palette, part);
                    if (part == SemanticPart.ROOF && dist > 0.5) {
                        double inwardDist = Math.max(0.0, dist - 1.0);
                        double inwardNorm = radius > 0 ? Math.min(1.0, inwardDist / radius) : 0.0;
                        double inwardCurve = !dome ? Math.max(0.0, 1.0 - inwardNorm) : switch (domeProfile) {
                            case LEGACY -> Math.pow(1.0 - inwardNorm * inwardNorm, 0.5);
                            case HEMISPHERE -> Math.sqrt(Math.max(0, 1 - inwardNorm * inwardNorm));
                            case POINTED -> Math.sqrt((1 - inwardNorm) * (2 + inwardNorm) / 2);
                        };
                        int inwardRise = (int) Math.round(inwardCurve * capRise);
                        if (block != null && block.contains("_stairs") && inwardRise <= rise) {
                            // Avoid corrugated concentric stair grooves on flat dome crowns / shallow runs.
                            block = slopeFillBlock(block);
                        } else {
                            // Radial stairs: higher half toward the apex (dome centre).
                            block = withStairsFacing(block, hexagonInwardFacing(x, z, width, depth));
                        }
                    }
                }
                boolean fillUnder = dome && (wantsStairSurface(params)
                        || capRise < Math.max(2, (int) (radius * 0.65)));
                if (fillUnder && part == SemanticPart.ROOF && !opening) {
                    emitSlopeColumn(out, baseX + x, baseY + drumHeight, baseZ + z, rise, block, true);
                } else {
                    out.add(new BlockPatch(
                            BlockPatch.PLACE,
                            baseX + x,
                            baseY + drumHeight + rise,
                            baseZ + z,
                            block
                    ));
                }
            }
        }
        // Thin LEGACY shells can jump >1 between adjacent columns; thicken only the taller
        // column downward so slope rows touch — never solid-fill the hollow interior.
        if (dome) {
            sealDomeAdjacentSteps(out, baseX, baseY + drumHeight, baseZ, width, depth,
                    resolveFullRoofBlock(semantic, palette));
        }
        if (openingRadius > 0 && !hasDomeOculusRim(capColumns, cx, cz, openingRadiusSquared)) {
            throw new IllegalArgumentException(openingError);
        }
        if (drumHeight > 0) {
            String drumMaterial = getParamString(semantic.source().params(), "dome_drum_block");
            if (drumMaterial == null) drumMaterial = getBlockForPart(semantic, palette, SemanticPart.WALL);
            emitDomeDrum(out, baseX, baseY, baseZ, capColumns, drumHeight, slopeFillBlock(drumMaterial),
                    resolveFullRoofBlock(semantic, palette));
        }
    }

    /**
     * When adjacent dome surface columns differ by more than one block, place fill under the
     * taller surface until the columns share a one-block stair contact. Leaves the interior void.
     */
    private static void sealDomeAdjacentSteps(
            List<BlockPatch> out, int baseX, int baseY, int baseZ,
            int width, int depth, String surfaceBlock) {
        if (out == null || out.isEmpty() || width <= 0 || depth <= 0) return;
        int[][] maxRise = new int[width][depth];
        for (int x = 0; x < width; x++) {
            java.util.Arrays.fill(maxRise[x], Integer.MIN_VALUE);
        }
        for (BlockPatch patch : out) {
            if (!GeneratedSurfaceCapture.occupied(patch)) continue;
            int lx = patch.dx() - baseX;
            int lz = patch.dz() - baseZ;
            if (lx < 0 || lz < 0 || lx >= width || lz >= depth || patch.dy() < baseY) continue;
            maxRise[lx][lz] = Math.max(maxRise[lx][lz], patch.dy() - baseY);
        }
        String fill = slopeFillBlock(surfaceBlock);
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (maxRise[x][z] == Integer.MIN_VALUE) continue;
                for (int[] delta : new int[][]{{1, 0}, {0, 1}}) {
                    int nx = x + delta[0];
                    int nz = z + delta[1];
                    if (nx >= width || nz >= depth || maxRise[nx][nz] == Integer.MIN_VALUE) continue;
                    int a = maxRise[x][z];
                    int b = maxRise[nx][nz];
                    if (Math.abs(a - b) <= 1) continue;
                    int lo = Math.min(a, b);
                    int hi = Math.max(a, b);
                    int tx = a > b ? x : nx;
                    int tz = a > b ? z : nz;
                    for (int y = lo + 1; y < hi; y++) {
                        out.add(new BlockPatch(BlockPatch.PLACE, baseX + tx, baseY + y, baseZ + tz, fill));
                    }
                }
            }
        }
    }

    private static DomeProfile resolveDomeProfile(Component component, Map<String, Object> params) {
        RoofTypeKind kind = RoofTypeCatalog.extractExplicitType(component, params)
                .flatMap(RoofTypeCatalog::parseExplicit).orElse(RoofTypeKind.DOME);
        DomeProfile required = switch (kind) {
            case HEMISPHERICAL_DOME -> DomeProfile.HEMISPHERE;
            case POINTED_DOME -> DomeProfile.POINTED;
            default -> DomeProfile.LEGACY;
        };
        String raw = getParamString(params, "dome_profile");
        if (raw == null) return required;
        DomeProfile profile;
        try {
            profile = DomeProfile.valueOf(raw.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "E_ROOF_GEOMETRY_INVALID: dome_profile must be legacy, hemisphere or pointed", e);
        }
        if (required != DomeProfile.LEGACY && profile != required) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: dome_profile conflicts with the explicit roof_type");
        }
        return profile;
    }

    private static String domeOculusGlass(Map<String, Object> params, int radius) {
        String raw = getParamString(params, "dome_oculus_glass_block");
        if (raw == null) return null;
        String block = raw.contains(":") ? raw : "minecraft:" + raw;
        var id = net.minecraft.util.Identifier.tryParse(block);
        if (radius < 1 || id == null || !net.minecraft.registry.Registries.BLOCK.containsId(id)
                || !(id.getPath().equals("glass") || id.getPath().equals("tinted_glass")
                || id.getPath().endsWith("_stained_glass"))) {
            throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: dome_oculus_glass_block requires "
                    + "a positive dome_oculus_radius and a registered glass block");
        }
        return id.toString();
    }

    private static boolean hasDomeOculusRim(int[][] capColumns, double cx, double cz, double radiusSquared) {
        int width = capColumns.length;
        int depth = capColumns[0].length;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double dx = x - cx;
                double dz = z - cz;
                if (dx * dx + dz * dz > radiusSquared) continue;
                if (x == 0 || x == width - 1 || z == 0 || z == depth - 1) return false;
                for (int nx = x - 1; nx <= x + 1; nx++) {
                    for (int nz = z - 1; nz <= z + 1; nz++) {
                        if (capColumns[nx][nz] == 0) return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean intersectsDomeRib(double dx, double dz, double spacing) {
        double ray = Math.round(Math.atan2(dz, dx) / spacing) * spacing;
        double cos = Math.cos(ray);
        double sin = Math.sin(ray);
        double halfCell = 0.5 * (Math.abs(cos) + Math.abs(sin)) + 1e-9;
        double distance = Math.abs(dx * sin - dz * cos);
        // Include a cell when the rib crosses its unit square, including diagonal joins.
        return distance <= halfCell && dx * cos + dz * sin >= -halfCell;
    }

    private static int domeDetailInteger(Map<String, Object> params, String key, int max) {
        String raw = getParamString(params, key);
        if (raw == null) return 0;
        String error = "E_ROOF_GEOMETRY_INVALID: " + key + " must be a whole number from 0 through " + max;
        try {
            double value = Double.parseDouble(raw);
            if (value >= 0 && value <= max && value == Math.rint(value)) return (int) value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(error, e);
        }
        throw new IllegalArgumentException(error);
    }

    private static void emitDomeDrum(List<BlockPatch> out, int baseX, int baseY, int baseZ,
                                     int[][] capColumns, int height, String drumBlock, String roofBlock) {
        int width = capColumns.length;
        int depth = capColumns[0].length;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int column = capColumns[x][z];
                if (column == 0) continue;
                if (x > 0 && x < width - 1 && z > 0 && z < depth - 1
                        && capColumns[x - 1][z] > 0 && capColumns[x + 1][z] > 0
                        && capColumns[x][z - 1] > 0 && capColumns[x][z + 1] > 0) continue;
                // At quantized edges the cap may start above the springing plane.
                for (int y = 0; y < height + column - 1; y++) {
                    out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + y, baseZ + z,
                            y < height ? drumBlock : roofBlock));
                }
            }
        }
    }

    private void generateMansardRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                     int width, int depth, int height, Palette palette,
                                     ComponentFootprintMask footprint, int overhang,
                                     ComponentRoofSpecialtyDecorator.MansardProfile profile) {
        if (width < 2 || depth < 2 || height < 2) {
            generateFlatRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang);
            return;
        }
        if (isLShapedHipFootprint(footprint)) {
            generateLShapedHip(out, semantic, baseX, baseY, baseZ, width, depth, height, palette,
                    footprint, overhang, profile::continuousRiseAt);
            return;
        }
        int maxSpan = RoofPitchGeometry.halfRun(Math.min(width,depth));
        String fullBlock = resolveFullRoofBlock(semantic, palette);
        String stairs = MaterialBlockFamily.stairs(fullBlock);
        String slab = MaterialBlockFamily.slab(fullBlock);
        String lowerSlab = slab == null ? fullBlock : BlockStateStringUtil.withProperty(slab, "type", "bottom");
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang)) {
                    continue;
                }
                int fromX = Math.min(x, width - 1 - x);
                int fromZ = Math.min(z, depth - 1 - z);
                int dist = Math.min(fromX, fromZ);
                double rise = profile.continuousRiseAt(dist);
                int blockRise = com.formacraft.common.generation.component.util.RoofProfile.quantize(rise);
                String surface = fullBlock;
                if (dist < maxSpan && blockRise < height - 1 && fromX != fromZ) {
                    String facing = fromX < fromZ ? (x < width / 2 ? "east" : "west")
                            : (z < depth / 2 ? "south" : "north");
                    surface = slopeSurface(fullBlock, lowerSlab, stairs, rise, profile.continuousRiseAt(dist + 1), facing);
                }
                out.add(new BlockPatch(BlockPatch.PLACE, baseX + x, baseY + blockRise, baseZ + z, surface));
            }
        }
    }

    /**
     * 生成平屋顶
     */
    private void generateFlatRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                  int width, int depth, int height, Palette palette,
                                  ComponentFootprintMask footprint, int overhang) {
        generateFlatRoof(out, semantic, baseX, baseY, baseZ, width, depth, height, palette, footprint, overhang, 0, 0);
    }

    private void generateFlatRoof(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                                  int width, int depth, int height, Palette palette,
                                  ComponentFootprintMask footprint, int overhang, int fpOffsetX, int fpOffsetZ) {
        // A flat roof is a plate at its attachment plane, not a floating sheet
        // lifted by the pitched-roof height budget.
        int topY = 0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!allowsRoofCell(footprint, overhang, x - overhang, z - overhang, fpOffsetX, fpOffsetZ)) {
                    continue;
                }
                SemanticPart part = SemanticPart.ROOF_SURFACE;
                String block = getBlockForPart(semantic, palette, part);
                
                out.add(new BlockPatch(
                        BlockPatch.PLACE,
                        baseX + x,
                        baseY + topY,
                        baseZ + z,
                        block
                ));
            }
        }
    }

    private void addEaveLayer(List<BlockPatch> out, SemanticComponent semantic, int baseX, int baseY, int baseZ,
                              int width, int depth, Palette palette, int outset,
                              ComponentFootprintMask footprint, int overhang) {
        if (width < 1 || depth < 1 || outset <= 0) {
            return;
        }
        String block = getBlockForPart(semantic, palette, SemanticPart.ROOF);
        if (footprint != null) {
            // Place eaves along true exterior and courtyard rims, not only the AABB box.
            var placed = new java.util.HashSet<net.minecraft.util.math.BlockPos>();
            for (var edge : footprint.boundaryEdges()) {
                for (int step = 1; step <= outset; step++) {
                    int localX = edge.x() + edge.outwardDx() * step;
                    int localZ = edge.z() + edge.outwardDz() * step;
                    // Courtyard eaves stay on the rim strip; do not walk deep into voids.
                    if (edge.courtyard() && step > outset) continue;
                    int wx = baseX + overhang + localX;
                    int wz = baseZ + overhang + localZ;
                    var key = new net.minecraft.util.math.BlockPos(wx, baseY, wz);
                    if (!placed.add(key)) continue;
                    out.add(new BlockPatch(BlockPatch.PLACE, wx, baseY, wz, block));
                }
            }
            return;
        }
        // Rectangular fallback when no footprint mask is available.
        int startX = baseX - outset;
        int startZ = baseZ - outset;
        int endX = baseX + width - 1 + outset;
        int endZ = baseZ + depth - 1 + outset;
        for (int x = startX; x <= endX; x++) {
            out.add(new BlockPatch(BlockPatch.PLACE, x, baseY, startZ, block));
            out.add(new BlockPatch(BlockPatch.PLACE, x, baseY, endZ, block));
        }
        for (int z = startZ; z <= endZ; z++) {
            out.add(new BlockPatch(BlockPatch.PLACE, startX, baseY, z, block));
            out.add(new BlockPatch(BlockPatch.PLACE, endX, baseY, z, block));
        }
    }

    private static String getStyleProfile(SemanticComponent semantic) {
        if (semantic != null && semantic.styleProfile() != null && !semantic.styleProfile().isBlank()) {
            String profile = semantic.styleProfile().trim();
            String upper = profile.toUpperCase();
            if (upper.contains("GOTHIC")) {
                return "MEDIEVAL_CLASSIC";
            }
            if (upper.contains("CHINESE_ROYAL") || upper.contains("CHINESE_IMPERIAL") || upper.contains("CHINESE_PALACE")
                    || (upper.contains("CHINESE") && (upper.contains("ROYAL") || upper.contains("IMPERIAL") || upper.contains("PALACE")))) {
                return "CHINESE_ROYAL";
            }
            if (upper.contains("CHINESE") || upper.contains("HUI")) {
                return "HUI_STYLE_VILLA";
            }
            return profile;
        }
        Component c = semantic != null ? semantic.source() : null;
        if (c != null && c.features() != null) {
            for (String feature : c.features()) {
                if (feature == null) continue;
                String lower = feature.toLowerCase();
                if (lower.contains("gothic") || lower.contains("pointed") || lower.contains("ribbed")) {
                    return "MEDIEVAL_CLASSIC";
                }
                if ((lower.contains("chinese") || lower.contains("imperial") || lower.contains("royal") || lower.contains("palace"))
                        && (lower.contains("imperial") || lower.contains("royal") || lower.contains("palace"))) {
                    return "CHINESE_ROYAL";
                }
                if (lower.contains("chinese") || lower.contains("中式")) {
                    return "HUI_STYLE_VILLA";
                }
            }
        }
        return "MEDIEVAL_CLASSIC";
    }

    private RoofTypeKind resolveRoofType(Component c, SemanticComponent semantic, Map<String, Object> params) {
        var explicitType = RoofTypeCatalog.extractExplicitType(c, params);
        if (explicitType.isPresent()) {
            String type = explicitType.get();
            // parseExplicit covers both plan-supported tokens and generator specialty roofs
            // (e.g. sawtooth) that are intentionally outside isSupportedExplicit.
            return RoofTypeCatalog.parseExplicit(type).orElseThrow(
                    () -> new IllegalArgumentException("roof_type_unsupported:" + type));
        }
        String type = null;
        if (semantic != null && semantic.genome() != null && semantic.genome().form != null) {
            String curvature = semantic.genome().form.curvature;
            if ("curved".equalsIgnoreCase(curvature)) {
                type = "dome";
            }
            String progression = semantic.genome().form.progression;
            if ("tapering".equalsIgnoreCase(progression)) {
                type = "pyramid";
            }
        }
        if (type != null) {
            return RoofTypeCatalog.parseExplicit(type).orElse(RoofTypeKind.GABLE);
        }
        String profile = getStyleProfile(semantic);
        String upper = profile.toUpperCase();
        if (upper.contains("HUI") || upper.contains("HUIZHOU")) {
            return RoofTypeKind.GABLE; // 硬山/徽派默认走 gable；显式 yingshan/xuanshan 由 params 覆盖
        }
        // 中式殿堂默认歇山；悬山/庑殿需显式 roof_type（见 RoofTypeCatalog / PlanIntentFidelityRepair）
        if (upper.contains("CHINESE") || upper.contains("ASIAN") || upper.contains("SIHEYUAN")) {
            return RoofTypeKind.XIESHAN;
        }
        if (upper.contains("GOTHIC") || upper.contains("MEDIEVAL")) {
            return RoofTypeKind.GABLE;
        }
        if (upper.contains("MODERN")) {
            return RoofTypeKind.FLAT;
        }
        return RoofTypeKind.GABLE;
    }

    private static boolean positiveFeature(String text,String token) {
        String phrase=text.toLowerCase(java.util.Locale.ROOT).replace('_',' ').replace('-',' ');
        String literal=token.toLowerCase(java.util.Locale.ROOT).replace('_',' ').replace('-',' ');
        if(!phrase.contains(literal))return false;
        String negation="(?:\\b(?:no|not|without)\\s+|不要|不含|没有|无)"+java.util.regex.Pattern.quote(literal);
        return !java.util.regex.Pattern.compile(negation).matcher(phrase).find();
    }

    private static boolean hasRoofFeature(Component component, SemanticComponent semantic, String... tokens) {
        if (component != null && component.features() != null) {
            for (String feature : component.features()) {
                if (feature == null) continue;
                String lower = feature.toLowerCase();
                for (String token : tokens) {
                    if (token != null && positiveFeature(lower,token)) {
                        return true;
                    }
                }
            }
        }
        if (semantic != null && semantic.styleAttributes() != null
                && semantic.styleAttributes().decorativeElements() != null) {
            for (String element : semantic.styleAttributes().decorativeElements()) {
                if (element == null) continue;
                String lower = element.toLowerCase();
                for (String token : tokens) {
                    if (token != null && positiveFeature(lower,token)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String getParamString(Map<String, Object> params, String... keys) {
        if (params == null || keys == null) return null;
        for (String key : keys) {
            if (key == null) continue;
            Object v = params.get(key);
            if (v == null) continue;
            String s = String.valueOf(v).trim();
            if (!s.isEmpty()) return s;
        }
        return null;
    }

    private static boolean getParamBoolean(Map<String, Object> params, String... keys) {
        if (params == null || keys == null) return false;
        for (String key : keys) {
            if (key == null) continue;
            Object v = params.get(key);
            if (v instanceof Boolean b) {
                return b;
            }
            if (v != null) {
                String s = String.valueOf(v).trim();
                if ("true".equalsIgnoreCase(s)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Full-cube roof material for vault shells / horse-head caps (never stairs/slab). */
    private static String resolveFullRoofBlock(SemanticComponent semantic, Palette palette) {
        Map<String, Object> params = semantic != null && semantic.source() != null
                ? semantic.source().params() : null;
        // Prefer the authored cube id before coerceRoofShape turns gables into stairs/slabs.
        String resolved = getParamString(params, "roof_block", "roof_material", "material");
        if (resolved == null || resolved.isBlank()) {
            resolved = getBlockForPart(semantic, palette, SemanticPart.ROOF);
        } else if (!resolved.contains(":")) {
            resolved = "minecraft:" + resolved.trim();
        }
        String full = com.formacraft.common.palette.component.MaterialBlockFamily.fullBlock(resolved);
        return full != null ? full : resolved;
    }

    private static String getBlockForPart(SemanticComponent semantic, Palette palette, SemanticPart part) {
        Map<String, Object> params = semantic != null && semantic.source() != null
                ? semantic.source().params() : null;
        if (params != null && (part == SemanticPart.ROOF || part == SemanticPart.ROOF_SURFACE)) {
            String resolved = resolveRoofMaterial(params, part);
            if (resolved != null) {
                return coerceRoofShape(resolved, part, params);
            }
        }
        String key = switch (part) {
            case WALL, WALL_BASE, WALL_ACCENT -> "wall_block";
            default -> null;
        };
        if (key != null && params != null) {
            String explicit = getParamString(params, key);
            if (explicit != null && !explicit.isBlank()) {
                return explicit.contains(":") ? explicit : "minecraft:" + explicit;
            }
        }
        String block = null;
        if (semantic != null && semantic.styleAttributes() != null) {
            block = DynamicPaletteResolver.resolve(part, semantic.styleAttributes());
        }
        if ((block == null || block.isEmpty()) && palette != null) {
            block = palette.pick(part);
        }
        if (block == null || block.isEmpty()) {
            block = switch (part) {
                case ROOF, ROOF_SURFACE -> "minecraft:spruce_planks";
                default -> "minecraft:stone_bricks";
            };
        }
        if (part == SemanticPart.ROOF || part == SemanticPart.ROOF_SURFACE) {
            return coerceRoofShape(block, part, params);
        }
        return block;
    }

    /**
     * Honors {@code roof_block} / {@code roof_material} / {@code material}.
     * Pitched slopes prefer stairs; roof plates prefer slabs when the family exists.
     */
    static String resolveRoofMaterial(Map<String, Object> params, SemanticPart part) {
        if (params == null) return null;
        String explicit = getParamString(params, "roof_block", "roof_material", "material");
        if (explicit == null || explicit.isBlank()) return null;
        return coerceRoofShape(
                explicit.contains(":") ? explicit.trim() : "minecraft:" + explicit.trim(),
                part,
                params);
    }

    static String coerceRoofShape(String id, SemanticPart part, Map<String, Object> params) {
        if (id == null || id.isBlank()) return id;
        String base = id.split("\\[", 2)[0].toLowerCase(java.util.Locale.ROOT);
        String roofType = params == null ? ""
                : String.valueOf(params.getOrDefault("roof_type", params.getOrDefault("roofType", ""))).toLowerCase(java.util.Locale.ROOT);
        boolean flatRoof = roofType.contains("flat") || roofType.equals("none");
        boolean preferStairs = getParamBoolean(params, "prefer_stairs", "preferStairs", "stair_roof")
                || base.endsWith("_stairs")
                || roofType.matches(".*(gable|hip|xieshan|xuanshan|yingshan|mansard|wudian|wu_dian).*")
                // Pitched ROOF slopes default to stairs when the family exists (planks → stairs).
                || (part == SemanticPart.ROOF && !flatRoof);
        if (part == SemanticPart.ROOF_SURFACE) {
            // Flat decks keep the authored full cube (smooth_stone etc.); pitched plates stay slabs.
            if (flatRoof) {
                return id.contains(":") ? id : "minecraft:" + id;
            }
            if (base.endsWith("_slab")) return id;
            String slab = com.formacraft.common.palette.component.MaterialBlockFamily.slab(base);
            if (slab != null) return slab;
            return id;
        }
        if (preferStairs || base.endsWith("_stairs")) {
            if (base.endsWith("_stairs")) return id.contains(":") ? id : "minecraft:" + id;
            String stairs = com.formacraft.common.palette.component.MaterialBlockFamily.stairs(base);
            if (stairs != null) return stairs;
        }
        return id.contains(":") ? id : "minecraft:" + id;
    }

    private static boolean isAsianStyleProfile(String styleProfile) {
        if (styleProfile == null || styleProfile.isBlank()) return false;
        String s = styleProfile.trim().toUpperCase(java.util.Locale.ROOT);
        return s.contains("ASIAN") || s.contains("CHINESE") || s.contains("JAPAN")
                || s.contains("MING") || s.contains("QING") || s.contains("TANG");
    }

}
