package com.formacraft.common.generation.component.util;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Compile-scoped pair → (Op → exact cells) (Phase 02.3.5 Task C).
 * <p>
 * Empty cell set for a registered pair means <strong>deny</strong> (not allow-all).
 * Empty ops set denies all operations. Cells are never cross-merged across ops.
 * Classification: HARD_CONSTRAINT provenance for junction/interlock writes.
 */
public final class JunctionGrantIndex {
    private JunctionGrantIndex() {}

    public enum Op { OMIT, CARVE, PLACE, PROTECT, OVERWRITE }

    public record Grant(
            String aId,
            String bId,
            Map<Op, Set<Long>> cellsByOp,
            String provenance
    ) {
        public Grant {
            aId = aId == null ? "" : aId.trim();
            bId = bId == null ? "" : bId.trim();
            Map<Op, Set<Long>> copy = new EnumMap<>(Op.class);
            if (cellsByOp != null) {
                for (var e : cellsByOp.entrySet()) {
                    if (e.getKey() == null) continue;
                    copy.put(e.getKey(), e.getValue() == null ? Set.of() : Set.copyOf(e.getValue()));
                }
            }
            cellsByOp = Collections.unmodifiableMap(copy);
            provenance = provenance == null ? "" : provenance;
        }

        /** Compat view: union of all op cells. */
        public Set<Long> planCells() {
            Set<Long> all = new LinkedHashSet<>();
            for (Set<Long> cells : cellsByOp.values()) all.addAll(cells);
            return Set.copyOf(all);
        }

        /** Compat view: ops that have any cells (or explicitly registered empty deny). */
        public Set<Op> ops() {
            return Set.copyOf(cellsByOp.keySet());
        }

        public boolean allows(Op op, long planCellKey) {
            if (op == null) op = Op.OVERWRITE;
            if (cellsByOp.isEmpty()) return false; // empty ops = deny all
            Set<Long> cells = cellsByOp.get(op);
            if (cells == null) return false; // op not authorized for this pair
            if (cells.isEmpty()) return false; // registered empty = deny
            return cells.contains(planCellKey);
        }
    }

    private static final ThreadLocal<Map<String, Grant>> CACHE = new ThreadLocal<>();

    public static Scope open() {
        var scope = new Scope(CACHE.get());
        CACHE.set(new HashMap<>());
        return scope;
    }

    public static final class Scope implements AutoCloseable {
        private final Map<String, Grant> previous;
        private boolean closed;

        private Scope(Map<String, Grant> previous) {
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

    public static void clear() {
        var c = CACHE.get();
        if (c != null) c.clear();
    }

    private static String key(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        if (x.compareTo(y) <= 0) return x + "\0" + y;
        return y + "\0" + x;
    }

    public static void put(Grant grant) {
        if (grant == null || grant.aId().isEmpty() || grant.bId().isEmpty()) return;
        var cache = CACHE.get();
        if (cache == null) return;
        String k = key(grant.aId(), grant.bId());
        Grant prev = cache.get(k);
        if (prev == null) {
            cache.put(k, grant);
            return;
        }
        // Merge per-op cells only — never cross-authorize ops onto foreign cells (P1-04).
        Map<Op, Set<Long>> merged = new EnumMap<>(Op.class);
        for (Op op : Op.values()) {
            Set<Long> cells = new LinkedHashSet<>();
            if (prev.cellsByOp().containsKey(op)) cells.addAll(prev.cellsByOp().get(op));
            if (grant.cellsByOp().containsKey(op)) cells.addAll(grant.cellsByOp().get(op));
            if (prev.cellsByOp().containsKey(op) || grant.cellsByOp().containsKey(op)) {
                merged.put(op, cells);
            }
        }
        cache.put(k, new Grant(prev.aId(), prev.bId(), merged,
                prev.provenance().isEmpty() ? grant.provenance()
                        : prev.provenance() + ";" + grant.provenance()));
    }

    public static void put(
            String aId, String bId, Set<Long> planCells, Set<Op> ops, String provenance
    ) {
        Map<Op, Set<Long>> byOp = new EnumMap<>(Op.class);
        Set<Op> opSet = ops == null ? Set.of() : ops;
        Set<Long> cells = planCells == null ? Set.of() : planCells;
        if (opSet.isEmpty()) {
            // Explicit empty ops → register OVERWRITE with empty cells = deny (compat path).
            byOp.put(Op.OVERWRITE, Set.of());
        } else {
            for (Op op : opSet) {
                byOp.put(op, cells);
            }
        }
        put(new Grant(aId, bId, byOp, provenance));
    }

    /** Preferred: authorize exact cells for a single operation. */
    public static void putOp(
            String aId, String bId, Op op, Set<Long> planCells, String provenance
    ) {
        Map<Op, Set<Long>> byOp = new EnumMap<>(Op.class);
        byOp.put(op == null ? Op.OVERWRITE : op, planCells == null ? Set.of() : planCells);
        put(new Grant(aId, bId, byOp, provenance));
    }

    public static Grant get(String aId, String bId) {
        var cache = CACHE.get();
        if (cache == null) return null;
        return cache.get(key(aId, bId));
    }

    /**
     * Cell authority for writer↔owner pair.
     * @return true if a grant exists and contains the cell for the op; false if missing/empty/miss
     */
    public static boolean allowsCell(String writerId, String ownerId, long planCellKey, Op op) {
        Grant g = get(writerId, ownerId);
        if (g == null) return false;
        return g.allows(op == null ? Op.OVERWRITE : op, planCellKey);
    }

    /** True when a pair grant was registered (even if empty). */
    public static boolean hasPair(String aId, String bId) {
        return get(aId, bId) != null;
    }

    public static Map<String, Grant> snapshot() {
        var cache = CACHE.get();
        return cache == null ? Map.of() : Map.copyOf(cache);
    }

    /**
     * Restore a prior snapshot (Phase 02.4.2.2 Final Gate — revoke failed composition grants).
     * When {@code snap} is empty/null, clears the active cache without closing the scope.
     */
    public static void restore(Map<String, Grant> snap) {
        var cache = CACHE.get();
        if (cache == null) return;
        cache.clear();
        if (snap == null || snap.isEmpty()) return;
        for (var e : snap.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            cache.put(e.getKey(), e.getValue());
        }
    }

    /** Persist grants for emit rehydration after the repair-scope ThreadLocal closes. */
    public static List<Map<String, Object>> toMetaList() {
        var cache = CACHE.get();
        if (cache == null || cache.isEmpty()) return List.of();
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Grant g : cache.values()) {
            // Emit one meta row per op to avoid cross-authorization on reload.
            for (var e : g.cellsByOp().entrySet()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("a", g.aId());
                m.put("b", g.bId());
                m.put("cells", new java.util.ArrayList<>(e.getValue()));
                m.put("ops", List.of(e.getKey().name()));
                m.put("provenance", g.provenance());
                out.add(m);
            }
        }
        return out;
    }

    /** Reload grants stamped on {@code plan_meta.compiler_junction_grants}. */
    public static void loadFromMeta(Object raw) {
        if (!(raw instanceof java.util.Collection<?> col) || !isActive()) return;
        for (Object item : col) {
            if (!(item instanceof Map<?, ?> m)) continue;
            String a = String.valueOf(m.get("a") == null ? "" : m.get("a")).trim();
            String b = String.valueOf(m.get("b") == null ? "" : m.get("b")).trim();
            if (a.isEmpty() || b.isEmpty()) continue;
            Set<Long> cells = new LinkedHashSet<>();
            Object cellsRaw = m.get("cells");
            if (cellsRaw instanceof java.util.Collection<?> cc) {
                for (Object o : cc) {
                    if (o instanceof Number n) cells.add(n.longValue());
                    else if (o != null) {
                        try {
                            cells.add(Long.parseLong(String.valueOf(o)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            Set<Op> ops = new LinkedHashSet<>();
            Object opsRaw = m.get("ops");
            if (opsRaw instanceof java.util.Collection<?> oc) {
                for (Object o : oc) {
                    if (o != null) ops.add(parseOp(String.valueOf(o)));
                }
            }
            if (ops.isEmpty()) ops.add(Op.OVERWRITE);
            String prov = m.get("provenance") == null ? "" : String.valueOf(m.get("provenance"));
            put(a, b, cells, ops, prov);
        }
    }

    public static Op parseOp(String raw) {
        if (raw == null || raw.isBlank()) return Op.OVERWRITE;
        try {
            return Op.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Op.OVERWRITE;
        }
    }

    public static boolean samePair(String a, String b, String c, String d) {
        return Objects.equals(key(a, b), key(c, d));
    }
}
