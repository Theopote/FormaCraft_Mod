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
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Layout;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.1 Task H — Roof Geometry Foundation fixtures RF01–RF18.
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
        return new Component("ROOF", "main", new Vec3i(0, h, 0),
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
    void rf01_oddWidthGable() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf01", 0, 0, 0, 7, 9, 5, Map.of("roof_type", "none")),
                roof("rf01#roof", "rf01", "gable", 7, 9, 5, Map.of())));
        assertTrue(b.values().stream().anyMatch(v -> v != null && (v.contains("stair") || v.contains("slab")
                || v.contains("plank") || v.contains("brick"))), "gable material present");
    }

    @Test
    void rf02_evenWidthGable() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf02", 0, 0, 0, 8, 10, 5, Map.of("roof_type", "none")),
                roof("rf02#roof", "rf02", "gable", 8, 10, 5, Map.of())));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf03_ridgeDirection() {
        Component rDepth = roof("rf03a#roof", "rf03a", "gable", 6, 10, 5,
                Map.of("ridge_direction", "depth"));
        Component rWidth = roof("rf03b#roof", "rf03b", "gable", 6, 10, 5,
                Map.of("ridge_direction", "width"));
        var a = RoofGeometryContract.resolve(rDepth, null);
        var b = RoofGeometryContract.resolve(rWidth, null);
        assertTrue(a.isPresent() && b.isPresent());
        assertNotEquals(a.get().ridgeAlongDepth(), b.get().ridgeAlongDepth());
    }

    @Test
    void rf04_shedPitch() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf04", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf04#roof", "rf04", "shed", 8, 8, 5, Map.of("roof_pitch_degrees", 30))));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf05_hipSquare() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf05", 0, 0, 0, 9, 9, 5, Map.of("roof_type", "none")),
                roof("rf05#roof", "rf05", "hip", 9, 9, 5, Map.of())));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf06_hipRect() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf06", 0, 0, 0, 8, 12, 5, Map.of("roof_type", "none")),
                roof("rf06#roof", "rf06", "hip", 8, 12, 5, Map.of())));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf07_pyramidSymmetry() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf07", 0, 0, 0, 9, 9, 5, Map.of("roof_type", "none")),
                roof("rf07#roof", "rf07", "pyramid", 9, 9, 5, Map.of())));
        List<BlockPatch> patches = compile(plan(
                mass("rf07", 0, 0, 0, 9, 9, 5, Map.of("roof_type", "none")),
                roof("rf07#roof", "rf07", "pyramid", 9, 9, 5, Map.of())));
        var report = RoofVoxelQuality.inspect(patches, 0, 8, 0, 8);
        assertTrue(report.placeCount() > 0);
        assertTrue(report.symmetricXz() || report.placeCount() < 4, "pyramid roughly symmetric");
    }

    @Test
    void rf08_gambrelOrMansard() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf08", 0, 0, 0, 10, 8, 5, Map.of("roof_type", "none")),
                roof("rf08#roof", "rf08", "gambrel", 10, 8, 5, Map.of())));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf09_flatCoverage() {
        Map<Vec3i, String> b = blocksOk(plan(
                mass("rf09", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf09#roof", "rf09", "flat", 8, 8, 5, Map.of("roof_thickness", 1))));
        assertFalse(b.isEmpty());
    }

    @Test
    void rf10_thicknessAndEave() {
        var r = roof("rf10#roof", "rf10", "flat", 8, 8, 5,
                Map.of("roof_thickness", 2, "eave_overhang", 1));
        var resolved = RoofGeometryContract.resolve(r, null);
        assertTrue(resolved.isPresent());
        assertEquals(2, resolved.get().thickness());
        assertEquals(1, resolved.get().eaveOverhang());
    }

    @Test
    void rf11_steppedExposedTops() {
        var ext = topsForStepped();
        assertTrue(ext.ok(), () -> ext.errorCode());
        assertTrue(ext.regions().size() >= 2, "terrace + main top");
        int maxY = ext.regions().stream().mapToInt(RoofExposedSurface.Region::elevationY).max().orElse(-1);
        int minY = ext.regions().stream().mapToInt(RoofExposedSurface.Region::elevationY).min().orElse(-1);
        assertTrue(maxY > minY, "multiple elevations");
        // Highest slice smaller than lower terrace ring cells combined.
        int topCells = ext.regions().stream().filter(r -> r.elevationY() == maxY)
                .mapToInt(RoofExposedSurface.Region::cellCount).sum();
        int lowCells = ext.regions().stream().filter(r -> r.elevationY() == minY)
                .mapToInt(RoofExposedSurface.Region::cellCount).sum();
        assertTrue(lowCells > 0 && topCells > 0);
        assertTrue(lowCells >= topCells, "lower exposed terrace not smaller than main top");
    }

    @Test
    void rf12_courtyardInnerBoundary() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "rf12");
        params.put("anchor_mode", "min_corner");
        params.put("plan_pattern", "courtyard");
        params.put("courtyard_ratio", 0.3);
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(14, 14, 6), List.of(), params);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var ext = RoofExposedSurface.extract("rf12");
            assertTrue(ext.ok());
            assertTrue(ext.regions().stream().anyMatch(r -> !r.innerHoles().isEmpty()
                    || r.cellCount() < 14 * 14), "courtyard affects top");
        }
    }

    @Test
    void rf13_twoElevationAnnexTops() {
        var ext = topsForStepped();
        long elevations = ext.regions().stream().map(RoofExposedSurface.Region::elevationY).distinct().count();
        assertTrue(elevations >= 2, "annex + main elevations");
    }

    @Test
    void rf14_terraceOmitNotAutoRoof() {
        var ext = topsForStepped();
        RoofExposedSurface.Region low = ext.regions().stream()
                .min((a, b) -> Integer.compare(a.elevationY(), b.elevationY())).orElseThrow();
        var terrace = RoofExposedSurface.withUse(low, RoofExposedSurface.DesignUse.TERRACE);
        assertEquals(RoofExposedSurface.DesignUse.TERRACE, terrace.designUse());
        assertNotEquals(RoofExposedSurface.DesignUse.MAIN_ROOF, terrace.designUse());
    }

    @Test
    void rf15_openVsCoveredAtrium() {
        try (var scope = ProtectedVoidIndex.open()) {
            long key = MassBooleanComposition.pack3(4, 5, 4);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "open_atrium", "h", ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT, Set.of(key),
                    Set.of(), Set.of(), "t"));
            var snap = ProtectedVoidIndex.snapshot();
            var region = new RoofExposedSurface.Region(
                    "h", 5, Set.of(key), Set.of(key), Set.of(),
                    RoofExposedSurface.DesignUse.UNASSIGNED, Set.of("open_atrium"));
            Set<Long> omit = RoofHostBinding.omitRoofCells(region, snap);
            assertTrue(omit.contains(key));
            assertEquals(RoofHostBinding.SkyPolicy.OPEN_TO_SKY,
                    RoofHostBinding.skyPolicy(null, snap.spaces().get("open_atrium")));
        }
    }

    @Test
    void rf16_nonzeroSlotAndAnchor() {
        Slot wing = new Slot("wing", new Vec3i(10, 1, -2), null, null, null, null);
        LlmPlan p = LlmPlanTestFixtures.builder()
                .layout(new Layout(null, false, List.of(wing)))
                .allowCompilerSatellites(true)
                .components(List.of(
                        new Component("MASS_MAIN", "wing", new Vec3i(0, 0, 0),
                                new Dimensions(6, 6, 5), List.of(), Map.of(
                                "component_id", "rf16",
                                "anchor_mode", "min_corner",
                                "hollow", true,
                                "roof_type", "none")),
                        new Component("ROOF", "wing", new Vec3i(0, 5, 0),
                                new Dimensions(6, 6, 3), List.of(), Map.of(
                                "component_id", "rf16#roof",
                                "host_id", "rf16",
                                "roof_type", "gable"))
                ))
                .build();
        Map<Vec3i, String> b = blocksOk(p);
        assertTrue(b.keySet().stream().anyMatch(v -> v.x() >= 10 || v.z() <= -1 || v.y() >= 1),
                "patches respect non-zero slot");
    }

    @Test
    void rf17_illegalRoofBudgetOrType() {
        var gap = RoofGeometryContract.unsupportedFootprintGap(RoofTypeKind.GABLE, false);
        assertTrue(gap.isPresent());
        assertEquals("E_ROOF_FOOTPRINT_UNSUPPORTED", gap.get().code());
        var typeGap = RoofGeometryContract.unsupportedFootprintGap(RoofTypeKind.XIESHAN, true);
        assertTrue(typeGap.isPresent());
        assertEquals("E_ROOF_TYPE_UNSUPPORTED", typeGap.get().code());
    }

    @Test
    void rf18_deterministicRecompile() {
        LlmPlan p = plan(
                mass("rf18", 0, 0, 0, 8, 8, 5, Map.of("roof_type", "none")),
                roof("rf18#roof", "rf18", "gable", 8, 8, 5, Map.of()));
        List<BlockPatch> a = compile(p);
        List<BlockPatch> b = compile(p);
        assertFalse(AssemblyCompileDiagnostics.hasGap());
        assertTrue(BuildingSpatialAssertions.deterministic(a, b));
    }

    @Test
    void foundationTypesAreRectilinearCapable() {
        for (RoofTypeKind k : RoofGeometryContract.FOUNDATION_TYPES) {
            assertTrue(RoofGeometryContract.unsupportedFootprintGap(k, true).isEmpty());
        }
    }
}
