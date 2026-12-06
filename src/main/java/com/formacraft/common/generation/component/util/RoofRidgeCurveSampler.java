package com.formacraft.common.generation.component.util;

import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Generic 3D arc-length curve sampler for roof ridge/hip/eave components (Phase 02.4.3-C.2, Task 2).
 *
 * <p>Operates directly on {@link RoofTopology.RoofEdge} continuous 3D curves and local tangents:
 * supports continuous sweep (dense resampling + gap-free horizontal/vertical stepping + deduplication)
 * and discrete arc-length array spacing. Never relies on naive {@code discreteSamples()} rounding.
 * Classification: GEOMETRY.
 */
public final class RoofRidgeCurveSampler {
    private RoofRidgeCurveSampler() {}

    /** One executable sample point along a continuous 3D topology edge. */
    public record CurveSample(
            RoofTopology.Point3d continuousPoint,
            RoofTopology.Vec3d tangent,
            double arcLength,
            List<BlockPos> footprintColumns,
            boolean isEndpoint
    ) {}

    /**
     * Sample a continuous topology edge according to placement mode and arc-length spacing.
     * For even-span half-integer ridges (e.g. x=7.5), {@code footprintColumns} includes both
     * symmetric columns so even-span ridges are mirror-symmetric.
     */
    public static List<CurveSample> sample(
            RoofTopology.RoofEdge edge,
            RoofRidgeComponentContract.PlacementMode mode,
            double spacing
    ) {
        List<RoofTopology.Point3d> curve = edge.continuousCurve();
        if (curve.isEmpty()) return List.of();
        if (curve.size() == 1) {
            var p = curve.getFirst();
            var t = edge.tangents().isEmpty() ? RoofTopology.Vec3d.ZERO : edge.tangents().getFirst();
            return List.of(new CurveSample(p, t, 0.0, symmetricColumns(p), true));
        }

        // Compute cumulative 3D arc length along the continuous polyline.
        double[] cumLen = new double[curve.size()];
        cumLen[0] = 0.0;
        for (int i = 1; i < curve.size(); i++) {
            cumLen[i] = cumLen[i - 1] + dist3(curve.get(i - 1), curve.get(i));
        }
        double totalLen = cumLen[curve.size() - 1];
        if (totalLen < 1e-6) {
            var p = curve.getFirst();
            return List.of(new CurveSample(p, RoofTopology.Vec3d.ZERO, 0.0, symmetricColumns(p), true));
        }

        double step = (mode == RoofRidgeComponentContract.PlacementMode.ARRAY)
                ? Math.max(1.0, spacing)
                : 0.45; // dense continuous sweep (< 0.5 block) guarantees gap-free 3D voxel chain

        List<Double> targetArcs = new ArrayList<>();
        if (mode == RoofRidgeComponentContract.PlacementMode.ARRAY) {
            // Task 5: exact arc-length spacing; append endpoint only if >= 0.5*spacing from last sample.
            double lastArc = -spacing;
            for (double s = 0.0; s <= totalLen + 1e-6; s += step) {
                double clamped = Math.min(s, totalLen);
                targetArcs.add(clamped);
                lastArc = clamped;
            }
            if (totalLen - lastArc >= 0.5 * step) {
                targetArcs.add(totalLen);
            }
        } else {
            for (double s = 0.0; s < totalLen - 1e-6; s += step) {
                targetArcs.add(s);
            }
            targetArcs.add(totalLen);
        }

        // O(N) monotone cursor over cumulative arc lengths (C.2.1 Task 5 — no repeated scan from 0).
        int cursor = 1;
        List<CurveSample> out = new ArrayList<>();
        Set<Long> seenColumns = new HashSet<>();
        for (int idx = 0; idx < targetArcs.size(); idx++) {
            double s = targetArcs.get(idx);
            boolean endpoint = (idx == 0 || idx == targetArcs.size() - 1);
            while (cursor < cumLen.length - 1 && cumLen[cursor] < s) cursor++;
            var eval = evaluateAtSegment(curve, cumLen, cursor, s);
            List<BlockPos> cols = symmetricColumns(eval.point());
            if (mode == RoofRidgeComponentContract.PlacementMode.CONTINUOUS) {
                List<BlockPos> fresh = new ArrayList<>();
                for (BlockPos c : cols) {
                    if (seenColumns.add(MassBooleanComposition.pack2(c.getX(), c.getZ()))) {
                        fresh.add(c);
                    }
                }
                if (fresh.isEmpty()) continue;
                out.add(new CurveSample(eval.point(), eval.tangent(), s, List.copyOf(fresh), endpoint));
            } else {
                out.add(new CurveSample(eval.point(), eval.tangent(), s, cols, endpoint));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Symmetric integer (x, 0, z) columns covering a continuous point:
     * if x is near a half-integer (k + 0.5), returns both k and k+1 for exact mirror symmetry.
     */
    public static List<BlockPos> symmetricColumns(RoofTopology.Point3d p) {
        int fx = (int) Math.floor(p.x());
        int cx = (int) Math.ceil(p.x());
        int fz = (int) Math.floor(p.z());
        int cz = (int) Math.ceil(p.z());
        boolean halfX = Math.abs((p.x() - fx) - 0.5) < 0.05 && cx == fx + 1;
        boolean halfZ = Math.abs((p.z() - fz) - 0.5) < 0.05 && cz == fz + 1;
        List<BlockPos> cols = new ArrayList<>(4);
        int xMin = halfX ? fx : (int) Math.round(p.x());
        int xMax = halfX ? cx : xMin;
        int zMin = halfZ ? fz : (int) Math.round(p.z());
        int zMax = halfZ ? cz : zMin;
        for (int x = xMin; x <= xMax; x++) {
            for (int z = zMin; z <= zMax; z++) {
                cols.add(new BlockPos(x, 0, z));
            }
        }
        return List.copyOf(cols);
    }

    private record Eval(RoofTopology.Point3d point, RoofTopology.Vec3d tangent) {}

    private static Eval evaluateAtSegment(List<RoofTopology.Point3d> curve, double[] cumLen, int hi, double s) {
        int lo = hi - 1;
        double segLen = cumLen[hi] - cumLen[lo];
        double u = segLen < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, (s - cumLen[lo]) / segLen));
        RoofTopology.Point3d a = curve.get(lo);
        RoofTopology.Point3d b = curve.get(hi);
        RoofTopology.Point3d pt = new RoofTopology.Point3d(
                a.x() + (b.x() - a.x()) * u,
                a.y() + (b.y() - a.y()) * u,
                a.z() + (b.z() - a.z()) * u);
        return new Eval(pt, RoofTopology.Vec3d.between(a, b));
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double dz = b.z() - a.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
