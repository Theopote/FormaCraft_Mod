package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Directed inner/outer roof edge extraction (Phase 02.4.2.4-C Task C3).
 * <p>
 * Boundaries are ordered directed unit edges (not DFS-connected boundary cells).
 * One-cell-thick courtyard rings produce independent inner and outer rings.
 * Straight edges are never labeled CONCAVE; corners use consecutive-edge turn.
 * Classification: GEOMETRY. Read-only — does not authorize eave writes.
 */
public final class CourtyardRoofBoundary {
    private CourtyardRoofBoundary() {}

    public static final int MAX_EDGES = 200_000;

    public enum EdgeType {
        OUTER_EAVE,
        INNER_EAVE,
        CONCAVE_EDGE,
        CONVEX_EDGE,
        SHARED_ROOF_EDGE,
        PROTECTED_OPENING_EDGE
    }

    public enum AdjacentSpace {
        EXTERIOR,
        COURTYARD,
        EXTERIOR_RECESS,
        OPEN_TO_SKY,
        COVERED_VOID,
        SHARED_ROOF,
        UNKNOWN
    }

    /**
     * Directed unit edge along the solid/empty interface.
     * Walk direction keeps solid on the left; {@code normal*} points into empty space.
     */
    public record DirectedEdge(
            String regionId,
            String hostId,
            int elevationY,
            int startX,
            int startZ,
            int endX,
            int endZ,
            int normalDx,
            int normalDz,
            long solidCell,
            long adjacentCell,
            AdjacentSpace adjacentSpace,
            EdgeType type,
            int ringId,
            int segmentId,
            boolean complete
    ) {
        public DirectedEdge {
            regionId = regionId == null ? "" : regionId;
            hostId = hostId == null ? "" : hostId;
            type = type == null ? EdgeType.OUTER_EAVE : type;
            adjacentSpace = adjacentSpace == null ? AdjacentSpace.UNKNOWN : adjacentSpace;
        }
    }

    /** Compat cell view derived from directed edges (one entry per solid-face). */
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
            List<DirectedEdge> directedEdges,
            List<List<DirectedEdge>> rings,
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
            directedEdges = directedEdges == null ? List.of() : List.copyOf(directedEdges);
            List<List<DirectedEdge>> rs = new ArrayList<>();
            if (rings != null) {
                for (List<DirectedEdge> r : rings) {
                    rs.add(r == null ? List.of() : List.copyOf(r));
                }
            }
            rings = List.copyOf(rs);
            completeness = completeness == null
                    ? CourtyardRoofDomain.Completeness.INCOMPLETE : completeness;
            detail = detail == null ? "" : detail;
        }

        /** Compat ctor without directed rings. */
        public Analysis(
                String hostId,
                List<EdgeCell> edges,
                List<List<Long>> segments,
                CourtyardRoofDomain.Completeness completeness,
                String detail
        ) {
            this(hostId, edges, segments, List.of(), List.of(), completeness, detail);
        }
    }

    public static Analysis extract(CourtyardRoofDomain.Analysis domain) {
        if (domain == null) {
            return new Analysis("", List.of(), List.of(), List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.MISSING_DOMAIN, "null_domain");
        }
        if (domain.completeness() == CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED) {
            return new Analysis(domain.hostId(), List.of(), List.of(), List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, "budget");
        }
        if (domain.unionCoverable().isEmpty()) {
            return new Analysis(domain.hostId(), List.of(), List.of(), List.of(), List.of(),
                    domain.completeness() == CourtyardRoofDomain.Completeness.EMPTY_MASK
                            ? CourtyardRoofDomain.Completeness.EMPTY_MASK
                            : CourtyardRoofDomain.Completeness.INCOMPLETE,
                    "empty_cover");
        }
        // Prefer per-band extraction so multi-elevation roofs stay separated.
        if (domain.bands() != null && !domain.bands().isEmpty()) {
            List<DirectedEdge> all = new ArrayList<>();
            List<List<DirectedEdge>> allRings = new ArrayList<>();
            List<EdgeCell> cells = new ArrayList<>();
            List<List<Long>> segs = new ArrayList<>();
            int ringBase = 0;
            for (CourtyardRoofDomain.CoverBand band : domain.bands()) {
                if (band == null || band.coverableCells().isEmpty()) continue;
                Analysis part = extractDirected(
                        domain.hostId(),
                        band.regionId(),
                        band.elevationY(),
                        band.coverableCells(),
                        domain.enclosedCourtyardCells(),
                        domain.exteriorRecessCells(),
                        domain.openToSkyCells(),
                        coveredCells(domain),
                        Set.of(),
                        ringBase);
                if (part.completeness() == CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED) {
                    return part;
                }
                all.addAll(part.directedEdges());
                allRings.addAll(part.rings());
                cells.addAll(part.edges());
                segs.addAll(part.segments());
                ringBase += part.rings().size();
            }
            return summarize(domain.hostId(), cells, segs, all, allRings);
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
        return extractDirected(hostId, "", 0, coverable, courtyard, exteriorRecess,
                openToSky, Set.of(), sharedRoofEdge, 0);
    }

    static Analysis extractDirected(
            String hostId,
            String regionId,
            int elevationY,
            Set<Long> coverable,
            Set<Long> courtyard,
            Set<Long> exteriorRecess,
            Set<Long> openToSky,
            Set<Long> coveredVoid,
            Set<Long> sharedRoofEdge,
            int ringIdBase
    ) {
        Set<Long> cover = coverable == null ? Set.of() : coverable;
        if (cover.isEmpty()) {
            return new Analysis(hostId, List.of(), List.of(), List.of(), List.of(),
                    CourtyardRoofDomain.Completeness.EMPTY_MASK, "empty_cover");
        }
        Set<Long> yard = courtyard == null ? Set.of() : courtyard;
        Set<Long> recess = exteriorRecess == null ? Set.of() : exteriorRecess;
        Set<Long> sky = openToSky == null ? Set.of() : openToSky;
        Set<Long> covered = coveredVoid == null ? Set.of() : coveredVoid;
        Set<Long> shared = sharedRoofEdge == null ? Set.of() : sharedRoofEdge;

        // Directed half-edges keyed by start/end vertices.
        Map<VKey, DirectedEdge> byKey = new HashMap<>();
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

                // Walk direction: solid on left → rotate normal CCW 90°.
                int wdx = -d[1];
                int wdz = d[0];
                int sx;
                int sz;
                int ex;
                int ez;
                // Edge sits on the face of cell (x,z) toward empty; start/end in vertex coords.
                if (d[0] == 1) { // east face
                    sx = x + 1; sz = z; ex = x + 1; ez = z + 1;
                } else if (d[0] == -1) { // west
                    sx = x; sz = z + 1; ex = x; ez = z;
                } else if (d[1] == 1) { // south (+z)
                    sx = x + 1; sz = z + 1; ex = x; ez = z + 1;
                } else { // north (-z)
                    sx = x; sz = z; ex = x + 1; ez = z;
                }
                // Ensure start→end matches walk direction (wdx,wdz).
                if (ex - sx != wdx || ez - sz != wdz) {
                    int ts = sx; int tsz = sz;
                    sx = ex; sz = ez;
                    ex = ts; ez = tsz;
                }

                AdjacentSpace space = classifyAdjacent(adj, yard, recess, sky, covered, shared, k);
                EdgeType baseType = typeForSpace(space);
                DirectedEdge edge = new DirectedEdge(
                        regionId, hostId, elevationY,
                        sx, sz, ex, ez,
                        d[0], d[1], k, adj, space, baseType,
                        -1, -1, true);
                byKey.put(new VKey(sx, sz, ex, ez), edge);
                if (byKey.size() > MAX_EDGES) {
                    return new Analysis(hostId, List.of(), List.of(), List.of(), List.of(),
                            CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, "edge_budget");
                }
            }
        }

        // Trace rings by following next edge with solid-on-left.
        List<List<DirectedEdge>> rings = new ArrayList<>();
        HashSet<VKey> unused = new HashSet<>(byKey.keySet());
        int ringId = ringIdBase;
        while (!unused.isEmpty()) {
            VKey seedKey = unused.iterator().next();
            DirectedEdge seed = byKey.get(seedKey);
            ArrayList<DirectedEdge> ring = new ArrayList<>();
            DirectedEdge cur = seed;
            HashSet<VKey> seen = new HashSet<>();
            while (cur != null) {
                VKey ck = new VKey(cur.startX(), cur.startZ(), cur.endX(), cur.endZ());
                if (!seen.add(ck)) break;
                unused.remove(ck);
                ring.add(cur);
                DirectedEdge next = nextEdge(cur, byKey);
                if (next == null) break;
                VKey nk = new VKey(next.startX(), next.startZ(), next.endX(), next.endZ());
                if (nk.equals(seedKey) && ring.size() > 1) {
                    break; // closed
                }
                cur = next;
                if (ring.size() > MAX_EDGES) {
                    return new Analysis(hostId, List.of(), List.of(), List.of(), List.of(),
                            CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, "ring_budget");
                }
            }
            if (!ring.isEmpty()) {
                rings.add(labelRing(ring, ringId++));
            }
        }

        // Segment ids: consecutive equal-type collinear runs within each ring.
        List<DirectedEdge> labeled = new ArrayList<>();
        List<List<Long>> cellSegments = new ArrayList<>();
        List<EdgeCell> edgeCells = new ArrayList<>();
        int segCounter = 0;
        for (List<DirectedEdge> ring : rings) {
            int i = 0;
            while (i < ring.size()) {
                DirectedEdge a = ring.get(i);
                int j = i + 1;
                while (j < ring.size() && collinearSameType(a, ring.get(j))) {
                    j++;
                }
                int segId = segCounter++;
                ArrayList<Long> segCells = new ArrayList<>();
                for (int k = i; k < j; k++) {
                    DirectedEdge e = ring.get(k);
                    DirectedEdge withSeg = withIds(e, e.ringId(), segId);
                    // Corner classification from turn at vertex between prev and this.
                    DirectedEdge prev = ring.get((k - 1 + ring.size()) % ring.size());
                    EdgeType cornerType = cornerType(prev, withSeg);
                    DirectedEdge finalE = cornerType == withSeg.type()
                            ? withSeg
                            : new DirectedEdge(
                            withSeg.regionId(), withSeg.hostId(), withSeg.elevationY(),
                            withSeg.startX(), withSeg.startZ(), withSeg.endX(), withSeg.endZ(),
                            withSeg.normalDx(), withSeg.normalDz(),
                            withSeg.solidCell(), withSeg.adjacentCell(),
                            withSeg.adjacentSpace(), cornerType,
                            withSeg.ringId(), withSeg.segmentId(), withSeg.complete());
                    labeled.add(finalE);
                    segCells.add(finalE.solidCell());
                    edgeCells.add(new EdgeCell(
                            hostId, hostId, finalE.solidCell(), finalE.type(),
                            finalE.normalDx(), finalE.normalDz(), finalE.adjacentCell(),
                            finalE.segmentId(), true));
                }
                cellSegments.add(List.copyOf(new LinkedHashSet<>(segCells)));
                i = j;
            }
        }

        return summarize(hostId, edgeCells, cellSegments, labeled, rings);
    }

    private static Analysis summarize(
            String hostId,
            List<EdgeCell> edgeCells,
            List<List<Long>> cellSegments,
            List<DirectedEdge> labeled,
            List<List<DirectedEdge>> rings
    ) {
        long inner = labeled.stream().filter(e -> e.type() == EdgeType.INNER_EAVE).count();
        long outer = labeled.stream().filter(e ->
                e.type() == EdgeType.OUTER_EAVE
                        || e.type() == EdgeType.CONVEX_EDGE
                        || e.type() == EdgeType.CONCAVE_EDGE).count();
        return new Analysis(
                hostId,
                edgeCells,
                cellSegments,
                labeled,
                rings,
                CourtyardRoofDomain.Completeness.COMPLETE,
                "edges=" + labeled.size()
                        + ";rings=" + rings.size()
                        + ";segments=" + cellSegments.size()
                        + ";inner=" + inner
                        + ";outer=" + outer);
    }

    private static Set<Long> coveredCells(CourtyardRoofDomain.Analysis domain) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        if (domain == null) return out;
        for (var v : domain.voids()) {
            if (v == null) continue;
            String sky = v.skyPolicy() == null ? "" : v.skyPolicy().toUpperCase();
            if (sky.contains("COVERED") || sky.equals("CLOSED") || sky.equals("ROOFED")) {
                out.addAll(v.cells());
            }
        }
        return out;
    }

    private static AdjacentSpace classifyAdjacent(
            long adj,
            Set<Long> yard,
            Set<Long> recess,
            Set<Long> sky,
            Set<Long> covered,
            Set<Long> shared,
            long solid
    ) {
        if (shared.contains(solid)) return AdjacentSpace.SHARED_ROOF;
        if (adj < 0) return AdjacentSpace.EXTERIOR;
        if (covered.contains(adj)) return AdjacentSpace.COVERED_VOID;
        if (yard.contains(adj) || sky.contains(adj)) {
            return sky.contains(adj) && !yard.contains(adj)
                    ? AdjacentSpace.OPEN_TO_SKY : AdjacentSpace.COURTYARD;
        }
        if (recess.contains(adj)) return AdjacentSpace.EXTERIOR_RECESS;
        return AdjacentSpace.EXTERIOR;
    }

    private static EdgeType typeForSpace(AdjacentSpace space) {
        return switch (space) {
            case COURTYARD, OPEN_TO_SKY -> EdgeType.INNER_EAVE;
            case COVERED_VOID -> EdgeType.PROTECTED_OPENING_EDGE;
            case SHARED_ROOF -> EdgeType.SHARED_ROOF_EDGE;
            case EXTERIOR_RECESS -> EdgeType.OUTER_EAVE;
            case EXTERIOR, UNKNOWN -> EdgeType.OUTER_EAVE;
        };
    }

    private record VKey(int sx, int sz, int ex, int ez) {}

    private static DirectedEdge nextEdge(DirectedEdge cur, Map<VKey, DirectedEdge> byKey) {
        int x = cur.endX();
        int z = cur.endZ();
        int dx = cur.endX() - cur.startX();
        int dz = cur.endZ() - cur.startZ();
        // Prefer left turn, then straight, then right (solid stays on left).
        int[][] turns = {
                {-dz, dx},   // left
                {dx, dz},    // straight
                {dz, -dx}    // right
        };
        for (int[] t : turns) {
            DirectedEdge next = byKey.get(new VKey(x, z, x + t[0], z + t[1]));
            if (next != null) return next;
        }
        return null;
    }

    private static List<DirectedEdge> labelRing(List<DirectedEdge> ring, int ringId) {
        List<DirectedEdge> out = new ArrayList<>(ring.size());
        for (DirectedEdge e : ring) {
            out.add(withIds(e, ringId, e.segmentId()));
        }
        return out;
    }

    private static DirectedEdge withIds(DirectedEdge e, int ringId, int segId) {
        return new DirectedEdge(
                e.regionId(), e.hostId(), e.elevationY(),
                e.startX(), e.startZ(), e.endX(), e.endZ(),
                e.normalDx(), e.normalDz(), e.solidCell(), e.adjacentCell(),
                e.adjacentSpace(), e.type(), ringId, segId, e.complete());
    }

    private static boolean collinearSameType(DirectedEdge a, DirectedEdge b) {
        if (a.type() != b.type()) return false;
        int adx = a.endX() - a.startX();
        int adz = a.endZ() - a.startZ();
        int bdx = b.endX() - b.startX();
        int bdz = b.endZ() - b.startZ();
        return adx == bdx && adz == bdz;
    }

    /**
     * Turn at vertex between prev→cur. Positive cross = left (convex outer / concave inner
     * depending on ring); we label CONVEX/CONCAVE only at actual turns, never on straight runs.
     */
    static EdgeType cornerType(DirectedEdge prev, DirectedEdge cur) {
        int pdx = prev.endX() - prev.startX();
        int pdz = prev.endZ() - prev.startZ();
        int cdx = cur.endX() - cur.startX();
        int cdz = cur.endZ() - cur.startZ();
        int cross = pdx * cdz - pdz * cdx;
        if (cross == 0) {
            // Straight — keep space-derived type (OUTER/INNER), never CONCAVE.
            return cur.type() == EdgeType.CONCAVE_EDGE || cur.type() == EdgeType.CONVEX_EDGE
                    ? (cur.adjacentSpace() == AdjacentSpace.COURTYARD
                    || cur.adjacentSpace() == AdjacentSpace.OPEN_TO_SKY
                    ? EdgeType.INNER_EAVE : EdgeType.OUTER_EAVE)
                    : cur.type();
        }
        // With solid-on-left walking: left turn (cross>0) is convex corner of the solid;
        // right turn (cross<0) is concave notch of the solid.
        if (cross > 0) return EdgeType.CONVEX_EDGE;
        return EdgeType.CONCAVE_EDGE;
    }

    /** @deprecated neighbor heuristic — kept for CE06 negative regression of old behavior. */
    @Deprecated
    static boolean isConcaveCorner(Set<Long> cover, int x, int z, int ndx, int ndz) {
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

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
}
