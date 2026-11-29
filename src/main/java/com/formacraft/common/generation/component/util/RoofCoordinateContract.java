package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

/**
 * Unified host-local ↔ plan-space conversion for roof region binding and openings
 * (Phase 02.4.1 Final Gate Task A).
 * <p>
 * {@code P_plan = P_hostOrigin + P_regionLocal} within a shared slot frame
 * (slot anchor is applied once at emit shift — not again here).
 * Region cells stay pack2 host-local; elevationY is host-local top solid Y.
 */
public final class RoofCoordinateContract {
    private RoofCoordinateContract() {}

    /** Host min-corner origin in the shared component / slot-local frame. */
    public static Vec3i hostOrigin(String hostId, Component hostComponent) {
        if (hostComponent != null && hostComponent.relativePosition() != null) {
            return hostComponent.relativePosition();
        }
        if (hostId != null && !hostId.isBlank()) {
            BuildingGeometryContext.Entry entry = BuildingGeometryContext.get(hostId.trim());
            if (entry != null && entry.originMinCorner() != null) {
                return entry.originMinCorner();
            }
        }
        return new Vec3i(0, 0, 0);
    }

    public static Vec3i hostLocalOfPlan(Vec3i plan, Vec3i hostOrigin) {
        if (plan == null) return new Vec3i(0, 0, 0);
        Vec3i o = hostOrigin == null ? new Vec3i(0, 0, 0) : hostOrigin;
        return new Vec3i(plan.x() - o.x(), plan.y() - o.y(), plan.z() - o.z());
    }

    public static Vec3i planOfHostLocal(int lx, int ly, int lz, Vec3i hostOrigin) {
        Vec3i o = hostOrigin == null ? new Vec3i(0, 0, 0) : hostOrigin;
        return new Vec3i(lx + o.x(), ly + o.y(), lz + o.z());
    }

    /** Convert plan-space pack3 XZ to host-local pack2. */
    public static long planKeyToHostLocalPack2(long planKey, Vec3i hostOrigin) {
        int px = MassBooleanComposition.unpack3X(planKey);
        int pz = MassBooleanComposition.unpack3Z(planKey);
        Vec3i o = hostOrigin == null ? new Vec3i(0, 0, 0) : hostOrigin;
        int lx = px - o.x();
        int lz = pz - o.z();
        if (!MassBooleanComposition.inPackRange2(lx, lz)) return Long.MIN_VALUE;
        return MassBooleanComposition.pack2(lx, lz);
    }

    /**
     * True when roof AABB (in host-local) already covers the region's AABB —
     * inject must not add region min again (double offset).
     */
    public static boolean roofPoseCoversRegionAabb(
            int roofLocalX, int roofLocalZ, int width, int depth,
            int regionMinX, int regionMaxX, int regionMinZ, int regionMaxZ
    ) {
        return roofLocalX <= regionMinX
                && roofLocalZ <= regionMinZ
                && roofLocalX + width > regionMaxX
                && roofLocalZ + depth > regionMaxZ;
    }
}
