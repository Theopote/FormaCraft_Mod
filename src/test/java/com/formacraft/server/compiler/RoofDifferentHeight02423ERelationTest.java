package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
 * Phase 02.4.2.3-E relation gates (ER01–ER06 analysis; construction not claimed).
 */
class RoofDifferentHeight02423ERelationTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void er01_orthogonalGablesDifferentEave_detectsRoofRoofFact() {
        RoofSurfaceQuery.Surface low = gable("lowR", "wing", rect(8, 2, 6, 4), 3);
        RoofSurfaceQuery.Surface high = gable("highR", "main", rect(0, 0, 10, 8), 7);
        var rr = RoofSpatialRelation.classify(low, high);
        assertNotEquals(RoofSpatialRelation.Vertical.UNKNOWN, rr.vertical(), () -> String.valueOf(rr));
        assertTrue(
                rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_INTERSECTION
                        || rr.vertical() == RoofSpatialRelation.Vertical.SURFACE_TOUCH
                        || rr.vertical() == RoofSpatialRelation.Vertical.VERTICAL_SEPARATION
                        || rr.horizontal() != RoofSpatialRelation.Horizontal.DISJOINT,
                () -> "must classify spatial relation: " + rr);
    }

    @Test
    void er04_projectedOverlapButVerticalSeparation_notForcedJoin() {
        RoofSurfaceQuery.Surface low = gable("lowR", "a", rect(0, 0, 6, 6), 2);
        RoofSurfaceQuery.Surface high = gable("highR", "b", rect(1, 1, 4, 4), 20);
        var rr = RoofSpatialRelation.classify(low, high);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, rr.vertical(),
                () -> "tall separation must be VERTICAL_SEPARATION: " + rr);
    }

    @Test
    void er05_lowRoofToHighWall_entersWallPathNotSlopeCompose() {
        try (var geo = BuildingGeometryContext.open()) {
            Component main = mass("main", 0, 0, 10, 8, 10);
            BuildingGeometryContext.getOrResolve(main);
            WallPresenceQuery walls = new DomainShellWallPresence(main, null);
            RoofSurfaceQuery.Surface low = gable("wingR", "wing", rect(10, 2, 6, 4), 3);
            var rel = RoofHighLowRelation.classify(low, main, null, null, null, walls);
            assertTrue(rel.suggestsLowerRoofToWall()
                            || rel.kind() == RoofHighLowRelation.Kind.LOWER_ROOF_TO_HIGH_WALL
                            || rel.wallContact().contactClass()
                            == RoofWallContact.ContactClass.ACTUAL_WALL,
                    () -> "low→wall must be wall path: " + rel);
            assertNotEquals(RoofHighLowRelation.Kind.DIFFERENT_EAVE_INTERSECTION, rel.kind(),
                    "must not force slope-compose for wall abutment");
        }
    }

    @Test
    void er06_eaveTouchOnly_notSilentUnsupported() {
        RoofSurfaceQuery.Surface low = gable("lowR", "a", rect(8, 0, 4, 6), 4);
        RoofSurfaceQuery.Surface high = gable("highR", "b", rect(0, 0, 8, 6), 5);
        var rr = RoofSpatialRelation.classify(low, high);
        assertFalse(rr.vertical() == RoofSpatialRelation.Vertical.UNKNOWN
                        && rr.horizontal() == RoofSpatialRelation.Horizontal.UNKNOWN,
                () -> "eave-adjacent pair must classify: " + rr);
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

    private static RoofSurfaceQuery.Surface gable(String id, String host, Set<Long> fp, int attachY) {
        Map<Long, Integer> heights = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        int mid = (minX + maxX) / 2;
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            heights.put(k, attachY + 2 + Math.max(0, 2 - Math.abs(x - mid)));
        }
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, true);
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