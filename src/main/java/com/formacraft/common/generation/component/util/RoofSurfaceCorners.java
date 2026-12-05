package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Classifies outer convex corners, inner concave (reflex/valley) corners, and eave boundary
 * from the real bound 2D roof occupancy domain rather than assuming an AABB rectangle.
 *
 * <p>Classification: GEOMETRY.
 */
public final class RoofSurfaceCorners {
    public record Corner(int x, int z, int vertexX, int vertexZ, boolean convex) {}

    private final List<Corner> convexCorners;
    private final List<Corner> concaveCorners;
    private final boolean hasPinchCorner;
    private final boolean simpleRectangle;
    private final int occupiedCellCount;
    private final int eaveCellCount;

    private RoofSurfaceCorners(List<Corner> convexCorners, List<Corner> concaveCorners,
                               boolean hasPinchCorner, boolean simpleRectangle,
                               int occupiedCellCount, int eaveCellCount) {
        this.convexCorners = List.copyOf(convexCorners);
        this.concaveCorners = List.copyOf(concaveCorners);
        this.hasPinchCorner = hasPinchCorner;
        this.simpleRectangle = simpleRectangle;
        this.occupiedCellCount = occupiedCellCount;
        this.eaveCellCount = eaveCellCount;
    }

    public List<Corner> convexCorners() { return convexCorners; }
    public List<Corner> concaveCorners() { return concaveCorners; }
    public boolean hasPinchCorner() { return hasPinchCorner; }
    public boolean isSimpleRectangle() { return simpleRectangle; }
    public int occupiedCellCount() { return occupiedCellCount; }
    public int eaveCellCount() { return eaveCellCount; }

    /**
     * Classify corners of the expanded roof grid [0..width-1] x [0..depth-1] from the bound footprint mask.
     */
    public static RoofSurfaceCorners classify(ComponentFootprintMask footprint, int width, int depth, int overhang) {
        if (width < 1 || depth < 1) {
            return new RoofSurfaceCorners(List.of(), List.of(), false, false, 0, 0);
        }
        boolean[][] occupied = new boolean[width][depth];
        int occCount = 0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                boolean inside = allowsCell(footprint, overhang, x - overhang, z - overhang);
                occupied[x][z] = inside;
                if (inside) occCount++;
            }
        }
        int eaveCount = 0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!occupied[x][z]) continue;
                boolean edge = x == 0 || x == width - 1 || z == 0 || z == depth - 1
                        || !occupied[x - 1][z] || !occupied[x + 1][z]
                        || !occupied[x][z - 1] || !occupied[x][z + 1];
                if (edge) eaveCount++;
            }
        }

        List<Corner> convex = new ArrayList<>();
        List<Corner> concave = new ArrayList<>();
        boolean pinch = false;
        for (int vx = 0; vx <= width; vx++) {
            for (int vz = 0; vz <= depth; vz++) {
                boolean sw = cell(occupied, width, depth, vx - 1, vz - 1);
                boolean se = cell(occupied, width, depth, vx, vz - 1);
                boolean nw = cell(occupied, width, depth, vx - 1, vz);
                boolean ne = cell(occupied, width, depth, vx, vz);
                int count = (sw ? 1 : 0) + (se ? 1 : 0) + (nw ? 1 : 0) + (ne ? 1 : 0);
                if (count == 1) {
                    int cx = (se || ne) ? vx : vx - 1;
                    int cz = (nw || ne) ? vz : vz - 1;
                    convex.add(new Corner(cx, cz, vx, vz, true));
                } else if (count == 3) {
                    int cx = (!se && !ne) ? vx - 1 : (!sw && !nw) ? vx : vx - 1;
                    int cz = (!nw && !ne) ? vz - 1 : (!sw && !se) ? vz : vz - 1;
                    concave.add(new Corner(cx, cz, vx, vz, false));
                } else if (count == 2 && (sw == ne)) {
                    pinch = true;
                }
            }
        }

        boolean footprintRect = footprint == null || footprint.isFullyRectangular();
        boolean simpleRect = footprintRect
                && occCount == width * depth
                && convex.size() == 4
                && concave.isEmpty()
                && !pinch;
        return new RoofSurfaceCorners(convex, concave, pinch, simpleRect, occCount, eaveCount);
    }

    private static boolean cell(boolean[][] occupied, int width, int depth, int x, int z) {
        return x >= 0 && x < width && z >= 0 && z < depth && occupied[x][z];
    }

    private static boolean allowsCell(ComponentFootprintMask footprint, int overhang, int rx, int rz) {
        return footprint == null || footprint.shouldPlaceRoof(rx, rz, overhang);
    }
}
