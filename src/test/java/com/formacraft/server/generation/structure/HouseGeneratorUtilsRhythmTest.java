package com.formacraft.server.generation.structure;

import com.formacraft.common.facade.rhythm.RepeatingPattern;
import com.formacraft.common.generation.component.util.ComponentFacadeRhythmPlanner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HouseGeneratorUtilsRhythmTest {

    @Test
    void pilasterAxesMatchClassicalRepeatingUnit() {
        ComponentFacadeRhythmPlanner.RhythmPlan plan =
                ComponentFacadeRhythmPlanner.fromRepeatingPattern(RepeatingPattern.classicalPilasterBay(), 13);

        assertTrue(plan.active());
        assertTrue(HouseGeneratorUtils.isRhythmPilasterExteriorCell(plan, plan, 4, 2, 0, 13, 10));
        assertFalse(HouseGeneratorUtils.isRhythmPilasterExteriorCell(plan, plan, 6, 2, 0, 13, 10));
        assertFalse(HouseGeneratorUtils.isRhythmPilasterExteriorCell(plan, plan, 4, 0, 0, 13, 10));
    }

    @Test
    void depthFacadeUsesDepthRhythmPlan() {
        ComponentFacadeRhythmPlanner.RhythmPlan width =
                ComponentFacadeRhythmPlanner.fromRepeatingPattern(RepeatingPattern.classicalPilasterBay(), 13);
        ComponentFacadeRhythmPlanner.RhythmPlan depth =
                ComponentFacadeRhythmPlanner.fromRepeatingPattern(RepeatingPattern.classicalPilasterBay(), 10);

        // Center index 5 places P-W-W-W-P at 3..7; width 13 places it at 4..8.
        assertTrue(HouseGeneratorUtils.isRhythmPilasterExteriorCell(width, depth, 0, 2, 3, 13, 10));
        assertTrue(HouseGeneratorUtils.isRhythmPilasterExteriorCell(width, depth, 12, 2, 7, 13, 10));
        assertFalse(HouseGeneratorUtils.isRhythmPilasterExteriorCell(width, depth, 0, 2, 4, 13, 10));
        assertFalse(HouseGeneratorUtils.isRhythmPilasterExteriorCell(width, depth, 5, 2, 3, 13, 10));
    }

    @Test
    void automaticWindowRatioMirrorsOnBothEvenFaces() {
        var strategy = com.formacraft.common.style.profile.BuildStrategy.WINDOWED_WALL;
        // Two cells of corner clearance leave only the central pair on a six-wide facade.
        assertTrue(HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,2,0,6,10));
        assertTrue(HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,3,0,6,10));
        for (int i=0; i<14; i++) {
            boolean front = HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,i,0,14,10);
            org.junit.jupiter.api.Assertions.assertEquals(front,
                    HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,13-i,9,14,10));
        }
        assertTrue(HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,0,3,14,10));
        assertTrue(HouseGeneratorUtils.isShouldPlaceWindow(strategy,.5,true,13,6,14,10));
    }
}
