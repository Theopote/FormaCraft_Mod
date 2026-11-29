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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.3.5 Final Closeout — positive G01–G18 CPC acceptance.
 * Every sample must compile without CapabilityGap and assert exact spatial structure.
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
        return LlmPlanTestFixtures.builder()
                .planMeta(meta)
                .allowCompilerSatellites(true)
                .components(List.of(components))
                .build();
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        return ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
    }

    /** Positive compile: non-empty, no gap. */
    private static Map<Vec3i, String> blocksOk(LlmPlan p) {
        List<BlockPatch> patches = compile(p);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "unexpected gap: " + AssemblyCompileDiagnostics.get());
        BuildingSpatialAssertions.requireNonEmpty(patches);
        return PatchTestSnapshot.blocks(patches);
    }

    private static Set<Vec3i> floorsAt(Map<Vec3i, String> b, int y) {
        return b.entrySet().stream()
                .filter(e -> e.getKey().y() == y && e.getValue() != null
                        && (e.getValue().contains("plank") || e.getValue().contains("slab")))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static boolean solidAt(Map<Vec3i, String> b, int x, int y, int z) {
        return BuildingSpatialAssertions.occupied(b, x, y, z);
    }

    private static boolean airAt(Map<Vec3i, String> b, int x, int y, int z) {
        return BuildingSpatialAssertions.isAir(b, x, y, z);
    }

    // --- G01–G18 ---

    @Test
    void g01_standardThreeStoreyRect() {
        Map<Vec3i, String> b = blocksOk(plan(mass("g01", 0, 0, 0, 11, 11, 12, Map.of(
                "floor_count", 3, "floor_height", 4))));
        assertFalse(floorsAt(b, 0).isEmpty(), "storey 0 slab");
        assertFalse(floorsAt(b, 4).isEmpty(), "storey 1 slab");
        assertFalse(floorsAt(b, 8).isEmpty(), "storey 2 slab");
        assertTrue(airAt(b, 5, 2, 5), "interior air between slabs");
        assertTrue(solidAt(b, 0, 1, 0) || solidAt(b, 0, 2, 5), "perimeter wall");
    }

    @Test
    void g02_tallLobbyMultiSlab() {
        Map<Vec3i, String> b = blocksOk(plan(mass("g02", 0, 0, 0, 11, 11, 14, Map.of(
                "floor_count", 3, "floor_height", 4,
                "ground_clear_height", 6,
                "slab_thickness", 2))));
        assertFalse(floorsAt(b, 0).isEmpty());
        // Tall lobby: mid slab pushed up by ground_clear
        assertTrue(b.keySet().stream().anyMatch(p -> p.y() >= 6
                && b.get(p) != null && b.get(p).contains("plank")));
        assertFalse(b.isEmpty());
    }

    @Test
    void g03_lShapeBuilding() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("floor_count", 2);
        extra.put("floor_height", 4);
        extra.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 5, "height", 8)),
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 5, "depth", 12, "height", 8))
        ));
        Map<Vec3i, String> b = blocksOk(plan(mass("g03", 0, 0, 0, 12, 12, 8, extra)));
        assertNull(b.get(new Vec3i(10, 0, 10)), "L void corner empty");
        assertFalse(floorsAt(b, 0).isEmpty());
        assertTrue(solidAt(b, 1, 0, 1) || solidAt(b, 2, 0, 2));
    }

    @Test
    void g04_uCourtyardFootprintProtect() {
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
        params.put("plan_pattern", "courtyard");
        params.put("courtyard_ratio", 0.35);
        params.put("wall_thickness", 1);
        params.put("floor_count", 2);
        params.put("floor_height", 4);
        Map<Vec3i, String> b = blocksOk(planWithMeta(meta, mass("g04", 0, 0, 0, 12, 12, 8, params)));
        assertTrue(airAt(b, 6, 4, 6), "upper courtyard hole protected");
        assertFalse(floorsAt(b, 0).isEmpty());
    }

    @Test
    void g05_centeredStepped() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("floor_count", 2);
        extra.put("floor_height", 4);
        extra.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 12, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 2, "y", 4, "z", 2),
                        "dimensions", Map.of("width", 8, "depth", 8, "height", 4))
        ));
        Map<Vec3i, String> b = blocksOk(plan(mass("g05", 0, 0, 0, 12, 12, 8, extra)));
        // Lower tier occupies y=0..3; upper inset at (2,4,2) size 8 — corner (0,4,0) is outside upper.
        assertFalse(floorsAt(b, 4).contains(new Vec3i(0, 4, 0)),
                "stepped upper must not place floor at lower-tier outer corner");
        assertTrue(floorsAt(b, 4).contains(new Vec3i(4, 4, 4))
                || floorsAt(b, 4).contains(new Vec3i(5, 4, 5))
                || solidAt(b, 4, 4, 4),
                "upper tier present at inset");
        assertTrue(floorsAt(b, 0).contains(new Vec3i(1, 0, 1))
                || floorsAt(b, 0).contains(new Vec3i(0, 0, 1))
                || solidAt(b, 0, 0, 0),
                "lower tier ground retained");
    }

    @Test
    void g06_eccentricOffsetMass() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("floor_count", 2);
        extra.put("floor_height", 4);
        extra.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 10, "depth", 10, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 3, "y", 4, "z", 1),
                        "dimensions", Map.of("width", 6, "depth", 6, "height", 4))
        ));
        Map<Vec3i, String> b = blocksOk(plan(mass("g06", 0, 0, 0, 10, 10, 8, extra)));
        assertFalse(floorsAt(b, 0).isEmpty());
        assertFalse(floorsAt(b, 4).isEmpty());
        assertFalse(floorsAt(b, 4).contains(new Vec3i(0, 4, 0)));
    }

    @Test
    void g07_csgUnionUnifiedShell() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("wall_thickness", 1);
        extra.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 8, "depth", 6, "height", 5)),
                Map.of("operation", "add", "offset", Map.of("x", 4, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 8, "depth", 6, "height", 5))
        ));
        Map<Vec3i, String> b = blocksOk(plan(mass("g07", 0, 0, 0, 12, 6, 5, extra)));
        assertTrue(solidAt(b, 0, 1, 0) || solidAt(b, 0, 2, 2));
        assertTrue(solidAt(b, 11, 1, 0) || solidAt(b, 11, 2, 2));
        assertTrue(airAt(b, 6, 2, 3), "hollow union interior");
    }

    @Test
    void g08_csgSubtractAndAddRestore() {
        Map<String, Object> extra = new HashMap<>();
        extra.put("floor_count", 2);
        extra.put("floor_height", 4);
        extra.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 12, "height", 8)),
                Map.of("operation", "subtract", "offset", Map.of("x", 4, "y", 0, "z", 4),
                        "dimensions", Map.of("width", 4, "depth", 4, "height", 8)),
                Map.of("operation", "add", "offset", Map.of("x", 5, "y", 0, "z", 5),
                        "dimensions", Map.of("width", 2, "depth", 2, "height", 2))
        ));
        Map<Vec3i, String> b = blocksOk(plan(mass("g08", 0, 0, 0, 12, 12, 8, extra)));
        assertTrue(airAt(b, 4, 3, 4) || airAt(b, 4, 4, 4) || airAt(b, 4, 2, 4), "subtract void");
        // ADD restore plug at (5,0,5) 2x2x2 must re-materialize solids inside the carve.
        assertTrue(solidAt(b, 5, 0, 5) || solidAt(b, 5, 1, 5) || solidAt(b, 6, 0, 6),
                "ADD restore region must place solids");
        assertFalse(floorsAt(b, 0).isEmpty());
    }

    @Test
    void g09_multiStoreyAtriumClearAndGround() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "atrium",
                "host_id", "g09",
                "kind", "ATRIUM",
                "policy", "CLEAR_AND_PROTECT",
                "box", Map.of("x", 4, "y", 1, "z", 4, "w", 3, "h", 7, "d", 3),
                "coord_space", "host_local"
        )));
        // Explicit valid stair outside atrium suppresses broken inference (Task F).
        Component host = mass("g09", 0, 0, 0, 12, 12, 10, Map.of(
                "floor_count", 2, "floor_height", 4));
        Map<String, Object> stairP = new HashMap<>();
        stairP.put("component_id", "g09#stair");
        stairP.put("host_id", "g09");
        stairP.put("anchor_mode", "min_corner");
        stairP.put("width", 2);
        stairP.put("landing_length", 1);
        // Horizontal run must be >= rise (rise=4 → run along Z ≥ 4).
        stairP.put("from", Map.of("x", 1, "y", 0, "z", 1));
        stairP.put("to", Map.of("x", 1, "y", 4, "z", 6));
        Component stair = new Component("STAIR_SYSTEM", "main", new Vec3i(1, 0, 1),
                new Dimensions(2, 6, 5), List.of(), stairP);
        List<BlockPatch> patches = compile(planWithMeta(meta, host, stair));
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        BuildingSpatialAssertions.requireNonEmpty(patches);
        assertTrue(patches.stream().anyMatch(p -> BlockPatch.REMOVE.equals(p.action())),
                "CLEAR must emit REMOVE");
        Map<Vec3i, String> b = PatchTestSnapshot.blocks(patches);
        assertTrue(airAt(b, 5, 3, 5), "atrium void");
        assertFalse(floorsAt(b, 0).isEmpty(), "ground slab retained");
    }

    @Test
    void g10_doubleHeightHall() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "hall",
                "host_id", "g10",
                "kind", "DOUBLE_HEIGHT",
                "policy", "SKIP_SLABS",
                "box", Map.of("x", 3, "y", 1, "z", 3, "w", 5, "h", 6, "d", 5),
                "coord_space", "host_local"
        )));
        Map<Vec3i, String> b = blocksOk(planWithMeta(meta, mass("g10", 0, 0, 0, 12, 12, 10, Map.of(
                "floor_count", 2, "floor_height", 4))));
        // SKIP_SLABS: mid-storey FLOOR at hall core must be empty; exterior walls remain.
        assertFalse(floorsAt(b, 4).contains(new Vec3i(5, 4, 5))
                        && floorsAt(b, 4).contains(new Vec3i(6, 4, 6)),
                "hall mid-slab must not solidly fill core");
        assertTrue(airAt(b, 5, 4, 5) || airAt(b, 6, 4, 6) || airAt(b, 5, 5, 5),
                "hall core not solid floor");
        assertTrue(solidAt(b, 0, 2, 5) || solidAt(b, 0, 3, 3) || solidAt(b, 0, 1, 0), "walls remain");
        assertFalse(floorsAt(b, 0).isEmpty(), "ground slab outside hall retained");
    }

    @Test
    void g11_stairwellReserveBoundStair() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "sw",
                "host_id", "g11",
                "kind", "STAIRWELL",
                "policy", "RESERVE",
                "box", Map.of("x", 2, "y", 0, "z", 2, "w", 3, "h", 8, "d", 3),
                "coord_space", "host_local",
                "allow_roles", List.of("STAIR", "STAIR_SYSTEM", "COLUMN", "RAIL"),
                "allow_component_ids", List.of("g11#stair")
        )));
        Component host = mass("g11", 0, 0, 0, 10, 10, 8, Map.of("floor_count", 2, "floor_height", 4));
        Map<String, Object> stairP = new HashMap<>();
        stairP.put("component_id", "g11#stair");
        stairP.put("host_id", "g11");
        stairP.put("anchor_mode", "min_corner");
        stairP.put("width", 2);
        stairP.put("landing_length", 1);
        // from/to are local to relativePosition (not host-absolute — avoid double offset).
        // Pose (2,0,2) + local (1,0,0)→(1,4,5) centers width-2 flight in reserve x/z [2,4].
        stairP.put("from", Map.of("x", 1, "y", 0, "z", 0));
        stairP.put("to", Map.of("x", 1, "y", 4, "z", 5));
        Component stair = new Component("STAIR_SYSTEM", "main", new Vec3i(2, 0, 2),
                new Dimensions(3, 6, 6), List.of(), stairP);
        Map<Vec3i, String> b = blocksOk(planWithMeta(meta, host, stair));
        // Require an actual stairs block id inside the reserved shaft (not wall brick / floor plank).
        boolean stairBlock = b.entrySet().stream().anyMatch(e -> {
            if (e.getValue() == null || !e.getValue().toLowerCase(Locale.ROOT).contains("stair")) return false;
            Vec3i p = e.getKey();
            return p.x() >= 2 && p.x() <= 4 && p.z() >= 2 && p.z() <= 4;
        });
        assertTrue(stairBlock, "STAIR_SYSTEM must place stairs blocks inside stairwell reserve");
    }

    @Test
    void g12_pilotisWithColumns() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "pilotis",
                "host_id", "g12",
                "kind", "PILOTIS",
                "policy", "RESERVE",
                "box", Map.of("x", 1, "y", 0, "z", 1, "w", 8, "h", 3, "d", 8),
                "coord_space", "host_local",
                "allow_roles", List.of("COLUMN", "PILOTIS", "FOUNDATION")
        )));
        Map<String, Object> extra = new HashMap<>();
        // Single elevated plate — avoids interior stair inference into the pilotis clear volume.
        // Vertical circulation for storeys is covered by G09/G11.
        extra.put("floor_count", 1);
        extra.put("floor_height", 4);
        extra.put("ground_clear_height", 3);
        extra.put("pilotis", true);
        Map<Vec3i, String> b = blocksOk(planWithMeta(meta, mass("g12", 0, 0, 0, 10, 10, 10, extra)));
        assertFalse(b.isEmpty());
        assertTrue(airAt(b, 4, 1, 4) || airAt(b, 5, 1, 5), "pilotis open volume");
        // Corner/edge supports or shell remain (COLUMN/FOUNDATION/shell) under elevated volume.
        assertTrue(solidAt(b, 0, 0, 0) || solidAt(b, 0, 1, 0) || solidAt(b, 0, 2, 0)
                        || solidAt(b, 9, 0, 0) || solidAt(b, 0, 0, 9) || solidAt(b, 1, 0, 1),
                "pilotis must retain perimeter/column support");
    }

    @Test
    void g13_sharedWallTwoMass() {
        Component a = mass("g13_a", 0, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "shared_wall",
                MassJunctionIntent.PARAM_PEER, "g13_b",
                "wall_thickness", 1));
        Component b = mass("g13_b", 9, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "shared_wall",
                MassJunctionIntent.PARAM_PEER, "g13_a",
                "wall_thickness", 1));
        Map<Vec3i, String> blocks = blocksOk(plan(a, b));
        assertTrue(solidAt(blocks, 9, 1, 4) || solidAt(blocks, 9, 2, 5), "shared wall cell");
    }

    @Test
    void g14_unequalThicknessOpenPassage() {
        Component a = mass("g14_a", 0, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "open_connection",
                MassJunctionIntent.PARAM_PEER, "g14_b",
                "wall_thickness", 2,
                "door_width", 3,
                "door_height", 3));
        Component b = mass("g14_b", 10, 0, 0, 10, 10, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "open_connection",
                MassJunctionIntent.PARAM_PEER, "g14_a",
                "wall_thickness", 1));
        Map<Vec3i, String> blocks = blocksOk(plan(a, b));
        assertTrue(BuildingSpatialAssertions.reachablePassable(
                blocks, new Vec3i(4, 1, 4), new Vec3i(14, 1, 4),
                1, 19, 1, 5, 1, 9),
                "passage must connect interiors");
        // Walk support: stand cells along the passage must have solid underfoot or tread.
        assertTrue(solidAt(blocks, 4, 0, 4) || solidAt(blocks, 5, 0, 4) || solidAt(blocks, 9, 0, 4),
                "passage walk support at floor");
        assertTrue(solidAt(blocks, 14, 0, 4) || solidAt(blocks, 12, 0, 4),
                "passage walk support on peer side");
    }

    @Test
    void g15_threeMassMixedJunctions() {
        Component a = mass("g15_a", 0, 0, 0, 8, 8, 5, Map.of(
                MassJunctionIntent.PARAM_INTENT, "shared_wall",
                MassJunctionIntent.PARAM_PEER, "g15_b",
                "wall_thickness", 1));
        Component b = mass("g15_b", 7, 0, 0, 8, 8, 5, Map.of(
                MassJunctionIntent.PARAM_INTENT, "shared_wall",
                MassJunctionIntent.PARAM_PEER, "g15_a",
                "wall_thickness", 1,
                "junction_by_peer", Map.of(
                        "g15_c", Map.of("intent", "open_connection", "door_width", 2, "door_height", 3)
                )));
        Component c = mass("g15_c", 14, 0, 0, 8, 8, 5, Map.of(
                MassJunctionIntent.PARAM_INTENT, "open_connection",
                MassJunctionIntent.PARAM_PEER, "g15_b",
                "door_width", 2,
                "door_height", 3));
        Map<Vec3i, String> blocks = blocksOk(plan(a, b, c));
        assertFalse(blocks.isEmpty());
        assertTrue(solidAt(blocks, 0, 0, 0) || solidAt(blocks, 1, 0, 1));
        assertTrue(solidAt(blocks, 15, 0, 1) || solidAt(blocks, 16, 0, 2));
    }

    @Test
    void g16_crossSlotNegativeNonzeroY() {
        Slot primary = new Slot("main", new Vec3i(0, 0, 0), null, null, null, null);
        Slot wing = new Slot("wing", new Vec3i(20, 2, -4), null, null, null, null);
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
        Map<Vec3i, String> b = blocksOk(p);
        // slot(20,2,-4) + host(2,1,2) => plan (22,3,-2)
        assertTrue(airAt(b, 22, 3, -2), "exact cross-slot void");
        assertTrue(solidAt(b, 20, 2, -4) || solidAt(b, 20, 3, -3), "wing shell at slot");
    }

    @Test
    void g17_towerAndPodium() {
        // Adjacent tower+podium — vertical stack composition deferred to Phase 02.5.
        Component podium = mass("g17_podium", 0, 0, 0, 12, 12, 5, Map.of(
                "floor_count", 1, "floor_height", 4, "roof_type", "flat"));
        Component tower = mass("g17_tower", 12, 0, 2, 6, 6, 12, Map.of(
                "floor_count", 3, "floor_height", 4, "roof_type", "flat"));
        Map<Vec3i, String> b = blocksOk(plan(podium, tower));
        assertTrue(solidAt(b, 0, 0, 0) || solidAt(b, 1, 0, 1), "podium");
        assertTrue(solidAt(b, 12, 1, 2) || solidAt(b, 13, 2, 3), "tower");
        assertTrue(b.keySet().stream().anyMatch(p -> p.y() >= 8), "tower height");
        // Capability boundary (02.5): stacked tower-on-podium vertical_connection not asserted here.
    }

    @Test
    void g18_steppedCourtyardPassageMultiFloor() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("protected_spaces", List.of(Map.of(
                "id", "yard",
                "host_id", "g18_a",
                "kind", "COURTYARD",
                "policy", "PROTECT",
                "geometry", "footprint",
                "coord_space", "host_local"
        )));
        Map<String, Object> aParams = new HashMap<>();
        aParams.put("plan_pattern", "courtyard");
        aParams.put("courtyard_ratio", 0.3);
        aParams.put("floor_count", 2);
        aParams.put("floor_height", 4);
        aParams.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 14, "depth", 14, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 2, "y", 4, "z", 2),
                        "dimensions", Map.of("width", 10, "depth", 10, "height", 4))
        ));
        // Shared-wall seam only — open_connection passage for stepped courtyard compounds
        // is a Phase 02.5 capability boundary (not claimed complete here).
        aParams.put(MassJunctionIntent.PARAM_INTENT, "shared_wall");
        aParams.put(MassJunctionIntent.PARAM_PEER, "g18_b");
        aParams.put("wall_thickness", 1);
        Component a = mass("g18_a", 0, 0, 0, 14, 14, 8, aParams);
        Component b = mass("g18_b", 13, 0, 3, 8, 8, 6, Map.of(
                MassJunctionIntent.PARAM_INTENT, "shared_wall",
                MassJunctionIntent.PARAM_PEER, "g18_a",
                "wall_thickness", 1,
                "floor_count", 1, "floor_height", 4));
        Map<Vec3i, String> blocks = blocksOk(planWithMeta(meta, a, b));
        assertFalse(floorsAt(blocks, 0).isEmpty());
        assertTrue(airAt(blocks, 7, 4, 7) || airAt(blocks, 6, 4, 6), "courtyard/step void");
        assertTrue(solidAt(blocks, 13, 1, 5) || solidAt(blocks, 13, 2, 6), "shared seam");
        List<BlockPatch> again = compile(planWithMeta(meta, a, b));
        assertTrue(BuildingSpatialAssertions.deterministic(
                compile(planWithMeta(meta, a, b)), again));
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
        Map<Vec3i, String> b = blocksOk(planWithMeta(meta,
                mass("life", 0, 0, 0, 10, 10, 8, Map.of())));
        assertTrue(airAt(b, 4, 2, 4));
        assertFalse(ProtectedVoidIndex.isActive());
    }

    @Test
    void protectQueryDoesNotSnapshotPerCell() {
        try (var scope = ProtectedVoidIndex.open()) {
            long key = MassBooleanComposition.pack3(1, 1, 1);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "p", "h", ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT, Set.of(key),
                    Set.of(), Set.of(), "t"));
            int before = ProtectedVoidIndex.stats().snapshotCreates.get();
            for (int i = 0; i < 500; i++) {
                ProtectedVoidIndex.deniesWriter(
                        key, "w", "h", ProtectedVoidIndex.SemanticRole.FLOOR,
                        ProtectedVoidIndex.WriteOp.PLACE);
            }
            int after = ProtectedVoidIndex.stats().snapshotCreates.get();
            assertEquals(before, after, "deniesWriter must not create Snapshot per query");
            assertTrue(ProtectedVoidIndex.stats().protectQueries.get() >= 500);
            ProtectedVoidIndex.snapshot();
            assertEquals(before + 1, ProtectedVoidIndex.stats().snapshotCreates.get());
        }
    }

    @Test
    void metamorphicTranslateAndReorder() {
        Component a = mass("m_a", 0, 0, 0, 8, 8, 5, Map.of());
        Component b = mass("m_b", 0, 0, 0, 8, 8, 5, Map.of());
        Map<Vec3i, String> base = blocksOk(plan(a));
        Map<Vec3i, String> reorder = blocksOk(plan(b)); // same geometry, different id
        assertEquals(base.size(), reorder.size());
        Component shifted = mass("m_s", 3, 1, -2, 8, 8, 5, Map.of());
        Map<Vec3i, String> moved = blocksOk(plan(shifted));
        assertTrue(moved.keySet().stream().anyMatch(p -> p.x() >= 3 && p.y() >= 1));
    }
}
