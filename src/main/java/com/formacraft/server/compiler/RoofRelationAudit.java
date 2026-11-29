package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.generation.component.util.RoofJunctionCandidates;
import com.formacraft.common.generation.component.util.RoofJunctionIntent;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.ArrayList;
import java.util.List;

/**
 * Soft multi-roof spatial / intent audit (Phase 02.4.2.1).
 * <p>
 * Records relation facts and junction-intent mismatches without carving valleys.
 * Classification: GEOMETRY facts + USER/AI intent validation.
 */
final class RoofRelationAudit {
    private RoofRelationAudit() {}

    static void inspect(List<Component> components) {
        if (components == null || components.isEmpty()) return;
        List<Component> roofs = new ArrayList<>();
        for (Component c : components) {
            if (c == null) continue;
            if (!ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(c.componentType()))) {
                continue;
            }
            roofs.add(c);
        }
        if (roofs.size() < 2) return;

        List<RoofSurfaceQuery.Surface> surfaces = new ArrayList<>(roofs.size());
        for (Component roof : roofs) {
            surfaces.add(RoofSurfaceQuery.fromComponent(roof));
        }

        RoofSpatialRelation.stats().reset();
        for (int i = 0; i < surfaces.size(); i++) {
            for (int j = i + 1; j < surfaces.size(); j++) {
                RoofSurfaceQuery.Surface a = surfaces.get(i);
                RoofSurfaceQuery.Surface b = surfaces.get(j);
                if (a.isEmpty() || b.isEmpty()) continue;
                RoofSpatialRelation.Query rel = RoofSpatialRelation.classify(a, b);
                RoofJunctionCandidates.Region candidates =
                        RoofJunctionCandidates.from(a, b, rel);
                RoofJunctionIntent.EdgeResult edge =
                        RoofJunctionIntent.forEdge(roofs.get(i), roofs.get(j));
                var mismatch = RoofJunctionIntent.diagnoseMismatch(edge, rel);
                if (mismatch.isPresent()) {
                    AssemblyCompileDiagnostics.addSoftWarning(
                            mismatch.get().code(),
                            mismatch.get().message(),
                            "ROOF",
                            a.roofId() + "+" + b.roofId());
                } else if (!candidates.isEmpty()) {
                    FormacraftMod.LOGGER.debug(
                            "RoofRelationAudit: {}↔{} horiz={} vert={} overlap={} candidates={}",
                            a.roofId(), b.roofId(),
                            rel.horizontal(), rel.vertical(),
                            rel.overlapCore().size(),
                            candidates.valleyBandCandidates().size());
                }
            }
        }
    }
}
