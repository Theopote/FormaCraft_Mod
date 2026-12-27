package com.formacraft.server.world;

import com.formacraft.common.world.BlockMutationAccess;
import com.formacraft.common.world.BlockSnapshot;
import com.formacraft.common.world.SnapshotWriteResult;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtReadView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;

/** Server-owned adapter for world state and block entity snapshots. */
public final class ServerBlockMutationAccess {
    private static final org.slf4j.Logger LOGGER = BlockMutationAccess.LOGGER;

    private ServerBlockMutationAccess() {}

    public static BlockMutationAccess forWorld(ServerWorld world) {
        java.util.Objects.requireNonNull(world, "world");
        return new BlockMutationAccess() {
            @Override
            public boolean isInsideHeight(BlockPos pos) {
                return WorldBuildBounds.isInsideWorldHeight(world, pos);
            }

            @Override
            public boolean isInsideBuildBounds(BlockPos pos) {
                return WorldBuildBounds.isInsideBuildBounds(world, pos);
            }

            @Override
            public boolean isChunkReady(BlockPos pos) {
                return WorldBuildBounds.isChunkReady(world, pos);
            }

            @Override
            public BlockState getState(BlockPos pos) {
                return world.getBlockState(pos);
            }

            @Override
            public boolean setState(BlockPos pos, BlockState state) {
                if (!isInsideBuildBounds(pos) || !isChunkReady(pos)) return false;
                return world.setBlockState(pos, state, 3);
            }

            @Override
            public BlockSnapshot getSnapshot(BlockPos pos) {
                BlockState state = world.getBlockState(pos);
                BlockEntity be = world.getBlockEntity(pos);
                if (be == null) {
                    return BlockSnapshot.of(state);
                }
                try {
                    NbtCompound nbt = be.createNbtWithIdentifyingData(world.getRegistryManager());
                    return BlockSnapshot.of(state, nbt);
                } catch (RuntimeException e) {
                    LOGGER.warn("Failed to serialize block entity at {}; degraded state-only snapshot (not FULL-guaranteed)",
                            pos, e);
                    return BlockSnapshot.degraded(state);
                }
            }

            @Override
            public SnapshotWriteResult writeSnapshot(BlockPos pos, BlockSnapshot snapshot) {
                if (snapshot == null || !isInsideBuildBounds(pos) || !isChunkReady(pos)) return SnapshotWriteResult.REJECTED;
                try {
                    NbtCompound nbt = snapshot.blockEntityNbt();
                    // A retry may only need entity data. Vanilla returns false for an unchanged state.
                    boolean entityOnly = nbt != null && !nbt.isEmpty()
                            && snapshot.state().equals(world.getBlockState(pos));
                    if (!entityOnly && !world.setBlockState(pos, snapshot.state(), 3)) {
                        return SnapshotWriteResult.REJECTED;
                    }
                    boolean nbtOk = true;
                    if (nbt != null && !nbt.isEmpty()) {
                        nbtOk = false;
                        try {
                            BlockEntity existing = world.getBlockEntity(pos);
                            if (existing != null) {
                                try (ErrorReporter.Logging logging =
                                             new ErrorReporter.Logging(existing.getReporterContext(), LOGGER)) {
                                    existing.read(NbtReadView.create(logging, world.getRegistryManager(), nbt));
                                    existing.markDirty();
                                }
                                nbtOk = true;
                            } else {
                                BlockEntity created = BlockEntity.createFromNbt(
                                        pos, snapshot.state(), nbt, world.getRegistryManager());
                                if (created != null) {
                                    world.addBlockEntity(created);
                                    nbtOk = true;
                                } else {
                                    LOGGER.warn(
                                            "Could not recreate block entity at {} from NBT; STATE_ONLY",
                                            pos);
                                }
                            }
                        } catch (RuntimeException e) {
                            LOGGER.warn("Failed to restore block entity NBT at {}; STATE_ONLY", pos, e);
                        }
                    }

                    BlockSnapshot after = getSnapshot(pos);
                    if (snapshot.degraded()) {
                        return SnapshotWriteResult.STATE_ONLY;
                    }
                    if (after.equals(snapshot)) return SnapshotWriteResult.FULL;
                    if (after.state().equals(snapshot.state())) {
                        return (nbt != null && !nbt.isEmpty() && !nbtOk)
                                ? SnapshotWriteResult.STATE_ONLY
                                : (nbt != null && !nbt.isEmpty() ? SnapshotWriteResult.STATE_ONLY : SnapshotWriteResult.FULL);
                    }
                    return SnapshotWriteResult.STATE_ONLY;
                } catch (RuntimeException e) {
                    LOGGER.warn("writeSnapshot failed at {}", pos, e);
                    return SnapshotWriteResult.ERROR;
                }
            }
        };
    }
}
