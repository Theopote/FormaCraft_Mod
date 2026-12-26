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
按用户功能与规模决定主次，保留指定尺寸。width/depth 与 dimensions 一致，每轴 16–96 格。courtyardCount=1/2/3，可用 courtDepths 按入口至后院指定每进总进深（正整数数组，项数等于进数，总和等于南北入口的 depth 或东西入口的 width），
南北向二进可参考 48×85、三进 48×96，东西向交换宽深。场地紧张时提示冲突，勿擅自扩地或减少进数。
先估算每进进深再选开间。48×96 格三进的每侧厢房通常仅宽 7 格，宜保留自动开间；若明确要求三开间，应反馈空间限制。
48×96 格三进、默认出檐时可用 3 格净宽回廊，5 格放不下。切勿擅改用户指定的开间或占地。
includePaths 为院路，includeGallery 为实体回廊（gallery.clearWidth=3 或 5），includeScreenWall 为首进影壁，需两侧绕行空间。
多进可用 includeHangingGate。roomDefaults 放共用参数，rooms 按 main_hall、left_wing、right_wing、gate_house 覆盖。
例如正房歇山顶且五间、两厢硬山顶时可用 "roomDefaults":{"roofType":"ying_shan"},"rooms":{"main_hall":{"roofType":"xie_shan","facadeBays":5}}。
分房 roofType 可选 ying_shan/xuan_shan/xie_shan/wu_dian，不用整栋 roof_type，不支持重檐。
roofRise=3..18，roofOverhang=0..3，roofCurve=0..100；仅有出檐的歇山、庑殿可用 roofCornerLift=1..3。
facadeBays=1/3/5，三间至少面阔 8 格、五间至少 13 格。正房可用较高 plinthHeight=0..2 和较宽明间，
厢房可简化，贯通门楼台基必须为 0。按需选用 window_block、panel_block、pillar_base_block、
door_frame_block、threshold_block、plinth_edge_block、apron_block，stair_block 与 bracket_stair_block 必须是楼梯方块。
悬山、歇山可在 roomDefaults 或 rooms 分房设置 includeGableTrim（山花收边）、includeBargeboards（博风板），均为布尔值，默认关闭，trim_block 指定实心收边材质。
可选 ridge_block 指定完整碰撞体的屋脊材质，歇山的正脊、垂脊与戗脊共用该材质，省略则沿用屋面瓦材。
"""


def courtyard_guidance(text: str) -> str:
    style = ""
    if re.search(r"四合院|中式院落|官式院落|[二三]进院落|courtyard_compound|mingqing_courtyard", text, re.I):
        if re.search(r"素雅|少装饰|简素", text):
            style += "\n素雅或少装饰时优先简洁构造、克制配色，减少彩绘和重复装饰，保留必要梁柱和通道。"
        if "青砖灰瓦" in text:
            style += "\n青砖灰瓦可用石砖墙与深板岩瓦屋面近似，保留用户指定的分房材质。"

    if not re.search(r"courtyard_compound|mingqing_courtyard", text, re.I):
        if re.search(r"四合院|中式院落|官式院落|[二三]进院落", text):
            return style + ("\n中式院落自由组合：按用户要求区分正房、厢房、门楼的面阔和高度；"
                    "逐栋选择屋顶并预留出檐间距，检查从入口经各院至正房的通路。"
                    "有影壁时保留侧向绕行，回廊避免封堵门洞。不要因建筑名称自动选用整栋预设。\n")
        return ""
    from .building_research_agent import resolve_explicit_structural_typology
    from .preset_authorization import requested_preset_id
    typology = resolve_explicit_structural_typology(text)
    preset = requested_preset_id(text)
    if typology == "courtyard_compound" or (not typology and preset in {"courtyard_compound", "mingqing_courtyard"}):
        return _GUIDE + style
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


_DIGITS = str.maketrans("零一二两三四五六七八九", "01223456789")
_NUMBER = r"(?:[0-9]{1,3}|[零一二两三四五六七八九])"
_ROLE = r"左右厢房|两侧厢房|左厢房|右厢房|正房|厢房|门楼"
_COUNT = re.compile(rf"(?P<count>{_NUMBER})进(?:的)?(?:院落|四合院|院子|院(?!门))")
_BAYS = re.compile(rf"(?:(?P<role>{_ROLE})(?:面阔|设为|采用|各为|各|为)?|(?={_NUMBER}开间{_NUMBER}进(?:的)?(?:院落|四合院|院子|院(?!门))))(?P<bays>{_NUMBER})开间")
_BASE = re.compile(rf"(?P<role>{_ROLE})(?:的)?台基(?:高度|高|为)?(?P<base>{_NUMBER})格")
_SWITCH = re.compile(r"(不要|不设|不带|不用|取消|不加|设置|加上|带有|带|设|加)(?:一道|一座)?(影壁|回廊|垂花门)")
_SWITCH_KEYS = {"影壁": "includeScreenWall", "回廊": "includeGallery", "垂花门": "includeHangingGate"}
_UNCLEAR = re.compile(r"不要|不许|避免|不用|取消|不设|禁止|别|不采用|不使用|或者|[或与及、和东西南北第十零一二两三四五六七八九0-9]$")


def _direct(text, match):
    prefix = re.split(r"[，,。；;！!?？\n]", text[:match.start()])[-1].rstrip()
    return not _UNCLEAR.search(prefix) and not re.match(r"或|还是|左右|以上|以下", text[match.end():])


def bind_layout(comp: dict, hints: dict, text: str, diagnostics: list) -> None:
    """Stage explicit numeric requirements together. Never resize an authored enclosure."""
    params = comp.get("params", {})
    if not isinstance(params, dict):
        return
    text = re.sub(r"(?<=[一-鿿0-9])[ \t]+(?=[一-鿿0-9])", "", text)
    pending = {}
    evidence = []

    def record(role, key, value, allowed, source):
        path = f"rooms.{role}.{key}" if role else key
        if value not in allowed or pending.get((role, key), value) != value:
            diagnostics.append({"code": "E_COURTYARD_PARAMETER", "path": path,
                                "message": f"{source} 超出范围或与同一参数冲突"})
        pending[role, key] = value
        evidence.append({"path": path, "value": value, "source_text": source})

    for pattern, group, key, allowed in (
        (_COUNT, "count", "courtyardCount", (1, 2, 3)),
        (_BAYS, "bays", "facadeBays", (1, 3, 5)),
        (_BASE, "base", "plinthHeight", (0, 1, 2)),
    ):
        for m in pattern.finditer(text):
            if not _direct(text, m):
                continue
            value = int(m[group].translate(_DIGITS))
            label = m.groupdict().get("role")
            if label in ("左右厢房", "两侧厢房"):
                label = "厢房"
            roles = (None,) if group == "count" else _ROLES[label or "正房"]
            for role in roles:
                limits = (0,) if group == "base" and role == "gate_house" else allowed
                record(role, key, value, limits, m[0])
    for m in _SWITCH.finditer(text):
        if _direct(text, m):
            record(None, _SWITCH_KEYS[m[2]], not m[1].startswith(("不", "取消")), (True, False), m[0])

    higher = re.search(r"正房(?:檐口|檐高)?高于(?:两侧|左右)?厢房", text)
    higher = higher if higher and _direct(text, higher) else None
    palette = re.search(r"(?:^|[，,。；;\s])(?:整体|全院)?(?:采用|使用)?青砖灰瓦(?=$|[，,。；;、\s])", text)
    if not pending and not higher and not palette:
        return
    rooms = params.get("rooms", {})
    defaults = params.get("roomDefaults", {})
    if not isinstance(rooms, dict) or not isinstance(defaults, dict):
        diagnostics.append({"code": "E_COURTYARD_PARAMETER", "message": "分房参数必须为对象"})
        return
    rooms = dict(rooms)
    updates = {}
    for (role, key), value in pending.items():
        if role is None:
            updates[key] = value
        elif isinstance(rooms.get(role, {}), dict):
            rooms[role] = {**rooms.get(role, {}), key: value}
        else:
            diagnostics.append({"code": "E_COURTYARD_PARAMETER", "message": f"{role} 必须为对象"})
    if updates.get("includeHangingGate", params.get("includeHangingGate")) is True and (
            updates.get("courtyardCount", params.get("courtyardCount", 1)) == 1):
        diagnostics.append({"code": "E_COURTYARD_PARAMETER", "message": "分院垂花门需要二进或三进院落"})
    report = {"verification_level": "plan_parameters_only", "requirements": evidence}
    if higher:
        from .courtyard_feasibility import courtyard_beam_heights
        try:
            levels = {role: float(rooms.get(role, {}).get("plinthHeight", defaults.get("plinthHeight", 0)))
                      for role in ("main_hall", "left_wing", "right_wing")}
            if any(h not in (0, 1, 2) for h in levels.values()):
                raise ValueError
            automatic = "roofRise" not in rooms.get("main_hall", {}) and "roofRise" not in defaults
            beams = courtyard_beam_heights(levels, automatic_main=automatic)
            report["beam_heights"] = beams
            if beams["main_hall"] <= max(beams["left_wing"], beams["right_wing"]):
                diagnostics.append({"code": "E_COURTYARD_HEIGHT", "message": "正房檐梁未高于两厢，请核对台基高度"})
        except (AttributeError, TypeError, ValueError, OverflowError):
            diagnostics.append({"code": "E_COURTYARD_HEIGHT", "message": "无法核对台基高度"})
    if palette:
        from .material_alias_registry import material_aliases
        aliases = material_aliases()
        updates["roomDefaults"] = {"wall_block": aliases["石砖"], "roof_block": aliases["深板岩瓦"], **defaults}
        report["palette_source"] = "青砖灰瓦"
    if any(role for role, _ in pending):
        updates["rooms"] = rooms
    report["status"] = "conflict" if diagnostics else "planned"
    hints["courtyard_layout"] = report
    if not diagnostics:
        comp["params"] = {**params, **updates}
