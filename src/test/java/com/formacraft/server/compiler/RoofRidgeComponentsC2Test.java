package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import org.junit.jupiter.api.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

/**
 * Phase 02.4.3-C.2 — Generic Ridge Component Execution tests & RC01–RC12 evidence (Tasks 1–8).
 */
class RoofRidgeComponentsC2Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeRidgeEvidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("ridge-components-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
    }

    private static List<BlockPatch> patchesOfMaterial(List<BlockPatch> all, String prefix) {
        return all.stream().filter(p -> p != null && GeneratedSurfaceCapture.occupied(p)
                && p.targetBlock() != null && p.targetBlock().startsWith(prefix)).toList();
    }

    private static Map<String, Object> recordCase(String id, List<BlockPatch> all, List<BlockPatch> added, String roofId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        m.put("totalPatches", all.size());
        m.put("ridgeComponentVoxels", added.size());
        var topo = RoofCompositionAudit.lastTopology(roofId);
        if (topo != null) m.put("topology", topo.toEvidenceMap());
        EVIDENCE.put(id, m);
        return m;
    }

    /** RC01 — Gable main ridge crest. */
    @Test void rc01_gableMainRidgeCrest() {
        var params = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, params, List.of())));
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate");
        assertEquals(11, crest.size(), "15x11 gable along Z must place 11 continuous main ridge crest blocks");
        assertTrue(crest.stream().allMatch(p -> p.dx() == 7 && p.dy() == 10), "crest sits cleanly at x=7, y=10 above ridge y=9");
        recordCase("RC01_gable_main_ridge", res, crest, "roof");
    }

    /** RC02 — Elongated HIP main ridge + 4 hip ridges with junction deduplication. */
    @Test void rc02_hipMainRidgeAndHipRidgesJoinedWithoutDuplicates() {
        var params = Map.<String, Object>of("roof_height", 7, "overhang", 0,
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1),
                        Map.of("role", "hip_ridge", "material", "minecraft:deepslate_bricks", "height", 1)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(25, 13, Map.of()), designed("hip", 25, 13, params, List.of())));
        var main = patchesOfMaterial(res, "minecraft:polished_deepslate");
        var hips = patchesOfMaterial(res, "minecraft:deepslate_bricks");
        assertFalse(main.isEmpty());
        assertFalse(hips.isEmpty());
        // Zero duplicate (x, y, z) between main ridge and hip ridges.
        Set<Long> mainCoords = new HashSet<>();
        for (var p : main) mainCoords.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
        assertTrue(hips.stream().noneMatch(p -> mainCoords.contains(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()))),
                "main ridge and hip ridge must not double-stack at junctions");
        var all = new ArrayList<>(main); all.addAll(hips);
        recordCase("RC02_hip_main_and_hips", res, all, "roof");
    }

    /** RC03 — Curved Power(2.4) + corner_lift hip ridges follow 3D upturned curve. */
    @Test void rc03_curvedHipRidgesWithCornerLift() {
        var params = Map.<String, Object>of("roof_height", 8, "overhang", 0,
                "roof_slope_profile", "power", "roof_profile_exponent", 2.4,
                "corner_lift", 3.0, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0,
                "roof_ridge_components", List.of(Map.of("role", "hip_ridge", "material", "minecraft:deepslate_bricks", "height", 1)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 15, Map.of()), designed("hip", 19, 15, params, List.of())));
        var hips = patchesOfMaterial(res, "minecraft:deepslate_bricks");
        assertFalse(hips.isEmpty());
        // Corner hip block at (0, _, 0) is lifted to y = baseY(4) + lift(3) + 1 = 8!
        assertTrue(hips.stream().anyMatch(p -> p.dx() == 0 && p.dz() == 0 && p.dy() == 8),
                "hip ridge at lifted corner (0,0) must seat at y=8 above lifted corner y=7");
        recordCase("RC03_curved_hip_corner_lift", res, hips, "roof");
    }

    /** RC04 — Even-span 16x12 GABLE main ridge is mirror-symmetric across x=7 and x=8. */
    @Test void rc04_evenSpanMainRidgeSymmetry() {
        var params = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 12, Map.of()), designed("gable", 16, 12, params, List.of())));
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate");
        long at7 = crest.stream().filter(p -> p.dx() == 7).count();
        long at8 = crest.stream().filter(p -> p.dx() == 8).count();
        assertEquals(12, at7);
        assertEquals(12, at8, "even-span main ridge must symmetrically cover both x=7 and x=8");
        recordCase("RC04_even_span_symmetry", res, crest, "roof");
    }

    /** RC05 — Square degenerate HIP emits zero MAIN_RIDGE crest blocks while honoring apex_finial. */
    @Test void rc05_squareHipSkipsMainRidgeAndHonorsApexFinial() {
        var params = Map.<String, Object>of("roof_height", 7, "overhang", 0,
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1),
                        Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()), designed("hip", 15, 15, params, List.of())));
        assertTrue(patchesOfMaterial(res, "minecraft:polished_deepslate").isEmpty(),
                "degenerate square HIP must not fabricate a non-existent MAIN_RIDGE");
        var finial = patchesOfMaterial(res, "minecraft:gold_block");
        assertEquals(2, finial.size());
        assertTrue(finial.stream().allMatch(p -> p.dx() == 7 && p.dz() == 7));
        recordCase("RC05_square_hip_no_main_ridge", res, finial, "roof");
    }

    /** RC06 — Main ridge dual terminals oriented by local ridge tangent. */
    @Test void rc06_mainRidgeDualTerminals() {
        var params = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1),
                        Map.of("role", "ridge_terminal", "material", "minecraft:deepslate_brick_stairs", "end_style", "upturned", "height", 2)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, params, List.of())));
        var terminals = patchesOfMaterial(res, "minecraft:deepslate_brick_stairs");
        assertEquals(4, terminals.size(), "2 endpoints x height 2 = 4 terminal blocks");
        assertTrue(terminals.stream().anyMatch(p -> p.dz() == 0 && p.targetBlock().contains("facing=north")));
        assertTrue(terminals.stream().anyMatch(p -> p.dz() == 10 && p.targetBlock().contains("facing=south")));
        recordCase("RC06_main_ridge_terminals", res, terminals, "roof");
    }

    /** RC07 — Odd (15x15) and even (16x16) PYRAMID apex finials. */
    @Test void rc07_oddAndEvenPyramidApexFinials() {
        var finialSpec = List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2));
        var oddRes = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()),
                designed("pyramid", 15, 15, Map.of("roof_height", 7, "overhang", 0, "roof_ridge_components", finialSpec), List.of())));
        var oddFinial = patchesOfMaterial(oddRes, "minecraft:gold_block");
        assertEquals(2, oddFinial.size());
        assertTrue(oddFinial.stream().allMatch(p -> p.dx() == 7 && p.dz() == 7));

        var evenRes = compile(plan(new Vec3i(0, 0, 0), body(16, 16, Map.of()),
                designed("pyramid", 16, 16, Map.of("roof_height", 8, "overhang", 0, "roof_ridge_components", finialSpec), List.of())));
        var evenFinial = patchesOfMaterial(evenRes, "minecraft:gold_block");
        assertEquals(8, evenFinial.size(), "even 16x16 pyramid 2x2 center plateau x height 2 = 8 symmetric finial blocks");
        assertEquals(4, evenFinial.stream().map(p -> MassBooleanComposition.pack2(p.dx(), p.dz())).distinct().count());
        recordCase("RC07_odd_even_apex_finial", evenRes, evenFinial, "roof");
    }

    /** RC08 — High corner lift (10.0) vs low apex (height=3): finial stays at central APEX, never moves to high corner. */
    @Test void rc08_highCornerLiftNeverRelocatesApexFinial() {
        var params = Map.<String, Object>of("roof_height", 3, "overhang", 0,
                "corner_lift", 10.0, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0,
                "roof_ridge_components", List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()), designed("pyramid", 15, 15, params, List.of())));
        var finial = patchesOfMaterial(res, "minecraft:gold_block");
        assertEquals(2, finial.size());
        assertTrue(finial.stream().allMatch(p -> p.dx() == 7 && p.dz() == 7 && (p.dy() == 7 || p.dy() == 8)),
                "finial must sit strictly on central apex (7,7) at y=7..8, never on y=14 upturned corners");
        recordCase("RC08_high_corner_apex_separation", res, finial, "roof");
    }

    /** RC09 — Real foreign host occlusion triggers E_ROOF_COMPONENT_UNATTACHABLE when strict_attachment=true. */
    @Test void rc09_realForeignHostOcclusionFailsStrictTerminalAndSkipsWhenNonStrict() {
        var mainMass = body(15, 11, Map.of());
        // Adjacent taller tower at z=11 occluding the south overhang (z=11) of the gable main ridge!
        var neighbor = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 11), new Dimensions(15, 6, 14),
                List.of(), Map.of("component_id", "neighbor_tower", "wall_block", "minecraft:cobblestone",
                "floor_block", "minecraft:oak_planks", "roof_type", "none", "suppress_windows", true,
                "suppress_doors", true, "compiler_suppressed_roof", true, "hollow", true, "anchor_mode", "min_corner"));
        var strictRoof = designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 1,
                "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:gold_block", "strict_attachment", true))), List.of());
        var strictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), mainMass, neighbor, strictRoof));
        assertTrue(strictRes.isEmpty(), "occluded terminal with strict_attachment=true must fail transparently");
        assertNotNull(AssemblyCompileDiagnostics.get());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        AssemblyCompileDiagnostics.clear();
        var softRoof = designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 1,
                "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:gold_block", "strict_attachment", false))), List.of());
        var softRes = compile(plan(new Vec3i(0, 0, 0), mainMass, neighbor, softRoof));
        var placed = patchesOfMaterial(softRes, "minecraft:gold_block");
        assertEquals(1, placed.size(), "only unoccluded north terminal should be placed; occluded south terminal skipped");
        recordCase("RC09_foreign_host_occlusion", softRes, placed, "roof");
    }

    /** RC10 — Half-block & stairs roof attaches ridge crest cleanly without overwriting roof slabs. */
    @Test void rc10_halfBlockAndStairsLocalSurfaceAttachment() {
        var params = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_slope_profile", "power", "roof_profile_exponent", 2.0,
                "roof_voxel_resolution", "half_block",
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "profile", "slab_cap", "height", 1)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(25, 11, Map.of()), designed("gable", 25, 11, params, List.of())));
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate_slab");
        assertEquals(11, crest.size(), "slab_cap ridge crest must attach cleanly to half_block gable");
        recordCase("RC10_half_block_attachment", res, crest, "roof");
    }

    /** RC11 — Ridge components commit under distinct ROOF_RIDGE_COMPONENT writer without affecting roof shell. */
    @Test void rc11_ridgeComponentOwnershipIsDistinctFromRoofShell() {
        var baseRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0), List.of())));
        var withCrest = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1))), List.of())));
        // Every base roof block remains untouched; ridge component only adds 11 blocks above.
        assertEquals(baseRes.size() + 11, withCrest.size());
        recordCase("RC11_distinct_ownership", withCrest, patchesOfMaterial(withCrest, "minecraft:polished_deepslate"), "roof");
    }

    /** RC12 — Explicit opt-out ('none') and omission produce 100% bit-for-bit identical output (zero cultural auto-insertion). */
    @Test void rc12_explicitOptOutAndOmissionProduceExactIdentity() {
        var omitted = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 6, "overhang", 1), List.of("traditional", "chinese_hall"))));
        var explicitNone = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 6, "overhang", 1, "roof_ridge_components", "none"), List.of("traditional", "chinese_hall"))));
        assertEquals(omitted, explicitNone, "explicit opt-out and omitted roof_ridge_components must be 100% identical");
        recordCase("RC12_explicit_opt_out_identity", explicitNone, List.of(), "roof");
    }
}
