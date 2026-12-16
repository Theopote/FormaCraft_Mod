package com.formacraft.common.generation.component.util;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoofPitchGeometryTest {

    @Test
    void steepPitchExceedsTechnicalCapOfEight() {
        // 30 occupied sample positions -> integer eave/ridge run 14 -> delta 22 -> 23 levels
        int rise = RoofPitchGeometry.resolveRise(30, 30, 0, Map.of("roof_pitch_degrees", 58));
        assertTrue(rise > RoofPitchGeometry.TECHNICAL_MAX_RISE, "rise=" + rise);
        assertEquals(23, rise);
    }

    @Test
    void explicitRoofHeightWinsWhenConsistentWithPitch() {
        // pitch 38° on span 30 → rise ≈ 12; within ±1 of roof_height=12
        int rise = RoofPitchGeometry.resolveRise(30, 30, 0, Map.of(
                "roof_pitch_degrees", 38.7,
                "roof_height", 12));
        assertEquals(12, rise);
    }

    @Test
    void explicitRoofHeightAloneWins() {
        int rise = RoofPitchGeometry.resolveRise(30, 30, 0, Map.of("roof_height", 12));
        assertEquals(12, rise);
    }

    @Test
    void technicalDefaultStillCapsAtEight() {
        int rise = RoofPitchGeometry.resolveRise(30, 30, 0, Map.of());
        assertEquals(8, rise);
    }

    @Test
    void invalidNegativeHeightRejected() {
        var err = RoofPitchGeometry.validateRoofGeometryParams(20, 20, Map.of(
                "roof_height", -3,
                "roof_pitch_degrees", 95));
        assertTrue(err.isPresent());
        assertTrue(err.get().contains("roof_height") || err.get().contains("roof_pitch"));
        assertThrows(IllegalArgumentException.class,
                () -> RoofPitchGeometry.resolveRise(20, 20, 0, Map.of("roof_height", -3)));
    }

    @Test
    void conflictingHeightAndPitchRejected() {
        var err = RoofPitchGeometry.validateRoofGeometryParams(20, 20, Map.of(
                "roof_height", 3,
                "roof_pitch_degrees", 60));
        assertTrue(err.isPresent());
        assertTrue(err.get().contains("conflicts"));
    }

    @Test void unrecognizedAndOmittedRoofsCannotAcquireAGablePitch() {
        for (String name : java.util.List.of("none", "cloud_fold_xyz", "")) {
            assertThrows(IllegalArgumentException.class, () -> RoofPitchGeometry.resolveRise(
                    13, 19, 0, Map.of("roofType", name, "roof_pitch_degrees", 45)), name);
        }
    }

    @Test void pitchNeedsRealSamplesButOverhangCanProvideThem() {
        assertThrows(IllegalArgumentException.class, () -> RoofPitchGeometry.resolveRise(
                2, 15, 0, Map.of("roof_type", "gable", "roof_pitch_degrees", 45)));
        assertEquals(2, RoofPitchGeometry.resolveRise(2, 15, 0,
                Map.of("roof_type", "gable", "roof_pitch_degrees", 45, "overhang", 1)));
    }

    @Test void rotatingRidgeAndHostTogetherPreservesXieshanPitch() {
        int a = RoofPitchGeometry.resolveRise(13, 19, 0, Map.of(
                "roof_type","xieshan", "ridge_axis","z", "roof_pitch_degrees",45, "overhang",1));
        int b = RoofPitchGeometry.resolveRise(19, 13, 0, Map.of(
                "roof_type","xieshan", "ridge_axis","x", "roof_pitch_degrees",45, "overhang",1));
        assertEquals(8, a);
        assertEquals(a, b);
    }

    @Test void singlePitchCannotSilentlyFlattenUnequalPyramidFaces() {
        assertThrows(IllegalArgumentException.class, () -> RoofPitchGeometry.resolveRise(
                11, 19, 0, Map.of("roof_type","pyramid", "roof_pitch_degrees",45)));
        assertEquals(6, RoofPitchGeometry.resolveRise(11, 11, 0,
                Map.of("roof_type","pyramid", "roof_pitch_degrees",45)));
    }
}
