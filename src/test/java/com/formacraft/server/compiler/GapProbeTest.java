package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.CourtyardRoofAudit;
import com.formacraft.common.llm.dto.TransitionalSatellitePlans;
import com.formacraft.common.llm.parser.LlmPlanParser;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

class GapProbeTest {
    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void oct19() throws Exception {
        CourtyardRoofAudit.clear();
        var json = Files.readString(Path.of(
                "python_backend/tests/fixtures/complex_build_retest/oct19_crash_1.normalized.json"));
        var plan = TransitionalSatellitePlans.ensureAllowIfAbsent(LlmPlanParser.parse(json));
        var out = ComponentPlanCompiler.compile(plan);
        System.out.println("GAP_OCT19 patches=" + out.size() + " gap=" + AssemblyCompileDiagnostics.get());
        System.out.println("CACHE_HOSTS=" + CourtyardRoofAudit.allCache().keySet());
        for (var e : CourtyardRoofAudit.allCache().entrySet()) {
            var d = e.getValue().domain();
            var r = e.getValue().eaveReport();
            System.out.println("HOST=" + e.getKey()
                    + " bands=" + (d == null || d.bands() == null ? 0 : d.bands().size())
                    + " openSky=" + (d == null ? 0 : d.openToSkyCells().size())
                    + " cover=" + (d == null ? 0 : d.unionCoverable().size())
                    + " skyCore=" + (r == null ? 0 : r.protectedSkyCore().size())
                    + " belt=" + (r == null ? 0 : r.allowedEaveBelt().size())
                    + " denied=" + (r != null && r.anyDenied()));
            if (d != null && d.bands() != null) {
                for (var b : d.bands()) {
                    System.out.println("  BAND rid=" + b.regionId() + " elev=" + b.elevationY()
                            + " sky=" + b.openToSkyCells().size()
                            + " cover=" + b.coverableCells().size());
                }
            }
        }
        System.out.println("AUDIT=" + CourtyardRoofAudit.lastRecords());
    }
}
