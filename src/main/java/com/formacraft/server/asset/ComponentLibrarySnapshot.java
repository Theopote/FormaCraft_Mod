package com.formacraft.server.asset;

import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentStorage;
import net.minecraft.util.math.Direction;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/**
 * Immutable, executable component library snapshot over {@link AssetLibrary} with an explicit
 * pre-captured player asset injection contract (Phase 02.4.3-C.4.1 Task 9 / Phase 02.4.3-D.0 Task 1).
 *
 * <p>Single source of truth for BOTH AI catalog metadata AND Java geometry execution:
 * <ul>
 *   <li>Freezes actual block coordinates, block types, and BlockState property maps inside
 *       immutable {@link ExecutableAsset} records — production compilation NEVER re-queries
 *       mutable {@link AssetLibrary#getAsset(String)} during execution.</li>
 *   <li>Caches the built-in snapshot cleanly (no per-spec SHA-256 recomputation).</li>
 *   <li>Supports deterministic pre-captured player assets via {@link #withPlayerExecutableAssets(List)}
 *       while honestly reporting {@code playerDiskStorageBound=false} when no live player session
 *       snapshot is bound.</li>
 * </ul>
 * Classification: GEOMETRY / NONBINDING_HINT.
 */
public final class ComponentLibrarySnapshot {
    public static final String SOURCE_BUILTIN = "BUILTIN_ASSET_LIBRARY";
    public static final String SOURCE_PLAYER_SNAPSHOT = "PLAYER_COMPONENT_SNAPSHOT";

    /** Immutable frozen block inside an {@link ExecutableAsset}. */
    public record FrozenBlock(
            List<Integer> pos,
            String type,
            Map<String, Object> state
    ) {
        public FrozenBlock {
            pos = (pos == null || pos.size() < 3) ? List.of(0, 0, 0) : List.of(pos.get(0), pos.get(1), pos.get(2));
            type = type == null ? "" : type;
            state = state == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(state));
        }
    }

    /** Compact AI-consumable metadata derived directly from an {@link ExecutableAsset}. */
    public record AssetCatalogEntry(
            String assetId,
            String category,
            List<Integer> size,
            String anchor,
            Map<String, String> materialVariables,
            int blockCount,
            boolean supportsRotation,
            boolean supportsMirror,
            String geometryFingerprint,
            String executionFingerprint,
            String source,
            boolean executable
    ) {
        public AssetCatalogEntry(
                String assetId, String category, List<Integer> size, String anchor,
                Map<String, String> materialVariables, int blockCount,
                boolean supportsRotation, boolean supportsMirror,
                String geometryFingerprint, String source, boolean executable
        ) {
            this(assetId, category, size, anchor, materialVariables, blockCount,
                    supportsRotation, supportsMirror, geometryFingerprint,
                    computeExecutionFingerprint(assetId, anchor, size, materialVariables,
                            supportsRotation, supportsMirror, source, executable, geometryFingerprint),
                    source, executable);
        }

        public AssetCatalogEntry(
                String assetId, String category, List<Integer> size, String anchor,
                Map<String, String> materialVariables, int blockCount,
                boolean supportsRotation, boolean supportsMirror,
                String geometryFingerprint, String source
        ) {
            this(assetId, category, size, anchor, materialVariables, blockCount,
                    supportsRotation, supportsMirror, geometryFingerprint, source, false);
        }

        public AssetCatalogEntry {
            size = size == null ? List.of(1, 1, 1) : List.copyOf(size);
            materialVariables = materialVariables == null
                    ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(materialVariables));
            executionFingerprint = (executionFingerprint == null || executionFingerprint.isBlank())
                    ? computeExecutionFingerprint(assetId, anchor, size, materialVariables,
                            supportsRotation, supportsMirror, source, executable, geometryFingerprint)
                    : executionFingerprint;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("assetId", assetId);
            m.put("category", category);
            m.put("size", size);
            m.put("anchor", anchor);
            m.put("materialVariables", materialVariables);
            m.put("blockCount", blockCount);
            m.put("supportsRotation", supportsRotation);
            m.put("supportsMirror", supportsMirror);
            m.put("geometryFingerprint", geometryFingerprint);
            m.put("executionFingerprint", executionFingerprint);
            m.put("source", source);
            m.put("executable", executable);
            return m;
        }
    }

    /** Immutable frozen asset carrying both metadata AND executable block geometry. */
    public record ExecutableAsset(
            AssetCatalogEntry metadata,
            List<FrozenBlock> blocks,
            Direction anchorFacing,
            Set<Direction> allowedFacings,
            List<String> socketIds
    ) {
        public ExecutableAsset(AssetCatalogEntry metadata, List<FrozenBlock> blocks) {
            this(metadata, blocks, Direction.NORTH, Set.of(), List.of());
        }

        public ExecutableAsset {
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
            anchorFacing = (anchorFacing == null || !anchorFacing.getAxis().isHorizontal())
                    ? Direction.NORTH : anchorFacing;
            allowedFacings = allowedFacings == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(allowedFacings));
            socketIds = socketIds == null ? List.of() : List.copyOf(socketIds);
        }

        public String assetId() { return metadata.assetId(); }
        public String anchor() { return metadata.anchor(); }
        public int[] sizeArray() {
            List<Integer> sz = metadata.size();
            return new int[]{sz.get(0), sz.get(1), sz.get(2)};
        }

        /**
         * Phase 02.4.3-E.0 Task 0.6: Enforces exact {@code allowed_facing} set when present,
         * otherwise falls back to {@code supportsRotation} relative to {@link #anchorFacing()}.
         */
        public boolean isFacingAllowed(Direction targetFacing) {
            Direction tgt = (targetFacing == null || !targetFacing.getAxis().isHorizontal())
                    ? Direction.NORTH : targetFacing;
            if (!allowedFacings.isEmpty()) {
                return allowedFacings.contains(tgt);
            }
            if (!metadata.supportsRotation()) {
                return tgt == anchorFacing;
            }
            return true;
        }

        /**
         * Returns the relative horizontal rotation direction (where {@link Direction#NORTH} = 0°,
         * {@link Direction#EAST} = 90° CW, {@link Direction#SOUTH} = 180°, {@link Direction#WEST} = 270° CW)
         * needed to rotate this asset from its captured {@link #anchorFacing()} to {@code targetFacing}.
         */
        public Direction relativeFacingFor(Direction targetFacing) {
            Direction tgt = (targetFacing == null || !targetFacing.getAxis().isHorizontal())
                    ? Direction.NORTH : targetFacing;
            int steps = Math.floorMod(cwIndex(tgt) - cwIndex(anchorFacing), 4);
            return switch (steps) {
                case 1 -> Direction.EAST;
                case 2 -> Direction.SOUTH;
                case 3 -> Direction.WEST;
                default -> Direction.NORTH;
            };
        }

        private static int cwIndex(Direction d) {
            return switch (d) {
                case EAST -> 1;
                case SOUTH -> 2;
                case WEST -> 3;
                default -> 0;
            };
        }
    }

    private static volatile ComponentLibrarySnapshot BUILTIN_CACHE;

    private final Map<String, AssetCatalogEntry> entriesById;
    private final Map<String, ExecutableAsset> executableById;
    private final String catalogFingerprint;
    private final boolean playerDiskStorageBound;
    private final String playerStorageBoundaryNote;

    private ComponentLibrarySnapshot(
            Map<String, AssetCatalogEntry> entriesById,
            Map<String, ExecutableAsset> executableById,
            boolean playerDiskStorageBound,
            String playerStorageBoundaryNote
    ) {
        this.entriesById = Collections.unmodifiableMap(new TreeMap<>(entriesById));
        this.executableById = Collections.unmodifiableMap(new TreeMap<>(executableById));
        this.catalogFingerprint = computeCatalogFingerprint(this.entriesById.values());
        this.playerDiskStorageBound = playerDiskStorageBound;
        this.playerStorageBoundaryNote = playerStorageBoundaryNote;
    }

    /** Returns the cached immutable executable snapshot of the bundled {@link AssetLibrary}. */
    public static ComponentLibrarySnapshot fromBuiltinAssetLibrary() {
        ComponentLibrarySnapshot cached = BUILTIN_CACHE;
        if (cached != null) return cached;
        synchronized (ComponentLibrarySnapshot.class) {
            if (BUILTIN_CACHE != null) return BUILTIN_CACHE;
            AssetLibrary.loadAssets();
            Map<String, AssetCatalogEntry> metaMap = new TreeMap<>();
            Map<String, ExecutableAsset> execMap = new TreeMap<>();
            List<String> ids = new ArrayList<>(AssetLibrary.listAssets());
            Collections.sort(ids);
            for (String id : ids) {
                AssetDefinition def = AssetLibrary.getAsset(id);
                if (def == null) continue;
                ExecutableAsset exec = freezeDefinition(def, SOURCE_BUILTIN, true, true);
                metaMap.put(id, exec.metadata());
                execMap.put(id, exec);
            }
            BUILTIN_CACHE = new ComponentLibrarySnapshot(
                    metaMap,
                    execMap,
                    false,
                    "Bundled AssetLibrary assets are frozen as immutable ExecutableAssets. "
                            + "Live player disk storage is NOT read during pure compile; inject pre-captured "
                            + "ExecutableAssets via withPlayerExecutableAssets(...) for deterministic player execution."
            );
            return BUILTIN_CACHE;
        }
    }

    /**
     * Returns a new immutable snapshot merging pre-captured executable player assets (never mutates
     * {@code this} and never touches live disk/player sessions during geometry compilation).
     */
    public ComponentLibrarySnapshot withPlayerExecutableAssets(List<ExecutableAsset> playerAssets) {
        Map<String, AssetCatalogEntry> mergedMeta = new TreeMap<>(entriesById);
        Map<String, ExecutableAsset> mergedExec = new TreeMap<>(executableById);
        boolean added = false;
        if (playerAssets != null) {
            for (ExecutableAsset asset : playerAssets) {
                if (asset == null || asset.assetId() == null || asset.assetId().isBlank()) continue;
                AssetCatalogEntry existing = entriesById.get(asset.assetId());
                if (existing != null && SOURCE_BUILTIN.equals(existing.source())) {
                    throw new IllegalArgumentException(
                            "Player executable asset_id '" + asset.assetId() + "' collides with built-in asset");
                }
                if (asset.blocks().isEmpty()) {
                    throw new IllegalArgumentException(
                            "Player executable asset '" + asset.assetId() + "' must contain at least one frozen block");
                }
                mergedMeta.put(asset.assetId(), asset.metadata());
                mergedExec.put(asset.assetId(), asset);
                added = true;
            }
        }
        return new ComponentLibrarySnapshot(
                mergedMeta,
                mergedExec,
                added || playerDiskStorageBound,
                "Includes immutable pre-captured executable player assets; live disk I/O remains disabled during pure compile."
        );
    }

    /** Backwards-compatible metadata-only merge (marked {@code executable=false}; not executable until blocks are frozen). */
    public ComponentLibrarySnapshot withPlayerSnapshotEntries(List<AssetCatalogEntry> playerEntries) {
        Map<String, AssetCatalogEntry> merged = new TreeMap<>(entriesById);
        boolean added = false;
        if (playerEntries != null) {
            for (AssetCatalogEntry entry : playerEntries) {
                if (entry == null || entry.assetId() == null || entry.assetId().isBlank()) continue;
                AssetCatalogEntry existing = entriesById.get(entry.assetId());
                if (existing != null && SOURCE_BUILTIN.equals(existing.source())) {
                    throw new IllegalArgumentException(
                            "Player metadata entry asset_id '" + entry.assetId() + "' collides with built-in asset");
                }
                // Metadata-only entries can NEVER masquerade as executable.
                AssetCatalogEntry nonExec = new AssetCatalogEntry(
                        entry.assetId(), entry.category(), entry.size(), entry.anchor(),
                        entry.materialVariables(), entry.blockCount(),
                        entry.supportsRotation(), entry.supportsMirror(),
                        entry.geometryFingerprint(), entry.source(), false);
                merged.put(entry.assetId(), nonExec);
                added = true;
            }
        }
        return new ComponentLibrarySnapshot(
                merged,
                executableById,
                added || playerDiskStorageBound,
                "Metadata-only player entries merged (executable=false); use withPlayerExecutableAssets(...) for executable player geometry."
        );
    }

    /**
     * Phase 02.4.3-D.2 Task 6: Pre-captures real persisted {@link ComponentDefinition}s from
     * {@link ComponentStorage} into an immutable executable snapshot BEFORE geometry compilation
     * (pure {@code ComponentPlanCompiler.compile} never touches disk directly).
     */
    public static ComponentLibrarySnapshot captureFromStorage(Path worldDir, UUID playerId) {
        ComponentLibrarySnapshot base = fromBuiltinAssetLibrary();
        List<ComponentDefinition> defs = new ArrayList<>();
        try {
            var catalog = playerId != null
                    ? ComponentStorage.loadCatalog(worldDir, playerId)
                    : ComponentStorage.loadCatalog(worldDir);
            if (catalog != null && catalog.components != null) {
                for (var entry : catalog.components) {
                    if (entry == null || entry.id == null || entry.id.isBlank()) continue;
                    ComponentDefinition def = ComponentStorage.loadComponent(worldDir, entry.id, playerId);
                    if (def != null && def.blocks != null && !def.blocks.isEmpty()) {
                        defs.add(def);
                    }
                }
            }
        } catch (Exception ignored) {
            return base;
        }
        return base.withCapturedComponentDefinitions(defs);
    }

    /** Freezes a list of pre-captured {@link ComponentDefinition}s into immutable {@link ExecutableAsset}s. */
    public ComponentLibrarySnapshot withCapturedComponentDefinitions(List<ComponentDefinition> definitions) {
        if (definitions == null || definitions.isEmpty()) return this;
        List<ExecutableAsset> frozen = new ArrayList<>(definitions.size());
        for (ComponentDefinition def : definitions) {
            if (def == null || def.id == null || def.id.isBlank() || def.blocks == null || def.blocks.isEmpty()) {
                continue;
            }
            frozen.add(freezeComponentDefinition(def, SOURCE_PLAYER_SNAPSHOT));
        }
        return frozen.isEmpty() ? this : withPlayerExecutableAssets(frozen);
    }

    /**
     * Converts a single persisted {@link ComponentDefinition} into an immutable {@link ExecutableAsset}.
     *
     * <p>Phase 02.4.3-E.0 Task 0.6: {@link ComponentDefinition#blocks} are ALREADY relative to
     * {@code anchor} (may contain negative local coordinates). We normalize by subtracting only
     * {@code anchor.dx/dy/dz} and store {@code anchor="ORIGIN"} so placement never applies a
     * spurious second size-based anchor offset. Preserves {@code anchor.facing}, exact
     * {@code allowed_facing}, {@code placement_rules.allow_mirror}, and {@code sockets}.
     */
    public static ExecutableAsset freezeComponentDefinition(ComponentDefinition def, String source) {
        int sx = (def.size != null && def.size.w > 0) ? def.size.w : 1;
        int sy = (def.size != null && def.size.h > 0) ? def.size.h : 1;
        int sz = (def.size != null && def.size.d > 0) ? def.size.d : 1;
        int adx = def.anchor != null ? def.anchor.dx : 0;
        int ady = def.anchor != null ? def.anchor.dy : 0;
        int adz = def.anchor != null ? def.anchor.dz : 0;
        Direction anchorFacing = parseCardinalOrDefault(def.anchor != null ? def.anchor.facing : null, Direction.NORTH);

        Set<Direction> allowedFacings = new LinkedHashSet<>();
        if (def.allowed_facing != null && !def.allowed_facing.isEmpty()) {
            for (String f : def.allowed_facing) {
                Direction d = parseCardinalOrDefault(f, null);
                if (d != null) allowedFacings.add(d);
            }
        }
        boolean supportsRot = allowedFacings.isEmpty() || allowedFacings.size() > 1;
        boolean supportsMirror = def.placement_rules == null || def.placement_rules.allow_mirror;

        List<FrozenBlock> blocks = new ArrayList<>();
        if (def.blocks != null) {
            for (var be : def.blocks) {
                if (be == null || be.block == null || be.block.isBlank()) continue;
                blocks.add(new FrozenBlock(
                        List.of(be.dx - adx, be.dy - ady, be.dz - adz),
                        be.block,
                        Map.of()));
            }
        }
        List<String> socketIds = new ArrayList<>();
        if (def.sockets != null) {
            for (var sock : def.sockets) {
                if (sock != null && sock.id != null && !sock.id.isBlank()) {
                    socketIds.add(sock.id);
                }
            }
        }
        List<Integer> size = List.of(sx, sy, sz);
        String src = source == null ? SOURCE_PLAYER_SNAPSHOT : source;
        String geomFp = computeFrozenFingerprint(def.id, "ORIGIN", new int[]{sx, sy, sz}, blocks);
        String execFp = sha256Hex(computeExecutionFingerprint(
                def.id, "ORIGIN", size, Map.of(), supportsRot, supportsMirror, src, true, geomFp)
                + "|af=" + anchorFacing.name()
                + "|allowed=" + allowedFacings.stream().map(Direction::name).sorted().toList()
                + "|sockets=" + socketIds);
        AssetCatalogEntry meta = new AssetCatalogEntry(
                def.id,
                def.category == null ? "GENERIC" : def.category.name(),
                size,
                "ORIGIN",
                Map.of(),
                blocks.size(),
                supportsRot,
                supportsMirror,
                geomFp,
                execFp,
                src,
                true);
        return new ExecutableAsset(meta, blocks, anchorFacing, allowedFacings, socketIds);
    }

    private static Direction parseCardinalOrDefault(String raw, Direction fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "NORTH" -> Direction.NORTH;
            case "SOUTH" -> Direction.SOUTH;
            case "EAST" -> Direction.EAST;
            case "WEST" -> Direction.WEST;
            default -> fallback;
        };
    }

    /** Freezes an {@link AssetDefinition} into an immutable {@link ExecutableAsset}. */
    public static ExecutableAsset freezeDefinition(
            AssetDefinition def,
            String source,
            boolean supportsRotation,
            boolean supportsMirror
    ) {
        int[] sz = def.size != null && def.size.length >= 3 ? def.size : new int[]{1, 1, 1};
        List<FrozenBlock> frozenBlocks = new ArrayList<>();
        if (def.blocks != null) {
            for (AssetDefinition.AssetBlock b : def.blocks) {
                if (b == null || b.pos == null || b.pos.length < 3) continue;
                frozenBlocks.add(new FrozenBlock(
                        List.of(b.pos[0], b.pos[1], b.pos[2]),
                        b.type,
                        b.state));
            }
        }
        AssetCatalogEntry meta = new AssetCatalogEntry(
                def.assetId,
                def.category == null ? "FILLER" : def.category,
                List.of(sz[0], sz[1], sz[2]),
                def.anchor == null ? "BOTTOM_CENTER" : def.anchor,
                def.materialVariables == null ? Map.of() : def.materialVariables,
                frozenBlocks.size(),
                supportsRotation,
                supportsMirror,
                computeFrozenFingerprint(def.assetId, def.anchor, sz, frozenBlocks),
                source == null ? SOURCE_BUILTIN : source,
                !frozenBlocks.isEmpty()
        );
        return new ExecutableAsset(meta, frozenBlocks);
    }

    public static ExecutableAsset createExecutableAsset(
            String assetId,
            String category,
            List<Integer> size,
            String anchor,
            Map<String, String> materialVariables,
            List<FrozenBlock> blocks,
            boolean supportsRotation,
            boolean supportsMirror,
            String source
    ) {
        int[] sz = (size != null && size.size() >= 3)
                ? new int[]{size.get(0), size.get(1), size.get(2)} : new int[]{1, 1, 1};
        List<FrozenBlock> frozen = blocks == null ? List.of() : List.copyOf(blocks);
        AssetCatalogEntry meta = new AssetCatalogEntry(
                assetId,
                category == null ? "CONNECTOR" : category,
                List.of(sz[0], sz[1], sz[2]),
                anchor == null ? "BOTTOM_CENTER" : anchor,
                materialVariables == null ? Map.of() : materialVariables,
                frozen.size(),
                supportsRotation,
                supportsMirror,
                computeFrozenFingerprint(assetId, anchor, sz, frozen),
                source == null ? SOURCE_PLAYER_SNAPSHOT : source,
                !frozen.isEmpty()
        );
        return new ExecutableAsset(meta, frozen);
    }

    public Optional<AssetCatalogEntry> find(String assetId) {
        return assetId == null ? Optional.empty() : Optional.ofNullable(entriesById.get(assetId));
    }

    public Optional<ExecutableAsset> findExecutable(String assetId) {
        return assetId == null ? Optional.empty() : Optional.ofNullable(executableById.get(assetId));
    }

    public Collection<AssetCatalogEntry> entries() { return entriesById.values(); }
    public int size() { return entriesById.size(); }
    public int executableCount() { return executableById.size(); }
    public String catalogFingerprint() { return catalogFingerprint; }
    public boolean isPlayerDiskStorageBound() { return playerDiskStorageBound; }
    public String playerStorageBoundaryNote() { return playerStorageBoundaryNote; }

    /** Compact JSON-serializable catalog payload derived from the frozen executable snapshot. */
    public Map<String, Object> toCompactCatalogMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("entryCount", entriesById.size());
        m.put("executableCount", executableById.size());
        m.put("catalogFingerprint", catalogFingerprint);
        m.put("playerDiskStorageBound", playerDiskStorageBound);
        m.put("playerStorageBoundaryNote", playerStorageBoundaryNote);
        m.put("entries", entriesById.values().stream().map(AssetCatalogEntry::toMap).toList());
        return m;
    }

    private static String computeFrozenFingerprint(String id, String anchor, int[] size, List<FrozenBlock> blocks) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((Arrays.toString(size) + "\n").getBytes(StandardCharsets.UTF_8));
            List<String> lines = new ArrayList<>(blocks.size());
            for (FrozenBlock b : blocks) {
                lines.add(b.pos() + "=" + b.type() + b.state());
            }
            Collections.sort(lines);
            for (String line : lines) md.update((line + "\n").getBytes(StandardCharsets.UTF_8));
            return hex(md.digest());
        } catch (Exception e) {
            return "err";
        }
    }

    private static String computeExecutionFingerprint(
            String id, String anchor, List<Integer> size, Map<String, String> materialVars,
            boolean supportsRotation, boolean supportsMirror, String source, boolean executable,
            String geometryFingerprint
    ) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String payload = (id == null ? "" : id) + "|" + (anchor == null ? "" : anchor)
                    + "|" + (size == null ? "[]" : size)
                    + "|" + (materialVars == null ? "{}" : new TreeMap<>(materialVars))
                    + "|rot=" + supportsRotation + "|mir=" + supportsMirror
                    + "|src=" + (source == null ? "" : source)
                    + "|exec=" + executable
                    + "|geom=" + (geometryFingerprint == null ? "" : geometryFingerprint);
            md.update(payload.getBytes(StandardCharsets.UTF_8));
            return hex(md.digest());
        } catch (Exception e) {
            return "err";
        }
    }

    private static String computeCatalogFingerprint(Collection<AssetCatalogEntry> entries) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (AssetCatalogEntry e : entries) {
                md.update((e.assetId() + ":" + e.executionFingerprint() + "\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            return hex(md.digest());
        } catch (Exception e) {
            return "err";
        }
    }

    private static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((s == null ? "" : s).getBytes(StandardCharsets.UTF_8));
            return hex(md.digest());
        } catch (Exception e) {
            return "err";
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
