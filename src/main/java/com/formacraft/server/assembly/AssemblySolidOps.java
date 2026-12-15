package com.formacraft.server.assembly;

import com.formacraft.common.build.PlannedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Solid/polygon/roof assembly ops extracted from {@link MetaAssemblyEngine}.
 */
public final class AssemblySolidOps {
    public static final int MAX_POLYGON_VERTICES = 256;

    private AssemblySolidOps() {}

    public interface Adapter {
        void put(List<PlannedBlock> out, MetaAssemblyEngine.Context ctx, BlockPos origin, int x, int y, int z, BlockState state);
        BlockState pick(MetaAssemblyEngine.Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback);
        int i(Object v, int def);
        double d(Object v, double def);
        double clamp(double v, double min, double max);
        boolean bool(Object v, boolean def);
        String str(Object v, String def);
        int clamp(int v, int min, int max);
    }

    public static void applyExtrudePolygon(List<PlannedBlock> out,
                                           MetaAssemblyEngine.Context ctx,
                                           BlockPos origin,
                                           Map<String, Object> op,
                                           Adapter adapter) {
        int h = adapter.clamp(adapter.i(op.get("h"), adapter.i(op.get("height"), 12)), 1, 255);
        boolean hollow = adapter.bool(op.get("hollow"), false);
        int thickness = adapter.clamp(adapter.i(op.get("thickness"), 1), 1, 16);

        List<int[]> pts = new ArrayList<>();
        String shape = adapter.str(op.get("shape"), "RECT").trim().toUpperCase(Locale.ROOT);
        if ("RECT".equals(shape)) {
            int w = adapter.clamp(adapter.i(op.get("w"), 11), 1, 255);
            int d = adapter.clamp(adapter.i(op.get("d"), 11), 1, 255);
            int hx = w / 2;
            int hz = d / 2;
            pts.add(new int[]{-hx, -hz});
            pts.add(new int[]{hx, -hz});
            pts.add(new int[]{hx, hz});
            pts.add(new int[]{-hx, hz});
        } else {
            Object pointsObj = op.get("points");
            int badPoints = 0;
            if (pointsObj instanceof List<?> list) {
                for (Object p : list) {
                    if (p instanceof Map<?, ?> pm && pm.get("x") != null && pm.get("z") != null) {
                        Integer px = AssemblyValueParser.asInt(pm.get("x"));
                        Integer pz = AssemblyValueParser.asInt(pm.get("z"));
                        if (px == null || pz == null) {
                            badPoints++;
                            continue;
                        }
                        pts.add(new int[]{px, pz});
                    } else {
                        badPoints++;
                    }
                }
            }
            if (badPoints > 0) {
                AssemblyCompileDiagnostics.addSoftWarning(
                        "EXTRUDE_POLYGON_BAD_POINT",
                        "EXTRUDE_POLYGON 跳过 " + badPoints + " 个无效多边形顶点",
                        "EXTRUDE_POLYGON", "points");
            }
            if (pts.size() < 3) return;
            // R5-03: Cap polygon vertex count before O(bbox_cells * vertices) pointInPolyXZ scan.
            if (pts.size() > MAX_POLYGON_VERTICES) {
                throw com.formacraft.common.dsl.FbdException.budget(
                        "geometry", null, "ops[].EXTRUDE_POLYGON", "polygon_vertices",
                        MAX_POLYGON_VERTICES, pts.size());
            }
        }

        BlockState solid = adapter.pick(ctx, op, "material", "PRIMARY_STRUCTURE", 0xA55401L, Blocks.STONE_BRICKS.getDefaultState());
        BlockState wall = adapter.pick(ctx, op, "wall", "WALL_BASE", 0xA55402L, solid);

        int[] bb = bounds(pts);
        int xMin = bb[0], xMax = bb[1], zMin = bb[2], zMax = bb[3];
        // D3-01: Enforce bounding-box scan budget before iterating XZ cells.
        long wL = (long) xMax - (long) xMin + 1L;
        long dL = (long) zMax - (long) zMin + 1L;
        if (wL <= 0 || dL <= 0 || wL > MetaAssemblyEngine.MAX_SURFACE_GRID_CELLS
                || dL > MetaAssemblyEngine.MAX_SURFACE_GRID_CELLS
                || wL * dL > MetaAssemblyEngine.MAX_SURFACE_GRID_CELLS) {
            long actual = (wL > 0 && dL > 0 && wL <= Long.MAX_VALUE / Math.max(1L, dL)) ? (wL * dL) : Long.MAX_VALUE;
            throw com.formacraft.common.dsl.FbdException.budget(
                    "geometry", null, "ops[].EXTRUDE_POLYGON", "polygon_bbox",
                    MetaAssemblyEngine.MAX_SURFACE_GRID_CELLS, actual);
        }

        for (int x = xMin; x <= xMax; x++) {
            for (int z = zMin; z <= zMax; z++) {
                MetaAssemblyEngine.meterSample(ctx);
                boolean inside = AssemblyProfilePolygonOps.pointInPolyXZ(x, z, pts);
                if (!inside) continue;
                // R5-03: Hoist hollow boundary test out of the Y loop (invariant across Y).
                boolean boundary = false;
                if (hollow) {
                    for (int k = 1; k <= thickness && !boundary; k++) {
                        if (!AssemblyProfilePolygonOps.pointInPolyXZ(x + k, z, pts)
                                || !AssemblyProfilePolygonOps.pointInPolyXZ(x - k, z, pts)
                                || !AssemblyProfilePolygonOps.pointInPolyXZ(x, z + k, pts)
                                || !AssemblyProfilePolygonOps.pointInPolyXZ(x, z - k, pts)) {
                            boundary = true;
                        }
                    }
                }
                BlockState cellState = !hollow ? solid : (boundary ? wall : Blocks.AIR.getDefaultState());
                for (int y = 0; y < h; y++) {
                    adapter.put(out, ctx, origin, x, y, z, cellState);
                }
            }
        }
    }

    public static void applyRoofCover(List<PlannedBlock> out,
                                      MetaAssemblyEngine.Context ctx,
                                      BlockPos origin,
                                      Map<String, Object> op,
                                      Adapter adapter) {
        String type = adapter.str(op.get("type"), "FLAT").trim().toUpperCase(Locale.ROOT);
        int w = adapter.clamp(adapter.i(op.get("w"), 11), 3, 255);
        int d = adapter.clamp(adapter.i(op.get("d"), 11), 3, 255);
        int yBase = adapter.i(op.get("y"), 0);
        int overhang = adapter.clamp(adapter.i(op.get("overhang"), 0), 0, 8);
        int rise = adapter.clamp(adapter.i(op.get("rise"), Math.max(2, Math.min(6, Math.max(w, d) / 6))), 1, 32);
        double curvaturePower = adapter.clamp(adapter.d(op.get("curvaturePower"), adapter.d(op.get("curvature_power"), 1.0)), 0.1, 3.0);
        double cornerLift = adapter.clamp(adapter.d(op.get("cornerLift"), adapter.d(op.get("corner_lift"), 0.0)), 0.0, 2.0);

        BlockState roof = adapter.pick(ctx, op, "roof", "ROOF_TILE", 0xA55501L, Blocks.STONE_BRICK_STAIRS.getDefaultState());
        BlockState slab = adapter.pick(ctx, op, "slab", "FLOOR_SLAB", 0xA55502L, Blocks.SMOOTH_STONE_SLAB.getDefaultState());

        int hx = w / 2;
        int hz = d / 2;
        int x0 = -hx - overhang, x1 = hx + overhang;
        int z0 = -hz - overhang, z1 = hz + overhang;

        if (type.contains("FLAT")) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
                MetaAssemblyEngine.meterSample(ctx); adapter.put(out, ctx, origin, x, yBase, z, slab);
            }
            return;
        }

        boolean hip = type.contains("HIP");
        boolean stairs = roof.getBlock() instanceof StairsBlock;
        // Non-stair roof materials keep the pitched silhouette with full blocks — never silent FLAT.
        boolean ridgeAlongX = w >= d;
        int spanX = x1 - x0, spanZ = z1 - z0;
        int prevInsetX = 0, prevInsetZ = 0;
        for (int step = 0; step < rise; step++) {
            double t = (double) step / Math.max(1, rise - 1);
            double curvedT = Math.pow(t, curvaturePower);
            int y = yBase + (int) Math.round(curvedT * rise);
            int insetX = (int) Math.round(curvedT * spanX / 2);
            int insetZ = (int) Math.round(curvedT * spanZ / 2);
            int xx0 = x0 + (hip || !ridgeAlongX ? insetX : 0);
            int xx1 = x1 - (hip || !ridgeAlongX ? insetX : 0);
            int zz0 = z0 + (hip || ridgeAlongX ? insetZ : 0);
            int zz1 = z1 - (hip || ridgeAlongX ? insetZ : 0);
            if (xx0 > xx1 || zz0 > zz1) break;

            int cornerLiftY = (int) Math.round(cornerLift * (1.0 - Math.abs(t - 0.5) * 2.0));
            BlockState sN = facing(roof, Direction.NORTH, stairs);
            BlockState sS = facing(roof, Direction.SOUTH, stairs);
            BlockState sE = facing(roof, Direction.EAST, stairs);
            BlockState sW = facing(roof, Direction.WEST, stairs);

            // Bridge inset jumps on shallow/curved roofs so slopes do not leave light gaps.
            if (hip || ridgeAlongX) {
                for (int zi = prevInsetZ; zi <= insetZ; zi++) {
                    int za = z0 + zi, zb = z1 - zi;
                    for (int x = xx0; x <= xx1; x++) {
                        MetaAssemblyEngine.meterSample(ctx);
                        int finalY = y + (cornerLiftY > 0 && (x == xx0 || x == xx1) ? cornerLiftY : 0);
                        adapter.put(out, ctx, origin, x, finalY, za, sS);
                        adapter.put(out, ctx, origin, x, finalY, zb, sN);
                    }
                }
            }
            if (hip || !ridgeAlongX) {
                for (int xi = prevInsetX; xi <= insetX; xi++) {
                    int xa = x0 + xi, xb = x1 - xi;
                    for (int z = zz0; z <= zz1; z++) {
                        MetaAssemblyEngine.meterSample(ctx);
                        int finalY = y + (cornerLiftY > 0 && (z == zz0 || z == zz1) ? cornerLiftY : 0);
                        adapter.put(out, ctx, origin, xa, finalY, z, sE);
                        adapter.put(out, ctx, origin, xb, finalY, z, sW);
                    }
                }
            }
            prevInsetX = insetX;
            prevInsetZ = insetZ;
        }

        if (!hip) {
            fillGableEnds(out, ctx, origin, adapter, ridgeAlongX, hx, hz, yBase, rise, curvaturePower, roof);
        }
    }

    /** Close triangular gables on the shell ends (exclude overhang). */
    private static void fillGableEnds(List<PlannedBlock> out, MetaAssemblyEngine.Context ctx, BlockPos origin,
                                      Adapter adapter, boolean ridgeAlongX, int hx, int hz,
                                      int yBase, int rise, double curvaturePower, BlockState roof) {
        if (ridgeAlongX) {
            int half = Math.max(1, hz);
            for (int z = -hz; z <= hz; z++) {
                double u = Math.abs(z) / (double) half;
                int yTop = yBase + (int) Math.round(Math.pow(1.0 - u, curvaturePower) * rise);
                for (int y = yBase; y <= yTop; y++) {
                    for (int xEnd : new int[]{-hx, hx}) {
                        MetaAssemblyEngine.meterSample(ctx);
                        adapter.put(out, ctx, origin, xEnd, y, z, roof);
                    }
                }
            }
        } else {
            int half = Math.max(1, hx);
            for (int x = -hx; x <= hx; x++) {
                double u = Math.abs(x) / (double) half;
                int yTop = yBase + (int) Math.round(Math.pow(1.0 - u, curvaturePower) * rise);
                for (int y = yBase; y <= yTop; y++) {
                    for (int zEnd : new int[]{-hz, hz}) {
                        MetaAssemblyEngine.meterSample(ctx);
                        adapter.put(out, ctx, origin, x, y, zEnd, roof);
                    }
                }
            }
        }
    }

    private static BlockState facing(BlockState roof, Direction direction, boolean stairs) {
        if (!stairs || !roof.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)) return roof;
        return roof.with(net.minecraft.state.property.Properties.HORIZONTAL_FACING, direction);
    }

    private static int[] bounds(List<int[]> pts) {
        int xMin = Integer.MAX_VALUE, xMax = Integer.MIN_VALUE, zMin = Integer.MAX_VALUE, zMax = Integer.MIN_VALUE;
        for (int[] p : pts) {
            xMin = Math.min(xMin, p[0]);
            xMax = Math.max(xMax, p[0]);
            zMin = Math.min(zMin, p[1]);
            zMax = Math.max(zMax, p[1]);
        }
        return new int[]{xMin, xMax, zMin, zMax};
    }
}
