package com.formacraft.common.generation.component.impl;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.test.MinecraftRegistryTestBootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RoofGeneratorDoubleEaveTest {

    @BeforeAll
    static void bootstrap() {
        MinecraftRegistryTestBootstrap.initialize();
    }

    @Test
    void chineseChongYanFeatureTriggersDoubleEaveAndMidShelf() {
        Component roof = new Component(
                "ROOF",
                "hall",
                new Vec3i(0, 6, 0),
                new Dimensions(12, 12, 6),
                List.of("重檐", "flying_eaves"),
                Map.of(
                        "roof_type", "hip",
                        "material", "dark_oak_stairs",
                        "overhang", 1
                )
        );
        List<BlockPatch> patches = new RoofGenerator().generate(
                new SemanticComponent("ROOF", null, roof, "ASIAN"));
        assertFalse(patches.isEmpty());

        Set<Integer> ys = new HashSet<>();
        for (BlockPatch p : patches) {
            if (BlockPatch.PLACE.equals(p.action())) ys.add(p.dy());
        }
        assertTrue(ys.size() >= 3, "double eave should span multiple Y bands, ys=" + ys);

        // Mid-eave: inner rim slabs + outer lip (stairs family).
        long slabs = patches.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("slab"))
                .count();
        long stairs = patches.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("stairs"))
                .count();
        assertTrue(slabs >= 8, "mid-eave shelf should place slab cornice, slabs=" + slabs);
        assertTrue(stairs >= 8, "mid-eave outer lip should use stairs, stairs=" + stairs);
    }

    @Test
    void xieshanDoubleEaveKeepsInsetUpperTier() {
        Component roof = new Component(
                "ROOF",
                "nave",
                new Vec3i(0, 10, 0),
                new Dimensions(16, 12, 8),
                List.of("double_eave"),
                Map.of(
                        "roof_type", "xieshan",
                        "material", "stone_brick_stairs",
                        "overhang", 1
                )
        );
        List<BlockPatch> patches = new RoofGenerator().generate(new SemanticComponent("ROOF", null, roof));
        assertFalse(patches.isEmpty());
        int minX = patches.stream().mapToInt(BlockPatch::dx).min().orElse(0);
        int maxX = patches.stream().mapToInt(BlockPatch::dx).max().orElse(0);
        int minZ = patches.stream().mapToInt(BlockPatch::dz).min().orElse(0);
        int maxZ = patches.stream().mapToInt(BlockPatch::dz).max().orElse(0);
        assertTrue(maxX - minX + 1 >= 16, "lower eave span");
        assertTrue(maxZ - minZ + 1 >= 12, "lower eave depth");

        long slabs = patches.stream()
                .filter(p -> p.targetBlock() != null && p.targetBlock().contains("slab"))
                .count();
        assertTrue(slabs >= 8, "xieshan double eave mid-shelf, slabs=" + slabs);
        assertTrue(patches.stream().mapToInt(BlockPatch::dy).distinct().count() >= 3);
    }

    @Test
    void lowerEaveStopsAtUpperRimWithoutBuriedRoof() {
        for (String type : List.of("hip","xieshan","gable","xuanshan")) {
            var roof = new Component("ROOF","hall",new Vec3i(-7,6,13),new Dimensions(20,16,8),
                    List.of("double_eave"),Map.of("roof_type",type,"overhang",0,"material","stone_brick_stairs"));
            var patches = new RoofGenerator().generate(new SemanticComponent("ROOF",null,roof,"ASIAN"));
            Set<String> cells = new HashSet<>();
            for (var p : patches) {
                if (!BlockPatch.PLACE.equals(p.action())) continue;
                int x=p.dx()+7, z=p.dz()-13;
                int inset=Math.min(Math.min(x,19-x),Math.min(z,15-z));
                assertFalse(inset>4 && p.dy()<10,type+" hidden roof "+p);
                assertFalse(inset<4 && p.dy()>=10,type+" protruding lower roof "+p);
                cells.add(x+","+p.dy()+","+z);
            }
            for (int x=0;x<20;x++) for (int z=0;z<16;z++) {
                int inset=Math.min(Math.min(x,19-x),Math.min(z,15-z));
                if (inset==3 || inset==4) assertTrue(cells.contains(x+",9,"+z),type);
                if (inset==4) assertTrue(cells.contains(x+",10,"+z),type+" unsupported upper rim");
            }
        }
    }

    @Test
    void compactDoubleEavesKeepAnExecutableUpperTier() {
        for (int span=5;span<=10;span++) for (String type : List.of("hip","xieshan","gable")) {
            var roof = new Component("ROOF","hall",new Vec3i(0,4,0),new Dimensions(span,11,5),
                    List.of(),Map.of("roof_type",type,"double_eave",true,"overhang",0,
                            "material","stone_brick_stairs"));
            var patches = new RoofGenerator().generate(new SemanticComponent("ROOF",null,roof));
            assertTrue(patches.stream().anyMatch(p -> p.dy()==4));
            assertTrue(patches.stream().anyMatch(p -> p.dy()>=8));
            assertTrue(patches.stream().anyMatch(p -> p.dy()==6 && p.targetBlock().contains("_slab")
                    && p.targetBlock().contains("type=top")));
        }
    }

    @Test
    void insufficientDoubleEaveEnvelopeFailsBeforeTierGeneration() {
        for (var dims : List.of(new Dimensions(4,12,6),new Dimensions(12,12,2))) {
            var roof = new Component("ROOF","hall",new Vec3i(0,6,0),dims,List.of(),
                    Map.of("roof_type","hip","double_eave",true,"overhang",0,"roof_height",dims.height()));
            var error = assertThrows(IllegalArgumentException.class,
                    () -> new RoofGenerator().generate(new SemanticComponent("ROOF",null,roof)));
            assertTrue(error.getMessage().contains("double eaves"),error.getMessage());
        }
    }
}
