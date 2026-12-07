package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Composite roof intersection topology solver (Phase 02.4.3-C.3 / C.3.1, Tasks 2, 4, 7).
 *
 * <p>Solves {@code f1(x, z) = f2(x, z)} over shared 2D domains {@code D1 ∩ D2} of two or more
 * {@link ResolvedRoofSurface}s with:
 * <ul>
 *   <li>Coincident 2D surface detection (emits zero spurious valley lines).</li>
 *   <li>Closed intersection loop preservation (measured by true polyline arc length).</li>
 *   <li>Saddle (4-crossing) asymptotic-decider disambiguation using cell-center sign.</li>
 *   <li>Strict local-gradient classification ({@code VALLEY}, {@code HIP_RIDGE}, or
 *       {@code OCCLUDED_INTERSECTION} — never defaults ambiguous cases to {@code VALLEY}).</li>
 *   <li>Guaranteed curve-to-vertex endpoint consistency and valid face-ref provenance.</li>
 *   <li>O(S) spatial-hash polyline chaining and explicit {@link #MAX_INTERSECTION_GRID_CELLS}
 *       sampling budget with telemetry.</li>
 *   <li>Cumulative 3+-roof {@link #solveGroup(List)} that never overwrites prior truncations.</li>
 * </ul>
 * Classification: GEOMETRY.
 */
public final class CompositeRoofIntersectionSolver {
    public static final int MAX_INTERSECTION_GRID_CELLS = 16_384;
    public static final int MAX_COMPILE_INTERSECTION_SAMPLES = 131_072;
    private static final double EPS = 1e-4;
    private static final double COINCIDENT_EPS = 1e-3;
    private static final double MERGE_TOL = 0.25;
    private static final double ENDPOINT_SNAP_TOL = 0.04;
    private static final double CHAIN_TOL = 0.08;
    private static final double EQUAL_HEIGHT_CROSS_TOL = 0.15;

    /** Explicit architectural relationship between two roofs (C.4 Task 0.2 — preserves Phase D stacked tiers). */
    public enum RoofRelation {
        INDEPENDENT,
        COMPOSITE_INTERSECTING,
        HOST_OCCLUDED,
        STACKED_MULTI_TIER,
        INTER_TIER_PENETRATED,
        COINCIDENT
    }

    /** Explicit intersection completion status (Phase 02.4.3-D.0 Task 0.5). */
    public enum CompletionStatus {
        COMPLETE,
        PARTIAL_BUDGET_REACHED,
        FAILED
    }

    public record SolverTelemetry(
            int gridCells,
            int gridNodes,
            int validDomainSamples,
            int rawSegments,
            int coincidentCells,
            boolean budgetAdapted,
            long elapsedNanos,
            double maxHeightResidual,
            double maxEndpointSnapDist,
            boolean compileBudgetReached
    ) {
        /** Backwards-compatible accessor returning validDomainSamples. */
        public int gridSamples() { return validDomainSamples; }

        public SolverTelemetry(int gridSamples, int rawSegments, int coincidentCells, boolean budgetAdapted, long elapsedNanos) {
            this(gridSamples, gridSamples, gridSamples, rawSegments, coincidentCells, budgetAdapted, elapsedNanos, 0.0, 0.0, false);
        }

        public SolverTelemetry(int gridSamples, int rawSegments, int coincidentCells, boolean budgetAdapted, long elapsedNanos,
                               double maxHeightResidual, double maxEndpointSnapDist, boolean compileBudgetReached) {
            this(gridSamples, gridSamples, gridSamples, rawSegments, coincidentCells, budgetAdapted, elapsedNanos,
                    maxHeightResidual, maxEndpointSnapDist, compileBudgetReached);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("gridCells", gridCells);
            m.put("gridNodes", gridNodes);
            m.put("validDomainSamples", validDomainSamples);
            m.put("gridSamples", validDomainSamples);
            m.put("rawSegments", rawSegments);
            m.put("coincidentCells", coincidentCells);
            m.put("budgetAdapted", budgetAdapted);
            m.put("compileBudgetReached", compileBudgetReached);
            m.put("maxHeightResidual", Math.round(maxHeightResidual * 10000.0) / 10000.0);
            m.put("maxEndpointSnapDist", Math.round(maxEndpointSnapDist * 10000.0) / 10000.0);
            m.put("elapsedMs", Math.round(elapsedNanos / 10_000.0) / 100.0);
            return m;
        }
    }

    public record RoofEntry(
            ResolvedRoofSurface surface,
            RoofTopology.RoofTopologyNetwork topology
    ) {}

    public record IntersectionResult(
            RoofTopology.RoofTopologyNetwork mergedNetwork,
            List<RoofTopology.RoofEdge> solvedValleys,
            List<RoofTopology.RoofEdge> truncatedRidges,
            List<RoofTopology.RoofVertex> junctionVertices,
            SolverTelemetry telemetry
    ) {
        public IntersectionResult(
                RoofTopology.RoofTopologyNetwork mergedNetwork,
                List<RoofTopology.RoofEdge> solvedValleys,
                List<RoofTopology.RoofEdge> truncatedRidges,
                List<RoofTopology.RoofVertex> junctionVertices
        ) {
            this(mergedNetwork, solvedValleys, truncatedRidges, junctionVertices,
                    new SolverTelemetry(0, 0, 0, false, 0L));
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("valleyCount", solvedValleys.size());
            m.put("truncatedRidgeCount", truncatedRidges.size());
            m.put("junctionCount", junctionVertices.size());
            m.put("telemetry", telemetry.toMap());
            m.put("mergedNetwork", mergedNetwork.toEvidenceMap());
            return m;
        }
    }

    public record GroupIntersectionResult(
            Map<String, RoofTopology.RoofTopologyNetwork> perRoofTopologies,
            RoofTopology.RoofTopologyNetwork mergedNetwork,
            List<RoofTopology.RoofEdge> solvedValleys,
            List<RoofTopology.RoofEdge> truncatedRidges,
            List<RoofTopology.RoofVertex> junctionVertices,
            SolverTelemetry telemetry,
            Map<String, String> sharedEdgeOwners,
            Map<String, List<String>> sharedEdgeParticipants,
            Map<String, RoofRelation> pairRelations,
            int evaluatedCompositePairs,
            CompletionStatus completionStatus,
            Set<String> incompleteRoofIds
    ) {
        public GroupIntersectionResult(
                Map<String, RoofTopology.RoofTopologyNetwork> perRoofTopologies,
                RoofTopology.RoofTopologyNetwork mergedNetwork,
                List<RoofTopology.RoofEdge> solvedValleys,
                List<RoofTopology.RoofEdge> truncatedRidges,
                List<RoofTopology.RoofVertex> junctionVertices,
                SolverTelemetry telemetry,
                Map<String, String> sharedEdgeOwners,
                Map<String, List<String>> sharedEdgeParticipants,
                Map<String, RoofRelation> pairRelations,
                int evaluatedCompositePairs
        ) {
            this(perRoofTopologies, mergedNetwork, solvedValleys, truncatedRidges, junctionVertices,
                    telemetry, sharedEdgeOwners, sharedEdgeParticipants, pairRelations, evaluatedCompositePairs,
                    telemetry != null && telemetry.compileBudgetReached()
                            ? CompletionStatus.PARTIAL_BUDGET_REACHED : CompletionStatus.COMPLETE,
                    Set.of());
        }

        public GroupIntersectionResult(
                Map<String, RoofTopology.RoofTopologyNetwork> perRoofTopologies,
                RoofTopology.RoofTopologyNetwork mergedNetwork,
                List<RoofTopology.RoofEdge> solvedValleys,
                List<RoofTopology.RoofEdge> truncatedRidges,
                List<RoofTopology.RoofVertex> junctionVertices,
                SolverTelemetry telemetry
        ) {
            this(perRoofTopologies, mergedNetwork, solvedValleys, truncatedRidges, junctionVertices,
                    telemetry, Map.of(), Map.of(), Map.of(), 0, CompletionStatus.COMPLETE, Set.of());
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roofCount", perRoofTopologies.size());
            m.put("evaluatedCompositePairs", evaluatedCompositePairs);
            m.put("completionStatus", completionStatus.name());
            if (!incompleteRoofIds.isEmpty()) m.put("incompleteRoofIds", incompleteRoofIds);
            m.put("valleyCount", solvedValleys.size());
            m.put("truncatedRidgeCount", truncatedRidges.size());
            m.put("junctionCount", junctionVertices.size());
            m.put("sharedEdgeOwners", sharedEdgeOwners);
            m.put("sharedEdgeParticipants", sharedEdgeParticipants);
            Map<String, String> relMap = new LinkedHashMap<>();
            pairRelations.forEach((k, v) -> relMap.put(k, v.name()));
            m.put("pairRelations", relMap);
            m.put("telemetry", telemetry.toMap());
            m.put("mergedNetwork", mergedNetwork.toEvidenceMap());
            return m;
        }
    }

    /**
     * Task 0.2: Classify the architectural relationship between two roofs so stacked multi-tier
     * roofs and unrelated independent roofs are NEVER silently truncated by upper-envelope boolean subtraction.
     */
    public static RoofRelation classifyRelation(
            ResolvedRoofSurface a, ResolvedRoofSurface b, boolean compositeAuthorized
    ) {
        if (a == null || b == null || !aabbOverlaps(a, b)) return RoofRelation.INDEPENDENT;
        // Vertically disjoint roofs (e.g. stacked multi-tier / pagoda / independent upper+lower tiers).
        if (a.maxY() < b.minY() - 0.25 || b.maxY() < a.minY() - 0.25) {
            return RoofRelation.STACKED_MULTI_TIER;
        }
        if (!compositeAuthorized) {
            return RoofRelation.INDEPENDENT;
        }
        return RoofRelation.COMPOSITE_INTERSECTING;
    }

    /**
     * Task 0.3: Bilinear Asymptotic Decider for Marching Squares 4-crossing saddle cells.
     * Edge order: 0=(v00->v10), 1=(v10->v11), 2=(v11->v01), 3=(v01->v00).
     * For v00=+2, v10=-1, v11=+2, v01=-1 (center=+0.5): positive corners connect across center,
     * isolating v10 with (0,1) and v01 with (2,3).
     */
    public static int[][] pairSaddleCrossings(
            double v00, double v10, double v11, double v01, double vCenter
    ) {
        double denom = (v00 + v11) - (v10 + v01);
        double decider = Math.abs(denom) > 1e-9 ? (v00 * v11 - v10 * v01) / denom : vCenter;
        if (Math.abs(decider) <= 1e-9) decider = vCenter;
        if ((decider > 0) == (v00 > 0)) {
            return new int[][]{{0, 1}, {2, 3}};
        }
        return new int[][]{{0, 3}, {1, 2}};
    }

    private CompositeRoofIntersectionSolver() {}

    /**
     * Solve the intersection between two continuous roof surfaces {@code surfaceA} and
     * {@code surfaceB} with their individual topologies {@code topoA} and {@code topoB}.
     */
    public static IntersectionResult solvePair(
            ResolvedRoofSurface surfaceA,
            RoofTopology.RoofTopologyNetwork topoA,
            ResolvedRoofSurface surfaceB,
            RoofTopology.RoofTopologyNetwork topoB
    ) {
        GroupIntersectionResult grp = solveGroup(List.of(
                new RoofEntry(surfaceA, topoA),
                new RoofEntry(surfaceB, topoB)));
        return new IntersectionResult(
                grp.mergedNetwork(),
                grp.solvedValleys(),
                grp.truncatedRidges(),
                grp.junctionVertices(),
                grp.telemetry());
    }

    /**
     * Solve cumulative multi-roof intersections across 2 or more roofs without overwriting prior
     * truncations. Produces both per-roof retained/truncated topologies (preserving roof ownership
     * and face provenance) and a unified merged composite network.
     */
    public static GroupIntersectionResult solveGroup(List<RoofEntry> entries) {
        return solveGroup(entries, (a, b) -> true);
    }

    /**
     * Solve cumulative multi-roof intersections across 2 or more roofs, respecting explicit
     * {@link RoofRelation} (stacked multi-tier &amp; unauthorized independent roofs are preserved intact),
     * real slope face provenance, canonical single-owner shared edges, and compile-wide sample budgets.
     */
    public static GroupIntersectionResult solveGroup(
            List<RoofEntry> entries,
            java.util.function.BiPredicate<String, String> compositeAuthorized
    ) {
        return solveGroup(entries, compositeAuthorized, MAX_COMPILE_INTERSECTION_SAMPLES);
    }

    public static GroupIntersectionResult solveGroup(
            List<RoofEntry> entries,
            java.util.function.BiPredicate<String, String> compositeAuthorized,
            int maxCompileSamples
    ) {
        int effectiveCompileBudget = maxCompileSamples > 0 ? maxCompileSamples : MAX_COMPILE_INTERSECTION_SAMPLES;
        long t0 = System.nanoTime();
        if (entries == null || entries.isEmpty()) {
            var empty = new RoofTopology.RoofTopologyNetwork(
                    "", "", RoofTypeKind.GABLE, 0, 0, false, List.of(), List.of(), List.of());
            return new GroupIntersectionResult(Map.of(), empty, List.of(), List.of(), List.of(),
                    new SolverTelemetry(0, 0, 0, false, System.nanoTime() - t0));
        }
        if (entries.size() == 1) {
            RoofEntry only = entries.getFirst();
            return new GroupIntersectionResult(
                    Map.of(only.surface().roofId(), only.topology()),
                    only.topology(), List.of(), List.of(), List.of(),
                    new SolverTelemetry(0, 0, 0, false, System.nanoTime() - t0));
        }

        var auth = compositeAuthorized == null ? (java.util.function.BiPredicate<String, String>) (a, b) -> true : compositeAuthorized;
        int n = entries.size();
        String[] prefixes = new String[n];
        for (int i = 0; i < n; i++) {
            prefixes[i] = (n == 2) ? (i == 0 ? "a_" : "b_") : ("r" + i + "_");
        }

        // Classify pairwise relationships (Task 0.2).
        RoofRelation[][] relations = new RoofRelation[n][n];
        Map<String, RoofRelation> pairRelations = new LinkedHashMap<>();
        int evaluatedCompositePairs = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                ResolvedRoofSurface sA = entries.get(i).surface();
                ResolvedRoofSurface sB = entries.get(j).surface();
                RoofRelation rel = classifyRelation(sA, sB, auth.test(sA.roofId(), sB.roofId()));
                relations[i][j] = rel;
                relations[j][i] = rel;
                pairRelations.put(sA.roofId() + "+" + sB.roofId(), rel);
                if (rel == RoofRelation.COMPOSITE_INTERSECTING) evaluatedCompositePairs++;
            }
        }

        List<RoofTopology.RoofVertex> mergedVertices = new ArrayList<>();
        List<RoofTopology.RoofEdge> mergedEdges = new ArrayList<>();
        List<RoofTopology.RoofFaceRef> mergedFaces = new ArrayList<>();
        List<RoofTopology.RoofEdge> solvedValleys = new ArrayList<>();
        List<RoofTopology.RoofEdge> truncatedRidges = new ArrayList<>();
        List<RoofTopology.RoofVertex> junctions = new ArrayList<>();
        Map<String, RoofTopology.RoofTopologyNetwork> perRoofOut = new LinkedHashMap<>();
        Map<String, String> sharedEdgeOwners = new LinkedHashMap<>();

        // Prepare prefixed faces for merged network + valid face sets per roof.
        String[] defaultMergedFace = new String[n];
        String[] defaultLocalFace = new String[n];
        @SuppressWarnings("unchecked")
        Set<String>[] localFaceSet = new Set[n];
        for (int i = 0; i < n; i++) {
            RoofEntry e = entries.get(i);
            localFaceSet[i] = new LinkedHashSet<>();
            for (RoofTopology.RoofFaceRef f : e.topology().faces()) {
                localFaceSet[i].add(f.id());
                String pfid = prefixes[i] + f.id();
                mergedFaces.add(new RoofTopology.RoofFaceRef(pfid, f.slopeRole(), f.outwardDirection(), f.cellCount()));
                if (defaultMergedFace[i] == null) {
                    defaultMergedFace[i] = pfid;
                    defaultLocalFace[i] = f.id();
                }
            }
            if (defaultMergedFace[i] == null) {
                String fallback = prefixes[i] + "face_default";
                mergedFaces.add(new RoofTopology.RoofFaceRef(fallback, "slope", "top", 1));
                defaultMergedFace[i] = fallback;
                defaultLocalFace[i] = "face_default";
                localFaceSet[i].add("face_default");
            }
        }

        // 1. Truncate each roof's edges ONLY against COMPOSITE_INTERSECTING peers!
        int[] mergedJCounter = {0};
        double[] maxSnapDist = {0.0};
        @SuppressWarnings("unchecked")
        List<RoofTopology.RoofVertex>[] perRoofVerts = new List[n];
        @SuppressWarnings("unchecked")
        List<RoofTopology.RoofEdge>[] perRoofEdges = new List[n];
        @SuppressWarnings("unchecked")
        List<RoofTopology.RoofFaceRef>[] perRoofFaces = new List[n];
        int[][] perRoofJCounter = new int[n][1];

        for (int i = 0; i < n; i++) {
            RoofEntry selfEntry = entries.get(i);
            List<ResolvedRoofSurface> others = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                if (i != j && relations[i][j] == RoofRelation.COMPOSITE_INTERSECTING) {
                    others.add(entries.get(j).surface());
                }
            }
            perRoofVerts[i] = new ArrayList<>();
            perRoofEdges[i] = new ArrayList<>();
            perRoofFaces[i] = new ArrayList<>(selfEntry.topology().faces());
            if (perRoofFaces[i].isEmpty()) {
                perRoofFaces[i].add(new RoofTopology.RoofFaceRef(defaultLocalFace[i], "slope", "top", 1));
            }
            if (others.isEmpty()) {
                perRoofVerts[i].addAll(selfEntry.topology().vertices());
                perRoofEdges[i].addAll(selfEntry.topology().edges());
                addPrefixedVerbatim(selfEntry.topology(), prefixes[i], mergedVertices, mergedEdges);
            } else {
                truncateEdgesAgainstOthers(
                        selfEntry.surface(), selfEntry.topology(), others,
                        perRoofVerts[i], perRoofEdges[i], new ArrayList<>(), new ArrayList<>(),
                        perRoofJCounter[i], "", maxSnapDist);
                truncateEdgesAgainstOthers(
                        selfEntry.surface(), selfEntry.topology(), others,
                        mergedVertices, mergedEdges, truncatedRidges, junctions,
                        mergedJCounter, prefixes[i], maxSnapDist);
            }
        }

        // 2. Pairwise zero-contour intersection solving across COMPOSITE_INTERSECTING pairs (with compile-wide sample budget).
        int totalGridCells = 0;
        int totalGridNodes = 0;
        int totalValidDomainSamples = 0;
        int totalRawSegs = 0;
        int totalCoincident = 0;
        boolean anyBudgetAdapted = false;
        boolean compileBudgetReached = false;
        double maxHeightResidual = 0.0;
        int vIdx = 0;
        Map<String, List<String>> sharedEdgeParticipants = new LinkedHashMap<>();
        Set<String> incompleteRoofIds = new LinkedHashSet<>();

        for (int i = 0; i < n; i++) {
            ResolvedRoofSurface sA = entries.get(i).surface();
            for (int j = i + 1; j < n; j++) {
                if (relations[i][j] != RoofRelation.COMPOSITE_INTERSECTING) continue;
                ResolvedRoofSurface sB = entries.get(j).surface();

                double ix0 = Math.max(sA.minX(), sB.minX());
                double ix1 = Math.min(sA.maxX(), sB.maxX());
                double iz0 = Math.max(sA.minZ(), sB.minZ());
                double iz1 = Math.min(sA.maxZ(), sB.maxZ());
                if (ix1 < ix0 - EPS || iz1 < iz0 - EPS) continue;

                int remainingCompileBudget = effectiveCompileBudget - totalGridCells;
                if (remainingCompileBudget < 16) {
                    compileBudgetReached = true;
                    incompleteRoofIds.add(sA.roofId());
                    incompleteRoofIds.add(sB.roofId());
                    continue;
                }
                int pairCellCap = Math.min(MAX_INTERSECTION_GRID_CELLS, remainingCompileBudget);

                List<ResolvedRoofSurface> thirdRoofs = new ArrayList<>();
                for (int k = 0; k < n; k++) {
                    if (k != i && k != j && relations[i][k] == RoofRelation.COMPOSITE_INTERSECTING
                            && relations[j][k] == RoofRelation.COMPOSITE_INTERSECTING) {
                        thirdRoofs.add(entries.get(k).surface());
                    }
                }

                TraceResult trace = traceZeroContours(sA, sB, ix0, ix1, iz0, iz1, pairCellCap);
                totalGridCells += trace.gridCells();
                totalGridNodes += trace.gridNodes();
                totalValidDomainSamples += trace.validDomainSamples();
                totalRawSegs += trace.rawSegments();
                totalCoincident += trace.coincidentCells();
                anyBudgetAdapted |= trace.budgetAdapted();
                maxHeightResidual = Math.max(maxHeightResidual, trace.maxHeightResidual());
                if (trace.coincidentCells() > 0 && trace.chains().isEmpty()) {
                    pairRelations.put(sA.roofId() + "+" + sB.roofId(), RoofRelation.COINCIDENT);
                }

                for (List<RoofTopology.Point3d> rawChain : trace.chains()) {
                    List<List<RoofTopology.Point3d>> visibleSubChains = thirdRoofs.isEmpty()
                            ? List.of(rawChain)
                            : clipChainAgainstThirdRoofs(rawChain, sA, thirdRoofs);
                    for (List<RoofTopology.Point3d> chain : visibleSubChains) {
                        if (chain.size() < 2) continue;
                        double arcLen = polylineLength(chain);
                        if (arcLen < 0.5) continue;

                        boolean isClosedLoop = dist3(chain.getFirst(), chain.getLast()) <= MERGE_TOL;
                        RoofTopology.EdgeKind kind = classifyIntersection(sA, sB, chain);

                        String startId = findOrCreateJunction(chain.getFirst(), mergedVertices, junctions, mergedJCounter, "inter_");
                        String endId = isClosedLoop
                                ? startId
                                : findOrCreateJunction(chain.getLast(), mergedVertices, junctions, mergedJCounter, "inter_");

                        List<RoofTopology.Point3d> snappedChain = snapChainEndpoints(chain, startId, endId, mergedVertices, maxSnapDist);
                        List<RoofTopology.Vec3d> tangents = computeTangents(snappedChain);
                        List<RoofTopology.SurfaceBinding> bindings = Collections.nCopies(
                                snappedChain.size(), RoofTopology.SurfaceBinding.UNBOUND);

                        // Task 8: Real slope face provenance via ResolvedRoofSurface.query(mid) with neighborhood probe
                        // (eliminates silent misattribution to defaultLocalFace[i] when midPt lies on a boundary).
                        RoofTopology.Point3d midPt = snappedChain.get(snappedChain.size() / 2);
                        String localFaceA = resolveLocalFace(sA, midPt, localFaceSet[i], perRoofFaces[i], defaultLocalFace[i]);
                        String localFaceB = resolveLocalFace(sB, midPt, localFaceSet[j], perRoofFaces[j], defaultLocalFace[j]);

                        String edgeId = "intersection_" + kind.name().toLowerCase(Locale.ROOT) + "_" + (vIdx++);
                        List<String> mergedFaceRefs = List.of(prefixes[i] + localFaceA, prefixes[j] + localFaceB);
                        RoofTopology.RoofEdge interEdge = new RoofTopology.RoofEdge(
                                edgeId, kind, startId, endId, snappedChain, tangents, mergedFaceRefs, bindings);
                        mergedEdges.add(interEdge);
                        if (kind == RoofTopology.EdgeKind.VALLEY) {
                            solvedValleys.add(interEdge);
                        }

                        // Task 7 (C.4.1): Decouple geometric visibility from execution authorization!
                        // Attach the shared intersection edge to BOTH participating roofs so either roof's
                        // authored design can target it; record canonical owner + participant list for
                        // design-authority arbitration in ComponentPlanCompiler.
                        boolean aOwns = sA.roofId().compareTo(sB.roofId()) <= 0;
                        String canonicalOwner = aOwns ? sA.roofId() : sB.roofId();
                        List<String> participants = aOwns
                                ? List.of(sA.roofId(), sB.roofId())
                                : List.of(sB.roofId(), sA.roofId());
                        sharedEdgeOwners.put(edgeId, canonicalOwner);
                        sharedEdgeParticipants.put(edgeId, participants);
                        attachIntersectionEdgeToRoof(interEdge, isClosedLoop, localFaceA,
                                perRoofVerts[i], perRoofEdges[i], perRoofJCounter[i], maxSnapDist);
                        attachIntersectionEdgeToRoof(interEdge, isClosedLoop, localFaceB,
                                perRoofVerts[j], perRoofEdges[j], perRoofJCounter[j], maxSnapDist);
                    }
                }
            }
        }

        // 3. Finalize per-roof topologies and merged network.
        StringBuilder mergedId = new StringBuilder();
        int minBaseY = Integer.MAX_VALUE;
        double maxPeakY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            RoofEntry e = entries.get(i);
            if (i > 0) mergedId.append("+");
            mergedId.append(e.surface().roofId());
            minBaseY = Math.min(minBaseY, e.topology().baseY());
            maxPeakY = Math.max(maxPeakY, e.topology().designedPeakY());
            var perNet = new RoofTopology.RoofTopologyNetwork(
                    e.surface().roofId(),
                    e.surface().hostId(),
                    e.surface().roofType(),
                    e.topology().baseY(),
                    e.topology().designedPeakY(),
                    e.topology().degenerateApex(),
                    deduplicateVertices(perRoofVerts[i]),
                    List.copyOf(perRoofEdges[i]),
                    List.copyOf(perRoofFaces[i]));
            perRoofOut.put(e.surface().roofId(), perNet);
        }

        var mergedNet = new RoofTopology.RoofTopologyNetwork(
                mergedId.toString(),
                entries.getFirst().surface().hostId(),
                entries.getFirst().surface().roofType(),
                minBaseY,
                maxPeakY,
                false,
                deduplicateVertices(mergedVertices),
                List.copyOf(mergedEdges),
                List.copyOf(mergedFaces));

        SolverTelemetry telemetry = new SolverTelemetry(
                totalGridCells, totalGridNodes, totalValidDomainSamples,
                totalRawSegs, totalCoincident, anyBudgetAdapted, System.nanoTime() - t0,
                maxHeightResidual, maxSnapDist[0], compileBudgetReached);
        CompletionStatus status = compileBudgetReached
                ? CompletionStatus.PARTIAL_BUDGET_REACHED : CompletionStatus.COMPLETE;
        return new GroupIntersectionResult(
                Map.copyOf(perRoofOut),
                mergedNet,
                List.copyOf(solvedValleys),
                List.copyOf(truncatedRidges),
                List.copyOf(junctions),
                telemetry,
                Map.copyOf(sharedEdgeOwners),
                Map.copyOf(sharedEdgeParticipants),
                Map.copyOf(pairRelations),
                evaluatedCompositePairs,
                status,
                Set.copyOf(incompleteRoofIds));
    }

    private static void addPrefixedVerbatim(
            RoofTopology.RoofTopologyNetwork topo, String prefix,
            List<RoofTopology.RoofVertex> outV, List<RoofTopology.RoofEdge> outE
    ) {
        for (var v : topo.vertices()) {
            outV.add(new RoofTopology.RoofVertex(
                    prefix + v.id(), v.kind(), v.designPosition(), v.tangent(),
                    prefixFaces(v.adjacentFaceIds(), prefix), v.binding()));
        }
        for (var e : topo.edges()) {
            outE.add(new RoofTopology.RoofEdge(
                    prefix + e.id(), e.kind(), prefix + e.startVertexId(), prefix + e.endVertexId(),
                    e.continuousCurve(), e.tangents(), prefixFaces(e.adjacentFaceIds(), prefix), e.sampleBindings()));
        }
    }

    private static void attachIntersectionEdgeToRoof(
            RoofTopology.RoofEdge interEdge,
            boolean isClosedLoop,
            String localFaceId,
            List<RoofTopology.RoofVertex> roofVerts,
            List<RoofTopology.RoofEdge> roofEdges,
            int[] jCounter,
            double[] maxSnapDist
    ) {
        List<RoofTopology.Point3d> curve = interEdge.continuousCurve();
        String sId = findOrCreateJunction(curve.getFirst(), roofVerts, new ArrayList<>(), jCounter, "inter_");
        String eId = isClosedLoop
                ? sId
                : findOrCreateJunction(curve.getLast(), roofVerts, new ArrayList<>(), jCounter, "inter_");
        List<RoofTopology.Point3d> snapped = snapChainEndpoints(curve, sId, eId, roofVerts, maxSnapDist);
        roofEdges.add(new RoofTopology.RoofEdge(
                interEdge.id(), interEdge.kind(), sId, eId,
                snapped, computeTangents(snapped), List.of(localFaceId),
                Collections.nCopies(snapped.size(), RoofTopology.SurfaceBinding.UNBOUND)));
    }

    private static void truncateEdgesAgainstOthers(
            ResolvedRoofSurface self,
            RoofTopology.RoofTopologyNetwork selfTopo,
            List<ResolvedRoofSurface> others,
            List<RoofTopology.RoofVertex> outVertices,
            List<RoofTopology.RoofEdge> outEdges,
            List<RoofTopology.RoofEdge> truncatedOut,
            List<RoofTopology.RoofVertex> junctionsOut,
            int[] jCounter,
            String prefix,
            double[] maxSnapDist
    ) {
        Map<String, RoofTopology.RoofVertex> retainedOrigById = new HashMap<>();
        for (var v : selfTopo.vertices()) {
            if (!isBuriedUnderAny(v.designPosition(), others)) {
                var pv = new RoofTopology.RoofVertex(
                        prefix + v.id(), v.kind(), v.designPosition(), v.tangent(),
                        prefixFaces(v.adjacentFaceIds(), prefix), v.binding());
                outVertices.add(pv);
                retainedOrigById.put(v.id(), pv);
            }
        }

        for (RoofTopology.RoofEdge edge : selfTopo.edges()) {
            List<RoofTopology.Point3d> pts = edge.continuousCurve();
            if (pts.size() < 2) continue;

            List<List<RoofTopology.Point3d>> segments = new ArrayList<>();
            List<RoofTopology.Point3d> current = new ArrayList<>();
            boolean wasTruncated = false;

            for (int i = 0; i < pts.size(); i++) {
                RoofTopology.Point3d cur = pts.get(i);
                boolean buriedCur = isBuriedUnderAny(cur, others);
                if (i > 0) {
                    RoofTopology.Point3d prev = pts.get(i - 1);
                    boolean buriedPrev = isBuriedUnderAny(prev, others);
                    if (buriedPrev != buriedCur) {
                        wasTruncated = true;
                        RoofTopology.Point3d cross = bisectCrossingAgainstOthers(prev, cur, self, others);
                        if (!buriedPrev) {
                            current.add(cross);
                            if (current.size() >= 2 && polylineLength(current) >= 1e-4) segments.add(current);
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
            if (current.size() >= 2 && polylineLength(current) >= 1e-4) segments.add(current);

            RoofTopology.RoofVertex origStart = retainedOrigById.get(edge.startVertexId());
            RoofTopology.RoofVertex origEnd = retainedOrigById.get(edge.endVertexId());
            List<String> edgeFaces = prefixFaces(edge.adjacentFaceIds(), prefix);

            int segIdx = 0;
            for (var seg : segments) {
                if (polylineLength(seg) < 1e-4) continue;
                RoofTopology.Point3d s0 = seg.getFirst();
                RoofTopology.Point3d s1 = seg.getLast();

                // Guarantee exact endpoint-to-vertex coordinate agreement (fixes CT06 14-block mismatch!).
                String startId;
                if (origStart != null && dist3(s0, origStart.designPosition()) <= ENDPOINT_SNAP_TOL) {
                    startId = origStart.id();
                } else {
                    startId = findOrCreateJunction(s0, outVertices, junctionsOut, jCounter,
                            wasTruncated ? "trunc_" : "junc_",
                            wasTruncated ? RoofTopology.VertexKind.TRUNCATED_END : RoofTopology.VertexKind.JUNCTION);
                }
                String endId;
                if (origEnd != null && dist3(s1, origEnd.designPosition()) <= ENDPOINT_SNAP_TOL) {
                    endId = origEnd.id();
                } else {
                    endId = findOrCreateJunction(s1, outVertices, junctionsOut, jCounter,
                            wasTruncated ? "trunc_" : "junc_",
                            wasTruncated ? RoofTopology.VertexKind.TRUNCATED_END : RoofTopology.VertexKind.JUNCTION);
                }

                List<RoofTopology.Point3d> snapped = snapChainEndpoints(seg, startId, endId, outVertices, maxSnapDist);
                if (polylineLength(snapped) < 1e-4) continue;

                String eid = prefix + edge.id() + (segments.size() > 1 ? "_seg" + (segIdx++) : "");
                List<RoofTopology.Vec3d> tans = computeTangents(snapped);
                List<RoofTopology.SurfaceBinding> binds = Collections.nCopies(
                        snapped.size(), RoofTopology.SurfaceBinding.UNBOUND);
                RoofTopology.RoofEdge newEdge = new RoofTopology.RoofEdge(
                        eid, edge.kind(), startId, endId, snapped, tans, edgeFaces, binds);
                outEdges.add(newEdge);
                if (wasTruncated && (edge.kind() == RoofTopology.EdgeKind.MAIN_RIDGE
                        || edge.kind() == RoofTopology.EdgeKind.HIP_RIDGE)) {
                    truncatedOut.add(newEdge);
                }
            }
        }
    }

    private static List<List<RoofTopology.Point3d>> clipChainAgainstThirdRoofs(
            List<RoofTopology.Point3d> chain, ResolvedRoofSurface refSurface, List<ResolvedRoofSurface> thirdRoofs
    ) {
        List<List<RoofTopology.Point3d>> out = new ArrayList<>();
        List<RoofTopology.Point3d> cur = new ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            RoofTopology.Point3d p = chain.get(i);
            boolean buried = isBuriedUnderAny(p, thirdRoofs);
            if (i > 0) {
                RoofTopology.Point3d prev = chain.get(i - 1);
                boolean buriedPrev = isBuriedUnderAny(prev, thirdRoofs);
                if (buriedPrev != buried) {
                    RoofTopology.Point3d cross = bisectCrossingAgainstOthers(prev, p, refSurface, thirdRoofs);
                    if (!buriedPrev) {
                        cur.add(cross);
                        if (cur.size() >= 2) out.add(cur);
                        cur = new ArrayList<>();
                    } else {
                        cur = new ArrayList<>();
                        cur.add(cross);
                    }
                }
            }
            if (!buried) cur.add(p);
        }
        if (cur.size() >= 2) out.add(cur);
        return out;
    }

    private static boolean aabbOverlaps(ResolvedRoofSurface a, ResolvedRoofSurface b) {
        return a.maxX() >= b.minX() - EPS && b.maxX() >= a.minX() - EPS
                && a.maxZ() >= b.minZ() - EPS && b.maxZ() >= a.minZ() - EPS;
    }

    private static boolean isBuriedUnderAny(RoofTopology.Point3d pt, List<ResolvedRoofSurface> others) {
        for (ResolvedRoofSurface other : others) {
            if (other.contains(pt.x(), pt.z()) && other.evaluateHeight(pt.x(), pt.z()) > pt.y() + 0.05) {
                return true;
            }
        }
        return false;
    }

    private static double maxOtherHeight(double x, double z, List<ResolvedRoofSurface> others) {
        double best = Double.NEGATIVE_INFINITY;
        for (ResolvedRoofSurface other : others) {
            if (other.contains(x, z)) {
                best = Math.max(best, other.evaluateHeight(x, z));
            }
        }
        return best;
    }

    /** 1D bisection to solve {@code self(p(t)) = max_{other}(p(t))} to {@code 1e-4} precision. */
    private static RoofTopology.Point3d bisectCrossingAgainstOthers(
            RoofTopology.Point3d a, RoofTopology.Point3d b,
            ResolvedRoofSurface self, List<ResolvedRoofSurface> others
    ) {
        double lo = 0.0, hi = 1.0;
        boolean buriedLo = isBuriedUnderAny(a, others);
        for (int iter = 0; iter < 24; iter++) {
            double mid = 0.5 * (lo + hi);
            double mx = a.x() + (b.x() - a.x()) * mid;
            double mz = a.z() + (b.z() - a.z()) * mid;
            double my = self.evaluateHeight(mx, mz);
            boolean buriedMid = isBuriedUnderAny(new RoofTopology.Point3d(mx, my, mz), others);
            if (buriedMid == buriedLo) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double t = 0.5 * (lo + hi);
        double x = a.x() + (b.x() - a.x()) * t;
        double z = a.z() + (b.z() - a.z()) * t;
        double ySelf = self.evaluateHeight(x, z);
        double yOther = maxOtherHeight(x, z, others);
        // Task 0.5: Only average equal-height surface intersections; at domain-boundary cutoffs where
        // other sits vertically above self, preserve ySelf instead of lifting the lower roof endpoint!
        double y = (Double.isFinite(yOther) && Math.abs(ySelf - yOther) <= EQUAL_HEIGHT_CROSS_TOL)
                ? 0.5 * (ySelf + yOther)
                : ySelf;
        return new RoofTopology.Point3d(x, y, z);
    }

    private static String resolveLocalFace(
            ResolvedRoofSurface surface,
            RoofTopology.Point3d midPt,
            Set<String> localFaceSet,
            List<RoofTopology.RoofFaceRef> perRoofFaces,
            String fallbackFace
    ) {
        double[][] probes = {{0, 0}, {0.25, 0}, {-0.25, 0}, {0, 0.25}, {0, -0.25}};
        String firstNonBlank = null;
        for (double[] d : probes) {
            double px = midPt.x() + d[0];
            double pz = midPt.z() + d[1];
            if (!surface.contains(px, pz)) continue;
            String fid = surface.query(px, pz).faceId();
            if (fid != null && !fid.isBlank()) {
                if (localFaceSet.contains(fid)) return fid;
                if (firstNonBlank == null) firstNonBlank = fid;
            }
        }
        if (firstNonBlank != null) {
            // Register the real surface-queried face ID cleanly instead of silently misattributing to defaultLocalFace!
            localFaceSet.add(firstNonBlank);
            perRoofFaces.add(new RoofTopology.RoofFaceRef(firstNonBlank, "slope", "top", 1));
            return firstNonBlank;
        }
        return fallbackFace;
    }

    private record TraceResult(
            List<List<RoofTopology.Point3d>> chains,
            int gridCells,
            int gridNodes,
            int validDomainSamples,
            int rawSegments,
            int coincidentCells,
            boolean budgetAdapted,
            double maxHeightResidual
    ) {}

    private static TraceResult traceZeroContours(
            ResolvedRoofSurface a, ResolvedRoofSurface b,
            double ix0, double ix1, double iz0, double iz1,
            int maxGridCells
    ) {
        double spanX = Math.max(1e-3, ix1 - ix0);
        double spanZ = Math.max(1e-3, iz1 - iz0);
        double step = 0.5;
        boolean budgetAdapted = false;
        double estCells = (spanX / step) * (spanZ / step);
        if (estCells > maxGridCells) {
            step = Math.sqrt((spanX * spanZ) / Math.max(4, maxGridCells));
            budgetAdapted = true;
        }
        int nx = Math.max(2, (int) Math.ceil(spanX / step));
        int nz = Math.max(2, (int) Math.ceil(spanZ / step));
        // Task 0.7: Post-ceiling hard cap so extreme aspect ratios (e.g. 1000x10 or 2000x1) never exceed maxGridCells!
        if ((long) nx * nz > maxGridCells) {
            double scale = Math.sqrt(maxGridCells / ((double) nx * nz));
            nx = Math.max(2, (int) Math.floor(nx * scale));
            nz = Math.max(2, (int) Math.floor(nz * scale));
            while ((long) nx * nz > maxGridCells && (nx > 2 || nz > 2)) {
                if (nx >= nz && nx > 2) nx--;
                else if (nz > 2) nz--;
            }
            budgetAdapted = true;
        }
        double dx = (ix1 - ix0) / nx;
        double dz = (iz1 - iz0) / nz;

        double[][] g = new double[nx + 1][nz + 1];
        boolean[][] valid = new boolean[nx + 1][nz + 1];
        int gridSamples = 0;
        for (int i = 0; i <= nx; i++) {
            double x = ix0 + i * dx;
            for (int j = 0; j <= nz; j++) {
                double z = iz0 + j * dz;
                if (a.contains(x, z) && b.contains(x, z)) {
                    valid[i][j] = true;
                    g[i][j] = a.evaluateHeight(x, z) - b.evaluateHeight(x, z);
                    gridSamples++;
                }
            }
        }

        List<RoofTopology.Point3d[]> segs = new ArrayList<>();
        int coincidentCells = 0;
        double[] maxResidual = {0.0};
        for (int i = 0; i < nx; i++) {
            double x0 = ix0 + i * dx, x1 = ix0 + (i + 1) * dx;
            for (int j = 0; j < nz; j++) {
                if (!valid[i][j] || !valid[i + 1][j] || !valid[i + 1][j + 1] || !valid[i][j + 1]) continue;
                double z0 = iz0 + j * dz, z1 = iz0 + (j + 1) * dz;
                double v00 = g[i][j], v10 = g[i + 1][j], v11 = g[i + 1][j + 1], v01 = g[i][j + 1];

                if (Math.abs(v00) <= COINCIDENT_EPS && Math.abs(v10) <= COINCIDENT_EPS
                        && Math.abs(v11) <= COINCIDENT_EPS && Math.abs(v01) <= COINCIDENT_EPS) {
                    coincidentCells++;
                    continue;
                }

                List<RoofTopology.Point3d> crossings = new ArrayList<>(4);
                addCellCrossing(crossings, x0, z0, v00, x1, z0, v10, a, b, maxResidual);
                addCellCrossing(crossings, x1, z0, v10, x1, z1, v11, a, b, maxResidual);
                addCellCrossing(crossings, x1, z1, v11, x0, z1, v01, a, b, maxResidual);
                addCellCrossing(crossings, x0, z1, v01, x0, z0, v00, a, b, maxResidual);
                if (crossings.size() == 2) {
                    segs.add(new RoofTopology.Point3d[]{crossings.get(0), crossings.get(1)});
                } else if (crossings.size() == 4) {
                    // Task 0.3: Fixed Asymptotic Decider saddle pairing!
                    double midX = 0.5 * (x0 + x1);
                    double midZ = 0.5 * (z0 + z1);
                    double vCenter = a.evaluateHeight(midX, midZ) - b.evaluateHeight(midX, midZ);
                    int[][] pairs = pairSaddleCrossings(v00, v10, v11, v01, vCenter);
                    segs.add(new RoofTopology.Point3d[]{crossings.get(pairs[0][0]), crossings.get(pairs[0][1])});
                    segs.add(new RoofTopology.Point3d[]{crossings.get(pairs[1][0]), crossings.get(pairs[1][1])});
                }
            }
        }
        List<List<RoofTopology.Point3d>> chains = chainSegmentsSpatialHash(segs);
        return new TraceResult(chains, nx * nz, (nx + 1) * (nz + 1), gridSamples, segs.size(), coincidentCells, budgetAdapted, maxResidual[0]);
    }

    private static void addCellCrossing(
            List<RoofTopology.Point3d> out,
            double x0, double z0, double v0,
            double x1, double z1, double v1,
            ResolvedRoofSurface a, ResolvedRoofSurface b,
            double[] maxResidual
    ) {
        if (Math.abs(v0) <= EPS && Math.abs(v1) <= EPS) return;
        if ((v0 > EPS && v1 > EPS) || (v0 < -EPS && v1 < -EPS)) return;

        double t;
        if (Math.abs(v0) <= EPS) {
            t = 0.0;
        } else if (Math.abs(v1) <= EPS) {
            t = 1.0;
        } else {
            // Task 0.5: Adaptive bisection up to 24 iterations until |gMid| <= EPS, recording real height residual.
            double lo = 0.0, hi = 1.0, gLo = v0;
            for (int iter = 0; iter < 24; iter++) {
                double mid = 0.5 * (lo + hi);
                double mx = x0 + (x1 - x0) * mid;
                double mz = z0 + (z1 - z0) * mid;
                double gMid = a.evaluateHeight(mx, mz) - b.evaluateHeight(mx, mz);
                if (Math.abs(gMid) <= EPS) { lo = hi = mid; break; }
                if ((gLo > 0 && gMid > 0) || (gLo < 0 && gMid < 0)) {
                    lo = mid;
                    gLo = gMid;
                } else {
                    hi = mid;
                }
            }
            t = 0.5 * (lo + hi);
        }

        double x = x0 + (x1 - x0) * t;
        double z = z0 + (z1 - z0) * t;
        double yA = a.evaluateHeight(x, z);
        double yB = b.evaluateHeight(x, z);
        maxResidual[0] = Math.max(maxResidual[0], Math.abs(yA - yB));
        double y = 0.5 * (yA + yB);
        RoofTopology.Point3d p = new RoofTopology.Point3d(x, y, z);
        for (RoofTopology.Point3d existing : out) {
            if (dist3(existing, p) < 1e-3) return;
        }
        out.add(p);
    }

    /** Task 7: O(S) quantized spatial-hash polyline chaining (replaces O(S^2) scan). */
    private static List<List<RoofTopology.Point3d>> chainSegmentsSpatialHash(List<RoofTopology.Point3d[]> segs) {
        int count = segs.size();
        if (count == 0) return List.of();
        double invBucket = 1.0 / CHAIN_TOL;
        Map<Long, List<Integer>> bucketToSegs = new HashMap<>(count * 2);
        for (int i = 0; i < count; i++) {
            addEndpointBucket(bucketToSegs, segs.get(i)[0], invBucket, i);
            addEndpointBucket(bucketToSegs, segs.get(i)[1], invBucket, i);
        }

        boolean[] used = new boolean[count];
        List<List<RoofTopology.Point3d>> chains = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (used[i]) continue;
            used[i] = true;
            Deque<RoofTopology.Point3d> chain = new ArrayDeque<>();
            chain.addLast(segs.get(i)[0]);
            chain.addLast(segs.get(i)[1]);

            boolean grew = true;
            while (grew) {
                grew = false;
                if (tryExtendChain(chain, true, segs, used, bucketToSegs, invBucket)) grew = true;
                if (tryExtendChain(chain, false, segs, used, bucketToSegs, invBucket)) grew = true;
            }
            chains.add(List.copyOf(chain));
        }
        return chains;
    }

    private static boolean tryExtendChain(
            Deque<RoofTopology.Point3d> chain, boolean atTail,
            List<RoofTopology.Point3d[]> segs, boolean[] used,
            Map<Long, List<Integer>> bucketToSegs, double invBucket
    ) {
        RoofTopology.Point3d tip = atTail ? chain.peekLast() : chain.peekFirst();
        int bx = (int) Math.floor(tip.x() * invBucket);
        int bz = (int) Math.floor(tip.z() * invBucket);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                List<Integer> candidates = bucketToSegs.get(packBucket(bx + dx, bz + dz));
                if (candidates == null) continue;
                for (int idx : candidates) {
                    if (used[idx]) continue;
                    RoofTopology.Point3d p0 = segs.get(idx)[0];
                    RoofTopology.Point3d p1 = segs.get(idx)[1];
                    if (dist3(tip, p0) < CHAIN_TOL) {
                        if (atTail) chain.addLast(p1); else chain.addFirst(p1);
                        used[idx] = true;
                        return true;
                    }
                    if (dist3(tip, p1) < CHAIN_TOL) {
                        if (atTail) chain.addLast(p0); else chain.addFirst(p0);
                        used[idx] = true;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void addEndpointBucket(Map<Long, List<Integer>> map, RoofTopology.Point3d p, double invBucket, int segIdx) {
        int bx = (int) Math.floor(p.x() * invBucket);
        int bz = (int) Math.floor(p.z() * invBucket);
        map.computeIfAbsent(packBucket(bx, bz), k -> new ArrayList<>(4)).add(segIdx);
    }

    private static long packBucket(int bx, int bz) {
        return (((long) bx) << 32) ^ (bz & 0xFFFF_FFFFL);
    }

    /**
     * Task 4: Strict local-gradient intersection classification using multiple interior samples
     * (25%, 50%, 75%) so a single peak/saddle at the midpoint cannot misclassify a valley curve,
     * works for both open curves and closed loops, and never blindly defaults to VALLEY.
     */
    private static RoofTopology.EdgeKind classifyIntersection(
            ResolvedRoofSurface a, ResolvedRoofSurface b, List<RoofTopology.Point3d> chain
    ) {
        int n = chain.size();
        if (n < 2) return RoofTopology.EdgeKind.OCCLUDED_INTERSECTION;
        int[] probeIndices = n >= 4
                ? new int[]{n / 4, n / 2, (3 * n) / 4}
                : new int[]{n / 2};

        int valleyVotes = 0;
        int hipVotes = 0;
        for (int idx : probeIndices) {
            int i = Math.max(0, Math.min(n - 1, idx));
            RoofTopology.Point3d pt = chain.get(i);
            RoofTopology.Point3d pPrev = chain.get(Math.max(0, i - 1));
            RoofTopology.Point3d pNext = chain.get(Math.min(n - 1, i + 1));
            double tx = pNext.x() - pPrev.x();
            double tz = pNext.z() - pPrev.z();
            double len = Math.hypot(tx, tz);
            if (len < 1e-6) continue;

            double nx = -tz / len;
            double nz = tx / len;
            double h = 0.25;
            double yMid = Math.max(a.evaluateHeight(pt.x(), pt.z()), b.evaluateHeight(pt.x(), pt.z()));
            double yPlus = Math.max(a.evaluateHeight(pt.x() + nx * h, pt.z() + nz * h),
                    b.evaluateHeight(pt.x() + nx * h, pt.z() + nz * h));
            double yMinus = Math.max(a.evaluateHeight(pt.x() - nx * h, pt.z() - nz * h),
                    b.evaluateHeight(pt.x() - nx * h, pt.z() - nz * h));

            if (yPlus >= yMid - 0.02 && yMinus >= yMid - 0.02 && (yPlus + yMinus) > 2 * yMid + 0.02) {
                valleyVotes++;
            } else if (yPlus <= yMid + 0.02 && yMinus <= yMid + 0.02 && (yPlus + yMinus) < 2 * yMid - 0.02) {
                hipVotes++;
            }
        }
        if (valleyVotes > hipVotes && valleyVotes > 0) return RoofTopology.EdgeKind.VALLEY;
        if (hipVotes > valleyVotes && hipVotes > 0) return RoofTopology.EdgeKind.HIP_RIDGE;
        return RoofTopology.EdgeKind.OCCLUDED_INTERSECTION;
    }

    private static String findOrCreateJunction(
            RoofTopology.Point3d pt,
            List<RoofTopology.RoofVertex> vertices,
            List<RoofTopology.RoofVertex> junctions,
            int[] counter,
            String prefix
    ) {
        return findOrCreateJunction(pt, vertices, junctions, counter, prefix, RoofTopology.VertexKind.JUNCTION);
    }

    private static String findOrCreateJunction(
            RoofTopology.Point3d pt,
            List<RoofTopology.RoofVertex> vertices,
            List<RoofTopology.RoofVertex> junctions,
            int[] counter,
            String prefix,
            RoofTopology.VertexKind kind
    ) {
        for (var v : vertices) {
            if (dist3(v.designPosition(), pt) <= MERGE_TOL) {
                return v.id();
            }
        }
        String id = prefix + (counter[0]++);
        var jv = new RoofTopology.RoofVertex(id, kind, pt,
                RoofTopology.Vec3d.ZERO, List.of(), RoofTopology.SurfaceBinding.UNBOUND);
        vertices.add(jv);
        junctions.add(jv);
        return id;
    }

    private static List<RoofTopology.Point3d> snapChainEndpoints(
            List<RoofTopology.Point3d> chain,
            String startId,
            String endId,
            List<RoofTopology.RoofVertex> vertices,
            double[] maxSnapDist
    ) {
        RoofTopology.Point3d startPos = findVertexPos(startId, vertices);
        RoofTopology.Point3d endPos = findVertexPos(endId, vertices);
        List<RoofTopology.Point3d> out = new ArrayList<>(chain);
        if (startPos != null) {
            maxSnapDist[0] = Math.max(maxSnapDist[0], dist3(out.getFirst(), startPos));
            out.set(0, startPos);
        }
        if (endPos != null) {
            maxSnapDist[0] = Math.max(maxSnapDist[0], dist3(out.getLast(), endPos));
            out.set(out.size() - 1, endPos);
        }
        return List.copyOf(out);
    }

    private static RoofTopology.Point3d findVertexPos(String id, List<RoofTopology.RoofVertex> vertices) {
        for (var v : vertices) {
            if (v.id().equals(id)) return v.designPosition();
        }
        return null;
    }

    private static List<RoofTopology.Vec3d> computeTangents(List<RoofTopology.Point3d> curve) {
        List<RoofTopology.Vec3d> tans = new ArrayList<>(curve.size());
        for (int i = 0; i < curve.size(); i++) {
            tans.add(RoofTopology.Vec3d.between(
                    curve.get(Math.max(0, i - 1)),
                    curve.get(Math.min(curve.size() - 1, i + 1))));
        }
        return List.copyOf(tans);
    }

    private static List<String> prefixFaces(List<String> faces, String prefix) {
        if (prefix == null || prefix.isEmpty() || faces == null || faces.isEmpty()) {
            return faces == null ? List.of() : List.copyOf(faces);
        }
        List<String> out = new ArrayList<>(faces.size());
        for (String f : faces) out.add(prefix + f);
        return List.copyOf(out);
    }

    private static List<RoofTopology.RoofVertex> deduplicateVertices(List<RoofTopology.RoofVertex> input) {
        Map<String, RoofTopology.RoofVertex> byId = new LinkedHashMap<>();
        for (var v : input) {
            byId.putIfAbsent(v.id(), v);
        }
        return List.copyOf(byId.values());
    }

    public static double polylineLength(List<RoofTopology.Point3d> pts) {
        if (pts == null || pts.size() < 2) return 0.0;
        double sum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            sum += dist3(pts.get(i - 1), pts.get(i));
        }
        return sum;
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
