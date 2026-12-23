package com.formacraft.server.network;

import com.formacraft.FormacraftMod;
import com.formacraft.common.preview.OutlineBlock;
import com.formacraft.server.assembly.CapabilityGapMessages;
import com.formacraft.server.compiler.ComponentPlanCompiler;
import com.formacraft.common.logging.FcaLog;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.GlobalConstraints;
import com.formacraft.common.network.FormaCraftNetworking;
import com.formacraft.common.network.LlmPlanTerrainBounds;
import com.formacraft.common.network.metrics.LlmPlanRoutingMetrics;
import com.formacraft.common.network.LlmPlanTerrainBounds.Bounds;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.server.build.BuildPreviewPipeline;
import com.formacraft.server.build.BuildConstraintContext;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.server.compiler.GeometryFeedbackGuard;
import com.formacraft.server.foundation.FoundationPlanner;
import com.formacraft.server.generation.component.impl.AssemblyPatchGenerator;
import com.formacraft.server.foundation.FoundationType;
import com.formacraft.server.preview.PreviewStorage;
import com.formacraft.server.terrain.TerrainAdaptationEngine;
import com.formacraft.server.terrain.TerrainFit;
import com.formacraft.server.terrain.SitePlacement;
import com.formacraft.server.terrain.ClusterPlacement;
import com.formacraft.server.terrain.ClusterWalkways;
import com.formacraft.server.terrain.SplitLevelPlanner;
import com.formacraft.server.terrain.StreetRotation;
import com.formacraft.server.terrain.BuildingLandingPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Extracted LlmPlan preview pipeline for the building-spec flow.
 */
public final class LlmPlanPreviewBuilder {

    private static final FcaLog LOG = FcaLog.of("LlmPlanPreviewBuilder");

    /**
     * components[] BUILD compile produced off the server thread (world=null).
     * Passed explicitly into {@link #tryBuildPreview} on the main thread (no ThreadLocal).
     * Phase 02.4.3-E.0 Task 3: carries {@code snapshotFingerprint} so Preview/Apply bind to the
     * exact immutable {@link com.formacraft.server.asset.ComponentLibrarySnapshot} version.
     */
    record CompiledBuildArtifact(
            ComponentPlanCompiler.Compilation compilation,
            com.formacraft.common.llm.dto.CapabilityGap gap,
            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softWarnings,
            BlockPos planOrigin,
            String constraintFingerprint,
            String snapshotFingerprint
    ) {
        CompiledBuildArtifact(
                ComponentPlanCompiler.Compilation compilation,
                com.formacraft.common.llm.dto.CapabilityGap gap,
                List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softWarnings,
                BlockPos planOrigin,
                String constraintFingerprint
        ) {
            this(compilation, gap, softWarnings, planOrigin, constraintFingerprint, "");
        }

        CompiledBuildArtifact(
                ComponentPlanCompiler.Compilation compilation,
                com.formacraft.common.llm.dto.CapabilityGap gap,
                List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softWarnings,
                BlockPos planOrigin
        ) {
            this(compilation, gap, softWarnings, planOrigin, "", "");
        }

        boolean matchesOrigin(BlockPos expected) {
            return Objects.equals(planOrigin, expected);
        }

        /** Origin and constraint fingerprint must both match the plan used for delivery. */
        boolean matches(BlockPos expectedOrigin, String expectedFingerprint) {
            return matchesOrigin(expectedOrigin)
                    && Objects.equals(
                    constraintFingerprint == null ? "" : constraintFingerprint,
                    expectedFingerprint == null ? "" : expectedFingerprint);
        }
    }

    /**
     * Immutable compiled session preview artifact binding a plan to a single frozen
     * {@link com.formacraft.server.asset.ComponentLibrarySnapshot} version and deterministic
     * patch digest (Phase 02.4.3-E.0 Tasks 3 &amp; 6).
     */
    public record CompiledSessionPreview(
            List<com.formacraft.common.patch.BlockPatch> patches,
            CapabilityGap gap,
            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softWarnings,
            String snapshotFingerprint,
            String patchDigest
    ) {
        public boolean failed() { return gap != null; }
    }

    /**
     * Phase 02.4.3-E.0 Task 3: Captures an immutable executable snapshot for a player session from
     * {@link com.formacraft.common.component.ComponentStorage} BEFORE off-thread or main-thread
     * compilation. Pure geometry compilation never reads mutable disk storage directly.
     */
    public static com.formacraft.server.asset.ComponentLibrarySnapshot capturePlayerSessionSnapshot(
            java.nio.file.Path worldDir,
            java.util.UUID playerId
    ) {
        if (worldDir == null) {
            return com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        }
        return com.formacraft.server.asset.ComponentLibrarySnapshot.captureFromStorage(worldDir, playerId);
    }

    /**
     * Phase 02.4.3-E.1 Task 0.2: Captures the request-level immutable snapshot for a player BEFORE
     * prompt enrichment so AI catalog, compilation, bounded repair, and preview all share one version.
     */
    public static com.formacraft.server.asset.ComponentLibrarySnapshot captureSessionSnapshotForPlayer(
            ServerPlayerEntity player
    ) {
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld sw)) {
            return com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        }
        return captureSessionSnapshot(sw, player);
    }

    private static com.formacraft.server.asset.ComponentLibrarySnapshot captureSessionSnapshot(
            ServerWorld world,
            ServerPlayerEntity player
    ) {
        if (world == null || world.getServer() == null) {
            return com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        }
        java.nio.file.Path worldDir = world.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT);
        return capturePlayerSessionSnapshot(worldDir, player != null ? player.getUuid() : null);
    }

    /**
     * Phase 02.4.3-E.0 Tasks 3 &amp; 6: Compiles an {@link LlmPlan} against an explicit immutable
     * {@link com.formacraft.server.asset.ComponentLibrarySnapshot} (safe on any worker thread) and
     * computes a deterministic patch digest shared by Preview and Apply.
     */
    public static CompiledSessionPreview compileWithSessionSnapshot(
            LlmPlan plan,
            BlockPos origin,
            com.formacraft.server.asset.ComponentLibrarySnapshot snapshot
    ) {
        var activeSnap = snapshot == null
                ? com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary()
                : snapshot;
        return ComponentPlanCompiler.withLibrarySnapshot(activeSnap, () -> {
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
            var sampler = new com.formacraft.common.terrain.TerrainStrategySampler();
            var compilation = ComponentPlanCompiler.compileWithCirculation(
                    plan, origin == null ? BlockPos.ORIGIN : origin, null, sampler, false);
            var gap = com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
            var softs = com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings();
            List<com.formacraft.common.patch.BlockPatch> patches =
                    (compilation == null || compilation.patches() == null) ? List.of() : List.copyOf(compilation.patches());
            String digest = com.formacraft.common.patch.ConfirmedPlanIdentity.patchHash(patches);
            return new CompiledSessionPreview(patches, gap, softs, activeSnap.catalogFingerprint(), digest);
        });
    }

    private LlmPlanPreviewBuilder() {}

    /**
     * Prefer off-thread components[] compile (null world), then hop back for terrain / delivery.
     * {@code done} receives {@code tryBuildPreview}'s handled flag (may run async).
     */
    public static void scheduleBuildPreview(
            MinecraftServer server,
            ServerPlayerEntity player,
            FormaRequest req,
            LlmPlan llmPlan,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive,
            Consumer<Boolean> done
    ) {
        scheduleBuildPreview(server, player, req, llmPlan, origin, serverWorld, hbAlive, done, null);
    }

    /**
     * @param gateTicket when non-null, stale/cancelled tickets skip preview delivery
     *                   (newer admit bumps preview generation).
     */
    public static void scheduleBuildPreview(
            MinecraftServer server,
            ServerPlayerEntity player,
            FormaRequest req,
            LlmPlan llmPlan,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive,
            Consumer<Boolean> done,
            BuildRequestGate.Ticket gateTicket
    ) {
        scheduleBuildPreview(server, player, req, llmPlan, origin, serverWorld, hbAlive, done, gateTicket, null, null, 0);
    }

    /**
     * Phase 02.4.3-E.1 Task 0.2: Accepts the request-level immutable {@link com.formacraft.server.asset.ComponentLibrarySnapshot}
     * frozen at request entry before AI planning so compile &amp; bounded repair never re-read mutable disk.
     */
    /**
     * Phase 02.4.3-E.1.1 Task 4: Transport abstraction for general bounded geometry feedback repair.
     * Production defaults to {@code NetworkOrchestratorProvider.get()::requestGeometryFeedbackRepair};
     * integration tests may inject a deterministic controllable provider.
     */
    @FunctionalInterface
    public interface GeometryRepairTransport {
        java.util.concurrent.CompletableFuture<LlmPlan> requestRepair(
                FormaRequest req,
                LlmPlan plan,
                CapabilityGap diagnostic,
                java.util.Map<String, Object> feedbackPayload,
                int attemptNumber);
    }

    /** Result of {@link #compileWithBoundedGeometryRepair}. */
    public record BoundedRepairOutcome(
            boolean succeeded,
            ComponentPlanCompiler.Compilation compilation,
            LlmPlan finalPlan,
            CapabilityGap finalGap,
            int repairAttemptsRequested,
            String guardRejectionReason,
            String snapshotFingerprint
    ) {}

    /**
     * Phase 02.4.3-E.1.1 Task 4 &amp; 6: Runs deterministic {@code ComponentPlanCompiler} under a single
     * frozen {@link com.formacraft.server.asset.ComponentLibrarySnapshot}; on compilation failure,
     * invokes {@link GeometryFeedbackGuard} and performs at most {@code GeometryFeedbackGuard.MAX_REPAIR_ATTEMPTS}
     * (= 1) bounded LLM repair request via {@code transport}, validates the candidate against the guard,
     * and recompiles under the EXACT same frozen snapshot.
     */
    public static BoundedRepairOutcome compileWithBoundedGeometryRepair(
            FormaRequest req,
            LlmPlan initialPlan,
            BlockPos planOrigin,
            com.formacraft.server.asset.ComponentLibrarySnapshot frozenSnapshot,
            GeometryRepairTransport transport
    ) {
        var snap = frozenSnapshot != null
                ? frozenSnapshot
                : com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        String snapFp = snap.catalogFingerprint();
        LlmPlan current = initialPlan;
        int attemptsRequested = 0;
        String guardRejection = "";

        for (int pass = 0; pass <= com.formacraft.server.compiler.GeometryFeedbackGuard.MAX_REPAIR_ATTEMPTS; pass++) {
            final LlmPlan passPlan = current;
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
            var sampler = new com.formacraft.common.terrain.TerrainStrategySampler();
            var compilation = ComponentPlanCompiler.withLibrarySnapshot(snap, () ->
                    ComponentPlanCompiler.compileWithCirculation(passPlan, planOrigin, null, sampler, false));
            CapabilityGap gap = com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();

            if (gap == null && compilation != null && compilation.patches() != null && !compilation.patches().isEmpty()) {
                return new BoundedRepairOutcome(true, compilation, passPlan, null, attemptsRequested, guardRejection, snapFp);
            }
            if (gap == null) {
                gap = new CapabilityGap("E_EMPTY_COMPILE", "components[] compile produced no patches.", "compile", List.of());
            }
            int nextAttempt = attemptsRequested + 1;
            if (transport == null || !com.formacraft.server.compiler.GeometryFeedbackGuard.canRequestRepair(passPlan, gap, nextAttempt)) {
                return new BoundedRepairOutcome(false, null, passPlan, gap, attemptsRequested, guardRejection, snapFp);
            }
            var fb = com.formacraft.server.compiler.GeometryFeedbackGuard.buildFeedback(passPlan, gap, nextAttempt, snapFp);
            attemptsRequested++;
            LlmPlan candidate;
            try {
                candidate = transport.requestRepair(req, passPlan, gap, fb.toPromptPayload(), nextAttempt).join();
            } catch (RuntimeException ex) {
                return new BoundedRepairOutcome(false, null, passPlan, gap, attemptsRequested,
                        "transport_failed:" + ex.getMessage(), snapFp);
            }
            var check = com.formacraft.server.compiler.GeometryFeedbackGuard.validateRepairCandidate(fb, candidate);
            if (!check.accepted()) {
                guardRejection = check.rejectionReason();
                return new BoundedRepairOutcome(false, null, passPlan, gap, attemptsRequested, guardRejection, snapFp);
            }
            current = check.plan();
        }
        return new BoundedRepairOutcome(false, null, current,
                new CapabilityGap("E_REPAIR_EXHAUSTED", "Bounded geometry repair exhausted.", "compile", List.of()),
                attemptsRequested, guardRejection, snapFp);
    }

    public static void scheduleBuildPreview(
            MinecraftServer server,
            ServerPlayerEntity player,
            FormaRequest req,
            LlmPlan llmPlan,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive,
            Consumer<Boolean> done,
            BuildRequestGate.Ticket gateTicket,
            com.formacraft.server.asset.ComponentLibrarySnapshot requestSnapshot
    ) {
        scheduleBuildPreview(server, player, req, llmPlan, origin, serverWorld, hbAlive, done, gateTicket, null, requestSnapshot, 0);
    }

    private static void scheduleBuildPreview(
            MinecraftServer server, ServerPlayerEntity player, FormaRequest req, LlmPlan llmPlan,
            BlockPos origin, ServerWorld serverWorld, AtomicBoolean hbAlive, Consumer<Boolean> done,
            BuildRequestGate.Ticket gateTicket, CapabilityGap originalRoofGap,
            com.formacraft.server.asset.ComponentLibrarySnapshot requestSnapshot,
            int repairAttemptsUsed
    ) {
        // Always invoke done exactly once so BuildRequestGate tickets cannot leak on exceptions.
        Consumer<Boolean> finish = onceFinish(done);
        try {
            if (llmPlan == null) {
                finish.accept(false);
                return;
            }
            // Freeze request-level snapshot ONCE before branching to sync or async compile paths (Task 6).
            final var sessionSnapshot = requestSnapshot != null
                    ? requestSnapshot
                    : captureSessionSnapshot(serverWorld, player);
            final String snapFp = sessionSnapshot.catalogFingerprint();

            // Normalize server constraints before any compile path so async workers never see
            // an un-injected plan whose dimensions/height diverge from the delivered preview.
            final LlmPlan normalizedPlan = llmPlan.hasCapabilityGap()
                    ? llmPlan
                    : com.formacraft.server.compiler.RequestIntentInjector.ensure(llmPlan, req);
            final String constraintFp =
                    com.formacraft.server.compiler.RequestIntentInjector.constraintFingerprint(normalizedPlan);
            if (!canOffThreadComponentCompile(normalizedPlan, req)) {
                deliverPreview(finish, () -> {
                    if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) {
                        LOG.warn("skipping on-thread preview; ticket stale/cancelled");
                        hbAlive.set(false);
                        return true;
                    }
                    return tryBuildPreview(player, req, normalizedPlan, origin, serverWorld, hbAlive, true, null, sessionSnapshot);
                });
                return;
            }

            BlockPos planOrigin = resolveBuildPlanOrigin(req, normalizedPlan, origin, serverWorld);
            var compileCtx = com.formacraft.server.generation.GenerationCompileContext.fromPlan(normalizedPlan, false);
            if (!PlanCompileWorkers.trySubmit(() -> {
                try {
                    CompiledBuildArtifact artifact = com.formacraft.server.generation.GenerationCompileContext.runWith(
                            compileCtx, () -> ComponentPlanCompiler.withLibrarySnapshot(sessionSnapshot, () -> {
                                com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
                                var sampler = new com.formacraft.common.terrain.TerrainStrategySampler();
                                var compilation = ComponentPlanCompiler.compileWithCirculation(
                                        normalizedPlan, planOrigin, null, sampler, false);
                                var gap = com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
                                var softs = com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings();
                                if (gap != null) {
                                    // Deterministic capability gap — do not recompile on the main thread.
                                    return new CompiledBuildArtifact(null, gap, softs, planOrigin, constraintFp, snapFp);
                                }
                                if (compilation == null
                                        || compilation.patches() == null
                                        || compilation.patches().isEmpty()) {
                                    return new CompiledBuildArtifact(
                                            null,
                                            new com.formacraft.common.llm.dto.CapabilityGap(
                                                    "E_EMPTY_COMPILE",
                                                    "Off-thread components[] compile produced no patches.",
                                                    "compile",
                                                    List.of("Simplify the plan or retry.")),
                                            softs,
                                            planOrigin,
                                            constraintFp,
                                            snapFp);
                                }
                                return new CompiledBuildArtifact(
                                        compilation, null, softs, planOrigin, constraintFp, snapFp);
                            }));
                    server.execute(() -> {
                        if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) {
                            LOG.warn("skipping compiled preview delivery; ticket stale/cancelled");
                            hbAlive.set(false);
                            finish.accept(true);
                            return;
                        }
                        if (artifact == null || artifact.compilation() == null
                                || artifact.gap() != null) {
                            int nextAttempt = repairAttemptsUsed + 1;
                            if (repairAttemptsUsed < com.formacraft.server.compiler.GeometryFeedbackGuard.MAX_REPAIR_ATTEMPTS
                                    && req != null && artifact != null && artifact.gap() != null) {
                                var originalGap = artifact.gap();
                                if (originalRoofGap == null
                                        && com.formacraft.server.compiler.FlatRoofRepairGuard.canRequest(normalizedPlan, originalGap)) {
                                    NetworkOrchestratorProvider.get().requestFlatRoofRepair(req, normalizedPlan, originalGap)
                                            .whenComplete((proposal, failure) -> server.execute(() -> {
                                                if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) {
                                                    hbAlive.set(false);
                                                    finish.accept(true);
                                                    return;
                                                }
                                                try {
                                                    var candidate = com.formacraft.server.compiler.FlatRoofRepairGuard
                                                            .candidate(normalizedPlan, originalGap, failure == null ? proposal : null);
                                                    if (candidate.isPresent()) {
                                                        scheduleBuildPreview(server, player, req, candidate.get(), origin, serverWorld,
                                                                hbAlive, finish, gateTicket, originalGap, sessionSnapshot, nextAttempt);
                                                        return;
                                                    }
                                                } catch (RuntimeException invalid) {
                                                    LOG.warn("Rejected invalid flat roof repair proposal");
                                                }
                                                deliverPreview(finish, () -> {
                                                    reportCapabilityGap(player, req, hbAlive, originalGap,
                                                            artifact != null ? artifact.softWarnings() : List.of());
                                                    return true;
                                                });
                                            }));
                                    return;
                                }
                                // Phase 02.4.3-E.1.1 Task 4: General bounded LLM geometry feedback repair loop
                                // sharing the exact same total MAX_REPAIR_ATTEMPTS budget and frozen sessionSnapshot.
                                if (com.formacraft.server.compiler.GeometryFeedbackGuard.canRequestRepair(normalizedPlan, originalGap, nextAttempt)) {
                                    var fb = com.formacraft.server.compiler.GeometryFeedbackGuard.buildFeedback(
                                            normalizedPlan, originalGap, nextAttempt, snapFp);
                                    FormacraftMod.LOGGER.info("GeometryFeedbackGuard: requesting bounded repair attempt={} code={} failed={} scope={}",
                                            nextAttempt, fb.diagnosticCode(), fb.failedComponentId(), fb.allowedRepairComponentIds());
                                    NetworkOrchestratorProvider.get()
                                            .requestGeometryFeedbackRepair(req, normalizedPlan, originalGap, fb.toPromptPayload(), nextAttempt)
                                            .whenComplete((candidatePlan, failure) -> server.execute(() -> {
                                                if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) {
                                                    hbAlive.set(false);
                                                    finish.accept(true);
                                                    return;
                                                }
                                                if (failure == null && candidatePlan != null) {
                                                    var outcome = com.formacraft.server.compiler.GeometryFeedbackGuard
                                                            .validateRepairCandidate(fb, candidatePlan);
                                                    if (outcome.accepted()) {
                                                        scheduleBuildPreview(server, player, req, outcome.plan(), origin, serverWorld,
                                                                hbAlive, finish, gateTicket, originalGap, sessionSnapshot, nextAttempt);
                                                        return;
                                                    }
                                                    LOG.warn("Rejected invalid geometry feedback repair candidate: {}", outcome.rejectionReason());
                                                }
                                                deliverPreview(finish, () -> {
                                                    reportCapabilityGap(player, req, hbAlive, originalGap,
                                                            artifact != null ? artifact.softWarnings() : List.of());
                                                    return true;
                                                });
                                            }));
                                    return;
                                }
                            }
                            // Structured error path — never a generic main-thread full recompile.
                            deliverPreview(finish, () -> {
                                var gap = artifact != null && artifact.gap() != null
                                        ? artifact.gap()
                                        : new com.formacraft.common.llm.dto.CapabilityGap(
                                                "E_EMPTY_COMPILE",
                                                "Off-thread components[] compile failed.",
                                                "compile",
                                                List.of());
                                reportCapabilityGap(player, req, hbAlive, withRoofRetryFailure(originalRoofGap, gap),
                                        artifact != null ? artifact.softWarnings() : List.of());
                                return true;
                            });
                            return;
                        }
                        com.formacraft.server.generation.GenerationCompileContext.runWith(
                                compileCtx,
                                () -> deliverPreview(finish, () -> tryBuildPreview(
                                        player, req, normalizedPlan, origin, serverWorld, hbAlive, true, artifact, sessionSnapshot)));
                    });
                } catch (Throwable t) {
                    // Deterministic off-thread failures must not kick a full main-thread recompile.
                    LOG.error("off-thread LlmPlan components[] compile failed (no main-thread recompile)", t);
                    server.execute(() -> deliverPreview(finish, () -> {
                        hbAlive.set(false);
                        if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) return true;
                        if (originalRoofGap != null) {
                            reportCapabilityGap(player, req, hbAlive, withRoofRetryFailure(originalRoofGap,
                                    new CapabilityGap("E_REPAIR_COMPILE_FAILED", "屋顶修订方案后台编译失败。",
                                            "compile", List.of())), List.of());
                            return true;
                        }
                        LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "off_thread_compile_failed");
                        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                                "建筑方案编译失败（后台）。请简化请求或重试；不会在主线程重跑完整编译。"
                        ));
                        return true;
                    }));
                } finally {
                    com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
                }
            })) {
                LOG.warn("plan-compile pool saturated; rejecting preview without main-thread compile");
                deliverPreview(finish, () -> {
                    // Same ticket generation gate as success / off-thread failure paths.
                    if (gateTicket != null && !BuildRequestGate.mayDeliverPreview(gateTicket)) {
                        LOG.warn("skipping pool-saturated error; ticket stale/cancelled");
                        hbAlive.set(false);
                        return true;
                    }
                    hbAlive.set(false);
                    if (originalRoofGap != null) {
                        reportCapabilityGap(player, req, hbAlive, withRoofRetryFailure(originalRoofGap,
                                new CapabilityGap("E_REPAIR_COMPILE_BUSY", "服务器编译队列已满，屋顶修订未能编译。",
                                        "compile", List.of("请稍后重试。"))), List.of());
                        return true;
                    }
                    LlmPlanRoutingMetrics.recordError(
                            player == null ? null : player.getName().getString(),
                            req,
                            "plan_compile_pool_saturated");
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                            "服务器编译队列已满，请稍后重试（不会在主线程强制编译）。"
                    ));
                    return true;
                });
            }
        } catch (Throwable t) {
            LOG.error("scheduleBuildPreview failed before async compile", t);
            finish.accept(true);
        }
    }

    static CapabilityGap withRoofRetryFailure(CapabilityGap original, CapabilityGap retry) {
        if (original == null) return retry;
        var details = new java.util.LinkedHashMap<String, Object>();
        if (original.details() != null) details.putAll(original.details());
        details.put("repair_retry_failure", retry);
        return new CapabilityGap(original.code(), original.message(), original.path(), original.suggestions(), details);
    }

    /** Ensure {@code done} runs at most once even if both success and error paths race. */
    private static Consumer<Boolean> onceFinish(Consumer<Boolean> done) {
        Consumer<Boolean> raw = done == null ? ignored -> {} : done;
        java.util.concurrent.atomic.AtomicBoolean called = new java.util.concurrent.atomic.AtomicBoolean(false);
        return handled -> {
            if (!called.compareAndSet(false, true)) {
                return;
            }
            try {
                raw.accept(handled);
            } catch (Throwable t) {
                LOG.error("scheduleBuildPreview finish callback failed", t);
            }
        };
    }

    /** Run preview work; always notify finish (even when work throws). */
    private static void deliverPreview(Consumer<Boolean> finish, java.util.function.BooleanSupplier work) {
        boolean handled = false;
        try {
            handled = work.getAsBoolean();
        } catch (Throwable t) {
            LOG.error("tryBuildPreview failed", t);
            handled = true;
        } finally {
            finish.accept(handled);
        }
    }

    /**
     * BUILD + components[] only, and only when null-world compile cannot degrade
     * (see {@link OffThreadPlanCompileGuard}).
     */
    static boolean canOffThreadComponentCompile(LlmPlan plan, FormaRequest req) {
        if (plan == null || plan.hasCapabilityGap()) return false;
        if ((req != null && req.requestsLegacyBuildingSpec())) return false;
        boolean patchRequest = req != null && req.getPromptMode() != null
                && !"BUILD".equalsIgnoreCase(req.getPromptMode().trim());
        if (patchRequest) return false;
        if (plan.mode() == LlmPlan.Mode.patch) return false;
        if (com.formacraft.server.dsl.FbdRepairLoop.hasProgram(plan)) return false;
        if (plan.usesPlanProgramMode()) return false;
        return OffThreadPlanCompileGuard.allowsNullWorldCompile(plan);
    }

    private static BlockPos resolveBuildPlanOrigin(
            FormaRequest req, LlmPlan llmPlan, BlockPos origin, ServerWorld serverWorld
    ) {
        BlockPos planOrigin = origin;
        if (llmPlan.anchor() != null) {
            BlockPos candidate = new BlockPos(
                    llmPlan.anchor().x(),
                    llmPlan.anchor().y(),
                    llmPlan.anchor().z()
            );
            planOrigin = clampPlanOriginToReach(origin, candidate);
        }
        return FixedBasePlacement.origin(req, planOrigin,
                serverWorld.getBottomY(), serverWorld.getBottomY() + serverWorld.getHeight() - 1);
    }

    /** D7-01: Reject out-of-range LLM-reported anchors beyond 96 blocks from the player cursor origin. */
    static BlockPos clampPlanOriginToReach(BlockPos requestedOrigin, BlockPos candidateAnchor) {
        if (candidateAnchor == null) {
            return requestedOrigin;
        }
        if (requestedOrigin == null) {
            return candidateAnchor;
        }
        double maxDist = FormaCraftServerNetworking.MAX_PATCH_ORIGIN_DISTANCE;
        if (anchorTooFar(requestedOrigin, candidateAnchor)) {
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.addSoftWarning(
                    "ANCHOR_DISTANCE_CLAMPED",
                    "方案自报锚点超出距离上限（>" + (int) maxDist + " 格），已回退到当前光标原点",
                    "anchor",
                    null);
            return requestedOrigin;
        }
        return candidateAnchor;
    }

    /** D7-07: Never silently turn unknown terrain fill block IDs into AIR (which digs pits). */
    static BlockState resolveTerrainFillMaterial(String rawMaterial) {
        BlockState fallback = Blocks.COBBLESTONE.getDefaultState();
        if (rawMaterial == null || rawMaterial.isBlank()) {
            return fallback;
        }
        String mat = rawMaterial.trim();
        String id = mat.contains(":") ? mat : "minecraft:" + mat;
        try {
            net.minecraft.util.Identifier bid = net.minecraft.util.Identifier.tryParse(id);
            if (bid != null && net.minecraft.registry.Registries.BLOCK.containsId(bid)) {
                BlockState state = net.minecraft.registry.Registries.BLOCK.get(bid).getDefaultState();
                if (!state.isAir()) {
                    return state;
                }
            }
        } catch (Exception e) {
            LOG.debug("resolve fill material failed mat={}", mat, e);
        }
        com.formacraft.server.assembly.AssemblyCompileDiagnostics.addSoftWarning(
                "TERRAIN_FILL_MATERIAL_FALLBACK",
                "地形填充材质无效或为空气（" + mat + "），已回退为 minecraft:cobblestone",
                "terrain",
                null);
        return fallback;
    }

    /**
     * @param llmPlan 编排器返回的 LlmPlan（非伪装 BuildingSpec）
     * @return true 表示已处理（成功或已向玩家报错）；false 表示未产出预览且<strong>不会</strong>回退假 BuildingSpec
     *         （由 {@code BuildRequestProcessor} 记 {@code preview_unhandled_no_structure_fallback} 并报错）
     */
    public static boolean tryBuildPreview(
            ServerPlayerEntity player,
            FormaRequest req,
            LlmPlan llmPlan,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive
    ) {
        return tryBuildPreview(player, req, llmPlan, origin, serverWorld, hbAlive, true, null, null);
    }

    /**
     * @param allowGeometryRepair when false, skips FBD ±1 roof repair (used after one accepted candidate).
     * @param compiled optional off-thread {@link CompiledBuildArtifact}; null means compile on this thread.
     * @param requestSnapshot optional request-level frozen {@link com.formacraft.server.asset.ComponentLibrarySnapshot}.
     */
    private static boolean tryBuildPreview(
            ServerPlayerEntity player,
            FormaRequest req,
            LlmPlan llmPlan,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive,
            boolean allowGeometryRepair,
            CompiledBuildArtifact compiled,
            com.formacraft.server.asset.ComponentLibrarySnapshot requestSnapshot
    ) {
        if (llmPlan == null) {
            return false;
        }
        final var activeSessionSnap = requestSnapshot != null
                ? requestSnapshot
                : captureSessionSnapshot(serverWorld, player);
        final String activeSnapFp = compiled != null && compiled.snapshotFingerprint() != null && !compiled.snapshotFingerprint().isBlank()
                ? compiled.snapshotFingerprint()
                : activeSessionSnap.catalogFingerprint();

        // Preserve upstream backend capability gaps before running RequestIntentInjector
        // so server-side host-scope checks never mask the real backend diagnostic.
        if (llmPlan.hasCapabilityGap()) {
            reportCapabilityGap(player, req, hbAlive, resolvePlanGap(llmPlan));
            return true;
        }

        // Bind original user request into plan_meta before any compile/semantic gate.
        llmPlan = com.formacraft.server.compiler.RequestIntentInjector.ensure(llmPlan, req);
        // Soft-repair unknown host_id gaps (censer→courtyard) before the hard fail path.
        llmPlan = com.formacraft.server.compiler.HostIdRemapRepair.apply(llmPlan);

        if (llmPlan.hasCapabilityGap()) {
            reportCapabilityGap(player, req, hbAlive, resolvePlanGap(llmPlan));
            return true;
        }

        if (allowGeometryRepair) {
            LlmPlanRoutingMetrics.recordTaggedAttempt((player == null ? null : player.getName().getString()), req);
            com.formacraft.common.network.metrics.LandmarkRoutingMetrics.recordFromPlan((player == null ? null : player.getName().getString()), req, llmPlan);
            com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordFromPlan((player == null ? null : player.getName().getString()), req, llmPlan);
        }
        String landmarkModule = com.formacraft.common.network.metrics.LandmarkRoutingMetrics.extractLandmarkModuleId(llmPlan);
        if (landmarkModule != null) {
            String typWarn = com.formacraft.common.network.metrics.TypologyRoutingMetrics
                    .playerDeprecationWarningZh(landmarkModule);
            if (typWarn != null) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(typWarn));
            } else {
                String warn = com.formacraft.common.network.metrics.LandmarkRoutingMetrics.playerWarningZh(
                        com.formacraft.common.model.request.RequestIntentText.resolve(req), landmarkModule);
                if (warn != null) {
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(warn));
                }
            }
        } else if (llmPlan.playerFidelityNoticeZh() != null && !llmPlan.playerFidelityNoticeZh().isBlank()) {
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                    llmPlan.playerFidelityNoticeZh().trim()));
        }

        if ((req != null && req.requestsLegacyBuildingSpec())) {
            // Explicit buildingspec opt-in should not use LlmPlan preview; no structure fallback.
            // Metrics: BuildRequestProcessor records preview_unhandled_no_structure_fallback.
            return false;
        }

        String worldKey = com.formacraft.server.generation.typology.builder.PalacePreviewPlan.worldKeyOf(serverWorld);
        com.formacraft.server.preview.GenerationRequestContext.begin(
                player.getUuid(), worldKey, origin);
        java.util.UUID previousAssetViewer = com.formacraft.common.component.query.ComponentRetriever.viewerPlayer();
        com.formacraft.common.component.query.ComponentRetriever.setViewerPlayer(player.getUuid());
        try {
            boolean patchRequest = req.getPromptMode() != null
                    && !"BUILD".equalsIgnoreCase(req.getPromptMode().trim());

            // Phase 1 building-aware: roof material replace is server-owned (not unconstrained LLM patches).
            if (patchRequest
                    && com.formacraft.server.edit.RoofMaterialReplaceIntent.matches(req.getUserMessage())) {
                return tryServerOwnedRoofMaterialReplace(player, req, origin, serverWorld, hbAlive);
            }

            // FBD program replace against a remembered FBD building (requires stored FBD_SOURCE_PLAN).
            if (com.formacraft.server.dsl.FbdRepairLoop.hasProgram(llmPlan)
                    && tryFbdProgramReplace(player, req, origin, serverWorld, hbAlive, llmPlan)) {
                return true;
            }

            // patch.blocks 专用：走 PreviewTicket（增量 Patch 预览 + ticket 确认）
            if (llmPlan.mode() == LlmPlan.Mode.patch
                    && llmPlan.patch() != null
                    && llmPlan.patch().blocks() != null
                    && !llmPlan.patch().blocks().isEmpty()
                    && !llmPlan.usesPlanProgramMode()
                    && (llmPlan.components() == null || llmPlan.components().isEmpty())) {
                return issueComponentOrBlockPatchPreview(player, req, origin, llmPlan, hbAlive,
                        com.formacraft.common.llm.bridge.BlockPatchBridge.toBlockPatches(llmPlan.patch()));
            }

            // mode=patch + 局部 components[]（如 FACADE_WINDOWS）：编译为 BlockPatch 后走同一 Ticket 路径
            if (llmPlan.mode() == LlmPlan.Mode.patch
                    && llmPlan.usesComponentMode()
                    && isIncrementalComponentPatch(llmPlan)
                    && !llmPlan.usesPlanProgramMode()) {
                LlmPlan patchPlan = sanitizeIncrementalPatchPlan(llmPlan);
                BlockPos patchOrigin = resolvePatchOrigin(player, req, origin, patchPlan);
                com.formacraft.common.terrain.TerrainStrategySampler terrainSampler =
                        new com.formacraft.common.terrain.TerrainStrategySampler();
                var compilation = ComponentPlanCompiler.withLibrarySnapshot(activeSessionSnap, () ->
                        ComponentPlanCompiler.compileWithCirculation(
                                patchPlan, patchOrigin, serverWorld, terrainSampler, false));
                var compileFailure = com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
                if (compileFailure != null) {
                    reportCapabilityGap(player, req, hbAlive, compileFailure);
                    return true;
                }
                List<com.formacraft.common.patch.BlockPatch> patchCompiled = compilation.patches();
                if (patchCompiled == null || patchCompiled.isEmpty()) {
                    hbAlive.set(false);
                    flushSoftWarningsToPlayer(player, "Patch empty");
                    LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "patch_components_empty");
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                            "增量 components[] 编译结果为空，无法应用局部修改。"));
                    return true;
                }
                return issueComponentOrBlockPatchPreview(player, req, origin, patchPlan, hbAlive, patchCompiled);
            }

            // Phase 1 A2：增量请求不得静默整栋重建（屋顶原点、二次生成等）。
            // Exception: orchestrator often tags twin / multi-mass "生成一座…再一座…" plans as
            // mode=patch. Coerce full compositions to the build path.
            if (patchRequest && !isCoercibleFullBuildPlan(llmPlan)) {
                hbAlive.set(false);
                LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "patch_expected_rebuild_rejected");
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                        "增量修改需要 LlmPlan mode=patch 且提供 patch.blocks[] 或局部 components[]（如开窗）。"
                                + "后端返回了整栋方案，已拒绝落地以免在屋顶/脚下重建。"
                                + "请改用「只改局部：…」并确保后端输出 patch，或框选区域后重试。"));
                return true;
            }
            if (patchRequest && isCoercibleFullBuildPlan(llmPlan)) {
                FormacraftMod.LOGGER.info(
                        "LlmPlanPreviewBuilder: coercing full component build plan under patch/modify prompt to build path");
            }

            // 获取 anchor（全局或第一个 slot）
            // 注意：LLM返回的anchor通常是建筑底平面的中心点
            boolean fixedBase = FixedBasePlacement.enabled(req);
            BlockPos planOrigin = resolveBuildPlanOrigin(req, llmPlan, origin, serverWorld);

            // 对于使用BuildingSpec路径的情况，需要检查是否需要将锚点（中心）转换为左下角
            // 但对于LlmPlan系统，ComponentPlanCompiler和PlanProgramCompiler已经处理了相对坐标
            // 所以这里不需要额外转换（patches中的dx/dy/dz已经是相对于planOrigin的）

            // 提取风格信息（用于传递给编译器）
            String styleProfileId = llmPlan.styleProfile();

            // 检查应该使用哪种编译路径
            List<com.formacraft.common.patch.BlockPatch> patches;
            var buildingAssets = com.formacraft.common.component.BuildingAssetCapture.Data.empty();
            var circulation = new ArrayList<com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight>();

            // Clear server-thread diagnostics before any compile path so prior preview
            // warnings cannot leak into PlanProgram or subsequent builds.
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
            if (llmPlan.usesPlanProgramMode()) {
                if (!llmPlan.hasValidPlanProgramContent()) {
                    if (llmPlan.usesComponentMode()) {
                        FormacraftMod.LOGGER.warn(
                                "LlmPlan PlanProgram/Skeleton has unsupported schema or empty zones; explicitly degrading to components[]");
                        com.formacraft.common.terrain.TerrainStrategySampler terrainSampler =
                                new com.formacraft.common.terrain.TerrainStrategySampler();
                        final LlmPlan compilePlan = llmPlan;
                        final BlockPos compileOrigin = planOrigin;
                        var compilation = ComponentPlanCompiler.withLibrarySnapshot(activeSessionSnap, () ->
                                ComponentPlanCompiler.compileWithCirculation(
                                        compilePlan, compileOrigin, serverWorld, terrainSampler, false));
                        patches = compilation.patches();
                        buildingAssets = compilation.assetUses();
                        circulation.addAll(compilation.circulation());
                    } else {
                        reportCapabilityGap(player, req, hbAlive, new com.formacraft.common.llm.dto.CapabilityGap(
                                "E_PLAN_PROGRAM_MISSING",
                                "PlanProgram 模式缺少有效 zones，且无 components[] 可降级",
                                "planSkeleton.zones|planProgram.zones",
                                List.of("提供非空 zones", "或同时提供完整 components[] 以显式降级")
                        ));
                        return true;
                    }
                } else if (llmPlan.planSkeleton() != null
                        && llmPlan.planSkeleton().zones() != null
                        && !llmPlan.planSkeleton().zones().isEmpty()) {
                    patches = com.formacraft.server.compiler.PlanProgramCompiler.compileFromPlanSkeleton(
                            llmPlan.planSkeleton(),
                            planOrigin,
                            serverWorld,
                            styleProfileId,
                            req != null ? req.getOutline() : null
                    );
                } else {
                    patches = com.formacraft.server.compiler.PlanProgramCompiler.compile(
                            llmPlan.planProgram(),
                            planOrigin,
                            serverWorld,
                            styleProfileId
                    );
                }

                // BuildingMass：显式启用时作为体块壳替代层，冲突感知合并（禁止裸 addAll）
                if (com.formacraft.common.mass.integration.BuildingMassSystemIntegrator.shouldUseBuildingMassPath(llmPlan)) {
                    List<com.formacraft.common.patch.BlockPatch> buildingMassPatches =
                            com.formacraft.common.mass.integration.BuildingMassSystemIntegrator.compileWithBuildingMass(
                                    llmPlan, planOrigin);
                    if (!buildingMassPatches.isEmpty()) {
                        var merged = com.formacraft.common.patch.PatchMergePolicy
                                .mergeSkeletonWithBuildingMass(patches, buildingMassPatches);
                        patches = merged.patches();
                        FormacraftMod.LOGGER.info(
                                "BuildingMass merge: skeletonOnly={} massOnly={} overridden={} total={}",
                                merged.stats().skeletonOnly(), merged.stats().massOnly(),
                                merged.stats().overridden(), merged.stats().total());
                    }
                }
            } else {
                // Off-thread compile stores gaps on the worker ThreadLocal. Always clear the
                // server-thread holder before applying an artifact so a prior on-thread failure
                // (e.g. garden E_PATCH_CONFLICT) cannot poison a later successful plan.
                com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
                String liveFp = com.formacraft.server.compiler.RequestIntentInjector
                        .constraintFingerprint(llmPlan);
                if (compiled != null && compiled.matches(planOrigin, liveFp)) {
                    if (compiled.gap() != null) {
                        com.formacraft.server.assembly.AssemblyCompileDiagnostics.set(compiled.gap());
                    }
                    com.formacraft.server.assembly.AssemblyCompileDiagnostics.replaceSoftWarnings(
                            compiled.softWarnings());
                    patches = compiled.compilation().patches();
                    buildingAssets = compiled.compilation().assetUses();
                    circulation.addAll(compiled.compilation().circulation());
                } else {
                    com.formacraft.common.terrain.TerrainStrategySampler terrainSampler =
                            new com.formacraft.common.terrain.TerrainStrategySampler();
                    final LlmPlan compilePlan = llmPlan;
                    final BlockPos compileOrigin = planOrigin;
                    var compilation = ComponentPlanCompiler.withLibrarySnapshot(activeSessionSnap, () ->
                            ComponentPlanCompiler.compileWithCirculation(
                                    compilePlan, compileOrigin, serverWorld, terrainSampler, false));
                    patches = compilation.patches();
                    buildingAssets = compilation.assetUses();
                    circulation.addAll(compilation.circulation());
                }
            }

            // Compilation failures invalidate mixed plans as well as assembly-only plans.
            var compileFailure = com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
            if (compileFailure != null) {
                reportCapabilityGap(player, req, hbAlive, compileFailure);
                return true;
            }
            var conversion = PlanPatchConverter.convert(patches, planOrigin);
            List<PlannedBlock> plannedBlocks = conversion.blocks();
            if (conversion.invalid() > 0) {
                FormacraftMod.LOGGER.warn(
                        "LlmPlan: {} invalid blocks (critical={}, softRecovered={}) out of {} patches",
                        conversion.invalid(), conversion.criticalInvalid(), conversion.softRecovered(),
                        patches.size());
            }
            if (conversion.hasCriticalFailure()) {
                String sample = conversion.samples().stream()
                        .filter(PlanPatchConverter.Diagnostic::critical)
                        .map(d -> String.format("(%d,%d,%d):%s", d.dx(), d.dy(), d.dz(), d.targetBlock()))
                        .reduce((a, b) -> a + "; " + b)
                        .orElse("n/a");
                reportCapabilityGap(player, req, hbAlive, new com.formacraft.common.llm.dto.CapabilityGap(
                        "E_PLAN_INVALID_CRITICAL_PATCH",
                        "关键 Patch 无效，已拒绝生成（critical=" + conversion.criticalInvalid() + "）样例: " + sample,
                        "patches[].targetBlock",
                        List.of("修正非法方块 ID / 属性", "检查楼梯/屋顶/基础等结构构件材质")
                ));
                return true;
            }

            if (plannedBlocks.isEmpty()) {
                com.formacraft.common.llm.dto.CapabilityGap compileGap =
                        com.formacraft.server.assembly.AssemblyCompileDiagnostics.get();
                if (compileGap != null || com.formacraft.server.assembly.AssemblyPlanCapability.isAssemblyOnly(llmPlan)) {
                    reportCapabilityGap(player, req, hbAlive, compileGap != null
                            ? compileGap
                            : new com.formacraft.common.llm.dto.CapabilityGap(
                                    "E_ASSEMBLY_EMPTY_OUTPUT",
                                    "ASSEMBLY plan compiled to zero blocks",
                                    "components[]",
                                    List.of("Check params.assembly preset/graph.", "Use exported schema types and ports.")
                            ));
                    return true;
                }
                // Empty compile with no structure fallback: leave metrics to the processor's
                // preview_unhandled_no_structure_fallback when returning false.
                return false;
            }

            FormacraftMod.LOGGER.info("LlmPlan: converted {} patches to {} planned blocks (origin: {})",
                    patches.size(), plannedBlocks.size(), planOrigin);

            SitePlacement.Choice placement = null;
            ClusterPlacement.Result compound = null;
            String landingSummary = "";
            String walkwaySummary = ClusterWalkways.requested(req) ? "内部步道需要多个独立落地单元。" : "";
            BuildingLandingPlanner.Site rotatedSite = null;
            String orientation = "保留原朝向";
            boolean split=SplitLevelPlanner.requested(req);
            boolean autoSplit=SplitLevelPlanner.auto(req);
            if (!split && SitePlacement.requested(req)) {
                var initial = com.formacraft.server.terrain.BuildingLandingPlanner.sites(llmPlan,planOrigin);
                var strategy = llmPlan.globalConstraints()==null ? null : llmPlan.globalConstraints().terrainStrategy();
                if (!fixedBase && !initial.isEmpty() && !LlmPlanTerrainBounds.hasAuthoredSupports(llmPlan)
                        && !LlmPlanTerrainBounds.wantsStiltFoundation(req)
                        && (strategy==null || strategy==GlobalConstraints.TerrainStrategy.ADAPTIVE
                            || strategy==GlobalConstraints.TerrainStrategy.TERRACE)) {
                    if (initial.size()==1) {
                        placement = SitePlacement.choose(req,LlmPlanTerrainBounds.computePlannedBlockBounds(plannedBlocks),
                                initial.getFirst().body().minY());
                    } else {
                        compound = ClusterPlacement.choose(req,initial,plannedBlocks);
                        if (compound!=null) placement=compound.choice();
                    }
                }
                if (placement==null) {
                    hbAlive.set(false);
                    ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                            "自动选址未找到适用方案。请使用逐格采样的陆地建筑或建筑群，检查选区、固定标高和地形策略，或移除【自动选址】。"));
                    return true;
                }
                if (compound==null && SitePlacement.rotationRequested(req)) {
                    var source=initial.getFirst();
                    var rotation=StreetRotation.toward(planOrigin,source.facing(),placement.access());
                    if (placement.roadDistance()==0 || rotation==null) {
                        orientation="未识别可达临街面，保留原朝向";
                    } else if (rotation.turn()==net.minecraft.util.BlockRotation.NONE) {
                        orientation="原朝向已临街";
                    } else if (com.formacraft.server.dsl.FbdRepairLoop.hasProgram(llmPlan)) {
                        orientation="保留源程序朝向";
                    } else {
                        var rotated=SitePlacement.choose(req,rotation.bounds(
                                LlmPlanTerrainBounds.computePlannedBlockBounds(plannedBlocks)),source.body().minY());
                        if (rotated!=null && rotated.roadDistance()>0 && rotated.access().equals(placement.access())) {
                            placement=rotated;
                            plannedBlocks=plannedBlocks.stream().map(rotation::cell).toList();
                            circulation.replaceAll(rotation::flight);
                            var box=rotation.bounds(source.body());
                            int x=rotated.dx(),z=rotated.dz();
                            rotatedSite=new BuildingLandingPlanner.Site(new Bounds(box.minX()+x,box.minY(),box.minZ()+z,
                                    box.maxX()+x,box.maxY(),box.maxZ()+z),rotation.target());
                            orientation="已转向"+rotated.access();
                        } else orientation="旋转后未通过选址复核，保留原朝向";
                    }
                }
                int dx=placement.dx(), dz=placement.dz();
                planOrigin=planOrigin.add(dx,0,dz);
                plannedBlocks=plannedBlocks.stream().map(cell -> new PlannedBlock(
                        cell.getPos().add(dx,0,dz),cell.getTargetState(),cell.getSource())).toList();
            }
            var initialSites = rotatedSite==null ? BuildingLandingPlanner.sites(llmPlan, planOrigin) : List.of(rotatedSite);
            SplitLevelPlanner.Plan splitPlan=null;
            if(split && (fixedBase || initialSites.size()<2 || initialSites.size()>4 || !circulation.isEmpty()
                    || com.formacraft.server.dsl.FbdRepairLoop.hasProgram(llmPlan)
                    || LlmPlanTerrainBounds.hasAuthoredSupports(llmPlan) || LlmPlanTerrainBounds.wantsStiltFoundation(req)
                    || (!autoSplit && !SplitLevelPlanner.surveyed(req,initialSites))
                    || llmPlan.globalConstraints()!=null && llmPlan.globalConstraints().terrainStrategy()!=null
                        && llmPlan.globalConstraints().terrainStrategy()!=GlobalConstraints.TerrainStrategy.ADAPTIVE)) {
                hbAlive.set(false);
                ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                        "山地错层需要2–4 个贴邻独立体量完整位于已采样自然陆地和自适应地形。请勿锁定标高或预设楼梯、架空支撑及源程序。"));
                return true;
            }
            SplitLevelPlanner.Placement splitChoice=null;
            if(autoSplit) {
                var sourceCells=plannedBlocks;
                splitChoice=BuildConstraintContext.withRequest(req,()->SplitLevelPlanner.choose(req,sourceCells,
                        initialSites,BuildingLandingPlanner.ground(serverWorld),
                        com.formacraft.server.terrain.TerrainSupportPolicy.fromRequest(req)));
                if(splitChoice==null) {
                    hbAlive.set(false);
                    ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                            "错层选址未找到可通行方案。请检查裸地采样、选区、共墙和楼梯净空，或移除【自动选址】。"));
                    return true;
                }
                planOrigin=planOrigin.add(splitChoice.dx(),0,splitChoice.dz());
                splitPlan=splitChoice.plan();
            }
            var landingSites=autoSplit ? splitChoice.sites() : initialSites;
            if (!fixedBase) {
            boolean authoredSupports = LlmPlanTerrainBounds.hasAuthoredSupports(llmPlan);
            if (authoredSupports) {
                // Keep authored stilts (no cobble pad / no dy), but drop posts to lakebed / solid ground.
                int before = plannedBlocks.size();
                plannedBlocks = com.formacraft.server.terrain.BuildingLandingPlanner.extendAuthoredSupportsToGround(
                        plannedBlocks, com.formacraft.server.terrain.BuildingLandingPlanner.ground(serverWorld));
                if (plannedBlocks.size() > before) {
                    FormacraftMod.LOGGER.info("LlmPlan stilts: anchored {} authored post blocks to terrain bed",
                            plannedBlocks.size() - before);
                }
            }
            if (!landingSites.isEmpty() && !authoredSupports) {
                var landingStrategy = llmPlan.globalConstraints() != null && llmPlan.globalConstraints().terrainStrategy() != null
                        ? llmPlan.globalConstraints().terrainStrategy() : GlobalConstraints.TerrainStrategy.ADAPTIVE;
                final List<PlannedBlock> landingInput = plannedBlocks;
                boolean linkDoors=compound!=null && ClusterWalkways.requested(req);
                var requestedPolicy=com.formacraft.server.terrain.TerrainSupportPolicy.fromRequest(req);
                var landingPolicy=linkDoors ? new com.formacraft.server.terrain.TerrainSupportPolicy(
                        requestedPolicy.mode(),false,requestedPolicy.material(),requestedPolicy.cutMode(),
                        requestedPolicy.clearAboveFoundation(),requestedPolicy.rim()) : requestedPolicy;
                if(split && !autoSplit) splitPlan=BuildConstraintContext.withRequest(req, () ->
                        SplitLevelPlanner.prepare(landingInput,landingSites,BuildingLandingPlanner.ground(serverWorld),landingPolicy,req));
                var landing = split ? splitPlan.landing() : BuildConstraintContext.withRequest(req, () ->
                        com.formacraft.server.terrain.BuildingLandingPlanner.prepare(landingInput, landingSites,
                                com.formacraft.server.terrain.BuildingLandingPlanner.ground(serverWorld), landingStrategy,
                                LlmPlanTerrainBounds.wantsStiltFoundation(req), Blocks.COBBLESTONE.getDefaultState(),
                                landingPolicy));
                if (landing.problem() != null) {
                    hbAlive.set(false);
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(landing.problem()));
                    LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "terrain:" + landing.problem());
                    return true;
                }
                if (compound!=null && ClusterPlacement.splitsLink(landingInput,landingSites,landing)) {
                    hbAlive.set(false);
                    ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                            "分栋落地会断开跨栋连接，请改用统一基底，或先建各栋再连接。"));
                    return true;
                }
                plannedBlocks = landing.blocks();
                if(linkDoors) {
                    var walkways=ClusterWalkways.plan(req,landingSites,landing,BuildingLandingPlanner.ground(serverWorld));
                    walkwaySummary=walkways.status();
                    if(!walkways.edits().isEmpty()) {
                        plannedBlocks=new ArrayList<>(plannedBlocks);
                        plannedBlocks.addAll(walkways.edits());
                    }
                }
                if (compound!=null) {
                    var levels=new java.util.IntSummaryStatistics();
                    for(var unit:landingSites) {
                        levels.accept(unit.body().minY()+landing.siteShifts().getOrDefault(unit,landing.dy()));
                    }
                    landingSummary="实际基底 Y "+levels.getMin()+" 至 "+levels.getMax()
                            +(landing.siteShifts().isEmpty() ? "，整体落地。" : "，分组落地。");
                }
                if (placement!=null || split) {
                    var constraints=BuildConstraintContext.withRequest(req,BuildConstraintContext::current);
                    if (plannedBlocks.stream().anyMatch(cell -> !constraints.allow(cell.getPos()))) {
                        hbAlive.set(false);
                        ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                                "自动选址后的实际基础或建筑超出可建范围，请调整选区后再试。"));
                        return true;
                    }
                }
                if(landing.deferredAccess()>0) {
                    ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildStatusPayload(
                            "建筑可以生成；有"+landing.deferredAccess()+"处入口尚未连接自然地面，可在之后补建栈道、楼梯或连廊。"));
                    FormacraftMod.LOGGER.info("LlmPlan landing: deferredAccess={}",landing.deferredAccess());
                }
                if(!landing.siteShifts().isEmpty()) {
                    var adjusted=new ArrayList<com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight>();
                    for(var flight:circulation) {
                        var points=new java.util.LinkedHashSet<BlockPos>(flight.occupied());
                        points.addAll(flight.clearance());
                        var displacements=new java.util.HashSet<Integer>();
                        for(var point:points) displacements.add(landing.displacement(point.add(planOrigin)));
                        if(displacements.size()>1)
                            throw new IllegalArgumentException("跨建筑楼梯不能使用不同的落地高度，请使用连接平台。");
                        int shift=displacements.isEmpty()?0:displacements.iterator().next();
                        adjusted.add(com.formacraft.server.assembly.AssemblyCirculationConstraints.shift(flight,new BlockPos(0,shift,0)));
                    }
                    circulation=adjusted;
                }
                planOrigin = planOrigin.up(landing.dy());
                FormacraftMod.LOGGER.info("LlmPlan landing: sites={}, dy={}, supportBlocks={}, accessSteps={}",
                        landingSites.size(), landing.dy(), landing.supports(), landing.steps());
            } else {
                // ========== 地形平整：在生成建筑之后平整地坪 ==========
                boolean terrainPadApplied = false;
                boolean useGeneratedFootprint = llmPlan.components() != null && llmPlan.components().stream()
                        .anyMatch(AssemblyPatchGenerator::usesGeneratedTerrainFootprint);
                boolean wantsStiltFoundation = LlmPlanTerrainBounds.wantsStiltFoundation(req);
                // 获取地形策略
                GlobalConstraints.TerrainStrategy terrainStrategy =
                        (llmPlan.globalConstraints() != null && llmPlan.globalConstraints().terrainStrategy() != null)
                                ? llmPlan.globalConstraints().terrainStrategy()
                                : GlobalConstraints.TerrainStrategy.ADAPTIVE;

                // 如果策略是 ADAPTIVE 或 FLATTEN，进行地坪平整（栅栏/栏杆等线性构件跳过，避免 10×10 石台）
                boolean b = llmPlan.styleAttributes() != null && llmPlan.styleAttributes().floorMaterial() != null;
                if ((terrainStrategy == GlobalConstraints.TerrainStrategy.ADAPTIVE || terrainStrategy == GlobalConstraints.TerrainStrategy.FLATTEN)
                        && !wantsStiltFoundation
                        && !LlmPlanTerrainBounds.isLightweightLinearPlan(llmPlan)) {
                    Bounds blockBounds = LlmPlanTerrainBounds.computePlannedBlockBounds(plannedBlocks);
                    Bounds componentBounds = LlmPlanTerrainBounds.computeComponentBounds(llmPlan, planOrigin);
                    Bounds padBounds = LlmPlanTerrainBounds.chooseTerrainPadBounds(componentBounds, blockBounds);
                    if (padBounds == null) {
                        padBounds = blockBounds;
                    }
                    if (padBounds == null) {
                        FormacraftMod.LOGGER.warn("LlmPlan: failed to compute terrain pad bounds, skipping terrain flattening");
                    } else {
                        int minX = padBounds.minX();
                        int minY = padBounds.minY();
                        int minZ = padBounds.minZ();
                        int maxX = padBounds.maxX();
                        int maxY = padBounds.maxY();
                        int maxZ = padBounds.maxZ();

                        int width = Math.max(10, padBounds.width());
                        int depth = Math.max(10, padBounds.depth());
                        BlockPos center = padBounds.centerAtY(planOrigin.getY());

                        TerrainFit.FootprintAnalysis analysis = TerrainFit.analyze(serverWorld, center, width, depth);

                        // 计算目标高度：优先使用 anchor，高度偏差过大时回落到地形中位数
                        int targetY = planOrigin.getY();
                        int minAllowed = analysis.minY() - 2;
                        int maxAllowed = analysis.maxY() + 6;
                        if (targetY < minAllowed || targetY > maxAllowed) {
                            targetY = analysis.medianY() + 1;
                        }

                        // A terrain base change is one rigid translation of the whole plan.
                        int terrainDy = targetY - planOrigin.getY();
                        if (terrainDy != 0) {
                            plannedBlocks = LlmPlanTerrainBounds.translateBlocks(plannedBlocks, terrainDy);
                            planOrigin = planOrigin.up(terrainDy);
                            minY += terrainDy;
                            maxY += terrainDy;
                            center = center.up(terrainDy);
                        }

                        // 选择填充材料
                        BlockState fillMaterial = b
                                ? resolveTerrainFillMaterial(llmPlan.styleAttributes().floorMaterial())
                                : Blocks.COBBLESTONE.getDefaultState();

                        // 生成平整地坪的 PlannedBlock
                        final int finalMinX = minX;
                        final int finalMinZ = minZ;
                        final int finalMaxX = maxX;
                        final int finalMaxZ = maxZ;
                        final int finalMinY = minY;
                        final int finalMaxY = maxY;
                        final int finalTargetY = targetY;
                        final int finalWidth = width;
                        final int finalDepth = depth;
                        final BlockPos finalCenter = center;
                        final BlockState finalFillMaterial = fillMaterial;
                        final com.formacraft.server.terrain.BuildingOccupancyMask occupancy =
                                com.formacraft.server.terrain.BuildingOccupancyMask.fromSolidBlocks(plannedBlocks);
                        final List<BlockPos> bearingFootprint = useGeneratedFootprint
                                ? com.formacraft.server.build.StructureSupportAnalysis.groundContacts(
                                        plannedBlocks, finalTargetY) : List.of();
                        List<PlannedBlock> terrainPadBlocks = BuildConstraintContext.withRequest(req, () -> {
                            List<PlannedBlock> out = new ArrayList<>();
                            java.util.LinkedHashSet<BlockPos> cleared = new java.util.LinkedHashSet<>();
                            int buildingHeight = Math.max(1, finalMaxY - finalMinY + 1);
                            int padDepth = terrainStrategy == GlobalConstraints.TerrainStrategy.FLATTEN ? 4 : 1;
                            int clearHeight = terrainStrategy == GlobalConstraints.TerrainStrategy.FLATTEN
                                    ? buildingHeight + 8
                                    : Math.max(buildingHeight + 2, Math.min(12, buildingHeight + 4));

                            if (terrainStrategy == GlobalConstraints.TerrainStrategy.FLATTEN) {
                                out.addAll(TerrainFit.balancedPad(
                                        serverWorld, finalCenter, finalWidth, finalDepth, finalTargetY, finalFillMaterial, padDepth, clearHeight, true, true));
                            } else if (useGeneratedFootprint) {
                                // Only bearing columns, not roof overhangs or gaps between independent pavilions.
                                out.addAll(TerrainFit.adaptivePad(serverWorld, bearingFootprint, finalTargetY,
                                        finalFillMaterial, padDepth, 0, true, true));
                            } else {
                                // Always pad+clear under footprint (range<=1 still buries doors on mild slopes).
                                out.addAll(TerrainFit.adaptivePad(
                                        serverWorld, finalCenter, finalWidth, finalDepth, finalTargetY, finalFillMaterial, padDepth, clearHeight, true, true));
                            }

                            // 占地掩码驱动清净空：含地坪层，避免入口被草方块/土坡挡住
                            int clearFromY = finalTargetY;
                            int clearBuffer = 5;
                            if (!occupancy.isEmpty()) {
                                for (long col : occupancy.columnKeys()) {
                                    int x = com.formacraft.server.terrain.BuildingOccupancyMask.unpackX(col);
                                    int z = com.formacraft.server.terrain.BuildingOccupancyMask.unpackZ(col);
                                    int columnTop = occupancy.maxYInColumn(x, z, finalMaxY);
                                    int clearToY = Math.min(columnTop + clearBuffer,
                                            Math.max(finalMaxY + clearBuffer, finalMinY + buildingHeight + clearBuffer));
                                    for (int y = clearFromY; y <= clearToY; y++) {
                                        BlockPos clearPos = new BlockPos(x, y, z);
                                        if (!cleared.add(clearPos.toImmutable())) continue;
                                        if (!com.formacraft.server.build.BuildConstraintContext.allow(clearPos)) continue;
                                        if (!com.formacraft.server.world.WorldBuildBounds.isChunkReady(serverWorld, clearPos)) continue;
                                        net.minecraft.block.BlockState current = serverWorld.getBlockState(clearPos);
                                        if (com.formacraft.server.terrain.TerrainFit.isProtectedFromTerrainOverwrite(current)) continue;
                                        if (!current.isAir()) {
                                            out.add(new PlannedBlock(clearPos, Blocks.AIR.getDefaultState(), com.formacraft.common.build.GeometrySource.generated("terrain_clearance")));
                                        }
                                    }
                                }
                            }
                            return out;
                        });
                        if (useGeneratedFootprint && terrainStrategy == GlobalConstraints.TerrainStrategy.ADAPTIVE)
                            terrainPadApplied = true; // A second rectangular pad would fill the gaps again.

                        // 将地坪平整的方块添加到结果的最前面（确保先清理地形，再放置建筑）
                        if (!terrainPadBlocks.isEmpty()) {
                            List<PlannedBlock> merged = new ArrayList<>(terrainPadBlocks.size() + plannedBlocks.size());
                            merged.addAll(terrainPadBlocks);
                            merged.addAll(plannedBlocks);
                            plannedBlocks = merged;
                            terrainPadApplied = true;

                            FormacraftMod.LOGGER.info("LlmPlan: flattened terrain area {}x{} at Y={}, cleared building space up to Y={}, added {} pad blocks",
                                    width, depth, targetY, Math.max(maxY + 5, minY + Math.max(1, maxY - minY + 1) + 5), terrainPadBlocks.size());
                        }
                    }
                }

                // 地形基础处理（仅 LlmPlan）：根据地形起伏决定台阶/支柱/覆土
                if (!plannedBlocks.isEmpty()
                        && !authoredSupports
                        && !LlmPlanTerrainBounds.isLightweightLinearPlan(llmPlan)
                        && llmPlan.globalConstraints() != null
                        && llmPlan.globalConstraints().terrainStrategy() != null
                        && llmPlan.globalConstraints().terrainStrategy()
                        != GlobalConstraints.TerrainStrategy.PRESERVE) {
                    int minX = Integer.MAX_VALUE;
                    int minY = Integer.MAX_VALUE;
                    int minZ = Integer.MAX_VALUE;
                    int maxX = Integer.MIN_VALUE;
                    int maxY = Integer.MIN_VALUE;
                    int maxZ = Integer.MIN_VALUE;
                    for (PlannedBlock pb : plannedBlocks) {
                        if (pb == null || pb.getPos() == null) continue;
                        BlockPos p = pb.getPos();
                        minX = Math.min(minX, p.getX());
                        minY = Math.min(minY, p.getY());
                        minZ = Math.min(minZ, p.getZ());
                        maxX = Math.max(maxX, p.getX());
                        maxY = Math.max(maxY, p.getY());
                        maxZ = Math.max(maxZ, p.getZ());
                    }

                    int width = Math.max(1, maxX - minX + 1);
                    int depth = Math.max(1, maxZ - minZ + 1);
                    int blockHeight = Math.max(1, maxY - minY + 1);
                    BlockPos center = new BlockPos((minX + maxX) / 2, planOrigin.getY(), (minZ + maxZ) / 2);

                    TerrainFit.FootprintAnalysis analysis = TerrainFit.analyze(serverWorld, center, width, depth);
                    FoundationType foundationType = FoundationPlanner.chooseType(analysis.range(), blockHeight, null);
                    GlobalConstraints.TerrainStrategy strategy =
                            llmPlan.globalConstraints().terrainStrategy();
                    if (wantsStiltFoundation) {
                        foundationType = FoundationType.STILT;
                    } else if (strategy == GlobalConstraints.TerrainStrategy.TERRACE) {
                        foundationType = FoundationType.STEPPED;
                    } else if (strategy == GlobalConstraints.TerrainStrategy.FLATTEN) {
                        foundationType = FoundationType.FLAT_PAD;
                    }

                    FoundationPlanner.Decision fd = FoundationPlanner.knobsFor(
                            foundationType,
                            analysis.range(),
                            blockHeight,
                            2,
                            6
                    );
                    if (!wantsStiltFoundation
                            && strategy == GlobalConstraints.TerrainStrategy.ADAPTIVE
                            && (fd.type() == FoundationType.FLAT_PAD || fd.type() == FoundationType.STEPPED)
                            && fd.padDepth() > 1) {
                        fd = new FoundationPlanner.Decision(fd.type(), 1, fd.clearHeight(), fd.stilt());
                    }

                    BlockState fillMaterial = b
                            ? resolveTerrainFillMaterial(llmPlan.styleAttributes().floorMaterial())
                            : Blocks.COBBLESTONE.getDefaultState();

                    int baseY = minY;
                    // 创建 final 变量供 lambda 使用
                    final int finalMinY = Math.min(minY, analysis.minY());
                    final int finalMaxY = Math.max(maxY, analysis.maxY());
                    final int finalBaseY = baseY;
                    final BlockState finalFillMaterial = fillMaterial;
                    final FoundationPlanner.Decision finalFd = fd;

                    TerrainAdaptationEngine.Bounds bounds = new TerrainAdaptationEngine.Bounds(
                            new BlockPos(minX, finalMinY, minZ),
                            new BlockPos(maxX, finalMaxY, maxZ),
                            false
                    );

                    boolean skipPadFoundation = terrainPadApplied
                            && (finalFd.type() == FoundationType.FLAT_PAD || finalFd.type() == FoundationType.STEPPED
                                || useGeneratedFootprint && strategy == GlobalConstraints.TerrainStrategy.ADAPTIVE && !wantsStiltFoundation);
                    List<PlannedBlock> terrainPrep = skipPadFoundation ? List.of()
                            : BuildConstraintContext.withRequest(req, () -> switch (finalFd.type()) {
                                case STILT -> TerrainAdaptationEngine.anchorPillars(
                                        serverWorld,
                                        bounds,
                                        finalBaseY,
                                        finalFillMaterial,
                                        Math.max(6, finalFd.clearHeight() + 4),
                                        true,
                                        true
                                );
                                case EMBEDDED -> TerrainAdaptationEngine.carve(
                                        serverWorld,
                                        bounds,
                                        finalBaseY - Math.max(0, finalFd.padDepth()),
                                        finalFd.clearHeight()
                                );
                                case STEPPED, FLAT_PAD -> TerrainFit.balancedPad(
                                        serverWorld,
                                        center,
                                        width,
                                        depth,
                                        finalBaseY,
                                        finalFillMaterial,
                                        finalFd.padDepth(),
                                        finalFd.clearHeight(),
                                        true,
                                        true
                                );
                            });

                    if (terrainPrep != null && !terrainPrep.isEmpty()) {
                        List<PlannedBlock> merged = new ArrayList<>(terrainPrep.size() + plannedBlocks.size());
                        merged.addAll(terrainPrep);
                        merged.addAll(plannedBlocks);
                        plannedBlocks = merged;
                    }
                }

            }

            } // A locked work plane bypasses automatic landing / terrain pads.

            com.formacraft.common.build.GeneratedStructure generated =
                    new com.formacraft.common.build.GeneratedStructure(
                            player.getUuid(),
                            planOrigin,
                            "LlmPlan generated structure",
                            plannedBlocks
                    );

            var worldCirculation = new ArrayList<com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight>();
            for (var flight : circulation)
                worldCirculation.add(com.formacraft.server.assembly.AssemblyCirculationConstraints.shift(flight, planOrigin));
            BuildPreviewPipeline.Result pipeline = BuildPreviewPipeline.prepare(
                    player,
                    serverWorld,
                    generated,
                    null,
                    req,
                    java.util.Optional.empty(),
                    worldCirculation,
                    !fixedBase && !landingSites.isEmpty()
            );

            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> previewSoftWarnings = List.of();
            var rawSofts = com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings();
            if (!rawSofts.isEmpty()) {
                previewSoftWarnings = List.copyOf(rawSofts);
                for (var warn : previewSoftWarnings) {
                    if (warn == null) continue;
                    FormacraftMod.LOGGER.warn("Assembly soft warning [{}] ({}): {}",
                            warn.code(), warn.componentId(), warn.message());
                    if (pipeline.report() != null) {
                        pipeline.report().add(
                                com.formacraft.server.build.quality.BuildQualitySeverity.WARNING,
                                warn.code() == null ? "DECOR_COMPONENT_SKIPPED" : warn.code(),
                                warn.message()
                        );
                    }
                }
                if (pipeline.report() != null) {
                    PreviewStorage.storeQualityReport(player, pipeline.report());
                }
            }

            if (allowGeometryRepair && com.formacraft.server.dsl.FbdRepairLoop.hasProgram(llmPlan)) {
                BlockPos verifyOrigin = planOrigin;
                var baseline = com.formacraft.server.dsl.FbdGeometryQualityVerifier.verify(
                        llmPlan, verifyOrigin, serverWorld::getBlockState);
                if (baseline != null && !baseline.activeDiagnostics().isEmpty()) {
                    var outcome = com.formacraft.server.dsl.FbdGeometryRepairOrchestrator.tryRepair(
                            llmPlan,
                            baseline,
                            candidate -> com.formacraft.server.dsl.FbdGeometryQualityVerifier.verify(
                                    candidate, verifyOrigin, serverWorld::getBlockState));
                    if (outcome.accepted()) {
                        FormacraftMod.LOGGER.info(
                                "FBD geometry repair accepted: y={} reason={}; regenerating preview",
                                outcome.y(), outcome.reason());
                        return tryBuildPreview(
                                player, req, outcome.plan(), origin, serverWorld, hbAlive, false, null, activeSessionSnap);
                    }
                } else if (pipeline.report() != null && !pipeline.report().activeDiagnostics().isEmpty()) {
                    // Still log pipeline-based eligibility when raw baseline has no active issues.
                    var assessment = com.formacraft.server.dsl.FbdGeometryRepairGuard.assess(
                            llmPlan, pipeline.report());
                    FormacraftMod.LOGGER.info(
                            "FBD geometry repair assessment: eligible={} reason={} path={} instances={}",
                            assessment.eligible(), assessment.reason(),
                            assessment.eligible() ? assessment.permit().path() : "-",
                            assessment.eligible() ? assessment.permit().affectedInstances() : 0);
                }
            }

            if (!pipeline.delivered() || pipeline.structure() == null) {
                if (pipeline.report() != null) {
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                            pipeline.report().summaryZh()
                    ));
                }
                String failedSoftSummary = formatSoftWarningsSummary(previewSoftWarnings);
                if (!failedSoftSummary.isEmpty()) {
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                            failedSoftSummary
                    ));
                }
                hbAlive.set(false);
                if (pipeline.report() != null) {
                    LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "quality:" + pipeline.report().summaryZh());
                }
                return true;
            }

            com.formacraft.common.build.GeneratedStructure structure = pipeline.structure();
            if(splitPlan!=null && !splitPlan.intact(structure.getBlocks())) {
                hbAlive.set(false);
                ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildErrorPayload(
                        "错层楼梯、入口平台或通行净空在预览处理后发生变化，请调整方案。"));
                return true;
            }
            com.formacraft.server.terrain.SiteMapBuilder siteMap=null;
            if (pipeline.report() != null && (req.getPromptMode() == null || req.getPromptMode().isBlank()
                    || "BUILD".equalsIgnoreCase(req.getPromptMode()))) {
                if(req.getSiteContext()!=null && req.getSiteContext().inner().coverage()>=0.8
                        && ServerPlayNetworking.canSend(player,com.formacraft.common.network.SiteMapPayload.ID))
                    siteMap=new com.formacraft.server.terrain.SiteMapBuilder(req.getSiteContext(),
                            BuildConstraintContext.withRequest(req,BuildConstraintContext::current));
                var impact = com.formacraft.server.terrain.SiteImpact.inspect(serverWorld,structure,req.getSiteContext(),siteMap);
                impact.report(pipeline.report());
                player.sendMessage(net.minecraft.text.Text.literal(
                        impact.summary(pipeline.report().stats().clippedByConstraint)),false);
                if (pipeline.report().hasFatal()) {
                    hbAlive.set(false);
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                            pipeline.report().summaryZh()));
                    return true;
                }
            }
            String assetLockId = BuildingAssetArchiveSupport.save(player,serverWorld,llmPlan,structure,buildingAssets);
            var surveyed = com.formacraft.server.terrain.SiteSurveyService.bindSurface(
                    serverWorld, structure.withAssetLock(assetLockId), req.getSiteContext());
            PreviewStorage.storeStructure(player, surveyed, activeSnapFp, true);
            if (origin != null && llmPlan.anchor() != null && anchorTooFar(origin,
                    new BlockPos(llmPlan.anchor().x(), llmPlan.anchor().y(), llmPlan.anchor().z()))) {
                player.sendMessage(net.minecraft.text.Text.literal(
                        "方案锚点超出距离上限，已改用光标位置作为选址起点，请核对预览落点。"), false);
            }
            if(splitPlan!=null) {
                if(splitChoice!=null) player.sendMessage(net.minecraft.text.Text.literal(
                        "错层选址：偏移 X "+splitChoice.dx()+"、Z "+splitChoice.dz()+"，估算挖 "+splitChoice.cut()
                        +" 格、填 "+splitChoice.fill()+" 格，复核 "+splitChoice.attempts()+" 处。"
                        +(splitChoice.rotated()?"顺时针转 90°，":"保留原朝向，")+splitChoice.slope()+"。"),false);
                var shifts=splitPlan.landing().siteShifts();
                var levels=landingSites.stream().map(unit->String.valueOf(unit.body().minY()+shifts.get(unit)))
                        .collect(java.util.stream.Collectors.joining(" / "));
                player.sendMessage(net.minecraft.text.Text.literal("山地错层：各体量楼板 Y "+levels
                        +"，室内石砖楼梯共 "+splitPlan.landing().steps()+" 级。"
                        +(splitPlan.outdoorSteps()>=0?splitPlan.platformLabel()+"，"+splitPlan.approachType()+"台阶 "+splitPlan.outdoorSteps()+" 级。":"")),false);
            }
            if(!walkwaySummary.isEmpty()) player.sendMessage(net.minecraft.text.Text.literal(walkwaySummary),false);
            if (compound!=null) {
                player.sendMessage(net.minecraft.text.Text.literal("建筑群选址："+compound.shells()+" 个单元，初筛通过 "
                        +placement.count()+" 处，整体偏移 X "+placement.dx()+"、Z "+placement.dz()+"，保留各栋朝向。"
                        +(compound.gap()>=0 ? "组间最小水平净距 "+compound.gap()+" 格。" : "相连单元保持整体。")
                        +"正面短距通行初筛 "+compound.approaches()+"/"+compound.shells()
                        +"，基础估算挖 "+placement.cut()+" 格、填 "+placement.fill()+" 格。"+landingSummary),false);
            } else if (placement!=null) {
                player.sendMessage(net.minecraft.text.Text.literal("自动选址：初筛通过 "+placement.count()
                        +" 处，水平偏移 X "+placement.dx()+"、Z "+placement.dz()+"，预览原点 "+planOrigin.toShortString()
                        +"。外包范围估算挖 "+placement.cut()+" 格、填 "+placement.fill()+" 格，入口参考方向："
                        +placement.access()+"，"+orientation+"。"
                        +(placement.roadDistance()>0 ? "疑似道路距外包边 "+placement.roadDistance()+" 格。" : "")
                        +"水岸："+placement.waterSide()+"。"
                        +(placement.clearance()>=0 ? "最近登记建筑水平净距（方格） "+placement.clearance()+" 格。" : "")),false);
            }
            // storeStructure clears prior FBD/quality; restore only what belongs to this preview.
            if (com.formacraft.server.dsl.FbdRepairLoop.hasProgram(llmPlan)) {
                PreviewStorage.storeSourcePlan(player, llmPlan);
            }
            if (pipeline.report() != null) {
                PreviewStorage.storeQualityReport(player, pipeline.report());
            }

            List<OutlineBlock> outline =
                    com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(structure.getBlocks());
            FormaCraftServerNetworking.sendPreviewOutline(player, outline, structure);
            if(siteMap!=null && !outline.isEmpty())
                ServerPlayNetworking.send(player,siteMap.finish(placement==null ? "未推荐" : placement.access()));

            PreviewStorage.setPreview(player, true);
            if (assetLockId != null) ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildStatusPayload(
                    "建筑构件版本已锁定："+assetLockId+"；可用 /forma_assets list 查看"));

            player.sendMessage(net.minecraft.text.Text.translatable(
                            "formacraft.preview.ready.building"),
                    false);
            if (pipeline.report() != null) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                        pipeline.report().summaryZh()
                ));
            }
            String softWarningSummary = formatSoftWarningsSummary(previewSoftWarnings);
            if (!softWarningSummary.isEmpty()) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                        softWarningSummary
                ));
            }
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                    "LlmPlan preview ready. Use /forma_confirm to build or /forma_cancel to cancel."
            ));
            hbAlive.set(false);

            LlmPlanRoutingMetrics.recordSuccess((player == null ? null : player.getName().getString()), req, patches.size(), plannedBlocks.size());
            IntentFidelityMetrics.recordCompileAttempt(
                    player, req, llmPlan, true, true, null);
            return true;
        } catch (Exception e) {
            hbAlive.set(false);
            FormacraftMod.LOGGER.error("Failed to process LlmPlan", e);
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "process:" + e.getClass().getSimpleName());
            IntentFidelityMetrics.recordCompileAttempt(
                    player, req, llmPlan, true, false,
                    IntentFidelityMetrics.fromGap(new com.formacraft.common.llm.dto.CapabilityGap(
                            "E_PROCESS_EXCEPTION",
                            e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(),
                            "process",
                            List.of())));
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "Failed to process LlmPlan: " + e.getMessage()
            ));
            return true;
        } finally {
            com.formacraft.server.assembly.AssemblyCompileDiagnostics.clear();
            com.formacraft.common.component.query.ComponentRetriever.setViewerPlayer(previousAssetViewer);
            com.formacraft.server.preview.GenerationRequestContext.clear();
        }
    }

    static String formatSoftWarningsSummary(
            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softs
    ) {
        if (softs == null || softs.isEmpty()) {
            return "";
        }
        List<String> distinct = new ArrayList<>();
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (var warn : softs) {
            if (warn == null) continue;
            String code = (warn.code() == null || warn.code().isBlank()) ? "SOFT_WARNING" : warn.code().trim();
            String msg = (warn.message() == null || warn.message().isBlank()) ? "" : warn.message().trim();
            String entry = msg.isEmpty() ? "[" + code + "]" : "[" + code + "] " + msg;
            if (seen.add(entry)) {
                distinct.add(entry);
            }
        }
        if (distinct.isEmpty()) {
            return "";
        }
        int limit = Math.min(3, distinct.size());
        String body = String.join("；", distinct.subList(0, limit));
        if (distinct.size() > limit) {
            body += "（其余 " + (distinct.size() - limit) + " 项见日志）";
        }
        return "编译降级提示（共 " + distinct.size() + " 项）：" + body;
    }

    /**
     * Opening / facade satellite types that are safe as incremental patch.components[] —
     * never MASS / ASSEMBLY / full-shell rebuilds.
     */
    private static final Set<String> INCREMENTAL_COMPONENT_TYPES = Set.of(
            "FACADE_WINDOWS", "WINDOW", "WINDOWS", "FACADE_OPENING", "FACADE",
            "ENTRANCE", "DOOR",
            "SIGNAGE", "DECOR_DETAIL", "DECOR"
    );

    /** Types that imply whole-building rebuild — reject under mode=patch + components[]. */
    private static final Set<String> REBUILD_COMPONENT_TYPES = Set.of(
            "MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_WING", "SIDE_WING", "TOWER",
            "ASSEMBLY", "FOUNDATION", "ROOF", "ROOF_STRUCTURE", "WALL", "SHELL_BOX", "BOX_SHELL"
    );

    private static boolean isIncrementalComponentPatch(LlmPlan plan) {
        if (plan == null || plan.components() == null || plan.components().isEmpty()) {
            return false;
        }
        for (com.formacraft.common.llm.dto.Component c : plan.components()) {
            if (c == null || c.componentType() == null || c.componentType().isBlank()) {
                return false;
            }
            String type = c.componentType().trim().toUpperCase(Locale.ROOT);
            if (REBUILD_COMPONENT_TYPES.contains(type) || type.startsWith("MASS_") || type.contains("ASSEMBLY")) {
                return false;
            }
            if (!INCREMENTAL_COMPONENT_TYPES.contains(type)
                    && !com.formacraft.common.network.IncrementalPrimitivePolicy.allows(
                            com.formacraft.common.network.IncrementalWindowQuery.normalize(c))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Full building compositions mis-tagged as mode=patch (twin pagodas, typology STRUCTURE,
     * MASS_MAIN compounds). Safe to land via the normal build compile path.
     */
    static boolean isCoercibleFullBuildPlan(LlmPlan plan) {
        if (plan == null || plan.components() == null || plan.components().isEmpty()) {
            return false;
        }
        if (isIncrementalComponentPatch(plan)) {
            return false;
        }
        boolean anyPrimary = false;
        for (com.formacraft.common.llm.dto.Component c : plan.components()) {
            if (c == null || c.componentType() == null || c.componentType().isBlank()) {
                continue;
            }
            String type = c.componentType().trim().toUpperCase(Locale.ROOT);
            if ("STRUCTURE".equals(type)) {
                if (!hasTypologyCue(c)) {
                    return false;
                }
                anyPrimary = true;
            } else if ("MASS_MAIN".equals(type) || "MAIN_MASS".equals(type) || "TOWER".equals(type)) {
                anyPrimary = true;
            }
        }
        return anyPrimary;
    }

    private static boolean hasTypologyCue(com.formacraft.common.llm.dto.Component c) {
        if (c.features() != null) {
            for (String f : c.features()) {
                if (f != null && f.toLowerCase(Locale.ROOT).startsWith("typology:")) {
                    return true;
                }
            }
        }
        if (c.params() == null || c.params().isEmpty()) {
            return false;
        }
        Object tid = c.params().get("typology_id");
        if (tid == null) tid = c.params().get("typology");
        return tid != null && !String.valueOf(tid).isBlank();
    }

    /**
     * Incremental patch satellites often arrive with style library tags
     * ({@code component_request:…}). Those conflict with envelope protection on
     * FACADE_WINDOWS/ENTRANCE. Strip library requests so the registry generator runs.
     */
    private static LlmPlan sanitizeIncrementalPatchPlan(LlmPlan plan) {
        if (plan == null || plan.components() == null || plan.components().isEmpty()) {
            return plan;
        }
        List<com.formacraft.common.llm.dto.Component> cleaned = new ArrayList<>(plan.components().size());
        boolean anyChanged = false;
        for (com.formacraft.common.llm.dto.Component c : plan.components()) {
            if (c == null) {
                cleaned.add(null);
                continue;
            }
            var normalizedWindow = com.formacraft.common.network.IncrementalWindowQuery.normalize(c);
            boolean dirty = normalizedWindow != c;
            c = normalizedWindow;
            List<String> features = c.features();
            List<String> keptFeatures = features;
            if (features != null && !features.isEmpty()) {
                List<String> kept = new ArrayList<>(features.size());
                for (String f : features) {
                    if (f == null) continue;
                    String lower = f.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("component_request:") || lower.startsWith("group_request:")) {
                        dirty = true;
                        continue;
                    }
                    kept.add(f);
                }
                if (dirty) {
                    keptFeatures = kept;
                }
            }
            java.util.Map<String, Object> params = c.params() == null
                    ? new java.util.HashMap<>()
                    : new java.util.HashMap<>(c.params());
            if (!Boolean.TRUE.equals(params.get("allow_envelope_attach"))) {
                params.put("allow_envelope_attach", true);
                dirty = true;
            }
            if (dirty) {
                anyChanged = true;
                cleaned.add(new com.formacraft.common.llm.dto.Component(
                        c.componentType(),
                        c.slotId(),
                        c.relativePosition(),
                        c.dimensions(),
                        keptFeatures,
                        params));
            } else {
                cleaned.add(c);
            }
        }
        if (!anyChanged) {
            return plan;
        }
        return new LlmPlan(
                plan.mode(),
                plan.styleProfile(),
                plan.anchor(),
                plan.globalConstraints(),
                plan.layout(),
                cleaned,
                plan.genome(),
                plan.styleAttributes(),
                plan.proportionHints(),
                plan.alignmentAndSymmetry(),
                plan.targetSlotId(),
                plan.allowedArea(),
                plan.patch(),
                plan.planProgram(),
                plan.planSkeleton(),
                plan.planStatus(),
                plan.error(),
                plan.capabilityGap(),
                plan.playerFidelityNoticeZh(),
                plan.distinguishingFeatures(),
                plan.enrichmentGuard(),
                plan.planMeta(),
                plan.designSources()
        );
    }

    /**
     * When the look-at target is a remembered FBD building, replace via program diff.
     * @return false if no FBD target (caller continues with new-build preview); true if handled.
     */
    private static boolean tryFbdProgramReplace(
            ServerPlayerEntity player,
            FormaRequest req,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive,
            LlmPlan llmPlan
    ) {
        var memoryManager = com.formacraft.server.build.BuildExecutionService.getInstance().getMemoryManager();
        if (memoryManager == null) return false;

        var dim = serverWorld.getRegistryKey().getValue();
        BlockPos lookAt = origin != null ? origin : player.getBlockPos();
        var query = new com.formacraft.server.edit.BuildingTargetResolver.Query(
                dim, null, req.getSelectionMin(), req.getSelectionMax(), lookAt, 32.0);
        var service = new com.formacraft.server.edit.BuildingEditService(memoryManager);
        var target = service.targets().resolve(query);
        if (!target.ok()) return false;
        var memory = memoryManager.getMemory(target.instance().buildingId().toString());
        if (!com.formacraft.server.edit.BuildingMemoryKeys.hasFbdSourcePlan(memory)) return false;

        hbAlive.set(false);
        var prepared = service.prepareFbdProgramReplace(query, llmPlan, cell ->
                com.formacraft.common.component.transform.BlockStateStringUtil
                        .fromState(serverWorld.getBlockState(cell)));
        if (!prepared.ok()) {
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "building_edit_fbd_refused");
            String msg = prepared.refusals().isEmpty()
                    ? "FBD 程序替换被拒绝。"
                    : String.join("；", prepared.refusals());
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(msg));
            return true;
        }

        com.formacraft.server.state.PlayerProtectedZoneStorage.syncFromRequest(player, req);
        com.formacraft.server.state.PlayerOutlineStorage.syncFromRequest(player, req);
        boolean restrict = req.getPromptMode() != null
                && "MODIFY_REGION".equalsIgnoreCase(req.getPromptMode().trim());
        var ticket = com.formacraft.server.patch.PatchPreviewService.issuePreview(
                player,
                prepared.building().origin(),
                prepared.patches(),
                com.formacraft.server.state.PlayerProtectedZoneStorage.get(player),
                com.formacraft.server.state.PlayerOutlineStorage.get(player),
                restrict,
                req.getSelectionMin(),
                req.getSelectionMax(),
                true,
                null,
                com.formacraft.server.preview.PreviewEditKind.BUILDING_FBD_REPLACE
        );
        if (ticket == null) {
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "building_edit_fbd_preview_failed");
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "FBD 程序替换预览创建失败。"));
            return true;
        }
        com.formacraft.server.edit.BuildingEditService.bindPendingToTicket(
                ticket.id(), player.getUuid(), ticket.expiresAtMillis(), prepared);
        if (com.formacraft.server.edit.BuildingEditPendingRegistry.get(ticket.id()) == null
                || com.formacraft.server.edit.BuildingEditPendingRegistry.peekFbdSourcePlan(ticket.id()) == null) {
            com.formacraft.server.patch.PatchPreviewService.cancel(player, ticket.id());
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "FBD 替换上下文绑定失败，已取消预览。"));
            return true;
        }
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                "FBD 程序替换预览已就绪（确认后可 Undo/Redo）"));
        LlmPlanRoutingMetrics.recordSuccess((player == null ? null : player.getName().getString()), req, prepared.patches().size(), prepared.patches().size());
        return true;
    }

    /**
     * Server-owned Phase-1 roof material replace: AI message supplies material intent only.
     * Always returns true once the intent matches (success preview or explicit refusal).
     */
    private static boolean tryServerOwnedRoofMaterialReplace(
            ServerPlayerEntity player,
            FormaRequest req,
            BlockPos origin,
            ServerWorld serverWorld,
            AtomicBoolean hbAlive
    ) {
        hbAlive.set(false);
        var memoryManager = com.formacraft.server.build.BuildExecutionService.getInstance().getMemoryManager();
        if (memoryManager == null) {
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "building_edit_memory_unavailable");
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "建筑记忆系统未就绪，无法安全执行屋顶材质替换。"));
            return true;
        }

        String material = com.formacraft.server.edit.RoofMaterialReplaceIntent
                .materialPhrase(req.getUserMessage())
                .orElse(req.getUserMessage());
        var dim = serverWorld.getRegistryKey().getValue();
        BlockPos lookAt = origin != null ? origin : player.getBlockPos();
        var query = new com.formacraft.server.edit.BuildingTargetResolver.Query(
                dim,
                null,
                req.getSelectionMin(),
                req.getSelectionMax(),
                lookAt,
                32.0
        );

        var service = new com.formacraft.server.edit.BuildingEditService(memoryManager);
        var target = service.targets().resolve(query);
        if (!target.ok()) {
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "building_edit_target_" + target.failure());
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    com.formacraft.server.edit.BuildingTargetResolver.refusalMessage(target)
                            .orElse("无法确定要修改的建筑。")));
            return true;
        }

        var memory = memoryManager.getMemory(target.instance().buildingId().toString());
        var roof = com.formacraft.server.edit.BuildingPartIndex.fromMemory(memory).roof();
        java.util.Map<BlockPos, String> live = new java.util.LinkedHashMap<>();
        for (BlockPos cell : roof.cells()) {
            BlockState state = serverWorld.getBlockState(cell);
            live.put(cell, com.formacraft.common.component.transform.BlockStateStringUtil.fromState(state));
        }

        var prepared = service.prepareRoofMaterialReplace(query, material, live, null);
        if (!prepared.ok()) {
            LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, "building_edit_roof_refused");
            String msg = prepared.refusals().isEmpty()
                    ? "屋顶材质替换被拒绝。"
                    : String.join("；", prepared.refusals());
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(msg));
            return true;
        }

        com.formacraft.server.state.PlayerProtectedZoneStorage.syncFromRequest(player, req);
        com.formacraft.server.state.PlayerOutlineStorage.syncFromRequest(player, req);
        boolean restrict = req.getPromptMode() != null
                && "MODIFY_REGION".equalsIgnoreCase(req.getPromptMode().trim());
        var ticket = com.formacraft.server.patch.PatchPreviewService.issuePreview(
                player,
                prepared.building().origin(),
                prepared.patches(),
                com.formacraft.server.state.PlayerProtectedZoneStorage.get(player),
                com.formacraft.server.state.PlayerOutlineStorage.get(player),
                restrict,
                req.getSelectionMin(),
                req.getSelectionMax(),
                true,
                null,
                com.formacraft.server.preview.PreviewEditKind.BUILDING_ROOF_MATERIAL
        );
        if (ticket == null) {
            LlmPlanRoutingMetrics.recordError(
                    (player == null ? null : player.getName().getString()), req, "roof_material_preview_failed");
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "屋顶材质替换预览创建失败。"));
            return true;
        }
        com.formacraft.server.edit.BuildingEditService.bindPendingToTicket(
                ticket.id(), player.getUuid(), ticket.expiresAtMillis(), prepared);
        if (com.formacraft.server.edit.BuildingEditPendingRegistry.get(ticket.id()) == null) {
            com.formacraft.server.patch.PatchPreviewService.cancel(player, ticket.id());
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                    "屋顶编辑上下文绑定失败，已取消预览。"));
            return true;
        }
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                "屋顶材质替换预览已就绪（仅屋顶方块；确认后可 Undo/Redo）"));
        LlmPlanRoutingMetrics.recordSuccess((player == null ? null : player.getName().getString()), req, prepared.patches().size(), prepared.patches().size());
        return true;
    }

    /**
     * Shared PreviewTicket path for patch.blocks[] and compiled incremental components[].
     */
    private static boolean issueComponentOrBlockPatchPreview(
            ServerPlayerEntity player,
            FormaRequest req,
            BlockPos origin,
            LlmPlan llmPlan,
            AtomicBoolean hbAlive,
            List<com.formacraft.common.patch.BlockPatch> patchList
    ) {
        // Normalize before ticket/metrics so compile duplicates match Apply identity.
        List<com.formacraft.common.patch.BlockPatch> finalPatches =
                com.formacraft.common.patch.ConfirmedPlanIdentity.toFinalPatches(patchList);
        if (finalPatches.isEmpty()) {
            return false;
        }
        com.formacraft.server.state.PlayerProtectedZoneStorage.syncFromRequest(player, req);
        com.formacraft.server.state.PlayerOutlineStorage.syncFromRequest(player, req);

        BlockPos patchOrigin = resolvePatchOrigin(player, req, origin, llmPlan);
        boolean restrict = req.getPromptMode() != null
                && "MODIFY_REGION".equalsIgnoreCase(req.getPromptMode().trim());
        var ticket = com.formacraft.server.patch.PatchPreviewService.issuePreview(
                player,
                patchOrigin,
                finalPatches,
                com.formacraft.server.state.PlayerProtectedZoneStorage.get(player),
                com.formacraft.server.state.PlayerOutlineStorage.get(player),
                restrict,
                req.getSelectionMin(),
                req.getSelectionMax()
        );
        if (ticket == null) {
            return false;
        }

        hbAlive.set(false);
        var patchSofts = com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings();
        if (!patchSofts.isEmpty()) {
            for (var warn : patchSofts) {
                if (warn == null) continue;
                FormacraftMod.LOGGER.warn("Patch soft warning [{}] ({}): {}",
                        warn.code(), warn.componentId(), warn.message());
            }
            String patchSoftSummary = formatSoftWarningsSummary(patchSofts);
            if (!patchSoftSummary.isEmpty()) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                        patchSoftSummary));
            }
        }
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(
                "Patch 预览已就绪：检查改动后点击「应用」（可 Undo/Redo）"));
        LlmPlanRoutingMetrics.recordSuccess((player == null ? null : player.getName().getString()), req, finalPatches.size(), finalPatches.size());
        return true;
    }

    /**
     * Prefer explicit patch.origin; otherwise nearest remembered building origin so
     * standing on a roof does not become the new building bottom-center (Phase 1 A2).
     */
    private static BlockPos resolvePatchOrigin(
            ServerPlayerEntity player,
            FormaRequest req,
            BlockPos requestOrigin,
            LlmPlan llmPlan
    ) {
        BlockPos reference = requestOrigin != null ? requestOrigin : player.getBlockPos();
        return checkedPatchOrigin(reference, patchCandidate(player, reference, llmPlan));
    }

    private static boolean anchorTooFar(BlockPos reference, BlockPos candidate) {
        double limit = FormaCraftServerNetworking.MAX_PATCH_ORIGIN_DISTANCE;
        double dx = (double) candidate.getX() - reference.getX();
        double dy = (double) candidate.getY() - reference.getY();
        double dz = (double) candidate.getZ() - reference.getZ();
        return dx*dx + dy*dy + dz*dz > limit*limit;
    }

    static BlockPos checkedPatchOrigin(BlockPos reference, BlockPos candidate) {
        double limit = FormaCraftServerNetworking.MAX_PATCH_ORIGIN_DISTANCE;
        if (anchorTooFar(reference,candidate)) {
            throw new IllegalArgumentException("修改锚点距离请求位置超过 " + (int) limit + " 格，请靠近目标后重试。");
        }
        return candidate;
    }

    private static BlockPos patchCandidate(ServerPlayerEntity player, BlockPos requestOrigin, LlmPlan llmPlan) {
        BlockPos fromPatch = com.formacraft.common.llm.bridge.BlockPatchBridge.toOrigin(llmPlan.patch());
        if (fromPatch != null && !fromPatch.equals(BlockPos.ORIGIN)) {
            return fromPatch;
        }
        if (llmPlan.anchor() != null) {
            return new BlockPos(llmPlan.anchor().x(), llmPlan.anchor().y(), llmPlan.anchor().z());
        }
        try {
            var memory = com.formacraft.server.build.BuildExecutionService.getInstance().getMemoryManager();
            if (memory != null && player.getEntityWorld() instanceof ServerWorld sw) {
                var nearest = memory.findNearest(
                        sw.getRegistryKey().getValue(),
                        requestOrigin != null ? requestOrigin : player.getBlockPos(),
                        96.0);
                if (nearest != null && nearest.getBounds() != null) {
                    BlockPos anchored = nearest.getBounds().getAnchor("origin");
                    if (anchored != null) return anchored;
                    BlockPos min = nearest.getBounds().getMinPos();
                    if (min != null) return min;
                }
            }
        } catch (Throwable t) {
            LOG.debug("resolvePatchOrigin memory lookup failed", t);
        }
        return requestOrigin != null ? requestOrigin : BlockPos.ORIGIN;
    }

    private static com.formacraft.common.llm.dto.CapabilityGap resolvePlanGap(LlmPlan plan) {
        if (plan.capabilityGap() != null) {
            return plan.capabilityGap();
        }
        String msg = plan.error();
        if (msg == null || msg.isBlank()) {
            msg = "Requested geometry is outside current MetaAssembly capabilities.";
        }
        return new com.formacraft.common.llm.dto.CapabilityGap(
                "E_CAPABILITY_GAP",
                msg,
                "plan",
                List.of("Check the supported geometry operators in ai-assembly-schema.json.")
        );
    }

    private static void flushSoftWarningsToPlayer(
            ServerPlayerEntity player,
            String context,
            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softs
    ) {
        if (softs == null || softs.isEmpty()) return;
        for (var warn : softs) {
            if (warn == null) continue;
            FormacraftMod.LOGGER.warn("{} soft warning [{}] ({}): {}",
                    context, warn.code(), warn.componentId(), warn.message());
        }
        String summary = formatSoftWarningsSummary(softs);
        if (!summary.isEmpty() && player != null) {
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(summary));
        }
    }

    private static void flushSoftWarningsToPlayer(ServerPlayerEntity player, String context) {
        flushSoftWarningsToPlayer(player, context, com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings());
    }

    private static void reportCapabilityGap(
            ServerPlayerEntity player,
            FormaRequest req,
            AtomicBoolean hbAlive,
            com.formacraft.common.llm.dto.CapabilityGap gap
    ) {
        reportCapabilityGap(player, req, hbAlive, gap,
                com.formacraft.server.assembly.AssemblyCompileDiagnostics.softWarnings());
    }

    private static void reportCapabilityGap(
            ServerPlayerEntity player,
            FormaRequest req,
            AtomicBoolean hbAlive,
            com.formacraft.common.llm.dto.CapabilityGap gap,
            List<com.formacraft.server.assembly.AssemblyCompileDiagnostics.SoftWarning> softs
    ) {
        hbAlive.set(false);
        // R7-01 / R8-03: Surface explicit/off-thread or current-thread warnings alongside capability gap errors.
        flushSoftWarningsToPlayer(player, "CapabilityGap", softs);
        LlmPlanRoutingMetrics.recordError((player == null ? null : player.getName().getString()), req, gap.code() != null ? gap.code() : "capability_gap");
        IntentFidelityMetrics.recordCompileAttempt(
                player, req, null, true, false, IntentFidelityMetrics.fromGap(gap));
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                CapabilityGapMessages.formatPlayerMessage(gap)
        ));
    }
}

