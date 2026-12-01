package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Multi-roof ridge/valley composition planner (Phase 02.4.2.2-C / C.1).
 * <p>
 * First-batch executable when rectangular GABLE×GABLE, compatible eave elevations,
 * orthogonal ridges (when required), and verified junction edges.
 * Classification: GEOMETRY execution of USER/AI junction intent — no DESIGN_OVERRIDE.
 */
public final class RoofCompositionPlanner {
    private RoofCompositionPlanner() {}

    public enum Outcome {
        COMPOSED,
        INDEPENDENT,
        UNSUPPORTED,
        FALLBACK_RAW,
        REJECTED
    }

    public record DeferredCandidate(
            Component component,
            List<BlockPatch> shiftedPatches,
            Set<BlockPos> roofRoleCells,
            BlockPos flightOffset,
            Set<BlockPos> connectorAccess,
            RoofSurfaceQuery.Surface surface
    ) {}

    /** Verified USER/AI junction edge — composition may only modify along these. */
    public record VerifiedEdge(
            String roofIdA,
            String roofIdB,
            RoofJunctionIntent intent
    ) {
        public VerifiedEdge {
            roofIdA = roofIdA == null ? "" : roofIdA.trim();
            roofIdB = roofIdB == null ? "" : roofIdB.trim();
            intent = intent == null ? RoofJunctionIntent.UNSPECIFIED : intent;
        }

        public boolean matches(String a, String b) {
            if (a == null || b == null) return false;
            return (roofIdA.equalsIgnoreCase(a) && roofIdB.equalsIgnoreCase(b))
                    || (roofIdA.equalsIgnoreCase(b) && roofIdB.equalsIgnoreCase(a));
        }

        public boolean involves(String id) {
            if (id == null || id.isBlank()) return false;
            return roofIdA.equalsIgnoreCase(id) || roofIdB.equalsIgnoreCase(id);
        }
    }

    public record CompositionGroup(
            String groupId,
            RoofCompositionTrim.Topology topology,
            List<String> roofIds,
            List<VerifiedEdge> edges,
            boolean executable
    ) {
        public CompositionGroup {
            roofIds = roofIds == null ? List.of() : List.copyOf(roofIds);
            edges = edges == null ? List.of() : List.copyOf(edges);
            topology = topology == null ? RoofCompositionTrim.Topology.UNKNOWN : topology;
        }
    }

    /** Per-edge 3D grant cells produced by compose (seam/trim/voxel only). */
    public record EdgeGrantCells(
            VerifiedEdge edge,
            Set<Long> cells3d,
            Set<Long> xzBand
    ) {
        public EdgeGrantCells {
            edge = edge == null ? new VerifiedEdge("", "", RoofJunctionIntent.UNSPECIFIED) : edge;
            cells3d = cells3d == null ? Set.of() : Set.copyOf(cells3d);
            xzBand = xzBand == null ? Set.of() : Set.copyOf(xzBand);
        }
    }

    public record ComposeResult(
            boolean success,
            Outcome outcome,
            List<BlockPatch> composedPatches,
            Optional<CapabilityGap> gap,
            RoofCompositionTrim.Topology topology,
            List<RoofIntersectionCurves.CurveSet> curves,
            List<VerifiedEdge> edges,
            String detail,
            List<EdgeGrantCells> edgeGrants,
            Map<String, List<BlockPatch>> patchesByWriter,
            Map<BlockPos, String> cellWriter,
            RoofCompositionTrim.Topology authoredTopology,
            RoofCompositionTrim.Topology resolvedTopology,
            RoofCompositionTrim.Topology executedTopology
    ) {
        public ComposeResult {
            outcome = outcome == null ? Outcome.REJECTED : outcome;
            composedPatches = composedPatches == null ? List.of() : List.copyOf(composedPatches);
            curves = curves == null ? List.of() : List.copyOf(curves);
            edges = edges == null ? List.of() : List.copyOf(edges);
            detail = detail == null ? "" : detail;
            topology = topology == null ? RoofCompositionTrim.Topology.UNKNOWN : topology;
            edgeGrants = edgeGrants == null ? List.of() : List.copyOf(edgeGrants);
            patchesByWriter = patchesByWriter == null ? Map.of() : Map.copyOf(patchesByWriter);
            cellWriter = cellWriter == null ? Map.of() : Map.copyOf(cellWriter);
            authoredTopology = authoredTopology == null ? RoofCompositionTrim.Topology.UNKNOWN : authoredTopology;
            resolvedTopology = resolvedTopology == null ? topology : resolvedTopology;
            executedTopology = executedTopology == null ? topology : executedTopology;
        }

        public static ComposeResult skip() {
            return new ComposeResult(true, Outcome.INDEPENDENT, List.of(), Optional.empty(),
                    RoofCompositionTrim.Topology.UNKNOWN, List.of(), List.of(), "skip",
                    List.of(), Map.of(), Map.of(),
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN);
        }

        public static ComposeResult fail(CapabilityGap gap) {
            return new ComposeResult(false, Outcome.REJECTED, List.of(), Optional.of(gap),
                    RoofCompositionTrim.Topology.UNKNOWN, List.of(), List.of(),
                    gap == null ? "" : gap.code(),
                    List.of(), Map.of(), Map.of(),
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN);
        }

        public static ComposeResult unsupported(String detail) {
            return new ComposeResult(false, Outcome.UNSUPPORTED, List.of(),
                    Optional.of(new CapabilityGap(
                            "E_ROOF_COMPOSITION_UNSUPPORTED",
                            detail == null ? "unsupported roof composition" : detail,
                            "components[].ROOF",
                            List.of("Use rectangular equal-eave ortho gable junctions"))),
                    RoofCompositionTrim.Topology.UNKNOWN, List.of(), List.of(), detail,
                    List.of(), Map.of(), Map.of(),
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN,
                    RoofCompositionTrim.Topology.UNKNOWN);
        }
    }

    /** Roof ids that participate in an executable junction-intent composition group. */
    public static Set<String> deferredRoofIds(List<Component> components) {
        Set<String> out = new LinkedHashSet<>();
        for (CompositionGroup g : detectGroups(components)) {
            if (g.executable()) out.addAll(g.roofIds());
        }
        return out;
    }

    public static List<CompositionGroup> detectGroups(List<Component> components) {
        if (components == null || components.isEmpty()) return List.of();
        Map<String, Component> byId = new LinkedHashMap<>();
        for (Component c : components) {
            if (c == null) continue;
            String type = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
            if (!type.contains("ROOF")) continue;
            String id = idOf(c);
            if (!id.isEmpty()) byId.put(id, c);
        }

        Map<String, String> parent = new HashMap<>();
        for (String id : byId.keySet()) parent.put(id, id);
        List<VerifiedEdge> allEdges = new ArrayList<>();
        List<Component> roofs = new ArrayList<>(byId.values());
        for (int i = 0; i < roofs.size(); i++) {
            for (int j = i + 1; j < roofs.size(); j++) {
                var edgeResult = RoofJunctionIntent.forEdge(roofs.get(i), roofs.get(j));
                if (edgeResult.conflict() || edgeResult.isInactive()) continue;
                RoofJunctionIntent intent = edgeResult.intent();
                if (intent != RoofJunctionIntent.VALLEY_JOIN
                        && intent != RoofJunctionIntent.CROSS_GABLE
                        && intent != RoofJunctionIntent.MERGED_ROOF) {
                    continue;
                }
                String a = idOf(roofs.get(i));
                String b = idOf(roofs.get(j));
                union(parent, a, b);
                allEdges.add(new VerifiedEdge(a, b, intent));
            }
        }

        Map<String, List<String>> clusters = new LinkedHashMap<>();
        for (String id : byId.keySet()) {
            String root = find(parent, id);
            clusters.computeIfAbsent(root, k -> new ArrayList<>()).add(id);
        }

        List<CompositionGroup> groups = new ArrayList<>();
        int gi = 0;
        for (var e : clusters.entrySet()) {
            List<String> ids = e.getValue();
            if (ids.size() < 2) continue;
            ids.sort(String::compareTo);
            Set<String> idSet = new HashSet<>(ids);
            List<VerifiedEdge> groupEdges = new ArrayList<>();
            for (VerifiedEdge ve : allEdges) {
                if (idSet.contains(ve.roofIdA()) && idSet.contains(ve.roofIdB())) {
                    groupEdges.add(ve);
                }
            }
            if (groupEdges.isEmpty()) continue;

            boolean executable = true;
            // Level-2 freeze: relation analysis keeps 3+ clusters, but never execute them.
            if (ids.size() > 2) {
                executable = false;
            }
            List<Component> members = new ArrayList<>();
            for (String id : ids) {
                Component c = byId.get(id);
                members.add(c);
                if (!isRectangularGable(c)) executable = false;
                String slot = c.slotId() == null ? "" : c.slotId().trim();
                for (Component other : members) {
                    if (other == c) continue;
                    String os = other.slotId() == null ? "" : other.slotId().trim();
                    if (!slot.isEmpty() && !os.isEmpty() && !slot.equals(os)) {
                        executable = false;
                    }
                }
            }

            RoofCompositionTrim.Topology topo = detectTopologyFromMembers(members, groupEdges);
            if (topo == RoofCompositionTrim.Topology.UNKNOWN) executable = false;
            // Ortho ridge gate for envelope-style composition (L/CROSS); T may be parallel.
            if (executable && topo != RoofCompositionTrim.Topology.T
                    && !ridgesOrthogonalComponents(members)) {
                executable = false;
            }
            groups.add(new CompositionGroup("g" + (gi++), topo, List.copyOf(ids), groupEdges, executable));
        }
        return groups;
    }

    public static ComposeResult compose(List<DeferredCandidate> candidates) {
        return compose(candidates, null);
    }

    public static ComposeResult compose(List<DeferredCandidate> candidates, List<VerifiedEdge> authorizedEdges) {
        if (candidates == null || candidates.size() < 2) {
            return ComposeResult.skip();
        }
        // Level-2 freeze: pair composition only — never COMPOSED for 3+ roofs.
        if (candidates.size() > 2) {
            return ComposeResult.unsupported("Level-2 freeze: pair composition only");
        }
        for (DeferredCandidate c : candidates) {
            if (c.surface() == null || !c.surface().authoritative() || !c.surface().hasHeights()) {
                return ComposeResult.fail(new CapabilityGap(
                        "E_ROOF_COMPOSITION_MISSING_HEIGHTS",
                        "composition refused: missing authoritative surface heights for "
                                + (c.surface() == null ? "?" : c.surface().roofId()),
                        "components[].ROOF",
                        List.of("Ensure roofs emit before composition")));
            }
            if (!isRectangularGable(c.component())) {
                return ComposeResult.unsupported(
                        "non-rectangular or non-gable roof not eligible for first-batch composition: "
                                + idOf(c.component()));
            }
        }

        List<Component> comps = candidates.stream().map(DeferredCandidate::component).toList();
        Map<String, DeferredCandidate> byId = new LinkedHashMap<>();
        for (DeferredCandidate c : candidates) {
            byId.put(idOf(c.component()), c);
        }

        List<VerifiedEdge> edges = authorizedEdges;
        if (edges == null || edges.isEmpty()) {
            edges = verifyEdgesAmong(comps);
        }
        if (edges.isEmpty()) {
            return ComposeResult.unsupported("no verified junction edges among candidates");
        }

        RoofCompositionTrim.Topology authoredTopo = detectTopologyFromMembers(comps, edges);
        RoofCompositionTrim.Topology resolvedTopo = detectTopologyFromSurfaces(candidates, edges);
        if (resolvedTopo == RoofCompositionTrim.Topology.UNKNOWN) {
            resolvedTopo = authoredTopo;
        }
        // Host-bind may unify surface AABBs while component footprints still read L/T/CROSS —
        // prefer authored geometry (not CROSS_GABLE intent alone) for envelope gates.
        if ((resolvedTopo == RoofCompositionTrim.Topology.COINCIDENT
                || resolvedTopo == RoofCompositionTrim.Topology.CONTAINMENT)
                && (authoredTopo == RoofCompositionTrim.Topology.L
                || authoredTopo == RoofCompositionTrim.Topology.T
                || authoredTopo == RoofCompositionTrim.Topology.CROSS)) {
            resolvedTopo = authoredTopo;
        }
        if (resolvedTopo == RoofCompositionTrim.Topology.UNKNOWN
                || resolvedTopo == RoofCompositionTrim.Topology.CONTAINMENT
                || resolvedTopo == RoofCompositionTrim.Topology.COINCIDENT) {
            return ComposeResult.unsupported(
                    "could not classify executable L/T/CROSS from core footprints: " + resolvedTopo);
        }

        // E/F/G Task1: algorithm choice uses actual eaveY — not attachmentY alone.
        // Exact equal actual eaves → equal-eave envelope. Δeave≥1 → different-eave local.
        // Δeave==1 was previously absorbed into equal-eave via attach tol; require exact match.
        boolean equalActualEave = true;
        int eave0 = RoofHighLowRelation.actualEaveHeight(candidates.get(0).surface());
        for (DeferredCandidate c : candidates) {
            if (!RoofHighLowRelation.equalActualEave(candidates.get(0).surface(), c.surface(), 0)) {
                equalActualEave = false;
                break;
            }
        }
        boolean ridgesOrtho = ridgesOrthogonal(candidates);
        boolean topoOk = resolvedTopo == RoofCompositionTrim.Topology.L
                || resolvedTopo == RoofCompositionTrim.Topology.CROSS
                || resolvedTopo == RoofCompositionTrim.Topology.T;
        boolean allowEqualEaveEnvelope = equalActualEave && ridgesOrtho && topoOk;
        // Different-eave uses independent local intersection path — never drop equal-eave
        // and reuse global envelope trim on the whole overlap.
        boolean tryDifferentEaveLocal = !equalActualEave && ridgesOrtho
                && candidates.size() == 2
                && (topoOk
                || resolvedTopo == RoofCompositionTrim.Topology.CONTAINMENT
                || resolvedTopo == RoofCompositionTrim.Topology.UNKNOWN);
        if (!allowEqualEaveEnvelope && !tryDifferentEaveLocal) {
            String why = !ridgesOrtho ? "parallel/non-orthogonal ridges"
                    : (!topoOk ? "topology not envelope-eligible"
                    : "incompatible actual eave elevations without local-join eligibility eave0="
                    + eave0);
            return ComposeResult.unsupported("composition gates failed: " + why);
        }

        List<RoofSurfaceQuery.Surface> surfaces = candidates.stream()
                .map(DeferredCandidate::surface).toList();
        List<RoofCompositionTrim.EdgeBand> edgeBands = new ArrayList<>();
        List<RoofIntersectionCurves.CurveSet> allCurves = new ArrayList<>();
        List<DeferredCandidate> edgeA = new ArrayList<>();
        List<DeferredCandidate> edgeB = new ArrayList<>();
        List<Set<Long>> edgeDomains = new ArrayList<>();
        DifferentEaveLocalJoin.Plan differentEavePlan = null;

        for (VerifiedEdge ve : edges) {
            DeferredCandidate ca = byId.get(ve.roofIdA());
            DeferredCandidate cb = byId.get(ve.roofIdB());
            if (ca == null || cb == null) {
                for (var e : byId.entrySet()) {
                    if (ca == null && e.getKey().equalsIgnoreCase(ve.roofIdA())) ca = e.getValue();
                    if (cb == null && e.getKey().equalsIgnoreCase(ve.roofIdB())) cb = e.getValue();
                }
            }
            if (ca == null || cb == null) {
                return ComposeResult.fail(new CapabilityGap(
                        "E_ROOF_COMPOSITION_EDGE",
                        "verified edge missing candidate: " + ve.roofIdA() + "↔" + ve.roofIdB(),
                        "components[].ROOF",
                        List.of("Ensure peer roofs are deferred together")));
            }
            var a = ca.surface();
            var b = cb.surface();

            if (tryDifferentEaveLocal) {
                DifferentEaveLocalJoin.Plan plan = DifferentEaveLocalJoin.analyze(a, b);
                if (!plan.executable()) {
                    return ComposeResult.unsupported(
                            "different-eave local join refused: " + plan.outcome()
                                    + " (" + plan.detail() + ")");
                }
                differentEavePlan = plan;
                Set<Long> domain = plan.localBand();
                edgeBands.add(new RoofCompositionTrim.EdgeBand(ve.roofIdA(), ve.roofIdB(), domain));
                edgeDomains.add(domain);
                allCurves.add(plan.curves());
                edgeA.add(ca);
                edgeB.add(cb);
                continue;
            }

            Set<Long> domain = intersectKeys(
                    a.eaveFootprint().isEmpty() ? a.footprintMask() : a.eaveFootprint(),
                    b.eaveFootprint().isEmpty() ? b.footprintMask() : b.eaveFootprint());
            if (domain.isEmpty()) {
                domain = intersectKeys(a.surfaceHeightByXz().keySet(), b.surfaceHeightByXz().keySet());
            }
            if (domain.isEmpty()) {
                return ComposeResult.unsupported(
                        "no overlap domain for verified edge " + ve.roofIdA() + "↔" + ve.roofIdB());
            }
            if (domain.size() > RoofSurfaceIntersection.MAX_OVERLAP_CELLS) {
                return ComposeResult.fail(new CapabilityGap(
                        "E_ROOF_COMPOSITION_BUDGET",
                        "composition overlap budget exceeded",
                        "components[].ROOF",
                        List.of("Reduce roof overlap or split composition")));
            }
            var evidence = RoofSurfaceIntersection.analyze(a, b, domain);
            edgeBands.add(new RoofCompositionTrim.EdgeBand(ve.roofIdA(), ve.roofIdB(), domain));
            edgeDomains.add(domain);
            allCurves.add(RoofIntersectionCurves.fromEvidence(a, b, evidence));
            edgeA.add(ca);
            edgeB.add(cb);
        }

        Map<String, Set<BlockPos>> rolesById = new LinkedHashMap<>();
        for (DeferredCandidate c : candidates) {
            rolesById.put(idOf(c.component()), c.roofRoleCells() == null ? Set.of() : c.roofRoleCells());
        }
        List<List<BlockPatch>> lists = candidates.stream()
                .map(c -> List.copyOf(c.shiftedPatches())).toList();
        List<String> writerIds = candidates.stream().map(c -> idOf(c.component())).toList();
        RoofCompositionTrim.TrimResult trimResult;
        if (differentEavePlan != null && candidates.size() == 2) {
            trimResult = DifferentEaveLocalJoin.applyRetainedTrim(
                    differentEavePlan,
                    lists.get(0),
                    lists.get(1),
                    writerIds.get(0),
                    writerIds.get(1),
                    surfaces.get(0),
                    surfaces.get(1),
                    rolesById);
        } else {
            trimResult = RoofCompositionTrim.trimGroupRoleAware(
                    lists, writerIds, rolesById, surfaces, edgeBands, resolvedTopo, true);
        }

        Map<BlockPos, BlockPatch> merged = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>(trimResult.cellWriter());
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        for (var e : trimResult.patchesByWriter().entrySet()) {
            byWriter.put(e.getKey(), new ArrayList<>(e.getValue()));
            for (BlockPatch p : e.getValue()) {
                if (p != null) merged.put(new BlockPos(p.dx(), p.dy(), p.dz()), p);
            }
        }

        // A1: rebuild retained surfaces from TrimResult — not DeferredCandidate pre-trim surfaces.
        Map<String, RoofSurfaceQuery.Surface> retainedSurfaces = new LinkedHashMap<>();
        Map<String, List<BlockPatch>> retainedPatches = new LinkedHashMap<>();
        for (DeferredCandidate c : candidates) {
            String id = idOf(c.component());
            List<BlockPatch> kept = lookupWriterPatches(byWriter, id);
            retainedPatches.put(id, kept);
            retainedSurfaces.put(id, RoofSurfaceQuery.fromEmittedPatches(
                    c.component(),
                    kept,
                    c.surface() == null ? Set.of() : c.surface().intendedFootprint(),
                    c.surface() == null ? Set.of() : c.surface().openingProjection(),
                    c.surface() == null ? 0 : c.surface().attachmentY(),
                    c.roofRoleCells() == null ? Set.of() : c.roofRoleCells()));
        }

        List<RoofIntersectionCurves.CurveSet> labeledCurves = new ArrayList<>();
        List<EdgeGrantCells> edgeGrants = new ArrayList<>();
        for (int i = 0; i < edges.size(); i++) {
            VerifiedEdge edge = edges.get(i);
            String idA = idOf(edgeA.get(i).component());
            String idB = idOf(edgeB.get(i).component());
            RoofSurfaceQuery.Surface ra = retainedSurfaces.get(idA);
            RoofSurfaceQuery.Surface rb = retainedSurfaces.get(idB);
            Set<Long> domain = edgeDomains.get(i);
            // Analyze / curve on retained surfaces (post-trim), not pre-trim candidates.
            var retainedEvidence = RoofSurfaceIntersection.analyze(ra, rb, domain);
            var retainedCurves = RoofIntersectionCurves.fromEvidence(ra, rb, retainedEvidence);
            var relabeled = RoofIntersectionCurves.relabelAfterRetention(
                    retainedCurves, ra, rb, domain);
            labeledCurves.add(relabeled);

            boolean edgeNeedsJoin = edge.intent() == RoofJunctionIntent.VALLEY_JOIN
                    || edge.intent() == RoofJunctionIntent.CROSS_GABLE
                    || edge.intent() == RoofJunctionIntent.MERGED_ROOF;
            boolean edgeHasJoin = hasJoinEvidence(relabeled)
                    || hasStrongRetainedJoinAcrossBand(ra, rb, domain);
            if (edgeNeedsJoin && !edgeHasJoin) {
                return ComposeResult.unsupported(
                        "COMPOSED refused: edge " + edge.roofIdA() + "/" + edge.roofIdB()
                                + " lacks valley/ridge/hip join evidence on retained TrimResult surfaces");
            }
            var voxels = RoofCompositionVoxels.voxelizeCurves(
                    relabeled,
                    ra,
                    rb,
                    retainedPatches.getOrDefault(idA, List.of()),
                    retainedPatches.getOrDefault(idB, List.of()));
            // Seam voxels preferred; strong retained-band join (TrimResult surfaces) is
            // sufficient when curve voxelization yields empty (A1 evidence source = retention).
            if (edgeNeedsJoin && voxels.isEmpty() && !edgeHasJoin) {
                return ComposeResult.unsupported(
                        "COMPOSED refused: edge " + edge.roofIdA() + "/" + edge.roofIdB()
                                + " produced no seam voxels after retention");
            }
            // E/F/G Task3: grants are only cells that actually need junction mutation —
            // not every retained PLACE in the XZ domain band.
            LinkedHashSet<Long> grant3d = new LinkedHashSet<>();
            if (differentEavePlan != null) {
                grant3d.addAll(differentEavePlan.grantCells3d());
                for (BlockPatch v : voxels) {
                    if (v != null && MassBooleanComposition.inPackRange3(v.dx(), v.dy(), v.dz())) {
                        grant3d.add(MassBooleanComposition.pack3(v.dx(), v.dy(), v.dz()));
                    }
                }
            } else {
                for (BlockPatch p : trimResult.patches()) {
                    if (p == null) continue;
                    if (!MassBooleanComposition.inPackRange2(p.dx(), p.dz())) continue;
                    long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
                    if (!domain.contains(xz)) continue;
                    if (MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) {
                        grant3d.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
                    }
                }
            }
            for (BlockPatch v : voxels) {
                if (v == null) continue;
                BlockPos key = new BlockPos(v.dx(), v.dy(), v.dz());
                // Per-cell writer from local heights — not a single probe at domain.iterator().next().
                String cellOwner = seamWriterAt(idA, idB, ra, rb, v.dx(), v.dz());
                if (cellOwner == null || cellOwner.isBlank()) {
                    return ComposeResult.unsupported(
                            "COMPOSED refused: equal-height seam ownership unresolved without roofId");
                }
                merged.put(key, v);
                cellWriter.put(key, cellOwner);
                for (var e : byWriter.entrySet()) {
                    if (e.getKey().equals(cellOwner)) continue;
                    e.getValue().removeIf(p -> p != null
                            && p.dx() == v.dx() && p.dy() == v.dy() && p.dz() == v.dz());
                }
                byWriter.computeIfAbsent(cellOwner, k -> new ArrayList<>()).removeIf(p -> p != null
                        && p.dx() == v.dx() && p.dy() == v.dy() && p.dz() == v.dz());
                byWriter.computeIfAbsent(cellOwner, k -> new ArrayList<>()).add(v);
                if (MassBooleanComposition.inPackRange3(v.dx(), v.dy(), v.dz())) {
                    grant3d.add(MassBooleanComposition.pack3(v.dx(), v.dy(), v.dz()));
                }
            }
            edgeGrants.add(new EdgeGrantCells(edge, grant3d, domain));
        }

        List<BlockPatch> finalPatches = new ArrayList<>(merged.values());
        Map<String, List<BlockPatch>> frozenWriters = new LinkedHashMap<>();
        for (var e : byWriter.entrySet()) {
            frozenWriters.put(e.getKey(), List.copyOf(e.getValue()));
        }
        RoofCompositionTrim.Topology executedTopo = detectTopologyFromWriterPatches(frozenWriters, edges);
        if (!isSupportedExecutedTopology(executedTopo)) {
            return ComposeResult.unsupported(
                    "COMPOSED refused: executed topology not L/T/CROSS after retention: " + executedTopo);
        }

        String strategy = differentEavePlan != null ? "DIFFERENT_EAVE_LOCAL" : "EQUAL_EAVE_ENVELOPE";
        int eaveA = RoofHighLowRelation.actualEaveHeight(surfaces.get(0));
        int eaveB = RoofHighLowRelation.actualEaveHeight(surfaces.get(1));
        int trimA = differentEavePlan == null ? 0 : differentEavePlan.trimCells3dA().size();
        int trimB = differentEavePlan == null ? 0 : differentEavePlan.trimCells3dB().size();
        int seam3d = differentEavePlan == null ? 0 : differentEavePlan.seamCells3d().size();
        String detail = "composed;strategy=" + strategy
                + ";eaveA=" + eaveA + ";eaveB=" + eaveB
                + ";trimA=" + trimA + ";trimB=" + trimB
                + ";seam3d=" + seam3d;
        RoofCompositionAudit.recordStrategy(new RoofCompositionAudit.StrategyRecord(
                "",
                strategy,
                eaveA,
                eaveB,
                trimA,
                trimB,
                seam3d,
                writerIds,
                detail));

        return new ComposeResult(true, Outcome.COMPOSED, finalPatches,
                Optional.empty(), executedTopo, labeledCurves, edges, detail,
                edgeGrants, frozenWriters, Map.copyOf(cellWriter),
                authoredTopo, resolvedTopo, executedTopo);
    }

    public static List<VerifiedEdge> verifyEdgesAmong(List<Component> members) {
        List<VerifiedEdge> out = new ArrayList<>();
        if (members == null) return out;
        for (int i = 0; i < members.size(); i++) {
            for (int j = i + 1; j < members.size(); j++) {
                var er = RoofJunctionIntent.forEdge(members.get(i), members.get(j));
                if (er.conflict() || er.isInactive()) continue;
                RoofJunctionIntent intent = er.intent();
                if (intent != RoofJunctionIntent.VALLEY_JOIN
                        && intent != RoofJunctionIntent.CROSS_GABLE
                        && intent != RoofJunctionIntent.MERGED_ROOF) {
                    continue;
                }
                out.add(new VerifiedEdge(idOf(members.get(i)), idOf(members.get(j)), intent));
            }
        }
        return out;
    }

    /**
     * Geometry-based topology from core footprints — not member count or CROSS_GABLE alone.
     */
    static RoofCompositionTrim.Topology detectTopologyFromMembers(
            List<Component> members, List<VerifiedEdge> edges
    ) {
        if (members == null || members.size() < 2) return RoofCompositionTrim.Topology.UNKNOWN;
        if (members.size() == 2) {
            return classifyPairTopology(members.get(0), members.get(1));
        }
        // Multi-roof: derive from pairwise geometry of verified edges only.
        int cross = 0, tee = 0, ell = 0;
        Map<String, Component> byId = new LinkedHashMap<>();
        for (Component c : members) byId.put(idOf(c), c);
        for (VerifiedEdge ve : edges == null ? List.<VerifiedEdge>of() : edges) {
            Component a = byId.get(ve.roofIdA());
            Component b = byId.get(ve.roofIdB());
            if (a == null || b == null) continue;
            var t = classifyPairTopology(a, b);
            if (t == RoofCompositionTrim.Topology.CROSS) cross++;
            else if (t == RoofCompositionTrim.Topology.T) tee++;
            else if (t == RoofCompositionTrim.Topology.L) ell++;
        }
        if (cross > 0) return RoofCompositionTrim.Topology.CROSS;
        if (tee > 0 && members.size() >= 3) return RoofCompositionTrim.Topology.T;
        if (ell > 0) return RoofCompositionTrim.Topology.L;
        if (tee > 0) return RoofCompositionTrim.Topology.T;
        return RoofCompositionTrim.Topology.UNKNOWN;
    }

    static RoofCompositionTrim.Topology detectTopologyFromSurfaces(
            List<DeferredCandidate> candidates, List<VerifiedEdge> edges
    ) {
        if (candidates == null || candidates.size() < 2) return RoofCompositionTrim.Topology.UNKNOWN;
        Map<String, Rect> byId = new LinkedHashMap<>();
        for (DeferredCandidate c : candidates) {
            if (c == null || c.surface() == null) continue;
            Rect r = rectOfSurface(c.surface());
            if (r != null) byId.put(idOf(c.component()), r);
        }
        if (byId.size() < 2) return RoofCompositionTrim.Topology.UNKNOWN;
        if (candidates.size() == 2 && byId.size() == 2) {
            var it = byId.values().iterator();
            return classifyPairRects(it.next(), it.next());
        }
        int cross = 0, tee = 0, ell = 0;
        for (VerifiedEdge ve : edges == null ? List.<VerifiedEdge>of() : edges) {
            Rect a = byId.get(ve.roofIdA());
            Rect b = byId.get(ve.roofIdB());
            if (a == null || b == null) continue;
            var t = classifyPairRects(a, b);
            if (t == RoofCompositionTrim.Topology.CROSS) cross++;
            else if (t == RoofCompositionTrim.Topology.T) tee++;
            else if (t == RoofCompositionTrim.Topology.L) ell++;
        }
        if (cross > 0) return RoofCompositionTrim.Topology.CROSS;
        if (tee > 0 && candidates.size() >= 3) return RoofCompositionTrim.Topology.T;
        if (ell > 0) return RoofCompositionTrim.Topology.L;
        if (tee > 0) return RoofCompositionTrim.Topology.T;
        return RoofCompositionTrim.Topology.UNKNOWN;
    }

    private static boolean hasJoinEvidence(RoofIntersectionCurves.CurveSet curves) {
        if (curves == null) return false;
        if (curves.joinClass() == RoofSurfaceIntersection.JoinClass.VALLEY
                || curves.joinClass() == RoofSurfaceIntersection.JoinClass.RIDGE
                || curves.joinClass() == RoofSurfaceIntersection.JoinClass.HIP) {
            return true;
        }
        for (var seg : curves.segments()) {
            if (seg.label() == RoofIntersectionCurves.Label.VALLEY
                    || seg.label() == RoofIntersectionCurves.Label.RIDGE
                    || seg.label() == RoofIntersectionCurves.Label.HIP) {
                return true;
            }
        }
        return false;
    }

    /**
     * Strong retained-band join: require multiple VALLEY/RIDGE/HIP probes on TrimResult
     * surfaces — a single HIP among 64 samples is insufficient (02.4.2.3-A1).
     */
    private static boolean hasStrongRetainedJoinAcrossBand(
            RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b, Set<Long> band
    ) {
        if (a == null || b == null || band == null || band.isEmpty()) return false;
        int hits = 0;
        int checked = 0;
        // At least two distinct join probes — never a single HIP among dozens (A1).
        int need = 2;
        for (long xz : band) {
            var jc = RoofSurfaceIntersection.classifyAfterRetention(a, b, xz);
            if (jc == RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN) {
                jc = RoofSurfaceIntersection.classifyAtProbe(a, b, xz, -1);
            }
            checked++;
            if (jc == RoofSurfaceIntersection.JoinClass.VALLEY
                    || jc == RoofSurfaceIntersection.JoinClass.RIDGE
                    || jc == RoofSurfaceIntersection.JoinClass.HIP) {
                hits++;
            }
            if (hits >= need) return true;
            if (checked >= 128) break;
        }
        return hits >= need;
    }

    private static List<BlockPatch> lookupWriterPatches(
            Map<String, List<BlockPatch>> byWriter, String id
    ) {
        if (byWriter == null || id == null) return List.of();
        List<BlockPatch> list = byWriter.get(id);
        if (list != null) return list;
        for (var e : byWriter.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(id)) {
                return e.getValue() == null ? List.of() : e.getValue();
            }
        }
        return List.of();
    }

    /** Level-2 executable topologies only — COINCIDENT/UNKNOWN/CONTAINMENT refuse COMPOSED. */
    public static boolean isSupportedExecutedTopology(RoofCompositionTrim.Topology t) {
        return t == RoofCompositionTrim.Topology.L
                || t == RoofCompositionTrim.Topology.T
                || t == RoofCompositionTrim.Topology.CROSS;
    }

    /** Topology from final retained / accepted writer patch footprints (post trim+voxels). */
    public static RoofCompositionTrim.Topology detectTopologyFromWriterPatches(
            Map<String, List<BlockPatch>> patchesByWriter, List<VerifiedEdge> edges
    ) {
        if (patchesByWriter == null || patchesByWriter.size() < 2) {
            return RoofCompositionTrim.Topology.UNKNOWN;
        }
        Map<String, Rect> byId = new LinkedHashMap<>();
        for (var e : patchesByWriter.entrySet()) {
            Rect r = rectOfPatches(e.getValue());
            if (r != null) byId.put(e.getKey(), r);
        }
        if (byId.size() < 2) return RoofCompositionTrim.Topology.UNKNOWN;
        if (byId.size() == 2 && (edges == null || edges.size() <= 1)) {
            var it = byId.values().iterator();
            return classifyPairRects(it.next(), it.next());
        }
        int cross = 0, tee = 0, ell = 0;
        for (VerifiedEdge ve : edges == null ? List.<VerifiedEdge>of() : edges) {
            Rect a = lookupRect(byId, ve.roofIdA());
            Rect b = lookupRect(byId, ve.roofIdB());
            if (a == null || b == null) continue;
            var t = classifyPairRects(a, b);
            if (t == RoofCompositionTrim.Topology.CROSS) cross++;
            else if (t == RoofCompositionTrim.Topology.T) tee++;
            else if (t == RoofCompositionTrim.Topology.L) ell++;
        }
        if (cross > 0) return RoofCompositionTrim.Topology.CROSS;
        if (tee > 0 && byId.size() >= 3) return RoofCompositionTrim.Topology.T;
        if (ell > 0) return RoofCompositionTrim.Topology.L;
        if (tee > 0) return RoofCompositionTrim.Topology.T;
        if (byId.size() == 2) {
            var it = byId.values().iterator();
            return classifyPairRects(it.next(), it.next());
        }
        return RoofCompositionTrim.Topology.UNKNOWN;
    }

    private static Rect lookupRect(Map<String, Rect> byId, String id) {
        if (byId == null || id == null) return null;
        Rect r = byId.get(id);
        if (r != null) return r;
        for (var e : byId.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(id)) return e.getValue();
        }
        return null;
    }

    private static Rect rectOfPatches(List<BlockPatch> patches) {
        if (patches == null || patches.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        boolean any = false;
        for (BlockPatch p : patches) {
            if (p == null) continue;
            any = true;
            minX = Math.min(minX, p.dx());
            maxX = Math.max(maxX, p.dx());
            minZ = Math.min(minZ, p.dz());
            maxZ = Math.max(maxZ, p.dz());
        }
        if (!any) return null;
        return new Rect(minX, minZ, maxX + 1, maxZ + 1);
    }

    private static Rect rectOfSurface(RoofSurfaceQuery.Surface s) {
        if (s == null) return null;
        // Prefer intended/eave footprint AABB over raw min/max when available.
        Set<Long> fp = !s.intendedFootprint().isEmpty() ? s.intendedFootprint()
                : (!s.eaveFootprint().isEmpty() ? s.eaveFootprint() : s.footprintMask());
        if (fp != null && !fp.isEmpty()) {
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (long k : fp) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            if (minX <= maxX && minZ <= maxZ) {
                return new Rect(minX, minZ, maxX + 1, maxZ + 1);
            }
        }
        if (s.maxX() < s.minX() || s.maxZ() < s.minZ()) return null;
        return new Rect(s.minX(), s.minZ(), s.maxX() + 1, s.maxZ() + 1);
    }

    /** Public for tests. */
    public static RoofCompositionTrim.Topology classifyPairTopology(Component a, Component b) {
        Rect ra = rectOf(a);
        Rect rb = rectOf(b);
        return classifyPairRects(ra, rb);
    }

    static RoofCompositionTrim.Topology classifyPairRects(Rect ra, Rect rb) {
        if (ra == null || rb == null) return RoofCompositionTrim.Topology.UNKNOWN;

        int overlapW = Math.max(0, Math.min(ra.x1, rb.x1) - Math.max(ra.x0, rb.x0));
        int overlapD = Math.max(0, Math.min(ra.z1, rb.z1) - Math.max(ra.z0, rb.z0));
        boolean areaOverlap = overlapW > 0 && overlapD > 0;
        boolean edgeTouch = !areaOverlap && aabbsTouch(ra, rb);

        if (areaOverlap) {
            boolean coincident = ra.x0 == rb.x0 && ra.x1 == rb.x1 && ra.z0 == rb.z0 && ra.z1 == rb.z1;
            if (coincident) return RoofCompositionTrim.Topology.COINCIDENT;
            boolean aContainsB = ra.x0 <= rb.x0 && ra.x1 >= rb.x1 && ra.z0 <= rb.z0 && ra.z1 >= rb.z1
                    && (ra.width() > rb.width() + 1 || ra.depth() > rb.depth() + 1);
            boolean bContainsA = rb.x0 <= ra.x0 && rb.x1 >= ra.x1 && rb.z0 <= ra.z0 && rb.z1 >= ra.z1
                    && (rb.width() > ra.width() + 1 || rb.depth() > ra.depth() + 1);
            if (aContainsB || bContainsA) return RoofCompositionTrim.Topology.CONTAINMENT;
            // Prefer: each AABB sticks out on both sides of the overlap on its long axis.
            boolean aArmsX = ra.x0 < rb.x0 && ra.x1 > rb.x1;
            boolean aArmsZ = ra.z0 < rb.z0 && ra.z1 > rb.z1;
            boolean bArmsX = rb.x0 < ra.x0 && rb.x1 > ra.x1;
            boolean bArmsZ = rb.z0 < ra.z0 && rb.z1 > ra.z1;
            if ((aArmsX && bArmsZ) || (aArmsZ && bArmsX)) {
                return RoofCompositionTrim.Topology.CROSS;
            }
            // T: one roof's end overlaps the middle of the other (stem into bar).
            if (isTAbutment(ra, rb, overlapW, overlapD)) {
                return RoofCompositionTrim.Topology.T;
            }
            // L: corner / end-to-end with limited overlap (concave outer corner).
            if (isLCorner(ra, rb, overlapW, overlapD)) {
                return RoofCompositionTrim.Topology.L;
            }
            // Area overlap without clear arms — prefer T if one fully spans the other's width.
            if (overlapW >= Math.min(ra.width(), rb.width()) - 1
                    || overlapD >= Math.min(ra.depth(), rb.depth()) - 1) {
                return RoofCompositionTrim.Topology.T;
            }
            return RoofCompositionTrim.Topology.L;
        }
        if (edgeTouch) {
            // Edge-only contact: L if end-to-end corner; T if mid-side contact.
            if (isTEdgeTouch(ra, rb)) return RoofCompositionTrim.Topology.T;
            return RoofCompositionTrim.Topology.L;
        }
        return RoofCompositionTrim.Topology.UNKNOWN;
    }

    private static boolean isTAbutment(Rect a, Rect b, int ow, int od) {
        // True T: bar straddles stem on the cross-axis; stem protrudes on the approach axis
        // (end-into-side). Crossing-through both sides is CROSS, not T.
        if (ow <= 0 || od <= 0) return false;
        // Approach along Z: bar wider in X straddles stem; stem sticks out in Z on one side only.
        if (a.width() >= b.width() && a.x0 < b.x0 && a.x1 > b.x1
                && xorProtrude(b.z0 < a.z0, b.z1 > a.z1)) {
            return true;
        }
        if (b.width() >= a.width() && b.x0 < a.x0 && b.x1 > a.x1
                && xorProtrude(a.z0 < b.z0, a.z1 > b.z1)) {
            return true;
        }
        // Approach along X: bar deeper in Z straddles stem; stem sticks out in X on one side only.
        if (a.depth() >= b.depth() && a.z0 < b.z0 && a.z1 > b.z1
                && xorProtrude(b.x0 < a.x0, b.x1 > a.x1)) {
            return true;
        }
        if (b.depth() >= a.depth() && b.z0 < a.z0 && b.z1 > a.z1
                && xorProtrude(a.x0 < b.x0, a.x1 > b.x1)) {
            return true;
        }
        return false;
    }

    private static boolean xorProtrude(boolean neg, boolean pos) {
        return neg ^ pos;
    }

    private static boolean isLCorner(Rect a, Rect b, int ow, int od) {
        // Limited corner overlap: each extends beyond the other on different axes.
        boolean aBeyondX = a.x0 < b.x0 || a.x1 > b.x1;
        boolean aBeyondZ = a.z0 < b.z0 || a.z1 > b.z1;
        boolean bBeyondX = b.x0 < a.x0 || b.x1 > a.x1;
        boolean bBeyondZ = b.z0 < a.z0 || b.z1 > a.z1;
        return (aBeyondX && bBeyondZ) || (aBeyondZ && bBeyondX);
    }

    private static boolean isTEdgeTouch(Rect a, Rect b) {
        // Mid-side edge touch: shared face, smaller span centered on larger.
        if (a.x1 == b.x0 || b.x1 == a.x0) {
            int lo = Math.max(a.z0, b.z0);
            int hi = Math.min(a.z1, b.z1);
            if (hi <= lo) return false;
            Rect longer = a.depth() >= b.depth() ? a : b;
            Rect shorter = a.depth() >= b.depth() ? b : a;
            return shorter.z0 > longer.z0 && shorter.z1 < longer.z1;
        }
        if (a.z1 == b.z0 || b.z1 == a.z0) {
            int lo = Math.max(a.x0, b.x0);
            int hi = Math.min(a.x1, b.x1);
            if (hi <= lo) return false;
            Rect longer = a.width() >= b.width() ? a : b;
            Rect shorter = a.width() >= b.width() ? b : a;
            return shorter.x0 > longer.x0 && shorter.x1 < longer.x1;
        }
        return false;
    }

    private static boolean aabbsTouch(Rect a, Rect b) {
        boolean xTouch = a.x1 == b.x0 || b.x1 == a.x0;
        boolean zTouch = a.z1 == b.z0 || b.z1 == a.z0;
        boolean xOverlap = a.x0 < b.x1 && b.x0 < a.x1;
        boolean zOverlap = a.z0 < b.z1 && b.z0 < a.z1;
        return (xTouch && zOverlap) || (zTouch && xOverlap)
                || (xTouch && zTouch); // corner touch
    }

    private record Rect(int x0, int z0, int x1, int z1) {
        int width() { return x1 - x0; }
        int depth() { return z1 - z0; }
    }

    private static Rect rectOf(Component c) {
        if (c == null || c.relativePosition() == null || c.dimensions() == null) return null;
        Vec3i p = c.relativePosition();
        Dimensions d = c.dimensions();
        int w = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        return new Rect(p.x(), p.z(), p.x() + w, p.z() + depth);
    }

    /** Deterministic per-column seam writer from local heights (tie → lexicographic id). */
    static String seamWriterAt(
            String idA,
            String idB,
            RoofSurfaceQuery.Surface ra,
            RoofSurfaceQuery.Surface rb,
            int x,
            int z
    ) {
        if (!MassBooleanComposition.inPackRange2(x, z)) {
            return idA == null ? "" : idA;
        }
        long xz = MassBooleanComposition.pack2(x, z);
        Integer ha = ra == null ? null : ra.heightAt(xz);
        Integer hb = rb == null ? null : rb.heightAt(xz);
        if (ha == null && hb == null) {
            return geometricPreferWriter(idA, idB, ra, rb);
        }
        if (ha == null) return idB;
        if (hb == null) return idA;
        if (ha > hb) return idA;
        if (hb > ha) return idB;
        // Equal local height: never roofId lexicographic (rename must not flip materials).
        return geometricPreferWriter(idA, idB, ra, rb);
    }

    /**
     * Rename-stable seam ownership when heights tie. Uses geometry (rise/thickness/footprint/
     * ridge/host), never roof component id. Returns null when unresolved → caller refuses.
     */
    static String geometricPreferWriter(
            String idA,
            String idB,
            RoofSurfaceQuery.Surface ra,
            RoofSurfaceQuery.Surface rb
    ) {
        if (ra == null && rb == null) return null;
        if (ra == null) return idB;
        if (rb == null) return idA;
        if (ra.designRise() != rb.designRise()) {
            return ra.designRise() >= rb.designRise() ? idA : idB;
        }
        if (ra.thickness() != rb.thickness()) {
            return ra.thickness() >= rb.thickness() ? idA : idB;
        }
        int fa = ra.footprintMask() == null ? 0 : ra.footprintMask().size();
        int fb = rb.footprintMask() == null ? 0 : rb.footprintMask().size();
        if (fa != fb) return fa >= fb ? idA : idB;
        if (ra.ridgeAlongDepth() != rb.ridgeAlongDepth()) {
            return ra.ridgeAlongDepth() ? idA : idB;
        }
        String ha = ra.hostId() == null ? "" : ra.hostId();
        String hb = rb.hostId() == null ? "" : rb.hostId();
        int ch = ha.compareToIgnoreCase(hb);
        if (ch < 0) return idA;
        if (ch > 0) return idB;
        return null;
    }

    static boolean ridgesOrthogonal(List<DeferredCandidate> candidates) {
        if (candidates == null || candidates.size() < 2) return true;
        Boolean first = null;
        boolean sawOpposite = false;
        for (DeferredCandidate c : candidates) {
            boolean along = c.surface() != null
                    ? c.surface().ridgeAlongDepth()
                    : ridgeAlongDepth(c.component());
            if (first == null) first = along;
            else if (along != first) sawOpposite = true;
        }
        return sawOpposite;
    }

    public static boolean ridgesOrthogonalComponents(List<Component> members) {
        if (members == null || members.size() < 2) return true;
        Boolean first = null;
        boolean sawOpposite = false;
        for (Component c : members) {
            boolean along = ridgeAlongDepth(c);
            if (first == null) first = along;
            else if (along != first) sawOpposite = true;
        }
        return sawOpposite;
    }

    /**
     * Rectangular gable eligibility: resolved kind + rectangular core AABB (dims present,
     * no irregular region mask). Classification: GEOMETRY gate — not a style default.
     */
    public static boolean isRectangularGable(Component c) {
        if (c == null || c.params() == null) return false;
        if (c.dimensions() == null || c.relativePosition() == null) return false;
        int w = c.dimensions().width();
        int d = c.dimensions().depth();
        if (w < 2 || d < 2) return false;
        // Irregular authored mask → not first-batch rectangular.
        Object mask = c.params().get("roof_region_mask");
        if (mask instanceof java.util.Collection<?> col && !col.isEmpty()) {
            // Unique packed cells must fill the AABB exactly (not size-only).
            LinkedHashSet<Long> uniq = new LinkedHashSet<>();
            for (Object o : col) {
                if (o instanceof Number n) uniq.add(n.longValue());
                else if (o != null) {
                    try {
                        uniq.add(Long.parseLong(String.valueOf(o)));
                    } catch (NumberFormatException ignored) {
                        return false;
                    }
                }
            }
            if (uniq.size() != (long) w * (long) d) return false;
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    if (!uniq.contains(MassBooleanComposition.pack2(x, z))) return false;
                }
            }
        }
        Object rt = c.params().get("roof_type");
        if (rt == null) rt = c.params().get("roofType");
        if (rt == null) return false;
        String s = String.valueOf(rt).trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (!("gable".equals(s) || "xuanshan".equals(s) || "cross_gable".equals(s)
                || "crossgable".equals(s))) {
            return false;
        }
        // Exclude known non-rect / multi-eave traditional keywords in type.
        Object style = c.params().get("roof_style");
        if (style != null) {
            String st = String.valueOf(style).trim().toLowerCase(Locale.ROOT);
            if (st.contains("hip") || st.contains("mansard") || st.contains("dome")
                    || st.contains("cone") || st.contains("xieshan") || st.contains("wudian")) {
                return false;
            }
        }
        return true;
    }

    private static boolean ridgeAlongDepth(Component c) {
        if (c == null || c.dimensions() == null) return true;
        int w = Math.max(1, c.dimensions().width());
        int d = Math.max(1, c.dimensions().depth());
        if (c.params() != null) {
            Object raw = c.params().get("ridge_axis");
            if (raw == null) raw = c.params().get("ridgeAxis");
            if (raw != null) {
                String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
                if ("z".equals(s) || "depth".equals(s)) return true;
                if ("x".equals(s) || "width".equals(s)) return false;
            }
        }
        return d >= w;
    }

    private static Set<Long> intersectKeys(Set<Long> a, Set<Long> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        Set<Long> small = a.size() <= b.size() ? a : b;
        Set<Long> large = a.size() <= b.size() ? b : a;
        for (long k : small) {
            if (large.contains(k)) out.add(k);
        }
        return out;
    }

    static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object v = c.params().get("component_id");
        if (v == null) v = c.params().get("componentId");
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String find(Map<String, String> parent, String x) {
        String p = parent.get(x);
        if (p == null) return x;
        if (!p.equals(x)) {
            p = find(parent, p);
            parent.put(x, p);
        }
        return p;
    }

    private static void union(Map<String, String> parent, String a, String b) {
        String ra = find(parent, a);
        String rb = find(parent, b);
        if (!Objects.equals(ra, rb)) parent.put(ra, rb);
    }
}
