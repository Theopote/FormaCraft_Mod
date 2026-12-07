package com.formacraft.server.compiler;

import com.formacraft.common.component.ComponentCategory;
import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentStorage;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;

/**
 * Phase 02.4.3-D.2 — Inter-Tier Architectural Organization &amp; General Component Attachment Evidence (IT01–IT16).
 */
class InterTierProductionD2Test {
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
        GeneralArchitecturalAttachmentExecutor.clearAudit();
        RoofCompositionAudit.setCaptureFinalState(true);
    }

    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeD2Evidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("inter-tier-d2-evidence.json"),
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

    private static LlmPlan planOf(Component... comps) {
        return plan(new Vec3i(0, 0, 0), comps);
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

    private static void recordIT(String id, List<BlockPatch> all, Map<String, Object> extra) {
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
        var dom = GeneralArchitecturalAttachmentExecutor.lastDomainGraph();
        if (dom != null && !dom.edges().isEmpty()) {
            m.put("interTierDomain", dom.toEvidenceMap());
        }
        if (extra != null) m.putAll(extra);
        EVIDENCE.put(id, m);
    }

    private static int countBlockInBox(List<BlockPatch> all, String blockSubstr,
                                       int x0, int x1, int y0, int y1, int z0, int z1) {
        int c = 0;
        for (BlockPatch p : finalOccupied(all)) {
            if (p.dx() >= x0 && p.dx() <= x1 && p.dy() >= y0 && p.dy() <= y1
                    && p.dz() >= z0 && p.dz() <= z1
                    && p.targetBlock() != null && p.targetBlock().contains(blockSubstr)) {
                c++;
            }
        }
        return c;
    }

    // ── IT01: L-shape upper host penetrates lower roof; L-cutout corner retains intact roof ─────

    @Test void it01_lshapeUpperHostPreservesCutoutCornerRoof() {
        var mLower = massComp("m_lower", 0, 0, 0, 21, 21, 5, Map.of());
        // L-shape upper mass at (5, 5, 5), size 11x11 (X=5..15, Z=5..15) with SE cutout (X=11..15, Z=11..15)
        var mUpperL = massComp("m_upper_l", 5, 5, 5, 11, 11, 8, Map.of(
                "plan_type", "l_shape", "l_cutout_width", 5, "l_cutout_depth", 5,
                "wall_block", "minecraft:polished_andesite"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 21, 21, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper_l"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpperL, rLower));
        assertFalse(patches.isEmpty(), () -> "IT01 compile failed: " + AssemblyCompileDiagnostics.get());

        // Inside solid NW arm of L-shape (X=6..9, Z=6..9, Y=5..10): ZERO lower-roof debris!
        int debrisInSolidArm = countBlockInBox(patches, "deepslate_tile", 6, 9, 5, 10, 6, 9);
        assertEquals(0, debrisInSolidArm, "Solid L-shape arm must have zero lower-roof debris");

        // Inside L-cutout corner (where L-shape has NO mass — check resolved footprint): lower roof MUST survive!
        var dom = MultiTierRoofContract.ResolvedPenetrationDomain.fromHostComponent(
                "m_upper_l", mUpperL, 5, 5, 5, 11, 8, 11);
        int cutoutRoofVoxels = 0;
        for (BlockPatch p : finalOccupied(patches)) {
            if (p.dx() >= 5 && p.dx() <= 15 && p.dz() >= 5 && p.dz() <= 15 && p.dy() >= 5
                    && !dom.containsXz(p.dx(), p.dz())
                    && p.targetBlock().contains("deepslate_tile")) {
                cutoutRoofVoxels++;
            }
        }
        assertTrue(cutoutRoofVoxels > 0, "Cutout corner of L-shape upper host must preserve lower roof voxels!");

        writeBuildingVoxelJson("it01_lshape_upper_host.json", "IT01 L-Shape Upper Host Penetration", patches);
        recordIT("IT01_lshape_upper_host_preserves_cutout_roof", patches, Map.of(
                "debrisInSolidArm", debrisInSolidArm,
                "preservedCutoutRoofVoxels", cutoutRoofVoxels));
    }

    // ── IT02: CSG Subtract & Union upper host preserves lower roof outside real post-CSG solid ──

    @Test void it02_csgSubtractUpperHostPreservesSubtractedVoid() {
        // 1. Verify ResolvedPenetrationDomain & 3D topology clipping directly respect CSG subtract voids!
        List<Map<String, Object>> subOps = List.of(
                Map.of("op", "union", "shape", "box",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 9, "depth", 9, "height", 8)),
                Map.of("op", "subtract", "shape", "box",
                        "offset", Map.of("x", 4, "y", 0, "z", 4),
                        "dimensions", Map.of("width", 5, "depth", 5, "height", 8)));
        var mSub = massComp("m_upper_sub", 5, 5, 5, 9, 9, 8, Map.of("replace_envelope", true, "masses", subOps));
        var subDom = MultiTierRoofContract.ResolvedPenetrationDomain.fromHostComponent(
                "m_upper_sub", mSub, 5, 5, 5, 9, 8, 9);
        assertTrue(subDom.containsVoxel(6, 6, 6), "Solid CSG arm must be inside penetration domain");
        assertFalse(subDom.containsVoxel(11, 6, 11), "CSG-subtracted notch must be EXCLUDED from penetration domain");

        // 2. End-to-end compile with a 2-part CSG union L-mass (empty SE quadrant X=10..13, Z=10..13):
        //    solid arms carve lower roof cleanly while empty post-CSG quadrant preserves lower roof voxels!
        var mLower = massComp("m_lower", 0, 0, 0, 19, 19, 5, Map.of());
        List<Map<String, Object>> csgUnionL = List.of(
                Map.of("op", "union", "shape", "box",
                        "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 9, "depth", 4, "height", 8)),
                Map.of("op", "union", "shape", "box",
                        "offset", Map.of("x", 0, "y", 0, "z", 4),
                        "dimensions", Map.of("width", 4, "depth", 5, "height", 8)));
        var mUpperCsg = massComp("m_upper_csg", 5, 5, 5, 9, 9, 8, Map.of(
                "replace_envelope", true,
                "masses", csgUnionL, "wall_block", "minecraft:white_concrete"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 19, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper_csg"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpperCsg, rLower));
        assertFalse(patches.isEmpty(), () -> "IT02 compile failed: " + AssemblyCompileDiagnostics.get());

        // Inside solid CSG arm (X=6..8, Z=6..7, Y=5..10): ZERO lower-roof debris!
        int debrisInSolid = countBlockInBox(patches, "deepslate_tile", 6, 8, 5, 10, 6, 7);
        assertEquals(0, debrisInSolid, "Solid CSG region must have zero lower-roof debris");
        // Inside empty SE quadrant of CSG bounding box (X=10..13, Z=10..13, Y=5..10): lower roof MUST survive!
        int preservedInNotch = countBlockInBox(patches, "deepslate_tile", 10, 13, 5, 10, 10, 13);
        assertTrue(preservedInNotch > 0, "Empty post-CSG concave quadrant must preserve lower-roof voxels");

        recordIT("IT02_csg_subtract_upper_host_preserves_void_roof", patches, Map.of(
                "csgSubtractExcludedFromDomain", !subDom.containsVoxel(11, 6, 11),
                "debrisInSolid", debrisInSolid,
                "preservedInCsgConcaveQuadrant", preservedInNotch));
    }

    // ── IT03: Finite-height upper host does NOT delete roof voxels above its maxY ───────────────

    @Test void it03_finiteHeightUpperHostPreservesRoofAboveMaxY() {
        var dom = new MultiTierRoofContract.ResolvedPenetrationDomain("m_short", 5, 10, 5, 6, 5, 10);
        assertTrue(dom.containsVoxel(7, 5, 7));
        assertTrue(dom.containsVoxel(7, 6, 7));
        assertFalse(dom.containsVoxel(7, 7, 7), "ResolvedPenetrationDomain must respect maxY and never carve above host top");
        assertFalse(dom.containsPoint3d(7.0, 8.0, 7.0), "3D topology clipping must respect maxY");

        // End-to-end compile: short 2-block-tall mass (Y=5..6) inside a steeper roof (Y=4..10)
        var mLower = massComp("m_lower", 0, 0, 0, 17, 17, 5, Map.of());
        var mShort = massComp("m_short", 6, 5, 6, 5, 5, 2, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 6, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_short"));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mShort, rLower));
        assertFalse(patches.isEmpty(), () -> "IT03 compile failed: " + AssemblyCompileDiagnostics.get());
        // Roof apex at Y=8..10 directly above m_short (maxY=6) MUST survive!
        int roofAboveShort = countBlockInBox(patches, "deepslate_tile", 6, 10, 7, 10, 6, 10);
        assertTrue(roofAboveShort > 0, "Lower roof voxels strictly above finite-height upper host maxY must survive");

        recordIT("IT03_finite_height_upper_host_preserves_roof_above_maxy", patches, Map.of(
                "roofVoxelsPreservedAboveHostMaxY", roofAboveShort));
    }

    // ── IT04: Main ridge split into 2 segments preserves sourceEdgeId lineage & skips buried ends ──

    @Test void it04_mainRidgeSplitLineagePreserved() {
        var mLower = massComp("m_lower", 0, 0, 0, 23, 13, 5, Map.of());
        // Centered narrow 5x5 tower (X=9..13, Z=4..8) splits main_ridge into west & east sub-segments!
        var mUpper = massComp("m_upper", 9, 5, 4, 5, 5, 8, Map.of("wall_block", "minecraft:polished_andesite"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 23, 13, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "tier_1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper",
                "roof_ridge_components", List.of(
                        Map.of("role", "ridge_crest", "material", "minecraft:gold_block",
                                "target_edges", List.of("main_ridge"), "strict_attachment", false),
                        Map.of("role", "ridge_terminal", "material", "minecraft:copper_block",
                                "target_edges", List.of("main_ridge"), "strict_attachment", false))));
        var rUpper = roofComp("r_upper", "m_upper", "pyramid", 9, 12, 4, 5, 5, Map.of(
                "roof_height", 3, "roof_block", "minecraft:terracotta",
                "roof_tier_id", "tier_2", "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpper, rLower, rUpper));
        assertFalse(patches.isEmpty(), () -> "IT04 compile failed: " + AssemblyCompileDiagnostics.get());

        var topoLower = RoofCompositionAudit.lastTopology("r_lower");
        assertNotNull(topoLower);
        var mainSegs = topoLower.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE);
        assertEquals(2, mainSegs.size(), "Centered 5x5 tower must split long main_ridge into 2 surviving sub-edges");
        for (var seg : mainSegs) {
            assertEquals("main_ridge", seg.effectiveSourceEdgeId(), "Split sub-edge must preserve sourceEdgeId='main_ridge'");
        }
        // Verify original target_edges=["main_ridge"] matched BOTH west (x<=8) and east (x>=14) segments!
        var ridgeExec = RoofRidgeComponentExecutor.lastExecution("r_lower");
        assertNotNull(ridgeExec);
        boolean hasWestGold = ridgeExec.patches().stream().anyMatch(p -> p.targetBlock().contains("gold_block") && p.dx() <= 8);
        boolean hasEastGold = ridgeExec.patches().stream().anyMatch(p -> p.targetBlock().contains("gold_block") && p.dx() >= 14);
        assertTrue(hasWestGold && hasEastGold, "Original target_edges=['main_ridge'] must match BOTH split segments");
        // Verify NO ridge_terminal copper_block placed on buried pen_trunc_* vertices (x=8 or x=14)!
        long buriedTerminals = ridgeExec.patches().stream()
                .filter(p -> p.targetBlock().contains("copper_block") && (p.dx() == 8 || p.dx() == 14)).count();
        assertEquals(0, buriedTerminals, "Buried pen_trunc_* endpoints must not auto-generate ridge terminals");

        writeBuildingVoxelJson("it04_off_center_split_ridge.json", "IT04 Split Main Ridge Lineage Preservation", patches);
        recordIT("IT04_main_ridge_split_lineage_preserved", patches, Map.of(
                "splitMainRidgeCount", mainSegs.size(),
                "sourceEdgeIds", mainSegs.stream().map(RoofTopology.RoofEdge::effectiveSourceEdgeId).toList(),
                "matchedBothSegments", hasWestGold && hasEastGold,
                "buriedTerminalsPlaced", buriedTerminals));
    }

    // ── IT05: Two independent towers use independent tier_order sequences ───────────────────────

    @Test void it05_twoIndependentTowersOwnTierOrders() {
        // Raised hall (tier_order=1 at Y=12) beside a separate 2-tier tower (tier_order=1 at Y=4, tier_order=2 at Y=10)
        var mHall = massComp("m_hall", 0, 0, 0, 11, 11, 13, Map.of());
        var rHall = roofComp("r_hall", "m_hall", "hip", 0, 12, 0, 11, 11, Map.of(
                "roof_height", 4, "roof_tier_id", "hall_t1", "roof_tier_order", 1, "roof_tier_relation", "independent"));

        var mTow1 = massComp("m_tow1", 18, 0, 0, 11, 11, 5, Map.of());
        var mTow2 = massComp("m_tow2", 20, 5, 2, 7, 7, 6, Map.of());
        var rTow1 = roofComp("r_tow1", "m_tow1", "hip", 18, 4, 0, 11, 11, Map.of(
                "roof_height", 4, "roof_tier_id", "tow_t1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_tow2"));
        var rTow2 = roofComp("r_tow2", "m_tow2", "pyramid", 20, 10, 2, 7, 7, Map.of(
                "roof_height", 4, "roof_tier_id", "tow_t2", "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mHall, rHall, mTow1, mTow2, rTow1, rTow2));
        assertFalse(patches.isEmpty(), () -> "IT05 independent tower grouping failed: " + AssemblyCompileDiagnostics.get());
        assertEquals(3, RoofCompositionAudit.lastTierEnvelopes().size());

        recordIT("IT05_two_independent_towers_own_tier_orders", patches, Map.of(
                "independentRoofsCompiled", RoofCompositionAudit.lastTierEnvelopes().size()));
    }

    // ── IT06: One lower podium penetrated by TWO distinct upper towers (1:N branching) ──────────

    @Test void it06_singleLowerHostMultipleUpperHosts() {
        var mPodium = massComp("m_podium", 0, 0, 0, 27, 15, 5, Map.of());
        var mTowW = massComp("m_tow_w", 4, 5, 4, 7, 7, 8, Map.of());
        var mTowE = massComp("m_tow_e", 16, 5, 4, 7, 7, 8, Map.of());
        var rPodium = roofComp("r_podium", "m_podium", "hip", 0, 4, 0, 27, 15, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_id", "podium_t1", "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host",
                "upper_host_ids", List.of("m_tow_w", "m_tow_e")));
        var rTowW = roofComp("r_tow_w", "m_tow_w", "pyramid", 4, 12, 4, 7, 7, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));
        var rTowE = roofComp("r_tow_e", "m_tow_e", "pyramid", 16, 12, 4, 7, 7, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mPodium, mTowW, mTowE, rPodium, rTowW, rTowE));
        assertFalse(patches.isEmpty(), () -> "IT06 multi-host penetration failed: " + AssemblyCompileDiagnostics.get());
        assertEquals(0, countBlockInBox(patches, "deepslate_tile", 4, 10, 5, 10, 4, 10));
        assertEquals(0, countBlockInBox(patches, "deepslate_tile", 16, 22, 5, 10, 4, 10));
        var env = RoofCompositionAudit.lastTierEnvelopes().get("r_podium");
        assertEquals(List.of("m_tow_w", "m_tow_e"), env.penetratedByHostIds());

        recordIT("IT06_single_lower_host_multiple_upper_hosts", patches, Map.of(
                "penetratedByHostIds", env.penetratedByHostIds()));
    }

    // ── IT07: Decorative / non-structural component rejected as upper_host_id ───────────────────

    @Test void it07_decorComponentRejectedAsPenetratingHost() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of());
        var decor = new Component("DECOR_DETAIL", "main", new Vec3i(5, 5, 5), new Dimensions(3, 3, 4), List.of(),
                Map.of("component_id", "d_lantern", "host_id", "m_lower"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host",
                "upper_host_id", "d_lantern"));

        List<BlockPatch> out = ComponentPlanCompiler.compile(planOf(mLower, decor, rLower));
        assertTrue(out.isEmpty(), "Non-structural DECOR_DETAIL must be rejected as upper_host_id");
        assertEquals("E_ROOF_TIER_INVALID", AssemblyCompileDiagnostics.get().code());

        recordIT("IT07_decor_component_rejected_as_upper_host", null, Map.of(
                "failureCode", AssemblyCompileDiagnostics.get().code(),
                "failureMessage", AssemblyCompileDiagnostics.get().message()));
    }

    // ── IT08: Open inter-tier colonnade & connected beam ring ───────────────────────────────────

    @Test void it08_interTierOpenColonnadeAndBeamRing() {
        var mLower = massComp("m_lower", 0, 0, 0, 17, 17, 5, Map.of(
                "inter_tier_attachments", List.of(
                        Map.of("kind", "colonnade", "material", "minecraft:spruce_log",
                                "spacing", 4, "height", 4, "outward_offset", -1, "strict_attachment", false),
                        Map.of("kind", "beam_ring", "material", "minecraft:dark_oak_planks",
                                "height", 4, "outward_offset", -1, "strict_attachment", false))));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 3, "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var mUpper = massComp("m_upper", 5, 5, 5, 7, 7, 5, Map.of("wall_block", "minecraft:white_concrete"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 5, 9, 5, 7, 7, Map.of(
                "roof_height", 4, "roof_block", "minecraft:terracotta",
                "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, rLower, mUpper, rUpper));
        assertFalse(patches.isEmpty(), () -> "IT08 compile failed: " + AssemblyCompileDiagnostics.get());
        var attachExec = GeneralArchitecturalAttachmentExecutor.lastExecution("m_lower");
        assertNotNull(attachExec);
        assertTrue(attachExec.patches().size() >= 20, "Colonnade + beam_ring must place real connected voxels");
        // Verify open inter-tier gallery walkway between colonnade ring (x=1) and upper mass (x=5) stays open air!
        boolean galleryOpen = finalOccupied(patches).stream().noneMatch(p -> p.dx() == 3 && p.dy() == 8 && p.dz() == 8);
        assertTrue(galleryOpen, "Open colonnade gallery must remain unobstructed air");

        writeBuildingVoxelJson("it08_double_tier_pavilion.json", "IT08 Double-Tier Open Colonnade Pavilion", patches);
        recordIT("IT08_inter_tier_open_colonnade_and_beam_ring", patches, Map.of(
                "attachmentPlacedCount", attachExec.patches().size(),
                "galleryOpenAir", galleryOpen));
    }

    // ── IT09: Enclosed inter-tier walls with FACADE_WINDOWS ─────────────────────────────────────

    @Test void it09_enclosedInterTierWallsAndWindows() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 4, 5, 4, 11, 9, 7, Map.of("wall_block", "minecraft:bricks"));
        var winUpper = new Component("FACADE_WINDOWS", "main", new Vec3i(4, 7, 4), new Dimensions(11, 9, 4), List.of(),
                Map.of("component_id", "win_upper", "host_id", "m_upper", "window_block", "minecraft:glass_pane"));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 17, Map.of(
                "roof_height", 5, "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 4, 11, 4, 11, 9, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpper, winUpper, rLower, rUpper));
        assertFalse(patches.isEmpty(), () -> "IT09 compile failed: " + AssemblyCompileDiagnostics.get());
        boolean hasGlass = finalOccupied(patches).stream().anyMatch(p -> p.targetBlock().contains("glass") && p.dy() >= 7);
        assertTrue(hasGlass, "Inter-tier upper story windows must compile cleanly");

        recordIT("IT09_enclosed_inter_tier_walls_and_windows", patches, Map.of("hasInterTierWindows", hasGlass));
    }

    // ── IT10: Setback terrace railing with explicit open side ───────────────────────────────────

    @Test void it10_setbackTerraceRailingAndOpening() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:oak_fence",
                        "open_sides", List.of("south"), "strict_attachment", false))));
        var mUpper = massComp("m_upper", 4, 5, 4, 7, 7, 6, Map.of());
        var rUpper = roofComp("r_upper", "m_upper", "pyramid", 4, 10, 4, 7, 7, Map.of("roof_height", 4));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpper, rUpper));
        assertFalse(patches.isEmpty(), () -> "IT10 compile failed: " + AssemblyCompileDiagnostics.get());
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m_lower");
        assertNotNull(exec);
        assertTrue(exec.patches().size() >= 20, "North/east/west terrace railings must be placed");
        // Verify south terrace edge (z=14, x=5..9, y=5) has ZERO oak_fence (honoring open_sides=["south"])!
        long southFences = exec.patches().stream().filter(p -> p.dz() == 14 && p.dx() >= 5 && p.dx() <= 9).count();
        assertEquals(0, southFences, "Explicit open_sides=['south'] must stay open without railing");

        recordIT("IT10_setback_terrace_railing_and_opening", patches, Map.of(
                "railingVoxels", exec.patches().size(), "southOpeningClear", southFences == 0));
    }

    // ── IT11: Continuous junction molding along ROOF_HOST_JUNCTION domain ───────────────────────

    @Test void it11_continuousJunctionMoldingAlongRoofHostInterface() {
        var mLower = massComp("m_lower", 0, 0, 0, 19, 19, 5, Map.of());
        var mUpper = massComp("m_upper", 5, 5, 5, 9, 9, 8, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "junction_molding", "material", "minecraft:polished_deepslate",
                        "strict_attachment", false))));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 19, 19, Map.of(
                "roof_height", 5, "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 5, 12, 5, 9, 9, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpper, rLower, rUpper));
        assertFalse(patches.isEmpty(), () -> "IT11 compile failed: " + AssemblyCompileDiagnostics.get());
        var dom = GeneralArchitecturalAttachmentExecutor.lastDomainGraph();
        long junctionEdges = dom.edges().stream()
                .filter(e -> e.kind() == InterTierArchitecturalDomain.DomainKind.ROOF_HOST_JUNCTION).count();
        assertTrue(junctionEdges >= 4, "Must extract real ROOF_HOST_JUNCTION edges on all 4 sides of upper host");
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m_upper");
        assertNotNull(exec);
        assertTrue(exec.patches().size() >= 16, "Junction molding must place continuous trim along roof-host interface");

        recordIT("IT11_continuous_junction_molding_along_roof_host_interface", patches, Map.of(
                "junctionEdgeCount", junctionEdges, "moldingVoxels", exec.patches().size()));
    }

    // ── IT12: Multi-block under-eave asset array on 3-tier tower ────────────────────────────────

    @Test void it12_underEaveMultiBlockAssetArray() {
        var m1 = massComp("m_t1", 0, 0, 0, 19, 19, 5, Map.of());
        var m2 = massComp("m_t2", 3, 5, 3, 13, 13, 8, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "under_eave_array", "asset_id", "chinese_dougong_small",
                        "spacing", 4, "vertical_offset", -1, "outward_offset", 1, "strict_attachment", false))));
        var m3 = massComp("m_t3", 6, 13, 6, 7, 7, 8, Map.of());
        var r1 = roofComp("r_t1", "m_t1", "hip", 0, 4, 0, 19, 19, Map.of(
                "roof_height", 5, "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_t2"));
        var r2 = roofComp("r_t2", "m_t2", "hip", 3, 12, 3, 13, 13, Map.of(
                "roof_height", 4, "roof_block", "minecraft:dark_oak_planks",
                "roof_tier_order", 2, "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_t3"));
        var r3 = roofComp("r_t3", "m_t3", "pyramid", 6, 20, 6, 7, 7, Map.of(
                "roof_height", 4, "roof_block", "minecraft:terracotta",
                "roof_tier_order", 3, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m1, m2, m3, r1, r2, r3));
        assertFalse(patches.isEmpty(), () -> "IT12 compile failed: " + AssemblyCompileDiagnostics.get());
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m_t2");
        assertNotNull(exec);
        assertTrue(exec.patches().size() > 0, "Under-eave multi-block dougong array must place real asset instances");

        writeBuildingVoxelJson("it12_three_tier_under_eave.json", "IT12 3-Tier Tower with Under-Eave Asset Array", patches);
        recordIT("IT12_under_eave_multi_block_asset_array", patches, Map.of(
                "underEaveAssetVoxels", exec.patches().size()));
    }

    // ── IT13: Compatible shared-edge ridge + edge-sweep coexist cleanly across roofs ────────────

    @Test void it13_compatibleSharedEdgeRidgeAndSweepCoexist() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5, Map.of());
        // Roof A: USER_EXPLICIT roof_ridge_components on VALLEY; Roof B: USER_EXPLICIT roof_topology_components on VALLEY
        var rA = roofComp("r_a", "m0", "gable", 0, 4, 2, 17, 13, Map.of(
                "roof_height", 7, "ridge_axis", "z", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_b",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                        "roof_ridge_components", "USER_EXPLICIT"),
                "roof_ridge_components", List.of(Map.of(
                        "role", "hip_ridge", "material", "minecraft:polished_deepslate",
                        "target_edge_kinds", List.of("VALLEY"), "strict_attachment", false))));
        var rB = roofComp("r_b", "m0", "gable", 2, 4, 0, 13, 17, Map.of(
                "roof_height", 7, "ridge_axis", "x", "eave_overhang", 1,
                "roof_junction_intent", "cross_gable", "roof_junction_peer_id", "r_a",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT", "roof_height", "USER_EXPLICIT",
                        "roof_topology_components", "USER_EXPLICIT"),
                "roof_topology_components", List.of(Map.of(
                        "kind", "edge_sweep", "material", "minecraft:polished_blackstone",
                        "target_edge_kinds", List.of("VALLEY"), "vertical_offset", 1, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(host, rA, rB));
        assertFalse(patches.isEmpty(), () -> "Compatible ridge + sweep layers on shared edge must coexist: " + AssemblyCompileDiagnostics.get());

        recordIT("IT13_compatible_shared_edge_ridge_and_sweep_coexist", patches, Map.of(
                "coexistedWithoutFalseConflict", true));
    }

    // ── IT14: supportsRotation=false rejects non-North auto-orientation even with rotation_steps=0 ──

    @Test void it14_supportsRotationFalseRejectsAutoOrientedEdge() {
        var builtin = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        var noRotAsset = ComponentLibrarySnapshot.createExecutableAsset(
                "fixed_north_ornament", "CONNECTOR", List.of(1, 1, 1), "BOTTOM_CENTER",
                Map.of(), List.of(new ComponentLibrarySnapshot.FrozenBlock(List.of(0, 0, 0), "minecraft:gold_block", Map.of())),
                false, true, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        var snap = builtin.withPlayerExecutableAssets(List.of(noRotAsset));

        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of());
        // rotation_steps=0 explicitly, yet targeting all 4 eaves includes East/South/West auto-rotations!
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 11, 11, Map.of(
                "roof_height", 4,
                "roof_topology_components", List.of(Map.of(
                        "kind", "component_array", "asset_id", "fixed_north_ornament",
                        "rotation_steps", 0, "spacing", 4.0, "strict_attachment", false))));

        List<BlockPatch> out = ComponentPlanCompiler.withLibrarySnapshot(snap,
                () -> ComponentPlanCompiler.compile(planOf(m, r)));
        assertTrue(out.isEmpty(), "supportsRotation=false must reject auto-oriented East/South/West edges even when rotation_steps=0");
        assertEquals("E_ROOF_COMPONENT_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        recordIT("IT14_supports_rotation_false_rejects_auto_oriented_edge", null, Map.of(
                "failureCode", AssemblyCompileDiagnostics.get().code(),
                "failureMessage", AssemblyCompileDiagnostics.get().message()));
    }

    // ── IT15: Real ComponentStorage -> Immutable Executable Snapshot -> Production Compilation ──

    @Test void it15_capturedComponentStorageSnapshotExecution(@TempDir Path tempDir) throws Exception {
        ComponentStorage.setGlobalComponentDirOverrideForTest(tempDir);
        try {
            ComponentDefinition def = new ComponentDefinition();
            def.id = "player_bracket_d2";
            def.name = "Player Bracket D2";
            def.category = ComponentCategory.GENERIC;
            def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
            def.size = new ComponentDefinition.Size();
            def.size.w = 1; def.size.h = 2; def.size.d = 1;
            var b0 = new ComponentDefinition.BlockEntry();
            b0.dx = 0; b0.dy = 0; b0.dz = 0; b0.block = "minecraft:spruce_planks";
            var b1 = new ComponentDefinition.BlockEntry();
            b1.dx = 0; b1.dy = 1; b1.dz = 0; b1.block = "minecraft:gold_block";
            def.blocks = List.of(b0, b1);

            ComponentStorage.saveComponent(tempDir, def);

            // Pre-capture immutable snapshot from ComponentStorage BEFORE pure compilation!
            ComponentLibrarySnapshot snap = ComponentLibrarySnapshot.captureFromStorage(tempDir, null);
            assertTrue(snap.isPlayerDiskStorageBound());
            assertTrue(snap.findExecutable("player_bracket_d2").isPresent());

            var m = massComp("m0", 0, 0, 0, 13, 13, 5, Map.of(
                    "inter_tier_attachments", List.of(Map.of(
                            "kind", "wall_cornice", "asset_id", "player_bracket_d2",
                            "spacing", 4, "vertical_offset", -1, "outward_offset", 1, "strict_attachment", false))));
            List<BlockPatch> patches = ComponentPlanCompiler.withLibrarySnapshot(snap,
                    () -> ComponentPlanCompiler.compile(planOf(m)));
            assertFalse(patches.isEmpty(), () -> "IT15 compile failed: " + AssemblyCompileDiagnostics.get());
            var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m0");
            assertNotNull(exec);
            assertTrue(exec.patches().size() >= 8, "Captured ComponentStorage definition must compile directly into blocks");

            recordIT("IT15_captured_component_storage_snapshot_execution", patches, Map.of(
                    "capturedAssetId", "player_bracket_d2",
                    "playerDiskStorageBound", snap.isPlayerDiskStorageBound(),
                    "placedCapturedVoxels", exec.patches().size()));
        } finally {
            ComponentStorage.setGlobalComponentDirOverrideForTest(null);
        }
    }

    // ── IT16: Historical bare building without inter_tier_attachments remains untouched ─────────

    @Test void it16_noUnauthorizedInterTierAttachmentsPreservesHistory() {
        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of());
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 11, 11, Map.of("roof_height", 4));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m, r));
        assertFalse(patches.isEmpty());
        assertNull(GeneralArchitecturalAttachmentExecutor.lastExecution("m0"));

        recordIT("IT16_no_unauthorized_inter_tier_attachments_preserves_history", patches, Map.of(
                "unauthorizedAttachmentsInserted", false));
    }
}
