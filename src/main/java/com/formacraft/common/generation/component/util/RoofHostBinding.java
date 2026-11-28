package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Roof host / opening ownership helpers (Phase 02.4.1 Task G).
 * Reuses {@link ProtectedVoidIndex} — no parallel permission system.
 */
public final class RoofHostBinding {
    private RoofHostBinding() {}

    public enum SkyPolicy {
        /** Atrium/courtyard must remain open to sky — roof must omit. */
        OPEN_TO_SKY,
        /** Covered atrium — roof may span with intentional openings. */
        COVERED_ATRIUM,
        /** Unspecified — treat as geometric opening mask only. */
        UNSPECIFIED
    }

    public static String hostIdOf(Component roof) {
        if (roof == null || roof.params() == null) return "";
        Object h = roof.params().get("host_id");
        if (h == null) h = roof.params().get("hostId");
        return h == null ? "" : String.valueOf(h).trim();
    }

    public static SkyPolicy skyPolicy(Component roof, ProtectedVoidIndex.Space space) {
        if (roof != null && roof.params() != null) {
            Object raw = roof.params().get("sky_policy");
            if (raw == null) raw = roof.params().get("atrium_cover");
            if (raw != null) {
                String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
                if (s.contains("open") || s.contains("sky") || "false".equals(s)) {
                    return SkyPolicy.OPEN_TO_SKY;
                }
                if (s.contains("cover") || s.contains("roof") || "true".equals(s)) {
                    return SkyPolicy.COVERED_ATRIUM;
                }
            }
        }
        if (space != null && space.policy() == ProtectedVoidIndex.Policy.PROTECT
                && (space.kind() == ProtectedVoidIndex.Kind.ATRIUM
                || space.kind() == ProtectedVoidIndex.Kind.COURTYARD)) {
            return SkyPolicy.OPEN_TO_SKY;
        }
        return SkyPolicy.UNSPECIFIED;
    }

    /**
     * Cells on a top region that must not receive roof PLACE (OPEN_TO_SKY openings).
     */
    public static Set<Long> omitRoofCells(
            RoofExposedSurface.Region region,
            ProtectedVoidIndex.Snapshot voids
    ) {
        if (region == null || voids == null || voids.isEmpty()) return Set.of();
        java.util.LinkedHashSet<Long> omit = new java.util.LinkedHashSet<>();
        for (long key : region.cells()) {
            List<String> ids = voids.cellToSpaceIds().get(key);
            if (ids == null) continue;
            for (String sid : ids) {
                ProtectedVoidIndex.Space s = voids.spaces().get(sid);
                if (s == null) continue;
                if (skyPolicy(null, s) == SkyPolicy.OPEN_TO_SKY) {
                    omit.add(key);
                }
            }
        }
        // Inner holes are geometric openings — always omit unless covered policy on region.
        omit.addAll(region.innerHoles());
        return omit;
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
