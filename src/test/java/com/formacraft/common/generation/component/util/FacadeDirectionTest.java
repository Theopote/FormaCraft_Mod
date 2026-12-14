package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.GlobalConstraints;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R2-01 / J-01: Plan and MASS coordinates are world-axis-aligned without hostFacing rotation,
 * so world cardinals map identically to MASS face labels for every hostFacing.
 */
class FacadeDirectionTest {
    @Test
    void allHostFacingsPreserveWorldAxisAlignedFaces() {
        for (var host : GlobalConstraints.Facing.values()) {
            assertEquals("NORTH", FacadeDirection.worldToLocal("north", host));
            assertEquals("EAST", FacadeDirection.worldToLocal("EAST", host));
            assertEquals("SOUTH", FacadeDirection.worldToLocal("SOUTH", host));
            assertEquals("WEST", FacadeDirection.worldToLocal("WEST", host));
        }
    }

    @Test
    void roundTripLocalWorld() {
        for (var host : GlobalConstraints.Facing.values()) {
            for (String world : new String[]{"NORTH", "EAST", "SOUTH", "WEST"}) {
                String local = FacadeDirection.worldToLocal(world, host);
                assertEquals(world, local);
                assertEquals(world, FacadeDirection.localToWorld(local, host));
            }
        }
    }
}
