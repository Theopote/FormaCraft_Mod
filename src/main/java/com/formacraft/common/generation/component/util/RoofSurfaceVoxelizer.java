package com.formacraft.common.generation.component.util;

import com.formacraft.common.palette.component.MaterialBlockFamily;

import java.util.Locale;
import java.util.Map;

/**
 * Deterministic, material-aware local roof surface voxelizer (Tasks 2, 3, 4).
 *
 * <p>Uses neighborhood elevation gradients from {@link RoofSurfaceField} and a
 * once-resolved {@link MaterialFamily} to choose valid full blocks, oriented stairs
 * (including outer/inner corner shapes), or half-block slabs without inventing foreign
 * materials or mutating explicit user block-form choices.
 * Classification: GEOMETRY.
 */
public final class RoofSurfaceVoxelizer {
    private static final double FLAT_EPS = 1e-6;

    public enum Resolution {
        INTEGER,
        HALF_BLOCK;

        public static Resolution parse(Map<String, Object> params) {
            if (params == null || !params.containsKey("roof_voxel_resolution")) return INTEGER;
            String v = String.valueOf(params.get("roof_voxel_resolution")).trim().toLowerCase(Locale.ROOT);
            return switch (v) {
                case "integer", "full" -> INTEGER;
                case "half_block", "half", "slab" -> HALF_BLOCK;
                default -> throw RoofGeometryContract.invalid("roof_voxel_resolution",
                        "must be 'integer' or 'half_block'");
            };
        }
    }

    /** Cached material family resolved once per roof execution. */
    public record MaterialFamily(
            String fullBlock,
            String stairsBlock,
            String slabBlock,
            boolean explicitFormLocked
    ) {
        public static MaterialFamily resolve(String slopeBlock, String surfaceBlock, boolean explicitFormLocked) {
            String full = MaterialBlockFamily.fullBlock(surfaceBlock);
            if (full == null || full.isBlank()) {
                full = MaterialBlockFamily.fullBlock(slopeBlock);
            }
            if (full == null || full.isBlank()) {
                full = surfaceBlock != null && !surfaceBlock.isBlank() ? stripState(surfaceBlock) : "minecraft:stone_bricks";
            }
            String stairs = explicitFormLocked ? null : MaterialBlockFamily.stairs(slopeBlock);
            if (stairs == null && !explicitFormLocked) {
                stairs = MaterialBlockFamily.stairs(full);
            }
            String slab = explicitFormLocked ? null : MaterialBlockFamily.slab(full);
            return new MaterialFamily(full, stairs, slab, explicitFormLocked);
        }

        private static String stripState(String block) {
            int bracket = block.indexOf('[');
            String base = bracket >= 0 ? block.substring(0, bracket) : block;
            return base.contains(":") ? base : "minecraft:" + base;
        }
    }

    public record CellDecision(
            int rise,
            String blockState,
            boolean suppressDownwardFill,
            String surfaceRole
    ) {}

    private RoofSurfaceVoxelizer() {}

    /**
     * Decide the exact BlockState and vertical placement for cell (x, z) using the
     * full deformed local neighborhood in {@code field}.
     */
    public static CellDecision decide(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, Resolution resolution) {
        boolean lifted = field.isEffectivelyLifted(x, z);
        if (resolution == Resolution.HALF_BLOCK) {
            return decideHalfBlock(field, x, z, family, lifted);
        }
        return decideInteger(field, x, z, family, lifted);
    }

    private static CellDecision decideInteger(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, boolean lifted) {
        int rise = field.quantizedRiseAt(x, z);
        if (family.explicitFormLocked() || family.stairsBlock() == null) {
            return new CellDecision(rise, family.fullBlock(), lifted, "full_family_only");
        }
        Gradient grad = analyzeGradient(field, x, z);
        if (grad.isLocalMaximum() || grad.isFlatPlateau()) {
            return new CellDecision(rise, family.fullBlock(), lifted, grad.isLocalMaximum() ? "peak_or_tip" : "flat_plateau");
        }
        if (grad.facing() == null) {
            return new CellDecision(rise, family.fullBlock(), lifted, "zero_gradient");
        }
        String stairs = formatStairs(family.stairsBlock(), grad.facing(), grad.shape());
        return new CellDecision(rise, stairs, lifted, grad.shape() != null ? "corner_stairs" : "slope_stairs");
    }

    private static CellDecision decideHalfBlock(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, boolean lifted) {
        double halfH = field.halfBlockRiseAt(x, z);
        int baseInt = (int) Math.floor(halfH + 1e-9);
        boolean hasHalfFraction = Math.abs(halfH - baseInt - 0.5) < 1e-6;
        if (hasHalfFraction) {
            if (family.slabBlock() != null && !family.explicitFormLocked()) {
                // Bottom slab at y = baseY + baseInt represents a top surface at baseY + baseInt + 0.5.
                return new CellDecision(baseInt, family.slabBlock() + "[type=bottom]", lifted, "half_block_slab");
            }
            // Family has no slab variant: degrade cleanly to integer full block without inventing a foreign material.
            return new CellDecision(field.quantizedRiseAt(x, z), family.fullBlock(), lifted, "half_block_no_slab_family");
        }
        Gradient grad = analyzeGradient(field, x, z);
        if (grad.isLocalMaximum() || grad.isFlatPlateau() || family.stairsBlock() == null || family.explicitFormLocked()) {
            return new CellDecision(baseInt, family.fullBlock(), lifted, "half_block_full");
        }
        if (grad.facing() == null) {
            return new CellDecision(baseInt, family.fullBlock(), lifted, "half_block_zero_grad");
        }
        String stairs = formatStairs(family.stairsBlock(), grad.facing(), grad.shape());
        return new CellDecision(baseInt, stairs, lifted, "half_block_stairs");
    }

    /** Public helper for orientation & Minecraft VoxelShape tests (Task 4 / Task 9). */
    public record Gradient(
            String facing,
            String shape,
            boolean isLocalMaximum,
            boolean isFlatPlateau
    ) {}

    /**
     * Neighborhood gradient analysis on the complete continuous deformed field.
     * Deterministically handles single-axis slopes, outer/inner corners, local peaks,
     * flat plateaus, zero gradients, reverse slopes, and orthogonal ties (symmetric under
     * mirror/translation — never falls back to an arbitrary "north").
     */
    public static Gradient analyzeGradient(RoofSurfaceField field, int x, int z) {
        double c = field.continuousAt(x, z);
        double dE = field.isOccupied(x + 1, z) ? field.continuousAt(x + 1, z) - c : Double.NaN;
        double dW = field.isOccupied(x - 1, z) ? field.continuousAt(x - 1, z) - c : Double.NaN;
        double dS = field.isOccupied(x, z + 1) ? field.continuousAt(x, z + 1) - c : Double.NaN;
        double dN = field.isOccupied(x, z - 1) ? field.continuousAt(x, z - 1) - c : Double.NaN;

        double maxUp = 0.0;
        double maxDown = 0.0;
        for (double d : new double[]{dE, dW, dS, dN}) {
            if (Double.isNaN(d)) continue;
            if (d > maxUp) maxUp = d;
            if (-d > maxDown) maxDown = -d;
        }
        if (maxUp <= FLAT_EPS) {
            return new Gradient(null, null, maxDown > FLAT_EPS, maxDown <= FLAT_EPS);
        }

        // Best ascending along X and along Z.
        double upX = 0.0;
        String dirX = null;
        if (!Double.isNaN(dE) && dE > FLAT_EPS && dE >= (Double.isNaN(dW) ? -1 : dW)) { upX = dE; dirX = "east"; }
        else if (!Double.isNaN(dW) && dW > FLAT_EPS) { upX = dW; dirX = "west"; }

        double upZ = 0.0;
        String dirZ = null;
        if (!Double.isNaN(dS) && dS > FLAT_EPS && dS >= (Double.isNaN(dN) ? -1 : dN)) { upZ = dS; dirZ = "south"; }
        else if (!Double.isNaN(dN) && dN > FLAT_EPS) { upZ = dN; dirZ = "north"; }

        // Both orthogonal axes rise comparably: corner stair (outer on convex perimeter, inner on valley).
        if (dirX != null && dirZ != null && Math.abs(upX - upZ) <= Math.max(FLAT_EPS, 0.15 * Math.max(upX, upZ))) {
            boolean outerCorner = (!field.isOccupied(x + (dirX.equals("east") ? -1 : 1), z))
                    && (!field.isOccupied(x, z + (dirZ.equals("south") ? -1 : 1)));
            // Deterministic primary facing from axis magnitude, tie-broken symmetrically by corner quadrant.
            String primary = upX > upZ + FLAT_EPS ? dirX : (upZ > upX + FLAT_EPS ? dirZ : dirX);
            String secondary = primary.equals(dirX) ? dirZ : dirX;
            String shape = cornerShape(primary, secondary, outerCorner);
            return new Gradient(primary, shape, false, false);
        }

        String bestDir = upX >= upZ ? dirX : dirZ;
        return new Gradient(bestDir, null, false, false);
    }

    /**
     * Exact Minecraft stair shape for two orthogonal ascending directions:
     * outer_left / outer_right on convex corners, inner_left / inner_right on concave valleys.
     */
    static String cornerShape(String primary, String secondary, boolean outer) {
        boolean rightTurn = switch (primary) {
            case "north" -> "east".equals(secondary);
            case "east" -> "south".equals(secondary);
            case "south" -> "west".equals(secondary);
            case "west" -> "north".equals(secondary);
            default -> false;
        };
        if (outer) {
            return rightTurn ? "outer_right" : "outer_left";
        }
        return rightTurn ? "inner_right" : "inner_left";
    }

    private static String formatStairs(String stairsId, String facing, String shape) {
        String base = stairsId.contains("[") ? stairsId.substring(0, stairsId.indexOf('[')) : stairsId;
        if (!base.contains(":")) base = "minecraft:" + base;
        String s = shape == null ? "straight" : shape;
        return base + "[facing=" + facing + ",half=bottom,shape=" + s + "]";
    }
}
