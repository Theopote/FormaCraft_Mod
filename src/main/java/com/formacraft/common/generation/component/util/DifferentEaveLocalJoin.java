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
 * Local different-eave slope intersection + retained-roof execution (Phase 02.4.2.3-E3–E5).
 * <p>
 * First batch: two rectangular orthogonal gables. Construction requires true
 * {@link RoofSpatialRelation.Vertical#SURFACE_INTERSECTION} with discrete/crossing evidence —
 * never SURFACE_TOUCH / COINCIDENT / attachmentY alone / AABB alone.
 * <p>
 * Trim is confined to a local intersection band (curve dilation ∩ overlap). Non-seam
 * regions, materials, pitch, ridge, and eave outside that band stay unchanged.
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
     * @param localBand       xz columns where local upper-envelope cull may apply
     * @param seamXz          intersection / coplanar seam columns
     * @param retainOutsideA  true when A keeps all cells outside localBand
     * @param retainOutsideB  true when B keeps all cells outside localBand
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
            boolean retainOutsideA,
            boolean retainOutsideB
    ) {
        public Plan {
            detail = detail == null ? "" : detail;
            overlapDomain = overlapDomain == null ? Set.of() : Set.copyOf(overlapDomain);
            localBand = localBand == null ? Set.of() : Set.copyOf(localBand);
            seamXz = seamXz == null ? Set.of() : Set.copyOf(seamXz);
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
        // Cheap prefilter — refuse without AABB/adjacency.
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
            // Re-analyze on concrete overlap — Query may carry empty intersection for edge cases.
            evidence = RoofSurfaceIntersection.analyze(a, b, overlap);
        }
        if (evidence == null || !evidence.intersects()) {
            return unsupported(Outcome.MISSING_EVIDENCE,
                    "no_crossing_or_discrete_intersect", rr, evidence, null);
        }
        // One sample point is not enough to authorize the whole join region.
        int sampleCount = evidence.crossingEdges().size()
                + evidence.discreteIntersectCells().size();
        if (sampleCount < 2 && evidence.segments().stream().mapToInt(Set::size).sum() < 2) {
            return unsupported(Outcome.MISSING_EVIDENCE,
                    "insufficient_intersection_samples=" + sampleCount, rr, evidence, null);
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

        return new Plan(
                Outcome.EXECUTABLE,
                "local_intersection_band=" + localBand.size()
                        + " seam=" + seam.size()
                        + " crossings=" + evidence.crossingEdges().size(),
                rr,
                evidence,
                curves,
                overlap,
                localBand,
                seam,
                true,
                true);
    }

    /**
     * Apply local retained trim: outside {@code plan.localBand} keep all PLACE cells;
     * inside the band keep the locally higher writer's thickness column, cull the other.
     * Does not raise roofs or change pitch.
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

        Map<Long, int[]> cull = new LinkedHashMap<>();
        for (long xz : plan.localBand()) {
            Integer ha = surfaceA == null ? null : surfaceA.heightAt(xz);
            Integer hb = surfaceB == null ? null : surfaceB.heightAt(xz);
            if (ha == null && hb == null) continue;
            int winner; // 0=A 1=B
            int bestY;
            if (ha == null) {
                winner = 1;
                bestY = hb;
            } else if (hb == null) {
                winner = 0;
                bestY = ha;
            } else if (ha >= hb) {
                winner = 0;
                bestY = ha;
            } else {
                winner = 1;
                bestY = hb;
            }
            RoofSurfaceQuery.Surface win = winner == 0 ? surfaceA : surfaceB;
            Integer minY = win == null ? null : win.minYAt(xz);
            int bandFloor = minY != null
                    ? minY
                    : bestY - Math.max(0, (win == null ? 1 : win.thickness()) - 1);
            cull.put(xz, new int[]{winner, bestY, bandFloor});
        }

        List<BlockPatch> out = new ArrayList<>();
        Map<String, List<BlockPatch>> byWriter = new LinkedHashMap<>();
        Map<BlockPos, String> cellWriter = new LinkedHashMap<>();
        emitKept(foldA, writerA, 0, cull, plan.localBand(),
                roofRolesByWriter, out, byWriter, cellWriter);
        emitKept(foldB, writerB, 1, cull, plan.localBand(),
                roofRolesByWriter, out, byWriter, cellWriter);
        return new RoofCompositionTrim.TrimResult(out, byWriter, cellWriter);
    }

    private static void emitKept(
            Map<BlockPos, BlockPatch> folded,
            String writer,
            int writerIndex,
            Map<Long, int[]> cull,
            Set<Long> localBand,
            Map<String, Set<BlockPos>> roofRolesByWriter,
            List<BlockPatch> out,
            Map<String, List<BlockPatch>> byWriter,
            Map<BlockPos, String> cellWriter
    ) {
        Set<BlockPos> roles = roofRolesByWriter == null ? null : roofRolesByWriter.get(writer);
        for (var e : folded.entrySet()) {
            BlockPos pos = e.getKey();
            BlockPatch patch = e.getValue();
            if (!MassBooleanComposition.inPackRange2(pos.getX(), pos.getZ())) {
                accept(out, byWriter, cellWriter, writer, pos, patch);
                continue;
            }
            long xz = MassBooleanComposition.pack2(pos.getX(), pos.getZ());
            if (!localBand.contains(xz)) {
                accept(out, byWriter, cellWriter, writer, pos, patch);
                continue;
            }
            int[] plan = cull.get(xz);
            if (plan == null || plan[0] == writerIndex) {
                accept(out, byWriter, cellWriter, writer, pos, patch);
                continue;
            }
            if (roles != null && !roles.isEmpty() && !roles.contains(pos)) {
                accept(out, byWriter, cellWriter, writer, pos, patch);
                continue;
            }
            // Cull loser cells at or below local winner surface (invade / duplicate).
            if (pos.getY() <= plan[1]) continue;
            accept(out, byWriter, cellWriter, writer, pos, patch);
        }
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
                Set.of(), Set.of(), Set.of(), true, true);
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
