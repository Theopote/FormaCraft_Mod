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
    static List<BlockPatch> write(String name, List<BlockPatch> patches) {
        assertFalse(AssemblyCompileDiagnostics.hasGap(), () -> String.valueOf(AssemblyCompileDiagnostics.get()));
        assertFalse(patches.isEmpty(), name);
        Map<Long, BlockPatch> folded = new TreeMap<>();
        for (var p : patches) if (p != null) {
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            if (BlockPatch.PLACE.equals(p.action())) folded.put(key, p);
            else folded.remove(key);
        }
        Map<Long, String> acceptedWriters = new HashMap<>();
        for (var writer : RoofCompositionAudit.lastAcceptedByWriter().entrySet()) {
            for (var cell : writer.getValue().entrySet()) {
                var p = folded.get(cell.getKey());
                if (p != null && Objects.equals(p.targetBlock(), cell.getValue())) {
                    acceptedWriters.put(cell.getKey(), writer.getKey());
                }
            }
        }
        List<Map<String, Object>> all = new ArrayList<>();
        List<Map<String, Object>> roofs = new ArrayList<>();
        for (var entry : folded.entrySet()) {
            var p = entry.getValue();
            var source = p.source();
            String writer = acceptedWriters.get(entry.getKey());
            boolean roof = writer != null || (source != null && BuildingPartIndex.isRoofProvenance(source, ""));
            if (writer == null && source != null) writer = source.instance();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("x", p.dx()); row.put("y", p.dy()); row.put("z", p.dz());
            row.put("blockState", p.targetBlock()); row.put("writer", writer);
            row.put("source", source); row.put("roof", roof);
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
        try {
            Path dir = Path.of("build/reports/composite-roof-final");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(data));
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return patches;
    }
}
