package com.formacraft.server.generation.structure;

import com.formacraft.common.patch.ConnectedBlockStateResolver;

import com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner;
import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import com.formacraft.common.style.profile.BuildStrategy;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.common.style.StyleGenome;
import com.formacraft.common.style.StyleGenomeRegistry;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.material.PaletteResolver;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.BlockPos;
import com.formacraft.server.waterfront.WaterDetector;
import com.formacraft.server.waterfront.WaterfrontPierGenerator;
import com.formacraft.server.terrain.TerrainFit;
import com.formacraft.server.terrain.TerrainPolicy;
import com.formacraft.server.terrain.TerrainPolicyResolver;
import com.formacraft.FormacraftMod;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 房屋生成器
 * 支持矩形建筑、外墙、内墙、门、窗户、多层楼结构、地板、屋顶
 * 可扩展 features（如阳台、柱子、装饰）
 */
public class HouseGenerator implements StructureGenerator {

    private static final FcaLog LOG = FcaLog.of("HouseGenerator");


    @Override
    public GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        List<PlannedBlock> blocks = new ArrayList<>();
        Set<BlockPos> fenceFramePositions = new HashSet<>();

        // 0. 锚点处理：锚点应该是建筑底平面的中心，而HouseGenerator使用左下角作为origin
        // 因此需要将锚点（中心）转换为左下角：左下角 = 中心 - (width/2, 0, depth/2)
        int width = Math.max(6, spec.getFootprint() != null ? spec.getFootprint().getWidth() : 8);
        int depth = Math.max(6, spec.getFootprint() != null ? spec.getFootprint().getDepth() : 6);
        
        // 检查extra中是否有明确指示anchor是左下角（默认假设是中心）
        java.util.Map<String, Object> extra = spec.getExtra() != null ? spec.getExtra() : java.util.Collections.emptyMap();
        Object anchorModeObj = extra.get("anchorMode");
        boolean anchorIsCenter = true; // 默认假设锚点是中心（用户期望的行为）
        if (anchorModeObj != null) {
            String anchorMode = String.valueOf(anchorModeObj).trim().toLowerCase();
            anchorIsCenter = !anchorMode.contains("corner") && !anchorMode.contains("bottom_left");
        }
        
        // 如果锚点是中心，转换为左下角
        BlockPos actualOrigin = origin;
        if (anchorIsCenter) {
            // 确保中心到左下角的转换是正确的（向下取整）
            int offsetX = -(width / 2);
            int offsetZ = -(depth / 2);
            actualOrigin = origin.add(offsetX, 0, offsetZ);
            FormacraftMod.LOGGER.debug("HouseGenerator: converted anchor center {} to bottom-left origin {}", origin, actualOrigin);
        }

        // 1. 初始化上下文
        HouseGenerationContext ctx = initializeContext(spec, actualOrigin, world);

        // 2. 清空内部空间
        clearInteriorSpace(blocks, ctx);

        // 3. 地坪平整（在生成建筑之前）
        BlockPos adjustedOrigin = flattenTerrain(blocks, ctx);

        // 4. 生成外围地基
        generateFoundation(blocks, adjustedOrigin, ctx);

        // 5. 生成墙体（包含转角柱、门窗和腰线）
        var supports = generateWalls(blocks, fenceFramePositions, adjustedOrigin, ctx);

        // 6. 添加栅窗窗套
        addFenceFrames(blocks, fenceFramePositions, adjustedOrigin, ctx);

        // 7. 生成地板和天花
        generateFloorsAndCeilings(blocks, adjustedOrigin, ctx);

        // 8. 生成内部分区
        generatePartitions(blocks, adjustedOrigin, ctx);
        if (spec.getFeatures() != null && spec.getFeatures().hasStairs() && ctx.floors() > 1) {
            generateStairs(blocks, adjustedOrigin, ctx);
        }

        // 9. 生成屋顶
        int roofStart = blocks.size();
        generateRoof(blocks, adjustedOrigin, ctx, supports);

        // Resolve the actual projection before positioning lights. Keep the original
        // write priority so decorations still take precedence over lights and banners.
        int decorStart = blocks.size();
        generateDecorations(blocks, adjustedOrigin, ctx);
        int balconyRadius = HouseFrontage.addBalcony(blocks, adjustedOrigin, ctx, roofStart, decorStart);
        int lightStart = blocks.size();
        generateLighting(blocks, adjustedOrigin, ctx, balconyRadius);
        java.util.Collections.rotate(blocks.subList(decorStart, blocks.size()), blocks.size() - lightStart);
        HouseFrontage.clearApproach(blocks, decorStart, adjustedOrigin, ctx);

        // 12. 生成临水码头（如果满足条件）
        generateWaterfrontPier(blocks, adjustedOrigin, ctx);

        if ("MIXED".equalsIgnoreCase(String.valueOf(extra.get("furnishing")))) {
            HouseFurnishing.apply(blocks, adjustedOrigin, ctx);
        }
        if ("plaza".equalsIgnoreCase(String.valueOf(extra.get("publicSpace")))) {
            HouseFrontage.courtyard(blocks, adjustedOrigin, ctx);
        }

        String description = String.format("House (%s, %dx%dx%d, floors=%d)", 
                spec.getType(), ctx.width(), ctx.height(), ctx.depth(), ctx.floors());

        // 返回的origin应该是调整后的origin（左下角），而不是原始的锚点
        return new GeneratedStructure(
                null, // owner 将在 BuildExecutionService 中设置
                adjustedOrigin,
                description,
                blocks
        );
    }

    /**
     * 初始化生成上下文
     */
    private HouseGenerationContext initializeContext(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        // 获取参数
        int width = Math.max(6, spec.getFootprint() != null ? spec.getFootprint().getWidth() : 8);
        int depth = Math.max(6, spec.getFootprint() != null ? spec.getFootprint().getDepth() : 6);
        int height = Math.max(4, spec.getHeight());
        int floors = Math.max(1, Math.min(spec.getFloors(), height / 3));

        BuildingStyle style = (spec.getStyle() != null) ? spec.getStyle() : BuildingStyle.DEFAULT;

        // 风格"基因"（数据驱动）
        StyleProfile profile = StyleProfileRegistry.resolve(spec);
        StyleGenome genome = profile instanceof com.formacraft.common.style.profile.GenomeStyleProfile
                ? StyleGenomeRegistry.load(profile.id()) : StyleGenomeRegistry.forCatalogProfile(profile.id(), style);

        // 解析材质
        HouseMaterialResolver.MaterialSet materials = HouseMaterialResolver.resolveMaterials(world, spec, style, genome, profile);

        // 获取特性
        boolean hasWindows = spec.getFeatures() != null && spec.getFeatures().hasWindows();
        boolean hasDoor = spec.getFeatures() != null && spec.getFeatures().hasDoor();
        boolean hasRoof = spec.getFeatures() != null && spec.getFeatures().hasRoof();
        
        // 获取风格选项
        String doorStyle = HouseStyleOptionsResolver.resolveDoorStyle(spec, genome);
        String roofType = HouseStyleOptionsResolver.resolveRoofType(spec, genome, profile, style);
        double windowRatio = HouseStyleOptionsResolver.resolveWindowRatio(spec, genome, profile, style);
        String wallPattern = HouseStyleOptionsResolver.resolveWallPattern(spec, genome);

        // 中式官式调整
        hasWindows &= windowRatio > 0;
        hasDoor &= !"none".equalsIgnoreCase(doorStyle);
        boolean explicitRatio = spec.getStyleOptions() != null && spec.getStyleOptions().hasWindowRatio();

        BuildStrategy wallStrategy = BuildStrategy.WINDOWED_WALL;
        if (profile != null) {
            wallStrategy = profile.resolve("WALL", java.util.Collections.emptySet());
        }
        if (hasWindows && !explicitRatio && wallStrategy == BuildStrategy.SOLID_WALL) {
            windowRatio = Math.min(windowRatio, 0.22);
        }

        // 计算楼层高度
        int floorHeight = calculateFloorHeight(height, floors, profile);
        if (floors > 1 && spec.getFeatures() != null && spec.getFeatures().hasStairs()) {
            floorHeight = Math.min(floorHeight, Math.min(width, depth) - 2);
        }

        // 获取调色板ID
        String paletteId = HouseStyleOptionsResolver.resolvePaletteId(spec, profile, style);

        ComponentFacadeRhythmPlanner.RhythmPlan rhythmWidthPlan =
                HouseRhythmParams.resolveWidthPlan(spec, profile, genome, width);
        ComponentFacadeRhythmPlanner.RhythmPlan rhythmDepthPlan =
                HouseRhythmParams.resolveDepthPlan(spec, profile, genome, depth);

        // Door side 和 Layout
        Direction doorSide = HouseGeneratorUtils.resolveDoorSide(spec);
        HouseLayoutGenerator.LayoutInfo layoutInfo = HouseLayoutGenerator.resolveLayout(spec, width, depth);

        return new HouseGenerationContext(
                spec, origin, world, width, depth, height, floors,
                style, genome, profile, materials,
                hasWindows, hasDoor, hasRoof,
                doorStyle, roofType, windowRatio, wallPattern,
                wallStrategy, floorHeight, paletteId, doorSide, layoutInfo,
                rhythmWidthPlan, rhythmDepthPlan
        );
    }

    /**
     * 计算楼层高度
     */
    private int calculateFloorHeight(int height, int floors, StyleProfile profile) {
        int baseFloorHeight = Math.max(3, height / floors);
        int maxFloorHeight = (floors > 1) ? Math.max(3, (height - 3) / (floors - 1)) : Math.max(3, height);
        int floorHeight = Math.min(baseFloorHeight, maxFloorHeight);
        if (profile != null && profile.rules() != null && profile.rules().floorHeight > 0) {
            int pref = profile.rules().floorHeight;
            floorHeight = Math.max(3, Math.min(pref, maxFloorHeight));
        }
        return floorHeight;
    }

    /**
     * 应用调色板到屋顶材质（返回新数组，避免修改原始材质）
     */
    private BlockState[] applyPaletteToRoof(ServerWorld world, BlockPos origin, 
                                             HouseMaterialResolver.MaterialSet materials, 
                                             String paletteId, BuildingSpec spec) {
        BlockState roofStairs = materials.roofStairs();
        BlockState roofSlab = materials.roofSlab();
        
        if (paletteId != null && !paletteId.isBlank()) {
            String roofIdFromSpec = spec.getMaterials() != null && spec.getMaterials().hasRoof() ? spec.getMaterials().getRoof() : null;
            if (roofIdFromSpec == null || roofIdFromSpec.isBlank()) {
                if (!materials.roofStairsConfigured()) {
                    roofStairs = PaletteResolver.pick(world, paletteId, "ROOF_SLOPE", origin, 0xA501001L, roofStairs);
                    roofStairs = PaletteResolver.pick(world, paletteId, "ROOF_TILE", origin, 0xA501002L, roofStairs);
                }
                if (!materials.roofSlabConfigured()) {
                    roofSlab = PaletteResolver.pick(world, paletteId, "FLOOR_SLAB", origin, 0xA501003L, roofSlab);
                    roofSlab = PaletteResolver.pick(world, paletteId, "ROOF_TILE", origin, 0xA501004L, roofSlab);
                }
            }
        }
        
        return new BlockState[]{roofStairs, roofSlab};
    }

    /**
     * 清空内部空间
     */
    private void clearInteriorSpace(List<PlannedBlock> blocks, HouseGenerationContext ctx) {
        // Wall coordinates end at width-1/depth-1. Keep the same one-cell buffer on all sides.
        for (int x = -1; x <= ctx.width(); x++) {
            for (int z = -1; z <= ctx.depth(); z++) {
                for (int y = 0; y <= ctx.height() + 6; y++) {
                    var pos = ctx.origin().add(x, y, z);
                    if (BuildConstraintContext.allow(pos))
                        blocks.add(new PlannedBlock(pos, Blocks.AIR.getDefaultState()));
                }
            }
        }
    }

    /**
     * 地坪平整（确保单体建筑的每层地板都是平的）
     */
    private BlockPos flattenTerrain(List<PlannedBlock> blocks, HouseGenerationContext ctx) {
        if (ctx.world() == null) return ctx.origin();
        int baseY;
        java.util.Map<String, Object> extra = ctx.spec().getExtra() != null ? ctx.spec().getExtra() : java.util.Collections.emptyMap();
        TerrainPolicy terrainPolicy = TerrainPolicyResolver.resolve(extra);
        
        // 获取平整参数
        int padDepth = 4;
        int clearHeight = ctx.height() + 8; // 确保清理整个建筑高度范围内的地形方块
        Object padDepthObj = extra.get("terrainPadDepth");
        Object clearHeightObj = extra.get("terrainClearHeight");
        if (padDepthObj instanceof Number) padDepth = ((Number) padDepthObj).intValue();
        if (clearHeightObj instanceof Number) clearHeight = Math.max(((Number) clearHeightObj).intValue(), ctx.height() + 4);
        
        // 如果地形策略是 ADAPTIVE 或 FLATTEN_AREA，进行地坪平整
        if (terrainPolicy == TerrainPolicy.ADAPTIVE || terrainPolicy == TerrainPolicy.FLATTEN_AREA) {
            // 调整 origin 高度
            BlockPos adjustedOrigin = TerrainFit.snapOrigin(ctx.world(), ctx.origin(), ctx.width(), ctx.depth());

            // 计算目标高度
            int targetY = TerrainFit.averageFootprintHeight(ctx.world(), adjustedOrigin, ctx.width(), ctx.depth()) + 1;
            baseY = targetY;
            
            // 分析地形
            TerrainFit.FootprintAnalysis analysis = TerrainFit.analyze(ctx.world(), adjustedOrigin, ctx.width(), ctx.depth());
            
            // 根据地形策略选择平整方式
            if (terrainPolicy == TerrainPolicy.FLATTEN_AREA) {
                List<PlannedBlock> pad = TerrainFit.balancedPad(
                        ctx.world(), adjustedOrigin, ctx.width(), ctx.depth(), targetY, ctx.materials().foundation(),
                        padDepth, clearHeight, true, true);
                blocks.addAll(pad);
            } else if (analysis.range() > 1) {
                int adaptivePadDepth = Math.min(padDepth, 4);
                // 确保清理高度覆盖整个建筑高度 + 缓冲
                int adaptiveClearHeight = Math.max(ctx.height() + 4, Math.min(clearHeight, ctx.height() + 8));
                List<PlannedBlock> pad = TerrainFit.adaptivePad(
                        ctx.world(), adjustedOrigin, ctx.width(), ctx.depth(), targetY, ctx.materials().foundation(),
                        adaptivePadDepth, adaptiveClearHeight, true, true);
                blocks.addAll(pad);
            }
            
            // 额外清理：确保建筑占用空间内的所有地形方块都被清理
            // 这是为了防止地形方块顶起建筑方块
            int clearFromY = targetY + 1;
            int clearToY = targetY + ctx.height() + 2; // 清理到建筑顶部 + 缓冲
            for (int x = 0; x < ctx.width(); x++) {
                for (int z = 0; z < ctx.depth(); z++) {
                    for (int y = clearFromY; y <= clearToY; y++) {
                        BlockPos clearPos = adjustedOrigin.add(x, y, z);
                        if (!BuildConstraintContext.allow(clearPos)) continue;
                        net.minecraft.block.BlockState current = ctx.world().getBlockState(clearPos);
                        // 清理所有非空气方块（包括地形方块）
                        if (!current.isAir()) {
                            blocks.add(new com.formacraft.common.build.PlannedBlock(clearPos, net.minecraft.block.Blocks.AIR.getDefaultState()));
                        }
                    }
                }
            }
            
            // 返回调整后的 origin
            return new BlockPos(ctx.origin().getX(), baseY, ctx.origin().getZ());
        }
        
        return ctx.origin();
    }

    /**
     * 生成外围地基
     */
    private void generateFoundation(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        BlockState foundation = ctx.materials().foundation();
        String paletteId = ctx.spec().getMaterials() != null && ctx.spec().getMaterials().hasFoundation()
                ? null : ctx.paletteId();
        ServerWorld world = ctx.world();
        
        // 地基（y=0 一圈）
        for (int x = 0; x < ctx.width(); x++) {
            BlockPos p1 = origin.add(x, 0, 0);
            BlockPos p2 = origin.add(x, 0, ctx.depth() - 1);
            BlockState f1 = foundation;
            BlockState f2 = foundation;
            if (paletteId != null && !paletteId.isBlank()) {
                f1 = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", p1, (x * 31L) ^ 0xBEEF, foundation);
                f2 = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", p2, (x * 31L) ^ 0xCAFE, foundation);
            }
            blocks.add(new PlannedBlock(p1, f1));
            blocks.add(new PlannedBlock(p2, f2));
        }
        for (int z = 1; z < ctx.depth() - 1; z++) {
            BlockPos p1 = origin.add(0, 0, z);
            BlockPos p2 = origin.add(ctx.width() - 1, 0, z);
            BlockState f1 = foundation;
            BlockState f2 = foundation;
            if (paletteId != null && !paletteId.isBlank()) {
                f1 = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", p1, (z * 31L) ^ 0xD00D, foundation);
                f2 = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", p2, (z * 31L) ^ 0xF00D, foundation);
            }
            blocks.add(new PlannedBlock(p1, f1));
            blocks.add(new PlannedBlock(p2, f2));
        }
    }

    /**
     * 生成墙体（包含转角柱、门窗和腰线）
     */
    private Set<BlockPos> generateWalls(List<PlannedBlock> blocks, Set<BlockPos> fenceFramePositions,
                               BlockPos origin, HouseGenerationContext ctx) {
        Set<BlockPos> supports = new HashSet<>();
        BitSet widthPosts = timberPosts(ctx, true);
        BitSet depthPosts = timberPosts(ctx, false);
        // The foundation owns y=0, including thresholds and ground-floor sills.
        for (int y = 1; y < ctx.height(); y++) {
            boolean isBandY = y == ctx.height() - 1
                    || (y % ctx.floorHeight() == 0 && y / ctx.floorHeight() < ctx.floors());
            for (int x = 0; x < ctx.width(); x++) {
                for (int z = 0; z < ctx.depth(); z++) {
                    boolean isEdgeX = (x == 0 || x == ctx.width() - 1);
                    boolean isEdgeZ = (z == 0 || z == ctx.depth() - 1);

                    if (isEdgeX || isEdgeZ) {
                        BlockPos pos = origin.add(x, y, z);

                        // 处理门
                        if (ctx.hasDoor() && processDoor(blocks, pos, x, y, z, origin, ctx)) {
                            continue;
                        }

                        // 腰线/檐口
                        if (isBandY) {
                            blocks.add(new PlannedBlock(pos, ctx.materials().trim()));
                            continue;
                        }

                        if (isEdgeX && isEdgeZ) {
                            blocks.add(new PlannedBlock(pos, ctx.materials().pillar()));
                            continue;
                        }

                        // 处理窗户
                        if (ctx.hasWindows() && processWindow(blocks, fenceFramePositions, pos, x, y, z, origin, ctx)) {
                            continue;
                        }

                        // 普通墙体
                        boolean timber = isEdgeZ ? widthPosts.get(x) : depthPosts.get(z);
                        processWallCell(blocks, pos, x, y, z, timber, ctx);
                        if (y == ctx.height()-2 && (timber || HouseGeneratorUtils.isRhythmPilasterExteriorCell(
                                ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), x, y, z, ctx.width(), ctx.depth()))) {
                            supports.add(pos);
                        }
                    }
                }
            }
        }
        return supports;
    }

    /**
     * 处理门
     */
    private boolean processDoor(List<PlannedBlock> blocks, BlockPos pos, int x, int y, int z, 
                                BlockPos origin, HouseGenerationContext ctx) {
        if (!HouseGeneratorUtils.isDoorEdge(ctx.doorSide(), x, z, ctx.width(), ctx.depth())) {
            return false;
        }

        boolean onNorthSouth = (ctx.doorSide() == Direction.NORTH || ctx.doorSide() == Direction.SOUTH);
        int center = onNorthSouth ? (ctx.width() / 2) : (ctx.depth() / 2);
        int offset = (onNorthSouth ? x : z) - center;
        if (offset > 0 || offset <= -ctx.doorWidth()) {
            return false;
        }

        boolean leftSide = ((onNorthSouth ? x : z) < center);
        if (y == 1) {
            blocks.add(new PlannedBlock(pos, HouseGeneratorUtils.withDoorState(
                    ctx.materials().door(), DoubleBlockHalf.LOWER, leftSide, ctx.doorSide())));
            return true;
        }
        if (y == 2) {
            blocks.add(new PlannedBlock(pos, HouseGeneratorUtils.withDoorState(
                    ctx.materials().door(), DoubleBlockHalf.UPPER, leftSide, ctx.doorSide())));
            return true;
        }
        if (ctx.doorStyle().equalsIgnoreCase("arched") && y == 3 && ctx.floorHeight() > 3) {
            blocks.add(new PlannedBlock(pos, Blocks.AIR.getDefaultState()));
            return true;
        }
        if (ctx.doorStyle().equalsIgnoreCase("arched") && y == 4 && ctx.floorHeight() > 3) {
            blocks.add(new PlannedBlock(pos, ctx.materials().trim()));
            return true;
        }

        return false;
    }

    /**
     * 处理窗户
     */
    private boolean processWindow(List<PlannedBlock> blocks, Set<BlockPos> fenceFramePositions, 
                                  BlockPos pos, int x, int y, int z, BlockPos origin, HouseGenerationContext ctx) {
        int localY = y % ctx.floorHeight();
        // Do not repeat a phantom floor in the taller space under the roof.
        if (localY == 0 || y / ctx.floorHeight() >= ctx.floors()) return false;
        boolean inWindowBand = (localY == 1 || localY == 2);
        if (ctx.wallStrategy() == BuildStrategy.SOLID_WALL) {
            inWindowBand = (localY == 1);
        }
        if (!inWindowBand) {
            return false;
        }

        // Only the actual doorway interrupts the facade rhythm.
        Direction entrance = ctx.hasDoor() && y < ctx.floorHeight() ? ctx.doorSide() : null;
        boolean preferSymmetry = (ctx.profile() != null && ctx.profile().rules() != null && ctx.profile().rules().preferSymmetry);
        boolean shouldPlaceWindow = HouseGeneratorUtils.isShouldPlaceWindow(
                ctx.wallStrategy(), ctx.windowRatio(), preferSymmetry,
                ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                x, z, ctx.width(), ctx.depth());
        boolean nearDoor = entrance != null && HouseGeneratorUtils.isNearDoor(entrance, x, z, ctx.width(), ctx.depth());
        
        if (!shouldPlaceWindow || nearDoor) {
            return false;
        }

        boolean alongX = z == 0 || z == ctx.depth() - 1;
        blocks.add(new PlannedBlock(pos, ConnectedBlockStateResolver.straightRun(
                ctx.materials().windowBlock(),alongX)));

        // Gothic mullions
        if (ctx.profile() != null && ctx.profile().details() != null && ctx.profile().details().mullions) {
            HouseDecorator.addMullionBehindWindow(blocks, origin, x, y, z, ctx.width(), ctx.depth(), entrance);
        }

        // 窗套/窗框
        // Upper sills already share the floor band.
        boolean isTopOfBand = ctx.wallStrategy() == BuildStrategy.SOLID_WALL || localY == 2;

        if (isTopOfBand && y + 1 < ctx.height()) {
            boolean pointed = (ctx.profile() != null && ctx.profile().details() != null && ctx.profile().details().pointedArches);
            if (pointed && HouseGeneratorUtils.isPointedArchWindowSafe(
                    ctx.wallStrategy(), ctx.windowRatio(), preferSymmetry,
                    ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                    x, z, ctx.width(), ctx.depth())) {
                HouseDecorator.addPointedWindowFrame(blocks, origin, x, y + 1, z, ctx.width(), ctx.depth(), 
                        ctx.materials().trim(), ctx.materials().roofStairs());
            } else {
                blocks.add(new PlannedBlock(origin.add(x, y + 1, z), ctx.materials().trim()));
            }
        }

        // fence 栅窗窗套
        if (HouseGeneratorUtils.isFenceLikeWindow(ctx.materials().windowBlock())) {
            boolean isEdgeZ = (z == 0 || z == ctx.depth() - 1);
            if (isEdgeZ) {
                HouseGeneratorUtils.tryCollectFenceFrame(fenceFramePositions, origin, ctx.wallStrategy(),
                        ctx.windowRatio(), preferSymmetry, ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                        x - 1, y, z, ctx.width(), ctx.depth());
                HouseGeneratorUtils.tryCollectFenceFrame(fenceFramePositions, origin, ctx.wallStrategy(),
                        ctx.windowRatio(), preferSymmetry, ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                        x + 1, y, z, ctx.width(), ctx.depth());
            } else {
                HouseGeneratorUtils.tryCollectFenceFrame(fenceFramePositions, origin, ctx.wallStrategy(),
                        ctx.windowRatio(), preferSymmetry, ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                        x, y, z - 1, ctx.width(), ctx.depth());
                HouseGeneratorUtils.tryCollectFenceFrame(fenceFramePositions, origin, ctx.wallStrategy(),
                        ctx.windowRatio(), preferSymmetry, ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(), entrance,
                        x, y, z + 1, ctx.width(), ctx.depth());
            }
        }

        return true;
    }

    /**
     * 处理墙体单元格
     */
    private void processWallCell(List<PlannedBlock> blocks, BlockPos pos, int x, int y, int z, 
                                 boolean timberPost, HouseGenerationContext ctx) {
        BlockState wallToUse = HouseGeneratorUtils.applyWallPattern(
                ctx.materials().wall(), ctx.materials().trim(), ctx.materials().foundation(), 
                ctx.wallPattern(), y, ctx.height());

        // Palette override
        boolean customWall = ctx.spec().getMaterials() != null && ctx.spec().getMaterials().hasWall();
        if (!customWall && ctx.paletteId() != null && !ctx.paletteId().isBlank() && wallToUse == ctx.materials().wall()) {
            long salt = (x * 1315423911L) ^ (z * 2654435761L) ^ (y * 97531L);
            wallToUse = PaletteResolver.pick(ctx.world(), ctx.paletteId(), "WALL_BASE", pos, salt, wallToUse);
        }

        // Style-profile wall variants (A1): deterministic per-cell material variety when the style
        // supplies wallVariants and no pattern/palette override already changed this cell.
        if (!customWall && wallToUse == ctx.materials().wall()
                && ctx.profile() != null && ctx.profile().palette() != null
                && ctx.profile().palette().wallVariants != null
                && !ctx.profile().palette().wallVariants.isEmpty()) {
            long vseed = (x * 0x1000193L) ^ (z * 0x100000001B3L) ^ (y * 0x9E3779B1L);
            String pickedWallId = ctx.profile().palette().pickWall(vseed);
            if (pickedWallId != null && !pickedWallId.isBlank()) {
                wallToUse = HouseMaterialResolver.getStateOrDefault(ctx.world(), pickedWallId, wallToUse);
            }
        }

        // Facade composition hint
        String facadeProfile = null;
        try {
            if (ctx.profile() != null && ctx.profile().details() != null) {
                facadeProfile = ctx.profile().details().facadeProfile;
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        if ((facadeProfile == null || facadeProfile.isBlank())
                && (ctx.rhythmWidthPlan().active() || ctx.rhythmDepthPlan().active())) {
            facadeProfile = "base_plinth,vertical_pilasters";
        }
        if (facadeProfile != null && !facadeProfile.isBlank()) {
            wallToUse = HouseGeneratorUtils.applyFacadeProfileToWallCell(
                    wallToUse, ctx.materials().wall(), ctx.materials().trim(), ctx.materials().foundation(),
                    facadeProfile, ctx.doorSide(), x, y, z, ctx.width(), ctx.depth(),
                    ctx.hasDoor(), ctx.floorHeight(),
                    ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan()
            );
        }
        wallToUse = HouseGeneratorUtils.applyRhythmPilasterTrim(
                wallToUse, ctx.materials().wall(), ctx.materials().trim(),
                ctx.rhythmWidthPlan(), ctx.rhythmDepthPlan(),
                x, y, z, ctx.width(), ctx.depth());

        if (timberPost) wallToUse = ctx.materials().pillar();
        blocks.add(new PlannedBlock(pos, wallToUse));
    }

    private static BitSet timberPosts(HouseGenerationContext ctx, boolean alongX) {
        BitSet posts = new BitSet();
        if (!"timber_frame".equalsIgnoreCase(ctx.wallPattern())) return posts;
        int span = (alongX ? ctx.width() : ctx.depth()) - 1;
        var plan = alongX ? ctx.rhythmWidthPlan() : ctx.rhythmDepthPlan();
        posts.set(0);
        posts.set(span);
        if (plan.active() && plan.axisMax() == span + 1) {
            for (int i = 1; i < span; i++) {
                if (plan.isPilasterAxis(i) && (!ctx.hasWindows() || !plan.isWindowAxis(i))) posts.set(i);
            }
            return posts;
        }

        BitSet windows = new BitSet();
        boolean symmetric = ctx.profile() != null && ctx.profile().rules() != null
                && ctx.profile().rules().preferSymmetry;
        if (ctx.hasWindows()) {
            for (int i = 1; i < span; i++) {
                if (HouseGeneratorUtils.isShouldPlaceWindow(ctx.wallStrategy(), ctx.windowRatio(), symmetric,
                        alongX ? i : 0, alongX ? 0 : i, ctx.width(), ctx.depth())) windows.set(i);
            }
        }
        int bays = Math.max(1, Math.round(span / 4f));
        // A single center post needs an actual center block.
        if (span % 2 != 0 && bays % 2 == 0) bays += span > bays * 4 ? 1 : -1;
        for (int bay = 1; bay * 2 <= bays; bay++) {
            int target = Math.round((float) bay * span / bays);
            for (int delta : new int[]{0, -1, 1}) {
                int i = target + delta;
                if (i < 2 || i * 2 > span || windows.get(i) || windows.get(span-i)) continue;
                if (posts.get(i-1) || posts.get(i)) continue;
                posts.set(i);
                posts.set(span-i);
                break;
            }
        }
        return posts;
    }

    /**
     * 添加栅窗窗套
     */
    private void addFenceFrames(List<PlannedBlock> blocks, Set<BlockPos> fenceFramePositions, 
                                BlockPos origin, HouseGenerationContext ctx) {
        if (!fenceFramePositions.isEmpty()) {
            for (BlockPos fp : fenceFramePositions) {
                blocks.add(new PlannedBlock(fp, ctx.materials().trim()));
            }
        }
    }

    /**
     * 生成地板和天花
     */
    private void generateFloorsAndCeilings(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        HouseLayoutGenerator.LayoutCourtyard courtyard = ctx.layoutInfo().courtyard();

        for (int f = 0; f < ctx.floors(); f++) {
            int floorY = f * ctx.floorHeight();

            // 地板
            for (int x = 1; x < ctx.width() - 1; x++) {
                for (int z = 1; z < ctx.depth() - 1; z++) {
                    if (courtyard.enabled() && courtyard.containsInterior(x, z)) continue;
                    BlockPos fp = origin.add(x, floorY, z);
                    BlockState fl = ctx.materials().floor();
                    if (ctx.paletteId() != null && !ctx.paletteId().isBlank()
                            && (ctx.spec().getMaterials() == null || !ctx.spec().getMaterials().hasFloor())) {
                        long salt = (x * 31L) ^ (z * 17L) ^ (floorY * 13L);
                        fl = PaletteResolver.pick(ctx.world(), ctx.paletteId(), "FLOORING", fp, salt, fl);
                    }
                    blocks.add(new PlannedBlock(fp, fl));
                }
            }

            // 天花（除了顶层）
            if (f < ctx.floors() - 1) {
                int cy = floorY + ctx.floorHeight();
                if (cy > 0 && cy < ctx.height()) {
                    for (int x = 1; x < ctx.width() - 1; x++) {
                        blocks.add(new PlannedBlock(origin.add(x, cy, 1), ctx.materials().trim()));
                        blocks.add(new PlannedBlock(origin.add(x, cy, ctx.depth() - 2), ctx.materials().trim()));
                    }
                    for (int z = 1; z < ctx.depth() - 1; z++) {
                        blocks.add(new PlannedBlock(origin.add(1, cy, z), ctx.materials().trim()));
                        blocks.add(new PlannedBlock(origin.add(ctx.width() - 2, cy, z), ctx.materials().trim()));
                    }
                }
            }
        }
    }

    /**
     * 生成内部分区
     */
    private void generateStairs(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        // Run parallel to the divider. Side landings also work in a four-cell interior.
        Direction front = ctx.doorSide();
        boolean rear = "front_back".equals(ctx.layoutInfo().plan()) && !ctx.layoutInfo().courtyard().enabled();
        Direction side = rear ? front.getOpposite() : front.rotateYClockwise();
        Direction run = rear ? front.rotateYClockwise() : front;
        int rise = ctx.floorHeight();
        int x = side == Direction.WEST ? 1 : side == Direction.EAST ? ctx.width()-2 : (ctx.width()-rise)/2;
        int z = side == Direction.NORTH ? 1 : side == Direction.SOUTH ? ctx.depth()-2 : (ctx.depth()-rise)/2;
        if (run == Direction.WEST) x += rise-1;
        if (run == Direction.NORTH) z += rise-1;
        var axis = origin.add(x,0,z);
        var stair = Blocks.OAK_STAIRS.getDefaultState()
                .with(net.minecraft.state.property.Properties.HORIZONTAL_FACING, run.getOpposite());
        for (int floor=1; floor<ctx.floors(); floor++) {
            for (int j=0; j<rise; j++) {
                var opening = axis.up(floor*rise).offset(run,j);
                if (j>0) blocks.add(new PlannedBlock(opening, Blocks.AIR.getDefaultState()));
                blocks.add(new PlannedBlock(opening.down(j), stair));
            }
        }
    }

    private void generatePartitions(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        HouseLayoutGenerator.generatePartitions(blocks, origin, ctx.width(), ctx.depth(), ctx.height(), 
                ctx.floors(), ctx.floorHeight(), ctx.materials().wall(), ctx.materials().trim(), 
                ctx.doorSide(), ctx.layoutInfo());
    }

    private HouseRoofFrame addTieBeams(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx,
                             Set<BlockPos> supports, String roofType) {
        boolean traditional = ctx.style() == BuildingStyle.ASIAN || (ctx.profile() != null
                && ctx.profile().details() != null && ctx.profile().details().emphasizeEaves);
        if (!traditional || supports.isEmpty()) return null;
        boolean xieShan = "xie_shan".equalsIgnoreCase(roofType);
        if (!xieShan && !"hipped".equalsIgnoreCase(roofType) && !"pyramid".equalsIgnoreCase(roofType)) return null;
        int upperFloor = (ctx.floors()-1)*ctx.floorHeight();
        if (ctx.height()-1-upperFloor < 3) return null; // Keep two clear cells above the floor.

        boolean alongX = xieShan
                ? HouseRoofGenerator.ridgeAlongX(ctx.width(),ctx.depth(),ctx.doorSide(),ctx.spec())
                : ctx.width() >= ctx.depth();
        var run = alongX ? Direction.SOUTH : Direction.EAST;
        int span = alongX ? ctx.depth() : ctx.width();
        var beam = HouseRoofGenerator.horizontalMember(ctx.materials().pillar(),run.getAxis());
        var court = ctx.layoutInfo().courtyard();
        int length = alongX ? ctx.width() : ctx.depth();
        var ties = new BitSet(length);
        var occupied = new HashSet<BlockPos>();
        for (var change : blocks) {
            var pos = change.getPos();
            if (pos.getY() != origin.getY() + ctx.height() - 1) continue;
            if (change.getTargetState().isAir()) occupied.remove(pos);
            else occupied.add(pos);
        }
        for (int i=1; i<length-1; i++) {
            var post = origin.add(alongX ? i : 0, ctx.height()-2, alongX ? 0 : i);
            var opposite = post.offset(run,span-1);
            if (!supports.contains(post) || !supports.contains(opposite)) continue;
            if (!BuildConstraintContext.allow(post) || !BuildConstraintContext.allow(opposite)
                    || !BuildConstraintContext.allow(post.up()) || !BuildConstraintContext.allow(opposite.up())) continue;
            if (court.enabled() && (alongX ? i>=court.x0() && i<=court.x1() : i>=court.z0() && i<=court.z1())) continue;

            // Accept the whole span or none of it. Clipping would leave hanging beam ends.
            var pending = new ArrayList<PlannedBlock>(span-2);
            for (int j=1; j<span-1; j++) {
                var pos = post.up().offset(run,j);
                if (!BuildConstraintContext.allow(pos) || occupied.contains(pos)) break;
                pending.add(new PlannedBlock(pos,beam));
            }
            if (pending.size()==span-2) {
                blocks.addAll(pending);
                ties.set(i);
            }
        }
        return ties.cardinality() < 2 ? null : new HouseRoofFrame(origin.up(ctx.height()), alongX, span, length, ties);
    }

    /**
     * 生成屋顶
     */
    private void generateRoof(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx, Set<BlockPos> supports) {
        if (!ctx.hasRoof()) {
            return;
        }

        String actualRoofType = resolveActualRoofType(ctx);
        BlockState[] roofMaterials = applyPaletteToRoof(ctx.world(), origin, ctx.materials(), ctx.paletteId(), ctx.spec());
        
        var frame = addTieBeams(blocks, origin, ctx, supports, actualRoofType);
        int shellStart = blocks.size();

        // 使用 HouseRoofGenerator 生成屋顶
        HouseRoofGenerator.generateRoof(blocks, origin, ctx.width(), ctx.depth(), ctx.height(), actualRoofType,
                ctx.materials().roof(), roofMaterials[0], roofMaterials[1], ctx.materials().roofTrim(),
                ctx.style(), ctx.profile(), ctx.doorSide(), ctx.spec(), ctx.paletteId(), ctx.materials().wall(), supports);
        
        // 徽派马头墙
        BuildStrategy roofStrategy = (ctx.profile() != null) 
                ? ctx.profile().resolve("ROOF", java.util.Collections.emptySet())
                : ("flat".equalsIgnoreCase(actualRoofType)) ? BuildStrategy.ROOF_FLAT : BuildStrategy.ROOF_SLOPE;
        
        if (HorseHeadWallGenerator.isHuizhouStyle(ctx.spec(), ctx.paletteId()) 
                && ("gable".equalsIgnoreCase(actualRoofType) || roofStrategy == BuildStrategy.ROOF_SLOPE
                || ctx.style() == BuildingStyle.MEDIEVAL || ctx.style() == BuildingStyle.RUSTIC)) {
            int roofHeight = Math.min((ctx.width() - 1) / 2 + 1, 7);
            HorseHeadWallGenerator.generate(blocks, origin, ctx.width(), ctx.depth(), ctx.height(), roofHeight, 
                    ctx.materials().wall(), ctx.materials().trim(), roofMaterials[1], ctx.doorSide());
        }

        // 庭院开口
        HouseLayoutGenerator.LayoutCourtyard courtyard = ctx.layoutInfo().courtyard();
        if (courtyard.enabled()) {
            int yMax = ctx.height() + 14;
            for (int y = 1; y <= yMax; y++) {
                for (int x = courtyard.x0(); x <= courtyard.x1(); x++) {
                    for (int z = courtyard.z0(); z <= courtyard.z1(); z++) {
                        blocks.add(new PlannedBlock(origin.add(x, y, z), Blocks.AIR.getDefaultState()));
                    }
                }
            }
        }
        if (frame != null) frame.complete(blocks, shellStart, ctx);
    }

    /**
     * 解析实际的屋顶类型
     */
    private String resolveActualRoofType(HouseGenerationContext ctx) {
        String actualRoofType = ctx.roofType();
        // normalize aliases
        if ("hip".equalsIgnoreCase(actualRoofType)) actualRoofType = "hipped";
        if (actualRoofType != null) {
            String rt = actualRoofType.trim().toLowerCase(java.util.Locale.ROOT);
            if (rt.equals("xie_shan") || rt.equals("xieshan") || rt.equals("xie-shan") || rt.equals("xie shan") || rt.contains("xie")) {
                actualRoofType = "xie_shan";
            }
        }

        return actualRoofType;
    }

    /**
     * 生成门口照明
     */
    private void generateLighting(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx, int balconyRadius) {
        if (!ctx.hasDoor()) {
            return;
        }

        String lightingMode = "door";
        String lightingType = "torch";
        int lightingSpacing = 6;
        boolean banner = false;
        String bannerColor = "red";

        if (ctx.spec().getExtra() != null) {
            Object lm = ctx.spec().getExtra().get("lighting");
            Object lt = ctx.spec().getExtra().get("lightingType");
            Object ls = ctx.spec().getExtra().get("lightingSpacing");
            Object bn = ctx.spec().getExtra().get("banner");
            Object bc = ctx.spec().getExtra().get("bannerColor");
            if (lm != null) lightingMode = String.valueOf(lm).trim().toLowerCase();
            if (lt != null) lightingType = String.valueOf(lt).trim().toLowerCase();
            if (ls != null) {
                try {
                    int v = (ls instanceof Number n) ? n.intValue() : Integer.parseInt(String.valueOf(ls).trim());
                    lightingSpacing = Math.max(2, Math.min(12, v));
                } catch (Exception e) { LOG.debug("best-effort step failed", e); }
            }
            if (bn instanceof Boolean b) banner = b;
            else if (bn != null) {
                String s = String.valueOf(bn).trim().toLowerCase();
                if (!s.isEmpty()) banner = (s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on"));
            }
            if (bc != null) {
                String s = String.valueOf(bc).trim().toLowerCase();
                if (!s.isEmpty()) bannerColor = s;
            }
        }

        HouseDecorator.generateLighting(blocks, origin, ctx.width(), ctx.depth(), ctx.materials().foundation(), 
                ctx.doorSide(), lightingMode, lightingType, lightingSpacing, banner ? bannerColor : null, 
                ctx.paletteId(), ctx.world(), balconyRadius);
    }

    /**
     * 生成装饰元素
     */
    private void generateDecorations(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        try {
            if (ctx.profile() != null && ctx.profile().details() != null) {
                HouseDecorator.decorate(blocks, origin, ctx.world(), ctx, ctx.width(), ctx.depth(), ctx.height(),
                        ctx.materials().wall(), ctx.materials().trim(), ctx.materials().foundation(), ctx.materials().pillar(),
                        ctx.materials().roof(), ctx.materials().roofStairs(), ctx.materials().roofSlab(), 
                        ctx.materials().windowBlock(), ctx.paletteId(), ctx.profile().details(), ctx.layoutInfo());
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
    }

    /**
     * 生成临水码头（如果满足条件）
     */
    private void generateWaterfrontPier(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        try {
            generateWaterfrontPierIfNeeded(blocks, ctx.world(), ctx.spec(), origin, ctx.width(), ctx.depth(), 
                    ctx.height(), ctx.doorSide(), ctx.paletteId());
        } catch (Exception e) {
            // 静默失败，不影响主建筑生成
        }
    }

    /**
     * 生成临水码头（如果满足条件）
     */
    private static void generateWaterfrontPierIfNeeded(
            List<PlannedBlock> blocks, ServerWorld world, BuildingSpec spec,
            BlockPos origin, int width, int depth, int height, Direction doorSide, String paletteId) {
        
        // 检查是否启用（通过配置控制，默认启用）
        if (spec != null && spec.getExtra() != null) {
            Object waterfrontObj = spec.getExtra().get("waterfront");
            if (waterfrontObj instanceof java.util.Map<?, ?> wf) {
                Object enabled = wf.get("enabled");
                if (enabled != null && !Boolean.parseBoolean(String.valueOf(enabled))) {
                    return; // 禁用
                }
            }
        }
        
        // 检测附近水体
        WaterDetector.WaterDetectionResult waterResult = WaterDetector.detectNearbyWater(
            world, origin, width, depth, 8, 8
        );
        
        if (!waterResult.hasWater()) {
            return; // 没有附近水体
        }
        
        // 计算建筑出入口位置
        BlockPos buildingExit = calculateDoorExitPosition(origin, width, depth, doorSide);
        
        // 寻找最佳接驳点
        WaterDetector.PierAnchor anchor = WaterDetector.findBestPierAnchor(
            world, buildingExit, doorSide, 8
        );
        
        if (anchor == null) {
            return; // 未找到合适的接驳点
        }
        
        // 生成码头
        List<PlannedBlock> pierBlocks = WaterfrontPierGenerator.generate(
            world, anchor, paletteId, 3  // 默认宽度3格
        );
        
        blocks.addAll(pierBlocks);
    }
    
    /**
     * 计算建筑出入口位置（门外的位置）
     */
    private static BlockPos calculateDoorExitPosition(BlockPos origin, int width, int depth, Direction doorSide) {
        int cx = width / 2;
        int cz = depth / 2;
        
        return switch (doorSide) {
            case NORTH -> origin.add(cx, 0, -1);  // 门外1格
            case SOUTH -> origin.add(cx, 0, depth);
            case EAST -> origin.add(width, 0, cz);
            case WEST -> origin.add(-1, 0, cz);
            default -> origin.add(cx, 0, -1);
        };
    }
}
