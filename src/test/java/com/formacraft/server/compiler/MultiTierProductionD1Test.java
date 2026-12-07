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
 * Phase 02.4.3-D.1 — Independent Multi-Tier Roof &amp; Double-Eave Production Evidence (DT01–DT16).
 */
class MultiTierProductionD1Test {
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

    @AfterAll static void writeD1Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("multi-tier-d1-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
    }

    private static List<BlockPatch> finalOccupied(List<BlockPatch> raw) {
        Map<BlockPos, BlockPatch> last = new LinkedHashMap<>();
        for (BlockPatch p : raw) {
            if (p == null) continue;
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            if (GeneratedSurfaceCapture.occupied(p)) last.put(pos, p);
            else last.remove(pos);
        }
        return List.copyOf(last.values());
    }

    private static String fingerprint(List<BlockPatch> patches) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            List<String> lines = finalOccupied(patches).stream()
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

    private static LlmPlan planWithComponents(List<Component> comps) {
        return plan(new Vec3i(0, 0, 0), comps.toArray(new Component[0]));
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

    private static void writeBuildingVoxelJson(String filename, String title, List<BlockPatch> all) {
        try {
            Path outDir = Path.of("build/reports/composite-roof-final");
            Files.createDirectories(outDir);
            List<BlockPatch> occ = finalOccupied(all);
            List<Map<String, Object>> voxels = new ArrayList<>(occ.size());
            for (BlockPatch p : occ) {
                voxels.add(Map.of("x", p.dx(), "y", p.dy(), "z", p.dz(), "block", p.targetBlock()));
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", filename.replace(".json", ""));
            payload.put("title", title);
            payload.put("voxelCount", voxels.size());
            payload.put("canonicalFinalGeometryFingerprint", fingerprint(all));
            payload.put("finalVoxels", voxels);
            Files.writeString(outDir.resolve(filename),
                    new GsonBuilder().setPrettyPrinting().create().toJson(payload) + "\n");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void recordDT(String id, List<BlockPatch> all, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (all != null) {
            List<BlockPatch> occ = finalOccupied(all);
            m.put("totalPatches", all.size());
            m.put("finalVoxelCount", occ.size());
            m.put("canonicalFinalGeometryFingerprint", fingerprint(all));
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

    private static int countRoofBlocksInsideBox(List<BlockPatch> all, String roofBlockPrefix,
                                                int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        int count = 0;
        for (BlockPatch p : finalOccupied(all)) {
            if (p.dx() >= minX && p.dx() <= maxX && p.dy() >= minY && p.dy() <= maxY
                    && p.dz() >= minZ && p.dz() <= maxZ
                    && p.targetBlock() != null && p.targetBlock().contains(roofBlockPrefix)) {
                count++;
            }
        }
        return count;
    }

    // ── DT01: 3D Occlusion Fix — Lower-tier eaves & ridges execute cleanly under vertically separated upper roof ──

    @Test void dt01_threeDimensionalOcclusionLowerEaveComponents() {
        var m1 = massComp("m_t1", 0, 0, 0, 13, 13, 5, Map.of());
        var m2 = massComp("m_t2", 0, 5, 0, 13, 13, 8, Map.of());
        List<Map<String, Object>> eaveSpec = List.of(Map.of(
                "kind", "eave_trim", "material", "minecraft:oak_planks",
                "vertical_offset", 0, "outward_offset", 1, "strict_attachment", false));
        List<Map<String, Object>> hipSpec = List.of(Map.of(
                "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                "strict_attachment", false));
        var r1 = roofComp("r_t1", "m_t1", "pyramid", 0, 4, 0, 13, 13, Map.of(
                "roof_height", 5, "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "stacked",
                "roof_topology_components", eaveSpec,
                "roof_ridge_components", hipSpec));
        var r2 = roofComp("r_t2", "m_t2", "pyramid", 0, 12, 0, 13, 13, Map.of(
                "roof_height", 5, "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked",
                "roof_topology_components", eaveSpec,
                "roof_ridge_components", hipSpec));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(m1, m2, r1, r2)));
        assertFalse(patches.isEmpty(), () -> "DT01 compile failed: " + AssemblyCompileDiagnostics.get());
        var env1 = RoofCompositionAudit.lastTierEnvelopes().get("r_t1");
        var env2 = RoofCompositionAudit.lastTierEnvelopes().get("r_t2");
        assertNotNull(env1);
        assertNotNull(env2);
        assertEquals(0, env1.occludedColumnCount(), "Vertically separated upper roof must NOT occlude lower roof columns");
        assertEquals(0, env2.occludedColumnCount());
        var topo1 = RoofTopologyComponentExecutor.lastExecution("r_t1");
        var ridge1 = RoofRidgeComponentExecutor.lastExecution("r_t1");
        var topo2 = RoofTopologyComponentExecutor.lastExecution("r_t2");
        var ridge2 = RoofRidgeComponentExecutor.lastExecution("r_t2");
        assertNotNull(topo1); assertTrue(topo1.patches().size() > 0, "Lower tier eave_trim must execute");
        assertNotNull(ridge1); assertTrue(ridge1.patches().size() > 0, "Lower tier hip_ridge must execute");
        assertNotNull(topo2); assertTrue(topo2.patches().size() > 0, "Upper tier eave_trim must execute");
        assertNotNull(ridge2); assertTrue(ridge2.patches().size() > 0, "Upper tier hip_ridge must execute");

        recordDT("DT01_3d_occlusion_lower_eave_components", patches, Map.of(
                "lowerOccludedColumns", env1.occludedColumnCount(),
                "lowerEaveVoxels", topo1.patches().size(),
                "lowerHipVoxels", ridge1.patches().size(),
                "upperEaveVoxels", topo2.patches().size(),
                "upperHipVoxels", ridge2.patches().size()));
    }

    // ── DT02: Unified SupportOwnershipScope blocks same-host sibling ROOF across BOTH executors ──

    @Test void dt02_unifiedSupportOwnershipSameHostSiblingRoofBlocked() {
        var host = massComp("m0", 0, 0, 0, 15, 15, 5, Map.of());
        var lowerRoof = roofComp("r_low", "m0", "hip", 0, 4, 0, 15, 15, Map.of("roof_height", 3));
        var upperRoof = roofComp("r_high", "m0", "hip", 2, 9, 2, 11, 11, Map.of("roof_height", 4));

        var scopeHigh = new RoofComponentSupportUtil.SupportOwnershipScope("r_high", "m0", Set.of());
        var lowerRoofRec = new PatchOccupancyIndex.PlaceRecord("ROOF", "minecraft:deepslate_tiles", lowerRoof);
        var hostWallRec = new PatchOccupancyIndex.PlaceRecord("MASS_MAIN", "minecraft:stone_bricks", host);
        var ownRoofRec = new PatchOccupancyIndex.PlaceRecord("ROOF", "minecraft:deepslate_tiles", upperRoof);

        assertFalse(scopeHigh.allows(lowerRoofRec),
                "Same-host sibling ROOF must NOT be allowed as physical support unless explicitly authorized");
        assertTrue(scopeHigh.allows(hostWallRec), "Own structural MASS_MAIN host must remain allowed");
        assertTrue(scopeHigh.allows(ownRoofRec), "Own ROOF must remain allowed");

        // Verify RoofRidgeComponentExecutor enforces ownershipScope on support cells!
        PatchOccupancyIndex occ = new PatchOccupancyIndex();
        occ.commit(lowerRoof, List.of(new BlockPatch(BlockPatch.PLACE, 5, 5, 5, "minecraft:deepslate_tiles")));
        var singleApex = new RoofTopology.RoofVertex("apex", RoofTopology.VertexKind.APEX,
                new RoofTopology.Point3d(5.0, 6.0, 5.0), new RoofTopology.Vec3d(0, 1, 0), List.of("s0"),
                new RoofTopology.SurfaceBinding(RoofTopology.SurfaceBindingStatus.BOUND_SOLID,
                        new BlockPos(5, 5, 5), 6.0, "minecraft:deepslate_tiles",
                        List.of(new BlockPos(5, 5, 5)), 1, 1.0, ""));
        var miniTopo = new RoofTopology.RoofTopologyNetwork("r_high", "m0", RoofTypeKind.PYRAMID,
                5, 6.0, true, List.of(singleApex), List.of(), List.of());
        var roofWithFinial = roofComp("r_high", "m0", "pyramid", 0, 5, 0, 11, 11, Map.of(
                "roof_ridge_components", List.of(Map.of(
                        "role", "apex_finial", "material", "minecraft:gold_block", "strict_attachment", true))));
        var ridgeExec = RoofRidgeComponentExecutor.execute(
                roofWithFinial, miniTopo,
                List.of(new BlockPatch(BlockPatch.PLACE, 5, 5, 5, "minecraft:deepslate_tiles")),
                Set.of(), occ, null, Set.of(), scopeHigh);
        assertTrue(ridgeExec.failed(), "RoofRidgeComponentExecutor must reject foreign/sibling-owned support cell");
        assertTrue(ridgeExec.failureGap().message().contains("foreign_support_owner"),
                "Expected foreign_support_owner, got: " + ridgeExec.failureGap().message());

        recordDT("DT02_unified_support_ownership_same_host", null, Map.of(
                "siblingRoofRejected", !scopeHigh.allows(lowerRoofRec),
                "ownHostAllowed", scopeHigh.allows(hostWallRec),
                "ridgeExecutorEnforcedForeignOwnerReject", ridgeExec.failed(),
                "ridgeExecutorFailureMessage", ridgeExec.failureGap().message()));
    }

    // ── DT03: Real Centered Upper-Host Penetration WITHOUT plan_type="courtyard" ────────────────

    @Test void dt03_centeredUpperHostPenetrationAnnularLowerEave() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 19, 5, Map.of());
        var mUpper = massComp("m_upper", 5, 5, 5, 9, 9, 8, Map.of("wall_block", "minecraft:polished_andesite"));
        // NO plan_type="courtyard"! Pure independent HIP lower roof penetrated by centered m_upper!
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 19, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_lower", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 5, 12, 5, 9, 9, Map.of(
                "roof_height", 4, "roof_block", "minecraft:dark_oak_planks",
                "roof_tier_id", "tier_upper", "roof_tier_order", 2,
                "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT03 compile failed: " + AssemblyCompileDiagnostics.get());

        // Zero lower-roof debris inside m_upper's XZ footprint [5..13] x [5..13] at Y=5..10!
        int debrisInside = countRoofBlocksInsideBox(patches, "deepslate_tile", 5, 13, 5, 10, 5, 13);
        assertEquals(0, debrisInside, "Zero lower-roof debris may remain inside centered penetrating m_upper");

        var envLower = RoofCompositionAudit.lastTierEnvelopes().get("r_lower");
        assertNotNull(envLower);
        assertEquals(List.of("m_upper"), envLower.penetratedByHostIds());

        var topoLower = RoofCompositionAudit.lastTopology("r_lower");
        assertNotNull(topoLower);
        long mainRidges = topoLower.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size();
        long hipRidges = topoLower.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size();
        long outerEaves = topoLower.edgesOfKind(RoofTopology.EdgeKind.EAVE).size();
        long truncVerts = topoLower.vertices().stream()
                .filter(v -> v.kind() == RoofTopology.VertexKind.TRUNCATED_END).count();
        assertEquals(0, mainRidges, "Centered upper host must completely clip out lower MAIN_RIDGE");
        assertEquals(4, hipRidges, "All 4 outer truncated HIP_RIDGE segments must remain");
        assertEquals(4, outerEaves, "All 4 outer EAVE edges must remain intact");
        assertTrue(truncVerts >= 4, "Clipped hip ridges must terminate in TRUNCATED_END vertices");

        writeBuildingVoxelJson("dt03_double_eave_hip.json", "DT03 Centered Double-Eave HIP Penetration", patches);
        recordDT("DT03_centered_upper_host_penetration_annular_eave", patches, Map.of(
                "debrisInsideUpperHost", debrisInside,
                "lowerMainRidges", mainRidges,
                "lowerTruncatedHipRidges", hipRidges,
                "lowerOuterEaves", outerEaves,
                "lowerTruncatedEndVertices", truncVerts));
    }

    // ── DT04: Off-Center Upper-Host Penetration preserves exposed portion of lower MAIN_RIDGE ───

    @Test void dt04_offCenterUpperHostPenetration() {
        var mLower = massComp("m_lower", 0, 0, 0, 21, 15, 5, Map.of());
        // Off-center upper tower shifted toward east side (X=11..17, Z=4..10)
        var mUpper = massComp("m_upper", 11, 5, 4, 7, 7, 8, Map.of("wall_block", "minecraft:polished_andesite"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 21, 15, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_lower", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "pyramid", 11, 12, 4, 7, 7, Map.of(
                "roof_height", 4, "roof_block", "minecraft:terracotta",
                "roof_tier_id", "tier_upper", "roof_tier_order", 2,
                "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT04 compile failed: " + AssemblyCompileDiagnostics.get());

        int debrisInside = countRoofBlocksInsideBox(patches, "deepslate_tile", 11, 17, 5, 10, 4, 10);
        assertEquals(0, debrisInside, "Zero lower-roof debris may remain inside off-center m_upper");

        var topoLower = RoofCompositionAudit.lastTopology("r_lower");
        assertNotNull(topoLower);
        var mainRidges = topoLower.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        assertEquals(1, mainRidges.size(), "Off-center penetration must preserve exposed west MAIN_RIDGE segment");
        // Verify exposed MAIN_RIDGE stops at or west of x=10.5 (never entering m_upper!)
        double maxMainX = mainRidges.get(0).continuousCurve().stream()
                .mapToDouble(RoofTopology.Point3d::x).max().orElse(999.0);
        assertTrue(maxMainX <= 10.6, "Truncated MAIN_RIDGE must stop at m_upper boundary (<=10.5), got " + maxMainX);

        recordDT("DT04_off_center_upper_host_penetration", patches, Map.of(
                "debrisInsideUpperHost", debrisInside,
                "exposedMainRidgeCount", mainRidges.size(),
                "exposedMainRidgeMaxX", Math.round(maxMainX * 100.0) / 100.0));
    }

    // ── DT05: Full 2-Tier Double-HIP Building with per-tier components ──────────────────────────

    @Test void dt05_twoTierDoubleHipBuilding() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 3, 5, 4, 13, 9, 8, Map.of("wall_block", "minecraft:bricks"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 17, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper",
                "roof_topology_components", List.of(Map.of(
                        "kind", "eave_trim", "material", "minecraft:oak_planks",
                        "vertical_offset", 1, "strict_attachment", false))));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 3, 12, 4, 13, 9, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked",
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "strict_attachment", false),
                        Map.of("role", "hip_ridge", "material", "minecraft:polished_deepslate", "strict_attachment", false)),
                "roof_topology_components", List.of(Map.of(
                        "kind", "eave_trim", "material", "minecraft:oak_planks",
                        "vertical_offset", 1, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT05 compile failed: " + AssemblyCompileDiagnostics.get());
        assertTrue(RoofTopologyComponentExecutor.lastExecution("r_lower").patches().size() > 0);
        assertTrue(RoofTopologyComponentExecutor.lastExecution("r_upper").patches().size() > 0);
        assertTrue(RoofRidgeComponentExecutor.lastExecution("r_upper").patches().size() > 0);

        writeBuildingVoxelJson("dt05_two_tier_double_hip.json", "DT05 2-Tier Double-HIP Building", patches);
        recordDT("DT05_two_tier_double_hip_building", patches, Map.of(
                "lowerEaveVoxels", RoofTopologyComponentExecutor.lastExecution("r_lower").patches().size(),
                "upperEaveVoxels", RoofTopologyComponentExecutor.lastExecution("r_upper").patches().size(),
                "upperRidgeVoxels", RoofRidgeComponentExecutor.lastExecution("r_upper").patches().size()));
    }

    // ── DT06: Heterogeneous 2-Tier: Lower HIP + Upper XIESHAN with Gable Infill ─────────────────

    @Test void dt06_heterogeneousLowerHipUpperXieshan() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 4, 5, 3, 11, 11, 8, Map.of("wall_block", "minecraft:white_concrete"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 17, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "xieshan", 4, 12, 3, 11, 11, Map.of(
                "roof_height", 6, "roof_block", "minecraft:terracotta",
                "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked",
                "roof_ridge_components", List.of(Map.of(
                        "role", "ridge_crest", "material", "minecraft:gold_block", "strict_attachment", false)),
                "roof_topology_components", List.of(Map.of(
                        "kind", "gable_infill", "material", "minecraft:white_concrete", "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT06 compile failed: " + AssemblyCompileDiagnostics.get());
        var envs = RoofCompositionAudit.lastTierEnvelopes();
        assertEquals("HIP", envs.get("r_lower").roofType());
        assertEquals("XIESHAN", envs.get("r_upper").roofType());

        writeBuildingVoxelJson("dt06_lower_hip_upper_xieshan.json", "DT06 Heterogeneous Lower HIP + Upper XIESHAN", patches);
        recordDT("DT06_heterogeneous_lower_hip_upper_xieshan", patches, Map.of(
                "lowerRoofType", envs.get("r_lower").roofType(),
                "upperRoofType", envs.get("r_upper").roofType()));
    }

    // ── DT07: 3-Tier Independent Tapering Tower ─────────────────────────────────────────────────

    @Test void dt07_threeTierIndependentTower() {
        var m1 = massComp("m_t1", 0, 0, 0, 19, 19, 5, Map.of("wall_block", "minecraft:stone_bricks"));
        var m2 = massComp("m_t2", 3, 5, 3, 13, 13, 8, Map.of("wall_block", "minecraft:polished_andesite"));
        var m3 = massComp("m_t3", 6, 13, 6, 7, 7, 8, Map.of("wall_block", "minecraft:white_concrete"));

        var r1 = roofComp("r_t1", "m_t1", "hip", 0, 4, 0, 19, 19, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_t2"));
        var r2 = roofComp("r_t2", "m_t2", "hip", 3, 12, 3, 13, 13, Map.of(
                "roof_height", 4, "roof_block", "minecraft:dark_oak_planks",
                "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_t3"));
        var r3 = roofComp("r_t3", "m_t3", "pyramid", 6, 20, 6, 7, 7, Map.of(
                "roof_height", 4, "roof_block", "minecraft:terracotta",
                "roof_tier_id", "tier_3", "roof_tier_order", 3,
                "roof_tier_relation", "stacked",
                "roof_ridge_components", List.of(Map.of(
                        "role", "apex_finial", "material", "minecraft:gold_block", "height", 2, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(m1, m2, m3, r1, r2, r3)));
        assertFalse(patches.isEmpty(), () -> "DT07 compile failed: " + AssemblyCompileDiagnostics.get());
        var envs = RoofCompositionAudit.lastTierEnvelopes();
        assertEquals(3, envs.size(), "All 3 independent tiers must record TierEnvelopes");
        assertTrue(envs.get("r_t1").minY() < envs.get("r_t2").minY());
        assertTrue(envs.get("r_t2").minY() < envs.get("r_t3").minY());
        assertEquals(0, countRoofBlocksInsideBox(patches, "deepslate_tile", 3, 15, 5, 10, 3, 15));
        assertEquals(0, countRoofBlocksInsideBox(patches, "dark_oak", 6, 12, 13, 17, 6, 12));
        assertTrue(RoofRidgeComponentExecutor.lastExecution("r_t3").patches().size() >= 2,
                "Tier 3 apex_finial must execute");

        writeBuildingVoxelJson("dt07_three_tier_tower.json", "DT07 3-Tier Independent Tapering Tower", patches);
        recordDT("DT07_three_tier_independent_tower", patches, Map.of(
                "tierCount", envs.size(),
                "tier1MinY", envs.get("r_t1").minY(),
                "tier2MinY", envs.get("r_t2").minY(),
                "tier3MinY", envs.get("r_t3").minY(),
                "tier3FinialVoxels", RoofRidgeComponentExecutor.lastExecution("r_t3").patches().size()));
    }

    // ── DT08: Inter-Tier Open Colonnade / Protected Space Preserved ─────────────────────────────

    @Test void dt08_interTierOpenColonnadePreserved() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of(
                "protected_spaces", List.of(Map.of("id", "inter_tier_gallery", "kind", "ATRIUM", "policy", "PROTECT",
                        "coord_space", "host_local", "box", Map.of("x", 5, "y", 5, "z", 5, "w", 5, "h", 5, "d", 5)))));
        var mUpper = massComp("m_upper", 3, 10, 3, 9, 9, 5, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "stacked"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 3, 14, 3, 9, 9, Map.of(
                "roof_height", 4, "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT08 compile failed: " + AssemblyCompileDiagnostics.get());

        // Protected inter-tier open gallery [5..9] x [6..9] x [5..9] and perimeter setback air must stay open!
        Set<BlockPos> occPos = new HashSet<>();
        for (BlockPatch p : finalOccupied(patches)) occPos.add(new BlockPos(p.dx(), p.dy(), p.dz()));
        boolean galleryOpen = true;
        for (int x = 5; x <= 9; x++) {
            for (int y = 6; y <= 9; y++) {
                for (int z = 5; z <= 9; z++) {
                    if (occPos.contains(new BlockPos(x, y, z))) galleryOpen = false;
                }
            }
        }
        assertTrue(galleryOpen, "Inter-tier protected gallery must stay open air (no unconditional wall fill)");
        assertFalse(occPos.contains(new BlockPos(1, 8, 7)), "West setback terrace air must stay open");
        assertFalse(occPos.contains(new BlockPos(13, 8, 7)), "East setback terrace air must stay open");

        recordDT("DT08_inter_tier_open_colonnade_preserved", patches, Map.of(
                "interTierGalleryOpen", galleryOpen,
                "westSetbackOpen", !occPos.contains(new BlockPos(1, 8, 7)),
                "eastSetbackOpen", !occPos.contains(new BlockPos(13, 8, 7))));
    }

    // ── DT09: Independent Curvature, Corner Lift & Materials per Tier ───────────────────────────

    @Test void dt09_independentTierCurvatureAndCornerLift() {
        var mLower = massComp("m_lower", 0, 0, 0, 17, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 4, 5, 4, 9, 9, 8, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 4, "roof_block", "minecraft:deepslate_tiles",
                "roof_slope_profile", "linear", "corner_lift", 1,
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 4, 12, 4, 9, 9, Map.of(
                "roof_height", 5, "roof_block", "minecraft:copper_block",
                "roof_slope_profile", "power", "roof_profile_exponent", 1.7, "corner_lift", 2,
                "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT09 compile failed: " + AssemblyCompileDiagnostics.get());
        boolean hasLowerMat = finalOccupied(patches).stream().anyMatch(p -> p.targetBlock().contains("deepslate_tile"));
        boolean hasUpperMat = finalOccupied(patches).stream().anyMatch(p -> p.targetBlock().contains("copper"));
        assertTrue(hasLowerMat, "Lower tier must preserve deepslate_tiles");
        assertTrue(hasUpperMat, "Upper tier must preserve copper");

        recordDT("DT09_independent_tier_curvature_and_corner_lift", patches, Map.of(
                "hasLowerMat", hasLowerMat, "hasUpperMat", hasUpperMat));
    }

    // ── DT10: Per-Tier Component Binding & Truncated Lower Hip Ridges ───────────────────────────

    @Test void dt10_perTierComponentBindingAndTruncatedRidges() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 4, 5, 4, 11, 9, 8, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 17, Map.of(
                "roof_height", 5, "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper",
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_blackstone", "strict_attachment", false)),
                "roof_topology_components", List.of(Map.of(
                        "kind", "eave_trim", "material", "minecraft:oak_planks",
                        "vertical_offset", 1, "strict_attachment", false))));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 4, 12, 4, 11, 9, Map.of(
                "roof_height", 4, "roof_tier_id", "tier_2", "roof_tier_order", 2,
                "roof_tier_relation", "stacked",
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:gold_block", "strict_attachment", false),
                        Map.of("role", "ridge_terminal", "material", "minecraft:gold_block",
                                "end_style", "upturned", "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLower, rUpper)));
        assertFalse(patches.isEmpty(), () -> "DT10 compile failed: " + AssemblyCompileDiagnostics.get());
        var lowerHip = RoofRidgeComponentExecutor.lastExecution("r_lower");
        var lowerEave = RoofTopologyComponentExecutor.lastExecution("r_lower");
        var upperRidge = RoofRidgeComponentExecutor.lastExecution("r_upper");
        assertTrue(lowerHip.patches().size() > 0, "Lower truncated hip ridges must execute");
        assertTrue(lowerEave.patches().size() > 0, "Lower outer eave_trim must execute");
        assertTrue(upperRidge.patches().size() > 0, "Upper ridge_crest + ridge_terminal must execute");
        // Verify ZERO lower hip ridge voxels entered m_upper's XZ footprint [4..14] x [4..12]!
        long lowerHipInsideUpper = lowerHip.patches().stream()
                .filter(p -> p.dx() >= 4 && p.dx() <= 14 && p.dz() >= 4 && p.dz() <= 12).count();
        assertEquals(0, lowerHipInsideUpper, "Lower truncated hip ridges must stop cleanly outside m_upper");

        recordDT("DT10_per_tier_component_binding_and_truncated_ridges", patches, Map.of(
                "lowerHipVoxels", lowerHip.patches().size(),
                "lowerHipInsideUpperHost", lowerHipInsideUpper,
                "lowerEaveVoxels", lowerEave.patches().size(),
                "upperRidgeVoxels", upperRidge.patches().size()));
    }

    // ── DT11: Transactional Sweep Rollback Preserves Pre-Existing Shared Corners ────────────────

    @Test void dt11_transactionalSweepRollbackPreservesSharedCorners() {
        // Build a synthetic 2-edge topology sharing corner (0, 5, 0):
        // Edge 1 (e_good): (0,5,0) -> (4,5,0) continuous solid roof support.
        // Edge 2 (e_broken): (0,5,0) -> (0,5,4) where (0,5,2) is blocked/missing AND (0,5,4) would be isolated 1-block debris.
        List<BlockPatch> roofSurf = new ArrayList<>();
        for (int x = 0; x <= 4; x++) {
            roofSurf.add(new BlockPatch(BlockPatch.PLACE, x, 5, 0, "minecraft:deepslate_tiles"));
        }
        roofSurf.add(new BlockPatch(BlockPatch.PLACE, 0, 5, 1, "minecraft:deepslate_tiles"));
        // Gap at z=2, z=3 (missing support -> edgeOmitted > 0), isolated support at z=4 (1-block debris!)
        roofSurf.add(new BlockPatch(BlockPatch.PLACE, 0, 5, 4, "minecraft:deepslate_tiles"));

        var v0 = new RoofTopology.RoofVertex("v0", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(0, 5, 0), new RoofTopology.Vec3d(1, 0, 0), List.of("f0"), RoofTopology.SurfaceBinding.UNBOUND);
        var v1 = new RoofTopology.RoofVertex("v1", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(4, 5, 0), new RoofTopology.Vec3d(1, 0, 0), List.of("f0"), RoofTopology.SurfaceBinding.UNBOUND);
        var v2 = new RoofTopology.RoofVertex("v2", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(0, 5, 4), new RoofTopology.Vec3d(0, 0, 1), List.of("f0"), RoofTopology.SurfaceBinding.UNBOUND);

        var eGood = new RoofTopology.RoofEdge("e_good", RoofTopology.EdgeKind.EAVE, "v0", "v1",
                List.of(new RoofTopology.Point3d(0, 5, 0), new RoofTopology.Point3d(4, 5, 0)),
                List.of(new RoofTopology.Vec3d(1, 0, 0), new RoofTopology.Vec3d(1, 0, 0)),
                List.of("f0"), List.of(RoofTopology.SurfaceBinding.UNBOUND, RoofTopology.SurfaceBinding.UNBOUND));
        var eBroken = new RoofTopology.RoofEdge("e_broken", RoofTopology.EdgeKind.EAVE, "v0", "v2",
                List.of(new RoofTopology.Point3d(0, 5, 0), new RoofTopology.Point3d(0, 5, 1),
                        new RoofTopology.Point3d(0, 5, 2), new RoofTopology.Point3d(0, 5, 3),
                        new RoofTopology.Point3d(0, 5, 4)),
                Collections.nCopies(5, new RoofTopology.Vec3d(0, 0, 1)),
                List.of("f0"), Collections.nCopies(5, RoofTopology.SurfaceBinding.UNBOUND));

        var topo = new RoofTopology.RoofTopologyNetwork("r_tx", "m_tx", RoofTypeKind.HIP, 5, 7, false,
                List.of(v0, v1, v2), List.of(eGood, eBroken), List.of(new RoofTopology.RoofFaceRef("f0", "slope", "north", 7)));
        var roof = roofComp("r_tx", "m_tx", "hip", 0, 5, 0, 5, 5, Map.of(
                "roof_topology_components", List.of(Map.of(
                        "kind", "eave_trim", "material", "minecraft:oak_planks",
                        "vertical_offset", 1, "outward_offset", 0, "strict_attachment", false))));

        // Block z=2 and z=3 in PatchOccupancyIndex so e_broken genuinely omits z=2,3 and isolates z=4!
        PatchOccupancyIndex blockerOcc = new PatchOccupancyIndex();
        Component blocker = massComp("m_blocker", 0, 6, 2, 1, 2, 1, Map.of());
        blockerOcc.commit(blocker, List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 6, 2, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 0, 6, 3, "minecraft:stone_bricks")));
        var surfStub = new ResolvedRoofSurface(
                "r_tx", "m_tx", RoofTypeKind.HIP, 0, 5, 0, 5, 5, 2, 0, false, 0,
                RoofProfile.LINEAR, null, null,
                (x, z) -> 5.0,
                (x, z) -> x >= -0.5 && x <= 4.5 && z >= -0.5 && z <= 4.5,
                List.of("f0"), ResolvedRoofSurface.RetentionStatus.RETAINED);
        var exec = RoofTopologyComponentExecutor.execute(
                roof, topo, surfStub, roofSurf,
                Set.of(new BlockPos(0, 0, 2), new BlockPos(0, 0, 3)),
                null, null, Set.of(),
                ComponentLibrarySnapshot.fromBuiltinAssetLibrary(),
                RoofComponentSupportUtil.SupportOwnershipScope.UNRESTRICTED);
        assertFalse(exec.failed(), () -> "DT11 failed: " + exec.failureGap());
        Set<BlockPos> placedPos = new HashSet<>();
        for (BlockPatch p : exec.patches()) placedPos.add(new BlockPos(p.dx(), p.dy(), p.dz()));

        // Shared corner (0, 6, 0) created by e_good MUST remain intact!
        assertTrue(placedPos.contains(new BlockPos(0, 6, 0)), "Shared corner created by e_good must survive e_broken rollback");
        // Isolated 1-block debris at (0, 6, 4) MUST be rolled back!
        assertFalse(placedPos.contains(new BlockPos(0, 6, 4)), "Isolated 1-block debris on e_broken must be rolled back");

        recordDT("DT11_transactional_sweep_rollback_preserves_shared_corners", null, Map.of(
                "sharedCornerPreserved", placedPos.contains(new BlockPos(0, 6, 0)),
                "isolatedDebrisRolledBack", !placedPos.contains(new BlockPos(0, 6, 4)),
                "placedCount", exec.patches().size()));
    }

    // ── DT12: Shared-Edge Full Ridge Spec Comparison & Per-Source Authority ─────────────────────

    @Test void dt12_sharedEdgeFullSpecAndPerSourceAuthority() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5, Map.of());
        // Two intersecting cross-gable roofs targeting shared VALLEY via roof_ridge_components
        // with identical role+material but DIFFERENT height (1 vs 2) at equal authority -> E_ROOF_COMPONENT_CONFLICT!
        var rA2 = roofComp("r_a", "m0", "gable", 0, 4, 2, 17, 13, Map.of(
                "roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_b",
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                        "target_edge_kinds", List.of("VALLEY"),
                        "height", 1, "strict_attachment", false))));
        var rB2 = roofComp("r_b", "m0", "gable", 2, 4, 0, 13, 17, Map.of(
                "roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_a",
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                        "target_edge_kinds", List.of("VALLEY"),
                        "height", 2, "strict_attachment", false))));

        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> conflictOut = ComponentPlanCompiler.compile(planWithComponents(List.of(host, rA2, rB2)));
        assertTrue(conflictOut.isEmpty(), "Conflicting ridge heights on shared edge must fail");
        var conflictGap = AssemblyCompileDiagnostics.get();
        assertNotNull(conflictGap);
        assertEquals("E_ROOF_COMPONENT_CONFLICT", conflictGap.code());

        // Give r_a USER_EXPLICIT on roof_ridge_components, and r_b USER_EXPLICIT ONLY on unrelated
        // roof_topology_components (so r_b's ridge rank stays 1!) -> r_a MUST win without conflict!
        var rAWin = roofComp("r_a", "m0", "gable", 0, 4, 2, 17, 13, Map.of(
                "roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_b",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                        "roof_ridge_components", "USER_EXPLICIT"),
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                        "target_edge_kinds", List.of("VALLEY"),
                        "height", 1, "strict_attachment", false))));
        var rBLose = roofComp("r_b", "m0", "gable", 2, 4, 0, 13, 17, Map.of(
                "roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_a",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                        "roof_topology_components", "USER_EXPLICIT"),
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                        "target_edge_kinds", List.of("VALLEY"),
                        "height", 2, "strict_attachment", false))));

        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> resolvedOut = ComponentPlanCompiler.compile(planWithComponents(List.of(host, rAWin, rBLose)));
        assertFalse(resolvedOut.isEmpty(), () -> "Per-source USER_EXPLICIT ridge winner must succeed: " + AssemblyCompileDiagnostics.get());

        recordDT("DT12_shared_edge_full_spec_and_source_authority", resolvedOut, Map.of(
                "equalAuthorityConflictCode", conflictGap.code(),
                "perSourceAuthorityResolved", !resolvedOut.isEmpty()));
    }

    // ── DT13: Real Budget Exhaustion through ComponentPlanCompiler blocks BOTH executors ────────

    @Test void dt13_realBudgetExhaustionBlocksBothExecutors() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5, Map.of());

        // Case A: roof_ridge_components ONLY under tiny compile sample budget (10 < 16)
        var rARidge = roofComp("r_a", "m0", "gable", 0, 4, 2, 17, 13, Map.of(
                "roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_b",
                "roof_ridge_components", List.of(Map.of(
                        "role", "ridge_crest", "material", "minecraft:polished_deepslate", "strict_attachment", false))));
        var rBRidge = roofComp("r_b", "m0", "gable", 2, 4, 0, 13, 17, Map.of(
                "roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_a"));

        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> ridgeBlocked = ComponentPlanCompiler.withIntersectionSampleBudget(10,
                () -> ComponentPlanCompiler.compile(planWithComponents(List.of(host, rARidge, rBRidge))));
        assertTrue(ridgeBlocked.isEmpty(), "Real PARTIAL_BUDGET_REACHED must block RoofRidgeComponentExecutor");
        var ridgeGap = AssemblyCompileDiagnostics.get();
        assertNotNull(ridgeGap);
        assertEquals("E_ROOF_INTERSECTION_INCOMPLETE", ridgeGap.code());
        assertEquals(CompositeRoofIntersectionSolver.CompletionStatus.PARTIAL_BUDGET_REACHED,
                RoofCompositionAudit.lastGroupIntersection().completionStatus());

        // Case B: roof_topology_components ONLY under tiny compile sample budget (10 < 16)
        var rATopo = roofComp("r_a", "m0", "gable", 0, 4, 2, 17, 13, Map.of(
                "roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_b",
                "roof_topology_components", List.of(Map.of(
                        "kind", "eave_trim", "material", "minecraft:oak_planks", "strict_attachment", false))));
        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> topoBlocked = ComponentPlanCompiler.withIntersectionSampleBudget(10,
                () -> ComponentPlanCompiler.compile(planWithComponents(List.of(host, rATopo, rBRidge))));
        assertTrue(topoBlocked.isEmpty(), "Real PARTIAL_BUDGET_REACHED must block RoofTopologyComponentExecutor");
        var topoGap = AssemblyCompileDiagnostics.get();
        assertNotNull(topoGap);
        assertEquals("E_ROOF_INTERSECTION_INCOMPLETE", topoGap.code());

        recordDT("DT13_real_budget_exhaustion_blocks_both_executors", null, Map.of(
                "ridgeExecutorBlockedCode", ridgeGap.code(),
                "topoExecutorBlockedCode", topoGap.code(),
                "solverCompletionStatus", RoofCompositionAudit.lastGroupIntersection().completionStatus().name()));
    }

    // ── DT14: ResolvedMultiTierLayout Invalid Configuration Rejections ──────────────────────────

    @Test void dt14_resolvedMultiTierLayoutInvalidRejections() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of());
        var mUpper = massComp("m_upper", 3, 5, 3, 9, 9, 8, Map.of());

        // 1. Inverted roof_tier_order (lower roof has order 2, upper roof has order 1)
        var rLowInv = roofComp("r_low", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));
        var rHighInv = roofComp("r_high", "m_upper", "hip", 3, 12, 3, 9, 9, Map.of(
                "roof_height", 4, "roof_tier_order", 1, "roof_tier_relation", "stacked"));
        AssemblyCompileDiagnostics.clear();
        assertTrue(ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rLowInv, rHighInv))).isEmpty());
        String invCode = AssemblyCompileDiagnostics.get().code();
        assertEquals("E_ROOF_TIER_INVALID", invCode);

        // 2. Missing/unknown upper_host_id
        var rMissingHost = roofComp("r_low", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host",
                "upper_host_id", "nonexistent_tower"));
        AssemblyCompileDiagnostics.clear();
        assertTrue(ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, rMissingHost))).isEmpty());
        String missingCode = AssemblyCompileDiagnostics.get().code();
        assertEquals("E_ROOF_TIER_INVALID", missingCode);

        // 3. Self-referencing upper_host_id
        var rSelfRef = roofComp("r_low", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host",
                "upper_host_id", "m_lower"));
        AssemblyCompileDiagnostics.clear();
        assertTrue(ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, rSelfRef))).isEmpty());
        String selfCode = AssemblyCompileDiagnostics.get().code();
        assertEquals("E_ROOF_TIER_INVALID", selfCode);

        // 4. Cyclic upper_host_id (m_lower -> m_upper -> m_lower)
        var rCyc1 = roofComp("r_low", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rCyc2 = roofComp("r_high", "m_upper", "hip", 3, 12, 3, 9, 9, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_lower"));
        AssemblyCompileDiagnostics.clear();
        assertTrue(ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mUpper, rCyc1, rCyc2))).isEmpty());
        String cycCode = AssemblyCompileDiagnostics.get().code();
        assertEquals("E_ROOF_TIER_INVALID", cycCode);

        // 5. STACKED roofs overlapping vertically in shared XZ (non-overlapping masses!)
        var mB = massComp("m_b", 3, 5, 3, 9, 9, 3, Map.of());
        var rOv1 = roofComp("r_ov1", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 5, "roof_tier_order", 1, "roof_tier_relation", "stacked"));
        var rOv2 = roofComp("r_ov2", "m_b", "hip", 3, 7, 3, 9, 9, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));
        AssemblyCompileDiagnostics.clear();
        assertTrue(ComponentPlanCompiler.compile(planWithComponents(List.of(mLower, mB, rOv1, rOv2))).isEmpty());
        String overlapCode = AssemblyCompileDiagnostics.get().code();
        assertEquals("E_ROOF_GEOMETRY_CONFLICT", overlapCode);

        recordDT("DT14_resolved_multi_tier_layout_invalid_rejections", null, Map.of(
                "invertedOrderCode", invCode,
                "missingUpperHostCode", missingCode,
                "selfRefCode", selfCode,
                "cycleCode", cycCode,
                "stackedOverlapCode", overlapCode));
    }

    // ── DT15: Executable Asset Snapshot Fidelity (Fingerprints, Collision, Rotation/Mirror Gate) ──

    @Test void dt15_executableAssetSnapshotFidelity() {
        var builtin = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        List<ComponentLibrarySnapshot.FrozenBlock> blocks = List.of(
                new ComponentLibrarySnapshot.FrozenBlock(List.of(0, 0, 0), "minecraft:gold_block", Map.of()));

        // 1. Distinct geometryFingerprint vs executionFingerprint
        var aRot = ComponentLibrarySnapshot.createExecutableAsset(
                "player_finial_a", "CONNECTOR", List.of(1, 1, 1), "BOTTOM_CENTER",
                Map.of("primary", "minecraft:gold_block"), blocks, true, true,
                ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        var aNoRot = ComponentLibrarySnapshot.createExecutableAsset(
                "player_finial_a", "CONNECTOR", List.of(1, 1, 1), "BOTTOM_CENTER",
                Map.of("primary", "minecraft:gold_block"), blocks, false, false,
                ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        assertEquals(aRot.metadata().geometryFingerprint(), aNoRot.metadata().geometryFingerprint(),
                "Identical blocks must share geometryFingerprint");
        assertNotEquals(aRot.metadata().executionFingerprint(), aNoRot.metadata().executionFingerprint(),
                "Different transform capability flags must produce distinct executionFingerprint");

        // 2. Player vs builtin ID collision rejected
        var colliding = ComponentLibrarySnapshot.createExecutableAsset(
                "chinese_dougong_small", "CONNECTOR", List.of(1, 1, 1), "BOTTOM_CENTER",
                Map.of(), blocks, true, true, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        assertThrows(IllegalArgumentException.class, () -> builtin.withPlayerExecutableAssets(List.of(colliding)));

        // 3. Metadata-only entry cannot masquerade as executable
        var fakeExecMeta = new ComponentLibrarySnapshot.AssetCatalogEntry(
                "meta_only_piece", "CONNECTOR", List.of(1, 1, 1), "BOTTOM_CENTER",
                Map.of(), 1, true, true, "deadbeef",
                ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT, true);
        var metaSnap = builtin.withPlayerSnapshotEntries(List.of(fakeExecMeta));
        assertFalse(metaSnap.find("meta_only_piece").orElseThrow().executable());
        assertTrue(metaSnap.findExecutable("meta_only_piece").isEmpty());

        // 4. supportsRotation=false & supportsMirror=false enforced in RoofTopologyComponentExecutor!
        var snapNoRot = builtin.withPlayerExecutableAssets(List.of(aNoRot));
        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of());
        var rRot = roofComp("r0", "m0", "pyramid", 0, 4, 0, 11, 11, Map.of(
                "roof_height", 4,
                "roof_topology_components", List.of(Map.of(
                        "kind", "library_instance", "asset_id", "player_finial_a",
                        "rotation_steps", 1, "strict_attachment", false))));
        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> rotFail = ComponentPlanCompiler.withLibrarySnapshot(snapNoRot,
                () -> ComponentPlanCompiler.compile(planWithComponents(List.of(m, rRot))));
        assertTrue(rotFail.isEmpty(), "rotation_steps=1 must fail when supportsRotation=false");
        assertEquals("E_ROOF_COMPONENT_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        var rMir = roofComp("r0", "m0", "pyramid", 0, 4, 0, 11, 11, Map.of(
                "roof_height", 4,
                "roof_topology_components", List.of(Map.of(
                        "kind", "library_instance", "asset_id", "player_finial_a",
                        "mirror_x", true, "strict_attachment", false))));
        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> mirFail = ComponentPlanCompiler.withLibrarySnapshot(snapNoRot,
                () -> ComponentPlanCompiler.compile(planWithComponents(List.of(m, rMir))));
        assertTrue(mirFail.isEmpty(), "mirror_x=true must fail when supportsMirror=false");
        assertEquals("E_ROOF_COMPONENT_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        recordDT("DT15_executable_asset_snapshot_fidelity", null, Map.of(
                "distinctExecutionFingerprint", !aRot.metadata().executionFingerprint().equals(aNoRot.metadata().executionFingerprint()),
                "builtinCollisionRejected", true,
                "metadataOnlyForcedNonExecutable", !metaSnap.find("meta_only_piece").orElseThrow().executable(),
                "rotationUnsupportedRejected", rotFail.isEmpty(),
                "mirrorUnsupportedRejected", mirFail.isEmpty()));
    }

    // ── DT16: Historical Single-Tier Identity & Legacy Double-Eave Freeze ───────────────────────

    @Test void dt16_historicalSingleTierAndLegacyDoubleEaveFreeze() {
        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of());
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 11, 11, Map.of("roof_height", 4));
        List<BlockPatch> single = ComponentPlanCompiler.compile(planWithComponents(List.of(m, r)));
        assertFalse(single.isEmpty());
        var env = RoofCompositionAudit.lastTierEnvelopes().get("r0");
        assertNotNull(env);
        assertFalse(env.tierSpec().explicitlyAuthored());
        assertEquals(0, env.occludedColumnCount());
        assertTrue(env.penetratedByHostIds().isEmpty());

        // Legacy RoofGenerator double_eave remains transparently frozen (never silently rerouted)!
        var legacy = roofComp("r_legacy", "m0", "double_eave", 0, 4, 0, 11, 11, Map.of("roof_height", 5));
        AssemblyCompileDiagnostics.clear();
        List<BlockPatch> legacyPatches = ComponentPlanCompiler.compile(planWithComponents(List.of(m, legacy)));
        var legacyGap = AssemblyCompileDiagnostics.get();
        boolean legacyFrozen = legacyPatches.isEmpty() || legacyGap != null
                || RoofCompositionAudit.lastTopology("r_legacy") == null;
        assertTrue(legacyFrozen, "Legacy double_eave must remain frozen and never silently hijack independent multi-tier path");

        recordDT("DT16_historical_single_tier_and_double_eave_freeze", single, Map.of(
                "singleTierExplicitlyAuthored", env.tierSpec().explicitlyAuthored(),
                "singleTierOccludedColumns", env.occludedColumnCount(),
                "legacyDoubleEaveFrozen", legacyFrozen));
    }
}
