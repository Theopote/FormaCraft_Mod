package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Actual exterior wall-contact extraction for high/low roofs (Phase 02.4.2.3-C).
 * <p>
 * Uses authoritative mass domains from {@link BuildingGeometryContext} /
 * {@link SpatialDomainQuery}. Never invents a solid wall from AABB alone.
 * Read-only — does not modify patches. Classification: GEOMETRY.
 */
public final class RoofWallContact {
    private RoofWallContact() {}

    public static final int MAX_CONTACT_CELLS = 50_000;
    public static final int MAX_PROBE_CELLS = 200_000;

    public enum Completeness {
        COMPLETE,
        BUDGET_EXCEEDED,
        MISSING_WALL_DATA,
        PARTIAL
    }

    public enum ContactClass {
        ACTUAL_WALL,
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
     * @param roofId                 lower roof identity
     * @param roofHostId             roof host id
     * @param wallOwnerId            high wall / mass owner
     * @param outwardNormalDx        dominant outward normal X (−1/0/1)
     * @param outwardNormalDz        dominant outward normal Z
     * @param contactCells3d         exact 3D wall cells touched
     * @param exteriorAdjacentCells  exterior-side cells next to contact
     * @param interiorKeepOut        interior cells that must stay clear
     * @param protectedOpenings      opening / void cells intersecting contact
     * @param minContactY            inclusive vertical interval
     * @param maxContactY            inclusive vertical interval
     * @param contactClass           primary classification
     * @param completeness           data completeness
     */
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
            int minContactY,
            int maxContactY,
            ContactClass contactClass,
            Completeness completeness
    ) {
        public Evidence {
            roofId = roofId == null ? "" : roofId.trim();
            roofHostId = roofHostId == null ? "" : roofHostId.trim();
            wallOwnerId = wallOwnerId == null ? "" : wallOwnerId.trim();
            contactCells3d = contactCells3d == null ? Set.of() : Set.copyOf(contactCells3d);
            exteriorAdjacentCells = exteriorAdjacentCells == null ? Set.of() : Set.copyOf(exteriorAdjacentCells);
            interiorKeepOut = interiorKeepOut == null ? Set.of() : Set.copyOf(interiorKeepOut);
            protectedOpenings = protectedOpenings == null ? Set.of() : Set.copyOf(protectedOpenings);
            contactClass = contactClass == null ? ContactClass.UNKNOWN : contactClass;
            completeness = completeness == null ? Completeness.COMPLETE : completeness;
        }

        public static Evidence empty() {
            return new Evidence("", "", "", 0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE, ContactClass.NONE, Completeness.COMPLETE);
        }

        public boolean hasActualContact() {
            return contactClass == ContactClass.ACTUAL_WALL
                    && !contactCells3d.isEmpty();
        }

        public boolean projectionTouchOnly() {
            return contactClass == ContactClass.PROJECTION_ONLY;
        }

        public boolean hasOpeningConflict() {
            return contactClass == ContactClass.OPENING_CONFLICT
                    || !protectedOpenings.isEmpty();
        }

        public boolean roofInvadesInterior() {
            return contactClass == ContactClass.ROOF_INVADES_INTERIOR
                    || contactClass == ContactClass.ROOF_INVADES_WALL;
        }
    }

    /**
     * Extract contact between a roof surface edge and a high host exterior wall.
     */
    public static Evidence extract(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Vec3i highHostSlot
    ) {
        if (roof == null || highHost == null) {
            return new Evidence(
                    roof == null ? "" : roof.roofId(),
                    roof == null ? "" : roof.hostId(),
                    "",
                    0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.UNKNOWN, Completeness.MISSING_WALL_DATA);
        }
        MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(highHost);
        BuildingGeometryContext.Entry entry = BuildingGeometryContext.getOrResolve(highHost);
        if (domain == null || (entry != null && entry.isFailedCsg())) {
            return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                    0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.UNKNOWN, Completeness.MISSING_WALL_DATA);
        }
        if (domain.isEmpty() || (entry != null
                && entry.status() == BuildingGeometryContext.DomainStatus.VALID_EMPTY)) {
            return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                    0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.NONE, Completeness.MISSING_WALL_DATA);
        }

        Vec3i origin = SpatialDomainQuery.originPlan(highHost, highHostSlot);
        if (origin == null) origin = new Vec3i(0, 0, 0);

        Set<Long> roofFoot = roof.eaveFootprint().isEmpty()
                ? roof.footprintMask() : roof.eaveFootprint();
        if (roofFoot.isEmpty()) roofFoot = roof.intendedFootprint();
        if (roofFoot.isEmpty()) {
            return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                    0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    ContactClass.NONE, Completeness.COMPLETE);
        }

        LinkedHashSet<Long> hostFootLocal = new LinkedHashSet<>();
        for (var v : domain.voxels()) {
            if (v == null) continue;
            if (MassBooleanComposition.inPackRange2(v.x(), v.z())) {
                hostFootLocal.add(MassBooleanComposition.pack2(v.x(), v.z()));
            }
            if (hostFootLocal.size() > MAX_PROBE_CELLS) {
                return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                        0, 0, Set.of(), Set.of(), Set.of(), Set.of(),
                        Integer.MAX_VALUE, Integer.MIN_VALUE,
                        ContactClass.UNKNOWN, Completeness.BUDGET_EXCEEDED);
            }
        }

        LinkedHashSet<Long> contact3d = new LinkedHashSet<>();
        LinkedHashSet<Long> exteriorAdj = new LinkedHashSet<>();
        LinkedHashSet<Long> interiorKeep = new LinkedHashSet<>();
        LinkedHashSet<Long> openings = new LinkedHashSet<>();
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int[] normalVotes = new int[4]; // +X,-X,+Z,-Z
        int probes = 0;
        boolean projectionTouch = false;
        boolean invadeInterior = false;
        boolean invadeWall = false;
        boolean cantilever = false;

        int attachY = roof.attachmentY();
        Map<Long, Integer> heights = roof.surfaceHeightByXz();

        for (long xz : roofFoot) {
            if (++probes > MAX_PROBE_CELLS) {
                return budget(roof, highHost, contact3d, exteriorAdj, interiorKeep, openings, minY, maxY);
            }
            int px = MassBooleanComposition.unpackX(xz);
            int pz = MassBooleanComposition.unpackZ(xz);
            Integer h = heights.get(xz);
            int yLo = attachY;
            int yHi = h == null ? attachY : Math.max(attachY, h);

            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int di = 0; di < dirs.length; di++) {
                int nx = px + dirs[di][0];
                int nz = pz + dirs[di][1];
                int lx = nx - origin.x();
                int lz = nz - origin.z();
                // Projection adjacency to host footprint (any Y).
                if (!MassBooleanComposition.inPackRange2(lx, lz)
                        || !hostFootLocal.contains(MassBooleanComposition.pack2(lx, lz))) {
                    continue;
                }
                projectionTouch = true;

                for (int y = yLo; y <= yHi; y++) {
                    if (contact3d.size() >= MAX_CONTACT_CELLS) {
                        return budget(roof, highHost, contact3d, exteriorAdj, interiorKeep, openings, minY, maxY);
                    }
                    int ly = y - origin.y();
                    if (!MassBooleanComposition.inPackRange3(lx, ly, lz)) continue;

                    // Opening / protected void on the contact face wins over solid-wall claims.
                    if (ProtectedVoidIndex.isProtected(nx, y, nz)
                            || isCarveVoid(domain, lx, ly, lz)) {
                        openings.add(MassBooleanComposition.pack3(nx, y, nz));
                        continue;
                    }
                    // Also treat protected cells on the roof-side abutment column as conflicts.
                    if (ProtectedVoidIndex.isProtected(px, y, pz)) {
                        openings.add(MassBooleanComposition.pack3(px, y, pz));
                        continue;
                    }

                    var role = SpatialDomainQuery.classify(
                            highHost, highHostSlot, nx, y, nz, null);
                    if (role == SpatialDomainQuery.CellRole.UNKNOWN) {
                        // No authoritative shell — do not invent solid wall.
                        continue;
                    }
                    if (role == SpatialDomainQuery.CellRole.PROTECTED_VOID
                            || role == SpatialDomainQuery.CellRole.CARVE_VOID) {
                        openings.add(MassBooleanComposition.pack3(nx, y, nz));
                        continue;
                    }
                    if (role == SpatialDomainQuery.CellRole.INTERIOR_AIR
                            || role == SpatialDomainQuery.CellRole.FLOOR) {
                        // Roof cell itself inside host?
                        int rlx = px - origin.x();
                        int rlz = pz - origin.z();
                        int rly = y - origin.y();
                        if (domain.contains(rlx, rly, rlz)
                                && SpatialDomainQuery.classify(highHost, highHostSlot, px, y, pz, null)
                                != SpatialDomainQuery.CellRole.EXTERIOR
                                && SpatialDomainQuery.classify(highHost, highHostSlot, px, y, pz, null)
                                != SpatialDomainQuery.CellRole.WALL_SHELL) {
                            invadeInterior = true;
                            interiorKeep.add(MassBooleanComposition.pack3(px, y, pz));
                        }
                        continue;
                    }
                    if (role == SpatialDomainQuery.CellRole.WALL_SHELL
                            || role == SpatialDomainQuery.CellRole.SOLID) {
                        // Actual wall face: exterior neighbor is roof cell side.
                        long wallKey = MassBooleanComposition.pack3(nx, y, nz);
                        contact3d.add(wallKey);
                        exteriorAdj.add(MassBooleanComposition.pack3(px, y, pz));
                        // Keep-out one step into interior along normal.
                        int ilx = lx + dirs[di][0];
                        int ilz = lz + dirs[di][1];
                        if (domain.contains(ilx, ly, ilz)) {
                            interiorKeep.add(MassBooleanComposition.pack3(
                                    nx + dirs[di][0], y, nz + dirs[di][1]));
                        }
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                        normalVotes[di]++;
                        // Roof overlapping the wall cell itself.
                        if (domain.contains(px - origin.x(), y - origin.y(), pz - origin.z())
                                && roofFoot.contains(xz)
                                && Math.abs(dirs[di][0]) + Math.abs(dirs[di][1]) == 1) {
                            if (heights.containsKey(xz) && heights.get(xz) >= y) {
                                // Overhang past shell into solid wall column.
                                if (role == SpatialDomainQuery.CellRole.SOLID) {
                                    invadeWall = true;
                                } else if (y == attachY) {
                                    cantilever = true;
                                }
                            }
                        }
                    }
                }
            }
        }

        ContactClass cls;
        Completeness comp = Completeness.COMPLETE;
        if (!openings.isEmpty()) {
            // Any protected/opening intersection at the abutment → conflict (even with wall hits).
            cls = ContactClass.OPENING_CONFLICT;
        } else if (invadeInterior) {
            cls = ContactClass.ROOF_INVADES_INTERIOR;
        } else if (invadeWall) {
            cls = ContactClass.ROOF_INVADES_WALL;
        } else if (!contact3d.isEmpty()) {
            cls = cantilever ? ContactClass.CANTILEVER_TOUCH : ContactClass.ACTUAL_WALL;
        } else if (projectionTouch) {
            cls = ContactClass.PROJECTION_ONLY;
        } else {
            cls = ContactClass.NONE;
        }

        int best = 0;
        int ndx = 0, ndz = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < 4; i++) {
            if (normalVotes[i] > best) {
                best = normalVotes[i];
                ndx = dirs[i][0];
                ndz = dirs[i][1];
            }
        }
        return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                ndx, ndz, contact3d, exteriorAdj, interiorKeep, openings,
                minY, maxY, cls, comp);
    }

    private static Evidence budget(
            RoofSurfaceQuery.Surface roof,
            Component highHost,
            Set<Long> contact3d,
            Set<Long> exteriorAdj,
            Set<Long> interiorKeep,
            Set<Long> openings,
            int minY,
            int maxY
    ) {
        return new Evidence(roof.roofId(), roof.hostId(), idOf(highHost),
                0, 0, contact3d, exteriorAdj, interiorKeep, openings,
                minY, maxY,
                contact3d.isEmpty() ? ContactClass.UNKNOWN : ContactClass.ACTUAL_WALL,
                Completeness.BUDGET_EXCEEDED);
    }

    private static boolean isCarveVoid(MassBooleanComposition.CsgResult domain, int lx, int ly, int lz) {
        if (domain == null) return false;
        for (var v : domain.carveVoids()) {
            if (v.x() == lx && v.y() == ly && v.z() == lz) return true;
        }
        return false;
    }

    private static String idOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }
}
