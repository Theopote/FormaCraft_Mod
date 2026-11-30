package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.generation.component.util.RoofJunctionCandidates;
import com.formacraft.common.generation.component.util.RoofJunctionIntent;
import com.formacraft.common.generation.component.util.RoofSpatialRelation;
import com.formacraft.common.generation.component.util.RoofSurfaceQuery;
import com.formacraft.common.generation.component.util.RoofSurfaceRegistry;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.ArrayList;
import java.util.List;

/**
 * Soft multi-roof spatial / intent audit (Phase 02.4.2.1 / 02.4.2.2-A/B).
 * <p>
 * Prefers authoritative surfaces from {@link RoofSurfaceRegistry} (real emit).
 * Records relation facts and junction-intent mismatches without carving valleys.
 * Classification: GEOMETRY facts + USER/AI intent validation.
 */
final class RoofRelationAudit {
    private RoofRelationAudit() {}

    /** Pair graph retained for compile diagnostics / tests (no valley carve). */
    private static final ThreadLocal<List<PairFact>> LAST_PAIRS = new ThreadLocal<>();

    record PairFact(
            String roofIdA,
            String roofIdB,
            RoofSpatialRelation.Query relation,
            RoofJunctionCandidates.Region candidates,
            RoofJunctionIntent.EdgeResult edge
    ) {}

    static List<PairFact> lastPairs() {
        List<PairFact> p = LAST_PAIRS.get();
        return p == null ? List.of() : List.copyOf(p);
    }

    static void clearLastPairs() {
        LAST_PAIRS.remove();
    }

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
        if (roofs.size() < 2) {
            LAST_PAIRS.set(List.of());
            return;
        }

        List<RoofSurfaceQuery.Surface> surfaces = new ArrayList<>(roofs.size());
        List<Component> surfaceRoofs = new ArrayList<>(roofs.size());
        for (Component roof : roofs) {
            String id = ComponentPlanTypes.paramIdentity(roof);
            RoofSurfaceQuery.Surface captured = id == null ? null : RoofSurfaceRegistry.get(id);
            if (captured != null && !captured.isEmpty()) {
                surfaces.add(captured);
                surfaceRoofs.add(roof);
            } else {
                surfaces.add(RoofSurfaceQuery.fromComponent(roof));
                surfaceRoofs.add(roof);
            }
        }

        RoofSpatialRelation.stats().reset();
        List<PairFact> pairs = new ArrayList<>();
        int pairCount = 0;
        for (int i = 0; i < surfaces.size(); i++) {
            for (int j = i + 1; j < surfaces.size(); j++) {
                if (++pairCount > RoofSpatialRelation.MAX_PAIR_QUERIES) {
                    RoofSpatialRelation.stats().budgetExceeded++;
                    if (RoofSurfaceRegistry.isActive()) {
                        RoofSurfaceRegistry.stats().budgetExceeded++;
                    }
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "E_ROOF_RELATION_BUDGET",
                            "roof pair query budget exceeded (" + RoofSpatialRelation.MAX_PAIR_QUERIES + ")",
                            "ROOF",
                            "pair_budget");
                    LAST_PAIRS.set(pairs);
                    return;
                }
                if (RoofSurfaceRegistry.isActive()) {
                    RoofSurfaceRegistry.stats().pairQueries++;
                }
                RoofSurfaceQuery.Surface a = surfaces.get(i);
                RoofSurfaceQuery.Surface b = surfaces.get(j);
                if (a.isEmpty() || b.isEmpty()) continue;
                RoofSpatialRelation.Query rel = RoofSpatialRelation.classify(a, b);
                if (rel.completeness() == RoofSpatialRelation.Completeness.BUDGET_EXCEEDED) {
                    AssemblyCompileDiagnostics.addSoftWarning(
                            "E_ROOF_RELATION_BUDGET",
                            "roof relation incomplete for " + a.roofId() + "↔" + b.roofId(),
                            "ROOF",
                            a.roofId() + "+" + b.roofId());
                    pairs.add(new PairFact(a.roofId(), b.roofId(), rel,
                            RoofJunctionCandidates.from(a, b, rel),
                            RoofJunctionIntent.EdgeResult.unspecified()));
                    continue;
                }
                RoofJunctionCandidates.Region candidates =
                        RoofJunctionCandidates.from(a, b, rel);
                RoofJunctionIntent.EdgeResult edge =
                        RoofJunctionIntent.forEdge(surfaceRoofs.get(i), surfaceRoofs.get(j));
                pairs.add(new PairFact(a.roofId(), b.roofId(), rel, candidates, edge));
                var mismatch = RoofJunctionIntent.diagnoseMismatch(edge, rel);
                if (mismatch.isPresent()) {
                    AssemblyCompileDiagnostics.addSoftWarning(
                            mismatch.get().code(),
                            mismatch.get().message(),
                            "ROOF",
                            a.roofId() + "+" + b.roofId());
                } else if (!candidates.isEmpty()) {
                    FormacraftMod.LOGGER.debug(
                            "RoofRelationAudit: {}↔{} horiz={} vert={} overlap={} join={} segments={}",
                            a.roofId(), b.roofId(),
                            rel.horizontal(), rel.vertical(),
                            rel.overlapCore().size(),
                            candidates.possibleJoin(),
                            candidates.intersectionSegments().size());
                }
            }
        }
        LAST_PAIRS.set(pairs);
    }
}
