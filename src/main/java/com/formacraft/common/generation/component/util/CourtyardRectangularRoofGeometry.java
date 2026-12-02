package com.formacraft.common.generation.component.util;

import java.util.Optional;

/**
 * Rectangular single-courtyard roof height field (Phase 02.4.2.4-D.1 Tasks D2–D4).
 * <p>
 * Rise at each solid cell is driven by {@code min(distToOuter, distToInnerHole)} so
 * outer slopes, inner slopes, ridge, and simple corners come from one algorithm —
 * the same RoofGenerator path, not a second eave expander.
 * Classification: GEOMETRY. Does not rewrite roof_type / materials / authored rise.
 */
public final class CourtyardRectangularRoofGeometry {
    private CourtyardRectangularRoofGeometry() {}

    /**
     * Inclusive hole bounds in footprint-local coordinates (same frame as
     * {@link ResolvedFootprint#contains(int, int)}).
     */
    public record Spec(
            int width,
            int depth,
            int holeMinX,
            int holeMinZ,
            int holeMaxX,
            int holeMaxZ,
            int maxRun
    ) {
        public Spec {
            if (width < 1 || depth < 1) {
                throw new IllegalArgumentException("courtyard roof width/depth must be >= 1");
            }
        }

        public boolean containsHole(int x, int z) {
            return x >= holeMinX && x <= holeMaxX && z >= holeMinZ && z <= holeMaxZ;
        }
    }

    /**
     * Detect a single rectangular courtyard inside a rectangular outer footprint.
     * Returns empty for solid roofs, L/T/non-rect holes, or incomplete masks.
     */
    public static Optional<Spec> detect(ComponentFootprintMask footprint) {
        if (footprint == null) return Optional.empty();
        ResolvedFootprint plan = footprint.footprint();
        if (plan == null) return Optional.empty();
        int w = plan.width();
        int d = plan.depth();
        if (w < 4 || d < 4) return Optional.empty();

        if (plan.pattern() == ResolvedFootprint.PlanPattern.COURTYARD
                && plan.holeMaxX() >= plan.holeMinX()
                && plan.holeMaxZ() >= plan.holeMinZ()
                && plan.shape() == ResolvedFootprint.FootprintShape.RECTANGLE) {
            return buildSpec(w, d, plan.holeMinX(), plan.holeMinZ(), plan.holeMaxX(), plan.holeMaxZ());
        }

        // Explicit roof_region_mask + roof_opening_mask (foundation bind).
        if (plan.explicitLocalHoles() != null && !plan.explicitLocalHoles().isEmpty()) {
            int[] hole = boundsOf(plan.explicitLocalHoles());
            if (hole == null) return Optional.empty();
            if (!isFilledRect(plan.explicitLocalHoles(), hole[0], hole[1], hole[2], hole[3])) {
                return Optional.empty();
            }
            // Outer must be rectangular: every non-hole cell inside AABB occupied.
            if (plan.explicitLocalMask() != null) {
                int[] outer = boundsOf(plan.explicitLocalMask());
                if (outer == null) return Optional.empty();
                if (outer[0] != 0 || outer[1] != 0 || outer[2] != w - 1 || outer[3] != d - 1) {
                    // Allow mask that fills 0..w-1 × 0..d-1 via footprint width/depth.
                    // If mask AABB is inset, reject — not a single rect courtyard in this phase.
                    if (!maskFillsAabbMinusHole(plan, 0, 0, w - 1, d - 1,
                            hole[0], hole[1], hole[2], hole[3])) {
                        return Optional.empty();
                    }
                } else if (!maskFillsAabbMinusHole(plan, outer[0], outer[1], outer[2], outer[3],
                        hole[0], hole[1], hole[2], hole[3])) {
                    return Optional.empty();
                }
            }
            return buildSpec(w, d, hole[0], hole[1], hole[2], hole[3]);
        }

        // Pattern-less explicit mask with an enclosed rectangular void (no hole set).
        if (plan.explicitLocalMask() != null && !plan.explicitLocalMask().isEmpty()) {
            int[] outer = boundsOf(plan.explicitLocalMask());
            if (outer == null) return Optional.empty();
            int[] hole = findEnclosedRectHole(plan, outer[0], outer[1], outer[2], outer[3]);
            if (hole == null) return Optional.empty();
            return buildSpec(w, d, hole[0], hole[1], hole[2], hole[3]);
        }
        return Optional.empty();
    }

    /**
     * Chebyshev-style wing run: {@code min(distToOuterEdge, distToInnerHole)}.
     * Footprint-local coordinates. Returns {@code -1} inside the hole.
     */
    public static int annularRun(Spec spec, int x, int z) {
        if (spec == null) return 0;
        if (spec.containsHole(x, z)) return -1;
        if (x < 0 || z < 0 || x >= spec.width() || z >= spec.depth()) return 0;
        int dOuter = Math.min(Math.min(x, spec.width() - 1 - x),
                Math.min(z, spec.depth() - 1 - z));
        int dInner = Integer.MAX_VALUE;
        if (x < spec.holeMinX()) {
            dInner = Math.min(dInner, spec.holeMinX() - 1 - x);
        } else if (x > spec.holeMaxX()) {
            dInner = Math.min(dInner, x - spec.holeMaxX() - 1);
        }
        if (z < spec.holeMinZ()) {
            dInner = Math.min(dInner, spec.holeMinZ() - 1 - z);
        } else if (z > spec.holeMaxZ()) {
            dInner = Math.min(dInner, z - spec.holeMaxZ() - 1);
        }
        if (dInner == Integer.MAX_VALUE) {
            // Should not happen for a true ring cell; treat as outer-only.
            return dOuter;
        }
        return Math.min(dOuter, dInner);
    }

    /**
     * Cardinal facing toward increasing annular run (uphill / toward ridge).
     * Empty string when on ridge or ambiguous hip junction.
     */
    public static String uphillFacing(Spec spec, int x, int z) {
        if (spec == null) return "";
        int run = annularRun(spec, x, z);
        if (run < 0 || run >= spec.maxRun()) return "";
        String found = "";
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        String[] names = {"east", "west", "south", "north"};
        for (int i = 0; i < 4; i++) {
            int nx = x + dirs[i][0];
            int nz = z + dirs[i][1];
            int nr = annularRun(spec, nx, nz);
            if (nr > run) {
                if (!found.isEmpty()) return ""; // hip / valley junction → solid
                found = names[i];
            }
        }
        return found;
    }

    private static Optional<Spec> buildSpec(
            int w, int d, int hx0, int hz0, int hx1, int hz1
    ) {
        if (hx1 < hx0 || hz1 < hz0) return Optional.empty();
        // Hole must be strictly inside (leave at least 1-cell wing).
        if (hx0 < 1 || hz0 < 1 || hx1 >= w - 1 || hz1 >= d - 1) return Optional.empty();
        int holeW = hx1 - hx0 + 1;
        int holeD = hz1 - hz0 + 1;
        if (holeW < 1 || holeD < 1) return Optional.empty();
        int west = hx0;
        int east = w - 1 - hx1;
        int north = hz0;
        int south = d - 1 - hz1;
        int minWing = Math.min(Math.min(west, east), Math.min(north, south));
        if (minWing < 1) return Optional.empty();
        int maxRun = Math.max(0, (minWing - 1));
        // Peak run is floor((wing-1)/1) along the thin axis; use observed max below.
        Spec draft = new Spec(w, d, hx0, hz0, hx1, hz1, Math.max(1, maxRun));
        int observed = 0;
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                if (draft.containsHole(x, z)) continue;
                observed = Math.max(observed, annularRun(draft, x, z));
            }
        }
        int run = Math.max(1, observed);
        return Optional.of(new Spec(w, d, hx0, hz0, hx1, hz1, run));
    }

    private static int[] boundsOf(java.util.Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxZ = Math.max(maxZ, z);
        }
        return new int[]{minX, minZ, maxX, maxZ};
    }

    private static boolean isFilledRect(java.util.Set<Long> cells, int x0, int z0, int x1, int z1) {
        long expect = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        if (cells.size() != expect) return false;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!MassBooleanComposition.inPackRange2(x, z)) return false;
                if (!cells.contains(MassBooleanComposition.pack2(x, z))) return false;
            }
        }
        return true;
    }

    private static boolean maskFillsAabbMinusHole(
            ResolvedFootprint plan,
            int ox0, int oz0, int ox1, int oz1,
            int hx0, int hz0, int hx1, int hz1
    ) {
        for (int x = ox0; x <= ox1; x++) {
            for (int z = oz0; z <= oz1; z++) {
                boolean inHole = x >= hx0 && x <= hx1 && z >= hz0 && z <= hz1;
                boolean solid = plan.contains(x, z);
                if (inHole == solid) return false;
            }
        }
        return true;
    }

    private static int[] findEnclosedRectHole(
            ResolvedFootprint plan, int ox0, int oz0, int ox1, int oz1
    ) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int empty = 0;
        for (int x = ox0; x <= ox1; x++) {
            for (int z = oz0; z <= oz1; z++) {
                if (plan.contains(x, z)) continue;
                empty++;
                minX = Math.min(minX, x);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxZ = Math.max(maxZ, z);
            }
        }
        if (empty == 0 || minX == Integer.MAX_VALUE) return null;
        // Must not touch outer AABB (enclosed courtyard).
        if (minX <= ox0 || minZ <= oz0 || maxX >= ox1 || maxZ >= oz1) return null;
        long expect = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
        if (empty != expect) return null;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (plan.contains(x, z)) return null;
            }
        }
        return new int[]{minX, minZ, maxX, maxZ};
    }
}
