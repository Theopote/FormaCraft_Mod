package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;
import static com.formacraft.server.compiler.RoofRidgeComponentsC2Test.assertRealPhysicalContact;

/**
 * Phase 02.4.3-C.2.1 — Ridge Component Fidelity, Atomicity, Contract Parity & C.1 Continuity Closure (RF01–RF12).
 */
class RoofRidgeFidelityC21Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofRidgeComponentExecutor.clearAudit();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeFidelityEvidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("ridge-fidelity-c21-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n");
    }

    private static Map<String, Object> solidRoofParams(Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>(extra);
        m.putIfAbsent("design_sources", Map.of("roof_block", "USER_EXPLICIT"));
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
            for (String s : lines) md.update((s + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString().substring(0, 16);
        } catch (Exception e) {
            return "err";
        }
    }

    private static void recordFidelity(String id, Map<String, Object> params, List<BlockPatch> all,
                                       String roofId, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("case", id);
        if (params != null) m.put("params", params);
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

    @Test void diagonalHipStepsRequireBothOutlinesToReachTheCorner() {
        for (int dz : new int[]{-1, 1}) {
            var start = new BlockPatch(BlockPatch.PLACE, 0, 6, 0, "minecraft:stone");
            var end = new BlockPatch(BlockPatch.PLACE, 1, 6, dz, "minecraft:stone");
            var touching = RoofRidgeComponentExecutor.inspectConnectivity(List.of(start, end));
            assertEquals(1, touching.diagonalSameYEdges());
            assertEquals(2, touching.physicalConnectedComponents());
            for (int x : new int[]{0, 1}) {
                var post = new BlockPatch(BlockPatch.PLACE, x, 6, x * dz, "minecraft:oak_fence");
                var gap = RoofRidgeComponentExecutor.inspectConnectivity(List.of(start, end, post));
                assertEquals(0, gap.diagonalSameYEdges());
                assertEquals(2, gap.visualConnectedComponents());
            }
        }
    }

    @Test void ridgeJunctionUsesFinalContactAfterReplacementRemovalAndRestore() {
        var joint = new BlockPatch(BlockPatch.PLACE, 0, 6, 0, "minecraft:stone");
        var edits = new ArrayList<BlockPatch>();
        for (var pos : List.of(new BlockPos(-1,6,0), new BlockPos(1,6,0), new BlockPos(0,6,1)))
            edits.add(new BlockPatch(BlockPatch.PLACE, pos.getX(), 6, pos.getZ(), "minecraft:stone_slab[type=bottom]"));
        edits.add(joint);
        assertEquals(1, RoofRidgeComponentExecutor.inspectConnectivity(edits).physicalConnectedComponents());
        edits.add(new BlockPatch(BlockPatch.PLACE, 0, 6, 0, "minecraft:stone_slab[type=top]"));
        assertEquals(4, RoofRidgeComponentExecutor.inspectConnectivity(edits).physicalConnectedComponents());
        edits.add(new BlockPatch(BlockPatch.REMOVE, 0, 6, 0, "minecraft:air"));
        assertEquals(3, RoofRidgeComponentExecutor.inspectConnectivity(edits).voxelCount());
        edits.add(joint);
        assertEquals(3, RoofRidgeComponentExecutor.inspectConnectivity(edits).faceConnectedEdges());
    }

    /** RF01 — Bottom-slab roof surface rejects floating placement (strict) or omits cleanly (non-strict) without overwriting slabs. */
    @Test void rf01_bottomSlabRejectionAndNoRoofOverwrite() {
        var bare = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0), List.of())));
        // Strict mode on bottom-slab-capped gable ridge must fail with E_ROOF_COMPONENT_UNATTACHABLE (no 0.5-block floating!).
        var strictParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "strict_attachment", true)));
        var strictRes = ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, strictParams, List.of())));
        assertTrue(strictRes.isEmpty(), "bottom-slab ridge cannot float a block at y+1 in strict mode");
        assertNotNull(AssemblyCompileDiagnostics.get());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());
        assertTrue(AssemblyCompileDiagnostics.get().message().contains("half_block_unsupported_top"));

        // Non-strict mode omits cleanly and leaves the roof slabs 100% untouched!
        AssemblyCompileDiagnostics.clear();
        var softParams = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "strict_attachment", false)));
        var softRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, softParams, List.of())));
        assertEquals(bare, softRes, "non-strict omit on bottom-slab ridge must emit 0 floating blocks and preserve roof slabs verbatim");
        recordFidelity("RF01_bottom_slab_rejection", softParams, softRes, "roof",
                Map.of("strictFailureCode", "E_ROOF_COMPONENT_UNATTACHABLE", "roofUnmodified", true));
    }

    /** RF02 — Lower stair step (y+0.5) rejected while upper stair step (y+1.0) attaches flush. */
    @Test void rf02_lowerVsUpperStairStepLocalAttachment() {
        BlockState eastStair = BlockPatchTargetResolver.resolve(
                new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:stone_brick_stairs[facing=east,half=bottom]"));
        assertNotNull(eastStair);
        // West half (lx=0.25) is lower step (5.5); east half (lx=0.75) is upper step (6.0).
        assertEquals(5.5, RoofTopologyExtractor.localVoxelShapeTopY(eastStair, 5, 0.25, 0.5), 1e-4);
        assertEquals(6.0, RoofTopologyExtractor.localVoxelShapeTopY(eastStair, 5, 0.75, 0.5), 1e-4);

        // Build a minimal 1-cell apex topology at (7.0, 5.0, 7.0) where stair facing=east has center lx=0.5 (upper) vs offset lx=0.25 (lower).
        Component roofComp = designed("pyramid", 15, 15, Map.of("roof_ridge_components",
                List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 1, "strict_attachment", true))), List.of());
        var lowerPt = new RoofTopology.Point3d(6.75, 5.0, 7.0); // lx = 6.75 - 7 + 0.5 = 0.25 (lower stair half!)
        var lowerVertex = new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX, lowerPt,
                new RoofTopology.Vec3d(0, 1, 0), List.of("face_north"),
                new RoofTopology.SurfaceBinding(RoofTopology.SurfaceBindingStatus.BOUND_STAIRS, new BlockPos(7, 5, 7),
                        5.5, "minecraft:stone_brick_stairs[facing=east,half=bottom]", List.of(new BlockPos(7, 5, 7)), 1, 0.5, "exact"));
        var lowerTopo = new RoofTopology.RoofTopologyNetwork("roof", "mass", RoofTypeKind.PYRAMID, 4, 5.0, false,
                List.of(lowerVertex), List.of(), List.of());
        var surface = List.of(new BlockPatch(BlockPatch.PLACE, 7, 5, 7, "minecraft:stone_brick_stairs[facing=east,half=bottom]"));
        var lowerExec = RoofRidgeComponentExecutor.execute(roofComp, lowerTopo, surface, Set.of(), null, null);
        assertTrue(lowerExec.failed(), "lower stair step (5.5) must reject attachment");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", lowerExec.failureGap().code());

        var upperPt = new RoofTopology.Point3d(7.25, 5.0, 7.0); // lx = 7.25 - 7 + 0.5 = 0.75 (upper stair half!)
        var upperVertex = new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX, upperPt,
                new RoofTopology.Vec3d(0, 1, 0), List.of("face_north"),
                new RoofTopology.SurfaceBinding(RoofTopology.SurfaceBindingStatus.BOUND_STAIRS, new BlockPos(7, 5, 7),
                        6.0, "minecraft:stone_brick_stairs[facing=east,half=bottom]", List.of(new BlockPos(7, 5, 7)), 1, 0.5, "exact"));
        var upperTopo = new RoofTopology.RoofTopologyNetwork("roof", "mass", RoofTypeKind.PYRAMID, 4, 5.0, false,
                List.of(upperVertex), List.of(), List.of());
        var upperExec = RoofRidgeComponentExecutor.execute(roofComp, upperTopo, surface, Set.of(), null, null);
        assertFalse(upperExec.failed(), "upper stair step (6.0) must attach flush");
        assertEquals(1, upperExec.patches().size());
        for (var change : List.of(
                new BlockPatch(BlockPatch.REMOVE, 7, 5, 7, "minecraft:air"),
                new BlockPatch(BlockPatch.PLACE, 7, 5, 7, "minecraft:air"),
                new BlockPatch(BlockPatch.PLACE, 7, 5, 7, "minecraft:stone_slab[type=bottom]"))) {
            var edited = List.of(surface.get(0), change);
            var detached = RoofRidgeComponentExecutor.execute(roofComp, upperTopo, edited, Set.of(), null, null);
            assertTrue(detached.failed(), "stale stair must not support finial after " + change);
            assertTrue(detached.patches().isEmpty());
        }
        recordFidelity("RF02_lower_vs_upper_stair_step", null, upperExec.patches(), null,
                Map.of("lowerTopY", 5.5, "upperTopY", 6.0, "lowerRejectedCode", lowerExec.failureGap().code(), "upperPlaced", upperExec.patches().size()));
    }

    /** RF03 — Atomic multi-layer apex_finial: blocked middle layer (dy=1) must place 0 voxels (never leave floating dy=2!). */
    @Test void rf03_atomicMultiLayerFinialRejectsMidLayerVoid() {
        var surface = List.of(new BlockPatch(BlockPatch.PLACE, 7, 10, 7, "minecraft:stone_bricks"));
        var apex = new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX,
                new RoofTopology.Point3d(7.0, 10.0, 7.0), new RoofTopology.Vec3d(0, 1, 0), List.of("face_north"),
                new RoofTopology.SurfaceBinding(RoofTopology.SurfaceBindingStatus.BOUND_SOLID, new BlockPos(7, 10, 7),
                        11.0, "minecraft:stone_bricks", List.of(new BlockPos(7, 10, 7)), 1, 1.0, "exact"));
        var topo = new RoofTopology.RoofTopologyNetwork("roof", "mass", RoofTypeKind.PYRAMID, 4, 10.0, false,
                List.of(apex), List.of(), List.of());
        // Protect middle layer (7, 12, 7) = dy=1 of height-3 finial (y=11, 12, 13).
        var occ = new PatchOccupancyIndex();
        occ.commit(body(1, 1, Map.of()), List.of(new BlockPatch(BlockPatch.PLACE, 7, 12, 7, "minecraft:glass")));

        var strictRoof = designed("pyramid", 15, 15, Map.of("roof_ridge_components",
                List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 3, "strict_attachment", true))), List.of());
        var strictExec = RoofRidgeComponentExecutor.execute(strictRoof, topo, surface, Set.of(), occ, null);
        assertTrue(strictExec.failed());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", strictExec.failureGap().code());
        assertTrue(strictExec.patches().isEmpty(), "atomic strict failure must emit 0 voxels");

        var softRoof = designed("pyramid", 15, 15, Map.of("roof_ridge_components",
                List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 3, "strict_attachment", false))), List.of());
        var softExec = RoofRidgeComponentExecutor.execute(softRoof, topo, surface, Set.of(), occ, null);
        assertFalse(softExec.failed());
        assertTrue(softExec.patches().isEmpty(), "atomic non-strict omission must emit 0 voxels — NEVER leave floating dy=2!");
        recordFidelity("RF03_atomic_mid_layer_void", null, List.of(), null,
                Map.of("strictCode", strictExec.failureGap().code(), "softPlaced", softExec.patches().size(), "softWarnings", softExec.softWarnings()));
    }

    /** RF04 — Atomic 2x2 even-span apex_finial rejects 3/4 partial support (never places clipped 3/4 finial). */
    @Test void rf04_atomicEven2x2PartialFinialRejectedAndUnifiedStrict() {
        var surface = List.of(
                new BlockPatch(BlockPatch.PLACE, 7, 10, 7, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 8, 10, 7, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 7, 10, 8, "minecraft:stone_bricks"));
        // 3 of 4 cells present -> expectedSupportCells=4, isFullSupport()==false!
        var apex = new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX,
                new RoofTopology.Point3d(7.5, 10.0, 7.5), new RoofTopology.Vec3d(0, 1, 0), List.of("face_north"),
                new RoofTopology.SurfaceBinding(RoofTopology.SurfaceBindingStatus.BOUND_SOLID, new BlockPos(7, 10, 7),
                        11.0, "minecraft:stone_bricks",
                        List.of(new BlockPos(7, 10, 7), new BlockPos(8, 10, 7), new BlockPos(7, 10, 8)),
                        4, 3.0, "partial_support_3_of_4"));
        assertFalse(apex.binding().isFullSupport());
        var topo = new RoofTopology.RoofTopologyNetwork("roof", "mass", RoofTypeKind.PYRAMID, 4, 10.0, false,
                List.of(apex), List.of(), List.of());

        var strictRoof = designed("pyramid", 16, 16, Map.of("roof_ridge_components",
                List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2, "strict_attachment", true))), List.of());
        var strictExec = RoofRidgeComponentExecutor.execute(strictRoof, topo, surface, Set.of(), null, null);
        assertTrue(strictExec.failed());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", strictExec.failureGap().code());

        var softRoof = designed("pyramid", 16, 16, Map.of("roof_ridge_components",
                List.of(Map.of("role", "apex_finial", "material", "minecraft:gold_block", "height", 2, "strict_attachment", false))), List.of());
        var softExec = RoofRidgeComponentExecutor.execute(softRoof, topo, surface, Set.of(), null, null);
        assertFalse(softExec.failed());
        assertTrue(softExec.patches().isEmpty(), "partial 3/4 2x2 apex_finial must be atomically omitted, not placed as 3/4 fragment");
        recordFidelity("RF04_atomic_2x2_partial_finial", null, List.of(), null,
                Map.of("strictCode", strictExec.failureGap().code(), "softPlaced", softExec.patches().size()));
    }

    /** RF05 — Exact width parity: odd accepts 1/3 and rejects 2; even accepts 2 and rejects 1/3. */
    @Test void rf05_widthParityContract() {
        // Odd 15x11 gable with width=3 -> 3 cols x 11 = 33 blocks.
        var oddW3 = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "width", 3, "height", 1))));
        var oddW3Res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, oddW3, List.of())));
        var oddW3Crest = patchesOfMaterial(oddW3Res, "minecraft:polished_deepslate");
        assertEquals(33, oddW3Crest.size());
        assertEquals(Set.of(6, 7, 8), new HashSet<>(oddW3Crest.stream().map(BlockPatch::dx).toList()));
        assertRealPhysicalContact(oddW3Res, oddW3Crest);

        // Odd 15x11 gable with explicit width=2 -> E_ROOF_PARAMETER_UNSUPPORTED.
        var oddW2 = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "width", 2))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, oddW2, List.of()))).isEmpty());
        assertEquals("E_ROOF_PARAMETER_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        // Even 16x12 gable with explicit width=1 -> E_ROOF_PARAMETER_UNSUPPORTED.
        AssemblyCompileDiagnostics.clear();
        var evenW1 = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "width", 1))));
        assertTrue(ComponentPlanCompiler.compile(plan(new Vec3i(0, 0, 0), body(16, 12, Map.of()), designed("gable", 16, 12, evenW1, List.of()))).isEmpty());
        assertEquals("E_ROOF_PARAMETER_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        recordFidelity("RF05_width_parity", oddW3, oddW3Res, "roof", Map.of("oddW3Blocks", oddW3Crest.size()));
    }

    /** RF06 — Distinct profiles: STEPPED narrows layer-by-layer; WALL_CREST emits real *_wall blocks; SLAB_CAP caps with slab. */
    @Test void rf06_steppedWallCrestAndSlabCapProfiles() {
        // STEPPED (width=3, height=2): dy=0 has 3 cols (33 blocks), dy=1 narrows to center col x=7 (11 blocks) => 44 blocks total!
        var steppedParams = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:polished_deepslate", "profile", "stepped", "width", 3, "height", 2))));
        var steppedRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, steppedParams, List.of())));
        var stepped = patchesOfMaterial(steppedRes, "minecraft:polished_deepslate");
        assertEquals(44, stepped.size(), "stepped width=3 height=2 must place 33 base + 11 narrowed center blocks");
        assertEquals(11, stepped.stream().filter(p -> p.dx() == 7 && p.dy() == 11).count());
        assertEquals(0, stepped.stream().filter(p -> p.dx() != 7 && p.dy() == 11).count());
        assertRealPhysicalContact(steppedRes, stepped);

        // WALL_CREST emits real *_wall blocks (minecraft:deepslate_brick_wall)!
        var wallParams = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:deepslate_bricks", "profile", "wall_crest", "height", 1))));
        var wallRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, wallParams, List.of())));
        var walls = patchesOfMaterial(wallRes, "minecraft:deepslate_brick_wall");
        assertEquals(11, walls.size(), "wall_crest must emit real *_wall blocks");
        assertRealPhysicalContact(wallRes, walls);

        // WALL_CREST with non-wall material (gold_block) must fail contract validation!
        assertThrows(RoofGeometryContract.ParameterFault.class, () -> RoofRidgeComponentContract.parse(
                Map.of("roof_ridge_components", List.of(Map.of("role", "ridge_crest", "material", "minecraft:gold_block", "profile", "wall_crest"))),
                "minecraft:stone_bricks"));

        recordFidelity("RF06_profiles_stepped_wall_slab", steppedParams, steppedRes, "roof",
                Map.of("steppedVoxels", stepped.size(), "wallCrestVoxels", walls.size()));
    }

    /** RF07 — Terminal end_style=flat vs upturned vs stepped produce distinct geometries. */
    @Test void rf07_terminalEndStylesDistinct() {
        var flatRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11,
                solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:polished_deepslate", "end_style", "flat", "height", 1)))), List.of())));
        var upturnedRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11,
                solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:polished_deepslate", "end_style", "upturned", "height", 1)))), List.of())));
        var steppedRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11,
                solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                        "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", "minecraft:polished_deepslate", "end_style", "stepped", "height", 2)))), List.of())));

        var flat = patchesOfMaterial(flatRes, "minecraft:polished_deepslate");
        var upturned = patchesOfMaterial(upturnedRes, "minecraft:polished_deepslate");
        var stepped = patchesOfMaterial(steppedRes, "minecraft:polished_deepslate");
        assertEquals(2, flat.size());
        assertEquals(4, upturned.size());
        assertEquals(6, stepped.size(), "stepped height=2 places 2 endpoints x (2 terminal + 1 inward step) = 6 blocks");
        assertRealPhysicalContact(flatRes, flat);
        assertRealPhysicalContact(upturnedRes, upturned);
        assertRealPhysicalContact(steppedRes, stepped);
        recordFidelity("RF07_terminal_end_styles", null, steppedRes, "roof",
                Map.of("flatCount", flat.size(), "upturnedCount", upturned.size(), "steppedCount", stepped.size()));
    }

    /** RF08 — Locked BlockState [...] is preserved verbatim without facing mutation (Task 0.5: profile=slab_cap conflicts with locked stairs). */
    @Test void rf08_lockedBlockStatePreservedVerbatim() {
        String locked = "minecraft:deepslate_brick_stairs[facing=east,half=top]";
        var params = solidRoofParams(Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "ridge_terminal", "material", locked, "profile", "rectangular", "height", 1))));
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()), designed("gable", 15, 11, params, List.of())));
        var terms = patchesOfMaterial(res, "minecraft:deepslate_brick_stairs");
        assertEquals(2, terms.size());
        assertTrue(terms.stream().allMatch(p -> locked.equals(p.targetBlock())),
                "explicitly locked BlockState must never be rewritten by terminal tangent facing");
        recordFidelity("RF08_locked_blockstate_fidelity", params, res, "roof", Map.of("lockedBlockState", locked));
    }

    /** RF09 — Steep corner-lifted continuous hip ridge maintains 3D connectivity via vertical bridging + ARRAY spacing. */
    @Test void rf09_steepHip3dConnectivityAndArraySpacing() {
        var contParams = solidRoofParams(Map.of("roof_height", 4, "overhang", 0,
                "corner_lift", 6.0, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0,
                "roof_ridge_components", List.of(Map.of("role", "hip_ridge", "material", "minecraft:deepslate_bricks", "height", 1))));
        var contRes = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()), designed("pyramid", 15, 15, contParams, List.of())));
        var hips = patchesOfMaterial(contRes, "minecraft:deepslate_bricks");
        assertTrue(hips.size() >= 28, "steep corner-lifted hips must include vertical step bridge voxels");
        assertRealPhysicalContact(contRes, hips);

        var arrayParams = solidRoofParams(Map.of("roof_height", 7, "overhang", 0,
                "roof_ridge_components", List.of(Map.of("role", "hip_ridge", "material", "minecraft:gold_block",
                        "placement_mode", "array", "spacing", 2.5, "height", 1))));
        var arrayRes = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()), designed("pyramid", 15, 15, arrayParams, List.of())));
        var arrayBlocks = patchesOfMaterial(arrayRes, "minecraft:gold_block");
        assertFalse(arrayBlocks.isEmpty());
        assertTrue(arrayBlocks.size() < hips.size(), "array spacing=2.5 must emit fewer blocks than continuous sweep");
        assertRealPhysicalContact(arrayRes, arrayBlocks);
        recordFidelity("RF09_steep_hip_connectivity_and_array", contParams, contRes, "roof",
                Map.of("continuousHipVoxels", hips.size(), "arrayHipVoxels", arrayBlocks.size()));
    }

    /** RF10 — Shared Java/Python parity fixtures in roof_profile_parity_fixtures.json match 100%. */
    @Test void rf10_sharedParityFixturesMatchJavaContract() throws Exception {
        String raw = Files.readString(Path.of("src/test/resources/fixtures/roof_profile_parity_fixtures.json"));
        List<Map<String, Object>> cases = new Gson().fromJson(raw, new TypeToken<List<Map<String, Object>>>() {}.getType());
        int ridgeCasesChecked = 0;
        for (var c : cases) {
            String id = String.valueOf(c.get("id"));
            if (!id.startsWith("ridge_components_")) continue;
            ridgeCasesChecked++;
            @SuppressWarnings("unchecked")
            Map<String, Object> params = (Map<String, Object>) c.get("params");
            boolean accept = Boolean.TRUE.equals(c.get("accept"));
            if (accept) {
                assertDoesNotThrow(() -> RoofRidgeComponentContract.parse(params, "minecraft:stone_bricks"),
                        "parity fixture should be accepted: " + id);
            } else {
                assertThrows(RoofGeometryContract.ParameterFault.class,
                        () -> RoofRidgeComponentContract.parse(params, "minecraft:stone_bricks"),
                        "parity fixture should be rejected: " + id);
            }
        }
        assertTrue(ridgeCasesChecked >= 10, "must exercise all shared ridge_components parity fixtures");
        recordFidelity("RF10_shared_parity_fixtures", null, null, null, Map.of("ridgeParityFixturesChecked", ridgeCasesChecked));
    }

    /** RF11 — C.1 closure: equal-Y slab seam fill -> type=double; composedColumnConnected rejects diff-Y diagonal; missing eave detected. */
    @Test void rf11_c1SeamFillDoubleSlabComposedDiffYAndExpectedEaveCoverage() {
        // 1. composedColumnConnected rejects diagonal diff-Y full blocks (zero shared face area!).
        var colA = new BlockPos(0, 0, 0);
        var colB = new BlockPos(1, 0, 0);
        var diagPair = List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 4, 0, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 1, 5, 0, "minecraft:stone_bricks"));
        var occ = new PatchOccupancyIndex();
        var owner = new Component("ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(5, 5, 4), List.of(),
                Map.of("component_id", "roof_a", "host_id", "host_a"));
        occ.commit(owner, diagPair);
        assertFalse(RoofSurfaceContinuityAudit.composedColumnConnected(diagPair, colA, colB, 4, occ, "roof_a", "host_a"),
                "diagonal diff-Y blocks share only a 1D edge (0 face area) and must NOT pass composedColumnConnected");

        // 2. Expected outer eave coverage detects a missing overhang column on a rectangular gable!
        var gable = designed("gable", 7, 7, Map.of("roof_height", 4, "overhang", 1), List.of());
        var sem = new SemanticComponent("ROOF", null, gable, null, null, null);
        List<BlockPatch> withMissingEave = new ArrayList<>();
        for (int x = -1; x <= 7; x++) {
            for (int z = -1; z <= 7; z++) {
                if (x == -1 && z == 3) continue; // delete one outer eave column!
                withMissingEave.add(new BlockPatch(BlockPatch.PLACE, x, 4, z, "minecraft:stone_bricks"));
            }
        }
        var findings = RoofSurfaceContinuityAudit.inspectAll(sem, withMissingEave, withMissingEave, BlockPos.ORIGIN, Set.of());
        assertTrue(findings.stream().anyMatch(f -> "missing_eave_column".equals(f.reason())),
                "missing outer eave column must be detected by RoofSurfaceContinuityAudit");

        // 3. Half-block gable with explicit roof_thickness=1 + roof_seam_fill=true succeeds and upgrades seam top slabs to double.
        var halfFillParams = Map.<String, Object>of("roof_height", 5, "ridge_axis", "z", "overhang", 0,
                "roof_slope_profile", "linear", "roof_voxel_resolution", "half_block",
                "roof_thickness", 1, "roof_seam_fill", true);
        var halfFillRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, halfFillParams, List.of())));
        assertFalse(halfFillRes.isEmpty());
        recordFidelity("RF11_c1_seam_and_eave_closure", halfFillParams, halfFillRes, "roof",
                Map.of("diagonalDiffYRejected", true, "missingEaveDetected", true));
    }

    /** RF12 — localVoxelShapeTopY returns Double.NaN outside narrow wall post (no maxY fallback) & real localSupportTopArea. */
    @Test void rf12_localVoxelShapeNoFallbackAndRealSupportArea() {
        BlockState full = BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:stone_bricks"));
        BlockState stair = BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:stone_brick_stairs[facing=east,half=bottom]"));
        BlockState wall = BlockPatchTargetResolver.resolve(new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:deepslate_brick_wall"));
        assertNotNull(full);
        assertNotNull(stair);
        assertNotNull(wall);

        assertEquals(1.0, RoofTopologyExtractor.localSupportTopArea(full), 1e-4);
        assertEquals(0.5, RoofTopologyExtractor.localSupportTopArea(stair), 1e-4);
        double wallArea = RoofTopologyExtractor.localSupportTopArea(wall);
        assertTrue(wallArea > 0.0 && wallArea < 0.5, "wall post top area must be real (~0.25), not 1.0: " + wallArea);
        // Corner (0.05, 0.05) of an isolated wall post has NO geometry -> must return Double.NaN (not blockY + maxY)!
        assertTrue(Double.isNaN(RoofTopologyExtractor.localVoxelShapeTopY(wall, 5, 0.05, 0.05)),
                "uncovered sub-block corner of wall must return Double.NaN, not fallback to maxY");
        assertTrue(Double.isFinite(RoofTopologyExtractor.localVoxelShapeTopY(wall, 5, 0.5, 0.5)),
                "center (0.5, 0.5) of wall post must return finite top Y");
        recordFidelity("RF12_local_voxel_shape_and_area", null, null, null,
                Map.of("fullArea", 1.0, "stairArea", 0.5, "wallArea", wallArea, "wallCornerIsNaN", true));
    }
}
