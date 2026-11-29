package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Exposed top-surface extraction from a frozen CSG / footprint domain (Phase 02.4.1).
 * <p>
 * {@code TopCells(y) = DomainSlice(y) \\ DomainSlice(y+1)}. Surfaces are geometric facts —
 * design use (main roof vs terrace) is assigned separately via {@link DesignUse}.
 * <p>
 * <b>Encoding contract:</b> {@link Region#cells()}, {@link Region#outerBoundary()}, and
 * {@link Region#innerHoles()} are {@link MassBooleanComposition#pack2(int, int)} XZ keys.
 * {@link Region#elevationY()} is the host top solid layer Y. Convert to plan-space pack3
 * only at ProtectedVoid / PLACE / ownership boundaries via {@link #toPlanKey(long, int)}.
 */
public final class RoofExposedSurface {
    private RoofExposedSurface() {}

    public enum DesignUse {
        /** Unclassified exposed top — roof systems must not assume. */
        UNASSIGNED,
        MAIN_ROOF,
        WING_ROOF,
        ANNEX_ROOF,
        TERRACE,
        PODIUM_PLATFORM,
        OPEN_TO_SKY
    }

    /**
     * @param cells pack2 XZ cells on this elevation (not pack3)
     * @param elevationY host top solid layer Y; {@link Region#attachBaseY()} equals this value
     */
    public record Region(
            String hostId,
            int elevationY,
            Set<Long> cells,
            Set<Long> outerBoundary,
            Set<Long> innerHoles,
            DesignUse designUse,
            Set<String> protectedOpeningSpaceIds,
            String regionId
    ) {
        public Region {
            hostId = hostId == null ? "" : hostId.trim();
            cells = cells == null ? Set.of() : Set.copyOf(cells);
            outerBoundary = outerBoundary == null ? Set.of() : Set.copyOf(outerBoundary);
            innerHoles = innerHoles == null ? Set.of() : Set.copyOf(innerHoles);
            designUse = designUse == null ? DesignUse.UNASSIGNED : designUse;
            protectedOpeningSpaceIds = protectedOpeningSpaceIds == null
                    ? Set.of() : Set.copyOf(protectedOpeningSpaceIds);
            regionId = regionId == null ? "" : regionId.trim();
        }

        /** Compat constructor without stable id (id filled by extract). */
        public Region(
                String hostId,
                int elevationY,
                Set<Long> cells,
                Set<Long> outerBoundary,
                Set<Long> innerHoles,
                DesignUse designUse,
                Set<String> protectedOpeningSpaceIds
        ) {
            this(hostId, elevationY, cells, outerBoundary, innerHoles, designUse,
                    protectedOpeningSpaceIds, "");
        }

        public int cellCount() {
            return cells.size();
        }

        /**
         * Roof seating Y — same as host top solid layer ({@link #elevationY}), matching
         * {@code FlatRoofCoverageValidator} enclosed-shell attachment (maxY-1).
         */
        public int attachBaseY() {
            return elevationY;
        }
    }

    public record Extraction(
            String hostId,
            List<Region> regions,
            BuildingGeometryContext.DomainStatus domainStatus,
            String errorCode
    ) {
        public Extraction {
            hostId = hostId == null ? "" : hostId.trim();
            regions = regions == null ? List.of() : List.copyOf(regions);
            domainStatus = domainStatus == null ? BuildingGeometryContext.DomainStatus.NONE : domainStatus;
            errorCode = errorCode == null ? "" : errorCode;
        }

        public boolean ok() {
            return domainStatus == BuildingGeometryContext.DomainStatus.VALID_DOMAIN
                    || domainStatus == BuildingGeometryContext.DomainStatus.VALID_EMPTY;
        }
    }

    /** Lift pack2 XZ + elevationY to plan-space pack3. */
    public static long toPlanKey(long pack2, int elevationY) {
        return MassBooleanComposition.pack3(
                MassBooleanComposition.unpackX(pack2),
                elevationY,
                MassBooleanComposition.unpackZ(pack2));
    }

    /** Drop Y from plan-space pack3 to pack2 XZ. */
    public static long xzOf(long planKey) {
        return MassBooleanComposition.pack2(
                MassBooleanComposition.unpack3X(planKey),
                MassBooleanComposition.unpack3Z(planKey));
    }

    /**
     * Stable region identity: host + elevation + AABB/count + same-Y ordinal.
     */
    public static String stableRegionId(String hostId, int elevationY, Set<Long> cells, int sameYOrdinal) {
        String host = hostId == null ? "" : hostId.trim();
        if (cells == null || cells.isEmpty()) {
            return host + "#y" + elevationY + "#empty#" + sameYOrdinal;
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        return host + "#y" + elevationY + "#" + minX + "," + minZ + "-" + maxX + "," + maxZ
                + "n" + cells.size() + "#" + sameYOrdinal;
    }

    /**
     * Extract exposed tops from a cached {@link BuildingGeometryContext} entry.
     * Fail-closed when domain is UNSUPPORTED/INVALID.
     */
    public static Extraction extract(String hostId) {
        BuildingGeometryContext.Entry entry = BuildingGeometryContext.get(hostId);
        if (entry == null) {
            return new Extraction(hostId, List.of(), BuildingGeometryContext.DomainStatus.NONE,
                    "E_ROOF_HOST_MISSING");
        }
        if (entry.isFailedCsg()) {
            return new Extraction(hostId, List.of(), entry.status(),
                    entry.errorCode().isEmpty() ? "E_ROOF_DOMAIN_FAILED" : entry.errorCode());
        }
        MassBooleanComposition.CsgResult domain = entry.domain();
        if (domain == null || domain.isEmpty()) {
            return new Extraction(hostId, List.of(), entry.status(), "");
        }
        return extract(hostId, domain, ProtectedVoidIndex.Snapshot.empty());
    }

    public static Extraction extract(
            String hostId,
            MassBooleanComposition.CsgResult domain,
            ProtectedVoidIndex.Snapshot voidSnapshot
    ) {
        if (domain == null || domain.isEmpty()) {
            return new Extraction(hostId, List.of(), BuildingGeometryContext.DomainStatus.VALID_EMPTY, "");
        }
        var bounds = domain.bounds();
        if (bounds == null) {
            return new Extraction(hostId, List.of(), BuildingGeometryContext.DomainStatus.INVALID,
                    "E_ROOF_DOMAIN_BOUNDS");
        }
        int minY = bounds.minY();
        int maxY = bounds.maxY();
        int yHi = Math.max(minY + 1, maxY);
        List<Region> regions = new ArrayList<>();
        java.util.HashMap<Integer, Integer> sameYOrdinal = new java.util.HashMap<>();
        for (int y = minY; y < yHi; y++) {
            Set<Long> slice = domain.footprintAt(y);
            Set<Long> above = domain.footprintAt(y + 1);
            if (slice == null || slice.isEmpty()) continue;
            Set<Long> top = new LinkedHashSet<>(slice);
            if (above != null) top.removeAll(above);
            if (top.isEmpty()) continue;
            for (Set<Long> component : connectedComponents(top)) {
                int ord = sameYOrdinal.merge(y, 1, Integer::sum) - 1;
                Set<String> openingIds = matchingOpenings(component, y, voidSnapshot);
                String id = stableRegionId(hostId, y, component, ord);
                regions.add(new Region(
                        hostId, y, component,
                        outerBoundary(component),
                        innerHoles(component),
                        DesignUse.UNASSIGNED,
                        openingIds,
                        id
                ));
            }
        }
        stats().extractions.incrementAndGet();
        stats().regionCount.addAndGet(regions.size());
        return new Extraction(hostId, regions, BuildingGeometryContext.DomainStatus.VALID_DOMAIN, "");
    }

    /** Assign design use without changing geometry cells. */
    public static Region withUse(Region region, DesignUse use) {
        if (region == null) return null;
        return new Region(region.hostId(), region.elevationY(), region.cells(),
                region.outerBoundary(), region.innerHoles(), use, region.protectedOpeningSpaceIds(),
                region.regionId());
    }

    public static final class Stats {
        public final java.util.concurrent.atomic.AtomicInteger extractions =
                new java.util.concurrent.atomic.AtomicInteger();
        public final java.util.concurrent.atomic.AtomicInteger regionCount =
                new java.util.concurrent.atomic.AtomicInteger();

        public void reset() {
            extractions.set(0);
            regionCount.set(0);
        }
    }

    private static final ThreadLocal<Stats> STATS = new ThreadLocal<>();

    public static Stats stats() {
        Stats s = STATS.get();
        if (s == null) {
            s = new Stats();
            STATS.set(s);
        }
        return s;
    }

    private static Set<String> matchingOpenings(
            Set<Long> pack2Cells, int y, ProtectedVoidIndex.Snapshot snap
    ) {
        if (snap == null || snap.isEmpty() || pack2Cells.isEmpty()) return Set.of();
        Set<String> ids = new LinkedHashSet<>();
        for (long xz : pack2Cells) {
            long planKey = toPlanKey(xz, y);
            List<String> covering = snap.cellToSpaceIds().get(planKey);
            if (covering == null) continue;
            for (String sid : covering) {
                ProtectedVoidIndex.Space s = snap.spaces().get(sid);
                if (s == null) continue;
                if (s.kind() == ProtectedVoidIndex.Kind.ATRIUM
                        || s.kind() == ProtectedVoidIndex.Kind.COURTYARD
                        || s.kind() == ProtectedVoidIndex.Kind.DOUBLE_HEIGHT
                        || s.kind() == ProtectedVoidIndex.Kind.STAIRWELL) {
                    ids.add(sid);
                }
            }
        }
        return ids;
    }

    /** 4-connected components over pack2 XZ cells. */
    private static List<Set<Long>> connectedComponents(Set<Long> cells) {
        Set<Long> remaining = new HashSet<>(cells);
        List<Set<Long>> out = new ArrayList<>();
        while (!remaining.isEmpty()) {
            long start = remaining.iterator().next();
            Set<Long> comp = new LinkedHashSet<>();
            ArrayList<Long> queue = new ArrayList<>();
            queue.add(start);
            remaining.remove(start);
            while (!queue.isEmpty()) {
                long k = queue.remove(queue.size() - 1);
                comp.add(k);
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = x + d[0], nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long nk = MassBooleanComposition.pack2(nx, nz);
                    if (remaining.remove(nk)) queue.add(nk);
                }
            }
            out.add(comp);
        }
        return out;
    }

    private static Set<Long> outerBoundary(Set<Long> cells) {
        Set<Long> edge = new LinkedHashSet<>();
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], nz = z + d[1];
                if (!MassBooleanComposition.inPackRange2(nx, nz)
                        || !cells.contains(MassBooleanComposition.pack2(nx, nz))) {
                    edge.add(k);
                    break;
                }
            }
        }
        return edge;
    }

    /** 4-connected holes entirely enclosed by {@code cells} within the AABB of cells (pack2). */
    /**
     * Enclosed interior voids unreachable by flood-fill from outside the AABB.
     * Public for courtyard topology (Phase 02.4.2.1 A2) — not a perimeter heuristic.
     */
    public static Set<Long> enclosedInteriorHoles(Set<Long> cells) {
        return innerHoles(cells == null ? Set.of() : cells);
    }

    private static Set<Long> innerHoles(Set<Long> cells) {
        if (cells.isEmpty()) return Set.of();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        long aabbArea = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
        if (aabbArea > 1_000_000L) return Set.of(); // scan budget
        Set<Long> outside = new HashSet<>();
        ArrayList<Long> queue = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            seedOutside(minX, maxX, minZ, maxZ, x, minZ, cells, outside, queue);
            seedOutside(minX, maxX, minZ, maxZ, x, maxZ, cells, outside, queue);
        }
        for (int z = minZ; z <= maxZ; z++) {
            seedOutside(minX, maxX, minZ, maxZ, minX, z, cells, outside, queue);
            seedOutside(minX, maxX, minZ, maxZ, maxX, z, cells, outside, queue);
        }
        while (!queue.isEmpty()) {
            long k = queue.remove(queue.size() - 1);
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], nz = z + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                long nk = MassBooleanComposition.pack2(nx, nz);
                if (cells.contains(nk) || !outside.add(nk)) continue;
                queue.add(nk);
            }
        }
        Set<Long> holes = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!MassBooleanComposition.inPackRange2(x, z)) continue;
                long k = MassBooleanComposition.pack2(x, z);
                if (!cells.contains(k) && !outside.contains(k)) holes.add(k);
            }
        }
        return holes;
    }

    private static void seedOutside(
            int minX, int maxX, int minZ, int maxZ, int x, int z,
            Set<Long> cells, Set<Long> outside, ArrayList<Long> queue
    ) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return;
        if (!MassBooleanComposition.inPackRange2(x, z)) return;
        long k = MassBooleanComposition.pack2(x, z);
        if (cells.contains(k) || !outside.add(k)) return;
        queue.add(k);
    }
}
