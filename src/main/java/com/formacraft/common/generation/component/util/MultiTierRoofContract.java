package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Multi-tier roof relationship &amp; vertical envelope contract (Phase 02.4.3-D.0, Tasks 3–6).
 *
 * <p>Models multi-tier roofs (double-eave pavilions, pagodas, tower+podium complexes, setback decks)
 * as <b>independent {@code ROOF} components</b> with explicit or inferred tier/host relationships,
 * rather than embedding a second visual roof inside a single {@code RoofGenerator}.
 *
 * <p>Reuses existing {@code Component}, {@code host_id}, {@code slot_id}, and
 * {@link CompositeRoofIntersectionSolver.RoofRelation}. Zero cultural keyword triggers and zero
 * automatic tier insertion.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class MultiTierRoofContract {
    public static final String PARAM_TIER_ID = "roof_tier_id";
    public static final String PARAM_TIER_ORDER = "roof_tier_order";
    public static final String PARAM_TIER_RELATION = "roof_tier_relation";
    public static final String PARAM_UPPER_HOST_ID = "upper_host_id";
    public static final int MAX_TIER_ORDER = 16;

    public enum TierRelationMode {
        /** Default: inferred from vertical separation &amp; host/peer authorization. */
        AUTO,
        /** Explicitly independent roof (never subjected to upper-envelope boolean subtraction). */
        INDEPENDENT,
        /** Vertically stacked tier (e.g. lower/upper eave tier; preserves independent geometry &amp; topology). */
        STACKED,
        /** Same-level composite intersecting roof (participates in valley/ridge truncation). */
        COMPOSITE,
        /** Lower tier penetrated by an upper inter-tier host mass (clips/carves only the host footprint). */
        PENETRATED_BY_UPPER_HOST
    }

    public record TierSpec(
            String tierId,
            int tierOrder,
            TierRelationMode relationMode,
            String upperHostId,
            boolean explicitlyAuthored
    ) {
        public static final TierSpec DEFAULT = new TierSpec("", 0, TierRelationMode.AUTO, "", false);

        public boolean blocksCompositeSubtraction() {
            return relationMode == TierRelationMode.INDEPENDENT
                    || relationMode == TierRelationMode.STACKED
                    || relationMode == TierRelationMode.PENETRATED_BY_UPPER_HOST;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            if (!tierId.isEmpty()) m.put("tierId", tierId);
            if (tierOrder > 0) m.put("tierOrder", tierOrder);
            m.put("relationMode", relationMode.name());
            if (!upperHostId.isEmpty()) m.put("upperHostId", upperHostId);
            m.put("explicitlyAuthored", explicitlyAuthored);
            return m;
        }
    }

    /** Recorded post-compile vertical envelope and ownership summary for one roof tier. */
    public record TierEnvelope(
            String roofId,
            String hostId,
            TierSpec tierSpec,
            String roofType,
            int minX, int maxX,
            int minY, int maxY,
            int minZ, int maxZ,
            int voxelCount,
            int occludedColumnCount,
            boolean incompleteIntersection,
            List<String> penetratedByHostIds
    ) {
        public TierEnvelope {
            penetratedByHostIds = penetratedByHostIds == null ? List.of() : List.copyOf(penetratedByHostIds);
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roofId", roofId);
            m.put("hostId", hostId == null ? "" : hostId);
            m.put("roofType", roofType == null ? "" : roofType);
            m.put("tier", tierSpec.toMap());
            m.put("bounds", Map.of(
                    "minX", minX, "maxX", maxX,
                    "minY", minY, "maxY", maxY,
                    "minZ", minZ, "maxZ", maxZ));
            m.put("voxelCount", voxelCount);
            m.put("occludedColumnCount", occludedColumnCount);
            m.put("incompleteIntersection", incompleteIntersection);
            if (!penetratedByHostIds.isEmpty()) m.put("penetratedByHostIds", penetratedByHostIds);
            return m;
        }
    }

    private MultiTierRoofContract() {}

    public static TierSpec parse(Map<String, Object> params) {
        if (params == null) return TierSpec.DEFAULT;
        boolean hasAny = params.containsKey(PARAM_TIER_ID)
                || params.containsKey(PARAM_TIER_ORDER)
                || params.containsKey(PARAM_TIER_RELATION)
                || params.containsKey(PARAM_UPPER_HOST_ID);
        if (!hasAny) return TierSpec.DEFAULT;

        String tierId = "";
        if (params.containsKey(PARAM_TIER_ID)) {
            Object raw = params.get(PARAM_TIER_ID);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ID, "must be a non-empty string");
            }
            tierId = s.trim();
        }

        int tierOrder = 0;
        if (params.containsKey(PARAM_TIER_ORDER)) {
            Object raw = params.get(PARAM_TIER_ORDER);
            if (!(raw instanceof Number n)) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ORDER, "must be an integer in [1, " + MAX_TIER_ORDER + "]");
            }
            double d = n.doubleValue();
            if (!Double.isFinite(d) || Math.floor(d) != d || d < 1 || d > MAX_TIER_ORDER) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ORDER, "must be an integer in [1, " + MAX_TIER_ORDER + "]");
            }
            tierOrder = (int) d;
        }

        TierRelationMode mode = TierRelationMode.AUTO;
        if (params.containsKey(PARAM_TIER_RELATION)) {
            Object raw = params.get(PARAM_TIER_RELATION);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_TIER_RELATION, "must be a non-empty string");
            }
            try {
                mode = TierRelationMode.valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw RoofGeometryContract.invalid(PARAM_TIER_RELATION, "unsupported roof_tier_relation: " + s);
            }
        }

        String upperHostId = "";
        if (params.containsKey(PARAM_UPPER_HOST_ID)) {
            Object raw = params.get(PARAM_UPPER_HOST_ID);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID, "must be a non-empty string");
            }
            upperHostId = s.trim();
        }

        if (mode == TierRelationMode.PENETRATED_BY_UPPER_HOST && upperHostId.isEmpty()) {
            throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID,
                    "required when roof_tier_relation='penetrated_by_upper_host'");
        }
        if (mode == TierRelationMode.INDEPENDENT && !upperHostId.isEmpty()) {
            throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID,
                    "not allowed when roof_tier_relation='independent'");
        }
        return new TierSpec(tierId, tierOrder, mode, upperHostId, true);
    }

    // ── Phase 02.4.3-D.1 Tasks 1, 2 & 4: Building-Level Multi-Tier Resolution & Penetration Clipping ──

    /** Plan-space inclusive 3D bounds of a structural host component (e.g. MASS_MAIN / TOWER). */
    public record HostBounds(
            String hostId,
            int minX, int maxX,
            int minY, int maxY,
            int minZ, int maxZ
    ) {
        public boolean overlapsXz(int rMinX, int rMaxX, int rMinZ, int rMaxZ) {
            return minX <= rMaxX && maxX >= rMinX && minZ <= rMaxZ && maxZ >= rMinZ;
        }

        public boolean overlaps3d(int rMinX, int rMaxX, int rMinY, int rMaxY, int rMinZ, int rMaxZ) {
            return overlapsXz(rMinX, rMaxX, rMinZ, rMaxZ) && minY <= rMaxY && maxY >= rMinY;
        }
    }

    /** Per-roof input into building-level multi-tier layout resolution. */
    public record RoofLayoutInput(
            String roofId,
            String hostId,
            TierSpec tierSpec,
            int minX, int maxX,
            int minY, int maxY,
            int minZ, int maxZ
    ) {}

    /**
     * Building-level resolved multi-tier layout (Phase 02.4.3-D.1 Task 1).
     * Validates tier ordering against actual elevation, host existence, absence of self-reference/cycles,
     * relation/upper_host_id consistency, and vertical non-overlap for STACKED tiers.
     */
    public record ResolvedMultiTierLayout(
            boolean valid,
            String errorCode,
            String errorMessage,
            Map<Integer, List<String>> roofIdsByTierOrder,
            Map<String, List<String>> penetratingHostIdsByRoof
    ) {
        public static ResolvedMultiTierLayout ok(
                Map<Integer, List<String>> byTier,
                Map<String, List<String>> penetrating
        ) {
            Map<Integer, List<String>> copyTier = new LinkedHashMap<>();
            byTier.forEach((k, v) -> copyTier.put(k, List.copyOf(v)));
            Map<String, List<String>> copyPen = new LinkedHashMap<>();
            penetrating.forEach((k, v) -> copyPen.put(k, List.copyOf(v)));
            return new ResolvedMultiTierLayout(true, null, null,
                    Collections.unmodifiableMap(copyTier),
                    Collections.unmodifiableMap(copyPen));
        }

        public static ResolvedMultiTierLayout fail(String code, String message) {
            return new ResolvedMultiTierLayout(false, code, message, Map.of(), Map.of());
        }
    }

    public static ResolvedMultiTierLayout resolveLayout(
            List<RoofLayoutInput> roofs,
            Map<String, HostBounds> hostBoundsById
    ) {
        if (roofs == null || roofs.isEmpty()) {
            return ResolvedMultiTierLayout.ok(Map.of(), Map.of());
        }
        Map<String, HostBounds> hosts = hostBoundsById == null ? Map.of() : hostBoundsById;
        Map<String, List<String>> penetratingByRoof = new LinkedHashMap<>();
        Map<String, String> upperHostByHost = new HashMap<>();
        Map<String, Integer> tierOrderByTierId = new HashMap<>();

        for (RoofLayoutInput r : roofs) {
            TierSpec ts = r.tierSpec() == null ? TierSpec.DEFAULT : r.tierSpec();
            String roofId = r.roofId() == null ? "" : r.roofId();
            String hostId = r.hostId() == null ? "" : r.hostId();
            String upperHost = ts.upperHostId() == null ? "" : ts.upperHostId();

            if (!ts.tierId().isEmpty() && ts.tierOrder() > 0) {
                Integer prev = tierOrderByTierId.putIfAbsent(ts.tierId(), ts.tierOrder());
                if (prev != null && prev != ts.tierOrder()) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Conflicting roof_tier_order (" + prev + " vs " + ts.tierOrder()
                                    + ") for roof_tier_id='" + ts.tierId() + "'");
                }
            }

            if (ts.relationMode() == TierRelationMode.PENETRATED_BY_UPPER_HOST && upperHost.isEmpty()) {
                return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                        "Roof '" + roofId + "' declares roof_tier_relation=penetrated_by_upper_host without upper_host_id");
            }
            if (ts.relationMode() == TierRelationMode.INDEPENDENT && !upperHost.isEmpty()) {
                return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                        "Roof '" + roofId + "' declares roof_tier_relation=independent with conflicting upper_host_id='"
                                + upperHost + "'");
            }

            if (!upperHost.isEmpty()) {
                if (upperHost.equalsIgnoreCase(roofId) || (!hostId.isEmpty() && upperHost.equalsIgnoreCase(hostId))) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' has self-referencing upper_host_id='" + upperHost + "'");
                }
                HostBounds hb = hosts.get(upperHost);
                if (hb == null) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' references unknown upper_host_id='" + upperHost + "'");
                }
                if (!hostId.isEmpty()) {
                    upperHostByHost.put(hostId, upperHost);
                }
                if (hb.overlaps3d(r.minX(), r.maxX(), r.minY(), r.maxY(), r.minZ(), r.maxZ())) {
                    penetratingByRoof.computeIfAbsent(roofId, k -> new ArrayList<>()).add(upperHost);
                }
            }
        }

        // Cycle check across host -> upper_host chains.
        for (String startHost : upperHostByHost.keySet()) {
            Set<String> seen = new HashSet<>();
            String cur = startHost;
            while (cur != null && upperHostByHost.containsKey(cur)) {
                if (!seen.add(cur)) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Cyclic upper_host_id reference detected involving host '" + cur + "'");
                }
                cur = upperHostByHost.get(cur);
            }
        }

        // Pairwise tier_order vs elevation and STACKED vertical overlap validation.
        for (int i = 0; i < roofs.size(); i++) {
            RoofLayoutInput a = roofs.get(i);
            TierSpec ta = a.tierSpec() == null ? TierSpec.DEFAULT : a.tierSpec();
            for (int j = i + 1; j < roofs.size(); j++) {
                RoofLayoutInput b = roofs.get(j);
                TierSpec tb = b.tierSpec() == null ? TierSpec.DEFAULT : b.tierSpec();

                if (ta.tierOrder() > 0 && tb.tierOrder() > 0 && ta.tierOrder() != tb.tierOrder()) {
                    RoofLayoutInput lowerOrder = ta.tierOrder() < tb.tierOrder() ? a : b;
                    RoofLayoutInput higherOrder = ta.tierOrder() < tb.tierOrder() ? b : a;
                    if (lowerOrder.minY() > higherOrder.minY()) {
                        return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                                "Inverted roof_tier_order vs actual elevation: roof '" + lowerOrder.roofId()
                                        + "' (tier_order=" + lowerOrder.tierSpec().tierOrder() + ", minY=" + lowerOrder.minY()
                                        + ") sits above roof '" + higherOrder.roofId()
                                        + "' (tier_order=" + higherOrder.tierSpec().tierOrder() + ", minY=" + higherOrder.minY() + ")");
                    }
                }

                boolean stackedPair = ta.relationMode() == TierRelationMode.STACKED
                        || tb.relationMode() == TierRelationMode.STACKED
                        || (ta.tierOrder() > 0 && tb.tierOrder() > 0 && ta.tierOrder() != tb.tierOrder()
                        && ta.relationMode() != TierRelationMode.COMPOSITE
                        && tb.relationMode() != TierRelationMode.COMPOSITE);
                if (stackedPair) {
                    boolean xzOverlap = a.minX() <= b.maxX() && a.maxX() >= b.minX()
                            && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
                    boolean yOverlap = Math.min(a.maxY(), b.maxY()) >= Math.max(a.minY(), b.minY());
                    if (xzOverlap && yOverlap) {
                        return ResolvedMultiTierLayout.fail("E_ROOF_GEOMETRY_CONFLICT",
                                "Stacked/multi-tier roofs '" + a.roofId() + "' (Y=" + a.minY() + ".." + a.maxY()
                                        + ") and '" + b.roofId() + "' (Y=" + b.minY() + ".." + b.maxY()
                                        + ") overlap vertically in shared XZ footprint");
                    }
                }
            }
        }

        // Group roofs by effective tier order (preserving multiple composite roofs on the same tier).
        List<RoofLayoutInput> sorted = new ArrayList<>(roofs);
        sorted.sort(Comparator.comparingInt((RoofLayoutInput r) ->
                        (r.tierSpec() != null && r.tierSpec().tierOrder() > 0) ? r.tierSpec().tierOrder() : Integer.MAX_VALUE)
                .thenComparingInt(RoofLayoutInput::minY)
                .thenComparing(r -> r.roofId() == null ? "" : r.roofId()));
        Map<Integer, List<String>> byTier = new LinkedHashMap<>();
        for (RoofLayoutInput r : sorted) {
            int order = (r.tierSpec() != null && r.tierSpec().tierOrder() > 0) ? r.tierSpec().tierOrder() : 1;
            byTier.computeIfAbsent(order, k -> new ArrayList<>()).add(r.roofId());
        }
        return ResolvedMultiTierLayout.ok(byTier, penetratingByRoof);
    }

    /**
     * Clips a lower-tier roof's topology network against an authorized penetrating upper host's
     * inclusive XZ footprint {@code [exMinX..exMaxX] x [exMinZ..exMaxZ]} (Phase 02.4.3-D.1 Tasks 2 &amp; 4).
     *
     * <p>Edges lying completely inside the upper host (e.g. centered lower-tier main ridge) are removed;
     * edges crossing the host boundary (e.g. hip ridges or off-center main ridge) are truncated cleanly
     * at the exact boundary intersection with {@link RoofTopology.VertexKind#TRUNCATED_END} vertices;
     * outer eave edges remain untouched.
     */
    public static RoofTopology.RoofTopologyNetwork clipTopologyByExclusionBox(
            RoofTopology.RoofTopologyNetwork topo,
            HostBounds box
    ) {
        if (topo == null || box == null) return topo;
        double x0 = box.minX() - 0.5;
        double x1 = box.maxX() + 0.5;
        double z0 = box.minZ() - 0.5;
        double z1 = box.maxZ() + 0.5;

        Map<String, RoofTopology.RoofVertex> origVertById = new LinkedHashMap<>();
        for (var v : topo.vertices()) origVertById.put(v.id(), v);

        Map<String, RoofTopology.RoofVertex> outVertById = new LinkedHashMap<>();
        List<RoofTopology.RoofEdge> outEdges = new ArrayList<>();
        int[] truncCounter = new int[]{0};

        for (var edge : topo.edges()) {
            List<RoofTopology.Point3d> curve = edge.continuousCurve();
            if (curve == null || curve.size() < 2) continue;

            // Collect contiguous outside sub-polylines via exact ray-AABB clipping per segment.
            List<List<RoofTopology.Point3d>> subChains = new ArrayList<>();
            List<RoofTopology.Point3d> current = new ArrayList<>();
            for (int i = 0; i < curve.size() - 1; i++) {
                RoofTopology.Point3d a = curve.get(i);
                RoofTopology.Point3d b = curve.get(i + 1);
                List<double[]> outsideIntervals = clipSegmentOutsideRect(a.x(), a.z(), b.x(), b.z(), x0, x1, z0, z1);
                if (outsideIntervals.isEmpty()) {
                    if (current.size() >= 2) subChains.add(current);
                    current = new ArrayList<>();
                    continue;
                }
                for (double[] iv : outsideIntervals) {
                    RoofTopology.Point3d pStart = lerp3(a, b, iv[0]);
                    RoofTopology.Point3d pEnd = lerp3(a, b, iv[1]);
                    if (dist3(pStart, pEnd) < 1e-4) continue;
                    if (!current.isEmpty() && dist3(current.get(current.size() - 1), pStart) <= 0.02) {
                        current.add(pEnd);
                    } else {
                        if (current.size() >= 2) subChains.add(current);
                        current = new ArrayList<>();
                        current.add(pStart);
                        current.add(pEnd);
                    }
                }
            }
            if (current.size() >= 2) subChains.add(current);

            int subIdx = 0;
            for (List<RoofTopology.Point3d> chain : subChains) {
                double arcLen = 0.0;
                for (int i = 0; i < chain.size() - 1; i++) arcLen += dist3(chain.get(i), chain.get(i + 1));
                if (arcLen < 0.25) continue;

                RoofTopology.Point3d first = chain.get(0);
                RoofTopology.Point3d last = chain.get(chain.size() - 1);
                String startId;
                RoofTopology.RoofVertex origStart = origVertById.get(edge.startVertexId());
                if (origStart != null && dist3(origStart.designPosition(), first) <= 0.03) {
                    startId = origStart.id();
                    outVertById.putIfAbsent(startId, origStart);
                } else {
                    startId = "pen_trunc_" + (truncCounter[0]++);
                    RoofTopology.Vec3d tan = unitVec(first, chain.get(1));
                    outVertById.put(startId, new RoofTopology.RoofVertex(
                            startId, RoofTopology.VertexKind.TRUNCATED_END, first, tan,
                            edge.adjacentFaceIds(), RoofTopology.SurfaceBinding.UNBOUND));
                }

                String endId;
                RoofTopology.RoofVertex origEnd = origVertById.get(edge.endVertexId());
                if (origEnd != null && dist3(origEnd.designPosition(), last) <= 0.03) {
                    endId = origEnd.id();
                    outVertById.putIfAbsent(endId, origEnd);
                } else {
                    endId = "pen_trunc_" + (truncCounter[0]++);
                    RoofTopology.Vec3d tan = unitVec(chain.get(chain.size() - 2), last);
                    outVertById.put(endId, new RoofTopology.RoofVertex(
                            endId, RoofTopology.VertexKind.TRUNCATED_END, last, tan,
                            edge.adjacentFaceIds(), RoofTopology.SurfaceBinding.UNBOUND));
                }

                List<RoofTopology.Vec3d> tangents = new ArrayList<>(chain.size());
                for (int i = 0; i < chain.size(); i++) {
                    RoofTopology.Point3d p0 = i == 0 ? chain.get(0) : chain.get(i - 1);
                    RoofTopology.Point3d p1 = i == chain.size() - 1 ? chain.get(i) : chain.get(i + 1);
                    tangents.add(unitVec(p0, p1));
                }
                List<RoofTopology.SurfaceBinding> bindings = Collections.nCopies(
                        chain.size(), RoofTopology.SurfaceBinding.UNBOUND);
                String newEdgeId = (subChains.size() == 1) ? edge.id() : (edge.id() + "_p" + subIdx);
                subIdx++;
                outEdges.add(new RoofTopology.RoofEdge(
                        newEdgeId, edge.kind(), startId, endId,
                        chain, tangents, edge.adjacentFaceIds(), bindings));
            }
        }

        // Preserve any non-occluded APEX vertex outside the exclusion box.
        for (var v : topo.vertices()) {
            if (v.kind() == RoofTopology.VertexKind.APEX && !outVertById.containsKey(v.id())) {
                var p = v.designPosition();
                if (!(p.x() > x0 && p.x() < x1 && p.z() > z0 && p.z() < z1)) {
                    outVertById.put(v.id(), v);
                }
            }
        }

        return new RoofTopology.RoofTopologyNetwork(
                topo.roofId(), topo.hostId(), topo.roofType(),
                topo.baseY(), topo.designedPeakY(), topo.degenerateApex(),
                new ArrayList<>(outVertById.values()), outEdges, topo.faces());
    }

    private static List<double[]> clipSegmentOutsideRect(
            double ax, double az, double bx, double bz,
            double x0, double x1, double z0, double z1
    ) {
        double dx = bx - ax;
        double dz = bz - az;
        double tEnter = 0.0;
        double tExit = 1.0;

        double[] p = new double[]{-dx, dx, -dz, dz};
        double[] q = new double[]{ax - x0, x1 - ax, az - z0, z1 - az};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1e-9) {
                if (q[i] < 0) return List.of(new double[]{0.0, 1.0});
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > tEnter) tEnter = t;
                } else {
                    if (t < tExit) tExit = t;
                }
            }
        }
        if (tEnter >= tExit - 1e-6) {
            return List.of(new double[]{0.0, 1.0});
        }
        List<double[]> out = new ArrayList<>(2);
        if (tEnter > 1e-5) out.add(new double[]{0.0, Math.min(1.0, tEnter)});
        if (tExit < 1.0 - 1e-5) out.add(new double[]{Math.max(0.0, tExit), 1.0});
        return out;
    }

    private static RoofTopology.Point3d lerp3(RoofTopology.Point3d a, RoofTopology.Point3d b, double t) {
        return new RoofTopology.Point3d(
                a.x() + (b.x() - a.x()) * t,
                a.y() + (b.y() - a.y()) * t,
                a.z() + (b.z() - a.z()) * t);
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static RoofTopology.Vec3d unitVec(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-9) return new RoofTopology.Vec3d(1, 0, 0);
        return new RoofTopology.Vec3d(dx / len, dy / len, dz / len);
    }
}
