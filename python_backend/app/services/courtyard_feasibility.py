"""Plan-only courtyard checks. Keep the scale search aligned with CourtyardCompoundBuilder."""
from itertools import combinations
from math import floor

_NAMES = {"main_hall": "正房", "left_wing": "左厢房", "right_wing": "右厢房", "gate_house": "门楼"}


def courtyard_beam_heights(plinths, *, automatic_main):
    """Absolute beam levels above court ground, matching CourtyardCompoundBuilder."""
    beams = {role: int(plinths[role]) + 5 for role in ("left_wing", "right_wing")}
    main = int(plinths["main_hall"]) + 6
    if automatic_main:
        main = max(main, max(beams.values()) + 1)
    return {"main_hall": main, **beams}


def _integer(value):
    if type(value) is int or (isinstance(value, float) and value.is_integer()):
        return int(value)
    if isinstance(value, str) and value.strip().isdigit() and len(value.strip()) <= 4:
        return int(value)
    raise ValueError


def _on(value):
    return str(value).strip().lower() in {"true", "1", "yes", "y", "on"}


def _gallery_fits(sides, offsets, clear, extents):
    # Inner gallery edges must enclose three cells and both central cells on even axes.
    for (lo, hi), (a, b), extent in zip(sides, offsets, extents):
        low, high = lo + a + clear + 2, hi - b - clear - 2
        if high-low < 4 or low > -2 or high < 1 + extent % 2:
            return False
    return True


def _layout(front, length, positive, eave, path, clear, incoming, outgoing, margins, wings):
    """Entrance-relative inclusive rectangles. Java Math.round rounds a tie upward."""
    x0, z0 = -(front//2), -(length//2)
    x1, z1 = x0+front-1, z0+length-1
    inset = max(2, eave+1)
    radius = max(1, path//2)+1
    for percent in range(100, -1, -5):
        def size(n, ratio, minimum=7):
            return max(minimum, floor(n*ratio*(percent/100)+0.5))

        hall = size(front, .45, 9)
        wing = min(hall-2, size(length, .18))
        gate = size(front, .28)
        hd = min(hall, size(length, .22))
        wd = min(wing, size(front, .22))
        gd = min(gate, size(length, .16))
        left, right = x0+inset, x1-inset
        rear = "gate_house" if outgoing else "main_hall"
        gate_span = incoming or gate
        entry = (gate_span, z1-2, z1+4) if positive else (gate_span, z0-4, z0+2)
        if not incoming:
            start = z1-inset-gd+1 if positive else z0+inset
            entry = (gate, start, start+gd-1)
        if outgoing:
            axis = z0 if positive else z1
            back = (gate_span, axis-3, axis+3)
        else:
            start = z0+inset if positive else z1-inset-hd+1
            back = (hall, start, start+hd-1)
        near, far = (back, entry) if positive else (entry, back)
        axial = (rear, "gate_house") if positive else ("gate_house", rear)
        sides = [(left+wd-1, right-wd+1), (near[2], far[1])]
        offsets = [(margins[a][0], margins[b][0]) for a, b in (wings, axial)]
        if clear and not _gallery_fits(sides, offsets, clear, (front, length)):
            continue

        # Only a shared gate can cross its own partition.
        axial_boxes = []
        for (span, start, end), role in zip((near, far), axial):
            face, side = margins[role]
            axial_boxes.append((-(span//2)-side, (span-1)//2+side, start-face, end+face))
        low_shared, high_shared = (outgoing, incoming) if positive else (incoming, outgoing)
        if ((not low_shared and axial_boxes[0][2] <= z0) or
                (not high_shared and axial_boxes[1][3] >= z1)):
            continue
        shifts = (0, -1) if incoming and outgoing and not clear and length % 2 == 0 else (0,)
        for shift in shifts:
            boxes = axial_boxes.copy()
            for a, role in zip((left, right-wd+1), wings):
                face, side = margins[role]
                boxes.append((a-face, a+wd-1+face, shift-wing//2-side, shift+(wing-1)//2+side))
            if any(c <= z0 or d >= z1 for _, _, c, d in boxes[2:]):
                continue
            if any(a<=x0 or b>=x1 or (a<=radius and b>=-radius and
                   c<=shift+radius and d>=shift-radius) for a,b,c,d in boxes):
                continue
            if any(a<=f and b>=e and c<=h and d>=g
                   for (a,b,c,d),(e,f,g,h) in combinations(boxes,2)):
                continue
            return percent, hall, wing, gate_span, sides, (hd, wd, gd), offsets
    return None


def _screen_clearance(sides, positive, offsets, clear, path, report):
    """Necessary plan bounds only. Java checks individual posts and stair blocks."""
    gate = sides[1][1] if positive else -sides[1][0]
    # CourtyardEntranceDetails.screen leaves two rows before the gate, and
    # keeps the wall at least two cells from the centre of the courtyard.
    limit = gate - 3
    minimum = max(1, path//2)+1
    info = {"gate_distance": gate, "min_offset": minimum, "bypass_width_each": 2}
    report["screen_clearance"] = info
    if limit < minimum:
        return f"首进门楼内侧距院心仅 {gate} 格，影壁至少需要 {minimum+3} 格，请增加首进进深"
    if clear:
        # The four-course screen needs a free fifth course above its cap.
        # The gallery occupies the entire ring at that level, including the eaves.
        half = (clear + 2) // 2
        reserve = 2 * half + 2
        left, right = sides[0]
        lateral = min(-left-offsets[0][0], right-offsets[0][1]) - reserve
        limit = min(limit, gate - reserve - offsets[1][int(positive)])
        info.update(open_half_width=lateral, max_offset=limit)
        if lateral < 2:
            return "首进回廊内侧不足以容纳居中的 5 格宽影壁，请增加院落面阔或调整廊宽"
        if limit < minimum:
            return "首进回廊屋面与影壁顶部净空冲突，请增加首进进深或调整廊宽"
    info["max_offset"] = limit


def _hierarchy_notes(report):
    """Use an actual competing building from the planned sections, including shared gates."""
    sections = report["sections"]
    for key, label, note in (("eave", "檐口", "eave_note"), ("ridge", "屋脊", "hierarchy_note")):
        if report[f"main_{key}_advantage"] > 0:
            continue
        heights = sections[-1][f"{key}_y"]
        main = heights["main_hall"]
        rivals = ((i, role, y) for i, section in enumerate(sections, 1)
                  for role, y in section[f"{key}_y"].items() if role != "main_hall")
        index, role, highest = max(rivals, key=lambda item: item[2])
        name = "分院门厅" if role == "partition_gate" else _NAMES[role]
        relation = "同高" if main == highest else f"低 {highest-main} 格"
        report[note] = (f"正房{label}高 {main} 格，与第{index}进{name}（{highest} 格）相比{relation}，"
                        "请核对台基和指定屋高。")


def _check(comp, report):
    params = comp.get("params") or {}
    dims = comp.get("dimensions") or {}
    if not isinstance(params, dict) or not isinstance(dims, dict):
        raise ValueError
    raw = [params.get(axis, dims.get(axis)) for axis in ("width", "depth")]
    if None in raw:
        report["status"] = "unknown_dimensions"
        return
    width, depth = map(_integer, raw)
    if not (16 <= width <= 96 and 16 <= depth <= 96):
        return "院落宽深须在 16～96 格内，请核对占地"
    layout = params.get("layout") or {}
    facing = str(layout.get("entranceFacing") or params.get("doorSide") or params.get("facing") or "SOUTH").upper().strip()
    along_x = facing in {"E", "EAST", "东", "朝东", "W", "WEST", "西", "朝西"}
    positive = facing not in {"N", "NORTH", "北", "朝北", "W", "WEST", "西", "朝西"}
    front, length = (depth,width) if along_x else (width,depth)
    count = _integer(params.get("courtyardCount", 1))
    if not isinstance(params.get("courtyardCount", 1), (int, float)) or not 1 <= count <= 3:
        return "院落仅支持一至三进"
    if count == 1 and _on(params.get("includeHangingGate", False)):
        return "分院垂花门需要二进或三进院落"
    gallery = _on(params.get("includeGallery", str(layout.get("plan","")).lower() in
                             {"ring_corridor","ring","courtyard_corridor","gallery","cloister","回廊","环廊","环形走廊","围绕中庭","回字形","回字布局","回字走廊"}))
    clear = _integer((params.get("gallery") or {}).get("clearWidth",3)) if gallery else 0
    if gallery and clear not in (3,5):
        return "回廊净宽仅支持 3 或 5 格"
    path = min(7,max(1,_integer(params.get("pathWidth",3))))
    defaults, rooms = params.get("roomDefaults",{}), params.get("rooms",{})
    if not isinstance(defaults, dict) or not isinstance(rooms, dict):
        return "分房和默认配置须为对象"
    unknown = set(rooms).difference(_NAMES)
    if unknown:
        return "未知分房：" + "、".join(sorted(map(str, unknown)))
    eave, bays, overhangs = 0, {}, {}
    rises, plinths, margins = {}, {}, {}
    wings = ("left_wing", "right_wing") if positive != along_x else ("right_wing", "left_wing")
    for role, name in _NAMES.items():
        if not isinstance(rooms.get(role, {}), dict):
            return f"{name}配置须为对象"
        options = {**defaults, **rooms.get(role,{})}
        for key in ("includeGableTrim", "includeBargeboards"):
            if key in options and not isinstance(options[key], bool):
                return f"{name}的 {key} 必须为布尔值"
        overhang = _integer(options.get("roofOverhang",1))
        if not 0 <= overhang <= 3:
            return f"{name}出檐须在 0～3 格内"
        lift = _integer(options.get("roofCornerLift", 0))
        form = str(options.get("roofType", "ying_shan")).lower().strip()
        if not 0 <= lift <= 3:
            return f"{name}翘角高度须在 0～3 格内"
        if lift and (not overhang or form in {"ying_shan", "yingshan", "硬山", "xuan_shan", "xuanshan", "悬山"}):
            return f"{name}翘角需要有出檐的歇山或庑殿屋顶"
        overhangs[role] = overhang
        trim = int(bool(options.get("apron_block") or options.get("plinth_edge_block")))
        face = max(overhang, trim)
        margins[role] = (face, trim if form in {"ying_shan", "yingshan", "硬山"} else face)
        eave = max(eave, face)
        height = _integer((rooms.get(role,{}) if role=="gate_house" else options).get("plinthHeight",0))
        if role=="gate_house" and height:
            return "贯通门楼须与院路齐平"
        if not 0 <= height <= 2:
            return f"{name}台基须在 0～2 格内"
        plinths[role] = height
        if "roofRise" in options:
            rises[role] = _integer(options["roofRise"])
            if not 3 <= rises[role] <= 18:
                return f"{name}屋顶升高应为 3 至 18 格"
        if "facadeBays" in options:
            bays[role] = _integer(options["facadeBays"])
            if bays[role] not in (1,3,5):
                return f"{name}仅支持一、三、五开间"
    sizes = [(i+1)*length//count-i*length//count for i in range(count)]
    if gallery and count==3:
        end = (length+2)//3+1
        sizes = [end,length-2*end,end]
    if positive:
        sizes.reverse()
    if "courtDepths" in params:
        raw = params["courtDepths"]
        if not isinstance(raw, list) or len(raw) != count or any(
                type(v) not in (int, float) or not 1 <= v <= length or int(v) != v for v in raw):
            return "courtDepths 必须从入口到后院逐进填写正整数，数量与 courtyardCount 一致"
        sizes = list(map(int, raw))
        if sum(sizes) != length:
            return f"courtDepths 总和必须等于入口轴向长度 {length} 格"
    report.update(width=width, depth=depth, gallery_clear_width=clear, frontage=front, axial_length=length, section_depths=sizes, roof_margin=eave, sections=[])
    secondary_y = 0
    beams = courtyard_beam_heights(plinths, automatic_main="main_hall" not in rises)
    secondary_eave = 1 + max(beams["left_wing"], beams["right_wing"])
    main_eave = 1 + beams["main_hall"]
    report["main_eave_advantage"] = main_eave - secondary_eave

    def eave_y(role):
        return main_eave if role == "main_hall" else plinths[role] + 6

    def ridge(role, depth):
        rise = rises.get(role, max(3, min(8, (depth-1)//2)))
        return eave_y(role) + rise

    shared_span = None
    skyline = []
    for i, size in enumerate(sizes):
        label = f"第{i+1}进（面阔 {front} 格、进深 {size} 格）"
        result = _layout(front,size,positive,eave,path,clear,shared_span,i<count-1,margins,wings)
        if result is None:
            if clear and _layout(front,size,positive,eave,path,0,shared_span,i<count-1,margins,wings):
                return label+f"容不下净宽 {clear} 格的回廊，请增加占地或调整出檐、廊宽"
            return label+"无法分开屋檐及中央通道，请增加占地或减少出檐"
        scale, hall, wing, gate, sides, (hd, wd, gd), offsets = result
        lo, hi = sides[1]
        if i == 0:
            shared_span = gate
            if _on(params.get("includeScreenWall", False)):
                screen_path = path if _on(params.get("includePaths", True)) else 0
                conflict = _screen_clearance(sides, positive, offsets, clear, screen_path, report)
                if conflict:
                    return conflict
        spans = {"left_wing":wing,"right_wing":wing}
        if i==count-1:
            spans["main_hall"] = hall
        if i==0 or i<count-1:
            spans["gate_house"] = shared_span
        peaks = {role: ridge(role, wd) for role in ("left_wing", "right_wing")}
        if i == 0:
            peaks["gate_house"] = ridge("gate_house", gd)
        if i < count-1:
            peaks["partition_gate"] = ridge("gate_house", 7)
        secondary_y = max(secondary_y, *peaks.values())
        if i == count-1:
            main = ridge("main_hall", hd)
            if "main_hall" not in rises:
                main = max(main, min(secondary_y+1, main_eave+8))
            peaks["main_hall"] = main
            report["main_ridge_advantage"] = main-secondary_y
        # Measure the sky opening separately from the conservative collision envelope.
        rear = "main_hall" if i == count-1 else "gate_house"
        if clear:
            width_reserve, depth_reserve = (sum(pair) + 2*(clear+2) for pair in offsets)
            # The gallery roof begins at course 5 on all four edges.
            side_height = axial_height = 5
        else:
            width_reserve = overhangs["left_wing"] + overhangs["right_wing"]
            depth_reserve = overhangs["gate_house"] + overhangs[rear]
            side_height = (eave_y("left_wing") + eave_y("right_wing")) / 2
            axial_height = (eave_y("gate_house") + eave_y(rear)) / 2
        open_width = sides[0][1] - sides[0][0] - 1 - width_reserve
        open_depth = hi - lo - 1 - depth_reserve
        if i == 0:
            skyline.append(peaks["gate_house"])
        skyline.append(peaks["main_hall" if i == count-1 else "partition_gate"])
        report["sections"].append({"scale_percent":scale,"spans":spans,"ridge_y":peaks,
                                   "eave_y":{r:eave_y("gate_house" if r=="partition_gate" else r) for r in peaks},
                                   "open_width":open_width, "open_depth":open_depth,
                                   "opening_boundary":"gallery" if clear else "room_eaves",
                                   "width_to_eave_height":round(open_width/side_height, 2),
                                   "depth_to_eave_height":round(open_depth/axial_height, 2),
                                   "width_depth_ratio":round(open_width/open_depth, 2) if open_depth > 0 else None})
        # Advisory only. Compare actual dimensions before rounding display ratios.
        section = report["sections"][-1]
        review = []
        edge = "廊檐" if clear else "房檐"
        for axis, extent, height in (("净宽", open_width, side_height), ("净深", open_depth, axial_height)):
            if extent < height:
                review.append(f"第{i+1}进{axis}{extent}格，小于对应{edge}平均高度{height:g}格")
        runs = {"main_hall": hd, "left_wing": wd, "right_wing": wd, "gate_house": gd, "partition_gate": 7}
        for role, peak in peaks.items():
            height = section["eave_y"][role]
            rise = peak - height
            if rise >= height and 2 * rise > runs[role]:
                name = "分院门楼" if role == "partition_gate" else _NAMES[role]
                review.append(f"第{i+1}进{name}举高{rise}格，檐高{height}格，进深{runs[role]}格，请核对屋顶比例")
        if review:
            section["proportion_notes"] = review
        for role, span in spans.items():
            if role in bays:
                minimum = {1:7,3:8,5:13}[bays[role]]
                if span < minimum:
                    return label+f"{_NAMES[role]}面阔仅 {span} 格，{bays[role]} 开间至少需 {minimum} 格，差 {minimum-span} 格；请调整开间或占地"

    report["axial_ridge_y"] = skyline
    _hierarchy_notes(report)


def check_courtyard(comp, hints, diagnostics, text=""):
    report = {"verification_level":"layout_only", "status":"estimated_fit"}
    hints["courtyard_feasibility"] = report
    try:
        reason = _check(comp,report)
    except (TypeError, ValueError, AttributeError, OverflowError):
        reason = "院落尺寸、开间、出檐或回廊参数格式不正确，请核对"
    if reason:
        report.update(status="conflict",reason=reason)
        diagnostics.append({"code":"E_COURTYARD_LAYOUT","message":reason})
        if "section_depths" in report:
            from .courtyard_trials import alternatives
            report["alternatives"] = alternatives(comp, report, hints.get("courtyard_layout", {}), text)
