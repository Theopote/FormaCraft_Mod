package com.formacraft.common.generation.component.impl;

import com.formacraft.FormacraftMod;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.ComponentMaterialResolver;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.palette.component.Palette;
import com.formacraft.common.palette.component.PaletteLibrary;
import com.formacraft.common.palette.dynamic.DynamicPaletteResolver;
import com.formacraft.common.semantic.SemanticPart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * EntranceGenerator（入口生成器）
 * <p>
 * 生成门廊/入口结构：默认仅挖门洞并放置门框/楣/棚，保留主体墙体。
 */
public class EntranceGenerator implements ComponentGenerator {

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        if (com.formacraft.common.style.ExplicitDesignPolicy.entranceDisabled(semantic.source())) return List.of();
        List<BlockPatch> out = new ArrayList<>();

        Component c = semantic.source();
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveLegacyCornerOrigin(c);

        int width = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        int height = Math.max(1, d.height());
        Map<String, Object> params = c.params();
        com.formacraft.common.llm.dto.GlobalConstraints.Facing facing =
                (semantic.slot() != null && semantic.slot().facing() != null)
                        ? semantic.slot().facing()
                        : com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH;
        facing = ComponentParamParsers.facingParam(params, facing, "facing");

        String styleProfile = getStyleProfile(semantic);
        Palette palette = PaletteLibrary.forStyle(styleProfile);

        // A separate canopy owns its top plane only. The entrance owns the opening below it.
        if ("ENTRANCE_CANOPY".equalsIgnoreCase(c.componentType())) {
            String surface = ComponentMaterialResolver.resolve(semantic, SemanticPart.ROOF_SURFACE,
                    "minecraft:spruce_planks", "canopy_block", "canopyBlock", "roof_block", "material");
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    out.add(new BlockPatch(BlockPatch.PLACE, rp.x()+x, rp.y()+height-1, rp.z()+z, surface));
                }
            }
            return out;
        }

        boolean hasOverhang = hasFeature(c, "overhang", "canopy", "awning");
        boolean hasDecorativeLintel = hasFeature(c, "decorative_lintel", "lintel", "carving", "ornament", "decorative");
        String entranceTypeParam = params == null ? null
                : ComponentParamParsers.stringParam(params, null, "entrance_type", "entranceType");
        String entranceTypeLower = entranceTypeParam == null ? "" : entranceTypeParam.trim().toLowerCase(java.util.Locale.ROOT);
        boolean hasArch = hasFeature(c, "arched", "arch", "archway", "pointed_arch", "gothic_arch")
                || entranceTypeLower.contains("arch");
        boolean replaceWallRegion = getParamBoolean(params, "replace_wall_region", "replaceWallRegion");

        boolean explicitDoorWidth = params != null
                && (params.containsKey("door_width") || params.containsKey("doorWidth"));
        int requestedDoorWidth = ComponentParamParsers.intParam(params, Math.max(2, width - 2), "door_width", "doorWidth");
        int doorHeight = ComponentParamParsers.intParam(params, Math.max(2, height - 1), "door_height", "doorHeight");
        // Thin shell openings encode the wall normal in dimensions (1×N or N×1). Prefer that over
        // slot/global facing so a south-wall service opening is not measured along depth=1.
        int openingSpan;
        if (width == 1 && depth > 1) {
            openingSpan = depth;
            if (facing != com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                    && facing != com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST) {
                facing = com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST;
            }
        } else if (depth == 1 && width > 1) {
            openingSpan = width;
            if (facing != com.formacraft.common.llm.dto.GlobalConstraints.Facing.NORTH
                    && facing != com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH) {
                facing = com.formacraft.common.llm.dto.GlobalConstraints.Facing.SOUTH;
            }
        } else {
            openingSpan = facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                    || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST ? depth : width;
        }

        int doorWidth;
        if (openingSpan < 2) {
            throw new IllegalArgumentException(
                    "E_ENTRANCE_DOOR_WIDTH: openingSpan=" + openingSpan + " too narrow for entrance");
        }
        // Thin 1×N / N×1 strips are the aperture itself — jambs live on the host wall, not
        // inside the strip. A 2-wide terrace door with door_width=2 must open both cells.
        boolean thinShellOpening = (width == 1 && depth > 1) || (depth == 1 && width > 1);
        boolean platformDoor = params != null && (
                params.get("platform_connection") != null
                        || params.get("platformConnection") != null
                        || Boolean.TRUE.equals(params.get("platform_door"))
                        || Boolean.TRUE.equals(params.get("platformDoor")));
        int maxDoor = thinShellOpening ? openingSpan : Math.max(1, openingSpan - 1);
        // Platform / terrace thin shells: the strip IS the door. Authored door_width may have been
        // under-clamped (door_width=1 on a 2-wide aperture) — still open the full span.
        if (thinShellOpening && platformDoor && openingSpan <= 3) {
            doorWidth = openingSpan;
        } else if (explicitDoorWidth) {
            // Soft-clamp oversize: keep the entrance rather than aborting the whole building.
            if (requestedDoorWidth > maxDoor) {
                FormacraftMod.LOGGER.warn(
                        "EntranceGenerator: soft-clamp door_width={} → {} (openingSpan={})",
                        requestedDoorWidth, maxDoor, openingSpan);
            }
            doorWidth = Math.max(1, Math.min(requestedDoorWidth, maxDoor));
            if (hasArch && doorWidth < 2) {
                int clamped = Math.min(Math.max(2, doorWidth), maxDoor);
                if (clamped < 2) {
                    hasArch = false;
                    doorWidth = Math.max(1, Math.min(doorWidth, maxDoor));
                } else {
                    doorWidth = clamped;
                }
            }
        } else {
            // Default: center the door; pick 1/2/3 so the bay is symmetric on the facade span.
            // Small thin-shell strips (span≤3) are the door bay — open the full aperture.
            int auto = thinShellOpening && openingSpan <= 3
                    ? openingSpan
                    : symmetricDoorWidth(openingSpan);
            if (hasArch) auto = Math.max(3, auto % 2 == 0 ? auto + 1 : auto);
            if (auto > maxDoor) {
                if (hasArch && maxDoor >= 2) {
                    hasArch = maxDoor >= 3;
                    doorWidth = maxDoor;
                } else if (hasArch) {
                    hasArch = false;
                    doorWidth = Math.max(1, maxDoor);
                } else {
                    throw new IllegalArgumentException(
                            "E_ENTRANCE_DOOR_WIDTH: openingSpan=" + openingSpan + " too narrow for entrance");
                }
            } else {
                doorWidth = Math.max(1, Math.min(auto, maxDoor));
            }
        }
        doorHeight = Math.max(2, Math.min(doorHeight, height));
        int canopyDepth = ComponentParamParsers.intParam(params, 0, "canopy_depth", "canopyDepth");
        if (canopyDepth > 0) {
            hasOverhang = true;
        }
        int normalSpan = switch (facing) {
            case EAST, WEST -> width;
            case NORTH, SOUTH -> depth;
        };
        int wallThickness = Math.max(1, ComponentParamParsers.intParam(params, 1, "wall_thickness", "wallThickness"));
        String canopyBlock = canopyDepth > 0 ? ComponentMaterialResolver.resolve(semantic,
                SemanticPart.ROOF_SURFACE, "minecraft:spruce_planks", "canopy_block", "canopyBlock", "roof_block") : null;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    if (isDoorOpening(x, z, y, width, depth, doorWidth, doorHeight, facing, hasArch)) {
                        out.add(new BlockPatch(
                                BlockPatch.REMOVE,
                                rp.x() + x,
                                rp.y() + y,
                                rp.z() + z,
                                "minecraft:air"
                        ));
                        continue;
                    }

                    boolean projection = isCanopyEdge(x, z, width, depth, facing, canopyDepth);
                    // Aligned envelopes include the exterior projection in addition to wall thickness.
                    // Keep the jambs and wall replacement within the actual wall.
                    if (projection && normalSpan - canopyDepth >= wallThickness && y < height - 1) continue;
                    boolean canopy = projection && y == height - 1;
                    boolean frame = isDoorFrame(x, z, y, width, depth, doorWidth, doorHeight, facing);
                    boolean lintelDecor = hasDecorativeLintel && y >= height - 1
                            && isAlongDoorBay(x, z, width, depth, doorWidth, facing);

                    if (!frame && !lintelDecor && !canopy && !replaceWallRegion) {
                        continue; // Preserve host wall material.
                    }

                    SemanticPart part;
                    if (lintelDecor) {
                        part = SemanticPart.DECOR;
                    } else if (canopy || (hasOverhang && y >= height - 1 && frame)) {
                        part = SemanticPart.ROOF_SURFACE;
                    } else {
                        part = SemanticPart.WALL_ACCENT;
                    }
                    String block = canopy ? canopyBlock : getBlockForPart(part, semantic, palette);

                    out.add(new BlockPatch(
                            BlockPatch.PLACE,
                            rp.x() + x,
                            rp.y() + y,
                            rp.z() + z,
                            block
                    ));
                }
            }
        }

        return out;
    }

    private String getStyleProfile(SemanticComponent semantic) {
        if (semantic != null && semantic.styleProfile() != null && !semantic.styleProfile().isBlank()) {
            String profile = semantic.styleProfile().trim();
            String upper = profile.toUpperCase();
            if (upper.contains("GOTHIC")) {
                return "MEDIEVAL_CLASSIC";
            }
            if (upper.contains("CHINESE_ROYAL") || upper.contains("CHINESE_IMPERIAL") || upper.contains("CHINESE_PALACE")
                    || (upper.contains("CHINESE") && (upper.contains("ROYAL") || upper.contains("IMPERIAL") || upper.contains("PALACE")))) {
                return "CHINESE_ROYAL";
            }
            if (upper.contains("CHINESE") || upper.contains("HUI")) {
                return "HUI_STYLE_VILLA";
            }
            return profile;
        }

        Component c = semantic != null ? semantic.source() : null;
        if (c != null && c.features() != null) {
            for (String feature : c.features()) {
                if (feature == null) continue;
                String lower = feature.toLowerCase();
            if (lower.startsWith("component_request:") || lower.startsWith("group_request:")) continue;
                if (lower.contains("gothic") || lower.contains("pointed") || lower.contains("flying")) {
                    return "MEDIEVAL_CLASSIC";
                }
                if (lower.contains("imperial") || lower.contains("royal") || lower.contains("palace")) {
                    return "CHINESE_ROYAL";
                }
                if (lower.contains("chinese") || lower.contains("中式")) {
                    return "HUI_STYLE_VILLA";
                }
            }
        }

        return "MEDIEVAL_CLASSIC";
    }

    private String getBlockForPart(SemanticPart part, SemanticComponent semantic, Palette palette) {
        if (semantic.styleAttributes() != null) {
            String block = DynamicPaletteResolver.resolve(part, semantic.styleAttributes());
            if (block != null && !block.isEmpty()) {
                return block;
            }
        }

        Component c = semantic.source();
        if (c != null && c.features() != null) {
            String block = extractBlockFromFeatures(part, c.features());
            if (block != null && !block.isEmpty()) {
                return block;
            }
        }

        if (palette != null) {
            String block = palette.pick(part);
            if (block != null && !block.isEmpty()) {
                return block;
            }
        }

        return getDefaultBlock(part);
    }

    private String extractBlockFromFeatures(SemanticPart part, List<String> features) {
        if (features == null || features.isEmpty()) {
            return null;
        }

        for (String feature : features) {
            if (feature == null || feature.isBlank()) {
                continue;
            }

            String lower = feature.toLowerCase().trim();

            if (lower.contains("white_concrete") || lower.contains("white concrete")) {
                if (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE || part == SemanticPart.WALL_ACCENT) {
                    return "minecraft:white_concrete";
                }
            }
            if (lower.contains("gray_concrete") || lower.contains("grey_concrete") || lower.contains("gray concrete")) {
                if (part == SemanticPart.WALL || part == SemanticPart.WALL_BASE || part == SemanticPart.WALL_ACCENT) {
                    return "minecraft:gray_concrete";
                }
            }
            if (lower.contains("metal") || lower.contains("steel") || lower.contains("iron")) {
                if (part == SemanticPart.DECOR || part == SemanticPart.WALL_ACCENT) {
                    return "minecraft:iron_block";
                }
            }
        }

        return null;
    }

    private String getDefaultBlock(SemanticPart part) {
        return switch (part) {
            case WALL, WALL_BASE, WALL_ACCENT -> "minecraft:stone_bricks";
            case ROOF_SURFACE -> "minecraft:spruce_planks";
            case DECOR -> "minecraft:stone_brick_slab";
            default -> "minecraft:stone";
        };
    }

    /**
     * Pick door leaf width 1/2/3 so a centered bay stays symmetric on {@code openingSpan}.
     * Odd spans prefer odd widths; even spans prefer even widths.
     */
    public static int symmetricDoorWidth(int openingSpan) {
        if (openingSpan < 2) return 1;
        int door;
        if (openingSpan <= 3) door = 1;
        else if (openingSpan <= 5) door = Math.min(2, openingSpan - 1);
        else door = Math.min(3, openingSpan - 1);
        if ((openingSpan % 2 == 1) && (door % 2 == 0)) {
            door = door <= 2 ? 1 : door - 1;
        } else if ((openingSpan % 2 == 0) && (door % 2 == 1) && door > 1) {
            door = door - 1;
        }
        return Math.max(1, Math.min(door, openingSpan - 1));
    }

    private boolean hasFeature(Component c, String... keywords) {
        if (c.features() == null) return false;
        for (String feature : c.features()) {
            if (feature == null) continue;
            String lower = feature.toLowerCase();
            if (lower.startsWith("component_request:") || lower.startsWith("group_request:")) continue;
            for (String keyword : keywords) {
                if (lower.contains(keyword.toLowerCase())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isDoorOpening(int x, int z, int y, int width, int depth, int doorWidth, int doorHeight,
                                  com.formacraft.common.llm.dto.GlobalConstraints.Facing facing, boolean arch) {
        if (y >= doorHeight) {
            return false;
        }
        int axis = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? z : x;
        int axisMax = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? depth : width;
        int center = axisMax / 2;
        int half = doorWidth / 2;
        boolean inWidth = axis >= center - half && axis <= center + (doorWidth - 1 - half);

        if (!inWidth) {
            return false;
        }

        if (!arch) {
            return true;
        }

        int archTop = doorHeight - 1;
        if (y < archTop) {
            return true;
        }
        int dist = Math.abs(axis - center);
        return dist <= half - 1;
    }

    /** Jambs beside the opening and the lintel course directly above it. */
    private boolean isDoorFrame(int x, int z, int y, int width, int depth, int doorWidth, int doorHeight,
                                com.formacraft.common.llm.dto.GlobalConstraints.Facing facing) {
        int axis = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? z : x;
        int axisMax = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? depth : width;
        int center = axisMax / 2;
        int half = doorWidth / 2;
        int doorMin = center - half;
        int doorMax = center + (doorWidth - 1 - half);
        if (y == doorHeight && axis >= doorMin - 1 && axis <= doorMax + 1) {
            return true;
        }
        if (y < doorHeight && (axis == doorMin - 1 || axis == doorMax + 1)) {
            return true;
        }
        return false;
    }

    private boolean isAlongDoorBay(int x, int z, int width, int depth, int doorWidth,
                                   com.formacraft.common.llm.dto.GlobalConstraints.Facing facing) {
        int axis = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? z : x;
        int axisMax = (facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.EAST
                || facing == com.formacraft.common.llm.dto.GlobalConstraints.Facing.WEST)
                ? depth : width;
        int center = axisMax / 2;
        int half = doorWidth / 2;
        int doorMin = center - half;
        int doorMax = center + (doorWidth - 1 - half);
        return axis >= doorMin - 1 && axis <= doorMax + 1;
    }

    private boolean isCanopyEdge(int x, int z, int width, int depth,
                                 com.formacraft.common.llm.dto.GlobalConstraints.Facing facing, int canopyDepth) {
        if (canopyDepth <= 0) {
            return false;
        }
        return switch (facing) {
            case NORTH -> z < Math.min(canopyDepth, depth);
            case WEST -> x < Math.min(canopyDepth, width);
            case EAST -> x >= width - Math.min(canopyDepth, width);
            case SOUTH -> z >= depth - Math.min(canopyDepth, depth);
        };
    }

    private static boolean getParamBoolean(Map<String, Object> params, String... keys) {
        if (params == null || keys == null) return false;
        for (String key : keys) {
            if (key == null) continue;
            Object v = params.get(key);
            if (v == null) continue;
            if (v instanceof Boolean b) return b;
            return "true".equalsIgnoreCase(String.valueOf(v).trim());
        }
        return false;
    }
}
