package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.CourtyardEaveCapability;
import com.formacraft.common.generation.component.util.CourtyardEaveEmit;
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

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.4-C courtyard exposed-domain / directed-boundary / eave CE01–CE16.
 */
class CourtyardRoof02424CTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void ce01_lowPlatformDoesNotEraseUpperCourtyard() {
        // Host-local: solid floor at y=0 fills courtyard XZ; walls at y=1..3 leave center open.
        Component mass = csgPlatformCourtyard("ce01", 10, 10, 4);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty());
            assertEquals(CourtyardRoofDomain.Completeness.COMPLETE, a.completeness(), a.detail());
            // Exposed tops must still see an inner void — not the full XZ union.
            assertFalse(a.enclosedCourtyardCells().isEmpty(),
                    () -> "upper courtyard must survive low platform: " + a.detail());
            assertTrue(a.bands().stream().allMatch(b -> !b.regionId().isBlank() || b.elevationY() >= 0));
        }
    }

    @Test
    void ce02_multiElevationExposedBands() {
        Component mass = steppedMass("ce02", 12, 8, 3, 6, 6, 3);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty());
            assertTrue(a.bands().size() >= 2,
                    () -> "stepped mass must expose ≥2 bands: " + a.bands().size() + " " + a.detail());
        }
    }

    @Test
    void ce03_nonzeroSlotAndHostOffset() {
        Component mass = courtyardMass("ce03", 5, 0, 7, 10, 10, 4, 0.35);
        Map<String, Slot> slots = Map.of("main",
                new Slot("main", new Vec3i(20, 0, -4), null, null, null, null));
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var a = CourtyardRoofDomain.analyze(mass, ProtectedVoidIndex.Snapshot.empty(), slots);
            assertTrue(a.planOrigin().x() != 0 || a.planOrigin().z() != 0,
                    () -> "plan origin must reflect slot: " + a.planOrigin());
            assertFalse(a.enclosedCourtyardCells().isEmpty());
            // Courtyard cells are in plan-space (shifted).
            int minX = a.enclosedCourtyardCells().stream()
                    .mapToInt(MassBooleanComposition::unpackX).min().orElse(0);
            assertTrue(minX >= 20, () -> "courtyard X should be plan-shifted, minX=" + minX);
        }
    }

    @Test
    void ce04_foreignHostVoidsDoNotPollute() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        Set<Long> foreignPlan = new LinkedHashSet<>();
        for (long xz : rect(40, 40, 3, 3)) {
            foreignPlan.add(MassBooleanComposition.pack3(
                    MassBooleanComposition.unpackX(xz), 2, MassBooleanComposition.unpackZ(xz)));
        }
        var foreign = new ProtectedVoidIndex.Space(
                "foreignYard", "otherHost", ProtectedVoidIndex.Kind.COURTYARD,
                ProtectedVoidIndex.Policy.PROTECT, foreignPlan, Set.of(), Set.of(),
                "test", "OPEN_TO_SKY");
        var snap = new ProtectedVoidIndex.Snapshot(Map.of("foreignYard", foreign), foreignPlan);
        var a = CourtyardRoofDomain.analyzeMask("h", ring, snap);
        assertFalse(a.openToSkyCells().contains(MassBooleanComposition.pack2(40, 40)),
                "foreign host OPEN_TO_SKY must not attach to current cover");
    }

    @Test
    void ce05_coveredAtriumNotOpenToSky() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        Set<Long> plan3 = new LinkedHashSet<>();
        // Mask bands use elevationY=0 — space Y must intersect the band.
        for (long xz : rect(3, 3, 4, 4)) {
            plan3.add(MassBooleanComposition.pack3(
                    MassBooleanComposition.unpackX(xz), 0, MassBooleanComposition.unpackZ(xz)));
        }
        var space = new ProtectedVoidIndex.Space(
                "atrium", "h", ProtectedVoidIndex.Kind.ATRIUM,
                ProtectedVoidIndex.Policy.PROTECT, plan3, Set.of(), Set.of(),
                "test", "COVERED_ATRIUM");
        var a = CourtyardRoofDomain.analyzeMask("h", ring,
                new ProtectedVoidIndex.Snapshot(Map.of("atrium", space), plan3));
        for (long xz : rect(3, 3, 4, 4)) {
            assertFalse(a.openToSkyCells().contains(xz));
        }
    }

    @Test
    void ce06_straightEdgeNotConcave() {
        Set<Long> rect = rect(0, 0, 6, 4);
        var domain = CourtyardRoofDomain.analyzeMask("rect", rect, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        // Pure rectangle: CONCAVE_EDGE only at reflex turns — rectangle outer has CONVEX corners.
        long concave = b.directedEdges().stream()
                .filter(e -> e.type() == CourtyardRoofBoundary.EdgeType.CONCAVE_EDGE).count();
        assertEquals(0, concave, () -> "rectangle must have 0 CONCAVE edges: " + b.detail());
        assertTrue(b.directedEdges().stream().anyMatch(e ->
                e.type() == CourtyardRoofBoundary.EdgeType.CONVEX_EDGE
                        || e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE));
    }

    @Test
    void ce07_courtyardInnerOuterRingsOrdered() {
        Set<Long> ring = rectRing(0, 0, 9, 9, 2, 2, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("r", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        assertTrue(b.rings().size() >= 2, () -> "need ≥2 rings: " + b.detail());
        for (var ringEdges : b.rings()) {
            assertTrue(ringEdges.size() >= 4, "ring too short");
            // Ordered: consecutive edges share vertices.
            for (int i = 0; i < ringEdges.size(); i++) {
                var a = ringEdges.get(i);
                var n = ringEdges.get((i + 1) % ringEdges.size());
                assertEquals(a.endX(), n.startX());
                assertEquals(a.endZ(), n.startZ());
            }
        }
    }

    @Test
    void ce08_oneCellThickRingSeparateInnerOuter() {
        // Ring thickness = 1.
        Set<Long> ring = rectRing(0, 0, 5, 5, 1, 1, 3, 3);
        var domain = CourtyardRoofDomain.analyzeMask("thin", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        assertTrue(b.rings().size() >= 2,
                () -> "thin ring must not merge inner/outer: " + b.detail());
        Set<Integer> ringIds = new LinkedHashSet<>();
        for (var e : b.directedEdges()) ringIds.add(e.ringId());
        assertTrue(ringIds.size() >= 2);
    }

    @Test
    void ce09_outerEaveDeniesForeignHost() {
        Set<Long> cover = rect(0, 0, 4, 4);
        Set<Long> foreign = rect(4, 1, 2, 2);
        var domain = CourtyardRoofDomain.analyzeMask("o", cover, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, b, foreign, 1);
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST),
                () -> "outer into foreign must deny: " + report);
    }

    @Test
    void ce10_innerEaveDeniesForeignHost() {
        Set<Long> ring = rectRing(0, 0, 8, 8, 2, 2, 5, 5);
        // Foreign on first overhang step into yard (ring hole starts at x=2).
        Set<Long> foreign = Set.of(MassBooleanComposition.pack2(2, 3));
        var domain = CourtyardRoofDomain.analyzeMask("i", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, b, foreign, 1);
        assertTrue(report.anyDenied(), () -> "inner foreign path must deny: " + report);
        assertTrue(report.findings().stream().anyMatch(f ->
                        f.verdict() == CourtyardEaveCapability.Verdict.DENY_FOREIGN_HOST),
                () -> "must cite DENY_FOREIGN_HOST: " + report);
    }

    @Test
    void ce11_realOverhangNarrowCourtyard() {
        Set<Long> ring = rectRing(0, 0, 10, 8, 3, 2, 6, 5); // yard width 4
        var domain = CourtyardRoofDomain.analyzeMask("n", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, b, Set.of(), 2);
        assertTrue(report.anyDenied(), () -> "overhang=2 on narrow yard must deny: " + report);
        assertTrue(report.findings().stream().anyMatch(f ->
                        f.verdict() == CourtyardEaveCapability.Verdict.DENY_AUTO_CAP),
                () -> "must cite DENY_AUTO_CAP: " + report);
        assertTrue(report.allowedInnerProbes().isEmpty(), "auto-cap must clear inner allows");
    }

    @Test
    void ce12_openToSkyCellsPreservedAgainstInnerEmit() {
        Set<Long> ring = rectRing(0, 0, 10, 10, 3, 3, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("sky", ring, ProtectedVoidIndex.Snapshot.empty());
        var b = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, b, Set.of(), 1);
        Set<Long> sky = domain.openToSkyCells();
        assertFalse(sky.isEmpty());
        // C.1: rim probes may enter original OPEN_TO_SKY; remaining core must survive.
        LinkedHashSet<Long> remaining = new LinkedHashSet<>(sky);
        remaining.removeAll(report.allowedInnerProbes());
        assertFalse(remaining.isEmpty(), "remaining OPEN_TO_SKY core must stay open");
        var cand = CourtyardEaveEmit.emit("roof", report, 5, "minecraft:oak_slab", 1);
        LinkedHashSet<Long> after = new LinkedHashSet<>(sky);
        for (BlockPatch p : cand.patches()) {
            after.remove(MassBooleanComposition.pack2(p.dx(), p.dz()));
        }
        assertFalse(after.isEmpty(), "emit must preserve OPEN_TO_SKY core");
    }

    @Test
    void ce13_simpleCornersHaveConvexOrOuter() {
        Set<Long> ring = rectRing(0, 0, 8, 8, 2, 2, 5, 5);
        var b = CourtyardRoofBoundary.extract(
                CourtyardRoofDomain.analyzeMask("c", ring, ProtectedVoidIndex.Snapshot.empty()));
        assertFalse(b.directedEdges().isEmpty());
        assertTrue(b.directedEdges().stream().anyMatch(e ->
                e.corner() == CourtyardRoofBoundary.CornerKind.CONVEX
                        || e.type() == CourtyardRoofBoundary.EdgeType.OUTER_EAVE
                        || e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
        // Inner corners keep INNER_EAVE space type (not overwritten by CONCAVE_EDGE).
        assertTrue(b.directedEdges().stream()
                .filter(e -> e.corner() == CourtyardRoofBoundary.CornerKind.CONCAVE
                        || e.corner() == CourtyardRoofBoundary.CornerKind.CONVEX)
                .filter(e -> e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.COURTYARD
                        || e.adjacentSpace() == CourtyardRoofBoundary.AdjacentSpace.OPEN_TO_SKY)
                .allMatch(e -> e.type() == CourtyardRoofBoundary.EdgeType.INNER_EAVE));
    }

    @Test
    void ce14_budgetExceededMarkedIncomplete() {
        // Force AABB flood budget via oversized sparse? Use analyzeMask empty path + direct.
        var incomplete = new CourtyardRoofDomain.Analysis(
                "x", CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED,
                Set.of(), Set.of(), List.of(), List.of(), Set.of(), Set.of(), Set.of(),
                "recess_scan_budget");
        var b = CourtyardRoofBoundary.extract(incomplete);
        assertEquals(CourtyardRoofDomain.Completeness.BUDGET_EXCEEDED, b.completeness());
        var report = CourtyardEaveCapability.evaluate(incomplete, b, Set.of());
        assertTrue(report.anyDenied());
        assertTrue(report.findings().stream().anyMatch(f ->
                f.verdict() == CourtyardEaveCapability.Verdict.INCOMPLETE_EVIDENCE));
    }

    @Test
    void ce15_txnRefuseForeignCollision() {
        var patches = List.of(new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:oak_slab"));
        Map<Long, String> occ = Map.of(
                MassBooleanComposition.pack3(1, 5, 1), "otherWriter");
        var accepted = CourtyardEaveEmit.simulateAccept(patches, occ, "roofA");
        assertTrue(accepted.isEmpty(), "foreign occupancy must refuse full set");
    }

    @Test
    void ce16_existingRectRoofSmoke() {
        Component mass = mass("m", 0, 0, 6, 6, 4);
        Component roof = roof("r", "m", 0, 3, 0, 6, 6);
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(mass, roof), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
    }

    @Test
    void ce17_outerEaveCandidatesFromCapability() {
        // Solid rectangle → outer eaves allowed; emit + simulateAccept must succeed.
        Set<Long> cover = rect(0, 0, 6, 6);
        var domain = CourtyardRoofDomain.analyzeMask("eave", cover, ProtectedVoidIndex.Snapshot.empty());
        var boundary = CourtyardRoofBoundary.extract(domain);
        var report = CourtyardEaveCapability.evaluate(domain, boundary, Set.of(), 1);
        assertFalse(report.allowedOuterProbes().isEmpty(),
                () -> "rectangle must allow outer probes: " + report);
        var cand = CourtyardEaveEmit.emit("rEave", report, 4, "minecraft:oak_slab", 1);
        assertFalse(cand.patches().isEmpty());
        var accepted = CourtyardEaveEmit.simulateAccept(cand.patches(), Map.of(), "rEave");
        assertEquals(cand.patches().size(), accepted.size(), "empty occupancy must accept all eaves");
        for (BlockPatch p : accepted) {
            assertEquals(BlockPatch.PLACE, p.action());
            assertEquals("minecraft:oak_slab", p.targetBlock());
        }
    }

    // ---- helpers ----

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
        // Full slab at y=0, then ring walls above via subtract center on upper box.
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

    private static Component steppedMass(
            String id, int w1, int d1, int h1, int w2, int d2, int h2
    ) {
        Component c = mass(id, 0, 0, w1, d1, h1 + h2);
        Map<String, Object> p = new HashMap<>(c.params());
        p.put("masses", List.of(
                Map.of("operation", "add",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", w1, "depth", d1, "height", h1)),
                Map.of("operation", "add",
                        "offset", Map.of("x", 2, "y", h1, "z", 1),
                        "dimensions", Map.of("width", w2, "depth", d2, "height", h2))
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
