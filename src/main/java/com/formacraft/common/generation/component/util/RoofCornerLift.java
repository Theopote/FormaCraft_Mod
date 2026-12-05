package com.formacraft.common.generation.component.util;

import java.util.List;
import java.util.Map;

/**
 * Immutable two-dimensional corner-lift height field L(x, z), independent of base RoofProfile.
 *
 * <p>For each outer convex corner c = (c_x, c_z) of the bound roof domain:
 * <pre>
 *   u = |x - c_x| / r_x,  v = |z - c_z| / r_z
 *   r_x = extent * ((width - 1) / 2.0),  r_z = extent * ((depth - 1) / 2.0)
 *   L_c(x, z) = lift * (1 - u)^exponent * (1 - v)^exponent   for u < 1 and v < 1, else 0
 *   L(x, z)   = max_{c in convexCorners} L_c(x, z)
 * </pre>
 * Classification: GEOMETRY (math executor) + HARD_CONSTRAINT (technical budgets).
 */
public final class RoofCornerLift {
    public static final double MAX_LIFT = 16.0;
    public static final double MAX_EXTENT = 0.95;
    public static final double MAX_EXPONENT = 16.0;
    public static final double DEFAULT_EXTENT = 0.35;
    public static final double DEFAULT_EXPONENT = 2.0;

    public static final RoofCornerLift NONE = new RoofCornerLift(0.0, DEFAULT_EXTENT, DEFAULT_EXPONENT, false);

    private final double lift;
    private final double extent;
    private final double exponent;
    private final boolean present;

    private RoofCornerLift(double lift, double extent, double exponent, boolean present) {
        this.lift = lift;
        this.extent = extent;
        this.exponent = exponent;
        this.present = present;
    }

    public double lift() { return lift; }
    public double extent() { return extent; }
    public double exponent() { return exponent; }
    public boolean isPresent() { return present; }
    public boolean isActive() { return lift > 0.0; }

    /** Input is already alias-normalized by RoofGeometryContract. */
    public static RoofCornerLift parse(Map<String, Object> p) {
        if (p == null) return NONE;
        boolean hasLift = p.containsKey("corner_lift");
        boolean hasExtent = p.containsKey("corner_lift_extent");
        boolean hasExponent = p.containsKey("corner_lift_exponent");
        if (!hasLift) {
            if (hasExtent) {
                throw RoofGeometryContract.conflict("corner_lift_extent", "requires corner_lift");
            }
            if (hasExponent) {
                throw RoofGeometryContract.conflict("corner_lift_exponent", "requires corner_lift");
            }
            return NONE;
        }
        double lift = RoofProfile.number(p.get("corner_lift"), "corner_lift");
        if (lift < 0.0 || lift > MAX_LIFT) {
            throw RoofGeometryContract.invalid("corner_lift", "must be in [0, 16]");
        }
        double extent = DEFAULT_EXTENT;
        if (hasExtent) {
            extent = RoofProfile.number(p.get("corner_lift_extent"), "corner_lift_extent");
            if (extent <= 0.0 || extent > MAX_EXTENT) {
                throw RoofGeometryContract.invalid("corner_lift_extent", "must be in (0, 0.95]");
            }
        }
        double exponent = DEFAULT_EXPONENT;
        if (hasExponent) {
            exponent = RoofProfile.number(p.get("corner_lift_exponent"), "corner_lift_exponent");
            if (exponent <= 0.0 || exponent > MAX_EXPONENT) {
                throw RoofGeometryContract.invalid("corner_lift_exponent", "must be in (0, 16]");
            }
        }
        return new RoofCornerLift(lift, extent, exponent, true);
    }

    /**
     * Bind this corner-lift contract to a concrete roof domain once per roof execution.
     * Uses {@link RoofPitchGeometry#halfRun(int)} (the discrete ridge/apex boundary) rather than
     * continuous {@code (span - 1) / 2.0} so even-span ridge rows and 2x2 pyramid plateaus are
     * guaranteed outside the corner influence domain for every valid extent in (0, 0.95].
     */
    public BoundField bind(int width, int depth, RoofSurfaceCorners corners) {
        if (!isActive() || corners == null || corners.convexCorners().isEmpty()) {
            return BoundField.ZERO;
        }
        double rx = extent * RoofPitchGeometry.halfRun(width);
        double rz = extent * RoofPitchGeometry.halfRun(depth);
        if (rx <= 0.0 || rz <= 0.0) {
            return BoundField.ZERO;
        }
        return new BoundField(lift, exponent, rx, rz, corners.convexCorners());
    }

    /** Execution-scoped immutable field; zero per-voxel map lookups or ThreadLocals. */
    public static final class BoundField {
        public static final BoundField ZERO = new BoundField(0.0, DEFAULT_EXPONENT, 0.0, 0.0, List.of());

        private final double lift;
        private final double exponent;
        private final double rx;
        private final double rz;
        private final List<RoofSurfaceCorners.Corner> corners;

        private BoundField(double lift, double exponent, double rx, double rz,
                           List<RoofSurfaceCorners.Corner> corners) {
            this.lift = lift;
            this.exponent = exponent;
            this.rx = rx;
            this.rz = rz;
            this.corners = List.copyOf(corners);
        }

        public boolean isActive() { return lift > 0.0 && !corners.isEmpty() && rx > 0.0 && rz > 0.0; }
        public double rx() { return rx; }
        public double rz() { return rz; }
        public double maxLift() { return isActive() ? lift : 0.0; }

        /**
         * Evaluate continuous corner lift L(x, z) in blocks.
         * Multi-corner overlap uses max (bounded peak, C0 continuous, never double-stacks).
         */
        public double liftAt(double x, double z) {
            if (!isActive()) return 0.0;
            if (!Double.isFinite(x) || !Double.isFinite(z)) {
                throw RoofGeometryContract.invalid("corner_lift", "sample coordinate must be finite");
            }
            double max = 0.0;
            for (int i = 0; i < corners.size(); i++) {
                RoofSurfaceCorners.Corner c = corners.get(i);
                double u = Math.abs(x - c.x()) / rx;
                if (u >= 1.0) continue;
                double v = Math.abs(z - c.z()) / rz;
                if (v >= 1.0) continue;
                double wx = exponent == 1.0 ? (1.0 - u) : Math.pow(1.0 - u, exponent);
                double wz = exponent == 1.0 ? (1.0 - v) : Math.pow(1.0 - v, exponent);
                double val = lift * wx * wz;
                if (val > max) max = val;
            }
            return max;
        }
    }
}
