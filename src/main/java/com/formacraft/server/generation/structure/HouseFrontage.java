package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

final class HouseFrontage {
    private HouseFrontage() {}

    private static BlockPos entranceCenter(BlockPos origin, HouseGenerationContext ctx) {
        var front = ctx.doorSide();
        boolean ns = front.getAxis() == Direction.Axis.Z;
        return origin.add(ns ? ctx.width()/2 : front == Direction.WEST ? 0 : ctx.width()-1,
                0, !ns ? ctx.depth()/2 : front == Direction.NORTH ? 0 : ctx.depth()-1);
    }

    static void clearApproach(List<PlannedBlock> blocks, int decorStart, BlockPos origin, HouseGenerationContext ctx) {
        var front = ctx.doorSide();
        boolean ns = front.getAxis() == Direction.Axis.Z;
        var middle = entranceCenter(origin, ctx);
        if (ctx.hasDoor()) {
            int first = 1 - ctx.doorWidth();
            // A portal may frame the leaves but must never replace a leaf or its approach.
            blocks.subList(decorStart,blocks.size()).removeIf(change -> {
                var delta = change.getPos().subtract(middle);
                int along = ns ? delta.getX() : delta.getZ();
                int out = delta.getX()*front.getOffsetX()+delta.getZ()*front.getOffsetZ();
                return along >= first && along <= 0 && out >= 0 && out <= 2
                        && delta.getY() >= 1 && delta.getY() <= 2;
            });
        }
    }

    static int addBalcony(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx,
                          int roofStart, int roofEnd) {
        if (!ctx.requestsBalcony()) return 0;
        var front = ctx.doorSide();
        boolean ns = front.getAxis() == Direction.Axis.Z;
        var axis = ns ? Direction.EAST : Direction.SOUTH;
        var middle = entranceCenter(origin, ctx);
        int rise = ctx.floorHeight();
        var sill = middle.up(rise);
        var inside = sill.offset(front.getOpposite());
        int span = ns ? ctx.width() : ctx.depth();
        int preferredRadius = span >= 19 ? 3 : 2;
        var cells = new HashMap<BlockPos,BlockState>();
        // Include clearance writes: replacing a cornice with air also cuts the roof.
        var roofCells = new HashSet<BlockPos>();
        for (int k=0; k<blocks.size(); k++) {
            var change = blocks.get(k);
            var pos = change.getPos();
            if (k >= roofStart && k < roofEnd && pos.getY() <= sill.getY() + 2
                    && Math.abs(pos.getX() - sill.getX()) <= preferredRadius
                    && Math.abs(pos.getZ() - sill.getZ()) <= preferredRadius) {
                if (change.getTargetState().isAir()) roofCells.remove(pos);
                else roofCells.add(pos);
            }
            if (pos.getManhattanDistance(sill)<=3 || pos.getManhattanDistance(middle)<=5) cells.put(pos,change.getTargetState());
        }
        var air = Blocks.AIR.getDefaultState();
        if (!cells.getOrDefault(inside,air).isFullCube(EmptyBlockView.INSTANCE,inside)
                || !cells.getOrDefault(inside.up(),air).isAir()
                || !cells.getOrDefault(inside.up(2),air).isAir()) return 0;

        // Reuse the paired porch posts only when both were actually generated.
        boolean porch = ctx.hasDoor() && ctx.profile() != null && ctx.profile().details() != null
                && ctx.profile().details().portalStyle != null;
        int left = -ctx.doorWidth();
        for (int i : new int[]{left, 1}) {
            var base = middle.offset(axis,i).offset(front);
            for (int y=1;y<=2;y++)
                porch &= ctx.materials().trim().equals(cells.get(base.up(y)));
        }

        for (int radius = preferredRadius; radius >= 2; radius--) {
            var pending = balcony(ctx, sill, axis, porch, radius);
            if (pending.isEmpty() || pending.stream().anyMatch(c -> roofCells.contains(c.getPos()))) continue;
            blocks.addAll(pending);
            return radius;
        }
        return 0;
    }

    private static List<PlannedBlock> balcony(HouseGenerationContext ctx, BlockPos sill,
                                              Direction axis, boolean porch, int radius) {
        var pending = new ArrayList<PlannedBlock>();
        var front = ctx.doorSide();
        var air = Blocks.AIR.getDefaultState();
        int rise = ctx.floorHeight();
        int left = -ctx.doorWidth();
        var deck = ctx.materials().floor();
        if (!deck.isFullCube(EmptyBlockView.INSTANCE,sill)) deck = Blocks.OAK_PLANKS.getDefaultState();
        pending.add(new PlannedBlock(sill,deck));
        for (int y=1;y<=2;y++) {
            var door = HouseGeneratorUtils.withDoorState(ctx.materials().door(),
                    y==1 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER,false,front);
            pending.add(new PlannedBlock(sill.up(y),door));
        }
        for (int i=-radius;i<=radius;i++) for (int j=1;j<=2;j++) {
            var pos = sill.offset(axis,i).offset(front,j);
            if (ctx.world()!=null) {
                for (int y=0;y<=2;y++) if (!ctx.world().isAir(pos.up(y))) return List.of();
            }
            pending.add(new PlannedBlock(pos,deck));
            boolean edge = j==2 || Math.abs(i)==radius;
            pending.add(new PlannedBlock(pos.up(),edge ? railing(front,axis,i,j,radius) : air));
            pending.add(new PlannedBlock(pos.up(2),air));
            if (j==1 && (porch ? i==left || i==1 : Math.abs(i)==radius)) {
                var base = pos.down(rise);
                if (!porch) pending.add(new PlannedBlock(base,ctx.materials().foundation()));
                var post = porch ? ctx.materials().trim() : ctx.materials().pillar();
                for (int y=porch ? 3 : 1; y<rise; y++) pending.add(new PlannedBlock(base.up(y),post));
            }
        }
        return pending.stream().allMatch(c -> BuildConstraintContext.allow(c.getPos())) ? pending : List.of();
    }

    private static BlockState railing(Direction front, Direction axis, int i, int j, int radius) {
        var rail = Blocks.OAK_FENCE.getDefaultState();
        if (j==2 && i<radius) rail = connect(rail,axis);
        if (j==2 && i>-radius) rail = connect(rail,axis.getOpposite());
        if (Math.abs(i)==radius) rail = connect(rail,j==1 ? front : front.getOpposite());
        return rail;
    }

    private static BlockState connect(BlockState rail, Direction side) {
        return rail.with(switch (side) {
            case NORTH -> Properties.NORTH;
            case SOUTH -> Properties.SOUTH;
            case EAST -> Properties.EAST;
            case WEST -> Properties.WEST;
            default -> throw new IllegalArgumentException("Vertical railing");
        },true);
    }

    static void courtyard(List<PlannedBlock> blocks, BlockPos origin, HouseGenerationContext ctx) {
        var court = ctx.layoutInfo().courtyard();
        if (!court.enabled()) return;
        var pending = new ArrayList<PlannedBlock>();
        int midX = (court.x0()+court.x1())/2;
        int midZ = (court.z0()+court.z1())/2;
        for (int x=court.x0(); x<=court.x1(); x++) for (int z=court.z0(); z<=court.z1(); z++) {
            var pos = origin.add(x,0,z);
            boolean corner = (x==court.x0() || x==court.x1()) && (z==court.z0() || z==court.z1());
            boolean path = x==midX || z==midZ || x==ctx.width()/2 || z==ctx.depth()/2;
            boolean planter = corner && !path;
            var surface = planter ? Blocks.MOSS_BLOCK : path ? Blocks.SMOOTH_STONE : Blocks.ANDESITE;
            pending.add(new PlannedBlock(pos,surface.getDefaultState()));
            if (planter) pending.add(new PlannedBlock(pos.up(),Blocks.AZURE_BLUET.getDefaultState()));
        }
        if (pending.stream().allMatch(c -> BuildConstraintContext.allow(c.getPos()))) blocks.addAll(pending);
    }
}
