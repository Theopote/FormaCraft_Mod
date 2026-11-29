package com.formacraft.server.compiler;

import com.formacraft.common.generation.CompileCapabilityDiagnostics;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofCoordinateContract;
import com.formacraft.common.generation.component.util.RoofExposedSurface;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.generation.component.util.RoofVoxelQuality;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.2.1 Task A — foundation entry gate (coords, topology, openings/support, contracts).
 */
class RoofFoundationEntryGate02421Test {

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

    @Test
    void a1_planToHost_subtractsSlotAndHostMin() {
        // Counter-example from acceptance: plan X=124, slot=100, hostMin=20 → host-local 4.
        Vec3i planOrigin = RoofCoordinateContract.planOrigin(
                new Vec3i(20, 0, 0), new Vec3i(100, 0, 0));
        assertEquals(120, planOrigin.x());
        long planKey = MassBooleanComposition.pack3(124, 5, 0);
        long host = RoofCoordinateContract.planKeyToHostLocalPack2(planKey, planOrigin);
        assertEquals(4, MassBooleanComposition.unpackX(host));
        assertEquals(0, MassBooleanComposition.unpackZ(host));
    }

    @Test
    void a1_centerAnchor_resolvesMinCorner() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "center_host");
        params.put("anchor_mode", "center");
        Component host = new Component("MASS_MAIN", "main", new Vec3i(10, 0, 10),
                new Dimensions(8, 8, 5), List.of(), params);
        Vec3i min = RoofCoordinateContract.hostOrigin("center_host", host);
        // CENTER at (10,0,10) with 8×8 → min corner (6,0,6).
        assertEquals(6, min.x());
        assertEquals(6, min.z());
    }

    @Test
    void a1_pack2Translate_negativeAndNonZero() {
        Set<Long> src = Set.of(
                MassBooleanComposition.pack2(1, 2),
                MassBooleanComposition.pack2(3, 4));
        Set<Long> moved = RoofCoordinateContract.translatePack2(src, -5, 10);
        assertEquals(Set.of(
                MassBooleanComposition.pack2(-4, 12),
                MassBooleanComposition.pack2(-2, 14)), moved);
        Set<Long> roofLocal = RoofCoordinateContract.hostLocalToRoofLocal(
                Set.of(MassBooleanComposition.pack2(20, 30)), 20, 30);
        assertEquals(Set.of(MassBooleanComposition.pack2(0, 0)), roofLocal);
    }

    @Test
    void a1_nonzeroSlot_roofStillAttaches() {
        // Primary slot is rebased to plan origin; place the mass/roof on a secondary slot.
        Slot main = new Slot("main", new Vec3i(0, 0, 0), null, null, null, null);
        Slot wing = new Slot("wing", new Vec3i(100, 3, -20), null, null, null, null);
        Map<String, Object> massParams = new HashMap<>();
        massParams.put("component_id", "a1s");
        massParams.put("anchor_mode", "min_corner");
        massParams.put("wall_block", "minecraft:stone_bricks");
        massParams.put("floor_block", "minecraft:oak_planks");
        massParams.put("hollow", true);
        massParams.put("roof_type", "none");
        Component mass = new Component("MASS_MAIN", "wing", new Vec3i(0, 0, 0),
                new Dimensions(8, 8, 5), List.of(), massParams);
        Map<String, Object> roofParams = new HashMap<>();
        roofParams.put("component_id", "a1s#roof");
        roofParams.put("host_id", "a1s");
        roofParams.put("anchor_mode", "min_corner");
        roofParams.put("roof_type", "gable");
        Component roofComp = new Component("ROOF", "wing", new Vec3i(0, 4, 0),
                new Dimensions(8, 8, 4), List.of(), roofParams);
        LlmPlan p = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false, List.of(main, wing)))
                .components(List.of(mass, roofComp))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty());
        Map<Vec3i, String> b = PatchTestSnapshot.blocks(patches);
        assertTrue(b.keySet().stream().anyMatch(v -> v.x() >= 100),
                () -> "slot X applied; xs=" + b.keySet().stream().map(Vec3i::x).distinct().sorted().toList());
        assertTrue(b.keySet().stream().anyMatch(v -> v.y() >= 3), "slot Y applied");
        assertTrue(b.keySet().stream().anyMatch(v -> v.z() <= -10), "slot Z applied");
    }

    @Test
    void a2_courtyard_vs_u_vs_cross() {
        // True courtyard 10×10 ring with 4×4 hole.
        Set<Long> ring = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                if (x >= 3 && x < 7 && z >= 3 && z < 7) continue;
                ring.add(MassBooleanComposition.pack2(x, z));
            }
        }
        assertEquals(RoofGeometryContract.OutlineClass.COURTYARD,
                RoofGeometryContract.classifyOutline(ring));
        assertFalse(RoofExposedSurface.enclosedInteriorHoles(ring).isEmpty());

        // U-shape: 10×10 minus north edge notch 4×6.
        Set<Long> u = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                if (x >= 3 && x < 7 && z < 6) continue;
                u.add(MassBooleanComposition.pack2(x, z));
            }
        }
        assertNotEquals(RoofGeometryContract.OutlineClass.COURTYARD,
                RoofGeometryContract.classifyOutline(u));
        assertEquals(RoofGeometryContract.OutlineClass.U_SHAPE,
                RoofGeometryContract.classifyOutline(u));
        assertTrue(RoofExposedSurface.enclosedInteriorHoles(u).isEmpty());

        // Cross: plus shape inside 10×10.
        Set<Long> cross = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) {
            for (int z = 3; z < 7; z++) cross.add(MassBooleanComposition.pack2(x, z));
        }
        for (int z = 0; z < 10; z++) {
            for (int x = 3; x < 7; x++) cross.add(MassBooleanComposition.pack2(x, z));
        }
        assertNotEquals(RoofGeometryContract.OutlineClass.COURTYARD,
                RoofGeometryContract.classifyOutline(cross));
        assertEquals(RoofGeometryContract.OutlineClass.IRREGULAR,
                RoofGeometryContract.classifyOutline(cross));
    }

    @Test
    void a2_capabilityMatrix_notAllPass() {
        assertEquals(RoofGeometryContract.FootprintCapability.NATIVE,
                RoofGeometryContract.footprintCapability(
                        RoofTypeKind.GABLE, RoofGeometryContract.OutlineClass.RECT));
        assertEquals(RoofGeometryContract.FootprintCapability.NATIVE,
                RoofGeometryContract.footprintCapability(
                        RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.L_SHAPE));
        assertEquals(RoofGeometryContract.FootprintCapability.MASKED,
                RoofGeometryContract.footprintCapability(
                        RoofTypeKind.GABLE, RoofGeometryContract.OutlineClass.COURTYARD));
        assertEquals(RoofGeometryContract.FootprintCapability.COMPOSITE_REQUIRED,
                RoofGeometryContract.footprintCapability(
                        RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.IRREGULAR));
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.GABLE, RoofGeometryContract.OutlineClass.COURTYARD).isEmpty());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.IRREGULAR).isPresent());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.L_SHAPE).isEmpty());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.PYRAMID, RoofGeometryContract.OutlineClass.HEXAGON).isEmpty());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.PYRAMID, RoofGeometryContract.OutlineClass.IRREGULAR).isPresent(),
                "inventory still flags PYRAMID×IRREGULAR as COMPOSITE_REQUIRED");
    }

    @Test
    void a2_compositeRequired_degradesToMaskedEmit() {
        // Live oct18_evening_4: PYRAMID on irregular host must not hard-fail the whole plan.
        Map<String, Object> massParams = new HashMap<>();
        massParams.put("component_id", "comp_host");
        massParams.put("anchor_mode", "min_corner");
        massParams.put("wall_block", "minecraft:stone_bricks");
        massParams.put("floor_block", "minecraft:oak_planks");
        massParams.put("hollow", true);
        massParams.put("roof_type", "none");
        massParams.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 10, "depth", 6, "height", 5)),
                Map.of("operation", "add", "offset", Map.of("x", 4, "y", 0, "z", 2),
                        "dimensions", Map.of("width", 4, "depth", 8, "height", 5))
        ));
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(14, 10, 5), List.of(), massParams);
        Map<String, Object> roofParams = new HashMap<>();
        roofParams.put("component_id", "comp_roof");
        roofParams.put("host_id", "comp_host");
        roofParams.put("anchor_mode", "min_corner");
        roofParams.put("roof_type", "pyramid");
        Component roofComp = new Component("ROOF", "main", new Vec3i(0, 4, 0),
                new Dimensions(14, 10, 4), List.of(), roofParams);
        LlmPlan p = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(mass, roofComp))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty());
        assertTrue(AssemblyCompileDiagnostics.softWarnings().stream()
                        .anyMatch(w -> "ROOF_COMPOSITE_MASKED".equals(w.code())),
                "COMPOSITE_REQUIRED should soft-degrade to masked emit");
    }

    @Test
    void a3_structuredSkyPolicy_onSpace() {
        try (var scope = ProtectedVoidIndex.open()) {
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "sky", "h", ProtectedVoidIndex.Kind.ATRIUM, ProtectedVoidIndex.Policy.PROTECT,
                    Set.of(MassBooleanComposition.pack3(2, 2, 2)),
                    Set.of(), Set.of(), "protected_spaces", "OPEN_TO_SKY"));
            ProtectedVoidIndex.Space s = ProtectedVoidIndex.get("sky");
            assertEquals("OPEN_TO_SKY", s.skyPolicy());
            assertEquals(com.formacraft.common.generation.component.util.RoofHostBinding.SkyPolicy.OPEN_TO_SKY,
                    com.formacraft.common.generation.component.util.RoofHostBinding.skyPolicy(null, s));
        }
    }

    @Test
    void a1_thinDeck_roofSeatedOneAboveTopSolid_binds() {
        // Live pavilion pattern: MASS height=1 (top solid y=0), ROOF at y=1.
        Map<String, Object> massParams = new HashMap<>();
        massParams.put("component_id", "deck");
        massParams.put("anchor_mode", "min_corner");
        massParams.put("wall_block", "minecraft:oak_planks");
        massParams.put("floor_block", "minecraft:oak_planks");
        massParams.put("hollow", false);
        massParams.put("roof_type", "none");
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(5, 5, 1), List.of(), massParams);
        Map<String, Object> roofParams = new HashMap<>();
        roofParams.put("component_id", "deck#roof");
        roofParams.put("host_id", "deck");
        roofParams.put("anchor_mode", "min_corner");
        roofParams.put("roof_type", "gable");
        Component roofComp = new Component("ROOF", "main", new Vec3i(0, 1, 0),
                new Dimensions(7, 7, 2), List.of(), roofParams);
        LlmPlan p = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(mass, roofComp))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty());
        assertTrue(patches.stream().anyMatch(b -> b.dy() >= 1
                        && b.targetBlock() != null
                        && (b.targetBlock().contains("stair") || b.targetBlock().contains("slab")
                        || b.targetBlock().contains("plank") || b.targetBlock().contains("tile"))),
                "roof must emit above the thin deck");
    }

    @Test
    void a3_floatingRoof_detectedWithSupportAuthority() {
        List<BlockPatch> island = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 1, 5, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 10, 5, 10, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 11, 5, 10, "minecraft:oak_stairs")
        );
        Set<Long> support = Set.of(
                MassBooleanComposition.pack2(0, 0),
                MassBooleanComposition.pack2(1, 0));
        var report = RoofVoxelQuality.inspectRoof(island, support, "gable", support, 0);
        assertTrue(report.detachedClusters() >= 1,
                "island at y=5 with supportY=0 must be detached");
        assertTrue(report.floatingCells() >= 2);
    }

    @Test
    void a3_steppedSlope_attachesAtSupportPlane() {
        // Diagonal stair-step slope connected via Moore-step neighbors.
        List<BlockPatch> slope = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 0, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 1, 1, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 2, 2, 0, "minecraft:oak_stairs")
        );
        Set<Long> support = Set.of(MassBooleanComposition.pack2(0, 0));
        var report = RoofVoxelQuality.inspectRoof(slope, support, "shed", support, 0);
        assertEquals(0, report.detachedClusters(),
                "stepped slope reachable from support plane must stay attached");
    }

    @Test
    void a3_overhungEave_seedsOutsideHostSupportXz() {
        // Cone/pyramid eaves sit outside the host top; host columns jump above the plane.
        List<BlockPatch> overhung = List.of(
                new BlockPatch(BlockPatch.PLACE, -2, 0, 0, "minecraft:gold_block"), // eave outside host
                new BlockPatch(BlockPatch.PLACE, -1, 1, 0, "minecraft:gold_block"),
                new BlockPatch(BlockPatch.PLACE, 0, 2, 0, "minecraft:gold_block")   // over host
        );
        Set<Long> support = Set.of(MassBooleanComposition.pack2(0, 0));
        var report = RoofVoxelQuality.inspectRoof(overhung, support, "cone", support, 0);
        assertEquals(0, report.detachedClusters(),
                "overhung eave in the support plane band must anchor the slope");
    }

    @Test
    void a4_v05_csgRecovery_withLegalRoof() {
        // Subtract only lower storeys so the top plane stays solid for a legal pitched roof.
        Map<String, Object> csg = new HashMap<>();
        csg.put("roof_type", "none");
        csg.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 10, "depth", 10, "height", 5)),
                Map.of("operation", "subtract", "offset", Map.of("x", 2, "y", 0, "z", 2),
                        "dimensions", Map.of("width", 6, "depth", 6, "height", 3)),
                Map.of("operation", "add", "offset", Map.of("x", 4, "y", 0, "z", 4),
                        "dimensions", Map.of("width", 2, "depth", 2, "height", 3))
        ));
        Component mass = mass("v05r", 0, 0, 0, 10, 10, 5, csg);
        Component roof = roof("v05r#roof", "v05r", "gable", 10, 10, 5, Map.of());
        LlmPlan p = LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(mass, roof))
                .build();
        List<BlockPatch> patches = ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        Map<Vec3i, String> b = PatchTestSnapshot.blocks(patches);
        assertTrue(b.containsKey(new Vec3i(4, 1, 4)) || b.containsKey(new Vec3i(5, 1, 5))
                || b.keySet().stream().anyMatch(v -> v.x() >= 4 && v.x() <= 5 && v.z() >= 4 && v.z() <= 5),
                "CSG recovery core must remain occupied");
        assertTrue(b.keySet().stream().anyMatch(v -> v.y() >= 5), "roof cells above mass");
        assertFalse(b.isEmpty());
    }

    @Test
    void a4_placeRecordRole_preserved() {
        try (var scope = com.formacraft.common.generation.component.util.PatchSemanticIndex.open()) {
            PatchOccupancyIndex idx = new PatchOccupancyIndex();
            Component mass = mass("own", 0, 0, 0, 4, 4, 3, Map.of());
            com.formacraft.common.generation.component.util.PatchSemanticIndex.stageLocal(
                    1, 0, 1, ProtectedVoidIndex.SemanticRole.FLOOR);
            com.formacraft.common.generation.component.util.PatchSemanticIndex.stageLocal(
                    1, 1, 1, ProtectedVoidIndex.SemanticRole.WALL);
            List<BlockPatch> floorPatch = List.of(
                    new BlockPatch(BlockPatch.PLACE, 1, 0, 1, "minecraft:oak_planks"));
            List<BlockPatch> wallPatch = List.of(
                    new BlockPatch(BlockPatch.PLACE, 1, 1, 1, "minecraft:stone_bricks"));
            assertTrue(idx.accept(mass, floorPatch).isEmpty());
            assertTrue(idx.accept(mass, wallPatch).isEmpty());
            var ownership = idx.toOwnershipMap();
            long ka = MassBooleanComposition.pack3(1, 0, 1);
            long kb = MassBooleanComposition.pack3(1, 1, 1);
            assertEquals(ProtectedVoidIndex.SemanticRole.FLOOR, ownership.get(ka).role());
            assertEquals(ProtectedVoidIndex.SemanticRole.WALL, ownership.get(kb).role());
            assertEquals("minecraft:oak_planks", idx.placeAt(new BlockPos(1, 0, 1)).targetBlock());
            assertEquals("minecraft:stone_bricks", idx.placeAt(new BlockPos(1, 1, 1)).targetBlock());
        }
    }

    private static Component mass(String id, int x, int y, int z, int w, int d, int h, Map<String, Object> extra) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        if (extra != null) p.putAll(extra);
        return new Component("MASS_MAIN", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(String id, String host, String type, int w, int d, int h, Map<String, Object> extra) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        p.put("roof_type", type);
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(0, Math.max(0, h - 1), 0),
                new Dimensions(w, d, Math.max(2, Math.min(w, d) / 2)), List.of(), p);
    }
}
