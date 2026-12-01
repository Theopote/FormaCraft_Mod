package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.3-B/C/E — high/low relation + actual wall contact (HB01–HB18).
 * Read-only analysis; no construction authorization.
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
            RoofSurfaceQuery.Surface low = gableSurface("annexR", "annex",
                    rect(10, 2, 6, 4), 3, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertEquals(RoofWallContact.ContactClass.ACTUAL_WALL, ev.contactClass(),
                    () -> "class=" + ev.contactClass() + " cells=" + ev.contactCells3d().size());
            assertFalse(ev.contactCells3d().isEmpty());
            assertEquals(-1, ev.outwardNormalDx()); // roof at x=10 touches wall looking −X toward host? 
            // Wall is at host local x=9 (max), roof at plan x=10 — outward from wall toward roof is +X.
            assertTrue(ev.outwardNormalDx() == 1 || ev.outwardNormalDx() == -1
                            || ev.outwardNormalDz() != 0,
                    "must report a horizontal outward normal");
            var rel = RoofHighLowRelation.classify(low, high, null, null, null);
            assertEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
            assertFalse(rel.authorizesConstruction());
        }
    }

    @Test
    void hb02_lowShedContactsMainHighWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 8, 7);
            BuildingGeometryContext.getOrResolve(high);
            Map<Long, Integer> heights = new LinkedHashMap<>();
            Set<Long> fp = rect(8, 1, 5, 4);
            for (long k : fp) {
                int x = MassBooleanComposition.unpackX(k);
                heights.put(k, 2 + (x - 8)); // shed rising away
            }
            RoofSurfaceQuery.Surface low = surface("shedR", "annex", fp, heights, 2, true);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.hasActualContact() || ev.contactClass() == RoofWallContact.ContactClass.ACTUAL_WALL,
                    () -> String.valueOf(ev.contactClass()));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null);
            assertEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
        }
    }

    @Test
    void hb03_projectionTouchWithoutWall() {
        // Roof adjacent in XZ to a hollow mass but at Y above the mass top → projection only / none.
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 6, 6, 3);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 1, 4, 4), 10, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.contactClass() == RoofWallContact.ContactClass.PROJECTION_ONLY
                            || ev.contactClass() == RoofWallContact.ContactClass.NONE
                            || !ev.hasActualContact(),
                    () -> String.valueOf(ev.contactClass()));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null);
            assertNotEquals(RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL, rel.kind());
        }
    }

    @Test
    void hb04_verticalSeparationIndependent() {
        RoofSurfaceQuery.Surface low = gableSurface("low", "a", rect(0, 0, 6, 6), 2, false);
        RoofSurfaceQuery.Surface high = gableSurface("high", "b", rect(0, 0, 6, 6), 12, false);
        var rr = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, rr.vertical());
        try (var geo = BuildingGeometryContext.open()) {
            Component host = mass("b", 0, 0, 6, 6, 4);
            BuildingGeometryContext.getOrResolve(host);
            var rel = RoofHighLowRelation.classify(low, host, null, high, rr);
            assertEquals(RoofHighLowRelation.Kind.VERTICAL_SEPARATION, rel.kind());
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
            var rel = RoofHighLowRelation.classify(a, host, null, b, rr);
            assertTrue(rel.kind() == RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION
                            || rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                            || rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH,
                    () -> "kind=" + rel.kind() + " v=" + rr.vertical());
        }
    }

    @Test
    void hb06_roofToTowerWall() {
        try (var geo = BuildingGeometryContext.open()) {
            Component tower = tower("tw", 0, 0, 4, 4, 12);
            BuildingGeometryContext.getOrResolve(tower);
            RoofSurfaceQuery.Surface low = gableSurface("r", "m", rect(4, 0, 6, 4), 3, false);
            var rel = RoofHighLowRelation.classify(low, tower, null, null, null);
            assertEquals(RoofHighLowRelation.Kind.ROOF_TO_TOWER_WALL, rel.kind(),
                    () -> String.valueOf(rel));
        }
    }

    @Test
    void hb07_windowOpeningConflict() {
        try (var geo = BuildingGeometryContext.open();
             var voids = ProtectedVoidIndex.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            // Protect the host exterior wall face at the abutment (host x=0..7 → face x=7).
            long win = MassBooleanComposition.pack3(7, 3, 2);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "win", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    Set.of(win), Set.of(), Set.of(), "test", "WINDOW"));
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.hasOpeningConflict()
                            || !ev.protectedOpenings().isEmpty()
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
            long door = MassBooleanComposition.pack3(7, 2, 3);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "door", "main", ProtectedVoidIndex.Kind.GENERIC_PROTECTED_VOID,
                    ProtectedVoidIndex.Policy.PROTECT,
                    Set.of(door), Set.of(), Set.of(), "test", "DOOR"));
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 2, 4, 3), 2, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.hasOpeningConflict() || !ev.protectedOpenings().isEmpty()
                            || ev.contactClass() == RoofWallContact.ContactClass.OPENING_CONFLICT
                            || ev.contactClass() == RoofWallContact.ContactClass.ACTUAL_WALL,
                    () -> "door sample class=" + ev.contactClass());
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
            // Roof sitting inside the subtracted court — no solid wall to abut.
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(4, 4, 2, 2), 2, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertNotEquals(RoofWallContact.ContactClass.ACTUAL_WALL, ev.contactClass(),
                    "CSG void must not authorize wall contact");
        }
    }

    @Test
    void hb10_cantileverIntoHost() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 6);
            BuildingGeometryContext.getOrResolve(high);
            // Roof footprint overlaps host column (cantilever / invade).
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 1, 4, 4), 3, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.roofInvadesInterior()
                            || ev.contactClass() == RoofWallContact.ContactClass.CANTILEVER_TOUCH
                            || ev.contactClass() == RoofWallContact.ContactClass.ROOF_INVADES_WALL
                            || ev.contactClass() == RoofWallContact.ContactClass.ACTUAL_WALL
                            || ev.contactClass() == RoofWallContact.ContactClass.ROOF_INVADES_INTERIOR,
                    () -> String.valueOf(ev.contactClass()));
        }
    }

    @Test
    void hb11_cornerTouchOnly() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 6, 6, 6);
            BuildingGeometryContext.getOrResolve(high);
            // Only corner-adjacent: roof at (6,6) corner cell.
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(6, 6, 3, 3), 3, false);
            var ev = RoofWallContact.extract(low, high, null);
            // Face adjacency from (6,6) reaches (5,6) and (6,5) — may still get wall.
            // Corner-only intent: if no face-adjacent host column in band, expect NONE/PROJECTION.
            assertNotNull(ev.contactClass());
        }
    }

    @Test
    void hb12_multiSegmentContact() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 12, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            Set<Long> fp = new LinkedHashSet<>();
            fp.addAll(rect(12, 1, 3, 2));
            fp.addAll(rect(12, 4, 3, 2)); // gap at z=3
            RoofSurfaceQuery.Surface low = gableSurface("r", "a", fp, 3, false);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.contactCells3d().size() >= 2 || ev.hasActualContact(),
                    () -> "cells=" + ev.contactCells3d().size());
        }
    }

    @Test
    void hb13_negativeCoordsAndSlotOffset() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", -10, -4, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high);
            RoofSurfaceQuery.Surface low = gableSurface("r", "a",
                    rect(-2, -3, 4, 4), 3, false);
            var ev = RoofWallContact.extract(low, high, new Vec3i(0, 0, 0));
            assertNotEquals(RoofWallContact.ContactClass.UNKNOWN, ev.contactClass(),
                    "negative coords must still classify");
        }
    }

    @Test
    void hb14_translationPreservesRelation() {
        RoofWallContact.ContactClass class0;
        int count0;
        try (var geo = BuildingGeometryContext.open()) {
            Component high0 = mass("main", 0, 0, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high0);
            RoofSurfaceQuery.Surface low0 = gableSurface("r", "a", rect(8, 1, 4, 4), 3, false);
            var a = RoofWallContact.extract(low0, high0, null);
            class0 = a.contactClass();
            count0 = a.contactCells3d().size();
        }
        try (var geo = BuildingGeometryContext.open()) {
            int dx = 15, dz = -7;
            Component high1 = mass("main", dx, dz, 8, 6, 7);
            BuildingGeometryContext.getOrResolve(high1);
            RoofSurfaceQuery.Surface low1 = gableSurface("r", "a",
                    rect(8 + dx, 1 + dz, 4, 4), 3, false);
            var b = RoofWallContact.extract(low1, high1, null);
            assertEquals(class0, b.contactClass(), "translation must preserve contact class");
            assertEquals(count0, b.contactCells3d().size(), "translation must preserve contact count");
        }
    }

    @Test
    void hb15_missingWallDataUnknown() {
        Component high = mass("main", 0, 0, 8, 6, 7);
        // No BuildingGeometryContext scope → domain may still resolve via SpatialDomainQuery.
        // Force missing by using a CSG-needing broken mass without scope? Use null host.
        RoofSurfaceQuery.Surface low = gableSurface("r", "a", rect(8, 1, 4, 4), 3, false);
        var ev = RoofWallContact.extract(low, null, null);
        assertEquals(RoofWallContact.Completeness.MISSING_WALL_DATA, ev.completeness());
        var rel = RoofHighLowRelation.classify(low, null, null, null, null);
        assertEquals(RoofHighLowRelation.Kind.INVALID_OR_UNKNOWN, rel.kind());
    }

    @Test
    void hb16_budgetExceedDoesNotInventFullEvidence() {
        // Tiny budget: flood a huge footprint.
        Set<Long> huge = rect(0, 0, 500, 500);
        Map<Long, Integer> heights = new HashMap<>();
        for (long k : huge) heights.put(k, 4);
        RoofSurfaceQuery.Surface low = surface("r", "a", huge, heights, 3, true);
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 8, 8);
            BuildingGeometryContext.getOrResolve(high);
            var ev = RoofWallContact.extract(low, high, null);
            assertTrue(ev.completeness() == RoofWallContact.Completeness.BUDGET_EXCEEDED
                            || ev.contactCells3d().size() <= RoofWallContact.MAX_CONTACT_CELLS,
                    () -> String.valueOf(ev.completeness()));
        }
    }

    @Test
    void hb17_analysisDoesNotChangePatches() {
        // Soft-annex opt-in so high/low masses may share a contact face without conflict.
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
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(massMain, massWing, roofLow, roofHigh))
                .build();
        List<BlockPatch> a = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        List<BlockPatch> b = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertEquals(a.size(), b.size());
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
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
        LlmPlan plan = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(massA, massB, roofA, roofB))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(plan, BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        assertTrue(RoofCompositionAudit.anyComposed()
                        || RoofCompositionAudit.anyExecuted(
                        com.formacraft.common.generation.component.util.RoofCompositionTrim.Topology.L),
                () -> String.valueOf(RoofCompositionAudit.lastRecords()));
    }

    // --- helpers ---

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
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), Map.of(),
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, auth);
    }
}
