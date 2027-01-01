package com.formacraft.server.generation.structure;

import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;

import java.util.List;
import java.util.Set;

/**
 * 房屋屋顶生成器
 * 
 * 负责生成各种类型的屋顶结构，包括：
 * - 四坡屋顶（hipped）
 * - 歇山顶（xie_shan）
 * - 双坡屋顶（gable）
 * - 尖塔屋顶（spires）
 * - 平顶（flat）
 * - 飞檐装饰
 * 
 * 从 HouseGenerator 中拆分出来，以提高代码可维护性。
 */
public class HouseRoofGenerator {

    private static final FcaLog LOG = FcaLog.of("HouseRoofGenerator");
    
    private HouseRoofGenerator() {} // Utility class
    
    /**
     * 生成屋顶
     * 
     * @param blocks 方块列表
     * @param origin 建筑原点
     * @param width 建筑宽度
     * @param depth 建筑深度
     * @param height 建筑高度
     * @param roofType 屋顶类型（hipped, xie_shan, gable, spires, flat等）
     * @param roof 屋顶主材质
     * @param roofStairs 屋顶楼梯材质
     * @param roofSlab 屋顶半砖材质
     * @param trim 装饰材质
     * @param style 建筑风格
     * @param profile 风格配置（可选）
     * @param doorSide 门朝向
     * @param spec 建筑规格（用于检查样式配置，可选）
     * @param paletteId 调色板ID（可选）
     */
    public static void generateRoof(
            List<PlannedBlock> blocks,
            BlockPos origin,
            int width,
            int depth,
            int height,
            String roofType,
            BlockState roof,
            BlockState roofStairs,
            BlockState roofSlab,
            BlockState trim,
            BuildingStyle style,
            StyleProfile profile,
            Direction doorSide,
            BuildingSpec spec,
            String paletteId) {
        
        generateRoof(blocks, origin, width, depth, height, roofType, roof, roofStairs, roofSlab,
                trim, style, profile, doorSide, spec, paletteId, trim);
    }

    public static void generateRoof(
            List<PlannedBlock> blocks,
            BlockPos origin,
            int width,
            int depth,
            int height,
            String roofType,
            BlockState roof,
            BlockState roofStairs,
            BlockState roofSlab,
            BlockState trim,
            BuildingStyle style,
            StyleProfile profile,
            Direction doorSide,
            BuildingSpec spec,
            String paletteId, BlockState wall) {
        generateRoof(blocks, origin, width, depth, height, roofType, roof, roofStairs, roofSlab,
                trim, style, profile, doorSide, spec, paletteId, wall, null);
    }

    static void generateRoof(List<PlannedBlock> blocks, BlockPos origin, int width, int depth, int height,
                             String roofType, BlockState roof, BlockState roofStairs, BlockState roofSlab,
                             BlockState trim, BuildingStyle style, StyleProfile profile, Direction doorSide,
                             BuildingSpec spec, String paletteId, BlockState wall, Set<BlockPos> supports) {
        if (blocks == null || origin == null || roofType == null) {
            return;
        }
        
        // 标准化屋顶类型
        String actualRoofType = normalizeRoofType(roofType, style, profile);
        
        boolean emphasizeEaves = profile != null && profile.details() != null && profile.details().emphasizeEaves;
        boolean overhang = style == BuildingStyle.ASIAN || emphasizeEaves;
        boolean hip = "xie_shan".equals(actualRoofType) || "hipped".equals(actualRoofType)
                || "pyramid".equals(actualRoofType);
        String eavesProfile = profile != null && profile.details() != null ? profile.details().eavesProfile : null;
        boolean flatRoof = false;
        if (hip) {
            if ("xie_shan".equalsIgnoreCase(actualRoofType)) {
                addXieShanRoof(blocks, origin, width, depth, height, roof, roofStairs, roofSlab,
                        overhang, emphasizeEaves, wall, ridgeAlongX(width, depth, doorSide, spec));
            } else {
                addHippedRoof(blocks, origin, width, depth, height, roof, roofStairs, roofSlab, overhang, emphasizeEaves);
            }
            
        } else if ("spires".equalsIgnoreCase(actualRoofType) || "spire".equalsIgnoreCase(actualRoofType)) {
            addSpireRoof(blocks, origin, width, depth, height, roof, roofStairs, roofSlab, trim);
            
        } else if ("gable".equalsIgnoreCase(actualRoofType)) {
            addGableRoof(blocks, origin, width, depth, height, roof, roofStairs, roofSlab, trim, 
                        doorSide, spec, paletteId, wall);
            
        } else {
            // 平顶（现代/未来风格）
            flatRoof = true;
            addFlatRoof(blocks, origin, width, depth, height, roof, trim, style,
                    eavesProfile != null && eavesProfile.toLowerCase(java.util.Locale.ROOT).contains("parapet"));
        }
        
        // Keep the load-bearing inner ring separate from the outer drip course.
        if (hip && overhang) {
            addRing(blocks, origin, width, depth, height-1, 1, trim);
            addRing(blocks, origin, width, depth, height-1, 2, roofSlab);
        } else {
            var drip = flatRoof && roofSlab != null && roofSlab.contains(Properties.SLAB_TYPE)
                    && roofSlab.get(Properties.SLAB_TYPE) == net.minecraft.block.enums.SlabType.BOTTOM
                    ? roofSlab.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.TOP) : roofSlab;
            addRing(blocks, origin, width, depth, height-1, 1, drip);
        }
        
        // 檐口轮廓
        if (eavesProfile != null && !eavesProfile.isBlank()) {
            applyEavesProfile(blocks, origin, width, depth, height, style, eavesProfile, trim, roof, roofSlab);
        }
        
        // 额外一圈线脚（更有"屋檐层次"）：仅在"偏层次屋顶"的风格下启用
        if (height >= 4 && profile != null && profile.rules() != null && profile.rules().layeredRoof) {
            addRing(blocks, origin, width, depth, height-2, 1, trim);
        }
        
        // 中式：简化斗拱/雀替（檐下 1 格）+ 彩画点缀
        if (style == BuildingStyle.ASIAN || (profile != null && profile.details() != null && profile.details().emphasizeEaves)) {
            addDougongAndPainting(blocks, origin, width, depth, height, trim, supports);
        }
    }
    
    /**
     * 标准化屋顶类型
     */
    private static String normalizeRoofType(String roofType, BuildingStyle style, StyleProfile profile) {
        if (roofType == null || roofType.isBlank()) {
            return (style == BuildingStyle.ASIAN) ? "hipped" : "gable";
        }
        
        String rt = roofType.trim().toLowerCase(java.util.Locale.ROOT);
        if ("hip".equals(rt)) rt = "hipped";
        if (rt.equals("xie_shan") || rt.equals("xieshan") || rt.equals("xie-shan") || rt.equals("xie shan") || rt.contains("xie")) {
            rt = "xie_shan";
        }
        
        return rt;
    }
    
    /**
     * 双坡顶和歇山顶共用的正脊方向。
     */
    static boolean ridgeAlongX(int width, int depth, Direction doorSide, BuildingSpec spec) {
        Object axis = spec == null || spec.getExtra() == null ? null : spec.getExtra().get("ridgeAxis");
        String requested = String.valueOf(axis).trim();
        if ("X".equalsIgnoreCase(requested)) return true;
        if ("Z".equalsIgnoreCase(requested)) return false;
        return width > depth || (width == depth && doorSide != null && doorSide.getAxis() == Direction.Axis.X);
    }

    private static void addGableRoof(List<PlannedBlock> blocks, BlockPos origin, int width, int depth, int height,
                                     BlockState roof, BlockState roofStairs, BlockState roofSlab, BlockState trim,
                                     Direction doorSide, BuildingSpec spec, String paletteId, BlockState wall) {
        boolean japanese = isJapaneseTraditionalStyle(spec, paletteId);
        boolean fixedGables = japanese || (spec != null && HorseHeadWallGenerator.isHuizhouStyle(spec, paletteId));
        boolean alongX = !fixedGables && ridgeAlongX(width, depth, doorSide, spec);
        int span = alongX ? depth : width;
        int length = alongX ? width : depth;
        int rise = Math.min((span - 1) / 2, 6);
        pitchedShell(blocks, origin, span, length, height, rise, alongX, roof, roofStairs, roofSlab, wall);
        if (japanese && (doorSide == Direction.NORTH || doorSide == Direction.SOUTH)) {
            addKaraHafuGable(blocks, origin, width, depth, height, rise + 1, doorSide, roofSlab, trim);
        }
    }

    // Limit the rise, never the horizontal run. Even spans have a two-cell ridge.
    private static void pitchedShell(List<PlannedBlock> blocks, BlockPos origin, int span, int length,
                                     int height, int rise, boolean alongX, BlockState roof,
                                     BlockState stairs, BlockState slab, BlockState wall) {
        int run = (span - 1) / 2;
        Direction uphill = alongX ? Direction.SOUTH : Direction.EAST;
        for (int i = 0; i < span; i++) {
            int inset = Math.min(i, span - 1 - i);
            int y = roofLevel(inset, run, rise);
            boolean ridge = inset == run;
            boolean climbs = !ridge && roofLevel(inset + 1, run, rise) > y;
            BlockState surface = climbs ? withFacingIfPossible(stairs, i < span / 2 ? uphill : uphill.getOpposite()) : roof;
            for (int j = -1; j <= length; j++) {
                var base = origin.add(alongX ? j : i, height, alongX ? i : j);
                if (j == 0 || j == length - 1) {
                    for (int k = 0; k < y; k++) blocks.add(new PlannedBlock(base.up(k), wall));
                } else if (inset > 0 && roofLevel(inset - 1, run, rise) < y) {
                    blocks.add(new PlannedBlock(base.up(y - 1), roof));
                }
                blocks.add(new PlannedBlock(base.up(y), surface));
                if (ridge) blocks.add(new PlannedBlock(base.up(y + 1), slab));
            }
        }
    }

    private static int roofLevel(int inset, int run, int rise) {
        return run == 0 ? 0 : (int) Math.round((double) inset * rise / run);
    }

    static BlockState slabBearing(BlockState material) {
        if (material.contains(Properties.SLAB_TYPE)
                && material.get(Properties.SLAB_TYPE) == net.minecraft.block.enums.SlabType.BOTTOM)
            return material.with(Properties.SLAB_TYPE,net.minecraft.block.enums.SlabType.DOUBLE);
        return material;
    }

    private static void addFlatRoof(List<PlannedBlock> blocks, BlockPos origin, int width, int depth, int height,
                                   BlockState roof, BlockState trim, BuildingStyle style, boolean raisedParapet) {
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                blocks.add(new PlannedBlock(origin.add(x, height, z), roof));
            }
        }
        // Intermediate courses bear the next ring. Leave the exposed cap as authored.
        var bearing = slabBearing(trim);
        addRing(blocks, origin, width, depth, height, 1, bearing);
        if (raisedParapet) addRing(blocks, origin, width, depth, height + 1, 1, bearing);
        addRing(blocks, origin, width, depth, height + (raisedParapet ? 2 : 1), 1, trim);

        // 现代风格：简单天窗（中间一条玻璃）
        if (style == BuildingStyle.MODERN || style == BuildingStyle.FUTURISTIC) {
            int midZ = depth / 2;
            for (int x = 2; x < width - 2; x++) {
                blocks.add(new PlannedBlock(origin.add(x, height, midZ), Blocks.GLASS.getDefaultState()));
            }
        }
    }
    
    /**
     * 按构件方向调整原木等具有轴向属性的材料。
     */
    static BlockState horizontalMember(BlockState state, Direction.Axis axis) {
        return state.contains(Properties.AXIS) ? state.with(Properties.AXIS, axis) : state;
    }

    private static void addRing(List<PlannedBlock> blocks, BlockPos origin, int width, int depth,
                                int y, int offset, BlockState material) {
        int east = width-1+offset, south = depth-1+offset;
        var across = horizontalMember(material, Direction.Axis.X);
        var along = horizontalMember(material, Direction.Axis.Z);
        for (int x=-offset; x<=east; x++) {
            blocks.add(new PlannedBlock(origin.add(x,y,-offset),across));
            blocks.add(new PlannedBlock(origin.add(x,y,south),across));
        }
        for (int z=1-offset; z<south; z++) {
            blocks.add(new PlannedBlock(origin.add(-offset,y,z),along));
            blocks.add(new PlannedBlock(origin.add(east,y,z),along));
        }
    }

    private static BlockState withFacingIfPossible(BlockState state, Direction facing) {
        if (state == null) return null;
        try {
            if (state.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)) {
                return state.with(net.minecraft.state.property.Properties.HORIZONTAL_FACING, facing);
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        return state;
    }
    
    private static boolean isJapaneseTraditionalStyle(BuildingSpec spec, String paletteId) {
        try {
            if (spec != null && spec.getExtra() != null) {
                Object spid = spec.getExtra().get("styleProfileId");
                if (spid != null) {
                    String s = String.valueOf(spid).trim();
                    if (s.equals("Japanese_Traditional")) return true;
                }
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        if (paletteId == null) return false;
        String p = paletteId.trim().toUpperCase(java.util.Locale.ROOT);
        return p.contains("JAPAN") || p.contains("JAPANESE");
    }
    
    /**
     * 官式四坡屋顶（近似庑殿/歇山的屋面表达）
     * - overhang: 出檐（扩大一圈）
     * - flyingEaves: 飞檐角（四角上翘）+ 更细檐口层次
     */
    private static void addHippedRoof(List<PlannedBlock> blocks, BlockPos o, int w, int d, int baseH,
                                      BlockState roofMain, BlockState roofStairs, BlockState roofSlab,
                                      boolean overhang, boolean flyingEaves) {
        int ox = overhang ? -1 : 0;
        int oz = overhang ? -1 : 0;
        int ow = w + (overhang ? 2 : 0);
        int od = d + (overhang ? 2 : 0);

        int run = (Math.min(ow, od) - 1) / 2;
        int rise = Math.min(run, 6);
        for (int x = 0; x < ow; x++) for (int z = 0; z < od; z++) {
            int dx = Math.min(x, ow - 1 - x);
            int dz = Math.min(z, od - 1 - z);
            int inset = Math.min(dx, dz);
            int y = roofLevel(inset, run, rise);
            var base = o.add(ox + x, baseH, oz + z);
            // Keep the roof base closed, with a solid backing behind each riser.
            if (y > 0) blocks.add(new PlannedBlock(base, roofMain));
            if (y > 1 && roofLevel(inset - 1, run, rise) < y)
                blocks.add(new PlannedBlock(base.up(y - 1), roofMain));
            BlockState surface = roofMain;
            if (inset < run && dx != dz && roofLevel(inset + 1, run, rise) > y) {
                Direction uphill = dx < dz ? (x < ow / 2 ? Direction.EAST : Direction.WEST)
                        : (z < od / 2 ? Direction.SOUTH : Direction.NORTH);
                surface = withFacingIfPossible(roofStairs, uphill);
            }
            blocks.add(new PlannedBlock(base.up(y), surface));
            // The four hip ridges meet the main ridge at its endpoints.
            if (inset == run || (overhang && dx == dz && !(flyingEaves && inset == 0)))
                blocks.add(new PlannedBlock(base.up(y + 1), roofSlab));
        }

        if (flyingEaves && overhang) {
            addFlyingEavesCorners(blocks, o, baseH, ox, oz, ow, od, roofMain, roofSlab);
        }
    }
    
    // 歇山顶：下段四坡，山面收进后上段双坡。
    private static void addXieShanRoof(List<PlannedBlock> blocks, BlockPos o, int w, int d, int baseH,
                                       BlockState roofMain, BlockState roofStairs, BlockState roofSlab,
                                       boolean overhang, boolean flyingEaves, BlockState wall, boolean alongX) {
        int ox = overhang ? -1 : 0;
        int oz = overhang ? -1 : 0;
        int ow = w + (overhang ? 2 : 0);
        int od = d + (overhang ? 2 : 0);

        int span = alongX ? od : ow;
        int length = alongX ? ow : od;
        int run = (span - 1) / 2;
        int rise = Math.min(run, 7);
        // Leave at least two ridge cells even when the short axis is explicitly requested.
        int setback = Math.min(Math.max(1, run / 2), (length - 2) / 2);
        int hipHeight = roofLevel(setback, run, rise);
        Direction across = alongX ? Direction.SOUTH : Direction.EAST;
        Direction along = alongX ? Direction.EAST : Direction.SOUTH;

        for (int j = 0; j < length; j++) {
            int end = Math.min(j, length - 1 - j);
            for (int i = 0; i < span; i++) {
                int side = Math.min(i, span - 1 - i);
                boolean endSlope = end < setback && end < side;
                int inset = endSlope ? end : side;
                int y = roofLevel(inset, run, rise);
                var base = o.add(ox + (alongX ? j : i), baseH, oz + (alongX ? i : j));
                boolean ridge = end >= setback && side == run;

                if (end == setback && y > hipHeight) {
                    // Close the exposed triangle with the house wall above the lower hip.
                    for (int k = 0; k < y; k++)
                        blocks.add(new PlannedBlock(base.up(k), k < hipHeight ? roofMain : wall));
                } else {
                    if (y > 0) blocks.add(new PlannedBlock(base, roofMain));
                    if (y > 1 && roofLevel(inset - 1, run, rise) < y)
                        blocks.add(new PlannedBlock(base.up(y - 1), roofMain));
                }
                BlockState surface = roofMain;
                // The gable verge turns onto the lower diagonal at the setback.
                boolean branch = overhang && end == Math.min(side, setback)
                        && !(flyingEaves && side == 0);
                if (!ridge && !branch && (end >= setback || side != end) && roofLevel(inset + 1, run, rise) > y) {
                    Direction uphill = endSlope ? (j < length / 2 ? along : along.getOpposite())
                            : (i < span / 2 ? across : across.getOpposite());
                    surface = withFacingIfPossible(roofStairs, uphill);
                }
                blocks.add(new PlannedBlock(base.up(y), surface));
                if (ridge || branch) blocks.add(new PlannedBlock(base.up(y + 1), roofSlab));
            }
        }

        // flying eaves corners: reuse existing horn for imperial silhouette emphasis
        if (flyingEaves && overhang) {
            addFlyingEavesCorners(blocks, o, baseH, ox, oz, ow, od, roofMain, roofSlab);
        }
    }
    
    /**
     * Spire roof (MVP):
     * - Build a steep gable as base.
     * - Add 4 corner spires for a gothic silhouette.
     */
    private static void addSpireRoof(List<PlannedBlock> blocks, BlockPos origin, int width, int depth, int height,
                                     BlockState roofMain, BlockState roofStairs, BlockState roofSlab, BlockState trim) {
        int roofHeight = Math.min((width - 1) / 2 + 1, 9);
        pitchedShell(blocks, origin, width, depth, height, roofHeight - 1, false,
                roofMain, roofStairs, roofSlab, trim);
        for (int z = 0; z <= depth; z += 2) {
            for (int x = (width - 1) / 2; x <= width / 2; x++) {
                blocks.add(new PlannedBlock(origin.add(x, height + roofHeight, z), roofMain));
                blocks.add(new PlannedBlock(origin.add(x, height + roofHeight + 1, z), trim));
            }
        }

        // Corner spires (small vertical tapers)
        int spireBaseY = height + 1;
        int spireH = Math.max(4, Math.min(10, roofHeight + 1));
        addCornerSpire(blocks, origin.add(0, spireBaseY, 0), spireH, roofMain, trim);
        addCornerSpire(blocks, origin.add(width - 1, spireBaseY, 0), spireH, roofMain, trim);
        addCornerSpire(blocks, origin.add(0, spireBaseY, depth - 1), spireH, roofMain, trim);
        addCornerSpire(blocks, origin.add(width - 1, spireBaseY, depth - 1), spireH, roofMain, trim);
    }
    
    private static void addCornerSpire(List<PlannedBlock> blocks, BlockPos base, int h, BlockState body, BlockState tip) {
        for (int i = 0; i < h; i++) {
            int r = Math.max(0, 1 - (i / 3)); // taper quickly (2x2 then 1x1)
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = base.add(dx, i, dz);
                    blocks.add(new PlannedBlock(p, (i == h - 1) ? tip : body));
                }
            }
        }
    }
    
    /**
     * 唐破风（kara-hafu）MVP：在正面山墙做一个"拱形/曲线"屋檐轮廓。
     */
    private static void addKaraHafuGable(List<PlannedBlock> blocks, BlockPos origin,
                                         int width, int depth, int height, int roofHeight,
                                         Direction doorSide, BlockState roofSlab, BlockState trim) {
        if (blocks == null || origin == null) return;
        if (width < 9 || depth < 7) return;
        if (doorSide == null) doorSide = Direction.SOUTH;
        if (roofSlab == null) roofSlab = Blocks.STONE_BRICK_SLAB.getDefaultState();
        if (trim == null) trim = Blocks.STONE_BRICKS.getDefaultState();

        // Front gable plane: z=-1 for NORTH, z=depth for SOUTH (matches roof overhang loops)
        int zFront = (doorSide == Direction.NORTH) ? -1 : depth;
        int yBase = height + Math.max(1, roofHeight / 2);
        int yPeak = height + roofHeight + 2;

        int mid = width / 2;
        int span = Math.min(6, Math.max(4, width / 3));
        int x0 = Math.max(1, mid - span);
        int x1 = Math.min(width - 2, mid + span);

        // build a stepped "arc": higher in the center, lower toward sides
        for (int x = x0; x <= x1; x++) {
            int dx = Math.abs(x - mid);
            int y = yPeak - (dx / 2); // pseudo curve
            y = Math.max(yBase, Math.min(yPeak, y));
            blocks.add(new PlannedBlock(origin.add(x, y, zFront), roofSlab));
            // add a small vertical trim drop to emphasize the curve silhouette
            if ((dx & 1) == 0) {
                blocks.add(new PlannedBlock(origin.add(x, y - 1, zFront), trim));
            }
        }

        // center pendant (like a small ridge ornament)
        blocks.add(new PlannedBlock(origin.add(mid, yPeak - 1, zFront), trim));
    }
    
    private static void addFlyingEavesCorners(List<PlannedBlock> blocks, BlockPos o, int baseH,
                                              int ox, int oz, int ow, int od, BlockState body, BlockState slab) {
        for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) {
            var corner = o.add(sx < 0 ? ox : ox + ow - 1, baseH, sz < 0 ? oz : oz + od - 1);
            // A continuous stepped core joins each raised slab to the preceding course.
            for (int step = 0; step < 2; step++) {
                var joint = corner.add(sx * step, step + 1, sz * step);
                blocks.add(new PlannedBlock(joint, body));
                var xArm = joint.add(sx, 0, 0);
                var zArm = joint.add(0, 0, sz);
                blocks.add(new PlannedBlock(xArm, body));
                blocks.add(new PlannedBlock(zArm, body));
                blocks.add(new PlannedBlock(xArm.up(), slab));
                blocks.add(new PlannedBlock(zArm.up(), slab));
                blocks.add(new PlannedBlock(joint.add(sx, 0, sz), body));
            }
            blocks.add(new PlannedBlock(corner.add(2 * sx, 3, 2 * sz), slab));
        }
    }

    /**
     * 应用檐口轮廓配置
     */
    private static void applyEavesProfile(List<PlannedBlock> blocks,
                                          BlockPos origin,
                                          int width,
                                          int depth,
                                          int height,
                                          BuildingStyle style,
                                          String eavesProfile,
                                          BlockState trim,
                                          BlockState roof,
                                          BlockState roofSlab) {
        if (blocks == null || origin == null || eavesProfile == null) return;
        String ep = eavesProfile.trim().toLowerCase(java.util.Locale.ROOT);
        if (trim == null) trim = Blocks.STONE_BRICKS.getDefaultState();
        if (roof == null) roof = trim;
        if (roofSlab == null) roofSlab = trim;

        // battlement: simple crenels on the very top ring for defensive silhouettes
        if (ep.contains("battlement")) {
            int y = height + 1;
            for (int x = -1; x <= width; x++) {
                if ((x & 1) == 0) {
                    blocks.add(new PlannedBlock(origin.add(x, y, -1), trim));
                    blocks.add(new PlannedBlock(origin.add(x, y, depth), trim));
                }
            }
            for (int z = -1; z <= depth; z++) {
                if ((z & 1) == 0) {
                    blocks.add(new PlannedBlock(origin.add(-1, y, z), trim));
                    blocks.add(new PlannedBlock(origin.add(width, y, z), trim));
                }
            }
            return;
        }

        // neon strip: use trim material as a "light band" (cyberpunk often uses stained-glass trim)
        if (ep.contains("neon")) {
            for (int x = -1; x <= width; x++) {
                blocks.add(new PlannedBlock(origin.add(x, height, -1), trim));
                blocks.add(new PlannedBlock(origin.add(x, height, depth), trim));
            }
            for (int z = -1; z <= depth; z++) {
                blocks.add(new PlannedBlock(origin.add(-1, height, z), trim));
                blocks.add(new PlannedBlock(origin.add(width, height, z), trim));
            }
            return;
        }

        // organic vines: a soft edge band with leaves (best-effort, non-invasive)
        if (ep.contains("vine") || ep.contains("organic")) {
            int y = height - 1;
            BlockState leaf = Blocks.OAK_LEAVES.getDefaultState();
            for (int x = -1; x <= width; x++) {
                if ((x & 1) == 0) {
                    blocks.add(new PlannedBlock(origin.add(x, y, -2), leaf));
                    blocks.add(new PlannedBlock(origin.add(x, y, depth + 1), leaf));
                }
            }
            for (int z = -1; z <= depth; z++) {
                if ((z & 1) == 0) {
                    blocks.add(new PlannedBlock(origin.add(-2, y, z), leaf));
                    blocks.add(new PlannedBlock(origin.add(width + 1, y, z), leaf));
                }
            }
            return;
        }

        // flying eaves: add an extra slab ring one block further out for stronger silhouette
        if (ep.contains("flying")) {
            int y = height - 1;
            for (int x = -2; x <= width + 1; x++) {
                blocks.add(new PlannedBlock(origin.add(x, y, -2), roofSlab));
                blocks.add(new PlannedBlock(origin.add(x, y, depth + 1), roofSlab));
            }
            for (int z = -2; z <= depth + 1; z++) {
                blocks.add(new PlannedBlock(origin.add(-2, y, z), roofSlab));
                blocks.add(new PlannedBlock(origin.add(width + 1, y, z), roofSlab));
            }
        }
    }
    
    /**
     * 中式：简化斗拱/雀替（檐下 1 格）+ 彩画点缀
     */
    private static void addDougongAndPainting(List<PlannedBlock> blocks, BlockPos origin, int width,
                                               int depth, int height, BlockState trim, Set<BlockPos> supports) {
        for (var face : Direction.Type.HORIZONTAL) {
            boolean ns = face.getAxis() == Direction.Axis.Z;
            Direction axis = ns ? Direction.EAST : Direction.SOUTH;
            int span = ns ? width : depth;
            var start = origin.add(face == Direction.EAST ? width-1 : 0, height-2,
                    face == Direction.SOUTH ? depth-1 : 0);
            var paint = (ns ? Blocks.GREEN_TERRACOTTA : Blocks.BLUE_TERRACOTTA).getDefaultState();
            int last = 0;
            for (int i=0; i<span; i++) {
                var wall = start.offset(axis,i);
                // Standalone roof calls have no wall pass. Retain a symmetric fallback there.
                boolean support = i==0 || i==span-1 || (supports != null ? supports.contains(wall)
                        : Math.min(i,span-1-i)%4 == 0);
                if (!support) continue;
                blocks.add(new PlannedBlock(wall.offset(face),trim));
                // Paint only the middle of the clear bay, never the bracket itself.
                if (i-last >= 3) {
                    for (int mid=(last+i)/2; mid<=(last+i+1)/2; mid++)
                        blocks.add(new PlannedBlock(start.offset(axis,mid).offset(face),paint));
                }
                last = i;
            }
        }
    }
}
