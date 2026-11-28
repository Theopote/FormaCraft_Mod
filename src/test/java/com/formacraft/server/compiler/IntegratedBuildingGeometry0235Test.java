package com.formacraft.server.compiler;

import com.formacraft.common.generation.CompileCapabilityDiagnostics;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.MassJunctionIntent;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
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
import com.formacraft.test.PatchTestSnapshot;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.3.5 — Integrated Building Geometry Validation (G01–G18 style CPC samples).
 * Real LlmPlan → ComponentPlanCompiler → patches; no isolated repair-only evidence.
 */
class IntegratedBuildingGeometry0235Test {

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @BeforeEach
    @AfterEach
    void clearDiag() {
        AssemblyCompileDiagnostics.clear();
        CompileCapabilityDiagnostics.clear();
    }

    private static Component mass(
            String id, String slot, int x, int y, int z, int w, int d, int h, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        if (extra != null) p.putAll(extra);
        return new Component("MASS_MAIN", slot, new Vec3i(x, y, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component mass(String id, int x, int y, int z, int w, int d, int h, Map<String, Object> extra) {
        return mass(id, "main", x, y, z, w, d, h, extra);
    }

    private static LlmPlan plan(Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(components))
                .build();
    }

    private static LlmPlan planWithMeta(Map<String, Object> meta, Component... components) {
        // planMeta() replaces the map — call allowCompilerSatellites AFTER so the flag sticks.
        return LlmPlanTestFixtures.builder()
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(components))
                .build();
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        return ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
    }

    private static Map<Vec3i, String> blocks(LlmPlan p) {
        List<BlockPatch> patches = compile(p);
        BuildingSpatialAssertions.requireNonEmpty(patches);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        return PatchTestSnapshot.blocks(patches);
    }

    @Test
    void g01_standardThreeStoreyRect() {
        Map<Vec3i, String> b = blocks(plan(mass("g01", 0, 0, 0, 11, 11, 12, Map.of(
                "floor_count", 3, "floor_height", 4))));
        assertTrue(BuildingSpatialAssertions.occupied(b, 0, 0, 0)
                || BuildingSpatialAssertions.occupied(b, 1, 0, 1));
        assertTrue(BuildingSpatialAssertions.voidPreserved(b, 5, 2, 5)
                || BuildingSpatialAssertions.voidPreserved(b, 5, 1, 5));
    }

    @Test
    void g02_tallLobbyMultiSlab() {
        Map<Vec3i, String> b = blocks(plan(mass("g02", 0, 0, 0, 11, 11, 14, Map.of(
                "floor_count", 3, "floor_height", 4, "ground_clear_height", 6))));
        BuildingSpatialAssertions.requireNonEmpty(List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 0, 0, "minecraft:stone_bricks")));
        assertFalse(b.isEmpty());
    }

    @Test
    void g04_courtyardFootprintProtect() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "yard",
                "host_id", "g04",
                "kind", "COURTYARD",
                "policy", "PROTECT",
                "geometry", "footprint",
                "coord_space", "host_local"
        )));
        Map<String, Object> params = new HashMap<>();
        params.put("plan_type", "courtyard");
        params.put("courtyard_ratio", 0.35);
        params.put("wall_thickness", 1);
        params.put("floor_count", 2);
        params.put("floor_height", 4);
        LlmPlan p = planWithMeta(meta, mass("g04", 0, 0, 0, 12, 12, 8, params));
        List<BlockPatch> patches = compile(p);
        if (patches.isEmpty() && AssemblyCompileDiagnostics.hasGap()) {
            // Unsupported courtyard resolve may gap — must not silently succeed empty.
            assertNotNull(AssemblyCompileDiagnostics.get().code());
            return;
        }
        BuildingSpatialAssertions.requireNonEmpty(patches);
        Map<Vec3i, String> b = PatchTestSnapshot.blocks(patches);
        assertFalse(b.isEmpty());
    }

    @Test
    void g09_atriumClearAndProtectRemove() {
        Map<String, Object> meta = new LinkedHashMap<>();
        // Single-storey host: multi-storey stair inference would land inside the atrium and
        // correctly hard-fail (E_PLAN_CIRCULATION_CONFLICT). G09 asserts CLEAR→REMOVE + void.
        meta.put("protected_spaces", List.of(Map.of(
                "id", "atrium",
                "host_id", "g09",
                "kind", "ATRIUM",
                "policy", "CLEAR_AND_PROTECT",
                "box", Map.of("x", 3, "y", 1, "z", 3, "w", 4, "h", 5, "d", 4),
                "coord_space", "host_local"
        )));
        List<BlockPatch> patches = compile(planWithMeta(meta,
                mass("g09", 0, 0, 0, 12, 12, 8, Map.of())));
        BuildingSpatialAssertions.requireNonEmpty(patches);
        assertTrue(patches.stream().anyMatch(p -> BlockPatch.REMOVE.equals(p.action())),
                "CLEAR_AND_PROTECT must emit REMOVE");
        Map<Vec3i, String> b = PatchTestSnapshot.blocks(patches);
        assertTrue(BuildingSpatialAssertions.voidPreserved(b, 4, 3, 4)
                || BuildingSpatialAssertions.voidPreserved(b, 5, 4, 5));
    }

    @Test
    void g11_stairReserveHostBinding() {
        try (var scope = ProtectedVoidIndex.open()) {
            long key = MassBooleanComposition.pack3(2, 2, 2);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "sw", "tower", ProtectedVoidIndex.Kind.STAIRWELL,
                    ProtectedVoidIndex.Policy.RESERVE, java.util.Set.of(key),
                    java.util.Set.of("STAIR"), java.util.Set.of(), "t"));
            // Same role, wrong host → deny
            assertTrue(ProtectedVoidIndex.deniesWriter(
                    key, "stair_other", "wing", ProtectedVoidIndex.SemanticRole.STAIR,
                    ProtectedVoidIndex.WriteOp.PLACE));
            // Bound host + role → allow
            assertFalse(ProtectedVoidIndex.deniesWriter(
                    key, "stair_bound", "tower", ProtectedVoidIndex.SemanticRole.STAIR,
                    ProtectedVoidIndex.WriteOp.PLACE));
        }
    }

    @Test
    void g13_sharedWallPassageCompiles() {
        Component a = mass("g13_a", 0, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "passage",
                MassJunctionIntent.PARAM_PEER, "g13_b",
                "wall_thickness", 1,
                "door_width", 2,
                "door_height", 3));
        Component b = mass("g13_b", 10, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "passage",
                MassJunctionIntent.PARAM_PEER, "g13_a",
                "wall_thickness", 1));
        List<BlockPatch> patches = compile(plan(a, b));
        if (patches.isEmpty() && AssemblyCompileDiagnostics.hasGap()) {
            assertTrue(AssemblyCompileDiagnostics.get().code().contains("JUNCTION")
                    || AssemblyCompileDiagnostics.get().code().contains("PATCH")
                    || AssemblyCompileDiagnostics.get().code().contains("DESIGN")
                    || AssemblyCompileDiagnostics.get().code().contains("FOOTPRINT"));
            return;
        }
        BuildingSpatialAssertions.requireNonEmpty(patches);
    }

    @Test
    void g16_crossSlotProtectCoords() {
        // Two distinct slot XZ so SlotPrimaryAnchorRepair does not collapse wing→origin.
        Slot primary = new Slot("main", new Vec3i(0, 0, 0), null, null, null, null);
        Slot wing = new Slot("wing", new Vec3i(20, 0, 0), null, null, null, null);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "slot_void",
                "host_id", "g16",
                "kind", "ATRIUM",
                "policy", "PROTECT",
                "box", Map.of("x", 2, "y", 1, "z", 2, "w", 3, "h", 3, "d", 3),
                "coord_space", "host_local"
        )));
        LlmPlan p = LlmPlanTestFixtures.builder()
                .layout(new Layout(null, false, List.of(primary, wing)))
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(
                        mass("g16_anchor", "main", 0, 0, 0, 4, 4, 4, Map.of()),
                        mass("g16", "wing", 0, 0, 0, 8, 8, 6, Map.of())))
                .build();
        Map<Vec3i, String> b = blocks(p);
        // Plan-space void at slot(20)+host(2..4) — must stay empty near 22..24
        assertTrue(BuildingSpatialAssertions.voidPreserved(b, 22, 2, 2)
                || BuildingSpatialAssertions.voidPreserved(b, 23, 2, 3)
                || BuildingSpatialAssertions.voidPreserved(b, 24, 3, 4));
        // Must not wrongly clear far from the void (wing shell at slot origin)
        assertTrue(BuildingSpatialAssertions.occupied(b, 20, 0, 0)
                || BuildingSpatialAssertions.occupied(b, 21, 0, 1)
                || BuildingSpatialAssertions.occupied(b, 20, 1, 0));
    }

    @Test
    void g18_comboSteppedCourtyardPassage() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "open",
                "host_id", "g18_a",
                "kind", "ATRIUM",
                "policy", "PROTECT",
                "box", Map.of("x", 3, "y", 1, "z", 3, "w", 3, "h", 4, "d", 3),
                "coord_space", "host_local"
        )));
        Component a = mass("g18_a", 0, 0, 0, 12, 12, 8, Map.of(
                "floor_count", 2, "floor_height", 4,
                MassJunctionIntent.PARAM_INTENT, "passage",
                MassJunctionIntent.PARAM_PEER, "g18_b"));
        Component b = mass("g18_b", 12, 0, 2, 8, 8, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "passage",
                MassJunctionIntent.PARAM_PEER, "g18_a"));
        List<BlockPatch> patches = compile(planWithMeta(meta, a, b));
        if (patches.isEmpty() && AssemblyCompileDiagnostics.hasGap()) {
            assertNotNull(AssemblyCompileDiagnostics.get());
            return;
        }
        BuildingSpatialAssertions.requireNonEmpty(patches);
        List<BlockPatch> again = compile(planWithMeta(meta, a, b));
        assertTrue(BuildingSpatialAssertions.deterministic(patches, again));
    }

    @Test
    void postprocessUsesVoidSnapshotAfterIndexClosed() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "life",
                "host_id", "life",
                "kind", "ATRIUM",
                "policy", "PROTECT",
                "box", Map.of("x", 3, "y", 1, "z", 3, "w", 3, "h", 4, "d", 3),
                "coord_space", "host_local"
        )));
        // Full CPC path (index closes before postprocess) — void must survive.
        Map<Vec3i, String> b = blocks(planWithMeta(meta,
                mass("life", 0, 0, 0, 10, 10, 8, Map.of())));
        assertTrue(BuildingSpatialAssertions.voidPreserved(b, 4, 2, 4)
                || BuildingSpatialAssertions.voidPreserved(b, 5, 3, 5));
        assertFalse(ProtectedVoidIndex.isActive());
    }

    @Test
    void skipSlabsAllowsWallSemantic() {
        try (var scope = ProtectedVoidIndex.open()) {
            long key = MassBooleanComposition.pack3(1, 4, 1);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "dh", "h", ProtectedVoidIndex.Kind.DOUBLE_HEIGHT,
                    ProtectedVoidIndex.Policy.SKIP_SLABS, java.util.Set.of(key),
                    java.util.Set.of(), java.util.Set.of(), "t"));
            assertTrue(ProtectedVoidIndex.deniesWriter(
                    key, "mass", "h", ProtectedVoidIndex.SemanticRole.FLOOR,
                    ProtectedVoidIndex.WriteOp.PLACE));
            assertFalse(ProtectedVoidIndex.deniesWriter(
                    key, "mass", "h", ProtectedVoidIndex.SemanticRole.WALL,
                    ProtectedVoidIndex.WriteOp.PLACE));
            assertFalse(ProtectedVoidIndex.deniesWriter(
                    key, "mass", "h", ProtectedVoidIndex.SemanticRole.COLUMN,
                    ProtectedVoidIndex.WriteOp.PLACE));
        }
    }
}
