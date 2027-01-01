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

        int units = clamp(getIntExtra(spec, "units", 5), 2, 12);
        int unitW = clampOdd(getIntExtra(spec, "unitWidth", 7), 5, 15);
        int depth = clampOdd(getIntExtra(spec, "depth", 9), 7, 19);
        int floors = clamp(getIntExtra(spec, "floors", 2), 1, 4);
        int floorH = clamp(getIntExtra(spec, "floorHeight", 4), 3, 6);
        int height = floors * floorH;
        String layout = getStringExtra(spec, "interiorLayout", "empty");
        boolean family = "family".equalsIgnoreCase(layout);
        if (plan && (!family && !"empty".equalsIgnoreCase(layout) || family && (unitW < 9 || depth < 9))) {
            String reason = family ? "家庭布局每户至少需要 9×9 格楼体" : "联排住宅 interiorLayout 仅支持 empty 或 family";
            throw new com.formacraft.common.typology.TypologyGenerationException(
                    "modern_bauhaus_rowhouse", "E_ROWHOUSE_LAYOUT", reason, List.of(reason));
        }

        int minimum = Math.max(1, floors - 1);
        int capacity = floors > 1 && depth >= 11 ? 2 * minimum : minimum;
        int bedrooms = getIntExtra(spec, "bedrooms", minimum);
        if (plan && spec.getExtra().containsKey("bedrooms")
                && (!family || bedrooms < minimum || bedrooms > capacity)) {
            String reason = !family ? "指定卧室数需要 interiorLayout=family"
                    : "当前户型每户可布置 " + minimum + " 至 " + capacity + " 个睡眠空间，分设前后卧室需进深至少 11 格";
            throw new com.formacraft.common.typology.TypologyGenerationException(
                    "modern_bauhaus_rowhouse", "E_ROWHOUSE_LAYOUT", reason, List.of(reason));
        }
        int splitLevels = clamp(bedrooms, minimum, capacity) - minimum;

        int totalW = units * unitW;
        int x0All = 0;
        int x1All = totalW - 1;
        int z0 = 0;
        int z1 = depth - 1;

        if (plan) {
            // Include the three steps and the grade landing before rotating the site.
            var end = local(BlockPos.ORIGIN, entrance, x1All, 0, z1 + 4);
            int w = Math.abs(end.getX()) + 1, d = Math.abs(end.getZ()) + 1;
            int siteW = spec.getFootprint().getWidth(), siteD = spec.getFootprint().getDepth();
            if (w > siteW || d > siteD || height + 6 > spec.getHeight()) {
                String reason = "联排住宅含入户台阶和女儿墙至少需要 " + w + "×" + d + "×" + (height + 6) + " 格";
                throw new com.formacraft.common.typology.TypologyGenerationException(
                        "modern_bauhaus_rowhouse", "E_ROWHOUSE_SIZE", reason, List.of(reason));
            }
            origin = origin.add((siteW - w) / 2 - Math.min(0, end.getX()), 0,
                    (siteD - d) / 2 - Math.min(0, end.getZ()));
        }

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
        int pad = plan ? 0 : 4;
        int clearTop = height + (plan ? 5 : 10);
        for (int x = x0All - pad; x <= x1All + pad; x++) {
            for (int z = z0 - pad; z <= z1 + pad; z++) {
                for (int y = 0; y <= clearTop; y++) {
                    blocks.add(new PlannedBlock(local(origin, entrance, x, y, z), Blocks.AIR.getDefaultState()));
                }
            }
        }

        // foundation + ground slab
        fillRect(blocks, origin, entrance, x0All, 0, z0, x1All, 1, z1, foundation);
        fillRect(blocks, origin, entrance, x0All, 2, z0, x1All, 2, z1, floor);

        // Shared partitions are added after the glazing and interior cuts.
        int y0 = 3;
        int y1 = y0 + height;
        for (int y = y0; y <= y1; y++) {
            ringRect(blocks, origin, entrance, x0All, y, z0, x1All, y, z1, wall);
            // vertical frames rhythm
            for (int x = x0All; x <= x1All; x += 4) {
                put(blocks, origin, entrance, x, y, z0, frame);
                put(blocks, origin, entrance, x, y, z1, frame);
            }
        }

        // floors + interior air + internal lights
        for (int f = 0; f < floors; f++) {
            int fy = y0 + f * floorH;
            // floor slab
            fillRect(blocks, origin, entrance, x0All + 1, fy, z0 + 1, x1All - 1, fy, z1 - 1, floor);
            // hollow volume above
            fillRect(blocks, origin, entrance, x0All + 1, fy + 1, z0 + 1, x1All - 1, Math.min(y1, fy + floorH - 1), z1 - 1, Blocks.AIR.getDefaultState());
        }

        // Recess lights in the slab, keeping both headroom cells free at minimum height.
        if (!net.minecraft.block.Block.isShapeFullCube(internal.getCollisionShape(
                net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN)))
            internal = Blocks.SEA_LANTERN.getDefaultState();
        for (int i = 0; i < units; i++) {
            int center = i * unitW + unitW / 2;
            for (int f = 1; f <= floors; f++)
                put(blocks, origin, entrance, center, y0 + f * floorH, depth / 2, internal);
        }

        boolean furnished = family && unitW >= 9 && depth >= 9;
        if (!furnished) {
            // Preserve uninterrupted ribbons on open-plan homes.
            for (int f = 0; f < floors; f++) {
                int wy = y0 + f * floorH + 2;
                for (int x = x0All + 1; x <= x1All - 1; x++) {
                    put(blocks, origin, entrance, x, wy, z0, glass);
                    put(blocks, origin, entrance, x, wy, z1, glass);
                }
            }
        }

        // entrances: one per unit on front facade (local SOUTH => z=z1)
        int doorH = Math.min(4, floorH - 1);
        var stair = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH);
        // Each stacked flight needs a landing at both ends and three free cells above the approach.
        boolean straight = floorH >= 4 && depth >= floorH + 4;
        for (int i = 0; i < units; i++) {
            int ux0 = i * unitW;
            int mx = ux0 + unitW / 2;
            for (int dy = 1; dy <= doorH; dy++) {
                put(blocks, origin, entrance, mx, y0 + dy, z1, Blocks.AIR.getDefaultState());
                put(blocks, origin, entrance, mx - 1, y0 + dy, z1, Blocks.AIR.getDefaultState());
            }
            if (i > 0)
                fillRect(blocks, origin, entrance, ux0, y0 + 1, z0, ux0, y1, z1, wall);

            // Two lanes descend to grade inside the existing four-block front apron.
            for (int run = 1; run <= y0 + 1; run++) {
                int level = y0 + 1 - run;
                if (plan) {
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
                furnishHome(blocks, origin, entrance, ux0, mx, z1, y0, floors, floorH, splitLevels, straight, glass);
            }
            int canopyDepth = furnished && depth >= 13 ? 2 : 1;
            int canopyY = y0 + doorH + 1;
            fillRect(blocks, origin, entrance, mx - 1, canopyY, z1 + 1, mx, canopyY, z1 + canopyDepth, roof);
        }

        // flat roof + parapet
        int roofY = y1 + 1;
        fillRect(blocks, origin, entrance, x0All, roofY, z0, x1All, roofY, z1, roof);
        ringRect(blocks, origin, entrance, x0All, roofY + 1, z0, x1All, roofY + 1, z1, frame);

        String desc = "Modern Bauhaus Rowhouse v1 · " + units + " 户 / " + floors + " 层"
                + (floors == 1 ? "" : straight ? " · 户内直跑楼梯" : " · 紧凑户型爬梯");
        return new GeneratedStructure(null, origin, desc,
                furnished ? ConnectedBlockStateResolver.apply(blocks) : blocks);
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
            int divider = level == 0 ? Math.min(6, 2 + facade / 4) : facade / 2;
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


