package com.formacraft.common.network.packet;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression guards for D6-05: malicious wire counts must fail fast with
 * IllegalArgumentException rather than pre-allocating huge ArrayLists (OOM).
 */
class PacketDecodeBudgetTest {

    @Test
    void blockPatchPacketRejectsExcessiveAndNegativeCounts() {
        // R8-02: Wire patch cap must accommodate a full legal 64^3 selection.
        assertTrue(BlockPatchPacket.MAX_WIRE_PATCHES >= 64 * 64 * 64);

        PacketByteBuf huge = new PacketByteBuf(Unpooled.buffer());
        huge.writeVarInt(Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> BlockPatchPacket.readPatches(huge));

        PacketByteBuf neg = new PacketByteBuf(Unpooled.buffer());
        neg.writeVarInt(-5);
        assertThrows(IllegalArgumentException.class, () -> BlockPatchPacket.readPatches(neg));

        PacketByteBuf hugeZones = new PacketByteBuf(Unpooled.buffer());
        hugeZones.writeVarInt(BlockPatchPacket.MAX_WIRE_ZONES + 1);
        assertThrows(IllegalArgumentException.class, () -> BlockPatchPacket.readProtectedZones(hugeZones));
    }

    @Test
    void outlineShapePacketRejectsExcessiveVertexCounts() {
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        buf.writeBoolean(true);
        buf.writeString("polygon");
        buf.writeVarInt(0);
        buf.writeVarInt(64);
        buf.writeVarInt(OutlineShapePacket.MAX_WIRE_VERTICES + 1);
        assertThrows(IllegalArgumentException.class, () -> OutlineShapePacket.readOutline(buf));
    }
}
