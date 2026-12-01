package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Courtyard / inner-void roof domain analysis (Phase 02.4.2.4-A/B Task A).
 * <p>
 * Extracts coverable roof domains, enclosed courtyards, exterior recesses (U/L), and
 * OPEN_TO_SKY protections from real building coverage — never from AABB alone.
 * Classification: GEOMETRY. Read-only analysis; does not authorize courtyard roof writes.
 */
public final class CourtyardRoofDomain {
    private CourtyardRoofDomain() {}

    public static final int MAX_COVER_CELLS = 80_000;

    public enum VoidKind {
        COURTYARD,
        ATRIUM,
        SKYLIGHT,
        STAIRWELL,
        CSG_VOID,
        EXTERIOR_RECESS,
        UNKNOWN
    }

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        EMPTY_MASK,
        MISSING_DOMAIN,
        INCOMPLETE
    }

    public record VoidRegion(
            VoidKind kind,
            Set<Long> cells,
            boolean enclosed,
            boolean openToExterior,
            String skyPolicy,
            String spaceId
    ) {
        public VoidRegion {
            kind = kind == null ? VoidKind.UNKNOWN : kind;
            cells = cells == null ? Set.of() : Set.copyOf(cells);
            skyPolicy = skyPolicy == null ? "" : skyPolicy;
            spaceId = spaceId == null ? "" : spaceId;
        }
    }

    public record CoverBand(
            int elevationY,
            Set<Long> coverableCells,
            Set<Long> outerBoundary,
            int componentCount
    ) {
        public CoverBand {
            coverableCells = coverableCells == null ? Set.of() : Set.copyOf(coverableCells);
            outerBoundary = outerBoundary == null ? Set.of() : Set.copyOf(outerBoundary);
        }
    }

    public record Analysis(
            String hostId,
            Completeness completeness,
            Set<Long> unionCoverable,
            Set<Long> exteriorBoundary,
            List<VoidRegion> voids,
            List<CoverBand> bands,
            Set<Long> openToSkyCells,
            Set<Long> enclosedCourtyardCells,
            Set<Long> exteriorRecessCells,
            String detail
    ) {
        public Analysis {
            hostId = hostId == null ? "" : hostId;
            completeness = completeness == null ? Completeness.INCOMPLETE : completeness;
            unionCoverable = unionCoverable == null ? Set.of() : Set.copyOf(unionCoverable);
            exteriorBoundary = exteriorBoundary == null ? Set.of() : Set.copyOf(exteriorBoundary);
            voids = voids == null ? List.of() : List.copyOf(voids);
            bands = bands == null ? List.of() : List.copyOf(bands);
            openToSkyCells = openToSkyCells == null ? Set.of() : Set.copyOf(openToSkyCells);
            enclosedCourtyardCells = enclosedCourtyardCells == null
                    ? Set.of() : Set.copyOf(enclosedCourtyardCells);
            exteriorRecessCells = exteriorRecessCells == null
                    ? Set.of() : Set.copyOf(exteriorRecessCells);
            detail = detail == null ? "" : detail;
        }

        public boolean ok() {
            return completeness == Completeness.COMPLETE;
        }
    }

    /** Analyze from a resolved mass component (reuses BuildingGeometryContext / SpatialDomainQuery). */
    public static Analysis analyze(Component mass, ProtectedVoidIndex.Snapshot voids) {
        if (mass == null) {
            return empty("", Completeness.MISSING_DOMAIN, "null_mass");
        }
        String hostId = idOf(mass);
        MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(mass);
        if (domain == null) {
            return empty(hostId, Completeness.MISSING_DOMAIN, "missing_domain");
        }
        if (domain.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "empty_domain");
        }
        return analyzeDomain(hostId, domain, voids == null ? ProtectedVoidIndex.Snapshot.empty() : voids);
    }

    /**
     * Analyze from an explicit coverable XZ mask (pack2). Empty mask must not expand to AABB.
     */
    public static Analysis analyzeMask(
            String hostId,
            Set<Long> coverablePack2,
            ProtectedVoidIndex.Snapshot voids
    ) {
        Set<Long> cover = coverablePack2 == null ? Set.of() : Set.copyOf(coverablePack2);
        if (cover.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "empty_mask_no_aabb_fallback");
        }
        if (cover.size() > MAX_COVER_CELLS) {
            return empty(hostId, Completeness.BUDGET_EXCEEDED, "cover_budget");
        }
        return analyzeCover(hostId, cover, voids == null ? ProtectedVoidIndex.Snapshot.empty() : voids,
                List.of(), Set.of());
    }

    private static Analysis analyzeDomain(
            String hostId,
            MassBooleanComposition.CsgResult domain,
            ProtectedVoidIndex.Snapshot voids
    ) {
        // Union of solid XZ across storeys = actual building coverage (not AABB).
        LinkedHashSet<Long> union = new LinkedHashSet<>();
        List<CoverBand> bands = new ArrayList<>();
        for (int y = domain.minY(); y < domain.maxY(); y++) {
            Set<Long> slice = domain.footprintAt(y);
            if (slice == null || slice.isEmpty()) continue;
            if (union.size() + slice.size() > MAX_COVER_CELLS) {
                return empty(hostId, Completeness.BUDGET_EXCEEDED, "cover_budget");
            }
            union.addAll(slice);
            Set<Long> edge = boundaryOf(slice);
            bands.add(new CoverBand(y, slice, edge, connectedComponents(slice).size()));
        }
        if (union.isEmpty()) {
            return empty(hostId, Completeness.EMPTY_MASK, "no_solid_slices");
        }

        LinkedHashSet<Long> csgVoidXz = new LinkedHashSet<>();
        for (var v : domain.carveVoids()) {
            if (v == null) continue;
            if (!MassBooleanComposition.inPackRange2(v.x(), v.z())) continue;
            csgVoidXz.add(MassBooleanComposition.pack2(v.x(), v.z()));
        }
        return analyzeCover(hostId, union, voids, bands, csgVoidXz);
    }

    private static Analysis analyzeCover(
            String hostId,
            Set<Long> cover,
            ProtectedVoidIndex.Snapshot voids,
            List<CoverBand> bands,
            Set<Long> csgVoidXz
    ) {
        Set<Long> enclosed = RoofExposedSurface.enclosedInteriorHoles(cover);
        Set<Long> recess = exteriorRecessCells(cover);
        Set<Long> exteriorBoundary = boundaryOf(cover);

        // U-shaped open recess must never be labeled COURTYARD.
        LinkedHashSet<Long> courtyard = new LinkedHashSet<>(enclosed);
        courtyard.removeAll(recess);

        LinkedHashSet<Long> openToSky = new LinkedHashSet<>(courtyard);
        List<VoidRegion> regions = new ArrayList<>();

        // Protected void overlay (kinds / sky policy) — never invent styles.
        Map<String, ProtectedVoidIndex.Space> spaces = voids == null ? Map.of() : indexSpaces(voids);
        for (var e : spaces.entrySet()) {
            ProtectedVoidIndex.Space sp = e.getValue();
            if (sp == null || sp.planCells().isEmpty()) continue;
            LinkedHashSet<Long> xz = projectPack3ToPack2(sp.planCells());
            if (xz.isEmpty()) continue;
            VoidKind kind = mapKind(sp);
            boolean enclosedVoid = courtyard.containsAll(xz) || overlaps(courtyard, xz);
            boolean openExt = overlaps(recess, xz) || !enclosedVoid && overlapsExterior(cover, xz);
            String sky = sp.skyPolicy().isEmpty() && kind == VoidKind.COURTYARD
                    ? "OPEN_TO_SKY" : sp.skyPolicy();
            if ("OPEN_TO_SKY".equalsIgnoreCase(sky) || sky.isEmpty() && kind == VoidKind.COURTYARD) {
                openToSky.addAll(xz);
            }
            regions.add(new VoidRegion(kind, xz, enclosedVoid && !openExt, openExt, sky, sp.id()));
        }

        for (Set<Long> holeComp : connectedComponents(courtyard)) {
            if (alreadyCovered(regions, holeComp)) continue;
            regions.add(new VoidRegion(
                    VoidKind.COURTYARD, holeComp, true, false, "OPEN_TO_SKY", ""));
            openToSky.addAll(holeComp);
        }
        for (Set<Long> recComp : connectedComponents(recess)) {
            if (alreadyCovered(regions, recComp)) continue;
            regions.add(new VoidRegion(
                    VoidKind.EXTERIOR_RECESS, recComp, false, true, "", ""));
        }
        if (!csgVoidXz.isEmpty()) {
            LinkedHashSet<Long> remaining = new LinkedHashSet<>(csgVoidXz);
            remaining.removeAll(courtyard);
            remaining.removeAll(recess);
            for (Set<Long> c : connectedComponents(remaining)) {
                if (c.isEmpty()) continue;
                regions.add(new VoidRegion(VoidKind.CSG_VOID, c, false, false, "", ""));
            }
        }

        List<CoverBand> outBands = bands.isEmpty()
                ? List.of(new CoverBand(0, cover, exteriorBoundary, connectedComponents(cover).size()))
                : bands;

        return new Analysis(
                hostId,
                Completeness.COMPLETE,
                cover,
                exteriorBoundary,
                regions,
                outBands,
                openToSky,
                courtyard,
                recess,
                "ok;cover=" + cover.size()
                        + ";courtyard=" + courtyard.size()
                        + ";recess=" + recess.size()
                        + ";voids=" + regions.size());
    }

    /** Missing cells inside AABB that are exterior-reachable — U/L recesses, not courtyards. */
    public static Set<Long> exteriorRecessCells(Set<Long> cover) {
        if (cover == null || cover.isEmpty()) return Set.of();
        int[] b = aabb(cover);
        if (b == null) return Set.of();
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        long area = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
        if (area > MAX_COVER_CELLS) return Set.of();

        Set<Long> outside = new HashSet<>();
        ArrayList<Long> queue = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            seed(minX, maxX, minZ, maxZ, x, minZ, cover, outside, queue);
            seed(minX, maxX, minZ, maxZ, x, maxZ, cover, outside, queue);
        }
        for (int z = minZ; z <= maxZ; z++) {
            seed(minX, maxX, minZ, maxZ, minX, z, cover, outside, queue);
            seed(minX, maxX, minZ, maxZ, maxX, z, cover, outside, queue);
        }
        while (!queue.isEmpty()) {
            long k = queue.remove(queue.size() - 1);
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                long nk = MassBooleanComposition.pack2(nx, nz);
                if (cover.contains(nk) || !outside.add(nk)) continue;
                queue.add(nk);
            }
        }
        // Exterior recess = exterior-flooded cells that are missing inside AABB and
        // face-adjacent to cover (the notch), not the infinite exterior.
        LinkedHashSet<Long> recess = new LinkedHashSet<>();
        for (long k : outside) {
            if (cover.contains(k)) continue;
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
            if (adjacentTo(cover, x, z)) recess.add(k);
        }
        // Also include exterior-flooded interior AABB empties that form the U cavity
        // (not only the rim) — any outside cell strictly inside AABB.
        for (long k : outside) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x > minX && x < maxX && z > minZ && z < maxZ) {
                recess.add(k);
            }
        }
        return recess;
    }

    public static Set<Long> boundaryOf(Set<Long> cells) {
        LinkedHashSet<Long> edge = new LinkedHashSet<>();
        if (cells == null) return edge;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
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

    public static List<Set<Long>> connectedComponents(Set<Long> cells) {
        List<Set<Long>> out = new ArrayList<>();
        if (cells == null || cells.isEmpty()) return out;
        HashSet<Long> remaining = new HashSet<>(cells);
        while (!remaining.isEmpty()) {
            long seed = remaining.iterator().next();
            LinkedHashSet<Long> comp = new LinkedHashSet<>();
            ArrayList<Long> q = new ArrayList<>();
            remaining.remove(seed);
            q.add(seed);
            comp.add(seed);
            while (!q.isEmpty()) {
                long k = q.remove(q.size() - 1);
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int[] d : DIRS) {
                    int nx = x + d[0], nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long nk = MassBooleanComposition.pack2(nx, nz);
                    if (!remaining.remove(nk)) continue;
                    comp.add(nk);
                    q.add(nk);
                }
            }
            out.add(comp);
        }
        return out;
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static boolean adjacentTo(Set<Long> cells, int x, int z) {
        for (int[] d : DIRS) {
            int nx = x + d[0], nz = z + d[1];
            if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
            if (cells.contains(MassBooleanComposition.pack2(nx, nz))) return true;
        }
        return false;
    }

    private static void seed(
            int minX, int maxX, int minZ, int maxZ, int x, int z,
            Set<Long> cover, Set<Long> outside, ArrayList<Long> queue
    ) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return;
        if (!MassBooleanComposition.inPackRange2(x, z)) return;
        long k = MassBooleanComposition.pack2(x, z);
        if (cover.contains(k) || !outside.add(k)) return;
        queue.add(k);
    }

    private static int[] aabb(Set<Long> cells) {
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
        if (minX == Integer.MAX_VALUE) return null;
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static Map<String, ProtectedVoidIndex.Space> indexSpaces(ProtectedVoidIndex.Snapshot snap) {
        LinkedHashMap<String, ProtectedVoidIndex.Space> out = new LinkedHashMap<>();
        if (snap == null || snap.spaces() == null) return out;
        for (var e : snap.spaces().entrySet()) {
            ProtectedVoidIndex.Space s = e.getValue();
            if (s != null && s.id() != null && !s.id().isBlank()) out.put(s.id(), s);
        }
        return out;
    }

    private static LinkedHashSet<Long> projectPack3ToPack2(Set<Long> planCells) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (long k : planCells) {
            int x = MassBooleanComposition.unpack3X(k);
            int z = MassBooleanComposition.unpack3Z(k);
            if (MassBooleanComposition.inPackRange2(x, z)) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static VoidKind mapKind(ProtectedVoidIndex.Space sp) {
        if (sp == null || sp.kind() == null) return VoidKind.UNKNOWN;
        return switch (sp.kind()) {
            case COURTYARD -> VoidKind.COURTYARD;
            case ATRIUM -> VoidKind.ATRIUM;
            case STAIRWELL -> VoidKind.STAIRWELL;
            case PASSAGE, PILOTIS, DOUBLE_HEIGHT, GENERIC_PROTECTED_VOID -> VoidKind.UNKNOWN;
        };
    }

    private static boolean overlaps(Set<Long> a, Set<Long> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        Set<Long> smaller = a.size() <= b.size() ? a : b;
        Set<Long> larger = a.size() <= b.size() ? b : a;
        for (long k : smaller) {
            if (larger.contains(k)) return true;
        }
        return false;
    }

    private static boolean overlapsExterior(Set<Long> cover, Set<Long> xz) {
        for (long k : xz) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                if (!MassBooleanComposition.inPackRange2(nx, nz)) return true;
                if (!cover.contains(MassBooleanComposition.pack2(nx, nz))
                        && !xz.contains(MassBooleanComposition.pack2(nx, nz))) {
                    // neighbor neither cover nor void — likely exterior
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean alreadyCovered(List<VoidRegion> regions, Set<Long> cells) {
        for (VoidRegion r : regions) {
            if (overlaps(r.cells(), cells)) return true;
        }
        return false;
    }

    private static Analysis empty(String hostId, Completeness c, String detail) {
        return new Analysis(hostId, c, Set.of(), Set.of(), List.of(), List.of(),
                Set.of(), Set.of(), Set.of(), detail);
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
