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
    void er02_samePitchDifferentRidgeHeight_surfaceIntersection() {
        // Same rise, different attach/ridge band, orthogonal ridges → real intersection.
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "a", rect(4, 1, 8, 6), 3, 3);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "b", rect(0, 0, 10, 10), 6, 3);
        var rr = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Vertical.SURFACE_INTERSECTION, rr.vertical(),
                () -> "same-pitch different ridge band must intersect: " + rr);
        assertTrue(rr.intersection().intersects(), () -> String.valueOf(rr.intersection()));
    }

    @Test
    void er03_differentPitch_localIntersectionCurve() {
        // Height bands must overlap so slopes can cross (not pure vertical separation).
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 1, 8, 6), 3, 5);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 12, 10), 5, 4);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "different-pitch ortho pair must be executable: " + plan);
        assertTrue(plan.evidence().intersects());
        assertFalse(plan.localBand().isEmpty());
        assertFalse(plan.seamCells3d().isEmpty() || plan.grantCells3d().isEmpty(),
                () -> "need 3D seam/grant cells: " + plan);
        assertTrue(plan.relation().heightDeltaMin() != plan.relation().heightDeltaMax()
                        || !plan.evidence().crossingEdges().isEmpty()
                        || !plan.evidence().discreteIntersectCells().isEmpty(),
                () -> "different pitch must show height span or crossings: " + plan);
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
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 2, 8, 6), 3, 5);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 10, 10), 5, 4);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "ER07 requires executable plan: " + plan);

        List<BlockPatch> patchesLow = voxelsFromSurface(low, "minecraft:oak_stairs[facing=east,half=bottom]");
        List<BlockPatch> patchesHigh = voxelsFromSurface(high, "minecraft:stone_stairs[facing=south,half=bottom]");
        Map<Long, String> beforeOutside = placeStateOutside(patchesLow, plan.localBand());
        beforeOutside.putAll(placeStateOutside(patchesHigh, plan.localBand()));
        var trimmed = DifferentEaveLocalJoin.applyRetainedTrim(
                plan, patchesLow, patchesHigh, "lowR", "highR", low, high, Map.of());
        Map<Long, String> afterOutside = placeStateOutside(trimmed.patches(), plan.localBand());
        assertEquals(beforeOutside, afterOutside,
                "outside local band: coords+BlockState must be exact (incl. thickness)");
    }

    @Test
    void er08_interiorOverlapCulledOnlyAuthorized3d() {
        RoofSurfaceQuery.Surface low = gableAlongX("lowR", "wing", rect(4, 2, 8, 6), 3, 5);
        RoofSurfaceQuery.Surface high = gableAlongZ("highR", "main", rect(0, 0, 10, 10), 5, 4);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "ER08 requires executable plan: " + plan);
        Set<Long> authorized = new LinkedHashSet<>(plan.trimCells3dA());
        authorized.addAll(plan.trimCells3dB());
        assertFalse(authorized.isEmpty(), "executable plan must authorize some 3D trim cells");

        // Seed exact authorized trim cells into inputs so removal is observable.
        List<BlockPatch> patchesLow = voxelsFromSurface(low, "minecraft:oak_planks");
        List<BlockPatch> patchesHigh = voxelsFromSurface(high, "minecraft:stone");
        for (long k : plan.trimCells3dA()) {
            patchesLow.add(new BlockPatch(BlockPatch.PLACE,
                    MassBooleanComposition.unpack3X(k),
                    MassBooleanComposition.unpack3Y(k),
                    MassBooleanComposition.unpack3Z(k),
                    "minecraft:oak_planks"));
        }
        for (long k : plan.trimCells3dB()) {
            patchesHigh.add(new BlockPatch(BlockPatch.PLACE,
                    MassBooleanComposition.unpack3X(k),
                    MassBooleanComposition.unpack3Y(k),
                    MassBooleanComposition.unpack3Z(k),
                    "minecraft:stone"));
        }
        Set<Long> beforeKeys = placeKeys(patchesLow);
        beforeKeys.addAll(placeKeys(patchesHigh));
        var trimmed = DifferentEaveLocalJoin.applyRetainedTrim(
                plan, patchesLow, patchesHigh, "lowR", "highR", low, high, Map.of());
        Set<Long> afterLow = placeKeys(trimmed.patchesByWriter().getOrDefault("lowR", List.of()));
        Set<Long> afterHigh = placeKeys(trimmed.patchesByWriter().getOrDefault("highR", List.of()));
        Set<Long> afterKeys = placeKeys(trimmed.patches());
        for (long k : beforeKeys) {
            if (afterKeys.contains(k)) continue;
            assertTrue(authorized.contains(k),
                    "removed cell must be an authorized 3D trim cell, not XZ-band projection");
        }
        // Only the loser writer loses the cell; winner may keep the same XZ/Y.
        for (long k : plan.trimCells3dA()) {
            assertFalse(afterLow.contains(k),
                    "trimA cell must be removed from writer lowR");
        }
        for (long k : plan.trimCells3dB()) {
            assertFalse(afterHigh.contains(k),
                    "trimB cell must be removed from writer highR");
        }
        assertTrue(!plan.trimCells3dA().isEmpty() || !plan.trimCells3dB().isEmpty(),
                "must authorize trim on at least one writer");
        assertTrue(beforeKeys.size() >= afterKeys.size(), "trim must not invent blocks");
        assertTrue(afterLow.size() < placeKeys(patchesLow).size()
                        || afterHigh.size() < placeKeys(patchesHigh).size(),
                "at least one writer must lose cells");
    }

    @Test
    void er08b_verticallySeparatedInBand_notTrimmed() {
        // Shared XZ column: low thickness at Y=2..3, high at Y=10..11 — must keep both.
        long xz = MassBooleanComposition.pack2(5, 5);
        Map<Long, Integer> hLow = Map.of(xz, 3);
        Map<Long, Integer> hHigh = Map.of(xz, 11);
        Map<Long, Set<Integer>> occLow = Map.of(xz, Set.of(2, 3));
        Map<Long, Set<Integer>> occHigh = Map.of(xz, Set.of(10, 11));
        Set<Long> fp = Set.of(xz);
        var low = new RoofSurfaceQuery.Surface(
                "low", "a", "r", fp, fp, fp, Set.of(), hLow, Map.of(), occLow,
                2, false, 2, 1, 5, 5, 5, 5, true);
        var high = new RoofSurfaceQuery.Surface(
                "high", "b", "r", fp, fp, fp, Set.of(), hHigh, Map.of(), occHigh,
                10, true, 2, 1, 5, 5, 5, 5, true);
        var trim = DifferentEaveLocalJoin.buildTrimSets(low, high, fp, fp);
        assertTrue(trim.trimA().isEmpty() && trim.trimB().isEmpty(),
                () -> "vertically separated column must not trim: " + trim);
    }

    @Test
    void er08c_sparseOccupancyIntervalOverlap_notTrimmed() {
        // Counter-example: A={6,10} B={7,8} — interval overlaps, zero duplicate voxels.
        long xz = MassBooleanComposition.pack2(3, 3);
        Set<Long> fp = Set.of(xz);
        Map<Long, Integer> hA = Map.of(xz, 10);
        Map<Long, Integer> hB = Map.of(xz, 8);
        Map<Long, Set<Integer>> occA = Map.of(xz, Set.of(6, 10));
        Map<Long, Set<Integer>> occB = Map.of(xz, Set.of(7, 8));
        var a = new RoofSurfaceQuery.Surface(
                "roof_a", "ha", "r", fp, fp, fp, Set.of(), hA, Map.of(), occA,
                6, false, 2, 4, 3, 3, 3, 3, true);
        var b = new RoofSurfaceQuery.Surface(
                "roof_b", "hb", "r", fp, fp, fp, Set.of(), hB, Map.of(), occB,
                7, true, 2, 1, 3, 3, 3, 3, true);
        var trim = DifferentEaveLocalJoin.buildTrimSets(a, b, fp, fp);
        assertTrue(trim.trimA().isEmpty() && trim.trimB().isEmpty(),
                () -> "sparse non-duplicate occupancy must not trim: " + trim);
    }

    @Test
    void er08d_roofIdRename_doesNotChangeTrimSets() {
        long xz = MassBooleanComposition.pack2(4, 4);
        Set<Long> fp = Set.of(xz);
        Map<Long, Integer> hA = Map.of(xz, 9);
        Map<Long, Integer> hB = Map.of(xz, 9);
        Map<Long, Set<Integer>> occ = Map.of(xz, Set.of(8, 9));
        var a1 = new RoofSurfaceQuery.Surface(
                "roof_a", "ha", "r", fp, fp, fp, Set.of(), hA, Map.of(), occ,
                8, false, 3, 1, 4, 4, 4, 4, true);
        var b1 = new RoofSurfaceQuery.Surface(
                "roof_b", "hb", "r", fp, fp, fp, Set.of(), hB, Map.of(), occ,
                8, true, 2, 1, 4, 4, 4, 4, true);
        var a2 = new RoofSurfaceQuery.Surface(
                "zzz_renamed", "ha", "r", fp, fp, fp, Set.of(), hA, Map.of(), occ,
                8, false, 3, 1, 4, 4, 4, 4, true);
        var b2 = new RoofSurfaceQuery.Surface(
                "aaa_renamed", "hb", "r", fp, fp, fp, Set.of(), hB, Map.of(), occ,
                8, true, 2, 1, 4, 4, 4, 4, true);
        var t1 = DifferentEaveLocalJoin.buildTrimSets(a1, b1, fp, fp);
        var t2 = DifferentEaveLocalJoin.buildTrimSets(a2, b2, fp, fp);
        assertEquals(t1.trimA(), t2.trimA());
        assertEquals(t1.trimB(), t2.trimB());
        assertTrue(t1.trimA().isEmpty() && t1.trimB().isEmpty(),
                "equal-height co-occupancy must seam-only, not ID-trim");
    }

    @Test
    void er08e_emptyRoles_doNotAuthorizeAllPlaceAsTrim() {
        long xz = MassBooleanComposition.pack2(2, 2);
        Set<Long> fp = Set.of(xz);
        Map<Long, Integer> heights = Map.of(xz, 5);
        Map<Long, Set<Integer>> occ = Map.of(xz, Set.of(5));
        var surface = new RoofSurfaceQuery.Surface(
                "r", "h", "r", fp, fp, fp, Set.of(), heights, Map.of(), occ,
                5, false, 1, 0, 2, 2, 2, 2, true);
        net.minecraft.util.math.BlockPos roofCell =
                new net.minecraft.util.math.BlockPos(2, 5, 2);
        net.minecraft.util.math.BlockPos wallCell =
                new net.minecraft.util.math.BlockPos(2, 3, 2);
        assertTrue(DifferentEaveLocalJoin.isAuthorizedRoofSlopeCell(
                roofCell, Set.of(), surface));
        assertFalse(DifferentEaveLocalJoin.isAuthorizedRoofSlopeCell(
                wallCell, Set.of(), surface),
                "empty roles must not authorize non-surface PLACE cells");
        assertFalse(DifferentEaveLocalJoin.isAuthorizedRoofSlopeCell(
                wallCell, Set.of(), null),
                "null surface + empty roles must refuse trim authorization");
    }

    @Test
    void er09_kindDoesNotLumpTouchAsIntersection() {
        // Edge-adjacent parallel gables → not DIFFERENT_EAVE slope trim.
        RoofSurfaceQuery.Surface a = gableAlongX("a", "h1", rect(0, 0, 6, 6), 4, 2);
        RoofSurfaceQuery.Surface b = gableAlongX("b", "h2", rect(6, 0, 6, 6), 5, 2);
        var rr = RoofSpatialRelation.classify(a, b);
        var rel = RoofHighLowRelation.classifyRoofToRoofOnly(a, b, rr);
        assertNotEquals(RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION, rel.kind(),
                () -> "edge-adjacent must not be DIFFERENT_EAVE: " + rel + " / " + rr);
        assertFalse(rel.suggestsDifferentEaveSlopeTrim());
    }

    @Test
    void er09b_sameActualEaveIntersection_notDifferentEaveKind() {
        RoofSurfaceQuery.Surface a = gableAlongX("a", "h1", rect(0, 0, 8, 6), 4, 3);
        RoofSurfaceQuery.Surface b = gableAlongZ("b", "h2", rect(2, 0, 6, 8), 4, 3);
        assertEquals(RoofHighLowRelation.actualEaveHeight(a), RoofHighLowRelation.actualEaveHeight(b));
        var rr = RoofSpatialRelation.classify(a, b);
        if (rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION) {
            var rel = RoofHighLowRelation.classifyRoofToRoofOnly(a, b, rr);
            assertNotEquals(RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION, rel.kind(),
                    () -> "same actual eave must not be DIFFERENT_EAVE: " + rel);
            assertFalse(rel.suggestsDifferentEaveSlopeTrim());
        }
    }

    @Test
    void er10_attachmentYNotEqualActualEave() {
        // All surface heights sit above attachmentY → actual eave ≠ attachmentY.
        Set<Long> fp = rect(0, 0, 5, 5);
        Map<Long, Integer> heights = new LinkedHashMap<>();
        for (long k : fp) heights.put(k, 8);
        Map<Long, Set<Integer>> occ = new LinkedHashMap<>();
        for (long k : fp) occ.put(k, Set.of(7, 8));
        var s = new RoofSurfaceQuery.Surface(
                "r", "h", "r", fp, fp, fp, Set.of(), heights, Map.of(), occ,
                3, false, 2, 5, 0, 4, 0, 4, true);
        int eave = RoofHighLowRelation.actualEaveHeight(s);
        int ridge = RoofHighLowRelation.actualRidgeHeight(s);
        assertEquals(8, eave);
        assertEquals(8, ridge);
        assertNotEquals(s.attachmentY(), eave, "actual eave must differ from attachmentY");
    }

    @Test
    void er11_sameHostDifferentEaveRoofs_viaAuditScan() {
        try (var scope = com.formacraft.common.generation.component.util.RoofSurfaceRegistry.open()) {
            RoofSurfaceQuery.Surface low = gableAlongX("lowR", "sameHost", rect(0, 0, 8, 6), 2, 2);
            RoofSurfaceQuery.Surface high = gableAlongZ("highR", "sameHost", rect(2, 1, 8, 6), 5, 3);
            com.formacraft.common.generation.component.util.RoofSurfaceRegistry.put(low);
            com.formacraft.common.generation.component.util.RoofSurfaceRegistry.put(high);
            Component mass = mass("sameHost", 0, 0, 12, 10, 4); // low mass top — must not hide roofs
            com.formacraft.common.generation.component.util.RoofHighLowAudit.analyzeReadOnly(
                    List.of(mass), Map.of(), WallPresenceQuery.inactive());
            boolean found = false;
            for (var r : RoofHighLowRelation.lastResults()) {
                if (r == null) continue;
                boolean ids = ("lowR".equalsIgnoreCase(r.lowRoofId())
                        && "highR".equalsIgnoreCase(r.highRoofId()))
                        || ("highR".equalsIgnoreCase(r.lowRoofId())
                        && "lowR".equalsIgnoreCase(r.highRoofId()));
                if (ids) {
                    found = true;
                    assertNotEquals(RoofSpatialRelation.Vertical.UNKNOWN, r.roofRoofVertical(),
                            () -> "audit must carry roof↔roof vertical: " + r);
                }
            }
            assertTrue(found, () -> "audit must emit same-host roof↔roof pair: "
                    + RoofHighLowRelation.lastResults());
        } finally {
            RoofHighLowRelation.clearAudit();
        }
    }

    private static int countPlaces(List<BlockPatch> patches) {
        int n = 0;
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p != null && BlockPatch.PLACE.equals(p.action())) n++;
        }
        return n;
    }

    private static Map<Long, String> placeStateOutside(List<BlockPatch> patches, Set<Long> band) {
        Map<Long, String> out = new LinkedHashMap<>();
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            if (band.contains(xz)) continue;
            out.put(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()),
                    p.targetBlock() == null ? "" : p.targetBlock());
        }
        return out;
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
            LinkedHashSet<Integer> ys = new LinkedHashSet<>();
            for (int y = attachY; y <= hi; y++) ys.add(y);
            if (ys.isEmpty()) ys.add(hi);
            occupied.put(e.getKey(), ys);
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
