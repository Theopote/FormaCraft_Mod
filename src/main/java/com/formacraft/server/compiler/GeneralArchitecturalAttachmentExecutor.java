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
 * General inter-tier architectural attachment executor (Phase 02.4.3-D.2 Tasks 3–5).
 *
 * <p>Reuses {@link RoofComponentSupportUtil}, {@link AssetBlockTransform}, {@link ComponentLibrarySnapshot},
 * {@link PatchOccupancyIndex}, and {@link ProtectedVoidIndex} to execute explicit opt-in inter-tier
 * structures and details ({@code colonnade}, {@code beam_ring}, {@code junction_molding},
 * {@code terrace_railing}, {@code wall_cornice}, {@code under_eave_array}) without rewriting
 * roof-specific executors or introducing any cultural keyword triggers.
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
            String status,
            int placedCount,
            int omittedCount,
            String reason
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("status", status);
            m.put("placedCount", placedCount);
            m.put("omittedCount", omittedCount);
            if (reason != null && !reason.isEmpty()) m.put("reason", reason);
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
        List<InterTierArchitecturalDomain.AttachmentSpec> specs;
        try {
            specs = InterTierArchitecturalDomain.parse(ownerComp.params());
        } catch (RoofGeometryContract.ParameterFault fault) {
            ExecutionResult res = new ExecutionResult(List.of(), List.of(), fault.gap(ownerComp), List.of());
            if (ownerId != null) LAST_RESULTS.get().put(ownerId, res);
            return res;
        }
        if (specs.isEmpty()) return ExecutionResult.EMPTY;

        ComponentLibrarySnapshot activeSnap = snapshot == null
                ? ComponentLibrarySnapshot.fromBuiltinAssetLibrary() : snapshot;
        Map<Long, BlockPatch> placed = new LinkedHashMap<>();
        Map<Long, BlockState> placedState = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        List<SpecTrace> traces = new ArrayList<>();

        for (var spec : specs) {
            ExecutionResult one = switch (spec.kind()) {
                case COLONNADE -> executeColonnade(ownerId, spec, hostDomain, occupancy, voids, placed, placedState, warnings);
                case BEAM_RING -> executeBeamRing(ownerId, spec, hostDomain, occupancy, voids, placed, placedState, warnings);
                case JUNCTION_MOLDING -> executeEdgeSweep(ownerId, spec,
                        domainGraph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.ROOF_HOST_JUNCTION),
                        occupancy, voids, placed, placedState, warnings);
                case TERRACE_RAILING -> executeTerraceRailing(ownerId, spec,
                        domainGraph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE),
                        occupancy, voids, placed, placedState, warnings);
                case WALL_CORNICE, UNDER_EAVE_ARRAY -> executeAssetArray(ownerId, spec,
                        domainGraph.edgesForHost(ownerId, InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE),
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

    private static ExecutionResult executeColonnade(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            MultiTierRoofContract.ResolvedPenetrationDomain dom,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (dom == null) {
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("colonnade", "SKIPPED", 0, 0, "no_host_domain")));
        }
        int baseY = dom.maxY() + 1 + spec.verticalOffset();
        int colH = Math.max(1, spec.height());
        int step = Math.max(2, spec.spacing());
        int inset = Math.max(0, -spec.outwardOffset());
        int x0 = dom.minX() + inset, x1 = dom.maxX() - inset;
        int z0 = dom.minZ() + inset, z1 = dom.maxZ() - inset;
        Set<BlockPos> colBases = new LinkedHashSet<>();
        for (int x = x0; x <= x1; x += step) {
            colBases.add(new BlockPos(x, baseY, z0));
            colBases.add(new BlockPos(x, baseY, z1));
        }
        colBases.add(new BlockPos(x1, baseY, z0));
        colBases.add(new BlockPos(x1, baseY, z1));
        for (int z = z0; z <= z1; z += step) {
            colBases.add(new BlockPos(x0, baseY, z));
            colBases.add(new BlockPos(x1, baseY, z));
        }
        int count = 0, omitted = 0;
        for (BlockPos base : colBases) {
            List<RoofComponentSupportUtil.VoxelCandidate> colUnit = new ArrayList<>(colH);
            for (int dy = 0; dy < colH; dy++) {
                colUnit.add(new RoofComponentSupportUtil.VoxelCandidate(base.getX(), base.getY() + dy, base.getZ(), spec.material()));
            }
            var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                    colUnit, Map.of(), occupancy, voids, placed, placedState, true,
                    RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
            if (!phys.valid()) {
                if (spec.strictAttachment()) {
                    return failGap(ownerId, "colonnade", phys.failureReason(), count, omitted + 1, warnings);
                }
                omitted++;
                continue;
            }
            count += commitUnit(colUnit, placed, placedState);
        }
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("colonnade", count > 0 ? "PLACED" : "OMITTED", count, omitted, "")));
    }

    private static ExecutionResult executeBeamRing(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            MultiTierRoofContract.ResolvedPenetrationDomain dom,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (dom == null) {
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("beam_ring", "SKIPPED", 0, 0, "no_host_domain")));
        }
        int beamY = dom.maxY() + 1 + spec.height() + spec.verticalOffset();
        int inset = Math.max(0, -spec.outwardOffset());
        int x0 = dom.minX() + inset, x1 = dom.maxX() - inset;
        int z0 = dom.minZ() + inset, z1 = dom.maxZ() - inset;
        List<RoofComponentSupportUtil.VoxelCandidate> ring = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int x = x0; x <= x1; x++) {
            addBeamCell(ring, seen, x, beamY, z0, spec.material());
            addBeamCell(ring, seen, x, beamY, z1, spec.material());
        }
        for (int z = z0; z <= z1; z++) {
            addBeamCell(ring, seen, x0, beamY, z, spec.material());
            addBeamCell(ring, seen, x1, beamY, z, spec.material());
        }
        var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                ring, Map.of(), occupancy, voids, placed, placedState, true,
                RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
        if (!phys.valid()) {
            if (spec.strictAttachment()) {
                return failGap(ownerId, "beam_ring", phys.failureReason(), 0, 1, warnings);
            }
            warnings.add("omitted beam_ring on " + ownerId + ": " + phys.failureReason());
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("beam_ring", "OMITTED", 0, 1, phys.failureReason())));
        }
        int count = commitUnit(ring, placed, placedState);
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("beam_ring", "PLACED", count, 0, "")));
    }

    private static ExecutionResult executeEdgeSweep(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            List<InterTierArchitecturalDomain.DomainEdge> edges,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (edges.isEmpty()) {
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace(spec.kind().name().toLowerCase(Locale.ROOT), "SKIPPED", 0, 0, "no_matching_domain_edges")));
        }
        int count = 0, omitted = 0;
        for (var edge : edges) {
            for (BlockPos cell : edge.cells()) {
                int bx = cell.getX() + edge.outwardDx() * spec.outwardOffset();
                int by = cell.getY() + 1 + spec.verticalOffset();
                int bz = cell.getZ() + edge.outwardDz() * spec.outwardOffset();
                List<RoofComponentSupportUtil.VoxelCandidate> slice = new ArrayList<>(spec.height());
                for (int dy = 0; dy < spec.height(); dy++) {
                    slice.add(new RoofComponentSupportUtil.VoxelCandidate(bx, by + dy, bz, spec.material()));
                }
                var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                        slice, Map.of(), occupancy, voids, placed, placedState, false,
                        RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
                if (!phys.valid()) {
                    if ("already_placed".equals(phys.failureReason())) continue;
                    if (spec.strictAttachment()) {
                        return failGap(ownerId, "junction_molding", phys.failureReason(), count, omitted + 1, warnings);
                    }
                    omitted++;
                    continue;
                }
                count += commitUnit(slice, placed, placedState);
            }
        }
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("junction_molding", count > 0 ? "PLACED" : "OMITTED", count, omitted, "")));
    }

    private static ExecutionResult executeTerraceRailing(
            String ownerId,
            InterTierArchitecturalDomain.AttachmentSpec spec,
            List<InterTierArchitecturalDomain.DomainEdge> edges,
            PatchOccupancyIndex occupancy,
            ProtectedVoidIndex.Snapshot voids,
            Map<Long, BlockPatch> placed,
            Map<Long, BlockState> placedState,
            List<String> warnings
    ) {
        if (edges.isEmpty()) {
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace("terrace_railing", "SKIPPED", 0, 0, "no_terrace_edges")));
        }
        Set<String> open = new HashSet<>(spec.openSides());
        int count = 0, omitted = 0;
        for (var edge : edges) {
            if (open.contains(edge.relatedId().toLowerCase(Locale.ROOT))) continue;
            for (BlockPos cell : edge.cells()) {
                int bx = cell.getX() + edge.outwardDx() * spec.outwardOffset();
                int by = cell.getY() + 1 + spec.verticalOffset();
                int bz = cell.getZ() + edge.outwardDz() * spec.outwardOffset();
                List<RoofComponentSupportUtil.VoxelCandidate> slice = new ArrayList<>(spec.height());
                for (int dy = 0; dy < spec.height(); dy++) {
                    slice.add(new RoofComponentSupportUtil.VoxelCandidate(bx, by + dy, bz, spec.material()));
                }
                var phys = RoofComponentSupportUtil.validatePhysicalUnit(
                        slice, Map.of(), occupancy, voids, placed, placedState, false,
                        RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
                if (!phys.valid()) {
                    if ("already_placed".equals(phys.failureReason())) continue;
                    if (spec.strictAttachment()) {
                        return failGap(ownerId, "terrace_railing", phys.failureReason(), count, omitted + 1, warnings);
                    }
                    omitted++;
                    continue;
                }
                count += commitUnit(slice, placed, placedState);
            }
        }
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace("terrace_railing", count > 0 ? "PLACED" : "OMITTED", count, omitted, "")));
    }

    private static ExecutionResult executeAssetArray(
            String ownerId,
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
                        List.of(new SpecTrace(kindId, "FAILED", 0, 1, "unknown_asset_id")));
            }
            if (spec.mirrorX() && !asset.metadata().supportsMirror()) {
                return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Asset '" + spec.assetId() + "' does not support mirror_x=true",
                        "components[].params.inter_tier_attachments",
                        List.of("Set mirror_x=false")),
                        List.of(new SpecTrace(kindId, "FAILED", 0, 1, "asset_mirror_unsupported")));
            }
        }
        if (edges.isEmpty()) {
            return new ExecutionResult(List.of(), warnings, null,
                    List.of(new SpecTrace(kindId, "SKIPPED", 0, 0, "no_matching_edges")));
        }
        int step = Math.max(1, spec.spacing());
        int count = 0, omitted = 0;
        for (var edge : edges) {
            Direction baseDir = directionFromOutward(edge.outwardDx(), edge.outwardDz());
            Direction facing = rotateClockwise(baseDir, spec.rotationSteps());
            if (asset != null && !asset.metadata().supportsRotation() && facing != Direction.NORTH) {
                return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                        "E_ROOF_COMPONENT_UNSUPPORTED",
                        "Asset '" + spec.assetId() + "' has supportsRotation=false but edge '" + edge.id()
                                + "' requires final facing=" + facing,
                        "components[].params.inter_tier_attachments",
                        List.of("Use an asset with supportsRotation=true")),
                        List.of(new SpecTrace(kindId, "FAILED", count, omitted + 1, "asset_final_rotation_unsupported")));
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
                        unit, Map.of(), occupancy, voids, placed, placedState, true,
                        RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
                if (!phys.valid()) {
                    if (spec.strictAttachment()) {
                        return failGap(ownerId, kindId, phys.failureReason(), count, omitted + 1, warnings);
                    }
                    omitted++;
                    continue;
                }
                count += commitUnit(unit, placed, placedState);
            }
        }
        return new ExecutionResult(List.of(), warnings, null,
                List.of(new SpecTrace(kindId, count > 0 ? "PLACED" : "OMITTED", count, omitted, "")));
    }

    private static List<RoofComponentSupportUtil.VoxelCandidate> buildFrozenAssetUnit(
            ComponentLibrarySnapshot.ExecutableAsset asset,
            BlockPos anchor,
            Direction facing,
            boolean mirrorX,
            String fallbackMaterial,
            Map<String, String> overrides
    ) {
        int[] sz = asset.sizeArray();
        int[] ao = AssetBlockTransform.computeAnchorOffset(asset.anchor(), sz);
        List<RoofComponentSupportUtil.VoxelCandidate> out = new ArrayList<>(asset.blocks().size());
        for (var b : asset.blocks()) {
            int lx = b.pos().get(0) - ao[0], ly = b.pos().get(1) - ao[1], lz = b.pos().get(2) - ao[2];
            int[] tr = AssetBlockTransform.transformOffset(lx, ly, lz, facing, mirrorX);
            String resolved = resolveAssetMaterial(b.type(), asset.metadata().materialVariables(), overrides, fallbackMaterial);
            String stateStr = AssetBlockTransform.applyAndTransformStateString(resolved, b.state(), facing, mirrorX, false);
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
        int added = 0;
        for (var cv : unit) {
            long k = MassBooleanComposition.pack3(cv.x(), cv.y(), cv.z());
            if (placed.containsKey(k)) continue;
            BlockPatch bp = new BlockPatch(BlockPatch.PLACE, cv.x(), cv.y(), cv.z(), cv.blockState());
            BlockState st = BlockPatchTargetResolver.resolve(bp);
            placed.put(k, bp);
            if (st != null) placedState.put(k, st);
            added++;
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
        int n = Math.floorMod(steps, 4);
        for (int i = 0; i < n; i++) cur = cur.rotateYClockwise();
        return cur;
    }

    private static ExecutionResult failGap(
            String ownerId, String kind, String reason, int placedCount, int omittedCount, List<String> warnings
    ) {
        return new ExecutionResult(List.of(), warnings, new CapabilityGap(
                "E_ROOF_COMPONENT_UNATTACHABLE",
                "Cannot attach inter-tier " + kind + " on '" + ownerId + "' (" + reason + ")",
                "components[].params.inter_tier_attachments",
                List.of("Ensure valid physical support and clear protected voids, or set strict_attachment=false")),
                List.of(new SpecTrace(kind, "FAILED", placedCount, omittedCount, reason)));
    }
}
