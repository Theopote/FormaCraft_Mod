package com.formacraft.server.compiler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.formacraft.common.llm.dto.CapabilityGap;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.terrain.TerrainStrategySampler;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.asset.ComponentLibrarySnapshot;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.util.math.BlockPos;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/**
 * Minimal headless Java production compiler bridge for Phase 02.4.3-E.1.1 (Task 1).
 *
 * <p>Compiles a Canonical Building Plan JSON via the real {@link ComponentPlanCompiler}
 * under an immutable {@link ComponentLibrarySnapshot} and emits real geometry &amp;
 * diagnostic facts as JSON. Never re-implements building geometry in Python.
 */
public final class HeadlessPlanCompileCli {
    public HeadlessPlanCompileCli() {}

    @org.junit.jupiter.api.Test
    void compileFromSystemProperties() throws Exception {
        String planPath = System.getProperty("formacraft.headless.planFile", "");
        String outPath = System.getProperty("formacraft.headless.outFile", "");
        if (planPath == null || planPath.isBlank()) {
            return; // No-op when executed inside broad ./gradlew test scans
        }
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        ObjectMapper mapper = new ObjectMapper();
        String rawJson = Files.readString(Path.of(planPath), StandardCharsets.UTF_8);
        LlmPlan plan = mapper.readValue(rawJson, LlmPlan.class);
        Map<String, Object> result = compilePlanToSummary(plan, ComponentLibrarySnapshot.fromBuiltinAssetLibrary());
        String outJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result);
        if (outPath != null && !outPath.isBlank()) {
            Path p = Path.of(outPath);
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, outJson + "\n", StandardCharsets.UTF_8);
        } else {
            System.out.println(outJson);
        }
    }

    public static void main(String[] args) throws Exception {
        String planPath = null;
        String outPath = null;
        for (int i = 0; i < args.length; i++) {
            if ("--plan".equals(args[i]) && i + 1 < args.length) {
                planPath = args[++i];
            } else if ("--out".equals(args[i]) && i + 1 < args.length) {
                outPath = args[++i];
            }
        }
        if (planPath == null || planPath.isBlank()) {
            System.err.println("Usage: HeadlessPlanCompileCli --plan <plan.json> [--out <result.json>]");
            System.exit(2);
            return;
        }

        SharedConstants.createGameVersion();
        Bootstrap.initialize();

        ObjectMapper mapper = new ObjectMapper();
        String rawJson = Files.readString(Path.of(planPath), StandardCharsets.UTF_8);
        LlmPlan plan = mapper.readValue(rawJson, LlmPlan.class);

        Map<String, Object> result = compilePlanToSummary(plan, ComponentLibrarySnapshot.fromBuiltinAssetLibrary());
        String outJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result);
        if (outPath != null && !outPath.isBlank()) {
            Path p = Path.of(outPath);
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, outJson + "\n", StandardCharsets.UTF_8);
        } else {
            System.out.println(outJson);
        }
    }

    public static Map<String, Object> compilePlanToSummary(LlmPlan plan, ComponentLibrarySnapshot snapshot) throws Exception {
        ComponentLibrarySnapshot snap = snapshot != null ? snapshot : ComponentLibrarySnapshot.fromBuiltinAssetLibrary();
        AssemblyCompileDiagnostics.clear();
        ComponentPlanCompiler.Compilation compilation;
        CapabilityGap gap;
        List<String> softWarnings;
        try {
            compilation = ComponentPlanCompiler.withLibrarySnapshot(snap, () ->
                    ComponentPlanCompiler.compileWithCirculation(
                            plan, BlockPos.ORIGIN, null, new TerrainStrategySampler(), false));
            gap = AssemblyCompileDiagnostics.get();
            softWarnings = AssemblyCompileDiagnostics.softWarnings().stream()
                    .map(Object::toString).toList();
        } finally {
            AssemblyCompileDiagnostics.clear();
        }

        List<BlockPatch> patches = compilation == null || compilation.patches() == null
                ? List.of() : compilation.patches();
        Map<String, String> finalCells = new TreeMap<>();
        for (BlockPatch bp : patches) {
            if (bp == null) continue;
            String key = bp.dx() + "," + bp.dy() + "," + bp.dz();
            if (BlockPatch.REMOVE.equalsIgnoreCase(bp.action())) {
                finalCells.remove(key);
            } else if ((BlockPatch.PLACE.equalsIgnoreCase(bp.action()) || BlockPatch.REPLACE.equalsIgnoreCase(bp.action()))
                    && bp.targetBlock() != null) {
                String blk = bp.targetBlock();
                if (blk.equals("minecraft:air") || blk.equals("minecraft:cave_air") || blk.equals("minecraft:void_air")) {
                    finalCells.remove(key);
                } else {
                    finalCells.put(key, blk);
                }
            }
        }

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        Map<String, Integer> blockCounts = new TreeMap<>();
        boolean hasGlass = false;
        boolean hasStairs = false;
        boolean hasRailing = false;
        boolean hasWood = false;

        for (var e : finalCells.entrySet()) {
            String[] parts = e.getKey().split(",");
            int x = Integer.parseInt(parts[0]);
            int y = Integer.parseInt(parts[1]);
            int z = Integer.parseInt(parts[2]);
            if (x < minX) minX = x; if (x > maxX) maxX = x;
            if (y < minY) minY = y; if (y > maxY) maxY = y;
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
            String baseBlock = e.getValue().contains("[") ? e.getValue().substring(0, e.getValue().indexOf('[')) : e.getValue();
            blockCounts.merge(baseBlock, 1, Integer::sum);
            if (baseBlock.contains("glass")) hasGlass = true;
            if (baseBlock.contains("stairs")) hasStairs = true;
            if (baseBlock.contains("fence") || baseBlock.contains("wall") || baseBlock.contains("pane") || baseBlock.contains("iron_bars")) {
                hasRailing = true;
            }
            if (baseBlock.contains("planks") || baseBlock.contains("log") || baseBlock.contains("wood")) {
                hasWood = true;
            }
        }

        Map<String, Object> bounds = new LinkedHashMap<>();
        if (!finalCells.isEmpty()) {
            bounds.put("minX", minX); bounds.put("maxX", maxX);
            bounds.put("minY", minY); bounds.put("maxY", maxY);
            bounds.put("minZ", minZ); bounds.put("maxZ", maxZ);
            bounds.put("width", maxX - minX + 1);
            bounds.put("height", maxY - minY + 1);
            bounds.put("depth", maxZ - minZ + 1);
        }

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (var e : finalCells.entrySet()) {
            md.update((e.getKey() + "=" + e.getValue() + "\n").getBytes(StandardCharsets.UTF_8));
        }
        String digest = HexFormat.of().formatHex(md.digest());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("compiled", gap == null && !finalCells.isEmpty());
        out.put("patch_count", patches.size());
        out.put("voxel_count", finalCells.size());
        out.put("bounds", bounds);
        out.put("has_glass", hasGlass);
        out.put("has_stairs", hasStairs);
        out.put("has_railing", hasRailing);
        out.put("has_wood", hasWood);
        out.put("block_counts", blockCounts);
        out.put("snapshot_fingerprint", snap.catalogFingerprint());
        out.put("patch_digest", digest);
        out.put("soft_warnings", softWarnings);
        if (gap != null) {
            Map<String, Object> gMap = new LinkedHashMap<>();
            gMap.put("code", gap.code());
            gMap.put("message", gap.message());
            gMap.put("path", gap.path());
            gMap.put("suggestions", gap.suggestions());
            gMap.put("details", gap.details());
            out.put("capability_gap", gMap);
        } else {
            out.put("capability_gap", null);
        }
        return out;
    }
}
