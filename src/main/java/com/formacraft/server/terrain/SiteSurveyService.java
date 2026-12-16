package com.formacraft.server.terrain;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.model.request.SiteContext;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.GeneratedStructure.SurfaceCheck;
import net.minecraft.block.Block;
import com.formacraft.server.build.BuildExecutionService;
import com.formacraft.server.world.WorldBuildBounds;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Read-only, bounded world access on the owning server thread, before the HTTP request. */
public final class SiteSurveyService {
    private SiteSurveyService() {}
    private record Job(MinecraftServer server, ServerPlayerEntity player, ServerWorld world, FormaRequest request,
                       SiteSurvey survey, int started, CompletableFuture<Void> future) {}
    private static final ArrayDeque<Job> queue = new ArrayDeque<>();
    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(SiteSurveyService::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            while (!queue.isEmpty()) queue.remove().future.cancel(false);
        });
    }
    public static boolean nearby(ServerPlayerEntity player, BlockPos origin) {
        return player.getBlockPos().isWithinDistance(origin,96);
    }
    private static SiteSurvey.Bounds bounds(FormaRequest req) {
        BlockPos a=req.getSelectionMin(), b=req.getSelectionMax();
        if (a!=null && b!=null) return new SiteSurvey.Bounds(Math.min(a.getX(),b.getX()),Math.min(a.getZ(),b.getZ()),
                Math.max(a.getX(),b.getX()),Math.max(a.getZ(),b.getZ()));
        var outline=req.getOutline();
        if (outline==null) return null;
        if ("circle".equalsIgnoreCase(outline.shapeType()) && outline.center()!=null) {
            BlockPos c=outline.center();
            if (outline.radius()<0 || outline.radius()>160) throw new IllegalArgumentException("radius");
            return new SiteSurvey.Bounds(c.getX(),c.getZ(),c.getX(),c.getZ()).expand(outline.radius());
        }
        if (outline.vertices()==null || outline.vertices().isEmpty()) return null;
        var xs=outline.vertices().stream().mapToInt(BlockPos::getX).summaryStatistics();
        var zs=outline.vertices().stream().mapToInt(BlockPos::getZ).summaryStatistics();
        return new SiteSurvey.Bounds(xs.getMin(),zs.getMin(),xs.getMax(),zs.getMax());
    }
    private static CompletableFuture<Void> skip(ServerPlayerEntity player,String why) {
        player.sendMessage(Text.literal("场地感知未启用："+why+"。本次按原约束规划。"),false);
        return CompletableFuture.completedFuture(null);
    }
    public static CompletableFuture<Void> prepare(MinecraftServer server,ServerPlayerEntity player,FormaRequest req) {
        req.setSiteContext(null);
        if (req.getPromptMode()!=null && !req.getPromptMode().isBlank()
                && !"BUILD".equalsIgnoreCase(req.getPromptMode())) return CompletableFuture.completedFuture(null);
        BlockPos o=req.getPlayerPos();
        if (!(player.getEntityWorld() instanceof ServerWorld world) || o==null || !nearby(player,o))
            return skip(player,"锚点超出 96 格");
        if (queue.size()>=8) return skip(player,"采样队列已满");
        try {
            var survey=new SiteSurvey(o.getX(),o.getY(),o.getZ(),req.getDimension(),bounds(req));
            var future=new CompletableFuture<Void>();
            queue.add(new Job(server,player,world,req,survey,server.getTicks(),future));
            return future;
        } catch (IllegalArgumentException e) {
            return skip(player,"选区超出锚点周围 160 格");
        }
    }
    private static void tick(MinecraftServer server) {
        long deadline=System.nanoTime()+2_000_000L;
        int budget=512;
        while (!queue.isEmpty() && budget>0 && System.nanoTime()<deadline) {
            Job job=queue.remove();
            if (job.future.isDone()) continue;
            if (job.server!=server || server.getPlayerManager().getPlayer(job.player.getUuid())!=job.player
                    || job.player.getEntityWorld()!=job.world || !nearby(job.player,job.request.getPlayerPos())) {
                job.future.completeExceptionally(new IllegalStateException("场地或玩家位置已变化，请重新规划"));
                continue;
            }
            try {
                int n=Math.min(64,budget);
                while (n-- > 0 && !job.survey.done() && System.nanoTime()<deadline) {
                    job.survey.advance((x,z) -> sample(job.world,x,z));
                    budget--;
                }
                if (!job.survey.done() && server.getTicks()-job.started<100) {
                    queue.add(job);
                    continue;
                }
                if (!job.survey.innerDone()) {
                    skip(job.player,"采样超时");
                } else {
                    var site=job.survey.finish(structures(job));
                    job.request.setSiteContext(site);
                    String message="场地感知：覆盖 "+Math.round(site.inner().coverage()*100)+"%，内区步长 "
                            +site.inner().step()+" 格，外围每 4 格取样。";
                    if (site.warnings().contains("DEFAULT_32")) message+="无选区，采用 32×32。";
                    if (site.inner().coverage()<0.8) message+="覆盖不足 80%，不使用地形推断。";
                    if (site.outer()==null || site.outer().coverage()<1) message+="外围数据不完整。";
                    if (site.warnings().contains("STRUCTURES_TRUNCATED")) message+="仅列最近 12 栋。";
                    job.player.sendMessage(Text.literal(message),false);
                }
                job.future.complete(null);
            } catch (RuntimeException failure) {
                job.request.setSiteContext(null);
                com.formacraft.FormacraftMod.LOGGER.warn("Site survey failed",failure);
                job.future.complete(null);
                skip(job.player,"读取场地失败");
            }
        }
    }
    private static List<int[]> structures(Job job) {
        var manager=BuildExecutionService.getInstance().getMemoryManager();
        if (manager==null) return List.of();
        var o=job.request.getPlayerPos();
        List<int[]> result=new ArrayList<>();
        for (var m:manager.nearbyStructures(job.world.getRegistryKey().getValue(),o,96)) {
            var a=m.getBounds().getMinPos().subtract(o);
            var b=m.getBounds().getMaxPos().subtract(o);
            result.add(new int[]{a.getX(),a.getY(),a.getZ(),b.getX(),b.getY(),b.getZ()});
        }
        return result;
    }
    /** Restrict confirmation checks to known survey points touched by this preview. */
    public static GeneratedStructure bindSurface(ServerWorld world, GeneratedStructure structure, SiteContext site) {
        if (site == null || site.inner().coverage() < 0.8) return structure;
        var g = site.inner();
        int width = g.groundRelY()[0].length;
        var seen = new BitSet();
        var checks = new ArrayList<SurfaceCheck>();
        for (var planned : structure.getBlocks()) {
            var p = planned.getPos();
            int dx = p.getX() - site.origin()[0] - g.minX();
            int dz = p.getZ() - site.origin()[2] - g.minZ();
            if (dx < 0 || dz < 0 || dx > g.maxX()-g.minX() || dz > g.maxZ()-g.minZ()
                    || dx % g.step() != 0 || dz % g.step() != 0) continue;
            int row = dz/g.step(), col = dx/g.step(), index = row*width+col;
            if (seen.get(index)) continue;
            seen.set(index);
            Integer y = g.groundRelY()[row][col];
            if (y == null) continue;
            int top = site.origin()[1] + g.obstacleTopRelY().getOrDefault(index, y);
            int id = WorldBuildBounds.isChunkReady(world,p)
                    ? Block.getRawIdFromState(world.getBlockState(new BlockPos(p.getX(),top-1,p.getZ()))) : -1;
            checks.add(new SurfaceCheck(p.getX(),p.getZ(),top,id));
        }
        return structure.withSurfaceChecks(checks);
    }

    public static boolean surfaceMatches(ServerWorld world, GeneratedStructure structure) {
        for (var check : structure.getSurfaceChecks()) {
            var pos = new BlockPos(check.x(),check.firstAir()-1,check.z());
            if (!WorldBuildBounds.isChunkReady(world,pos)
                    || world.getTopY(Heightmap.Type.MOTION_BLOCKING,check.x(),check.z()) != check.firstAir()
                    || Block.getRawIdFromState(world.getBlockState(pos)) != check.stateId()) return false;
        }
        return true;
    }

    private static SiteSurvey.Column sample(ServerWorld w,int x,int z) {
        if (!TerrainSampling.isColumnReady(w,x,z)) return null;
        int start=w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,x,z);
        // A void column has no observed elevation. Never substitute a construction fallback.
        if (start<=w.getBottomY()) return null;
        int y=TerrainSampling.descendPastCanopy(w,x,z,start,w.getBottomY());
        if (y<=w.getBottomY()) return null;
        var pos=new BlockPos(x,y-1,z);
        if (!w.getWorldBorder().contains(pos)) return null;
        var block=w.getBlockState(pos);
        int top=w.getTopY(Heightmap.Type.MOTION_BLOCKING,x,z);
        Integer bed=null;
        char kind;
        var highest=w.getBlockState(new BlockPos(x,top-1,z));
        if (TerrainFit.isProtectedFromTerrainOverwrite(highest) || block.isOf(Blocks.BEDROCK) || block.hasBlockEntity() || block.getHardness(w,pos)<0) kind='!';
        else if (highest.isOf(Blocks.DIRT_PATH) || highest.isOf(Blocks.GRAY_CONCRETE)
                || highest.isOf(Blocks.BLACK_CONCRETE) || highest.isOf(Blocks.SMOOTH_STONE)
                || highest.isOf(Blocks.POLISHED_ANDESITE)) {
            kind='R'; // Candidate paving only. Dirt paths are shorter than a full block.
            y=top;
        }
        else if (block.getFluidState().isIn(FluidTags.LAVA)) kind='L';
        else if (block.getFluidState().isIn(FluidTags.WATER)) {
            kind='~';
            int bottom=w.getTopY(Heightmap.Type.OCEAN_FLOOR,x,z);
            if (bottom>w.getBottomY() && bottom<y) bed=bottom;
        } else if (top>y) kind=TerrainSampling.isCanopyMaterial(highest) ? 'T' : '#';
        else if (block.isIn(BlockTags.DIRT) || block.isIn(BlockTags.BASE_STONE_OVERWORLD)
                || block.isIn(BlockTags.BASE_STONE_NETHER) || block.isIn(BlockTags.SAND)
                || block.isOf(Blocks.GRAVEL) || block.isOf(Blocks.END_STONE) || block.isOf(Blocks.SNOW_BLOCK)
                || block.isOf(Blocks.CLAY) || block.isOf(Blocks.MUD) || block.isIn(BlockTags.ICE)) kind='.';
        else kind='#';
        String biome=w.getChunk(x >> 4,z >> 4).getBiomeForNoiseGen(x >> 2,(y-1) >> 2,z >> 2).getKey().map(k -> k.getValue().toString()).orElse(null);
        return new SiteSurvey.Column(y,kind,bed,top>y?top:null,biome);
    }
}
