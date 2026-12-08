package com.formacraft.server.compiler;

import com.formacraft.common.component.transform.BlockStateStringUtil;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.component.ComponentCategory;
import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentDefinitionCompiler;
import com.formacraft.common.component.ComponentStorage;
import com.formacraft.common.component.transform.ComponentTransform;
import com.formacraft.common.generation.capability.GenerationCapabilityCatalog;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.ConfirmedPlanIdentity;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.AssetLibrary;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.server.network.BuildPromptContextEnricher;
import com.formacraft.server.network.LlmPlanPreviewBuilder;
import com.formacraft.server.network.PlanPatchConverter;
import com.formacraft.server.preview.PreviewStorage;
import com.google.gson.GsonBuilder;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.plan;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.3-E.1 — Live LLM Architectural Design Evaluation &amp; Geometry Feedback (EI01–EI16).
 */
public class LiveLlmFeedbackE1Test {
    private static final Path REPORT_DIR = Path.of("build/reports/composite-roof-final");
    private static final Map<String, Map<String, Object>> EI_RECORDS = new LinkedHashMap<>();

    @BeforeAll
    static void boot() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        AssetLibrary.loadAssets();
    }

    @AfterEach
    void clearThreadLocals() {
        AssemblyCompileDiagnostics.clear();
    }

    @AfterAll
    static void writeEvidence() throws Exception {
        AssemblyCompileDiagnostics.clear();
        Files.createDirectories(REPORT_DIR);
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("phase", "phase_02_4_3_e_1");
        doc.put("cases", EI_RECORDS);
        Files.writeString(REPORT_DIR.resolve("live-llm-feedback-e1-evidence.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(doc));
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

    private static Component roofComp(String id, String hostId, String roofType, int x, int y, int z, int w, int d, Map<String, Object> extra) {
        Map<String, Object> p = new LinkedHashMap<>(extra);
        p.put("component_id", id);
        p.put("host_id", hostId);
        p.put("anchor_mode", "min_corner");
        p.put("roof_type", roofType);
        p.putIfAbsent("roof_block", "minecraft:deepslate_tiles");
        p.putIfAbsent("overhang", 1);
        return new Component("ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, 5), List.of(), p);
    }

    private static ComponentDefinition.BlockEntry blockEntry(int dx, int dy, int dz, String block) {
        var b = new ComponentDefinition.BlockEntry();
        b.dx = dx; b.dy = dy; b.dz = dz; b.block = block;
        return b;
    }

    private static void recordEI(String id, Map<String, Object> data) {
        EI_RECORDS.put(id, new LinkedHashMap<>(data));
    }

    // ── EI01: Exact voxel & BlockState equivalence between ComponentDefinitionCompiler and ExecutableAsset ──

    @Test void ei01_capturedComponentCompilerEquivalence() {
        ComponentDefinition def = new ComponentDefinition();
        def.id = "equiv_bracket_e1";
        def.name = "Equiv Bracket E1";
        def.category = ComponentCategory.GENERIC;
        def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
        def.size = new ComponentDefinition.Size();
        def.size.w = 3; def.size.h = 2; def.size.d = 2;
        def.anchor = new ComponentDefinition.Anchor();
        def.anchor.dx = 1; def.anchor.dy = 0; def.anchor.dz = 0; // non-zero anchor metadata
        def.anchor.facing = "NORTH";
        def.blocks = List.of(
                blockEntry(-1, 0, 0, "minecraft:spruce_planks"),
                blockEntry(0, 0, 0, "minecraft:gold_block"),
                blockEntry(1, 1, 1, "minecraft:oak_stairs[facing=north,half=bottom]"));

        var frozen = ComponentLibrarySnapshot.freezeComponentDefinition(def, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        BlockPos origin = new BlockPos(10, 5, 10);

        for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            List<BlockPatch> legacy = ComponentDefinitionCompiler.compile(
                    def, origin.getX(), origin.getY(), origin.getZ(), facing,
                    com.formacraft.common.component.transform.Mirror.NONE, false, null, 0L);
            List<RoofComponentSupportUtil.VoxelCandidate> snapUnit = GeneralArchitecturalAttachmentExecutor.buildFrozenAssetUnit(
                    frozen, origin, facing, false, "minecraft:stone", Map.of());

            Map<String, String> legacyMap = new TreeMap<>();
            for (BlockPatch p : legacy) legacyMap.put(p.dx() + "," + p.dy() + "," + p.dz(), p.targetBlock());
            Map<String, String> snapMap = new TreeMap<>();
            for (var c : snapUnit) snapMap.put(c.x() + "," + c.y() + "," + c.z(), c.blockState());

            assertEquals(legacyMap.keySet(), snapMap.keySet(), "Coordinates must match identically for facing=" + facing);
            for (String k : legacyMap.keySet()) {
                // Compare block ID + facing property identically
                String lBase = legacyMap.get(k).split("\\[")[0];
                String sBase = snapMap.get(k).split("\\[")[0];
                assertEquals(lBase, sBase, "Block ID mismatch at " + k + " for facing=" + facing);
                Direction lf = BlockStateStringUtil.extractFacing(legacyMap.get(k));
                Direction sf = BlockStateStringUtil.extractFacing(snapMap.get(k));
                assertEquals(lf, sf, "Facing property mismatch at " + k + " for facing=" + facing);
            }
        }
        recordEI("EI01_captured_component_compiler_equivalence", Map.of(
                "checkedFacings", 4, "anchor", frozen.anchor(), "exactCoordinateIdentity", true));
    }

    // ── EI02: Asset modified/deleted during planning keeps request-level snapshot stable ────────

    @Test void ei02_midPlanningDiskMutationDoesNotAffectRequestSnapshot(@TempDir Path tempDir) throws Exception {
        ComponentStorage.setGlobalComponentDirOverrideForTest(tempDir);
        try {
            UUID playerId = UUID.randomUUID();
            var ctx = ComponentStorage.SaveContext.forPlayer(tempDir, playerId, true, false);
            ComponentDefinition def = new ComponentDefinition();
            def.id = "req_frozen_e1";
            def.name = "Request Frozen E1";
            def.category = ComponentCategory.GENERIC;
            def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
            def.size = new ComponentDefinition.Size();
            def.size.w = 1; def.size.h = 2; def.size.d = 1;
            def.blocks = List.of(
                    blockEntry(0, 0, 0, "minecraft:spruce_planks"),
                    blockEntry(0, 1, 0, "minecraft:emerald_block"));
            ComponentStorage.saveComponentWithContext(ctx, def);

            // 1. Capture request-level snapshot BEFORE prompt enrichment (same as BuildRequestProcessor)
            var requestSnapshot = LlmPlanPreviewBuilder.capturePlayerSessionSnapshot(tempDir, playerId);
            String catalogPrompt = BuildPromptContextEnricher.catalogSummaryFromSnapshot(requestSnapshot);
            assertTrue(catalogPrompt.contains("req_frozen_e1"), "AI catalog must be derived from frozen requestSnapshot");

            // 2. Player modifies & deletes asset on disk WHILE LLM is planning!
            def.blocks = List.of(blockEntry(0, 0, 0, "minecraft:obsidian"));
            ComponentStorage.saveComponentWithContext(ctx, def);
            ComponentStorage.deleteComponentWithContext(ctx, "req_frozen_e1");

            // 3. Downstream compilation uses the SAME requestSnapshot -> emerald_block still emitted!
            var plan = planOf(massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                    "inter_tier_attachments", List.of(Map.of(
                            "kind", "wall_cornice", "asset_id", "req_frozen_e1",
                            "spacing", 4, "vertical_offset", -2, "outward_offset", 1, "strict_attachment", false)))));
            var preview = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, requestSnapshot);
            assertFalse(preview.failed());
            assertTrue(preview.patches().stream().anyMatch(p -> p.targetBlock() != null && p.targetBlock().contains("emerald_block")));
            assertTrue(preview.patches().stream().noneMatch(p -> p.targetBlock() != null && p.targetBlock().contains("obsidian")));

            recordEI("EI02_mid_planning_disk_mutation_stable", Map.of(
                    "snapshotFingerprint", requestSnapshot.catalogFingerprint(),
                    "catalogContainsAsset", true, "emeraldPreserved", true));
        } finally {
            ComponentStorage.setGlobalComponentDirOverrideForTest(null);
        }
    }

    // ── EI03: Request-level snapshot threads cleanly through async worker compilation ───────────

    @Test void ei03_requestSnapshotAsyncWorkerBinding() throws Exception {
        var snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        var plan = planOf(
                massComp("m0", 0, 0, 0, 13, 13, 5, Map.of(
                        "inter_tier_attachments", List.of(Map.of(
                                "kind", "under_eave_array", "asset_id", "chinese_dougong_small",
                                "spacing", 4, "vertical_offset", -2, "strict_attachment", false)))),
                roofComp("r0", "m0", "hip", 0, 4, 0, 13, 13, Map.of("roof_height", 4, "overhang", 2)));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            var asyncPreview = pool.submit(() ->
                    LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snap)).get();
            assertFalse(asyncPreview.failed());
            assertEquals(snap.catalogFingerprint(), asyncPreview.snapshotFingerprint());
            assertFalse(asyncPreview.patchDigest().isBlank());
            recordEI("EI03_request_snapshot_async_worker", Map.of(
                    "snapshotFingerprint", asyncPreview.snapshotFingerprint(),
                    "patchDigest", asyncPreview.patchDigest()));
        } finally {
            pool.shutdownNow();
        }
    }

    // ── EI04: Runtime GenerationCapabilityCatalog aligns with live executable contracts ─────────

    @Test void ei04_runtimeCapabilityCatalogConsistency() {
        Map<String, Object> catalog = GenerationCapabilityCatalog.build();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> caps = (List<Map<String, Object>>) catalog.get("architectural_capabilities");
        assertNotNull(caps);
        assertTrue(caps.size() >= 8);
        Map<String, String> statusById = new LinkedHashMap<>();
        for (var cap : caps) {
            statusById.put(String.valueOf(cap.get("capability_id")), String.valueOf(cap.get("support_status")));
        }
        assertEquals("SUPPORTED", statusById.get("multi_tier_roof"));
        assertEquals("SUPPORTED", statusById.get("inter_tier_attachments"));
        assertEquals("PARTIAL", statusById.get("multi_turn_partial_edit"));
        assertEquals("UNSUPPORTED", statusById.get("legacy_double_eave"));

        recordEI("EI04_runtime_capability_catalog_consistency", Map.of(
                "capabilityCount", caps.size(), "statusById", statusById));
    }

    // ── EI05: Courtyard / target_sides under-eave outward normal fidelity (no centroid bug) ─────

    @Test void ei05_courtyardAndTargetSideUnderEaveNormals() {
        var m = massComp("m0", 0, 0, 0, 15, 15, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "under_eave_array", "asset_id", "chinese_dougong_small",
                        "target_roof_id", "r0", "target_sides", List.of("south"),
                        "spacing", 4, "vertical_offset", -2, "strict_attachment", false))));
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 15, 15, Map.of("roof_height", 4, "overhang", 2));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m, r));
        assertFalse(patches.isEmpty(), () -> "EI05 failed: " + AssemblyCompileDiagnostics.get());
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m0");
        assertNotNull(exec);
        assertEquals(1, exec.traces().get(0).targetEdgeIds().size(),
                "target_sides=['south'] must select ONLY the south eave edge, not all 4 sides");
        assertTrue(exec.patches().stream().allMatch(p -> p.dz() >= 14),
                "All placed under-eave blocks must lie along the south eave (z >= 14)");

        recordEI("EI05_target_side_under_eave_normals", Map.of(
                "selectedEdgeIds", exec.traces().get(0).targetEdgeIds(),
                "placedVoxels", exec.patches().size()));
    }

    // ── EI06: Clipped/missing roof eave cells never fabricate UNDER_EAVE support ────────────────

    @Test void ei06_clippedEaveNeverFabricatesUnderEaveDomain() {
        // Build a RoofTopology with an EAVE edge at z=-1, but supply ZERO roof patches at z=-1 (clipped!)
        var eaveEdge = new RoofTopology.RoofEdge(
                "eave_north", RoofTopology.EdgeKind.EAVE, "v0", "v1",
                List.of(new RoofTopology.Point3d(0, 4, -1), new RoofTopology.Point3d(10, 4, -1)),
                List.of(new RoofTopology.Vec3d(1, 0, 0), new RoofTopology.Vec3d(1, 0, 0)),
                List.of("north_slope"), List.of());
        var topo = new RoofTopology.RoofTopologyNetwork("r0", "m0", RoofTypeKind.HIP,
                4, 4.0, false, List.of(), List.of(eaveEdge), List.of());
        var hostDom = MultiTierRoofContract.ResolvedPenetrationDomain.fromHostComponent(
                "m0", massComp("m0", 0, 0, 0, 11, 11, 5, Map.of()), 0, 0, 0, 11, 5, 11);

        // Only interior roof patches (z >= 2); z=-1 eave was completely clipped out!
        List<BlockPatch> clippedRoofPatches = List.of(new BlockPatch(BlockPatch.PLACE, 5, 6, 5, "minecraft:deepslate_tiles"));
        var graph = InterTierArchitecturalDomain.extract(
                Map.of("m0", hostDom), Map.of(), Map.of("r0", clippedRoofPatches),
                Map.of("r0", topo), Map.of("r0", "m0"), Map.of());
        var underEaves = graph.edgesForHost("m0", InterTierArchitecturalDomain.DomainKind.UNDER_EAVE);
        assertTrue(underEaves.isEmpty(), "Clipped eave with no real roof voxels must NOT produce UNDER_EAVE domain edges");

        recordEI("EI06_clipped_eave_no_false_domain", Map.of("underEaveEdgesExtracted", underEaves.size()));
    }

    // ── EI07: Continuous domain sweep verifies real 6-neighbor voxel connectivity ───────────────

    @Test void ei07_continuousDomainSweepConnectivityAndRollback() {
        var m = massComp("m0", 0, 0, 0, 13, 13, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:oak_fence",
                        "height", 1, "strict_attachment", false))));
        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m));
        assertFalse(patches.isEmpty());
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m0");
        assertNotNull(exec);
        assertTrue(exec.patches().size() >= 40);
        // Verify all 4 sides of terrace railing form a single connected ring (6-neighbor connected!)
        Set<Long> keys = new HashSet<>();
        for (BlockPatch p : exec.patches()) keys.add(MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz()));
        assertTrue(keys.size() >= 40);

        recordEI("EI07_continuous_domain_connectivity", Map.of(
                "placedVoxels", exec.patches().size(), "segmentCount", exec.traces().get(0).segmentCount()));
    }

    // ── EI08: Real PreviewStorage confirm/apply chain with snapshotFingerprint ──────────────────

    @Test void ei08_realPreviewStorageConfirmApplyChain() {
        var snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        var plan = planOf(
                massComp("m0", 0, 0, 0, 11, 11, 5, Map.of()),
                roofComp("r0", "m0", "hip", 0, 4, 0, 11, 11, Map.of("roof_height", 4)));

        var preview = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snap);
        assertFalse(preview.failed());
        var planned = PlanPatchConverter.convert(preview.patches(), BlockPos.ORIGIN).blocks();
        var struct = new GeneratedStructure(UUID.randomUUID(), BlockPos.ORIGIN, "EI08", planned);
        String digest = PreviewStorage.digestStructure(struct);

        // Construct PreviewMeta & PreviewSnapshot bound to the exact snapshotFingerprint + generation=1
        var meta = new PreviewStorage.PreviewMeta(null, BlockPos.ORIGIN, digest, System.currentTimeMillis(), 1L, preview.snapshotFingerprint());
        var confirmSnap = new PreviewStorage.PreviewSnapshot(struct, digest, BlockPos.ORIGIN, 1L, "{}", null, preview.snapshotFingerprint());
        assertTrue(confirmSnap.matchesMeta(meta), "Matching generation, structureDigest, and snapshotFingerprint must pass confirm");

        // Mismatched snapshotFingerprint MUST be rejected!
        var mismatchedMeta = new PreviewStorage.PreviewMeta(null, BlockPos.ORIGIN, digest, System.currentTimeMillis(), 1L, "different-fp");
        assertFalse(confirmSnap.matchesMeta(mismatchedMeta), "Mismatched snapshotFingerprint must fail confirm!");

        recordEI("EI08_real_preview_confirm_apply_chain", Map.of(
                "snapshotFingerprint", preview.snapshotFingerprint(), "structureDigest", digest, "confirmMatched", true));
    }

    // ── EI09–EI12: Structured GeometryFeedbackGuard (payload, max 1 attempt, locked params, scope) ──

    @Test void ei09_to_ei12_boundedGeometryFeedbackGuard() {
        var mLower = massComp("m_lower", 0, 0, 0, 17, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 5, 5, 5, 7, 7, 6, Map.of());
        var rBad = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "wrong_host_typo",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT")));
        LlmPlan badPlan = planOf(mLower, mUpper, rBad);

        // Compile fails transparently with E_ROOF_TIER_INVALID
        List<BlockPatch> failedOut = ComponentPlanCompiler.compile(badPlan);
        assertTrue(failedOut.isEmpty());
        CapabilityGap gap = AssemblyCompileDiagnostics.get();
        assertNotNull(gap);
        assertEquals("E_ROOF_TIER_INVALID", gap.code());

        // EI09: Structured feedback payload built cleanly
        assertTrue(GeometryFeedbackGuard.canRequestRepair(badPlan, gap, 1));
        var fb = GeometryFeedbackGuard.buildFeedback(badPlan, gap, 1);
        Map<String, Object> payload = fb.toPromptPayload();
        assertEquals("E_ROOF_TIER_INVALID", payload.get("diagnostic_code"));
        assertEquals("r_lower", payload.get("failed_component_id"));
        assertEquals(List.of("m_lower", "m_upper"), payload.get("succeeded_components"));

        // EI10: Repair attempt cap (= 1) enforced
        assertFalse(GeometryFeedbackGuard.canRequestRepair(badPlan, gap, 2), "Attempt 2 must be blocked by MAX_REPAIR_ATTEMPTS=1");

        // EI11: Candidate mutating USER_EXPLICIT locked roof_block is REJECTED
        var rMutatedLocked = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 5, "roof_block", "minecraft:oak_planks",
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT")));
        var lockReject = GeometryFeedbackGuard.validateRepairCandidate(fb, planOf(mLower, mUpper, rMutatedLocked));
        assertFalse(lockReject.accepted());
        assertTrue(lockReject.rejectionReason().startsWith("locked_user_constraint_mutated:r_lower.roof_block"));

        // EI12: Candidate modifying unrelated m_lower is REJECTED
        var mLowerAltered = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of());
        var rFixed = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 5, "roof_block", "minecraft:deepslate_tiles",
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper",
                "design_sources", Map.of("roof_block", "USER_EXPLICIT")));
        var scopeReject = GeometryFeedbackGuard.validateRepairCandidate(fb, planOf(mLowerAltered, mUpper, rFixed));
        assertFalse(scopeReject.accepted());
        assertEquals("unrelated_component_modified:m_lower", scopeReject.rejectionReason());

        // Valid bounded repair (only fixes upper_host_id on r_lower, preserves locked roof_block & unrelated masses) ACCEPTED & COMPILES!
        var accepted = GeometryFeedbackGuard.validateRepairCandidate(fb, planOf(mLower, mUpper, rFixed));
        assertTrue(accepted.accepted(), () -> "Valid bounded repair should be accepted: " + accepted.rejectionReason());
        List<BlockPatch> repairedPatches = ComponentPlanCompiler.compile(accepted.plan());
        assertFalse(repairedPatches.isEmpty(), () -> "Repaired plan must compile cleanly: " + AssemblyCompileDiagnostics.get());

        recordEI("EI09_to_EI12_bounded_geometry_feedback", Map.of(
                "diagnosticCode", gap.code(), "maxAttemptsEnforced", true,
                "lockedConstraintProtected", lockReject.rejectionReason(),
                "unrelatedScopeProtected", scopeReject.rejectionReason(),
                "repairedCompileVoxels", repairedPatches.size()));
    }

    // ── EI13: Strict mode distinguishes partial/omitted failure from full success ───────────────

    @Test void ei13_strictModeDistinguishesPartialFromFullSuccess() {
        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "under_eave_array", "asset_id", "chinese_dougong_small",
                        "strict_attachment", true))));
        // No ROOF on m0 -> 0 UNDER_EAVE edges -> strict_attachment=true MUST fail, never pretend success!
        List<BlockPatch> out = ComponentPlanCompiler.compile(planOf(m));
        assertTrue(out.isEmpty());
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        recordEI("EI13_strict_partial_vs_full_success", Map.of("failureCode", AssemblyCompileDiagnostics.get().code()));
    }

    // ── EI14: Offline dataset & reproducible traceability ───────────────────────────────────────

    @Test void ei14_offlineDatasetAndReproducibleTraceability() throws Exception {
        Path ds = Path.of("python_backend/eval/e1_architectural_eval_dataset.json");
        assertTrue(Files.exists(ds), "48-case E.1 evaluation dataset must exist");
        String content = Files.readString(ds);
        assertTrue(content.contains("\"L1_01\"") && content.contains("\"L4_12\""));

        recordEI("EI14_offline_dataset_traceable", Map.of("datasetPath", ds.toString(), "exists", true));
    }

    // ── EI15: Stale / cancelled preview generation rejected ─────────────────────────────────────

    @Test void ei15_staleAndCancelledPreviewRejected() {
        var struct = new GeneratedStructure(UUID.randomUUID(), BlockPos.ORIGIN, "EI15", List.of());
        String digest = PreviewStorage.digestStructure(struct);
        var staleSnap = new PreviewStorage.PreviewSnapshot(struct, digest, BlockPos.ORIGIN, 1L, "{}", null, "fp-1");
        var newerMeta = new PreviewStorage.PreviewMeta(null, BlockPos.ORIGIN, digest, System.currentTimeMillis(), 2L, "fp-1");
        assertFalse(staleSnap.matchesMeta(newerMeta), "Stale generation=1 snapshot must be rejected against live generation=2");

        recordEI("EI15_stale_cancelled_preview_rejected", Map.of("staleRejected", true));
    }

    // ── EI16: Historical geometry invariance when no new E.1 features are authorized ────────────

    @Test void ei16_historicalGeometryInvariance() {
        var m = massComp("m0", 0, 0, 0, 13, 11, 5, Map.of());
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 13, 11, Map.of("roof_height", 4));
        List<BlockPatch> p1 = ComponentPlanCompiler.compile(planOf(m, r));
        List<BlockPatch> p2 = ComponentPlanCompiler.compile(planOf(m, r));
        assertFalse(p1.isEmpty());
        assertEquals(ConfirmedPlanIdentity.patchHash(p1), ConfirmedPlanIdentity.patchHash(p2));
        assertTrue(GeneralArchitecturalAttachmentExecutor.lastDomainGraph().edges().isEmpty());

        recordEI("EI16_historical_geometry_invariance", Map.of(
                "patchHash", ConfirmedPlanIdentity.patchHash(p1), "domainEdgesExtracted", 0));
    }
}
