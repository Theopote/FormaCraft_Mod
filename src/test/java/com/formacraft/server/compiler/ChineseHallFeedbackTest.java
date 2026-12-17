package com.formacraft.server.compiler;

import com.formacraft.common.network.FormaCraftNetworking.PreviewOutlinePayload;
import com.formacraft.common.preview.HallFeedback;
import com.formacraft.common.preview.OutlineBlock;
import com.formacraft.client.preview.OutlinePreviewState;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ChineseHallFeedbackTest {
    @AfterEach void reset() { OutlinePreviewState.clear(); }

    @Test void feedbackTravelsAtomicallyAndDoesNotSurviveReplacement() {
        var p=new BlockPos(-42,76,19);
        var data=new HallFeedback("厅堂",List.of(new HallFeedback.Note(true,"入口",List.of(p))));
        var outline=List.of(new OutlineBlock(p));
        var buf=new PacketByteBuf(Unpooled.buffer());
        try {
            PreviewOutlinePayload.CODEC.encode(buf,new PreviewOutlinePayload(outline,data));
            var decoded=PreviewOutlinePayload.CODEC.decode(buf);
            assertEquals(data,decoded.feedback());
            assertFalse(buf.isReadable());
            OutlinePreviewState.setBlocks(decoded.blocks(),decoded.feedback());
            assertEquals(data,OutlinePreviewState.snapshot().feedback());
            OutlinePreviewState.setBlocks(outline);
            assertEquals(HallFeedback.EMPTY,OutlinePreviewState.snapshot().feedback());
            OutlinePreviewState.setBlocks(outline,data);
            OutlinePreviewState.clear();
            assertFalse(OutlinePreviewState.snapshot().active());
            assertEquals(HallFeedback.EMPTY,OutlinePreviewState.snapshot().feedback());
            PreviewOutlinePayload.CODEC.encode(buf,new PreviewOutlinePayload(outline));
            assertEquals(HallFeedback.EMPTY,PreviewOutlinePayload.CODEC.decode(buf).feedback());
        } finally { buf.release(); }
    }

    @Test void decoderRejectsExcessMarkers() {
        var buf=new PacketByteBuf(Unpooled.buffer());
        try {
            buf.writeString("test");
            buf.writeVarInt(1);
            buf.writeBoolean(false);
            buf.writeString("test");
            buf.writeVarInt(HallFeedback.MAX_POINTS+1);
            assertThrows(IllegalArgumentException.class,()->HallFeedback.read(buf));
        } finally { buf.release(); }
    }
}
