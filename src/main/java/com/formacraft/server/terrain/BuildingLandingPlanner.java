package com.formacraft.server.terrain;

import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.MassComponentKinds;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.network.LlmPlanTerrainBounds;
import com.formacraft.server.build.BuildConstraintContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/** Local earthwork for component buildings. Heights are first air above solid ground. */
public final class BuildingLandingPlanner {
    private BuildingLandingPlanner() {}
    private static final int MAX_SUPPORT = 96;
    private static final int MAX_CUT = 32;
    /** Horizontal reach of automatic slope / berm cuts around a single building. */
    private static final int MAX_SLOPE_DISTANCE = 5;
    private static final int MAX_AREA = 16384;
    private static final int MAX_EDITS = 200000;

    public interface Ground {
        int surfaceY(int x, int z);
        default int placementY(int x, int z) { return surfaceY(x,z); }
        BlockState state(BlockPos pos);
        default boolean bearing(BlockPos pos) {
            BlockState s=state(pos);
            return !s.isAir() && s.getFluidState().isEmpty() && !s.isReplaceable();
        }
        int bottomY();
    }

    public record Site(LlmPlanTerrainBounds.Bounds body, GlobalConstraints.Facing facing) {}
    public record Result(List<PlannedBlock> blocks, int dy, String problem, int supports, int steps,
                         Map<Site,Integer> siteShifts, int deferredAccess) {
        public Result(List<PlannedBlock> blocks, int dy, String problem, int supports, int steps) {
            this(blocks,dy,problem,supports,steps,Map.of(),0);
        }
        public int displacement(BlockPos original) {
            return siteShifts.isEmpty()?dy:siteShifts.get(nearestSite(original,new ArrayList<>(siteShifts.keySet())));
        }
    }

    public static Ground ground(ServerWorld world) {
        return new Ground() {
            public int placementY(int x, int z) {
                return TerrainSampling.placementY(world, x, z);
            }
            public int surfaceY(int x, int z) {
                if (!TerrainSampling.isColumnReady(world, x, z)) return placementY(x, z);
                int y = placementY(x,z);
                while (y > world.getBottomY()) {
                    BlockPos p = new BlockPos(x,y-1,z);
                    BlockState s = TerrainSampling.blockStateIfReady(world, p);
                    if (s == null) break;
                    if (s.isSolidBlock(world,p)) break;
                    y--;
                }
                return y;
            }
            public BlockState state(BlockPos pos) {
                BlockState s = TerrainSampling.blockStateIfReady(world, pos);
                return s != null ? s : Blocks.AIR.getDefaultState();
            }
            public boolean bearing(BlockPos pos) {
                if (pos == null || !com.formacraft.server.world.WorldBuildBounds.isChunkReady(world, pos)) return false;
                BlockState s = world.getBlockState(pos);
                return Ground.super.bearing(pos) && s.isSolidBlock(world,pos)
                        && !s.isIn(net.minecraft.registry.tag.BlockTags.LOGS)
                        && !s.isIn(net.minecraft.registry.tag.BlockTags.LEAVES);
            }
            public int bottomY() { return world.getBottomY(); }
        };
    }

    /**
     * When stilts/piles are authored in the plan, {@link #prepare} is skipped so automatic
     * cobble piers do not fill the underfloor void. Drop those post columns to solid bed
     * (through water) using the authored post material, without shifting dy.
     */
    public static List<PlannedBlock> extendAuthoredSupportsToGround(List<PlannedBlock> input, Ground ground) {
        if (input == null || input.isEmpty() || ground == null) return input;
        Map<BlockPos, BlockState> solids = new HashMap<>();
        for (PlannedBlock pb : input) {
            if (pb == null || pb.getPos() == null || pb.getTargetState() == null || pb.getTargetState().isAir()) continue;
            solids.put(pb.getPos(), pb.getTargetState());
        }
        if (solids.isEmpty()) return input;
        Map<Long, Integer> bottoms = new HashMap<>();
        Map<Long, BlockState> bottomState = new HashMap<>();
        for (var e : solids.entrySet()) {
            BlockPos p = e.getKey();
            long k = key(p.getX(), p.getZ());
            Integer prev = bottoms.get(k);
            if (prev == null || p.getY() < prev) {
                bottoms.put(k, p.getY());
                bottomState.put(k, e.getValue());
            }
        }
        List<PlannedBlock> extras = new ArrayList<>();
        int added = 0;
        for (var e : bottoms.entrySet()) {
            long k = e.getKey();
            int bottom = e.getValue();
            BlockState post = bottomState.get(k);
            if (post == null || post.isAir() || !looksLikeAuthoredPost(post)) continue;
            int x = (int) (k >> 32);
            int z = (int) k;
            // Count only neighboring post columns (ignore adjacent floor decks / walls).
            int neighbors = 0;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                long nk = key(x + d[0], z + d[1]);
                Integer nBottom = bottoms.get(nk);
                BlockState nPost = bottomState.get(nk);
                if (nBottom != null && nBottom == bottom && nPost != null && looksLikeAuthoredPost(nPost)) {
                    neighbors++;
                }
            }
            if (neighbors > 1) continue;
            int bed = ground.surfaceY(x, z);
            if (bed <= ground.bottomY()) continue;
            if (bottom <= bed) continue;
            if (bottom - bed > MAX_SUPPORT) continue;
            for (int y = bed; y < bottom && added < MAX_EDITS; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (solids.containsKey(p)) continue;
                if (!BuildConstraintContext.allow(p)) continue;
                extras.add(new PlannedBlock(p, post, com.formacraft.common.build.GeometrySource.generated("stilt_anchor")));
                added++;
            }
        }
        if (extras.isEmpty()) return input;
        List<PlannedBlock> out = new ArrayList<>(input.size() + extras.size());
        out.addAll(extras);
        out.addAll(input);
        return out;
    }

    private static boolean looksLikeAuthoredPost(BlockState state) {
        // String match only — BlockTags may be unbound in unit tests.
        String id = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath();
        return id.contains("_log") || id.contains("stem") || id.endsWith("_wood")
                || id.contains("pillar") || id.contains("fence");
    }

    public static List<Site> sites(LlmPlan plan, BlockPos origin) {
        if (plan == null || plan.mode() != LlmPlan.Mode.build || plan.components() == null || plan.usesPlanProgramMode())
            return List.of();
        plan = com.formacraft.common.llm.parser.LlmPlanAnchorNormalizer.normalize(plan);
        Map<String, Slot> slots = new HashMap<>();
        if (plan.layout() != null && plan.layout().slots() != null)
            for (Slot s : plan.layout().slots()) if (s != null) slots.put(s.slotId(), s);
        List<Site> out = new ArrayList<>();
        for (Component c : plan.components()) {
            // Attachments/plates never become independent pads — including special typology envelopes.
            if (MassComponentKinds.isPlate(c) || MassComponentKinds.hostId(c) != null) continue;
            if ("STRUCTURE".equalsIgnoreCase(c.componentType())
                    && (c.params()!=null && "courtyard_compound".equals(c.params().get("typology_id"))
                    || c.features()!=null && c.features().contains("typology:courtyard_compound"))) {
                var params=com.formacraft.common.typology.TypologyParamResolver.merge("courtyard_compound",c);
                var spec=new com.formacraft.common.model.build.BuildingSpec();
                spec.setExtra(params);
                Slot slot=slots.get(c.slotId());
                Vec3i a=slot!=null && slot.anchor()!=null?slot.anchor():new Vec3i(0,0,0);
                Vec3i r=c.relativePosition()!=null?c.relativePosition():new Vec3i(0,0,0);
                out.add(com.formacraft.server.generation.typology.builder.CourtyardCompoundBuilder.landingSite(
                        spec,origin.add(a.x()+r.x(),a.y()+r.y(),a.z()+r.z())));
                continue;
            }
            if ("STRUCTURE".equalsIgnoreCase(c.componentType())
                    && (c.params()!=null && "tailiang_timber_hall".equals(c.params().get("typology_id"))
                    || c.features()!=null && c.features().contains("typology:tailiang_timber_hall"))) {
                var params=com.formacraft.common.typology.TypologyParamResolver.merge("tailiang_timber_hall",c);
                var envelope=com.formacraft.server.generation.typology.builder.TailiangTimberHallBuilder.envelope(params);
                var p=new com.formacraft.common.typology.TypologyParams(params);
                var facing=GlobalConstraints.Facing.SOUTH;
                try { facing=GlobalConstraints.Facing.valueOf(p.strVal("facing","SOUTH").toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException ignored) { }
                Slot slot=slots.get(c.slotId());
                Vec3i a=slot!=null && slot.anchor()!=null?slot.anchor():new Vec3i(0,0,0);
                Vec3i r=c.relativePosition()!=null?c.relativePosition():new Vec3i(0,0,0);
                BlockPos base=origin.add(a.x()+r.x(),a.y()+r.y(),a.z()+r.z());
                int w=envelope.outerWidth(),d=envelope.outerDepth();
                int x0="corner".equalsIgnoreCase(p.strVal("anchorMode","center"))?0:-w/2;
                int z0="corner".equalsIgnoreCase(p.strVal("anchorMode","center"))?0:-d/2;
                int minX=Integer.MAX_VALUE,minZ=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,maxZ=Integer.MIN_VALUE;
                for(int x:new int[]{x0,x0+w-1}) for(int z:new int[]{z0,z0+d-1}) {
                    int rx=x,rz=z;
                    switch(facing) {
                        case NORTH -> {rx=-x;rz=-z;}
                        case EAST -> {rx=z;rz=-x;}
                        case WEST -> {rx=-z;rz=x;}
                        default -> {}
                    }
                    minX=Math.min(minX,rx);maxX=Math.max(maxX,rx);
                    minZ=Math.min(minZ,rz);maxZ=Math.max(maxZ,rz);
                }
                out.add(new Site(new LlmPlanTerrainBounds.Bounds(base.getX()+minX,base.getY(),base.getZ()+minZ,
                        base.getX()+maxX,base.getY()+envelope.height()-1,base.getZ()+maxZ),facing));
                continue;
            }
            if("STRUCTURE".equalsIgnoreCase(c.componentType()) && c.params()!=null
                    && ("gothic_cathedral_hall".equals(c.params().get("typology_id"))
                    || c.features()!=null && c.features().contains("typology:gothic_cathedral_hall"))) {
                Slot slot=slots.get(c.slotId());
                Vec3i anchor=slot!=null && slot.anchor()!=null?slot.anchor():new Vec3i(0,0,0);
                Vec3i relative=c.relativePosition()!=null?c.relativePosition():new Vec3i(0,0,0);
                BlockPos base=origin.add(anchor.x()+relative.x(),anchor.y()+relative.y(),anchor.z()+relative.z());
                int width=c.dimensions()!=null?c.dimensions().width():25;
                int depth=c.dimensions()!=null?c.dimensions().depth():45;
                int height=c.dimensions()!=null?c.dimensions().height():40;
                var facing=GlobalConstraints.Facing.valueOf(String.valueOf(c.params().getOrDefault("facing","SOUTH")).toUpperCase(Locale.ROOT));
                base=com.formacraft.server.generation.typology.builder.GothicCathedralHallBuilder.cornerOrigin(
                        base,net.minecraft.util.math.Direction.valueOf(facing.name()),width,depth,
                        String.valueOf(c.params().getOrDefault("anchorMode","center")));
                int dx=width-1,dz=depth-1;
                int minX=0,maxX=dx,minZ=0,maxZ=dz;
                switch(facing) {
                    case NORTH -> {minX=-dx;maxX=0;minZ=-dz;maxZ=0;}
                    case EAST -> {maxX=dz;minZ=-dx;maxZ=0;}
                    case WEST -> {minX=-dz;maxX=0;maxZ=dx;}
                    default -> {}
                }
                out.add(new Site(new LlmPlanTerrainBounds.Bounds(base.getX()+minX,base.getY(),base.getZ()+minZ,
                        base.getX()+maxX,base.getY()+height-1,base.getZ()+maxZ),facing));
                continue;
            }
            // Independent building shells (MASS*/TOWER/GATE/HALL + typology STRUCTURE).
            // Attached host_id satellites and plates are never separate landing sites.
            if (!isIndependentLandingHost(c) || c.dimensions() == null) continue;
            var b = ComponentFootprintUtil.bounds(c);
            if (b == null) continue;
            Slot slot = slots.get(c.slotId());
            Vec3i a = slot != null && slot.anchor() != null ? slot.anchor() : new Vec3i(0, 0, 0);
            // ComponentFootprintUtil.bounds already includes relative_position — only add slot anchor.
            BlockPos offset = origin.add(a.x(), a.y(), a.z());
            var bounds = new LlmPlanTerrainBounds.Bounds(offset.getX() + b.minX(), offset.getY() + b.minY(),
                    offset.getZ() + b.minZ(), offset.getX() + b.maxX() - 1,
                    offset.getY() + b.maxY() - 1, offset.getZ() + b.maxZ() - 1);
            var facing = slot != null ? slot.facing() : null;
            if (facing == null && plan.globalConstraints() != null) facing = plan.globalConstraints().facing();
            // Component compiler's legacy facade labels are opposite to Minecraft world directions.
            if(facing==null) facing=GlobalConstraints.Facing.SOUTH;
            facing=switch(facing) {
                case NORTH -> GlobalConstraints.Facing.SOUTH;
                case SOUTH -> GlobalConstraints.Facing.NORTH;
                case EAST -> GlobalConstraints.Facing.WEST;
                case WEST -> GlobalConstraints.Facing.EAST;
            };
            out.add(new Site(bounds, facing));
        }
        return out;
    }

    /**
     * Whole-building terrain pad hosts. Classification: GEOMETRY host inventory —
     * plates / attached satellites excluded; independent TOWER/GATE/HALL/MASS* included.
     */
    static boolean isIndependentLandingHost(Component c) {
        if (c == null || c.componentType() == null) return false;
        if (MassComponentKinds.isPlate(c)) return false;
        if (MassComponentKinds.hostId(c) != null) return false;
        String t = c.componentType().trim().toUpperCase(Locale.ROOT);
        if (MassComponentKinds.isHostMass(t) || "GATE".equals(t) || "HALL".equals(t)) {
            return true;
        }
        if (!"STRUCTURE".equals(t)) return false;
        // Accessory STRUCTURE (stairs/bridges) must not create pads; typology shells may.
        if (c.params() != null && Boolean.TRUE.equals(c.params().get("exterior"))) {
            return false;
        }
        boolean hasTypology = false;
        if (c.features() != null) {
            for (String f : c.features()) {
                if (f == null) continue;
                String fl = f.toLowerCase(Locale.ROOT);
                if (fl.startsWith("stair") || fl.contains("stair:")
                        || fl.contains("bridge") || fl.contains("fence")
                        || fl.contains("railing") || fl.contains("path")
                        || fl.contains("column") || fl.contains("pillar")
                        || fl.contains("porch")) {
                    return false;
                }
                if (fl.startsWith("typology:")) hasTypology = true;
            }
        }
        if (!hasTypology && c.params() != null) {
            Object tid = c.params().get("typology_id");
            if (tid == null) tid = c.params().get("typologyId");
            if (tid == null) tid = c.params().get("structural_typology");
            hasTypology = tid != null && !String.valueOf(tid).isBlank();
        }
        return hasTypology;
    }

    public static Result prepare(List<PlannedBlock> input, List<Site> sites, Ground ground,
                                 GlobalConstraints.TerrainStrategy strategy, boolean stilt, BlockState fill) {
        return prepare(input,sites,ground,strategy,stilt,fill,TerrainSupportPolicy.automatic());
    }

    public static Result prepare(List<PlannedBlock> input, List<Site> sites, Ground ground,
                                 GlobalConstraints.TerrainStrategy strategy, boolean stilt, BlockState fill, TerrainSupportPolicy policy) {
        if(policy.material()!=null) fill=policy.material();
        if(sites.size()<2 || stilt || strategy==GlobalConstraints.TerrainStrategy.PRESERVE)
            return prepareRigid(input,sites,ground,strategy,stilt,fill,policy);
        long area=sites.stream().mapToLong(s->(long)s.body().expand(4).width()*s.body().expand(4).depth()).sum();
        if(area>MAX_AREA) return failure(input,"建筑占地过大，建议分批生成或缩小范围。");
        int[] parents=landingGroups(sites);
        Map<Integer,List<Site>> groups=new LinkedHashMap<>();
        for(int i=0;i<sites.size();i++) groups.computeIfAbsent(root(parents,i),k->new ArrayList<>()).add(sites.get(i));
        if(groups.size()==1) return prepareRigid(input,sites,ground,strategy,stilt,fill,policy);
        Map<Integer,List<PlannedBlock>> grouped=new HashMap<>();
        for(var block:input) {
            int owner=sites.indexOf(nearestSite(block.getPos(),sites));
            grouped.computeIfAbsent(root(parents,owner),k->new ArrayList<>()).add(block);
        }
        List<PlannedBlock> combined=new ArrayList<>();
        Map<Site,Integer> shifts=new LinkedHashMap<>();
        Map<BlockPos,BlockState> occupied=new HashMap<>();
        int supports=0,steps=0,deferred=0;
        for(var group:groups.entrySet()) {
            if(!grouped.containsKey(group.getKey())) return prepareRigid(input,sites,ground,strategy,false,fill,policy);
            var result=prepareRigid(grouped.get(group.getKey()),group.getValue(),ground,strategy,false,fill,false,policy);
            if(result.problem()!=null) return failure(input,result.problem());
            Map<BlockPos,BlockState> finalGroup=new HashMap<>();
            result.blocks().forEach(p->finalGroup.put(p.getPos(),p.getTargetState()));
            for(var entry:finalGroup.entrySet()) {
                BlockState previous=occupied.putIfAbsent(entry.getKey(),entry.getValue());
                if(previous!=null&&!previous.equals(entry.getValue()))
                    return prepareRigid(input,sites,ground,strategy,false,fill,policy);
            }
            combined.addAll(result.blocks());supports+=result.supports();steps+=result.steps();deferred+=result.deferredAccess();
            group.getValue().forEach(site->shifts.put(site,result.dy()));
        }
        if(combined.size()-input.size()>MAX_EDITS) return failure(input,"地形改动过多，建议分批生成。");
        return new Result(combined,0,null,supports,steps,Collections.unmodifiableMap(shifts),deferred);
    }

    private static int root(int[] parents,int i) {
        while(parents[i]!=i) {parents[i]=parents[parents[i]];i=parents[i];}
        return i;
    }

    /** Chebyshev gap between inclusive AABBs; 0 = overlapping/touching, 1 = one-block flush. */
    static int horizontalGap(LlmPlanTerrainBounds.Bounds a, LlmPlanTerrainBounds.Bounds b) {
        int dx = Math.max(0, Math.max(a.minX() - b.maxX(), b.minX() - a.maxX()));
        int dz = Math.max(0, Math.max(a.minZ() - b.maxZ(), b.minZ() - a.maxZ()));
        return Math.max(dx, dz);
    }

    /** Sharing an edge or corner joins shells; isolated path blocks cannot join detached houses. */
    static int[] landingGroups(List<Site> sites) {
        int[] parents=new int[sites.size()];
        for(int i=0;i<parents.length;i++) {
            parents[i]=i;
            for(int j=0;j<i;j++) {
                if(horizontalGap(sites.get(i).body(),sites.get(j).body())<=1)
                    parents[root(parents,i)]=root(parents,j);
            }
        }
        for(int i=0;i<parents.length;i++) parents[i]=root(parents,i);
        return parents;
    }

    static Site nearestSite(BlockPos p,List<Site> sites) {
        return sites.stream().min(Comparator.comparingLong(site->{
            var b=site.body();
            long dx=Math.max(0,Math.max(b.minX()-p.getX(),p.getX()-b.maxX()));
            long dz=Math.max(0,Math.max(b.minZ()-p.getZ(),p.getZ()-b.maxZ()));
            return dx*dx+dz*dz;
        })).orElseThrow();
    }

    private static Result prepareRigid(List<PlannedBlock> input, List<Site> sites, Ground ground,
                                 GlobalConstraints.TerrainStrategy strategy, boolean stilt, BlockState fill, TerrainSupportPolicy policy) {
        return prepareRigid(input,sites,ground,strategy,stilt,fill,true,policy);
    }

    static Result prepareRigid(List<PlannedBlock> input, List<Site> sites, Ground ground,
                                 GlobalConstraints.TerrainStrategy strategy, boolean stilt, BlockState fill, boolean transition, TerrainSupportPolicy policy) {
        return prepareRigid(input,sites,ground,strategy,stilt,fill,transition,policy,sites);
    }

    // Use the whole compound footprint even when split-level wings land separately.
    // Never treat a shared seam or an interior floor opening as a terrace edge.
    private static boolean outside(List<Site> footprint,int x,int z) {
        for(var unit:footprint) {
            var b=unit.body();
            if(x>=b.minX() && x<=b.maxX() && z>=b.minZ() && z<=b.maxZ()) return false;
        }
        return true;
    }

    private static boolean exterior(LlmPlanTerrainBounds.Bounds b,List<Site> footprint,int x,int z) {
        return x==b.minX() && outside(footprint,x-1,z) || x==b.maxX() && outside(footprint,x+1,z)
                || z==b.minZ() && outside(footprint,x,z-1) || z==b.maxZ() && outside(footprint,x,z+1);
    }

    static Result prepareRigid(List<PlannedBlock> input,List<Site> sites,Ground ground,
                               GlobalConstraints.TerrainStrategy strategy,boolean stilt,BlockState fill,
                               boolean transition,TerrainSupportPolicy policy,List<Site> footprint) {
        if (sites.isEmpty() || strategy == GlobalConstraints.TerrainStrategy.PRESERVE)
            return new Result(input, 0, null, 0, 0);
        long area = sites.stream().mapToLong(s -> (long) s.body().expand(4).width() * s.body().expand(4).depth()).sum();
        if (area > MAX_AREA) return failure(input, "建筑占地过大，建议分批生成或缩小范围。");
        Map<Long, Integer> surfaces = new HashMap<>();
        Map<Long, Integer> placement = new HashMap<>();
        Ground cached = new Ground() {
            public int surfaceY(int x, int z) { return surfaces.computeIfAbsent(key(x,z), k -> ground.surfaceY(x,z)); }
            public int placementY(int x, int z) { return placement.computeIfAbsent(key(x,z), k -> ground.placementY(x,z)); }
            public BlockState state(BlockPos p) { return ground.state(p); }
            public boolean bearing(BlockPos p) { return ground.bearing(p); }
            public int bottomY() { return ground.bottomY(); }
        };
        var profile = new FoundationProfile();
        Map<BlockPos,BlockState> authored = new HashMap<>();
        input.forEach(p -> authored.put(p.getPos(),p.getTargetState()));
        for (Site site : sites) {
            var b = site.body();
            for (int x=b.minX(); x<=b.maxX(); x++) for (int z=b.minZ(); z<=b.maxZ(); z++) {
                var floor = authored.get(new BlockPos(x,b.minY(),z));
                if (floor==null || floor.isAir()) continue;
                int level = cached.placementY(x,z);
                var fluid = cached.state(new BlockPos(x,level-1,z)).getFluidState();
                if (fluid.isOf(net.minecraft.fluid.Fluids.LAVA) || fluid.isOf(net.minecraft.fluid.Fluids.FLOWING_LAVA))
                    return failure(input,"基础下方存在熔岩，请调整建筑位置。");
                profile.add(level-b.minY(),!fluid.isEmpty() && level>cached.surfaceY(x,z));
            }
        }
        if (profile.empty()) return failure(input,"无法识别基础面，请检查建筑与地基位置。");
        int dy = stilt ? 0 : profile.elevation(MAX_CUT);
        List<PlannedBlock> moved = LlmPlanTerrainBounds.translateBlocks(input, dy);
        Map<BlockPos, BlockState> finalBlocks = new HashMap<>();
        Map<Long, Integer> bottoms = new HashMap<>(), tops = new HashMap<>();
        for (PlannedBlock pb : moved) finalBlocks.put(pb.getPos(), pb.getTargetState());
        for (var e : finalBlocks.entrySet()) if (!e.getValue().isAir()) {
            BlockPos p = e.getKey();
            bottoms.merge(key(p.getX(),p.getZ()), p.getY(), Math::min);
            tops.merge(key(p.getX(),p.getZ()), p.getY(), Math::max);
        }
        Map<BlockPos, PlannedBlock> prep = new LinkedHashMap<>();
        int supports = 0, steps = 0, deferred = 0;
        Set<Long> processedColumns=new HashSet<>();
        for (Site site : sites) {
            var original = site.body();
            var b = new LlmPlanTerrainBounds.Bounds(original.minX(), original.minY()+dy, original.minZ(),
                    original.maxX(), original.maxY()+dy, original.maxZ());
            var pad = b.expand(4); // Include authored entrance treads; unoccupied columns are still skipped.
            for (int x=pad.minX(); x<=pad.maxX(); x++) for (int z=pad.minZ(); z<=pad.maxZ(); z++) {
                long k = key(x,z);
                Integer bottom = bottoms.get(k), top = tops.get(k);
                if (bottom == null || !processedColumns.add(k)) continue; // No blanket slab across courtyards / gaps.
                int surface = cached.surfaceY(x,z);
                if (surface-b.minY() > MAX_CUT)
                    return failure(input, "此处没有可连接的地基或填挖量超出范围，请调整建筑占地或选址。");
                boolean pier = FoundationProfile.supportAxis(x-b.minX(),b.width())
                        && FoundationProfile.supportAxis(z-b.minZ(),b.depth());
                boolean wet = cached.placementY(x,z)>surface
                        && !cached.state(new BlockPos(x,cached.placementY(x,z)-1,z)).getFluidState().isEmpty();
                boolean continuous = FoundationProfile.continuous(bottom-surface,wet,
                        strategy==GlobalConstraints.TerrainStrategy.TERRACE,stilt);
                // Extend the shallow pad at dry edges only. Higher drops retain sparse piers.
                if(policy.rim() && policy.mode()==TerrainSupportPolicy.Mode.AUTO && !stilt && !wet
                        && !continuous && bottom==b.minY() && bottom-surface<=6
                        && x>=b.minX() && x<=b.maxX() && z>=b.minZ() && z<=b.maxZ()
                        && exterior(b,footprint,x,z) && surface>cached.bottomY()
                        && cached.bearing(new BlockPos(x,surface-1,z))) {
                    continuous=true;
                    for(int y=surface;y<bottom;y++) {
                        var p=new BlockPos(x,y,z);
                        var state=cached.state(p);
                        if(finalBlocks.containsKey(p) || !state.getFluidState().isEmpty()
                                || !state.isAir() && !state.isReplaceable()) {
                            continuous=false;
                            break;
                        }
                    }
                }
                if (bottom <= b.minY() && ((policy.mode()==TerrainSupportPolicy.Mode.AUTO && continuous) || pier
                        || policy.mode()==TerrainSupportPolicy.Mode.SOLID
                        || policy.mode()==TerrainSupportPolicy.Mode.AUTO && strategy == GlobalConstraints.TerrainStrategy.FLATTEN)) {
                    boolean requestedBrace=policy.mode()==TerrainSupportPolicy.Mode.DIAGONAL;
                    boolean braced = (requestedBrace || policy.mode()==TerrainSupportPolicy.Mode.AUTO && !wet && bottom-surface > 10)
                            && policy.mode()!=TerrainSupportPolicy.Mode.SOLID
                            && !(policy.mode()==TerrainSupportPolicy.Mode.AUTO && strategy == GlobalConstraints.TerrainStrategy.FLATTEN)
                            && diagonalBrace(prep, x, bottom-1, z, cached, fill);
                    if(requestedBrace && !braced && bottom>surface) return failure(input,"指定的斜撑没有可连接的承载山体，请调整支撑要求或建筑位置。");
                    if(!braced && (surface<=cached.bottomY() || bottom-surface>MAX_SUPPORT))
                        return failure(input,"支撑点未能连接到山体或地面，请调整建筑位置。");
                    for (int y=surface; !braced && y<bottom; y++) {
                        if (!add(prep, new BlockPos(x,y,z), fill)) return failure(input, "地基超出当前允许建造范围，请扩大选区或移动建筑。");
                        supports++;
                    }
                }
                // Always strip plants/snow sitting on the foundation deck (incl. tall-plant tops).
                for (int y=bottom; y<=bottom+2; y++) {
                    BlockPos p=new BlockPos(x,y,z);
                    BlockState planned=finalBlocks.get(p);
                    if (planned!=null && !planned.isAir()) continue;
                    PlannedBlock edit=prep.get(p);
                    if (edit!=null && !edit.getTargetState().isAir()) continue;
                    if (isSurfaceDecoration(cached.state(p)) && !add(prep,p,Blocks.AIR.getDefaultState()))
                        return failure(input, "地基表面清理与保护区域冲突，请移动建筑。");
                }
                // Clear occupied columns up to the authored roof when the user allows above-foundation edits.
                if (policy.clearAboveFoundation()) {
                    for (int y=b.minY(); y<=top; y++) {
                        BlockPos p = new BlockPos(x,y,z);
                        if (!cached.state(p).isAir() && !add(prep,p,Blocks.AIR.getDefaultState()))
                            return failure(input, "建筑占地与保护区域冲突，请移动建筑。");
                    }
                }
                if (prep.size()>MAX_EDITS) return failure(input, "地形改动过多，建议缩小建筑或分批生成。");
            }
            if (transition && sites.size()==1 && policy.clearAboveFoundation()
                    && policy.cutMode()!=TerrainSupportPolicy.CutMode.VERTICAL) {
                var slope=b.expand(MAX_SLOPE_DISTANCE);
                int clearCeiling=b.maxY()+1; // Height clears follow the building envelope, not the mountain tip.
                for(int x=slope.minX();x<=slope.maxX();x++) for(int z=slope.minZ();z<=slope.maxZ();z++) {
                    int distance=Math.max(Math.max(b.minX()-x,x-b.maxX()),Math.max(b.minZ()-z,z-b.maxZ()));
                    if(distance<1 || distance>MAX_SLOPE_DISTANCE) continue;
                    boolean retaining=policy.cutMode()==TerrainSupportPolicy.CutMode.RETAINING;
                    boolean contour=policy.cutMode()==TerrainSupportPolicy.CutMode.CONTOUR;
                    int edgeX=Math.clamp(x,b.minX(),b.maxX()),edgeZ=Math.clamp(z,b.minZ(),b.maxZ());
                    var feet=new BlockPos(edgeX,b.minY()+1,edgeZ);
                    boolean entrance=(retaining || contour) && isEntranceOpening(finalBlocks.get(feet),finalBlocks.get(feet.up()));
                    if(retaining && !entrance && distance!=1) continue;
                    // Evaluate each uphill transect at a two-block setback; leave the hillside behind it intact.
                    if(contour && distance>=2 && !entrance) {
                        int wx=edgeX+2*Integer.signum(x-edgeX),wz=edgeZ+2*Integer.signum(z-edgeZ);
                        int wallTop=cached.surfaceY(wx,wz);
                        if(wallTop>=b.minY()+4) {
                            if(distance>2) continue;
                            retaining=true;
                        }
                    }
                    int surface=cached.surfaceY(x,z);
                    if(cached.placementY(x,z)>surface) continue; // Never drain water to make a slope.
                    int top=Math.min(surface,clearCeiling);
                    int allowed=entrance ? b.minY()+1 : retaining ? b.minY() : b.minY()+distance-1;
                    if(surface-allowed>MAX_CUT || top<=allowed) continue;
                    if(entrance) {
                        // Keep a walkable threshold at floor height. Only open the headroom, not a full-height trench.
                        top=Math.min(top,allowed+3);
                    } else if(retaining) {
                        if(!cached.bearing(new BlockPos(x,allowed-1,z))) continue;
                        for(int y=allowed;y<top;y++) {
                            BlockPos p=new BlockPos(x,y,z);
                            if(finalBlocks.containsKey(p) || prep.containsKey(p)) continue;
                            if(!cached.state(p).getFluidState().isEmpty() || !add(prep,p,fill))
                                return failure(input,"挡土墙与水体或保护范围冲突，请调整建筑位置。");
                        }
                        continue;
                    }
                    for(int y=allowed;y<top;y++) {
                        BlockPos p=new BlockPos(x,y,z);
                        if(!finalBlocks.containsKey(p) && !prep.containsKey(p) && !cached.state(p).isAir()
                                && cached.state(p).getFluidState().isEmpty()) {
                            if(!add(prep,p,Blocks.AIR.getDefaultState()))
                                return failure(input,"削坡范围与保护区域冲突，请调整建筑位置。");
                        }
                    }
                }
            }
            Ground accessGround=new Ground() {
                public int surfaceY(int x,int z) {
                    int y=cached.surfaceY(x,z);
                    while(y>bottomY()) {
                        PlannedBlock edit=prep.get(new BlockPos(x,y-1,z));
                        if(edit==null||!edit.getTargetState().isAir()) break;
                        y--;
                    }
                    return y;
                }
                public int placementY(int x,int z) {
                    return cached.placementY(x,z)==cached.surfaceY(x,z)?surfaceY(x,z):cached.placementY(x,z);
                }
                public BlockState state(BlockPos p) {
                    PlannedBlock edit=prep.get(p);
                    return edit==null?cached.state(p):edit.getTargetState();
                }
                public int bottomY(){return cached.bottomY();}
            };
            Result access = policy.access()?entranceSteps(input, b, site.facing(), finalBlocks, accessGround, prep, fill)
                    :new Result(input,0,null,0,0);
            if (access.problem()!=null) return access;
            steps += access.steps();
            deferred += access.deferredAccess();
        }
        if(prep.size()>MAX_EDITS) return failure(input,"地形改动过多，请缩小建筑占地或分批生成。");
        List<PlannedBlock> result = new ArrayList<>(prep.values());
        result.addAll(moved); // Building solids and air always win over terrain preparation.
        return new Result(result, dy, null, supports, steps,Map.of(),deferred);
    }

    private static boolean diagonalBrace(Map<BlockPos,PlannedBlock> prep,int x,int y,int z,Ground ground,BlockState fill) {
        List<BlockPos> best=null;
        for(int[] direction:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
            List<BlockPos> path=new ArrayList<>();
            for(int step=0;step<48;step++) {
                BlockPos p=new BlockPos(x+direction[0]*step,y-step,z+direction[1]*step);
                if(p.getY()<=ground.bottomY()) break;
                if(ground.bearing(p)) {
                    if(!path.isEmpty() && (best==null || path.size()<best.size())) best=path;
                    break;
                }
                if(!BuildConstraintContext.allow(p) || !BuildConstraintContext.allow(p.up())) break;
                if(!ground.state(p).getFluidState().isEmpty()
                        || step>0 && !ground.state(p.up()).getFluidState().isEmpty()) break;
                path.add(p);
                if(step>0) path.add(p.up()); // Face-connected diagonal, not isolated corner-touching cubes.
            }
        }
        if(best==null) return false;
        for(BlockPos p:best) add(prep,p,fill);
        return true;
    }

    private static Result entranceSteps(List<PlannedBlock> input, LlmPlanTerrainBounds.Bounds b,
                                        GlobalConstraints.Facing facing, Map<BlockPos,BlockState> blocks,
                                        Ground ground, Map<BlockPos,PlannedBlock> prep, BlockState fill) {
        // Prefer the site facing, then scan other walls. Authored approach stairs occupy the
        // threshold with StairsBlock (not air/door) — still a real entrance for access routing.
        GlobalConstraints.Facing[] order = {
                facing == null ? GlobalConstraints.Facing.SOUTH : facing,
                GlobalConstraints.Facing.NORTH, GlobalConstraints.Facing.SOUTH,
                GlobalConstraints.Facing.EAST, GlobalConstraints.Facing.WEST
        };
        List<BlockPos> candidates = new ArrayList<>();
        boolean alongX = false;
        int start = 0, end = 0;
        for (GlobalConstraints.Facing face : order) {
            if (face == null) continue;
            int dx = face == GlobalConstraints.Facing.EAST ? 1 : face == GlobalConstraints.Facing.WEST ? -1 : 0;
            int dz = face == GlobalConstraints.Facing.SOUTH ? 1 : face == GlobalConstraints.Facing.NORTH ? -1 : 0;
            alongX = dz != 0;
            start = alongX ? b.minX()+1 : b.minZ()+1;
            end = alongX ? b.maxX()-1 : b.maxZ()-1;
            candidates.clear();
            for (int v=start; v<=end; v++) {
                int x = alongX ? v : dx>0 ? b.maxX() : b.minX();
                int z = alongX ? dz>0 ? b.maxZ() : b.minZ() : v;
                BlockPos feet = new BlockPos(x,b.minY()+1,z);
                if (isEntranceOpening(blocks.get(feet), blocks.get(feet.up())))
                    candidates.add(feet.down());
            }
            if (!candidates.isEmpty()) break;
        }
        if (candidates.isEmpty()) return new Result(input,0,null,0,0); // No doorway (e.g. closed box).
        final boolean axisX = alongX;
        int center = (start+end)/2;
        BlockPos door = candidates.stream().min(Comparator.comparingInt(p -> Math.abs((axisX?p.getX():p.getZ())-center))).orElseThrow();
        return findAccess(input, door, b, blocks, ground, prep, fill);
    }

    /** Air / door void, or an approach stair tread already planted on the facade threshold. */
    static boolean isEntranceOpening(BlockState low, BlockState high) {
        return isEntranceCell(low) && isEntranceCell(high);
    }

    private static boolean isEntranceCell(BlockState state) {
        if (state == null) return false;
        return state.isAir()
                || state.getBlock() instanceof net.minecraft.block.DoorBlock
                || state.getBlock() instanceof net.minecraft.block.StairsBlock;
    }

    private record AccessNode(BlockPos pos, double cost, AccessNode previous) {}

    private static Result findAccess(List<PlannedBlock> input, BlockPos door, LlmPlanTerrainBounds.Bounds body,
                                     Map<BlockPos,BlockState> blocks, Ground ground,
                                     Map<BlockPos,PlannedBlock> prep,BlockState fill) {
        PriorityQueue<AccessNode> open=new PriorityQueue<>(Comparator.comparingDouble(AccessNode::cost));
        Map<BlockPos,Double> visited=new HashMap<>();
        open.add(new AccessNode(door,0,null));visited.put(door,0.0);
        AccessNode goal=null;
        int expanded=0;
        while(!open.isEmpty() && expanded++<16000) {
            AccessNode node=open.remove(); BlockPos p=node.pos();
            if(node.cost()>visited.getOrDefault(p,Double.POSITIVE_INFINITY)) continue;
            int surface=ground.surfaceY(p.getX(),p.getZ());
            if(node.previous()!=null && p.getY()==surface-1 && ground.placementY(p.getX(),p.getZ())==surface) {
                goal=node;break;
            }
            for(int[] dir:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) for(int rise=-1;rise<=1;rise++) {
                BlockPos next=p.add(dir[0],rise,dir[1]);
                int x=next.getX(),z=next.getZ(),y=next.getY();
                if(Math.abs(x-door.getX())+Math.abs(z-door.getZ())>48) continue;
                if(x>=body.minX()&&x<=body.maxX()&&z>=body.minZ()&&z<=body.maxZ()) continue;
                int base=ground.surfaceY(x,z);
                if(base<=ground.bottomY()||y-base>MAX_SUPPORT||base-y>MAX_CUT) continue;
                if(blocks.containsKey(next)&&blocks.get(next).isAir()) continue;
                boolean blocked=false;
                for(int h=1;h<=2;h++) {
                    BlockPos head=next.up(h); BlockState planned=blocks.get(head);
                    if(planned!=null&&!planned.isAir()) {blocked=true;break;}
                    if(!BuildConstraintContext.allow(head)) {blocked=true;break;}
                }
                if(blocked) continue;
                for(int py=Math.min(base,y);py<=Math.max(base-1,y+2);py++)
                    if(!BuildConstraintContext.allow(new BlockPos(x,py,z))) {blocked=true;break;}
                if(blocked) continue;
                // Prefer short routes on dry ground, avoiding deep supported walkways and major cuts.
                double cost=node.cost()+1+Math.abs(rise)*.2+Math.max(0,y-base)*.25
                        +Math.max(0,base-y-1)*.8+(ground.placementY(x,z)>base?2:0);
                if(cost>=visited.getOrDefault(next,Double.POSITIVE_INFINITY)) continue;
                visited.put(next,cost);open.add(new AccessNode(next,cost,node));
            }
        }
        if(goal==null) return new Result(input,0,null,0,0,Map.of(),1);
        List<BlockPos> route=new ArrayList<>();
        for(AccessNode n=goal;n.previous()!=null;n=n.previous()) route.add(n.pos());
        Collections.reverse(route);
        for(int index=0;index<route.size();index++) {
            BlockPos p=route.get(index);
            int base=ground.surfaceY(p.getX(),p.getZ());
            // Deep access runs have periodic piers, not a solid wall beneath every tread.
            int supportBase=p.getY()-base<=2 || index%6==0 || index==route.size()-1?base:p.getY();
            if(index>0 && route.get(index-1).getY()!=p.getY()) supportBase=Math.min(supportBase,p.getY()-1);
            for(int y=supportBase;y<=p.getY();y++) {
                BlockPos support=new BlockPos(p.getX(),y,p.getZ());
                if(!blocks.containsKey(support)) add(prep,support,fill);
            }
            for(int y=p.getY()+1;y<=Math.max(base-1,p.getY()+2);y++) {
                BlockPos head=new BlockPos(p.getX(),y,p.getZ());
                if(!blocks.containsKey(head)) add(prep,head,Blocks.AIR.getDefaultState());
            }
        }
        return new Result(input,0,null,0,route.size());
    }

    private static boolean add(Map<BlockPos,PlannedBlock> out, BlockPos p, BlockState s) {
        if (!BuildConstraintContext.allow(p)) return false;
        out.put(p,new PlannedBlock(p,s,com.formacraft.common.build.GeometrySource.generated("landing")));
        return true;
    }

    /** Plants, snow, and similar clutter that should not remain on a foundation deck. */
    static boolean isSurfaceDecoration(BlockState state) {
        if (state==null || state.isAir() || !state.getFluidState().isEmpty()) return false;
        var block=state.getBlock();
        // instanceof avoids BlockTags, which are unbound in lightweight unit tests.
        return block instanceof net.minecraft.block.PlantBlock
                || block instanceof net.minecraft.block.LeavesBlock
                || block instanceof net.minecraft.block.SugarCaneBlock
                || block instanceof net.minecraft.block.CactusBlock
                || block instanceof net.minecraft.block.BambooBlock
                || block instanceof net.minecraft.block.SnowBlock
                || state.isOf(Blocks.VINE)
                || state.isOf(Blocks.MOSS_CARPET)
                || state.isOf(Blocks.BROWN_MUSHROOM)
                || state.isOf(Blocks.RED_MUSHROOM);
    }

    private static Result failure(List<PlannedBlock> input,String problem) { return new Result(input,0,problem,0,0); }
    private static long key(int x,int z) { return ((long)x<<32) ^ (z & 0xffffffffL); }
}
