package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BridgeWalkability;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.server.generation.typology.builder.CourtyardCompoundBuilder;
import com.formacraft.common.generation.component.util.WalkabilityGraph;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.typology.TypologyPatchBridge;
import com.formacraft.server.generation.typology.builder.SuspensionBridgeBuilder;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FinishedGeometryTest {
    @BeforeAll static void bootstrap() {
        com.formacraft.test.MinecraftRegistryTestBootstrap.initialize();
    }

    @Test void bridgeDeckReachesRequestedEndAndCutDeckFails() {
        var origin = new BlockPos(-17, 71, -33);
        for (int span : new int[]{40, 180, 512, 513, 2000}) {
            var bridge = SuspensionBridgeBuilder.generate(Map.of("span", span, "deckWidth", 9,
                    "facing", "EAST", "followTerrain", false), origin, null, null);
            var cells = new ArrayList<>(TypologyPatchBridge.toBlockPatches(bridge, origin));
            var start = new Vec3i(0, 0, 0);
            var end = new Vec3i(span, 0, 0);
            var budget = new WalkabilityGraph.SearchBudget(span + 8, (span + 1) * 16);
            var deck = new ComponentFootprintUtil.Bounds(
                    0, 0, -4, span + 1, 1, 5);
            assertEquals(WalkabilityGraph.ReachResult.REACHABLE,
                    WalkabilityGraph.search(BridgeWalkability.occupancyFromPatches(cells),
                            start, end, budget, deck), "span=" + span);
            for (int z = -5; z <= 5; z++)
                cells.add(new BlockPatch(BlockPatch.REMOVE, span / 2, 0, z, "minecraft:air"));
            assertEquals(WalkabilityGraph.ReachResult.UNREACHABLE,
                    WalkabilityGraph.search(BridgeWalkability.occupancyFromPatches(cells),
                            start, end, budget, deck), "cut span=" + span);
        }
    }

    @Test void storefrontOpeningMustRemainUsableAfterLastWrite() {
        // Controlled cross-section: street, threshold, shop, floor above.
        var cells = new ArrayList<BlockPatch>();
        for (int z = -2; z <= 3; z++) {
            cells.add(new BlockPatch(BlockPatch.PLACE, 0, 0, z, "minecraft:stone"));
            cells.add(new BlockPatch(BlockPatch.PLACE, 0, 4, z, "minecraft:stone"));
        }
        var street = new Vec3i(0, 0, -2);
        var shop = new Vec3i(0, 0, 3);
        assertTrue(WalkabilityGraph.canReach(BridgeWalkability.occupancyFromPatches(cells), street, shop, 16));
        cells.add(new BlockPatch(BlockPatch.PLACE, 0, 2, 0, "minecraft:stone"));
        assertFalse(WalkabilityGraph.canReach(BridgeWalkability.occupancyFromPatches(cells), street, shop, 16));
        cells.add(new BlockPatch(BlockPatch.REMOVE, 0, 2, 0, "minecraft:air"));
        assertTrue(WalkabilityGraph.canReach(BridgeWalkability.occupancyFromPatches(cells), street, shop, 16));
    }

    @Test void bothBypassesAroundScreenWallMustRemainOpenInFinalCourtyard() {
        var origin = new BlockPos(-17, 64, -33);
        var params = new java.util.HashMap<String,Object>(Map.of(
                "width", 56, "depth", 96, "facing", "SOUTH", "courtyardCount", 2,
                "includeGallery", true, "includeScreenWall", true));
        var withScreen = CourtyardCompoundBuilder.generate(params, origin, null, null);
        var writes = TypologyPatchBridge.toBlockPatches(withScreen, origin);
        var occ = BridgeWalkability.occupancyFromPatches(writes);
        params.put("includeScreenWall", false);
        var withoutScreen = CourtyardCompoundBuilder.generate(params, origin, null, null);
        var baseline = BridgeWalkability.occupancyFromPatches(
                TypologyPatchBridge.toBlockPatches(withoutScreen, origin));
        var rows = new ArrayList<Integer>();
        for (int z = 0; z < 48; z++) {
            if (occ.isSolid(0, 2, z) && !baseline.isSolid(0, 2, z)) rows.add(z);
        }
        assertEquals(1, rows.size(), "screen row " + rows);
        int z = rows.getFirst();
        for (int x = -2; x <= 2; x++) assertTrue(occ.isSolid(x, 2, z));
        var start = new Vec3i(0, 0, z + 2);
        var end = new Vec3i(0, 0, z - 2);
        for (int side : new int[]{-1, 1}) {
            var bounds = new ComponentFootprintUtil.Bounds(side < 0 ? -4 : 0, 0, z - 2,
                    side < 0 ? 1 : 5, 1, z + 3);
            assertEquals(WalkabilityGraph.ReachResult.REACHABLE,
                    WalkabilityGraph.search(occ, start, end, 20, bounds));
            var blocked = new ArrayList<>(writes);
            for (int i = 3; i <= 4; i++)
                blocked.add(new BlockPatch(BlockPatch.PLACE, side * i, 2, z, "minecraft:stone"));
            assertEquals(WalkabilityGraph.ReachResult.UNREACHABLE,
                    WalkabilityGraph.search(BridgeWalkability.occupancyFromPatches(blocked), start, end, 20, bounds));
        }
    }
}
