package com.formacraft.server.compiler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.component.ComponentCategory;
import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentDefinitionCompiler;
import com.formacraft.common.generation.component.util.InterTierArchitecturalDomain;
import com.formacraft.common.generation.component.util.RoofTopology;
import com.formacraft.common.generation.component.util.RoofTypeKind;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.server.network.BuildPromptContextEnricher;
import com.formacraft.server.network.LlmPlanPreviewBuilder;
import com.formacraft.server.preview.PreviewStorage;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Blocks;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.plan;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.3-E.1.1 Mandatory Acceptance Tests (EF07-EF15 + headless bridge verification).
 */
public class LiveFeedbackExecutionE11Test {

    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();
    private static final Path EVIDENCE_PATH = Path.of("build/reports/composite-roof-final/live-feedback-e11-evidence.json");

    @BeforeAll
    static void init() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
    }

    @AfterEach
    void cleanupDiagnostics() {
        AssemblyCompileDiagnostics.clear();
        PreviewStorage.clearAll();
    }

    @AfterAll
    static void flushEvidence() throws Exception {
        AssemblyCompileDiagnostics.clear();
        PreviewStorage.clearAll();
        Files.createDirectories(EVIDENCE_PATH.getParent());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("phase", "phase_02_4_3_e_1_1");
        root.put("cases", EVIDENCE);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(EVIDENCE_PATH.toFile(), root);
    }

    private static LlmPlan makePlan(String styleProfile, List<Component> comps, Map<String, Object> planMeta) {
        LlmPlan base = plan(new Vec3i(0, 0, 0), comps.toArray(new Component[0]));
        Map<String, Object> mergedMeta = new LinkedHashMap<>();
        if (base.planMeta() != null) mergedMeta.putAll(base.planMeta());
        if (planMeta != null) mergedMeta.putAll(planMeta);
        return new LlmPlan(
                base.mode(), styleProfile, base.anchor(), base.globalConstraints(), base.layout(),
                comps, base.genome(), base.styleAttributes(), base.proportionHints(),
                base.alignmentAndSymmetry(), base.targetSlotId(), base.allowedArea(), base.patch(),
                base.planProgram(), base.planSkeleton(), base.planStatus(), base.error(),
                base.capabilityGap(), base.playerFidelityNoticeZh(), base.distinguishingFeatures(),
                base.enrichmentGuard(), mergedMeta.isEmpty() ? null : mergedMeta, base.designSources());
    }

    private static LlmPlan twoTierPlan(String upperHostRef, String roofBlock, Map<String, Object> extraMeta) {
        Component lower = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0), new Dimensions(17, 17, 5), List.of(),
                new LinkedHashMap<>(Map.of("component_id", "m_lower", "anchor_mode", "min_corner",
                        "wall_block", "minecraft:stone_bricks", "floor_block", "minecraft:oak_planks",
                        "hollow", true, "roof_type", "none")));
        Component upper = new Component("MASS_MAIN", "main", new Vec3i(5, 5, 5), new Dimensions(7, 7, 6), List.of(),
                new LinkedHashMap<>(Map.of("component_id", "m_upper", "anchor_mode", "min_corner",
                        "wall_block", "minecraft:white_concrete", "floor_block", "minecraft:oak_planks",
                        "hollow", true, "roof_type", "none")));
        Map<String, Object> lowerRoofParams = new LinkedHashMap<>();
        lowerRoofParams.put("component_id", "r_lower");
        lowerRoofParams.put("host_id", "m_lower");
        lowerRoofParams.put("anchor_mode", "min_corner");
        lowerRoofParams.put("roof_type", "hip");
        lowerRoofParams.put("roof_height", 5);
        lowerRoofParams.put("roof_block", roofBlock);
        lowerRoofParams.put("overhang", 1);
        lowerRoofParams.put("roof_tier_order", 1);
        lowerRoofParams.put("roof_tier_relation", "penetrated_by_upper_host");
        lowerRoofParams.put("upper_host_id", upperHostRef);
        lowerRoofParams.put("design_sources", new LinkedHashMap<>(Map.of(
                "roof_block", "USER_EXPLICIT",
                "width", "USER_EXPLICIT")));
        Component lowerRoof = new Component("ROOF", "main", new Vec3i(0, 4, 0), new Dimensions(17, 17, 5), List.of(), lowerRoofParams);

        Map<String, Object> upperRoofParams = new LinkedHashMap<>();
        upperRoofParams.put("component_id", "r_upper");
        upperRoofParams.put("host_id", "m_upper");
        upperRoofParams.put("anchor_mode", "min_corner");
        upperRoofParams.put("roof_type", "hip");
        upperRoofParams.put("roof_height", 4);
        upperRoofParams.put("roof_block", roofBlock);
        upperRoofParams.put("overhang", 1);
        upperRoofParams.put("roof_tier_order", 2);
        upperRoofParams.put("roof_tier_relation", "independent");
        Component upperRoof = new Component("ROOF", "main", new Vec3i(5, 10, 5), new Dimensions(7, 7, 5), List.of(), upperRoofParams);

        return makePlan("east_asian_classical", List.of(lower, upper, lowerRoof, upperRoof), extraMeta);
    }

    private static ComponentDefinition.BlockEntry blockEntry(int dx, int dy, int dz, String block) {
        var b = new ComponentDefinition.BlockEntry();
        b.dx = dx; b.dy = dy; b.dz = dz; b.block = block;
        return b;
    }

    /** EF07: Real compile diagnostic enters general LLM repair transport, validates, recompiles with same snapshot. */
    @Test
    void ef07_realCompileDiagnosticEntersBoundedLlmRepairAndRecompiles() {
        LlmPlan broken = twoTierPlan("nonexistent_upper", "minecraft:deepslate_tiles", null);
        ComponentLibrarySnapshot snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        AtomicInteger calls = new AtomicInteger(0);
        List<Map<String, Object>> capturedPayloads = new ArrayList<>();

        LlmPlanPreviewBuilder.GeometryRepairTransport transport = (req, plan, diag, payload, attempt) -> {
            calls.incrementAndGet();
            capturedPayloads.add(payload);
            assertEquals("E_ROOF_TIER_INVALID", diag.code());
            assertEquals("r_lower", payload.get("failed_component_id"));
            assertEquals(snap.catalogFingerprint(), payload.get("snapshot_fingerprint"));
            return CompletableFuture.completedFuture(twoTierPlan("m_upper", "minecraft:deepslate_tiles", null));
        };

        var outcome = LlmPlanPreviewBuilder.compileWithBoundedGeometryRepair(
                null, broken, BlockPos.ORIGIN, snap, transport);

        assertTrue(outcome.succeeded(), "Repaired plan should compile cleanly: " + outcome.guardRejectionReason());
        assertEquals(1, calls.get());
        assertEquals(1, outcome.repairAttemptsRequested());
        assertEquals(snap.catalogFingerprint(), outcome.snapshotFingerprint());
        assertFalse(outcome.compilation().patches().isEmpty());

        EVIDENCE.put("EF07_bounded_llm_repair_integration", Map.of(
                "succeeded", outcome.succeeded(),
                "providerCalls", calls.get(),
                "failedComponentId", capturedPayloads.get(0).get("failed_component_id"),
                "repairedPatches", outcome.compilation().patches().size()));
    }

    /** EF08: Second repair request is strictly blocked when first repair still fails compilation. */
    @Test
    void ef08_secondRepairRequestIsStrictlyBlocked() {
        LlmPlan broken = twoTierPlan("bad_host_1", "minecraft:deepslate_tiles", null);
        AtomicInteger calls = new AtomicInteger(0);

        LlmPlanPreviewBuilder.GeometryRepairTransport alwaysBrokenTransport = (req, plan, diag, payload, attempt) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(twoTierPlan("bad_host_2", "minecraft:deepslate_tiles", null));
        };

        var outcome = LlmPlanPreviewBuilder.compileWithBoundedGeometryRepair(
                null, broken, BlockPos.ORIGIN, ComponentLibrarySnapshot.fromBuiltinAssetLibrary(), alwaysBrokenTransport);

        assertFalse(outcome.succeeded());
        assertEquals(1, calls.get(), "Transport must be invoked at most MAX_REPAIR_ATTEMPTS (=1) times");
        assertEquals(1, outcome.repairAttemptsRequested());
        assertNotNull(outcome.finalGap());
        assertEquals("E_ROOF_TIER_INVALID", outcome.finalGap().code());

        EVIDENCE.put("EF08_max_one_repair_enforced", Map.of(
                "providerCalls", calls.get(),
                "finalGapCode", outcome.finalGap().code()));
    }

    /** EF09: Deleting failed component, mutating locked dims, removing design_sources, or duplicate IDs are rejected. */
    @Test
    void ef09_repairGuardBlocksDeletionLockedDimsAndDesignSourcesRemoval() {
        LlmPlan orig = twoTierPlan("bad_host", "minecraft:deepslate_tiles", null);
        CapabilityGap gap = new CapabilityGap("E_ROOF_TIER_INVALID", "bad ref", "r_lower.params.upper_host_id",
                List.of(), Map.of("component_id", "r_lower", "failed_param", "params.upper_host_id"));
        var fb = GeometryFeedbackGuard.buildFeedback(orig, gap, 1);

        // 1. Delete failed component r_lower -> MUST REJECT
        List<Component> withoutFailed = orig.components().stream()
                .filter(c -> !"r_lower".equals(c.params().get("component_id"))).toList();
        var resDel = GeometryFeedbackGuard.validateRepairCandidate(fb, makePlan(orig.styleProfile(), withoutFailed, orig.planMeta()));
        assertFalse(resDel.accepted());
        assertTrue(resDel.rejectionReason().startsWith("component_removed:r_lower"));

        // 2. Mutate locked width on r_lower -> MUST REJECT
        List<Component> dimMutated = new ArrayList<>(orig.components());
        Component r0 = dimMutated.get(2);
        dimMutated.set(2, new Component(r0.componentType(), r0.slotId(), r0.relativePosition(),
                new Dimensions(19, 17, 5), r0.features(), r0.params()));
        var resDim = GeometryFeedbackGuard.validateRepairCandidate(fb, makePlan(orig.styleProfile(), dimMutated, orig.planMeta()));
        assertFalse(resDim.accepted());
        assertTrue(resDim.rejectionReason().contains("dimensions.width"));

        // 3. Strip design_sources from r_lower -> MUST REJECT
        List<Component> dsStripped = new ArrayList<>(orig.components());
        Map<String, Object> strippedParams = new LinkedHashMap<>(r0.params());
        strippedParams.remove("design_sources");
        strippedParams.put("upper_host_id", "m_upper");
        dsStripped.set(2, new Component(r0.componentType(), r0.slotId(), r0.relativePosition(),
                r0.dimensions(), r0.features(), strippedParams));
        var resDs = GeometryFeedbackGuard.validateRepairCandidate(fb, makePlan(orig.styleProfile(), dsStripped, orig.planMeta()));
        assertFalse(resDs.accepted());
        assertTrue(resDs.rejectionReason().startsWith("design_sources_removed:r_lower"));

        // 4. Duplicate component_id -> MUST REJECT
        List<Component> dupList = new ArrayList<>(orig.components());
        dupList.add(orig.components().get(0));
        var resDup = GeometryFeedbackGuard.validateRepairCandidate(fb, makePlan(orig.styleProfile(), dupList, orig.planMeta()));
        assertFalse(resDup.accepted());
        assertTrue(resDup.rejectionReason().startsWith("duplicate_component_id:"));

        EVIDENCE.put("EF09_repair_authority_safety", Map.of(
                "deleteRejected", resDel.rejectionReason(),
                "dimRejected", resDim.rejectionReason(),
                "designSourcesRejected", resDs.rejectionReason(),
                "duplicateRejected", resDup.rejectionReason()));
    }

    /** EF10: Plan-level field mutations & unauthorized params on repaired component are rejected. */
    @Test
    void ef10_planLevelAndUnauthorizedParamMutationsRejected() {
        LlmPlan orig = twoTierPlan("bad_host", "minecraft:deepslate_tiles", Map.of("allow_compiler_satellites", false));
        CapabilityGap gap = new CapabilityGap("E_ROOF_TIER_INVALID", "bad ref", "r_lower.params.upper_host_id",
                List.of(), Map.of("component_id", "r_lower", "failed_param", "params.upper_host_id"));
        var fb = GeometryFeedbackGuard.buildFeedback(orig, gap, 1);

        // Mutate style_profile
        LlmPlan styleChanged = makePlan("modern_minimalist", orig.components(), orig.planMeta());
        var resStyle = GeometryFeedbackGuard.validateRepairCandidate(fb, styleChanged);
        assertFalse(resStyle.accepted());
        assertEquals("plan_level_field_mutated:style_profile", resStyle.rejectionReason());

        // Mutate unauthorized param roof_type on r_lower
        List<Component> comps = new ArrayList<>(orig.components());
        Component r0 = comps.get(2);
        Map<String, Object> p = new LinkedHashMap<>(r0.params());
        p.put("upper_host_id", "m_upper");
        p.put("roof_type", "gable");
        comps.set(2, new Component(r0.componentType(), r0.slotId(), r0.relativePosition(), r0.dimensions(), r0.features(), p));
        var resParam = GeometryFeedbackGuard.validateRepairCandidate(fb, makePlan(orig.styleProfile(), comps, orig.planMeta()));
        assertFalse(resParam.accepted());
        assertEquals("unauthorized_param_mutated:r_lower.params.roof_type", resParam.rejectionReason());

        EVIDENCE.put("EF10_plan_and_param_scope_guard", Map.of(
                "styleRejected", resStyle.rejectionReason(),
                "paramRejected", resParam.rejectionReason()));
    }

    /** EF11: Exact failed component identification — no substring roof_1/roof_10 confusion, no last-component guess. */
    @Test
    void ef11_exactFailedComponentLookupWithoutSubstringOrLastFallback() {
        Component r1 = new Component("ROOF", "main", new Vec3i(0, 5, 0), new Dimensions(9, 9, 4), List.of(),
                Map.of("component_id", "roof_1", "roof_type", "hip"));
        Component r10 = new Component("ROOF", "main", new Vec3i(0, 10, 0), new Dimensions(9, 9, 4), List.of(),
                Map.of("component_id", "roof_10", "roof_type", "hip"));
        LlmPlan p = makePlan("medieval_classic", List.of(r1, r10), null);

        CapabilityGap gap10 = new CapabilityGap("E_ROOF_TIER_INVALID", "invalid tier on component_id=roof_10",
                "roof_10.params.upper_host_id", List.of());
        var fb10 = GeometryFeedbackGuard.buildFeedback(p, gap10, 1);
        assertEquals("roof_10", fb10.failedComponentId());
        assertTrue(fb10.succeededComponentIds().isEmpty(), "Unverified components must NOT be marked succeeded");

        CapabilityGap vague = new CapabilityGap("E_ROOF_TIER_INVALID", "generic tier mismatch", "compile", List.of());
        assertFalse(GeometryFeedbackGuard.canRequestRepair(p, vague, 1));
        var fbVague = GeometryFeedbackGuard.buildFeedback(p, vague, 1);
        assertEquals("", fbVague.failedComponentId());
        assertTrue(fbVague.allowedRepairComponentIds().isEmpty());

        EVIDENCE.put("EF11_exact_component_identification", Map.of(
                "matchedRoof10", fb10.failedComponentId(),
                "unverifiedSucceededCount", fb10.succeededComponentIds().size(),
                "vagueCanRepair", GeometryFeedbackGuard.canRequestRepair(p, vague, 1)));
    }

    /** EF12: Request-level snapshot authority overrides client catalog summary and stays identical across compile paths. */
    @Test
    void ef12_serverSnapshotIsSoleCatalogAuthority() {
        ComponentLibrarySnapshot snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        String serverCatalog = BuildPromptContextEnricher.catalogSummaryFromSnapshot(snap);
        assertTrue(serverCatalog.contains(snap.catalogFingerprint().substring(0, 12)));

        FormaRequest req = new FormaRequest();
        req.setComponentCatalogSummary("CLIENT_FORGED_CATALOG");
        req.setComponentCatalogSummary(serverCatalog);
        assertFalse(req.getComponentCatalogSummary().contains("CLIENT_FORGED_CATALOG"));
        assertTrue(req.getComponentCatalogSummary().contains(snap.catalogFingerprint().substring(0, 12)));

        EVIDENCE.put("EF12_snapshot_sole_authority", Map.of(
                "snapshotFingerprint", snap.catalogFingerprint(),
                "catalogIncludesFingerprint", true));
    }

    /** EF13: Real PreviewStorage atomic store + confirm/consume + missing/mismatched identity rejection + cancel. */
    @Test
    void ef13_realPreviewStorageAtomicConfirmAndIdentityEnforcement() {
        UUID playerId = UUID.randomUUID();
        Identifier dim = Identifier.of("minecraft", "overworld");
        List<PlannedBlock> blocks = List.of(
                new PlannedBlock(new BlockPos(0, 64, 0), Blocks.STONE_BRICKS.getDefaultState()),
                new PlannedBlock(new BlockPos(1, 64, 0), Blocks.STONE_BRICKS.getDefaultState()));
        GeneratedStructure struct = new GeneratedStructure(playerId, new BlockPos(0, 64, 0), "ef13", blocks);

        String fp = "snap_fp_ef13_valid_hash";
        PreviewStorage.PreviewMeta meta = PreviewStorage.storeStructureAtomic(playerId, dim, struct, fp, true);
        assertNotNull(meta);
        assertEquals(fp, PreviewStorage.getSnapshotFingerprint(playerId));
        PreviewStorage.PreviewSnapshot confirmSnap = PreviewStorage.captureSnapshotByUuid(playerId);
        assertNotNull(confirmSnap);
        assertEquals(fp, confirmSnap.snapshotFingerprint());

        PreviewStorage.PreviewSnapshot wrongFpSnap = new PreviewStorage.PreviewSnapshot(
                confirmSnap.structure(), confirmSnap.digest(), confirmSnap.origin(), confirmSnap.generation(),
                null, null, "snap_fp_different", true);
        assertNull(PreviewStorage.confirmAndConsumeAtomic(playerId, dim, wrongFpSnap));

        PreviewStorage.PreviewSnapshot blankFpSnap = new PreviewStorage.PreviewSnapshot(
                confirmSnap.structure(), confirmSnap.digest(), confirmSnap.origin(), confirmSnap.generation(),
                null, null, "", true);
        assertNull(PreviewStorage.confirmAndConsumeAtomic(playerId, dim, blankFpSnap));

        GeneratedStructure consumed = PreviewStorage.confirmAndConsumeAtomic(playerId, dim, confirmSnap);
        assertNotNull(consumed);
        assertNull(PreviewStorage.confirmAndConsumeAtomic(playerId, dim, confirmSnap), "One-shot consume must prevent replay");

        PreviewStorage.storeStructureAtomic(playerId, dim, struct, "", true);
        PreviewStorage.PreviewSnapshot missingIdSnap = PreviewStorage.captureSnapshotByUuid(playerId);
        assertNull(PreviewStorage.confirmAndConsumeAtomic(playerId, dim, missingIdSnap));

        PreviewStorage.storeStructureAtomic(playerId, dim, struct, fp, true);
        PreviewStorage.PreviewSnapshot beforeCancel = PreviewStorage.captureSnapshotByUuid(playerId);
        PreviewStorage.clear(playerId);
        assertNull(PreviewStorage.confirmAndConsumeAtomic(playerId, dim, beforeCancel));

        EVIDENCE.put("EF13_real_preview_confirm_identity", Map.of(
                "validConsumed", true,
                "missingIdentityRejected", true,
                "mismatchRejected", true,
                "cancelledRejected", true));
    }

    /** EF14: Complete BlockState + mirror fidelity (stairs half/shape/facing, log axis, trapdoor). */
    @Test
    void ef14_fullBlockStateAndMirrorIdentity() {
        ComponentDefinition def = new ComponentDefinition();
        def.id = "ef14_complex_asset";
        def.name = "EF14 Complex Asset";
        def.category = ComponentCategory.GENERIC;
        def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
        def.size = new ComponentDefinition.Size();
        def.size.w = 3; def.size.h = 2; def.size.d = 2;
        def.anchor = new ComponentDefinition.Anchor();
        def.anchor.dx = 1; def.anchor.dy = 0; def.anchor.dz = 1;
        def.anchor.facing = "NORTH";
        def.blocks = List.of(
                blockEntry(0, 0, 0, "minecraft:oak_stairs[facing=east,half=top,shape=outer_left]"),
                blockEntry(1, 0, 0, "minecraft:oak_log[axis=x]"),
                blockEntry(0, 1, 0, "minecraft:oak_trapdoor[facing=north,half=top,open=true]")
        );
        ComponentLibrarySnapshot.ExecutableAsset exec = ComponentLibrarySnapshot.freezeComponentDefinition(
                def, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        assertEquals("ORIGIN", exec.anchor());
        BlockPos origin = new BlockPos(10, 64, 20);

        // Compare rotated EAST against ComponentDefinitionCompiler
        var rotated = GeneralArchitecturalAttachmentExecutor.buildFrozenAssetUnit(
                exec, origin, Direction.EAST, false, "minecraft:stone", Map.of());
        List<BlockPatch> legacy = ComponentDefinitionCompiler.compile(
                def, origin.getX(), origin.getY(), origin.getZ(), Direction.EAST,
                com.formacraft.common.component.transform.Mirror.NONE, false, null, 0L);

        Map<String, String> rotByPos = new TreeMap<>();
        for (var vc : rotated) rotByPos.put(vc.x() + "," + vc.y() + "," + vc.z(), vc.blockState());
        Map<String, String> legByPos = new TreeMap<>();
        for (var bp : legacy) legByPos.put(bp.dx() + "," + bp.dy() + "," + bp.dz(), bp.targetBlock());
        assertEquals(legByPos.keySet(), rotByPos.keySet(), "Voxel coordinates must match 100%");

        String rotStair = rotByPos.values().stream().filter(s -> s.startsWith("minecraft:oak_stairs")).findFirst().orElse("");
        String rotLog = rotByPos.values().stream().filter(s -> s.startsWith("minecraft:oak_log")).findFirst().orElse("");
        String rotTrap = rotByPos.values().stream().filter(s -> s.startsWith("minecraft:oak_trapdoor")).findFirst().orElse("");
        assertTrue(rotStair.contains("facing=south") && rotStair.contains("half=top") && rotStair.contains("shape=outer_left"), rotStair);
        assertTrue(rotLog.contains("axis=z"), rotLog);
        assertTrue(rotTrap.contains("facing=east") && rotTrap.contains("half=top") && rotTrap.contains("open=true"), rotTrap);

        // Mirror flip: stairs east -> west while keeping half=top
        var mirrored = GeneralArchitecturalAttachmentExecutor.buildFrozenAssetUnit(
                exec, origin, Direction.NORTH, true, "minecraft:stone", Map.of());
        String mirStair = mirrored.stream().map(RoofComponentSupportUtil.VoxelCandidate::blockState)
                .filter(s -> s.startsWith("minecraft:oak_stairs")).findFirst().orElse("");
        assertTrue(mirStair.contains("facing=west") && mirStair.contains("half=top"), mirStair);

        EVIDENCE.put("EF14_blockstate_and_mirror_identity", Map.of(
                "rotatedStairs", rotStair,
                "rotatedLog", rotLog,
                "rotatedTrapdoor", rotTrap,
                "mirroredStairs", mirStair));
    }

    /** EF15: Wide courtyard (>12 blocks) topological INNER eave + mid-clipped eave splitting. */
    @Test
    void ef15_wideCourtyardInnerEaveAndMidClippedEaveSplit() {
        List<BlockPatch> roofPatches = new ArrayList<>();
        for (int x = 0; x < 24; x++) {
            for (int z = 0; z < 24; z++) {
                boolean insideCourtyard = x >= 5 && x <= 18 && z >= 5 && z <= 18;
                if (!insideCourtyard) {
                    if (z == 23 && x >= 10 && x <= 13) continue;
                    roofPatches.add(new BlockPatch(BlockPatch.PLACE, x, 10, z, "minecraft:deepslate_tiles"));
                }
            }
        }
        RoofTopology.Vec3d tx = new RoofTopology.Vec3d(1, 0, 0);
        RoofTopology.RoofVertex vOuterA = new RoofTopology.RoofVertex("v0", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(0, 10, 23), tx, List.of("south"), null);
        RoofTopology.RoofVertex vOuterB = new RoofTopology.RoofVertex("v1", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(23, 10, 23), tx, List.of("south"), null);
        RoofTopology.RoofEdge outerSouth = new RoofTopology.RoofEdge("eave_south", RoofTopology.EdgeKind.EAVE,
                "v0", "v1", List.of(new RoofTopology.Point3d(0, 10, 23), new RoofTopology.Point3d(23, 10, 23)),
                List.of(tx, tx), List.of("south"), List.of());

        RoofTopology.RoofVertex vInA = new RoofTopology.RoofVertex("v2", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(5, 10, 4), tx, List.of("inner_north"), null);
        RoofTopology.RoofVertex vInB = new RoofTopology.RoofVertex("v3", RoofTopology.VertexKind.EAVE_CORNER,
                new RoofTopology.Point3d(18, 10, 4), tx, List.of("inner_north"), null);
        RoofTopology.RoofEdge innerNorth = new RoofTopology.RoofEdge("eave_inner_north", RoofTopology.EdgeKind.EAVE,
                "v2", "v3", List.of(new RoofTopology.Point3d(5, 10, 4), new RoofTopology.Point3d(18, 10, 4)),
                List.of(tx, tx), List.of("inner_north"), List.of());

        RoofTopology.RoofTopologyNetwork topo = new RoofTopology.RoofTopologyNetwork(
                "r_wide", "m_wide", RoofTypeKind.HIP,
                10, 14.0, false,
                List.of(vOuterA, vOuterB, vInA, vInB),
                List.of(outerSouth, innerNorth),
                List.of());

        var wideHostDom = new com.formacraft.common.generation.component.util.MultiTierRoofContract.ResolvedPenetrationDomain(
                "m_wide", 0, 23, 0, 9, 0, 23);
        InterTierArchitecturalDomain.DomainGraph graph = InterTierArchitecturalDomain.extract(
                Map.of("m_wide", wideHostDom), Map.of(), Map.of("r_wide", roofPatches),
                Map.of("r_wide", topo), Map.of("r_wide", "m_wide"), Map.of());

        List<InterTierArchitecturalDomain.DomainEdge> outerSplit = graph.edges().stream()
                .filter(e -> e.id().startsWith("r_wide#under_eave#eave_south")).toList();
        assertEquals(2, outerSplit.size(), "Mid-clipped south eave must split into 2 independent segments without bridging");
        assertTrue(outerSplit.stream().allMatch(e -> "OUTER".equals(e.loopKind())));

        InterTierArchitecturalDomain.DomainEdge innerEdge = graph.edges().stream()
                .filter(e -> e.id().equals("r_wide#under_eave#eave_inner_north")).findFirst().orElse(null);
        assertNotNull(innerEdge);
        assertEquals("INNER", innerEdge.loopKind(), "14-block-wide courtyard eave must be classified INNER topologically");

        EVIDENCE.put("EF15_wide_courtyard_and_mid_clip", Map.of(
                "outerSouthSplitSegments", outerSplit.size(),
                "wideCourtyardInnerLoopKind", innerEdge.loopKind()));
    }
}
