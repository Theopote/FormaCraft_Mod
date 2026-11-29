package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Unified coordinate contract for roof binding, openings, and clip
 * (Phase 02.4.2.1 Task A1).
 * <p>
 * Spaces:
 * <ul>
 *   <li>{@link Space#HOST_LOCAL} — mass domain / exposed top / region pack2</li>
 *   <li>{@link Space#ROOF_LOCAL} — generator output before slot shift; masks relative to roof origin</li>
 *   <li>{@link Space#SLOT_LOCAL} — component frame before world shift (same as roof-local for emit)</li>
 *   <li>{@link Space#PLAN} — building occupancy / ProtectedVoidIndex pack3 ({@code slot + hostMinCorner + hostLocal})</li>
 *   <li>{@link Space#WORLD} — Minecraft construction after globalAnchor</li>
 * </ul>
 * Classification: GEOMETRY.
 */
public final class RoofCoordinateContract {
    private RoofCoordinateContract() {}

    public enum Space {
        HOST_LOCAL,
        ROOF_LOCAL,
        SLOT_LOCAL,
        PLAN,
        WORLD
    }

    /** Tagged pack2 mask — never reuse an untagged long set across spaces. */
    public record Pack2Mask(Space space, Set<Long> cells) {
        public Pack2Mask {
            space = space == null ? Space.HOST_LOCAL : space;
            cells = cells == null ? Set.of() : Set.copyOf(cells);
        }

        public static Pack2Mask empty(Space space) {
            return new Pack2Mask(space, Set.of());
        }

        public boolean isEmpty() {
            return cells.isEmpty();
        }
    }

    /**
     * Host min-corner in the component / slot-local frame (never raw CENTER relativePosition).
     * Prefer {@link BuildingGeometryContext.Entry#originMinCorner()}, else
     * {@link ComponentFootprintUtil#resolveMinCornerOrigin(Component)}.
     */
    public static Vec3i hostOrigin(String hostId, Component hostComponent) {
        if (hostId != null && !hostId.isBlank()) {
            BuildingGeometryContext.Entry entry = BuildingGeometryContext.get(hostId.trim());
            if (entry != null && entry.originMinCorner() != null) {
                return entry.originMinCorner();
            }
        }
        if (hostComponent != null) {
            Vec3i min = ComponentFootprintUtil.resolveMinCornerOrigin(hostComponent);
            if (min != null) return min;
        }
        return new Vec3i(0, 0, 0);
    }

    /** Slot anchor for a host (or zero). */
    public static Vec3i slotAnchor(Component hostComponent, Map<String, Slot> slotMap) {
        if (hostComponent == null) return new Vec3i(0, 0, 0);
        return ComponentFootprintUtil.slotAnchorOrZero(
                slotMap, ComponentFootprintUtil.authoredSlotId(hostComponent));
    }

    /**
     * Plan-space origin of host-local (0,0,0): {@code slot + hostMinCorner}.
     * Matches {@link SpatialDomainQuery#originPlan(Component, Vec3i)}.
     */
    public static Vec3i planOrigin(String hostId, Component hostComponent, Map<String, Slot> slotMap) {
        Vec3i hostMin = hostOrigin(hostId, hostComponent);
        Vec3i slot = slotAnchor(hostComponent, slotMap);
        return new Vec3i(slot.x() + hostMin.x(), slot.y() + hostMin.y(), slot.z() + hostMin.z());
    }

    public static Vec3i planOrigin(Vec3i hostMinCorner, Vec3i slotAnchor) {
        Vec3i h = hostMinCorner == null ? new Vec3i(0, 0, 0) : hostMinCorner;
        Vec3i s = slotAnchor == null ? new Vec3i(0, 0, 0) : slotAnchor;
        return new Vec3i(s.x() + h.x(), s.y() + h.y(), s.z() + h.z());
    }

    /** Roof relativePosition (plan frame) → host-local. */
    public static Vec3i hostLocalOfPlan(Vec3i plan, Vec3i hostOrigin) {
        if (plan == null) return new Vec3i(0, 0, 0);
        Vec3i o = hostOrigin == null ? new Vec3i(0, 0, 0) : hostOrigin;
        return new Vec3i(plan.x() - o.x(), plan.y() - o.y(), plan.z() - o.z());
    }

    /**
     * Roof pose in plan/slot-local frame → host-local.
     * When the roof shares the host slot, plan XZ equals slot-local = hostMin + hostLocal,
     * so subtract hostMin only (slot cancels). Prefer this for bindRegion pose matching.
     */
    public static Vec3i hostLocalOfRoofPose(Vec3i roofPlanPose, Vec3i hostMinCorner) {
        return hostLocalOfPlan(roofPlanPose, hostMinCorner);
    }

    public static Vec3i planOfHostLocal(int lx, int ly, int lz, Vec3i hostOrigin) {
        Vec3i o = hostOrigin == null ? new Vec3i(0, 0, 0) : hostOrigin;
        return new Vec3i(lx + o.x(), ly + o.y(), lz + o.z());
    }

    /**
     * Convert plan-space pack3 XZ to host-local pack2 using full plan origin
     * ({@code slot + hostMinCorner}).
     */
    public static long planKeyToHostLocalPack2(long planKey, Vec3i planOrigin) {
        int px = MassBooleanComposition.unpack3X(planKey);
        int pz = MassBooleanComposition.unpack3Z(planKey);
        Vec3i o = planOrigin == null ? new Vec3i(0, 0, 0) : planOrigin;
        int lx = px - o.x();
        int lz = pz - o.z();
        if (!MassBooleanComposition.inPackRange2(lx, lz)) return Long.MIN_VALUE;
        return MassBooleanComposition.pack2(lx, lz);
    }

    /** Translate host-local pack2 set into roof-local (subtract roof host-local origin). */
    public static Set<Long> hostLocalToRoofLocal(Set<Long> hostLocal, int roofHostLocalX, int roofHostLocalZ) {
        if (hostLocal == null || hostLocal.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>(hostLocal.size());
        for (long k : hostLocal) {
            int x = MassBooleanComposition.unpackX(k) - roofHostLocalX;
            int z = MassBooleanComposition.unpackZ(k) - roofHostLocalZ;
            if (!MassBooleanComposition.inPackRange2(x, z)) continue;
            out.add(MassBooleanComposition.pack2(x, z));
        }
        return out;
    }

    /** Exact set translation by Δx/Δz (regression helper for non-zero host/slot/negative). */
    public static Set<Long> translatePack2(Set<Long> cells, int dx, int dz) {
        if (cells == null || cells.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>(cells.size());
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k) + dx;
            int z = MassBooleanComposition.unpackZ(k) + dz;
            if (!MassBooleanComposition.inPackRange2(x, z)) continue;
            out.add(MassBooleanComposition.pack2(x, z));
        }
        return out;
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

    /** True when roof host-local AABB intersects the region footprint. */
    public static boolean projectionOverlapsRegion(
            int ox, int oz, int w, int d, RoofExposedSurface.Region r
    ) {
        if (r == null || r.cells().isEmpty()) return false;
        for (long k : r.cells()) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            if (x >= ox && x < ox + w && z >= oz && z < oz + d) return true;
        }
        return false;
    }

    /**
     * Elevation match: roof host-local Y equals region top solid, or one above it.
     * Authored plans seat eaves on the solid ({@code elev}) or on the plane above
     * a thin deck ({@code elev+1}); both are geometrically valid attachment.
     */
    public static boolean elevationMatches(int roofHostLocalY, RoofExposedSurface.Region r) {
        if (r == null) return false;
        int elev = r.attachBaseY();
        return roofHostLocalY == elev || roofHostLocalY == elev + 1;
    }
}
