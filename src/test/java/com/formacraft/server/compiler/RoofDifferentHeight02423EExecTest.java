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
 * Phase 02.4.2.3-E/F/G local intersection execution + production positive sample.
 */
class RoofDifferentHeight02423EExecTest {

    @org.junit.jupiter.api.AfterAll static void releaseEvidence() {
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(false);
    }

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(true);
    }

    @Test
    void sampleA_differentEaveOrthoGables_localCompose() {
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
        Set<Long> beforeOutside = placeKeysOutside(pLow, plan.localBand());
        beforeOutside.addAll(placeKeysOutside(pHigh, plan.localBand()));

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
        // Sparse-correct join may be seam-only when slopes meet without co-occupied voxels.
        assertTrue(plan.seamCells3d().size() + plan.trimCells3dA().size() + plan.trimCells3dB().size() > 0,
                "must authorize 3D seam and/or trim cells");
        Set<Long> afterOutside = placeKeysOutside(composed.composedPatches(), plan.localBand());
        assertEquals(beforeOutside, afterOutside,
                "non-seam region must be retained after different-eave compose");
    }

    @Test
    void sampleB_differentPitch_requiresExecutableCompose() {
        // L footprints (not containment) + overlapping height bands, different rises.
        RoofSurfaceQuery.Surface high = gableAlongX("rHigh", "mHigh", rect(0, 0, 10, 8), 5, 3);
        RoofSurfaceQuery.Surface low = gableAlongZ("rLow", "mLow", rect(8, 0, 8, 10), 3, 5);
        var plan = DifferentEaveLocalJoin.analyze(low, high);
        assertTrue(plan.executable(), () -> "sample B must be executable: " + plan);
        Component cLow = roof("rLow", "mLow", "main", 8, 3, 0, 8, 10, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rHigh"));
        Component cHigh = roof("rHigh", "mHigh", "main", 0, 5, 0, 10, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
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
    void production_differentEaveL_mustCompose() {
        // L house with overlapping height bands so emitted slopes can SURFACE_INTERSECTION.
        // Main attachY=5 rise≈4 → ~5..9; wing attachY=4 rise≈5 → ~4..9.
        Component massA = mass("mA", "main", 0, 0, 8, 6, 6);
        Component massB = mass("mB", "main", 8, 0, 6, 8, 5);
        Component roofA = roof("rA", "mA", "main", 0, 5, 0, 8, 6, Map.of(
                "roof_type", "gable", "ridge_axis", "z",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rB",
                "eave_overhang", 1), 4);
        Component roofB = roof("rB", "mB", "main", 8, 4, 0, 6, 8, Map.of(
                "roof_type", "gable", "ridge_axis", "x",
                "roof_junction_intent", "valley_join",
                "roof_junction_peer_id", "rA",
                "eave_overhang", 1), 5);
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(
                plan(massA, massB, roofA, roofB), BlockPos.ORIGIN, null, null, false);

        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "production different-eave must not gap: " + AssemblyCompileDiagnostics.get());
        assertFalse(patches.isEmpty(), "production patches must be non-empty");
        CompositeRoofEvidence.write("FR03_different_eave", patches);
        assertTrue(
                RoofCompositionAudit.lastRecords().stream().anyMatch(r ->
                        r != null && r.outcome() == RoofCompositionPlanner.Outcome.COMPOSED),
                () -> "production must COMPOSE: " + RoofCompositionAudit.lastRecords());

        assertTrue(RoofCompositionAudit.anyDifferentEaveLocal(),
                () -> "must enter DifferentEaveLocalJoin: " + RoofCompositionAudit.lastStrategies());
        var strat = RoofCompositionAudit.lastStrategies().stream()
                .filter(RoofCompositionAudit.StrategyRecord::differentEaveLocal)
                .findFirst()
                .orElseThrow();
        assertTrue(strat.eaveHeightA() != strat.eaveHeightB(),
                () -> "host-bound actual eaves must differ: " + strat);
        assertTrue(strat.trimCount() > 0,
                () -> "production different-eave trim count must be > 0: " + strat);

        Map<String, Map<Long, String>> byWriter = RoofCompositionAudit.lastAcceptedByWriter();
        assertTrue(byWriter.containsKey("rA") || byWriter.keySet().stream()
                        .anyMatch(k -> k != null && k.equalsIgnoreCase("rA")),
                () -> "accepted ownership missing rA: " + byWriter.keySet());
        assertTrue(byWriter.containsKey("rB") || byWriter.keySet().stream()
                        .anyMatch(k -> k != null && k.equalsIgnoreCase("rB")),
                () -> "accepted ownership missing rB: " + byWriter.keySet());
        int roofOwnedCount = 0;
        for (var e : byWriter.entrySet()) {
            if (e.getKey() == null) continue;
            String id = e.getKey();
            if (!id.equalsIgnoreCase("rA") && !id.equalsIgnoreCase("rB")) continue;
            roofOwnedCount += e.getValue() == null ? 0 : e.getValue().size();
        }
        final int roofOwned = roofOwnedCount;
        assertTrue(roofOwned > 20,
                () -> "lastAcceptedByWriter roof cells must be substantial, was " + roofOwned);

        // Export production coordinates + BlockState for sample A evidence.
        StringBuilder export = new StringBuilder();
        export.append("strategy=").append(strat.strategy())
                .append(" eaveA=").append(strat.eaveHeightA())
                .append(" eaveB=").append(strat.eaveHeightB())
                .append(" trim=").append(strat.trimCount())
                .append('\n');
        int exported = 0;
        for (var we : byWriter.entrySet()) {
            if (we.getKey() == null || we.getValue() == null) continue;
            if (!we.getKey().equalsIgnoreCase("rA") && !we.getKey().equalsIgnoreCase("rB")) continue;
            for (var ce : we.getValue().entrySet()) {
                long k = ce.getKey();
                export.append(we.getKey()).append('\t')
                        .append(MassBooleanComposition.unpack3X(k)).append(',')
                        .append(MassBooleanComposition.unpack3Y(k)).append(',')
                        .append(MassBooleanComposition.unpack3Z(k)).append('\t')
                        .append(ce.getValue()).append('\n');
                if (++exported >= 400) break;
            }
            if (exported >= 400) break;
        }
        assertTrue(export.length() > 40, "production export must be non-empty");

        // Non-seam wall/mass cells must remain present (stone bricks / similar).
        int wallish = 0;
        for (BlockPatch p : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action()) || p.targetBlock() == null) continue;
            String b = p.targetBlock().toLowerCase();
            if (b.contains("stone_bricks") || b.contains("cobblestone") || b.contains("smooth_stone")) {
                wallish++;
            }
        }
        assertTrue(wallish > 10, "walls/mass must remain after compose, was " + wallish);
    }

    private static Set<Long> placeKeysOutside(List<BlockPatch> patches, Set<Long> band) {
        Set<Long> out = new LinkedHashSet<>();
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long xz = MassBooleanComposition.pack2(p.dx(), p.dz());
            if (!band.contains(xz)) {
                out.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
            }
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
            // Dense under-slope column so true interpenetration yields co-occupied Y
            // (sparse shell tops alone must not fabricate continuous-interval trims).
            LinkedHashSet<Integer> ys = new LinkedHashSet<>();
            for (int y = attachY; y <= hi; y++) ys.add(y);
            if (ys.isEmpty()) ys.add(hi);
            occupied.put(e.getKey(), ys);
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, ridgeAlongDepth, 2, r, minX, maxX, minZ, maxZ, true);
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
        return roof(id, host, slot, x, y, z, w, d, extra, Math.max(2, Math.min(w, d) / 2));
    }

    private static Component roof(
            String id, String host, String slot, int x, int y, int z, int w, int d,
            Map<String, Object> extra, int rise
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", slot, new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, rise)), List.of(), p);
    }
}
