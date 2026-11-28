package com.formacraft.common.generation.component.util;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Compile-scoped protected spatial voids (Phase 02.3.4 / 02.3.5).
 * <p>
 * Kinds are spatial uses (COURTYARD / ATRIUM / …), not building presets.
 * Cells are plan-space pack3 keys. Classification: HARD_CONSTRAINT execution of USER/AI
 * spatial intent — never keyword building routers.
 * <p>
 * Overlap rule (P0-01): a writer is denied when <em>any</em> covering space denies; all
 * covering spaces must allow (or the cell is uncovered).
 */
public final class ProtectedVoidIndex {
    private ProtectedVoidIndex() {}

    /** Max voxels per single protected space (HARD_CONSTRAINT budget). */
    public static final int MAX_CELLS_PER_SPACE = 50_000;
    /** Max voxels across all spaces in one compile. */
    public static final int MAX_CELLS_TOTAL = 250_000;

    public enum Kind {
        COURTYARD,
        ATRIUM,
        STAIRWELL,
        PILOTIS,
        PASSAGE,
        DOUBLE_HEIGHT,
        GENERIC_PROTECTED_VOID
    }

    public enum Policy {
        /** Keep empty; deny generic PLACE/CARVE. */
        PROTECT,
        /** Explicit world-clear REMOVE then protect. */
        CLEAR_AND_PROTECT,
        /** Floor slabs skip; walls/columns may remain. */
        SKIP_SLABS,
        /** Bound specialty writers (stair/column/rail) may PLACE when host matches. */
        RESERVE
    }

    /** Patch / generator write operation. */
    public enum WriteOp {
        PLACE,
        REMOVE,
        CARVE,
        OMIT
    }

    /**
     * Actual block semantic — not component type. MASS_MAIN is never a SemanticRole.
     */
    public enum SemanticRole {
        FLOOR,
        WALL,
        COLUMN,
        RAILING,
        STAIR,
        FOUNDATION,
        LANDSCAPE,
        COURTYARD_FLOOR,
        GENERIC
    }

    public record Space(
            String id,
            String hostId,
            Kind kind,
            Policy policy,
            Set<Long> planCells,
            Set<String> allowRoles,
            Set<String> allowComponentIds,
            String provenance
    ) {
        public Space {
            id = id == null ? "" : id.trim();
            hostId = hostId == null ? "" : hostId.trim();
            kind = kind == null ? Kind.GENERIC_PROTECTED_VOID : kind;
            policy = policy == null ? Policy.PROTECT : policy;
            planCells = planCells == null ? Set.of() : Set.copyOf(planCells);
            allowRoles = allowRoles == null ? Set.of() : Set.copyOf(allowRoles);
            allowComponentIds = allowComponentIds == null ? Set.of() : Set.copyOf(allowComponentIds);
            provenance = provenance == null ? "" : provenance;
        }

        /**
         * @deprecated Prefer {@link #evaluate(String, String, SemanticRole, WriteOp)}.
         */
        @Deprecated
        public boolean allowsWriter(String componentId, String role) {
            return !evaluate(componentId, null, parseSemanticRole(role), WriteOp.PLACE).denied();
        }

        /**
         * Per-space decision. Exception lists only unlock <em>this</em> space.
         */
        public WriteDecision evaluate(
                String writerId, String writerHostId, SemanticRole role, WriteOp op
        ) {
            WriteOp operation = op == null ? WriteOp.PLACE : op;
            SemanticRole semantic = role == null ? SemanticRole.GENERIC : role;
            boolean listed = isExplicitlyAllowed(writerId, semantic);

            return switch (policy) {
                case PROTECT -> evaluateProtect(listed, operation);
                case CLEAR_AND_PROTECT -> evaluateClearAndProtect(listed, operation);
                case SKIP_SLABS -> evaluateSkipSlabs(listed, semantic, operation);
                case RESERVE -> evaluateReserve(writerId, writerHostId, semantic, operation, listed);
            };
        }

        private WriteDecision evaluateProtect(boolean listed, WriteOp operation) {
            if (operation == WriteOp.OMIT) return WriteDecision.allow();
            if (operation == WriteOp.REMOVE) {
                // PROTECT never auto-upgrades to world clear — only explicit allow list may REMOVE.
                return listed ? WriteDecision.allow() : WriteDecision.deny(id, "PROTECT denies REMOVE");
            }
            if (operation == WriteOp.PLACE || operation == WriteOp.CARVE) {
                return listed ? WriteDecision.allow() : WriteDecision.deny(id, "PROTECT denies " + operation);
            }
            return WriteDecision.deny(id, "PROTECT denies " + operation);
        }

        private WriteDecision evaluateClearAndProtect(boolean listed, WriteOp operation) {
            if (operation == WriteOp.OMIT) return WriteDecision.allow();
            if (operation == WriteOp.REMOVE) {
                // Authorized clear path: CLEAR policy always permits REMOVE (unique clearer).
                return WriteDecision.allow();
            }
            if (operation == WriteOp.PLACE || operation == WriteOp.CARVE) {
                return listed ? WriteDecision.allow()
                        : WriteDecision.deny(id, "CLEAR_AND_PROTECT denies " + operation);
            }
            return WriteDecision.deny(id, "CLEAR_AND_PROTECT denies " + operation);
        }

        private WriteDecision evaluateSkipSlabs(boolean listed, SemanticRole semantic, WriteOp operation) {
            if (operation == WriteOp.OMIT || operation == WriteOp.REMOVE) return WriteDecision.allow();
            if (operation == WriteOp.PLACE || operation == WriteOp.CARVE) {
                if (semantic == SemanticRole.FLOOR || semantic == SemanticRole.COURTYARD_FLOOR) {
                    return listed ? WriteDecision.allow()
                            : WriteDecision.deny(id, "SKIP_SLABS denies floor " + operation);
                }
                // Walls, columns, stairs, etc. remain.
                return WriteDecision.allow();
            }
            return WriteDecision.allow();
        }

        private WriteDecision evaluateReserve(
                String writerId, String writerHostId, SemanticRole semantic, WriteOp operation, boolean listed
        ) {
            if (operation == WriteOp.OMIT) return WriteDecision.allow();
            if (operation == WriteOp.REMOVE) {
                return listed ? WriteDecision.allow() : WriteDecision.deny(id, "RESERVE denies REMOVE");
            }
            boolean idBound = writerId != null && !allowComponentIds.isEmpty()
                    && allowComponentIds.contains(writerId.trim());
            boolean roleBound = isRoleAllowed(semantic);
            if (!idBound && !roleBound) {
                return WriteDecision.deny(id, "RESERVE: writer not on allow list");
            }
            // Role-only grants require host binding when space declares host_id (P1-01).
            if (!idBound && !hostId.isEmpty()) {
                String wh = writerHostId == null ? "" : writerHostId.trim();
                boolean hostBound = !wh.isEmpty() && wh.equalsIgnoreCase(hostId);
                boolean isHost = writerId != null && writerId.trim().equalsIgnoreCase(hostId);
                if (!hostBound && !isHost) {
                    return WriteDecision.deny(id, "RESERVE: writer host mismatch");
                }
            }
            return WriteDecision.allow();
        }

        private boolean isRoleAllowed(SemanticRole semantic) {
            if (semantic == null || allowRoles.isEmpty()) return false;
            if (allowRoles.contains(semantic.name())) return true;
            if (semantic == SemanticRole.STAIR
                    && (allowRoles.contains("STAIR") || allowRoles.contains("STAIR_SYSTEM"))) {
                return true;
            }
            if (semantic == SemanticRole.COLUMN && allowRoles.contains("COLUMN")) return true;
            if (semantic == SemanticRole.RAILING
                    && (allowRoles.contains("RAIL") || allowRoles.contains("RAILING"))) {
                return true;
            }
            if (semantic == SemanticRole.FOUNDATION && allowRoles.contains("FOUNDATION")) return true;
            if (semantic == SemanticRole.LANDSCAPE && allowRoles.contains("LANDSCAPE")) return true;
            if (semantic == SemanticRole.COURTYARD_FLOOR
                    && (allowRoles.contains("COURTYARD_FLOOR") || allowRoles.contains("PATH"))) {
                return true;
            }
            return false;
        }

        private boolean isExplicitlyAllowed(String writerId, SemanticRole semantic) {
            if (writerId != null && !allowComponentIds.isEmpty()
                    && allowComponentIds.contains(writerId.trim())) {
                return true;
            }
            if (semantic != null && !allowRoles.isEmpty()) {
                String roleName = semantic.name();
                if (allowRoles.contains(roleName)) return true;
                // Compat aliases used in 02.3.4 fixtures.
                if (semantic == SemanticRole.STAIR
                        && (allowRoles.contains("STAIR") || allowRoles.contains("STAIR_SYSTEM"))) {
                    return true;
                }
                if (semantic == SemanticRole.COLUMN && allowRoles.contains("COLUMN")) return true;
                if (semantic == SemanticRole.RAILING
                        && (allowRoles.contains("RAIL") || allowRoles.contains("RAILING"))) {
                    return true;
                }
                if (semantic == SemanticRole.FOUNDATION && allowRoles.contains("FOUNDATION")) return true;
                if (semantic == SemanticRole.LANDSCAPE && allowRoles.contains("LANDSCAPE")) return true;
                if (semantic == SemanticRole.COURTYARD_FLOOR
                        && (allowRoles.contains("COURTYARD_FLOOR") || allowRoles.contains("PATH"))) {
                    return true;
                }
            }
            return false;
        }
    }

    public record WriteDecision(boolean denied, String spaceId, String reason) {
        public static WriteDecision allow() {
            return new WriteDecision(false, "", "");
        }

        public static WriteDecision deny(String spaceId, String reason) {
            return new WriteDecision(true, spaceId == null ? "" : spaceId, reason == null ? "" : reason);
        }
    }

    /**
     * Immutable snapshot for postprocess / final validation after ThreadLocal scope closes.
     */
    public record Snapshot(Map<String, Space> spaces, Set<Long> cellIndex) {
        public Snapshot {
            spaces = spaces == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(spaces));
            cellIndex = cellIndex == null ? Set.of() : Set.copyOf(cellIndex);
        }

        public static Snapshot empty() {
            return new Snapshot(Map.of(), Set.of());
        }

        public boolean isEmpty() {
            return spaces.isEmpty();
        }

        public boolean isProtected(int planX, int planY, int planZ) {
            if (cellIndex.isEmpty()) return false;
            if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return false;
            return cellIndex.contains(MassBooleanComposition.pack3(planX, planY, planZ));
        }

        public boolean deniesWriter(
                long planKey, String writerId, String writerHostId, SemanticRole role, WriteOp op
        ) {
            if (spaces.isEmpty() || !cellIndex.contains(planKey)) return false;
            for (Space s : spaces.values()) {
                if (!s.planCells().contains(planKey)) continue;
                WriteDecision d = s.evaluate(writerId, writerHostId, role, op);
                if (d.denied()) return true;
            }
            return false;
        }

        /** Compat: PLACE + role string. */
        public boolean deniesWriter(long planKey, String writerId, String role) {
            return deniesWriter(planKey, writerId, null, parseSemanticRole(role), WriteOp.PLACE);
        }

        public Set<Long> clearCells() {
            Set<Long> out = new LinkedHashSet<>();
            for (Space s : spaces.values()) {
                if (s.policy() == Policy.CLEAR_AND_PROTECT) {
                    out.addAll(s.planCells());
                }
            }
            return out;
        }
    }

    private static final ThreadLocal<Map<String, Space>> CACHE = new ThreadLocal<>();
    private static final ThreadLocal<Set<Long>> CELL_INDEX = new ThreadLocal<>();

    public static Scope open() {
        var scope = new Scope(CACHE.get(), CELL_INDEX.get());
        CACHE.set(new LinkedHashMap<>());
        CELL_INDEX.set(new HashSet<>());
        return scope;
    }

    public static final class Scope implements AutoCloseable {
        private final Map<String, Space> prevSpaces;
        private final Set<Long> prevCells;
        private boolean closed;

        private Scope(Map<String, Space> prevSpaces, Set<Long> prevCells) {
            this.prevSpaces = prevSpaces;
            this.prevCells = prevCells;
        }

        @Override
        public void close() {
            if (closed) return;
            if (prevSpaces == null) CACHE.remove();
            else CACHE.set(prevSpaces);
            if (prevCells == null) CELL_INDEX.remove();
            else CELL_INDEX.set(prevCells);
            closed = true;
        }
    }

    public static boolean isActive() {
        return CACHE.get() != null;
    }

    public static void put(Space space) {
        if (space == null || space.id().isEmpty() || !isActive()) return;
        if (space.planCells().size() > MAX_CELLS_PER_SPACE) {
            throw new IllegalArgumentException(
                    "E_PROTECTED_SPACE_BUDGET: space " + space.id()
                            + " exceeds " + MAX_CELLS_PER_SPACE + " cells");
        }
        Set<Long> cells = CELL_INDEX.get();
        if (cells != null && cells.size() + space.planCells().size() > MAX_CELLS_TOTAL) {
            throw new IllegalArgumentException(
                    "E_PROTECTED_SPACE_BUDGET: total protected cells exceed " + MAX_CELLS_TOTAL);
        }
        Map<String, Space> cache = CACHE.get();
        if (cache.containsKey(space.id())) {
            // Merge cells — do not silently replace (multi-region).
            Space prev = cache.get(space.id());
            Set<Long> merged = new LinkedHashSet<>(prev.planCells());
            merged.addAll(space.planCells());
            Space combined = new Space(prev.id(), prev.hostId(), prev.kind(), prev.policy(),
                    merged, unionStrings(prev.allowRoles(), space.allowRoles()),
                    unionStrings(prev.allowComponentIds(), space.allowComponentIds()),
                    prev.provenance().isEmpty() ? space.provenance() : prev.provenance());
            cache.put(space.id(), combined);
            if (cells != null) cells.addAll(space.planCells());
            return;
        }
        cache.put(space.id(), space);
        if (cells != null) cells.addAll(space.planCells());
    }

    public static Space get(String id) {
        var c = CACHE.get();
        return c == null || id == null ? null : c.get(id.trim());
    }

    /** Live ThreadLocal view as immutable snapshot. */
    public static Snapshot snapshot() {
        var c = CACHE.get();
        var cells = CELL_INDEX.get();
        if (c == null) return Snapshot.empty();
        return new Snapshot(c, cells == null ? Set.of() : cells);
    }

    /** @deprecated Prefer {@link #snapshot()} for postprocess. */
    @Deprecated
    public static Map<String, Space> snapshotMap() {
        var c = CACHE.get();
        return c == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(c));
    }

    public static boolean isProtected(int planX, int planY, int planZ) {
        Set<Long> cells = CELL_INDEX.get();
        if (cells == null || cells.isEmpty()) return false;
        if (!MassBooleanComposition.inPackRange3(planX, planY, planZ)) return false;
        return cells.contains(MassBooleanComposition.pack3(planX, planY, planZ));
    }

    public static boolean isProtectedKey(long planKey) {
        Set<Long> cells = CELL_INDEX.get();
        return cells != null && cells.contains(planKey);
    }

    /**
     * True when any covering space denies the writer (P0-01).
     * All covering spaces must allow for the write to proceed.
     */
    public static boolean deniesWriter(
            long planKey, String writerId, String writerHostId, SemanticRole role, WriteOp op
    ) {
        return snapshot().deniesWriter(planKey, writerId, writerHostId, role, op);
    }

    /** Compat overload used by EmitPass / tests — PLACE with role string. */
    public static boolean deniesWriter(long planKey, String componentId, String role) {
        return deniesWriter(planKey, componentId, null, parseSemanticRole(role), WriteOp.PLACE);
    }

    public static boolean deniesWriter(
            long planKey, String writerId, String writerHostId, String role, WriteOp op
    ) {
        return deniesWriter(planKey, writerId, writerHostId, parseSemanticRole(role), op);
    }

    public static Set<Long> allPlanKeys() {
        Set<Long> cells = CELL_INDEX.get();
        return cells == null ? Set.of() : Set.copyOf(cells);
    }

    public static Set<Long> clearCells() {
        return snapshot().clearCells();
    }

    public static List<Map<String, Object>> toMetaList() {
        var c = CACHE.get();
        if (c == null || c.isEmpty()) return List.of();
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Space s : c.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id());
            m.put("host_id", s.hostId());
            m.put("kind", s.kind().name());
            m.put("policy", s.policy().name());
            m.put("cells", new java.util.ArrayList<>(s.planCells()));
            m.put("allow_roles", new java.util.ArrayList<>(s.allowRoles()));
            m.put("allow_component_ids", new java.util.ArrayList<>(s.allowComponentIds()));
            m.put("provenance", s.provenance());
            out.add(m);
        }
        return out;
    }

    public static void loadFromMeta(Object raw) {
        if (!(raw instanceof java.util.Collection<?> col) || !isActive()) return;
        for (Object item : col) {
            if (!(item instanceof Map<?, ?> m)) continue;
            String id = str(m.get("id"));
            if (id.isEmpty()) continue;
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
            put(new Space(
                    id,
                    str(m.get("host_id")),
                    parseKind(str(m.get("kind"))),
                    parsePolicyStrict(str(m.get("policy"))),
                    cells,
                    stringSet(m.get("allow_roles")),
                    stringSet(m.get("allow_component_ids")),
                    str(m.get("provenance"))
            ));
        }
    }

    public static Kind parseKind(String raw) {
        if (raw == null || raw.isBlank()) return Kind.GENERIC_PROTECTED_VOID;
        String s = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return Kind.valueOf(s);
        } catch (IllegalArgumentException ex) {
            if (s.contains("COURTYARD") || s.contains("YARD")) return Kind.COURTYARD;
            if (s.contains("ATRIUM")) return Kind.ATRIUM;
            if (s.contains("STAIR")) return Kind.STAIRWELL;
            if (s.contains("PILOT") || s.contains("STILT")) return Kind.PILOTIS;
            if (s.contains("PASSAGE") || s.contains("CORRIDOR")) return Kind.PASSAGE;
            if (s.contains("DOUBLE") || s.contains("VOID_HEIGHT")) return Kind.DOUBLE_HEIGHT;
            return Kind.GENERIC_PROTECTED_VOID;
        }
    }

    /**
     * Strict policy parse — unknown tokens stay PROTECT; never upgrade via substring CLEAR.
     * @deprecated Prefer {@link #parsePolicyStrict(String)} which throws on illegal tokens when required.
     */
    @Deprecated
    public static Policy parsePolicy(String raw) {
        return parsePolicyStrict(raw);
    }

    /** Strict enum only; blank → PROTECT; illegal → PROTECT (never substring CLEAR upgrade). */
    public static Policy parsePolicyStrict(String raw) {
        if (raw == null || raw.isBlank()) return Policy.PROTECT;
        String s = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return Policy.valueOf(s);
        } catch (IllegalArgumentException ex) {
            return Policy.PROTECT;
        }
    }

    public static SemanticRole parseSemanticRole(String raw) {
        if (raw == null || raw.isBlank()) return SemanticRole.GENERIC;
        String s = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return SemanticRole.valueOf(s);
        } catch (IllegalArgumentException ex) {
            if (s.contains("FLOOR") || s.contains("SLAB")) return SemanticRole.FLOOR;
            if (s.contains("WALL") || s.contains("SHELL") || s.equals("MASS_MAIN")
                    || s.equals("MASS_SECONDARY") || s.equals("TOWER")) {
                // Component types map to GENERIC wall-like fill — not an allow-list role.
                return SemanticRole.WALL;
            }
            if (s.contains("COLUMN") || s.contains("PILLAR")) return SemanticRole.COLUMN;
            if (s.contains("RAIL")) return SemanticRole.RAILING;
            if (s.contains("STAIR")) return SemanticRole.STAIR;
            if (s.contains("FOUND") || s.contains("PILOT")) return SemanticRole.FOUNDATION;
            if (s.contains("LANDSCAPE") || s.contains("PATH")) return SemanticRole.LANDSCAPE;
            if (s.contains("COURTYARD")) return SemanticRole.COURTYARD_FLOOR;
            return SemanticRole.GENERIC;
        }
    }

    public static WriteOp parseWriteOp(String action) {
        if (action == null) return WriteOp.PLACE;
        String a = action.trim().toUpperCase(Locale.ROOT);
        if (a.contains("REMOVE") || a.equals("CLEAR")) return WriteOp.REMOVE;
        if (a.contains("CARVE")) return WriteOp.CARVE;
        if (a.contains("OMIT")) return WriteOp.OMIT;
        return WriteOp.PLACE;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static Set<String> stringSet(Object raw) {
        Set<String> out = new LinkedHashSet<>();
        if (!(raw instanceof java.util.Collection<?> col)) return out;
        for (Object o : col) {
            if (o != null) {
                String s = String.valueOf(o).trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    private static Set<String> unionStrings(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.addAll(b);
        return out;
    }

    public static boolean sameSpace(Space a, Space b) {
        return Objects.equals(a, b);
    }
}
