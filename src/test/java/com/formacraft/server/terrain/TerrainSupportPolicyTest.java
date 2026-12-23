package com.formacraft.server.terrain;

import com.formacraft.common.model.request.FormaRequest;
import net.minecraft.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainSupportPolicyTest {
    @BeforeAll static void bootstrap(){com.formacraft.test.MinecraftRegistryTestBootstrap.initialize();}
    private static TerrainSupportPolicy policy(String text){var request=new FormaRequest();request.setUserMessage(text);return TerrainSupportPolicy.fromRequest(request);}
    @Test void automaticSupportDoesNotInventAnAccessRoad(){assertFalse(policy("建造一栋住宅，内部设置楼梯").access());}
    @Test void explicitSupportMaterialAndTypeAreIndependent(){
        var result=policy("采用垂直支撑柱，支柱使用石砖，入口通过台阶连接自然地面");
        assertEquals(TerrainSupportPolicy.Mode.VERTICAL,result.mode());assertTrue(result.material().isOf(Blocks.STONE_BRICKS));assertTrue(result.access());
    }
    @Test void explicitNoRoadOverridesPositiveConnection(){assertFalse(policy("入口连接自然地面，但不要生成道路，通路后补").access());}
    @Test void explicitBracesAndSolidFoundationAreRecognized(){
        assertEquals(TerrainSupportPolicy.Mode.DIAGONAL,policy("采用斜撑").mode());
        assertEquals(TerrainSupportPolicy.Mode.SOLID,policy("采用实心地基").mode());
        assertEquals(TerrainSupportPolicy.Mode.VERTICAL,policy("不要使用斜撑").mode());
    }
    @Test void cutShapeUsesUserChoiceAndDefaultsToNaturalSlope() {
        assertEquals(TerrainSupportPolicy.CutMode.SLOPE,policy("生成教堂").cutMode());
        assertEquals(TerrainSupportPolicy.CutMode.VERTICAL,policy("墙边采用直立切坡，不要边坡").cutMode());
        assertEquals(TerrainSupportPolicy.CutMode.RETAINING,policy("墙边设置挡土墙").cutMode());
    }
    @Test void clearAboveFoundationDefaultsOnAndHonorsExplicitOptOut() {
        assertTrue(policy("生成教堂").clearAboveFoundation());
        assertFalse(policy("靠山建造一座小屋，不要清理建筑地基以上的方块").clearAboveFoundation());
        assertFalse(policy("保留地基以上地形").clearAboveFoundation());
        assertFalse(policy("don't clear above the foundation").clearAboveFoundation());
    }
    @Test void unknownExplicitSupportMaterialIsNotReplaced(){assertThrows(IllegalArgumentException.class,()->policy("支柱使用minecraft:missing_support"));}

    @Test void contourRespectsExplicitWallOptOut() {
        assertEquals(TerrainSupportPolicy.CutMode.CONTOUR,policy("山地住宅，顺应地形，减少挖填").cutMode());
        assertEquals(TerrainSupportPolicy.CutMode.SLOPE,policy("顺应地形，但不要设置挡土墙").cutMode());
        assertEquals(TerrainSupportPolicy.CutMode.VERTICAL,policy("顺应地形，垂直切坡").cutMode());
    }

    @Test void negativeGroundPreferenceDoesNotEnableContour() {
        assertFalse(com.formacraft.common.model.request.SiteIntent.read("不要顺应地形").lightTouch());
        assertEquals(TerrainSupportPolicy.CutMode.SLOPE,policy("不要顺应地形").cutMode());
        assertEquals(TerrainSupportPolicy.CutMode.CONTOUR,policy("不要顺坡布置，尽量不破坏地形").cutMode());
    }
}
