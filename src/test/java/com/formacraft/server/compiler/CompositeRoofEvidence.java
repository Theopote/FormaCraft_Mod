package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.server.edit.BuildingPartIndex;
import com.google.gson.GsonBuilder;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Complete final folded production data. Writer evidence never comes from material names. */
final class CompositeRoofEvidence {
    private static String sourceFingerprint;
    private static String evidenceFingerprint;
    static String fingerprintEvidenceInputs() {
        if (evidenceFingerprint != null) return evidenceFingerprint;
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            var paths=new TreeSet<String>();
            for(String root:List.of("src/main/java","src/main/resources","src/test/java","src/test/resources","config","python_backend/eval/fixtures","python_backend/tests/fixtures")) {
                if (!Files.exists(Path.of(root))) continue;
                try(var files=Files.walk(Path.of(root))) {
                    files.filter(Files::isRegularFile).forEach(p -> paths.add(p.toString().replace('\\','/')));
                }
            }
            for(String file:List.of("build.gradle","settings.gradle","gradle.properties","gradle/wrapper/gradle-wrapper.properties"))
                if(Files.exists(Path.of(file))) paths.add(file);
            for(String file:paths) {
                digest.update(file.getBytes(java.nio.charset.StandardCharsets.UTF_8));digest.update((byte)0);
                digest.update(Files.readAllBytes(Path.of(file)));digest.update((byte)0);
            }
            return evidenceFingerprint=java.util.HexFormat.of().formatHex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException|IOException e) { throw new IllegalStateException(e); }
    }
    static String fingerprintSources() {
        if (sourceFingerprint != null) return sourceFingerprint;
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            try(var files=Files.walk(Path.of("src/main/java"))) {
                for(var p:files.filter(f->f.toString().endsWith(".java")).sorted().toList()) {
                    digest.update(p.toString().replace('\\','/').getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    digest.update(Files.readString(p).replace("\r\n","\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            return sourceFingerprint=java.util.HexFormat.of().formatHex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException|IOException e) { throw new IllegalStateException(e); }
    }
    static List<BlockPatch> write(String name, List<BlockPatch> patches) {
        return write(name,patches,Map.of());
    }
    /** Optional mathematical audit accompanies, never replaces, final production occupancy. */
    static List<BlockPatch> write(String name,List<BlockPatch> patches,Map<String,?> profileEvidence) {
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty(), name);
        Map<Long, BlockPatch> folded = new TreeMap<>();
        for (var p : patches) if (p != null) {
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            if (GeneratedSurfaceCapture.occupied(p)) folded.put(key, p);
            else folded.remove(key);
        }
        var terminal = RoofCompositionAudit.lastFinalState();
        assertNotNull(terminal, "enable final production evidence before compiling");
        Map<Long, String> acceptedWriters = new HashMap<>();
        var accepted = RoofCompositionAudit.lastAcceptedByWriter();
        for (var writer : accepted.entrySet()) for (var cell : writer.getValue().entrySet()) {
            var owner = terminal.ownership().get(cell.getKey());
            // Historical equal-state writes are not final ownership evidence.
            if (owner != null && owner.writerId().equals(writer.getKey())) {
                assertEquals(terminal.states().get(cell.getKey()),cell.getValue());
                acceptedWriters.put(cell.getKey(),writer.getKey());
            }
        }
        List<Map<String, Object>> all = new ArrayList<>();
        List<Map<String, Object>> roofs = new ArrayList<>();
        for (var entry : folded.entrySet()) {
            var p = entry.getValue();
            var source = p.source();
            assertEquals(p.targetBlock(),terminal.states().get(entry.getKey()));
            var owner = terminal.ownership().get(entry.getKey());
            String writer = owner == null ? null : owner.writerId();
            String writerType = terminal.writerTypes().get(entry.getKey());
            boolean roof = writerType != null && writerType.startsWith("ROOF");
            if (roof && accepted.containsKey(writer)) {
                assertEquals(writer,acceptedWriters.get(entry.getKey()),"final composed roof must have matching accepted ownership");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("x", p.dx()); row.put("y", p.dy()); row.put("z", p.dz());
            row.put("blockState", p.targetBlock()); row.put("writer", writer);
            row.put("source", source); row.put("roof", roof);
            row.put("semanticRole", owner == null ? null : owner.role());
            row.put("writerType",writerType); row.put("host",owner == null ? null : owner.hostId());
            all.add(row);
            if (roof) {
                assertNotNull(writer, "roof writer must be recorded by production");
                assertFalse(writer.isBlank());
                roofs.add(row);
            }
        }
        assertFalse(roofs.isEmpty(), name + " must contain actual roof writers");
        var data = new LinkedHashMap<String, Object>();
        data.put("case", name); data.put("coordinateFrame", "plan");
        data.put("rawPatchCount", patches.size()); data.put("finalVoxelCount", all.size());
        data.put("finalVoxels", all); data.put("roofVoxels", roofs);
        data.put("courtyardBindings", CourtyardRoofAudit.allCache());
        data.put("execution", RoofCompositionAudit.lastRecords());
        data.put("executionStrategies",RoofCompositionAudit.lastStrategies());
        data.put("wallExecution",LowerRoofToWallExecutor.lastProductionOutcomes());
        data.put("roofClipStages",RoofCompositionAudit.lastClipStages());
        data.put("roofSurfaces",terminal.surfaces());
        data.put("roofOpeningEvidence",terminal.roofOpenings());
        data.put("protectedSpaces",terminal.protection().spaces());
        data.put("executedInput",terminal.executedInput());
        if(!profileEvidence.isEmpty())data.put("profileEvidence",profileEvidence);
        data.put("evidenceSchemaVersion",2);
        data.put("sourceFingerprint",fingerprintSources());
        data.put("evidenceInputFingerprint",fingerprintEvidenceInputs());
        data.put("roleResolution","Final writer/semanticRole are authoritative; surface, fill, gable and ornament subroles remain unclassified where the producer supplies no subrole.");
        try {
            Path dir = Path.of("build/reports/composite-roof-final");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(data));
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return patches;
    }
}
