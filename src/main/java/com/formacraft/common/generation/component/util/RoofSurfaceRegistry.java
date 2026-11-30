package com.formacraft.common.generation.component.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compile-scoped authoritative roof surfaces captured from real emit output
 * (Phase 02.4.2.2-A/C). Classification: GEOMETRY.
 * <p>
 * Populated by {@code ComponentEmitPass} after trim + occupancy commit.
 * Pair facts live in the same scope so composition never reads stale ThreadLocal.
 */
public final class RoofSurfaceRegistry {
    private RoofSurfaceRegistry() {}

    private static final ThreadLocal<Map<String, RoofSurfaceQuery.Surface>> CACHE = new ThreadLocal<>();
    private static final ThreadLocal<Stats> STATS = new ThreadLocal<>();
    /** Compile-scoped mutable store (cleared with Scope). */
    private static final ThreadLocal<List<?>> PAIR_FACTS = new ThreadLocal<>();
    /** Survives Scope.close so post-compile audits/tests can read the last published graph. */
    private static final ThreadLocal<List<?>> PAIR_FACTS_PUBLISHED = new ThreadLocal<>();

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
        return new Scope(CACHE.get(), STATS.get(), PAIR_FACTS.get());
    }

    public static final class Scope implements AutoCloseable {
        private final Map<String, RoofSurfaceQuery.Surface> previous;
        private final Stats previousStats;
        private final List<?> previousPairs;
        private boolean closed;

        private Scope(
                Map<String, RoofSurfaceQuery.Surface> previous,
                Stats previousStats,
                List<?> previousPairs
        ) {
            this.previous = previous;
            this.previousStats = previousStats;
            this.previousPairs = previousPairs;
            CACHE.set(new LinkedHashMap<>());
            STATS.set(new Stats());
            PAIR_FACTS.set(new ArrayList<>());
            // Isolate this compile from prior published pair facts (P1).
            PAIR_FACTS_PUBLISHED.remove();
        }

        @Override
        public void close() {
            if (closed) return;
            if (previous == null) CACHE.remove();
            else CACHE.set(previous);
            if (previousStats == null) STATS.remove();
            else STATS.set(previousStats);
            if (previousPairs == null) PAIR_FACTS.remove();
            else PAIR_FACTS.set(previousPairs);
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

    /** Compile-scoped pair facts (typed by caller — typically RoofRelationAudit.PairFact). */
    @SuppressWarnings("unchecked")
    public static <T> void setPairFacts(List<T> pairs) {
        if (PAIR_FACTS.get() == null) {
            PAIR_FACTS.set(new ArrayList<>());
        }
        List<T> store = (List<T>) PAIR_FACTS.get();
        store.clear();
        if (pairs != null) store.addAll(pairs);
        // Publish immutable snapshot for post-scope readers (composition during scope uses store).
        PAIR_FACTS_PUBLISHED.set(pairs == null ? List.of() : List.copyOf(pairs));
    }

    @SuppressWarnings("unchecked")
    public static <T> List<T> pairFacts() {
        List<?> scoped = PAIR_FACTS.get();
        if (scoped != null && !scoped.isEmpty()) {
            return List.copyOf((List<T>) scoped);
        }
        List<?> published = PAIR_FACTS_PUBLISHED.get();
        if (published == null || published.isEmpty()) return List.of();
        return List.copyOf((List<T>) published);
    }

    public static void clearPairFacts() {
        List<?> p = PAIR_FACTS.get();
        if (p != null) p.clear();
        PAIR_FACTS_PUBLISHED.remove();
    }
}
