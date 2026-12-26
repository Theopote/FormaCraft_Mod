"""Explicit material and paint controls for an existing single native Chinese hall."""
import re
from .material_alias_registry import material_aliases
from .ornament_contract import (get_ornament_contract, ornament_targets,
                                collect_ornament_hits, has_unresolved_ornament_scope)

_ROLES = {'wall_block': '墙体|外墙', 'floor_block': '地板|楼板', 'roof_block': '屋顶|屋面',
          'beam_centre_block': '(?:额枋)?枋心', 'beam_shoulder_block': '(?:额枋)?找头',
          'beam_band_block': '(?:额枋)?箍头',
          'pillar_block': '柱子|柱材', 'paint_block': '(?<!额枋)彩画', 'beam_paint_block': '额枋彩画', 'foundation_block': '台基', 'plinth_body_block': '台身',
          'plinth_base_block': '台基基座|台基底座', 'plinth_edge_block': '台基压顶|台基收边',
          'stair_block': '入口踏步|台阶踏步', 'stair_side_block': '入口踏步侧面|踏步侧面|台阶侧面',
          'porch_rail_block': '外廊栏板|外廊栏杆', 'porch_post_block': '外廊望柱',
          'stair_rail_block': '踏道栏板|台阶栏板|踏步栏板', 'stair_post_block': '踏道望柱|台阶望柱|踏步望柱',
          'threshold_block': '门槛', 'door_lintel_block': '门楣', 'transom_block': '横披窗',
          'door_panel_block': '隔扇裙板',
          'rafter_block': '(?<!飞)(?:椽子|椽身|檐椽)', 'flying_rafter_block': '飞椽(?:子)?',
          'ridge_block': '屋脊', 'ridge_slab_block': '正脊半砖',
          'fascia_block': '封檐板',
          'caisson_block': '(?:明间)?藻井(?:边框)?',
          'ceiling_block': '(?:室内)?天花(?:板)?', 'aisle_block': '明间铺地|明间地面',
          'window_mullion_block': '窗间竖框|窗竖框', 'window_panel_block': '窗下裙板|窗裙板',
          'trim_block': '梁材|梁枋', 'window_block': '窗材', 'bracket_block': '斗拱'}


def _execution_notes(params: dict) -> list[dict]:
    """Report deterministic executor constraints without changing design choices."""
    notes = []
    no_roof = any(str(params.get(key, "")).strip().lower() == "none" for key in ("roofType", "roof_type"))
    if params.get("includeCaisson") is True and (no_roof or params.get("includeCeiling") is False):
        notes.append({"property":"includeCaisson", "status":"blocked",
                      "message":"藻井需要屋顶和天花，当前组合会被生成器拒绝。"})
    if no_roof:
        for key in ("includeCeiling", "includeRaisedRidge"):
            if params.get(key) is True:
                notes.append({"property":key, "status":"inactive", "message":"无屋顶时该构件不生成。"})
    if params.get("includeCrossArms") is True and (
            no_roof or params.get("includeBrackets") is False or str(params.get("roofOverhang", 1)) in ("0","1")):
        notes.append({"property":"includeCrossArms", "status":"inactive",
                      "message":"二跳横拱需要屋顶、斗拱和至少两格出檐，实际落位还受柱间距限制。"})
    if params.get("includeBeamPainting") is True and params.get("includePainting") is False:
        notes.append({"property":"includeBeamPainting", "status":"inactive",
                      "message":"已关闭彩画总开关，额枋彩画不生成。"})
    return notes


def apply_chinese_material_contract(plan: dict, text: str) -> None:
    definition = get_ornament_contract('chinese_timber')
    targets = ornament_targets(plan, definition)
    if not targets: return
    aliases = material_aliases()
    hits = {}
    names = '|'.join(re.escape(name) for name in sorted(aliases, key=len, reverse=True))
    material = rf'(?:[a-z0-9_.-]+:[a-z0-9_./-]+|{names})'
    for key, role in _ROLES.items():
        for m in re.finditer(rf'(?:{role})(?:材料)?(?:使用|采用|用)({material})', text):
            if re.search(r'(?:不要|不使用|不采用)\s*$', text[max(0, m.start()-8):m.start()]): continue
            hits.setdefault(key, []).append((aliases.get(m[1], m[1]), m[0]))
    for key, entries in collect_ornament_hits(text, definition).items():
        hits.setdefault(key, []).extend(entries)
    scoped = has_unresolved_ornament_scope(text, definition)
    report, updates = [], {}
    for key, entries in hits.items():
        unique = {value for value, _ in entries}
        status = 'conflicting_values' if len(unique)!=1 else 'planned'
        if status=='planned' and (scoped or len(targets)!=1): status='unresolved_building_scope'
        value = next(iter(unique)) if len(unique)==1 else None
        if status=='planned': updates[key]=value
        report.append({'property': key, 'value': value, 'status': status,
                       'source_text': [source for _, source in entries]})
    if any(r['status']!='planned' for r in report):
        if not plan.get('capability_gap'):
            plan['plan_status']='capability_gap'
            plan['capability_gap']={'code': 'E_CHINESE_MATERIAL_CONTRACT',
                'message': '中式材料或彩画要求冲突，或建筑归属不明确',
                'path': 'proportion_hints.chinese_material_contract',
                'suggestions': [r['property']+': '+r['status'] for r in report if r['status']!='planned']}
        for r in report:
            if r['status']=='planned': r['status']='not_applied_due_to_conflict'
    elif len(targets)==1:
        params=targets[0].setdefault('params', {})
        params.update(updates)
        if report and (plan.get('capability_gap') or {}).get('code')=='E_CHINESE_MATERIAL_CONTRACT':
            plan.pop('capability_gap', None); plan.pop('plan_status', None)
        for r in report: r['target_components']=[params.get('component_id')]
    plan.setdefault('proportion_hints', {})['chinese_material_contract']={
        'schema': 'formacraft.chinese_material.v1', 'requirements': report,
        'verification_level': 'plan_parameters_only', 'material_validation': 'runtime_block_registry'}
    notes = [dict(note, component_id=(target.get('params') or {}).get('component_id'))
             for target in targets for note in _execution_notes(target.get('params') or {})]
    if notes:
        plan['proportion_hints']['chinese_material_contract']['execution_notes'] = notes
