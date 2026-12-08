package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.AssetBlockTransform;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;

/**
 * General inter-tier architectural attachment executor
 * (Phase 02.4.3-D.2 Tasks 3–5, closed in Phase 02.4.3-E.0 Tasks 0.2–0.7).
 *
 * <p>Key production invariants:
 * <ul>
 *   <li><b>Exact domain semantics</b>: {@code UNDER_EAVE_ARRAY} consumes real roof {@code UNDER_EAVE}
 *       topology edges; {@code WALL_CORNICE} consumes {@code HOST_WALL_BAND}; {@code TERRACE_RAILING}
 *       consumes multi-elevation outer/inner {@code TERRACE_EDGE}; {@code JUNCTION_MOLDING} consumes
 *       3D {@code ROOF_HOST_JUNCTION}; {@code COLONNADE}/{@code BEAM_RING} follow real host contours.</li>
 *   <li><b>Scoped physical support ownership</b>: ZERO {@code SupportOwnershipScope.UNRESTRICTED} calls;
 *       every physical check restricts support to the owning host, authorized target roof/peer, and
 *       self-attachments.</li>
 *   <li><b>Order-independent column/beam dependency</b>: {@code COLONNADE} always resolves before
 *       {@code BEAM_RING} regardless of JSON order; {@code BEAM_RING} connects surviving column tops
 *       and verifies real column-beam contact.</li>
 *   <li><b>Continuous segment sweeps &amp; transactional rollback</b>: {@code JUNCTION_MOLDING} and
 *       {@code TERRACE_RAILING} track contiguous segments, bridge elevation steps, roll back isolated
 *       1-block debris atomically via {@code createdKeys}, and re-verify support after rollback.</li>
 *   <li><b>Captured component coordinate fidelity</b>: enforces exact {@code allowedFacings} and
 *       rotates relative to {@code anchorFacing} without double-applying anchor offsets.</li>
 * </ul>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class GeneralArchitecturalAttachmentExecutor {
    public static final String WRITER_TYPE = "INTER_TIER_ATTACHMENT";

    private static final ThreadLocal<Map<String, ExecutionResult>> LAST_RESULTS =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private static final ThreadLocal<InterTierArchitecturalDomain.DomainGraph> LAST_DOMAIN_GRAPH =
            new ThreadLocal<>();

    public record SpecTrace(
            String kind,
            String domainKind,
            String status,
            int placedCount,
            int omittedCount,
            int instanceCount,
            int segmentCount,
            List<String> targetEdgeIds,
            String ownershipScope,
            String reason
    ) {
        public SpecTrace(String kind, String status, int placedCount, int omittedCount, String reason) {
            this(kind, "", status, placedCount, omittedCount, 0, 0, List.of(), "", reason);
        }

        public SpecTrace {
            targetEdgeIds = targetEdgeIds == null ? List.of() : List.copyOf(targetEdgeIds);
            domainKind = domainKind == null ? "" : domainKind;
            ownershipScope = ownershipScope == null ? "" : ownershipScope;
            reason = reason == null ? "" : reason;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            if (!domainKind.isEmpty()) m.put("domainKind", domainKind);
            m.put("status", status);
            m.put("placedCount", placedCount);
            m.put("omittedCount", omittedCount);
            m.put("instanceCount", instanceCount);
            m.put("segmentCount", segmentCount);
            if (!targetEdgeIds.isEmpty()) m.put("targetEdgeIds", targetEdgeIds);
            if (!ownershipScope.isEmpty()) m.put("ownershipScope", ownershipScope);
            if (!reason.isEmpty()) m.put("reason", reason);
            return m;
        }
    }

    public record ExecutionResult(
            List<BlockPatch> patches,
            List<String> softWarnings,
            CapabilityGap failureGap,
            List<SpecTrace> traces
    ) {
        public static final ExecutionResult EMPTY = new ExecutionResult(List.of(), List.of(), null, List.of());
        public boolean failed() { return failureGap != null; }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("writerType", WRITER_TYPE);
            m.put("placedCount", patches.size());
            m.put("failed", failed());
            if (failureGap != null) {
                m.put("failureCode", failureGap.code());
                m.put("failureMessage", failureGap.message());
            }
            m.put("softWarnings", softWarnings);
            m.put("specs", traces.stream().map(SpecTrace::toMap).toList());
            return m;
        }
    }

    /** Records actual surviving column geometry so {@code BEAM_RING} depends on real placed columns. */
    private record ColonnadeState(
            List<BlockPos> survivingTops,
            List<List<BlockPos>> contourRuns,
            int beamY,
            int outwardOffset
    ) {}

    private record SweepSegment(
            List<BlockPos> cells,
            List<Long> createdKeys
    ) {}

    private GeneralArchitecturalAttachmentExecutor() {}

    public static void clearAudit() {
        LAST_RESULTS.get().clear();
        LAST_DOMAIN_GRAPH.remove();
    }

    public static void recordDomainGraph(InterTierArchitecturalDomain.DomainGraph graph) {
        LAST_DOMAIN_GRAPH.set(graph == null ? InterTierArchitecturalDomain.DomainGraph.EMPTY : graph);
    }

    public static InterTierArchitecturalDomain.DomainGraph lastDomainGraph() {
        var g = LAST_DOMAIN_GRAPH.get();
        return g == null ? InterTierArchitecturalDomain.DomainGraph.EMPTY : g;
    }

    public static ExecutionResult lastExecution(String ownerId) {
        return ownerId == null ? null : LAST_RESULTS.get().get(ownerId);
    }

    public static ExecutionResult execute(
            Component ownerComp,
            String ownerId,
            MultiTierRoofContract.ResolvedPenetrationDomain hostDomain,
            InterTierArchitecturalDomain.DomainGraph domainGraph,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            ComponentLibrarySnapshot snapshot
    ) {
        if (ownerComp == null || ownerComp.params() == null) return ExecutionResult.EMPTY;
        List<InterTierArchitecturalDomain.AttachmentSpec> rawSpecs;
        try {
            rawSpecs = InterTierArchitecturalDomain.parse(ownerComp.params());
        } catch (RoofGeometryContract.ParameterFault fault) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), fault.gap(ownerComp), List.of());
            if (ownerId != null) LAST_RESULTS.get().put(ownerId, res);
            return res;
        }
        if (rawSpecs.isEmpty()) return ExecutionResult.EMPTY;

        // Task 0.4: Canonical dependency ordering — COLONNADE always executes BEFORE BEAM_RING
        // regardless of JSON array order so valid plans are order-independent.
        List<InterTierArchitecturalDomain.AttachmentSpec> orderedSpecs = new ArrayList<>(rawSpecs.size());
        for (var s : rawSpecs) if (s.kind() == InterTierArchitecturalDomain.AttachmentKind.COLONNADE) orderedSpecs.add(s);
        for (var s : rawSpecs) if (s.kind() == InterTierArchitecturalDomain.AttachmentKind.BEAM_RING) orderedSpecs.add(s);
        for (var s : rawSpecs) {
            if (s.kind() != InterTierArchitecturalDomain.AttachmentKind.COLONNADE
                    && s.kind() != InterTierArchitecturalDomain.AttachmentKind.BEAM_RING) {
                orderedSpecs.add(s);
            }
        }

        ComponentLibrarySnapshot activeSnap = snapshot == null
                ? ComponentLibrarySnapshot.fromBuiltinAssetLibrary() : snapshot;
        InterTierArchitecturalDomain.DomainGraph graph = domainGraph == null
                ? InterTierArchitecturalDomain.DomainGraph.EMPTY : domainGraph;
        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        Map<Long, BlockState> placedState = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        List<SpecTrace> traces = new ArrayList<>();
        List<ColonnadeState> colonnades = new ArrayList<>();

        for (var spec : orderedSpecs) {
            ExecutionResult one = switch (spec.kind()) {
                case COLONNADE -> executeColonnade(
                        ownerId, spec, hostDomain, graph,
                        graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE),
                        occupancy, voids, placed, placedState, warnings, colonnades);
                case BEAM_RING -> executeBeamRing(
                        ownerId, spec, hostDomain, graph,
                        graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE),
                        colonnades, occupancy, voids, placed, placedState, warnings);
                case JUNCTION_MOLDING -> executeContinuousDomainSweep(
                        ownerId, "junction_molding", InterTierArchitecturalDomain.DomainKind.ROOF_HOST_JUNCTION,
                        spec, graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.ROOF_HOST_JUNCTION),
                        occupancy, voids, placed, placedState, warnings);
                case TERRACE_RAILING -> executeContinuousDomainSweep(
                        ownerId, "terrace_railing", InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE,
                        spec, graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE),
                        occupancy, voids, placed, placedState, warnings);
                case WALL_CORNICE -> executeAssetArray(
                        ownerId, InterTierArchitecturalDomain.DomainKind.HOST_WALL_BAND,
                        spec, graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.HOST_WALL_BAND),
                        occupancy, voids, activeSnap, placed, placedState, warnings);
                case UNDER_EAVE_ARRAY -> executeAssetArray(
                        ownerId, InterTierArchitecturalDomain.DomainKind.UNDER_EAVE,
                        spec, graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.UNDER_EAVE),
                        occupancy, voids, activeSnap, placed, placedState, warnings);
            };
            traces.addAll(one.traces());
            if (one.failed()) {
                ExecutionResult fail = new ExecutionResult(List.of(), List.copyOf(warnings), one.failureGap(), List.copyOf(traces));
                if (ownerId != null) LAST_RESULTS.get().put(ownerId, fail);
                return fail;
            }
        }
        ExecutionResult res = new ExecutionResult(List.copyOf(placed.values()), List.copyOf(warnings), null, List.copyOf(traces));
        if (ownerId != null) LAST_RESULTS.get().put(ownerId, res);
        return res;
    }

    // ── Task 0.3: Scoped Support Ownership ──────────────────────────────────────────────────────

    private static RoofComponentSupportUtil.SupportOwnershipScope hostScope(
            String ownerId, InterTierArchitecturalDomain.DomainGraph graph
    ) {
        Set<String> allowed = new LinkedHashSet<>();
        if (ownerId != null && !ownerId.isBlank()) {
            allowed.add(ownerId);
            allowed.add(ownerId + "#inter_tier");
            if (graph != null) {
                for (var e : graph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.UNDER_EAVE)) {
                    if (e.relatedId() != null && !e.relatedId().isBlank()) {
                        allowed.add(e.relatedId());
                    }
                }
            }
        }
        return new RoofComponentSupportUtil.SupportOwnershipScope(null, ownerId, allowed);
    }

    private static RoofComponentSupportUtil.SupportOwnershipScope edgeScope(
            String ownerId, InterTierArchitecturalDomain.DomainEdge edge
    ) {
        Set<String> allowed = new LinkedHashSet<>();
        if (ownerId != null && !ownerId.isBlank()) {
            allowed.add(ownerId);
            allowed.add(ownerId + "#inter_tier");
        }
        String roofId = null;
        if (edge != null && edge.relatedId() != null && !edge.relatedId().isBlank()) {
            String rel = edge.relatedId().toLowerCase(Locale.ROOT);
            if (!rel.equals("north") && !rel.equals("south") && !rel.equals("east") && !rel.equals("west")) {
                roofId = edge.relatedId();
                allowed.add(roofId);
            }
        }
        return new RoofComponentSupportUtil.SupportOwnershipScope(roofId, ownerId, allowed);
    }

    private static String scopeLabel(RoofComponentSupportUtil.SupportOwnershipScope scope) {
        return "host=" + (scope.hostId() == null ? "" : scope.hostId())
                + (scope.roofId() == null ? "" : ",roof=" + scope.roofId())
                + ",allowed=" + scope.allowedOwnerIds();
    }

    // ── Task 0.1 + 0.3 + 0.4: Contour-Following Colonnade & Connected Beam Ring ─────────────────

    private static ExecutionResult executeColonnade(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            MultiTierRoofContract.ResolvedPenetrationDomain dom,
            InterTierArchitecturalDomain.DomainGraph graph,
            List<InterTierArchitecturalDomain.DomainEdge> terraceEdges,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings,
            List<ColonnadeState> colonnadesOut
    ) {
        if (dom == null || terraceEdges.isEmpty()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, "colonnade", "no_terrace_domain", 0, 1, warnings);
            }
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("colonnade", "COLUMN_GRID", "SKIPPED", 0, 0, 0, 0, List.of(), "", "no_terrace_domain")));
        }

        Set<String> open = new HashSet<>(spec.openSides());
        int colH = spec.height();
        int step = spec.spacing();
        var scope = hostScope(ownerId, graph);
        List<String> usedIds = new ArrayList<>();
        List<List<BlockPos>> contourRuns = new ArrayList<>();
        Set<BlockPos> colBases = new LinkedHashSet<>();

        // Sample columns along real ordered terrace contours (supports L-shape, courtyard, stepped decks!)
        int primaryTopY = terraceEdges.stream().mapToInt(InterTierArchitecturalDomain.DomainEdge::baseY).max().orElse(dom.maxY());
        for (var edge : terraceEdges) {
            if (open.contains(edge.cardinalSide())) continue;
            if (edge.baseY() != primaryTopY) continue;
            usedIds.add(edge.id());
            List<BlockPos> shiftedRun = new ArrayList<>(edge.cells().size());
            for (BlockPos cell : edge.cells()) {
                int bx = cell.getX() + edge.outwardDx() * spec.outwardOffset();
                int by = cell.getY() + 1 + spec.verticalOffset();
                int bz = cell.getZ() + edge.outwardDz() * spec.outwardOffset();
                shiftedRun.add(new BlockPos(bx, by, bz));
            }
            if (shiftedRun.isEmpty()) continue;
            contourRuns.add(shiftedRun);
            for (int i = 0; i < shiftedRun.size(); i += step) {
                colBases.add(shiftedRun.get(i));
            }
            colBases.add(shiftedRun.get(shiftedRun.size() - 1));
        }

        int count = 0, omitted = 0, instances = 0;
        List<BlockPos> survivingTops = new ArrayList<>();
        for (BlockPos base : colBases) {
            List<RoofComponentSupportUtil.VoxelCandidate> colUnit = new ArrayList<>(colH);
            for (int dy = 0; dy < colH; dy++) {
                colUnit.add(new RoofComponentSupportUtil.VoxelCandidate(base.getX(), base.getY() + dy, base.getZ(), spec.material()));
            }
            var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                    colUnit, Map.of(), occupancy, voids, placed, placedState, true, scope);
            if (!phys.valid()) {
                if (spec.strictAttachment()) {
                    return failGap(ownerId, "colonnade", phys.failureReason(), count, omitted + 1, warnings);
                }
                omitted++;
                continue;
            }
            count += commitUnit(colUnit, placed, placedState);
            instances++;
            survivingTops.add(new BlockPos(base.getX(), base.getY() + colH - 1, base.getZ()));
        }
        int expectedBeamY = primaryTopY + 1 + colH + spec.verticalOffset();
        colonnadesOut.add(new ColonnadeState(List.copyOf(survivingTops), List.copyOf(contourRuns), expectedBeamY, spec.outwardOffset()));
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("colonnade", "COLUMN_GRID", count > 0 ? "PLACED" : "OMITTED",
                        count, omitted, instances, contourRuns.size(), usedIds, scopeLabel(scope), "")));
    }

    private static ExecutionResult executeBeamRing(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            MultiTierRoofContract.ResolvedPenetrationDomain dom,
            InterTierArchitecturalDomain.DomainGraph graph,
            List<InterTierArchitecturalDomain.DomainEdge> terraceEdges,
            List<ColonnadeState> colonnades,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (dom == null || terraceEdges.isEmpty()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, "beam_ring", "no_terrace_domain", 0, 1, warnings);
            }
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("beam_ring", "BEAM_SPAN", "SKIPPED", 0, 0, 0, 0, List.of(), "", "no_terrace_domain")));
        }

        var scope = hostScope(ownerId, graph);
        Set<String> open = new HashSet<>(spec.openSides());
        int primaryTopY = terraceEdges.stream().mapToInt(InterTierArchitecturalDomain.DomainEdge::baseY).max().orElse(dom.maxY());
        int beamY = primaryTopY + 1 + spec.height() + spec.verticalOffset();

        // Find matching colonnade (if any) to verify actual column-top connectivity!
        ColonnadeState matchedCol = null;
        for (var cs : colonnades) {
            if (cs.beamY() == beamY && cs.outwardOffset() == spec.outwardOffset()) {
                matchedCol = cs;
                break;
            }
        }
        Set<Long> survivingColTopXz = new HashSet<>();
        if (matchedCol != null) {
            for (BlockPos top : matchedCol.survivingTops()) {
                survivingColTopXz.add(MassBooleanComposition.pack2(top.getX(), top.getZ()));
            }
            if (survivingColTopXz.isEmpty()) {
                String reason = "no_surviving_colonnade_tops";
                if (spec.strictAttachment()) {
                    return failGap(ownerId, "beam_ring", reason, 0, 1, warnings);
                }
                warnings.add("omitted beam_ring on " + ownerId + ": " + reason);
                return new ExecutionResult(List.of(), warnings, null,
                        List.of(new SpecTrace("beam_ring", "BEAM_SPAN", "OMITTED", 0, 1, 0, 0, List.of(), scopeLabel(scope), reason)));
            }
        }

        // Build per-contour beam spans (respecting L-shape / courtyard / open_sides) and validate each span!
        List<String> usedIds = new ArrayList<>();
        List<RoofComponentSupportUtil.VoxelCandidate> allRing = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int connectedSpans = 0;

        for (var edge : terraceEdges) {
            if (open.contains(edge.cardinalSide())) continue;
            if (edge.baseY() != primaryTopY) continue;
            usedIds.add(edge.id());
            List<BlockPos> run = new ArrayList<>(edge.cells().size());
            for (BlockPos cell : edge.cells()) {
                int bx = cell.getX() + edge.outwardDx() * spec.outwardOffset();
                int bz = cell.getZ() + edge.outwardDz() * spec.outwardOffset();
                run.add(new BlockPos(bx, beamY, bz));
            }
            if (matchedCol != null) {
                // Only keep spans between actual surviving column tops on this contour run!
                int firstSup = -1, lastSup = -1;
                for (int i = 0; i < run.size(); i++) {
                    if (survivingColTopXz.contains(MassBooleanComposition.pack2(run.get(i).getX(), run.get(i).getZ()))) {
                        if (firstSup < 0) firstSup = i;
                        lastSup = i;
                    }
                }
                if (firstSup < 0) continue;
                run = run.subList(firstSup, lastSup + 1);
            }
            if (!run.isEmpty()) {
                connectedSpans++;
                for (BlockPos bp : run) {
                    addBeamCell(allRing, seen, bp.getX(), bp.getY(), bp.getZ(), spec.material());
                }
            }
        }

        if (allRing.isEmpty()) {
            String reason = "empty_beam_span";
            if (spec.strictAttachment()) {
                return failGap(ownerId, "beam_ring", reason, 0, 1, warnings);
            }
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("beam_ring", "BEAM_SPAN", "OMITTED", 0, 1, 0, 0, usedIds, scopeLabel(scope), reason)));
        }

        // Validate atomic beam ring connectivity & scoped physical support (against committed columns or host walls)
        var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                allRing, Map.of(), occupancy, voids, placed, placedState, true, scope);
        if (!phys.valid()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, "beam_ring", phys.failureReason(), 0, 1, warnings);
            }
            warnings.add("omitted beam_ring on " + ownerId + ": " + phys.failureReason());
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("beam_ring", "BEAM_SPAN", "OMITTED", 0, 1, 0, 0, usedIds, scopeLabel(scope), phys.failureReason())));
        }
        int count = commitUnit(allRing, placed, placedState);
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("beam_ring", "BEAM_SPAN", "PLACED", count, 0, 1, connectedSpans, usedIds, scopeLabel(scope), "")));
    }

    // ── Task 0.5: Shared Continuous Segment Sweep with Bridging & Transactional Rollback ────────

    private static ExecutionResult executeContinuousDomainSweep(
            String ownerId,
            String kindId,
            InterTierArchitecturalDomain.DomainKind domainKind,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            List<InterTierArchitecturalDomain.DomainEdge> edges,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (edges.isEmpty()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, kindId, "no_matching_domain_edges", 0, 1, warnings);
            }
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace(kindId, domainKind.name(), "SKIPPED", 0, 0, 0, 0, List.of(), "", "no_matching_domain_edges")));
        }

        Set<String> open = new HashSet<>(spec.openSides());
        int totalCount = 0, totalOmitted = 0, totalSegments = 0;
        List<String> usedIds = new ArrayList<>();
        String lastScope = "";

        for (var edge : edges) {
            if (!open.isEmpty() && open.contains(edge.cardinalSide())) continue;
            usedIds.add(edge.id());
            var scope = edgeScope(ownerId, edge);
            lastScope = scopeLabel(scope);

            List<SweepSegment> retainedSegments = new ArrayList<>();
            List<BlockPos> currentSegCells = new ArrayList<>();
            List<Long> currentSegCreated = new ArrayList<>();
            BlockPos prevBase = null;

            for (BlockPos cell : edge.cells()) {
                int bx = cell.getX() + edge.outwardDx() * spec.outwardOffset();
                int by = cell.getY() + 1 + spec.verticalOffset();
                int bz = cell.getZ() + edge.outwardDz() * spec.outwardOffset();

                List<RoofComponentSupportUtil.VoxelCandidate> slice = new ArrayList<>();
                for (int dy = 0; dy < spec.height(); dy++) {
                    slice.add(new RoofComponentSupportUtil.VoxelCandidate(bx, by + dy, bz, spec.material()));
                }
                // Bridge vertical step between consecutive ordered cells (|dy| >= 1)
                if (prevBase != null && Math.abs(by - prevBase.getY()) >= 1
                        && Math.abs(bx - prevBase.getX()) + Math.abs(bz - prevBase.getZ()) <= 2) {
                    int loY = Math.min(prevBase.getY(), by);
                    int hiY = Math.max(prevBase.getY(), by);
                    int bridgeX = by > prevBase.getY() ? prevBase.getX() : bx;
                    int bridgeZ = by > prevBase.getY() ? prevBase.getZ() : bz;
                    for (int sy = loY; sy <= hiY; sy++) {
                        slice.add(new RoofComponentSupportUtil.VoxelCandidate(bridgeX, sy, bridgeZ, spec.material()));
                    }
                }

                var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                        slice, Map.of(), occupancy, voids, placed, placedState, false, scope);
                if (!phys.valid()) {
                    if ("already_placed".equals(phys.failureReason())) {
                        prevBase = new BlockPos(bx, by, bz);
                        continue;
                    }
                    if (spec.strictAttachment()) {
                        return failGap(ownerId, kindId, phys.failureReason(), totalCount, totalOmitted + 1, warnings);
                    }
                    totalOmitted++;
                    if (!currentSegCells.isEmpty()) {
                        retainedSegments.add(new SweepSegment(currentSegCells, currentSegCreated));
                        currentSegCells = new ArrayList<>();
                        currentSegCreated = new ArrayList<>();
                    }
                    prevBase = null;
                    continue;
                }

                List<Long> newlyCreated = commitUnitReturningKeys(slice, placed, placedState);
                currentSegCells.add(new BlockPos(bx, by, bz));
                currentSegCreated.addAll(newlyCreated);
                totalCount += newlyCreated.size();
                prevBase = new BlockPos(bx, by, bz);
            }
            if (!currentSegCells.isEmpty()) {
                retainedSegments.add(new SweepSegment(currentSegCells, currentSegCreated));
            }

            // Phase E.1 Task 0.5 & E.1.1 Task 8.3: Transactional rollback of isolated 1-cell debris OR
            // physically disconnected segments (6-neighbor voxel BFS + real block-model face contact),
            // followed by cross-segment fixed-point support re-verification.
            int rolledBackSegments = 0;
            if (edge.cells().size() >= 2 && !retainedSegments.isEmpty()) {
                boolean changed = true;
                while (changed) {
                    changed = false;
                    Iterator<SweepSegment> it = retainedSegments.iterator();
                    while (it.hasNext()) {
                        SweepSegment seg = it.next();
                        boolean isolatedDebris = seg.cells().size() < 2 && seg.createdKeys().size() <= spec.height();
                        boolean disconnected = !isolatedDebris && !isSegmentPhysicallyConnected(seg, placed, placedState);
                        boolean lostSupport = !isolatedDebris && !disconnected
                                && !verifySegmentHasSupport(seg, occupancy, voids, placed, placedState, scope);
                        if (isolatedDebris || disconnected || lostSupport) {
                            for (long k : seg.createdKeys()) {
                                placed.remove(k);
                                placedState.remove(k);
                                totalCount--;
                            }
                            totalOmitted++;
                            rolledBackSegments++;
                            it.remove();
                            changed = true;
                        }
                    }
                }
            }
            if (spec.strictAttachment() && rolledBackSegments > 0) {
                return failGap(ownerId, kindId, "strict_partial_sweep_failure",
                        totalCount, Math.max(1, totalOmitted), warnings);
            }
            totalSegments += retainedSegments.size();
        }

        if (totalCount == 0 && spec.strictAttachment()) {
            return failGap(ownerId, kindId, "no_valid_sweep_segments", 0, Math.max(1, totalOmitted), warnings);
        }
        String status = totalCount > 0 ? (totalOmitted > 0 ? "PARTIAL" : "PLACED") : "OMITTED";
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace(kindId, domainKind.name(), status,
                        totalCount, totalOmitted, totalSegments, totalSegments, usedIds, lastScope, "")));
    }

    /**
     * Verifies all placed voxels of a retained sweep segment form a single 6-neighbor connected component
     * with positive real block-model face contact between adjacent voxels (Task 8.3).
     */
    private static boolean isSegmentPhysicallyConnected(
            SweepSegment seg, Map<Long, BlockPatch> placed, Map<Long, BlockState> placedState) {
        if (seg.createdKeys().size() <= 1) return true;
        Set<Long> keys = new LinkedHashSet<>();
        for (long k : seg.createdKeys()) {
            if (placed.containsKey(k)) keys.add(k);
        }
        if (keys.size() <= 1) return true;
        Set<Long> visited = new HashSet<>();
        ArrayDeque<Long> q = new ArrayDeque<>();
        long first = keys.iterator().next();
        visited.add(first);
        q.add(first);
        Direction[] dirs = {Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN, Direction.SOUTH, Direction.NORTH};
        while (!q.isEmpty()) {
            long cur = q.poll();
            BlockPatch bp = placed.get(cur);
            if (bp == null) continue;
            BlockState stA = placedState.get(cur);
            var boxesA = stA != null
                    ? stA.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes()
                    : null;
            for (Direction d : dirs) {
                long nk = MassBooleanComposition.pack3(bp.dx() + d.getOffsetX(), bp.dy() + d.getOffsetY(), bp.dz() + d.getOffsetZ());
                if (!keys.contains(nk) || visited.contains(nk)) continue;
                BlockState stB = placedState.get(nk);
                boolean autoConnectHorizontal = d.getAxis().isHorizontal()
                        && (isHorizontalConnectorBlock(stA) || isHorizontalConnectorBlock(stB));
                if (!autoConnectHorizontal && boxesA != null && !boxesA.isEmpty() && stB != null) {
                    var boxesB = stB.getOutlineShape(net.minecraft.world.EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBoxes();
                    if (!boxesB.isEmpty()
                            && RoofComponentSupportUtil.faceContactArea(boxesA, boxesB, d) <= RoofComponentSupportUtil.CONTACT_EPS) {
                        continue;
                    }
                }
                visited.add(nk);
                q.add(nk);
            }
        }
        return visited.size() == keys.size();
    }

    private static boolean isHorizontalConnectorBlock(BlockState st) {
        if (st == null) return false;
        var b = st.getBlock();
        return b instanceof net.minecraft.block.FenceBlock
                || b instanceof net.minecraft.block.WallBlock
                || b instanceof net.minecraft.block.PaneBlock
                || b instanceof net.minecraft.block.FenceGateBlock;
    }

    private static boolean verifySegmentHasSupport(
            SweepSegment seg,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            RoofComponentSupportUtil.SupportOwnershipScope scope
    ) {
        if (seg.createdKeys().isEmpty()) return true;
        Set<Long> ownKeys = new HashSet<>(seg.createdKeys());
        Map<Long, BlockPatch> withoutOwn = new HashMap<>(placed);
        Map<Long, BlockState> withoutOwnState = new HashMap<>(placedState);
        List<RoofComponentSupportUtil.VoxelCandidate> candidates = new ArrayList<>();
        for (long k : ownKeys) {
            BlockPatch bp = withoutOwn.remove(k);
            withoutOwnState.remove(k);
            if (bp != null) {
                candidates.add(new RoofComponentSupportUtil.VoxelCandidate(bp.dx(), bp.dy(), bp.dz(), bp.targetBlock()));
            }
        }
        if (candidates.isEmpty()) return true;
        return RoofComponentSupportUtil.validatePhysicalUnit(
                candidates, Map.of(), occupancy, voids, withoutOwn, withoutOwnState, false, scope).valid();
    }

    // ── Task 0.2 + 0.3 + 0.6: Real Domain Asset Array (WALL_CORNICE & UNDER_EAVE_ARRAY) ─────────

    private static ExecutionResult executeAssetArray(
            String ownerId,
            InterTierArchitecturalDomain.DomainKind domainKind,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            List<InterTierArchitecturalDomain.DomainEdge> edges,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            ComponentLibrarySnapshot snapshot,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        String kindId = spec.kind().name().toLowerCase(Locale.ROOT);
        ComponentLibrarySnapshot.ExecutableAsset asset = null;
        if (!spec.assetId().isEmpty()) {
            asset = snapshot.findExecutable(spec.assetId()).orElse(null);
            if (asset == null) {
                return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Unknown or non-executable snapshot asset_id '" + spec.assetId() + "' on " + ownerId,
                        "components[].params.inter_tier_attachments",
                        List.of("Use an executable asset_id from ComponentLibrarySnapshot")),
                        List.of(new SpecTrace(kindId, domainKind.name(), "FAILED", 0, 1, 0, 0, List.of(), "", "unknown_asset_id")));
            }
            if (spec.mirrorX() && !asset.metadata().supportsMirror()) {
                return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Asset '" + spec.assetId() + "' does not support mirror_x=true",
                        "components[].params.inter_tier_attachments",
                        List.of("Set mirror_x=false")),
                        List.of(new SpecTrace(kindId, domainKind.name(), "FAILED", 0, 1, 0, 0, List.of(), "", "asset_mirror_unsupported")));
            }
        }
        if (edges.isEmpty()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, kindId, "no_matching_" + domainKind.name().toLowerCase(Locale.ROOT) + "_edges", 0, 1, warnings);
            }
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace(kindId, domainKind.name(), "SKIPPED", 0, 0, 0, 0, List.of(), "", "no_matching_edges")));
        }

        int step = Math.max(1, spec.spacing());
        int count = 0, omitted = 0, instances = 0;
        List<String> usedIds = new ArrayList<>();
        String lastScope = "";

        Set<String> targetSides = new HashSet<>(spec.targetSides());
        for (var edge : edges) {
            if (!spec.targetRoofId().isEmpty() && !spec.targetRoofId().equalsIgnoreCase(edge.relatedId())) {
                continue;
            }
            if (!targetSides.isEmpty() && !targetSides.contains(edge.cardinalSide())) {
                continue;
            }
            usedIds.add(edge.id());
            var scope = edgeScope(ownerId, edge);
            lastScope = scopeLabel(scope);
            Direction baseDir = directionFromOutward(edge.outwardDx(), edge.outwardDz());
            Direction facing = rotateClockwise(baseDir, spec.rotationSteps());
            // Task 0.6: Enforce exact allowedFacings & supportsRotation relative to anchorFacing!
            if (asset != null && !asset.isFacingAllowed(facing)) {
                return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Asset '" + spec.assetId() + "' does not allow final facing=" + facing
                                + " on edge '" + edge.id() + "'",
                        "components[].params.inter_tier_attachments",
                        List.of("Use an asset whose allowed_facing permits " + facing)),
                        List.of(new SpecTrace(kindId, domainKind.name(), "FAILED", count, omitted + 1, instances, 0,
                                usedIds, lastScope, "asset_final_rotation_unsupported:" + facing)));
            }
            List<BlockPos> cells = edge.cells();
            for (int i = 0; i < cells.size(); i += step) {
                BlockPos cell = cells.get(i);
                BlockPos anchor = new BlockPos(
                        cell.getX() + edge.outwardDx() * spec.outwardOffset(),
                        cell.getY() + spec.verticalOffset(),
                        cell.getZ() + edge.outwardDz() * spec.outwardOffset());
                List<RoofComponentSupportUtil.VoxelCandidate> unit = asset != null
                        ? buildFrozenAssetUnit(asset, anchor, facing, spec.mirrorX(), spec.material(), spec.materialOverrides())
                        : List.of(new RoofComponentSupportUtil.VoxelCandidate(anchor.getX(), anchor.getY(), anchor.getZ(), spec.material()));
                var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                        unit, Map.of(), occupancy, voids, placed, placedState, true, scope);
                if (!phys.valid()) {
                    if (spec.strictAttachment()) {
                        return failGap(ownerId, kindId, phys.failureReason(), count, omitted + 1, warnings);
                    }
                    omitted++;
                    continue;
                }
                count += commitUnit(unit, placed, placedState);
                instances++;
            }
        }
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace(kindId, domainKind.name(), count > 0 ? "PLACED" : "OMITTED",
                        count, omitted, instances, usedIds.size(), usedIds, lastScope, "")));
    }

    /**
     * Task 0.6: Uses {@link ComponentLibrarySnapshot.ExecutableAsset#relativeFacingFor(Direction)}
     * and {@link AssetBlockTransform#computeAnchorOffset(String, int[])} (which is {@code [0,0,0]}
     * for captured {@code anchor="ORIGIN"} player components — zero double anchor subtraction!).
     */
    public static List<RoofComponentSupportUtil.VoxelCandidate> buildFrozenAssetUnit(
            ComponentLibrarySnapshot.ExecutableAsset asset,
            BlockPos anchor,
            Direction facing,
            boolean mirrorX,
            String fallbackMaterial,
            Map<String, String> overrides
    ) {
        int[] sz = asset.sizeArray();
        int[] ao = AssetBlockTransform.computeAnchorOffset(asset.anchor(), sz);
        Direction relFacing = asset.relativeFacingFor(facing);
        List<RoofComponentSupportUtil.VoxelCandidate> out = new ArrayList<>(asset.blocks().size());
        for (var b : asset.blocks()) {
            int lx = b.pos().get(0) - ao[0], ly = b.pos().get(1) - ao[1], lz = b.pos().get(2) - ao[2];
            int[] tr = AssetBlockTransform.transformOffset(lx, ly, lz, relFacing, mirrorX);
            String resolved = resolveAssetMaterial(b.type(), asset.metadata().materialVariables(), overrides, fallbackMaterial);
            String stateStr = AssetBlockTransform.applyAndTransformStateString(resolved, b.state(), relFacing, mirrorX, false);
            out.add(new RoofComponentSupportUtil.VoxelCandidate(
                    anchor.getX() + tr[0], anchor.getY() + tr[1], anchor.getZ() + tr[2], stateStr));
        }
        return out;
    }

    private static String resolveAssetMaterial(
            String rawType, Map<String, String> defaults, Map<String, String> overrides, String fallback
    ) {
        if (rawType == null || rawType.isBlank()) return fallback;
        if (rawType.startsWith("$")) {
            String varName = rawType.substring(1);
            if (overrides != null && overrides.containsKey(varName)) return overrides.get(varName);
            if (defaults != null && defaults.containsKey(varName)) return defaults.get(varName);
            return fallback;
        }
        return rawType;
    }

    private static void addBeamCell(
            List<RoofComponentSupportUtil.VoxelCandidate> out, Set<Long> seen, int x, int y, int z, String mat
    ) {
        long k = MassBooleanComposition.pack3(x, y, z);
        if (seen.add(k)) out.add(new RoofComponentSupportUtil.VoxelCandidate(x, y, z, mat));
    }

    private static int commitUnit(
            List<RoofComponentSupportUtil.VoxelCandidate> unit,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState
    ) {
        return commitUnitReturningKeys(unit, placed, placedState).size();
    }

    private static List<Long> commitUnitReturningKeys(
            List<RoofComponentSupportUtil.VoxelCandidate> unit,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState
    ) {
        List<Long> added = new ArrayList<>();
        for (var cv : unit) {
            long k = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (placed.containsKey(k)) continue;
            BlockPatch bp = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(bp);
            placed.put(k, bp);
            if (st != null) placedState.put(k, st);
            added.add(k);
        }
        return added;
    }

    private static Direction directionFromOutward(int dx, int dz) {
        if (dx > 0) return Direction.EAST;
        if (dx < 0) return Direction.WEST;
        if (dz > 0) return Direction.SOUTH;
        return Direction.NORTH;
    }

    private static Direction rotateClockwise(Direction dir, int steps) {
        Direction cur = dir;
        for (int i = 0; i < (steps & 3); i++) cur = cur.rotateYClockwise();
        return cur;
    }

    private static ExecutionResult failGap(
            String ownerId, String kind, String reason, int placed, int omitted, List<String> warnings
    ) {
        return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                "E_ROOF_COMPONENT_UNATTACHABLE",
                "Strict inter_tier_attachment '" + kind + "' on " + ownerId + " failed: " + reason,
                "components[].params.inter_tier_attachments",
                List.of("Adjust attachment offset/spacing or set strict_attachment=false")),
                List.of(new SpecTrace(kind, "", "FAILED", placed, omitted, 0, 0, List.of(), "", reason)));
    }
}
