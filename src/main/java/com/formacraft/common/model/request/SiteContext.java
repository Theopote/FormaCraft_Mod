package com.formacraft.common.model.request;

import java.util.List;
import java.util.Map;

/** Server observations only. X/Z and first-air heights in grids are offsets from origin. */
public record SiteContext(int schemaVersion, int[] origin, String dimension, Grid inner, Grid outer,
                          Map<String,Integer> biomes, List<int[]> structures, String snapshotHash,
                          List<String> warnings) {
    public record Grid(int minX, int minZ, int maxX, int maxZ, int step, double coverage,
                       Integer[][] groundRelY, String[] surfaceClass,
                       Map<Integer,Integer> waterBedRelY, Map<Integer,Integer> obstacleTopRelY) {}
}
