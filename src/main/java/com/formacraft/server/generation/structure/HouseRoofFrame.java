package com.formacraft.server.generation.structure;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Local coordinates: i follows the ridge, j follows the completed tie beams. */
record HouseRoofFrame(BlockPos base, boolean alongX, int span, int length, BitSet ties) {
    private BlockPos at(int i, int j, int y) {
        return base.add(alongX ? i : j, y, alongX ? j : i);
    }

    void complete(List<PlannedBlock> blocks, int shellStart, HouseGenerationContext ctx) {
        var timber = ctx.materials().pillar();
        if (!timber.isFullCube(EmptyBlockView.INSTANCE, base)) return;
        var shell = new HashMap<BlockPos, BlockState>();
        for (int k = shellStart; k < blocks.size(); k++) {
            var change = blocks.get(k);
            var pos = change.getPos();
            if (pos.getY() < base.getY()) continue;
            if (change.getTargetState().isAir()) shell.remove(pos);
            else shell.put(pos, change.getTargetState());
        }

        // Measure below the actual roof backing, excluding the closure course at y=0.
        int center = (span - 1) / 2;
        int ridge = clearHeight(shell, length / 2, center);
        if (ridge < 4) return;
        int side = 1;
        while (side < center && clearHeight(shell, length / 2, side) < 2) side++;
        if (side >= center) return;
        int gold = clearHeight(shell, length / 2, side);
        if (gold + 2 > ridge) return;

        var cross = HouseRoofGenerator.horizontalMember(timber, alongX ? Direction.Axis.Z : Direction.Axis.X);
        var purlin = HouseRoofGenerator.horizontalMember(timber, alongX ? Direction.Axis.X : Direction.Axis.Z);
        var post = HouseRoofGenerator.horizontalMember(timber, Direction.Axis.Y);
        // An even span has two ridge cells. An odd one has just one.
        var lines = new LinkedHashMap<Integer, Integer>();
        lines.put(side, gold);
        lines.put(span-1-side, gold);
        lines.put(center, ridge);
        lines.put(span-1-center, ridge);

        int previous = -1;
        Map<BlockPos,BlockState> previousBent = Map.of();
        var frame = new LinkedHashMap<BlockPos,BlockState>();
        for (int i = 1; i < length - 1; i++) {
            if (!clearSection(shell, lines, i)) {
                previous = -1;
                continue;
            }
            if (!ties.get(i)) continue;

            // Build from the tie upward. Only the two post feet replace roof closure blocks.
            var bent = new LinkedHashMap<BlockPos,BlockState>();
            for (int j : new int[]{side, span-1-side}) {
                for (int y = 0; y < gold-1; y++) bent.put(at(i,j,y), post);
            }
            for (int j = side; j < span-side; j++) bent.put(at(i,j,gold-1), cross);
            for (int j = center; j <= span-1-center; j++) {
                for (int y = gold; y < ridge; y++) bent.put(at(i,j,y), post);
            }
            if (!fitsBent(shell, bent, ctx.materials().roof())) {
                previous = -1;
                continue;
            }

            // Commit only spans with a complete bearing frame at both ends.
            if (previous >= 0) {
                frame.putAll(previousBent);
                frame.putAll(bent);
                for (int k = previous; k <= i; k++) {
                    for (var line : lines.entrySet())
                        frame.put(at(k,line.getKey(),line.getValue()), purlin);
                }
            }
            previous = i;
            previousBent = bent;
        }
        frame.forEach((pos,state) -> blocks.add(new PlannedBlock(pos,state)));
    }

    private boolean fitsBent(Map<BlockPos,BlockState> shell, Map<BlockPos,BlockState> bent, BlockState roof) {
        for (var pos : bent.keySet()) {
            if (!BuildConstraintContext.allow(pos)) return false;
            if (pos.getY() == base.getY()) {
                if (!roof.equals(shell.get(pos))) return false;
            } else if (shell.containsKey(pos)) return false;
        }
        return true;
    }

    private boolean clearSection(Map<BlockPos,BlockState> shell, Map<Integer,Integer> lines, int i) {
        for (var line : lines.entrySet()) {
            int j = line.getKey(), y = line.getValue();
            var pos = at(i,j,y);
            if (clearHeight(shell,i,j) != y || !BuildConstraintContext.allow(pos)
                    || !BuildConstraintContext.allow(pos.up())) return false;
        }
        return true;
    }

    private int clearHeight(Map<BlockPos,BlockState> shell, int i, int j) {
        for (int y = 1; y <= 8; y++) {
            if (shell.containsKey(at(i,j,y))) return y-1;
        }
        return -1;
    }
}
