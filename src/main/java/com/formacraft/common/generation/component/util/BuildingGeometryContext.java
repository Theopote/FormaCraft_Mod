package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Vec3i;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compile-scoped cache of {@link ResolvedBuildingGeometry} keyed by mass {@code component_id}.
 * Populated only inside a scope; closing restores the enclosing cache or releases thread state.
 * <p>
 * Phase 02.3.5 Final Closeout: CSG failure must never fall back to footprint extrusion
 * (DESIGN_OVERRIDE). Footprint domain is allowed only when {@code !needsCsg}.
 */
public final class BuildingGeometryContext {
    private BuildingGeometryContext() {}

    /**
     * Spatial domain resolution outcome — fail-closed for CSG.
     */
    public enum DomainStatus {
        /** Non-empty authoritative domain. */
        VALID_DOMAIN,
        /** Legal empty CSG — do not materialize solid. */
        VALID_EMPTY,
        /** Unsupported geometry capability — capability_gap. */
        UNSUPPORTED,
        /** Invalid input / budget — error, no downgrade. */
        INVALID,
        /** Not resolved (plate skip / resolve failure before domain). */
        NONE
    }

    /**
     * @param domain post-boolean occupancy when resolved; null when NONE/UNSUPPORTED/INVALID
     *               (or VALID_EMPTY with empty domain). BuildingVolume AABB is coarse only.
     */
    public record Entry(
            ResolvedBuildingGeometry geometry,
            Vec3i originMinCorner,
            MassBooleanComposition.CsgResult domain,
            DomainStatus status,
            String errorCode
    ) {
        public Entry {
            status = status == null ? DomainStatus.NONE : status;
            errorCode = errorCode == null ? "" : errorCode;
        }

        /** Compat: non-CSG entry with unknown status → VALID_DOMAIN if domain present. */
        public Entry(ResolvedBuildingGeometry geometry, Vec3i originMinCorner) {
            this(geometry, originMinCorner, null, DomainStatus.NONE, "");
        }

        public Entry(
                ResolvedBuildingGeometry geometry,
                Vec3i originMinCorner,
                MassBooleanComposition.CsgResult domain
        ) {
            this(geometry, originMinCorner, domain,
                    domain == null ? DomainStatus.NONE
                            : (domain.isEmpty() ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN),
                    "");
        }

        public boolean hasUsableDomain() {
            return status == DomainStatus.VALID_DOMAIN || status == DomainStatus.VALID_EMPTY;
        }

        public boolean isFailedCsg() {
            return status == DomainStatus.UNSUPPORTED || status == DomainStatus.INVALID;
        }
    }

    private static final ThreadLocal<Map<String, Entry>> CACHE = new ThreadLocal<>();
    private static final ThreadLocal<Stats> STATS = new ThreadLocal<>();

    /** Compile-scoped counters for Task B evidence. */
    public static final class Stats {
        public final AtomicInteger domainResolves = new AtomicInteger();
        public final AtomicInteger csgComposes = new AtomicInteger();
        public final AtomicLong elapsedNanos = new AtomicLong();

        public void reset() {
            domainResolves.set(0);
            csgComposes.set(0);
            elapsedNanos.set(0);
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

    /** Install an isolated cache and restore the enclosing compilation on close. */
    public static Scope open() {
        var scope = new Scope(CACHE.get(), STATS.get());
        CACHE.set(new HashMap<>());
        STATS.set(new Stats());
        return scope;
    }

    public static final class Scope implements AutoCloseable {
        private final Map<String, Entry> previous;
        private final Stats previousStats;
        private boolean closed;

        private Scope(Map<String, Entry> previous, Stats previousStats) {
            this.previous = previous;
            this.previousStats = previousStats;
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

    public static void put(String componentId, ResolvedBuildingGeometry geometry, Vec3i originMinCorner) {
        put(componentId, geometry, originMinCorner, null, DomainStatus.NONE, "");
    }

    public static void put(
            String componentId,
            ResolvedBuildingGeometry geometry,
            Vec3i originMinCorner,
            MassBooleanComposition.CsgResult domain
    ) {
        DomainStatus status = domain == null ? DomainStatus.NONE
                : (domain.isEmpty() ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN);
        put(componentId, geometry, originMinCorner, domain, status, "");
    }

    public static void put(
            String componentId,
            ResolvedBuildingGeometry geometry,
            Vec3i originMinCorner,
            MassBooleanComposition.CsgResult domain,
            DomainStatus status,
            String errorCode
    ) {
        if (componentId == null || componentId.isBlank() || geometry == null || originMinCorner == null) {
            return;
        }
        var cache = CACHE.get();
        if (cache != null) {
            cache.put(componentId, new Entry(geometry, originMinCorner, domain, status, errorCode));
        }
    }

    public static void putMass(Component mass) {
        if (!isActive() || mass == null || mass.params() == null) {
            return;
        }
        Object id = mass.params().get("component_id");
        if (id == null) {
            return;
        }
        String componentId = String.valueOf(id).trim();
        if (componentId.isEmpty()) {
            return;
        }
        if ("plate".equalsIgnoreCase(String.valueOf(mass.params().get("extrude_mode")))) {
            return;
        }
        long t0 = System.nanoTime();
        stats().domainResolves.incrementAndGet();
        ResolvedBuildingGeometry geom;
        try {
            geom = ResolvedBuildingGeometry.resolve(mass);
        } catch (IllegalArgumentException ignored) {
            // Emit owns capability_gap for unsupported footprint/plan.
            return;
        }
        if (geom == null) {
            return;
        }
        Vec3i origin = ComponentFootprintUtil.resolveMinCornerOrigin(mass);
        MassBooleanComposition.CsgResult domain = null;
        DomainStatus status = DomainStatus.NONE;
        String error = "";

        boolean requiresCsg = false;
        try {
            requiresCsg = MassBooleanComposition.needsCsg(mass);
        } catch (IllegalArgumentException ex) {
            // Illegal op detected during needsCsg probe — fail-closed, no footprint stand-in.
            error = ex.getMessage() == null ? "E_MASS_CSG_OP_UNSUPPORTED" : ex.getMessage();
            status = DomainStatus.UNSUPPORTED;
            put(componentId, geom, origin, null, status, error);
            stats().elapsedNanos.addAndGet(System.nanoTime() - t0);
            return;
        }
        if (requiresCsg) {
            try {
                stats().csgComposes.incrementAndGet();
                domain = MassBooleanComposition.composeFromComponent(mass);
                status = domain == null || domain.isEmpty()
                        ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN;
            } catch (IllegalArgumentException ex) {
                // Fail-closed: NEVER footprint-fallback for required CSG (P0-01).
                error = ex.getMessage() == null ? "E_MASS_CSG_INVALID" : ex.getMessage();
                status = error.contains("UNSUPPORTED") ? DomainStatus.UNSUPPORTED : DomainStatus.INVALID;
                domain = null;
            }
        } else {
            // Non-CSG only: stepped ResolvedMassPart union, else footprint extrude.
            try {
                var parts = ResolvedMassPart.resolve(mass);
                var solid = ResolvedMassPart.solidParts(parts);
                if (solid.size() >= 1 && parts.size() >= 2) {
                    stats().csgComposes.incrementAndGet();
                    domain = MassBooleanComposition.compose(
                            MassBooleanComposition.partsFromResolved(solid), componentId);
                    status = domain == null || domain.isEmpty()
                            ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN;
                } else if (geom.footprint() != null && mass.dimensions() != null) {
                    domain = MassBooleanComposition.domainFromFootprint(
                            geom.footprint(), Math.max(1, mass.dimensions().height()), componentId);
                    status = domain == null || domain.isEmpty()
                            ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN;
                }
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage() == null ? "E_FOOTPRINT_INVALID" : ex.getMessage();
                status = error.contains("UNSUPPORTED") ? DomainStatus.UNSUPPORTED : DomainStatus.INVALID;
                domain = null;
            }
        }
        stats().elapsedNanos.addAndGet(System.nanoTime() - t0);
        put(componentId, geom, origin, domain, status, error);
    }

    public static Entry get(String componentId) {
        if (componentId == null || componentId.isBlank()) {
            return null;
        }
        var cache = CACHE.get();
        return cache == null ? null : cache.get(componentId.trim());
    }

    /** Return cached geometry for this mass id, or resolve+cache when compile context is active. */
    public static Entry getOrResolve(Component mass) {
        if (mass == null) {
            return null;
        }
        String id = mass.params() == null || mass.params().get("component_id") == null
                ? null
                : String.valueOf(mass.params().get("component_id")).trim();
        Entry existing = get(id);
        if (existing != null) {
            return existing;
        }
        if (!isActive() || id == null || id.isEmpty()) {
            // Outside compile scope: resolve without caching footprint-as-CSG fallback.
            ResolvedBuildingGeometry geom;
            try {
                geom = ResolvedBuildingGeometry.resolve(mass);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
            if (geom == null || mass.relativePosition() == null) {
                return null;
            }
            MassBooleanComposition.CsgResult domain = null;
            DomainStatus status = DomainStatus.NONE;
            String error = "";
            try {
                if (MassBooleanComposition.needsCsg(mass)) {
                    try {
                        domain = MassBooleanComposition.composeFromComponent(mass);
                        status = domain == null || domain.isEmpty()
                                ? DomainStatus.VALID_EMPTY : DomainStatus.VALID_DOMAIN;
                    } catch (IllegalArgumentException ex) {
                        error = ex.getMessage() == null ? "E_MASS_CSG_INVALID" : ex.getMessage();
                        status = error.contains("UNSUPPORTED")
                                ? DomainStatus.UNSUPPORTED : DomainStatus.INVALID;
                    }
                }
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage() == null ? "E_MASS_CSG_OP_UNSUPPORTED" : ex.getMessage();
                status = DomainStatus.UNSUPPORTED;
            }
            return new Entry(geom, ComponentFootprintUtil.resolveMinCornerOrigin(mass),
                    domain, status, error);
        }
        putMass(mass);
        return get(id);
    }

    /**
     * Resolve CSG domain once: prefer compile cache, else compose.
     *
     * @throws IllegalArgumentException when CSG was required and failed (no footprint stand-in)
     */
    public static MassBooleanComposition.CsgResult domainOrCompose(Component mass) {
        if (mass == null) {
            throw new IllegalArgumentException("E_MASS_CSG_EMPTY: no mass");
        }
        Entry entry = getOrResolve(mass);
        if (entry != null) {
            if (entry.isFailedCsg()) {
                throw new IllegalArgumentException(
                        entry.errorCode().isEmpty() ? "E_MASS_CSG_INVALID" : entry.errorCode());
            }
            if (entry.hasUsableDomain() && entry.domain() != null) {
                return entry.domain();
            }
        }
        if (MassBooleanComposition.needsCsg(mass)) {
            stats().csgComposes.incrementAndGet();
            return MassBooleanComposition.composeFromComponent(mass);
        }
        // Non-CSG path only.
        int h = mass.dimensions() == null ? 1 : Math.max(1, mass.dimensions().height());
        int w = mass.dimensions() == null ? 0 : Math.max(1, mass.dimensions().width());
        int d = mass.dimensions() == null ? 0 : Math.max(1, mass.dimensions().depth());
        if (w <= 0 || d <= 0) {
            throw new IllegalArgumentException("E_MASS_CSG_EMPTY: no footprint dimensions");
        }
        ResolvedFootprint fp = ResolvedFootprint.resolve(mass, w, d);
        String id = mass.params() == null || mass.params().get("component_id") == null
                ? "" : String.valueOf(mass.params().get("component_id"));
        return MassBooleanComposition.domainFromFootprint(fp, h, id);
    }
}
