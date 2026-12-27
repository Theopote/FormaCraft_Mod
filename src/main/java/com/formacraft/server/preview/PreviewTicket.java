package com.formacraft.server.preview;

import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.ConfirmedPlanIdentity;
import com.formacraft.server.build.quality.BuildQualityGate;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Patch 路径预览票据（与 Build {@link PreviewStorage} 并存，PR-4 <strong>不合并</strong>）。
 * <p>
 * 确认时仅接受 ticketId；patches 为 {@link ConfirmedPlanIdentity#toFinalPatches} 冻结集。
 * 不变量见 {@code docs/PREVIEW_UNDO_INVARIANTS.md}。
 * <p>
 * {@code requiresConfirmedPlan=true} 的票据必须在 Confirm 时找到对应
 * {@link com.formacraft.server.generation.typology.builder.PalacePreviewPlan}，
 * 不得降级为普通 Patch 确认。
 * <p>
 * {@link PreviewEditKind#BUILDING_ROOF_MATERIAL} 票据必须在 Confirm 时找到匹配的
 * BuildingEdit Pending，不得因 Pending 丢失而降级为无作用域 Patch。
 */
public record PreviewTicket(
        UUID id,
        UUID playerId,
        Identifier dimension,
        BlockPos origin,
        List<BlockPatch> patches,
        long expiresAtMillis,
        BuildQualityGate.QualitySnapshot quality,
        String planId,
        String patchHash,
        String contextHash,
        Map<BlockPos, String> expectedStates,
        boolean requiresConfirmedPlan,
        UUID generationRequestId,
        PreviewEditKind editKind,
        Constraints constraints
) {
    public record Constraints(com.formacraft.common.buildcontext.OutlineShape outline,
                              List<com.formacraft.common.model.constraint.ProtectedZone> zones) {
        static Constraints current(UUID playerId) {
            return new Constraints(com.formacraft.server.state.PlayerOutlineStorage.getById(playerId),
                    com.formacraft.server.state.PlayerProtectedZoneStorage.get(playerId));
        }
    }

    public boolean constraintsCurrent() {
        return constraints.equals(Constraints.current(playerId));
    }

    public PreviewTicket(UUID id, UUID playerId, Identifier dimension, BlockPos origin,
                         List<BlockPatch> patches, long expiresAtMillis, BuildQualityGate.QualitySnapshot quality,
                         String planId, String patchHash, String contextHash, Map<BlockPos, String> expectedStates,
                         boolean requiresConfirmedPlan, UUID generationRequestId, PreviewEditKind editKind) {
        this(id, playerId, dimension, origin, patches, expiresAtMillis, quality, planId, patchHash,
                contextHash, expectedStates, requiresConfirmedPlan, generationRequestId, editKind,
                Constraints.current(playerId));
    }

    public PreviewTicket {
        patches = patches != null
                ? List.copyOf(ConfirmedPlanIdentity.toFinalPatches(patches))
                : List.of();
        planId = planId == null ? "" : planId;
        patchHash = patchHash == null ? "" : patchHash;
        contextHash = contextHash == null ? "" : contextHash;
        expectedStates = expectedStates == null
                ? Map.of()
                : Map.copyOf(new LinkedHashMap<>(expectedStates));
        editKind = editKind == null ? PreviewEditKind.NONE : editKind;
    }

    /** Backward-compatible constructor (ordinary patch ticket). */
    public PreviewTicket(
            UUID id,
            UUID playerId,
            Identifier dimension,
            BlockPos origin,
            List<BlockPatch> patches,
            long expiresAtMillis,
            BuildQualityGate.QualitySnapshot quality
    ) {
        this(id, playerId, dimension, origin, patches, expiresAtMillis, quality,
                "", "", "", Map.of(), false, null, PreviewEditKind.NONE);
    }

    public boolean isExpired(long nowMillis) {
        return nowMillis > expiresAtMillis;
    }

    public boolean requiresBuildingEditPending() {
        return editKind.requiresBuildingEditPending();
    }

    /** Recompute patch hash from frozen patches; must match {@link #patchHash()}. */
    public boolean patchIntegrityOk() {
        if (patchHash.isBlank()) {
            return true; // legacy tickets
        }
        return patchHash.equals(ConfirmedPlanIdentity.patchHash(patches));
    }

    public String expectedWorldFingerprint() {
        return ConfirmedPlanIdentity.worldStateFingerprint(expectedStates);
    }
}
