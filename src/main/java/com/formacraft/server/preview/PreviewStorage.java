package com.formacraft.server.preview;

import com.formacraft.FormacraftMod;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.common.build.PlannedBlock;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.server.build.quality.BuildQualityReport;
import com.formacraft.server.dsl.FbdSourcePlan;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Build 路径预览存储（与 Patch {@link PreviewTicket} 并存，PR-4 <strong>不合并</strong>）。
 * <p>
 * 确认契约：维度 + origin + 结构 digest + generation CAS；确认后一次性消费，防止重放。
 * 冻结不变量见 {@code docs/PREVIEW_UNDO_INVARIANTS.md}。
 */
public class PreviewStorage {
    public record HallChoice(UUID token,long generation,
                             com.formacraft.server.generation.typology.builder.HallRepairReview.Trial trial,
                             boolean repaired) {}
    private static final Map<UUID,HallChoice> hallChoices=new HashMap<>();

    public static HallChoice hallChoice(UUID id) { return hallChoices.get(id); }

    public static HallChoice offerHallChoice(UUID id,long generation,
            com.formacraft.server.generation.typology.builder.HallRepairReview.Trial trial) {
        var meta=metas.get(id);
        if(meta==null || generation!=meta.generation() || trial==null) return null;
        var choice=new HallChoice(UUID.randomUUID(),generation,trial,false);
        hallChoices.put(id,choice);
        return choice;
    }

    public static HallChoice toggleHallChoice(UUID id,UUID token) {
        var old=hallChoices.get(id);
        if(old==null || !old.token().equals(token)) return null;
        var choice=new HallChoice(UUID.randomUUID(),old.generation(),old.trial(),!old.repaired());
        hallChoices.put(id,choice);
        return choice;
    }

    public static boolean dismissHallChoice(UUID id,UUID token) {
        var old=hallChoices.get(id);
        return old!=null && old.token().equals(token) && hallChoices.remove(id,old);
    }

    private static final Map<UUID, GeneratedStructure> lastStructures = new HashMap<>();
    private static final Map<UUID, Boolean> hasPreview = new HashMap<>();
    private static final Map<UUID, Object> skeletonLayouts = new HashMap<>();
    private static final Map<UUID, BuildQualityReport> qualityReports = new HashMap<>();
    private static final Map<UUID, PreviewMeta> metas = new HashMap<>();
    /** Monotonic preview generation per player — bumps on store/update. */
    private static final Map<UUID, Long> previewGenerations = new HashMap<>();
    /** Normalized BuildingSpec used for the preview's quality checks (may be null for FBD). */
    private static final Map<UUID, BuildingSpec> buildingSpecs = new HashMap<>();
    /** Sanitized FBD source plan JSON pending confirm (cleared with structure). */
    private static final Map<UUID, String> sourcePlans = new HashMap<>();

    public record PreviewMeta(
            Identifier dimension,
            BlockPos origin,
            String structureDigest,
            long createdAtMs,
            long generation,
            String snapshotFingerprint,
            boolean requireSnapshotIdentity,
            PreviewTicket.Constraints constraints
    ) {
        public PreviewMeta(Identifier dimension, BlockPos origin, String structureDigest, long createdAtMs,
                           long generation, String fingerprint, boolean required) {
            this(dimension, origin, structureDigest, createdAtMs, generation, fingerprint, required, null);
        }

        boolean constraintsCurrent(UUID player) {
            return constraints != null && constraints.equals(PreviewTicket.Constraints.current(player));
        }

        public PreviewMeta(Identifier dimension, BlockPos origin, String structureDigest, long createdAtMs, long generation) {
            this(dimension, origin, structureDigest, createdAtMs, generation, "", false);
        }

        public PreviewMeta(Identifier dimension, BlockPos origin, String structureDigest, long createdAtMs, long generation, String snapshotFingerprint) {
            this(dimension, origin, structureDigest, createdAtMs, generation, snapshotFingerprint == null ? "" : snapshotFingerprint,
                    snapshotFingerprint != null && !snapshotFingerprint.isBlank());
        }
    }

    /**
     * Immutable confirm-time binding: enqueue this structure, consume only if storage still matches.
     */
    public record PreviewSnapshot(
            GeneratedStructure structure,
            String digest,
            BlockPos origin,
            long generation,
            String fbdSourcePlanJson,
            BuildingSpec buildingSpec,
            String snapshotFingerprint,
            boolean requireSnapshotIdentity
    ) {
        public PreviewSnapshot(
                GeneratedStructure structure, String digest, BlockPos origin, long generation,
                String fbdSourcePlanJson, BuildingSpec buildingSpec
        ) {
            this(structure, digest, origin, generation, fbdSourcePlanJson, buildingSpec, "", false);
        }

        public PreviewSnapshot(
                GeneratedStructure structure, String digest, BlockPos origin, long generation,
                String fbdSourcePlanJson, BuildingSpec buildingSpec, String snapshotFingerprint
        ) {
            this(structure, digest, origin, generation, fbdSourcePlanJson, buildingSpec,
                    snapshotFingerprint == null ? "" : snapshotFingerprint,
                    snapshotFingerprint != null && !snapshotFingerprint.isBlank());
        }

        public boolean matchesMeta(PreviewMeta meta) {
            if (meta == null || structure == null || digest == null || digest.isEmpty()) return false;
            if (meta.generation() != generation) return false;
            if (meta.structureDigest() != null && !meta.structureDigest().equals(digest)) return false;
            String snapFp = snapshotFingerprint == null ? "" : snapshotFingerprint.trim();
            String metaFp = meta.snapshotFingerprint() == null ? "" : meta.snapshotFingerprint().trim();
            if (meta.requireSnapshotIdentity() || requireSnapshotIdentity) {
                if (snapFp.isEmpty() || metaFp.isEmpty() || !snapFp.equals(metaFp)) {
                    return false;
                }
            } else if (!snapFp.isEmpty() || !metaFp.isEmpty()) {
                if (!snapFp.equals(metaFp)) {
                    return false;
                }
            }
            return meta.origin() == null || origin == null || meta.origin().equals(origin);
        }
    }

    public static String getSnapshotFingerprint(UUID playerId) {
        if (playerId == null) return "";
        PreviewMeta meta = metas.get(playerId);
        return meta != null && meta.snapshotFingerprint() != null ? meta.snapshotFingerprint() : "";
    }

    /**
     * 存储玩家的建筑结构（旧式兼容入口，不强制 snapshotFingerprint）。
     */
    public static void storeStructure(ServerPlayerEntity player, GeneratedStructure structure) {
        storeStructure(player, structure, "", false);
    }

    /**
     * Phase 02.4.3-E.1.1 Task 7: Atomically stores preview structure alongside its
     * {@code snapshotFingerprint} and {@code requireSnapshotIdentity} policy.
     */
    public static void storeStructure(
            ServerPlayerEntity player,
            GeneratedStructure structure,
            String snapshotFingerprint,
            boolean requireSnapshotIdentity
    ) {
        if (player != null && structure != null) {
            Identifier dim = (player.getEntityWorld() instanceof ServerWorld sw)
                    ? sw.getRegistryKey().getValue() : null;
            storeStructureAtomic(player.getUuid(), dim, structure, snapshotFingerprint, requireSnapshotIdentity);
            FormacraftMod.LOGGER.debug("Stored preview structure for player {}: {} blocks at {} (snapFp={})",
                    player.getName().getString(),
                    structure.getBlocks() != null ? structure.getBlocks().size() : 0,
                    structure.getOrigin(),
                    snapshotFingerprint == null || snapshotFingerprint.isBlank() ? "legacy" : snapshotFingerprint.substring(0, Math.min(8, snapshotFingerprint.length())));
        }
    }

    /**
     * Atomic UUID-level preview store used by both live server players and headless integration tests.
     */
    public static PreviewMeta storeStructureAtomic(
            UUID uuid,
            Identifier dimension,
            GeneratedStructure structure,
            String snapshotFingerprint,
            boolean requireSnapshotIdentity
    ) {
        if (uuid == null || structure == null) return null;
        lastStructures.put(uuid, structure);
        hasPreview.put(uuid, false);
        skeletonLayouts.remove(uuid);
        buildingSpecs.remove(uuid);
        sourcePlans.remove(uuid);
        qualityReports.remove(uuid);
        String fp = snapshotFingerprint == null ? "" : snapshotFingerprint.trim();
        PreviewMeta meta = new PreviewMeta(
                dimension,
                structure.getOrigin() == null ? null : structure.getOrigin().toImmutable(),
                digestStructure(structure),
                System.currentTimeMillis(),
                nextGeneration(uuid),
                fp,
                requireSnapshotIdentity, PreviewTicket.Constraints.current(uuid)
        );
        metas.put(uuid, meta);
        return meta;
    }

    /**
     * Real confirm/consume entrypoint usable by both ServerPlayerEntity and headless integration tests.
     * Enforces dimension, digest, origin, generation CAS, and mandatory snapshotFingerprint for AI previews.
     */
    public static GeneratedStructure confirmAndConsumeAtomic(
            UUID uuid,
            Identifier currentDim,
            PreviewSnapshot expectedSnapshot
    ) {
        if (uuid == null || expectedSnapshot == null || hallChoices.containsKey(uuid)) return null;
        GeneratedStructure structure = lastStructures.get(uuid);
        PreviewMeta meta = metas.get(uuid);
        if (meta != null && !meta.constraintsCurrent(uuid)) return null;
        if (structure == null || meta == null) return null;
        if (structure.getBlocks() == null || structure.getBlocks().isEmpty() || structure.getOrigin() == null) {
            return null;
        }
        if (meta.requireSnapshotIdentity() && (meta.snapshotFingerprint() == null || meta.snapshotFingerprint().isBlank())) {
            return null;
        }
        if (currentDim != null && meta.dimension() != null && !meta.dimension().equals(currentDim)) {
            return null;
        }
        String currentDigest = digestStructure(structure);
        if (meta.structureDigest() != null && !meta.structureDigest().equals(currentDigest)) {
            return null;
        }
        long liveGen = previewGenerations.getOrDefault(uuid, 0L);
        if (meta.generation() != liveGen || !expectedSnapshot.matchesMeta(meta)) {
            return null;
        }
        return consumeValidated(uuid);
    }

    /** Captures an immutable confirm snapshot directly by player UUID (shared by live confirm &amp; tests). */
    public static PreviewSnapshot captureSnapshotByUuid(UUID uuid) {
        if (uuid == null) return null;
        GeneratedStructure live = lastStructures.get(uuid);
        if (live == null) return null;
        PreviewMeta meta = metas.get(uuid);
        GeneratedStructure copy = copyStructure(live);
        String digest = digestStructure(copy);
        BlockPos origin = copy.getOrigin() != null ? copy.getOrigin().toImmutable() : null;
        long generation = meta != null ? meta.generation() : previewGenerations.getOrDefault(uuid, 0L);
        String snapFp = meta != null && meta.snapshotFingerprint() != null ? meta.snapshotFingerprint() : "";
        boolean reqSnap = meta != null && meta.requireSnapshotIdentity();
        return new PreviewSnapshot(
                copy,
                digest,
                origin,
                generation,
                sourcePlans.get(uuid),
                buildingSpecs.get(uuid),
                snapFp,
                reqSnap
        );
    }

    /** Retain the BuildingSpec that participated in preview quality (null clears). */
    public static void storeBuildingSpec(ServerPlayerEntity player, BuildingSpec spec) {
        if (player == null) return;
        if (spec == null) {
            buildingSpecs.remove(player.getUuid());
        } else {
            buildingSpecs.put(player.getUuid(), spec);
        }
    }

    public static BuildingSpec getBuildingSpec(ServerPlayerEntity player) {
        if (player == null) return null;
        return buildingSpecs.get(player.getUuid());
    }

    /** Store sanitize FBD source plan for confirm → Memory. Non-FBD plans clear any prior plan. */
    public static void storeSourcePlan(ServerPlayerEntity player, LlmPlan plan) {
        if (player == null) return;
        String json = FbdSourcePlan.sanitizeToJson(plan);
        if (json == null) {
            sourcePlans.remove(player.getUuid());
        } else {
            sourcePlans.put(player.getUuid(), json);
        }
    }

    public static String peekSourcePlan(ServerPlayerEntity player) {
        if (player == null) return null;
        return sourcePlans.get(player.getUuid());
    }

    /** Take and clear the pending FBD source plan (may be null). */
    public static String consumeSourcePlan(ServerPlayerEntity player) {
        if (player == null) return null;
        return sourcePlans.remove(player.getUuid());
    }

    /**
     * 更新玩家的预览结构（不改变 preview active 状态；刷新 digest/维度/代次）。
     */
    public static void updateStructure(ServerPlayerEntity player, GeneratedStructure structure) {
        if (player != null && structure != null) {
            UUID uuid = player.getUuid();
            lastStructures.put(uuid, structure);
            metas.put(uuid, buildMeta(player, structure, nextGeneration(uuid)));
        }
    }

    /**
     * Capture an immutable confirm snapshot (structure copy + digest + generation + FBD/spec).
     * Returns null when there is no usable preview structure.
     */
    public static PreviewSnapshot captureSnapshot(ServerPlayerEntity player) {
        if (player == null) return null;
        return captureSnapshotByUuid(player.getUuid());
    }

    /**
     * Restore a confirm snapshot after a failed post-enqueue consume.
     * Refuses to overwrite a newer preview generation or a cancel tombstone
     * ({@link #clear} advances the generation counter without storing structure).
     *
     * @return true if the snapshot was written back; false if a newer preview/cancel wins
     */
    public static boolean restoreSnapshot(ServerPlayerEntity player, PreviewSnapshot snapshot, BuildQualityReport quality) {
        if (player == null || snapshot == null || snapshot.structure() == null) return false;
        UUID uuid = player.getUuid();
        long currentGen = previewGenerations.getOrDefault(uuid, 0L);
        if (currentGen > snapshot.generation()) {
            FormacraftMod.LOGGER.info(
                    "Skipping restoreSnapshot: live generation {} > snapshot {} (newer preview or cancel)",
                    currentGen, snapshot.generation());
            return false;
        }
        PreviewMeta liveMeta = metas.get(uuid);
        if (liveMeta != null && liveMeta.generation() > snapshot.generation()) {
            FormacraftMod.LOGGER.info(
                    "Skipping restoreSnapshot: live meta generation {} > snapshot {}",
                    liveMeta.generation(), snapshot.generation());
            return false;
        }
        if (Boolean.TRUE.equals(hasPreview.get(uuid)) && liveMeta != null
                && liveMeta.generation() >= snapshot.generation()
                && lastStructures.get(uuid) != null) {
            FormacraftMod.LOGGER.info(
                    "Skipping restoreSnapshot: active preview gen {} already present",
                    liveMeta.generation());
            return false;
        }
        hallChoices.remove(uuid);
        lastStructures.put(uuid, snapshot.structure());
        hasPreview.put(uuid, true);
        metas.put(uuid, buildMeta(player, snapshot.structure(), snapshot.generation(),
                snapshot.snapshotFingerprint(), snapshot.requireSnapshotIdentity()));
        // Keep counter monotonic: never rewind below the restored generation.
        previewGenerations.put(uuid, Math.max(currentGen, snapshot.generation()));
        if (snapshot.buildingSpec() != null) {
            buildingSpecs.put(uuid, snapshot.buildingSpec());
        } else {
            buildingSpecs.remove(uuid);
        }
        if (snapshot.fbdSourcePlanJson() != null && !snapshot.fbdSourcePlanJson().isBlank()) {
            sourcePlans.put(uuid, snapshot.fbdSourcePlanJson());
        }
        if (quality != null) {
            qualityReports.put(uuid, quality);
        }
        return true;
    }

    /** Current monotonic preview generation for the player (0 if never stored). */
    public static long getPreviewGeneration(ServerPlayerEntity player) {
        if (player == null) return 0L;
        return previewGenerations.getOrDefault(player.getUuid(), 0L);
    }

    public static GeneratedStructure copyStructure(GeneratedStructure source) {
        if (source == null) return null;
        List<PlannedBlock> blocks = source.getBlocks() == null
                ? List.of()
                : List.copyOf(source.getBlocks());
        BlockPos origin = source.getOrigin() == null ? null : source.getOrigin().toImmutable();
        return new GeneratedStructure(source.getOwner(), origin, source.getDescription(), blocks)
                .withAssetLock(source.getAssetLockId()).withSurfaceChecks(source.getSurfaceChecks());
    }

    /** Swap only the preview. Retain its original expiry, world, asset binding and surface checks. */
    public static boolean adoptHallChoice(UUID id,UUID token,GeneratedStructure original,
                                           GeneratedStructure candidate,BuildQualityReport checked) {
        var choice=hallChoices.get(id);
        var meta=metas.get(id);
        if(choice==null || !choice.repaired() || !choice.token().equals(token) || meta==null
                || choice.generation()!=meta.generation() || lastStructures.get(id)!=original
                || candidate==null || checked==null || !checked.recommendApply()
                || !meta.origin().equals(candidate.getOrigin()) || !meta.structureDigest().equals(digestStructure(original)))
            return false;
        String digest=digestStructure(candidate);
        if(digest.equals(meta.structureDigest()) || digest.startsWith("digest-error:")) return false;
        var updated=new PreviewMeta(meta.dimension(),meta.origin(),digest,meta.createdAtMs(),
                nextGeneration(id),meta.snapshotFingerprint(),meta.requireSnapshotIdentity(),meta.constraints());
        lastStructures.put(id,candidate);
        metas.put(id,updated);
        qualityReports.put(id,checked);
        sourcePlans.remove(id); // old program no longer describes the edited geometry
        return true;
    }

    private static long nextGeneration(UUID uuid) {
        hallChoices.remove(uuid);
        long next = previewGenerations.getOrDefault(uuid, 0L) + 1L;
        previewGenerations.put(uuid, next);
        return next;
    }

    /**
     * 验证预览结构是否仍然有效（用于确认建造前检查）。
     */
    public static boolean validatePreview(ServerPlayerEntity player) {
        if (player == null) return false;
        var live = metas.get(player.getUuid());
        if (live != null && !live.constraintsCurrent(player.getUuid())) return false;
        UUID uuid = player.getUuid();
        GeneratedStructure structure = lastStructures.get(uuid);
        if (structure == null) {
            FormacraftMod.LOGGER.warn("Player {} has no preview structure stored", player.getName().getString());
            return false;
        }
        if (structure.getBlocks() == null || structure.getBlocks().isEmpty()) {
            FormacraftMod.LOGGER.warn("Player {} preview structure has no blocks", player.getName().getString());
            return false;
        }
        if (structure.getOrigin() == null) {
            FormacraftMod.LOGGER.warn("Player {} preview structure has no origin", player.getName().getString());
            return false;
        }

        PreviewMeta meta = metas.get(uuid);
        if (meta == null) {
            FormacraftMod.LOGGER.warn(
                    "Player {} preview missing PreviewMeta; reject confirm (no auto-backfill)",
                    player.getName().getString());
            return false;
        }
        if (meta.requireSnapshotIdentity() && (meta.snapshotFingerprint() == null || meta.snapshotFingerprint().isBlank())) {
            FormacraftMod.LOGGER.warn(
                    "Player {} AI preview missing required snapshotFingerprint; reject confirm",
                    player.getName().getString());
            return false;
        }

        if (player.getEntityWorld() instanceof ServerWorld sw) {
            Identifier currentDim = sw.getRegistryKey().getValue();
            if (meta.dimension() != null && !meta.dimension().equals(currentDim)) {
                FormacraftMod.LOGGER.warn("Player {} preview dimension mismatch: stored={} current={}",
                        player.getName().getString(), meta.dimension(), currentDim);
                return false;
            }
        }

        String currentDigest = digestStructure(structure);
        if (meta.structureDigest() != null && !meta.structureDigest().equals(currentDigest)) {
            FormacraftMod.LOGGER.warn("Player {} preview digest mismatch", player.getName().getString());
            return false;
        }
        if (meta.origin() != null && structure.getOrigin() != null && !meta.origin().equals(structure.getOrigin())) {
            FormacraftMod.LOGGER.warn("Player {} preview origin mismatch", player.getName().getString());
            return false;
        }
        return true;
    }

    /**
     * 取出并清除预览结构（一次性确认消费）。
     * Generation counter is retained so subsequent previews keep a strictly increasing identity.
     *
     * @return 结构，无效或不存在时返回 null
     */
    public static GeneratedStructure consumeStructure(ServerPlayerEntity player) {
        if (!validatePreview(player)) {
            return null;
        }
        return consumeValidated(player.getUuid());
    }

    /**
     * CAS consume: only succeeds when the live preview generation still equals {@code expectedGeneration}.
     * Does not remove or rewind the monotonic generation counter.
     */
    public static GeneratedStructure consumeIfGenerationMatches(ServerPlayerEntity player, long expectedGeneration) {
        if (player == null) return null;
        if (!validatePreview(player)) return null;
        UUID uuid = player.getUuid();
        PreviewMeta meta = metas.get(uuid);
        long liveGen = previewGenerations.getOrDefault(uuid, 0L);
        if (meta == null || meta.generation() != expectedGeneration || liveGen != expectedGeneration) {
            FormacraftMod.LOGGER.warn(
                    "Preview generation CAS miss for {}: expected={} meta={} live={}",
                    player.getName().getString(), expectedGeneration,
                    meta != null ? meta.generation() : -1L, liveGen);
            return null;
        }
        return consumeValidated(uuid);
    }

    private static GeneratedStructure consumeValidated(UUID uuid) {
        if(hallChoices.containsKey(uuid)) return null;
        GeneratedStructure structure = lastStructures.remove(uuid);
        hasPreview.put(uuid, false);
        skeletonLayouts.remove(uuid);
        metas.remove(uuid);
        buildingSpecs.remove(uuid);
        // Keep previewGenerations — identity must stay monotonic across confirms.
        // sourcePlans retained until explicit consumeSourcePlan so confirm can attach it to the build task.
        return structure;
    }

    public static PreviewMeta getMeta(ServerPlayerEntity player) {
        if (player == null) return null;
        return metas.get(player.getUuid());
    }

    public static GeneratedStructure getStructure(ServerPlayerEntity player) {
        if (player == null) {
            return null;
        }
        return lastStructures.get(player.getUuid());
    }

    /**
     * Drop the active preview (user cancel / disconnect cleanup).
     * Advances the generation counter as a tombstone so a stale confirm snapshot
     * cannot {@link #restoreSnapshot} a cancelled preview.
     */
    public static void clear(ServerPlayerEntity player) {
        if (player != null) {
            clear(player.getUuid());
        }
    }

    /**
     * Drop the active preview for a player UUID (disconnect cleanup).
     * Advances the generation counter as a tombstone so a stale confirm snapshot
     * cannot {@link #restoreSnapshot} a cancelled preview.
     */
    public static void clear(UUID uuid) {
        if (uuid == null) return;
        hallChoices.remove(uuid);
        lastStructures.remove(uuid);
        hasPreview.put(uuid, false);
        skeletonLayouts.remove(uuid);
        qualityReports.remove(uuid);
        metas.remove(uuid);
        buildingSpecs.remove(uuid);
        sourcePlans.remove(uuid);
        nextGeneration(uuid); // cancel tombstone — do not reset the counter
    }

    /** Full wipe on server stop so integrated clients cannot leak previews across worlds. */
    public static void clearAll() {
        hallChoices.clear();
        lastStructures.clear();
        hasPreview.clear();
        skeletonLayouts.clear();
        qualityReports.clear();
        metas.clear();
        buildingSpecs.clear();
        sourcePlans.clear();
        previewGenerations.clear();
    }

    public static boolean hasPreview(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        return hasPreview.getOrDefault(player.getUuid(), false);
    }

    public static void setPreview(ServerPlayerEntity player, boolean active) {
        if (player != null) {
            if(!active) hallChoices.remove(player.getUuid());
            hasPreview.put(player.getUuid(), active);
        }
    }

    public static void setSkeletonLayout(ServerPlayerEntity player, Object layout) {
        if (player == null) return;
        UUID uuid = player.getUuid();
        if (layout == null) {
            skeletonLayouts.remove(uuid);
        } else {
            skeletonLayouts.put(uuid, layout);
        }
    }

    public static Object getSkeletonLayout(ServerPlayerEntity player) {
        if (player == null) {
            return null;
        }
        return skeletonLayouts.get(player.getUuid());
    }

    public static void storeQualityReport(ServerPlayerEntity player, BuildQualityReport report) {
        if (player != null && report != null) {
            qualityReports.put(player.getUuid(), report);
        }
    }

    public static BuildQualityReport getQualityReport(ServerPlayerEntity player) {
        if (player == null) return null;
        return qualityReports.get(player.getUuid());
    }

    public static void clearQualityReport(ServerPlayerEntity player) {
        if (player != null) {
            qualityReports.remove(player.getUuid());
        }
    }

    private static PreviewMeta buildMeta(ServerPlayerEntity player, GeneratedStructure structure, long generation) {
        PreviewMeta prev = player == null ? null : metas.get(player.getUuid());
        String fp = prev != null && prev.snapshotFingerprint() != null ? prev.snapshotFingerprint() : "";
        boolean req = prev != null && prev.requireSnapshotIdentity();
        return buildMeta(player, structure, generation, fp, req);
    }

    private static PreviewMeta buildMeta(
            ServerPlayerEntity player,
            GeneratedStructure structure,
            long generation,
            String snapshotFingerprint,
            boolean requireSnapshotIdentity
    ) {
        Identifier dim = null;
        if (player.getEntityWorld() instanceof ServerWorld sw) {
            dim = sw.getRegistryKey().getValue();
        }
        BlockPos origin = structure.getOrigin() == null ? null : structure.getOrigin().toImmutable();
        return new PreviewMeta(
                dim,
                origin,
                digestStructure(structure),
                System.currentTimeMillis(),
                generation,
                snapshotFingerprint == null ? "" : snapshotFingerprint,
                requireSnapshotIdentity, PreviewTicket.Constraints.current(player.getUuid())
        );
    }

    /**
     * Digest of the <b>final planned world state</b> for confirm integrity.
     * <p>
     * Per-cell last-write-wins (chronological list order), then positions sorted.
     * Same final layout ⇒ same digest regardless of distinct-cell list order —
     * aligned with {@link com.formacraft.common.patch.ConfirmedPlanIdentity} /
     * build execution-hash semantics so preview confirm cannot false-fail on
     * harmless reorderings or collide when intermediate overwrites differ only in log order.
     */
    public static String digestStructure(GeneratedStructure structure) {
        if (structure == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            BlockPos origin = structure.getOrigin();
            if (origin != null) {
                md.update(("o:" + origin.getX() + "," + origin.getY() + "," + origin.getZ()).getBytes(StandardCharsets.UTF_8));
            }
            List<PlannedBlock> blocks = structure.getBlocks();
            if (blocks != null) {
                java.util.TreeMap<String, String> finalByPos = new java.util.TreeMap<>();
                for (PlannedBlock b : blocks) {
                    if (b == null || b.getPos() == null) continue;
                    BlockPos p = b.getPos();
                    String key = p.getX() + "," + p.getY() + "," + p.getZ();
                    String state = b.getTargetState() != null ? b.getTargetState().toString() : "null";
                    finalByPos.put(key, state);
                }
                md.update(("n:" + finalByPos.size()).getBytes(StandardCharsets.UTF_8));
                for (var entry : finalByPos.entrySet()) {
                    md.update((entry.getKey() + "|" + entry.getValue()).getBytes(StandardCharsets.UTF_8));
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (Exception e) {
            return "digest-error:" + (structure.getBlocks() != null ? structure.getBlocks().size() : 0);
        }
    }
}
