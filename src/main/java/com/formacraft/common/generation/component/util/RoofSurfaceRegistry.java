package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compile-scoped authoritative roof surfaces captured from real emit output
 * (Phase 02.4.2.2-A). Classification: GEOMETRY.
 * <p>
 * Populated by {@code ComponentEmitPass} after trim + occupancy commit.
 * {@link com.formacraft.server.compiler.RoofRelationAudit} consumes these
 * surfaces instead of parameter-only {@link RoofSurfaceQuery#fromComponent}.
 */
public final class RoofSurfaceRegistry {
    private RoofSurfaceRegistry() {}

    private static final ThreadLocal<Map<String, RoofSurfaceQuery.Surface>> CACHE = new ThreadLocal<>();
    private static final ThreadLocal<Stats> STATS = new ThreadLocal<>();

    public static final class Stats {
        public int captureCount;
        public long captureNanos;
        public int pairQueries;
        public int budgetExceeded;
        public int intersectionSegments;

        public void reset() {
            captureCount = 0;
            captureNanos = 0L;
            pairQueries = 0;
            budgetExceeded = 0;
            intersectionSegments = 0;
        }
    }

    public static Stats stats() {
        Stats s = STATS.get();
        if (s == null) {
            s = new Stats();
            STATS.set(s);
        }
        return s;
    }

    public static Scope open() {
        return new Scope(CACHE.get(), STATS.get());
    }

    public static final class Scope implements AutoCloseable {
        private final Map<String, RoofSurfaceQuery.Surface> previous;
        private final Stats previousStats;
        private boolean closed;

        private Scope(Map<String, RoofSurfaceQuery.Surface> previous, Stats previousStats) {
            this.previous = previous;
            this.previousStats = previousStats;
            CACHE.set(new LinkedHashMap<>());
            STATS.set(new Stats());
        }

        @Override
        public void close() {
            if (closed) return;
            if (previous == null) CACHE.remove();
            else CACHE.set(previous);
            if (previousStats == null) STATS.remove();
            else STATS.set(previousStats);
            closed = true;
        }
    }

    public static boolean isActive() {
        return CACHE.get() != null;
    }

    public static void put(RoofSurfaceQuery.Surface surface) {
        Map<String, RoofSurfaceQuery.Surface> cache = CACHE.get();
        if (cache == null || surface == null || surface.roofId().isBlank()) return;
        cache.put(surface.roofId(), surface);
        stats().captureCount++;
    }

    public static RoofSurfaceQuery.Surface get(String roofId) {
        Map<String, RoofSurfaceQuery.Surface> cache = CACHE.get();
        if (cache == null || roofId == null) return null;
        return cache.get(roofId.trim());
    }

    public static List<RoofSurfaceQuery.Surface> all() {
        Map<String, RoofSurfaceQuery.Surface> cache = CACHE.get();
        if (cache == null || cache.isEmpty()) return List.of();
        return new ArrayList<>(cache.values());
    }

    public static int size() {
        Map<String, RoofSurfaceQuery.Surface> cache = CACHE.get();
        return cache == null ? 0 : cache.size();
    }
}
