package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.GlobalConstraints;

import java.util.Locale;

/**
 * Facade direction contract for opening delegation.
 * <ul>
 *   <li>{@code worldFace} — AI / params cardinal (Minecraft world)</li>
 *   <li>{@code localFace} — MASS footprint (Minecraft compass): z=0 NORTH, z=max SOUTH, x=0 WEST, x=max EAST</li>
 *   <li>{@code hostFacing} — Slot.facing; building "front" aligns to local SOUTH for door defaults</li>
 *   <li>{@code resolvedFace} — {@link #worldToLocal(String, GlobalConstraints.Facing)}</li>
 * </ul>
 */
public final class FacadeDirection {
    private FacadeDirection() {}

    public static final String NORTH = "NORTH";
    public static final String SOUTH = "SOUTH";
    public static final String EAST = "EAST";
    public static final String WEST = "WEST";

    /**
     * Map a world cardinal to the MASS face label used by {@code MassMainGenerator.isFaceSuppressed}.
     * <p>
     * R2-01 / J-01: Plan coordinates are directly world-axis-aligned (no hostFacing rotation of the
     * MASS footprint: z=0 is always NORTH, z=max is always SOUTH, x=0 is always WEST, x=max is always EAST).
     * Therefore world cardinal == MASS local cardinal for every {@code hostFacing}.
     */
    public static String worldToLocal(String worldFace, GlobalConstraints.Facing hostFacing) {
        return normalize(worldFace);
    }

    public static String localToWorld(String localFace, GlobalConstraints.Facing hostFacing) {
        return normalize(localFace);
    }

    /**
     * Default front-entrance threshold on a host AABB in plan space.
     * Uses canonical Minecraft compass: NORTH {@code z=0}, SOUTH {@code z=max},
     * WEST {@code x=0}, EAST {@code x=max}.
     *
     * @return {@code int[]{x, z}} midpoint of the front face
     */
    public static int[] frontEntranceThresholdXZ(int hostX, int hostZ, int width, int depth, String buildingFacing) {
        String facing = normalize(buildingFacing);
        if (facing == null) facing = SOUTH;
        int midX = hostX + Math.max(0, width) / 2;
        int midZ = hostZ + Math.max(0, depth) / 2;
        return switch (facing) {
            case NORTH -> new int[]{midX, hostZ};
            case WEST -> new int[]{hostX, midZ};
            case EAST -> new int[]{hostX + Math.max(1, width) - 1, midZ};
            default -> new int[]{midX, hostZ + Math.max(1, depth) - 1}; // SOUTH / front at z=max
        };
    }

    private static String normalize(String face) {
        if (face == null || face.isBlank()) return null;
        return face.trim().toUpperCase(Locale.ROOT);
    }

    /** Order: N=0, E=1, S=2, W=3 (clockwise from north). */
    private static int index(String face) {
        return switch (face) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> -1;
        };
    }

    private static String name(int idx) {
        return switch (Math.floorMod(idx, 4)) {
            case 0 -> NORTH;
            case 1 -> EAST;
            case 2 -> SOUTH;
            default -> WEST;
        };
    }
}
