package com.formacraft.server.generation.typology.interpreter;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.model.build.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.typology.*;
import com.formacraft.server.generation.structure.OfficeDistrictGenerator;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.server.generation.typology.TypologyInterpreter;
import net.minecraft.server.world.ServerWorld;
import java.util.*;

public final class OfficeDistrictInterpreter implements TypologyInterpreter {
    @Override public String typologyId() { return "office_district"; }
    @Override public boolean supportsOffline() { return true; }

    @Override
    public List<BlockPatch> interpret(SemanticComponent semantic, ServerWorld world) {
        if (semantic == null || semantic.source() == null) return List.of();
        var anchor = TypologyPatchBridge.worldBuildOrigin(semantic);
        if (anchor == null) return List.of();
        var c = semantic.source();
        var size = c.dimensions();
        if (size == null || size.width() < 1 || size.depth() < 1 || size.height() < 1) {
            throw invalid("E_DISTRICT_SIZE", "办公街区需要明确的场地宽、深和高度");
        }
        var params = new HashMap<>(TypologyParamResolver.merge(typologyId(), c));
        if (!"grid".equalsIgnoreCase(String.valueOf(params.getOrDefault("layoutMode", "grid")))) {
            throw invalid("E_DISTRICT_LAYOUT", "办公街区组件仅支持规则网格布局");
        }
        boolean service = StructureSpecParsers.boolValue(
                params.getOrDefault("roofService", params.get("roof_service")), false);
        int rows = axis(params, "rows", 3, 1, 4, false);
        int cols = axis(params, "cols", 4, 1, 4, false);
        int w = axis(params, "blockWidth", 11, 7, 17, true);
        int d = axis(params, "blockDepth", 11, 7, 17, true);
        int roof = service ? 5 : 3;
        int h = axis(params, "blockHeight", Math.min(22, Math.max(10, size.height() - roof)), 10, 38, false);
        axis(params, "roadWidth", 3, 1, 9, true);
        axis(params, "spacing", 18, 1, 48, false);
        if (cols * w > size.width() || rows * d > size.depth() || h + roof > size.height()) {
            throw invalid("E_DISTRICT_SIZE", "办公街区楼栋或屋顶超过场地尺寸");
        }
        var spec = OfficeBlockInterpreter.officeSpec(params, service);
        var offset = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveMinCornerOrigin(c);
        var corner = offset == null ? anchor : anchor.add(offset.x(), offset.y(), offset.z());
        // GridSkeleton starts at -floor(span/2). Resolve the center before
        // generation so constraint checks and final writes use identical positions.
        var center = corner.add((size.width() - 1) / 2, 0, (size.depth() - 1) / 2);
        var district = new OfficeDistrictGenerator().generateGridForPlan(spec, center);

        // Include lamp posts, pavement, planting and air writes in the final bounds.
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        if (district.getBlocks().isEmpty()) throw invalid("E_DISTRICT_EMPTY", "办公街区未生成方块");
        for (var block : district.getBlocks()) {
            var pos = block.getPos();
            x0 = Math.min(x0, pos.getX());
            z0 = Math.min(z0, pos.getZ());
            x1 = Math.max(x1, pos.getX());
            z1 = Math.max(z1, pos.getZ());
            int y = pos.getY() - corner.getY();
            if (y < 0 || y >= size.height()) throw invalid("E_DISTRICT_SIZE", "办公街区超出垂直边界");
        }
        int width = x1 - x0 + 1, depth = z1 - z0 + 1;
        if (width > size.width() || depth > size.depth()) {
            throw invalid("E_DISTRICT_SIZE", "办公街区含道路设施至少需要 " + width + "×" + depth + " 格");
        }
        if (x0 < corner.getX() || z0 < corner.getZ()
                || x1 - corner.getX() >= size.width() || z1 - corner.getZ() >= size.depth()) {
            throw invalid("E_DISTRICT_SIZE", "办公街区道路设施超出场地边界");
        }
        return TypologyPatchBridge.toBlockPatches(district, anchor);
    }

    private int axis(Map<String, Object> params, String key, int fallback, int min, int max, boolean odd) {
        Integer value = params.containsKey(key) ? StructureSpecParsers.intValueOrNull(params.get(key)) : Integer.valueOf(fallback);
        boolean truncated = params.get(key) instanceof Number number && value != null
                && number.doubleValue() != value.doubleValue();
        if (truncated || value == null || value < min || value > max || (odd && value % 2 == 0)) {
            throw invalid("E_DISTRICT_PARAM", key + " 需为 " + min + " 至 " + max + (odd ? " 的奇数" : " 的整数"));
        }
        params.put(key, value);
        return value;
    }

    private TypologyGenerationException invalid(String code, String message) {
        return new TypologyGenerationException(typologyId(), code, message, List.of(message));
    }
}
