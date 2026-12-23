package com.formacraft.server.terrain;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.palette.dynamic.DynamicPaletteResolver;
import com.formacraft.common.patch.BlockPatchTargetResolver;
import net.minecraft.block.BlockState;
import java.util.Locale;
import java.util.regex.Pattern;

/** User choices apply to automatic terrain work, not authored building components. */
public record TerrainSupportPolicy(Mode mode, boolean access, BlockState material, CutMode cutMode,
                                   boolean clearAboveFoundation, boolean rim) {
    public TerrainSupportPolicy(Mode mode,boolean access,BlockState material,CutMode cutMode,
                                boolean clearAboveFoundation) {
        this(mode,access,material,cutMode,clearAboveFoundation,false);
    }
    public enum CutMode { SLOPE, VERTICAL, RETAINING, CONTOUR }
    public TerrainSupportPolicy(Mode mode, boolean access, BlockState material) {
        this(mode,access,material,CutMode.SLOPE,true);
    }
    public TerrainSupportPolicy(Mode mode, boolean access, BlockState material, CutMode cutMode) {
        this(mode,access,material,cutMode,true);
    }
    public enum Mode { AUTO, VERTICAL, DIAGONAL, SOLID }
    public static TerrainSupportPolicy automatic() { return new TerrainSupportPolicy(Mode.AUTO,false,null); }

    public static TerrainSupportPolicy fromRequest(FormaRequest request) {
        if(request==null) return automatic();
        String text=request.getUserMessage();
        if(text==null||text.isBlank()) text=request.getRequestText();
        if(text==null) return automatic();
        text=text.replaceAll("\\s+","").replace("垂直的","垂直").toLowerCase(Locale.ROOT);
        Mode mode=Mode.AUTO;
        if(Pattern.compile("(使用|采用|设置|用)(垂直支撑柱|垂直柱|垂直支柱|竖直支柱)|(不要|不用|不使用|不采用)(使用|采用)?斜撑").matcher(text).find()) mode=Mode.VERTICAL;
        else if(Pattern.compile("(使用|采用|设置|用)斜撑").matcher(text).find()) mode=Mode.DIAGONAL;
        else if(Pattern.compile("(使用|采用|设置|用)实心地基|填实地基").matcher(text).find()) mode=Mode.SOLID;
        boolean access=Pattern.compile("入口.{0,12}(连接|接入|接地)|门口.{0,8}(楼梯|台阶)|入口.{0,8}(楼梯|台阶|栈道)").matcher(text).find();
        if(Pattern.compile("(不需要|不要|不生成|不用).{0,8}(道路|通路|入口台阶|门口楼梯)|通路后补|入口连接后补").matcher(text).find()) access=false;
        BlockState material=null;
        var match=Pattern.compile("(?:支撑柱|支柱|斜撑|支撑)(?:材料)?(?:使用|采用|用|为)(石砖|圆石|石头|云杉木板|橡木木板|minecraft:[a-z0-9_]+)").matcher(text);
        if(match.find()) {
            String name=switch(match.group(1)) {
                case "石砖"->"minecraft:stone_bricks";case "圆石"->"minecraft:cobblestone";
                case "石头"->"minecraft:stone";case "云杉木板"->"minecraft:spruce_planks";
                case "橡木木板"->"minecraft:oak_planks";default->match.group(1);
            };
            material=BlockPatchTargetResolver.parse(DynamicPaletteResolver.mapMaterialToBlock(name));
            if(material==null||material.isAir()||!material.getFluidState().isEmpty())
                throw new IllegalArgumentException("无法使用指定的支撑材料："+match.group(1));
        }
        CutMode cut=CutMode.SLOPE;
        if(Pattern.compile("直立切坡|垂直切坡|不要边坡|不削坡|保留陡壁").matcher(text).find()) cut=CutMode.VERTICAL;
        else if(Pattern.compile("(不要|禁止|不建|不用|不设|无需).{0,5}挡土墙").matcher(text).find()) cut=CutMode.SLOPE;
        else if(Pattern.compile("自动挡土墙|顺应地形|顺坡布置|减少挖填|少挖少填|尽量不破坏地形").matcher(com.formacraft.common.model.request.SiteIntent.withoutNegatedGroundPreferences(text)).find())
            cut=CutMode.CONTOUR;
        else if(Pattern.compile("(?<!不要)(?<!不用)(?:采用|设置|使用|增加)挡土墙").matcher(text).find()) cut=CutMode.RETAINING;
        // Default clears terrain within the building height; opt out only when the user asks explicitly.
        boolean clearAbove=true;
        if(Pattern.compile("(不要|不用|不需要|禁止).{0,16}(清理|清空|清除|挖掉|削掉|挖除).{0,16}(建筑)?(地基|基础)以上"
                +"|(保留|保持).{0,8}(建筑)?(地基|基础)以上"
                +"|(建筑)?(地基|基础)以上.{0,8}(不要|不用|不)(清理|清空|清除|挖)"
                +"|don'?tclearabove(the)?foundation|preserve(terrain)?above(the)?foundation").matcher(text).find())
            clearAbove=false;
        boolean rim=mode==Mode.AUTO && text.contains("台地收边")
                && !Pattern.compile("(不要|不用|无需|不需要|不做|禁止|取消|关闭|不设|不加|避免).{0,6}台地收边").matcher(text).find();
        return new TerrainSupportPolicy(mode,access,material,cut,clearAbove,rim);
    }
}
