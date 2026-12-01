package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

/**
 * Test helper: treat horizontal domain shell cells as SOLID_WALL when occupancy
 * snapshots are unavailable. Production uses {@code OccupancyWallPresence}.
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
    public String ownerIdAt(int planX, int planY, int planZ) {
        if (host == null || host.params() == null) return "";
        Object id = host.params().get("component_id");
        if (id == null) id = host.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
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
