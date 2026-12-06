package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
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
 * Phase 02.4.3-C.3.1 — Composite Roof Production Closure & Topology Integrity Evidence (CI01–CI12 + Perf).
 *
 * <p>Every case runs {@link RoofTopologyValidator} on all produced topologies and exercises real
 * production {@link ComponentPlanCompiler} paths where applicable.
 */
class CompositeRoofClosureC31Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofRidgeComponentExecutor.clearAudit();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeC31Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("composite-closure-c31-evidence.json"),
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

    private static void assertValidTopology(RoofTopology.RoofTopologyNetwork net, String label) {
        assertNotNull(net, label + ": topology must not be null");
        var vr = RoofTopologyValidator.validate(net);
        assertTrue(vr.valid(), label + " failed RoofTopologyValidator: " + vr.summary());
    }

    private static void recordC31(String id, List<BlockPatch> all, String roofId,
                                  RoofTopologyValidator.ValidationResult validation, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (all != null) {
            m.put("totalPatches", all.size());
            m.put("geometryFingerprint", fingerprint(all));
        }
        if (validation != null) {
            m.put("validation", validation.toEvidenceMap());
        }
        var topo = roofId == null ? null : RoofCompositionAudit.lastTopology(roofId);
        if (topo != null) m.put("topology", topo.toEvidenceMap());
        var exec = roofId == null ? null : RoofRidgeComponentExecutor.lastExecution(roofId);
        if (exec != null) m.put("execution", exec.toEvidenceMap());
        if (extra != null) m.putAll(extra);
        EVIDENCE.put(id, m);
    }

    private static Component wingBody(String id, int x, int z, int w, int d) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", "main", new Vec3i(x, 0, z), new Dimensions(w, d, 5), List.of(), p);
    }

    private static Component wingRoof(String id, String hostId, String roofType, int x, int z, int w, int d,
                                      Map<String, Object> extraParams) {
        Map<String, Object> p = new LinkedHashMap<>(extraParams);
        p.put("component_id", id);
        p.put("host_id", hostId);
        p.put("anchor_mode", "min_corner");
        p.put("roof_type", roofType);
        p.put("roof_block", "minecraft:deepslate_tiles");
        p.put("roof_material", "minecraft:deepslate_tiles");
        p.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));
        int rh = ((Number) p.getOrDefault("roof_height", 6)).intValue();
        return new Component("ROOF", "main", new Vec3i(x, 4, z), new Dimensions(w, d, rh + 2), List.of(), p);
    }

    // ── CI01 — Real non-zero Slot multi-roof intersection via ComponentPlanCompiler ──────────────

    @Test void ci01_nonZeroSlotMultiRoofProductionIntersection() {
        var host = wingBody("body_main", 0, 0, 22, 21);
        var mainR = wingRoof("roof_main", "body_main", "gable", 0, 0, 15, 21,
                Map.of("roof_height", 7, "ridge_axis", "z",
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_wing", "eave_overhang", 1));
        var wingR = wingRoof("roof_wing", "body_main", "gable", 7, 5, 15, 11,
                Map.of("roof_height", 5, "ridge_axis", "x",
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_main", "eave_overhang", 1));

        // Non-zero Slot anchor (20, 10, 30) — verifies authoritative ResolvedRoofSurface translates by slot.anchor()!
        var res = compile(plan(new Vec3i(20, 10, 30), host, mainR, wingR));
        assertFalse(res.isEmpty(), "non-zero slot multi-roof plan must compile: " + AssemblyCompileDiagnostics.get());

        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp, "ComponentPlanCompiler must run CompositeRoofIntersectionSolver.solveGroup");
        assertFalse(grp.solvedValleys().isEmpty(), "must solve real VALLEY curves in slot-translated space");
        assertFalse(grp.truncatedRidges().isEmpty(), "lower wing ridge must be truncated in production compile");
        assertValidTopology(grp.mergedNetwork(), "CI01 merged");

        var wingTopo = RoofCompositionAudit.lastTopology("roof_wing");
        assertValidTopology(wingTopo, "CI01 wing");
        // Verify translated coordinates live around anchor X=20, Y=10, Z=30 (NOT raw 0,0,0!).
        assertTrue(wingTopo.baseY() >= 14, "wing topology baseY must include slot anchor Y=10; got " + wingTopo.baseY());
        assertTrue(wingTopo.vertices().stream().anyMatch(v -> v.designPosition().x() >= 27.0),
                "wing vertices must be translated by slot anchor X=20");

        recordC31("CI01_nonzero_slot_multi_roof", res, "roof_wing",
                RoofTopologyValidator.validate(grp.mergedNetwork()),
                Map.of("groupIntersection", grp.toEvidenceMap(), "slotAnchor", List.of(20, 10, 30)));
    }

    // ── CI02 — Real Power(2.5) curved roof intersection via ComponentPlanCompiler + CT06 check ──

    @Test void ci02_curvedPowerRoofProductionIntersectionAndCT06Fix() {
        var host = wingBody("body_cross", 0, 0, 17, 17);
        var linR = wingRoof("roof_lin", "body_cross", "gable", 0, 2, 17, 13,
                Map.of("roof_height", 7, "ridge_axis", "z",
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_pow", "eave_overhang", 1));
        var powR = wingRoof("roof_pow", "body_cross", "gable", 2, 0, 13, 17,
                Map.of("roof_height", 7, "ridge_axis", "x",
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_lin", "eave_overhang", 1,
                        "roof_slope_profile", "power", "roof_profile_exponent", 2.5));

        var res = compile(plan(new Vec3i(0, 0, 0), host, linR, powR));
        assertFalse(res.isEmpty(), "curved power multi-roof plan must compile: " + AssemblyCompileDiagnostics.get());

        var surfPow = RoofCompositionAudit.lastResolvedSurface("roof_pow");
        assertNotNull(surfPow, "RoofGenerator must record authoritative ResolvedRoofSurface");
        assertTrue(Math.abs(surfPow.profile().evaluate(0.5) - Math.pow(0.5, 2.5)) < 1e-4,
                "ResolvedRoofSurface must preserve actual Power(2.5) profile, not hardcoded LINEAR; got "
                        + surfPow.profile().evaluate(0.5));

        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertFalse(grp.solvedValleys().isEmpty(), "Linear x Power(2.5) production compile must solve real valleys");
        var vr = RoofTopologyValidator.validate(grp.mergedNetwork());
        assertTrue(vr.valid(), "CT06 regression check: merged Linear x Power(2.5) must pass RoofTopologyValidator: " + vr.summary());

        recordC31("CI02_curved_power_production_intersection", res, "roof_pow", vr,
                Map.of("profileMidEval", surfPow.profile().evaluate(0.5), "groupIntersection", grp.toEvidenceMap()));
    }

    // ── CI03 — Coincident 2D overlap region emits ZERO spurious valleys ──────────────────────────

    @Test void ci03_coincidentOverlapZeroSpuriousValleys() {
        var surfA = ResolvedRoofSurface.fromRoof("coin_a", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 15, 15, 6, 0, true, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var topoA = RoofTopologyExtractor.extract("coin_a", "h1", RoofTypeKind.GABLE,
                0, 4, 0, 15, 15, 6, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var surfB = ResolvedRoofSurface.fromRoof("coin_b", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 15, 15, 6, 0, true, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var topoB = RoofTopologyExtractor.extract("coin_b", "h2", RoofTypeKind.GABLE,
                0, 4, 0, 15, 15, 6, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);

        var solved = CompositeRoofIntersectionSolver.solvePair(surfA, topoA, surfB, topoB);
        assertTrue(solved.solvedValleys().isEmpty(),
                "identical coincident surfaces must emit ZERO spurious valleys; got " + solved.solvedValleys().size());
        assertTrue(solved.telemetry().coincidentCells() > 0, "must detect coincident 2D cells");
        var vr = RoofTopologyValidator.validate(solved.mergedNetwork());
        assertTrue(vr.valid(), "coincident merged network must pass validator: " + vr.summary());

        recordC31("CI03_coincident_zero_spurious_valleys", null, null, vr,
                Map.of("intersection", solved.toEvidenceMap()));
    }

    // ── CI04 — Closed intersection loop preserved by true polyline arc length ────────────────────

    @Test void ci04_closedIntersectionLoopPreserved() {
        // Low flat-ish pyramid (baseY=6, height=3 -> y in [6..8]) intersecting steeper pyramid (baseY=4, height=9 -> y in [4..12])
        // produces a CLOSED square-like contour loop around the central peak!
        var wideLow = ResolvedRoofSurface.fromRoof("wide_low", "h1", RoofTypeKind.PYRAMID,
                0, 6, 0, 17, 17, 3, 0, true, 3, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var topoWide = RoofTopologyExtractor.extract("wide_low", "h1", RoofTypeKind.PYRAMID,
                0, 6, 0, 17, 17, 3, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var tallSteep = ResolvedRoofSurface.fromRoof("tall_steep", "h2", RoofTypeKind.PYRAMID,
                0, 4, 0, 17, 17, 9, 0, true, 9, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var topoTall = RoofTopologyExtractor.extract("tall_steep", "h2", RoofTypeKind.PYRAMID,
                0, 4, 0, 17, 17, 9, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);

        var solved = CompositeRoofIntersectionSolver.solvePair(wideLow, topoWide, tallSteep, topoTall);
        List<RoofTopology.RoofEdge> closedLoops = solved.mergedNetwork().edges().stream()
                .filter(e -> e.id().startsWith("intersection_") && e.startVertexId().equals(e.endVertexId()))
                .toList();
        assertFalse(closedLoops.isEmpty(), "closed intersection loop must be preserved (measured by arc length, not endpoint dist)");
        double arcLen = CompositeRoofIntersectionSolver.polylineLength(closedLoops.getFirst().continuousCurve());
        assertTrue(arcLen > 8.0, "closed loop polyline arc length must be > 8; got " + arcLen);
        var vr = RoofTopologyValidator.validate(solved.mergedNetwork());
        assertTrue(vr.valid(), "closed-loop merged network must pass RoofTopologyValidator: " + vr.summary());

        recordC31("CI04_closed_intersection_loop", null, null, vr,
                Map.of("closedLoopCount", closedLoops.size(), "loopArcLength", arcLen,
                        "intersection", solved.toEvidenceMap()));
    }

    // ── CI05 — Real T-junction production compile + truncated ridge binding ──────────────────────

    @Test void ci05_tJunctionProductionCompileAndTruncatedRidge() {
        var host = wingBody("body_main", 0, 0, 22, 21);
        var mainR = wingRoof("roof_main", "body_main", "gable", 0, 0, 15, 21,
                Map.of("roof_height", 7, "ridge_axis", "z",
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_wing", "eave_overhang", 1));
        var wingR = wingRoof("roof_wing", "body_main", "gable", 7, 5, 15, 11,
                Map.of("roof_height", 5, "ridge_axis", "x",
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_main", "eave_overhang", 1,
                        "roof_ridge_components", List.of(
                                Map.of("role", "ridge_crest", "material", "minecraft:polished_blackstone",
                                        "placement_mode", "continuous", "strict_attachment", false))));

        var res = compile(plan(new Vec3i(0, 0, 0), host, mainR, wingR));
        assertFalse(res.isEmpty(), "T-junction plan must compile: " + AssemblyCompileDiagnostics.get());

        var wingTopo = RoofCompositionAudit.lastTopology("roof_wing");
        assertValidTopology(wingTopo, "CI05 wing");
        boolean hasTruncatedVertex = wingTopo.vertices().stream()
                .anyMatch(v -> v.kind() == RoofTopology.VertexKind.TRUNCATED_END);
        assertTrue(hasTruncatedVertex, "wing topology fed to RoofRidgeComponentExecutor must contain TRUNCATED_END");
        var wingExec = RoofRidgeComponentExecutor.lastExecution("roof_wing");
        assertNotNull(wingExec);
        assertFalse(wingExec.failed());
        assertTrue(wingExec.patches().size() > 0, "wing truncated ridge must place ridge_crest blocks");

        recordC31("CI05_t_junction_production_truncated_ridge", res, "roof_wing",
                RoofTopologyValidator.validate(wingTopo),
                Map.of("truncatedVertexPresent", hasTruncatedVertex, "placedRidgeBlocks", wingExec.patches().size()));
    }

    // ── CI06 — 3-roof cumulative intersection & ownership preservation ───────────────────────────

    @Test void ci06_threeRoofCumulativeIntersectionPreservesPriorTruncations() {
        // Central tall gable + west lower wing + east lower wing: both wings intersect main simultaneously!
        var mainS = ResolvedRoofSurface.fromRoof("main", "hm", RoofTypeKind.GABLE,
                10, 4, 0, 15, 25, 8, 0, true, 8, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var mainT = RoofTopologyExtractor.extract("main", "hm", RoofTypeKind.GABLE,
                10, 4, 0, 15, 25, 8, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var westS = ResolvedRoofSurface.fromRoof("wing_west", "hw", RoofTypeKind.GABLE,
                0, 4, 7, 17, 11, 5, 0, false, 5, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var westT = RoofTopologyExtractor.extract("wing_west", "hw", RoofTypeKind.GABLE,
                0, 4, 7, 17, 11, 5, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var eastS = ResolvedRoofSurface.fromRoof("wing_east", "he", RoofTypeKind.GABLE,
                18, 4, 7, 17, 11, 5, 0, false, 5, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var eastT = RoofTopologyExtractor.extract("wing_east", "he", RoofTypeKind.GABLE,
                18, 4, 7, 17, 11, 5, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);

        var grp = CompositeRoofIntersectionSolver.solveGroup(List.of(
                new CompositeRoofIntersectionSolver.RoofEntry(mainS, mainT),
                new CompositeRoofIntersectionSolver.RoofEntry(westS, westT),
                new CompositeRoofIntersectionSolver.RoofEntry(eastS, eastT)));
        assertEquals(3, grp.perRoofTopologies().size(), "all 3 roofs must keep per-roof ownership");
        assertTrue(grp.truncatedRidges().size() >= 2, "both west and east wing ridges must be truncated");
        assertTrue(grp.solvedValleys().size() >= 2, "must solve valleys for both wing junctions");
        assertValidTopology(grp.mergedNetwork(), "CI06 merged");
        for (var e : grp.perRoofTopologies().entrySet()) {
            assertValidTopology(e.getValue(), "CI06 per-roof " + e.getKey());
            assertEquals(e.getKey(), e.getValue().roofId(), "roof_id ownership must be preserved");
        }

        recordC31("CI06_three_roof_cumulative_intersection", null, null,
                RoofTopologyValidator.validate(grp.mergedNetwork()),
                Map.of("groupIntersection", grp.toEvidenceMap()));
    }

    // ── CI07 — XIESHAN face-ref validity & RoofTopologyValidator pass ────────────────────────────

    @Test void ci07_xieshanFaceRefValidityAndValidator() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 21, Map.of()),
                designed("xieshan", 15, 21, solidRoofParams(Map.of("roof_height", 6)), List.of())));
        assertFalse(res.isEmpty(), "XIESHAN must compile: " + AssemblyCompileDiagnostics.get());
        var topo = RoofCompositionAudit.lastTopology("roof");
        var vr = RoofTopologyValidator.validate(topo);
        assertTrue(vr.valid(), "XIESHAN topology must pass RoofTopologyValidator (zero nonexistent face_slope_a/b): " + vr.summary());
        assertFalse(topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).isEmpty());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());

        recordC31("CI07_xieshan_face_ref_validity", res, "roof", vr, Map.of());
    }

    // ── CI08 — Unequal-height even-span CROSS_GABLE with Power(2.0) nonlinear valley ────────────

    @Test void ci08_unequalEvenCrossGableNonlinearValley() {
        var prof = RoofProfile.parse(Map.of("roof_slope_profile", "power", "roof_profile_exponent", 2.0));
        // Even span 16x16, height=8, secondary_height=5, nonlinear Power(2.0) profile!
        var surf = ResolvedRoofSurface.fromRoof("cg_even", "h1", RoofTypeKind.CROSS_GABLE,
                0, 4, 0, 16, 16, 8, 0, true, 5, prof, RoofCornerLift.BoundField.ZERO, null);
        var topoOpt = CompositeRoofTopologyExtractor.extractUnbound(
                "cg_even", "h1", RoofTypeKind.CROSS_GABLE, 0, 4, 0, 16, 16, 8, 0, true, 5, prof, null, false);
        assertTrue(topoOpt.isPresent());
        var topo = topoOpt.get();
        var vr = RoofTopologyValidator.validate(topo, List.of(surf));
        assertTrue(vr.valid(), "even-span nonlinear CROSS_GABLE must pass validator: " + vr.summary());

        // Verify valley interior points curve away from straight XZ chord and match fPrimary == fSecondary!
        var valleys = topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY);
        assertEquals(4, valleys.size());
        double maxHeightErr = 0.0;
        for (var v : valleys) {
            for (var pt : v.continuousCurve()) {
                double sy = surf.evaluateHeight(pt.x(), pt.z());
                maxHeightErr = Math.max(maxHeightErr, Math.abs(sy - pt.y()));
            }
        }
        assertTrue(maxHeightErr <= 0.05, "curved valley points must lie on continuous surface; maxErr=" + maxHeightErr);

        recordC31("CI08_unequal_even_cross_gable_nonlinear", null, null, vr,
                Map.of("maxValleyHeightErr", maxHeightErr, "topology", topo.toEvidenceMap()));
    }

    // ── CI09 — L-HIP all 4 cutout orientations (NE/NW/SE/SW) + overhang ─────────────────────────

    @Test void ci09_lHipAllFourCutoutOrientationsWithOverhang() {
        Map<String, Object> perCorner = new LinkedHashMap<>();
        for (String corner : List.of("NE", "NW", "SE", "SW")) {
            RoofCompositionAudit.clear();
            AssemblyCompileDiagnostics.clear();
            var shape = Map.<String, Object>of("plan_type", "l-shape", "l_cut", 5, "l_corner", corner);
            var params = new LinkedHashMap<String, Object>(shape);
            params.putAll(Map.of("roof_height", 6, "overhang", 1));
            var res = compile(plan(new Vec3i(0, 0, 0), body(16, 18, shape), designed("hip", 16, 18, params, List.of())));
            assertFalse(res.isEmpty(), "L-HIP corner=" + corner + " must compile: " + AssemblyCompileDiagnostics.get());
            var topo = RoofCompositionAudit.lastTopology("roof");
            var surf = RoofCompositionAudit.lastResolvedSurface("roof");
            assertNotNull(surf, "L-HIP must record ResolvedRoofSurface for " + corner);
            var vr = RoofTopologyValidator.validate(topo, List.of(surf));
            assertTrue(vr.valid(), "L-HIP corner=" + corner + " failed validator: " + vr.summary());
            assertEquals(1, topo.edgesOfKind(RoofTopology.EdgeKind.VALLEY).size(), "L-HIP must have 1 concave valley");
            perCorner.put(corner, Map.of("valid", vr.valid(), "edges", topo.edges().size(), "vertices", topo.vertices().size()));
        }
        recordC31("CI09_lhip_four_orientations_overhang", null, null,
                new RoofTopologyValidator.ValidationResult(true, List.of()), Map.of("orientations", perCorner));
    }

    // ── CI10 — Off-center courtyard with unequal wing widths ────────────────────────────────────

    @Test void ci10_offCenterCourtyardUnequalWings() {
        // 20x18 footprint with off-center hole [4..10] x [3..9]: west wing=4, east wing=9, north wing=3, south wing=8!
        Set<Long> hole = new LinkedHashSet<>();
        for (int x = 4; x <= 10; x++) for (int z = 3; z <= 9; z++) hole.add(MassBooleanComposition.pack2(x, z));
        Set<Long> outer = new LinkedHashSet<>();
        for (int x = 0; x < 20; x++) for (int z = 0; z < 18; z++) {
            long k = MassBooleanComposition.pack2(x, z);
            if (!hole.contains(k)) outer.add(k);
        }
        var mask = ComponentFootprintMask.from(null,
                Map.of("roof_region_mask", outer, "roof_opening_mask", hole), 20, 18);

        var surf = ResolvedRoofSurface.fromRoof("cy_off", "h1", RoofTypeKind.HIP,
                0, 4, 0, 22, 20, 6, 1, true, 6, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, mask);
        var topoOpt = CompositeRoofTopologyExtractor.extractUnbound(
                "cy_off", "h1", RoofTypeKind.HIP, 0, 4, 0, 22, 20, 6, 1, true, 6, RoofProfile.LINEAR, mask, false);
        assertTrue(topoOpt.isPresent(), "off-center courtyard must extract topology");
        var topo = topoOpt.get();
        var vr = RoofTopologyValidator.validate(topo, List.of(surf));
        assertTrue(vr.valid(), "off-center courtyard must pass validator: " + vr.summary());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.INNER_EAVE).size());

        recordC31("CI10_offcenter_courtyard_unequal_wings", null, null, vr,
                Map.of("topology", topo.toEvidenceMap()));
    }

    // ── CI11 — Ridge component execution: missing target_edges diagnostic, closed ring terminal
    //           rejection, and physical vs visual connectivity separation ─────────────────────────

    @Test void ci11_ridgeComponentStrictTargetAndConnectivitySeparation() {
        // 1. Missing explicit target_edges ID in strict mode must fail transparently with E_ROOF_COMPONENT_UNATTACHABLE!
        var missingRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 5,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:deepslate_tile_wall",
                                "target_edges", List.of("nonexistent_edge_999"), "strict_attachment", true)))),
                        List.of())));
        assertTrue(missingRes.isEmpty(), "unknown explicit target_edges in strict mode must fail");
        assertNotNull(AssemblyCompileDiagnostics.get());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // 2. Closed courtyard ring MUST NOT place ridge_terminal on ring JUNCTION corners!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofRidgeComponentExecutor.clearAudit();
        var cyShape = Map.<String, Object>of("plan_type", "courtyard", "courtyard_size", 6);
        var cyParams = new LinkedHashMap<String, Object>(cyShape);
        cyParams.putAll(Map.of("roof_height", 5,
                "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:polished_blackstone",
                        "strict_attachment", true))));
        var cyRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(18, 18, cyShape),
                designed("hip", 18, 18, cyParams, List.of())));
        assertTrue(cyRes.isEmpty(), "ridge_terminal on closed courtyard ring in strict mode must fail (no open terminals)");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // 3. Separate physicalConnectedComponents (6-neighbor positive area) vs visualConnectedComponents (diagonal hip).
        var diagA = new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:polished_blackstone");
        var diagB = new BlockPatch(BlockPatch.PLACE, 1, 5, 1, "minecraft:polished_blackstone");
        var conn = RoofRidgeComponentExecutor.inspectConnectivity(List.of(diagA, diagB));
        assertEquals(2, conn.physicalConnectedComponents(), "diagonal-only voxels are 2 physical components");
        assertEquals(1, conn.visualConnectedComponents(), "same-Y diagonal voxels are 1 visual component");
        assertEquals(0, conn.faceConnectedEdges());
        assertEquals(1, conn.diagonalSameYEdges());

        recordC31("CI11_ridge_target_diagnostics_and_connectivity", null, null,
                new RoofTopologyValidator.ValidationResult(true, List.of()),
                Map.of("missingTargetBlocked", true, "closedRingTerminalBlocked", true,
                        "diagonalConnectivity", conn.toMap()));
    }

    // ── CI12 — Decor ownership isolation: ridge decor never pollutes primary roof ────────────────

    @Test void ci12_decorOwnershipIsolation() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 5,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_blackstone",
                                "placement_mode", "continuous", "strict_attachment", true)))),
                        List.of())));
        assertFalse(res.isEmpty(), "gable with ridge_crest must compile");
        var fs = RoofCompositionAudit.lastFinalState();
        assertNotNull(fs);
        long ridgeDecorCount = fs.writerTypes().values().stream()
                .filter(w -> RoofRidgeComponentExecutor.WRITER_TYPE.equals(w)).count();
        long primaryRoofCount = fs.writerTypes().values().stream()
                .filter(w -> "ROOF".equals(w)).count();
        assertTrue(ridgeDecorCount > 0, "ridge decor must be tracked under ROOF_RIDGE_COMPONENT writerType");
        assertTrue(primaryRoofCount > 0, "primary roof must remain tracked under ROOF writerType");
        var vr = RoofTopologyValidator.validate(RoofCompositionAudit.lastTopology("roof"));
        assertTrue(vr.valid());

        recordC31("CI12_decor_ownership_isolation", res, "roof", vr,
                Map.of("ridgeDecorVoxels", ridgeDecorCount, "primaryRoofVoxels", primaryRoofCount));
    }

    // ── Task 7 — Performance Benchmarks (32x32, 128x128, 256x256, 3-roof) ───────────────────────

    @Test void task7_performanceBenchmarksAndSamplingBudget() {
        Map<String, Object> bench = new LinkedHashMap<>();
        for (int size : new int[]{32, 128, 256}) {
            var sA = ResolvedRoofSurface.fromRoof("bA_" + size, "hA", RoofTypeKind.GABLE,
                    0, 4, 0, size, size, 12, 0, true, 12, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
            var tA = RoofTopologyExtractor.extract("bA_" + size, "hA", RoofTypeKind.GABLE,
                    0, 4, 0, size, size, 12, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
            var sB = ResolvedRoofSurface.fromRoof("bB_" + size, "hB", RoofTypeKind.GABLE,
                    0, 4, 0, size, size, 12, 0, false, 12, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
            var tB = RoofTopologyExtractor.extract("bB_" + size, "hB", RoofTypeKind.GABLE,
                    0, 4, 0, size, size, 12, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
            var solved = CompositeRoofIntersectionSolver.solvePair(sA, tA, sB, tB);
            assertValidTopology(solved.mergedNetwork(), "bench_" + size);
            assertTrue(solved.telemetry().gridSamples() <= CompositeRoofIntersectionSolver.MAX_INTERSECTION_GRID_CELLS * 2,
                    "grid samples must obey sampling budget cap for size=" + size);
            if (size >= 128) {
                assertTrue(solved.telemetry().budgetAdapted(), "size=" + size + " must trigger adaptive budget step");
            }
            bench.put(size + "x" + size, solved.telemetry().toMap());
        }
        EVIDENCE.put("TASK7_performance_benchmarks", bench);
    }
}
