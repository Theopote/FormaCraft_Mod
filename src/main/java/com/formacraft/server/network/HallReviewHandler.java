package com.formacraft.server.network;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.FormaCraftNetworking;
import com.formacraft.server.generation.typology.builder.HallRepairReview;
import com.formacraft.server.preview.PreviewStorage;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

final class HallReviewHandler {
    private HallReviewHandler() {}

    /** True transfers release of the request ticket to the async completion. */
    static boolean start(MinecraftServer server,ServerPlayerEntity player,FormaRequest request,BuildRequestGate.Ticket ticket) {
        var structure=PreviewStorage.getStructure(player);
        if(structure==null || !PreviewStorage.hasPreview(player)) {
            reply(player,"请先打开单栋抬梁厅堂的建筑预览。");
            return false;
        }
        var review=HallRepairReview.prepare(structure.getBlocks()).orElse(null);
        if(review==null) {
            reply(player,"本次诊断需要一栋带柱网信息的厅堂，请单独预览该厅堂。");
            return false;
        }
        if(review.trials().isEmpty()) {
            reply(player,review.summary(""));
            return false;
        }
        long generation=PreviewStorage.getPreviewGeneration(player);
        var world=player.getEntityWorld();
        ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildStatusPayload("厅堂局部试算已完成，正在请求 AI 选择建议…"));
        ticket.advance(BuildRequestGate.RequestState.PLANNING);
        NetworkOrchestratorProvider.get().requestHallReview(request,review.diagnostic())
                .whenComplete((code,error)->server.execute(()->{
                    try {
                        if(!ticket.mayDeliverPreview() || server.getPlayerManager().getPlayer(player.getUuid())!=player) return;
                        if(world!=player.getEntityWorld() || !PreviewStorage.hasPreview(player)
                                || generation!=PreviewStorage.getPreviewGeneration(player)
                                || PreviewStorage.getStructure(player)!=structure) {
                            reply(player,"厅堂预览已变化，已丢弃旧诊断。");
                            return;
                        }
                        reply(player,review.summary(error==null?code:""));
                    } finally { BuildRequestGate.release(ticket); }
                }));
        return true;
    }

    private static void reply(ServerPlayerEntity player,String text) {
        ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseClarificationPayload(text));
    }
}
