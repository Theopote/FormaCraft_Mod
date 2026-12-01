package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.LowerRoofToWallExecutor;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.3-D.1 execution correctness gates (DG01+).
 */
class RoofLowerToWall02423D1GateTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void dg01_penetratingRoofTrimmed_executorAndProductionOutcome() {
        // Unit evidence: overlapping surface must trim with ACTUAL_WALL + penetrating cells.
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            RoofSurfaceQuery.Surface low = gableSurface("wingR", "wing", rect(6, 1, 4, 4), 3, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            assertFalse(ev.penetratingRoofCells().isEmpty());
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            for (long k : low.occupiedYsByXz().keySet()) {
                int x = MassBooleanComposition.unpackX(k);
                int z = MassBooleanComposition.unpackZ(k);
                for (int y : low.occupiedYsAt(k)) {
                    patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, "minecraft:oak_stairs"));
                }
            }
            var out = LowerRoofToWallExecutor.execute("wingR", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            assertTrue(out.trimmed() > 0, "trimmed=" + out.trimmed());
        }

        // Production path: wall_abutment deferred roof must record a production outcome.
        Component main = mass("main", 0, 0, 10, 8, 10);
        Component wing = mass("wing", 10, 2, 6, 5, 5);
        Component mainRoof = roof("mainR", "main", 0, 9, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "independent", "eave_overhang", 0));
        Component wingRoof = roof("wingR", "wing", 10, 4, 2, 6, 5, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "wall_abutment", "eave_overhang", 0));
        List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                planOf(main, wing, mainRoof, wingRoof), BlockPos.ORIGIN, null, null, false);
        assertFalse(compiled.isEmpty());
        var prod = LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r -> "wingR".equalsIgnoreCase(r.roofId()))
                .toList();
        assertFalse(prod.isEmpty(), "production must record wall-abutment outcome for wingR");
        assertTrue(prod.stream().anyMatch(r ->
                        r.outcome() == LowerRoofToWallExecutor.Outcome.EXECUTED
                                || r.outcome() == LowerRoofToWallExecutor.Outcome.UNSUPPORTED
                                || r.outcome() == LowerRoofToWallExecutor.Outcome.INDEPENDENT),
                () -> "unexpected outcomes=" + prod);
    }

    @Test
    void dg02_missingSeamSealedWithLocalMaterial() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            // Surface claims abutment at x=8, but omit y=5 seam cell from patches → must seal.
            Map<Long, Set<Integer>> occ = Map.of(
                    MassBooleanComposition.pack2(8, 2), Set.of(4, 5),
                    MassBooleanComposition.pack2(9, 2), Set.of(4, 5));
            Map<Long, Integer> h = Map.of(
                    MassBooleanComposition.pack2(8, 2), 5,
                    MassBooleanComposition.pack2(9, 2), 5);
            RoofSurfaceQuery.Surface low = new RoofSurfaceQuery.Surface(
                    "r", "a", "r",
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2), MassBooleanComposition.pack2(9, 2)),
                    Set.of(), h, Map.of(), occ, 3, false, 1, 3, 8, 9, 2, 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = new ArrayList<>();
            // Intentionally omit (8,5,2) which should be the wall-outward seam at contact Y.
            patches.add(new BlockPatch(BlockPatch.PLACE, 8, 4, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            patches.add(new BlockPatch(BlockPatch.PLACE, 9, 4, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            patches.add(new BlockPatch(BlockPatch.PLACE, 9, 5, 2, "minecraft:oak_stairs[facing=east,half=bottom]"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome(), out.detail());
            assertTrue(out.sealed() > 0, "missing wall-adjacent seam must seal, sealed=" + out.sealed());
            boolean sealedLocal = out.patches().stream().anyMatch(p ->
                    p.dx() == 8 && p.dy() == 5 && p.dz() == 2
                            && p.targetBlock() != null
                            && p.targetBlock().contains("oak_stairs"));
            assertTrue(sealedLocal, "seal must use local oak_stairs material at missing seam");
        }
    }

    @Test
    void dg03_twoAndThreeBlockThicknessPreserved() {
        try (var geo = BuildingGeometryContext.open()) {
            Component high = mass("main", 0, 0, 8, 6, 8);
            BuildingGeometryContext.getOrResolve(high);
            WallPresenceQuery walls = new DomainShellWallPresence(high, null);
            Map<Long, Set<Integer>> occ = Map.of(
                    MassBooleanComposition.pack2(8, 2), Set.of(3, 4, 5));
            Map<Long, Integer> h = Map.of(MassBooleanComposition.pack2(8, 2), 5);
            RoofSurfaceQuery.Surface low = new RoofSurfaceQuery.Surface(
                    "r", "a", "r",
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(MassBooleanComposition.pack2(8, 2)),
                    Set.of(), h, Map.of(), occ, 3, false, 1, 3, 8, 8, 2, 2, true);
            var ev = RoofWallContact.extract(low, high, null, walls);
            assertTrue(ev.allowsRoofSideExecution(), () -> String.valueOf(ev));
            var rel = RoofHighLowRelation.classify(low, high, null, null, null, walls);
            List<BlockPatch> patches = List.of(
                    new BlockPatch(BlockPatch.PLACE, 8, 3, 2, "minecraft:oak_stairs"),
                    new BlockPatch(BlockPatch.PLACE, 8, 4, 2, "minecraft:oak_stairs"),
                    new BlockPatch(BlockPatch.PLACE, 8, 5, 2, "minecraft:oak_stairs"));
            var out = LowerRoofToWallExecutor.execute("r", patches, ev, rel);
            assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED, out.outcome());
            long ys = out.patches().stream()
                    .filter(p -> p.dx() == 8 && p.dz() == 2)
                    .map(BlockPatch::dy).distinct().count();
            assertEquals(3, ys, "3-thick column must remain");
        }
    }

    @Test
    void dg06_twoHighWallsOverallUnsupportedNoPartialExec() {
        Component a = mass("wallA", 0, 0, 6, 6, 8);
        Component b = mass("wallB", 14, 0, 6, 6, 8);
        Component mid = roof("midR", "wallA", 5, 3, 1, 10, 4, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "wall_abutment", "eave_overhang", 0));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                planOf(a, b, mid), BlockPos.ORIGIN, null, null, false);
        assertFalse(patches.isEmpty());
        var rels = RoofHighLowRelation.lastResults().stream()
                .filter(r -> "midR".equalsIgnoreCase(r.lowRoofId()))
                .toList();
        boolean unsupported = rels.stream()
                .anyMatch(r -> r.kind() == RoofHighLowRelation.Kind.UNSUPPORTED);
        long execHosts = rels.stream()
                .filter(RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                .map(r -> r.highHostId() == null ? "" : r.highHostId().toLowerCase())
                .filter(h -> !h.isBlank())
                .distinct()
                .count();
        assertTrue(unsupported || execHosts <= 1,
                "multi-host must UNSUPPORTED or single host; hosts=" + execHosts);
        for (var r : LowerRoofToWallExecutor.lastProductionOutcomes()) {
            if (!"midR".equalsIgnoreCase(r.roofId())) continue;
            assertTrue(r.outcome() != LowerRoofToWallExecutor.Outcome.EXECUTED
                            || r.trimmed() == 0,
                    "multi-host must not partially trim: " + r);
        }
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
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, auth);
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

    private static Component roof(
            String id, String host, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, 4)), List.of(), p);
    }

    private static LlmPlan planOf(Component... comps) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(comps))
                .build();
    }
}
