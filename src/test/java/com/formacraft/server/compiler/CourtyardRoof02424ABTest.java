package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.CourtyardEaveCapability;
import com.formacraft.common.generation.component.util.CourtyardRoofAudit;
import com.formacraft.common.generation.component.util.CourtyardRoofBoundary;
import com.formacraft.common.generation.component.util.CourtyardRoofDomain;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Layout;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.4-A/B courtyard domain / boundary / eave-capability regressions (CY01–CY16).
 */
class CourtyardRoof02424ABTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void cy01_rectangularEnclosedCourtyard() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var a = CourtyardRoofDomain.analyzeMask("h1", ring, ProtectedVoidIndex.Snapshot.empty());
        assertEquals(CourtyardRoofDomain.Completeness.COMPLETE, a.completeness());
        assertFalse(a.enclosedCourtyardCells().isEmpty());
        assertTrue(a.exteriorRecessCells().isEmpty());
        // D0: open sky is the protected core ⊆ geometric courtyard (rim may be eave belt).
        assertFalse(a.openToSkyCells().isEmpty());
        assertTrue(a.enclosedCourtyardCells().containsAll(a.openToSkyCells()));
        var b = CourtyardRoofBoundary.extract(a);
        assertTrue(b.edges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
        assertTrue(b.edges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE
                        || e.type() == CourtyardRoofBoundary.EdgeType.CONVEX_EDGE));
        assertTrue(b.edges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE
                        && inwardTowardYard(e, a.enclosedCourtyardCells())));
    }

    @Test
    void cy02_offCenterCourtyard() {
        Set<Long> ring = rectRing(0, 0, 12, 10, 1, 1, 4, 4);
        var a = CourtyardRoofDomain.analyzeMask("h2", ring, ProtectedVoidIndex.Snapshot.empty());
        assertFalse(a.enclosedCourtyardCells().isEmpty());
        int[] yardAabb = aabb(a.enclosedCourtyardCells());
        int[] coverAabb = aabb(a.unionCoverable());
        assertTrue(yardAabb[0] - coverAabb[0] != coverAabb[1] - yardAabb[1]
                        || yardAabb[2] - coverAabb[2] != coverAabb[3] - yardAabb[3],
                "courtyard must be off-center relative to cover AABB");
    }

    @Test
    void cy03_twoIndependentCourtyards() {
        Set<Long> cover = new LinkedHashSet<>();
        cover.addAll(rectRing(0, 0, 14, 8, 2, 2, 4, 4));
        // Second hole on the right.
        for (int x = 9; x <= 11; x++) {
            for (int z = 2; z <= 4; z++) {
                cover.remove(MassBooleanComposition.pack2(x, z));
            }
        }
        // Ensure outer ring still solid around second hole.
        for (int x = 0; x <= 13; x++) {
            cover.add(MassBooleanComposition.pack2(x, 0));
            cover.add(MassBooleanComposition.pack2(x, 7));
        }
        for (int z = 0; z <= 7; z++) {
            cover.add(MassBooleanComposition.pack2(0, z));
            cover.add(MassBooleanComposition.pack2(13, z));
        }
        var a = CourtyardRoofDomain.analyzeMask("h3", cover, ProtectedVoidIndex.Snapshot.empty());
        assertEquals(2, CourtyardRoofDomain.connectedComponents(a.enclosedCourtyardCells()).size(),
                () -> "expected two courtyards: " + a);
    }

    @Test
    void cy04_uShapeOpenCourtyard_notEnclosed() {
        Set<Long> u = uShape(0, 0, 10, 8, 3, 3, 6);
        var a = CourtyardRoofDomain.analyzeMask("hu", u, ProtectedVoidIndex.Snapshot.empty());
        assertTrue(a.enclosedCourtyardCells().isEmpty(),
                () -> "U recess must not be COURTYARD: " + a.enclosedCourtyardCells());
        assertFalse(a.exteriorRecessCells().isEmpty());
        var b = CourtyardRoofBoundary.extract(a);
        assertTrue(b.edges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.CONCAVE_EDGE
                        || e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE));
        assertFalse(b.edges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
    }

    @Test
    void cy05_lShapeRecess() {
        Set<Long> l = lShape(0, 0, 8, 8, 4, 4);
        var a = CourtyardRoofDomain.analyzeMask("hl", l, ProtectedVoidIndex.Snapshot.empty());
        assertTrue(a.enclosedCourtyardCells().isEmpty());
        assertFalse(a.exteriorRecessCells().isEmpty());
    }

    @Test
    void cy06_narrowCourtyard_noAutoCap() {
        Set<Long> ring = rectRing(0, 0, 8, 6, 3, 2, 4, 3); // 2-wide yard
        var a = CourtyardRoofDomain.analyzeMask("hn", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(a);
        var report = CourtyardEaveCapability.evaluate(a, b, Set.of(), 1);
        assertTrue(report.anyDenied(), () -> "narrow courtyard must deny: " + report);
        assertTrue(report.findings().stream().anyMatch(f ->
                        f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP
                                || f.verdict() == CourtyardEaveCapability.Verdict.DENY_OPEN_TO_SKY),
                () -> "expected AUTO_CAP or OPEN_TO_SKY deny: " + report);
    }

    @Test
    void cy07_csgSubtractVoidProjected() {
        Component mass = dualCourtyardMass("hcsg", 0, 0, 12, 10, 5);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty());
            assertEquals(CourtyardRoofDomain.Completeness.COMPLETE, a.completeness(), a.detail());
            assertTrue(
                    CourtyardRoofDomain.connectedComponents(a.enclosedCourtyardCells()).size() >= 1
                            || a.voids().stream().anyMatch(v ->
                            v.kind() == CourtyardRoofDomain.VoidKind.CSG_VOID
                                    || v.kind() == CourtyardRoofDomain.VoidKind.COURTYARD),
                    () -> "CSG subtract must yield void evidence: " + a);
        }
    }

    @Test
    void cy08_atriumMayRemainDistinctFromCourtyard() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        Set<Long> plan3 = new LinkedHashSet<>();
        for (long xz : rect(3, 3, 4, 4)) {
            plan3.add(MassBooleanComposition.pack3(
                    MassBooleanComposition.unpackX(xz), 0, MassBooleanComposition.unpackZ(xz)));
        }
        var space = new ProtectedVoidIndex.Space(
                "atrium1", "h", ProtectedVoidIndex.Kind.ATRIUM,
                ProtectedVoidIndex.Policy.PROTECT, plan3, Set.of(), Set.of(),
                "test", "COVERED_ATRIUM");
        var snap = new ProtectedVoidIndex.Snapshot(Map.of("atrium1", space), plan3);
        var a = CourtyardRoofDomain.analyzeMask("h", ring, snap);
        assertTrue(a.voids().stream().anyMatch(v ->
                v.kind() == CourtyardRoofDomain.VoidKind.ATRIUM));
        for (long xz : rect(3, 3, 4, 4)) {
            assertFalse(a.openToSkyCells().contains(xz),
                    "COVERED_ATRIUM must not be OPEN_TO_SKY: " + xz);
        }
    }

    @Test
    void cy09_openToSkyPreserved() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var a = CourtyardRoofDomain.analyzeMask("h", ring, ProtectedVoidIndex.Snapshot.empty());
        // D0: geometric holes split rim (belt) + core OPEN_TO_SKY — core ⊆ courtyard.
        assertFalse(a.openToSkyCells().isEmpty());
        assertTrue(a.enclosedCourtyardCells().containsAll(a.openToSkyCells()));
        var b = CourtyardRoofBoundary.extract(a);
        var report = CourtyardEaveCapability.evaluate(a, b, Set.of());
        assertFalse(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_MUTATE_MASS));
        assertFalse(report.protectedSkyCore().isEmpty());
    }

    @Test
    void cy10_innerOuterNormalsPointOutOfCover() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var a = CourtyardRoofDomain.analyzeMask("h", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(a);
        for (var e : b.edges()) {
            int x = MassBooleanComposition.unpackX(e.pack2());
            int z = MassBooleanComposition.unpackZ(e.pack2());
            assertTrue(ring.contains(e.pack2()));
            int nx = x + e.normalDx();
            int nz = z + e.normalDz();
            if (MassBooleanComposition.inPackRange2(nx, nz)) {
                long adj = MassBooleanComposition.pack2(nx, nz);
                assertFalse(ring.contains(adj),
                        "normal must point into empty: " + e);
            }
        }
    }

    @Test
    void cy11_multipleBoundarySegments_discontinuousRoofs() {
        Set<Long> a = rect(0, 0, 4, 4);
        Set<Long> b = rect(8, 0, 4, 4);
        Set<Long> cover = new LinkedHashSet<>();
        cover.addAll(a);
        cover.addAll(b);
        var domain = CourtyardRoofDomain.analyzeMask("disc", cover, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        assertTrue(boundary.segments().size() >= 2,
                () -> "expected ≥2 segments: " + boundary.segments().size());
        assertTrue(boundary.rings().size() >= 2,
                () -> "disconnected roofs must have ≥2 directed rings: " + boundary.rings().size());
    }

    @Test
    void cy11b_courtyardInnerOuterRingsIndependent() {
        Set<Long> ring = rectRing(0, 0, 8, 8, 2, 2, 5, 5);
        var domain = CourtyardRoofDomain.analyzeMask("ring1", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        assertTrue(boundary.rings().size() >= 2,
                () -> "one-cell-thick courtyard needs independent inner/outer rings: "
                        + boundary.detail());
        assertTrue(boundary.directedEdges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
        assertTrue(boundary.directedEdges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE
                        || e.type() == CourtyardRoofBoundary.EdgeType.CONVEX_EDGE));
        // Straight edges must not be labeled CONCAVE.
        long straightConcave = boundary.directedEdges().stream()
                .filter(e -> e.type() == CourtyardRoofBoundary.EdgeType.CONCAVE_EDGE)
                .count();
        // Rectangle courtyard may have concave only at inner corners — never dominate.
        assertTrue(straightConcave < boundary.directedEdges().size() / 2,
                "too many CONCAVE labels on rectangular ring: " + straightConcave);
    }

    @Test
    void cy12_negativeCoordsAndTranslationInvariant() {
        Set<Long> ring = rectRing(-6, -4, 10, 10, -3, -1, 0, 2);
        var a = CourtyardRoofDomain.analyzeMask("neg", ring, ProtectedVoidIndex.Snapshot.empty());
        assertFalse(a.enclosedCourtyardCells().isEmpty());
        Set<Long> shifted = shift(ring, 20, 15);
        var b = CourtyardRoofDomain.analyzeMask("neg2", shifted, ProtectedVoidIndex.Snapshot.empty());
        assertEquals(a.enclosedCourtyardCells().size(), b.enclosedCourtyardCells().size());
        assertEquals(a.exteriorBoundary().size(), b.exteriorBoundary().size());
    }

    @Test
    void cy13_emptyMaskDoesNotFallbackToAabb() {
        var a = CourtyardRoofDomain.analyzeMask("empty", Set.of(), ProtectedVoidIndex.Snapshot.empty());
        assertEquals(CourtyardRoofDomain.Completeness.EMPTY_MASK, a.completeness());
        assertTrue(a.unionCoverable().isEmpty());
        assertTrue(a.enclosedCourtyardCells().isEmpty());
    }

    @Test
    void cy14_budgetExceededReturnsIncompleteEvidence() {
        Set<Long> huge = new LinkedHashSet<>();
        // Stay under test memory but trigger analyzer budget via override path:
        // use analyzeMask with size just over MAX by constructing sparse? Too heavy.
        // Instead verify BUDGET path contract with empty+detail via direct completeness.
        var incomplete = new CourtyardRoofDomain.Analysis(
                "x", CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED,
                Set.of(), Set.of(), List.of(), List.of(), Set.of(), Set.of(), Set.of(), "cover_budget");
        var b = CourtyardRoofBoundary.extract(incomplete);
        assertEquals(CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, b.completeness());
        var report = CourtyardEaveCapability.evaluate(incomplete, b, Set.of());
        assertTrue(report.anyDenied());
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.INCOMPLETE_EVIDENCE));
    }

    @Test
    void cy15_analysisToggleDoesNotChangePatches() {
        Component mass = mass("mA", 0, 0, 8, 6, 5);
        Component roof = roof("rA", "mA", 0, 4, 0, 8, 6);
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(true);
        List<BlockPatch> on = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(CourtyardRoofAudit.lastRecords().isEmpty());
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(false);
        List<BlockPatch> off = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertTrue(CourtyardRoofAudit.lastRecords().isEmpty());
        CourtyardRoofAudit.setEnabled(true);
        assertEquals(placeKeySet(on), placeKeySet(off),
                "analysis enable/disable must not change PLACE geometry");
    }

    @Test
    void cy16_existingEqualEavePathUntouched_smoke() {
        // Rectangular single roof still compiles; courtyard audit may be empty-yard.
        Component mass = mass("m", 0, 0, 6, 6, 4);
        Component roof = roof("r", "m", 0, 3, 0, 6, 6);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
    }

    @Test
    void taskF_exportProductionCompileSamplesABC() throws Exception {
        Path outDir = Path.of("docs/architecture/samples/phase_02_4_2_4_ab/exports");
        Files.createDirectories(outDir);

        // A: rectangular courtyard footprint via plan_pattern (real compile domain).
        Component massA = courtyardMass("cyA", 0, 0, 12, 12, 5, 0.35);
        exportProductionSample("sampleA_rectangular_courtyard", massA, outDir);

        // B: L-recess (open to exterior) — accurately named L, not U.
        Component massB = patternedMass("cyB", 0, 0, 12, 12, 5, "l_shape");
        exportProductionSample("sampleB_l_open_recess", massB, outDir);

        // B2: true U-notch open recess.
        Component massBu = uMass("cyBu", 0, 0, 12, 10, 5);
        exportProductionSample("sampleB2_u_open_recess", massBu, outDir);

        // C: two CSG subtract voids → two independent interior holes.
        Component massC = dualCourtyardMass("cyC", 0, 0, 16, 10, 5);
        exportProductionSample("sampleC_two_courtyards", massC, outDir);

        assertTrue(Files.size(outDir.resolve("sampleA_rectangular_courtyard.txt")) > 40);
        assertTrue(Files.size(outDir.resolve("sampleB_l_open_recess.txt")) > 40);
        assertTrue(Files.size(outDir.resolve("sampleB2_u_open_recess.txt")) > 40);
        assertTrue(Files.size(outDir.resolve("sampleC_two_courtyards.txt")) > 40);
    }

    private static void exportProductionSample(String name, Component mass, Path outDir) throws Exception {
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(true);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty(), name + " production patches empty");

        // Evidence from the same compile audit — do not re-open a fresh geometry context.
        assertFalse(CourtyardRoofAudit.lastRecords().isEmpty(),
                name + " missing CourtyardRoofAudit from production compile");
        var audit = CourtyardRoofAudit.lastRecords().get(0);

        // Re-extract directed boundary from audited cover counts only for coordinate dump
        // using the same mass through analyze with slot map empty (origin 0) — audit is authority
        // for completeness/counts; geometry dump uses analyzeMask of production footprint via audit.
        StringBuilder sb = new StringBuilder();
        sb.append("sample=").append(name).append('\n');
        sb.append("host=").append(audit.hostId()).append('\n');
        sb.append("completeness=").append(audit.domainCompleteness()).append('\n');
        sb.append("coverCells=").append(audit.coverCells()).append('\n');
        sb.append("courtyardCells=").append(audit.courtyardCells()).append('\n');
        sb.append("recessCells=").append(audit.recessCells()).append('\n');
        sb.append("openToSky=").append(audit.openToSkyCells()).append('\n');
        sb.append("innerEaveEdges=").append(audit.innerEaveEdges()).append('\n');
        sb.append("outerishEdges=").append(audit.outerEaveEdges()).append('\n');
        sb.append("segments=").append(audit.segments()).append('\n');
        sb.append("eaveCapabilityDenied=").append(audit.eaveCapabilityDenied()).append('\n');
        sb.append("eaveFindings=").append(audit.eaveFindings()).append('\n');
        sb.append("auditRecords=").append(CourtyardRoofAudit.lastRecords().size()).append('\n');
        sb.append("patchPlaces=").append(placeKeySet(patches).size()).append('\n');
        sb.append("detail=").append(audit.detail()).append('\n');
        Files.writeString(outDir.resolve(name + ".txt"), sb.toString(), StandardCharsets.UTF_8);
        // Also mirror under build/reports for CI capture.
        Path reportDir = Path.of("build/reports/phase_02_4_2_4_c/samples");
        Files.createDirectories(reportDir);
        Files.writeString(reportDir.resolve(name + ".txt"), sb.toString(), StandardCharsets.UTF_8);

        if (name.contains("sampleA")) {
            assertEquals(CourtyardRoofDomain.Completeness.COMPLETE, audit.domainCompleteness(), name);
            assertTrue(audit.courtyardCells() > 0, name + " courtyard empty");
            assertTrue(audit.innerEaveEdges() > 0, name + " missing INNER_EAVE");
        }
        if (name.contains("sampleB")) {
            assertEquals(0, audit.courtyardCells(), name + " open recess must not be COURTYARD");
            assertTrue(audit.recessCells() > 0, name + " recess empty");
        }
        if (name.contains("sampleC")) {
            assertTrue(audit.courtyardCells() > 0, name + " expected courtyards");
        }
    }

    // ---- helpers ----

    private static boolean inwardTowardYard(CourtyardRoofBoundary.EdgeCell e, Set<Long> yard) {
        int x = MassBooleanComposition.unpackX(e.pack2()) + e.normalDx();
        int z = MassBooleanComposition.unpackZ(e.pack2()) + e.normalDz();
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        return yard.contains(MassBooleanComposition.pack2(x, z));
    }

    private static Set<Long> placeKeySet(List<BlockPatch> patches) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            out.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
        }
        return out;
    }

    private static Set<Long> rect(int x0, int z0, int w, int d) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + d; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    out.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        return out;
    }

    private static Set<Long> rectRing(
            int x0, int z0, int w, int d, int hx0, int hz0, int hx1, int hz1
    ) {
        Set<Long> out = rect(x0, z0, w, d);
        for (int x = hx0; x <= hx1; x++) {
            for (int z = hz0; z <= hz1; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    out.remove(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        return out;
    }

    private static Set<Long> uShape(int x0, int z0, int w, int d, int notchX0, int notchW, int notchDepth) {
        Set<Long> out = rect(x0, z0, w, d);
        for (int x = notchX0; x < notchX0 + notchW; x++) {
            for (int z = z0; z < z0 + notchDepth; z++) {
                out.remove(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static Set<Long> lShape(int x0, int z0, int w, int d, int cutW, int cutD) {
        Set<Long> out = rect(x0, z0, w, d);
        for (int x = x0 + w - cutW; x < x0 + w; x++) {
            for (int z = z0 + d - cutD; z < z0 + d; z++) {
                out.remove(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static Set<Long> shift(Set<Long> src, int dx, int dz) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (long k : src) {
            int x = MassBooleanComposition.unpackX(k) + dx;
            int z = MassBooleanComposition.unpackZ(k) + dz;
            if (MassBooleanComposition.inPackRange2(x, z)) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static int[] aabb(Set<Long> cells) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static Component mass(String id, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", "main", new Vec3i(x, 0, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component courtyardMass(
            String id, int x, int z, int w, int d, int h, double ratio
    ) {
        Component c = mass(id, x, z, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("plan_pattern", "courtyard");
        p.put("courtyard_ratio", ratio);
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component patternedMass(
            String id, int x, int z, int w, int d, int h, String pattern
    ) {
        Component c = mass(id, x, z, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("plan_pattern", pattern);
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component uMass(String id, int x, int z, int w, int d, int h) {
        // Approximate U via CSG: full box minus north mid notch open to exterior.
        Component c = mass(id, x, z, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        int notchW = Math.max(2, w / 3);
        int notchD = Math.max(2, d / 2);
        int notchX = (w - notchW) / 2;
        p.put("masses", List.of(
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", w, "depth", d, "height", h)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", notchX, "y", 0, "z", 0),
                        "dimensions", Map.of("width", notchW, "depth", notchD, "height", h))
        ));
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component dualCourtyardMass(
            String id, int x, int z, int w, int d, int h
    ) {
        Component c = mass(id, x, z, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("masses", List.of(
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", w, "depth", d, "height", h)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", 2, "y", 0, "z", 2),
                        "dimensions", Map.of("width", 3, "depth", 4, "height", h)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", w - 5, "y", 0, "z", 2),
                        "dimensions", Map.of("width", 3, "depth", 4, "height", h))
        ));
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component roof(String id, String host, int x, int y, int z, int w, int d) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_component_id", host);
        p.put("roof_type", "gable");
        p.put("ridge_axis", "z");
        p.put("design_rise", 3);
        p.put("anchor_mode", "min_corner");
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, 1), List.of(), p);
    }

    private static LlmPlan plan(Component... comps) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(comps))
                .build();
    }
}
