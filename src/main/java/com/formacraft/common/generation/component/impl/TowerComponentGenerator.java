package com.formacraft.common.generation.component.impl;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.generation.component.util.ComponentMaterialResolver;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.semantic.SemanticPart;

import java.util.ArrayList;
import java.util.List;

/**
 * TowerComponentGenerator（构件层塔楼生成器 v2）
 *
 * 圆形塔楼生成器（显式材质 → DynamicPalette / 风格色板）
 */
public class TowerComponentGenerator implements ComponentGenerator {

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        List<BlockPatch> out = new ArrayList<>();

        Component c = semantic.source();
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = c.relativePosition();

        // Fit inside the declared AABB: diameter = 2*r+1 <= min(width,depth).
        int footprint = Math.max(1, Math.min(d.width(), d.depth()));
        int radius = Math.max(1, (footprint - 1) / 2);
        int height = Math.max(1, d.height());
        if (com.formacraft.common.generation.component.util.ComponentFootprintUtil.isCornerAnchor(c.params())) {
            rp = new Vec3i(rp.x() + radius, rp.y(), rp.z() + radius);
        }

        boolean hasWindows = hasFeature(c, "windows", "window");
        boolean hasStairs = hasFeature(c, "stairs", "stair", "spiral_stairs");
        boolean hasInterior = hasFeature(c, "interior", "rooms", "floors")
                || (c.params() != null && Boolean.TRUE.equals(c.params().get("hollow")));
        int floors = ComponentParamParsers.intParam(c.params(), 1, "floor_count", "floorCount");
        int floorHeight = ComponentParamParsers.intParam(c.params(),
                Math.max(3, height / Math.max(1, floors)), "floor_height", "floorHeight");
        boolean storeyed = floors > 1 && (c.params() == null || !Boolean.FALSE.equals(c.params().get("hollow")));
        hasInterior |= storeyed;
        int wallThickness = ComponentParamParsers.intParam(c.params(), 2, "wall_thickness", "wallThickness");
        boolean hasBattlements = hasFeature(c, "battlements", "battlement", "crenelation");
        boolean hasRoof = hasFeature(c, "roof", "spire", "dome");

        String roofTypeParam = c.params() == null ? null
                : ComponentParamParsers.stringParam(c.params(), null, "roof_type", "roofType");
        String roofTypeLower = roofTypeParam == null ? "" : roofTypeParam.trim().toLowerCase(java.util.Locale.ROOT);
        boolean hasExplicitSpireParams = c.params() != null
                && (c.params().containsKey("roof_height") || c.params().containsKey("roofHeight")
                || c.params().containsKey("roof_material"));
        boolean wantsSpireRoof = hasExplicitSpireParams
                && ("pyramid".equals(roofTypeLower) || "cone".equals(roofTypeLower)
                || "spire".equals(roofTypeLower) || "pointed_dome".equals(roofTypeLower));
        String shapeParam = c.params() == null ? null
                : ComponentParamParsers.stringParam(c.params(), null, "shape", "footprint_shape", "footprintShape");
        String shapeLower = shapeParam == null ? "" : shapeParam.trim().toLowerCase(java.util.Locale.ROOT);
        boolean squareShaft = "square".equals(shapeLower) || "rectangle".equals(shapeLower) || "rect".equals(shapeLower)
                || (wantsSpireRoof && "pyramid".equals(roofTypeLower));
        int spireHeight = 0;
        if (wantsSpireRoof && height >= 6) {
            int reqRoofH = ComponentParamParsers.intParam(c.params(), Math.max(4, height / 3), "roof_height", "roofHeight");
            spireHeight = Math.max(3, Math.min(reqRoofH, height - 3));
        }
        int shaftHeight = height - spireHeight;

        String floorFallback = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.FLOOR, "minecraft:stone_bricks", "floor_block", "floorBlock");
        String wallFallback = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.WALL, "minecraft:stone_bricks", "wall_block", "wallBlock", "wall_material");
        String windowBlock = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.WINDOW, "minecraft:glass", "glass_block", "window_block");
        String stairBlockBase = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.STAIR_STEP, "minecraft:stone_brick_stairs", "stair_block", "stairs_block");
        String roofBlock = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.ROOF_SURFACE, "minecraft:stone_bricks", "roof_block", "roofBlock", "roof_material");
        if (roofBlock.equals("minecraft:stone_bricks")) {
            roofBlock = ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.ROOF, "minecraft:stone_bricks", "roof_block", "roofBlock", "roof_material");
        }
        String battlementBlock = ComponentMaterialResolver.resolve(
                semantic, SemanticPart.BATTLEMENT, wallFallback, "wall_block", "accent_block");
        if (battlementBlock.equals(wallFallback)) {
            battlementBlock = ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.WALL_ACCENT, wallFallback, "wall_block", "accent_block");
        }

        if (squareShaft) {
            // Square stone tower shaft + tapered pyramidal/conical spire when authored.
            int w = Math.max(2, d.width());
            int dep = Math.max(2, d.depth());
            Vec3i corner = com.formacraft.common.generation.component.util.ComponentFootprintUtil.isCornerAnchor(c.params())
                    ? c.relativePosition()
                    : new Vec3i(c.relativePosition().x() - w / 2, c.relativePosition().y(), c.relativePosition().z() - dep / 2);
            int wt = Math.max(1, Math.min(wallThickness, Math.min(w, dep) / 2));
            for (int y = 0; y < shaftHeight; y++) {
                for (int x = 0; x < w; x++) {
                    for (int z = 0; z < dep; z++) {
                        boolean onShell = x < wt || x >= w - wt || z < wt || z >= dep - wt;
                        if (hasInterior && y > 0 && (spireHeight == 0 || y < shaftHeight - 1) && !onShell) {
                            if (storeyed && floorHeight > 0 && y % floorHeight == 0 && y / floorHeight < floors) {
                                out.add(new BlockPatch(BlockPatch.PLACE, corner.x() + x, corner.y() + y, corner.z() + z, floorFallback));
                            }
                            continue;
                        }
                        if (hasBattlements && y == shaftHeight - 1 && (x == 0 || x == w - 1 || z == 0 || z == dep - 1) && ((x + z) % 2 == 0)) {
                            out.add(new BlockPatch(BlockPatch.PLACE, corner.x() + x, corner.y() + y, corner.z() + z, battlementBlock));
                            continue;
                        }
                        out.add(new BlockPatch(BlockPatch.PLACE, corner.x() + x, corner.y() + y, corner.z() + z, wallFallback));
                    }
                }
            }
            if (spireHeight > 0) {
                double cx = (w - 1) / 2.0;
                double cz = (dep - 1) / 2.0;
                double maxRx = w / 2.0;
                double maxRz = dep / 2.0;
                for (int sy = 0; sy < spireHeight; sy++) {
                    double frac = spireHeight <= 1 ? 0.0 : 1.0 - (double) sy / (spireHeight - 1);
                    double rx = Math.max(0.5, maxRx * frac);
                    double rz = Math.max(0.5, maxRz * frac);
                    int wy = corner.y() + shaftHeight + sy;
                    for (int x = 0; x < w; x++) {
                        for (int z = 0; z < dep; z++) {
                            double dx = Math.abs(x - cx);
                            double dz = Math.abs(z - cz);
                            boolean inside = "cone".equals(roofTypeLower)
                                    ? (dx * dx) / (rx * rx) + (dz * dz) / (rz * rz) <= 1.05
                                    : dx <= rx + 0.01 && dz <= rz + 0.01;
                            if (!inside) continue;
                            out.add(new BlockPatch(BlockPatch.PLACE, corner.x() + x, wy, corner.z() + z, roofBlock));
                        }
                    }
                }
            }
            return out;
        }

        for (int y = 0; y < shaftHeight; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    int distSq = x * x + z * z;
                    if (distSq > radius * radius) continue;

                    if (hasWindows && isWindowPosition(x, z, radius, y, shaftHeight)) {
                        out.add(place(rp, x, y, z, windowBlock));
                        continue;
                    }

                    if (hasStairs && isSpiralStairCell(x, z, y, radius, wallThickness) && y < shaftHeight - 1) {
                        out.add(place(rp, x, y, z, withFacing(stairBlockBase, spiralFacing(y))));
                        continue;
                    }

                    // Roof / battlements before interior skip so hollow towers still get a sealed top.
                    if (hasBattlements && isBattlementPosition(x, z, radius, y, shaftHeight)) {
                        out.add(place(rp, x, y, z, battlementBlock));
                        continue;
                    }

                    if (hasRoof && spireHeight == 0 && y >= shaftHeight - 1) {
                        out.add(place(rp, x, y, z, roofBlock));
                        continue;
                    }

                    if (hasInterior && y > 0 && isInteriorSpace(x, z, radius, Math.max(1, wallThickness))) {
                        if (storeyed && floorHeight > 0 && y % floorHeight == 0 && y / floorHeight < floors
                                && !(hasStairs && needsSpiralHeadroom(x, z, y, radius, wallThickness))) {
                            out.add(place(rp, x, y, z, floorFallback));
                        }
                        continue;
                    }

                    SemanticPart part = determinePart(y, shaftHeight, radius, x, z);
                    String block = part == SemanticPart.WALL_BASE
                            ? ComponentMaterialResolver.resolve(semantic, part, floorFallback, "floor_block", "wall_block")
                            : ComponentMaterialResolver.resolve(semantic, part, wallFallback, "wall_block");
                    out.add(place(rp, x, y, z, block));
                }
            }
        }

        if (spireHeight > 0) {
            for (int sy = 0; sy < spireHeight; sy++) {
                double frac = spireHeight <= 1 ? 0.0 : 1.0 - (double) sy / (spireHeight - 1);
                double r = Math.max(0.5, (radius + 0.3) * frac);
                int rInt = (int) Math.ceil(r);
                for (int x = -rInt; x <= rInt; x++) {
                    for (int z = -rInt; z <= rInt; z++) {
                        if (x * x + z * z <= r * r + 0.15) {
                            out.add(place(rp, x, shaftHeight + sy, z, roofBlock));
                        }
                    }
                }
            }
        }

        return out;
    }

    private static BlockPatch place(Vec3i rp, int x, int y, int z, String block) {
        return new BlockPatch(BlockPatch.PLACE, rp.x() + x, rp.y() + y, rp.z() + z, block);
    }

    /** One continuous spiral tread per Y on the inner ring, with a floor hole. */
    private boolean isSpiralStairCell(int x, int z, int y, int radius, int wall) {
        int ring = Math.max(1, radius - Math.max(1, wall));
        int step = Math.floorMod(y, 8);
        double ang = step * Math.PI / 4.0;
        int sx = (int) Math.round(Math.cos(ang) * ring);
        int sz = (int) Math.round(Math.sin(ang) * ring);
        return x == sx && z == sz;
    }

    /**
     * Floor slabs leave headroom above the current tread and the two steps below
     * (player standing on y-1 / y-2 must clear the deck at y).
     */
    private boolean needsSpiralHeadroom(int x, int z, int floorY, int radius, int wall) {
        for (int stairY = floorY; stairY >= floorY - 2; stairY--) {
            if (stairY < 0) break;
            if (isSpiralStairCell(x, z, stairY, radius, wall)) return true;
        }
        return false;
    }

    private static String spiralFacing(int y) {
        // Face toward the next tread: step0 (+X) → step1 (+X,+Z) travels +Z (south).
        return switch (Math.floorMod(y, 8)) {
            case 0, 1 -> "south";
            case 2, 3 -> "west";
            case 4, 5 -> "north";
            default -> "east";
        };
    }

    private static String withFacing(String blockId, String facing) {
        String base = blockId == null || blockId.isBlank() ? "minecraft:stone_brick_stairs" : blockId;
        int bracket = base.indexOf('[');
        if (bracket >= 0) base = base.substring(0, bracket);
        // Palette may resolve STAIR_STEP to a solid block — spiral treads must be stairs.
        if (!base.contains("stairs")) {
            base = "minecraft:stone_brick_stairs";
        }
        return base + "[facing=" + facing + "]";
    }

    private boolean isWindowPosition(int x, int z, int radius, int y, int height) {
        int distSq = x * x + z * z;
        boolean isNearEdge = (distSq >= (radius - 1) * (radius - 1));
        boolean isMiddleHeight = (y > 1 && y < height - 2);
        double angle = Math.atan2(z, x);
        int angleStep = (int) (angle / (Math.PI / 4));
        boolean isWindowAngle = (angleStep % 2 == 0);
        return isNearEdge && isMiddleHeight && isWindowAngle;
    }

    private boolean isInteriorSpace(int x, int z, int radius, int wall) {
        return (x - wall) * (x - wall) + z * z <= radius * radius
                && (x + wall) * (x + wall) + z * z <= radius * radius
                && x * x + (z - wall) * (z - wall) <= radius * radius
                && x * x + (z + wall) * (z + wall) <= radius * radius;
    }

    private boolean isBattlementPosition(int x, int z, int radius, int y, int height) {
        int distSq = x * x + z * z;
        boolean isTop = (y >= height - 2);
        boolean isEdge = (distSq >= (radius - 1) * (radius - 1));
        double angle = Math.atan2(z, x);
        int angleStep = (int) (angle / (Math.PI / 4));
        boolean isBattlementSpacing = (angleStep % 2 == 0);
        return isTop && isEdge && isBattlementSpacing;
    }

    private boolean hasFeature(Component c, String... keywords) {
        if (c.features() == null) return false;
        for (String feature : c.features()) {
            if (feature == null) continue;
            String lower = feature.toLowerCase();
            for (String keyword : keywords) {
                if (lower.contains(keyword.toLowerCase())) {
                    return true;
                }
            }
        }
        return false;
    }

    private SemanticPart determinePart(int y, int height, int radius, int x, int z) {
        if (y == 0) {
            return SemanticPart.WALL_BASE;
        }
        if (y >= height - 2) {
            return SemanticPart.WALL_ACCENT;
        }
        int distSq = x * x + z * z;
        if (distSq >= (radius - 1) * (radius - 1)) {
            return SemanticPart.WALL_ACCENT;
        }
        return SemanticPart.WALL;
    }
}
