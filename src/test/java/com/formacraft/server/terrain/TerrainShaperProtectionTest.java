package com.formacraft.server.terrain;

import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D-02: TerrainShaper.flattenArea must protect block entities (chests, furnaces, signs, spawners)
 * and indestructible/technical blocks (bedrock, barriers, portals) just like TerrainFit.
 */
class TerrainShaperProtectionTest {

    @BeforeAll
    static void init() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void flattenClearProtectsBlockEntitiesAndIndestructibleBlocks() {
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.AIR.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.CHEST.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.FURNACE.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.OAK_SIGN.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.SPAWNER.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.BEDROCK.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.BARRIER.getDefaultState()));
        assertFalse(TerrainShaper.shouldFlattenClear(Blocks.END_PORTAL_FRAME.getDefaultState()));

        assertTrue(TerrainShaper.shouldFlattenClear(Blocks.DIRT.getDefaultState()));
        assertTrue(TerrainShaper.shouldFlattenClear(Blocks.GRASS_BLOCK.getDefaultState()));
        assertTrue(TerrainShaper.shouldFlattenClear(Blocks.STONE.getDefaultState()));
    }
}
