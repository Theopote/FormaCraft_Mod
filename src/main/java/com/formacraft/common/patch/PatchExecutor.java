package com.formacraft.common.patch;

import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.world.BlockMutationAccess;
import com.formacraft.common.world.BlockSnapshot;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * Patch 执行器：在服务端世界应用增量修改。
 * <p>
 * 约定：
 * - place/replace：setBlockState(target)
 * - remove：setBlockState(AIR)
 * <p>
 * 跳过未加载区块、世界高度越界与非法方块目标（计入 {@link ApplyResult}）。
 * 成功以写后 getState 校验为准（verified），setState 返回值 alone 不算完成。
 */
public final class PatchExecutor {
    private static final FcaLog LOG = FcaLog.of("PatchExecutor");

    private PatchExecutor() {}

    public record ApplyResult(
            int attempted,
            int accepted,
            int verified,
            int skippedWorldHeight,
            int skippedUnloaded,
            int skippedIllegal,
            int skippedSameState,
            int failedWrites
    ) {
        /** 兼容旧六参数：applied→verified，其余 skip/fail。 */
        public ApplyResult(
                int applied,
                int skippedWorldHeight,
                int skippedUnloaded,
                int skippedIllegal,
                int skippedSameState,
                int failedWrites
        ) {
            this(applied + skippedWorldHeight + skippedUnloaded + skippedIllegal + skippedSameState + failedWrites,
                    applied, applied, skippedWorldHeight, skippedUnloaded, skippedIllegal, skippedSameState, failedWrites);
        }

        public ApplyResult(int applied, int skippedWorldHeight, int skippedUnloaded, int skippedIllegal) {
            this(applied, skippedWorldHeight, skippedUnloaded, skippedIllegal, 0, 0);
        }

        /** 兼容旧字段名：已校验成功写入数。 */
        public int applied() {
            return verified;
        }

        public int skippedTotal() {
            return skippedWorldHeight + skippedUnloaded + skippedIllegal + skippedSameState;
        }

        /** 玩家可读的应用结果摘要（中文）。 */
        public String summaryZh() {
            if (verified <= 0 && skippedTotal() <= 0 && failedWrites <= 0) {
                return "未应用任何方块修改";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("已应用 ").append(verified).append(" 个方块");
            if (skippedWorldHeight > 0) {
                sb.append("，跳过 ").append(skippedWorldHeight).append(" 个越界方块");
            }
            if (skippedUnloaded > 0) {
                sb.append("，跳过 ").append(skippedUnloaded).append(" 个未加载区块方块");
            }
            if (skippedIllegal > 0) {
                sb.append("，跳过 ").append(skippedIllegal).append(" 个非法目标");
            }
            if (skippedSameState > 0) sb.append("，同状态跳过 ").append(skippedSameState).append(" 个");
            if (failedWrites > 0) sb.append("，写入失败 ").append(failedWrites).append(" 个");
            return sb.toString();
        }
    }

    public static ApplyResult applyToAccess(BlockMutationAccess access, BlockPos origin, List<BlockPatch> patches) {
        return applyToAccess(access, origin, patches, null);
    }

    static boolean validOffset(BlockPatch p) {
        return p != null && Math.abs((long) p.dx()) <= 512
                && Math.abs((long) p.dz()) <= 512 && Math.abs((long) p.dy()) <= 384;
    }

    static ApplyResult applyToAccess(BlockMutationAccess access, BlockPos origin, List<BlockPatch> patches,
                                     java.util.Map<BlockPos, BlockSnapshot> observedWrites) {
        if (access == null || origin == null || patches == null || patches.isEmpty()) {
            return new ApplyResult(0, 0, 0, 0);
        }
        int attempted = 0;
        int accepted = 0;
        int verified = 0;
        int skippedHeight = 0;
        int skippedUnloaded = 0;
        int skippedIllegal = 0;
        int sameState = 0;
        int failedWrites = 0;

        // J-03: Hard offset & batch-size bounds prevent malformed/hallucinated patches from stalling the server.
        final int maxBatchSize = 500_000;
        if (patches.size() > maxBatchSize) {
            LOG.warn("patch apply rejected oversized batch size={} (max={})", patches.size(), maxBatchSize);
            return new ApplyResult(patches.size(), 0, 0, 0, 0, patches.size(), 0, 0);
        }

        for (BlockPatch p : patches) {
            attempted++;
            if (!validOffset(p)) {
                skippedIllegal++;
                continue;
            }
            BlockPos pos = origin.add(p.dx(), p.dy(), p.dz());

            if (!access.isInsideBuildBounds(pos)) {
                skippedHeight++;
                continue;
            }
            if (!access.isChunkReady(pos)) {
                skippedUnloaded++;
                continue;
            }

            BlockState target = BlockPatchTargetResolver.resolve(p);
            if (target == null) {
                skippedIllegal++;
            } else if (matchesTargetState(target, access.getState(pos))) {
                sameState++;
            } else {
                // A null observation denotes an attempted write whose outcome is unknown.
                if (observedWrites != null) observedWrites.put(pos.toImmutable(), null);
                var write = access.writeSnapshot(pos, BlockSnapshot.of(target));
                if (write.changedWorldPossibly()) {
                    accepted++;
                }
                BlockState after;
                if (observedWrites == null) {
                    after = access.getState(pos);
                } else {
                    var snapshot = access.getSnapshot(pos);
                    observedWrites.put(pos.toImmutable(), snapshot);
                    after = snapshot.state();
                }
                // R2-02: Connecting blocks (panes/fences/walls/stairs) legitimately return STATE_ONLY
                // when neighbor updates rewrite connection flags right after setBlockState.
                boolean writeOk = write.isFullSuccess()
                        || (write == com.formacraft.common.world.SnapshotWriteResult.STATE_ONLY
                                && isConnectingBlock(target));
                if (writeOk && matchesTargetState(target, after)) {
                    verified++;
                } else {
                    failedWrites++;
                }
            }
        }

        if (skippedHeight + skippedUnloaded + skippedIllegal > 0) {
            LOG.debug("patch apply skipped height={} unloaded={} illegal={} verified={}",
                    skippedHeight, skippedUnloaded, skippedIllegal, verified);
        }
        return new ApplyResult(attempted, accepted, verified, skippedHeight, skippedUnloaded,
                skippedIllegal, sameState, failedWrites);
    }

    private static boolean isConnectingBlock(BlockState state) {
        if (state == null) return false;
        return state.getBlock() instanceof net.minecraft.block.StairsBlock
                || state.getBlock() instanceof net.minecraft.block.FenceBlock
                || state.getBlock() instanceof net.minecraft.block.PaneBlock
                || state.getBlock() instanceof net.minecraft.block.WallBlock;
    }

    /**
     * J-02: Share connecting-state verification semantics with BuildTask.matchesForwardTarget.
     * Neighbor updates legitimately rewrite shape/cardinal connection flags on stairs, fences,
     * panes, and walls right after setBlockState.
     */
    static boolean matchesTargetState(BlockState desired, BlockState actual) {
        if (desired == null || actual == null) return false;
        if (desired.equals(actual)) return true;
        if (desired.getBlock() != actual.getBlock()) return false;
        boolean stairs = desired.getBlock() instanceof net.minecraft.block.StairsBlock;
        boolean connected = desired.getBlock() instanceof net.minecraft.block.FenceBlock
                || desired.getBlock() instanceof net.minecraft.block.PaneBlock
                || desired.getBlock() instanceof net.minecraft.block.WallBlock;
        if (!stairs && !connected) return false;
        for (var property : desired.getProperties()) {
            String name = property.getName();
            if (stairs && "shape".equals(name)) continue;
            if (connected && java.util.Set.of("north", "south", "east", "west", "up").contains(name)) continue;
            if (!java.util.Objects.equals(desired.get(property), actual.get(property))) return false;
        }
        return true;
    }

}
