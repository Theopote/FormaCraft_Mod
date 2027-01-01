package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import java.util.function.Predicate;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;
import java.util.function.ToIntBiFunction;

/** Shared routing field over the space between office footprints and the inner curb. */
final class DistrictPaths {
    record Lot(int x, int z, int width, int depth) {}
    private final int west, north, width, depth;
    private final int[] next, distance, grade;
    private final boolean[] paved;
    private final List<PlannedBlock> changes = new ArrayList<>();
    private final Set<Long> reserved = new HashSet<>();
    private final int originX, originZ;
    private int connected;
    private int courtyard = -1;

    DistrictPaths(List<Lot> lots, BlockPos origin, int minX, int minZ, int maxX, int maxZ,
                    boolean plaza, int roadWidth, ToIntBiFunction<Integer,Integer> ground) {
        originX = origin.getX();
        originZ = origin.getZ();
        // The district roads place their inner curbs three cells beyond the outermost wall.
        west = minX - 3;
        north = minZ - 3;
        width = maxX - minX + 7;
        depth = maxZ - minZ + 7;
        int size = width * depth;
        next = new int[size];
        distance = new int[size];
        grade = new int[size];
        paved = new boolean[size];
        Arrays.fill(next, -1);
        for (var lot : lots) {
            for (int x = lot.x - lot.width / 2; x <= lot.x + lot.width / 2; x++)
                for (int z = lot.z - lot.depth / 2; z <= lot.z + lot.depth / 2; z++)
                    next[index(x,z)] = -2;
        }
        int curbOffset = roadWidth / 2 + 1;
        var queue = new ArrayDeque<Integer>();
        for (int i = 0; i < size; i++) {
            if (next[i] == -2) continue;
            int x = i % width, z = i / width;
            int dx = x == 0 ? -1 : x == width-1 ? 1 : 0;
            int dz = z == 0 ? -1 : z == depth-1 ? 1 : 0;
            if (dx != 0 && dz != 0) { next[i] = -2; continue; }
            int sampleX = originX + west + x + dx * curbOffset;
            int sampleZ = originZ + north + z + dz * curbOffset;
            grade[i] = ground.applyAsInt(sampleX, sampleZ);
            var pos = position(i);
            if (!BuildConstraintContext.allow(pos) || !BuildConstraintContext.allow(pos.up())
                    || !BuildConstraintContext.allow(pos.up(2))) {
                next[i] = -2;
            } else if (dx != 0 || dz != 0) {
                boolean allowed = true;
                for (int step = 1; step <= curbOffset; step++) {
                    var road = pos.add(dx * step, 0, dz * step);
                    if (!BuildConstraintContext.allow(road) || !BuildConstraintContext.allow(road.up())
                            || !BuildConstraintContext.allow(road.up(2))) { allowed = false; break; }
                }
                if (!allowed) { next[i] = -2; continue; }
                next[i] = i;
                queue.add(i);
            }
        }
        flood(queue);
        if (plaza) addCourtyard();
    }

    private int index(int x, int z) { return (z - north) * width + x - west; }

    private BlockPos position(int i) {
        return new BlockPos(originX + west + i % width, grade[i], originZ + north + i / width);
    }

    private void flood(ArrayDeque<Integer> queue) {
        int[] offsets = {-width, -1, 1, width};
        while (!queue.isEmpty()) {
            int i = queue.remove();
            for (int offset : offsets) {
                int j = i + offset;
                if (j < 0 || j >= next.length || next[j] != -1 || Math.abs(grade[i]-grade[j]) > 1) continue;
                if (Math.abs(i % width - j % width) > 1) continue;
                next[j] = i;
                distance[j] = distance[i] + 1;
                queue.add(j);
            }
        }
    }

    private void addCourtyard() {
        int best = -1, score = Integer.MAX_VALUE;
        for (int z = 3; z < depth-3; z++) for (int x = 3; x < width-3; x++) {
            int mid = z * width + x;
            int cost = Math.abs(2*x-width+1) + Math.abs(2*z-depth+1);
            if (cost >= score || next[mid] < 0) continue;
            boolean clear = true;
            for (int dz=-2; dz<=2 && clear; dz++) for (int dx=-2; dx<=2; dx++) {
                int i = mid + dz*width + dx;
                if (next[i] < 0 || grade[i] != grade[mid]) { clear = false; break; }
            }
            if (clear) { best = mid; score = cost; }
        }
        if (best < 0) return;
        courtyard = best;
        paveRoute(best);
        var queue = new ArrayDeque<Integer>();
        // Keep perimeter exits available for disconnected pockets and distant offices.
        for (int i=0; i<next.length; i++) {
            if (next[i] < 0) continue;
            if (next[i] == i) queue.add(i);
            else next[i] = -1;
        }
        for (int dz=-2; dz<=2; dz++) for (int dx=-2; dx<=2; dx++) {
            int i = best + dz*width + dx;
            pave(i, true);
            next[i] = i;
            distance[i] = 0;
            queue.addFirst(i);
        }
        flood(queue);
    }

    Direction connect(Lot lot, int floorY) {
        int best = -1;
        Direction facing = Direction.SOUTH;
        for (var side : Direction.Type.HORIZONTAL) {
            int i = index(lot.x + side.getOffsetX() * (lot.width/2+1),
                    lot.z + side.getOffsetZ() * (lot.depth/2+1));
            if (next[i] < 0 || Math.abs(grade[i]-floorY) > 1) continue;
            if (best < 0 || distance[i] < distance[best]) {
                best = i;
                facing = side;
            }
        }
        if (best < 0) return null;
        paveRoute(best);
        connected++;
        return facing;
    }

    private void paveRoute(int i) {
        while (next[i] != i && !paved[i]) {
            pave(i, false);
            i = next[i];
        }
        // The road interpreter supplies the curb surface, but only clears the carriageway.
        if (!paved[i]) {
            var curb = position(i);
            changes.add(new PlannedBlock(curb.up(), Blocks.AIR.getDefaultState()));
            changes.add(new PlannedBlock(curb.up(2), Blocks.AIR.getDefaultState()));
            paved[i] = true;
        }
    }

    private void pave(int i, boolean plaza) {
        if (paved[i] && !plaza) return;
        var pos = position(i);
        paved[i] = true;
        reserved.add(((long)pos.getX() << 32) ^ (pos.getZ() & 0xffffffffL));
        changes.add(new PlannedBlock(pos, (plaza ? Blocks.POLISHED_ANDESITE : Blocks.SMOOTH_STONE).getDefaultState()));
        changes.add(new PlannedBlock(pos.up(), Blocks.AIR.getDefaultState()));
        changes.add(new PlannedBlock(pos.up(2), Blocks.AIR.getDefaultState()));
    }

    private enum Feature { TREE, BENCH, FLOWERS, LIGHT }

    // Called only after all doors have been routed. Keep the full 5x5 square walkable.
    void landscape(Predicate<BlockPos> vacant) {
        if (courtyard < 0) return;
        var center = position(courtyard);
        var occupied = new HashSet<BlockPos>();
        var sides = List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
        for (Feature kind : Feature.values()) {
            boolean placed = false;
            for (int turn = 0; turn < sides.size() && !placed; turn++) {
                var side = sides.get((kind.ordinal() + turn) % sides.size());
                for (int shift : new int[]{0, -1, 1, -2, 2}) {
                    var base = center.offset(side, 3).offset(side.rotateYClockwise(), shift);
                    var feature = courtyardFeature(kind, base, side);
                    if (!feature.stream().allMatch(c -> available(c.getPos(), occupied, vacant))) continue;
                    for (var change : feature) {
                        var pos = change.getPos();
                        occupied.add(new BlockPos(pos.getX(), 0, pos.getZ()));
                        reserved.add(((long)pos.getX() << 32) ^ (pos.getZ() & 0xffffffffL));
                    }
                    changes.addAll(feature);
                    placed = true;
                    break;
                }
            }
        }
    }

    private boolean available(BlockPos pos, Set<BlockPos> occupied, Predicate<BlockPos> vacant) {
        int x = pos.getX() - originX - west, z = pos.getZ() - originZ - north;
        if (x < 2 || z < 2 || x >= width-2 || z >= depth-2) return false;
        int i = z * width + x;
        if (next[i] < 0 || paved[i] || grade[i] != grade[courtyard]) return false;
        // Keep a cell clear in front of walls, including door ornaments.
        if (next[i-1] < 0 || next[i+1] < 0 || next[i-width] < 0 || next[i+width] < 0) return false;
        return !occupied.contains(new BlockPos(pos.getX(), 0, pos.getZ()))
                && BuildConstraintContext.allow(pos) && vacant.test(pos);
    }

    private static List<PlannedBlock> courtyardFeature(Feature kind, BlockPos base, Direction side) {
        var result = new ArrayList<PlannedBlock>();
        var across = side.rotateYClockwise();
        switch (kind) {
            case TREE -> {
                // Move the trunk back so even the crown stays outside the square.
                var root = base.offset(side);
                result.add(new PlannedBlock(root, Blocks.MOSS_BLOCK.getDefaultState()));
                for (int y=1; y<=3; y++) result.add(new PlannedBlock(root.up(y), Blocks.OAK_LOG.getDefaultState()));
                var leaves = Blocks.AZALEA_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
                for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) {
                    if (x!=0 || z!=0) result.add(new PlannedBlock(root.add(x,3,z),leaves));
                    if (Math.abs(x)+Math.abs(z)<=1) result.add(new PlannedBlock(root.add(x,4,z),leaves));
                }
                result.add(new PlannedBlock(root.up(5), leaves));
            }
            case BENCH -> {
                var seat = Blocks.SPRUCE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING,side);
                for (int j=-1; j<=1; j++) {
                    var p = base.offset(across,j);
                    result.add(new PlannedBlock(p, Blocks.SMOOTH_STONE.getDefaultState()));
                    result.add(new PlannedBlock(p.up(), seat));
                }
            }
            case FLOWERS -> {
                for (int j=-1; j<=1; j++) {
                    var p = base.offset(across,j);
                    result.add(new PlannedBlock(p, Blocks.MOSS_BLOCK.getDefaultState()));
                    result.add(new PlannedBlock(p.up(), (j==0 ? Blocks.ALLIUM : Blocks.OXEYE_DAISY).getDefaultState()));
                }
            }
            case LIGHT -> {
                result.add(new PlannedBlock(base, Blocks.SMOOTH_STONE.getDefaultState()));
                result.add(new PlannedBlock(base.up(), Blocks.POLISHED_ANDESITE.getDefaultState()));
                result.add(new PlannedBlock(base.up(2), Blocks.LANTERN.getDefaultState()));
            }
        }
        return result;
    }

    List<PlannedBlock> changes() { return changes; }
    int connected() { return connected; }
    Set<Long> reserved() { return reserved; }
}
