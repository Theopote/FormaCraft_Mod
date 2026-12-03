package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Roof host / opening ownership helpers (Phase 02.4.1 Final Gate Task C).
 * Single authority for OPEN_TO_SKY omit pack2 — {@link RoofGeometryContract} does not re-copy holes.
 */
public final class RoofHostBinding {
    private RoofHostBinding() {}

    /** Roof-local/emit-local protection: finite volume plus an upward-only sky channel. */
    public record Protection(java.util.Map<Long, Integer> skyStarts, Set<Long> volume) {
        public Protection {
            skyStarts = java.util.Map.copyOf(skyStarts);
            volume = Set.copyOf(volume);
        }
        public static Protection empty() { return new Protection(java.util.Map.of(), Set.of()); }
        public boolean denies(int x, int y, int z) {
            Integer start = skyStarts.get(MassBooleanComposition.pack2(x, z));
            return (start != null && y >= start)
                    || (MassBooleanComposition.inPackRange3(x,y,z)
                    && volume.contains(MassBooleanComposition.pack3(x,y,z)));
        }
        public Set<Long> atElevation(int y) {
            Set<Long> out = new LinkedHashSet<>(skyAtElevation(y));
            for (long key : volume) if (MassBooleanComposition.unpack3Y(key) == y)
                out.add(MassBooleanComposition.pack2(MassBooleanComposition.unpack3X(key),
                        MassBooleanComposition.unpack3Z(key)));
            return Set.copyOf(out);
        }
        public Set<Long> skyAtElevation(int y) {
            Set<Long> out = new LinkedHashSet<>();
            skyStarts.forEach((xz, start) -> { if (y >= start) out.add(xz); });
            return Set.copyOf(out);
        }
        public Protection translated(int dx, int dy, int dz) {
            java.util.Map<Long,Integer> sky = new java.util.LinkedHashMap<>();
            skyStarts.forEach((xz,y) -> {
                int x = coordinate((long)MassBooleanComposition.unpackX(xz)+dx);
                int z = coordinate((long)MassBooleanComposition.unpackZ(xz)+dz);
                sky.put(MassBooleanComposition.pack2(x,z),coordinate((long)y+dy));
            });
            Set<Long> cells = new LinkedHashSet<>();
            for (long key : volume) cells.add(MassBooleanComposition.pack3(
                    coordinate((long)MassBooleanComposition.unpack3X(key)+dx),coordinate((long)MassBooleanComposition.unpack3Y(key)+dy),
                    coordinate((long)MassBooleanComposition.unpack3Z(key)+dz)));
            return new Protection(sky,cells);
        }
    }

    private static int coordinate(long value) {
        if (value < -(1 << 20) || value >= (1 << 20))
            throw new IllegalArgumentException("E_ROOF_PROTECTION_COORDINATE: protection transform outside pack range");
        return (int)value;
    }

    /** Source coordinates are plan-space; result is relative to origin, without downward projection. */
    public static Protection protection(Component roof, ProtectedVoidIndex.Snapshot voids, Vec3i origin) {
        return protection(roof,voids,origin,hostIdOf(roof));
    }
    private static Protection protection(Component roof, ProtectedVoidIndex.Snapshot voids, Vec3i origin, String host) {
        if (voids == null || voids.isEmpty()) return Protection.empty();
        Vec3i o = origin == null ? new Vec3i(0,0,0) : origin;
        java.util.Map<Long,Integer> sky = new java.util.LinkedHashMap<>();
        Set<Long> volume = new LinkedHashSet<>();
        String writer = roof == null || roof.params() == null ? "" : String.valueOf(roof.params().getOrDefault("component_id",""));
        for (var s : voids.spaces().values()) {
            if (!s.hostId().isEmpty() && !host.isEmpty() && !s.hostId().equalsIgnoreCase(host)) continue;
            Set<Long> cells = s.planCells().isEmpty() ? spaceCellsFromIndex(s.id(),voids) : s.planCells();
            boolean finite = s.evaluate(writer,host,ProtectedVoidIndex.SemanticRole.GENERIC,
                    ProtectedVoidIndex.WriteOp.PLACE).denied();
            // Roof blocks use actual GENERIC semantics in PatchSemanticIndex; respect
            // explicit component/role exceptions for the sky channel as well.
            boolean open = finite && requiresOpenSky(skyPolicy(roof,s));
            for (long key : cells) {
                int x=coordinate((long)MassBooleanComposition.unpack3X(key)-o.x());
                int y=coordinate((long)MassBooleanComposition.unpack3Y(key)-o.y());
                int z=coordinate((long)MassBooleanComposition.unpack3Z(key)-o.z());
                if (!MassBooleanComposition.inPackRange3(x,y,z))
                    throw new IllegalArgumentException("E_ROOF_PROTECTION_COORDINATE: protection transform outside pack range");
                if (finite) volume.add(MassBooleanComposition.pack3(x,y,z));
                if (open) sky.merge(MassBooleanComposition.pack2(x,z),y,Math::min);
            }
        }
        return new Protection(sky,volume);
    }

    public enum SkyPolicy {
        /** Atrium/courtyard must remain open to sky — roof must omit XZ projection. */
        OPEN_TO_SKY,
        /** Covered atrium — floors voided, roof may span. */
        COVERED_ATRIUM,
        SKYLIGHT,
        STAIR_EXIT,
        COURTYARD,
        TERRACE,
        /** Unspecified — treat as geometric opening mask only when space kind demands. */
        UNSPECIFIED
    }

    public static String hostIdOf(Component roof) {
        if (roof == null || roof.params() == null) return "";
        Object h = roof.params().get("host_id");
        if (h == null) h = roof.params().get("hostId");
        return h == null ? "" : String.valueOf(h).trim();
    }

    /**
     * Exact enum / literal parse — no substring heuristics.
     * Kind=ATRIUM + PROTECT alone does <strong>not</strong> imply OPEN_TO_SKY.
     */
    public static SkyPolicy skyPolicy(Component roof, ProtectedVoidIndex.Space space) {
        SkyPolicy fromRoof = parseSkyPolicyParam(roof);
        // Space-local structured policy wins over a generic roof COVERED_ATRIUM for that space.
        if (space != null) {
            // Prefer structured skyPolicy field; provenance token is legacy fallback only.
            SkyPolicy fromSpace = parseSkyPolicyRaw(space.skyPolicy());
            if (fromSpace == SkyPolicy.UNSPECIFIED) {
                fromSpace = parseSkyPolicyRaw(extractProvenanceToken(space.provenance(), "sky_policy"));
            }
            if (fromSpace == SkyPolicy.UNSPECIFIED) {
                fromSpace = parseAtriumCoverRaw(extractProvenanceToken(space.provenance(), "atrium_cover"));
            }
            if (fromSpace != SkyPolicy.UNSPECIFIED) return fromSpace;
            if (space.kind() == ProtectedVoidIndex.Kind.COURTYARD) return SkyPolicy.COURTYARD;
            // Stairwells are circulation voids — not automatic roof exits.
            if (space.kind() == ProtectedVoidIndex.Kind.STAIRWELL) return SkyPolicy.UNSPECIFIED;
            if (space.kind() == ProtectedVoidIndex.Kind.ATRIUM
                    || space.kind() == ProtectedVoidIndex.Kind.DOUBLE_HEIGHT) {
                if (fromRoof == SkyPolicy.COVERED_ATRIUM) return SkyPolicy.COVERED_ATRIUM;
                if (fromRoof == SkyPolicy.OPEN_TO_SKY) return SkyPolicy.OPEN_TO_SKY;
                return SkyPolicy.COVERED_ATRIUM;
            }
        }
        if (fromRoof != SkyPolicy.UNSPECIFIED) return fromRoof;
        return SkyPolicy.UNSPECIFIED;
    }

    private static String extractProvenanceToken(String provenance, String key) {
        if (provenance == null || provenance.isBlank() || key == null) return null;
        String needle = key + "=";
        int i = provenance.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
        if (i < 0) return null;
        int start = i + needle.length();
        int end = start;
        while (end < provenance.length()) {
            char c = provenance.charAt(end);
            if (c == ';' || c == ',' || Character.isWhitespace(c)) break;
            end++;
        }
        return provenance.substring(start, end).trim();
    }

    private static SkyPolicy parseSkyPolicyParam(Component roof) {
        if (roof == null || roof.params() == null) return SkyPolicy.UNSPECIFIED;
        SkyPolicy a = parseSkyPolicyRaw(roof.params().get("sky_policy"));
        if (a != SkyPolicy.UNSPECIFIED) return a;
        return parseAtriumCoverRaw(roof.params().get("atrium_cover"));
    }

    private static SkyPolicy parseSkyPolicyRaw(Object raw) {
        if (raw == null) return SkyPolicy.UNSPECIFIED;
        String s = String.valueOf(raw).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (s.isEmpty()) return SkyPolicy.UNSPECIFIED;
        try {
            return SkyPolicy.valueOf(s);
        } catch (IllegalArgumentException ignored) {
            return switch (s) {
                case "OPEN", "OPEN_SKY", "SKY" -> SkyPolicy.OPEN_TO_SKY;
                case "COVERED", "COVER", "ROOFED" -> SkyPolicy.COVERED_ATRIUM;
                case "FALSE" -> SkyPolicy.OPEN_TO_SKY;
                case "TRUE" -> SkyPolicy.COVERED_ATRIUM;
                default -> SkyPolicy.UNSPECIFIED;
            };
        }
    }

    private static SkyPolicy parseAtriumCoverRaw(Object raw) {
        if (raw == null) return SkyPolicy.UNSPECIFIED;
        String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return SkyPolicy.UNSPECIFIED;
        if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return SkyPolicy.OPEN_TO_SKY;
        if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return SkyPolicy.COVERED_ATRIUM;
        return parseSkyPolicyRaw(raw);
    }

    public static boolean requiresOpenSky(SkyPolicy policy) {
        return policy == SkyPolicy.OPEN_TO_SKY
                || policy == SkyPolicy.COURTYARD
                || policy == SkyPolicy.SKYLIGHT;
        // STAIR_EXIT intentionally excluded — stairwells are not automatic roof openings.
    }

    public static Set<Long> omitRoofCells(
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids
    ) {
        return omitRoofCells(null, region, voids, null, null);
    }

    public static Set<Long> omitRoofCells(
            Component roof,
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids
    ) {
        return omitRoofCells(roof, region, voids, null, null);
    }

    /**
     * @param planOrigin plan-space origin of host-local (0,0,0) = slot + hostMinCorner
     * @param domain     optional host CSG — used to drop setback holes still occupied above
     * @return host-local pack2 cells that roof PLACE must omit
     */
    public static Set<Long> omitRoofCells(
            Component roof,
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids,
            Vec3i planOrigin,
            MassBooleanComposition.CsgResult domain
    ) {
        if (region == null) return Set.of();
        LinkedHashSet<Long> omit = new LinkedHashSet<>();
        SkyPolicy roofPolicy = skyPolicy(roof, null);

        // Geometric inner holes: only true sky openings — not setback rings occupied above.
        // D.2 Task3/5: omit hard OPEN_TO_SKY core only. Rim cells adjacent to cover are the
        // eave belt — RoofGenerator overhang must keep them (CD03). Tiny yards with no core
        // keep full omit so the void stays open / auto-cap can deny.
        LinkedHashSet<Long> trueHoles = new LinkedHashSet<>();
        if (roofPolicy != SkyPolicy.COVERED_ATRIUM) {
            for (long hole : region.innerHoles()) {
                if (isTrueSkyHole(hole, region.elevationY(), domain)) {
                    trueHoles.add(hole);
                }
            }
        }
        LinkedHashSet<Long> hardSky = new LinkedHashSet<>(skyCoreOnly(trueHoles, region.cells()));
        // Region geometry is host-local. The host audit aggregates plan-space
        // bands and cannot supply omit cells for this particular roof binding.
        omit.addAll(hardSky);
        if (voids == null || voids.isEmpty()) return omit;

        Vec3i origin = planOrigin == null ? new Vec3i(0, 0, 0) : planOrigin;
        for (long xz : protection(roof,voids,origin,region.hostId()).skyAtElevation(region.elevationY())) {
            if (region.cells().contains(xz) || region.innerHoles().contains(xz)) omit.add(xz);
        }
        return omit;
    }

    /**
     * Keep eave-belt rim (4-adjacent to cover) out of omit when a non-adjacent core exists.
     */
    static Set<Long> skyCoreOnly(Set<Long> trueHoles, Set<Long> cover) {
        if (trueHoles == null || trueHoles.isEmpty()) return Set.of();
        Set<Long> coverCells = cover == null ? Set.of() : cover;
        LinkedHashSet<Long> rim = new LinkedHashSet<>();
        LinkedHashSet<Long> core = new LinkedHashSet<>();
        for (long hole : trueHoles) {
            int x = MassBooleanComposition.unpackX(hole);
            int z = MassBooleanComposition.unpackZ(hole);
            if (adjacentToCover(coverCells, x, z)) rim.add(hole);
            else core.add(hole);
        }
        if (core.isEmpty()) {
            return Set.copyOf(trueHoles); // narrow yard — keep fully open
        }
        return core;
    }

    private static boolean adjacentToCover(Set<Long> cover, int x, int z) {
        if (cover == null || cover.isEmpty()) return false;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int nx = x + d[0];
            int nz = z + d[1];
            if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
            if (cover.contains(MassBooleanComposition.pack2(nx, nz))) return true;
        }
        return false;
    }

    /**
     * Setback ring holes have solid domain above; courtyard / open atria do not.
     */
    static boolean isTrueSkyHole(long pack2, int elevationY, MassBooleanComposition.CsgResult domain) {
        if (domain == null || domain.isEmpty()) {
            // Without domain, do not treat geometric holes as mandatory sky omit
            // (avoids sealing-forbidden false positives on stepped masses).
            return false;
        }
        int x = MassBooleanComposition.unpackX(pack2);
        int z = MassBooleanComposition.unpackZ(pack2);
        var bounds = domain.bounds();
        if (bounds == null) return false;
        for (int y = elevationY + 1; y <= bounds.maxY(); y++) {
            Set<Long> slice = domain.footprintAt(y);
            if (slice != null && slice.contains(pack2)) {
                return false; // higher mass occupies — setback, not sky
            }
        }
        return true;
    }

    private static Set<Long> spaceCellsFromIndex(String spaceId, ProtectedVoidIndex.Snapshot voids) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        if (spaceId == null || voids.cellToSpaceIds() == null) return out;
        for (var e : voids.cellToSpaceIds().entrySet()) {
            if (e.getValue() != null && e.getValue().contains(spaceId)) out.add(e.getKey());
        }
        return out;
    }

    public static boolean omitRoofPlace(Component roof, int x, int y, int z, Set<Long> omitPack2) {
        if (omitPack2 == null || omitPack2.isEmpty()) return false;
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        return omitPack2.contains(MassBooleanComposition.pack2(x, z));
    }

    public static Optional<CapabilityGap> foreignHostGap(Component roof, String expectedHost) {
        String host = hostIdOf(roof);
        if (expectedHost == null || expectedHost.isBlank()) return Optional.empty();
        if (host.isEmpty() || host.equalsIgnoreCase(expectedHost)) return Optional.empty();
        return Optional.of(new CapabilityGap(
                "E_ROOF_HOST_MISMATCH",
                "roof host_id=" + host + " does not match region host=" + expectedHost,
                "components[].params.host_id",
                List.of("Bind ROOF to the mass that owns the top region")
        ));
    }
}
