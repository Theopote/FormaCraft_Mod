package com.formacraft.server.compiler;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.impl.EntranceGenerator;
import com.formacraft.common.llm.dto.*;
import com.formacraft.common.patch.BlockPatch;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AuthoredEntranceCanopyAlignmentTest {
    private Component mass() {
        return new Component("MASS_MAIN", "main", new Vec3i(10, 0, 20), new Dimensions(12, 16, 12),
                List.of(), Map.of("component_id", "mass", "anchor_mode", "min_corner"));
    }

    @Test void authoredCanopyProjectsOutsideEachDoorWallAndCoversTheDoorBay() {
        com.formacraft.test.MinecraftRegistryTestBootstrap.initialize();
        for (var face : GlobalConstraints.Facing.values()) {
            var params = new HashMap<String, Object>();
            params.put("facing", face.name());
            params.put("door_width", 3);
            params.put("door_height", 3);
            params.put("canopy_depth", 2);
            var door = new Component("ENTRANCE", "main", new Vec3i(14, 1, 24), new Dimensions(5, 1, 4), List.of(), params);
            var aligned = ComponentSatelliteAligner.alignEntranceToMass(door, mass(), null, GlobalConstraints.Facing.SOUTH);
            assertEquals(2, aligned.params().get("canopy_depth"));
            boolean side = face == GlobalConstraints.Facing.EAST || face == GlobalConstraints.Facing.WEST;
            assertEquals(3, side ? aligned.dimensions().width() : aligned.dimensions().depth());
            int outer = switch (face) {
                case WEST -> 8;
                case EAST -> 23;
                case NORTH -> 18;
                case SOUTH -> 37;
            };
            var patches = new EntranceGenerator().generate(new SemanticComponent("ENTRANCE", null, aligned, "DEFAULT"));
            var unique = new HashSet<Vec3i>();
            for (var patch : patches) {
                assertTrue(unique.add(new Vec3i(patch.dx(),patch.dy(),patch.dz())), "duplicate " + patch);
                int distance = Math.abs((side ? patch.dx() : patch.dz()) - outer);
                if (distance < 2 && patch.dy() < 4) {
                    assertEquals(BlockPatch.REMOVE, patch.action(), "jamb extended under canopy " + face);
                }
            }
            assertEquals(15, patches.stream().filter(p -> p.dy()==4 && BlockPatch.PLACE.equals(p.action())).count());
            assertEquals(6, patches.stream().filter(p -> p.dy()<4 && BlockPatch.PLACE.equals(p.action())).count());
            int center = side ? aligned.relativePosition().z() + aligned.dimensions().depth() / 2
                    : aligned.relativePosition().x() + aligned.dimensions().width() / 2;
            assertTrue(patches.stream().anyMatch(p -> BlockPatch.PLACE.equals(p.action()) && p.dy() == 4
                    && (side ? p.dx() == outer && p.dz() == center : p.dz() == outer && p.dx() == center)), face.name());
            assertEquals(new Vec3i(14, 1, 24), door.relativePosition());
        }
    }

    @Test void stairPortalDoesNotGrowACanopyAcrossItsLanding() {
        var door = new Component("ENTRANCE", "main", new Vec3i(14, 5, 24), new Dimensions(5, 1, 4), List.of(),
                Map.of("facing", "SOUTH", "stair_connection", "stairs", "canopy_depth", 2));
        var aligned = ComponentSatelliteAligner.alignEntranceToMass(door, mass(), null, GlobalConstraints.Facing.SOUTH);
        assertEquals(0, aligned.params().get("canopy_depth"));
        assertEquals(1, aligned.dimensions().depth());
        assertEquals(5, aligned.relativePosition().y());
    }

    @Test void standaloneCanopyDoesNotCarveADoor() {
        com.formacraft.test.MinecraftRegistryTestBootstrap.initialize();
        for (int h : List.of(1,4)) {
            var part = new Component("ENTRANCE_CANOPY","main",new Vec3i(-8,3,7),new Dimensions(5,3,h),
                    List.of(),Map.of("canopy_block","smooth_stone","anchor_mode","center"));
            var patches = new EntranceGenerator().generate(new SemanticComponent("ENTRANCE_CANOPY",null,part,"DEFAULT"));
            assertEquals(15,patches.size());
            assertTrue(patches.stream().allMatch(p -> BlockPatch.PLACE.equals(p.action())
                    && p.dy()==2+h && p.dx()>=-10 && p.dx()<=-6 && p.dz()>=6 && p.dz()<=8
                    && "minecraft:smooth_stone".equals(p.targetBlock())));
        }
    }

    @Test void inferredCanopyProjectsBeyondBothLayersOfHostWall() {
        com.formacraft.test.MinecraftRegistryTestBootstrap.initialize();
        var plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true).mode(LlmPlan.Mode.build).build();
        var params = new HashMap<>(mass().params());
        params.put("wallThickness",2);
        params.put("canopyDepth",3);
        params.put("canopyBlock","smooth_stone");
        var host = new Component("MASS_MAIN","main",mass().relativePosition(),mass().dimensions(),List.of(),params);
        for (var face : GlobalConstraints.Facing.values()) {
            var entry = ComponentSatelliteInference.makeEntranceComponent(plan,host,"main",face);
            boolean side = face == GlobalConstraints.Facing.EAST || face == GlobalConstraints.Facing.WEST;
            assertEquals(5,side ? entry.dimensions().width() : entry.dimensions().depth());
            int start = switch (face) {
                case NORTH -> 17;
                case SOUTH -> 34;
                case EAST -> 20;
                case WEST -> 7;
            };
            assertEquals(start,side ? entry.relativePosition().x() : entry.relativePosition().z());
            var patches = new EntranceGenerator().generate(new SemanticComponent("ENTRANCE",null,entry,"DEFAULT"));
            int span = side ? entry.dimensions().depth() : entry.dimensions().width();
            assertEquals(3*span,patches.stream().filter(p -> "minecraft:smooth_stone".equals(p.targetBlock())).count());
        }
    }

    @Test void entranceWithoutExplicitFacingProjectsFromSlotWall() {
        var plan = LlmPlanTestFixtures.builder().allowCompilerSatellites(true).mode(LlmPlan.Mode.build).build();
        for (int requested : List.of(0,2,20)) {
            var door = new Component("ENTRANCE","main",new Vec3i(14,1,24),new Dimensions(5,1,4),
                    List.of(),Map.of("canopyDepth",requested));
            var aligned = ComponentSatelliteAligner.alignEntranceToMass(door,mass(),plan,GlobalConstraints.Facing.WEST);
            int projection = Math.min(6,requested);
            assertEquals(10-projection,aligned.relativePosition().x());
            assertEquals(1+projection,aligned.dimensions().width());
            assertEquals(projection,aligned.params().get("canopy_depth"));
        }
    }
}
