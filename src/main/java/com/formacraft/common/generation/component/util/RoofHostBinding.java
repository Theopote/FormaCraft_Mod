package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Roof host / opening ownership helpers (Phase 02.4.1 Task G / Hardening Task D).
 * Reuses {@link ProtectedVoidIndex} — no parallel permission system.
 * <p>
 * Region cells are pack2; void index keys are plan-space pack3 — convert at query boundaries.
 */
public final class RoofHostBinding {
    private RoofHostBinding() {}

    public enum SkyPolicy {
        /** Atrium/courtyard must remain open to sky — roof must omit XZ projection. */
        OPEN_TO_SKY,
        /** Covered atrium — floors voided, roof may span. */
        COVERED_ATRIUM,
        SKYLIGHT,
        STAIR_EXIT,
        COURTYARD,
        TERRACE,
        /** Unspecified — treat as geometric opening mask only when space kind demands. */
        UNSPECIFIED
    }

    public static String hostIdOf(Component roof) {
        if (roof == null || roof.params() == null) return "";
        Object h = roof.params().get("host_id");
        if (h == null) h = roof.params().get("hostId");
        return h == null ? "" : String.valueOf(h).trim();
    }

    /**
     * Exact enum / literal parse — no substring heuristics.
     * Kind=ATRIUM + PROTECT alone does <strong>not</strong> imply OPEN_TO_SKY.
     */
    public static SkyPolicy skyPolicy(Component roof, ProtectedVoidIndex.Space space) {
        SkyPolicy fromRoof = parseSkyPolicyParam(roof);
        if (fromRoof != SkyPolicy.UNSPECIFIED) return fromRoof;
        if (space != null) {
            // Provenance may carry explicit sky_policy=... tokens.
            SkyPolicy fromProv = parseSkyPolicyRaw(extractProvenanceToken(space.provenance(), "sky_policy"));
            if (fromProv == SkyPolicy.UNSPECIFIED) {
                fromProv = parseAtriumCoverRaw(extractProvenanceToken(space.provenance(), "atrium_cover"));
            }
            if (fromProv != SkyPolicy.UNSPECIFIED) return fromProv;
            if (space.kind() == ProtectedVoidIndex.Kind.COURTYARD) return SkyPolicy.COURTYARD;
            if (space.kind() == ProtectedVoidIndex.Kind.STAIRWELL) return SkyPolicy.STAIR_EXIT;
            // ATRIUM / DOUBLE_HEIGHT default to covered unless explicitly open.
            if (space.kind() == ProtectedVoidIndex.Kind.ATRIUM
                    || space.kind() == ProtectedVoidIndex.Kind.DOUBLE_HEIGHT) {
                return SkyPolicy.COVERED_ATRIUM;
            }
        }
        return SkyPolicy.UNSPECIFIED;
    }

    private static String extractProvenanceToken(String provenance, String key) {
        if (provenance == null || provenance.isBlank() || key == null) return null;
        String needle = key + "=";
        int i = provenance.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
        if (i < 0) return null;
        int start = i + needle.length();
        int end = start;
        while (end < provenance.length()) {
            char c = provenance.charAt(end);
            if (c == ';' || c == ',' || Character.isWhitespace(c)) break;
            end++;
        }
        return provenance.substring(start, end).trim();
    }

    private static SkyPolicy parseSkyPolicyParam(Component roof) {
        if (roof == null || roof.params() == null) return SkyPolicy.UNSPECIFIED;
        SkyPolicy a = parseSkyPolicyRaw(roof.params().get("sky_policy"));
        if (a != SkyPolicy.UNSPECIFIED) return a;
        return parseAtriumCoverRaw(roof.params().get("atrium_cover"));
    }

    private static SkyPolicy parseSkyPolicyRaw(Object raw) {
        if (raw == null) return SkyPolicy.UNSPECIFIED;
        String s = String.valueOf(raw).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (s.isEmpty()) return SkyPolicy.UNSPECIFIED;
        try {
            return SkyPolicy.valueOf(s);
        } catch (IllegalArgumentException ignored) {
            // Exact aliases only
            return switch (s) {
                case "OPEN", "OPEN_SKY", "SKY" -> SkyPolicy.OPEN_TO_SKY;
                case "COVERED", "COVER", "ROOFED" -> SkyPolicy.COVERED_ATRIUM;
                case "FALSE" -> SkyPolicy.OPEN_TO_SKY; // atrium_cover=false → open
                case "TRUE" -> SkyPolicy.COVERED_ATRIUM;
                default -> SkyPolicy.UNSPECIFIED;
            };
        }
    }

    private static SkyPolicy parseAtriumCoverRaw(Object raw) {
        if (raw == null) return SkyPolicy.UNSPECIFIED;
        String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return SkyPolicy.UNSPECIFIED;
        if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return SkyPolicy.OPEN_TO_SKY;
        if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return SkyPolicy.COVERED_ATRIUM;
        return parseSkyPolicyRaw(raw);
    }

    public static boolean requiresOpenSky(SkyPolicy policy) {
        return policy == SkyPolicy.OPEN_TO_SKY
                || policy == SkyPolicy.COURTYARD
                || policy == SkyPolicy.SKYLIGHT
                || policy == SkyPolicy.STAIR_EXIT;
    }

    /**
     * Pack2 XZ cells on a top region that must not receive roof PLACE (OPEN_TO_SKY openings).
     * Uses XZ projection of void spaces — not XYZ equality at a single Y.
     */
    public static Set<Long> omitRoofCells(
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids
    ) {
        return omitRoofCells(null, region, voids);
    }

    public static Set<Long> omitRoofCells(
            Component roof,
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids
    ) {
        if (region == null) return Set.of();
        java.util.LinkedHashSet<Long> omit = new java.util.LinkedHashSet<>();
        // Geometric inner holes are openings unless COVERED_ATRIUM on the roof.
        SkyPolicy roofPolicy = skyPolicy(roof, null);
        if (roofPolicy != SkyPolicy.COVERED_ATRIUM) {
            omit.addAll(region.innerHoles());
        }
        if (voids == null || voids.isEmpty()) return omit;

        // XZ projection of spaces that require open sky across any Y intersecting the void.
        for (ProtectedVoidIndex.Space s : voids.spaces().values()) {
            if (s == null) continue;
            SkyPolicy pol = skyPolicy(roof, s);
            if (!requiresOpenSky(pol)) continue;
            if (!s.hostId().isEmpty() && !s.hostId().equalsIgnoreCase(region.hostId())) continue;
            Set<Long> planCells = s.planCells();
            if (planCells == null || planCells.isEmpty()) {
                planCells = spaceCellsFromIndex(s.id(), voids);
            }
            for (long planKey : planCells) {
                long xz = RoofExposedSurface.xzOf(planKey);
                if (region.cells().contains(xz) || region.innerHoles().contains(xz)) {
                    omit.add(xz);
                }
            }
        }
        return omit;
    }

    private static Set<Long> spaceCellsFromIndex(String spaceId, ProtectedVoidIndex.Snapshot voids) {
        java.util.LinkedHashSet<Long> out = new java.util.LinkedHashSet<>();
        if (spaceId == null || voids.cellToSpaceIds() == null) return out;
        for (var e : voids.cellToSpaceIds().entrySet()) {
            if (e.getValue() != null && e.getValue().contains(spaceId)) out.add(e.getKey());
        }
        return out;
    }

    /**
     * True when a roof PLACE at (x,y,z) sits over an OPEN_TO_SKY XZ (any roof Y above opening).
     */
    public static boolean omitRoofPlace(Component roof, int x, int y, int z, Set<Long> omitPack2) {
        if (omitPack2 == null || omitPack2.isEmpty()) return false;
        if (!MassBooleanComposition.inPackRange2(x, z)) return false;
        return omitPack2.contains(MassBooleanComposition.pack2(x, z));
    }

    public static Optional<CapabilityGap> foreignHostGap(Component roof, String expectedHost) {
        String host = hostIdOf(roof);
        if (expectedHost == null || expectedHost.isBlank()) return Optional.empty();
        if (host.isEmpty() || host.equalsIgnoreCase(expectedHost)) return Optional.empty();
        return Optional.of(new CapabilityGap(
                "E_ROOF_HOST_MISMATCH",
                "roof host_id=" + host + " does not match region host=" + expectedHost,
                "components[].params.host_id",
                List.of("Bind ROOF to the mass that owns the top region")
        ));
    }
}
