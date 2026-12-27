package com.formacraft.server.generation.component.adaptor;

import com.formacraft.FormacraftMod;
import com.formacraft.common.component.ComponentGenerationOutcome;
import com.formacraft.common.component.GenerationDiagnostic;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.generation.component.ComponentGeneratorRegistry;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.skeleton.ExecutableSkeletonPlan;
import com.formacraft.server.skeleton.SkeletonExecutors;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 构件层统一路由门面（Phase 2）。
 * <p>
 * 按优先级选择生成路径：
 * <ol>
 *   <li>组件内嵌骨架（{@code params.skeleton} / {@code skeleton:} feature）→ {@link SkeletonExecutors}</li>
 *   <li>MetaAssembly ASSEMBLY 构件（{@code component_type=ASSEMBLY} + {@code params.assembly}）</li>
 *   <li>已注册的 {@link ComponentGenerator}（{@link ComponentGeneratorRegistry}）</li>
 *   <li>玩家组件扩展（{@code group_request:} / {@code component_request:}）</li>
 *   <li>Structural typology（{@code typology:} / {@code params.typology_id}）→ {@link com.formacraft.common.typology.TypologyComponentRouter}</li>
 *   <li>整栋生成器回退（{@link StructureGeneratorAdaptor}）— 仅显式请求或未注册整栋类型</li>
 * </ol>
 * <p>
 * 安全策略：已注册组件生成器返回空结果时，<b>不会</b>自动回退到整栋生成器，
 * 避免完整建筑覆盖同 plan 内其他组件。回退需通过 {@code landmark:}、{@code structure_generator:}
 * 或 {@code params.landmark/template/assembly/blueprint} 显式启用。
 */
public final class UnifiedGeneratorRouter {

    private static final double ARCHETYPE_STRONG_THRESHOLD = 0.85;

    private static final Set<String> WHOLE_BUILDING_TYPES = Set.of(
            "HOUSE", "CASTLE", "COMPOUND", "LANDMARK", "BUILDING"
    );

    private UnifiedGeneratorRouter() {}

    static com.formacraft.common.generation.routing.GenerationAuthority planGenerationAuthority() {
        var cur = com.formacraft.server.generation.GenerationCompileContext.current();
        return cur == null ? null : cur.authority();
    }

    static Map<String, Object> planMeta() {
        var cur = com.formacraft.server.generation.GenerationCompileContext.current();
        return cur == null ? null : cur.planMeta();
    }

    public static List<BlockPatch> generate(SemanticComponent semantic, ServerWorld world) {
        RoutedGenerationResult result = generateResult(semantic, world, null);
        return result.commitAllowed() ? new ArrayList<>(result.patches()) : new ArrayList<>();
    }

    /**
     * Hint-only route decision. When validating against {@link com.formacraft.common.generation.routing.GenerationAuthority},
     * install a {@link com.formacraft.server.generation.GenerationCompileContext}
     * for this compile (as {@link com.formacraft.server.compiler.ComponentPlanCompiler} does).
     */
    public static ComponentRouteDecision previewRoute(SemanticComponent semantic, ServerWorld world) {
        return ComponentRouteResolver.resolve(semantic, world);
    }

    /** Package access for {@link ComponentRouteHints}. */
    static boolean shouldUseStructureFallbackForRouting(SemanticComponent semantic) {
        return shouldUseStructureFallback(semantic);
    }

    /** Structured route; authority is enforced before executor selection. */
    public static RoutedGenerationResult generateResult(SemanticComponent semantic, ServerWorld world) {
        return generateResult(semantic, world, null);
    }

    /**
     * Structured route with optional plan global anchor for PATH smart-emit (Phase 01.6).
     * Authority is enforced before any world-aware path shortcut.
     */
    public static RoutedGenerationResult generateResult(
            SemanticComponent semantic, ServerWorld world, BlockPos globalAnchor) {
        return com.formacraft.common.typology.TypologyPatchBridge.withPlanWorldAnchor(
                globalAnchor, () -> generateAnchored(semantic, world, globalAnchor));
    }

    private static RoutedGenerationResult generateAnchored(
            SemanticComponent semantic, ServerWorld world, BlockPos globalAnchor) {
        if (semantic == null || semantic.source() == null) {
            return RoutedGenerationResult.failure(
                    ComponentGenerationOutcome.Status.INVALID_INPUT, "null_semantic", "semantic_null");
        }

        Component c = semantic.source();
        String componentType = c.componentType();
        com.formacraft.common.generation.routing.GenerationAuthority authority =
                ComponentGenerationPipeline.resolveAuthority(c);

        ComponentRouteDecision hint = ComponentRouteResolver.resolve(semantic, world);
        var conflict = GenerationRouteContract.validate(authority, hint, semantic, world);
        if (conflict.isPresent()) {
            var diagnostic = conflict.get();
            return RoutedGenerationResult.failure(
                    ComponentGenerationOutcome.Status.GEOMETRY_INVALID,
                    diagnostic.code(),
                    diagnostic.message(),
                    authority,
                    hint == null ? null : hint.reason());
        }

        if (ComponentRouteHints.acceptsStair(c)) {
            try {
                List<BlockPatch> stair = com.formacraft.server.generation.component.impl.StraightStairComponentGenerator
                        .generate(semantic);
                String routeReason = authority + ":" + (hint == null ? "straight_stair" : hint.reason());
                com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordExecutorHit(
                        ComponentExecutorId.STAIR_COMPONENT.name(), routeReason, componentType);
                return RoutedGenerationResult.success(
                        stair == null ? List.of() : stair,
                        ComponentExecutorId.STAIR_COMPONENT,
                        null,
                        authority,
                        hint == null ? "straight_stair" : hint.reason());
            } catch (Exception e) {
                FormacraftMod.LOGGER.error("UnifiedGeneratorRouter: stair generator failed", e);
                return RoutedGenerationResult.failure(
                        ComponentGenerationOutcome.Status.GEOMETRY_INVALID,
                        "stair_exception",
                        e.getMessage(),
                        authority,
                        hint == null ? null : hint.reason());
            }
        }

        ComponentExecutorId required = GenerationRouteContract.requiredExecutor(authority);

        if (required == ComponentExecutorId.SKELETON) {
            List<BlockPatch> skeletonPatches = trySkeletonPath(semantic, world);
            if (skeletonPatches.isEmpty()) {
                return RoutedGenerationResult.failure(
                        ComponentGenerationOutcome.Status.GEOMETRY_INVALID,
                        "skeleton_empty",
                        "generation_authority=SKELETON produced no geometry",
                        authority,
                        hint.reason());
            }
            FormacraftMod.LOGGER.debug("UnifiedGeneratorRouter: skeleton path for {} ({})", componentType, hint.reason());
            String routeReason = authority + ":" + hint.reason();
            com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordExecutorHit(
                    ComponentExecutorId.SKELETON.name(), routeReason, componentType);
            return RoutedGenerationResult.success(
                    skeletonPatches, ComponentExecutorId.SKELETON, null, authority, hint.reason());
        }

        if (required == ComponentExecutorId.ASSEMBLY) {
            if (world == null) {
                return RoutedGenerationResult.failure(
                        ComponentGenerationOutcome.Status.INVALID_INPUT,
                        "assembly_requires_world",
                        "generation_authority=ASSEMBLY requires ServerWorld",
                        authority,
                        hint.reason());
            }
            List<BlockPatch> assemblyPatches = com.formacraft.server.generation.component.impl.AssemblyPatchGenerator
                    .tryGenerate(semantic, world);
            if (assemblyPatches.isEmpty()) {
                return RoutedGenerationResult.failure(
                        ComponentGenerationOutcome.Status.GEOMETRY_INVALID,
                        "assembly_empty",
                        "generation_authority=ASSEMBLY produced no geometry",
                        authority,
                        hint.reason());
            }
            FormacraftMod.LOGGER.debug("UnifiedGeneratorRouter: assembly path for {} ({})", componentType, hint.reason());
            com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordCompositionalHit(
                    "ASSEMBLY", "assembly_router");
            String routeReason = authority + ":" + hint.reason();
            com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordExecutorHit(
                    ComponentExecutorId.ASSEMBLY.name(), routeReason, componentType);
            return RoutedGenerationResult.success(
                    assemblyPatches, ComponentExecutorId.ASSEMBLY, null, authority, hint.reason());
        }

        ComponentPipelinePlan pipelinePlan = hint.pipelinePlan();
        if (authority == com.formacraft.common.generation.routing.GenerationAuthority.CAPTURED_LIBRARY) {
            if (!ComponentRouteHints.hasExplicitLibraryRequest(c)) {
                // Authority tagged library but no request — demote so native/typology still run.
                FormacraftMod.LOGGER.info(
                        "UnifiedGeneratorRouter: CAPTURED_LIBRARY without request — demote to COMPONENTS type={}",
                        componentType);
                authority = com.formacraft.common.generation.routing.GenerationAuthority.COMPONENTS;
                pipelinePlan = hint.pipelinePlan();
            } else {
                pipelinePlan = GenerationRouteContract.capturedLibraryPlan(c);
            }
        }

        // PATH smart-emit (Phase 01.6): COMPONENTS-only geometry assist inside the hub.
        // Never overrides CAPTURED_LIBRARY / explicit library / typology / assembly / skeleton.
        if (authority == com.formacraft.common.generation.routing.GenerationAuthority.COMPONENTS
                && required == ComponentExecutorId.COMPONENT_PIPELINE
                && !ComponentRouteHints.hasExplicitLibraryRequest(c)
                && globalAnchor != null
                && world != null
                && com.formacraft.server.compiler.LlmPlanPathSmartEmit.isPathLike(c)) {
            var slotAnchor = semantic.slot() == null ? null : semantic.slot().anchor();
            var smartPath = com.formacraft.server.compiler.LlmPlanPathSmartEmit.tryEmit(
                    semantic, world, globalAnchor, slotAnchor);
            if (smartPath.isPresent()) {
                String routeReason = authority + ":path_smart_emit";
                com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordExecutorHit(
                        ComponentExecutorId.COMPONENT_PIPELINE.name(), routeReason, componentType);
                FormacraftMod.LOGGER.debug(
                        "UnifiedGeneratorRouter: path smart-emit for {} ({})", componentType, hint.reason());
                return RoutedGenerationResult.success(
                        smartPath.get(),
                        ComponentExecutorId.COMPONENT_PIPELINE,
                        ComponentPipelineStepId.PATH_SMART_EMIT,
                        authority,
                        "path_smart_emit");
            }
            // A* empty → soft warning already recorded; fall through to registry polyline.
        }

        return ComponentGenerationPipeline.execute(
                pipelinePlan, semantic, world, c, componentType, authority);
    }

    record ComponentGeneratorAttempt(List<BlockPatch> patches, RoutedGenerationResult hardFail) {}

    static ComponentGeneratorAttempt tryComponentGeneratorResult(
            SemanticComponent semantic, String componentType) {
        ComponentGenerator generator = ComponentGeneratorRegistry.getGenerator(componentType);
        if (generator == null) {
            return new ComponentGeneratorAttempt(new ArrayList<>(), null);
        }
        try {
            List<BlockPatch> patches = generator.generate(semantic);
            if (patches != null && !patches.isEmpty()) {
                FormacraftMod.LOGGER.debug("UnifiedGeneratorRouter: component generator for {}", componentType);
                com.formacraft.common.network.metrics.TypologyRoutingMetrics.recordCompositionalHit(
                        componentType, "component_router");
                return new ComponentGeneratorAttempt(new ArrayList<>(patches), null);
            }
        } catch (com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
            var gap=fault.gap(semantic.source());
            return new ComponentGeneratorAttempt(List.of(),new RoutedGenerationResult(
                    ComponentGenerationOutcome.Status.GEOMETRY_INVALID,List.of(),
                    // Preserve the established route-envelope code; precise classification lives in the typed gap.
                    List.of(new GenerationDiagnostic("generator_exception",gap.message(),gap)),ComponentExecutorId.COMPONENT_PIPELINE,
                    ComponentPipelineStepId.COMPONENT_REGISTRY,null,"COMPONENT_REGISTRY"));
        } catch (Exception e) {
            if (isRequiredComponentType(componentType)
                    || (e.getMessage() != null && (e.getMessage().startsWith("E_PRIMITIVE_SHAPE_UNSUPPORTED:")
                        || e.getMessage().startsWith("E_PRIMITIVE_CSG_OP_UNSUPPORTED:")
                        || e.getMessage().startsWith("E_PRIMITIVE_CSG_INVALID:")
                        || e.getMessage().startsWith("E_PRIMITIVE_GEOMETRY_INVALID:")
                        || e.getMessage().startsWith("E_PRIMITIVE_EXTRUDE_MODE_UNSUPPORTED:")))) {
                FormacraftMod.LOGGER.error(
                        "UnifiedGeneratorRouter: required component generator failed for {}", componentType, e);
                return new ComponentGeneratorAttempt(List.of(), RoutedGenerationResult.failure(
                        ComponentGenerationOutcome.Status.GEOMETRY_INVALID,
                        "generator_exception",
                        e.getMessage() == null ? componentType : e.getMessage(),
                        null,
                        "COMPONENT_REGISTRY")
                        .withAttribution(ComponentExecutorId.COMPONENT_PIPELINE,
                                ComponentPipelineStepId.COMPONENT_REGISTRY));
            }
            FormacraftMod.LOGGER.warn("UnifiedGeneratorRouter: component generator failed for {}, skipping",
                    componentType, e);
        }
        return new ComponentGeneratorAttempt(new ArrayList<>(), null);
    }

    record ExpanderStage(
            List<BlockPatch> patches,
            RoutedGenerationResult hardFail,
            List<GenerationDiagnostic> diagnostics,
            boolean degraded,
            boolean libraryCommitted
    ) {
        ExpanderStage(List<BlockPatch> patches, RoutedGenerationResult hardFail,
                List<GenerationDiagnostic> diagnostics, boolean degraded) {
            this(patches, hardFail, diagnostics, degraded, false);
        }
    }

    static ExpanderStage applyExpandersResult(
            SemanticComponent semantic,
            ServerWorld world,
            List<BlockPatch> base,
            boolean hasGroupRequest,
            boolean hasComponentRequest
    ) {
        Component src = semantic.source();
        String type = src.componentType();
        Map<String, Object> params = src.params();
        boolean hostAttachment = params != null && Boolean.TRUE.equals(params.get("resolved_host_attachment"));
        boolean envelopeProtected = preservesBuildingEnvelope(type) || hostAttachment;
        boolean allowEnvelopeAttach = params != null && Boolean.TRUE.equals(params.get("allow_envelope_attach"));

        // Silent skip only when there is no explicit library/group request.
        if (!base.isEmpty() && envelopeProtected && !hasComponentRequest && !hasGroupRequest) {
            return new ExpanderStage(base, null, List.of(), false);
        }
        // Explicit library request must not be silently dropped under envelope protection.
        // Exception: allow_envelope_attach or upstream resolved_host_attachment (run expander).
        // Host shell types (MASS/FOUNDATION): style annotations must not block the registry
        // generator — soft-skip the expander so the shell still compiles.
        if ((hasComponentRequest || hasGroupRequest) && preservesBuildingEnvelope(type)
                && !allowEnvelopeAttach && !hostAttachment) {
            if (isHostShellEnvelopeType(type)) {
                FormacraftMod.LOGGER.warn(
                        "UnifiedGeneratorRouter: ignoring library request on host shell type={}", type);
                return new ExpanderStage(base, null, List.of(), false);
            }
            FormacraftMod.LOGGER.error(
                    "UnifiedGeneratorRouter: library request conflicts with envelope protection type={}", type);
            return new ExpanderStage(List.of(), RoutedGenerationResult.failure(
                    ComponentGenerationOutcome.Status.INVALID_INPUT,
                    "component_request_envelope_conflict",
                    type == null ? "envelope_conflict" : type),
                    List.of(), false);
        }

        if (hasGroupRequest) {
            try {
                var outcome = world == null ? null : com.formacraft.common.component.group.PlayerComponentGroupExpander
                        .tryExpandResult(semantic, world.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT),
                                world.getSeed());
                if (outcome != null) {
                    if (outcome.commitAllowed()) {
                        if (base.isEmpty()) {
                            return new ExpanderStage(outcome.patches(), null, outcome.diagnostics(),
                                    outcome.degraded(), true);
                        }
                        List<BlockPatch> merged = new ArrayList<>(base.size() + outcome.patches().size());
                        merged.addAll(base);
                        merged.addAll(outcome.patches());
                        return new ExpanderStage(merged, null, outcome.diagnostics(),
                                outcome.degraded(), true);
                    }
                    if (outcome.status() == ComponentGenerationOutcome.Status.NO_CANDIDATE
                            || outcome.isHardFail()) {
                        FormacraftMod.LOGGER.info(
                                "UnifiedGeneratorRouter: group library optional skip status={}",
                                outcome.status());
                        return new ExpanderStage(base, null, outcome.diagnostics(), false);
                    }
                    return new ExpanderStage(base, null, outcome.diagnostics(), false);
                }
            } catch (Throwable t) {
                FormacraftMod.LOGGER.warn(
                        "UnifiedGeneratorRouter: PlayerComponentGroupExpander failed, soft-skipping", t);
                return new ExpanderStage(base, null, List.of(
                        new GenerationDiagnostic("group_expander_exception",
                                t.getMessage() == null ? "group_expander_exception" : t.getMessage())),
                        false);
            }
        }

        if (hasComponentRequest) {
            try {
                var outcome = world == null ? null : com.formacraft.common.component.PlayerComponentExpander
                        .tryExpandResult(semantic, world.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT),
                                world.getSeed());
                if (outcome != null) {
                    if (outcome.commitAllowed()) {
                        return new ExpanderStage(outcome.patches(), null, outcome.diagnostics(),
                                outcome.degraded(), true);
                    }
                    if (outcome.status() == ComponentGenerationOutcome.Status.NO_CANDIDATE
                            || outcome.isHardFail()) {
                        // Component library is optional: miss/invalid assets must not abort native generation.
                        FormacraftMod.LOGGER.info(
                                "UnifiedGeneratorRouter: library optional skip status={} — using native/typology fallback",
                                outcome.status());
                        return new ExpanderStage(base, null, outcome.diagnostics(), false);
                    }
                    FormacraftMod.LOGGER.warn(
                            "UnifiedGeneratorRouter: component_request non-commit status={} — soft skip",
                            outcome.status());
                    return new ExpanderStage(base, null, outcome.diagnostics(), false);
                }
            } catch (Throwable t) {
                FormacraftMod.LOGGER.warn(
                        "UnifiedGeneratorRouter: PlayerComponentExpander failed, soft-skipping library", t);
                return new ExpanderStage(base, null, List.of(
                        new GenerationDiagnostic("library_expander_exception",
                                t.getMessage() == null ? "library_expander_exception" : t.getMessage())),
                        false);
            }
        }

        return new ExpanderStage(base, null, List.of(), false);
    }

    /** Explicit design opt-outs and param disable flags that allow SUCCESS(empty) for required types. */
    public static boolean isExplicitlyDisabled(Component c) {
        return com.formacraft.common.style.ExplicitDesignPolicy.isExplicitlyDisabled(c);
    }

    public static boolean isRequiredComponentType(String type) {
        if (type == null) return false;
        String n = type.trim().toUpperCase(Locale.ROOT);
        if (n.startsWith("DECOR")) return false;
        // FACADE_WINDOWS / WINDOW empty must not abort whole compounds (道观立面常降级为空).
        return switch (n) {
            case "MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_WING", "SIDE_WING",
                 "ROOF", "ROOF_STRUCTURE", "FOUNDATION", "ENTRANCE",
                 "CHIMNEY", "DOOR", "COLUMN", "STAIR", "STAIRS", "STRUCTURE", "TOWER" -> true;
            default -> false;
        };
    }

    static RoutedGenerationResult withDiagnostics(
            RoutedGenerationResult base, List<GenerationDiagnostic> extra) {
        if (extra == null || extra.isEmpty()) return base;
        List<GenerationDiagnostic> merged = new ArrayList<>(base.diagnostics());
        merged.addAll(extra);
        return new RoutedGenerationResult(
                base.status(),
                base.patches(),
                merged,
                base.executor(),
                base.pipelineStep(),
                base.authority(),
                base.routeReason());
    }

    static boolean preservesBuildingEnvelope(String type) {
        if (type == null) return false;
        return switch (type.toUpperCase(java.util.Locale.ROOT)) {
            case "MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_WING", "SIDE_WING",
                 "ROOF", "ROOF_STRUCTURE", "FOUNDATION", "FACADE_WINDOWS", "ENTRANCE", "CHIMNEY" -> true;
            default -> false;
        };
    }

    /** Mass/foundation shells own their geometry; library style tags are annotations only. */
    static boolean isHostShellEnvelopeType(String type) {
        if (type == null) return false;
        return switch (type.toUpperCase(java.util.Locale.ROOT)) {
            case "MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_WING", "SIDE_WING", "FOUNDATION" -> true;
            default -> false;
        };
    }

    private static List<BlockPatch> trySkeletonPath(SemanticComponent semantic, ServerWorld world) {
        if (world == null || !SkeletonExecutors.isRegistered()) {
            return List.of();
        }

        ExecutableSkeletonPlan plan = parseSkeletonFromComponent(semantic.source());
        if (plan == null) {
            return List.of();
        }

        SlotAnchor anchor = resolveSlotAnchor(semantic);
        if (anchor == null) {
            return List.of();
        }

        String paletteId = semantic.styleProfile();
        if (paletteId == null || paletteId.isBlank()) {
            paletteId = "DEFAULT";
        }

        try {
            return SkeletonExecutors.get().build(world, anchor.worldPos, plan, paletteId);
        } catch (Exception e) {
            FormacraftMod.LOGGER.warn("UnifiedGeneratorRouter: skeleton build failed for {}", semantic.componentType(), e);
            return List.of();
        }
    }

    private static ExecutableSkeletonPlan parseSkeletonFromComponent(Component c) {
        if (c == null) {
            return null;
        }

        Map<String, Object> params = c.params();
        if (params != null) {
            Object sk = params.get("skeleton");
            if (sk instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                ExecutableSkeletonPlan plan = ExecutableSkeletonPlan.fromMap((Map<String, Object>) map);
                if (plan != null) {
                    return plan;
                }
            }
        }

        String json = extractFeaturePayload(c, "skeleton:");
        if (json != null && !json.isBlank()) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = JsonUtil.fromJson(json, Map.class);
                return ExecutableSkeletonPlan.fromMap(map);
            } catch (Exception e) {
                FormacraftMod.LOGGER.warn("UnifiedGeneratorRouter: invalid skeleton feature json: {}", json, e);
            }
        }
        return null;
    }

    private static boolean shouldUseStructureFallback(SemanticComponent semantic) {
        Component c = semantic.source();
        if (c == null) {
            return false;
        }

        // ASSEMBLY 走专用 MetaAssembly 路径，禁止整栋 StructureGenerator 回退
        if ("ASSEMBLY".equals(normalizeType(c.componentType()))) {
            return false;
        }

        if (hasFeaturePrefix(c, "structure_generator:")
                || hasFeaturePrefix(c, "landmark:")
                || hasFeaturePrefix(c, "module:")
                || hasFeaturePrefix(c, "typology:")) {
            return true;
        }

        if (com.formacraft.common.typology.TypologyComponentRouter.hasTypologyHint(c)) {
            return true;
        }

        // Phase 7：MODULE 须携带显式 landmark/module 引用，避免空 MODULE 误触整栋回退
        if ("MODULE".equals(normalizeType(c.componentType()))) {
            return hasLandmarkReference(c);
        }

        if ("STRUCTURE".equals(normalizeType(c.componentType()))) {
            return com.formacraft.common.typology.TypologyComponentRouter.hasTypologyHint(c);
        }

        Map<String, Object> params = c.params();
        if (params != null) {
            if (params.containsKey("landmark")) return true;
            if (params.containsKey("module_id")) return true;
            if (params.containsKey("template")) return true;
            if (params.containsKey("blueprint")) return true;
            if (params.containsKey("assembly")) return true;
            if (Boolean.TRUE.equals(params.get("useStructureGenerator"))) return true;
        }

        var compileCtx = com.formacraft.server.generation.GenerationCompileContext.current();
        if (compileCtx != null && compileCtx.blocksArchetypeFallbackFor(c)
                && !isExplicitStructureRoutingComponent(c)) {
            return false;
        }

        if (semantic.genome() != null && semantic.genome().archetype != null
                && semantic.genome().archetype.confidence >= ARCHETYPE_STRONG_THRESHOLD) {
            return true;
        }

        String type = normalizeType(c.componentType());
        return !ComponentGeneratorRegistry.hasGenerator(type) && WHOLE_BUILDING_TYPES.contains(type);
    }

    private static boolean isExplicitStructureRoutingComponent(Component c) {
        if (c == null) {
            return false;
        }
        if (hasFeaturePrefix(c, "structure_generator:")
                || hasFeaturePrefix(c, "landmark:")
                || hasFeaturePrefix(c, "module:")
                || hasFeaturePrefix(c, "typology:")) {
            return true;
        }
        if (com.formacraft.common.typology.TypologyComponentRouter.hasTypologyHint(c)) {
            return true;
        }
        String type = normalizeType(c.componentType());
        if ("MODULE".equals(type)) {
            return hasLandmarkReference(c);
        }
        if ("STRUCTURE".equals(type)) {
            return com.formacraft.common.typology.TypologyComponentRouter.hasTypologyHint(c);
        }
        Map<String, Object> params = c.params();
        return params != null && (
                params.containsKey("landmark")
                        || params.containsKey("module_id")
                        || params.containsKey("template")
                        || params.containsKey("blueprint")
                        || params.containsKey("assembly")
                        || Boolean.TRUE.equals(params.get("useStructureGenerator"))
        );
    }

    private static SlotAnchor resolveSlotAnchor(SemanticComponent semantic) {
        if (semantic.slot() == null || semantic.slot().anchor() == null) {
            return null;
        }
        var a = semantic.slot().anchor();
        return new SlotAnchor(new BlockPos(a.x(), a.y(), a.z()));
    }

    private static String extractFeaturePayload(Component component, String prefix) {
        if (component == null || prefix == null) {
            return null;
        }
        List<String> features = component.features();
        if (features == null || features.isEmpty()) {
            return null;
        }
        String p = prefix.toLowerCase(Locale.ROOT);
        for (String feature : features) {
            if (feature == null) continue;
            String lower = feature.toLowerCase(Locale.ROOT);
            if (lower.startsWith(p)) {
                return feature.substring(prefix.length()).trim();
            }
        }
        return null;
    }

    private static boolean hasLandmarkReference(Component c) {
        if (hasFeaturePrefix(c, "landmark:") || hasFeaturePrefix(c, "module:")) {
            return true;
        }
        Map<String, Object> params = c.params();
        return params != null && (params.containsKey("landmark") || params.containsKey("module_id"));
    }

    static boolean hasFeaturePrefix(Component component, String prefix) {
        if (component == null || prefix == null) return false;
        List<String> features = component.features();
        if (features == null || features.isEmpty()) return false;
        String p = prefix.toLowerCase(Locale.ROOT);
        for (String feature : features) {
            if (feature == null) continue;
            if (feature.toLowerCase(Locale.ROOT).startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeType(String componentType) {
        if (componentType == null) return "";
        return componentType.trim().toUpperCase(Locale.ROOT);
    }

    private record SlotAnchor(BlockPos worldPos) {}
}
