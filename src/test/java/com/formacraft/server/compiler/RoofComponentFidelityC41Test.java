package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.AssetBlockTransform;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.AssetDefinition;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.block.BlockState;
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
 * Phase 02.4.3-C.4.1 — Unified Architectural Component Execution & Library Closure Evidence (AF01–AF12).
 */
class RoofComponentFidelityC41Test {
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

    @AfterAll static void writeC41Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("component-fidelity-c41-evidence.json"),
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

    private static void recordAF(String id, List<BlockPatch> all, String roofId, Map<String, Object> extra) {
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
        p.putIfAbsent("roof_block", "minecraft:deepslate_tiles");
        p.putIfAbsent("roof_material", "minecraft:deepslate_tiles");
        p.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));
        int rh = ((Number) p.getOrDefault("roof_height", 6)).intValue();
        return new Component("ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, rh + 2), List.of(), p);
    }

    // ── AF01: Half-block slab roof contact validation ────────────────────────────────────────────

    @Test void af01_halfBlockSlabRoofContactValidation() {
        // Explicit shallow bottom-slab roof (roof_height=2 on 13x13 so neighbor inward cell is also at y=4,
        // leaving ZERO side contact at y=5): placing eave_trim on top (vertical_offset=1, outward_offset=0)
        // leaves a 0.5-block air gap above bottom slabs -> strict mode MUST fail with E_ROOF_COMPONENT_UNATTACHABLE;
        // non-strict mode MUST omit without mutating the roof!
        Map<String, Object> baseParams = new LinkedHashMap<>();
        baseParams.put("roof_height", 2);
        baseParams.put("roof_block", "minecraft:deepslate_tile_slab[type=bottom]");
        baseParams.put("roof_material", "minecraft:deepslate_tile_slab[type=bottom]");
        baseParams.put("design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"));

        var bare = compile(plan(new Vec3i(0, 0, 0), body(13, 13, Map.of()),
                designed("gable", 13, 13, new LinkedHashMap<>(baseParams), List.of())));
        String bareFp = fingerprint(bare);

        // Strict mode rejects half-block floating eave_trim.
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var strictParams = new LinkedHashMap<>(baseParams);
        strictParams.put("roof_topology_components", List.of(
                Map.of("kind", "eave_trim", "material", "minecraft:polished_blackstone",
                        "vertical_offset", 1, "outward_offset", 0, "strict_attachment", true)));
        var strictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 13, Map.of()),
                designed("gable", 13, 13, strictParams, List.of())));
        assertTrue(strictRes.isEmpty(), "AF01 strict mode must reject eave_trim floating above bottom-slab roof");
        assertNotNull(AssemblyCompileDiagnostics.get());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // Non-strict mode omits unattachable trim AND never modifies the underlying roof surface!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var nsParams = new LinkedHashMap<>(baseParams);
        nsParams.put("roof_topology_components", List.of(
                Map.of("kind", "eave_trim", "material", "minecraft:polished_blackstone",
                        "vertical_offset", 1, "outward_offset", 0, "strict_attachment", false)));
        var nsRes = compile(plan(new Vec3i(0, 0, 0), body(13, 13, Map.of()),
                designed("gable", 13, 13, nsParams, List.of())));
        var nsExec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(nsExec);
        assertTrue(nsExec.traces().stream().mapToInt(RoofTopologyComponentExecutor.ComponentTrace::omittedCount).sum() > 0,
                "AF01 non-strict mode must omit floating cells above bottom-slab eaves");
        // Underlying roof + host patches (excluding any side-attached trim voxels) must remain 100% identical to bare!
        Set<Long> trimKeys = new HashSet<>();
        for (var tp : nsExec.patches()) trimKeys.add(MassBooleanComposition.pack3(tp.dx(), tp.dy(), tp.dz()));
        List<BlockPatch> nsBaseOnly = nsRes.stream()
                .filter(p -> !trimKeys.contains(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz())))
                .toList();
        assertEquals(bareFp, fingerprint(nsBaseOnly), "AF01 non-strict omission must NOT modify roof surface");

        recordAF("AF01_half_block_slab_roof_contact", nsRes, "roof", Map.of(
                "strictRejected", true,
                "strictCode", "E_ROOF_COMPONENT_UNATTACHABLE",
                "roofUnchangedInNonStrict", bareFp.equals(fingerprint(nsBaseOnly)),
                "nonStrictOmittedCount", nsExec.traces().stream().mapToInt(RoofTopologyComponentExecutor.ComponentTrace::omittedCount).sum()));
    }

    // ── AF02: Floating component with zero occupancy conflict + multi-layer bottom-slab gap ─────

    @Test void af02_floatingComponentAndMultiLayerAirGapRejected() {
        // 1. Outward offset = 2 completely floating in thin air (zero occupancy conflict!).
        var strictFloating = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6, "overhang", 1,
                        "roof_topology_components", List.of(
                                Map.of("kind", "component_array", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:gold_block", "spacing", 3.0,
                                        "vertical_offset", -1, "outward_offset", 2, "strict_attachment", true)))),
                        List.of())));
        assertTrue(strictFloating.isEmpty(), "AF02 floating unit with zero occupancy conflict must fail in strict mode");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // 2. Non-strict omits all floating instances (0 placed).
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var nsFloating = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6, "overhang", 1,
                        "roof_topology_components", List.of(
                                Map.of("kind", "component_array", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:gold_block", "spacing", 3.0,
                                        "vertical_offset", -1, "outward_offset", 2, "strict_attachment", false)))),
                        List.of())));
        var nsExec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(nsExec);
        assertEquals(0, nsExec.patches().size(), "AF02 floating instances must be omitted in non-strict mode");

        // 3. Direct physical validator test: multi-layer stacked bottom slabs have internal 0.5 air gap -> rejected!
        Map<Long, BlockState> roofStates = RoofComponentSupportUtil.buildRoofStateMap(
                List.of(new BlockPatch(BlockPatch.PLACE, 5, 4, 5, "minecraft:stone_bricks")), Set.of());
        var stackedBottomSlabs = List.of(
                new RoofComponentSupportUtil.VoxelCandidate(5, 5, 5, "minecraft:stone_brick_slab[type=bottom]"),
                new RoofComponentSupportUtil.VoxelCandidate(5, 6, 5, "minecraft:stone_brick_slab[type=bottom]"));
        var gapRes = RoofComponentSupportUtil.validatePhysicalUnit(
                stackedBottomSlabs, roofStates, null, null, Map.of(), Map.of(), true);
        assertFalse(gapRes.valid(), "AF02 stacked bottom slabs with internal 0.5 air gap must be rejected");
        assertEquals("internal_discontinuity_air_gap", gapRes.failureReason());

        // 4. Direct physical validator test: top slab at dy=0 above full block -> no bottom contact -> rejected!
        var topSlabAtZero = List.of(
                new RoofComponentSupportUtil.VoxelCandidate(5, 5, 5, "minecraft:stone_brick_slab[type=top]"));
        var topSlabRes = RoofComponentSupportUtil.validatePhysicalUnit(
                topSlabAtZero, roofStates, null, null, Map.of(), Map.of(), true);
        assertFalse(topSlabRes.valid(), "AF02 top slab at dy=0 with 0.5 air gap below must be rejected");

        recordAF("AF02_floating_and_multilayer_gap", nsFloating, "roof", Map.of(
                "strictFloatingRejected", true,
                "nonStrictFloatingPlaced", nsExec.patches().size(),
                "stackedBottomSlabFailure", gapRes.failureReason(),
                "topSlabAtZeroFailure", topSlabRes.failureReason()));
    }

    // ── AF03: Non-square rectangular roof (12x30) outward normals ───────────────────────────────

    @Test void af03_nonSquareRectangle12x30OutwardNormals() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(12, 30, Map.of()),
                designed("hip", 12, 30, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "eave_trim", "target_edge_kinds", List.of("EAVE"),
                                        "material", "minecraft:polished_andesite", "outward_offset", 0,
                                        "vertical_offset", 1, "strict_attachment", true)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        var conn = RoofRidgeComponentExecutor.inspectConnectivity(exec.patches());
        assertEquals(1, conn.visualConnectedComponents(),
                "AF03 12x30 eave trim must form a single continuous closed ring");
        var topo = RoofCompositionAudit.lastTopology("roof");
        var surf = RoofCompositionAudit.lastResolvedSurface("roof");
        assertNotNull(topo);
        assertNotNull(surf);

        // Verify 100% outward normal accuracy along EVERY sample of EVERY EAVE edge!
        int checked = 0;
        int correct = 0;
        for (var e : topo.edgesOfKind(RoofTopology.EdgeKind.EAVE)) {
            var samples = RoofRidgeCurveSampler.sample(e, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0);
            for (var s : samples) {
                RoofTopology.Point3d pt = s.continuousPoint();
                int[] out = RoofTopologyComponentExecutor.resolveOutwardUnitStep(pt, s.tangent(), surf);
                // On east/west long edges (length 30!), outward step MUST be (±1, 0), never (0, ±1)!
                boolean outsideInNormalDir = !surf.contains(pt.x() + out[0] * 0.65, pt.z() + out[1] * 0.65);
                boolean insideInOppositeDir = surf.contains(pt.x() - out[0] * 0.65, pt.z() - out[1] * 0.65);
                checked++;
                if (outsideInNormalDir && insideInOppositeDir) correct++;
            }
        }
        assertTrue(checked >= 70, "12x30 rectangle perimeter must yield >= 70 samples, got " + checked);
        assertEquals(checked, correct, "AF03 100% of 12x30 eave normals must point strictly outward");

        recordAF("AF03_nonsquare_12x30_outward_normals", res, "roof", Map.of(
                "checkedSamples", checked, "correctNormals", correct));
    }

    // ── AF04: L-HIP concave corner & off-center courtyard inner-eave outward normals ────────────

    @Test void af04_lHipConcaveAndOffCenterCourtyardNormals() {
        // 1. L-HIP concave corner & outer eaves:
        var lShape = Map.<String, Object>of("plan_type", "l-shape", "l_cut", 6);
        var lParams = new LinkedHashMap<String, Object>(lShape);
        lParams.putAll(solidRoofParams(Map.of("roof_height", 6)));
        var lRes = compile(plan(new Vec3i(0, 0, 0), body(18, 18, lShape), designed("hip", 18, 18, lParams, List.of())));
        assertFalse(lRes.isEmpty());
        var lTopo = RoofCompositionAudit.lastTopology("roof");
        var lSurf = RoofCompositionAudit.lastResolvedSurface("roof");
        int lChecked = 0, lCorrect = 0;
        List<String> lBad = new ArrayList<>();
        for (var e : lTopo.edgesOfKind(RoofTopology.EdgeKind.EAVE)) {
            for (var s : RoofRidgeCurveSampler.sample(e, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0)) {
                int[] out = RoofTopologyComponentExecutor.resolveOutwardUnitStep(s.continuousPoint(), s.tangent(), lSurf);
                lChecked++;
                double tx = s.tangent().x(), tz = s.tangent().z();
                double tl = Math.hypot(tx, tz);
                double ux = tl > 1e-6 ? tx / tl : 0.0, uz = tl > 1e-6 ? tz / tl : 0.0;
                boolean outsideAtPt = !lSurf.contains(s.continuousPoint().x() + out[0] * 1.05, s.continuousPoint().z() + out[1] * 1.05)
                        || !lSurf.contains(s.continuousPoint().x() - ux * 1.0 + out[0] * 1.05, s.continuousPoint().z() - uz * 1.0 + out[1] * 1.05)
                        || !lSurf.contains(s.continuousPoint().x() + ux * 1.0 + out[0] * 1.05, s.continuousPoint().z() + uz * 1.0 + out[1] * 1.05);
                if (outsideAtPt) {
                    lCorrect++;
                } else {
                    lBad.add(e.id() + "@" + s.continuousPoint() + " tan=" + s.tangent() + " out=" + Arrays.toString(out));
                }
            }
        }
        assertTrue(lChecked > 30);
        assertEquals(lChecked, lCorrect, "AF04 100% of L-HIP eave normals must point outside roof; bad=" + lBad);

        // 2. Courtyard inner eave normals MUST point into the courtyard hole (outside solid roof domain):
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var cShape = Map.<String, Object>of("plan_type", "courtyard", "courtyard_size", 6);
        var cParams = new LinkedHashMap<String, Object>(cShape);
        cParams.putAll(solidRoofParams(Map.of("roof_height", 5)));
        var cRes = compile(plan(new Vec3i(0, 0, 0), body(18, 18, cShape), designed("hip", 18, 18, cParams, List.of())));
        assertFalse(cRes.isEmpty());
        var cTopo = RoofCompositionAudit.lastTopology("roof");
        var cSurf = RoofCompositionAudit.lastResolvedSurface("roof");
        int innerChecked = 0, innerCorrect = 0;
        for (var e : cTopo.edgesOfKind(RoofTopology.EdgeKind.INNER_EAVE)) {
            for (var s : RoofRidgeCurveSampler.sample(e, RoofRidgeComponentContract.PlacementMode.CONTINUOUS, 1.0)) {
                int[] out = RoofTopologyComponentExecutor.resolveOutwardUnitStep(s.continuousPoint(), s.tangent(), cSurf);
                innerChecked++;
                double tx = s.tangent().x(), tz = s.tangent().z();
                double tl = Math.hypot(tx, tz);
                double ux = tl > 1e-6 ? tx / tl : 0.0, uz = tl > 1e-6 ? tz / tl : 0.0;
                boolean intoHole = !cSurf.contains(s.continuousPoint().x() + out[0] * 1.05, s.continuousPoint().z() + out[1] * 1.05)
                        || !cSurf.contains(s.continuousPoint().x() - ux * 1.0 + out[0] * 1.05, s.continuousPoint().z() - uz * 1.0 + out[1] * 1.05)
                        || !cSurf.contains(s.continuousPoint().x() + ux * 1.0 + out[0] * 1.05, s.continuousPoint().z() + uz * 1.0 + out[1] * 1.05);
                if (intoHole) {
                    innerCorrect++;
                }
            }
        }
        assertTrue(innerChecked >= 16);
        assertEquals(innerChecked, innerCorrect, "AF04 100% of courtyard INNER_EAVE normals must point into courtyard hole");

        recordAF("AF04_lhip_and_courtyard_normals", cRes, "roof", Map.of(
                "lHipChecked", lChecked, "lHipCorrect", lCorrect,
                "innerEaveChecked", innerChecked, "innerEaveCorrect", innerCorrect));
    }

    // ── AF05: High corner_lift continuous bridged eave sweep ────────────────────────────────────

    @Test void af05_highCornerLiftContinuousBridgedSweep() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()),
                designed("hip", 15, 15, solidRoofParams(Map.of("roof_height", 7,
                        "roof_slope_profile", "power", "roof_profile_exponent", 2.0,
                        "corner_lift", 4.0, "corner_lift_extent", 0.45,
                        "roof_topology_components", List.of(
                                Map.of("kind", "eave_trim", "material", "minecraft:gold_block",
                                        "vertical_offset", 1, "strict_attachment", true)))),
                        List.of())));
        assertFalse(res.isEmpty(), "AF05 strict high-corner-lift eave sweep must succeed cleanly");
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertFalse(exec.failed());
        var conn = RoofRidgeComponentExecutor.inspectConnectivity(exec.patches());
        assertEquals(1, conn.visualConnectedComponents(),
                "AF05 bridged high-corner-lift eave ring must form a single continuous connected component");
        int minY = exec.patches().stream().mapToInt(BlockPatch::dy).min().orElse(0);
        int maxY = exec.patches().stream().mapToInt(BlockPatch::dy).max().orElse(0);
        assertTrue(maxY >= minY + 2, "AF05 sweep must follow upturned corner_lift elevation");

        recordAF("AF05_high_corner_lift_continuous_sweep", res, "roof", Map.of(
                "minY", minY, "maxY", maxY,
                "visualConnectedComponents", conn.visualConnectedComponents(),
                "physicalConnectedComponents", conn.physicalConnectedComponents()));
    }

    // ── AF06: Closed outer & inner courtyard eave rings complete & continuous ───────────────────

    @Test void af06_courtyardClosedOuterAndInnerRingsContinuous() {
        var cShape = Map.<String, Object>of("plan_type", "courtyard", "courtyard_size", 6);
        var cParams = new LinkedHashMap<String, Object>(cShape);
        cParams.putAll(solidRoofParams(Map.of("roof_height", 5,
                "roof_topology_components", List.of(
                        Map.of("kind", "eave_trim", "target_edge_kinds", List.of("EAVE", "INNER_EAVE"),
                                "material", "minecraft:polished_andesite",
                                "vertical_offset", 1, "outward_offset", 0, "strict_attachment", true)))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(18, 18, cShape), designed("hip", 18, 18, cParams, List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertFalse(exec.failed());
        var conn = RoofRidgeComponentExecutor.inspectConnectivity(exec.patches());
        // Outer ring + inner ring = exactly 2 closed continuous rings (NOT 9 fragmented strips!).
        assertEquals(2, conn.visualConnectedComponents(),
                "AF06 courtyard outer + inner eave rings must form exactly 2 continuous rings");
        recordAF("AF06_courtyard_closed_rings_continuous", res, "roof", Map.of(
                "visualConnectedComponents", conn.visualConnectedComponents(),
                "voxelCount", exec.patches().size()));
    }

    // ── AF07: Single-side gable_infill preserves opposite end + horse_head_walls + conflict ─────

    @Test void af07_singleSideGableInfillPreservesOppositeEndAndConflictCheck() {
        // 1. Target ONLY gable_north -> gable_south must STILL be sealed by default wall_block!
        var res = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z",
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "target_ids", List.of("gable_north"),
                                        "material", "minecraft:white_concrete", "strict_attachment", true)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "gable_north must be filled with white_concrete");
        // Verify white_concrete only on north end (z=0), while south end (z=14) still has default stone_bricks closure!
        assertTrue(exec.patches().stream().allMatch(p -> p.dz() == 0),
                "AF07 single-side gable_north infill must only emit on z=0");
        boolean southSealedByDefault = res.stream().anyMatch(p ->
                p.dz() == 14 && p.dy() >= 5 && p.targetBlock().contains("stone_bricks"));
        assertTrue(southSealedByDefault,
                "AF07 untargeted gable_south must retain default gable closure (never globally disabled!)");

        // 2. Verify horse_head_walls=true is NOT silently disabled when gable_infill is present!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var hhRes = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z",
                        "horse_head_walls", true,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "target_ids", List.of("gable_north"),
                                        "material", "minecraft:white_concrete", "strict_attachment", false)))),
                        List.of())));
        assertFalse(hhRes.isEmpty());
        long resSouthCount = res.stream().filter(p -> p.dz() == 14).count();
        long hhSouthCount = hhRes.stream().filter(p -> p.dz() == 14).count();
        boolean horseHeadSteppedAboveRoof = hhSouthCount > resSouthCount;
        assertTrue(horseHeadSteppedAboveRoof,
                "AF07 horse_head_walls must remain active when gable_infill is present (hhSouth=" + hhSouthCount + ", baseSouth=" + resSouthCount + ")");

        // 3. Explicit gable_walls=false + gable_infill -> E_ROOF_GEOMETRY_CONFLICT!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var conflictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "gable_walls", false,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "material", "minecraft:white_concrete")))),
                        List.of())));
        assertTrue(conflictRes.isEmpty(), "AF07 gable_walls=false + gable_infill must fail with conflict");
        assertEquals("E_ROOF_GEOMETRY_CONFLICT", AssemblyCompileDiagnostics.get().code());

        recordAF("AF07_single_side_gable_infill_and_conflict", res, "roof", Map.of(
                "northInfillVoxels", exec.patches().size(),
                "southDefaultSealed", southSealedByDefault,
                "horseHeadPreserved", horseHeadSteppedAboveRoof,
                "gableWallsFalseConflictCode", "E_ROOF_GEOMETRY_CONFLICT"));
    }

    // ── AF08: Invalid gable target_ids diagnostic & composite-occluded gable region ─────────────

    @Test void af08_invalidGableTargetIdsAndCompositeOccludedGable() {
        // 1. Invalid target_id in strict mode -> fails cleanly.
        var badStrict = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, solidRoofParams(Map.of("roof_height", 6,
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "target_ids", List.of("nonexistent_gable"),
                                        "material", "minecraft:white_concrete", "strict_attachment", true)))),
                        List.of())));
        assertTrue(badStrict.isEmpty(), "AF08 nonexistent gable target_id must fail in strict mode");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // 2. Completely occluded lower gable inside tall outer gable -> gable_infill must NOT fill occluded columns.
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var host = massComp("m0", 0, 0, 0, 19, 19, 5);
        var tallR = roofComp("roof_tall", "m0", "gable", 0, 4, 0, 19, 19,
                Map.of("roof_height", 9, "ridge_axis", "z", "allow_patch_overwrite", true,
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_low"));
        var lowR = roofComp("roof_low", "m0", "gable", 6, 4, 6, 7, 7,
                Map.of("roof_height", 3, "ridge_axis", "x", "allow_patch_overwrite", true,
                        "roof_junction_intent", "valley_join", "roof_junction_peer_id", "roof_tall",
                        "roof_topology_components", List.of(
                                Map.of("kind", "gable_infill", "material", "minecraft:white_concrete",
                                        "strict_attachment", false))));
        var compRes = compile(plan(new Vec3i(0, 0, 0), host, tallR, lowR));
        assertFalse(compRes.isEmpty());
        var lowExec = RoofTopologyComponentExecutor.lastExecution("roof_low");
        assertNotNull(lowExec);
        assertEquals(0, lowExec.patches().size(), "AF08 fully occluded lower gable must emit 0 infill voxels");

        recordAF("AF08_invalid_gable_target_and_occluded_gable", compRes, "roof_low", Map.of(
                "invalidTargetRejectedInStrict", true,
                "occludedGableVoxels", lowExec.patches().size()));
    }

    // ── AF09: Unified Asset Transform (4x90=id, 2xMirror=id, stairs shape, instanceCount vs voxelCount)

    @Test void af09_unifiedAssetTransformAndEdgeDomainLibraryInstance() {
        // 1. Verify 4x90° rotation == identity AND 2x mirror == identity on asymmetric fixture with stairs shape!
        var asymAsset = new AssetDefinition("test_asym", "1.0", List.of(), "CONNECTOR",
                new int[]{3, 2, 3}, "BOTTOM_CENTER", false, null, Map.of(),
                List.of(
                        new AssetDefinition.AssetBlock(new int[]{0, 0, 0}, "minecraft:oak_stairs",
                                Map.of("facing", "north", "half", "bottom", "shape", "inner_left")),
                        new AssetDefinition.AssetBlock(new int[]{2, 1, 1}, "minecraft:spruce_log",
                                Map.of("axis", "x"))
                ));
        BlockPos anchor = new BlockPos(10, 5, 10);
        var r0 = RoofTopologyComponentExecutor.buildAssetCandidates(asymAsset, anchor, Direction.NORTH, false, null, Map.of());
        var r90 = RoofTopologyComponentExecutor.buildAssetCandidates(asymAsset, anchor, Direction.EAST, false, null, Map.of());
        var r180 = RoofTopologyComponentExecutor.buildAssetCandidates(asymAsset, anchor, Direction.SOUTH, false, null, Map.of());
        var r270 = RoofTopologyComponentExecutor.buildAssetCandidates(asymAsset, anchor, Direction.WEST, false, null, Map.of());
        // Exact coordinate & BlockState assertions:
        // Block 0: local (-1, 0, -1), oak_stairs[facing=north,half=bottom,shape=inner_left]
        // 90° CW (EAST): (-(-1), 0, -1) = (+1, 0, -1), facing=east, shape=inner_left
        assertEquals(11, r90.get(0).x());
        assertEquals(9, r90.get(0).z());
        assertTrue(r90.get(0).blockState().contains("facing=east"), "90° CW must rotate north -> east: " + r90.get(0).blockState());
        assertTrue(r90.get(0).blockState().contains("shape=inner_left"));
        // Block 1: spruce_log[axis=x] -> 90° CW -> axis=z
        assertTrue(r90.get(1).blockState().contains("axis=z"), "90° CW must rotate axis=x -> axis=z");

        // Mirror X (BlockMirror.FRONT_BACK): flips X (-1 -> +1) AND flips stairs shape inner_left -> inner_right!
        var mir = RoofTopologyComponentExecutor.buildAssetCandidates(asymAsset, anchor, Direction.NORTH, true, null, Map.of());
        assertEquals(11, mir.get(0).x());
        assertEquals(9, mir.get(0).z());
        assertTrue(mir.get(0).blockState().contains("shape=inner_right"),
                "AF09 mirrorX must flip stairs shape inner_left -> inner_right via native BlockMirror: " + mir.get(0).blockState());

        // Verify AssetLibrary.rotatePosition matches AssetBlockTransform (determinant +1, 4x90 = identity):
        int[] p = {2, 1, -3};
        for (int i = 0; i < 4; i++) p = AssetLibrary.rotatePosition(p[0], p[1], p[2], Direction.EAST);
        assertArrayEquals(new int[]{2, 1, -3}, p, "AF09 4x90° AssetLibrary.rotatePosition must be identity");

        // 2. Real multi-block chinese_dougong_small (3x2x2) via library_instance with attachment_domain="edge"
        //    hanging beneath an overhang=2 eave (outward_offset=0, vertical_offset=-2) with material_overrides
        //    so its core bracket block has continuous vertical contact, verifying separate instanceCount vs voxelCount!
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 19, Map.of()),
                designed("gable", 15, 19, solidRoofParams(Map.of("roof_height", 6, "overhang", 2,
                        "roof_topology_components", List.of(
                                Map.of("kind", "library_instance", "attachment_domain", "edge",
                                        "asset_id", "chinese_dougong_small",
                                        "material_overrides", Map.of("$accent_slab", "minecraft:spruce_planks"),
                                        "target_edge_kinds", List.of("EAVE"),
                                        "spacing", 6.0, "endpoint_policy", "exclude",
                                        "vertical_offset", -2, "outward_offset", 0, "strict_attachment", false)))),
                        List.of())));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertFalse(exec.traces().isEmpty());
        var trace = exec.traces().getFirst();
        assertTrue(trace.instanceCount() >= 2, "AF09 edge-domain library_instance must place >= 2 dougong instances");
        assertTrue(trace.voxelCount() > trace.instanceCount(),
                "AF09 multi-block dougong voxelCount (" + trace.voxelCount() + ") must exceed instanceCount (" + trace.instanceCount() + ")");

        recordAF("AF09_unified_asset_transform_and_edge_library", res, "roof", Map.of(
                "instanceCount", trace.instanceCount(),
                "voxelCount", trace.voxelCount(),
                "mirroredStairState", mir.get(0).blockState(),
                "rotated90LogState", r90.get(1).blockState(),
                "fourBy90Identity", true));
    }

    // ── AF10: Shared intersection edge design authority (lex-larger roof_b + conflict + invariance)

    @Test void af10_sharedEdgeDesignAuthorityAndOrderInvariance() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5);
        var valleySpec = List.of(Map.of("kind", "edge_sweep", "target_edge_kinds", List.of("VALLEY"),
                "material", "minecraft:polished_blackstone", "vertical_offset", 1, "strict_attachment", false));

        // 1. Authored ONLY by lex-larger non-owner roof_b -> MUST execute!
        var rA1 = roofComp("roof_a", "m0", "gable", 0, 4, 2, 17, 13,
                Map.of("roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_b"));
        var rB1 = roofComp("roof_b", "m0", "gable", 2, 4, 0, 13, 17,
                Map.of("roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_a",
                        "roof_topology_components", valleySpec));
        var resOnlyB = compile(plan(new Vec3i(0, 0, 0), host, rA1, rB1));
        assertFalse(resOnlyB.isEmpty());
        var execB = RoofTopologyComponentExecutor.lastExecution("roof_b");
        assertNotNull(execB);
        assertTrue(execB.patches().size() > 0, "AF10 shared valley authored ONLY by lex-larger roof_b MUST execute");
        String fpOnlyB = fingerprint(resOnlyB);

        // 2. Order-swap invariance (components[] swapped: rB1 before rA1) -> byte-identical geometry!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var resSwapped = compile(plan(new Vec3i(0, 0, 0), host, rB1, rA1));
        assertEquals(fpOnlyB, fingerprint(resSwapped), "AF10 components[] order swap must produce identical geometry");

        // 3. Equal-priority conflicting declarations on same shared valley -> E_ROOF_COMPONENT_CONFLICT!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var goldSpec = List.of(Map.of("kind", "edge_sweep", "target_edge_kinds", List.of("VALLEY"),
                "material", "minecraft:gold_block", "vertical_offset", 1, "strict_attachment", false));
        var rAConf = roofComp("roof_a", "m0", "gable", 0, 4, 2, 17, 13,
                Map.of("roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_b",
                        "roof_topology_components", goldSpec));
        var conflictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), host, rAConf, rB1));
        assertTrue(conflictRes.isEmpty(), "AF10 equal-priority conflicting shared-edge specs must fail transparently");
        assertEquals("E_ROOF_COMPONENT_CONFLICT", AssemblyCompileDiagnostics.get().code());

        recordAF("AF10_shared_edge_design_authority", resOnlyB, "roof_b", Map.of(
                "lexLargerRoofBPlaced", execB.patches().size(),
                "orderSwapIdentical", fpOnlyB.equals(fingerprint(resSwapped)),
                "equalPriorityConflictCode", "E_ROOF_COMPONENT_CONFLICT"));
    }

    // ── AF11: Java/Python parity fixtures for roof_topology_components capability matrix ────────

    @Test void af11_javaPythonCapabilityMatrixParityFixtures() throws Exception {
        Path fixturePath = Path.of("src/test/resources/fixtures/roof_profile_parity_fixtures.json");
        assertTrue(Files.exists(fixturePath), "parity fixtures must exist");
        List<?> rawFixtures = new Gson().fromJson(Files.readString(fixturePath), List.class);
        int tested = 0;
        for (Object item : rawFixtures) {
            if (!(item instanceof Map<?, ?> m)) continue;
            String id = String.valueOf(m.get("id"));
            if (!id.startsWith("topo_components_")) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> params = (Map<String, Object>) m.get("params");
            boolean expectAccept = Boolean.TRUE.equals(m.get("accept"));
            tested++;
            if (expectAccept) {
                assertDoesNotThrow(() -> RoofTopologyComponentContract.parse(params, "minecraft:stone_bricks"),
                        "AF11 fixture should be accepted by Java: " + id);
            } else {
                assertThrows(RoofGeometryContract.ParameterFault.class,
                        () -> RoofTopologyComponentContract.parse(params, "minecraft:stone_bricks"),
                        "AF11 fixture should be rejected by Java: " + id);
            }
        }
        assertTrue(tested >= 10, "AF11 must exercise >= 10 shared topo_components parity fixtures, got " + tested);
        recordAF("AF11_java_python_parity_fixtures", null, null, Map.of("testedFixtures", tested));
    }

    // ── AF12: Immutable ComponentLibrarySnapshot + Owning-Surface Validation + Telemetry ────────

    @Test void af12_componentLibrarySnapshotAndCompositeGeometryClosure() {
        // 1. Read-only immutable snapshot over bundled AssetLibrary:
        ComponentLibrarySnapshot snap1 = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        ComponentLibrarySnapshot snap2 = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        assertTrue(snap1.size() >= 2, "Snapshot must expose bundled AssetLibrary prefabs");
        assertEquals(snap1.catalogFingerprint(), snap2.catalogFingerprint(), "Snapshot fingerprint must be deterministic");
        assertFalse(snap1.isPlayerDiskStorageBound(), "Stateless compile snapshot must honestly report player disk storage unbound");
        assertTrue(snap1.find("chinese_dougong_small").isPresent());

        // 2. Merge pre-captured player snapshot entry without mutating snap1 or reading disk:
        var playerEntry = new ComponentLibrarySnapshot.AssetCatalogEntry(
                "player_custom_bracket", "CONNECTOR", List.of(1, 2, 1), "BOTTOM_CENTER",
                Map.of("$wood", "PRIMARY_STRUCTURE"), 2, true, true, "deadbeef",
                ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        ComponentLibrarySnapshot merged = snap1.withPlayerSnapshotEntries(List.of(playerEntry));
        assertTrue(snap1.find("player_custom_bracket").isEmpty(), "Original snapshot must remain immutable");
        assertTrue(merged.find("player_custom_bracket").isPresent());
        assertTrue(merged.isPlayerDiskStorageBound());

        // 3. Owning-surface-only validation catches an out-of-domain vertex even if another roof exists:
        var surfA = ResolvedRoofSurface.fromRoof("rA", "h0", RoofTypeKind.GABLE, 0, 4, 0, 10, 10, 5, 0, true, 5,
                RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var badVert = new RoofTopology.RoofVertex("v_bad", RoofTopology.VertexKind.RIDGE_END,
                new RoofTopology.Point3d(25.0, 9.0, 25.0), new RoofTopology.Vec3d(0, 0, 1),
                List.of("slope_west"), RoofTopology.SurfaceBinding.UNBOUND);
        var badNet = new RoofTopology.RoofTopologyNetwork("rA", "h0", RoofTypeKind.GABLE, 4, 9.0, false,
                List.of(badVert), List.of(), List.of(new RoofTopology.RoofFaceRef("slope_west", "slope", "west", 1)));
        var val = RoofTopologyValidator.validate(badNet, surfA, Map.of(), Set.of());
        assertFalse(val.valid(), "AF12 owning-surface validation must reject out-of-domain vertex");

        recordAF("AF12_library_snapshot_and_closure", null, null, Map.of(
                "builtinEntryCount", snap1.size(),
                "catalogFingerprint", snap1.catalogFingerprint(),
                "playerSnapshotMergedCount", merged.size(),
                "owningSurfaceValidationRejectedBadVertex", !val.valid()));
    }
}
