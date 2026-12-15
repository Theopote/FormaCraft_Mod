package com.formacraft.client.ui.panel.chat;

import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for D5-02: ChatPreviewAdjustCommand must not hijack normal
 * build/edit prompts or English substrings like "backup", "downtown", "setup".
 */
class ChatPreviewAdjustCommandTest {

    @Test
    void parsesValidShortAdjustCommands() {
        var north3 = ChatPreviewAdjustCommand.parse("向北移3格", Direction.SOUTH);
        assertNotNull(north3);
        assertEquals(0, north3.dx());
        assertEquals(0, north3.dy());
        assertEquals(-3, north3.dz());

        var up2 = ChatPreviewAdjustCommand.parse("up 2", Direction.NORTH);
        assertNotNull(up2);
        assertEquals(2, up2.dy());

        var back3 = ChatPreviewAdjustCommand.parse("back 3", Direction.NORTH);
        assertNotNull(back3);
        assertEquals(3, back3.dz());

        var more = ChatPreviewAdjustCommand.parse("再往前多一点", Direction.EAST);
        assertNotNull(more);
        assertEquals(2, more.dx());
    }

    @Test
    void rejectsNormalBuildPromptsAndEnglishSubstrings() {
        assertNull(ChatPreviewAdjustCommand.parse("向北的房子加3层", Direction.NORTH));
        assertNull(ChatPreviewAdjustCommand.parse("backup", Direction.NORTH));
        assertNull(ChatPreviewAdjustCommand.parse("downtown", Direction.NORTH));
        assertNull(ChatPreviewAdjustCommand.parse("setup", Direction.NORTH));
        assertNull(ChatPreviewAdjustCommand.parse("add a window on the north wall", Direction.NORTH));
        assertNull(ChatPreviewAdjustCommand.parse("把西面的屋顶改成歇山顶", Direction.NORTH));
    }
}
