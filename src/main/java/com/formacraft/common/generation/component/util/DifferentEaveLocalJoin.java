package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Local different-eave slope intersection + retained-roof execution (Phase 02.4.2.3-E/F/G).
 * <p>
 * First batch: two rectangular orthogonal gables. Construction requires true
 * {@link RoofSpatialRelation.Vertical#SURFACE_INTERSECTION} with discrete/crossing evidence —
 * never SURFACE_TOUCH / COINCIDENT / attachmentY alone / AABB alone.
 * <p>
 * Trim is 3D and sparse: only co-occupied Y voxels may be deleted (higher surface wins).
 * Continuous height-interval overlap without shared Y never authorizes trim. Equal-height
 * duplicates mark seam only — never roofId / rename-based material pick.
 * Classification: GEOMETRY. Does not authorize writes by Kind enum alone.
 */
public final class DifferentEaveLocalJoin {
    private DifferentEaveLocalJoin() {}

    public static final int MAX_LOCAL_BAND = 40_000;

    public enum Outcome {
        EXECUTABLE,
        UNSUPPORTED,
        VERTICAL_SEPARATION,
        TOUCH_ONLY,
        COINCIDENT_ONLY,
        EAVE_CONTACT_ONLY,
        MISSING_EVIDENCE
    }

    /**
     * @param localBand     xz columns examined for possible 3D conflict
     * @param seamXz        intersection / coplanar seam columns
     * @param trimCells3dA  pack3 cells of A authorized for deletion
     * @param trimCells3dB  pack3 cells of B authorized for deletion
     * @param seamCells3d   pack3 cells that participate in the join (grant candidates)
     */
    public record Plan(
            Outcome outcome,
            String detail,
            RoofSpatialRelation.Query relation,
            RoofSurfaceIntersection.Evidence evidence,
            RoofIntersectionCurves.CurveSet curves,
            Set<Long> overlapDomain,
            Set<Long> localBand,
            Set<Long> seamXz,
            Set<Long> trimCells3dA,
            Set<Long> trimCells3dB,
            Set<Long> seamCells3d,
            boolean retainOutsideA,
            boolean retainOutsideB
    ) {
        public Plan {
            detail = detail == null ? "" : detail;
            overlapDomain = overlapDomain == null ? Set.of() : Set.copyOf(overlapDomain);
            localBand = localBand == null ? Set.of() : Set.copyOf(localBand);
            seamXz = seamXz == null ? Set.of() : Set.copyOf(seamXz);
            trimCells3dA = trimCells3dA == null ? Set.of() : Set.copyOf(trimCells3dA);
            trimCells3dB = trimCells3dB == null ? Set.of() : Set.copyOf(trimCells3dB);
            seamCells3d = seamCells3d == null ? Set.of() : Set.copyOf(seamCells3d);
            evidence = evidence == null
                    ? new RoofSurfaceIntersection.Evidence(
                    Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), 0, 0,
                    RoofSurfaceIntersection.Kind.UNKNOWN)
                    : evidence;
            curves = curves == null
                    ? new RoofIntersectionCurves.CurveSet(
                    List.of(), RoofSurfaceIntersection.JoinClass.INVALID_OR_UNKNOWN)
                    : curves;
            outcome = outcome == null ? Outcome.MISSING_EVIDENCE : outcome;
        }

        public boolean executable() {
            return outcome == Outcome.EXECUTABLE && !localBand.isEmpty();
        }

        /** All 3D cells that may receive junction grants (seam ∪ trimmed). */
        public Set<Long> grantCells3d() {
            LinkedHashSet<Long> out = new LinkedHashSet<>(seamCells3d);
            out.addAll(trimCells3dA);
            out.addAll(trimCells3dB);
            return Set.copyOf(out);
        }
    }

    public static Plan analyze(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b
    ) {
        if (a == null || b == null || !a.hasHeights() || !b.hasHeights()) {
            return unsupported(Outcome.MISSING_EVIDENCE, "missing_surface_heights", null, null, null);
        }
        if (!a.authoritative() || !b.authoritative()) {
            return unsupported(Outcome.MISSING_EVIDENCE, "non_authoritative_surface", null, null, null);
        }
        if (!a.aabbTouches(b) && !footprintsOverlap(a, b)) {
            return unsupported(Outcome.UNSUPPORTED, "no_footprint_adjacency", null, null, null);
        }

        RoofSpatialRelation.Query rr = RoofSpatialRelation.classify(a, b);
        if (rr.completeness() == RoofSpatialRelation.Completeness.BUDGET_EXCEEDED) {
            return unsupported(Outcome.UNSUPPORTED, "pair_budget_exceeded", rr, null, null);
        }
        if (rr.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION) {
            return unsupported(Outcome.VERTICAL_SEPARATION, "vertical_separation", rr, null, null);
        }
        if (rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH) {
            return unsupported(Outcome.TOUCH_ONLY, "surface_touch_no_trim", rr, rr.intersection(), null);
        }
        if (rr.vertical() == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
            return unsupported(Outcome.COINCIDENT_ONLY, "coincident_no_slope_trim", rr, rr.intersection(), null);
        }
        if (rr.vertical() != RoofSpatialRelation.Vertical.SURFACE_INTERSECTION) {
            var h = rr.horizontal();
            if (h == RoofSpatialRelation.Horizontal.EDGE_TOUCH
                    || h == RoofSpatialRelation.Horizontal.CORNER_TOUCH
                    || rr.eaveOnlyOverlap()) {
                return unsupported(Outcome.EAVE_CONTACT_ONLY, "eave_contact_no_trim", rr, null, null);
            }
            return unsupported(Outcome.UNSUPPORTED, "no_surface_intersection:" + rr.vertical(), rr, null, null);
        }

        Set<Long> overlap = new LinkedHashSet<>(rr.overlapCore());
        if (overlap.isEmpty()) overlap = new LinkedHashSet<>(rr.overlapEave());
        if (overlap.isEmpty()) {
            overlap = intersectKeys(
                    a.surfaceHeightByXz().keySet(), b.surfaceHeightByXz().keySet());
        }
        if (overlap.isEmpty()) {
            return unsupported(Outcome.MISSING_EVIDENCE, "empty_overlap_domain", rr, null, null);
        }
        if (overlap.size() > RoofSurfaceIntersection.MAX_OVERLAP_CELLS) {
            return unsupported(Outcome.UNSUPPORTED, "overlap_budget", rr, null, null);
        }

        RoofSurfaceIntersection.Evidence evidence = rr.intersection();
        if (evidence == null || evidence.isEmpty() || !evidence.intersects()) {
            evidence = RoofSurfaceIntersection.analyze(a, b, overlap);
        }
        if (evidence == null || !evidence.intersects()) {
            return unsupported(Outcome.MISSING_EVIDENCE,
                    "no_crossing_or_discrete_intersect", rr, evidence, null);
        }
        if (!hasContinuousIntersectionEvidence(evidence)) {
            return unsupported(Outcome.MISSING_EVIDENCE,
                    "no_continuous_intersection_curve", rr, evidence, null);
        }

        RoofIntersectionCurves.CurveSet curves =
                RoofIntersectionCurves.fromEvidence(a, b, evidence);
        Set<Long> seam = new LinkedHashSet<>(evidence.discreteIntersectCells());
        seam.addAll(evidence.coplanarCells());
        for (var c : evidence.crossingEdges()) {
            seam.add(c.cellA());
            seam.add(c.cellB());
        }
        for (Set<Long> seg : evidence.segments()) {
            seam.addAll(seg);
        }

        Set<Long> localBand = dilate(seam, 1);
        localBand.retainAll(overlap);
        if (localBand.isEmpty()) {
            localBand = new LinkedHashSet<>(seam);
            localBand.retainAll(overlap);
        }
        if (localBand.isEmpty() || localBand.size() > MAX_LOCAL_BAND) {
            return unsupported(Outcome.UNSUPPORTED,
                    localBand.isEmpty() ? "empty_local_band" : "local_band_budget",
                    rr, evidence, curves);
        }

        TrimSets trim = buildTrimSets(a, b, localBand, seam);
        if (trim.seamCells3d.isEmpty() && trim.trimA.isEmpty() && trim.trimB.isEmpty()) {
            return unsupported(Outcome.MISSING_EVIDENCE,
                    "no_3d_conflict_cells_in_band", rr, evidence, curves);
        }

        return new Plan(
                Outcome.EXECUTABLE,
                "local_band=" + localBand.size()
                        + " seam3d=" + trim.seamCells3d.size()
                        + " trimA=" + trim.trimA.size()
                        + " trimB=" + trim.trimB.size(),
                rr,
                evidence,
                curves,
                overlap,
                localBand,
                seam,
                trim.trimA,
                trim.trimB,
                trim.seamCells3d,
                true,
                true);
    }

    /**
     * Apply 3D retained trim: delete only {@link Plan#trimCells3dA()} / {@link Plan#trimCells3dB()}.
     * Outside those exact cells, both roofs keep PLACE voxels (including vertically separated
     * cells that share an XZ column with the local band).
     */
    public static RoofCompositionTrim.TrimResult applyRetainedTrim(
            Plan plan,
            List<BlockPatch> patchesA,
            List<BlockPatch> patchesB,
            String writerA,
            String writerB,
            RoofSurfaceQuery.Surface surfaceA,
            RoofSurfaceQuery.Surface surfaceB,
            Map<String, Set<BlockPos>> roofRolesByWriter
    ) {
        if (plan == null || !plan.executable()) {
            return keepAll(patchesA, patchesB, writerA, writerB);
        }
        Map<BlockPos, BlockPatch> foldA = RoofSurfaceQuery.foldPatches(
                patchesA == null ? List.of() : patchesA);
        Map<BlockPos, BlockPatch> foldB = RoofSurfaceQuery.foldPatches(
                patchesB == null ? List.of() : patchesB);

        List<BlockPatch> out = new ArrayList<>();
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>();
        emitKept3d(foldA, writerA, plan.trimCells3dA(), roofRolesByWriter, surfaceA,
                out, byWriter, cellWriter);
        emitKept3d(foldB, writerB, plan.trimCells3dB(), roofRolesByWriter, surfaceB,
                out, byWriter, cellWriter);
        return new RoofCompositionTrim.TrimResult(out, byWriter, cellWriter);
    }

    private static void emitKept3d(
            Map<BlockPos, BlockPatch> folded,
            String writer,
            Set<Long> trim3d,
            Map<String, Set<BlockPos>> roofRolesByWriter,
            RoofSurfaceQuery.Surface surface,
            List<BlockPatch> out,
            Map<String, List<BlockPatch>> byWriter,
            Map<BlockPos, String> cellWriter
    ) {
        Set<BlockPos> roles = roofRolesByWriter == null ? null : roofRolesByWriter.get(writer);
        for (var e : folded.entrySet()) {
            BlockPos pos = e.getKey();
            BlockPatch patch = e.getValue();
            if (!MassBooleanComposition.inPackRange3(pos.getX(), pos.getY(), pos.getZ())) {
                accept(out, byWriter, cellWriter, writer, pos, patch);
                continue;
            }
            long key = MassBooleanComposition.pack3(pos.getX(), pos.getY(), pos.getZ());
            if (trim3d.contains(key)) {
                // Empty roles must NOT authorize every PLACE as slope trim (Task0).
                if (!isAuthorizedRoofSlopeCell(pos, roles, surface)) {
                    accept(out, byWriter, cellWriter, writer, pos, patch);
                    continue;
                }
                continue; // authorized 3D trim
            }
            accept(out, byWriter, cellWriter, writer, pos, patch);
        }
    }

    /**
     * Trim authorization: non-empty roof roles win; empty/null roles only allow cells that
     * sit on the authoritative surface occupancy (never whole-component PLACE).
     */
    public static boolean isAuthorizedRoofSlopeCell(
            BlockPos pos,
            Set<BlockPos> roles,
            RoofSurfaceQuery.Surface surface
    ) {
        if (pos == null) return false;
        if (roles != null && !roles.isEmpty()) {
            return roles.contains(pos);
        }
        if (surface == null) return false;
        if (!MassBooleanComposition.inPackRange2(pos.getX(), pos.getZ())) return false;
        long xz = MassBooleanComposition.pack2(pos.getX(), pos.getZ());
        Set<Integer> occ = surface.occupiedYsAt(xz);
        if (occ != null && !occ.isEmpty()) {
            return occ.contains(pos.getY());
        }
        Integer h = surface.heightAt(xz);
        if (h == null) return false;
        Integer minY = surface.minYAt(xz);
        int floor = minY != null ? minY : h - Math.max(0, surface.thickness() - 1);
        return pos.getY() >= floor && pos.getY() <= h;
    }

    public record TrimSets(Set<Long> trimA, Set<Long> trimB, Set<Long> seamCells3d) {
        public TrimSets {
            trimA = trimA == null ? Set.of() : Set.copyOf(trimA);
            trimB = trimB == null ? Set.of() : Set.copyOf(trimB);
            seamCells3d = seamCells3d == null ? Set.of() : Set.copyOf(seamCells3d);
        }
    }

    /**
     * Build exact 3D trim/seam cells from <b>sparse occupancy</b>, not continuous height ranges.
     * <ul>
     *   <li>Co-occupied Y (actual duplicate voxel): trim loser by surface height; equal height →
     *       seam only (no roofId / rename-sensitive material pick).</li>
     *   <li>Adjacent Y (±1): seam contact only — no delete.</li>
     *   <li>Interval overlap without shared Y: no trim (sparse counter-example).</li>
     * </ul>
     */
    public static TrimSets buildTrimSets(
            RoofSurfaceQuery.Surface a,
            RoofSurfaceQuery.Surface b,
            Set<Long> localBand,
            Set<Long> seamXz
    ) {
        LinkedHashSet<Long> trimA = new LinkedHashSet<>();
        LinkedHashSet<Long> trimB = new LinkedHashSet<>();
        LinkedHashSet<Long> seam3d = new LinkedHashSet<>();
        for (long xz : localBand == null ? Set.<Long>of() : localBand) {
            IntRange ra = occupiedRange(a, xz);
            IntRange rb = occupiedRange(b, xz);
            if (ra == null || rb == null) continue;
            Integer ha = a.heightAt(xz);
            Integer hb = b.heightAt(xz);
            if (ha == null || hb == null) continue;

            Set<Integer> occA = occupiedYsSparse(a, xz, ra);
            Set<Integer> occB = occupiedYsSparse(b, xz, rb);
            if (occA.isEmpty() || occB.isEmpty()) continue;

            // 1) Actual duplicate voxels only for trim authorization.
            for (int y : occA) {
                if (!occB.contains(y)) continue;
                long k = pack3At(xz, y);
                if (k < 0) continue;
                seam3d.add(k);
                if (ha > hb) {
                    trimB.add(k);
                } else if (hb > ha) {
                    trimA.add(k);
                }
                // ha == hb: seam only — never pick by roofId / rename.
            }

            // 2) Adjacent contact (±1): seam evidence, no delete.
            for (int ya : occA) {
                if (occB.contains(ya - 1)) {
                    addPack(seam3d, seam3d, xz, ya);
                    addPack(seam3d, seam3d, xz, ya - 1);
                }
                if (occB.contains(ya + 1)) {
                    addPack(seam3d, seam3d, xz, ya);
                    addPack(seam3d, seam3d, xz, ya + 1);
                }
            }

            if (seamXz != null && seamXz.contains(xz)) {
                // Prefer shared Y if any; else mark higher surface top as seam probe.
                boolean marked = false;
                for (int y : occA) {
                    if (occB.contains(y)) {
                        addPack(seam3d, seam3d, xz, y);
                        marked = true;
                        break;
                    }
                }
                if (!marked) {
                    int ySeam = ha >= hb ? ha : hb;
                    addPack(seam3d, seam3d, xz, ySeam);
                }
            }
        }
        return new TrimSets(trimA, trimB, seam3d);
    }

    /** Sparse occupied Ys only — never expand to a continuous [min,max] fill. */
    private static Set<Integer> occupiedYsSparse(
            RoofSurfaceQuery.Surface s, long xz, IntRange range
    ) {
        Set<Integer> ys = s == null ? Set.of() : s.occupiedYsAt(xz);
        if (ys != null && !ys.isEmpty()) return ys;
        // Fallback when occupancy map missing: thickness band under surface height only.
        if (s == null || range == null) return Set.of();
        Integer h = s.heightAt(xz);
        if (h == null) return Set.of();
        LinkedHashSet<Integer> out = new LinkedHashSet<>();
        int thick = Math.max(1, s.thickness());
        for (int i = 0; i < thick; i++) {
            out.add(h - i);
        }
        return out;
    }

    private static long pack3At(long xz, int y) {
        int x = MassBooleanComposition.unpackX(xz);
        int z = MassBooleanComposition.unpackZ(xz);
        if (!MassBooleanComposition.inPackRange3(x, y, z)) return -1L;
        return MassBooleanComposition.pack3(x, y, z);
    }

    private static void addPack(Set<Long> target, Set<Long> seam, long xz, int y) {
        int x = MassBooleanComposition.unpackX(xz);
        int z = MassBooleanComposition.unpackZ(xz);
        if (!MassBooleanComposition.inPackRange3(x, y, z)) return;
        long k = MassBooleanComposition.pack3(x, y, z);
        target.add(k);
        seam.add(k);
    }

    private record IntRange(int min, int max) {}

    static IntRange occupiedRange(RoofSurfaceQuery.Surface s, long xz) {
        if (s == null) return null;
        Set<Integer> ys = s.occupiedYsAt(xz);
        if (ys != null && !ys.isEmpty()) {
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            for (int y : ys) {
                if (y < min) min = y;
                if (y > max) max = y;
            }
            return new IntRange(min, max);
        }
        Integer hi = s.heightAt(xz);
        if (hi == null) return null;
        Integer minY = s.minYAt(xz);
        int floor = minY != null ? minY : hi - Math.max(0, s.thickness() - 1);
        return new IntRange(Math.min(floor, hi), Math.max(floor, hi));
    }

    /**
     * Require either ≥2 crossing edges, or a segment/discrete set spanning ≥2 adjacent XZ cells.
     */
    static boolean hasContinuousIntersectionEvidence(RoofSurfaceIntersection.Evidence evidence) {
        if (evidence == null) return false;
        if (evidence.crossingEdges().size() >= 2) return true;
        LinkedHashSet<Long> cells = new LinkedHashSet<>(evidence.discreteIntersectCells());
        cells.addAll(evidence.coplanarCells());
        for (var c : evidence.crossingEdges()) {
            cells.add(c.cellA());
            cells.add(c.cellB());
        }
        for (Set<Long> seg : evidence.segments()) {
            cells.addAll(seg);
        }
        if (cells.size() < 2) return false;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                long n = MassBooleanComposition.pack2(x + d[0], z + d[1]);
                if (cells.contains(n)) return true;
            }
        }
        return false;
    }

    private static RoofCompositionTrim.TrimResult keepAll(
            List<BlockPatch> a, List<BlockPatch> b, String wa, String wb
    ) {
        List<BlockPatch> out = new ArrayList<>();
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>();
        for (BlockPatch p : a == null ? List.<BlockPatch>of() : a) {
            if (p == null) continue;
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            accept(out, byWriter, cellWriter, wa, pos, p);
        }
        for (BlockPatch p : b == null ? List.<BlockPatch>of() : b) {
            if (p == null) continue;
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            accept(out, byWriter, cellWriter, wb, pos, p);
        }
        return new RoofCompositionTrim.TrimResult(out, byWriter, cellWriter);
    }

    private static void accept(
            List<BlockPatch> out,
            Map<String, List<BlockPatch>> byWriter,
            Map<BlockPos, String> cellWriter,
            String writer,
            BlockPos pos,
            BlockPatch patch
    ) {
        // Deterministic merge: first writer wins on duplicate keys outside trim.
        if (cellWriter.containsKey(pos)) return;
        out.add(patch);
        byWriter.computeIfAbsent(writer, k -> new ArrayList<>()).add(patch);
        cellWriter.put(pos, writer);
    }

    private static Plan unsupported(
            Outcome outcome,
            String detail,
            RoofSpatialRelation.Query rr,
            RoofSurfaceIntersection.Evidence evidence,
            RoofIntersectionCurves.CurveSet curves
    ) {
        return new Plan(outcome, detail, rr, evidence, curves,
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), true, true);
    }

    private static Set<Long> dilate(Set<Long> seeds, int radius) {
        LinkedHashSet<Long> out = new LinkedHashSet<>(seeds == null ? Set.of() : seeds);
        if (radius <= 0 || seeds == null || seeds.isEmpty()) return out;
        LinkedHashSet<Long> frontier = new LinkedHashSet<>(seeds);
        for (int r = 0; r < radius; r++) {
            LinkedHashSet<Long> next = new LinkedHashSet<>();
            for (long k : frontier) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = x + d[0];
                    int nz = z + d[1];
                    if (!MassBooleanComposition.inPackRange2(nx, nz)) continue;
                    long nk = MassBooleanComposition.pack2(nx, nz);
                    if (out.add(nk)) next.add(nk);
                }
            }
            frontier = next;
            if (frontier.isEmpty()) break;
        }
        return out;
    }

    private static Set<Long> intersectKeys(Set<Long> a, Set<Long> b) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        if (a == null || b == null) return out;
        Set<Long> smaller = a.size() <= b.size() ? a : b;
        Set<Long> larger = a.size() <= b.size() ? b : a;
        for (long k : smaller) {
            if (larger.contains(k)) out.add(k);
        }
        return out;
    }

    private static boolean footprintsOverlap(RoofSurfaceQuery.Surface a, RoofSurfaceQuery.Surface b) {
        return a.maxX() >= b.minX() && b.maxX() >= a.minX()
                && a.maxZ() >= b.minZ() && b.maxZ() >= a.minZ();
    }
}
