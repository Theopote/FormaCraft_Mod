package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Continuous ridge/hip/eave topology extractor & final-surface binder (Phase 02.4.3-C.1, Tasks 3–5).
 *
 * <p>Supports rectangular {@code GABLE} (including {@code DOUBLE_GABLE}/{@code XUANSHAN}),
 * rectangular {@code HIP} (including degenerate square HIP), and rectangular {@code PYRAMID},
 * across odd/even spans, width/depth swaps, ridge orientations, world translations,
 * continuous {@link RoofProfile} curves, and {@link RoofCornerLift.BoundField} 3D eaves/hips.
 * Classification: GEOMETRY (read-only derived facts; never mutates roof block generation).
 */
public final class RoofTopologyExtractor {
    private RoofTopologyExtractor() {}

    /**
     * Derive continuous 3D topology directly from resolved roof geometry (unbound).
     */
    public static RoofTopology.RoofTopologyNetwork extract(
            String roofId,
            String hostId,
            RoofTypeKind roofType,
            int baseX,
            int baseY,
            int baseZ,
            int width,
            int depth,
            int height,
            boolean ridgeAlongDepth,
            RoofProfile profile,
            RoofCornerLift.BoundField cornerField
    ) {
        RoofProfile prof = profile != null ? profile : RoofProfile.LINEAR;
        RoofCornerLift.BoundField lift = cornerField != null ? cornerField : RoofCornerLift.BoundField.ZERO;
        if (roofType == null || width < 2 || depth < 2 || height < 1) {
            throw new IllegalArgumentException("E_ROOF_TOPOLOGY_INVALID: insufficient dimensions for topology extraction");
        }
        return switch (roofType) {
            case GABLE, DOUBLE_GABLE, XUANSHAN ->
                    extractGable(roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, ridgeAlongDepth, prof);
            case HIP ->
                    extractHip(roofId, hostId, baseX, baseY, baseZ, width, depth, height, prof, lift);
            case PYRAMID ->
                    extractPyramid(roofId, hostId, baseX, baseY, baseZ, width, depth, height, prof, lift);
            default -> throw new IllegalArgumentException(
                    "E_ROOF_TOPOLOGY_UNSUPPORTED: C.1 basic topology supports rectangular GABLE/HIP/PYRAMID, got " + roofType);
        };
    }

    private static RoofTopology.RoofTopologyNetwork extractGable(
            String roofId, String hostId, RoofTypeKind roofType,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            boolean ridgeAlongDepth, RoofProfile profile
    ) {
        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;
        double cx = baseX + (width - 1.0) / 2.0;
        double cz = baseZ + (depth - 1.0) / 2.0;
        int cellsPerFace = (width * depth) / 2;

        List<RoofTopology.RoofFaceRef> faces;
        RoofTopology.Point3d rStart, rEnd;
        RoofTopology.Point3d cNW = new RoofTopology.Point3d(x0, baseY, z0);
        RoofTopology.Point3d cNE = new RoofTopology.Point3d(x1, baseY, z0);
        RoofTopology.Point3d cSW = new RoofTopology.Point3d(x0, baseY, z1);
        RoofTopology.Point3d cSE = new RoofTopology.Point3d(x1, baseY, z1);

        List<RoofTopology.RoofVertex> vertices = new ArrayList<>();
        List<RoofTopology.RoofEdge> edges = new ArrayList<>();

        if (ridgeAlongDepth) {
            faces = List.of(
                    new RoofTopology.RoofFaceRef("face_west", "slope", "west", cellsPerFace),
                    new RoofTopology.RoofFaceRef("face_east", "slope", "east", width * depth - cellsPerFace));
            rStart = new RoofTopology.Point3d(cx, peakY, z0);
            rEnd = new RoofTopology.Point3d(cx, peakY, z1);
            vertices.add(new RoofTopology.RoofVertex("ridge_north", RoofTopology.VertexKind.RIDGE_END,
                    rStart, new RoofTopology.Vec3d(0, 0, -1), List.of("face_west", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("ridge_south", RoofTopology.VertexKind.RIDGE_END,
                    rEnd, new RoofTopology.Vec3d(0, 0, 1), List.of("face_west", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER, cNW, new RoofTopology.Vec3d(-1, 0, -1), List.of("face_west"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER, cNE, new RoofTopology.Vec3d(1, 0, -1), List.of("face_east"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER, cSW, new RoofTopology.Vec3d(-1, 0, 1), List.of("face_west"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER, cSE, new RoofTopology.Vec3d(1, 0, 1), List.of("face_east"), RoofTopology.SurfaceBinding.UNBOUND));

            edges.add(sampleLineEdge("main_ridge", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_north", "ridge_south",
                    rStart, rEnd, Math.max(2, depth), List.of("face_west", "face_east"),
                    (x, z) -> peakY));
            edges.add(sampleLineEdge("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw",
                    cNW, cSW, Math.max(2, depth), List.of("face_west"), (x, z) -> (double) baseY));
            edges.add(sampleLineEdge("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se",
                    cNE, cSE, Math.max(2, depth), List.of("face_east"), (x, z) -> (double) baseY));

            double halfW = Math.max(1e-6, (width - 1.0) / 2.0);
            java.util.function.DoubleBinaryOperator gableY = (wx, wz) -> {
                double lx = wx - baseX;
                double t = clamp01(Math.min(lx, (width - 1.0) - lx) / halfW);
                return baseY + profile.evaluate(t) * maxRise;
            };
            int steps = Math.max(3, (int) Math.ceil(halfW) + 1);
            edges.add(sampleLineEdge("gable_nw", RoofTopology.EdgeKind.GABLE_EDGE, "eave_nw", "ridge_north", cNW, rStart, steps, List.of("face_west"), gableY));
            edges.add(sampleLineEdge("gable_ne", RoofTopology.EdgeKind.GABLE_EDGE, "eave_ne", "ridge_north", cNE, rStart, steps, List.of("face_east"), gableY));
            edges.add(sampleLineEdge("gable_sw", RoofTopology.EdgeKind.GABLE_EDGE, "eave_sw", "ridge_south", cSW, rEnd, steps, List.of("face_west"), gableY));
            edges.add(sampleLineEdge("gable_se", RoofTopology.EdgeKind.GABLE_EDGE, "eave_se", "ridge_south", cSE, rEnd, steps, List.of("face_east"), gableY));
        } else {
            faces = List.of(
                    new RoofTopology.RoofFaceRef("face_north", "slope", "north", cellsPerFace),
                    new RoofTopology.RoofFaceRef("face_south", "slope", "south", width * depth - cellsPerFace));
            rStart = new RoofTopology.Point3d(x0, peakY, cz);
            rEnd = new RoofTopology.Point3d(x1, peakY, cz);
            vertices.add(new RoofTopology.RoofVertex("ridge_west", RoofTopology.VertexKind.RIDGE_END,
                    rStart, new RoofTopology.Vec3d(-1, 0, 0), List.of("face_north", "face_south"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("ridge_east", RoofTopology.VertexKind.RIDGE_END,
                    rEnd, new RoofTopology.Vec3d(1, 0, 0), List.of("face_north", "face_south"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER, cNW, new RoofTopology.Vec3d(-1, 0, -1), List.of("face_north"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER, cNE, new RoofTopology.Vec3d(1, 0, -1), List.of("face_north"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER, cSW, new RoofTopology.Vec3d(-1, 0, 1), List.of("face_south"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER, cSE, new RoofTopology.Vec3d(1, 0, 1), List.of("face_south"), RoofTopology.SurfaceBinding.UNBOUND));

            edges.add(sampleLineEdge("main_ridge", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_west", "ridge_east",
                    rStart, rEnd, Math.max(2, width), List.of("face_north", "face_south"),
                    (x, z) -> peakY));
            edges.add(sampleLineEdge("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne",
                    cNW, cNE, Math.max(2, width), List.of("face_north"), (x, z) -> (double) baseY));
            edges.add(sampleLineEdge("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se",
                    cSW, cSE, Math.max(2, width), List.of("face_south"), (x, z) -> (double) baseY));

            double halfD = Math.max(1e-6, (depth - 1.0) / 2.0);
            java.util.function.DoubleBinaryOperator gableY = (wx, wz) -> {
                double lz = wz - baseZ;
                double t = clamp01(Math.min(lz, (depth - 1.0) - lz) / halfD);
                return baseY + profile.evaluate(t) * maxRise;
            };
            int steps = Math.max(3, (int) Math.ceil(halfD) + 1);
            edges.add(sampleLineEdge("gable_nw", RoofTopology.EdgeKind.GABLE_EDGE, "eave_nw", "ridge_west", cNW, rStart, steps, List.of("face_north"), gableY));
            edges.add(sampleLineEdge("gable_sw", RoofTopology.EdgeKind.GABLE_EDGE, "eave_sw", "ridge_west", cSW, rStart, steps, List.of("face_south"), gableY));
            edges.add(sampleLineEdge("gable_ne", RoofTopology.EdgeKind.GABLE_EDGE, "eave_ne", "ridge_east", cNE, rEnd, steps, List.of("face_north"), gableY));
            edges.add(sampleLineEdge("gable_se", RoofTopology.EdgeKind.GABLE_EDGE, "eave_se", "ridge_east", cSE, rEnd, steps, List.of("face_south"), gableY));
        }

        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, roofType, baseY, peakY, false, vertices, edges, faces);
    }

    private static RoofTopology.RoofTopologyNetwork extractHip(
            String roofId, String hostId,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            RoofProfile profile, RoofCornerLift.BoundField lift
    ) {
        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;
        double halfMin = Math.max(1e-6, (Math.min(width, depth) - 1.0) / 2.0);

        java.util.function.DoubleBinaryOperator hipY = (wx, wz) -> {
            double lx = wx - baseX;
            double lz = wz - baseZ;
            double ed = Math.min(Math.min(lx, (width - 1.0) - lx), Math.min(lz, (depth - 1.0) - lz));
            double t = clamp01(ed / halfMin);
            return baseY + profile.evaluate(t) * maxRise + lift.liftAt(lx, lz);
        };

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("face_north", "slope", "north", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_south", "slope", "south", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_west", "slope", "west", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_east", "slope", "east", width * depth - 3 * ((width * depth) / 4)));

        RoofTopology.Point3d cNW = new RoofTopology.Point3d(x0, hipY.applyAsDouble(x0, z0), z0);
        RoofTopology.Point3d cNE = new RoofTopology.Point3d(x1, hipY.applyAsDouble(x1, z0), z0);
        RoofTopology.Point3d cSW = new RoofTopology.Point3d(x0, hipY.applyAsDouble(x0, z1), z1);
        RoofTopology.Point3d cSE = new RoofTopology.Point3d(x1, hipY.applyAsDouble(x1, z1), z1);

        List<RoofTopology.RoofVertex> vertices = new ArrayList<>();
        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        boolean squareDegenerate = (width == depth);
        int hipSteps = Math.max(4, (int) Math.ceil(halfMin) + 2);

        if (squareDegenerate) {
            // Degenerate square HIP: single central APEX, zero MAIN_RIDGE edges (never emit zero-length ridge!).
            RoofTopology.Point3d apex = new RoofTopology.Point3d(
                    baseX + (width - 1.0) / 2.0, peakY, baseZ + (depth - 1.0) / 2.0);
            vertices.add(new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX,
                    apex, new RoofTopology.Vec3d(0, 1, 0),
                    List.of("face_north", "face_south", "face_west", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
            addCornerVertices(vertices, cNW, cNE, cSW, cSE);
            edges.add(sampleLineEdge("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "apex_center", cNW, apex, hipSteps, List.of("face_north", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "apex_center", cNE, apex, hipSteps, List.of("face_north", "face_east"), hipY));
            edges.add(sampleLineEdge("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "apex_center", cSW, apex, hipSteps, List.of("face_south", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "apex_center", cSE, apex, hipSteps, List.of("face_south", "face_east"), hipY));
        } else if (width > depth) {
            double zMid = baseZ + (depth - 1.0) / 2.0;
            RoofTopology.Point3d jW = new RoofTopology.Point3d(baseX + halfMin, peakY, zMid);
            RoofTopology.Point3d jE = new RoofTopology.Point3d(baseX + (width - 1.0) - halfMin, peakY, zMid);
            vertices.add(new RoofTopology.RoofVertex("junction_west", RoofTopology.VertexKind.JUNCTION,
                    jW, new RoofTopology.Vec3d(-1, 0, 0), List.of("face_north", "face_south", "face_west"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("junction_east", RoofTopology.VertexKind.JUNCTION,
                    jE, new RoofTopology.Vec3d(1, 0, 0), List.of("face_north", "face_south", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
            addCornerVertices(vertices, cNW, cNE, cSW, cSE);
            edges.add(sampleLineEdge("main_ridge", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_west", "junction_east",
                    jW, jE, Math.max(2, width - depth + 1), List.of("face_north", "face_south"), (x, z) -> peakY));
            edges.add(sampleLineEdge("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "junction_west", cNW, jW, hipSteps, List.of("face_north", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "junction_west", cSW, jW, hipSteps, List.of("face_south", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "junction_east", cNE, jE, hipSteps, List.of("face_north", "face_east"), hipY));
            edges.add(sampleLineEdge("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "junction_east", cSE, jE, hipSteps, List.of("face_south", "face_east"), hipY));
        } else {
            double xMid = baseX + (width - 1.0) / 2.0;
            RoofTopology.Point3d jN = new RoofTopology.Point3d(xMid, peakY, baseZ + halfMin);
            RoofTopology.Point3d jS = new RoofTopology.Point3d(xMid, peakY, baseZ + (depth - 1.0) - halfMin);
            vertices.add(new RoofTopology.RoofVertex("junction_north", RoofTopology.VertexKind.JUNCTION,
                    jN, new RoofTopology.Vec3d(0, 0, -1), List.of("face_west", "face_east", "face_north"), RoofTopology.SurfaceBinding.UNBOUND));
            vertices.add(new RoofTopology.RoofVertex("junction_south", RoofTopology.VertexKind.JUNCTION,
                    jS, new RoofTopology.Vec3d(0, 0, 1), List.of("face_west", "face_east", "face_south"), RoofTopology.SurfaceBinding.UNBOUND));
            addCornerVertices(vertices, cNW, cNE, cSW, cSE);
            edges.add(sampleLineEdge("main_ridge", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_north", "junction_south",
                    jN, jS, Math.max(2, depth - width + 1), List.of("face_west", "face_east"), (x, z) -> peakY));
            edges.add(sampleLineEdge("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "junction_north", cNW, jN, hipSteps, List.of("face_north", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "junction_north", cNE, jN, hipSteps, List.of("face_north", "face_east"), hipY));
            edges.add(sampleLineEdge("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "junction_south", cSW, jS, hipSteps, List.of("face_south", "face_west"), hipY));
            edges.add(sampleLineEdge("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "junction_south", cSE, jS, hipSteps, List.of("face_south", "face_east"), hipY));
        }

        // Continuous 3D perimeter eaves following RoofCornerLift (Task 4).
        edges.add(sampleLineEdge("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne", cNW, cNE, Math.max(3, width), List.of("face_north"), hipY));
        edges.add(sampleLineEdge("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se", cSW, cSE, Math.max(3, width), List.of("face_south"), hipY));
        edges.add(sampleLineEdge("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw", cNW, cSW, Math.max(3, depth), List.of("face_west"), hipY));
        edges.add(sampleLineEdge("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se", cNE, cSE, Math.max(3, depth), List.of("face_east"), hipY));

        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, RoofTypeKind.HIP, baseY, peakY, squareDegenerate, vertices, edges, faces);
    }

    private static RoofTopology.RoofTopologyNetwork extractPyramid(
            String roofId, String hostId,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            RoofProfile profile, RoofCornerLift.BoundField lift
    ) {
        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;
        double halfW = Math.max(1e-6, (width - 1.0) / 2.0);
        double halfD = Math.max(1e-6, (depth - 1.0) / 2.0);

        java.util.function.DoubleBinaryOperator pyrY = (wx, wz) -> {
            double lx = wx - baseX;
            double lz = wz - baseZ;
            double tx = Math.min(lx, (width - 1.0) - lx) / halfW;
            double tz = Math.min(lz, (depth - 1.0) - lz) / halfD;
            double t = clamp01(Math.min(tx, tz));
            return baseY + profile.evaluate(t) * maxRise + lift.liftAt(lx, lz);
        };

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("face_north", "slope", "north", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_south", "slope", "south", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_west", "slope", "west", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_east", "slope", "east", width * depth - 3 * ((width * depth) / 4)));

        // Central continuous APEX is strictly independent of highest block / high corner_lift (Task 3 / Task 5).
        RoofTopology.Point3d apex = new RoofTopology.Point3d(baseX + halfW, peakY, baseZ + halfD);
        RoofTopology.Point3d cNW = new RoofTopology.Point3d(x0, pyrY.applyAsDouble(x0, z0), z0);
        RoofTopology.Point3d cNE = new RoofTopology.Point3d(x1, pyrY.applyAsDouble(x1, z0), z0);
        RoofTopology.Point3d cSW = new RoofTopology.Point3d(x0, pyrY.applyAsDouble(x0, z1), z1);
        RoofTopology.Point3d cSE = new RoofTopology.Point3d(x1, pyrY.applyAsDouble(x1, z1), z1);

        List<RoofTopology.RoofVertex> vertices = new ArrayList<>();
        vertices.add(new RoofTopology.RoofVertex("apex_center", RoofTopology.VertexKind.APEX,
                apex, new RoofTopology.Vec3d(0, 1, 0),
                List.of("face_north", "face_south", "face_west", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
        addCornerVertices(vertices, cNW, cNE, cSW, cSE);

        int hipSteps = Math.max(4, (int) Math.ceil(Math.max(halfW, halfD)) + 2);
        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        edges.add(sampleLineEdge("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "apex_center", cNW, apex, hipSteps, List.of("face_north", "face_west"), pyrY));
        edges.add(sampleLineEdge("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "apex_center", cNE, apex, hipSteps, List.of("face_north", "face_east"), pyrY));
        edges.add(sampleLineEdge("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "apex_center", cSW, apex, hipSteps, List.of("face_south", "face_west"), pyrY));
        edges.add(sampleLineEdge("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "apex_center", cSE, apex, hipSteps, List.of("face_south", "face_east"), pyrY));
        edges.add(sampleLineEdge("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne", cNW, cNE, Math.max(3, width), List.of("face_north"), pyrY));
        edges.add(sampleLineEdge("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se", cSW, cSE, Math.max(3, width), List.of("face_south"), pyrY));
        edges.add(sampleLineEdge("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw", cNW, cSW, Math.max(3, depth), List.of("face_west"), pyrY));
        edges.add(sampleLineEdge("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se", cNE, cSE, Math.max(3, depth), List.of("face_east"), pyrY));

        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, RoofTypeKind.PYRAMID, baseY, peakY, false, vertices, edges, faces);
    }

    /**
     * Bind all vertices and edge curve samples against final occupied roof patches using real
     * Minecraft VoxelShape top surfaces (Task 5).
     */
    public static RoofTopology.RoofTopologyNetwork bind(
            RoofTopology.RoofTopologyNetwork network,
            List<BlockPatch> finalRoofPatches,
            Set<BlockPos> occludedColumns
    ) {
        Map<Long, SupportColumn> supportByXz = buildSupportMap(finalRoofPatches);
        Set<BlockPos> occ = occludedColumns == null ? Set.of() : occludedColumns;

        List<RoofTopology.RoofVertex> boundVertices = new ArrayList<>(network.vertices().size());
        for (RoofTopology.RoofVertex v : network.vertices()) {
            boundVertices.add(v.withBinding(bindPoint(v.designPosition(), supportByXz, occ)));
        }
        List<RoofTopology.RoofEdge> boundEdges = new ArrayList<>(network.edges().size());
        for (RoofTopology.RoofEdge e : network.edges()) {
            List<RoofTopology.SurfaceBinding> sb = new ArrayList<>(e.continuousCurve().size());
            for (RoofTopology.Point3d pt : e.continuousCurve()) {
                sb.add(bindPoint(pt, supportByXz, occ));
            }
            boundEdges.add(e.withSampleBindings(sb));
        }
        return new RoofTopology.RoofTopologyNetwork(
                network.roofId(), network.hostId(), network.roofType(),
                network.baseY(), network.designedPeakY(), network.degenerateApex(),
                boundVertices, boundEdges, network.faces());
    }

    private record SupportColumn(BlockPos topPos, double actualTopY, String blockState, boolean bottomSlab) {}

    private static Map<Long, SupportColumn> buildSupportMap(List<BlockPatch> patches) {
        Map<Long, SupportColumn> map = new HashMap<>();
        if (patches == null) return map;
        for (BlockPatch p : patches) {
            if (p == null || !GeneratedSurfaceCapture.occupied(p)) continue;
            BlockState st = BlockPatchTargetResolver.resolve(p);
            if (st == null) continue;
            var shape = st.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            if (shape.isEmpty()) continue;
            double maxY = shape.getBoundingBox().maxY;
            double topY = p.dy() + maxY;
            boolean bottomSlab = (st.getBlock() instanceof net.minecraft.block.SlabBlock) && maxY <= 0.501;
            long key = MassBooleanComposition.pack2(p.dx(), p.dz());
            SupportColumn cur = map.get(key);
            if (cur == null || topY > cur.actualTopY()) {
                map.put(key, new SupportColumn(new BlockPos(p.dx(), p.dy(), p.dz()), topY, p.targetBlock(), bottomSlab));
            }
        }
        return map;
    }

    private static RoofTopology.SurfaceBinding bindPoint(
            RoofTopology.Point3d pt,
            Map<Long, SupportColumn> supportByXz,
            Set<BlockPos> occludedColumns
    ) {
        int fx = (int) Math.floor(pt.x());
        int cx = (int) Math.ceil(pt.x());
        int fz = (int) Math.floor(pt.z());
        int cz = (int) Math.ceil(pt.z());

        List<SupportColumn> found = new ArrayList<>();
        int totalCandidates = 0;
        int occludedCount = 0;
        for (int x = fx; x <= cx; x++) {
            for (int z = fz; z <= cz; z++) {
                totalCandidates++;
                if (occludedColumns.contains(new BlockPos(x, 0, z))) {
                    occludedCount++;
                    continue;
                }
                SupportColumn col = supportByXz.get(MassBooleanComposition.pack2(x, z));
                if (col != null) found.add(col);
            }
        }
        if (!found.isEmpty()) {
            // Choose the support column whose physical top best matches the design surface height.
            double expectedTop = pt.y() + 1.0;
            SupportColumn best = found.getFirst();
            double bestErr = Math.abs(best.actualTopY() - expectedTop);
            for (int i = 1; i < found.size(); i++) {
                SupportColumn c = found.get(i);
                double err = Math.abs(c.actualTopY() - expectedTop);
                if (err < bestErr - 1e-6) {
                    best = c;
                    bestErr = err;
                }
            }
            var status = best.bottomSlab()
                    ? RoofTopology.SurfaceBindingStatus.BOUND_HALF_BLOCK
                    : RoofTopology.SurfaceBindingStatus.BOUND_SOLID;
            return new RoofTopology.SurfaceBinding(
                    status, best.topPos(), best.actualTopY(), best.blockState(),
                    found.size() > 1 ? "multi_cell_center_support" : "exact_column_support");
        }
        if (occludedCount > 0 && occludedCount == totalCandidates) {
            return new RoofTopology.SurfaceBinding(
                    RoofTopology.SurfaceBindingStatus.OCCLUDED_BY_HOST, null, Double.NaN, null, "occluded_by_foreign_host_or_opening");
        }
        return new RoofTopology.SurfaceBinding(
                RoofTopology.SurfaceBindingStatus.CLIPPED_OUT, null, Double.NaN, null, "no_occupied_roof_support");
    }

    private static void addCornerVertices(
            List<RoofTopology.RoofVertex> vertices,
            RoofTopology.Point3d cNW, RoofTopology.Point3d cNE,
            RoofTopology.Point3d cSW, RoofTopology.Point3d cSE
    ) {
        vertices.add(new RoofTopology.RoofVertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER,
                cNW, new RoofTopology.Vec3d(-0.7071, 0, -0.7071), List.of("face_north", "face_west"), RoofTopology.SurfaceBinding.UNBOUND));
        vertices.add(new RoofTopology.RoofVertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER,
                cNE, new RoofTopology.Vec3d(0.7071, 0, -0.7071), List.of("face_north", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
        vertices.add(new RoofTopology.RoofVertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER,
                cSW, new RoofTopology.Vec3d(-0.7071, 0, 0.7071), List.of("face_south", "face_west"), RoofTopology.SurfaceBinding.UNBOUND));
        vertices.add(new RoofTopology.RoofVertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER,
                cSE, new RoofTopology.Vec3d(0.7071, 0, 0.7071), List.of("face_south", "face_east"), RoofTopology.SurfaceBinding.UNBOUND));
    }

    private static RoofTopology.RoofEdge sampleLineEdge(
            String id,
            RoofTopology.EdgeKind kind,
            String startVertexId,
            String endVertexId,
            RoofTopology.Point3d start,
            RoofTopology.Point3d end,
            int samples,
            List<String> adjacentFaceIds,
            java.util.function.DoubleBinaryOperator yEvaluator
    ) {
        int n = Math.max(2, samples);
        List<RoofTopology.Point3d> pts = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double s = i / (double) (n - 1);
            double x = start.x() + (end.x() - start.x()) * s;
            double z = start.z() + (end.z() - start.z()) * s;
            double y = yEvaluator.applyAsDouble(x, z);
            pts.add(new RoofTopology.Point3d(x, y, z));
        }
        List<RoofTopology.Vec3d> tangents = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            RoofTopology.Point3d a = pts.get(Math.max(0, i - 1));
            RoofTopology.Point3d b = pts.get(Math.min(n - 1, i + 1));
            tangents.add(RoofTopology.Vec3d.between(a, b));
        }
        return new RoofTopology.RoofEdge(id, kind, startVertexId, endVertexId, pts, tangents, adjacentFaceIds, List.of());
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
