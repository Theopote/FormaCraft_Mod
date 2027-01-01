package com.formacraft.server.generation.typology.interpreter;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.model.build.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.typology.*;
import com.formacraft.server.generation.structure.ModernBauhausRowhouseGenerator;
import com.formacraft.server.generation.typology.TypologyInterpreter;
import net.minecraft.server.world.ServerWorld;
import java.util.*;

public final class ModernBauhausRowhouseInterpreter implements TypologyInterpreter {
    @Override public String typologyId() { return "modern_bauhaus_rowhouse"; }
    @Override public boolean supportsOffline() { return true; }

    @Override
    public List<BlockPatch> interpret(SemanticComponent semantic, ServerWorld world) {
        if (semantic == null || semantic.source() == null) return List.of();
        var anchor = TypologyPatchBridge.worldBuildOrigin(semantic);
        if (anchor == null) return List.of();
        var c = semantic.source();
        var size = c.dimensions();
        if (size == null || size.width() < 1 || size.depth() < 1 || size.height() < 1) {
            throw invalid("E_ROWHOUSE_SIZE", "联排住宅需要明确的场地尺寸");
        }
        var params = new HashMap<>(TypologyParamResolver.merge(typologyId(), c));
        var dimensions = new PlanDimensionValidator(typologyId(), "E_ROWHOUSE_PARAM", params);
        dimensions.axis("rowCount", 1, 1, 2, false);
        dimensions.axis("promenadeWidth", 7, 5, 15, true);
        dimensions.axis("units", 5, 2, 12, false);
        dimensions.axis("unitWidth", 7, 5, 15, true);
        dimensions.axis("depth", 9, 7, 19, true);
        dimensions.axis("floors", 2, 1, 4, false);
        dimensions.axis("floorHeight", 4, 3, 6, false);
        dimensions.axis("frontSetback", 4, 4, 16, false);
        int rear = dimensions.axis("rearYardDepth", 0, 0, 16, false);
        if (rear > 0 && rear < 7) throw invalid("E_ROWHOUSE_LAYOUT", "后院需至少 7 格容纳平台、台阶、通道和围墙");
        if (params.containsKey("bedrooms")) dimensions.axis("bedrooms", 1, 1, 6, false);
        var layout = new HashMap<String, Object>();
        if (params.get("layout") instanceof Map<?, ?> raw) {
            raw.forEach((k, v) -> layout.put(String.valueOf(k), v));
        }
        layout.putIfAbsent("entranceFacing", params.getOrDefault("facing", "SOUTH"));
        params.put("layout", layout);
        var spec = new BuildingSpec();
        spec.setStyle(BuildingStyle.MODERN);
        spec.setFootprint(new Footprint(size.width(), size.depth()));
        spec.setHeight(size.height());
        spec.setExtra(params);
        var offset = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveMinCornerOrigin(c);
        var corner = offset == null ? anchor : anchor.add(offset.x(), offset.y(), offset.z());
        var building = new ModernBauhausRowhouseGenerator().generateForPlan(spec, corner, world);
        return TypologyPatchBridge.toBlockPatches(building, anchor);
    }

    private TypologyGenerationException invalid(String code, String message) {
        return new TypologyGenerationException(typologyId(), code, message, List.of(message));
    }
}
