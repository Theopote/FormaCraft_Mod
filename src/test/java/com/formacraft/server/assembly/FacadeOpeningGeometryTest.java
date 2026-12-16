package com.formacraft.server.assembly;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FacadeOpeningGeometryTest {
    private static Map<String,Object> emit(Map<String,Object> opening) {
        List<Map<String,Object>> ops = new ArrayList<>();
        AssemblyComponentEmitter.emitFacadeOpsForBox(ops, Map.of("openings", List.of(opening)), 16, 12, 10);
        assertEquals(1, ops.size());
        return ops.getFirst();
    }

    @Test void authoredDoorSurvivesCompilation() {
        var op = emit(Map.of("kind","DOOR","face","SOUTH","doorW",4,"doorH",5,
                "sillY",0,"frameThickness",0,"frame","minecraft:quartz_block"));
        assertEquals(4, op.get("doorW"));
        assertEquals(5, op.get("doorH"));
        assertEquals(0, op.get("sillY"));
        assertEquals(0, op.get("frameThickness"));
        assertEquals("minecraft:quartz_block", op.get("frame"));
    }

    @Test void evenShellHasExactlyItsAuthoredBounds() {
        var op = emit(Map.of("kind","WINDOW_GRID","face","EAST"));
        assertEquals(7, op.get("x1"));
        assertEquals(-8, op.get("x0"));
        assertEquals(5, op.get("z1"));
        assertEquals(-6, op.get("z0"));
    }

    @Test void absentDoorSillStartsAboveSlabAndNoOpeningsMeansNone() {
        assertEquals(1, emit(Map.of("kind","DOOR","face","NORTH")).get("sillY"));
        List<Map<String,Object>> ops = new ArrayList<>();
        AssemblyComponentEmitter.emitFacadeOpsForBox(ops, Map.of("openings", List.of()), 15, 11, 10);
        assertTrue(ops.isEmpty());
    }

    private record Cell(int x, int y, int z, boolean trim) {}

    @Test void allDoorSizesKeepClearWidthAndHeightOnTheRequestedWall() {
        for (String face : List.of("NORTH","SOUTH","EAST","WEST")) {
            boolean alongX = face.equals("NORTH") || face.equals("SOUTH");
            int fixed = switch (face) {
                case "NORTH" -> -6;
                case "SOUTH" -> 5;
                case "EAST" -> 7;
                default -> -8;
            };
            var plane = AssemblyFacadeOps.OpeningPlane.of(face, -8, 7, -6, 5);
            for (int width = 1; width <= 7; width++) {
                for (int height = 2; height <= 10; height++) {
                    List<Cell> cells = new ArrayList<>();
                    plane.door(1, width, height, 1, 12,
                            (x,y,z,trim) -> cells.add(new Cell(x,y,z,trim)));
                    assertTrue(cells.stream().allMatch(c -> (alongX ? c.z : c.x) == fixed));
                    assertEquals((width + 2) * (height + 1), cells.size());
                    assertEquals(width * height, cells.stream().filter(c -> !c.trim).count());
                    int start = plane.min() + (plane.span() - width) / 2;
                    for (int u = start; u < start + width; u++) {
                        for (int y = 1; y <= height; y++) {
                            assertTrue(cells.contains(new Cell(alongX ? u : fixed,y,alongX ? fixed : u,false)));
                        }
                    }
                }
            }
        }
    }

    @Test void windowWidthAndNegativeCoordinatesRemainExactWithoutTrim() {
        for (String face : List.of("NORTH","SOUTH","EAST","WEST")) {
            var plane = AssemblyFacadeOps.OpeningPlane.of(face,-24,-10,-40,-20);
            for (int w = 1; w <= 9; w++) {
                List<Cell> cells = new ArrayList<>();
                plane.window(plane.min(),2,w,3,0,0,2,2,0,9,
                        (x,y,z,trim) -> cells.add(new Cell(x,y,z,trim)));
                assertEquals(w * 3, cells.stream().distinct().count());
                assertFalse(cells.stream().anyMatch(Cell::trim));
                for (int i = 0; i < w; i++) {
                    int u = plane.min() + i;
                    assertTrue(cells.contains(new Cell(plane.x(u),2,plane.z(u),false)));
                }
            }
        }
    }

    @Test void narrowFramesDoNotCoverGlassOrAdjacentPanes() {
        var plane = AssemblyFacadeOps.OpeningPlane.of("SOUTH",-8,7,-6,5);
        for (int gap : List.of(0,1,2)) {
            List<Cell> cells = new ArrayList<>();
            for (int start : List.of(-3,-1 + gap)) {
                plane.window(start,2,2,3,1,0,gap,1,0,9,
                        (x,y,z,trim) -> cells.add(new Cell(x,y,z,trim)));
            }
            assertEquals(4, cells.stream().filter(c -> !c.trim).count());
            for (Cell c : cells) {
                if (!c.trim) assertFalse(cells.contains(new Cell(c.x,c.y,c.z,true)));
            }
        }
    }

    @Test void conflictingMullionsFailBeforeWritingAnyCell() {
        var plane = AssemblyFacadeOps.OpeningPlane.of("NORTH", -5, 5, -7, 7);
        for (int step : List.of(1, 2)) {
            assertThrows(AssemblyFacadeOps.InvalidOpening.class, () ->
                    plane.window(-2, 1, 5, 5, 2, step, 1, 1, 0, 9,
                            (x,y,z,trim) -> fail("conflicting grid wrote a cell")));
        }
        List<Cell> cells = new ArrayList<>();
        plane.window(-2, 1, 5, 5, 2, 3, 1, 1, 0, 9,
                (x,y,z,trim) -> cells.add(new Cell(x,y,z,trim)));
        assertEquals(List.of(new Cell(0, 3, -7, false)), cells.stream().filter(c -> !c.trim).toList());
    }

    @Test void explicitZeroFrameAndImpossibleApertures() {
        var plane = AssemblyFacadeOps.OpeningPlane.of("EAST",0,5,0,3);
        List<Cell> cells = new ArrayList<>();
        plane.requireFit(true,4,3,0,0,2);
        plane.door(0,4,3,0,2,(x,y,z,trim) -> cells.add(new Cell(x,y,z,trim)));
        assertEquals(12,cells.size());
        assertFalse(cells.stream().anyMatch(Cell::trim));
        assertThrows(AssemblyFacadeOps.InvalidOpening.class, () -> plane.requireFit(true,5,3,0,0,2));
        assertThrows(AssemblyFacadeOps.InvalidOpening.class, () -> plane.requireFit(true,4,3,1,0,2));
        assertThrows(AssemblyFacadeOps.InvalidOpening.class, () -> plane.requireFit(false,2,4,0,0,2));
    }

    @Test void compilerPreservesOmissionAndExplicitGridParameters() {
        var defaults = emit(Map.of("face", "WEST", "kind", "WINDOW_GRID"));
        for (String key : List.of("rows","cols","gapX","gapY","marginX","marginY","sillY")) {
            assertFalse(defaults.containsKey(key), key);
        }
        var explicit = emit(Map.of("face", "WEST", "kind", "WINDOW_GRID", "rows", 3,
                "cols", 4, "marginX", 0, "gapX", 0, "sillY", 0));
        assertEquals(3, explicit.get("rows"));
        assertEquals(4, explicit.get("cols"));
        assertEquals(0, explicit.get("marginX"));
        assertEquals(0, explicit.get("gapX"));
        assertEquals(0, explicit.get("sillY"));
    }

    @Test void explicitCountsFitByChangingOnlyMissingSpacing() {
        var grid = AssemblyFacadeOps.GridAxis.fit(Map.of("cols",4,"marginX",1), false,-8,7,3);
        assertEquals(new AssemblyFacadeOps.GridAxis(-6,4,0), grid);
        var rows = AssemblyFacadeOps.GridAxis.fit(Map.of("rows",3,"sillY",0,"gapY",0),true,0,8,3);
        assertEquals(new AssemblyFacadeOps.GridAxis(0,3,0), rows);
        var auto = AssemblyFacadeOps.GridAxis.fit(Map.of(),false,-2,2,3);
        assertEquals(1, auto.count());
        assertEquals(-1, auto.start());
    }

    @Test void impossibleGridIsReportedInsteadOfDroppingRowsOrMovingSill() {
        for (Map<String,Object> fields : List.<Map<String,Object>>of(
                Map.of("rows",3,"marginY",1,"gapY",1),
                Map.of("rows",2,"sillY",5),
                Map.of("sillY",0,"marginY",1),
                Map.of("rows",13), Map.of("gapY",-1), Map.of("rows",1.5))) {
            assertThrows(AssemblyFacadeOps.InvalidOpening.class,
                    () -> AssemblyFacadeOps.GridAxis.fit(fields,true,0,9,3), fields.toString());
        }
    }

    @Test void exactWidthGridSurvivesTranslationAndOneLessCellIsRejected() {
        for (int n = 1; n <= 24; n++) {
            for (int gap = 0; gap <= 3; gap++) {
                var fields = Map.<String,Object>of("cols",n,"gapX",gap,"marginX",1);
                int span = 2 + n * 3 + (n - 1) * gap;
                for (int min : List.of(-101, -1, 23)) {
                    var grid = AssemblyFacadeOps.GridAxis.fit(fields,false,min,min + span - 1,3);
                    assertEquals(new AssemblyFacadeOps.GridAxis(min + 1,n,gap), grid);
                    assertThrows(AssemblyFacadeOps.InvalidOpening.class, () ->
                            AssemblyFacadeOps.GridAxis.fit(fields,false,min,min + span - 2,3));
                }
            }
        }
    }
}
