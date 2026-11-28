package com.formacraft.common.generation.component.util;

import com.formacraft.common.semantic.SemanticPart;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Compile-scoped patch semantics (Phase 02.4.1 Task A1).
 * <p>
 * Distinguishes:
 * <ul>
 *   <li><b>Staged (component-local)</b> roles written during generation before slot shift</li>
 *   <li><b>Final ownership</b> (plan-space) after successful emit — for FinalSpatialValidator</li>
 * </ul>
 * Permission checks for the <em>current</em> writer must use the writer's own role
 * (batch / staged), never inherit a prior cell's final role via {@code getOrDefault}.
 * Does not alter public {@code BlockPatch} wire format.
 */
public final class PatchSemanticIndex {
    private PatchSemanticIndex() {}

    /** Final plan-space ownership after a successful PLACE (or cleared by REMOVE). */
    public record Ownership(
            String writerId,
            String hostId,
            ProtectedVoidIndex.SemanticRole role,
            ProtectedVoidIndex.WriteOp op
    ) {
        public Ownership {
            writerId = writerId == null ? "" : writerId.trim();
            hostId = hostId == null ? "" : hostId.trim();
            role = role == null ? ProtectedVoidIndex.SemanticRole.GENERIC : role;
            op = op == null ? ProtectedVoidIndex.WriteOp.PLACE : op;
        }
    }

    private static final ThreadLocal<Map<Long, ProtectedVoidIndex.SemanticRole>> STAGED = new ThreadLocal<>();
    private static final ThreadLocal<Map<Long, Ownership>> FINAL = new ThreadLocal<>();

    public static Scope open() {
        var scope = new Scope(STAGED.get(), FINAL.get());
        STAGED.set(new HashMap<>());
        FINAL.set(new LinkedHashMap<>());
        return scope;
    }

    public static final class Scope implements AutoCloseable {
        private final Map<Long, ProtectedVoidIndex.SemanticRole> prevStaged;
        private final Map<Long, Ownership> prevFinal;
        private boolean closed;

        private Scope(
                Map<Long, ProtectedVoidIndex.SemanticRole> prevStaged,
                Map<Long, Ownership> prevFinal
        ) {
            this.prevStaged = prevStaged;
            this.prevFinal = prevFinal;
        }

        @Override
        public void close() {
            if (closed) return;
            if (prevStaged == null) STAGED.remove();
            else STAGED.set(prevStaged);
            if (prevFinal == null) FINAL.remove();
            else FINAL.set(prevFinal);
            closed = true;
        }
    }

    public static boolean isActive() {
        return FINAL.get() != null;
    }

    /**
     * Stage a component-local role before slot→plan translation.
     * Keys are host/component relative (same frame as unshifted BlockPatch).
     */
    public static void stageLocal(long localKey, ProtectedVoidIndex.SemanticRole role) {
        var c = STAGED.get();
        if (c == null || role == null) return;
        c.put(localKey, role);
    }

    public static void stageLocal(int lx, int ly, int lz, ProtectedVoidIndex.SemanticRole role) {
        if (!MassBooleanComposition.inPackRange3(lx, ly, lz)) return;
        stageLocal(MassBooleanComposition.pack3(lx, ly, lz), role);
    }

    /** @deprecated Prefer {@link #stageLocal}; puts into final plan-space ownership without writer id. */
    @Deprecated
    public static void put(long planKey, ProtectedVoidIndex.SemanticRole role) {
        // Compat: treat as staged local during generate; EmitPass promotes with writer.
        stageLocal(planKey, role);
    }

    /** @deprecated Prefer {@link #stageLocal}. */
    @Deprecated
    public static void put(int planX, int planY, int planZ, ProtectedVoidIndex.SemanticRole role) {
        stageLocal(planX, planY, planZ, role);
    }

    public static ProtectedVoidIndex.SemanticRole staged(long localKey) {
        var c = STAGED.get();
        return c == null ? null : c.get(localKey);
    }

    /**
     * Role for the <em>current</em> write: staged local (pre-shift) or batch fallback.
     * Never returns a prior writer's final ownership role.
     */
    public static ProtectedVoidIndex.SemanticRole roleForCurrentWrite(
            int localX, int localY, int localZ,
            ProtectedVoidIndex.SemanticRole batchFallback
    ) {
        if (MassBooleanComposition.inPackRange3(localX, localY, localZ)) {
            ProtectedVoidIndex.SemanticRole staged = staged(
                    MassBooleanComposition.pack3(localX, localY, localZ));
            if (staged != null) return staged;
        }
        return batchFallback == null ? ProtectedVoidIndex.SemanticRole.GENERIC : batchFallback;
    }

    public static Ownership getOwnership(long planKey) {
        var c = FINAL.get();
        return c == null ? null : c.get(planKey);
    }

    public static void commitOwnership(
            long planKey,
            String writerId,
            String hostId,
            ProtectedVoidIndex.SemanticRole role,
            ProtectedVoidIndex.WriteOp op
    ) {
        var c = FINAL.get();
        if (c == null || role == null) return;
        if (op == ProtectedVoidIndex.WriteOp.REMOVE) {
            c.remove(planKey);
            return;
        }
        c.put(planKey, new Ownership(writerId, hostId, role, op));
    }

    public static void commitOwnership(
            int planX, int planY, int planZ,
            String writerId,
            String hostId,
            ProtectedVoidIndex.SemanticRole role,
            ProtectedVoidIndex.WriteOp op
    ) {
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return;
        commitOwnership(MassBooleanComposition.pack3(planX, planY, planZ), writerId, hostId, role, op);
    }

    /** Clear component-local staging after a component finishes emit. */
    public static void clearStaged() {
        var c = STAGED.get();
        if (c != null) c.clear();
    }

    /** @deprecated Use {@link #roleForCurrentWrite}; must not inherit prior ownership. */
    @Deprecated
    public static ProtectedVoidIndex.SemanticRole get(long planKey) {
        Ownership o = getOwnership(planKey);
        return o == null ? null : o.role();
    }

    /** @deprecated Prefer {@link #roleForCurrentWrite} for permission. */
    @Deprecated
    public static ProtectedVoidIndex.SemanticRole getOrDefault(
            long planKey, ProtectedVoidIndex.SemanticRole fallback
    ) {
        // Intentionally does NOT read final ownership — that contaminated later writers (A1).
        ProtectedVoidIndex.SemanticRole staged = staged(planKey);
        return staged == null ? fallback : staged;
    }

    /** Role-only map for legacy callers; prefer {@link #ownershipSnapshot()}. */
    public static Map<Long, ProtectedVoidIndex.SemanticRole> snapshot() {
        var c = FINAL.get();
        if (c == null || c.isEmpty()) return Map.of();
        Map<Long, ProtectedVoidIndex.SemanticRole> out = new LinkedHashMap<>();
        for (var e : c.entrySet()) {
            out.put(e.getKey(), e.getValue().role());
        }
        return Collections.unmodifiableMap(out);
    }

    public static Map<Long, Ownership> ownershipSnapshot() {
        var c = FINAL.get();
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
                    ProtectedVoidIndex.SemanticRole.GENERIC;
            case PATH_BASE, PATH_EDGE, ROAD_EDGE -> ProtectedVoidIndex.SemanticRole.LANDSCAPE;
            default -> ProtectedVoidIndex.SemanticRole.GENERIC;
        };
    }
}
