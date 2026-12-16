from .site_context import SiteContext
from pydantic import Field, AliasChoices
from typing import Literal, Optional
from pydantic import BaseModel


PlanOutputFormat = Literal["llmplan", "buildingspec", "auto"]


class ReferenceInput(BaseModel):
    """PR-4: 用户附带的参考图 / URL（与 Java ReferenceInput 对齐）。"""

    type: str  # image_url | image_base64 | web_url | reference_json
    content: str
    caption: Optional[str] = None

    def is_reference_json(self) -> bool:
        t = (self.type or "").strip().lower()
        if t in ("reference_json", "json", "blueprint_json"):
            return True
        c = (self.content or "").strip()
        return c.startswith("{") and ("metadata" in c or "architectural_layers" in c)

    def parsed_reference_blueprint_content(self) -> Optional[str]:
        if not self.is_reference_json():
            return None
        return (self.content or "").strip()

    def normalized_image_url(self) -> Optional[str]:
        t = (self.type or "").strip().lower()
        c = (self.content or "").strip()
        if not c:
            return None
        if t == "image_url" and c.startswith(("http://", "https://")):
            return c
        if t == "image_base64":
            return c if c.startswith("data:image") else f"data:image/jpeg;base64,{c}"
        if t == "web_url" and c.startswith(("http://", "https://")):
            lower = c.lower()
            if any(ext in lower for ext in (".jpg", ".jpeg", ".png", ".webp", ".gif")):
                return c
        return None

    def is_web_page(self) -> bool:
        return (self.type or "").strip().lower() == "web_url"


class Vec3i(BaseModel):
    x: int
    y: int
    z: int


class PlayerInfo(BaseModel):
    name: str
    pos: Vec3i
    facing: str  # NORTH / SOUTH / EAST / WEST...


class WorldContext(BaseModel):
    dimension: str
    biome: Optional[str] = None


class Selection(BaseModel):
    min: Vec3i
    max: Vec3i


class OutlineShape(BaseModel):
    """
    客户端 OutlineTool 的轮廓形状（与 Java `com.formacraft.common.buildcontext.OutlineShape` 字段对齐）。

    注意：该对象主要用于“硬约束提示词”和后续服务端裁剪；
    LLM 侧无需精确几何运算，只需遵守“不要越界”。
    """
    shapeType: str  # "polygon" / "circle"
    vertices: Optional[list[Vec3i]] = None
    center: Optional[Vec3i] = None
    radius: Optional[int] = None
    minY: Optional[int] = None
    maxY: Optional[int] = None


class ProtectedZone(BaseModel):
    """禁区/保护区（AABB，闭区间），与 Java `ProtectedZone(min,max)` 对齐。"""
    min: Vec3i
    max: Vec3i


class PathConstraint(BaseModel):
    """路径走廊（PathTool），与 Java `FormaRequest.pathNodes/pathRadius` 对齐（Phase 9）。

    服务端硬裁剪在 Java 侧完成；此处仅用于后端感知/提示词，不参与几何运算。
    """
    nodes: Optional[list[Vec3i]] = None
    radius: Optional[int] = None


class SymmetryConstraint(BaseModel):
    """对称/镜像约束（SymmetryTool），与 Java `FormaRequest.symmetryMode` 对齐。

    模式：NONE / MIRROR_X / MIRROR_Y / MIRROR_Z / BOTH / CUSTOM_AXIS。
    CUSTOM_AXIS 需同时给出 axisA / axisB 两个水平轴点。
    """
    mode: str = "NONE"
    axisA: Optional[Vec3i] = None
    axisB: Optional[Vec3i] = None


class RagBudget(BaseModel):
    """
    P0: RAG prompt injection budget. If omitted, server env defaults apply.
    """
    topK: Optional[int] = None
    fewShotK: Optional[int] = None
    maxItems: Optional[int] = None
    maxExampleChars: Optional[int] = None
    maxChars: Optional[int] = None


class BuildRequest(BaseModel):
    """
    Minecraft → Python 的请求结构。

    请求只包含**用户意图与空间上下文**（自然语言 + 世界/选区/路径/对称等约束），
    **默认响应为 LlmPlan**；只有显式 ``outputFormat="buildingspec"`` 才走旧的
    BuildingSpec 兼容协议。

    这里不把 BuildingSpec 放进请求里：请求是意图，响应才是产物。
    """
    player: PlayerInfo
    world: WorldContext
    selection: Optional[Selection] = None
    brushSelection: Optional[Selection] = None  # 笔刷选中区域边界（AABB）
    outline: Optional[OutlineShape] = None
    protectedZones: Optional[list[ProtectedZone]] = None
    path: Optional[PathConstraint] = None  # 路径走廊（Phase 9）
    symmetry: Optional[SymmetryConstraint] = None  # 对称/镜像约束（SymmetryTool）
    requestText: str
    # 可选：模式（BUILD/PATCH/MODIFY_REGION），用于后端决定生成/编辑策略
    promptMode: Optional[str] = None
    # 可选：输出格式（"llmplan" | "buildingspec" | "auto"）
    # - "llmplan": 强制使用 LlmPlan 格式
    # - "buildingspec": 强制使用 BuildingSpec 格式
    # - "auto" / 未设置：统一走 LlmPlan；旧 spec 路径必须显式选择 buildingspec
    outputFormat: Optional[PlanOutputFormat] = "llmplan"
    # 可选：玩家原始输入（不含系统拼接）
    userMessage: Optional[str] = None
    # Explicit prompt parts (preferred). When set, backend must NOT split requestText on
    # the legacy "USER REQUEST:" marker (which silently truncates user text containing it).
    systemPrompt: Optional[str] = None
    userPrompt: Optional[str] = None
    sessionId: Optional[str] = None
    chatHistory: Optional[list[str]] = None

    # LLM 覆盖配置（优先于环境变量；不提供则使用环境变量/服务端默认）
    apiKey: Optional[str] = None
    model: Optional[str] = None
    temperature: Optional[float] = None
    # 新增：LLM Provider / Base URL（用于 DeepSeek/OpenAI-compatible/本地服务）
    llmProvider: Optional[str] = None
    llmBaseUrl: Optional[str] = None

    # 网络搜索配置（建筑研究 / 参考资料检索；优先于后端环境变量）
    searchProvider: Optional[str] = None  # auto | duckduckgo | bing | google_cse | tavily | serpapi | wikipedia_only
    searchApiKey: Optional[str] = None    # Bing / Google / Tavily / SerpAPI key
    googleCseCx: Optional[str] = None   # Google Custom Search Engine ID

    ragBudget: Optional[RagBudget] = None

    # PR-4: 参考图 / 网页链接
    references: Optional[list[ReferenceInput]] = None

    # Server-filled compact context for LlmPlan prompts (may be truncated).
    componentCatalogSummary: Optional[str] = None
    componentGroupSummary: Optional[str] = None
    nearbyMemorySummary: Optional[str] = None
    fixedBaseY: Optional[int] = None
    site_context: Optional[SiteContext] = Field(
        default=None, validation_alias=AliasChoices("siteContext", "site_context"))

