package com.formacraft.common.generation.component.util;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RoofJoinSamplingTest {
    private static RoofSurfaceQuery.Surface surface(String id, Map<Long,Integer> heights) {
        var keys = heights.keySet();
        var xs = keys.stream().mapToInt(MassBooleanComposition::unpackX).summaryStatistics();
        var zs = keys.stream().mapToInt(MassBooleanComposition::unpackZ).summaryStatistics();
        return new RoofSurfaceQuery.Surface(id, "host", "region", keys, keys, Set.of(), heights,
                Map.of(), 0, true, 1, 8, xs.getMin(), xs.getMax(), zs.getMin(), zs.getMax(), true);
    }

    @Test void crossingUsesCellCentersAlongBothAxesAndUnderReflection() {
        for (int start : List.of(-39,-1,0,23)) {
            for (boolean alongX : List.of(true,false)) {
                for (boolean mirrored : List.of(false,true)) {
                    int x = alongX ? start : -5, z = alongX ? 7 : start;
                    long left = MassBooleanComposition.pack2(x,z);
                    long right = MassBooleanComposition.pack2(x + (alongX ? 1 : 0), z + (alongX ? 0 : 1));
                    long first = mirrored ? right : left, second = mirrored ? left : right;
                    var a = surface("a", Map.of(first,14,second,10));
                    var b = surface("b", Map.of(first,8,second,12));
                    var evidence = RoofSurfaceIntersection.analyze(a,b,Set.of(first,second));
                    assertEquals(1,evidence.crossingEdges().size());
                    var curves = RoofIntersectionCurves.fromEvidence(a,b,evidence);
                    var p = curves.segments().getFirst().points().getFirst();
                    double t = mirrored ? 0.25 : 0.75;
                    assertEquals(x + 0.5 + (alongX ? t : 0), p.x(), 1e-9);
                    assertEquals(z + 0.5 + (alongX ? 0 : t), p.z(), 1e-9);
                    assertEquals(11.0, p.y(), 1e-9);
                    var patches = RoofCompositionVoxels.voxelizeCurves(curves,a,b,"minecraft:stone");
                    assertEquals(1,patches.size());
                    assertEquals(MassBooleanComposition.unpackX(second),patches.getFirst().dx());
                    assertEquals(MassBooleanComposition.unpackZ(second),patches.getFirst().dz());
                    assertEquals(12,patches.getFirst().dy());
                }
            }
        }
    }

    @Test void validBoundaryCellsDoNotProbeUnrepresentableNeighbors() {
        for (int edge : List.of(-(1 << 20), (1 << 20) - 1)) {
            long p = MassBooleanComposition.pack2(edge,edge);
            long q = MassBooleanComposition.pack2(edge,edge - Integer.signum(edge));
            var a = surface("a",Map.of(p,8,q,10));
            var b = surface("b",Map.of(p,8,q,6));
            assertDoesNotThrow(() -> RoofSurfaceIntersection.classifyAtProbe(a,b,p,q));
            assertEquals(Set.of(p,q), Set.copyOf(RoofIntersectionCurves.orderByAdjacency(Set.of(p,q))));
        }
    }

    @Test void eaveAtMaximumPackedCoordinateStillHasAHeight() {
        int max = (1 << 20) - 1;
        var roof = surface("edge",Map.of(MassBooleanComposition.pack2(max, -7), 19));
        assertEquals(19,RoofHighLowRelation.actualEaveHeight(roof));
    }

    @Test void separatedIslandsCannotCreateAPhantomTouch() {
        long p = MassBooleanComposition.pack2(-9, 5);
        long q = MassBooleanComposition.pack2(1, 5);
        var a = surface("a",Map.of(p, 18, q, 10));
        var b = surface("b",Map.of(p, 10, q, 18));
        var ev = RoofSurfaceIntersection.analyze(a,b,Set.of(p,q));
        assertEquals(RoofSurfaceIntersection.Kind.VERTICAL_SEPARATION,ev.kind());
        assertTrue(ev.segments().isEmpty());
        var relation = RoofSpatialRelation.classify(a,b);
        assertEquals(RoofSpatialRelation.Vertical.VERTICAL_SEPARATION, relation.vertical());
        assertTrue(relation.junctionCandidates().isEmpty());
        assertTrue(RoofIntersectionCurves.fromEvidence(a,b,ev).isEmpty());
    }

    private static RoofSurfaceQuery.Surface sparse(String name, Set<Integer> ys) {
        long p = MassBooleanComposition.pack2(0,0);
        var keys = Set.of(p);
        return new RoofSurfaceQuery.Surface(name,"h","r",keys,keys,keys,Set.of(),
                Map.of(p,Collections.max(ys)),Map.of(p,Collections.min(ys)),Map.of(p,ys),
                0,true,1,8,0,0,0,0,true);
    }

    @Test void sparseRoofTouchUsesActualBlocksAndIntersectionTakesPriority() {
        long p = MassBooleanComposition.pack2(0,0);
        var outer = sparse("a", Set.of(2, 10));
        var near = sparse("b", Set.of(3, 6));
        var far = sparse("c", Set.of(4, 7));
        var shared = sparse("d", Set.of(3, 10));
        for (boolean swap : List.of(true,false)) {
            var ev = RoofSurfaceIntersection.analyze(swap ? outer : near, swap ? near : outer, Set.of(p));
            assertEquals(Set.of(p),ev.discreteTouchCells());
            assertEquals(RoofSurfaceIntersection.Kind.SURFACE_TOUCH,ev.kind());
        }
        assertEquals(RoofSurfaceIntersection.Kind.VERTICAL_SEPARATION,
                RoofSurfaceIntersection.analyze(outer,far,Set.of(p)).kind());
        var hit = RoofSurfaceIntersection.analyze(outer,shared,Set.of(p));
        assertEquals(Set.of(p),hit.discreteIntersectCells());
        assertTrue(hit.discreteTouchCells().isEmpty());
    }

    @Test void isolatedIntersectionsKeepIndependentSegments() {
        var a = new LinkedHashMap<Long,Integer>();
        var b = new LinkedHashMap<Long,Integer>();
        Set<Long> expected = new HashSet<>();
        for (int i = -64; i < 64; i++) {
            long start = MassBooleanComposition.pack2(i * 4, -5);
            long end = MassBooleanComposition.pack2(i * 4 + 1, -5);
            a.put(start,14);
            a.put(end,10);
            b.put(start,8);
            b.put(end,12);
            expected.add(end);
        }
        var first = surface("one",a);
        var second = surface("two",b);
        var ev = RoofSurfaceIntersection.analyze(first, second, a.keySet());
        var curves = RoofIntersectionCurves.fromEvidence(first, second, ev);
        assertEquals(128, curves.segments().size());
        assertTrue(curves.segments().stream().allMatch(seg -> seg.points().size() == 1));
        var patches = RoofCompositionVoxels.voxelizeCurves(curves,first,second,"minecraft:stone");
        assertEquals(expected.size(),patches.size());
        for (var patch : patches) assertTrue(expected.remove(MassBooleanComposition.pack2(patch.dx(),patch.dz())));
        assertTrue(expected.isEmpty());
    }

    @Test void branchedSeamsPreserveAllRealCellsInEitherInputOrder() {
        for (int arms : List.of(2,3,4)) {
            var cells = new LinkedHashSet<Long>();
            cells.add(MassBooleanComposition.pack2(0,0));
            int[][] dirs = {{1,0},{0,1},{-1,0},{0,-1}};
            for (int i=0; i<arms; i++) {
                for (int r=1; r<=4; r++) {
                    cells.add(MassBooleanComposition.pack2(r*dirs[i][0],r*dirs[i][1]));
                }
            }
            var forward = RoofIntersectionCurves.orderByAdjacency(cells);
            assertEquals(cells.size(), forward.size());
            assertEquals(cells,Set.copyOf(forward));
            assertEquals(forward,RoofIntersectionCurves.orderByAdjacency(cells.reversed()));
        }
    }
}
