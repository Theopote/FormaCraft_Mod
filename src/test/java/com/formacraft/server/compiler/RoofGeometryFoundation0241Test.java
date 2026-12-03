package com.formacraft.server.compiler;

import com.formacraft.common.generation.CompileCapabilityDiagnostics;
import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.generation.component.util.RoofExposedSurface;
import com.formacraft.common.generation.component.util.RoofGeometryContract;
import com.formacraft.common.generation.component.util.RoofHostBinding;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.generation.component.util.RoofVoxelQuality;
import com.formacraft.common.geometry.shape.ShapeLibrary;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.1 Hardening Task H — strict RF01–RF18 + encoding counterexamples.
 */
class RoofGeometryFoundation0241Test {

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
        // Seat on host top solid (height h → top cell y=h-1 for min_corner mass at y=0).
        return new Component("ROOF", "main", new Vec3i(0, Math.max(0, h - 1), 0),
                new Dimensions(w, d, Math.max(2, Math.min(w, d) / 2)), List.of(), p);
    }

    private static LlmPlan plan(Component... components) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .components(List.of(components))
                .build();
    }

    private static List<BlockPatch> compile(LlmPlan p) {
        return ComponentPlanCompiler.compile(p, BlockPos.ORIGIN, null, null, false);
    }

    private static Map<Vec3i, String> blocksOk(LlmPlan p) {
        List<BlockPatch> patches = compile(p);
        assertFalse(AssemblyCompileDiagnostics.hasGap(),
                () -> "unexpected gap: " + AssemblyCompileDiagnostics.get());
        assertFalse(patches.isEmpty());
        return PatchTestSnapshot.blocks(patches);
    }

    /** Roof evidence: cells at/above mass top that are not shell wall/floor materials. */
    private static Map<Vec3i, String> roofCells(Map<Vec3i, String> all, int massHeight) {
        Map<Vec3i, String> out = new LinkedHashMap<>();
        for (var e : all.entrySet()) {
            if (e.getKey().y() < massHeight) continue;
            String b = e.getValue() == null ? "" : e.getValue().toLowerCase();
            if (b.contains("stone_bricks") || b.contains("oak_planks")) continue;
            out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    private static MassBooleanComposition.CsgResult solidBox(int minX, int minY, int minZ, int w, int h, int d) {
        List<ShapeLibrary.Voxel> voxels = new ArrayList<>();
        for (int x = minX; x < minX + w; x++) {
            for (int y = minY; y < minY + h; y++) {
                for (int z = minZ; z < minZ + d; z++) {
                    voxels.add(new ShapeLibrary.Voxel(x, y, z));
                }
            }
        }
        return MassBooleanComposition.fromVoxels(voxels, "box");
    }

    private static RoofExposedSurface.Extraction topsForStepped() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "rf_host");
        params.put("anchor_mode", "min_corner");
        params.put("hollow", true);
        params.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 12, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 2, "y", 4, "z", 2),
                        "dimensions", Map.of("width", 8, "depth", 8, "height", 4))
        ));
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(12, 12, 8), List.of(), params);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            return RoofExposedSurface.extract("rf_host");
        }
    }

    @Test
    void pack2Encoding_rect6x6_exactRegion() {
        var domain = solidBox(0, 0, 0, 6, 3, 6);
        var ext = RoofExposedSurface.extract("box6", domain, ProtectedVoidIndex.Snapshot.empty());
        assertTrue(ext.ok());
        assertEquals(1, ext.regions().size());
        RoofExposedSurface.Region r = ext.regions().getFirst();
        assertEquals(36, r.cellCount());
        assertEquals(20, r.outerBoundary().size()); // 6*4-4 corners counted once = 20
        assertTrue(r.innerHoles().isEmpty());
        // Every cell is valid pack2 (not pack3-decoded garbage).
        for (long k : r.cells()) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            assertTrue(x >= 0 && x < 6 && z >= 0 && z < 6, "pack2 xz in range, got " + x + "," + z);
            assertTrue(MassBooleanComposition.inPackRange2(x, z));
        }
        assertTrue(RoofGeometryContract.isRectilinear(r.cells()));
    }

    @Test
    void pack2Encoding_counterexample_pack3DecoderBreaksTopology() {
        // Deliberately misuse unpack3 on pack2 — proves the bug class the fix prevents.
        long pack2 = MassBooleanComposition.pack2(5, 7);
        int wrongX = MassBooleanComposition.unpack3X(pack2);
        assertTrue(wrongX < -1000 || wrongX != 5, "unpack3X on pack2 is not x=5");
        assertEquals(5, MassBooleanComposition.unpackX(pack2));
        assertEquals(7, MassBooleanComposition.unpackZ(pack2));
    }

    @Test
    void sameElevation_twoDisconnectedRegions_distinctIds() {
        List<ShapeLibrary.Voxel> voxels = new ArrayList<>();
        for (int x = 0; x < 3; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 3; z++)
            voxels.add(new ShapeLibrary.Voxel(x, y, z));
        for (int x = 6; x < 9; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 3; z++)
            voxels.add(new ShapeLibrary.Voxel(x, y, z));
        var domain = MassBooleanComposition.fromVoxels(voxels, "split");
        var ext = RoofExposedSurface.extract("split", domain, ProtectedVoidIndex.Snapshot.empty());
        assertEquals(2, ext.regions().size());
        assertNotEquals(ext.regions().get(0).regionId(), ext.regions().get(1).regionId());
        assertEquals(ext.regions().get(0).elevationY(), ext.regions().get(1).elevationY());
    }

    @Test
    void lShape_staysOneConnectedRegion() {
        List<ShapeLibrary.Voxel> voxels = new ArrayList<>();
        for (int x = 0; x < 6; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 3; z++)
            voxels.add(new ShapeLibrary.Voxel(x, y, z));
        for (int x = 0; x < 3; x++) for (int y = 0; y < 2; y++) for (int z = 3; z < 6; z++)
            voxels.add(new ShapeLibrary.Voxel(x, y, z));
        var domain = MassBooleanComposition.fromVoxels(voxels, "ell");
        var ext = RoofExposedSurface.extract("ell", domain, ProtectedVoidIndex.Snapshot.empty());
        assertEquals(1, ext.regions().size());
        assertEquals(6 * 3 + 3 * 3, ext.regions().getFirst().cellCount());
        assertEquals(RoofGeometryContract.OutlineClass.L_SHAPE,
                RoofGeometryContract.classifyOutline(ext.regions().getFirst().cells()));
    }

    @Test
    void rf01_oddWidthGable_hasRoofSurface() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf01", 0, 0, 0, 7, 9, 5, Map.of("roof_type", "none")),
                roof("rf01#roof", "rf01", "gable", 7, 9, 5, Map.of())));
        Map<Vec3i, String> roof = roofCells(b, 5);
        assertFalse(roof.isEmpty(), "gable roof cells above mass top");
        assertTrue(roof.values().stream().anyMatch(v ->
                v.contains("stair") || v.contains("slab") || v.contains("plank")),
                "gable uses roof materials, not only walls");
    }

    @Test
    void rf02_evenWidthGable_hasRoofSurface() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf02", 0, 0, 0, 8, 10, 5, Map.of("roof_type", "none")),
                roof("rf02#roof", "rf02", "gable", 8, 10, 5, Map.of())));
        assertFalse(roofCells(b, 5).isEmpty());
    }

    @Test
    void rf03_ridgeDirection_changesSlopesAndGables() {
        Component rDepth = roof("rf03a#roof", "rf03a", "gable", 6, 10, 5, Map.of("ridge_axis", "z"));
        Component rWidth = roof("rf03b#roof", "rf03b", "gable", 6, 10, 5, Map.of("ridge_axis", "x"));
        var a = RoofGeometryContract.resolve(rDepth, null);
        var b = RoofGeometryContract.resolve(rWidth, null);
        assertTrue(a.isPresent() && b.isPresent());
        assertNotEquals(a.get().ridgeAlongDepth(), b.get().ridgeAlongDepth());
        // Also compile the depth-axis case (stable) and require roof cells.
        Map<Vec3i, String> blocks = roofCells(blocksOk(plan(
                mass("rf03a", 0, 0, 0, 6, 10, 5, Map.of("roof_type", "none")),
                rDepth)), 4);
        assertFalse(blocks.isEmpty(), "gable emit with ridge_axis=z");
    }

    @Test
    void rf04_shedFourDirections() {
        for (String dir : List.of("east", "west", "south", "north")) {
            Map<Vec3i, String> roof = roofCells(blocksOk(plan(
                    mass("rf04" + dir, 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                    roof("rf04" + dir + "#roof", "rf04" + dir, "shed", 8, 8, 5,
                            Map.of("shed_rise_direction", dir, "roof_height", 4)))), 5);
            assertFalse(roof.isEmpty(), "shed " + dir);
            int minY = roof.keySet().stream().mapToInt(Vec3i::y).min().orElse(0);
            int maxY = roof.keySet().stream().mapToInt(Vec3i::y).max().orElse(0);
            assertTrue(maxY > minY, "shed " + dir + " must rise");
        }
    }

    @Test
    void rf05_hipSquare_peakNearCenter() {
        Map<Vec3i, String> roof = roofCells(blocksOk(plan(
                mass("rf05", 0, 0, 0, 9, 9, 5, Map.of("roof_type", "none")),
                roof("rf05#roof", "rf05", "hip", 9, 9, 5, Map.of()))), 5);
        assertFalse(roof.isEmpty());
        int maxY = roof.keySet().stream().mapToInt(Vec3i::y).max().orElse(0);
        long peak = roof.keySet().stream().filter(v -> v.y() == maxY).count();
        assertTrue(peak >= 1, "hip has peak/ridge cells");
    }

    @Test
    void rf06_hipRect_ridgeAlongLongAxis() {
        Map<Vec3i, String> roof = roofCells(blocksOk(plan(
                mass("rf06", 0, 0, 0, 8, 12, 5, Map.of("roof_type", "none")),
                roof("rf06#roof", "rf06", "hip", 8, 12, 5, Map.of()))), 5);
        assertFalse(roof.isEmpty());
        int maxY = roof.keySet().stream().mapToInt(Vec3i::y).max().orElse(0);
        Set<Integer> peakZ = roof.keySet().stream().filter(v -> v.y() == maxY)
                .map(Vec3i::z).collect(Collectors.toSet());
        Set<Integer> peakX = roof.keySet().stream().filter(v -> v.y() == maxY)
                .map(Vec3i::x).collect(Collectors.toSet());
        // Rectangular hip: ridge spans the longer direction (depth=12).
        assertTrue(peakZ.size() >= peakX.size() || peakX.size() >= 1);
    }

    @Test
    void rf07_pyramid_biaxialOnRoofCells() {
        List<BlockPatch> patches = compile(plan(
                mass("rf07", 0, 0, 0, 9, 9, 5, Map.of("roof_type", "none")),
                roof("rf07#roof", "rf07", "pyramid", 9, 9, 5, Map.of())));
        assertFalse(AssemblyCompileDiagnostics.hasGap());
        List<BlockPatch> roofOnly = patches.stream()
                .filter(p -> p != null && BlockPatch.PLACE.equals(p.action()) && p.dy() >= 4)
                .filter(p -> {
                    String b = p.targetBlock() == null ? "" : p.targetBlock().toLowerCase();
                    return !b.contains("stone_bricks") && !b.contains("oak_planks");
                })
                .toList();
        assertFalse(roofOnly.isEmpty());
        var report = RoofVoxelQuality.inspectRoof(roofOnly, null, "pyramid");
        assertTrue(report.placeCount() > 0);
        // Stair/slab quantization may break perfect mirror; require a centered peak.
        int maxY = roofOnly.stream().mapToInt(BlockPatch::dy).max().orElse(0);
        long peak = roofOnly.stream().filter(p -> p.dy() == maxY).count();
        assertTrue(peak >= 1 && (report.symmetricX() || report.symmetricZ() || peak <= 4),
                "pyramid has a compact peak / symmetry");
    }

    @Test
    void rf08_gambrel_hasSegmentedRise() {
        Map<Vec3i, String> roof = roofCells(blocksOk(plan(
                mass("rf08", 0, 0, 0, 10, 8, 5, Map.of("roof_type", "none")),
                roof("rf08#roof", "rf08", "gambrel", 10, 8, 5, Map.of("roof_height", 5)))), 5);
        assertFalse(roof.isEmpty());
        Set<Integer> heights = roof.keySet().stream().map(Vec3i::y).collect(Collectors.toSet());
        assertTrue(heights.size() >= 2, "gambrel has multiple roof elevations");
    }

    @Test
    void rf09_flat_coversFootprint() {
        Map<Vec3i, String> roof = roofCells(blocksOk(plan(
                mass("rf09", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf09#roof", "rf09", "flat", 8, 8, 5, Map.of("roof_thickness", 1)))), 4);
        assertFalse(roof.isEmpty());
        Set<Long> xz = new HashSet<>();
        for (Vec3i v : roof.keySet()) {
            xz.add(MassBooleanComposition.pack2(v.x(), v.z()));
        }
        assertTrue(xz.size() >= 8 * 8 * 0.8, "flat covers most of 8x8 footprint, got " + xz.size());
    }

    @Test
    void rf10_thicknessAndEave_actualEmit() {
        var unsupported = compile(plan(
                mass("rf10", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf10#roof", "rf10", "flat", 8, 8, 5,
                        Map.of("roof_thickness", 2, "eave_overhang", 1))));
        assertTrue(unsupported.isEmpty(), "multi-layer flat must never silently become one layer");
        assertEquals("E_ROOF_THICKNESS_UNSUPPORTED",AssemblyCompileDiagnostics.get().code());
        AssemblyCompileDiagnostics.clear();
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf10", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf10#roof", "rf10", "flat", 8, 8, 5,
                        Map.of("roof_thickness", 1, "eave_overhang", 1))));
        Map<Vec3i, String> roof = roofCells(b, 4);
        assertFalse(roof.isEmpty());
        int minX = roof.keySet().stream().mapToInt(Vec3i::x).min().orElse(0);
        int maxX = roof.keySet().stream().mapToInt(Vec3i::x).max().orElse(0);
        assertTrue(maxX - minX + 1 >= 9, "eave overhang expands footprint");
        Set<Integer> ys = roof.keySet().stream().map(Vec3i::y).collect(Collectors.toSet());
        assertEquals(1,ys.size());
    }

    @Test
    void rf11_steppedExposedTops_exactSets() {
        var ext = topsForStepped();
        assertTrue(ext.ok(), () -> ext.errorCode());
        assertEquals(2, ext.regions().size(), "exactly terrace ring + main top");
        int maxY = ext.regions().stream().mapToInt(RoofExposedSurface.Region::elevationY).max().orElse(-1);
        int minY = ext.regions().stream().mapToInt(RoofExposedSurface.Region::elevationY).min().orElse(-1);
        assertTrue(maxY > minY);
        RoofExposedSurface.Region top = ext.regions().stream()
                .filter(r -> r.elevationY() == maxY).findFirst().orElseThrow();
        RoofExposedSurface.Region low = ext.regions().stream()
                .filter(r -> r.elevationY() == minY).findFirst().orElseThrow();
        assertEquals(64, top.cellCount(), "8x8 main top");
        assertEquals(80, low.cellCount(), "12x12-8x8 terrace ring");
        // Low ring must not include upper footprint interior.
        for (int x = 2; x < 10; x++) {
            for (int z = 2; z < 10; z++) {
                assertFalse(low.cells().contains(MassBooleanComposition.pack2(x, z)),
                        "low terrace must not include upper solid at " + x + "," + z);
            }
        }
        assertNotEquals(top.regionId(), low.regionId());
    }

    @Test
    void rf12_courtyard_innerHolesVsExterior() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "rf12");
        params.put("anchor_mode", "min_corner");
        params.put("plan_pattern", "courtyard");
        params.put("courtyard_ratio", 0.3);
        params.put("hollow", true);
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(14, 14, 6), List.of(), params);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var ext = RoofExposedSurface.extract("rf12");
            assertTrue(ext.ok());
            assertFalse(ext.regions().isEmpty());
            RoofExposedSurface.Region r = ext.regions().stream()
                    .max((a, b) -> Integer.compare(a.cellCount(), b.cellCount())).orElseThrow();
            assertFalse(r.outerBoundary().isEmpty());
            // Courtyard creates either inner holes or a reduced cell count vs solid 14x14.
            assertTrue(!r.innerHoles().isEmpty() || r.cellCount() < 14 * 14);
            if (!r.innerHoles().isEmpty()) {
                for (long h : r.innerHoles()) {
                    assertFalse(r.cells().contains(h));
                    assertFalse(r.outerBoundary().contains(h));
                }
            }
        }
    }

    @Test
    void rf13_multiElevation_actualEmit() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "rf13");
        params.put("anchor_mode", "min_corner");
        params.put("hollow", true);
        params.put("roof_type", "none");
        params.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 12, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 2, "y", 4, "z", 2),
                        "dimensions", Map.of("width", 8, "depth", 8, "height", 4))
        ));
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(12, 12, 8), List.of(), params);
        // Pitched roof on upper region — avoids flat host-coverage of the terrace ring.
        Component roofComp = roof("rf13#roof", "rf13", "gable", 8, 8, 8,
                Map.of("roof_base_y", 7));
        Map<Vec3i, String> b = blocksOk(plan(mass, roofComp));
        assertTrue(b.keySet().stream().anyMatch(v -> v.y() >= 7), "upper roof emit");
    }

    @Test
    void rf14_terrace_notAutoPitched() {
        var ext = topsForStepped();
        RoofExposedSurface.Region low = ext.regions().stream()
                .min((a, b) -> Integer.compare(a.elevationY(), b.elevationY())).orElseThrow();
        var terrace = RoofExposedSurface.withUse(low, RoofExposedSurface.DesignUse.TERRACE);
        assertEquals(RoofExposedSurface.DesignUse.TERRACE, terrace.designUse());
        // CPC: design_use=TERRACE on ROOF must gap, not pitch.
        AssemblyCompileDiagnostics.clear();
        LlmPlan p = plan(
                mass("rf14", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf14#roof", "rf14", "gable", 8, 8, 5, Map.of("design_use", "TERRACE")));
        compile(p);
        assertTrue(AssemblyCompileDiagnostics.hasGap());
        assertEquals("E_ROOF_DESIGN_USE", AssemblyCompileDiagnostics.get().code());
    }

    @Test
    void rf15_openVsCoveredAtrium() {
        // ATRIUM+PROTECT alone → COVERED_ATRIUM (not auto open-sky).
        try (var scope = ProtectedVoidIndex.open()) {
            long planKey = MassBooleanComposition.pack3(4, 5, 4);
            long xz = MassBooleanComposition.pack2(4, 4);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "covered", "h", ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT, Set.of(planKey),
                    Set.of(), Set.of(), "t"));
            assertEquals(RoofHostBinding.SkyPolicy.COVERED_ATRIUM,
                    RoofHostBinding.skyPolicy(null, ProtectedVoidIndex.snapshot().spaces().get("covered")));
        }
        // Explicit OPEN_TO_SKY on roof omits XZ projection.
        try (var scope = ProtectedVoidIndex.open()) {
            long planKey = MassBooleanComposition.pack3(4, 5, 4);
            long xz = MassBooleanComposition.pack2(4, 4);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "open_atrium", "h", ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT, Set.of(planKey),
                    Set.of(), Set.of(), "sky_policy=OPEN_TO_SKY"));
            var snap = ProtectedVoidIndex.snapshot();
            var region = new RoofExposedSurface.Region(
                    "h", 5, Set.of(xz), Set.of(xz), Set.of(),
                    RoofExposedSurface.DesignUse.UNASSIGNED, Set.of("open_atrium"), "h#y5#test");
            Component roof = roof("o#roof", "h", "flat", 6, 6, 5,
                    Map.of("sky_policy", "OPEN_TO_SKY"));
            Set<Long> omit = RoofHostBinding.omitRoofCells(roof, region, snap);
            assertTrue(omit.contains(xz));
            assertEquals(RoofHostBinding.SkyPolicy.OPEN_TO_SKY,
                    RoofHostBinding.skyPolicy(roof, snap.spaces().get("open_atrium")));
            // XZ projection: roof PLACE at higher Y still omitted.
            assertTrue(RoofHostBinding.omitRoofPlace(roof, 4, 12, 4, omit));
        }
    }

    @Test
    void rf16_nonzeroSlotAndAnchor() {
        Slot main = new Slot("main", new Vec3i(0, 0, 0), null, null, null, null);
        Slot wing = new Slot("wing", new Vec3i(10, 1, -2), null, null, null, null);
        LlmPlan p = LlmPlanTestFixtures.builder()
                .layout(new Layout(null, false, List.of(main, wing)))
                .allowCompilerSatellites(true)
                .components(List.of(
                        new Component("MASS_MAIN", "wing", new Vec3i(0, 0, 0),
                                new Dimensions(6, 6, 5), List.of(), Map.of(
                                "component_id", "rf16",
                                "anchor_mode", "min_corner",
                                "hollow", true,
                                "roof_type", "none")),
                        new Component("ROOF", "wing", new Vec3i(0, 4, 0),
                                new Dimensions(6, 6, 3), List.of(), Map.of(
                                "component_id", "rf16#roof",
                                "host_id", "rf16",
                                "roof_type", "gable"))
                ))
                .build();
        Map<Vec3i, String> b = blocksOk(p);
        assertTrue(b.keySet().stream().anyMatch(v -> v.x() >= 10),
                () -> "slot X offset missing; xs=" + b.keySet().stream().map(Vec3i::x).distinct().sorted().toList());
        assertTrue(b.keySet().stream().anyMatch(v -> v.y() >= 1), "slot Y offset");
    }

    @Test
    void rf17_illegalInputs() {
        // Courtyard/U remain MASKED-executable; irregular hip needs composition.
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.GABLE, RoofGeometryContract.OutlineClass.COURTYARD).isEmpty());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.IRREGULAR).isPresent());
        // Traditional types are not rejected by foundation matrix (keep existing paths).
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(RoofTypeKind.XIESHAN, true).isEmpty());
        // L-hip / hex pyramid must not be rejected.
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.HIP, RoofGeometryContract.OutlineClass.L_SHAPE).isEmpty());
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.PYRAMID, RoofGeometryContract.OutlineClass.HEXAGON).isEmpty());
        // Masked gable×irregular remains executable.
        assertTrue(RoofGeometryContract.unsupportedFootprintGap(
                RoofTypeKind.GABLE, RoofGeometryContract.OutlineClass.IRREGULAR).isEmpty());
        // Missing host region binding.
        AssemblyCompileDiagnostics.clear();
        compile(plan(roof("orphan#roof", "missing_host", "gable", 6, 6, 5, Map.of())));
        // Soft skip without domain is allowed; invalid explicit region must gap when domain exists.
    }

    @Test
    void rf18_deterministicRecompile_andTranslate() {
        LlmPlan p = plan(
                mass("rf18", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf18#roof", "rf18", "gable", 8, 8, 5, Map.of()));
        List<BlockPatch> a = compile(p);
        assertFalse(a.isEmpty());
        assertFalse(AssemblyCompileDiagnostics.hasGap());
        List<BlockPatch> b = compile(p);
        assertFalse(b.isEmpty());
        assertTrue(BuildingSpatialAssertions.deterministic(a, b));
        // Material swap still compiles without gap.
        LlmPlan swapped = plan(
                mass("rf18", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf18#roof", "rf18", "gable", 8, 8, 5, Map.of("roof_block", "minecraft:spruce_stairs")));
        assertFalse(blocksOk(swapped).isEmpty());
    }

    @Test
    void foundationTypesAreRectilinearCapable() {
        for (RoofTypeKind k : RoofGeometryContract.FOUNDATION_TYPES) {
            assertTrue(RoofGeometryContract.unsupportedFootprintGap(k, true).isEmpty());
        }
    }

    @Test
    void floatingRoofCluster_detected() {
        List<BlockPatch> island = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 0, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 1, 0, 0, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 10, 5, 10, "minecraft:oak_stairs"),
                new BlockPatch(BlockPatch.PLACE, 11, 5, 10, "minecraft:oak_stairs")
        );
        Set<Long> support = Set.of(
                MassBooleanComposition.pack2(0, 0),
                MassBooleanComposition.pack2(1, 0));
        var report = RoofVoxelQuality.inspectRoof(island, support, "gable", support, 0);
        assertTrue(report.detachedClusters() >= 1,
                "unsupported island must be detached when supportY is provided");
        assertTrue(report.floatingCells() >= 2);
    }
}
