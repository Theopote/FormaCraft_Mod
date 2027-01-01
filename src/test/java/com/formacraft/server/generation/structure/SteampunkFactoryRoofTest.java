package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.BuildingSpec;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PaneBlock;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SteampunkFactoryRoofTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    @Test void roofClosesEveryBayAndSupportsChimneys() {
        var origin = new BlockPos(-23,64,11);
        for (var front : Direction.Type.HORIZONTAL) for (int depth : new int[]{15,17,18,31})
                for (int rise : new int[]{3,5,9}) for (boolean truss : new boolean[]{false,true}) {
            var spec = new BuildingSpec();
            spec.setExtra(Map.of("layout",Map.of("entranceFacing",front.name()),"width",13,
                    "depth",depth,"roofHeight",rise,"chimneyCount",7,"truss",truss));
            var grid = new HashMap<BlockPos,BlockState>();
            var right = front.rotateYCounterclockwise();
            for (var cell : new SteampunkFactoryGenerator().generate(spec,origin,null).getBlocks()) {
                var delta = cell.getPos().subtract(origin);
                grid.put(new BlockPos(delta.getX()*right.getOffsetX()+delta.getZ()*right.getOffsetZ(),delta.getY(),
                        delta.getX()*front.getOffsetX()+delta.getZ()*front.getOffsetZ()),cell.getTargetState());
            }
            int stacks = 0, peaks = 0;
            for (int z=0;z<depth;z++) {
                boolean glazed = false;
                boolean joined = z==0;
                for (int y=8;y<=8+rise;y++) {
                    var pos = new BlockPos(6,y,z);
                    if (grid.containsKey(pos) && grid.containsKey(pos.north())) joined = true;
                }
                assertTrue(joined,"disconnected roof rows at "+z);
                for (int x=0;x<13;x++) {
                    boolean covered = false;
                    for (int y=8;y<=8+rise+6;y++) {
                        var pos = new BlockPos(x,y,z);
                        var state = grid.get(pos);
                        if (state==null || state.isAir()) continue;
                        if (y<=8+rise) covered = true;
                        if (state.isOf(Blocks.CAMPFIRE)) {
                            stacks++;
                            boolean seated = false;
                            for (int h=y-1;h>=8;h--) {
                                var below = grid.get(new BlockPos(x,h,z));
                                assertNotNull(below,"floating stack "+pos);
                                assertFalse(below.isAir());
                                if (below.isOf(Blocks.POLISHED_DEEPSLATE)) {
                                    seated = true;
                                    break;
                                }
                            }
                            assertTrue(seated,"stack misses roof "+pos);
                        }
                        if (state.getBlock() instanceof PaneBlock) {
                            glazed = true;
                            assertEquals(right.getAxis()==Direction.Axis.X,state.get(Properties.EAST));
                            assertEquals(right.getAxis()==Direction.Axis.Z,state.get(Properties.NORTH));
                            assertFalse(grid.containsKey(pos.north()),"blocked clerestory "+pos);
                            assertNotNull(grid.get(pos.down()));
                            assertNotNull(grid.get(pos.up()));
                        }
                    }
                    assertTrue(covered,"roof gap at "+x+","+z);
                }
                if (glazed) peaks++;
            }
            assertEquals(7,stacks);
            assertTrue(peaks>=2);
        }
    }
}
