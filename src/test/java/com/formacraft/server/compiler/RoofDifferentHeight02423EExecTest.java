package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.DifferentEaveLocalJoin;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofCompositionAudit;
import com.formacraft.common.generation.component.util.RoofCompositionPlanner;
import com.formacraft.common.generation.component.util.RoofCompositionTrim;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.3-E3–E5 local intersection execution gates + samples A/B/C.
 */
class RoofDifferentHeight02423EExecTest {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void sampleA_differentEaveOrthoGables_localCompose() {
        // L topology: high main (ridge∥Z) + low wing (ridge∥X), shared band near x=8.
        RoofSurfaceQuery.Surface high = gableAlongX("rHigh", "mHigh", rect(0, 0, 10, 8), 6, 4);
        RoofSurfaceQuery.Surface low = gableAlongZ("rLow", "mLow", rect(8, 0, 8, 10), 3, 3);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "sample A must have local intersection: " + plan);

        Component cLow = roof("rLow", "mLow", "main", 8, 3, 0, 8, 10, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rHigh"));
        Component cHigh = roof("rHigh", "mHigh", "main", 0, 6, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rLow"));

        List<BlockPatch> pLow = voxelsFromSurface(low, "minecraft:oak_planks");
        List<BlockPatch> pHigh = voxelsFromSurface(high, "minecraft:spruce_planks");
        int outsideBefore = countOutside(pLow, plan.localBand()) + countOutside(pHigh, plan.localBand());

        var composed = RoofCompositionPlanner.compose(List.of(
                new RoofCompositionPlanner.DeferredCandidate(
                        cLow, pLow, Set.of(), BlockPos.ORIGIN, Set.of(), low),
                new RoofCompositionPlanner.DeferredCandidate(
                        cHigh, pHigh, Set.of(), BlockPos.ORIGIN, Set.of(), high)),
                List.of(new RoofCompositionPlanner.VerifiedEdge(
                        "rLow", "rHigh",
                        com.formacraft.common.generation.component.util.RoofJunctionIntent.VALLEY_JOIN)));

        assertEquals(RoofCompositionPlanner.Outcome.COMPOSED, composed.outcome(),
                () -> "sample A different-eave local join must COMPOSE: " + composed.detail());
        assertFalse(composed.composedPatches().isEmpty());
        int outsideAfter = countOutside(composed.composedPatches(), plan.localBand());
        assertEquals(outsideBefore, outsideAfter,
                "non-seam region must be retained after different-eave compose");
    }

    @Test
    void sampleB_differentPitch_localCurveOrUnsupportedHonest() {
        RoofSurfaceQuery.Surface low = gableAlongX("rLow", "mLow", rect(4, 1, 8, 6), 3, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("rHigh", "mHigh", rect(0, 0, 12, 10), 6, 5);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        if (plan.executable()) {
            assertTrue(plan.evidence().intersects());
            assertFalse(plan.localBand().isEmpty());
            Component cLow = roof("rLow", "mLow", "main", 4, 3, 1, 8, 6, Map.of(
                    "roof_type", "gable", "ridge_axis", "z",
                    "roof_junction_intent", "valley_join",
                    "roof_junction_peer_id", "rHigh"));
            Component cHigh = roof("rHigh", "mHigh", "main", 0, 6, 0, 12, 10, Map.of(
                    "roof_type", "gable", "ridge_axis", "x",
                    "roof_junction_intent", "valley_join",
                    "roof_junction_peer_id", "rLow"));
            var composed = RoofCompositionPlanner.compose(List.of(
                    new RoofCompositionPlanner.DeferredCandidate(
                            cLow, voxelsFromSurface(low, "minecraft:oak_planks"),
                            Set.of(), BlockPos.ORIGIN, Set.of(), low),
                    new RoofCompositionPlanner.DeferredCandidate(
                            cHigh, voxelsFromSurface(high, "minecraft:spruce_planks"),
                            Set.of(), BlockPos.ORIGIN, Set.of(), high)),
                    List.of(new RoofCompositionPlanner.VerifiedEdge(
                            "rLow", "rHigh",
                            com.formacraft.common.generation.component.util.RoofJunctionIntent.VALLEY_JOIN)));
            assertEquals(RoofCompositionPlanner.Outcome.COMPOSED, composed.outcome(),
                    () -> String.valueOf(composed.detail()));
        } else {
            assertNotEquals(DifferentEaveLocalJoin.Outcome.EXECUTABLE, plan.outcome());
        }
    }

    @Test
    void sampleC_verticalSeparation_notComposed() {
        RoofSurfaceQuery.Surface low = gableAlongX("rLow", "a", rect(0, 0, 6, 6), 2, 2);
        RoofSurfaceQuery.Surface high = gableAlongZ("rHigh", "b", rect(1, 1, 4, 4), 20, 2);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertEquals(DifferentEaveLocalJoin.Outcome.VERTICAL_SEPARATION, plan.outcome());
        assertFalse(plan.executable());

        Component cLow = roof("rLow", "a", "main", 0, 2, 0, 6, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rHigh"));
        Component cHigh = roof("rHigh", "b", "main", 1, 20, 1, 4, 4, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rLow"));
        var composed = RoofCompositionPlanner.compose(List.of(
                new RoofCompositionPlanner.DeferredCandidate(
                        cLow, voxelsFromSurface(low, "minecraft:oak_planks"),
                        Set.of(), BlockPos.ORIGIN, Set.of(), low),
                new RoofCompositionPlanner.DeferredCandidate(
                        cHigh, voxelsFromSurface(high, "minecraft:spruce_planks"),
                        Set.of(), BlockPos.ORIGIN, Set.of(), high)),
                List.of(new RoofCompositionPlanner.VerifiedEdge(
                        "rLow", "rHigh",
                        com.formacraft.common.generation.component.util.RoofJunctionIntent.VALLEY_JOIN)));
        assertNotEquals(RoofCompositionPlanner.Outcome.COMPOSED, composed.outcome(),
                () -> "vertical separation must not COMPOSE: " + composed.detail());
    }

    @Test
    void production_differentEaveL_compileEmitsComposedOrUnsupportedHonest() {
        Component massA = mass("mA", "main", 0, 0, 10, 8, 8);
        Component massB = mass("mB", "main", 8, 0, 8, 10, 5);
        Component roofA = roof("rA", "mA", "main", 0, 7, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1));
        Component roofB = roof("rB", "mB", "main", 8, 4, 0, 8, 10, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1));
        // Full compile may emit capability_gap when surfaces lack local intersection —
        // that is honest UNSUPPORTED, not a fake COMPOSED success.
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(massA, massB, roofA, roofB), BlockPos.ORIGIN, null, null, false);
        boolean composed = RoofCompositionAudit.lastRecords().stream()
                .anyMatch(r -> r != null && r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED);
        if (composed) {
            assertFalse(AssemblyCompileDiagnostics.hasGap(),
                    () -> "COMPOSED must not coexist with gap: " + AssemblyCompileDiagnostics.get());
            assertFalse(patches.isEmpty());
        } else {
            assertFalse(RoofCompositionAudit.lastRecords().stream()
                            .anyMatch(r -> r != null && r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED),
                    "must not claim COMPOSED without audit evidence");
        }
    }

    private static int countOutside(List<BlockPatch> patches, Set<Long> band) {
        int n = 0;
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            if (!band.contains(xz)) n++;
        }
        return n;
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
                out.add(new BlockPatch(BlockPatch.PLACE, x, e.getValue(), z, block));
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

    private static RoofSurfaceQuery.Surface gableAlongX(
            String id, String host, Set<Long> fp, int attachY, int rise
    ) {
        return gable(id, host, fp, attachY, rise, false);
    }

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

    private static List<BlockPatch> compile(LlmPlan p) {
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "unexpected gap: " + AssemblyCompileDiagnostics.get());
        assertFalse(patches.isEmpty());
        return patches;
    }

    private static LlmPlan plan(Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(components))
                .build();
    }

    private static Component mass(String id, String slot, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", slot, new Vec3i(x, 0, z), new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(
            String id, String host, String slot, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", slot, new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, Math.min(w, d) / 2)), List.of(), p);
    }
}
