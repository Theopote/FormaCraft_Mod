package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CompositeRoofBindingTest {
    private static long xz(int x, int z) { return MassBooleanComposition.pack2(x, z); }

    @Test
    void fiveCellWingReachesAuthoredRiseAndIsSymmetric() {
        var spec = new CourtyardRectangularRoofGeometry.Spec(16, 16, 5, 5, 10, 10, 2);
        int[] actual = new int[5];
        for (int x = 0; x < 5; x++) {
            int cap = CourtyardRectangularRoofGeometry.localRunCap(spec, x, 7);
            assertEquals(2, cap);
            actual[x] = (int) Math.round(3.0 * CourtyardRectangularRoofGeometry.annularRun(spec, x, 7) / cap);
        }
        assertArrayEquals(new int[]{0, 2, 3, 2, 0}, actual);
        assertEquals(CourtyardRectangularRoofGeometry.SurfaceRole.RIDGE,
                CourtyardRectangularRoofGeometry.surfaceRole(spec, 2, 7, (x, z) ->
                        (x >= 0 && x < 5) ? actual[x] : 0));
    }

    @Test
    void hostLocalOmitIgnoresForeignCachedBandsAndTranslatesExplicitBelt() {
        for (Vec3i origin : List.of(new Vec3i(30, 9, 40), new Vec3i(-30, -7, -40))) {
            CourtyardRoofAudit.clear();
            var ring = new LinkedHashSet<Long>();
            var holes = new LinkedHashSet<Long>();
            for (int x = 0; x < 12; x++) for (int z = 0; z < 12; z++) {
                (x >= 3 && x <= 8 && z >= 3 && z <= 8 ? holes : ring).add(xz(x, z));
            }
            long belt = xz(3, 5);
            var region = new RoofExposedSurface.Region("host", 4, ring, Set.of(), holes,
                    RoofExposedSurface.DesignUse.UNASSIGNED, Set.of(), "bound");
            // Poison the audit with plan-space cells and an unrelated elevation.
            var report = new CourtyardEaveCapability.Report(List.of(), Set.of(),
                    Set.of(belt), Set.of(xz(35, 46)), Set.of(belt), false, "foreign band");
            CourtyardRoofAudit.putCache("host", new CourtyardRoofAudit.CachedHost(null, null, report));
            try (var scope = ProtectedVoidIndex.open()) {
                ProtectedVoidIndex.put(new ProtectedVoidIndex.Space("explicit", "host",
                        ProtectedVoidIndex.Kind.COURTYARD, ProtectedVoidIndex.Policy.PROTECT,
                        Set.of(MassBooleanComposition.pack3(origin.x()+3, origin.y()+4, origin.z()+5)),
                        Set.of(), Set.of(), "", "OPEN_TO_SKY"));
                var omit = RoofHostBinding.omitRoofCells(null, region,
                        ProtectedVoidIndex.snapshot(), origin, null);
                assertTrue(omit.contains(belt), "explicit OPEN must beat allowed belt");
                assertEquals(Set.of(belt), omit, "without a host domain, only explicit protection is authoritative");
                assertFalse(omit.contains(xz(35, 46)), "plan-space cache must not leak");
                assertFalse(omit.contains(xz(4, 3)), "unclaimed geometric rim stays available");
            }
        }
        CourtyardRoofAudit.clear();
    }

    private static CourtyardRoofDomain.CoverBand band(String id, int y, long cover, long sky) {
        return new CourtyardRoofDomain.CoverBand(y, Set.of(cover), Set.of(), 1, id,
                Set.of(sky), Set.of(), Set.of(sky), Set.of(), Set.of());
    }

    @Test
    void regionAndElevationMustAgreeWithoutLastBandOrGlobalSkyFallback() {
        long cell = xz(5, 6);
        var a = band("a", 4, xz(0, 0), cell);
        var b = band("b", 4, xz(20, 0), xz(21, 0));
        var high = band("high", 40, cell, xz(6, 6));
        var domain = new CourtyardRoofDomain.Analysis("host", CourtyardRoofDomain.Completeness.COMPLETE,
                Set.of(), Set.of(), List.of(), List.of(a, b, high), Set.of(), Set.of(), Set.of(), "test");
        assertSame(a, CourtyardEaveEmit.matchBand(domain, "a", 4, 7, cell));
        assertNull(CourtyardEaveEmit.matchBand(domain, "missing", 4, 7, cell));
        assertNull(CourtyardEaveEmit.matchBand(domain, "a", 40, 40, cell));
        assertSame(a, CourtyardEaveEmit.matchBand(domain, "", 4, 7, cell));
        assertNull(CourtyardEaveEmit.matchBand(domain, "", Integer.MIN_VALUE, 100, cell));
        var patch = new BlockPatch(BlockPatch.PLACE, 5, 7, 6, "minecraft:stone");
        assertTrue(CourtyardEaveEmit.constrainExistingRoof(List.of(patch), null, domain, "a", 4).isEmpty());
        assertEquals(List.of(patch), CourtyardEaveEmit.constrainExistingRoof(
                List.of(patch), null, domain, "missing", 4));
    }
}
