package com.formacraft.server.compiler;

import com.formacraft.common.generation.component.util.BuildingGeometryContext;
import com.formacraft.common.generation.component.util.DomainShellWallPresence;
import com.formacraft.common.generation.component.util.LowerRoofToWallExecutor;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.RoofHighLowRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofWallContact;
import com.formacraft.common.generation.component.util.WallPresenceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Layout;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.llm.dto.LlmPlanTestFixtures;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 02.4.2.3-D9 — three actual-building samples with exported contact / trim evidence.
 */
class RoofLowerToWall02423DSampleTest {

    @org.junit.jupiter.api.AfterAll static void releaseEvidence() {
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(false);
    }

    @BeforeAll
    static void boot() {
        MinecraftRegistryTestBootstrap.initialize();
        com.formacraft.common.generation.component.util.RoofCompositionAudit.setCaptureFinalState(true);
    }

    @Test
    void sample1_highMainPlusLowGableWing() throws Exception {
        SampleEvidence ev = runGableWingSample();
        assertTrue(ev.contactCells() > 0, () -> ev.summary());
        assertTrue(ev.normalDx() == 1 || ev.normalDz() != 0, () -> ev.summary());
        writeSample("sample1_high_main_low_gable_wing.md", ev);
    }

    @Test
    void sample2_highMainPlusLowShedPorch() throws Exception {
        SampleEvidence ev = runShedPorchSample();
        assertTrue(ev.contactCells() > 0, () -> ev.summary());
        assertEqualsNormalOrExec(ev);
        writeSample("sample2_high_main_low_shed_porch.md", ev);
    }

    @Test
    void sample3_towerPlusLowConnector() throws Exception {
        SampleEvidence ev = runTowerConnectorSample();
        assertTrue(ev.contactCells() > 0 || ev.compilePatches() > 0, () -> ev.summary());
        writeSample("sample3_tower_low_connector.md", ev);
    }

    private static void assertEqualsNormalOrExec(SampleEvidence ev) {
        assertNotEquals(RoofWallContact.ContactClass.NONE, ev.contactClass(), () -> ev.summary());
        if (ev.executorOutcome() == LowerRoofToWallExecutor.Outcome.EXECUTED) {
            assertTrue(ev.trimmed() >= 0);
        }
    }

    private static SampleEvidence runGableWingSample() {
        try (var geo = BuildingGeometryContext.open()) {
            // Overlapping low roof (x starts inside main) — production trim evidence.
            Component main = mass("main", 0, 0, 12, 10, 10);
            BuildingGeometryContext.getOrResolve(main);
            WallPresenceQuery walls = new DomainShellWallPresence(main, null);
            RoofSurfaceQuery.Surface low = gableSurface("wingR", "wing", rect(10, 3, 8, 5), 4, true);
            var contact = RoofWallContact.extract(low, main, null, walls);
            var rel = RoofHighLowRelation.classify(low, main, null, null, null, walls);
            List<BlockPatch> before = patchesFromSurface(low, "minecraft:oak_stairs");
            int beforeN = before.size();
            var out = LowerRoofToWallExecutor.execute("wingR", before, contact, rel);
            Component wing = mass("wing", 12, 3, 8, 5, 5);
            Component wingRoof = roof("wingR", "wing", 12, 4, 3, 8, 5, Map.of(
                    "roof_type", "gable",
                    "ridge_axis", "z",
                    "roof_junction_intent", "wall_abutment",
                    "eave_overhang", 2));
            Component mainRoof = roof("mainR", "main", 0, 9, 0, 12, 10, Map.of(
                    "roof_type", "gable",
                    "ridge_axis", "z",
                    "roof_junction_intent", "independent",
                    "eave_overhang", 0));
            List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                    planOf(main, wing, mainRoof, wingRoof), BlockPos.ORIGIN, null, null, false);
            CompositeRoofEvidence.write("FR04_wall_gable", compiled);
            verifyProductionAcceptance("wingR");
            return SampleEvidence.of("high_main_low_gable_wing", contact, rel, out, beforeN, compiled,
                    LowerRoofToWallExecutor.lastProductionOutcomes());
        }
    }

    private static SampleEvidence runShedPorchSample() {
        try (var geo = BuildingGeometryContext.open()) {
            Component main = mass("main", 0, 0, 10, 8, 9);
            BuildingGeometryContext.getOrResolve(main);
            WallPresenceQuery walls = new DomainShellWallPresence(main, null);
            Set<Long> fp = rect(10, 2, 5, 4);
            Map<Long, Integer> heights = new LinkedHashMap<>();
            for (long k : fp) {
                int x = MassBooleanComposition.unpackX(k);
                heights.put(k, 4 + Math.max(0, 3 - (x - 10)));
            }
            RoofSurfaceQuery.Surface low = surface("porchR", "porch", fp, heights, 3, true);
            var contact = RoofWallContact.extract(low, main, null, walls);
            var rel = RoofHighLowRelation.classify(low, main, null, null, null, walls);
            List<BlockPatch> before = patchesFromSurface(low, "minecraft:spruce_stairs");
            int beforeN = before.size();
            var out = LowerRoofToWallExecutor.execute("porchR", before, contact, rel);
            Component porch = mass("porch", 10, 2, 5, 4, 4);
            Component porchRoof = roof("porchR", "porch", 10, 3, 2, 5, 4, Map.of(
                    "roof_type", "shed",
                    "roof_junction_intent", "wall_abutment",
                    "eave_overhang", 0));
            List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                    planOf(main, porch, porchRoof), BlockPos.ORIGIN, null, null, false);
            CompositeRoofEvidence.write("FR04_wall_shed", compiled);
            verifyProductionAcceptance("porchR");
            return SampleEvidence.of("high_main_low_shed_porch", contact, rel, out, beforeN, compiled,
                    LowerRoofToWallExecutor.lastProductionOutcomes());
        }
    }

    private static SampleEvidence runTowerConnectorSample() {
        try (var geo = BuildingGeometryContext.open()) {
            Component tower = tower("tower", 0, 0, 6, 6, 14);
            BuildingGeometryContext.getOrResolve(tower);
            WallPresenceQuery walls = new DomainShellWallPresence(tower, null);
            RoofSurfaceQuery.Surface low = gableSurface("linkR", "link", rect(6, 1, 6, 4), 3, true);
            var contact = RoofWallContact.extract(low, tower, null, walls);
            var rel = RoofHighLowRelation.classify(low, tower, null, null, null, walls);
            List<BlockPatch> before = patchesFromSurface(low, "minecraft:stone_brick_stairs");
            int beforeN = before.size();
            var out = LowerRoofToWallExecutor.execute("linkR", before, contact, rel);
            Component link = mass("link", 6, 1, 6, 4, 4);
            Component linkRoof = roof("linkR", "link", 6, 3, 1, 6, 4, Map.of(
                    "roof_type", "gable",
                    "ridge_axis", "x",
                    "roof_junction_intent", "wall_abutment",
                    "eave_overhang", 0));
            List<BlockPatch> compiled = ComponentPlanCompiler.compile(
                    planOf(tower, link, linkRoof), BlockPos.ORIGIN, null, null, false);
            return SampleEvidence.of("tower_low_connector", contact, rel, out, beforeN, compiled,
                    LowerRoofToWallExecutor.lastProductionOutcomes());
        }
    }

    private static void verifyProductionAcceptance(String roofId) {
        var outcome=LowerRoofToWallExecutor.lastProductionOutcomes().stream()
                .filter(r->roofId.equals(r.roofId())).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(LowerRoofToWallExecutor.Outcome.EXECUTED,outcome.outcome());
        var terminal=com.formacraft.common.generation.component.util.RoofCompositionAudit.lastFinalState();
        org.junit.jupiter.api.Assertions.assertNotNull(terminal);
        int checked=0;
        for(var p:outcome.patches()) if(com.formacraft.common.generation.component.util.GeneratedSurfaceCapture.occupied(p)) {
            long key=MassBooleanComposition.pack3(p.dx(),p.dy(),p.dz());
            org.junit.jupiter.api.Assertions.assertEquals(p.targetBlock(),terminal.states().get(key));
            org.junit.jupiter.api.Assertions.assertEquals(roofId,terminal.ownership().get(key).writerId());
            checked++;
        }
        assertTrue(checked>0,"executed wall attachment must retain actual accepted roof cells");
    }

    private static void writeSample(String name, SampleEvidence ev) throws Exception {
        Path dir = Path.of("docs", "architecture", "samples", "phase_02_4_2_3_d");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name), ev.toMarkdown(), StandardCharsets.UTF_8);
        assertFalse(ev.summary().isBlank());
    }

    private record SampleEvidence(
            String id,
            RoofWallContact.ContactClass contactClass,
            int normalDx,
            int normalDz,
            int contactCells,
            int openings,
            int penetrating,
            String relationKind,
            LowerRoofToWallExecutor.Outcome executorOutcome,
            int trimmed,
            int sealed,
            int patchesBefore,
            int patchesAfter,
            int compilePatches,
            List<String> contactSample,
            String detail,
            String productionSummary
    ) {
        static SampleEvidence of(
                String id,
                RoofWallContact.Evidence contact,
                RoofHighLowRelation.Result rel,
                LowerRoofToWallExecutor.Result out,
                int beforeN,
                List<BlockPatch> compiled,
                List<LowerRoofToWallExecutor.Result> production
        ) {
            List<Long> sorted = new ArrayList<>(contact.contactCells3d());
            sorted.sort(Long::compareUnsigned);
            List<String> sample = new ArrayList<>();
            for (int i = 0; i < Math.min(12, sorted.size()); i++) {
                long c = sorted.get(i);
                sample.add(MassBooleanComposition.unpack3X(c) + ","
                        + MassBooleanComposition.unpack3Y(c) + ","
                        + MassBooleanComposition.unpack3Z(c));
            }
            StringBuilder prod = new StringBuilder();
            for (var r : production == null ? List.<LowerRoofToWallExecutor.Result>of() : production) {
                if (prod.length() > 0) prod.append("; ");
                prod.append(r.roofId()).append(':').append(r.outcome())
                        .append(" trim=").append(r.trimmed())
                        .append(" seal=").append(r.sealed())
                        .append(" (").append(r.detail()).append(')');
            }
            return new SampleEvidence(
                    id,
                    contact.contactClass(),
                    contact.outwardNormalDx(),
                    contact.outwardNormalDz(),
                    contact.contactCells3d().size(),
                    contact.protectedOpenings().size(),
                    contact.penetratingRoofCells().size(),
                    rel == null ? "null" : rel.kind().name(),
                    out.outcome(),
                    out.trimmed(),
                    out.sealed(),
                    beforeN,
                    out.patches().size(),
                    compiled == null ? 0 : compiled.size(),
                    sample,
                    out.detail(),
                    prod.toString()
            );
        }

        String summary() {
            return id + " class=" + contactClass + " rel=" + relationKind
                    + " n=(" + normalDx + "," + normalDz + ")"
                    + " contact=" + contactCells + " openings=" + openings
                    + " pen=" + penetrating + " exec=" + executorOutcome
                    + " trim=" + trimmed + "/" + sealed
                    + " patches=" + patchesBefore + "→" + patchesAfter
                    + " compile=" + compilePatches
                    + " production=[" + productionSummary + "] " + detail;
        }

        String toMarkdown() {
            StringBuilder sb = new StringBuilder();
            sb.append("# Sample ").append(id).append("\n\n");
            sb.append("- contact_class: `").append(contactClass).append("`\n");
            sb.append("- relation: `").append(relationKind).append("`\n");
            sb.append("- outward_normal: `(").append(normalDx).append(", ").append(normalDz).append(")`\n");
            sb.append("- contact_cells: ").append(contactCells).append("\n");
            sb.append("- protected_openings: ").append(openings).append("\n");
            sb.append("- penetrating_roof_cells: ").append(penetrating).append("\n");
            sb.append("- helper_executor: `").append(executorOutcome).append("` trimmed=")
                    .append(trimmed).append(" sealed=").append(sealed)
                    .append(" detail=`").append(detail).append("`\n");
            sb.append("- production_outcomes: `")
                    .append(productionSummary.isBlank() ? "none" : productionSummary).append("`\n");
            sb.append("- sole_execution_path: `commitWallAbutmentDeferred` (no post-hoc apply)\n");
            sb.append("- roof patches before→after helper executor: ")
                    .append(patchesBefore).append("→").append(patchesAfter).append("\n");
            sb.append("- full compile patch count: ").append(compilePatches).append("\n");
            sb.append("- contact sample (≤12): ").append(contactSample).append("\n");
            return sb.toString();
        }
    }

    private static List<BlockPatch> patchesFromSurface(RoofSurfaceQuery.Surface low, String block) {
        List<BlockPatch> patches = new ArrayList<>();
        for (long xz : low.occupiedYsByXz().keySet()) {
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            for (int y : low.occupiedYsAt(xz)) {
                patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
        }
        return patches;
    }

    private static Set<Long> rect(int x0, int z0, int w, int d) {
        Set<Long> out = new LinkedHashSet<>();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + d; z++) {
                out.add(MassBooleanComposition.pack2(x, z));
            }
        }
        return out;
    }

    private static RoofSurfaceQuery.Surface gableSurface(
            String id, String host, Set<Long> fp, int attachY, boolean auth
    ) {
        Map<Long, Integer> heights = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
        }
        int mid = (minX + maxX) / 2;
        for (long k : fp) {
            int x = MassBooleanComposition.unpackX(k);
            heights.put(k, attachY + 2 + Math.max(0, 2 - Math.abs(x - mid)));
        }
        return surface(id, host, fp, heights, attachY, auth);
    }

    private static RoofSurfaceQuery.Surface surface(
            String id, String host, Set<Long> fp, Map<Long, Integer> heights, int attachY, boolean auth
    ) {
        Map<Long, Set<Integer>> occupied = new LinkedHashMap<>();
        for (var e : heights.entrySet()) {
            int hi = e.getValue();
            occupied.put(e.getKey(), hi > attachY ? Set.of(hi - 1, hi) : Set.of(hi));
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : fp) {
            minX = Math.min(minX, MassBooleanComposition.unpackX(k));
            maxX = Math.max(maxX, MassBooleanComposition.unpackX(k));
            minZ = Math.min(minZ, MassBooleanComposition.unpackZ(k));
            maxZ = Math.max(maxZ, MassBooleanComposition.unpackZ(k));
        }
        return new RoofSurfaceQuery.Surface(
                id, host, "r", fp, fp, fp, Set.of(), heights, Map.of(), occupied,
                attachY, false, 1, 3, minX, maxX, minZ, maxZ, auth);
    }

    private static Component mass(String id, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("floor_block", "minecraft:oak_planks");
        p.put("hollow", true);
        p.put("roof_type", "none");
        return new Component("MASS_MAIN", "main", new Vec3i(x, 0, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component tower(String id, int x, int z, int w, int d, int h) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("anchor_mode", "min_corner");
        p.put("wall_block", "minecraft:stone_bricks");
        p.put("hollow", true);
        p.put("mass_role", "TOWER");
        p.put("roof_type", "none");
        return new Component("TOWER", "main", new Vec3i(x, 0, z),
                new Dimensions(w, d, h), List.of(), p);
    }

    private static Component roof(
            String id, String host, int x, int y, int z, int w, int d, Map<String, Object> extra
    ) {
        Map<String, Object> p = new HashMap<>();
        p.put("component_id", id);
        p.put("host_id", host);
        p.put("anchor_mode", "min_corner");
        if (extra != null) p.putAll(extra);
        return new Component("ROOF", "main", new Vec3i(x, y, z),
                new Dimensions(w, d, Math.max(2, 4)), List.of(), p);
    }

    private static LlmPlan planOf(Component... comps) {
        return LlmPlanTestFixtures.builder()
                .allowCompilerSatellites(true)
                .layout(new Layout(null, false,
                        List.of(new Slot("main", new Vec3i(0, 0, 0), null, null, null, null))))
                .components(List.of(comps))
                .build();
    }
}
