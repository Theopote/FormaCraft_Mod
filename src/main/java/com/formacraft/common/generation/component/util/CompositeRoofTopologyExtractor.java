package com.formacraft.common.generation.component.util;

import java.util.*;
import java.util.function.DoubleBinaryOperator;

/**
 * Composite roof topology extractors for {@code XIESHAN}, {@code CROSS_GABLE}, {@code L-HIP},
 * and annular rectangular {@code COURTYARD} roofs (Phase 02.4.3-C.3, Tasks 3, 4, 5).
 *
 * <p>All height evaluations reuse {@link ResolvedRoofSurface}, {@link RoofPitchGeometry},
 * {@link RoofProfile}, and {@link CourtyardRectangularRoofGeometry} — zero second height
 * formulas and zero cultural style templates.
 * Classification: GEOMETRY.
 */
public final class CompositeRoofTopologyExtractor {
    private CompositeRoofTopologyExtractor() {}

    /**
     * Extract unbound continuous composite topology for supported C.3 roof shapes:
     * {@code XIESHAN}, {@code CROSS_GABLE}, {@code L-HIP}, and rectangular {@code COURTYARD}.
     */
    public static Optional<RoofTopology.RoofTopologyNetwork> extractUnbound(
            String roofId,
            String hostId,
            RoofTypeKind roofType,
            int baseX, int baseY, int baseZ,
            int width, int depth, int height,
            int overhang,
            boolean alongDepth,
            int secondaryHeight,
            RoofProfile profile,
            ComponentFootprintMask footprint,
            boolean doubleEave
    ) {
        if (doubleEave || roofType == null || width < 3 || depth < 3 || height < 2) {
            return Optional.empty();
        }
        RoofProfile prof = profile == null ? RoofProfile.LINEAR : profile;

        // Task 5b: Courtyard annular rectangular roof (GABLE or HIP on a ring footprint).
        if (footprint != null && (roofType == RoofTypeKind.GABLE || roofType == RoofTypeKind.HIP)) {
            var courtyard = CourtyardRectangularRoofGeometry.detect(footprint);
            if (courtyard.isPresent()) {
                return Optional.of(extractCourtyard(
                        roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, overhang, prof, courtyard.get()));
            }
        }

        // Task 5a: L-shaped HIP footprint.
        if (ResolvedRoofSurface.isLShapedHipFootprint(footprint)
                && (roofType == RoofTypeKind.HIP || roofType == RoofTypeKind.BELLCAST_HIP)) {
            return Optional.of(extractLHip(
                    roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, overhang, prof, footprint));
        }

        // Task 3: Rectangular XIESHAN roof.
        if (roofType == RoofTypeKind.XIESHAN && isRectangularMask(footprint)) {
            return Optional.of(extractXieshan(
                    roofId, hostId, baseX, baseY, baseZ, width, depth, height, overhang, alongDepth, prof));
        }

        // Task 4: Rectangular CROSS_GABLE roof.
        if (roofType == RoofTypeKind.CROSS_GABLE && isRectangularMask(footprint)) {
            return Optional.of(extractCrossGable(
                    roofId, hostId, baseX, baseY, baseZ, width, depth, height, overhang, alongDepth, secondaryHeight, prof));
        }

        return Optional.empty();
    }

    /** Task 3 — XIESHAN topology: MAIN_RIDGE + 4 HIP_RIDGE + 2 GABLE_EDGE + 2 TRANSITION_EDGE + 4 EAVE. */
    private static RoofTopology.RoofTopologyNetwork extractXieshan(
            String roofId, String hostId,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            int overhang, boolean alongDepth, RoofProfile prof
    ) {
        ResolvedRoofSurface surf = ResolvedRoofSurface.fromRoof(
                roofId, hostId, RoofTypeKind.XIESHAN, baseX, baseY, baseZ, width, depth, height,
                overhang, alongDepth, height, prof, RoofCornerLift.BoundField.ZERO, null);
        DoubleBinaryOperator evalY = surf::evaluateHeight;

        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;
        int along = alongDepth ? depth : width;
        int ridgeInset = Math.max(1, RoofPitchGeometry.xieshanEndRun(along));
        double midX = baseX + (width - 1.0) / 2.0;
        double midZ = baseZ + (depth - 1.0) / 2.0;

        RoofTopology.Point3d rStart, rEnd;
        RoofTopology.Point3d gStartL, gStartR, gEndL, gEndR;
        if (alongDepth) {
            double zs = Math.min(midZ, z0 + ridgeInset);
            double ze = Math.max(midZ, z1 - ridgeInset);
            rStart = new RoofTopology.Point3d(midX, peakY, zs);
            rEnd = new RoofTopology.Point3d(midX, peakY, ze);
            gStartL = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, zs), zs);
            gStartR = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, zs), zs);
            gEndL = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, ze), ze);
            gEndR = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, ze), ze);
        } else {
            double xs = Math.min(midX, x0 + ridgeInset);
            double xe = Math.max(midX, x1 - ridgeInset);
            rStart = new RoofTopology.Point3d(xs, peakY, midZ);
            rEnd = new RoofTopology.Point3d(xe, peakY, midZ);
            gStartL = new RoofTopology.Point3d(xs, evalY.applyAsDouble(xs, z0), z0);
            gStartR = new RoofTopology.Point3d(xs, evalY.applyAsDouble(xs, z1), z1);
            gEndL = new RoofTopology.Point3d(xe, evalY.applyAsDouble(xe, z0), z0);
            gEndR = new RoofTopology.Point3d(xe, evalY.applyAsDouble(xe, z1), z1);
        }

        RoofTopology.Point3d cNW = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, z0), z0);
        RoofTopology.Point3d cNE = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, z0), z0);
        RoofTopology.Point3d cSW = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, z1), z1);
        RoofTopology.Point3d cSE = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, z1), z1);

        List<RoofTopology.RoofVertex> vertices = new ArrayList<>();
        RoofTopology.Vec3d ridgeTan = RoofTopology.Vec3d.between(rStart, rEnd);
        RoofTopology.Vec3d negTan = new RoofTopology.Vec3d(-ridgeTan.x(), -ridgeTan.y(), -ridgeTan.z());
        List<String> mainSlopeFaces = alongDepth
                ? List.of("face_west", "face_east")
                : List.of("face_north", "face_south");
        List<String> startRidgeFaces = List.of(mainSlopeFaces.get(0), mainSlopeFaces.get(1), "gable_start");
        List<String> endRidgeFaces = List.of(mainSlopeFaces.get(0), mainSlopeFaces.get(1), "gable_end");
        vertices.add(vertex("ridge_start", RoofTopology.VertexKind.JUNCTION, rStart, negTan, startRidgeFaces));
        vertices.add(vertex("ridge_end", RoofTopology.VertexKind.JUNCTION, rEnd, ridgeTan, endRidgeFaces));
        vertices.add(vertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER, cNW, RoofTopology.Vec3d.ZERO, List.of("face_north", "face_west")));
        vertices.add(vertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER, cNE, RoofTopology.Vec3d.ZERO, List.of("face_north", "face_east")));
        vertices.add(vertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER, cSW, RoofTopology.Vec3d.ZERO, List.of("face_south", "face_west")));
        vertices.add(vertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER, cSE, RoofTopology.Vec3d.ZERO, List.of("face_south", "face_east")));
        vertices.add(vertex("gable_start_l", RoofTopology.VertexKind.GABLE_CORNER, gStartL, RoofTopology.Vec3d.ZERO, List.of("gable_start")));
        vertices.add(vertex("gable_start_r", RoofTopology.VertexKind.GABLE_CORNER, gStartR, RoofTopology.Vec3d.ZERO, List.of("gable_start")));
        vertices.add(vertex("gable_end_l", RoofTopology.VertexKind.GABLE_CORNER, gEndL, RoofTopology.Vec3d.ZERO, List.of("gable_end")));
        vertices.add(vertex("gable_end_r", RoofTopology.VertexKind.GABLE_CORNER, gEndR, RoofTopology.Vec3d.ZERO, List.of("gable_end")));

        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        int mainSteps = Math.max(2, along - 2 * ridgeInset + 1);
        if (dist3(rStart, rEnd) > 1e-4) {
            edges.add(sampleLine("main_ridge", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_start", "ridge_end", rStart, rEnd, mainSteps, mainSlopeFaces, evalY));
        }

        int hipSteps = Math.max(3, ridgeInset + 2);
        if (alongDepth) {
            edges.add(sampleLine("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "ridge_start", cNW, rStart, hipSteps, List.of("face_north", "face_west"), evalY));
            edges.add(sampleLine("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "ridge_start", cNE, rStart, hipSteps, List.of("face_north", "face_east"), evalY));
            edges.add(sampleLine("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "ridge_end", cSW, rEnd, hipSteps, List.of("face_south", "face_west"), evalY));
            edges.add(sampleLine("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "ridge_end", cSE, rEnd, hipSteps, List.of("face_south", "face_east"), evalY));
        } else {
            edges.add(sampleLine("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "ridge_start", cNW, rStart, hipSteps, List.of("face_north", "face_west"), evalY));
            edges.add(sampleLine("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "ridge_start", cSW, rStart, hipSteps, List.of("face_south", "face_west"), evalY));
            edges.add(sampleLine("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "ridge_end", cNE, rEnd, hipSteps, List.of("face_north", "face_east"), evalY));
            edges.add(sampleLine("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "ridge_end", cSE, rEnd, hipSteps, List.of("face_south", "face_east"), evalY));
        }

        // Upper gable triangle barge edges & upper-to-lower transition lines.
        int gSteps = Math.max(3, (alongDepth ? width : depth) / 2 + 1);
        edges.add(sampleLine("gable_edge_start_l", RoofTopology.EdgeKind.GABLE_EDGE, "gable_start_l", "ridge_start", gStartL, rStart, gSteps, List.of("gable_start"), evalY));
        edges.add(sampleLine("gable_edge_start_r", RoofTopology.EdgeKind.GABLE_EDGE, "gable_start_r", "ridge_start", gStartR, rStart, gSteps, List.of("gable_start"), evalY));
        edges.add(sampleLine("gable_edge_end_l", RoofTopology.EdgeKind.GABLE_EDGE, "gable_end_l", "ridge_end", gEndL, rEnd, gSteps, List.of("gable_end"), evalY));
        edges.add(sampleLine("gable_edge_end_r", RoofTopology.EdgeKind.GABLE_EDGE, "gable_end_r", "ridge_end", gEndR, rEnd, gSteps, List.of("gable_end"), evalY));
        edges.add(sampleLine("transition_start", RoofTopology.EdgeKind.TRANSITION_EDGE, "gable_start_l", "gable_start_r", gStartL, gStartR, Math.max(3, gSteps), List.of("gable_start"), evalY));
        edges.add(sampleLine("transition_end", RoofTopology.EdgeKind.TRANSITION_EDGE, "gable_end_l", "gable_end_r", gEndL, gEndR, Math.max(3, gSteps), List.of("gable_end"), evalY));

        // 4 outer eaves.
        edges.add(sampleLine("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne", cNW, cNE, Math.max(3, width), List.of("face_north"), evalY));
        edges.add(sampleLine("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se", cSW, cSE, Math.max(3, width), List.of("face_south"), evalY));
        edges.add(sampleLine("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw", cNW, cSW, Math.max(3, depth), List.of("face_west"), evalY));
        edges.add(sampleLine("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se", cNE, cSE, Math.max(3, depth), List.of("face_east"), evalY));

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("face_north", "slope", "north", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_south", "slope", "south", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_west", "slope", "west", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_east", "slope", "east", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("gable_start", "gable_triangle", alongDepth ? "north" : "west", ridgeInset),
                new RoofTopology.RoofFaceRef("gable_end", "gable_triangle", alongDepth ? "south" : "east", ridgeInset));
        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, RoofTypeKind.XIESHAN, baseY, peakY, false, vertices, edges, faces);
    }

    /** Task 4 — CROSS_GABLE topology: equal & unequal intersecting ridges + solved VALLEY curves. */
    private static RoofTopology.RoofTopologyNetwork extractCrossGable(
            String roofId, String hostId,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            int overhang, boolean alongDepth, int secondaryHeight, RoofProfile prof
    ) {
        int secH = (secondaryHeight >= 2 && secondaryHeight <= height) ? secondaryHeight : height;
        ResolvedRoofSurface surf = ResolvedRoofSurface.fromRoof(
                roofId, hostId, RoofTypeKind.CROSS_GABLE, baseX, baseY, baseZ, width, depth, height,
                overhang, alongDepth, secH, prof, RoofCornerLift.BoundField.ZERO, null);
        DoubleBinaryOperator evalY = surf::evaluateHeight;

        double maxRise = Math.max(0, height - 1);
        double secRise = Math.max(0, secH - 1);
        double peakY = baseY + maxRise;
        double secPeakY = baseY + secRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;
        double midX = baseX + (width - 1.0) / 2.0;
        double midZ = baseZ + (depth - 1.0) / 2.0;

        RoofTopology.Point3d cNW = new RoofTopology.Point3d(x0, baseY, z0);
        RoofTopology.Point3d cNE = new RoofTopology.Point3d(x1, baseY, z0);
        RoofTopology.Point3d cSW = new RoofTopology.Point3d(x0, baseY, z1);
        RoofTopology.Point3d cSE = new RoofTopology.Point3d(x1, baseY, z1);

        RoofTopology.Point3d rN = new RoofTopology.Point3d(midX, alongDepth ? peakY : secPeakY, z0);
        RoofTopology.Point3d rS = new RoofTopology.Point3d(midX, alongDepth ? peakY : secPeakY, z1);
        RoofTopology.Point3d rW = new RoofTopology.Point3d(x0, alongDepth ? secPeakY : peakY, midZ);
        RoofTopology.Point3d rE = new RoofTopology.Point3d(x1, alongDepth ? secPeakY : peakY, midZ);

        List<RoofTopology.RoofVertex> vertices = new ArrayList<>();
        vertices.add(vertex("ridge_north", RoofTopology.VertexKind.RIDGE_END, rN, new RoofTopology.Vec3d(0, 0, -1), List.of("face_west", "face_east")));
        vertices.add(vertex("ridge_south", RoofTopology.VertexKind.RIDGE_END, rS, new RoofTopology.Vec3d(0, 0, 1), List.of("face_west", "face_east")));
        vertices.add(vertex("ridge_west", RoofTopology.VertexKind.RIDGE_END, rW, new RoofTopology.Vec3d(-1, 0, 0), List.of("face_north", "face_south")));
        vertices.add(vertex("ridge_east", RoofTopology.VertexKind.RIDGE_END, rE, new RoofTopology.Vec3d(1, 0, 0), List.of("face_north", "face_south")));
        vertices.add(vertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER, cNW, RoofTopology.Vec3d.ZERO, List.of("face_north", "face_west")));
        vertices.add(vertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER, cNE, RoofTopology.Vec3d.ZERO, List.of("face_north", "face_east")));
        vertices.add(vertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER, cSW, RoofTopology.Vec3d.ZERO, List.of("face_south", "face_west")));
        vertices.add(vertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER, cSE, RoofTopology.Vec3d.ZERO, List.of("face_south", "face_east")));

        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        if (secH == height) {
            // Equal-height CROSS_GABLE: 4 ridge arms + 4 valley diagonals meet at central JUNCTION.
            RoofTopology.Point3d center = new RoofTopology.Point3d(midX, peakY, midZ);
            vertices.add(vertex("junction_center", RoofTopology.VertexKind.JUNCTION, center, RoofTopology.Vec3d.ZERO,
                    List.of("face_north", "face_south", "face_west", "face_east")));
            edges.add(sampleLine("main_ridge_north", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_north", "junction_center", rN, center, Math.max(2, depth / 2 + 1), List.of("face_west", "face_east"), evalY));
            edges.add(sampleLine("main_ridge_south", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_center", "ridge_south", center, rS, Math.max(2, depth / 2 + 1), List.of("face_west", "face_east"), evalY));
            edges.add(sampleLine("main_ridge_west", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_west", "junction_center", rW, center, Math.max(2, width / 2 + 1), List.of("face_north", "face_south"), evalY));
            edges.add(sampleLine("main_ridge_east", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_center", "ridge_east", center, rE, Math.max(2, width / 2 + 1), List.of("face_north", "face_south"), evalY));
            int vSteps = Math.max(3, Math.max(width, depth) / 2 + 1);
            edges.add(sampleLine("valley_nw", RoofTopology.EdgeKind.VALLEY, "eave_nw", "junction_center", cNW, center, vSteps, List.of("face_north", "face_west"), evalY));
            edges.add(sampleLine("valley_ne", RoofTopology.EdgeKind.VALLEY, "eave_ne", "junction_center", cNE, center, vSteps, List.of("face_north", "face_east"), evalY));
            edges.add(sampleLine("valley_sw", RoofTopology.EdgeKind.VALLEY, "eave_sw", "junction_center", cSW, center, vSteps, List.of("face_south", "face_west"), evalY));
            edges.add(sampleLine("valley_se", RoofTopology.EdgeKind.VALLEY, "eave_se", "junction_center", cSE, center, vSteps, List.of("face_south", "face_east"), evalY));
        } else {
            // Unequal-height CROSS_GABLE: unified RoofPitchGeometry.halfRun + exact nonlinear valley curve fX == fZ!
            double runPrimary = RoofPitchGeometry.halfRun(alongDepth ? width : depth);
            double runSecondary = RoofPitchGeometry.halfRun(alongDepth ? depth : width);
            double ratio = maxRise > 1e-6 ? secRise / maxRise : 1.0;
            // Invert profile.evaluate(t) == ratio via bisection to find exact truncation distance from eave.
            double tTrunc = invertProfile(prof, ratio);
            double distFromEave = Math.min(runPrimary, tTrunc * runPrimary);

            if (alongDepth) {
                edges.add(sampleLine("main_ridge_primary", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_north", "ridge_south", rN, rS, Math.max(3, depth), List.of("face_west", "face_east"), evalY));
                RoofTopology.Point3d jW = new RoofTopology.Point3d(x0 + distFromEave, secPeakY, midZ);
                RoofTopology.Point3d jE = new RoofTopology.Point3d(x1 - distFromEave, secPeakY, midZ);
                vertices.add(vertex("junction_west", RoofTopology.VertexKind.JUNCTION, jW, new RoofTopology.Vec3d(1, 0, 0), List.of("face_west", "face_north", "face_south")));
                vertices.add(vertex("junction_east", RoofTopology.VertexKind.JUNCTION, jE, new RoofTopology.Vec3d(-1, 0, 0), List.of("face_east", "face_north", "face_south")));
                int sSteps = Math.max(2, (int) Math.ceil(distFromEave) + 1);
                edges.add(sampleLine("main_ridge_sec_west", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_west", "junction_west", rW, jW, sSteps, List.of("face_north", "face_south"), evalY));
                edges.add(sampleLine("main_ridge_sec_east", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_east", "ridge_east", jE, rE, sSteps, List.of("face_north", "face_south"), evalY));
                int vSteps = Math.max(5, Math.max(sSteps, depth / 2 + 1));
                edges.add(sampleCrossGableValley("valley_nw", "eave_nw", "junction_west", cNW, jW, true, true, true, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_north", "face_west")));
                edges.add(sampleCrossGableValley("valley_sw", "eave_sw", "junction_west", cSW, jW, true, true, false, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_south", "face_west")));
                edges.add(sampleCrossGableValley("valley_ne", "eave_ne", "junction_east", cNE, jE, true, false, true, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_north", "face_east")));
                edges.add(sampleCrossGableValley("valley_se", "eave_se", "junction_east", cSE, jE, true, false, false, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_south", "face_east")));
            } else {
                edges.add(sampleLine("main_ridge_primary", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_west", "ridge_east", rW, rE, Math.max(3, width), List.of("face_north", "face_south"), evalY));
                RoofTopology.Point3d jN = new RoofTopology.Point3d(midX, secPeakY, z0 + distFromEave);
                RoofTopology.Point3d jS = new RoofTopology.Point3d(midX, secPeakY, z1 - distFromEave);
                vertices.add(vertex("junction_north", RoofTopology.VertexKind.JUNCTION, jN, new RoofTopology.Vec3d(0, 0, 1), List.of("face_north", "face_west", "face_east")));
                vertices.add(vertex("junction_south", RoofTopology.VertexKind.JUNCTION, jS, new RoofTopology.Vec3d(0, 0, -1), List.of("face_south", "face_west", "face_east")));
                int sSteps = Math.max(2, (int) Math.ceil(distFromEave) + 1);
                edges.add(sampleLine("main_ridge_sec_north", RoofTopology.EdgeKind.MAIN_RIDGE, "ridge_north", "junction_north", rN, jN, sSteps, List.of("face_west", "face_east"), evalY));
                edges.add(sampleLine("main_ridge_sec_south", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_south", "ridge_south", jS, rS, sSteps, List.of("face_west", "face_east"), evalY));
                int vSteps = Math.max(5, Math.max(sSteps, width / 2 + 1));
                edges.add(sampleCrossGableValley("valley_nw", "eave_nw", "junction_north", cNW, jN, false, true, true, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_north", "face_west")));
                edges.add(sampleCrossGableValley("valley_ne", "eave_ne", "junction_north", cNE, jN, false, false, true, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_north", "face_east")));
                edges.add(sampleCrossGableValley("valley_sw", "eave_sw", "junction_south", cSW, jS, false, true, false, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_south", "face_west")));
                edges.add(sampleCrossGableValley("valley_se", "eave_se", "junction_south", cSE, jS, false, false, false, runPrimary, runSecondary, maxRise, secRise, prof, baseY, vSteps, List.of("face_south", "face_east")));
            }
        }

        edges.add(sampleLine("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne", cNW, cNE, Math.max(3, width), List.of("face_north"), evalY));
        edges.add(sampleLine("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se", cSW, cSE, Math.max(3, width), List.of("face_south"), evalY));
        edges.add(sampleLine("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw", cNW, cSW, Math.max(3, depth), List.of("face_west"), evalY));
        edges.add(sampleLine("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se", cNE, cSE, Math.max(3, depth), List.of("face_east"), evalY));

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("face_north", "slope", "north", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_south", "slope", "south", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_west", "slope", "west", (width * depth) / 4),
                new RoofTopology.RoofFaceRef("face_east", "slope", "east", (width * depth) / 4));
        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, RoofTypeKind.CROSS_GABLE, baseY, peakY, false, vertices, edges, faces);
    }

    /** Task 5a — L-HIP topology: unified with RoofGenerator.lHipRun / lHipMaxRun across all 4 cutout orientations. */
    private static RoofTopology.RoofTopologyNetwork extractLHip(
            String roofId, String hostId, RoofTypeKind roofType,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            int overhang, RoofProfile prof, ComponentFootprintMask footprint
    ) {
        var plan = footprint.footprint();
        int cut = ResolvedRoofSurface.lHipCut(plan);
        String corner = plan.lCorner() == null ? "NE" : plan.lCorner();
        boolean cutOnEast = corner.endsWith("E");
        boolean cutOnSouth = corner.startsWith("S");
        int wingW = Math.max(2, width - cut);
        int wingD = Math.max(2, depth - cut);
        int maxRun = ResolvedRoofSurface.lHipMaxRun(width, depth, footprint);
        ResolvedRoofSurface surf = ResolvedRoofSurface.fromRoof(
                roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height,
                overhang, true, height, prof, RoofCornerLift.BoundField.ZERO, footprint);
        DoubleBinaryOperator evalY = surf::evaluateHeight;
        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;

        // Helper mapping canonical (cut at [0..cut-1, 0..cut-1]) -> world (x, z).
        java.util.function.BiFunction<Double, Double, RoofTopology.Point3d> pt = (fcx, fcz) -> {
            double wx = baseX + (cutOnEast ? (width - 1.0 - fcx) : fcx);
            double wz = baseZ + (cutOnSouth ? (depth - 1.0 - fcz) : fcz);
            return new RoofTopology.Point3d(wx, evalY.applyAsDouble(wx, wz), wz);
        };

        // 5 outer convex corners + 1 inner concave corner in canonical coords (cut at [0..cut-1, 0..cut-1]).
        RoofTopology.Point3d cOuterOpp = pt.apply(width - 1.0, depth - 1.0); // opposite cut
        RoofTopology.Point3d cArm1Outer = pt.apply(width - 1.0, 0.0);
        RoofTopology.Point3d cArm1Inner = pt.apply((double) cut, 0.0);
        RoofTopology.Point3d cConcave = pt.apply((double) cut, (double) cut);
        RoofTopology.Point3d cArm2Inner = pt.apply(0.0, (double) cut);
        RoofTopology.Point3d cArm2Outer = pt.apply(0.0, depth - 1.0);

        // Ridge junctions aligned with lHipRun == maxRun along both wings.
        double rArm1X = Math.min(width - 1.0 - maxRun, Math.max(cut, (cut + width - 1.0) / 2.0));
        double rArm2Z = Math.min(depth - 1.0 - maxRun, Math.max(cut, (cut + depth - 1.0) / 2.0));
        RoofTopology.Point3d jCorner = pt.apply(rArm1X, rArm2Z);
        double arm1EndZ = Math.min(rArm2Z, (double) maxRun);
        double arm2EndX = Math.min(rArm1X, (double) maxRun);
        RoofTopology.Point3d jArm1 = pt.apply(rArm1X, arm1EndZ);
        RoofTopology.Point3d jArm2 = pt.apply(arm2EndX, rArm2Z);

        List<RoofTopology.RoofVertex> vertices = List.of(
                vertex("junction_l_corner", RoofTopology.VertexKind.JUNCTION, jCorner, RoofTopology.Vec3d.ZERO, List.of("wing_a", "wing_b")),
                vertex("junction_arm1", RoofTopology.VertexKind.JUNCTION, jArm1, RoofTopology.Vec3d.between(jCorner, jArm1), List.of("wing_a")),
                vertex("junction_arm2", RoofTopology.VertexKind.JUNCTION, jArm2, RoofTopology.Vec3d.between(jCorner, jArm2), List.of("wing_b")),
                vertex("eave_outer_opp", RoofTopology.VertexKind.EAVE_CORNER, cOuterOpp, RoofTopology.Vec3d.ZERO, List.of("wing_a", "wing_b")),
                vertex("eave_arm1_outer", RoofTopology.VertexKind.EAVE_CORNER, cArm1Outer, RoofTopology.Vec3d.ZERO, List.of("wing_a")),
                vertex("eave_arm1_inner", RoofTopology.VertexKind.EAVE_CORNER, cArm1Inner, RoofTopology.Vec3d.ZERO, List.of("wing_a")),
                vertex("concave_corner", RoofTopology.VertexKind.CONCAVE_CORNER, cConcave, RoofTopology.Vec3d.ZERO, List.of("wing_a", "wing_b")),
                vertex("eave_arm2_inner", RoofTopology.VertexKind.EAVE_CORNER, cArm2Inner, RoofTopology.Vec3d.ZERO, List.of("wing_b")),
                vertex("eave_arm2_outer", RoofTopology.VertexKind.EAVE_CORNER, cArm2Outer, RoofTopology.Vec3d.ZERO, List.of("wing_b")));

        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        if (dist3(jCorner, jArm1) > 1e-4) {
            edges.add(sampleLine("main_ridge_arm1", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_l_corner", "junction_arm1", jCorner, jArm1, Math.max(2, depth / 2), List.of("wing_a"), evalY));
        }
        if (dist3(jCorner, jArm2) > 1e-4) {
            edges.add(sampleLine("main_ridge_arm2", RoofTopology.EdgeKind.MAIN_RIDGE, "junction_l_corner", "junction_arm2", jCorner, jArm2, Math.max(2, width / 2), List.of("wing_b"), evalY));
        }
        int hSteps = Math.max(3, maxRun + 2);
        edges.add(sampleLine("hip_outer_opp", RoofTopology.EdgeKind.HIP_RIDGE, "eave_outer_opp", "junction_l_corner", cOuterOpp, jCorner, hSteps, List.of("wing_a", "wing_b"), evalY));
        edges.add(sampleLine("hip_arm1_outer", RoofTopology.EdgeKind.HIP_RIDGE, "eave_arm1_outer", "junction_arm1", cArm1Outer, jArm1, hSteps, List.of("wing_a"), evalY));
        edges.add(sampleLine("hip_arm1_inner", RoofTopology.EdgeKind.HIP_RIDGE, "eave_arm1_inner", "junction_arm1", cArm1Inner, jArm1, hSteps, List.of("wing_a"), evalY));
        edges.add(sampleLine("hip_arm2_inner", RoofTopology.EdgeKind.HIP_RIDGE, "eave_arm2_inner", "junction_arm2", cArm2Inner, jArm2, hSteps, List.of("wing_b"), evalY));
        edges.add(sampleLine("hip_arm2_outer", RoofTopology.EdgeKind.HIP_RIDGE, "eave_arm2_outer", "junction_arm2", cArm2Outer, jArm2, hSteps, List.of("wing_b"), evalY));
        // Concave valley from inner L-cutout corner to L-ridge junction.
        edges.add(sampleLine("valley_concave", RoofTopology.EdgeKind.VALLEY, "concave_corner", "junction_l_corner", cConcave, jCorner, hSteps, List.of("wing_a", "wing_b"), evalY));
        // 6 eave edges (4 outer + 2 inner cut eaves).
        edges.add(sampleLine("eave_outer_1", RoofTopology.EdgeKind.EAVE, "eave_outer_opp", "eave_arm1_outer", cOuterOpp, cArm1Outer, Math.max(3, depth), List.of("wing_a"), evalY));
        edges.add(sampleLine("eave_arm1_end", RoofTopology.EdgeKind.EAVE, "eave_arm1_outer", "eave_arm1_inner", cArm1Outer, cArm1Inner, Math.max(3, wingW), List.of("wing_a"), evalY));
        edges.add(sampleLine("eave_inner_1", RoofTopology.EdgeKind.EAVE, "eave_arm1_inner", "concave_corner", cArm1Inner, cConcave, Math.max(3, cut + 1), List.of("wing_a"), evalY));
        edges.add(sampleLine("eave_inner_2", RoofTopology.EdgeKind.EAVE, "concave_corner", "eave_arm2_inner", cConcave, cArm2Inner, Math.max(3, cut + 1), List.of("wing_b"), evalY));
        edges.add(sampleLine("eave_arm2_end", RoofTopology.EdgeKind.EAVE, "eave_arm2_inner", "eave_arm2_outer", cArm2Inner, cArm2Outer, Math.max(3, wingD), List.of("wing_b"), evalY));
        edges.add(sampleLine("eave_outer_2", RoofTopology.EdgeKind.EAVE, "eave_arm2_outer", "eave_outer_opp", cArm2Outer, cOuterOpp, Math.max(3, width), List.of("wing_b"), evalY));

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("wing_a", "slope", "wing_a", wingW * depth),
                new RoofTopology.RoofFaceRef("wing_b", "slope", "wing_b", width * wingD));
        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, roofType, baseY, peakY, false, vertices, edges, faces);
    }

    /** Task 5b — Annular rectangular COURTYARD topology unified with continuous CourtyardRectangularRoofGeometry. */
    private static RoofTopology.RoofTopologyNetwork extractCourtyard(
            String roofId, String hostId, RoofTypeKind roofType,
            int baseX, int baseY, int baseZ, int width, int depth, int height,
            int overhang, RoofProfile prof, CourtyardRectangularRoofGeometry.Spec spec
    ) {
        double maxRise = Math.max(0, height - 1);
        double peakY = baseY + maxRise;
        double x0 = baseX, x1 = baseX + width - 1.0;
        double z0 = baseZ, z1 = baseZ + depth - 1.0;

        // Inner solid eave ring around courtyard opening (first solid row adjacent to hole).
        double ix0 = Math.max(x0, baseX + overhang + spec.holeMinX() - 1.0);
        double ix1 = Math.min(x1, baseX + overhang + spec.holeMaxX() + 1.0);
        double iz0 = Math.max(z0, baseZ + overhang + spec.holeMinZ() - 1.0);
        double iz1 = Math.min(z1, baseZ + overhang + spec.holeMaxZ() + 1.0);

        // Annular ridge loop sits at each wing's true midline (supports off-center & unequal wings).
        double outerFootprintX0 = baseX + overhang;
        double outerFootprintX1 = baseX + overhang + spec.width() - 1.0;
        double outerFootprintZ0 = baseZ + overhang;
        double outerFootprintZ1 = baseZ + overhang + spec.depth() - 1.0;
        double rxW = 0.5 * (outerFootprintX0 + ix0);
        double rxE = 0.5 * (ix1 + outerFootprintX1);
        double rzN = 0.5 * (outerFootprintZ0 + iz0);
        double rzS = 0.5 * (iz1 + outerFootprintZ1);

        DoubleBinaryOperator evalY = (wx, wz) -> {
            double fx = wx - baseX - overhang;
            double fz = wz - baseZ - overhang;
            int rfx = (int) Math.round(fx);
            int rfz = (int) Math.round(fz);
            if (fx < 0.0 || fz < 0.0 || fx > spec.width() - 1.0 || fz > spec.depth() - 1.0
                    || spec.containsHole(rfx, rfz)) {
                return baseY;
            }
            double run = ResolvedRoofSurface.courtyardAnnularRunContinuous(spec, fx, fz);
            int cap = Math.max(1, CourtyardRectangularRoofGeometry.localRunCap(spec, rfx, rfz));
            double t = Math.max(0.0, Math.min(1.0, run / (double) cap));
            return baseY + prof.evaluate(t) * maxRise;
        };

        RoofTopology.Point3d oNW = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, z0), z0);
        RoofTopology.Point3d oNE = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, z0), z0);
        RoofTopology.Point3d oSW = new RoofTopology.Point3d(x0, evalY.applyAsDouble(x0, z1), z1);
        RoofTopology.Point3d oSE = new RoofTopology.Point3d(x1, evalY.applyAsDouble(x1, z1), z1);

        RoofTopology.Point3d iNW = new RoofTopology.Point3d(ix0, evalY.applyAsDouble(ix0, iz0), iz0);
        RoofTopology.Point3d iNE = new RoofTopology.Point3d(ix1, evalY.applyAsDouble(ix1, iz0), iz0);
        RoofTopology.Point3d iSW = new RoofTopology.Point3d(ix0, evalY.applyAsDouble(ix0, iz1), iz1);
        RoofTopology.Point3d iSE = new RoofTopology.Point3d(ix1, evalY.applyAsDouble(ix1, iz1), iz1);

        RoofTopology.Point3d rNW = new RoofTopology.Point3d(rxW, evalY.applyAsDouble(rxW, rzN), rzN);
        RoofTopology.Point3d rNE = new RoofTopology.Point3d(rxE, evalY.applyAsDouble(rxE, rzN), rzN);
        RoofTopology.Point3d rSW = new RoofTopology.Point3d(rxW, evalY.applyAsDouble(rxW, rzS), rzS);
        RoofTopology.Point3d rSE = new RoofTopology.Point3d(rxE, evalY.applyAsDouble(rxE, rzS), rzS);

        List<RoofTopology.RoofVertex> vertices = List.of(
                vertex("ring_nw", RoofTopology.VertexKind.JUNCTION, rNW, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_west")),
                vertex("ring_ne", RoofTopology.VertexKind.JUNCTION, rNE, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_east")),
                vertex("ring_sw", RoofTopology.VertexKind.JUNCTION, rSW, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_west")),
                vertex("ring_se", RoofTopology.VertexKind.JUNCTION, rSE, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_east")),
                vertex("eave_nw", RoofTopology.VertexKind.EAVE_CORNER, oNW, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_west")),
                vertex("eave_ne", RoofTopology.VertexKind.EAVE_CORNER, oNE, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_east")),
                vertex("eave_sw", RoofTopology.VertexKind.EAVE_CORNER, oSW, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_west")),
                vertex("eave_se", RoofTopology.VertexKind.EAVE_CORNER, oSE, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_east")),
                vertex("inner_nw", RoofTopology.VertexKind.CONCAVE_CORNER, iNW, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_west")),
                vertex("inner_ne", RoofTopology.VertexKind.CONCAVE_CORNER, iNE, RoofTopology.Vec3d.ZERO, List.of("wing_north", "wing_east")),
                vertex("inner_sw", RoofTopology.VertexKind.CONCAVE_CORNER, iSW, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_west")),
                vertex("inner_se", RoofTopology.VertexKind.CONCAVE_CORNER, iSE, RoofTopology.Vec3d.ZERO, List.of("wing_south", "wing_east")));

        List<RoofTopology.RoofEdge> edges = new ArrayList<>();
        // Continuous annular ridge ring (4 MAIN_RIDGE segments).
        edges.add(sampleLine("ring_ridge_north", RoofTopology.EdgeKind.MAIN_RIDGE, "ring_nw", "ring_ne", rNW, rNE, Math.max(3, (int) Math.ceil(rxE - rxW) + 1), List.of("wing_north"), evalY));
        edges.add(sampleLine("ring_ridge_south", RoofTopology.EdgeKind.MAIN_RIDGE, "ring_sw", "ring_se", rSW, rSE, Math.max(3, (int) Math.ceil(rxE - rxW) + 1), List.of("wing_south"), evalY));
        edges.add(sampleLine("ring_ridge_west", RoofTopology.EdgeKind.MAIN_RIDGE, "ring_nw", "ring_sw", rNW, rSW, Math.max(3, (int) Math.ceil(rzS - rzN) + 1), List.of("wing_west"), evalY));
        edges.add(sampleLine("ring_ridge_east", RoofTopology.EdgeKind.MAIN_RIDGE, "ring_ne", "ring_se", rNE, rSE, Math.max(3, (int) Math.ceil(rzS - rzN) + 1), List.of("wing_east"), evalY));
        // 4 outer convex HIP_RIDGE edges.
        int hSteps = Math.max(3, spec.maxRun() + 2);
        edges.add(sampleLine("hip_nw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_nw", "ring_nw", oNW, rNW, hSteps, List.of("wing_north", "wing_west"), evalY));
        edges.add(sampleLine("hip_ne", RoofTopology.EdgeKind.HIP_RIDGE, "eave_ne", "ring_ne", oNE, rNE, hSteps, List.of("wing_north", "wing_east"), evalY));
        edges.add(sampleLine("hip_sw", RoofTopology.EdgeKind.HIP_RIDGE, "eave_sw", "ring_sw", oSW, rSW, hSteps, List.of("wing_south", "wing_west"), evalY));
        edges.add(sampleLine("hip_se", RoofTopology.EdgeKind.HIP_RIDGE, "eave_se", "ring_se", oSE, rSE, hSteps, List.of("wing_south", "wing_east"), evalY));
        // 4 inner concave VALLEY edges meeting courtyard corners.
        edges.add(sampleLine("valley_inner_nw", RoofTopology.EdgeKind.VALLEY, "inner_nw", "ring_nw", iNW, rNW, hSteps, List.of("wing_north", "wing_west"), evalY));
        edges.add(sampleLine("valley_inner_ne", RoofTopology.EdgeKind.VALLEY, "inner_ne", "ring_ne", iNE, rNE, hSteps, List.of("wing_north", "wing_east"), evalY));
        edges.add(sampleLine("valley_inner_sw", RoofTopology.EdgeKind.VALLEY, "inner_sw", "ring_sw", iSW, rSW, hSteps, List.of("wing_south", "wing_west"), evalY));
        edges.add(sampleLine("valley_inner_se", RoofTopology.EdgeKind.VALLEY, "inner_se", "ring_se", iSE, rSE, hSteps, List.of("wing_south", "wing_east"), evalY));
        // 4 outer EAVE + 4 inner INNER_EAVE around the legitimate courtyard opening.
        edges.add(sampleLine("eave_north", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_ne", oNW, oNE, Math.max(3, width), List.of("wing_north"), evalY));
        edges.add(sampleLine("eave_south", RoofTopology.EdgeKind.EAVE, "eave_sw", "eave_se", oSW, oSE, Math.max(3, width), List.of("wing_south"), evalY));
        edges.add(sampleLine("eave_west", RoofTopology.EdgeKind.EAVE, "eave_nw", "eave_sw", oNW, oSW, Math.max(3, depth), List.of("wing_west"), evalY));
        edges.add(sampleLine("eave_east", RoofTopology.EdgeKind.EAVE, "eave_ne", "eave_se", oNE, oSE, Math.max(3, depth), List.of("wing_east"), evalY));
        edges.add(sampleLine("inner_eave_north", RoofTopology.EdgeKind.INNER_EAVE, "inner_nw", "inner_ne", iNW, iNE, Math.max(3, (int) Math.ceil(ix1 - ix0) + 1), List.of("wing_north"), evalY));
        edges.add(sampleLine("inner_eave_south", RoofTopology.EdgeKind.INNER_EAVE, "inner_sw", "inner_se", iSW, iSE, Math.max(3, (int) Math.ceil(ix1 - ix0) + 1), List.of("wing_south"), evalY));
        edges.add(sampleLine("inner_eave_west", RoofTopology.EdgeKind.INNER_EAVE, "inner_nw", "inner_sw", iNW, iSW, Math.max(3, (int) Math.ceil(iz1 - iz0) + 1), List.of("wing_west"), evalY));
        edges.add(sampleLine("inner_eave_east", RoofTopology.EdgeKind.INNER_EAVE, "inner_ne", "inner_se", iNE, iSE, Math.max(3, (int) Math.ceil(iz1 - iz0) + 1), List.of("wing_east"), evalY));

        List<RoofTopology.RoofFaceRef> faces = List.of(
                new RoofTopology.RoofFaceRef("wing_north", "slope", "north", width * Math.max(1, spec.holeMinZ())),
                new RoofTopology.RoofFaceRef("wing_south", "slope", "south", width * Math.max(1, depth - spec.holeMaxZ())),
                new RoofTopology.RoofFaceRef("wing_west", "slope", "west", depth * Math.max(1, spec.holeMinX())),
                new RoofTopology.RoofFaceRef("wing_east", "slope", "east", depth * Math.max(1, width - spec.holeMaxX())),
                new RoofTopology.RoofFaceRef("courtyard_opening", "opening", "interior",
                        Math.max(1, (spec.holeMaxX() - spec.holeMinX() + 1) * (spec.holeMaxZ() - spec.holeMinZ() + 1))));
        return new RoofTopology.RoofTopologyNetwork(
                roofId, hostId, roofType, baseY, peakY, false, vertices, edges, faces);
    }

    private static boolean isRectangularMask(ComponentFootprintMask fp) {
        if (fp == null || fp.footprint() == null) return true;
        var plan = fp.footprint();
        if (plan.shape() != ResolvedFootprint.FootprintShape.RECTANGLE) return false;
        if (plan.pattern() != null && plan.pattern() != ResolvedFootprint.PlanPattern.NONE) return false;
        if (plan.explicitLocalHoles() != null && !plan.explicitLocalHoles().isEmpty()) return false;
        return plan.holeMaxX() < plan.holeMinX() || plan.holeMaxZ() < plan.holeMinZ();
    }

    private static double invertProfile(RoofProfile prof, double targetY) {
        double target = Math.max(0.0, Math.min(1.0, targetY));
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 24; i++) {
            double mid = 0.5 * (lo + hi);
            if (prof.evaluate(mid) < target) lo = mid;
            else hi = mid;
        }
        return 0.5 * (lo + hi);
    }

    private static RoofTopology.RoofVertex vertex(
            String id, RoofTopology.VertexKind kind, RoofTopology.Point3d pos,
            RoofTopology.Vec3d tan, List<String> faces
    ) {
        return new RoofTopology.RoofVertex(id, kind, pos, tan, faces, RoofTopology.SurfaceBinding.UNBOUND);
    }

    /**
     * Exact curved valley solver for unequal-height CROSS_GABLE with linear, power, or piecewise profiles:
     * solves {@code prof(dPrim / runPrimary) * maxRise == prof(dSec / runSecondary) * secRise} at each sample.
     */
    private static RoofTopology.RoofEdge sampleCrossGableValley(
            String id, String startId, String endId,
            RoofTopology.Point3d eaveCorner, RoofTopology.Point3d junction,
            boolean primaryAlongDepth, boolean startLowX, boolean startLowZ,
            double runPrimary, double runSecondary,
            double maxRise, double secRise, RoofProfile prof, double baseY,
            int steps, List<String> faces
    ) {
        int n = Math.max(3, steps);
        List<RoofTopology.Point3d> curve = new ArrayList<>(n);
        List<RoofTopology.SurfaceBinding> binds = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double u = i / (double) (n - 1);
            if (i == 0) {
                curve.add(eaveCorner);
            } else if (i == n - 1) {
                curve.add(junction);
            } else {
                double dSec = u * Math.abs(primaryAlongDepth
                        ? (junction.z() - eaveCorner.z())
                        : (junction.x() - eaveCorner.x()));
                double tSec = Math.max(0.0, Math.min(1.0, dSec / Math.max(1e-6, runSecondary)));
                double rSec = prof.evaluate(tSec) * secRise;
                double tPrim = maxRise > 1e-6 ? invertProfile(prof, rSec / maxRise) : 0.0;
                double dPrim = Math.min(runPrimary, tPrim * runPrimary);
                double x, z;
                if (primaryAlongDepth) {
                    x = startLowX ? eaveCorner.x() + dPrim : eaveCorner.x() - dPrim;
                    z = startLowZ ? eaveCorner.z() + dSec : eaveCorner.z() - dSec;
                } else {
                    x = startLowX ? eaveCorner.x() + dSec : eaveCorner.x() - dSec;
                    z = startLowZ ? eaveCorner.z() + dPrim : eaveCorner.z() - dPrim;
                }
                curve.add(new RoofTopology.Point3d(x, baseY + rSec, z));
            }
            binds.add(RoofTopology.SurfaceBinding.UNBOUND);
        }
        List<RoofTopology.Vec3d> tans = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tans.add(RoofTopology.Vec3d.between(curve.get(Math.max(0, i - 1)), curve.get(Math.min(n - 1, i + 1))));
        }
        return new RoofTopology.RoofEdge(id, RoofTopology.EdgeKind.VALLEY, startId, endId, curve, tans, faces, binds);
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static RoofTopology.RoofEdge sampleLine(
            String id, RoofTopology.EdgeKind kind, String startId, String endId,
            RoofTopology.Point3d a, RoofTopology.Point3d b, int steps,
            List<String> faces, DoubleBinaryOperator evalY
    ) {
        int n = Math.max(2, steps);
        List<RoofTopology.Point3d> curve = new ArrayList<>(n);
        List<RoofTopology.SurfaceBinding> binds = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            if (i == 0) {
                curve.add(a);
            } else if (i == n - 1) {
                curve.add(b);
            } else {
                double u = i / (double) (n - 1);
                double x = a.x() + (b.x() - a.x()) * u;
                double z = a.z() + (b.z() - a.z()) * u;
                double y = evalY.applyAsDouble(x, z);
                curve.add(new RoofTopology.Point3d(x, y, z));
            }
            binds.add(RoofTopology.SurfaceBinding.UNBOUND);
        }
        List<RoofTopology.Vec3d> tans = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tans.add(RoofTopology.Vec3d.between(curve.get(Math.max(0, i - 1)), curve.get(Math.min(n - 1, i + 1))));
        }
        return new RoofTopology.RoofEdge(id, kind, startId, endId, curve, tans, faces, binds);
    }
}
