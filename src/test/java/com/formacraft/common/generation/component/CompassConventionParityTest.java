package com.formacraft.common.generation.component;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.impl.FacadeWindowsGenerator;
import com.formacraft.common.generation.component.impl.MassMainGenerator;
import com.formacraft.common.generation.component.util.FacadeDirection;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.GlobalConstraints;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * J-01: Locks Minecraft's canonical compass coordinate system across all generators:
 * NORTH = -Z (z == 0), SOUTH = +Z (z == depth - 1),
 * WEST  = -X (x == 0), EAST  = +X (x == width - 1).
 */
class CompassConventionParityTest {

    @Test
    void facadeDirectionFrontThresholdUsesMinecraftCompass() {
        int[] north = FacadeDirection.frontEntranceThresholdXZ(0, 0, 10, 8, "NORTH");
        int[] south = FacadeDirection.frontEntranceThresholdXZ(0, 0, 10, 8, "SOUTH");
        int[] west = FacadeDirection.frontEntranceThresholdXZ(0, 0, 10, 8, "WEST");
        int[] east = FacadeDirection.frontEntranceThresholdXZ(0, 0, 10, 8, "EAST");

        assertArrayEquals(new int[]{5, 0}, north, "NORTH must be z=minZ");
        assertArrayEquals(new int[]{5, 7}, south, "SOUTH must be z=maxZ");
        assertArrayEquals(new int[]{0, 4}, west, "WEST must be x=minX");
        assertArrayEquals(new int[]{9, 4}, east, "EAST must be x=maxX");
    }

    @Test
    void facadeWindowsPlacesSouthWindowsOnMaxZAndNorthOnMinZ() {
        var dims = new Dimensions(9, 7, 5);
        var rp = new Vec3i(0, 0, 0);

        for (GlobalConstraints.Facing facing : GlobalConstraints.Facing.values()) {
            var comp = new Component(
                    "FACADE_WINDOWS",
                    "s1",
                    rp,
                    dims,
                    List.of(),
                    Map.of("reserve_entrance_bay", false, "window_width", 1, "window_height", 2)
            );
            var slot = new Slot("s1", rp, facing, null, null, null);
            var patches = new FacadeWindowsGenerator().generate(new SemanticComponent("FACADE_WINDOWS", slot, comp));
            assertFalse(patches.isEmpty(), "Expected windows for facing " + facing);
            for (BlockPatch p : patches) {
                switch (facing) {
                    case NORTH -> assertEquals(0, p.dz(), "NORTH windows must sit on z=0");
                    case SOUTH -> assertEquals(6, p.dz(), "SOUTH windows must sit on z=depth-1");
                    case WEST -> assertEquals(0, p.dx(), "WEST windows must sit on x=0");
                    case EAST -> assertEquals(8, p.dx(), "EAST windows must sit on x=width-1");
                }
            }
        }
    }

    @Test
    void massMainDoorOpeningMatchesMinecraftCompass() {
        var dims = new Dimensions(9, 7, 5);
        var rp = new Vec3i(0, 0, 0);
        for (GlobalConstraints.Facing facing : GlobalConstraints.Facing.values()) {
            var comp = new Component(
                    "MASS_MAIN",
                    "s1",
                    rp,
                    dims,
                    List.of("door"),
                    Map.of("suppress_windows", true, "anchor_mode", "min_corner")
            );
            var slot = new Slot("s1", rp, facing, null, null, null);
            var patches = new MassMainGenerator().generate(new SemanticComponent("MASS_MAIN", slot, comp));
            boolean wallAtNorthMid = patches.stream().anyMatch(p -> p.dx() == 4 && p.dy() == 1 && p.dz() == 0);
            boolean wallAtSouthMid = patches.stream().anyMatch(p -> p.dx() == 4 && p.dy() == 1 && p.dz() == 6);
            boolean wallAtWestMid = patches.stream().anyMatch(p -> p.dx() == 0 && p.dy() == 1 && p.dz() == 3);
            boolean wallAtEastMid = patches.stream().anyMatch(p -> p.dx() == 8 && p.dy() == 1 && p.dz() == 3);
            switch (facing) {
                case NORTH -> {
                    assertFalse(wallAtNorthMid, "NORTH door must open z=0");
                    assertTrue(wallAtSouthMid, "Opposite SOUTH wall must stay solid");
                }
                case SOUTH -> {
                    assertFalse(wallAtSouthMid, "SOUTH door must open z=depth-1");
                    assertTrue(wallAtNorthMid, "Opposite NORTH wall must stay solid");
                }
                case WEST -> {
                    assertFalse(wallAtWestMid, "WEST door must open x=0");
                    assertTrue(wallAtEastMid, "Opposite EAST wall must stay solid");
                }
                case EAST -> {
                    assertFalse(wallAtEastMid, "EAST door must open x=width-1");
                    assertTrue(wallAtWestMid, "Opposite WEST wall must stay solid");
                }
            }
        }
    }
}
