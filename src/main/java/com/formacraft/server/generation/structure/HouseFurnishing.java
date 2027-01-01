package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/** Furnish only supported, connected residential floors after the shell and decorations are final. */
final class HouseFurnishing {
    private enum Use { BED, KITCHEN, SOFA, DINING }
    private record Site(BlockPos pos, Direction wall, int score) {}
    private final Set<BlockPos> free = new LinkedHashSet<>();
    private final Set<BlockPos> keep = new HashSet<>();
    private final List<PlannedBlock> out;
    private final Map<BlockPos, BlockState> grid;
    private final HouseGenerationContext ctx;
    private final BlockPos base;

    static void apply(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        var grid = new HashMap<BlockPos, BlockState>();
        for (var change : blocks) grid.put(change.getPos(), change.getTargetState());
        for (int f=0; f<ctx.floors(); f++) {
            var floor = new HouseFurnishing(blocks, grid, origin.up(f*ctx.floorHeight()), ctx);
            if (floor.free.isEmpty() || !floor.connectedWithout(List.of())) continue;
            if (f>0 || ctx.floors()==1) floor.place(Use.BED, null);
            if (f==0) {
                var kitchen = floor.place(Use.KITCHEN, null);
                floor.place(Use.SOFA, null);
                if (kitchen != null) floor.place(Use.DINING, kitchen);
            }
        }
    }

    private HouseFurnishing(List<PlannedBlock> out, Map<BlockPos, BlockState> grid,
                            BlockPos base, HouseGenerationContext ctx) {
        this.out = out;
        this.grid = grid;
        this.ctx = ctx;
        this.base = base;
        for (int x=1; x<ctx.width()-1; x++) for (int z=1; z<ctx.depth()-1; z++) {
            var pos = base.add(x,1,z);
            var support = grid.get(pos.down());
            if (support != null && support.isFullCube(EmptyBlockView.INSTANCE,pos.down())
                    && air(pos) && air(pos.up())) free.add(pos);
            if ((support != null && support.getBlock() instanceof StairsBlock)
                    || (grid.get(pos) != null && grid.get(pos).getBlock() instanceof StairsBlock)) {
                for (var side : Direction.Type.HORIZONTAL) keep.add(pos.offset(side));
            }
            // Leave door approaches and narrow openings usable even when a second route exists.
            int across = ctx.doorSide().getAxis()==Direction.Axis.Z ? x-ctx.width()/2 : z-ctx.depth()/2;
            int inset = switch (ctx.doorSide()) {
                case NORTH -> z;
                case SOUTH -> ctx.depth()-1-z;
                case EAST -> ctx.width()-1-x;
                default -> x;
            };
            if (inset<=2 && Math.abs(across)<=1) keep.add(pos);
        }
        for (var pos : free) {
            if ((!free.contains(pos.east()) && !free.contains(pos.west()))
                    || (!free.contains(pos.north()) && !free.contains(pos.south()))) keep.add(pos);
        }
    }

    private boolean air(BlockPos pos) {
        var state = grid.get(pos);
        return state == null || state.isAir();
    }

    private BlockPos place(Use use, BlockPos kitchen) {
        var sites = new ArrayList<Site>();
        var front = ctx.doorSide();
        var distance = kitchen == null ? Map.<BlockPos,Integer>of() : walkingDistance(kitchen);
        for (var pos : free) {
            if (keep.contains(pos)) continue;
            int towardFront = (pos.getX()-base.getX())*front.getOffsetX()
                    + (pos.getZ()-base.getZ())*front.getOffsetZ();
            for (var side : Direction.Type.HORIZONTAL) {
                if (use == Use.DINING) {
                    if ((side == Direction.NORTH || side == Direction.EAST) && distance.containsKey(pos))
                        sites.add(new Site(pos,side,-distance.get(pos)));
                    continue;
                }
                var wall = pos.offset(side);
                if (air(wall) || free.contains(wall) || air(wall.up())) continue;
                int light = grid.get(wall.up()).isOpaque() ? 0 : 1;
                int score = use == Use.SOFA ? towardFront + 5*light : -towardFront;
                if (use == Use.BED) score += 3*light;
                if (use == Use.KITCHEN) score -= 4*light;
                sites.add(new Site(pos,side,score));
            }
        }
        sites.sort(Comparator.comparingInt(Site::score).reversed());
        for (var site : sites) {
            var p = site.pos;
            var wall = site.wall;
            var inward = wall.getOpposite();
            var right = wall.rotateYClockwise();
            var q = p.offset(use == Use.BED ? inward : right);
            var r = p.offset(right.getOpposite());
            var cells = use == Use.DINING ? List.of(p,q,r) : List.of(p,q);
            if (!free.containsAll(cells) || !Collections.disjoint(cells,keep)) continue;
            List<BlockPos> access = switch (use) {
                case BED -> List.of(q.offset(inward));
                case DINING -> List.of(p.offset(inward),p.offset(wall));
                default -> List.of(p.offset(inward),q.offset(inward));
            };
            if (!free.containsAll(access)) continue;
            if (use != Use.BED && use != Use.DINING && air(q.offset(wall))) continue;
            if (!connectedWithout(cells)) continue;
            free.removeAll(cells);
            keep.addAll(access);
            switch (use) {
                case BED -> {
                    var bed = Blocks.WHITE_BED.getDefaultState().with(Properties.HORIZONTAL_FACING,wall);
                    out.add(new PlannedBlock(q,bed.with(Properties.BED_PART,BedPart.FOOT)));
                    out.add(new PlannedBlock(p,bed.with(Properties.BED_PART,BedPart.HEAD)));
                }
                case KITCHEN -> {
                    out.add(new PlannedBlock(p,Blocks.FURNACE.getDefaultState().with(Properties.HORIZONTAL_FACING,inward)));
                    out.add(new PlannedBlock(q,Blocks.BARREL.getDefaultState().with(Properties.FACING,inward)));
                }
                case SOFA -> {
                    out.add(new PlannedBlock(p,seat(wall)));
                    out.add(new PlannedBlock(q,seat(wall)));
                }
                case DINING -> {
                    out.add(new PlannedBlock(p,Blocks.STRIPPED_OAK_WOOD.getDefaultState()));
                    out.add(new PlannedBlock(q,seat(right)));
                    out.add(new PlannedBlock(r,seat(right.getOpposite())));
                }
            }
            return use == Use.KITCHEN ? access.getFirst() : p;
        }
        return null;
    }

    private static BlockState seat(Direction back) {
        return Blocks.SPRUCE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING,back);
    }

    private Map<BlockPos,Integer> walkingDistance(BlockPos start) {
        var distance = new HashMap<BlockPos,Integer>();
        var queue = new ArrayDeque<BlockPos>();
        distance.put(start,0);
        queue.add(start);
        while (!queue.isEmpty()) {
            var pos = queue.remove();
            for (var dir : Direction.Type.HORIZONTAL) {
                var next = pos.offset(dir);
                if (free.contains(next) && distance.putIfAbsent(next,distance.get(pos)+1)==null)
                    queue.add(next);
            }
        }
        return distance;
    }

    private boolean connectedWithout(List<BlockPos> cells) {
        var remaining = new HashSet<>(free);
        remaining.removeAll(cells);
        if (remaining.isEmpty()) return false;
        var queue = new ArrayDeque<BlockPos>();
        queue.add(remaining.iterator().next());
        while (!queue.isEmpty()) {
            var pos = queue.remove();
            if (remaining.remove(pos))
                for (var dir : Direction.Type.HORIZONTAL) queue.add(pos.offset(dir));
        }
        return remaining.isEmpty();
    }
}
