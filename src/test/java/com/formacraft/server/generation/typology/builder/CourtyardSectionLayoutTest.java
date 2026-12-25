package com.formacraft.server.generation.typology.builder;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardSectionLayoutTest {
    @Test void galleryUsesSharedGateInsteadOfProvisionalRoom() {
        for (var facing:new Direction[]{Direction.SOUTH,Direction.EAST,Direction.NORTH,Direction.WEST}) {
            boolean alongX=facing.getAxis()==Direction.Axis.X;
            boolean incoming=facing==Direction.SOUTH || facing==Direction.EAST;
            int w=alongX?32:33, d=alongX?33:32;
            assertThrows(IllegalArgumentException.class,()->
                    CourtyardCompoundBuilder.resolveLayout(w,d,facing,3,1,3));
            var gate=new CourtyardCompoundBuilder.Part("gate_house",
                    alongX?new BlockPos(13,0,-4):new BlockPos(-4,0,13),alongX?7:9,alongX?9:7);
            var section=CourtyardCompoundBuilder.resolveSectionLayout(w,d,facing,3,1,3,
                    incoming?gate:null,incoming?null:15);
            assertEquals(100,section.scalePercent());
            var part=section.parts().get(incoming?3:0);
            assertEquals("gate_house",part.role());
            assertEquals(incoming?13:12,alongX?part.minX():part.minZ());
            assertDoesNotThrow(()->ChineseCourtyardGalleryGenerator.resolve(section.parts(),1,3));
        }
    }
}
