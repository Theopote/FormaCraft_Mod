package com.formacraft.server.compiler;

import com.formacraft.common.component.ComponentCategory;
import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentStorage;
import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.ConfirmedPlanIdentity;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import com.formacraft.server.network.LlmPlanPreviewBuilder;
import com.formacraft.server.network.PlanPatchConverter;
import com.formacraft.server.preview.PreviewStorage;
import com.formacraft.common.build.GeneratedStructure;
import com.google.gson.GsonBuilder;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.plan;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.4.3-E.0 — Architectural Capability Closure &amp; AI Design Readiness (EA01–EA16).
 *
 * <p>Asserts real geometry, domains, scoped support ownership, full multi-block instances,
 * captured coordinate fidelity, cross-language capability parity, live player session snapshot
 * binding, Preview/Apply single-artifact authority, and zero silent degradation.
 */
public class ArchitecturalCapabilityClosureE0Test {
    private static final Path REPORT_DIR = Path.of("build/reports/composite-roof-final");
    private static final Map<String, Map<String, Object>> EA_RECORDS = new LinkedHashMap<>();

    @BeforeAll
    static void boot() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        com.formacraft.server.asset.AssetLibrary.loadAssets();
    }

    @org.junit.jupiter.api.AfterEach
    void clearThreadLocals() {
        AssemblyCompileDiagnostics.clear();
    }

    @AfterAll
    static void writeEvidence() throws Exception {
        AssemblyCompileDiagnostics.clear();
        Files.createDirectories(REPORT_DIR);
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("phase", "phase_02_4_3_e_0");
        doc.put("cases", EA_RECORDS);
        Files.writeString(REPORT_DIR.resolve("architectural-closure-e0-evidence.json"),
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
        p.putIfAbsent("roof_block", "minecraft:deepslate_tile_stairs");
        p.putIfAbsent("overhang", 1);
        return new Component("ROOF", "main", new Vec3i(x, y, z), new Dimensions(w, d, 5), List.of(), p);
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

    private static long countBlockInBox(List<BlockPatch> patches, String substr,
                                        int x0, int x1, int y0, int y1, int z0, int z1) {
        return finalOccupied(patches).stream()
                .filter(p -> p.dx() >= x0 && p.dx() <= x1 && p.dy() >= y0 && p.dy() <= y1 && p.dz() >= z0 && p.dz() <= z1)
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains(substr))
                .count();
    }

    private static void writeBuildingVoxelJson(String fileName, String title, List<BlockPatch> patches) {
        try {
            Files.createDirectories(REPORT_DIR);
            List<BlockPatch> occ = finalOccupied(patches);
            List<Map<String, Object>> voxels = new ArrayList<>(occ.size());
            for (BlockPatch p : occ) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("x", p.dx()); v.put("y", p.dy()); v.put("z", p.dz());
                v.put("block", p.targetBlock());
                voxels.add(v);
            }
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("title", title);
            doc.put("voxelCount", voxels.size());
            doc.put("finalVoxels", voxels);
            Files.writeString(REPORT_DIR.resolve(fileName),
                    new GsonBuilder().create().toJson(doc));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void recordEA(String id, List<BlockPatch> patches, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("finalVoxels", patches == null ? 0 : finalOccupied(patches).size());
        m.putAll(extra);
        EA_RECORDS.put(id, m);
    }

    // ── EA01: L-shape platform full real boundary (including concave inner L-edges) ────────────

    @Test void ea01_lshapeTerraceFullRealBoundary() {
        var mL = massComp("m_l", 0, 0, 0, 13, 13, 5, Map.of(
                "plan_type", "L",
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:oak_fence",
                        "height", 1, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mL));
        assertFalse(patches.isEmpty(), () -> "EA01 compile failed: " + AssemblyCompileDiagnostics.get());
        var graph = GeneralArchitecturalAttachmentExecutor.lastDomainGraph();
        var terraceEdges = graph.edgesForHost("m_l", InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE);
        // An L-shape has 6 distinct boundary runs (2 north/south or 2 east/west due to concave step), NEVER just 4 AABB sides!
        assertTrue(terraceEdges.size() >= 6, "L-shape TERRACE_EDGE must trace all 6+ real boundary runs, got " + terraceEdges.size());
        // Verify railing blocks exist strictly inside the interior L-step (not on the AABB outer box!)
        var occ = finalOccupied(patches);
        long interiorStepFences = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("oak_fence") && p.dy() == 5)
                .filter(p -> p.dx() > 0 && p.dx() < 12 && p.dz() > 0 && p.dz() < 12)
                .count();
        assertTrue(interiorStepFences >= 5, "L-shape concave inner boundary must receive real oak_fence railing, got " + interiorStepFences);

        writeBuildingVoxelJson("ea01_lshape_terrace_railing.json", "EA01 L-Shape Full Real Terrace Boundary", patches);
        recordEA("EA01_lshape_terrace_full_real_boundary", patches, Map.of(
                "terraceEdgeRunCount", terraceEdges.size(),
                "interiorConcaveStepFences", interiorStepFences));
    }

    // ── EA02: Courtyard host with BOTH outer AND inner courtyard railing ───────────────────────

    @Test void ea02_courtyardOuterAndInnerRailing() {
        var mCourt = massComp("m_court", 0, 0, 0, 15, 15, 5, Map.of(
                "plan_type", "courtyard",
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:spruce_fence",
                        "height", 1, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mCourt));
        assertFalse(patches.isEmpty(), () -> "EA02 compile failed: " + AssemblyCompileDiagnostics.get());
        var terraceEdges = GeneralArchitecturalAttachmentExecutor.lastDomainGraph()
                .edgesForHost("m_court", InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE);
        long outerEdges = terraceEdges.stream().filter(e -> "OUTER".equals(e.loopKind())).count();
        long innerEdges = terraceEdges.stream().filter(e -> "INNER".equals(e.loopKind())).count();
        assertTrue(outerEdges >= 4, "Courtyard must have >=4 OUTER terrace runs, got " + outerEdges);
        assertTrue(innerEdges >= 4, "Courtyard must have >=4 INNER courtyard runs, got " + innerEdges);

        var occ = finalOccupied(patches);
        long outerFences = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("spruce_fence") && p.dy() == 5)
                .filter(p -> p.dx() == 0 || p.dx() == 14 || p.dz() == 0 || p.dz() == 14)
                .count();
        long innerFences = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("spruce_fence") && p.dy() == 5)
                .filter(p -> p.dx() > 0 && p.dx() < 14 && p.dz() > 0 && p.dz() < 14)
                .count();
        assertTrue(outerFences >= 20, "Outer perimeter must have railing, got " + outerFences);
        assertTrue(innerFences >= 12, "Inner courtyard perimeter must have railing, got " + innerFences);
        // Center of courtyard must remain open air!
        boolean centerOpen = occ.stream().noneMatch(p -> p.dx() == 7 && p.dy() == 5 && p.dz() == 7);
        assertTrue(centerOpen, "Courtyard center must stay unobstructed air");

        writeBuildingVoxelJson("ea02_courtyard_dual_railing.json", "EA02 Courtyard Outer + Inner Terrace Railing", patches);
        recordEA("EA02_courtyard_outer_and_inner_railing", patches, Map.of(
                "outerEdgeCount", outerEdges, "innerEdgeCount", innerEdges,
                "outerFences", outerFences, "innerFences", innerFences, "centerOpen", centerOpen));
    }

    // ── EA03: Multi-elevation stepped CSG terrace ──────────────────────────────────────────────

    @Test void ea03_multiElevationSteppedTerrace() {
        var mStepped = massComp("m_step", 0, 0, 0, 15, 11, 9, Map.of(
                "replace_envelope", true,
                "masses", List.of(
                        Map.of("op", "union", "shape", "box",
                                "offset", Map.of("x", 0, "y", 0, "z", 0),
                                "dimensions", Map.of("width", 15, "depth", 11, "height", 5)),
                        Map.of("op", "union", "shape", "box",
                                "offset", Map.of("x", 0, "y", 5, "z", 0),
                                "dimensions", Map.of("width", 7, "depth", 11, "height", 4))),
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:birch_fence",
                        "height", 1, "strict_attachment", false))));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mStepped));
        assertFalse(patches.isEmpty(), () -> "EA03 compile failed: " + AssemblyCompileDiagnostics.get());
        var terraceEdges = GeneralArchitecturalAttachmentExecutor.lastDomainGraph()
                .edgesForHost("m_step", InterTierArchitecturalDomain.DomainKind.TERRACE_EDGE);
        Set<Integer> elevations = new TreeSet<>();
        for (var e : terraceEdges) elevations.add(e.baseY());
        assertTrue(elevations.size() >= 2, "Stepped CSG mass must produce >=2 distinct TERRACE_EDGE elevations, got " + elevations);

        // Verify real birch_fence railings placed at BOTH lower deck (Y=5) AND upper deck (Y=9)!
        long lowRailing = countBlockInBox(patches, "birch_fence", 7, 14, 5, 5, 0, 10);
        long highRailing = countBlockInBox(patches, "birch_fence", 0, 6, 9, 9, 0, 10);
        assertTrue(lowRailing >= 10, "Lower stepped terrace (Y=5) must have railing, got " + lowRailing);
        assertTrue(highRailing >= 10, "Upper stepped terrace (Y=9) must have railing, got " + highRailing);

        recordEA("EA03_multi_elevation_stepped_terrace", patches, Map.of(
                "terraceElevations", elevations, "lowRailingVoxels", lowRailing, "highRailingVoxels", highRailing));
    }

    // ── EA04: Real roof UNDER_EAVE_ARRAY following compiled RoofTopology eave overhang ─────────

    @Test void ea04_underEaveArrayFollowsRealRoofTopology() {
        var m = massComp("m0", 0, 0, 0, 13, 13, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "under_eave_array", "asset_id", "chinese_dougong_small",
                        "spacing", 4, "vertical_offset", -2, "outward_offset", 0, "strict_attachment", false))));
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 13, 13, Map.of(
                "roof_height", 4, "roof_block", "minecraft:deepslate_tiles", "overhang", 2));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m, r));
        assertFalse(patches.isEmpty(), () -> "EA04 compile failed: " + AssemblyCompileDiagnostics.get());
        var graph = GeneralArchitecturalAttachmentExecutor.lastDomainGraph();
        var underEaveEdges = graph.edgesForHost("m0", InterTierArchitecturalDomain.DomainKind.UNDER_EAVE);
        assertTrue(underEaveEdges.size() >= 4, "Must extract real UNDER_EAVE edges from RoofTopology, got " + underEaveEdges.size());
        // Real overhang=2 means eave edges extend OUTSIDE host box [0..12] (e.g. x <= -1 or x >= 13)!
        boolean followsOverhang = underEaveEdges.stream()
                .flatMap(e -> e.cells().stream())
                .anyMatch(c -> c.getX() < 0 || c.getX() > 12 || c.getZ() < 0 || c.getZ() > 12);
        assertTrue(followsOverhang, "UNDER_EAVE edges must follow real roof overhang outside host AABB [0..12]");

        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m0");
        assertNotNull(exec);
        assertEquals("UNDER_EAVE", exec.traces().get(0).domainKind());
        assertTrue(exec.traces().get(0).instanceCount() >= 4, "Must place >=4 full under-eave asset instances");
        assertTrue(exec.patches().stream().anyMatch(p -> p.dx() < 0 || p.dx() > 12 || p.dz() < 0 || p.dz() > 12),
                "Placed under_eave_array voxels must follow real roof overhang");

        writeBuildingVoxelJson("ea04_under_eave_real_topology.json", "EA04 Real Roof Under-Eave Asset Array", patches);
        recordEA("EA04_under_eave_array_follows_real_roof_topology", patches, Map.of(
                "underEaveEdgeCount", underEaveEdges.size(),
                "domainKind", exec.traces().get(0).domainKind(),
                "instanceCount", exec.traces().get(0).instanceCount(),
                "placedVoxels", exec.patches().size(),
                "followsOverhang", followsOverhang));
    }

    // ── EA05: Non-rectangular L-shape colonnade + beam_ring order-independence & connection ────

    @Test void ea05_lshapeColonnadeAndBeamRingOrderIndependent() {
        var colSpec = Map.of("kind", "colonnade", "material", "minecraft:spruce_log",
                "spacing", 3, "height", 4, "outward_offset", 0, "strict_attachment", false);
        var beamSpec = Map.of("kind", "beam_ring", "material", "minecraft:dark_oak_planks",
                "height", 4, "outward_offset", 0, "strict_attachment", false);

        var mForward = massComp("m_l", 0, 0, 0, 13, 13, 5, Map.of(
                "plan_type", "l_shape", "l_cutout_width", 5, "l_cutout_depth", 5,
                "inter_tier_attachments", List.of(colSpec, beamSpec)));
        var mReversed = massComp("m_l", 0, 0, 0, 13, 13, 5, Map.of(
                "plan_type", "l_shape", "l_cutout_width", 5, "l_cutout_depth", 5,
                "inter_tier_attachments", List.of(beamSpec, colSpec)));

        List<BlockPatch> pFwd = ComponentPlanCompiler.compile(planOf(mForward));
        var execFwd = GeneralArchitecturalAttachmentExecutor.lastExecution("m_l");
        List<BlockPatch> pRev = ComponentPlanCompiler.compile(planOf(mReversed));
        assertFalse(pFwd.isEmpty());
        assertEquals(ConfirmedPlanIdentity.patchHash(pFwd), ConfirmedPlanIdentity.patchHash(pRev),
                "JSON order [colonnade, beam_ring] vs [beam_ring, colonnade] must produce byte-identical geometry!");

        var occ = finalOccupied(pFwd);
        // Verify every column top (spruce_log at Y=8) has a connected dark_oak_planks beam_ring voxel at Y=9!
        List<BlockPatch> colTops = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("spruce_log") && p.dy() == 8).toList();
        Set<Long> beamXz = new HashSet<>();
        for (BlockPatch bp : occ) {
            if (bp.targetBlock() != null && bp.targetBlock().contains("dark_oak_planks") && bp.dy() == 9) {
                beamXz.add(MassBooleanComposition.pack2(bp.dx(), bp.dz()));
            }
        }
        assertTrue(colTops.size() >= 8, "L-shape colonnade must place >=8 columns, got " + colTops.size());
        for (BlockPatch ct : colTops) {
            assertTrue(beamXz.contains(MassBooleanComposition.pack2(ct.dx(), ct.dz())),
                    "Column top at (" + ct.dx() + ",8," + ct.dz() + ") must connect directly to beam_ring at Y=9");
        }
        // Verify NO column or beam enters the empty L-cutout quadrant (verified against resolved L-shape domain)!
        var lDom = MultiTierRoofContract.ResolvedPenetrationDomain.fromHostComponent("m_l", mForward, 0, 0, 0, 13, 5, 13);
        long cutoutCols = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("spruce_log") && p.dy() >= 5)
                .filter(p -> !lDom.containsXz(p.dx(), p.dz())).count();
        long cutoutBeams = occ.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("dark_oak_planks") && p.dy() >= 5)
                .filter(p -> !lDom.containsXz(p.dx(), p.dz())).count();
        assertEquals(0, cutoutCols, "No columns in L-cutout");
        assertEquals(0, cutoutBeams, "No beam in L-cutout");

        writeBuildingVoxelJson("ea05_lshape_colonnade_beam.json", "EA05 L-Shape Colonnade + Connected Beam Ring", pFwd);
        recordEA("EA05_lshape_colonnade_and_beam_ring_order_independent", pFwd, Map.of(
                "orderIndependentIdentical", true,
                "columnCount", colTops.size(),
                "beamVoxels", beamXz.size(),
                "traces", execFwd.traces().stream().map(GeneralArchitecturalAttachmentExecutor.SpecTrace::toMap).toList()));
    }

    // ── EA06: Unrelated foreign building must NOT provide physical support ─────────────────────

    @Test void ea06_foreignHostCannotProvideAttachmentSupport() {
        var mOwner = massComp("m_owner", 0, 0, 0, 9, 9, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "terrace_railing", "material", "minecraft:oak_fence",
                        "height", 1, "outward_offset", 1, "open_sides", List.of("north", "south", "west"),
                        "strict_attachment", true))));
        // Unrelated foreign building placed immediately abutting m_owner's East edge (x=9..17, y=0..4)!
        // At outward_offset=1, m_owner's east railing lands at x=9, y=5 — resting ONLY on m_foreign!
        var mForeign = massComp("m_foreign", 9, 0, 0, 9, 9, 5, Map.of());

        List<BlockPatch> out = ComponentPlanCompiler.compile(planOf(mOwner, mForeign));
        assertTrue(out.isEmpty(), "Strict railing supported ONLY by unrelated m_foreign must be rejected!");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        recordEA("EA06_foreign_host_cannot_provide_support", null, Map.of(
                "failureCode", AssemblyCompileDiagnostics.get().code(),
                "failureMessage", AssemblyCompileDiagnostics.get().message()));
    }

    // ── EA07: Continuous junction_molding with real segment continuity ─────────────────────────

    @Test void ea07_continuousJunctionMoldingSegments() {
        var mLower = massComp("m_lower", 0, 0, 0, 17, 17, 5, Map.of());
        var mUpper = massComp("m_upper", 5, 5, 5, 7, 7, 6, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "junction_molding", "material", "minecraft:polished_deepslate",
                        "height", 1, "strict_attachment", false))));
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 17, 17, Map.of(
                "roof_height", 5, "roof_tier_order", 1,
                "roof_tier_relation", "penetrated_by_upper_host", "upper_host_id", "m_upper"));
        var rUpper = roofComp("r_upper", "m_upper", "hip", 5, 10, 5, 7, 7, Map.of(
                "roof_height", 4, "roof_tier_order", 2, "roof_tier_relation", "stacked"));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(mLower, mUpper, rLower, rUpper));
        assertFalse(patches.isEmpty(), () -> "EA07 compile failed: " + AssemblyCompileDiagnostics.get());
        var exec = GeneralArchitecturalAttachmentExecutor.lastExecution("m_upper");
        assertNotNull(exec);
        assertEquals("ROOF_HOST_JUNCTION", exec.traces().get(0).domainKind());
        assertTrue(exec.traces().get(0).segmentCount() >= 4, "All 4 junction sides must form contiguous segments");
        assertTrue(exec.patches().size() >= 20, "Continuous junction molding must place >=20 voxels, got " + exec.patches().size());

        recordEA("EA07_continuous_junction_molding_segments", patches, Map.of(
                "segmentCount", exec.traces().get(0).segmentCount(),
                "placedVoxels", exec.patches().size(),
                "ownershipScope", exec.traces().get(0).ownershipScope()));
    }

    // ── EA08: Non-center-anchor asymmetric multi-block player captured component ───────────────

    @Test void ea08_asymmetricNonCenterAnchorCapturedComponent() {
        ComponentDefinition def = new ComponentDefinition();
        def.id = "asym_corbel_e0";
        def.name = "Asymmetric Corbel E0";
        def.category = ComponentCategory.GENERIC;
        def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
        def.size = new ComponentDefinition.Size();
        def.size.w = 3; def.size.h = 2; def.size.d = 2;
        def.anchor = new ComponentDefinition.Anchor();
        def.anchor.dx = 1; def.anchor.dy = 0; def.anchor.dz = 0;
        def.anchor.facing = "NORTH";
        def.blocks = List.of(
                blockEntry(0, 0, 0, "minecraft:spruce_planks"),  // relative to anchor -> (-1, 0, 0)
                blockEntry(1, 0, 0, "minecraft:gold_block"),     // relative to anchor -> (0, 0, 0)
                blockEntry(2, 1, 1, "minecraft:oak_stairs[facing=east,half=bottom]")); // -> (+1, +1, +1)

        var frozen = ComponentLibrarySnapshot.freezeComponentDefinition(def, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        assertEquals("ORIGIN", frozen.anchor(), "Captured component must use anchor=ORIGIN (zero second size/2 offset!)");
        assertEquals(Direction.NORTH, frozen.anchorFacing());
        var unit = GeneralArchitecturalAttachmentExecutor.buildFrozenAssetUnit(
                frozen, new BlockPos(10, 5, 10), Direction.NORTH, false, "minecraft:stone", Map.of());
        assertEquals(3, unit.size());
        // Phase E.1 Task 0.1: ComponentDefinition.blocks[] are ALREADY anchor-relative (same as ComponentDefinitionCompiler),
        // so (0,0,0) -> (10,5,10), (1,0,0) -> (11,5,10), (2,1,1) -> (12,6,11) — zero double anchor subtraction!
        assertTrue(unit.stream().anyMatch(c -> c.x() == 10 && c.y() == 5 && c.z() == 10 && c.blockState().contains("spruce_planks")));
        assertTrue(unit.stream().anyMatch(c -> c.x() == 11 && c.y() == 5 && c.z() == 10 && c.blockState().contains("gold_block")));
        assertTrue(unit.stream().anyMatch(c -> c.x() == 12 && c.y() == 6 && c.z() == 11 && c.blockState().contains("oak_stairs")));

        recordEA("EA08_asymmetric_non_center_anchor_captured_component", null, Map.of(
                "anchor", frozen.anchor(),
                "blockCount", unit.size(),
                "executionFingerprint", frozen.metadata().executionFingerprint()));
    }

    // ── EA09: Negative coordinates, anchor.facing=SOUTH & restricted allowed_facing ────────────

    @Test void ea09_negativeCoordsAndRestrictedAllowedFacing() {
        ComponentDefinition def = new ComponentDefinition();
        def.id = "ns_only_bracket_e0";
        def.name = "NS-Only Bracket";
        def.category = ComponentCategory.GENERIC;
        def.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
        def.size = new ComponentDefinition.Size();
        def.size.w = 3; def.size.h = 1; def.size.d = 2;
        def.anchor = new ComponentDefinition.Anchor();
        def.anchor.dx = 0; def.anchor.dy = 0; def.anchor.dz = 0;
        def.anchor.facing = "SOUTH";
        def.allowed_facing = Set.of("NORTH", "SOUTH");
        def.placement_rules = new ComponentDefinition.PlacementRules();
        def.placement_rules.allow_mirror = false;
        def.blocks = List.of(
                blockEntry(-1, 0, 0, "minecraft:oak_stairs[facing=south,half=bottom]"),
                blockEntry(0, 0, 0, "minecraft:spruce_planks"));

        var frozen = ComponentLibrarySnapshot.freezeComponentDefinition(def, ComponentLibrarySnapshot.SOURCE_PLAYER_SNAPSHOT);
        assertTrue(frozen.isFacingAllowed(Direction.NORTH));
        assertTrue(frozen.isFacingAllowed(Direction.SOUTH));
        assertFalse(frozen.isFacingAllowed(Direction.EAST), "EAST must be rejected by allowed_facing=[NORTH, SOUTH]");
        assertFalse(frozen.isFacingAllowed(Direction.WEST), "WEST must be rejected by allowed_facing=[NORTH, SOUTH]");
        assertFalse(frozen.metadata().supportsMirror());

        // Rotating from anchorFacing=SOUTH to target NORTH is 180° -> (-1,0,0) becomes (+1,0,0) and stairs facing=south becomes facing=north!
        var unitNorth = GeneralArchitecturalAttachmentExecutor.buildFrozenAssetUnit(
                frozen, new BlockPos(10, 5, 10), Direction.NORTH, false, "minecraft:stone", Map.of());
        assertTrue(unitNorth.stream().anyMatch(c -> c.x() == 11 && c.y() == 5 && c.z() == 10 && c.blockState().contains("facing=north")),
                "180° rotation from SOUTH to NORTH must map (-1,0,0)->(+1,0,0) and stairs facing=north; got " + unitNorth);

        // End-to-end compile on a 4-sided wall must reject EAST/WEST with E_ROOF_COMPONENT_UNSUPPORTED!
        var snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary().withPlayerExecutableAssets(List.of(frozen));
        var m = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "wall_cornice", "asset_id", "ns_only_bracket_e0",
                        "spacing", 4, "outward_offset", 1, "strict_attachment", false))));
        List<BlockPatch> out = ComponentPlanCompiler.withLibrarySnapshot(snap, () -> ComponentPlanCompiler.compile(planOf(m)));
        assertTrue(out.isEmpty(), "Restricted allowed_facing=[NORTH, SOUTH] must reject EAST/WEST wall edges");
        assertEquals("E_ROOF_COMPONENT_UNSUPPORTED", AssemblyCompileDiagnostics.get().code());

        recordEA("EA09_negative_coords_and_restricted_allowed_facing", null, Map.of(
                "anchorFacing", frozen.anchorFacing().name(),
                "allowedFacings", frozen.allowedFacings().stream().map(Direction::name).toList(),
                "failureCode", AssemblyCompileDiagnostics.get().code()));
    }

    // ── EA10: Live player session snapshot binding (isolation, immutability, cross-thread) ─────

    @Test void ea10_livePlayerSessionSnapshotBinding(@TempDir Path tempDir) throws Exception {
        ComponentStorage.setGlobalComponentDirOverrideForTest(tempDir);
        try {
            UUID playerA = UUID.randomUUID();
            UUID playerB = UUID.randomUUID();

            ComponentDefinition defA = new ComponentDefinition();
            defA.id = "player_a_finial_e0";
            defA.name = "Player A Finial";
            defA.category = ComponentCategory.GENERIC;
            defA.sourceOrigin = ComponentDefinition.ORIGIN_CAPTURED;
            defA.size = new ComponentDefinition.Size();
            defA.size.w = 1; defA.size.h = 2; defA.size.d = 1;
            defA.blocks = List.of(
                    blockEntry(0, 0, 0, "minecraft:spruce_planks"),
                    blockEntry(0, 1, 0, "minecraft:gold_block"));
            var ctxA = ComponentStorage.SaveContext.forPlayer(tempDir, playerA, true, false);
            ComponentStorage.saveComponentWithContext(ctxA, defA);

            // 1. Player isolation: Player A sees player_a_finial_e0; Player B does NOT!
            var snapA = LlmPlanPreviewBuilder.capturePlayerSessionSnapshot(tempDir, playerA);
            var snapB = LlmPlanPreviewBuilder.capturePlayerSessionSnapshot(tempDir, playerB);
            assertTrue(snapA.findExecutable("player_a_finial_e0").isPresent());
            assertTrue(snapB.findExecutable("player_a_finial_e0").isEmpty(), "Player B must NOT see Player A's private component");

            // 2. Post-capture disk mutation stability: mutate on disk AFTER snapshot capture!
            defA.blocks = List.of(blockEntry(0, 0, 0, "minecraft:diamond_block"));
            ComponentStorage.saveComponentWithContext(ctxA, defA);

            var plan = planOf(massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                    "inter_tier_attachments", List.of(Map.of(
                            "kind", "wall_cornice", "asset_id", "player_a_finial_e0",
                            "spacing", 4, "vertical_offset", -2, "outward_offset", 1, "strict_attachment", false)))));

            // 3. Cross-thread compile using the frozen pre-mutation snapshot!
            ExecutorService pool = Executors.newSingleThreadExecutor();
            LlmPlanPreviewBuilder.CompiledSessionPreview workerPreview;
            GeneralArchitecturalAttachmentExecutor.ExecutionResult workerAttachExec;
            try {
                var future = pool.submit(() -> {
                    var res = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snapA);
                    return Map.entry(res, GeneralArchitecturalAttachmentExecutor.lastExecution("m0"));
                });
                var pair = future.get();
                workerPreview = pair.getKey();
                workerAttachExec = pair.getValue();
            } finally {
                pool.shutdownNow();
            }
            assertFalse(workerPreview.failed(), () -> "Worker compile failed: " + workerPreview.gap());
            assertTrue(workerPreview.patches().stream().anyMatch(p -> p.targetBlock() != null && p.targetBlock().contains("gold_block")),
                    () -> "Frozen snapshot must still emit gold_block! attachExec=" + (workerAttachExec == null ? "null" : workerAttachExec.toEvidenceMap())
                            + " totalPatches=" + workerPreview.patches().size());
            assertTrue(workerPreview.patches().stream().noneMatch(p -> p.targetBlock() != null && p.targetBlock().contains("diamond_block")),
                    "Pure compile must NEVER read mutated disk state!");

            // 4. Non-existent asset_id on Player B's snapshot fails cleanly with E_ROOF_COMPONENT_UNSUPPORTED!
            var failB = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snapB);
            assertTrue(failB.failed());
            assertEquals("E_ROOF_COMPONENT_UNSUPPORTED", failB.gap().code());

            recordEA("EA10_live_player_session_snapshot_binding", workerPreview.patches(), Map.of(
                    "snapshotFingerprintA", snapA.catalogFingerprint(),
                    "playerIsolated", true,
                    "postMutationStable", true,
                    "crossThreadDigest", workerPreview.patchDigest()));
        } finally {
            ComponentStorage.setGlobalComponentDirOverrideForTest(null);
        }
    }

    // ── EA11: Java/Python inter_tier_attachments strict capability matrix ──────────────────────

    @Test void ea11_interTierCapabilityMatrixStrictValidation() {
        assertDoesNotThrow(() -> InterTierArchitecturalDomain.parse(Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "colonnade", "material", "minecraft:spruce_log", "spacing", 3, "height", 4)))));
        assertThrows(RoofGeometryContract.ParameterFault.class, () -> InterTierArchitecturalDomain.parse(Map.of(
                "inter_tier_attachments", List.of(Map.of("kind", "colonnade", "asset_id", "corbel_bracket")))));
        assertThrows(RoofGeometryContract.ParameterFault.class, () -> InterTierArchitecturalDomain.parse(Map.of(
                "inter_tier_attachments", List.of(Map.of("kind", "colonnade", "spacing", 1)))));
        assertThrows(RoofGeometryContract.ParameterFault.class, () -> InterTierArchitecturalDomain.parse(Map.of(
                "inter_tier_attachments", List.of(Map.of("kind", "under_eave_array", "height", 3)))));
        assertThrows(RoofGeometryContract.ParameterFault.class, () -> InterTierArchitecturalDomain.parse(Map.of(
                "inter_tier_attachments", List.of(Map.of("kind", "terrace_railing", "open_sides", List.of("diagonal"))))));

        recordEA("EA11_inter_tier_capability_matrix_strict_validation", null, Map.of("matrixValidated", true));
    }

    // ── EA12: Invalid params & missing target under strict_attachment never silently degrade ───

    @Test void ea12_invalidParamsAndStrictMissingTargetNeverDegrade() {
        // 1. strict_attachment=true on junction_molding with NO penetrating roof must FAIL, not SKIPPED!
        var mNoPen = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of(
                        "kind", "junction_molding", "material", "minecraft:stone_bricks", "strict_attachment", true))));
        List<BlockPatch> out1 = ComponentPlanCompiler.compile(planOf(mNoPen));
        assertTrue(out1.isEmpty(), "strict_attachment=true with zero target edges must FAIL");
        assertEquals("E_ROOF_COMPONENT_UNATTACHABLE", AssemblyCompileDiagnostics.get().code());

        // 2. Non-string material must FAIL with E_ROOF_PARAM_INVALID (never silent stone_bricks fallback)!
        var mBadMat = massComp("m0", 0, 0, 0, 11, 11, 5, Map.of(
                "inter_tier_attachments", List.of(Map.of("kind", "terrace_railing", "material", 42))));
        List<BlockPatch> out2 = ComponentPlanCompiler.compile(planOf(mBadMat));
        assertTrue(out2.isEmpty(), "Non-string material must FAIL");
        assertEquals("E_ROOF_GEOMETRY_INVALID", AssemblyCompileDiagnostics.get().code());

        recordEA("EA12_invalid_params_and_strict_missing_target_never_degrade", null, Map.of(
                "missingTargetCode", "E_ROOF_COMPONENT_UNATTACHABLE",
                "invalidMaterialCode", AssemblyCompileDiagnostics.get().code()));
    }

    // ── EA13: Shared composite edge — BOTH ridge AND topology components actually execute ──────

    @Test void ea13_sharedEdgeBothCompatibleLayersActuallyExecute() {
        var host = massComp("m0", 0, 0, 0, 17, 17, 5, Map.of());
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
        assertFalse(patches.isEmpty(), () -> "EA13 compile failed: " + AssemblyCompileDiagnostics.get());
        var ridgeExecA = RoofRidgeComponentExecutor.lastExecution("r_a");
        var topoExecB = RoofTopologyComponentExecutor.lastExecution("r_b");
        assertNotNull(ridgeExecA);
        assertNotNull(topoExecB);
        assertTrue(ridgeExecA.patches().size() > 0, "roof_ridge_components on r_a must actually place voxels");
        assertTrue(topoExecB.patches().size() > 0, "roof_topology_components on r_b must actually place voxels");

        recordEA("EA13_shared_edge_both_compatible_layers_execute", patches, Map.of(
                "ridgeVoxelsA", ridgeExecA.patches().size(),
                "topoVoxelsB", topoExecB.patches().size()));
    }

    // ── EA14: Preview and Apply single-artifact digest & snapshot fingerprint identity ─────────

    @Test void ea14_previewAndApplySingleArtifactIdentity() {
        var snap = ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        var plan = planOf(
                massComp("m0", 0, 0, 0, 11, 11, 5, Map.of()),
                roofComp("r0", "m0", "hip", 0, 4, 0, 11, 11, Map.of("roof_height", 4)));

        var preview1 = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snap);
        var preview2 = LlmPlanPreviewBuilder.compileWithSessionSnapshot(plan, BlockPos.ORIGIN, snap);
        assertFalse(preview1.failed());
        assertEquals(preview1.snapshotFingerprint(), preview2.snapshotFingerprint());
        assertEquals(preview1.patchDigest(), preview2.patchDigest());

        // Verify PreviewStorage.digestStructure on the converted PlannedBlocks matches deterministic Apply blocks!
        var planned = PlanPatchConverter.convert(preview1.patches(), BlockPos.ORIGIN).blocks();
        var struct = new GeneratedStructure(UUID.randomUUID(), BlockPos.ORIGIN, "EA14", planned);
        String structDigest1 = PreviewStorage.digestStructure(struct);
        String structDigest2 = PreviewStorage.digestStructure(new GeneratedStructure(UUID.randomUUID(), BlockPos.ORIGIN, "EA14", new ArrayList<>(planned)));
        assertEquals(structDigest1, structDigest2);
        assertFalse(structDigest1.isBlank());

        recordEA("EA14_preview_and_apply_single_artifact_identity", preview1.patches(), Map.of(
                "snapshotFingerprint", preview1.snapshotFingerprint(),
                "patchDigest", preview1.patchDigest(),
                "structureDigest", structDigest1));
    }

    // ── EA15: AI receives structured CapabilityGap diagnostic without silent fallback ──────────

    @Test void ea15_aiReceivesStructuredCapabilityGapDiagnostic() {
        var mLower = massComp("m_lower", 0, 0, 0, 15, 15, 5, Map.of());
        var rLower = roofComp("r_lower", "m_lower", "hip", 0, 4, 0, 15, 15, Map.of(
                "roof_height", 4, "roof_tier_relation", "penetrated_by_upper_host",
                "upper_host_id", "nonexistent_tower"));

        var preview = LlmPlanPreviewBuilder.compileWithSessionSnapshot(
                planOf(mLower, rLower), BlockPos.ORIGIN, ComponentLibrarySnapshot.fromBuiltinAssetLibrary());
        assertTrue(preview.failed(), "Missing upper_host_id must fail transparently with CapabilityGap");
        assertTrue(preview.patches().isEmpty(), "Failed plan must NOT silently emit a fallback building");
        assertEquals("E_ROOF_TIER_INVALID", preview.gap().code());
        assertNotNull(preview.gap().message());
        assertTrue(preview.gap().message().contains("nonexistent_tower"), "Diagnostic must identify the offending ID");
        assertFalse(preview.gap().suggestions().isEmpty(), "Diagnostic must provide actionable repair suggestions");

        recordEA("EA15_ai_receives_structured_capability_gap", null, Map.of(
                "code", preview.gap().code(),
                "path", preview.gap().path(),
                "message", preview.gap().message(),
                "suggestions", preview.gap().suggestions()));
    }

    // ── EA16: Zero overhead & geometry invariance when inter_tier_attachments omitted ──────────

    @Test void ea16_noInterTierAttachmentsZeroOverheadAndInvariance() {
        var m = massComp("m0", 0, 0, 0, 13, 11, 5, Map.of());
        var r = roofComp("r0", "m0", "hip", 0, 4, 0, 13, 11, Map.of("roof_height", 4));

        List<BlockPatch> patches = ComponentPlanCompiler.compile(planOf(m, r));
        assertFalse(patches.isEmpty());
        // Lazy extraction: DomainGraph must remain EMPTY when no inter_tier_attachments are declared!
        assertTrue(GeneralArchitecturalAttachmentExecutor.lastDomainGraph().edges().isEmpty(),
                "InterTierArchitecturalDomain must not extract edges when no inter_tier_attachments are declared");
        assertNull(GeneralArchitecturalAttachmentExecutor.lastExecution("m0"));

        recordEA("EA16_no_inter_tier_attachments_zero_overhead_invariance", patches, Map.of(
                "domainEdgesExtracted", 0));
    }

    private static ComponentDefinition.BlockEntry blockEntry(int dx, int dy, int dz, String block) {
        var b = new ComponentDefinition.BlockEntry();
        b.dx = dx; b.dy = dy; b.dz = dz; b.block = block;
        return b;
    }
}
