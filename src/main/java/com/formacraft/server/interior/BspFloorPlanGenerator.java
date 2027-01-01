package com.formacraft.server.interior;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * BspFloorPlanGenerator (v1):
 * Core -> Corridor ring -> BSP Rooms -> Doors -> Core stairs.
 *
 * This is a "meta-assembly primitive": it doesn't generate the building shell,
 * only interior partitions/circulation elements.
 */
public final class BspFloorPlanGenerator {
    /** Storey height in blocks (floor deck to next floor deck). */
    public static final int STOREY_HEIGHT = 4;

    private BspFloorPlanGenerator() {}



    public record Rect(int x0, int z0, int x1, int z1) {
        public int w() { return x1 - x0 + 1; }
        public int d() { return z1 - z0 + 1; }
    }

    public record Materials(BlockState coreWall,
                            BlockState roomWall,
                            BlockState stairs) {
        public static Materials of(BlockState coreWall, BlockState roomWall, BlockState stairs) {
            return new Materials(coreWall, roomWall, stairs);
        }
    }

    public static void apply(List<PlannedBlock> blocks,
                             BlockPos origin,
                             ServerWorld world,
                             int w,
                             int d,
                             int h,
                             FloorPlanConfig cfg,
                             Materials mats) {
        apply(blocks, origin, world, w, d, h, cfg, mats, Direction.SOUTH, true, false, false);
    }

    public static void apply(List<PlannedBlock> blocks, BlockPos origin, ServerWorld world,
                             int w, int d, int h, FloorPlanConfig cfg, Materials mats,
                             Direction entrance, boolean stairsEnabled) {
        apply(blocks, origin, world, w, d, h, cfg, mats, entrance, stairsEnabled, true, true);
    }

    public static void applyOffice(List<PlannedBlock> blocks, BlockPos origin, ServerWorld world,
                                   int w, int d, int h, FloorPlanConfig cfg, Materials mats,
                                   Direction entrance, boolean stairsEnabled, boolean windows) {
        apply(blocks, origin, world, w, d, h, cfg, mats, entrance, stairsEnabled, true, windows);
    }

    private static void apply(List<PlannedBlock> blocks, BlockPos origin, ServerWorld world,
                              int w, int d, int h, FloorPlanConfig cfg, Materials mats,
                              Direction entrance, boolean stairsEnabled, boolean officeShell, boolean windows) {
        // world is unused (GEOMETRY-only); keep param for call-site compatibility.
        if (blocks == null || origin == null || cfg == null || mats == null) return;
        if (w < 11 || d < 11 || h < 8) return;

        long seed = 0xC0DEB5F1L ^ ((long) origin.getX() * 31L) ^ ((long) origin.getZ() * 17L) ^ ((long) origin.getY() * 13L);
        seed ^= ((long) w * 131L) ^ ((long) d * 71L) ^ ((long) h * 19L);
        Random baseRng = new Random(seed);

        for (int y0 = 0; y0 <= h - 2; y0 += STOREY_HEIGHT) {
            Random rng = new Random(baseRng.nextLong() ^ (y0 * 1315423911L));
            layoutFloor(blocks, origin, w, d, cfg, mats, entrance, stairsEnabled, officeShell, windows,
                    y0, STOREY_HEIGHT, Math.min(h, y0 + STOREY_HEIGHT - 1), y0 + STOREY_HEIGHT + 2 <= h, rng);
        }
    }

    /** Local tower coordinates, relative to the center of the lobby floor. */
    public static void applyTowerFloor(List<PlannedBlock> blocks, BlockPos center, int w, int d,
                                       FloorPlanConfig cfg, Materials mats, int level, int rise,
                                       boolean hasNext, boolean stairsEnabled) {
        if (w < 11 || d < 11 || rise < 4 || rise > 6 || d < rise + 6) return;
        layoutFloor(blocks, center, w, d, cfg, mats, Direction.SOUTH, stairsEnabled, true, true,
                level, rise, level + rise - 1, hasNext, new Random(31L * w + 71L * d + 1315423911L * level));
    }

    private static void layoutFloor(List<PlannedBlock> blocks, BlockPos origin, int w, int d,
                                    FloorPlanConfig cfg, Materials mats, Direction entrance,
                                    boolean stairsEnabled, boolean officeShell, boolean windows,
                                    int y0, int rise, int wallY1, boolean hasNext, Random rng) {
        int wallY0 = y0 + 1;
        int halfW = w / 2;
        int halfD = d / 2;
        int xMin = -halfW + 1, xMax = halfW - 1;
        int zMin = -halfD + 1, zMax = halfD - 1;

        int corridorWidth = cfg.corridorWidth;
        int minRoom = cfg.roomMinSize;
        String style = cfg.partitionStyle != null ? cfg.partitionStyle : "OPEN_PLAN";
        double splitChance = style.contains("DENSE") ? 0.95 : 0.72;
        int maxDepth = style.contains("DENSE") ? 7 : 5;

        int coreW = clamp(cfg.coreW, stairsEnabled ? 6 : 4, xMax - xMin - 1);
        int coreD = clamp(cfg.coreD, stairsEnabled ? rise + 2 : 4, zMax - zMin - 1);
        Rect core = new Rect(-coreW / 2, -coreD / 2, -coreW / 2 + coreW - 1, -coreD / 2 + coreD - 1);
        Rect ring = new Rect(core.x0 - corridorWidth, core.z0 - corridorWidth, core.x1 + corridorWidth, core.z1 + corridorWidth);
        ring = clampRect(ring, xMin, zMin, xMax, zMax);

        Rect shell = officeShell ? new Rect(xMin, zMin, xMax, zMax) : null;
        // core perimeter walls + doors into the corridor ring
        placeRectRing(blocks, origin, core, wallY0, wallY1, mats.coreWall, null);
        carveCoreDoorsToRing(blocks, origin, core, wallY0, Math.min(wallY1, wallY0 + 1));

        // core stairs + shaft (aligned to the next deck)
        if (stairsEnabled && hasNext) {
            placeCoreStairs(blocks, origin, y0, rise, mats.stairs);
        }

        // BSP rooms — shared split line (no 1-block gap between siblings)
        ArrayList<Rect> rooms = new ArrayList<>();
        if (ring.x0 - 1 >= xMin) splitRooms(new Rect(xMin, zMin, ring.x0 - 1, zMax), minRoom, rng, 0, maxDepth, splitChance, rooms);
        if (ring.x1 + 1 <= xMax) splitRooms(new Rect(ring.x1 + 1, zMin, xMax, zMax), minRoom, rng, 0, maxDepth, splitChance, rooms);
        if (ring.z0 - 1 >= zMin) splitRooms(new Rect(ring.x0, zMin, ring.x1, ring.z0 - 1), minRoom, rng, 0, maxDepth, splitChance, rooms);
        if (ring.z1 + 1 <= zMax) splitRooms(new Rect(ring.x0, ring.z1 + 1, ring.x1, zMax), minRoom, rng, 0, maxDepth, splitChance, rooms);

        int doorY1 = Math.min(wallY1, wallY0 + 1);
        MixedUses mixed = officeShell && "MIXED".equals(cfg.furnishing)
                ? assignUses(rooms, shell, ring, entrance, y0, windows) : null;
        for (Rect r : rooms) {
            placeRectRing(blocks, origin, r, wallY0, wallY1, mats.roomWall, shell);
            if (officeShell) furnish(blocks, origin, r, y0, wallY1, entrance,
                    mixed == null ? cfg.furnishing : mixed.use(r));
        }
        for (Rect room : rooms) {
            carveDoorToRing(blocks, origin, room, ring, wallY0, doorY1, rng);
        }
        // Connect adjacent rooms that share a wall (avoids island rooms after BSP splits)
        carveAdjacentRoomDoors(blocks, origin, rooms, wallY0, doorY1, rng);
        if (y0 == 0) {
            int limit = entrance.getAxis() == Direction.Axis.X ? xMax : zMax;
            for (int i = limit; i > 0; i--) {
                int x = entrance.getOffsetX() * i, z = entrance.getOffsetZ() * i;
                if (x >= ring.x0 && x <= ring.x1 && z >= ring.z0 && z <= ring.z1) break;
                carveAirColumn(blocks, origin, x, wallY0, doorY1, z);
            }
        }
    }

    private record Island(int x, int z, int radius, boolean alongX) {}

    private static Island island(Rect room, int level, Direction entrance, String use) {
        if (room.w() < 5 || room.d() < 5) return null;
        int x = Math.floorDiv(room.x0 + room.x1, 2);
        int z = Math.floorDiv(room.z0 + room.z1, 2);
        boolean alongX = room.w() >= room.d();
        int radius = use.equals("OFFICE") ? 0 : Math.min(2, (Math.max(room.w(), room.d()) - 5) / 2);
        if (use.equals("MEETING") && radius == 0) return null;
        for (int i = -radius; i <= radius; i++) {
            int px = alongX ? x + i : x, pz = alongX ? z : z + i;
            // Preserve the straight ground-floor approach through any intervening rooms.
            if (level == 0 && px * entrance.getOffsetZ() == pz * entrance.getOffsetX()
                    && px * entrance.getOffsetX() + pz * entrance.getOffsetZ() > 0) return null;
        }
        return new Island(x, z, radius, alongX);
    }

    record MixedUses(Rect meeting, Rect archive) {
        String use(Rect room) {
            if (room.equals(meeting)) return "MEETING";
            if (room.equals(archive)) return "ARCHIVE";
            return "OFFICE";
        }
    }

    // Use stable BSP order for ties. Never consume the last viable workstation.
    static MixedUses assignUses(List<Rect> rooms, Rect shell, Rect ring, Direction entrance,
                                int level, boolean windowBand) {
        var viable = rooms.stream().filter(r -> island(r, level, entrance, "OFFICE") != null).toList();
        if (viable.size() < 2) return new MixedUses(null, null);
        Rect meeting = null;
        int best = Integer.MIN_VALUE;
        for (Rect room : viable) {
            if (island(room, level, entrance, "MEETING") == null) continue;
            boolean direct = ((room.x1 == ring.x0 - 1 || room.x0 == ring.x1 + 1)
                    && room.z1 > ring.z0 && room.z0 < ring.z1)
                    || ((room.z1 == ring.z0 - 1 || room.z0 == ring.z1 + 1)
                    && room.x1 > ring.x0 && room.x0 < ring.x1);
            if (!direct) continue;
            int score = (room.w() - 2) * (room.d() - 2);
            if (level == 0) score += (room.x0 + room.x1) * entrance.getOffsetX()
                    + (room.z0 + room.z1) * entrance.getOffsetZ();
            if (score > best) {
                meeting = room;
                best = score;
            }
        }
        Rect archive = null;
        if (level > 0 && viable.size() >= (meeting == null ? 2 : 3)) {
            int leastWindows = Integer.MAX_VALUE, smallest = Integer.MAX_VALUE;
            for (Rect room : viable) {
                if (room.equals(meeting)) continue;
                int windows = 0;
                if (windowBand && (room.x0 == shell.x0 || room.x1 == shell.x1)) windows += room.d() - 2;
                if (windowBand && (room.z0 == shell.z0 || room.z1 == shell.z1)) windows += room.w() - 2;
                int area = (room.w() - 2) * (room.d() - 2);
                if (windows < leastWindows || (windows == leastWindows && area < smallest)) {
                    archive = room;
                    leastWindows = windows;
                    smallest = area;
                }
            }
        }
        return new MixedUses(meeting, archive);
    }

    // Keep one clear cell on every side of the island, including the door approaches.
    private static void furnish(List<PlannedBlock> blocks, BlockPos origin, Rect room,
                                int level, int wallTop, Direction entrance, String use) {
        if (room.w() < 5 || room.d() < 5) return;
        BlockState furniture = switch (use) {
            case "OFFICE" -> Blocks.CARTOGRAPHY_TABLE.getDefaultState();
            case "MEETING" -> Blocks.SMOOTH_STONE_SLAB.getDefaultState()
                    .with(Properties.SLAB_TYPE, net.minecraft.block.enums.SlabType.TOP);
            case "ARCHIVE" -> Blocks.BOOKSHELF.getDefaultState();
            default -> null;
        };
        if (furniture == null) return;
        var layout = island(room, level, entrance, use);
        if (layout == null) return;
        int x = layout.x, z = layout.z, radius = layout.radius;
        boolean alongX = layout.alongX;
        var center = origin.add(x, level + 1, z);
        for (int i = -radius; i <= radius; i++) {
            var state = use.equals("MEETING") && Math.abs(i) == radius
                    ? Blocks.SMOOTH_STONE.getDefaultState() : furniture;
            blocks.add(new PlannedBlock(center.offset(alongX ? Direction.EAST : Direction.SOUTH, i), state));
        }
        if (wallTop >= level + 3) blocks.add(new PlannedBlock(center.up(2), Blocks.SEA_LANTERN.getDefaultState()));
    }

    private static void splitRooms(Rect r, int minSize, Random rng, int depth, int maxDepth, double splitChance, List<Rect> out) {
        if (r.w() < minSize || r.d() < minSize) return;
        if (depth >= maxDepth || Math.max(r.w(), r.d()) < minSize * 2 || (depth > 0 && rng.nextDouble() > splitChance)) {
            out.add(r);
            return;
        }

        boolean splitVertical;
        if (r.d() < minSize * 2) splitVertical = true;
        else if (r.w() < minSize * 2) splitVertical = false;
        else if (r.w() >= r.d() * 12 / 10) splitVertical = true;
        else if (r.d() >= r.w() * 12 / 10) splitVertical = false;
        else splitVertical = rng.nextBoolean();

        if (splitVertical) {
            int span = r.w();
            int cut = minSize + rng.nextInt(Math.max(1, span - (minSize * 2) + 1));
            int xLine = r.x0 + cut;
            // Share xLine as the common wall — no empty gap between siblings
            splitRooms(new Rect(r.x0, r.z0, xLine, r.z1), minSize, rng, depth + 1, maxDepth, splitChance, out);
            splitRooms(new Rect(xLine, r.z0, r.x1, r.z1), minSize, rng, depth + 1, maxDepth, splitChance, out);
        } else {
            int span = r.d();
            int cut = minSize + rng.nextInt(Math.max(1, span - (minSize * 2) + 1));
            int zLine = r.z0 + cut;
            splitRooms(new Rect(r.x0, r.z0, r.x1, zLine), minSize, rng, depth + 1, maxDepth, splitChance, out);
            splitRooms(new Rect(r.x0, zLine, r.x1, r.z1), minSize, rng, depth + 1, maxDepth, splitChance, out);
        }
    }

    private static void placeRectRing(List<PlannedBlock> blocks, BlockPos origin, Rect r, int y0, int y1, BlockState wall, Rect shell) {
        if (r.w() <= 0 || r.d() <= 0) return;
        BlockState s = wall != null ? wall : Blocks.STONE_BRICKS.getDefaultState();
        for (int y = y0; y <= y1; y++) {
            for (int x = r.x0; x <= r.x1; x++) {
                if (shell == null || r.z0 != shell.z0) blocks.add(new PlannedBlock(origin.add(x, y, r.z0), s));
                if (shell == null || r.z1 != shell.z1) blocks.add(new PlannedBlock(origin.add(x, y, r.z1), s));
            }
            for (int z = r.z0; z <= r.z1; z++) {
                if (shell == null || r.x0 != shell.x0) blocks.add(new PlannedBlock(origin.add(r.x0, y, z), s));
                if (shell == null || r.x1 != shell.x1) blocks.add(new PlannedBlock(origin.add(r.x1, y, z), s));
            }
        }
    }

    /** Open the core on all four sides into the corridor ring. */
    private static void carveCoreDoorsToRing(List<PlannedBlock> blocks, BlockPos origin, Rect core, int y0, int y1) {
        if (core.w() < 3 || core.d() < 3) return;
        int mx = (core.x0 + core.x1) / 2;
        int mz = (core.z0 + core.z1) / 2;
        carveAirColumn(blocks, origin, core.x0, y0, y1, mz);
        carveAirColumn(blocks, origin, core.x1, y0, y1, mz);
        carveAirColumn(blocks, origin, mx, y0, y1, core.z0);
        carveAirColumn(blocks, origin, mx, y0, y1, core.z1);
    }

    private static void carveAirColumn(List<PlannedBlock> blocks, BlockPos origin, int x, int y0, int y1, int z) {
        for (int y = y0; y <= y1; y++) {
            blocks.add(new PlannedBlock(origin.add(x, y, z), Blocks.AIR.getDefaultState()));
        }
    }

    /** One door on each shared wall between room pairs (O(n²); room counts stay small). */
    private static void carveAdjacentRoomDoors(List<PlannedBlock> blocks,
                                               BlockPos origin,
                                               List<Rect> rooms,
                                               int y0,
                                               int y1,
                                               Random rng) {
        if (rooms == null || rooms.size() < 2) return;
        for (int i = 0; i < rooms.size(); i++) {
            Rect a = rooms.get(i);
            for (int j = i + 1; j < rooms.size(); j++) {
                carveSharedWallDoor(blocks, origin, a, rooms.get(j), y0, y1, rng);
            }
        }
    }

    private static void carveSharedWallDoor(List<PlannedBlock> blocks,
                                            BlockPos origin,
                                            Rect a,
                                            Rect b,
                                            int y0,
                                            int y1,
                                            Random rng) {
        // Vertical shared wall (same X column)
        if (a.x1 == b.x0 || a.x0 == b.x1) {
            int x = a.x1 == b.x0 ? a.x1 : a.x0;
            int zLo = Math.max(a.z0, b.z0) + 1;
            int zHi = Math.min(a.z1, b.z1) - 1;
            if (zHi < zLo) return;
            int z = zLo + (rng != null ? rng.nextInt(zHi - zLo + 1) : 0);
            carveAirColumn(blocks, origin, x, y0, y1, z);
            return;
        }
        // Horizontal shared wall (same Z row)
        if (a.z1 == b.z0 || a.z0 == b.z1) {
            int z = a.z1 == b.z0 ? a.z1 : a.z0;
            int xLo = Math.max(a.x0, b.x0) + 1;
            int xHi = Math.min(a.x1, b.x1) - 1;
            if (xHi < xLo) return;
            int x = xLo + (rng != null ? rng.nextInt(xHi - xLo + 1) : 0);
            carveAirColumn(blocks, origin, x, y0, y1, z);
        }
    }

    private static void carveDoorToRing(List<PlannedBlock> blocks, BlockPos origin,
                                        Rect room, Rect ring, int y0, int y1, Random rng) {
        // Only cut a door where the room interior actually overlaps the corridor.
        if (room.x1 == ring.x0 - 1 || room.x0 == ring.x1 + 1) {
            int lo = Math.max(room.z0 + 1, ring.z0), hi = Math.min(room.z1 - 1, ring.z1);
            int x = room.x1 < ring.x0 ? room.x1 : room.x0;
            if (lo <= hi) carveAirColumn(blocks, origin, x, y0, y1, rng.nextInt(lo, hi + 1));
        } else if (room.z1 == ring.z0 - 1 || room.z0 == ring.z1 + 1) {
            int lo = Math.max(room.x0 + 1, ring.x0), hi = Math.min(room.x1 - 1, ring.x1);
            int z = room.z1 < ring.z0 ? room.z1 : room.z0;
            if (lo <= hi) carveAirColumn(blocks, origin, rng.nextInt(lo, hi + 1), y0, y1, z);
        }
    }

    private static void placeCoreStairs(List<PlannedBlock> blocks, BlockPos origin,
                                        int y0, int rise, BlockState stairs) {
        if (stairs == null || !(stairs.getBlock() instanceof StairsBlock))
            stairs = Blocks.STONE_BRICK_STAIRS.getDefaultState();
        // Side landings at x=0 keep even a six-block-deep core usable.
        for (int j = 0; j < rise; j++) {
            var opening = origin.add(-1, y0 + rise, j - rise / 2);
            if (j > 0) blocks.add(new PlannedBlock(opening, Blocks.AIR.getDefaultState()));
            placeStair(blocks, opening.down(j), stairs, Direction.NORTH);
        }
    }

    private static void placeStair(List<PlannedBlock> blocks, BlockPos pos, BlockState stairBase, Direction facing) {
        BlockState s = stairBase != null ? stairBase : Blocks.STONE_BRICK_STAIRS.getDefaultState();
        if (s.contains(Properties.HORIZONTAL_FACING)) s = s.with(Properties.HORIZONTAL_FACING, facing);
        blocks.add(new PlannedBlock(pos, s));
        blocks.add(new PlannedBlock(pos.up(), Blocks.AIR.getDefaultState()));
        blocks.add(new PlannedBlock(pos.up(2), Blocks.AIR.getDefaultState()));
    }

    private static Rect clampRect(Rect r, int x0, int z0, int x1, int z1) {
        return new Rect(Math.max(x0, r.x0), Math.max(z0, r.z0), Math.min(x1, r.x1), Math.min(z1, r.z1));
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
