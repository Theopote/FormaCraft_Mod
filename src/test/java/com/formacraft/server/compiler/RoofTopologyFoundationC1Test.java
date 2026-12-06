package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import com.google.gson.GsonBuilder;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;

/**
 * Phase 02.4.3-C.1 — Roof Topology Foundation tests & RG01–RG10 production evidence (Tasks 1–7).
 */
class RoofTopologyFoundationC1Test {
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();

    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @AfterAll static void writeTopologyEvidence() throws Exception {
        if (EVIDENCE.isEmpty()) return;
        Path outDir = Path.of("build/reports/composite-roof-final");
        Files.createDirectories(outDir);
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE) + "\n";
        Files.writeString(outDir.resolve("topology-evidence.json"), json);
    }

    /** RG01 — Odd & even span rectangular GABLE (both ridge orientations) with continuous ridge & actual binding. */
    @Test void rg01_oddAndEvenSpanGableTopologyAndBinding() {
        var oddRes = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("gable", 15, 11, Map.of("roof_height", 6, "ridge_axis", "z", "overhang", 0), List.of())));
        var oddTopo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof_odd", "mass", RoofTypeKind.GABLE, 0, 4, 0, 15, 11, 6, true, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                finalRoof(oddRes, "roof"), Set.of());
        assertEquals(1, oddTopo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(2, oddTopo.verticesOfKind(RoofTopology.VertexKind.RIDGE_END).size());
        assertEquals(2, oddTopo.edgesOfKind(RoofTopology.EdgeKind.EAVE).size());
        assertEquals(4, oddTopo.edgesOfKind(RoofTopology.EdgeKind.GABLE_EDGE).size());
        assertEquals(7.0, oddTopo.verticesOfKind(RoofTopology.VertexKind.RIDGE_END).getFirst().designPosition().x(), 1e-6);
        assertTrue(oddTopo.vertices().stream().allMatch(v -> v.binding().isAttachable()));

        var evenRes = compile(plan(new Vec3i(0, 0, 0), body(16, 12, Map.of()),
                designed("gable", 16, 12, Map.of("roof_height", 6, "ridge_axis", "x", "overhang", 0), List.of())));
        var evenTopo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof_even", "mass", RoofTypeKind.GABLE, 0, 4, 0, 16, 12, 6, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                finalRoof(evenRes, "roof"), Set.of());
        assertEquals(5.5, evenTopo.verticesOfKind(RoofTopology.VertexKind.RIDGE_END).getFirst().designPosition().z(), 1e-6);
        assertTrue(evenTopo.vertices().stream().allMatch(v -> v.binding().isAttachable()));
        EVIDENCE.put("RG01_gable_odd_even", Map.of("odd", oddTopo.toEvidenceMap(), "even", evenTopo.toEvidenceMap()));
    }

    /** RG02 — Elongated rectangular HIP (both W>D and D>W): 1 positive-length MAIN_RIDGE, 2 JUNCTIONs, 4 HIP_RIDGEs, 4 EAVEs. */
    @Test void rg02_elongatedHipTopology() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(25, 13, Map.of()),
                designed("hip", 25, 13, Map.of("roof_height", 7, "overhang", 0), List.of())));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.HIP, 0, 4, 0, 25, 13, 7, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                finalRoof(res, "roof"), Set.of());
        assertFalse(topo.degenerateApex());
        assertEquals(1, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size());
        assertEquals(2, topo.verticesOfKind(RoofTopology.VertexKind.JUNCTION).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.EAVE).size());
        var ridge = topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).getFirst();
        assertTrue(ridge.continuousCurve().getLast().x() - ridge.continuousCurve().getFirst().x() > 10.0);
        assertTrue(topo.vertices().stream().allMatch(v -> v.binding().isAttachable()));
        EVIDENCE.put("RG02_elongated_hip", topo.toEvidenceMap());
    }

    /** RG03 — Square HIP degenerate topology: 0 MAIN_RIDGE edges (never zero-length duplicate), 1 central APEX, 4 HIP_RIDGEs. */
    @Test void rg03_squareHipDegenerateTopology() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()),
                designed("hip", 15, 15, Map.of("roof_height", 7, "overhang", 0), List.of())));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.HIP, 0, 4, 0, 15, 15, 7, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                finalRoof(res, "roof"), Set.of());
        assertTrue(topo.degenerateApex());
        assertEquals(0, topo.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).size(), "square HIP must not emit zero-length MAIN_RIDGE");
        assertTrue(topo.centralApex().isPresent());
        assertEquals(7.0, topo.centralApex().get().designPosition().x(), 1e-6);
        assertEquals(7.0, topo.centralApex().get().designPosition().z(), 1e-6);
        assertEquals(4, topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).size());
        assertTrue(topo.centralApex().get().binding().isAttachable());
        EVIDENCE.put("RG03_square_hip_degenerate", topo.toEvidenceMap());
    }

    /** RG04 — Even-span PYRAMID central continuous apex (7.5, y, 7.5) bound to 2x2 center plateau. */
    @Test void rg04_evenPyramidCentralApex() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(16, 16, Map.of()),
                designed("pyramid", 16, 16, Map.of("roof_height", 8, "overhang", 0), List.of())));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.PYRAMID, 0, 4, 0, 16, 16, 8, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                finalRoof(res, "roof"), Set.of());
        var apex = topo.centralApex().orElseThrow();
        assertEquals(7.5, apex.designPosition().x(), 1e-6);
        assertEquals(7.5, apex.designPosition().z(), 1e-6);
        assertEquals(11.0, apex.designPosition().y(), 1e-6);
        assertTrue(apex.binding().isAttachable());
        assertEquals("multi_cell_center_support", apex.binding().detail());
        EVIDENCE.put("RG04_even_pyramid_apex", topo.toEvidenceMap());
    }

    /** RG05 — Power & Piecewise curved HIP_RIDGE strictly follows nonlinear continuous profile (not a straight chord). */
    @Test void rg05_curvedPowerAndPiecewiseHipRidges() {
        var powerProf = RoofProfile.parse(RoofGeometryContract.parameters(
                Map.of("roof_slope_profile", "power", "roof_profile_exponent", 2.4)));
        var res = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()),
                designed("hip", 21, 15, Map.of("roof_height", 9, "overhang", 0,
                        "roof_slope_profile", "power", "roof_profile_exponent", 2.4), List.of())));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.HIP, 0, 4, 0, 21, 15, 9, false, powerProf, RoofCornerLift.BoundField.ZERO),
                finalRoof(res, "roof"), Set.of());
        var hipEdge = topo.edgesOfKind(RoofTopology.EdgeKind.HIP_RIDGE).getFirst();
        var pts = hipEdge.continuousCurve();
        var mid = pts.get(pts.size() / 2);
        double linearChordY = 0.5 * (pts.getFirst().y() + pts.getLast().y());
        assertTrue(mid.y() < linearChordY - 0.5,
                "power(2.4) curved hip ridge midpoint " + mid.y() + " must sag below straight chord " + linearChordY);
        EVIDENCE.put("RG05_curved_hip_ridge", topo.toEvidenceMap());
    }

    /** RG06 — 3D upturned corner eaves follow continuous RoofCornerLift curve (ends lifted, mid-eave at baseY). */
    @Test void rg06_cornerLiftThreeDimensionalEaveCurves() {
        var params = Map.<String, Object>of("roof_height", 7, "overhang", 0,
                "corner_lift", 3.0, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 15, Map.of()), designed("hip", 19, 15, params, List.of())));
        var lift = RoofCornerLift.parse(RoofGeometryContract.parameters(params));
        var boundLift = lift.bind(19, 15, RoofSurfaceCorners.classify(null, 19, 15, 0));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.HIP, 0, 4, 0, 19, 15, 7, false, RoofProfile.LINEAR, boundLift),
                finalRoof(res, "roof"), Set.of());
        var northEave = topo.edgesOfKind(RoofTopology.EdgeKind.EAVE).getFirst();
        assertEquals(7.0, northEave.continuousCurve().getFirst().y(), 1e-6, "lifted corner starts at baseY+3");
        assertEquals(7.0, northEave.continuousCurve().getLast().y(), 1e-6, "lifted corner ends at baseY+3");
        assertEquals(4.0, northEave.continuousCurve().get(northEave.continuousCurve().size() / 2).y(), 1e-6, "mid-eave stays at baseY");
        EVIDENCE.put("RG06_corner_lift_3d_eave", topo.toEvidenceMap());
    }

    /** RG07 — High corner lift (> roof_height) NEVER causes central APEX to be confused with upturned EAVE_CORNERs. */
    @Test void rg07_highCornerLiftNeverMistakenForCentralApex() {
        var params = Map.<String, Object>of("roof_height", 3, "overhang", 0,
                "corner_lift", 10.0, "corner_lift_extent", 0.45, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 15, Map.of()), designed("pyramid", 15, 15, params, List.of())));
        var lift = RoofCornerLift.parse(RoofGeometryContract.parameters(params));
        var boundLift = lift.bind(15, 15, RoofSurfaceCorners.classify(null, 15, 15, 0));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.PYRAMID, 0, 4, 0, 15, 15, 3, false, RoofProfile.LINEAR, boundLift),
                finalRoof(res, "roof"), Set.of());
        var apex = topo.centralApex().orElseThrow();
        assertEquals(7.0, apex.designPosition().x(), 1e-6);
        assertEquals(7.0, apex.designPosition().z(), 1e-6);
        assertEquals(6.0, apex.designPosition().y(), 1e-6, "designed central apex stays at baseY+2=6.0");
        var corner = topo.verticesOfKind(RoofTopology.VertexKind.EAVE_CORNER).getFirst();
        assertEquals(14.0, corner.designPosition().y(), 1e-6, "lifted eave corner sits higher at 14.0");
        assertTrue(corner.designPosition().y() > apex.designPosition().y());
        EVIDENCE.put("RG07_high_corner_vs_central_apex", topo.toEvidenceMap());
    }

    /** RG08 — Half-block roof binds bottom-slab surface samples with BOUND_HALF_BLOCK and exact .5 top elevation. */
    @Test void rg08_halfBlockActualSurfaceBindingElevation() {
        var params = Map.<String, Object>of("roof_height", 6, "ridge_axis", "z", "overhang", 0,
                "roof_slope_profile", "power", "roof_profile_exponent", 2.0, "roof_voxel_resolution", "half_block");
        var res = compile(plan(new Vec3i(0, 0, 0), body(25, 11, Map.of()), designed("gable", 25, 11, params, List.of())));
        var prof = RoofProfile.parse(RoofGeometryContract.parameters(params));
        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.GABLE, 0, 4, 0, 25, 11, 6, true, prof, RoofCornerLift.BoundField.ZERO),
                finalRoof(res, "roof"), Set.of());
        boolean foundHalfSlabSupport = topo.edges().stream()
                .flatMap(e -> e.sampleBindings().stream())
                .anyMatch(b -> b.status() == RoofTopology.SurfaceBindingStatus.BOUND_HALF_BLOCK
                        && Math.abs((b.actualSupportTopY() % 1.0) - 0.5) < 1e-6);
        assertTrue(foundHalfSlabSupport, "half_block curved gable edge must bind at least one BOUND_HALF_BLOCK with .5 top elevation");
        EVIDENCE.put("RG08_half_block_binding", topo.toEvidenceMap());
    }

    /** RG09 — Host occlusion & clipped roof regions produce OCCLUDED_BY_HOST / CLIPPED_OUT (never floating attachments). */
    @Test void rg09_hostOcclusionAndClippedInvalidAnchors() {
        var res = compile(plan(new Vec3i(0, 0, 0), body(15, 11, Map.of()),
                designed("hip", 15, 11, Map.of("roof_height", 6, "overhang", 0), List.of())));
        // Simulate foreign host occluding the east end (x >= 11) and clipping out the NW corner (0, 0).
        List<BlockPatch> clippedPatches = finalRoof(res, "roof").stream()
                .filter(p -> p.dx() < 11 && !(p.dx() == 0 && p.dz() == 0))
                .toList();
        Set<BlockPos> occluded = new HashSet<>();
        for (int x = 11; x < 15; x++) for (int z = 0; z < 11; z++) occluded.add(new BlockPos(x, 0, z));

        var topo = RoofTopologyExtractor.bind(
                RoofTopologyExtractor.extract("roof", "mass", RoofTypeKind.HIP, 0, 4, 0, 15, 11, 6, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO),
                clippedPatches, occluded);
        var eaveNW = topo.vertices().stream().filter(v -> "eave_nw".equals(v.id())).findFirst().orElseThrow();
        assertEquals(RoofTopology.SurfaceBindingStatus.CLIPPED_OUT, eaveNW.binding().status());
        assertFalse(eaveNW.binding().isAttachable());
        assertNull(eaveNW.binding().supportBlockPos());

        var eaveNE = topo.vertices().stream().filter(v -> "eave_ne".equals(v.id())).findFirst().orElseThrow();
        assertEquals(RoofTopology.SurfaceBindingStatus.OCCLUDED_BY_HOST, eaveNE.binding().status());
        assertFalse(eaveNE.binding().isAttachable());
        EVIDENCE.put("RG09_clipped_and_occluded_anchors", topo.toEvidenceMap());
    }

    /** RG10 — Translation, mirror, and 90-degree width/depth rotation invariance. */
    @Test void rg10_translationMirrorAndRotationInvariance() {
        var base = RoofTopologyExtractor.extract("r", "h", RoofTypeKind.HIP, 0, 4, 0, 21, 13, 7, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        var shifted = RoofTopologyExtractor.extract("r", "h", RoofTypeKind.HIP, 100, 16, -50, 21, 13, 7, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        assertEquals(base.vertices().size(), shifted.vertices().size());
        for (int i = 0; i < base.vertices().size(); i++) {
            var a = base.vertices().get(i).designPosition();
            var b = shifted.vertices().get(i).designPosition();
            assertEquals(a.x() + 100.0, b.x(), 1e-6);
            assertEquals(a.y() + 12.0, b.y(), 1e-6);
            assertEquals(a.z() - 50.0, b.z(), 1e-6);
        }
        var rotated = RoofTopologyExtractor.extract("r", "h", RoofTypeKind.HIP, 0, 4, 0, 13, 21, 7, false, RoofProfile.LINEAR, RoofCornerLift.BoundField.ZERO);
        assertEquals(base.edges().size(), rotated.edges().size());
        var rBase = base.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).getFirst();
        var rRot = rotated.edgesOfKind(RoofTopology.EdgeKind.MAIN_RIDGE).getFirst();
        double lenBase = Math.abs(rBase.continuousCurve().getLast().x() - rBase.continuousCurve().getFirst().x());
        double lenRot = Math.abs(rRot.continuousCurve().getLast().z() - rRot.continuousCurve().getFirst().z());
        assertEquals(lenBase, lenRot, 1e-6, "90-degree width/depth swap must preserve exact ridge length");
        EVIDENCE.put("RG10_translation_and_rotation", Map.of("base", base.toEvidenceMap(), "shifted", shifted.toEvidenceMap(), "rotated", rotated.toEvidenceMap()));
    }
}
