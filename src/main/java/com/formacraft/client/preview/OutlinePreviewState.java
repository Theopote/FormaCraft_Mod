package com.formacraft.client.preview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.formacraft.common.preview.OutlineBlock;
import com.formacraft.common.preview.HallFeedback;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/**
 * 预览状态管理
 * 客户端缓存预览线框数据；跨网络线程与渲染线程通过不可变快照 + volatile 发布。
 */
public final class OutlinePreviewState {
    /** Soft cap on merged detail boxes; overflow falls back to overall AABB (no top truncation). */
    static final int MAX_MERGED_BOXES = 2500;

    public record Snapshot(
            List<OutlineBlock> blocks,
            List<Box> mergedBoxes,
            Box overallBounds,
            boolean active,
            HallFeedback feedback
    ) {
        public Snapshot(List<OutlineBlock> blocks,List<Box> merged,Box overall,boolean active) {
            this(blocks,merged,overall,active,HallFeedback.EMPTY);
        }
        public Snapshot {
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
            mergedBoxes = mergedBoxes == null ? List.of() : List.copyOf(mergedBoxes);
        }

        public static final Snapshot EMPTY = new Snapshot(List.of(), List.of(), null, false);
    }

    private static volatile Snapshot snapshot = Snapshot.EMPTY;

    private static MergeJob pending;
    private static long revision;

    // HUD ownership survives a detail refresh, but not a new payload or cancellation.
    static long revision() { return revision; }
    static final int SLICE_SIZE = 4096;

    private OutlinePreviewState() {}

    public static Snapshot snapshot() {
        return snapshot;
    }

    public static boolean isActive() {
        return snapshot.active;
    }

    public static void clear() {
        revision++;
        pending = null;
        snapshot = Snapshot.EMPTY;
    }

    public static void setBlocks(List<OutlineBlock> newBlocks) {
        setBlocks(newBlocks,HallFeedback.EMPTY);
    }

    public static void setBlocks(List<OutlineBlock> newBlocks,HallFeedback feedback) {
        revision++;
        pending = null;
        if (newBlocks == null || newBlocks.isEmpty()) {
            snapshot = Snapshot.EMPTY;
            return;
        }
        List<OutlineBlock> copy = List.copyOf(newBlocks);
        Box overall = computeOverallBounds(copy);
        if (copy.size() > SLICE_SIZE && overall != null) {
            snapshot = new Snapshot(copy, List.of(overall), overall, true, feedback);
            pending = new MergeJob(snapshot, MAX_MERGED_BOXES);
            return;
        }
        List<Box> merged = greedyMergeToBoxes(copy, overall, MAX_MERGED_BOXES);
        snapshot = new Snapshot(copy, merged, overall, true,feedback);
    }

    static Box computeOverallBounds(List<OutlineBlock> blocks) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        boolean any = false;
        for (OutlineBlock ob : blocks) {
            if (ob == null || ob.pos == null) continue;
            BlockPos p = ob.pos;
            any = true;
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
            maxZ = Math.max(maxZ, p.getZ());
        }
        if (!any) return null;
        return new Box(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1).expand(0.02);
    }

    /**
     * 2D 贪婪合并（按每层 y）。超过 {@link #MAX_MERGED_BOXES} 时退化为 overall AABB，
     * 避免只返回下部层、静默丢掉高层轮廓。
     */
    static List<Box> greedyMergeToBoxes(List<OutlineBlock> blocks, Box overallBounds) {
        return greedyMergeToBoxes(blocks, overallBounds, MAX_MERGED_BOXES);
    }

    static List<Box> greedyMergeToBoxes(List<OutlineBlock> blocks, Box overallBounds, int maxMergedBoxes) {
        if (blocks == null || blocks.isEmpty()) return List.of();
        var job = new MergeJob(new Snapshot(blocks,List.of(),overallBounds,true),maxMergedBoxes);
        while (!job.advance(Integer.MAX_VALUE,0)) { /* synchronous small previews */ }
        return List.copyOf(job.out);
    }

    /** Client thread only. A replacement or clear drops all work for the previous outline. */
    public static void tick() {
        var job = pending;
        if (job == null || !job.advance(SLICE_SIZE,2_000_000L)) return;
        var base = job.base;
        snapshot = new Snapshot(base.blocks(),job.out,base.overallBounds(),true,base.feedback());
        pending = null;
    }

    private static final class MergeJob {
        final Snapshot base;
        final int limit;
        final List<Box> out = new ArrayList<>();
        final Map<Integer, Set<Long>> layers = new HashMap<>();
        java.util.Iterator<Map.Entry<Integer, Set<Long>>> iterator;
        Set<Long> set;
        int cursor, y;

        MergeJob(Snapshot base,int limit) {
            this.base=base;
            this.limit=Math.max(1,limit);
        }

        boolean advance(int budget,long nanos) {
            long start=System.nanoTime();
            for(int i=0;i<budget;i++) {
                if(nanos>0 && i>0 && (iterator!=null || (i&31)==0) && System.nanoTime()-start>=nanos) return false;
                if(cursor<base.blocks().size()) {
                    BlockPos p=base.blocks().get(cursor++).pos;
                    if(p!=null) {
                        long xz=((long)p.getX()<<32) ^ (p.getZ()&0xffffffffL);
                        layers.computeIfAbsent(p.getY(),k->new HashSet<>()).add(xz);
                    }
                    continue;
                }
                if(iterator==null) iterator=layers.entrySet().iterator();
                if(set==null || set.isEmpty()) {
                    if(!iterator.hasNext()) return true;
                    var layer=iterator.next();
                    y=layer.getKey();
                    set=layer.getValue();
                }
                if(out.size()>=limit) {
                    out.clear();
                    if(base.overallBounds()!=null) out.add(base.overallBounds());
                    return true;
                }
                mergeOne();
            }
            return false;
        }

        private void mergeOne() {
            long seed = set.iterator().next();
            int x0 = (int) (seed >> 32);
            int z0 = (int) seed;

            int x1 = x0;
            while (set.contains(((((long) (x1 + 1)) << 32) ^ (z0 & 0xffffffffL)))) {
                x1++;
            }

            int z1 = z0;
            outer:
            while (true) {
                int nz = z1 + 1;
                for (int x = x0; x <= x1; x++) {
                    long key = (((long) x) << 32) ^ (nz & 0xffffffffL);
                    if (!set.contains(key)) break outer;
                }
                z1 = nz;
            }

            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    long key = (((long) x) << 32) ^ (z & 0xffffffffL);
                    set.remove(key);
                }
            }

            out.add(new Box(x0, y, z0, x1 + 1, y + 1, z1 + 1).expand(0.01));
        }
    }
}
