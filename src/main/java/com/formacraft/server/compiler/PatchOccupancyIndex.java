package com.formacraft.server.compiler;

import com.formacraft.common.compiler.postprocess.PostProcessPatchDelta;
import com.formacraft.common.compiler.postprocess.PostProcessWritePolicy;
import com.formacraft.common.compiler.postprocess.PostProcessWriteScope;
import com.formacraft.common.generation.component.util.JunctionGrantIndex;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Incremental PLACE/REMOVE occupancy during compile + post-process commit.
 * Overwrite/carve authority is evaluated per current writer only (never inherited).
 * Post-process writers use {@link PostProcessWritePolicy} in synthetic params — never a blanket POSTPROCESS grant.
 */
public final class PatchOccupancyIndex {
    static final Set<String> OPENING_WRITERS = Set.of(
            "ENTRANCE", "FACADE_WINDOWS", "DOOR", "WINDOW", "FACADE_OPENING", "FACADE"
    );
    static final Set<String> CARVE_WRITERS = Set.of(
            "ENTRANCE", "FACADE_WINDOWS", "DOOR", "WINDOW", "FACADE_OPENING", "FACADE",
            "STAIR", "STAIRS", "STAIR_SYSTEM", "STAIRCASE"
    );
    /** Ground circulation that a GATE may replace at the threshold. */
    private static final Set<String> GATE_PATH_SURFACES = Set.of(
            "PATH", "ROAD", "PAVING", "PLAZA", "COURTYARD", "COURTYARD_SPACE"
    );

    /** No sticky overwrite flag — authority is not inherited across writers. */
    /**
     * Current occupancy holder for a cell (single writer — not a history stack).
     * {@code writerType} is what {@link WriteAttribution.Report#currentOccupancyWriter()} reports.
     * {@code originalOwner} is the first PLACE owner for this cell — further interlock overwrites
     * must remain mutual with both original and current (Phase 02.3.3.1 Task F anti A→B→C).
     */
    /**
     * @param role actual write-time semantic role (FLOOR/WALL/COLUMN/…) — never re-inferred
     *             from {@code writerType} at final ownership export.
     */
    public record PlaceRecord(
            String writerType,
            String targetBlock,
            Component owner,
            Component originalOwner,
            com.formacraft.common.generation.component.util.ProtectedVoidIndex.SemanticRole role
    ) {
        public PlaceRecord {
            if (role == null) {
                role = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                        .parseSemanticRole(writerType);
            }
        }

        public PlaceRecord(String writerType, String targetBlock, Component owner) {
            this(writerType, targetBlock, owner, owner,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .parseSemanticRole(writerType));
        }

        public PlaceRecord(String writerType, String targetBlock, Component owner, Component originalOwner) {
            this(writerType, targetBlock, owner, originalOwner,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex
                            .parseSemanticRole(writerType));
        }
    }

    /**
     * @param previousWriter current occupancy writer at the cell when the conflict was detected
     *                       (alias of "first writer" in older docs — index has no lineage history)
     */
    public record Conflict(BlockPos position, String previousWriter, String previousBlock,
                           String writer, String newBlock, String reason) {}

    private final Map<BlockPos, PlaceRecord> places = new HashMap<>();
    private final Set<BlockPos> removes = new HashSet<>();

    /** Read-only: does not mutate formal state. */
    public Optional<Conflict> validate(Component writer, List<BlockPatch> patches) {
        return validate(writer, patches, Set.of(), BlockPos.ORIGIN);
    }

    public Optional<Conflict> validate(Component writer, List<BlockPatch> patches, Set<BlockPos> connectorAccess) {
        return validate(writer, patches, connectorAccess, BlockPos.ORIGIN);
    }

    /**
     * @param slotOffset plan-space translation already applied to {@code patches}
     *                   (layout.slots[].anchor); dormer join envelopes use the same frame.
     */
    public Optional<Conflict> validate(
            Component writer,
            List<BlockPatch> patches,
            Set<BlockPos> connectorAccess,
            BlockPos slotOffset
    ) {
        if (patches == null || patches.isEmpty()) return Optional.empty();
        Map<BlockPos, PlaceRecord> simPlaces = new HashMap<>(places);
        Set<BlockPos> simRemoves = new HashSet<>(removes);
        return apply(writer, patches, simPlaces, simRemoves, connectorAccess, slotOffset);
    }

    /** Preserve existing geometry when an optional attachment cannot join it. */
    public int trimIncompatibleAttachment(Component writer, List<BlockPatch> patches, Set<BlockPos> connectorAccess) {
        // Site peripherals / garden walls / gates that punch into a built shell must soft-skip,
        // not abort the whole compound (日式庭院小品钻入建筑 / GATE over WALL).
        if (writer == null || writer.componentType() == null) return 0;
        String upperType = writer.componentType().toUpperCase(Locale.ROOT);
        boolean hostedAssemblyAttachment = ("ASSEMBLY".equals(upperType)
                || "TOWER_BASE".equals(upperType) || "TOWER_MID".equals(upperType) || "TOWER_TOP".equals(upperType))
                && writer.params() != null
                && !com.formacraft.server.generation.component.impl.AssemblyPatchGenerator.hasCirculation(writer)
                && (hasNonBlankParam(writer.params(), "host_id") || hasNonBlankParam(writer.params(), "hostId"));
        if (!hostedAssemblyAttachment
                && !Set.of("DECOR_DETAIL", "PATH", "ROAD", "PAVING", "PLAZA", "COURTYARD", "COURTYARD_SPACE",
                "FOUNDATION", "BALCONY", "TERRACE", "STAIR_SYSTEM", "STAIRCASE", "STAIRS", "STAIR",
                "WALL", "GATE", "GATE_STRUCTURE", "FENCE", "FENCE_OR_WALL", "HEDGE", "LANDSCAPE",
                "PRIMITIVE", "SHAPE")
                .contains(upperType)) return 0;
        Map<BlockPos, PlaceRecord> simulation = new HashMap<>(places);
        Set<BlockPos> removed = new HashSet<>(removes);
        int before = patches.size();
        patches.removeIf(p -> apply(writer, List.of(p), simulation, removed, connectorAccess).isPresent());
        return before - patches.size();
    }

    /** Mutates formal state; call only after {@link #validate} succeeded. */
    public int trimCompoundMassJoin(Component writer, List<BlockPatch> patches) {
        if (!com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(writer)
                || writer.slotId() == null || patches.isEmpty()) return 0;
        long occupied = patches.stream().filter(p -> BlockPatch.PLACE.equals(p.action())).count();
        if (occupied == 0) return 0;
        long overlap = 0;
        long sameSlotOverlap = 0;
        for (BlockPatch p : patches) {
            if (!BlockPatch.PLACE.equals(p.action())) continue;
            var prev = places.get(new BlockPos(p.dx(), p.dy(), p.dz()));
            if (prev == null || prev.owner() == null
                    || !com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(prev.owner())) {
                continue;
            }
            overlap++;
            if (java.util.Objects.equals(writer.slotId(), prev.owner().slotId())) sameSlotOverlap++;
        }
        // Sculptural secondaries / connector shells may clip into a prior mass.
        // Courtyard wings already nudged by MassFootprintSeparationRepair
        // (footprint_separated) may still share a thin residual seam when a primary
        // shell overreaches its AABB — clip those cells rather than E_PATCH_CONFLICT.
        // Mostly-overlapping rectangular masses still must not gain overwrite via join.
        boolean connector = writer.params() != null && Boolean.TRUE.equals(writer.params().get("compiler_connector_body"));
        boolean sculptural = isSculpturalVolume(writer);
        boolean separatedAnnex = writer.params() != null
                && Boolean.TRUE.equals(writer.params().get("footprint_separated"));
        boolean namedAnnex = isNamedCompoundAnnex(writer);
        if (!connector && !sculptural && !separatedAnnex && !namedAnnex) return 0;
        // Annex seams may still touch a large share of a thin wing shell — always clip.
        if (!connector && !separatedAnnex && !namedAnnex && overlap * 2 >= occupied) return 0;
        int before = patches.size();
        patches.removeIf(p -> {
            var prev = places.get(new BlockPos(p.dx(), p.dy(), p.dz()));
            if (prev == null || prev.owner() == null) return false;
            if (!com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(prev.owner())) {
                return false;
            }
            return !BlockPatch.PLACE.equals(p.action())
                    || !java.util.Objects.equals(canonical(p.targetBlock()), canonical(prev.targetBlock()));
            // Same-slot compound wings / foreign-slot / sculptural — keep the first shell.
        });
        return before - patches.size();
    }

    private static boolean isSculpturalVolume(Component c) {
        if (c == null || c.params() == null || !"MASS_SECONDARY".equalsIgnoreCase(c.componentType())) return false;
        if (c.params().containsKey("floor_count")) return false;
        return "sphere".equals(c.params().get("volume_geometry"))
                || "cylinder".equals(c.params().get("shape"));
    }

    /** Courtyard / campus annexes that share a thin wall seam with a prior primary mass. */
    private static boolean isNamedCompoundAnnex(Component c) {
        if (c == null || c.params() == null) return false;
        String type = c.componentType() == null ? "" : c.componentType().trim().toUpperCase(Locale.ROOT);
        if (!(type.startsWith("MASS") || "TOWER".equals(type))) return false;
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        if (id == null) return false;
        String s = String.valueOf(id).toLowerCase(Locale.ROOT);
        // Include MASS_MAIN-typed wings (LLM often labels side halls as MASS_MAIN).
        boolean annexName = s.contains("wing") || s.contains("side") || s.contains("corridor")
                || s.contains("link") || s.contains("annex") || s.contains("配")
                || s.contains("厢") || s.contains("廊");
        if (!annexName) return false;
        // Never treat the compound's primary hall as an annex clipper.
        if (s.contains("main") && !s.contains("wing") && !s.contains("side")) return false;
        return true;
    }

    public int trimWallTowerJoins(Component writer, List<BlockPatch> patches) {
        if (writer == null || writer.componentType() == null) return 0;
        String writerType = writer.componentType().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("WALL", "WALL_SEGMENT", "PRIMITIVE", "FACADE").contains(writerType)) return 0;
        var joins = new HashSet<BlockPos>();
        var buildingIds = new HashSet<Object>();
        for (var record : places.values()) {
            var owner=record.owner();
            if (owner!=null && owner.params()!=null && ("TOWER".equals(owner.componentType()) || com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(owner)
                    || "tower_gate_shell".equals(owner.params().get("geometry_source")))) {
                Object id = owner.params().get("component_id");
                if (id != null) buildingIds.add(id);
            }
        }
        for (var p : patches) {
            var pos = new BlockPos(p.dx(),p.dy(),p.dz());
            var previous = places.get(pos);
            if (previous == null || previous.owner() == null) continue;
            var owner = previous.owner();
            if ("TOWER".equals(owner.componentType()) || com.formacraft.common.generation.component.util.MassComponentKinds.isCirculationMass(owner) || owner.params() != null
                    && ("tower_gate_shell".equals(owner.params().get("geometry_source"))
                        || buildingIds.contains(owner.params().get("host_id")))) joins.add(pos);
        }
        if (joins.size()*2 >= patches.size()) return 0;
        int before = patches.size();
        patches.removeIf(p -> joins.contains(new BlockPos(p.dx(),p.dy(),p.dz())));
        return before-patches.size();
    }

    /** CLEAR writer REMOVE — always authorized for occupancy bookkeeping (02.4.1 A3). */
    public void recordClearRemove(BlockPos pos) {
        if (pos == null) return;
        places.remove(pos);
        removes.add(pos);
    }

    /** Mutates formal state; call only after {@link #validate} succeeded. */
    public void commit(Component writer, List<BlockPatch> patches) {
        commit(writer, patches, Set.of(), BlockPos.ORIGIN);
    }

    public void commit(Component writer, List<BlockPatch> patches, Set<BlockPos> connectorAccess) {
        commit(writer, patches, connectorAccess, BlockPos.ORIGIN);
    }

    public void commit(
            Component writer,
            List<BlockPatch> patches,
            Set<BlockPos> connectorAccess,
            BlockPos slotOffset
    ) {
        if (patches == null || patches.isEmpty()) return;
        apply(writer, patches, places, removes, connectorAccess, slotOffset);
    }

    // --- Phase 02.4.2.2-C.1: shared multi-writer batch simulation ---

    private Map<BlockPos, PlaceRecord> batchPlaces;
    private Set<BlockPos> batchRemoves;

    /** Begin a shared occupancy transaction (clone of formal state). */
    public void beginBatch() {
        batchPlaces = new HashMap<>(places);
        batchRemoves = new HashSet<>(removes);
    }

    public boolean isBatchActive() {
        return batchPlaces != null;
    }

    /**
     * Validate against the shared batch simulation and, on success, apply into the
     * batch maps so later writers see prior in-batch places. Does not touch formal state.
     * On conflict the batch maps are unchanged (clone-then-merge).
     */
    public Optional<Conflict> validateInBatch(
            Component writer,
            List<BlockPatch> patches,
            Set<BlockPos> connectorAccess,
            BlockPos slotOffset
    ) {
        if (batchPlaces == null) {
            beginBatch();
        }
        if (patches == null || patches.isEmpty()) return Optional.empty();
        Map<BlockPos, PlaceRecord> simPlaces = new HashMap<>(batchPlaces);
        Set<BlockPos> simRemoves = new HashSet<>(batchRemoves);
        Optional<Conflict> conflict = apply(
                writer, patches, simPlaces, simRemoves, connectorAccess, slotOffset);
        if (conflict.isEmpty()) {
            batchPlaces = simPlaces;
            batchRemoves = simRemoves;
        }
        return conflict;
    }

    /** Promote batch simulation to formal occupancy. */
    public void commitBatch() {
        if (batchPlaces == null) return;
        places.clear();
        places.putAll(batchPlaces);
        removes.clear();
        removes.addAll(batchRemoves);
        abandonBatch();
    }

    /** Discard batch simulation without modifying formal occupancy. */
    public void abandonBatch() {
        batchPlaces = null;
        batchRemoves = null;
    }

    /** Convenience: validate then commit if ok. */
    public Optional<Conflict> accept(Component writer, List<BlockPatch> patches) {
        Optional<Conflict> conflict = validate(writer, patches);
        if (conflict.isPresent()) return conflict;
        commit(writer, patches);
        return Optional.empty();
    }

    /**
     * Validate a post-process delta under write policy + spatial {@link PostProcessWriteScope}.
     * Does not mutate formal state.
     */
    public Optional<Conflict> validatePostProcess(
            String processorId,
            PostProcessWritePolicy policy,
            PostProcessPatchDelta delta,
            PostProcessWriteScope scope
    ) {
        if (delta == null || delta.isEmpty()) return Optional.empty();
        Optional<Conflict> scopeConflict = validateScope(processorId, delta, scope);
        if (scopeConflict.isPresent()) return scopeConflict;
        Component synthetic = syntheticWriter(processorId, policy);
        return validate(synthetic, delta.toPatchBatch());
    }

    /** Backward-compatible: unbounded spatial scope (tests that only assert policy). */
    public Optional<Conflict> validatePostProcess(
            String processorId,
            PostProcessWritePolicy policy,
            PostProcessPatchDelta delta
    ) {
        return validatePostProcess(processorId, policy, delta, unboundedScope());
    }

    /**
     * Commit a post-process delta. Call only after {@link #validatePostProcess} succeeded.
     */
    public void commitPostProcess(
            String processorId,
            PostProcessWritePolicy policy,
            PostProcessPatchDelta delta
    ) {
        if (delta == null || delta.isEmpty()) return;
        Component synthetic = syntheticWriter(processorId, policy);
        commit(synthetic, delta.toPatchBatch());
    }

    /** Validate then commit a post-process delta if ok. */
    public Optional<Conflict> acceptPostProcess(
            String processorId,
            PostProcessWritePolicy policy,
            PostProcessPatchDelta delta,
            PostProcessWriteScope scope
    ) {
        Optional<Conflict> conflict = validatePostProcess(processorId, policy, delta, scope);
        if (conflict.isPresent()) return conflict;
        commitPostProcess(processorId, policy, delta);
        return Optional.empty();
    }

    public Optional<Conflict> acceptPostProcess(
            String processorId,
            PostProcessWritePolicy policy,
            PostProcessPatchDelta delta
    ) {
        return acceptPostProcess(processorId, policy, delta, unboundedScope());
    }

    private static Optional<Conflict> validateScope(
            String processorId,
            PostProcessPatchDelta delta,
            PostProcessWriteScope scope
    ) {
        if (scope == null) return Optional.empty();
        String writer = processorId == null || processorId.isBlank()
                ? "POSTPROCESS" : "POSTPROCESS:" + processorId.trim();
        for (BlockPos pos : delta.removedPlaces().keySet()) {
            if (!scope.allowsCarve(pos)) {
                return Optional.of(new Conflict(pos, null, null, writer, "minecraft:air", "out_of_scope_remove"));
            }
        }
        for (BlockPos pos : delta.addedPlaces().keySet()) {
            if (!scope.allowsPlace(pos)) {
                return Optional.of(new Conflict(pos, null, null, writer,
                        delta.addedPlaces().get(pos), "out_of_scope_place"));
            }
        }
        for (BlockPos pos : delta.replacedPlaces().keySet()) {
            if (!scope.allowsPlace(pos)) {
                return Optional.of(new Conflict(pos, null, null, writer,
                        delta.replacedPlaces().get(pos), "out_of_scope_place"));
            }
        }
        return Optional.empty();
    }

    private static PostProcessWriteScope unboundedScope() {
        return PostProcessWriteScope.unbounded();
    }

    private static Component syntheticWriter(String processorId, PostProcessWritePolicy policy) {
        String type = (processorId == null || processorId.isBlank())
                ? "POSTPROCESS"
                : "POSTPROCESS:" + processorId.trim();
        PostProcessWritePolicy p = policy == null ? PostProcessWritePolicy.PLACE_ONLY : policy;
        return new Component(type, null, null, null, List.of(), Map.of(
                "write_policy", p.name(),
                "postprocess_policy", p.name()
        ));
    }

    public PlaceRecord placeAt(BlockPos pos) {
        return pos == null ? null : places.get(pos);
    }

    /**
     * Prefer active batch simulation over formal occupancy (02.4.2.3-A2).
     * Used to inspect accepted writers before {@link #commitBatch()}.
     */
    public PlaceRecord effectivePlaceAt(BlockPos pos) {
        if (pos == null) return null;
        if (batchPlaces != null) return batchPlaces.get(pos);
        return places.get(pos);
    }

    /**
     * Final occupancy as PatchSemanticIndex ownership for FinalSpatialValidator
     * (postprocess-aware — preferred over a pre-postprocess semantic snapshot).
     */
    public Map<Long, com.formacraft.common.generation.component.util.PatchSemanticIndex.Ownership>
    toOwnershipMap() {
        Map<Long, com.formacraft.common.generation.component.util.PatchSemanticIndex.Ownership> out =
                new HashMap<>();
        for (var e : places.entrySet()) {
            BlockPos pos = e.getKey();
            PlaceRecord rec = e.getValue();
            if (pos == null || rec == null) continue;
            if (!MassBooleanComposition.inPackRange3(pos.getX(), pos.getY(), pos.getZ())) continue;
            long key = MassBooleanComposition.pack3(pos.getX(), pos.getY(), pos.getZ());
            Component owner = rec.owner();
            String writerId = "";
            String hostId = "";
            String type = rec.writerType() == null ? "" : rec.writerType();
            if (owner != null && owner.params() != null) {
                Object id = owner.params().get("component_id");
                if (id == null) id = owner.params().get("componentId");
                writerId = id == null ? "" : String.valueOf(id).trim();
                Object host = owner.params().get("host_id");
                if (host == null) host = owner.params().get("hostId");
                hostId = host == null ? writerId : String.valueOf(host).trim();
            }
            if (writerId.isEmpty()) writerId = type;
            var role = rec.role() == null
                    ? com.formacraft.common.generation.component.util.ProtectedVoidIndex
                    .parseSemanticRole(type)
                    : rec.role();
            out.put(key, new com.formacraft.common.generation.component.util.PatchSemanticIndex.Ownership(
                    writerId, hostId, role,
                    com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE));
        }
        return out;
    }

    public boolean isEmpty() {
        return places.isEmpty() && removes.isEmpty();
    }

    static boolean canCarve(Component writer) {
        if (writer == null) return false;
        String type = writer.componentType() == null ? "" : writer.componentType().trim().toUpperCase(Locale.ROOT);
        if (type.startsWith("POSTPROCESS")) {
            return policyOf(writer).allowsCarve();
        }
        if (CARVE_WRITERS.contains(type)) return true;
        Map<String, Object> params = writer.params();
        if (params == null) return false;
        if (com.formacraft.common.generation.component.util.HostedPlateOccupancy.isBridgePlate(params)) {
            return true;
        }
        return Boolean.TRUE.equals(params.get("allow_carve"))
                || Boolean.TRUE.equals(params.get("allow_patch_overwrite"));
    }

    static boolean canOverwritePlace(Component writer) {
        if (writer == null) return false;
        String type = writer.componentType() == null ? "" : writer.componentType().trim().toUpperCase(Locale.ROOT);
        if (type.startsWith("POSTPROCESS")) {
            return policyOf(writer).allowsOverwrite();
        }
        if (OPENING_WRITERS.contains(type)) return true;
        Map<String, Object> params = writer.params();
        return params != null && Boolean.TRUE.equals(params.get("allow_patch_overwrite"));
    }

    /**
     * Authored braziers / glow fixtures may occupy a façade window cell (e.g. dwarven hall
     * shroomlight next to glass) without requiring allow_patch_overwrite on every fixture.
     */
    private static boolean isLightFixtureOverOpening(Component writer, PlaceRecord previous, String nextBlock) {
        if (writer == null || previous == null || nextBlock == null) return false;
        String prevType = previous.writerType() == null ? "" : previous.writerType().toUpperCase(Locale.ROOT);
        if (!OPENING_WRITERS.contains(prevType) && !prevType.contains("WINDOW")) return false;
        String writerType = writer.componentType() == null ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        if (!Set.of("PRIMITIVE", "DECOR", "DECOR_DETAIL", "LIGHTING").contains(writerType)) return false;
        String n = nextBlock.toLowerCase(Locale.ROOT);
        return n.contains("shroomlight") || n.contains("glowstone") || n.contains("sea_lantern")
                || n.contains("lantern") || n.contains("torch") || n.contains("end_rod")
                || n.contains("ochre_froglight") || n.contains("pearlescent_froglight")
                || n.contains("verdant_froglight");
    }

    private static PostProcessWritePolicy policyOf(Component writer) {
        Map<String, Object> params = writer == null ? null : writer.params();
        if (params == null) return PostProcessWritePolicy.PLACE_ONLY;
        Object raw = params.get("write_policy");
        if (raw == null) raw = params.get("postprocess_policy");
        return PostProcessWritePolicy.fromParam(raw);
    }

    private static Optional<Conflict> apply(
            Component writer,
            List<BlockPatch> patches,
            Map<BlockPos, PlaceRecord> placeMap,
            Set<BlockPos> removeSet,
            Set<BlockPos> connectorAccess
    ) {
        return apply(writer, patches, placeMap, removeSet, connectorAccess, BlockPos.ORIGIN);
    }

    private static Optional<Conflict> apply(
            Component writer,
            List<BlockPatch> patches,
            Map<BlockPos, PlaceRecord> placeMap,
            Set<BlockPos> removeSet,
            Set<BlockPos> connectorAccess,
            BlockPos slotOffset
    ) {
        String type = writer != null && writer.componentType() != null
                ? writer.componentType().trim().toUpperCase(Locale.ROOT) : "";
        boolean overwriteOk = canOverwritePlace(writer);
        boolean carveOk = canCarve(writer);
        BlockPos offset = slotOffset == null ? BlockPos.ORIGIN : slotOffset;

        for (BlockPatch p : patches) {
            if (p == null) continue;
            BlockPos pos = new BlockPos(p.dx(), p.dy(), p.dz());
            if (BlockPatch.REMOVE.equals(p.action())) {
                PlaceRecord existing = placeMap.get(pos);
                boolean junctionCarve = existing != null && isJunctionCarveAuthorized(writer, existing, pos);
                if (existing != null && !carveOk && !junctionCarve
                        && !sameComponentIdentity(writer, existing.owner())
                        && !isHostedStairJoin(writer, existing, pos)
                        && !isBoundUpperMassSeam(writer, existing, pos)
                        && !isHostedMassSecondaryCarve(writer, existing)
                        && !isHostedDormerRoofJoin(writer, existing, pos, offset)
                        && !isHostedStructuralJoin(writer, existing)
                        && !connectorAccess.contains(pos)) {
                    return Optional.of(new Conflict(pos, existing.writerType(), existing.targetBlock(),
                            type, p.targetBlock(), "unauthorized_remove"));
                }
                removeSet.add(pos);
                placeMap.remove(pos);
                continue;
            }
            if (!BlockPatch.PLACE.equals(p.action())) continue;

            String canon = canonical(p.targetBlock());
            PlaceRecord prev = placeMap.get(pos);
            // Phase 02.3.4: PROTECT beats generic PLACE. EmitPass soft-clips these patches;
            // hard-fail here only if a denied write still reaches occupancy (fail-closed).
            var writeRole = com.formacraft.common.generation.component.util.ProtectedVoidIndex
                    .parseSemanticRole(type);
            if (MassBooleanComposition.inPackRange3(pos.getX(), pos.getY(), pos.getZ())) {
                long planKey = MassBooleanComposition.pack3(pos.getX(), pos.getY(), pos.getZ());
                String writerId = writer == null || writer.params() == null
                        || writer.params().get("component_id") == null
                        ? "" : String.valueOf(writer.params().get("component_id")).trim();
                String hostId = writer == null || writer.params() == null
                        || writer.params().get("host_id") == null
                        ? writerId : String.valueOf(writer.params().get("host_id")).trim();
                if (hostId.isBlank()) hostId = writerId;
                // Staged roles are component-local (pre-slot); match EmitPass roleForCurrentWrite.
                int lx = pos.getX() - offset.getX();
                int ly = pos.getY() - offset.getY();
                int lz = pos.getZ() - offset.getZ();
                writeRole = com.formacraft.common.generation.component.util.PatchSemanticIndex
                        .roleForCurrentWrite(lx, ly, lz,
                                com.formacraft.common.generation.component.util.ProtectedVoidIndex
                                        .parseSemanticRole(type));
                if (com.formacraft.common.generation.component.util.ProtectedVoidIndex
                        .deniesWriter(planKey, writerId, hostId, writeRole,
                                com.formacraft.common.generation.component.util.ProtectedVoidIndex.WriteOp.PLACE)) {
                    continue; // soft omit — never fill a protected void
                }
            }
            if (prev != null) {
                String prevCanon = canonical(prev.targetBlock());
                if (prevCanon != null && prevCanon.equals(canon)) {
                    // Approach PATH/ROAD must keep cells against later courtyard/plaza plates even when
                    // gravity remaps (gravel→cobblestone) make materials identical — otherwise the plate
                    // soft-steals ownership and last-write-wins in the patch list covers the path.
                    if (approachPathKeepsAgainstSitePlate(prev.writerType(), type)) {
                        return Optional.of(new Conflict(pos, prev.writerType(), prev.targetBlock(),
                                type, p.targetBlock(), "approach_path_keeps_site_plate"));
                    }
                    // Same material: replace ownership with current writer only (no privilege inherit).
                    // Retain originalOwner so interlock grants cannot leak A→B→C.
                    placeMap.put(pos, new PlaceRecord(type, p.targetBlock(), writer,
                            prev.originalOwner() != null ? prev.originalOwner() : prev.owner(),
                            writeRole));
                    removeSet.remove(pos);
                    continue;
                }
                // Same component emit: later patches win (MASS may place footing then wall at one cell).
                if (sameComponentIdentity(writer, prev.owner())) {
                    placeMap.put(pos, new PlaceRecord(type, p.targetBlock(), writer,
                            prev.originalOwner() != null ? prev.originalOwner() : writer,
                            writeRole));
                    removeSet.remove(pos);
                    continue;
                }
                // Attached / colliding chimney shafts pierce host mass, roof, and façade openings
                // on the same cell (terrain case_1: house_chimney vs house_windows at wall attach).
                String prevType = prev.writerType() == null ? "" : prev.writerType();
                boolean chimneyFooting = false;
                if (writer != null) {
                    chimneyFooting = "CHIMNEY".equals(type)
                            && (Set.of("FOUNDATION", "ROOF", "ROOF_STRUCTURE").contains(prevType)
                                || OPENING_WRITERS.contains(prevType)
                                || (prev.owner() != null && prev.owner().params() != null
                                    && bindsToOwner(writer,
                                        prev.owner().params().get("component_id") == null ? null
                                                : String.valueOf(prev.owner().params().get("component_id")).trim(),
                                        prev.owner().params().get("host_id") == null ? null
                                                : String.valueOf(prev.owner().params().get("host_id")).trim())
                                    && Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_ANCILLARY", "TOWER",
                                            "FOUNDATION", "ROOF", "ROOF_STRUCTURE").contains(prevType))
                                || (prev.owner() != null
                                    && java.util.Objects.equals(writer.slotId(), prev.owner().slotId())
                                    && Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_ANCILLARY", "TOWER",
                                            "FOUNDATION", "ROOF", "ROOF_STRUCTURE").contains(prevType))
                                // Unbound industrial stacks still need to pierce adjacent masses/roofs.
                                || (writer.params() != null
                                    && writer.params().get("host_id") == null
                                    && writer.params().get("hostId") == null
                                    && Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "MASS_ANCILLARY", "TOWER",
                                            "FOUNDATION", "ROOF", "ROOF_STRUCTURE").contains(prevType)));
                }
                boolean gateOnPath = "GATE".equals(type)
                        && prev.writerType() != null
                        && GATE_PATH_SURFACES.contains(prev.writerType());
                boolean sameSlotRoofJoin = false;
                if (writer != null) {
                    sameSlotRoofJoin = isScopedRoofJoin(writer, type, prev, pos, offset);
                }
                // Cross-slot compound join: a roof may reseal foreign MASS/TOWER cells
                // that lie inside its own footprint (link corridor meeting a hall wall).
                boolean compoundRoofMassReseal = isCompoundRoofMassReseal(writer, type, prev, pos, offset);
                // MASS_SECONDARY may REMOVE (carve) host cells via isHostedMassSecondaryCarve,
                // but PLACE overwrite still requires a seam/plate/tier join — otherwise interior
                // tiers and unrelated secondary masses punch through the host body.
                // Patches passed to validate/commit are already in plan-space (emit applies
                // slotAnchor before validate). {@code slotOffset} is the same frame's origin for
                // dormer envelopes — do NOT add it again to authorized-cell probes.
                boolean intentionalInterlockPeer = isIntentionalInterlockPeerJoin(writer, prev, pos);
                if (approachPathKeepsAgainstSitePlate(prev.writerType(), type)
                        || (!overwriteOk && !chimneyFooting && !gateOnPath && !sameSlotRoofJoin
                        && !compoundRoofMassReseal
                        && !intentionalInterlockPeer
                        && !connectorAccess.contains(pos)
                        && !isHostedStructuralJoin(writer, prev) && !isHostedStairJoin(writer, prev, pos)
                        && !isBoundUpperMassSeam(writer, prev, pos)
                        && !isHostedDormerRoofJoin(writer, prev, pos, offset)
                        && !isSameSlotCrownPeerJoin(writer, prev, pos)
                        && !isSoftFoliageOverRail(writer, prev, p.targetBlock())
                        && !isLightFixtureOverOpening(writer, prev, p.targetBlock()))) {
                    return Optional.of(new Conflict(pos, prev.writerType(), prev.targetBlock(),
                            type, p.targetBlock(),
                            approachPathKeepsAgainstSitePlate(prev.writerType(), type)
                                    ? "approach_path_keeps_site_plate"
                                    : "unauthorized_place_overwrite"));
                }
            }
            Component original = prev != null && prev.originalOwner() != null
                    ? prev.originalOwner()
                    : (prev != null ? prev.owner() : writer);
            placeMap.put(pos, new PlaceRecord(type, p.targetBlock(), writer, original, writeRole));
            removeSet.remove(pos);
        }
        return Optional.empty();
    }

    static String canonical(String target) {
        return com.formacraft.common.palette.dynamic.ExplicitMaterialPolicy.canonical(target);
    }

    /** Authored approach routes keep ground cells against later garden/plaza plates. */
    static boolean approachPathKeepsAgainstSitePlate(String previousWriter, String writerType) {
        if (previousWriter == null || writerType == null) return false;
        if (!Set.of("PATH", "ROAD").contains(previousWriter)) return false;
        return Set.of("COURTYARD", "COURTYARD_SPACE", "PLAZA", "PAVING").contains(writerType);
    }

    /**
     * Dormer geometry may intersect only its explicitly named roof in the same slot,
     * and only inside the dormer footprint column down to that roof's vertical band.
     * {@code pos} and the envelope share the same plan frame (component local + slotOffset).
     */
    private static boolean isHostedDormerRoofJoin(
            Component writer, PlaceRecord previous, BlockPos pos, BlockPos slotOffset) {
        if (!ComponentSatelliteAligner.isDormer(writer) || previous == null || previous.owner() == null
                || !ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(previous.writerType()))
                || !java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) return false;
        String host = ComponentPlanTypes.getParamString(writer.params(), "host_id", "hostId");
        if (host == null || !host.equals(ComponentPlanTypes.getParamString(previous.owner().params(), "component_id"))) {
            return false;
        }
        return isWithinDormerRoofJoinEnvelope(writer, previous.owner(), pos, slotOffset);
    }

    /** Footprint column of the dormer, vertically spanning the host roof up through the dormer body. */
    private static boolean isWithinDormerRoofJoinEnvelope(
            Component dormer, Component roof, BlockPos pos, BlockPos slotOffset) {
        if (dormer == null || dormer.dimensions() == null || pos == null) {
            return false;
        }
        var origin = ComponentPlanCompiler.resolveMassOrigin(dormer);
        if (origin == null) {
            return false;
        }
        var dims = dormer.dimensions();
        int ox = slotOffset == null ? 0 : slotOffset.getX();
        int oy = slotOffset == null ? 0 : slotOffset.getY();
        int oz = slotOffset == null ? 0 : slotOffset.getZ();
        int marginXZ = 1;
        int minX = origin.x() + ox - marginXZ;
        int maxX = origin.x() + ox + Math.max(0, dims.width() - 1) + marginXZ;
        int minZ = origin.z() + oz - marginXZ;
        int maxZ = origin.z() + oz + Math.max(0, dims.depth() - 1) + marginXZ;
        if (pos.getX() < minX || pos.getX() > maxX || pos.getZ() < minZ || pos.getZ() > maxZ) {
            return false;
        }
        int dormerTop = origin.y() + oy + Math.max(0, dims.height() - 1) + 1;
        int roofBottom = origin.y() + oy - 16;
        if (roof != null) {
            var roofOrigin = ComponentPlanCompiler.resolveMassOrigin(roof);
            if (roofOrigin != null) {
                roofBottom = roofOrigin.y() + oy - 1;
            }
        }
        return pos.getY() >= roofBottom && pos.getY() <= dormerTop;
    }

    private static boolean isBoundUpperMassSeam(Component writer, PlaceRecord previous, BlockPos pos) {
        if (writer == null || writer.params() == null || previous.owner() == null || previous.owner().params() == null
                || writer.componentType() == null || !writer.componentType().startsWith("MASS")
                || previous.owner().componentType() == null || !previous.owner().componentType().startsWith("MASS")) {
            return false;
        }
        var owner = previous.owner();
        String ownerId = owner.params().get("component_id") == null ? null
                : String.valueOf(owner.params().get("component_id")).trim();
        String ownerHost = owner.params().get("host_id") == null ? null
                : String.valueOf(owner.params().get("host_id")).trim();
        boolean sameSlot = java.util.Objects.equals(writer.slotId(), owner.slotId());
        // Stacked villa_upper / tower_belfry may omit host_id; same-slot Y seam is enough.
        if (!bindsToOwner(writer, ownerId, ownerHost) && !sameSlot) return false;
        // Host-bound setbacks may span distinct slot labels in one compound frame.
        var upper = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(writer);
        var lower = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(owner);
        if (upper == null || lower == null) return false;
        if (pos.getX() < upper.minX() || pos.getX() >= upper.maxX()
                || pos.getZ() < upper.minZ() || pos.getZ() >= upper.maxZ()
                || pos.getY() < upper.minY() || pos.getY() >= upper.maxY()) {
            return false;
        }
        boolean nested = upper.minX() >= lower.minX() && upper.maxX() <= lower.maxX()
                && upper.minZ() >= lower.minZ() && upper.maxZ() <= lower.maxZ();
        // Satellite eaves / overflow repair can overhang the host by 1–2 cells while still
        // being an authored setback tier — allow a small nest tolerance for that path only.
        boolean nestedLoose = upper.minX() >= lower.minX() - 2 && upper.maxX() <= lower.maxX() + 2
                && upper.minZ() >= lower.minZ() - 2 && upper.maxZ() <= lower.maxZ() + 2;
        // A bound cap may inset into the upper half of a solid sculptural body, never a habitable shell.
        boolean solidCap = Boolean.FALSE.equals(owner.params().get("hollow"))
                && !owner.params().containsKey("floor_count")
                && Set.of("circle", "sphere").contains(String.valueOf(owner.params().get("shape")))
                && upper.minY() >= lower.minY() + (lower.maxY() - lower.minY()) / 2;
        // Top seam: upper sits on the host crown.
        boolean seam = upper.minY() >= lower.maxY() - 1
                && pos.getY() >= lower.maxY() - 1 && pos.getY() <= lower.maxY();
        // Nested setback / stacked tier: hosted mass starts above the prior mass floor and may
        // replace cells only inside its own AABB (pos already gated above). Same-root tier plates
        // can overhang after eaves expansion — XZ overlap + host bind is enough.
        boolean stackCue = writer.params().containsKey("tier_index")
                || owner.params().containsKey("tier_index")
                || "plate".equalsIgnoreCase(String.valueOf(writer.params().get("extrude_mode")))
                || "plate".equalsIgnoreCase(String.valueOf(owner.params().get("extrude_mode")));
        boolean xzOverlap = upper.minX() < lower.maxX() && upper.maxX() > lower.minX()
                && upper.minZ() < lower.maxZ() && upper.maxZ() > lower.minZ();
        boolean nestedSetback = upper.minY() > lower.minY()
                && (nestedLoose || (stackCue && xzOverlap));
        if (!sameSlot && !nestedSetback) return false;
        return ((solidCap || seam) && nested) || nestedSetback;
    }

    /**
     * Bridge piers / secondary supports may carve cells of their host deck or abutment
     * without a blanket allow_carve grant (common LLM bridge composition).
     */
    private static boolean isHostedMassSecondaryCarve(Component writer, PlaceRecord previous) {
        if (writer == null || writer.params() == null || previous.owner() == null
                || previous.owner().params() == null
                || !"MASS_SECONDARY".equalsIgnoreCase(writer.componentType())) {
            return false;
        }
        Object ownerId = previous.owner().params().get("component_id");
        String ownerIdStr = ownerId == null ? null : String.valueOf(ownerId).trim();
        Object ownerHost = previous.owner().params().get("host_id");
        String ownerHostStr = ownerHost == null ? null : String.valueOf(ownerHost).trim();
        if (!bindsToOwner(writer, ownerIdStr, ownerHostStr)) return false;
        return Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "FOUNDATION", "KEEP")
                .contains(previous.writerType() == null ? "" : previous.writerType());
    }

    /**
     * Terrace planters / foliage may soft-overwrite same-host railings (iron_bars/chains)
     * without a hard occupancy conflict — common cyberpunk balcony composition.
     */
    private static boolean isSoftFoliageOverRail(Component writer, PlaceRecord previous, String nextBlock) {
        if (writer == null || previous == null || previous.owner() == null) return false;
        // Prefer canonical IDs, but fall back to raw strings — registry parse can miss aliases.
        String nextCanon = canonical(nextBlock);
        String prevCanon = canonical(previous.targetBlock());
        String n = (nextCanon != null ? nextCanon : String.valueOf(nextBlock)).toLowerCase(Locale.ROOT);
        String p = (prevCanon != null ? prevCanon : String.valueOf(previous.targetBlock())).toLowerCase(Locale.ROOT);
        boolean foliage = n.contains("leaves") || n.contains("leaf") || n.contains("azalea")
                || n.contains("vine") || n.contains("moss") || n.contains("flower")
                || n.contains("plant") || n.contains("sapling");
        boolean rail = p.contains("iron_bars") || p.contains("iron_bar") || p.contains("chain")
                || p.contains("fence") || p.contains("pane");
        if (!foliage || !rail) return false;
        String writerType = writer.componentType() == null ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        if (!(writerType.contains("DECOR") || writerType.contains("FACADE") || writerType.contains("TERRACE")
                || writerType.contains("BALCONY") || writerType.contains("PRIMITIVE"))) {
            return false;
        }
        Object writerHost = writer.params() == null ? null : writer.params().get("host_id");
        if (writerHost == null && writer.params() != null) writerHost = writer.params().get("hostId");
        Object prevHost = previous.owner().params() == null ? null : previous.owner().params().get("host_id");
        if (prevHost == null && previous.owner().params() != null) {
            prevHost = previous.owner().params().get("hostId");
        }
        Object prevId = previous.owner().params() == null ? null : previous.owner().params().get("component_id");
        if (writerHost != null && (writerHost.equals(prevHost) || writerHost.equals(prevId))) {
            return true;
        }
        return java.util.Objects.equals(writer.slotId(), previous.owner().slotId());
    }

    private static boolean isHostedStructuralJoin(Component writer, PlaceRecord previous) {
        if (writer == null || writer.params() == null || previous.owner() == null
                || previous.owner().params() == null) return false;
        Object ownerId = previous.owner().params().get("component_id");
        String ownerIdStr = ownerId == null ? null : String.valueOf(ownerId).trim();
        Object ownerHost = previous.owner().params().get("host_id");
        String ownerHostStr = ownerHost == null ? null : String.valueOf(ownerHost).trim();
        if (!bindsToOwner(writer, ownerIdStr, ownerHostStr)) {
            if (sameBuildingStructuralDetailJoin(writer, previous)) {
                return true;
            }
            // Same-slot pier/leg into a coplanar podium (no host_id on the leg).
            return sameSlotPierJoin(writer, previous);
        }
        boolean bridge = com.formacraft.common.generation.component.util.HostedPlateOccupancy
                .isBridgePlate(writer.params());
        boolean hostBoundAccessory = isHostBoundAccessory(writer);
        // Bridges may join either endpoint mass even when slot_id differs across dual masses.
        if (!bridge && !hostBoundAccessory
                && !java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) {
            return false;
        }
        if ("MASS_SECONDARY".equalsIgnoreCase(writer.componentType()) && writer.params().containsKey("tier_index")) {
            var tier = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(writer);
            var base = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(previous.owner());
            // Top-crown only here — mid-body setbacks go through isBoundUpperMassSeam (pos-gated).
            if (tier != null && base != null && tier.minY() >= base.maxY() - 1) return true;
        }
        if (!Set.of("MASS_MAIN", "MAIN_MASS", "MASS_WING", "SIDE_WING", "MASS_SECONDARY", "MASS_ANCILLARY",
                "TOWER", "TOWER_BASE", "TOWER_MID", "TOWER_TOP", "FOUNDATION", "BALCONY", "TERRACE", "DECOR_DETAIL", "ROOF", "ASSEMBLY",
                "FENCE_OR_WALL", "FENCE")
                .contains(previous.writerType())) return false;
        // Bound structural/detail parts may join their own building. The surface
        // ledger still protects roofs and openings from decoration; REMOVE uses
        // the separate stair/carve rules.
        String writerType = writer.componentType().toUpperCase(Locale.ROOT);
        // Final Gate: mutual junction peers must not use host-bind structural join to
        // bypass JunctionGrantIndex — only isScopedRoofJoin (allowsCell) authorizes peers.
        // Non-peer stacked roofs that share a host (pagoda/stupa eaves) still join here.
        String prevWt = previous.writerType() == null ? "" : previous.writerType();
        if (Set.of("ROOF", "ROOF_STRUCTURE").contains(writerType)
                && Set.of("ROOF", "ROOF_STRUCTURE").contains(prevWt)) {
            String wid = componentIdOf(writer);
            String pid = componentIdOf(previous.owner());
            if (!wid.isEmpty() && !pid.isEmpty()
                    && peerIdsOf(writer).contains(pid)
                    && peerIdsOf(previous.owner()).contains(wid)) {
                return false;
            }
        }
        if (Set.of("ROOF", "ROOF_STRUCTURE", "CROWN", "CUPOLA", "DOME",
                "BALCONY", "TERRACE", "DECOR_DETAIL", "TOWER", "TOWER_BASE", "TOWER_MID", "TOWER_TOP", "CHIMNEY", "GATE",
                "ENTRANCE_CANOPY", "PRIMITIVE", "SHAPE", "ASSEMBLY")
                .contains(writerType)) {
            return true;
        }
        if ("MASS_SECONDARY".equalsIgnoreCase(writer.componentType())
                && "plate".equalsIgnoreCase(String.valueOf(writer.params().get("extrude_mode")))) {
            return true;
        }
        // GEOMETRY: a hosted MASS_SECONDARY with strictly distinct footprint/height tiering
        // (either a narrower rising tower/turret emerging above the host, or a wider shorter
        // wraparound base porch/aisle around a taller core shaft) is an integral structural join.
        if ("MASS_SECONDARY".equalsIgnoreCase(writer.componentType())
                && !writer.params().containsKey("tier_index")) {
            var sub = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(writer);
            var host = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(previous.owner());
            if (sub != null && host != null) {
                long subArea = (long) Math.max(1, sub.maxX() - sub.minX() + 1) * Math.max(1, sub.maxZ() - sub.minZ() + 1);
                long hostArea = (long) Math.max(1, host.maxX() - host.minX() + 1) * Math.max(1, host.maxZ() - host.minZ() + 1);
                boolean narrowerRising = sub.maxY() > host.maxY() && subArea < hostArea;
                boolean widerWraparoundBase = sub.maxY() < host.maxY() && subArea > hostArea;
                if (narrowerRising || widerWraparoundBase) {
                    return true;
                }
            }
        }
        // Dual-host corridors / enclosed connectors may overwrite either endpoint mass
        // (generator often extrudes a few cells past the declared AABB toward target_host).
        boolean dualHost = writer.params().containsKey("target_host_id")
                || writer.params().containsKey("targetHostId");
        return dualHost && writerType.startsWith("MASS");
    }

    private static boolean isHostBoundAccessory(Component writer) {
        String writerTypeEarly = writer.componentType() == null
                ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        // Host-bound roofs/terraces often live on a dedicated *_roof slot while the mass
        // stays on the building slot — host_id is the authority, not slot equality.
        boolean hostBoundAccessory = Set.of("ROOF", "ROOF_STRUCTURE", "CROWN", "CUPOLA", "DOME",
                        "BALCONY", "TERRACE", "DECOR_DETAIL", "CHIMNEY", "GATE",
                        "PRIMITIVE", "SHAPE")
                .contains(writerTypeEarly);
        return hostBoundAccessory;
    }

    /**
     * Castle compound spires are hosted on a corner tower but may reseal cells a peer keep/roof
     * previously claimed inside the crown's own AABB (shared material ownership steal).
     */
    private static boolean isSameSlotCrownPeerJoin(Component writer, PlaceRecord previous, BlockPos pos) {
        if (writer == null || previous == null || previous.owner() == null || pos == null) return false;
        String wt = writer.componentType() == null ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        if (!Set.of("CROWN", "CUPOLA", "DOME").contains(wt)) return false;
        if (!java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) return false;
        String pt = previous.writerType() == null ? "" : previous.writerType();
        if (!Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "TOWER", "FOUNDATION",
                "ROOF", "ROOF_STRUCTURE").contains(pt)) {
            return false;
        }
        var crown = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(writer);
        if (crown == null) return false;
        return pos.getX() >= crown.minX() && pos.getX() <= crown.maxX()
                && pos.getY() >= crown.minY() && pos.getY() <= crown.maxY()
                && pos.getZ() >= crown.minZ() && pos.getZ() <= crown.maxZ();
    }

    /**
     * Landmark piers / tower legs often omit host_id but sit in the same slot as the podium
     * and overlap its footprint at the shared floor band.
     */
    private static boolean sameSlotPierJoin(Component writer, PlaceRecord previous) {
        if (writer.params().containsKey("host_id") || writer.params().containsKey("hostId")) {
            return false;
        }
        if (!java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) {
            return false;
        }
        String wt = writer.componentType() == null ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        String pt = previous.writerType() == null ? "" : previous.writerType();
        var upper = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(writer);
        var lower = com.formacraft.common.generation.component.util.ComponentFootprintUtil.bounds(previous.owner());
        if (upper == null || lower == null) return false;
        boolean xzOverlap = upper.minX() < lower.maxX() && upper.maxX() > lower.minX()
                && upper.minZ() < lower.maxZ() && upper.maxZ() > lower.minZ();
        // Pagoda / stacked keeps: inset upper MASS_MAIN on the same slot may reseal the lower
        // crown without host_id (tiers are peers with distinct building_id values).
        if (Set.of("MASS_MAIN", "MAIN_MASS").contains(wt)
                && Set.of("MASS_MAIN", "MAIN_MASS").contains(pt)) {
            boolean nestedInset = upper.minX() >= lower.minX() && upper.maxX() <= lower.maxX()
                    && upper.minZ() >= lower.minZ() && upper.maxZ() <= lower.maxZ();
            boolean stacked = upper.minY() >= lower.minY() + (lower.maxY() - lower.minY()) / 2
                    && upper.minY() <= lower.maxY() + 2;
            return nestedInset && stacked && xzOverlap;
        }
        // Peer MASS_MAIN bodies must still conflict — pier join is for legs/supports only.
        boolean pierWriter = wt.startsWith("MASS") || "TOWER".equals(wt);
        if (!pierWriter || !Set.of("MASS_MAIN", "MAIN_MASS", "MASS_SECONDARY", "FOUNDATION").contains(pt)) {
            return false;
        }
        // Shared floor band (pier rising from the podium deck).
        boolean sharedFloor = upper.minY() <= lower.maxY() && upper.minY() >= lower.minY() - 1;
        return xzOverlap && sharedFloor;
    }

    /**
     * Pair-scoped intentional interlock (Phase 02.2.1 / 02.3.3 / 02.3.3.1 Task F).
     * Writer may overwrite previous only when:
     * <ul>
     *   <li>mutual peers with <em>current</em> owner, and</li>
     *   <li>mutual peers with <em>original</em> owner (anti A→B→C leakage), and</li>
     *   <li>cell ∈ authorized junction/interlock cell set (when stamped).</li>
     * </ul>
     * Component-wide {@code allow_patch_overwrite} is not used for this path.
     */
    /** REMOVE authorized by JunctionGrantIndex CARVE cells (02.4.1 A4). */
    static boolean isJunctionCarveAuthorized(Component writer, PlaceRecord previous, BlockPos planCell) {
        if (writer == null || previous == null || previous.owner() == null || planCell == null) return false;
        String writerId = componentIdOf(writer);
        String prevId = componentIdOf(previous.owner());
        if (writerId.isEmpty() || prevId.isEmpty()) return false;
        if (!MassBooleanComposition.inPackRange3(planCell.getX(), planCell.getY(), planCell.getZ())) {
            return false;
        }
        if (!JunctionGrantIndex.isActive() || !JunctionGrantIndex.hasPair(writerId, prevId)) {
            return false;
        }
        long key = MassBooleanComposition.pack3(planCell.getX(), planCell.getY(), planCell.getZ());
        return JunctionGrantIndex.allowsCell(writerId, prevId, key, JunctionGrantIndex.Op.CARVE);
    }

    static boolean isIntentionalInterlockPeerJoin(Component writer, PlaceRecord previous) {
        return isIntentionalInterlockPeerJoin(writer, previous, null);
    }

    static boolean isIntentionalInterlockPeerJoin(Component writer, PlaceRecord previous, BlockPos planCell) {
        if (writer == null || previous == null || previous.owner() == null) return false;
        if (writer.params() == null || previous.owner().params() == null) return false;
        String writerId = componentIdOf(writer);
        String prevId = componentIdOf(previous.owner());
        if (writerId.isEmpty() || prevId.isEmpty()) return false;
        // Mutual with current owner.
        if (!peerIdsOf(writer).contains(prevId) || !peerIdsOf(previous.owner()).contains(writerId)) {
            return false;
        }
        // Mutual with original owner — B overwrite does not authorize C vs A.
        Component original = previous.originalOwner() != null ? previous.originalOwner() : previous.owner();
        String originalId = componentIdOf(original);
        if (!originalId.isEmpty() && !originalId.equals(prevId)) {
            if (!peerIdsOf(writer).contains(originalId) || !peerIdsOf(original).contains(writerId)) {
                return false;
            }
        }
        // Pair-scoped cell authority (02.3.4 A3): JunctionGrantIndex is source of truth.
        // Empty registered grant = deny. Missing grant + mutual peers = legacy volume interlock
        // only when no pair was registered for this edge.
        if (planCell != null) {
            if (!MassBooleanComposition.inPackRange3(planCell.getX(), planCell.getY(), planCell.getZ())) {
                return false;
            }
            long key = MassBooleanComposition.pack3(planCell.getX(), planCell.getY(), planCell.getZ());
            if (JunctionGrantIndex.isActive() && JunctionGrantIndex.hasPair(writerId, prevId)) {
                return JunctionGrantIndex.allowsCell(
                        writerId, prevId, key, JunctionGrantIndex.Op.OVERWRITE);
            }
            // Legacy peer-only path when no compile grant index entry exists.
            Set<Long> auth = authorizedCellsOf(writer);
            Set<Long> authPrev = authorizedCellsOf(previous.owner());
            if (!auth.isEmpty() || !authPrev.isEmpty()) {
                // Non-empty component stamps still require membership; empty side ≠ allow-all.
                boolean inWriter = !auth.isEmpty() && auth.contains(key);
                boolean inPrev = !authPrev.isEmpty() && authPrev.contains(key);
                if (auth.isEmpty()) inWriter = inPrev;
                if (authPrev.isEmpty()) inPrev = inWriter;
                return inWriter && inPrev;
            }
            // Active grant scope without a pair entry → deny (Task E); no volume-wide allow.
            if (JunctionGrantIndex.isActive()) {
                return false;
            }
        }
        // Missing plan cell under active grants → deny. Outside grant scope keep mutual peer.
        return !JunctionGrantIndex.isActive();
    }

    /** Compat: component-level stamp list (prefer JunctionGrantIndex). */
    private static Set<Long> authorizedCellsOf(Component c) {
        Set<Long> out = new HashSet<>();
        if (c == null || c.params() == null) return out;
        Object raw = c.params().get("compiler_junction_authorized_cells");
        if (raw == null) raw = c.params().get("intentional_interlock_cells");
        if (!(raw instanceof java.util.Collection<?> col)) return out;
        for (Object o : col) {
            if (o instanceof Number n) out.add(n.longValue());
            else if (o != null) {
                try {
                    out.add(Long.parseLong(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    private static String componentIdOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object id = c.params().get("component_id");
        if (id == null) id = c.params().get("componentId");
        return id == null ? "" : String.valueOf(id).trim();
    }

    /** Multi-peer set: single peer_id plus peer_ids list (Phase 02.3.3 Task F). */
    private static java.util.Set<String> peerIdsOf(Component c) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (c == null || c.params() == null) return out;
        String single = peerIdOf(c);
        if (!single.isEmpty()) out.add(single);
        Object raw = c.params().get("intentional_interlock_peer_ids");
        if (raw == null) raw = c.params().get("intentionalInterlockPeerIds");
        if (raw instanceof java.util.Collection<?> col) {
            for (Object o : col) {
                if (o == null) continue;
                String s = String.valueOf(o).trim();
                if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) out.add(s);
            }
        }
        // Phase 02.4.2.2-C.1: roof junction peers are occupancy peers for scoped grants.
        Object roofPeer = c.params().get("roof_junction_peer_id");
        if (roofPeer == null) roofPeer = c.params().get("roofJunctionPeerId");
        if (roofPeer != null) {
            String s = String.valueOf(roofPeer).trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) out.add(s);
        }
        Object byPeer = c.params().get("roof_junction_by_peer");
        if (byPeer == null) byPeer = c.params().get("roofJunctionByPeer");
        if (byPeer instanceof Map<?, ?> map) {
            for (Object k : map.keySet()) {
                if (k == null) continue;
                String s = String.valueOf(k).trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    private static String peerIdOf(Component c) {
        if (c == null || c.params() == null) return "";
        Object peer = c.params().get("intentional_interlock_peer_id");
        if (peer == null) peer = c.params().get("intentionalInterlockPeerId");
        return peer == null ? "" : String.valueOf(peer).trim();
    }

    /**
     * True when both sides share a non-blank authored {@code component_id}.
     * Reference equality alone must not grant overwrite — same-material ownership transfer
     * must not inherit privilege across separate validate/accept calls that reuse a Component instance.
     */
    private static boolean sameComponentIdentity(Component a, Component b) {
        if (a == null || b == null) return false;
        if (a.params() == null || b.params() == null) return false;
        Object aid = a.params().get("component_id");
        if (aid == null) aid = a.params().get("componentId");
        Object bid = b.params().get("component_id");
        if (bid == null) bid = b.params().get("componentId");
        if (aid == null || bid == null) return false;
        String as = String.valueOf(aid).trim();
        String bs = String.valueOf(bid).trim();
        return !as.isEmpty() && as.equals(bs);
    }

    private static boolean hasNonBlankParam(Map<String, Object> params, String key) {
        if (params == null || key == null) return false;
        Object raw = params.get(key);
        if (raw == null) return false;
        String s = String.valueOf(raw).trim();
        return !s.isEmpty() && !"null".equalsIgnoreCase(s);
    }

    private static boolean sameBuildingStructuralDetailJoin(Component writer, PlaceRecord previous) {
        if (writer == null || writer.params() == null || previous == null
                || previous.owner() == null || previous.owner().params() == null) {
            return false;
        }
        if (!java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) {
            return false;
        }
        String writerType = writer.componentType() == null ? "" : writer.componentType().toUpperCase(Locale.ROOT);
        if (!Set.of("PRIMITIVE", "SHAPE", "ASSEMBLY", "TOWER_BASE", "TOWER_MID", "TOWER_TOP", "DECOR_DETAIL", "CUPOLA", "DOME", "CROWN")
                .contains(writerType)) {
            return false;
        }
        String prevType = previous.writerType() == null ? "" : previous.writerType();
        if (!Set.of("MASS_MAIN", "MAIN_MASS", "MASS_WING", "SIDE_WING", "MASS_SECONDARY", "MASS_ANCILLARY",
                "TOWER", "TOWER_BASE", "TOWER_MID", "TOWER_TOP", "FOUNDATION", "BALCONY", "TERRACE", "DECOR_DETAIL", "ROOF", "ASSEMBLY", "PRIMITIVE")
                .contains(prevType)) {
            return false;
        }
        Object wb = writer.params().get("building_id");
        Object pb = previous.owner().params().get("building_id");
        if (wb == null || pb == null) return false;
        String wbs = String.valueOf(wb).trim();
        String pbs = String.valueOf(pb).trim();
        return !wbs.isEmpty() && !"null".equalsIgnoreCase(wbs) && wbs.equals(pbs);
    }

    private static boolean bindsToOwner(Component writer, String ownerId, String ownerHost) {
        // Params may carry non-String scalars after JSON/repair rewrites — compare via String.valueOf.
        Object host = writer.params().get("host_id");
        if (host == null) host = writer.params().get("hostId");
        if (host != null) {
            String id = String.valueOf(host).trim();
            if (!id.isEmpty() && !"null".equalsIgnoreCase(id)
                    && (id.equals(ownerId) || id.equals(ownerHost))) {
                return true;
            }
        }
        Object target = writer.params().get("target_host_id");
        if (target == null) {
            target = writer.params().get("targetHostId");
        }
        if (target == null) return false;
        String tid = String.valueOf(target).trim();
        return !tid.isEmpty() && !"null".equalsIgnoreCase(tid)
                && (tid.equals(ownerId) || tid.equals(ownerHost));
    }

    private static boolean isHostedStairJoin(Component writer, PlaceRecord previous, BlockPos pos) {
        if (!com.formacraft.server.generation.component.impl.StraightStairComponentGenerator.accepts(writer)
                || writer.params() == null || previous.owner() == null || previous.owner().params() == null) return false;
        boolean exterior = Boolean.TRUE.equals(writer.params().get("exterior"));
        Object target = writer.params().get("target_host_id");
        Object prevHost = previous.owner().params().get("host_id");
        Object prevId = previous.owner().params().get("component_id");
        Object prevBuilding = previous.owner().params().get("building_id");
        if (target instanceof String targetId && !targetId.isBlank()) {
            if (targetId.equals(prevHost) || targetId.equals(prevId)) {
                if (Set.of("TERRACE", "BALCONY", "ROOF", "ROOF_STRUCTURE", "FOUNDATION", "DECOR_DETAIL",
                        "MASS_MAIN", "MAIN_MASS", "TOWER", "MASS_SECONDARY").contains(previous.writerType())) {
                    return !exterior || !isRoofWriter(previous.writerType())
                            || withinExteriorStairEnvelope(writer, pos);
                }
            }
            if (targetId.equals(prevHost)
                    && (Set.of("TERRACE", "BALCONY").contains(previous.writerType())
                        || "MASS_SECONDARY".equals(previous.writerType())
                            && "plate".equals(previous.owner().params().get("extrude_mode")))) return true;
        }
        // Exterior corridor enclosures may open across slots; roofs need host link + envelope.
        if (exterior) {
            if ("DECOR_DETAIL".equals(previous.writerType())
                    && Boolean.TRUE.equals(previous.owner().params().get("corridor_enclosure"))) {
                return true;
            }
            if (isRoofWriter(previous.writerType()) && exteriorRoofLinked(writer, prevHost, prevId, prevBuilding)
                    && withinExteriorStairEnvelope(writer, pos)) {
                return true;
            }
        }
        Object host = writer.params().get("host_id");
        if (!(host instanceof String id) || id.isBlank()) return false;
        if (!java.util.Objects.equals(writer.slotId(), previous.owner().slotId())) return false;
        Object building = writer.params().get("building_id");
        if (building != null && building.equals(prevBuilding)
                && Set.of("ROOF", "FOUNDATION", "MASS_SECONDARY", "TERRACE", "BALCONY", "DECOR_DETAIL").contains(previous.writerType())) {
            return !exterior || !isRoofWriter(previous.writerType()) || withinExteriorStairEnvelope(writer, pos);
        }
        if (Set.of("MASS_MAIN", "MAIN_MASS", "TOWER", "MASS_SECONDARY").contains(previous.writerType())
                && !"plate".equals(previous.owner().params().get("extrude_mode")))
            return id.equals(prevId);
        // Interior stairs must open through host walls without aborting the whole plan.
        if (Set.of("WALL", "WALL_SEGMENT", "PRIMITIVE").contains(previous.writerType())
                && (id.equals(prevId) || id.equals(prevHost))) {
            return true;
        }
        boolean softJoin = (Set.of("TERRACE", "BALCONY", "FOUNDATION", "DECOR_DETAIL", "ROOF").contains(previous.writerType())
                || ("MASS_SECONDARY".equals(previous.writerType())
                    && "plate".equals(previous.owner().params().get("extrude_mode"))))
                && id.equals(prevHost);
        if (!softJoin) return false;
        return !exterior || !isRoofWriter(previous.writerType()) || withinExteriorStairEnvelope(writer, pos);
    }

    private static boolean isRoofWriter(String writerType) {
        return "ROOF".equals(writerType) || "ROOF_STRUCTURE".equals(writerType);
    }

    /**
     * Final Gate: same-slot roof join scoped to host attach band / junction grants.
     * Mutual peers alone do not bypass {@link JunctionGrantIndex}.
     */
    private static boolean isScopedRoofJoin(
            Component writer, String type, PlaceRecord prev, BlockPos pos, BlockPos slotOffset
    ) {
        if (writer == null || prev == null || prev.owner() == null || pos == null) return false;
        if (!Set.of("ROOF", "ROOF_STRUCTURE").contains(type)) return false;
        if (!java.util.Objects.equals(writer.slotId(), prev.owner().slotId())) return false;
        String prevWriter = prev.writerType() == null ? "" : prev.writerType();
        BlockPos offset = slotOffset == null ? BlockPos.ORIGIN : slotOffset;
        int lx = pos.getX() - offset.getX();
        int ly = pos.getY() - offset.getY();
        int lz = pos.getZ() - offset.getZ();

        boolean massLike = prevWriter.startsWith("MASS")
                || "TOWER".equals(prevWriter)
                || "FOUNDATION".equals(prevWriter)
                || OPENING_WRITERS.contains(prevWriter)
                || "GATE".equals(prevWriter)
                || "GATE_STRUCTURE".equals(prevWriter);
        if (massLike) {
            String ownerId = componentIdOf(prev.owner());
            Object ownerHost = prev.owner().params() == null ? null : prev.owner().params().get("host_id");
            String ownerHostStr = ownerHost == null ? null : String.valueOf(ownerHost).trim();
            // Hosted roof must bind to this mass/opening host (or same-slot MASS without host is OK).
            boolean hostOk = bindsToOwner(writer, ownerId, ownerHostStr)
                    || (ownerId.isEmpty() && (prevWriter.startsWith("MASS") || "TOWER".equals(prevWriter)
                    || "FOUNDATION".equals(prevWriter)));
            if (!hostOk && OPENING_WRITERS.contains(prevWriter)) {
                // Opening owned by satellite id like mA#entrance — bind via host_id on opening.
                hostOk = bindsToOwner(writer, ownerHostStr, ownerId);
            }
            // Stacked-tier / compound continuity: same-slot foreign MASS/TOWER under this roof's
            // own footprint+attach band may be resealed (GEOMETRY — not peer-roof grant bypass).
            boolean sameSlotForeignMass = !hostOk
                    && (prevWriter.startsWith("MASS") || "TOWER".equals(prevWriter)
                    || "FOUNDATION".equals(prevWriter));
            if (!hostOk && !sameSlotForeignMass) return false;
            var origin = ComponentPlanCompiler.resolveMassOrigin(writer);
            var dims = writer.dimensions();
            if (origin == null || dims == null) return false;
            int attachY = origin.y();
            int thickness = Math.max(1, dims.height());
            int overhang = com.formacraft.common.generation.component.util.ComponentParamParsers
                    .intParam(writer.params(), "eave_overhang");
            if (overhang <= 0) {
                overhang = com.formacraft.common.generation.component.util.ComponentParamParsers
                        .intParam(writer.params(), "overhang");
            }
            if (overhang < 0) overhang = 0;
            // Eaves commonly extend 1 cell beyond authored dims when param omitted.
            if (overhang == 0 && sameSlotForeignMass) overhang = 1;
            if (ly < attachY - 1 || ly > attachY + thickness + 1) return false;
            int w = Math.max(1, dims.width());
            int d = Math.max(1, dims.depth());
            return lx >= origin.x() - overhang && lx < origin.x() + w + overhang
                    && lz >= origin.z() - overhang && lz < origin.z() + d + overhang;
        }

        if (Set.of("ROOF", "ROOF_STRUCTURE").contains(prevWriter)) {
            String wid = componentIdOf(writer);
            String pid = componentIdOf(prev.owner());
            if (wid.isEmpty() || pid.isEmpty()) return false;
            if (!peerIdsOf(writer).contains(pid) || !peerIdsOf(prev.owner()).contains(wid)) {
                return false;
            }
            // Peers must have an exact cell grant — no whole-component bypass.
            if (!JunctionGrantIndex.isActive()) return false;
            if (!MassBooleanComposition.inPackRange3(pos.getX(), pos.getY(), pos.getZ())) return false;
            long key = MassBooleanComposition.pack3(pos.getX(), pos.getY(), pos.getZ());
            return JunctionGrantIndex.allowsCell(wid, pid, key, JunctionGrantIndex.Op.OVERWRITE)
                    || JunctionGrantIndex.allowsCell(wid, pid, key, JunctionGrantIndex.Op.PLACE);
        }
        return false;
    }

    /**
     * Cross-slot compound join: a ROOF may reseal a foreign MASS cell that lies inside the
     * roof's own footprint (Phase 01.9 Task B — oct20 link_corridor meeting exhibition wall).
     * Classification: GEOMETRY — continuity of the roof seal, not an aesthetic override.
     */
    private static boolean isCompoundRoofMassReseal(
            Component writer, String type, PlaceRecord prev, BlockPos planPos, BlockPos slotOffset) {
        if (writer == null || planPos == null || prev == null || prev.owner() == null) return false;
        if (!Set.of("ROOF", "ROOF_STRUCTURE").contains(type)) return false;
        String prevType = prev.writerType() == null ? "" : prev.writerType();
        if (!prevType.startsWith("MASS") && !"TOWER".equals(prevType)) return false;
        // Same-slot case is already covered by sameSlotRoofJoin.
        if (java.util.Objects.equals(writer.slotId(), prev.owner().slotId())) return false;
        var origin = ComponentPlanCompiler.resolveMassOrigin(writer);
        var dims = writer.dimensions();
        if (origin == null || dims == null) return false;
        BlockPos offset = slotOffset == null ? BlockPos.ORIGIN : slotOffset;
        int lx = planPos.getX() - offset.getX();
        int ly = planPos.getY() - offset.getY();
        int lz = planPos.getZ() - offset.getZ();
        if (ly != origin.y()) return false;
        return lx >= origin.x() && lx < origin.x() + Math.max(1, dims.width())
                && lz >= origin.z() && lz < origin.z() + Math.max(1, dims.depth());
    }

    private static boolean exteriorRoofLinked(Component writer, Object prevHost, Object prevId, Object prevBuilding) {
        Object host = writer.params().get("host_id");
        Object target = writer.params().get("target_host_id");
        Object building = writer.params().get("building_id");
        if (host != null && (host.equals(prevHost) || host.equals(prevId))) return true;
        if (target != null && (target.equals(prevHost) || target.equals(prevId))) return true;
        return building != null && (building.equals(prevBuilding) || building.equals(prevHost) || building.equals(prevId));
    }

    /** Endpoint neighborhood of an exterior flight: run + landing, width, clearHeight(+1 transition). */
    static boolean withinExteriorStairEnvelope(Component writer, BlockPos pos) {
        if (writer == null || writer.params() == null || pos == null) return false;
        Object fromObj = writer.params().get("from");
        Object toObj = writer.params().get("to");
        if (!(fromObj instanceof Map<?, ?> from) || !(toObj instanceof Map<?, ?> to)) return false;
        var rp = writer.relativePosition();
        int ox = rp == null ? 0 : rp.x(), oy = rp == null ? 0 : rp.y(), oz = rp == null ? 0 : rp.z();
        int fx = number(from.get("x")), fy = number(from.get("y")), fz = number(from.get("z"));
        int tx = number(to.get("x")), ty = number(to.get("y")), tz = number(to.get("z"));
        int dx = Integer.signum(tx - fx), dz = Integer.signum(tz - fz);
        int run = Math.max(Math.abs(tx - fx), Math.abs(tz - fz));
        int rise = ty - fy;
        int width = number(writer.params().getOrDefault("width", 3));
        int landing = number(writer.params().getOrDefault("landing_length", 1));
        int clear = number(writer.params().getOrDefault("clearHeight",
                writer.params().getOrDefault("clear_h", 2))) + 1;
        for (int sample = 0; sample <= run + Math.max(0, landing); sample++) {
            int stepY = fy + (int) Math.round(rise * (Math.min(run, sample) / (double) Math.max(1, run)));
            for (int side = -width / 2; side < width - width / 2; side++) {
                for (int y = -1; y <= clear; y++) {
                    int px = ox + fx + dx * sample + (dz != 0 ? side : 0);
                    int py = oy + stepY + y;
                    int pz = oz + fz + dz * sample + (dx != 0 ? side : 0);
                    if (pos.getX() == px && pos.getY() == py && pos.getZ() == pz) return true;
                }
            }
        }
        return false;
    }

    private static int number(Object value) {
        if (value instanceof Number n) return n.intValue();
        return new java.math.BigDecimal(String.valueOf(value)).intValueExact();
    }
}
