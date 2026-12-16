package com.formacraft.server.assembly;

import java.util.HashMap;
import java.util.Map;

import static com.formacraft.server.assembly.AssemblyValueParser.clamp;
import static com.formacraft.server.assembly.AssemblyValueParser.d;

/** Internal execution frame for facade operations emitted by a closed SHELL_BOX. */
record ShellOpeningFrame(int width, int depth, int height, double scale, double turns, double phase) {
    static final String KEY = "_compiled_shell_frame";

    static ShellOpeningFrame from(Map<String,Object> box, int w, int depth, int h) {
        double scale = d(box.get("topScale"), 1.0);
        double turns = clamp(d(box.get("twistTurns"), d(box.get("twist_turns"), 0)), -2, 2);
        double phase = clamp(d(box.get("twistPhase"), d(box.get("twist_phase"), 0)), 0, 1);
        if (scale == 1.0 && !AssemblyShellOps.hasTwist(turns, phase)) return null;
        return new ShellOpeningFrame(clamp(w, 5, 129), clamp(depth, 5, 129), clamp(h, 6, 255),
                scale, turns, phase);
    }

    @FunctionalInterface
    interface Writer<T> {
        void put(int x, int y, int z, T state);
    }

    private record Sample<T>(int u, int inset, int[] position, T state) {}

    AssemblyFacadeOps.OpeningPlane planeAt(String face, int y) {
        if (y < 0 || y > height) throw new AssemblyFacadeOps.InvalidOpening(
                face + " facade outside shell height at y=" + y);
        var slice = AssemblyShellOps.sliceAt(width, depth, height, scale, y);
        return AssemblyFacadeOps.OpeningPlane.of(face, slice.minX(), slice.maxX(), slice.minZ(), slice.maxZ());
    }

    private boolean inside(int x, int z, int y) {
        var slice = AssemblyShellOps.sliceAt(width, depth, height, scale, y);
        return x >= slice.minX() && x <= slice.maxX() && z >= slice.minZ() && z <= slice.maxZ();
    }

    <T> Writer<T> project(String face, AssemblyFacadeOps.OpeningPlane base, Writer<T> target) {
        // Each opening emits in increasing tangent order per row. Never connect
        // separate panes across a gap, or connect recessed tracery to the wall.
        Map<Integer, Sample<T>> previous = new HashMap<>();
        boolean twist = AssemblyShellOps.hasTwist(turns, phase);
        var planes = new AssemblyFacadeOps.OpeningPlane[height + 1];
        return (x, y, z, state) -> {
            if (y < 0 || y > height) throw new AssemblyFacadeOps.InvalidOpening(
                    face + " opening outside shell height at y=" + y);
            if (planes[y] == null) planes[y] = planeAt(face, y);
            var plane = planes[y];
            int u = base.alongX() ? x : z;
            int inset = (base.alongX() ? z : x) - base.fixed();
            int localX = plane.x(u) + (base.alongX() ? 0 : inset);
            int localZ = plane.z(u) + (base.alongX() ? inset : 0);
            // Ordinary cells already lie on the face. Recessed tracery also
            // needs a check against the opposite side of this same slice.
            if (u < plane.min() || u > plane.max() || (inset != 0 && !inside(localX, localZ, y))) {
                throw new AssemblyFacadeOps.InvalidOpening(face + " opening exceeds shell at y=" + y
                        + ", column=" + u + ", available=" + plane.min() + ".." + plane.max());
            }
            int[] pos = AssemblyShellOps.twistXZ(localX, localZ, y, height, turns, phase, twist);
            if (twist) {
                Sample<T> last = previous.put(y, new Sample<>(u, inset, pos, state));
                if (last != null && last.u + 1 == u && last.inset == inset) {
                    int[] step = AssemblyShellOps.bridgeCell(last.position, pos);
                    if (step != null) target.put(step[0], y, step[1], last.state);
                }
            }
            target.put(pos[0], y, pos[1], state);
        };
    }
}
