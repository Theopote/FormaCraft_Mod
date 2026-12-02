package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.CourtyardEaveCapability;
import com.formacraft.common.generation.component.util.CourtyardEaveEmit;
import com.formacraft.common.generation.component.util.CourtyardRectangularRoofGeometry;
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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.4-D.1 unified courtyard roof geometry gates (CD01–CD14).
 */
class CourtyardRoof02424DTest {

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
    void cd01_rectCourtyardFlatRoofFullCompile() {
        Component mass = courtyardMass("cd01m", 0, 0, 0, 14, 14, 5, 0.4);
        Component roof = roof("cd01r", "cd01m", 0, 4, 0, 14, 14, "flat", 1, 1, "minecraft:stone");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty(), "flat courtyard must compile");
        int roofPlaces = countRoofish(patches, 4);
        assertTrue(roofPlaces > 20, "expected real roof places, got " + roofPlaces);
        var cached = CourtyardRoofAudit.getCache("cd01m");
        assertTrue(cached != null && cached.domain() != null);
        assertFalse(cached.domain().openToSkyCells().isEmpty()
                        || cached.domain().enclosedCourtyardCells().isEmpty(),
                "OPEN_TO_SKY / courtyard evidence required");
        assertNoSkySealed(patches, cached.domain());
    }

    @Test
    void cd02_rectCourtyardPitchedRidgeAndInnerOuterSlopes() {
        Component mass = courtyardMass("cd02m", 0, 0, 0, 16, 16, 5, 0.35);
        Component roof = roof("cd02r", "cd02m", 0, 4, 0, 16, 16, "hip", 1, 4, "minecraft:spruce_stairs");
        roof.params().put("design_rise", 4);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty(), "pitched courtyard must compile");
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        Set<Long> xzAtMax = new HashSet<>();
        Set<Long> xzAtMin = new HashSet<>();
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (p.dy() < 4) continue;
            if (!isRoofBlock(p.targetBlock())) continue;
            minY = Math.min(minY, p.dy());
            maxY = Math.max(maxY, p.dy());
        }
        assertTrue(maxY > minY, "pitched roof must have rise: min=" + minY + " max=" + maxY);
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!isRoofBlock(p.targetBlock())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            if (p.dy() == maxY) xzAtMax.add(xz);
            if (p.dy() == minY) xzAtMin.add(xz);
        }
        assertFalse(xzAtMax.isEmpty(), "ridge / peak cells required");
        assertFalse(xzAtMin.isEmpty(), "eave cells required");
        var cached = CourtyardRoofAudit.getCache("cd02m");
        assertTrue(cached != null && cached.domain() != null);
        assertNoSkySealed(patches, cached.domain());
        // Peak cells should lie on the ring, not in sky core.
        Set<Long> sky = skyCore(cached.domain());
        for (long xz : xzAtMax) {
            assertFalse(sky.contains(xz), "ridge must not seal OPEN_TO_SKY");
        }
    }

    @Test
    void cd03_innerEaveAllowedAcceptedNonZero() {
        // D.2 Task7: no synthetic emit/simulateAccept fallback — production patches only.
        Component mass = courtyardMass("cd03m", 0, 0, 0, 16, 16, 5, 0.4);
        Component roof = roof("cd03r", "cd03m", 0, 4, 0, 16, 16, "flat", 1, 1, "minecraft:stone");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        var cached = CourtyardRoofAudit.getCache("cd03m");
        assertTrue(cached != null && cached.eaveReport() != null && cached.domain() != null);
        assertFalse(cached.eaveReport().allowedInnerProbes().isEmpty(),
                () -> "wide yard must allow inner probes: " + cached.eaveReport());
        Set<Long> sky = skyCore(cached.domain());
        Set<Long> innerAuthority = new LinkedHashSet<>(cached.eaveReport().allowedInnerProbes());
        innerAuthority.addAll(cached.eaveReport().allowedEaveBelt());
        int innerHits = 0;
        Set<Long> roofXz = new LinkedHashSet<>();
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (p.dy() < 4 || !isRoofBlock(p.targetBlock())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            roofXz.add(xz);
            assertFalse(sky.contains(xz), "inner eave must not seal sky core");
            if (innerAuthority.contains(xz)) innerHits++;
        }
        // Also count roof cells that sit on the geometric eave belt (yard ∖ sky).
        if (innerHits == 0) {
            for (long xz : roofXz) {
                if (sky.contains(xz)) continue;
                if (cached.domain().enclosedCourtyardCells().contains(xz)
                        && !cached.domain().unionCoverable().contains(xz)) {
                    innerHits++;
                }
            }
        }
        assertTrue(innerHits > 0,
                () -> "production roof must occupy inner eave belt; probes="
                        + cached.eaveReport().allowedInnerProbes().size()
                        + " roofXz=" + roofXz.size()
                        + " sky=" + sky.size());
    }

    @Test
    void cd04_openToSkyNeverPartiallyCovered() {
        Set<Long> ring = rectRing(0, 0, 12, 12, 3, 3, 8, 8);
        var domain = CourtyardRoofDomain.analyzeMask("cd04", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, boundary, Set.of(), 1);
        Set<Long> sky = report.protectedSkyCore().isEmpty()
                ? domain.openToSkyCells() : report.protectedSkyCore();
        assertFalse(sky.isEmpty());
        // Fake roof that tries to seal sky core must be clipped.
        List<BlockPatch> invading = new ArrayList<>();
        for (long xz : sky) {
            invading.add(new BlockPatch(BlockPatch.PLACE,
                    MassBooleanComposition.unpackX(xz), 5,
                    MassBooleanComposition.unpackZ(xz), "minecraft:oak_slab"));
        }
        for (long xz : ring) {
            invading.add(new BlockPatch(BlockPatch.PLACE,
                    MassBooleanComposition.unpackX(xz), 5,
                    MassBooleanComposition.unpackZ(xz), "minecraft:oak_slab"));
        }
        var clipped = CourtyardEaveEmit.constrainExistingRoof(invading, report, domain);
        for (BlockPatch p : clipped) {
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            assertFalse(sky.contains(xz), "constrain must drop every OPEN_TO_SKY core cell");
        }
    }

    @Test
    void cd05_narrowCourtyardNotCapped() {
        Set<Long> ring = rectRing(0, 0, 8, 8, 3, 3, 4, 4);
        var domain = CourtyardRoofDomain.analyzeMask("cd05", ring, ProtectedVoidIndex.Snapshot.empty());
        var report = CourtyardEaveCapability.evaluate(
                domain, CourtyardRoofBoundary.extract(domain), Set.of(), 1);
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP));
        Component mass = courtyardMass("cd05m", 0, 0, 0, 8, 8, 4, 0.25);
        Component roof = roof("cd05r", "cd05m", 0, 3, 0, 8, 8, "flat", 1, 1, "minecraft:stone");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        var cached = CourtyardRoofAudit.getCache("cd05m");
        if (cached != null && cached.domain() != null) {
            assertNoSkySealed(patches, cached.domain());
        }
    }

    @Test
    void cd16_setbackOccupiedAboveIsNotOpenSky() {
        // Two terrace covers: upper sits inside lower's geometric hole (ziggurat setback).
        Set<Long> lower = rect(0, 0, 12, 12);
        Set<Long> upper = rect(2, 2, 8, 8);
        var lowBand = new CourtyardRoofDomain.CoverBand(
                7, lower, Set.of(), 1, "lo",
                rect(2, 2, 8, 8), Set.of(), Set.of(), Set.of(), Set.of());
        var hiBand = new CourtyardRoofDomain.CoverBand(
                14, upper, Set.of(), 1, "hi",
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        var scrubbed = CourtyardRoofDomain.scrubSetbackHoles(List.of(lowBand, hiBand));
        assertEquals(2, scrubbed.size());
        assertTrue(scrubbed.get(0).courtyardCells().isEmpty(),
                "lower yard occupied by higher cover must scrub to empty setback");
        assertTrue(scrubbed.get(1).courtyardCells().isEmpty());

        // True through-courtyard: hole not covered above stays.
        Set<Long> ring = rectRing(0, 0, 11, 11, 3, 3, 8, 8);
        Set<Long> hole = rect(3, 3, 6, 6);
        var ringBand = new CourtyardRoofDomain.CoverBand(
                7, ring, Set.of(), 1, "ring", hole, Set.of(), Set.of(), Set.of(), Set.of());
        var scrubRing = CourtyardRoofDomain.scrubSetbackHoles(List.of(ringBand));
        assertEquals(hole, scrubRing.get(0).courtyardCells());
    }

    @Test
    void cd06_lowerPlatformDoesNotCancelUpperSky() {
        // Lower cover band must not erase upper OPEN_TO_SKY via union removeAll.
        Component mass = csgSteppedCourtyard("cd06m", 12, 12, 3, 10, 10, 3);
        Component roofLow = roof("cd06lo", "cd06m", 0, 2, 0, 12, 12, "flat", 0, 1, "minecraft:stone");
        Component roofHi = roof("cd06hi", "cd06m", 1, 5, 1, 10, 10, "flat", 0, 1, "minecraft:stone");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roofLow, roofHi), BlockPos.ORIGIN, null, null, false);
        var cached = CourtyardRoofAudit.getCache("cd06m");
        assertTrue(cached != null && cached.domain() != null);
        assertTrue(cached.domain().bands().size() >= 1);
        // Upper sky (if present) must survive independently of lower cover.
        for (var band : cached.domain().bands()) {
            LinkedHashSet<Long> sky = new LinkedHashSet<>(band.openToSkyCells());
            sky.removeAll(band.coverableCells());
            for (BlockPatch p : patches) {
                if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
                if (!isRoofBlock(p.targetBlock())) continue;
                if (Math.abs(p.dy() - band.elevationY()) > 2) continue;
                long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
                assertFalse(sky.contains(xz),
                        "band elev=" + band.elevationY() + " sky must stay open");
            }
        }
    }

    @Test
    void cd07_foreignHostSolidCollisionAtEaveHeight() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("cd07", ring, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        Component foreign = mass("foreign", 9, 0, 4, 4, 6); // overlaps outer eave probes in XZ
        var report = CourtyardEaveCapability.evaluate(
                domain, boundary, Map.of(), List.of(foreign), Map.of(), 1);
        assertTrue(report.findings().stream().anyMatch(f ->
                        f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST)
                        || report.allowedOuterProbes().stream().noneMatch(p -> {
                    int x = MassBooleanComposition.unpackX(p);
                    return x >= 9;
                }),
                () -> "foreign solid must deny or exclude colliding outer probes: " + report);
    }

    @Test
    void cd08_verticallySeparatedHostNotFalseDeny() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("cd08", ring, ProtectedVoidIndex.Snapshot.empty());
        // Foreign mass high above eave — XZ overlap must not false-deny at eave Y.
        Component foreign = mass("hi", 0, 0, 10, 10, 4);
        foreign = new Component(foreign.componentType(), foreign.slotId(),
                new Vec3i(0, 20, 0), foreign.dimensions(), foreign.features(), foreign.params());
        var report = CourtyardEaveCapability.evaluate(
                domain, CourtyardRoofBoundary.extract(domain),
                Map.of(), List.of(foreign), Map.of(), 1);
        assertFalse(report.findings().stream().anyMatch(f ->
                        f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST),
                () -> "Y-separated foreign must not DENY_FOREIGN_HOST: " + report);
        assertFalse(report.allowedOuterProbes().isEmpty()
                        && report.allowedInnerProbes().isEmpty(),
                "legal eaves should remain for Y-separated foreign");
    }

    @Test
    void cd11_simpleCornersContinuousAnnular() {
        var spec = new CourtyardRectangularRoofGeometry.Spec(12, 12, 3, 3, 8, 8, 2);
        int corner = CourtyardRectangularRoofGeometry.annularRun(spec, 1, 1);
        int east = CourtyardRectangularRoofGeometry.annularRun(spec, 2, 1);
        int south = CourtyardRectangularRoofGeometry.annularRun(spec, 1, 2);
        assertTrue(corner >= 0 && east >= 0 && south >= 0);
        assertTrue(Math.abs(corner - east) <= 1);
        assertTrue(Math.abs(corner - south) <= 1);
        // Diagonal ray off the outer eave must not collapse via min(dx,dz) (P0-01).
        int diag = CourtyardRectangularRoofGeometry.annularRun(spec, 2, 1);
        assertTrue(diag > 0, "diagonal courtyard ray must not be a false eave valley");
        assertEquals(diag, CourtyardRectangularRoofGeometry.annularRun(spec, 1, 2),
                "symmetric diagonal rays must match under Chebyshev inner distance");
        var hip = CourtyardRectangularRoofGeometry.surfaceRole(spec, 1, 1);
        if (hip == CourtyardRectangularRoofGeometry.SurfaceRole.HIP_CORNER) {
            assertEquals("", CourtyardRectangularRoofGeometry.uphillFacing(spec, 1, 1),
                    "hip corner must not keep a single stair facing");
        }
    }

    @Test
    void cd09_zeroOverhangNoExtraEave() {
        Component mass = courtyardMass("cd09m", 0, 0, 0, 12, 12, 5, 0.4);
        Component roof = roof("cd09r", "cd09m", 0, 4, 0, 12, 12, "flat", 0, 1, "minecraft:stone");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        var cached = CourtyardRoofAudit.getCache("cd09m");
        assertTrue(cached != null && cached.eaveReport() != null);
        assertTrue(cached.eaveReport().allowedInnerProbes().isEmpty(),
                "overhang=0 must not authorize inner probes");
        assertTrue(cached.eaveReport().allowedOuterProbes().isEmpty(),
                "overhang=0 must not authorize outer probes");
    }

    @Test
    void cd10_materialAndBlockStatePreserved() {
        Component mass = courtyardMass("cd10m", 0, 0, 0, 12, 12, 5, 0.4);
        Component roof = roof("cd10r", "cd10m", 0, 4, 0, 12, 12, "flat", 0, 1,
                "minecraft:deepslate_tiles");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertTrue(patches.stream().anyMatch(p ->
                        p != null && BlockPatch.PLACE.equals(p.action())
                                && p.targetBlock() != null
                                && p.targetBlock().contains("deepslate")),
                "authored roof material must appear in places");
    }

    @Test
    void cd12_nonzeroSlotTranslation() {
        Component mass = courtyardMass("cd12m", 0, 0, 0, 12, 12, 5, 0.4);
        Component roof = roof("cd12r", "cd12m", 0, 4, 0, 12, 12, "flat", 1, 1, "minecraft:stone");
        LlmPlan p = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false, List.of(
                        new Slot("main", new Vec3i(5, 2, -3), null, null, null, null))))
                .components(List.of(mass, roof))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                p, new BlockPos(10, 64, 20), null, null, false);
        assertFalse(patches.isEmpty());
        assertTrue(patches.stream().anyMatch(bp -> bp.dx() != 0 || bp.dz() != 0));
    }

    @Test
    void cd13_occupancyRefuseFullRollback() {
        var patches = List.of(
                new BlockPatch(BlockPatch.PLACE, 2, 5, 2, "minecraft:oak_slab"),
                new BlockPatch(BlockPatch.PLACE, 3, 5, 2, "minecraft:oak_slab"));
        Map<Long, String> occ = Map.of(
                MassBooleanComposition.pack3(2, 5, 2), "foreign");
        var accepted = CourtyardEaveEmit.simulateAccept(patches, occ, "roof");
        assertTrue(accepted.isEmpty(), "foreign collision must refuse entire candidate set");
    }

    @Test
    void cd14_auditToggleIdentical() {
        Component mass = courtyardMass("cd14m", 0, 0, 0, 12, 12, 5, 0.4);
        Component roof = roof("cd14r", "cd14m", 0, 4, 0, 12, 12, "hip", 1, 3, "minecraft:spruce_stairs");
        roof.params().put("design_rise", 3);
        CourtyardRoofAudit.setEnabled(true);
        List<BlockPatch> a = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        CourtyardRoofAudit.clear();
        CourtyardRoofAudit.setEnabled(false);
        List<BlockPatch> b = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertEquals(normalize(a), normalize(b));
    }

    @Test
    void cd15_historicalSolidRectAndLShapeUnchangedByCourtyardPath() {
        // Solid rectangle: courtyard annular detector must stay inactive; roof still compiles.
        Component solid = mass("cd15s", 0, 0, 10, 8, 4);
        Component solidRoof = roof("cd15sr", "cd15s", 0, 3, 0, 10, 8, "gable", 1, 3, "minecraft:oak_stairs");
        solidRoof.params().put("design_rise", 3);
        solidRoof.params().put("ridge_axis", "z");
        List<BlockPatch> solidPatches = ComponentPlanCompiler.compile(
                plan(solid, solidRoof), BlockPos.ORIGIN, null, null, false);
        assertFalse(solidPatches.isEmpty(), "solid gable must compile");
        assertTrue(CourtyardRoofAudit.getCache("cd15s") == null
                        || CourtyardRoofAudit.getCache("cd15s").domain() == null
                        || CourtyardRoofAudit.getCache("cd15s").domain().enclosedCourtyardCells().isEmpty(),
                "solid mass must not invent enclosed courtyard");

        // L-shape mass: must not be forced through rectangular courtyard annular.
        Component ell = mass("cd15l", 0, 0, 12, 10, 4);
        Map<String, Object> lp = new HashMap<>(ell.params());
        lp.put("plan_pattern", "l_shape");
        lp.put("l_corner", "NE");
        lp.put("pattern_size", 5);
        ell = new Component(ell.componentType(), ell.slotId(), ell.relativePosition(),
                ell.dimensions(), ell.features(), lp);
        Component ellRoof = roof("cd15lr", "cd15l", 0, 3, 0, 12, 10, "hip", 1, 3, "minecraft:oak_stairs");
        ellRoof.params().put("design_rise", 3);
        List<BlockPatch> ellPatches = ComponentPlanCompiler.compile(
                plan(ell, ellRoof), BlockPos.ORIGIN, null, null, false);
        assertFalse(ellPatches.isEmpty(), "L-shape hip must compile");
        var ellCache = CourtyardRoofAudit.getCache("cd15l");
        if (ellCache != null && ellCache.domain() != null) {
            assertTrue(ellCache.domain().enclosedCourtyardCells().isEmpty(),
                    "L recess must not become enclosed courtyard");
        }

        // Fidelity courtyard thick-wall plan still compiles (historical fixture smoke).
        try {
            String json = java.nio.file.Files.readString(
                    java.nio.file.Path.of("src/test/resources/plans/fidelity/courtyard_thick_wall_roof.json"));
            LlmPlan fidelity = com.formacraft.common.llm.parser.LlmPlanParser.parse(json);
            List<BlockPatch> fidelityPatches = ComponentPlanCompiler.compile(
                    fidelity, BlockPos.ORIGIN, null, null, false);
            assertFalse(fidelityPatches.isEmpty(), "courtyard_thick_wall_roof fidelity must compile");
        } catch (Exception e) {
            throw new AssertionError("fidelity courtyard plan failed: " + e.getMessage(), e);
        }
    }

    @Test
    void cd15b_towerPavilionSmokeUnchanged() {
        Component tower = mass("cd15t", 0, 0, 6, 6, 12);
        Map<String, Object> tp = new HashMap<>(tower.params());
        tp.put("hollow", true);
        tower = new Component("TOWER", "main", tower.relativePosition(),
                new Dimensions(6, 6, 12), tower.features(), tp);
        Component cap = roof("cd15tr", "cd15t", 0, 11, 0, 6, 6, "pyramid", 1, 3, "minecraft:stone_brick_stairs");
        cap.params().put("design_rise", 3);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(tower, cap), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty(), "tower pyramid must compile under D.1");
    }

    @Test
    void cdAnnularGeometryUnit_ridgeOnWing() {
        var spec = new CourtyardRectangularRoofGeometry.Spec(12, 12, 3, 3, 8, 8, 2);
        int mid = CourtyardRectangularRoofGeometry.annularRun(spec, 1, 6);
        int inner = CourtyardRectangularRoofGeometry.annularRun(spec, 2, 6);
        int outer = CourtyardRectangularRoofGeometry.annularRun(spec, 0, 6);
        assertTrue(mid >= inner && mid >= outer);
        assertEquals(0, outer);
        assertEquals(0, inner);
    }

    @Test
    void taskD8_exportRectPitchedSample() throws Exception {
        Path docsDir = Path.of("docs/architecture/samples/phase_02_4_2_4_d/exports");
        Path reportDir = Path.of("build/reports/phase_02_4_2_4_d/samples");
        Files.createDirectories(docsDir);
        Files.createDirectories(reportDir);

        Component mass = courtyardMass("d8m", 0, 0, 0, 16, 16, 5, 0.4);
        Component roof = roof("d8r", "d8m", 0, 4, 0, 16, 16, "hip", 1, 4, "minecraft:spruce_stairs");
        roof.params().put("design_rise", 4);
        roof.params().put("roof_block", "minecraft:spruce_planks");
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty(), "D8 sample must compile");
        var cached = CourtyardRoofAudit.getCache("d8m");
        assertTrue(cached != null && cached.domain() != null);

        StringBuilder sb = new StringBuilder();
        sb.append("sample=sampleA_rect_courtyard_pitched\n");
        sb.append("host=").append(cached.domain().hostId()).append('\n');
        sb.append("roofWriter=d8r\n");
        sb.append("roofType=hip\n");
        sb.append("overhang=1\n");
        sb.append("designRise=4\n");
        sb.append("completeness=").append(cached.domain().completeness()).append('\n');
        sb.append("skyCells=").append(skyCore(cached.domain()).size()).append('\n');
        sb.append("courtyardCells=")
                .append(cached.domain().enclosedCourtyardCells().size()).append('\n');
        if (cached.eaveReport() != null) {
            sb.append("allowInner=").append(cached.eaveReport().allowedInnerProbes().size()).append('\n');
            sb.append("allowOuter=").append(cached.eaveReport().allowedOuterProbes().size()).append('\n');
            sb.append("skyCore=").append(cached.eaveReport().protectedSkyCore().size()).append('\n');
            sb.append("eaveDenied=").append(cached.eaveReport().anyDenied()).append('\n');
        }
        int roofPlaces = 0;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int shown = 0;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!isRoofBlock(p.targetBlock()) && p.dy() < 4) continue;
            if (p.dy() >= 4 && isRoofBlock(p.targetBlock())) {
                roofPlaces++;
                minY = Math.min(minY, p.dy());
                maxY = Math.max(maxY, p.dy());
                if (shown < 64) {
                    sb.append("place=")
                            .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                            .append(':').append(p.targetBlock()).append('\n');
                    shown++;
                }
            }
        }
        // Classify a few eave (minY) vs ridge (maxY) cells for joint review.
        int eaveShown = 0;
        int ridgeShown = 0;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!isRoofBlock(p.targetBlock())) continue;
            if (p.dy() == minY && eaveShown < 12) {
                sb.append("eave=")
                        .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                        .append(':').append(p.targetBlock()).append('\n');
                eaveShown++;
            } else if (p.dy() == maxY && ridgeShown < 12) {
                sb.append("ridge=")
                        .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                        .append(':').append(p.targetBlock()).append('\n');
                ridgeShown++;
            }
        }
        sb.append("roofPlaces=").append(roofPlaces).append('\n');
        sb.append("roofYRange=").append(minY).append("..").append(maxY).append('\n');
        sb.append("eaveSamples=").append(eaveShown).append('\n');
        sb.append("ridgeSamples=").append(ridgeShown).append('\n');
        sb.append("totalPlaces=").append(patches.size()).append('\n');
        assertNoSkySealed(patches, cached.domain());
        assertTrue(maxY > minY, "sample must show pitched rise");
        assertTrue(eaveShown > 0 && ridgeShown > 0, "sample must export both eave and ridge cells");
        Files.writeString(docsDir.resolve("sampleA_rect_courtyard_pitched.txt"),
                sb.toString(), StandardCharsets.UTF_8);
        Files.writeString(reportDir.resolve("sampleA_rect_courtyard_pitched.txt"),
                sb.toString(), StandardCharsets.UTF_8);
        assertTrue(Files.size(docsDir.resolve("sampleA_rect_courtyard_pitched.txt")) > 120);
    }

    // ---- helpers ----

    private static void assertNoSkySealed(List<BlockPatch> patches, CourtyardRoofDomain.Analysis domain) {
        Set<Long> sky = skyCore(domain);
        if (sky.isEmpty()) return;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!isRoofBlock(p.targetBlock())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            assertFalse(sky.contains(xz),
                    "roof must not seal OPEN_TO_SKY at " + p.dx() + "," + p.dz());
        }
    }

    private static Set<Long> skyCore(CourtyardRoofDomain.Analysis domain) {
        LinkedHashSet<Long> sky = new LinkedHashSet<>();
        if (domain.bands() != null) {
            for (var b : domain.bands()) {
                if (b == null) continue;
                LinkedHashSet<Long> holes = new LinkedHashSet<>(b.openToSkyCells());
                holes.removeAll(b.coverableCells());
                sky.addAll(holes);
            }
        }
        if (sky.isEmpty()) sky.addAll(domain.openToSkyCells());
        return sky;
    }

    private static int countRoofish(List<BlockPatch> patches, int minY) {
        int n = 0;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (p.dy() >= minY && isRoofBlock(p.targetBlock())) n++;
        }
        return n;
    }

    private static boolean isRoofBlock(String block) {
        if (block == null) return false;
        String b = block.toLowerCase();
        // Mass walls use stone_bricks / oak_planks floors — do not treat them as roof seals.
        if (b.contains("stone_brick") || b.contains("wall") || b.contains("log")
                || b.contains("door") || b.contains("glass") || b.contains("air")) {
            return false;
        }
        if (b.contains("stair") || b.contains("slab") || b.contains("roof")
                || b.contains("tile") || b.contains("copper")) {
            return true;
        }
        // Explicit flat roof materials used in these fixtures.
        return b.equals("minecraft:stone")
                || b.startsWith("minecraft:stone[")
                || b.contains("deepslate_tile")
                || b.contains("spruce_plank");
    }

    private static List<String> normalize(List<BlockPatch> patches) {
        List<String> out = new ArrayList<>();
        for (BlockPatch p : patches) {
            if (p == null) continue;
            out.add(p.action() + ":" + p.dx() + "," + p.dy() + "," + p.dz() + ":" + p.targetBlock());
        }
        out.sort(String::compareTo);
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

    private static Component csgSteppedCourtyard(
            String id, int w1, int d1, int h1, int w2, int d2, int h2
    ) {
        Component c = mass(id, 0, 0, w1, d1, h1 + h2);
        Map<String, Object> p = new HashMap<>(c.params());
        int ox = Math.max(0, (w1 - w2) / 2);
        int oz = Math.max(0, (d1 - d2) / 2);
        p.put("masses", List.of(
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", w1, "depth", d1, "height", h1)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", 2, "y", 1, "z", 2),
                        "dimensions", Map.of("width", w1 - 4, "depth", d1 - 4, "height", h1 - 1)),
                Map.of("operation", "add",
                        "offset", Map.of("x", ox, "y", h1, "z", oz),
                        "dimensions", Map.of("width", w2, "depth", d2, "height", h2)),
                Map.of("operation", "subtract",
                        "offset", Map.of("x", ox + 2, "y", h1, "z", oz + 2),
                        "dimensions", Map.of("width", Math.max(1, w2 - 4), "depth", Math.max(1, d2 - 4),
                                "height", h2))
        ));
        return new Component(c.componentType(), c.slotId(), c.relativePosition(),
                c.dimensions(), c.features(), p);
    }

    private static Component roof(
            String id, String host, int x, int y, int z, int w, int d,
            String roofType, int overhang, int height, String block
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_component_id", host);
        p.put("host_id", host);
        p.put("roof_type", roofType);
        p.put("overhang", overhang);
        p.put("anchor_mode", "min_corner");
        p.put("roof_block", block);
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(1, height)), List.of(), p);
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
