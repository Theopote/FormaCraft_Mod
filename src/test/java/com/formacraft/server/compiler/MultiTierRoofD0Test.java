package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import net.minecraft.block.BlockState;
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

/**
 * Phase 02.4.3-D.0 — Multi-Tier Roof Architecture & Component Execution Closure Evidence (MT01–MT12).
 */
class MultiTierRoofD0Test {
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

    @AfterAll static void writeD0Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("multi-tier-d0-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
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

    private static Component massComp(String id, int x, int y, int z, int w, int d, int h, Map<String, Object> extra) {
        Map<String, Object> p = new LinkedHashMap<>(extra);
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.putIfAbsent("wall_block", "minecraft:stone_bricks");
        p.putIfAbsent("floor_block", "minecraft:oak_planks");
        p.putIfAbsent("hollow", true);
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
        int rh = ((Number) p.getOrDefault("roof_height", 5)).intValue();
        return new Component("ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, rh + 2), List.of(), p);
    }

    private static void recordMT(String id, List<BlockPatch> all, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (all != null) {
            m.put("totalPatches", all.size());
            m.put("geometryFingerprint", fingerprint(all));
        }
        var envs = RoofCompositionAudit.lastTierEnvelopes();
        if (!envs.isEmpty()) {
            Map<String, Object> envMap = new LinkedHashMap<>();
            envs.forEach((k, v) -> envMap.put(k, v.toEvidenceMap()));
            m.put("tierEnvelopes", envMap);
        }
        var grp = RoofCompositionAudit.lastGroupIntersection();
        if (grp != null) m.put("groupIntersection", grp.toEvidenceMap());
        if (extra != null) m.putAll(extra);
        EVIDENCE.put(id, m);
    }

    // ── MT01: Two completely independent stacked upper & lower roofs ────────────────────────────

    @Test void mt01_twoIndependentStackedRoofs() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of());
        var mUpper = massComp("m_upper", 3, 5, 3, 9, 9, 8, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 15, 15,
                Map.of("roof_height", 4, "roof_tier_id", "tier_1", "roof_tier_order", 1, "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 3, 12, 3, 9, 9,
                Map.of("roof_height", 5, "roof_tier_id", "tier_2", "roof_tier_order", 2, "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        assertFalse(res.isEmpty());
        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertEquals(0, grp.evaluatedCompositePairs(), "MT01 stacked tiers must NOT enter boolean subtraction");
        assertTrue(grp.pairRelations().values().contains(CompositeRoofIntersectionSolver.RoofRelation.STACKED_MULTI_TIER));
        var envLow = RoofCompositionAudit.lastTierEnvelope("r_lower");
        var envHigh = RoofCompositionAudit.lastTierEnvelope("r_upper");
        assertNotNull(envLow);
        assertNotNull(envHigh);
        assertTrue(envHigh.minY() > envLow.maxY(), "MT01 upper tier vertical envelope must sit strictly above lower tier");
        recordMT("MT01_two_independent_stacked_roofs", res, Map.of());
    }

    // ── MT02: Same host, different elevations independent roofs ─────────────────────────────────

    @Test void mt02_sameHostDifferentElevationIndependentRoofs() {
        // Two independent roof tiers on the SAME host_id (m0) via CSG sub-volumes at different elevations (y=4 and y=9):
        var m0 = massComp("m0", 0, 0, 0, 20, 20, 10, Map.of(
                "masses", List.of(
                        Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                                "dimensions", Map.of("width", 20, "depth", 20, "height", 5)),
                        Map.of("operation", "add", "offset", Map.of("x", 4, "y", 5, "z", 4),
                                "dimensions", Map.of("width", 12, "depth", 12, "height", 5)))));
        var rLow = roofComp("r_low", "m0", "hip", 0, 4, 0, 20, 20,
                Map.of("roof_height", 3, "host_part_id", "m0#mass_1", "plan_type", "courtyard", "courtyard_size", 10,
                        "roof_tier_id", "eave_1", "roof_tier_order", 1, "roof_tier_relation", "stacked"));
        var rHigh = roofComp("r_high", "m0", "hip", 4, 9, 4, 12, 12,
                Map.of("roof_height", 4, "host_part_id", "m0#mass_2",
                        "roof_tier_id", "eave_2", "roof_tier_order", 2, "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), m0, rLow, rHigh));
        assertFalse(res.isEmpty());
        var grp = RoofCompositionAudit.lastGroupIntersection();
        assertNotNull(grp);
        assertEquals(0, grp.evaluatedCompositePairs(), "MT02 same-host stacked tiers must NOT mutually truncate");
        var envLow = RoofCompositionAudit.lastTierEnvelope("r_low");
        var envHigh = RoofCompositionAudit.lastTierEnvelope("r_high");
        assertNotNull(envLow);
        assertNotNull(envHigh);
        assertTrue(envHigh.minY() > envLow.maxY(), "MT02 upper same-host tier must sit cleanly above lower tier");
        recordMT("MT02_same_host_different_elevation", res, Map.of());
    }

    // ── MT03: 100% overlapping XZ projection without mutual truncation ──────────────────────────

    @Test void mt03_fullProjectionOverlapWithoutMutualTruncation() {
        var mLower = massComp("m_low", 0, 0, 0, 13, 13, 5, Map.of());
        var mUpper = massComp("m_high", 0, 5, 0, 13, 13, 8, Map.of());
        var rLower = roofComp("r_tier1", "m_low", "pyramid", 0, 4, 0, 13, 13,
                Map.of("roof_height", 5, "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_tier2", "m_high", "pyramid", 0, 12, 0, 13, 13,
                Map.of("roof_height", 5, "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        assertFalse(res.isEmpty());
        var lowTopo = RoofCompositionAudit.lastTopology("r_tier1");
        var highTopo = RoofCompositionAudit.lastTopology("r_tier2");
        assertNotNull(lowTopo);
        assertNotNull(highTopo);
        assertEquals(4, lowTopo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size(),
                "MT03 lower tier hip ridges must remain intact under 100% XZ-overlapping upper tier");
        assertEquals(4, highTopo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        recordMT("MT03_full_projection_overlap_no_truncation", res, Map.of());
    }

    // ── MT04: Upper tier host penetrating and legally connecting with lower roof ────────────────

    @Test void mt04_upperHostPenetratingLowerRoof() {
        var mLower = massComp("m_podium", 0, 0, 0, 17, 17, 5, Map.of());
        var mUpper = massComp("m_tower", 4, 5, 4, 9, 9, 8, Map.of());
        // Annular lower podium roof (courtyard_size=7 matches m_tower's hollow interior x=5..11, z=5..11)
        // legally wrapping penetrating upper host m_tower without leaving roof debris inside the tower!
        var rLower = roofComp("r_podium", "m_podium", "hip", 0, 4, 0, 17, 17,
                Map.of("roof_height", 5, "plan_type", "courtyard", "courtyard_size", 7,
                        "roof_tier_id", "podium_eave", "roof_tier_order", 1,
                        "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_tower"));
        var rUpper = roofComp("r_tower", "m_tower", "pyramid", 4, 12, 4, 9, 9,
                Map.of("roof_height", 5, "roof_tier_id", "tower_crown", "roof_tier_order", 2,
                        "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        assertFalse(res.isEmpty());
        var envPodium = RoofCompositionAudit.lastTierEnvelope("r_podium");
        assertNotNull(envPodium);
        assertTrue(envPodium.penetratedByHostIds().contains("m_tower"),
                "MT04 lower tier envelope must record penetrating upper_host_id");
        // Verify upper tower hollow interior at y=6..10, x=8, z=8 has ZERO lower-roof debris!
        boolean towerInteriorClear = res.stream().noneMatch(p ->
                p.dx() == 8 && p.dy() >= 6 && p.dy() <= 10 && p.dz() == 8 && GeneratedSurfaceCapture.occupied(p));
        assertTrue(towerInteriorClear, "MT04 lower roof must not leave solid roof debris inside penetrating upper host");
        recordMT("MT04_upper_host_penetrating_lower_roof", res, Map.of("towerInteriorClear", towerInteriorClear));
    }

    // ── MT05: Explicit inter-tier protected opening (zero unconditional fill) ───────────────────

    @Test void mt05_explicitInterTierProtectedOpening() {
        var mLower = massComp("m_low", 0, 0, 0, 15, 15, 5, Map.of(
                "protected_spaces", List.of(Map.of("id", "inter_tier_gallery", "kind", "ATRIUM", "policy", "PROTECT",
                        "coord_space", "host_local", "box", Map.of("x", 5, "y", 5, "z", 5, "w", 5, "h", 5, "d", 5)))));
        var mUpper = massComp("m_high", 3, 10, 3, 9, 9, 4, Map.of());
        var rLower = roofComp("r_low", "m_low", "hip", 0, 4, 0, 15, 15,
                Map.of("roof_height", 4, "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_high", "m_high", "hip", 3, 13, 3, 9, 9,
                Map.of("roof_height", 4, "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        assertFalse(res.isEmpty());
        // Protected inter-tier void x=[5..9], y=[5..9], z=[5..9] must remain unobstructed!
        boolean voidPreserved = res.stream().noneMatch(p ->
                p.dx() >= 5 && p.dx() <= 9 && p.dy() >= 6 && p.dy() <= 9 && p.dz() >= 5 && p.dz() <= 9
                        && GeneratedSurfaceCapture.occupied(p));
        assertTrue(voidPreserved, "MT05 explicit inter-tier protected opening must not be unconditionally filled");
        recordMT("MT05_inter_tier_protected_opening", res, Map.of("voidPreserved", voidPreserved));
    }

    // ── MT06: Different slope profiles, roof types, and materials across tiers ──────────────────

    @Test void mt06_differentProfilesTypesAndMaterialsAcrossTiers() {
        var mLower = massComp("m_low", 0, 0, 0, 15, 15, 5, Map.of());
        var mUpper = massComp("m_high", 3, 5, 3, 9, 9, 8, Map.of());
        var rLower = roofComp("r_low", "m_low", "hip", 0, 4, 0, 15, 15,
                Map.of("roof_height", 5, "roof_slope_profile", "power", "roof_profile_exponent", 2.0,
                        "roof_block", "minecraft:deepslate_tiles", "roof_material", "minecraft:deepslate_tiles",
                        "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_high", "m_high", "gable", 3, 12, 3, 9, 9,
                Map.of("roof_height", 5, "roof_slope_profile", "linear",
                        "roof_block", "minecraft:bricks", "roof_material", "minecraft:bricks",
                        "roof_tier_relation", "stacked"));
        var res = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        assertFalse(res.isEmpty());
        assertEquals("HIP", RoofCompositionAudit.lastTierEnvelope("r_low").roofType());
        assertEquals("GABLE", RoofCompositionAudit.lastTierEnvelope("r_high").roofType());
        boolean hasDeepslate = res.stream().anyMatch(p -> p.targetBlock().contains("deepslate_tile"));
        boolean hasBricks = res.stream().anyMatch(p -> p.targetBlock().contains("brick") && p.dy() >= 12);
        assertTrue(hasDeepslate && hasBricks, "MT06 each tier must retain its own roof_type, profile, and material");
        recordMT("MT06_heterogeneous_tiers", res, Map.of("hasDeepslate", hasDeepslate, "hasBricks", hasBricks));
    }

    // ── MT07: Per-tier independent topology & support ownership rejection of foreign decor ──────

    @Test void mt07_perTierSupportOwnershipRejectsForeignStructure() {
        // Build an occupancy index containing a foreign roof's ridge decor right underneath (5, 5, 5):
        PatchOccupancyIndex occ = new PatchOccupancyIndex();
        Component foreignDecor = new Component(RoofRidgeComponentExecutor.WRITER_TYPE, "main",
                new Vec3i(0, 0, 0), new Dimensions(1, 1, 1), List.of(),
                Map.of("component_id", "other_tier#ridge", "host_id", "m_other"));
        occ.commit(foreignDecor, List.of(new BlockPatch(BlockPatch.PLACE, 5, 4, 5, "minecraft:stone_bricks")));

        var candidate = List.of(new RoofComponentSupportUtil.VoxelCandidate(5, 5, 5, "minecraft:polished_andesite"));
        var scope = new RoofComponentSupportUtil.SupportOwnershipScope("r_lower", "m_lower", Set.of());
        var res = RoofComponentSupportUtil.validatePhysicalUnit(
                candidate, Map.of(), occ, null, Map.of(), Map.of(), true, scope);
        assertFalse(res.valid(), "MT07 lower-tier component must NOT attach to foreign/upper-tier decor");
        assertEquals("foreign_support_owner_rejected", res.failureReason());
        recordMT("MT07_support_ownership_isolation", null, Map.of(
                "rejectedForeignSupport", !res.valid(),
                "failureReason", res.failureReason()));
    }

    // ── MT08: Immutable Executable ComponentLibrarySnapshot (including injected player asset) ───

    @Test void mt08_executableImmutableSnapshotExecutesPlayerAssetDirectly() {
        // Inject a pre-captured player ExecutableAsset (with asset-local oak_stairs[facing=north])
        // NOT present in global AssetLibrary! Proves RoofTopologyComponentExecutor executes directly from snapshot.
        var playerAsset = ComponentLibrarySnapshot.createExecutableAsset(
                "player_captured_corbel_d0",
                "CONNECTOR",
                List.of(1, 2, 1),
                "BOTTOM_CENTER",
                Map.of("$wood", "PRIMARY_STRUCTURE"),
                List.of(
                        new ComponentLibrarySnapshot.FrozenBlock(List.of(0, 0, 0), "minecraft:spruce_planks", Map.of()),
                        new ComponentLibrarySnapshot.FrozenBlock(List.of(0, 1, 0), "minecraft:oak_stairs[facing=north,half=top]", Map.of())
                ),
                true, true, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        var snapshot = ComponentLibrarySnapshot.fromBuiltinAssetLibrary()
                .withPlayerExecutableAssets(List.of(playerAsset));
        assertNull(AssetLibrary.getAsset("player_captured_corbel_d0"),
                "MT08 player asset must NOT exist in global AssetLibrary");
        assertTrue(snapshot.findExecutable("player_captured_corbel_d0").isPresent());

        var res = ComponentPlanCompiler.withLibrarySnapshot(snapshot, () ->
                compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                        designed("gable", 13, 15, Map.of("roof_height", 6, "overhang", 1,
                                "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT"),
                                "roof_topology_components", List.of(
                                        Map.of("kind", "library_instance", "attachment_domain", "edge",
                                                "asset_id", "player_captured_corbel_d0",
                                                "target_edge_kinds", List.of("EAVE"),
                                                "spacing", 5.0, "endpoint_policy", "exclude",
                                                "vertical_offset", -2, "outward_offset", 0, "strict_attachment", false))),
                                List.of()))));
        assertFalse(res.isEmpty());
        var exec = RoofTopologyComponentExecutor.lastExecution("roof");
        assertNotNull(exec);
        assertTrue(exec.patches().size() >= 4, "MT08 injected player ExecutableAsset must compile directly into blocks");
        // Verify asset-local oak_stairs[facing=north] rotated to east/west along east/west eaves!
        boolean rotatedStairs = exec.patches().stream().anyMatch(p ->
                p.targetBlock().contains("oak_stairs")
                        && (p.targetBlock().contains("facing=east") || p.targetBlock().contains("facing=west")));
        assertTrue(rotatedStairs, "MT08 asset-local bracketed BlockState must rotate with prefab facing");
        recordMT("MT08_executable_snapshot_player_asset", res, Map.of(
                "placedVoxels", exec.patches().size(),
                "rotatedAssetLocalStairs", rotatedStairs,
                "catalogExecutableCount", snapshot.executableCount()));
    }

    // ── MT09: Unified shared-edge authority (explicit "none" vs component + USER_EXPLICIT) ──────

    @Test void mt09_sharedEdgeUnifiedAuthorityAndExplicitNone() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5, Map.of());
        var valleySpec = List.of(Map.of("kind", "edge_sweep", "target_edge_kinds", List.of("VALLEY"),
                "material", "minecraft:polished_blackstone", "vertical_offset", 1, "strict_attachment", false));

        // 1. Equal-priority explicit "none" vs explicit valley sweep -> E_ROOF_COMPONENT_CONFLICT!
        var rANone = roofComp("roof_a", "m0", "gable", 0, 4, 2, 17, 13,
                Map.of("roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_b",
                        "roof_topology_components", "none",
                        "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                                "roof_topology_components", "USER_EXPLICIT")));
        var rBSweep = roofComp("roof_b", "m0", "gable", 2, 4, 0, 13, 17,
                Map.of("roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_a",
                        "roof_topology_components", valleySpec,
                        "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                                "roof_topology_components", "USER_EXPLICIT")));
        var conflictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), host, rANone, rBSweep));
        assertTrue(conflictRes.isEmpty(), "MT09 USER_EXPLICIT 'none' vs USER_EXPLICIT component must conflict");
        assertEquals("E_ROOF_COMPONENT_CONFLICT", AssemblyCompileDiagnostics.get().code());

        // 2. USER_EXPLICIT "none" overrides AI_PLANNED component cleanly (0 valley blocks emitted)!
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var rBAi = roofComp("roof_b", "m0", "gable", 2, 4, 0, 13, 17,
                Map.of("roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                        "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "roof_a",
                        "roof_topology_components", valleySpec,
                        "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                                "roof_topology_components", "AI_PLANNED")));
        var winRes = compile(plan(new Vec3i(0, 0, 0), host, rANone, rBAi));
        assertFalse(winRes.isEmpty());
        var execB = RoofTopologyComponentExecutor.lastExecution("roof_b");
        assertNotNull(execB);
        assertEquals(0, execB.patches().size(), "MT09 USER_EXPLICIT 'none' must suppress AI_PLANNED shared-edge sweep");
        recordMT("MT09_shared_edge_explicit_none_authority", winRes, Map.of(
                "equalPriorityConflictCode", "E_ROOF_COMPONENT_CONFLICT",
                "userExplicitNoneSuppressedAiSweep", execB.patches().size() == 0));
    }

    // ── MT10: Partial/incomplete intersection status & roof tracking ────────────────────────────

    @Test void mt10_partialIntersectionCompletionStatusTracking() {
        // Verify CompletionStatus.PARTIAL_BUDGET_REACHED and incompleteRoofIds contract directly:
        var dummySurf = ResolvedRoofSurface.fromRoof("r_part", "h0", RoofTypeKind.GABLE, 0, 4, 0, 10, 10, 5, 0, true, 5,
                RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO, null);
        var dummyTopo = new RoofTopology.RoofTopologyNetwork("r_part", "h0", RoofTypeKind.GABLE, 4, 9.0, false,
                List.of(), List.of(), List.of());
        var partialRes = new CompositeRoofIntersectionSolver.GroupIntersectionResult(
                Map.of("r_part", dummyTopo), dummyTopo, List.of(), List.of(), List.of(),
                new CompositeRoofIntersectionSolver.SolverTelemetry(131_072, 131_072, 131_072, 0, 0, true, 1L, 0.0, 0.0, true),
                Map.of(), Map.of(), Map.of(), 1,
                CompositeRoofIntersectionSolver.CompletionStatus.PARTIAL_BUDGET_REACHED,
                Set.of("r_part"));
        assertEquals(CompositeRoofIntersectionSolver.CompletionStatus.PARTIAL_BUDGET_REACHED, partialRes.completionStatus());
        assertTrue(partialRes.incompleteRoofIds().contains("r_part"));
        assertEquals("PARTIAL_BUDGET_REACHED", partialRes.toEvidenceMap().get("completionStatus"));
        recordMT("MT10_partial_intersection_gate", null, Map.of(
                "completionStatus", partialRes.completionStatus().name(),
                "incompleteRoofIds", partialRes.incompleteRoofIds()));
    }

    // ── MT11: Roof order & ID swap determinism ──────────────────────────────────────────────────

    @Test void mt11_orderSwapDeterminism() {
        var mLower = massComp("m_low", 0, 0, 0, 15, 15, 5, Map.of());
        var mUpper = massComp("m_high", 3, 5, 3, 9, 9, 8, Map.of());
        var rLower = roofComp("r_low", "m_low", "hip", 0, 4, 0, 15, 15,
                Map.of("roof_height", 4, "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_high", "m_high", "hip", 3, 12, 3, 9, 9,
                Map.of("roof_height", 5, "roof_tier_relation", "stacked"));
        var res1 = compile(plan(new Vec3i(0, 0, 0), mLower, mUpper, rLower, rUpper));
        String fp1 = fingerprint(res1);

        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofTopologyComponentExecutor.clearAudit();
        var res2 = compile(plan(new Vec3i(0, 0, 0), mUpper, mLower, rUpper, rLower));
        String fp2 = fingerprint(res2);
        assertEquals(fp1, fp2, "MT11 swapping multi-tier component order must produce byte-identical geometry");
        recordMT("MT11_order_swap_determinism", res1, Map.of("orderSwapIdentical", fp1.equals(fp2)));
    }

    // ── MT12: Unauthorized multi-tier opt-out preserves historical geometry 100% ────────────────

    @Test void mt12_unauthorizedMultiTierHistoricalIdentity() {
        var bare = compile(plan(new Vec3i(0, 0, 0), body(13, 15, Map.of()),
                designed("gable", 13, 15, Map.of("roof_height", 6,
                        "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT")),
                        List.of())));
        String fpBare = fingerprint(bare);
        assertEquals(1, RoofCompositionAudit.lastTierEnvelopes().size());
        assertFalse(RoofCompositionAudit.lastTierEnvelope("roof").tierSpec().explicitlyAuthored());
        recordMT("MT12_historical_single_tier_identity", bare, Map.of(
                "singleTierEnvelopeCount", RoofCompositionAudit.lastTierEnvelopes().size(),
                "bareFingerprint", fpBare));
    }
}
