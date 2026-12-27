package com.formacraft.server.command;

import com.formacraft.common.preview.OutlineBlock;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.model.blueprint.Blueprint;
import com.formacraft.common.model.city.CitySpec;
import com.formacraft.common.model.build.BuildingSpec;
import com.formacraft.common.model.composite.CompositeSpec;
import com.formacraft.server.network.FormaCraftServerNetworking;
import com.formacraft.server.network.BuildRequestGate;
import com.formacraft.server.build.BuildExecutionService;
import com.formacraft.common.build.GeneratedStructure;
import com.formacraft.server.city.CityBuilder;
import com.formacraft.server.generation.GenerationHub;
import com.formacraft.server.generation.structure.StructureGenerator;
import com.formacraft.server.generation.structure.composite.CompositeStructureGenerator;
import com.formacraft.server.orchestrator.OrchestratorClient;
import com.formacraft.server.build.quality.BuildQualityReport;
import com.formacraft.server.preview.OutlineGenerator;
import com.formacraft.server.preview.PreviewStorage;
import com.formacraft.server.state.PlayerSpecRepository;
import com.formacraft.server.storage.BlueprintStorage;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.util.List;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

/**
 * FormaCraft 命令系统
 */
public class FormaCraftCommands {
    private static final java.util.Set<CommandDispatcher<ServerCommandSource>> REGISTERED_DISPATCHERS =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        // Each integrated server/world (and datapack reload) owns a new dispatcher.
        // Deduplicate callbacks for that dispatcher only, never for the whole JVM.
        synchronized (REGISTERED_DISPATCHERS) {
            if (!REGISTERED_DISPATCHERS.add(dispatcher)) return;
        }

        StyleVisualCases.register(dispatcher);
        BuildingAssetCommands.register(dispatcher);
        CommunityServiceCommands.register(dispatcher);
        PortableBackupCommands.register(dispatcher);

        // Undo 命令
        dispatcher.register(literal("formacraft_recover")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayer();
                    if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) return 0;
                    var result = com.formacraft.server.build.PatchHistoryManager.recover(world, player.getUuid());
                    String message = result.available() ? result.summaryZh("恢复局部修改")
                            : "当前会话没有可重试的局部修改。";
                    player.sendMessage(Text.literal(message), false);
                    return result.complete() ? 1 : 0;
                }));

        dispatcher.register(literal("formacraft_undo")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(
                                Text.literal("Only players can use this command.")
                        );
                        return 0;
                    }

                    var result = com.formacraft.server.build.MutationHistoryFacade.undo(player);
                    String summary = result.summaryZh("撤销");
                    if (!result.available()) {
                        summary = summary + "（会话内历史，停服后清空）";
                    }
                    if (!result.complete()) {
                        ctx.getSource().sendError(Text.literal(summary));
                    } else {
                        String finalSummary = summary;
                        ctx.getSource().sendFeedback(() -> Text.literal(finalSummary), true);
                    }
                    return result.complete() ? 1 : 0;
                }));

        dispatcher.register(literal("formacraft_redo")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }
                    var result = com.formacraft.server.build.MutationHistoryFacade.redo(player);
                    String summary = result.summaryZh("重做");
                    if (!result.available()) {
                        summary = summary + "（会话内历史，停服后清空）";
                    }
                    if (!result.complete()) {
                        ctx.getSource().sendError(Text.literal(summary));
                    } else {
                        String finalSummary = summary;
                        ctx.getSource().sendFeedback(() -> Text.literal(finalSummary), true);
                    }
                    return result.complete() ? 1 : 0;
                }));

        dispatcher.register(literal("formacraft_cancel_build")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }
                    if (!(player.getEntityWorld() instanceof ServerWorld sw)) return 0;
                    int n = BuildExecutionService.getInstance().cancelBuildsForPlayer(player.getUuid(), sw);
                    ctx.getSource().sendFeedback(() -> Text.literal(
                            n > 0
                                    ? ("已取消 " + n + " 个建造任务；已落地方块可撤销（会话内有效，停服清空；进行中任务停服不恢复）")
                                    : "没有进行中的建造任务"), true);
                    return n;
                }));

        // Memory 提交诊断与手动恢复入口
        dispatcher.register(literal("formacraft_memory_commit")
                .requires(source -> source.hasPermissionLevel(2))
                .executes(ctx -> {
                    var service = BuildExecutionService.getInstance();
                    var failed = service.failedMemoryCommits();
                    if (failed.isEmpty()) {
                        ctx.getSource().sendFeedback(() -> Text.literal("没有需要人工处理的建筑记忆提交"), false);
                        return 0;
                    }
                    ctx.getSource().sendFeedback(() -> Text.literal(
                            "待处理建筑记忆提交 " + failed.size() + " 条：" + failed.stream()
                                    .map(r -> r.memoryUuid + "[" + r.dimension + "]")
                                    .limit(10).toList()), false);
                    return failed.size();
                })
                .then(literal("retry").executes(ctx -> {
                    int n = BuildExecutionService.getInstance().retryFailedMemoryCommits();
                    ctx.getSource().sendFeedback(() -> Text.literal(
                            n > 0 ? ("已重新排队 " + n + " 条建筑记忆提交") : "没有可重试的建筑记忆提交"), true);
                    return n;
                })));

        // 预览命令
        dispatcher.register(literal("forma_preview")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.translatable("formacraft.command.players_only"));
                        return 0;
                    }

                    GeneratedStructure structure = PreviewStorage.getStructure(player);
                    if (structure == null) {
                        ctx.getSource().sendError(Text.translatable("formacraft.command.preview.no_structure"));
                        return 0;
                    }

                    // 生成预览线框
                    List<OutlineBlock> outline = OutlineGenerator.fromPlannedBlocks(structure.getBlocks());
                    
                    // 发送到客户端
                    FormaCraftServerNetworking.sendPreviewOutline(player, outline, structure);
                    PreviewStorage.setPreview(player, true);

                    ctx.getSource().sendFeedback(
                            () -> Text.translatable("formacraft.command.preview.showing"),
                            false
                    );
                    return 1;
                }));

        // 确认建造命令（专用服复验建造权限；降权后不得再 force 落盘）
        dispatcher.register(literal("forma_hall_review")
                .requires(source -> source.getEntity() instanceof ServerPlayerEntity && FormaCommandPermissions.mayBuild(source))
                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder.<net.minecraft.server.command.ServerCommandSource,String>argument(
                        "action",com.mojang.brigadier.arguments.StringArgumentType.word())
                    .then(net.minecraft.server.command.CommandManager.argument("token",net.minecraft.command.argument.UuidArgumentType.uuid())
                        .executes(ctx -> com.formacraft.server.network.HallReviewHandler.decide(
                                (ServerPlayerEntity)ctx.getSource().getEntity(),
                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx,"action"),
                                net.minecraft.command.argument.UuidArgumentType.getUuid(ctx,"token"))))));

        dispatcher.register(literal("forma_confirm")
                .requires(source -> source.getEntity() instanceof ServerPlayerEntity
                        && FormaCommandPermissions.mayBuild(source))
                .executes(ctx -> executeFormaConfirm(ctx.getSource(), false))
                .then(literal("force")
                        .executes(ctx -> executeFormaConfirm(ctx.getSource(), true))));

        // 取消预览命令：始终允许玩家清理自己的预览，不要求建造权限
        dispatcher.register(literal("forma_cancel")
                .requires(source -> source.getEntity() instanceof ServerPlayerEntity)
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.translatable("formacraft.command.players_only"));
                        return 0;
                    }

                    // 清除预览 + 该玩家所有 Patch Ticket / 绑定计划
                    FormaCraftServerNetworking.sendClearOutline(player);
                    PreviewStorage.setPreview(player, false);
                    PreviewStorage.clear(player);
                    com.formacraft.server.patch.PatchPreviewService.cancelAll(player);
                    // Cancel in-flight build requests so a late result cannot overwrite the preview.
                    int cancelledRequests = BuildRequestGate.cancelAllInFlight(player);
                    if (cancelledRequests > 0) {
                        ctx.getSource().sendFeedback(
                                () -> Text.literal("已取消 " + cancelledRequests + " 个进行中的生成请求。"),
                                false
                        );
                    }

                    ctx.getSource().sendFeedback(
                            () -> Text.translatable("formacraft.command.preview.canceled"),
                            false
                    );
                    return 1;
                }));

        // 编辑城市命令
        dispatcher.register(literal("forma_edit_city")
                .requires(FormaCommandPermissions::mayBuild)
                .then(argument("command", StringArgumentType.greedyString())
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    String editCommand = StringArgumentType.getString(ctx, "command");
                    String cityId = PlayerSpecRepository.getCityId(player);
                    String currentJson = PlayerSpecRepository.getCityJson(player);

                    if (cityId == null || currentJson == null) {
                        ctx.getSource().sendError(Text.literal("No current city spec. Generate a city first."));
                        return 0;
                    }

                    // 调用 Orchestrator 编辑城市
                    if (!(player.getEntityWorld() instanceof ServerWorld serverWorld)) {
                        ctx.getSource().sendError(Text.literal("Cannot edit city in this world."));
                        return 0;
                    }

                    // D-06: 使用共享配置端点 + BuildRequestGate 闸门 + 调用时刻原点 + 显式异常回报
                    final ServerWorld finalServerWorld = serverWorld;
                    final var server = finalServerWorld.getServer();
                    final var admit = com.formacraft.server.network.BuildRequestGate.tryAdmit(player, server);
                    if (admit.rejected()) {
                        ctx.getSource().sendError(admit.rejection().message());
                        return 0;
                    }
                    final var gateTicket = admit.ticket();
                    final BlockPos invokedOrigin = player.getBlockPos().toImmutable();
                    final var invokedDimKey = finalServerWorld.getRegistryKey();
                    final java.util.UUID playerUuid = player.getUuid();
                    boolean asyncStarted = false;
                    try {
                        OrchestratorClient orchestrator = com.formacraft.server.network.NetworkOrchestratorProvider.get();
                        var future = orchestrator.editLegacyCitySpec(cityId, currentJson, editCommand);
                        asyncStarted = true;
                        future.whenCompleteAsync((updatedJson, err) -> {
                                try {
                                    ServerPlayerEntity livePlayer = server.getPlayerManager().getPlayer(playerUuid);
                                    if (!gateTicket.mayDeliverPreview()) {
                                        return;
                                    }
                                    if (err != null || updatedJson == null) {
                                        if (err != null) {
                                            com.formacraft.FormacraftMod.LOGGER.warn("forma_edit_city failed for {}", playerUuid, err);
                                        }
                                        if (livePlayer != null) {
                                            livePlayer.sendMessage(Text.literal("Failed to edit city. Please try again."), false);
                                        }
                                        return;
                                    }
                                    if (livePlayer == null) {
                                        return;
                                    }
                                    if (!(livePlayer.getEntityWorld() instanceof ServerWorld liveWorld)
                                            || !liveWorld.getRegistryKey().equals(invokedDimKey)) {
                                        livePlayer.sendMessage(Text.literal("维度已切换，已取消城市编辑预览。"), false);
                                        return;
                                    }

                                    // 更新 PlayerSpecRepository
                                    PlayerSpecRepository.setCitySpec(livePlayer, cityId, updatedJson);

                                    // 反序列化为 CitySpec
                                    CitySpec updated = JsonUtil.fromJson(updatedJson, CitySpec.class);

                                    // 生成新的结构（使用调用时刻原点）
                                    CityBuilder cityBuilder = new CityBuilder();
                                    GeneratedStructure gs = cityBuilder.generate(updated, invokedOrigin, finalServerWorld);

                                    // 设置玩家 UUID
                                    gs = new GeneratedStructure(
                                            playerUuid,
                                            invokedOrigin,
                                            gs.getDescription(),
                                            gs.getBlocks()
                                    );

                                    // 存储结构用于预览
                                    PreviewStorage.storeStructure(livePlayer, gs);

                                    // 发送预览
                                    List<OutlineBlock> outline = OutlineGenerator.fromPlannedBlocks(gs.getBlocks());
                                    FormaCraftServerNetworking.sendPreviewOutline(livePlayer, outline, gs);
                                    PreviewStorage.setPreview(livePlayer, true);

                                    livePlayer.sendMessage(Text.translatable(
                                            "formacraft.preview.ready.updated_city"),
                                            false);
                                } catch (RuntimeException ex) {
                                    com.formacraft.FormacraftMod.LOGGER.warn("forma_edit_city callback failed for {}", playerUuid, ex);
                                    ServerPlayerEntity livePlayer = server.getPlayerManager().getPlayer(playerUuid);
                                    if (livePlayer != null) {
                                        livePlayer.sendMessage(Text.literal("Failed to apply edited city: " + ex.getMessage()), false);
                                    }
                                } finally {
                                    com.formacraft.server.network.BuildRequestGate.release(gateTicket);
                                }
                            }, server);
                    } finally {
                        if (!asyncStarted) {
                            com.formacraft.server.network.BuildRequestGate.release(gateTicket);
                        }
                    }

                    ctx.getSource().sendFeedback(
                            () -> Text.literal("Editing city..."),
                            false
                    );
                    return 1;
                })));

        // 编辑建筑命令
        dispatcher.register(literal("forma_edit_building")
                .requires(FormaCommandPermissions::mayBuild)
                .then(argument("command", StringArgumentType.greedyString())
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    String editCommand = StringArgumentType.getString(ctx, "command");
                    String buildingId = PlayerSpecRepository.getBuildingId(player);
                    String currentJson = PlayerSpecRepository.getBuildingJson(player);

                    if (buildingId == null || currentJson == null) {
                        ctx.getSource().sendError(Text.literal("No current building spec. Generate a building first."));
                        return 0;
                    }

                    // 调用 Orchestrator 编辑建筑
                    if (!(player.getEntityWorld() instanceof ServerWorld serverWorld)) {
                        ctx.getSource().sendError(Text.literal("Cannot edit building in this world."));
                        return 0;
                    }

                    // D-06: 使用共享配置端点 + BuildRequestGate 闸门 + 调用时刻原点 + 显式异常回报
                    final ServerWorld finalServerWorld = serverWorld;
                    final var server = finalServerWorld.getServer();
                    final var admit = com.formacraft.server.network.BuildRequestGate.tryAdmit(player, server);
                    if (admit.rejected()) {
                        ctx.getSource().sendError(admit.rejection().message());
                        return 0;
                    }
                    final var gateTicket = admit.ticket();
                    final BlockPos invokedOrigin = player.getBlockPos().toImmutable();
                    final var invokedDimKey = finalServerWorld.getRegistryKey();
                    final java.util.UUID playerUuid = player.getUuid();
                    boolean asyncStarted = false;
                    try {
                        OrchestratorClient orchestrator = com.formacraft.server.network.NetworkOrchestratorProvider.get();
                        var future = orchestrator.editLegacyBuildingSpec(buildingId, currentJson, editCommand);
                        asyncStarted = true;
                        future.whenCompleteAsync((updatedJson, err) -> {
                                try {
                                    ServerPlayerEntity livePlayer = server.getPlayerManager().getPlayer(playerUuid);
                                    if (!gateTicket.mayDeliverPreview()) {
                                        return;
                                    }
                                    if (err != null || updatedJson == null) {
                                        if (err != null) {
                                            com.formacraft.FormacraftMod.LOGGER.warn("forma_edit_building failed for {}", playerUuid, err);
                                        }
                                        if (livePlayer != null) {
                                            livePlayer.sendMessage(Text.literal("Failed to edit building. Please try again."), false);
                                        }
                                        return;
                                    }
                                    if (livePlayer == null) {
                                        return;
                                    }
                                    if (!(livePlayer.getEntityWorld() instanceof ServerWorld liveWorld)
                                            || !liveWorld.getRegistryKey().equals(invokedDimKey)) {
                                        livePlayer.sendMessage(Text.literal("维度已切换，已取消建筑编辑预览。"), false);
                                        return;
                                    }

                                    // 更新 PlayerSpecRepository
                                    PlayerSpecRepository.setBuildingSpec(livePlayer, buildingId, updatedJson);

                                    // 反序列化为 BuildingSpec
                                    BuildingSpec updated = JsonUtil.fromJson(updatedJson, BuildingSpec.class);

                                    // 生成新的结构（使用调用时刻原点）
                                    StructureGenerator generator = GenerationHub.routeStructure(updated);
                                    GeneratedStructure gs = generator.generate(updated, invokedOrigin, finalServerWorld);

                                    // 设置玩家 UUID
                                    gs = new GeneratedStructure(
                                            playerUuid,
                                            invokedOrigin,
                                            gs.getDescription(),
                                            gs.getBlocks()
                                    );

                                    // 存储结构用于预览
                                    PreviewStorage.storeStructure(livePlayer, gs);

                                    // 发送预览
                                    List<OutlineBlock> outline = OutlineGenerator.fromPlannedBlocks(gs.getBlocks());
                                    FormaCraftServerNetworking.sendPreviewOutline(livePlayer, outline, gs);
                                    PreviewStorage.setPreview(livePlayer, true);

                                    livePlayer.sendMessage(Text.translatable(
                                            "formacraft.preview.ready.updated_building"),
                                            false);
                                } catch (RuntimeException ex) {
                                    com.formacraft.FormacraftMod.LOGGER.warn("forma_edit_building callback failed for {}", playerUuid, ex);
                                    ServerPlayerEntity livePlayer = server.getPlayerManager().getPlayer(playerUuid);
                                    if (livePlayer != null) {
                                        livePlayer.sendMessage(Text.literal("Failed to apply edited building: " + ex.getMessage()), false);
                                    }
                                } finally {
                                    com.formacraft.server.network.BuildRequestGate.release(gateTicket);
                                }
                            }, server);
                    } finally {
                        if (!asyncStarted) {
                            com.formacraft.server.network.BuildRequestGate.release(gateTicket);
                        }
                    }

                    ctx.getSource().sendFeedback(
                            () -> Text.literal("Editing building..."),
                            false
                    );
                    return 1;
                })));

        // 保存蓝图命令
        dispatcher.register(literal("forma_save_blueprint")
                .requires(FormaCommandPermissions::mayBuild)
                .then(argument("name", StringArgumentType.word())
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    String name = StringArgumentType.getString(ctx, "name");
                    
                    if (!(player.getEntityWorld() instanceof ServerWorld sw)) {
                        ctx.getSource().sendError(Text.literal("Cannot save blueprint in this world."));
                        return 0;
                    }
                    
                    // 尝试获取当前 CitySpec
                    String cityJson = PlayerSpecRepository.getCityJson(player);
                    String type = "CitySpec";
                    String description = "Saved by " + player.getName().getString();
                    
                    // 如果没有 CitySpec，尝试获取 BuildingSpec
                    if (cityJson == null) {
                        String buildingJson = PlayerSpecRepository.getBuildingJson(player);
                        if (buildingJson == null) {
                            ctx.getSource().sendError(Text.literal("No CitySpec/BuildingSpec to save. Generate or load a structure first."));
                            return 0;
                        }
                        type = "BuildingSpec";
                        cityJson = buildingJson;
                    }

                    try {
                        Blueprint bp = new Blueprint();
                        bp.setName(name);
                        bp.setType(type);
                        bp.setDescription(description);
                        bp.setFormatVersion(1);
                        bp.setData(JsonParser.parseString(cityJson));

                        BlueprintStorage.saveBlueprint(sw.getServer(), bp);
                        ctx.getSource().sendFeedback(
                                () -> Text.literal("Blueprint saved: " + name),
                                false
                        );
                        return 1;
                    } catch (IOException e) {
                        ctx.getSource().sendError(Text.literal("Failed to save blueprint: " + e.getMessage()));
                        return 0;
                    }
                })));

        // 加载蓝图命令
        dispatcher.register(literal("forma_load_blueprint")
                .requires(FormaCommandPermissions::mayBuild)
                .then(argument("name", StringArgumentType.word())
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    String name = StringArgumentType.getString(ctx, "name");

                    try {
                        if (!(player.getEntityWorld() instanceof ServerWorld sw2)) {
                            ctx.getSource().sendError(Text.literal("Cannot load blueprint in this world."));
                            return 0;
                        }
                        Blueprint bp = BlueprintStorage.loadBlueprint(sw2.getServer(), name);
                        if (bp == null) {
                            ctx.getSource().sendError(Text.literal("Blueprint not found: " + name));
                            return 0;
                        }

                        if (!(player.getEntityWorld() instanceof ServerWorld serverWorld)) {
                            ctx.getSource().sendError(Text.literal("Cannot load blueprint in this world."));
                            return 0;
                        }

                        // 根据蓝图类型反序列化
                        String dataJson = bp.getData().toString();
                        BlockPos origin = player.getBlockPos();
                        GeneratedStructure gs;

                        switch (bp.getType()) {
                            case "CitySpec" -> {
                                CitySpec city = JsonUtil.fromJson(dataJson, CitySpec.class);

                                // 缓存到玩家当前 spec
                                PlayerSpecRepository.setCitySpec(player, name, dataJson);

                                // 生成结构
                                CityBuilder cityBuilder = new CityBuilder();
                                gs = cityBuilder.generate(city, origin, serverWorld);
                            }
                            case "CompositeSpec" -> {
                                CompositeSpec composite = JsonUtil.fromJson(dataJson, CompositeSpec.class);

                                // 生成结构
                                CompositeStructureGenerator generator = new CompositeStructureGenerator();
                                gs = generator.generate(composite, origin, serverWorld);
                            }
                            case "BuildingSpec" -> {
                                BuildingSpec spec = JsonUtil.fromJson(dataJson, BuildingSpec.class);

                                // 缓存到玩家当前 spec
                                PlayerSpecRepository.setBuildingSpec(player, name, dataJson);

                                // 生成结构
                                StructureGenerator generator = GenerationHub.routeStructure(spec);
                                gs = generator.generate(spec, origin, serverWorld);
                            }
                            case null, default -> {
                                ctx.getSource().sendError(Text.literal("Unknown blueprint type: " + bp.getType()));
                                return 0;
                            }
                        }

                        if (gs == null) {
                            ctx.getSource().sendError(Text.literal("Failed to generate structure from blueprint."));
                            return 0;
                        }

                        // 设置玩家 UUID
                        gs = new GeneratedStructure(
                                player.getUuid(),
                                origin,
                                "Blueprint: " + name,
                                gs.getBlocks()
                        );

                        // 存储结构用于预览
                        PreviewStorage.storeStructure(player, gs);

                        // 发送预览
                        List<OutlineBlock> outline = OutlineGenerator.fromPlannedBlocks(gs.getBlocks());
                        FormaCraftServerNetworking.sendPreviewOutline(player, outline, gs);
                        PreviewStorage.setPreview(player, true);

                        ctx.getSource().sendFeedback(
                                () -> Text.literal("Loaded blueprint: " + name + " (Preview Mode). Use /forma_confirm to build or /forma_cancel to cancel."),
                                false
                        );
                        return 1;
                    } catch (IOException e) {
                        ctx.getSource().sendError(Text.literal("Failed to load blueprint: " + e.getMessage()));
                        return 0;
                    } catch (Exception e) {
                        ctx.getSource().sendError(Text.literal("Error loading blueprint: " + e.getMessage()));
                        com.formacraft.FormacraftMod.LOGGER.error("Error loading blueprint", e);
                        return 0;
                    }
                })));

        // 列出蓝图命令
        dispatcher.register(literal("forma_list_blueprints")
                .requires(FormaCommandPermissions::mayBuild)
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    try {
                        if (!(player.getEntityWorld() instanceof ServerWorld sw3)) {
                            ctx.getSource().sendError(Text.literal("Cannot list blueprints in this world."));
                            return 0;
                        }
                        List<String> list = BlueprintStorage.listBlueprints(sw3.getServer());
                        
                        if (list.isEmpty()) {
                            ctx.getSource().sendFeedback(
                                    () -> Text.literal("No blueprints found."),
                                    false
                            );
                        } else {
                            ctx.getSource().sendFeedback(
                                    () -> Text.literal("Available Blueprints (" + list.size() + "):"),
                                    false
                            );
                            for (String name : list) {
                                player.sendMessage(Text.literal("  - " + name), false);
                            }
                        }
                        return 1;
                    } catch (IOException e) {
                        ctx.getSource().sendError(Text.literal("Failed to list blueprints: " + e.getMessage()));
                        return 0;
                    }
                }));

        // BuildingMass 系统测试命令
        dispatcher.register(literal("formacraft_test_mass")
                .requires(source -> source.hasPermissionLevel(2))
                .executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendError(Text.literal("Only players can use this command."));
                        return 0;
                    }

                    // 运行 BuildingMass 系统测试
                    try {
                        com.formacraft.server.command.diagnostic.BuildingMassSystemTest.runBasicTest();
                        ctx.getSource().sendFeedback(
                                () -> Text.literal("BuildingMass System Test completed. Check server logs for details."),
                                false
                        );
                        return 1;
                    } catch (Exception e) {
                        ctx.getSource().sendError(Text.literal("BuildingMass System Test failed: " + e.getMessage()));
                        com.formacraft.FormacraftMod.LOGGER.error("BuildingMass System Test failed", e);
                        return 0;
                    }
                }));
    }

    private static int executeFormaConfirm(ServerCommandSource source, boolean force) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.translatable("formacraft.command.players_only"));
            return 0;
        }
        // Re-check at execute time: preview may have been created before an OP demotion.
        if (!FormaCommandPermissions.mayBuild(source)) {
            var server = source.getServer();
            int required = com.formacraft.server.config.ServerLlmConfig.requireBuildPermissionLevel(
                    server != null && server.isDedicated());
            source.sendError(Text.translatable("formacraft.build.error.permission", required));
            return 0;
        }

        var result = com.formacraft.server.build.BuildConfirmService.confirm(player, force);
        return switch (result.status()) {
            case NO_PREVIEW -> {
                source.sendError(Text.translatable("formacraft.command.preview.no_active"));
                yield 0;
            }
            case STALE_PREVIEW -> {
                source.sendError(Text.translatable("formacraft.command.confirm.stale_preview"));
                yield 0;
            }
            case WORLD_MISMATCH -> {
                source.sendError(Text.translatable("formacraft.command.confirm.world_mismatch"));
                yield 0;
            }
            case CANNOT_BUILD -> {
                source.sendError(Text.translatable("formacraft.command.build.cannot_build_here"));
                yield 0;
            }
            case OUT_OF_RANGE -> {
                source.sendError(Text.literal("距离预览位置超过 "
                        + (int) com.formacraft.server.build.BuildConfirmService.MAX_CONFIRM_DISTANCE_BLOCKS
                        + " 格，请靠近后重新确认。"));
                yield 0;
            }
            case QUALITY_REJECTED -> {
                BuildQualityReport quality = result.quality();
                var gate = com.formacraft.server.build.quality.BuildQualityGate.decide(quality, force);
                if (gate == com.formacraft.server.build.quality.BuildQualityGate.Decision.DENY_FATAL) {
                    source.sendError(Text.literal(quality != null ? quality.summaryZh() : "质量检查失败"));
                } else {
                    source.sendError(Text.translatable("formacraft.command.confirm.quality_error",
                            quality != null ? quality.summaryZh() : ""));
                }
                yield 0;
            }
            case QUEUE_FULL -> {
                source.sendError(Text.translatable("formacraft.command.confirm.queue_full"));
                yield 0;
            }
            case PREVIEW_IDENTITY_MISMATCH -> {
                source.sendError(Text.translatable("formacraft.command.confirm.stale_preview"));
                yield 0;
            }
            case ACCEPTED -> {
                if (result.forced() && result.quality() != null) {
                    source.sendFeedback(
                            () -> Text.translatable("formacraft.command.confirm.forced",
                                    result.quality().summaryZh()),
                            false
                    );
                }
                source.sendFeedback(
                        () -> Text.translatable("formacraft.command.build.started"),
                        false
                );
                yield 1;
            }
        };
    }
}
