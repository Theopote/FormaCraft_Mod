package com.formacraft.common.generation.component.util;

import java.util.Optional;

/**
 * Rectangular single-courtyard roof height field (Phase 02.4.2.4-D.1 / D.2).
 * <p>
 * Rise at each solid cell is {@code min(distToOuter, distToInnerHole)} with
 * <strong>Chebyshev</strong> inner distance ({@code max(dx,dz)}) so diagonal
 * courtyard corners do not form false valleys (D.2 Task1 / P0-01).
 * Classification: GEOMETRY. Does not rewrite roof_type / materials / authored rise.
 */
public final class CourtyardRectangularRoofGeometry {
    private CourtyardRectangularRoofGeometry() {}

    /** Surface role for material / stair facing (D.2 Task2). */
    public enum SurfaceRole {
        /** Ordinary slope — single uphill facing. */
        SLOPE,
        /** Local ridge / plateau — prefer solid / ridge surface. */
        RIDGE,
        /** Convex hip / multi-uphill junction — solid block, not default stair facing. */
        HIP_CORNER,
        /** Eave strip (run == 0). */
        EAVE
    }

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
     * Wing run: {@code min(dOuter, dInner)} with Chebyshev inner distance.
     * Footprint-local. Returns {@code -1} inside the hole.
     * <p>
     * Inner distance uses {@code max(dx, dz)} against the hole eave frame so that
     * cells on the extended courtyard corner rays are not falsely pulled to run=0
     * (P0-01). Example: hole X=5..10,Z=5..10 at (4,2) → dx=0,dz=2 → dInner=2.
     */
    public static int annularRun(Spec spec, int x, int z) {
        if (spec == null) return 0;
        if (spec.containsHole(x, z)) return -1;
        if (x < 0 || z < 0 || x >= spec.width() || z >= spec.depth()) return 0;
        int dOuter = Math.min(Math.min(x, spec.width() - 1 - x),
                Math.min(z, spec.depth() - 1 - z));
        int dx = 0;
        if (x < spec.holeMinX()) {
            dx = spec.holeMinX() - 1 - x;
        } else if (x > spec.holeMaxX()) {
            dx = x - spec.holeMaxX() - 1;
        }
        int dz = 0;
        if (z < spec.holeMinZ()) {
            dz = spec.holeMinZ() - 1 - z;
        } else if (z > spec.holeMaxZ()) {
            dz = z - spec.holeMaxZ() - 1;
        }
        int dInner = Math.max(dx, dz);
        return Math.min(dOuter, dInner);
    }

    /**
     * Local wing capacity at (x,z): max annular run reachable along this wing's
     * thin axis. Used so off-center / unequal wings can still mark local ridges
     * below the global {@link Spec#maxRun()} (D.2 Task2).
     */
    public static int localRunCap(Spec spec, int x, int z) {
        if (spec == null || spec.containsHole(x, z)) return 0;
        int west = spec.holeMinX();
        int east = spec.width() - 1 - spec.holeMaxX();
        int north = spec.holeMinZ();
        int south = spec.depth() - 1 - spec.holeMaxZ();
        boolean inWest = x < spec.holeMinX();
        boolean inEast = x > spec.holeMaxX();
        boolean inNorth = z < spec.holeMinZ();
        boolean inSouth = z > spec.holeMaxZ();
        int wing;
        if (inWest && !inNorth && !inSouth) {
            wing = west;
        } else if (inEast && !inNorth && !inSouth) {
            wing = east;
        } else if (inNorth && !inWest && !inEast) {
            wing = north;
        } else if (inSouth && !inWest && !inEast) {
            wing = south;
        } else {
            // Corner cell: thinner of the two meeting wings.
            int wx = inWest ? west : (inEast ? east : Math.min(west, east));
            int wz = inNorth ? north : (inSouth ? south : Math.min(north, south));
            wing = Math.min(wx, wz);
        }
        // Both the outer and inner eave are run=0. The ridge lies halfway
        // across the wing, rather than one full wing away from either eave.
        return Math.max(0, (wing - 1) / 2);
    }

    public static SurfaceRole surfaceRole(Spec spec, int x, int z) {
        return surfaceRole(spec, x, z, (nx, nz) -> annularRun(spec, nx, nz));
    }

    /** Classify the actual sampled height field, including profile and voxel rounding. */
    public static SurfaceRole surfaceRole(Spec spec, int x, int z,
            java.util.function.IntBinaryOperator heightAt) {
        int run = annularRun(spec, x, z);
        if (run < 0) return SurfaceRole.EAVE;
        if (run == 0) return SurfaceRole.EAVE;
        int height = heightAt.applyAsInt(x, z);
        int uphill = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            if (heightAt.applyAsInt(x + d[0], z + d[1]) > height) uphill++;
        }
        if (uphill >= 2) return SurfaceRole.HIP_CORNER;
        if (uphill == 0) return SurfaceRole.RIDGE;
        return SurfaceRole.SLOPE;
    }

    /**
     * Cardinal facing toward increasing annular run (uphill / toward ridge).
     * Empty when eave, local ridge, or hip junction (caller must use solid block).
     */
    public static String uphillFacing(Spec spec, int x, int z) {
        return uphillFacing(spec, x, z, (nx, nz) -> annularRun(spec, nx, nz));
    }

    public static String uphillFacing(Spec spec, int x, int z,
            java.util.function.IntBinaryOperator heightAt) {
        if (spec == null) return "";
        SurfaceRole role = surfaceRole(spec, x, z, heightAt);
        if (role != SurfaceRole.SLOPE) return "";
        int height = heightAt.applyAsInt(x, z);
        String found = "";
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        String[] names = {"east", "west", "south", "north"};
        for (int i = 0; i < 4; i++) {
            if (heightAt.applyAsInt(x + dirs[i][0], z + dirs[i][1]) > height) {
                if (!found.isEmpty()) return "";
                found = names[i];
            }
        }
        return found;
    }

    /** True when this cell is a local ridge (no higher 4-neighbor run). */
    public static boolean isLocalRidge(Spec spec, int x, int z) {
        return surfaceRole(spec, x, z) == SurfaceRole.RIDGE;
    }

    private static Optional<Spec> buildSpec(
            int w, int d, int hx0, int hz0, int hx1, int hz1
    ) {
        if (hx1 < hx0 || hz1 < hz0) return Optional.empty();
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
