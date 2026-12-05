package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static com.formacraft.server.compiler.CompositeRoofFinalIntegrationTest.*;
import static com.formacraft.server.compiler.RoofSurfaceEntryB0Test.*;
import static com.formacraft.server.compiler.RoofProfileB1Test.*;

class RoofCornerLiftB2Test {
    @BeforeAll static void boot() { MinecraftRegistryTestBootstrap.initialize(); }
    @BeforeEach void setup() {
        AssemblyCompileDiagnostics.clear();
        RoofCompositionAudit.clear();
        RoofCompositionAudit.setCaptureFinalState(true);
    }
    @AfterEach void release() { RoofCompositionAudit.setCaptureFinalState(false); }

    @Test void zeroLiftIsBitForBitIdenticalToBaseSurface_CL01() {
        var baseParams = Map.<String, Object>of("roof_height", 8, "overhang", 1, "roof_slope_profile", "linear");
        var zeroParams = Map.<String, Object>of("roof_height", 8, "overhang", 1, "roof_slope_profile", "linear",
                "corner_lift", 0, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0);
        var base = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15, baseParams, List.of())));
        var zero = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15, zeroParams, List.of())));
        assertEquals(normalize(finalRoof(base, "roof"), 0, 0, 0), normalize(finalRoof(zero, "roof"), 0, 0, 0));
        CompositeRoofEvidence.write("CL01_zero_lift_identity", zero);
    }

    @Test void rectangularHipFourCornersLiftAndPreserveRidge_CL02() {
        var p = Map.<String, Object>of("roof_height", 8, "overhang", 2, "roof_slope_profile", "linear",
                "corner_lift", 3, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0);
        var r = designed("hip", 21, 15, p, List.of());
        var result = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), r));
        var h = tops(result);
        // Expanded grid: x in [-2..22] (W=25), z in [-2..16] (D=19), baseY=4, height=8 => ridge Y = 11.
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(-2, -2)), "NW corner lifted by exact 3 blocks");
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(22, -2)), "NE corner lifted by exact 3 blocks");
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(-2, 16)), "SW corner lifted by exact 3 blocks");
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(22, 16)), "SE corner lifted by exact 3 blocks");
        // Eave midpoint (outside 0.4 extent) stays at base eave Y = 4.
        assertEquals(4, h.get(MassBooleanComposition.pack2(10, -2)), "mid-eave outside extent untouched");
        // Ridge elevation stays at 11 (4 + 7).
        assertEquals(11, h.get(MassBooleanComposition.pack2(10, 7)), "ridge preserved");
        assertEquals(11, h.values().stream().mapToInt(Integer::intValue).max().orElseThrow(), "max Y preserved at ridge");
        // 4-way mirror symmetry and 6-neighbor connectivity.
        for (var e : h.entrySet()) {
            int x = MassBooleanComposition.unpackX(e.getKey()), z = MassBooleanComposition.unpackZ(e.getKey());
            assertEquals(e.getValue(), h.get(MassBooleanComposition.pack2(20 - x, z)), "mirror X");
            assertEquals(e.getValue(), h.get(MassBooleanComposition.pack2(x, 14 - z)), "mirror Z");
        }
        assertConnected(result);

        var cornerField = RoofCornerLift.parse(RoofGeometryContract.parameters(p))
                .bind(25, 19, RoofSurfaceCorners.classify(null, 25, 19, 2));
        var eaveSamples = new ArrayList<Map<String, Number>>();
        for (int x = 0; x < 25; x++) {
            double cont = 4.0 + cornerField.liftAt(x, 0);
            eaveSamples.add(Map.of("x", x - 2, "z", -2, "continuousY", cont,
                    "quantizedY", 4 + RoofProfile.quantize(cornerField.liftAt(x, 0)),
                    "finalRoofY", h.get(MassBooleanComposition.pack2(x - 2, -2))));
        }
        CompositeRoofEvidence.write("CL02_hip_four_corners", result,
                Map.of("cornerLiftDefinition", p, "eaveLineSamples", eaveSamples));

        // Translation parity (positive + negative coordinates).
        var moved = compile(plan(new Vec3i(-19, 9, 13), body(21, 15, Map.of()), r));
        assertEquals(normalize(finalRoof(result, "roof"), 0, 0, 0), normalize(finalRoof(moved, "roof"), -19, 9, 13));
    }

    @Test void pyramidFourCornersLiftAndPreserveCenterApex_CL03() {
        var p = Map.<String, Object>of("roof_height", 9, "overhang", 2, "roof_slope_profile", "linear",
                "corner_lift", 4, "corner_lift_extent", 0.35, "corner_lift_exponent", 2.0);
        var r = designed("pyramid", 17, 17, p, List.of());
        var result = compile(plan(new Vec3i(0, 0, 0), body(17, 17, Map.of()), r));
        var h = tops(result);
        // Expanded grid: x,z in [-2..18] (21x21), center = (8, 8), baseY = 4, apex = 12.
        assertEquals(4 + 4, h.get(MassBooleanComposition.pack2(-2, -2)));
        assertEquals(4 + 4, h.get(MassBooleanComposition.pack2(18, 18)));
        assertEquals(4, h.get(MassBooleanComposition.pack2(8, -2)), "eave center untouched");
        assertEquals(12, h.get(MassBooleanComposition.pack2(8, 8)), "center apex preserved");
        var apex = RoofCompositionAudit.lastFinalState().surfaces().stream()
                .filter(s -> s.roofId().equals("roof")).findFirst().orElseThrow().apex();
        assertNotNull(apex);
        assertEquals(8.0, apex.planX());
        assertEquals(8.0, apex.planZ());
        assertEquals(12, apex.designedPeakY());
        assertConnected(result);
        CompositeRoofEvidence.write("CL03_pyramid_apex_preserved", result);
    }

    @Test void differentExtentsAndExponentsProduceDistinctControlledFields_CL04_CL05() {
        var narrow = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15,
                Map.of("roof_height", 8, "overhang", 2, "corner_lift", 3, "corner_lift_extent", 0.25, "corner_lift_exponent", 2.0), List.of())));
        assertConnected(narrow);
        var wide = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15,
                Map.of("roof_height", 8, "overhang", 2, "corner_lift", 3, "corner_lift_extent", 0.65, "corner_lift_exponent", 2.0), List.of())));
        assertConnected(wide);
        CompositeRoofEvidence.write("CL04_extent_wide", wide);
        var sharp = compile(plan(new Vec3i(0, 0, 0), body(21, 15, Map.of()), designed("hip", 21, 15,
                Map.of("roof_height", 8, "overhang", 2, "corner_lift", 3, "corner_lift_extent", 0.65, "corner_lift_exponent", 3.5), List.of())));
        assertConnected(sharp);
        CompositeRoofEvidence.write("CL05_exponent_sharp", sharp);
        assertNotEquals(tops(narrow), tops(wide));
        assertNotEquals(tops(wide), tops(sharp));
    }

    @Test void powerAndPiecewiseProfilesComposeWithCornerLift_CL06() {
        var powerParams = new HashMap<String, Object>(curve("power"));
        powerParams.putAll(Map.of("roof_height", 9, "overhang", 2, "corner_lift", 3.5, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.2));
        var powerRes = compile(plan(new Vec3i(0, 0, 0), body(21, 17, Map.of()), designed("hip", 21, 17, powerParams, List.of())));
        assertConnected(powerRes);
        assertEquals(4 + 4, tops(powerRes).get(MassBooleanComposition.pack2(-2, -2)));
        CompositeRoofEvidence.write("CL06_power_plus_lift", powerRes);

        var pwParams = new HashMap<String, Object>(curve("piecewise_linear"));
        pwParams.putAll(Map.of("roof_height", 9, "overhang", 2, "corner_lift", 3.0, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0));
        var pwRes = compile(plan(new Vec3i(0, 0, 0), body(19, 19, Map.of()), designed("pyramid", 19, 19, pwParams, List.of())));
        assertConnected(pwRes);
        assertEquals(4 + 3, tops(pwRes).get(MassBooleanComposition.pack2(-2, -2)));
        assertEquals(12, tops(pwRes).get(MassBooleanComposition.pack2(9, 9)));
        CompositeRoofEvidence.write("CL06_piecewise_plus_lift", pwRes);
    }

    @Test void evenDimensionsAndElongatedAspectKeepSymmetryAndConnectivity_CL07() {
        var p = Map.<String, Object>of("roof_height", 7, "overhang", 2, "corner_lift", 3,
                "corner_lift_extent", 0.35, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(28, 12, Map.of()), designed("hip", 28, 12, p, List.of())));
        var h = tops(res);
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(-2, -2)));
        assertEquals(4 + 3, h.get(MassBooleanComposition.pack2(29, 13)));
        assertEquals(10, h.values().stream().mapToInt(Integer::intValue).max().orElseThrow());
        assertConnected(res);
        CompositeRoofEvidence.write("CL07_even_elongated", res);
    }

    @Test void liftedEnvelopeRespectsThicknessAndForeignHostProtection_CL08() {
        var p = Map.<String, Object>of("roof_height", 8, "overhang", 2, "roof_thickness", 2,
                "corner_lift", 3, "corner_lift_extent", 0.4, "corner_lift_exponent", 2.0);
        var res = compile(plan(new Vec3i(0, 0, 0), body(19, 15, Map.of()), designed("hip", 19, 15, p, List.of())));
        assertConnected(res);
        // Thickness=2 at lifted corner (-2, -2): top Y = 7, underside Y = 6 (not extending down to baseY=4).
        var cornerYs = finalRoof(res, "roof").stream()
                .filter(b -> b.dx() == -2 && b.dz() == -2)
                .map(BlockPatch::dy).sorted().toList();
        assertEquals(List.of(6, 7), cornerYs, "roof_thickness=2 follows lifted 3D corner surface");
        CompositeRoofEvidence.write("CL08_envelope_thickness", res);
    }

    @Test void unsupportedConcaveAndInvalidDomainsReturnStructuredCapabilityGap_CL09() {
        // 1. L-shaped HIP has an inner concave corner -> must reject with E_ROOF_PARAMETER_UNSUPPORTED.
        var lShape = Map.<String, Object>of("plan_type", "l_shape", "l_cut", 6, "l_corner", "NE");
        var lParams = new HashMap<String, Object>(lShape);
        lParams.putAll(Map.of("roof_height", 7, "overhang", 1, "corner_lift", 2));
        rejected(body(21, 16, lShape), designed("hip", 21, 16, lParams, List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        // 2. Courtyard ring has 4 inner concave corners + OPEN_TO_SKY -> must reject with E_ROOF_PARAMETER_UNSUPPORTED.
        var courtRoof = roof("hip", 1);
        courtRoof.params().put("corner_lift", 2);
        rejected(mass(true), courtRoof, "E_ROOF_PARAMETER_UNSUPPORTED");

        // 3. Hexagon pyramid -> E_ROOF_PARAMETER_UNSUPPORTED.
        var hexParams = Map.<String, Object>of("plan_type", "hexagon", "roof_height", 7, "overhang", 1, "corner_lift", 2);
        rejected(body(15, 15, Map.of("plan_type", "hexagon")), designed("pyramid", 15, 15, hexParams, List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        // 4. Double-eave HIP and GABLE -> E_ROOF_PARAMETER_UNSUPPORTED.
        rejected(body(21, 15, Map.of()), designed("hip", 21, 15, Map.of("roof_height", 8, "double_eave", true, "corner_lift", 2), List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");
        rejected(body(21, 15, Map.of()), designed("gable", 21, 15, Map.of("roof_height", 8, "corner_lift", 2), List.of()), "E_ROOF_PARAMETER_UNSUPPORTED");

        // 5. Invalid lift/extent/exponent -> E_ROOF_GEOMETRY_INVALID / E_ROOF_GEOMETRY_CONFLICT.
        rejected(body(21, 15, Map.of()), designed("hip", 21, 15, Map.of("roof_height", 8, "corner_lift", -1), List.of()), "E_ROOF_GEOMETRY_INVALID");
        rejected(body(21, 15, Map.of()), designed("hip", 21, 15, Map.of("roof_height", 8, "corner_lift", 17), List.of()), "E_ROOF_GEOMETRY_INVALID");
        rejected(body(21, 15, Map.of()), designed("hip", 21, 15, Map.of("roof_height", 8, "corner_lift_extent", 0.4), List.of()), "E_ROOF_GEOMETRY_CONFLICT");

        // 6. Verify RoofSurfaceCorners directly classifies L-shape concave corners accurately.
        var lMask = ComponentFootprintMask.from(null, lShape, 21, 16);
        var lCorners = RoofSurfaceCorners.classify(lMask, 23, 18, 1);
        assertFalse(lCorners.isSimpleRectangle());
        assertEquals(5, lCorners.convexCorners().size());
        assertEquals(1, lCorners.concaveCorners().size());

        // 7. Cultural keywords never auto-generate corner_lift.
        var plainHip = designed("hip", 17, 15, Map.of("roof_height", 7, "overhang", 1), List.of("Chinese flying eaves", "飞檐翘角"));
        var plainRes = compile(plan(new Vec3i(0, 0, 0), body(17, 15, Map.of()), plainHip));
        assertEquals(4, tops(plainRes).get(MassBooleanComposition.pack2(-1, -1)), "cultural keywords must never invent corner_lift");
    }
}
