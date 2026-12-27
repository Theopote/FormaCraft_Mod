package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.compiler.postprocess.PostProcessContext;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.palette.dynamic.GravityBlockPolicy;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCirculationConstraints;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.generation.GenerationHub;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Component emission pass: ordered generation, occupancy commit, bridge walkability,
 * and roof overhang trim.
 * <p>
 * Extracted from {@link ComponentPlanCompiler} (PR4). Plan orchestration / postprocess
 * remain on the compiler.
 */
final class ComponentEmitPass {
    private ComponentEmitPass() {}

    static void emitProtectedClearRemoves(
            LlmPlan plan, List<BlockPatch> result, PatchOccupancyIndex occupancy
    ) {
        if (result == null) return;
        Set<Long> clear = new LinkedHashSet<>(
                com.formacraft.common.generation.component.util.ProtectedVoidIndex.authorizedClearCells());
        String clearWriter = com.formacraft.common.generation.component.util.ProtectedVoidIndex.CLEAR_WRITER_ID;
        for (long key : clear) {
            int x = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3X(key);
            int y = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3Y(key);
            int z = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3Z(key);
            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                    .inPackRange3(x, y, z)) {
                continue;
            }
            BlockPatch remove = new BlockPatch(BlockPatch.REMOVE, x, y, z, "minecraft:air");
            result.add(remove);
            if (occupancy != null) {
                occupancy.recordClearRemove(new BlockPos(x, y, z));
            }
            if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
                com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                        x, y, z, clearWriter, null,
                        com.formacraft.common.generation.component.util.ProtectedVoidIndex.SemanticRole.GENERIC,
                        com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.REMOVE);
            }
        }
    }

    /** Compatibility for tests that do not collect roof-opening provenance. */
    static PatchOccupancyIndex compileComponents(
            LlmPlan plan,
            ServerWorld world,
            BlockPos globalAnchor,
            boolean allowAssemblyFacade,
            List<Component> components,
            Set<String> assemblyFacadeSlots,
            Map<String, Slot> slotMap,
            List<BlockPatch> result,
            List<PostProcessContext.BuildingVolume> buildingVolumes,
            List<AssemblyCirculationConstraints.Flight> circulation,
            Set<BlockPos> generatedSurfaces,
            List<FlatRoofCoverageValidator.Roof> flatRoofs,
            Set<BlockPos> protectedMaterials,
            Set<BlockPos> decorationRestrictions,
            Map<BlockPos, OpeningMaterialAudit.Expectation> openingExpectations
    ) {
        return compileComponents(plan, world, globalAnchor, allowAssemblyFacade, components, assemblyFacadeSlots,
                slotMap, result, buildingVolumes, circulation, generatedSurfaces, flatRoofs, protectedMaterials,
                decorationRestrictions, openingExpectations, new HashSet<>(), null);
    }

    static PatchOccupancyIndex compileComponents(
            LlmPlan plan,
            ServerWorld world,
            BlockPos globalAnchor,
            boolean allowAssemblyFacade,
            List<Component> components,
            Set<String> assemblyFacadeSlots,
            Map<String, Slot> slotMap,
            List<BlockPatch> result,
            List<PostProcessContext.BuildingVolume> buildingVolumes,
            List<AssemblyCirculationConstraints.Flight> circulation,
            Set<BlockPos> generatedSurfaces,
            List<FlatRoofCoverageValidator.Roof> flatRoofs,
            Set<BlockPos> protectedMaterials,
            Set<BlockPos> decorationRestrictions,
            Map<BlockPos, OpeningMaterialAudit.Expectation> openingExpectations,
            Set<BlockPos> authorizedRoofOpenings,
            Map<String, Set<BlockPos>> authorizedRoofOpeningsByOwner
    ) {
        return compileComponents(plan, world, globalAnchor, allowAssemblyFacade, components, assemblyFacadeSlots,
                slotMap, result, buildingVolumes, circulation, generatedSurfaces, flatRoofs,
                protectedMaterials, decorationRestrictions, openingExpectations, authorizedRoofOpenings,
                authorizedRoofOpeningsByOwner, null);
    }

    static PatchOccupancyIndex compileComponents(
            LlmPlan plan,
            ServerWorld world,
            BlockPos globalAnchor,
            boolean allowAssemblyFacade,
            List<Component> components,
            Set<String> assemblyFacadeSlots,
            Map<String, Slot> slotMap,
            List<BlockPatch> result,
            List<PostProcessContext.BuildingVolume> buildingVolumes,
            List<AssemblyCirculationConstraints.Flight> circulation,
            Set<BlockPos> generatedSurfaces,
            List<FlatRoofCoverageValidator.Roof> flatRoofs,
            Set<BlockPos> protectedMaterials,
            Set<BlockPos> decorationRestrictions,
            Map<BlockPos, OpeningMaterialAudit.Expectation> openingExpectations,
            Set<BlockPos> authorizedRoofOpenings,
            Map<String, Set<BlockPos>> authorizedRoofOpeningsByOwner,
            Map<String, Set<Long>> expectedRoofColumnsByOwner
    ) {
        try (var roofTops = RoofFoundationEmitSupport.openHostTops()) {
        // Shells and floor slabs must be emitted before stair clearance carves.
        // RoofSurfaceRegistry is opened by ComponentPlanCompiler around emit+audit.
        var ordered = new ArrayList<>(components);
        ordered.sort(java.util.Comparator.comparingInt(ComponentPlanCompiler::compilationPriority));
        var surfaceLedger = new SurfaceOwnershipLedger();
        var patchOccupancy = new PatchOccupancyIndex();
        var dormerSupport = new RoofHostedDormerSupport();
        // Phase 02.4.2.2-C: junction-intent gable groups defer occupancy/result commit.
        // Phase 02.4.2.3-D.1 Task2: also defer wall_abutment / stepped_attachment roofs so
        // high-wall occupancy exists before roof-side trim + formal commit.
        Set<String> deferredRoofIds = new LinkedHashSet<>(
                com.formacraft.common.generation.component.util.RoofCompositionPlanner
                        .deferredRoofIds(components));
        deferredRoofIds.addAll(wallAbutmentDeferredRoofIds(components));
        Map<String, com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate>
                deferredCandidates = new LinkedHashMap<>();
        // Known roofs start without support; disabled/empty emission must not silently pass.
        for (Component candidate : ordered) if (candidate != null) dormerSupport.record(candidate, List.of());
        for (Component authored : ordered) {
            if (authored == null) continue;
            String normalizedType = ComponentPlanTypes.normalizeType(authored.componentType());
            if (ComponentPlanTypes.isRoofType(normalizedType) && com.formacraft.common.style.ExplicitDesignPolicy.roofDisabled(authored)) continue;

            Slot slot = slotMap.get(authored.slotId());
            if (slot == null) {
                slot = ComponentPlanCompiler.defaultSlot(plan);
                FormacraftMod.LOGGER.debug("ComponentPlanCompiler: component {} has no slot, using default slot", authored.componentType());
            }
            var dormerGap = dormerSupport.supportGap(authored, slot.anchor());
            if (dormerGap.isPresent()) {
                AssemblyCompileDiagnostics.set(dormerGap.get());
                return patchOccupancy;
            }
            Component baseComponent = dormerSupport.extendToRoof(authored, slot.anchor());
            String slotKey = ComponentPlanTypes.slotKey(baseComponent);

            // Prefer host-local style_profile (e.g. preserved stadium) over plan-level residential rewrite.
            String styleProfile = resolveComponentStyleProfile(plan, baseComponent);
            com.formacraft.common.llm.dto.StyleAttributes styleAttributes = plan.styleAttributes();
            com.formacraft.common.genome.BuildingGenome genome = plan.genome();
            SemanticComponent baseSemantic = new SemanticComponent(
                    baseComponent.componentType(),
                    slot,
                    baseComponent,
                    styleProfile,
                    styleAttributes,
                    genome
            );

            // Phase 02.4.2.1 Task A: bind roof region + contract before RoofGenerator.
            Set<Long> roofOmitPack2 = Set.of();
            Set<Long> roofExpectedPack2 = null;
            Set<Long> roofHostSupportPack2 = null;
            int roofSupportY = Integer.MIN_VALUE;
            var roofProtection = com.formacraft.common.generation.component.util.RoofHostBinding.Protection.empty();
            com.formacraft.common.generation.component.util.RoofExposedSurface.Region roofRegion = null;
            SemanticComponent emitSemantic = baseSemantic;
            Component component = baseComponent;
            if (ComponentPlanTypes.isRoofType(normalizedType)) {
                recordRoofJunctionIntent(
                        ComponentPlanTypes.paramIdentity(authored), authored.params());
                RoofFoundationEmitSupport.BindResult bind;
                try {
                    bind = RoofFoundationEmitSupport.bindBeforeGenerate(baseSemantic, components, slotMap);
                } catch (com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
                    AssemblyCompileDiagnostics.set(fault.gap(baseComponent));return patchOccupancy;
                } catch (IllegalArgumentException ex) {
                    if (ex.getMessage() == null || !ex.getMessage().startsWith("E_ROOF_PROTECTION_COORDINATE")) throw ex;
                    AssemblyCompileDiagnostics.set(new CapabilityGap("E_ROOF_PROTECTION_COORDINATE",ex.getMessage(),
                            "components[].params.protected_spaces",List.of("Keep transformed protection within supported coordinates")));
                    return patchOccupancy;
                }
                if (bind.hasGap()) {
                    AssemblyCompileDiagnostics.set(bind.gap());
                    return patchOccupancy;
                }
                if (bind.bound()) {
                    roofProtection = bind.protection;
                    roofRegion = bind.region();
                    emitSemantic = bind.semantic();
                    component = emitSemantic.source();
                    roofOmitPack2 = bind.omitPack2();
                    roofExpectedPack2 = bind.localExpectedMask();
                    roofHostSupportPack2 = bind.hostSupportPack2();
                    roofSupportY = bind.supportY();
                    recordRoofJunctionIntent(
                            ComponentPlanTypes.paramIdentity(component), component.params());
                }
            }
            // Effectively final for lambdas in this iteration.
            final Component c = component;
            final SemanticComponent semantic = emitSemantic;

            List<BlockPatch> patches;
            var componentFlights = new ArrayList<AssemblyCirculationConstraints.Flight>();
            try (var capture = AssemblyCirculationConstraints.captureTo(componentFlights::addAll);
                 var materials = com.formacraft.common.palette.component.PaletteSelectionScope.open(plan, component)) {
                var roofAttachment = FlatRoofCoverageValidator.attachmentMismatch(semantic, components, slotMap, ComponentPlanCompiler.defaultSlot(plan));
                if (roofAttachment.isPresent()) {
                    var attachment = roofAttachment.get();
                    AssemblyCompileDiagnostics.set(new CapabilityGap("E_FLAT_ROOF_ATTACHMENT",
                            "平屋顶接合高度不匹配：host=" + attachment.host() + ", expected plan y=" + attachment.expectedY()
                                    + ", actual plan y=" + attachment.actualY(), "components[]",
                            List.of("Align the flat roof to the resolved host part's top plane, including slot offset once.")));
                    return patchOccupancy;
                }
                Vec3i roofSlotAnchor = slot.anchor();
                FlatRoofCoverageValidator.resolve(semantic, roofSlotAnchor == null ? BlockPos.ORIGIN
                        : new BlockPos(roofSlotAnchor.x(), roofSlotAnchor.y(), roofSlotAnchor.z())).ifPresent(flatRoofs::add);
                var surfaceCells = new ArrayList<GeneratedSurfaceCapture.Cell>();
                try (var surfaceCapture = GeneratedSurfaceCapture.captureTo(surfaceCells::add)) {
                    // PATH smart-emit is owned by GenerationHub / UnifiedGeneratorRouter (Phase 01.6).
                    // GEOMETRY: bound footprint capability before the router's exception
                    // adapter, so parameter identity/context survives into preview/replan.
                    if(ComponentPlanTypes.isRoofType(c.componentType())) {
                        try {
                            var contract=com.formacraft.common.generation.component.util.RoofGeometryContract.effectiveParameters(c.params(),c.features());
                            var kind=com.formacraft.common.generation.component.util.RoofTypeCatalog.extractExplicitType(c,contract)
                                    .flatMap(com.formacraft.common.generation.component.util.RoofTypeCatalog::parseExplicit).orElse(null);
                            if(kind!=null&&c.dimensions()!=null) {
                                var roofFp = com.formacraft.common.generation.component.util.ComponentFootprintMask.from(semantic,contract,c.dimensions().width(),c.dimensions().depth());
                                if (Boolean.TRUE.equals(contract.get("circular_host_rectangular_eave"))
                                        && com.formacraft.common.generation.component.util.RoofCornerLift.parse(contract).isActive()
                                        && !roofFp.isFullyRectangular()) {
                                    roofFp = com.formacraft.common.generation.component.util.ComponentFootprintMask.from(
                                            null, java.util.Map.of("shape", "rectangle"), c.dimensions().width(), c.dimensions().depth());
                                }
                                com.formacraft.common.generation.component.util.RoofGeometryContract.validateSurfaceParameters(kind,contract,roofFp);
                            }
                        }catch(com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
                            AssemblyCompileDiagnostics.set(fault.gap(baseComponent));return patchOccupancy;
                        }
                    }
                    var routed = GenerationHub.generateComponentResult(semantic, world, globalAnchor);
                    if(routed!=null&&!routed.commitAllowed()) {
                        var structured=routed.diagnostics().stream().map(com.formacraft.common.component.GenerationDiagnostic::capabilityGap)
                                .filter(java.util.Objects::nonNull).findFirst();
                        if(structured.isPresent()){AssemblyCompileDiagnostics.set(structured.get());return patchOccupancy;}
                    }
                    if (routed != null && !routed.commitAllowed() && routed.isHardFail()
                            && !isSoftGenerationFailure(c)) {
                        String detail = routed.diagnostics().isEmpty()
                                ? routed.status().name()
                                : routed.diagnostics().getFirst().code() + ": " + routed.diagnostics().getFirst().message();
                        String diagCode = routed.diagnostics().isEmpty()
                                ? ""
                                : routed.diagnostics().getFirst().code();
                        boolean envelopeConflict = "component_request_envelope_conflict".equals(diagCode);
                        boolean authorityConflict = "generation_authority_conflict".equals(diagCode)
                                || "skeleton_empty".equals(diagCode)
                                || "assembly_empty".equals(diagCode);
                        boolean capturedLibraryMiss = "captured_library_miss".equals(diagCode);
                        boolean typologyFailure = routed.pipelineStep()
                                        == com.formacraft.server.generation.component.adaptor.ComponentPipelineStepId.TYPOLOGY
                                || routed.pipelineStep()
                                        == com.formacraft.server.generation.component.adaptor.ComponentPipelineStepId.STRUCTURE_ADAPTOR
                                || (diagCode != null && (diagCode.startsWith("E_PAGODA")
                                        || diagCode.startsWith("E_STUPA")
                                        || diagCode.contains("MORPHOLOGY")
                                        || "TYPOLOGY_FAILED".equals(diagCode)));
                        boolean nativeFailure = "required_component_empty".equals(diagCode)
                                || "generator_exception".equals(diagCode)
                                || routed.pipelineStep()
                                        == com.formacraft.server.generation.component.adaptor.ComponentPipelineStepId.COMPONENT_REGISTRY;
                        boolean roofTypeUnsupported = "generator_exception".equals(diagCode)
                                && detail != null && detail.contains("roof_type_unsupported");
                        boolean explicitLibraryAuthority = routed.authority()
                                == com.formacraft.common.generation.routing.GenerationAuthority.CAPTURED_LIBRARY;
                        String extractedConstraint = geometryConstraintCode(routed.diagnostics().isEmpty()
                                ? detail : routed.diagnostics().getFirst().message());
                        String gapCode;
                        if (envelopeConflict) {
                            gapCode = "E_COMPONENT_REQUEST_CONFLICT";
                        } else if (authorityConflict) {
                            gapCode = "E_GENERATION_AUTHORITY_CONFLICT";
                        } else if (roofTypeUnsupported) {
                            gapCode = "E_ROOF_TYPE_UNSUPPORTED";
                        } else if (typologyFailure) {
                            gapCode = (diagCode != null && diagCode.startsWith("E_")) ? diagCode : "E_TYPOLOGY_FAILED";
                        } else if (nativeFailure) {
                            gapCode = extractedConstraint != null && !"E_COMPONENT_GENERATION_FAILED".equals(extractedConstraint)
                                    ? extractedConstraint
                                    : "E_COMPONENT_GENERATION_FAILED";
                        } else if (explicitLibraryAuthority || capturedLibraryMiss) {
                            gapCode = "E_COMPONENT_LIBRARY_FAILED";
                        } else {
                            gapCode = extractedConstraint != null
                                    ? extractedConstraint
                                    : "E_COMPONENT_GENERATION_FAILED";
                        }
                        String gapMessage = envelopeConflict
                                ? "显式 component_request 与包络保护冲突：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " detail=" + detail
                                : authorityConflict
                                ? "生成权威冲突：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " detail=" + detail
                                : typologyFailure
                                ? "结构类型学生成失败：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " detail=" + detail
                                : capturedLibraryMiss
                                ? "捕获构件未产生几何：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " detail=" + detail
                                : (nativeFailure || !"E_COMPONENT_LIBRARY_FAILED".equals(gapCode)
                                        ? "原生建筑组件生成失败：type="
                                        : "捕获/库构件硬失败：type=") + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " status=" + routed.status()
                                    + " detail=" + detail;
                        var failureDetails = new LinkedHashMap<String, Object>();
                        failureDetails.put("component_type", c.componentType());
                        String componentId = ComponentPlanTypes.getParamString(c.params(), "component_id");
                        if (componentId != null) failureDetails.put("component_id", componentId);
                        String declaredHost = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
                        if (declaredHost != null) failureDetails.put("host_id", declaredHost);
                        if (diagCode != null && !diagCode.isBlank()) failureDetails.put("generator_code", diagCode);
                        if (routed.pipelineStep() != null) failureDetails.put("executor_step", routed.pipelineStep().name());
                        // Keep generator-authored specific gaps (e.g. E_FOUNDATION_HEIGHT_LIMIT)
                        // instead of overwriting with a generic empty-component failure.
                        CapabilityGap priorGap = AssemblyCompileDiagnostics.get();
                        if (priorGap == null
                                || priorGap.code() == null
                                || priorGap.code().isBlank()
                                || "E_COMPONENT_GENERATION_FAILED".equals(priorGap.code())) {
                            AssemblyCompileDiagnostics.set(new CapabilityGap(
                                    gapCode,
                                    gapMessage,
                                    "components[]",
                                    envelopeConflict
                                            ? List.of("移除 component_request 或设置 allow_envelope_attach=true",
                                                    "禁止静默跳过显式库请求")
                                            : authorityConflict
                                            ? List.of("Align generation_authority with component hints and payload",
                                                    "Do not silently fall back to another executor")
                                            : typologyFailure
                                            ? List.of("检查 typology 参数（层数/收分/檐道）", "构件库不是必需依赖")
                                            : nativeFailure || !"E_COMPONENT_LIBRARY_FAILED".equals(gapCode)
                                            ? ("STRUCTURE".equals(normalizedType) && "required_component_empty".equals(diagCode)
                                                ? List.of("为该 STRUCTURE 提供支持的结构参数，或用明确的 PRIMITIVE / ASSEMBLY 几何表达该构件。")
                                                : List.of("检查失败构件的几何参数、材质与宿主约束。"))
                                            : List.of("修复构件 ID、适配规则或清洞约束", "无匹配库构件时应回退原生生成"),
                                    failureDetails));
                        }
                        return patchOccupancy;
                    }
                    if (routed != null && routed.degraded()) {
                        for (var d : routed.diagnostics()) {
                            AssemblyCompileDiagnostics.addSoftWarning(
                                    d.code().isBlank() ? "COMPONENT_PARTIAL_SUCCESS" : d.code(),
                                    d.message().isBlank()
                                            ? "构件部分成功：安装件降级，仅保留宿主几何"
                                            : d.message(),
                                    c.componentType(),
                                    ComponentPlanTypes.paramIdentity(c)
                            );
                        }
                    }
                    patches = routed != null && routed.commitAllowed() ? routed.patches() : List.of();
                    }
                var missingSurfaces = GeneratedSurfaceCapture.missing(surfaceCells, patches);
                if (!missingSurfaces.isEmpty()) {
                    var first = missingSurfaces.getFirst();
                    String componentId = ComponentPlanTypes.paramIdentity(c);
                    String hostId = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
                    String slotId = c.slotId();
                    String surfaceMsg = "生成器未提供声明的建筑表面：" + normalizedType + " " + first.role()
                            + " component_id=" + componentId
                            + " host_id=" + hostId
                            + " slot_id=" + slotId
                            + " local=" + first.position().toShortString()
                            + " missing=" + missingSurfaces.size()
                            + " missing_units=" + missingSurfaces.stream()
                            .limit(8)
                            .map(s -> s.role() + "@" + s.position().toShortString())
                            .toList();
                    // Opening / decor incompleteness must not abort the whole compound
                    // (e.g. FACADE_WINDOWS declaring WINDOW cells that the emitter skipped).
                    // Player-required opening presence still hard-fail — material-only
                    // USER_EXPLICIT glass must not promote the whole component.
                    if (isSoftSurfaceIncomplete(normalizedType, c)) {
                        FormacraftMod.LOGGER.warn(
                                "ComponentPlanCompiler: soft surface incomplete type={} id={} host={} slot={} missing={}",
                                normalizedType, componentId, hostId, slotId, missingSurfaces.size());
                        AssemblyCompileDiagnostics.addSoftWarning(
                                "E_SURFACE_GENERATION_INCOMPLETE",
                                surfaceMsg,
                                c.componentType(),
                                componentId);
                    } else {
                        AssemblyCompileDiagnostics.set(new CapabilityGap("E_SURFACE_GENERATION_INCOMPLETE",
                                surfaceMsg,
                                "components[]", List.of("Fix surface material or generator emission; keep authored openings explicitly marked.")));
                        return patchOccupancy;
                    }
                }
                if (!patches.isEmpty()) {
                    if (allowAssemblyFacade && globalAnchor != null && ComponentPlanTypes.isMassType(normalizedType)
                            && assemblyFacadeSlots.contains(ComponentPlanTypes.getParamString(c.params(), "component_id"))) {
                        List<BlockPatch> facade = AssemblyFacadeCompiler.generateAssemblyFacadePatches(plan, semantic, slot, globalAnchor, world);
                        if (!facade.isEmpty()) {
                            List<BlockPatch> merged = new ArrayList<>(patches.size() + facade.size());
                            merged.addAll(patches);
                            merged.addAll(facade);
                            patches = merged;
                        }
                    }
                    logComponentPatchCount(normalizedType, c, patches.size());
                    // Clip OPEN_TO_SKY in component-local space (matches roof_opening_mask).
                    if (ComponentPlanTypes.isRoofType(normalizedType)) {
                        var roofLocal = new ArrayList<>(patches);
                        var beforeProtection = com.formacraft.common.generation.component.util.RoofCompositionAudit.capturesFinalState()
                                ? List.copyOf(roofLocal) : List.<BlockPatch>of();
                        if (!roofOmitPack2.isEmpty()) {
                            RoofFoundationEmitSupport.clipOpenSky(c, roofLocal, roofOmitPack2);
                        }
                        RoofFoundationEmitSupport.clipProtection(roofLocal, roofProtection);
                        if (com.formacraft.common.generation.component.util.RoofCompositionAudit.capturesFinalState()) {
                            Vec3i sa = slot.anchor() == null ? new Vec3i(0,0,0) : slot.anchor();
                            com.formacraft.common.generation.component.util.RoofCompositionAudit.recordClip(
                                    ComponentPlanTypes.paramIdentity(c),
                                    com.formacraft.common.generation.component.util.RoofHostBinding.hostIdOf(c),
                                    roofRegion == null ? "" : roofRegion.regionId(),"xyz_protection",
                                    beforeProtection.stream().map(p->p.translated(sa.x(),sa.y(),sa.z())).toList(),
                                    roofLocal.stream().map(p->p.translated(sa.x(),sa.y(),sa.z())).toList());
                        }
                        var qualityGap = RoofFoundationEmitSupport.validateQuality(
                                c, roofLocal, roofExpectedPack2,
                                roofHostSupportPack2, roofSupportY);
                        if (qualityGap.isPresent()) {
                            AssemblyCompileDiagnostics.set(qualityGap.get());
                            return patchOccupancy;
                        }
                        patches = roofLocal;
                    }
                    com.formacraft.common.llm.dto.Vec3i slotAnchor = slot.anchor();
                    BlockPos flightOffset = slotAnchor == null ? BlockPos.ORIGIN : new BlockPos(slotAnchor.x(), slotAnchor.y(), slotAnchor.z());
                    var shiftedFlights = componentFlights.stream()
                            .map(flight -> AssemblyCirculationConstraints.shift(flight, flightOffset)).toList();
                    // Read-only against prior components' result; do not mutate ledgers yet.
                    var connectorAccess = ExteriorCirculationValidator.connectorAccess(c, components, slotMap, flightOffset, patchOccupancy);
                    boolean exteriorStair = c.params() != null && Boolean.TRUE.equals(c.params().get("exterior"));
                    var exteriorCollision = ExteriorCirculationValidator.findCollision(
                            result, shiftedFlights, buildingVolumes, connectorAccess, exteriorStair, patchOccupancy);
                    if (exteriorCollision.isPresent()) {
                        var collision = exteriorCollision.get();
                        AssemblyCompileDiagnostics.set(new CapabilityGap("E_CIRCULATION_EXTERIOR_CONFLICT",
                                "楼梯占用或净空覆盖已有外墙：" + collision.position().toShortString()
                                        + " (" + collision.role() + "; " + collision.attribution() + ")", "components[]",
                                List.of("Move the stair flight and its clearance inside the host building; use an existing doorway for exterior access.")));
                        return patchOccupancy;
                    }

                    var shiftedPatches = new ArrayList<BlockPatch>();
                    if (slotAnchor != null) {
                        for (BlockPatch patch : patches) {
                            if (patch != null) {
                                shiftedPatches.add(patch.translated(slotAnchor.x(), slotAnchor.y(), slotAnchor.z()));
                            }
                        }
                    } else {
                        FormacraftMod.LOGGER.warn("ComponentPlanCompiler: missing slotAnchor, component={}", c.componentType());
                        shiftedPatches.addAll(patches);
                    }
                    int attachmentPatchCount = shiftedPatches.size();
                    if ("ENTRANCE".equals(normalizedType)) {
                        shiftedPatches.removeIf(p -> surfaceLedger.isProtectedFromEntrance(c, new BlockPos(p.dx(), p.dy(), p.dz())));
                    }
                    if ("FACADE_WINDOWS".equals(normalizedType)) {
                        int before = shiftedPatches.size();
                        shiftedPatches.removeIf(p -> surfaceLedger.isProtectedFromWindows(c, new BlockPos(p.dx(), p.dy(), p.dz())));
                        if (before != shiftedPatches.size()) {
                            AssemblyCompileDiagnostics.addSoftWarning("WINDOWS_CLIPPED_TO_WALL",
                                    "窗户已避让宿主屋顶或入口，跳过 " + (before - shiftedPatches.size()) + " 条操作",
                                    c.componentType(), ComponentPlanTypes.paramIdentity(c));
                        }
                    }
                    if (ComponentPlanTypes.isRoofType(normalizedType)) {
                        trimCollidingRoofOverhang(c, components, slotMap, flightOffset, patchOccupancy, shiftedPatches,
                                flatRoofs);
                        // C.1/D5: constrain using cached courtyard capability; authorize clipped sky.
                        Set<Long> roofOpeningEvidence = new LinkedHashSet<>(roofOmitPack2);
                        roofOpeningEvidence.addAll(roofProtection.atElevation(c.relativePosition().y()));
                        applyCourtyardEaveGate(c, shiftedPatches, flightOffset,
                                roofRegion, roofOpeningEvidence, roofSupportY,
                                authorizedRoofOpenings, authorizedRoofOpeningsByOwner, components, slotMap);
                        if (AssemblyCompileDiagnostics.hasGap()) return patchOccupancy;
                        // Post-trim quality: coverage / attach after actual eave edits (02.4.2.2-A Task G).
                        Set<Long> expectedPlan = roofExpectedPack2 == null ? null
                                : com.formacraft.common.generation.component.util.RoofCoordinateContract
                                .translatePack2(roofExpectedPack2, flightOffset.getX(), flightOffset.getZ());
                        if (expectedRoofColumnsByOwner != null && expectedPlan != null) {
                            String rid = ComponentPlanTypes.paramIdentity(c);
                            if (rid != null && !rid.isBlank()) {
                                expectedRoofColumnsByOwner.put(rid, Set.copyOf(expectedPlan));
                            }
                        }
                        Set<Long> supportPlan = roofHostSupportPack2 == null ? null
                                : com.formacraft.common.generation.component.util.RoofCoordinateContract
                                .translatePack2(roofHostSupportPack2, flightOffset.getX(), flightOffset.getZ());
                        int supportYPlan = roofSupportY == Integer.MIN_VALUE
                                ? Integer.MIN_VALUE
                                : roofSupportY + flightOffset.getY();
                        var postTrimGap = RoofFoundationEmitSupport.validateQuality(
                                c, shiftedPatches, expectedPlan, supportPlan, supportYPlan);
                        if (postTrimGap.isPresent()) {
                            AssemblyCompileDiagnostics.set(postTrimGap.get());
                            return patchOccupancy;
                        }
                    }
                    if ("MASS_SECONDARY".equals(normalizedType) && c.params() != null
                            && "plate".equalsIgnoreCase(String.valueOf(c.params().get("extrude_mode")))) {
                        // Connector decks meet existing walls; retain those walls rather
                        // than aborting the whole compound or granting blanket overwrite.
                        // Bridges may also touch target_host_id shells (portal carve / flush join).
                        String host = ComponentPlanTypes.getParamString(c.params(), "host_id");
                        String target = ComponentPlanTypes.getParamString(c.params(), "target_host_id", "targetHostId");
                        boolean bridge = com.formacraft.common.generation.component.util.HostedPlateOccupancy
                                .isBridgePlate(c.params());
                        if (bridge) {
                            var hostMass = HostedPlateDesignValidator.findBridgeEndpoint(host, components);
                            var targetMass = HostedPlateDesignValidator.findBridgeEndpoint(target, components);
                            var portalClearance = new HashSet<BlockPos>();
                            // Preserve a central walking lane across the deck, including where
                            // later hosted railings or enclosures cross the connector.
                            var deckBounds = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(c);
                            if (deckBounds != null) {
                                boolean alongZ = deckBounds.depth() >= deckBounds.width();
                                int spanMin = alongZ ? deckBounds.minX() : deckBounds.minZ();
                                int spanMax = alongZ ? deckBounds.maxX() : deckBounds.maxZ();
                                int mid = (spanMin + spanMax) / 2;
                                int laneMin = Math.max(spanMin+1, mid-1);
                                int laneMax = Math.min(spanMax-2, mid);
                                for (int a=laneMin; a<=laneMax; a++)
                                    for (int b=alongZ ? deckBounds.minZ() : deckBounds.minX();
                                         b<(alongZ ? deckBounds.maxZ() : deckBounds.maxX()); b++)
                                        for (int y=c.relativePosition().y()+1; y<=c.relativePosition().y()+2; y++) {
                                            var pos = new BlockPos(alongZ ? a : b, y, alongZ ? b : a);
                                            surfaceLedger.reserveClearance(pos.add(flightOffset));
                                        }
                            }
                            // Portal coords are component-relative; shift into the same space as plate patches.
                            java.util.function.Consumer<java.util.List<BlockPatch>> addPortals = portals -> {
                                for (BlockPatch p : portals) {
                                    if (p == null) continue;
                                    shiftedPatches.add(new BlockPatch(
                                            p.action(),
                                            flightOffset.getX() + p.dx(),
                                            flightOffset.getY() + p.dy(),
                                            flightOffset.getZ() + p.dz(),
                                            p.targetBlock()));
                                    BlockPos worldPos = flightOffset.add(p.dx(), p.dy(), p.dz());
                                    // Inward sill PLACE pads are walkable floor. Reserve them so later
                                    // same-host FACADE_WINDOWS cannot REMOVE the pad (high-bay gap).
                                    // Also drop hard glass expectations — sill is doorway floor, not glazing.
                                    if (BlockPatch.PLACE.equalsIgnoreCase(p.action())) {
                                        surfaceLedger.reserveClearance(worldPos);
                                        var expected = openingExpectations.get(worldPos);
                                        if (expected != null
                                                && expected.role() == GeneratedSurfaceCapture.Role.WINDOW) {
                                            openingExpectations.remove(worldPos);
                                            generatedSurfaces.remove(worldPos);
                                        }
                                        continue;
                                    }
                                    if (!BlockPatch.REMOVE.equalsIgnoreCase(p.action())) {
                                        continue;
                                    }
                                    surfaceCells.add(new GeneratedSurfaceCapture.Cell(new BlockPos(p.dx(),p.dy(),p.dz()),
                                            GeneratedSurfaceCapture.Role.DOOR_OPENING));
                                    portalClearance.add(worldPos);
                                    surfaceLedger.reserveClearance(worldPos);
                                    // Wall-face floor under headroom carves is the walkable sill
                                    // (carveDepth leaves plateY solid). Reserve it so wrap-façade
                                    // recess cannot REMOVE it and open a hole between deck and interior.
                                    int sillY = c.relativePosition().y() + flightOffset.getY();
                                    BlockPos sillKeep = new BlockPos(worldPos.getX(), sillY, worldPos.getZ());
                                    surfaceLedger.reserveClearance(sillKeep);
                                    var sillExpected = openingExpectations.get(sillKeep);
                                    if (sillExpected != null
                                            && sillExpected.role() == GeneratedSurfaceCapture.Role.WINDOW) {
                                        openingExpectations.remove(sillKeep);
                                        generatedSurfaces.remove(sillKeep);
                                    }
                                }
                            };
                            hostMass.ifPresent(m -> addPortals.accept(
                                    com.formacraft.common.generation.component.util.HostedPlateOccupancy
                                            .bridgePortalRemovals(c, ComponentPlanCompiler.inSlotFrame(m, c.slotId(), slotMap))));
                            targetMass.ifPresent(m -> addPortals.accept(
                                    com.formacraft.common.generation.component.util.HostedPlateOccupancy
                                            .bridgePortalRemovals(c, ComponentPlanCompiler.inSlotFrame(m, c.slotId(), slotMap))));
                            if (!portalClearance.isEmpty()) {
                                circulation.add(new AssemblyCirculationConstraints.Flight(Set.of(), portalClearance));
                                // Portal REMOVEs supersede any window expectation on those cells.
                                for (BlockPos pos : portalClearance) {
                                    var expected = openingExpectations.get(pos);
                                    if (expected == null
                                            || expected.role() != GeneratedSurfaceCapture.Role.WINDOW) {
                                        continue;
                                    }
                                    openingExpectations.put(pos, new OpeningMaterialAudit.Expectation(
                                            ComponentPlanTypes.paramIdentity(c),
                                            GeneratedSurfaceCapture.Role.DOOR_OPENING, null));
                                    generatedSurfaces.remove(pos);
                                }
                            }
                        }
                        shiftedPatches.removeIf(p -> {
                            if (BlockPatch.REMOVE.equals(p.action()) && bridge) {
                                return false;
                            }
                            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
                            // Non-bridge plates must not glaze over recorded WINDOW cells.
                            // DOOR_OPENING from bridge portal REMOVEs stays writable so intentional
                            // seal/interior plates (portal_blocked fixtures) can re-fill the doorway.
                            // Bridge portal sill PLACE already drops WINDOW expectations above.
                            if (!bridge && BlockPatch.PLACE.equals(p.action())) {
                                var expected = openingExpectations.get(pos);
                                if (expected != null
                                        && expected.role() == GeneratedSurfaceCapture.Role.WINDOW) {
                                    return true;
                                }
                            }
                            var prev = patchOccupancy.placeAt(pos);
                            if (prev == null || prev.owner() == null) {
                                return false;
                            }
                            String ownerId = ComponentPlanTypes.getParamString(prev.owner().params(), "component_id");
                            String ownerHost = ComponentPlanTypes.getParamString(prev.owner().params(), "host_id");
                            if (host != null && (host.equals(ownerId) || host.equals(ownerHost))) {
                                return false;
                            }
                            return !bridge || target == null || (!target.equals(ownerId) && !target.equals(ownerHost));
                        });
                    }
                    // Phase 02.4.1 A1: plan-space void clip using current-writer role only
                    // (staged local pre-shift or batch type) — never inherit prior ownership.
                    if (com.formacraft.common.generation.component.util.ProtectedVoidIndex.isActive()) {
                        int before = shiftedPatches.size();
                        String writerId = ComponentPlanTypes.paramIdentity(c);
                        String hostParam = ComponentPlanTypes.getParamString(c.params(), "host_id");
                        final String writerHost = (hostParam == null || hostParam.isBlank())
                                ? writerId : hostParam;
                        final var batchFallback = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                .parseSemanticRole(normalizedType);
                        final int sx = slotAnchor == null ? 0 : slotAnchor.x();
                        final int sy = slotAnchor == null ? 0 : slotAnchor.y();
                        final int sz = slotAnchor == null ? 0 : slotAnchor.z();
                        shiftedPatches.removeIf(p -> {
                            if (p == null) return false;
                            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                                    .inPackRange3(p.dx(), p.dy(), p.dz())) {
                                return false;
                            }
                            long key = com.formacraft.common.generation.component.util.MassBooleanComposition
                                    .pack3(p.dx(), p.dy(), p.dz());
                            var role = com.formacraft.common.generation.component.util.PatchSemanticIndex
                                    .roleForCurrentWrite(p.dx() - sx, p.dy() - sy, p.dz() - sz, batchFallback);
                            var op = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                    .parseWriteOp(p.action());
                            return com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                    .deniesWriter(key, writerId, writerHost, role, op);
                        });
                        if (before != shiftedPatches.size()) {
                            AssemblyCompileDiagnostics.addSoftWarning("PROTECTED_VOID_CLIPPED",
                                    "保护空洞已拒绝未授权写入，跳过 "
                                            + (before - shiftedPatches.size()) + " 条操作",
                                    c.componentType(), writerId);
                        }
                    }
                    if ("DECOR_DETAIL".equals(normalizedType)) {
                        int before = shiftedPatches.size();
                        shiftedPatches.removeIf(p -> surfaceLedger.isProtectedFromDecoration(c, new BlockPos(p.dx(), p.dy(), p.dz())));
                        if (before != shiftedPatches.size()) AssemblyCompileDiagnostics.addSoftWarning("DECOR_CLIPPED",
                                "装饰已避让门窗及屋顶，跳过 " + (before - shiftedPatches.size()) + " 条操作",
                                c.componentType(), ComponentPlanTypes.paramIdentity(c));
                    }
                    // Hosted ENTRANCE_CANOPY yields to protected openings & already-placed host blocks instead of aborting.
                    if ("ENTRANCE_CANOPY".equals(normalizedType)) {
                        int before = shiftedPatches.size();
                        shiftedPatches.removeIf(p -> {
                            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
                            return surfaceLedger.isProtectedFromDecoration(c, pos)
                                    || patchOccupancy.placeAt(pos) != null;
                        });
                        if (before != shiftedPatches.size()) {
                            AssemblyCompileDiagnostics.addSoftWarning("CANOPY_CLIPPED",
                                    "入口雨棚已避让已有墙体与门窗，跳过 " + (before - shiftedPatches.size()) + " 条操作",
                                    c.componentType(), ComponentPlanTypes.paramIdentity(c));
                        }
                    }
                    // Hosted MASS_SECONDARY (e.g. concentric wrap-around porch/veranda) yields to cells
                    // already occupied by its own declared host_id so it preserves the parent core cleanly
                    // without overwriting it or aborting the building. Unrelated peer overlaps still fail.
                    if ("MASS_SECONDARY".equals(normalizedType) && c.params() != null
                            && !"plate".equalsIgnoreCase(String.valueOf(c.params().get("extrude_mode")))) {
                        String declaredHostId = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
                        if (declaredHostId != null && !declaredHostId.isBlank()) {
                            int before = shiftedPatches.size();
                            shiftedPatches.removeIf(p -> {
                                var prev = patchOccupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
                                if (prev == null || prev.owner() == null) return false;
                                return declaredHostId.equals(ComponentPlanTypes.paramIdentity(prev.owner()));
                            });
                            if (before != shiftedPatches.size()) {
                                AssemblyCompileDiagnostics.addSoftWarning("HOSTED_MASS_JOIN_CLIPPED",
                                        "附属体量已保留宿主已有结构，跳过重叠操作 " + (before - shiftedPatches.size()),
                                        c.componentType(), ComponentPlanTypes.paramIdentity(c));
                            }
                        }
                    }
                    // Garden walls / gates / landscape must not punch into building interiors or block doors.
                    // Hosted stair/balcony rails are interior DECOR — do not treat them as site peripherals.
                    if (isSitePeripheral(normalizedType) && !isHostedRailing(c)) {
                        int before = shiftedPatches.size();
                        shiftedPatches.removeIf(p ->
                                isInsideMassInterior(components, slotMap, new BlockPos(p.dx(), p.dy(), p.dz()), c)
                                        || surfaceLedger.isProtectedFromEntrance(c, new BlockPos(p.dx(), p.dy(), p.dz())));
                        if (before != shiftedPatches.size()) {
                            AssemblyCompileDiagnostics.addSoftWarning("SITE_PERIPHERAL_CLIPPED",
                                    "场地小品/围墙已避让建筑内部与入口，跳过 "
                                            + (before - shiftedPatches.size()) + " 条操作",
                                    c.componentType(), ComponentPlanTypes.paramIdentity(c));
                        }
                    }
                    if ((plan.layout() != null && "COMPOUND".equalsIgnoreCase(String.valueOf(plan.layout().skeletonType())))
                            || com.formacraft.common.generation.component.util.OpenFramePolicy.isOpen(c.params())) {
                        int shared = patchOccupancy.trimCompoundMassJoin(c, shiftedPatches);
                        shared += patchOccupancy.trimWallTowerJoins(c, shiftedPatches);
                        if (shared > 0) AssemblyCompileDiagnostics.addSoftWarning("MASS_JOIN_CLIPPED",
                                "相邻体块交界处保留已有外壳，跳过冲突操作 " + shared, c.componentType(), ComponentPlanTypes.paramIdentity(c));
                    }
                    int incompatible = patchOccupancy.trimIncompatibleAttachment(c, shiftedPatches, connectorAccess);
                    if (incompatible > 0) AssemblyCompileDiagnostics.addSoftWarning("ATTACHMENT_JOIN_CLIPPED",
                            "附属构件已保留已有结构，跳过冲突操作 " + incompatible,
                            c.componentType(), ComponentPlanTypes.paramIdentity(c));
                    // Adapted overhang/window cells must not claim surfaces they no longer emit.
                    if (attachmentPatchCount != shiftedPatches.size()) {
                        var emittedPositions = new HashSet<BlockPos>();
                        for (var p : shiftedPatches) emittedPositions.add(new BlockPos(p.dx(), p.dy(), p.dz()));
                        surfaceCells.removeIf(cell -> !emittedPositions.contains(cell.shift(flightOffset).position()));
                    }
                    var surfaceConflict = surfaceLedger.check(c, shiftedPatches);
                    if (surfaceConflict.isPresent()) {
                        var conflict = surfaceConflict.get();
                        var attribution = WriteAttribution.fromSurfaceConflict(c, conflict, patchOccupancy);
                        FormacraftMod.LOGGER.info("WriteAttribution rejected:\n{}", attribution.formatDeveloper());
                        AssemblyCompileDiagnostics.set(new CapabilityGap("E_SURFACE_OVERWRITE_FORBIDDEN",
                                "构件覆盖外壳冲突：writer=" + conflict.writer() + ", owner=" + conflict.surface().owner()
                                        + ", surface=" + conflict.surface().role() + ", plan=" + conflict.position().toShortString()
                                        + "; " + conflict.reason()
                                        + " [" + attribution.violation() + "]",
                                "components[]",
                                List.of("Keep decoration non-destructive; bind wall openings to their host building."),
                                attribution.toDetails()));
                        return patchOccupancy;
                    }
                    // Avoid gravity/falling blocks (gravel, sand, concrete powder) collapsing after place.
                    shiftedPatches.replaceAll(GravityBlockPolicy::stabilize);
                    // Validate all materials before any ledger / result mutation (transactional commit).
                    var explicitTargets = com.formacraft.common.palette.dynamic.ExplicitMaterialPolicy.targets(c, styleAttributes);
                    for (var patch : shiftedPatches) {
                        if (com.formacraft.common.patch.BlockPatchTargetResolver.resolve(patch) == null) {
                            AssemblyCompileDiagnostics.set(new CapabilityGap("E_MATERIAL_INVALID",
                                    "构件生成了无效方块材料：" + c.componentType() + " " + patch.targetBlock(),
                                    "components[]", List.of("Use a registered block id and valid state properties.")));
                            return patchOccupancy;
                        }
                    }
                    boolean deferRoofCommit = ComponentPlanTypes.isRoofType(normalizedType)
                            && deferredRoofIds.contains(ComponentPlanTypes.paramIdentity(c));
                    if (!deferRoofCommit) {
                        var occupancyConflict = patchOccupancy.validate(c, shiftedPatches, connectorAccess, flightOffset);
                        if (occupancyConflict.isPresent()) {
                            var oc = occupancyConflict.get();
                            var previous = patchOccupancy.placeAt(oc.position());
                            var attribution = WriteAttribution.fromOccupancyConflict(c, oc, surfaceLedger);
                            FormacraftMod.LOGGER.info("WriteAttribution rejected:\n{}", attribution.formatDeveloper());
                            AssemblyCompileDiagnostics.set(new CapabilityGap("E_PATCH_CONFLICT",
                                    "未授权 Patch 覆盖：pos=" + oc.position().toShortString()
                                            + " prev=" + oc.previousWriter() + "/" + oc.previousBlock()
                                            + " writer=" + oc.writer() + "/" + oc.newBlock()
                                            + " id=" + ComponentPlanTypes.paramIdentity(c) + " host=" + ComponentPlanTypes.getParamString(c.params(), "host_id")
                                            + " previous_id=" + (previous == null || previous.owner() == null ? "?" : ComponentPlanTypes.paramIdentity(previous.owner()))
                                            + " (" + oc.reason() + ")"
                                            + " [" + attribution.violation() + "]",
                                    "components[]",
                                    List.of("为开口类构件授权覆盖", "或设置 allow_patch_overwrite=true",
                                            "禁止无关构件互相覆盖同坐标"),
                                    attribution.toDetails()));
                            return patchOccupancy;
                        }
                        patchOccupancy.commit(c, shiftedPatches, connectorAccess, flightOffset);
                        // Final plan-space ownership for FinalSpatialValidator (writer + role).
                        if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
                            String writerId = ComponentPlanTypes.paramIdentity(c);
                            String hostParam = ComponentPlanTypes.getParamString(c.params(), "host_id");
                            String writerHost = (hostParam == null || hostParam.isBlank()) ? writerId : hostParam;
                            var batchRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                    .parseSemanticRole(normalizedType);
                            int ox = slotAnchor == null ? 0 : slotAnchor.x();
                            int oy = slotAnchor == null ? 0 : slotAnchor.y();
                            int oz = slotAnchor == null ? 0 : slotAnchor.z();
                            for (BlockPatch p : shiftedPatches) {
                                if (p == null) continue;
                                if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                                        .inPackRange3(p.dx(), p.dy(), p.dz())) {
                                    continue;
                                }
                                var op = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                        .parseWriteOp(p.action());
                                var role = com.formacraft.common.generation.component.util.PatchSemanticIndex
                                        .roleForCurrentWrite(p.dx() - ox, p.dy() - oy, p.dz() - oz, batchRole);
                                com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                                        p.dx(), p.dy(), p.dz(), writerId, writerHost, role, op);
                            }
                            com.formacraft.common.generation.component.util.PatchSemanticIndex.clearStaged();
                        }
                    }

                    // Phase 1 building-edit: stamp roof provenance for part-index registration.
                    com.formacraft.common.generation.component.util.RoofSurfaceQuery.Surface capturedSurface = null;
                    if (ComponentPlanTypes.isRoofType(normalizedType)) {
                        var roofSource = new com.formacraft.common.build.GeometrySource(
                                normalizedType,
                                c.slotId(),
                                null,
                                ComponentPlanTypes.paramIdentity(c),
                                null,
                                "ROOF_COMPONENT");
                        for (int i = 0; i < shiftedPatches.size(); i++) {
                            BlockPatch p = shiftedPatches.get(i);
                            if (p == null) continue;
                            if (p.source() == null
                                    || !com.formacraft.server.edit.BuildingPartIndex
                                    .isRoofProvenance(p.source(), normalizedType)) {
                                shiftedPatches.set(i, p.withSource(roofSource));
                            } else if (p.source().instance() == null || p.source().instance().isBlank()) {
                                // Preserve generator/node evidence while recording the real
                                // component writer known at this production commit point.
                                var prior = p.source();
                                shiftedPatches.set(i, p.withSource(new com.formacraft.common.build.GeometrySource(
                                        prior.componentPath(), prior.slotId(), prior.node(),
                                        ComponentPlanTypes.paramIdentity(c), prior.path(), prior.producer())));
                            }
                        }
                        // Phase 02.4.2.2-A/C: capture authoritative Plan-space surface + ROOF roles.
                        Set<Long> corePlan = roofExpectedPack2 == null || roofExpectedPack2.isEmpty()
                                ? Set.of()
                                : com.formacraft.common.generation.component.util.RoofCoordinateContract
                                .translatePack2(roofExpectedPack2, flightOffset.getX(), flightOffset.getZ());
                        Set<Long> openingPlan = roofOmitPack2 == null || roofOmitPack2.isEmpty()
                                ? Set.of()
                                : com.formacraft.common.generation.component.util.RoofCoordinateContract
                                .translatePack2(roofOmitPack2, flightOffset.getX(), flightOffset.getZ());
                        int attachPlan = roofSupportY == Integer.MIN_VALUE
                                ? (c.relativePosition() == null ? 0
                                : c.relativePosition().y() + flightOffset.getY())
                                : roofSupportY + flightOffset.getY();
                        Set<BlockPos> roofRolePlan = new HashSet<>();
                        for (var cell : surfaceCells) {
                            if (cell == null || cell.role() != GeneratedSurfaceCapture.Role.ROOF) continue;
                            roofRolePlan.add(cell.shift(flightOffset).position());
                        }
                        capturedSurface = com.formacraft.common.generation.component.util.RoofSurfaceQuery
                                .fromEmittedPatches(c, shiftedPatches, corePlan, openingPlan, attachPlan, roofRolePlan)
                                .withApex(com.formacraft.common.generation.component.util.RoofSurfaceQuery.apexGeometry(c,flightOffset));
                        com.formacraft.common.generation.component.util.RoofSurfaceRegistry.put(capturedSurface);
                        if (deferRoofCommit) {
                            deferredCandidates.put(ComponentPlanTypes.paramIdentity(c),
                                    new com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate(
                                            c,
                                            new ArrayList<>(shiftedPatches),
                                            Set.copyOf(roofRolePlan),
                                            flightOffset,
                                            connectorAccess == null ? Set.of() : Set.copyOf(connectorAccess),
                                            capturedSurface));
                        }
                    }

                    // Commit boundary: patches + ledgers + protected sets together (unless deferred).
                    if (!deferRoofCommit) {
                        result.addAll(shiftedPatches);
                    }
                    // Stairs / entrances / gates supersede mass-intrinsic window cells they write.
                    // Otherwise OpeningMaterialAudit hard-fails glass→air (door carve) or
                    // glass→iron (door sill/jamb PLACE from WALL_ACCENT).
                    boolean entranceLike = "ENTRANCE".equals(normalizedType)
                            || "GATE".equals(normalizedType)
                            || "GATE_STRUCTURE".equals(normalizedType);
                    if (entranceLike
                            || com.formacraft.server.generation.component.impl.StraightStairComponentGenerator.accepts(c)
                            || com.formacraft.server.generation.component.impl.AssemblyPatchGenerator.hasCirculation(c)
                            || ("STRUCTURE".equals(normalizedType) && c.params() != null
                            && (c.params().containsKey("stairs") || c.params().containsKey("circulation_source")))) {
                        for (var patch : shiftedPatches) {
                            var pos = new BlockPos(patch.dx(),patch.dy(),patch.dz());
                            var expected = openingExpectations.get(pos);
                            if (expected == null || expected.role() != GeneratedSurfaceCapture.Role.WINDOW) continue;
                            boolean authorized = entranceLike
                                    || connectorAccess.contains(pos)
                                    || BlockPatch.REMOVE.equals(patch.action());
                            if (!authorized) continue;
                            if (BlockPatch.REMOVE.equals(patch.action())
                                    || !GeneratedSurfaceCapture.occupied(patch)) {
                                openingExpectations.put(pos,new OpeningMaterialAudit.Expectation(ComponentPlanTypes.paramIdentity(c),
                                        GeneratedSurfaceCapture.Role.DOOR_OPENING,null));
                                generatedSurfaces.remove(pos);
                            } else {
                                openingExpectations.remove(pos);
                                generatedSurfaces.remove(pos);
                            }
                        }
                    }
                    // Wrap/host-aligned FACADE_WINDOWS may recess over mass-intrinsic glass: outer
                    // niche is intentional air; drop the mass WINDOW expectation so audit follows
                    // the façade's recessed glazing capture instead (oct18_retry_5).
                    if ("FACADE_WINDOWS".equals(normalizedType)) {
                        for (var patch : shiftedPatches) {
                            if (patch == null || !BlockPatch.REMOVE.equals(patch.action())) continue;
                            var pos = new BlockPos(patch.dx(), patch.dy(), patch.dz());
                            var expected = openingExpectations.get(pos);
                            if (expected == null || expected.role() != GeneratedSurfaceCapture.Role.WINDOW) {
                                continue;
                            }
                            openingExpectations.remove(pos);
                            generatedSurfaces.remove(pos);
                        }
                    }
                    // Intentionally interlocked peer mass/tower (e.g. engaged Gothic corner tower)
                    // enclosing a portion of its peer's wall supersedes that occluded intrinsic window.
                    Set<String> peerIds = com.formacraft.common.generation.component.util.MassJunctionIntent.peersOf(c);
                    if (peerIds != null && !peerIds.isEmpty()) {
                        for (var patch : shiftedPatches) {
                            if (patch == null || !GeneratedSurfaceCapture.occupied(patch)) continue;
                            var pos = new BlockPos(patch.dx(), patch.dy(), patch.dz());
                            var expected = openingExpectations.get(pos);
                            if (expected != null && expected.role() == GeneratedSurfaceCapture.Role.WINDOW
                                    && peerIds.contains(expected.componentId())) {
                                openingExpectations.remove(pos);
                            }
                        }
                    }
                    if ("FACADE_WINDOWS".equals(normalizedType)) {
                        OpeningMaterialAudit.captureReveals(openingExpectations, c, shiftedPatches);
                    }
                    OpeningMaterialAudit.capture(openingExpectations, c, surfaceCells, flightOffset);
                    for (var cell : surfaceCells) if (cell.requiresBlock())
                        generatedSurfaces.add(cell.shift(flightOffset).position());
                    circulation.addAll(shiftedFlights);
                    if (ComponentPlanTypes.isMassType(normalizedType) && !(c.params() != null
                            && "plate".equalsIgnoreCase(String.valueOf(c.params().get("extrude_mode"))))) {
                        // Folded CSG satellites contribute volume via the host only (P0-03).
                        if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                                .isFoldedCsgSatellite(c)) {
                            registerMassBuildingVolumes(
                                    plan, c, slotKey, slotAnchor, buildingVolumes);
                        }
                    }
                    for (var patch : shiftedPatches) {
                        var position = new BlockPos(patch.dx(), patch.dy(), patch.dz());
                        if (com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(plan, c.params())) {
                            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
                                decorationRestrictions.add(position.add(dx, dy, dz));
                        }
                        if (!BlockPatch.REMOVE.equals(patch.action()) && explicitTargets.contains(
                                com.formacraft.common.palette.dynamic.ExplicitMaterialPolicy.canonical(patch.targetBlock())))
                            protectedMaterials.add(position);
                        else protectedMaterials.remove(position);
                    }
                    dormerSupport.record(c, shiftedPatches);
                    surfaceLedger.accept(c, shiftedPatches, surfaceCells, flightOffset);
                } else {
                    FormacraftMod.LOGGER.warn(
                            "ComponentPlanCompiler: no patches generated for component: {}{}",
                            c.componentType(),
                            componentPatchDiagSuffix(normalizedType, c));
                }
            } catch (Exception e) {
                if (isSoftGenerationFailure(c)) {
                    FormacraftMod.LOGGER.warn(
                            "ComponentPlanCompiler: optional decor component failed (SOFT degrade): type={} id={} slot={}: {}",
                            c.componentType(), ComponentPlanTypes.paramIdentity(c), c.slotId(), e.getMessage(), e);
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "DECOR_COMPONENT_SKIPPED",
                            "可选装饰缺失：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " slot=" + c.slotId()
                                    + "；主体结构完整，部分装饰未生成"
                                    + (e.getMessage() == null ? "" : "（" + e.getMessage() + "）"),
                            c.componentType(),
                            ComponentPlanTypes.paramIdentity(c)
                    );
                } else {
                    FormacraftMod.LOGGER.error("ComponentPlanCompiler: error generating component {}: {}",
                            c.componentType(), e.getMessage(), e);
                    String gapCode = geometryConstraintCode(e.getMessage());
                    AssemblyCompileDiagnostics.set(new CapabilityGap(
                            gapCode,
                            "关键构件生成失败：type=" + c.componentType()
                                    + " id=" + ComponentPlanTypes.paramIdentity(c)
                                    + " slot=" + c.slotId()
                                    + " error=" + e.getClass().getSimpleName()
                                    + (e.getMessage() == null ? "" : ": " + e.getMessage()),
                            "components[]",
                            List.of("修复该构件参数或生成器异常", "装饰类失败可降级，主体/屋顶/门窗不可")
                    ));
                    return patchOccupancy;
                }
            }
        }
        // Phase 02.4.2.2-C: compose deferred junction-intent gable groups, then atomic commit.
        if (!deferredCandidates.isEmpty()) {
            if (!flushDeferredRoofCompositions(
                    deferredCandidates, deferredRoofIds, patchOccupancy, result, components, slotMap)) {
                return patchOccupancy;
            }
        }
        // Phase 02.4.2.3-D.1: read-only high/low audit only — wall abutment construction
        // already ran once in commitWallAbutmentDeferred (no post-hoc second exec path).
        try {
            com.formacraft.common.generation.component.util.RoofHighLowAudit.analyzeReadOnly(
                    components,
                    slotMap,
                    OccupancyWallPresence.from(patchOccupancy));
        } catch (RuntimeException auditEx) {
            FormacraftMod.LOGGER.warn("RoofHighLowAudit failed (non-fatal): {}", auditEx.toString());
        }
        // P1-01 / Phase 01.9: publish opening provenance for flat-roof exemptions.
        // Flat set remains for host-coverage clearance; by-owner map isolates multi-building roofs.
        if (authorizedRoofOpenings != null) {
            authorizedRoofOpenings.addAll(surfaceLedger.authorizedOpeningCells());
            for (var entry : openingExpectations.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                var role = entry.getValue().role();
                if (role == GeneratedSurfaceCapture.Role.WINDOW
                        || role == GeneratedSurfaceCapture.Role.DOOR_OPENING
                        || role == GeneratedSurfaceCapture.Role.FACADE_OPENING) {
                    authorizedRoofOpenings.add(entry.getKey());
                }
            }
        }
        if (authorizedRoofOpeningsByOwner != null) {
            // Index under building_id AND mass component_id / host_id — never '#' truncation.
            for (var e : surfaceLedger.authorizedOpeningCellsByOwner().entrySet()) {
                indexRoofOpeningOwner(authorizedRoofOpeningsByOwner, e.getKey(), e.getValue());
                for (Component mass : components) {
                    if (mass == null || mass.params() == null) continue;
                    String building = ComponentPlanTypes.getParamString(mass.params(), "building_id");
                    String componentId = ComponentPlanTypes.getParamString(mass.params(), "component_id");
                    if (e.getKey() != null && e.getKey().equals(building) && componentId != null) {
                        indexRoofOpeningOwner(authorizedRoofOpeningsByOwner, componentId, e.getValue());
                    }
                }
            }
            for (var entry : openingExpectations.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                var role = entry.getValue().role();
                if (role != GeneratedSurfaceCapture.Role.WINDOW
                        && role != GeneratedSurfaceCapture.Role.DOOR_OPENING
                        && role != GeneratedSurfaceCapture.Role.FACADE_OPENING) {
                    continue;
                }
                Component writer = findComponentByIdentity(components, entry.getValue().componentId());
                String hostId = writer == null ? null
                        : ComponentPlanTypes.getParamString(writer.params(), "host_id", "hostId");
                String buildingId = writer == null ? null
                        : ComponentPlanTypes.getParamString(writer.params(), "building_id");
                String componentId = writer == null ? entry.getValue().componentId()
                        : ComponentPlanTypes.getParamString(writer.params(), "component_id");
                // Prefer host mass id (matches Roof.host); also index building + writer identity.
                indexRoofOpeningOwner(authorizedRoofOpeningsByOwner, hostId, Set.of(entry.getKey()));
                indexRoofOpeningOwner(authorizedRoofOpeningsByOwner, buildingId, Set.of(entry.getKey()));
                indexRoofOpeningOwner(authorizedRoofOpeningsByOwner, componentId, Set.of(entry.getKey()));
            }
        }
        return patchOccupancy;
        }
    }

    /**
     * Compose deferred roof candidates per junction group with edge-scoped grants and
     * shared multi-writer occupancy simulation (Phase 02.4.2.2-C.1).
     */
    /** Roof ids with explicit wall_abutment / stepped_attachment intent (D.1 Task2). */
    static Set<String> wallAbutmentDeferredRoofIds(List<Component> components) {
        Set<String> out = new LinkedHashSet<>();
        if (components == null) return out;
        for (Component c : components) {
            if (c == null || !ComponentPlanTypes.isRoofType(
                    ComponentPlanTypes.normalizeType(c.componentType()))) {
                continue;
            }
            String raw = ComponentPlanTypes.getParamString(c.params(),
                    "roof_junction_intent", "junction_intent", "roofJunctionIntent");
            if (raw == null || raw.isBlank()) continue;
            var parsed = com.formacraft.common.generation.component.util.RoofJunctionIntent
                    .parseTokenStrict(raw);
            if (parsed.invalid()) continue;
            if (parsed.intent() == com.formacraft.common.generation.component.util
                    .RoofJunctionIntent.WALL_ABUTMENT
                    || parsed.intent() == com.formacraft.common.generation.component.util
                    .RoofJunctionIntent.STEPPED_ATTACHMENT) {
                String id = ComponentPlanTypes.paramIdentity(c);
                if (id != null && !id.isBlank() && !"?".equals(id)) out.add(id);
            }
        }
        return out;
    }

    private static boolean flushDeferredRoofCompositions(
            Map<String, com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate> deferred,
            Set<String> deferredIds,
            PatchOccupancyIndex patchOccupancy,
            List<BlockPatch> result,
            List<Component> components,
            Map<String, Slot> slotMap
    ) {
        // Audit clear lives at compile entry (ComponentPlanCompiler) — not here —
        // so FG10 isolation cannot be masked by flush-local clear.
        var groups = com.formacraft.common.generation.component.util.RoofCompositionPlanner
                .detectGroups(components);
        Set<String> committed = new HashSet<>();
        for (var group : groups) {
            List<com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate>
                    members = new ArrayList<>();
            for (String id : group.roofIds()) {
                var cand = deferred.get(id);
                if (cand != null) members.add(cand);
            }
            if (!group.executable() || members.size() < 2) {
                com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                        new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                                group.groupId(),
                                com.formacraft.common.generation.component.util.RoofCompositionPlanner.Outcome.INDEPENDENT,
                                group.topology(),
                                group.roofIds(),
                                0,
                                "non-executable or singleton"));
                for (var cand : members) {
                    String id = ComponentPlanTypes.paramIdentity(cand.component());
                    if (committed.contains(id)) continue;
                    if (!commitDeferredCandidate(cand, patchOccupancy, result)) return false;
                    committed.add(id);
                }
                continue;
            }
            var composed = com.formacraft.common.generation.component.util.RoofCompositionPlanner
                    .compose(members, group.edges());
            if (!composed.success()
                    || composed.outcome() != com.formacraft.common.generation.component.util
                    .RoofCompositionPlanner.Outcome.COMPOSED) {
                if (composed.outcome() == com.formacraft.common.generation.component.util
                        .RoofCompositionPlanner.Outcome.REJECTED) {
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                            new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                                    group.groupId(), composed.outcome(), composed.topology(),
                                    group.roofIds(), 0, composed.detail()));
                    composed.gap().ifPresent(AssemblyCompileDiagnostics::set);
                    return false;
                }
                AssemblyCompileDiagnostics.addSoftWarning(
                        "E_ROOF_COMPOSITION_FALLBACK",
                        "composition outcome=" + composed.outcome() + " — raw deferred emit",
                        "ROOF", group.groupId());
                com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                        new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                                group.groupId(),
                                composed.outcome() == com.formacraft.common.generation.component.util
                                        .RoofCompositionPlanner.Outcome.UNSUPPORTED
                                        ? composed.outcome()
                                        : com.formacraft.common.generation.component.util
                                        .RoofCompositionPlanner.Outcome.FALLBACK_RAW,
                                composed.topology(),
                                group.roofIds(),
                                0,
                                composed.detail()));
                for (var cand : members) {
                    String id = ComponentPlanTypes.paramIdentity(cand.component());
                    if (committed.contains(id)) continue;
                    if (!commitDeferredCandidate(cand, patchOccupancy, result)) return false;
                    committed.add(id);
                }
                continue;
            }
            List<BlockPatch> batch = composed.composedPatches();
            record MemberBatch(
                    com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand,
                    List<BlockPatch> patches
            ) {}
            // Ownership from per-writer retained sets + explicit seam writers (Final Gate Task 2/5).
            Map<String, com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate>
                    candById = new LinkedHashMap<>();
            for (var m : members) {
                candById.put(ComponentPlanTypes.paramIdentity(m.component()), m);
            }
            Map<String, List<BlockPatch>> ownedByWriter = new LinkedHashMap<>();
            for (String id : candById.keySet()) {
                ownedByWriter.put(id, new ArrayList<>());
            }
            Map<BlockPos, String> cellWriter = composed.cellWriter();
            Set<BlockPos> assigned = new HashSet<>();
            if (composed.patchesByWriter() != null && !composed.patchesByWriter().isEmpty()) {
                for (var e : composed.patchesByWriter().entrySet()) {
                    String wid = e.getKey();
                    if (!ownedByWriter.containsKey(wid)) {
                        // Seam may tag a known member via case-insensitive id.
                        String matched = matchWriterId(wid, ownedByWriter.keySet());
                        if (matched == null) continue;
                        wid = matched;
                    }
                    for (BlockPatch p : e.getValue()) {
                        if (p == null) continue;
                        BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
                        if (!assigned.add(key)) continue;
                        ownedByWriter.get(wid).add(p);
                    }
                }
            }
            // Remainder: assign by cellWriter, else edge winner (first edge's higher surface).
            String fallbackWinner = members.isEmpty() ? ""
                    : ComponentPlanTypes.paramIdentity(members.getFirst().component());
            for (BlockPatch p : batch) {
                if (p == null) continue;
                BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
                if (assigned.contains(key)) continue;
                String wid = cellWriter == null ? null : cellWriter.get(key);
                if (wid != null) {
                    String matched = matchWriterId(wid, ownedByWriter.keySet());
                    if (matched != null) wid = matched;
                }
                if (wid == null || !ownedByWriter.containsKey(wid)) {
                    wid = fallbackWinner;
                }
                if (!ownedByWriter.containsKey(wid)) continue;
                assigned.add(key);
                ownedByWriter.get(wid).add(p);
            }
            List<MemberBatch> memberBatches = new ArrayList<>();
            Set<BlockPos> exclusive = new HashSet<>();
            for (var m : members) {
                String id = ComponentPlanTypes.paramIdentity(m.component());
                List<BlockPatch> mine = new ArrayList<>();
                for (BlockPatch p : ownedByWriter.getOrDefault(id, List.of())) {
                    if (p == null) continue;
                    BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
                    if (!exclusive.add(key)) continue;
                    mine.add(p);
                }
                memberBatches.add(new MemberBatch(m, mine));
            }

            // Seam-only grants from compose; snapshot so abandon/REJECTED can revoke.
            // No MemberBatch union re-grant (Level-2 freeze: never expand to whole roofs).
            var grantSnap = com.formacraft.common.generation.component.util.JunctionGrantIndex.snapshot();
            registerRoofCompositionGrants(composed.edgeGrants());

            patchOccupancy.beginBatch();
            boolean occupancyOk = true;
            for (MemberBatch mb : memberBatches) {
                var conflict = patchOccupancy.validateInBatch(
                        mb.cand().component(), mb.patches(),
                        mb.cand().connectorAccess(), mb.cand().flightOffset());
                if (conflict.isPresent()) {
                    occupancyOk = false;
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "E_ROOF_COMPOSITION_OCCUPANCY",
                            "composed roof batch occupancy conflict at "
                                    + conflict.get().position().toShortString()
                                    + " (" + conflict.get().reason()
                                    + ") — FALLBACK_RAW",
                            "ROOF",
                            group.groupId());
                    break;
                }
            }
            if (!occupancyOk) {
                patchOccupancy.abandonBatch();
                // Revoke composition grants so raw path does not inherit failed compose authority.
                // Sequential raw emit without inventing unverified pair-union grants.
                com.formacraft.common.generation.component.util.JunctionGrantIndex.restore(grantSnap);
                com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                        new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                                group.groupId(),
                                com.formacraft.common.generation.component.util.RoofCompositionPlanner.Outcome.FALLBACK_RAW,
                                composed.executedTopology(),
                                composed.authoredTopology(),
                                composed.resolvedTopology(),
                                composed.executedTopology(),
                                group.roofIds(),
                                0,
                                "occupancy_batch_failed"));
                if (!commitDeferredMembersRawBatch(members, committed, patchOccupancy, result, group.groupId())) {
                    return false;
                }
                continue;
            }
            // A2: inspect accepted writers from shared simulation BEFORE formal commit.
            Map<String, List<BlockPatch>> acceptedByWriter = new LinkedHashMap<>();
            int acceptedCount = 0;
            boolean geometryExact = true;
            for (MemberBatch mb : memberBatches) {
                String writerId = ComponentPlanTypes.paramIdentity(mb.cand().component());
                List<BlockPatch> accepted = filterAcceptedPatches(
                        mb.patches(), mb.cand().component(), patchOccupancy);
                acceptedByWriter.put(writerId, accepted);
                acceptedCount += accepted.size();
                // E/F/G Task4: soft-omit / drop without authorization refuses COMPOSED.
                if (!acceptedGeometryExact(mb.patches(), accepted)) {
                    geometryExact = false;
                }
            }
            var postTopo = com.formacraft.common.generation.component.util.RoofCompositionPlanner
                    .detectTopologyFromWriterPatches(acceptedByWriter, composed.edges());
            if (!com.formacraft.common.generation.component.util.RoofCompositionPlanner
                    .isSupportedExecutedTopology(postTopo)
                    || !geometryExact) {
                patchOccupancy.abandonBatch();
                com.formacraft.common.generation.component.util.JunctionGrantIndex.restore(grantSnap);
                String why = !geometryExact
                        ? "accepted_geometry_mismatch"
                        : "accepted_topology_unsupported";
                AssemblyCompileDiagnostics.addSoftWarning(
                        "E_ROOF_COMPOSITION_" + (geometryExact ? "TOPOLOGY" : "GEOMETRY"),
                        geometryExact
                                ? ("accepted simulation topology " + postTopo
                                + " outside L/T/CROSS — refusing COMPOSED before commit")
                                : "accepted composed patches mismatch proposed (soft-omit/gap) — refusing COMPOSED",
                        "ROOF",
                        group.groupId());
                com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                        new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                                group.groupId(),
                                com.formacraft.common.generation.component.util.RoofCompositionPlanner.Outcome.FALLBACK_RAW,
                                postTopo,
                                composed.authoredTopology(),
                                composed.resolvedTopology(),
                                postTopo,
                                group.roofIds(),
                                0,
                                why));
                if (!commitDeferredMembersRawBatch(members, committed, patchOccupancy, result, group.groupId())) {
                    return false;
                }
                continue;
            }
            // Unified formal commit from shared simulation — topology + exact geometry proven.
            patchOccupancy.commitBatch();
            for (MemberBatch mb : memberBatches) {
                String writerId = ComponentPlanTypes.paramIdentity(mb.cand().component());
                List<BlockPatch> accepted = acceptedByWriter.getOrDefault(writerId, List.of());
                if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
                    String hostParam = ComponentPlanTypes.getParamString(
                            mb.cand().component().params(), "host_id");
                    String writerHost = (hostParam == null || hostParam.isBlank()) ? writerId : hostParam;
                    var batchRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .parseSemanticRole("ROOF");
                    for (BlockPatch p : accepted) {
                        if (p == null) continue;
                        if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                                .inPackRange3(p.dx(), p.dy(), p.dz())) {
                            continue;
                        }
                        var op = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                .parseWriteOp(p.action());
                        com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                                p.dx(), p.dy(), p.dz(), writerId, writerHost, batchRole, op);
                    }
                    com.formacraft.common.generation.component.util.PatchSemanticIndex.clearStaged();
                }
                // A6: persist accepted writer ownership for FG exact consistency checks.
                for (BlockPatch p : accepted) {
                    if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
                    if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                            .inPackRange3(p.dx(), p.dy(), p.dz())) {
                        continue;
                    }
                    long key = com.formacraft.common.generation.component.util.MassBooleanComposition
                            .pack3(p.dx(), p.dy(), p.dz());
                    com.formacraft.common.generation.component.util.RoofCompositionAudit
                            .recordAcceptedOwnership(writerId, key, p.targetBlock());
                }
                result.addAll(accepted);
            }
            // Per-roof registry refresh: owned ∪ shared seam for that member only.
            refreshComposedSurfacesPerRoof(members, acceptedByWriter, composed.edgeGrants());
            for (var m : members) {
                committed.add(ComponentPlanTypes.paramIdentity(m.component()));
            }
            // A5: seam bands for spatially scoped quality soft-omit.
            if (composed.edgeGrants() != null) {
                for (var eg : composed.edgeGrants()) {
                    if (eg == null || eg.edge() == null || eg.xzBand().isEmpty()) continue;
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordSeamBand(
                            eg.edge().roofIdA(), eg.xzBand());
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordSeamBand(
                            eg.edge().roofIdB(), eg.xzBand());
                }
            }
            String composeDetail = composed.detail() == null || composed.detail().isBlank()
                    ? "composed" : composed.detail();
            com.formacraft.common.generation.component.util.RoofCompositionAudit.record(
                    new com.formacraft.common.generation.component.util.RoofCompositionAudit.FlushRecord(
                            group.groupId(),
                            com.formacraft.common.generation.component.util.RoofCompositionPlanner.Outcome.COMPOSED,
                            postTopo,
                            composed.authoredTopology(),
                            composed.resolvedTopology(),
                            postTopo,
                            group.roofIds(),
                            acceptedCount,
                            composeDetail));
            // Bind groupId onto the most recent strategy record from planner compose.
            var strategies = com.formacraft.common.generation.component.util.RoofCompositionAudit
                    .lastStrategies();
            if (!strategies.isEmpty()) {
                var last = strategies.get(strategies.size() - 1);
                if (last.groupId() == null || last.groupId().isBlank()) {
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordStrategy(
                            new com.formacraft.common.generation.component.util.RoofCompositionAudit.StrategyRecord(
                                    group.groupId(),
                                    last.strategy(),
                                    last.eaveHeightA(),
                                    last.eaveHeightB(),
                                    last.trimCountA(),
                                    last.trimCountB(),
                                    last.seamCount3d(),
                                    group.roofIds(),
                                    composeDetail));
                }
            }
            FormacraftMod.LOGGER.info(
                    "RoofCompositionPlanner: COMPOSED group={} topology={} roofs={} patches={} detail={}",
                    group.groupId(), postTopo, group.roofIds(), acceptedCount, composeDetail);
        }
        for (var e : deferred.entrySet()) {
            if (committed.contains(e.getKey())) continue;
            var cand = e.getValue();
            if (isWallAbutmentCandidate(cand)) {
                if (!commitWallAbutmentDeferred(
                        cand, patchOccupancy, result, components, slotMap)) {
                    return false;
                }
            } else if (!commitDeferredCandidate(cand, patchOccupancy, result)) {
                return false;
            }
            committed.add(e.getKey());
        }
        deferredIds.retainAll(committed);
        return true;
    }

    private static boolean isWallAbutmentCandidate(
            com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand
    ) {
        if (cand == null || cand.component() == null) return false;
        String id = ComponentPlanTypes.paramIdentity(cand.component());
        String raw = WALL_ABUTMENT_INTENT.get().get(id == null ? "" : id.trim().toLowerCase());
        if (raw == null) {
            raw = ComponentPlanTypes.getParamString(cand.component().params(),
                    "roof_junction_intent", "junction_intent", "roofJunctionIntent");
        }
        if (raw == null || raw.isBlank()) return false;
        var parsed = com.formacraft.common.generation.component.util.RoofJunctionIntent
                .parseTokenStrict(raw);
        return !parsed.invalid()
                && (parsed.intent() == com.formacraft.common.generation.component.util
                .RoofJunctionIntent.WALL_ABUTMENT
                || parsed.intent() == com.formacraft.common.generation.component.util
                .RoofJunctionIntent.STEPPED_ATTACHMENT);
    }

    /**
     * Sole lower-roof→wall construction entry (D.1 Final / E0).
     * Propose → batch simulate → accept filter → geometry check → formal commit → EXECUTED.
     * Never REMOVEs foreign semantic ownership for uncommitted candidates (E0 P0-01).
     */
    private static boolean commitWallAbutmentDeferred(
            com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand,
            PatchOccupancyIndex patchOccupancy,
            List<BlockPatch> result,
            List<Component> components,
            Map<String, Slot> slotMap
    ) {
        if (cand == null) return true;
        String roofId = ComponentPlanTypes.paramIdentity(cand.component());
        var surf = cand.surface() != null ? cand.surface()
                : com.formacraft.common.generation.component.util.RoofSurfaceRegistry.get(roofId);
        com.formacraft.common.generation.component.util.WallPresenceQuery presence =
                OccupancyWallPresence.from(patchOccupancy);

        // E3 Task1: safety hits (all hosts) ≠ authorized peer hits (construction targets).
        List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> allSafetyHits =
                surf == null ? List.of()
                        : com.formacraft.common.generation.component.util.RoofHighLowAudit
                        .analyzeRoofAgainstMasses(surf, components, slotMap, presence);
        List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> authorizedPeerHits =
                filterHitsByJunctionPeer(cand.component(), allSafetyHits);

        boolean incompleteOrUnsupported = allSafetyHits.stream().anyMatch(r ->
                r.kind() == com.formacraft.common.generation.component.util
                        .RoofHighLowRelation.Kind.UNSUPPORTED
                        || r.kind() == com.formacraft.common.generation.component.util
                        .RoofHighLowRelation.Kind.OPENING_CONFLICT
                        || r.completeness() == com.formacraft.common.generation.component.util
                        .RoofHighLowRelation.Completeness.BUDGET_EXCEEDED
                        || r.wallContact().hasOpeningConflict()
                        || r.wallContact().completeness() == com.formacraft.common.generation
                        .component.util.RoofWallContact.Completeness.BUDGET_EXCEEDED);
        // Non-authorized host invade/opening must block success — peer cannot hide it.
        Set<String> authHosts = new LinkedHashSet<>();
        for (var r : authorizedPeerHits) {
            if (r == null) continue;
            if (r.highHostId() != null && !r.highHostId().isBlank()) {
                authHosts.add(r.highHostId().toLowerCase(Locale.ROOT));
            }
            if (r.highRoofId() != null && !r.highRoofId().isBlank()) {
                authHosts.add(r.highRoofId().toLowerCase(Locale.ROOT));
            }
        }
        boolean foreignUnsafe = false;
        if (!junctionPeerIds(cand.component()).isEmpty()) {
            for (var r : allSafetyHits) {
                if (r == null) continue;
                String host = r.highHostId() == null ? "" : r.highHostId().toLowerCase(Locale.ROOT);
                if (host.isBlank() || authHosts.contains(host)) continue;
                if (r.wallContact().hasOpeningConflict()
                        || r.wallContact().roofInvadesInterior()
                        || !r.wallContact().penetratingRoofCells().isEmpty()) {
                    foreignUnsafe = true;
                    break;
                }
            }
        }
        long execHosts = authorizedPeerHits.stream()
                .filter(com.formacraft.common.generation.component.util.RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                .map(r -> r.highHostId() == null ? "" : r.highHostId().toLowerCase(Locale.ROOT))
                .filter(h -> !h.isBlank())
                .distinct()
                .count();

        if (incompleteOrUnsupported || foreignUnsafe || execHosts > 1) {
            FormacraftMod.LOGGER.info(
                    "LowerRoofToWall sole-path block roof={} incomplete={} hosts={}",
                    roofId, incompleteOrUnsupported, execHosts);
            com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.recordProduction(
                    com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.Result
                            .unsupported(roofId,
                                    incompleteOrUnsupported
                                            ? "aggregate_incomplete_or_unsupported"
                                            : "multi_host=" + execHosts));
            // Safety uses allSafetyHits — peer cannot hide invade/opening on other hosts.
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        if (execHosts != 1) {
            com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.recordProduction(
                    com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.Result
                            .independent(roofId, "no_executable_wall_host"));
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        var rel = authorizedPeerHits.stream()
                .filter(com.formacraft.common.generation.component.util.RoofHighLowRelation.Result::suggestsLowerRoofToWall)
                .findFirst()
                .orElse(null);
        if (rel == null) {
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        List<BlockPatch> proposedRaw = new ArrayList<>(cand.shiftedPatches());
        var proposed = com.formacraft.common.generation.component.util.LowerRoofToWallExecutor
                .execute(roofId, proposedRaw, rel.wallContact(), rel);
        FormacraftMod.LOGGER.info(
                "LowerRoofToWall propose roof={} outcome={} trimmed={} sealed={} detail={}",
                roofId, proposed.outcome(), proposed.trimmed(), proposed.sealed(), proposed.detail());

        if (proposed.outcome() != com.formacraft.common.generation.component.util
                .LowerRoofToWallExecutor.Outcome.EXECUTED) {
            com.formacraft.common.generation.component.util.LowerRoofToWallExecutor
                    .recordProduction(proposed);
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        // Batch simulate → accept → exact geometry gate → formal commit → then EXECUTED.
        boolean batchWasActive = patchOccupancy.isBatchActive();
        if (!batchWasActive) {
            patchOccupancy.beginBatch();
        }
        var conflict = patchOccupancy.validateInBatch(
                cand.component(), proposed.patches(), cand.connectorAccess(), cand.flightOffset());
        if (conflict.isPresent()) {
            if (!batchWasActive) patchOccupancy.abandonBatch();
            FormacraftMod.LOGGER.warn(
                    "LowerRoofToWall occupancy reject roof={} at {}",
                    roofId, conflict.get().position().toShortString());
            com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.recordProduction(
                    com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.Result
                            .rejected(roofId, "occupancy_reject"));
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        List<BlockPatch> accepted = filterAcceptedPatches(
                proposed.patches(), cand.component(), patchOccupancy);
        if (!acceptedGeometryExact(proposed.patches(), accepted)) {
            if (!batchWasActive) patchOccupancy.abandonBatch();
            com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.recordProduction(
                    com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.Result
                            .rejected(roofId, "accepted_geometry_mismatch"));
            // Do not submit incomplete soft-omit roof as success; safety-strip if unsafe.
            return commitWallAbutmentFallback(cand, patchOccupancy, result, surf, allSafetyHits);
        }

        if (!batchWasActive) {
            patchOccupancy.commitBatch();
        }
        // Semantic ownership only for accepted PLACE — never REMOVE uncommitted invade cells (E0 P0-01).
        if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
            String writerId = ComponentPlanTypes.paramIdentity(cand.component());
            String hostParam = ComponentPlanTypes.getParamString(cand.component().params(), "host_id");
            String writerHost = (hostParam == null || hostParam.isBlank()) ? writerId : hostParam;
            var batchRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                    .parseSemanticRole("ROOF");
            for (BlockPatch p : accepted) {
                if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
                if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                        .inPackRange3(p.dx(), p.dy(), p.dz())) continue;
                com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                        p.dx(), p.dy(), p.dz(), writerId, writerHost, batchRole,
                        com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE);
            }
            com.formacraft.common.generation.component.util.PatchSemanticIndex.clearStaged();
        }

        syncRoofSurfaceFromAccepted(cand, surf, accepted);

        int trimmedAccepted = countMissingPlaces(proposedRaw, accepted);
        int sealedAccepted = Math.max(0, countPlaces(accepted) - (countPlaces(proposedRaw) - trimmedAccepted));
        com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.recordProduction(
                com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.Result
                        .executedAccepted(
                                roofId,
                                rel.wallContact().wallOwnerId(),
                                accepted,
                                Math.max(proposed.trimmed(), trimmedAccepted),
                                Math.max(0, Math.min(proposed.sealed(), sealedAccepted)),
                                proposed.detail()));
        result.addAll(accepted);
        return true;
    }

    /**
     * E0 P0-03: raw fallback only when candidate is not known-unsafe (invade / opening).
     * Unsafe candidates are stripped of forbidden cells or skipped — never submitted as-is.
     */
    private static boolean commitWallAbutmentFallback(
            com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand,
            PatchOccupancyIndex patchOccupancy,
            List<BlockPatch> result,
            com.formacraft.common.generation.component.util.RoofSurfaceQuery.Surface surf,
            List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> hits
    ) {
        if (cand == null) return true;
        if (!isUnsafeRawWallAbutmentCandidate(hits)) {
            return commitDeferredCandidate(cand, patchOccupancy, result);
        }
        List<BlockPatch> safe = stripUnsafeRoofPatches(cand.shiftedPatches(), hits);
        if (safe.isEmpty()) {
            FormacraftMod.LOGGER.warn(
                    "LowerRoofToWall skip unsafe raw roof={} (invade/opening; no safe cells)",
                    ComponentPlanTypes.paramIdentity(cand.component()));
            AssemblyCompileDiagnostics.addSoftWarning(
                    "E_ROOF_WALL_ABUTMENT_UNSAFE_SKIP",
                    "wall_abutment candidate invaded wall/opening and was not submitted raw",
                    "ROOF",
                    ComponentPlanTypes.paramIdentity(cand.component()));
            return true;
        }
        var safeCand = new com.formacraft.common.generation.component.util.RoofCompositionPlanner
                .DeferredCandidate(
                cand.component(),
                safe,
                cand.roofRoleCells(),
                cand.flightOffset(),
                cand.connectorAccess(),
                cand.surface());
        return commitDeferredCandidate(safeCand, patchOccupancy, result);
    }

    private static boolean isUnsafeRawWallAbutmentCandidate(
            List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> hits
    ) {
        if (hits == null) return false;
        for (var r : hits) {
            if (r == null) continue;
            var ev = r.wallContact();
            if (ev.hasOpeningConflict()) return true;
            if (!ev.penetratingRoofCells().isEmpty()) return true;
            var cls = ev.contactClass();
            if (cls == com.formacraft.common.generation.component.util.RoofWallContact.ContactClass
                    .ROOF_INVADES_WALL
                    || cls == com.formacraft.common.generation.component.util.RoofWallContact
                    .ContactClass.ROOF_INVADES_INTERIOR
                    || cls == com.formacraft.common.generation.component.util.RoofWallContact
                    .ContactClass.OPENING_CONFLICT) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockPatch> stripUnsafeRoofPatches(
            List<BlockPatch> patches,
            List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> hits
    ) {
        Set<Long> forbidden = new HashSet<>();
        for (var r : hits == null ? List.<com.formacraft.common.generation.component.util
                .RoofHighLowRelation.Result>of() : hits) {
            if (r == null) continue;
            var ev = r.wallContact();
            forbidden.addAll(ev.penetratingRoofCells());
            forbidden.addAll(ev.interiorKeepOut());
            forbidden.addAll(ev.contactCells3d());
            forbidden.addAll(ev.protectedOpenings());
        }
        List<BlockPatch> out = new ArrayList<>();
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null) continue;
            if (!BlockPatch.PLACE.equals(p.action())) {
                out.add(p);
                continue;
            }
            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                    .inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = com.formacraft.common.generation.component.util.MassBooleanComposition
                    .pack3(p.dx(), p.dy(), p.dz());
            if (forbidden.contains(key)) continue;
            out.add(p);
        }
        return out;
    }

    /**
     * Construction-target filter only. Matches highHostId, highRoofId, peer_id, and by_peer keys.
     * Must never be used alone for invade/opening safety (use allSafetyHits).
     */
    private static List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result>
    filterHitsByJunctionPeer(
            Component roof,
            List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> hits
    ) {
        if (roof == null || hits == null || hits.isEmpty()) return hits == null ? List.of() : hits;
        Set<String> peers = junctionPeerIds(roof);
        if (peers.isEmpty()) return hits;
        List<com.formacraft.common.generation.component.util.RoofHighLowRelation.Result> out =
                new ArrayList<>();
        for (var r : hits) {
            if (r == null) continue;
            String host = r.highHostId() == null ? "" : r.highHostId().trim().toLowerCase(Locale.ROOT);
            String highRoof = r.highRoofId() == null ? "" : r.highRoofId().trim().toLowerCase(Locale.ROOT);
            if ((!host.isBlank() && peers.contains(host))
                    || (!highRoof.isBlank() && peers.contains(highRoof))) {
                out.add(r);
            }
        }
        return out;
    }

    private static Set<String> junctionPeerIds(Component roof) {
        Set<String> peers = new LinkedHashSet<>();
        if (roof == null || roof.params() == null) return peers;
        String peer = ComponentPlanTypes.getParamString(roof.params(),
                com.formacraft.common.generation.component.util.RoofJunctionIntent.PARAM_PEER,
                "roof_junction_peer_id", "roofJunctionPeerId");
        if (peer != null && !peer.isBlank()) {
            peers.add(peer.trim().toLowerCase(Locale.ROOT));
        }
        Object byPeer = roof.params().get(
                com.formacraft.common.generation.component.util.RoofJunctionIntent.PARAM_BY_PEER);
        if (byPeer == null) byPeer = roof.params().get("roofJunctionByPeer");
        if (byPeer instanceof Map<?, ?> map) {
            for (var e : map.entrySet()) {
                if (e.getKey() == null || String.valueOf(e.getKey()).isBlank()) continue;
                // Only peers whose by_peer intent is an active join/abutment.
                var intent = com.formacraft.common.generation.component.util.RoofJunctionIntent
                        .parseToken(e.getValue());
                if (intent == com.formacraft.common.generation.component.util.RoofJunctionIntent.INDEPENDENT
                        || intent == com.formacraft.common.generation.component.util.RoofJunctionIntent.UNSPECIFIED) {
                    continue;
                }
                peers.add(String.valueOf(e.getKey()).trim().toLowerCase(Locale.ROOT));
            }
        }
        return peers;
    }

    /**
     * No 50% threshold. Accepted PLACE set must match proposed PLACE exactly
     * (coords + full BlockState). Soft-omit without authorization fails the gate.
     */
    private static boolean acceptedGeometryExact(
            List<BlockPatch> proposed,
            List<BlockPatch> accepted
    ) {
        Map<Long, String> prop = placeStateByKey(proposed);
        Map<Long, String> acc = placeStateByKey(accepted);
        if (prop.size() != acc.size()) return false;
        for (var e : prop.entrySet()) {
            String a = acc.get(e.getKey());
            if (a == null || !a.equals(e.getValue())) return false;
        }
        return true;
    }

    private static Map<Long, String> placeStateByKey(List<BlockPatch> patches) {
        Map<Long, String> out = new LinkedHashMap<>();
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                    .inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = com.formacraft.common.generation.component.util.MassBooleanComposition
                    .pack3(p.dx(), p.dy(), p.dz());
            out.put(key, p.targetBlock() == null ? "" : p.targetBlock());
        }
        return out;
    }

    private static void syncRoofSurfaceFromAccepted(
            com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand,
            com.formacraft.common.generation.component.util.RoofSurfaceQuery.Surface surf,
            List<BlockPatch> accepted
    ) {
        if (cand == null || cand.component() == null) return;
        var refreshed = com.formacraft.common.generation.component.util.RoofSurfaceQuery
                .fromEmittedPatches(
                        cand.component(),
                        accepted == null ? List.of() : accepted,
                        surf == null ? Set.of() : surf.intendedFootprint(),
                        surf == null ? Set.of() : surf.openingProjection(),
                        surf == null ? 0 : surf.attachmentY(),
                        cand.roofRoleCells() == null ? Set.of() : cand.roofRoleCells())
                .withApex(surf==null?null:surf.apex());
        com.formacraft.common.generation.component.util.RoofSurfaceRegistry.put(refreshed);
    }

    private static int countPlaces(List<BlockPatch> patches) {
        int n = 0;
        for (BlockPatch p : patches == null ? List.<BlockPatch>of() : patches) {
            if (p != null && BlockPatch.PLACE.equals(p.action())) n++;
        }
        return n;
    }

    private static int countMissingPlaces(List<BlockPatch> before, List<BlockPatch> after) {
        Set<Long> afterKeys = new HashSet<>();
        for (BlockPatch p : after == null ? List.<BlockPatch>of() : after) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                    .inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            afterKeys.add(com.formacraft.common.generation.component.util.MassBooleanComposition
                    .pack3(p.dx(), p.dy(), p.dz()));
        }
        int missing = 0;
        for (BlockPatch p : before == null ? List.<BlockPatch>of() : before) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                    .inPackRange3(p.dx(), p.dy(), p.dz())) continue;
            long key = com.formacraft.common.generation.component.util.MassBooleanComposition
                    .pack3(p.dx(), p.dy(), p.dz());
            if (!afterKeys.contains(key)) missing++;
        }
        return missing;
    }

    /** Compile-scoped roofId → junction intent (populated during emit). */
    private static final ThreadLocal<Map<String, String>> WALL_ABUTMENT_INTENT =
            ThreadLocal.withInitial(HashMap::new);

    static void clearWallAbutmentIntents() {
        WALL_ABUTMENT_INTENT.get().clear();
    }

    static void recordRoofJunctionIntent(String roofId, Map<String, Object> params) {
        if (roofId == null || roofId.isBlank() || params == null) return;
        String raw = ComponentPlanTypes.getParamString(params,
                "roof_junction_intent", "junction_intent", "roofJunctionIntent");
        if (raw == null || raw.isBlank()) return;
        WALL_ABUTMENT_INTENT.get().put(roofId.trim().toLowerCase(), raw.trim().toLowerCase());
    }

    /** Register only per-edge seam/trim/voxel cells — never the whole composed batch. */
    static void registerRoofCompositionGrants(
            List<com.formacraft.common.generation.component.util.RoofCompositionPlanner.EdgeGrantCells> edgeGrants
    ) {
        if (!com.formacraft.common.generation.component.util.JunctionGrantIndex.isActive()) return;
        if (edgeGrants == null || edgeGrants.isEmpty()) return;
        for (var eg : edgeGrants) {
            if (eg == null || eg.edge() == null || eg.cells3d().isEmpty()) continue;
            com.formacraft.common.generation.component.util.JunctionGrantIndex.putOp(
                    eg.edge().roofIdA(), eg.edge().roofIdB(),
                    com.formacraft.common.generation.component.util.JunctionGrantIndex.Op.OVERWRITE,
                    eg.cells3d(), "roof_composition");
            com.formacraft.common.generation.component.util.JunctionGrantIndex.putOp(
                    eg.edge().roofIdA(), eg.edge().roofIdB(),
                    com.formacraft.common.generation.component.util.JunctionGrantIndex.Op.PLACE,
                    eg.cells3d(), "roof_composition");
        }
    }

    /**
     * Refresh each roof from accepted owned patches ∪ authorized peer seam 3D cells only
     * (edge grants/voxels) — never all peer patches in an XZ band.
     */
    private static void refreshComposedSurfacesPerRoof(
            List<com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate> members,
            Map<String, List<BlockPatch>> acceptedByWriter,
            List<com.formacraft.common.generation.component.util.RoofCompositionPlanner.EdgeGrantCells> edgeGrants
    ) {
        if (members == null || acceptedByWriter == null) return;
        Map<String, Set<Long>> seam3dByRoof = new HashMap<>();
        if (edgeGrants != null) {
            for (var eg : edgeGrants) {
                if (eg == null || eg.edge() == null || eg.cells3d().isEmpty()) continue;
                for (String id : List.of(eg.edge().roofIdA(), eg.edge().roofIdB())) {
                    seam3dByRoof.computeIfAbsent(id, k -> new HashSet<>()).addAll(eg.cells3d());
                }
            }
        }
        for (var m : members) {
            if (m.component() == null || m.surface() == null) continue;
            String id = ComponentPlanTypes.paramIdentity(m.component());
            List<BlockPatch> owned = new ArrayList<>(acceptedByWriter.getOrDefault(id, List.of()));
            Set<Long> seamCells = seam3dByRoof.getOrDefault(id, Set.of());
            if (!seamCells.isEmpty()) {
                Set<BlockPos> seen = new HashSet<>();
                for (BlockPatch p : owned) {
                    if (p != null) seen.add(new BlockPos(p.dx(), p.dy(), p.dz()));
                }
                for (var e : acceptedByWriter.entrySet()) {
                    if (id.equals(e.getKey())) continue;
                    for (BlockPatch p : e.getValue()) {
                        if (p == null) continue;
                        if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                                .inPackRange3(p.dx(), p.dy(), p.dz())) {
                            continue;
                        }
                        long cell = com.formacraft.common.generation.component.util.MassBooleanComposition
                                .pack3(p.dx(), p.dy(), p.dz());
                        if (!seamCells.contains(cell)) continue;
                        BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
                        if (!seen.add(key)) continue;
                        owned.add(p);
                    }
                }
            }
            var refreshed = com.formacraft.common.generation.component.util.RoofSurfaceQuery
                    .fromEmittedPatches(
                            m.component(),
                            owned,
                            m.surface().intendedFootprint(),
                            m.surface().openingProjection(),
                            m.surface().attachmentY(),
                            m.roofRoleCells() == null ? Set.of() : m.roofRoleCells())
                    .withApex(m.surface().apex());
            com.formacraft.common.generation.component.util.RoofSurfaceRegistry.put(refreshed);
        }
    }

    /**
     * Keep patches that survived soft-omit: final coords + PLACE/REMOVE + writer + BlockState.
     * Soft-omitted PLACE must not enter result / registry / production EXECUTED counts.
     */
    private static List<BlockPatch> filterAcceptedPatches(
            List<BlockPatch> patches,
            Component writer,
            PatchOccupancyIndex patchOccupancy
    ) {
        if (patches == null || patches.isEmpty()) return List.of();
        List<BlockPatch> out = new ArrayList<>(patches.size());
        String writerId = ComponentPlanTypes.paramIdentity(writer);
        for (BlockPatch p : patches) {
            if (p == null) continue;
            if (!BlockPatch.PLACE.equals(p.action())) {
                out.add(p);
                continue;
            }
            var rec = patchOccupancy.effectivePlaceAt(new BlockPos(p.dx(), p.dy(), p.dz()));
            if (rec == null || rec.owner() == null) continue; // soft-omitted / never placed
            String ownerId = ComponentPlanTypes.paramIdentity(rec.owner());
            if (!writerId.equals(ownerId)) continue;
            // E0 P0-02: full BlockState must match — facing/half/slab are geometry, not optional.
            if (rec.targetBlock() != null && p.targetBlock() != null
                    && !rec.targetBlock().equals(p.targetBlock())) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    private static String matchWriterId(String raw, Set<String> known) {
        if (raw == null || known == null) return null;
        if (known.contains(raw)) return raw;
        for (String k : known) {
            if (k != null && k.equalsIgnoreCase(raw)) return k;
        }
        return null;
    }

    /** Shared-batch commit of raw deferred members (after composition occupancy failure). */
    private static boolean commitDeferredMembersRawBatch(
            List<com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate> members,
            Set<String> committed,
            PatchOccupancyIndex patchOccupancy,
            List<BlockPatch> result,
            String groupId
    ) {
        patchOccupancy.beginBatch();
        for (var cand : members) {
            String id = ComponentPlanTypes.paramIdentity(cand.component());
            if (committed.contains(id)) continue;
            var conflict = patchOccupancy.validateInBatch(
                    cand.component(), cand.shiftedPatches(),
                    cand.connectorAccess(), cand.flightOffset());
            if (conflict.isPresent()) {
                patchOccupancy.abandonBatch();
                // Last resort: sequential raw (may still gap).
                for (var c2 : members) {
                    String id2 = ComponentPlanTypes.paramIdentity(c2.component());
                    if (committed.contains(id2)) continue;
                    if (!commitDeferredCandidate(c2, patchOccupancy, result)) return false;
                    committed.add(id2);
                }
                return true;
            }
        }
        patchOccupancy.commitBatch();
        for (var cand : members) {
            String id = ComponentPlanTypes.paramIdentity(cand.component());
            if (committed.contains(id)) continue;
            List<BlockPatch> accepted = filterAcceptedPatches(
                    cand.shiftedPatches(), cand.component(), patchOccupancy);
            if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
                String hostParam = ComponentPlanTypes.getParamString(
                        cand.component().params(), "host_id");
                String writerHost = (hostParam == null || hostParam.isBlank()) ? id : hostParam;
                var batchRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                        .parseSemanticRole("ROOF");
                for (BlockPatch p : accepted) {
                    if (p == null) continue;
                    if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                            .inPackRange3(p.dx(), p.dy(), p.dz())) {
                        continue;
                    }
                    var op = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .parseWriteOp(p.action());
                    com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                            p.dx(), p.dy(), p.dz(), id, writerHost, batchRole, op);
                }
                com.formacraft.common.generation.component.util.PatchSemanticIndex.clearStaged();
            }
            result.addAll(accepted);
            committed.add(id);
        }
        AssemblyCompileDiagnostics.addSoftWarning(
                "E_ROOF_COMPOSITION_FALLBACK_BATCH",
                "raw peer batch commit after composition occupancy failure",
                "ROOF",
                groupId == null ? "" : groupId);
        return true;
    }

    private static boolean commitDeferredCandidate(
            com.formacraft.common.generation.component.util.RoofCompositionPlanner.DeferredCandidate cand,
            PatchOccupancyIndex patchOccupancy,
            List<BlockPatch> result
    ) {
        // No component-wide allow_patch_overwrite — rely on sameSlotRoofJoin / scoped grants.
        var conflict = patchOccupancy.validate(
                cand.component(), cand.shiftedPatches(), cand.connectorAccess(), cand.flightOffset());
        if (conflict.isPresent()) {
            var oc = conflict.get();
            var prev = patchOccupancy.placeAt(oc.position());
            String prevId = prev == null || prev.owner() == null
                    ? "?" : ComponentPlanTypes.paramIdentity(prev.owner());
            AssemblyCompileDiagnostics.set(new CapabilityGap(
                    "E_PATCH_CONFLICT",
                    "deferred roof occupancy conflict at "
                            + oc.position().toShortString()
                            + " (" + oc.reason() + ")"
                            + " writer=" + ComponentPlanTypes.paramIdentity(cand.component())
                            + "/" + (cand.component() == null ? "?" : cand.component().componentType())
                            + " prev=" + oc.previousWriter() + "/" + prevId
                            + " slot=" + (cand.component() == null ? "?" : cand.component().slotId()),
                    "components[]",
                    List.of("为开口类构件授权覆盖", "或设置 allow_patch_overwrite=true")));
            return false;
        }
        patchOccupancy.commit(cand.component(), cand.shiftedPatches(),
                cand.connectorAccess(), cand.flightOffset());
        // Accepted-output authority: soft-omit PLACE must not appear in result / semantics.
        List<BlockPatch> accepted = filterAcceptedPatches(
                cand.shiftedPatches(), cand.component(), patchOccupancy);
        if (com.formacraft.common.generation.component.util.PatchSemanticIndex.isActive()) {
            String writerId = ComponentPlanTypes.paramIdentity(cand.component());
            String hostParam = ComponentPlanTypes.getParamString(cand.component().params(), "host_id");
            String writerHost = (hostParam == null || hostParam.isBlank()) ? writerId : hostParam;
            var batchRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                    .parseSemanticRole("ROOF");
            for (BlockPatch p : accepted) {
                if (p == null) continue;
                if (!com.formacraft.common.generation.component.util.MassBooleanComposition
                        .inPackRange3(p.dx(), p.dy(), p.dz())) {
                    continue;
                }
                var op = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                        .parseWriteOp(p.action());
                com.formacraft.common.generation.component.util.PatchSemanticIndex.commitOwnership(
                        p.dx(), p.dy(), p.dz(), writerId, writerHost, batchRole, op);
            }
            com.formacraft.common.generation.component.util.PatchSemanticIndex.clearStaged();
        }
        // E0: final roof registry/surface deps follow accepted patches, not pre-trim candidates.
        if (cand.surface() != null) {
            syncRoofSurfaceFromAccepted(cand, cand.surface(), accepted);
        }
        result.addAll(accepted);
        return true;
    }

    private static void indexRoofOpeningOwner(
            Map<String, Set<BlockPos>> byOwner, String key, Set<BlockPos> cells) {
        if (byOwner == null || key == null || key.isBlank() || cells == null || cells.isEmpty()) return;
        byOwner.computeIfAbsent(key, k -> new HashSet<>()).addAll(cells);
    }

    private static Component findComponentByIdentity(List<Component> components, String identity) {
        if (components == null || identity == null || identity.isBlank()) return null;
        for (Component c : components) {
            if (c == null) continue;
            String id = ComponentPlanTypes.paramIdentity(c);
            if (identity.equals(id)) return c;
            String cid = ComponentPlanTypes.getParamString(c.params(), "component_id");
            if (identity.equals(cid)) return c;
        }
        return null;
    }

    static boolean isSoftGenerationFailure(Component c) {
        if (c == null) return false;
        // Player-required parts (月台 / steps / entrance / …) must hard-fail — never soft-skip.
        if (isUserRequiredComponent(c)) {
            return false;
        }
        String type = ComponentPlanTypes.normalizeType(c.componentType());
        if ("DECOR_DETAIL".equals(type) || type.startsWith("DECOR")) {
            return true;
        }
        // Optional interior floor plates may soft-degrade when host-clip yields nothing.
        // Exterior / moon platforms are user-required above and never reach here.
        if (c.params() != null && "plate".equalsIgnoreCase(String.valueOf(c.params().get("extrude_mode")))) {
            return !looksStructuralPlate(c);
        }
        // Porch pillars often have no native generator — keep the hall.
        // Plinth / steps are remapped or hard-fail; never soft-skip them as "accessory".
        return "STRUCTURE".equals(type) && isOptionalColumnAccessory(c);
    }

    /** Explicit player / sealed constraint — failure must surface as a capability gap. */
    static boolean isUserRequiredComponent(Component c) {
        if (c == null) return false;
        if (c.params() != null) {
            Object level = c.params().get("requirement_level");
            if (level != null && "USER_REQUIRED".equalsIgnoreCase(String.valueOf(level).trim())) {
                return true;
            }
            Object src = c.params().get("constraint_source");
            if (src != null) {
                String s = String.valueOf(src).trim();
                if ("USER_EXPLICIT".equalsIgnoreCase(s) || "USER".equalsIgnoreCase(s)
                        || "PLAYER".equalsIgnoreCase(s)) {
                    return true;
                }
            }
        }
        return looksStructuralPlate(c) || looksRequiredApproach(c);
    }

    private static boolean looksStructuralPlate(Component c) {
        String blob = identityAndFeatures(c);
        if (blob.isEmpty()) return false;
        String lower = blob.toLowerCase(Locale.ROOT);
        return blob.contains("月台") || lower.contains("yuetai") || lower.contains("moon_platform")
                || lower.contains("moon-platform") || lower.contains("forecourt")
                || lower.contains("exterior_platform") || (lower.contains("platform")
                && (lower.contains("moon") || lower.contains("front") || lower.contains("entrance")));
    }

    private static boolean looksRequiredApproach(Component c) {
        String blob = identityAndFeatures(c);
        if (blob.isEmpty()) return false;
        String lower = blob.toLowerCase(Locale.ROOT);
        return lower.contains("steps") || blob.contains("台阶") || lower.contains("stair")
                || blob.contains("台基") || lower.contains("plinth") || lower.contains("foundation")
                || blob.contains("入口") || lower.contains("entrance");
    }

    private static String identityAndFeatures(Component c) {
        StringBuilder sb = new StringBuilder();
        String id = ComponentPlanTypes.paramIdentity(c);
        if (id != null) sb.append(id).append(' ');
        if (c.features() != null) {
            for (String f : c.features()) {
                if (f != null) sb.append(f).append(' ');
            }
        }
        return sb.toString();
    }

    /** Soft-skip only column / porch posts that lack a dedicated generator. */
    private static boolean isOptionalColumnAccessory(Component c) {
        String id = ComponentPlanTypes.paramIdentity(c);
        if (id == null || id.isBlank()) return false;
        String lower = id.toLowerCase(Locale.ROOT);
        if (!(lower.contains("kouhai") || id.contains("向拝") || lower.contains("porch")
                || lower.contains("pillar") || lower.contains("column"))) {
            return false;
        }
        // Primary typology STRUCTURE carriers keep hard-fail (e.g. haiden_main).
        if (c.params() != null) {
            for (String key : List.of("typology_id", "typology", "structural_typology")) {
                Object v = c.params().get(key);
                if (v != null && !String.valueOf(v).isBlank()) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean isSitePeripheral(String normalizedType) {
        if (normalizedType == null) return false;
        return "WALL".equals(normalizedType)
                || "GATE".equals(normalizedType)
                || "GATE_STRUCTURE".equals(normalizedType)
                || "FENCE".equals(normalizedType)
                || "HEDGE".equals(normalizedType)
                || "LANDSCAPE".equals(normalizedType)
                || "PATH".equals(normalizedType)
                || "PAVING".equals(normalizedType)
                || "COURTYARD".equals(normalizedType)
                || "COURTYARD_SPACE".equals(normalizedType)
                || "DECOR_DETAIL".equals(normalizedType)
                || normalizedType.startsWith("DECOR");
    }

    /** Interior / balcony rail seeds must remain inside the host mass. */
    static boolean isHostedRailing(Component c) {
        if (c == null || c.params() == null) return false;
        if (Boolean.TRUE.equals(c.params().get("railing")) || "railing".equals(c.params().get("role"))) {
            return true;
        }
        Object placement = c.params().get("placement");
        if ("compiled_stair_guard".equals(placement) || "stair_opening".equals(placement)) {
            return true;
        }
        String id = ComponentPlanTypes.paramIdentity(c);
        if (id == null || id.isBlank()) return false;
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.contains("rail") || lower.contains("parapet") || lower.contains("护栏")
                || lower.contains("battlement") || lower.contains("guard");
    }

    /**
     * True when {@code pos} is strictly inside a MASS/STRUCTURE shell (inset by 1),
     * so garden walls / gates / ornaments do not fill the room or block the door bay.
     */
    static boolean isInsideMassInterior(
            List<Component> components,
            Map<String, Slot> slotMap,
            BlockPos pos,
            Component writer
    ) {
        if (components == null || pos == null) return false;
        String writerId = writer == null ? null : ComponentPlanTypes.paramIdentity(writer);
        for (Component mass : components) {
            if (mass == null || mass == writer) continue;
            String type = ComponentPlanTypes.normalizeType(mass.componentType());
            if (!ComponentPlanTypes.isMassType(type)
                    && !"STRUCTURE".equals(type)
                    && !"TOWER".equals(type)
                    && !type.startsWith("TOWER")) {
                continue;
            }
            if (writerId != null && writerId.equals(ComponentPlanTypes.paramIdentity(mass))) continue;
            Component framed = ComponentPlanCompiler.inSlotFrame(mass, mass.slotId(), slotMap);
            var bounds = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(framed);
            if (bounds == null) continue;
            if (bounds.width() < 3 || bounds.depth() < 3) continue;
            if (pos.getX() > bounds.minX() && pos.getX() < bounds.maxX() - 1
                    && pos.getZ() > bounds.minZ() && pos.getZ() < bounds.maxZ() - 1
                    && pos.getY() >= bounds.minY() && pos.getY() < bounds.maxY()) {
                return true;
            }
        }
        return false;
    }

    static boolean isSoftSurfaceIncomplete(String normalizedType, Component c) {
        if (normalizedType == null) return false;
        if (isOpeningSurfaceType(normalizedType) && isUserRequiredOpeningPresence(c)) {
            return false;
        }
        return "FACADE_WINDOWS".equals(normalizedType)
                || "FACADE".equals(normalizedType)
                || "FACADE_OPENING".equals(normalizedType)
                || "WINDOW".equals(normalizedType)
                || "DOOR".equals(normalizedType)
                || "GATE".equals(normalizedType)
                || "ENTRANCE".equals(normalizedType)
                || "COURTYARD_SPACE".equals(normalizedType)
                || "COURTYARD".equals(normalizedType)
                || "DECOR_DETAIL".equals(normalizedType)
                || normalizedType.startsWith("DECOR");
    }

    /**
     * Hard-fail surface incompleteness only when the player required opening
     * presence / count — not when they only named a glass material.
     */
    static boolean isUserRequiredOpeningPresence(Component c) {
        if (c == null || c.params() == null) return false;
        Object level = c.params().get("requirement_level");
        if (level != null && "USER_REQUIRED".equalsIgnoreCase(String.valueOf(level).trim())) {
            return true;
        }
        if (Boolean.TRUE.equals(c.params().get("door_presence_explicit"))
                || Boolean.TRUE.equals(c.params().get("window_presence_explicit"))
                || Boolean.TRUE.equals(c.params().get("upper_entrance_explicit"))) {
            return true;
        }
        Object sources = c.params().get("constraint_sources");
        if (sources instanceof Map<?, ?> map) {
            Object presence = map.get("opening_presence");
            if (presence != null) {
                String s = String.valueOf(presence).trim();
                if ("USER_EXPLICIT".equalsIgnoreCase(s) || "USER".equalsIgnoreCase(s)
                        || "PLAYER".equalsIgnoreCase(s)) {
                    return true;
                }
            }
        }
        // Legacy component-level USER_EXPLICIT: treat as presence unless the
        // stamp is clearly material-only (glass_block field source alone).
        Object src = c.params().get("constraint_source");
        if (src != null) {
            String s = String.valueOf(src).trim();
            if ("USER_EXPLICIT".equalsIgnoreCase(s) || "USER".equalsIgnoreCase(s)
                    || "PLAYER".equalsIgnoreCase(s)) {
                return !(sources instanceof Map<?, ?> map)
                        || !map.containsKey("glass_block")
                        || map.containsKey("opening_presence")
                        || map.containsKey("door_width")
                        || (!Boolean.TRUE.equals(c.params().get("window_material_explicit"))
                        && !Boolean.TRUE.equals(c.params().get("window_explicit")));
            }
        }
        return false;
    }

    private static boolean isOpeningSurfaceType(String normalizedType) {
        return "FACADE_WINDOWS".equals(normalizedType)
                || "FACADE_OPENING".equals(normalizedType)
                || "WINDOW".equals(normalizedType)
                || "DOOR".equals(normalizedType)
                || "GATE".equals(normalizedType)
                || "ENTRANCE".equals(normalizedType);
    }

    /**
     * After all patches commit, require bridge decks to BFS-reach both mass interiors
     * through portal clearances. Distinguishes path blocked, BFS search limit, and region scan limit.
     */
    static boolean validateBridgeWalkability(
            List<Component> components,
            List<BlockPatch> result,
            Map<String, Slot> slotMap
    ) {
        if (components == null || result == null || result.isEmpty()) {
            return true;
        }
        var occ = com.formacraft.common.generation.component.util.CirculationAnalysisContext.occupancy();
        if (occ == null) {
            occ = com.formacraft.common.generation.component.util.BridgeWalkability.occupancyFromPatches(result);
        }
        Vec3i zero = new Vec3i(0, 0, 0);
        for (Component plate : components) {
            if (plate == null || plate.params() == null) {
                continue;
            }
            if (!com.formacraft.common.generation.component.util.HostedPlateOccupancy.isBridgePlate(plate.params())) {
                continue;
            }
            String hostId = ComponentPlanTypes.getParamString(plate.params(), "host_id", "hostId");
            String targetId = ComponentPlanTypes.getParamString(plate.params(), "target_host_id", "targetHostId");
            var host = HostedPlateDesignValidator.findBridgeEndpoint(hostId, components);
            var target = HostedPlateDesignValidator.findBridgeEndpoint(targetId, components);
            if (host.isEmpty() || target.isEmpty()) {
                continue;
            }
            Vec3i plateOff = ComponentPlanCompiler.slotAnchorOrZero(slotMap, plate.slotId(), zero);
            Vec3i hostOff = ComponentPlanCompiler.slotAnchorOrZero(slotMap, host.get().slotId(), zero);
            Vec3i targetOff = ComponentPlanCompiler.slotAnchorOrZero(slotMap, target.get().slotId(), zero);
            int worldY = plate.relativePosition().y() + plateOff.y();
            String hostIdKey = hostId;
            String targetIdKey = targetId;
            var hostReceivers = new ArrayList<Vec3i>();
            var targetReceivers = new ArrayList<Vec3i>();
            for (Component other : components) {
                if (other == null || other.params() == null || other == plate) continue;
                String otherHost = ComponentPlanTypes.getParamString(other.params(), "host_id", "hostId");
                if (otherHost == null) continue;
                Vec3i otherOff = ComponentPlanCompiler.slotAnchorOrZero(slotMap, other.slotId(), zero);
                if (otherHost.equals(hostIdKey)) {
                    hostReceivers.addAll(com.formacraft.common.generation.component.util.BridgeWalkability
                            .receivingDeckGoals(occ, other, otherOff, worldY));
                }
                if (otherHost.equals(targetIdKey)) {
                    targetReceivers.addAll(com.formacraft.common.generation.component.util.BridgeWalkability
                            .receivingDeckGoals(occ, other, otherOff, worldY));
                }
            }
            var outcome = com.formacraft.common.generation.component.util.BridgeWalkability.evaluateBridgeDetailed(
                    occ, plate, plateOff, host.get(), hostOff, target.get(), targetOff,
                    hostReceivers, targetReceivers);
            var reach = outcome.reach();
            String precisionNote = ", precision=" + outcome.precision();
            if (reach == com.formacraft.common.generation.component.util.BridgeWalkability.BridgeReach.CONNECTED) {
                continue;
            }
            if (reach == com.formacraft.common.generation.component.util.BridgeWalkability.BridgeReach.REGION_SCAN_LIMIT) {
                String massId = outcome.limitedMassId() == null ? "unknown" : outcome.limitedMassId();
                AssemblyCompileDiagnostics.set(new CapabilityGap(
                        "E_CIRCULATION_REGION_SCAN_LIMIT",
                        "Storey region scan exceeds budget (component_id=" + massId
                                + ", storeyY=" + outcome.storeyY()
                                + ", area=" + outcome.areaCells()
                                + ", max=" + com.formacraft.common.generation.component.util.StoreyWalkRegions.MAX_CELLS
                                + precisionNote + ")",
                        "components[]",
                        List.of("Reduce mass footprint or split the building.",
                                "This is not a proof that the bridge path is blocked — scan stopped by budget.")));
                return false;
            }
            if (reach == com.formacraft.common.generation.component.util.BridgeWalkability.BridgeReach.SEARCH_LIMIT) {
                AssemblyCompileDiagnostics.set(new CapabilityGap(
                        "E_WALKABILITY_SEARCH_LIMIT",
                        "Bridge walkability search exhausted its budget before proving a path (host_id="
                                + hostId + ", target_host_id=" + targetId + precisionNote + ")",
                        "components[]",
                        List.of("Shorten the bridge span or simplify circulation.",
                                "This is not a proof that no path exists — only that search stopped early.",
                                "precision=BLOCKSTATE is registry-refined profiles, not VoxelShape collision.")));
                return false;
            }
            AssemblyCompileDiagnostics.set(new CapabilityGap(
                    "E_BRIDGE_PATH_BLOCKED",
                    "Bridge cannot walk from deck into both interiors (host_id=" + hostId
                            + ", target_host_id=" + targetId + precisionNote + ")",
                    "components[]",
                    List.of("Carve portals through wall_thickness at both contact faces.",
                            "Ensure bridge Y has solid floors and 2-high clearance into both masses.",
                            "precision=BLOCKSTATE is registry-refined profiles, not VoxelShape collision.")));
            var deckLocal = com.formacraft.common.generation.component.util.BridgeWalkability.deckFloorCell(plate);
            Vec3i deckWorld = null;
            if (deckLocal != null) {
                deckWorld = new Vec3i(deckLocal.x() + plateOff.x(), deckLocal.y() + plateOff.y(), deckLocal.z() + plateOff.z());
            }
            if (deckWorld != null) {
                FormacraftMod.LOGGER.warn("Bridge blocked: deck={} floor={} head1={} head2={} host={} target={}", deckWorld,
                        occ.profileAt(deckWorld), occ.profileAt(new Vec3i(deckWorld.x(), deckWorld.y()+1, deckWorld.z())),
                        occ.profileAt(new Vec3i(deckWorld.x(), deckWorld.y()+2, deckWorld.z())),
                        com.formacraft.common.generation.component.util.BridgeWalkability.storeyGoalsPreferringInterior(occ, host.get(), deckWorld.y()-hostOff.y(), hostOff),
                        com.formacraft.common.generation.component.util.BridgeWalkability.storeyGoalsPreferringInterior(occ, target.get(), deckWorld.y()-targetOff.y(), targetOff));
            }
            return false;
        }
        return true;
    }


    static int compilationPriority(Component c) {
        if (c == null) return 6;
        if (com.formacraft.server.generation.component.impl.StraightStairComponentGenerator.accepts(c)
                || com.formacraft.server.generation.component.impl.AssemblyPatchGenerator.hasCirculation(c)) return 7;
        String type = ComponentPlanTypes.normalizeType(c.componentType());
        // Hosted dormer masses need the emitted roof skin before resolving their wall bottom.
        if (ComponentSatelliteAligner.isDormer(c)
                && ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId") != null) return 3;
        if ("MASS_SECONDARY".equals(type) && c.params() != null
                && "plate".equalsIgnoreCase(String.valueOf(c.params().get("extrude_mode")))) return 1;
        if (ComponentPlanTypes.isMassType(type) || "TOWER".equals(type) || "MASS_ANCILLARY".equals(type)) return 0;
        if (isStructureFloorType(type)) return 1;
        switch (type) {
            case "ROOF", "ROOF_STRUCTURE" -> {
                return 2;
            }
            case "FACADE" -> {
                return 3;
            }
            case "ENTRANCE", "DOOR" -> {
                return 4;
            }
            case "FACADE_WINDOWS", "FACADE_OPENING", "WINDOW" -> {
                return 5;
            }
        }
        return 6;
    }

    private static boolean isStructureFloorType(String type) {
        return ComponentPlanTypes.isStructureFloorType(type);
    }

    private static void logComponentPatchCount(String normalizedType, Component c, int patchCount) {
        FormacraftMod.LOGGER.info(
                "ComponentPlanCompiler: {} -> {} patches{}",
                normalizedType,
                patchCount,
                componentPatchDiagSuffix(normalizedType, c));
    }

    private static String componentPatchDiagSuffix(String normalizedType, Component c) {
        Dimensions d = c != null ? c.dimensions() : null;
        String dims = formatDimensions(d);
        if (!"FACADE_WINDOWS".equals(normalizedType)) {
            return dims.isEmpty() ? "" : " " + dims;
        }
        Map<String, Object> params = c != null ? c.params() : null;
        String aspect = ComponentPlanTypes.paramString(params, "window_aspect", "windowAspect");
        String rhythm = ComponentPlanTypes.paramString(params, "rhythm_preset", "rhythmPreset");
        if (rhythm == null) {
            rhythm = ComponentPlanTypes.paramString(params, "rhythm");
        }
        StringBuilder sb = new StringBuilder();
        if (!dims.isEmpty()) {
            sb.append(' ').append(dims);
        }
        if (aspect != null) {
            sb.append(" aspect=").append(aspect);
        }
        if (rhythm != null) {
            sb.append(" rhythm=").append(rhythm);
        }
        return sb.toString();
    }

    private static String formatDimensions(Dimensions d) {
        if (d == null) {
            return "";
        }
        return String.format(Locale.ROOT, "dims=%dx%dx%d", d.width(), d.depth(), d.height());
    }


    record RoofOccluder(ComponentFootprintUtil.Bounds bounds,
            com.formacraft.common.generation.component.util.ResolvedFootprint footprint) {}

    static List<RoofOccluder> roofOccluders(Component roof, List<Component> components, Map<String, Slot> slotMap) {
        String host = ComponentPlanTypes.getParamString(roof.params(), "host_id");
        if (host == null) return List.of();
        // Parent/sibling stacked masses share the roof host's building tree; their envelope
        // AABB (often inflated by total_height) must not erase a child-hosted flat roof.
        // Same-host TOWER volumes still occlude so turrets can punch the deck.
        return components.stream().filter(c -> {
                    // The dormer is emitted after this skin and needs it as its support surface.
                    String roofId = ComponentPlanTypes.getParamString(roof.params(), "component_id");
                    if (ComponentSatelliteAligner.isDormer(c) && roofId != null
                            && roofId.equals(ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId"))
                            && ComponentPlanTypes.slotKey(roof).equals(ComponentPlanTypes.slotKey(c))) return false;
                    if (!com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(c)) {
                        return false;
                    }
                    boolean tower = "TOWER".equalsIgnoreCase(c.componentType());
                    if (roofHostOwnedByOccupancy(host, c, components) && !tower) {
                        return false;
                    }
                    String attachedTo = ComponentPlanTypes.getParamString(c.params(), "host_id");
                    return !host.equals(attachedTo) || tower;
                })
                .map(c -> ComponentPlanCompiler.inSlotFrame(c, roof.slotId(), slotMap))
                .map(c -> new RoofOccluder(ComponentFootprintUtil.bounds(c),
                        com.formacraft.common.generation.component.util.ResolvedBuildingGeometry.resolve(c).footprint())).toList();
    }

    /**
     * D0/D5 Production courtyard gate: per-band OPEN_TO_SKY clip + capability hard denies
     * on the same roof patch list <em>before</em> PatchOccupancyIndex propose/commit.
     * Uses generation's bound omit cells for roof-scoped coverage exemptions.
     * No separate eave transaction; no ungated {@code extendFromExistingRoof}.
     * No host-global opening or capability fallback.
     */
    static void applyCourtyardEaveGate(
            Component roof,
            List<BlockPatch> shiftedPatches,
            BlockPos flightOffset,
            com.formacraft.common.generation.component.util.RoofExposedSurface.Region region,
            Set<Long> omitEmit,
            int supportY,
            Set<BlockPos> authorizedRoofOpenings,
            Map<String, Set<BlockPos>> authorizedRoofOpeningsByOwner
    ) {
        applyCourtyardEaveGate(roof,shiftedPatches,flightOffset,region,omitEmit,supportY,
                authorizedRoofOpenings,authorizedRoofOpeningsByOwner,List.of(),Map.of());
    }

    private static void applyCourtyardEaveGate(
            Component roof, List<BlockPatch> shiftedPatches, BlockPos flightOffset,
            com.formacraft.common.generation.component.util.RoofExposedSurface.Region region,
            Set<Long> omitEmit, int supportY, Set<BlockPos> authorizedRoofOpenings,
            Map<String, Set<BlockPos>> authorizedRoofOpeningsByOwner,
            List<Component> components, Map<String,Slot> slots
    ) {
        if (roof == null || shiftedPatches == null) return;
        BlockPos offset = flightOffset == null ? BlockPos.ORIGIN : flightOffset;
        String host = com.formacraft.common.generation.component.util.RoofHostBinding.hostIdOf(roof);
        var foreign = components.stream().filter(c ->
                com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(c)
                        && !roofHostOwnedByOccupancy(host,c,components)).toList();
        var beforeEave = com.formacraft.common.generation.component.util.RoofCompositionAudit.capturesFinalState()
                ? List.copyOf(shiftedPatches) : List.<BlockPatch>of();
        var eaveGap = RoofFoundationEmitSupport.constrainActualEaves(
                roof,region,shiftedPatches,foreign,slots);
        if (eaveGap.isPresent()) { AssemblyCompileDiagnostics.set(eaveGap.get()); return; }
        com.formacraft.common.generation.component.util.RoofCompositionAudit.recordClip(
                ComponentPlanTypes.paramIdentity(roof),host,region == null ? "" : region.regionId(),
                "actual_xyz_eaves",beforeEave,shiftedPatches);
        var cached = com.formacraft.common.generation.component.util.CourtyardRoofAudit
                .getCache(com.formacraft.common.generation.component.util.RoofHostBinding.hostIdOf(roof));
        // The generation binding supplies region and elevation. Never reconstruct
        // them from patch Y, or fall back to other bands on the same host.
        if (region != null && cached != null && cached.domain() != null && supportY != Integer.MIN_VALUE) {
            var domain = cached.domain();
            int elevation = supportY + offset.getY();
            var bands = domain.bands().stream().filter(b -> b != null
                    && b.regionId().equals(region.regionId()) && b.elevationY() == elevation).toList();
            // Capability findings are scoped to the same binding and this roof's
            // overhang. A different roof/band's auto-cap denial is not authority.
            if (bands.size() == 1) {
                var band = bands.getFirst();
                var scoped = new com.formacraft.common.generation.component.util.CourtyardRoofDomain.Analysis(
                        region.hostId(), domain.completeness(), band.coverableCells(), band.outerBoundary(),
                        List.of(), bands, band.openToSkyCells(), band.courtyardCells(), band.recessCells(),
                        domain.planOrigin(), "bound roof=" + ComponentPlanTypes.paramIdentity(roof));
                var capability = com.formacraft.common.generation.component.util.CourtyardEaveCapability.evaluate(
                        scoped, com.formacraft.common.generation.component.util.CourtyardRoofBoundary.extract(scoped),
                        Map.of(), foreign, slots, Math.max(0, ComponentParamParsers.intParam(roof.params(),
                                ComponentParamParsers.keysFor("overhang"))));
                var constrained = com.formacraft.common.generation.component.util.CourtyardEaveEmit
                        .constrainExistingRoof(shiftedPatches, capability, scoped,
                                region.regionId(), elevation);
                com.formacraft.common.generation.component.util.RoofCompositionAudit.recordClip(
                        ComponentPlanTypes.paramIdentity(roof),host,region.regionId(),
                        "bound_courtyard",shiftedPatches,constrained);
                shiftedPatches.clear();
                shiftedPatches.addAll(constrained);
            }
        }
        // Same exact omit evidence as generation/clipOpenSky, in emit coordinates.
        // No host-wide sky union, no authority inferred from removed patches.
        int attachY = (roof.relativePosition() == null ? 0 : roof.relativePosition().y())
                + offset.getY();
        Set<BlockPos> skyAuthority = new LinkedHashSet<>();
        for (long xz : omitEmit == null ? Set.<Long>of() : omitEmit) {
            int x = com.formacraft.common.generation.component.util.MassBooleanComposition.unpackX(xz);
            int z = com.formacraft.common.generation.component.util.MassBooleanComposition.unpackZ(xz);
            skyAuthority.add(new BlockPos(x, attachY, z).add(offset.getX(), 0, offset.getZ()));
        }
        if (authorizedRoofOpeningsByOwner != null) {
            indexRoofOpeningOwner(authorizedRoofOpeningsByOwner,
                    FlatRoofCoverageValidator.roofOpeningKey(ComponentPlanTypes.paramIdentity(roof)), skyAuthority);
        }
    }

    private static void trimCollidingRoofOverhang(Component roof, List<Component> components, Map<String, Slot> slotMap, BlockPos offset,
                                                  PatchOccupancyIndex occupancy, List<BlockPatch> patches,
                                                  List<FlatRoofCoverageValidator.Roof> flatRoofs) {
        String host = ComponentPlanTypes.getParamString(roof.params(), "host_id");
        if (host == null) return;
        Component body = components.stream().filter(c -> host.equals(ComponentPlanTypes.getParamString(c.params(), "component_id")))
                .findFirst().orElse(null);
        if (body == null || !java.util.Objects.equals(body.slotId(), roof.slotId())) return;
        int before = patches.size();
        List<com.formacraft.common.generation.component.util.MultiTierRoofContract.ResolvedPenetrationDomain> penDomains =
                new java.util.ArrayList<>();
        Set<String> penHostIdSet = new java.util.HashSet<>();
        try {
            var tSpec = com.formacraft.common.generation.component.util.MultiTierRoofContract.parse(roof.params());
            for (String uhId : tSpec.upperHostIds()) {
                penHostIdSet.add(uhId);
                Component upperHost = components.stream()
                        .filter(c -> com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(c)
                                && uhId.equals(ComponentPlanTypes.getParamString(c.params(), "component_id")))
                        .findFirst().orElse(null);
                if (upperHost != null) {
                    Component framedUpper = ComponentPlanCompiler.inSlotFrame(upperHost, roof.slotId(), slotMap);
                    var b = ComponentFootprintUtil.bounds(framedUpper);
                    if (b != null) {
                        penDomains.add(com.formacraft.common.generation.component.util.MultiTierRoofContract.ResolvedPenetrationDomain
                                .fromHostComponent(uhId, framedUpper,
                                        b.minX(), b.minY(), b.minZ(),
                                        b.maxX() - b.minX(), b.maxY() - b.minY(), b.maxZ() - b.minZ()));
                    }
                }
            }
        } catch (Exception ignored) {}
        // Exclude penetrating upper hosts from generic AABB/footprint foreignBodies because penDomains
        // already applies the exact post-CSG 3D penetration domain (preserving CSG-subtracted voids!).
        List<Component> nonPenComponents = penHostIdSet.isEmpty() ? components : components.stream()
                .filter(c -> !penHostIdSet.contains(ComponentPlanTypes.getParamString(c.params(), "component_id")))
                .toList();
        var foreignBodies = roofOccluders(roof, nonPenComponents, slotMap);
        var hostOrigin = ComponentPlanCompiler.resolveMassOrigin(body);
        var hostDims = body.dimensions();
        patches.removeIf(p -> {
            if (p == null) return false;
            int x = p.dx() - offset.getX(), y = p.dy() - offset.getY(), z = p.dz() - offset.getZ();
            boolean inHostCore = hostOrigin != null && hostDims != null
                    && x >= hostOrigin.x() && x < hostOrigin.x() + Math.max(1, hostDims.width())
                    && z >= hostOrigin.z() && z < hostOrigin.z() + Math.max(1, hostDims.depth());
            var existing = occupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
            boolean foreignSolid = existing != null && existing.owner() != null
                    && !roofHostOwnedByOccupancy(host, existing.owner(), components);
            // Phase 01.9 Task B: flat roofs may keep host-core cells on the attach plane when
            // resealing foreign MASS/TOWER (oct20 link_corridor). Never keep against a foreign
            // ROOF — pitched pavilion/corridor eaves must still trim to avoid E_PATCH_CONFLICT.
            int roofAttachY = roof.relativePosition() == null ? Integer.MIN_VALUE : roof.relativePosition().y();
            boolean onAttachPlane = y == roofAttachY;
            boolean flatAuthored = isAuthoredFlatRoof(roof, flatRoofs);
            if (inHostCore && onAttachPlane && flatAuthored) {
                if (foreignSolid) {
                    String pt = existing.writerType() == null ? "" : existing.writerType();
                    if (pt.startsWith("MASS") || "TOWER".equals(pt)) {
                        return false; // keep → compound roof-mass reseal
                    }
                    return true; // yield to foreign ROOF / other solids
                }
                return false;
            }
            for (var pd : penDomains) {
                if (pd.containsVoxel(x, y, z)) {
                    return true;
                }
            }
            if (inHostCore && !foreignSolid) return false;
            if (foreignSolid) return true;
            // True eaves (outside host footprint) may still yield to a neighbour volume.
            for (var other : foreignBodies) {
                var b = other.bounds();
                if (b != null && x >= b.minX() && x < b.maxX() && y >= b.minY() && y < b.maxY()
                        && z >= b.minZ() && z < b.maxZ()
                        && other.footprint().contains(x - b.minX(), z - b.minZ())) {
                    return true;
                }
            }
            return false;
        });
        if (before != patches.size()) AssemblyCompileDiagnostics.addSoftWarning("ROOF_OVERHANG_TRIMMED",
                "屋檐已避让相邻建筑，跳过 " + (before - patches.size()) + " 条操作", roof.componentType(), ComponentPlanTypes.paramIdentity(roof));
    }

    /**
     * True when occupancy/occluder owner is the roof host, an ancestor on the host_id chain,
     * or a mass that nests that host as a ResolvedMassPart.
     * Sibling masses that only share building_id stay foreign so a lower roof yields to an
     * upper terrace volume in the same compound.
     */
    /**
     * Register building volumes for a mass body. CSG hosts use post-boolean voxel bounds
     * (Phase 02.2.1 Task C / P0-03) — subtract children are never solid volumes.
     */
    private static void registerMassBuildingVolumes(
            LlmPlan plan,
            Component c,
            String slotKey,
            Vec3i slotAnchor,
            List<PostProcessContext.BuildingVolume> buildingVolumes
    ) {
        if (c == null || buildingVolumes == null) return;
        Vec3i offset = slotAnchor == null ? new Vec3i(0, 0, 0) : slotAnchor;
        String componentId = ComponentPlanTypes.getParamString(c.params(), "component_id");
        String buildingId = ComponentPlanTypes.getParamString(c.params(), "building_id");
        if (buildingId == null || buildingId.isBlank()) {
            buildingId = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
        }
        boolean lightingAllowed = !com.formacraft.common.style.ExplicitDesignPolicy
                .noComplexDecor(plan, c.params())
                && com.formacraft.common.style.AestheticPassHints
                .resolve(plan, c.params()).lightingStyle()
                != com.formacraft.common.style.AestheticPassHints.LightingStyle.NONE;

        if (com.formacraft.common.generation.component.util.MassBooleanComposition.needsCsg(c)) {
            try {
                // Prefer parse-once domain from BuildingGeometryContext (Phase 02.3.1 Task B).
                var csg = com.formacraft.common.generation.component.util.BuildingGeometryContext
                        .domainOrCompose(c);
                if (csg.isEmpty()) {
                    // Legal empty solid — no volume for floor/atrium fill (P0-03).
                    return;
                }
                var b = csg.bounds();
                // Envelope-local CSG bounds + host min-corner origin + slot.
                // BuildingVolume AABB is coarse filter only — occupancy is domain.contains.
                Vec3i origin = com.formacraft.common.generation.component.util
                        .ComponentFootprintUtil.resolveMinCornerOrigin(c);
                if (origin == null) origin = c.relativePosition() == null
                        ? new Vec3i(0, 0, 0) : c.relativePosition();
                var shifted = new ComponentFootprintUtil.Bounds(
                        b.minX() + origin.x() + offset.x(),
                        b.minY() + origin.y() + offset.y(),
                        b.minZ() + origin.z() + offset.z(),
                        b.maxX() + origin.x() + offset.x(),
                        b.maxY() + origin.y() + offset.y(),
                        b.maxZ() + origin.z() + offset.z());
                if (shifted.width() <= 0 || shifted.depth() <= 0 || shifted.height() <= 0) {
                    return;
                }
                int floorHeight = com.formacraft.common.generation.component.util.ComponentFloorCorniceDecorator
                        .resolveFloorHeight(plan, c, shifted.height());
                Vec3i domainOrigin = new Vec3i(
                        origin.x() + offset.x(),
                        origin.y() + offset.y(),
                        origin.z() + offset.z());
                Set<Long> protectedVoids = new java.util.LinkedHashSet<>(
                        com.formacraft.common.generation.component.util
                                .MassBooleanComposition.protectedVoidKeys(c));
                for (var v : csg.carveVoids()) {
                    if (com.formacraft.common.generation.component.util.MassBooleanComposition
                            .inPackRange3(v.x(), v.y(), v.z())) {
                        protectedVoids.add(com.formacraft.common.generation.component.util
                                .MassBooleanComposition.pack3(v.x(), v.y(), v.z()));
                    }
                }
                buildingVolumes.add(new PostProcessContext.BuildingVolume(
                        slotKey, shifted, floorHeight, componentId, buildingId, lightingAllowed,
                        csg, domainOrigin, protectedVoids));
            } catch (IllegalArgumentException ex) {
                FormacraftMod.LOGGER.debug(
                        "ComponentEmitPass: skip CSG building volume for {}: {}",
                        componentId, ex.getMessage());
            }
            return;
        }

        // Non-CSG: domain from actual ResolvedMassPart UNION (stepped-accurate), not host footprint extrude.
        try {
            var parts = com.formacraft.common.generation.component.util.ResolvedMassPart.resolve(c);
            com.formacraft.common.generation.component.util.MassBooleanComposition.CsgResult domain = null;
            var solid = com.formacraft.common.generation.component.util.ResolvedMassPart.solidParts(parts);
            // Skip syntheticEnvelope host row when nested masses[] define the authored solid (02.3.3.1).
            if (parts.size() >= 2 && solid.size() >= 1) {
                var csgParts = com.formacraft.common.generation.component.util.MassBooleanComposition
                        .partsFromResolved(solid);
                domain = com.formacraft.common.generation.component.util.MassBooleanComposition
                        .compose(csgParts, componentId);
            } else {
                var dims = c.dimensions();
                int w = dims == null ? 1 : Math.max(1, dims.width());
                int d = dims == null ? 1 : Math.max(1, dims.depth());
                int h = dims == null ? 1 : Math.max(1, dims.height());
                var footprint = com.formacraft.common.generation.component.util.ResolvedFootprint.resolve(c, w, d);
                domain = com.formacraft.common.generation.component.util.MassBooleanComposition
                        .domainFromFootprint(footprint, h, componentId);
            }
            Vec3i origin = com.formacraft.common.generation.component.util
                    .ComponentFootprintUtil.resolveMinCornerOrigin(c);
            if (origin == null) origin = c.relativePosition() == null
                    ? new Vec3i(0, 0, 0) : c.relativePosition();
            ComponentFootprintUtil.Bounds shifted;
            if (domain != null && !domain.isEmpty()) {
                var b = domain.bounds();
                shifted = new ComponentFootprintUtil.Bounds(
                        b.minX() + origin.x() + offset.x(),
                        b.minY() + origin.y() + offset.y(),
                        b.minZ() + origin.z() + offset.z(),
                        b.maxX() + origin.x() + offset.x(),
                        b.maxY() + origin.y() + offset.y(),
                        b.maxZ() + origin.z() + offset.z());
            } else {
                var dims = c.dimensions();
                int w = dims == null ? 1 : Math.max(1, dims.width());
                int d = dims == null ? 1 : Math.max(1, dims.depth());
                int h = dims == null ? 1 : Math.max(1, dims.height());
                shifted = new ComponentFootprintUtil.Bounds(
                        origin.x() + offset.x(), origin.y() + offset.y(), origin.z() + offset.z(),
                        origin.x() + offset.x() + w, origin.y() + offset.y() + h, origin.z() + offset.z() + d);
            }
            if (shifted.width() <= 0 || shifted.depth() <= 0 || shifted.height() <= 0) {
                return;
            }
            int floorHeight = com.formacraft.common.generation.component.util.ComponentFloorCorniceDecorator
                    .resolveFloorHeight(plan, c, shifted.height());
            Vec3i domainOrigin = new Vec3i(
                    origin.x() + offset.x(),
                    origin.y() + offset.y(),
                    origin.z() + offset.z());
            Set<Long> protectedVoids = new java.util.LinkedHashSet<>(
                    com.formacraft.common.generation.component.util.MassBooleanComposition.protectedVoidKeys(c));
            if (domain != null) {
                for (var v : domain.carveVoids()) {
                    if (com.formacraft.common.generation.component.util.MassBooleanComposition
                            .inPackRange3(v.x(), v.y(), v.z())) {
                        protectedVoids.add(com.formacraft.common.generation.component.util.MassBooleanComposition
                                .pack3(v.x(), v.y(), v.z()));
                    }
                }
            }
            buildingVolumes.add(new PostProcessContext.BuildingVolume(
                    slotKey, shifted, floorHeight, componentId, buildingId, lightingAllowed,
                    domain == null || domain.isEmpty() ? null : domain, domainOrigin, protectedVoids));
        } catch (IllegalArgumentException ex) {
            FormacraftMod.LOGGER.debug(
                    "ComponentEmitPass: non-CSG domain fallback for {}: {}",
                    componentId, ex.getMessage());
            for (var part : com.formacraft.common.generation.component.util.ResolvedMassPart.resolve(c)) {
                var bounds = part.bounds();
                var shifted = new ComponentFootprintUtil.Bounds(
                        bounds.minX() + offset.x(), bounds.minY() + offset.y(),
                        bounds.minZ() + offset.z(), bounds.maxX() + offset.x(),
                        bounds.maxY() + offset.y(), bounds.maxZ() + offset.z());
                int floorHeight = com.formacraft.common.generation.component.util.ComponentFloorCorniceDecorator
                        .resolveFloorHeight(plan, c, shifted.height());
                buildingVolumes.add(new PostProcessContext.BuildingVolume(
                        slotKey, shifted, floorHeight, componentId, buildingId, lightingAllowed));
            }
        }
    }

    /** True when this roof was registered as an authored flat roof for coverage validation. */
    private static boolean isAuthoredFlatRoof(Component roof, List<FlatRoofCoverageValidator.Roof> flatRoofs) {
        if (roof == null || flatRoofs == null || flatRoofs.isEmpty()) return false;
        String id = ComponentPlanTypes.paramIdentity(roof);
        String host = ComponentPlanTypes.getParamString(roof.params(), "host_id");
        for (FlatRoofCoverageValidator.Roof fr : flatRoofs) {
            if (fr == null) continue;
            if (id != null && id.equals(fr.source())) return true;
            if (host != null && host.equals(fr.host())
                    && (fr.part() == null || fr.part().isBlank()
                    || id != null && id.equals(fr.part()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean roofHostOwnedByOccupancy(String roofHostId, Component owner, List<Component> components) {
        if (roofHostId == null || owner == null || owner.params() == null) return false;
        String ownerId = ComponentPlanTypes.getParamString(owner.params(), "component_id");
        String ownerHost = ComponentPlanTypes.getParamString(owner.params(), "host_id");
        if (roofHostId.equals(ownerId) || roofHostId.equals(ownerHost)) return true;
        Component roofHost = null;
        for (Component c : components) {
            if (c == null || c.params() == null) continue;
            if (!roofHostId.equals(ComponentPlanTypes.getParamString(c.params(), "component_id"))) continue;
            roofHost = c;
            break;
        }
        if (roofHost != null) {
            String parent = ComponentPlanTypes.getParamString(roofHost.params(), "host_id");
            if (ownerId != null && ownerId.equals(parent)) return true;
            // Walk host_id ancestors so multi-hop stacks still own the child roof.
            String walk = parent;
            for (int i = 0; i < components.size() && walk != null; i++) {
                if (walk.equals(ownerId)) return true;
                String next = null;
                for (Component c : components) {
                    if (c == null || c.params() == null) continue;
                    if (!walk.equals(ComponentPlanTypes.getParamString(c.params(), "component_id"))) continue;
                    next = ComponentPlanTypes.getParamString(c.params(), "host_id");
                    break;
                }
                walk = next;
            }
        }
        for (var part : com.formacraft.common.generation.component.util.ResolvedMassPart.resolve(owner)) {
            if (roofHostId.equals(part.partId())) return true;
        }
        return false;
    }

    static String geometryConstraintCode(String message) {
        if (message == null) return "E_COMPONENT_GENERATION_FAILED";
        if (message.startsWith("E_ENTRANCE_DOOR_WIDTH")) return "E_ENTRANCE_DOOR_WIDTH";
        if (message.startsWith("E_WINDOW_COUNT_UNFIT")) return "E_WINDOW_COUNT_UNFIT";
        if (message.startsWith("E_FACADE_SCOPE_INVALID")) return "E_FACADE_SCOPE_INVALID";
        if (message.startsWith("E_ROOF_PARAMETER_UNSUPPORTED")) return "E_ROOF_PARAMETER_UNSUPPORTED";
        if (message.startsWith("E_ROOF_THICKNESS_UNSUPPORTED")) return "E_ROOF_THICKNESS_UNSUPPORTED";
        if (message.startsWith("E_ROOF_PROTECTION_COORDINATE")) return "E_ROOF_PROTECTION_COORDINATE";
        if (message.startsWith("E_ROOF_GEOMETRY_INVALID")) return "E_ROOF_GEOMETRY_INVALID";
        if (message.startsWith("E_ROOF_GEOMETRY_CONFLICT")) return "E_ROOF_GEOMETRY_CONFLICT";
        if (message.startsWith("E_COURTYARD_RATIO_INVALID")) return "E_COURTYARD_RATIO_INVALID";
        if (message.startsWith("E_WALL_THICKNESS_INVALID")) return "E_WALL_THICKNESS_INVALID";
        if (message.startsWith("E_COURTYARD_GEOMETRY_CONFLICT")) return "E_COURTYARD_GEOMETRY_CONFLICT";
        if (message.startsWith("E_WALL_THICKNESS_UNFIT")) return "E_WALL_THICKNESS_UNFIT";
        if (message.startsWith("E_PLAN_PATTERN_UNFIT")) return "E_PLAN_PATTERN_UNFIT";
        if (message.startsWith("E_PLAN_PATTERN_UNSUPPORTED")) return "E_PLAN_PATTERN_UNSUPPORTED";
        if (message.startsWith("E_FOOTPRINT_SHAPE_UNSUPPORTED")) return "E_FOOTPRINT_SHAPE_UNSUPPORTED";
        if (message.startsWith("E_PRIMITIVE_SHAPE_UNSUPPORTED")) return "E_PRIMITIVE_SHAPE_UNSUPPORTED";
        if (message.startsWith("E_PRIMITIVE_CSG_OP_UNSUPPORTED")) return "E_PRIMITIVE_CSG_OP_UNSUPPORTED";
        if (message.startsWith("E_PRIMITIVE_CSG_INVALID")) return "E_PRIMITIVE_CSG_INVALID";
        if (message.startsWith("E_PRIMITIVE_GEOMETRY_INVALID")) return "E_PRIMITIVE_GEOMETRY_INVALID";
        if (message.startsWith("E_PRIMITIVE_EXTRUDE_MODE_UNSUPPORTED")) return "E_PRIMITIVE_EXTRUDE_MODE_UNSUPPORTED";
        if (message.startsWith("E_FOOTPRINT_COMBINATION_UNSUPPORTED")) return "E_FOOTPRINT_COMBINATION_UNSUPPORTED";
        if (message.startsWith("E_PLATE_ROLE_UNSUPPORTED")) return "E_PLATE_ROLE_UNSUPPORTED";
        if (message.startsWith("E_HOST_GEOMETRY_MISSING")) return "E_HOST_GEOMETRY_MISSING";
        if (message.startsWith("E_HOST_ID_UNRESOLVED")) return "E_HOST_ID_UNRESOLVED";
        if (message.startsWith("E_HOSTED_PLATE_LEVEL_CONFLICT")) return "E_HOSTED_PLATE_LEVEL_CONFLICT";
        if (message.startsWith("E_DUPLICATE_COMPONENT_ID")) return "E_DUPLICATE_COMPONENT_ID";
        if (message.startsWith("E_TARGET_HOST_ID_REQUIRED")) return "E_TARGET_HOST_ID_REQUIRED";
        if (message.startsWith("E_TARGET_HOST_ID_UNRESOLVED")) return "E_TARGET_HOST_ID_UNRESOLVED";
        if (message.startsWith("E_BRIDGE_ENDPOINT_NO_CONTACT")) return "E_BRIDGE_ENDPOINT_NO_CONTACT";
        if (message.startsWith("E_CONNECTION_LEVEL_MISMATCH")) return "E_CONNECTION_LEVEL_MISMATCH";
        if (message.startsWith("E_BRIDGE_OPENING_BLOCKED")) return "E_BRIDGE_OPENING_BLOCKED";
        if (message.startsWith("E_BRIDGE_ENDPOINT_LEVEL_MISMATCH")) return "E_BRIDGE_ENDPOINT_LEVEL_MISMATCH";
        if (message.startsWith("E_BRIDGE_LEVEL_CONFLICT")) return "E_BRIDGE_LEVEL_CONFLICT";
        if (message.startsWith("E_BRIDGE_PATH_BLOCKED")) return "E_BRIDGE_PATH_BLOCKED";
        if (message.startsWith("E_WALKABILITY_SEARCH_LIMIT")) return "E_WALKABILITY_SEARCH_LIMIT";
        if (message.startsWith("E_BUILDING_CIRCULATION_INCOMPLETE")) return "E_BUILDING_CIRCULATION_INCOMPLETE";
        if (message.startsWith("E_BUILDING_CIRCULATION_DATA_MISSING")) return "E_BUILDING_CIRCULATION_DATA_MISSING";
        if (message.startsWith("E_CIRCULATION_SCOPE_INVALID")) return "E_CIRCULATION_SCOPE_INVALID";
        if (message.startsWith("E_CIRCULATION_HOST_CYCLE")) return "E_CIRCULATION_HOST_CYCLE";
        if (message.startsWith("E_CIRCULATION_HOST_LINKS_INVALID")) return "E_CIRCULATION_HOST_LINKS_INVALID";
        if (message.startsWith("E_CIRCULATION_HOST_LINK_BLOCKED")) return "E_CIRCULATION_HOST_LINK_BLOCKED";
        if (message.startsWith("E_CIRCULATION_REGION_SCAN_LIMIT")) return "E_CIRCULATION_REGION_SCAN_LIMIT";
        return "E_COMPONENT_GENERATION_FAILED";
    }

    /**
     * Host-local style wins over plan.styleProfile so mixed compounds (residential demotion +
     * preserved stadium) can emit distinct material languages per building.
     */
    static String resolveComponentStyleProfile(LlmPlan plan, Component c) {
        return com.formacraft.common.style.EffectiveBuildingStyleResolver.resolve(plan, c);
    }

    /** Soft-warn when gable seal cannot run on a non-rectangular footprint. */
    static void maybeWarnIrregularGableSeal(Component roof, SemanticComponent semantic) {
        if (roof == null || roof.dimensions() == null) return;
        Map<String, Object> params = roof.params();
        String type = ComponentPlanTypes.getParamString(params, "roof_type", "roofType");
        if (type == null) return;
        String lower = type.trim().toLowerCase(java.util.Locale.ROOT);
        if (!Set.of("gable", "gabled", "double_gable", "xuanshan").contains(lower)) return;
        if ("false".equalsIgnoreCase(ComponentPlanTypes.getParamString(params, "gable_walls"))) return;
        int w = Math.max(1, roof.dimensions().width());
        int d = Math.max(1, roof.dimensions().depth());
        var mask = com.formacraft.common.generation.component.util.ComponentFootprintMask.from(semantic, params, w, d);
        if (mask.isFullyRectangular()) return;
        AssemblyCompileDiagnostics.addSoftWarning(
                "ROOF_GABLE_SEAL_SKIPPED",
                "不规则占地跳过矩形山墙封口：id=" + ComponentPlanTypes.paramIdentity(roof)
                        + " footprint=" + w + "x" + d
                        + " roof_type=" + type
                        + " reason=irregular_footprint_gable_unsealed",
                "ROOF",
                ComponentPlanTypes.paramIdentity(roof)
        );
    }


}
