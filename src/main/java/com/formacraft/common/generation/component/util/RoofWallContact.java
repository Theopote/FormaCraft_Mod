package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exterior wall-contact extraction for high/low roofs (Phase 02.4.2.3-C/D).
 * <p>
 * Uses sparse roof occupancy (not attachY→maxY solid columns), horizontal-only
 * wall candidates, and dual validation via {@link WallPresenceQuery}.
 * Outward normals point from wall toward exterior roof. Classification: GEOMETRY.
 */
public final class RoofWallContact {
    private RoofWallContact() {}

    public static final int MAX_CONTACT_CELLS = 50_000;
    public static final int MAX_PROBE_3D = 200_000;
    public static final int MAX_FRAGMENTS = 64;

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        MISSING_WALL_DATA,
        MISSING_ROOF_VOXELS,
        PARTIAL
    }

    public enum ContactClass {
        ACTUAL_WALL,
        /** Domain shell candidate only — occupancy not authoritative. */
        CANDIDATE_SHELL,
        PROJECTION_ONLY,
        ROOF_INVADES_WALL,
        ROOF_INVADES_INTERIOR,
        OPENING_CONFLICT,
        CANTILEVER_TOUCH,
        VERTICAL_SEPARATION,
        NONE,
        UNKNOWN
    }

    /**
     * One continuous contact fragment sharing a single outward normal.
     */
    public record Fragment(
            int outwardNormalDx,
            int outwardNormalDz,
            Set<Long> wallContactCells3d,
            Set<Long> roofAdjacentCells3d,
            Set<Long> penetratingRoofCells3d,
            Set<Long> protectedOpenings,
            Set<Long> interiorKeepOut,
            int minY,
            int maxY
    ) {
        public Fragment {
            wallContactCells3d = wallContactCells3d == null ? Set.of() : Set.copyOf(wallContactCells3d);
            roofAdjacentCells3d = roofAdjacentCells3d == null ? Set.of() : Set.copyOf(roofAdjacentCells3d);
            penetratingRoofCells3d = penetratingRoofCells3d == null ? Set.of() : Set.copyOf(penetratingRoofCells3d);
            protectedOpenings = protectedOpenings == null ? Set.of() : Set.copyOf(protectedOpenings);
            interiorKeepOut = interiorKeepOut == null ? Set.of() : Set.copyOf(interiorKeepOut);
        }
    }

    public record Evidence(
            String roofId,
            String roofHostId,
            String wallOwnerId,
            int outwardNormalDx,
            int outwardNormalDz,
            Set<Long> contactCells3d,
            Set<Long> exteriorAdjacentCells,
            Set<Long> interiorKeepOut,
            Set<Long> protectedOpenings,
            Set<Long> penetratingRoofCells,
            List<Fragment> fragments,
            int minContactY,
            int maxContactY,
            ContactClass contactClass,
            Completeness completeness,
            int probeCount3d
    ) {
        public Evidence {
            roofId = roofId == null ? "" : roofId.trim();
            roofHostId = roofHostId == null ? "" : roofHostId.trim();
            wallOwnerId = wallOwnerId == null ? "" : wallOwnerId.trim();
            contactCells3d = contactCells3d == null ? Set.of() : Set.copyOf(contactCells3d);
            exteriorAdjacentCells = exteriorAdjacentCells == null ? Set.of() : Set.copyOf(exteriorAdjacentCells);
            interiorKeepOut = interiorKeepOut == null ? Set.of() : Set.copyOf(interiorKeepOut);
            protectedOpenings = protectedOpenings == null ? Set.of() : Set.copyOf(protectedOpenings);
            penetratingRoofCells = penetratingRoofCells == null ? Set.of() : Set.copyOf(penetratingRoofCells);
            fragments = fragments == null ? List.of() : List.copyOf(fragments);
            contactClass = contactClass == null ? ContactClass.UNKNOWN : contactClass;
            completeness = completeness == null ? Completeness.COMPLETE : completeness;
        }

        public static Evidence empty() {
            return new Evidence("", "", "", 0, 0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                    List.of(), Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.NONE, Completeness.COMPLETE, 0);
        }

        /**
         * Confirmed exterior wall contact cells exist (independent of penetration class label).
         * D.1 Task1: invasion and wall contact are separate facts.
         */
        public boolean hasConfirmedWallContact() {
            return completeness == Completeness.COMPLETE
                    && !contactCells3d.isEmpty()
                    && !fragments.isEmpty()
                    && (contactClass == ContactClass.ACTUAL_WALL
                    || (!penetratingRoofCells.isEmpty()
                    && (contactClass == ContactClass.ROOF_INVADES_WALL
                    || contactClass == ContactClass.ROOF_INVADES_INTERIOR
                    || contactClass == ContactClass.CANTILEVER_TOUCH)));
        }

        public boolean hasActualContact() {
            return contactClass == ContactClass.ACTUAL_WALL
                    && completeness == Completeness.COMPLETE
                    && !contactCells3d.isEmpty();
        }

        public boolean projectionTouchOnly() {
            return contactClass == ContactClass.PROJECTION_ONLY;
        }

        public boolean hasOpeningConflict() {
            return contactClass == ContactClass.OPENING_CONFLICT
                    || !protectedOpenings.isEmpty();
        }

        /** Penetration fact — independent of primary contactClass when wall contact also exists. */
        public boolean roofInvadesInterior() {
            return !penetratingRoofCells.isEmpty()
                    || contactClass == ContactClass.ROOF_INVADES_INTERIOR
                    || contactClass == ContactClass.ROOF_INVADES_WALL;
        }

        /**
         * Roof-side trim/seal may run when a confirmed exterior wall abutment exists and
         * openings do not block. Penetration alone does not authorize; confirmed wall +
         * trimable invasion does (D.1 P0-01).
         */
        public boolean allowsRoofSideExecution() {
            if (hasOpeningConflict()) return false;
            if (completeness != Completeness.COMPLETE) return false;
            if (contactCells3d.isEmpty() || fragments.isEmpty()) return false;
            // Preferred: dual-validated ACTUAL_WALL (may also carry penetrating cells).
            if (contactClass == ContactClass.ACTUAL_WALL) return true;
            // Legacy/pathological: invasion class but confirmed shell+presence contact retained.
            return hasConfirmedWallContact();
        }
    }

    public static Evidence extract(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Vec3i highHostSlot
    ) {
        return extract(roof, highHost, highHostSlot, WallPresenceQuery.inactive());
    }

    public static Evidence extract(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Vec3i highHostSlot,
            WallPresenceQuery wallPresence
    ) {
        WallPresenceQuery presence = wallPresence == null ? WallPresenceQuery.inactive() : wallPresence;
        if (roof == null || highHost == null) {
            return new Evidence(
                    roof == null ? "" : roof.roofId(),
                    roof == null ? "" : roof.hostId(),
                    "",
                    0, 0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.UNKNOWN, Completeness.MISSING_WALL_DATA, 0);
        }

        MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(highHost);
        BuildingGeometryContext.Entry entry = BuildingGeometryContext.getOrResolve(highHost);
        if (domain == null || (entry != null && entry.isFailedCsg())) {
            return missingWall(roof, highHost, Completeness.MISSING_WALL_DATA);
        }
        if (domain.isEmpty() || (entry != null
                && entry.status() == BuildingGeometryContext.DomainStatus.VALID_EMPTY)) {
            return missingWall(roof, highHost, Completeness.MISSING_WALL_DATA);
        }

        Vec3i origin = SpatialDomainQuery.originPlan(highHost, highHostSlot);
        if (origin == null) origin = new Vec3i(0, 0, 0);

        // Sparse roof voxels only — never extrude attachY→maxY air columns (D1 / P0-01).
        Map<Long, Set<Integer>> occupied = roof.occupiedYsByXz();
        if (occupied.isEmpty()) {
            // Fallback: surface height as a single Y per column (still sparse, not a solid prism).
            Map<Long, Integer> heights = roof.surfaceHeightByXz();
            if (heights.isEmpty()) {
                return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                        0, 0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
                        Integer.MAX_VALUE, Integer.MIN_VALUE,
                        ContactClass.NONE, Completeness.MISSING_ROOF_VOXELS, 0);
            }
            LinkedHashMap<Long, Set<Integer>> rebuilt = new LinkedHashMap<>();
            for (var e : heights.entrySet()) {
                if (e.getValue() != null) rebuilt.put(e.getKey(), Set.of(e.getValue()));
            }
            occupied = rebuilt;
        }

        Set<Long> carveKeys = carveKeySet(domain);
        LinkedHashSet<Long> hostFootLocal = new LinkedHashSet<>();
        for (var v : domain.voxels()) {
            if (v == null) continue;
            if (MassBooleanComposition.inPackRange2(v.x(), v.z())) {
                hostFootLocal.add(MassBooleanComposition.pack2(v.x(), v.z()));
            }
        }

        // Per-normal accumulators → fragments.
        Map<Integer, FragAccum> byNormal = new LinkedHashMap<>();
        LinkedHashSet<Long> allOpenings = new LinkedHashSet<>();
        LinkedHashSet<Long> allPenetrating = new LinkedHashSet<>();
        LinkedHashSet<Long> allInterior = new LinkedHashSet<>();
        int probes = 0;
        boolean projectionTouch = false;
        boolean invadeInterior = false;
        boolean invadeWall = false;
        boolean cantilever = false;
        boolean sawShellCandidate = false;
        boolean sawConfirmedWall = false;

        int[][] searchDirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        for (var col : occupied.entrySet()) {
            long xz = col.getKey();
            Set<Integer> ys = col.getValue();
            if (ys == null || ys.isEmpty()) continue;
            int px = MassBooleanComposition.unpackX(xz);
            int pz = MassBooleanComposition.unpackZ(xz);

            for (int y : ys) {
                // Direct invasion check of the roof cell itself (D2).
                int rlx = px - origin.x();
                int rly = y - origin.y();
                int rlz = pz - origin.z();
                if (MassBooleanComposition.inPackRange3(rlx, rly, rlz) && domain.contains(rlx, rly, rlz)) {
                    if (carveKeys.contains(MassBooleanComposition.pack3(rlx, rly, rlz))
                            || ProtectedVoidIndex.isProtected(px, y, pz)) {
                        allOpenings.add(MassBooleanComposition.pack3(px, y, pz));
                    } else if (isHorizontalShell(domain, rlx, rly, rlz)) {
                        invadeWall = true;
                        allPenetrating.add(MassBooleanComposition.pack3(px, y, pz));
                    } else {
                        invadeInterior = true;
                        allPenetrating.add(MassBooleanComposition.pack3(px, y, pz));
                        allInterior.add(MassBooleanComposition.pack3(px, y, pz));
                    }
                }

                for (int di = 0; di < 4; di++) {
                    if (++probes > MAX_PROBE_3D) {
                        return budget(roof, highHost, byNormal, allOpenings, allPenetrating, allInterior,
                                projectionTouch, invadeInterior, invadeWall, cantilever,
                                sawShellCandidate, sawConfirmedWall, presence, probes);
                    }
                    int sx = searchDirs[di][0];
                    int sz = searchDirs[di][1];
                    // Outward normal = wall → exterior roof = opposite of roof→wall search.
                    int ndx = -sx;
                    int ndz = -sz;
                    int nx = px + sx;
                    int nz = pz + sz;
                    int lx = nx - origin.x();
                    int lz = nz - origin.z();
                    int ly = y - origin.y();

                    if (!MassBooleanComposition.inPackRange2(lx, lz)
                            || !hostFootLocal.contains(MassBooleanComposition.pack2(lx, lz))) {
                        continue;
                    }
                    projectionTouch = true;

                    if (!MassBooleanComposition.inPackRange3(lx, ly, lz)) continue;

                    long wallLocalKey = MassBooleanComposition.pack3(lx, ly, lz);
                    if (carveKeys.contains(wallLocalKey) || ProtectedVoidIndex.isProtected(nx, y, nz)) {
                        allOpenings.add(MassBooleanComposition.pack3(nx, y, nz));
                        continue;
                    }
                    if (ProtectedVoidIndex.isProtected(px, y, pz)) {
                        allOpenings.add(MassBooleanComposition.pack3(px, y, pz));
                        continue;
                    }

                    // Horizontal exterior shell only — floor/ceiling adjacency ≠ vertical wall (D1).
                    // Contact direction must be the true outward face (wall → roof), not any air neighbor.
                    if (!domain.contains(lx, ly, lz)
                            || !isOutwardHorizontalShell(domain, lx, ly, lz, ndx, ndz)) {
                        continue;
                    }
                    sawShellCandidate = true;

                    WallPresenceQuery.CellKind wallKind = presence.kindAt(nx, y, nz);
                    if (presence.isAuthoritative()) {
                        if (wallKind == WallPresenceQuery.CellKind.OPENING) {
                            allOpenings.add(MassBooleanComposition.pack3(nx, y, nz));
                            continue;
                        }
                        if (wallKind == WallPresenceQuery.CellKind.ABSENT
                                || wallKind == WallPresenceQuery.CellKind.EXTERIOR
                                || wallKind == WallPresenceQuery.CellKind.FLOOR_OR_CEILING) {
                            continue;
                        }
                        if (wallKind == WallPresenceQuery.CellKind.UNKNOWN) {
                            // Authoritative query but unknown cell — do not invent wall.
                            continue;
                        }
                        if (wallKind != WallPresenceQuery.CellKind.SOLID_WALL
                                && wallKind != WallPresenceQuery.CellKind.INTERIOR) {
                            continue;
                        }
                        // SOLID_WALL required for ACTUAL; INTERIOR adjacent means wrong face.
                        if (wallKind != WallPresenceQuery.CellKind.SOLID_WALL) {
                            continue;
                        }
                        // D.1 Task3: confirmed wall cell must belong to the analyzed high host.
                        String hostId = idOf(highHost);
                        if (!hostId.isBlank() && !presence.belongsToHost(nx, y, nz, hostId)) {
                            continue;
                        }
                        sawConfirmedWall = true;
                    }

                    int nKey = normalKey(ndx, ndz);
                    FragAccum acc = byNormal.computeIfAbsent(nKey, k -> new FragAccum(ndx, ndz));
                    acc.wall.add(MassBooleanComposition.pack3(nx, y, nz));
                    acc.roofAdj.add(MassBooleanComposition.pack3(px, y, pz));
                    // Interior keep-out: one step into host along search (into building).
                    int ilx = lx + sx;
                    int ilz = lz + sz;
                    if (domain.contains(ilx, ly, ilz)) {
                        long ik = MassBooleanComposition.pack3(nx + sx, y, nz + sz);
                        acc.interior.add(ik);
                        allInterior.add(ik);
                    }
                    acc.minY = Math.min(acc.minY, y);
                    acc.maxY = Math.max(acc.maxY, y);
                    if (acc.wall.size() + contactTotal(byNormal) > MAX_CONTACT_CELLS) {
                        return budget(roof, highHost, byNormal, allOpenings, allPenetrating, allInterior,
                                projectionTouch, invadeInterior, invadeWall, cantilever,
                                sawShellCandidate, sawConfirmedWall, presence, probes);
                    }
                }
            }
        }

        return finish(roof, highHost, byNormal, allOpenings, allPenetrating, allInterior,
                projectionTouch, invadeInterior, invadeWall, cantilever,
                sawShellCandidate, sawConfirmedWall, presence, Completeness.COMPLETE, probes);
    }

    private static Evidence finish(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Map<Integer, FragAccum> byNormal,
            Set<Long> openings,
            Set<Long> penetrating,
            Set<Long> interior,
            boolean projectionTouch,
            boolean invadeInterior,
            boolean invadeWall,
            boolean cantilever,
            boolean sawShell,
            boolean sawConfirmed,
            WallPresenceQuery presence,
            Completeness comp,
            int probes
    ) {
        List<Fragment> fragments = new ArrayList<>();
        LinkedHashSet<Long> contact = new LinkedHashSet<>();
        LinkedHashSet<Long> exterior = new LinkedHashSet<>();
        LinkedHashSet<Long> openingAcc = new LinkedHashSet<>(openings == null ? Set.of() : openings);
        for (FragAccum a : byNormal.values()) {
            if (a.wall.isEmpty()) continue;
            if (fragments.size() >= MAX_FRAGMENTS) {
                comp = Completeness.BUDGET_EXCEEDED;
                break;
            }
            fragments.add(new Fragment(a.ndx, a.ndz, a.wall, a.roofAdj, Set.of(), Set.of(), a.interior,
                    a.minY, a.maxY));
            contact.addAll(a.wall);
            exterior.addAll(a.roofAdj);
        }

        // Final authoritative scan: any contact / abutting wall cell under ProtectedVoidIndex
        // is an opening conflict even if presence previously treated it as solid shell.
        for (long c : contact) {
            int x = MassBooleanComposition.unpack3X(c);
            int y = MassBooleanComposition.unpack3Y(c);
            int z = MassBooleanComposition.unpack3Z(c);
            if (ProtectedVoidIndex.isProtected(x, y, z)) {
                openingAcc.add(c);
            }
        }
        for (long c : exterior) {
            int x = MassBooleanComposition.unpack3X(c);
            int y = MassBooleanComposition.unpack3Y(c);
            int z = MassBooleanComposition.unpack3Z(c);
            // Neighboring wall cell toward host is already in contact; also catch roof cells
            // that themselves sit on a protected void (cantilever into opening).
            if (ProtectedVoidIndex.isProtected(x, y, z)) {
                openingAcc.add(c);
            }
        }

        // D.1 Task1: wall contact, penetration, openings are independent facts.
        // When confirmed exterior wall exists, primary class is ACTUAL_WALL even if
        // penetratingRoofCells is non-empty — invasion is carried in those sets for trim.
        // Invasion-only (no confirmed wall) keeps ROOF_INVADES_* and does not authorize exec.
        ContactClass cls;
        Completeness outComp = comp;
        boolean confirmedWall = !contact.isEmpty() && presence.isAuthoritative() && sawConfirmed;
        if (!openingAcc.isEmpty()) {
            cls = ContactClass.OPENING_CONFLICT;
        } else if (confirmedWall) {
            cls = ContactClass.ACTUAL_WALL;
        } else if (invadeInterior) {
            cls = ContactClass.ROOF_INVADES_INTERIOR;
        } else if (invadeWall) {
            cls = ContactClass.ROOF_INVADES_WALL;
        } else if (cantilever && !contact.isEmpty()) {
            cls = ContactClass.CANTILEVER_TOUCH;
        } else if (!contact.isEmpty()) {
            if (presence.isAuthoritative()) {
                // Shell existed but no confirmed solid wall occupancy.
                cls = ContactClass.CANDIDATE_SHELL;
                outComp = Completeness.MISSING_WALL_DATA;
            } else if (sawShell) {
                cls = ContactClass.CANDIDATE_SHELL;
                outComp = Completeness.MISSING_WALL_DATA;
            } else {
                cls = ContactClass.UNKNOWN;
                outComp = Completeness.MISSING_WALL_DATA;
            }
        } else if (projectionTouch) {
            cls = ContactClass.PROJECTION_ONLY;
        } else {
            cls = ContactClass.NONE;
        }

        int ndx = 0, ndz = 0;
        if (!fragments.isEmpty()) {
            // Dominant only for aggregate Evidence fields; fragments keep local normals.
            Fragment best = fragments.getFirst();
            int bestN = best.wallContactCells3d().size();
            for (Fragment f : fragments) {
                if (f.wallContactCells3d().size() > bestN) {
                    best = f;
                    bestN = f.wallContactCells3d().size();
                }
            }
            ndx = best.outwardNormalDx();
            ndz = best.outwardNormalDz();
        }

        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (Fragment f : fragments) {
            minY = Math.min(minY, f.minY());
            maxY = Math.max(maxY, f.maxY());
        }
        return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                ndx, ndz, contact, exterior, interior, openingAcc, penetrating, fragments,
                minY, maxY, cls, outComp, probes);
    }

    private static Evidence budget(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Map<Integer, FragAccum> byNormal,
            Set<Long> openings,
            Set<Long> penetrating,
            Set<Long> interior,
            boolean projectionTouch,
            boolean invadeInterior,
            boolean invadeWall,
            boolean cantilever,
            boolean sawShell,
            boolean sawConfirmed,
            WallPresenceQuery presence,
            int probes
    ) {
        Evidence e = finish(roof, highHost, byNormal, openings, penetrating, interior,
                projectionTouch, invadeInterior, invadeWall, cantilever,
                sawShell, sawConfirmed, presence, Completeness.BUDGET_EXCEEDED, probes);
        // Budget exceeded must never authorize ACTUAL_WALL execution.
        if (e.contactClass() == ContactClass.ACTUAL_WALL) {
            return new Evidence(e.roofId(), e.roofHostId(), e.wallOwnerId(),
                    e.outwardNormalDx(), e.outwardNormalDz(),
                    e.contactCells3d(), e.exteriorAdjacentCells(), e.interiorKeepOut(),
                    e.protectedOpenings(), e.penetratingRoofCells(), e.fragments(),
                    e.minContactY(), e.maxContactY(),
                    ContactClass.CANDIDATE_SHELL, Completeness.BUDGET_EXCEEDED, probes);
        }
        return e;
    }

    private static Evidence missingWall(
            RoofSurfaceQuery.Surface roof, Component highHost, Completeness c
    ) {
        return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                0, 0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
                Integer.MAX_VALUE, Integer.MIN_VALUE, ContactClass.UNKNOWN, c, 0);
    }

    /** Vertical wall: solid with a missing ±X or ±Z neighbor (not only ±Y). */
    static boolean isHorizontalShell(MassBooleanComposition.CsgResult domain, int x, int y, int z) {
        if (domain == null || !domain.contains(x, y, z)) return false;
        return !domain.contains(x - 1, y, z) || !domain.contains(x + 1, y, z)
                || !domain.contains(x, y, z - 1) || !domain.contains(x, y, z + 1);
    }

    /**
     * Vertical wall shell whose missing neighbor matches the contact outward normal
     * (wall → exterior / roof). Prevents interior faces from counting as abutment.
     */
    static boolean isOutwardHorizontalShell(
            MassBooleanComposition.CsgResult domain, int x, int y, int z, int outwardDx, int outwardDz
    ) {
        if (!isHorizontalShell(domain, x, y, z)) return false;
        if (outwardDx == 0 && outwardDz == 0) return false;
        return !domain.contains(x + outwardDx, y, z + outwardDz);
    }

    private static Set<Long> carveKeySet(MassBooleanComposition.CsgResult domain) {
        if (domain == null || domain.carveVoids().isEmpty()) return Set.of();
        HashSet<Long> out = new HashSet<>(domain.carveVoids().size() * 2);
        for (var v : domain.carveVoids()) {
            if (v != null && MassBooleanComposition.inPackRange3(v.x(), v.y(), v.z())) {
                out.add(MassBooleanComposition.pack3(v.x(), v.y(), v.z()));
            }
        }
        return out;
    }

    private static int normalKey(int dx, int dz) {
        return (dx + 1) * 3 + (dz + 1);
    }

    private static int contactTotal(Map<Integer, FragAccum> byNormal) {
        int n = 0;
        for (FragAccum a : byNormal.values()) n += a.wall.size();
        return n;
    }

    private static final class FragAccum {
        final int ndx, ndz;
        final LinkedHashSet<Long> wall = new LinkedHashSet<>();
        final LinkedHashSet<Long> roofAdj = new LinkedHashSet<>();
        final LinkedHashSet<Long> interior = new LinkedHashSet<>();
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;

        FragAccum(int ndx, int ndz) {
            this.ndx = ndx;
            this.ndz = ndz;
        }
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
