package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Generic inter-tier architectural attachment domains &amp; opt-in spec contract (Phase 02.4.3-D.2 Tasks 2–5).
 *
 * <p>Extracts real geometric domains from compiled structural hosts and roofs:
 * <ul>
 *   <li>{@link DomainKind#ROOF_HOST_JUNCTION}: exact interface cells where a lower roof meets a penetrating upper host.</li>
 *   <li>{@link DomainKind#TERRACE_EDGE}: perimeter deck/platform edge of a structural host mass.</li>
 *   <li>{@link DomainKind#COLUMN_GRID} / {@link DomainKind#BEAM_SPAN} / {@link DomainKind#WALL_CORNICE}: explicit
 *       opt-in inter-tier structure and detail domains.</li>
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
        COLUMN_GRID,
        BEAM_SPAN,
        WALL_CORNICE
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
            List<BlockPos> cells,
            int outwardDx,
            int outwardDz,
            int baseY
    ) {
        public DomainEdge {
            cells = cells == null ? List.of() : List.copyOf(cells);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", kind.name());
            m.put("ownerHostId", ownerHostId == null ? "" : ownerHostId);
            m.put("relatedId", relatedId == null ? "" : relatedId);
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
            int rotationSteps,
            boolean mirrorX,
            boolean strictAttachment
    ) {
        public AttachmentSpec {
            materialOverrides = materialOverrides == null ? Map.of() : Map.copyOf(materialOverrides);
            openSides = openSides == null ? List.of() : List.copyOf(openSides);
        }
    }

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "kind", "material", "spacing", "height", "vertical_offset", "outward_offset",
            "asset_id", "material_overrides", "open_sides", "rotation_steps", "mirror_x", "strict_attachment"
    );

    private InterTierArchitecturalDomain() {}

    public static List<AttachmentSpec> parse(Map<String, Object> params) {
        if (params == null || !params.containsKey(PARAM_KEY)) return List.of();
        Object raw = params.get(PARAM_KEY);
        if (raw == null) return List.of();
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
            if (!(item instanceof Map<?, ?> map)) {
                throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "]", "must be an object");
            }
            for (Object k : map.keySet()) {
                String ks = String.valueOf(k);
                if (!ALLOWED_KEYS.contains(ks)) {
                    throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "]." + ks, "unknown key");
                }
            }
            Object kindRaw = map.get("kind");
            if (!(kindRaw instanceof String ks) || ks.isBlank()) {
                throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "].kind", "must be a non-empty string");
            }
            AttachmentKind kind;
            try {
                kind = AttachmentKind.valueOf(ks.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "].kind", "unsupported kind: " + ks);
            }
            String material = stringOpt(map, "material", "minecraft:stone_bricks");
            int spacing = intOpt(map, "spacing", 3, 1, 16, PARAM_KEY + "[" + i + "].spacing");
            int height = intOpt(map, "height", 1, 1, 12, PARAM_KEY + "[" + i + "].height");
            int vOff = intOpt(map, "vertical_offset", 0, -4, 4, PARAM_KEY + "[" + i + "].vertical_offset");
            int oOff = intOpt(map, "outward_offset", 0, -2, 2, PARAM_KEY + "[" + i + "].outward_offset");
            String assetId = stringOpt(map, "asset_id", "");
            int rotSteps = intOpt(map, "rotation_steps", 0, 0, 3, PARAM_KEY + "[" + i + "].rotation_steps");
            boolean mirrorX = boolOpt(map, "mirror_x", false, PARAM_KEY + "[" + i + "].mirror_x");
            boolean strict = boolOpt(map, "strict_attachment", false, PARAM_KEY + "[" + i + "].strict_attachment");

            Map<String, String> overrides = new LinkedHashMap<>();
            if (map.containsKey("material_overrides")) {
                Object mo = map.get("material_overrides");
                if (!(mo instanceof Map<?, ?> moMap)) {
                    throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "].material_overrides", "must be an object");
                }
                for (var e : moMap.entrySet()) {
                    overrides.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
            List<String> openSides = new ArrayList<>();
            if (map.containsKey("open_sides")) {
                Object os = map.get("open_sides");
                if (!(os instanceof List<?> osList)) {
                    throw RoofGeometryContract.invalid(PARAM_KEY + "[" + i + "].open_sides", "must be a list of cardinal directions");
                }
                for (Object s : osList) {
                    openSides.add(String.valueOf(s).trim().toLowerCase(Locale.ROOT));
                }
            }
            out.add(new AttachmentSpec(kind, material, spacing, height, vOff, oOff,
                    assetId, overrides, openSides, rotSteps, mirrorX, strict));
        }
        return List.copyOf(out);
    }

    /**
     * Extracts real inter-tier geometric domains ({@link DomainKind#ROOF_HOST_JUNCTION} and
     * {@link DomainKind#TERRACE_EDGE}) from compiled structural host domains and lower-roof patches.
     */
    public static DomainGraph extract(
            Map<String, MultiTierRoofContract.ResolvedPenetrationDomain> hostDomains,
            Map<String, List<String>> penetratingByRoof,
            Map<String, List<BlockPatch>> roofPatchesById
    ) {
        List<DomainEdge> edges = new ArrayList<>();
        if (hostDomains == null || hostDomains.isEmpty()) return DomainGraph.EMPTY;

        // 1. Extract TERRACE_EDGE (4 perimeter sides of each host's top deck at maxY).
        for (var entry : hostDomains.entrySet()) {
            String hostId = entry.getKey();
            var dom = entry.getValue();
            int y = dom.maxY();
            List<BlockPos> north = new ArrayList<>();
            List<BlockPos> south = new ArrayList<>();
            List<BlockPos> west = new ArrayList<>();
            List<BlockPos> east = new ArrayList<>();
            for (int x = dom.minX(); x <= dom.maxX(); x++) {
                if (dom.containsVoxel(x, y, dom.minZ())) north.add(new BlockPos(x, y, dom.minZ()));
                if (dom.containsVoxel(x, y, dom.maxZ())) south.add(new BlockPos(x, y, dom.maxZ()));
            }
            for (int z = dom.minZ(); z <= dom.maxZ(); z++) {
                if (dom.containsVoxel(dom.minX(), y, z)) west.add(new BlockPos(dom.minX(), y, z));
                if (dom.containsVoxel(dom.maxX(), y, z)) east.add(new BlockPos(dom.maxX(), y, z));
            }
            if (!north.isEmpty()) edges.add(new DomainEdge(hostId + "#terrace_north", DomainKind.TERRACE_EDGE, hostId, "north", north, 0, -1, y));
            if (!south.isEmpty()) edges.add(new DomainEdge(hostId + "#terrace_south", DomainKind.TERRACE_EDGE, hostId, "south", south, 0, 1, y));
            if (!west.isEmpty()) edges.add(new DomainEdge(hostId + "#terrace_west", DomainKind.TERRACE_EDGE, hostId, "west", west, -1, 0, y));
            if (!east.isEmpty()) edges.add(new DomainEdge(hostId + "#terrace_east", DomainKind.TERRACE_EDGE, hostId, "east", east, 1, 0, y));
        }

        // 2. Extract ROOF_HOST_JUNCTION (cells immediately outside a penetrating upper host that sit
        //    on the surviving lower roof — exact 3D roof-to-upper-wall abutment interface!).
        if (penetratingByRoof != null && roofPatchesById != null) {
            int[][] dirs = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
            String[] dirNames = {"north", "south", "west", "east"};
            for (var penEntry : penetratingByRoof.entrySet()) {
                String roofId = penEntry.getKey();
                List<BlockPatch> rPatches = roofPatchesById.getOrDefault(roofId, List.of());
                if (rPatches.isEmpty()) continue;
                Map<Long, Integer> maxRoofYByXz = new HashMap<>();
                for (BlockPatch p : rPatches) {
                    if (p == null) continue;
                    long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
                    maxRoofYByXz.merge(xz, p.dy(), Math::max);
                }
                for (String upperHostId : penEntry.getValue()) {
                    var dom = hostDomains.get(upperHostId);
                    if (dom == null) continue;
                    for (int d = 0; d < 4; d++) {
                        int ox = dirs[d][0], oz = dirs[d][1];
                        List<BlockPos> jCells = new ArrayList<>();
                        int minY = Integer.MAX_VALUE;
                        for (int x = dom.minX() - 1; x <= dom.maxX() + 1; x++) {
                            for (int z = dom.minZ() - 1; z <= dom.maxZ() + 1; z++) {
                                if (dom.containsXz(x, z)) continue;
                                // Adjacent to host in opposite direction (-ox, -oz)
                                if (!dom.containsXz(x - ox, z - oz)) continue;
                                Integer ry = maxRoofYByXz.get(MassBooleanComposition.pack2(x, z));
                                if (ry == null) continue;
                                if (ry >= dom.minY() - 1 && ry <= dom.maxY()) {
                                    jCells.add(new BlockPos(x, ry, z));
                                    if (ry < minY) minY = ry;
                                }
                            }
                        }
                        if (!jCells.isEmpty()) {
                            jCells.sort(Comparator.comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
                            edges.add(new DomainEdge(
                                    roofId + "#" + upperHostId + "#junction_" + dirNames[d],
                                    DomainKind.ROOF_HOST_JUNCTION, upperHostId, roofId,
                                    jCells, ox, oz, minY));
                        }
                    }
                }
            }
        }
        return new DomainGraph(edges);
    }

    private static String stringOpt(Map<?, ?> map, String key, String def) {
        Object v = map.get(key);
        return (v instanceof String s && !s.isBlank()) ? s.trim() : def;
    }

    private static int intOpt(Map<?, ?> map, String key, int def, int min, int max, String path) {
        if (!map.containsKey(key) || map.get(key) == null) return def;
        Object v = map.get(key);
        if (!(v instanceof Number n)) throw RoofGeometryContract.invalid(path, "must be an integer");
        double d = n.doubleValue();
        if (!Double.isFinite(d) || Math.floor(d) != d || d < min || d > max) {
            throw RoofGeometryContract.invalid(path, "must be an integer in [" + min + ", " + max + "]");
        }
        return (int) d;
    }

    private static boolean boolOpt(Map<?, ?> map, String key, boolean def, String path) {
        if (!map.containsKey(key) || map.get(key) == null) return def;
        Object v = map.get(key);
        if (!(v instanceof Boolean b)) throw RoofGeometryContract.invalid(path, "must be a boolean");
        return b;
    }
}
