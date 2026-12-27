package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.GeneratedSurfaceCapture;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OpeningMaterialAuditTest {

    @Test
    void styleDefaultFrameBlockIsNotUserExplicit() {
        Component door = new Component(
                "ENTRANCE", "main", new Vec3i(0, 0, 0),
                new Dimensions(1, 3, 1), List.of(),
                Map.of("frame_block", "minecraft:oak_log", "entrance_type", "doorway"));
        assertFalse(OpeningMaterialAudit.isUserExplicitOpening(door));
    }

    @Test
    void doorWidthAloneIsNotUserExplicitButFlagsAndSourceAre() {
        Component byFlag = new Component(
                "ENTRANCE", "main", new Vec3i(0, 0, 0),
                new Dimensions(1, 3, 1), List.of(),
                Map.of("door_explicit", true));
        Component byWidth = new Component(
                "ENTRANCE", "main", new Vec3i(0, 0, 0),
                new Dimensions(1, 3, 1), List.of(),
                Map.of("door_width", 3));
        Component byInferredWidth = new Component(
                "ENTRANCE", "main", new Vec3i(0, 0, 0),
                new Dimensions(1, 3, 1), List.of(),
                Map.of("door_width", 2, "constraint_source", "LLM_INFERRED"));
        Component bySource = new Component(
                "ENTRANCE", "main", new Vec3i(0, 0, 0),
                new Dimensions(1, 3, 1), List.of(),
                Map.of("constraint_source", "USER_EXPLICIT", "frame_block", "minecraft:oak_log"));
        assertTrue(OpeningMaterialAudit.isUserExplicitOpening(byFlag));
        assertFalse(OpeningMaterialAudit.isUserExplicitOpening(byWidth),
                "bare door_width must not become a hard constraint");
        assertFalse(OpeningMaterialAudit.isUserExplicitOpening(byInferredWidth));
        assertTrue(OpeningMaterialAudit.isUserExplicitOpening(bySource));
    }

    @Test
    void glassBlockAloneIsSoftUnlessProvenanceSaysUser() {
        Component softGlass = new Component(
                "FACADE_WINDOWS", "main", new Vec3i(0, 1, 0),
                new Dimensions(2, 2, 1), List.of(),
                Map.of("glass_block", "minecraft:black_stained_glass"));
        Component hardGlass = new Component(
                "FACADE_WINDOWS", "main", new Vec3i(0, 1, 0),
                new Dimensions(2, 2, 1), List.of(),
                Map.of(
                        "glass_block", "minecraft:black_stained_glass",
                        "constraint_source", "USER_EXPLICIT",
                        "window_explicit", true));
        assertFalse(OpeningMaterialAudit.isUserExplicitOpening(softGlass));
        assertFalse(OpeningMaterialAudit.isUserExplicitWindowMaterial(softGlass));
        assertTrue(OpeningMaterialAudit.isUserExplicitOpening(hardGlass));
        assertTrue(OpeningMaterialAudit.isUserExplicitWindowMaterial(hardGlass));
    }

    @Test
    void authoredWindowMaterialMismatchIsHardGap() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(1, 2, 3),
                new OpeningMaterialAudit.Expectation(
                        "win1", GeneratedSurfaceCapture.Role.WINDOW, "minecraft:glass", true));
        var result = OpeningMaterialAudit.inspect(expectations, List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 2, 3, "minecraft:stone")
        ));
        assertEquals("mismatch", result.status());
        assertEquals(1, result.mismatchCells());
        assertEquals(1, result.hardFailCells());
        var gap = OpeningMaterialAudit.toCapabilityGap(result);
        assertTrue(gap.isPresent());
        assertEquals("E_OPENING_MATERIAL_MISMATCH", gap.get().code());
    }

    @Test
    void autofillDoorOpeningBlockedIsSoftOnly() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(0, 1, 0),
                new OpeningMaterialAudit.Expectation(
                        "door1", GeneratedSurfaceCapture.Role.DOOR_OPENING, null, false));
        var result = OpeningMaterialAudit.inspect(expectations, List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 1, 0, "minecraft:cobblestone")
        ));
        assertTrue(OpeningMaterialAudit.toCapabilityGap(result).isEmpty());
        assertEquals(0, result.hardFailCells());
        assertEquals("door_opening_blocked", result.firstIssue().reason());
    }

    @Test
    void explicitDoorBlockedIsHardGap() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(0, 1, 0),
                new OpeningMaterialAudit.Expectation(
                        "door1", GeneratedSurfaceCapture.Role.DOOR_OPENING, null, true));
        var result = OpeningMaterialAudit.inspect(expectations, List.of(
                new BlockPatch(BlockPatch.PLACE, 0, 1, 0, "minecraft:cobblestone")
        ));
        var gap = OpeningMaterialAudit.toCapabilityGap(result);
        assertTrue(gap.isPresent());
        assertEquals("E_OPENING_MATERIAL_MISMATCH", gap.get().code());
    }

    @Test
    void authoredWindowUnresolvedIsHardGap() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(5, 5, 5),
                new OpeningMaterialAudit.Expectation(
                        "win1", GeneratedSurfaceCapture.Role.WINDOW, "minecraft:glass", true));
        var result = OpeningMaterialAudit.inspect(expectations, List.of());
        assertEquals(1, result.unresolvedCells());
        assertEquals(1, result.hardFailCells());
        var gap = OpeningMaterialAudit.toCapabilityGap(result);
        assertTrue(gap.isPresent());
        assertEquals("E_OPENING_UNRESOLVED", gap.get().code());
    }

    @Test
    void softUnresolvedDoorStaysAdvisory() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(5, 5, 5),
                new OpeningMaterialAudit.Expectation(
                        "door1", GeneratedSurfaceCapture.Role.DOOR_OPENING, null, false));
        var result = OpeningMaterialAudit.inspect(expectations, List.of());
        assertEquals(1, result.unresolvedCells());
        assertTrue(OpeningMaterialAudit.toCapabilityGap(result).isEmpty());
    }

    @Test
    void matchedWindowPasses() {
        Map<BlockPos, OpeningMaterialAudit.Expectation> expectations = new LinkedHashMap<>();
        expectations.put(new BlockPos(1, 2, 3),
                new OpeningMaterialAudit.Expectation(
                        "win1", GeneratedSurfaceCapture.Role.WINDOW, "minecraft:glass", true));
        var result = OpeningMaterialAudit.inspect(expectations, List.of(
                new BlockPatch(BlockPatch.PLACE, 1, 2, 3, "minecraft:glass")
        ));
        assertTrue(result.isMatched());
        assertTrue(OpeningMaterialAudit.toCapabilityGap(result).isEmpty());
    }

    @Test
    void recessedGlassSurvivesButBeamAndEaveRefillBothSides() {
        var windows = new Component("FACADE_WINDOWS","shop",new Vec3i(0,0,0),
                new Dimensions(11,9,6),List.of(),Map.of("component_id","shopFront"));
        var patches = new java.util.ArrayList<BlockPatch>();
        com.formacraft.common.generation.component.util.RecessedGlazing.emit(
                patches,-17,6,15,0,1,3,"minecraft:glass",true);
        var expected = new LinkedHashMap<BlockPos,OpeningMaterialAudit.Expectation>();
        OpeningMaterialAudit.captureReveals(expected,windows,patches);
        assertEquals(2,expected.size());
        assertTrue(OpeningMaterialAudit.inspect(expected,patches).isMatched());
        assertEquals(0,OpeningMaterialAudit.inspect(expected,List.of()).mismatchCells());

        var roof = new Component("ROOF","shop",new Vec3i(0,0,0),
                new Dimensions(11,9,2),List.of(),Map.of());
        OpeningMaterialAudit.capture(expected,roof,List.of(new GeneratedSurfaceCapture.Cell(
                BlockPos.ORIGIN,GeneratedSurfaceCapture.Role.ROOF)),new BlockPos(-17,6,15));
        patches.add(new BlockPatch(BlockPatch.PLACE,-17,6,15,"minecraft:stone_brick_stairs"));
        patches.add(new BlockPatch(BlockPatch.PLACE,-17,6,17,"minecraft:oak_log"));
        var result = OpeningMaterialAudit.inspect(expected,patches);
        assertEquals(2,result.mismatchCells());
        assertEquals("window_reveal_blocked",result.firstIssue().reason());
        assertEquals("shopFront",result.firstIssue().componentId());
        assertTrue(OpeningMaterialAudit.toCapabilityGap(result).isEmpty());
        patches.add(new BlockPatch(BlockPatch.REMOVE,-17,6,15,"minecraft:air"));
        assertEquals(new BlockPos(-17,6,17),OpeningMaterialAudit.inspect(expected,patches).firstIssue().position());
        patches.add(new BlockPatch(BlockPatch.REMOVE,-17,6,17,"minecraft:air"));
        assertTrue(OpeningMaterialAudit.inspect(expected,patches).isMatched());
        patches.add(new BlockPatch(BlockPatch.PLACE,-17,6,17,"minecraft:glass"));
        expected.clear();
        OpeningMaterialAudit.captureReveals(expected,windows,patches);
        assertFalse(expected.containsKey(new BlockPos(-17,6,17)));
    }
}
