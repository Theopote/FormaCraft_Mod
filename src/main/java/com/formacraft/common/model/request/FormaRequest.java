package com.formacraft.common.model.request;

import net.minecraft.util.math.BlockPos;
import com.formacraft.common.buildcontext.OutlineShape;
import com.formacraft.common.model.constraint.ProtectedZone;

/**
 * 玩家请求数据结构（Minecraft → Python）
 * 发送到后端的请求结构
 */
public class FormaRequest {
    private String requestText;
    /** 可选：玩家原始输入（不含系统拼接），用于 PATCH/编辑模式 */
    private String userMessage;
    /**
     * Optional explicit system prompt. Prefer leaving null so the Python orchestrator
     * assembles the system prompt (avoids client injection / USER REQUEST truncation).
     */
    private String systemPrompt;
    /** Optional explicit user prompt; when null, {@link #userMessage} / {@link #requestText} is used. */
    private String userPrompt;
    /** 可选：BUILD/PATCH/MODIFY_REGION */
    private String promptMode;
    /** 
     * 可选：输出格式（"llmplan" | "buildingspec" | "auto"）
     * - "llmplan": 强制使用 LlmPlan 格式
     * - "buildingspec": 强制使用 BuildingSpec 格式
     * - "auto" / null：统一使用 LlmPlan 主干
     */
    private String outputFormat = "llmplan";
    private BlockPos playerPos;
    private String facing;
    private String dimension;
    private String biome;
    private BlockPos selectionMin;
    private BlockPos selectionMax;
    /** 可选：笔刷选中区域边界（AABB），用于服务端生成阶段约束 */
    private BlockPos brushMin;
    private BlockPos brushMax;
    /** 可选：轮廓/Footprint（用于服务端生成阶段硬裁剪；与客户端 OutlineTool 同源） */
    private OutlineShape outline;
    /** 可选：禁区/保护区（用于服务端生成阶段硬裁剪；与客户端 ProtectedZoneTool 同源） */
    private java.util.List<ProtectedZone> protectedZones;
    /** 可选：路径（PathTool）节点，世界坐标；用于服务端"走廊"硬裁剪与沿线生成（Phase 9） */
    private java.util.List<BlockPos> pathNodes;
    /** 可选：路径走廊半径（水平方块数）；<=0 视为未设置 */
    private Integer pathRadius;
    /**
     * 可选：对称/镜像约束（SymmetryTool 同源）。
     * 模式：NONE / MIRROR_X / MIRROR_Y / MIRROR_Z / BOTH / CUSTOM_AXIS。
     * 后端据此注入规划约束；CUSTOM_AXIS 需同时给出 axisA / axisB。
     */
    private String symmetryMode;
    /** 可选：自定义对称轴起点（CUSTOM_AXIS） */
    private BlockPos symmetryAxisA;
    /** 可选：自定义对称轴终点（CUSTOM_AXIS） */
    private BlockPos symmetryAxisB;
    /** Explicit work-plane base for a new build; absent for terrain-following and edits. */
    private Integer fixedBaseY;
    /**
     * Compact player component library summary (server-filled). Injected into backend
     * LlmPlan user prompt; clients may leave null.
     */
    private String componentCatalogSummary;
    /** Compact registered component-group list (server-filled). */
    private String componentGroupSummary;
    /** Nearest remembered building summary near the player (server-filled). */
    private String nearbyMemorySummary;
    private SiteContext siteContext;
    public SiteContext getSiteContext() { return siteContext; }
    public void setSiteContext(SiteContext value) { siteContext = value; }

    public Integer getFixedBaseY() { return fixedBaseY; }
    public void setFixedBaseY(Integer fixedBaseY) { this.fixedBaseY = fixedBaseY; }
    private String sessionId;
    private java.util.List<String> chatHistory;

    /** PR-4: 参考图 / 网页链接 */
    private java.util.List<ReferenceInput> references;

    // LLM 覆盖配置（从客户端 Settings 传入，优先于后端环境变量）
    private String apiKey;
    private String model;
    private Float temperature;
    /** auto / deepseek / openai / openai_compat / ollama ... */
    private String llmProvider;
    /** OpenAI-compatible base URL，例如 https://api.deepseek.com/v1 */
    private String llmBaseUrl;

    /** 建筑研究网络搜索：auto / duckduckgo / bing / google_cse / tavily / serpapi / wikipedia_only */
    private String searchProvider;
    /** Bing 或 Google CSE API Key */
    private String searchApiKey;
    /** Google Custom Search Engine ID */
    private String googleCseCx;

    public FormaRequest() {
        this.chatHistory = java.util.Collections.emptyList();
        this.protectedZones = java.util.Collections.emptyList();
        this.references = java.util.Collections.emptyList();
    }

    public FormaRequest(String requestText, BlockPos playerPos, String facing, String dimension,
                        String biome, BlockPos selectionMin, BlockPos selectionMax) {
        this.requestText = requestText;
        this.playerPos = playerPos;
        this.facing = facing;
        this.dimension = dimension;
        this.biome = biome;
        this.selectionMin = selectionMin;
        this.selectionMax = selectionMax;
        this.protectedZones = java.util.Collections.emptyList();
        this.chatHistory = java.util.Collections.emptyList();
    }

    // Getters and Setters
    public String getRequestText() {
        return requestText;
    }

    public void setRequestText(String requestText) {
        this.requestText = requestText;
    }

    public String getUserMessage() {
        return userMessage;
    }

    public void setUserMessage(String userMessage) {
        this.userMessage = userMessage;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getUserPrompt() {
        return userPrompt;
    }

    public void setUserPrompt(String userPrompt) {
        this.userPrompt = userPrompt;
    }

    public String getPromptMode() {
        return promptMode;
    }

    public void setPromptMode(String promptMode) {
        this.promptMode = promptMode;
    }

    public BlockPos getPlayerPos() {
        return playerPos;
    }

    public void setPlayerPos(BlockPos playerPos) {
        this.playerPos = playerPos;
    }

    public String getFacing() {
        return facing;
    }

    public void setFacing(String facing) {
        this.facing = facing;
    }

    public String getDimension() {
        return dimension;
    }

    public void setDimension(String dimension) {
        this.dimension = dimension;
    }

    public String getBiome() {
        return biome;
    }

    public void setBiome(String biome) {
        this.biome = biome;
    }

    public BlockPos getSelectionMin() {
        return selectionMin;
    }

    public void setSelectionMin(BlockPos selectionMin) {
        this.selectionMin = selectionMin;
    }

    public BlockPos getSelectionMax() {
        return selectionMax;
    }

    public void setSelectionMax(BlockPos selectionMax) {
        this.selectionMax = selectionMax;
    }

    public BlockPos getBrushMin() {
        return brushMin;
    }

    public void setBrushMin(BlockPos brushMin) {
        this.brushMin = brushMin;
    }

    public BlockPos getBrushMax() {
        return brushMax;
    }

    public void setBrushMax(BlockPos brushMax) {
        this.brushMax = brushMax;
    }

    public OutlineShape getOutline() {
        return outline;
    }

    public void setOutline(OutlineShape outline) {
        this.outline = outline;
    }

    public java.util.List<ProtectedZone> getProtectedZones() {
        return protectedZones;
    }

    public void setProtectedZones(java.util.List<ProtectedZone> protectedZones) {
        this.protectedZones = protectedZones != null ? protectedZones : java.util.Collections.emptyList();
    }

    public java.util.List<BlockPos> getPathNodes() {
        return pathNodes;
    }

    public void setPathNodes(java.util.List<BlockPos> pathNodes) {
        this.pathNodes = pathNodes;
    }

    public Integer getPathRadius() {
        return pathRadius;
    }

    public void setPathRadius(Integer pathRadius) {
        this.pathRadius = pathRadius;
    }

    public String getSymmetryMode() {
        return symmetryMode;
    }

    public void setSymmetryMode(String symmetryMode) {
        this.symmetryMode = symmetryMode;
    }

    public BlockPos getSymmetryAxisA() {
        return symmetryAxisA;
    }

    public void setSymmetryAxisA(BlockPos symmetryAxisA) {
        this.symmetryAxisA = symmetryAxisA;
    }

    public BlockPos getSymmetryAxisB() {
        return symmetryAxisB;
    }

    public void setSymmetryAxisB(BlockPos symmetryAxisB) {
        this.symmetryAxisB = symmetryAxisB;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public java.util.List<String> getChatHistory() {
        return chatHistory;
    }

    public void setChatHistory(java.util.List<String> chatHistory) {
        this.chatHistory = chatHistory != null ? chatHistory : java.util.Collections.emptyList();
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Float getTemperature() {
        return temperature;
    }

    public void setTemperature(Float temperature) {
        this.temperature = temperature;
    }

    public String getLlmProvider() {
        return llmProvider;
    }

    public void setLlmProvider(String llmProvider) {
        this.llmProvider = llmProvider;
    }

    public String getLlmBaseUrl() {
        return llmBaseUrl;
    }

    public void setLlmBaseUrl(String llmBaseUrl) {
        this.llmBaseUrl = llmBaseUrl;
    }

    public String getSearchProvider() {
        return searchProvider;
    }

    public void setSearchProvider(String searchProvider) {
        this.searchProvider = searchProvider;
    }

    public String getSearchApiKey() {
        return searchApiKey;
    }

    public void setSearchApiKey(String searchApiKey) {
        this.searchApiKey = searchApiKey;
    }

    public String getGoogleCseCx() {
        return googleCseCx;
    }

    public void setGoogleCseCx(String googleCseCx) {
        this.googleCseCx = googleCseCx;
    }

    /** Explicit opt-in for the frozen whole-spec compatibility path. */
    public boolean requestsLegacyBuildingSpec() {
        return outputFormat != null && "buildingspec".equalsIgnoreCase(outputFormat.trim());
    }

    public String getOutputFormat() {
        return outputFormat;
    }

    public void setOutputFormat(String outputFormat) {
        this.outputFormat = outputFormat;
    }

    public java.util.List<ReferenceInput> getReferences() {
        return references;
    }

    public void setReferences(java.util.List<ReferenceInput> references) {
        this.references = references != null ? references : java.util.Collections.emptyList();
    }

    public String getComponentCatalogSummary() {
        return componentCatalogSummary;
    }

    public void setComponentCatalogSummary(String componentCatalogSummary) {
        this.componentCatalogSummary = componentCatalogSummary;
    }

    public String getComponentGroupSummary() {
        return componentGroupSummary;
    }

    public void setComponentGroupSummary(String componentGroupSummary) {
        this.componentGroupSummary = componentGroupSummary;
    }

    public String getNearbyMemorySummary() {
        return nearbyMemorySummary;
    }

    public void setNearbyMemorySummary(String nearbyMemorySummary) {
        this.nearbyMemorySummary = nearbyMemorySummary;
    }
}

