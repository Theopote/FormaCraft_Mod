package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Generic inter-tier architectural attachment domains &amp; strict per-kind spec contract
 * (Phase 02.4.3-D.2 Tasks 2–5, closed in Phase 02.4.3-E.0 Tasks 0.1, 0.2, 0.7).
 *
 * <p>Extracts real, ordered geometric domains from compiled structural hosts and roofs:
 * <ul>
 *   <li>{@link DomainKind#ROOF_HOST_JUNCTION}: exact 3D per-voxel contact polylines where a lower roof meets a penetrating upper host.</li>
 *   <li>{@link DomainKind#TERRACE_EDGE}: real open-air platform boundary runs across ALL top elevations (L-shape, courtyard outer+inner loops, CSG subtract, stepped terraces).</li>
 *   <li>{@link DomainKind#HOST_WALL_BAND}: real host perimeter wall boundary runs (distinct from terraces).</li>
 *   <li>{@link DomainKind#UNDER_EAVE}: real roof eave topology edges ({@link RoofTopology.EdgeKind#EAVE} / {@link RoofTopology.EdgeKind#CURVED_EAVE}) sampled from actual compiled roofs.</li>
 *   <li>{@link DomainKind#COLUMN_GRID} / {@link DomainKind#BEAM_SPAN}: explicit inter-tier structural frame domains.</li>
 * </ul>
 * Zero cultural keyword triggers and zero automatic insertion; all attachment specs are explicitly authored
 * via {@code params.inter_tier_attachments}.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class InterTierArchitecturalDomain {
    public static final String PARAM_KEY = "inter_tier_attachments";
    public static final int MAX_SPECS = 16;

    public enum DomainKind {
        ROOF_HOST_JUNCTION,
        TERRACE_EDGE,
        HOST_WALL_BAND,
        UNDER_EAVE,
        COLUMN_GRID,
        BEAM_SPAN
    }

    public enum AttachmentKind {
        COLONNADE,
        BEAM_RING,
        JUNCTION_MOLDING,
        TERRACE_RAILING,
        WALL_CORNICE,
        UNDER_EAVE_ARRAY
    }

    public record DomainEdge(
            String id,
            DomainKind kind,
            String ownerHostId,
            String relatedId,
            String cardinalSide,
            String loopKind,
            List<BlockPos> cells,
            int outwardDx,
            int outwardDz,
            int baseY
    ) {
        public DomainEdge(
                String id, DomainKind kind, String ownerHostId, String relatedId,
                List<BlockPos> cells, int outwardDx, int outwardDz, int baseY
        ) {
            this(id, kind, ownerHostId, relatedId, cardinalFromStep(outwardDx, outwardDz), "OUTER",
                    cells, outwardDx, outwardDz, baseY);
        }

        public DomainEdge {
            cells = cells == null ? List.of() : List.copyOf(cells);
            cardinalSide = (cardinalSide == null || cardinalSide.isBlank())
                    ? cardinalFromStep(outwardDx, outwardDz) : cardinalSide.toLowerCase(Locale.ROOT);
            loopKind = (loopKind == null || loopKind.isBlank()) ? "OUTER" : loopKind;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", kind.name());
            m.put("ownerHostId", ownerHostId == null ? "" : ownerHostId);
            m.put("relatedId", relatedId == null ? "" : relatedId);
            m.put("cardinalSide", cardinalSide);
            m.put("loopKind", loopKind);
            m.put("cellCount", cells.size());
            m.put("baseY", baseY);
            return m;
        }
    }

    public record DomainGraph(List<DomainEdge> edges) {
        public static final DomainGraph EMPTY = new DomainGraph(List.of());

        public DomainGraph {
            edges = edges == null ? List.of() : List.copyOf(edges);
        }

        public List<DomainEdge> edgesForHost(String hostId, DomainKind kind) {
            if (hostId == null || hostId.isBlank()) return List.of();
            List<DomainEdge> out = new ArrayList<>();
            for (DomainEdge e : edges) {
                if (e.kind() == kind && (hostId.equalsIgnoreCase(e.ownerHostId())
                        || hostId.equalsIgnoreCase(e.relatedId()))) {
                    out.add(e);
                }
            }
            return out;
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("edgeCount", edges.size());
            m.put("edges", edges.stream().map(DomainEdge::toMap).toList());
            return m;
        }
    }

    public record AttachmentSpec(
            AttachmentKind kind,
            String material,
            int spacing,
            int height,
            int verticalOffset,
            int outwardOffset,
            String assetId,
            Map<String, String> materialOverrides,
            List<String> openSides,
            String targetRoofId,
            List<String> targetSides,
            int rotationSteps,
            boolean mirrorX,
            boolean strictAttachment
    ) {
        public AttachmentSpec(
                AttachmentKind kind, String material, int spacing, int height, int verticalOffset, int outwardOffset,
                String assetId, Map<String, String> materialOverrides, List<String> openSides,
                int rotationSteps, boolean mirrorX, boolean strictAttachment
        ) {
            this(kind, material, spacing, height, verticalOffset, outwardOffset,
                    assetId, materialOverrides, openSides, "", List.of(), rotationSteps, mirrorX, strictAttachment);
        }

        public AttachmentSpec {
            materialOverrides = materialOverrides == null ? Map.of() : Map.copyOf(materialOverrides);
            openSides = openSides == null ? List.of() : List.copyOf(openSides);
            targetRoofId = targetRoofId == null ? "" : targetRoofId;
            targetSides = targetSides == null ? List.of() : List.copyOf(targetSides);
        }
    }

    private static final Set<String> VALID_CARDINALS = Set.of("north", "south", "east", "west");

    /** Phase 02.4.3-E.0 Task 0.7: Strict per-kind capability matrix (mirrored in Python roof_profile.py). */
    public static final Map<AttachmentKind, Set<String>> ALLOWED_KEYS_BY_KIND = Map.of(
            AttachmentKind.COLONNADE, Set.of(
                    "kind", "material", "spacing", "height", "vertical_offset", "outward_offset",
                    "open_sides", "strict_attachment"),
            AttachmentKind.BEAM_RING, Set.of(
                    "kind", "material", "height", "vertical_offset", "outward_offset",
                    "open_sides", "strict_attachment"),
            AttachmentKind.JUNCTION_MOLDING, Set.of(
                    "kind", "material", "height", "vertical_offset", "outward_offset",
                    "strict_attachment"),
            AttachmentKind.TERRACE_RAILING, Set.of(
                    "kind", "material", "height", "vertical_offset", "outward_offset",
                    "open_sides", "strict_attachment"),
            AttachmentKind.WALL_CORNICE, Set.of(
                    "kind", "material", "spacing", "vertical_offset", "outward_offset",
                    "asset_id", "material_overrides", "target_sides", "rotation_steps", "mirror_x", "strict_attachment"),
            AttachmentKind.UNDER_EAVE_ARRAY, Set.of(
                    "kind", "material", "spacing", "vertical_offset", "outward_offset",
                    "asset_id", "material_overrides", "target_roof_id", "target_sides", "rotation_steps", "mirror_x", "strict_attachment")
    );

    private InterTierArchitecturalDomain() {}

    public static List<AttachmentSpec> parse(Map<String, Object> params) {
        if (params == null || !params.containsKey(PARAM_KEY)) return List.of();
        Object raw = params.get(PARAM_KEY);
        if (raw == null) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a list of attachment objects or 'none', not null");
        }
        if (raw instanceof String s) {
            if ("none".equalsIgnoreCase(s.trim()) || s.trim().isEmpty()) return List.of();
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a list of attachment objects or 'none'");
        }
        if (!(raw instanceof List<?> list)) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "must be a list of attachment objects");
        }
        if (list.size() > MAX_SPECS) {
            throw RoofGeometryContract.invalid(PARAM_KEY, "at most " + MAX_SPECS + " specs allowed");
        }
        List<AttachmentSpec> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            String prefix = PARAM_KEY + "[" + i + "]";
            if (!(item instanceof Map<?, ?> map)) {
                throw RoofGeometryContract.invalid(prefix, "must be an object");
            }
            Object kindRaw = map.get("kind");
            if (!(kindRaw instanceof String ks) || ks.isBlank()) {
                throw RoofGeometryContract.invalid(prefix + ".kind", "must be a non-empty string");
            }
            AttachmentKind kind;
            try {
                kind = AttachmentKind.valueOf(ks.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw RoofGeometryContract.invalid(prefix + ".kind", "unsupported kind: " + ks);
            }
            Set<String> allowed = ALLOWED_KEYS_BY_KIND.get(kind);
            for (var entry : map.entrySet()) {
                String k = String.valueOf(entry.getKey());
                if (!allowed.contains(k)) {
                    throw RoofGeometryContract.invalid(prefix + "." + k,
                            "key '" + k + "' is not supported for attachment kind '" + kind.name().toLowerCase(Locale.ROOT) + "'");
                }
                if (entry.getValue() == null) {
                    throw RoofGeometryContract.invalid(prefix + "." + k, "must not be null");
                }
            }

            String material = strictStringOpt(map, "material", "minecraft:stone_bricks", prefix + ".material");
            int minSpacing = (kind == AttachmentKind.COLONNADE) ? 2 : 1;
            int spacing = intOpt(map, "spacing", kind == AttachmentKind.COLONNADE ? 3 : 3, minSpacing, 16, prefix + ".spacing");
            int maxHeight = (kind == AttachmentKind.JUNCTION_MOLDING || kind == AttachmentKind.TERRACE_RAILING) ? 4 : 12;
            int height = intOpt(map, "height", 1, 1, maxHeight, prefix + ".height");
            int vOff = intOpt(map, "vertical_offset", 0, -4, 4, prefix + ".vertical_offset");
            int oOff = intOpt(map, "outward_offset", 0, -2, 2, prefix + ".outward_offset");
            String assetId = strictStringOpt(map, "asset_id", "", prefix + ".asset_id");
            String targetRoofId = strictStringOpt(map, "target_roof_id", "", prefix + ".target_roof_id");
            int rotSteps = intOpt(map, "rotation_steps", 0, 0, 3, prefix + ".rotation_steps");
            boolean mirrorX = boolOpt(map, "mirror_x", false, prefix + ".mirror_x");
            boolean strict = boolOpt(map, "strict_attachment", false, prefix + ".strict_attachment");

            Map<String, String> overrides = new LinkedHashMap<>();
            if (map.containsKey("material_overrides")) {
                Object mo = map.get("material_overrides");
                if (!(mo instanceof Map<?, ?> moMap)) {
                    throw RoofGeometryContract.invalid(prefix + ".material_overrides", "must be an object");
                }
                for (var e : moMap.entrySet()) {
                    if (!(e.getValue() instanceof String vs) || vs.isBlank()) {
                        throw RoofGeometryContract.invalid(prefix + ".material_overrides." + e.getKey(),
                                "override value must be a non-empty string");
                    }
                    overrides.put(String.valueOf(e.getKey()), vs.trim());
                }
            }
            List<String> openSides = new ArrayList<>();
            if (map.containsKey("open_sides")) {
                Object os = map.get("open_sides");
                if (!(os instanceof List<?> osList)) {
                    throw RoofGeometryContract.invalid(prefix + ".open_sides", "must be a list of cardinal directions");
                }
                for (Object s : osList) {
                    if (!(s instanceof String str)) {
                        throw RoofGeometryContract.invalid(prefix + ".open_sides", "each entry must be a cardinal direction string");
                    }
                    String low = str.trim().toLowerCase(Locale.ROOT);
                    if (!VALID_CARDINALS.contains(low)) {
                        throw RoofGeometryContract.invalid(prefix + ".open_sides",
                                "invalid cardinal direction '" + str + "' (allowed: north, south, east, west)");
                    }
                    if (!openSides.contains(low)) openSides.add(low);
                }
            }
            List<String> targetSides = new ArrayList<>();
            if (map.containsKey("target_sides")) {
                Object ts = map.get("target_sides");
                if (!(ts instanceof List<?> tsList)) {
                    throw RoofGeometryContract.invalid(prefix + ".target_sides", "must be a list of cardinal directions");
                }
                for (Object s : tsList) {
                    if (!(s instanceof String str)) {
                        throw RoofGeometryContract.invalid(prefix + ".target_sides", "each entry must be a cardinal direction string");
                    }
                    String low = str.trim().toLowerCase(Locale.ROOT);
                    if (!VALID_CARDINALS.contains(low)) {
                        throw RoofGeometryContract.invalid(prefix + ".target_sides",
                                "invalid cardinal direction '" + str + "' (allowed: north, south, east, west)");
                    }
                    if (!targetSides.contains(low)) targetSides.add(low);
                }
            }
            out.add(new AttachmentSpec(kind, material, spacing, height, vOff, oOff,
                    assetId, overrides, openSides, targetRoofId, targetSides, rotSteps, mirrorX, strict));
        }
        return List.copyOf(out);
    }

    /** Compat 3-arg overload delegating to the full 5-arg extractor (with empty roof topologies). */
    public static DomainGraph extract(
            Map<String, MultiTierRoofContract.ResolvedPenetrationDomain> hostDomains,
            Map<String, List<String>> penetratingByRoof,
            Map<String, List<BlockPatch>> roofPatchesById
    ) {
        return extract(hostDomains, penetratingByRoof, roofPatchesById, Map.of(), Map.of());
    }

    /**
     * Phase 02.4.3-E.0 Tasks 0.1 &amp; 0.2: Extracts real, ordered architectural domains from
     * actual 3D host geometry and compiled roof topologies:
     * <ul>
     *   <li>{@link DomainKind#TERRACE_EDGE}: multi-elevation open top surfaces (outer + inner courtyard loops, L-shape concave corners, stepped CSG decks).</li>
     *   <li>{@link DomainKind#HOST_WALL_BAND}: real host perimeter contours (outer + inner loops) for wall cornices.</li>
     *   <li>{@link DomainKind#ROOF_HOST_JUNCTION}: real 3D per-voxel roof-to-penetrating-host abutment polylines.</li>
     *   <li>{@link DomainKind#UNDER_EAVE}: real roof eave topology edges ({@code EAVE}/{@code CURVED_EAVE}) hosted on each mass.</li>
     * </ul>
     */
    /** Compat 5-arg overload delegating to the full 6-arg extractor (with empty plan surfaces). */
    public static DomainGraph extract(
            Map<String, MultiTierRoofContract.ResolvedPenetrationDomain> hostDomains,
            Map<String, List<String>> penetratingByRoof,
            Map<String, List<BlockPatch>> roofPatchesById,
            Map<String, RoofTopology.RoofTopologyNetwork> roofTopologiesById,
            Map<String, String> roofHostById
    ) {
        return extract(hostDomains, penetratingByRoof, roofPatchesById, roofTopologiesById, roofHostById, Map.of());
    }

    /**
     * Phase 02.4.3-E.0 Tasks 0.1 &amp; 0.2 / Phase 02.4.3-E.1 Task 0.4: Extracts real, ordered architectural
     * domains from actual 3D host geometry, compiled roof topologies, and plan-space {@link ResolvedRoofSurface}s
     * (using local tangent + surface domain probing for UNDER_EAVE normals, never roof AABB centroids,
     * and skipping clipped/missing roof cells).
     */
    public static DomainGraph extract(
            Map<String, MultiTierRoofContract.ResolvedPenetrationDomain> hostDomains,
            Map<String, List<String>> penetratingByRoof,
            Map<String, List<BlockPatch>> roofPatchesById,
            Map<String, RoofTopology.RoofTopologyNetwork> roofTopologiesById,
            Map<String, String> roofHostById,
            Map<String, ResolvedRoofSurface> planSurfacesByRoofId
    ) {
        List<DomainEdge> edges = new ArrayList<>();
        if (hostDomains == null || hostDomains.isEmpty()) return DomainGraph.EMPTY;

        int[][] dirs = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        String[] dirNames = {"north", "south", "west", "east"};

        // 1. Extract real TERRACE_EDGE (all distinct exposed top elevations) and HOST_WALL_BAND per host.
        for (var entry : hostDomains.entrySet()) {
            String hostId = entry.getKey();
            var dom = entry.getValue();
            extractRealSurfaceBoundaries(hostId, dom, dirs, dirNames, edges);
        }

        // 2. Extract real 3D ROOF_HOST_JUNCTION (ordered connected polylines along actual roof-to-host contact).
        if (penetratingByRoof != null && roofPatchesById != null) {
            for (var penEntry : penetratingByRoof.entrySet()) {
                String roofId = penEntry.getKey();
                List<BlockPatch> rPatches = roofPatchesById.getOrDefault(roofId, List.of());
                if (rPatches.isEmpty()) continue;
                // Record exact occupied roof voxel Ys per (x, z) for true 3D contact!
                Map<Long, NavigableSet<Integer>> roofYsByXz = new HashMap<>();
                for (BlockPatch p : rPatches) {
                    if (p == null) continue;
                    roofYsByXz.computeIfAbsent(MassBooleanComposition.pack2(p.dx(), p.dz()), k -> new TreeSet<>())
                            .add(p.dy());
                }
                for (String upperHostId : penEntry.getValue()) {
                    var dom = hostDomains.get(upperHostId);
                    if (dom == null) continue;
                    for (int d = 0; d < 4; d++) {
                        int ox = dirs[d][0], oz = dirs[d][1];
                        List<BlockPos> rawContact = new ArrayList<>();
                        for (int x = dom.minX() - 1; x <= dom.maxX() + 1; x++) {
                            for (int z = dom.minZ() - 1; z <= dom.maxZ() + 1; z++) {
                                NavigableSet<Integer> rYs = roofYsByXz.get(MassBooleanComposition.pack2(x, z));
                                if (rYs == null || rYs.isEmpty()) continue;
                                // Pick highest roof voxel at (x, z) that directly abuts an occupied host voxel at (x-ox, y, z-oz) or (x-ox, y+1, z-oz)
                                Integer bestY = null;
                                for (int ry : rYs.descendingSet()) {
                                    if (dom.containsVoxel(x, ry, z)) continue;
                                    if (dom.containsVoxel(x - ox, ry, z - oz) || dom.containsVoxel(x - ox, ry + 1, z - oz)) {
                                        bestY = ry;
                                        break;
                                    }
                                }
                                if (bestY != null) {
                                    rawContact.add(new BlockPos(x, bestY, z));
                                }
                            }
                        }
                        if (rawContact.isEmpty()) continue;
                        List<List<BlockPos>> chains = traceOrderedPolylines(rawContact, true);
                        for (int ci = 0; ci < chains.size(); ci++) {
                            List<BlockPos> chain = chains.get(ci);
                            int minY = chain.stream().mapToInt(BlockPos::getY).min().orElse(dom.minY());
                            String edgeId = roofId + "#" + upperHostId + "#junction_" + dirNames[d] + (chains.size() > 1 ? "_" + ci : "");
                            edges.add(new DomainEdge(
                                    edgeId, DomainKind.ROOF_HOST_JUNCTION, upperHostId, roofId,
                                    dirNames[d], "OUTER", chain, ox, oz, minY));
                        }
                    }
                }
            }
        }

        // 3. Extract real UNDER_EAVE edges from compiled RoofTopologyNetwork (EdgeKind.EAVE),
        //    using local tangent + ResolvedRoofSurface domain probing (NEVER centroid heuristics)
        //    and strictly requiring actual compiled roof voxels (never fabricating support on clipped eaves).
        if (roofTopologiesById != null && !roofTopologiesById.isEmpty()) {
            for (var rEntry : roofTopologiesById.entrySet()) {
                String roofId = rEntry.getKey();
                RoofTopology.RoofTopologyNetwork topo = rEntry.getValue();
                if (topo == null || topo.edges().isEmpty()) continue;
                String hostId = roofHostById != null ? roofHostById.getOrDefault(roofId, "") : "";
                if (hostId == null || hostId.isBlank()) continue;
                ResolvedRoofSurface surf = planSurfacesByRoofId != null ? planSurfacesByRoofId.get(roofId) : null;

                Map<Long, Integer> minRoofYByXz = new HashMap<>();
                List<BlockPatch> rPatchList = roofPatchesById != null
                        ? roofPatchesById.getOrDefault(roofId, List.of()) : List.of();
                for (BlockPatch p : rPatchList) {
                    if (p == null) continue;
                    minRoofYByXz.merge(MassBooleanComposition.pack2(p.dx(), p.dz()), p.dy(), Math::min);
                }
                if (minRoofYByXz.isEmpty()) continue;

                // Phase 02.4.3-E.1.1 Task 8.2: True topological exterior vs interior loop classification
                // via exterior BFS flood-fill around the roof's actual XZ occupancy (independent of courtyard width!).
                int rMinX = Integer.MAX_VALUE, rMaxX = Integer.MIN_VALUE;
                int rMinZ = Integer.MAX_VALUE, rMaxZ = Integer.MIN_VALUE;
                for (BlockPatch p : rPatchList) {
                    if (p == null) continue;
                    if (p.dx() < rMinX) rMinX = p.dx();
                    if (p.dx() > rMaxX) rMaxX = p.dx();
                    if (p.dz() < rMinZ) rMinZ = p.dz();
                    if (p.dz() > rMaxZ) rMaxZ = p.dz();
                }
                Set<Long> exteriorAirXz = computeExteriorAirXz(minRoofYByXz.keySet(), rMinX, rMaxX, rMinZ, rMaxZ);

                for (RoofTopology.RoofEdge re : topo.edges()) {
                    if (re.kind() != RoofTopology.EdgeKind.EAVE && re.kind() != RoofTopology.EdgeKind.INNER_EAVE) {
                        continue;
                    }
                    var samples = RoofRidgeCurveSampler.sample(re, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0);
                    // Split into contiguous runs when the middle of an eave is clipped (actualMinY == null),
                    // never bridging across a clipped gap.
                    List<List<BlockPos>> contiguousRuns = new ArrayList<>();
                    List<BlockPos> currentRun = new ArrayList<>();
                    Set<Long> seenXz = new HashSet<>();
                    for (var s : samples) {
                        int ex = (int) Math.round(s.continuousPoint().x());
                        int ez = (int) Math.round(s.continuousPoint().z());
                        long xzKey = MassBooleanComposition.pack2(ex, ez);
                        if (!seenXz.add(xzKey)) continue;
                        // Strictly require actual compiled roof voxel at (ex, ez) —
                        // clipped/missing eaves must NEVER fabricate false under-eave support!
                        Integer actualMinY = minRoofYByXz.get(xzKey);
                        if (actualMinY == null) {
                            if (!currentRun.isEmpty()) {
                                contiguousRuns.add(currentRun);
                                currentRun = new ArrayList<>();
                            }
                            continue;
                        }
                        if (!currentRun.isEmpty()) {
                            BlockPos prev = currentRun.get(currentRun.size() - 1);
                            int dist = Math.abs(ex - prev.getX()) + Math.abs(ez - prev.getZ());
                            if (dist > 2) {
                                contiguousRuns.add(currentRun);
                                currentRun = new ArrayList<>();
                            }
                        }
                        currentRun.add(new BlockPos(ex, actualMinY, ez));
                    }
                    if (!currentRun.isEmpty()) {
                        contiguousRuns.add(currentRun);
                    }
                    if (contiguousRuns.isEmpty()) continue;

                    for (int runIdx = 0; runIdx < contiguousRuns.size(); runIdx++) {
                        List<BlockPos> eaveCells = contiguousRuns.get(runIdx);
                        BlockPos first = eaveCells.get(0);
                        BlockPos last = eaveCells.get(eaveCells.size() - 1);
                        int edx = last.getX() - first.getX();
                        int edz = last.getZ() - first.getZ();
                        int candAx, candAz, candBx, candBz;
                        if (Math.abs(edx) >= Math.abs(edz)) {
                            candAx = 0; candAz = -1;
                            candBx = 0; candBz = 1;
                        } else {
                            candAx = -1; candAz = 0;
                            candBx = 1; candBz = 0;
                        }
                        int insideA = 0, insideB = 0;
                        for (BlockPos c : eaveCells) {
                            boolean aIn = surf != null
                                    ? surf.contains(c.getX() + candAx + 0.5, c.getZ() + candAz + 0.5)
                                    : minRoofYByXz.containsKey(MassBooleanComposition.pack2(c.getX() + candAx, c.getZ() + candAz));
                            boolean bIn = surf != null
                                    ? surf.contains(c.getX() + candBx + 0.5, c.getZ() + candBz + 0.5)
                                    : minRoofYByXz.containsKey(MassBooleanComposition.pack2(c.getX() + candBx, c.getZ() + candBz));
                            if (aIn) insideA++;
                            if (bIn) insideB++;
                        }
                        int ox, oz;
                        if (insideA > insideB) {
                            ox = candBx; oz = candBz;
                        } else {
                            ox = candAx; oz = candAz;
                        }
                        String loopKind;
                        if (re.kind() == RoofTopology.EdgeKind.INNER_EAVE) {
                            loopKind = "INNER";
                        } else {
                            BlockPos mid = eaveCells.get(eaveCells.size() / 2);
                            long outwardNeighbor = MassBooleanComposition.pack2(mid.getX() + ox, mid.getZ() + oz);
                            loopKind = exteriorAirXz.contains(outwardNeighbor) ? "OUTER" : "INNER";
                        }
                        int baseY = eaveCells.stream().mapToInt(BlockPos::getY).min().orElse(first.getY());
                        String edgeSuffix = contiguousRuns.size() == 1 ? re.id() : (re.id() + "_s" + runIdx);
                        edges.add(new DomainEdge(
                                roofId + "#under_eave#" + edgeSuffix,
                                DomainKind.UNDER_EAVE,
                                hostId,
                                roofId,
                                cardinalFromStep(ox, oz),
                                loopKind,
                                eaveCells,
                                ox, oz, baseY));
                    }
                }
            }
        }

        return new DomainGraph(edges);
    }

    /**
     * Flood-fills the exterior air cells around a 2D XZ footprint bounding box (1-cell margin).
     * Any non-roof cell NOT in the returned set is topologically enclosed (an INNER courtyard loop),
     * regardless of courtyard width.
     */
    private static Set<Long> computeExteriorAirXz(Set<Long> occupiedXz, int minX, int maxX, int minZ, int maxZ) {
        if (occupiedXz == null || occupiedXz.isEmpty() || minX > maxX || minZ > maxZ) return Set.of();
        int bx0 = minX - 1, bx1 = maxX + 1, bz0 = minZ - 1, bz1 = maxZ + 1;
        Set<Long> visited = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        long start = MassBooleanComposition.pack2(bx0, bz0);
        visited.add(start);
        q.add(new int[]{bx0, bz0});
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            int cx = cur[0], cz = cur[1];
            for (int[] d : dirs) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < bx0 || nx > bx1 || nz < bz0 || nz > bz1) continue;
                long nk = MassBooleanComposition.pack2(nx, nz);
                if (occupiedXz.contains(nk) || !visited.add(nk)) continue;
                q.add(new int[]{nx, nz});
            }
        }
        return visited;
    }

    /**
     * Extracts real multi-elevation {@link DomainKind#TERRACE_EDGE} and {@link DomainKind#HOST_WALL_BAND}
     * boundary runs from {@link MultiTierRoofContract.ResolvedPenetrationDomain} (supporting L-shapes,
     * courtyards with inner loops, CSG subtract cavities, and multi-elevation stepped platforms).
     */
    private static void extractRealSurfaceBoundaries(
            String hostId,
            MultiTierRoofContract.ResolvedPenetrationDomain dom,
            int[][] dirs,
            String[] dirNames,
            List<DomainEdge> out
    ) {
        // 1. Find all exposed top-surface cells grouped by elevation Y:
        //    a voxel (x, y, z) is an exposed top surface iff dom.containsVoxel(x, y, z) && !dom.containsVoxel(x, y + 1, z).
        TreeMap<Integer, Set<Long>> topCellsByY = new TreeMap<>();
        for (int x = dom.minX(); x <= dom.maxX(); x++) {
            for (int z = dom.minZ(); z <= dom.maxZ(); z++) {
                for (int y = dom.minY(); y <= dom.maxY(); y++) {
                    if (dom.containsVoxel(x, y, z) && !dom.containsVoxel(x, y + 1, z)) {
                        topCellsByY.computeIfAbsent(y, k -> new HashSet<>())
                                .add(MassBooleanComposition.pack2(x, z));
                    }
                }
            }
        }

        // 2. For each top elevation Y, flood-fill exterior air in [minX-1..maxX+1] x [minZ-1..maxZ+1]
        //    to distinguish OUTER boundary vs INNER courtyard boundary!
        for (var yEntry : topCellsByY.entrySet()) {
            int y = yEntry.getKey();
            Set<Long> solidAtY = yEntry.getValue();
            if (solidAtY.isEmpty()) continue;

            // Include cells that continue above y (solid columns at y that have y+1 occupied) when
            // determining whether a neighbor is open air vs solid step wall.
            Set<Long> occupiedAtY = new HashSet<>(solidAtY);
            for (int x = dom.minX(); x <= dom.maxX(); x++) {
                for (int z = dom.minZ(); z <= dom.maxZ(); z++) {
                    if (dom.containsVoxel(x, y, z)) {
                        occupiedAtY.add(MassBooleanComposition.pack2(x, z));
                    }
                }
            }

            Set<Long> exteriorAir = floodFillExteriorAir(occupiedAtY, dom.minX() - 1, dom.maxX() + 1, dom.minZ() - 1, dom.maxZ() + 1);

            for (int d = 0; d < 4; d++) {
                int ox = dirs[d][0], oz = dirs[d][1];
                List<BlockPos> outerBoundary = new ArrayList<>();
                List<BlockPos> innerBoundary = new ArrayList<>();
                for (long pk : solidAtY) {
                    int x = MassBooleanComposition.unpackX(pk);
                    int z = MassBooleanComposition.unpackZ(pk);
                    long nb = MassBooleanComposition.pack2(x + ox, z + oz);
                    if (occupiedAtY.contains(nb)) continue;
                    BlockPos pos = new BlockPos(x, y, z);
                    if (exteriorAir.contains(nb)) {
                        outerBoundary.add(pos);
                    } else {
                        innerBoundary.add(pos);
                    }
                }
                emitOrderedRuns(hostId, DomainKind.TERRACE_EDGE, dirNames[d], "OUTER", y, ox, oz, outerBoundary, out);
                emitOrderedRuns(hostId, DomainKind.TERRACE_EDGE, dirNames[d], "INNER", y, ox, oz, innerBoundary, out);
            }
        }

        // 3. Extract HOST_WALL_BAND at the host's upper wall band (y = dom.maxY(), using occupiedAtMaxY).
        int wallY = dom.maxY();
        Set<Long> wallSolid = new HashSet<>();
        for (int x = dom.minX(); x <= dom.maxX(); x++) {
            for (int z = dom.minZ(); z <= dom.maxZ(); z++) {
                if (dom.containsVoxel(x, wallY, z)) {
                    wallSolid.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        if (!wallSolid.isEmpty()) {
            Set<Long> exteriorAir = floodFillExteriorAir(wallSolid, dom.minX() - 1, dom.maxX() + 1, dom.minZ() - 1, dom.maxZ() + 1);
            for (int d = 0; d < 4; d++) {
                int ox = dirs[d][0], oz = dirs[d][1];
                List<BlockPos> outerWall = new ArrayList<>();
                List<BlockPos> innerWall = new ArrayList<>();
                for (long pk : wallSolid) {
                    int x = MassBooleanComposition.unpackX(pk);
                    int z = MassBooleanComposition.unpackZ(pk);
                    long nb = MassBooleanComposition.pack2(x + ox, z + oz);
                    if (wallSolid.contains(nb)) continue;
                    BlockPos pos = new BlockPos(x, wallY, z);
                    if (exteriorAir.contains(nb)) {
                        outerWall.add(pos);
                    } else {
                        innerWall.add(pos);
                    }
                }
                emitOrderedRuns(hostId, DomainKind.HOST_WALL_BAND, dirNames[d], "OUTER", wallY, ox, oz, outerWall, out);
                emitOrderedRuns(hostId, DomainKind.HOST_WALL_BAND, dirNames[d], "INNER", wallY, ox, oz, innerWall, out);
            }
        }
    }

    private static void emitOrderedRuns(
            String hostId,
            DomainKind kind,
            String dirName,
            String loopKind,
            int y,
            int ox,
            int oz,
            List<BlockPos> cells,
            List<DomainEdge> out
    ) {
        if (cells.isEmpty()) return;
        List<List<BlockPos>> runs = traceOrderedPolylines(cells, false);
        String tag = kind == DomainKind.TERRACE_EDGE ? "terrace" : "wall";
        String loopSuffix = "INNER".equals(loopKind) ? "_inner" : "";
        for (int i = 0; i < runs.size(); i++) {
            String id = hostId + "#" + tag + "_" + dirName + loopSuffix + "_y" + y + (runs.size() > 1 ? "_" + i : "");
            out.add(new DomainEdge(id, kind, hostId, dirName, dirName, loopKind, runs.get(i), ox, oz, y));
        }
    }

    private static Set<Long> floodFillExteriorAir(Set<Long> solid, int minX, int maxX, int minZ, int maxZ) {
        Set<Long> visited = new HashSet<>();
        ArrayDeque<Long> q = new ArrayDeque<>();
        long start = MassBooleanComposition.pack2(minX, minZ);
        visited.add(start);
        q.add(start);
        int[][] nbs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty()) {
            long cur = q.poll();
            int cx = MassBooleanComposition.unpackX(cur);
            int cz = MassBooleanComposition.unpackZ(cur);
            for (int[] d : nbs) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                long nk = MassBooleanComposition.pack2(nx, nz);
                if (visited.contains(nk) || solid.contains(nk)) continue;
                visited.add(nk);
                q.add(nk);
            }
        }
        return visited;
    }

    /**
     * Traces a set of boundary cells into ordered connected polylines (never mixing disconnected
     * segments into a single edge). Adjacent cells satisfy {@code |dx| + |dz| == 1} (and optional
     * {@code |dy| <= 2} for 3D junctions).
     */
    static List<List<BlockPos>> traceOrderedPolylines(List<BlockPos> rawCells, boolean allowDiagonalAndY) {
        if (rawCells == null || rawCells.isEmpty()) return List.of();
        Map<Long, BlockPos> byXz = new LinkedHashMap<>();
        for (BlockPos p : rawCells) {
            byXz.putIfAbsent(MassBooleanComposition.pack2(p.getX(), p.getZ()), p);
        }
        List<BlockPos> unique = new ArrayList<>(byXz.values());
        unique.sort(Comparator.comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getY));

        // Build adjacency
        Map<Long, List<Long>> adj = new HashMap<>();
        for (BlockPos p : unique) {
            adj.put(MassBooleanComposition.pack2(p.getX(), p.getZ()), new ArrayList<>());
        }
        int[][] step4 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[][] step8 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        int[][] steps = allowDiagonalAndY ? step8 : step4;
        for (BlockPos p : unique) {
            long pk = MassBooleanComposition.pack2(p.getX(), p.getZ());
            for (int[] s : steps) {
                long nk = MassBooleanComposition.pack2(p.getX() + s[0], p.getZ() + s[1]);
                BlockPos np = byXz.get(nk);
                if (np == null) continue;
                if (!allowDiagonalAndY && np.getY() != p.getY()) continue;
                if (allowDiagonalAndY && Math.abs(np.getY() - p.getY()) > 2) continue;
                adj.get(pk).add(nk);
            }
        }

        Set<Long> visited = new HashSet<>();
        List<List<BlockPos>> chains = new ArrayList<>();
        // Prefer starting from degree-1 endpoints so open chains trace end-to-end
        List<BlockPos> starts = new ArrayList<>(unique);
        starts.sort(Comparator.comparingInt((BlockPos p) -> adj.get(MassBooleanComposition.pack2(p.getX(), p.getZ())).size())
                .thenComparingInt(BlockPos::getX)
                .thenComparingInt(BlockPos::getZ));

        for (BlockPos start : starts) {
            long sk = MassBooleanComposition.pack2(start.getX(), start.getZ());
            if (!visited.add(sk)) continue;
            List<BlockPos> chain = new ArrayList<>();
            chain.add(start);
            long cur = sk;
            while (true) {
                long next = Long.MIN_VALUE;
                for (long nb : adj.get(cur)) {
                    if (!visited.contains(nb)) {
                        next = nb;
                        break;
                    }
                }
                if (next == Long.MIN_VALUE) break;
                visited.add(next);
                chain.add(byXz.get(next));
                cur = next;
            }
            chains.add(List.copyOf(chain));
        }
        return chains;
    }

    private static String cardinalFromStep(int dx, int dz) {
        if (dx > 0) return "east";
        if (dx < 0) return "west";
        if (dz > 0) return "south";
        return "north";
    }

    private static String strictStringOpt(Map<?, ?> map, String key, String fallback, String path) {
        if (!map.containsKey(key)) return fallback;
        Object v = map.get(key);
        if (!(v instanceof String s) || s.isBlank()) {
            throw RoofGeometryContract.invalid(path, "must be a non-empty string");
        }
        return s.trim();
    }

    private static int intOpt(Map<?, ?> map, String key, int def, int min, int max, String path) {
        if (!map.containsKey(key)) return def;
        Object v = map.get(key);
        if (!(v instanceof Number n)) {
            throw RoofGeometryContract.invalid(path, "must be an integer");
        }
        double d = n.doubleValue();
        if (Math.floor(d) != d) {
            throw RoofGeometryContract.invalid(path, "must be an integer");
        }
        int iv = n.intValue();
        if (iv < min || iv > max) {
            throw RoofGeometryContract.invalid(path, "must be in [" + min + ", " + max + "]");
        }
        return iv;
    }

    private static boolean boolOpt(Map<?, ?> map, String key, boolean def, String path) {
        if (!map.containsKey(key)) return def;
        Object v = map.get(key);
        if (!(v instanceof Boolean b)) {
            throw RoofGeometryContract.invalid(path, "must be a boolean");
        }
        return b;
    }
}
