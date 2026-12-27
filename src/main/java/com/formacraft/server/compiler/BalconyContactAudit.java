package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.PlannedOccupancy;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.List;
import java.util.Map;

/** Local contact in the final plan only. A contact does not prove a load path to ground. */
final class BalconyContactAudit {
    private BalconyContactAudit() {}

    static void report(List<Component> components, Map<String, Slot> slots, PlannedOccupancy occupancy) {
        for (var part : components) {
            boolean canopy = "ENTRANCE_CANOPY".equalsIgnoreCase(part.componentType());
            if ((!canopy && !"BALCONY".equalsIgnoreCase(part.componentType())) || part.dimensions() == null
                    || part.relativePosition() == null || part.params() == null) continue;
            Object host = part.params().getOrDefault("host_id", part.params().get("hostId"));
            if (host == null || host.toString().isBlank()) continue;
            var slot = part.slotId() == null ? null : slots.get(part.slotId());
            var offset = slot == null || slot.anchor() == null ? new Vec3i(0,0,0) : slot.anchor();
            var origin = ComponentFootprintUtil.resolveLegacyCornerOrigin(part);
            int x0 = origin.x() + offset.x(), y = origin.y() + offset.y(), z0 = origin.z() + offset.z();
            if (canopy) y += Math.max(0, part.dimensions().height()-1);
            int width = part.dimensions().width(), depth = part.dimensions().depth();
            if (width <= 0 || depth <= 0) continue;
            boolean deck = false, connected = false;
            for (int i = 0; i < width && !connected; i++) {
                for (int k = 0; k < depth && !connected; k++) {
                    int x = x0 + i, z = z0 + k;
                    if (!occupancy.isSolid(x,y,z)) continue;
                    deck = true;
                    // Side attachment, post below, or a hanger above the deck / railing.
                    connected = contact(occupancy,x,y-1,z)
                            || i == 0 && contact(occupancy,x-1,y,z)
                            || i == width-1 && contact(occupancy,x+1,y,z)
                            || k == 0 && contact(occupancy,x,y,z-1)
                            || k == depth-1 && contact(occupancy,x,y,z+1);
                    if (!connected && contact(occupancy,x,y+1,z)) {
                        boolean rail = !canopy && part.dimensions().height() >= 2
                                && (i == 0 || k == 0 || i == width-1 || k == depth-1);
                        connected = !rail || contact(occupancy,x,y+2,z);
                    }
                }
            }
            if (deck && !connected) {
                AssemblyCompileDiagnostics.addSoftWarning(canopy ? "CANOPY_NO_PLAN_CONTACT" : "BALCONY_NO_PLAN_CONTACT",
                        (canopy ? "入口雨棚" : "阳台板") + "在方案中未找到侧向连接、柱托或吊挂，请核对主体 " + host
                                + " 及构件位置（" + x0 + ", " + y + ", " + z0 + "）。",
                        part.componentType(), ComponentPlanTypes.paramIdentity(part));
            }
        }
    }

    private static boolean contact(PlannedOccupancy occupancy, int x, int y, int z) {
        return occupancy.isSolid(x,y,z) || occupancy.profileAt(x,y,z) == PlannedOccupancy.CollisionProfile.FENCE;
    }
}
