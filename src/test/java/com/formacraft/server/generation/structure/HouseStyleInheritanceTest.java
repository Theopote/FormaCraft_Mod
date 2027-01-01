package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.*;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.style.StyleGenomeRegistry;
import com.formacraft.common.style.profile.StyleProfileRegistry;
import net.minecraft.block.*;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseStyleInheritanceTest {
    @BeforeAll static void bootstrap() { com.formacraft.test.MinecraftRegistryTestBootstrap.initialize(); }

    private BuildingSpec house(BuildingStyle style) {
        var spec = new BuildingSpec();
        spec.setStyle(style);
        spec.setFootprint(new Footprint(17,13));
        spec.setFeatures(new Features());
        spec.setFloors(2);
        spec.setHeight(10);
        spec.setExtra(new HashMap<>(Map.of("anchorMode","corner")));
        return spec;
    }

    private Map<BlockPos,BlockState> build(BuildingSpec spec) {
        var grid = new HashMap<BlockPos,BlockState>();
        new HouseGenerator().generate(spec,BlockPos.ORIGIN,null).getBlocks()
                .forEach(c -> grid.put(c.getPos(),c.getTargetState()));
        return grid;
    }

    @Test void missingOptionsInheritStyleAndSurviveRoundTrip() {
        for (var style : BuildingStyle.values()) {
            var spec = house(style);
            var genome = StyleGenomeRegistry.forStyle(style);
            var profile = StyleProfileRegistry.resolve(spec);
            spec.setMaterials(new Materials());
            spec.getMaterials().setFloor("minecraft:gold_block");
            var copy = JsonUtil.fromJson(JsonUtil.toJson(spec),BuildingSpec.class);
            assertFalse(copy.getStyleOptions().hasRoofType());
            assertFalse(copy.getMaterials().hasWall());
            assertTrue(copy.getMaterials().hasFloor());
            assertEquals(genome.params.roofType,HouseStyleOptionsResolver.resolveRoofType(copy,genome,profile,style));
            assertEquals(genome.params.doorStyle,HouseStyleOptionsResolver.resolveDoorStyle(copy,genome));
            assertEquals(genome.params.wallPattern,HouseStyleOptionsResolver.resolveWallPattern(copy,genome));
            var grid = build(copy);
            assertTrue(grid.get(new BlockPos(8,0,6)).isOf(Blocks.GOLD_BLOCK),style.name());
            if (style==BuildingStyle.MEDIEVAL)
                assertTrue(grid.values().stream().anyMatch(v -> v.isOf(Blocks.IRON_BARS)));
            if (style==BuildingStyle.ASIAN || style==BuildingStyle.RUSTIC)
                assertTrue(grid.values().stream().anyMatch(v -> v.getBlock() instanceof FenceBlock));
            if (style==BuildingStyle.RUSTIC || style==BuildingStyle.MEDIEVAL || style==BuildingStyle.ASIAN)
                assertTrue(grid.keySet().stream().anyMatch(p -> p.getY()>=14 && !grid.get(p).isAir()),style.name());
        }
    }

    @Test void explicitDefaultsAndZeroWindowsWin() {
        var spec = house(BuildingStyle.ASIAN);
        var options = spec.getStyleOptions();
        options.setRoofType("flat");
        options.setDoorStyle("single");
        options.setWindowRatio(0);
        var materials = new Materials();
        materials.setWindow("minecraft:magenta_stained_glass");
        spec.setMaterials(materials);
        var copy = JsonUtil.fromJson(JsonUtil.toJson(spec),BuildingSpec.class);
        assertTrue(copy.getStyleOptions().hasRoofType());
        assertEquals("flat",HouseStyleOptionsResolver.resolveRoofType(copy,StyleGenomeRegistry.forStyle(copy.getStyle()),
                StyleProfileRegistry.resolve(copy),copy.getStyle()));
        var grid = build(copy);
        assertFalse(grid.values().stream().anyMatch(v -> v.isOf(Blocks.MAGENTA_STAINED_GLASS)));
        assertFalse(grid.keySet().stream().anyMatch(p -> p.getY()>=14 && !grid.get(p).isAir()));
        copy.getStyleOptions().setWindowRatio(0.6);
        var glazed = build(copy);
        assertTrue(glazed.values().stream().anyMatch(v -> v.isOf(Blocks.MAGENTA_STAINED_GLASS)));
    }

    @Test void namedResidentialProfilesOverrideBaseStyle() {
        var spec = house(BuildingStyle.MODERN);
        spec.getExtra().put("styleProfileId","georgian_brick");
        var georgian = build(spec);
        for (int x : new int[]{7,8})
            assertInstanceOf(DoorBlock.class,georgian.get(new BlockPos(x,1,0)).getBlock());
        spec = house(BuildingStyle.MODERN);
        spec.getExtra().put("styleProfileId","tudor_house");
        var tudor = build(spec);
        assertTrue(tudor.values().stream().anyMatch(v -> v.isOf(Blocks.WHITE_TERRACOTTA)));
        for (int x : new int[]{4,12}) {
            assertTrue(tudor.get(new BlockPos(x,1,12)).isOf(Blocks.GLASS_PANE));
            var pane = tudor.get(new BlockPos(x,1,12));
            assertTrue(pane.get(Properties.EAST) && pane.get(Properties.WEST));
            assertFalse(pane.get(Properties.NORTH) || pane.get(Properties.SOUTH));
            assertFalse(tudor.get(new BlockPos(x,3,12)).isOf(Blocks.DARK_OAK_LOG));
        }
        for (int x : new int[]{5,10})
            for (int y = 1; y <= 3; y++)
                assertTrue(tudor.get(new BlockPos(x,y,12)).isOf(Blocks.DARK_OAK_LOG));
    }

    @Test void entranceOnlyReservesGroundFloorWindowsOnItsOwnSide() {
        for (var front : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST)) {
            var spec = house(BuildingStyle.DEFAULT);
            spec.setFootprint(new Footprint(17,17));
            spec.getExtra().put("layout", Map.of("entranceFacing", front.name()));
            spec.getStyleOptions().setWindowRatio(0.8);
            spec.getStyleOptions().setDoorStyle("double");
            var materials = new Materials();
            materials.setWindow("minecraft:magenta_stained_glass");
            spec.setMaterials(materials);
            var center = new BlockPos(8,1,8);
            var entry = center.offset(front,8);
            var rear = center.offset(front.getOpposite(),8);
            var grid = build(spec);
            assertInstanceOf(DoorBlock.class, grid.get(entry).getBlock(), front.name());
            assertTrue(grid.get(rear).isOf(Blocks.MAGENTA_STAINED_GLASS), front.name());
            int upperWindows = 0;
            for (int dy = 2; dy < 9; dy++) {
                if (grid.get(rear.up(dy)).isOf(Blocks.MAGENTA_STAINED_GLASS)) {
                    assertTrue(grid.get(entry.up(dy)).isOf(Blocks.MAGENTA_STAINED_GLASS), front + " dy=" + dy);
                    upperWindows++;
                }
            }
            assertTrue(upperWindows > 0);
            materials.setWindow("minecraft:oak_fence");
            var framed = build(spec);
            var otherLeaf = entry.offset(front.getAxis() == Direction.Axis.Z ? Direction.WEST : Direction.NORTH);
            for (var leaf : List.of(entry, otherLeaf)) {
                assertInstanceOf(DoorBlock.class, framed.get(leaf).getBlock(), front.name());
                assertInstanceOf(DoorBlock.class, framed.get(leaf.up()).getBlock(), front.name());
            }
            materials.setWindow("minecraft:magenta_stained_glass");
            spec.getStyleOptions().setDoorStyle("none");
            assertTrue(build(spec).get(entry).isOf(Blocks.MAGENTA_STAINED_GLASS), front.name());
        }
    }

    @Test void sparseWindowsMirrorAcrossBothAxesAndKeepCornerReturns() {
        var solid = com.formacraft.common.style.profile.BuildStrategy.SOLID_WALL;
        for (int n = 5; n <= 40; n++) {
            for (double ratio : new double[]{0.2, 0.5, 0.8}) {
                int count = 0;
                for (int i = 0; i < n; i++) {
                    boolean open = HouseGeneratorUtils.isShouldPlaceWindow(solid, ratio, false, i, 0, n, n);
                    assertEquals(open, HouseGeneratorUtils.isShouldPlaceWindow(solid, ratio, false,
                            0, n - 1 - i, n, n), "span=" + n + " axis=" + i);
                    if (open) {
                        assertTrue(i >= 2 && i <= n - 3);
                        count++;
                    }
                }
                assertTrue(count > 0);
            }
        }
    }

    @Test void timberPostsStayBetweenWindowsOnEvenAndOddFacades() {
        for (int width : new int[]{16,17}) {
            var spec = house(BuildingStyle.DEFAULT);
            spec.setFootprint(new Footprint(width,13));
            spec.getStyleOptions().setWallPattern("timber_frame");
            spec.getStyleOptions().setWindowRatio(0.5);
            var grid = build(spec);
            spec.getStyleOptions().setWallPattern("uniform");
            var plain = build(spec);
            int posts = 0;
            for (int x = 1; x < width-1; x++) {
                var pos = new BlockPos(x,3,12);
                var mirror = new BlockPos(width-1-x,3,12);
                boolean post = !grid.get(pos).equals(plain.get(pos));
                assertEquals(post, !grid.get(mirror).equals(plain.get(mirror)), "width=" + width + " x=" + x);
                if (post) {
                    posts++;
                    for (int dy : new int[]{1,2})
                        assertEquals(grid.get(pos),grid.get(pos.down(dy)), pos.toString());
                }
            }
            assertTrue(posts >= 2);
        }
    }

    @Test void explicitDensityChangesBothFacadesUnlessPatternIsAuthored() {
        var spec = house(BuildingStyle.DEFAULT);
        var materials = new Materials();
        materials.setWindow("minecraft:magenta_stained_glass");
        spec.setMaterials(materials);
        var pattern = HouseRhythmParams.build(spec,StyleProfileRegistry.resolve(spec),
                StyleGenomeRegistry.forStyle(spec.getStyle())).get("repeating_pattern");
        spec.getStyleOptions().setWindowRatio(0.2);
        var sparse = build(spec);
        spec.getStyleOptions().setWindowRatio(0.8);
        var dense = build(spec);
        for (boolean rear : List.of(true,false)) {
            java.util.function.Predicate<Map.Entry<BlockPos,BlockState>> window = e ->
                    e.getValue().isOf(Blocks.MAGENTA_STAINED_GLASS)
                    && (rear ? e.getKey().getZ()==12 : e.getKey().getX()==16);
            long low = sparse.entrySet().stream().filter(window).count();
            long high = dense.entrySet().stream().filter(window).count();
            assertTrue(high > low && low > 0, "rear="+rear+" low="+low+" high="+high);
        }
        spec.getExtra().put("repeating_pattern",pattern);
        var authored = build(spec);
        spec.getStyleOptions().setWindowRatio(0.2);
        assertTrue(authored.equals(build(spec)));
    }

    @Test void facadeHintsDriveFinalWindowsWithoutOverridingExplicitPatterns() {
        var spec = house(BuildingStyle.DEFAULT);
        var materials = new Materials();
        materials.setWindow("minecraft:magenta_stained_glass");
        spec.setMaterials(materials);
        var profile = StyleProfileRegistry.resolve(spec);
        var genome = StyleGenomeRegistry.forStyle(spec.getStyle());
        var pattern = HouseRhythmParams.build(spec,profile,genome).get("repeating_pattern");
        var extra = spec.getExtra();
        extra.put("facadeProfile","curtain_wall");
        var curtain = build(spec);
        extra.put("rhythm_preset","INDUSTRIAL_GRID");
        assertTrue(curtain.equals(build(spec)), "curtain profile should match explicit industrial grid");
        extra.remove("rhythm_preset");
        extra.put("facadeProfile","classical");
        var classical = build(spec);
        assertTrue(curtain.entrySet().stream().anyMatch(e ->
                e.getValue().isOf(Blocks.MAGENTA_STAINED_GLASS) !=
                classical.getOrDefault(e.getKey(),Blocks.AIR.getDefaultState()).isOf(Blocks.MAGENTA_STAINED_GLASS)));
        extra.put("facadeProfile","curtain_wall");
        extra.put("genome",Map.of("form",Map.of("rhythm","vertical_bay")));
        assertTrue(classical.equals(build(spec)));
        extra.put("repeating_pattern",pattern);
        var custom = build(spec);
        extra.remove("facadeProfile");
        extra.remove("genome");
        assertTrue(custom.equals(build(spec)));
    }

    @Test void defaultBaysMirrorButExplicitPatternsKeepTheirOriginalPhase() {
        var spec = house(BuildingStyle.DEFAULT);
        var profile = StyleProfileRegistry.resolve(spec);
        var genome = StyleGenomeRegistry.forStyle(spec.getStyle());
        for (int span = 6; span <= 40; span++) {
            var plan = HouseRhythmParams.resolveWidthPlan(spec, profile, genome, span);
            for (int i = 1; i < span-1; i++) {
                assertEquals(plan.isWindowAxis(i), plan.isWindowAxis(span-1-i), "span=" + span);
                assertEquals(plan.isPilasterAxis(i), plan.isPilasterAxis(span-1-i));
                assertFalse(plan.isWindowAxis(i) && plan.isPilasterAxis(i));
            }
            assertFalse(plan.isWindowAxis(1));
        }
        var pattern = HouseRhythmParams.build(spec, profile, genome).get("repeating_pattern");
        spec.getExtra().put("repeating_pattern", pattern);
        var explicit = HouseRhythmParams.resolveDepthPlan(spec, profile, genome, 16);
        assertTrue(explicit.isWindowAxis(14));
        assertFalse(explicit.isWindowAxis(1));
    }
}
