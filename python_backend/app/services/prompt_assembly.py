"""Backend-owned prompt assembly for LlmPlan requests.

Clients send structured fields (userMessage + outline/selection/path/…).
Backend owns the system prompt and injects spatial constraints into the user prompt.
Client-supplied systemPrompt / userPrompt are ignored (injection surface).
"""

from __future__ import annotations

from typing import Tuple

from ..models.request import BuildRequest
from .site_context import HEADER, RULES, format_site_context


def format_spatial_constraints(req: BuildRequest | None) -> str:
    """Compact HARD constraint block from structured FormaRequest fields."""
    if req is None:
        return ""
    parts: list[str] = []

    player = getattr(req, "player", None)
    if player is not None:
        pos = getattr(player, "pos", None)
        facing = getattr(player, "facing", None)
        if pos is not None:
            parts.append(
                f"Anchor/player pos: ({getattr(pos, 'x', '?')}, {getattr(pos, 'y', '?')}, {getattr(pos, 'z', '?')})"
            )
        if facing:
            parts.append(f"Facing: {facing}")

    world = getattr(req, "world", None)
    if world is not None:
        dim = getattr(world, "dimension", None)
        biome = getattr(world, "biome", None)
        if dim:
            parts.append(f"Dimension: {dim}")
        if biome:
            parts.append(f"Biome: {biome}")

    fixed = getattr(req, "fixedBaseY", None)
    if fixed is not None:
        parts.append(f"Fixed base Y (HARD, absolute world Y) = {fixed}. Do not follow terrain elevation.")

    selection = getattr(req, "selection", None)
    if selection is not None and getattr(selection, "min", None) and getattr(selection, "max", None):
        mn, mx = selection.min, selection.max
        parts.append(
            f"Selection AABB (HARD): min=({mn.x},{mn.y},{mn.z}) max=({mx.x},{mx.y},{mx.z})"
        )

    brush = getattr(req, "brushSelection", None)
    if brush is not None and selection is None and getattr(brush, "min", None) and getattr(brush, "max", None):
        mn, mx = brush.min, brush.max
        parts.append(
            f"Brush Selection AABB (HARD): min=({mn.x},{mn.y},{mn.z}) max=({mx.x},{mx.y},{mx.z})"
        )

    outline = getattr(req, "outline", None)
    if outline is not None:
        try:
            shape = (getattr(outline, "shapeType", None) or "").lower()
            if shape == "circle" and getattr(outline, "center", None) is not None and getattr(outline, "radius", None) is not None:
                c = outline.center
                parts.append(
                    f"Outline (HARD): circle center=({c.x},{c.y},{c.z}), radius={outline.radius}, "
                    f"yRange=[{getattr(outline, 'minY', '?')},{getattr(outline, 'maxY', '?')}]"
                )
            else:
                vs = getattr(outline, "vertices", None) or []
                if vs:
                    # Prefer AABB + full vertex count so truncated vertex lists are not
                    # mistaken for the complete HARD outline (review: 12-gon → 8 verts).
                    xs = [getattr(p, "x", 0) for p in vs]
                    zs = [getattr(p, "z", 0) for p in vs]
                    bbox = (
                        f"bboxXZ=[({min(xs)},{min(zs)})-({max(xs)},{max(zs)})]"
                        if xs and zs
                        else "bboxXZ=?"
                    )
                    max_verts = 32
                    shown = vs if len(vs) <= max_verts else vs[:max_verts]
                    head = "; ".join([f"({p.x},{p.y},{p.z})" for p in shown])
                    more = "" if len(vs) <= max_verts else f" ... (+{len(vs) - max_verts} more omitted)"
                    parts.append(
                        f"Outline (HARD): polygon vertices={len(vs)} {bbox} {head}{more}, "
                        f"yRange=[{getattr(outline, 'minY', '?')},{getattr(outline, 'maxY', '?')}]"
                    )
                else:
                    parts.append(
                        f"Outline (HARD): shapeType={getattr(outline, 'shapeType', '?')}, "
                        f"yRange=[{getattr(outline, 'minY', '?')},{getattr(outline, 'maxY', '?')}]"
                    )
        except Exception:
            parts.append("Outline (HARD): provided (failed to summarize)")

    zones = getattr(req, "protectedZones", None) or []
    if zones:
        max_zones = 24
        parts.append(
            f"ProtectedZones (HARD, total={len(zones)}): do NOT place blocks inside these AABBs:"
        )
        for z in zones[:max_zones]:
            parts.append(
                f"  - min=({z.min.x},{z.min.y},{z.min.z}) max=({z.max.x},{z.max.y},{z.max.z})"
            )
        if len(zones) > max_zones:
            parts.append(f"  - ... (+{len(zones) - max_zones} more omitted)")

    path = getattr(req, "path", None)
    if path is not None:
        nodes = getattr(path, "nodes", None) or []
        radius = getattr(path, "radius", None)
        if nodes:
            max_nodes = 32
            shown = [n for n in nodes[:max_nodes] if n is not None]
            head = "; ".join([f"({n.x},{n.y},{n.z})" for n in shown])
            more = "" if len(nodes) <= max_nodes else f" ... (+{len(nodes) - max_nodes} more omitted)"
            parts.append(
                f"Path corridor (HARD): radius={radius if radius is not None else '?'}, "
                f"nodes={len(nodes)} {head}{more}"
            )

    mode = getattr(req, "promptMode", None)
    if mode:
        parts.append(f"Prompt mode: {mode}")

    parts.extend(_symmetry_lines(req))

    if not parts:
        return ""
    return "REQUEST CONTEXT (HARD — respect these constraints):\n" + "\n".join(parts)


def _symmetry_lines(req: BuildRequest | None) -> list[str]:
    """SymmetryTool 约束（对称/镜像）→ 规划约束行。

    对称是**规划**约束（要求生成结果对称），不是客户端裁剪；因此必须由后端
    注入提示词，否则客户端的对称工具对生成结果没有任何影响。

    注意：``global_constraints.symmetry`` 的合法枚举只有
    NONE / MIRROR_X / MIRROR_Z / RADIAL；MIRROR_Y / BOTH / CUSTOM_AXIS
    没有对应枚举值，只能以 ``alignment_and_symmetry.symmetry_type``
    （bilateral_x / bilateral_z / radial）+ ``center_axis_x`` / ``center_axis_z``
    表达，不得指示后端写不存在的枚举。
    """
    symmetry = getattr(req, "symmetry", None)
    if symmetry is None:
        return []
    mode = str(getattr(symmetry, "mode", "") or "").strip().upper()
    if not mode or mode == "NONE":
        return []

    axis_a = getattr(symmetry, "axisA", None)
    axis_b = getattr(symmetry, "axisB", None)
    if mode == "CUSTOM_AXIS":
        if axis_a is None or axis_b is None:
            return [
                "Symmetry (HARD): custom axis requested but axis points are missing; "
                "produce a layout that is symmetric about the anchor."
            ]
        return [
            "Symmetry (HARD): custom axis through "
            f"({axis_a.x},{axis_a.y},{axis_a.z}) -> ({axis_b.x},{axis_b.y},{axis_b.z}); "
            "the layout MUST be mirrored across this axis. Express it via "
            "alignment_and_symmetry.symmetry_type=bilateral_x plus "
            "alignment_and_symmetry.center_axis_x / center_axis_z, and place components "
            "symmetrically about that axis."
        ]

    if mode == "MIRROR_X":
        return [
            "Symmetry (HARD): mirror across the X axis (left/right symmetry). "
            "Set global_constraints.symmetry=MIRROR_X and place components symmetrically "
            "about the X axis."
        ]
    if mode == "MIRROR_Z":
        return [
            "Symmetry (HARD): mirror across the Z axis (front/back symmetry). "
            "Set global_constraints.symmetry=MIRROR_Z and place components symmetrically "
            "about the Z axis."
        ]
    if mode == "MIRROR_Y":
        return [
            "Symmetry (HARD): mirror across the Y axis (top/bottom symmetry). "
            "There is no global_constraints.symmetry enum for Y mirroring — express it via "
            "alignment_and_symmetry.symmetry_type=bilateral_x with "
            "alignment_and_symmetry.center_axis_x / center_axis_z, and place storeys "
            "symmetrically about the given height."
        ]
    if mode == "BOTH":
        return [
            "Symmetry (HARD): mirror across both the X and Z axes (four-fold symmetry). "
            "There is no global_constraints.symmetry enum for combined mirroring — express "
            "it via alignment_and_symmetry.symmetry_type=bilateral_x with "
            "alignment_and_symmetry.center_axis_x / center_axis_z, and place components "
            "symmetrically about both axes."
        ]
    return [
        f"Symmetry (HARD): {mode.lower()}. Place components symmetrically as requested."
    ]


def format_library_context(req: BuildRequest | None) -> str:
    """Soft context: player library, groups, nearby memory (server-filled summaries)."""
    if req is None:
        return ""
    parts: list[str] = []
    catalog = (getattr(req, "componentCatalogSummary", None) or "").strip()
    if catalog and "no player components" not in catalog.lower():
        parts.append(catalog)
    groups = (getattr(req, "componentGroupSummary", None) or "").strip()
    if groups and "no component groups" not in groups.lower():
        parts.append("Component groups:\n" + groups if not groups.lower().startswith("component") else groups)
    memory = (getattr(req, "nearbyMemorySummary", None) or "").strip()
    if memory and "no nearby" not in memory.lower() and "unavailable" not in memory.lower():
        parts.append(memory)
    if not parts:
        return ""
    return "LIBRARY / MEMORY CONTEXT (prefer these when relevant):\n" + "\n\n".join(parts)


def _hall_param_guidance(schema: dict) -> str:
    """Explicit executor contract only. No inferred route or injected plan defaults."""
    fields = []
    for name, spec in schema.items():
        bounds = f"[{spec['min']}–{spec['max']}]" if "min" in spec and "max" in spec else ""
        fields.append(f"{name}{bounds} {spec.get('desc', '')}")
    return (
        "\n已明确选择 typology:tailiang_timber_hall。使用 STRUCTURE.params，"
        "typology_id=tailiang_timber_hall。以下为可选参数，按设计需要选用，保留明确关闭项。"
        "include 开关与 doubleEaves 使用布尔值，材质填写方块 ID，指定材质不自动开启装饰。"
        "无屋顶时省略屋顶附属构件。\n" + "；".join(fields) + "\n"
    )


def resolve_llm_plan_prompts(
    req: BuildRequest,
    *,
    default_system: str,
) -> Tuple[str, str]:
    """
    Returns (system_prompt, user_prompt).

    Backend always owns the system prompt. User text comes from userMessage
    (preferred) or legacy requestText. Client systemPrompt/userPrompt are discarded.
    Spatial constraints from structured fields are appended to the user prompt.
    """
    user_message = (getattr(req, "userMessage", None) or "").strip()
    if not user_message:
        request_text = req.requestText or ""
        # Legacy marker split — only when userMessage is absent (old clients).
        if "USER REQUEST:" in request_text:
            parts = request_text.split("USER REQUEST:", 1)
            user_message = parts[1].strip() if len(parts) > 1 else request_text.strip()
        else:
            user_message = request_text.strip()

    from .building_research_agent import resolve_explicit_structural_typology
    if resolve_explicit_structural_typology(user_message) == "tailiang_timber_hall":
        from .typology_registry import get_typology
        hall = get_typology("tailiang_timber_hall")
        if hall:
            default_system += _hall_param_guidance(hall.param_schema)
    from .courtyard_design import courtyard_guidance
    default_system += courtyard_guidance(user_message)
    chunks: list[str] = []
    if user_message:
        chunks.append(user_message)
    if user_message and user_message.lstrip().startswith(("【山地错层】", "【自动选址】【山地错层】")):
        default_system += (
            "\nSplit-level terrain request: plan two independent rectangular MASS_MAIN hosts by default, or three or four if requested, "
            "at the same initial floor Y, side by side in a chain from downhill to uphill. Keep intermediate rooms open between flights. "
            "Use separate slots with flush parallel walls sharing at least five cells, no overlap, no gap. "
            "Use ADAPTIVE terrain. Each wing needs a solid floor, seven blocks of wall height, "
            "explicit air interiors, flat roof without overhang, and a clear central wall bay. "
            "Do not author stairs, stilts, bridges, attached hosts or FBD. The server lands each wing "
            "and cuts the connecting opening and stairs."
        )
        if any(tag in user_message for tag in ("【入口平台】", "【转折台阶】", "【入口前庭】")):
            default_system += (
                " Include a ground-floor exterior doorway on the lowest wing with a solid threshold, "
                "two blocks of clear headroom and a clear indoor route to the shared wall. "
                "Leave the outside approach empty. The server builds the entrance platform and steps."
            )
            if "【入口前庭】" in user_message:
                default_system += " Reserve a clear 5x5 forecourt centered outside the doorway. Do not author paving."
    site = format_site_context(req)
    if site:
        chunks.append(site)
        default_system += "\n\n" + RULES
    context = format_spatial_constraints(req)
    if context:
        chunks.append(context)
    library = format_library_context(req)
    if library:
        chunks.append(library)
    user_prompt = "\n\n".join(chunks)

    return default_system, user_prompt


def research_user_text(req: BuildRequest, user_prompt: str) -> str:
    text = (req.userMessage or "").strip()
    if text:
        return text
    if user_prompt and HEADER in user_prompt:
        return user_prompt.split(HEADER, 1)[0].strip()
    # Strip appended context block if present so research uses the raw intent.
    if user_prompt and "REQUEST CONTEXT (HARD" in user_prompt:
        return user_prompt.split("REQUEST CONTEXT (HARD", 1)[0].strip()
    return (user_prompt or "").strip()
