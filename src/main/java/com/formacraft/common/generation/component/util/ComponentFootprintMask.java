package com.formacraft.common.generation.component.util;

import com.formacraft.common.compiler.semantic.SemanticComponent;

import java.util.Map;

/**
 * Thin adapter over {@link ResolvedFootprint} for roof / seam / coverage consumers.
 * Plan occupancy authority lives in ResolvedFootprint — do not re-derive courtyard geometry here.
 */
public final class ComponentFootprintMask {

    private final ResolvedFootprint footprint;

    private ComponentFootprintMask(ResolvedFootprint footprint) {
        this.footprint = footprint;
    }

    public static ComponentFootprintMask from(SemanticComponent semantic, Map<String, Object> params, int width, int depth) {
        ResolvedFootprint explicit = tryExplicitRoofMask(semantic, params, width, depth);
        if (explicit != null) return new ComponentFootprintMask(explicit);
        return new ComponentFootprintMask(ResolvedFootprint.resolve(semantic, params, width, depth));
    }

    /**
     * Roof foundation injects local pack2 occupancy via roof_region_mask / roof_opening_mask.
     * Status {@code VALID_EMPTY} means a computed empty support (courtyard/void) — not ABSENT.
     * ABSENT (no key / no status) falls through to ordinary footprint resolve.
     */
    @SuppressWarnings("unchecked")
    private static ResolvedFootprint tryExplicitRoofMask(SemanticComponent semantic, Map<String, Object> params, int width, int depth) {
        if (params == null) return null;
        Object status = params.get("roof_region_mask_status");
        String st = status == null ? "" : String.valueOf(status).trim();
        Object raw = params.get("roof_region_mask");
        java.util.LinkedHashSet<Long> holes = new java.util.LinkedHashSet<>();
        Object holeRaw = params.get("roof_opening_mask");
        if (holeRaw instanceof java.util.Collection<?> hc) {
            for (Object o : hc) {
                if (o instanceof Number n) holes.add(n.longValue());
            }
        }
        if ("VALID_EMPTY".equalsIgnoreCase(st)) {
            // Explicit empty — do not fall back to rectangular resolve.
            return ResolvedFootprint.fromExplicitMask(width, depth, java.util.Set.of(), holes,
                    ResolvedFootprint.resolve(semantic,params,width,depth).shape());
        }
        if (!(raw instanceof java.util.Collection<?> col) || col.isEmpty()) return null;
        java.util.LinkedHashSet<Long> mask = new java.util.LinkedHashSet<>();
        for (Object o : col) {
            if (o instanceof Number n) mask.add(n.longValue());
            else if (o instanceof Map<?, ?> m) {
                int x = ((Number) m.get("x")).intValue();
                int z = ((Number) m.get("z")).intValue();
                if (MassBooleanComposition.inPackRange2(x, z)) mask.add(MassBooleanComposition.pack2(x, z));
            }
        }
        if (mask.isEmpty()) {
            // Empty collection without VALID_EMPTY status → treat as ABSENT (legacy).
            return null;
        }
        return ResolvedFootprint.fromExplicitMask(width, depth, mask, holes,
                ResolvedFootprint.resolve(semantic,params,width,depth).shape());
    }

    public ResolvedFootprint footprint() {
        return footprint;
    }

    public boolean contains(int x, int z) {
        return footprint.contains(x, z);
    }

    public boolean isCourtyardHole(int x, int z) {
        return footprint.isCourtyardHole(x, z);
    }

    /** True when every cell in the width×depth AABB is occupied (gable seal prerequisite). */
    public boolean isFullyRectangular() {
        for (int x = 0; x < footprint.width(); x++) {
            for (int z = 0; z < footprint.depth(); z++) {
                if (!contains(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Occupied cell plus outward normal toward an empty neighbor. */
    public record BoundaryEdge(int x, int z, int outwardDx, int outwardDz, boolean courtyard) {}

    /**
     * Collect 4-neighbor boundary edges. Courtyard = empty neighbor still inside AABB;
     * exterior = empty neighbor outside AABB or outside footprint at the bbox perimeter.
     */
    public java.util.List<BoundaryEdge> boundaryEdges() {
        var out = new java.util.ArrayList<BoundaryEdge>();
        int width = footprint.width();
        int depth = footprint.depth();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (!contains(x, z)) {
                    continue;
                }
                for (int[] d : dirs) {
                    int nx = x + d[0];
                    int nz = z + d[1];
                    boolean insideAabb = nx >= 0 && nz >= 0 && nx < width && nz < depth;
                    if (insideAabb && contains(nx, nz)) {
                        continue;
                    }
                    boolean courtyard = insideAabb;
                    out.add(new BoundaryEdge(x, z, d[0], d[1], courtyard));
                }
            }
        }
        return out;
    }

    public java.util.List<BoundaryEdge> exteriorEdgeCells() {
        return boundaryEdges().stream().filter(e -> !e.courtyard()).toList();
    }

    public java.util.List<BoundaryEdge> courtyardEdgeCells() {
        return boundaryEdges().stream().filter(BoundaryEdge::courtyard).toList();
    }

    /**
     * 屋顶是否应落在此 mass 局部坐标（含合法飞檐外挑）。
     */
    public boolean shouldPlaceRoof(int localX, int localZ, int overhang) {
        if (contains(localX, localZ)) {
            return true;
        }
        if (overhang <= 0) {
            return false;
        }
        for (int ring = 1; ring <= overhang; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    int fx = localX - dx;
                    int fz = localZ - dz;
                    if (!contains(fx, fz) || !isExteriorCell(fx, fz)) {
                        continue;
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isExteriorCell(int x, int z) {
        if (!contains(x, z)) {
            return false;
        }
        return !contains(x + 1, z) || !contains(x - 1, z) || !contains(x, z + 1) || !contains(x, z - 1);
    }
}
