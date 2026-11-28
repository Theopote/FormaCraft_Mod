package com.formacraft.common.compiler.postprocess;

import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.MassBooleanComposition;
import com.formacraft.common.generation.component.util.ProtectedVoidIndex;
import net.minecraft.util.math.BlockPos;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Post-processing coordinates are local to the plan, including each compiled slot offset once.
 * <p>
 * {@link #authorizedWriteScope()} when non-null is the frozen spatial authority for the whole
 * pipeline (Phase 01.3 / P1-04) — processors must not rebuild scope from later PLACE seeds.
 * <p>
 * Phase 02.3.5: {@link #protectedVoidSnapshot()} carries immutable protect authority after
 * ThreadLocal {@link ProtectedVoidIndex} scope closes (P0-04).
 */
public record PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                                 List<BuildingVolume> buildingVolumes, Set<BlockPos> protectedClearance,
                                 Set<BlockPos> generatedSurfaces, Set<BlockPos> protectedMaterials,
                                 Set<BlockPos> decorationRestrictions,
                                 PostProcessWriteScope authorizedWriteScope,
                                 ProtectedVoidIndex.Snapshot protectedVoidSnapshot) {
    /**
     * Compile-frame building volume with optional mass identity and lighting authority
     * (Phase 01 closeout P1-02). Prefer {@link #lightingAllowed()} over AABB guessing.
     * <p>
     * Phase 02.3.2: optional immutable CSG {@code domain} (+ plan-space {@code domainOrigin})
     * copied at emit — AABB remains a cull filter; occupancy prefers {@link #domainContains}.
     * ThreadLocal geometry context is <strong>not</strong> kept open into postprocess.
     */
    public record BuildingVolume(
            String slotId,
            ComponentFootprintUtil.Bounds bounds,
            int floorHeight,
            String componentId,
            String buildingId,
            boolean lightingAllowed,
            MassBooleanComposition.CsgResult domain,
            Vec3i domainOrigin,
            Set<Long> protectedVoids
    ) {
        public BuildingVolume {
            Objects.requireNonNull(bounds);
            if (bounds.width() <= 0 || bounds.depth() <= 0 || bounds.height() <= 0 || floorHeight <= 0)
                throw new IllegalArgumentException("Invalid building volume");
            protectedVoids = protectedVoids == null ? Set.of() : Set.copyOf(protectedVoids);
        }

        /** Compatibility: identity unknown, lighting allowed. */
        public BuildingVolume(String slotId, ComponentFootprintUtil.Bounds bounds, int floorHeight) {
            this(slotId, bounds, floorHeight, null, null, true, null, null, Set.of());
        }

        /** Pre-02.3.2 identity constructor (no domain). */
        public BuildingVolume(
                String slotId,
                ComponentFootprintUtil.Bounds bounds,
                int floorHeight,
                String componentId,
                String buildingId,
                boolean lightingAllowed
        ) {
            this(slotId, bounds, floorHeight, componentId, buildingId, lightingAllowed, null, null, Set.of());
        }

        /** AABB cull filter (half-open). */
        public boolean boundsContains(int x, int y, int z) {
            return x >= bounds.minX() && x < bounds.maxX() && y >= bounds.minY() && y < bounds.maxY()
                && z >= bounds.minZ() && z < bounds.maxZ();
        }

        /**
         * Precise occupancy when domain was handed off at emit; otherwise AABB.
         * Coordinates are plan-space (slot + component origin already applied).
         */
        public boolean domainContains(int x, int y, int z) {
            if (domain == null) return boundsContains(x, y, z);
            Vec3i o = domainOrigin == null ? new Vec3i(0, 0, 0) : domainOrigin;
            return domain.contains(x - o.x(), y - o.y(), z - o.z());
        }

        /** Prefer domain occupancy for placement; falls back to AABB. */
        public boolean occupancyContains(int x, int y, int z) {
            return domain != null ? domainContains(x, y, z) : boundsContains(x, y, z);
        }

        /**
         * Stair-well / carve reservation in plan space. Includes authored
         * {@code protectedVoids} plus CSG carve-void cells.
         */
        public boolean isProtectedVoid(int x, int y, int z) {
            Vec3i o = domainOrigin == null ? new Vec3i(0, 0, 0) : domainOrigin;
            int lx = x - o.x();
            int ly = y - o.y();
            int lz = z - o.z();
            if (!protectedVoids.isEmpty()
                    && MassBooleanComposition.inPackRange3(lx, ly, lz)
                    && protectedVoids.contains(MassBooleanComposition.pack3(lx, ly, lz))) {
                return true;
            }
            if (domain == null) return false;
            for (var v : domain.carveVoids()) {
                if (v.x() == lx && v.y() == ly && v.z() == lz) return true;
            }
            return false;
        }

        /** @deprecated Prefer {@link #boundsContains} for cull and {@link #occupancyContains} for placement. */
        @Deprecated
        public boolean contains(int x, int y, int z) {
            return boundsContains(x, y, z);
        }
    }
    public PostProcessContext {
        decorationRestrictions = decorationRestrictions == null ? Set.of() : Set.copyOf(decorationRestrictions);
        protectedMaterials = protectedMaterials == null ? Set.of() : protectedMaterials.stream()
            .map(BlockPos::toImmutable).collect(java.util.stream.Collectors.toUnmodifiableSet());
        buildingVolumes = buildingVolumes == null ? List.of() : List.copyOf(buildingVolumes);
        protectedClearance = protectedClearance == null ? Set.of() : protectedClearance.stream()
            .map(BlockPos::toImmutable).collect(java.util.stream.Collectors.toUnmodifiableSet());
        generatedSurfaces = generatedSurfaces == null ? Set.of() : generatedSurfaces.stream()
            .map(BlockPos::toImmutable).collect(java.util.stream.Collectors.toUnmodifiableSet());
        protectedVoidSnapshot = protectedVoidSnapshot == null
                ? ProtectedVoidIndex.Snapshot.empty() : protectedVoidSnapshot;
    }

    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                              List<BuildingVolume> volumes, Set<BlockPos> clearance, Set<BlockPos> surfaces,
                              Set<BlockPos> materials, Set<BlockPos> decorationRestrictions) {
        this(plan, globalAnchor, relativeAnchor, volumes, clearance, surfaces, materials,
                decorationRestrictions, null, ProtectedVoidIndex.Snapshot.empty());
    }

    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                              List<BuildingVolume> volumes, Set<BlockPos> clearance, Set<BlockPos> surfaces,
                              Set<BlockPos> materials, Set<BlockPos> decorationRestrictions,
                              PostProcessWriteScope authorizedWriteScope) {
        this(plan, globalAnchor, relativeAnchor, volumes, clearance, surfaces, materials,
                decorationRestrictions, authorizedWriteScope, ProtectedVoidIndex.Snapshot.empty());
    }

    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                              List<BuildingVolume> volumes, Set<BlockPos> clearance, Set<BlockPos> surfaces,
                              Set<BlockPos> materials) {
        this(plan, globalAnchor, relativeAnchor, volumes, clearance, surfaces, materials, Set.of());
    }
    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                              List<BuildingVolume> volumes, Set<BlockPos> clearance, Set<BlockPos> surfaces) {
        this(plan, globalAnchor, relativeAnchor, volumes, clearance, surfaces, Set.of());
    }
    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor,
                              List<BuildingVolume> volumes, Set<BlockPos> clearance) {
        this(plan, globalAnchor, relativeAnchor, volumes, clearance, Set.of());
    }
    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor, List<BuildingVolume> volumes) {
        this(plan, globalAnchor, relativeAnchor, volumes, Set.of());
    }
    /** Compatibility for direct callers without compiled building metadata. */
    public PostProcessContext(LlmPlan plan, BlockPos globalAnchor, Vec3i relativeAnchor) {
        this(plan, globalAnchor, relativeAnchor, List.of());
    }

    /** Freeze spatial authority for the entire post-process pipeline (P1-04). */
    public PostProcessContext withAuthorizedWriteScope(PostProcessWriteScope scope) {
        return new PostProcessContext(plan, globalAnchor, relativeAnchor, buildingVolumes,
                protectedClearance, generatedSurfaces, protectedMaterials, decorationRestrictions,
                scope, protectedVoidSnapshot);
    }

    /** Attach immutable protected-void snapshot for postprocess (02.3.5 P0-04). */
    public PostProcessContext withProtectedVoidSnapshot(ProtectedVoidIndex.Snapshot snapshot) {
        return new PostProcessContext(plan, globalAnchor, relativeAnchor, buildingVolumes,
                protectedClearance, generatedSurfaces, protectedMaterials, decorationRestrictions,
                authorizedWriteScope, snapshot == null ? ProtectedVoidIndex.Snapshot.empty() : snapshot);
    }

    public static PostProcessContext create(LlmPlan plan, BlockPos globalAnchor) {
        return create(plan, globalAnchor, List.of());
    }
    public static PostProcessContext create(LlmPlan plan, BlockPos globalAnchor, List<BuildingVolume> volumes) {
        return create(plan, globalAnchor, volumes, Set.of());
    }
    public static PostProcessContext create(LlmPlan plan, BlockPos globalAnchor, List<BuildingVolume> volumes, Set<BlockPos> clearance) {
        Vec3i anchor = plan.anchor() != null ? plan.anchor() : new Vec3i(0, 0, 0);
        return new PostProcessContext(plan, globalAnchor, anchor, volumes, clearance);
    }
    public static PostProcessContext create(LlmPlan plan, BlockPos globalAnchor, List<BuildingVolume> volumes,
                                             Set<BlockPos> clearance, Set<BlockPos> surfaces) {
        Vec3i anchor = plan.anchor() != null ? plan.anchor() : new Vec3i(0, 0, 0);
        return new PostProcessContext(plan, globalAnchor, anchor, volumes, clearance, surfaces);
    }
}
