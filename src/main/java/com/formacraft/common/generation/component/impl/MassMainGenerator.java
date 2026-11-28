package com.formacraft.common.generation.component.impl;

import com.formacraft.common.generation.CompileCapabilityDiagnostics;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.InteriorSpaceDefaults;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.PatchSemanticIndex;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.ResolvedFloorLayout;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.geometry.shape.ShapeLibrary;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.palette.component.Palette;
import com.formacraft.common.palette.component.PaletteLibrary;
import com.formacraft.common.palette.dynamic.DynamicPaletteResolver;
import com.formacraft.common.semantic.SemanticPart;
import com.formacraft.FormacraftMod;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MassMainGenerator（主体体块生成器）
 * 
 * 生成建筑主体（店铺/住宅/厂房）
 * 使用 Palette 权重随机，支持不同风格
 */
public class MassMainGenerator implements ComponentGenerator {

    private enum FootprintShape {
        RECTANGLE,
        CIRCLE,
        ROUNDED_RECT,
        HEXAGON,
        OCTAGON
    }

    private enum PlanPattern {
        NONE,
        CROSS,
        CUT_CORNERS,
        L_SHAPE,
        COURTYARD
    }

    private record PatternConfig(PlanPattern pattern, int size, double ratio, String corner) {
    }

    /**
     * A2: resolved facade styling for the Component main path. {@code pattern} is a height-based
     * wall pattern (gradient/striped/random); {@code profile} is an exterior composition profile
     * (base_plinth/vertical_pilasters/mullion_grid/module_grid). Inactive when both are blank.
     */
    private record FacadeStyle(String profile, String pattern, String cutout) {
        boolean isActive() {
            return (profile != null && !profile.isBlank())
                    || (pattern != null && !pattern.isBlank())
                    || (cutout != null && !cutout.isBlank());
        }

        boolean hasCutout() {
            return cutout != null && !cutout.isBlank();
        }
    }

    private record MassConfig(int offsetX, int offsetY, int offsetZ, int width, int depth, int height,
                              FootprintShape shape, int cornerRadius, PatternConfig pattern) {
    }

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        List<BlockPatch> out = new ArrayList<>();

        Component c = com.formacraft.common.generation.component.util.ResolvedComponentGeometry.normalizeBody(semantic.source());
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }
        // Peer CSG satellites are folded into the host emit — do not place a second solid shell.
        if (MassBooleanComposition.isFoldedCsgSatellite(c)) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = c.relativePosition();

        int width = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        int height = Math.max(1, d.height());
        
        // ========== 锚点处理：relativePosition 既可能是中心点，也可能是左下角 ==========
        // 默认假设是中心点（LLM prompt），如果 params 指定 anchor_mode=min_corner，则视为左下角
        Vec3i actualRp = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveMinCornerOrigin(c);
        if (!rp.equals(actualRp)) {
            FormacraftMod.LOGGER.debug("MassMainGenerator: converted center anchor {} to bottom-left origin {} (size: {}x{})",
                    rp, actualRp, width, depth);
        }
        
        Map<String, Object> params = c.params();

        // Phase 02.2: authored nested boolean ops → ShapeLibrary-style composite emit (no silent CSG).
        if (MassBooleanComposition.needsCsg(c)) {
            return emitBooleanComposite(semantic, c, actualRp, params);
        }

        if (params != null && "pyramid".equals(params.get("volume_geometry"))) {
            String block = DynamicPaletteResolver.mapMaterialToBlock(
                    com.formacraft.common.generation.component.util.ComponentParamParsers.stringParam(
                            params, "glass", "wall_block", "material"));
            if (block == null) block = "minecraft:glass";
            for (int y=0;y<height;y++) {
                int w=Math.max(1,(int)Math.ceil(width*(height-y)/(double)height));
                int dep=Math.max(1,(int)Math.ceil(depth*(height-y)/(double)height));
                int ox=(width-w)/2, oz=(depth-dep)/2;
                for(int x=0;x<w;x++) for(int z=0;z<dep;z++) {
                    if (y>0 && x>0 && x<w-1 && z>0 && z<dep-1) continue;
                    out.add(new BlockPatch(BlockPatch.PLACE,actualRp.x()+ox+x,actualRp.y()+y,actualRp.z()+oz+z,block));
                }
            }
            return out;
        }

        // Volumetric bodies use their authored 3-D shell, not a cylindrical
        // extrusion of the circular footprint used by attachment validators.
        if (params != null && "sphere".equals(params.get("volume_geometry"))) {
            var volumeParams = new java.util.HashMap<String, Object>(params);
            volumeParams.put("anchor_mode", "min_corner");
            Component volume = new Component(c.componentType(), c.slotId(), actualRp, d, c.features(), volumeParams);
            return new PrimitiveShapeGenerator().generate(new SemanticComponent(c.componentType(), semantic.slot(), volume,
                    semantic.styleProfile(), semantic.styleAttributes(), semantic.genome()));
        }

        // A plate is a floor slab, not another multi-storey building shell.
        if (params != null && "plate".equals(params.get("extrude_mode"))) {
            String floor = getParamString(params, "floor_block");
            if (floor == null) floor = getParamString(params, "block");
            if (floor == null) floor = getParamString(params, "material");
            if (floor == null) floor = "minecraft:oak_planks";
            String resolvedFloor = DynamicPaletteResolver.mapMaterialToBlock(floor);
            if (resolvedFloor != null) floor = resolvedFloor;
            else if (!floor.contains(":")) floor = "minecraft:" + floor;
            emitPlate(out, semantic, c, params, actualRp, width, depth, floor);
            return out;
        }

        // Occupancy / plan topology authority is ResolvedFootprint (no parallel style inference).
        var resolvedFp = com.formacraft.common.generation.component.util.ResolvedFootprint.resolve(
                semantic, params, width, depth);
        FootprintShape baseShape = mapFootprintShape(resolvedFp.shape());
        int cornerRadius = resolvedFp.cornerRadius();
        PatternConfig basePattern = mapPatternConfig(resolvedFp);
        List<MassConfig> massConfigs = resolveMasses(params, semantic, width, depth, height, baseShape, cornerRadius, basePattern);
        
        // 使用转换后的实际原点
        rp = actualRp;
        
        // Shared storey layout with FacadeWindows (no silent Math.max(3, …) raise).
        int userFloorHeight = com.formacraft.common.generation.component.util.ResolvedFloorLayout
                .from(c, height).bandHeight();

        // 获取风格
        String styleProfile = getStyleProfile(semantic);
        Palette palette = PaletteLibrary.forStyle(styleProfile);
        
        // 记录风格信息（用于调试）
        FormacraftMod.LOGGER.info("MassMainGenerator: styleProfile={}, hasStyleAttributes={}, features={}", 
                styleProfile, 
                semantic.styleAttributes() != null,
                c.features() != null ? c.features().size() : 0);

        // 检查 features（扩展关键词匹配，支持更多变体）
        boolean hasWindows = hasFeature(c, "windows", "window", "facade_windows", "lattice", "opening",
                                        "wooden_frames", "lattice_patterns", "symmetrical_placement",
                                        "stained_glass", "stained_glass_windows", "glass", "glass_panels",
                                        "rose_window", "pointed_arches"); // 哥特式特征
        boolean hasRoof = hasFeature(c, "roof", "curved_roof", "sloped_roof", "hip", "gable", "gabled",
                                     "black_tile_roof", "upturned_eaves", "ridge_decorations",
                                     "ribbed_vaults", "vaults", "vaulted"); // 哥特式拱顶
        boolean hasDoors = hasFeature(c, "door", "doors", "entrance", "entry", "gateway",
                                      "double_doors", "stone_steps", "overhang_roof",
                                      "large_door", "tympanum", "statues"); // 哥特式入口
        boolean hasDecor = hasFeature(c, "decor", "decoration", "ornament", "carved", "carving", "lintel", "overhang",
                                      "wood_carvings", "intricate", "white_walls",
                                      "flying_buttresses", "buttresses", "gargoyles", "spire", // 哥特式装饰
                                      "pointed_arches", "arches", "ribbed_vaults"); // 哥特式结构
        boolean hasInterior = hasFeature(c, "interior", "rooms", "hollow", "courtyard", "central_courtyard",
                                         "inner_space", "empty_interior");
        boolean assemblyFacade = getParamBoolean(params, "assembly_facade", "assemblyFacade");
        boolean suppressWindows = getParamBoolean(params, "suppress_windows", "suppressWindows")
                || com.formacraft.common.style.ExplicitDesignPolicy.windowsDisabled(c);
        if (com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(null, params)) hasDecor = false;
        boolean suppressDoors = getParamBoolean(params, "suppress_doors", "suppressDoors")
                || com.formacraft.common.style.ExplicitDesignPolicy.entranceDisabled(c);
        java.util.Set<String> suppressWindowFaces = new java.util.LinkedHashSet<>(
                parseSuppressFaces(params, "suppress_window_faces"));
        // Orchestrator aliases: solid_sides = no windows; window_sides = only these faces.
        suppressWindowFaces.addAll(parseSuppressFaces(params, "solid_sides"));
        suppressWindowFaces.addAll(parseSuppressFaces(params, "solidSides"));
        suppressWindowFaces.addAll(solidFacesFromFeatures(c));
        java.util.Set<String> onlyWindowFaces = parseSuppressFaces(params, "window_sides");
        if (onlyWindowFaces.isEmpty()) onlyWindowFaces = parseSuppressFaces(params, "windowSides");
        if (onlyWindowFaces.isEmpty()) onlyWindowFaces = windowFacesFromFacadeRatios(params);
        if (!onlyWindowFaces.isEmpty()) {
            for (String face : java.util.List.of("NORTH", "SOUTH", "EAST", "WEST")) {
                if (!onlyWindowFaces.contains(face)) suppressWindowFaces.add(face);
            }
        }
        java.util.Set<String> suppressDoorFaces = parseSuppressFaces(params, "suppress_door_faces");
        java.util.List<java.util.Map<String, Object>> suppressWindowRegions = parseSuppressRegions(params, "suppress_window_regions");
        java.util.List<java.util.Map<String, Object>> suppressDoorRegions = parseSuppressRegions(params, "suppress_door_regions");

        Double voidRatio = resolveVoidRatio(params, semantic);
        Double windowRatio = resolveWindowRatio(params, semantic);
        int wallThickness = resolveWallThickness(params, semantic);
        String roofType = resolveRoofType(params, semantic);

        if ("none".equalsIgnoreCase(roofType)) {
            hasRoof = false;
        } else if (!hasRoof && roofType != null && !roofType.isBlank()) {
            hasRoof = true;
        }
        
        // 对于大多数建筑类型，默认应该有内部空间（除非明确不需要）
        // 教堂、住宅、商业建筑等都应该有内部空间
        boolean isBuilding = semantic.slot() != null && 
                            (semantic.slot().program() != null && 
                             !semantic.slot().program().equals("PLAZA") &&
                             !semantic.slot().program().equals("LANDSCAPE"));
        if (voidRatio != null) {
            hasInterior = voidRatio >= 0.08;
        }
        boolean solidRequested = getParamBoolean(params, "solid", "solid_core", "solidCore");
        boolean hollowExplicitFalse = params != null && Boolean.FALSE.equals(params.get("hollow"));
        if (solidRequested || hollowExplicitFalse) {
            hasInterior = false;
        } else if (getParamBoolean(params, "hollow")) {
            hasInterior = true;
        }
        // Occupied storeys require rooms; low facade void ratio is not an instruction to fill rooms.
        if (!solidRequested && !hollowExplicitFalse
                && ComponentParamParsers.intParam(params, "floor_count", "floorCount") > 0) {
            hasInterior = true;
        }
        // Explicit void_ratio must not be overridden by size heuristics (solid mass when ratio < 0.08).
        if (!hasInterior && voidRatio == null && isBuilding
                && com.formacraft.common.generation.component.util.InteriorSpaceDefaults.shouldHollowByDefault(
                        solidRequested, hollowExplicitFalse, width, depth, height)) {
            hasInterior = true;
            FormacraftMod.LOGGER.info("MassMainGenerator: enabling default interior space for building {}x{}x{} (program: {})",
                    width, depth, height, semantic.slot().program());
        }
        
        if (assemblyFacade) {
            hasWindows = false;
            hasDoors = false;
        }
        if (suppressWindows) {
            hasWindows = false;
        }
        if (suppressDoors) {
            hasDoors = false;
        }

        // 记录特征匹配结果（用于调试）
        FormacraftMod.LOGGER.debug("MassMainGenerator: features check - hasWindows: {}, hasDoors: {}, hasRoof: {}, hasDecor: {}, hasInterior: {}, assemblyFacade: {}", 
                hasWindows, hasDoors, hasRoof, hasDecor, hasInterior, assemblyFacade);
        
        // 默认生成基础细节（即使没有匹配的 features）
        // 对于大多数建筑类型，默认应该有门和窗（除非明确不需要）
        boolean shouldGenerateDefaultDetails = !assemblyFacade && !suppressWindows && !suppressDoors
                && isShouldGenerateDefaultDetails(semantic, hasDoors, hasWindows);

        // 如果应该生成默认细节，启用门和窗
        if (shouldGenerateDefaultDetails) {
            hasDoors = true;
            hasWindows = true;
            if (semantic.slot() != null) {
                FormacraftMod.LOGGER.debug("MassMainGenerator: enabling default doors and windows for program: {}",
                        semantic.slot().program());
            }
        }
        if (!assemblyFacade && !suppressWindows && isBuilding && !hasWindows && width >= 5 && depth >= 5 && height >= 4) {
            hasWindows = true;
            if (windowRatio == null) {
                windowRatio = 0.25;
            }
        }
        if (!assemblyFacade && !suppressDoors && isBuilding && !hasDoors && width >= 4 && depth >= 4 && height >= 3) {
            hasDoors = true;
        }
        if (!assemblyFacade && !suppressWindows && windowRatio != null) {
            hasWindows = windowRatio > 0.05;
        }

        int windowSpacing = resolveWindowSpacing(windowRatio);
        com.formacraft.common.llm.dto.GlobalConstraints.Facing doorFacing =
                (semantic.slot() != null && semantic.slot().facing() != null)
                        ? semantic.slot().facing()
                        : com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH;

        // A2: resolve facade styling (param-first, with a conservative style-derived default).
        FacadeStyle facadeStyle = resolveFacadeStyle(params, semantic, styleProfile);

        for (MassConfig mass : massConfigs) {
            boolean openRoof = com.formacraft.common.generation.component.util.OpenFramePolicy.isOpen(params) && hasRoof;
            emitMass(out, semantic, palette, rp, mass, hasInterior, hasWindows, hasDoors, hasRoof && !openRoof, hasDecor,
                    windowSpacing, doorFacing, wallThickness, userFloorHeight,
                    facadeStyle, suppressWindowFaces, suppressDoorFaces,
                    suppressWindowRegions, suppressDoorRegions);
            if (openRoof) {
                var roofParams = new java.util.HashMap<String,Object>(params);
                roofParams.put("anchor_mode", "min_corner");
                roofParams.put("roof_type", roofType);
                var roof = new Component("ROOF", c.slotId(),
                        new Vec3i(rp.x()+mass.offsetX, rp.y()+mass.offsetY+mass.height, rp.z()+mass.offsetZ),
                        new Dimensions(mass.width,mass.depth,Math.max(2,Math.min(mass.width,mass.depth)/2)),
                        List.of(),roofParams);
                out.addAll(new RoofGenerator().generate(new SemanticComponent("ROOF", semantic.slot(), roof,
                        semantic.styleProfile(),semantic.styleAttributes(),semantic.genome())));
            }
        }

        return out;
    }

    private static boolean isShouldGenerateDefaultDetails(SemanticComponent semantic, boolean hasDoors, boolean hasWindows) {
        boolean isResidential = semantic.slot() != null &&
                                "RESIDENTIAL".equals(semantic.slot().program());
        boolean isLandmark = semantic.slot() != null &&
                            "LANDMARK".equals(semantic.slot().program());
        boolean isCivic = semantic.slot() != null &&
                         "CIVIC".equals(semantic.slot().program());

        // 对于住宅、地标、市政建筑，默认应该有门和窗
        return (isResidential || isLandmark || isCivic) &&
                                               !hasDoors && !hasWindows;
    }

    /**
     * Emit CSG domain as wall shell (hollow) or solid fill, then storey floors
     * {@code Floor(y) = DomainFootprint(y) − ProtectedVoids} (Phase 02.3.2).
     * Domain is reused from {@link BuildingGeometryContext} when present.
     * Hollow: {@code W_t = D \\ Erode_4(D,t)} — never expands outer AABB.
     */
    private List<BlockPatch> emitBooleanComposite(
            SemanticComponent semantic,
            Component c,
            Vec3i origin,
            Map<String, Object> params
    ) {
        List<BlockPatch> out = new ArrayList<>();
        try {
            MassBooleanComposition.CsgResult result =
                    BuildingGeometryContext.domainOrCompose(c);
            // Legal empty CSG — no orphan floors.
            if (result.isEmpty()) {
                return List.of();
            }
            String styleProfile = getStyleProfile(semantic);
            Palette palette = PaletteLibrary.forStyle(styleProfile);
            String wall = getBlockForPart(SemanticPart.WALL, semantic, palette);
            if (wall == null || wall.isBlank()) {
                wall = ComponentParamParsers.stringParam(params, "minecraft:stone", "wall_block", "wallBlock", "material");
            }
            boolean solidRequested = getParamBoolean(params, "solid", "solid_core", "solidCore");
            boolean hollowExplicitFalse = params != null && Boolean.FALSE.equals(params.get("hollow"));
            boolean emitSolid = solidRequested || hollowExplicitFalse;
            int wallThickness = resolveWallThickness(params, semantic);

            List<ShapeLibrary.Voxel> emitVoxels;
            if (emitSolid) {
                emitVoxels = result.voxels();
            } else {
                emitVoxels = result.shellWalls(wallThickness);
                if (emitVoxels.isEmpty()) {
                    CompileCapabilityDiagnostics.set(new CapabilityGap(
                            "E_MASS_WALL_THICKNESS",
                            "wall_thickness=" + wallThickness + " collapses CSG domain; reduce thickness or enlarge mass",
                            "components[].params.wall_thickness",
                            List.of(
                                    "Reduce wall_thickness",
                                    "Enlarge the mass envelope",
                                    "Or set solid=true for a filled volume"
                            )
                    ));
                    return List.of();
                }
            }

            Set<Long> carveVoidKeys = new HashSet<>();
            for (ShapeLibrary.Voxel v : result.carveVoids()) {
                if (MassBooleanComposition.inPackRange3(v.x(), v.y(), v.z())) {
                    carveVoidKeys.add(MassBooleanComposition.pack3(v.x(), v.y(), v.z()));
                }
            }
            Set<Long> protectedVoids = MassBooleanComposition.protectedVoidKeys(c);

            // Floors before walls so perimeter walls win at slab Y (same cell).
            if (!emitSolid) {
                emitDomainSectionFloors(out, semantic, c, origin, params, palette, result,
                        carveVoidKeys, protectedVoids);
            }

            Set<Long> junctionOmit = junctionOmitCells(params);
            Set<Long> junctionCarve = junctionPackedCells(params, "junction_carve_cells");
            for (long carveKey : junctionCarve) {
                if (!MassBooleanComposition.inPackRange3(
                        MassBooleanComposition.unpack3X(carveKey),
                        MassBooleanComposition.unpack3Y(carveKey),
                        MassBooleanComposition.unpack3Z(carveKey))) continue;
                out.add(new BlockPatch(
                        BlockPatch.REMOVE,
                        MassBooleanComposition.unpack3X(carveKey),
                        MassBooleanComposition.unpack3Y(carveKey),
                        MassBooleanComposition.unpack3Z(carveKey),
                        "minecraft:air"));
            }
            for (ShapeLibrary.Voxel v : emitVoxels) {
                int wx = origin.x() + v.x();
                int wy = origin.y() + v.y();
                int wz = origin.z() + v.z();
                if (!MassBooleanComposition.inPackRange3(wx, wy, wz)) continue;
                long worldKey = MassBooleanComposition.pack3(wx, wy, wz);
                long localKey = MassBooleanComposition.inPackRange3(v.x(), v.y(), v.z())
                        ? MassBooleanComposition.pack3(v.x(), v.y(), v.z()) : Long.MIN_VALUE;
                if (!junctionOmit.isEmpty() && junctionOmit.contains(worldKey)) continue;
                if (!junctionCarve.isEmpty() && junctionCarve.contains(worldKey)) continue;
                // Policy-aware when index active; else honor host-local protected_voids stamps.
                String writerId = c.params() != null && c.params().get("component_id") != null
                        ? String.valueOf(c.params().get("component_id")) : "";
                String hostId = c.params() != null && c.params().get("host_id") != null
                        ? String.valueOf(c.params().get("host_id")) : writerId;
                if (ProtectedVoidIndex.isActive()) {
                    if (ProtectedVoidIndex.deniesWriter(
                            worldKey, writerId, hostId,
                            ProtectedVoidIndex.SemanticRole.WALL, ProtectedVoidIndex.WriteOp.PLACE)) {
                        continue;
                    }
                } else if (localKey != Long.MIN_VALUE && !protectedVoids.isEmpty()
                        && protectedVoids.contains(localKey)) {
                    continue;
                }
                GeneratedSurfaceCapture.Role role = shellSurfaceRole(carveVoidKeys, v.x(), v.y(), v.z());
                GeneratedSurfaceCapture.record(wx, wy, wz, role);
                PatchSemanticIndex.put(wx, wy, wz, ProtectedVoidIndex.SemanticRole.WALL);
                out.add(new BlockPatch(BlockPatch.PLACE, wx, wy, wz, wall));
            }
            emitJunctionFloorPlaces(out, semantic, palette, params);
            FormacraftMod.LOGGER.info(
                    "MassMainGenerator: boolean composite solid={} shellVoxels={}/{} thickness={} envelope={}x{}x{}",
                    emitSolid, emitVoxels.size(), result.voxels().size(), wallThickness,
                    result.envelopeWidth(), result.envelopeDepth(), result.envelopeHeight());
            return out;
        } catch (IllegalArgumentException ex) {
            String msg = ex.getMessage() == null ? "mass boolean composition failed" : ex.getMessage();
            String code = msg.startsWith("E_MASS_CSG_")
                    ? msg.substring(0, msg.indexOf(':') > 0 ? msg.indexOf(':') : msg.length())
                    : "E_MASS_CSG_INVALID";
            CompileCapabilityDiagnostics.set(new CapabilityGap(
                    code,
                    msg,
                    "components[].params.masses",
                    List.of(
                            "Reduce mass boolean volume under " + MassBooleanComposition.MAX_CSG_VOXELS + " voxels",
                            "Use valid operation values: add|union, subtract|carve, intersect",
                            "Use box/rect shapes for CSG (non-box → capability_gap)"
                    )
            ));
            return List.of();
        }
    }

    /**
     * Place storey slabs: {@code Floor(y) = DomainFootprint(y) − ProtectedVoids}.
     * {@code floorYs} are slab bottoms in <strong>host-local</strong> Y (authored datum unchanged
     * by carve). Placement queries absolute domain Y in {@code [minY, maxY)}; empty slices skip —
     * never remap all floors by {@code +minY}.
     */
    private void emitDomainSectionFloors(
            List<BlockPatch> out,
            SemanticComponent semantic,
            Component c,
            Vec3i origin,
            Map<String, Object> params,
            Palette palette,
            MassBooleanComposition.CsgResult result,
            Set<Long> carveVoidKeys,
            Set<Long> protectedVoids
    ) {
        // Fit check uses authored envelope height (dimensions), not post-carve span.
        int authoredEnvelope = c.dimensions() != null ? Math.max(1, c.dimensions().height())
                : Math.max(1, result.envelopeHeight());
        ResolvedFloorLayout layout = ResolvedFloorLayout.from(c, authoredEnvelope);
        int slabThickness = Math.max(1, layout.slabThickness());
        if (layout.floorCount() > 0 && slabThickness >= Math.max(1, layout.floorHeight())
                && InteriorSpaceDefaults.shouldHollowByDefault(
                getParamBoolean(params, "solid", "solid_core", "solidCore"),
                params != null && Boolean.FALSE.equals(params.get("hollow")),
                Math.max(1, result.envelopeWidth()), Math.max(1, result.envelopeDepth()), authoredEnvelope)) {
            CompileCapabilityDiagnostics.set(new CapabilityGap(
                    "E_FLOOR_SLAB_CLEARANCE",
                    "slab_thickness=" + slabThickness + " leaves no clear air in floor_height="
                            + layout.floorHeight(),
                    "components[].params.slab_thickness",
                    List.of("Reduce slab_thickness", "Increase floor_height", "Or set solid=true")
            ));
        }
        if (!layout.fits() && layout.floorCount() > 0) {
            int authoredFh = ComponentParamParsers.intParam(params, 0, "floor_height", "floorHeight");
            int groundClear = ComponentParamParsers.intParam(params, 0, "ground_clear_height", "groundClearHeight");
            if (authoredFh > 0 || groundClear > 0) {
                CompileCapabilityDiagnostics.set(new CapabilityGap(
                        "E_FLOOR_LAYOUT_OVERFLOW",
                        "floor_count=" + layout.floorCount() + " × storey bands do not fit envelope height="
                                + authoredEnvelope + " (never silently grow envelope)",
                        "components[].params.floor_count",
                        List.of(
                                "Increase authored envelope height",
                                "Reduce floor_count or floor_height explicitly",
                                "Re-plan storey layout"
                        )
                ));
            }
        }
        int domainMinY = result.minY();
        int domainMaxY = result.maxY();
        if (layout.floorYs().isEmpty()) {
            // No authored floors: prefer host-local y=0 if occupied, else lowest domain Y.
            int groundY = result.footprintAt(0).isEmpty() ? domainMinY : 0;
            placeFloorSlice(out, semantic, origin, palette, result, carveVoidKeys, protectedVoids,
                    groundY, slabThickness, domainMinY, domainMaxY);
            return;
        }
        for (int fy : layout.floorYs()) {
            placeFloorSlice(out, semantic, origin, palette, result, carveVoidKeys, protectedVoids,
                    fy, slabThickness, domainMinY, domainMaxY);
        }
    }

    private void placeFloorSlice(
            List<BlockPatch> out,
            SemanticComponent semantic,
            Vec3i origin,
            Palette palette,
            MassBooleanComposition.CsgResult result,
            Set<Long> carveVoidKeys,
            Set<Long> protectedVoids,
            int slabBottomY,
            int slabThickness,
            int domainMinY,
            int domainMaxY
    ) {
        String floor = getBlockForPart(SemanticPart.FLOOR, semantic, palette);
        if (floor == null || floor.isEmpty()) {
            floor = getBlockForPart(SemanticPart.COURTYARD_FLOOR, semantic, palette);
        }
        if (floor == null || floor.isEmpty()) {
            floor = "minecraft:oak_planks";
        }
        for (int dy = 0; dy < slabThickness; dy++) {
            int y = slabBottomY + dy;
            if (y < domainMinY || y >= domainMaxY) break;
            Set<Long> footprint = result.footprintAt(y);
            if (footprint.isEmpty()) continue; // carved / outside domain — do not invent
            for (long xz : footprint) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                if (!MassBooleanComposition.inPackRange3(x, y, z)) continue;
                long key = MassBooleanComposition.pack3(x, y, z);
                if (carveVoidKeys.contains(key)) continue;
                if (!protectedVoids.isEmpty() && protectedVoids.contains(key)) continue;
                int wx = origin.x() + x;
                int wy = origin.y() + y;
                int wz = origin.z() + z;
                if (MassBooleanComposition.inPackRange3(wx, wy, wz)) {
                    long worldKey = MassBooleanComposition.pack3(wx, wy, wz);
                    Component src = semantic == null ? null : semantic.source();
                    String writerId = src != null && src.params() != null
                            && src.params().get("component_id") != null
                            ? String.valueOf(src.params().get("component_id")) : "";
                    String hostId = src != null && src.params() != null
                            && src.params().get("host_id") != null
                            ? String.valueOf(src.params().get("host_id")) : writerId;
                    if (ProtectedVoidIndex.isActive()
                            && ProtectedVoidIndex.deniesWriter(
                            worldKey, writerId, hostId,
                            ProtectedVoidIndex.SemanticRole.FLOOR,
                            ProtectedVoidIndex.WriteOp.PLACE)) {
                        continue;
                    }
                    if (!protectedVoids.isEmpty() && protectedVoids.contains(worldKey)) continue;
                    PatchSemanticIndex.put(wx, wy, wz, ProtectedVoidIndex.SemanticRole.FLOOR);
                }
                out.add(new BlockPatch(
                        BlockPatch.PLACE,
                        origin.x() + x,
                        origin.y() + y,
                        origin.z() + z,
                        floor
                ));
            }
        }
    }

    /** Exterior WALL vs COURTYARD_INNER when face-adjacent to a carve void. */
    private static GeneratedSurfaceCapture.Role shellSurfaceRole(
            Set<Long> carveVoidKeys,
            int x, int y, int z
    ) {
        if (carveVoidKeys.isEmpty()) return GeneratedSurfaceCapture.Role.WALL;
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        for (int[] d : dirs) {
            int nx = x + d[0], ny = y + d[1], nz = z + d[2];
            if (MassBooleanComposition.inPackRange3(nx, ny, nz)
                    && carveVoidKeys.contains(MassBooleanComposition.pack3(nx, ny, nz))) {
                return GeneratedSurfaceCapture.Role.COURTYARD_INNER;
            }
        }
        return GeneratedSurfaceCapture.Role.WALL;
    }

    private void emitMass(
            List<BlockPatch> out,
            SemanticComponent semantic,
            Palette palette,
            Vec3i rp,
            MassConfig mass,
            boolean hasInterior,
            boolean hasWindows,
            boolean hasDoors,
            boolean hasRoof,
            boolean hasDecor,
            int windowSpacing,
            com.formacraft.common.llm.dto.GlobalConstraints.Facing doorFacing,
            int wallThickness,
            int userFloorHeight,
            FacadeStyle facadeStyle,
            java.util.Set<String> suppressWindowFaces,
            java.util.Set<String> suppressDoorFaces,
            java.util.List<java.util.Map<String, Object>> suppressWindowRegions,
            java.util.List<java.util.Map<String, Object>> suppressDoorRegions
    ) {
        int width = mass.width;
        int depth = mass.depth;
        int height = mass.height;

        // A2: resolve trim/foundation ids once per mass for facade styling (cheap, cell-independent).
        boolean styleActive = facadeStyle != null && facadeStyle.isActive();
        String facadeTrimId = styleActive ? getBlockForPart(SemanticPart.WALL_ACCENT, semantic, palette) : null;
        String facadeFoundationId = styleActive ? getBlockForPart(SemanticPart.WALL_BASE, semantic, palette) : null;

        Map<String, Object> massParams = semantic.source() != null ? semantic.source().params() : null;
        Set<Long> junctionOmit = junctionOmitCells(massParams);
        var buildingGeom = resolveMassGeometry(semantic, massParams, width, depth, height);
        var interiorFloorLevels = new java.util.HashSet<>(buildingGeom.floors().floorYs());
        int slabThickness = Math.max(1, buildingGeom.floors().slabThickness());
        int storeysParam = ComponentParamParsers.intParam(massParams, "floor_count", "floorCount");
        // Hosted MASS_SECONDARY shells only own the deck at local y=0.
        if (storeysParam > 1 && semantic.source() != null
                && "MASS_SECONDARY".equalsIgnoreCase(semantic.source().componentType())) {
            Object hostRef = massParams == null ? null : massParams.get("host_id");
            if (hostRef == null && massParams != null) hostRef = massParams.get("hostId");
            if (hostRef != null && !String.valueOf(hostRef).isBlank()
                    && !"null".equalsIgnoreCase(String.valueOf(hostRef))) {
                storeysParam = 1;
            }
        }
        // Expand storey bottoms by slab_thickness so non-CSG matches CSG multi-cell slabs.
        var floorSlabYs = new java.util.HashSet<Integer>();
        if (storeysParam <= 1 || interiorFloorLevels.isEmpty()) {
            for (int dy = 0; dy < slabThickness && dy < height; dy++) floorSlabYs.add(dy);
        } else {
            for (int fy : interiorFloorLevels) {
                for (int dy = 0; dy < slabThickness; dy++) {
                    int yy = fy + dy;
                    if (yy >= 0 && yy < height) floorSlabYs.add(yy);
                }
            }
        }
        var footprint = buildingGeom.footprint();
        var layers = buildingGeom.layers();
        com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner.RhythmPlan widthRhythm =
                com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner.resolve(
                        semantic, massParams, width);
        com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner.RhythmPlan depthRhythm =
                com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner.resolve(
                        semantic, massParams, depth);

        int[] layerWidths = new int[height];
        int[] layerDepths = new int[height];
        int[] layerXOffsets = new int[height];
        int[] layerZOffsets = new int[height];

        for (int y = 0; y < height; y++) {
            var layer = layers.get(y);
            layerWidths[y] = layer.width;
            layerDepths[y] = layer.depth;
            layerXOffsets[y] = layer.xOffset;
            layerZOffsets[y] = layer.zOffset;
        }

        for (int y = 0; y < height; y++) {
            int currentWidth = layerWidths[y];
            int currentDepth = layerDepths[y];
            int xOffset = layerXOffsets[y];
            int zOffset = layerZOffsets[y];

            for (int x = 0; x < currentWidth; x++) {
                for (int z = 0; z < currentDepth; z++) {
                    int localX = x + xOffset;
                    int localZ = z + zOffset;

                    // Courtyard hole is excluded from contains(); place floor then skip before occupancy check.
                    if (footprint.isCourtyardHole(localX, localZ)) {
                        if (y == 0) {
                            SemanticPart part = SemanticPart.COURTYARD_FLOOR;
                            String block = getBlockForPart(part, semantic, palette);
                            if (!block.isEmpty()) {
                                out.add(new BlockPatch(
                                        BlockPatch.PLACE,
                                        rp.x() + mass.offsetX + localX,
                                        rp.y() + mass.offsetY + y,
                                        rp.z() + mass.offsetZ + localZ,
                                        block
                                ));
                            }
                        }
                        continue;
                    }

                    if (!footprint.contains(localX, localZ)) {
                        continue;
                    }

                    // Explicit open masses are pavilion frames. Do not reinterpret their
                    // absent walls as a hollow enclosed house (or inject default windows).
                    if (com.formacraft.common.generation.component.util.OpenFramePolicy.isOpen(massParams)) {
                        boolean post = com.formacraft.common.generation.component.util.OpenFramePolicy
                                .isPost(footprint, localX, localZ, currentWidth, currentDepth, massParams);
                        String block = y == 0 ? getBlockForPart(SemanticPart.FLOOR, semantic, palette)
                                : post ? com.formacraft.common.generation.component.util.ComponentParamParsers.stringParam(
                                        massParams, getBlockForPart(SemanticPart.WALL, semantic, palette),
                                        "pillar_block", "pillarBlock")
                                : "minecraft:air";
                        out.add(new BlockPatch("minecraft:air".equals(block) ? BlockPatch.REMOVE : BlockPatch.PLACE,
                                rp.x() + mass.offsetX + localX, rp.y() + mass.offsetY + y,
                                rp.z() + mass.offsetZ + localZ, block));
                        continue;
                    }

                    // Seal only exposed shoulders before hollowing or facade openings.
                    // The original footprint and courtyard void have already been checked.
                    if (com.formacraft.common.generation.component.util.ResolvedFacadeLayers
                            .exposedAbove(layers, y, localX, localZ)) {
                        int terraceX = rp.x() + mass.offsetX + localX;
                        int terraceY = rp.y() + mass.offsetY + y;
                        int terraceZ = rp.z() + mass.offsetZ + localZ;
                        GeneratedSurfaceCapture.record(terraceX, terraceY, terraceZ,
                                GeneratedSurfaceCapture.Role.ROOF);
                        out.add(new BlockPatch(BlockPatch.PLACE, terraceX, terraceY, terraceZ,
                                getBlockForPart(SemanticPart.FLOOR, semantic, palette)));
                        continue;
                    }

                    if (hasInterior && x >= wallThickness && x < currentWidth-wallThickness
                            && z >= wallThickness && z < currentDepth-wallThickness
                            && isInteriorSpace(localX, localZ, width, depth, y, height, wallThickness, footprint)) {
                        if (floorSlabYs.contains(y)) {
                            SemanticPart part = SemanticPart.FLOOR;
                            String block = getBlockForPart(part, semantic, palette);
                            if (block.isEmpty()) {
                                block = getBlockForPart(SemanticPart.COURTYARD_FLOOR, semantic, palette);
                            }
                            if (!block.isEmpty()) {
                                out.add(new BlockPatch(
                                        BlockPatch.PLACE,
                                        rp.x() + mass.offsetX + localX,
                                        rp.y() + mass.offsetY + y,
                                        rp.z() + mass.offsetZ + localZ,
                                        block
                                ));
                            }
                        } else {
                            // Explicit air clears pre-existing terrain and previously generated interiors.
                            out.add(new BlockPatch(BlockPatch.REMOVE,
                                    rp.x() + mass.offsetX + localX, rp.y() + mass.offsetY + y,
                                    rp.z() + mass.offsetZ + localZ, "minecraft:air"));
                        }
                        continue;
                    }

                    int surfaceX = rp.x() + mass.offsetX + localX;
                    int surfaceY = rp.y() + mass.offsetY + y;
                    int surfaceZ = rp.z() + mass.offsetZ + localZ;
                    // Phase 02.3.3.1/02.3.4: shared-wall / opening omit + protected voids.
                    if (MassBooleanComposition.inPackRange3(surfaceX, surfaceY, surfaceZ)) {
                        long surfaceKey = MassBooleanComposition.pack3(surfaceX, surfaceY, surfaceZ);
                        if (junctionOmit != null && !junctionOmit.isEmpty()
                                && junctionOmit.contains(surfaceKey)) {
                            continue;
                        }
                    }
                    // Host-local protect only; plan-space index runs in EmitPass after slot shift.
                    if (semantic.source() != null
                            && MassBooleanComposition.inPackRange3(localX, y, localZ)
                            && MassBooleanComposition.protectedVoidKeys(semantic.source())
                            .contains(MassBooleanComposition.pack3(localX, y, localZ))) {
                        continue;
                    }
                    if (x == 0 || z == 0 || x == currentWidth-1 || z == currentDepth-1
                            || isExteriorWallPosition(localX, localZ, footprint))
                        GeneratedSurfaceCapture.record(surfaceX, surfaceY, surfaceZ,
                                GeneratedSurfaceCapture.Role.WALL);

                    boolean forbiddenGableWindow = false;
                    if (semantic.source() != null) {
                        forbiddenGableWindow = semantic.source().params() != null
                                && Boolean.FALSE.equals(semantic.source().params().get("gable_windows"))
                                && (depth >= width ? localZ == 0 || localZ == depth - 1 : localX == 0 || localX == width - 1);
                    }
                    boolean flankWindow = isEntranceFlankWindow(localX, localZ, width, depth, y, footprint,
                            massParams, doorFacing);
                    if ((hasWindows || flankWindow) && !forbiddenGableWindow
                            && (flankWindow || isWindowPosition(localX, localZ, width, depth, y, height,
                            footprint, windowSpacing, userFloorHeight))
                            && !isOpeningSuppressed(localX, localZ, y, width, depth, userFloorHeight,
                            suppressWindowFaces, suppressWindowRegions)) {
                        SemanticPart part = SemanticPart.WINDOW;
                        GeneratedSurfaceCapture.record(surfaceX, surfaceY, surfaceZ,
                                GeneratedSurfaceCapture.Role.WINDOW);
                        String block = getBlockForPart(part, semantic, palette);
                        if (block.isEmpty()) {
                            block = "minecraft:glass";
                        }
                        out.add(new BlockPatch(
                                BlockPatch.PLACE,
                                rp.x() + mass.offsetX + localX,
                                rp.y() + mass.offsetY + y,
                                rp.z() + mass.offsetZ + localZ,
                                block
                        ));
                        continue;
                    }

                    if (hasDoors && isDoorPosition(localX, localZ, width, depth, y, footprint, doorFacing)
                            && !isOpeningSuppressed(localX, localZ, y, width, depth, userFloorHeight,
                            suppressDoorFaces, suppressDoorRegions)) {
                        SemanticPart part = SemanticPart.DOORWAY;
                        if (y > 0) GeneratedSurfaceCapture.record(surfaceX, surfaceY, surfaceZ,
                                GeneratedSurfaceCapture.Role.DOOR_OPENING);
                        String block = getBlockForPart(part, semantic, palette);
                        if (block.isEmpty()) {
                            block = "minecraft:air";
                        }
                        if (y == 0) {
                            part = SemanticPart.WALL_ACCENT;
                            block = getBlockForPart(part, semantic, palette);
                            out.add(new BlockPatch(
                                    BlockPatch.PLACE,
                                    rp.x() + mass.offsetX + localX,
                                    rp.y() + mass.offsetY + y,
                                    rp.z() + mass.offsetZ + localZ,
                                    block
                            ));
                        }
                        continue;
                    }

                    if (hasRoof && y >= height - 1) {
                        GeneratedSurfaceCapture.record(surfaceX, surfaceY, surfaceZ,
                                GeneratedSurfaceCapture.Role.ROOF);
                        SemanticPart part = SemanticPart.ROOF_SURFACE;
                        String block = getBlockForPart(part, semantic, palette);
                        if (block.isEmpty()) {
                            part = SemanticPart.ROOF;
                            block = getBlockForPart(part, semantic, palette);
                        }
                        out.add(new BlockPatch(
                                BlockPatch.PLACE,
                                rp.x() + mass.offsetX + localX,
                                rp.y() + mass.offsetY + y,
                                rp.z() + mass.offsetZ + localZ,
                                block
                        ));
                        continue;
                    }

                    if (hasDecor && isDecorPosition(localX, localZ, width, depth, y, height, footprint)) {
                        SemanticPart part = SemanticPart.WALL_ACCENT;
                        String block = getBlockForPart(part, semantic, palette);
                        if (block.isEmpty()) {
                            part = SemanticPart.WALL_ACCENT;
                            block = getBlockForPart(part, semantic, palette);
                        }
                        out.add(new BlockPatch(
                                BlockPatch.PLACE,
                                rp.x() + mass.offsetX + localX,
                                rp.y() + mass.offsetY + y,
                                rp.z() + mass.offsetZ + localZ,
                                block
                        ));
                        continue;
                    }

                    SemanticPart part = determinePart(y, height, width, depth, localX, localZ, footprint);
                    String block = getBlockForPart(part, semantic, palette);

                    // A2/A4: apply facade rhythm + optional cutout to solid wall cells only
                    // (windows/doors/roof already handled and skipped above).
                    if (styleActive && (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE)) {
                        boolean isExterior = isExteriorWallPosition(localX, localZ, footprint);
                        boolean isEdgeZ = (localZ == 0 || localZ == depth - 1);

                        // A2: material rhythm (gradient/striped) + composition profile (plinth/pilasters/…).
                        String styled = com.formacraft.common.generation.component.util.ComponentFacadeStyler
                                .applyWallPattern(block, facadeTrimId, facadeFoundationId,
                                        facadeStyle.pattern(), y, height);
                        styled = com.formacraft.common.generation.component.util.ComponentFacadeStyler
                                .applyFacadeProfile(styled, block, facadeTrimId, facadeFoundationId,
                                        facadeStyle.profile(), isExterior, isEdgeZ,
                                        localX, y, localZ, width, depth, userFloorHeight,
                                        isEdgeZ ? widthRhythm.pilasterAxes() : depthRhythm.pilasterAxes(),
                                        isEdgeZ ? localX : localZ);
                        if (styled != null && !styled.isEmpty()) {
                            block = styled;
                        }

                        // A4: perforation / tracery on exterior body walls (opt-in via param).
                        if (facadeStyle.hasCutout() && isExterior && part == SemanticPart.WALL
                                && !isCornerPosition(localX, localZ, footprint)) {
                            int u = isEdgeZ ? localX : localZ;
                            int uSize = isEdgeZ ? width : depth;
                            var cell = com.formacraft.common.generation.component.util.FacadePatternDsl
                                    .cellAt(facadeStyle.cutout(), u, y, uSize, height);
                            if (cell == com.formacraft.common.generation.component.util.FacadePatternDsl.Cell.AIR) {
                                block = "minecraft:air";
                                GeneratedSurfaceCapture.record(surfaceX, surfaceY, surfaceZ,
                                        GeneratedSurfaceCapture.Role.FACADE_OPENING);
                            } else if (cell == com.formacraft.common.generation.component.util.FacadePatternDsl.Cell.FRAME
                                    && facadeTrimId != null && !facadeTrimId.isBlank()) {
                                block = facadeTrimId;
                            }
                        }
                    }

                    if ((part == SemanticPart.WALL || part == SemanticPart.WALL_BASE)
                            && isExteriorWallPosition(localX, localZ, footprint)
                            && !com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(null,massParams)) {
                        block = com.formacraft.common.generation.component.util.StyleWallPattern.apply(
                                block, getBlockForPart(SemanticPart.WALL_ACCENT,semantic,palette), massParams,
                                localX,y,localZ,width,depth,userFloorHeight);
                    }
                    out.add(new BlockPatch(
                            BlockPatch.PLACE,
                            rp.x() + mass.offsetX + localX,
                            rp.y() + mass.offsetY + y,
                            rp.z() + mass.offsetZ + localZ,
                            block
                    ));
                }
            }
        }
    }

    static java.util.Set<String> parseSuppressFaces(Map<String, Object> params, String key) {
        if (params == null || key == null) return java.util.Set.of();
        Object raw = params.get(key);
        if (raw == null) return java.util.Set.of();
        var out = new java.util.LinkedHashSet<String>();
        if (raw instanceof java.util.List<?> list) {
            for (Object o : list) {
                if (o != null && !o.toString().isBlank()) out.add(o.toString().trim().toUpperCase(java.util.Locale.ROOT));
            }
        } else {
            for (String part : raw.toString().split("[,|;\\s]+")) {
                if (!part.isBlank()) out.add(part.trim().toUpperCase(java.util.Locale.ROOT));
            }
        }
        return out;
    }

    static java.util.Set<String> solidFacesFromFeatures(Component c) {
        var out = new java.util.LinkedHashSet<String>();
        if (c == null || c.features() == null) return out;
        for (String f : c.features()) {
            if (f == null) continue;
            String fl = f.toLowerCase(java.util.Locale.ROOT);
            if (fl.contains("east_west_solid") || fl.contains("east_west:no_openings")
                    || fl.contains("walls:east_west")) {
                out.add("EAST");
                out.add("WEST");
            }
            if (fl.contains("north_south_solid") || fl.contains("north_south:no_openings")
                    || fl.contains("walls:north_south")) {
                out.add("NORTH");
                out.add("SOUTH");
            }
        }
        return out;
    }

    static java.util.Set<String> windowFacesFromFacadeRatios(Map<String, Object> params) {
        if (params == null) return java.util.Set.of();
        Double n = ComponentParamParsers.doubleOrNull(params, "facade_ratio_north", "facadeRatioNorth");
        Double s = ComponentParamParsers.doubleOrNull(params, "facade_ratio_south", "facadeRatioSouth");
        Double e = ComponentParamParsers.doubleOrNull(params, "facade_ratio_east", "facadeRatioEast");
        Double w = ComponentParamParsers.doubleOrNull(params, "facade_ratio_west", "facadeRatioWest");
        if (n == null && s == null && e == null && w == null) return java.util.Set.of();
        var out = new java.util.LinkedHashSet<String>();
        if (n != null && n > 0) out.add("NORTH");
        if (s != null && s > 0) out.add("SOUTH");
        if (e != null && e > 0) out.add("EAST");
        if (w != null && w > 0) out.add("WEST");
        return out;
    }

    /**
     * Local facade labels relative to MASS footprint (after FacadeDirection.worldToLocal):
     * z=0 SOUTH, z=max NORTH, x=0 EAST, x=max WEST (matches {@link #isDoorPosition}).
     */
    static boolean isFaceSuppressed(int x, int z, int width, int depth, java.util.Set<String> faces) {
        if (faces == null || faces.isEmpty()) return false;
        String face = localFaceAt(x, z, width, depth);
        return face != null && faces.contains(face);
    }

    static String localFaceAt(int x, int z, int width, int depth) {
        if (z <= 0) return "SOUTH";
        if (z >= depth - 1) return "NORTH";
        if (x <= 0) return "EAST";
        if (x >= width - 1) return "WEST";
        return null;
    }

    @SuppressWarnings("unchecked")
    static java.util.List<java.util.Map<String, Object>> parseSuppressRegions(Map<String, Object> params, String key) {
        if (params == null || key == null) return java.util.List.of();
        Object raw = params.get(key);
        if (!(raw instanceof java.util.List<?> list) || list.isEmpty()) return java.util.List.of();
        var out = new java.util.ArrayList<java.util.Map<String, Object>>();
        for (Object o : list) {
            if (o instanceof java.util.Map<?, ?> m) {
                java.util.Map<String, Object> copy = new java.util.LinkedHashMap<>();
                for (var e : m.entrySet()) {
                    if (e.getKey() != null) copy.put(String.valueOf(e.getKey()), e.getValue());
                }
                out.add(copy);
            }
        }
        return out;
    }

    /**
     * When {@code regions} is non-empty, only region face+floor matches suppress (no fall-through).
     * When regions empty, {@code faces} suppresses the whole local wall height.
     */
    static boolean isOpeningSuppressed(int x, int z, int y, int width, int depth, int floorHeight,
                                       java.util.Set<String> faces,
                                       java.util.List<java.util.Map<String, Object>> regions) {
        String face = localFaceAt(x, z, width, depth);
        if (face == null) return false;
        if (regions != null && !regions.isEmpty()) {
            int fh = Math.max(1, floorHeight > 0 ? floorHeight : 3);
            int floorIndex = Math.max(0, y / fh);
            for (var region : regions) {
                if (region == null) continue;
                Object rf = region.get("face");
                if (rf == null || !face.equalsIgnoreCase(String.valueOf(rf).trim())) continue;
                Integer min = intOrNull(region.get("min_floor"));
                Integer max = intOrNull(region.get("max_floor"));
                if (min != null && floorIndex < min) continue;
                if (max != null && floorIndex > max) continue;
                return true;
            }
            return false;
        }
        return isFaceSuppressed(x, z, width, depth, faces);
    }

    private static Integer intOrNull(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(v.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 检查是否是窗户位置
     */
    private boolean isWindowPosition(int x, int z, int width, int depth, int y, int height,
                                     com.formacraft.common.generation.component.util.ResolvedFootprint footprint,
                                     int spacing, int floorHeight) {
        boolean isMiddleHeight = (y > 0 && y < height - 1);
        if (!isMiddleHeight || !isWindowBand(y, height, floorHeight)) {
            return false;
        }
        boolean isExterior = isExteriorWallPosition(x, z, footprint);
        if (!isExterior) {
            return false;
        }
        if (isCornerPosition(x, z, footprint)) {
            return false;
        }
        return isWindowSpacing(x, z, spacing);
    }

    /** One door + two flanking windows on the entrance facade when requested. */
    private boolean isEntranceFlankWindow(int x, int z, int width, int depth, int y,
                                          com.formacraft.common.generation.component.util.ResolvedFootprint footprint,
                                          Map<String, Object> params,
                                          com.formacraft.common.llm.dto.GlobalConstraints.Facing facing) {
        if (params == null || footprint == null) return false;
        int flank = ComponentParamParsers.intParam(params, 0, "entrance_flank_windows", "entranceFlankWindows");
        if (flank <= 0) return false;
        if (y <= 0 || !isExteriorWallPosition(x, z, footprint) || isCornerPosition(x, z, footprint)) {
            return false;
        }
        int centerX = width / 2;
        int centerZ = depth / 2;
        // Door bay is ~1–3 cells at center; place one window cell on each side.
        return switch (facing != null ? facing : com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH) {
            case SOUTH -> z <= 0 && (x == centerX - 2 || x == centerX + 2);
            case NORTH -> z >= depth - 1 && (x == centerX - 2 || x == centerX + 2);
            case EAST -> x <= 0 && (z == centerZ - 2 || z == centerZ + 2);
            case WEST -> x >= width - 1 && (z == centerZ - 2 || z == centerZ + 2);
        };
    }

    private boolean isWindowBand(int y, int height, int floorHeight) {
        if (y <= 0 || y >= height - 1) {
            return false;
        }
        int bandHeight = Math.max(1, floorHeight > 0 ? floorHeight : 3);
        int localY = Math.floorMod(y, bandHeight);
        return localY > 0 && localY < bandHeight - 1;
    }

    /**
     * 检查是否是门位置
     */
    private boolean isDoorPosition(int x, int z, int width, int depth, int y,
                                   com.formacraft.common.generation.component.util.ResolvedFootprint footprint,
                                   com.formacraft.common.llm.dto.GlobalConstraints.Facing facing) {
        if (y >= 3) {
            return false;
        }
        if (!isExteriorWallPosition(x, z, footprint)) {
            return false;
        }
        int centerX = width / 2;
        int centerZ = depth / 2;
        boolean isCenter = (x >= centerX - 1 && x <= centerX + 1) || (z >= centerZ - 1 && z <= centerZ + 1);

        return switch (facing) {
            case NORTH -> z >= depth - 1 && isCenter;
            case EAST -> x <= 0 && isCenter;
            case WEST -> x >= width - 1 && isCenter;
            case SOUTH -> z <= 0 && isCenter;
        };
    }

    /**
     * 检查是否是装饰位置
     */
    private boolean isDecorPosition(int x, int z, int width, int depth, int y, int height,
                                    com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        boolean isTop = (y >= height - 2);
        boolean isExterior = isExteriorWallPosition(x, z, footprint);
        boolean isCorner = isCornerPosition(x, z, footprint);
        return (isTop || isCorner) && isExterior && (y > 0);
    }

    /**
     * 检查是否有特定特征
     */
    private boolean hasFeature(Component c, String... keywords) {
        if (c.features() == null) return false;
        for (String feature : c.features()) {
            if (feature == null) continue;
            String lower = feature.toLowerCase();
            for (String keyword : keywords) {
                if (lower.contains(keyword.toLowerCase())) {
                    return true;
                }
            }
        }
        return false;
    }

    private String getStyleProfile(SemanticComponent semantic) {
        // 1. 优先使用 SemanticComponent 中的 styleProfile
        if (semantic.styleProfile() != null && !semantic.styleProfile().isBlank()) {
            String profile = semantic.styleProfile().trim();
            // 映射 LLM 返回的风格名称到系统支持的风格
            String upper = profile.toUpperCase();
            if (upper.contains("GOTHIC")) {
                return "MEDIEVAL_CLASSIC"; // 哥特式使用中世纪风格
            }
            if (upper.contains("CHINESE_ROYAL") || upper.contains("CHINESE_IMPERIAL") || upper.contains("CHINESE_PALACE")
                    || (upper.contains("CHINESE") && (upper.contains("ROYAL") || upper.contains("IMPERIAL") || upper.contains("PALACE")))) {
                return "CHINESE_ROYAL";
            }
            if (upper.contains("CHINESE") && (upper.contains("TRADITIONAL") || upper.contains("TRAD"))) {
                return "HUI_STYLE_VILLA"; // 映射到徽派风格
            }
            if (upper.contains("CHINESE") || upper.contains("HUI")) {
                return "HUI_STYLE_VILLA";
            }
            return profile; // 其他风格直接返回
        }

        // 2. 尝试从 Component 的 features 推断风格
        Component c = semantic.source();
        if (c != null && c.features() != null) {
            for (String feature : c.features()) {
                if (feature != null) {
                    String lower = feature.toLowerCase();
                    if (lower.contains("gothic") || lower.contains("pointed_arches") || 
                        lower.contains("flying_buttresses") || lower.contains("ribbed_vaults")) {
                        return "MEDIEVAL_CLASSIC"; // 哥特式特征
                    }
                    if (lower.contains("imperial") || lower.contains("royal") || lower.contains("palace")
                            || lower.contains("vermilion") || lower.contains("golden")) {
                        return "CHINESE_ROYAL";
                    }
                    if (lower.contains("hui") || lower.contains("chinese") || 
                        lower.contains("white_walls") || lower.contains("black_tile")) {
                        return "HUI_STYLE_VILLA";
                    }
                }
            }
        }

        // 3. 根据 program 映射到风格
        if (semantic.slot() != null && semantic.slot().program() != null) {
            String programName = semantic.slot().program();
            if ("COMMERCIAL".equals(programName)) {
                return "MODERN_CLASSIC";
            } else if ("RESIDENTIAL".equals(programName)) {
                return "MEDIEVAL_CLASSIC";
            }
        }

        // 4. 默认返回
        return "MEDIEVAL_CLASSIC";
    }

    /**
     * 获取方块（优先使用动态解析，回退到传统 Palette）
     */
    private String getBlockForPart(SemanticPart part, SemanticComponent semantic, Palette palette) {
        if (semantic.source() != null && (part == SemanticPart.WALL_ACCENT || part == SemanticPart.WINDOW)) {
            String explicit = part == SemanticPart.WALL_ACCENT
                    ? getParamString(semantic.source().params(), "trim_block")
                    : getParamString(semantic.source().params(), "glass_block", "window_block");
            if (explicit != null && !explicit.isBlank()) return explicit.contains(":") ? explicit : "minecraft:"+explicit;
        }
        // Exact per-building material choices precede style-derived palettes.
        String materialKey = switch (part) {
            case WALL, WALL_BASE, WALL_ACCENT -> "wall_block";
            case FLOOR, COURTYARD_FLOOR -> "floor_block";
            case WINDOW -> "glass_block";
            default -> null;
        };
        if (materialKey != null && semantic.source() != null) {
            String explicit = getParamString(semantic.source().params(), materialKey);
            if (explicit != null && !explicit.isBlank()) {
                return explicit.contains(":") ? explicit : "minecraft:" + explicit;
            }
        }
        // 1. 优先使用动态解析（如果 LlmPlan 有 style_attributes）
        if (semantic.styleAttributes() != null) {
            String block = DynamicPaletteResolver.resolve(part, semantic.styleAttributes());
            if (block != null && !block.isEmpty()) {
                FormacraftMod.LOGGER.debug("MassMainGenerator: using DynamicPaletteResolver for {}: {}", part, block);
                return block;
            }
        }
        
        // 2. 尝试从 features 中提取材质信息（如果 style_attributes 为空）
        Component c = semantic.source();
        if (c != null && c.features() != null) {
            String block = extractBlockFromFeatures(part, c.features());
            if (block != null && !block.isEmpty()) {
                FormacraftMod.LOGGER.debug("MassMainGenerator: extracted block from features for {}: {}", part, block);
                return block;
            }
        }
        
        // 3. 回退到传统 Palette
        if (palette != null) {
            String block = palette.pick(part);
            if (block != null && !block.isEmpty()) {
                return block;
            }
        }
        
        // 4. 默认方块
        return getDefaultBlock(part);
    }
    
    /**
     * 从 features 中提取材质信息
     * 例如：features 中包含 "white_concrete" → 返回 "minecraft:white_concrete"
     */
    private String extractBlockFromFeatures(SemanticPart part, List<String> features) {
        if (features == null || features.isEmpty()) {
            return null;
        }
        
        for (String feature : features) {
            if (feature == null || feature.isBlank()) {
                continue;
            }
            
            String lower = feature.toLowerCase().trim();
            
            // 检查是否是直接的方块 ID（例如 "white_concrete", "glass", "glass_pane"）
            if (lower.contains("white_concrete") || lower.contains("white concrete")) {
                if (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE || part == SemanticPart.WALL_ACCENT) {
                    return "minecraft:white_concrete";
                }
            }
            if (lower.contains("glass_curtain") || lower.contains("curtain_wall") || 
                lower.contains("glass_pane") || (lower.contains("glass") && lower.contains("curtain"))) {
                if (part == SemanticPart.WINDOW) {
                    return "minecraft:glass_pane";
                }
            }
            if (lower.contains("glass") && !lower.contains("curtain")) {
                if (part == SemanticPart.WINDOW) {
                    return "minecraft:glass";
                }
            }
            if (lower.contains("black_concrete") || lower.contains("black concrete")) {
                if (part == SemanticPart.ROOF || part == SemanticPart.ROOF_SURFACE) {
                    return "minecraft:black_concrete";
                }
            }
            if (lower.contains("gray_concrete") || lower.contains("grey_concrete") || lower.contains("gray concrete")) {
                if (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE) {
                    return "minecraft:gray_concrete";
                }
            }
            if (lower.contains("metal") || lower.contains("steel") || lower.contains("iron")) {
                if (part == SemanticPart.DECOR || part == SemanticPart.WALL_ACCENT) {
                    return "minecraft:iron_block";
                }
            }
            if (lower.contains("concrete") && !lower.contains("white") && !lower.contains("black") && !lower.contains("gray")) {
                // 默认混凝土（灰色）
                if (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE) {
                    return "minecraft:gray_concrete";
                }
            }
        }
        
        return null;
    }
    
    /**
     * 获取默认方块
     */
    private String getDefaultBlock(SemanticPart part) {
        return switch (part) {
            case WALL, WALL_BASE, FLOOR, COURTYARD_FLOOR -> "minecraft:stone_bricks";
            case ROOF, ROOF_SURFACE -> "minecraft:spruce_planks";
            case DECOR -> "minecraft:stone_brick_slab";
            case WINDOW -> "minecraft:glass";
            case DOORWAY -> "minecraft:air";
            default -> "minecraft:stone";
        };
    }

    /**
     * 检查是否是内部空间（需要留空）
     */
    private boolean isInteriorSpace(int x, int z, int width, int depth, int y, int height,
                                    int wallThickness,
                                    com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        if (y >= height - 1) {
            return false;
        }
        return isInsideInnerFootprint(x, z, width, depth, wallThickness, footprint);
    }

    private SemanticPart determinePart(int y, int height, int width, int depth, int x, int z,
                                       com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        // 基础部分
        if (y == 0) {
            return SemanticPart.WALL_BASE;
        }
        
        // 顶部
        if (y >= height - 1) {
            return SemanticPart.WALL_ACCENT;
        }
        
        if (isCornerPosition(x, z, footprint)) {
            return SemanticPart.WALL_ACCENT;
        }
        isExteriorWallPosition(x, z, footprint);

        // 内部（填充）
        return SemanticPart.WALL;
    }

    private void emitPlate(
            List<BlockPatch> out,
            SemanticComponent semantic,
            Component c,
            Map<String, Object> params,
            Vec3i actualRp,
            int width,
            int depth,
            String floor
    ) {
        var role = com.formacraft.common.generation.component.util.HostedPlateOccupancy.resolveRole(params);
        String hostId = getParamString(params, "host_id", "hostId");
        // 月台 / exterior platforms often omit plate_role=terrace; still skip host clip.
        boolean exteriorPlate = com.formacraft.common.generation.component.util.HostedPlateOccupancy
                .skipsHostFootprintClip(role) || looksExteriorMoonPlatform(c);
        boolean clipToHost = hostId != null && !exteriorPlate;

        com.formacraft.common.generation.component.util.BuildingGeometryContext.Entry hostEntry = null;
        if (clipToHost) {
            hostEntry = com.formacraft.common.generation.component.util.BuildingGeometryContext.get(hostId);
            if (hostEntry == null) {
                throw new IllegalArgumentException(
                        "E_HOST_GEOMETRY_MISSING: Host geometry missing for interior plate host_id=" + hostId);
            }
        }

        // Own footprint is independent of host clip: exterior 月台 with host_id may still be hexagon/etc.
        com.formacraft.common.generation.component.util.ResolvedFootprint selfFootprint = null;
        if (!clipToHost) {
            var explicitPlan = com.formacraft.common.generation.component.util.PlanPatternCatalog.extractExplicit(params);
            var explicitShape = com.formacraft.common.generation.component.util.FootprintShapeCatalog.extractExplicit(params);
            if (explicitPlan.isPresent() || explicitShape.isPresent()) {
                selfFootprint = com.formacraft.common.generation.component.util.ResolvedFootprint.resolve(
                        semantic, params, width, depth);
            }
        }

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int wx = actualRp.x() + x;
                int wy = actualRp.y();
                int wz = actualRp.z() + z;
                if (clipToHost
                        && !com.formacraft.common.generation.component.util.HostedPlateOccupancy
                        .allowsHostedInteriorCell(hostEntry.geometry(), hostEntry.originMinCorner(),
                                wx, wy, wz)) {
                    continue;
                }
                if (selfFootprint != null && !selfFootprint.contains(x, z)) {
                    continue;
                }
                out.add(new BlockPatch(BlockPatch.PLACE, wx, wy, wz, floor));
            }
        }
        // Interior floors: empty host-clip must stay empty (surfaces planning errors).
        // Mis-tagged exterior platforms already skipped clip via exteriorPlate above.
    }

    private static boolean looksExteriorMoonPlatform(Component c) {
        if (c == null) return false;
        StringBuilder sb = new StringBuilder();
        if (c.params() != null) {
            Object id = c.params().get("component_id");
            if (id == null) id = c.params().get("componentId");
            if (id != null) sb.append(id).append(' ');
        }
        if (c.features() != null) {
            for (String f : c.features()) {
                if (f != null) sb.append(f).append(' ');
            }
        }
        String blob = sb.toString();
        if (blob.isEmpty()) return false;
        String lower = blob.toLowerCase(Locale.ROOT);
        return blob.contains("月台") || lower.contains("yuetai") || lower.contains("moon_platform")
                || lower.contains("moon-platform") || lower.contains("forecourt")
                || lower.contains("exterior_platform");
    }

    private static com.formacraft.common.generation.component.util.ResolvedBuildingGeometry resolveMassGeometry(
            SemanticComponent semantic,
            Map<String, Object> massParams,
            int width,
            int depth,
            int height
    ) {
        String componentId = massParams == null || massParams.get("component_id") == null
                ? null
                : String.valueOf(massParams.get("component_id")).trim();
        var cached = com.formacraft.common.generation.component.util.BuildingGeometryContext.get(componentId);
        // Nested masses share the host component_id in parent params; only reuse cache when the
        // requested envelope matches (otherwise annexes inherit the primary  footprint).
        if (cached != null && cached.geometry() != null
                && cached.geometry().footprint() != null
                && cached.geometry().footprint().width() == width
                && cached.geometry().footprint().depth() == depth
                && cached.geometry().layers().size() == height) {
            return cached.geometry();
        }
        var geom = com.formacraft.common.generation.component.util.ResolvedBuildingGeometry.resolve(
                semantic, width, depth, height);
        if (componentId != null && !componentId.isEmpty() && geom != null
                && semantic.source() != null && semantic.source().dimensions() != null
                && semantic.source().dimensions().width() == width
                && semantic.source().dimensions().depth() == depth
                && semantic.source().dimensions().height() == height) {
            com.formacraft.common.generation.component.util.BuildingGeometryContext.put(
                    componentId, geom,
                    com.formacraft.common.generation.component.util.ComponentFootprintUtil
                            .resolveMinCornerOrigin(semantic.source()));
        }
        return geom;
    }

    private static FootprintShape mapFootprintShape(
            com.formacraft.common.generation.component.util.ResolvedFootprint.FootprintShape shape) {
        return switch (shape) {
            case CIRCLE -> FootprintShape.CIRCLE;
            case ROUNDED_RECT -> FootprintShape.ROUNDED_RECT;
            case HEXAGON -> FootprintShape.HEXAGON;
            case OCTAGON -> FootprintShape.OCTAGON;
            default -> FootprintShape.RECTANGLE;
        };
    }

    private static PatternConfig mapPatternConfig(
            com.formacraft.common.generation.component.util.ResolvedFootprint fp) {
        PlanPattern pattern = switch (fp.pattern()) {
            case CROSS -> PlanPattern.CROSS;
            case CUT_CORNERS -> PlanPattern.CUT_CORNERS;
            case L_SHAPE -> PlanPattern.L_SHAPE;
            case COURTYARD -> PlanPattern.COURTYARD;
            default -> PlanPattern.NONE;
        };
        return new PatternConfig(pattern, fp.patternSize(), fp.courtyardRatio(), fp.lCorner());
    }

    private PatternConfig resolvePlanPattern(Map<String, Object> params, SemanticComponent semantic,
                                             int width, int depth, FootprintShape shape) {
        var fp = com.formacraft.common.generation.component.util.ResolvedFootprint.resolve(
                semantic, params, width, depth);
        return mapPatternConfig(fp);
    }

    private static String normalizeCorner(String value) {
        if (value == null) return null;
        String v = value.trim().toLowerCase();
        if (v.isEmpty()) return null;
        if (v.contains("nw") || (v.contains("north") && v.contains("west"))
                || v.contains("top_left") || v.contains("upper_left") || v.contains("left_top")) {
            return "NW";
        }
        if (v.contains("ne") || (v.contains("north") && v.contains("east"))
                || v.contains("top_right") || v.contains("upper_right") || v.contains("right_top")) {
            return "NE";
        }
        if (v.contains("sw") || (v.contains("south") && v.contains("west"))
                || v.contains("bottom_left") || v.contains("lower_left") || v.contains("left_bottom")) {
            return "SW";
        }
        if (v.contains("se") || (v.contains("south") && v.contains("east"))
                || v.contains("bottom_right") || v.contains("lower_right") || v.contains("right_bottom")) {
            return "SE";
        }
        return null;
    }

    private static boolean containsKeyword(List<String> keywords, String... tokens) {
        if (keywords == null || tokens == null) return false;
        for (String kw : keywords) {
            if (kw == null) continue;
            String lower = kw.toLowerCase();
            for (String token : tokens) {
                if (token == null) continue;
                if (lower.contains(token.toLowerCase())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isInCrossArms(int x, int z, int width, int depth, int size) {
        int arm = Math.max(1, Math.min(size, Math.min(width, depth)));
        if (arm >= width || arm >= depth) {
            return true;
        }
        int startX = (width - arm) / 2;
        int endX = startX + arm - 1;
        int startZ = (depth - arm) / 2;
        int endZ = startZ + arm - 1;
        return (x >= startX && x <= endX) || (z >= startZ && z <= endZ);
    }

    private static boolean isInCornerCut(int x, int z, int width, int depth, int size) {
        if (size <= 0) return false;
        int cut = Math.max(1, Math.min(size, Math.min(width, depth) - 1));
        boolean left = x < cut;
        boolean right = x >= width - cut;
        boolean top = z < cut;
        boolean bottom = z >= depth - cut;
        return (left && top) || (left && bottom) || (right && top) || (right && bottom);
    }

    private static boolean isInLCut(int x, int z, int width, int depth, int size, String corner) {
        if (size <= 0) return false;
        int cut = Math.max(1, Math.min(size, Math.min(width, depth) - 1));
        String c = corner != null ? corner : "NE";
        return switch (c) {
            case "NW" -> x < cut && z < cut;
            case "SW" -> x < cut && z >= depth - cut;
            case "SE" -> x >= width - cut && z >= depth - cut;
            default -> x >= width - cut && z < cut;
        };
    }

    private static boolean isInCourtyardHole(int x, int z, int width, int depth, PatternConfig pattern) {
        return isInCourtyardHole(x, z, width, depth, pattern, 1);
    }

    private static boolean isInCourtyardHole(int x, int z, int width, int depth, PatternConfig pattern,
                                            int wallThickness) {
        if (pattern == null || pattern.pattern != PlanPattern.COURTYARD) {
            return false;
        }
        if (width < 3 || depth < 3) {
            return false;
        }
        double ratio = pattern.ratio;
        if (ratio <= 0.0) {
            ratio = 0.35;
        }
        int wt = Math.max(1, wallThickness);
        int maxHoleW = Math.max(1, width - 2 * wt);
        int maxHoleD = Math.max(1, depth - 2 * wt);
        int holeWidth = Math.max(1, Math.min(maxHoleW, (int) Math.round(width * ratio)));
        int holeDepth = Math.max(1, Math.min(maxHoleD, (int) Math.round(depth * ratio)));
        int startX = (width - holeWidth) / 2;
        int startZ = (depth - holeDepth) / 2;
        int endX = startX + holeWidth - 1;
        int endZ = startZ + holeDepth - 1;
        return x >= startX && x <= endX && z >= startZ && z <= endZ;
    }

    private int resolveCornerRadius(Map<String, Object> params, int width, int depth, FootprintShape shape) {
        int radius = ComponentParamParsers.intParam(params, 0, "corner_radius", "cornerRadius");
        if (radius <= 0 && shape == FootprintShape.ROUNDED_RECT) {
            radius = Math.max(1, Math.min(width, depth) / 6);
        }
        int max = Math.max(1, Math.min(width, depth) / 2);
        return Math.max(0, Math.min(radius, max));
    }

    private List<MassConfig> resolveMasses(Map<String, Object> params, SemanticComponent semantic,
                                          int width, int depth, int height,
                                          FootprintShape baseShape, int cornerRadius,
                                          PatternConfig basePattern) {
        List<MassConfig> masses = new ArrayList<>();
        for (var resolved : com.formacraft.common.generation.component.util.ResolvedMassPart.resolve(semantic.source())) {
            Map<String, Object> m = resolved.sourceParams();
            int mw = resolved.dimensions().width(), md = resolved.dimensions().depth(), mh = resolved.dimensions().height();
            int ox = resolved.offset().x(), oy = resolved.offset().y(), oz = resolved.offset().z();
            if (ox == 0 && oy == 0 && oz == 0 && masses.isEmpty()) {
                masses.add(new MassConfig(0, 0, 0, mw, md, mh, baseShape, cornerRadius, basePattern));
                continue;
            }

            var subFp = com.formacraft.common.generation.component.util.ResolvedFootprint.resolve(
                    semantic, m, mw, md);
            FootprintShape shape = mapFootprintShape(subFp.shape());
            int cr = subFp.cornerRadius();
            PatternConfig pattern = mapPatternConfig(subFp);
            if (pattern.pattern == PlanPattern.NONE && basePattern != null && basePattern.pattern != null && basePattern.pattern != PlanPattern.NONE) {
                Map<String, Object> fallback = getStringObjectMap(basePattern);
                pattern = resolvePlanPattern(fallback, semantic, mw, md, shape);
            }
            masses.add(new MassConfig(ox, oy, oz, mw, md, mh, shape, cr, pattern));
        }

        return masses;
    }

    private static @NotNull Map<String, Object> getStringObjectMap(PatternConfig basePattern) {
        Map<String, Object> fallback = new java.util.HashMap<>();
        fallback.put("plan_type", basePattern.pattern.name().toLowerCase());
        if (basePattern.pattern == PlanPattern.COURTYARD && basePattern.ratio > 0.0) {
            fallback.put("courtyard_ratio", basePattern.ratio);
        } else if (basePattern.size > 0) {
            if (basePattern.pattern == PlanPattern.CROSS) {
                fallback.put("arm_width", basePattern.size);
            } else if (basePattern.pattern == PlanPattern.CUT_CORNERS) {
                fallback.put("corner_cut", basePattern.size);
            } else if (basePattern.pattern == PlanPattern.L_SHAPE) {
                fallback.put("l_cut", basePattern.size);
            }
        }
        if (basePattern.corner != null && !basePattern.corner.isBlank()) {
            fallback.put("l_corner", basePattern.corner);
        }
        return fallback;
    }

    private Double resolveVoidRatio(Map<String, Object> params, SemanticComponent semantic) {
        Double ratio = ComponentParamParsers.doubleOrNull(params, "void_ratio", "voidRatio");
        if (ratio != null) return clamp01(ratio);
        if (semantic != null && semantic.genome() != null && semantic.genome().structure != null) {
            Double v = semantic.genome().structure.voidRatio;
            if (v != null) return clamp01(v);
        }
        return null;
    }

    private Double resolveWindowRatio(Map<String, Object> params, SemanticComponent semantic) {
        Double ratio = ComponentParamParsers.doubleOrNull(params, "window_ratio", "windowRatio");
        if (ratio != null) return clamp01(ratio);
        return null;
    }

    private int resolveWallThickness(Map<String, Object> params, SemanticComponent semantic) {
        int override = ComponentParamParsers.intParam(params, -1, "wall_thickness", "wallThickness");
        if (override > 0) {
            // No fixed aesthetic cap; buildability is enforced by MassDesignValidator.
            return override;
        }
        Double massiveness = ComponentParamParsers.doubleOrNull(params, "massiveness");
        if (massiveness == null && semantic != null && semantic.genome() != null
                && semantic.genome().structure != null) {
            massiveness = semantic.genome().structure.massiveness;
        }
        if (massiveness != null) {
            if (massiveness >= 0.85) return 3;
            if (massiveness >= 0.65) return 2;
        }
        return 1;
    }

    private String resolveRoofType(Map<String, Object> params, SemanticComponent semantic) {
        return getParamString(params, "roof_type", "roofType");
    }

    /**
     * A2: resolve facade styling. Priority: explicit params &gt; feature hints &gt; conservative
     * style-derived default. Wall patterns (material noise) stay opt-in via params; only the
     * exterior composition profile gets a subtle default so styled builds gain relief without
     * randomizing materials.
     */
    private FacadeStyle resolveFacadeStyle(Map<String, Object> params, SemanticComponent semantic, String styleProfile) {
        if (com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(null, params))
            return new FacadeStyle(null, null, null);
        String profile = getParamString(params, "facade_profile", "facadeProfile", "facade");
        String pattern = getParamString(params, "wall_pattern", "wallPattern", "material_pattern", "materialPattern");
        // A4: opt-in wall perforation / tracery pattern (carve air + decorative frames).
        String cutout = getParamString(params, "facade_cutout", "cutout_pattern", "cutoutPattern",
                "perforation", "wall_cutout", "tracery");

        // Feature-derived profile (only when not explicitly set).
        if (profile == null && semantic != null && semantic.source() != null) {
            Component c = semantic.source();
            if (hasFeature(c, "pilaster", "pilasters", "buttress", "buttresses", "vertical_ribs", "ribs")) {
                profile = "vertical_pilasters";
            } else if (hasFeature(c, "mullion", "mullions", "curtain_wall", "glass_curtain", "grid_facade")) {
                profile = "mullion_grid";
            } else if (hasFeature(c, "base_plinth", "plinth", "podium", "stylobate")) {
                profile = "base_plinth";
            }
        }

        // Conservative style-derived default (profile only).
        if (profile == null && styleProfile != null) {
            String up = styleProfile.toUpperCase(Locale.ROOT);
            if (up.contains("MODERN") || up.contains("FUTURISTIC")) {
                profile = "mullion_grid";
            } else if (up.contains("GOTHIC") || up.contains("MEDIEVAL") || up.contains("CATHEDRAL") || up.contains("CHURCH")) {
                profile = "vertical_pilasters";
            }
        }

        return new FacadeStyle(profile, pattern, cutout);
    }

    private boolean isInsideFootprintBase(int x, int z, int width, int depth, FootprintShape shape, int cornerRadius) {
        if (x < 0 || z < 0 || x >= width || z >= depth) {
            return false;
        }
        if (shape == FootprintShape.RECTANGLE) {
            return true;
        }
        if (shape == FootprintShape.CIRCLE) {
            double cx = (width - 1) / 2.0;
            double cz = (depth - 1) / 2.0;
            double rx = Math.max(0.5, width / 2.0);
            double rz = Math.max(0.5, depth / 2.0);
            double dx = (x - cx) / rx;
            double dz = (z - cz) / rz;
            return (dx * dx + dz * dz) <= 1.0;
        }
        if (shape == FootprintShape.HEXAGON) {
            return com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideHexagon(x, z, width, depth, 0);
        }
        if (shape == FootprintShape.OCTAGON) {
            return com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideRegularOctagon(x, z, width, depth, 0);
        }
        int r = Math.max(0, Math.min(cornerRadius, Math.min(width, depth) / 2));
        if (r == 0) {
            return true;
        }
        int maxX = width - 1;
        int maxZ = depth - 1;
        boolean inXBand = x >= r && x <= maxX - r;
        boolean inZBand = z >= r && z <= maxZ - r;
        if (inXBand || inZBand) {
            return true;
        }
        int cornerX = x < r ? r - 1 : maxX - r + 1;
        int cornerZ = z < r ? r - 1 : maxZ - r + 1;
        double dx = x - cornerX;
        double dz = z - cornerZ;
        double rr = r - 0.5;
        return (dx * dx + dz * dz) <= (rr * rr);
    }

    private boolean isInsideFootprint(int x, int z, int width, int depth,
                                      FootprintShape shape, int cornerRadius,
                                      PatternConfig pattern) {
        if (!isInsideFootprintBase(x, z, width, depth, shape, cornerRadius)) {
            return false;
        }
        if (pattern == null || pattern.pattern == null || pattern.pattern == PlanPattern.NONE) {
            return true;
        }
        return switch (pattern.pattern) {
            case CROSS -> isInCrossArms(x, z, width, depth, pattern.size);
            case CUT_CORNERS -> !isInCornerCut(x, z, width, depth, pattern.size);
            case L_SHAPE -> !isInLCut(x, z, width, depth, pattern.size, pattern.corner);
            case COURTYARD -> !isInCourtyardHole(x, z, width, depth, pattern, 1);
            default -> true;
        };
    }

    private boolean isInsideInnerFootprint(int x, int z, int width, int depth, int wallThickness,
                                           com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        if (wallThickness <= 0) {
            return footprint.contains(x, z);
        }
        // Interior void: inside outer footprint, outside courtyard hole, and inset by wall thickness.
        if (!footprint.contains(x, z) || footprint.isCourtyardHole(x, z)) {
            return false;
        }
        if (x < wallThickness || z < wallThickness
                || x >= width - wallThickness || z >= depth - wallThickness) {
            return false;
        }
        // For non-rect shapes, also require a neighbor inset check via eroded footprint occupancy.
        return switch (footprint.shape()) {
            case RECTANGLE -> true;
            case CIRCLE -> {
                double cx = (width - 1) / 2.0;
                double cz = (depth - 1) / 2.0;
                double rx = Math.max(0.1, (width / 2.0) - wallThickness);
                double rz = Math.max(0.1, (depth / 2.0) - wallThickness);
                double dx = (x - cx) / rx;
                double dz = (z - cz) / rz;
                yield (dx * dx + dz * dz) <= 1.0;
            }
            case HEXAGON -> com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideHexagon(x, z, width, depth, wallThickness);
            case OCTAGON -> com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideRegularOctagon(x, z, width, depth, wallThickness);
            case ROUNDED_RECT -> {
                int r = Math.max(0, footprint.cornerRadius() - wallThickness);
                int iw = width - wallThickness * 2;
                int id = depth - wallThickness * 2;
                if (iw <= 0 || id <= 0) {
                    yield false;
                }
                yield isInsideFootprint(x - wallThickness, z - wallThickness, iw, id,
                        FootprintShape.ROUNDED_RECT, r,
                        new PatternConfig(PlanPattern.NONE, 0, 0.0, null));
            }
        };
    }

    private boolean isInsideInnerFootprint(int x, int z, int width, int depth, int wallThickness,
                                           FootprintShape shape, int cornerRadius,
                                           PatternConfig pattern) {
        if (wallThickness <= 0) {
            return isInsideFootprint(x, z, width, depth, shape, cornerRadius, pattern);
        }
        if (shape == FootprintShape.RECTANGLE) {
            int innerWidth = width - wallThickness * 2;
            int innerDepth = depth - wallThickness * 2;
            if (innerWidth <= 0 || innerDepth <= 0) {
                return false;
            }
            return isInsideFootprint(
                    x - wallThickness,
                    z - wallThickness,
                    innerWidth,
                    innerDepth,
                    FootprintShape.RECTANGLE,
                    0,
                    pattern
            );
        }
        if (shape == FootprintShape.CIRCLE) {
            double cx = (width - 1) / 2.0;
            double cz = (depth - 1) / 2.0;
            double rx = Math.max(0.1, (width / 2.0) - wallThickness);
            double rz = Math.max(0.1, (depth / 2.0) - wallThickness);
            double dx = (x - cx) / rx;
            double dz = (z - cz) / rz;
            return (dx * dx + dz * dz) <= 1.0;
        }
        if (shape == FootprintShape.HEXAGON) {
            return com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideHexagon(x, z, width, depth, wallThickness);
        }
        if (shape == FootprintShape.OCTAGON) {
            return com.formacraft.common.generation.component.util.ResolvedFootprint
                    .isInsideRegularOctagon(x, z, width, depth, wallThickness);
        }
        int innerWidth = width - wallThickness * 2;
        int innerDepth = depth - wallThickness * 2;
        if (innerWidth <= 0 || innerDepth <= 0) {
            return false;
        }
        return isInsideFootprint(
                x - wallThickness,
                z - wallThickness,
                innerWidth,
                innerDepth,
                FootprintShape.ROUNDED_RECT,
                Math.max(0, cornerRadius - wallThickness),
                pattern
        );
    }

    private boolean isExteriorWallPosition(int x, int z,
                                           com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        if (!footprint.contains(x, z)) {
            return false;
        }
        return !footprint.contains(x + 1, z)
                || !footprint.contains(x - 1, z)
                || !footprint.contains(x, z + 1)
                || !footprint.contains(x, z - 1);
    }

    private boolean isCornerPosition(int x, int z,
                                     com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {
        if (!isExteriorWallPosition(x, z, footprint)) {
            return false;
        }
        int outside = 0;
        if (!footprint.contains(x + 1, z)) outside++;
        if (!footprint.contains(x - 1, z)) outside++;
        if (!footprint.contains(x, z + 1)) outside++;
        if (!footprint.contains(x, z - 1)) outside++;
        return outside >= 2;
    }

    private boolean isExteriorWallPosition(int x, int z, int width, int depth,
                                           FootprintShape shape, int cornerRadius,
                                           PatternConfig pattern) {
        if (!isInsideFootprint(x, z, width, depth, shape, cornerRadius, pattern)) {
            return false;
        }
        return !isInsideFootprint(x + 1, z, width, depth, shape, cornerRadius, pattern)
                || !isInsideFootprint(x - 1, z, width, depth, shape, cornerRadius, pattern)
                || !isInsideFootprint(x, z + 1, width, depth, shape, cornerRadius, pattern)
                || !isInsideFootprint(x, z - 1, width, depth, shape, cornerRadius, pattern);
    }

    private boolean isCornerPosition(int x, int z, int width, int depth,
                                     FootprintShape shape, int cornerRadius,
                                     PatternConfig pattern) {
        if (!isExteriorWallPosition(x, z, width, depth, shape, cornerRadius, pattern)) {
            return false;
        }
        int outside = 0;
        if (!isInsideFootprint(x + 1, z, width, depth, shape, cornerRadius, pattern)) outside++;
        if (!isInsideFootprint(x - 1, z, width, depth, shape, cornerRadius, pattern)) outside++;
        if (!isInsideFootprint(x, z + 1, width, depth, shape, cornerRadius, pattern)) outside++;
        if (!isInsideFootprint(x, z - 1, width, depth, shape, cornerRadius, pattern)) outside++;
        return outside >= 2;
    }

    private boolean isWindowSpacing(int x, int z, int spacing) {
        int mod = Math.max(2, spacing);
        return ((x + z) % mod) == (mod / 2);
    }

    private int resolveWindowSpacing(Double windowRatio) {
        if (windowRatio == null) {
            return 3;
        }
        if (windowRatio >= 0.6) return 2;
        if (windowRatio >= 0.35) return 3;
        if (windowRatio >= 0.2) return 4;
        return 5;
    }

    private static boolean getParamBoolean(Map<String, Object> params, String... keys) {
        if (params == null || keys == null) return false;
        for (String key : keys) {
            if (key == null) continue;
            Object v = params.get(key);
            switch (v) {
                case Boolean b -> {
                    return b;
                }
                case String s -> {
                    String t = s.trim().toLowerCase(Locale.ROOT);
                    if (t.equals("true") || t.equals("1") || t.equals("yes")) return true;
                    if (t.equals("false") || t.equals("0") || t.equals("no")) return false;
                }
                case null, default -> {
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
            if (!s.isEmpty()) {
                return s;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return null;
    }

    private static double clamp01(double v) {
        if (v < 0.0) return 0.0;
        return Math.min(v, 1.0);
    }

    /**
     * Host-local packed cells omitted for shared-wall collapse / junction openings
     * (Phase 02.3.3.1: keys match {@code origin + voxel}, not plan-space with slot).
     */
    private static Set<Long> junctionOmitCells(Map<String, Object> params) {
        return junctionPackedCells(params, "junction_omit_cells");
    }

    private static Set<Long> junctionPackedCells(Map<String, Object> params, String key) {
        if (params == null || key == null) return Set.of();
        Object raw = params.get(key);
        if (!(raw instanceof List<?> list) || list.isEmpty()) return Set.of();
        Set<Long> out = new HashSet<>();
        for (Object o : list) {
            if (o instanceof Number n) {
                out.add(n.longValue());
            } else if (o != null) {
                try {
                    out.add(Long.parseLong(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /** PLACE floor continuity cells stamped by junction repair (host-local pack3). */
    private void emitJunctionFloorPlaces(
            List<BlockPatch> out,
            SemanticComponent semantic,
            Palette palette,
            Map<String, Object> params
    ) {
        Set<Long> floors = junctionPackedCells(params, "junction_floor_place_cells");
        if (floors.isEmpty()) return;
        String floor = getBlockForPart(SemanticPart.FLOOR, semantic, palette);
        if (floor == null || floor.isEmpty()) {
            floor = getBlockForPart(SemanticPart.COURTYARD_FLOOR, semantic, palette);
        }
        if (floor == null || floor.isEmpty()) {
            floor = "minecraft:oak_planks";
        }
        for (long key : floors) {
            int x = MassBooleanComposition.unpack3X(key);
            int y = MassBooleanComposition.unpack3Y(key);
            int z = MassBooleanComposition.unpack3Z(key);
            // Floor places are plan-space keys from junction; EmitPass enforces ProtectedVoidIndex.
            out.add(new BlockPatch(BlockPatch.PLACE, x, y, z, floor));
        }
    }
}
