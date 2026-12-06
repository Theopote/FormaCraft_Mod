package com.formacraft.common.component.transform;

import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.Direction;

import java.util.*;

/**
 * Unified horizontal rotation, X-mirror, anchor alignment, and native Minecraft {@link BlockState}
 * transform shared by {@code AssetLibrary} and {@code RoofTopologyComponentExecutor}
 * (Phase 02.4.3-C.4.1, Task 6).
 *
 * <p>Uses proper right-handed horizontal rotations (determinant {@code +1}, zero accidental reflection):
 * <ul>
 *   <li>{@code NORTH} ({@link BlockRotation#NONE}): {@code (dx, dy, dz)}</li>
 *   <li>{@code EAST} ({@link BlockRotation#CLOCKWISE_90}): {@code (-dz, dy, dx)}</li>
 *   <li>{@code SOUTH} ({@link BlockRotation#CLOCKWISE_180}): {@code (-dx, dy, -dz)}</li>
 *   <li>{@code WEST} ({@link BlockRotation#COUNTERCLOCKWISE_90}): {@code (dz, dy, -dx)}</li>
 * </ul>
 * And {@code mirrorX} applies {@link BlockMirror#FRONT_BACK} ({@code dx -> -dx}) BEFORE rotation,
 * so {@code 4 × 90° == identity} and {@code 2 × mirrorX == identity} on both coordinates and
 * native Minecraft block properties ({@code facing}, {@code axis}, stairs {@code shape}/{@code half},
 * slab {@code type}, door {@code hinge}, walls/fences/panes, etc.).
 *
 * <p>Classification: GEOMETRY.
 */
public final class AssetBlockTransform {
    private AssetBlockTransform() {}

    public static BlockRotation rotationForFacing(Direction facing) {
        if (facing == null) return BlockRotation.NONE;
        return switch (facing) {
            case EAST -> BlockRotation.CLOCKWISE_90;
            case SOUTH -> BlockRotation.CLOCKWISE_180;
            case WEST -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
    }

    /**
     * Proper right-handed horizontal rotation of a local offset around Y matching
     * {@link #rotationForFacing(Direction)}.
     */
    public static int[] rotateHorizontal(int dx, int dy, int dz, Direction facing) {
        return switch (rotationForFacing(facing)) {
            case CLOCKWISE_90 -> new int[]{-dz, dy, dx};
            case CLOCKWISE_180 -> new int[]{-dx, dy, -dz};
            case COUNTERCLOCKWISE_90 -> new int[]{dz, dy, -dx};
            case NONE -> new int[]{dx, dy, dz};
        };
    }

    /** Applies optional X-mirror ({@code dx -> -dx}) followed by proper horizontal rotation. */
    public static int[] transformOffset(int dx, int dy, int dz, Direction facing, boolean mirrorX) {
        int mx = mirrorX ? -dx : dx;
        return rotateHorizontal(mx, dy, dz, facing);
    }

    /** Unified anchor-offset resolution shared by {@code AssetLibrary} and {@code RoofTopologyComponentExecutor}. */
    public static int[] computeAnchorOffset(String anchor, int[] size) {
        int w = (size != null && size.length >= 1) ? size[0] : 1;
        int h = (size != null && size.length >= 2) ? size[1] : 1;
        int d = (size != null && size.length >= 3) ? size[2] : 1;
        if (anchor == null) return new int[]{w / 2, 0, d / 2};
        return switch (anchor.trim().toUpperCase(Locale.ROOT)) {
            case "TOP_CENTER" -> new int[]{w / 2, Math.max(0, h - 1), d / 2};
            case "CENTER" -> new int[]{w / 2, h / 2, d / 2};
            case "ORIGIN", "BOTTOM_LEFT" -> new int[]{0, 0, 0};
            case "TOP_LEFT" -> new int[]{0, Math.max(0, h - 1), 0};
            default -> new int[]{w / 2, 0, d / 2}; // BOTTOM_CENTER
        };
    }

    /**
     * Applies raw asset property map onto a live {@link BlockState}, then transforms it with native
     * Minecraft {@link BlockState#mirror(BlockMirror)} and {@link BlockState#rotate(BlockRotation)}.
     */
    public static BlockState applyAndTransformState(
            BlockState baseState,
            Map<String, Object> properties,
            Direction facing,
            boolean mirrorX
    ) {
        if (baseState == null) return null;
        BlockState current = baseState;
        if (properties != null && !properties.isEmpty()) {
            for (var e : properties.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                current = applyProperty(current, e.getKey().trim(), String.valueOf(e.getValue()).trim());
            }
        }
        if (mirrorX) {
            current = current.mirror(BlockMirror.FRONT_BACK);
            // Vanilla StairsBlock.mirror(FRONT_BACK) only swaps shape for Axis.X facings;
            // geometrically reflecting dx -> -dx also flips left/right on NORTH/SOUTH stairs.
            if (current.getBlock() instanceof net.minecraft.block.StairsBlock
                    && current.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)
                    && current.contains(net.minecraft.state.property.Properties.STAIR_SHAPE)
                    && current.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING).getAxis() == Direction.Axis.Z) {
                var shape = current.get(net.minecraft.state.property.Properties.STAIR_SHAPE);
                var flipped = switch (shape) {
                    case INNER_LEFT -> net.minecraft.block.enums.StairShape.INNER_RIGHT;
                    case INNER_RIGHT -> net.minecraft.block.enums.StairShape.INNER_LEFT;
                    case OUTER_LEFT -> net.minecraft.block.enums.StairShape.OUTER_RIGHT;
                    case OUTER_RIGHT -> net.minecraft.block.enums.StairShape.OUTER_LEFT;
                    default -> shape;
                };
                if (flipped != shape) {
                    current = current.with(net.minecraft.state.property.Properties.STAIR_SHAPE, flipped);
                }
            }
        }
        BlockRotation rot = rotationForFacing(facing);
        if (rot != BlockRotation.NONE) {
            current = current.rotate(rot);
        }
        return current;
    }

    /**
     * World-independent string-level BlockState transform (defaults to asset-local state transform:
     * embedded {@code [...]} properties transform cleanly with {@code mirrorX} and {@code facing}).
     */
    public static String applyAndTransformStateString(
            String baseBlock,
            Map<String, Object> properties,
            Direction facing,
            boolean mirrorX
    ) {
        return applyAndTransformStateString(baseBlock, properties, facing, mirrorX, false);
    }

    /**
     * World-independent string-level BlockState transform distinguishing asset-local states
     * ({@code lockWorldState == false}, which rotate/mirror with the prefab) from explicitly
     * world-locked states ({@code lockWorldState == true}, preserved verbatim).
     */
    public static String applyAndTransformStateString(
            String baseBlock,
            Map<String, Object> properties,
            Direction facing,
            boolean mirrorX,
            boolean lockWorldState
    ) {
        if (baseBlock == null || baseBlock.isBlank()) return baseBlock;
        if (lockWorldState && baseBlock.contains("[")) return baseBlock;

        BlockState base = BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, 0, 0, 0, baseBlock));
        if (base == null) return baseBlock;

        boolean hasProps = properties != null && !properties.isEmpty();
        BlockState transformed = applyAndTransformState(base, properties, facing, mirrorX);
        if (!hasProps && transformed.equals(base)) {
            return baseBlock;
        }
        return formatState(transformed);
    }

    /** Formats a {@link BlockState} using canonical Minecraft {@link Property#name(Comparable)} values. */
    public static String formatState(BlockState state) {
        if (state == null) return "minecraft:air";
        String id = Registries.BLOCK.getId(state.getBlock()).toString();
        if (state.getEntries().isEmpty()) return id;
        List<Map.Entry<Property<?>, Comparable<?>>> entries = new ArrayList<>(state.getEntries().entrySet());
        entries.sort(Comparator.comparing(e -> e.getKey().getName()));
        StringBuilder sb = new StringBuilder(id).append('[');
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) sb.append(',');
            Property<?> prop = entries.get(i).getKey();
            Comparable<?> val = entries.get(i).getValue();
            sb.append(prop.getName()).append('=').append(propertyValueName(prop, val));
        }
        return sb.append(']').toString();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState applyProperty(BlockState state, String key, String value) {
        Property<?> prop = state.getBlock().getStateManager().getProperty(key.toLowerCase(Locale.ROOT));
        if (prop == null) return state;
        Optional<?> parsed = prop.parse(value.toLowerCase(Locale.ROOT));
        if (parsed.isEmpty()) return state;
        return state.with((Property) prop, (Comparable) parsed.get());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String propertyValueName(Property prop, Comparable value) {
        return prop.name(value);
    }
}
