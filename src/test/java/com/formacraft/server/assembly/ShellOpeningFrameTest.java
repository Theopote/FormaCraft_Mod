package com.formacraft.server.assembly;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ShellOpeningFrameTest {
    private record Cell(int x, int y, int z, String material) {}

    @Test void compiledBoxOwnsItsFrameOnly() {
        var ops = new ArrayList<Map<String, Object>>();
        var opening = Map.of("kind", "DOOR", "face", "EAST");
        AssemblyComponentEmitter.emitComponent(ops, Map.of("type", "SHELL_BOX", "w", 16, "d", 12, "h", 10,
                "twist_turns", 0.25, "topScale", 0.5, "openings", List.of(opening)));
        AssemblyComponentEmitter.emitComponent(ops, Map.of("type", "SHELL_BOX", "openings", List.of(opening)));
        var doors = ops.stream().filter(o -> "OPENINGS".equals(o.get("op"))).toList();
        assertEquals(2, doors.size());
        assertEquals(new ShellOpeningFrame(16,12,10,0.5,0.25,0), doors.getFirst().get(ShellOpeningFrame.KEY));
        assertFalse(doors.getLast().containsKey(ShellOpeningFrame.KEY));
    }

    @Test void taperedFacesUseInclusiveBoundsAndKeepInset() {
        var host = new ShellOpeningFrame(16,12,10,0.5,0,0);
        var cells = new ArrayList<Cell>();
        for (String face : List.of("NORTH","SOUTH","WEST","EAST")) {
            var plane = AssemblyFacadeOps.OpeningPlane.of(face,-8,7,-6,5);
            var writer = host.<String>project(face, plane, (x,y,z,m) -> cells.add(new Cell(x,y,z,m)));
            writer.put(plane.x(1),10,plane.z(1),"glass");
        }
        assertEquals(List.of(new Cell(1,10,-3,"glass"), new Cell(1,10,2,"glass"),
                new Cell(-4,10,1,"glass"), new Cell(3,10,1,"glass")), cells);
        var south = AssemblyFacadeOps.OpeningPlane.of("SOUTH",-8,7,-6,5);
        var writer = host.<String>project("SOUTH",south,(x,y,z,m) -> cells.add(new Cell(x,y,z,m)));
        writer.put(1,10,4,"tracery");
        assertEquals(new Cell(1,10,1,"tracery"),cells.getLast());
        assertThrows(AssemblyFacadeOps.InvalidOpening.class, () -> writer.put(4,10,5,"glass"));
        assertEquals(5, cells.size());
    }

    @Test void rotationFollowsHeightAndPhase() {
        var south = AssemblyFacadeOps.OpeningPlane.of("SOUTH",-8,7,-6,5);
        var host = new ShellOpeningFrame(16,12,10,0.5,0.25,0.25);
        var cells = new ArrayList<Cell>();
        var writer = host.<String>project("SOUTH",south,(x,y,z,m) -> cells.add(new Cell(x,y,z,m)));
        writer.put(1,0,5,"air");
        writer.put(1,10,5,"glass");
        assertEquals(List.of(new Cell(-5,0,1,"air"),new Cell(-1,10,-2,"glass")),cells);
    }

    @Test void diagonalWallStepsAreOpenedButGapsAreNotBridged() {
        var plane = AssemblyFacadeOps.OpeningPlane.of("SOUTH",-6,6,-4,4);
        var host = new ShellOpeningFrame(13,9,10,1,0,0.125);
        var cells = new ArrayList<Cell>();
        var writer = host.<String>project("SOUTH",plane,(x,y,z,m) -> cells.add(new Cell(x,y,z,m)));
        writer.put(0,3,4,"air");
        writer.put(1,3,4,"air");
        assertEquals(List.of(new Cell(-3,3,3,"air"),new Cell(-2,3,3,"air"),new Cell(-2,3,4,"air")),cells);
        writer.put(4,3,4,"glass");
        assertEquals(4,cells.size());
    }

    @Test void archesHaveExactSpanAndSymmetricStonework() {
        for (boolean pointed : List.of(false,true)) {
            for (int width = 1; width <= 9; width++) {
                for (int height = 1; height <= 12; height++) {
                    var arch = new AssemblyFacadeOps.ArchProfile(width,height,pointed);
                    assertFalse(arch.contains(-1,0));
                    assertFalse(arch.contains(width,0));
                    for (int i = 0; i < width; i++) {
                        assertTrue(arch.contains(i,0));
                        int mirror = width - 1 - i;
                        assertEquals(arch.central(i),arch.central(mirror));
                        for (int row = 0; row < height; row++) {
                            assertEquals(arch.contains(i,row),arch.contains(mirror,row));
                            assertEquals(arch.border(i,row,1),arch.border(mirror,row,1));
                        }
                    }
                }
            }
        }
        var arch = new AssemblyFacadeOps.ArchProfile(6,8,false);
        assertTrue(arch.border(0,2,1));
        assertFalse(arch.border(0,2,0));
        assertFalse(arch.border(2,2,1));
        assertTrue(arch.central(2) && arch.central(3));
    }

    @Test void patternAndOpeningsShareTheSameCompiledShell() {
        var ops = new ArrayList<Map<String,Object>>();
        AssemblyComponentEmitter.emitComponent(ops, Map.of("type","SHELL_BOX","w",15,"d",13,"h",12,
                "twistPhase",0.125,"topScale",0.75,
                "surfacePattern",Map.of("face","WEST","type","STRIPES_V"),
                "openings",List.of(Map.of("kind","ARCH_WINDOW","face","WEST"))));
        var pattern = ops.stream().filter(o -> "SURFACE_PATTERN".equals(o.get("op"))).findFirst().orElseThrow();
        var opening = ops.stream().filter(o -> "OPENINGS".equals(o.get("op"))).findFirst().orElseThrow();
        var host = assertInstanceOf(ShellOpeningFrame.class, pattern.get(ShellOpeningFrame.KEY));
        assertSame(host, opening.get(ShellOpeningFrame.KEY));
        assertEquals(13,host.planeAt("WEST",0).span());
        assertEquals(10,host.planeAt("WEST",12).span());
    }

    @Test void projectedRowsExactlyMatchShellRasterForBothTwistDirections() {
        for (double turns : List.of(-0.5, 0.0, 0.75)) {
            for (int width : List.of(15,16)) {
                var host = new ShellOpeningFrame(width,12,10,0.65,turns,0.125);
                for (String face : List.of("NORTH","SOUTH","EAST","WEST")) {
                    var base = host.planeAt(face,0);
                    var actual = new ArrayList<Cell>();
                    var expected = new ArrayList<Cell>();
                    var writer = host.<String>project(face,base,(x,y,z,m) -> actual.add(new Cell(x,y,z,m)));
                    for (int y = 0; y <= 10; y++) {
                        var slice = AssemblyShellOps.sliceAt(width,12,10,0.65,y);
                        boolean xAxis = face.equals("NORTH") || face.equals("SOUTH");
                        int min = xAxis ? slice.minX() : slice.minZ();
                        int max = xAxis ? slice.maxX() : slice.maxZ();
                        int fixed = switch (face) {
                            case "NORTH" -> slice.minZ();
                            case "SOUTH" -> slice.maxZ();
                            case "WEST" -> slice.minX();
                            default -> slice.maxX();
                        };
                        int[] previous = null;
                        for (int u = min; u <= max; u++) {
                            int[] pos = AssemblyShellOps.twistXZ(xAxis ? u : fixed, xAxis ? fixed : u,
                                    y,10,turns,0.125,true);
                            if (previous != null) {
                                int[] step = AssemblyShellOps.bridgeCell(previous,pos);
                                if (step != null) expected.add(new Cell(step[0],y,step[1],"glass"));
                            }
                            expected.add(new Cell(pos[0],y,pos[1],"glass"));
                            previous = pos;
                            writer.put(base.x(u),y,base.z(u),"glass");
                        }
                    }
                    assertEquals(expected,actual,face + " " + turns + " " + width);
                }
            }
        }
    }
}
