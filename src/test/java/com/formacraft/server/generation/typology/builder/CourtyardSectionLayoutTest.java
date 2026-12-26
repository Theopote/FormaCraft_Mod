package com.formacraft.server.generation.typology.builder;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourtyardSectionLayoutTest {
    @Test void compactMiddleCourtUsesBothRealGatesBeforeScaling() {
        for(var facing:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
            boolean x=facing.getAxis()==Direction.Axis.X;
            boolean positive=facing==Direction.SOUTH || facing==Direction.EAST;
            int incomingAxis=positive?12:-13;
            int rearAxis=positive?-12:11;
            var gate=new CourtyardCompoundBuilder.Part("gate_house",
                    x?new BlockPos(incomingAxis-3,0,-6):new BlockPos(-6,0,incomingAxis-3),x?7:13,x?13:7);
            var layout=CourtyardCompoundBuilder.resolveSectionLayout(x?24:48,x?48:24,facing,3,1,0,gate,rearAxis);
            assertEquals(100,layout.scalePercent());
            assertSame(gate,layout.parts().get(3));
            var rear=layout.parts().getFirst();
            assertEquals(rearAxis-3,x?rear.minX():rear.minZ());
            assertEquals(13,x?rear.depth():rear.width());
        }
    }

    @Test void sharedGateCannotOverlapWingEavesOrEscapeThroughSideWalls() {
        var wide=new CourtyardCompoundBuilder.Part("gate_house",new BlockPos(-16,0,9),32,7);
        assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.resolveSectionLayout(
                48,24,Direction.SOUTH,3,3,0,wide,-12));
        var outside=new CourtyardCompoundBuilder.Part("gate_house",new BlockPos(-23,0,17),46,7);
        assertThrows(IllegalArgumentException.class,()->CourtyardCompoundBuilder.resolveSectionLayout(
                48,40,Direction.SOUTH,3,1,0,outside,-20));
    }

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

    @Test void flushGablesKeepOnlyTheAuthoredPerimeter() {
        var flush=CourtyardCompoundBuilder.RoofMargin.of(2,true,false);
        var trimmed=CourtyardCompoundBuilder.RoofMargin.of(2,true,true);
        var projecting=CourtyardCompoundBuilder.RoofMargin.of(2,false,false);
        assertEquals(100,compactCourtScale(flush));
        assertEquals(60,compactCourtScale(trimmed));
        assertThrows(IllegalArgumentException.class,()->compactCourtScale(projecting));
    }

    private static int compactCourtScale(CourtyardCompoundBuilder.RoofMargin margin) {
        var margins=java.util.Map.of("main_hall",margin,"gate_house",margin,"left_wing",margin,"right_wing",margin);
        return CourtyardCompoundBuilder.resolveSectionLayout(35,32,Direction.NORTH,3,2,0,null,null,margins)
                .scalePercent();
    }

    @Test void galleryTracksEachFacingEaveAcrossSharedGate() {
        var margins=java.util.Map.of(
                "main_hall",new CourtyardCompoundBuilder.RoofMargin(3,0),
                "gate_house",new CourtyardCompoundBuilder.RoofMargin(1,0),
                "left_wing",new CourtyardCompoundBuilder.RoofMargin(0,0),
                "right_wing",new CourtyardCompoundBuilder.RoofMargin(1,0));
        var first=CourtyardCompoundBuilder.resolveSectionLayout(56,48,Direction.NORTH,3,3,3,null,23,margins);
        var gate=first.parts().getFirst();
        var incoming=new CourtyardCompoundBuilder.Part(gate.role(),gate.corner().add(new BlockPos(0,0,-48)),
                gate.width(),gate.depth());
        var second=CourtyardCompoundBuilder.resolveSectionLayout(56,48,Direction.NORTH,3,3,3,incoming,null,margins);
        for(var court:java.util.List.of(first,second)) {
            assertEquals(100,court.scalePercent());
            var ring=ChineseCourtyardGalleryGenerator.resolve(court.parts(),3,3,margins,56,48);
            assertEquals(19,ring.maxX()-ring.minX()-2*ring.halfWidth()-1);
            assertEquals(court==first?20:16,ring.maxZ()-ring.minZ()-2*ring.halfWidth()-1);
            assertEquals(court.parts().get(3).maxZ()+2,ring.minZ()-ring.halfWidth());
            assertEquals(court.parts().getFirst().minZ()-(court==first?2:4),ring.maxZ()+ring.halfWidth());
        }
    }

    @Test void evenCenterAllowsBothMirrorsButNeverLosesTheThirdCell() {
        assertTrue(ChineseCourtyardGalleryGenerator.clearCenter(-3,1,48));
        assertTrue(ChineseCourtyardGalleryGenerator.clearCenter(-2,2,48));
        assertFalse(ChineseCourtyardGalleryGenerator.clearCenter(-2,1,48));
        assertFalse(ChineseCourtyardGalleryGenerator.clearCenter(-4,0,48));
        assertFalse(ChineseCourtyardGalleryGenerator.clearCenter(-3,1,49));
    }

    @Test void middleCourtMovesBothWingsAndCrossPathWithoutMovingGates() {
        var margin=new CourtyardCompoundBuilder.RoofMargin(2,0);
        var margins=java.util.Map.of("gate_house",margin,"left_wing",margin,"right_wing",margin);
        for(var facing:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
            boolean x=facing.getAxis()==Direction.Axis.X;
            boolean reverse=facing==Direction.SOUTH || facing==Direction.EAST;
            for(int width:new int[]{32,41,48,63,80,96}) {
                int length=width==32?18:16;
                int span=(int)Math.round(width*.28);
                int front=reverse?length/2:-length/2-1;
                int rear=reverse?-length/2:length/2-1;
                var gate=new CourtyardCompoundBuilder.Part("gate_house",
                        x?new BlockPos(front-3,0,-span/2):new BlockPos(-span/2,0,front-3),x?7:span,x?span:7);
                var layout=CourtyardCompoundBuilder.resolveSectionLayout(x?length:width,x?width:length,
                        facing,3,2,0,gate,rear,margins);
                assertEquals(100,layout.scalePercent());
                assertSame(gate,layout.parts().get(3));
                var back=layout.parts().getFirst();
                assertEquals(rear-3,x?back.minX():back.minZ());
                for(var wing:layout.parts().subList(1,3)) {
                    var center=CourtyardCompoundBuilder.crossing(wing,x);
                    int axis=x?center.getX():center.getZ();
                    assertEquals(reverse?0:-1,axis);
                    // Gate half-depth 3, eaves 2, then the full two-cell junction radius.
                    assertTrue(Math.min(Math.abs(axis-front),Math.abs(axis-rear))>=8);
                }
            }
        }
    }

    @Test void crossingRetainsCornerBordersAndClearsBothRoadSurfaces() {
        for(int width=1;width<=7;width++) for(boolean runsX:new boolean[]{false,true}) {
            var center=new BlockPos(-1,0,0);
            int half=width/2;
            for(int side:new int[]{-1,1}) for(int lane=-half-1;lane<=half+1;lane++) {
                int edge=side*(half+1);
                var p=center.add(runsX?new BlockPos(lane,0,edge):new BlockPos(edge,0,lane));
                assertEquals(Math.abs(lane)<=half,CourtyardCompoundBuilder.borderCrossesRoad(p,center,runsX,width));
                assertFalse(CourtyardCompoundBuilder.borderCrossesRoad(p.up(1),center,runsX,width));
            }
            assertFalse(CourtyardCompoundBuilder.borderCrossesRoad(center,center,runsX,width));
        }
    }
}
