package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.common.palette.component.MaterialBlockFamily;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic, material-aware local roof surface voxelizer (B.3 + B.3.1).
 *
 * <p>Physical height coordinate contract (Task 1):
 * A full block or bottom-half stair at integer {@code BlockPos.y = baseY + k} has top surface
 * {@code baseY + k + 1.0}. A bottom slab ({@code type=bottom}) at {@code BlockPos.y = baseY + k + 1}
 * has top surface {@code baseY + k + 1.5}. Therefore, for continuous relative rise {@code R >= 0}
 * with target physical top surface {@code S = baseY + 1.0 + R} and half-block step
 * {@code m = round(2 * R)}:
 * <ul>
 *   <li>Even {@code m = 2k} ({@code R_0.5 = k}): place full/stairs at {@code baseY + k} → top = {@code baseY + k + 1.0}.</li>
 *   <li>Odd {@code m = 2k + 1} ({@code R_0.5 = k + 0.5}): place bottom slab at {@code baseY + k + 1} → top = {@code baseY + k + 1.5}.</li>
 * </ul>
 * This guarantees strictly monotonic physical top surfaces for monotonic roofs.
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

    /** Distinguishes material-family freedom from explicit block-type or BlockState locks (Task 3). */
    public enum FormAuthority {
        FAMILY_FLEXIBLE,
        EXPLICIT_FULL,
        EXPLICIT_STAIRS,
        EXPLICIT_SLAB,
        LOCKED_BLOCKSTATE
    }

    /** Cached material family resolved once per roof execution, preserving role & form authority. */
    public record MaterialFamily(
            String fullBlock,
            String surfaceFullBlock,
            String stairsBlock,
            String slabBlock,
            String rawAuthoredBlock,
            FormAuthority authority
    ) {
        /** Compat factory. */
        public static MaterialFamily resolve(String slopeBlock, String surfaceBlock, boolean explicitFormLocked) {
            return resolve(slopeBlock, surfaceBlock, explicitFormLocked ? FormAuthority.EXPLICIT_FULL : FormAuthority.FAMILY_FLEXIBLE, slopeBlock);
        }

        public static MaterialFamily resolve(String slopeBlock, String surfaceBlock,
                                             FormAuthority authority, String rawAuthoredBlock) {
            String full = MaterialBlockFamily.fullBlock(slopeBlock);
            if (full == null || full.isBlank()) {
                full = slopeBlock != null && !slopeBlock.isBlank() ? stripState(slopeBlock) : "minecraft:stone_bricks";
            }
            String surfaceFull = MaterialBlockFamily.fullBlock(surfaceBlock);
            if (surfaceFull == null || surfaceFull.isBlank()) {
                surfaceFull = surfaceBlock != null && !surfaceBlock.isBlank() ? stripState(surfaceBlock) : full;
            }
            String stairs = switch (authority) {
                case EXPLICIT_FULL, EXPLICIT_SLAB, LOCKED_BLOCKSTATE -> null;
                case EXPLICIT_STAIRS -> stripState(rawAuthoredBlock != null ? rawAuthoredBlock : slopeBlock);
                case FAMILY_FLEXIBLE -> {
                    String s = MaterialBlockFamily.stairs(slopeBlock);
                    yield s != null ? s : MaterialBlockFamily.stairs(full);
                }
            };
            String slab = switch (authority) {
                case EXPLICIT_FULL, EXPLICIT_STAIRS, LOCKED_BLOCKSTATE -> null;
                case EXPLICIT_SLAB -> stripState(rawAuthoredBlock != null ? rawAuthoredBlock : slopeBlock);
                case FAMILY_FLEXIBLE -> MaterialBlockFamily.slab(full);
            };
            return new MaterialFamily(full, surfaceFull, stairs, slab, rawAuthoredBlock, authority);
        }

        /** Derive FormAuthority from component params + DesignProvenance without a parallel material system. */
        public static FormAuthority detectAuthority(Map<String, Object> params) {
            if (params == null) return FormAuthority.FAMILY_FLEXIBLE;
            String key = null;
            Object raw = null;
            for (String candidate : new String[]{"roof_block", "roofBlock", "roof_material", "roofMaterial"}) {
                if (params.get(candidate) != null && !String.valueOf(params.get(candidate)).isBlank()) {
                    key = candidate;
                    raw = params.get(candidate);
                    break;
                }
            }
            if (raw == null) return FormAuthority.FAMILY_FLEXIBLE;
            String text = String.valueOf(raw).trim();
            if (text.contains("[")) return FormAuthority.LOCKED_BLOCKSTATE;
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.endsWith("_slab")) return FormAuthority.EXPLICIT_SLAB;
            boolean userExplicit = isUserExplicit(params, key);
            if (lower.endsWith("_stairs")) {
                // Legacy fixtures pass palette slope stairs (e.g. spruce_stairs) without USER_EXPLICIT
                // while expecting family ridge caps (spruce_slab); USER_EXPLICIT locks stairs form on 100% of surface cells.
                return userExplicit ? FormAuthority.EXPLICIT_STAIRS : FormAuthority.FAMILY_FLEXIBLE;
            }
            // Full block authored as USER_EXPLICIT locks full-block form; unlabelled/palette stays family-flexible.
            if (userExplicit) {
                return FormAuthority.EXPLICIT_FULL;
            }
            return FormAuthority.FAMILY_FLEXIBLE;
        }

        private static boolean isUserExplicit(Map<String, Object> params, String key) {
            Object ds = params.get("design_sources");
            if (ds instanceof Map<?, ?> m) {
                Object src = m.get(key);
                if (src == null) src = m.get("roof_block");
                return src != null && "USER_EXPLICIT".equalsIgnoreCase(String.valueOf(src));
            }
            return false;
        }

        public static String rawAuthoredRoofBlock(Map<String, Object> params) {
            if (params == null) return null;
            for (String candidate : new String[]{"roof_block", "roofBlock", "roof_material", "roofMaterial"}) {
                if (params.get(candidate) != null && !String.valueOf(params.get(candidate)).isBlank()) {
                    String s = String.valueOf(params.get(candidate)).trim();
                    return s.contains(":") ? s : "minecraft:" + s;
                }
            }
            return null;
        }

        private static String stripState(String block) {
            if (block == null) return "minecraft:stone_bricks";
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
     * Validate that explicit block form authority does not conflict with {@code half_block} resolution (C.0 Task 0.1).
     * Never silently drop either an explicit block form or an explicit half_block resolution.
     */
    public static void validateFormAndResolution(MaterialFamily family, Resolution resolution) {
        if (family == null || resolution != Resolution.HALF_BLOCK) return;
        if (family.authority() == FormAuthority.EXPLICIT_FULL
                || family.authority() == FormAuthority.EXPLICIT_STAIRS
                || family.authority() == FormAuthority.LOCKED_BLOCKSTATE) {
            throw RoofGeometryContract.unsupported(
                    "roof_voxel_resolution",
                    RoofGeometryContract.ParameterSupport.CONDITIONAL,
                    "half_block resolution conflicts with explicit block form authority ("
                            + family.authority()
                            + "); use a flexible material family or explicit slab, or set roof_voxel_resolution=integer");
        }
    }

    /**
     * Compute total 2D overlap area between VoxelShape box lists on the shared face in direction {@code dir}.
     * Lives in {@code common} so both RoofGenerator and server-side RoofSurfaceContinuityAudit share one geometry check.
     */
    public static double sharedFaceArea(List<net.minecraft.util.math.Box> boxesA,
                                        List<net.minecraft.util.math.Box> boxesB,
                                        net.minecraft.util.math.Direction dir) {
        if (dir.getDirection() == net.minecraft.util.math.Direction.AxisDirection.NEGATIVE)
            return sharedFaceArea(boxesB, boxesA, dir.getOpposite());
        double area = 0.0;
        double eps = 1e-4;
        for (var a : boxesA) {
            for (var b : boxesB) {
                switch (dir) {
                    case EAST -> {
                        if (a.maxX >= 1.0 - eps && b.minX <= eps) {
                            double dy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                            double dz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                            area += dy * dz;
                        }
                    }
                    case SOUTH -> {
                        if (a.maxZ >= 1.0 - eps && b.minZ <= eps) {
                            double dx = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                            double dy = Math.max(0.0, Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY));
                            area += dx * dy;
                        }
                    }
                    case UP -> {
                        if (a.maxY >= 1.0 - eps && b.minY <= eps) {
                            double dx = Math.max(0.0, Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX));
                            double dz = Math.max(0.0, Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ));
                            area += dx * dz;
                        }
                    }
                    default -> {}
                }
            }
        }
        return area;
    }

    /** Physical top-surface offset above integer BlockPos.y for a resolved surface BlockState (C.0 Task 0.5). */
    public static double physicalTopOffset(String blockState) {
        if (blockState == null) return 1.0;
        String lower = blockState.toLowerCase(Locale.ROOT);
        if (lower.contains("_slab") && lower.contains("type=bottom")) {
            return 0.5;
        }
        return 1.0;
    }

    /**
     * Decide the exact BlockState and vertical placement for cell (x, z) using the
     * full deformed local neighborhood in {@code field}.
     */
    public static CellDecision decide(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, Resolution resolution) {
        validateFormAndResolution(family, resolution);
        boolean lifted = field.isEffectivelyLifted(x, z);
        if (family.authority() == FormAuthority.LOCKED_BLOCKSTATE && family.rawAuthoredBlock() != null) {
            int rise = field.quantizedRiseAt(x, z);
            return new CellDecision(rise, family.rawAuthoredBlock(), lifted, "locked_blockstate");
        }
        if (resolution == Resolution.HALF_BLOCK) {
            return decideHalfBlock(field, x, z, family, lifted);
        }
        return decideInteger(field, x, z, family, lifted);
    }

    private static CellDecision decideInteger(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, boolean lifted) {
        int rise = field.quantizedRiseAt(x, z);
        if (family.authority() == FormAuthority.EXPLICIT_FULL) {
            return new CellDecision(rise, family.fullBlock(), lifted, "explicit_full");
        }
        if (family.authority() == FormAuthority.EXPLICIT_SLAB && family.slabBlock() != null) {
            return new CellDecision(rise, family.slabBlock() + "[type=bottom]", lifted, "explicit_slab");
        }
        if (family.stairsBlock() == null) {
            return new CellDecision(rise, family.fullBlock(), lifted, "full_family_only");
        }
        Gradient grad = analyzeGradient(field, x, z);
        if (grad.isLocalMaximum() || grad.isFlatPlateau()) {
            if (family.authority() == FormAuthority.EXPLICIT_STAIRS) {
                // C.0 Task 0.1: Keep authored stairs type even on ridge/peak/plateau — never silently swap to full block.
                String peakFacing = symmetricFallbackFacing(field, x, z);
                return new CellDecision(rise, formatStairs(family.stairsBlock(), peakFacing, null), lifted, "explicit_stairs_peak");
            }
            return new CellDecision(rise, family.surfaceFullBlock(), lifted, grad.isLocalMaximum() ? "peak_or_tip" : "flat_plateau");
        }
        if (grad.facing() == null) {
            if (family.authority() == FormAuthority.EXPLICIT_STAIRS) {
                String fallback = symmetricFallbackFacing(field, x, z);
                return new CellDecision(rise, formatStairs(family.stairsBlock(), fallback, null), lifted, "explicit_stairs_zero_grad");
            }
            return new CellDecision(rise, family.surfaceFullBlock(), lifted, "zero_gradient");
        }
        String stairs = formatStairs(family.stairsBlock(), grad.facing(), grad.shape());
        return new CellDecision(rise, stairs, lifted, grad.shape() != null ? "corner_stairs" : "slope_stairs");
    }

    /** Deterministic inward/downslope-symmetric facing when EXPLICIT_STAIRS sits on a flat plateau or peak. */
    private static String symmetricFallbackFacing(RoofSurfaceField field, int x, int z) {
        double cx = (field.width() - 1) / 2.0;
        double cz = (field.depth() - 1) / 2.0;
        double dx = cx - x;
        double dz = cz - z;
        if (Math.abs(dx) > Math.abs(dz) + FLAT_EPS) {
            return dx >= 0 ? "east" : "west";
        }
        if (Math.abs(dz) > Math.abs(dx) + FLAT_EPS) {
            return dz >= 0 ? "south" : "north";
        }
        return field.width() >= field.depth() ? "south" : "east";
    }

    /**
     * Unified physical top-surface half-block quantization (Task 1):
     * Target top surface = baseY + 1.0 + R.
     * - m = round(2 * R) even (2k): block at baseY + k (full/stairs) -> physical top = baseY + k + 1.0.
     * - m = round(2 * R) odd (2k + 1): bottom slab at baseY + k + 1 -> physical top = baseY + k + 1.5.
     */
    private static CellDecision decideHalfBlock(
            RoofSurfaceField field, int x, int z,
            MaterialFamily family, boolean lifted) {
        double cont = field.continuousAt(x, z);
        long halfSteps = Math.round(2.0 * cont);
        int baseInt = (int) Math.floorDiv(halfSteps, 2L);
        boolean hasHalfFraction = (halfSteps & 1L) != 0L;

        if (family.authority() == FormAuthority.EXPLICIT_FULL) {
            return new CellDecision(field.quantizedRiseAt(x, z), family.fullBlock(), lifted, "explicit_full");
        }
        if (hasHalfFraction) {
            if (family.slabBlock() != null) {
                // Bottom slab at y = baseY + baseInt + 1 has physical top surface baseY + baseInt + 1.5!
                return new CellDecision(baseInt + 1, family.slabBlock() + "[type=bottom]", lifted, "half_block_slab");
            }
            // Family has no slab variant: degrade cleanly to integer full block without inventing a foreign material.
            return new CellDecision(field.quantizedRiseAt(x, z), family.fullBlock(), lifted, "half_block_no_slab_family");
        }
        if (family.authority() == FormAuthority.EXPLICIT_SLAB && family.slabBlock() != null) {
            // Top slab at y = baseY + baseInt has physical top surface baseY + baseInt + 1.0!
            return new CellDecision(baseInt, family.slabBlock() + "[type=top]", lifted, "half_block_top_slab");
        }
        Gradient grad = analyzeGradient(field, x, z);
        if (grad.isLocalMaximum() || grad.isFlatPlateau() || family.stairsBlock() == null) {
            return new CellDecision(baseInt, family.surfaceFullBlock(), lifted, "half_block_full");
        }
        if (grad.facing() == null) {
            return new CellDecision(baseInt, family.surfaceFullBlock(), lifted, "half_block_zero_grad");
        }
        String stairs = formatStairs(family.stairsBlock(), grad.facing(), grad.shape());
        return new CellDecision(baseInt, stairs, lifted, "half_block_stairs");
    }

    /**
     * Compute real physical top-surface MAE from emitted Minecraft BlockState VoxelShapes
     * against the target physical top surface {@code baseY + 1.0 + field.continuousAt(x, z)} (Task 1).
     */
    public static double actualVoxelShapeSurfaceMAE(RoofSurfaceField field, int baseX, int baseZ, List<BlockPatch> roofPatches) {
        Map<Long, Double> actualTopByXz = new HashMap<>();
        for (BlockPatch p : roofPatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            var state = BlockPatchTargetResolver.resolve(p);
            if (state == null) continue;
            var shape = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) continue;
            double topY = p.dy() + shape.getBoundingBox().maxY;
            long key = MassBooleanComposition.pack2(p.dx(), p.dz());
            actualTopByXz.merge(key, topY, Math::max);
        }
        double sum = 0.0;
        int count = 0;
        for (int x = 0; x < field.width(); x++) {
            for (int z = 0; z < field.depth(); z++) {
                if (!field.isOccupied(x, z)) continue;
                Double actual = actualTopByXz.get(MassBooleanComposition.pack2(baseX + x, baseZ + z));
                if (actual == null) continue;
                double target = field.baseY() + 1.0 + field.continuousAt(x, z);
                sum += Math.abs(actual - target);
                count++;
            }
        }
        return count == 0 ? Double.NaN : sum / count;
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

        double upX = 0.0;
        String dirX = null;
        if (!Double.isNaN(dE) && dE > FLAT_EPS && dE >= (Double.isNaN(dW) ? -1 : dW)) { upX = dE; dirX = "east"; }
        else if (!Double.isNaN(dW) && dW > FLAT_EPS) { upX = dW; dirX = "west"; }

        double upZ = 0.0;
        String dirZ = null;
        if (!Double.isNaN(dS) && dS > FLAT_EPS && dS >= (Double.isNaN(dN) ? -1 : dN)) { upZ = dS; dirZ = "south"; }
        else if (!Double.isNaN(dN) && dN > FLAT_EPS) { upZ = dN; dirZ = "north"; }

        if (dirX != null && dirZ != null && Math.abs(upX - upZ) <= Math.max(FLAT_EPS, 0.15 * Math.max(upX, upZ))) {
            boolean outerCorner = (!field.isOccupied(x + (dirX.equals("east") ? -1 : 1), z))
                    && (!field.isOccupied(x, z + (dirZ.equals("south") ? -1 : 1)));
            String primary = upX > upZ + FLAT_EPS ? dirX : (upZ > upX + FLAT_EPS ? dirZ : dirX);
            String secondary = primary.equals(dirX) ? dirZ : dirX;
            String shape = cornerShape(primary, secondary, outerCorner);
            return new Gradient(primary, shape, false, false);
        }

        String bestDir = upX >= upZ ? dirX : dirZ;
        return new Gradient(bestDir, null, false, false);
    }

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
