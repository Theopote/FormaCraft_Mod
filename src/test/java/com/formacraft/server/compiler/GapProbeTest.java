package com.formacraft.server.compiler;
import com.formacraft.common.llm.dto.TransitionalSatellitePlans;
import com.formacraft.common.llm.parser.LlmPlanParser;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import org.junit.jupiter.api.*;
import java.nio.file.*;
class GapProbeTest {
  @BeforeAll static void boot(){ MinecraftRegistryTestBootstrap.initialize(); }
  @Test void oct19() throws Exception {
    var json=Files.readString(Path.of("python_backend/tests/fixtures/complex_build_retest/oct19_crash_1.normalized.json"));
    var plan=TransitionalSatellitePlans.ensureAllowIfAbsent(LlmPlanParser.parse(json));
    var out=ComponentPlanCompiler.compile(plan);
    System.out.println("GAP_OCT19 patches="+out.size()+" gap="+AssemblyCompileDiagnostics.get());
  }
}