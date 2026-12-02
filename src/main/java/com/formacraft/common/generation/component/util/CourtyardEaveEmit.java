package com.formacraft.common.generation.component.util;

import com.formacraft.common.patch.BlockPatch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * First-batch inner/outer eave execution (Phase 02.4.2.4-C Task C5/C6).
 * <p>
 * Emits overhang PLACE candidates only into capability-allowed probe cells.
 * Does not expand JunctionGrantIndex. Writer must be the owning roof component.
 * Classification: GEOMETRY / HARD_CONSTRAINT.
 */
public final class CourtyardEaveEmit {
    private CourtyardEaveEmit() {}

    public record Candidate(
            String writerId,
            List<BlockPatch> patches,
            Set<Long> probeCells,
            String detail
    ) {
        public Candidate {
            writerId = writerId == null ? "" : writerId;
            patches = patches == null ? List.of() : List.copyOf(patches);
            probeCells = probeCells == null ? Set.of() : Set.copyOf(probeCells);
            detail = detail == null ? "" : detail;
        }
    }

    /**
     * Build eave overhang patches at {@code eaveY} using {@code blockState}.
     * Only cells in capability allowed outer/inner probe sets are emitted.
     */
    public static Candidate emit(
            String writerId,
            CourtyardEaveCapability.Report capability,
            int eaveY,
            String blockState,
            int thickness
    ) {
        if (capability == null || capability.anyDenied()
                && capability.allowedOuterProbes().isEmpty()
                && capability.allowedInnerProbes().isEmpty()) {
            return new Candidate(writerId, List.of(), Set.of(), "denied_or_empty");
        }
        if (!MassBooleanComposition.inPackRange3(0, eaveY, 0) && eaveY != 0) {
            // Y alone may still be in range — check per cell below.
        }
        String block = blockState == null || blockState.isBlank()
                ? "minecraft:oak_slab" : blockState;
        int thick = Math.max(1, thickness);
        LinkedHashSet<Long> probes = new LinkedHashSet<>();
        probes.addAll(capability.allowedOuterProbes());
        probes.addAll(capability.allowedInnerProbes());
        List<BlockPatch> patches = new ArrayList<>();
        for (long xz : probes) {
            int x = MassBooleanComposition.unpackX(xz);
            int z = MassBooleanComposition.unpackZ(xz);
            for (int dy = 0; dy < thick; dy++) {
                int y = eaveY - dy;
                if (!MassBooleanComposition.inPackRange3(x, y, z)) continue;
                patches.add(new BlockPatch(BlockPatch.PLACE, x, y, z, block));
            }
        }
        return new Candidate(writerId, patches, probes,
                "eave_patches=" + patches.size() + ";probes=" + probes.size());
    }

    /**
     * Simulate occupancy accept: every candidate PLACE must be absent or same writer.
     * Returns accepted patches or empty on conflict (caller rolls back).
     */
    public static List<BlockPatch> simulateAccept(
            List<BlockPatch> candidates,
            Map<Long, String> occupiedByWriter,
            String writerId
    ) {
        if (candidates == null || candidates.isEmpty()) return List.of();
        Map<Long, String> occ = occupiedByWriter == null
                ? Map.of() : new LinkedHashMap<>(occupiedByWriter);
        String writer = writerId == null ? "" : writerId;
        List<BlockPatch> accepted = new ArrayList<>();
        for (BlockPatch p : candidates) {
            if (p == null || !BlockPatch.PLACE.equals(p.action())) continue;
            if (!MassBooleanComposition.inPackRange3(p.dx(), p.dy(), p.dz())) {
                return List.of(); // refuse out-of-pack
            }
            long key = MassBooleanComposition.pack3(p.dx(), p.dy(), p.dz());
            String owner = occ.get(key);
            if (owner != null && !owner.equalsIgnoreCase(writer)) {
                return List.of(); // foreign collision → full refuse
            }
            occ.put(key, writer);
            accepted.add(p);
        }
        return List.copyOf(accepted);
    }
}
