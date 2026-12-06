package com.formacraft.common.generation.component.util;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.DoubleBinaryOperator;

/**
 * Unified, reusable continuous roof surface contract (Phase 02.4.3-C.3, Task 1).
 *
 * <p>Wraps the exact same continuous height formulas used by {@code RoofGenerator}
 * ({@link RoofPitchGeometry#halfRun}, {@link RoofPitchGeometry#xieshanEndRun},
 * {@link RoofProfile}, {@link RoofCornerLift.BoundField}, {@link ComponentFootprintMask},
 * and {@link CourtyardRectangularRoofGeometry}) so topology extraction and multi-roof
 * intersection never drift into a second height formula.
 * Classification: GEOMETRY.
 */
public final class ResolvedRoofSurface {
    public enum RetentionStatus {
        RETAINED,
        CLIPPED_PARTIAL,
        OCCLUDED
    }

    /** Lightweight real-surface query result for face provenance & domain checks (C.4 Task 0.6). */
    public record SurfaceQueryResult(
            boolean insideDomain,
            double height,
            String faceId,
            String roofId,
            String hostId
    ) {}

    private final String roofId;
    private final String hostId;
    private final RoofTypeKind roofType;
    private final int baseX;
    private final int baseY;
    private final int baseZ;
    private final int width;
    private final int depth;
    private final int height;
    private final int overhang;
    private final boolean alongDepth;
    private final int secondaryHeight;
    private final RoofProfile profile;
    private final RoofCornerLift.BoundField cornerLift;
    private final ComponentFootprintMask footprint;
    private final DoubleBinaryOperator heightEvaluator;
    private final BiPredicate<Double, Double> domainContains;
    private final List<String> adjacentFaceIds;
    private final RetentionStatus retentionStatus;

    public ResolvedRoofSurface(
            String roofId,
            String hostId,
            RoofTypeKind roofType,
            int baseX, int baseY, int baseZ,
            int width, int depth, int height,
            int overhang,
            boolean alongDepth,
            int secondaryHeight,
            RoofProfile profile,
            RoofCornerLift.BoundField cornerLift,
            ComponentFootprintMask footprint,
            DoubleBinaryOperator heightEvaluator,
            BiPredicate<Double, Double> domainContains,
            List<String> adjacentFaceIds,
            RetentionStatus retentionStatus
    ) {
        this.roofId = roofId;
        this.hostId = hostId;
        this.roofType = roofType;
        this.baseX = baseX;
        this.baseY = baseY;
        this.baseZ = baseZ;
        this.width = width;
        this.depth = depth;
        this.height = height;
        this.overhang = overhang;
        this.alongDepth = alongDepth;
        this.secondaryHeight = secondaryHeight;
        this.profile = profile == null ? RoofProfile.LINEAR : profile;
        this.cornerLift = cornerLift == null ? RoofCornerLift.BoundField.ZERO : cornerLift;
        this.footprint = footprint;
        this.heightEvaluator = Objects.requireNonNull(heightEvaluator);
        this.domainContains = Objects.requireNonNull(domainContains);
        this.adjacentFaceIds = adjacentFaceIds == null ? List.of() : List.copyOf(adjacentFaceIds);
        this.retentionStatus = retentionStatus == null ? RetentionStatus.RETAINED : retentionStatus;
    }

    public String roofId() { return roofId; }
    public String hostId() { return hostId; }
    public RoofTypeKind roofType() { return roofType; }
    public int baseX() { return baseX; }
    public int baseY() { return baseY; }
    public int baseZ() { return baseZ; }
    public int width() { return width; }
    public int depth() { return depth; }
    public int height() { return height; }
    public int overhang() { return overhang; }
    public boolean alongDepth() { return alongDepth; }
    public int secondaryHeight() { return secondaryHeight; }
    public RoofProfile profile() { return profile; }
    public RoofCornerLift.BoundField cornerLift() { return cornerLift; }
    public ComponentFootprintMask footprint() { return footprint; }
    public List<String> adjacentFaceIds() { return adjacentFaceIds; }
    public RetentionStatus retentionStatus() { return retentionStatus; }

    public double minX() { return baseX; }
    public double maxX() { return baseX + width - 1.0; }
    public double minZ() { return baseZ; }
    public double maxZ() { return baseZ + depth - 1.0; }
    public double minY() { return baseY; }
    public double maxY() { return baseY + Math.max(0, height - 1) + cornerLift.maxLift(); }

    /**
     * Query real domain membership, continuous height, and actual slope face ID at (worldX, worldZ)
     * so intersection edges carry real slope provenance instead of defaulting to the first face (C.4 Task 0.6).
     */
    public SurfaceQueryResult query(double worldX, double worldZ) {
        boolean inside = contains(worldX, worldZ);
        double y = evaluateHeight(worldX, worldZ);
        String face = resolveFaceId(worldX, worldZ);
        return new SurfaceQueryResult(inside, y, face, roofId, hostId);
    }

    private String resolveFaceId(double worldX, double worldZ) {
        double lx = worldX - baseX;
        double lz = worldZ - baseZ;
        if (footprint != null && (roofType == RoofTypeKind.GABLE || roofType == RoofTypeKind.HIP)) {
            var cy = CourtyardRectangularRoofGeometry.detect(footprint);
            if (cy.isPresent()) {
                var spec = cy.get();
                double fx = lx - overhang;
                double fz = lz - overhang;
                if (fx < spec.holeMinX()) return "wing_west";
                if (fx > spec.holeMaxX()) return "wing_east";
                if (fz < spec.holeMinZ()) return "wing_north";
                return "wing_south";
            }
        }
        if (footprint != null && isLShapedHipFootprint(footprint)
                && (roofType == RoofTypeKind.HIP || roofType == RoofTypeKind.BELLCAST_HIP)) {
            var plan = footprint.footprint();
            int cut = lHipCut(plan);
            String corner = plan.lCorner() == null ? "NE" : plan.lCorner();
            double fcx = corner.endsWith("E") ? (width - 1.0 - lx) : lx;
            double fcz = corner.startsWith("S") ? (depth - 1.0 - lz) : lz;
            return fcx >= fcz ? "wing_a" : "wing_b";
        }
        return switch (roofType) {
            case GABLE, DOUBLE_GABLE, XUANSHAN -> {
                if (alongDepth) {
                    yield lx <= (width - 1.0) * 0.5 ? "face_west" : "face_east";
                } else {
                    yield lz <= (depth - 1.0) * 0.5 ? "face_north" : "face_south";
                }
            }
            case HIP, PYRAMID, XIESHAN, CROSS_GABLE -> {
                double dW = Math.abs(lx);
                double dE = Math.abs((width - 1.0) - lx);
                double dN = Math.abs(lz);
                double dS = Math.abs((depth - 1.0) - lz);
                double minX = Math.min(dW, dE);
                double minZ = Math.min(dN, dS);
                if (minX <= minZ) {
                    yield dW <= dE ? "face_west" : "face_east";
                } else {
                    yield dN <= dS ? "face_north" : "face_south";
                }
            }
            default -> adjacentFaceIds.isEmpty() ? "face_north" : adjacentFaceIds.getFirst();
        };
    }

    /** Evaluate continuous surface height {@code y = f(x, z)} in plan/world coordinates. */
    public double evaluateHeight(double worldX, double worldZ) {
        return heightEvaluator.applyAsDouble(worldX, worldZ);
    }

    /** Check whether (worldX, worldZ) lies inside this roof's actual 2D domain. */
    public boolean contains(double worldX, double worldZ) {
        if (worldX < baseX - 1e-6 || worldX > baseX + width - 1.0 + 1e-6) return false;
        if (worldZ < baseZ - 1e-6 || worldZ > baseZ + depth - 1.0 + 1e-6) return false;
        return domainContains.test(worldX, worldZ);
    }

    /** Numerical partial gradient {@code (df/dx, df/dz)} at (worldX, worldZ) for intersection classification. */
    public double[] gradient(double worldX, double worldZ) {
        double h = 0.05;
        double x0 = Math.max(minX(), worldX - h);
        double x1 = Math.min(maxX(), worldX + h);
        double z0 = Math.max(minZ(), worldZ - h);
        double z1 = Math.min(maxZ(), worldZ + h);
        double dfdx = (x1 - x0) > 1e-6 ? (evaluateHeight(x1, worldZ) - evaluateHeight(x0, worldZ)) / (x1 - x0) : 0.0;
        double dfdz = (z1 - z0) > 1e-6 ? (evaluateHeight(worldX, z1) - evaluateHeight(worldX, z0)) / (z1 - z0) : 0.0;
        return new double[]{dfdx, dfdz};
    }

    /** Return a translated copy of this surface in plan/world coordinates (e.g. by slot anchor). */
    public ResolvedRoofSurface translated(int dx, int dy, int dz) {
        if (dx == 0 && dy == 0 && dz == 0) return this;
        DoubleBinaryOperator shiftedH = (wx, wz) -> heightEvaluator.applyAsDouble(wx - dx, wz - dz) + dy;
        BiPredicate<Double, Double> shiftedD = (wx, wz) -> domainContains.test(wx - dx, wz - dz);
        return new ResolvedRoofSurface(
                roofId, hostId, roofType, baseX + dx, baseY + dy, baseZ + dz,
                width, depth, height, overhang, alongDepth, secondaryHeight,
                profile, cornerLift, footprint, shiftedH, shiftedD, adjacentFaceIds, retentionStatus);
    }

    public Map<String, Object> toMetadataMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roofId", roofId);
        m.put("hostId", hostId);
        m.put("roofType", roofType.name());
        m.put("bounds", Map.of("baseX", baseX, "baseY", baseY, "baseZ", baseZ,
                "width", width, "depth", depth, "height", height, "overhang", overhang));
        m.put("alongDepth", alongDepth);
        m.put("secondaryHeight", secondaryHeight);
        m.put("retentionStatus", retentionStatus.name());
        m.put("adjacentFaces", adjacentFaceIds);
        return m;
    }

    /**
     * Build a {@link ResolvedRoofSurface} matching {@code RoofGenerator}'s exact continuous formula
     * for {@code GABLE}, {@code HIP}, {@code PYRAMID}, {@code XIESHAN}, {@code CROSS_GABLE},
     * {@code L-HIP}, and rectangular {@code COURTYARD} roofs.
     */
    public static ResolvedRoofSurface fromRoof(
            String roofId,
            String hostId,
            RoofTypeKind roofType,
            int baseX, int baseY, int baseZ,
            int width, int depth, int height,
            int overhang,
            boolean alongDepth,
            int secondaryHeight,
            RoofProfile profile,
            RoofCornerLift.BoundField cornerLift,
            ComponentFootprintMask footprint
    ) {
        RoofProfile prof = profile == null ? RoofProfile.LINEAR : profile;
        RoofCornerLift.BoundField lift = cornerLift == null ? RoofCornerLift.BoundField.ZERO : cornerLift;
        double maxRise = Math.max(0, height - 1);
        int secH = secondaryHeight >= 2 && secondaryHeight <= height ? secondaryHeight : height;

        BiPredicate<Double, Double> domain = (wx, wz) -> {
            if (footprint == null) return true;
            int lx = (int) Math.round(wx - baseX);
            int lz = (int) Math.round(wz - baseZ);
            if (lx < 0 || lx >= width || lz < 0 || lz >= depth) return false;
            return allowsMaskCell(footprint, overhang, lx - overhang, lz - overhang);
        };

        // Courtyard annular rectangular roof (GABLE or HIP on a ring footprint).
        Optional<CourtyardRectangularRoofGeometry.Spec> courtyardOpt =
                (footprint != null && (roofType == RoofTypeKind.GABLE || roofType == RoofTypeKind.HIP))
                        ? CourtyardRectangularRoofGeometry.detect(footprint)
                        : Optional.empty();
        if (courtyardOpt.isPresent()) {
            CourtyardRectangularRoofGeometry.Spec spec = courtyardOpt.get();
            DoubleBinaryOperator evalCourtyard = (wx, wz) -> {
                double fx = wx - baseX - overhang;
                double fz = wz - baseZ - overhang;
                int rfx = (int) Math.round(fx);
                int rfz = (int) Math.round(fz);
                if (fx < 0.0 || fz < 0.0 || fx > spec.width() - 1.0 || fz > spec.depth() - 1.0
                        || spec.containsHole(rfx, rfz)) {
                    return baseY;
                }
                double run = courtyardAnnularRunContinuous(spec, fx, fz);
                int cap = Math.max(1, CourtyardRectangularRoofGeometry.localRunCap(spec, rfx, rfz));
                double t = clamp01(run / (double) cap);
                return baseY + prof.evaluate(t) * maxRise;
            };
            return new ResolvedRoofSurface(
                    roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, overhang,
                    alongDepth, secH, prof, lift, footprint, evalCourtyard, domain,
                    List.of("wing_north", "wing_south", "wing_west", "wing_east"), RetentionStatus.RETAINED);
        }

        // L-shaped HIP roof using the exact same lHipRun / lHipMaxRun contract as RoofGenerator.
        if (footprint != null && isLShapedHipFootprint(footprint)
                && (roofType == RoofTypeKind.HIP || roofType == RoofTypeKind.BELLCAST_HIP)) {
            var plan = footprint.footprint();
            int cut = lHipCut(plan);
            String corner = plan.lCorner() == null ? "NE" : plan.lCorner();
            boolean cutOnEast = corner.endsWith("E");
            boolean cutOnSouth = corner.startsWith("S");
            int maxRun = lHipMaxRun(width, depth, footprint);
            DoubleBinaryOperator evalLHip = (wx, wz) -> {
                double lx = wx - baseX;
                double lz = wz - baseZ;
                double fcx = cutOnEast ? (width - 1.0 - lx) : lx;
                double fcz = cutOnSouth ? (depth - 1.0 - lz) : lz;
                double run = Math.max(0.0, Math.min(maxRun, lHipRunContinuous(fcx, fcz, width, depth, cut)));
                double t = clamp01(run / Math.max(1.0, maxRun));
                return baseY + prof.evaluate(t) * maxRise;
            };
            return new ResolvedRoofSurface(
                    roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, overhang,
                    alongDepth, secH, prof, lift, footprint, evalLHip, domain,
                    List.of("wing_a", "wing_b"), RetentionStatus.RETAINED);
        }

        DoubleBinaryOperator eval = switch (roofType) {
            case GABLE, DOUBLE_GABLE, XUANSHAN -> (wx, wz) -> {
                double localAxis = alongDepth ? (wx - baseX) : (wz - baseZ);
                int span = alongDepth ? width : depth;
                double t = RoofTopologyExtractor.normalizedRunProgress(localAxis, span);
                return baseY + prof.evaluate(t) * maxRise;
            };
            case HIP -> {
                double halfW = RoofPitchGeometry.halfRun(width);
                double halfD = RoofPitchGeometry.halfRun(depth);
                double maxRun = Math.min(halfW, halfD);
                yield (wx, wz) -> {
                    double lx = wx - baseX;
                    double lz = wz - baseZ;
                    double dx = Math.min(lx, (width - 1.0) - lx);
                    double dz = Math.min(lz, (depth - 1.0) - lz);
                    double t = clamp01(Math.min(dx, dz) / Math.max(1e-6, maxRun));
                    return baseY + prof.evaluate(t) * maxRise + lift.liftAt(lx, lz);
                };
            }
            case PYRAMID -> (wx, wz) -> {
                double lx = wx - baseX;
                double lz = wz - baseZ;
                double tx = RoofTopologyExtractor.normalizedRunProgress(lx, width);
                double tz = RoofTopologyExtractor.normalizedRunProgress(lz, depth);
                double t = clamp01(Math.min(tx, tz));
                return baseY + prof.evaluate(t) * maxRise + lift.liftAt(lx, lz);
            };
            case XIESHAN -> {
                int across = alongDepth ? width : depth;
                int along = alongDepth ? depth : width;
                double spanAcross = RoofPitchGeometry.halfRun(across);
                double ridgeInset = Math.max(1, RoofPitchGeometry.xieshanEndRun(along));
                yield (wx, wz) -> {
                    double lx = wx - baseX;
                    double lz = wz - baseZ;
                    double axis = alongDepth ? lx : lz;
                    double edgeDist = Math.min(axis, (across - 1.0) - axis);
                    double tAcross = clamp01(edgeDist / Math.max(1e-6, spanAcross));
                    double riseAcross = prof.evaluate(tAcross) * maxRise;

                    double alongCoord = alongDepth ? lz : lx;
                    double distAlong = Math.min(alongCoord, (along - 1.0) - alongCoord);
                    double riseAlong = (distAlong >= ridgeInset)
                            ? maxRise
                            : prof.evaluate(clamp01(distAlong / ridgeInset)) * maxRise;
                    return baseY + Math.min(riseAcross, riseAlong);
                };
            }
            case CROSS_GABLE -> {
                double runX = RoofPitchGeometry.halfRun(width);
                double runZ = RoofPitchGeometry.halfRun(depth);
                double maxRiseX = (alongDepth ? height : secH) - 1;
                double maxRiseZ = (alongDepth ? secH : height) - 1;
                yield (wx, wz) -> {
                    double lx = wx - baseX;
                    double lz = wz - baseZ;
                    double dx = Math.min(lx, (width - 1.0) - lx);
                    double dz = Math.min(lz, (depth - 1.0) - lz);
                    double rX = prof.evaluate(clamp01(dx / runX)) * maxRiseX;
                    double rZ = prof.evaluate(clamp01(dz / runZ)) * maxRiseZ;
                    return baseY + Math.max(rX, rZ);
                };
            }
            default -> (wx, wz) -> baseY;
        };

        return new ResolvedRoofSurface(
                roofId, hostId, roofType, baseX, baseY, baseZ, width, depth, height, overhang,
                alongDepth, secH, prof, lift, footprint, eval, domain,
                List.of("face_north", "face_south", "face_west", "face_east"), RetentionStatus.RETAINED);
    }

    /** Shared L-HIP footprint predicate (single source of truth for RoofGenerator & topology). */
    public static boolean isLShapedHipFootprint(ComponentFootprintMask footprint) {
        if (footprint == null) return false;
        var plan = footprint.footprint();
        return plan != null && plan.shape() == ResolvedFootprint.FootprintShape.RECTANGLE
                && plan.pattern() == ResolvedFootprint.PlanPattern.L_SHAPE && plan.patternSize() > 0
                && Math.min(plan.width(), plan.depth()) > 1;
    }

    /** Shared L-HIP cutout size. */
    public static int lHipCut(ResolvedFootprint plan) {
        return Math.min(plan.patternSize(), Math.min(plan.width(), plan.depth()) - 1);
    }

    /** Shared L-HIP maxRun (exact same formula used by RoofGenerator.generateLShapedHip). */
    public static int lHipMaxRun(int width, int depth, ComponentFootprintMask footprint) {
        var plan = footprint.footprint();
        int cut = lHipCut(plan);
        int span = Math.max(Math.min(width - cut, depth), Math.min(width, depth - cut));
        return Math.max(1, (span - 1) / 2);
    }

    /** Shared integer L-HIP run distance (exact same formula used by RoofGenerator.generateLShapedHip). */
    public static int lHipRun(int x, int z, int width, int depth, int cut) {
        int outerRun = Math.min(Math.min(x, width - 1 - x), Math.min(z, depth - 1 - z));
        return Math.min(outerRun, Math.max(x, z) - cut);
    }

    /** Continuous extension of {@link #lHipRun(int, int, int, int, int)}. */
    public static double lHipRunContinuous(double x, double z, int width, int depth, int cut) {
        double outerRun = Math.min(Math.min(x, (width - 1.0) - x), Math.min(z, (depth - 1.0) - z));
        return Math.min(outerRun, Math.max(x, z) - cut);
    }

    /** Continuous extension of {@link CourtyardRectangularRoofGeometry#annularRun}. */
    public static double courtyardAnnularRunContinuous(CourtyardRectangularRoofGeometry.Spec spec, double fx, double fz) {
        if (spec == null) return 0.0;
        if (fx < 0.0 || fz < 0.0 || fx > spec.width() - 1.0 || fz > spec.depth() - 1.0) return 0.0;
        double dOuter = Math.min(Math.min(fx, (spec.width() - 1.0) - fx),
                Math.min(fz, (spec.depth() - 1.0) - fz));
        double dx = 0.0;
        if (fx < spec.holeMinX()) {
            dx = (spec.holeMinX() - 1.0) - fx;
        } else if (fx > spec.holeMaxX()) {
            dx = fx - (spec.holeMaxX() + 1.0);
        }
        double dz = 0.0;
        if (fz < spec.holeMinZ()) {
            dz = (spec.holeMinZ() - 1.0) - fz;
        } else if (fz > spec.holeMaxZ()) {
            dz = fz - (spec.holeMaxZ() + 1.0);
        }
        double dInner = Math.max(dx, dz);
        return Math.max(0.0, Math.min(dOuter, dInner));
    }

    private static boolean allowsMaskCell(ComponentFootprintMask fp, int overhang, int fx, int fz) {
        if (fp == null) return true;
        if (fp.contains(fx, fz)) return true;
        if (overhang <= 0) return false;
        for (int ox = -overhang; ox <= overhang; ox++) {
            for (int oz = -overhang; oz <= overhang; oz++) {
                if (fp.contains(fx + ox, fz + oz)) return true;
            }
        }
        return false;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
