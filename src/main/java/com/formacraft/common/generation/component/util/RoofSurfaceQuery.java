package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.patch.BlockPatch;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Unified roof surface query view (Phase 02.4.2.1 / 02.4.2.2-A/C).
 * <p>
 * Prefer {@link #fromEmittedPatches} over {@link #fromComponent}. Classification: GEOMETRY.
 */
public final class RoofSurfaceQuery {
    private RoofSurfaceQuery() {}

    public static final int MAX_MASK_CELLS = 250_000;
    public static final int MAX_EXPAND_WORK = 2_000_000;

    /**
     * @param footprintMask       accepted core footprint (Plan pack2)
     * @param eaveFootprint       accepted eave / occupied XZ after trim (not theoretical expand)
     * @param intendedFootprint   design/bind expected core before trim
     * @param openingProjection   open-to-sky XZ
     * @param surfaceHeightByXz   roof-surface column max Y (excludes gable fill when roles known)
     * @param surfaceMinYByXz     roof-surface column min Y (surface band only)
     * @param occupiedYsByXz      sparse discrete occupied Y set per column (all PLACE after fold)
     */
    /** Continuous design vertex, independent of the highest voxel plateau.
     * centralCells are nearest lattice binding candidates, not permission to PLACE. */
    public record ApexGeometry(double planX,double planZ,int designedPeakY,Set<Long> centralCells,String basis) {
        public ApexGeometry { centralCells=Set.copyOf(centralCells); }
    }

    /** Explicit separation of base design height vs deformed continuous/voxelized/clipped envelope. */
    public record EnvelopeMetrics(
            int baseRoofHeight,
            int designedRidgeY,
            Integer designedApexY,
            double continuousMaxY,
            int voxelizedMaxY,
            int finalOccupiedMinY,
            int finalOccupiedMaxY
    ) {}
    public static ApexGeometry apexGeometry(Component roof,BlockPos frameOffset) {
        if(roof==null||roof.dimensions()==null||roof.relativePosition()==null)return null;
        var p=RoofGeometryContract.parameters(roof.params());
        if(RoofTypeCatalog.extractExplicitType(roof,p).flatMap(RoofTypeCatalog::parseExplicit).orElse(null)!=RoofTypeKind.PYRAMID)return null;
        var origin=ComponentFootprintUtil.resolveLegacyCornerOrigin(roof);var offset=frameOffset==null?BlockPos.ORIGIN:frameOffset;
        double x=(double)origin.x()+offset.getX()+(roof.dimensions().width()-1)/2.0;
        double z=(double)origin.z()+offset.getZ()+(roof.dimensions().depth()-1)/2.0;
        int height=RoofPitchGeometry.resolveRise(roof.dimensions().width(),roof.dimensions().depth(),roof.dimensions().height(),p);
        height=com.formacraft.common.generation.component.impl.RoofGenerator.normalizeStairRoofRise(
                height,roof.dimensions().width(),roof.dimensions().depth(),RoofTypeKind.PYRAMID,p,
                RoofGeometryContract.ridgeAlongDepth(p,roof.dimensions().width(),roof.dimensions().depth()));
        long y=(long)origin.y()+offset.getY()+height-1;
        if(x<-(1<<20)||z<-(1<<20)||x>=(1<<20)||z>=(1<<20)||y<-(1<<20)||y>=(1<<20))
            throw RoofGeometryContract.invalid("dimensions","apex transform outside pack range");
        Set<Long> cells=new LinkedHashSet<>();
        for(int cx:new int[]{(int)Math.floor(x),(int)Math.ceil(x)})for(int cz:new int[]{(int)Math.floor(z),(int)Math.ceil(z)})
            cells.add(MassBooleanComposition.pack3(cx,(int)y,cz));
        return new ApexGeometry(x,z,(int)y,cells,"CONTINUOUS_FRAME_CENTER_BEFORE_VOXELIZATION");
    }

    public record Surface(
            String roofId,
            String hostId,
            String regionId,
            Set<Long> footprintMask,
            Set<Long> eaveFootprint,
            Set<Long> intendedFootprint,
            Set<Long> openingProjection,
            Map<Long, Integer> surfaceHeightByXz,
            Map<Long, Integer> surfaceMinYByXz,
            Map<Long, Set<Integer>> occupiedYsByXz,
            int attachmentY,
            boolean ridgeAlongDepth,
            int thickness,
            int designRise,
            int minX,
            int maxX,
            int minZ,
            int maxZ,
            boolean authoritative,
            ApexGeometry apex
    ) {
        public Surface(
            String roofId,
            String hostId,
            String regionId,
            Set<Long> footprintMask,
            Set<Long> eaveFootprint,
            Set<Long> intendedFootprint,
            Set<Long> openingProjection,
            Map<Long, Integer> surfaceHeightByXz,
            Map<Long, Integer> surfaceMinYByXz,
            Map<Long, Set<Integer>> occupiedYsByXz,
            int attachmentY,
            boolean ridgeAlongDepth,
            int thickness,
            int designRise,
            int minX,
            int maxX,
            int minZ,
            int maxZ,
            boolean authoritative
        ) {
            this(roofId, hostId, regionId, footprintMask, eaveFootprint, intendedFootprint, openingProjection, surfaceHeightByXz, surfaceMinYByXz, occupiedYsByXz, attachmentY, ridgeAlongDepth, thickness, designRise, minX, maxX, minZ, maxZ, authoritative, null);
        }
        public Surface withApex(ApexGeometry geometry) {
            return new Surface(roofId, hostId, regionId, footprintMask, eaveFootprint, intendedFootprint, openingProjection, surfaceHeightByXz, surfaceMinYByXz, occupiedYsByXz, attachmentY, ridgeAlongDepth, thickness, designRise, minX, maxX, minZ, maxZ, authoritative,geometry);
        }

        public Surface {
            roofId = roofId == null ? "" : roofId.trim();
            hostId = hostId == null ? "" : hostId.trim();
            regionId = regionId == null ? "" : regionId.trim();
            footprintMask = footprintMask == null ? Set.of() : Set.copyOf(footprintMask);
            eaveFootprint = eaveFootprint == null ? Set.of() : Set.copyOf(eaveFootprint);
            intendedFootprint = intendedFootprint == null ? Set.of() : Set.copyOf(intendedFootprint);
            openingProjection = openingProjection == null ? Set.of() : Set.copyOf(openingProjection);
            surfaceHeightByXz = surfaceHeightByXz == null ? Map.of() : Map.copyOf(surfaceHeightByXz);
            surfaceMinYByXz = surfaceMinYByXz == null ? Map.of() : Map.copyOf(surfaceMinYByXz);
            if (occupiedYsByXz == null || occupiedYsByXz.isEmpty()) {
                occupiedYsByXz = Map.of();
            } else {
                LinkedHashMap<Long, Set<Integer>> copy = new LinkedHashMap<>();
                for (var e : occupiedYsByXz.entrySet()) {
                    copy.put(e.getKey(), Set.copyOf(e.getValue()));
                }
                occupiedYsByXz = Map.copyOf(copy);
            }
        }

        /** Compat for 02.4.2.1 callers — empty intended/occupied maps. */
        public Surface(
                String roofId,
                String hostId,
                String regionId,
                Set<Long> footprintMask,
                Set<Long> eaveFootprint,
                Set<Long> openingProjection,
                Map<Long, Integer> surfaceHeightByXz,
                Map<Long, Integer> surfaceMinYByXz,
                int attachmentY,
                boolean ridgeAlongDepth,
                int thickness,
                int designRise,
                int minX,
                int maxX,
                int minZ,
                int maxZ,
                boolean authoritative
        ) {
            this(roofId, hostId, regionId, footprintMask, eaveFootprint, footprintMask, openingProjection,
                    surfaceHeightByXz, surfaceMinYByXz, Map.of(),
                    attachmentY, ridgeAlongDepth, thickness, designRise,
                    minX, maxX, minZ, maxZ, authoritative);
        }

        public Surface(
                String roofId,
                String hostId,
                String regionId,
                Set<Long> footprintMask,
                Set<Long> eaveFootprint,
                Set<Long> openingProjection,
                Map<Long, Integer> surfaceHeightByXz,
                int attachmentY,
                boolean ridgeAlongDepth,
                int thickness,
                int designRise,
                int minX,
                int maxX,
                int minZ,
                int maxZ
        ) {
            this(roofId, hostId, regionId, footprintMask, eaveFootprint, footprintMask, openingProjection,
                    surfaceHeightByXz, Map.of(), Map.of(),
                    attachmentY, ridgeAlongDepth, thickness, designRise,
                    minX, maxX, minZ, maxZ, false);
        }

        public boolean isEmpty() {
            return footprintMask.isEmpty() && eaveFootprint.isEmpty() && surfaceHeightByXz.isEmpty();
        }

        public boolean hasHeights() {
            return !surfaceHeightByXz.isEmpty();
        }

        public boolean aabbTouches(Surface other) {
            if (other == null || isEmpty() || other.isEmpty()) return false;
            return minX <= other.maxX + 1 && maxX + 1 >= other.minX
                    && minZ <= other.maxZ + 1 && maxZ + 1 >= other.minZ;
        }

        public Integer heightAt(long pack2) {
            return surfaceHeightByXz.get(pack2);
        }

        public Integer minYAt(long pack2) {
            return surfaceMinYByXz.get(pack2);
        }

        public Set<Integer> occupiedYsAt(long pack2) {
            Set<Integer> ys = occupiedYsByXz.get(pack2);
            return ys == null ? Set.of() : ys;
        }

        /** Compute distinct design vs deformed/occupied envelope metrics without conflating base height with lifted peaks. */
        public EnvelopeMetrics envelopeMetrics(double continuousMaxY) {
            int designedRidgeY = attachmentY + Math.max(0, designRise - 1);
            Integer designedApexY = apex == null ? null : apex.designedPeakY();
            int voxMax = surfaceHeightByXz.values().stream().mapToInt(Integer::intValue).max().orElse(designedRidgeY);
            int occMin = surfaceMinYByXz.values().stream().mapToInt(Integer::intValue).min().orElse(attachmentY);
            int occMax = occupiedYsByXz.values().stream().flatMap(Set::stream).mapToInt(Integer::intValue).max().orElse(voxMax);
            double contMax = Double.isFinite(continuousMaxY) ? continuousMaxY : voxMax;
            return new EnvelopeMetrics(designRise, designedRidgeY, designedApexY, contMax, voxMax, occMin, occMax);
        }
    }

    public static Surface fromComponent(Component roof) {
        if (roof == null || roof.relativePosition() == null || roof.dimensions() == null) {
            return empty("", "", "");
        }
        String id = param(roof, "component_id", "componentId");
        String host = param(roof, "host_id", "hostId");
        String region = param(roof, "roof_region_id", "region_id");
        Vec3i rp = roof.relativePosition();
        Dimensions d = roof.dimensions();
        int w = Math.max(1, d.width());
        int depth = Math.max(1, d.depth());
        int overhang = Math.max(0, intParam(roof, 0, "eave_overhang", "overhang", "eaveOverhang"));
        int thickness = Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int rise = Math.max(1, d.height());
        boolean alongDepth = ridgeAlongDepth(roof.params(), w, depth);

        Set<Long> core = explicitMask(roof, "roof_region_mask");
        if (core.isEmpty()) {
            core = rectPack2(rp.x(), rp.z(), w, depth);
        } else {
            core = RoofCoordinateContract.translatePack2(core, rp.x(), rp.z());
        }
        if (core == null) {
            return budgetExceededSurface(id, host, region);
        }
        Set<Long> openings = explicitMask(roof, "roof_opening_mask");
        if (!openings.isEmpty()) {
            openings = RoofCoordinateContract.translatePack2(openings, rp.x(), rp.z());
        }
        Set<Long> eave = expandOverhang(core, overhang);
        if (eave == null) {
            return budgetExceededSurface(id, host, region);
        }
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        return new Surface(
                id, host, region, core, eave, core, openings, Map.of(), Map.of(), Map.of(),
                rp.y(), alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3], false);
    }

    public static Surface fromEmittedPatches(
            Component roof,
            List<BlockPatch> planSpacePatches,
            Set<Long> corePlan,
            Set<Long> openingPlan,
            int attachmentYPlan
    ) {
        return fromEmittedPatches(roof, planSpacePatches, corePlan, openingPlan, attachmentYPlan, Set.of());
    }

    /**
     * @param roofSurfaceCells Plan-space positions captured as {@link GeneratedSurfaceCapture.Role#ROOF}
     */
    public static Surface fromEmittedPatches(
            Component roof,
            List<BlockPatch> planSpacePatches,
            Set<Long> corePlan,
            Set<Long> openingPlan,
            int attachmentYPlan,
            Set<BlockPos> roofSurfaceCells
    ) {
        long t0 = System.nanoTime();
        try {
            return fromEmittedPatchesTimed(
                    roof, planSpacePatches, corePlan, openingPlan, attachmentYPlan, roofSurfaceCells);
        } finally {
            if (RoofSurfaceRegistry.isActive()) {
                RoofSurfaceRegistry.stats().captureNanos += System.nanoTime() - t0;
            }
        }
    }

    private static Surface fromEmittedPatchesTimed(
            Component roof,
            List<BlockPatch> planSpacePatches,
            Set<Long> corePlan,
            Set<Long> openingPlan,
            int attachmentYPlan,
            Set<BlockPos> roofSurfaceCells
    ) {
        String id = roof == null ? "" : param(roof, "component_id", "componentId");
        String host = roof == null ? "" : param(roof, "host_id", "hostId");
        String region = roof == null ? "" : param(roof, "roof_region_id", "region_id");
        int thickness = roof == null ? 1 : Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int w = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().width());
        int depth = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().depth());
        int rise = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        if (roof != null && roof.params() != null) {
            try {
                rise = RoofPitchGeometry.resolveRise(w, depth, rise, roof.params());
            } catch (RuntimeException ignored) {
            }
        }
        boolean alongDepth = roof != null && ridgeAlongDepth(roof.params(), w, depth);

        // Fold PLACE/REMOVE last-write-wins before capture (P0-01).
        Map<BlockPos, BlockPatch> folded = foldPatches(planSpacePatches);
        Set<BlockPos> roofRoles = roofSurfaceCells == null ? Set.of() : roofSurfaceCells;
        boolean haveRoles = !roofRoles.isEmpty();

        Map<Long, Integer> surfaceMax = new LinkedHashMap<>();
        Map<Long, Integer> surfaceMin = new LinkedHashMap<>();
        Map<Long, Set<Integer>> occupiedYs = new LinkedHashMap<>();
        LinkedHashSet<Long> acceptedXz = new LinkedHashSet<>();

        for (var e : folded.entrySet()) {
            BlockPatch patch = e.getValue();
            if (!GeneratedSurfaceCapture.occupied(patch)) continue;
            BlockPos pos = e.getKey();
            if (!MassBooleanComposition.inPackRange2(pos.getX(), pos.getZ())) continue;
            long xz = MassBooleanComposition.pack2(pos.getX(), pos.getZ());
            acceptedXz.add(xz);
            occupiedYs.computeIfAbsent(xz, k -> new TreeSet<>()).add(pos.getY());

            boolean roofSurface = !haveRoles || roofRoles.contains(pos);
            if (roofSurface) {
                surfaceMax.merge(xz, pos.getY(), Math::max);
                surfaceMin.merge(xz, pos.getY(), Math::min);
            }
        }

        // Without ROOF roles: surface band = top contiguous cells within thickness of column max.
        if (!haveRoles) {
            surfaceMax.clear();
            surfaceMin.clear();
            for (var e : occupiedYs.entrySet()) {
                TreeSet<Integer> ys = new TreeSet<>(e.getValue());
                int top = ys.last();
                int bandFloor = top - Math.max(0, thickness - 1);
                int minSurf = top;
                for (int y = top; y >= bandFloor; y--) {
                    if (!ys.contains(y)) break;
                    minSurf = y;
                }
                surfaceMax.put(e.getKey(), top);
                surfaceMin.put(e.getKey(), minSurf);
            }
        }

        Set<Long> intended = corePlan != null && !corePlan.isEmpty()
                ? Set.copyOf(corePlan)
                : Set.copyOf(acceptedXz);
        Set<Long> acceptedCore;
        if (corePlan != null && !corePlan.isEmpty() && !acceptedXz.isEmpty()) {
            LinkedHashSet<Long> clipped = new LinkedHashSet<>();
            for (long k : corePlan) {
                if (acceptedXz.contains(k)) clipped.add(k);
            }
            acceptedCore = clipped.isEmpty() ? Set.copyOf(acceptedXz) : clipped;
        } else if (!acceptedXz.isEmpty()) {
            acceptedCore = Set.copyOf(acceptedXz);
        } else if (roof != null) {
            Surface fallback = fromComponent(roof);
            return new Surface(
                    fallback.roofId(), fallback.hostId(), fallback.regionId(),
                    fallback.footprintMask(), fallback.eaveFootprint(), fallback.intendedFootprint(),
                    fallback.openingProjection(),
                    Map.of(), Map.of(), Map.of(),
                    attachmentYPlan != Integer.MIN_VALUE ? attachmentYPlan : fallback.attachmentY(),
                    fallback.ridgeAlongDepth(), fallback.thickness(), fallback.designRise(),
                    fallback.minX(), fallback.maxX(), fallback.minZ(), fallback.maxZ(),
                    false);
        } else {
            return empty(id, host, region);
        }

        // Accepted eave = post-trim occupied XZ only (no theoretical expandOverhang merge).
        Set<Long> acceptedEave = Set.copyOf(acceptedXz.isEmpty() ? acceptedCore : acceptedXz);
        Set<Long> openings = openingPlan == null ? Set.of() : Set.copyOf(openingPlan);
        int[] b = aabbOf(acceptedEave.isEmpty() ? acceptedCore : acceptedEave);
        int attach = attachmentYPlan == Integer.MIN_VALUE
                ? (roof != null && roof.relativePosition() != null ? roof.relativePosition().y() : 0)
                : attachmentYPlan;

        Map<Long, Set<Integer>> occupiedCopy = new LinkedHashMap<>();
        for (var e : occupiedYs.entrySet()) {
            occupiedCopy.put(e.getKey(), Set.copyOf(e.getValue()));
        }

        return new Surface(
                id, host, region, acceptedCore, acceptedEave, intended, openings,
                surfaceMax, surfaceMin, occupiedCopy,
                attach, alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3],
                !surfaceMax.isEmpty());
    }

    public static Surface fromRegion(
            Component roof,
            RoofExposedSurface.Region region,
            Vec3i hostMinCorner,
            Set<Long> openingHostLocal
    ) {
        if (region == null) return fromComponent(roof);
        Vec3i hostMin = hostMinCorner == null ? new Vec3i(0, 0, 0) : hostMinCorner;
        Set<Long> core = RoofCoordinateContract.translatePack2(
                region.cells(), hostMin.x(), hostMin.z());
        Set<Long> openings = RoofCoordinateContract.translatePack2(
                openingHostLocal == null ? Set.of() : openingHostLocal,
                hostMin.x(), hostMin.z());
        int overhang = roof == null ? 0 : Math.max(0, intParam(roof, 0, "eave_overhang", "overhang"));
        int thickness = roof == null ? 1 : Math.max(1, intParam(roof, 1, "roof_thickness", "thickness"));
        int rise = roof == null || roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        boolean alongDepth = roof != null && ridgeAlongDepth(
                roof.params(),
                roof.dimensions() == null ? 1 : roof.dimensions().width(),
                roof.dimensions() == null ? 1 : roof.dimensions().depth());
        Set<Long> eave = expandOverhang(core, overhang);
        if (eave == null) {
            String id = roof == null ? "" : param(roof, "component_id", "componentId");
            return budgetExceededSurface(id, region.hostId(), region.regionId());
        }
        int[] b = aabbOf(eave.isEmpty() ? core : eave);
        String id = roof == null ? "" : param(roof, "component_id", "componentId");
        return new Surface(
                id, region.hostId(), region.regionId(),
                core, eave, core, openings,
                Map.of(), Map.of(), Map.of(),
                hostMin.y() + region.attachBaseY(),
                alongDepth, thickness, rise,
                b[0], b[1], b[2], b[3], false);
    }

    public static Surface empty(String roofId, String hostId, String regionId) {
        return new Surface(roofId, hostId, regionId, Set.of(), Set.of(), Set.of(), Set.of(),
                Map.of(), Map.of(), Map.of(),
                0, false, 1, 1, 0, -1, 0, -1, false);
    }

    public static Surface budgetExceededSurface(String roofId, String hostId, String regionId) {
        return new Surface(roofId, hostId, regionId, Set.of(), Set.of(), Set.of(), Set.of(),
                Map.of(), Map.of(), Map.of(),
                0, false, 1, 1, 0, -1, 0, -1, false);
    }

    /** PLACE/REMOVE last-write-wins fold. */
    public static Map<BlockPos, BlockPatch> foldPatches(List<BlockPatch> patches) {
        Map<BlockPos, BlockPatch> folded = new LinkedHashMap<>();
        if (patches == null) return folded;
        for (BlockPatch p : patches) {
            if (p == null) continue;
            BlockPos key = new BlockPos(p.dx(), p.dy(), p.dz());
            if (BlockPatch.REMOVE.equalsIgnoreCase(p.action())) {
                folded.remove(key);
            } else {
                folded.put(key, p);
            }
        }
        return folded;
    }

    static Set<Long> rectPack2(int ox, int oz, int w, int d) {
        long area = (long) Math.max(0, w) * (long) Math.max(0, d);
        if (area > MAX_MASK_CELLS) return null;
        LinkedHashSet<Long> out = new LinkedHashSet<>((int) Math.min(area, Integer.MAX_VALUE));
        for (int x = ox; x < ox + w; x++) {
            for (int z = oz; z < oz + d; z++) {
                if (MassBooleanComposition.inPackRange2(x, z)) {
                    out.add(MassBooleanComposition.pack2(x, z));
                }
            }
        }
        return out;
    }

    static Set<Long> expandOverhang(Set<Long> core, int overhang) {
        if (core == null || core.isEmpty() || overhang <= 0) {
            return core == null ? Set.of() : Set.copyOf(core);
        }
        long work = (long) core.size() * (2L * overhang + 1) * (2L * overhang + 1);
        if (work > MAX_EXPAND_WORK || core.size() > MAX_MASK_CELLS) return null;
        LinkedHashSet<Long> out = new LinkedHashSet<>(core);
        for (long k : core) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            for (int dx = -overhang; dx <= overhang; dx++) {
                for (int dz = -overhang; dz <= overhang; dz++) {
                    int nx = x + dx;
                    int nz = z + dz;
                    if (MassBooleanComposition.inPackRange2(nx, nz)) {
                        out.add(MassBooleanComposition.pack2(nx, nz));
                    }
                }
            }
        }
        if (out.size() > MAX_MASK_CELLS) return null;
        return out;
    }

    private static int[] aabbOf(Set<Long> cells) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        if (minX == Integer.MAX_VALUE) return new int[]{0, -1, 0, -1};
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static Set<Long> explicitMask(Component roof, String key) {
        if (roof == null || roof.params() == null) return Set.of();
        Object raw = roof.params().get(key);
        if (!(raw instanceof java.util.Collection<?> col) || col.isEmpty()) return Set.of();
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (Object o : col) {
            if (o instanceof Number n) out.add(n.longValue());
        }
        return out;
    }

    private static boolean ridgeAlongDepth(Map<String, Object> params, int width, int depth) {
        return RoofGeometryContract.ridgeAlongDepth(params,width,depth);
    }

    private static String param(Component c, String... keys) {
        if (c == null || c.params() == null) return "";
        for (String k : keys) {
            Object v = c.params().get(k);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v).trim();
        }
        return "";
    }

    private static int intParam(Component c, int fallback, String... keys) {
        if (c == null || c.params() == null) return fallback;
        for (String k : keys) {
            Object v = c.params().get(k);
            if (v instanceof Number n) return n.intValue();
            if (v != null) {
                try {
                    return Integer.parseInt(String.valueOf(v).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return fallback;
    }
}
