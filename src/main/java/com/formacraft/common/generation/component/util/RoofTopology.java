package com.formacraft.common.generation.component.util;

import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Immutable, read-only derived roof topology facts (Phase 02.4.3-C.1, Tasks 1, 2, 5).
 *
 * <p>Derived strictly from resolved continuous roof geometry ({@link RoofProfile},
 * {@link RoofCornerLift.BoundField}, roof domain, and final occupied {@link com.formacraft.common.patch.BlockPatch}es)
 * — never from cultural style keywords, never from highest-block heuristics, and never from
 * diagnostic ThreadLocals.
 * Classification: GEOMETRY (derived execution facts, not a design authority).
 */
public final class RoofTopology {
    private RoofTopology() {}

    /** Continuous 3D coordinate in plan/world space. */
    public record Point3d(double x, double y, double z) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("x", round4(x));
            m.put("y", round4(y));
            m.put("z", round4(z));
            return m;
        }
    }

    /** Continuous 3D unit tangent vector. */
    public record Vec3d(double x, double y, double z) {
        public static final Vec3d ZERO = new Vec3d(0.0, 0.0, 0.0);

        public static Vec3d between(Point3d a, Point3d b) {
            double dx = b.x() - a.x();
            double dy = b.y() - a.y();
            double dz = b.z() - a.z();
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-9) return ZERO;
            return new Vec3d(dx / len, dy / len, dz / len);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("x", round4(x));
            m.put("y", round4(y));
            m.put("z", round4(z));
            return m;
        }
    }

    /** Generic geometric edge classification (Task 2 — zero cultural style templates). */
    public enum EdgeKind {
        MAIN_RIDGE,
        HIP_RIDGE,
        VALLEY,
        EAVE,
        INNER_EAVE,
        GABLE_EDGE,
        TRANSITION_EDGE,
        OCCLUDED_INTERSECTION,
        APEX,
        JUNCTION
    }

    /** Generic geometric vertex classification (Task 2). */
    public enum VertexKind {
        RIDGE_END,
        APEX,
        JUNCTION,
        EAVE_CORNER,
        CONCAVE_CORNER,
        GABLE_CORNER,
        TRUNCATED_END
    }

    /** Explicit topology derivation status so unsupported domains and failures are never silently swallowed (C.2 Task 0.4). */
    public enum TopologyStatus {
        EXTRACTED,
        BOUND_FINAL,
        UNSUPPORTED_DOUBLE_EAVE,
        UNSUPPORTED_NON_RECTANGULAR,
        UNSUPPORTED_ROOF_TYPE,
        EXTRACTION_FAILED
    }

    /** Actual support-surface binding state against final occupied Minecraft BlockStates (Task 5 + C.2 Task 0.3). */
    public enum SurfaceBindingStatus {
        BOUND_SOLID,
        BOUND_HALF_BLOCK,
        BOUND_STAIRS,
        OCCLUDED_BY_HOST,
        CLIPPED_OUT,
        UNBOUND
    }

    /**
     * Binding between a continuous design topology point and actual final Minecraft VoxelShape support.
     * Preserves local support height (including stairs lower vs upper half), full multi-cell support
     * region (e.g. 2x2 even-span apex plateau), and total horizontal support area (C.2 Task 0.3).
     */
    public record SurfaceBinding(
            SurfaceBindingStatus status,
            BlockPos supportBlockPos,
            double actualSupportTopY,
            String supportBlockState,
            List<BlockPos> supportCells,
            int expectedSupportCells,
            double supportArea,
            String detail
    ) {
        public SurfaceBinding {
            supportCells = supportCells == null ? List.of() : List.copyOf(supportCells);
        }

        /** Compat 7-arg constructor. */
        public SurfaceBinding(
                SurfaceBindingStatus status,
                BlockPos supportBlockPos,
                double actualSupportTopY,
                String supportBlockState,
                List<BlockPos> supportCells,
                double supportArea,
                String detail
        ) {
            this(status, supportBlockPos, actualSupportTopY, supportBlockState,
                    supportCells, supportCells == null ? 0 : supportCells.size(), supportArea, detail);
        }

        /** Compat 5-arg constructor. */
        public SurfaceBinding(
                SurfaceBindingStatus status,
                BlockPos supportBlockPos,
                double actualSupportTopY,
                String supportBlockState,
                String detail
        ) {
            this(status, supportBlockPos, actualSupportTopY, supportBlockState,
                    supportBlockPos == null ? List.of() : List.of(supportBlockPos),
                    supportBlockPos == null ? 0 : 1,
                    supportBlockPos == null ? 0.0 : 1.0, detail);
        }

        public static final SurfaceBinding UNBOUND = new SurfaceBinding(
                SurfaceBindingStatus.UNBOUND, null, Double.NaN, null, List.of(), 0, 0.0, "not_bound");

        public boolean isAttachable() {
            return status == SurfaceBindingStatus.BOUND_SOLID
                    || status == SurfaceBindingStatus.BOUND_HALF_BLOCK
                    || status == SurfaceBindingStatus.BOUND_STAIRS;
        }

        /** True only when ALL expected support footprint cells (e.g. all 4 cells of an even 2x2 apex) are present (C.2.1 Task 6). */
        public boolean isFullSupport() {
            return isAttachable() && expectedSupportCells > 0 && supportCells.size() >= expectedSupportCells;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", status.name());
            if (supportBlockPos != null) {
                m.put("supportBlockPos", List.of(supportBlockPos.getX(), supportBlockPos.getY(), supportBlockPos.getZ()));
            }
            if (Double.isFinite(actualSupportTopY)) {
                m.put("actualSupportTopY", round4(actualSupportTopY));
            }
            if (supportBlockState != null) {
                m.put("supportBlockState", supportBlockState);
            }
            if (!supportCells.isEmpty()) {
                m.put("supportCells", supportCells.stream().map(p -> List.of(p.getX(), p.getY(), p.getZ())).toList());
                m.put("expectedSupportCells", expectedSupportCells);
                m.put("fullSupport", isFullSupport());
                m.put("supportArea", round4(supportArea));
            }
            if (detail != null && !detail.isBlank()) {
                m.put("detail", detail);
            }
            return m;
        }
    }

    /** Immutable topology vertex with continuous design location, local tangent, and actual surface binding. */
    public record RoofVertex(
            String id,
            VertexKind kind,
            Point3d designPosition,
            Vec3d tangent,
            List<String> adjacentFaceIds,
            SurfaceBinding binding
    ) {
        public RoofVertex {
            adjacentFaceIds = adjacentFaceIds == null ? List.of() : List.copyOf(adjacentFaceIds);
            tangent = tangent == null ? Vec3d.ZERO : tangent;
            binding = binding == null ? SurfaceBinding.UNBOUND : binding;
        }

        public RoofVertex withBinding(SurfaceBinding nextBinding) {
            return new RoofVertex(id, kind, designPosition, tangent, adjacentFaceIds, nextBinding);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", kind.name());
            m.put("designPosition", designPosition.toMap());
            m.put("tangent", tangent.toMap());
            m.put("adjacentFaces", adjacentFaceIds);
            m.put("binding", binding.toMap());
            return m;
        }
    }

    /** Immutable topology edge carrying continuous 3D curve samples, tangents, face adjacency, surface bindings, and original design-edge lineage. */
    public record RoofEdge(
            String id,
            EdgeKind kind,
            String startVertexId,
            String endVertexId,
            List<Point3d> continuousCurve,
            List<Vec3d> tangents,
            List<String> adjacentFaceIds,
            List<SurfaceBinding> sampleBindings,
            String sourceEdgeId
    ) {
        public RoofEdge(
                String id,
                EdgeKind kind,
                String startVertexId,
                String endVertexId,
                List<Point3d> continuousCurve,
                List<Vec3d> tangents,
                List<String> adjacentFaceIds,
                List<SurfaceBinding> sampleBindings
        ) {
            this(id, kind, startVertexId, endVertexId, continuousCurve, tangents, adjacentFaceIds, sampleBindings, id);
        }

        public RoofEdge {
            continuousCurve = continuousCurve == null ? List.of() : List.copyOf(continuousCurve);
            tangents = tangents == null ? List.of() : List.copyOf(tangents);
            adjacentFaceIds = adjacentFaceIds == null ? List.of() : List.copyOf(adjacentFaceIds);
            sampleBindings = sampleBindings == null ? List.of() : List.copyOf(sampleBindings);
            sourceEdgeId = (sourceEdgeId == null || sourceEdgeId.isBlank()) ? id : sourceEdgeId;
        }

        /** Original unsplit design edge ID (equals {@link #id()} when unsplit; preserved across penetration splits). */
        public String effectiveSourceEdgeId() {
            return (sourceEdgeId == null || sourceEdgeId.isBlank()) ? id : sourceEdgeId;
        }

        public RoofEdge withSampleBindings(List<SurfaceBinding> nextBindings) {
            return new RoofEdge(id, kind, startVertexId, endVertexId, continuousCurve, tangents, adjacentFaceIds, nextBindings, effectiveSourceEdgeId());
        }

        /** Discrete integer BlockPos sampling derived from the continuous 3D curve. */
        public List<BlockPos> discreteSamples() {
            LinkedHashSet<BlockPos> out = new LinkedHashSet<>();
            for (Point3d p : continuousCurve) {
                out.add(new BlockPos((int) Math.round(p.x()), (int) Math.round(p.y()), (int) Math.round(p.z())));
            }
            return List.copyOf(out);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            if (!effectiveSourceEdgeId().equals(id)) {
                m.put("sourceEdgeId", effectiveSourceEdgeId());
            }
            m.put("kind", kind.name());
            m.put("startVertexId", startVertexId);
            m.put("endVertexId", endVertexId);
            m.put("adjacentFaces", adjacentFaceIds);
            m.put("sampleCount", continuousCurve.size());
            m.put("continuousCurve", continuousCurve.stream().map(Point3d::toMap).toList());
            m.put("sampleBindings", sampleBindings.stream().map(SurfaceBinding::toMap).toList());
            return m;
        }
    }

    /** Reference to a roof slope face participating in topology adjacency. */
    public record RoofFaceRef(
            String id,
            String slopeRole,
            String outwardDirection,
            int cellCount
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("slopeRole", slopeRole);
            m.put("outwardDirection", outwardDirection);
            m.put("cellCount", cellCount);
            return m;
        }
    }

    /** Complete immutable derived topology graph for one roof execution. */
    public record RoofTopologyNetwork(
            String roofId,
            String hostId,
            RoofTypeKind roofType,
            int baseY,
            double designedPeakY,
            boolean degenerateApex,
            List<RoofVertex> vertices,
            List<RoofEdge> edges,
            List<RoofFaceRef> faces
    ) {
        public RoofTopologyNetwork {
            vertices = vertices == null ? List.of() : List.copyOf(vertices);
            edges = edges == null ? List.of() : List.copyOf(edges);
            faces = faces == null ? List.of() : List.copyOf(faces);
        }

        public List<RoofEdge> edgesOfKind(EdgeKind kind) {
            return edges.stream().filter(e -> e.kind() == kind).toList();
        }

        public List<RoofVertex> verticesOfKind(VertexKind kind) {
            return vertices.stream().filter(v -> v.kind() == kind).toList();
        }

        /**
         * Returns the continuous design central APEX vertex (if any).
         * Never selects an upturned EAVE_CORNER even when corner_lift > roof_height (Task 3 / Task 5).
         */
        public Optional<RoofVertex> centralApex() {
            return vertices.stream().filter(v -> v.kind() == VertexKind.APEX).findFirst();
        }

        /** Rigidly translate all continuous design coordinates from component/emit space into plan/world space (C.2 Task 0.1). */
        public RoofTopologyNetwork translated(int dx, int dy, int dz) {
            if (dx == 0 && dy == 0 && dz == 0) return this;
            List<RoofVertex> tv = new ArrayList<>(vertices.size());
            for (RoofVertex v : vertices) {
                Point3d p = v.designPosition();
                tv.add(new RoofVertex(v.id(), v.kind(),
                        new Point3d(p.x() + dx, p.y() + dy, p.z() + dz),
                        v.tangent(), v.adjacentFaceIds(), SurfaceBinding.UNBOUND));
            }
            List<RoofEdge> te = new ArrayList<>(edges.size());
            for (RoofEdge e : edges) {
                List<Point3d> pts = e.continuousCurve().stream()
                        .map(p -> new Point3d(p.x() + dx, p.y() + dy, p.z() + dz))
                        .toList();
                te.add(new RoofEdge(e.id(), e.kind(), e.startVertexId(), e.endVertexId(),
                        pts, e.tangents(), e.adjacentFaceIds(), List.of()));
            }
            return new RoofTopologyNetwork(
                    roofId, hostId, roofType, baseY + dy, designedPeakY + dy, degenerateApex, tv, te, faces);
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roofId", roofId);
            m.put("hostId", hostId);
            m.put("roofType", roofType.name());
            m.put("baseY", baseY);
            m.put("designedPeakY", round4(designedPeakY));
            m.put("degenerateApex", degenerateApex);
            m.put("vertexCount", vertices.size());
            m.put("edgeCount", edges.size());
            m.put("faceCount", faces.size());
            m.put("vertices", vertices.stream().map(RoofVertex::toMap).toList());
            m.put("edges", edges.stream().map(RoofEdge::toMap).toList());
            m.put("faces", faces.stream().map(RoofFaceRef::toMap).toList());
            return m;
        }
    }

    private static double round4(double v) {
        return Double.isFinite(v) ? Math.round(v * 10000.0) / 10000.0 : v;
    }
}
