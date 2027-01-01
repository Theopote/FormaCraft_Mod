package com.formacraft.server.generation.structure;

import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.model.request.RequestIntentText;

import java.util.HashMap;
import java.util.regex.Pattern;

/** Optional hint for routed office specs. Explicit generator parameters always take priority. */
public final class OfficeRoofServiceIntent {
    private OfficeRoofServiceIntent() {}

    private static final Pattern REQUEST = Pattern.compile(
            "(?:屋顶|屋面|楼顶)(?:检修区|检修通道|检修梯|检修楼梯|检修平台)|"
            + "(?:rooftop|roof) (?:maintenance access|service access|service area)",Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATIVE_PREFIX = Pattern.compile(
            "(?:不|无|没有|无需|禁止|取消|关闭|禁用|去掉|移除|不要|不需要)"
            + "(?:再|设置|布置|增加|添加|生成|保留|安装|启用|建造|修建|需要|设|做|带|建|加|含|任何|的)* *$"
            + "|(?:^| )(?:(?:do )?not (?:add |include |enable )?|no |without |disable |remove |exclude |omit )"
            + "(?:a |the |any )?$",Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATIVE_SUFFIX = Pattern.compile(
            "^ *(?:取消|关闭|禁用|去掉|移除|不要|不需要|不设|off$|disabled$)",Pattern.CASE_INSENSITIVE);

    public static void apply(StructureGenerator generator, BuildingSpec spec, FormaRequest request) {
        if (!(generator instanceof OfficeBlockGenerator || generator instanceof ModernOfficeCampusGenerator
                || generator instanceof OfficeDistrictGenerator) || spec == null) return;
        var extra = spec.getExtra();
        if (extra != null && (extra.containsKey("roofService") || extra.containsKey("roof_service"))) return;
        Boolean enabled = null;
        for (var clause : RequestIntentText.resolve(request).split("[，。；！？,;.!?]")) {
            var match = REQUEST.matcher(clause);
            while (match.find()) {
                enabled = !NEGATIVE_PREFIX.matcher(clause.substring(0,match.start())).find()
                        && !NEGATIVE_SUFFIX.matcher(clause.substring(match.end())).find();
            }
        }
        if (enabled == null) return;
        var copy = new HashMap<String,Object>();
        if (extra != null) copy.putAll(extra);
        copy.put("roofService",enabled);
        spec.setExtra(copy);
    }
}
