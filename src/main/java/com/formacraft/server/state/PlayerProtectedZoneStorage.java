package com.formacraft.server.state;

import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.model.request.FormaRequest;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.function.Supplier;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 服务端持有的玩家禁区/保护区（Patch 预览与应用时的权威数据源）。
 */
public final class PlayerProtectedZoneStorage {
    private PlayerProtectedZoneStorage() {}

    private static final Map<UUID, Supplier<List<ProtectedZone>>> PER_PLAYER = new ConcurrentHashMap<>();

    public static List<ProtectedZone> get(ServerPlayerEntity player) {
        if (player == null) return List.of();
        return get(player.getUuid());
    }

    public static List<ProtectedZone> get(UUID playerId) {
        if (playerId == null) return List.of();
        var latest = PER_PLAYER.get(playerId);
        return latest == null ? List.of() : latest.get();
    }

    public static boolean hasSnapshot(UUID playerId) {
        return playerId != null && PER_PLAYER.containsKey(playerId);
    }

    public static void set(ServerPlayerEntity player, List<ProtectedZone> zones) {
        if (player == null) return;
        set(player.getUuid(), zones);
    }

    public static void set(UUID playerId, List<ProtectedZone> zones) {
        if (playerId == null) return;
        // Keep only the latest input between reads. An explicit clear differs from no sync.
        if (zones == null || zones.isEmpty()) {
            PER_PLAYER.put(playerId, List::of);
            return;
        }
        var snapshot = new ArrayList<>(zones);
        PER_PLAYER.put(playerId, com.google.common.base.Suppliers.memoize(() -> normalize(snapshot)));
    }

    private static List<ProtectedZone> normalize(List<ProtectedZone> zones) {
        List<ProtectedZone> copy = new ArrayList<>(zones.size());
        for (ProtectedZone z : zones) {
            if (z == null || z.min() == null || z.max() == null) continue;
            copy.add(z.normalized());
        }
        return List.copyOf(copy);
    }

    /** 从 FormaRequest 同步禁区（建造请求链路已与客户端工具状态对齐）。 */
    public static void syncFromRequest(ServerPlayerEntity player, FormaRequest req) {
        if (player == null || req == null) return;
        List<ProtectedZone> zones = req.getProtectedZones();
        if (zones != null && !zones.isEmpty()) {
            set(player, zones);
        }
    }

    public static void clear(ServerPlayerEntity player) {
        if (player == null) return;
        clear(player.getUuid());
    }

    public static void clear(UUID playerId) {
        if (playerId == null) return;
        PER_PLAYER.remove(playerId);
    }

    /** Drop every player's zones (server stop / world unload). */
    public static void clearAll() {
        PER_PLAYER.clear();
    }
}
