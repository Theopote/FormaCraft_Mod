package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inner/outer roof edge extraction from real coverable domains (Phase 02.4.2.4-A/B Task B).
 * <p>
 * Normals always point from solid roof cover toward adjacent empty space.
 * Classification: GEOMETRY. Read-only — does not authorize eave writes.
 */
public final class CourtyardRoofBoundary {
    private CourtyardRoofBoundary() {}

    public enum EdgeType {
        OUTER_EAVE,
        INNER_EAVE,
        CONCAVE_EDGE,
        CONVEX_EDGE,
        SHARED_ROOF_EDGE,
        PROTECTED_OPENING_EDGE
    }

    public record EdgeCell(
            String ownerHostId,
            String hostIdentity,
            long pack2,
            EdgeType type,
            int normalDx,
            int normalDz,
            long adjacentCell,
            int segmentId,
            boolean complete
    ) {
        public EdgeCell {
            ownerHostId = ownerHostId == null ? "" : ownerHostId;
            hostIdentity = hostIdentity == null ? ownerHostId : hostIdentity;
            type = type == null ? EdgeType.OUTER_EAVE : type;
        }
    }

    public record Analysis(
            String hostId,
            List<EdgeCell> edges,
            List<List<Long>> segments,
            CourtyardRoofDomain.Completeness completeness,
            String detail
    ) {
        public Analysis {
            hostId = hostId == null ? "" : hostId;
            edges = edges == null ? List.of() : List.copyOf(edges);
            List<List<Long>> segs = new ArrayList<>();
            if (segments != null) {
                for (List<Long> s : segments) {
                    segs.add(s == null ? List.of() : List.copyOf(s));
                }
            }
            segments = List.copyOf(segs);
            completeness = completeness == null
                    ? CourtyardRoofDomain.Completeness.INCOMPLETE : completeness;
            detail = detail == null ? "" : detail;
        }
    }

    public static Analysis extract(CourtyardRoofDomain.Analysis domain) {
        if (domain == null) {
            return new Analysis("", List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.MISSING_DOMAIN, "null_domain");
        }
        if (domain.completeness() == CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED) {
            return new Analysis(domain.hostId(), List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, "budget");
        }
        if (domain.unionCoverable().isEmpty()) {
            return new Analysis(domain.hostId(), List.of(), List.of(),
                    domain.completeness() == CourtyardRoofDomain.Completeness.EMPTY_MASK
                            ? CourtyardRoofDomain.Completeness.EMPTY_MASK
                            : CourtyardRoofDomain.Completeness.INCOMPLETE,
                    "empty_cover");
        }
        return extract(
                domain.hostId(),
                domain.unionCoverable(),
                domain.enclosedCourtyardCells(),
                domain.exteriorRecessCells(),
                domain.openToSkyCells(),
                Set.of());
    }

    public static Analysis extract(
            String hostId,
            Set<Long> coverable,
            Set<Long> courtyard,
            Set<Long> exteriorRecess,
            Set<Long> openToSky,
            Set<Long> sharedRoofEdge
    ) {
        Set<Long> cover = coverable == null ? Set.of() : coverable;
        if (cover.isEmpty()) {
            return new Analysis(hostId, List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.EMPTY_MASK, "empty_cover");
        }
        Set<Long> yard = courtyard == null ? Set.of() : courtyard;
        Set<Long> recess = exteriorRecess == null ? Set.of() : exteriorRecess;
        Set<Long> sky = openToSky == null ? Set.of() : openToSky;
        Set<Long> shared = sharedRoofEdge == null ? Set.of() : sharedRoofEdge;

        List<EdgeCell> edges = new ArrayList<>();
        Map<Long, List<int[]>> normalsByCell = new HashMap<>();

        for (long k : cover) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                long adj;
                boolean missing;
                if (!MassBooleanComposition.inPackRange2(nx, nz)) {
                    adj = -1L;
                    missing = true;
                } else {
                    adj = MassBooleanComposition.pack2(nx, nz);
                    missing = !cover.contains(adj);
                }
                if (!missing) continue;

                EdgeType type;
                if (shared.contains(k)) {
                    type = EdgeType.SHARED_ROOF_EDGE;
                } else if (adj >= 0 && sky.contains(adj) && !yard.contains(adj) && !recess.contains(adj)) {
                    type = EdgeType.PROTECTED_OPENING_EDGE;
                } else if (adj >= 0 && yard.contains(adj)) {
                    type = EdgeType.INNER_EAVE;
                } else if (adj >= 0 && recess.contains(adj)) {
                    type = isConcaveCorner(cover, x, z, d[0], d[1])
                            ? EdgeType.CONCAVE_EDGE : EdgeType.OUTER_EAVE;
                } else if (isConcaveCorner(cover, x, z, d[0], d[1])) {
                    type = EdgeType.CONCAVE_EDGE;
                } else if (isConvexCorner(cover, x, z)) {
                    type = EdgeType.CONVEX_EDGE;
                } else {
                    type = EdgeType.OUTER_EAVE;
                }

                edges.add(new EdgeCell(
                        hostId, hostId, k, type, d[0], d[1], adj, -1, true));
                normalsByCell.computeIfAbsent(k, kk -> new ArrayList<>()).add(d);
            }
        }

        // Continuous boundary fragments along the cover perimeter.
        List<List<Long>> segments = traceSegments(cover);
        Map<Long, Integer> segOf = new HashMap<>();
        for (int i = 0; i < segments.size(); i++) {
            for (long k : segments.get(i)) segOf.put(k, i);
        }
        List<EdgeCell> labeled = new ArrayList<>(edges.size());
        for (EdgeCell e : edges) {
            int sid = segOf.getOrDefault(e.pack2(), -1);
            labeled.add(new EdgeCell(
                    e.ownerHostId(), e.hostIdentity(), e.pack2(), e.type(),
                    e.normalDx(), e.normalDz(), e.adjacentCell(), sid, sid >= 0));
        }

        long inner = labeled.stream().filter(e -> e.type() == EdgeType.INNER_EAVE).count();
        long outer = labeled.stream().filter(e -> e.type() == EdgeType.OUTER_EAVE
                || e.type() == EdgeType.CONVEX_EDGE || e.type() == EdgeType.CONCAVE_EDGE).count();
        return new Analysis(
                hostId,
                labeled,
                segments,
                CourtyardRoofDomain.Completeness.COMPLETE,
                "edges=" + labeled.size()
                        + ";segments=" + segments.size()
                        + ";inner=" + inner
                        + ";outer=" + outer
                        + ";normals=" + normalsByCell.size());
    }

    /** True when the empty direction sits in a reflex (concave) plan corner. */
    static boolean isConcaveCorner(Set<Long> cover, int x, int z, int ndx, int ndz) {
        // Rotate normal ±90°; if both tangential neighbors are solid, empty notch is concave.
        int tx = -ndz, tz = ndx;
        int ux = ndz, uz = -ndx;
        return solid(cover, x + tx, z + tz) && solid(cover, x + ux, z + uz);
    }

    static boolean isConvexCorner(Set<Long> cover, int x, int z) {
        int solidN = 0;
        for (int[] d : DIRS) {
            if (solid(cover, x + d[0], z + d[1])) solidN++;
        }
        return solidN == 2
                && !(solid(cover, x + 1, z) && solid(cover, x - 1, z))
                && !(solid(cover, x, z + 1) && solid(cover, x, z - 1));
    }

    private static boolean solid(Set<Long> cover, int x, int z) {
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        return cover.contains(MassBooleanComposition.pack2(x, z));
    }

    private static List<List<Long>> traceSegments(Set<Long> cover) {
        Set<Long> perimeter = CourtyardRoofDomain.boundaryOf(cover);
        List<List<Long>> out = new ArrayList<>();
        HashSet<Long> remaining = new HashSet<>(perimeter);
        while (!remaining.isEmpty()) {
            long seed = remaining.iterator().next();
            ArrayList<Long> seg = new ArrayList<>();
            ArrayList<Long> q = new ArrayList<>();
            remaining.remove(seed);
            q.add(seed);
            seg.add(seed);
            while (!q.isEmpty()) {
                long k = q.remove(q.size() - 1);
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int[] d : DIRS) {
                    int nx = x + d[0], nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long nk = MassBooleanComposition.pack2(nx, nz);
                    if (!remaining.remove(nk)) continue;
                    seg.add(nk);
                    q.add(nk);
                }
            }
            out.add(List.copyOf(seg));
        }
        return out;
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
}
