package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

/**
 * Phase 02.4.3-C.4 — Task 0 Closure & Topology-Based Architectural Components Evidence (AC01–AC12 + Multi-Roof).
 */
class RoofTopologyComponentsC4Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
        AssetLibrary.loadAssets();
    }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofRidgeComponentExecutor.clearAudit();
        RoofTopologyComponentExecutor.clearAudit();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeC4Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("topology-components-c4-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
    }

    private static Map<String, Object> solidRoofParams(Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>(extra);
        m.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));
        return m;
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

    private static void recordC4(String id, List<BlockPatch> all, String roofId, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (all != null) {
            m.put("totalPatches", all.size());
            m.put("geometryFingerprint", fingerprint(all));
        }
        var topo = roofId == null ? null : RoofCompositionAudit.lastTopology(roofId);
        if (topo != null) m.put("topology", topo.toEvidenceMap());
        var exec = roofId == null ? null : RoofTopologyComponentExecutor.lastExecution(roofId);
        if (exec != null) m.put("execution", exec.toEvidenceMap());
        if (extra != null) m.putAll(extra);
        EVIDENCE.put(id, m);
    }

    private static Component massComp(String id, int x, int y, int z, int w, int d, int h) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", "main", new Vec3i(x, y, z), new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roofComp(String id, String hostId, String roofType, int x, int y, int z, int w, int d,
                                      Map<String, Object> extra) {
        Map<String, Object> p = new LinkedHashMap<>(extra);
        p.put("component_id", id);
        p.put("host_id", hostId);
        p.put("anchor_mode", "min_corner");
        p.put("roof_type", roofType);
        p.put("roof_block", "minecraft:deepslate_tiles");
        p.put("roof_material", "minecraft:deepslate_tiles");
        p.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));
        int rh = ((Number) p.getOrDefault("roof_height", 6)).intValue();
        return new Component("ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, rh + 2), List.of(), p);
    }

    // ── Task 0 Closure Tests (0.1–0.7) ────────────────────────────────────────────────────────────

    @Test void task0_03_marchingSquaresSaddleCounterexample() {
        // Reviewer's exact counterexample: v00=+2, v10=-1, v11=+2, v01=-1, center=+0.5 -> positive connected -> (0,1)&(2,3).
        int[][] p1 = CompositeRoofIntersectionSolver.pairSaddleCrossings(2.0, -1.0, 2.0, -1.0, 0.5);
        assertArrayEquals(new int[]{0, 1}, p1[0]);
        assertArrayEquals(new int[]{2, 3}, p1[1]);

        // Sign flip: v00=-2, v10=+1, v11=-2, v01=+1, center=-0.5 -> negative connected -> (0,1)&(2,3).
        int[][] p2 = CompositeRoofIntersectionSolver.pairSaddleCrossings(-2.0, 1.0, -2.0, 1.0, -0.5);
        assertArrayEquals(new int[]{0, 1}, p2[0]);
        assertArrayEquals(new int[]{2, 3}, p2[1]);

        // Rotated / negative center: v00=+1, v10=-2, v11=+1, v01=-2, center=-0.5 -> positive isolated -> (0,3)&(1,2).
        int[][] p3 = CompositeRoofIntersectionSolver.pairSaddleCrossings(1.0, -2.0, 1.0, -2.0, -0.5);
        assertArrayEquals(new int[]{0, 3}, p3[0]);
        assertArrayEquals(new int[]{1, 2}, p3[1]);

        // Degenerate zero-denominator fallback to vCenter.
        int[][] p4 = CompositeRoofIntersectionSolver.pairSaddleCrossings(1.0, -1.0, 1.0, -1.0, 0.25);
        assertArrayEquals(new int[]{0, 1}, p4[0]);
        assertArrayEquals(new int[]{2, 3}, p4[1]);

        recordC4("TASK0_03_marching_squares_saddle", null, null, Map.of("counterexamplePassed", true));
    }

    @Test void task0_04_geometricValidatorCatchesCutoutHoleAndFloatingHeight() {
        // 1. Floating ridge 5 blocks above surface must FAIL geometric validation!
        var surf = ResolvedRoofSurface.fromRoof("g1", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 13, 15, 6, 0, true, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var badVerts = List.of(
                new RoofTopology.RoofVertex("v0", RoofTopology.VertexKind.RIDGE_END, new RoofTopology.Point3d(6, 15, 0),
                        RoofTopology.Vec3d.ZERO, List.of("face_west"), RoofTopology.SurfaceBinding.UNBOUND),
                new RoofTopology.RoofVertex("v1", RoofTopology.VertexKind.RIDGE_END, new RoofTopology.Point3d(6, 15, 14),
                        RoofTopology.Vec3d.ZERO, List.of("face_west"), RoofTopology.SurfaceBinding.UNBOUND));
        var badEdges = List.of(new RoofTopology.RoofEdge("e0", RoofTopology.EdgeKind.MAIN_RIDGE, "v0", "v1",
                List.of(new RoofTopology.Point3d(6, 15, 0), new RoofTopology.Point3d(6, 15, 14)),
                List.of(new RoofTopology.Vec3d(0, 0, 1), new RoofTopology.Vec3d(0, 0, 1)),
                List.of("face_west"), List.of(RoofTopology.SurfaceBinding.UNBOUND, RoofTopology.SurfaceBinding.UNBOUND)));
        var badNet = new RoofTopology.RoofTopologyNetwork("g1", "h1", RoofTypeKind.GABLE, 4, 15, false,
                badVerts, badEdges, List.of(new RoofTopology.RoofFaceRef("face_west", "slope", "west", 10)));
        assertTrue(RoofTopologyValidator.validate(badNet).valid(), "structural-only cannot see floating height");
        var geoRes = RoofTopologyValidator.validate(badNet, List.of(surf));
        assertFalse(geoRes.valid(), "geometric validator must catch 6-block floating ridge");
        assertTrue(geoRes.violations().stream().anyMatch(v -> v.code().contains("HEIGHT_RESIDUAL")));

        // 2. Point inside courtyard hole must FAIL real domain validation (not AABB-only)!
        Set<Long> hole = new LinkedHashSet<>();
        for (int x = 5; x <= 10; x++) for (int z = 5; z <= 10; z++) hole.add(MassBooleanComposition.pack2(x, z));
        Set<Long> outer = new LinkedHashSet<>();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            long k = MassBooleanComposition.pack2(x, z);
            if (!hole.contains(k)) outer.add(k);
        }
        var cyMask = ComponentFootprintMask.from(null, Map.of("roof_region_mask", outer, "roof_opening_mask", hole), 16, 16);
        var cySurf = ResolvedRoofSurface.fromRoof("cy1", "h1", RoofTypeKind.HIP,
                0, 4, 0, 16, 16, 5, 0, true, 5, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, cyMask);
        var holeNet = new RoofTopology.RoofTopologyNetwork("cy1", "h1", RoofTypeKind.HIP, 4, 8, false,
                List.of(new RoofTopology.RoofVertex("bad_in_hole", RoofTopology.VertexKind.APEX,
                        new RoofTopology.Point3d(7.5, 4.0, 7.5), RoofTopology.Vec3d.ZERO, List.of("wing_north"),
                        RoofTopology.SurfaceBinding.UNBOUND)),
                List.of(), List.of(new RoofTopology.RoofFaceRef("wing_north", "slope", "north", 10)));
        var holeRes = RoofTopologyValidator.validate(holeNet, List.of(cySurf));
        assertFalse(holeRes.valid(), "geometric validator must reject vertex inside courtyard opening");
        assertTrue(holeRes.violations().stream().anyMatch(v -> v.code().equals("VERTEX_OUT_OF_DOMAIN")));

        recordC4("TASK0_04_geometric_validator", null, null, Map.of(
                "floatingViolationCount", geoRes.violations().size(),
                "courtyardHoleViolationCount", holeRes.violations().size()));
    }

    @Test void task0_07_aspectRatioSamplingBudgetHardCap() {
        var sA = ResolvedRoofSurface.fromRoof("wideA", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 1000, 10, 6, 0, true, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var tA = RoofTopologyExtractor.extract("wideA", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 1000, 10, 6, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var sB = ResolvedRoofSurface.fromRoof("wideB", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 1000, 10, 6, 0, false, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var tB = RoofTopologyExtractor.extract("wideB", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 1000, 10, 6, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var solved = CompositeRoofIntersectionSolver.solvePair(sA, tA, sB, tB);
        assertTrue(solved.telemetry().budgetAdapted(), "1000x10 must trigger post-ceiling hard cap");
        assertTrue(solved.telemetry().gridSamples() <= CompositeRoofIntersectionSolver.MAX_INTERSECTION_GRID_CELLS + 2048,
                "post-ceiling grid samples must stay within hard budget; got " + solved.telemetry().gridSamples());
        recordC4("TASK0_07_aspect_ratio_budget", null, null, Map.of("telemetry", solved.telemetry().toMap()));
    }

    // ── 3 Real Multi-Roof Production Cases (Task 0.1, 0.2, 0.6 + AC10) ───────────────────────────

    @Test void multiRoof01_fullOcclusionProductionWriteback() {
        var host = massComp("m0", 0, 0, 0, 19, 19, 5);
        // Tall outer gable completely covering a small low inner gable on the same host (authorized overwrite).
        var tallR = roofComp("roof_tall", "m0", "gable", 0, 4, 0, 19, 19,
                Map.of("roof_height", 9, "ridge_axis", "z", "allow_patch_overwrite", true,
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_low"));
        var lowR = roofComp("roof_low", "m0", "gable", 6, 4, 6, 7, 7,
                Map.of("roof_height", 3, "ridge_axis", "x", "allow_patch_overwrite", true,
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_tall"));
        var res = compile(plan(new Vec3i(0, 0, 0), host, tallR, lowR));
        assertFalse(res.isEmpty());
        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertTrue(grp.evaluatedCompositePairs() >= 1);
        var lowTopo = RoofCompositionAudit.lastTopology("roof_low");
        assertNotNull(lowTopo);
        assertTrue(lowTopo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).isEmpty(),
                "completely occluded lower roof must have its ridge removed in production topology (Task 0.1)");
        recordC4("MULTI01_full_occlusion_writeback", res, "roof_low", Map.of("group", grp.toEvidenceMap()));
    }

    @Test void multiRoof02_stackedMultiTierPreservedIntact() {
        // Two vertically separated tiers: lower roof at Y=4..8, upper tower mass resting on lower mass (Y=5..12) with upper roof at Y=12..16.
        var lowerM = massComp("m_low", 0, 0, 0, 15, 15, 5);
        var upperM = massComp("m_high", 3, 5, 3, 9, 9, 8);
        var lowerR = roofComp("r_lower_tier", "m_low", "hip", 0, 4, 0, 15, 15, Map.of("roof_height", 5));
        var upperR = roofComp("r_upper_tier", "m_high", "hip", 3, 12, 3, 9, 9, Map.of("roof_height", 5));
        var res = compile(plan(new Vec3i(0, 0, 0), lowerM, upperM, lowerR, upperR));
        assertFalse(res.isEmpty());
        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertTrue(grp.pairRelations().values().contains(CompositeRoofIntersectionSolver.RoofRelation.STACKED_MULTI_TIER),
                "vertically separated tiers must be classified STACKED_MULTI_TIER, not COMPOSITE_INTERSECTING");
        var lowerTopo = RoofCompositionAudit.lastTopology("r_lower_tier");
        assertFalse(lowerTopo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).isEmpty(),
                "lower tier roof topology must NOT be truncated by independent upper tier");
        recordC4("MULTI02_stacked_multi_tier_preserved", res, "r_lower_tier", Map.of("group", grp.toEvidenceMap()));
    }

    @Test void multiRoof03_ac10_sharedIntersectionEdgeSingleOwner() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5);
        var sweepSpec = List.of(Map.of("kind", "edge_sweep", "target_edge_kinds", List.of("VALLEY"),
                "material", "minecraft:polished_blackstone", "vertical_offset", 1, "strict_attachment", false));
        var rA = roofComp("roof_a", "m0", "gable", 0, 4, 2, 17, 13,
                Map.of("roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_b",
                        "roof_topology_components", sweepSpec));
        var rB = roofComp("roof_b", "m0", "gable", 2, 4, 0, 13, 17,
                Map.of("roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_a",
                        "roof_topology_components", sweepSpec));
        var res = compile(plan(new Vec3i(0, 0, 0), host, rA, rB));
        assertFalse(res.isEmpty());
        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertFalse(grp.sharedEdgeOwners().isEmpty(), "shared valley edges must record canonical single owner");
        assertTrue(grp.sharedEdgeOwners().values().stream().allMatch("roof_a"::equals),
                "canonical owner of shared valley between roof_a and roof_b must be roof_a");
        var execA = RoofTopologyComponentExecutor.lastExecution("roof_a");
        var execB = RoofTopologyComponentExecutor.lastExecution("roof_b");
        assertNotNull(execA);
        assertNotNull(execB);
        assertTrue(execA.patches().size() > 0, "canonical owner roof_a must place shared valley trim");
        assertEquals(0, execB.patches().size(), "non-owner roof_b must NOT double-place on shared valley");
        recordC4("AC10_shared_edge_single_owner", res, "roof_a", Map.of(
                "sharedEdgeOwners", grp.sharedEdgeOwners(),
                "ownerPlaced", execA.patches().size(), "peerPlaced", execB.patches().size()));
    }

    // ── AC01–AC12 Topology-Based Architectural Component Evidence ────────────────────────────────

    @Test void ac01_ordinaryGableInfill() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "material", "minecraft:white_concrete", "strict_attachment", true)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertFalse(exec.failed());
        assertTrue(exec.patches().size() > 0, "AC01 gable_infill must place real triangular infill blocks");
        recordC4("AC01_gable_infill", res, "roof", Map.of());
    }

    @Test void ac02_curvedGableInfillPreservesProtectedOpening() {
        var bodyParams = new LinkedHashMap<String, Object>();
        bodyParams.put("protected_spaces", List.of(Map.of("id", "gable_win", "kind", "WINDOW", "policy", "PROTECT",
                "coord_space", "host_local", "box", Map.of("x", 5, "y", 4, "z", 0, "w", 3, "h", 3, "d", 2))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 15, bodyParams),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 7,
                        "roof_slope_profile", "power", "roof_profile_exponent", 2.0,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "material", "minecraft:oak_planks", "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "curved gable_infill must fill non-protected gable cells");
        // Verify no infill block intruded into protected opening x=[5..7], y=[4..6], z=[0..1].
        boolean intruded = exec.patches().stream().anyMatch(p ->
                p.dx() >= 5 && p.dx() <= 7 && p.dy() >= 4 && p.dy() <= 6 && p.dz() >= 0 && p.dz() <= 1);
        assertFalse(intruded, "AC02 gable_infill must NEVER fill protected opening cells");
        recordC4("AC02_curved_gable_infill_protected_opening", res, "roof", Map.of("intruded", intruded));
    }

    @Test void ac03_xieshanBoundaryAttachment() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 21, Map.of()),
                designed("xieshan", 15, 21, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "material", "minecraft:white_concrete", "strict_attachment", false),
                                Map.of("kind", "edge_sweep", "target_edge_kinds", List.of("GABLE_EDGE"),
                                        "material", "minecraft:dark_oak_planks", "vertical_offset", 1, "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "AC03 XIESHAN must attach gable infill & barge edge sweep");
        recordC4("AC03_xieshan_boundary_attachment", res, "roof", Map.of());
    }

    @Test void ac04_lHipSteppedOuterEaveSweep() {
        var shape = Map.<String, Object>of("plan_type", "l-shape", "l_cut", 5);
        var params = new LinkedHashMap<String, Object>(shape);
        params.putAll(solidRoofParams(Map.of("roof_height", 6, "overhang", 1,
                "roof_topology_components", List.of(
                        Map.of("kind", "eave_trim", "material", "minecraft:stone_brick_stairs",
                                "profile", "stepped", "width", 1, "height", 1,
                                "vertical_offset", -1, "strict_attachment", false)))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 18, shape), designed("hip", 16, 18, params, List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "AC04 L-HIP eave_trim must sweep along irregular outer/inner eaves");
        recordC4("AC04_lhip_eave_sweep", res, "roof", Map.of());
    }

    @Test void ac05_ac07_courtyardOuterAndInnerEaveDedup() {
        var shape = Map.<String, Object>of("plan_type", "courtyard", "courtyard_size", 6);
        var params = new LinkedHashMap<String, Object>(shape);
        params.putAll(solidRoofParams(Map.of("roof_height", 5,
                "roof_topology_components", List.of(
                        Map.of("kind", "eave_trim", "target_edge_kinds", List.of("EAVE", "INNER_EAVE"),
                                "material", "minecraft:polished_andesite", "vertical_offset", -1, "outward_offset", 1,
                                "strict_attachment", false)))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(18, 18, shape), designed("hip", 18, 18, params, List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "AC05/AC07 courtyard outer & inner eave trim must place blocks");
        // AC07: Closed ring corner deduplication — every placed BlockPos must be unique!
        Set<Long> uniquePos = new HashSet<>();
        for (var p : exec.patches()) {
            assertTrue(uniquePos.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz())),
                    "AC07 closed ring corners must NEVER emit duplicate BlockPos");
        }
        recordC4("AC05_AC07_courtyard_eaves_and_ring_dedup", res, "roof", Map.of("uniqueVoxels", uniquePos.size()));
    }

    @Test void ac06_highCornerLiftCurvedEaveTrim() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()),
                designed("hip", 15, 15, solidRoofParams(Map.of("roof_height", 7,
                        "roof_slope_profile", "power", "roof_profile_exponent", 2.0,
                        "corner_lift", 3.0, "corner_lift_extent", 0.4,
                        "roof_topology_components", List.of(
                                Map.of("kind", "eave_trim", "material", "minecraft:gold_block",
                                        "vertical_offset", 1, "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0);
        int minY = exec.patches().stream().mapToInt(BlockPatch::dy).min().orElse(0);
        int maxY = exec.patches().stream().mapToInt(BlockPatch::dy).max().orElse(0);
        assertTrue(maxY > minY, "AC06 corner-lifted eave trim must follow 3D upturned eave elevation (minY=" + minY + ", maxY=" + maxY + ")");
        recordC4("AC06_high_corner_lift_eave_trim", res, "roof", Map.of("minY", minY, "maxY", maxY));
    }

    @Test void ac08_arcLengthComponentArray() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 17, Map.of()),
                designed("gable", 15, 17, solidRoofParams(Map.of("roof_height", 6, "overhang", 1,
                        "roof_topology_components", List.of(
                                Map.of("kind", "component_array", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:dark_oak_planks", "spacing", 3.0,
                                        "endpoint_policy", "exclude", "vertical_offset", -1, "outward_offset", 0,
                                        "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() >= 4, "AC08 arc-length component_array must place spaced eave brackets");
        recordC4("AC08_arc_length_component_array", res, "roof", Map.of("placed", exec.patches().size()));
    }

    @Test void ac09_assetLibraryInstanceRotationAndMirroring() {
        var asset = AssetLibrary.getAsset("chinese_dougong_small");
        assertNotNull(asset, "AssetLibrary must load bundled chinese_dougong_small");
        var normal = RoofTopologyComponentExecutor.buildAssetCandidates(
                asset, new BlockPos(10, 5, 10), Direction.NORTH, false, "minecraft:spruce_planks", Map.of());
        var rotated = RoofTopologyComponentExecutor.buildAssetCandidates(
                asset, new BlockPos(10, 5, 10), Direction.EAST, false, "minecraft:spruce_planks", Map.of());
        var mirrored = RoofTopologyComponentExecutor.buildAssetCandidates(
                asset, new BlockPos(10, 5, 10), Direction.NORTH, true, "minecraft:spruce_planks", Map.of());
        assertEquals(asset.blocks.size(), normal.size());
        assertNotEquals(normal, rotated, "90-deg rotation must transform coordinates & facing properties");
        assertNotEquals(normal, mirrored, "mirror_x must flip east/west coordinates & stair facing");

        // Production compile using library_instance on roof vertices!
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 17, Map.of()),
                designed("gable", 15, 17, solidRoofParams(Map.of("roof_height", 6, "overhang", 1,
                        "roof_topology_components", List.of(
                                Map.of("kind", "library_instance", "asset_id", "chinese_eave_detail",
                                        "material", "minecraft:spruce_slab", "vertical_offset", 1,
                                        "rotation_steps", 1, "mirror_x", true, "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "AC09 library_instance must execute through ComponentPlanCompiler");
        recordC4("AC09_asset_library_rotation_mirror", res, "roof", Map.of(
                "dougongBlockCount", normal.size(), "placedInstances", exec.patches().size()));
    }

    @Test void ac11_partialOcclusionAtomicInstanceOmission() {
        // Place a 2-high component_array with vertical_offset=0 directly overlapping the occupied roof surface:
        // non-strict must atomically omit blocked instances (0 partial voxels); strict must fail!
        var nonStrict = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "component_array", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:gold_block", "height", 2, "spacing", 3.0,
                                        "vertical_offset", 0, "outward_offset", 0, "strict_attachment", false)))),
                        List.of())));
        assertFalse(nonStrict.isEmpty());
        var nsExec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(nsExec);
        assertEquals(0, nsExec.patches().size(), "AC11 blocked 2-high instances must be omitted atomically (zero partial voxels)");

        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var strict = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "component_array", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:gold_block", "height", 2, "spacing", 3.0,
                                        "vertical_offset", 0, "outward_offset", 0, "strict_attachment", true)))),
                        List.of())));
        assertTrue(strict.isEmpty(), "AC11 strict mode must fail when atomic instance is blocked");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());
        recordC4("AC11_atomic_instance_omission", nonStrict, "roof", Map.of("strictFailed", true));
    }

    @Test void ac12_unauthorizedComponentsZeroVoxelChange() {
        var bare = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6)), List.of())));
        String fpBare = fingerprint(bare);

        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var optOut = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", "none")), List.of())));
        String fpOptOut = fingerprint(optOut);
        assertEquals(fpBare, fpOptOut, "AC12 explicit 'none' opt-out must produce 100% identical voxels to bare roof");
        recordC4("AC12_unauthorized_zero_voxel_change", optOut, "roof", Map.of("identical", fpBare.equals(fpOptOut)));
    }
}
