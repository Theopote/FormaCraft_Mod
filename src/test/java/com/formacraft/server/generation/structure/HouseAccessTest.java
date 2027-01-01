package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.*;
import net.minecraft.block.*;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseAccessTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void residentialRoutes() {
        for (var front : Direction.Type.HORIZONTAL)
            for (var layout : new String[]{"none","front_back","left_right","ring_corridor"})
                for (int width : new int[]{6,8,11,19}) for (int height : new int[]{9,14})
                    check(front,layout,width,height,true);
    }

    @Test void furnishedRoutes() {
        for (var front : Direction.Type.HORIZONTAL)
            for (var layout : new String[]{"none","front_back","left_right","ring_corridor"})
                for (int width : new int[]{6,8,11,19}) for (int height : new int[]{9,14})
                    check(front,layout,width,height,true,true);
    }

    @Test void furnishedSingleStorey() {
        for (var front : Direction.Type.HORIZONTAL) {
            var spec = new BuildingSpec();
            spec.setFootprint(new Footprint(15,13));
            spec.setHeight(5);
            spec.setFloors(1);
            spec.setFeatures(new Features());
            spec.setExtra(Map.of("furnishing","mixed","layout",Map.of("entranceFacing",front.name(),
                    "plan","front_back")));
            var grid = new HashMap<BlockPos,BlockState>();
            var start = new BlockPos(-8,56,42);
            new HouseGenerator().generate(spec,start,null).getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
            assertEquals(2,grid.values().stream().filter(v -> v.isOf(Blocks.WHITE_BED)).count());
            for (var type : List.of(Blocks.FURNACE,Blocks.BARREL,Blocks.STRIPPED_OAK_WOOD,Blocks.SPRUCE_STAIRS)) {
                assertTrue(grid.values().stream().anyMatch(v -> v.isOf(type)),front+" "+type);
            }
            for (var e : grid.entrySet()) {
                var state = e.getValue();
                if (state.isOf(Blocks.FURNACE) || state.isOf(Blocks.BARREL)) {
                    var facing = state.isOf(Blocks.FURNACE) ? state.get(Properties.HORIZONTAL_FACING)
                            : state.get(Properties.FACING);
                    var access = e.getKey().offset(facing);
                    assertTrue(grid.get(access).isAir() && grid.get(access.up()).isAir());
                    assertFalse(grid.get(access.down()).isAir());
                }
            }
        }
    }

    @Test void stairOptOut() {
        check(Direction.NORTH,"left_right",11,12,false);
    }

    private void check(Direction front,String layout,int width,int height,boolean stairs) {
        check(front,layout,width,height,stairs,false);
    }

    private void check(Direction front,String layout,int width,int height,boolean stairs,boolean furnished) {
        int depth = width + 2;
        var spec = new BuildingSpec();
        spec.setFootprint(new Footprint(width,depth));
        spec.setHeight(height);
        spec.setFloors(3);
        var features = new Features();
        features.setHasStairs(stairs);
        spec.setFeatures(features);
        var options = new StyleOptions();
        options.setDoorStyle(width==6 ? "double" : width==11 ? "arched" : "single");
        spec.setStyleOptions(options);
        spec.setExtra(Map.of("furnishing",furnished ? "MIXED" : "NONE","anchorMode","corner","lighting",height==9 ? "door" : "perimeter",
                "lightingSpacing",2,"layout",Map.of("plan",layout,
                "courtyard",layout.equals("ring_corridor"),"entranceFacing",front.name())));
        var base = new BlockPos(-12,68,23);
        var grid = new HashMap<BlockPos,BlockState>();
        new HouseGenerator().generate(spec,base,null).getBlocks().forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        String context = front+" "+layout+" "+width+" "+height;
        var door = base.add(front==Direction.WEST ? 0 : front==Direction.EAST ? width-1 : width/2,0,
                front==Direction.NORTH ? 0 : front==Direction.SOUTH ? depth-1 : depth/2);
        assertFalse(grid.get(door).isAir(),context);
        assertEquals(DoubleBlockHalf.LOWER,grid.get(door.up()).get(Properties.DOUBLE_BLOCK_HALF),context);
        assertEquals(DoubleBlockHalf.UPPER,grid.get(door.up(2)).get(Properties.DOUBLE_BLOCK_HALF),context);
        for (var e : grid.entrySet()) if (e.getValue().isOf(Blocks.WALL_TORCH)) {
            var back = e.getKey().offset(e.getValue().get(Properties.HORIZONTAL_FACING).getOpposite());
            assertTrue(grid.get(back).isFullCube(net.minecraft.world.EmptyBlockView.INSTANCE,back),context);
        }
        var steps = new ArrayList<BlockPos>();
        for (int y=1;y<height;y++) for (int x=1;x<width-1;x++) for (int z=1;z<depth-1;z++) {
            var pos = base.add(x,y,z);
            if (grid.get(pos).isOf(Blocks.OAK_STAIRS)) steps.add(pos);
        }
        if (furnished && width>=11 && layout.equals("none")) {
            for (var block : List.of(Blocks.FURNACE,Blocks.BARREL,Blocks.SPRUCE_STAIRS,Blocks.STRIPPED_OAK_WOOD))
                assertTrue(grid.values().stream().anyMatch(v->v.isOf(block)),context+" "+block);
            assertEquals(4,grid.values().stream().filter(v->v.isOf(Blocks.WHITE_BED)).count(),context);
        }
        if (!furnished) assertFalse(grid.values().stream().anyMatch(v->v.isOf(Blocks.WHITE_BED)));
        for (var e : grid.entrySet()) if (e.getValue().isOf(Blocks.WHITE_BED)) {
            var bed = e.getValue();
            var facing = bed.get(Properties.HORIZONTAL_FACING);
            var part = bed.get(Properties.BED_PART);
            var mate = e.getKey().offset(part==net.minecraft.block.enums.BedPart.FOOT ? facing : facing.getOpposite());
            assertTrue(grid.get(mate).isOf(Blocks.WHITE_BED));
            assertNotEquals(part,grid.get(mate).get(Properties.BED_PART));
            assertEquals(facing,grid.get(mate).get(Properties.HORIZONTAL_FACING));
            assertTrue(e.getKey().getY()>base.getY()+1);
        }
        if (!stairs) { assertTrue(steps.isEmpty()); return; }
        int rise = steps.size()/2;
        assertTrue(rise>=3 && rise*2+2<height,context);
        for (var step : steps) {
            assertTrue(grid.get(step.up()).isAir(),context);
            assertTrue(grid.get(step.up(2)).isAir(),context);
        }
        for (int floor=0;floor<3;floor++) {
            var free = new HashSet<BlockPos>();
            for (int x=1;x<width-1;x++) for (int z=1;z<depth-1;z++) {
                var pos = base.add(x,floor*rise,z);
                if (!grid.get(pos).isAir() && grid.get(pos.up()).isAir() && grid.get(pos.up(2)).isAir())
                    free.add(pos);
            }
            var start = floor==0 ? door.offset(front.getOpposite()) : steps.get(floor*rise-1);
            assertTrue(free.contains(start),context+" "+start);
            if (floor<2) {
                var low = steps.get(floor*rise).down();
                assertTrue(Direction.Type.HORIZONTAL.stream().anyMatch(dir -> free.contains(low.offset(dir))),context);
            }
            var queue = new ArrayDeque<BlockPos>();
            queue.add(start);
            while (!queue.isEmpty()) {
                var pos = queue.remove();
                if (free.remove(pos)) for (var dir : Direction.Type.HORIZONTAL) queue.add(pos.offset(dir));
            }
            assertTrue(free.isEmpty(),() -> context+" "+free.stream().limit(3).toList());
        }
    }
}
