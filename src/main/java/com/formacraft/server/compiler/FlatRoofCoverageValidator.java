package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.util.ComponentFootprintMask;
import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.generation.component.util.ResolvedMassPart;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.generation.component.util.OpenFramePolicy;
import com.formacraft.common.generation.component.util.ResolvedFacadeLayers;
import net.minecraft.util.math.BlockPos;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Independent core coverage expectation for explicitly resolved flat roofs, in plan coordinates. */
final class FlatRoofCoverageValidator {
    private static final int MAX_MISSING_LOG_SAMPLES = 8;

    record Roof(String source, Set<BlockPos> core, Set<BlockPos> coverage, String host, String part) {
        Roof {
            core = Collections.unmodifiableSet(new LinkedHashSet<>(core));
            coverage = Set.copyOf(coverage);
        }
    }
    record Missing(String source, BlockPos position, int count, List<String> roofSources) {}
    record Attachment(String host, int expectedY, int actualY) {}

    static CapabilityGap hostCoverageGap(String hostId, Missing missing) {
        BlockPos pos = missing.position();
        var details = new LinkedHashMap<String, Object>();
        if (hostId != null) details.put("host_id", hostId);
        details.put("host_part_id", missing.source());
        details.put("roof_sources", missing.roofSources());
        details.put("uncovered_count", missing.count());
        details.put("coordinate_frame", "plan");
        details.put("first_uncovered", Map.of("x", pos.getX(), "y", pos.getY(), "z", pos.getZ()));
        return new CapabilityGap("E_FLAT_ROOF_HOST_COVERAGE",
                "平屋顶未覆盖宿主顶层：part=" + missing.source()
                        + ", plan=" + pos.toShortString() + ", uncovered=" + missing.count(), "components[]",
                List.of("Align and size the bound roof to the host footprint; preserve explicit courtyard and L-shaped voids."),
                details);
    }

    static Optional<Attachment> attachmentMismatch(SemanticComponent roof, List<Component> components,
                                                    Map<String, Slot> slots, Slot fallback) {
        var c = roof.source();
        if (c == null || c.params() == null || c.relativePosition() == null || !"ROOF".equalsIgnoreCase(c.componentType())
                || !"flat".equalsIgnoreCase(String.valueOf(c.params().getOrDefault("roof_type", c.params().get("roofType")))))
            return Optional.empty();
        Object host = c.params().get("host_id");
        if (host == null) return Optional.empty(); // Legacy geometry inference remains in the compiler.
        for (var body : components) {
            if (body == null || body.params() == null
                    || !com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(body)
                    || !host.equals(body.params().get("component_id"))) continue;
            var hostSlot = slots.get(body.slotId());
            if (hostSlot == null) hostSlot = fallback;
            int hostOffsetY = hostSlot == null || hostSlot.anchor() == null ? 0 : hostSlot.anchor().y();
            int roofOffsetY = roof.slot() == null || roof.slot().anchor() == null ? 0 : roof.slot().anchor().y();
            String partId = String.valueOf(c.params().getOrDefault("host_part_id", host));
            for (var part : ResolvedMassPart.resolve(body)) if (part.partId().equals(partId)) {
                // Open-frame roofs sit fully above post tops (maxY); enclosed shells seal at maxY-1.
                boolean open = com.formacraft.common.generation.component.util.OpenFramePolicy.isOpen(body.params());
                int expected = (open ? part.bounds().maxY() : part.bounds().maxY() - 1) + hostOffsetY;
                int actual = c.relativePosition().y()+roofOffsetY;
                return expected == actual ? Optional.empty() : Optional.of(new Attachment(partId, expected, actual));
            }
        }
        return Optional.empty(); // Unknown identities require the existing plan identity validation.
    }

    static Optional<Roof> resolve(SemanticComponent semantic, BlockPos slotOffset) {
        var c = semantic.source();
        if (c == null || !"ROOF".equalsIgnoreCase(c.componentType()) || c.dimensions() == null
                || c.relativePosition() == null || c.params() == null) return Optional.empty();
        Object type = c.params().getOrDefault("roof_type", c.params().get("roofType"));
        if (!"flat".equalsIgnoreCase(String.valueOf(type))) return Optional.empty();
        int width = Math.max(1, c.dimensions().width()), depth = Math.max(1, c.dimensions().depth());
        var mask = ComponentFootprintMask.from(semantic, c.params(), width, depth);
        var origin = c.relativePosition();
        var core = new LinkedHashSet<BlockPos>();
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) if (mask.contains(x,z))
            core.add(new BlockPos(origin.x()+x, origin.y(), origin.z()+z).add(slotOffset));
        String id = String.valueOf(c.params().getOrDefault("component_id", "ROOF@" + c.slotId() + ":" + origin));
        int overhang = Math.max(0, ComponentParamParsers.intParam(c.params(), "overhang", "overhang_blocks", "eave_overhang"));
        // Flat flying-eave handling matches RoofGenerator's minimum reach.
        if (c.features() != null && c.features().stream().anyMatch(f -> f != null
                && (f.contains("flying_eaves") || f.contains("flying eaves") || f.contains("飞檐")))) overhang = Math.max(2, overhang);
        var coverage = new HashSet<BlockPos>(core);
        for (int x = -overhang; x < width+overhang; x++) for (int z = -overhang; z < depth+overhang; z++)
            if (mask.shouldPlaceRoof(x,z,overhang)) coverage.add(new BlockPos(origin.x()+x,origin.y(),origin.z()+z).add(slotOffset));
        String host = c.params().get("host_id") == null ? null : c.params().get("host_id").toString();
        String part = c.params().get("host_part_id") == null ? host : c.params().get("host_part_id").toString();
        return Optional.of(new Roof(id, core, coverage, host, part));
    }

    /** Bound roof coverage must cover exposed host top cells, not just its own smaller rectangle. */
    static Optional<Missing> checkHost(SemanticComponent body, List<Roof> roofs, BlockPos offset,
                                       List<BlockPatch> patches, Set<BlockPos> clearance) {
        return checkHost(body, roofs, offset, patches, clearance, null);
    }

    /**
     * Host-scoped host-coverage check (Phase 01 final closeout): same authority mechanism as
     * {@link #check} — shared circulation clearance + openings for this host only.
     * Never uses a global union of other buildings' openings.
     */
    static Optional<Missing> checkHost(SemanticComponent body, List<Roof> roofs, BlockPos offset,
                                       List<BlockPatch> patches, Set<BlockPos> sharedClearance,
                                       Map<String, Set<BlockPos>> openingsByOwner) {
        var c = body.source();
        if (c == null || !com.formacraft.common.generation.component.util.MassComponentKinds.isHostMass(c)
                || c.params() == null
                || c.params().get("component_id") == null || "plate".equals(c.params().get("extrude_mode"))) return Optional.empty();
        String host = c.params().get("component_id").toString();
        String buildingId = c.params().get("building_id") == null ? null : c.params().get("building_id").toString();
        var bound = roofs.stream().filter(r -> host.equals(r.host())).toList();
        if (bound.isEmpty()) return Optional.empty(); // Pitched and legacy unbound roofs aren't claimed as checked.
        Set<BlockPos> authority = authorityForHost(host, buildingId, sharedClearance, openingsByOwner);
        var parts = ResolvedMassPart.resolve(c);
        var masks = new ArrayList<ComponentFootprintMask>();
        var layers = new ArrayList<com.formacraft.common.generation.component.util.ProportionalFacadeCalculator.LayerConfig[]>();
        for (var part : parts) {
            var params = new HashMap<>(c.params()); params.putAll(part.sourceParams());
            masks.add(ComponentFootprintMask.from(body, params, part.dimensions().width(), part.dimensions().depth()));
            layers.add(ResolvedFacadeLayers.resolve(body,part.dimensions().width(),part.dimensions().depth(),part.dimensions().height()));
        }
        Map<BlockPos, BlockPatch> finalPatches = new HashMap<>();
        for (var patch : patches) if (patch != null) finalPatches.put(new BlockPos(patch.dx(),patch.dy(),patch.dz()),patch);
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            var assigned = bound.stream().filter(r -> part.partId().equals(r.part())).toList();
            if (assigned.isEmpty()) continue; // A child may explicitly request another roof type.
            Set<BlockPos> partAuthority = new HashSet<>(authority);
            for (var roof : assigned) {
                addOwnerOpenings(partAuthority, openingsByOwner, roofOpeningKey(roof.source()));
            }
            var roofCells = new HashSet<BlockPos>();
            for (var roof : assigned) roofCells.addAll(roof.coverage());
            // Match attachmentMismatch / FlatRoofAttachmentRepair: open-frame decks sit at maxY
            // (above post tops); enclosed shells seal at maxY-1.
            boolean open = OpenFramePolicy.isOpen(c.params());
            int roofPlaneY = open ? part.bounds().maxY() : part.bounds().maxY() - 1;
            int count = 0; BlockPos first = null;
            for (int x = 0; x < part.dimensions().width(); x++) for (int z = 0; z < part.dimensions().depth(); z++) {
                if (!masks.get(i).contains(x,z) || !ResolvedFacadeLayers.contains(layers.get(i)[part.dimensions().height()-1],x,z)) continue;
                int px = part.origin().x()+x, pz = part.origin().z()+z;
                // Enclosed: a taller sibling buries the sealed top from above (y+1).
                // Open-frame: the sibling occupies the deck plane itself (y).
                int buryY = open ? roofPlaneY : roofPlaneY + 1;
                boolean coveredByBody = false;
                for (int j = 0; j < parts.size(); j++) {
                    var other = parts.get(j);
                    if (buryY >= other.origin().y() && buryY < other.bounds().maxY()
                            && masks.get(j).contains(px-other.origin().x(),pz-other.origin().z())
                            && ResolvedFacadeLayers.contains(layers.get(j)[buryY-other.origin().y()],
                                    px-other.origin().x(),pz-other.origin().z())) { coveredByBody = true; break; }
                }
                var pos = new BlockPos(px, roofPlaneY, pz).add(offset);
                if (coveredByBody || partAuthority.contains(pos)) continue;
                BlockPatch present = finalPatches.get(pos);
                if (roofCells.contains(pos) && GeneratedSurfaceCapture.occupied(present)) continue;
                // Explicit opening provenance only — bare perimeter isOpeningLike is not authority.
                if (!roofCells.contains(pos) || !GeneratedSurfaceCapture.occupied(present)) {
                    count++; if (first == null) first = pos;
                }
            }
            if (count > 0) {
                int topY = first == null ? roofPlaneY : first.getY();
                BlockPos roofSample = bound.isEmpty() || bound.getFirst().coverage().isEmpty()
                        ? null : bound.getFirst().coverage().iterator().next();
                // Cap sample cells in the warn line (Phase 01.9) — first cell only + count.
                FormacraftMod.LOGGER.warn(
                        "[FlatRoofHostCoverage] host={} part={} open={} topY={} roofSample={} roofSources={} firstMissing={} uncovered={} (sampleCap={})",
                        host, part.partId(), open, topY, roofSample,
                        bound.stream().map(Roof::source).toList(),
                        first, count, MAX_MISSING_LOG_SAMPLES);
                return Optional.of(new Missing(part.partId(), first, count,
                        assigned.stream().map(Roof::source).distinct().sorted().toList()));
            }
        }
        return Optional.empty();
    }

    /**
     * @param authorizedOpenings cells with explicit opening provenance only
     *                           (circulation clearance, WINDOW / DOOR / FACADE_OPENING).
     *                           {@code openingCarvable} alone is insufficient (Phase 01.9 / P0-01).
     */
    static Optional<Missing> check(List<Roof> roofs, List<BlockPatch> patches, Set<BlockPos> authorizedOpenings) {
        return check(roofs, patches, authorizedOpenings, null);
    }

    /**
     * Host-scoped variant: when {@code openingsByOwner} is non-null, each roof only receives
     * openings whose owner matches {@link Roof#host()} (plus shared clearance in
     * {@code sharedClearance}). Prevents building A openings from exempting building B.
     */
    static Optional<Missing> check(List<Roof> roofs, List<BlockPatch> patches, Set<BlockPos> sharedClearance,
                                   Map<String, Set<BlockPos>> openingsByOwner) {
        if (roofs.isEmpty()) return Optional.empty();
        Set<BlockPos> expected = new HashSet<>();
        for (var roof : roofs) expected.addAll(roof.core());
        Map<BlockPos, BlockPatch> finalPatches = new HashMap<>();
        for (var patch : patches) {
            if (patch == null) continue;
            var pos = new BlockPos(patch.dx(), patch.dy(), patch.dz());
            if (expected.contains(pos)) finalPatches.put(pos, patch);
        }
        for (var roof : roofs) {
            Set<BlockPos> authority = authorityForRoof(roof, sharedClearance, openingsByOwner);
            int count = 0; BlockPos first = null;
            BlockPatch firstPatch = null;
            var missingPos = new ArrayList<BlockPos>();
            for (var pos : roof.core()) {
                BlockPatch present = finalPatches.get(pos);
                if (GeneratedSurfaceCapture.occupied(present)) continue;
                // Unoccupied cell: exempt only with true opening authority (never bare perimeter).
                if (authority.contains(pos)) continue;
                count++;
                if (first == null) {
                    first = pos;
                    firstPatch = present;
                }
                if (missingPos.size() < MAX_MISSING_LOG_SAMPLES) missingPos.add(pos);
            }
            if (count > 0) {
                FormacraftMod.LOGGER.warn(
                        "[FlatRoofCoverage] source={} missing={} first={} presentPatch={} sampleCells={} (capped={})",
                        roof.source(), count, first, firstPatch, missingPos, MAX_MISSING_LOG_SAMPLES);
                return Optional.of(new Missing(roof.source(), first, count, List.of(roof.source())));
            }
        }
        return Optional.empty();
    }

    private static Set<BlockPos> authorityForRoof(Roof roof, Set<BlockPos> sharedClearance,
                                                  Map<String, Set<BlockPos>> openingsByOwner) {
        // Unhosted roofs get circulation clearance only — never every building's openings.
        Set<BlockPos> authority = authorityForHost(roof == null ? null : roof.host(), null,
                sharedClearance, openingsByOwner);
        if (roof != null) addOwnerOpenings(authority, openingsByOwner, roofOpeningKey(roof.source()));
        return authority;
    }

    static String roofOpeningKey(String roofId) {
        return "roof-opening:" + roofId;
    }

    /**
     * Shared host-scoped authority for {@link #check} and {@link #checkHost}.
     * Keys openings by mass {@code component_id} (roof {@code host_id}) and optional {@code building_id}.
     * Classification: HARD_CONSTRAINT — no cross-building privilege expansion.
     */
    static Set<BlockPos> authorityForHost(String hostId, String buildingId,
                                          Set<BlockPos> sharedClearance,
                                          Map<String, Set<BlockPos>> openingsByOwner) {
        Set<BlockPos> authority = new HashSet<>();
        if (sharedClearance != null) authority.addAll(sharedClearance);
        if (openingsByOwner == null) return authority;
        addOwnerOpenings(authority, openingsByOwner, hostId);
        addOwnerOpenings(authority, openingsByOwner, buildingId);
        return authority;
    }

    private static void addOwnerOpenings(Set<BlockPos> into, Map<String, Set<BlockPos>> byOwner, String key) {
        if (into == null || byOwner == null || key == null || key.isBlank()) return;
        Set<BlockPos> cells = byOwner.get(key);
        if (cells != null) into.addAll(cells);
    }
}
