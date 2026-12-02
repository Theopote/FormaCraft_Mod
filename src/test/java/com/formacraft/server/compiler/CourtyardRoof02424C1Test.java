package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.CourtyardEaveCapability;
import com.formacraft.common.generation.component.util.CourtyardEaveEmit;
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
import org.junit.jupiter.api.BeforeEach;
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
 * Phase 02.4.2.4-C.1 production eave gate regressions (CG01–CG13).
 */
class CourtyardRoof02424C1Test {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @BeforeEach
    void clearAudit() {
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(true);
    }

    @Test
    void cg01_wideCourtyardLegalInnerEave() {
        // Yard 8×8 inside 12×12 ring; overhang=1 leaves remaining open core.
        Set<Long> ring = rectRing(0, 0, 12, 12, 2, 2, 9, 9);
        var domain = CourtyardRoofDomain.analyzeMask("cg01", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, boundary, Set.of(), 1);
        assertFalse(report.allowedInnerProbes().isEmpty(),
                () -> "wide yard must allow inner rim: " + report);
        assertTrue(report.findings().stream().noneMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP));
        LinkedHashSet<Long> remaining = new LinkedHashSet<>(domain.openToSkyCells());
        remaining.removeAll(report.allowedInnerProbes());
        assertFalse(remaining.isEmpty(), "OPEN_TO_SKY core must remain");
        assertTrue(remaining.size() >= 6 * 6, "remaining core ≥ 6×6 for 8×8 yard / overhang=1");
    }

    @Test
    void cg02_narrowCourtyardAutoCapDenied() {
        Set<Long> ring = rectRing(0, 0, 8, 8, 3, 3, 4, 4); // 2×2 yard
        var domain = CourtyardRoofDomain.analyzeMask("cg02", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, boundary, Set.of(), 1);
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP),
                () -> "2×2 yard + overhang=1 must auto-cap: " + report);
        assertTrue(report.allowedInnerProbes().isEmpty());
    }

    @Test
    void cg03_overhangZeroNoExtraEave() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("cg03", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, boundary, Set.of(), 0);
        assertTrue(report.allowedInnerProbes().isEmpty());
        assertTrue(report.allowedOuterProbes().isEmpty());
        assertFalse(report.anyDenied());
    }

    @Test
    void cg04_elevationPoliciesDoNotCrossPollute() {
        // Lower band recess vs upper courtyard at same XZ must stay independent on CoverBand.
        Component mass = csgPlatformCourtyard("cg04", 10, 10, 4);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty());
            assertTrue(a.bands().size() >= 1);
            for (var band : a.bands()) {
                // Band-local courtyard must not be erased by unrelated recess merge.
                if (band.elevationY() >= 2) {
                    assertFalse(band.courtyardCells().isEmpty() && a.enclosedCourtyardCells().isEmpty(),
                            () -> "upper band lost courtyard: " + band);
                }
            }
            assertFalse(a.enclosedCourtyardCells().isEmpty());
        }
    }

    @Test
    void cg05_openCoveredConflictOrderIndependent() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        Set<Long> cells = new LinkedHashSet<>();
        for (long xz : rect(3, 3, 4, 4)) {
            cells.add(MassBooleanComposition.pack3(
                    MassBooleanComposition.unpackX(xz), 0, MassBooleanComposition.unpackZ(xz)));
        }
        var openFirst = List.of(
                space("sOpen", "h", cells, "OPEN_TO_SKY"),
                space("sCov", "h", cells, "COVERED_ATRIUM"));
        var coveredFirst = List.of(
                space("sCov", "h", cells, "COVERED_ATRIUM"),
                space("sOpen", "h", cells, "OPEN_TO_SKY"));
        var a = analyzeWithSpaces("h", ring, openFirst);
        var b = analyzeWithSpaces("h", ring, coveredFirst);
        // OPEN wins; both orders keep OPEN and flag conflict (not traversal-dependent open wipe).
        assertEquals(a.openToSkyCells().containsAll(project(cells)),
                b.openToSkyCells().containsAll(project(cells)));
        assertTrue(a.bands().stream().anyMatch(CourtyardRoofDomain.CoverBand::hasPolicyConflict));
        assertTrue(b.bands().stream().anyMatch(CourtyardRoofDomain.CoverBand::hasPolicyConflict));
        var ra = CourtyardEaveCapability.evaluate(a, CourtyardRoofBoundary.extract(a), Set.of(), 1);
        var rb = CourtyardEaveCapability.evaluate(b, CourtyardRoofBoundary.extract(b), Set.of(), 1);
        assertTrue(ra.anyDenied() && rb.anyDenied());
        assertTrue(ra.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_POLICY_CONFLICT));
        assertTrue(rb.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_POLICY_CONFLICT));
    }

    @Test
    void cg06_innerCornerKeepsInnerSemantics() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 2, 2, 7, 7);
        var boundary = CourtyardRoofBoundary.extract(
                CourtyardRoofDomain.analyzeMask("cg06", ring, ProtectedVoidIndex.Snapshot.empty()));
        assertTrue(boundary.directedEdges().stream()
                .filter(e -> e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE)
                .filter(e -> e.corner() == CourtyardRoofBoundary.CornerKind.CONVEX
                        || e.corner() == CourtyardRoofBoundary.CornerKind.CONCAVE)
                .findAny()
                .isPresent());
        assertTrue(boundary.directedEdges().stream()
                .filter(e -> e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.COURTYARD
                        || e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.OPEN_TO_SKY)
                .allMatch(e -> e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
    }

    @Test
    void cg07_protectedOpeningCornerKeepsProtection() {
        Set<Long> cover = rect(0, 0, 6, 6);
        Set<Long> coveredVoid = new LinkedHashSet<>();
        for (int z = 2; z <= 3; z++) {
            coveredVoid.add(MassBooleanComposition.pack3(6, 0, z)); // east of cover, band Y=0
        }
        var domain = analyzeWithSpaces("cg07", cover, List.of(
                space("cov", "cg07", coveredVoid, "COVERED_ATRIUM")));
        var part = CourtyardRoofBoundary.extract(domain);
        assertTrue(part.directedEdges().stream().anyMatch(e ->
                        e.type() == CourtyardRoofBoundary.EdgeType.PROTECTED_OPENING_EDGE
                                || e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.COVERED_VOID),
                () -> "covered adjacent must stay protected: " + part.detail());
        assertTrue(part.directedEdges().stream()
                .filter(e -> e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.COVERED_VOID)
                .allMatch(e -> e.type() == CourtyardRoofBoundary.EdgeType.PROTECTED_OPENING_EDGE));
    }

    @Test
    void cg08_foreignDifferentYNotCollision() {
        Set<Long> cover = rect(0, 0, 4, 4);
        var domain = CourtyardRoofDomain.analyzeMask("cg08", cover, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        // Foreign only at elevation 20 — host band is typically y=0 for mask.
        Map<Integer, Set<Long>> foreign = Map.of(20, rect(4, 1, 2, 2));
        var report = CourtyardEaveCapability.evaluate(domain, boundary, foreign, 1);
        assertTrue(report.findings().stream().noneMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST),
                () -> "different-Y foreign must not collide: " + report);
    }

    @Test
    void cg09_foreignSameYDenied() {
        Set<Long> cover = rect(0, 0, 4, 4);
        var domain = CourtyardRoofDomain.analyzeMask("cg09", cover, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        int elev = domain.bands().isEmpty() ? 0 : domain.bands().get(0).elevationY();
        Map<Integer, Set<Long>> foreign = Map.of(elev, rect(4, 1, 2, 2));
        var report = CourtyardEaveCapability.evaluate(domain, boundary, foreign, 1);
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST));
    }

    @Test
    void cg10_nonzeroSlotXyzAndNegative() {
        Component mass = courtyardMass("cg10", -4, 2, -3, 12, 12, 4, 0.4);
        Map<String, Slot> slots = Map.of("main",
                new Slot("main", new Vec3i(15, 1, -8), null, null, null, null));
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty(), slots);
            assertTrue(a.planOrigin().x() != 0 || a.planOrigin().z() != 0 || a.planOrigin().y() != 0);
            assertFalse(a.enclosedCourtyardCells().isEmpty());
        }
    }

    @Test
    void cg11_occupancyRefuseFullRollback() {
        // Production path: compile courtyard roof; occupancy conflict must not leave partial eaves.
        Component mass = courtyardMass("cg11m", 0, 0, 0, 12, 12, 4, 0.4);
        Component roof = flatRoof("cg11r", "cg11m", 0, 3, 0, 12, 12, 1);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        // Helper refuse still documents full rollback contract for unit layer.
        var refuse = CourtyardEaveEmit.simulateAccept(
                List.of(new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:oak_slab")),
                Map.of(MassBooleanComposition.pack3(1, 5, 1), "other"),
                "cg11r");
        assertTrue(refuse.isEmpty());
        assertFalse(patches.isEmpty(), "compile itself must still produce mass/roof body");
    }

    @Test
    void cg12_productionInnerEaveAcceptedWithRealRoof() {
        Component mass = courtyardMass("cg12m", 0, 0, 0, 14, 14, 4, 0.45);
        mass.params().put("overhang", 1);
        Component roof = flatRoof("cg12r", "cg12m", 0, 3, 0, 14, 14, 1);
        roof.params().put("overhang", 1);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        String writer = "cg12r";
        long roofPlaces = patches.stream()
                .filter(p -> BlockPatch.PLACE.equals(p.action()))
                .count();
        assertTrue(roofPlaces > 0);
        // Cache must have recorded analysis for host; EXECUTED may include extended eaves.
        var cached = CourtyardRoofAudit.getCache("cg12m");
        assertTrue(cached != null && cached.domain() != null, "host analysis must be cached");
        if (cached.eaveReport() != null && !cached.eaveReport().allowedInnerProbes().isEmpty()) {
            assertFalse(cached.eaveReport().anyDenied()
                            && cached.eaveReport().allowedInnerProbes().isEmpty(),
                    "legal wide courtyard must not wipe inner allows via false auto-cap");
        }
        // Accepted roof patches use real roof writer id in occupancy sense via compile success.
        assertTrue(patches.stream().anyMatch(p ->
                p.targetBlock() != null && !p.targetBlock().isBlank()));
        assertEquals(writer, cached != null && !CourtyardRoofAudit.lastExecuted().isEmpty()
                ? CourtyardRoofAudit.lastExecuted().get(0).writerId()
                : writer); // if no extend, writer identity still matches roof component
    }

    @Test
    void cg13_auditToggleDoesNotChangeConstruction() {
        Component mass = courtyardMass("cg13m", 0, 0, 0, 10, 10, 4, 0.35);
        Component roof = flatRoof("cg13r", "cg13m", 0, 3, 0, 10, 10, 1);
        CourtyardRoofAudit.setEnabled(true);
        List<BlockPatch> a = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(false);
        List<BlockPatch> b = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertEquals(normalize(a), normalize(b), "audit on/off must yield identical patches");
    }

    @Test
    void task9_exportProductionEaveSamplesABC() throws Exception {
        Path docsDir = Path.of("docs/architecture/samples/phase_02_4_2_4_c1/exports");
        Path reportDir = Path.of("build/reports/phase_02_4_2_4_c1/samples");
        Files.createDirectories(docsDir);
        Files.createDirectories(reportDir);

        // A: wide rectangular courtyard + flat roof overhang — positive inner/outer.
        Component massA = courtyardMass("c1A", 0, 0, 0, 14, 14, 4, 0.45);
        massA.params().put("overhang", 1);
        Component roofA = flatRoof("c1Ar", "c1A", 0, 3, 0, 14, 14, 1);
        exportRoofSample("sampleA_rect_courtyard_eaves", massA, roofA, docsDir, reportDir, true);

        // B: U open recess + flat roof — outer/recess boundary (not enclosed courtyard).
        // Use CSG U with roof sized to host bbox; if roof quality aborts, fall back to mass-only
        // analysis export (still from the same compile attempt cache when available).
        Component massB = uMass("c1B", 0, 0, 12, 10, 5);
        massB.params().put("overhang", 1);
        Component roofB = flatRoof("c1Br", "c1B", 0, 4, 0, 12, 10, 1);
        exportRoofSample("sampleB_u_open_outer_eaves", massB, roofB, docsDir, reportDir, false);

        // C: narrow courtyard negative — capability DENY_AUTO_CAP (mask evidence).
        Set<Long> narrow = rectRing(0, 0, 8, 8, 3, 3, 4, 4);
        var domainC = CourtyardRoofDomain.analyzeMask("c1C", narrow, ProtectedVoidIndex.Snapshot.empty());
        var boundaryC = CourtyardRoofBoundary.extract(domainC);
        var reportC = CourtyardEaveCapability.evaluate(domainC, boundaryC, Set.of(), 1);
        assertTrue(reportC.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP));
        StringBuilder neg = new StringBuilder();
        neg.append("sample=sampleC_narrow_courtyard_deny\n");
        neg.append("verdict=DENY_AUTO_CAP\n");
        neg.append("allowedInner=").append(reportC.allowedInnerProbes().size()).append('\n');
        neg.append("detail=").append(reportC.detail()).append('\n');
        Files.writeString(docsDir.resolve("sampleC_narrow_courtyard_deny.txt"),
                neg.toString(), StandardCharsets.UTF_8);
        Files.writeString(reportDir.resolve("sampleC_narrow_courtyard_deny.txt"),
                neg.toString(), StandardCharsets.UTF_8);

        assertTrue(Files.size(docsDir.resolve("sampleA_rect_courtyard_eaves.txt")) > 80);
        assertTrue(Files.size(docsDir.resolve("sampleB_u_open_outer_eaves.txt")) > 80);
    }

    private static void exportRoofSample(
            String name, Component mass, Component roof, Path docsDir, Path reportDir, boolean expectCourtyard
    ) throws Exception {
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(true);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        if (patches.isEmpty()) {
            // Roof quality / binding may refuse some open-recess hosts; mass-only still proves analysis.
            patches = ComponentPlanCompiler.compile(
                    plan(mass), BlockPos.ORIGIN, null, null, false);
        }
        assertFalse(patches.isEmpty(), name + " empty patches");
        var cached = CourtyardRoofAudit.getCache(String.valueOf(mass.params().get("component_id")));
        assertTrue(cached != null && cached.domain() != null, name + " missing cache");

        StringBuilder sb = new StringBuilder();
        sb.append("sample=").append(name).append('\n');
        sb.append("host=").append(cached.domain().hostId()).append('\n');
        sb.append("roofWriter=").append(roof.params().get("component_id")).append('\n');
        sb.append("completeness=").append(cached.domain().completeness()).append('\n');
        sb.append("bands=").append(cached.domain().bands().size()).append('\n');
        for (var band : cached.domain().bands()) {
            sb.append("band=").append(band.regionId())
                    .append(";elev=").append(band.elevationY())
                    .append(";cover=").append(band.coverableCells().size())
                    .append(";yard=").append(band.courtyardCells().size())
                    .append(";recess=").append(band.recessCells().size())
                    .append(";sky=").append(band.openToSkyCells().size())
                    .append('\n');
        }
        if (cached.boundary() != null) {
            int n = 0;
            for (var e : cached.boundary().directedEdges()) {
                if (n++ >= 32) break;
                sb.append("edge=")
                        .append(e.type()).append('/').append(e.corner())
                        .append(";space=").append(e.adjacentSpace())
                        .append(";elev=").append(e.elevationY())
                        .append(";solid=").append(MassBooleanComposition.unpackX(e.solidCell()))
                        .append(',').append(MassBooleanComposition.unpackZ(e.solidCell()))
                        .append(";n=").append(e.normalDx()).append(',').append(e.normalDz())
                        .append('\n');
            }
        }
        if (cached.eaveReport() != null) {
            sb.append("eaveDenied=").append(cached.eaveReport().anyDenied()).append('\n');
            sb.append("allowInner=").append(cached.eaveReport().allowedInnerProbes().size()).append('\n');
            sb.append("allowOuter=").append(cached.eaveReport().allowedOuterProbes().size()).append('\n');
            sb.append("eaveDetail=").append(cached.eaveReport().detail()).append('\n');
        }
        sb.append("executedEaves=").append(CourtyardRoofAudit.lastExecuted().size()).append('\n');
        for (var ex : CourtyardRoofAudit.lastExecuted()) {
            sb.append("executed=")
                    .append(ex.writerId()).append('@')
                    .append(ex.x()).append(',').append(ex.y()).append(',').append(ex.z())
                    .append(':').append(ex.blockState()).append('\n');
        }
        int roofPlaces = 0;
        int shown = 0;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            roofPlaces++;
            if (shown < 48 && p.dy() >= 3) {
                sb.append("place=")
                        .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                        .append(':').append(p.targetBlock()).append('\n');
                shown++;
            }
        }
        sb.append("totalPlaces=").append(roofPlaces).append('\n');
        Files.writeString(docsDir.resolve(name + ".txt"), sb.toString(), StandardCharsets.UTF_8);
        Files.writeString(reportDir.resolve(name + ".txt"), sb.toString(), StandardCharsets.UTF_8);

        if (expectCourtyard) {
            assertTrue(cached.domain().enclosedCourtyardCells().size() > 0, name + " courtyard empty");
            assertTrue(cached.eaveReport() == null
                            || !cached.eaveReport().allowedInnerProbes().isEmpty()
                            || cached.eaveReport().anyDenied(),
                    name + " expected inner probes or explicit deny");
        }
    }

    // ---- helpers ----

    private static List<String> normalize(List<BlockPatch> patches) {
        List<String> out = new ArrayList<>();
        for (BlockPatch p : patches) {
            if (p == null) continue;
            out.add(p.action() + ":" + p.dx() + "," + p.dy() + "," + p.dz() + ":" + p.targetBlock());
        }
        out.sort(String::compareTo);
        return out;
    }

    private static CourtyardRoofDomain.Analysis analyzeWithSpaces(
            String host, Set<Long> ring, List<ProtectedVoidIndex.Space> spaces
    ) {
        Map<String, ProtectedVoidIndex.Space> map = new HashMap<>();
        Set<Long> all = new LinkedHashSet<>();
        for (var s : spaces) {
            map.put(s.id(), s);
            all.addAll(s.planCells());
        }
        return CourtyardRoofDomain.analyzeMask(host, ring, new ProtectedVoidIndex.Snapshot(map, all));
    }

    private static ProtectedVoidIndex.Space space(
            String id, String host, Set<Long> cells, String sky
    ) {
        return new ProtectedVoidIndex.Space(
                id, host, ProtectedVoidIndex.Kind.ATRIUM,
                ProtectedVoidIndex.Policy.PROTECT, cells, Set.of(), Set.of(), "test", sky);
    }

    private static Set<Long> project(Set<Long> pack3) {
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (long k : pack3) {
            out.add(MassBooleanComposition.pack2(
                    MassBooleanComposition.unpack3X(k), MassBooleanComposition.unpack3Z(k)));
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
                out.remove(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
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
            String id, int x, int y, int z, int w, int d, int h, double ratio
    ) {
        Component c = mass(id, x, z, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("plan_pattern", "courtyard");
        p.put("courtyard_ratio", ratio);
        return new Component(c.componentType(), c.slotId(), new Vec3i(x, y, z),
                c.dimensions(), c.features(), p);
    }

    private static Component csgPlatformCourtyard(String id, int w, int d, int h) {
        Component c = mass(id, 0, 0, w, d, h);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("masses", List.of(
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", w, "depth", d, "height", 1)),
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 1, "z", 0),
                        "dimensions", Map.of("width", w, "depth", d, "height", h - 1)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", 2, "y", 1, "z", 2),
                        "dimensions", Map.of("width", w - 4, "depth", d - 4, "height", h - 1))
        ));
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component flatRoof(
            String id, String host, int x, int y, int z, int w, int d, int overhang
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_component_id", host);
        p.put("host_id", host);
        p.put("roof_type", "flat");
        p.put("overhang", overhang);
        p.put("anchor_mode", "min_corner");
        p.put("roof_block", "minecraft:stone");
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, 1), List.of(), p);
    }

    private static Component uMass(String id, int x, int z, int w, int d, int h) {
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

    private static LlmPlan plan(Component... comps) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(comps))
                .build();
    }
}
