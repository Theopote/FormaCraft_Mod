package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.PlannedOccupancy;
import com.formacraft.common.generation.component.util.WalkabilityGraph;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.style.ExplicitDesignPolicy;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.List;
import java.util.Map;

/** Local crossing of an authored thin opening. No claim about routes beyond its two landings. */
final class EntranceAccessAudit {
    enum Status { OPEN, BLOCKED, UNKNOWN }
    record Crossing(Status status, Vec3i position) {}
    private static final Vec3i ZERO = new Vec3i(0, 0, 0);

    static void report(List<Component> parts, Map<String, Slot> slots, PlannedOccupancy occupancy) {
        for (var c : parts) {
            if (!"ENTRANCE".equalsIgnoreCase(c.componentType()) || c.relativePosition() == null
                    || c.dimensions() == null || ExplicitDesignPolicy.entranceDisabled(c)
                    || c.params() != null && Boolean.TRUE.equals(c.params().get("compiler_internal_portal"))) continue;
            var slot = c.slotId() == null ? null : slots.get(c.slotId());
            Crossing result = inspect(c, slot == null || slot.anchor() == null ? ZERO : slot.anchor(), occupancy);
            if (result.status() != Status.BLOCKED) continue;
            var pos = result.position();
            AssemblyCompileDiagnostics.addSoftWarning("ENTRANCE_CROSSING_BLOCKED",
                    "入口及两侧未找到可穿行的两格净空，请检查地板、门楣与相邻构件。检查点（方案坐标）"
                            + pos.x() + ", " + pos.y() + ", " + pos.z(),
                    "ENTRANCE", ComponentPlanTypes.paramIdentity(c));
        }
    }

    static Crossing inspect(Component c, Vec3i offset, PlannedOccupancy occ) {
        var size = c.dimensions();
        int span = Math.max(size.width(), size.depth());
        if (Math.min(size.width(), size.depth()) != 1 || span < 2 || span > 512)
            return new Crossing(Status.UNKNOWN, null);
        boolean alongX = size.depth() == 1;
        var corner = ComponentFootprintUtil.resolveLegacyCornerOrigin(c);
        int y = corner.y() + offset.y() - 1;
        Crossing blocked = null;
        boolean unknown = false;
        for (int i = 0; i < span; i++) {
            int x = corner.x() + offset.x() + (alongX ? i : 0);
            int z = corner.z() + offset.z() + (alongX ? 0 : i);
            var floor = new Vec3i(x, y, z);
            Status at = landing(occ, floor);
            if (at == Status.UNKNOWN) {
                unknown = true;
                continue;
            }
            if (at == Status.BLOCKED) {
                if (blocked == null) blocked = new Crossing(at, floor);
                continue;
            }
            Status left = side(occ, floor, alongX ? 0 : -1, alongX ? -1 : 0);
            Status right = side(occ, floor, alongX ? 0 : 1, alongX ? 1 : 0);
            if (left == Status.BLOCKED || right == Status.BLOCKED) {
                blocked = new Crossing(Status.BLOCKED, floor);
            } else if (left == Status.OPEN && right == Status.OPEN) {
                return new Crossing(Status.OPEN, floor);
            } else unknown = true;
        }
        return unknown ? new Crossing(Status.UNKNOWN, null) : blocked;
    }

    private static Status landing(PlannedOccupancy occ, Vec3i floor) {
        for (int dy = 1; dy <= 2; dy++) {
            var profile = occ.profileAt(floor.x(), floor.y() + dy, floor.z());
            if (profile == PlannedOccupancy.CollisionProfile.CLOSED_DOOR) return Status.UNKNOWN;
            if (profile.blocksBody()) return Status.BLOCKED;
        }
        if (occ.profileAt(floor) == PlannedOccupancy.CollisionProfile.UNTOUCHED) return Status.UNKNOWN;
        return WalkabilityGraph.canStand(occ, floor) ? Status.OPEN : Status.BLOCKED;
    }

    private static Status side(PlannedOccupancy occ, Vec3i floor, int dx, int dz) {
        var neighbor = new Vec3i(floor.x()+dx, floor.y(), floor.z()+dz);
        for (int dy = -1; dy <= 1; dy++) {
            var step = new Vec3i(neighbor.x(), neighbor.y()+dy, neighbor.z());
            if (WalkabilityGraph.canTraverse(occ, floor, step)) return Status.OPEN;
        }
        return landing(occ, neighbor) == Status.UNKNOWN ? Status.UNKNOWN : Status.BLOCKED;
    }
}
