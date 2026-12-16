package com.formacraft.server.terrain;

import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.build.Footprint;
import com.formacraft.server.build.BuildConstraintContext;
import com.formacraft.server.build.BuildReportContext;
import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * TerrainFit:
 * Local, per-building terrain adaptation utilities.
 * <p>
 * Philosophy:
 * - Default to "顺地而建": do not flatten a whole area.
 * - Each unit may choose a local placement Y based on its own footprint sampling.
 * <p>
 * v1:
 * - Snap origin Y towards median terrain height within footprint bounds (clamped delta).
 */
public final class TerrainFit {
    private TerrainFit() {}

    public record FootprintAnalysis(int minY, int maxY, int medianY, int range) {}

    public static FootprintAnalysis analyze(ServerWorld world, BlockPos center, int width, int depth) {
        if (world == null || center == null) return new FootprintAnalysis(64, 64, 64, 0);
        int w = Math.max(3, width);
        int d = Math.max(3, depth);
        int halfW = w / 2;
        int halfD = d / 2;
        BlockPos min = new BlockPos(center.getX() - halfW, 0, center.getZ() - halfD);
        BlockPos max = new BlockPos(center.getX() + halfW, 0, center.getZ() + halfD);

        List<Integer> heights = TerrainSampling.sampleHeights(world, min, max);
        if (heights.isEmpty()) return new FootprintAnalysis(center.getY(), center.getY(), center.getY(), 0);

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int y : heights) {
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        int median = TerrainSampling.medianHeight(heights);
        return new FootprintAnalysis(minY, maxY, median, Math.max(0, maxY - minY));
    }

    public static FootprintAnalysis analyze(ServerWorld world, List<BlockPos> footprint) {
        if (world == null || footprint == null || footprint.isEmpty()) return new FootprintAnalysis(64, 64, 64, 0);
        List<Integer> heights = new ArrayList<>(footprint.size());
        for (BlockPos p : footprint) {
            if (p == null) continue;
            var y = TerrainSampling.placementYIfReady(world, p.getX(), p.getZ());
            if (y.isEmpty()) {
                TerrainSampling.noteUnloadedColumn();
                continue;
            }
            heights.add(y.getAsInt());
        }
        if (heights.isEmpty()) return new FootprintAnalysis(64, 64, 64, 0);

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int y : heights) {
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        int median = TerrainSampling.medianHeight(heights);
        return new FootprintAnalysis(minY, maxY, median, Math.max(0, maxY - minY));
    }

    public static int averageFootprintHeight(ServerWorld world, BlockPos center, int width, int depth) {
        if (world == null || center == null) return 64;
        int w = Math.max(3, width);
        int d = Math.max(3, depth);
        int halfW = w / 2;
        int halfD = d / 2;
        BlockPos min = new BlockPos(center.getX() - halfW, 0, center.getZ() - halfD);
        BlockPos max = new BlockPos(center.getX() + halfW, 0, center.getZ() + halfD);
        List<Integer> heights = TerrainSampling.sampleHeights(world, min, max);
        return TerrainSampling.averageHeight(heights);
    }

    public static int averageFootprintHeight(ServerWorld world, List<BlockPos> footprint) {
        if (world == null || footprint == null || footprint.isEmpty()) return 64;
        List<Integer> heights = new ArrayList<>(footprint.size());
        for (BlockPos p : footprint) {
            if (p == null) continue;
            var y = TerrainSampling.placementYIfReady(world, p.getX(), p.getZ());
            if (y.isEmpty()) {
                TerrainSampling.noteUnloadedColumn();
                continue;
            }
            heights.add(y.getAsInt());
        }
        return TerrainSampling.averageHeight(heights);
    }

    /**
     * Compute a snapped origin for a building footprint.
     * Uses average terrain height + 1 (place on top of ground), then clamps delta to avoid extreme moves.
     */
    public static BlockPos snapOrigin(ServerWorld world, BlockPos origin, int width, int depth) {
        FootprintAnalysis a = analyze(world, origin, width, depth);
        // "依地形调整"默认：平均高度更符合群体建筑/道路的整体观感（不会被极端点位拉偏太多）
        int desired = (a.minY == a.maxY) ? (a.medianY + 1) : (averageFootprintHeight(world, origin, width, depth) + 1);

        int dy = desired - origin.getY();
        // Conservative clamp: avoid burying buildings too deep; allow lifting a bit more.
        int clamped = Math.max(-4, Math.min(8, dy));
        if (clamped == 0) return origin;
        BuildReportContext.addTerrainSnapDy(clamped);
        return origin.add(0, clamped, 0);
    }

    public static BlockPos snapOrigin(ServerWorld world, BlockPos origin, BuildingSpec spec) {
        if (spec == null || spec.getFootprint() == null) return origin;
        List<BlockPos> footprint = TerrainAdaptationEngine.resolveFootprintPositions(spec, origin, true);
        if (!footprint.isEmpty()) {
            FootprintAnalysis a = analyze(world, footprint);
            int desired = (a.minY == a.maxY) ? (a.medianY + 1) : (averageFootprintHeight(world, footprint) + 1);

            int dy = desired - origin.getY();
            int clamped = Math.max(-4, Math.min(8, dy));
            if (clamped == 0) return origin;
            BuildReportContext.addTerrainSnapDy(clamped);
            return origin.add(0, clamped, 0);
        }
        Footprint fp = spec.getFootprint();
        return snapOrigin(world, origin, fp.getWidth(), fp.getDepth());
    }

    /**
     * ADAPTIVE terrain pad (v1):
     * - local, small modifications within footprint:
     *   - fill air/water/lava up to targetY using fill material
     *   - clear obvious obstacles above targetY (logs/leaves/vines/plants) to keep the placement clean
     * <p>
     * This intentionally avoids "整片平整" and only touches the unit area.
     */
    public static List<PlannedBlock> adaptivePad(ServerWorld world,
                                                 BlockPos origin,
                                                 int width,
                                                 int depth,
                                                 int targetY,
                                                 BlockState fill) {
        return adaptivePad(world, origin, width, depth, targetY, fill, 2, 6);
    }

    public static List<PlannedBlock> adaptivePad(ServerWorld world,
                                                 BlockPos origin,
                                                 int width,
                                                 int depth,
                                                 int targetY,
                                                 BlockState fill,
                                                 int padDepth,
                                                 int clearHeight) {
        return adaptivePad(world, origin, width, depth, targetY, fill, padDepth, clearHeight, true, true);
    }

    public static List<PlannedBlock> adaptivePad(ServerWorld world,
                                                 BlockPos origin,
                                                 int width,
                                                 int depth,
                                                 int targetY,
                                                 BlockState fill,
                                                 int padDepth,
                                                 int clearHeight,
                                                 boolean allowWaterEdit,
                                                 boolean allowLavaEdit) {
        if (world == null || origin == null) return List.of();
        int w = Math.max(3, width);
        int d = Math.max(3, depth);
        int halfW = w / 2;
        int halfD = d / 2;
        BlockState fillState = (fill != null) ? fill : Blocks.COBBLESTONE.getDefaultState();
        int pad = Math.max(0, Math.min(6, padDepth));
        int clear = Math.max(0, Math.min(16, clearHeight));
        int deckY = com.formacraft.server.world.WorldBuildBounds.clampY(world, targetY);

        List<PlannedBlock> out = new ArrayList<>(Math.max(256, w * d * 6));
        int fillCount = 0;
        int clearCount = 0;

        // Fill a shallow pad (targetY-2..targetY), only if currently empty/fluids.
        for (int x = origin.getX() - halfW; x <= origin.getX() + halfW; x++) {
            for (int z = origin.getZ() - halfD; z <= origin.getZ() + halfD; z++) {
                if (!TerrainSampling.isColumnReady(world, x, z)) {
                    TerrainSampling.noteUnloadedColumn();
                    continue;
                }
                int[] fillRange = com.formacraft.server.world.WorldBuildBounds.clampYRange(world, deckY - pad, deckY);
                for (int y = fillRange[0]; y <= fillRange[1]; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!BuildConstraintContext.allow(p)) continue;
                    BlockState cur = world.getBlockState(p);
                    boolean isAir = cur.isAir();
                    boolean isWater = cur.getBlock() == Blocks.WATER;
                    boolean isLava = cur.getBlock() == Blocks.LAVA;
                    if (isAir
                            || (allowWaterEdit && isWater)
                            || (allowLavaEdit && isLava)) {
                        out.add(new PlannedBlock(p, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                        fillCount++;
                    }
                }

                // Complete deck at targetY — dirt/stone/grass must not remain as holes under the base.
                BlockPos surface = new BlockPos(x, deckY, z);
                if (BuildConstraintContext.allow(surface)) {
                    BlockState cur = world.getBlockState(surface);
                    if (!cur.isAir() && cur.getFluidState().isEmpty() && !isProtectedFromTerrainOverwrite(cur)) {
                        out.add(new PlannedBlock(surface, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                        fillCount++;
                    }
                }

                // Clear obstacles above pad (targetY+1..targetY+clearHeight)
                int[] clearRange = com.formacraft.server.world.WorldBuildBounds.clampYRange(world, deckY + 1, deckY + clear);
                for (int y = clearRange[0]; y <= clearRange[1]; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!BuildConstraintContext.allow(p)) continue;
                    BlockState cur = world.getBlockState(p);
                    if (!cur.isAir() && !isProtectedFromTerrainOverwrite(cur)
                            && (isObstacle(cur) || y <= deckY + Math.min(2, clear))) {
                        out.add(new PlannedBlock(p, Blocks.AIR.getDefaultState(), com.formacraft.common.build.GeometrySource.generated("terrain_clearance")));
                        clearCount++;
                    }
                }
            }
        }

        if (fillCount > 0 || clearCount > 0) {
            BuildReportContext.addTerrainPad(fillCount, clearCount);
        }
        return out;
    }

    public static List<PlannedBlock> adaptivePad(ServerWorld world,
                                                 List<BlockPos> footprint,
                                                 int targetY,
                                                 BlockState fill,
                                                 int padDepth,
                                                 int clearHeight,
                                                 boolean allowWaterEdit,
                                                 boolean allowLavaEdit) {
        if (world == null) return List.of();
        return adaptivePadOnTerrain(world::getBlockState, footprint, targetY, fill, padDepth, clearHeight, allowWaterEdit, allowLavaEdit);
    }

    static List<PlannedBlock> adaptivePadOnTerrain(java.util.function.Function<BlockPos, BlockState> terrain,
                                                  List<BlockPos> footprint, int targetY, BlockState fill,
                                                  int padDepth, int clearHeight, boolean allowWaterEdit, boolean allowLavaEdit) {
        if (footprint == null || footprint.isEmpty()) return List.of();
        BlockState fillState = (fill != null) ? fill : Blocks.COBBLESTONE.getDefaultState();
        int pad = Math.max(0, Math.min(6, padDepth));
        int clear = Math.max(0, Math.min(16, clearHeight));

        List<PlannedBlock> out = new ArrayList<>(Math.max(256, footprint.size() * 4));
        int fillCount = 0;
        int clearCount = 0;

        for (BlockPos base : footprint) {
            if (base == null) continue;
            int x = base.getX();
            int z = base.getZ();
            for (int y = targetY - pad; y <= targetY; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (!BuildConstraintContext.allow(p)) continue;
                BlockState cur = terrain.apply(p);
                boolean isAir = cur.isAir();
                boolean isWater = cur.getBlock() == Blocks.WATER;
                boolean isLava = cur.getBlock() == Blocks.LAVA;
                if (isAir
                        || (allowWaterEdit && isWater)
                        || (allowLavaEdit && isLava)) {
                    out.add(new PlannedBlock(p, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                    fillCount++;
                }
            }

            // Pad surface must be a complete deck: replace dirt/stone/grass, not containers/bedrock.
            BlockPos surface = new BlockPos(x, targetY, z);
            if (BuildConstraintContext.allow(surface)) {
                BlockState cur = terrain.apply(surface);
                if (!cur.isAir() && cur.getFluidState().isEmpty() && !isProtectedFromTerrainOverwrite(cur)) {
                    out.add(new PlannedBlock(surface, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                    fillCount++;
                }
            }

            for (int y = targetY + 1; y <= targetY + clear; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (!BuildConstraintContext.allow(p)) continue;
                BlockState cur = terrain.apply(p);
                if (!cur.isAir() && !isProtectedFromTerrainOverwrite(cur)
                        && (isObstacle(cur) || y <= targetY + Math.min(2, clear))) {
                    // Clear plants always; also shave low dirt mounds immediately above the deck.
                    out.add(new PlannedBlock(p, Blocks.AIR.getDefaultState(), com.formacraft.common.build.GeometrySource.generated("terrain_clearance")));
                    clearCount++;
                }
            }
        }

        if (fillCount > 0 || clearCount > 0) {
            BuildReportContext.addTerrainPad(fillCount, clearCount);
        }
        return out;
    }

    /**
     * Balanced pad (earthwork): cut/fill to targetY within footprint.
     * - fill columns below targetY with foundation material (limited by padDepth)
     * - cut columns above targetY down to targetY (limited by clearHeight)
     * - clear vegetation in the footprint
     */
    public static List<PlannedBlock> balancedPad(ServerWorld world,
                                                 BlockPos origin,
                                                 int width,
                                                 int depth,
                                                 int targetY,
                                                 BlockState fill,
                                                 int padDepth,
                                                 int clearHeight,
                                                 boolean allowWaterEdit,
                                                 boolean allowLavaEdit) {
        if (world == null || origin == null) return List.of();
        int w = Math.max(3, width);
        int d = Math.max(3, depth);
        int halfW = w / 2;
        int halfD = d / 2;
        BlockState fillState = (fill != null) ? fill : Blocks.COBBLESTONE.getDefaultState();
        int pad = Math.max(0, Math.min(8, padDepth));
        int clear = Math.max(0, Math.min(24, clearHeight));
        int deckY = com.formacraft.server.world.WorldBuildBounds.clampY(world, targetY);

        List<PlannedBlock> out = new ArrayList<>(Math.max(256, w * d * 6));
        int fillCount = 0;
        int clearCount = 0;

        for (int x = origin.getX() - halfW; x <= origin.getX() + halfW; x++) {
            for (int z = origin.getZ() - halfD; z <= origin.getZ() + halfD; z++) {
                var topOpt = TerrainSampling.placementYIfReady(world, x, z);
                if (topOpt.isEmpty()) {
                    TerrainSampling.noteUnloadedColumn();
                    continue;
                }
                int topY = topOpt.getAsInt();

                if (topY <= deckY) {
                    // Heightmap topY is the first air cell, not the top solid cell.
                    int fillStart = padFillStart(topY, deckY, pad);
                    int[] fillRange = com.formacraft.server.world.WorldBuildBounds.clampYRange(world, fillStart, deckY);
                    for (int y = fillRange[0]; y <= fillRange[1]; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (!BuildConstraintContext.allow(p)) continue;
                        BlockState cur = world.getBlockState(p);
                        boolean isAir = cur.isAir();
                        boolean isWater = cur.getBlock() == Blocks.WATER;
                        boolean isLava = cur.getBlock() == Blocks.LAVA;
                        if (isAir
                                || (allowWaterEdit && isWater)
                                || (allowLavaEdit && isLava)) {
                            out.add(new PlannedBlock(p, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                            fillCount++;
                        }
                    }
                } else if (topY > deckY) {
                    int[] clearRange = com.formacraft.server.world.WorldBuildBounds.clampYRange(
                            world, deckY + 1, Math.min(topY, deckY + clear));
                    for (int y = clearRange[0]; y <= clearRange[1]; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (!BuildConstraintContext.allow(p)) continue;
                        BlockState cur = world.getBlockState(p);
                        if (!cur.isAir() && !isProtectedFromTerrainOverwrite(cur)) {
                            out.add(new PlannedBlock(p, Blocks.AIR.getDefaultState(), com.formacraft.common.build.GeometrySource.generated("terrain_clearance")));
                            clearCount++;
                        }
                    }
                }

                // Complete deck at targetY — dirt/stone/grass must not remain as holes under the base.
                BlockPos surface = new BlockPos(x, deckY, z);
                if (BuildConstraintContext.allow(surface)) {
                    BlockState cur = world.getBlockState(surface);
                    if (!cur.isAir() && cur.getFluidState().isEmpty() && !isProtectedFromTerrainOverwrite(cur)) {
                        out.add(new PlannedBlock(surface, fillState, com.formacraft.common.build.GeometrySource.generated("terrain")));
                        fillCount++;
                    }
                }

                // Always clear vegetation right above targetY; also shave low dirt mounds.
                int[] vegRange = com.formacraft.server.world.WorldBuildBounds.clampYRange(
                        world, deckY + 1, deckY + Math.max(1, clear));
                for (int y = vegRange[0]; y <= vegRange[1]; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!BuildConstraintContext.allow(p)) continue;
                    BlockState cur = world.getBlockState(p);
                    if (!cur.isAir() && !isProtectedFromTerrainOverwrite(cur)
                            && (isObstacle(cur) || y <= deckY + Math.min(2, clear))) {
                        out.add(new PlannedBlock(p, Blocks.AIR.getDefaultState(), com.formacraft.common.build.GeometrySource.generated("terrain_clearance")));
                        clearCount++;
                    }
                }
            }
        }

        if (fillCount > 0 || clearCount > 0) {
            BuildReportContext.addTerrainPad(fillCount, clearCount);
        }
        return out;
    }

    /**
     * D-02: Never overwrite or clear containers/block entities (chests, furnaces, shulkers, signs)
     * or indestructible/technical blocks (bedrock, barriers, portals, command blocks, spawners)
     * during automatic terrain pad earthwork.
     */
    public static boolean isProtectedFromTerrainOverwrite(BlockState state) {
        if (state == null || state.isAir()) return false;
        if (state.hasBlockEntity()) return true;
        return state.isOf(Blocks.BEDROCK)
                || state.isOf(Blocks.BARRIER)
                || state.isOf(Blocks.END_PORTAL_FRAME)
                || state.isOf(Blocks.END_PORTAL)
                || state.isOf(Blocks.NETHER_PORTAL)
                || state.isOf(Blocks.SPAWNER)
                || state.isOf(Blocks.COMMAND_BLOCK)
                || state.isOf(Blocks.REPEATING_COMMAND_BLOCK)
                || state.isOf(Blocks.CHAIN_COMMAND_BLOCK);
    }

    static int padFillStart(int firstAirY, int targetY, int padDepth) {
        return Math.max(firstAirY, targetY - padDepth);
    }

    private static boolean isObstacle(BlockState state) {
        // Clear natural clutter above the pad; grass_block at the pad surface is replaced by fill.
        if (state == null || state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.isOf(Blocks.GRASS_BLOCK)) return true;
        var block = state.getBlock();
        if (block instanceof net.minecraft.block.PlantBlock
                || block instanceof net.minecraft.block.LeavesBlock
                || block instanceof net.minecraft.block.SugarCaneBlock
                || block instanceof net.minecraft.block.CactusBlock
                || block instanceof net.minecraft.block.BambooBlock
                || block instanceof net.minecraft.block.SnowBlock
                || state.isOf(Blocks.VINE)
                || state.isOf(Blocks.MOSS_CARPET)
                || state.isOf(Blocks.BROWN_MUSHROOM)
                || state.isOf(Blocks.RED_MUSHROOM)) {
            return true;
        }
        // Common logs (LeavesBlock already covers foliage).
        return state.isOf(Blocks.OAK_LOG) || state.isOf(Blocks.SPRUCE_LOG) || state.isOf(Blocks.BIRCH_LOG)
                || state.isOf(Blocks.JUNGLE_LOG) || state.isOf(Blocks.ACACIA_LOG) || state.isOf(Blocks.DARK_OAK_LOG)
                || state.isOf(Blocks.MANGROVE_LOG) || state.isOf(Blocks.CHERRY_LOG);
    }
}


