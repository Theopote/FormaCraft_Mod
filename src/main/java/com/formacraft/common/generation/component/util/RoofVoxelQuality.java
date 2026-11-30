package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Roof voxel quality checks (Phase 02.4.1 Hardening Task F).
 * Host-attachment and XZ coverage — not engineering mechanics or block-name guessing.
 */
public final class RoofVoxelQuality {
    private RoofVoxelQuality() {}

    public record Report(
            int placeCount,
            int floatingCells,
            int holeSuspects,
            boolean symmetricXz,
            Set<String> materialRolesSeen,
            int detachedClusters,
            int coverageHoles,
            boolean symmetricX,
            boolean symmetricZ
    ) {
        public Report(int placeCount, int floatingCells, int holeSuspects, boolean symmetricXz,
                      Set<String> materialRolesSeen) {
            this(placeCount, floatingCells, holeSuspects, symmetricXz, materialRolesSeen,
                    floatingCells > 0 ? 1 : 0, holeSuspects, symmetricXz, false);
        }
    }

    /** Legacy AABB inspect retained for callers. */
    public static Report inspect(List<BlockPatch> roofPatches, int minX, int maxX, int minZ, int maxZ) {
        return inspectRoof(roofPatches, null, null);
    }

    public static Report inspectRoof(
            List<BlockPatch> roofPatches, Set<Long> expectedPack2, String roofType
    ) {
        return inspectRoof(roofPatches, expectedPack2, roofType, null, Integer.MIN_VALUE);
    }

    /**
     * @param expectedPack2    optional local pack2 XZ coverage (openings already removed)
     * @param hostSupportPack2 host top XZ (host-local or same frame as patches); when null,
     *                         attachment falls back to expectedPack2 at supportY only
     * @param supportY         host attach plane Y in patch frame; {@link Integer#MIN_VALUE} = unknown
     */
    public static Report inspectRoof(
            List<BlockPatch> roofPatches,
            Set<Long> expectedPack2,
            String roofType,
            Set<Long> hostSupportPack2,
            int supportY
    ) {
        Map<Vec3i, String> places = foldOccupancy(roofPatches);
        Set<String> roles = new HashSet<>();
        for (String block : places.values()) roles.add(roleFromSemantics(block));

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Vec3i p : places.keySet()) {
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minZ = Math.min(minZ, p.z());
            maxZ = Math.max(maxZ, p.z());
        }
        if (places.isEmpty()) {
            return new Report(0, 0, 0, true, roles, 0, 0, true, true);
        }

        Set<Long> supportXz = hostSupportPack2 != null && !hostSupportPack2.isEmpty()
                ? hostSupportPack2
                : expectedPack2;
        boolean haveSupportY = supportY != Integer.MIN_VALUE;

        // Attachment: flood from host support plane through roof voxels (6-connect +
        // diagonal step neighbors). Legal stepped slopes stay attached; islands float.
        Set<Vec3i> anchored = haveSupportY
                ? anchoredRoofCells(places.keySet(), supportXz, supportY)
                : places.keySet();
        List<Set<Vec3i>> clusters = clusters6(places.keySet());
        int detached = 0;
        int floatingCells = 0;
        for (Set<Vec3i> cluster : clusters) {
            boolean attached = false;
            for (Vec3i p : cluster) {
                if (anchored.contains(p)) {
                    attached = true;
                    break;
                }
            }
            if (!attached) {
                detached++;
                floatingCells += cluster.size();
            }
        }

        // Coverage holes: expected XZ without any roof PLACE column (ignore openings already removed).
        int holes = 0;
        if (expectedPack2 != null && !expectedPack2.isEmpty()) {
            Set<Long> covered = new HashSet<>();
            for (Vec3i p : places.keySet()) {
                if (MassBooleanComposition.inPackRange2(p.x(), p.z())) {
                    covered.add(MassBooleanComposition.pack2(p.x(), p.z()));
                }
            }
            for (long xz : expectedPack2) {
                if (!covered.contains(xz)) holes++;
            }
        }

        RoofTypeKind kind = parseType(roofType);
        boolean symX = true;
        boolean symZ = true;
        if (kind == RoofTypeKind.SHED) {
            symX = true;
            symZ = true; // not required — report true to avoid false fails
        } else if (kind == RoofTypeKind.GABLE || kind == RoofTypeKind.DOUBLE_GABLE
                || kind == RoofTypeKind.GAMBREL || kind == RoofTypeKind.SALTBOX) {
            // One primary symmetry axis — check both, require at least one.
            symX = mirrorX(places, minX, maxX);
            symZ = mirrorZ(places, minZ, maxZ);
            if (!symX && !symZ) { /* keep both false */ }
            else if (symX || symZ) {
                // Accept partial
            }
        } else if (kind == RoofTypeKind.PYRAMID || kind == RoofTypeKind.HIP
                || kind == RoofTypeKind.CONE || kind == RoofTypeKind.DOME) {
            symX = mirrorX(places, minX, maxX);
            symZ = mirrorZ(places, minZ, maxZ);
        } else {
            symX = mirrorX(places, minX, maxX);
            symZ = false;
        }

        boolean symLegacy = symX;
        return new Report(places.size(), floatingCells, holes, symLegacy, roles,
                detached, holes, symX, symZ);
    }

    private static Map<Vec3i, String> foldOccupancy(List<BlockPatch> roofPatches) {
        Map<Vec3i, String> places = new HashMap<>();
        if (roofPatches == null) return places;
        for (BlockPatch p : roofPatches) {
            if (p == null) continue;
            Vec3i key = new Vec3i(p.dx(), p.dy(), p.dz());
            if (BlockPatch.REMOVE.equals(p.action())) {
                places.remove(key);
                continue;
            }
            if (!BlockPatch.PLACE.equals(p.action())) continue;
            places.put(key, p.targetBlock());
        }
        return places;
    }

    private static boolean hasLowerNeighbor(Map<Vec3i, String> places, Vec3i p) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                Vec3i n = new Vec3i(p.x() + dx, p.y() - 1, p.z() + dz);
                if (places.containsKey(n)) return true;
            }
        }
        return false;
    }

    /**
     * Cells reachable from the host support interface through the roof volume.
     * <p>
     * Seed rule (GEOMETRY, 02.4.2.2-A Task G):
     * <ol>
     *   <li>Seed every roof voxel in the attach plane band {@code [supportY, supportY+1]}
     *       (overhung cone/pavilion rims often sit outside the host XZ while host
     *       columns jump above the plane).</li>
     *   <li>Flood through the roof volume (6-face + stepped diagonal).</li>
     *   <li>When {@code supportXz} is known, re-flood from cells on/face-adjacent to
     *       the host support through the stepped graph so diagonal slopes stay
     *       attached; distant same-Y islands that never meet the host are rejected.</li>
     * </ol>
     */
    private static Set<Vec3i> anchoredRoofCells(
            Set<Vec3i> places, Set<Long> supportXz, int supportY
    ) {
        Set<Vec3i> placeSet = places == null ? Set.of() : places;
        Set<Vec3i> reached = new HashSet<>();
        ArrayList<Vec3i> queue = new ArrayList<>();
        for (Vec3i p : placeSet) {
            if (p.y() < supportY || p.y() > supportY + 1) continue;
            if (reached.add(p)) queue.add(p);
        }
        while (!queue.isEmpty()) {
            Vec3i c = queue.removeLast();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        // Allow face neighbors always; diagonal only for stepped Δy≠0.
                        int manhattan = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (manhattan > 1 && dy == 0) continue;
                        if (manhattan > 2) continue;
                        Vec3i n = new Vec3i(c.x() + dx, c.y() + dy, c.z() + dz);
                        if (!placeSet.contains(n) || !reached.add(n)) continue;
                        queue.add(n);
                    }
                }
            }
        }
        boolean haveSupportXz = supportXz != null && !supportXz.isEmpty();
        if (!haveSupportXz || reached.isEmpty()) {
            return reached;
        }
        // Keep only cells that can reach a host-support column through the same
        // stepped flood graph (not 6-face clusters — that would drop diagonal slopes).
        // Distant same-Y islands never meet support XZ and are excluded.
        Set<Vec3i> roots = new HashSet<>();
        for (Vec3i p : reached) {
            if (isSupportSeedColumn(p.x(), p.z(), supportXz)) {
                roots.add(p);
            }
        }
        if (roots.isEmpty()) {
            return Set.of();
        }
        return floodThrough(reached, roots);
    }

    /** Flood within {@code universe} starting from {@code seeds}, same neighbor rule as attachment. */
    private static Set<Vec3i> floodThrough(Set<Vec3i> universe, Set<Vec3i> seeds) {
        Set<Vec3i> out = new HashSet<>();
        ArrayList<Vec3i> queue = new ArrayList<>();
        for (Vec3i s : seeds) {
            if (universe.contains(s) && out.add(s)) queue.add(s);
        }
        while (!queue.isEmpty()) {
            Vec3i c = queue.remove(queue.size() - 1);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int manhattan = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                        if (manhattan > 1 && dy == 0) continue;
                        if (manhattan > 2) continue;
                        Vec3i n = new Vec3i(c.x() + dx, c.y() + dy, c.z() + dz);
                        if (!universe.contains(n) || !out.add(n)) continue;
                        queue.add(n);
                    }
                }
            }
        }
        return out;
    }

    /** On support XZ or face-adjacent (axis neighbors) to a support column. */
    private static boolean isSupportSeedColumn(int x, int z, Set<Long> supportXz) {
        if (MassBooleanComposition.inPackRange2(x, z)
                && supportXz.contains(MassBooleanComposition.pack2(x, z))) {
            return true;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (Math.abs(dx) + Math.abs(dz) != 1) continue; // face only
                int nx = x + dx;
                int nz = z + dz;
                if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                if (supportXz.contains(MassBooleanComposition.pack2(nx, nz))) return true;
            }
        }
        return false;
    }

    private static List<Set<Vec3i>> clusters6(Set<Vec3i> cells) {
        Set<Vec3i> remaining = new HashSet<>(cells);
        List<Set<Vec3i>> out = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Vec3i start = remaining.iterator().next();
            Set<Vec3i> comp = new LinkedHashSet<>();
            ArrayList<Vec3i> q = new ArrayList<>();
            q.add(start);
            remaining.remove(start);
            while (!q.isEmpty()) {
                Vec3i c = q.removeLast();
                comp.add(c);
                for (Vec3i n : new Vec3i[]{
                        new Vec3i(c.x() + 1, c.y(), c.z()),
                        new Vec3i(c.x() - 1, c.y(), c.z()),
                        new Vec3i(c.x(), c.y() + 1, c.z()),
                        new Vec3i(c.x(), c.y() - 1, c.z()),
                        new Vec3i(c.x(), c.y(), c.z() + 1),
                        new Vec3i(c.x(), c.y(), c.z() - 1)
                }) {
                    if (remaining.remove(n)) q.add(n);
                }
            }
            out.add(comp);
        }
        return out;
    }

    private static boolean mirrorX(Map<Vec3i, String> places, int minX, int maxX) {
        if (maxX <= minX) return true;
        for (Vec3i p : places.keySet()) {
            int mirrorX = minX + maxX - p.x();
            if (!places.containsKey(new Vec3i(mirrorX, p.y(), p.z()))) return false;
        }
        return true;
    }

    private static boolean mirrorZ(Map<Vec3i, String> places, int minZ, int maxZ) {
        if (maxZ <= minZ) return true;
        for (Vec3i p : places.keySet()) {
            int mirrorZ = minZ + maxZ - p.z();
            if (!places.containsKey(new Vec3i(p.x(), p.y(), mirrorZ))) return false;
        }
        return true;
    }

    private static RoofTypeKind parseType(String roofType) {
        if (roofType == null || roofType.isBlank()) return null;
        return RoofTypeCatalog.parseExplicit(roofType).orElse(null);
    }

    /** Prefer semantic markers in blockstate comments / source tags; fallback unknown. */
    private static String roleFromSemantics(String block) {
        if (block == null) return "unknown";
        String s = block.toLowerCase(Locale.ROOT);
        if (s.contains("role=ridge") || s.contains("ridge")) return "RIDGE";
        if (s.contains("role=eave") || s.contains("eave")) return "EAVE";
        if (s.contains("role=gable")) return "GABLE";
        if (s.contains("role=roof") || s.contains("roof")) return "ROOF_SURFACE";
        return "ROOF_SURFACE";
    }
}
