package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Vec3i;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class JunctionApertureGeometryTest {
    private static List<Vec3i> wall(String face, int start, int span, int fixed) {
        List<Vec3i> cells = new ArrayList<>();
        for (int t = start; t < start + span; t++) {
            for (int y = 2; y < 5; y++) {
                cells.add(face.equals("EAST") || face.equals("WEST")
                        ? new Vec3i(fixed, y, t) : new Vec3i(t, y, fixed));
            }
        }
        return cells;
    }

    @Test void centeredForAllFacesWidthsAndTranslations() {
        for (String face : List.of("EAST", "WEST", "NORTH", "SOUTH")) {
            for (int start : List.of(10, -3, -40)) {
                for (int span = 1; span <= 9; span++) {
                    for (int width = 1; width <= span; width++) {
                        var r = MassJunctionGeometry.throughThicknessOpening(
                                wall(face, start, span, 0), face, 1, 2, width, 3, 0, 2);
                        String msg = face + " start=" + start + " span=" + span + " width=" + width;
                        assertFalse(r.insufficientContact(), msg);
                        assertEquals(wall(face, start + (span - width) / 2, width, 0), r.omitPlanA(), msg);
                        assertEquals(width * 9, r.carvePlan().size(), msg);
                        assertEquals(width * 3, r.floorPlacePlan().size(), msg);
                        assertEquals(r.carvePlan().stream().filter(c -> c.y() == 2)
                                .map(c -> new Vec3i(c.x(), 0, c.z())).toList(), r.floorPlacePlan(), msg);
                    }
                }
            }
        }
    }

    @Test void thickWallsKeepOrderedFloorAndUnchangedClearHeight() {
        var cells = wall("WEST", -1, 1, 0);
        var r = MassJunctionGeometry.throughThicknessOpening(cells, "WEST", 2, 2, 1, 3, 0, 2);
        assertEquals(List.of(new Vec3i(0, 0, -1), new Vec3i(1, 0, -1),
                new Vec3i(-1, 0, -1), new Vec3i(-2, 0, -1)), r.floorPlacePlan());
        assertEquals(12, r.carvePlan().size());
        assertEquals(new Vec3i(0, 2, -1), r.portalPlanAnchor());
        assertTrue(MassJunctionGeometry.throughThicknessOpening(cells, "WEST", 2, 2, 1, 4, 0, 2)
                .insufficientContact());
    }

    @Test void brokenCenterNeverInventsContact() {
        var cells = wall("SOUTH", 0, 7, 0);
        cells.remove(new Vec3i(3, 3, 0));
        var r = MassJunctionGeometry.throughThicknessOpening(cells, "SOUTH", 1, 1, 3, 3, 0, 2);
        assertTrue(r.insufficientContact());
        assertTrue(r.carvePlan().isEmpty());
    }

    @Test void completeRegionBeatsLargerBrokenContact() {
        var cells = wall("SOUTH", 0, 7, 0);
        cells.remove(new Vec3i(3, 3, 0));
        cells.addAll(wall("SOUTH", 10, 3, 0));
        var r = MassJunctionGeometry.throughThicknessOpening(cells, "SOUTH", 1, 1, 3, 3, 0, 2);
        assertEquals(wall("SOUTH", 10, 3, 0), r.omitPlanA());
    }

    @Test void unrepresentableWallThicknessCannotProducePartialSuccess() {
        var cells = wall("EAST", 0, 3, (1 << 20) - 1);
        var r = MassJunctionGeometry.throughThicknessOpening(cells, "EAST", 1, 2, 3, 3, 0, 2);
        assertTrue(r.insufficientContact());
        assertTrue(r.carvePlan().isEmpty());
    }
}
