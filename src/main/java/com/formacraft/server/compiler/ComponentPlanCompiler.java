package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;

import com.formacraft.common.compiler.postprocess.PostProcessContext;
import com.formacraft.common.compiler.postprocess.PostProcessPipeline;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.server.assembly.AssemblyCirculationConstraints;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.server.generation.GenerationCompileContext;
import com.formacraft.common.llm.NonClassicalEnrichmentGuard;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.GlobalConstraints;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.FormacraftMod;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import com.formacraft.common.terrain.TerrainStrategySampler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * ComponentPlanCompiler（组件计划编译器）
 * <p>
 * 核心职责：把 LLM 的 components[] 编译为 List<BlockPatch>
 * <p>
 * 核心原则：
 * - ❌ LLM 永远不直接 SetBlock
 * - ✅ LLM 只描述 "我想要什么构件"
 * - 🧠 Java 端负责 "怎么在 Minecraft 里实现"
 * <p>
 * 完整链路：
 * LLM JSON (components[]) → ComponentPlanCompiler → SemanticComponent → 
 * ComponentGenerator → List<BlockPatch> → Preview / Apply
 */
public final class ComponentPlanCompiler {
    public record Compilation(List<BlockPatch> patches, List<AssemblyCirculationConstraints.Flight> circulation,
                              com.formacraft.common.component.BuildingAssetCapture.Data assetUses) {
        public Compilation(List<BlockPatch> patches,List<AssemblyCirculationConstraints.Flight> circulation) {
            this(patches,circulation,com.formacraft.common.component.BuildingAssetCapture.Data.empty());
        }
        public Compilation { patches = List.copyOf(patches); circulation = List.copyOf(circulation); }
    }

    /** Explicit metadata result for preview; coordinates remain relative to the plan origin. */
    public static Compilation compileWithCirculation(LlmPlan plan, BlockPos globalAnchor, ServerWorld world,
                                                      TerrainStrategySampler terrainSampler, boolean applyTerrainAdaptation) {
        var flights = new ArrayList<AssemblyCirculationConstraints.Flight>();
        try (var capture = AssemblyCirculationConstraints.captureTo(flights::addAll);
             var assets = world == null ? com.formacraft.common.component.BuildingAssetCapture.disabled()
                     : com.formacraft.common.component.BuildingAssetCapture.open(world.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT),
                             com.formacraft.common.component.query.ComponentRetriever.viewerPlayer())) {
            var patches = compile(plan, globalAnchor, world, terrainSampler, applyTerrainAdaptation);
            return new Compilation(patches, flights, patches.isEmpty() ? com.formacraft.common.component.BuildingAssetCapture.Data.empty() : assets.data());
        }
    }

    private ComponentPlanCompiler() {}



    /**
     * 编译 LLM Plan 为 BlockPatch 列表（基础版本，不包含后处理）
     * 
     * @param plan LLM 输出的 Plan
     * @return BlockPatch 列表（相对 plan.anchor）
     */
    public static List<BlockPatch> compile(LlmPlan plan) {
        return compile(plan, null, null, null);
    }

    /**
     * 编译 LLM Plan 为 BlockPatch 列表（完整版本，包含后处理）
     * 
     * @param plan LLM 输出的 Plan
     * @param globalAnchor 全局 anchor（世界坐标，用于地形适应）
     * @param world 服务器世界（用于地形适应，可选）
     * @param terrainSampler 地形采样器（用于地形适应，可选）
     * @return BlockPatch 列表（相对 plan.anchor）
     */
    public static List<BlockPatch> compile(
            LlmPlan plan,
            BlockPos globalAnchor,
            ServerWorld world,
            TerrainStrategySampler terrainSampler
    ) {
        return compile(plan, globalAnchor, world, terrainSampler, true);
    }

    /**
     * 编译 LLM Plan 为 BlockPatch 列表（完整版本，可选择是否应用地形适应）
     */
    public static List<BlockPatch> compile(
            LlmPlan plan,
            BlockPos globalAnchor,
            ServerWorld world,
            TerrainStrategySampler terrainSampler,
            boolean applyTerrainAdaptation
    ) {
        List<BlockPatch> result = new ArrayList<>();
        List<com.formacraft.common.generation.component.util.RoofSurfaceQuery.Surface> evidenceSurfaces = List.of();
        // A4: outermost compile entry — isolate composition audit + published PairFacts.
        com.formacraft.common.generation.component.util.RoofCompositionAudit.clear();
        com.formacraft.common.generation.component.util.CourtyardRoofAudit.clear();
        com.formacraft.common.generation.component.util.RoofSurfaceRegistry.clearPairFacts();
        com.formacraft.common.generation.component.util.RoofHighLowRelation.clearAudit();
        com.formacraft.common.generation.component.util.LowerRoofToWallExecutor.clearProductionOutcomes();
        GeneralArchitecturalAttachmentExecutor.clearAudit();
        ComponentEmitPass.clearWallAbutmentIntents();

        if (plan == null) {
            FormacraftMod.LOGGER.warn("ComponentPlanCompiler: plan is null");
            return result;
        }

        AssemblyCompileDiagnostics.clear();
        try {

        var invalidRoof = com.formacraft.common.palette.dynamic.ExplicitMaterialPolicy
                .invalidAuthoredRoofId(plan.styleAttributes(), plan.components());
        if (invalidRoof.isPresent()) {
            AssemblyCompileDiagnostics.set(new CapabilityGap("E_MATERIAL_INVALID",
                    "无法解析明确指定的屋面方块：" + invalidRoof.get(), invalidRoof.get(),
                    List.of("Use a registered roof block ID and valid state properties.")));
            return List.of();
        }

        plan = com.formacraft.common.llm.parser.LlmPlanAnchorNormalizer.normalize(plan);
        // Relativized residual slot offsets (e.g. x=-8) still shift a centered footprint off the cursor.
        plan = SlotPrimaryAnchorRepair.apply(plan);
        // Preserve authoritative user intent even if LLM dropped typology markers.
        plan = RequestIntentInjector.ensure(plan, (String) null);
        // FORMAT_REPAIR validation after authoritative omissions, before helpers
        // can coerce null/NaN/fractions or overflow an expanded roof envelope.
        if(plan.components()!=null)for(var c:plan.components())
            if(c!=null && ComponentPlanTypes.isRoofType(c.componentType())
                    && !com.formacraft.common.style.ExplicitDesignPolicy.roofDisabled(c)) {
                try {com.formacraft.common.generation.component.util.RoofGeometryContract.parameters(c.params());}
                catch(com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
                    AssemblyCompileDiagnostics.set(fault.gap(c));return List.of();
                }
            }

        plan = com.formacraft.common.llm.DistinguishingFeaturesBridge.enrich(plan);
        plan = NonClassicalEnrichmentGuard.sanitize(plan);
        plan = FootprintCombinationRepair.apply(plan);
        // Hexagon pavilion tokens → native shape=hexagon (never silent octagon substitute).
        plan = FootprintShapeRemapRepair.apply(plan);
        plan = CourtyardRatioRepair.apply(plan);
        plan = WallThicknessFitRepair.apply(plan);
        plan = DuplicateComponentIdRepair.apply(plan);
        // Canonicalize host_id/hostId before any repair that reads host identity
        // (NarrowTower, floating snap, remap, etc.).
        plan = HostAliasNormalizer.apply(plan);
        if (AssemblyCompileDiagnostics.hasGap()) {
            return List.of();
        }
        plan = FloorLayoutOverflowRepair.apply(plan);
        plan = PavilionOpenFrameRepair.apply(plan);
        plan = OctagonGreenhouseRepair.apply(plan);
        // Authored window_aspect vs window_style conflicts stay hard (E_WINDOW_ASPECT_CONFLICT).
        // Soft-drop would mask DesignFidelity / facade validation contracts.
        // Non-Gothic church styles must not stay locked to gothic_cathedral_hall.
        plan = ChurchGothicMisrouteRepair.apply(plan);
        // Triumphal / multi-bay arches need through-depth ENTRANCE openings.
        plan = TriumphalArchPassageRepair.apply(plan);
        // Circular Roman cella must not stay pavilion-clamped (height 12→5) before separation.
        plan = RomanTempleProportionRepair.apply(plan);
        // Clamp garden blobs / force enclosure walls before footprint separation.
        plan = GardenCompositionRepair.apply(plan);
        // 四合院 compositional dumps → native courtyard_compound before separation can scramble halls.
        plan = SiheyuanCourtyardMisrouteRepair.apply(plan);
        // Classical-monument degrade of 大雄宝殿+配殿 → inject side halls / 月台, strip cupola decor.
        plan = TempleSideHallMisrouteRepair.apply(plan);
        // STRUCTURE plinth → FOUNDATION; approach steps → STAIR_SYSTEM (not solid pads).
        plan = StructureAccessoryRemapRepair.apply(plan);
        if (AssemblyCompileDiagnostics.hasGap()) {
            return List.of();
        }
        plan = StackedMassHostBindRepair.apply(plan);
        // Promote plan-level stepped/terrace cues onto nested-mass bodies (Phase 02.1 stack cue).
        plan = SteppedMassCueRepair.apply(plan);
        // Phase 02.2: fold peer mass_operation CSG into host masses[] before separation/emit.
        plan = MassCsgPeerFoldRepair.apply(plan);
        if (AssemblyCompileDiagnostics.hasGap()) {
            return List.of();
        }
        // --- Geometry-affecting repairs BEFORE freeze (Phase 02.3.4 A4) ---
        plan = MassFootprintSeparationRepair.apply(plan);
        plan = FloorLayoutOverflowRepair.apply(plan);
        plan = FootprintCombinationRepair.apply(plan);
        plan = CastleTowerEnrichmentRepair.apply(plan);
        plan = NarrowTowerStairRepair.apply(plan);
        plan = WallThicknessFitRepair.apply(plan);
        plan = ChurchEntranceRepair.apply(plan);
        plan = LandmarkMisrouteRepair.apply(plan);
        plan = StadiumMisrouteRepair.apply(plan);
        plan = BaroqueMansionStyleRepair.apply(plan);
        plan = DenseEavesPagodaMisrouteRepair.apply(plan);
        plan = GothicHallDimensionRepair.apply(plan);
        plan = GothicBellTowerFidelityRepair.apply(plan);
        plan = StiltShelterMisrouteRepair.apply(plan);
        plan = BridgeMisrouteRepair.apply(plan);
        plan = BridgeCompositionRepair.apply(plan);
        // Stabilize primary masses first so unhosted towers re-evaluate support after hosts move.
        plan = FloatingMassSnapRepair.apply(plan);
        plan = FloatingTowerSnapRepair.apply(plan);
        plan = HostedPlateLevelRepair.apply(plan);
        plan = HostIdRemapRepair.apply(plan);
        plan = ExplicitDesignConflictRepair.apply(plan);
        plan = PlanIntentFidelityRepair.apply(plan);
        plan = HostedPlateLevelRepair.apply(plan);
        plan = FlatRoofAttachmentRepair.apply(plan);
        plan = DuplicateComponentIdRepair.apply(plan);
        plan = FloorLayoutOverflowRepair.apply(plan);
        plan = WallThicknessFitRepair.apply(plan);
        // --- Geometry freeze: one BuildingGeometryContext spans junction → void → emit ---
        PatchOccupancyIndex patchOccupancy;
        com.formacraft.common.generation.component.util.ProtectedVoidIndex.Snapshot voidSnapshot =
                com.formacraft.common.generation.component.util.ProtectedVoidIndex.Snapshot.empty();
        java.util.Map<Long, com.formacraft.common.generation.component.util.PatchSemanticIndex.Ownership>
                ownershipSnapshot = java.util.Map.of();
        java.util.Set<Long> requestedClearCells = java.util.Set.of();
        java.util.Set<Long> authorizedClearCells = java.util.Set.of();
        List<PostProcessContext.BuildingVolume> buildingVolumes = new ArrayList<>();
        Set<BlockPos> generatedSurfaces = new HashSet<>();
        var openingExpectations = new java.util.LinkedHashMap<BlockPos, OpeningMaterialAudit.Expectation>();
        Set<BlockPos> authorizedRoofOpenings = new HashSet<>();
        Map<String, Set<BlockPos>> authorizedRoofOpeningsByOwner = new HashMap<>();
        Map<String, Set<Long>> expectedRoofColumnsByOwner = new HashMap<>();
        Set<BlockPos> protectedMaterials = new HashSet<>();
        Set<BlockPos> decorationRestrictions = new HashSet<>();
        var circulation = new ArrayList<AssemblyCirculationConstraints.Flight>();
        var flatRoofs = new ArrayList<FlatRoofCoverageValidator.Roof>();
        List<Component> components = List.of();
        Map<String, Slot> slotMap = Map.of();
        boolean soleTypologyShell = false;
        var previousCompileContext = GenerationCompileContext.current();
        try (var geometry = com.formacraft.common.generation.component.util.BuildingGeometryContext.open()) {
            // Seed host domains once before junction/void consume them (fail-closed CSG).
            if (plan.components() != null) {
                for (Component mass : plan.components()) {
                    if (com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(mass)) {
                        com.formacraft.common.generation.component.util.BuildingGeometryContext.putMass(mass);
                    }
                }
            }
            // Surface failed CSG as capability_gap before junction (no footprint stand-in).
            if (plan.components() != null) {
                for (Component mass : plan.components()) {
                    if (!com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(mass)) {
                        continue;
                    }
                    var entry = com.formacraft.common.generation.component.util.BuildingGeometryContext.get(
                            ComponentPlanTypes.paramIdentity(mass));
                    if (entry != null && entry.isFailedCsg()) {
                        String code = entry.errorCode().isEmpty() ? "E_MASS_CSG_INVALID" : entry.errorCode();
                        String gapCode = code.startsWith("E_") ? code.split("[:\\s]")[0] : "E_MASS_CSG_INVALID";
                        AssemblyCompileDiagnostics.set(new CapabilityGap(
                                gapCode,
                                code,
                                "components[].params.masses|mass_operation",
                                List.of("Fix boolean mass operations", "Or reduce CSG voxel budget")));
                        return List.of();
                    }
                }
            }
            plan = MassJunctionRepair.apply(plan);
            if (AssemblyCompileDiagnostics.hasGap()) {
                return List.of();
            }
            plan = ProtectedSpaceRepair.apply(plan);
            if (AssemblyCompileDiagnostics.hasGap()) {
                return List.of();
            }
            plan = com.formacraft.common.palette.dynamic.MaterialFallbackPolicy.normalize(plan);
            plan = com.formacraft.common.palette.dynamic.StairTreadMaterialRevision.apply(plan);
            var authoredIssue = DesignValidatorSuite.checkAuthored(plan);
            if (authoredIssue.isPresent()) {
                AssemblyCompileDiagnostics.set(authoredIssue.get());
                return List.of();
            }

            slotMap = indexSlots(plan);
            boolean allowAssemblyFacade = world != null && globalAnchor != null;
            ComponentSatelliteInference.PreparedComponents prepared =
                    ComponentSatelliteInference.prepareComponents(plan, slotMap, allowAssemblyFacade);
            if (AssemblyCompileDiagnostics.hasGap()) {
                return List.of();
            }
            components = prepared.components();
            Set<String> assemblyFacadeSlots = prepared.assemblyFacadeSlots();
            var preparedIssue = DesignValidatorSuite.checkPrepared(plan, components);
            if (preparedIssue.isPresent()) {
                AssemblyCompileDiagnostics.set(preparedIssue.get());
                return List.of();
            }

            if (components.isEmpty()) {
                FormacraftMod.LOGGER.info("ComponentPlanCompiler: no components to compile");
                return result;
            }
            boolean typologyExclusivePlan = hasTypologyStructureComponent(components);
            soleTypologyShell = typologyExclusivePlan
                    && !GenerationCompileContext.hasIndependentCompositionalBuilding(components, slotMap);
            Set<String> exclusiveHosts = GenerationCompileContext.exclusiveTypologyHostIds(components);
            Map<String, String> typologyHostParents =
                    ComponentSatelliteInference.typologyHostParentMapPublic(components);
            GenerationCompileContext.install(GenerationCompileContext.fromPlan(
                    plan, typologyExclusivePlan, soleTypologyShell, exclusiveHosts, typologyHostParents));
            try (var grants = com.formacraft.common.generation.component.util.JunctionGrantIndex.open();
                 var voids = com.formacraft.common.generation.component.util.ProtectedVoidIndex.open();
                 var semantics = com.formacraft.common.generation.component.util.PatchSemanticIndex.open();
                 var roofSurfaces = com.formacraft.common.generation.component.util.RoofSurfaceRegistry.open()) {
                // Final Gate: audit isolation at compile-scope open (not only flush entry).
                com.formacraft.common.generation.component.util.RoofCompositionAudit.clear();
                com.formacraft.common.generation.component.util.CourtyardRoofAudit.clear();
                if (plan.planMeta() != null) {
                    com.formacraft.common.generation.component.util.JunctionGrantIndex.loadFromMeta(
                            plan.planMeta().get("compiler_junction_grants"));
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex.loadFromMeta(
                            plan.planMeta().get("compiler_protected_spaces"));
                }
                // Refresh host domains after satellite / repair component list changes.
                for (Component mass : components) {
                    if (com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(mass)) {
                        com.formacraft.common.generation.component.util.BuildingGeometryContext.putMass(mass);
                    }
                }
                // Phase 02.4.2.4-C.1: analyze each host once (O(n)), cache for roof emit.
                // Runs regardless of audit switch so construction stays identical.
                {
                    var voidSnap = com.formacraft.common.generation.component.util.ProtectedVoidIndex.snapshot();
                    java.util.LinkedHashMap<String, Component> hosts = new java.util.LinkedHashMap<>();
                    for (Component mass : components) {
                        if (!com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(mass)) {
                            continue;
                        }
                        hosts.put(ComponentPlanTypes.paramIdentity(mass), mass);
                    }
                    java.util.LinkedHashMap<String, com.formacraft.common.generation.component.util.CourtyardRoofDomain.Analysis>
                            domainByHost = new java.util.LinkedHashMap<>();
                    for (var he : hosts.entrySet()) {
                        var domain = com.formacraft.common.generation.component.util.CourtyardRoofDomain
                                .analyze(he.getValue(), voidSnap, slotMap);
                        domainByHost.put(he.getKey(), domain);
                    }
                    for (var he : hosts.entrySet()) {
                        Component mass = he.getValue();
                        var domain = domainByHost.get(he.getKey());
                        var boundary = com.formacraft.common.generation.component.util.CourtyardRoofBoundary
                                .extract(domain);
                        java.util.ArrayList<com.formacraft.common.generation.component.util.CourtyardRoofDomain.Analysis>
                                others = new java.util.ArrayList<>();
                        java.util.ArrayList<Component> foreignMasses = new java.util.ArrayList<>();
                        for (var other : hosts.entrySet()) {
                            if (other.getKey().equalsIgnoreCase(he.getKey())) continue;
                            others.add(domainByHost.get(other.getKey()));
                            foreignMasses.add(other.getValue());
                        }
                        var foreign = com.formacraft.common.generation.component.util.CourtyardEaveCapability
                                .foreignFromDomains(others);
                        // Prefer Roof overhang when a same-host roof exists (D0 / D4).
                        int overhang = 1;
                        for (Component c : components) {
                            if (c == null || !ComponentPlanTypes.isRoofType(c.componentType())) continue;
                            String rh = com.formacraft.common.generation.component.util.RoofHostBinding.hostIdOf(c);
                            if (!rh.equalsIgnoreCase(he.getKey())) continue;
                            Object roh = c.params() == null ? null : c.params().get("overhang");
                            if (roh == null) roh = c.params() == null ? null : c.params().get("eave_overhang");
                            if (roh instanceof Number n) {
                                overhang = Math.max(0, n.intValue());
                                break;
                            }
                        }
                        Object oh = mass.params() == null ? null : mass.params().get("eave_overhang");
                        if (oh == null && mass.params() != null) oh = mass.params().get("overhang");
                        if (oh instanceof Number n && overhang == 1) overhang = Math.max(0, n.intValue());
                        var eaveReport = com.formacraft.common.generation.component.util.CourtyardEaveCapability
                                .evaluate(domain, boundary, foreign, foreignMasses, slotMap, overhang);
                        com.formacraft.common.generation.component.util.CourtyardRoofAudit
                                .recordAnalysis(domain, boundary, eaveReport);
                    }
                }
                var hostGeomGap = HostedPlateDesignValidator.checkHostGeometry(components);
                if (hostGeomGap.isPresent()) {
                    AssemblyCompileDiagnostics.set(hostGeomGap.get());
                    return List.of();
                }
                try (var librarySelections = com.formacraft.common.component.ComponentLibraryBatchContext.open(
                        world == null ? List.of() : components,
                        (world == null || world.getServer() == null) ? 0 : world.getSeed())) {
                    for (var selection : librarySelections.plans().entrySet()) {
                        FormacraftMod.LOGGER.info(
                                "Component suite coordination group={} suite={} selected={} unresolved={}",
                                selection.getKey(), selection.getValue().suite(),
                                selection.getValue().selected().size(),
                                selection.getValue().unresolved().size());
                    }
                    requestedClearCells = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .requestedClearCells();
                    authorizedClearCells = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .authorizedClearCells();
                    // Hard CLEAR vs PROTECT conflict before emit (02.4.1 A3).
                    for (long key : requestedClearCells) {
                        if (!authorizedClearCells.contains(key)) {
                            int cx = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3X(key);
                            int cy = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3Y(key);
                            int cz = com.formacraft.common.generation.component.util.MassBooleanComposition.unpack3Z(key);
                            AssemblyCompileDiagnostics.set(new CapabilityGap(
                                    "E_PROTECTED_CLEAR_CONFLICT",
                                    "CLEAR_AND_PROTECT requested at (" + cx + "," + cy + "," + cz
                                            + ") but overlapping protect policy denies CLEAR",
                                    "plan_meta.protected_spaces",
                                    List.of("Resolve CLEAR vs PROTECT overlap")));
                            return List.of();
                        }
                    }
                    patchOccupancy = ComponentEmitPass.compileComponents(
                            plan, world, globalAnchor, allowAssemblyFacade, components, assemblyFacadeSlots,
                            slotMap, result, buildingVolumes, circulation, generatedSurfaces, flatRoofs,
                            protectedMaterials, decorationRestrictions,
                            openingExpectations, authorizedRoofOpenings, authorizedRoofOpeningsByOwner,
                            expectedRoofColumnsByOwner);
                    // CLEAR REMOVE after occupancy index exists — commit into occupancy + ownership.
                    ComponentEmitPass.emitProtectedClearRemoves(plan, result, patchOccupancy);
                    // Soft multi-roof relation / intent while RoofSurfaceRegistry still holds emit captures.
                    RoofRelationAudit.inspect(components);
                }
                voidSnapshot = com.formacraft.common.generation.component.util.ProtectedVoidIndex.snapshot();
                ownershipSnapshot = com.formacraft.common.generation.component.util.PatchSemanticIndex
                        .ownershipSnapshot();
                if (com.formacraft.common.generation.component.util.RoofCompositionAudit.capturesFinalState())
                    evidenceSurfaces = com.formacraft.common.generation.component.util.RoofSurfaceRegistry.all();
                requestedClearCells = voidSnapshot.requestedClearCells();
                authorizedClearCells = voidSnapshot.authorizedClearCells();
            }
        } finally {
            GenerationCompileContext.install(previousCompileContext);
        }
        if (AssemblyCompileDiagnostics.hasGap()) return List.of();
        Set<BlockPos> roofClearance = new HashSet<>();
        for (var flight : circulation) roofClearance.addAll(flight.clearance());
        // Core + host coverage both use host-scoped openings (Phase 01 closeout P1-01).
        var roofMissing = FlatRoofCoverageValidator.check(
                flatRoofs, result, roofClearance, authorizedRoofOpeningsByOwner);
        if (roofMissing.isPresent()) {
            var missing = roofMissing.get();
            AssemblyCompileDiagnostics.set(new CapabilityGap("E_FLAT_ROOF_COVERAGE",
                    "平屋顶核心覆盖不完整：" + missing.source() + ", plan=" + missing.position().toShortString()
                            + ", missing=" + missing.count(), "components[]",
                    List.of("Restore the roof core or remove the conflicting operation; keep courtyard and stair openings explicit.")));
            return List.of();
        }
        if (reportFlatRoofHostGaps(components, slotMap, plan, flatRoofs, result,
                roofClearance, authorizedRoofOpeningsByOwner)) {
            return List.of();
        }

        FormacraftMod.LOGGER.info("ComponentPlanCompiler: compiled {} components into {} patches",
                components.size(), result.size());

        // 后处理步骤
        if (globalAnchor != null) {
            Set<BlockPos> clearance = new HashSet<>();
            for (var flight : circulation) {
                clearance.addAll(flight.clearance());
                clearance.addAll(flight.occupied());
            }
            // Internal portals must stay open through lighting / façade relief.
            clearance.addAll(DeclaredInteriorOpeningCompiler.passageClearance(components, slotMap));
            PostProcessContext context = new PostProcessContext(plan, globalAnchor,
                    plan.anchor() == null ? new Vec3i(0, 0, 0) : plan.anchor(),
                    buildingVolumes, clearance, generatedSurfaces, protectedMaterials, decorationRestrictions)
                    .withProtectedVoidSnapshot(voidSnapshot);
            PostProcessPipeline pipeline;
            
            if (applyTerrainAdaptation && world != null && terrainSampler != null) {
                // 包含地形适应的完整管道
                pipeline = PostProcessPipeline.createWithTerrain(context,
                        (x, z) -> terrainSampler.sampleGroundY(world, x, z));
            } else {
                // 基础管道（不包含地形适应）
                pipeline = PostProcessPipeline.createDefault(context);
            }

            var postOutcome = pipeline.processWithOutcome(result, context);
            if (postOutcome.hardFailure()) {
                AssemblyCompileDiagnostics.set(new CapabilityGap(
                        "E_POSTPROCESS_FAILED",
                        "关键后处理失败：processor=" + postOutcome.failedProcessor()
                                + (postOutcome.errorMessage() == null ? "" : "; " + postOutcome.errorMessage()),
                        "components[]",
                        List.of("检查窗套/线脚/地形适应配置", "修复后处理异常后重试")
                ));
                return List.of();
            }
            result = postOutcome.patches();
            if (patchOccupancy != null) {
                for (var step : postOutcome.processorDeltas()) {
                    if (step == null || step.delta() == null || step.delta().isEmpty()) continue;
                    var conflict = patchOccupancy.validatePostProcess(
                            step.processorId(), step.policy(), step.delta(), step.scope());
                    if (conflict.isPresent()) {
                        var c = conflict.get();
                        var attribution = WriteAttribution.fromPostProcessConflict(
                                step.processorId(), c, patchOccupancy);
                        FormacraftMod.LOGGER.info("WriteAttribution postprocess rejected:\n{}",
                                attribution.formatDeveloper());
                        AssemblyCompileDiagnostics.set(new CapabilityGap(
                                "E_POSTPROCESS_PATCH_CONFLICT",
                                "后处理占用冲突：processor=" + step.processorId()
                                        + "; policy=" + step.policy()
                                        + "; reason=" + c.reason()
                                        + "; pos=" + c.position()
                                        + "; previous=" + c.previousWriter() + "/" + c.previousBlock()
                                        + "; writer=" + c.writer() + "/" + c.newBlock()
                                        + " [" + attribution.violation() + "]",
                                "components[]",
                                List.of("检查后处理器 WritePolicy / WriteScope",
                                        "避免 PLACE_ONLY 覆盖/清洞已有格",
                                        "避免越权修改 volume/seed 外方块",
                                        "修复冲突后重试"),
                                attribution.toDetails()
                        ));
                        return List.of();
                    }
                    patchOccupancy.commitPostProcess(step.processorId(), step.policy(), step.delta());
                }
            }

            FormacraftMod.LOGGER.info("ComponentPlanCompiler: post-processed to {} patches", result.size());
        }

        if (patchOccupancy != null) {
            var postPatchConflict = PatchConflictValidator.inspectAuthorized(result, patchOccupancy);
            if (postPatchConflict.isPresent()) {
                PatchConflictValidator.toCapabilityGap(postPatchConflict.get()).ifPresent(AssemblyCompileDiagnostics::set);
                return List.of();
            }
        }

        Map<String, com.formacraft.common.generation.component.util.RoofTopology.RoofTopologyNetwork> boundRoofTopologiesByOwner =
                new java.util.LinkedHashMap<>();
        record DeferredRidgeJob(Component roof, String roofIdentity, String roofHost, BlockPos offset,
                                List<BlockPatch> roofSurfacePatches, Set<BlockPos> occludedColumns,
                                List<String> penetratedByHostIds) {}
        List<DeferredRidgeJob> deferredRidgeJobs = new java.util.ArrayList<>();

        // Phase 02.4.3-D.2 Tasks 0.1–0.4: Collect validated structural host 3D penetration domains
        // (ONLY real circulation masses via MassComponentKinds.isCirculationMass — never decor/non-mass!)
        // so emission clipping, post-emission carving, occlusion, and topology clipping share ONE 3D domain.
        Map<String, com.formacraft.common.generation.component.util.MultiTierRoofContract.ResolvedPenetrationDomain> hostDomainsById =
                new java.util.LinkedHashMap<>();
        for (var c : components) {
            if (!com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(c)) continue;
            String cid = getParamString(c.params(), "component_id");
            if (cid == null || cid.isBlank()) continue;
            var cSlot = slotMap.get(c.slotId());
            if (cSlot == null) cSlot = defaultSlot(plan);
            var cAnchor = cSlot.anchor();
            int ox = cAnchor == null ? 0 : cAnchor.x();
            int oy = cAnchor == null ? 0 : cAnchor.y();
            int oz = cAnchor == null ? 0 : cAnchor.z();
            var cPos = resolveMassOrigin(c);
            var cDim = c.dimensions();
            if (cPos != null && cDim != null) {
                hostDomainsById.put(cid, com.formacraft.common.generation.component.util.MultiTierRoofContract.ResolvedPenetrationDomain
                        .fromHostComponent(cid, c,
                                cPos.x() + ox, cPos.y() + oy, cPos.z() + oz,
                                cDim.width(), cDim.height(), cDim.depth()));
            }
        }
        Map<String, com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec> tierSpecByRoofId =
                new java.util.LinkedHashMap<>();
        var preAuditFinalPatches = finalOccupiedPatches(result);
        // Task 0.1 (D.1): Precompute actual 3D [minY, maxY] per ROOF owner so vertically disjoint upper tiers
        // NEVER project onto lower tiers' occludedColumns!
        Map<String, int[]> roofYRangeByOwner = new java.util.HashMap<>();
        Map<String, int[]> roofXyzBoundsByOwner = new java.util.HashMap<>();
        for (var p : preAuditFinalPatches) {
            if (!GeneratedSurfaceCapture.occupied(p) || patchOccupancy == null) continue;
            var rec = patchOccupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
            if (rec == null || rec.owner() == null) continue;
            String wt = rec.writerType() == null ? "" : rec.writerType();
            if (!wt.startsWith("ROOF")) continue;
            String oid = getParamString(rec.owner().params(), "component_id");
            if (oid == null || oid.isBlank()) continue;
            int[] yr = roofYRangeByOwner.computeIfAbsent(oid, k -> new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE});
            if (p.dy() < yr[0]) yr[0] = p.dy();
            if (p.dy() > yr[1]) yr[1] = p.dy();
            int[] b = roofXyzBoundsByOwner.computeIfAbsent(oid, k -> new int[]{
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    Integer.MAX_VALUE, Integer.MIN_VALUE,
                    Integer.MAX_VALUE, Integer.MIN_VALUE});
            if (p.dx() < b[0]) b[0] = p.dx();
            if (p.dx() > b[1]) b[1] = p.dx();
            if (p.dy() < b[2]) b[2] = p.dy();
            if (p.dy() > b[3]) b[3] = p.dy();
            if (p.dz() < b[4]) b[4] = p.dz();
            if (p.dz() > b[5]) b[5] = p.dz();
        }
        List<com.formacraft.common.generation.component.util.MultiTierRoofContract.RoofLayoutInput> roofLayoutInputs =
                new java.util.ArrayList<>();
        for (var roof : components) {
            if (!"ROOF".equals(normalizeType(roof.componentType()))) continue;
            String rid = getParamString(roof.params(), "component_id");
            String rHost = getParamString(roof.params(), "host_id");
            com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec ts;
            try {
                ts = com.formacraft.common.generation.component.util.MultiTierRoofContract.parse(roof.params());
            } catch (com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
                AssemblyCompileDiagnostics.set(fault.gap(roof));
                return List.of();
            }
            if (rid != null) tierSpecByRoofId.put(rid, ts);
            var rSlot = slotMap.get(roof.slotId());
            if (rSlot == null) rSlot = defaultSlot(plan);
            var rAnchor = rSlot.anchor();
            int ox = rAnchor == null ? 0 : rAnchor.x();
            int oy = rAnchor == null ? 0 : rAnchor.y();
            int oz = rAnchor == null ? 0 : rAnchor.z();
            int[] actualB = rid == null ? null : roofXyzBoundsByOwner.get(rid);
            int minX = actualB != null ? actualB[0] : (roof.relativePosition().x() + ox);
            int maxX = actualB != null ? actualB[1] : (minX + Math.max(1, roof.dimensions().width()) - 1);
            int minY = actualB != null ? actualB[2] : (roof.relativePosition().y() + oy);
            int maxY = actualB != null ? actualB[3] : (minY + Math.max(1, roof.dimensions().height()) - 1);
            int minZ = actualB != null ? actualB[4] : (roof.relativePosition().z() + oz);
            int maxZ = actualB != null ? actualB[5] : (minZ + Math.max(1, roof.dimensions().depth()) - 1);
            roofLayoutInputs.add(new com.formacraft.common.generation.component.util.MultiTierRoofContract.RoofLayoutInput(
                    rid == null ? "" : rid, rHost == null ? "" : rHost, ts,
                    minX, maxX, minY, maxY, minZ, maxZ));
        }
        var multiTierLayout = com.formacraft.common.generation.component.util.MultiTierRoofContract
                .resolveLayoutDomains(roofLayoutInputs, hostDomainsById);
        if (!multiTierLayout.valid()) {
            Map<String, Object> tierDetails = new LinkedHashMap<>();
            if (multiTierLayout.failedComponentId() != null && !multiTierLayout.failedComponentId().isBlank()) {
                tierDetails.put("component_id", multiTierLayout.failedComponentId());
            }
            if (multiTierLayout.failedParam() != null && !multiTierLayout.failedParam().isBlank()) {
                tierDetails.put("failed_param", multiTierLayout.failedParam());
            }
            String diagPath = multiTierLayout.failedComponentId() != null && !multiTierLayout.failedComponentId().isBlank()
                    ? multiTierLayout.failedComponentId() + "." + (multiTierLayout.failedParam().isBlank() ? "params.roof_tier_*" : multiTierLayout.failedParam())
                    : "components[].params.roof_tier_*";
            AssemblyCompileDiagnostics.set(new CapabilityGap(
                    multiTierLayout.errorCode(),
                    multiTierLayout.errorMessage(),
                    diagPath,
                    List.of("Fix roof_tier_order, roof_tier_relation, or upper_host_id consistency across tiers"),
                    tierDetails.isEmpty() ? null : tierDetails));
            return List.of();
        }
        // Phase 02.4.3-D.2 Task 0.1: Post-emission penetration carve using the EXACT SAME 3D
        // ResolvedPenetrationDomain (respects L-shape cutouts, CSG subtract voids, AND finite maxY!).
        for (var roof : components) {
            if (!"ROOF".equals(normalizeType(roof.componentType()))) continue;
            String rid = getParamString(roof.params(), "component_id");
            if (rid == null) continue;
            List<String> penHosts = multiTierLayout.penetratingHostIdsByRoof().getOrDefault(rid, List.of());
            if (penHosts.isEmpty()) continue;
            var rSlot = slotMap.get(roof.slotId());
            if (rSlot == null) rSlot = defaultSlot(plan);
            var rAnchor = rSlot.anchor();
            int oy = rAnchor == null ? 0 : rAnchor.y();
            int roofBaseY = roof.relativePosition().y() + oy;
            List<BlockPatch> carveRemoves = new java.util.ArrayList<>();
            for (String penHostId : penHosts) {
                var dom = hostDomainsById.get(penHostId);
                if (dom == null) continue;
                for (var p : preAuditFinalPatches) {
                    if (!belongsToRoofSurface(p, rid, roofBaseY, patchOccupancy)) continue;
                    if (dom.containsVoxel(p.dx(), p.dy(), p.dz())) {
                        carveRemoves.add(new BlockPatch(BlockPatch.REMOVE, p.dx(), p.dy(), p.dz(), "minecraft:air"));
                    }
                }
            }
            if (!carveRemoves.isEmpty()) {
                result.addAll(carveRemoves);
                if (patchOccupancy != null) {
                    patchOccupancy.commit(roof, carveRemoves);
                }
            }
        }
        for (var roof : components) {
            if (!"ROOF".equals(normalizeType(roof.componentType()))) continue;
            var slot = slotMap.get(roof.slotId());
            if (slot == null) slot = defaultSlot(plan);
            var anchor = slot.anchor();
            var offset = anchor == null ? BlockPos.ORIGIN : new BlockPos(anchor.x(), anchor.y(), anchor.z());
            var semantic = new SemanticComponent("ROOF", slot, roof, plan.styleProfile());
            // Adjacent taller towers can share roof materials and overlap this
            // roof's section. Shape audit stays roof-owned. Pitched roofs also keep
            // facade/opening/host cells that physically join slope rows after overwrite.
            // Dome / onion shells are intentionally inset from the wall plate, so those
            // join cells must not seed the slope graph (false disconnected_slope_rows).
            final var auditOccupancy = patchOccupancy;
            String roofIdentity = getParamString(roof.params(), "component_id");
            String roofHost = getParamString(roof.params(), "host_id");
            int roofBaseY = roof.relativePosition().y() + offset.getY();
            int roofHeight = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
            // Collapse PLACE→REMOVE last-write-wins before ownership filter so a later REMOVE
            // cannot leave a stale PLACE cell in the continuity/shape surface.
            var finalPatches = finalOccupiedPatches(result);
            var roofOwnedPatches = finalPatches.stream().filter(p ->
                    belongsToRoofAudit(p, roofIdentity, roofHost, roofBaseY, auditOccupancy, false)).toList();
            // Overhang continuity: ROOF writer / this roof id only — not POSTPROCESS cornice,
            // foreign ENTRANCE, or host plate cells that falsely bridge eave columns.
            // MaterialVariationPostProcessor only weathers existing cells in-place; keep its
            // weathered cells inside this roof's Y band.
            var roofSurfacePatches = finalPatches.stream().filter(p ->
                    belongsToRoofSurface(p, roofIdentity, roofBaseY, roofBaseY + roofHeight, auditOccupancy)).toList();
            boolean domeShellContinuity = com.formacraft.common.generation.component.util.RoofTypeCatalog
                    .extractExplicitType(roof, roof.params())
                    .flatMap(com.formacraft.common.generation.component.util.RoofTypeCatalog::parseExplicit)
                    .map(kind -> kind.isDome() || kind == com.formacraft.common.generation.component.util.RoofTypeKind.ONION_DOME)
                    .orElse(false);
            var continuityPatches = domeShellContinuity
                    ? roofSurfacePatches
                    : finalPatches.stream().filter(p ->
                            belongsToRoofAudit(p, roofIdentity, roofHost, roofBaseY, auditOccupancy, true)).toList();
            var occludedColumns = new HashSet<BlockPos>();
            // The final shape/continuity gate consumes the same roof-scoped
            // opening evidence as coverage, not the original un-injected plan mask.
            for (var opening : authorizedRoofOpeningsByOwner.getOrDefault(
                    FlatRoofCoverageValidator.roofOpeningKey(roofIdentity),Set.of())) {
                if (opening.getY() == roofBaseY)
                    occludedColumns.add(new BlockPos(opening.getX(),0,opening.getZ()));
            }
            // Task 0.1 (D.1): Build per-column [minY, maxY] and overall [roofActualMinY, roofActualMaxY]
            // for THIS roof so 3D occlusion checks real Y-range overlap and NEVER projects vertically
            // separated upper tiers onto lower roofs!
            Map<Long, int[]> roofColYBounds = new java.util.HashMap<>();
            int roofActualMinY = Integer.MAX_VALUE;
            int roofActualMaxY = Integer.MIN_VALUE;
            for (var rp : roofSurfacePatches) {
                if (!GeneratedSurfaceCapture.occupied(rp)) continue;
                int py = rp.dy();
                if (py < roofActualMinY) roofActualMinY = py;
                if (py > roofActualMaxY) roofActualMaxY = py;
                long xz = com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(rp.dx(), rp.dz());
                int[] cb = roofColYBounds.computeIfAbsent(xz, k -> new int[]{py, py});
                if (py < cb[0]) cb[0] = py;
                if (py > cb[1]) cb[1] = py;
            }
            if (roofActualMinY > roofActualMaxY) {
                roofActualMinY = roofBaseY;
                roofActualMaxY = roofBaseY + Math.max(1, roof.dimensions().height());
            }
            // Task 0.1 (D.2): Add ONLY real 3D penetrated XZ columns (respecting L-shape, CSG voids & maxY)
            // to occludedColumns!
            List<String> actualPenHosts = roofIdentity == null
                    ? List.of()
                    : multiTierLayout.penetratingHostIdsByRoof().getOrDefault(roofIdentity, List.of());
            for (String penHostId : actualPenHosts) {
                var dom = hostDomainsById.get(penHostId);
                if (dom == null) continue;
                int yLo = Math.max(dom.minY(), roofActualMinY);
                int yHi = Math.min(dom.maxY(), roofActualMaxY);
                if (yLo > yHi) continue;
                for (int px = dom.minX(); px <= dom.maxX(); px++) {
                    for (int pz = dom.minZ(); pz <= dom.maxZ(); pz++) {
                        boolean hit3d = false;
                        for (int py = yLo; py <= yHi; py++) {
                            if (dom.containsVoxel(px, py, pz)) { hit3d = true; break; }
                        }
                        if (hit3d) {
                            occludedColumns.add(new BlockPos(px, 0, pz));
                        }
                    }
                }
            }
            for (var other : ComponentEmitPass.roofOccluders(roof, components, slotMap)) {
                var b = other.bounds();
                int baseY = roof.relativePosition().y();
                if (b == null || b.maxY() <= baseY || b.minY() > baseY + roof.dimensions().height()) continue;
                for (int x=b.minX();x<b.maxX();x++) for (int z=b.minZ();z<b.maxZ();z++) {
                    if (other.footprint().contains(x-b.minX(),z-b.minZ()))
                        occludedColumns.add(new BlockPos(x+offset.getX(),0,z+offset.getZ()));
                }
            }
            // Hosted ASSEMBLY/CUPOLA/DOME/CROWN/PRIMITIVE superstructures that overwrite cells inside
            // this roof's Y range physically occlude those columns (e.g. cupolas sitting on a church roof).
            for (var fp : finalPatches) {
                if (!GeneratedSurfaceCapture.occupied(fp)) continue;
                if (fp.dy() < roofActualMinY || fp.dy() > roofActualMaxY) continue;
                var rec = auditOccupancy.placeAt(new BlockPos(fp.dx(), fp.dy(), fp.dz()));
                if (rec == null || rec.writerType() == null) continue;
                if (Set.of("ASSEMBLY", "CUPOLA", "DOME", "CROWN", "PRIMITIVE", "TOWER_TOP")
                        .contains(rec.writerType())) {
                    occludedColumns.add(new BlockPos(fp.dx(), 0, fp.dz()));
                }
            }
            for (var p : result) {
                if (!GeneratedSurfaceCapture.occupied(p) || p.dy() < roofActualMinY) continue;
                PatchOccupancyIndex.PlaceRecord record = null;
                if (auditOccupancy != null) {
                    record = auditOccupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
                }
                if (record == null || record.owner() == null) continue;
                var owner = record.owner();
                String writerType = record.writerType() == null ? "" : record.writerType();
                // Chimneys (and hosted roof penetrations) own the column after overwrite;
                // mark them occluded so gable audit does not false-fail on missing cells.
                boolean roofPenetration = "CHIMNEY".equals(writerType) || "DECOR_DETAIL".equals(writerType);
                if (!(com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(owner)
                        || writerType.startsWith("ROOF") || roofPenetration)) continue;
                if (!roofPenetration && (java.util.Objects.equals(roofHost, getParamString(owner.params(), "component_id"))
                        || java.util.Objects.equals(roofHost, getParamString(owner.params(), "host_id")))) continue;
                if (roofPenetration) {
                    // Authored chimneys often bind host_id to the ROOF component_id, not the mass.
                    String penetrationHost = getParamString(owner.params(), "host_id");
                    if (penetrationHost != null
                            && !java.util.Objects.equals(roofHost, penetrationHost)
                            && !java.util.Objects.equals(roofIdentity, penetrationHost)) continue;
                }
                // Task 0.1 (D.1): True 3D Y-range overlap check for multi-tier roofs!
                // - Explicitly stacked/independent vertically disjoint tiers NEVER occlude each other.
                // - Unannotated vertically separated upper roofs whose OWN host sits above this roof
                //   (otherHostMinY > roofActualMaxY) NEVER occlude intact columns of a lower roof,
                //   while ground-based abutting taller halls/towers (otherHostMinY <= roofActualMaxY)
                //   retain overhang abutment occlusion for RoofShapeAudit (FB01, oct17_late_5, oct18_final_4, 232144).
                int[] colBounds = roofColYBounds.get(
                        com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(p.dx(), p.dz()));
                if (writerType.startsWith("ROOF")) {
                    String otherRoofId = getParamString(owner.params(), "component_id");
                    String otherRoofHostId = getParamString(owner.params(), "host_id");
                    int[] otherYr = otherRoofId == null ? null : roofYRangeByOwner.get(otherRoofId);
                    var otherHostHb = otherRoofHostId == null ? null : hostDomainsById.get(otherRoofHostId);
                    var thisTs = roofIdentity == null
                            ? com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT
                            : tierSpecByRoofId.getOrDefault(roofIdentity,
                                    com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT);
                    var otherTs = otherRoofId == null
                            ? com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT
                            : tierSpecByRoofId.getOrDefault(otherRoofId,
                                    com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT);
                    boolean explicitDisjointTier = (thisTs.blocksCompositeSubtraction() || otherTs.blocksCompositeSubtraction())
                            && otherYr != null && (otherYr[0] > roofActualMaxY + 1 || otherYr[1] < roofActualMinY);
                    if (explicitDisjointTier) continue;
                    boolean upperTierHostAbove = otherHostHb != null && otherHostHb.minY() > roofActualMaxY;
                    boolean implicitDisjointTier = otherYr != null
                            && otherYr[0] > roofActualMaxY + 2
                            && colBounds != null
                            && upperTierHostAbove
                            && (roofIdentity == null || otherRoofId == null
                                    || !com.formacraft.common.generation.component.util.RoofCompositionAudit
                                            .areComposedSiblings(roofIdentity, otherRoofId));
                    if (implicitDisjointTier) continue;
                } else {
                    String massId = getParamString(owner.params(), "component_id");
                    var mHb = massId == null ? null : hostDomainsById.get(massId);
                    if (mHb != null && (mHb.minY() > roofActualMaxY + 1 || mHb.maxY() < roofActualMinY)) {
                        continue;
                    }
                }
                occludedColumns.add(new BlockPos(p.dx(),0,p.dz()));
            }
            // C.2 Task 0.1 Stage 2 + D.1 Tasks 2 & 4 — Final Surface Binding after host clip,
            // inter-tier penetration clipping, composed flush & arbitration.
            if (roofIdentity != null) {
                var unboundTopo = com.formacraft.common.generation.component.util.RoofCompositionAudit
                        .lastUnboundTopology(roofIdentity);
                if (unboundTopo != null) {
                    var planUnbound = unboundTopo.translated(offset.getX(), offset.getY(), offset.getZ());
                    for (String penHostId : actualPenHosts) {
                        var dom = hostDomainsById.get(penHostId);
                        if (dom != null) {
                            planUnbound = com.formacraft.common.generation.component.util.MultiTierRoofContract
                                    .clipTopologyByPenetrationDomain(planUnbound, dom);
                        }
                    }
                    var finalBound = com.formacraft.common.generation.component.util.RoofTopologyExtractor
                            .bind(planUnbound, roofSurfacePatches, occludedColumns);
                    boundRoofTopologiesByOwner.put(roofIdentity, finalBound);
                    com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopology(finalBound);
                }
            }
            var shapeAudit = RoofShapeAudit.inspect(semantic, roofOwnedPatches, offset, occludedColumns);
            // Slope rows may include same-host physical joins; eave overhang audit uses
            // roof-surface voxels only (no POSTPROCESS/ENTRANCE/DECOR false bridges).
            // Task 6 (B.3.1) + C.0 Tasks 0.3 / 0.4 / 0.5:
            // - Update final occupancy bounds on ExecutionEnvelope (Task 0.5).
            // - Audit against exact bound expected domain D_expected (Task 0.4, no broad ROOF_COMPOSITE_MASKED bypass).
            // - Verify composed seam bridges with ownership + real VoxelShape contact (Task 0.3).
            if (roofIdentity != null && !roofOwnedPatches.isEmpty()) {
                int fMinY = Integer.MAX_VALUE, fMaxY = Integer.MIN_VALUE;
                for (var rp : roofOwnedPatches) {
                    if (rp.dy() < fMinY) fMinY = rp.dy();
                    if (rp.dy() > fMaxY) fMaxY = rp.dy();
                }
                com.formacraft.common.generation.component.util.RoofCompositionAudit
                        .updateFinalEnvelopeOccupancy(roofIdentity, fMinY, fMaxY);
            }
            int auditBaseY = (roof.relativePosition() == null ? 0 : roof.relativePosition().y()) + offset.getY();
            Set<Long> expectedColumnsPlan = roofIdentity == null ? null : expectedRoofColumnsByOwner.get(roofIdentity);
            var continuityFindings = RoofSurfaceContinuityAudit.inspectAll(
                    semantic, continuityPatches, roofSurfacePatches, offset, occludedColumns, expectedColumnsPlan);
            // A nested roof may lose entire columns far from the visible valley line.
            // Only a solved or mutually declared peer on the same base can take over those columns.
            Set<BlockPos> peerCoverage = new HashSet<>();
            if (roofIdentity != null && auditOccupancy != null && continuityFindings.stream()
                    .anyMatch(f -> "missing_column".equals(f.reason()))) {
                for (var patch : finalPatches) {
                    if (patch.dy() < auditBaseY || !GeneratedSurfaceCapture.occupied(patch)) continue;
                    long key = com.formacraft.common.generation.component.util.MassBooleanComposition.pack2(
                            patch.dx(), patch.dz());
                    if (roofColYBounds.containsKey(key)) continue;
                    var rec = auditOccupancy.placeAt(new BlockPos(patch.dx(), patch.dy(), patch.dz()));
                    if (rec == null || rec.owner() == null || rec.writerType() == null
                            || !rec.writerType().startsWith("ROOF") || rec.owner().relativePosition() == null
                            || rec.owner().relativePosition().y() + offset.getY() != auditBaseY) continue;
                    String peer = getParamString(rec.owner().params(), "component_id");
                    boolean mutualValley = peer != null && roofHost != null
                            && roofHost.equals(getParamString(rec.owner().params(), "host_id"))
                            && peer.equals(getParamString(roof.params(), "roof_junction_peer_id"))
                            && roofIdentity.equals(getParamString(rec.owner().params(), "roof_junction_peer_id"))
                            && "valley_join".equals(getParamString(roof.params(), "roof_junction_intent"))
                            && "valley_join".equals(getParamString(rec.owner().params(), "roof_junction_intent"));
                    if (!roofIdentity.equalsIgnoreCase(peer)
                            && (mutualValley || com.formacraft.common.generation.component.util.RoofCompositionAudit
                                    .areComposedSiblings(roofIdentity, peer))
                            && RoofSurfaceContinuityAudit.isAuthorizedComposedParticipant(rec, roofIdentity, roofHost))
                        peerCoverage.add(new BlockPos(patch.dx(), 0, patch.dz()));
                }
            }
            for (var finding : continuityFindings) {
                if ("missing_column".equals(finding.reason()) && peerCoverage.contains(finding.column())) continue;
                boolean nearSeam = continuityNearComposedSeam(roofIdentity, finding.gap().message());
                boolean seamReason = "disconnected_slope_rows".equals(finding.reason())
                        || "disconnected_eave_rows".equals(finding.reason())
                        || "detached_slope_face".equals(finding.reason());
                if ("missing_column".equals(finding.reason()) && nearSeam && auditOccupancy != null) {
                    var column = finding.column();
                    boolean transferred = finalPatches.stream().anyMatch(p -> p.dx() == column.getX()
                            && p.dz() == column.getZ() && p.dy() >= auditBaseY && GeneratedSurfaceCapture.occupied(p)
                            && RoofSurfaceContinuityAudit.isAuthorizedComposedParticipant(
                                    auditOccupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz())), roofIdentity, roofHost));
                    if (transferred) continue;
                }
                boolean composedConnected = nearSeam && seamReason
                        && RoofSurfaceContinuityAudit.composedColumnConnected(
                                result, finding.column(), finding.neighbor(), auditBaseY,
                                auditOccupancy, roofIdentity, roofHost, finding.contactY());
                if (composedConnected) {
                    diagnoseRoofContinuityFailure(roof, roofIdentity, roofHost, offset,
                            result, continuityPatches, auditOccupancy, finding.gap());
                    FormacraftMod.LOGGER.warn(
                            "[RoofContinuityAudit] soft omit: {}", finding.gap());
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "E_ROOF_CONTINUITY_COMPOSED_SOFT",
                            "composed seam altered solo slope continuity near junction",
                            "ROOF",
                            roofIdentity);
                } else {
                    diagnoseRoofContinuityFailure(roof, roofIdentity, roofHost, offset,
                            result, continuityPatches, auditOccupancy, finding.gap());
                    AssemblyCompileDiagnostics.set(finding.gap());
                    return List.of();
                }
            }
            shapeAudit.ifPresent(audit ->
                    FormacraftMod.LOGGER.info("[RoofShapeAudit] stage=postprocess result={}", audit));
                if (shapeAudit.isPresent()) {
                if ("mismatch".equals(shapeAudit.get().status())
                        && !Set.of("no_ridge_rise", "non_monotonic_slope")
                        .contains(shapeAudit.get().reason())) {
                    // missing_slope_column and longitudinal shifts are warn-only.
                    FormacraftMod.LOGGER.warn("[RoofShapeAudit] visual mismatch (non-blocking): {}", shapeAudit.get());
                }
                var shapeGap = RoofShapeAudit.toCapabilityGap(shapeAudit.get());
                if (shapeGap.isPresent()) {
                    // A5: soft-omit only when the failing section intersects a composed seam band.
                    String shapeReason = shapeAudit.get().reason();
                    boolean nearSeam = shapeNearComposedSeam(
                            shapeAudit.get().componentId(), roof, offset, shapeAudit.get());
                    if (nearSeam && Set.of("no_ridge_rise", "non_monotonic_slope")
                            .contains(shapeReason)) {
                        FormacraftMod.LOGGER.warn(
                                "[RoofShapeAudit] seam-scoped composed soft omit: {}", shapeAudit.get());
                        AssemblyCompileDiagnostics.addSoftWarning(
                                "E_ROOF_SHAPE_COMPOSED_SOFT",
                                "composed seam altered solo gable profile: " + shapeReason,
                                "ROOF",
                                shapeAudit.get().componentId());
                    } else {
                        AssemblyCompileDiagnostics.set(shapeGap.get());
                        return List.of();
                    }
                }
            }
            var seamAudit = RoofSeamAudit.inspect(semantic, components, slotMap, defaultSlot(plan), result);
            seamAudit.ifPresent(audit ->
                    FormacraftMod.LOGGER.info("[RoofSeamAudit] stage=postprocess result={}", audit));
            if (seamAudit.isPresent()) {
                var seamGap = RoofSeamAudit.toCapabilityGap(seamAudit.get());
                if (seamGap.isPresent()) {
                    AssemblyCompileDiagnostics.set(seamGap.get());
                    return List.of();
                }
            }
            ComponentEmitPass.maybeWarnIrregularGableSeal(roof, semantic);
            // Phase 02.4.3-C.3 Task 0.6: defer ALL ridge component execution until AFTER every
            // primary roof shell has completed continuity/shape/seam audits and topology binding.
            deferredRidgeJobs.add(new DeferredRidgeJob(
                    roof, roofIdentity, roofHost, offset, roofSurfacePatches,
                    Set.copyOf(occludedColumns), List.copyOf(actualPenHosts)));
        }

        // Phase 02.4.3-C.4 Task 0.1 / 0.2 / 0.4:
        // - Authorize composite intersection ONLY for composed siblings or same-host vertically overlapping roofs
        //   (preserving independent / stacked multi-tier roofs for Phase D).
        // - Decouple logging from topology write-back: consume ALL valid composite group results (including
        //   full occlusion, vanished ridge, eave-only trim, convex-only intersections, or legal empty topology).
        // - Run structural + geometric RoofTopologyValidator with real plan-space ResolvedRoofSurface context.
        deferredRidgeJobs.sort(java.util.Comparator.comparing(
                j -> j.roofIdentity() == null ? "" : j.roofIdentity()));
        Map<String, com.formacraft.common.generation.component.util.ResolvedRoofSurface> planSurfacesByRoofId =
                new java.util.LinkedHashMap<>();
        Map<String, DeferredRidgeJob> jobByRoofId = new java.util.LinkedHashMap<>();
        for (var job : deferredRidgeJobs) {
            if (job.roofIdentity() == null) continue;
            jobByRoofId.put(job.roofIdentity(), job);
            var rawSurface = com.formacraft.common.generation.component.util.RoofCompositionAudit
                    .lastResolvedSurface(job.roofIdentity());
            if (rawSurface != null) {
                planSurfacesByRoofId.put(job.roofIdentity(),
                        rawSurface.translated(job.offset().getX(), job.offset().getY(), job.offset().getZ()));
            }
        }
        com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver.GroupIntersectionResult groupSolved = null;
        if (deferredRidgeJobs.size() >= 2) {
            List<com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver.RoofEntry> entries =
                    new java.util.ArrayList<>();
            for (var job : deferredRidgeJobs) {
                if (job.roofIdentity() == null) continue;
                var boundTopo = boundRoofTopologiesByOwner.get(job.roofIdentity());
                var planSurface = planSurfacesByRoofId.get(job.roofIdentity());
                if (boundTopo == null || planSurface == null) continue;
                entries.add(new com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver
                        .RoofEntry(planSurface, boundTopo));
            }
            if (entries.size() >= 2) {
                java.util.function.BiPredicate<String, String> compositeAuthorized = (idA, idB) -> {
                    DeferredRidgeJob jA = jobByRoofId.get(idA);
                    DeferredRidgeJob jB = jobByRoofId.get(idB);
                    // Task 8 (C.4.1) & Task 3 (D.0): Honor explicit independent_roof=true OR stacked/independent tier relation!
                    if (jA != null && isExplicitTrueParam(jA.roof().params(), "independent_roof")) return false;
                    if (jB != null && isExplicitTrueParam(jB.roof().params(), "independent_roof")) return false;
                    var tA = tierSpecByRoofId.getOrDefault(idA, com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT);
                    var tB = tierSpecByRoofId.getOrDefault(idB, com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT);
                    if (tA.blocksCompositeSubtraction() || tB.blocksCompositeSubtraction()) return false;
                    if (com.formacraft.common.generation.component.util.RoofCompositionAudit
                            .areComposedSiblings(idA, idB)) {
                        return true;
                    }
                    if (jA != null && jB != null) {
                        String hA = jA.roofHost() == null ? "" : jA.roofHost();
                        String hB = jB.roofHost() == null ? "" : jB.roofHost();
                        if (!hA.isEmpty() && hA.equalsIgnoreCase(hB)) return true;
                        String peerA = getParamString(jA.roof().params(), "roof_junction_peer_id");
                        String peerB = getParamString(jB.roof().params(), "roof_junction_peer_id");
                        if (idB.equalsIgnoreCase(peerA) || idA.equalsIgnoreCase(peerB)) return true;
                    }
                    return false;
                };
                groupSolved = com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver
                        .solveGroup(entries, compositeAuthorized, resolveIntersectionSampleBudget());
                com.formacraft.common.generation.component.util.RoofCompositionAudit
                        .recordGroupIntersection(groupSolved);
                // Task 8 (C.4.1): Surface explicit diagnostic whenever compile-wide intersection budget is reached.
                if (groupSolved.telemetry().compileBudgetReached()) {
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "ROOF_INTERSECTION_BUDGET_REACHED",
                            "Composite roof intersection reached compile-wide sample budget ("
                                    + groupSolved.telemetry().gridCells() + " cells); some roof pairs were not solved.",
                            "ROOF_INTERSECTION",
                            null);
                }
                // Task 0.1: Always consume valid composite results when any composite pair was evaluated
                // (never gate write-back on !solvedValleys.isEmpty() || !truncatedRidges.isEmpty()).
                if (groupSolved.evaluatedCompositePairs() > 0) {
                    if (!groupSolved.solvedValleys().isEmpty() || !groupSolved.truncatedRidges().isEmpty()) {
                        FormacraftMod.LOGGER.info(
                                "[CompositeRoofIntersection] roofs={} pairs={}: valleys={}, truncated={}, junctions={}, samples={}, elapsedMs={}",
                                entries.size(), groupSolved.evaluatedCompositePairs(),
                                groupSolved.solvedValleys().size(), groupSolved.truncatedRidges().size(),
                                groupSolved.junctionVertices().size(), groupSolved.telemetry().gridSamples(),
                                Math.round(groupSolved.telemetry().elapsedNanos() / 10_000.0) / 100.0);
                    }
                    for (var pe : groupSolved.perRoofTopologies().entrySet()) {
                        DeferredRidgeJob job = jobByRoofId.get(pe.getKey());
                        if (job == null) continue;
                        var reBound = com.formacraft.common.generation.component.util.RoofTopologyExtractor.bind(
                                pe.getValue(), job.roofSurfacePatches(), job.occludedColumns());
                        boundRoofTopologiesByOwner.put(pe.getKey(), reBound);
                        com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTopology(reBound);
                    }
                }
            }
        }
        // Task 8 (C.4.1): Build per-shared-edge participating surface lookup so each roof validates ONLY
        // against its own surface (and shared intersection edges against their actual two participating surfaces).
        Map<String, List<com.formacraft.common.generation.component.util.ResolvedRoofSurface>> sharedEdgeSurfaces =
                new java.util.LinkedHashMap<>();
        if (groupSolved != null && groupSolved.sharedEdgeParticipants() != null) {
            for (var se : groupSolved.sharedEdgeParticipants().entrySet()) {
                List<com.formacraft.common.generation.component.util.ResolvedRoofSurface> pairSurfs = new java.util.ArrayList<>();
                for (String pid : se.getValue()) {
                    var ps = planSurfacesByRoofId.get(pid);
                    if (ps != null) pairSurfs.add(ps);
                }
                if (!pairSurfs.isEmpty()) sharedEdgeSurfaces.put(se.getKey(), List.copyOf(pairSurfs));
            }
        }
        // Task 0.5 (D.2): Per-claim-layer shared-edge design-authority arbitration so compatible
        // roof_ridge_components and roof_topology_components can coexist cleanly across roofs!
        Map<String, Set<String>> suppressedRidgeEdgesByRoof = new java.util.HashMap<>();
        Map<String, Set<String>> suppressedTopoEdgesByRoof = new java.util.HashMap<>();
        if (groupSolved != null && groupSolved.sharedEdgeParticipants() != null
                && !groupSolved.sharedEdgeParticipants().isEmpty()) {
            Map<String, Component> roofCompById = new java.util.LinkedHashMap<>();
            for (var job : deferredRidgeJobs) {
                if (job.roofIdentity() != null && job.roof() != null) {
                    roofCompById.put(job.roofIdentity(), job.roof());
                }
            }
            var arbGap = arbitrateSharedEdgeAuthority(
                    roofCompById, groupSolved, boundRoofTopologiesByOwner,
                    suppressedRidgeEdgesByRoof, suppressedTopoEdgesByRoof);
            if (arbGap != null) {
                AssemblyCompileDiagnostics.set(arbGap);
                return List.of();
            }
        }
        // Phase 02.4.3-D.0 Task 0.5: Track roofs whose composite intersection did not complete (budget reached).
        Set<String> incompleteIntersectionRoofs = (groupSolved != null && groupSolved.incompleteRoofIds() != null)
                ? groupSolved.incompleteRoofIds() : Set.of();
        com.formacraft.server.asset.ComponentLibrarySnapshot activeSnapshot = resolveActiveLibrarySnapshot();

        for (var job : deferredRidgeJobs) {
            var jobTopology = job.roofIdentity() == null ? null : boundRoofTopologiesByOwner.get(job.roofIdentity());
            var planSurf = job.roofIdentity() == null ? null : planSurfacesByRoofId.get(job.roofIdentity());
            boolean roofIncomplete = job.roofIdentity() != null && incompleteIntersectionRoofs.contains(job.roofIdentity());
            // Phase 02.4.3-D.0 Tasks 4–6: Record per-tier independent vertical envelope & host penetration.
            if (job.roofIdentity() != null && job.roofSurfacePatches() != null && !job.roofSurfacePatches().isEmpty()) {
                var tierSpec = tierSpecByRoofId.getOrDefault(job.roofIdentity(),
                        com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec.DEFAULT);
                recordRoofTierEnvelope(job.roofIdentity(), job.roofHost(), tierSpec,
                        planSurf == null ? "" : planSurf.roofType().name(),
                        job.roofSurfacePatches(), job.occludedColumns(), roofIncomplete, job.penetratedByHostIds());
            }
            if (jobTopology != null) {
                var topoValidation = com.formacraft.common.generation.component.util.RoofTopologyValidator
                        .validate(jobTopology, planSurf, sharedEdgeSurfaces, job.occludedColumns());
                if (!topoValidation.valid()) {
                    AssemblyCompileDiagnostics.set(new CapabilityGap(
                            "E_ROOF_TOPOLOGY_INVALID",
                            "Roof topology failed structural/geometric validation for " + job.roofIdentity()
                                    + ": " + topoValidation.summary(),
                            "components[]",
                            List.of("Fix roof geometry or composite intersection topology before component execution")));
                    return List.of();
                }
            }
            // Task 0.4 (D.1): Block BOTH RoofRidgeComponentExecutor AND RoofTopologyComponentExecutor
            // when composite intersection did not complete (PARTIAL_BUDGET_REACHED)!
            if (roofIncomplete && job.roof() != null && job.roof().params() != null) {
                Map<String, Object> rp = job.roof().params();
                boolean hasTopoComps = rp.containsKey(com.formacraft.common.generation.component.util.RoofTopologyComponentContract.PARAM_KEY)
                        && !com.formacraft.common.generation.component.util.RoofTopologyComponentContract.isExplicitNone(rp);
                boolean hasRidgeComps = hasActiveRidgeComponents(rp);
                if (hasTopoComps || hasRidgeComps) {
                    AssemblyCompileDiagnostics.set(new CapabilityGap(
                            "E_ROOF_INTERSECTION_INCOMPLETE",
                            "Cannot execute roof components on roof '" + job.roofIdentity()
                                    + "' because composite intersection reached sample budget (PARTIAL_BUDGET_REACHED)",
                            hasRidgeComps && !hasTopoComps
                                    ? "components[].params.roof_ridge_components"
                                    : "components[].params.roof_topology_components",
                            List.of("Reduce roof overlap complexity or separate independent roof tiers before attaching components")));
                    return List.of();
                }
            }
            Set<String> suppressedRidgeEdges = job.roofIdentity() == null
                    ? Set.of()
                    : suppressedRidgeEdgesByRoof.getOrDefault(job.roofIdentity(), Set.of());
            Set<String> suppressedTopoEdges = job.roofIdentity() == null
                    ? Set.of()
                    : suppressedTopoEdgesByRoof.getOrDefault(job.roofIdentity(), Set.of());
            // Tasks 0.2 & 0.3 (D.1) + 0.5 (D.2): Shared per-roof support ownership scope & per-layer suppressed edges.
            Set<String> allowedPeers = new java.util.LinkedHashSet<>();
            if (groupSolved != null && groupSolved.sharedEdgeParticipants() != null && job.roofIdentity() != null) {
                for (List<String> ps : groupSolved.sharedEdgeParticipants().values()) {
                    if (ps.contains(job.roofIdentity())) allowedPeers.addAll(ps);
                }
            }
            if (job.penetratedByHostIds() != null) {
                allowedPeers.addAll(job.penetratedByHostIds());
            }
            var supportScope = new RoofComponentSupportUtil.SupportOwnershipScope(
                    job.roofIdentity(), job.roofHost(), allowedPeers);
            var ridgeExec = RoofRidgeComponentExecutor.execute(
                    job.roof(),
                    jobTopology,
                    job.roofSurfacePatches(),
                    job.occludedColumns(),
                    patchOccupancy,
                    voidSnapshot,
                    suppressedRidgeEdges,
                    supportScope);
            for (String warn : ridgeExec.softWarnings()) {
                AssemblyCompileDiagnostics.addSoftWarning("ROOF_RIDGE_COMPONENT_SKIP", warn,
                        RoofRidgeComponentExecutor.WRITER_TYPE, job.roofIdentity());
            }
            if (ridgeExec.failed()) {
                AssemblyCompileDiagnostics.set(ridgeExec.failureGap());
                return List.of();
            }
            if (!ridgeExec.patches().isEmpty()) {
                result.addAll(ridgeExec.patches());
                if (patchOccupancy != null) {
                    var ridgeOwner = new Component(
                            RoofRidgeComponentExecutor.WRITER_TYPE,
                            job.roof().slotId(),
                            job.roof().relativePosition(),
                            job.roof().dimensions(),
                            List.of(),
                            Map.of("component_id", job.roofIdentity() == null ? "roof#ridge" : job.roofIdentity() + "#ridge",
                                    "host_id", job.roofHost() == null ? "" : job.roofHost()));
                    patchOccupancy.commit(ridgeOwner, ridgeExec.patches());
                }
            }
            var topoCompExec = RoofTopologyComponentExecutor.execute(
                    job.roof(),
                    jobTopology,
                    planSurf,
                    job.roofSurfacePatches(),
                    job.occludedColumns(),
                    patchOccupancy,
                    voidSnapshot,
                    suppressedTopoEdges,
                    activeSnapshot,
                    supportScope);
            for (String warn : topoCompExec.softWarnings()) {
                AssemblyCompileDiagnostics.addSoftWarning("ROOF_TOPOLOGY_COMPONENT_SKIP", warn,
                        RoofTopologyComponentExecutor.WRITER_TYPE, job.roofIdentity());
            }
            if (topoCompExec.failed()) {
                AssemblyCompileDiagnostics.set(topoCompExec.failureGap());
                return List.of();
            }
            if (!topoCompExec.patches().isEmpty()) {
                result.addAll(topoCompExec.patches());
                if (patchOccupancy != null) {
                    var topoCompOwner = new Component(
                            RoofTopologyComponentExecutor.WRITER_TYPE,
                            job.roof().slotId(),
                            job.roof().relativePosition(),
                            job.roof().dimensions(),
                            List.of(),
                            Map.of("component_id", job.roofIdentity() == null ? "roof#topo_comp" : job.roofIdentity() + "#topo_comp",
                                    "host_id", job.roofHost() == null ? "" : job.roofHost()));
                    patchOccupancy.commit(topoCompOwner, topoCompExec.patches());
                }
            }
        }

        // Phase 02.4.3-D.2 Tasks 2–5 / Phase 02.4.3-E.0 Tasks 0.1–0.2: Lazily extract real inter-tier
        // architectural domains (ROOF_HOST_JUNCTION, multi-elevation TERRACE_EDGE, HOST_WALL_BAND,
        // real roof UNDER_EAVE) ONLY when at least one component declares params.inter_tier_attachments.
        boolean hasInterTierAttachments = false;
        for (var c : components) {
            if (c.params() != null
                    && c.params().containsKey(com.formacraft.common.generation.component.util.InterTierArchitecturalDomain.PARAM_KEY)) {
                hasInterTierAttachments = true;
                break;
            }
        }
        if (hasInterTierAttachments) {
            Map<String, List<BlockPatch>> roofPatchesByIdForDomain = new java.util.LinkedHashMap<>();
            Map<String, String> roofHostByIdForDomain = new java.util.LinkedHashMap<>();
            for (var job : deferredRidgeJobs) {
                if (job.roofIdentity() != null) {
                    if (job.roofSurfacePatches() != null) {
                        roofPatchesByIdForDomain.put(job.roofIdentity(), job.roofSurfacePatches());
                    }
                    if (job.roofHost() != null) {
                        roofHostByIdForDomain.put(job.roofIdentity(), job.roofHost());
                    }
                }
            }
            var interTierDomainGraph = com.formacraft.common.generation.component.util.InterTierArchitecturalDomain
                    .extract(hostDomainsById, multiTierLayout.penetratingHostIdsByRoof(),
                            roofPatchesByIdForDomain, boundRoofTopologiesByOwner, roofHostByIdForDomain, planSurfacesByRoofId);
            GeneralArchitecturalAttachmentExecutor.recordDomainGraph(interTierDomainGraph);
            for (var c : components) {
                if (c.params() == null
                        || !c.params().containsKey(com.formacraft.common.generation.component.util.InterTierArchitecturalDomain.PARAM_KEY)) {
                    continue;
                }
                String ownerId = getParamString(c.params(), "component_id");
                var hostDom = ownerId == null ? null : hostDomainsById.get(ownerId);
                if (hostDom == null) {
                    String hid = getParamString(c.params(), "host_id");
                    if (hid != null) hostDom = hostDomainsById.get(hid);
                }
                var attachExec = GeneralArchitecturalAttachmentExecutor.execute(
                        c, ownerId, hostDom, interTierDomainGraph, patchOccupancy, voidSnapshot, activeSnapshot);
                for (String warn : attachExec.softWarnings()) {
                    AssemblyCompileDiagnostics.addSoftWarning("INTER_TIER_ATTACHMENT_SKIP", warn,
                            GeneralArchitecturalAttachmentExecutor.WRITER_TYPE, ownerId);
                }
                if (attachExec.failed()) {
                    AssemblyCompileDiagnostics.set(attachExec.failureGap());
                    return List.of();
                }
                if (!attachExec.patches().isEmpty()) {
                    result.addAll(attachExec.patches());
                    if (patchOccupancy != null) {
                        var attachOwner = new Component(
                                GeneralArchitecturalAttachmentExecutor.WRITER_TYPE,
                                c.slotId(),
                                c.relativePosition(),
                                c.dimensions(),
                                List.of(),
                                Map.of("component_id", ownerId == null ? "inter_tier#inter_tier" : ownerId + "#inter_tier",
                                        "host_id", ownerId == null ? "" : ownerId));
                        patchOccupancy.commit(attachOwner, attachExec.patches());
                    }
                }
            }
        }

        try {
            AssemblyCirculationConstraints.validatePatches(result, circulation);
        } catch (AssemblyCirculationConstraints.Conflict conflict) {
            // Typology shells / castle keeps often re-carve stair shafts after STAIR_SYSTEM
            // capture; hard-failing the whole typology building is worse than a soft warning.
            // Ordinary compositional plans still hard-fail so circulation contracts stay binding.
            String msg = conflict.getMessage() == null ? "" : conflict.getMessage();
            // Soften only for sole typology shells — a stadium companion must not weaken
            // circulation hard-fail for a neighbouring residential stair conflict.
            boolean soften = soleTypologyShell
                    || (GenerationCompileContext.current() != null
                    && GenerationCompileContext.current().softensCirculationConflicts());
            if (soften) {
                FormacraftMod.LOGGER.warn(
                        "E_PLAN_CIRCULATION_CONFLICT softened (typology): {}", msg);
                AssemblyCompileDiagnostics.addSoftWarning(
                        "TYPOLOGY_CIRCULATION_OVERLAP",
                        msg,
                        "STRUCTURE",
                        null);
            } else {
                AssemblyCompileDiagnostics.set(new CapabilityGap(
                        "E_PLAN_CIRCULATION_CONFLICT", msg, "components[]",
                        List.of("Separate conflicting components or fix post-processing at stair treads and clearance.")));
                return List.of();
            }
        }
        if (AssemblyCompileDiagnostics.hasGap()) return List.of();
        // Re-validate flat roofs on the final post-process patch list (core + host coverage).
        var finalRoofMissing = FlatRoofCoverageValidator.check(
                flatRoofs, result, roofClearance, authorizedRoofOpeningsByOwner);
        if (finalRoofMissing.isPresent()) {
            var missing = finalRoofMissing.get();
            AssemblyCompileDiagnostics.set(new CapabilityGap("E_FLAT_ROOF_COVERAGE",
                    "平屋顶核心覆盖不完整（后处理终态）：" + missing.source()
                            + ", plan=" + missing.position().toShortString()
                            + ", missing=" + missing.count(), "components[]",
                    List.of("Restore the roof core or remove the conflicting operation; keep courtyard and stair openings explicit.")));
            return List.of();
        }
        if (reportFlatRoofHostGaps(components, slotMap, plan, flatRoofs, result,
                roofClearance, authorizedRoofOpeningsByOwner)) {
            return List.of();
        }
        for (var body : components) {
            if (!"MASS_MAIN".equals(normalizeType(body.componentType()))) continue;
            var slot = slotMap.get(body.slotId());
            if (slot == null) slot = defaultSlot(plan);
            var anchor = slot.anchor();
            var offset = anchor == null ? BlockPos.ORIGIN : new BlockPos(anchor.x(), anchor.y(), anchor.z());
            FloorAccessAudit.inspect(body, offset, result, circulation).ifPresent(audit ->
                    FormacraftMod.LOGGER.info("[FloorAccessAudit] stage=postprocess result={}", audit));
        }
        // Hardening G: prefer occupancy final ownership after postprocess commits
        // (PatchSemanticIndex scope is already closed).
        if (patchOccupancy != null && !patchOccupancy.isEmpty()) {
            ownershipSnapshot = patchOccupancy.toOwnershipMap();
        }
        // Phase 02.4.1 A2/A3 — final spatial hard checks with writer ownership + CLEAR contract.
        var spatialGap = FinalSpatialValidator.validate(
                result, voidSnapshot, ownershipSnapshot, requestedClearCells, authorizedClearCells);
        if (spatialGap.isPresent()) {
            AssemblyCompileDiagnostics.set(spatialGap.get());
            return List.of();
        }
        if (!openingExpectations.isEmpty()) {
            var openingAudit = OpeningMaterialAudit.inspect(openingExpectations, result);
            FormacraftMod.LOGGER.info("[OpeningMaterialAudit] stage=final result={}", openingAudit);
            OpeningMaterialAudit.emitSoftWarnings(openingAudit);
            var openingGap = OpeningMaterialAudit.toCapabilityGap(openingAudit);
            if (openingGap.isPresent()) {
                AssemblyCompileDiagnostics.set(openingGap.get());
                return List.of();
            }
        }

        // All movement proofs must see the same final writes, including roof attachments and carving.
        try {
            com.formacraft.common.generation.component.util.CirculationAnalysisContext.begin(result);
            var finalOccupancy = com.formacraft.common.generation.component.util.CirculationAnalysisContext.occupancy();
            EntranceAccessAudit.report(components, slotMap, finalOccupancy);
            BalconyContactAudit.report(components, slotMap, finalOccupancy);
            if (!StairChainCompiler.validateConnectivity(components, result, slotMap)) return List.of();
            if (!DeclaredInteriorOpeningCompiler.validate(components, result, slotMap)) return List.of();
            if (!ComponentEmitPass.validateBridgeWalkability(components, result, slotMap)) {
                return List.of();
            }
            var circulationGap = BuildingCirculationValidator.validate(plan, components, result, slotMap);
            if (circulationGap.isPresent()) {
                AssemblyCompileDiagnostics.set(circulationGap.get());
                return List.of();
            }
        } finally {
            com.formacraft.common.generation.component.util.CirculationAnalysisContext.end();
        }

        AssemblyCirculationConstraints.publish(circulation);
        if (com.formacraft.common.generation.component.util.RoofCompositionAudit.capturesFinalState()) {
            Map<Long,String> states = new HashMap<>();
            Map<Long,String> finalWriterTypes = new HashMap<>();
            for (var p : finalOccupiedPatches(result)) states.put(
                    com.formacraft.common.generation.component.util.MassBooleanComposition.pack3(p.dx(),p.dy(),p.dz()),p.targetBlock());
            if (patchOccupancy != null) for (var p : finalOccupiedPatches(result)) {
                var record = patchOccupancy.placeAt(new BlockPos(p.dx(),p.dy(),p.dz()));
                if (record != null) finalWriterTypes.put(
                        com.formacraft.common.generation.component.util.MassBooleanComposition.pack3(p.dx(),p.dy(),p.dz()),record.writerType());
            }
            Map<String,Set<Long>> openings = new HashMap<>();
            authorizedRoofOpeningsByOwner.forEach((id,cells) -> {
                Set<Long> packed = new HashSet<>();
                for (var p:cells) packed.add(com.formacraft.common.generation.component.util.MassBooleanComposition
                        .pack3(p.getX(),p.getY(),p.getZ()));
                openings.put(id,packed);
            });
            com.formacraft.common.generation.component.util.RoofCompositionAudit.publishFinalState(
                    new com.formacraft.common.generation.component.util.RoofCompositionAudit.FinalState(
                            ownershipSnapshot,states,finalWriterTypes,
                            new com.google.gson.Gson().toJson(Map.of("components",components,"slots",slotMap)),
                            openings,voidSnapshot,evidenceSurfaces));
        }
        return result;
        } catch(com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault ex) {
            AssemblyCompileDiagnostics.set(ex.gap());
            return List.of();
        }
    }

    /** Last-write-wins occupied cells only (PLACE superseded by REMOVE at the same coordinate). */
    private static List<BlockPatch> finalOccupiedPatches(List<BlockPatch> patches) {
        if (patches == null || patches.isEmpty()) return List.of();
        Map<BlockPos, BlockPatch> last = new LinkedHashMap<>();
        for (BlockPatch patch : patches) {
            if (patch == null) continue;
            last.put(new BlockPos(patch.dx(), patch.dy(), patch.dz()), patch);
        }
        return last.values().stream().filter(GeneratedSurfaceCapture::occupied).toList();
    }

    /** Host coverage for every bindable mass (MASS_MAIN / MASS_SECONDARY / …), not only MASS_MAIN. */
    private static boolean reportFlatRoofHostGaps(
            List<Component> components,
            Map<String, Slot> slotMap,
            LlmPlan plan,
            List<FlatRoofCoverageValidator.Roof> flatRoofs,
            List<BlockPatch> patches,
            Set<BlockPos> roofClearance,
            Map<String, Set<BlockPos>> openingsByOwner
    ) {
        for (var body : components) {
            if (!com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(body)) continue;
            Slot hostSlot = slotMap.get(body.slotId());
            if (hostSlot == null) hostSlot = defaultSlot(plan);
            Vec3i hostAnchor = hostSlot.anchor();
            var hostSemantic = new SemanticComponent(body.componentType(), hostSlot, body,
                    plan.styleProfile(), plan.styleAttributes(), plan.genome());
            var uncovered = FlatRoofCoverageValidator.checkHost(hostSemantic, flatRoofs,
                    hostAnchor == null ? BlockPos.ORIGIN
                            : new BlockPos(hostAnchor.x(), hostAnchor.y(), hostAnchor.z()),
                    patches, roofClearance, openingsByOwner);
            if (uncovered.isPresent()) {
                AssemblyCompileDiagnostics.set(FlatRoofCoverageValidator.hostCoverageGap(
                        getParamString(body.params(), "component_id"), uncovered.get()));
                return true;
            }
        }
        return false;
    }

    /**
     * 索引 slots（便于快速查找）
     */
    static Map<String, Slot> indexSlots(LlmPlan plan) {
        Map<String, Slot> map = new HashMap<>();
        if (plan.layout() == null || plan.layout().slots() == null) {
            return map;
        }

        for (Slot s : plan.layout().slots()) {
            if (s != null && s.slotId() != null) {
                map.put(s.slotId(), s);
            }
        }
        return map;
    }

    /**
     * 创建默认 slot（用于没有显式 slot 的组件）。
     * <p>
     * <b>锚点必须是相对原点 (0,0,0)</b>，而不是 {@code plan.anchor()}。因为编译产出的
     * BlockPatch 契约是“相对 plan.anchor 的偏移”，下游（如 {@code LlmPlanPreviewBuilder}）
     * 会再统一叠加世界锚点 {@code planOrigin}。若这里放绝对锚点，会导致 anchor 被叠加两次，
     * 使建筑整体偏移一个 anchor 的量（远离锚点 + 悬空），进而触发巨量地形填充。
     */
    static Slot defaultSlot(LlmPlan plan) {
        GlobalConstraints.Facing facing = (plan.globalConstraints() != null && plan.globalConstraints().facing() != null)
                ? plan.globalConstraints().facing()
                : null;

        return new Slot(
                "__global__",
                new Vec3i(0, 0, 0),
                facing,
                "default",
                null,
                null
        );
    }

    private static boolean hasTypologyStructureComponent(List<Component> components) {
        if (components == null || components.isEmpty()) {
            return false;
        }
        for (Component c : components) {
            if (c == null) {
                continue;
            }
            if (ComponentSatelliteInference.isWholeBuildingTypology(c)) {
                return true;
            }
        }
        return false;
    }

    static Component inSlotFrame(Component component, String slotId, Map<String, Slot> slotMap) {
        Vec3i zero = new Vec3i(0, 0, 0);
        Vec3i source = slotAnchorOrZero(slotMap, component.slotId(), zero);
        Vec3i destination = slotAnchorOrZero(slotMap, slotId, zero);
        Vec3i position = component.relativePosition();
        if (position == null) return component;
        return new Component(component.componentType(), slotId,
                new Vec3i(position.x() + source.x() - destination.x(),
                        position.y() + source.y() - destination.y(), position.z() + source.z() - destination.z()),
                component.dimensions(), component.features(), component.params());
    }

    static Vec3i slotAnchorOrZero(Map<String, Slot> slotMap, String slotId, Vec3i zero) {
        if (slotMap == null || slotId == null) {
            return zero;
        }
        Slot slot = slotMap.get(slotId);
        if (slot == null || slot.anchor() == null) {
            return zero;
        }
        return slot.anchor();
    }

    /** Prefer dedicated geometry codes when generators prefix IllegalArgumentException messages. */
    private static String paramIdentity(Component c) {
        return ComponentPlanTypes.paramIdentity(c);
    }


    static void realignSatellitesToMass(
            List<Component> components,
            LlmPlan plan,
            Map<String, Slot> slotMap,
            Set<String> assemblyPrimarySlots
    ) {
        ComponentSatelliteAligner.realignSatellitesToMass(components, plan, slotMap, assemblyPrimarySlots);
    }

    static Component alignFacadeToMass(
            Component llmFacade,
            Component mass,
            LlmPlan plan,
            GlobalConstraints.Facing facing
    ) {
        return ComponentSatelliteAligner.alignFacadeToMass(llmFacade, mass, plan, facing);
    }

    static Component alignEntranceToMass(
            Component llmEntrance,
            Component mass,
            LlmPlan plan,
            GlobalConstraints.Facing facing
    ) {
        return ComponentSatelliteAligner.alignEntranceToMass(llmEntrance, mass, plan, facing);
    }

    static Component alignStairEntrance(Component door, Component mass, LlmPlan plan) {
        return ComponentSatelliteAligner.alignStairEntrance(door, mass, plan);
    }



    // --- PR4 forwarders (tests / validators) ---
    static boolean isSoftGenerationFailure(Component c) {
        return ComponentEmitPass.isSoftGenerationFailure(c);
    }

    static int compilationPriority(Component c) {
        return ComponentEmitPass.compilationPriority(c);
    }

    static String geometryConstraintCode(String message) {
        return ComponentEmitPass.geometryConstraintCode(message);
    }

    static void maybeWarnIrregularGableSeal(Component roof, SemanticComponent semantic) {
        ComponentEmitPass.maybeWarnIrregularGableSeal(roof, semantic);
    }

    // --- PR2 forwarders (tests / Aligner compatibility) ---
    static ComponentSatelliteInference.PreparedComponents prepareComponents(
            LlmPlan plan, Map<String, Slot> slotMap, boolean allowAssemblyFacade) {
        return ComponentSatelliteInference.prepareComponents(plan, slotMap, allowAssemblyFacade);
    }

    static List<Component> applyTypologyExclusiveFilter(List<Component> components) {
        return ComponentSatelliteInference.applyTypologyExclusiveFilter(components);
    }

    static boolean isResolvedPartRoof(Component roof, List<Component> components, LlmPlan plan) {
        return ComponentSatelliteInference.isResolvedPartRoof(roof, components, plan);
    }

    static Component normalizeComponent(Component component) {
        return ComponentSatelliteInference.normalizeComponent(component);
    }

    static Component makeFacadeComponent(Component base, String slotId) {
        return ComponentSatelliteInference.makeFacadeComponent(base, slotId);
    }

    static Component makeEntranceComponent(LlmPlan plan, Component base, String slotId, GlobalConstraints.Facing facing) {
        return ComponentSatelliteInference.makeEntranceComponent(plan, base, slotId, facing);
    }

    static Component makeRoofComponent(LlmPlan plan, Component base, String slotId) {
        return ComponentSatelliteInference.makeRoofComponent(plan, base, slotId);
    }

    static Component makeCrownComponent(LlmPlan plan, Component base, Component roof, String slotId) {
        return ComponentSatelliteInference.makeCrownComponent(plan, base, roof, slotId);
    }

    static Component applyRoofGrammar(LlmPlan plan, Component roof) {
        return ComponentSatelliteInference.applyRoofGrammar(plan, roof);
    }

    static Component findRoofForSlot(List<Component> primary, List<Component> inferred, String slotKey) {
        return ComponentSatelliteInference.findRoofForSlot(primary, inferred, slotKey);
    }

    static ComponentSatelliteInference.HostPick resolveUnboundHost(Component mass, List<Component> primary, Component satellite) {
        return ComponentSatelliteInference.resolveUnboundHost(mass, primary, satellite);
    }

    static OpeningDelegation collectOpeningDelegation(Component mass, List<Component> primary,
                                                       List<Component> inferred, String wantedType) {
        return ComponentSatelliteInference.collectOpeningDelegation(mass, primary, inferred, wantedType);
    }

    static Component findBoundSatellite(Component mass, List<Component> primary, List<Component> inferred, String wantedType) {
        return ComponentSatelliteInference.findBoundSatellite(mass, primary, inferred, wantedType);
    }

    static String normalizeComponentType(String value, boolean allowUnknown) {
        return ComponentPlanTypes.normalizeComponentType(value, allowUnknown);
    }

    static String inferFallbackType(String type) {
        return ComponentPlanTypes.inferFallbackType(type);
    }

    private static String paramString(Map<String, Object> params, String... keys) {
        return ComponentPlanTypes.paramString(params, keys);
    }



    private static String slotKey(Component c) {
        return ComponentPlanTypes.slotKey(c);
    }

    private static String normalizeType(String value) {
        return ComponentPlanTypes.normalizeType(value);
    }

    private static boolean isMassType(String type) {
        return ComponentPlanTypes.isMassType(type);
    }

    private static boolean isRoofType(String type) {
        return ComponentPlanTypes.isRoofType(type);
    }

    private static boolean isCrownType(String type) {
        return ComponentPlanTypes.isCrownType(type);
    }


    static Vec3i resolveMassOrigin(Component base) {
        return ComponentFootprintUtil.resolveMinCornerOrigin(base);
    }


    private static Boolean getParamBoolean(Map<String, Object> params, String... keys) {
        return ComponentPlanTypes.getParamBoolean(params, keys);
    }

    private static String getParamString(Map<String, Object> params, String... keys) {
        return ComponentPlanTypes.getParamString(params, keys);
    }

    /**
     * Roof continuity must see physical joins after facade/opening overwrite.
     * Shape audit stays on roof-owned (and postprocess) cells only.
     */
    private static boolean belongsToRoofAudit(
            BlockPatch patch,
            String roofIdentity,
            String roofHost,
            int roofBaseY,
            PatchOccupancyIndex occupancy,
            boolean includePhysicalJoins
    ) {
        if (patch == null || !GeneratedSurfaceCapture.occupied(patch)) return false;
        if (patch.dy() < roofBaseY) return false;
        if (occupancy == null || roofIdentity == null) return true;
        var record = occupancy.placeAt(new BlockPos(patch.dx(), patch.dy(), patch.dz()));
        if (record == null || record.owner() == null) return true;
        String ownerId = getParamString(record.owner().params(), "component_id");
        if (roofIdentity.equals(ownerId)) return true;
        String writerType = record.writerType() == null ? "" : record.writerType();
        if (writerType.startsWith("POSTPROCESS")) return true;
        if (!includePhysicalJoins) return false;
        // Other roofs must not inflate this roof's slope graph.
        if (writerType.startsWith("ROOF")) return false;
        if (roofHost != null) {
            if (roofHost.equals(ownerId)
                    || roofHost.equals(getParamString(record.owner().params(), "host_id"))) {
                return true;
            }
        }
        return writerType.startsWith("FACADE")
                || writerType.contains("WINDOW")
                || writerType.contains("DOOR")
                || writerType.contains("ENTRANCE")
                || writerType.startsWith("STAIR")
                || writerType.contains("CHIMNEY")
                || writerType.startsWith("DECOR");
    }

    /**
     * Strict shell voxels for overhang continuity: this roof's ownership only.
     * Sibling ROOF writers (cross junctions), POSTPROCESS cornice, ENTRANCE/DECOR
     * must not seed another roof's eave graph.
     */
    private static boolean belongsToRoofSurface(
            BlockPatch patch,
            String roofIdentity,
            int roofBaseY,
            PatchOccupancyIndex occupancy
    ) {
        return belongsToRoofSurface(patch, roofIdentity, roofBaseY, Integer.MAX_VALUE, occupancy);
    }

    private static boolean belongsToRoofSurface(
            BlockPatch patch,
            String roofIdentity,
            int roofBaseY,
            int roofMaxYExclusive,
            PatchOccupancyIndex occupancy
    ) {
        if (patch == null || !GeneratedSurfaceCapture.occupied(patch)) return false;
        if (patch.dy() < roofBaseY) return false;
        if (occupancy == null || roofIdentity == null) return true;
        var record = occupancy.placeAt(new BlockPos(patch.dx(), patch.dy(), patch.dz()));
        if (record == null || record.owner() == null) return true;
        String ownerId = getParamString(record.owner().params(), "component_id");
        if (roofIdentity.equals(ownerId)) return true;
        String wt = record.writerType() == null ? "" : record.writerType();
        return wt.contains("MATERIALVARIATION") && patch.dy() < roofMaxYExclusive;
    }

    private static boolean hasSoftWarningFor(String code, String componentId) {
        if (code == null || code.isBlank()) return false;
        for (var w : AssemblyCompileDiagnostics.softWarnings()) {
            if (w == null || !code.equals(w.code())) continue;
            if (componentId == null || componentId.isBlank()) return true;
            if (componentId.equals(w.componentId())) return true;
        }
        return false;
    }

    /** Parse continuity gap column=x, y, z and test seam proximity (Task A5). */
    private static boolean continuityNearComposedSeam(String roofId, String message) {
        if (roofId == null || message == null) return false;
        int marker = message.lastIndexOf("column=");
        if (marker < 0) return false;
        String col = message.substring(marker + "column=".length()).trim();
        String[] parts = col.split("[,\\s]+");
        if (parts.length < 3) return false;
        try {
            int cx = Integer.parseInt(parts[0]);
            int cz = Integer.parseInt(parts[2]);
            return com.formacraft.common.generation.component.util.RoofCompositionAudit
                    .isNearComposedSeam(roofId, cx, cz, 1);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    /**
     * Soft-omit shape only when the failing section's error span itself is seam-dominated (A5).
     * A single seam cell at one end must not waive slope errors at the opposite end.
     */
    private static boolean shapeNearComposedSeam(
            String roofId,
            Component roof,
            BlockPos offset,
            RoofShapeAudit.Result audit
    ) {
        if (roofId == null || roof == null || audit == null) return false;
        if (!com.formacraft.common.generation.component.util.RoofCompositionAudit.isComposedRoof(roofId)) {
            return false;
        }
        if (roof.relativePosition() == null || roof.dimensions() == null) return false;
        int ox = roof.relativePosition().x() + (offset == null ? 0 : offset.getX());
        int oz = roof.relativePosition().z() + (offset == null ? 0 : offset.getZ());
        int w = Math.max(1, roof.dimensions().width());
        int d = Math.max(1, roof.dimensions().depth());
        int section = audit.sectionIndex();
        boolean alongDepth = com.formacraft.common.generation.component.impl.RoofGenerator
                .resolveGableAlongDepth(roof.params(), w, d);
        if (section < 0) {
            // Unknown section: require majority of footprint cells near seam.
            int near = 0;
            int total = Math.max(1, w * d);
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    if (com.formacraft.common.generation.component.util.RoofCompositionAudit
                            .isNearComposedSeam(roofId, ox + x, oz + z, 0)) {
                        near++;
                    }
                }
            }
            return near * 2 >= total;
        }
        int near = 0;
        int total = 0;
        if (alongDepth) {
            int z = oz + section;
            for (int x = ox; x < ox + w; x++) {
                total++;
                if (com.formacraft.common.generation.component.util.RoofCompositionAudit
                        .isNearComposedSeam(roofId, x, z, 0)) {
                    near++;
                }
            }
        } else {
            int x = ox + section;
            for (int z = oz; z < oz + d; z++) {
                total++;
                if (com.formacraft.common.generation.component.util.RoofCompositionAudit
                        .isNearComposedSeam(roofId, x, z, 0)) {
                    near++;
                }
            }
        }
        // Require ≥50% of the section column/row to sit on the seam band (dilate=0).
        return total > 0 && near * 2 >= total;
    }

    /**
     * Staged continuity diagnosis: compare full post-process solids vs ownership-filtered
     * roof patches at the failing column and its +X/+Z neighbours (Y sets + owners).
     */
    private static void diagnoseRoofContinuityFailure(
            Component roof,
            String roofIdentity,
            String roofHost,
            BlockPos offset,
            List<BlockPatch> allPatches,
            List<BlockPatch> roofPatches,
            PatchOccupancyIndex occupancy,
            CapabilityGap gap
    ) {
        if (roof == null || gap == null || gap.message() == null) return;
        String msg = gap.message();
        int marker = msg.lastIndexOf("column=");
        if (marker < 0) return;
        String col = msg.substring(marker + "column=".length()).trim();
        String[] parts = col.split("[,\\s]+");
        if (parts.length < 3) return;
        int cx, cz;
        try {
            cx = Integer.parseInt(parts[0]);
            cz = Integer.parseInt(parts[2]);
        } catch (NumberFormatException ignored) {
            return;
        }
        int baseY = roof.relativePosition() == null ? 0
                : roof.relativePosition().y() + (offset == null ? 0 : offset.getY());
        String roofType = getParamString(roof.params(), "roof_type", "roofType");
        FormacraftMod.LOGGER.warn(
                "[RoofContinuityDiag] id={} host={} roofType={} baseY={} allPatches={} roofPatches={} gap={}",
                roofIdentity, roofHost, roofType, baseY,
                allPatches == null ? 0 : allPatches.size(),
                roofPatches == null ? 0 : roofPatches.size(),
                gap.message());
        for (int[] d : new int[][]{{0, 0}, {1, 0}, {0, 1}}) {
            int x = cx + d[0];
            int z = cz + d[1];
            var fullYs = new TreeSet<Integer>();
            var roofYs = new TreeSet<Integer>();
            var owners = new LinkedHashMap<Integer, String>();
            if (allPatches != null) {
                for (var p : allPatches) {
                    if (p == null || p.dx() != x || p.dz() != z || p.dy() < baseY) continue;
                    if (!GeneratedSurfaceCapture.occupied(p)) continue;
                    fullYs.add(p.dy());
                    var record = occupancy == null ? null
                            : occupancy.placeAt(new BlockPos(p.dx(), p.dy(), p.dz()));
                    String ownerLabel = "null";
                    if (record != null) {
                        String oid = record.owner() == null ? "-"
                                : getParamString(record.owner().params(), "component_id");
                        ownerLabel = record.writerType() + ":" + oid;
                    }
                    owners.putIfAbsent(p.dy(), ownerLabel);
                }
            }
            if (roofPatches != null) {
                for (var p : roofPatches) {
                    if (p == null || p.dx() != x || p.dz() != z || p.dy() < baseY) continue;
                    if (!GeneratedSurfaceCapture.occupied(p)) continue;
                    roofYs.add(p.dy());
                }
            }
            FormacraftMod.LOGGER.warn(
                    "[RoofContinuityDiag] col=({},{}) fullYs={} roofYs={} owners={}",
                    x, z, fullYs, roofYs, owners);
        }
    }

    private static boolean isExplicitTrueParam(Map<String, Object> params, String key) {
        if (params == null || key == null) return false;
        Object raw = params.get(key);
        if (raw instanceof Boolean b) return b;
        if (raw instanceof String s) return "true".equalsIgnoreCase(s.trim());
        return false;
    }

    /**
     * Phase 02.4.3-C.4.1 Task 7: Shared-edge design-authority arbitration across participating roofs.
     *
     * <p>Decouples geometric ownership from construction authorization:
     * <ul>
     *   <li>Neither authored -> emit nothing.</li>
     *   <li>Only one participating roof authored (regardless of lex-order!) -> execute that roof's design.</li>
     *   <li>Both authored identically -> deduplicate &amp; execute once on canonical lex-smaller roof.</li>
     *   <li>Both authored differently -> preserve {@code USER_EXPLICIT} over {@code AI_PLANNED};
     *       emit explicit {@code E_ROOF_COMPONENT_CONFLICT} at equal priority.</li>
     * </ul>
     */
    private static CapabilityGap arbitrateSharedEdgeAuthority(
            Map<String, Component> roofById,
            com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver.GroupIntersectionResult groupSolved,
            Map<String, com.formacraft.common.generation.component.util.RoofTopology.RoofTopologyNetwork> boundTopos,
            Map<String, Set<String>> suppressedRidgeOut,
            Map<String, Set<String>> suppressedTopoOut
    ) {
        // Parse each roof's topology component specs once (invalid specs are surfaced by RoofTopologyComponentExecutor).
        Map<String, List<com.formacraft.common.generation.component.util.RoofTopologyComponentContract.Spec>> specsByRoof = new HashMap<>();
        for (var re : roofById.entrySet()) {
            Component roofComp = re.getValue();
            if (roofComp == null || roofComp.params() == null) continue;
            try {
                String fb = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily
                        .rawAuthoredRoofBlock(roofComp.params());
                var parsed = com.formacraft.common.generation.component.util.RoofTopologyComponentContract
                        .parse(roofComp.params(), fb);
                specsByRoof.put(re.getKey(), parsed);
            } catch (Exception ignored) {
                specsByRoof.put(re.getKey(), List.of());
            }
        }

        for (var entry : groupSolved.sharedEdgeParticipants().entrySet()) {
            String edgeId = entry.getKey();
            List<String> participants = entry.getValue();
            if (participants == null || participants.size() < 2) continue;

            // Phase 02.4.3-D.2 Task 0.5: Arbitrate roof_topology_components and roof_ridge_components
            // as INDEPENDENT claim layers (never promoting AI_PLANNED via an unrelated USER_EXPLICIT layer,
            // and allowing compatible ridge + edge-sweep declarations to coexist on the same shared edge!).
            record AuthClaim(String roofId, int authorityRank, boolean explicitNone,
                             List<Map<String, Object>> normalizedSpecs) {}
            List<AuthClaim> topoClaims = new ArrayList<>();
            List<AuthClaim> ridgeClaims = new ArrayList<>();

            for (String pid : participants) {
                var topo = boundTopos.get(pid);
                if (topo == null) continue;
                com.formacraft.common.generation.component.util.RoofTopology.RoofEdge edge = null;
                for (var e : topo.edges()) {
                    if (edgeId.equals(e.id())) { edge = e; break; }
                }
                if (edge == null) continue;
                Component rc = roofById.get(pid);
                Map<String, Object> rParams = rc == null ? null : rc.params();

                // Layer 1: roof_topology_components (including explicit "none" opt-out)
                if (com.formacraft.common.generation.component.util.RoofTopologyComponentContract.isExplicitNone(rParams)) {
                    int rank = roofComponentAuthorityRank(rParams, "roof_topology_components");
                    topoClaims.add(new AuthClaim(pid, rank, true, List.of()));
                } else {
                    List<com.formacraft.common.generation.component.util.RoofTopologyComponentContract.Spec> specs =
                            specsByRoof.getOrDefault(pid, List.of());
                    List<Map<String, Object>> matchingTopo = new ArrayList<>();
                    for (var sp : specs) {
                        if (specTargetsSharedEdge(sp, edge)) {
                            matchingTopo.add(sp.toMap());
                        }
                    }
                    if (!matchingTopo.isEmpty()) {
                        int rank = roofComponentAuthorityRank(rParams, "roof_topology_components");
                        topoClaims.add(new AuthClaim(pid, rank, false, matchingTopo));
                    }
                }

                // Layer 2: roof_ridge_components (exact AND semantics matching RoofRidgeComponentExecutor.selectTargetEdges)
                if (rParams != null && (rParams.containsKey("roof_ridge_components") || rParams.containsKey("roofRidgeComponents"))) {
                    Object rawRidge = rParams.containsKey("roof_ridge_components")
                            ? rParams.get("roof_ridge_components") : rParams.get("roofRidgeComponents");
                    if (Boolean.FALSE.equals(rawRidge)
                            || (rawRidge instanceof String rs && "none".equalsIgnoreCase(rs.trim()))) {
                        int rank = roofComponentAuthorityRank(rParams, "roof_ridge_components");
                        ridgeClaims.add(new AuthClaim(pid, rank, true, List.of()));
                    } else {
                        try {
                            String fb = com.formacraft.common.generation.component.util.RoofSurfaceVoxelizer.MaterialFamily
                                    .rawAuthoredRoofBlock(rParams);
                            var ridgeSpecs = com.formacraft.common.generation.component.util.RoofRidgeComponentContract
                                    .parse(rParams, fb);
                            List<Map<String, Object>> matchingRidge = new ArrayList<>();
                            for (var rsp : ridgeSpecs) {
                                boolean hasIds = !rsp.targetEdges().isEmpty();
                                boolean hasKinds = !rsp.targetEdgeKinds().isEmpty();
                                boolean targetsEdge;
                                if (hasIds || hasKinds) {
                                    boolean idOk = !hasIds || rsp.targetEdges().contains(edgeId)
                                            || rsp.targetEdges().contains(edge.effectiveSourceEdgeId());
                                    boolean kindOk = !hasKinds || rsp.targetEdgeKinds().contains(edge.kind().name());
                                    targetsEdge = idOk && kindOk;
                                } else {
                                    targetsEdge = rsp.role() == com.formacraft.common.generation.component.util.RoofRidgeComponentContract.Role.HIP_RIDGE
                                            && edge.kind() == com.formacraft.common.generation.component.util.RoofTopology.EdgeKind.HIP_RIDGE;
                                }
                                if (targetsEdge) {
                                    Map<String, Object> rm = new LinkedHashMap<>();
                                    rm.put("_source", "roof_ridge_components");
                                    rm.put("role", rsp.role().name());
                                    rm.put("material", rsp.material());
                                    rm.put("capMaterial", rsp.capMaterial());
                                    rm.put("width", rsp.width());
                                    rm.put("widthAuthored", rsp.widthAuthored());
                                    rm.put("height", rsp.height());
                                    rm.put("profile", rsp.profile().name());
                                    rm.put("placementMode", rsp.placementMode().name());
                                    rm.put("spacing", rsp.spacing());
                                    rm.put("endStyle", rsp.endStyle().name());
                                    rm.put("strictAttachment", rsp.strictAttachment());
                                    matchingRidge.add(rm);
                                }
                            }
                            if (!matchingRidge.isEmpty()) {
                                int rank = roofComponentAuthorityRank(rParams, "roof_ridge_components");
                                ridgeClaims.add(new AuthClaim(pid, rank, false, matchingRidge));
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }

            // Arbitrate each claim layer independently.
            for (int layer = 0; layer < 2; layer++) {
                List<AuthClaim> claims = (layer == 0) ? topoClaims : ridgeClaims;
                Map<String, Set<String>> targetSuppressed = (layer == 0) ? suppressedTopoOut : suppressedRidgeOut;
                String paramPath = (layer == 0)
                        ? "components[].params.roof_topology_components"
                        : "components[].params.roof_ridge_components";
                if (claims.size() <= 1) continue;

                claims.sort(java.util.Comparator.comparingInt(AuthClaim::authorityRank).reversed()
                        .thenComparing(AuthClaim::roofId));
                AuthClaim top = claims.get(0);
                boolean allIdentical = claims.stream().allMatch(c ->
                        c.explicitNone() == top.explicitNone() && c.normalizedSpecs().equals(top.normalizedSpecs()));
                if (allIdentical) {
                    String canonical = claims.stream().map(AuthClaim::roofId).min(String::compareTo).orElse(top.roofId());
                    for (AuthClaim c : claims) {
                        if (!c.roofId().equals(canonical)) {
                            targetSuppressed.computeIfAbsent(c.roofId(), k -> new HashSet<>()).add(edgeId);
                        }
                    }
                    continue;
                }

                AuthClaim second = claims.get(1);
                if (top.authorityRank() > second.authorityRank()) {
                    for (int i = 1; i < claims.size(); i++) {
                        targetSuppressed.computeIfAbsent(claims.get(i).roofId(), k -> new HashSet<>()).add(edgeId);
                    }
                } else {
                    String detail = (top.explicitNone() || second.explicitNone())
                            ? "Explicit 'none' opt-out conflicts with component declaration on shared edge '" + edgeId
                                    + "' between roofs " + top.roofId() + " and " + second.roofId()
                            : "Conflicting component declarations on shared edge '" + edgeId
                                    + "' between roofs " + top.roofId() + " and " + second.roofId()
                                    + " at equal design authority";
                    return new CapabilityGap(
                            "E_ROOF_COMPONENT_CONFLICT",
                            detail,
                            paramPath,
                            List.of("Author the shared edge component on one roof, align both declarations identically, or mark the authoritative one USER_EXPLICIT"));
                }
            }
        }
        return null;
    }

    private static boolean specTargetsSharedEdge(
            com.formacraft.common.generation.component.util.RoofTopologyComponentContract.Spec spec,
            com.formacraft.common.generation.component.util.RoofTopology.RoofEdge edge
    ) {
        if (spec.kind() == com.formacraft.common.generation.component.util.RoofTopologyComponentContract.Kind.GABLE_INFILL) {
            return false;
        }
        if (spec.kind() == com.formacraft.common.generation.component.util.RoofTopologyComponentContract.Kind.LIBRARY_INSTANCE
                && spec.attachmentDomain() != com.formacraft.common.generation.component.util.RoofTopologyComponentContract.AttachmentDomain.EDGE) {
            return false;
        }
        boolean hasIds = !spec.targetIds().isEmpty();
        boolean hasKinds = !spec.targetEdgeKinds().isEmpty();
        if (hasIds || hasKinds) {
            boolean idOk = !hasIds || spec.targetIds().contains(edge.id());
            boolean kindOk = !hasKinds || spec.targetEdgeKinds().contains(edge.kind().name());
            return idOk && kindOk;
        }
        return edge.kind() == com.formacraft.common.generation.component.util.RoofTopology.EdgeKind.EAVE
                || edge.kind() == com.formacraft.common.generation.component.util.RoofTopology.EdgeKind.INNER_EAVE;
    }

    private static int roofComponentAuthorityRank(Map<String, Object> params, String key) {
        if (params == null) return 1;
        Object dsRaw = params.get("design_sources");
        if (dsRaw instanceof Map<?, ?> ds) {
            Object src = ds.get(key);
            if (src != null) {
                String s = String.valueOf(src).trim().toUpperCase(java.util.Locale.ROOT);
                if (s.contains("USER_EXPLICIT")) return 3;
                if (s.contains("AI_PLANNED")) return 2;
            }
        }
        return 1;
    }

    // ── Phase 02.4.3-D.0 Task 1 & Tasks 4–6: Snapshot Scope & Per-Tier Envelope Audit ───────────

    private static final ThreadLocal<com.formacraft.server.asset.ComponentLibrarySnapshot> ACTIVE_LIBRARY_SNAPSHOT =
            new ThreadLocal<>();

    /**
     * Executes {@code action} with a pre-captured immutable {@link com.formacraft.server.asset.ComponentLibrarySnapshot}
     * bound for pure deterministic compilation (never touches disk or live player sessions).
     */
    public static <T> T withLibrarySnapshot(
            com.formacraft.server.asset.ComponentLibrarySnapshot snapshot,
            java.util.function.Supplier<T> action
    ) {
        var prev = ACTIVE_LIBRARY_SNAPSHOT.get();
        ACTIVE_LIBRARY_SNAPSHOT.set(snapshot);
        try {
            return action.get();
        } finally {
            if (prev == null) ACTIVE_LIBRARY_SNAPSHOT.remove();
            else ACTIVE_LIBRARY_SNAPSHOT.set(prev);
        }
    }

    private static com.formacraft.server.asset.ComponentLibrarySnapshot resolveActiveLibrarySnapshot() {
        var s = ACTIVE_LIBRARY_SNAPSHOT.get();
        return s != null ? s : com.formacraft.server.asset.ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
    }

    private static final ThreadLocal<Integer> INTERSECTION_SAMPLE_BUDGET_OVERRIDE = new ThreadLocal<>();

    /**
     * Executes {@code action} with a bounded compile-wide intersection sample budget (Phase D.1 Task 0.4),
     * enabling deterministic end-to-end verification of {@code PARTIAL_BUDGET_REACHED} through real compilation.
     */
    public static <T> T withIntersectionSampleBudget(int maxSamples, java.util.function.Supplier<T> action) {
        Integer prev = INTERSECTION_SAMPLE_BUDGET_OVERRIDE.get();
        INTERSECTION_SAMPLE_BUDGET_OVERRIDE.set(maxSamples);
        try {
            return action.get();
        } finally {
            if (prev == null) INTERSECTION_SAMPLE_BUDGET_OVERRIDE.remove();
            else INTERSECTION_SAMPLE_BUDGET_OVERRIDE.set(prev);
        }
    }

    private static int resolveIntersectionSampleBudget() {
        Integer override = INTERSECTION_SAMPLE_BUDGET_OVERRIDE.get();
        return (override != null && override > 0)
                ? override
                : com.formacraft.common.generation.component.util.CompositeRoofIntersectionSolver.MAX_COMPILE_INTERSECTION_SAMPLES;
    }

    private static boolean hasActiveRidgeComponents(Map<String, Object> params) {
        if (params == null) return false;
        Object raw = params.containsKey("roof_ridge_components")
                ? params.get("roof_ridge_components") : params.get("roofRidgeComponents");
        if (raw == null) return false;
        if (raw instanceof String s) return !s.trim().isEmpty() && !"none".equalsIgnoreCase(s.trim());
        if (raw instanceof java.util.Collection<?> col) return !col.isEmpty();
        return true;
    }

    private static void recordRoofTierEnvelope(
            String roofId,
            String hostId,
            com.formacraft.common.generation.component.util.MultiTierRoofContract.TierSpec tierSpec,
            String roofType,
            List<BlockPatch> roofPatches,
            Set<BlockPos> occludedColumns,
            boolean incompleteIntersection,
            List<String> actualPenetratedHostIds
    ) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int count = 0;
        for (BlockPatch p : roofPatches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            minX = Math.min(minX, p.dx()); maxX = Math.max(maxX, p.dx());
            minY = Math.min(minY, p.dy()); maxY = Math.max(maxY, p.dy());
            minZ = Math.min(minZ, p.dz()); maxZ = Math.max(maxZ, p.dz());
            count++;
        }
        if (count == 0) return;
        List<String> penetrated = actualPenetratedHostIds == null ? List.of() : List.copyOf(actualPenetratedHostIds);
        com.formacraft.common.generation.component.util.RoofCompositionAudit.recordTierEnvelope(
                new com.formacraft.common.generation.component.util.MultiTierRoofContract.TierEnvelope(
                        roofId, hostId, tierSpec, roofType,
                        minX, maxX, minY, maxY, minZ, maxZ,
                        count, occludedColumns == null ? 0 : occludedColumns.size(),
                        incompleteIntersection, penetrated));
    }
}
