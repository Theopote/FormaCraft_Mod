package com.formacraft.common.generation.component.util;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourtyardRectangularRoofGeometryTest {

    @Test
    void detectCourtyardPatternHole() {
        Map<String, Object> params = new HashMap<>();
        params.put("plan_pattern", "courtyard");
        params.put("courtyard_ratio", 0.4);
        params.put("wall_thickness", 2);
        Component c = new Component("MASS_MAIN", "m", new Vec3i(0, 0, 0),
                new Dimensions(12, 12, 4), List.of(), params);
        var mask = ComponentFootprintMask.from(
                new SemanticComponent("MASS_MAIN", null, c, null, null, null), params, 12, 12);
        var spec = CourtyardRectangularRoofGeometry.detect(mask);
        assertTrue(spec.isPresent(), "12×12 courtyard pattern must detect");
        assertTrue(spec.get().maxRun() >= 1);
        assertTrue(spec.get().containsHole(5, 5) || spec.get().containsHole(6, 6));
    }

    @Test
    void annularRunPeaksOnWingMidline() {
        // 10×10 outer, hole 3..6 inclusive → wing thickness 3 → maxRun 1
        var spec = new CourtyardRectangularRoofGeometry.Spec(10, 10, 3, 3, 6, 6, 1);
        assertEquals(-1, CourtyardRectangularRoofGeometry.annularRun(spec, 4, 4));
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 0, 5)); // outer eave
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 2, 5)); // inner eave west
        assertEquals(1, CourtyardRectangularRoofGeometry.annularRun(spec, 1, 5)); // midline west
    }

    @Test
    void annularRunDiagonalUsesChebyshevNotMin() {
        // Review P0-01: hole X=5..10,Z=5..10 at (4,2) — min(dx,dz)=0 false valley; max=2.
        var spec = new CourtyardRectangularRoofGeometry.Spec(16, 16, 5, 5, 10, 10, 4);
        assertEquals(2, CourtyardRectangularRoofGeometry.annularRun(spec, 4, 2));
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 4, 5)); // west eave at hole
        // Four corner cells adjacent to hole corner stay at run 0 (continuous eaves).
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 4, 4));
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 11, 4));
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 4, 11));
        assertEquals(0, CourtyardRectangularRoofGeometry.annularRun(spec, 11, 11));
        // Symmetric diagonal rays must match.
        assertEquals(
                CourtyardRectangularRoofGeometry.annularRun(spec, 4, 2),
                CourtyardRectangularRoofGeometry.annularRun(spec, 2, 4));
    }

    @Test
    void localRidgeOnNarrowWingBelowGlobalMaxRun() {
        // Off-center: west wing thickness 3 (peak run 1), east wing thicker; global maxRun=1.
        var spec = new CourtyardRectangularRoofGeometry.Spec(16, 12, 3, 3, 10, 8, 1);
        assertEquals(2, CourtyardRectangularRoofGeometry.localRunCap(spec, 1, 5));
        assertEquals(1, CourtyardRectangularRoofGeometry.annularRun(spec, 1, 5), "west-wing peak run");
        // Local ridge via uphill==0 at peak even when localCap > run.
        assertEquals(CourtyardRectangularRoofGeometry.SurfaceRole.RIDGE,
                CourtyardRectangularRoofGeometry.surfaceRole(spec, 1, 5));
    }

    @Test
    void rimOnlyMaskWithoutOpeningSetStillDetects() {
        Set<Long> mask = new LinkedHashSet<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (x >= 5 && x <= 10 && z >= 5 && z <= 10) continue;
                mask.add(MassBooleanComposition.pack2(x, z));
            }
        }
        Map<String, Object> params = new HashMap<>();
        params.put("roof_region_mask", List.copyOf(mask));
        params.put("roof_region_mask_status", "VALID_NONEMPTY");
        Component roof = new Component("ROOF", "m", new Vec3i(0, 4, 0),
                new Dimensions(16, 16, 4), List.of(), params);
        var footprint = ComponentFootprintMask.from(
                new SemanticComponent("ROOF", null, roof, null, null, null), params, 16, 16);
        var spec = CourtyardRectangularRoofGeometry.detect(footprint);
        assertTrue(spec.isPresent(), "rim-only mask must detect enclosed rect hole");
        assertTrue(spec.get().containsHole(7, 7));
        int outer = CourtyardRectangularRoofGeometry.annularRun(spec.get(), 0, 8);
        int mid = CourtyardRectangularRoofGeometry.annularRun(spec.get(), 2, 8);
        int inner = CourtyardRectangularRoofGeometry.annularRun(spec.get(), 4, 8);
        assertEquals(0, outer);
        assertTrue(mid > outer);
        assertTrue(mid >= inner);
    }

    @Test
    void solidRectangleNotDetected() {
        Map<String, Object> params = new HashMap<>();
        Component c = new Component("MASS_MAIN", "m", new Vec3i(0, 0, 0),
                new Dimensions(8, 8, 4), List.of(), params);
        var mask = ComponentFootprintMask.from(
                new SemanticComponent("MASS_MAIN", null, c, null, null, null), params, 8, 8);
        assertTrue(CourtyardRectangularRoofGeometry.detect(mask).isEmpty());
    }

    @Test
    void explicitMaskWithOpeningDetects() {
        Set<Long> mask = new LinkedHashSet<>();
        Set<Long> holes = new LinkedHashSet<>();
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                if (x >= 3 && x <= 6 && z >= 3 && z <= 6) {
                    holes.add(MassBooleanComposition.pack2(x, z));
                } else {
                    mask.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        Map<String, Object> params = new HashMap<>();
        params.put("roof_region_mask", List.copyOf(mask));
        params.put("roof_region_mask_status", "VALID_NONEMPTY");
        params.put("roof_opening_mask", List.copyOf(holes));
        Component roof = new Component("ROOF", "m", new Vec3i(0, 4, 0),
                new Dimensions(10, 10, 3), List.of(), params);
        var footprint = ComponentFootprintMask.from(
                new SemanticComponent("ROOF", null, roof, null, null, null), params, 10, 10);
        var spec = CourtyardRectangularRoofGeometry.detect(footprint);
        assertTrue(spec.isPresent());
        assertFalse(spec.get().containsHole(0, 0));
        assertTrue(spec.get().containsHole(4, 4));
        assertEquals(1, CourtyardRectangularRoofGeometry.annularRun(spec.get(), 1, 5));
    }
}
