package com.formacraft.server.build;

import com.formacraft.common.patch.history.PatchTransaction;
import com.formacraft.common.world.BlockSnapshot;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PatchHistoryManagerTest {
    private final UUID playerA = UUID.randomUUID();
    private final UUID playerB = UUID.randomUUID();

    @BeforeAll
    static void init() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @AfterEach
    void tearDown() {
        PatchHistoryManager.clearAll();
    }

    @Test
    void evictionRemovesLedgerEntriesForOldestTransactions() {
        Object world = new Object();
        int capacity = PatchHistoryManager.maxHistory();
        UUID first = null;
        for (int i = 0; i < capacity + 3; i++) {
            BlockPos p = new BlockPos(i, 1, 0);
            UUID id = PatchHistoryManager.recordCompletedTransaction(playerA, world, txAt(p));
            if (i == 0) first = id;
        }
        assertEquals(capacity, PatchHistoryManager.undoSize(playerA));
        assertEquals(capacity, PlayerMutationLedger.get().undoSize(playerA));

        java.util.Set<UUID> remaining = new java.util.HashSet<>();
        while (PlayerMutationLedger.get().canUndo(playerA)) {
            remaining.add(PlayerMutationLedger.get().popUndo(playerA).transactionId());
        }
        assertFalse(remaining.contains(first));
        assertEquals(capacity, remaining.size());
    }

    @Test
    void historiesAreIsolatedAcrossPlayers() {
        Object world = new Object();
        UUID aTx = PatchHistoryManager.recordCompletedTransaction(
                playerA, world, txAt(new BlockPos(1, 1, 0)));
        UUID bTx = PatchHistoryManager.recordCompletedTransaction(
                playerB, world, txAt(new BlockPos(2, 1, 0)));

        assertEquals(1, PatchHistoryManager.undoSize(playerA));
        assertEquals(1, PatchHistoryManager.undoSize(playerB));
        assertEquals(aTx, PatchHistoryManager.peekUndoTransactionId(playerA));
        assertEquals(bTx, PatchHistoryManager.peekUndoTransactionId(playerB));
        assertNotEquals(aTx, bTx);

        PatchHistoryManager.clear(playerA);
        assertEquals(0, PatchHistoryManager.undoSize(playerA));
        assertFalse(PlayerMutationLedger.get().canUndo(playerA));
        assertEquals(1, PatchHistoryManager.undoSize(playerB));
        assertEquals(bTx, PatchHistoryManager.peekUndoTransactionId(playerB));
        assertTrue(PlayerMutationLedger.get().canUndo(playerB));
    }

    private static PatchTransaction txAt(BlockPos p) {
        return PatchTransaction.fromSnapshots(
                BlockPos.ORIGIN,
                Map.of(p, BlockSnapshot.of(Blocks.AIR.getDefaultState())),
                Map.of(p, BlockSnapshot.of(Blocks.STONE.getDefaultState())));
    }

    @Test void partialPatchRecoveryIsSeparateAndRejectsExternalChanges() {
        var world = new Object();
        var access = new com.formacraft.test.FakeBlockMutationAccess();
        var pos = new BlockPos(0, 1, 0);
        access.mutateThenReject.add(pos);
        access.rejectRestore.add(pos);
        var patch = new com.formacraft.common.patch.BlockPatch(com.formacraft.common.patch.BlockPatch.PLACE, 0, 0, 0, "minecraft:stone");
        var result = PatchHistoryManager.applyTracked(world, playerA, pos, java.util.List.of(patch), access, false);
        assertEquals(com.formacraft.common.patch.BuildExecutionStatus.ROLLBACK_INCOMPLETE, result.status());
        assertFalse(PatchHistoryManager.canUndo(playerA));
        assertFalse(PatchHistoryManager.recover(world, playerB, access).available());
        assertTrue(PatchHistoryManager.recover(new Object(), playerA, access).wrongWorld());
        access.rejectRestore.clear();
        access.states.put(pos, Blocks.DIRT.getDefaultState());
        assertEquals(1, PatchHistoryManager.recover(world, playerA, access).conflicts());
        assertEquals(Blocks.DIRT.getDefaultState(), access.getState(pos));
        access.states.put(pos, Blocks.STONE.getDefaultState());
        assertTrue(PatchHistoryManager.recover(world, playerA, access).complete());
        assertTrue(access.getState(pos).isAir());
        assertFalse(PatchHistoryManager.recover(world, playerA, access).available());
        assertFalse(PatchHistoryManager.canRedo(playerA));
    }

    @Test void stateOnlyChestCanRecoverWithoutMovingNormalHistory() {
        var world = new Object();
        var access = new com.formacraft.test.FakeBlockMutationAccess();
        var pos = new BlockPos(0, 1, 0);
        var previous = PatchHistoryManager.recordCompletedTransaction(playerA, world, txAt(pos.west()));
        var tag = new net.minecraft.nbt.NbtCompound();
        tag.putString("id", "minecraft:chest");
        access.states.put(pos, Blocks.CHEST.getDefaultState());
        access.blockEntityNbt.put(pos, tag.copy());
        access.failNbtRestore.add(pos);
        access.rejected.add(pos.east());
        var patches = java.util.List.of(
                new com.formacraft.common.patch.BlockPatch(com.formacraft.common.patch.BlockPatch.PLACE, 0, 0, 0, "minecraft:stone"),
                new com.formacraft.common.patch.BlockPatch(com.formacraft.common.patch.BlockPatch.PLACE, 1, 0, 0, "minecraft:stone"));
        var result = PatchHistoryManager.applyTracked(world, playerA, pos, patches, access, false);
        assertEquals(1, result.recoveredStateOnly());
        assertEquals(1, PatchHistoryManager.lastResidualCount(playerA));
        assertEquals(previous, PatchHistoryManager.peekUndoTransactionId(playerA));
        access.failNbtRestore.clear();
        assertTrue(PatchHistoryManager.recover(world, playerA, access).complete());
        assertEquals(tag, access.blockEntityNbt.get(pos));
        assertEquals(previous, PatchHistoryManager.peekUndoTransactionId(playerA));
    }
}
