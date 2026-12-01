package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

/**
 * Test / analysis helper: treat horizontal domain shell cells as SOLID_WALL.
 * <p>
 * Production execution must use occupancy/semantic adapters instead. This helper
 * only simulates post-emit solid walls when a full occupancy snapshot is unavailable.
 */
public final class DomainShellWallPresence implements WallPresenceQuery {
    private final Component host;
    private final Vec3i slot;

    public DomainShellWallPresence(Component host, Vec3i slot) {
        this.host = host;
        this.slot = slot;
    }

    @Override
    public boolean isAuthoritative() {
        return host != null;
    }

    @Override
    public CellKind kindAt(int planX, int planY, int planZ) {
        if (host == null) return CellKind.UNKNOWN;
        if (ProtectedVoidIndex.isProtected(planX, planY, planZ)) return CellKind.OPENING;
        MassBooleanComposition.CsgResult domain = SpatialDomainQuery.resolveDomain(host);
        if (domain == null || domain.isEmpty()) return CellKind.UNKNOWN;
        Vec3i origin = SpatialDomainQuery.originPlan(host, slot);
        if (origin == null) origin = new Vec3i(0, 0, 0);
        int lx = planX - origin.x();
        int ly = planY - origin.y();
        int lz = planZ - origin.z();
        if (!MassBooleanComposition.inPackRange3(lx, ly, lz)) return CellKind.EXTERIOR;
        for (var v : domain.carveVoids()) {
            if (v != null && v.x() == lx && v.y() == ly && v.z() == lz) return CellKind.OPENING;
        }
        if (!domain.contains(lx, ly, lz)) return CellKind.ABSENT;
        if (RoofWallContact.isHorizontalShell(domain, lx, ly, lz)) return CellKind.SOLID_WALL;
        if (!domain.contains(lx, ly - 1, lz) || !domain.contains(lx, ly + 1, lz)) {
            return CellKind.FLOOR_OR_CEILING;
        }
        return CellKind.INTERIOR;
    }
}
