package com.formacraft.server.generation.structure;

import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.common.model.build.*;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import com.formacraft.common.skeleton.SkeletonParams;
import com.formacraft.common.skeleton.compound.GeneratorBackedPlan;
import com.formacraft.common.skeleton.grid.GridPlan;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.generation.GenerationHub;
import com.formacraft.common.skeleton.path.PolylinePathPlan;
import com.formacraft.server.skeleton.compound.PlanDispatcher;
import com.formacraft.server.skeleton.grid.GridInterpreter;
import com.formacraft.server.skeleton.grid.GridSkeleton;
import com.formacraft.server.skeleton.path.PathRoadInterpreter;
import com.formacraft.common.style.profile.StyleProfile;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import com.formacraft.server.cluster.TerrainFields;
import com.formacraft.server.cluster.layout.BuildArea;
import com.formacraft.server.cluster.layout.BuildingPlacement;
import com.formacraft.server.cluster.layout.BuildingUnit;
import com.formacraft.server.cluster.layout.Candidate;
import com.formacraft.server.cluster.layout.CandidateGenerator;
import com.formacraft.server.cluster.layout.ClusterLayoutConfig;
import com.formacraft.server.cluster.layout.PlacementSolver;
import com.formacraft.server.cluster.layout.SiteLayoutPlanner;
import com.formacraft.common.buildcontext.OutlineShape;
import com.formacraft.server.build.BuildReportContext;
import com.formacraft.server.foundation.FoundationPlanner;
import com.formacraft.server.foundation.FoundationType;
import com.formacraft.server.material.PaletteResolver;
import com.formacraft.server.terrain.TerrainFit;
import com.formacraft.server.terrain.TerrainPolicy;
import com.formacraft.server.terrain.TerrainPolicyResolver;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * OfficeDistrictGenerator (v1):
 * GRID/CLUSTER topology example: repeated office blocks on a grid.
 *
 * Triggered by template routing: spec.extra.template == "office_district".
 */
public class OfficeDistrictGenerator implements StructureGenerator {
    @Override
    public GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world) {
        return generate(spec, origin, world, false);
    }

    /** The component owns a flat grid. Never sample terrain outside its reserved site. */
    public GeneratedStructure generateGridForPlan(BuildingSpec spec, BlockPos origin) {
        return generate(spec, origin, null, true);
    }

    private GeneratedStructure generate(BuildingSpec spec, BlockPos origin, ServerWorld world, boolean strictService) {
        Map<String, Object> extra = spec != null ? spec.getExtra() : null;

        int rows = Math.clamp(getInt(extra, "rows", 3), 1, 32);
        int cols = Math.clamp(getInt(extra, "cols", 4), 1, 32);
        boolean includeRoads = getBool(extra);
        int roadWidth = Math.clamp(getInt(extra, "roadWidth", 3), 1, 63) | 1;
        int blockW = Math.clamp(getInt(extra, "blockWidth", 11), 7, 127) | 1;
        int blockD = Math.clamp(getInt(extra, "blockDepth", 11), 7, 127) | 1;
        int blockH = Math.max(10, getInt(extra, "blockHeight", 22));
        boolean stepped = extra != null && "stepped".equalsIgnoreCase(String.valueOf(extra.get("skyline")));
        // Reserve the road, two borders, lamp posts and a clear approach on each side.
        int clearance = includeRoads ? roadWidth + 6 : 1;
        int spacing = Math.min(128, Math.max(getInt(extra, "spacing", 18), Math.max(blockW, blockD) + clearance));

        // build module spec that routes to OfficeBlockGenerator via template
        var service = new OfficeRoofService.Report();
        BuildingSpec module = getBuildingSpec(blockW, blockD, blockH, spec);

        TerrainPolicy terrainPolicy = TerrainPolicyResolver.resolve(extra);
        int padDepth = clamp(getInt(extra, "terrainPadDepth", 2), 6);
        int clearHeight = clamp(getInt(extra, "terrainClearHeight", 6), 16);
        int terrainBudgetBlocks = clamp(getInt(extra, "terrainBudgetBlocks", 8000), 200000);

        GridPlan grid = new GridPlan(new GeneratorBackedPlan(module));
        boolean clusterRequested = ClusterLayoutConfig.isClusterMode(extra != null ? extra.get("layoutMode") : null);
        record FootingParams(int padDepth, int clearHeight, int range, FoundationType type) {}
        Map<Long, FootingParams> footingByRelXZ = new HashMap<>();
        Map<Long, BuildingSpec> modules = new HashMap<>();
        boolean clusterEnabled = false;
        if (clusterRequested && world != null) {
            int count = Math.max(1, rows * cols);
            int boxHalfX = Math.max(12, ((cols - 1) * spacing) / 2);
            int boxHalfZ = Math.max(12, ((rows - 1) * spacing) / 2);
            ClusterLayoutConfig cfg = ClusterLayoutConfig.fromExtra(extra, boxHalfX, boxHalfZ, count, spacing);
            BuildArea area = new BuildArea(cfg.halfX, cfg.halfZ);
            TerrainFields fields = TerrainFields.sample(world, origin, boxHalfX, boxHalfZ, 2);

            // Units: same template repeated, importance equal for now (future: primary/secondary).
            BuildingUnit unit = new BuildingUnit("office_block", blockW, blockD, blockH, 5);
            List<BuildingUnit> units = new ArrayList<>(count);
            for (int i = 0; i < count; i++) units.add(unit);

            List<BuildingPlacement> placed;
            if (isParcelLayout(extra)) {
                // C3：outline 驱动的确定性地块排布（把集群包围盒当作场地轮廓，切地块后大单体配大地块）。
                int y = origin.getY();
                int mnX = origin.getX() - cfg.halfX, mxX = origin.getX() + cfg.halfX;
                int mnZ = origin.getZ() - cfg.halfZ, mxZ = origin.getZ() + cfg.halfZ;
                OutlineShape site = new OutlineShape(
                        "polygon",
                        List.of(new BlockPos(mnX, y, mnZ), new BlockPos(mxX, y, mnZ),
                                new BlockPos(mxX, y, mxZ), new BlockPos(mnX, y, mxZ)),
                        null, 0, y, y);
                int road = Math.max(0, spacing - Math.max(blockW, blockD));
                placed = SiteLayoutPlanner.plan(site, origin, units, road);
                if (placed.isEmpty()) {
                    // 轮廓太小 / 切不出地块：回退到采样式 solver，保证行为不劣化。
                    placed = solveViaSampler(unit, units, area, fields, world, origin, cfg);
                }
            } else {
                placed = solveViaSampler(unit, units, area, fields, world, origin, cfg);
            }

            // If placement fails (too constrained), fall back to grid skeleton.
            if (placed.size() >= count) {
                clusterEnabled = true;
                grid.placements.clear();
                for (BuildingPlacement p : placed) {
                    int dx = p.originRel.getX();
                    int dz = p.originRel.getZ();


                    // Footing params derived from candidate metrics are not carried in v1; re-evaluate quickly via fields.
                    // This keeps logic consistent and still cheap.
                    int wEff = p.effectiveWidth();
                    int dEff = p.effectiveDepth();
                    TerrainFields.FootprintMetrics fm = fields.rectMetricsFromMinCorner(world, origin.getX() + dx, origin.getZ() + dz, wEff, dEff);
                    // The solver returns a minimum corner. Both terrain fitting and office generation use centers.
                    dx += wEff / 2;
                    dz += dEff / 2;
                    grid.placements.add(com.formacraft.common.skeleton.transform.BlockTransform.translate(dx, 0, dz));
                    modules.put(relKey(dx, dz), getBuildingSpec(wEff, dEff, blockH, spec));
                    int r = fm.range();
                    FoundationType ft = FoundationPlanner.chooseType(r, blockH, extra);
                    FoundationPlanner.Decision fd = FoundationPlanner.knobsFor(ft, r, blockH, padDepth, clearHeight);
                    footingByRelXZ.put(relKey(dx, dz), new FootingParams(fd.padDepth(), fd.clearHeight(), r, fd.type()));
                }
            }
        }
        final boolean clusterEnabledFinal = clusterEnabled;
        if (!clusterEnabledFinal) {
            new GridSkeleton(grid).generate(new SkeletonParams()
                    .put("rows", rows)
                    .put("cols", cols)
                    .put("spacingX", spacing)
                    .put("spacingZ", spacing));
        }

        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        var anchor = grid.placements.stream().min(java.util.Comparator.comparingDouble(
                t -> Math.hypot(t.dx, t.dz))).orElseThrow();
        for (var t : grid.placements) {
            long key = relKey(t.dx, t.dz);
            var footprint = modules.getOrDefault(key, module).getFootprint();
            int w = footprint.getWidth(), d = footprint.getDepth();
            minX = Math.min(minX, t.dx - w / 2);
            maxX = Math.max(maxX, t.dx + w / 2);
            minZ = Math.min(minZ, t.dz - d / 2);
            maxZ = Math.max(maxZ, t.dz + d / 2);
            if (stepped) {
                int distance = Math.abs(t.dx - anchor.dx) + Math.abs(t.dz - anchor.dz);
                int tiers = Math.min((blockH - 10) / 4, (distance + spacing - 1) / spacing);
                modules.put(key, getBuildingSpec(w, d, blockH - 4 * tiers, spec));
            }
        }

        boolean plaza = extra != null && "plaza".equalsIgnoreCase(String.valueOf(extra.get("publicSpace")));
        List<DistrictPaths.Lot> lots = new ArrayList<>();
        boolean routeCluster = includeRoads && clusterEnabled && (long)(maxX-minX+7)*(maxZ-minZ+7) <= 65536;
        if (routeCluster) for (var t : grid.placements) {
            var fp = modules.get(relKey(t.dx,t.dz)).getFootprint();
            lots.add(new DistrictPaths.Lot(t.dx,t.dz,fp.getWidth(),fp.getDepth()));
        }
        DistrictPaths paths = routeCluster ? new DistrictPaths(lots, origin, minX, minZ, maxX, maxZ,
                plaza, roadWidth, (x,z) -> world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,x,z)) : null;
        List<BlockPos> entrances = new ArrayList<>();
        PlanDispatcher dispatcher = (plan, o, wld) -> {
            if (plan instanceof GeneratorBackedPlan gbp) {
                BuildingSpec child = modules.getOrDefault(relKey(o.getX()-origin.getX(), o.getZ()-origin.getZ()), gbp.spec);
                if (child == null) return List.of();
                BlockPos origin2 = o;
                List<PlannedBlock> pad = List.of();
                if (wld != null && terrainPolicy == TerrainPolicy.ADAPTIVE) {
                    origin2 = TerrainFit.snapOrigin(wld, o, child);
                    int avg = TerrainFit.averageFootprintHeight(wld, origin2, child.getFootprint().getWidth(), child.getFootprint().getDepth());
                    int targetY = avg + 1;
                    // use style foundation language if possible
                    BlockState fill = Blocks.COBBLESTONE.getDefaultState();
                    if (spec != null) {
                        StyleProfile profile = StyleProfileRegistry.resolve(spec);
                        String fid = profile != null && profile.palette() != null ? profile.palette().foundation : null;
                        fill = getStateOrDefault(wld, fid, fill);
                    }
                    int pd = padDepth;
                    int ch = clearHeight;
                    if (clusterEnabledFinal) {
                        BlockPos rel = o.subtract(origin);
                        FootingParams fp = footingByRelXZ.get(relKey(rel.getX(), rel.getZ()));
                        if (fp != null) {
                            pd = fp.padDepth;
                            ch = fp.clearHeight;
                            if (fp.type == FoundationType.STILT) BuildReportContext.addFootingStiltUnit();
                            else if (pd > 0) BuildReportContext.addFootingPadUnit();
                        }
                    } else {
                        // non-cluster: treat as pad footing by default when ADAPTIVE is enabled
                        if (pd > 0) {
                            BuildReportContext.addFootingPadUnit();
                        }
                    }
                    BuildReportContext.setTerrainBudgetBlocks(terrainBudgetBlocks);
                    List<PlannedBlock> p0 = TerrainFit.adaptivePad(wld, origin2,
                            child.getFootprint().getWidth(),
                            child.getFootprint().getDepth(),
                            targetY,
                            fill,
                            pd,
                            ch);
                    int usedPd = pd;
                    int usedCh = ch;
                    int degradeSteps = 0;
                    if (terrainBudgetBlocks > 0 && p0.size() > terrainBudgetBlocks) {
                        BuildReportContext.addTerrainBudgetDegrade();
                        List<PlannedBlock> p1 = TerrainFit.adaptivePad(wld, origin2,
                                child.getFootprint().getWidth(),
                                child.getFootprint().getDepth(),
                                targetY,
                                fill,
                                0,
                                Math.max(0, Math.min(6, ch)));
                        if (p1.size() <= terrainBudgetBlocks) {
                            pad = p1;
                            usedPd = 0;
                            usedCh = Math.max(0, Math.min(6, ch));
                            degradeSteps = 1;
                        }
                        else {
                            BuildReportContext.addTerrainBudgetDegrade();
                            List<PlannedBlock> p2 = TerrainFit.adaptivePad(wld, origin2,
                                    child.getFootprint().getWidth(),
                                    child.getFootprint().getDepth(),
                                    targetY,
                                    fill,
                                    0,
                                    2);
                            if (p2.size() <= terrainBudgetBlocks) {
                                pad = p2;
                                usedPd = 0;
                                usedCh = 2;
                                degradeSteps = 2;
                            }
                            else {
                                BuildReportContext.addTerrainBudgetDegrade();
                                pad = List.of();
                                usedPd = 0;
                                usedCh = 0;
                                degradeSteps = 3;
                            }
                        }
                    } else {
                        pad = p0;
                    }

                    // report planned vs used
                    if (clusterEnabledFinal) {
                        BlockPos rel = o.subtract(origin);
                        FootingParams fp = footingByRelXZ.get(relKey(rel.getX(), rel.getZ()));
                        if (fp != null) {
                            BuildReportContext.addFoundationExecution(fp.type, fp.range, fp.padDepth, fp.clearHeight, usedPd, usedCh, degradeSteps);
                        }
                    } else {
                        if (pd > 0) {
                            int rr = TerrainFit.analyze(wld, origin2, child.getFootprint().getWidth(), child.getFootprint().getDepth()).range();
                            BuildReportContext.addFoundationExecution(FoundationType.FLAT_PAD, rr, pd, ch, usedPd, usedCh, degradeSteps);
                        }
                    }
                } else if (terrainPolicy == TerrainPolicy.FOLLOW) {
                    // no pad, no snap
                }
                if (paths != null) {
                    var fp = child.getFootprint();
                    var lot = new DistrictPaths.Lot(o.getX()-origin.getX(), o.getZ()-origin.getZ(),
                            fp.getWidth(),fp.getDepth());
                    Direction front = paths.connect(lot, origin2.getY());
                    if (front != null) child.getExtra().put("layout", Map.of("entranceFacing", front.name()));
                }
                if (includeRoads && !clusterEnabledFinal) {
                    entrances.add(origin2.south(child.getFootprint().getDepth() / 2));
                }
                var generator = GenerationHub.routeStructure(child);
                var generated = generator instanceof OfficeBlockGenerator office
                        ? office.generate(child,origin2,wld,service) : generator.generate(child,origin2,wld);
                List<PlannedBlock> building = generated.getBlocks();
                if (pad.isEmpty()) return building;
                List<PlannedBlock> merged = new ArrayList<>(pad.size() + building.size());
                merged.addAll(pad);
                merged.addAll(building);
                return merged;
            }
            return List.of();
        };

        List<PlannedBlock> blocks = new ArrayList<>(Math.max(8000, rows * cols * 2500));
        blocks.addAll(new GridInterpreter(dispatcher).interpret(grid, origin, world));

        if (strictService && OfficeRoofService.enabled(spec) && service.placed != rows * cols) {
            String reason = "办公街区检修区未全部生成" + service.summary();
            throw new com.formacraft.common.typology.TypologyGenerationException(
                    "office_district", "E_DISTRICT_ROOF_ACCESS", reason, List.of(reason));
        }

        // Optional road network (PATH_POLYLINE) connecting grid rows/cols
        if (includeRoads) {
            // StyleProfile: let style drive material language (v1). extra can override later.
            BuildingStyle style = (spec != null && spec.getStyle() != null) ? spec.getStyle() : BuildingStyle.MODERN;
            StyleProfile profile = StyleProfileRegistry.resolveByExtra(extra, style);
            String roadId = profile != null && profile.palette() != null ? profile.palette().floor : null;
            String borderId = profile != null && profile.palette() != null ? profile.palette().trim : null;
            BlockState road = getStateOrDefault(world, roadId, Blocks.GRAY_CONCRETE.getDefaultState());
            BlockState border = getStateOrDefault(world, borderId, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());

            // palette + style-driven defaults (explicit extra knobs always win elsewhere)
            String paletteId = null;
            if (extra != null && extra.get("paletteId") != null) paletteId = String.valueOf(extra.get("paletteId")).trim();
            var details = profile != null ? profile.details() : null;
            String eavesProfile = details != null ? details.eavesProfile : null;
            String ornamentProfile = details != null ? details.ornamentProfile : null;
            if ((paletteId == null || paletteId.isBlank()) && details != null && details.paletteId != null && !details.paletteId.isBlank()) {
                paletteId = details.paletteId.trim();
            }

            boolean roadLamps = false;
            if (extra != null) {
                Object v = extra.get("roadLamps");
                if (v == null) v = extra.get("road_lamps");
                if (v instanceof Boolean b) roadLamps = b;
                else if (v != null) {
                    String s = String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT);
                    if (!s.isEmpty()) roadLamps = s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on");
                }
            }
            boolean neon = eavesProfile != null && eavesProfile.toLowerCase(java.util.Locale.ROOT).contains("neon");
            boolean cyber = ornamentProfile != null && (ornamentProfile.toLowerCase(java.util.Locale.ROOT).contains("cyber") || ornamentProfile.toLowerCase(java.util.Locale.ROOT).contains("sign"));
            if (!roadLamps && (neon || cyber)) roadLamps = true;

            BlockState lamp = neon ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.LANTERN.getDefaultState();
            BlockState post = cyber ? Blocks.IRON_BARS.getDefaultState() : Blocks.COBBLESTONE_WALL.getDefaultState();
            // If paletteId is available, prefer semantic lighting/decor materials (fallback to the above defaults).
            if (paletteId != null && !paletteId.isBlank()) {
                lamp = PaletteResolver.pick(world, paletteId, "ROAD_LIGHT", origin, 0x0D15A11CL, lamp);
                lamp = PaletteResolver.pick(world, paletteId, "LIGHTING", origin, 0x0D15A11DL, lamp);
                post = PaletteResolver.pick(world, paletteId, "DECOR_DETAIL", origin, 0x0D15A11EL, post);
            }
            PathRoadInterpreter roadInterp = new PathRoadInterpreter(road, border, true, paletteId, lamp, post, ornamentProfile);

            // Keep irregular clusters free of grid cuts. Route only around their occupied bounds.
            int margin = roadWidth / 2 + 4;
            int west = minX - margin, east = maxX + margin;
            int north = minZ - margin, south = maxZ + margin;
            int x0 = -((cols - 1) * spacing) / 2;
            int z0 = -((rows - 1) * spacing) / 2;
            int streetsZ = clusterEnabled || spacing < blockD + clearance ? 1 : rows;
            int streetsX = clusterEnabled || spacing < blockW + clearance ? 1 : cols;
            var xs = streetAxes(west, east, streetsX, x0, spacing);
            var zs = streetAxes(north, south, streetsZ, z0, spacing);
            var approaches = new ArrayList<PlannedBlock>();
            var reserved = new java.util.HashSet<Long>();
            if (paths != null) {
                if (plaza) paths.landscape(world::isAir);
                reserved.addAll(paths.reserved());
                approaches.addAll(paths.changes());
            }
            if (!clusterEnabled && streetsZ == rows) {
                for (var entry : entrances) {
                    int row = (entry.getZ() - origin.getZ() - blockD / 2 - z0) / spacing;
                    int street = origin.getZ() + zs.get(row + 1);
                    addApproach(approaches, reserved, entry, street, roadWidth, blockW, plaza, world);
                }
            }
            for (int z : zs) {
                var path = List.of(new BlockPos(west, 0, z), new BlockPos(east, 0, z));
                appendStreet(blocks, roadInterp, path, roadWidth, roadLamps, origin, world, xs, true, reserved);
            }
            for (int x : xs) {
                var path = List.of(new BlockPos(x, 0, north), new BlockPos(x, 0, south));
                appendStreet(blocks, roadInterp, path, roadWidth, roadLamps, origin, world, zs, false, reserved);
            }
            blocks.addAll(approaches);
        }
        String desc = String.format("OfficeDistrict (rows=%d, cols=%d, spacing=%d, skyline=%s)",
                rows, cols, spacing, stepped ? "stepped" : "uniform");
        if (includeRoads && clusterEnabled) {
            desc += paths == null ? " · 步道超出规划范围" : " · 步道接入 " + paths.connected() + "/" + lots.size();
        }
        return new GeneratedStructure(null, origin, desc + service.summary(), blocks);
    }

    private static void addApproach(List<PlannedBlock> out, java.util.Set<Long> reserved,
                                    BlockPos entry, int street, int width, int buildingWidth,
                                    boolean plaza, ServerWorld world) {
        int curb = street - width / 2 - 1;
        int run = curb - entry.getZ();
        int grade = world == null ? entry.getY()
                : world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, entry.getX(), street);
        var surface = approachProfile(run, grade - entry.getY());
        if (surface.isEmpty()) return;
        int delta = grade - entry.getY();
        List<PlannedBlock> pending = new ArrayList<>();
        int half = plaza && delta == 0 ? Math.min(4, buildingWidth / 2 - 1) : 1;
        var hedge = Blocks.AZALEA_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
        for (int i = 1; i < run; i++) {
            var section = surface.get(i - 1);
            int extent = i <= 5 ? half : 1;
            for (int x = -extent; x <= extent; x++) {
                var pos = entry.add(x, section.offset(), i);
                boolean planted = extent >= 3 && Math.abs(x) == extent && i >= 2 && i < run - 1;
                if (!BuildConstraintContext.allow(pos) || !BuildConstraintContext.allow(pos.up())
                        || !BuildConstraintContext.allow(pos.up(2))) return;
                if (world != null) {
                    int ground = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
                    if (pos.getY() - ground > 3 || ground - pos.getY() > 3) return;
                    for (int y = ground; y < pos.getY(); y++) {
                        var base = new BlockPos(pos.getX(), y, pos.getZ());
                        if (!BuildConstraintContext.allow(base)) return;
                        pending.add(new PlannedBlock(base, Blocks.STONE_BRICKS.getDefaultState()));
                    }
                }
                boolean edge = extent >= 3 && Math.abs(x) == extent;
                boolean light = edge && i == 1;
                boolean bench = planted && x < 0 && i >= 3 && run >= 6;
                var base = light ? Blocks.SEA_LANTERN.getDefaultState()
                        : bench ? Blocks.SMOOTH_STONE.getDefaultState()
                        : planted ? Blocks.MOSS_BLOCK.getDefaultState() : section.state();
                var detail = planted ? hedge : Blocks.AIR.getDefaultState();
                if (bench) detail = Blocks.SPRUCE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.WEST);
                else if (planted && i >= 3) detail = Blocks.OXEYE_DAISY.getDefaultState();
                pending.add(new PlannedBlock(pos, base));
                pending.add(new PlannedBlock(pos.up(), detail));
                // Leave optional wall banners flanking the door intact.
                if (i != 1 || x == 0) pending.add(new PlannedBlock(pos.up(2), Blocks.AIR.getDefaultState()));
            }
        }
        for (var change : pending) reserved.add(relKey(change.getPos().getX(), change.getPos().getZ()));
        out.addAll(pending);
    }

    record ApproachStep(int offset, BlockState state) {}

    static List<ApproachStep> approachProfile(int run, int delta) {
        // First and last paving cells meet the door and curb at their respective elevations.
        if (run < 2 || Math.abs(delta) > run - 2) return List.of();
        int segments = Math.max(1, run - 2);
        var result = new ArrayList<ApproachStep>(run - 1);
        for (int i = 0; i < run - 1; i++) {
            int offset = (int) Math.round((double) delta * i / segments);
            boolean up = i > 0 && offset > Math.round((double) delta * (i - 1) / segments);
            boolean down = i < run - 2 && offset > Math.round((double) delta * (i + 1) / segments);
            var state = up || down ? Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, up ? Direction.SOUTH : Direction.NORTH)
                    : Blocks.SMOOTH_STONE.getDefaultState();
            result.add(new ApproachStep(offset, state));
        }
        return result;
    }

    private static List<Integer> streetAxes(int first, int last, int count, int base, int spacing) {
        List<Integer> axes = new ArrayList<>();
        axes.add(first);
        for (int i = 1; i < count; i++) axes.add(base + i * spacing - spacing / 2);
        axes.add(last);
        return axes;
    }

    private static void appendStreet(List<PlannedBlock> blocks, PathRoadInterpreter interpreter,
                                     List<BlockPos> path, int width, boolean lamps, BlockPos origin,
                                     ServerWorld world, List<Integer> crossings, boolean alongX, java.util.Set<Long> reserved) {
        var plan = new PolylinePathPlan(path, width, world != null, lamps, 10);
        int center = alongX ? path.getFirst().getZ() : path.getFirst().getX();
        int half = width / 2;
        for (var change : interpreter.interpret(plan, origin, world)) {
            int x = change.getPos().getX() - origin.getX();
            int z = change.getPos().getZ() - origin.getZ();
            // Curbs, signs and lamps lie outside this road's carriageway.
            if (Math.abs((alongX ? z : x) - center) > half) {
                if (reserved.contains(relKey(change.getPos().getX(), change.getPos().getZ()))) continue;
                int along = alongX ? x : z;
                if (crossings.stream().anyMatch(axis -> Math.abs(axis - along) <= half)) continue;
            }
            blocks.add(change);
        }
    }

    private static @NotNull BuildingSpec getBuildingSpec(int blockW, int blockD, int blockH, BuildingSpec parent) {
        BuildingSpec module = new BuildingSpec();
        module.setType(BuildingType.HOUSE);
        module.setStyle(parent != null && parent.getStyle() != null ? parent.getStyle() : BuildingStyle.MODERN);
        module.setFootprint(new Footprint(blockW, blockD));
        module.setHeight(blockH);
        module.setFloors(Math.max(1, blockH / 6));

        Materials m = new Materials();
        m.setWall("minecraft:light_gray_concrete");
        m.setWindow("minecraft:glass_pane");
        m.setFloor("minecraft:smooth_stone");
        m.setRoof("minecraft:smooth_stone");
        module.setMaterials(m);

        Features f = new Features();
        f.setHasWindows(parent == null || parent.getFeatures() == null || parent.getFeatures().hasWindows());
        f.setHasStairs(parent == null || parent.getFeatures() == null || parent.getFeatures().hasStairs());
        f.setHasDoor(true);
        f.setHasRoof(true);
        f.setHasRoofDecoration(false);
        f.setFloorCount(Math.max(1, blockH / 6));
        module.setFeatures(f);

        StyleOptions so = new StyleOptions();
        so.setRoofType("flat");
        so.setWindowRatio(0.6);
        module.setStyleOptions(parent != null && parent.getStyleOptions() != null ? parent.getStyleOptions() : so);

        // Propagate extra knobs from district to blocks (styleProfileId/paletteId/ornament defaults etc.)
        java.util.Map<String, Object> extra = new java.util.HashMap<>();
        extra.put("template", "office_block");
        extra.put("manualDoor", true);
        if (parent != null && parent.getExtra() != null) {
            Object pid = parent.getExtra().get("paletteId");
            if (pid != null) extra.put("paletteId", String.valueOf(pid).trim());
            Object sid = parent.getExtra().get("styleProfileId");
            if (sid != null) extra.put("styleProfileId", String.valueOf(sid).trim());
        }
        if (OfficeRoofService.enabled(parent)) extra.put("roofService",true);
        module.setExtra(extra);
        return module;
    }

    private BlockState getStateOrDefault(ServerWorld world, String id, BlockState def) {
        if (id == null || id.isBlank()) return def;
        try {
            var ident = net.minecraft.util.Identifier.tryParse(id);
            if (ident == null) return def;
            return net.minecraft.registry.Registries.BLOCK.get(ident).getDefaultState();
        } catch (Exception e) {
            return def;
        }
    }

    private static int getInt(Map<String, Object> extra, String key, int def) {
        return StructureSpecParsers.mapInt(extra, key, def);
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(max, v));
    }

    private static long relKey(int dx, int dz) {
        return (((long) dx) << 32) ^ (dz & 0xffffffffL);
    }

    /**
     * C3：是否启用 outline 驱动的地块排布（opt-in）。
     * 触发条件：{@code extra.layoutMode == "parcel"} 或 {@code extra.siteLayout} 为真值。
     * 默认关闭，保持既有采样式排布行为不变。
     */
    private static boolean isParcelLayout(Map<String, Object> extra) {
        if (extra == null) return false;
        Object lm = extra.get("layoutMode");
        if (lm != null && "parcel".equalsIgnoreCase(String.valueOf(lm).trim())) {
            return true;
        }
        Object sl = extra.get("siteLayout");
        if (sl instanceof Boolean b) return b;
        if (sl != null) {
            String s = String.valueOf(sl).trim().toLowerCase();
            return s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on")
                    || s.equals("parcel");
        }
        return false;
    }

    /** 既有采样式排布：CandidateGenerator + PlacementSolver。 */
    private static List<BuildingPlacement> solveViaSampler(BuildingUnit unit, List<BuildingUnit> units,
                                                           BuildArea area, TerrainFields fields,
                                                           ServerWorld world, BlockPos origin,
                                                           ClusterLayoutConfig cfg) {
        List<Candidate> cands = CandidateGenerator.generate(unit, area, fields, world, origin, cfg);
        Map<String, List<Candidate>> byId = new HashMap<>();
        byId.put(unit.id, cands);
        return PlacementSolver.solve(units, byId, cfg.minGap, cfg.maxBacktrack, cfg);
    }

    private static boolean getBool(Map<String, Object> extra) {
        if (extra == null) return true;
        Object v = extra.get("includeRoads");
        if (v == null) return true;
        if (v instanceof Boolean b) return b;
        String s = String.valueOf(v).trim().toLowerCase();
        if (s.isEmpty()) return true;
        return s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y") || s.equals("on");
    }
}


