package com.formacraft.common.generation.component.impl;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.generation.component.ComponentGenerator;
import com.formacraft.common.generation.component.util.ComponentCrownDecorator;
import com.formacraft.common.generation.component.util.ComponentCrownRevolveSolver;
import com.formacraft.common.generation.component.util.CrownTemplateLibrary;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.palette.component.Palette;
import com.formacraft.common.palette.component.PaletteLibrary;
import com.formacraft.common.semantic.SemanticPart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * CROWN 组件：在屋顶之上装配 REVOLVE_SURFACE 冠部（穹顶 / 葱头 / 圆顶）。
 */
public class CrownGenerator implements ComponentGenerator {

    @Override
    public List<BlockPatch> generate(SemanticComponent semantic) {
        List<BlockPatch> out = new ArrayList<>();
        Component c = semantic.source();
        if (c == null || c.dimensions() == null || c.relativePosition() == null) {
            return out;
        }

        Dimensions d = c.dimensions();
        Vec3i rp = com.formacraft.common.generation.component.util.ComponentFootprintUtil.resolveLegacyCornerOrigin(c);
        Map<String, Object> params = c.params() != null ? c.params() : Map.of();

        ComponentCrownDecorator.CrownDimensions crownDims = ComponentCrownDecorator.resolveDimensions(d, params);
        int width = crownDims.width();
        int depth = crownDims.depth();
        int height = crownDims.height();

        int centerX = rp.x() + width / 2;
        int centerZ = rp.z() + depth / 2;
        String anchorMode = com.formacraft.common.generation.component.util.ComponentParamParsers.stringParam(
                params, null, "anchor_mode", "anchorMode");
        if ("center".equalsIgnoreCase(anchorMode)) {
            centerX = c.relativePosition().x();
            centerZ = c.relativePosition().z();
        }
        int baseY = rp.y();

        String spireType = com.formacraft.common.generation.component.util.ComponentParamParsers.stringParam(
                params, null, "spire_type", "spireType");
        if (spireType != null && (spireType.toLowerCase(java.util.Locale.ROOT).contains("needle")
                || spireType.toLowerCase(java.util.Locale.ROOT).contains("antenna")
                || spireType.toLowerCase(java.util.Locale.ROOT).contains("spire"))) {
            String primary = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.ROOF_SURFACE, "minecraft:red_concrete", "primary_material", "material", "roof_block");
            String band = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.WALL_ACCENT, primary, "band_material", "accent_block");
            String finial = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.DECOR, band, "finial_material", "trim_block");
            int spireH = Math.max(3, height);
            int baseRadius = Math.max(0, Math.min(width, depth) / 2);
            for (int y = 0; y < spireH; y++) {
                int r = y < Math.max(1, spireH / 3) ? baseRadius : 0;
                String blk = (y >= spireH - 2) ? finial : ((y / 2) % 2 == 0 ? primary : band);
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (r > 0 && Math.abs(dx) == r && Math.abs(dz) == r && y > 0) continue;
                        out.add(new BlockPatch(BlockPatch.PLACE, centerX + dx, baseY + y, centerZ + dz, blk));
                    }
                }
            }
            return out;
        }

        String templateId = ComponentCrownDecorator.resolveTemplate(null, params, semantic);
        List<double[]> profile = ComponentCrownDecorator.resolveExplicitProfile(params);
        if (profile == null) {
            profile = CrownTemplateLibrary.profile(templateId);
        }
        int segments = ComponentCrownDecorator.resolveSegments(params);

        String block = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                semantic, SemanticPart.ROOF_SURFACE, null, "roof_block", "material", "block");
        if (block == null || block.isBlank()) {
            block = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.DECOR, null, "accent_block");
        }
        if (block == null || block.isBlank()) {
            block = com.formacraft.common.generation.component.util.ComponentMaterialResolver.resolve(
                    semantic, SemanticPart.WALL_ACCENT, "minecraft:quartz_block", "wall_block");
        }

        ComponentCrownRevolveSolver.emitRevolveSolid(
                out,
                centerX,
                baseY,
                centerZ,
                crownDims.radiusScale(),
                height,
                profile,
                block,
                segments
        );
        return out;
    }
}
