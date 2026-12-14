package com.formacraft.server.assembly;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.material.PaletteResolver;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MetaAssemblyEngine (v1):
 * Executes an AssemblySpec ops list into PlannedBlocks.
 * <p>
 * This is intentionally conservative: opt-in only (extra.assembly).
 */
public final class MetaAssemblyEngine {
    public record Context(ServerWorld world,
                          BlockPos origin,
                          Direction entranceFacing,
                          String paletteId,
                          com.formacraft.server.dsl.FbdExecutionBudget fbdBudget) {
        public Context(ServerWorld world, BlockPos origin, Direction entranceFacing, String paletteId) {
            this(world, origin, entranceFacing, paletteId, null);
        }
    }

    private static final AssemblyFacadeOps.Adapter FACADE_OPS_ADAPTER = new AssemblyFacadeOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public BlockState parseBlockId(ServerWorld world, String id) {
            return MetaAssemblyEngine.parseBlockId(world, id);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public double d(Object v, double def) {
            return MetaAssemblyEngine.d(v, def);
        }

        @Override
        public double clamp(double v, double min, double max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblySurfaceOps.Adapter SURFACE_OPS_ADAPTER = new AssemblySurfaceOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public void placePrism(List<PlannedBlock> out, Context ctx, BlockPos origin, int cx, int cy, int cz, int thickness, int h, BlockState state) {
            MetaAssemblyEngine.placePrism(out, ctx, origin, cx, cy, cz, thickness, h, state);
        }

        @Override
        public void placeBeamLine(List<PlannedBlock> out, Context ctx, BlockPos origin, int x0, int y0, int z0, int x1, int y1, int z1, int thickness, int beamH, BlockState state) {
            MetaAssemblyEngine.placeBeamLine(out, ctx, origin, x0, y0, z0, x1, y1, z1, thickness, beamH, state);
        }

        @Override
        public void connectSurfaceGrid(List<PlannedBlock> out, Context ctx, BlockPos origin, int[][][] grid, int uN, int vN, int thick, BlockState mat) {
            MetaAssemblyEngine.connectSurfaceGrid(out, ctx, origin, grid, uN, vN, thick, mat);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public double d(Object v, double def) {
            return MetaAssemblyEngine.d(v, def);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblyIsoSurfaceOps.Adapter ISO_SURFACE_OPS_ADAPTER = new AssemblyIsoSurfaceOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public double d(Object v, double def) {
            return MetaAssemblyEngine.d(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblySolidOps.Adapter SOLID_OPS_ADAPTER = new AssemblySolidOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public double d(Object v, double def) {
            return MetaAssemblyEngine.d(v, def);
        }

        @Override
        public double clamp(double v, double min, double max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblyRouteOps.Adapter ROUTE_OPS_ADAPTER = new AssemblyRouteOps.Adapter() {
        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblyInteriorOps.Adapter INTERIOR_OPS_ADAPTER = new AssemblyInteriorOps.Adapter() {
        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblyCirculationOps.Adapter CIRCULATION_OPS_ADAPTER = new AssemblyCirculationOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    private static final AssemblyArchitecturalOps.Adapter ARCHITECTURAL_OPS_ADAPTER = new AssemblyArchitecturalOps.Adapter() {
        @Override
        public void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState state) {
            MetaAssemblyEngine.put(out, ctx, origin, x, y, z, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public double d(Object v, double def) {
            return MetaAssemblyEngine.d(v, def);
        }

        @Override
        public boolean bool(Object v, boolean def) {
            return MetaAssemblyEngine.bool(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }

        @Override
        public double clamp(double v, double min, double max) {
            return Math.max(min, Math.min(v, max));
        }
    };

    private static final AssemblyStructuralOps.Adapter STRUCTURAL_OPS_ADAPTER = new AssemblyStructuralOps.Adapter() {
        @Override
        public void placePrism(List<PlannedBlock> out, Context ctx, BlockPos origin, int cx, int cy, int cz, int thickness, int h, BlockState state) {
            MetaAssemblyEngine.placePrism(out, ctx, origin, cx, cy, cz, thickness, h, state);
        }

        @Override
        public void placeBeamLine(List<PlannedBlock> out, Context ctx, BlockPos origin, int x0, int y0, int z0, int x1, int y1, int z1, int thickness, int beamH, BlockState state) {
            MetaAssemblyEngine.placeBeamLine(out, ctx, origin, x0, y0, z0, x1, y1, z1, thickness, beamH, state);
        }

        @Override
        public BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
            return MetaAssemblyEngine.pick(ctx, op, overrideKey, semanticKey, salt, fallback);
        }

        @Override
        public int i(Object v, int def) {
            return MetaAssemblyEngine.i(v, def);
        }

        @Override
        public String str(Object v, String def) {
            return MetaAssemblyEngine.str(v, def);
        }

        @Override
        public int clamp(int v, int min, int max) {
            return MetaAssemblyEngine.clamp(v, min, max);
        }
    };

    public List<PlannedBlock> execute(AssemblySpec spec, Context ctx) {
        List<PlannedBlock> out = new ArrayList<>();
        if (spec == null || ctx == null || ctx.world == null || ctx.origin == null) return out;
        return executeOperations(spec, ctx);
    }

    /** Deterministic geometry verification without terrain access or world palette lookup. */
    public List<PlannedBlock> executeGeometry(AssemblySpec spec, Context ctx) {
        if (spec == null || ctx == null || ctx.origin == null) throw new IllegalArgumentException("Geometry context required");
        if (ctx.paletteId != null && !ctx.paletteId.isBlank()) throw new IllegalArgumentException("Geometry verification requires explicit materials");
        var supported = java.util.Set.of("PUSH_ORIGIN", "POP_ORIGIN", "CYLINDER", "STAIR_SYSTEM", "CLEAR_BOX",
                "SHELL_BOX", "ROOF_COVER", "SURFACE_PATTERN", "OPENINGS", "ARCH_RIB", "BUTTRESS", "TRUSS_2D",
                "FRAME_GRID_3D", "LOFT_SURFACE", "REVOLVE_SURFACE", "BEZIER_SURFACE", "BEZIER_SURFACE_SET",
                "SURFACE_OFFSET", "EXTRUDE_POLYGON", "SPLINE_SWEEP", "TENSION_CABLE",
                "ARCADE_SERIES", "BUTTRESS_ARRAY", "DRUM_DOME", "LOUVER_SKIN", "CANTILEVER_TIER");
        for (var op : spec.ops) if (!supported.contains(str(op.get("op"), "").toUpperCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("World-dependent or unsupported geometry operation: " + op.get("op"));
        return executeOperations(spec, ctx);
    }

    private List<PlannedBlock> executeOperations(AssemblySpec spec, Context ctx) {
        // Capture FBD route before withWriteBudget fills a DEFAULT meter for plain ASSEMBLY.
        // Otherwise forged _fbd_node keys on ordinary JSON could attach FBD provenance.
        boolean isFbdRoute = ctx.fbdBudget != null;
        // Plain ASSEMBLY paths historically passed null budget — that allowed CLEAR_BOX / surface
        // ops to allocate unbounded PlannedBlocks. Always meter with FbdLimits.DEFAULT.
        Context exec = withWriteBudget(ctx);
        List<PlannedBlock> out = new ArrayList<>();
        Deque<Frame> originStack = new ArrayDeque<>();
        List<AssemblyCirculationConstraints.Flight> flights = new ArrayList<>();
        BlockPos curOrigin = exec.origin;
        Direction curFacing = exec.entranceFacing == null ? Direction.SOUTH : exec.entranceFacing;
        Context frameCtx = withFacing(exec, curFacing);
        for (Map<String, Object> op : spec.ops) {
            if (isFbdRoute) exec.fbdBudget.operation(
                    (String) op.get("_fbd_node"), (String) op.get("_fbd_instance"), (String) op.get("_fbd_path"));
            int start = out.size();
            String name = op == null ? "" : str(op.get("op"), "").toUpperCase(Locale.ROOT);
            if ("PUSH_ORIGIN".equals(name)) {
                originStack.push(new Frame(curOrigin, curFacing));
                int dx = i(op.get("dx"), 0), dy = i(op.get("dy"), 0), dz = i(op.get("dz"), 0);
                try {
                    BlockPos translated = PlacementUtil.local(BlockPos.ORIGIN, curFacing, dx, dy, dz);
                    curOrigin = new BlockPos(
                            Math.addExact(curOrigin.getX(), translated.getX()),
                            Math.addExact(curOrigin.getY(), translated.getY()),
                            Math.addExact(curOrigin.getZ(), translated.getZ()));
                } catch (ArithmeticException overflow) {
                    throw new com.formacraft.common.dsl.FbdException("arithmetic_error", "geometry",
                            (String) op.get("_fbd_node"),
                            op.get("_fbd_path") instanceof String path ? path : "ops[].PUSH_ORIGIN",
                            "Frame coordinate overflow");
                }
                curFacing = rotateY(curFacing, i(op.get("rotY"), 0));
                frameCtx = withFacing(exec, curFacing);
            } else if ("POP_ORIGIN".equals(name)) {
                if (!originStack.isEmpty()) {
                    Frame frame = originStack.pop();
                    curOrigin = frame.origin();
                    curFacing = frame.facing();
                    frameCtx = withFacing(exec, curFacing);
                }
            } else {
                applyOp(out, frameCtx, originStack, curOrigin, op);
            }
            // Only the typed FBD execution route may attach compiler-origin provenance.
            if (isFbdRoute && op.get("_fbd_node") instanceof String node) {
                String component = (String) op.get("_fbd_component");
                String path = (String) op.get("_fbd_path");
                var source = new com.formacraft.common.build.GeometrySource(component,
                        (String) op.get("_fbd_slot"), node, (String) op.get("_fbd_instance"),
                        component == null ? path : component + "/params/fbd_program" + path, "fbd");
                for (int i = start; i < out.size(); i++) {
                    var block = out.get(i);
                    out.set(i, new PlannedBlock(block.getPos(), block.getTargetState(), source));
                }
            }
            if ("STAIR_SYSTEM".equals(name))
                flights.add(AssemblyCirculationConstraints.capture(out, start));
        }
        AssemblyCirculationConstraints.validate(out, flights);
        AssemblyCirculationConstraints.publish(flights);
        return out;
    }

    private record Frame(BlockPos origin, Direction facing) {}

    private static Context withFacing(Context ctx, Direction facing) {
        return new Context(ctx.world, ctx.origin, facing, ctx.paletteId, ctx.fbdBudget);
    }

    /** Quarter turns only (GEOMETRY frame); other values are rejected upstream for FBD. */
    static Direction rotateY(Direction facing, int rotY) {
        Direction base = facing == null ? Direction.SOUTH : facing;
        int steps = Math.floorMod(rotY / 90, 4);
        Direction d = base;
        for (int i = 0; i < steps; i++) d = d.rotateYClockwise();
        return d;
    }

    /** Attach {@link com.formacraft.common.dsl.FbdLimits#DEFAULT} when callers omitted a budget. */
    static Context withWriteBudget(Context ctx) {
        if (ctx == null) return null;
        if (ctx.fbdBudget != null) return ctx;
        return new Context(ctx.world, ctx.origin, ctx.entranceFacing, ctx.paletteId,
                new com.formacraft.server.dsl.FbdExecutionBudget(com.formacraft.common.dsl.FbdLimits.DEFAULT));
    }

    private BlockPos applyOp(List<PlannedBlock> out, Context ctx, Deque<Frame> originStack, BlockPos curOrigin, Map<String, Object> op) {
        if (op == null || op.isEmpty()) return curOrigin;
        String name = str(op.get("op"), "").toUpperCase(Locale.ROOT);
        if (name.isBlank()) return curOrigin;

        switch (name) {
            case "PUSH_ORIGIN", "POP_ORIGIN" -> {
                // Handled in executeOperations so frame facing stays in sync with put()/local().
                return curOrigin;
            }
            case "CLEAR_BOX" -> {
                int x0 = i(op.get("x0"), 0), y0 = i(op.get("y0"), 0), z0 = i(op.get("z0"), 0);
                int x1 = i(op.get("x1"), 0), y1 = i(op.get("y1"), 0), z1 = i(op.get("z1"), 0);
                assertClearBoxWithinBudget(ctx, x0, y0, z0, x1, y1, z1);
                fillBox(out, ctx, curOrigin, x0, y0, z0, x1, y1, z1, Blocks.AIR.getDefaultState());
            }
            case "ANCHOR_FOOTPRINT" -> {
                // Deep foundation / tower anchoring (P0):
                // For each (x,z) in a footprint rectangle, fill downward from yBase-1 until we hit solid ground,
                // or maxDepth is exhausted. Uses world query; does NOT overwrite solid ground by default.
                //
                // Required:
                // - x0,x1,z0,z1: local footprint bounds (inclusive)
                // Optional:
                // - yBase: base Y of structure (default 0)
                // - maxDepth: max downward fill depth (default 32)
                // - material: semantic FOUNDATION (default)
                // - stopOnSolid: stop when encountering a solid block (default true)
                // - allowWaterEdit/allowLavaEdit: whether to replace fluids while filling (default false)
                int x0 = i(op.get("x0"), 0), x1 = i(op.get("x1"), 0);
                int z0 = i(op.get("z0"), 0), z1 = i(op.get("z1"), 0);
                if (x0 > x1) { int t = x0; x0 = x1; x1 = t; }
                if (z0 > z1) { int t = z0; z0 = z1; z1 = t; }

                int yBase = i(op.get("yBase"), i(op.get("y"), 0));
                int maxDepth = clamp(i(op.get("maxDepth"), i(op.get("anchorDepth"), 32)), 0, 512);
                boolean stopOnSolid = bool(op.get("stopOnSolid"), true);
                boolean allowWaterEdit = bool(op.get("allowWaterEdit"), false);
                boolean allowLavaEdit = bool(op.get("allowLavaEdit"), false);

                BlockState mat = pick(ctx, op, "material", "FOUNDATION", 0xA57440L, Blocks.STONE_BRICKS.getDefaultState());

                int minY = Math.max(ctx.world.getBottomY(), yBase - maxDepth);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        for (int y = yBase - 1; y >= minY; y--) {
                            BlockPos wp = PlacementUtil.local(curOrigin, ctx.entranceFacing, x, y, z);
                            BlockState cur = ctx.world.getBlockState(wp);
                            boolean hasFluid = !cur.getFluidState().isEmpty();
                            boolean solid = cur.isSolidBlock(ctx.world, wp) && !hasFluid;
                            if (solid && stopOnSolid) break;
                            if (hasFluid && !(allowWaterEdit || allowLavaEdit)) break;
                            // fill through air / allowed fluids
                            put(out, ctx, curOrigin, x, y, z, mat);
                        }
                    }
                }
            }
            case "ANCHORAGE" -> {
                // Main cable anchorage block (P0):
                // A heavy solid block plus optional deep foundation under its footprint.
                //
                // Optional:
                // - w,d,h: dimensions (defaults 12/10/8)
                // - yBase: bottom Y (default 0)
                // - solid/material: semantic FOUNDATION
                // - carve: if true, clears the block volume first (default false)
                // - maxDepth: deep foundation depth (default 24)
                // - allowWaterEdit/allowLavaEdit: allow filling fluids (default false)
                // - topBevel: stepped chamfer on top (default 0)
                // - guardWallHeight: add parapet on top perimeter (default 0)
                // - guardWallInset: inset of parapet from outer edge (default 0)
                // - guardWallCrenels: alternating crenels on top row (default false)
                // - guardWallMaterial/guardWall: parapet block (default stone_brick_wall)
                // - holes/cableHoles: list of cable holes [{face,y,x|z,r,len}] carved as square tunnels (air)
                int w = clamp(i(op.get("w"), i(op.get("width"), 12)), 3, 129);
                int d = clamp(i(op.get("d"), i(op.get("depth"), 10)), 3, 129);
                int h = clamp(i(op.get("h"), i(op.get("height"), 8)), 2, 255);
                int yBase = i(op.get("yBase"), i(op.get("y"), 0));
                int maxDepth = clamp(i(op.get("maxDepth"), i(op.get("anchorDepth"), 24)), 0, 512);
                boolean carve = bool(op.get("carve"), false);
                boolean allowWaterEdit = bool(op.get("allowWaterEdit"), false);
                boolean allowLavaEdit = bool(op.get("allowLavaEdit"), false);

                BlockState solid = pick(ctx, op, "solid", "FOUNDATION", 0xA57441L,
                        pick(ctx, op, "material", "FOUNDATION", 0xA57442L, Blocks.STONE_BRICKS.getDefaultState()));

                int halfW = w / 2;
                int halfD = d / 2;
                int x0 = -halfW;
                int z0 = -halfD;
                int y1 = yBase + h;

                if (carve) {
                    fillBox(out, ctx, curOrigin, x0, yBase, z0, halfW, y1, halfD, Blocks.AIR.getDefaultState());
                }
                fillBox(out, ctx, curOrigin, x0, yBase, z0, halfW, y1, halfD, solid);

                // Top bevel (stepped chamfer)
                int topBevel = clamp(i(op.get("topBevel"), i(op.get("top_bevel"), i(op.get("bevel"), 0))), 0, 32);
                for (int k = 0; k < topBevel; k++) {
                    int yy = y1 - k;
                    int inset = k + 1;
                    for (int x = x0; x <= halfW; x++) {
                        for (int z = z0; z <= halfD; z++) {
                            boolean keep = (x >= x0 + inset && x <= halfW - inset && z >= z0 + inset && z <= halfD - inset);
                            if (!keep) put(out, ctx, curOrigin, x, yy, z, Blocks.AIR.getDefaultState());
                        }
                    }
                }

                // Cable holes (air tunnels)
                Object holesObj = op.get("holes");
                if (holesObj == null) holesObj = op.get("cableHoles");
                if (holesObj instanceof List<?> holes) {
                    for (Object ho : holes) {
                        if (!(ho instanceof Map<?, ?> hm)) continue;
                        String face = str(hm.get("face"), "").trim().toUpperCase(Locale.ROOT);
                        if (face.isBlank()) continue;
                        int hy = i(hm.get("y"), yBase + (h / 2));
                        int hx = i(hm.get("x"), 0);
                        int hz = i(hm.get("z"), 0);
                        int r = clamp(i(hm.get("r"), i(hm.get("radius"), 1)), 1, 8);
                        int len = clamp(i(hm.get("len"), i(hm.get("length"), Math.max(4, Math.min(w, d) / 2))), 1, 128);

                        if (face.equals("WEST") || face.equals("EAST")) {
                            int sx = face.equals("WEST") ? x0 : halfW;
                            int step = face.equals("WEST") ? 1 : -1;
                            for (int t = 0; t <= len; t++) {
                                int x = sx + step * t;
                                if (x < x0 || x > halfW) break;
                                for (int yy = hy - r; yy <= hy + r; yy++) {
                                    if (yy < yBase || yy > y1) continue;
                                    for (int zz = hz - r; zz <= hz + r; zz++) {
                                        if (zz < z0 || zz > halfD) continue;
                                        put(out, ctx, curOrigin, x, yy, zz, Blocks.AIR.getDefaultState());
                                    }
                                }
                            }
                        } else if (face.equals("NORTH") || face.equals("SOUTH")) {
                            int sz = face.equals("NORTH") ? z0 : halfD;
                            int step = face.equals("NORTH") ? 1 : -1;
                            for (int t = 0; t <= len; t++) {
                                int z = sz + step * t;
                                if (z < z0 || z > halfD) break;
                                for (int yy = hy - r; yy <= hy + r; yy++) {
                                    if (yy < yBase || yy > y1) continue;
                                    for (int xx = hx - r; xx <= hx + r; xx++) {
                                        if (xx < x0 || xx > halfW) continue;
                                        put(out, ctx, curOrigin, xx, yy, z, Blocks.AIR.getDefaultState());
                                    }
                                }
                            }
                        }
                    }
                }

                // Guard wall / parapet
                int guardH = clamp(i(op.get("guardWallHeight"), i(op.get("guard_wall_height"), i(op.get("parapetHeight"), 0))), 0, 16);
                int guardInset = clamp(i(op.get("guardWallInset"), i(op.get("guard_wall_inset"), 0)), 0, 32);
                boolean guardCrenels = bool(op.get("guardWallCrenels"), bool(op.get("crenels"), false));
                BlockState guardWall = pick(ctx, op, "guardWallMaterial", "WALL_DETAIL", 0xA57443L,
                        pick(ctx, op, "guardWall", "WALL_DETAIL", 0xA57444L, Blocks.STONE_BRICK_WALL.getDefaultState()));
                if (guardH > 0) {
                    int gx0 = x0 + guardInset, gx1 = halfW - guardInset;
                    int gz0 = z0 + guardInset, gz1 = halfD - guardInset;
                    if (gx0 <= gx1 && gz0 <= gz1) {
                        for (int yy = 1; yy <= guardH; yy++) {
                            int y = y1 + yy;
                            boolean topRow = (yy == guardH);
                            for (int x = gx0; x <= gx1; x++) {
                                if (!(guardCrenels && topRow && ((x + gz0) & 1) == 1)) put(out, ctx, curOrigin, x, y, gz0, guardWall);
                                if (!(guardCrenels && topRow && ((x + gz1) & 1) == 1)) put(out, ctx, curOrigin, x, y, gz1, guardWall);
                            }
                            for (int z = gz0; z <= gz1; z++) {
                                if (!(guardCrenels && topRow && ((gx0 + z) & 1) == 1)) put(out, ctx, curOrigin, gx0, y, z, guardWall);
                                if (!(guardCrenels && topRow && ((gx1 + z) & 1) == 1)) put(out, ctx, curOrigin, gx1, y, z, guardWall);
                            }
                        }
                    }
                }

                if (maxDepth > 0) {
                    int minY = Math.max(ctx.world.getBottomY(), yBase - maxDepth);
                    for (int x = x0; x <= halfW; x++) {
                        for (int z = z0; z <= halfD; z++) {
                            for (int y = yBase - 1; y >= minY; y--) {
                                BlockPos wp = PlacementUtil.local(curOrigin, ctx.entranceFacing, x, y, z);
                                BlockState cur = ctx.world.getBlockState(wp);
                                boolean hasFluid = !cur.getFluidState().isEmpty();
                                boolean solidGround = cur.isSolidBlock(ctx.world, wp) && !hasFluid;
                                if (solidGround) break;
                                if (hasFluid && !(allowWaterEdit || allowLavaEdit)) break;
                                put(out, ctx, curOrigin, x, y, z, solid);
                            }
                        }
                    }
                }
            }
            case "SHELL_BOX" -> AssemblyShellOps.applyShellBox(out, ctx, curOrigin, op, SOLID_OPS_ADAPTER);
            case "CYLINDER" -> {
                // Cylinder (filled or hollow shell) in local coords centered at current origin.
                int r = clamp(i(op.get("r"), i(op.get("radius"), 6)), 2, 128);
                int h = clamp(i(op.get("h"), i(op.get("height"), 18)), 1, 255);
                boolean hollow = bool(op.get("hollow"), false);
                int thickness = clamp(i(op.get("thickness"), 1), 1, Math.max(1, r));

                BlockState solid = pick(ctx, op, "material", "PRIMARY_STRUCTURE", 0xA55201L, Blocks.STONE_BRICKS.getDefaultState());
                BlockState shell = pick(ctx, op, "wall", "WALL_BASE", 0xA55202L, solid);

                int r2 = r * r;
                int innerR = Math.max(0, r - thickness);
                int inner2 = innerR * innerR;
                for (int x = -r; x <= r; x++) {
                    for (int z = -r; z <= r; z++) {
                        int d2 = x * x + z * z;
                        if (d2 > r2) continue;
                        for (int y = 0; y < h; y++) {
                            if (!hollow) {
                                put(out, ctx, curOrigin, x, y, z, solid);
                            } else {
                                // shell: place wall on outer band, carve inside
                                if (d2 >= inner2) put(out, ctx, curOrigin, x, y, z, shell);
                                else put(out, ctx, curOrigin, x, y, z, Blocks.AIR.getDefaultState());
                            }
                        }
                    }
                }
            }
            case "CONNECTOR_LINE" -> {
                // Simple 3D connector between two points: places a beam prism along the sampled line.
                // Expected keys:
                // - from/to maps {x,y,z} or x0,y0,z0,x1,y1,z1
                int x0, y0, z0, x1, y1, z1;
                Object from = op.get("from");
                Object to = op.get("to");
                if (from instanceof Map<?, ?> fm) {
                    x0 = i(fm.get("x"), 0); y0 = i(fm.get("y"), 0); z0 = i(fm.get("z"), 0);
                } else {
                    x0 = i(op.get("x0"), 0); y0 = i(op.get("y0"), 0); z0 = i(op.get("z0"), 0);
                }
                if (to instanceof Map<?, ?> tm) {
                    x1 = i(tm.get("x"), 0); y1 = i(tm.get("y"), 0); z1 = i(tm.get("z"), 0);
                } else {
                    x1 = i(op.get("x1"), 0); y1 = i(op.get("y1"), 0); z1 = i(op.get("z1"), 0);
                }

                int thickness = clamp(i(op.get("thickness"), 1), 1, 9);
                int beamH = clamp(i(op.get("h"), i(op.get("height"), 1)), 1, 9);

                BlockState mat = pick(ctx, op, "material", "STRUCTURAL_BEAM", 0xA55301L, Blocks.SPRUCE_LOG.getDefaultState());

                int dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
                int steps = Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.abs(dz));
                if (steps <= 0) {
                    placePrism(out, ctx, curOrigin, x0, y0, z0, thickness, beamH, mat);
                    break;
                }
                for (int i = 0; i <= steps; i++) {
                    double t = i / (double) steps;
                    int x = (int) Math.round(x0 + dx * t);
                    int y = (int) Math.round(y0 + dy * t);
                    int z = (int) Math.round(z0 + dz * t);
                    placePrism(out, ctx, curOrigin, x, y, z, thickness, beamH, mat);
                }
            }
            case "TRUSS_2D" -> AssemblyStructuralOps.applyTruss2D(out, ctx, curOrigin, op, STRUCTURAL_OPS_ADAPTER);
            case "ARCH_RIB" -> AssemblyStructuralOps.applyArchRib(out, ctx, curOrigin, op, STRUCTURAL_OPS_ADAPTER);
            case "BUTTRESS" -> AssemblyStructuralOps.applyButtress(out, ctx, curOrigin, op, STRUCTURAL_OPS_ADAPTER);
            case "TENSION_CABLE" -> AssemblyStructuralOps.applyTensionCable(out, ctx, curOrigin, op, STRUCTURAL_OPS_ADAPTER);
            case "FRAME_GRID_3D" -> AssemblyStructuralOps.applyFrameGrid3D(out, ctx, curOrigin, op, STRUCTURAL_OPS_ADAPTER);
            case "ARCADE_SERIES", "COLONNADE", "ARCH_ROW" ->
                    AssemblyArchitecturalOps.applyArcadeSeries(out, ctx, curOrigin, op, ARCHITECTURAL_OPS_ADAPTER);
            case "BUTTRESS_ARRAY", "FLYING_BUTTRESS_ARRAY", "WALL_BUTTRESSES" ->
                    AssemblyArchitecturalOps.applyButtressArray(out, ctx, curOrigin, op, ARCHITECTURAL_OPS_ADAPTER);
            case "DRUM_DOME", "RIBBED_DOME", "CUPOLA_DOME" ->
                    AssemblyArchitecturalOps.applyDrumDome(out, ctx, curOrigin, op, ARCHITECTURAL_OPS_ADAPTER);
            case "LOUVER_SKIN", "PARAMETRIC_SCREEN", "BRISE_SOLEIL", "DIAGRID_SKIN" ->
                    AssemblyArchitecturalOps.applyLouverSkin(out, ctx, curOrigin, op, ARCHITECTURAL_OPS_ADAPTER);
            case "CANTILEVER_TIER", "CANTILEVER_SLAB", "OVERHANG_DECK" ->
                    AssemblyArchitecturalOps.applyCantileverTier(out, ctx, curOrigin, op, ARCHITECTURAL_OPS_ADAPTER);
            case "STAIR_SYSTEM" -> AssemblyCirculationOps.applyStairSystem(out, ctx, curOrigin, op, CIRCULATION_OPS_ADAPTER);
            case "BEZIER_SURFACE" -> AssemblySurfaceOps.applyBezierSurface(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "BEZIER_SURFACE_SET" -> AssemblySurfaceOps.applyBezierSurfaceSet(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "SURFACE_OFFSET" -> AssemblySurfaceOps.applySurfaceOffset(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "IMPLICIT_FIELD" -> AssemblyIsoSurfaceOps.applyImplicitField(out, ctx, curOrigin, op, ISO_SURFACE_OPS_ADAPTER);
            case "MARCHING_CUBES" -> AssemblyIsoSurfaceOps.applyMarchingCubes(out, ctx, curOrigin, op, ISO_SURFACE_OPS_ADAPTER);
            case "REVOLVE_SURFACE" -> AssemblySurfaceOps.applyRevolveSurface(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "LOFT_SURFACE" -> AssemblySurfaceOps.applyLoftSurface(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "PATH_ROUTE" -> {
                int before = out.size();
                AssemblyRouteOps.applyPathRoute(out, ctx, curOrigin, op, ROUTE_OPS_ADAPTER);
                meterDirectAppends(out, before, ctx);
            }
            case "WALL_ROUTE" -> {
                int before = out.size();
                AssemblyRouteOps.applyWallRoute(out, ctx, curOrigin, op, ROUTE_OPS_ADAPTER);
                meterDirectAppends(out, before, ctx);
            }
            case "BRIDGE_ROUTE" -> {
                int before = out.size();
                AssemblyRouteOps.applyBridgeRoute(out, ctx, curOrigin, op, ROUTE_OPS_ADAPTER);
                meterDirectAppends(out, before, ctx);
            }
            case "EXTRUDE_POLYGON" -> AssemblySolidOps.applyExtrudePolygon(out, ctx, curOrigin, op, SOLID_OPS_ADAPTER);
            case "ROOF_COVER" -> AssemblySolidOps.applyRoofCover(out, ctx, curOrigin, op, SOLID_OPS_ADAPTER);
            case "BSP_FLOOR_PLAN" -> {
                int before = out.size();
                AssemblyInteriorOps.applyBspFloorPlan(out, ctx, curOrigin, op, INTERIOR_OPS_ADAPTER);
                meterDirectAppends(out, before, ctx);
            }
            case "SPLINE_SWEEP", "SPLINE_TUBE" -> AssemblySurfaceOps.applySplineSweep(out, ctx, curOrigin, op, SURFACE_OPS_ADAPTER);
            case "SURFACE_PATTERN" -> AssemblyFacadeOps.applySurfacePattern(out, ctx, curOrigin, op, FACADE_OPS_ADAPTER);
            case "FACADE_GRID" -> AssemblyFacadeOps.applyFacadeGrid(out, ctx, curOrigin, op, FACADE_OPS_ADAPTER);
            case "SURFACE_BANDS" -> AssemblyFacadeOps.applySurfaceBands(out, ctx, curOrigin, op, FACADE_OPS_ADAPTER);
            case "OPENINGS" -> AssemblyFacadeOps.applyOpenings(out, ctx, curOrigin, op, FACADE_OPS_ADAPTER);
            default -> {
                // ignore unknown ops for forward compatibility
            }
        }
        return curOrigin;
    }

    private static void put(List<PlannedBlock> out, Context ctx, BlockPos origin, int x, int y, int z, BlockState s) {
        if (s == null) return;
        long reach = Math.max(Math.abs((long) x), Math.abs((long) z));
        if ((long) origin.getX() - reach < Integer.MIN_VALUE || (long) origin.getX() + reach > Integer.MAX_VALUE
                || (long) origin.getZ() - reach < Integer.MIN_VALUE || (long) origin.getZ() + reach > Integer.MAX_VALUE
                || (long) origin.getY() + y < Integer.MIN_VALUE || (long) origin.getY() + y > Integer.MAX_VALUE)
            throw new com.formacraft.common.dsl.FbdException("arithmetic_error", "geometry", null, "", "Coordinate overflow");
        BlockPos p = PlacementUtil.local(origin, ctx.entranceFacing, x, y, z);
        if (ctx.fbdBudget != null) ctx.fbdBudget.beforeWrite(p);
        out.add(new PlannedBlock(p, PlacementUtil.rotateState(s, ctx.entranceFacing)));
    }

    public static void meterSample(Context ctx) {
        if (ctx != null && ctx.fbdBudget != null) ctx.fbdBudget.sample();
    }

    /** D3-03: Meter ops that append PlannedBlocks directly to {@code out} (Route/BSP) against FbdExecutionBudget. */
    private static void meterDirectAppends(List<PlannedBlock> out, int beforeSize, Context ctx) {
        if (ctx == null || ctx.fbdBudget == null) return;
        for (int k = beforeSize; k < out.size(); k++) {
            PlannedBlock pb = out.get(k);
            if (pb != null && pb.getPos() != null) {
                ctx.fbdBudget.beforeWrite(pb.getPos());
            }
        }
    }

    /** Reject CLEAR_BOX volumes that cannot fit under the write budget (HARD_CONSTRAINT / resource cap). */
    static void assertClearBoxWithinBudget(Context ctx, int x0, int y0, int z0, int x1, int y1, int z1) {
        long w = Math.abs((long) x1 - x0) + 1L;
        long h = Math.abs((long) y1 - y0) + 1L;
        long d = Math.abs((long) z1 - z0) + 1L;
        long limit = ctx != null && ctx.fbdBudget != null
                ? ctx.fbdBudget.writeLimit()
                : com.formacraft.common.dsl.FbdLimits.DEFAULT.writes();
        long volume;
        try {
            volume = Math.multiplyExact(Math.multiplyExact(w, h), d);
        } catch (ArithmeticException overflow) {
            throw com.formacraft.common.dsl.FbdException.budget(
                    "geometry", null, "ops[].CLEAR_BOX", "candidate_writes", limit, Long.MAX_VALUE);
        }
        if (volume > limit) {
            throw com.formacraft.common.dsl.FbdException.budget(
                    "geometry", null, "ops[].CLEAR_BOX", "candidate_writes", limit, volume);
        }
    }

    /**
     * Joint surface-grid cap (HARD_CONSTRAINT). Individual u/v clamps of 512 still allow
     * ~262k sample cells; require uExtent * vExtent at most {@link #MAX_SURFACE_GRID_CELLS}.
     */
    public static final int MAX_SURFACE_GRID_CELLS = 65_536;

    public static void assertSurfaceGridWithinBudget(int uExtent, int vExtent, String path) {
        long cells;
        try {
            cells = Math.multiplyExact(Math.max(0, uExtent), Math.max(0, vExtent));
        } catch (ArithmeticException overflow) {
            throw com.formacraft.common.dsl.FbdException.budget(
                    "geometry", null, path, "surface_grid", MAX_SURFACE_GRID_CELLS, Long.MAX_VALUE);
        }
        if (cells > MAX_SURFACE_GRID_CELLS) {
            throw com.formacraft.common.dsl.FbdException.budget(
                    "geometry", null, path, "surface_grid", MAX_SURFACE_GRID_CELLS, cells);
        }
    }

    private static void fillBox(List<PlannedBlock> out, Context ctx, BlockPos origin, int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        int ax0 = Math.min(x0, x1), ax1 = Math.max(x0, x1);
        int ay0 = Math.min(y0, y1), ay1 = Math.max(y0, y1);
        int az0 = Math.min(z0, z1), az1 = Math.max(z0, z1);
        for (int x = ax0; x <= ax1; x++) for (int y = ay0; y <= ay1; y++) for (int z = az0; z <= az1; z++) put(out, ctx, origin, x, y, z, s);
    }

    private static BlockState pick(Context ctx, Map<?, ?> op, String overrideKey, String semanticKey, long salt, BlockState fallback) {
        // allow explicit override: e.g. { "wall": "minecraft:stone_bricks" }
        Object ov = op.get(overrideKey);
        if (ov instanceof com.formacraft.common.dsl.FbdPrimitives.Role role) {
            String key = switch (role.name()) {
                case "wall" -> "WALL_BASE"; case "window" -> "WINDOW";
                case "floor" -> "FLOORING"; case "roof" -> "ROOF_TILE";
                case "slab" -> "FLOOR_SLAB"; case "accent" -> "FACADE_ACCENT";
                case "post", "pillar" -> "STRUCTURAL_COLUMN";
                case "trim" -> "FACADE_TRIM";
                case "railing" -> "FACADE_ACCENT";
                case "light" -> "LIGHT";
                case "stairs" -> "STAIR";
                default -> throw new IllegalArgumentException("Unknown FBD material role");
            };
            BlockState roleFallback = switch (role.name()) {
                case "wall" -> Blocks.STONE_BRICKS.getDefaultState();
                case "window" -> Blocks.GLASS_PANE.getDefaultState();
                case "floor" -> Blocks.SMOOTH_STONE.getDefaultState();
                case "roof" -> Blocks.STONE_BRICK_STAIRS.getDefaultState();
                case "slab" -> Blocks.SMOOTH_STONE_SLAB.getDefaultState();
                case "post", "pillar" -> Blocks.STONE_BRICK_WALL.getDefaultState();
                case "trim" -> Blocks.SMOOTH_STONE.getDefaultState();
                case "railing" -> Blocks.IRON_BARS.getDefaultState();
                case "light" -> Blocks.LANTERN.getDefaultState();
                case "stairs" -> Blocks.STONE_BRICK_STAIRS.getDefaultState();
                default -> Blocks.STONE_BRICK_WALL.getDefaultState();
            };
            return ctx.paletteId != null && !ctx.paletteId.isBlank()
                    ? PaletteResolver.pick(ctx.world, ctx.paletteId, key, ctx.origin, salt, roleFallback) : roleFallback;
        }
        if (ov != null) {
            String raw = String.valueOf(ov).trim();
            BlockState parsed = parseBlockId(ctx.world, raw);
            if (parsed != null) return parsed;
            if (!raw.isEmpty()) {
                AssemblyCompileDiagnostics.addSoftWarning(
                        "ASSEMBLY_UNKNOWN_BLOCK_FALLBACK",
                        "未知方块 ID '" + raw + "' 已回退到默认材质",
                        "ASSEMBLY",
                        overrideKey);
            }
        }
        if (ctx.paletteId != null && !ctx.paletteId.isBlank()) {
            return PaletteResolver.pick(ctx.world, ctx.paletteId, semanticKey, ctx.origin, salt, fallback);
        }
        return fallback;
    }

    private static BlockState parseBlockId(ServerWorld world, String id) {
        if (id == null || id.isBlank()) return null;
        try {
            var ident = net.minecraft.util.Identifier.tryParse(id);
            if (ident == null) return null;
            if (!net.minecraft.registry.Registries.BLOCK.containsId(ident)) return null;
            return net.minecraft.registry.Registries.BLOCK.get(ident).getDefaultState();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Compute anchor position for asset placement based on placement rule.
     */
    private static BlockPos computeAssetAnchor(BlockPos origin, Direction entranceFacing, String face, String placement, 
                                               int x0, int x1, int y0, int y1, int z0, int z1) {
        // For now, use a simple placement: center of the face at middle Y
        // TODO: Implement more sophisticated placement rules (WINDOW_FRAME, COLUMN_TOP, etc.)
        int cx = (x0 + x1) / 2;
        int cy = (y0 + y1) / 2;
        int cz = (z0 + z1) / 2;
        
        // Adjust based on face (place on the surface)
        return switch (face) {
            case "NORTH" -> PlacementUtil.local(origin, entranceFacing, cx, cy, z0);
            case "SOUTH" -> PlacementUtil.local(origin, entranceFacing, cx, cy, z1);
            case "EAST" -> PlacementUtil.local(origin, entranceFacing, x1, cy, cz);
            case "WEST" -> PlacementUtil.local(origin, entranceFacing, x0, cy, cz);
            default -> PlacementUtil.local(origin, entranceFacing, cx, cy, cz);
        };
    }
    
    /**
     * Parse face direction and convert to world direction considering entrance facing.
     * Returns the direction perpendicular to the face (pointing outward).
     */
    private static Direction parseFaceDirection(String face, Direction entranceFacing) {
        Direction localDir = switch (face) {
            case "SOUTH" -> Direction.SOUTH;
            case "EAST" -> Direction.EAST;
            case "WEST" -> Direction.WEST;
            default -> Direction.NORTH;
        };
        // Rotate local direction to world direction (entranceFacing is the rotation)
        if (entranceFacing == null) entranceFacing = Direction.SOUTH;
        return switch (entranceFacing) {
            case NORTH -> switch (localDir) {
                case NORTH -> Direction.SOUTH;
                case SOUTH -> Direction.NORTH;
                case EAST -> Direction.WEST;
                case WEST -> Direction.EAST;
                default -> localDir;
            };
            case EAST -> switch (localDir) {
                case NORTH -> Direction.EAST;
                case SOUTH -> Direction.WEST;
                case EAST -> Direction.NORTH;
                case WEST -> Direction.SOUTH;
                default -> localDir;
            };
            case WEST -> switch (localDir) {
                case NORTH -> Direction.WEST;
                case SOUTH -> Direction.EAST;
                case EAST -> Direction.SOUTH;
                case WEST -> Direction.NORTH;
                default -> localDir;
            };
            default -> localDir; // SOUTH (default)
        };
    }
    
    private static void placePrism(List<PlannedBlock> out, Context ctx, BlockPos origin, int cx, int cy, int cz, int thickness, int h, BlockState s) {
        AssemblyVoxelBridgeOps.placePrism(
                (x, y, z, state) -> put(out, ctx, origin, x, y, z, state),
                cx, cy, cz, thickness, h, s
        );
    }

    private static void placeBeamLine(List<PlannedBlock> out,
                                      Context ctx,
                                      BlockPos origin,
                                      int x0, int y0, int z0,
                                      int x1, int y1, int z1,
                                      int thickness,
                                      int beamH,
                                      BlockState s) {
        AssemblyVoxelBridgeOps.placeBeamLine(
                (x, y, z, state) -> put(out, ctx, origin, x, y, z, state),
                x0, y0, z0, x1, y1, z1, thickness, beamH, s
        );
    }

    private static void connectSurfaceGrid(List<PlannedBlock> out, Context ctx, BlockPos origin,
                                           int[][][] grid, int uN, int vN, int thick, BlockState mat) {
        AssemblyVoxelBridgeOps.connectSurfaceGrid(
                (x, y, z, state) -> put(out, ctx, origin, x, y, z, state),
                grid, uN, vN, thick, mat
        );
    }

    // Ray casting point-in-polygon test (works for simple polygons; points on edge treated as inside-ish)
    private static int i(Object v, int def) {
        return AssemblyValueParser.i(v, def);
    }

    private static double d(Object v, double def) {
        return AssemblyValueParser.d(v, def);
    }

    private static double clamp(double v, double min, double max) {
        return AssemblyValueParser.clamp(v, min, max);
    }

    private static boolean bool(Object v, boolean def) {
        return AssemblyValueParser.bool(v, def);
    }

    private static String str(Object v, String def) {
        return AssemblyValueParser.str(v, def);
    }

    private static int clamp(int v, int min, int max) {
        return AssemblyValueParser.clamp(v, min, max);
    }
}
