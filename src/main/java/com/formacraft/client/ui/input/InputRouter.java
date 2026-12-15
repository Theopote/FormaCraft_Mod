package com.formacraft.client.ui.input;

import com.formacraft.client.ui.FormacraftUIState;
import com.formacraft.client.ui.FormaCraftHudOverlay;
import com.formacraft.client.tool.ToolManager;
import com.formacraft.client.interaction.AnchorState;
import com.formacraft.client.interaction.CursorRaycastHelper;
import com.formacraft.client.preview.PreviewModalState;
import com.formacraft.client.ui.panel.BasePanel;
import com.formacraft.client.ui.panel.BuildConfirmPanel;
import com.formacraft.client.ui.panel.PanelType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.lwjgl.glfw.GLFW;
import com.formacraft.client.network.FormaCraftClientNetworking;

/**
 * 输入路由中心（HUD 模式）
 * <p> <p>
 * 负责处理：
 * - 面板内：鼠标、键盘全部进入 UI
 * - 面板外：恢复原版游戏交互
 * - 中键按住时允许转动视角
 * - 不锁定鼠标，不使用 Screen
 */
public class InputRouter {

    private static final Logger LOGGER = LoggerFactory.getLogger("FormaCraft-InputRouter");
    // 最新鼠标位置，由 MouseMixin 更新
    private static double mouseX;
    private static double mouseY;
    /** 上一帧鼠标是否在 UI 内；用于离开时自动取消输入焦点 */
    private static boolean wasMouseInsideUI = false;

    public static boolean leftDown = false;
    public static boolean rightDown = false;
    public static boolean middleDown = false;
    
    // 标记：上一次点击是否被UI处理了
    // 用于防止UI处理点击后，Minecraft仍然处理残留状态
    private static boolean lastClickHandledByUI = false;

    /**
     * 当 UI 在 ESC 按下时主动关闭（HUD 模式，不是 Screen）时，必须把“按下→重复→释放”这整个按键序列吞掉。
     * 否则：按住 ESC 会产生 repeat，UI 关闭后 repeat 可能落到原版，导致打开暂停菜单。
     */
    private static boolean consumeEscapeUntilRelease = false;

    public static boolean isConsumingEscapeUntilRelease() {
        return consumeEscapeUntilRelease;
    }

    public static void clearConsumeEscapeUntilRelease() {
        consumeEscapeUntilRelease = false;
    }

    /** 更新鼠标位置（来自 MouseMixin） */
    public static void updateMouse(double x, double y) {
        mouseX = x;
        mouseY = y;
        if (!FormacraftUIState.isOpen) {
            wasMouseInsideUI = false;
            return;
        }
        boolean inside = isMouseInsideUI(x, y);
        if (wasMouseInsideUI && !inside) {
            blurActivePanel();
        }
        wasMouseInsideUI = inside;
    }

    private static void blurActivePanel() {
        BasePanel panel = getPanel();
        if (panel != null) panel.blurKeyboardFocus();
    }

    /** 获取当前面板 */
    private static BasePanel getPanel() {
        if (!FormacraftUIState.isOpen) return null;
        // 面板可能还没初始化（MinecraftClient 构造期），这里确保延迟初始化
        if (!FormaCraftHudOverlay.ensurePanelsReady()) return null;
        return switch (FormaCraftHudOverlay.activePanel) {
            case CHAT -> FormaCraftHudOverlay.CHAT_PANEL;
            case TOOLS -> FormaCraftHudOverlay.TOOL_PANEL;
            case COMPONENT_LIBRARY -> FormaCraftHudOverlay.COMPONENT_LIBRARY_PANEL;
            case COMPONENT_CAPTURE -> FormaCraftHudOverlay.COMPONENT_CAPTURE_PANEL;
            case SETTINGS -> FormaCraftHudOverlay.SETTINGS_PANEL;
            default -> null;
        };
    }

    /** 是否在 UI 区域内 */
    public static boolean isMouseInsideUI(double x, double y) {
        if (!FormacraftUIState.isOpen) return false;

        BasePanel panel = getPanel();
        if (panel == null) return false;

        panel.ensureLayout();

        boolean inside = panel.isInteractiveArea(x, y);

        LOGGER.debug("[InputRouter] mouse={},{} insideUI={}", x, y, inside);

        return inside;
    }

    public static boolean isMouseInsideUI() {
        return isMouseInsideUI(mouseX, mouseY);
    }

    /** 预览模态锁：只允许确认/取消。 */
    private static boolean isPreviewLocked() {
        return PreviewModalState.isLocked();
    }

    /** 鼠标点击事件 */
    public static boolean onMouseClick(double x, double y, int button, int action) {
        // 🔒 预览锁定中：只允许 BuildConfirmPanel，其他全部拦截（包含世界/工具/聊天）
        if (isPreviewLocked()) {
            // 更新按钮状态（用于中键视角逻辑等）
            switch (button) {
                case 0 -> leftDown = (action == 1);
                case 1 -> rightDown = (action == 1);
                case 2 -> middleDown = (action == 1);
            }

            if(BuildConfirmPanel.INSTANCE.capturesPointer(x,y) && action==1) {
                BuildConfirmPanel.INSTANCE.mouseClicked(x,y,button);lastClickHandledByUI=true;return true;
            }
            boolean handled = false;
            boolean chatActive = FormacraftUIState.isOpen
                    && FormaCraftHudOverlay.activePanel == PanelType.CHAT;
            boolean insideChat = chatActive && isMouseInsideUI(x, y);

            if (insideChat && action == 1) {
                BasePanel panel = getPanel();
                if (panel != null) {
                    panel.mouseClicked(x, y, button);
                    handled = true;
                }
            }
            if (!handled && BuildConfirmPanel.INSTANCE.isVisible() && action == 1) {
                BuildConfirmPanel.INSTANCE.mouseClicked(x, y, button);
            }
            return true;
        }

        if (!FormacraftUIState.isOpen) {
            lastClickHandledByUI = false;
            return false;
        }

        // 更新按钮状态
        switch (button) {
            case 0 -> leftDown = (action == 1);
            case 1 -> rightDown = (action == 1);
            case 2 -> middleDown = (action == 1);
        }

        // 只处理按下事件（action == 1），释放事件（action == 0）不处理
        if (action != 1) {
            lastClickHandledByUI = false;
            return false;
        }

        // 重要：先尝试让UI处理点击，不管鼠标位置判断如何
        // 这样可以确保点击UI按钮时（如折叠按钮、关闭按钮）都能被正确处理
        
        // BuildConfirmPanel 永远优先
        if (BuildConfirmPanel.INSTANCE.isVisible()) {
            if (BuildConfirmPanel.INSTANCE.mouseClicked(x, y, button)) {
                lastClickHandledByUI = true;
                return true; // UI已处理
            }
        }

        // 尝试让面板处理点击（包括按钮、标签等）
        BasePanel panel = getPanel();
        if (panel != null && panel.mouseClicked(x, y, button)) {
            lastClickHandledByUI = true;
            return true; // UI已处理（点击了按钮或标签等）
        }

        // Tools/Anchor：UI 打开且鼠标在面板外时：
        // - 先交给当前工具（工具可消费左/右键）
        // - 若工具未消费：右键设置锚点；左键也应被吞掉（完全拦截原版破坏/放置/开箱）
        boolean inside = isMouseInsideUI(x, y);
        if (!inside) {
            // 点在世界区域：立即取消 UI 输入焦点，避免键盘仍被输入框占用
            blurActivePanel();
        }
        if (!inside && (button == 0 || button == 1)) {
            // 特殊处理：构件库模式下的右键放置（双击构件后）
            if (button == 1) {
                var toolState = com.formacraft.client.tool.ComponentTool.INSTANCE.getState();
                if (toolState.useLibrary) {
                    // 尝试通过 ComponentTool 处理右键放置
                    if (com.formacraft.client.tool.ComponentTool.INSTANCE.onMouseClick(x, y, button)) {
                        lastClickHandledByUI = true;
                        return true;
                    }
                }
            }
            
            // 特殊处理：构件拾取面板激活时的世界交互
            if (FormaCraftHudOverlay.activePanel == PanelType.COMPONENT_CAPTURE) {
                var hit = CursorRaycastHelper.getLastBlockHit();
                if (hit != null && FormaCraftHudOverlay.COMPONENT_CAPTURE_PANEL != null) {
                    if (FormaCraftHudOverlay.COMPONENT_CAPTURE_PANEL.handleWorldClick(hit, button)) {
                        lastClickHandledByUI = true;
                        return true;
                    }
                }
            }
            
            if (ToolManager.handleWorldClick(x, y, button)) {
                lastClickHandledByUI = true;
                return true;
            }
            if (button == 1) {
                var hit = CursorRaycastHelper.getLastBlockHit();
                var anchorTarget = com.formacraft.client.tool.WorkPlaneTool.INSTANCE.state().fixed()
                        ? CursorRaycastHelper.getDrawingBlockPos() : hit == null ? null : hit.getBlockPos().up();
                if (anchorTarget != null) {
                    // 锁定平面时用平面交点；否则放在命中方块上方一格。
                    net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
                    net.minecraft.util.math.Direction facing = (mc != null && mc.player != null) ? mc.player.getHorizontalFacing() : net.minecraft.util.math.Direction.NORTH;
                    AnchorState.set(anchorTarget, facing);
                }
                lastClickHandledByUI = true;
                return true;
            }
            // 左键：不做任何事，但仍然拦截原版破坏方块
            lastClickHandledByUI = true;
            return true;
        }

        // 如果UI没有处理，再检查是否在UI区域内
        // 如果在UI区域内但UI没有处理，也应该阻止游戏处理（防止误触）
        if (inside) {
            lastClickHandledByUI = true;
            return true; // 在UI区域内，阻止游戏处理
        }

        lastClickHandledByUI = false;
        return false; // 不在UI区域内，允许游戏处理
    }
    
    /** 检查上一次点击是否被UI处理了 */
    public static boolean wasLastClickHandledByUI() {
        return lastClickHandledByUI;
    }
    
    /** 清除UI处理标记（在每帧开始时调用） */
    public static void clearLastClickHandledFlag() {
        lastClickHandledByUI = false;
    }

    /**
     * 滚轮事件
     */
    public static void onMouseScroll(double x, double y, double amount) {
        if (isPreviewLocked()) {
            if (FormacraftUIState.isOpen
                    && FormaCraftHudOverlay.activePanel == PanelType.CHAT) {
                BasePanel panel = getPanel();
                if (panel != null) panel.mouseScrolled(x, y, amount);
            }
            return;
        }
        if (!FormacraftUIState.isOpen) return;
        boolean inside = isMouseInsideUI(x, y);

        if (inside) {
            BasePanel panel = getPanel();
            if (panel != null) panel.mouseScrolled(x, y, amount);
        }

    }

    /** 键盘事件 */
    public static boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        // 🔒 预览锁定：
        // - 鼠标/字符输入/滚轮全部拦截
        // - 键盘：ESC/Enter/CtrlZ/CtrlY 给确认面板；侧栏内可继续打字；其余放行 WASD
        if (isPreviewLocked()) {
            // D4-03: If the sidebar chat/text input currently holds keyboard focus, let it consume
            // typing, Enter, and Ctrl+Z/Y first so pressing Enter in chat never accidentally confirms a build.
            BasePanel focusedPanel = FormacraftUIState.isOpen ? getPanel() : null;
            boolean sidebarTyping = focusedPanel != null && focusedPanel.wantsKeyboardInput();
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (sidebarTyping) {
                    focusedPanel.blurKeyboardFocus();
                    return true;
                }
                BuildConfirmPanel.INSTANCE.cancel();
                return true;
            }
            if (sidebarTyping) {
                focusedPanel.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                BuildConfirmPanel.INSTANCE.confirm();
                return true;
            }
            boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
            boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
            if (ctrl && keyCode == GLFW.GLFW_KEY_Z) {
                if (shift) FormaCraftClientNetworking.sendPatchRedo();
                else FormaCraftClientNetworking.sendPatchUndo();
                return true;
            }
            if (ctrl && keyCode == GLFW.GLFW_KEY_Y) {
                FormaCraftClientNetworking.sendPatchRedo();
                return true;
            }
            // 仅当指针在侧栏内才把按键交给面板；否则放行 WASD，玩家可绕预览走动。
            if (FormacraftUIState.isOpen && isMouseInsideUI()) {
                BasePanel panel = getPanel();
                if (panel != null) {
                    panel.keyPressed(keyCode, scanCode, modifiers);
                    return true;
                }
            }
            return false; // 其它键放行（WASD/Space/Shift 等）
        }

        if (!FormacraftUIState.isOpen) return false;

        // ESC：完全交给 UI 使用（不触发原版暂停菜单）。
        // 注意：这里不关闭 Formacraft（已有关闭按钮）。
        // 同时吞掉整个按键序列直到释放，避免按住 ESC 产生 repeat 导致原版仍打开菜单。
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            consumeEscapeUntilRelease = true;
            if (BuildConfirmPanel.INSTANCE.isVisible()) BuildConfirmPanel.INSTANCE.cancel();
            else if (getPanel() != null && getPanel().wantsKeyboardInput()) getPanel().keyPressed(keyCode, scanCode, modifiers);
            else if (ToolManager.getActiveTool() != null) ToolManager.getActiveTool().cancelDraft();
            return true;
        }

        boolean inside = isMouseInsideUI();
        BasePanel keyboardPanel = getPanel();

        // 工具快捷键仅在世界区域（鼠标不在 UI 内）生效
        if (!inside && !BuildConfirmPanel.INSTANCE.isVisible() && ToolManager.getActiveTool() != null) {
            var tool = ToolManager.getActiveTool();
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && tool.finishDraft()) return true;
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && tool.removeLastDraftPoint()) return true;
        }

        // Ctrl+Z / Ctrl+Y：仅鼠标在 UI 内且输入框有焦点时交给文本编辑；否则 Patch/工具撤销
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
        boolean historyKey = ctrl && (keyCode == GLFW.GLFW_KEY_Z || keyCode == GLFW.GLFW_KEY_Y);
        if (historyKey && inside && keyboardPanel != null && keyboardPanel.wantsKeyboardInput()) {
            keyboardPanel.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        var historyTool = ToolManager.getActiveTool();
        if (historyKey && !BuildConfirmPanel.INSTANCE.isVisible()
                && historyTool != null && historyTool.hasLocalHistory()) {
            if (keyCode == GLFW.GLFW_KEY_Y || shift) historyTool.redo();
            else historyTool.undo();
            return true;
        }
        if (ctrl && keyCode == GLFW.GLFW_KEY_Z) {
            if (shift) FormaCraftClientNetworking.sendPatchRedo();
            else FormaCraftClientNetworking.sendPatchUndo();
            return true;
        }
        if (ctrl && keyCode == GLFW.GLFW_KEY_Y) {
            FormaCraftClientNetworking.sendPatchRedo();
            return true;
        }

        // 交互规则：
        // - 鼠标在面板内：UI 接管键盘（但输入框仍需点击才获焦）
        // - 鼠标在面板外：键盘交给游戏，不因输入焦点而粘住

        // BuildConfirmPanel 是“模态弹窗”，即便鼠标暂时不在面板内也优先吃键盘
        if (BuildConfirmPanel.INSTANCE.isVisible()) {
            if (BuildConfirmPanel.INSTANCE.keyPressed(keyCode)) return true;
        }

        if (!inside) return false;

        if (keyboardPanel != null) {
            keyboardPanel.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return false;
    }

    /** 字符输入事件 */
    public static boolean onCharTyped(char chr, int modifiers) {
        if (isPreviewLocked()) {
            // 与按键一致：只在侧栏内吃字符，避免误吞；移动键本身不走 onChar。
            if (FormacraftUIState.isOpen && isMouseInsideUI()) {
                BasePanel panel = getPanel();
                if (panel != null) {
                    panel.charTyped(chr);
                    return true;
                }
            }
            return true; // 预览锁期间仍不把字符交给原版聊天
        }
        if (!FormacraftUIState.isOpen) return false;

        // 鼠标不在 UI 内：不吃字符，交还游戏
        if (!isMouseInsideUI()) return false;

        BasePanel panel = getPanel();
        if (panel != null) {
            panel.charTyped(chr);
            return true;
        }
        return false;
    }

    /** 鼠标拖拽事件 */
    public static boolean onMouseDragged(double x, double y, int button, double deltaX, double deltaY) {
        if(BuildConfirmPanel.INSTANCE.mouseDragged(x,y,button,deltaX,deltaY))return true;
        if (isPreviewLocked()) return true;
        if (!FormacraftUIState.isOpen) return false;

        BasePanel panel = getPanel();
        if (panel == null) return false;
        return panel.mouseDragged(x, y, button, deltaX, deltaY);
    }

    /** 鼠标释放事件 */
    public static boolean onMouseReleased(double x, double y, int button) {
        if (isPreviewLocked()) {
            if (BuildConfirmPanel.INSTANCE.isVisible()) {
                BuildConfirmPanel.INSTANCE.mouseReleased(x, y, button);
            }
            return true;
        }
        if (!FormacraftUIState.isOpen) return false;
        
        // 特殊处理：构件拾取面板的世界交互
        if (FormaCraftHudOverlay.activePanel == PanelType.COMPONENT_CAPTURE) {
            if (FormaCraftHudOverlay.COMPONENT_CAPTURE_PANEL != null) {
                FormaCraftHudOverlay.COMPONENT_CAPTURE_PANEL.handleWorldRelease(button);
            }
        }

        boolean handled = false;
        if (BuildConfirmPanel.INSTANCE.isVisible()) {
            handled = BuildConfirmPanel.INSTANCE.mouseReleased(x, y, button);
        }

        BasePanel panel = getPanel();
        if (panel != null) {
            handled |= panel.mouseReleased(x, y, button);
        }
        return handled;
    }

    public static double getMouseX() { return mouseX; }
    public static double getMouseY() { return mouseY; }
}
