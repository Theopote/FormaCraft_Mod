package com.formacraft.server.compiler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.typology.TypologyParamResolver;
import com.formacraft.common.typology.TypologyPatchBridge;
import com.formacraft.server.generation.typology.builder.CourtyardCompoundBuilder;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChineseCourtyardPlanTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    private static final String PLAN = """
        {"component_type":"STRUCTURE","dimensions":{"width":48,"depth":85,"height":18},
         "features":["typology:courtyard_compound"],
         "params":{"typology_id":"courtyard_compound","reference_landmark":"mingqing_courtyard",
          "courtyardCount":2,"includeGallery":true,"includeScreenWall":true,"includeHangingGate":true,
          "rooms":{"main_hall":{"facadeBays":5,"plinthHeight":2,"stair_block":"minecraft:andesite_stairs",
          "bracket_stair_block":"minecraft:oak_stairs","threshold_block":"minecraft:birch_planks",
          "panel_block":"minecraft:lime_terracotta","pillar_base_block":"minecraft:polished_diorite",
          "apron_block":"minecraft:granite","plinth_edge_block":"minecraft:bricks"}}}}
        """;

    @Test void componentDimensionsReachFinalRelativeWritesWithNestedRoomDetails() throws Exception {
        var component = new ObjectMapper().readValue(PLAN,Component.class);
        var params = TypologyParamResolver.merge("courtyard_compound",component);
        assertTrue(TypologyParamResolver.isPlanAuthored(params,"width"));
        assertTrue(TypologyParamResolver.isPlanAuthored(params,"depth"));
        var spec = new BuildingSpec();
        spec.setExtra(params);
        assertArrayEquals(new int[]{48,85},CourtyardCompoundBuilder.resolvedDimensions(spec));
        var origin = new BlockPos(-130,71,275);
        var structure = CourtyardCompoundBuilder.generate(params,origin,null,null);
        var cells = new HashMap<BlockPos,String>();
        for(var patch:TypologyPatchBridge.toBlockPatches(structure,origin)) {
            var pos = new BlockPos(patch.dx(),patch.dy(),patch.dz());
            assertNull(cells.put(pos,patch.targetBlock()));
            assertTrue(patch.dx()>=-24 && patch.dx()<24 && Math.abs(patch.dz())<=42);
        }
        assertNotNull(cells.get(new BlockPos(0,1,-42)));
        assertNotNull(cells.get(new BlockPos(23,1,0)));
        for(String material:new String[]{"birch_planks","lime_terracotta","polished_diorite","granite","bricks"})
            assertTrue(cells.containsValue("minecraft:"+material),material);
        assertEquals(4,cells.values().stream().filter(v->v.startsWith("minecraft:andesite_stairs[")
                && v.contains("facing=north")).count());
        assertTrue(cells.values().stream().anyMatch(v->v.startsWith("minecraft:oak_stairs[") && v.contains("half=top")));
    }

    @Test void componentParamsOverrideEachDimensionIndependently() throws Exception {
        var component=new ObjectMapper().readValue(PLAN,Component.class);
        var params=new HashMap<>(component.params());
        params.put("width",56);
        var explicit=new Component("STRUCTURE",null,null,component.dimensions(),component.features(),params);
        var merged=TypologyParamResolver.merge("courtyard_compound",explicit);
        assertEquals(56,merged.get("width"));
        assertEquals(85,merged.get("depth"));
        assertEquals(component.params().get("rooms"),merged.get("rooms"));
    }

    @Test void sharedBackendExamplesAgreeWithActualCourtyardGeneration() throws Exception {
        var mapper = new ObjectMapper();
        try (var input = getClass().getResourceAsStream("/courtyard-feasibility.json")) {
            assertNotNull(input);
            for (var example : mapper.readTree(input)) {
                Map<String,Object> params = mapper.convertValue(example.get("params"),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>() {});
                var origin = new BlockPos(-97,64,126);
                if (example.get("fits").asBoolean()) {
                    assertFalse(CourtyardCompoundBuilder.generate(params,origin,null,null).getBlocks().isEmpty(),params.toString());
                } else {
                    assertThrows(IllegalArgumentException.class,
                            () -> CourtyardCompoundBuilder.generate(params,origin,null,null),params.toString());
                }
            }
        }
    }
}
