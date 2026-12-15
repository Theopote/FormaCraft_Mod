package com.formacraft.server.memory;

import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression guards for D4-01 (PatchDiffAnalyzer EXTEND reachability)
 * and D4-02 (SemanticClassifier relative height classification).
 */
class MemorySemanticAnalysisTest {

    private static final Identifier OVERWORLD = Identifier.of("minecraft:overworld");

    @Test
    void d4_02_semanticClassifierUsesRelativeHeightAtSurfaceY64() {
        BlockPatch foundation = new BlockPatch(BlockPatch.PLACE, 0, 0, 0, "minecraft:stone_bricks");
        BlockPatch groundDoor = new BlockPatch(BlockPatch.PLACE, 0, 1, 0, "minecraft:oak_door");
        BlockPatch groundGlass = new BlockPatch(BlockPatch.PLACE, 0, 1, 0, "minecraft:glass_pane");
        BlockPatch wall = new BlockPatch(BlockPatch.PLACE, 0, 2, 0, "minecraft:stone_bricks");
        BlockPatch upperWall = new BlockPatch(BlockPatch.PLACE, 0, 14, 0, "minecraft:stone_bricks");
        BlockPatch pathStair = new BlockPatch(BlockPatch.PLACE, 0, 2, 0, "minecraft:oak_stairs");
        BlockPatch roofStair = new BlockPatch(BlockPatch.PLACE, 0, 5, 0, "minecraft:oak_stairs");

        assertEquals(SemanticPart.FOUNDATION, SemanticClassifier.classify(new BlockPos(0, 64, 0), foundation, 64));
        assertEquals(SemanticPart.DOOR, SemanticClassifier.classify(new BlockPos(0, 65, 0), groundDoor, 64),
                "R6-02: Ground-floor door must be classified as DOOR, not FOUNDATION");
        assertEquals(SemanticPart.WINDOW, SemanticClassifier.classify(new BlockPos(0, 65, 0), groundGlass, 64),
                "R6-02: Ground-floor glass must be classified as WINDOW, not FOUNDATION");
        assertEquals(SemanticPart.WALL, SemanticClassifier.classify(new BlockPos(0, 66, 0), wall, 64),
                "Surface building wall at world y=66 (relY=2) must NOT be misclassified as ROOF");
        assertEquals(SemanticPart.WALL, SemanticClassifier.classify(new BlockPos(0, 78, 0), upperWall, 64),
                "R6-02: Upper-story stone wall (relY=14) must remain WALL, not ROOF");
        assertEquals(SemanticPart.PATH, SemanticClassifier.classify(new BlockPos(0, 66, 0), pathStair, 64));
        assertEquals(SemanticPart.ROOF, SemanticClassifier.classify(new BlockPos(0, 69, 0), roofStair, 64));
        // 2-arg overload infers baseY from pos.y - patch.dy
        assertEquals(SemanticPart.WALL, SemanticClassifier.classify(new BlockPos(0, 66, 0), wall));
    }

    @Test
    void d4_01_patchDiffAnalyzerDetectsExtendForAdjacentWingAndCreateForDetached() {
        SpatialIndex index = new SpatialIndex();
        ProjectMemory house = new ProjectMemory();
        house.setBounds(new ProjectMemory.SpatialBounds(
                new BlockPos(0, 64, 0), new BlockPos(10, 70, 10), OVERWORLD));
        index.addMemory(house);
        Map<String, ProjectMemory> byId = Map.of(house.getUuid(), house);

        MemoryManager mgr = new MemoryManager(null) {
            @Override
            public List<ProjectMemory> findAtPosition(Identifier dimension, BlockPos pos) {
                return index.findAt(dimension, pos);
            }

            @Override
            public ProjectMemory getMemory(String uuid) {
                return byId.get(uuid);
            }
        };
        PatchDiffAnalyzer analyzer = new PatchDiffAnalyzer(mgr);

        // 1) Contiguous wing flush-adjacent at x=11..12 (touching house at x=10) -> single EXTEND impact on house
        List<BlockPatch> wingPatches = List.of(
                new BlockPatch(BlockPatch.PLACE, 11, 0, 2, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 12, 0, 2, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 12, 1, 2, "minecraft:stone_bricks")
        );
        List<PatchImpact> wingImpacts = analyzer.analyze(OVERWORLD, new BlockPos(0, 64, 0), wingPatches);
        assertEquals(1, wingImpacts.size(), "Adjacent extension must merge into one impact, not split into CREATE");
        assertEquals(UUID.fromString(house.getUuid()), wingImpacts.getFirst().getTargetBuilding());
        assertEquals(PatchImpact.ImpactType.EXTEND, wingImpacts.getFirst().getType());

        // 2) R6-01: Mixed batch with an adjacent wing AND a distant independent building -> EXTEND + CREATE
        List<BlockPatch> mixedPatches = List.of(
                new BlockPatch(BlockPatch.PLACE, 11, 0, 2, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 12, 0, 2, "minecraft:stone_bricks"),
                new BlockPatch(BlockPatch.PLACE, 100, 0, 100, "minecraft:stone_bricks")
        );
        List<PatchImpact> mixedImpacts = analyzer.analyze(OVERWORLD, new BlockPos(0, 64, 0), mixedPatches);
        assertEquals(2, mixedImpacts.size(), "Distant new structure in same batch must stay CREATE, not merge into host");
        assertTrue(mixedImpacts.stream().anyMatch(i -> i.getType() == PatchImpact.ImpactType.EXTEND
                && UUID.fromString(house.getUuid()).equals(i.getTargetBuilding())));
        assertTrue(mixedImpacts.stream().anyMatch(i -> i.getType() == PatchImpact.ImpactType.CREATE
                && i.getTargetBuilding() == null));

        // 3) Detached structure far away at x=100 -> CREATE
        List<BlockPatch> detachedPatches = List.of(
                new BlockPatch(BlockPatch.PLACE, 100, 0, 100, "minecraft:stone_bricks")
        );
        List<PatchImpact> detachedImpacts = analyzer.analyze(OVERWORLD, new BlockPos(0, 64, 0), detachedPatches);
        assertEquals(1, detachedImpacts.size());
        assertNull(detachedImpacts.getFirst().getTargetBuilding());
        assertEquals(PatchImpact.ImpactType.CREATE, detachedImpacts.getFirst().getType());
    }
}
