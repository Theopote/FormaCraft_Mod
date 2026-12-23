"""Bounded, advisory layout trials. Never mutate the submitted courtyard or its dimensions."""
import re

from .courtyard_feasibility import _check, _integer, _NAMES


def _priorities(params, layout, text):
    explicit = {r["path"] for r in layout.get("requirements", [])}
    for key in ("design_sources", "_param_sources"):
        sources = params.get(key)
        if isinstance(sources, dict):
            explicit.update(k for k, v in sources.items() if v == "USER_EXPLICIT")
    if re.search(r"\d+\s*[xX×*乘]\s*\d+|占地|地块|选区|用地|不扩地", text):
        explicit.update(("width", "depth"))
    if re.search(r"面阔|宽度|进深|纵深", text):
        explicit.update(("width", "depth"))
    if re.search(r"廊宽|回廊净宽|回廊宽|[35三五]格(?:宽的?)?回廊", text):
        explicit.add("gallery.clearWidth")
    if re.search(r"出檐|挑檐", text):
        explicit.add("roofOverhang")
    return explicit


def _edits(params, report):
    """Yield alternatives grouped by strategy in increasing order of change."""
    narrower = {"gallery.clearWidth": (5, 3)} if report["gallery_clear_width"] == 5 else {}
    if narrower:
        yield "gallery", narrower, "回廊净宽由 5 格减至 3 格"

    defaults = params.get("roomDefaults", {})
    rooms = params.get("rooms", {})
    values = {role: {**defaults, **rooms.get(role, {})} for role in _NAMES}
    for target in range(report["roof_margin"] - 1, -1, -1):
        edits = {}
        for role, options in values.items():
            old = _integer(options.get("roofOverhang", 1))
            if old > target:
                edits[f"rooms.{role}.roofOverhang"] = (old, target)
        if edits:
            names = "、".join(_NAMES[path.split(".")[1]] for path in edits)
            label = f"{names}的出檐缩至 {target} 格"
            yield "eaves", edits, label
            if narrower:
                yield "gallery+eaves", {**narrower, **edits}, "回廊净宽由 5 格减至 3 格，" + label

    # Only reduce explicit bays that fail at the current scale. Both wings can fail together.
    edits, labels = {}, []
    for section in report["sections"]:
        for role, span in section["spans"].items():
            if "facadeBays" not in values[role]:
                continue
            old = _integer(values[role]["facadeBays"])
            limit = 5 if span >= 13 else 3 if span >= 8 else 1
            if old > limit:
                edits[f"rooms.{role}.facadeBays"] = (old, limit)
    for path, (old, new) in edits.items():
        labels.append(f"{_NAMES[path.split('.')[1]]}由 {old} 间减至 {new} 间")
    if edits:
        yield "bays", edits, "，".join(labels)

    w, d = report["width"], report["depth"]
    # Search single axes and equal growth, never the full Cartesian product.
    for dx, dz, strategy in ((1, 0, "width"), (0, 1, "depth"), (1, 1, "both")):
        for step in range(1, 97):
            x, z = w+step*dx, d+step*dz
            if x > 96 or z > 96:
                break
            edits = {}
            if dx:
                edits["width"] = (w, x)
            if dz:
                edits["depth"] = (d, z)
            label = f"占地由 {w}×{d} 扩至 {x}×{z} 格，增加 {x*z-w*d} 平方格"
            yield strategy, edits, label
            if narrower:
                yield "gallery+" + strategy, {**narrower, **edits}, "回廊净宽由 5 格减至 3 格，" + label


def _trial(comp, edits):
    params = dict(comp.get("params") or {})
    dims = dict(comp.get("dimensions") or {})
    for path, (_, value) in edits.items():
        target = params
        *parents, key = path.split(".")
        for parent in parents:
            target[parent] = dict(target.get(parent) or {})
            target = target[parent]
        target[key] = value
        if path in ("width", "depth"):
            dims[path] = value
    return {**comp, "params": params, "dimensions": dims}


def alternatives(comp, report, layout, text):
    params = comp.get("params") or {}
    explicit = _priorities(params, layout, text)
    found = {}
    for strategy, edits, label in _edits(params, report):
        if strategy in found or (strategy.startswith("gallery+") and "gallery" in found):
            continue
        trial = {}
        if _check(_trial(comp, edits), trial) or trial.get("sections") is None:
            continue
        constrained = []
        for path in edits:
            leaf = path.split(".")[-1]
            if {path, leaf, "roomDefaults."+leaf, path.split(".")[0]} & explicit:
                constrained.append(path)
        area = trial["width"]*trial["depth"] - report["width"]*report["depth"]
        prefix = "需放宽指定条件" if constrained else "备选"
        found[strategy] = {
            "strategy": strategy, "changes": [
                {"path": path, "before": old, "after": new} for path, (old, new) in edits.items()
            ],
            "explicit_changes": constrained, "added_area": area,
            "section_depths": trial["section_depths"], "verification_level": "layout_only",
            "summary": f"{prefix}（仅布局试算）：{label}。",
        }
    # Discard expansions dominated by a smaller single-axis option of the same kind.
    for prefix in ("", "gallery+"):
        both = found.get(prefix + "both")
        if both and any(found[prefix + axis]["added_area"] <= both["added_area"]
                        for axis in ("width", "depth") if prefix + axis in found):
            del found[prefix + "both"]
    for key in list(found):
        if key.startswith("gallery+") and key[8:] in found:
            simpler = found[key[8:]]
            if simpler["added_area"] <= found[key]["added_area"] and key != "gallery+eaves":
                del found[key]
    return sorted(found.values(), key=lambda item: (
        bool(item["explicit_changes"]), len(item["explicit_changes"]),
        item["added_area"], len(item["changes"]), item["strategy"],
    ))[:3]
