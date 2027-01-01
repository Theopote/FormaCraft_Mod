package com.formacraft.server.network;

import com.formacraft.common.model.request.FormaRequest;
import com.formacraft.common.network.FormaCraftNetworking;
import com.formacraft.server.generation.typology.builder.HallRepairReview;
import com.formacraft.server.preview.PreviewStorage;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

public final class HallReviewHandler {
    private HallReviewHandler() {}

    /** True transfers release of the request ticket to the async completion. */
    static boolean start(MinecraftServer server,ServerPlayerEntity player,FormaRequest request,BuildRequestGate.Ticket ticket) {
        var structure=PreviewStorage.getStructure(player);
        if(structure==null || !PreviewStorage.hasPreview(player)) {
            reply(player,"请先打开单栋抬梁厅堂或院落预览。");
            return false;
        }
        if(PreviewStorage.hallChoice(player.getUuid())!=null) {
            reply(player,"请先采纳或放弃当前修复方案。");
            return false;
        }
        var review=HallRepairReview.prepare(structure.getBlocks()).orElse(null);
        if(review==null) {
            reply(player,"请单独预览一栋抬梁厅堂或一座院落。");
            return false;
        }
        if(!review.courtyard() && "AI诊断当前院落".equalsIgnoreCase(
                com.formacraft.common.model.request.RequestIntentText.resolve(request).strip())) {
            reply(player,"当前预览是厅堂，请先打开院落预览。");
            return false;
        }
        if(review.trials().isEmpty()) {
            reply(player,review.summary(""));
            return false;
        }
        long generation=PreviewStorage.getPreviewGeneration(player);
        var world=player.getEntityWorld();
        ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseBuildStatusPayload("局部修复试算已完成，正在请求 AI 选择建议…"));
        ticket.advance(BuildRequestGate.RequestState.PLANNING);
        NetworkOrchestratorProvider.get().requestHallReview(request,review.diagnostic())
                .whenComplete((code,error)->server.execute(()->{
                    try {
                        if(!ticket.mayDeliverPreview() || server.getPlayerManager().getPlayer(player.getUuid())!=player) return;
                        if(world!=player.getEntityWorld() || !PreviewStorage.hasPreview(player)
                                || generation!=PreviewStorage.getPreviewGeneration(player)
                                || PreviewStorage.getStructure(player)!=structure) {
                            reply(player,"建筑预览已变化，已丢弃旧诊断。");
                            return;
                        }
                        String selection=error==null?code:"";
                        String summary=review.summary(selection);
                        if(!"NONE".equals(selection)) {
                            var trial=review.trials().stream().filter(t->t.code().equals(selection)).findFirst()
                                    .orElse(review.trials().getFirst());
                            if(HallRepairReview.candidate(structure,trial).isPresent()) {
                                var choice=PreviewStorage.offerHallChoice(player.getUuid(),generation,trial);
                                if(choice!=null) {
                                    show(player,structure,choice);
                                    summary+=" 可切换方案查看差异，采纳后仍需确认施工。";
                                }
                            } else summary+=" 原预览未包含全部目标格，不能采纳。";
                        }
                        reply(player,summary);
                    } finally { BuildRequestGate.release(ticket); }
                }));
        return true;
    }

    private static void show(ServerPlayerEntity player,com.formacraft.common.build.GeneratedStructure structure,
                             PreviewStorage.HallChoice choice) {
        var outline=com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(structure.getBlocks());
        var data=com.formacraft.server.generation.typology.builder.HallGeometryAudit.preview(structure.getBlocks());
        var points=choice.trial().edits().stream().map(com.formacraft.common.build.PlannedBlock::getPos).toList();
        var comparison=new com.formacraft.common.preview.HallFeedback.Comparison(choice.token(),choice.repaired(),points);
        String label=(choice.repaired()?"修复方案":"原方案")+" · 差异 "+points.size()+" 格 · "+data.summary();
        var feedback=new com.formacraft.common.preview.HallFeedback(label,data.notes(),comparison);
        ServerPlayNetworking.send(player,new FormaCraftNetworking.PreviewOutlinePayload(outline,feedback));
    }

    public static int decide(ServerPlayerEntity player,String action,java.util.UUID token) {
        var id=player.getUuid();
        var choice=PreviewStorage.hallChoice(id);
        var original=PreviewStorage.getStructure(player);
        var meta=PreviewStorage.getMeta(player);
        if(choice==null || !choice.token().equals(token) || original==null || meta==null ||
                choice.generation()!=meta.generation() || !PreviewStorage.hasPreview(player)) return 0;
        if(!"discard".equals(action) && !"toggle".equals(action) && !"accept".equals(action)) return 0;
        if(!(player.getEntityWorld() instanceof net.minecraft.server.world.ServerWorld world)
                || !world.getRegistryKey().getValue().equals(meta.dimension())) return 0;
        if("discard".equals(action)) {
            PreviewStorage.dismissHallChoice(id,token);
            resend(player,original);
            return 1;
        }
        if(!PreviewStorage.validatePreview(player) || System.currentTimeMillis()-meta.createdAtMs()>300_000L) {
            player.sendMessage(net.minecraft.text.Text.literal("原预览已失效，请取消后重新生成。"),false);
            return 0;
        }
        if("toggle".equals(action) && choice.repaired()) {
            show(player,original,PreviewStorage.toggleHallChoice(id,token));
            return 1;
        }
        if("accept".equals(action) && !choice.repaired()) return 0;
        var proposed=HallRepairReview.candidate(original,choice.trial()).orElse(null);
        if(proposed==null) {
            player.sendMessage(net.minecraft.text.Text.literal("复核未通过，请放弃修复。"),false);
            return 0;
        }
        if("toggle".equals(action)) {
            show(player,proposed,PreviewStorage.toggleHallChoice(id,token));
            return 1;
        }
        var previous=PreviewStorage.getQualityReport(player);
        var checked=com.formacraft.server.build.quality.GradedQualityChecker.checkStructure(
                proposed,PreviewStorage.getBuildingSpec(player),world,false);
        var site=com.formacraft.server.terrain.SiteImpact.inspect(world,proposed,null);
        if(previous!=null) {
            if(previous.siteFingerprint()!=null && !site.unchanged(previous.siteFingerprint())) {
                player.sendMessage(net.minecraft.text.Text.literal("施工位置已变化，请重新生成。"),false);
                return 0;
            }
            for(var issue:previous.issues()) checked.add(issue);
        }
        site.report(checked);
        if(!checked.recommendApply() || !com.formacraft.server.terrain.SiteSurveyService.surfaceMatches(world,proposed)) {
            player.sendMessage(net.minecraft.text.Text.literal("场地或质量复核未通过，未采纳修复。"),false);
            return 0;
        }
        if(!PreviewStorage.adoptHallChoice(id,token,original,proposed,checked)) return 0;
        resend(player,proposed);
        player.sendMessage(net.minecraft.text.Text.literal("修复已采纳，仅更新预览。请确认后施工。"),false);
        return 1;
    }

    private static void resend(ServerPlayerEntity player,com.formacraft.common.build.GeneratedStructure structure) {
        FormaCraftServerNetworking.sendPreviewOutline(player,
                com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(structure.getBlocks()),structure);
    }

    private static void reply(ServerPlayerEntity player,String text) {
        ServerPlayNetworking.send(player,new FormaCraftNetworking.ResponseClarificationPayload(text));
    }
}
