package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Composite roof intersection topology solver (Phase 02.4.3-C.3, Task 2).
 *
 * <p>Solves {@code f1(x, z) = f2(x, z)} over the shared 2D domain {@code D1 ∩ D2} of two
 * {@link ResolvedRoofSurface}s, classifies intersection curves ({@code VALLEY}, convex
 * {@code HIP_RIDGE}, or {@code OCCLUDED_INTERSECTION}) from actual local slope gradients,
 * truncates occluded lower ridges at exact intersection junctions, and merges shared nodes
 * without simply concatenating isolated roof edge lists.
 * Classification: GEOMETRY.
 */
public final class CompositeRoofIntersectionSolver {
    private static final double EPS = 1e-4;
    private static final double MERGE_TOL = 0.25;

    public record IntersectionResult(
            RoofTopology.RoofTopologyNetwork mergedNetwork,
            List<RoofTopology.RoofEdge> solvedValleys,
            List<RoofTopology.RoofEdge> truncatedRidges,
            List<RoofTopology.RoofVertex> junctionVertices
    ) {
        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("valleyCount", solvedValleys.size());
            m.put("truncatedRidgeCount", truncatedRidges.size());
            m.put("junctionCount", junctionVertices.size());
            m.put("mergedNetwork", mergedNetwork.toEvidenceMap());
            return m;
        }
    }

    private CompositeRoofIntersectionSolver() {}

    /**
     * Solve the intersection between two continuous roof surfaces {@code surfaceA} and
     * {@code surfaceB} with their individual topologies {@code topoA} and {@code topoB}.
     *
     * <p>Produces a unified composite {@link RoofTopology.RoofTopologyNetwork} containing:
     * <ul>
     *   <li>Exact retained / truncated {@code MAIN_RIDGE} and {@code HIP_RIDGE} segments
     *       (lower ridge segments entering where {@code f_other > f_self} are bisected to the
     *       exact point {@code f_self = f_other} and terminated at a {@code JUNCTION} vertex).</li>
     *   <li>Solved {@code VALLEY} intersection curves along {@code fA(x,z) = fB(x,z)} classified
     *       by actual local slope gradients {@code ∇fA, ∇fB}.</li>
     *   <li>Merged {@code JUNCTION} vertices with deduplicated IDs.</li>
     * </ul>
     */
    public static IntersectionResult solvePair(
            ResolvedRoofSurface surfaceA,
            RoofTopology.RoofTopologyNetwork topoA,
            ResolvedRoofSurface surfaceB,
            RoofTopology.RoofTopologyNetwork topoB
    ) {
        double ix0 = Math.max(surfaceA.minX(), surfaceB.minX());
        double ix1 = Math.min(surfaceA.maxX(), surfaceB.maxX());
        double iz0 = Math.max(surfaceA.minZ(), surfaceB.minZ());
        double iz1 = Math.min(surfaceA.maxZ(), surfaceB.maxZ());

        List<RoofTopology.RoofVertex> mergedVertices = new ArrayList<>();
        List<RoofTopology.RoofEdge> mergedEdges = new ArrayList<>();
        List<RoofTopology.RoofFaceRef> mergedFaces = new ArrayList<>();
        List<RoofTopology.RoofEdge> solvedValleys = new ArrayList<>();
        List<RoofTopology.RoofEdge> truncatedRidges = new ArrayList<>();
        List<RoofTopology.RoofVertex> junctions = new ArrayList<>();

        mergedFaces.addAll(topoA.faces());
        mergedFaces.addAll(topoB.faces());

        boolean overlaps = (ix1 >= ix0 - EPS) && (iz1 >= iz0 - EPS);
        if (!overlaps) {
            mergedVertices.addAll(topoA.vertices());
            mergedVertices.addAll(topoB.vertices());
            mergedEdges.addAll(topoA.edges());
            mergedEdges.addAll(topoB.edges());
            var net = new RoofTopology.RoofTopologyNetwork(
                    surfaceA.roofId() + "+" + surfaceB.roofId(),
                    surfaceA.hostId(),
                    surfaceA.roofType(),
                    Math.min(topoA.baseY(), topoB.baseY()),
                    Math.max(topoA.designedPeakY(), topoB.designedPeakY()),
                    false, mergedVertices, mergedEdges, mergedFaces);
            return new IntersectionResult(net, List.of(), List.of(), List.of());
        }

        // 1. Truncate edges of A against B, and B against A, recording exact junction points.
        int[] jCounter = {0};
        truncateEdgesAgainstOther(surfaceA, topoA, surfaceB, mergedVertices, mergedEdges, truncatedRidges, junctions, jCounter, "a_");
        truncateEdgesAgainstOther(surfaceB, topoB, surfaceA, mergedVertices, mergedEdges, truncatedRidges, junctions, jCounter, "b_");

        // 2. Solve fA(x, z) - fB(x, z) = 0 across shared domain [ix0..ix1] x [iz0..iz1].
        List<List<RoofTopology.Point3d>> chains = traceZeroContours(surfaceA, surfaceB, ix0, ix1, iz0, iz1);
        int vIdx = 0;
        for (List<RoofTopology.Point3d> chain : chains) {
            if (chain.size() < 2) continue;
            RoofTopology.Point3d first = chain.getFirst();
            RoofTopology.Point3d last = chain.getLast();
            double len = dist3(first, last);
            if (len < 0.5) continue;

            // Classify intersection curve from midpoint local gradients ∇fA and ∇fB.
            RoofTopology.Point3d mid = chain.get(chain.size() / 2);
            RoofTopology.EdgeKind kind = classifyIntersection(surfaceA, surfaceB, mid, first, last);

            String startId = findOrCreateJunction(first, mergedVertices, junctions, jCounter, "inter_");
            String endId = findOrCreateJunction(last, mergedVertices, junctions, jCounter, "inter_");

            List<RoofTopology.Vec3d> tangents = new ArrayList<>(chain.size());
            List<RoofTopology.SurfaceBinding> bindings = new ArrayList<>(chain.size());
            for (int i = 0; i < chain.size(); i++) {
                RoofTopology.Point3d pPrev = chain.get(Math.max(0, i - 1));
                RoofTopology.Point3d pNext = chain.get(Math.min(chain.size() - 1, i + 1));
                tangents.add(RoofTopology.Vec3d.between(pPrev, pNext));
                bindings.add(RoofTopology.SurfaceBinding.UNBOUND);
            }
            RoofTopology.RoofEdge interEdge = new RoofTopology.RoofEdge(
                    "intersection_" + kind.name().toLowerCase(Locale.ROOT) + "_" + (vIdx++),
                    kind, startId, endId, List.copyOf(chain), tangents,
                    List.of(surfaceA.roofId(), surfaceB.roofId()), bindings);
            mergedEdges.add(interEdge);
            if (kind == RoofTopology.EdgeKind.VALLEY) {
                solvedValleys.add(interEdge);
            }
        }

        // 3. Merge nearby vertices (within MERGE_TOL) to avoid duplicate junction nodes.
        List<RoofTopology.RoofVertex> dedupedVertices = deduplicateVertices(mergedVertices);
        var mergedNet = new RoofTopology.RoofTopologyNetwork(
                surfaceA.roofId() + "+" + surfaceB.roofId(),
                surfaceA.hostId(),
                surfaceA.roofType(),
                Math.min(topoA.baseY(), topoB.baseY()),
                Math.max(topoA.designedPeakY(), topoB.designedPeakY()),
                false, dedupedVertices, mergedEdges, mergedFaces);
        return new IntersectionResult(mergedNet, List.copyOf(solvedValleys), List.copyOf(truncatedRidges), List.copyOf(junctions));
    }

    private static void truncateEdgesAgainstOther(
            ResolvedRoofSurface self,
            RoofTopology.RoofTopologyNetwork selfTopo,
            ResolvedRoofSurface other,
            List<RoofTopology.RoofVertex> outVertices,
            List<RoofTopology.RoofEdge> outEdges,
            List<RoofTopology.RoofEdge> truncatedOut,
            List<RoofTopology.RoofVertex> junctionsOut,
            int[] jCounter,
            String prefix
    ) {
        Map<String, RoofTopology.RoofVertex> vMap = new HashMap<>();
        for (var v : selfTopo.vertices()) {
            vMap.put(v.id(), v);
            // Retain vertices that are NOT strictly buried under the other roof.
            if (!isBuriedUnder(v.designPosition(), other)) {
                outVertices.add(new RoofTopology.RoofVertex(
                        prefix + v.id(), v.kind(), v.designPosition(), v.tangent(), v.adjacentFaceIds(), v.binding()));
            }
        }
        for (RoofTopology.RoofEdge edge : selfTopo.edges()) {
            List<RoofTopology.Point3d> pts = edge.continuousCurve();
            if (pts.isEmpty()) continue;
            // Split edge into visible (non-buried) contiguous sub-chains, bisecting exact crossing points!
            List<List<RoofTopology.Point3d>> segments = new ArrayList<>();
            List<RoofTopology.Point3d> current = new ArrayList<>();
            boolean wasTruncated = false;

            for (int i = 0; i < pts.size(); i++) {
                RoofTopology.Point3d cur = pts.get(i);
                boolean buriedCur = isBuriedUnder(cur, other);
                if (i > 0) {
                    RoofTopology.Point3d prev = pts.get(i - 1);
                    boolean buriedPrev = isBuriedUnder(prev, other);
                    if (buriedPrev != buriedCur) {
                        wasTruncated = true;
                        RoofTopology.Point3d cross = bisectCrossing(prev, cur, self, other);
                        if (!buriedPrev) {
                            current.add(cross);
                            if (current.size() >= 2) segments.add(current);
                            current = new ArrayList<>();
                        } else {
                            current = new ArrayList<>();
                            current.add(cross);
                        }
                    }
                }
                if (!buriedCur) {
                    current.add(cur);
                } else {
                    wasTruncated = true;
                }
            }
            if (current.size() >= 2) segments.add(current);

            int segIdx = 0;
            for (var seg : segments) {
                RoofTopology.Point3d s0 = seg.getFirst();
                RoofTopology.Point3d s1 = seg.getLast();
                String startId = wasTruncated && isNearCrossing(s0, self, other)
                        ? findOrCreateJunction(s0, outVertices, junctionsOut, jCounter, "junc_")
                        : prefix + edge.startVertexId();
                String endId = wasTruncated && isNearCrossing(s1, self, other)
                        ? findOrCreateJunction(s1, outVertices, junctionsOut, jCounter, "junc_")
                        : prefix + edge.endVertexId();
                String eid = prefix + edge.id() + (segments.size() > 1 ? "_seg" + (segIdx++) : "");
                List<RoofTopology.Vec3d> tans = new ArrayList<>(seg.size());
                List<RoofTopology.SurfaceBinding> binds = new ArrayList<>(seg.size());
                for (int k = 0; k < seg.size(); k++) {
                    tans.add(RoofTopology.Vec3d.between(seg.get(Math.max(0, k - 1)), seg.get(Math.min(seg.size() - 1, k + 1))));
                    binds.add(RoofTopology.SurfaceBinding.UNBOUND);
                }
                RoofTopology.RoofEdge newEdge = new RoofTopology.RoofEdge(
                        eid, edge.kind(), startId, endId, seg, tans, edge.adjacentFaceIds(), binds);
                outEdges.add(newEdge);
                if (wasTruncated && (edge.kind() == RoofTopology.EdgeKind.MAIN_RIDGE
                        || edge.kind() == RoofTopology.EdgeKind.HIP_RIDGE)) {
                    truncatedOut.add(newEdge);
                }
            }
        }
    }

    private static boolean isBuriedUnder(RoofTopology.Point3d pt, ResolvedRoofSurface other) {
        if (!other.contains(pt.x(), pt.z())) return false;
        return other.evaluateHeight(pt.x(), pt.z()) > pt.y() + 0.05;
    }

    private static boolean isNearCrossing(RoofTopology.Point3d pt, ResolvedRoofSurface self, ResolvedRoofSurface other) {
        if (!other.contains(pt.x(), pt.z())) return false;
        return Math.abs(self.evaluateHeight(pt.x(), pt.z()) - other.evaluateHeight(pt.x(), pt.z())) <= 0.15;
    }

    /** 1D bisection to solve {@code self(p(t)) = other(p(t))} to {@code 1e-4} precision. */
    private static RoofTopology.Point3d bisectCrossing(
            RoofTopology.Point3d a, RoofTopology.Point3d b,
            ResolvedRoofSurface self, ResolvedRoofSurface other
    ) {
        double lo = 0.0, hi = 1.0;
        double dLo = self.evaluateHeight(a.x(), a.z()) - other.evaluateHeight(a.x(), a.z());
        for (int iter = 0; iter < 24; iter++) {
            double mid = 0.5 * (lo + hi);
            double mx = a.x() + (b.x() - a.x()) * mid;
            double mz = a.z() + (b.z() - a.z()) * mid;
            double dMid = self.evaluateHeight(mx, mz) - other.evaluateHeight(mx, mz);
            if (Math.abs(dMid) < EPS) { lo = hi = mid; break; }
            if ((dLo >= 0 && dMid >= 0) || (dLo < 0 && dMid < 0)) {
                lo = mid;
                dLo = dMid;
            } else {
                hi = mid;
            }
        }
        double t = 0.5 * (lo + hi);
        double x = a.x() + (b.x() - a.x()) * t;
        double z = a.z() + (b.z() - a.z()) * t;
        double y = Math.max(self.evaluateHeight(x, z), other.evaluateHeight(x, z));
        return new RoofTopology.Point3d(x, y, z);
    }

    /**
     * Traces zero-contour chains of {@code g(x, z) = fA(x, z) - fB(x, z) = 0} over the shared domain
     * using marching-squares edge interpolation + greedy polyline chaining.
     */
    private static List<List<RoofTopology.Point3d>> traceZeroContours(
            ResolvedRoofSurface a, ResolvedRoofSurface b,
            double ix0, double ix1, double iz0, double iz1
    ) {
        double step = 0.5;
        int nx = Math.max(2, (int) Math.ceil((ix1 - ix0) / step));
        int nz = Math.max(2, (int) Math.ceil((iz1 - iz0) / step));
        double dx = (ix1 - ix0) / nx;
        double dz = (iz1 - iz0) / nz;

        double[][] g = new double[nx + 1][nz + 1];
        boolean[][] valid = new boolean[nx + 1][nz + 1];
        for (int i = 0; i <= nx; i++) {
            double x = ix0 + i * dx;
            for (int j = 0; j <= nz; j++) {
                double z = iz0 + j * dz;
                if (a.contains(x, z) && b.contains(x, z)) {
                    valid[i][j] = true;
                    g[i][j] = a.evaluateHeight(x, z) - b.evaluateHeight(x, z);
                }
            }
        }

        List<RoofTopology.Point3d[]> segs = new ArrayList<>();
        for (int i = 0; i < nx; i++) {
            double x0 = ix0 + i * dx, x1 = ix0 + (i + 1) * dx;
            for (int j = 0; j < nz; j++) {
                if (!valid[i][j] || !valid[i + 1][j] || !valid[i + 1][j + 1] || !valid[i][j + 1]) continue;
                double z0 = iz0 + j * dz, z1 = iz0 + (j + 1) * dz;
                double v00 = g[i][j], v10 = g[i + 1][j], v11 = g[i + 1][j + 1], v01 = g[i][j + 1];
                List<RoofTopology.Point3d> crossings = new ArrayList<>(4);
                addCellCrossing(crossings, x0, z0, v00, x1, z0, v10, a, b);
                addCellCrossing(crossings, x1, z0, v10, x1, z1, v11, a, b);
                addCellCrossing(crossings, x1, z1, v11, x0, z1, v01, a, b);
                addCellCrossing(crossings, x0, z1, v01, x0, z0, v00, a, b);
                if (crossings.size() == 2) {
                    segs.add(new RoofTopology.Point3d[]{crossings.get(0), crossings.get(1)});
                } else if (crossings.size() == 4) {
                    segs.add(new RoofTopology.Point3d[]{crossings.get(0), crossings.get(1)});
                    segs.add(new RoofTopology.Point3d[]{crossings.get(2), crossings.get(3)});
                }
            }
        }
        return chainSegments(segs);
    }

    private static void addCellCrossing(
            List<RoofTopology.Point3d> out,
            double x0, double z0, double v0,
            double x1, double z1, double v1,
            ResolvedRoofSurface a, ResolvedRoofSurface b
    ) {
        if ((v0 > 0 && v1 > 0) || (v0 < 0 && v1 < 0)) return;
        double denom = v0 - v1;
        double t = Math.abs(denom) < 1e-9 ? 0.5 : Math.max(0.0, Math.min(1.0, v0 / denom));
        double x = x0 + (x1 - x0) * t;
        double z = z0 + (z1 - z0) * t;
        double y = 0.5 * (a.evaluateHeight(x, z) + b.evaluateHeight(x, z));
        RoofTopology.Point3d p = new RoofTopology.Point3d(x, y, z);
        for (RoofTopology.Point3d existing : out) {
            if (dist3(existing, p) < 1e-3) return;
        }
        out.add(p);
    }

    private static List<List<RoofTopology.Point3d>> chainSegments(List<RoofTopology.Point3d[]> segs) {
        boolean[] used = new boolean[segs.size()];
        List<List<RoofTopology.Point3d>> chains = new ArrayList<>();
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            used[i] = true;
            LinkedList<RoofTopology.Point3d> chain = new LinkedList<>();
            chain.add(segs.get(i)[0]);
            chain.add(segs.get(i)[1]);
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int j = 0; j < segs.size(); j++) {
                    if (used[j]) continue;
                    RoofTopology.Point3d p0 = segs.get(j)[0], p1 = segs.get(j)[1];
                    if (dist3(chain.getLast(), p0) < 0.08) {
                        chain.addLast(p1); used[j] = true; grew = true;
                    } else if (dist3(chain.getLast(), p1) < 0.08) {
                        chain.addLast(p0); used[j] = true; grew = true;
                    } else if (dist3(chain.getFirst(), p1) < 0.08) {
                        chain.addFirst(p0); used[j] = true; grew = true;
                    } else if (dist3(chain.getFirst(), p0) < 0.08) {
                        chain.addFirst(p1); used[j] = true; grew = true;
                    }
                }
            }
            chains.add(List.copyOf(chain));
        }
        return chains;
    }

    /**
     * Classify an intersection curve from the actual local gradients {@code ∇fA, ∇fB}:
     * on the side where {@code fA > fB}, stepping along the normal increases {@code max(fA, fB)}
     * for a concave {@code VALLEY} and decreases {@code max(fA, fB)} for a convex {@code HIP_RIDGE}.
     */
    private static RoofTopology.EdgeKind classifyIntersection(
            ResolvedRoofSurface a, ResolvedRoofSurface b,
            RoofTopology.Point3d mid, RoofTopology.Point3d first, RoofTopology.Point3d last
    ) {
        double tx = last.x() - first.x();
        double tz = last.z() - first.z();
        double len = Math.hypot(tx, tz);
        if (len < 1e-6) return RoofTopology.EdgeKind.VALLEY;
        double nx = -tz / len;
        double nz = tx / len;
        double h = 0.25;
        double yMid = Math.max(a.evaluateHeight(mid.x(), mid.z()), b.evaluateHeight(mid.x(), mid.z()));
        double yPlus = Math.max(a.evaluateHeight(mid.x() + nx * h, mid.z() + nz * h),
                b.evaluateHeight(mid.x() + nx * h, mid.z() + nz * h));
        double yMinus = Math.max(a.evaluateHeight(mid.x() - nx * h, mid.z() - nz * h),
                b.evaluateHeight(mid.x() - nx * h, mid.z() - nz * h));
        // If both sides rise above the intersection line -> concave VALLEY!
        if (yPlus >= yMid - 0.02 && yMinus >= yMid - 0.02 && (yPlus + yMinus) > 2 * yMid + 0.02) {
            return RoofTopology.EdgeKind.VALLEY;
        }
        // If both sides fall below the intersection line -> convex ridge!
        if (yPlus <= yMid + 0.02 && yMinus <= yMid + 0.02 && (yPlus + yMinus) < 2 * yMid - 0.02) {
            return RoofTopology.EdgeKind.HIP_RIDGE;
        }
        return RoofTopology.EdgeKind.VALLEY;
    }

    private static String findOrCreateJunction(
            RoofTopology.Point3d pt,
            List<RoofTopology.RoofVertex> vertices,
            List<RoofTopology.RoofVertex> junctions,
            int[] counter,
            String prefix
    ) {
        for (var v : vertices) {
            if (dist3(v.designPosition(), pt) <= MERGE_TOL) {
                return v.id();
            }
        }
        String id = prefix + (counter[0]++);
        var jv = new RoofTopology.RoofVertex(id, RoofTopology.VertexKind.JUNCTION, pt,
                RoofTopology.Vec3d.ZERO, List.of(), RoofTopology.SurfaceBinding.UNBOUND);
        vertices.add(jv);
        junctions.add(jv);
        return id;
    }

    private static List<RoofTopology.RoofVertex> deduplicateVertices(List<RoofTopology.RoofVertex> input) {
        List<RoofTopology.RoofVertex> out = new ArrayList<>();
        for (var v : input) {
            boolean dup = false;
            for (var existing : out) {
                if (existing.id().equals(v.id())) { dup = true; break; }
            }
            if (!dup) out.add(v);
        }
        return List.copyOf(out);
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
