package com.formacraft.server.generation.typology.interpreter;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.model.build.*;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.typology.*;
import com.formacraft.server.generation.structure.ModernOfficeCampusGenerator;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import com.formacraft.server.generation.typology.TypologyInterpreter;
import net.minecraft.server.world.ServerWorld;
import java.util.*;

public final class ModernOfficeCampusInterpreter implements TypologyInterpreter {
    @Override public String typologyId() { return "modern_office_campus"; }
    @Override public boolean supportsOffline() { return true; }

    @Override
    public List<BlockPatch> interpret(SemanticComponent semantic, ServerWorld world) {
        if (semantic == null || semantic.source() == null) return List.of();
        var anchor = TypologyPatchBridge.worldBuildOrigin(semantic);
        if (anchor == null) return List.of();
        var c = semantic.source();
        var size = c.dimensions();
        if (size == null || size.width() < 1 || size.depth() < 1 || size.height() < 1
                || size.width() > 192 || size.depth() > 192 || size.height() > 88) {
            String message = "办公园区需要有效的场地尺寸，最大 192×192×88 格";
            throw new TypologyGenerationException(typologyId(), "E_CAMPUS_SIZE", message, List.of(message));
        }
        var params = new HashMap<>(TypologyParamResolver.merge(typologyId(), c));
        boolean service = StructureSpecParsers.boolValue(
                params.getOrDefault("roofService", params.get("roof_service")), false);
        var spec = OfficeBlockInterpreter.officeSpec(params, service);
        spec.setFootprint(new Footprint(size.width(), size.depth()));
        spec.setHeight(size.height());
        int podium = Math.clamp(StructureSpecParsers.intValue(params.get("podiumY"), 1), 0, 3);
        params.putIfAbsent("blockHeight", Math.min(26, size.height() - podium - (service ? 5 : 3)));
        var offset = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveMinCornerOrigin(c);
        var corner = offset == null ? anchor : anchor.add(offset.x(), offset.y(), offset.z());
        var campus = new ModernOfficeCampusGenerator().generateForPlan(spec, corner, world);
        return TypologyPatchBridge.toBlockPatches(campus, anchor);
    }
}
