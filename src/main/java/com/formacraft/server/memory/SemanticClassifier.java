package com.formacraft.server.memory;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

/**
 * 语义分类器：将方块修改分类为语义部位
 * 
 * 轻量实现：基于位置和方块类型进行简单推断
 */
public final class SemanticClassifier {
    private SemanticClassifier() {}
    
    /**
     * 根据位置和 Patch 信息分类语义部位
     * 
     * @param pos 世界坐标
     * @param patch Patch 信息
     * @return 语义部位
     */
    public static SemanticPart classify(BlockPos pos, BlockPatch patch) {
        if (pos == null || patch == null) {
            return SemanticPart.UNKNOWN;
        }
        int inferredBaseY = pos.getY() - patch.dy();
        return classify(pos, patch, inferredBaseY);
    }

    /**
     * D4-02: Classify using relative height (pos.y - baseY) rather than absolute world Y,
     * so surface buildings at y=64 are not misclassified as ROOF.
     */
    public static SemanticPart classify(BlockPos pos, BlockPatch patch, int baseY) {
        if (pos == null || patch == null) {
            return SemanticPart.UNKNOWN;
        }
        
        // 移除操作无法准确分类
        if (BlockPatch.REMOVE.equals(patch.action())) {
            return SemanticPart.UNKNOWN;
        }
        
        String targetBlock = patch.targetBlock();
        if (targetBlock == null || targetBlock.isEmpty()) {
            return SemanticPart.UNKNOWN;
        }
        
        String blockLower = targetBlock.toLowerCase();
        int relY = pos.getY() - baseY;

        // R6-02: Functional/material semantics take precedence over relative-height heuristics,
        // so ground-floor doors/windows are never misclassified as FOUNDATION and upper-story
        // walls are not misclassified as ROOF.
        if (blockLower.contains("door") || blockLower.contains("gate")) {
            return SemanticPart.DOOR;
        }

        if (blockLower.contains("glass") || blockLower.contains("pane")) {
            return SemanticPart.WINDOW;
        }

        // 装饰性方块（花、旗帜、灯笼等）
        if (blockLower.contains("flower") || blockLower.contains("banner") ||
            blockLower.contains("lantern") || blockLower.contains("torch") ||
            blockLower.contains("candle")) {
            return SemanticPart.DECORATION;
        }

        if (blockLower.contains("path") || blockLower.contains("road") ||
            blockLower.contains("planks") && (blockLower.contains("path") || blockLower.contains("slab"))) {
            return SemanticPart.PATH;
        }

        if (blockLower.contains("stairs") || blockLower.contains("slab")) {
            return relY >= 4 ? SemanticPart.ROOF : SemanticPart.PATH;
        }

        // Height fallback only for generic structural blocks
        if (relY <= 0) {
            return SemanticPart.FOUNDATION;
        }

        // 默认归类为墙体
        return SemanticPart.WALL;
    }
}

