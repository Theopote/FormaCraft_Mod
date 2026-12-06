package com.formacraft.common.generation.component.util;

import java.util.*;

/**
 * Multi-tier roof relationship &amp; vertical envelope contract (Phase 02.4.3-D.0, Tasks 3–6).
 *
 * <p>Models multi-tier roofs (double-eave pavilions, pagodas, tower+podium complexes, setback decks)
 * as <b>independent {@code ROOF} components</b> with explicit or inferred tier/host relationships,
 * rather than embedding a second visual roof inside a single {@code RoofGenerator}.
 *
 * <p>Reuses existing {@code Component}, {@code host_id}, {@code slot_id}, and
 * {@link CompositeRoofIntersectionSolver.RoofRelation}. Zero cultural keyword triggers and zero
 * automatic tier insertion.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class MultiTierRoofContract {
    public static final String PARAM_TIER_ID = "roof_tier_id";
    public static final String PARAM_TIER_ORDER = "roof_tier_order";
    public static final String PARAM_TIER_RELATION = "roof_tier_relation";
    public static final String PARAM_UPPER_HOST_ID = "upper_host_id";
    public static final int MAX_TIER_ORDER = 16;

    public enum TierRelationMode {
        /** Default: inferred from vertical separation &amp; host/peer authorization. */
        AUTO,
        /** Explicitly independent roof (never subjected to upper-envelope boolean subtraction). */
        INDEPENDENT,
        /** Vertically stacked tier (e.g. lower/upper eave tier; preserves independent geometry &amp; topology). */
        STACKED,
        /** Same-level composite intersecting roof (participates in valley/ridge truncation). */
        COMPOSITE,
        /** Lower tier penetrated by an upper inter-tier host mass (clips/carves only the host footprint). */
        PENETRATED_BY_UPPER_HOST
    }

    public record TierSpec(
            String tierId,
            int tierOrder,
            TierRelationMode relationMode,
            String upperHostId,
            boolean explicitlyAuthored
    ) {
        public static final TierSpec DEFAULT = new TierSpec("", 0, TierRelationMode.AUTO, "", false);

        public boolean blocksCompositeSubtraction() {
            return relationMode == TierRelationMode.INDEPENDENT
                    || relationMode == TierRelationMode.STACKED
                    || relationMode == TierRelationMode.PENETRATED_BY_UPPER_HOST;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            if (!tierId.isEmpty()) m.put("tierId", tierId);
            if (tierOrder > 0) m.put("tierOrder", tierOrder);
            m.put("relationMode", relationMode.name());
            if (!upperHostId.isEmpty()) m.put("upperHostId", upperHostId);
            m.put("explicitlyAuthored", explicitlyAuthored);
            return m;
        }
    }

    /** Recorded post-compile vertical envelope and ownership summary for one roof tier. */
    public record TierEnvelope(
            String roofId,
            String hostId,
            TierSpec tierSpec,
            String roofType,
            int minX, int maxX,
            int minY, int maxY,
            int minZ, int maxZ,
            int voxelCount,
            int occludedColumnCount,
            boolean incompleteIntersection,
            List<String> penetratedByHostIds
    ) {
        public TierEnvelope {
            penetratedByHostIds = penetratedByHostIds == null ? List.of() : List.copyOf(penetratedByHostIds);
        }

        public Map<String, Object> toEvidenceMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roofId", roofId);
            m.put("hostId", hostId == null ? "" : hostId);
            m.put("roofType", roofType == null ? "" : roofType);
            m.put("tier", tierSpec.toMap());
            m.put("bounds", Map.of(
                    "minX", minX, "maxX", maxX,
                    "minY", minY, "maxY", maxY,
                    "minZ", minZ, "maxZ", maxZ));
            m.put("voxelCount", voxelCount);
            m.put("occludedColumnCount", occludedColumnCount);
            m.put("incompleteIntersection", incompleteIntersection);
            if (!penetratedByHostIds.isEmpty()) m.put("penetratedByHostIds", penetratedByHostIds);
            return m;
        }
    }

    private MultiTierRoofContract() {}

    public static TierSpec parse(Map<String, Object> params) {
        if (params == null) return TierSpec.DEFAULT;
        boolean hasAny = params.containsKey(PARAM_TIER_ID)
                || params.containsKey(PARAM_TIER_ORDER)
                || params.containsKey(PARAM_TIER_RELATION)
                || params.containsKey(PARAM_UPPER_HOST_ID);
        if (!hasAny) return TierSpec.DEFAULT;

        String tierId = "";
        if (params.containsKey(PARAM_TIER_ID)) {
            Object raw = params.get(PARAM_TIER_ID);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ID, "must be a non-empty string");
            }
            tierId = s.trim();
        }

        int tierOrder = 0;
        if (params.containsKey(PARAM_TIER_ORDER)) {
            Object raw = params.get(PARAM_TIER_ORDER);
            if (!(raw instanceof Number n)) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ORDER, "must be an integer in [1, " + MAX_TIER_ORDER + "]");
            }
            double d = n.doubleValue();
            if (!Double.isFinite(d) || Math.floor(d) != d || d < 1 || d > MAX_TIER_ORDER) {
                throw RoofGeometryContract.invalid(PARAM_TIER_ORDER, "must be an integer in [1, " + MAX_TIER_ORDER + "]");
            }
            tierOrder = (int) d;
        }

        TierRelationMode mode = TierRelationMode.AUTO;
        if (params.containsKey(PARAM_TIER_RELATION)) {
            Object raw = params.get(PARAM_TIER_RELATION);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_TIER_RELATION, "must be a non-empty string");
            }
            try {
                mode = TierRelationMode.valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw RoofGeometryContract.invalid(PARAM_TIER_RELATION, "unsupported roof_tier_relation: " + s);
            }
        }

        String upperHostId = "";
        if (params.containsKey(PARAM_UPPER_HOST_ID)) {
            Object raw = params.get(PARAM_UPPER_HOST_ID);
            if (!(raw instanceof String s) || s.trim().isEmpty()) {
                throw RoofGeometryContract.invalid(PARAM_UPPER_HOST_ID, "must be a non-empty string");
            }
            upperHostId = s.trim();
        }

        return new TierSpec(tierId, tierOrder, mode, upperHostId, true);
    }
}
