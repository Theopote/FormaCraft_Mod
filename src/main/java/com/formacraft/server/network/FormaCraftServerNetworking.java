package com.formacraft.server.network;

import com.formacraft.FormacraftMod;
import com.formacraft.common.component.ComponentCatalog;
import com.formacraft.common.component.ComponentDefinition;
import com.formacraft.common.component.ComponentIds;
import com.formacraft.common.component.ComponentStorage;
import com.formacraft.common.json.JsonUtil;
import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.network.FormaCraftNetworking;
import com.formacraft.common.patch.BlockPatch;
import com.formacraft.common.patch.PatchExecutor;
import com.formacraft.common.preview.OutlineBlock;
import com.formacraft.server.preview.PreviewStorage;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.UUID;

/**
 * 服务端 C2S 处理器与 S2C 发送辅助方法。
 * Payload 定义与 codec 留在 {@link FormaCraftNetworking}。
 */
public final class FormaCraftServerNetworking {
    /** Same interactive distance used by community placement / patch confirm. */
    public static final double MAX_PATCH_ORIGIN_DISTANCE = 96.0;
    /** Inclusive AABB cell budget for world-selection patch preview (matches client capture cap). */
    public static final long MAX_SELECTION_VOLUME = 64L * 64L * 64L;

    private FormaCraftServerNetworking() {}

    /** Same dedicated-server OP gate as chat builds; sends a client error and returns true when denied. */
    private static boolean denyUnauthorizedBuild(ServerPlayerEntity player, net.minecraft.server.MinecraftServer server) {
        BuildRequestGate.Rejection denied = BuildRequestGate.checkPermission(player, server);
        if (denied == null) return false;
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                denied.message().getString()));
        return true;
    }

    /** @return true when selection AABB exceeds {@link #MAX_SELECTION_VOLUME} (overflow-safe) */
    static boolean selectionVolumeTooLarge(BlockPos min, BlockPos max) {
        if (min == null || max == null) return false;
        long dx = Math.abs((long) max.getX() - min.getX()) + 1L;
        long dy = Math.abs((long) max.getY() - min.getY()) + 1L;
        long dz = Math.abs((long) max.getZ() - min.getZ()) + 1L;
        // D6-06: Guard each axis and partial product against MAX_SELECTION_VOLUME so dx*dy*dz cannot wrap around 2^64.
        if (dx > MAX_SELECTION_VOLUME || dy > MAX_SELECTION_VOLUME || dz > MAX_SELECTION_VOLUME) return true;
        long xy = dx * dy;
        if (xy > MAX_SELECTION_VOLUME) return true;
        return xy > MAX_SELECTION_VOLUME / dz;
    }

    static boolean originTooFar(ServerPlayerEntity player, BlockPos origin) {
        if (player == null || origin == null) return true;
        return player.getBlockPos().getSquaredDistance(origin)
                > MAX_PATCH_ORIGIN_DISTANCE * MAX_PATCH_ORIGIN_DISTANCE;
    }

    public static void registerC2S() {
        FormaCraftNetworking.registerPayloadTypesC2S();
        // 服务端也需要注册 S2C payload types（用于编码回包）。否则可能出现“服务端处理了但发不出包”，客户端只能超时。
        FormaCraftNetworking.registerPayloadTypesS2C();
        ComponentImportHandler.register();
        ComponentLibraryHandler.register();
        ComponentCatalogSync.register();
        CommunityTaskService.register();
        CommunityTaskHandler.register();

        ServerPlayNetworking.registerGlobalReceiver(com.formacraft.common.network.ComponentSourceNetworking.Request.ID,
                (payload, context) -> context.server().execute(() -> {
                    var player = context.player();
                    if (player == null || !ServerPlayNetworking.canSend(player, com.formacraft.common.network.ComponentSourceNetworking.Response.ID)) return;
                    var page = com.formacraft.common.component.ComponentSourceView.query(
                            context.server().getSavePath(WorldSavePath.ROOT), player.getUuid(), payload.assetId(), payload.index());
                    ServerPlayNetworking.send(player, new com.formacraft.common.network.ComponentSourceNetworking.Response(payload.token(), JsonUtil.toJson(page)));
                }));

        // Player disconnect: drop tickets, previews, site state, and request quotas for that player.
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> {
                    ServerPlayerEntity player = handler.getPlayer();
                    if (player != null) {
                        java.util.UUID id = player.getUuid();
                        com.formacraft.server.patch.PatchPreviewService.cancelAll(player);
                        BuildRequestGate.releaseAll(player);
                        PreviewStorage.clear(id);
                        com.formacraft.server.state.PlayerProtectedZoneStorage.clear(id);
                        com.formacraft.server.state.PlayerOutlineStorage.clear(id);
                        OrchestratorProxyHandler.clearPlayer(id);
                        BuildRequestProcessor.clearReferenceUploads(id);
                    }
                });

        // Patch Undo/Redo（服务端执行）
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.PatchUndoPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (denyUnauthorizedBuild(player, context.server())) return;
            if (player.getEntityWorld() instanceof net.minecraft.server.world.ServerWorld sw) {
                var result = com.formacraft.server.build.MutationHistoryFacade.undo(player);
                sendPatchHistoryResult(player, "undo", result);
            }
        }));
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.PatchRedoPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (denyUnauthorizedBuild(player, context.server())) return;
            if (player.getEntityWorld() instanceof net.minecraft.server.world.ServerWorld sw) {
                var result = com.formacraft.server.build.MutationHistoryFacade.redo(player);
                sendPatchHistoryResult(player, "redo", result);
            }
        }));

        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.PatchConfirmPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (denyUnauthorizedBuild(player, context.server())) return;
            com.formacraft.server.patch.PatchPreviewService.confirm(
                    player, payload.previewTicketId(), payload.force());
        }));

        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.OutlineSyncPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (context.server().getPlayerManager().getPlayer(player.getUuid()) != player
                    || denyUnauthorizedBuild(player, context.server())) return;
            com.formacraft.server.state.PlayerOutlineStorage.set(player, payload.outline());
        }));

        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.ProtectedZoneSyncPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (context.server().getPlayerManager().getPlayer(player.getUuid()) != player
                    || denyUnauthorizedBuild(player, context.server())) return;
            com.formacraft.server.state.PlayerProtectedZoneStorage.set(player, payload.zones());
        }));

        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.RequestPatchPreviewPayload.ID, (payload, context) -> CommunityPlacementHandler.dispatch(payload,context,() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (denyUnauthorizedBuild(player, context.server())) return;
            CommunityPlacementHandler.invalidate(context.server(),player.getUuid());
            if (!(player.getEntityWorld() instanceof net.minecraft.server.world.ServerWorld sw)) return;

            BlockPos origin = payload.origin();
            if (origin == null) return;
            if (originTooFar(player, origin)) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                        "预览位置无效或过远"));
                return;
            }
            if (selectionVolumeTooLarge(payload.selectionMin(), payload.selectionMax())) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildErrorPayload(
                        "选区过大（超过 " + MAX_SELECTION_VOLUME + " 格）"));
                return;
            }

            String worldKey = com.formacraft.server.generation.typology.builder.PalacePreviewPlan.worldKeyOf(sw);
            com.formacraft.server.preview.GenerationRequestContext.begin(
                    player.getUuid(), worldKey, origin);
            try {
                List<BlockPatch> rawPatches;
                String componentId = payload.componentId();
                if (componentId != null && !componentId.isBlank()) {
                    if (ComponentIds.tryNormalizeLoadId(componentId.trim()) == null) {
                        FormacraftMod.LOGGER.warn("Patch preview request: invalid component id {}", componentId);
                        return;
                    }
                    java.nio.file.Path worldDir = context.server().getSavePath(WorldSavePath.ROOT);
                    ComponentDefinition def = ComponentStorage.loadComponent(worldDir, componentId.trim(), player.getUuid());
                    if (def == null) {
                        FormacraftMod.LOGGER.warn("Patch preview request: unknown component {}", componentId);
                        return;
                    }
                    long seed = origin.asLong();
                    rawPatches = com.formacraft.server.patch.ComponentPatchPreviewBuilder.fromComponentDefinition(
                            def,
                            com.formacraft.server.patch.ComponentPatchPreviewBuilder.parseFacing(payload.facing()),
                            com.formacraft.server.patch.ComponentPatchPreviewBuilder.parseMirror(payload.mirror()),
                            payload.semanticSkin(),
                            payload.semanticStyleId(),
                            seed
                    );
                } else {
                    rawPatches = com.formacraft.server.patch.ComponentPatchPreviewBuilder.fromWorldSelection(
                            sw, origin, payload.selectionMin(), payload.selectionMax());
                }

                if (rawPatches == null || rawPatches.isEmpty()) return;

                List<ProtectedZone> zones = com.formacraft.server.state.PlayerProtectedZoneStorage.get(player);
                if (!com.formacraft.server.state.PlayerProtectedZoneStorage.hasSnapshot(player.getUuid())
                        && payload.protectedZones() != null && !payload.protectedZones().isEmpty()) {
                    com.formacraft.server.state.PlayerProtectedZoneStorage.set(player, payload.protectedZones());
                    zones = com.formacraft.server.state.PlayerProtectedZoneStorage.get(player);
                }

                com.formacraft.server.preview.PreviewTicket ticket = com.formacraft.server.patch.PatchPreviewService.issuePreview(
                        player,
                        origin,
                        rawPatches,
                        zones,
                        com.formacraft.server.state.PlayerOutlineStorage.get(player),
                        payload.restrictToSelection(),
                        payload.selectionMin(),
                        payload.selectionMax(),
                        !payload.autoConfirm()
                );

                if (ticket != null && payload.autoConfirm()) {
                    com.formacraft.server.patch.PatchPreviewService.confirm(player, ticket.id());
                }
            } finally {
                com.formacraft.server.preview.GenerationRequestContext.clear();
            }
        }));

        // Component Library: 保存构件（客户端 -> 服务端）
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.ComponentSavePayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            net.minecraft.server.MinecraftServer server = context.server();
            if (server == null) return;

            net.minecraft.text.Text writeDenied = ComponentWriteGate.tryAdmit(player);
            if (writeDenied != null) {
                sendComponentSaveAck(player, "", "", false, writeDenied.getString());
                return;
            }

            String json = payload.json();
            if (json == null || json.isBlank()) {
                sendComponentSaveAck(player, "", "", false, "保存构件失败：空数据");
                return;
            }
            if (json.length() > com.formacraft.common.component.ComponentIds.MAX_JSON_CHARS) {
                sendComponentSaveAck(player, "", "", false,
                        "保存构件失败：JSON 过大（>" + com.formacraft.common.component.ComponentIds.MAX_JSON_CHARS + " 字符）");
                return;
            }

            ComponentDefinition def;
            try {
                def = JsonUtil.fromJson(json, ComponentDefinition.class);
            } catch (Throwable t) {
                sendComponentSaveAck(player, "", "", false, "保存构件失败：JSON 解析失败");
                return;
            }
            if (def == null || def.id == null || def.id.isBlank()) {
                sendComponentSaveAck(player, "", "", false, "保存构件失败：缺少 id");
                return;
            }

            String safeId;
            try {
                safeId = com.formacraft.common.component.ComponentIds.validateComponentId(def.id);
                def.id = safeId;
            } catch (IllegalArgumentException e) {
                sendComponentSaveAck(player, def.id, def.name, false, "保存构件失败：" + e.getMessage());
                return;
            }

            if (def.blocks != null && def.blocks.size() > com.formacraft.common.component.ComponentIds.MAX_BLOCKS) {
                sendComponentSaveAck(player, safeId, def.name, false,
                        "保存构件失败：方块数量过多（>" + com.formacraft.common.component.ComponentIds.MAX_BLOCKS + "）");
                return;
            }

            java.nio.file.Path worldDir = server.getSavePath(WorldSavePath.ROOT);
            boolean dedicated = server.isDedicated();
            boolean op = player.hasPermissionLevel(2);
            ComponentStorage.SaveContext saveCtx =
                    ComponentStorage.SaveContext.forPlayer(worldDir, player.getUuid(), dedicated, op);

            com.formacraft.common.component.ComponentCapturePersistence.Saved saved;
            try {
                saved = com.formacraft.common.component.ComponentCapturePersistence.save(def, player.getUuid(), saveCtx,
                        com.formacraft.common.component.ComponentPackageIO.currentEnvironment(), java.util.Map.of());
            } catch (Throwable t) {
                FormacraftMod.LOGGER.error("Failed to save component {}", def.id, t);
                sendComponentSaveAck(player, def.id, def.name, false, "保存构件失败：" + t.getMessage());
                return;
            }

            byte[] thumbnailPng = payload.thumbnailPng();
            if (saved.isNew() && thumbnailPng != null && thumbnailPng.length > 0) {
                if (thumbnailPng.length > ComponentStorage.MAX_THUMBNAIL_BYTES) {
                    FormacraftMod.LOGGER.warn(
                            "Rejected oversized thumbnail for component {} ({} bytes > {})",
                            def.id, thumbnailPng.length, ComponentStorage.MAX_THUMBNAIL_BYTES);
                } else {
                    try {
                        ComponentStorage.saveThumbnail(saveCtx, saved.imported().assetId(), thumbnailPng);
                    } catch (Throwable t) {
                        FormacraftMod.LOGGER.warn("Failed to save thumbnail for component {}: {}", def.id, t.getMessage());
                    }
                }
            }

            sendComponentSaveAck(player, saved.imported().assetId(), saved.displayName(), true, saved.message(saveCtx.writeGlobal()));

            ComponentCatalog cat = ComponentStorage.loadCatalogWithSockets(worldDir, player.getUuid());
            String catJson = JsonUtil.toJson(cat);
            ComponentCatalogSync.send(player, catJson);
        }));

        // Component Library: 请求 catalog（客户端 -> 服务端）
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.ComponentCatalogRequestPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            net.minecraft.server.MinecraftServer server = context.server();
            if (server == null) return;

            java.nio.file.Path worldDir = server.getSavePath(WorldSavePath.ROOT);
            ComponentCatalog cat = ComponentStorage.loadCatalogWithSockets(worldDir, player.getUuid());
            String catJson = JsonUtil.toJson(cat);
            ComponentCatalogSync.send(player, catJson);
        }));

        // Multiplayer: client asks server to call orchestrator /models or /summarize with server secret.
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.OrchestratorProxyRequestPayload.ID,
                (payload, context) -> {
                    ServerPlayerEntity player = context.player();
                    if (player == null || context.server() == null) return;
                    OrchestratorProxyHandler.handleAsync(context.server(), player, payload);
                });

        // Component Library: 请求单个构件定义（客户端 -> 服务端）
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.ComponentGetRequestPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            net.minecraft.server.MinecraftServer server = context.server();
            if (server == null) return;

            String id = payload.id();
            if (id == null || id.isBlank()) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ComponentDefinitionPayload(""));
                return;
            }
            if (com.formacraft.common.component.ComponentIds.tryNormalizeLoadId(id.trim()) == null) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ComponentDefinitionPayload(""));
                return;
            }

            java.nio.file.Path worldDir = server.getSavePath(WorldSavePath.ROOT);
            ComponentDefinition def = ComponentStorage.loadComponent(worldDir, id.trim(), player.getUuid());
            if (def == null) {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ComponentDefinitionPayload(""));
                return;
            }
            String defJson = JsonUtil.toJson(def);
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ComponentDefinitionPayload(defJson));
        }));

        // 预览位置微调（服务端执行）
        ServerPlayNetworking.registerGlobalReceiver(FormaCraftNetworking.PreviewAdjustPayload.ID, (payload, context) -> context.server().execute(() -> {
            ServerPlayerEntity player = context.player();
            if (player == null) return;
            if (denyUnauthorizedBuild(player, context.server())) return;
            if (!PreviewStorage.hasPreview(player)) {
                try {
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload("当前没有可调整的预览。"));
                } catch (Throwable t) {
                    FormacraftMod.LOGGER.warn("[FormaCraftServerNetworking] Failed to send preview-adjust status to player {}", player.getName().getString(), t);
                }
                return;
            }
            com.formacraft.common.build.GeneratedStructure structure = PreviewStorage.getStructure(player);
            if (structure == null || structure.getBlocks() == null || structure.getBlocks().isEmpty()) {
                try {
                    ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload("预览结构为空，无法调整。"));
                } catch (Throwable t) {
                    FormacraftMod.LOGGER.warn("[FormaCraftServerNetworking] Failed to send empty-preview status to player {}", player.getName().getString(), t);
                }
                return;
            }

            net.minecraft.server.world.ServerWorld adjustWorld =
                    player.getEntityWorld() instanceof net.minecraft.server.world.ServerWorld sw ? sw : null;
            var outcome = com.formacraft.server.preview.PreviewStructureShifter.evaluateAdjust(
                    structure,
                    payload.dx(),
                    payload.dy(),
                    payload.dz(),
                    adjustWorld,
                    PreviewStorage.getBuildingSpec(player));
            if (outcome.statusMessage() == null) {
                return;
            }

            if (outcome.applied()) {
                PreviewStorage.updateStructure(player, outcome.structure());
                PreviewStorage.setPreview(player, true);
                if (outcome.report() != null) {
                    PreviewStorage.storeQualityReport(player, outcome.report());
                }
                List<OutlineBlock> outline =
                        com.formacraft.server.preview.OutlineGenerator.fromPlannedBlocks(
                                outcome.structure().getBlocks());
                sendPreviewOutline(player, outline, outcome.structure());
                sendPreviewOrigin(player, outcome.structure().getOrigin());

                Object layout = PreviewStorage.getSkeletonLayout(player);
                if (layout != null) {
                    java.util.Map<String, Object> extra = new java.util.HashMap<>();
                    extra.put("skeletonLayout", layout);
                    sendPreviewSkeleton(player, outcome.structure().getOrigin(), extra);
                }
            }
            // FATAL：不更新结构/轮廓，保留原预览；仍把失败报告发给玩家便于理解原因

            final String statusMsg = outcome.statusMessage();
            try {
                ServerPlayNetworking.send(player, new FormaCraftNetworking.ResponseBuildStatusPayload(statusMsg));
            } catch (Throwable t) {
                FormacraftMod.LOGGER.warn("[FormaCraftServerNetworking] Failed to send preview-adjusted status to player {}", player.getName().getString(), t);
            }
        }));
    }

    private static void sendComponentSaveAck(
            ServerPlayerEntity player,
            String id,
            String name,
            boolean success,
            String message
    ) {
        if (player == null) {
            return;
        }
        try {
            ServerPlayNetworking.send(player, new FormaCraftNetworking.ComponentSaveAckPayload(
                    id == null ? "" : id,
                    name == null ? "" : name,
                    success,
                    message == null ? "" : message
            ));
        } catch (Throwable t) {
            FormacraftMod.LOGGER.warn("[FormaCraftNetworking] Failed to send ComponentSaveAck componentId={} player={}",
                    id, player.getName().getString(), t);
        }
    }

    /** 服务端下发 Patch 预览（含 PreviewTicket id）。 */
    public static void sendPatchPreview(
            ServerPlayerEntity player,
            UUID ticketId,
            BlockPos origin,
            List<BlockPatch> accepted,
            List<BlockPatch> rejected
    ) {
        if (player == null || ticketId == null || origin == null) return;
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PatchPreviewPayload(
                ticketId,
                origin,
                accepted != null ? accepted : List.of(),
                rejected != null ? rejected : List.of()
        ));
    }

    /** 服务端下发 Patch 应用结果（供 BuildConfirmPanel / Chat 展示）。 */
    public static void sendPatchApplyResult(ServerPlayerEntity player, PatchExecutor.ApplyResult result) {
        if (player == null || result == null) return;
        java.util.UUID id = player.getUuid();
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PatchApplyResultPayload(
                "apply",
                result.applied(),
                result.skippedWorldHeight(),
                result.skippedUnloaded(),
                result.skippedIllegal(),
                result.summaryZh(),
                com.formacraft.server.build.MutationHistoryFacade.canUndo(id),
                com.formacraft.server.build.MutationHistoryFacade.canRedo(id)
        ));
    }

    /** 事务结果：摘要含 BuildExecutionStatus（成功 / 拒绝 / 回滚 / 回滚不完整）。 */
    public static void sendPatchApplyResult(
            ServerPlayerEntity player,
            com.formacraft.common.patch.WorldPatchTransaction.Result result
    ) {
        if (player == null || result == null) return;
        java.util.UUID id = player.getUuid();
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PatchApplyResultPayload(
                "apply",
                result.applied(),
                result.skippedWorldHeight(),
                result.skippedUnloaded(),
                result.skippedIllegal(),
                result.summaryZh(),
                com.formacraft.server.build.MutationHistoryFacade.canUndo(id),
                com.formacraft.server.build.MutationHistoryFacade.canRedo(id)
        ));
    }

    /**
     * 服务端下发 Patch 撤销/重做结果。
     * @param operation "undo" 或 "redo"
     */
    public static void sendPatchHistoryResult(ServerPlayerEntity player, String operation,
            com.formacraft.common.patch.history.PatchReplayHistory.ReplayResult result) {
        if (player == null || result == null) return;
        var id = player.getUuid();
        String verb = "undo".equals(operation) ? "撤销" : "重做";
        String summary = result.summaryZh(verb);
        if (!result.available()) {
            summary = summary + "（会话内历史，停服后清空）";
        }
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PatchApplyResultPayload(
                operation, result.changed(), 0, result.blocked(), 0,
                summary,
                com.formacraft.server.build.MutationHistoryFacade.canUndo(id),
                com.formacraft.server.build.MutationHistoryFacade.canRedo(id)));
    }

    public static void sendPatchHistoryResult(ServerPlayerEntity player, String operation, int changed) {
        if (player == null) return;
        java.util.UUID id = player.getUuid();
        boolean ok = changed >= 0;
        String verb = "undo".equals(operation) ? "撤销" : "重做";
        String summary = ok
                ? ("已" + verb + " " + changed + " 个方块")
                : ("没有可" + verb + "的修改（会话内历史，停服后清空）");
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PatchApplyResultPayload(
                operation,
                ok ? changed : 0,
                0, 0, 0,
                summary,
                com.formacraft.server.build.MutationHistoryFacade.canUndo(id),
                com.formacraft.server.build.MutationHistoryFacade.canRedo(id)
        ));
    }

    /**
     * 服务端发送预览线框
     * @param player 目标玩家
     * @param blocks 预览线框方块列表
     */
    public static void sendPreviewOutline(ServerPlayerEntity player, List<OutlineBlock> blocks) {
        sendPreviewOutline(player,blocks,null);
    }

    public static void sendPreviewOutline(ServerPlayerEntity player,List<OutlineBlock> blocks,
                                          com.formacraft.common.build.GeneratedStructure structure) {
        // Ordinary outlines replace the comparison controls on the client.
        var choice = PreviewStorage.hallChoice(player.getUuid());
        if (choice != null) PreviewStorage.dismissHallChoice(player.getUuid(), choice.token());
        var feedback=structure==null || blocks.isEmpty() ? com.formacraft.common.preview.HallFeedback.EMPTY
                : com.formacraft.server.generation.typology.builder.HallGeometryAudit.preview(structure.getBlocks());
        ServerPlayNetworking.send(player,new FormaCraftNetworking.PreviewOutlinePayload(blocks,feedback));
    }

    /**
     * 服务端发送预览原点更新
     * @param player 目标玩家
     * @param origin 预览原点
     */
    public static void sendPreviewOrigin(ServerPlayerEntity player, BlockPos origin) {
        if (player == null || origin == null) return;
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PreviewOriginPayload(origin));
    }

    /**
     * 服务端发送骨架预览（J-layer skeleton layout）。
     * @param player 目标玩家
     * @param origin 预览原点（世界坐标）
     * @param extra  任意 spec.extra（期望包含 skeletonLayout）
     */
    public static void sendPreviewSkeleton(ServerPlayerEntity player, BlockPos origin, java.util.Map<String, Object> extra) {
        if (player == null || origin == null || extra == null) return;
        Object sk = extra.get("skeletonLayout");
        if (sk == null) return;
        PreviewStorage.setSkeletonLayout(player, sk);

        java.util.Map<String, Object> payload = new java.util.HashMap<>();
        java.util.Map<String, Object> o = new java.util.HashMap<>();
        o.put("x", origin.getX());
        o.put("y", origin.getY());
        o.put("z", origin.getZ());
        payload.put("origin", o);
        payload.put("skeletonLayout", sk);

        String json = JsonUtil.toJson(payload);
        if (json == null) json = "";
        ServerPlayNetworking.send(player, new FormaCraftNetworking.PreviewSkeletonPayload(json));
    }

    /**
     * 服务端清除预览
     * @param player 目标玩家
     */
    public static void sendClearOutline(ServerPlayerEntity player) {
        ServerPlayNetworking.send(player, new FormaCraftNetworking.ClearOutlinePayload());
    }

}
