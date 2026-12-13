package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;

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
    public static final String PARAM_UPPER_HOST_IDS = "upper_host_ids";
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
            List<String> upperHostIds,
            boolean explicitlyAuthored
    ) {
        public static final TierSpec DEFAULT = new TierSpec("", 0, TierRelationMode.AUTO, "", List.of(), false);

        public TierSpec(
                String tierId,
                int tierOrder,
                TierRelationMode relationMode,
                String upperHostId,
                boolean explicitlyAuthored
        ) {
            this(tierId, tierOrder, relationMode,
                    upperHostId == null ? "" : upperHostId,
                    (upperHostId == null || upperHostId.isBlank()) ? List.of() : List.of(upperHostId),
                    explicitlyAuthored);
        }

        public TierSpec {
            tierId = tierId == null ? "" : tierId;
            upperHostId = upperHostId == null ? "" : upperHostId;
            if (upperHostIds == null || upperHostIds.isEmpty()) {
                upperHostIds = upperHostId.isBlank() ? List.of() : List.of(upperHostId);
            } else {
                upperHostIds = List.copyOf(new LinkedHashSet<>(upperHostIds));
                if (upperHostId.isBlank()) upperHostId = upperHostIds.get(0);
            }
        }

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
            if (upperHostIds.size() > 1) m.put("upperHostIds", upperHostIds);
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
                || params.containsKey(PARAM_UPPER_HOST_ID)
                || params.containsKey(PARAM_UPPER_HOST_IDS);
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

        List<String> upperHostIds = new ArrayList<>();
        String upperHostId = "";
        if (params.containsKey(PARAM_UPPER_HOST_ID)) {
            Object raw = params.get(PARAM_UPPER_HOST_ID);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID, "must be a non-empty string");
            }
            upperHostId = s.trim();
            upperHostIds.add(upperHostId);
        }
        if (params.containsKey(PARAM_UPPER_HOST_IDS)) {
            Object raw = params.get(PARAM_UPPER_HOST_IDS);
            if (!(raw instanceof List<?> list) || list.isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_IDS, "must be a non-empty list of host IDs");
            }
            for (Object item : list) {
                if (!(item instanceof String s) || s.trim().isEmpty()) {
                    throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_IDS, "each upper_host_ids entry must be a non-empty string");
                }
                String trimmed = s.trim();
                if (!upperHostIds.contains(trimmed)) upperHostIds.add(trimmed);
            }
            if (upperHostId.isEmpty() && !upperHostIds.isEmpty()) {
                upperHostId = upperHostIds.get(0);
            }
        }

        if (mode == TierRelationMode.PENETRATED_BY_UPPER_HOST && upperHostIds.isEmpty()) {
            throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID,
                    "required when roof_tier_relation='penetrated_by_upper_host'");
        }
        if (mode == TierRelationMode.INDEPENDENT && !upperHostIds.isEmpty()) {
            throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID,
                    "not allowed when roof_tier_relation='independent'");
        }
        return new TierSpec(tierId, tierOrder, mode, upperHostId, upperHostIds, true);
    }

    // ── Phase 02.4.3-D.1 Tasks 1, 2 & 4: Building-Level Multi-Tier Resolution & Penetration Clipping ──

    /**
     * Unified 3D penetration domain shared by emission clipping, post-emission carving, occlusion,
     * and topology clipping (Phase 02.4.3-D.2 Task 0.1).
     *
     * <p>Respects real non-rectangular footprints (L-shape, courtyard, polygon), post-CSG 3D boolean
     * subtract voids, AND upper/lower Y bounds ({@code [minY..maxY]}) — never raw unbounded AABB.
     */
    public record ResolvedPenetrationDomain(
            String hostId,
            int minX, int maxX,
            int minY, int maxY,
            int minZ, int maxZ,
            ResolvedFootprint footprint,
            Set<Long> solidVoxels3d,
            Set<Long> solidColumnsXz
    ) {
        public ResolvedPenetrationDomain(String hostId, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
            this(hostId, minX, maxX, minY, maxY, minZ, maxZ, null, null, null);
        }

        public HostBounds toHostBounds() {
            return new HostBounds(hostId, minX, maxX, minY, maxY, minZ, maxZ);
        }

        public boolean containsXz(int x, int z) {
            if (x < minX || x > maxX || z < minZ || z > maxZ) return false;
            if (solidColumnsXz != null) {
                return MassBooleanComposition.inPackRange2(x, z)
                        && solidColumnsXz.contains(MassBooleanComposition.pack2(x, z));
            }
            if (footprint != null) {
                return footprint.contains(x - minX, z - minZ);
            }
            return true;
        }

        public boolean containsVoxel(int x, int y, int z) {
            if (y < minY || y > maxY) return false;
            if (x < minX || x > maxX || z < minZ || z > maxZ) return false;
            if (solidVoxels3d != null) {
                return MassBooleanComposition.inPackRange3(x, y, z)
                        && solidVoxels3d.contains(MassBooleanComposition.pack3(x, y, z));
            }
            return containsXz(x, z);
        }

        public boolean containsPoint3d(double x, double y, double z) {
            if (y < minY - 0.5 || y > maxY + 0.5) return false;
            int ix = (int) Math.floor(x + 0.5);
            int iz = (int) Math.floor(z + 0.5);
            int iy = (int) Math.floor(y + 0.5);
            int clampedY = Math.max(minY, Math.min(maxY, iy));
            return containsVoxel(ix, clampedY, iz);
        }

        public boolean overlapsXz(int rMinX, int rMaxX, int rMinZ, int rMaxZ) {
            return minX <= rMaxX && maxX >= rMinX && minZ <= rMaxZ && maxZ >= rMinZ;
        }

        public boolean overlaps3d(int rMinX, int rMaxX, int rMinY, int rMaxY, int rMinZ, int rMaxZ) {
            if (!overlapsXz(rMinX, rMaxX, rMinZ, rMaxZ)) return false;
            if (minY > rMaxY || maxY < rMinY) return false;
            int ox0 = Math.max(minX, rMinX), ox1 = Math.min(maxX, rMaxX);
            int oy0 = Math.max(minY, rMinY), oy1 = Math.min(maxY, rMaxY);
            int oz0 = Math.max(minZ, rMinZ), oz1 = Math.min(maxZ, rMaxZ);
            for (int y = oy0; y <= oy1; y++) {
                for (int x = ox0; x <= ox1; x++) {
                    for (int z = oz0; z <= oz1; z++) {
                        if (containsVoxel(x, y, z)) return true;
                    }
                }
            }
            return false;
        }

        /** Builds a real 3D penetration domain from a validated structural host component in plan coordinates. */
        public static ResolvedPenetrationDomain fromHostComponent(
                String hostId,
                Component hostComponent,
                int originX, int originY, int originZ,
                int width, int height, int depth
        ) {
            int w = Math.max(1, width);
            int h = Math.max(1, height);
            int d = Math.max(1, depth);
            if (hostComponent != null && MassBooleanComposition.needsCsg(hostComponent)) {
                try {
                    var csg = MassBooleanComposition.composeFromComponent(hostComponent);
                    if (csg != null && csg.voxels() != null && !csg.voxels().isEmpty()) {
                        Set<Long> voxels = new HashSet<>(csg.voxels().size());
                        Set<Long> cols = new HashSet<>();
                        int bx0 = Integer.MAX_VALUE, bx1 = Integer.MIN_VALUE;
                        int by0 = Integer.MAX_VALUE, by1 = Integer.MIN_VALUE;
                        int bz0 = Integer.MAX_VALUE, bz1 = Integer.MIN_VALUE;
                        for (var vox : csg.voxels()) {
                            int wx = originX + vox.x();
                            int wy = originY + vox.y();
                            int wz = originZ + vox.z();
                            if (MassBooleanComposition.inPackRange3(wx, wy, wz)) {
                                voxels.add(MassBooleanComposition.pack3(wx, wy, wz));
                                cols.add(MassBooleanComposition.pack2(wx, wz));
                                if (wx < bx0) bx0 = wx; if (wx > bx1) bx1 = wx;
                                if (wy < by0) by0 = wy; if (wy > by1) by1 = wy;
                                if (wz < bz0) bz0 = wz; if (wz > bz1) bz1 = wz;
                            }
                        }
                        if (!voxels.isEmpty()) {
                            return new ResolvedPenetrationDomain(
                                    hostId, bx0, bx1, by0, by1, bz0, bz1,
                                    null, Collections.unmodifiableSet(voxels), Collections.unmodifiableSet(cols));
                        }
                    }
                } catch (Exception ignored) {
                    // Fallback to footprint resolution if CSG composition cannot run on a partial stub.
                }
            }
            ResolvedFootprint fp = null;
            if (hostComponent != null) {
                try {
                    fp = ResolvedBuildingGeometry.resolve(hostComponent).footprint();
                } catch (Exception ignored) {}
            }
            return new ResolvedPenetrationDomain(
                    hostId,
                    originX, originX + w - 1,
                    originY, originY + h - 1,
                    originZ, originZ + d - 1,
                    fp, null, null);
        }
    }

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

        public ResolvedPenetrationDomain toDomain() {
            return new ResolvedPenetrationDomain(hostId, minX, maxX, minY, maxY, minZ, maxZ);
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
            Map<String, List<String>> penetratingHostIdsByRoof,
            String failedComponentId,
            String failedParam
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
                    Collections.unmodifiableMap(copyPen), "", "");
        }

        public static ResolvedMultiTierLayout fail(String code, String message) {
            return new ResolvedMultiTierLayout(false, code, message, Map.of(), Map.of(), "", "");
        }

        public static ResolvedMultiTierLayout fail(String code, String message, String failedComponentId, String failedParam) {
            return new ResolvedMultiTierLayout(false, code, message, Map.of(), Map.of(),
                    failedComponentId == null ? "" : failedComponentId,
                    failedParam == null ? "" : failedParam);
        }
    }

    public static ResolvedMultiTierLayout resolveLayout(
            List<RoofLayoutInput> roofs,
            Map<String, HostBounds> hostBoundsById
    ) {
        Map<String, ResolvedPenetrationDomain> domains = new LinkedHashMap<>();
        if (hostBoundsById != null) {
            hostBoundsById.forEach((k, v) -> domains.put(k, v.toDomain()));
        }
        return resolveLayoutDomains(roofs, domains);
    }

    /**
     * Phase 02.4.3-D.2 Tasks 0.3 &amp; 0.4: Building-level grouped multi-tier resolution using real
     * 3D {@link ResolvedPenetrationDomain}s, connected building tier grouping (independent towers never
     * conflict on global {@code tier_order}), multi-value host adjacency + DFS cycle detection, and
     * strict validation that {@code PENETRATED_BY_UPPER_HOST} hosts actually intersect above/through the roof.
     */
    public static ResolvedMultiTierLayout resolveLayoutDomains(
            List<RoofLayoutInput> roofs,
            Map<String, ResolvedPenetrationDomain> hostDomainsById
    ) {
        if (roofs == null || roofs.isEmpty()) {
            return ResolvedMultiTierLayout.ok(Map.of(), Map.of());
        }
        Map<String, ResolvedPenetrationDomain> hosts = hostDomainsById == null ? Map.of() : hostDomainsById;
        Map<String, List<String>> penetratingByRoof = new LinkedHashMap<>();
        Map<String, Set<String>> upperHostsByHost = new LinkedHashMap<>();
        Map<String, Integer> tierOrderByTierId = new HashMap<>();

        for (RoofLayoutInput r : roofs) {
            TierSpec ts = r.tierSpec() == null ? TierSpec.DEFAULT : r.tierSpec();
            String roofId = r.roofId() == null ? "" : r.roofId();
            String hostId = r.hostId() == null ? "" : r.hostId();
            List<String> upperList = ts.upperHostIds();

            if (!ts.tierId().isEmpty() && ts.tierOrder() > 0) {
                Integer prev = tierOrderByTierId.putIfAbsent(ts.tierId(), ts.tierOrder());
                if (prev != null && prev != ts.tierOrder()) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Conflicting roof_tier_order (" + prev + " vs " + ts.tierOrder()
                                    + ") for roof_tier_id='" + ts.tierId() + "'");
                }
            }

            if (ts.relationMode() == TierRelationMode.PENETRATED_BY_UPPER_HOST && upperList.isEmpty()) {
                return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                        "Roof '" + roofId + "' declares roof_tier_relation=penetrated_by_upper_host without upper_host_id",
                        roofId, "params.upper_host_id");
            }
            if (ts.relationMode() == TierRelationMode.INDEPENDENT && !upperList.isEmpty()) {
                return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                        "Roof '" + roofId + "' declares roof_tier_relation=independent with conflicting upper_host_id='"
                                + upperList.get(0) + "'",
                        roofId, "params.upper_host_id");
            }

            for (String upperHost : upperList) {
                if (upperHost == null || upperHost.isBlank()) continue;
                if (upperHost.equalsIgnoreCase(roofId) || (!hostId.isEmpty() && upperHost.equalsIgnoreCase(hostId))) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' has self-referencing upper_host_id='" + upperHost + "'",
                            roofId, "params.upper_host_id");
                }
                ResolvedPenetrationDomain dom = hosts.get(upperHost);
                if (dom == null) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' references unknown or non-structural upper_host_id='" + upperHost + "'",
                            roofId, "params.upper_host_id");
                }
                if (!hostId.isEmpty()) {
                    upperHostsByHost.computeIfAbsent(hostId, k -> new LinkedHashSet<>()).add(upperHost);
                }
                if (dom.maxY() < r.minY()) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' (minY=" + r.minY() + ") references upper_host_id='"
                                    + upperHost + "' which sits strictly below it (maxY=" + dom.maxY() + ")",
                            roofId, "params.upper_host_id");
                }
                boolean overlaps = dom.overlaps3d(r.minX(), r.maxX(), r.minY(), r.maxY(), r.minZ(), r.maxZ());
                boolean xzOverlaps = dom.minX() <= r.maxX() && dom.maxX() >= r.minX()
                        && dom.minZ() <= r.maxZ() && dom.maxZ() >= r.minZ();
                boolean stackedDirectlyAbove = xzOverlaps && dom.minY() >= r.minY() && dom.minY() <= r.maxY() + 2;
                if (ts.relationMode() == TierRelationMode.PENETRATED_BY_UPPER_HOST && !overlaps && !stackedDirectlyAbove) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Roof '" + roofId + "' declares penetrated_by_upper_host='" + upperHost
                                    + "' but their real 3D domains do not intersect",
                            roofId, "params.upper_host_id");
                }
                if (overlaps) {
                    penetratingByRoof.computeIfAbsent(roofId, k -> new ArrayList<>()).add(upperHost);
                }
            }
        }

        // 3-color DFS cycle detection across multi-valued host -> upper_hosts graph (supports 1:N branching!).
        Map<String, Integer> color = new HashMap<>(); // 0=unvisited, 1=visiting, 2=done
        for (String startHost : upperHostsByHost.keySet()) {
            if (color.getOrDefault(startHost, 0) == 0) {
                String cycNode = findCycleDfs(startHost, upperHostsByHost, color);
                if (cycNode != null) {
                    return ResolvedMultiTierLayout.fail("E_ROOF_TIER_INVALID",
                            "Cyclic upper_host_id reference detected involving host '" + cycNode + "'");
                }
            }
        }

        // Task 0.3: Partition roofs into connected building tier groups via Union-Find so independent
        // towers/pavilions can use their own tier_order sequences without false global inversions!
        int n = roofs.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) {
            RoofLayoutInput a = roofs.get(i);
            TierSpec ta = a.tierSpec() == null ? TierSpec.DEFAULT : a.tierSpec();
            for (int j = i + 1; j < n; j++) {
                RoofLayoutInput b = roofs.get(j);
                TierSpec tb = b.tierSpec() == null ? TierSpec.DEFAULT : b.tierSpec();
                boolean sameHost = !a.hostId().isEmpty() && a.hostId().equalsIgnoreCase(b.hostId());
                boolean hostLinked = (!a.hostId().isEmpty() && tb.upperHostIds().contains(a.hostId()))
                        || (!b.hostId().isEmpty() && ta.upperHostIds().contains(b.hostId()))
                        || hostsShareAncestry(a.hostId(), b.hostId(), upperHostsByHost);
                boolean sameTierId = !ta.tierId().isEmpty() && ta.tierId().equalsIgnoreCase(tb.tierId());
                boolean xzOverlap = a.minX() <= b.maxX() && a.maxX() >= b.minX()
                        && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
                if (sameHost || hostLinked || sameTierId || xzOverlap) {
                    union(parent, i, j);
                }
            }
        }

        // Pairwise tier_order vs elevation (ONLY within the same building tier group!) and STACKED overlap.
        for (int i = 0; i < n; i++) {
            RoofLayoutInput a = roofs.get(i);
            TierSpec ta = a.tierSpec() == null ? TierSpec.DEFAULT : a.tierSpec();
            for (int j = i + 1; j < n; j++) {
                if (find(parent, i) != find(parent, j)) continue;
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

    private static String findCycleDfs(String node, Map<String, Set<String>> adj, Map<String, Integer> color) {
        color.put(node, 1);
        for (String next : adj.getOrDefault(node, Set.of())) {
            int c = color.getOrDefault(next, 0);
            if (c == 1) return next;
            if (c == 0) {
                String found = findCycleDfs(next, adj, color);
                if (found != null) return found;
            }
        }
        color.put(node, 2);
        return null;
    }

    private static boolean hostsShareAncestry(String hA, String hB, Map<String, Set<String>> adj) {
        if (hA == null || hA.isEmpty() || hB == null || hB.isEmpty()) return false;
        Set<String> reachA = reachable(hA, adj);
        if (reachA.contains(hB)) return true;
        Set<String> reachB = reachable(hB, adj);
        if (reachB.contains(hA)) return true;
        for (String r : reachA) {
            if (reachB.contains(r)) return true;
        }
        return false;
    }

    private static Set<String> reachable(String start, Map<String, Set<String>> adj) {
        Set<String> visited = new HashSet<>();
        Deque<String> q = new ArrayDeque<>();
        q.add(start);
        visited.add(start);
        while (!q.isEmpty()) {
            String cur = q.poll();
            for (String nxt : adj.getOrDefault(cur, Set.of())) {
                if (visited.add(nxt)) q.add(nxt);
            }
        }
        return visited;
    }

    private static int find(int[] p, int x) {
        while (p[x] != x) { p[x] = p[p[x]]; x = p[x]; }
        return x;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[rb] = ra;
    }

    /** Compat wrapper delegating to 3D {@link #clipTopologyByPenetrationDomain}. */
    public static RoofTopology.RoofTopologyNetwork clipTopologyByExclusionBox(
            RoofTopology.RoofTopologyNetwork topo,
            HostBounds box
    ) {
        return box == null ? topo : clipTopologyByPenetrationDomain(topo, box.toDomain());
    }

    /**
     * Clips a lower-tier roof's topology network against a real 3D {@link ResolvedPenetrationDomain}
     * (Phase 02.4.3-D.2 Task 0.2).
     *
     * <p>Respects non-rectangular footprints (L-shape, courtyard), post-CSG subtract voids, and
     * finite {@code [minY..maxY]} elevation bounds, refines exact boundary crossings via bisection,
     * and preserves {@link RoofTopology.RoofEdge#sourceEdgeId()} lineage on all surviving sub-edges.
     */
    public static RoofTopology.RoofTopologyNetwork clipTopologyByPenetrationDomain(
            RoofTopology.RoofTopologyNetwork topo,
            ResolvedPenetrationDomain domain
    ) {
        if (topo == null || domain == null) return topo;

        Map<String, RoofTopology.RoofVertex> origVertById = new LinkedHashMap<>();
        for (var v : topo.vertices()) origVertById.put(v.id(), v);

        Map<String, RoofTopology.RoofVertex> outVertById = new LinkedHashMap<>();
        List<RoofTopology.RoofEdge> outEdges = new ArrayList<>();
        int[] truncCounter = new int[]{0};

        for (var edge : topo.edges()) {
            List<RoofTopology.Point3d> curve = edge.continuousCurve();
            if (curve == null || curve.size() < 2) continue;

            // Densify polyline to <= 0.25-block steps and clip against real 3D domain with 12-step bisection.
            List<List<RoofTopology.Point3d>> subChains = new ArrayList<>();
            List<RoofTopology.Point3d> current = new ArrayList<>();
            for (int i = 0; i < curve.size() - 1; i++) {
                RoofTopology.Point3d segA = curve.get(i);
                RoofTopology.Point3d segB = curve.get(i + 1);
                double segLen = dist3(segA, segB);
                int steps = Math.max(1, (int) Math.ceil(segLen / 0.25));
                RoofTopology.Point3d prev = segA;
                boolean prevIn = domain.containsPoint3d(prev.x(), prev.y(), prev.z());
                if (!prevIn) {
                    if (current.isEmpty()) current.add(prev);
                    else if (dist3(current.get(current.size() - 1), prev) > 0.02) {
                        if (current.size() >= 2) subChains.add(current);
                        current = new ArrayList<>();
                        current.add(prev);
                    }
                }
                for (int s = 1; s <= steps; s++) {
                    RoofTopology.Point3d cur = lerp3(segA, segB, (double) s / steps);
                    boolean curIn = domain.containsPoint3d(cur.x(), cur.y(), cur.z());
                    if (!prevIn && !curIn) {
                        if (current.isEmpty() || dist3(current.get(current.size() - 1), cur) > 1e-4) {
                            current.add(cur);
                        }
                    } else if (!prevIn && curIn) {
                        RoofTopology.Point3d boundary = bisectDomainBoundary(prev, cur, false, domain);
                        if (current.isEmpty() || dist3(current.get(current.size() - 1), boundary) > 1e-4) {
                            current.add(boundary);
                        }
                        if (current.size() >= 2) subChains.add(current);
                        current = new ArrayList<>();
                    } else if (prevIn && !curIn) {
                        RoofTopology.Point3d boundary = bisectDomainBoundary(prev, cur, true, domain);
                        current = new ArrayList<>();
                        current.add(boundary);
                        if (dist3(boundary, cur) > 1e-4) current.add(cur);
                    }
                    prev = cur;
                    prevIn = curIn;
                }
            }
            if (current.size() >= 2) subChains.add(current);

            String lineageSourceId = edge.effectiveSourceEdgeId();
            int subIdx = 0;
            for (List<RoofTopology.Point3d> rawChain : subChains) {
                List<RoofTopology.Point3d> chain = simplifyCollinear(rawChain);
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
                    startId = "pen_trunc_" + domain.hostId() + "_" + (truncCounter[0]++);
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
                    endId = "pen_trunc_" + domain.hostId() + "_" + (truncCounter[0]++);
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
                        chain, tangents, edge.adjacentFaceIds(), bindings, lineageSourceId));
            }
        }

        // Preserve any non-occluded APEX vertex outside the real 3D penetration domain.
        for (var v : topo.vertices()) {
            if (v.kind() == RoofTopology.VertexKind.APEX && !outVertById.containsKey(v.id())) {
                var p = v.designPosition();
                if (!domain.containsPoint3d(p.x(), p.y(), p.z())) {
                    outVertById.put(v.id(), v);
                }
            }
        }

        return new RoofTopology.RoofTopologyNetwork(
                topo.roofId(), topo.hostId(), topo.roofType(),
                topo.baseY(), topo.designedPeakY(), topo.degenerateApex(),
                new ArrayList<>(outVertById.values()), outEdges, topo.faces());
    }

    private static RoofTopology.Point3d bisectDomainBoundary(
            RoofTopology.Point3d a, RoofTopology.Point3d b, boolean aInside, ResolvedPenetrationDomain domain
    ) {
        double lo = 0.0, hi = 1.0;
        for (int k = 0; k < 12; k++) {
            double mid = 0.5 * (lo + hi);
            RoofTopology.Point3d pm = lerp3(a, b, mid);
            boolean midIn = domain.containsPoint3d(pm.x(), pm.y(), pm.z());
            if (midIn == aInside) lo = mid;
            else hi = mid;
        }
        // Return the last outside point (aInside ? hi : lo).
        return lerp3(a, b, aInside ? hi : lo);
    }

    private static List<RoofTopology.Point3d> simplifyCollinear(List<RoofTopology.Point3d> pts) {
        if (pts.size() <= 2) return pts;
        List<RoofTopology.Point3d> out = new ArrayList<>();
        out.add(pts.get(0));
        for (int i = 1; i < pts.size() - 1; i++) {
            RoofTopology.Point3d prev = out.get(out.size() - 1);
            RoofTopology.Point3d cur = pts.get(i);
            RoofTopology.Point3d next = pts.get(i + 1);
            RoofTopology.Vec3d v1 = unitVec(prev, cur);
            RoofTopology.Vec3d v2 = unitVec(cur, next);
            double dot = v1.x() * v2.x() + v1.y() * v2.y() + v1.z() * v2.z();
            if (dot < 0.9999) {
                out.add(cur);
            }
        }
        out.add(pts.get(pts.size() - 1));
        return out;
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
