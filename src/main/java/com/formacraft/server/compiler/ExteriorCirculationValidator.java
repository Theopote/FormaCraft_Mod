package com.formacraft.server.compiler;

import com.formacraft.common.compiler.postprocess.PostProcessContext.BuildingVolume;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import com.formacraft.server.assembly.AssemblyCirculationConstraints.Flight;
import net.minecraft.util.math.BlockPos;
import java.util.*;
import java.util.Locale;

/** Checks circulation writes against the shell already emitted, in plan coordinates. */
final class ExteriorCirculationValidator {
    /**
     * @param ownerComponentId prior writer {@code component_id}, when occupancy is known
     * @param ownerComponentType prior writer component type
     * @param ownerHostId prior writer {@code host_id}
     * @param writerType occupancy ledger writer type
     * @param targetBlock resolved prior block id
     * @param denyReason short machine-readable cause (e.g. unauthorized_solid)
     */
    record Collision(BlockPos position, String role, String ownerComponentId, String ownerComponentType,
                     String ownerHostId, String writerType, String targetBlock, String denyReason) {
        Collision(BlockPos position, String role) {
            this(position, role, null, null, null, null, null, "unauthorized_solid");
        }
        String attribution() {
            return "owner=" + Objects.toString(ownerComponentId, "?")
                    + " type=" + Objects.toString(ownerComponentType, "?")
                    + " host=" + Objects.toString(ownerHostId, "?")
                    + " writer=" + Objects.toString(writerType, "?")
                    + " block=" + Objects.toString(targetBlock, "?")
                    + " reason=" + Objects.toString(denyReason, "?");
        }
    }

    static Optional<Collision> findCollision(List<BlockPatch> shell, List<Flight> flights,
                                             List<BuildingVolume> volumes) {
        return findCollision(shell, flights, volumes, Set.of(), false, null);
    }

    static Optional<Collision> findCollision(List<BlockPatch> shell, List<Flight> flights,
                                             List<BuildingVolume> volumes, Set<BlockPos> connectorAccess) {
        return findCollision(shell, flights, volumes, connectorAccess, false, null);
    }

    static Optional<Collision> findCollision(List<BlockPatch> shell, List<Flight> flights,
                                             List<BuildingVolume> volumes, Set<BlockPos> connectorAccess,
                                             boolean rejectInteriorSolids) {
        return findCollision(shell, flights, volumes, connectorAccess, rejectInteriorSolids, null);
    }

    /**
     * @param rejectInteriorSolids when true (exterior stairs), collide with any solid prior patch
     *        in tread/clearance cells — including eaves, rails, and annexes outside host volumes.
     *        Building volumes only gate interior-flight surface heuristics, not exterior obstacles.
     *        when false (interior stairs), keep surface-oriented checks so host floor openings
     *        can still be cut without treating every interior cell as an exterior wall.
     * @param occupancy optional ledger used only for conflict attribution (never grants access)
     */
    static Optional<Collision> findCollision(List<BlockPatch> shell, List<Flight> flights,
                                             List<BuildingVolume> volumes, Set<BlockPos> connectorAccess,
                                             boolean rejectInteriorSolids, PatchOccupancyIndex occupancy) {
        // Empty volumes may skip interior surface heuristics, but exterior flights must still
        // collide with solids already present in the shell / occupancy ledger.
        if (flights.isEmpty()) return Optional.empty();
        if (!rejectInteriorSolids && volumes.isEmpty()) return Optional.empty();
        var relevant = new LinkedHashMap<BlockPos, String>();
        for (var flight : flights) {
            for (var pos : flight.occupied()) relevant.put(pos, "tread/support");
            for (var pos : flight.clearance()) relevant.put(pos, "clearance");
        }
        var finalShell = new HashMap<BlockPos, BlockPatch>();
        for (var patch : shell) {
            if (patch == null) continue;
            var pos = new BlockPos(patch.dx(), patch.dy(), patch.dz());
            if (relevant.containsKey(pos)) finalShell.put(pos, patch);
        }
        for (var entry : relevant.entrySet()) {
            BlockPos p = entry.getKey();
            if (connectorAccess.contains(p)) continue;
            if (!rejectInteriorSolids) {
                // Interior flights: only shell surfaces inside host volumes.
                if (!contains(p, volumes)) continue;
                boolean deepInterior = contains(p.east(), volumes) && contains(p.west(), volumes)
                        && contains(p.north(), volumes) && contains(p.south(), volumes);
                if (deepInterior) continue;
                // Clearance may open floor/ceiling bands at the envelope edge (transition headroom).
                if ("clearance".equals(entry.getValue())
                        && (!contains(p.up(), volumes) || !contains(p.down(), volumes))) {
                    continue;
                }
            }
            var patch = finalShell.get(p);
            if (patch == null) continue; // Authored doorway or other absent surface.
            var state = BlockPatchTargetResolver.resolve(patch);
            if (state == null || state.isAir()) continue;
            if (occupancy != null) {
                var placed = occupancy.placeAt(p);
                if (placed != null && placed.owner() != null) {
                    String pt = placed.owner().componentType();
                    if ("FENCE_OR_WALL".equalsIgnoreCase(pt) || "FENCE".equalsIgnoreCase(pt)) {
                        continue; // Stair arrival may open a gap in a terrace/podium parapet.
                    }
                    // Grand stair arriving flush onto the top edge (maxY-1 inclusive) of its host podium.
                    var ownerBounds = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(placed.owner());
                    if (ownerBounds != null && p.getY() >= ownerBounds.maxY() - 1
                            && ("MASS_MAIN".equalsIgnoreCase(pt) || "FOUNDATION".equalsIgnoreCase(pt))) {
                        continue;
                    }
                }
            }
            return Optional.of(attribute(p, entry.getValue(), patch, occupancy));
        }
        return Optional.empty();
    }

    private static Collision attribute(BlockPos p, String role, BlockPatch patch, PatchOccupancyIndex occupancy) {
        String block = patch == null ? null : patch.targetBlock();
        String ownerId = null, ownerType = null, ownerHost = null, writer = null;
        if (occupancy != null) {
            var placed = occupancy.placeAt(p);
            if (placed != null) {
                writer = placed.writerType();
                if (block == null) block = placed.targetBlock();
                if (placed.owner() != null) {
                    ownerType = placed.owner().componentType();
                    if (placed.owner().params() != null) {
                        Object id = placed.owner().params().get("component_id");
                        Object host = placed.owner().params().get("host_id");
                        ownerId = id == null ? null : String.valueOf(id);
                        ownerHost = host == null ? null : String.valueOf(host);
                    }
                }
            }
        }
        return new Collision(p, role, ownerId, ownerType, ownerHost, writer, block, "unauthorized_solid");
    }

    /** Only the last step/landing may open a connection into a corridor body. */
    static Set<BlockPos> connectorAccess(Component stair, List<Component> components, Map<String, Slot> slots,
                                         BlockPos offset, PatchOccupancyIndex occupancy) {
        if (stair.params() == null
                || !com.formacraft.server.generation.component.impl.StraightStairComponentGenerator.accepts(stair)
                || !(stair.params().get("from") instanceof Map<?, ?> from)
                || !(stair.params().get("to") instanceof Map<?, ?> to)) return Set.of();
        if (!Boolean.TRUE.equals(stair.params().get("exterior")))
            return interiorFoundationAccess(stair,components,slots,offset,occupancy,from,to);
        int dx = Integer.signum(number(to.get("x"))-number(from.get("x")));
        int dz = Integer.signum(number(to.get("z"))-number(from.get("z")));
        int width = number(stair.params().getOrDefault("width", 3));
        int landing = number(stair.params().getOrDefault("landing_length", 1));
        // +1 covers upward-transition floor-band carve beyond authored clearHeight at
        // door/roof/platform neighborhoods only (not a full mid-run wall grant).
        int clear = number(stair.params().getOrDefault("clearHeight",
                stair.params().getOrDefault("clear_h", 2))) + 1;
        var rp = stair.relativePosition();
        var result = new HashSet<BlockPos>();
        // The first exterior tread may replace a flat public paving surface.
        // This does not authorize a flight through a courtyard wall or building.
        int run = Math.max(Math.abs(number(to.get("x"))-number(from.get("x"))),
                Math.abs(number(to.get("z"))-number(from.get("z"))));
        int rise = number(to.get("y"))-number(from.get("y"));
        for (int startStep=0;startStep<=run;startStep++) {
            if (Math.abs(Math.round(rise*(startStep/(double)Math.max(1,run)))) > 1) break;
            for (int side=-width/2;side<width-width/2;side++) for (int y=-1;y<=0;y++) {
            var pos = new BlockPos(offset.getX()+rp.x()+number(from.get("x"))+dx*startStep+(dz != 0 ? side : 0),
                    offset.getY()+rp.y()+number(from.get("y"))+y,
                    offset.getZ()+rp.z()+number(from.get("z"))+dz*startStep+(dx != 0 ? side : 0));
            var previous = occupancy.placeAt(pos);
            if (previous != null && previous.owner() != null && previous.owner().dimensions() != null
                    && previous.owner().dimensions().height() == 1
                    && Set.of("COURTYARD","COURTYARD_SPACE","PATH","ROAD","PAVING","PLAZA","TERRACE","BALCONY").contains(previous.writerType()))
                result.add(pos);
            if (previous != null && "FOUNDATION".equals(previous.writerType()) && previous.owner()!=null && y==-1) {
                var fb=ComponentFootprintUtil.bounds(previous.owner());
                var fs=slots.get(previous.owner().slotId()); var fa=fs==null?null:fs.anchor();
                int fy=fa==null?0:fa.y();
                if(fb!=null && fb.maxY()+fy==pos.getY()+1) result.add(pos);
            }
        }
        }
        Object stairBuilding = stair.params().get("building_id");
        if (stairBuilding == null) stairBuilding = stair.params().get("host_id");
        // Courtyard approach flights sometimes only author target_host_id.
        if (stairBuilding == null) stairBuilding = stair.params().get("target_host_id");
        // Source doorway: stair_connection link, or spatial when the low landing sits on/next to
        // an authored ENTRANCE on the stair host (fixtures often omit stair_connection).
        BlockPos fromLanding = new BlockPos(
                offset.getX() + rp.x() + number(from.get("x")),
                offset.getY() + rp.y() + number(from.get("y")),
                offset.getZ() + rp.z() + number(from.get("z")));
        Object sourceHost = stair.params().get("host_id");
        for (var door : components) {
            if (!"ENTRANCE".equals(door.componentType()) || door.params() == null) continue;
            Object doorHost = door.params().get("host_id");
            boolean linked = Objects.equals(stair.params().get("component_id"), door.params().get("stair_connection"))
                    && Objects.equals(sourceHost, doorHost);
            var db = ComponentFootprintUtil.bounds(door);
            var ds = slots.get(door.slotId());
            var da = ds == null ? null : ds.anchor();
            int ox = da == null ? 0 : da.x(), oy = da == null ? 0 : da.y(), oz = da == null ? 0 : da.z();
            if (db == null) continue;
            // ±1 cell: exclusive door max often sits one cell shy of the exterior tread.
            boolean spatial = !linked
                    && Objects.equals(sourceHost, doorHost)
                    && fromLanding.getX() >= db.minX() + ox - 1 && fromLanding.getX() < db.maxX() + ox + 1
                    && fromLanding.getZ() >= db.minZ() + oz - 1 && fromLanding.getZ() < db.maxZ() + oz + 1
                    && fromLanding.getY() >= db.minY() + oy - 1 && fromLanding.getY() < db.maxY() + oy + 1;
            if (!linked && !spatial) continue;
            int doorClear = Math.max(clear, Math.max(1, db.maxY() - db.minY()));
            // Source portal + the first few outbound steps: linked doors often occupy one cell
            // of depth that the rising tread band immediately crosses.
            int portalReach = linked ? Math.min(run, Math.max(2, landing + 1)) : 0;
            for (int step = 0; step <= portalReach; step++) {
                int stepY = number(from.get("y"))
                        + (int) Math.round(rise * (Math.min(run, step) / (double) Math.max(1, run)));
                for (int side = -width / 2; side < width - width / 2; side++) {
                    for (int y = -1; y <= doorClear; y++) {
                        var pos = new BlockPos(
                                offset.getX() + rp.x() + number(from.get("x")) + dx * step + (dz != 0 ? side : 0),
                                offset.getY() + rp.y() + stepY + y,
                                offset.getZ() + rp.z() + number(from.get("z")) + dz * step + (dx != 0 ? side : 0));
                        var previous = occupancy.placeAt(pos);
                        if (previous == null || previous.owner() == null || previous.owner().params() == null) continue;
                        boolean inPortalBand = pos.getX() >= db.minX() + ox - 1
                                && pos.getX() < db.maxX() + ox + 1
                                && pos.getZ() >= db.minZ() + oz - 1
                                && pos.getZ() < db.maxZ() + oz + 1
                                && pos.getY() >= db.minY() + oy - 1
                                && pos.getY() < db.maxY() + oy + clear;
                        // Linked flights may meet the door volume one step outside its AABB.
                        boolean nearLinkedDoor = linked && step <= portalReach
                                && pos.getX() >= db.minX() + ox - 1 - Math.abs(dx)
                                && pos.getX() < db.maxX() + ox + 1 + Math.abs(dx)
                                && pos.getZ() >= db.minZ() + oz - 1 - Math.abs(dz)
                                && pos.getZ() < db.maxZ() + oz + 1 + Math.abs(dz)
                                && pos.getY() >= db.minY() + oy - 1
                                && pos.getY() < db.maxY() + oy + clear;
                        boolean hostOwned = Objects.equals(doorHost, previous.owner().params().get("host_id"))
                                || Objects.equals(doorHost, previous.owner().params().get("component_id"));
                        if (!hostOwned || (!inPortalBand && !nearLinkedDoor)) continue;
                        if (y == -1 && "FOUNDATION".equals(previous.writerType())) {
                            result.add(pos);
                            continue;
                        }
                        // Step 0 may open host shell at the doorway. Outbound steps only meet the
                        // door volume itself — never mid-run foreign/host walls beyond the portal.
                        if (step == 0 && (isHostShellWriter(previous.writerType())
                                || "ENTRANCE".equals(previous.writerType()))) {
                            result.add(pos);
                        } else if (step > 0 && "ENTRANCE".equals(previous.writerType())) {
                            result.add(pos);
                        }
                    }
                }
            }
        }
        // Optional eaves outside another building's core yield to an explicit
        // flight. Its core roof and walls retain the existing collision rules.
        for (int sample=0;sample<=run+(landing>1?landing:0);sample++) {
            int stepY = number(from.get("y"))+(int)Math.round(rise*(Math.min(run,sample)/(double)Math.max(1,run)));
            for (int side=-width/2;side<width-width/2;side++) for (int y=-1;y<=clear;y++) {
                var pos = new BlockPos(offset.getX()+rp.x()+number(from.get("x"))+dx*sample+(dz!=0?side:0),
                        offset.getY()+rp.y()+stepY+y,
                        offset.getZ()+rp.z()+number(from.get("z"))+dz*sample+(dx!=0?side:0));
                var previous = occupancy.placeAt(pos);
                if (previous == null || previous.owner() == null || previous.owner().params() == null) continue;
                if ("ROOF".equals(previous.writerType())) {
                    Object hostId = previous.owner().params().get("host_id");
                    var host = components.stream().filter(c -> c.params()!=null && hostId!=null
                            && hostId.equals(c.params().get("component_id"))).findFirst();
                    if (host.isEmpty()) continue;
                    var core = ComponentFootprintUtil.bounds(host.get());
                    var hostSlot = slots.get(host.get().slotId());
                    var ha = hostSlot == null ? null : hostSlot.anchor();
                    int hx=ha==null?0:ha.x(), hz=ha==null?0:ha.z();
                    if (core!=null && (pos.getX()<core.minX()+hx || pos.getX()>=core.maxX()+hx
                            || pos.getZ()<core.minZ()+hz || pos.getZ()>=core.maxZ()+hz)) result.add(pos);
                    continue;
                }
                // Raised landings rest treads on host/target foundation pads and must clear
                // headroom through pad overhang that sits in the flight envelope.
                if ("FOUNDATION".equals(previous.writerType())) {
                    Object foundationHost = previous.owner().params().get("host_id");
                    boolean stairFoundation = Objects.equals(foundationHost, stairBuilding)
                            || Objects.equals(foundationHost, sourceHost)
                            || Objects.equals(foundationHost, stair.params().get("target_host_id"));
                    if (stairFoundation) result.add(pos);
                    continue;
                }
                // Compound wing decks / rails that drift into an exterior approach are optional
                // surfaces (same policy as eaves outside a roof core). Same-host elevated terraces
                // keep the flat-approach height==1 rule above — only foreign authored decks yield.
                Object deckHost = previous.owner().params().get("host_id");
                Object deckBuilding = previous.owner().params().get("building_id");
                boolean authoredForeignDeck = (deckHost != null || deckBuilding != null)
                        && (stairBuilding == null
                            || (!Objects.equals(deckHost, stairBuilding)
                                && !Objects.equals(deckBuilding, stairBuilding)
                                && !Objects.equals(deckHost, stair.params().get("target_host_id"))
                                && !Objects.equals(deckBuilding, stair.params().get("target_host_id"))));
                if (authoredForeignDeck && Set.of("TERRACE", "BALCONY").contains(previous.writerType())) {
                    result.add(pos);
                    continue;
                }
                if (authoredForeignDeck && "MASS_SECONDARY".equals(previous.writerType())
                        && com.formacraft.common.generation.component.util.PlateRoleCatalog.TERRACE_TOKENS
                        .contains(String.valueOf(previous.owner().params().get("plate_role")))) {
                    result.add(pos);
                    continue;
                }
                if ("DECOR_DETAIL".equals(previous.writerType()) && looksRailingFeature(previous.owner())
                        && authoredForeignDeck) {
                    result.add(pos);
                }
            }
        }
        // Destination doorway: foundation footing, portal cells, and a bounded landing
        // intrusion into the target host (not mid-run foreign mass).
        // Link via stair_connection, or spatially when the `to` landing sits in an
        // authored ENTRANCE on the stair host / target_host (fixture may omit the link).
        Object destHost = stair.params().get("target_host_id");
        if (destHost == null) destHost = stair.params().get("host_id");
        BlockPos toLanding = new BlockPos(
                offset.getX() + rp.x() + number(to.get("x")),
                offset.getY() + rp.y() + number(to.get("y")),
                offset.getZ() + rp.z() + number(to.get("z")));
        for (var door : components) {
            if (!"ENTRANCE".equals(door.componentType()) || door.params() == null) continue;
            Object doorHost = door.params().get("host_id");
            boolean linked = Objects.equals(stair.params().get("component_id"), door.params().get("stair_connection"))
                    && (Objects.equals(stair.params().get("target_host_id"), doorHost)
                    || (stair.params().get("target_host_id") == null && Objects.equals(destHost, doorHost)));
            var db = ComponentFootprintUtil.bounds(door);
            var ds = slots.get(door.slotId());
            var da = ds == null ? null : ds.anchor();
            int ox = da == null ? 0 : da.x(), oy = da == null ? 0 : da.y(), oz = da == null ? 0 : da.z();
            if (db == null) continue;
            // ±1: exclusive door max often sits one cell shy of the exterior landing tread.
            boolean spatial = !linked
                    && Objects.equals(destHost, doorHost)
                    && toLanding.getX() >= db.minX() + ox - 1 && toLanding.getX() < db.maxX() + ox + 1
                    && toLanding.getZ() >= db.minZ() + oz - 1 && toLanding.getZ() < db.maxZ() + oz + 1
                    && toLanding.getY() >= db.minY() + oy - 1 && toLanding.getY() < db.maxY() + oy + 1;
            if (!linked && !spatial) continue;
            int doorClear = Math.max(clear, Math.max(1, db.maxY() - db.minY()));
            // landing_length defaults to 1 — always allow that one-cell portal/outward band.
            for (int step = 0; step <= Math.max(0, landing); step++) {
                for (int side = -width / 2; side < width - width / 2; side++) {
                    for (int y = -1; y <= doorClear; y++) {
                        var pos = new BlockPos(offset.getX() + rp.x() + number(to.get("x")) + dx * step + (dz != 0 ? side : 0),
                                offset.getY() + rp.y() + number(to.get("y")) + y,
                                offset.getZ() + rp.z() + number(to.get("z")) + dz * step + (dx != 0 ? side : 0));
                        var previous = occupancy.placeAt(pos);
                        if (previous == null || previous.owner() == null || previous.owner().params() == null) continue;
                        // +1 on exclusive max: door width often equals stair width and the edge
                        // lane (x == maxX) is the facade cell the landing must clear.
                        boolean inPortalBand = pos.getX() >= db.minX() + ox - Math.abs(dx) * landing - 1
                                && pos.getX() < db.maxX() + ox + Math.abs(dx) * landing + 1
                                && pos.getZ() >= db.minZ() + oz - Math.abs(dz) * landing - 1
                                && pos.getZ() < db.maxZ() + oz + Math.abs(dz) * landing + 1;
                        boolean hostOwned = Objects.equals(doorHost, previous.owner().params().get("host_id"))
                                || Objects.equals(doorHost, previous.owner().params().get("component_id"));
                        if (!hostOwned) continue;
                        if (y == -1 && "FOUNDATION".equals(previous.writerType()) && inPortalBand) {
                            result.add(pos);
                            continue;
                        }
                        // Portal + short inward landing may meet the destination host shell.
                        // Inferred FACADE_WINDOWS often own the face cells before the stair emits.
                        if (inPortalBand || isHostShellWriter(previous.writerType())) {
                            if (pos.getY() >= db.minY() + oy - 1 && pos.getY() < db.maxY() + oy + clear) {
                                result.add(pos);
                            }
                        }
                    }
                }
            }
        }
        for (Component connector : components) {
            if (connector.params() == null) continue;
            boolean enclosure = "DECOR_DETAIL".equals(connector.componentType())
                    && Boolean.TRUE.equals(connector.params().get("corridor_enclosure"));
            Object platformHost = connector.params().get("host_id");
            boolean platformRole = com.formacraft.common.generation.component.util.PlateRoleCatalog.TERRACE_TOKENS
                    .contains(String.valueOf(connector.params().get("plate_role")))
                    || "gallery".equals(connector.params().get("plate_role"))
                    || Set.of("TERRACE","BALCONY").contains(connector.componentType());
            boolean bridgeEndpoint = "plate".equals(connector.params().get("extrude_mode"))
                    && com.formacraft.common.generation.component.util.HostedPlateOccupancy.isBridgePlate(connector.params())
                    && stairBuilding != null
                    && (stairBuilding.equals(connector.params().get("host_id"))
                        || stairBuilding.equals(connector.params().get("target_host_id")));
            boolean ownPlatform = (platformRole && platformHost != null && (platformHost.equals(stairBuilding)
                    || platformHost.equals(stair.params().get("target_host_id"))))
                    || bridgeEndpoint;
            if (!Set.of("MASS_SECONDARY","TERRACE","BALCONY").contains(connector.componentType()) && !enclosure) continue;
            if (enclosure) {
                boolean joinsBuilding = false;
                for (var bridge : components) {
                    if (bridge.params() == null || !"plate".equals(bridge.params().get("extrude_mode"))
                            || !com.formacraft.common.generation.component.util.HostedPlateOccupancy.isBridgePlate(bridge.params())) continue;
                    Object owner = connector.params().get("host_id");
                    if (owner != null && owner.equals(bridge.params().get("host_id"))
                            && stairBuilding != null && stairBuilding.equals(bridge.params().get("target_host_id"))) {
                        var a = ComponentPlanCompiler.inSlotFrame(connector, bridge.slotId(), slots);
                        var cb = ComponentFootprintUtil.bounds(a);
                        var bb = ComponentFootprintUtil.bounds(bridge);
                        if (cb != null && bb != null && cb.minX() >= bb.minX() && cb.maxX() <= bb.maxX()
                                && cb.minZ() >= bb.minZ() && cb.maxZ() <= bb.maxZ()) joinsBuilding = true;
                    }
                }
                if (!joinsBuilding) continue;
            }
            if (!ownPlatform && "plate".equals(connector.params().get("extrude_mode"))
                    && (!com.formacraft.common.generation.component.util.HostedPlateOccupancy.isBridgePlate(connector.params())
                        || stairBuilding == null || !(stairBuilding.equals(connector.params().get("host_id"))
                            || stairBuilding.equals(connector.params().get("target_host_id"))))) continue;
            var bounds = ComponentFootprintUtil.bounds(connector);
            if (bounds == null) continue;
            Slot slot = slots.get(connector.slotId());
            var anchor = slot == null ? null : slot.anchor();
            int ox = anchor == null ? 0 : anchor.x(), oy = anchor == null ? 0 : anchor.y(), oz = anchor == null ? 0 : anchor.z();
            // Own decks often expand toward the approach (PlanIntentFidelityRepair). Sample the
            // full flight run so mid-run clearance against the stair's own terrace is authorized;
            // foreign partitions / PRIMITIVE eaves still require a different grant path.
            int stepMin = enclosure ? -clear : (ownPlatform ? -Math.max(run, 1) : -1);
            int stepMax = landing;
            for (int step = stepMin; step <= stepMax; step++) for (int side = -width/2; side < width-width/2; side++)
                for (int y = -1; y <= clear; y++) {
                    // Follow the rising flight — low-end landings sit at `from` Y, not `to` Y.
                    int fromSteps = step <= 0 ? Math.max(0, Math.min(run, run + step)) : run;
                    int stepY = number(from.get("y"))
                            + (int) Math.round(rise * (fromSteps / (double) Math.max(1, run)));
                    var pos = new BlockPos(offset.getX()+rp.x()+number(to.get("x"))+dx*step+(dz != 0 ? side : 0),
                            offset.getY()+rp.y()+stepY+y,
                            offset.getZ()+rp.z()+number(to.get("z"))+dz*step+(dx != 0 ? side : 0));
                    var previous = occupancy.placeAt(pos);
                    boolean railing = previous != null && "DECOR_DETAIL".equals(previous.writerType())
                            && previous.owner()!=null && previous.owner().params()!=null
                            && ("railing".equals(previous.owner().params().get("role"))
                                || looksRailingFeature(previous.owner()))
                            && (Objects.equals(connector.params().get("component_id"),
                                    previous.owner().params().get("attachment_host_id"))
                                || Objects.equals(connector.params().get("component_id"),
                                    previous.owner().params().get("host_id")));
                    if (ownPlatform && railing && pos.getX()>=bounds.minX()+ox-1 && pos.getX()<=bounds.maxX()+ox
                            && pos.getZ()>=bounds.minZ()+oz-1 && pos.getZ()<=bounds.maxZ()+oz
                            && pos.getY()>=bounds.minY()+oy && pos.getY()<bounds.maxY()+oy+clear) result.add(pos);
                    if (previous == null || previous.owner() == null) continue;
                    boolean inConnector = pos.getX() >= bounds.minX()+ox && pos.getX() < bounds.maxX()+ox
                            && pos.getY() >= bounds.minY()+oy-(ownPlatform ? 1 : 0)
                            && pos.getY() < bounds.maxY()+oy+(ownPlatform ? clear : 0)
                            && pos.getZ() >= bounds.minZ()+oz && pos.getZ() < bounds.maxZ()+oz;
                    boolean onOwnHost = ownPlatform && previous.owner().params() != null
                            && (platformHost.equals(previous.owner().params().get("component_id"))
                                || platformHost.equals(previous.owner().params().get("host_id")));
                    boolean sameConnector = previous.owner() == connector
                            || (previous.owner().params() != null && connector.params() != null
                                && Objects.equals(connector.params().get("component_id"),
                                        previous.owner().params().get("component_id")));
                    boolean hostedOnConnector = previous.owner().params() != null
                            && java.util.Objects.equals(connector.params().get("component_id"),
                                    previous.owner().params().get("host_id"));
                    boolean nearTerminal = step >= -1 && step <= landing;
                    // Full-run sample authorizes the stair's own deck / hosted attachments.
                    // Host shell (door/facade) stays terminal-only so mid-run approach walls
                    // are not blanketed — PRIMITIVE eaves still need a separate grant.
                    if (inConnector && (sameConnector || hostedOnConnector
                            || (onOwnHost && isHostShellWriter(previous.writerType())))) {
                        result.add(pos);
                    } else if (nearTerminal && onOwnHost && !inConnector
                            && isHostShellWriter(previous.writerType())) {
                        result.add(pos);
                    }
                }
        }
        return result;
    }

    private static Set<BlockPos> interiorFoundationAccess(Component stair,List<Component> components,Map<String,Slot> slots,
            BlockPos offset,PatchOccupancyIndex occupancy,Map<?,?> from,Map<?,?> to) {
        Object id=stair.params().get("host_id");
        var host=components.stream().filter(c->c.params()!=null && id!=null && id.equals(c.params().get("component_id"))).findFirst();
        if(host.isEmpty()) return Set.of();
        var hb=ComponentFootprintUtil.bounds(host.get());
        var hs=host.get().slotId()==null?null:slots.get(host.get().slotId()); var ha=hs==null?null:hs.anchor();
        int hx=ha==null?0:ha.x(),hy=ha==null?0:ha.y(),hz=ha==null?0:ha.z();
        if(hb==null) return Set.of();
        int dx=Integer.signum(number(to.get("x"))-number(from.get("x"))),dz=Integer.signum(number(to.get("z"))-number(from.get("z")));
        int run=Math.max(Math.abs(number(to.get("x"))-number(from.get("x"))),Math.abs(number(to.get("z"))-number(from.get("z"))));
        int rise=number(to.get("y"))-number(from.get("y"));
        int width=number(stair.params().getOrDefault("width",3));
        // Match StraightStairComponentGenerator: landing_length>1 emits a flat continuation past `to`.
        int landing=number(stair.params().getOrDefault("landing_length",1));
        int extent=run+(landing>1?landing:0);
        // +1 covers upward-transition floor-band carve beyond clearHeight.
        int clear=number(stair.params().getOrDefault("clearHeight",stair.params().getOrDefault("clear_h",2)))+1;
        var rp=stair.relativePosition();
        var result=new HashSet<BlockPos>();
        for(int step=0;step<=extent;step++) for(int side=-width/2;side<width-width/2;side++) {
            int stepY=number(from.get("y"))+(int)Math.round(rise*(Math.min(run,step)/(double)Math.max(1,run)));
            int supportY=offset.getY()+rp.y()+stepY-1;
            var support=new BlockPos(offset.getX()+rp.x()+number(from.get("x"))+dx*step+(dz!=0?side:0),supportY,
                    offset.getZ()+rp.z()+number(from.get("z"))+dz*step+(dx!=0?side:0));
            var prev=occupancy.placeAt(support);
            if(supportY>=hb.minY()+hy || support.getX()<hb.minX()+hx || support.getX()>=hb.maxX()+hx
                    || support.getZ()<hb.minZ()+hz || support.getZ()>=hb.maxZ()+hz
                    || prev==null || !"FOUNDATION".equals(prev.writerType()) || prev.owner()==null || prev.owner().params()==null
                    || prev.owner().params().get("host_id")!=null) {
                // fall through to host floor/roof opening band below
            } else {
                var fb=ComponentFootprintUtil.bounds(prev.owner());
                var fs=prev.owner().slotId()==null?null:slots.get(prev.owner().slotId()); var fa=fs==null?null:fs.anchor();
                if(fb!=null && fb.maxY()+(fa==null?0:fa.y())==supportY+1) result.add(support);
            }
            // Host mass / roof / facade / decor along the support + clearance column (y=-1 = tread/support).
            // Without the support band, interior flights sitting on the host floor slab collide as
            // E_CIRCULATION_EXTERIOR_CONFLICT even though they belong inside the shell.
            // FACADE (priority 3) often last-writes wall cells after MASS (0) and before stairs (7);
            // treat hosted shell writers the same as doorway landings so mid-wall openings still grant.
            for (int y = -1; y <= clear; y++) {
                var pos = new BlockPos(offset.getX()+rp.x()+number(from.get("x"))+dx*step+(dz!=0?side:0),
                        offset.getY()+rp.y()+stepY+y,
                        offset.getZ()+rp.z()+number(from.get("z"))+dz*step+(dx!=0?side:0));
                var placed = occupancy.placeAt(pos);
                if (placed == null || placed.owner() == null || placed.owner().params() == null) continue;
                Object ownerId = placed.owner().params().get("component_id");
                Object ownerHost = placed.owner().params().get("host_id");
                boolean sameHost = id.equals(ownerId) || id.equals(ownerHost);
                if (!sameHost) continue;
                if (isHostShellWriter(placed.writerType())
                        || "ENTRANCE".equals(placed.writerType())
                        || "DOOR".equals(placed.writerType())
                        || Set.of("DECOR_DETAIL", "FLOOR", "SLAB", "FLOOR_SLAB",
                                "STRUCTURE_FLOOR", "INTERIOR_FLOOR").contains(placed.writerType())) {
                    result.add(pos);
                }
            }
        }
        return result;
    }

    private static int number(Object value) { return new java.math.BigDecimal(String.valueOf(value)).intValueExact(); }

    private static boolean contains(BlockPos p, List<BuildingVolume> volumes) {
        return volumes.stream().anyMatch(v -> v.contains(p.getX(), p.getY(), p.getZ()));
    }

    /** Mass / facade shell writers a doorway landing is allowed to meet. */
    private static boolean isHostShellWriter(String writerType) {
        return writerType != null && Set.of(
                "MASS_MAIN", "MAIN_MASS", "TOWER", "MASS_SECONDARY", "MASS_ANCILLARY",
                "FOUNDATION", "ROOF", "ROOF_STRUCTURE",
                "FACADE_WINDOWS", "FACADE", "FACADE_OPENING", "WINDOW", "WINDOWS"
        ).contains(writerType);
    }

    private static boolean looksRailingFeature(Component component) {
        if (component == null) return false;
        if (component.features() != null) {
            for (String feature : component.features()) {
                if (feature == null) continue;
                String lower = feature.toLowerCase(Locale.ROOT);
                if (lower.contains("railing") || lower.contains("fence") || lower.contains("guard")) {
                    return true;
                }
            }
        }
        if (component.params() != null) {
            Object role = component.params().get("role");
            if (role != null && String.valueOf(role).toLowerCase(Locale.ROOT).contains("rail")) {
                return true;
            }
            Object id = component.params().get("component_id");
            if (id != null) {
                String lower = String.valueOf(id).toLowerCase(Locale.ROOT);
                if (lower.contains("railing") || lower.contains("rail") || lower.contains("fence")) {
                    return true;
                }
            }
        }
        return false;
    }
}
