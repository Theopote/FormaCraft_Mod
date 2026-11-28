package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 02.3.5 Task H — roof readiness contract over existing APIs (no roof algorithms).
 */
class RoofReadiness0235Test {

    @Test
    void perMassTopFootprintNotGlobalAabb() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "roof_host");
        params.put("anchor_mode", "min_corner");
        params.put("hollow", true);
        params.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 12, "depth", 12, "height", 4)),
                Map.of("operation", "add", "offset", Map.of("x", 2, "y", 4, "z", 2),
                        "dimensions", Map.of("width", 8, "depth", 8, "height", 4))
        ));
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(12, 12, 8), List.of(), params);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var entry = BuildingGeometryContext.get("roof_host");
            assertNotNull(entry);
            assertTrue(entry.hasUsableDomain());
            MassBooleanComposition.CsgResult domain = entry.domain();
            assertNotNull(domain);
            Set<Long> top = domain.footprintAt(domain.bounds().maxY() - 1);
            Set<Long> base = domain.footprintAt(0);
            assertFalse(top.isEmpty());
            assertFalse(base.isEmpty());
            assertTrue(base.size() > top.size(), "stepped top smaller than base — not global AABB");
            // Terrace band at y=3 (top of lower tier) vs true roof plate at y=7
            Set<Long> terrace = domain.footprintAt(3);
            assertFalse(terrace.isEmpty());
            assertNotEquals(terrace.size(), top.size());
            assertEquals(BuildingGeometryContext.DomainStatus.VALID_DOMAIN, entry.status());
            // Host lookup by component_id — roof systems attach to this entry, not a global AABB.
            assertSame(entry, BuildingGeometryContext.get("roof_host"));
        }
    }

    @Test
    void protectedTopOpeningsFromSnapshot() {
        try (var scope = ProtectedVoidIndex.open()) {
            long key = MassBooleanComposition.pack3(5, 7, 5);
            ProtectedVoidIndex.put(new ProtectedVoidIndex.Space(
                    "skylight", "host", ProtectedVoidIndex.Kind.ATRIUM,
                    ProtectedVoidIndex.Policy.PROTECT, Set.of(key),
                    Set.of(), Set.of(), "roof_opening"));
            var snap = ProtectedVoidIndex.snapshot();
            assertTrue(snap.isProtected(5, 7, 5));
            assertTrue(snap.deniesWriter(key, "roof", "host",
                    ProtectedVoidIndex.SemanticRole.GENERIC, ProtectedVoidIndex.WriteOp.PLACE));
            // Reverse index exposes covering spaces for roof void consumers.
            assertTrue(snap.cellToSpaceIds().get(key).contains("skylight"));
        }
    }

    @Test
    void failClosedCsgDoesNotInventFootprintDomain() {
        Map<String, Object> params = new HashMap<>();
        params.put("component_id", "bad_csg");
        params.put("anchor_mode", "min_corner");
        // ≥2 explicit UNION parts → needsCsg; non-box shape must fail closed (no footprint stand-in).
        params.put("masses", List.of(
                Map.of("operation", "add", "offset", Map.of("x", 0, "y", 0, "z", 0),
                        "dimensions", Map.of("width", 6, "depth", 6, "height", 4),
                        "shape", "sphere"),
                Map.of("operation", "add", "offset", Map.of("x", 1, "y", 0, "z", 1),
                        "dimensions", Map.of("width", 4, "depth", 4, "height", 3),
                        "shape", "sphere")
        ));
        Component mass = new Component("MASS_MAIN", "main", new Vec3i(0, 0, 0),
                new Dimensions(6, 6, 4), List.of(), params);
        try (var scope = BuildingGeometryContext.open()) {
            BuildingGeometryContext.putMass(mass);
            var entry = BuildingGeometryContext.get("bad_csg");
            assertNotNull(entry);
            assertTrue(entry.isFailedCsg(),
                    () -> "expected fail-closed CSG, got " + entry.status() + " err=" + entry.errorCode());
            assertNull(entry.domain(), "failed CSG must not publish a footprint-disguised domain");
        }
    }
}
