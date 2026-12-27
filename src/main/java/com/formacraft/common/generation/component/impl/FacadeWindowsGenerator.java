package com.formacraft.common.generation.component.impl;

import com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.FacadeScope;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import com.formacraft.common.palette.component.Palette;
import com.formacraft.common.palette.component.PaletteLibrary;
import com.formacraft.common.palette.dynamic.DynamicPaletteResolver;
import com.formacraft.common.semantic.SemanticPart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * FacadeWindowsGenerator（立面窗户生成器）
 * <p>
 * 生成建筑立面的窗户/橱窗/窗带
 * 支持不同风格的窗户（格子窗、大窗、落地窗等）
 */
public class FacadeWindowsGenerator implements ComponentGenerator {

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        if (com.formacraft.common.style.ExplicitDesignPolicy.windowsDisabled(semantic.source())) return List.of();
        List<BlockPatch> out = new ArrayList<>();

        Component c = semantic.source();
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveLegacyCornerOrigin(c);

        int width = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        int height = Math.max(1, d.height());
        Map<String, Object> params = c.params();

        String styleProfile = getStyleProfile(semantic);
        Palette palette = PaletteLibrary.forStyle(styleProfile);

        // 检查 features / style attributes 以确定窗户类型
        boolean isLattice = hasFeature(c, "lattice", "lattice_pattern") || hasLatticeStyle(semantic);
        boolean isLarge = hasFeature(c, "large", "big", "wide");
        boolean wrapFacade = hasFeature(c, "wrap", "all_sides", "around", "perimeter");
        Double windowRatio = ComponentParamParsers.doubleOrNull(params, "window_ratio", "windowRatio");
        String rhythm = getParamString(params, "rhythm");
        if (rhythm == null) {
            rhythm = getParamString(params, ComponentParamParsers.keysFor("rhythm_preset"));
        }
        if (rhythm == null && semantic.genome() != null && semantic.genome().form != null) {
            rhythm = semantic.genome().form.rhythm;
        }
        String windowStyle = getParamString(params, "window_style", "windowStyle");
        if (windowStyle == null && isLattice) {
            windowStyle = "lattice";
        }
        String aspectRaw = getParamString(params, "window_aspect", "windowAspect");
        boolean aspectExplicit = aspectRaw != null;
        WindowAspect windowAspect = WindowAspect.parseOrNull(aspectRaw).orElse(WindowAspect.SQUARE);
        // Feature/style inference only when aspect was not explicitly planned.
        if (!aspectExplicit) {
            if (windowAspect == WindowAspect.SQUARE && "arrow_slit".equalsIgnoreCase(windowStyle)) {
                windowAspect = WindowAspect.ARROW_SLIT;
            }
            if (windowAspect == WindowAspect.SQUARE && isLarge) {
                windowAspect = WindowAspect.PUNCH_WINDOW;
            }
        }
        var floorLayout = resolveFacadeFloorLayout(semantic, c, width, depth, height);
        int floorCount = floorLayout.floorCount();
        int windowSpacing = resolveWindowSpacing(windowRatio);
        com.formacraft.common.llm.dto.GlobalConstraints.Facing facing =
                (semantic.slot() != null && semantic.slot().facing() != null)
                        ? semantic.slot().facing()
                        : com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH;
        boolean useRhythmPlan = windowAspect != WindowAspect.HORIZONTAL_STRIP
                && windowAspect != WindowAspect.RIBBON_GLAZING;
        Map<Integer, ComponentFacadeRhythmPlanner.RhythmPlan> rhythmPlans = new HashMap<>();
        boolean reserveEntranceBay = true;
        if (params != null) {
            Object reserve = params.get("reserve_entrance_bay");
            if (reserve == null) {
                reserve = params.get("reserveEntranceBay");
            }
            if (reserve instanceof Boolean b) {
                reserveEntranceBay = b;
            } else if (reserve != null) {
                reserveEntranceBay = !"false".equalsIgnoreCase(String.valueOf(reserve).trim());
            }
        }
        // boolean isFloorToCeiling = hasFeature(c, "floor_to_ceiling", "full_height"); // 保留用于未来扩展
        Integer floorHint = floorCount > 0 ? floorCount : null;
        FacadeScope facadeScope = FacadeScope.parseStrict(params, floorHint);
        if (wrapFacade && !facadeScope.isFullMass()) {
            // Partial delegation: wrap only listed faces, never expand beyond scope.
            wrapFacade = true;
        }

        boolean includeRose = params != null && Boolean.TRUE.equals(params.get("include_rose_window"));
        if (windowStyle != null && (windowStyle.equalsIgnoreCase("rose") || windowStyle.equalsIgnoreCase("rose_window"))) {
            return generateRoseWindow(semantic, rp, width, depth, height, params, facing, palette, isLattice, windowStyle);
        }

        int explicitWidth=ComponentParamParsers.intParam(params,"window_width","windowWidth");
        int explicitHeight=ComponentParamParsers.intParam(params,"window_height","windowHeight");
        if(explicitWidth>0 || explicitHeight>0
                || com.formacraft.common.generation.component.util.SizedFacadeWindows.hasExplicitCount(params)) {
            String block=getBlockForWindow(semantic,palette,SemanticPart.WINDOW,isLattice,windowStyle);
            List<BlockPatch> sized = new ArrayList<>(com.formacraft.common.generation.component.util.SizedFacadeWindows.generate(
                    semantic,block,facing,wrapFacade,Math.max(1,explicitWidth),
                    explicitHeight>0?explicitHeight:2,floorLayout,reserveEntranceBay));
            protectReturnPanes(sized);
            if (includeRose) {
                sized.addAll(generateRoseWindow(semantic, rp, width, depth, height, params, facing, palette, isLattice, "rose"));
            }
            return sized;
        }

        var footprintMask = com.formacraft.common.generation.component.util.ComponentFootprintMask
                .from(semantic, params, width, depth);
        boolean irregularFootprint = !footprintMask.isFullyRectangular();

        // 生成窗户（通常只在立面，depth 通常为 1）
        for (var band : floorLayout.windowBands(height)) {
            int floorIndex = band.index();
            if (!com.formacraft.common.generation.component.util.SizedFacadeWindows.floorAllowed(params, floorIndex + 1)) continue;
            int floorHeight = floorCount > 0 ? band.endExclusive() - band.base() : floorLayout.bandHeight();
            int windowHeightLimit = height - band.base() + (floorCount > 0 ? 1 : 0);
            int sill = floorCount > 0 && floorHeight >= 4 ? 2 : 1;
            for (int localY = floorLayout.slabThickness(); localY < band.endExclusive() - band.base(); localY++) {
                if (!isWindowBand(localY, windowHeightLimit, floorHeight, windowAspect, sill)) continue;
                int y = band.base() + localY;
                for (int x = 0; x < width; x++) {
                    for (int z = 0; z < depth; z++) {
                        if (irregularFootprint && !footprintMask.contains(x, z)) {
                            continue;
                        }
                        int outwardDx = 0;
                        int outwardDz = 0;
                        boolean isFacade;
                        if (irregularFootprint) {
                            var edge = footprintEdgeTowardEmpty(footprintMask, x, z, width, depth);
                            if (edge == null) {
                                continue;
                            }
                            outwardDx = edge[0];
                            outwardDz = edge[1];
                            isFacade = wrapFacade || matchesFacingOutward(facing, outwardDx, outwardDz);
                        } else {
                            isFacade = isFacadePosition(x, z, width, depth, facing, wrapFacade);
                        }
                        String excludedAxis = getParamString(params, "excluded_window_axis");
                        if (wrapFacade && ("x".equals(excludedAxis) && (x == 0 || x == width - 1)
                                || "z".equals(excludedAxis) && (z == 0 || z == depth - 1))) continue;
                        if (!wrapFacade && ("x".equals(excludedAxis) && (facing.name().equals("EAST") || facing.name().equals("WEST"))
                                || "z".equals(excludedAxis) && (facing.name().equals("NORTH") || facing.name().equals("SOUTH")))) continue;
                        if (!isFacade) {
                            continue;
                        }
                        String localFace = irregularFootprint
                                ? faceFromOutward(outwardDx, outwardDz)
                                : MassMainGenerator.localFaceAt(x, z, width, depth);
                        if (localFace == null || !facadeScope.covers(localFace, floorIndex)) {
                            continue;
                        }
                        int axis;
                        int axisMax;
                        if (irregularFootprint) {
                            if (outwardDz != 0) {
                                axis = x;
                                axisMax = width;
                            } else {
                                axis = z;
                                axisMax = depth;
                            }
                        } else if (wrapFacade) {
                            if (z == 0 || z == depth - 1) {
                                axis = x;
                                axisMax = width;
                            } else {
                                axis = z;
                                axisMax = depth;
                            }
                        } else if (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST) {
                            if (depth > 1) {
                                axis = z;
                                axisMax = depth;
                            } else {
                                axis = x;
                                axisMax = width;
                            }
                        } else {
                            if (width > 1) {
                                axis = x;
                                axisMax = width;
                            } else {
                                axis = z;
                                axisMax = depth;
                            }
                        }
                        if (axis == 0 || axis >= axisMax - 1) {
                            continue;
                        }
                        // J-08: Reserve only the 3-block central door bay (center±1) on the entrance face
                        // so small façades (axisMax <= 7) keep flanking window bays instead of zero windows.
                        boolean onEntranceFace = irregularFootprint
                                ? matchesFacingOutward(facing, outwardDx, outwardDz)
                                : isEntranceFacade(x, z, width, depth, facing, wrapFacade);
                        if (reserveEntranceBay
                                && (!useRhythmPlan || !rhythmPlans.computeIfAbsent(axisMax,
                                    am -> ComponentFacadeRhythmPlanner.resolve(semantic, params, am)).active())
                                && onEntranceFace
                                && Math.abs(axis - axisMax / 2) <= 1) continue;
                        if (useRhythmPlan) {
                            ComponentFacadeRhythmPlanner.RhythmPlan rhythmPlan = rhythmPlans.computeIfAbsent(
                                    axisMax,
                                    am -> ComponentFacadeRhythmPlanner.resolve(semantic, params, am)
                            );
                            if (rhythmPlan.active()) {
                                if (!rhythmPlan.isWindowAxis(axis)) {
                                    continue;
                                }
                                if (reserveEntranceBay
                                        && rhythmPlan.hasNonEntranceWindowAxes()
                                        && onEntranceFace
                                        && rhythmPlan.isEntranceBayAxis(axis)) {
                                    continue;
                                }
                            } else if (!shouldPlaceWindow(axis, localY, axisMax, windowHeightLimit, floorHeight, windowSpacing,
                                    windowRatio, rhythm, windowAspect, y)) {
                                continue;
                            }
                        } else if (!shouldPlaceWindow(axis, localY, axisMax, windowHeightLimit, floorHeight, windowSpacing,
                                windowRatio, rhythm, windowAspect, y)) {
                            continue;
                        }

                        SemanticPart part = determineWindowPart(y, height, isLattice, isLarge);
                        String block = getBlockForWindow(semantic, palette, part, isLattice, windowStyle);

                        int thickness = Math.max(1, ComponentParamParsers.intParam(params, 1, "wall_thickness", "wallThickness"));
                        // Wood lattice must remain coplanar with the host wall so seal/frame votes
                        // see white-wall neighbors. Forced depth-2 recess is for solid glazing only
                        // (inner floor / second-shell spruce blockage, Style round3).
                        boolean latticeLike = com.formacraft.common.generation.component.util.RecessedGlazing.isLattice(block);
                        if (width > 2 && depth > 2 && !latticeLike) {
                            thickness = Math.max(thickness, 2);
                        }
                        int inwardX;
                        int inwardZ;
                        if (irregularFootprint) {
                            inwardX = -outwardDx;
                            inwardZ = -outwardDz;
                        } else {
                            inwardX = x == 0 ? 1 : x == width - 1 ? -1 : 0;
                            inwardZ = z == 0 ? 1 : z == depth - 1 ? -1 : 0;
                            if (!wrapFacade) {
                                inwardX = facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST ? 1
                                        : facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST ? -1 : 0;
                                inwardZ = facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.NORTH ? 1
                                        : facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH ? -1 : 0;
                            }
                        }
                        boolean recess = !latticeLike
                                && com.formacraft.common.generation.component.util.RecessedGlazing.recessEnabled(params);
                        com.formacraft.common.generation.component.util.RecessedGlazing.emit(
                                out, rp.x() + x, rp.y() + y, rp.z() + z, inwardX, inwardZ, thickness, block, recess);
                    }
                }
            }
        }

        protectReturnPanes(out);
        if (includeRose) {
            out.addAll(generateRoseWindow(semantic, rp, width, depth, height, params, facing, palette, isLattice, "rose"));
        }
        return out;
    }

    /** A perpendicular reveal must not cut through glazing emitted by this same facade. */
    private static void protectReturnPanes(List<BlockPatch> patches) {
        if (patches.stream().noneMatch(p -> BlockPatch.REMOVE.equals(p.action()))) return;
        var panes = new java.util.HashSet<Vec3i>();
        for (var p : patches) {
            if (BlockPatch.PLACE.equals(p.action())) panes.add(new Vec3i(p.dx(), p.dy(), p.dz()));
        }
        patches.removeIf(p -> BlockPatch.REMOVE.equals(p.action())
                && panes.contains(new Vec3i(p.dx(), p.dy(), p.dz())));
    }

    /** First empty 4-neighbor outward normal, or null when the cell is not an exterior edge. */
    private static int[] footprintEdgeTowardEmpty(
            com.formacraft.common.generation.component.util.ComponentFootprintMask mask,
            int x, int z, int width, int depth) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int nx = x + d[0];
            int nz = z + d[1];
            boolean insideAabb = nx >= 0 && nz >= 0 && nx < width && nz < depth;
            if (insideAabb && mask.contains(nx, nz)) {
                continue;
            }
            return d;
        }
        return null;
    }

    /** Canonical Minecraft compass face naming: -X=WEST, +X=EAST, -Z=NORTH, +Z=SOUTH. */
    private static String faceFromOutward(int outwardDx, int outwardDz) {
        if (outwardDx < 0) return "WEST";
        if (outwardDx > 0) return "EAST";
        if (outwardDz < 0) return "NORTH";
        if (outwardDz > 0) return "SOUTH";
        return null;
    }

    private static boolean matchesFacingOutward(
            com.formacraft.common.llm.dto.GlobalConstraints.Facing facing, int outwardDx, int outwardDz) {
        if (facing == null) return true;
        return switch (facing) {
            case WEST -> outwardDx < 0;
            case EAST -> outwardDx > 0;
            case NORTH -> outwardDz < 0;
            case SOUTH -> outwardDz > 0;
        };
    }

    /**
     * 确定窗户的语义部位
     */
    private SemanticPart determineWindowPart(int y, int height, boolean isLattice, boolean isLarge) {
        // 顶部和底部使用窗框
        if (y == 0 || y >= height - 1) {
            return SemanticPart.WINDOW; // 窗框
        }
        
        // 中间部分使用窗户
        if (isLattice) {
            return SemanticPart.WINDOW; // 格子窗
        } else if (isLarge) {
            return SemanticPart.WINDOW; // 大窗
        } else {
            return SemanticPart.WINDOW; // 普通窗
        }
    }

    /**
     * 检查是否有特定特征
     */
    private boolean hasFeature(Component c, String... keywords) {
        if (c.features() == null) return false;
        for (String feature : c.features()) {
            if (feature == null) continue;
            String lower = feature.toLowerCase();
            if (lower.startsWith("component_request:") || lower.startsWith("group_request:")) continue;
            for (String keyword : keywords) {
                if (lower.contains(keyword.toLowerCase())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasLatticeStyle(SemanticComponent semantic) {
        if (semantic == null || semantic.styleAttributes() == null) return false;
        List<String> elements = semantic.styleAttributes().decorativeElements();
        if (elements == null) return false;
        for (String element : elements) {
            if (element == null) continue;
            String lower = element.toLowerCase();
            if (lower.contains("lattice") || lower.contains("格子") || lower.contains("漏窗")) {
                return true;
            }
        }
        return false;
    }

    private String getStyleProfile(SemanticComponent semantic) {
        // 1. 优先使用 SemanticComponent 中的 styleProfile
        if (semantic != null && semantic.styleProfile() != null && !semantic.styleProfile().isBlank()) {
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
            if (upper.contains("CHINESE") || upper.contains("HUI")) {
                return "HUI_STYLE_VILLA";
            }
            return profile;
        }

        // 2. 尝试从 Component 的 features 推断风格
        Component c = semantic != null ? semantic.source() : null;
        if (c != null && c.features() != null) {
            for (String feature : c.features()) {
                if (feature == null) continue;
                String lower = feature.toLowerCase();
            if (lower.startsWith("component_request:") || lower.startsWith("group_request:")) continue;
                if (lower.contains("gothic") || lower.contains("stained_glass") || lower.contains("pointed")) {
                    return "MEDIEVAL_CLASSIC";
                }
                if (lower.contains("imperial") || lower.contains("royal") || lower.contains("palace")) {
                    return "CHINESE_ROYAL";
                }
                if (lower.contains("chinese") || lower.contains("中式") || lower.contains("lattice")) {
                    return "HUI_STYLE_VILLA";
                }
            }
        }

        // 3. 默认
        return "MEDIEVAL_CLASSIC";
    }
    
    /**
     * 获取窗户方块（优先使用动态解析和 features，回退到传统 Palette）
     */
    private String getBlockForWindow(SemanticComponent semantic, Palette palette, SemanticPart part, boolean isLattice,
                                     String windowStyle) {
        String lattice=com.formacraft.common.generation.component.util.WoodLatticeMaterial.resolve(semantic.source().params());
        if(lattice!=null)return lattice;
        String glazing = getParamString(semantic.source().params(), "glass_block", "glazing_block", "glass_material");
        if (glazing != null) return coerceWindowBlock(glazing.contains(":") ? glazing : "minecraft:" + glazing);
        String authored = getParamString(semantic.source().params(), "window_block", "block", "material");
        if (authored != null)
            return coerceWindowBlock(authored.contains(":") ? authored : "minecraft:" + authored);
        // A component's authored window style precedes global material and style defaults.
        String explicitStyle = getParamString(semantic.source().params(), "window_style", "windowStyle");
        if (explicitStyle != null) {
            String style = explicitStyle.toLowerCase(java.util.Locale.ROOT);
            if (style.contains("lattice") || style.contains("fence") || style.contains("bars")) return "minecraft:iron_bars";
            boolean stained = style.contains("stained");
            boolean pane = style.contains("pane");
            if (stained || pane) {
                return resolveStyledGlazing(semantic, stained, pane);
            }
        }
        // 1. 优先使用动态解析（如果 LlmPlan 有 style_attributes）
        if (semantic.styleAttributes() != null) {
            String block = DynamicPaletteResolver.resolve(part, semantic.styleAttributes());
            if (block != null && !block.isEmpty()) {
                return coerceWindowBlock(block);
            }
        }
        
        // 2. 尝试从 features 中提取材质信息
        Component c = semantic.source();
        if (c != null && c.features() != null) {
            String block = extractBlockFromFeatures(c.features());
            if (block != null && !block.isEmpty()) {
                return coerceWindowBlock(block);
            }
        }
        
        // 3. 回退到传统 Palette
        if (palette != null && palette.has(part)) {
            String block = palette.pick(part);
            if (block != null && !block.isEmpty()) {
                return coerceWindowBlock(block);
            }
        }
        
        // 4. 默认方块
        if (windowStyle != null && !windowStyle.isBlank()) {
            String v = windowStyle.trim().toLowerCase();
            if (v.contains("lattice") || v.contains("fence") || v.contains("bars")) {
                return "minecraft:iron_bars";
            }
            if (v.contains("stained")) {
                return "minecraft:blue_stained_glass";
            }
            if (v.contains("pane")) {
                return "minecraft:glass_pane";
            }
        }
        return isLattice ? "minecraft:iron_bars" : "minecraft:glass_pane";
    }

    private static String resolveStyledGlazing(SemanticComponent semantic, boolean stained, boolean pane) {
        var attrs = semantic.styleAttributes();
        String glazing = attrs == null ? null
                : attrs.resolvePaletteBlock("glazing", "window", "glass", "window_material", "window_block");
        var state = BlockPatchTargetResolver.parse(glazing);
        if (state != null && (!stained || state.getBlock() instanceof net.minecraft.block.StainedGlassBlock
                || state.getBlock() instanceof net.minecraft.block.StainedGlassPaneBlock)) {
            if (!pane || state.getBlock() instanceof net.minecraft.block.PaneBlock) return glazing;
            String variantId = MaterialBlockFamily.pane(glazing);
            var variant = BlockPatchTargetResolver.parse(variantId);
            if (variant != null && variant.getBlock() instanceof net.minecraft.block.PaneBlock) return variantId;
        }
        if (stained) return pane ? "minecraft:blue_stained_glass_pane" : "minecraft:blue_stained_glass";
        return "minecraft:glass_pane";
    }

    /** Opaque wall materials must not fill window openings as solid grey slabs. */
    private static String coerceWindowBlock(String blockId) {
        if (blockId == null || blockId.isBlank()) return "minecraft:glass_pane";
        String id = blockId.contains(":") ? blockId.toLowerCase(java.util.Locale.ROOT)
                : ("minecraft:" + blockId.toLowerCase(java.util.Locale.ROOT));
        if (id.contains("glass") || id.contains("pane") || id.contains("bars")
                || id.contains("fence") || id.contains("iron_bars")) {
            return id;
        }
        if (id.contains("terracotta") || id.contains("concrete") || id.contains("wool")
                || id.contains("stone") || id.contains("brick") || id.contains("planks")
                || id.contains("log") || id.contains("copper") || id.contains("deepslate")
                || id.contains("prismarine") || id.contains("quartz") || id.contains("mud")) {
            return "minecraft:glass_pane";
        }
        return id;
    }
    
    /**
     * 从 features 中提取窗户材质
     */
    private String extractBlockFromFeatures(List<String> features) {
        if (features == null || features.isEmpty()) {
            return null;
        }
        
        for (String feature : features) {
            if (feature == null || feature.isBlank()) {
                continue;
            }
            
            String lower = feature.toLowerCase().trim();
            
            if (lower.contains("glass_curtain") || lower.contains("curtain_wall") || 
                lower.contains("glass_pane") || (lower.contains("glass") && lower.contains("curtain"))) {
                return "minecraft:glass_pane";
            }
            if (lower.contains("glass") && !lower.contains("curtain")) {
                return "minecraft:glass";
            }
            if (lower.contains("lattice") || lower.contains("iron_bars")) {
                return "minecraft:iron_bars";
            }
        }
        
        return null;
    }

    private static boolean isFlatRoofParam(Map<String, Object> params) {
        if (params == null) return false;
        Object type = params.getOrDefault("roof_type", params.get("roofType"));
        return type != null && "flat".equalsIgnoreCase(String.valueOf(type).trim());
    }

    private boolean isEntranceFacade(int x, int z, int width, int depth,
                                     com.formacraft.common.llm.dto.GlobalConstraints.Facing facing,
                                     boolean wrapFacade) {
        // Wrapping creates four facades, but only the primary face has an entrance.
        return isFacadePosition(x, z, width, depth, facing, false);
    }

    private boolean isFacadePosition(int x, int z, int width, int depth,
                                     com.formacraft.common.llm.dto.GlobalConstraints.Facing facing,
                                     boolean wrapFacade) {
        if (wrapFacade) {
            return x == 0 || z == 0 || x == width - 1 || z == depth - 1;
        }
        if (width <= 1 || depth <= 1) {
            return true;
        }
        return switch (facing) {
            case NORTH -> z == 0;
            case WEST -> x == 0;
            case EAST -> x == width - 1;
            case SOUTH -> z == depth - 1;
        };
    }

    private boolean isWindowBand(int y, int height, int floorHeight, WindowAspect aspect, int sill) {
        if (floorHeight > 0 && y % floorHeight == 0) return false;
        if (aspect == WindowAspect.FULL_HEIGHT || aspect == WindowAspect.RIBBON_GLAZING) {
            return y > 0 && y < height - 1;
        }
        if (aspect == WindowAspect.HORIZONTAL_STRIP) {
            if (y <= 0 || y >= height - 1) {
                return false;
            }
            int band = y % Math.max(1, floorHeight);
            // Ceil mid so 3-high storeys keep the upper clear row (localY%3==2), not only the sill.
            int mid = Math.max(sill, (floorHeight + 1) / 2);
            return band >= Math.max(sill, mid - 1) && band <= mid;
        }
        if (y <= 0 || y >= height - 1) {
            return false;
        }
        int band = y % Math.max(1, floorHeight);
        return band >= sill && band <= Math.max(sill, floorHeight - (sill > 1 ? 1 : 2));
    }

    private boolean shouldPlaceWindow(
            int axis, int y, int axisMax, int height, int floorHeight,
            int spacing, Double ratio, String rhythm, WindowAspect aspect, int absoluteY
    ) {
        return switch (aspect) {
            case HORIZONTAL_STRIP, RIBBON_GLAZING -> axis > 0 && axis < axisMax - 1;
            case VERTICAL_STRIP -> {
                int step = Math.max(2, spacing);
                yield (axis % step) == (step / 2) && isVerticalStripY(y, height, floorHeight);
            }
            case ARROW_SLIT -> {
                int step = Math.max(4, spacing + 2);
                yield (axis % step) == (step / 2) && isVerticalStripY(y, height, floorHeight);
            }
            case PUNCH_WINDOW -> {
                int step = Math.max(3, spacing);
                yield (axis % step) == (step / 2) && isPunchWindowY(y, height, floorHeight);
            }
            case FULL_HEIGHT -> {
                int step = Math.max(4, spacing + 1);
                yield (axis % step) == (step / 2);
            }
            case SQUARE -> shouldPlaceWindow(axis, absoluteY, spacing, ratio, rhythm);
        };
    }

    private static boolean isVerticalStripY(int y, int height, int floorHeight) {
        int fh = Math.max(1, floorHeight);
        int bandStart = (y / fh) * fh;
        int bandEnd = Math.min(height - 1, bandStart + fh - 1);
        int minY = bandStart + 1;
        int maxY = bandEnd - 1;
        return y >= minY && y <= maxY;
    }

    private static boolean isPunchWindowY(int y, int height, int floorHeight) {
        int fh = Math.max(1, floorHeight);
        int bandStart = (y / fh) * fh;
        int mid = bandStart + fh / 2;
        return y >= mid - 1 && y <= mid + 1 && y > 0 && y < height - 1;
    }

    private boolean shouldPlaceWindow(int axis, int y, int spacing, Double ratio, String rhythm) {
        int step = Math.max(2, spacing);
        if (rhythm == null || rhythm.isBlank() || "regular".equalsIgnoreCase(rhythm)) {
            return (axis % step) == (step / 2);
        }
        if ("segmented".equalsIgnoreCase(rhythm)) {
            int block = axis % (step + 2);
            return block == 1 || block == step;
        }
        if ("irregular".equalsIgnoreCase(rhythm)) {
            int density = ratio != null ? (int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * 100.0) : 45;
            int hash = stableHash(axis, y);
            return (hash % 100) < density;
        }
        return (axis % step) == (step / 2);
    }

    private static com.formacraft.common.generation.component.util.ResolvedFloorLayout resolveFacadeFloorLayout(
            SemanticComponent semantic,
            Component c,
            int width,
            int depth,
            int height
    ) {
        String hostId = getParamString(c.params(), "host_id", "hostId");
        if (hostId == null) {
            hostId = getParamString(c.params(), "component_id");
        }
        var cached = com.formacraft.common.generation.component.util.BuildingGeometryContext.get(hostId);
        if (cached != null && cached.geometry() != null) {
            return cached.geometry().floors();
        }
        var buildingGeom = com.formacraft.common.generation.component.util.ResolvedBuildingGeometry.resolve(
                semantic, width, depth, height);
        return buildingGeom != null ? buildingGeom.floors()
                : com.formacraft.common.generation.component.util.ResolvedFloorLayout.from(c, height);
    }

    private int resolveWindowSpacing(Double windowRatio) {
        if (windowRatio == null) {
            return 3;
        }
        if (windowRatio >= 0.6) return 2;
        if (windowRatio >= 0.35) return 2;
        if (windowRatio >= 0.2) return 3;
        return 4;
    }

    private static int stableHash(int a, int b) {
        int h = a * 734287 + b * 912271;
        h ^= (h >>> 11);
        h *= 1103515245;
        return h;
    }

    private List<BlockPatch> generateRoseWindow(
            SemanticComponent semantic,
            Vec3i rp,
            int width,
            int depth,
            int height,
            Map<String, Object> params,
            com.formacraft.common.llm.dto.GlobalConstraints.Facing defaultFacing,
            Palette palette,
            boolean isLattice,
            String windowStyle
    ) {
        List<BlockPatch> out = new ArrayList<>();
        List<String> faces = new ArrayList<>();
        String roseFace = getParamString(params, "rose_window_face", "roseWindowFace");
        if (roseFace != null && !roseFace.isBlank()) {
            faces.add(roseFace.trim().toLowerCase(java.util.Locale.ROOT));
        }
        Object rawFaces = params == null ? null : params.get("faces");
        if (faces.isEmpty() && rawFaces instanceof java.util.Collection<?> col) {
            for (Object f : col) {
                if (f != null && !String.valueOf(f).isBlank()) {
                    faces.add(String.valueOf(f).trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        if (faces.isEmpty()) {
            faces.add(defaultFacing == null ? "south" : defaultFacing.name().toLowerCase(java.util.Locale.ROOT));
        }
        String glassBlock = getBlockForWindow(semantic, palette, SemanticPart.WINDOW, isLattice, windowStyle);
        String frameBlock = getParamString(params, "frame_block", "frameBlock");
        if (frameBlock == null || frameBlock.isBlank()) frameBlock = "minecraft:deepslate_tiles";
        String traceryBlock = getParamString(params, "tracery_block", "traceryBlock");
        if (traceryBlock == null || traceryBlock.isBlank()) traceryBlock = frameBlock;

        int reqRadius = ComponentParamParsers.intParam(params, "rose_radius", "roseRadius");
        int reqCy = ComponentParamParsers.intParam(params, "rose_center_y", "roseCenterY");
        int reqCx = ComponentParamParsers.intParam(params, "rose_center_x", "roseCenterX");
        int reqCz = ComponentParamParsers.intParam(params, "rose_center_z", "roseCenterZ");

        for (String face : faces) {
            boolean alongZ = "west".equals(face) || "east".equals(face);
            int span = alongZ ? depth : width;
            int maxR = Math.max(2, Math.min((span - 2) / 2, (height - 2) / 2));
            int r = reqRadius > 0 ? Math.min(reqRadius, maxR) : Math.min(4, maxR);
            if (r < 2) r = 2;
            double cHoriz = alongZ
                    ? (reqCz > 0 ? Math.max(r, Math.min(span - 1 - r, reqCz)) : (span - 1) / 2.0)
                    : (reqCx > 0 ? Math.max(r, Math.min(span - 1 - r, reqCx)) : (span - 1) / 2.0);
            int cY = reqCy > 0 ? Math.max(r, Math.min(height - 1 - r, reqCy)) : Math.max(r, (height * 2) / 3);
            int fixedCoord = switch (face) {
                case "west" -> 0;
                case "east" -> width - 1;
                case "north" -> 0;
                default -> depth - 1;
            };
            double outerSq = (r + 0.35) * (r + 0.35);
            double innerSq = (r - 0.75) * (r - 0.75);
            int hMin = Math.max(0, (int) Math.floor(cHoriz - r - 0.5));
            int hMax = Math.min(span - 1, (int) Math.ceil(cHoriz + r + 0.5));
            for (int dy = -r; dy <= r; dy++) {
                int y = cY + dy;
                if (y < 0 || y >= height) continue;
                for (int h = hMin; h <= hMax; h++) {
                    double dh = h - cHoriz;
                    double distSq = dh * dh + dy * dy;
                    if (distSq > outerSq) continue;
                    int x = alongZ ? fixedCoord : h;
                    int z = alongZ ? h : fixedCoord;
                    int wx = rp.x() + x;
                    int wy = rp.y() + y;
                    int wz = rp.z() + z;
                    String blk;
                    if (distSq >= innerSq) {
                        blk = frameBlock;
                    } else if (Math.abs(dh) <= 0.51 && dy == 0) {
                        blk = traceryBlock;
                    } else if (r >= 3 && (Math.abs(dh) <= 0.51 || dy == 0 || Math.abs(Math.abs(dh) - Math.abs(dy)) <= 0.51)
                            && distSq > 1.5 && distSq < innerSq * 0.75) {
                        blk = traceryBlock;
                    } else {
                        blk = glassBlock;
                    }
                    if (blk.equals(glassBlock)) {
                        com.formacraft.common.generation.component.util.RecessedGlazing.emit(
                                out, wx, wy, wz, 0, 0, 1, blk, false);
                    } else {
                        out.add(new BlockPatch(BlockPatch.PLACE, wx, wy, wz, blk));
                    }
                }
            }
        }
        return out;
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
}
