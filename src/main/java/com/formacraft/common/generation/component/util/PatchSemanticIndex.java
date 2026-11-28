package com.formacraft.common.generation.component.util;

import com.formacraft.common.semantic.SemanticPart;

import java.util.HashMap;
import java.util.Map;

/**
 * Compile-scoped per-cell patch semantics (Phase 02.3.5 Task C).
 * Does not alter public {@code BlockPatch} wire format — sidecar only.
 */
public final class PatchSemanticIndex {
    private PatchSemanticIndex() {}

    private static final ThreadLocal<Map<Long, ProtectedVoidIndex.SemanticRole>> CACHE = new ThreadLocal<>();

    public static Scope open() {
        var scope = new Scope(CACHE.get());
        CACHE.set(new HashMap<>());
        return scope;
    }

    public static final class Scope implements AutoCloseable {
        private final Map<Long, ProtectedVoidIndex.SemanticRole> previous;
        private boolean closed;

        private Scope(Map<Long, ProtectedVoidIndex.SemanticRole> previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) return;
            if (previous == null) CACHE.remove();
            else CACHE.set(previous);
            closed = true;
        }
    }

    public static boolean isActive() {
        return CACHE.get() != null;
    }

    public static void put(long planKey, ProtectedVoidIndex.SemanticRole role) {
        var c = CACHE.get();
        if (c == null || role == null) return;
        c.put(planKey, role);
    }

    public static void put(int planX, int planY, int planZ, ProtectedVoidIndex.SemanticRole role) {
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return;
        put(MassBooleanComposition.pack3(planX, planY, planZ), role);
    }

    public static ProtectedVoidIndex.SemanticRole get(long planKey) {
        var c = CACHE.get();
        return c == null ? null : c.get(planKey);
    }

    public static ProtectedVoidIndex.SemanticRole getOrDefault(
            long planKey, ProtectedVoidIndex.SemanticRole fallback
    ) {
        ProtectedVoidIndex.SemanticRole r = get(planKey);
        return r == null ? fallback : r;
    }

    /** Immutable copy for final spatial validation after ThreadLocal scope closes. */
    public static Map<Long, ProtectedVoidIndex.SemanticRole> snapshot() {
        var c = CACHE.get();
        return c == null || c.isEmpty() ? Map.of() : Map.copyOf(c);
    }

    public static ProtectedVoidIndex.SemanticRole fromPart(SemanticPart part) {
        if (part == null) return ProtectedVoidIndex.SemanticRole.GENERIC;
        return switch (part) {
            case FLOOR, WALKWAY_FLOOR, COURTYARD_FLOOR, ROAD_SURFACE ->
                    ProtectedVoidIndex.SemanticRole.FLOOR;
            case WALL, WALL_BASE, WALL_ACCENT, TOWER_WALL, TOWER_CORE, BATTLEMENT ->
                    ProtectedVoidIndex.SemanticRole.WALL;
            case PILLAR -> ProtectedVoidIndex.SemanticRole.COLUMN;
            case FOUNDATION -> ProtectedVoidIndex.SemanticRole.FOUNDATION;
            case STAIRS, STAIR_STEP -> ProtectedVoidIndex.SemanticRole.STAIR;
            case RAILING -> ProtectedVoidIndex.SemanticRole.RAILING;
            case DOOR, DOORWAY, WINDOW, GATE_OPENING, GATE_LINTEL ->
                    ProtectedVoidIndex.SemanticRole.GENERIC; // openings use GENERIC; Emit maps OPENING via type
            case PATH_BASE, PATH_EDGE, ROAD_EDGE -> ProtectedVoidIndex.SemanticRole.LANDSCAPE;
            default -> ProtectedVoidIndex.SemanticRole.GENERIC;
        };
    }
}
