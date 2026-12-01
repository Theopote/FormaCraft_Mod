package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DifferentEaveLocalJoin;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceIntersection;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.3-E relation + local-join gates (ER01–ER10 analysis/geometry;
 * production COMPOSED samples tracked separately).
 */
class RoofDifferentHeight02423ERelationTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void er01_orthogonalGablesDifferentEave_requiresSurfaceIntersection() {
        // True orthogonal ridges: low slopes in X, high slopes in Z.
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 2, 8, 6), 3, 3);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 10, 10), 6, 4);
        var rr = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, rr.vertical(),
                () -> "orthogonal different-eave must SURFACE_INTERSECTION: " + rr);
        assertTrue(rr.intersection().intersects(),
                () -> "must have crossing/discrete evidence: " + rr.intersection());
        int samples = rr.intersection().crossingEdges().size()
                + rr.intersection().discreteIntersectCells().size()
                + rr.intersection().segments().stream().mapToInt(Set::size).sum();
        assertTrue(samples >= 2,
                () -> "need ≥2 intersection samples (crossings/discrete/segments), not a single point: "
                        + rr.intersection());
        assertTrue(rr.intersection().heightDeltaMin() < 0
                        && rr.intersection().heightDeltaMax() > rr.intersection().heightDeltaMin(),
                () -> "orthogonal slopes should show height-delta span: " + rr.intersection());

        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "local join must be executable: " + plan);
        assertFalse(plan.localBand().isEmpty());
        assertFalse(plan.seamXz().isEmpty());
        // Assert concrete geometry — not a loose OR over unrelated kinds.
        assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, plan.relation().vertical());
        assertEquals(RoofSurfaceIntersection.Kind.SURFACE_INTERSECTION, plan.evidence().kind());
    }

    @Test
    void er02_samePitchDifferentRidgeHeight_stillClassifiesIntersectionOrSeparation() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "a", rect(3, 2, 7, 5), 2, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "b", rect(0, 0, 10, 10), 5, 2);
        var rr = RoofSpatialRelation.classify(low, high);
        assertNotEquals(RoofSpatialRelation.Vertical.UNKNOWN, rr.vertical(), () -> String.valueOf(rr));
        assertTrue(
                rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                        || rr.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION
                        || rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH,
                () -> "expected concrete vertical fact: " + rr);
    }

    @Test
    void er03_differentPitch_localIntersectionCurve() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 1, 8, 6), 3, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 12, 10), 6, 5);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        if (plan.executable()) {
            assertTrue(plan.evidence().intersects());
            assertFalse(plan.curves().isEmpty() || plan.localBand().isEmpty(),
                    () -> "executable plan needs curves/band: " + plan);
            assertTrue(plan.relation().heightDeltaMin() != 0
                            || plan.relation().heightDeltaMax() != 0
                            || !plan.evidence().crossingEdges().isEmpty(),
                    () -> "different pitch must show height delta or crossings: " + plan);
        } else {
            // Honest: if geometry does not cross, must not fake EXECUTABLE.
            assertNotEquals(DifferentEaveLocalJoin.Outcome.EXECUTABLE, plan.outcome());
        }
    }

    @Test
    void er04_projectedOverlapButVerticalSeparation_notForcedJoin() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "a", rect(0, 0, 6, 6), 2, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "b", rect(1, 1, 4, 4), 20, 2);
        var rr = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, rr.vertical(),
                () -> "tall separation must be VERTICAL_SEPARATION: " + rr);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertEquals(DifferentEaveLocalJoin.Outcome.VERTICAL_SEPARATION, plan.outcome());
        assertFalse(plan.executable());
    }

    @Test
    void er05_lowRoofToHighWall_entersWallPathNotSlopeCompose() {
        try (var geo = BuildingGeometryContext.open()) {
            Component main = mass("main", 0, 0, 10, 8, 10);
            BuildingGeometryContext.getOrResolve(main);
            WallPresenceQuery walls = new DomainShellWallPresence(main, null);
            RoofSurfaceQuery.Surface low = gableAlongX("wingR", "wing", rect(10, 2, 6, 4), 3, 2);
            var rel = RoofHighLowRelation.classify(low, main, null, null, null, walls);
            assertTrue(rel.suggestsLowerRoofToWall()
                            || rel.kind() == RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL
                            || rel.wallContact().contactClass()
                            == RoofWallContact.ContactClass.ACTUAL_WALL,
                    () -> "low→wall must be wall path: " + rel);
            assertNotEquals(RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION, rel.kind(),
                    "must not force slope-compose for wall abutment");
            assertFalse(rel.suggestsDifferentEaveSlopeTrim());
        }
    }

    @Test
    void er06_eaveTouchOnly_notSlopeTrim() {
        // Adjacent eaves along X — edge touch / eave contact, no forced slope trim.
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "a", rect(8, 0, 4, 6), 4, 2);
        RoofSurfaceQuery.Surface high = gableAlongX("highR", "b", rect(0, 0, 8, 6), 5, 2);
        var rr = RoofSpatialRelation.classify(low, high);
        assertFalse(rr.vertical() == RoofSpatialRelation.Vertical.UNKNOWN
                        && rr.horizontal() == RoofSpatialRelation.Horizontal.UNKNOWN,
                () -> "eave-adjacent pair must classify: " + rr);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertFalse(plan.executable(),
                () -> "eave-only must not authorize slope trim: " + plan);
        assertTrue(
                plan.outcome() == DifferentEaveLocalJoin.Outcome.EAVE_CONTACT_ONLY
                        || plan.outcome() == DifferentEaveLocalJoin.Outcome.TOUCH_ONLY
                        || plan.outcome() == DifferentEaveLocalJoin.Outcome.UNSUPPORTED
                        || plan.outcome() == DifferentEaveLocalJoin.Outcome.MISSING_EVIDENCE
                        || plan.outcome() == DifferentEaveLocalJoin.Outcome.VERTICAL_SEPARATION,
                () -> "expected non-executable eave outcome: " + plan);
    }

    @Test
    void er07_thicknessPreservedOutsideLocalBand() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 2, 8, 6), 3, 3);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 10, 10), 6, 4);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        if (!plan.executable()) return;

        List<BlockPatch> patchesLow = voxelsFromSurface(low, "minecraft:oak_stairs[facing=east,half=bottom]");
        List<BlockPatch> patchesHigh = voxelsFromSurface(high, "minecraft:stone_stairs[facing=south,half=bottom]");
        int beforeOutside = countPlacesOutside(patchesLow, plan.localBand())
                + countPlacesOutside(patchesHigh, plan.localBand());
        var trimmed = DifferentEaveLocalJoin.applyRetainedTrim(
                plan, patchesLow, patchesHigh, "lowR", "highR", low, high, Map.of());
        int afterOutside = countPlacesOutside(trimmed.patches(), plan.localBand());
        assertEquals(beforeOutside, afterOutside,
                "non-seam / outside local band must be fully retained");
    }

    @Test
    void er08_interiorOverlapCulledOnlyInsideLocalBand() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 2, 8, 6), 3, 3);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 10, 10), 6, 4);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        if (!plan.executable()) return;

        List<BlockPatch> patchesLow = voxelsFromSurface(low, "minecraft:oak_planks");
        List<BlockPatch> patchesHigh = voxelsFromSurface(high, "minecraft:stone");
        int before = countPlaces(patchesLow) + countPlaces(patchesHigh);
        var trimmed = DifferentEaveLocalJoin.applyRetainedTrim(
                plan, patchesLow, patchesHigh, "lowR", "highR", low, high, Map.of());
        int after = countPlaces(trimmed.patches());
        assertTrue(after <= before, "trim must not invent blocks");
        // Cull confined: every removed PLACE must sit in localBand.
        Set<Long> beforeKeys = placeKeys(patchesLow);
        beforeKeys.addAll(placeKeys(patchesHigh));
        Set<Long> afterKeys = placeKeys(trimmed.patches());
        for (long k : beforeKeys) {
            if (afterKeys.contains(k)) continue;
            int x = MassBooleanComposition.unpack3X(k);
            int z = MassBooleanComposition.unpack3Z(k);
            long xz = MassBooleanComposition.pack2(x, z);
            assertTrue(plan.localBand().contains(xz),
                    "removed cell must be inside local intersection band");
        }
    }

    @Test
    void er09_kindDoesNotLumpTouchAsIntersection() {
        RoofSurfaceQuery.Surface a = gableAlongX("a", "h1", rect(0, 0, 6, 6), 4, 2);
        RoofSurfaceQuery.Surface b = gableAlongX("b", "h2", rect(5, 0, 6, 6), 5, 2);
        var rr = RoofSpatialRelation.classify(a, b);
        var rel = RoofHighLowRelation.classify(a, null, null, b, rr);
        if (rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH) {
            assertEquals(RoofHighLowRelation.Kind.SURFACE_TOUCH, rel.kind());
            assertFalse(rel.suggestsDifferentEaveSlopeTrim());
        }
        if (rr.vertical() == RoofSpatialRelation.Vertical.COINCIDENT_SURFACE) {
            assertEquals(RoofHighLowRelation.Kind.COINCIDENT_SURFACE, rel.kind());
            assertFalse(rel.suggestsDifferentEaveSlopeTrim());
        }
        if (rel.kind() == RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION) {
            assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, rel.roofRoofVertical());
        }
    }

    @Test
    void er10_attachmentYNotEqualActualEave() {
        // Heights start above attachment → actual eave ≠ attachmentY.
        RoofSurfaceQuery.Surface s = gableAlongX("r", "h", rect(0, 0, 5, 5), 3, 3);
        int eave = RoofHighLowRelation.actualEaveHeight(s);
        int ridge = RoofHighLowRelation.actualRidgeHeight(s);
        assertTrue(eave >= s.attachmentY());
        assertTrue(ridge >= eave);
        assertNotEquals(ridge, s.attachmentY(), "ridge must not collapse to attachmentY");
    }

    @Test
    void er11_sameHostDifferentEaveRoofs_analyzedWithoutMassTopFilter() {
        // Same host: low attach + high ridge roof — wall mass filter must not hide roof↔roof.
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "sameHost", rect(0, 0, 8, 6), 2, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "sameHost", rect(2, 1, 8, 6), 5, 3);
        var rr = RoofSpatialRelation.classify(low, high);
        assertNotEquals(RoofSpatialRelation.Vertical.UNKNOWN, rr.vertical(),
                () -> "same-host different eave must classify: " + rr);
        var rel = RoofHighLowRelation.classify(low, null, null, high, rr);
        assertEquals(rr.vertical(), rel.roofRoofVertical(),
                () -> "null-host classify must still carry roof↔roof vertical: " + rel);
        switch (rr.vertical()) {
            case SURFACE_INTERSECTION -> {
                assertEquals(RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION, rel.kind());
                assertTrue(rel.suggestsDifferentEaveSlopeTrim());
            }
            case SURFACE_TOUCH -> {
                assertEquals(RoofHighLowRelation.Kind.SURFACE_TOUCH, rel.kind());
                assertFalse(rel.suggestsDifferentEaveSlopeTrim());
            }
            case COINCIDENT_SURFACE -> {
                assertEquals(RoofHighLowRelation.Kind.COINCIDENT_SURFACE, rel.kind());
                assertFalse(rel.suggestsDifferentEaveSlopeTrim());
            }
            case VERTICAL_SEPARATION -> {
                assertEquals(RoofHighLowRelation.Kind.VERTICAL_SEPARATION, rel.kind());
                assertFalse(rel.suggestsDifferentEaveSlopeTrim());
            }
            default -> assertFalse(rel.suggestsDifferentEaveSlopeTrim(),
                    () -> "non-intersection must not authorize slope trim: " + rel);
        }
    }

    private static int countPlaces(List<BlockPatch> patches) {
        int n = 0;
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p != null && BlockPatch.PLACE.equals(p.action())) n++;
        }
        return n;
    }

    private static int countPlacesOutside(List<BlockPatch> patches, Set<Long> band) {
        int n = 0;
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            if (!band.contains(xz)) n++;
        }
        return n;
    }

    private static Set<Long> placeKeys(List<BlockPatch> patches) {
        Set<Long> out = new LinkedHashSet<>();
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            out.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
        }
        return out;
    }

    private static List<BlockPatch> voxelsFromSurface(RoofSurfaceQuery.Surface s, String block) {
        List<BlockPatch> out = new ArrayList<>();
        for (var e : s.occupiedYsByXz().entrySet()) {
            int x = MassBooleanComposition.unpackX(e.getKey());
            int z = MassBooleanComposition.unpackZ(e.getKey());
            for (int y : e.getValue()) {
                out.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
        }
        if (out.isEmpty()) {
            for (var e : s.surfaceHeightByXz().entrySet()) {
                int x = MassBooleanComposition.unpackX(e.getKey());
                int z = MassBooleanComposition.unpackZ(e.getKey());
                int y = e.getValue();
                out.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
                if (s.thickness() > 1) {
                    out.add(new BlockPatch(BlockPatch.PLACE, x, y - 1, z, block));
                }
            }
        }
        return out;
    }

    private static Set<Long> rect(int x0, int z0, int w, int d) {
        Set<Long> out = new LinkedHashSet<>();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + d; z++) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    /** Ridge parallel to Z (slopes vary with X). */
    private static RoofSurfaceQuery.Surface gableAlongX(
            String id, String host, Set<Long> fp, int attachY, int rise
    ) {
        return gable(id, host, fp, attachY, rise, false);
    }

    /** Ridge parallel to X (slopes vary with Z) — orthogonal to {@link #gableAlongX}. */
    private static RoofSurfaceQuery.Surface gableAlongZ(
            String id, String host, Set<Long> fp, int attachY, int rise
    ) {
        return gable(id, host, fp, attachY, rise, true);
    }

    private static RoofSurfaceQuery.Surface gable(
            String id, String host, Set<Long> fp, int attachY, int rise, boolean ridgeAlongDepth
    ) {
        Map<Long, Integer> heights = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        int midX = (minX + maxX) / 2;
        int midZ = (minZ + maxZ) / 2;
        int r = Math.max(1, rise);
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            int dist = ridgeAlongDepth ? Math.abs(z - midZ) : Math.abs(x - midX);
            heights.put(k, attachY + Math.max(0, r - dist));
        }
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, ridgeAlongDepth, 2, r, minX, maxX, minZ, maxZ, true);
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
}
