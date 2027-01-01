package com.formacraft.server.generation.structure;

import com.formacraft.common.patch.ConnectedBlockStateResolver;

import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import com.formacraft.common.model.build.BuildingType;
import com.formacraft.common.model.build.Footprint;
import com.formacraft.common.style.profile.DetailPreferences;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.material.PaletteResolver;
import net.minecraft.block.BlockState;
import net.minecraft.util.BlockRotation;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ModernOfficeCampusGenerator（现代办公园区强原型，v1）
 *
 * 识别性目标：
 * - 多栋简洁盒子楼（委托 OfficeBlockGenerator）
 * - 共享 podium（底座平台）
 * - 连廊（skybridges）把楼连接起来
 *
 * 触发建议：extra.template = "modern_office_campus" / "office_park" / "campus"
 */
public class ModernOfficeCampusGenerator implements StructureGenerator {

    private static final FcaLog LOG = FcaLog.of("ModernOfficeCampusGenerator");

    @Override
    public GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        return generate(spec, origin, world, false);
    }

    /** In plan mode the origin is the minimum corner of the reserved envelope. */
    public GeneratedStructure generateForPlan(BuildingSpec spec, BlockPos corner, ServerWorld world) {
        return generate(spec, corner, world, true);
    }

    private static com.formacraft.common.typology.TypologyGenerationException invalid(String code, String reason) {
        return new com.formacraft.common.typology.TypologyGenerationException(
                "modern_office_campus", code, reason, List.of(reason));
    }

    private GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world, boolean plan) {
        List<PlannedBlock> blocks = new ArrayList<>();

        BuildingStyle style = (spec != null && spec.getStyle() != null) ? spec.getStyle() : BuildingStyle.MODERN;
        StyleProfile profile = (spec != null) ? StyleProfileRegistry.resolve(spec) : StyleProfileRegistry.forStyle(style);
        DetailPreferences details = profile != null ? profile.details() : null;

        String paletteId = getStringExtra(spec, "paletteId", null);
        if ((paletteId == null || paletteId.isBlank()) && details != null && details.paletteId != null && !details.paletteId.isBlank()) {
            paletteId = details.paletteId.trim();
        }
        String styleProfileId = getStringExtra(spec, "styleProfileId", null);
        if (styleProfileId == null || styleProfileId.isBlank()) styleProfileId = (profile != null ? profile.id() : null);

        Direction entrance = resolveEntranceFacing(spec);

        int blockW = clampOdd(getIntExtra(spec, "blockWidth", 13), 9, 31);
        int blockD = clampOdd(getIntExtra(spec, "blockDepth", 13), 9, 31);
        int blockH = clamp(getIntExtra(spec, "blockHeight", 26), 14, 80);
        int spacing = clamp(getIntExtra(spec, "spacing", 18), 12, 40);
        int towers = clamp(getIntExtra(spec, "count", getIntExtra(spec,"blockCount",4)), 2, 6);

        int podiumMargin = clamp(getIntExtra(spec, "podiumMargin", 6), 4, 14);
        int podiumY = clamp(getIntExtra(spec, "podiumY", 1), 0, 3);
        int bridgeY = clamp(getIntExtra(spec, "bridgeY", 9), 6, 18);
        boolean bridges = getBoolExtra(spec, "bridges", true);

        // Materials (palette-driven)
        BlockState podium = Blocks.SMOOTH_STONE.getDefaultState();
        BlockState podiumEdge = Blocks.SMOOTH_STONE_SLAB.getDefaultState();
        BlockState deck = Blocks.SMOOTH_STONE.getDefaultState();
        BlockState rail = Blocks.IRON_BARS.getDefaultState();

        if (paletteId != null && !paletteId.isBlank()) {
            podium = PaletteResolver.pick(world, paletteId, "FLOORING", origin, 0xC4A001L, podium);
            podiumEdge = PaletteResolver.pick(world, paletteId, "FLOOR_SLAB", origin, 0xC4A002L, podiumEdge);
            deck = PaletteResolver.pick(world, paletteId, "BRIDGE_DECK", origin, 0xC4A003L, deck);
            rail = PaletteResolver.pick(world, paletteId, "BRIDGE_RAIL", origin, 0xC4A004L, rail);
            rail = PaletteResolver.pick(world, paletteId, "DECOR_DETAIL", origin, 0xC4A005L, rail);
        }

        // Keep an open lane between adjacent facades, including odd center spacing.
        spacing = Math.max(spacing, Math.max(blockW, blockD) + 4);
        int low = -spacing / 2, high = low + spacing;
        List<BlockPos> anchors = List.of(new BlockPos(low,0,low), new BlockPos(high,0,low),
                new BlockPos(low,0,high), new BlockPos(high,0,high),
                new BlockPos(low-spacing,0,low), new BlockPos(high+spacing,0,low)).subList(0,towers);
        int topFloor = (blockH - 2) / 4 * 4;
        bridgeY = podiumY + clamp((bridgeY - podiumY + 2) / 4 * 4, 4, topFloor);

        // Compute podium bounds in local space
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos a : anchors) {
            int ax0 = a.getX() - blockW / 2;
            int az0 = a.getZ() - blockD / 2;
            int ax1 = ax0 + blockW - 1;
            int az1 = az0 + blockD - 1;
            minX = Math.min(minX, ax0);
            minZ = Math.min(minZ, az0);
            maxX = Math.max(maxX, ax1);
            maxZ = Math.max(maxZ, az1);
        }
        minX -= podiumMargin;
        minZ -= podiumMargin;
        maxX += podiumMargin;
        maxZ += podiumMargin;

        int pad = plan ? 1 : 6;
        int frontPad = plan ? podiumY + 1 : pad;
        int yMax = plan ? podiumY + blockH + (OfficeRoofService.enabled(spec) ? 4 : 2)
                : Math.max(bridgeY + 6, blockH + 12);
        if (plan) {
            var a = local(BlockPos.ORIGIN, entrance, minX - pad, 0, minZ - pad);
            var b = local(BlockPos.ORIGIN, entrance, maxX + pad, 0, maxZ + frontPad);
            int width = Math.abs(b.getX() - a.getX()) + 1;
            int depth = Math.abs(b.getZ() - a.getZ()) + 1;
            int w = spec.getFootprint().getWidth(), d = spec.getFootprint().getDepth();
            if (width > w || depth > d || yMax >= spec.getHeight()) {
                throw invalid("E_CAMPUS_SIZE", "办公园区至少需要 " + width + "×" + depth + "×" + (yMax + 1) + " 格（宽×深×高）");
            }
            origin = origin.add((w - width) / 2 - Math.min(a.getX(), b.getX()), 0,
                    (d - depth) / 2 - Math.min(a.getZ(), b.getZ()));
        }
        for (int x = minX - pad; x <= maxX + pad; x++) {
            for (int z = minZ - pad; z <= maxZ + frontPad; z++) {
                for (int y = 0; y <= yMax; y++) {
                    blocks.add(new PlannedBlock(local(origin, entrance, x, y, z), Blocks.AIR.getDefaultState()));
                }
            }
        }

        // Support the raised podium down to grade.
        fillRect(blocks, origin, entrance, minX, 0, minZ, maxX, podiumY, maxZ, podium);
        ringRect(blocks, origin, entrance, minX - 1, podiumY, minZ - 1, maxX + 1, podiumY, maxZ + 1, podiumEdge);

        // Spawn office blocks (delegate)
        var service = new OfficeRoofService.Report();
        OfficeBlockGenerator office = new OfficeBlockGenerator();
        boolean swap = entrance.getAxis() == Direction.Axis.X;
        var stair = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH);
        for (BlockPos a : anchors) {
            int x = a.getX(), z = a.getZ();
            // OfficeBlockGenerator uses a centered world-space footprint.
            var center = local(origin, entrance, x, podiumY, z);
            var b = makeOfficeBlockSpec(swap ? blockD : blockW, swap ? blockW : blockD,
                    blockH, paletteId, styleProfileId, entrance);
            if (spec != null) b.setStyleOptions(spec.getStyleOptions());
            if (spec != null && spec.getFeatures() != null) {
                var features = new com.formacraft.common.model.build.Features();
                features.setHasWindows(spec.getFeatures().hasWindows());
                features.setHasStairs(spec.getFeatures().hasStairs());
                b.setFeatures(features);
            }
            if (OfficeRoofService.enabled(spec)) b.getExtra().put("roofService",true);
            blocks.addAll(office.generate(b, center, world, service).getBlocks());
            // Open lobby on the podium.
            int front = z + blockD / 2;
            fillRect(blocks,origin,entrance,x,podiumY+1,front,x,podiumY+2,front,Blocks.AIR.getDefaultState());
        }
        if (plan && service.requested != service.placed) {
            throw invalid("E_CAMPUS_ROOF_ACCESS", "办公园区检修区未全部生成" + service.summary());
        }
        // Approach from grade to the south edge of the shared podium.
        int approach = anchors.get(0).getX();
        for(int run=1;run<=podiumY+1;run++) {
            int y=podiumY+1-run;
            fillRect(blocks,origin,entrance,approach-1,0,maxZ+run,approach+1,Math.max(0,y-1),maxZ+run,podium);
            if(y>0) fillRect(blocks,origin,entrance,approach-1,y,maxZ+run,approach+1,y,maxZ+run,stair);
        }
        if (bridges) {
            for (int[] link : new int[][]{{0,1},{0,2},{2,3},{4,0},{1,5}}) {
                if (Math.max(link[0],link[1]) >= towers) continue;
                var a=anchors.get(link[0]);
                var b=anchors.get(link[1]);
                boolean across=a.getX()!=b.getX();
                int radius=(across?blockW:blockD)/2;
                Direction axis=across?Direction.EAST:Direction.SOUTH;
                var sideRail = ConnectedBlockStateResolver.straightRun(rail, across);
                for(int k=radius;k<=spacing-radius;k++) {
                    var p=a.offset(axis,k);
                    boolean portal=k==radius || k==spacing-radius;
                    put(blocks,origin,entrance,p.getX(),bridgeY,p.getZ(),deck);
                    fillRect(blocks,origin,entrance,p.getX(),bridgeY+1,p.getZ(),
                            p.getX(),bridgeY+2,p.getZ(),Blocks.AIR.getDefaultState());
                    if(portal) continue;
                    for(int sign:new int[]{-1,1}) {
                        var edge=p.offset(axis.rotateYClockwise(),sign);
                        put(blocks,origin,entrance,edge.getX(),bridgeY,edge.getZ(),deck);
                        put(blocks,origin,entrance,edge.getX(),bridgeY+1,edge.getZ(),sideRail);
                    }
                }
            }
        }

        String desc = "Modern Office Campus v1 · " + towers + " 栋 · 中心距 " + spacing
                + (bridges ? " · 连桥标高 " + bridgeY : " · 无连桥");
        return new GeneratedStructure(null, origin, desc + service.summary(), blocks);
    }

    private static BuildingSpec makeOfficeBlockSpec(int w, int d, int h, String paletteId, String styleProfileId, Direction entranceFacing) {
        BuildingSpec s = new BuildingSpec();
        // BuildingType has no OFFICE in v1; keep CUSTOM while routing via template=office_block.
        s.setType(BuildingType.CUSTOM);
        s.setStyle(BuildingStyle.MODERN);
        s.setFootprint(new Footprint(w, d));
        s.setHeight(h);
        s.setFloors(Math.max(3, h / 6));
        Map<String, Object> extra = new HashMap<>();
        extra.put("template", "office_block");
        if (paletteId != null && !paletteId.isBlank()) extra.put("paletteId", paletteId);
        if (styleProfileId != null && !styleProfileId.isBlank()) extra.put("styleProfileId", styleProfileId);
        extra.put("layout", Map.of(
                "entranceFacing", entranceFacing.asString(),
                "symmetry", "MIRROR",
                "plan", "none",
                "courtyard", false
        ));
        s.setExtra(extra);
        return s;
    }

    private static void fillRect(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                 int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) put(blocks, origin, entrance, x, y, z, s);
    }

    private static void ringRect(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                 int x0, int y, int z0, int x1, int y1, int z1, BlockState s) {
        int yy = y;
        for (int x = x0; x <= x1; x++) { put(blocks, origin, entrance, x, yy, z0, s); put(blocks, origin, entrance, x, yy, z1, s); }
        for (int z = z0; z <= z1; z++) { put(blocks, origin, entrance, x0, yy, z, s); put(blocks, origin, entrance, x1, yy, z, s); }
    }

    private static void put(List<PlannedBlock> blocks, BlockPos origin, Direction entrance, int x, int y, int z, BlockState s) {
        if (s == null) return;
        blocks.add(new PlannedBlock(local(origin, entrance, x, y, z), rotateState(s, entrance)));
    }

    private static BlockPos local(BlockPos origin, Direction entrance, int x, int y, int z) {
        BlockPos p = origin.add(x, y, z);
        return rotatePos(p, origin, entrance);
    }

    private static BlockPos rotatePos(BlockPos p, BlockPos base, Direction entrance) {
        if (entrance == null || entrance == Direction.SOUTH) return p;
        int dx = p.getX() - base.getX();
        int dy = p.getY() - base.getY();
        int dz = p.getZ() - base.getZ();
        return switch (entrance) {
            case NORTH -> base.add(-dx, dy, -dz);
            case EAST -> base.add(dz, dy, -dx);
            case WEST -> base.add(-dz, dy, dx);
            default -> p;
        };
    }

    private static BlockState rotateState(BlockState state, Direction entrance) {
        if (entrance == null || entrance == Direction.SOUTH) return state;
        return state.rotate(switch (entrance) {
            case NORTH -> BlockRotation.CLOCKWISE_180;
            case EAST -> BlockRotation.COUNTERCLOCKWISE_90;
            case WEST -> BlockRotation.CLOCKWISE_90;
            default -> BlockRotation.NONE;
        });
    }

    private static String getStringExtra(BuildingSpec spec, String key, String def) {
        if (spec == null || spec.getExtra() == null || key == null) return def;
        Object v = spec.getExtra().get(key);
        if (v == null) return def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private static int getIntExtra(BuildingSpec spec, String key, int def) {
        return StructureSpecParsers.extraInt(spec, key, def);
    }

    private static boolean getBoolExtra(BuildingSpec spec, String key, boolean def) {
        if (spec == null || spec.getExtra() == null || key == null) return def;
        Object v = spec.getExtra().get(key);
        if (v == null) return def;
        if (v instanceof Boolean b) return b;
        String s = String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty()) return def;
        return s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on");
    }

    private static Direction resolveEntranceFacing(BuildingSpec spec) {
        if (spec == null || spec.getExtra() == null) return Direction.SOUTH;
        try {
            Object layoutObj = spec.getExtra().get("layout");
            if (layoutObj instanceof Map<?, ?> m) {
                Object ef = m.get("entranceFacing");
                if (ef != null) {
                    String s = String.valueOf(ef).trim().toUpperCase(java.util.Locale.ROOT);
                    return switch (s) {
                        case "N", "NORTH", "北", "朝北" -> Direction.NORTH;
                        case "S", "SOUTH", "南", "朝南" -> Direction.SOUTH;
                        case "E", "EAST", "东", "朝东" -> Direction.EAST;
                        case "W", "WEST", "西", "朝西" -> Direction.WEST;
                        default -> Direction.SOUTH;
                    };
                }
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        return Direction.SOUTH;
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    private static int clampOdd(int v, int min, int max) {
        int x = clamp(v, min, max);
        return (x % 2 == 0) ? (x + 1 <= max ? x + 1 : x - 1) : x;
    }
}


