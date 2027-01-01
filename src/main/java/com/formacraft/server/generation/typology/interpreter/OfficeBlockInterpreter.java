package com.formacraft.server.generation.typology.interpreter;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.model.build.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.typology.*;
import com.formacraft.server.generation.structure.OfficeBlockGenerator;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.server.generation.typology.TypologyInterpreter;
import net.minecraft.server.world.ServerWorld;
import java.util.*;

public final class OfficeBlockInterpreter implements TypologyInterpreter {
    @Override public String typologyId() { return "office_block"; }
    @Override public boolean supportsOffline() { return true; }

    @Override
    public List<BlockPatch> interpret(SemanticComponent semantic, ServerWorld world) {
        if (semantic == null || semantic.source() == null) return List.of();
        var anchor = TypologyPatchBridge.worldBuildOrigin(semantic);
        if (anchor == null) return List.of();
        var c = semantic.source();
        var size = c.dimensions();
        var params = new HashMap<>(TypologyParamResolver.merge(typologyId(), c));
        boolean service = StructureSpecParsers.boolValue(
                params.getOrDefault("roofService", params.get("roof_service")), false);
        int width = dimension(params, "width", size == null ? 17 : size.width(), 7, 31, true);
        int depth = dimension(params, "depth", size == null ? 17 : size.depth(), 7, 31, true);
        int height = dimension(params, "height", size == null ? 19 : size.height(), service ? 15 : 13, 64, false);

        var spec = officeSpec(params, service);
        spec.setFootprint(new Footprint(width, depth));
        spec.setHeight(height - (service ? 5 : 3));
        var offset = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveMinCornerOrigin(c);
        var corner = offset == null ? anchor : anchor.add(offset.x(), offset.y(), offset.z());
        var center = corner.add(width / 2, 0, depth / 2);
        var building = new OfficeBlockGenerator().generateForPlan(spec, center, world);
        return TypologyPatchBridge.toBlockPatches(building, anchor);
    }

    static BuildingSpec officeSpec(Map<String, Object> params, boolean service) {
        var layout = new HashMap<String, Object>();
        if (params.get("layout") instanceof Map<?, ?> raw) {
            raw.forEach((k, v) -> layout.put(String.valueOf(k), v));
        }
        layout.putIfAbsent("entranceFacing", params.get("facing"));
        params.put("layout", layout);
        params.put("roofService", service);
        var spec = new BuildingSpec();
        spec.setStyle(BuildingStyle.MODERN);
        var features = new Features();
        features.setHasStairs(StructureSpecParsers.boolValue(params.get("hasStairs"), true));
        features.setHasWindows(StructureSpecParsers.boolValue(params.get("hasWindows"), true));
        spec.setFeatures(features);
        spec.setExtra(params);

        return spec;
    }

    private int dimension(Map<String, Object> params, String key, int fallback, int min, int max, boolean odd) {
        int value = StructureSpecParsers.intValue(params.get(key), fallback);
        if (value < min || value > max || (odd && value % 2 == 0)) {
            String message = "办公楼 " + key + " 需为 " + min + " 至 " + max + (odd ? " 的奇数" : " 的整数");
            throw new TypologyGenerationException(typologyId(), "E_OFFICE_SIZE", message, List.of(message));
        }
        return value;
    }
}
