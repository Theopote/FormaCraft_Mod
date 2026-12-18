"""Guidance and explicit, room-scoped roof requirements for the native courtyard."""
import re
from collections import Counter

_ROLES = {
    "正房": ("main_hall",), "左厢房": ("left_wing",), "右厢房": ("right_wing",),
    "厢房": ("left_wing", "right_wing"), "门楼": ("gate_house",),
}
_FORMS = {"硬山": "ying_shan", "悬山": "xuan_shan", "歇山": "xie_shan", "庑殿": "wu_dian"}
_ROOF = re.compile(r"(左厢房|右厢房|正房|厢房|门楼)\s*(?:的屋顶|屋顶)?\s*(?:采用|使用|设为|为|也用|用|：|:)?\s*(硬山|悬山|歇山|庑殿)顶")
_GUIDE = """
专用 courtyard_compound 的 STRUCTURE.params 指引，仅用于明确选择该类型的请求：
按用户功能与规模决定主次，保留指定尺寸。width/depth 与 dimensions 一致，每轴 16–96 格。courtyardCount=1/2/3，
南北向二进可参考 48×85、三进 48×96，东西向交换宽深。场地紧张时提示冲突，勿擅自扩地或减少进数。
includePaths 为院路，includeGallery 为实体回廊（gallery.clearWidth=3 或 5），includeScreenWall 为首进影壁，需两侧绕行空间。
多进可用 includeHangingGate。roomDefaults 放共用参数，rooms 按 main_hall、left_wing、right_wing、gate_house 覆盖。
例如正房歇山顶且五间、两厢硬山顶时可用 "roomDefaults":{"roofType":"ying_shan"},"rooms":{"main_hall":{"roofType":"xie_shan","facadeBays":5}}。
分房 roofType 可选 ying_shan/xuan_shan/xie_shan/wu_dian，不用整栋 roof_type，不支持重檐。
roofRise=3..18，roofOverhang=0..3，roofCurve=0..100；仅有出檐的歇山、庑殿可用 roofCornerLift=1..3。
facadeBays=1/3/5，三间至少面阔 8 格、五间至少 13 格。正房可用较高 plinthHeight=0..2 和较宽明间，
厢房可简化，贯通门楼台基必须为 0。按需选用 window_block、panel_block、pillar_base_block、
door_frame_block、threshold_block、plinth_edge_block、apron_block，stair_block 与 bracket_stair_block 必须是楼梯方块。
"""


def courtyard_guidance(text: str) -> str:
    if not re.search(r"courtyard_compound|mingqing_courtyard", text, re.I):
        if re.search(r"四合院|中式院落|官式院落|[二三]进院落", text):
            return ("\n中式院落自由组合：按用户要求区分正房、厢房、门楼的面阔和高度；"
                    "逐栋选择屋顶并预留出檐间距，检查从入口经各院至正房的通路。"
                    "有影壁时保留侧向绕行，回廊避免封堵门洞。不要因建筑名称自动选用整栋预设。\n")
        return ""
    from .building_research_agent import resolve_explicit_structural_typology
    from .preset_authorization import requested_preset_id
    typology = resolve_explicit_structural_typology(text)
    preset = requested_preset_id(text)
    if typology == "courtyard_compound" or (not typology and preset in {"courtyard_compound", "mingqing_courtyard"}):
        return _GUIDE
    return ""


def bind_room_roofs(comp: dict, hints: dict, text: str, requirements: list, diagnostics: list) -> list:
    """Called only for a single native courtyard. Never select or change the plan route."""
    params = comp.get("params", {})
    if not isinstance(params, dict):
        return requirements
    roofs = [r for r in requirements if r["property"] == "roof_type"]
    matches = list(_ROOF.finditer(text))
    if not matches or len(matches) != len(roofs) or "重檐" in text:
        return requirements
    if any(len(r.get("source_text", [])) != 1 for r in roofs):
        return requirements
    if Counter(m[2]+"顶" for m in matches) != Counter(
            phrase for r in roofs for phrase in r.get("source_text", [])):
        return requirements
    rooms = params.get("rooms", {})
    defaults = params.get("roomDefaults", {})
    if not isinstance(rooms, dict) or not isinstance(defaults, dict):
        return requirements
    changes = {}
    for match in matches:
        prefix = re.split(r"[，,。；;！!?？\n]", text[:match.start()])[-1]
        if re.search(r"不要|不用|禁止|避免|取消|别用|不使用|不采用|正房|厢房|门楼|[东西南北与和及、或]$", prefix):
            return requirements
        form = _FORMS[match[2]]
        for role in _ROLES[match[1]]:
            room = rooms.get(role, {})
            if not isinstance(room, dict) or changes.get(role, form) != form:
                diagnostics.append({"code": "E_COURTYARD_ROOM_ROOF", "role": role,
                                    "message": "分房配置无效或同一房间指定了不同屋顶"})
                return requirements
            lift = room.get("roofCornerLift", defaults.get("roofCornerLift", 0))
            overhang = room.get("roofOverhang", defaults.get("roofOverhang", 1))
            try:
                incompatible = float(lift) != 0 and (form in ("ying_shan", "xuan_shan") or float(overhang) <= 0)
            except (TypeError, ValueError, OverflowError):
                incompatible = True
            if incompatible:
                diagnostics.append({"code": "E_COURTYARD_ROOM_LIFT", "role": role,
                                    "message": "翘角仅适用于有出檐的歇山或庑殿"})
                return requirements
            changes[role] = form
    params["rooms"] = {**rooms, **{role: {**rooms.get(role, {}), "roofType": form}
                                    for role, form in changes.items()}}
    comp["params"] = params
    hints["courtyard_roofs"] = {
        "verification_level": "plan_parameters_only", "rooms": changes,
        "source_text": [m[0] for m in matches],
        "requirements": [{**r, "status": "planned", "scope": "courtyard_rooms",
                          "scope_source": "NAMED", "value": _FORMS[r["source_text"][0][:-1]]} for r in roofs],
    }
    return [r for r in requirements if r["property"] != "roof_type"]
