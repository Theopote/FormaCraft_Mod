package com.formacraft.server.asset;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * Immutable, read-only component library snapshot over {@link AssetLibrary} with an explicit
 * contract for pre-captured player component snapshots (Phase 02.4.3-C.4.1, Task 9).
 *
 * <p>Guarantees pure-compilation determinism:
 * <ul>
 *   <li>Never scans disk or reads live mutable player state during geometry compilation.</li>
 *   <li>Exposes compact AI-consumable catalog metadata ({@code assetId}, {@code category},
 *       {@code size}, {@code anchor}, {@code materialVariables}, {@code supportsRotation},
 *       {@code supportsMirror}, {@code geometryFingerprint}) for prompt/preview/execution parity.</li>
 *   <li>Explicitly documents the remaining live player-storage binding boundary instead of faking
 *       support or creating a third parallel component library.</li>
 * </ul>
 * Classification: GEOMETRY / NONBINDING_HINT.
 */
public final class ComponentLibrarySnapshot {
    public static final String SOURCE_BUILTIN = "BUILTIN_ASSET_LIBRARY";
    public static final String SOURCE_PLAYER_SNAPSHOT = "PLAYER_COMPONENT_SNAPSHOT";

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
            String source
    ) {
        public AssetCatalogEntry {
            size = size == null ? List.of(1, 1, 1) : List.copyOf(size);
            materialVariables = materialVariables == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(materialVariables));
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
            m.put("source", source);
            return m;
        }
    }

    private final Map<String, AssetCatalogEntry> entriesById;
    private final String catalogFingerprint;
    private final boolean playerDiskStorageBound;
    private final String playerStorageBoundaryNote;

    private ComponentLibrarySnapshot(
            Map<String, AssetCatalogEntry> entriesById,
            boolean playerDiskStorageBound,
            String playerStorageBoundaryNote
    ) {
        this.entriesById = Collections.unmodifiableMap(new TreeMap<>(entriesById));
        this.catalogFingerprint = computeCatalogFingerprint(this.entriesById.values());
        this.playerDiskStorageBound = playerDiskStorageBound;
        this.playerStorageBoundaryNote = playerStorageBoundaryNote;
    }

    /** Captures a deterministic read-only snapshot from the bundled {@link AssetLibrary}. */
    public static ComponentLibrarySnapshot fromBuiltinAssetLibrary() {
        AssetLibrary.loadAssets();
        Map<String, AssetCatalogEntry> map = new TreeMap<>();
        List<String> ids = new ArrayList<>(AssetLibrary.listAssets());
        Collections.sort(ids);
        for (String id : ids) {
            AssetDefinition def = AssetLibrary.getAsset(id);
            if (def == null) continue;
            map.put(id, entryFromDefinition(def, SOURCE_BUILTIN));
        }
        return new ComponentLibrarySnapshot(
                map,
                false,
                "Live player-captured disk storage is NOT read during stateless geometry compile; "
                        + "pass pre-captured read-only entries via withPlayerSnapshotEntries(...) to bind player assets deterministically."
        );
    }

    /**
     * Returns a new immutable snapshot combining this snapshot with pre-captured read-only player
     * component entries (never mutates {@code this} and never touches live disk/player sessions).
     */
    public ComponentLibrarySnapshot withPlayerSnapshotEntries(List<AssetCatalogEntry> playerEntries) {
        Map<String, AssetCatalogEntry> merged = new TreeMap<>(entriesById);
        if (playerEntries != null) {
            for (AssetCatalogEntry entry : playerEntries) {
                if (entry == null || entry.assetId() == null || entry.assetId().isBlank()) continue;
                merged.put(entry.assetId(), entry);
            }
        }
        return new ComponentLibrarySnapshot(
                merged,
                playerEntries != null && !playerEntries.isEmpty(),
                "Includes immutable pre-captured player component snapshot entries; live disk I/O remains disabled during pure compile."
        );
    }

    public static AssetCatalogEntry entryFromDefinition(AssetDefinition def, String source) {
        int[] sz = def.size != null && def.size.length >= 3 ? def.size : new int[]{1, 1, 1};
        return new AssetCatalogEntry(
                def.assetId,
                def.category == null ? "FILLER" : def.category,
                List.of(sz[0], sz[1], sz[2]),
                def.anchor == null ? "BOTTOM_CENTER" : def.anchor,
                def.materialVariables == null ? Map.of() : def.materialVariables,
                def.blocks == null ? 0 : def.blocks.size(),
                true,
                true,
                computeAssetFingerprint(def),
                source == null ? SOURCE_BUILTIN : source
        );
    }

    public Optional<AssetCatalogEntry> find(String assetId) {
        return assetId == null ? Optional.empty() : Optional.ofNullable(entriesById.get(assetId));
    }

    public Collection<AssetCatalogEntry> entries() {
        return entriesById.values();
    }

    public int size() {
        return entriesById.size();
    }

    public String catalogFingerprint() {
        return catalogFingerprint;
    }

    public boolean isPlayerDiskStorageBound() {
        return playerDiskStorageBound;
    }

    public String playerStorageBoundaryNote() {
        return playerStorageBoundaryNote;
    }

    /** Compact JSON-serializable catalog payload for AI planning / preview / evidence parity. */
    public Map<String, Object> toCompactCatalogMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("entryCount", entriesById.size());
        m.put("catalogFingerprint", catalogFingerprint);
        m.put("playerDiskStorageBound", playerDiskStorageBound);
        m.put("playerStorageBoundaryNote", playerStorageBoundaryNote);
        m.put("entries", entriesById.values().stream().map(AssetCatalogEntry::toMap).toList());
        return m;
    }

    private static String computeAssetFingerprint(AssetDefinition def) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((def.assetId + "|" + def.anchor + "|" + Arrays.toString(def.size) + "\n").getBytes(StandardCharsets.UTF_8));
            if (def.blocks != null) {
                List<String> lines = new ArrayList<>(def.blocks.size());
                for (AssetDefinition.AssetBlock b : def.blocks) {
                    TreeMap<String, Object> sortedState = new TreeMap<>();
                    if (b.state != null) sortedState.putAll(b.state);
                    lines.add(Arrays.toString(b.pos) + "=" + b.type + sortedState);
                }
                Collections.sort(lines);
                for (String line : lines) md.update((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
            return hex(md.digest());
        } catch (Exception e) {
            return "err";
        }
    }

    private static String computeCatalogFingerprint(Collection<AssetCatalogEntry> entries) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (AssetCatalogEntry e : entries) {
                md.update((e.assetId() + ":" + e.geometryFingerprint() + ":" + e.source() + "\n").getBytes(StandardCharsets.UTF_8));
            }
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
