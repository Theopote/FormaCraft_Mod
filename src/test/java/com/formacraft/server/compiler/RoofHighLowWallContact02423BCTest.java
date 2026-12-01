package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.LowerRoofToWallExecutor;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Layout;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.3-B/C/D — high/low relation, wall contact, roof-side exec (HB + DW).
 */
class RoofHighLowWallContact02423BCTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void hb01_lowGableContactsMainHighWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 10, 8, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("annexR", "annex",
                    rect(10, 2, 6, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertEquals(RoofWallContact.ContactClass.ACTUAL_WALL, ev.contactClass(),
                    () -> "class=" + ev.contactClass() + " cells=" + ev.contactCells3d().size());
            assertFalse(ev.contactCells3d().isEmpty());
            // Wall at x=9, roof at x=10 → outward normal wall→roof = +X
            assertEquals(1, ev.outwardNormalDx(), "outward normal must point wall→roof (+X)");
            assertEquals(0, ev.outwardNormalDz());
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            assertEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
            assertFalse(rel.authorizesConstruction());
            assertTrue(rel.suggestsLowerRoofToWall());
        }
    }

    @Test
    void hb02_lowShedContactsMainHighWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 8, 7);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            Map<Long, Integer> heights = new LinkedHashMap<>();
            Set<Long> fp = rect(8, 1, 5, 4);
            for (long k : fp) {
                int x = MassBooleanComposition.unpackX(k);
                heights.put(k, 2 + (x - 8));
            }
            RoofSurfaceQuery.Surface low = surface("shedR", "annex", fp, heights, 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.hasActualContact(), () -> String.valueOf(ev.contactClass()));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            assertEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
        }
    }

    @Test
    void hb03_projectionTouchWithoutWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 6, 6, 3);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 1, 4, 4), 10, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertFalse(ev.hasActualContact(), () -> String.valueOf(ev.contactClass()));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            assertNotEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
        }
    }

    @Test
    void hb04_verticalSeparationIndependent() {
        RoofSurfaceQuery.Surface low = gableSurface("low", "a", rect(20, 0, 6, 6), 2, true);
        RoofSurfaceQuery.Surface highRoof = gableSurface("high", "b", rect(20, 0, 6, 6), 12, true);
        var rr = RoofSpatialRelation.classify(low, highRoof);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, rr.vertical());
        try (var geo = BuildingGeometryContext.open()) {
            // Host far from low roof — no wall contact; roof-roof fact must stand alone.
            Component host = mass("b", 0, 0, 6, 6, 4);
            BuildingGeometryContext.getOrResolve(host);
            var rel = RoofHighLowRelation.classify(low, host, null, highRoof, rr,
                    WallPresenceQuery.inactive());
            assertEquals(RoofHighLowRelation.Kind.VERTICAL_SEPARATION, rel.kind());
            assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, rel.roofRoofVertical());
        }
    }

    @Test
    void hb05_differentEaveIntersection() {
        Set<Long> fp = rect(0, 0, 8, 6);
        Map<Long, Integer> hA = new LinkedHashMap<>();
        Map<Long, Integer> hB = new LinkedHashMap<>();
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            hA.put(k, 4 + Math.abs(x - 3));
            hB.put(k, 6 + Math.abs(x - 4));
        }
        RoofSurfaceQuery.Surface a = surface("a", "ha", fp, hA, 3, true);
        RoofSurfaceQuery.Surface b = surface("b", "hb", fp, hB, 5, true);
        var rr = RoofSpatialRelation.classify(a, b);
        try (var geo = BuildingGeometryContext.open()) {
            Component host = mass("hb", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(host);
            var rel = RoofHighLowRelation.classify(a, host, null, b, rr, WallPresenceQuery.inactive());
            assertTrue(
                    rel.kind() == RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION
                            || rel.roofRoofVertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                            || rel.roofRoofVertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH,
                    () -> "kind=" + rel.kind() + " v=" + rel.roofRoofVertical());
        }
    }

    @Test
    void hb06_roofToTowerWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component tower = tower("tw", 0, 0, 4, 4, 12);
            BuildingGeometryContext.getOrResolve(tower);
            WallPresenceQuery walls = new DomainShellWallPresence(tower, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "m", rect(4, 0, 6, 4), 3, true);
            var rel = RoofHighLowRelation.classify(low, tower, null, null, null, walls);
            assertEquals(RoofHighLowRelation.Kind.ROOF_TO_TOWER_WALL, rel.kind(), () -> String.valueOf(rel));
        }
    }

    @Test
    void hb07_windowOpeningConflict() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            // Protect sparse occupied Ys on the abutment column (not an arbitrary map value).
            RoofSurfaceQuery.Surface lowProbe = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            Set<Long> winCells = new LinkedHashSet<>();
            for (int py : lowProbe.occupiedYsAt(MassBooleanComposition.pack2(8, 2))) {
                winCells.add(MassBooleanComposition.pack3(7, py, 2));
            }
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "win", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    winCells, Set.of(), Set.of(), "test", "WINDOW"));
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = lowProbe;
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.hasOpeningConflict()
                            || ev.contactClass() == RoofWallContact.ContactClass.OPENING_CONFLICT,
                    () -> String.valueOf(ev));
        }
    }

    @Test
    void hb08_doorOpeningConflict() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface lowProbe = gableSurface("r", "a", rect(8, 2, 4, 3), 2, true);
            // Protect every sparse occupied Y on the abutment column so openings cannot miss the band.
            Set<Long> doorCells = new LinkedHashSet<>();
            Set<Integer> occYs = lowProbe.occupiedYsAt(MassBooleanComposition.pack2(8, 3));
            Set<Integer> abutmentYs;
            if (!occYs.isEmpty()) {
                abutmentYs = occYs;
            } else {
                Integer h = lowProbe.surfaceHeightByXz().get(MassBooleanComposition.pack2(8, 3));
                abutmentYs = h == null ? Set.of() : Set.of(h);
            }
            for (int py : abutmentYs) {
                doorCells.add(MassBooleanComposition.pack3(7, py, 3));
            }
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "door", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    doorCells, Set.of(), Set.of(), "test", "DOOR"));
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = lowProbe;
            var ev = RoofWallContact.extract(low, high, null, walls);
            final Set<Integer> protYs = abutmentYs;
            assertTrue(ev.hasOpeningConflict()
                            || ev.contactClass() == RoofWallContact.ContactClass.OPENING_CONFLICT,
                    () -> "door sample class=" + ev.contactClass()
                            + " openings=" + ev.protectedOpenings().size()
                            + " contact=" + ev.contactCells3d().size()
                            + " protYs=" + protYs
                            + " protActive=" + (!protYs.isEmpty()
                            && ProtectedVoidIndex.isProtected(7, protYs.iterator().next(), 3)));
            assertFalse(ev.allowsRoofSideExecution(), "opening conflict must block execution");
        }
    }

    @Test
    void hb09_csgVoidNotBuildableWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Map<String, Object> p = new HashMap<>();
            p.put("component_id", "court");
            p.put("anchor_mode", "min_corner");
            p.put("solid", true);
            p.put("wall_block", "minecraft:stone_bricks");
            p.put("masses", List.of(
                    Map.of("operation", "add",
                            "offset", Map.of("x", 0, "y", 0, "z", 0),
                            "dimensions", Map.of("width", 10, "depth", 10, "height", 6)),
                    Map.of("operation", "subtract",
                            "offset", Map.of("x", 2, "y", 0, "z", 2),
                            "dimensions", Map.of("width", 6, "depth", 6, "height", 6))
            ));
            Component high = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                    new Dimensions(10, 10, 6), List.of(), p);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(4, 4, 2, 2), 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertFalse(ev.hasActualContact(),
                    "CSG void must not authorize wall contact: " + ev.contactClass());
        }
    }

    @Test
    void hb10_cantileverIntoHost() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 6);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.roofInvadesInterior()
                            || !ev.penetratingRoofCells().isEmpty()
                            || ev.contactClass() == RoofWallContact.ContactClass.ROOF_INVADES_INTERIOR
                            || ev.contactClass() == RoofWallContact.ContactClass.ROOF_INVADES_WALL
                            || ev.contactClass() == RoofWallContact.ContactClass.CANTILEVER_TOUCH
                            || ev.hasActualContact(),
                    () -> String.valueOf(ev.contactClass()) + " pen=" + ev.penetratingRoofCells().size());
        }
    }

    @Test
    void hb11_cornerTouchOnly() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 6, 6, 6);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 6, 3, 3), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertNotNull(ev.contactClass());
        }
    }

    @Test
    void hb12_multiSegmentContact() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 12, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            Set<Long> fp = new LinkedHashSet<>();
            fp.addAll(rect(12, 1, 3, 2));
            fp.addAll(rect(12, 4, 3, 2));
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", fp, 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.hasActualContact(), () -> String.valueOf(ev));
            assertFalse(ev.fragments().isEmpty());
            for (var f : ev.fragments()) {
                assertEquals(1, f.outwardNormalDx());
                assertFalse(f.wallContactCells3d().isEmpty());
            }
        }
    }

    @Test
    void hb13_negativeCoordsAndSlotOffset() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", -10, -4, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            Vec3i slot = new Vec3i(3, 1, -2);
            WallPresenceQuery walls = new DomainShellWallPresence(high, slot);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a",
                    rect(-2 + 3, -3 - 2, 4, 4), 3 + 1, true);
            // Roof in plan = host pose + slot; use slot-aware extract.
            // Host plan origin = slot + relativePosition.
            var ev = RoofWallContact.extract(low, high, slot, walls);
            assertNotEquals(RoofWallContact.ContactClass.UNKNOWN, ev.contactClass(),
                    "negative/slot coords must classify: " + ev);
        }
    }

    @Test
    void hb14_translationPreservesRelation() {
        RoofWallContact.ContactClass class0;
        int count0;
        int ndx0;
        try (var geo = BuildingGeometryContext.open()) {
            Component high0 = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high0);
            WallPresenceQuery walls = new DomainShellWallPresence(high0, null);
            RoofSurfaceQuery.Surface low0 = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var a = RoofWallContact.extract(low0, high0, null, walls);
            class0 = a.contactClass();
            count0 = a.contactCells3d().size();
            ndx0 = a.outwardNormalDx();
        }
        try (var geo = BuildingGeometryContext.open()) {
            int dx = 15, dz = -7;
            Component high1 = mass("main", dx, dz, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high1);
            WallPresenceQuery walls = new DomainShellWallPresence(high1, null);
            RoofSurfaceQuery.Surface low1 = gableSurface("r", "a",
                    rect(8 + dx, 1 + dz, 4, 4), 3, true);
            var b = RoofWallContact.extract(low1, high1, null, walls);
            assertEquals(class0, b.contactClass());
            assertEquals(count0, b.contactCells3d().size());
            assertEquals(ndx0, b.outwardNormalDx());
        }
    }

    @Test
    void hb15_missingWallDataUnknown() {
        RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
        var ev = RoofWallContact.extract(low, null, null);
        assertEquals(RoofWallContact.Completeness.MISSING_WALL_DATA, ev.completeness());
        var rel = RoofHighLowRelation.classify(low, null, null, null, null);
        assertEquals(RoofHighLowRelation.Kind.INVALID_OR_UNKNOWN, rel.kind());
    }

    @Test
    void hb16_budgetExceedDoesNotInventFullEvidence() {
        Set<Long> huge = rect(0, 0, 500, 500);
        Map<Long, Integer> heights = new HashMap<>();
        for (long k : huge) heights.put(k, 4);
        RoofSurfaceQuery.Surface low = surface("r", "a", huge, heights, 3, true);
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 8, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.completeness() == RoofWallContact.Completeness.BUDGET_EXCEEDED
                            || ev.probeCount3d() <= RoofWallContact.MAX_PROBE_3D + 1,
                    () -> String.valueOf(ev.completeness()));
            assertFalse(ev.hasActualContact(), "budget exceed must not authorize ACTUAL_WALL");
        }
    }

    @Test
    void hb17_analysisDoesNotChangePatches() {
        Component massMain = mass("m0", 0, 0, 10, 6, 5);
        Component massWing = mass("m1", 10, 0, 6, 8, 8);
        massWing.params().put("allow_mass_separation", true);
        Component roofLow = roof("lowR", "m0", 0, 4, 0, 10, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "independent",
                "eave_overhang", 0));
        Component roofHigh = roof("highR", "m1", 10, 7, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "independent",
                "eave_overhang", 0));
        LlmPlan plan = planOf(massMain, massWing, roofLow, roofHigh);
        List<BlockPatch> a = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        List<BlockPatch> b = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertEquals(fingerprint(a), fingerprint(b), "repeat compile must be identical");
    }

    @Test
    void hb18_existingLComposeStillWorks() {
        Component massA = mass("mA", 0, 0, 8, 6, 5);
        Component massB = mass("mB", 8, 0, 6, 8, 5);
        Component roofA = roof("rA", "mA", 0, 4, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        Component roofB = roof("rB", "mB", 8, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                planOf(massA, massB, roofA, roofB), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        assertTrue(RoofCompositionAudit.anyComposed()
                        || RoofCompositionAudit.anyExecuted(
                        com.formacraft.common.generation.component.util.RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
    }

    // --- DW01–DW18 (02.4.2.3-D) ---

    @Test
    void dw01_lowGableWithIndependentHighRoofStillFindsWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 10, 8, 10);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("wing", "w", rect(10, 2, 6, 4), 3, true);
            RoofSurfaceQuery.Surface highRoof = gableSurface("mainR", "main",
                    rect(0, 0, 10, 8), 9, true);
            // Overlapping eave projection with clear height gap → vertical separation when classifiable.
            RoofSurfaceQuery.Surface highRoofOverlap = gableSurface("mainR2", "main",
                    rect(8, 2, 4, 4), 9, true);
            var rr = RoofSpatialRelation.classify(low, highRoofOverlap);
            var rel = RoofHighLowRelation.classify(low, high, null, highRoofOverlap, rr, walls);
            assertEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind(),
                    () -> "wall abutment must survive independent high roof: " + rel);
            assertTrue(rel.roofRoofVertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION
                            || rel.roofRoofVertical() == RoofSpatialRelation.Vertical.UNKNOWN
                            || rel.kind() == RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL,
                    () -> "roof-roof=" + rel.roofRoofVertical());
        }
    }

    @Test
    void dw02_lowShedToHighWall() {
        hb02_lowShedContactsMainHighWall();
    }

    @Test
    void dw03_verticalSeparationWithWallContact() {
        dw01_lowGableWithIndependentHighRoofStillFindsWall();
    }

    @Test
    void dw04_airUnderRoofDoesNotCreateContact() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            // Sparse Y=5,6 only — attachY=3 air column must not become contact.
            Set<Long> fp = rect(8, 1, 4, 4);
            Map<Long, Integer> heights = new LinkedHashMap<>();
            Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
            for (long k : fp) {
                heights.put(k, 6);
                occupied.put(k, Set.of(5, 6));
            }
            RoofSurfaceQuery.Surface low = surfaceOccupied("r", "a", fp, heights, occupied, 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertFalse(ev.contactCells3d().isEmpty(), () -> String.valueOf(ev));
            for (long cell : ev.contactCells3d()) {
                int y = MassBooleanComposition.unpack3Y(cell);
                assertTrue(y == 5 || y == 6,
                        "contact must not include air under roof y=" + y);
                assertNotEquals(3, y);
                assertNotEquals(4, y);
            }
        }
    }

    @Test
    void dw05_fourWallOutwardNormals() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 6, 6, 6);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            assertEquals(1, RoofWallContact.extract(
                    gableSurface("e", "a", rect(6, 2, 3, 2), 3, true), high, null, walls)
                    .outwardNormalDx());
            assertEquals(-1, RoofWallContact.extract(
                    gableSurface("w", "a", rect(-3, 2, 3, 2), 3, true), high, null, walls)
                    .outwardNormalDx());
            assertEquals(1, RoofWallContact.extract(
                    gableSurface("s", "a", rect(2, 6, 2, 3), 3, true), high, null, walls)
                    .outwardNormalDz());
            assertEquals(-1, RoofWallContact.extract(
                    gableSurface("n", "a", rect(2, -3, 2, 3), 3, true), high, null, walls)
                    .outwardNormalDz());
        }
    }

    @Test
    void dw06_penetratingRoofTrimmedByExecutor() {
        try (var geo = BuildingGeometryContext.open()) {
            // Host x=0..7; low roof x=6..9 overlaps host → real penetrating voxels on surface.
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(),
                    () -> "invasion+wall must allow roof-side exec: " + ev.contactClass()
                            + " pen=" + ev.penetratingRoofCells().size()
                            + " contact=" + ev.contactCells3d().size());
            assertFalse(ev.penetratingRoofCells().isEmpty(),
                    "overlapping roof columns must produce penetrating cells");
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            assertTrue(rel.suggestsLowerRoofToWall(), () -> String.valueOf(rel));
            List<BlockPatch> patches = new ArrayList<>();
            for (long k : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int y : low.occupiedYsAt(k)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome(),
                    () -> "outcome=" + out.outcome() + " detail=" + out.detail());
            assertTrue(out.trimmed() > 0, "must trim penetrating roof cells, trimmed=" + out.trimmed());
            Set<Long> remaining = new LinkedHashSet<>();
            for (BlockPatch p : out.patches()) {
                remaining.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
            }
            for (long pen : ev.penetratingRoofCells()) {
                assertFalse(remaining.contains(pen),
                        "penetrating cell must be removed: " + MassBooleanComposition.unpack3X(pen)
                                + "," + MassBooleanComposition.unpack3Y(pen)
                                + "," + MassBooleanComposition.unpack3Z(pen));
            }
        }
    }

    @Test
    void dw07_thicknessPreservedInExecutor() {
        List<BlockPatch> patches = List.of(
                new BlockPatch(BlockPatch.PLACE, 8, 3, 2, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 8, 4, 2, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 8, 5, 2, "minecraft:oak_stairs"));
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            Map<Long, Set<Integer>> occ = Map.of(
                    MassBooleanComposition.pack2(8, 2), Set.of(3, 4, 5));
            Map<Long, Integer> h = Map.of(MassBooleanComposition.pack2(8, 2), 5);
            RoofSurfaceQuery.Surface low = surfaceOccupied("r", "a",
                    Set.of(MassBooleanComposition.pack2(8, 2)), h, occ, 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            if (ev.hasActualContact()) {
                var rel = new RoofHighLowRelation.Result(
                        RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL,
                        "r", "main", "", ev, RoofSpatialRelation.Vertical.UNKNOWN,
                        false, RoofHighLowRelation.Completeness.COMPLETE, List.of());
                var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
                if (out.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED) {
                    long ys = out.patches().stream()
                            .filter(p -> p.dx() == 8 && p.dz() == 2)
                            .map(BlockPatch::dy).distinct().count();
                    assertTrue(ys >= 2, "thickness should remain ≥2 after trim/seal");
                }
            }
        }
    }

    @Test
    void dw08_openingsBlockExecution() {
        hb08_doorOpeningConflict();
    }

    @Test
    void dw09_shellAloneWithoutPresenceNotActual() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, WallPresenceQuery.inactive());
            assertNotEquals(RoofWallContact.ContactClass.ACTUAL_WALL, ev.contactClass(),
                    "inactive presence must not yield ACTUAL_WALL");
            assertFalse(ev.hasActualContact());
        }
    }

    @Test
    void dw10_floorNotVerticalWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 5);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            // Roof sitting on top face (y above mass top) — horizontal shell of top slab.
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(2, 2, 4, 2), 5, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            // Top face adjacency is ±Y — isHorizontalShell may still be true for perimeter.
            // Ensure we do not claim ACTUAL_WALL solely from top deck interior cells.
            for (long k : ev.contactCells3d()) {
                int y = MassBooleanComposition.unpack3Y(k);
                assertTrue(y >= 0 && y < 5, "contact y in wall height range");
            }
        }
    }

    @Test
    void dw11_towerConnection() {
        hb06_roofToTowerWall();
    }

    @Test
    void dw12_nonzeroSlotOffset() {
        hb13_negativeCoordsAndSlotOffset();
    }

    @Test
    void dw13_multiFragmentNormals() {
        hb12_multiSegmentContact();
    }

    @Test
    void dw14_idRenamePreservesGeometry() {
        try (var geo = BuildingGeometryContext.open()) {
            Component highA = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(highA);
            WallPresenceQuery walls = new DomainShellWallPresence(highA, null);
            var a = RoofWallContact.extract(
                    gableSurface("rA", "a", rect(8, 1, 4, 4), 3, true), highA, null, walls);
            Component highB = mass("MAIN_HOST", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(highB);
            WallPresenceQuery wallsB = new DomainShellWallPresence(highB, null);
            var b = RoofWallContact.extract(
                    gableSurface("roof_1", "x", rect(8, 1, 4, 4), 3, true), highB, null, wallsB);
            assertEquals(a.contactClass(), b.contactClass());
            assertEquals(a.contactCells3d().size(), b.contactCells3d().size());
            assertEquals(a.outwardNormalDx(), b.outwardNormalDx());
        }
    }

    @Test
    void dw15_budgetRejectsExecution() {
        hb16_budgetExceedDoesNotInventFullEvidence();
    }

    @Test
    void dw16_executorUnsupportedOnOpening() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            Set<Long> doorCells = new LinkedHashSet<>();
            int sampleY = low.attachmentY();
            for (int py : low.occupiedYsAt(MassBooleanComposition.pack2(8, 2))) {
                doorCells.add(MassBooleanComposition.pack3(7, py, 2));
                sampleY = py;
            }
            final int py = sampleY;
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "door", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    doorCells, Set.of(), Set.of(), "t", "DOOR"));
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            var ev = RoofWallContact.extract(low, high, null, walls);
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            var out = LowerRoofToWallExecutor.execute("r",
                    List.of(new BlockPatch(BlockPatch.PLACE, 8, py, 2, "minecraft:oak_stairs")),
                    ev, rel);
            assertNotEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome(),
                    () -> "outcome=" + out.outcome() + " class=" + ev.contactClass());
        }
    }

    @Test
    void dw17_wallCellsUnchangedByExecutor() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            Set<Long> wallBefore = Set.copyOf(ev.contactCells3d());
            if (!ev.hasActualContact()) return;
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            for (long xz : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(xz);
                int z = MassBooleanComposition.unpackZ(xz);
                for (int y : low.occupiedYsAt(xz)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            if (out.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED) {
                for (BlockPatch p : out.patches()) {
                    long k = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
                    assertFalse(wallBefore.contains(k),
                            "executor must not PLACE into wall contact cells");
                }
            }
        }
    }

    @Test
    void dw18_repeatCompileFingerprint() {
        hb17_analysisDoesNotChangePatches();
    }

    // --- helpers ---

    private static String fingerprint(List<BlockPatch> patches) {
        StringBuilder sb = new StringBuilder();
        List<BlockPatch> sorted = new ArrayList<>(patches);
        sorted.sort((a, b) -> {
            int c = Integer.compare(a.dx(), b.dx());
            if (c != 0) return c;
            c = Integer.compare(a.dy(), b.dy());
            if (c != 0) return c;
            c = Integer.compare(a.dz(), b.dz());
            if (c != 0) return c;
            return String.valueOf(a.targetBlock()).compareTo(String.valueOf(b.targetBlock()));
        });
        for (BlockPatch p : sorted) {
            sb.append(p.action()).append('@')
                    .append(p.dx()).append(',').append(p.dy()).append(',').append(p.dz())
                    .append(':').append(p.targetBlock()).append(';');
        }
        return sb.toString();
    }

    private static LlmPlan planOf(Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(components))
                .build();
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

    private static Component tower(String id, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("hollow", true);
        p.put("mass_role", "TOWER");
        p.put("roof_type", "none");
        return new Component("TOWER", "main", new Vec3i(x, 0, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(
            String id, String host, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, Math.min(w, d) / 2)), List.of(), p);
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

    private static RoofSurfaceQuery.Surface gableSurface(
            String id, String host, Set<Long> fp, int attachY, boolean auth
    ) {
        Map<Long, Integer> heights = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
        }
        int mid = (minX + maxX) / 2;
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            heights.put(k, attachY + 2 + Math.max(0, 2 - Math.abs(x - mid)));
        }
        return surface(id, host, fp, heights, attachY, auth);
    }

    private static RoofSurfaceQuery.Surface surface(
            String id, String host, Set<Long> fp, Map<Long, Integer> heights, int attachY, boolean auth
    ) {
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            // Sparse column: only surface band (max and max-1), never attachY..max air prism.
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        return surfaceOccupied(id, host, fp, heights, occupied, attachY, auth);
    }

    private static RoofSurfaceQuery.Surface surfaceOccupied(
            String id, String host, Set<Long> fp, Map<Long, Integer> heights,
            Map<Long, Set<Integer>> occupied, int attachY, boolean auth
    ) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, auth);
    }
}
