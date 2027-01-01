package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.BuildingSpec;
import net.minecraft.block.BlockState;


import net.minecraft.util.math.BlockPos;

import org.junit.jupiter.api.*;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class OfficeDistrictLayoutTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }
    private static final BlockPos START=new BlockPos(-22,63,37);

    private Map<BlockPos,BlockState> generate(int rows, int cols, boolean roads, boolean stepped, int spacing) {
        return generate(rows,cols,roads,stepped,spacing,"walk");
    }

    private Map<BlockPos,BlockState> generate(int rows, int cols, boolean roads, boolean stepped, int spacing, String space) {
        var spec = new BuildingSpec();
        spec.setExtra(Map.of("rows",rows,"cols",cols,"blockWidth",11,"blockDepth",9,"blockHeight",22,
                "spacing",spacing,"includeRoads",roads,"roadLamps",true,"publicSpace",space,"skyline",stepped ? "stepped" : "uniform"));
        var grid = new HashMap<BlockPos,BlockState>();
        new OfficeDistrictGenerator().generate(spec,START,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        return grid;
    }

    @Test void streetsStayOutsideBuildings() {
        for (int rows : new int[]{1,2,3}) for (int cols : new int[]{1,2,3}) {
            var streets = generate(rows,cols,true,false,8);
            var buildings = generate(rows,cols,false,false,20);
            assertFalse(buildings.isEmpty());
            buildings.forEach((pos,state) -> assertEquals(state,streets.get(pos),pos::toString));
            int x = -(cols-1)*10, z = -(rows-1)*10;
            for (int r=0;r<=rows;r++) for (int c=0;c<=cols;c++) {
                var crossing = START.add(x-10+c*20,0,z+r*20+(r==0 ? -9 : r==rows ? -11 : -10));
                assertTrue(streets.containsKey(crossing),crossing::toString);
                assertFalse(streets.get(crossing).isAir());
                for (int offset=-3; offset<=3; offset++) {
                    for (var lane : java.util.List.of(crossing.east(offset),crossing.south(offset))) {
                        var above = streets.get(lane.up());
                        assertTrue(above == null || above.isAir(),lane::toString);
                    }
                }
            }
        }
    }

    @Test void skylineStepsByCompleteFloors() {
        for (boolean stepped : new boolean[]{false,true}) {
            var grid = generate(3,3,false,stepped,20);
            for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
                int height = 22 - (stepped ? 4*(Math.abs(x)+Math.abs(z)) : 0);
                var roof = START.add(x*20,height+1,z*20);
                assertTrue(grid.containsKey(roof) && !grid.get(roof).isAir(),roof::toString);
                assertFalse(grid.containsKey(roof.up(2)),roof::toString);
            }
        }
    }

    @Test void districtEntrancesReachSidewalks() {
        for (String space : new String[]{"walk","plaza"}) for (int spacing : new int[]{20,25,34}) {
            var grid = generate(2,3,true,true,spacing,space);
            for (int r=0;r<2;r++) for (int c=-1;c<=1;c++) {
                int z = -(spacing/2)+r*spacing;
                var entry = START.add(c*spacing,0,z+4);
                assertTrue(grid.get(entry.up()).isOf(net.minecraft.block.Blocks.OAK_DOOR));
                int curb = r==0 ? spacing-spacing/2-6 : 3;
                for (int i=1;i<=curb;i++) for (int x=-1;x<=1;x++) {
                    var pos = entry.add(x,0,i);
                    assertTrue(grid.containsKey(pos) && !grid.get(pos).isAir(),pos::toString);
                    for (int dy=1;dy<=2;dy++) {
                        var above = grid.get(pos.up(dy));
                        assertTrue(above==null || above.isAir(),pos::toString);
                    }
                }
                if (r==0 && space.equals("plaza")) for (int x : new int[]{-4,4}) {
                    assertTrue(grid.get(entry.add(x,0,2)).isOf(net.minecraft.block.Blocks.MOSS_BLOCK));
                    assertTrue(grid.get(entry.add(x,1,2)).get(net.minecraft.state.property.Properties.PERSISTENT));
                }
            }
        }
    }

    @Test void entranceGradesHaveContinuousTreads() {
        for (int run=2;run<=16;run++) for (int delta=-run;delta<=run;delta++) {
            var path = OfficeDistrictGenerator.approachProfile(run,delta);
            if (Math.abs(delta)>run-2) {
                assertTrue(path.isEmpty());
                continue;
            }
            assertEquals(run-1,path.size());
            assertEquals(0,path.getFirst().offset());
            assertEquals(delta,path.getLast().offset());
            for (int i=1;i<path.size();i++) {
                var a=path.get(i-1);
                var b=path.get(i);
                int rise=b.offset()-a.offset();
                assertTrue(Math.abs(rise)<=1);
                if (rise==0) continue;
                var high=rise>0 ? b : a;
                assertEquals(rise>0 ? net.minecraft.util.math.Direction.SOUTH : net.minecraft.util.math.Direction.NORTH,
                        high.state().get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
            }
        }
    }

    @Test void clusterPathsReachCurbWithoutCrossingLots() {
        var lots = java.util.List.of(new DistrictPaths.Lot(-12,-5,7,9),
                new DistrictPaths.Lot(12,4,7,9), new DistrictPaths.Lot(1,-13,9,7),
                new DistrictPaths.Lot(-2,13,9,7), new DistrictPaths.Lot(1,0,7,7));
        for (boolean plaza : new boolean[]{true,false}) {
            var paths = new DistrictPaths(lots,START,-15,-16,15,16,plaza,3,(x,z)->START.getY());
            var doors = new java.util.ArrayList<BlockPos>();
            for (var lot : lots) {
                var side = paths.connect(lot,START.getY());
                assertNotNull(side);
                doors.add(START.add(lot.x(),0,lot.z()).offset(side,
                        (side.getAxis()==net.minecraft.util.math.Direction.Axis.X ? lot.width() : lot.depth())/2+1));
            }
            var grid = new HashMap<BlockPos,BlockState>();
            paths.changes().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            var queue = new java.util.ArrayDeque<BlockPos>();
            var paved = new java.util.HashSet<BlockPos>();
            for (var e : grid.entrySet()) {
                if (e.getValue().isAir()) continue;
                var pos = e.getKey();
                assertTrue(grid.get(pos.up()).isAir() && grid.get(pos.up(2)).isAir());
                int x = pos.getX()-START.getX(), z = pos.getZ()-START.getZ();
                for (var lot : lots)
                    assertTrue(Math.abs(x-lot.x())>lot.width()/2 || Math.abs(z-lot.z())>lot.depth()/2);
                if (Math.abs(x)==17 || Math.abs(z)==18) queue.add(pos);
                paved.add(pos);
            }
            assertTrue(paved.containsAll(doors));
            assertEquals(plaza ? 25 : 0,grid.values().stream()
                    .filter(v -> v.isOf(net.minecraft.block.Blocks.POLISHED_ANDESITE)).count());
            while (!queue.isEmpty()) {
                var pos = queue.remove();
                if (paved.remove(pos)) for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL)
                    queue.add(pos.offset(dir));
            }
            assertTrue(paved.isEmpty());
            assertEquals(lots.size(),paths.connected());
        }
    }

    @Test void clusterRejectsCliffsAndChoosesReachableSide() {
        var lot = new DistrictPaths.Lot(0,0,7,7);
        var paths = new DistrictPaths(java.util.List.of(lot),START,-3,-3,3,3,true,3,
                (x,z) -> START.getY() + (x>START.getX()+3 ? 0 : 6));
        assertEquals(net.minecraft.util.math.Direction.EAST,paths.connect(lot,START.getY()));
        var blocked = new DistrictPaths(java.util.List.of(lot),START,-3,-3,3,3,false,3,
                (x,z) -> START.getY()+4);
        assertNull(blocked.connect(lot,START.getY()));
        assertTrue(blocked.changes().isEmpty());
    }

    @Test void narrowSiteUsesActualWideRoadElevationAndOmitsPlaza() {
        var lot = new DistrictPaths.Lot(0,0,7,7);
        var paths = new DistrictPaths(java.util.List.of(lot),START,-3,-3,3,3,true,7,
                (x,z) -> START.getY() + (Math.max(Math.abs(x-START.getX()),Math.abs(z-START.getZ()))==10
                        && z!=START.getZ()-10 ? 5 : 0));
        assertEquals(net.minecraft.util.math.Direction.NORTH,paths.connect(lot,START.getY()));
        assertEquals(2,paths.changes().stream().filter(c -> !c.getTargetState().isAir()).count());
        assertTrue(paths.changes().stream().anyMatch(c -> c.getPos().equals(START.north(6).up(2))
                && c.getTargetState().isAir()));
    }

    @Test void courtyardFeaturesLeaveRoutesAndDoorsClear() {
        var lots = java.util.List.of(new DistrictPaths.Lot(-12,0,7,9),new DistrictPaths.Lot(12,0,7,9),
                new DistrictPaths.Lot(0,-12,9,7),new DistrictPaths.Lot(0,12,9,7));
        for (int ceiling : new int[]{0,2,6}) {
            var paths = new DistrictPaths(lots,START,-15,-15,15,15,true,3,(x,z)->START.getY());
            for (var lot : lots) assertNotNull(paths.connect(lot,START.getY()));
            var walk = java.util.Set.copyOf(paths.reserved());
            int before = paths.changes().size();
            paths.landscape(pos -> pos.getY() <= START.getY()+ceiling);
            var features = paths.changes().subList(before,paths.changes().size());
            var types = new java.util.HashSet<net.minecraft.block.Block>();
            for (var change : features) {
                var pos = change.getPos();
                assertTrue(pos.getY() <= START.getY()+ceiling);
                long key = ((long)pos.getX()<<32) ^ (pos.getZ()&0xffffffffL);
                assertFalse(walk.contains(key));
                assertTrue(paths.reserved().contains(key));
                int x=pos.getX()-START.getX(), z=pos.getZ()-START.getZ();
                for (var lot : lots)
                    assertTrue(Math.abs(x-lot.x())>lot.width()/2 || Math.abs(z-lot.z())>lot.depth()/2);
                types.add(change.getTargetState().getBlock());
            }
            if (ceiling==0) assertTrue(features.isEmpty());
            if (ceiling>=2) {
                assertTrue(types.contains(net.minecraft.block.Blocks.LANTERN));
                assertTrue(types.contains(net.minecraft.block.Blocks.SPRUCE_STAIRS));
                assertTrue(types.contains(net.minecraft.block.Blocks.ALLIUM));
            }
            assertEquals(ceiling>=5,types.contains(net.minecraft.block.Blocks.OAK_LOG));
            assertEquals(ceiling>=5,types.contains(net.minecraft.block.Blocks.AZALEA_LEAVES));
        }
    }

    @Test void gridLandscapeStaysAtTheEdgesOfWidePlazas() {
        for (String mode : new String[]{"walk","plaza"}) {
            var grid = generate(2,1,true,false,34,mode);
            var door = START.north(13);
            if (mode.equals("walk")) {
                assertFalse(grid.containsKey(door.add(-4,1,3)));
                assertFalse(grid.containsKey(door.add(4,1,3)));
                continue;
            }
            for (int x : new int[]{-4,4}) {
                assertTrue(grid.get(door.add(x,0,1)).isOf(net.minecraft.block.Blocks.SEA_LANTERN));
            }
            for (int i=3;i<=5;i++) {
                var seat = grid.get(door.add(-4,1,i));
                assertTrue(seat.isOf(net.minecraft.block.Blocks.SPRUCE_STAIRS));
                assertEquals(net.minecraft.util.math.Direction.WEST,
                        seat.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING));
                assertTrue(grid.get(door.add(4,1,i)).isOf(net.minecraft.block.Blocks.OXEYE_DAISY));
                assertTrue(grid.get(door.add(4,0,i)).isOf(net.minecraft.block.Blocks.MOSS_BLOCK));
                for (int x=-3;x<=3;x++) for (int y=1;y<=2;y++)
                    assertTrue(grid.get(door.add(x,y,i)).isAir());
            }
        }
    }
}
