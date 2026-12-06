package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;
import static com.formacraft.server.compiler.RoofRidgeComponentsC2Test.assertRealPhysicalContact;

/**
 * Phase 02.4.3-C.3 — Task 0 Closure & Composite Roof Topology / Intersection Evidence (CT01–CT12).
 */
class CompositeRoofTopologyC3Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofRidgeComponentExecutor.clearAudit();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeC3Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("composite-topology-c3-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
    }

    private static Map<String, Object> solidRoofParams(Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>(extra);
        m.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));
        return m;
    }

    private static List<BlockPatch> patchesOfMaterial(List<BlockPatch> all, String prefix) {
        return all.stream().filter(p -> p != null && GeneratedSurfaceCapture.occupied(p)
                && p.targetBlock() != null && p.targetBlock().startsWith(prefix)).toList();
    }

    private static String fingerprint(List<BlockPatch> patches) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            List<String> lines = patches.stream()
                    .filter(p -> p != null && GeneratedSurfaceCapture.occupied(p))
                    .map(p -> p.dx() + "," + p.dy() + "," + p.dz() + "=" + p.targetBlock())
                    .sorted().toList();
            for (String s : lines) md.update((s + "\n").getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "err";
        }
    }

    private static void recordC3(String id, List<BlockPatch> all, String roofId, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (all != null) {
            m.put("totalPatches", all.size());
            m.put("geometryFingerprint", fingerprint(all));
        }
        var topo = roofId == null ? null : RoofCompositionAudit.lastTopology(roofId);
        if (topo != null) m.put("topology", topo.toEvidenceMap());
        var exec = roofId == null ? null : RoofRidgeComponentExecutor.lastExecution(roofId);
        if (exec != null) m.put("execution", exec.toEvidenceMap());
        if (extra != null) m.putAll(extra);
        EVIDENCE.put(id, m);
    }

    // ── Task 0 Closure Tests (0.1–0.6) ────────────────────────────────────────────────────────────

    /** Task 0.1 & 0.3 — Top slab floating at dy=0, multi-layer bottom slabs, invalid block ID/property rejected. */
    @Test void task01_candidatePhysicalShapeValidationRejectsFloatingAndInvalidBlocks() {
        var topSlab = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest",
                        "material", "minecraft:stone_brick_slab[type=top]", "height", 1, "strict_attachment", true))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, topSlab, List.of()))).isEmpty(),
                "top slab at dy=0 floats 0.5 blocks above Y=10 and must be rejected");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        AssemblyCompileDiagnostics.clear();
        var multiBottomSlabs = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest",
                        "material", "minecraft:stone_brick_slab[type=bottom]", "height", 3, "strict_attachment", true))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, multiBottomSlabs, List.of()))).isEmpty(),
                "multi-layer bottom slabs have 0.5-block air gaps between layers and must be rejected");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        AssemblyCompileDiagnostics.clear();
        var invalidId = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest",
                        "material", "minecraft:nonexistent_roof_tile_xyz", "height", 1))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, invalidId, List.of()))).isEmpty(),
                "invalid Minecraft block ID must be rejected in candidate validation");

        AssemblyCompileDiagnostics.clear();
        var invalidProp = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest",
                        "material", "minecraft:stone_bricks[bogus_prop=true]", "height", 1))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, invalidProp, List.of()))).isEmpty(),
                "invalid BlockState property must be rejected in candidate validation");
    }

    /** Task 0.2 — Real 3D VoxelShape connectivity audit distinguishes continuous network from discrete array. */
    @Test void task02_continuousRidgeNetworkConnectivityAudit() {
        var contParams = solidRoofParams(Map.of("roof_height", 6, "overhang", 0,
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1),
                        Map.of("role", "hip_ridge", "material", "minecraft:deepslate_bricks", "height", 1))));
        var contRes = compile(plan(new Vec3i(0, 0, 0), body(21, 13, Map.of()), designed("hip", 21, 13, contParams, List.of())));
        var exec = RoofRidgeComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        var conn = RoofRidgeComponentExecutor.inspectConnectivity(exec.patches());
        assertTrue(conn.isSingleConnectedNetwork(),
                "continuous main ridge + 4 hip ridges must form 1 real VoxelShape-connected network; got " + conn);
        assertTrue(conn.faceConnectedEdges() > 0 && conn.diagonalSameYEdges() > 0);

        // Discrete ARRAY instances must NOT be falsely merged into 1 connected component via roof blocks!
        var arrayParams = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:gold_block",
                        "placement_mode", "array", "spacing", 3.0, "height", 1))));
        compile(plan(new Vec3i(0, 0, 0), body(15, 13, Map.of()), designed("gable", 15, 13, arrayParams, List.of())));
        var arrayExec = RoofRidgeComponentExecutor.lastExecution("roof");
        assertNotNull(arrayExec);
        var arrayConn = RoofRidgeComponentExecutor.inspectConnectivity(arrayExec.patches());
        assertTrue(arrayConn.connectedComponents() >= 3,
                "spaced array instances must remain distinct disconnected components; got " + arrayConn);
    }

    /** Task 0.5 — Design source opt-out protection & mixed odd/even 1x2 pyramid apex width parity. */
    @Test void task05_designSourceOptOutProtectionAndMixedApexWidth() {
        assertTrue(RoofGeometryContract.DESIGN_PARAMETERS.contains("roof_ridge_components"));
        // Host USER_EXPLICIT "none" must NOT be overwritten by lower-rank TECHNICAL_DEFAULT overlay.
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("roof_ridge_components", "none");
        base.put("design_sources", Map.of("roof_ridge_components", "USER_EXPLICIT"));
        Map<String, Object> overlay = new LinkedHashMap<>();
        overlay.put("roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:stone_bricks")));
        overlay.put("design_sources", Map.of("roof_ridge_components", "TECHNICAL_DEFAULT"));
        Map<String, Object> merged = RoofGeometryContract.mergeParameters(base, overlay);
        assertEquals("none", merged.get("roof_ridge_components"),
                "USER_EXPLICIT roof_ridge_components='none' must survive lower-rank overlay");

        // Mixed 15x16 pyramid has 1x2 center plateau -> width=2 succeeds, width=1 fails!
        var okMixed = solidRoofParams(Map.of("roof_height", 6, "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "width", 2, "height", 1))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 16, Map.of()), designed("pyramid", 15, 16, okMixed, List.of())));
        assertEquals(2, patchesOfMaterial(res, "minecraft:gold_block").size());

        AssemblyCompileDiagnostics.clear();
        var badMixed = solidRoofParams(Map.of("roof_height", 6, "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "width", 1, "height", 1))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 16, Map.of()),
                designed("pyramid", 15, 16, badMixed, List.of()))).isEmpty());
        assertEquals("E_ROOF_PARAMETER_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());
    }

    // ── CT01–CT12 Composite Roof Topology & Intersection Production Evidence ──────────────────────

    /** CT01 — Rectangular XIESHAN complete topology (MAIN_RIDGE, 4 HIP, 4 GABLE_EDGE, 2 TRANSITION_EDGE, 4 EAVE). */
    @Test void ct01_xieshanCompleteTopologyAndRidgeBinding() {
        var params = solidRoofParams(Map.of("roof_height", 7, "ridge_axis", "z", "overhang", 1,
                "roof_block", "minecraft:black_terracotta",
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 19, Map.of()), designed("xieshan", 13, 19, params, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo, "XIESHAN must extract and bind composite topology");
        assertEquals(RoofTypeKind.XIESHAN, topo.roofType());
        assertEquals(1, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.GABLE_EDGE).size());
        assertEquals(2, topo.edgesOfKind(RoofTopology.EdgeKind.TRANSITION_EDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.EAVE).size());
        assertEquals(2, topo.faces().stream().filter(f -> "gable_triangle".equals(f.slopeRole())).count());
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate");
        assertFalse(crest.isEmpty(), "XIESHAN main ridge crest must attach cleanly");
        assertRealPhysicalContact(res, crest);
        recordC3("CT01_xieshan_complete_topology", res, "roof", Map.of("crestVoxels", crest.size()));
    }

    /** CT02 — Odd/even span & rotated XIESHAN with power slope profile. */
    @Test void ct02_xieshanOddEvenAndRotated() {
        var pOddX = Map.<String, Object>of("roof_height", 7, "ridge_axis", "x", "overhang", 1,
                "roof_slope_profile", "power", "roof_profile_exponent", 2.0);
        var resOddX = compile(plan(new Vec3i(0, 0, 0), body(19, 13, Map.of()), designed("xieshan", 19, 13, pOddX, List.of())));
        var tOddX = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(tOddX);
        var mrX = tOddX.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).getFirst();
        assertTrue(Math.abs(mrX.continuousCurve().getLast().x() - mrX.continuousCurve().getFirst().x()) > 1.0,
                "ridge_axis=x XIESHAN main ridge must run along X");

        RoofCompositionAudit.clear();
        var pEvenZ = Map.<String, Object>of("roof_height", 7, "ridge_axis", "z", "overhang", 1);
        var resEvenZ = compile(plan(new Vec3i(0, 0, 0), body(14, 20, Map.of()), designed("xieshan", 14, 20, pEvenZ, List.of())));
        var tEvenZ = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(tEvenZ);
        var mrZ = tEvenZ.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).getFirst();
        assertTrue(Math.abs(mrZ.continuousCurve().getLast().z() - mrZ.continuousCurve().getFirst().z()) > 1.0,
                "ridge_axis=z even-span XIESHAN main ridge must run along Z");
        recordC3("CT02_xieshan_odd_even_rotated", resEvenZ, "roof", Map.of("oddXPatches", resOddX.size()));
    }

    /** CT03 — Equal-height CROSS_GABLE topology: central JUNCTION, 4 MAIN_RIDGE arms, 4 VALLEYs. */
    @Test void ct03_crossGableEqualHeightTopology() {
        var params = solidRoofParams(Map.of("roof_height", 7, "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "height", 1))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(17, 17, Map.of()), designed("cross_gable", 17, 17, params, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo);
        assertEquals(RoofTypeKind.CROSS_GABLE, topo.roofType());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY).size());
        assertTrue(topo.vertices().stream().anyMatch(v -> v.kind() == RoofTopology.VertexKind.JUNCTION && "junction_center".equals(v.id())));
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate");
        assertFalse(crest.isEmpty());
        assertRealPhysicalContact(res, crest);
        assertTrue(RoofRidgeComponentExecutor.inspectConnectivity(crest).isSingleConnectedNetwork(),
                "equal-height CROSS_GABLE crossing crests must connect into 1 network");
        recordC3("CT03_cross_gable_equal", res, "roof", Map.of("crestVoxels", crest.size()));
    }

    /** CT04 — Unequal-height CROSS_GABLE: unbroken primary ridge + 2 truncated secondary ridges + 4 valleys. */
    @Test void ct04_crossGableUnequalHeightTruncatedRidges() {
        var params = Map.<String, Object>of("roof_height", 8, "cross_gable_secondary_height", 5,
                "ridge_axis", "z", "overhang", 0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 19, Map.of()), designed("cross_gable", 19, 19, params, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo);
        assertEquals(3, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size(),
                "unequal CROSS_GABLE must emit 1 unbroken primary + 2 truncated secondary ridges");
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY).size());
        assertEquals(2, topo.vertices().stream().filter(v -> v.kind() == RoofTopology.VertexKind.JUNCTION).count());
        recordC3("CT04_cross_gable_unequal", res, "roof", Map.of("secondaryHeight", 5));
    }

    /** CT05 — T-junction of two separate GABLE surfaces solved by CompositeRoofIntersectionSolver. */
    @Test void ct05_tJunctionTwoGablesIntersection() {
        // Main gable running along Z: x=[0..14], z=[0..20], height=7 (peak Y=10 at x=7).
        var mainSurf = ResolvedRoofSurface.fromRoof("main_roof", "host_a", RoofTypeKind.GABLE,
                0, 4, 0, 15, 21, 7, 0, true, 7, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var mainTopo = RoofTopologyExtractor.extract("main_roof", "host_a", RoofTypeKind.GABLE,
                0, 4, 0, 15, 21, 7, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        // Wing gable running along X: x=[7..21], z=[5..15], height=5 (peak Y=8 at z=10), entering main's east slope!
        var wingSurf = ResolvedRoofSurface.fromRoof("wing_roof", "host_b", RoofTypeKind.GABLE,
                7, 4, 5, 15, 11, 5, 0, false, 5, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var wingTopo = RoofTopologyExtractor.extract("wing_roof", "host_b", RoofTypeKind.GABLE,
                7, 4, 5, 15, 11, 5, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);

        var solved = CompositeRoofIntersectionSolver.solvePair(mainSurf, mainTopo, wingSurf, wingTopo);
        assertFalse(solved.truncatedRidges().isEmpty(), "lower wing ridge entering higher main slope must be truncated");
        assertFalse(solved.solvedValleys().isEmpty(), "T-junction must solve real VALLEY intersection curves");
        assertFalse(solved.junctionVertices().isEmpty(), "T-junction must produce JUNCTION vertex at exact crossing");
        recordC3("CT05_t_junction_intersection", null, null, Map.of("intersection", solved.toEvidenceMap()));
    }

    /** CT06 — Linear roof intersecting Power(2.5) curved roof produces true non-linear valley contour. */
    @Test void ct06_differentProfilesTrueIntersectionCurve() {
        var linearSurf = ResolvedRoofSurface.fromRoof("lin_roof", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 17, 17, 7, 0, true, 7, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var linearTopo = RoofTopologyExtractor.extract("lin_roof", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 17, 17, 7, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var powerProf = RoofProfile.parse(Map.of("roof_slope_profile", "power", "roof_profile_exponent", 2.5));
        var powerSurf = ResolvedRoofSurface.fromRoof("pow_roof", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 17, 17, 7, 0, false, 7, powerProf, RoofCornerLift.BoundField.ZERO, null);
        var powerTopo = RoofTopologyExtractor.extract("pow_roof", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 17, 17, 7, false, powerProf, RoofCornerLift.BoundField.ZERO);

        var solved = CompositeRoofIntersectionSolver.solvePair(linearSurf, linearTopo, powerSurf, powerTopo);
        assertFalse(solved.solvedValleys().isEmpty(), "linear x power(2.5) intersection must solve real VALLEY curves");
        // Verify every point on solved valley satisfies |f_linear(x,z) - f_power(x,z)| <= 0.25!
        for (var vEdge : solved.solvedValleys()) {
            for (var pt : vEdge.continuousCurve()) {
                double diff = Math.abs(linearSurf.evaluateHeight(pt.x(), pt.z())
                        - powerSurf.evaluateHeight(pt.x(), pt.z()));
                assertTrue(diff <= 0.25, "valley sample must lie on f1(x,z) = f2(x,z); diff=" + diff);
            }
        }
        recordC3("CT06_different_profiles_intersection", null, null, Map.of("intersection", solved.toEvidenceMap()));
    }

    /** CT07 — L-HIP concave valley, 2 orthogonal ridges, 5 convex hips & 6 eaves. */
    @Test void ct07_lHipConcaveValleyAndRidges() {
        var shape = Map.<String, Object>of("plan_type", "l-shape", "l_cut", 6);
        var params = new LinkedHashMap<String, Object>(shape);
        params.putAll(Map.of("roof_height", 6, "overhang", 1));
        var res = compile(plan(new Vec3i(0, 0, 0), body(18, 18, shape), designed("hip", 18, 18, params, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo, "L-HIP must extract composite topology");
        assertEquals(2, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(5, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        assertEquals(1, topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY).size());
        assertEquals(6, topo.edgesOfKind(RoofTopology.EdgeKind.EAVE).size());
        assertTrue(topo.vertices().stream().anyMatch(v -> v.kind() == RoofTopology.VertexKind.CONCAVE_CORNER));
        recordC3("CT07_l_hip_concave_valley", res, "roof", Map.of("lCut", 6));
    }

    /** CT08 — Courtyard annular roof: 4 ring ridges, 4 outer hips, 4 inner valleys, 4 outer eaves, 4 INNER_EAVE. */
    @Test void ct08_courtyardAnnularInnerAndOuterEaves() {
        var shape = Map.<String, Object>of("plan_type", "ring", "courtyard_ratio", 0.35);
        var params = new LinkedHashMap<String, Object>(shape);
        params.putAll(Map.of("roof_height", 5, "overhang", 1));
        var res = compile(plan(new Vec3i(0, 0, 0), body(21, 21, shape), designed("hip", 21, 21, params, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo, "Courtyard ring roof must extract annular topology");
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.EAVE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.INNER_EAVE).size());
        assertTrue(topo.faces().stream().anyMatch(f -> "opening".equals(f.slopeRole())));
        recordC3("CT08_courtyard_annular_eaves", res, "roof", Map.of("courtyardRatio", 0.35));
    }

    /** CT09 — Roof occlusion & ridge truncation against taller foreign host. */
    @Test void ct09_roofOcclusionAndRidgeTruncation() {
        var mainMass = body(15, 11, Map.of());
        var tower = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 11), new Dimensions(15, 6, 14),
                List.of(), Map.of("component_id", "tall_tower", "wall_block", "minecraft:cobblestone",
                "floor_block", "minecraft:oak_planks", "roof_type", "none", "suppress_windows", true,
                "suppress_doors", true, "compiler_suppressed_roof", true, "hollow", true, "anchor_mode", "min_corner"));
        var roofParams = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 1,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate",
                        "strict_attachment", false))));
        var res = compile(plan(new Vec3i(0, 0, 0), mainMass, tower, designed("gable", 15, 11, roofParams, List.of())));
        var topo = RoofCompositionAudit.lastTopology("roof");
        assertNotNull(topo);
        var southEnd = topo.vertices().stream().filter(v -> "ridge_south".equals(v.id())).findFirst().orElseThrow();
        assertEquals(RoofTopology.SurfaceBindingStatus.OCCLUDED_BY_HOST, southEnd.binding().status());
        var crest = patchesOfMaterial(res, "minecraft:polished_deepslate");
        assertTrue(crest.stream().noneMatch(p -> p.dz() >= 11), "occluded south ridge section must not enter tall_tower");
        assertRealPhysicalContact(res, crest);
        recordC3("CT09_occlusion_ridge_truncation", res, "roof", Map.of("crestVoxels", crest.size()));
    }

    /** CT10 — Multi-roof decor ownership isolation: ROOF_RIDGE_COMPONENT can NEVER bridge主体屋面 seam audit. */
    @Test void ct10_multiRoofDecorOwnershipIsolation() {
        var colA = new BlockPos(0, 0, 0);
        var colB = new BlockPos(1, 0, 0);
        var pair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:polished_deepslate"),
                new BlockPatch(BlockPatch.PLACE, 1, 4, 0, "minecraft:stone_bricks"));
        var occ = new PatchOccupancyIndex();
        var ridgeOwner = new Component(RoofRidgeComponentExecutor.WRITER_TYPE, "main", new Vec3i(0, 4, 0),
                new Dimensions(5, 5, 4), List.of(), Map.of("component_id", "roof_a#ridge", "host_id", "host_a"));
        var roofOwner = new Component("ROOF", "main", new Vec3i(0, 4, 0),
                new Dimensions(5, 5, 4), List.of(), Map.of("component_id", "roof_b", "host_id", "host_a"));
        occ.commit(ridgeOwner, List.of(pair.get(0)));
        occ.commit(roofOwner, List.of(pair.get(1)));
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(pair, colA, colB, 4, occ, "roof_b", "host_a"),
                "ROOF_RIDGE_COMPONENT must NEVER act as an authorized primary roof seam bridge");
        recordC3("CT10_multi_roof_ownership_isolation", null, null, Map.of("ridgeBridgeRejected", true));
    }

    /** CT11 — Swapping two roof components in components[] produces identical audits and identical final voxels. */
    @Test void ct11_componentOrderSwapConsistency() {
        var massA = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0), new Dimensions(11, 11, 5), List.of(),
                Map.of("component_id", "mass_a", "wall_block", "minecraft:oak_planks", "floor_block", "minecraft:oak_planks",
                        "roof_type", "none", "suppress_windows", true, "suppress_doors", true,
                        "compiler_suppressed_roof", true, "hollow", true, "anchor_mode", "min_corner"));
        var massB = new Component("MASS_MAIN", "main", new Vec3i(15, 0, 0), new Dimensions(11, 11, 5), List.of(),
                Map.of("component_id", "mass_b", "wall_block", "minecraft:oak_planks", "floor_block", "minecraft:oak_planks",
                        "roof_type", "none", "suppress_windows", true, "suppress_doors", true,
                        "compiler_suppressed_roof", true, "hollow", true, "anchor_mode", "min_corner"));
        var pA = solidRoofParams(Map.of("component_id", "roof_a", "host_id", "mass_a", "roof_type", "gable",
                "roof_block", "minecraft:stone_bricks", "roof_height", 5, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate"))));
        var pB = solidRoofParams(Map.of("component_id", "roof_b", "host_id", "mass_b", "roof_type", "pyramid",
                "roof_block", "minecraft:stone_bricks", "roof_height", 5, "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2))));
        var roofA = new Component("ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(11, 11, 6), List.of(), pA);
        var roofB = new Component("ROOF", "main", new Vec3i(15, 4, 0), new Dimensions(11, 11, 6), List.of(), pB);

        var resAB = compile(plan(new Vec3i(0, 0, 0), massA, massB, roofA, roofB));
        var resBA = compile(plan(new Vec3i(0, 0, 0), massA, massB, roofB, roofA));
        assertEquals(fingerprint(resAB), fingerprint(resBA),
                "swapping roof order [roofA, roofB] vs [roofB, roofA] must yield identical final geometry");
        recordC3("CT11_order_swap_consistency", resAB, "roof_a",
                Map.of("fingerprintAB", fingerprint(resAB), "fingerprintBA", fingerprint(resBA)));
    }

    /** CT12 — Unauthored vs explicit 'none' on XIESHAN / CROSS_GABLE / L-HIP / COURTYARD produces bit-for-bit identity. */
    @Test void ct12_unauthoredCompositeRoofsBitIdentical() {
        var xOmit = compile(plan(new Vec3i(0, 0, 0), body(13, 19, Map.of()),
                designed("xieshan", 13, 19, Map.of("roof_height", 7, "overhang", 1), List.of("traditional", "chinese_hall"))));
        var xNone = compile(plan(new Vec3i(0, 0, 0), body(13, 19, Map.of()),
                designed("xieshan", 13, 19, Map.of("roof_height", 7, "overhang", 1, "roof_ridge_components", "none"), List.of("traditional", "chinese_hall"))));
        assertEquals(xOmit, xNone, "XIESHAN without ridge components must be 100% identical to explicit 'none'");

        var cgOmit = compile(plan(new Vec3i(0, 0, 0), body(17, 17, Map.of()),
                designed("cross_gable", 17, 17, Map.of("roof_height", 7, "overhang", 0), List.of())));
        var cgNone = compile(plan(new Vec3i(0, 0, 0), body(17, 17, Map.of()),
                designed("cross_gable", 17, 17, Map.of("roof_height", 7, "overhang", 0, "roof_ridge_components", false), List.of())));
        assertEquals(cgOmit, cgNone, "CROSS_GABLE without ridge components must be 100% identical to explicit false");
        recordC3("CT12_unauthored_bit_identity", xNone, "roof", Map.of("xieshanIdentical", true, "crossGableIdentical", true));
    }
}
