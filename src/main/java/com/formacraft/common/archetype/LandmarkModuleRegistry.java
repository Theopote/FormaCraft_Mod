package com.formacraft.common.archetype;

import com.formacraft.common.typology.StructuralTypologyRegistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * LandmarkModuleRegistry（Phase 7：地标精品库化）。
 * <p>
 * 把 {@link ArchetypeRegistry} 中已有的、有专用整栋生成器的"固定形象地标"
 * （埃菲尔铁塔 / 长城 / 天坛 / 土楼 …）暴露为 LlmPlan 可直接引用的<b>命名模块</b>。
 * <p>
 * 设计原则：
 * <ul>
 *   <li>不新增生成器，只在 archetype 之上提供一个"面向 LLM"的目录 + 解析入口；</li>
 *   <li>LLM 通过在某个 component 上写 feature {@code "landmark:<module_id>"}
 *       （或 {@code "module:<module_id>"}）来引用模块，走既有的
 *       {@code StructureGeneratorAdaptor → GeneratorRouter} 链路；</li>
 *   <li>此类只依赖 {@code common}，因此客户端 Prompt 组装与服务端路由都能用。</li>
 * </ul>
 */
public final class LandmarkModuleRegistry {

    private LandmarkModuleRegistry() {}

    /** 面向 LLM 的模块视图：稳定 id + 人类可读别名（用于 prompt 列表）。 */
    public record LandmarkModule(String moduleId, String category, List<String> aliases) {
        /** 取一个 CJK 别名 + 一个拉丁别名，用于 prompt 展示。 */
        String displayHint() {
            String cjk = null;
            String latin = null;
            for (String a : aliases) {
                if (a == null || a.isBlank()) continue;
                boolean hasCjk = a.chars().anyMatch(ch -> ch > 127);
                if (hasCjk && cjk == null) {
                    cjk = a.trim();
                } else if (!hasCjk && latin == null) {
                    latin = a.trim();
                }
            }
            if (cjk != null && latin != null) return cjk + " / " + latin;
            if (cjk != null) return cjk;
            if (latin != null) return latin;
            return moduleId;
        }
    }

    /**
     * 可用固定模块：有生成器，且不是 researchOnly 或已迁移至 typology 的条目。
     */
    public static List<LandmarkModule> listModules() {
        List<LandmarkModule> out = new ArrayList<>();
        for (ArchetypeCatalog.ArchetypeDef def : ArchetypeRegistry.all()) {
            if (def == null || def.id == null || def.id.isBlank()) continue;
            if (Boolean.TRUE.equals(def.researchOnly)) continue;
            if (StructuralTypologyRegistry.isDeprecatedLegacyModule(def.id)) continue;
            if (!def.hasModuleGenerator()) continue;
            out.add(new LandmarkModule(
                    def.id.trim().toLowerCase(Locale.ROOT),
                    def.category == null ? "LANDMARK" : def.category,
                    def.aliases == null ? List.of() : def.aliases));
        }
        out.sort(Comparator.comparing(LandmarkModule::moduleId));
        return out;
    }

    /**
     * 把用户意图文本解析为规范 module_id；无法解析返回 {@code null}。
     * <p>
     * 与 {@link #resolveModuleId(String)} 相同，供路由/Compiler 侧语义化调用。
     */
    public static String resolveModuleIdFromIntent(String intentText) {
        return resolveModuleId(intentText);
    }

    /**
     * 把用户文本 / 模块名解析为规范 module_id；无法解析返回 {@code null}。
     * <p>
     * 既支持精确 id，也支持关键词（别名子串）匹配，与 {@code GeneratorRouter} 一致。
     */
    public static String resolveModuleId(String text) {
        if (text == null || text.isBlank()) return null;
        ArchetypeCatalog.ArchetypeDef def = ArchetypeRegistry.getById(text.trim());
        if (def == null) def = ArchetypeRegistry.matchByKeyword(text);
        if (def == null || def.id == null || def.id.isBlank()) return null;
        if (Boolean.TRUE.equals(def.researchOnly)) return null;
        if (StructuralTypologyRegistry.isDeprecatedLegacyModule(def.id)) return null;
        if (!def.hasModuleGenerator()) return null;
        return def.id.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isModule(String id) {
        return resolveModuleId(id) != null;
    }

    /**
     * 生成注入 prompt 的"可用地标模块"清单。无模块时返回空串（调用方据此跳过）。
     */
    public static String promptListing() {
        List<LandmarkModule> modules = listModules();
        if (modules.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("\n========================================\n");
        sb.append("AVAILABLE LANDMARK MODULES (fixed-form iconic structures)\n");
        sb.append("========================================\n");
        sb.append("Some buildings have a FIXED, well-known canonical form (a specific landmark),\n");
        sb.append("NOT an imaginative/generic building. For those, DO NOT improvise the geometry.\n");
        sb.append("Instead reference a prebuilt module by adding a feature string to ONE component:\n");
        sb.append("  { \"component_type\": \"MODULE\", \"relative_position\": {\"x\":0,\"y\":0,\"z\":0},\n");
        sb.append("    \"dimensions\": {\"width\":W,\"depth\":D,\"height\":H},\n");
        sb.append("    \"features\": [\"landmark:<module_id>\"] }\n");
        sb.append("- dimensions are a size HINT for the module (it scales toward them within its own limits).\n");
        sb.append("- Use a module ONLY when the request clearly names/implies that specific landmark.\n");
        sb.append("- For generic or imaginative buildings, IGNORE this section and use normal semantic components.\n");
        sb.append("\nLANDMARK ROUTING HINTS:\n");
        sb.append("- 鸟巢 / Bird's Nest / 国家体育场 (explicit name) → RECOMMENDED STRUCTURE + typology:stadium_bowl (reference_landmark=birds_nest_stadium)\n");
        sb.append("- 椭圆/椭圆形 + 体育场/体育馆 → RECOMMENDED typology:stadium_bowl OR compositional MASS tiers\n");
        sb.append("- 金门大桥 / Golden Gate (explicit name) → RECOMMENDED STRUCTURE + typology:suspension_bridge (reference_landmark=golden_gate_bridge)\n");
        sb.append("- 悬索桥/吊桥（泛型） → RECOMMENDED typology:suspension_bridge OR ASSEMBLY preset=suspension_bridge_simple\n");
        sb.append("- 哥特大教堂 / Gothic cathedral (explicit preset) → RECOMMENDED STRUCTURE + typology:gothic_cathedral_hall (reference_landmark=gothic_cathedral)\n");
        sb.append("- 哥特式/尖拱/飞扶壁/玫瑰花窗（明确哥特语汇） → RECOMMENDED typology:gothic_cathedral_hall OR assembly macro\n");
        sb.append("- 教堂/大教堂（未指明哥特）→ compositional MASS+ROOF+ENTRANCE；勿默认 gothic_cathedral_hall\n");
        sb.append("- 指名真实教堂（米兰大教堂/巴黎圣母院/圣家族等）→ research/compositional；禁止静默换成通用哥特模板\n");
        sb.append("- 明清官式院落 / Ming-Qing official courtyard (explicit preset) → RECOMMENDED STRUCTURE + typology:courtyard_compound (reference_landmark=mingqing_courtyard)\n");
        sb.append("  官式 courtyard_compound 按明确要求设置 courtyardCount=1/2/3，默认一进。南北入口二进可用 48×85、三进 48×96，东西入口交换宽深。每进带厢房，分院共用贯通门厅，includeGallery 可选回廊。多进默认 includeHangingGate=true，入口影壁按需 includeScreenWall=true，需留两侧绕行空间。rooms.main_hall、left_wing、right_wing 可各设 plinthHeight=0..2 和 stair_block 楼梯，门楼保持齐平。可选完整方块 pillar_base_block 柱础、door_frame_block 门框、threshold_block 齐平门槛，正房和厢房可选 plinth_edge_block 台明收边、apron_block 散水。保留用户指定占地。\n");
        sb.append("  courtyard_compound 分房可指定 facadeBays=1/3/5（3 间至少 8 格，5 间至少 13 格），panel_block 裙板与槛墙、window_block 窗棂、bracket_stair_block 楼梯形雀替。未指定开间时按面阔和房屋角色布置。\n");
        sb.append("- 四合院/民居院落（泛型） → compositional COURTYARD + MASS_WING（siheyuan）；勿与官式 preset 混用\n");
        sb.append("- 中世纪城堡 / Medieval castle compound (explicit preset) → RECOMMENDED STRUCTURE + typology:radial_fortress (reference_landmark=castle_compound)\n");
        sb.append("- 城堡/要塞（泛型） → RECOMMENDED typology:radial_fortress OR compositional MASS+TOWER+WALL\n");
        sb.append("- 摩天楼 / Modern skyscraper (explicit preset) → RECOMMENDED STRUCTURE + typology:setback_tower (reference_landmark=modern_skyscraper)\n");
        sb.append("- 高层/玻璃幕墙（泛型） → RECOMMENDED typology:setback_tower OR compositional MASS stepped tiers\n");
        sb.append("- 原创/独特/不要地标 → do NOT force MODULE; compose with varied MASS + PAVING + ROOF\n");
        sb.append("- MassMainGenerator cannot render true elliptical bowl seating; use typology:stadium_bowl or researched tiered composition.\n");
        sb.append("Available module_id values:\n");
        for (LandmarkModule m : modules) {
            sb.append("  * ").append(m.moduleId())
              .append(" (").append(m.displayHint()).append(")\n");
        }
        sb.append("\n");
        return sb.toString();
    }

    /**
     * 按 {@link LandmarkRoutingPolicy} 分级注入地标路由提示（后端 llm_plan_system_prompt / prompt_assembly）。
     */
    public static String promptRoutingHintForIntent(String userIntentText) {
        LandmarkRoutingPolicy.RoutingDecision decision =
                LandmarkRoutingPolicy.resolveForUserIntent(userIntentText);
        return LandmarkRoutingPolicy.promptBlockForDecision(decision);
    }
}
