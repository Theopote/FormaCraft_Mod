package com.formacraft.server.generation.structure;

import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.BuildingStyle;
import com.formacraft.common.style.profile.DetailPreferences;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.material.PaletteResolver;
import com.formacraft.common.patch.ConnectedBlockStateResolver;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import java.util.HashMap;
import java.util.Set;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ModernBauhausRowhouseGenerator（包豪斯/联排盒子强原型，v1）
 *
 * 识别性目标：
 * - 平屋顶 + 女儿墙（parapet）
 * - 盒子体块（联排共享侧墙）
 * - “ribbon windows” 水平带状窗
 * - 内透光（sea lantern / INTERNAL_LIGHT）
 *
 * 触发建议：extra.template = "bauhaus_rowhouse" / "bauhaus" / "rowhouse" / "townhouse" / "terrace"
 */
public class ModernBauhausRowhouseGenerator implements StructureGenerator {

    private static final FcaLog LOG = FcaLog.of("ModernBauhausRowhouseGenerator");

    @Override
    public GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        return generate(spec, origin, world, false);
    }

    public GeneratedStructure generateForPlan(BuildingSpec spec, BlockPos corner, ServerWorld world) {
        return generate(spec, corner, world, true);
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

        Direction entrance = resolveEntranceFacing(spec);

        Row first = readRow(spec, plan);
        int depth = first.depth;
        int floorH = first.floorH;
        int setback = getIntExtra(spec, "frontSetback", 4);
        int rear = getIntExtra(spec, "rearYardDepth", 0);
        if (setback < 4 || setback > 16 || (rear != 0 && (rear < 7 || rear > 16))) {
            throw layoutError("前退距应为 4 至 16 格，后院深度为 0 或 7 至 16 格");
        }
        int rows = getIntExtra(spec, "rowCount", 1);
        int promenade = getIntExtra(spec, "promenadeWidth", 7);
        if (rows < 1 || rows > 2 || (rows == 2 && (promenade < 5 || promenade > 15 || promenade % 2 == 0))) {
            throw layoutError("联排住宅支持一排或相向双排，步行街总宽需为 5 至 15 的奇数");
        }
        boolean paired = rows == 2;
        Row second = first;
        if (spec != null && spec.getExtra() != null && spec.getExtra().containsKey("secondRow")) {
            if (!paired) throw layoutError("secondRow 仅适用于 rowCount=2");
            second = independentRow(spec.getExtra().get("secondRow"), first);
        }
        int maxFloors = Math.max(first.maxFloors, second.maxFloors);
        int height = maxFloors * floorH;
        int totalW = Math.max(first.width(), second.width());
        int rowLength = rear + depth + setback;
        int siteLength = paired ? 2 * rowLength + promenade : rowLength;
        int x0All = 0;
        int x1All = totalW - 1;

        int leftExit = 0, rightExit = 0;
        if (plan) {
            // Rotate both corners: the garden extends behind the local building origin.
            var start = local(BlockPos.ORIGIN, entrance, x0All, 0, -rear);
            var end = local(BlockPos.ORIGIN, entrance, x1All, 0, siteLength - rear - 1);
            int w = Math.abs(end.getX() - start.getX()) + 1;
            int d = Math.abs(end.getZ() - start.getZ()) + 1;
            int siteW = spec.getFootprint().getWidth(), siteD = spec.getFootprint().getDepth();
            if (w > siteW || d > siteD || height + 6 > spec.getHeight()) {
                String reason = "联排住宅含院落、步道和女儿墙至少需要 " + w + "×" + d + "×" + (height + 6) + " 格";
                throw new com.formacraft.common.typology.TypologyGenerationException(
                        "modern_bauhaus_rowhouse", "E_ROWHOUSE_SIZE", reason, List.of(reason));
            }
            if (paired) {
                var side = entrance.rotateYCounterclockwise();
                int surplus = (side.getAxis() == Direction.Axis.X ? siteW : siteD) - totalW;
                // Bound additional writes from an oversized component (9 per extension cell).
                if (surplus > 128) throw layoutError("双排住宅步行街两端延伸合计最多 128 格");
                leftExit = side.getDirection() == Direction.AxisDirection.POSITIVE ? surplus / 2 : surplus - surplus / 2;
                rightExit = surplus - leftExit;
            }
            origin = origin.add((siteW - w) / 2 - Math.min(start.getX(), end.getX()), 0,
                    (siteD - d) / 2 - Math.min(start.getZ(), end.getZ()));
        }

        int firstOffset = (totalW - first.width()) / 2;
        first.emit(blocks, local(origin, entrance, firstOffset, 0, 0), entrance, world, paletteId,
                plan || paired, setback, rear);
        if (paired) {
            int streetStart = depth + setback;
            int secondEnd = (totalW - second.width()) / 2 + second.width() - 1;
            var opposite = local(origin, entrance, secondEnd, 0, 2 * streetStart + promenade - 1);
            second.emit(blocks, opposite, entrance.getOpposite(), world, paletteId, true, setback, rear);
            var nearEntries = first.entries(totalW, firstOffset, 1);
            var farEntries = second.entries(totalW, secondEnd, -1);
            promenade(blocks, origin, entrance, nearEntries, farEntries, streetStart, promenade, leftExit, rightExit);
        }
        int homes = first.units + (paired ? second.units : 0);
        boolean straight = floorH >= 4 && depth >= floorH + 4;
        String desc = "Modern Bauhaus Rowhouse v1 · " + (paired ? "相向双排 · " : "")
                + homes + " 户 / 最高 " + maxFloors + " 层"
                + (maxFloors == 1 ? "" : straight ? " · 户内直跑楼梯" : " · 紧凑户型爬梯");
        return new GeneratedStructure(null, origin, desc,
                first.furnished || second.furnished ? ConnectedBlockStateResolver.apply(blocks) : blocks);
    }

    private static final Set<String> ROW_KEYS = Set.of("units", "unitWidth", "unitWidths", "floors",
            "floorsByUnit", "bedrooms", "bedroomsByUnit");

    private static Row independentRow(Object raw, Row first) {
        if (!(raw instanceof Map<?, ?> values) || values.isEmpty()) {
            throw layoutError("secondRow 需要非空户型参数对象");
        }
        Map<String,Object> params = new HashMap<>();
        for (var entry : values.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if (!ROW_KEYS.contains(key)) throw layoutError("secondRow 不支持参数 " + key);
            params.put(key, entry.getValue());
        }
        requireInteger(params, "units", first.units, 2, 12, false);
        requireInteger(params, "unitWidth", first.furnished ? 9 : 7, 5, 15, true);
        requireInteger(params, "floors", 2, 1, 4, false);
        if (params.containsKey("bedrooms")) requireInteger(params, "bedrooms", 1, 1, 6, false);
        params.put("depth", first.depth);
        params.put("floorHeight", first.floorH);
        params.put("interiorLayout", first.furnished ? "family" : "empty");
        params.put("endWindows", first.endWindows);
        params.put("frontGarden", first.frontGarden);
        var spec = new BuildingSpec();
        spec.setExtra(params);
        return readRow(spec, true);
    }

    private static void requireInteger(Map<String,Object> params, String key, int fallback,
                                       int min, int max, boolean odd) {
        Object raw = params.getOrDefault(key, fallback);
        if (!(raw instanceof Number n) || n.doubleValue() != n.intValue()
                || n.intValue() < min || n.intValue() > max || (odd && n.intValue() % 2 == 0)) {
            throw layoutError("secondRow." + key + " 需要 " + min + " 至 " + max + (odd ? " 的奇数" : " 的整数"));
        }
        params.put(key, n.intValue());
    }

    private static Row readRow(BuildingSpec spec, boolean plan) {
        int units = clamp(getIntExtra(spec, "units", 5), 2, 12);
        int defaultWidth = clampOdd(getIntExtra(spec, "unitWidth", 7), 5, 15);
        int depth = clampOdd(getIntExtra(spec, "depth", 9), 7, 19);
        int defaultFloors = clamp(getIntExtra(spec, "floors", 2), 1, 4);
        int floorH = clamp(getIntExtra(spec, "floorHeight", 4), 3, 6);
        var extra = spec == null ? null : spec.getExtra();
        int[] widths = unitValues(extra, "unitWidths", units, defaultWidth, 5, 15, true);
        int[] levels = unitValues(extra, "floorsByUnit", units, defaultFloors, 1, 4, false);
        int[] starts = new int[units + 1];
        int maxFloors = 0;
        boolean family = "family".equalsIgnoreCase(getStringExtra(spec, "interiorLayout", "empty"));
        boolean furnished = family && depth >= 9;
        for (int i = 0; i < units; i++) {
            starts[i + 1] = starts[i] + widths[i];
            maxFloors = Math.max(maxFloors, levels[i]);
            furnished &= widths[i] >= 9;
        }
        if (plan && family && !furnished) throw layoutError("家庭布局每户至少需要 9×9 格楼体");
        if (plan && !family && !"empty".equalsIgnoreCase(getStringExtra(spec, "interiorLayout", "empty"))) {
            throw layoutError("联排住宅 interiorLayout 仅支持 empty 或 family");
        }
        boolean endWindows = StructureSpecParsers.extraBool(spec, "endWindows", false);
        boolean frontGarden = StructureSpecParsers.extraBool(spec, "frontGarden", false);
        if (plan && endWindows && !furnished) throw layoutError("端户侧窗需要 family 户型");
        boolean individual = extra != null && extra.containsKey("bedroomsByUnit");
        boolean common = extra != null && extra.containsKey("bedrooms");
        if (individual && (!furnished || common)) throw layoutError("bedroomsByUnit 需要 family 户型且不能同时指定 bedrooms");
        int[] splitByUnit = unitValues(extra, "bedroomsByUnit", units, 0, 1, 6, false);
        for (int i = 0; i < units; i++) {
            int minimum = Math.max(1, levels[i] - 1);
            int capacity = levels[i] > 1 && depth >= 11 ? 2 * minimum : minimum;
            int bedrooms = individual ? splitByUnit[i] : getIntExtra(spec, "bedrooms", minimum);
            if ((individual || (plan && common)) && (!furnished || bedrooms < minimum || bedrooms > capacity)) {
                throw layoutError("第 " + (i + 1) + " 户需使用 family 布局，卧室数为 " + minimum + " 至 " + capacity);
            }
            splitByUnit[i] = clamp(bedrooms, minimum, capacity) - minimum;
        }
        return new Row(units, depth, floorH, widths, levels, starts, maxFloors, splitByUnit,
                furnished, endWindows, frontGarden);
    }

    private record Row(int units, int depth, int floorH, int[] widths, int[] levels, int[] starts,
                       int maxFloors, int[] splitByUnit, boolean furnished, boolean endWindows, boolean frontGarden) {
        int width() { return starts[units]; }

        boolean[] entries(int span, int offset, int direction) {
            boolean[] lanes = new boolean[span];
            for (int i = 0; i < units; i++) {
                int center = offset + direction * (starts[i] + widths[i] / 2);
                lanes[center] = lanes[center - direction] = true;
            }
            return lanes;
        }

        void emit(List<PlannedBlock> blocks, BlockPos origin, Direction entrance, ServerWorld world,
                  String paletteId, boolean bounded, int setback, int rear) {
            int height = maxFloors * floorH;
            int x0All = 0, x1All = width() - 1, z0 = 0, z1 = depth - 1;
            // Materials (palette-driven)
            BlockState foundation = Blocks.SMOOTH_STONE.getDefaultState();
            BlockState wall = Blocks.WHITE_CONCRETE.getDefaultState();
            BlockState frame = Blocks.WHITE_CONCRETE.getDefaultState();
            BlockState glass = Blocks.LIGHT_BLUE_STAINED_GLASS_PANE.getDefaultState();
            BlockState floor = Blocks.SMOOTH_STONE.getDefaultState();
            BlockState roof = Blocks.SMOOTH_STONE_SLAB.getDefaultState();
            BlockState internal = Blocks.SEA_LANTERN.getDefaultState();

            if (paletteId != null && !paletteId.isBlank()) {
                foundation = PaletteResolver.pick(world, paletteId, "WALL_FOUNDATION", origin, 0xBA001L, foundation);
                wall = PaletteResolver.pick(world, paletteId, "WALL_BASE", origin, 0xBA002L, wall);
                frame = PaletteResolver.pick(world, paletteId, "FRAME", origin, 0xBA003L, frame);
                glass = PaletteResolver.pick(world, paletteId, "WINDOW", origin, 0xBA004L, glass);
                // Modern ribbon windows read better with a curtain-ish pane sometimes.
                glass = PaletteResolver.pick(world, paletteId, "FACADE_CURTAIN", origin, 0xBA005L, glass);
                floor = PaletteResolver.pick(world, paletteId, "FLOORING", origin, 0xBA006L, floor);
                roof = PaletteResolver.pick(world, paletteId, "FLOOR_SLAB", origin, 0xBA007L, roof);
                internal = PaletteResolver.pick(world, paletteId, "INTERNAL_LIGHT", origin, 0xBA008L, internal);
                internal = PaletteResolver.pick(world, paletteId, "LIGHTING", origin, 0xBA009L, internal);
            }

            // clear (best-effort)

            int pad = bounded ? 0 : 4;
            int unit = 0;
            for (int x = x0All - pad; x <= x1All + pad; x++) {
                if (unit + 1 < units && x == starts[unit + 1]) unit++;
                int clearTop = bounded ? levels[unit] * floorH + 5 : height + 10;
                for (int z = z0 - pad; z <= z1 + pad; z++) {
                    for (int y = 0; y <= clearTop; y++) {
                        blocks.add(new PlannedBlock(local(origin, entrance, x, y, z), Blocks.AIR.getDefaultState()));
                    }
                }
            }

            // foundation + ground slab
            fillRect(blocks, origin, entrance, x0All, 0, z0, x1All, 1, z1, foundation);
            fillRect(blocks, origin, entrance, x0All, 2, z0, x1All, 2, z1, floor);

            int y0 = 3;
            if (!net.minecraft.block.Block.isShapeFullCube(internal.getCollisionShape(
                    net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN)))
                internal = Blocks.SEA_LANTERN.getDefaultState();
            int doorH = Math.min(4, floorH - 1);
            var stair = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH);
            boolean straight = floorH >= 4 && depth >= floorH + 4;
            for (int i = 0; i < units; i++) {
                int ux0 = starts[i], ux1 = starts[i + 1] - 1;
                int unitW = widths[i], floors = levels[i];
                int mx = ux0 + unitW / 2;
                int y1 = y0 + floors * floorH;
                // The next home's first column owns the shared wall.
                int insideEnd = i == units - 1 ? ux1 - 1 : ux1;
                fillRect(blocks, origin, entrance, ux0, y0, z0, ux1, y1, z0, wall);
                fillRect(blocks, origin, entrance, ux0, y0, z1, ux1, y1, z1, wall);
                for (int x = ux0; x <= ux1; x++) {
                    if (x % 4 != 0) continue;
                    fillRect(blocks, origin, entrance, x, y0, z0, x, y1, z0, frame);
                    fillRect(blocks, origin, entrance, x, y0, z1, x, y1, z1, frame);
                }
                fillRect(blocks, origin, entrance, ux0, y0, z0, ux0, y1, z1, wall);
                if (i == units - 1) fillRect(blocks, origin, entrance, ux1, y0, z0, ux1, y1, z1, wall);
                for (int f = 0; f < floors; f++) {
                    int fy = y0 + f * floorH;
                    fillRect(blocks, origin, entrance, ux0 + 1, fy, 1, insideEnd, fy, z1 - 1, floor);
                    if (f > 0) put(blocks, origin, entrance, mx, fy, depth / 2, internal);
                    if (!furnished) {
                        fillRect(blocks, origin, entrance, ux0 + 1, fy + 2, z0, insideEnd, fy + 2, z0, glass);
                        fillRect(blocks, origin, entrance, ux0 + 1, fy + 2, z1, insideEnd, fy + 2, z1, glass);
                    }
                }
                for (int dy = 1; dy <= doorH; dy++) {
                    put(blocks, origin, entrance, mx, y0 + dy, z1, Blocks.AIR.getDefaultState());
                    put(blocks, origin, entrance, mx - 1, y0 + dy, z1, Blocks.AIR.getDefaultState());
                }
                put(blocks, origin, entrance, mx, y1, depth / 2, internal);

                // Two lanes descend to grade inside the existing four-block front apron.
                for (int run = 1; run <= y0 + 1; run++) {
                    int level = y0 + 1 - run;
                    if (bounded) {
                        fillRect(blocks, origin, entrance, mx - 1, level + 1, z1 + run,
                                mx, level + 3, z1 + run, Blocks.AIR.getDefaultState());
                    }
                    fillRect(blocks, origin, entrance, mx - 1, 0, z1 + run, mx, Math.max(0, level - 1), z1 + run, foundation);
                    if (level > 0)
                        fillRect(blocks, origin, entrance, mx - 1, level, z1 + run, mx, level, z1 + run, stair);
                }

                int sx = mx + 1;
                if (straight) {
                    for (int f = 1; f < floors; f++) {
                        int upper = y0 + f * floorH;
                        // The top stair replaces the slab. Cut only where the slope meets it.
                        fillRect(blocks, origin, entrance, sx, upper, 3, sx, upper, 5, Blocks.AIR.getDefaultState());
                        for (int step = 0; step < floorH; step++)
                            put(blocks, origin, entrance, sx, upper - step, 2 + step, stair);
                    }
                } else if (floors > 1) {
                    int top = y0 + (floors - 1) * floorH;
                    var ladder = Blocks.LADDER.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.SOUTH);
                    // A dedicated backing keeps the ladder off the ribbon glazing.
                    fillRect(blocks, origin, entrance, sx, y0 + 1, 1, sx, top, 1, Blocks.SMOOTH_QUARTZ.getDefaultState());
                    fillRect(blocks, origin, entrance, sx, y0 + 1, 2, sx, top, 2, ladder);
                }
                if (furnished) {
                    furnishHome(blocks, origin, entrance, ux0, mx, z1, y0, floors, floorH, splitByUnit[i], straight, glass);
                    if (endWindows && (i == 0 || i == units - 1)) {
                        sideWindows(blocks, origin, entrance, i == 0 ? x0All : x1All, i == 0,
                                z1, y0, floors, floorH, glass);
                    }
                }
                if (rear > 0) rearYard(blocks, origin, entrance, ux0, ux1, mx, rear, i == units - 1);
                if (frontGarden) garden(blocks, origin, entrance, ux0, unitW, z1, setback, i == units - 1);
                if (setback > 4) {
                    fillRect(blocks, origin, entrance, mx - 1, 0, z1 + 5, mx, 0, z1 + setback, foundation);
                    fillRect(blocks, origin, entrance, mx - 1, 1, z1 + 5, mx, 2, z1 + setback, Blocks.AIR.getDefaultState());
                }
                int canopyDepth = furnished && depth >= 13 ? 2 : 1;
                int canopyY = y0 + doorH + 1;
                fillRect(blocks, origin, entrance, mx - 1, canopyY, z1 + 1, mx, canopyY, z1 + canopyDepth, roof);
                int roofY = y1 + 1;
                fillRect(blocks, origin, entrance, ux0, roofY, z0, ux1, roofY, z1, roof);
                fillRect(blocks, origin, entrance, ux0, roofY + 1, z0, ux1, roofY + 1, z0, frame);
                fillRect(blocks, origin, entrance, ux0, roofY + 1, z1, ux1, roofY + 1, z1, frame);
                if (i == units - 1) fillRect(blocks, origin, entrance, ux1, roofY + 1, z0, ux1, roofY + 1, z1, frame);
                if (i == 0 || levels[i - 1] != floors) {
                    int high = i == 0 ? y1 : y0 + Math.max(floors, levels[i - 1]) * floorH;
                    if (high > y1) {
                        fillRect(blocks, origin, entrance, ux0, y1 + 1, z0, ux0, high, z1, wall);
                        fillRect(blocks, origin, entrance, ux0, high + 1, z0, ux0, high + 1, z1, roof);
                    }
                    fillRect(blocks, origin, entrance, ux0, high + 2, z0, ux0, high + 2, z1, frame);
                }
            }

        }
    }

    private static void promenade(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                   boolean[] nearEntries, boolean[] farEntries,
                                   int startZ, int width, int leftExit, int rightExit) {
        int span = nearEntries.length;
        var path = Blocks.SMOOTH_STONE.getDefaultState();
        var verge = Blocks.GRASS_BLOCK.getDefaultState();
        int mid = width / 2;
        for (int x = -leftExit; x < span + rightExit; x++) {
            boolean extension = x < 0 || x >= span;
            int first = extension ? mid - 1 : 0;
            int last = extension ? mid + 1 : width - 1;
            for (int t = first; t <= last; t++) {
                boolean paved = extension || Math.abs(t - mid) <= 1 || (t < mid ? nearEntries[x] : farEntries[x]);
                int z = startZ + t;
                put(blocks, origin, front, x, 0, z, paved ? path : verge);
                fillRect(blocks, origin, front, x, 1, z, x, 2, z, Blocks.AIR.getDefaultState());
            }
        }
    }

    private static com.formacraft.common.typology.TypologyGenerationException layoutError(String reason) {
        return new com.formacraft.common.typology.TypologyGenerationException(
                "modern_bauhaus_rowhouse", "E_ROWHOUSE_LAYOUT", reason, List.of(reason));
    }

    private static void sideWindows(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                    int x, boolean kitchenSide, int facade, int base,
                                    int floors, int floorH, BlockState glass) {
        for (int level = 0; level < floors; level++) {
            int y = base + level * floorH + 2;
            int divider = roomDivider(level, facade);
            // Keep the washroom blind and leave the bedroom headboard and partition solid.
            if (level > 0 || !kitchenSide) {
                fillRect(blocks, origin, front, x, y, 3, x, y, divider - 1, glass);
            }
            fillRect(blocks, origin, front, x, y, divider + 1, x, y, facade - 3, glass);
        }
    }

    private static int roomDivider(int level, int facade) {
        return level == 0 ? Math.min(6, 2 + facade / 4) : facade / 2;
    }

    private static void rearYard(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                 int left, int right, int center, int depth, boolean lastUnit) {
        var paving = Blocks.SMOOTH_STONE.getDefaultState();
        var wall = Blocks.WHITE_CONCRETE.getDefaultState();
        var lawn = Blocks.GRASS_BLOCK.getDefaultState();
        var air = Blocks.AIR.getDefaultState();
        var stair = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.SOUTH);
        // The building floor is three blocks above grade. Keep a full landing at the door.
        roomDoor(blocks, origin, front, center, 4, 0,
                Blocks.OAK_DOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH));
        for (int x = left; x <= right; x++) {
            boolean boundary = x == left || (lastUnit && x == right);
            for (int run = 1; run <= depth; run++) {
                if (boundary || run == depth) {
                    fillRect(blocks, origin, front, x, 0, -run, x, 2, -run, wall);
                } else if (x == center) {
                    int level = Math.max(0, Math.min(3, 5 - run));
                    fillRect(blocks, origin, front, x, 0, -run, x, Math.max(0, level - 1), -run, paving);
                    if (level > 0) put(blocks, origin, front, x, level, -run, run == 1 ? paving : stair);
                    fillRect(blocks, origin, front, x, level + 1, -run, x, level + 3, -run, air);
                } else {
                    put(blocks, origin, front, x, 0, -run, lawn);
                    fillRect(blocks, origin, front, x, 1, -run, x, 2, -run, air);
                }
            }
        }
    }

    private static void garden(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                               int left, int width, int facade, int setback, boolean lastUnit) {
        int center = left + width / 2;
        var hedge = Blocks.AZALEA_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
        var lawn = Blocks.GRASS_BLOCK.getDefaultState();
        // The two stair lanes continue straight to the street. Keep the boundary at grade.
        for (int x = left; x < left + width; x++) {
            if (x == center - 1 || x == center) continue;
            boolean boundary = x == left || (lastUnit && x == left + width - 1);
            for (int run = 1; run <= setback; run++) {
                boolean border = run == setback - 1 || (run < setback - 1 && boundary);
                var surface = run == setback ? Blocks.SMOOTH_STONE.getDefaultState()
                        : border ? Blocks.DIRT.getDefaultState() : lawn;
                put(blocks, origin, front, x, 0, facade + run, surface);
                if (border) put(blocks, origin, front, x, 1, facade + run, hedge);
            }
        }
    }

    // Keep the center aisle and the adjacent stair/ladder lane free on every floor.
    private static void furnishHome(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                    int left, int center, int facade, int base, int floors, int floorH, int splitLevels,
                                    boolean straight, BlockState glass) {
        int wall = center - 1;
        var partition = Blocks.WHITE_CONCRETE.getDefaultState();
        var door = Blocks.BIRCH_DOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.WEST);
        for (int level = 0; level < floors; level++) {
            int y = base + level * floorH + 1;
            int top = y + floorH - 2;
            boolean split = level > 0 && level <= splitLevels;
            int divider = roomDivider(level, facade);
            int rearDoor = divider / 2;
            boolean ladderBacking = !straight && level < floors - 1;
            familyWindows(blocks, origin, front, left, center, facade, y + 1, floorH >= 4,
                    level == 0, split, ladderBacking, glass);
            fillRect(blocks, origin, front, wall, y, 1, wall, top, split ? facade - 1 : divider, partition);
            fillRect(blocks, origin, front, left + 1, y, divider, wall - 1, top, divider, partition);
            roomDoor(blocks, origin, front, wall, y, rearDoor, door);
            if (split) {
                roomDoor(blocks, origin, front, wall, y, facade - rearDoor, door);
                bed(blocks, origin, front, left + 1, y, facade - 1, Direction.SOUTH);
            }
            if (level == 0) {
                put(blocks, origin, front, left + 1, y, 1, Blocks.CAULDRON.getDefaultState());
                put(blocks, origin, front, left + 1, y, divider - 1, Blocks.QUARTZ_STAIRS.getDefaultState()
                        .with(Properties.HORIZONTAL_FACING, Direction.SOUTH));
                put(blocks, origin, front, left + 1, y, divider + 1, Blocks.FURNACE.getDefaultState()
                        .with(Properties.HORIZONTAL_FACING, Direction.EAST));
                put(blocks, origin, front, left + 1, y, divider + 2, Blocks.CRAFTING_TABLE.getDefaultState());
                int halfWidth = center - left;
                int sofa = center + 2 + (halfWidth - 4) / 2;
                fillRect(blocks, origin, front, sofa, y, facade - 1, sofa + 1, y, facade - 1,
                        Blocks.OAK_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.SOUTH));
                // Leave a through lane beside the stair and a gap in front of the sofa.
                if (halfWidth >= 5 && facade >= 12) {
                    int table = center + 3, z = facade - 5;
                    put(blocks, origin, front, table, y, z, Blocks.OAK_PLANKS.getDefaultState());
                    put(blocks, origin, front, table, y, z - 1, Blocks.OAK_STAIRS.getDefaultState()
                            .with(Properties.HORIZONTAL_FACING, Direction.NORTH));
                    put(blocks, origin, front, table, y, z + 1, Blocks.OAK_STAIRS.getDefaultState()
                            .with(Properties.HORIZONTAL_FACING, Direction.SOUTH));
                }
            }
            if (level > 0 || floors == 1) {
                int x = level > 0 ? left + 1 : center + 2;
                bed(blocks, origin, front, x, y, 1, Direction.NORTH);
            }
        }
    }

    private static void familyWindows(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                      int left, int center, int facade, int sill, boolean tall,
                                      boolean ground, boolean split, boolean ladderBacking, BlockState glass) {
        int right = center + (center - left) - 1;
        // Leave masonry at the rear partition and behind the ladder.
        if (!ground || tall) {
            int y = ground ? sill + 1 : sill;
            fillRect(blocks, origin, front, left + 1, y, 0, center - 2, y, 0, glass);
        }
        for (int x = center; x <= right; x++) {
            if (x != center + 1 || !ladderBacking) put(blocks, origin, front, x, sill, 0, glass);
        }
        int top = tall ? sill + 1 : sill;
        if (ground) {
            // Solid jambs separate the entrance from the kitchen and living room.
            fillRect(blocks, origin, front, left + 1, sill, facade, center - 3, sill, facade, glass);
            fillRect(blocks, origin, front, center + 2, sill, facade, right, top, facade, glass);
        } else {
            if (split) {
                fillRect(blocks, origin, front, left + 1, sill, facade, center - 2, sill, facade, glass);
            }
            fillRect(blocks, origin, front, split ? center : left + 1, sill, facade, right, top, facade, glass);
        }
    }

    private static void roomDoor(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                                 int x, int y, int z, BlockState door) {
        put(blocks, origin, front, x, y, z, door.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        put(blocks, origin, front, x, y + 1, z, door.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
    }

    private static void bed(List<PlannedBlock> blocks, BlockPos origin, Direction front,
                            int x, int y, int z, Direction facing) {
        var bed = Blocks.WHITE_BED.getDefaultState().with(Properties.HORIZONTAL_FACING, facing);
        put(blocks, origin, front, x, y, z, bed.with(Properties.BED_PART, BedPart.HEAD));
        put(blocks, origin, front, x, y, z - facing.getOffsetZ(), bed.with(Properties.BED_PART, BedPart.FOOT));
    }

    // ---- helpers ----

    private static void fillRect(List<PlannedBlock> blocks, BlockPos origin, Direction entrance,
                                 int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) put(blocks, origin, entrance, x, y, z, s);
    }

    private static int[] unitValues(Map<String, Object> extra, String key, int units,
                                    int fallback, int min, int max, boolean odd) {
        int[] values = new int[units];
        if (extra == null || !extra.containsKey(key)) {
            java.util.Arrays.fill(values, fallback);
            return values;
        }
        if (!(extra.get(key) instanceof List<?> raw) || raw.size() != units) {
            throw layoutError(key + " 需按户序填写 " + units + " 个数值");
        }
        for (int i = 0; i < units; i++) {
            if (!(raw.get(i) instanceof Number n) || n.doubleValue() != n.intValue()
                    || n.intValue() < min || n.intValue() > max || (odd && n.intValue() % 2 == 0)) {
                throw layoutError("第 " + (i + 1) + " 户 " + key + " 需为 " + min + " 至 " + max + (odd ? " 的奇数" : " 的整数"));
            }
            values[i] = n.intValue();
        }
        return values;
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

    private static Direction rotateDir(Direction local, Direction entrance) {
        if (entrance == null || entrance == Direction.SOUTH || local == null) return local;
        if (!local.getAxis().isHorizontal()) return local;
        return switch (entrance) {
            case NORTH -> (local == Direction.NORTH) ? Direction.SOUTH
                    : (local == Direction.SOUTH) ? Direction.NORTH
                    : (local == Direction.EAST) ? Direction.WEST
                    : Direction.EAST;
            case EAST -> (local == Direction.SOUTH) ? Direction.EAST
                    : (local == Direction.NORTH) ? Direction.WEST
                    : (local == Direction.EAST) ? Direction.NORTH
                    : Direction.SOUTH;
            case WEST -> (local == Direction.SOUTH) ? Direction.WEST
                    : (local == Direction.NORTH) ? Direction.EAST
                    : (local == Direction.EAST) ? Direction.SOUTH
                    : Direction.NORTH;
            default -> local;
        };
    }

    private static BlockState rotateState(BlockState s, Direction entrance) {
        if (s == null) return null;
        BlockState out = s;
        try {
            if (out.contains(Properties.HORIZONTAL_FACING)) {
                Direction f = out.get(Properties.HORIZONTAL_FACING);
                out = out.with(Properties.HORIZONTAL_FACING, rotateDir(f, entrance));
            }
            if (out.contains(Properties.FACING)) {
                Direction f = out.get(Properties.FACING);
                out = out.with(Properties.FACING, rotateDir(f, entrance));
            }
            if (out.contains(Properties.AXIS)) {
                if (entrance == Direction.EAST || entrance == Direction.WEST) {
                    var axis = out.get(Properties.AXIS);
                    if (axis == Direction.Axis.X) out = out.with(Properties.AXIS, Direction.Axis.Z);
                    else if (axis == Direction.Axis.Z) out = out.with(Properties.AXIS, Direction.Axis.X);
                }
            }
        } catch (Throwable ex) { LOG.debug("best-effort step failed", ex); }
        return out;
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

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    private static int clampOdd(int v, int min, int max) {
        int x = clamp(v, min, max);
        return (x % 2 == 0) ? (x + 1 <= max ? x + 1 : x - 1) : x;
    }
}


