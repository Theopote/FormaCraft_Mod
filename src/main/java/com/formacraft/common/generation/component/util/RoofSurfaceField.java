package com.formacraft.common.generation.component.util;

/**
 * Immutable per-roof-execution derived surface facts (Task 1).
 *
 * <p>Computed once per roof generation pass using lightweight primitive arrays —
 * zero per-voxel parameter parsing and zero implicit ThreadLocals.
 * Classification: GEOMETRY (derived execution facts, never a design authority).
 */
public final class RoofSurfaceField {
    @FunctionalInterface
    public interface CellPredicate {
        boolean test(int x, int z);
    }

    @FunctionalInterface
    public interface BaseRiseFunction {
        double evaluate(int x, int z);
    }

    private final int width;
    private final int depth;
    private final int baseY;
    private final int designedHeight;
    private final boolean[][] occupied;
    private final double[][] baseContinuous;
    private final double[][] liftContinuous;
    private final double[][] totalContinuous;
    private final int[][] baseQuantizedRise;
    private final int[][] quantizedRise;
    private final double[][] halfBlockRise;
    private final double continuousMaxY;
    private final int quantizedMaxY;
    private final int occupiedCount;

    private RoofSurfaceField(
            int width, int depth, int baseY, int designedHeight,
            boolean[][] occupied,
            double[][] baseContinuous, double[][] liftContinuous, double[][] totalContinuous,
            int[][] baseQuantizedRise, int[][] quantizedRise, double[][] halfBlockRise,
            double continuousMaxY, int quantizedMaxY, int occupiedCount) {
        this.width = width;
        this.depth = depth;
        this.baseY = baseY;
        this.designedHeight = designedHeight;
        this.occupied = occupied;
        this.baseContinuous = baseContinuous;
        this.liftContinuous = liftContinuous;
        this.totalContinuous = totalContinuous;
        this.baseQuantizedRise = baseQuantizedRise;
        this.quantizedRise = quantizedRise;
        this.halfBlockRise = halfBlockRise;
        this.continuousMaxY = continuousMaxY;
        this.quantizedMaxY = quantizedMaxY;
        this.occupiedCount = occupiedCount;
    }

    /** Sample the complete 2D roof field once per roof execution. */
    public static RoofSurfaceField sample(
            int width, int depth, int baseY, int designedHeight,
            CellPredicate cellAllowed,
            BaseRiseFunction baseRiseFn,
            RoofCornerLift.BoundField cornerField) {
        boolean[][] occ = new boolean[width][depth];
        double[][] baseC = new double[width][depth];
        double[][] liftC = new double[width][depth];
        double[][] totalC = new double[width][depth];
        int[][] baseQ = new int[width][depth];
        int[][] totalQ = new int[width][depth];
        double[][] halfR = new double[width][depth];
        boolean hasLift = cornerField != null && cornerField.isActive();

        double maxCont = baseY;
        int maxQuant = baseY;
        int count = 0;

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!cellAllowed.test(x, z)) continue;
                occ[x][z] = true;
                count++;
                double b = baseRiseFn.evaluate(x, z);
                double l = hasLift ? cornerField.liftAt(x, z) : 0.0;
                double t = b + l;
                baseC[x][z] = b;
                liftC[x][z] = l;
                totalC[x][z] = t;
                baseQ[x][z] = RoofProfile.quantize(b);
                int q = RoofProfile.quantize(t);
                totalQ[x][z] = q;
                halfR[x][z] = Math.round(2.0 * t) / 2.0;
                if (baseY + t > maxCont) maxCont = baseY + t;
                if (baseY + q > maxQuant) maxQuant = baseY + q;
            }
        }
        return new RoofSurfaceField(
                width, depth, baseY, designedHeight,
                occ, baseC, liftC, totalC, baseQ, totalQ, halfR,
                maxCont, maxQuant, count);
    }

    public int width() { return width; }
    public int depth() { return depth; }
    public int baseY() { return baseY; }
    public int designedHeight() { return designedHeight; }
    public double continuousMaxY() { return continuousMaxY; }
    public int quantizedMaxY() { return quantizedMaxY; }
    public int occupiedCount() { return occupiedCount; }

    public boolean inBounds(int x, int z) {
        return x >= 0 && x < width && z >= 0 && z < depth;
    }

    public boolean isOccupied(int x, int z) {
        return inBounds(x, z) && occupied[x][z];
    }

    public double baseContinuousAt(int x, int z) { return baseContinuous[x][z]; }
    public double liftAt(int x, int z) { return liftContinuous[x][z]; }
    public double continuousAt(int x, int z) { return totalContinuous[x][z]; }
    public int baseQuantizedRiseAt(int x, int z) { return baseQuantizedRise[x][z]; }
    public int quantizedRiseAt(int x, int z) { return quantizedRise[x][z]; }
    public double halfBlockRiseAt(int x, int z) { return halfBlockRise[x][z]; }

    /**
     * True only when corner lift actually raises the quantized elevation above the base surface.
     * Prevents microscopic positive lifts (e.g. 0.0001) from abruptly altering interior fill.
     */
    public boolean isEffectivelyLifted(int x, int z) {
        return isOccupied(x, z) && quantizedRise[x][z] > baseQuantizedRise[x][z];
    }

    /** True when any 4-neighbor or this cell itself is effectively lifted. */
    public boolean touchesLiftedZone(int x, int z) {
        return isEffectivelyLifted(x, z)
                || isEffectivelyLifted(x + 1, z) || isEffectivelyLifted(x - 1, z)
                || isEffectivelyLifted(x, z + 1) || isEffectivelyLifted(x, z - 1);
    }

    /** Maximum 4-neighbor integer step across occupied cells (used by thickness/seam contract). */
    public int maxNeighborStep() {
        int maxStep = 0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!occupied[x][z]) continue;
                int y = quantizedRise[x][z];
                if (x + 1 < width && occupied[x + 1][z]) {
                    maxStep = Math.max(maxStep, Math.abs(y - quantizedRise[x + 1][z]));
                }
                if (z + 1 < depth && occupied[x][z + 1]) {
                    maxStep = Math.max(maxStep, Math.abs(y - quantizedRise[x][z + 1]));
                }
            }
        }
        return maxStep;
    }

    /** Mean absolute quantization error for integer rounding over occupied cells. */
    public double integerMeanAbsoluteError() {
        if (occupiedCount == 0) return 0.0;
        double sum = 0.0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (occupied[x][z]) {
                    sum += Math.abs(totalContinuous[x][z] - quantizedRise[x][z]);
                }
            }
        }
        return sum / occupiedCount;
    }

    /** Mean absolute quantization error for half-block rounding over occupied cells. */
    public double halfBlockMeanAbsoluteError() {
        if (occupiedCount == 0) return 0.0;
        double sum = 0.0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (occupied[x][z]) {
                    sum += Math.abs(totalContinuous[x][z] - halfBlockRise[x][z]);
                }
            }
        }
        return sum / occupiedCount;
    }
}
