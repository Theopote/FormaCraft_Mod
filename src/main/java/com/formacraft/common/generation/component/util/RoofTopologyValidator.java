package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Unified topology graph integrity validator (Phase 02.4.3-C.3.1, Task 3).
 *
 * <p>Validates structural, geometric, and referential invariants on every
 * {@link RoofTopology.RoofTopologyNetwork} before downstream consumers (such as
 * {@code RoofRidgeComponentExecutor}) execute:
 * <ol>
 *   <li>Unique non-blank vertex, edge, and face IDs.</li>
 *   <li>Every edge {@code startVertexId} and {@code endVertexId} resolves to an existing vertex.</li>
 *   <li>Curve start/end coordinates match referenced vertex {@code designPosition} within tolerance.</li>
 *   <li>Every vertex and edge {@code adjacentFaceIds} entry resolves to an existing face.</li>
 *   <li>Finite coordinates and positive polyline arc length on every edge.</li>
 *   <li>Local tangent array length, finiteness, and forward alignment with curve chords.</li>
 *   <li>Optional 2D domain membership against authoritative {@link ResolvedRoofSurface}s.</li>
 *   <li>Shared junction coordinate consistency across incident edges.</li>
 * </ol>
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class RoofTopologyValidator {
    public static final double ENDPOINT_COORDINATE_TOL = 0.05;
    public static final double MIN_EDGE_ARC_LENGTH = 1e-4;
    public static final double DOMAIN_BOUNDARY_TOL = 0.55;

    public record Violation(String code, String elementId, String detail) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("elementId", elementId);
            m.put("detail", detail);
            return m;
        }
    }

    public record ValidationResult(boolean valid, List<Violation> violations) {
        public ValidationResult {
            violations = violations == null ? List.of() : List.copyOf(violations);
        }

        public String summary() {
            if (valid) return "VALID (0 violations)";
            StringBuilder sb = new StringBuilder("INVALID (" + violations.size() + " violations): ");
            int limit = Math.min(5, violations.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append("; ");
                Violation v = violations.get(i);
                sb.append(v.code()).append("[").append(v.elementId()).append("]: ").append(v.detail());
            }
            if (violations.size() > limit) {
                sb.append(" (+").append(violations.size() - limit).append(" more)");
            }
            return sb.toString();
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("valid", valid);
            m.put("violationCount", violations.size());
            m.put("violations", violations.stream().map(Violation::toMap).toList());
            return m;
        }
    }

    private RoofTopologyValidator() {}

    public static ValidationResult validate(RoofTopology.RoofTopologyNetwork network) {
        return validate(network, List.of());
    }

    public static ValidationResult validate(
            RoofTopology.RoofTopologyNetwork network,
            List<ResolvedRoofSurface> surfaces
    ) {
        List<Violation> violations = new ArrayList<>();
        if (network == null) {
            violations.add(new Violation("NULL_NETWORK", "network", "topology network is null"));
            return new ValidationResult(false, violations);
        }

        // 1. Face IDs: non-blank and unique.
        Set<String> faceIds = new LinkedHashSet<>();
        for (RoofTopology.RoofFaceRef face : network.faces()) {
            if (face == null || face.id() == null || face.id().isBlank()) {
                violations.add(new Violation("BLANK_FACE_ID", "face", "face has null or blank id"));
                continue;
            }
            if (!faceIds.add(face.id())) {
                violations.add(new Violation("DUPLICATE_FACE_ID", face.id(), "duplicate face id"));
            }
        }

        // 2. Vertex IDs: non-blank, unique, finite coordinates, valid face refs, domain check.
        Map<String, RoofTopology.RoofVertex> vertexById = new LinkedHashMap<>();
        for (RoofTopology.RoofVertex v : network.vertices()) {
            if (v == null || v.id() == null || v.id().isBlank()) {
                violations.add(new Violation("BLANK_VERTEX_ID", "vertex", "vertex has null or blank id"));
                continue;
            }
            if (vertexById.put(v.id(), v) != null) {
                violations.add(new Violation("DUPLICATE_VERTEX_ID", v.id(), "duplicate vertex id"));
            }
            if (!isFinite(v.designPosition())) {
                violations.add(new Violation("NON_FINITE_VERTEX", v.id(), "vertex position has NaN/Infinite coordinate"));
            } else if (surfaces != null && !surfaces.isEmpty() && !inAnySurfaceBounds(v.designPosition(), surfaces)) {
                violations.add(new Violation("VERTEX_OUT_OF_DOMAIN", v.id(),
                        "vertex " + fmt(v.designPosition()) + " lies outside authoritative surface bounds"));
            }
            if (!isFinite(v.tangent())) {
                violations.add(new Violation("NON_FINITE_TANGENT", v.id(), "vertex tangent has NaN/Infinite coordinate"));
            }
            for (String fid : v.adjacentFaceIds()) {
                if (fid == null || !faceIds.contains(fid)) {
                    violations.add(new Violation("MISSING_VERTEX_FACE_REF", v.id(),
                            "references nonexistent face id '" + fid + "'"));
                }
            }
        }

        // 3. Edge invariants: unique IDs, valid endpoints, coordinate match, face refs, arc length, tangents.
        Set<String> edgeIds = new LinkedHashSet<>();
        for (RoofTopology.RoofEdge e : network.edges()) {
            if (e == null || e.id() == null || e.id().isBlank()) {
                violations.add(new Violation("BLANK_EDGE_ID", "edge", "edge has null or blank id"));
                continue;
            }
            if (!edgeIds.add(e.id())) {
                violations.add(new Violation("DUPLICATE_EDGE_ID", e.id(), "duplicate edge id"));
            }
            RoofTopology.RoofVertex startV = e.startVertexId() == null ? null : vertexById.get(e.startVertexId());
            RoofTopology.RoofVertex endV = e.endVertexId() == null ? null : vertexById.get(e.endVertexId());
            if (startV == null) {
                violations.add(new Violation("MISSING_START_VERTEX", e.id(),
                        "startVertexId '" + e.startVertexId() + "' not found in vertices"));
            }
            if (endV == null) {
                violations.add(new Violation("MISSING_END_VERTEX", e.id(),
                        "endVertexId '" + e.endVertexId() + "' not found in vertices"));
            }

            List<RoofTopology.Point3d> curve = e.continuousCurve();
            if (curve.size() < 2) {
                violations.add(new Violation("DEGENERATE_CURVE", e.id(),
                        "edge curve must have at least 2 points (found " + curve.size() + ")"));
            } else {
                boolean allFinite = true;
                double arcLen = 0.0;
                for (int i = 0; i < curve.size(); i++) {
                    RoofTopology.Point3d p = curve.get(i);
                    if (!isFinite(p)) {
                        allFinite = false;
                        violations.add(new Violation("NON_FINITE_CURVE_POINT", e.id(),
                                "curve point[" + i + "] is non-finite"));
                        break;
                    }
                    if (surfaces != null && !surfaces.isEmpty() && !inAnySurfaceBounds(p, surfaces)) {
                        violations.add(new Violation("CURVE_POINT_OUT_OF_DOMAIN", e.id(),
                                "curve point[" + i + "] " + fmt(p) + " outside surface bounds"));
                        break;
                    }
                    if (i > 0) {
                        arcLen += dist3(curve.get(i - 1), p);
                    }
                }
                if (allFinite && arcLen < MIN_EDGE_ARC_LENGTH) {
                    violations.add(new Violation("ZERO_LENGTH_EDGE", e.id(),
                            "edge polyline arc length is degenerate (" + String.format(Locale.ROOT, "%.6f", arcLen) + ")"));
                }
                if (allFinite && startV != null && isFinite(startV.designPosition())) {
                    double d0 = dist3(curve.getFirst(), startV.designPosition());
                    if (d0 > ENDPOINT_COORDINATE_TOL) {
                        violations.add(new Violation("START_VERTEX_MISMATCH", e.id(),
                                "curve start " + fmt(curve.getFirst()) + " differs from vertex '"
                                        + startV.id() + "' " + fmt(startV.designPosition())
                                        + " by " + String.format(Locale.ROOT, "%.4f", d0)));
                    }
                }
                if (allFinite && endV != null && isFinite(endV.designPosition())) {
                    double d1 = dist3(curve.getLast(), endV.designPosition());
                    if (d1 > ENDPOINT_COORDINATE_TOL) {
                        violations.add(new Violation("END_VERTEX_MISMATCH", e.id(),
                                "curve end " + fmt(curve.getLast()) + " differs from vertex '"
                                        + endV.id() + "' " + fmt(endV.designPosition())
                                        + " by " + String.format(Locale.ROOT, "%.4f", d1)));
                    }
                }
                // Tangent alignment check.
                List<RoofTopology.Vec3d> tangents = e.tangents();
                if (!tangents.isEmpty() && tangents.size() != curve.size()) {
                    violations.add(new Violation("TANGENT_COUNT_MISMATCH", e.id(),
                            "tangents.size=" + tangents.size() + " != curve.size=" + curve.size()));
                } else if (allFinite && tangents.size() == curve.size()) {
                    for (int i = 0; i < tangents.size(); i++) {
                        RoofTopology.Vec3d tan = tangents.get(i);
                        if (!isFinite(tan)) {
                            violations.add(new Violation("NON_FINITE_EDGE_TANGENT", e.id(),
                                    "tangent[" + i + "] is non-finite"));
                            break;
                        }
                        double tMag = Math.sqrt(tan.x() * tan.x() + tan.y() * tan.y() + tan.z() * tan.z());
                        if (tMag > 1e-6) {
                            RoofTopology.Point3d prev = curve.get(Math.max(0, i - 1));
                            RoofTopology.Point3d next = curve.get(Math.min(curve.size() - 1, i + 1));
                            RoofTopology.Vec3d chord = RoofTopology.Vec3d.between(prev, next);
                            double cMag = Math.sqrt(chord.x() * chord.x() + chord.y() * chord.y() + chord.z() * chord.z());
                            if (cMag > 1e-6) {
                                double dot = (tan.x() * chord.x() + tan.y() * chord.y() + tan.z() * chord.z()) / (tMag * cMag);
                                if (dot < -0.25) {
                                    violations.add(new Violation("REVERSED_TANGENT", e.id(),
                                            "tangent[" + i + "] opposes local chord (dot=" + String.format(Locale.ROOT, "%.3f", dot) + ")"));
                                    break;
                                }
                            }
                        }
                    }
                }
            }

            for (String fid : e.adjacentFaceIds()) {
                if (fid == null || !faceIds.contains(fid)) {
                    violations.add(new Violation("MISSING_EDGE_FACE_REF", e.id(),
                            "references nonexistent face id '" + fid + "'"));
                }
            }
        }

        return new ValidationResult(violations.isEmpty(), violations);
    }

    private static boolean inAnySurfaceBounds(RoofTopology.Point3d p, List<ResolvedRoofSurface> surfaces) {
        for (ResolvedRoofSurface s : surfaces) {
            if (p.x() >= s.minX() - DOMAIN_BOUNDARY_TOL && p.x() <= s.maxX() + DOMAIN_BOUNDARY_TOL
                    && p.z() >= s.minZ() - DOMAIN_BOUNDARY_TOL && p.z() <= s.maxZ() + DOMAIN_BOUNDARY_TOL) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFinite(RoofTopology.Point3d p) {
        return p != null && Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z());
    }

    private static boolean isFinite(RoofTopology.Vec3d v) {
        return v != null && Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z());
    }

    private static double dist3(RoofTopology.Point3d a, RoofTopology.Point3d b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static String fmt(RoofTopology.Point3d p) {
        return String.format(Locale.ROOT, "(%.3f,%.3f,%.3f)", p.x(), p.y(), p.z());
    }
}
