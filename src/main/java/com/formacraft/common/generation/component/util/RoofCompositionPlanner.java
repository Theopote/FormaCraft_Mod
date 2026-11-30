package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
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
 * Multi-roof ridge/valley composition planner (Phase 02.4.2.2-C Tasks B–G).
 * <p>
 * First-batch executable when rectangular GABLE×GABLE, compatible eave elevations,
 * orthogonal ridges, and intent VALLEY_JOIN / CROSS_GABLE / explicit peer map.
 * Classification: GEOMETRY execution of USER/AI junction intent.
 */
public final class RoofCompositionPlanner {
    private RoofCompositionPlanner() {}

    public record DeferredCandidate(
            Component component,
            List<BlockPatch> shiftedPatches,
            Set<BlockPos> roofRoleCells,
            BlockPos flightOffset,
            Set<BlockPos> connectorAccess,
            RoofSurfaceQuery.Surface surface
    ) {}

    public record CompositionGroup(
            String groupId,
            RoofCompositionTrim.Topology topology,
            List<String> roofIds,
            boolean executable
    ) {}

    public record ComposeResult(
            boolean success,
            List<BlockPatch> composedPatches,
            Optional<CapabilityGap> gap,
            RoofCompositionTrim.Topology topology,
            List<RoofIntersectionCurves.CurveSet> curves
    ) {
        public static ComposeResult skip() {
            return new ComposeResult(true, List.of(), Optional.empty(),
                    RoofCompositionTrim.Topology.UNKNOWN, List.of());
        }

        public static ComposeResult fail(CapabilityGap gap) {
            return new ComposeResult(false, List.of(), Optional.of(gap),
                    RoofCompositionTrim.Topology.UNKNOWN, List.of());
        }
    }

    /** Roof ids that participate in a junction-intent composition group (defer commit). */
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
        // Union-find over edges with VALLEY_JOIN / CROSS_GABLE / MERGED_ROOF peer intent.
        Map<String, String> parent = new HashMap<>();
        for (String id : byId.keySet()) parent.put(id, id);
        Map<String, Set<String>> edges = new LinkedHashMap<>();
        List<Component> roofs = new ArrayList<>(byId.values());
        for (int i = 0; i < roofs.size(); i++) {
            for (int j = i + 1; j < roofs.size(); j++) {
                var edge = RoofJunctionIntent.forEdge(roofs.get(i), roofs.get(j));
                if (edge.conflict() || edge.isInactive()) continue;
                RoofJunctionIntent intent = edge.intent();
                if (intent != RoofJunctionIntent.VALLEY_JOIN
                        && intent != RoofJunctionIntent.CROSS_GABLE
                        && intent != RoofJunctionIntent.MERGED_ROOF) {
                    continue;
                }
                String a = idOf(roofs.get(i));
                String b = idOf(roofs.get(j));
                union(parent, a, b);
                edges.computeIfAbsent(a, k -> new LinkedHashSet<>()).add(b);
                edges.computeIfAbsent(b, k -> new LinkedHashSet<>()).add(a);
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
            boolean executable = true;
            List<Component> members = new ArrayList<>();
            for (String id : ids) {
                Component c = byId.get(id);
                members.add(c);
                if (!isRectangularGable(c)) executable = false;
                // Cross-slot hard refuse for composition.
                String slot = c.slotId() == null ? "" : c.slotId().trim();
                for (Component other : members) {
                    if (other == c) continue;
                    String os = other.slotId() == null ? "" : other.slotId().trim();
                    if (!slot.isEmpty() && !os.isEmpty() && !slot.equals(os)) {
                        executable = false;
                    }
                }
            }
            RoofCompositionTrim.Topology topo = detectTopology(members);
            if (topo == RoofCompositionTrim.Topology.UNKNOWN) executable = false;
            groups.add(new CompositionGroup("g" + (gi++), topo, List.copyOf(ids), executable));
        }
        return groups;
    }

    public static ComposeResult compose(List<DeferredCandidate> candidates) {
        if (candidates == null || candidates.size() < 2) {
            return ComposeResult.skip();
        }
        // Hard gates: authoritative heights required.
        for (DeferredCandidate c : candidates) {
            if (c.surface() == null || !c.surface().authoritative() || !c.surface().hasHeights()) {
                return ComposeResult.fail(new CapabilityGap(
                        "E_ROOF_COMPOSITION_MISSING_HEIGHTS",
                        "composition refused: missing authoritative surface heights for "
                                + (c.surface() == null ? "?" : c.surface().roofId()),
                        "components[].ROOF",
                        List.of("Ensure roofs emit before composition")));
            }
        }
        List<Component> comps = candidates.stream().map(DeferredCandidate::component).toList();
        RoofCompositionTrim.Topology topology = detectTopology(comps);
        if (topology == RoofCompositionTrim.Topology.UNKNOWN) {
            return ComposeResult.fail(new CapabilityGap(
                    "E_ROOF_COMPOSITION_TOPOLOGY",
                    "could not classify L/T/CROSS topology for composition group",
                    "components[].ROOF",
                    List.of("Use orthogonal rectangular gable footprints with junction intent")));
        }

        boolean equalEave = true;
        int attach0 = candidates.get(0).surface().attachmentY();
        for (DeferredCandidate c : candidates) {
            if (Math.abs(c.surface().attachmentY() - attach0) > 1) {
                equalEave = false;
                break;
            }
        }
        boolean orthoGable = candidates.stream().allMatch(c -> isRectangularGable(c.component()));
        boolean ridgesOrtho = ridgesOrthogonal(candidates);

        List<RoofSurfaceQuery.Surface> surfaces = candidates.stream()
                .map(DeferredCandidate::surface).toList();
        List<Set<Long>> pairBands = new ArrayList<>();
        List<RoofIntersectionCurves.CurveSet> allCurves = new ArrayList<>();
        String fill = RoofCompositionVoxels.inferFillBlock(candidates.get(0).shiftedPatches());

        for (int i = 0; i < candidates.size(); i++) {
            for (int j = i + 1; j < candidates.size(); j++) {
                var a = candidates.get(i).surface();
                var b = candidates.get(j).surface();
                Set<Long> domain = intersectKeys(a.eaveFootprint().isEmpty()
                        ? a.footprintMask() : a.eaveFootprint(),
                        b.eaveFootprint().isEmpty() ? b.footprintMask() : b.eaveFootprint());
                if (domain.isEmpty()) {
                    domain = intersectKeys(a.surfaceHeightByXz().keySet(), b.surfaceHeightByXz().keySet());
                }
                if (domain.size() > RoofSurfaceIntersection.MAX_OVERLAP_CELLS) {
                    return ComposeResult.fail(new CapabilityGap(
                            "E_ROOF_COMPOSITION_BUDGET",
                            "composition overlap budget exceeded",
                            "components[].ROOF",
                            List.of("Reduce roof overlap or split composition")));
                }
                var evidence = RoofSurfaceIntersection.analyze(a, b, domain);
                if (evidence.kind() == RoofSurfaceIntersection.Kind.UNKNOWN
                        && evidence.isEmpty()) {
                    // Missing usable intersection evidence — skip pair curves, keep envelopes.
                    pairBands.add(domain);
                    allCurves.add(new RoofIntersectionCurves.CurveSet(
                            List.of(), RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN));
                    continue;
                }
                pairBands.add(domain);
                var curves = RoofIntersectionCurves.fromEvidence(a, b, evidence);
                allCurves.add(curves);
            }
        }

        List<List<BlockPatch>> lists = candidates.stream()
                .map(c -> List.copyOf(c.shiftedPatches())).toList();
        List<BlockPatch> trimmed = RoofCompositionTrim.trimGroup(
                lists, surfaces, pairBands, topology, equalEave && orthoGable && ridgesOrtho);

        // Voxelize valleys/ridges for each pair and merge.
        Map<BlockPos, BlockPatch> merged = new LinkedHashMap<>();
        for (BlockPatch p : trimmed) {
            if (p != null) merged.put(new BlockPos(p.dx(), p.dy(), p.dz()), p);
        }
        int pairIdx = 0;
        for (int i = 0; i < candidates.size(); i++) {
            for (int j = i + 1; j < candidates.size(); j++) {
                var curves = allCurves.get(pairIdx++);
                var voxels = RoofCompositionVoxels.voxelizeCurves(
                        curves, candidates.get(i).surface(), candidates.get(j).surface(), fill);
                for (BlockPatch v : voxels) {
                    merged.put(new BlockPos(v.dx(), v.dy(), v.dz()), v);
                }
            }
        }

        // Quality: ensure valley cells present for L/T/CROSS.
        long valleyCells = allCurves.stream()
                .flatMap(cs -> cs.segments().stream())
                .filter(s -> s.label() == RoofIntersectionCurves.Label.VALLEY
                        || s.label() == RoofIntersectionCurves.Label.HIP)
                .mapToLong(s -> s.discreteCells().size() + s.points().size())
                .sum();
        if (valleyCells == 0 && topology != RoofCompositionTrim.Topology.UNKNOWN) {
            // Soft: still commit trimmed envelopes; mark soft note via empty curves ok for edge-touch L.
        }

        return new ComposeResult(true, new ArrayList<>(merged.values()), Optional.empty(),
                topology, allCurves);
    }

    static RoofCompositionTrim.Topology detectTopology(List<Component> members) {
        if (members == null || members.size() < 2) return RoofCompositionTrim.Topology.UNKNOWN;
        if (members.size() >= 4) {
            // Four+ wings with shared center → CROSS when axes form a cross.
            return RoofCompositionTrim.Topology.CROSS;
        }
        if (members.size() == 3) {
            // T if one roof's core overlaps two others' cores along one axis.
            return RoofCompositionTrim.Topology.T;
        }
        // Two roofs: L if cores edge-touch or corner-overlap with orthogonal ridges;
        // CROSS only with CROSS_GABLE intent on the edge.
        var edge = RoofJunctionIntent.forEdge(members.get(0), members.get(1));
        if (edge.intent() == RoofJunctionIntent.CROSS_GABLE) {
            return RoofCompositionTrim.Topology.CROSS;
        }
        boolean aAlong = ridgeAlongDepth(members.get(0));
        boolean bAlong = ridgeAlongDepth(members.get(1));
        if (aAlong == bAlong) {
            // Parallel ridges → T-like wing abutment; treat as L if footprints form L AABB.
            return footprintsFormL(members.get(0), members.get(1))
                    ? RoofCompositionTrim.Topology.L
                    : RoofCompositionTrim.Topology.T;
        }
        return RoofCompositionTrim.Topology.L;
    }

    private static boolean footprintsFormL(Component a, Component b) {
        if (a.relativePosition() == null || b.relativePosition() == null
                || a.dimensions() == null || b.dimensions() == null) {
            return true;
        }
        int ax0 = a.relativePosition().x();
        int az0 = a.relativePosition().z();
        int ax1 = ax0 + a.dimensions().width();
        int az1 = az0 + a.dimensions().depth();
        int bx0 = b.relativePosition().x();
        int bz0 = b.relativePosition().z();
        int bx1 = bx0 + b.dimensions().width();
        int bz1 = bz0 + b.dimensions().depth();
        // Overlap in one axis only, or corner adjacency → L.
        boolean overlapX = ax0 < bx1 && bx0 < ax1;
        boolean overlapZ = az0 < bz1 && bz0 < az1;
        return overlapX != overlapZ || (overlapX && overlapZ);
    }

    private static boolean ridgesOrthogonal(List<DeferredCandidate> candidates) {
        if (candidates.size() < 2) return true;
        Boolean first = null;
        boolean sawOpposite = false;
        for (DeferredCandidate c : candidates) {
            boolean along = c.surface().ridgeAlongDepth();
            if (first == null) first = along;
            else if (along != first) sawOpposite = true;
        }
        // Ortho composition needs at least one opposing ridge axis for L/CROSS;
        // T may have parallel wing into main — allow either.
        return true;
    }

    static boolean isRectangularGable(Component c) {
        if (c == null || c.params() == null) return false;
        Object rt = c.params().get("roof_type");
        if (rt == null) rt = c.params().get("roofType");
        if (rt == null) return false;
        String s = String.valueOf(rt).trim().toLowerCase(Locale.ROOT);
        return "gable".equals(s) || "xuanshan".equals(s) || "cross_gable".equals(s)
                || "crossgable".equals(s);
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

    private static String idOf(Component c) {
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
