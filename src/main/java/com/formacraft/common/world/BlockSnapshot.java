package com.formacraft.common.world;

import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * 方块快照：BlockState + 可选方块实体 NBT（含 id，便于 undo 恢复）。
 * <p>
 * 无法序列化的 BE / 跨版本非法 NBT 时允许 nbt 为 null，同时标记 {@code degraded=true}，
 * 避免恢复阶段误报为 {@code FULL}（J-09）。
 */
public record BlockSnapshot(BlockState state, @Nullable NbtCompound blockEntityNbt, boolean degraded) {
    public BlockSnapshot {
        Objects.requireNonNull(state, "state");
        if (blockEntityNbt != null) {
            blockEntityNbt = blockEntityNbt.copy();
        }
    }

    public BlockSnapshot(BlockState state, @Nullable NbtCompound blockEntityNbt) {
        this(state, blockEntityNbt, false);
    }

    public static BlockSnapshot of(BlockState state) {
        return new BlockSnapshot(state, null, false);
    }

    public static BlockSnapshot of(BlockState state, @Nullable NbtCompound nbt) {
        return new BlockSnapshot(state, nbt, false);
    }

    /** BlockEntity 序列化降级时使用：仅保留 BlockState，恢复时不可报 FULL。 */
    public static BlockSnapshot degraded(BlockState state) {
        return new BlockSnapshot(state, null, true);
    }

    /** 状态与 NBT 均相同才视为同一快照（NBT 按内容比较）。 */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BlockSnapshot(BlockState state1, NbtCompound entityNbt, boolean otherDegraded))) return false;
        if (degraded != otherDegraded) return false;
        if (!state.equals(state1)) return false;
        if (blockEntityNbt == null) return entityNbt == null;
        return blockEntityNbt.equals(entityNbt);
    }

    @Override
    public int hashCode() {
        int h = 31 * state.hashCode() + (blockEntityNbt == null ? 0 : blockEntityNbt.hashCode());
        return 31 * h + Boolean.hashCode(degraded);
    }
}
