package com.formacraft.server.terrain;

import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.model.request.SiteContext;
import com.formacraft.server.build.quality.BuildQualityReport;
import com.formacraft.server.build.quality.BuildQualitySeverity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;

/** Count final, distinct preview cells only. Never scan an entire building bounding box. */
public final class SiteImpact {
    private SiteMapBuilder map;
    private long fingerprint=0xcbf29ce484222325L;

    void observe(int stateId) {
        fingerprint=(fingerprint ^ stateId)*1099511628211L;
    }

    public boolean safeToApply() {
        return unknown==0 && protectedCount==0;
    }

    public boolean unchanged(long expected) {
        return safeToApply() && fingerprint==expected;
    }

    private int bodyChanges;
    private BlockPos firstBodyChange;
    private int cut, fill, replace, wet, overlap, occupied, protectedCount, unknown;
    private BlockPos firstConflict, firstProtected;

    private static boolean inside(SiteContext site, BlockPos p) {
        if (site == null) return false;
        int x=p.getX()-site.origin()[0], y=p.getY()-site.origin()[1], z=p.getZ()-site.origin()[2];
        for (int[] b:site.structures()) {
            if (x>=b[0] && y>=b[1] && z>=b[2] && x<=b[3] && y<=b[4] && z<=b[5]) return true;
        }
        return false;
    }

    // Called only for changed cells.
    void record(SiteContext site, BlockPos p, String producer, boolean empty, boolean liquid,
                boolean clearing, boolean guarded) {
        if (guarded) {
            protectedCount++;
            if (firstProtected==null) firstProtected=p.toImmutable();
        }
        if (inside(site,p)) {
            overlap++;
            if (!empty) {
                occupied++;
                if (firstConflict==null) firstConflict=p.toImmutable();
            }
        }
        if ("terrain".equals(producer) || "terrain_clearance".equals(producer) || "landing".equals(producer) || "cluster_walkway".equals(producer)) {
            if (map!=null) map.cell(p,liquid ? com.formacraft.common.network.SiteMapPayload.WET :
                    clearing ? com.formacraft.common.network.SiteMapPayload.CUT :
                    empty ? com.formacraft.common.network.SiteMapPayload.FILL : com.formacraft.common.network.SiteMapPayload.REPLACE);
            if (liquid) wet++;
            else if (clearing) cut++;
            else if (empty) fill++;
            else replace++;
        } else if (!empty && !guarded && !inside(site,p)) {
            bodyChanges++;
            if (firstBodyChange==null) firstBodyChange=p.toImmutable();
        }
    }

    public static SiteImpact inspect(ServerWorld world, GeneratedStructure plan, SiteContext site) {
        return inspect(world,plan,site,null);
    }

    public static SiteImpact inspect(ServerWorld world, GeneratedStructure plan, SiteContext site, SiteMapBuilder map) {
        var result=new SiteImpact();
        result.map=map;
        WorldChunk chunk=null;
        int lastX=Integer.MIN_VALUE, lastZ=Integer.MIN_VALUE;
        for (var cell:plan.getBlocks()) {
            var p=cell.getPos();
            boolean walkway=cell.getSource()!=null && "cluster_walkway".equals(cell.getSource().producer());
            if(map!=null && walkway)
                map.walkway(p);
            if(map!=null && !cell.getTargetState().isAir())
                map.cell(p,com.formacraft.common.network.SiteMapPayload.BODY);
            int x=p.getX()>>4, z=p.getZ()>>4;
            if (x!=lastX || z!=lastZ) {
                chunk=world.getChunkManager().getWorldChunk(x,z,false);
                lastX=x;
                lastZ=z;
            }
            if (chunk==null) {
                result.unknown++;
                continue;
            }
            var before=chunk.getBlockState(p);
            result.observe(net.minecraft.block.Block.getRawIdFromState(before));
            if(walkway) {
                // Non-heightmap obstacles can appear in headroom after preview.
                for(int dy=1;dy<=2;dy++)
                    result.observe(net.minecraft.block.Block.getRawIdFromState(chunk.getBlockState(p.up(dy))));
            }
            if (before==cell.getTargetState()) continue;
            var source=cell.getSource();
            result.record(site,p,source==null ? null : source.producer(),before.isAir(),
                    !before.getFluidState().isEmpty(),cell.getTargetState().isAir(),
                    TerrainFit.isProtectedFromTerrainOverwrite(before));
        }
        return result;
    }

    public void report(BuildQualityReport report) {
        report.setSiteFingerprint(fingerprint);
        if (bodyChanges>0) report.add(BuildQualitySeverity.WARNING,"SITE_BODY_OVERWRITE",
                "主体将清除或替换登记范围外的非空气方块 "+bodyChanges+" 格，首处 "+firstBodyChange.toShortString()+"，请核对原有建筑与地表。");
        if (protectedCount>0) report.add(BuildQualitySeverity.FATAL,"SITE_PROTECTED",
                "将改写受保护方块 "+protectedCount+" 格，首处 "+firstProtected.toShortString()+"，请调整位置。");
        if (unknown>0) report.add(BuildQualitySeverity.FATAL,"SITE_UNLOADED",
                "有 "+unknown+" 格施工位置未加载，请加载后重新预览。");
        if (occupied>0) report.add(BuildQualitySeverity.ERROR,"SITE_OCCUPIED",
                "登记建筑范围内将改写 "+occupied+" 个非空气方块，首处 "+firstConflict.toShortString()+"。");
        else if (overlap>0) report.add(BuildQualitySeverity.WARNING,"SITE_OVERLAP",
                "进入登记建筑范围 "+overlap+" 格，均为空气。");
    }

    public String summary(int clipped) {
        String text="场地工程量（格） 清除 "+cut+"，填筑 "+fill+"，换铺 "+replace+"，涉液 "+wet
                +"，约束裁剪 "+clipped+"。";
        if (bodyChanges>0) text+=" 主体覆盖登记范围外非空气方块 "+bodyChanges+" 格。";
        if (unknown>0) text+=" 未加载 "+unknown+" 格，需重新预览。";
        if (protectedCount>0) text+=" 受保护 "+protectedCount+" 格，首处 "+firstProtected.toShortString()+"，禁止施工。";
        if (overlap>0) text+=" 登记建筑范围内改动 "+overlap+" 格，其中非空气 "+occupied+" 格。";
        if (occupied>0 && protectedCount==0 && unknown==0)
            text+=" 首处 "+firstConflict.toShortString()+"，请调整方案或核实后使用 /forma_confirm force。";
        return text;
    }
}
